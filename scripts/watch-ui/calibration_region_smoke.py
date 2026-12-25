"""Optional one-time production check for the real calibration guide and region overlay."""
import os
from pathlib import Path
import subprocess
import sys

from run_profile import PACKAGE, RUNNER, case_results

SUITE = PACKAGE + "CalibrationRegionJourneyTest"
CASES = [SUITE + "#" + name for name in (
    "skipIsOptionalAndDoesNotRepeatAfterRecreation",
    "realSettingsButtonShowsOnAnnouncementAndTapsPassThroughToClose")]
SIZES = {"round": ("466", "466"), "square": ("378", "496")}
SOURCE = Path(__file__).resolve().parents[2] / (
    "app/src/androidTest/java/com/RobinNotBad/BiliClient/uitest/CalibrationRegionJourneyTest.kt")


def check(shape, shard, variant, serial, output, *, call=subprocess.check_output):
    if not SOURCE.is_file() or shard != "0" or variant != "production":
        return 0
    if os.environ.get("GITHUB_ACTIONS") != "true" or serial != "emulator-5554" or shape not in SIZES:
        return 2
    adb = ["adb", "-s", serial]
    try:
        avd = call(adb + ["emu", "avd", "name"], text=True, timeout=15).splitlines()
        if not avd or avd[0].strip() != "watch-ui-" + shape:
            raise ValueError("unexpected AVD")
        w, h = SIZES[shape]
        log = call(adb + ["shell", "am", "instrument", "-w", "-r", "-e", "class", SUITE,
                          "-e", "cleanTestDevice", "yes", "-e", "watchShape", shape,
                          "-e", "watchWidthPx", w, "-e", "watchHeightPx", h, RUNNER],
                   text=True, errors="replace", stderr=subprocess.STDOUT, timeout=105)
    except (OSError, subprocess.SubprocessError, ValueError) as exc:
        log = f"环境错误：{exc}\n{getattr(exc, 'output', '')}"
        status = 2
    else:
        status = max(case_results(log, CASES).values())
    dest = Path(output) / f"calibration-region-{shape}.log"
    dest.write_text(log, encoding="utf-8")
    if status:
        print(f"::error::校准建议/跨页选区测试未完整通过：{dest.name}")
    return status


if __name__ == "__main__":
    raise SystemExit(check(*sys.argv[1:]))
