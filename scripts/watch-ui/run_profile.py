"""检查已配置的设备，再运行手表 UI 测试；不安装、不改 wm、不清数据。"""
import argparse
import csv
from pathlib import Path
import re
import subprocess
import sys

MATRIX = Path(__file__).resolve().parents[2] / "app/src/test/resources/watch-ui/device-profiles.tsv"
TEST_CLASS = "com.RobinNotBad.BiliClient.uitest.WatchBarsTest"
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


def result_code(output):
    # am instrument 在单测失败时也可能返回 shell exit 0；无结果/未跑也不算绿。
    if not re.search(r"^INSTRUMENTATION_CODE: -1\s*$", output, re.M):
        return 2
    if re.search(r"^FAILURES!!!\s*$", output, re.M):
        # 只把 WatchBarsTest 累积的布局断言当作产品红灯；异常/准备/清理失败另报。
        return 1 if re.search(r"^java\.lang\.AssertionError: \[", output, re.M) and (
            f"at {TEST_CLASS}.watchTopSelectionAndExpandedCacheBars(" in output
        ) else 2
    return 0 if re.search(r"^OK \(1 test\)\s*$", output, re.M) else 2


def command_args(profile):
    width, density = int(profile["width_px"]), int(profile["density_dpi"])
    # 等价于 Android 对正数的 Math.round，不使用 Python 的逢五取偶。
    width_dp = (width * 320 + density) // (2 * density)
    return [
        "-e", "class", TEST_CLASS, "-e", "cleanTestDevice", "yes",
        "-e", "watchShape", profile["shape"], "-e", "watchWidthDp", str(width_dp),
        "-e", "watchDpi", str(density), "-e", "watchWidthPx", str(width),
        "-e", "watchHeightPx", profile["height_px"],
    ]


def run(profile, adb, extra_args=()):
    dims = f'{profile["width_px"]}x{profile["height_px"]}'
    size, density = wm_value(adb("wm", "size"), "size"), wm_value(adb("wm", "density"), "density")
    if (size, density) != (dims, profile["density_dpi"]):
        raise ValueError(f'设备配置不符：{size}/{density}，所选档为 {dims}/{profile["density_dpi"]}')
    output = adb("am", "instrument", "-w", "-r", *command_args(profile), *extra_args, RUNNER)
    print(output, end="" if output.endswith("\n") else "\n")
    return result_code(output)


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
