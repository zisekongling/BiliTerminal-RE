"""只在独立 CI 模拟器上应用分辨率、逻辑密度并运行全部指定屏形的 UI 测试。"""
import argparse
import contextlib
import json
import os
from pathlib import Path
import subprocess
import time

from run_profile import PACKAGE, load_profiles, load_required_cases, run_pages, wm_value

APP = "com.RobinNotBad.BiliClient"
SYSTEM_FONT_SCALES = {"default": "1.0", "large": "1.30"}


def wait_for_configuration(adb, dims, density):
    for _ in range(12):
        # wm 持久设置生效后再给 WindowManager 一帧。应用内仍独立校验真实 metrics。
        if (wm_value(adb("wm", "size"), "size"), wm_value(adb("wm", "density"), "density")) == (dims, density):
            time.sleep(0.4)
            return
        time.sleep(0.25)
    raise ValueError(f"模拟器未切到 {dims}/{density}")


def run_independent_cases(profile, adb, selectors, scale):
    outcomes = {}
    for selector in selectors:
        print(f"\n=== {selector} ===")
        try:
            outcomes[selector] = run_pages(profile, adb, [selector],
                                          extra_args=("-e", "watchSystemFontScale", scale))[selector]
        except (OSError, ValueError, subprocess.SubprocessError) as exc:
            print(f"{selector} 未完成：{type(exc).__name__}: {exc}")
            output = getattr(exc, "output", None)
            if isinstance(output, bytes):
                output = output.decode("utf-8", "replace")
            if output:
                print(output[-20000:])
            outcomes[selector] = 2
        if outcomes[selector] == 2:
            # 只在本次 CI 的独立模拟器执行；上一页挂起时收掉仪器，仍尝试后面的页面。
            for app_id in (APP + ".test", APP):
                try:
                    adb("am", "force-stop", app_id)
                except (OSError, subprocess.SubprocessError) as exc:
                    print(f"清理超时仪器未完成：{exc}")
    return outcomes


def run_lane(profiles, sdk, adb, output, selectors):
    outcomes = {}
    output.mkdir(parents=True, exist_ok=True)
    for key, profile in profiles.items():
        dims = f'{profile["width_px"]}x{profile["height_px"]}'
        results, case_states = {}, {}
        for font, scale in SYSTEM_FONT_SCALES.items():
            with (output / f"{key}-{font}.log").open("w", encoding="utf-8") as fp, contextlib.redirect_stdout(fp):
                try:
                    size = adb("wm", "size", dims)
                    density = adb("wm", "density", profile["density_dpi"])
                    if "Error" in size + density or "Exception" in size + density:
                        raise ValueError("wm 修改失败")
                    wait_for_configuration(adb, dims, profile["density_dpi"])
                    if adb("pm", "clear", APP).strip() != "Success":
                        raise ValueError("模拟器测试应用清理失败")
                    # pm clear 会把 install -g 的运行时权限一起清掉；只授予 app 声明过的存储权限。
                    # targetSdk 低版本下安装时权限兼容层会预授予，失败不误判为通过。
                    for perm in ("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE"):
                        try:
                            adb("pm", "grant", APP, f"android.permission.{perm}")
                        except subprocess.CalledProcessError as exc:
                            print(f"存储权限命令未成功：{exc.output}")
                    adb("settings", "put", "system", "font_scale", scale)
                    actual = adb("settings", "get", "system", "font_scale").strip()
                    if abs(float(actual) - float(scale)) > 0.001:
                        raise ValueError(f"系统字号未切到 {scale}")
                    # 测试进程再读平台字号设置；实际画出的字体由 View 度量，不把应用覆盖的 fontScale 当作系统值。
                    case_states[font] = run_independent_cases(profile, adb, selectors, scale)
                    results[font] = max(case_states[font].values())
                except (OSError, ValueError, subprocess.SubprocessError) as exc:
                    print(f"测试环境错误：{type(exc).__name__}: {exc}")
                    if isinstance(exc, subprocess.CalledProcessError) and exc.output:
                        print(exc.output)
                    results[font] = 2
                    case_states[font] = dict.fromkeys(selectors, 2)
        outcomes[key] = {"api": sdk, "font_results": results, "page_results": case_states}
    return outcomes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--shape", choices=("round", "square"), required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--shard", type=int, choices=range(3), required=True)
    parser.add_argument("--short-experiment", action="store_true")
    args = parser.parse_args()
    if os.environ.get("GITHUB_ACTIONS") != "true" or args.serial != "emulator-5554":
        parser.error("拒绝操作非 CI 测试设备")

    def invoke(*parts):
        budget = 105 if parts[:3] == ("shell", "am", "instrument") else 30
        return subprocess.run(["adb", "-s", args.serial, *parts], check=True, timeout=budget,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              encoding="utf-8", errors="replace").stdout

    def adb(*parts):
        return invoke("shell", *parts)

    avd = invoke("emu", "avd", "name").splitlines()[0].strip()
    if avd != f"watch-ui-{args.shape}":
        parser.error("拒绝操作未识别的 AVD")
    sdk = int(adb("getprop", "ro.build.version.sdk").strip())
    shape_entries = [(key, row) for key, row in load_profiles().items() if row["shape"] == args.shape]
    selectors = load_required_cases()
    if args.short_experiment:
        # 与正式包按全矩阵跑旧版不同：关闭中的新版只在两档代表性屏幕冒烟。
        key = {"round": "round-466-320", "square": "square-378x496-320"}[args.shape]
        selection = {name: row for name, row in shape_entries if name == key}
        selectors = [PACKAGE + "ShortVideoBarsTest#shortVideoExperimentalBars"]
    else:
        selection = dict(shape_entries[args.shard::3])
    if not selection:
        parser.error("没有要运行的机型配置")
    outcomes = run_lane(selection, sdk, adb, args.output, selectors)
    (args.output / f"profiles-{args.shape}-{args.shard}.json").write_text(
        json.dumps(outcomes, indent=2) + "\n", encoding="utf-8"
    )
    bad = False
    for key, item in outcomes.items():
        failed = [font for font, val in item["font_results"].items() if val != 0]
        if failed:
            bad = True
            print(f"::error::{key}: {','.join(failed)} 未通过；查看该配置的独立日志")
        else:
            print(f"{key}: 两个系统字号档均通过")
    return int(bad)


if __name__ == "__main__":
    raise SystemExit(main())
