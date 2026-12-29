"""只在独立 CI 模拟器上应用分辨率、逻辑密度并运行全部指定屏形的 UI 测试。"""
import argparse
import contextlib
import json
import os
from pathlib import Path
import subprocess
import time

from run_profile import PACKAGE, RUNNER, case_results, load_profiles, load_required_cases, run_pages, wm_value

APP = "com.RobinNotBad.BiliClient"
SYSTEM_FONT_SCALES = {"default": "1.0", "large": "1.30"}
DEFAULT_SHARD_COUNTS = {"round": 5, "square": 2}


def select_shard(shape_entries, shard, shard_count):
    if shard_count < 1 or not 0 <= shard < shard_count:
        raise ValueError(f"分片编号越界：{shard}（总分片数 {shard_count}）")
    if shard_count == 1:
        return dict(shape_entries)
    # shard 0 还要承担 round_reading_smoke / playback_and_reply / settings_upgrade / typography_matrix；
    # 无法整除时把最少档位留给 shard 0，余数分给后续分片以均衡关键路径。
    base, rem = divmod(len(shape_entries), shard_count)
    start = 0
    for idx in range(shard_count):
        size = base + (1 if idx >= shard_count - rem else 0)
        if idx == shard:
            return dict(shape_entries[start:start + size])
        start += size
    return {}


def wait_for_configuration(adb, dims, density):
    for _ in range(24):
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


def check_playback_and_reply(adb, output):
    """每种屏形逐用例各跑一次，独立享超时预算并保留真实仪器终态，跳过、漏跑和重复均不通过。"""
    selectors = [PACKAGE + case for case in (
        "ReplyTargetSwitchTest#changeDetachesOldHeaderBeforeResponseButRefreshKeepsIt",
        "ReplyTargetSwitchTest#actualChildAndRootButtonsLaunchCorrectComposerExtras",
        "PlayerFrameDeviceTest#lastSeekAndPausedResumeShowGreenFrame",
        "RotaryPagingDeviceTest#onlyVisibleShortListPagesOnce",
    )]
    selectors.append("com.RobinNotBad.BiliClient.player.DashOwnedPoolCloseTest#closingDefaultSessionRetiresIdleKeepAliveSocket")
    states, logs = {}, []
    for selector in selectors:
        try:
            case_log = adb("am", "instrument", "-w", "-r", "-e", "cleanTestDevice", "yes",
                           "-e", "class", selector, RUNNER)
        except (OSError, subprocess.SubprocessError) as exc:
            detail = getattr(exc, "output", None)
            if isinstance(detail, bytes):
                detail = detail.decode("utf-8", "replace")
            case_log = f"测试环境错误：{type(exc).__name__}: {exc}\n{detail or ''}"
        logs.append(f"=== {selector} ===\n{case_log.rstrip()}\n")
        state = case_results(case_log, [selector])[selector]
        states[selector] = state
        if state == 2:
            # 单条超时或异常后收掉仪器进程，避免拖累后续独立用例。
            for app_id in (APP + ".test", APP):
                try:
                    adb("am", "force-stop", app_id)
                except (OSError, subprocess.SubprocessError) as exc:
                    logs.append(f"清理超时仪器未完成：{exc}\n")
    output.mkdir(parents=True, exist_ok=True)
    (output / "playback-reply.log").write_text("\n".join(logs), encoding="utf-8")
    for selector, state in states.items():
        if state:
            print(f"::error::{selector} 未通过或未执行，参见 playback-reply.log")
    return not any(states.values())


def check_typography_matrix(adb, output):
    # 该用例自己构造四种风格、字号及圆/方屏组合，不应在所有设备档位上重复跑。
    suite = PACKAGE + "TypographyRoleDeviceTest"
    selectors = [suite + "#" + name for name in (
        "finalRowSizesMatchTheirOwnRoles", "finalCardTitlesAndDurationsHonorTightCapInEveryStyle",
        "settingsFormControlsKeepRolesAfterHolderCreation", "dialogAndPlayerChoiceKeepTheirSeparateRoles",
        "boundSettingsHomeUsesStandardRoles", "boundCacheAndDownloadCardsUseStandardRoles",
    )]
    try:
        log = adb("am", "instrument", "-w", "-r", "-e", "cleanTestDevice", "yes",
                  "-e", "class", suite, RUNNER)
    except (OSError, subprocess.SubprocessError) as exc:
        log = f"测试环境错误：{exc}"
    output.mkdir(parents=True, exist_ok=True)
    (output / "typography-roles.log").write_text(log, encoding="utf-8")
    states = case_results(log, selectors)
    for selector, state in states.items():
        if state:
            print(f"::error::{selector} 未通过或未执行，参见 typography-roles.log")
    return not any(states.values())


def check_settings_upgrade(adb, shape, output):
    """每种屏形抽一档，检查升级及打开设置页时不会擅自改动用户偏好。"""
    suites = [PACKAGE + case for case in (
        "ScreenSettingsUpgradeDeviceTest#retiredCalibrationIsAbsentAndOldDataUntouched",
        "LiquidGlassConfirmationTest#confirmBeforeWritingCancelBackAndDisableWithoutPrompt",
    )]
    profile = load_profiles()[{"round": "round-466-320", "square": "square-378x496-320"}[shape]]
    dims = f'{profile["width_px"]}x{profile["height_px"]}'
    output.mkdir(parents=True, exist_ok=True)
    with (output / "settings-upgrade.log").open("w", encoding="utf-8") as fp, contextlib.redirect_stdout(fp):
        original_scale = None
        try:
            adb("wm", "size", dims)
            adb("wm", "density", profile["density_dpi"])
            wait_for_configuration(adb, dims, profile["density_dpi"])
            if adb("pm", "clear", APP).strip() != "Success":
                return False
            raw_scale = adb("settings", "get", "system", "font_scale").strip()
            original_scale = raw_scale if raw_scale and raw_scale != "null" else "1.0"
            scale = "0.75" if shape == "round" else "2.0"
            adb("settings", "put", "system", "font_scale", scale)
            if abs(float(adb("settings", "get", "system", "font_scale").strip()) - float(scale)) > .001:
                return False
            results = run_pages(profile, adb, suites)
            if any(results.get(case) != 0 for case in suites):
                return False
        except (OSError, ValueError, subprocess.SubprocessError) as exc:
            print(f"升级设置测试未完成：{exc}")
            return False
        finally:
            if original_scale is not None:
                try:
                    adb("settings", "put", "system", "font_scale", original_scale)
                except (OSError, subprocess.SubprocessError) as exc:
                    print(f"恢复系统字号未完成：{exc}")
    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--shape", choices=("round", "square"), required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--shard", type=int, required=True)
    parser.add_argument("--shard-count", type=int, default=None)
    parser.add_argument("--short-experiment", action="store_true")
    args = parser.parse_args()
    shard_count = args.shard_count if args.shard_count is not None else DEFAULT_SHARD_COUNTS[args.shape]
    if shard_count < 1 or not 0 <= args.shard < shard_count:
        parser.error(f"分片参数无效：shard={args.shard}, shard_count={shard_count}")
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
        selection = select_shard(shape_entries, args.shard, shard_count)
    if not selection:
        parser.error("没有要运行的机型配置")
    typography_ok = True
    if not args.short_experiment and args.shape == "square" and args.shard == 0:
        typography_ok = check_typography_matrix(adb, args.output)
    playback_ok = True
    upgrade_ok = True
    if not args.short_experiment and args.shard == 0:
        playback_ok = check_playback_and_reply(adb, args.output)
        upgrade_ok = check_settings_upgrade(adb, args.shape, args.output)
        if not upgrade_ok:
            print("::error::升级设置未通过；参见 settings-upgrade.log")
    outcomes = run_lane(selection, sdk, adb, args.output, selectors)
    (args.output / f"profiles-{args.shape}-{args.shard}.json").write_text(
        json.dumps(outcomes, indent=2) + "\n", encoding="utf-8"
    )
    bad = not typography_ok or not upgrade_ok or not playback_ok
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
