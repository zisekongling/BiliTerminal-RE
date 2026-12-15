"""检查已配置的设备，再运行手表 UI 测试；不安装、不改 wm、不清数据。"""
import argparse
import csv
import json
from pathlib import Path
import re
import subprocess
import sys

MATRIX = Path(__file__).resolve().parents[2] / "app/src/test/resources/watch-ui/device-profiles.tsv"
PACKAGE = "com.RobinNotBad.BiliClient.uitest."
DEFAULT_CASE = PACKAGE + "WatchBarsTest#downloadBars"
PAGE_ROSTER = Path(__file__).with_name("page-roster.json")
RUNNER = "com.RobinNotBad.BiliClient.test/androidx.test.runner.AndroidJUnitRunner"


def load_profiles():
    with MATRIX.open(encoding="utf-8", newline="") as fp:
        rows = list(csv.DictReader(fp, delimiter="\t"))
    profiles = {row["id"]: row for row in rows}
    if not profiles or len(profiles) != len(rows):
        raise ValueError("配置为空或包含重复 ID")
    return profiles


def wm_value(output, label):
    """有覆盖值时必须用覆盖值，不能误按面板原始值开跑。"""
    for prefix in ("Override", "Physical"):
        match = re.search(rf"^{prefix} {label}:\s*(\d+(?:x\d+)?)\s*$", output, re.M)
        if match:
            return match.group(1)
    raise ValueError(f"读取 wm {label} 失败：{output.strip()}")


def case_results(output, selectors):
    """只接受带类名、方法名和终态的仪器事件。失败、漏测、环境错区分开来。"""
    states = {selector: 2 for selector in selectors}
    if not re.search(r"^INSTRUMENTATION_CODE: -1\s*$", output, re.M):
        return states
    seen, fields = set(), {}
    for line in output.splitlines():
        if match := re.fullmatch(r"INSTRUMENTATION_STATUS: (class|test|stack)=(.*)", line):
            fields[match[1]] = match[2]
        if match := re.fullmatch(r"INSTRUMENTATION_STATUS_CODE: ([-0-9]+)", line):
            selector = f'{fields.get("class", "")}#{fields.get("test", "")}'
            code = int(match[1])
            if selector in states and code <= 0:
                if selector in seen:
                    states[selector] = 2
                elif code == 0:
                    states[selector] = 0
                elif code in (-1, -2) and fields.get("stack", "").startswith(
                    ("java.lang.AssertionError:", "junit.framework.AssertionFailedError:")
                ):
                    states[selector] = 1
                seen.add(selector)
            fields = {}
    return states


def result_code(output, selector=DEFAULT_CASE):
    return case_results(output, [selector])[selector]


def load_required_cases(path=PAGE_ROSTER):
    roster = json.loads(path.read_text(encoding="utf-8"))
    selectors = [selector if "." in selector.partition("#")[0] else PACKAGE + selector
                 for page in roster for selector in page.get("tests", ())]
    if not selectors or len(selectors) != len(set(selectors)):
        raise ValueError("页面测试选择器为空或重复")
    return selectors


def command_args(profile, selectors=(DEFAULT_CASE,)):
    width, density = int(profile["width_px"]), int(profile["density_dpi"])
    # 等价于 Android 对正数的 Math.round，不使用 Python 的逢五取偶。
    width_dp = (width * 320 + density) // (2 * density)
    return [
        "-e", "class", ",".join(selectors), "-e", "cleanTestDevice", "yes",
        "-e", "watchShape", profile["shape"], "-e", "watchWidthDp", str(width_dp),
        "-e", "watchDpi", str(density), "-e", "watchWidthPx", str(width),
        "-e", "watchHeightPx", profile["height_px"],
    ]


def run_pages(profile, adb, selectors, extra_args=()):
    dims = f'{profile["width_px"]}x{profile["height_px"]}'
    size, density = wm_value(adb("wm", "size"), "size"), wm_value(adb("wm", "density"), "density")
    if (size, density) != (dims, profile["density_dpi"]):
        raise ValueError(f'设备配置不符：{size}/{density}，所选档为 {dims}/{profile["density_dpi"]}')
    output = adb("am", "instrument", "-w", "-r", *command_args(profile, selectors), *extra_args, RUNNER)
    print(output, end="" if output.endswith("\n") else "\n")
    return case_results(output, selectors)


def run(profile, adb, extra_args=()):
    return max(run_pages(profile, adb, load_required_cases(), extra_args).values())


def main():
    profiles = load_profiles()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--list", action="store_true", help="列出设备档位")
    parser.add_argument("--profile", choices=profiles)
    parser.add_argument("--serial", help="测试设备 adb 序列号")
    parser.add_argument("--clean-device", action="store_true", help="确认测试机没有账号和用户缓存")
    args = parser.parse_args()
    if args.list:
        for name, profile in profiles.items():
            print(f'{name}: {profile["device_example"]} [{profile["density_basis"]}]')
        return 0
    if not args.profile or not args.serial or not args.clean_device:
        parser.error("需要 --profile、--serial 及 --clean-device")

    def adb(*parts):
        return subprocess.run(["adb", "-s", args.serial, "shell", *parts], check=True,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              encoding="utf-8", errors="replace", timeout=180).stdout

    try:
        return run(profiles[args.profile], adb)
    except (OSError, ValueError, subprocess.SubprocessError) as exc:
        print(f"测试未完成：{exc}", file=sys.stderr)
        if isinstance(exc, subprocess.CalledProcessError) and exc.output:
            print(exc.output, file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
