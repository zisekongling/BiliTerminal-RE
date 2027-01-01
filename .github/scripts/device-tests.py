#!/usr/bin/env python3
"""在干净 Android 模拟器上运行 DASH / 播放器设备契约测试，并严格核对「每个用例都真的跑过且通过」。

退出码：0=全部通过；1=真实失败（断言失败 / 崩溃 / 用例没跑或没跑完）；2=基础设施失败（模拟器/环境）。

反假绿：
  - 期望用例清单直接从 androidTest 源码的 @Test 方法解析，不接受手写计数；
  - 带 @SdkSuppress(minSdkVersion=N) 的类在当前 API < N 时视为「本 API 不适用」，不计入期望；
  - 每个期望用例都必须出现终态且为 0（通过）；被跳过、assumption 失败、缺失、超时都算未通过；
  - 整场 instrument 必须出现 `INSTRUMENTATION_CODE: -1` 正常收尾，否则视为没有跑完（基础设施/超时）。
"""
import argparse
import os
import pathlib
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time

ROOT = pathlib.Path(__file__).resolve().parents[2]
RUNNER = "com.RobinNotBad.BiliClient.test/androidx.test.runner.AndroidJUnitRunner"
SERIAL = "emulator-5554"
SDK_SUPPRESS = re.compile(r"@SdkSuppress\s*\([^)]*minSdkVersion\s*=\s*(\d+)")
JAVA_TEST = re.compile(r"@Test\s+(?:public\s+)?void\s+(\w+)\s*\(")
KT_TEST = re.compile(r"@Test\s+fun\s+`?([^`(\s]+)`?\s*\(")
# am instrument 的 INSTRUMENTATION_STATUS_CODE 语义
CODE_LABEL = {
    -1: "error（仪器报错）",
    -2: "failure（断言失败）",
    -3: "ignored（被忽略）",
    -4: "assumption（前提不满足）",
}


def describe(code):
    if code is None:
        return "未执行"
    return CODE_LABEL.get(code, f"未知状态 {code}")


def first_error(text):
    """从仪器输出里取第一条错误摘要，直接写进汇报，不用再翻 artifact。"""
    for line in text.splitlines():
        s = line.strip()
        if s.startswith("INSTRUMENTATION_STATUS: stack="):
            s = s[len("INSTRUMENTATION_STATUS: stack="):]
        if not s or s.startswith("at "):
            continue
        if "AssertionError" in s or "Exception" in s or s.startswith("Error"):
            return s[:240]
    return ""


def find_source(simple_name):
    hits = list((ROOT / "app/src/androidTest/java").rglob(simple_name + ".java")) + \
           list((ROOT / "app/src/androidTest/java").rglob(simple_name + ".kt"))
    if len(hits) != 1:
        raise SystemExit(f"无法唯一定位测试源码：{simple_name} -> {hits}")
    return hits[0]


def expected_methods(cls, api):
    src = find_source(cls.rsplit(".", 1)[-1])
    text = src.read_text(encoding="utf-8")
    suppressed = SDK_SUPPRESS.search(text)
    if suppressed and api < int(suppressed.group(1)):
        return None  # 本 API 不适用
    names = JAVA_TEST.findall(text) or KT_TEST.findall(text)
    if not names:
        raise SystemExit(f"没有解析到 @Test 方法：{src}")
    return list(names)


def run(cmd, timeout=180, env=None):
    try:
        p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                           timeout=timeout, env=env)
        return p.returncode, p.stdout
    except subprocess.TimeoutExpired as exc:
        out = exc.output or ""
        if isinstance(out, bytes):
            out = out.decode("utf-8", "replace")
        return 124, out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--api", type=int, required=True)
    ap.add_argument("--image", required=True)
    ap.add_argument("--abi", required=True)
    ap.add_argument("--apk", type=pathlib.Path, required=True)
    ap.add_argument("--test-apk", type=pathlib.Path, required=True)
    ap.add_argument("--out", type=pathlib.Path, required=True)
    ap.add_argument("--classes", required=True)
    args = ap.parse_args()

    if os.environ.get("GITHUB_ACTIONS") != "true" or not os.environ.get("RUNNER_TEMP"):
        print("拒绝在非 CI 临时环境操作模拟器", file=sys.stderr)
        return 2
    sdk = pathlib.Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "")
    if not (sdk / "emulator" / "emulator").exists():
        print(f"找不到 emulator：{sdk}", file=sys.stderr)
        return 2
    if not pathlib.Path("/dev/kvm").exists():
        print("没有 /dev/kvm，无法启动加速模拟器", file=sys.stderr)
        return 2

    args.out.mkdir(parents=True, exist_ok=True)
    classes = [c.strip() for c in args.classes.split(",") if c.strip()]
    # AVD 名带随机后缀：同一 job 内重试不会撞名，每次都是全新 AVD。
    avd = f"compat-api{args.api}-{os.urandom(4).hex()}"
    log_path = args.out / f"emulator-api{args.api}.log"
    # avdmanager 与 emulator 必须用同一套 env（同一 AVD 目录、同一 SDK 根），否则一边建、一边找不到。
    avd_home = pathlib.Path(tempfile.mkdtemp(prefix="device-avd-", dir=os.environ["RUNNER_TEMP"]))
    env = dict(os.environ)
    env["ANDROID_HOME"] = str(sdk)
    env["ANDROID_SDK_ROOT"] = str(sdk)
    env["ANDROID_AVD_HOME"] = str(avd_home)

    adb = shutil.which("adb") or str(sdk / "platform-tools" / "adb")
    avdmanager = shutil.which("avdmanager")
    if not avdmanager:
        cands = sorted(sdk.glob("cmdline-tools/*/bin/avdmanager"))
        avdmanager = str(cands[-1]) if cands else None
    if not avdmanager:
        print("找不到 avdmanager", file=sys.stderr)
        return 2

    subprocess.run([adb, "start-server"], check=False, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    devices = subprocess.run([adb, "devices"], stdout=subprocess.PIPE, text=True).stdout
    if any(line.strip() for line in devices.splitlines()[1:]):
        print("CI runner 上已有设备，拒绝修改设备设置", file=sys.stderr)
        return 2

    create = subprocess.run([avdmanager, "create", "avd", "--name", avd, "--package", args.image],
                            input="no\n", env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if create.returncode != 0:
        print(create.stdout, file=sys.stderr)
        (args.out / f"avd-create.log").write_text(create.stdout, encoding="utf-8")
        return 2

    emulator = None
    try:
        log = log_path.open("w", encoding="utf-8")
        emulator = subprocess.Popen(
            [str(sdk / "emulator" / "emulator"), "-avd", avd, "-port", "5554", "-no-window", "-no-audio",
             "-no-boot-anim", "-no-snapshot", "-gpu", "swiftshader_indirect", "-accel", "on",
             "-no-snapshot-save"],
            stdout=log, stderr=subprocess.STDOUT, env=env, text=True)
        booted = False
        for _ in range(72):
            if emulator.poll() is not None:
                break
            _, out = run([adb, "-s", SERIAL, "shell", "getprop", "sys.boot_completed"], timeout=10)
            if out.strip() == "1":
                booted = True
                break
            time.sleep(5)
        if not booted:
            print("模拟器没有完成启动", file=sys.stderr)
            return 2

        # 等包管理器可用再安装
        for _ in range(30):
            _, out = run([adb, "-s", SERIAL, "shell", "pm", "path", "android"], timeout=15)
            if "package:" in out:
                break
            time.sleep(2)

        for apk in (args.apk, args.test_apk):
            cmd = [adb, "-s", SERIAL, "install", "-r"]
            if args.api >= 23:
                cmd.append("-g")
            cmd.append(str(apk))
            rc, out = run(cmd, timeout=240)
            if rc != 0 or "Success" not in out:
                print(f"安装失败：{apk}\n{out[-800:]}", file=sys.stderr)
                return 2

        assert_msgs, infra = [], False
        expected_total = passed = 0
        for cls in classes:
            methods = expected_methods(cls, args.api)
            simple = cls.rsplit(".", 1)[-1]
            if methods is None:
                (args.out / f"{simple}.log").write_text(
                    f"[跳过] @SdkSuppress：API {args.api} 不适用本类\n", encoding="utf-8")
                print(f"API {args.api} 跳过 {simple}（@SdkSuppress 不适用）")
                continue
            expected_total += len(methods)
            cmd = [adb, "-s", SERIAL, "shell", "am", "instrument", "-w", "-r",
                   "-e", "cleanTestDevice", "yes", "-e", "class", cls, RUNNER]
            rc, out = run(cmd, timeout=240)
            (args.out / f"{simple}.log").write_text(out, encoding="utf-8")
            if rc == 124:
                print(f"::warning::{simple} 运行超时（240s）", file=sys.stderr)
                infra = True
                run([adb, "-s", SERIAL, "shell", "am", "force-stop", "com.RobinNotBad.BiliClient.test"], timeout=30)
                run([adb, "-s", SERIAL, "shell", "am", "force-stop", "com.RobinNotBad.BiliClient"], timeout=30)
                continue
            if "INSTRUMENTATION_CODE: -1" not in out:
                print(f"::warning::{simple} 没有正常收尾（无 INSTRUMENTATION_CODE: -1）", file=sys.stderr)
                infra = True
                continue
            status = {}
            fields = {}
            for line in out.splitlines():
                m = re.fullmatch(r"INSTRUMENTATION_STATUS: (class|test|stack)=(.*)", line)
                if m:
                    fields[m.group(1)] = m.group(2)
                m = re.fullmatch(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", line)
                if m:
                    code = int(m.group(1))
                    if code == 1:
                        continue
                    key = (fields.get("class", ""), fields.get("test", ""))
                    status[key] = code
            for method in methods:
                code = status.get((cls, method))
                if code == 0:
                    passed += 1
                else:
                    detail = first_error(out)
                    msg = f"{simple}#{method} [{describe(code)}]"
                    if detail:
                        msg += f"：{detail}"
                    assert_msgs.append(msg)
            # 出现失败后清理仪器/应用进程，避免拖累下一类
            if any(c not in (0, None) for c in status.values()):
                run([adb, "-s", SERIAL, "shell", "am", "force-stop", "com.RobinNotBad.BiliClient.test"], timeout=30)
                run([adb, "-s", SERIAL, "shell", "am", "force-stop", "com.RobinNotBad.BiliClient"], timeout=30)

        summary = [f"API {args.api}: 期望 {expected_total} 项，通过 {passed} 项"]
        if assert_msgs:
            summary.append("真实失败（断言/崩溃/未执行）：" + "；".join(assert_msgs))
        if infra:
            summary.append("存在基础设施层面的未完成项（超时/未正常收尾）")
        text = "\n".join(summary) + "\n"
        print(text, end="")
        (args.out / f"summary-api{args.api}.txt").write_text(text, encoding="utf-8")
        if assert_msgs:
            return 1
        if infra or passed != expected_total:
            return 2
        return 0
    finally:
        try:
            run([adb, "-s", SERIAL, "emu", "kill"], timeout=15)
        except Exception:
            pass
        if emulator is not None:
            try:
                emulator.send_signal(signal.SIGTERM)
                emulator.wait(timeout=15)
            except Exception:
                try:
                    emulator.kill()
                except Exception:
                    pass
        try:
            subprocess.run([avdmanager, "delete", "avd", "--name", avd], env=env, stdout=subprocess.DEVNULL,
                           stderr=subprocess.DEVNULL, timeout=60)
        except Exception:
            pass
        shutil.rmtree(avd_home, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
