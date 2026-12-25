"""Run focused real-view geometry checks once, before the normal emulator sweep."""
import os
from pathlib import Path
import struct
import subprocess
import sys
import zlib

from run_profile import PACKAGE, RUNNER, case_results

SUITE = PACKAGE + "RoundReadingDeviceTest"
CASES = [SUITE + "#" + name for name in (
    "longAnnouncementKeepsWidthAndReachesLastLine", "lastChoiceIsVisibleAndTouchable")]
SIZES = {"round": ("466", "466"), "square": ("378", "496")}
APP = "com.RobinNotBad.BiliClient"
LAYOUT_CASES = {
    "square": [PACKAGE + "RoundedMenuHeaderDeviceTest#" + method for method in (
        "menuTitleAndClockAvoidCornersWithoutAnEmptyHeaderStrip",
        "asyncBarWithActionInsteadOfClockKeepsItsOriginalInsets")],
    "round": [PACKAGE + "StrictPlayerArcDeviceTest#scrollShowsCurvedEndButtonAndTapOpensItsCard"],
}


def valid_round_png(data):
    """Accept only intact original 466x466 PNG bytes, not shell errors or thumbnails."""
    if not isinstance(data, bytes) or not data.startswith(b"\x89PNG\r\n\x1a\n"):
        return False
    offset = 8
    first = True
    image_data = False
    while offset + 12 <= len(data):
        size = struct.unpack_from(">I", data, offset)[0]
        end = offset + 12 + size
        if end > len(data):
            return False
        kind = data[offset+4:offset+8]
        chunk = data[offset+8:offset+8+size]
        crc = struct.unpack_from(">I", data, offset+8+size)[0]
        if (zlib.crc32(kind + chunk) & 0xffffffff) != crc:
            return False
        if first:
            if kind != b"IHDR" or size != 13 or struct.unpack_from(">II", chunk) != (466, 466):
                return False
            first = False
        if kind == b"IDAT":
            image_data = True
        if kind == b"IEND":
            return size == 0 and end == len(data) and image_data
        offset = end
    return False


def collect_round_announcements(adb, output, announcement_passed, *, call=subprocess.check_output):
    """Diagnostic only. Announcement geometry is still independently gated by its real test."""
    notes = ["API34 round: 466x466, actual calibrated ShowTextActivity",
             "window = PixelCopy from app surface; screen = whole compositor, may include system overlays"]
    missing_window = False
    if announcement_passed:
        for frame in ("first", "last"):
            for source in ("window", "screen"):
                name = f"round-announcement-{frame}-{source}.png"
                try:
                    data = call(adb + ["exec-out", "run-as", APP, "cat", f"files/watch-ui/{name}"],
                                timeout=15, stderr=subprocess.PIPE)
                    if not valid_round_png(data):
                        raise ValueError("invalid or non-466x466 PNG")
                    (Path(output) / name).write_bytes(data)
                    notes.append(f"{name}: OK (466x466, original bytes)")
                except (OSError, ValueError, subprocess.SubprocessError) as exc:
                    notes.append(f"{name}: unavailable ({type(exc).__name__})")
                    if source == "window":
                        missing_window = True
    else:
        notes.append("Announcement test did not pass; no screenshot certified or retrieved.")
        missing_window = True
    (Path(output) / "round-announcement-capture.log").write_text("\n".join(notes) + "\n", encoding="utf-8")
    if missing_window:
        print("::warning::公告窗口截图不完整，查看 round-announcement-capture.log；独立于布局测试结果")
    return not missing_window


def check(shape, shard, variant, serial, output, *, call=subprocess.check_output):
    if shard != "0" or variant != "production":
        return 0
    if os.environ.get("GITHUB_ACTIONS") != "true" or serial != "emulator-5554" or shape not in SIZES:
        return 2
    adb = ["adb", "-s", serial]
    try:
        avd = call(adb + ["emu", "avd", "name"], text=True, timeout=15).splitlines()
        if not avd or avd[0].strip() != "watch-ui-" + shape:
            raise ValueError("unexpected AVD")
        w, h = SIZES[shape]
        capture = ["-e", "captureRoundAnnouncement", "yes"] if shape == "round" else []
        log = call(adb + ["shell", "am", "instrument", "-w", "-r", "-e", "class", SUITE,
                          "-e", "cleanTestDevice", "yes", "-e", "watchShape", shape,
                          "-e", "watchWidthPx", w, "-e", "watchHeightPx", h] + capture + [RUNNER],
                   text=True, errors="replace", stderr=subprocess.STDOUT, timeout=105)
    except (OSError, subprocess.SubprocessError, ValueError) as exc:
        log = f"环境错误：{exc}\n{getattr(exc, 'output', '')}"
        status = 2
    else:
        status = max(case_results(log, CASES).values())
    dest = Path(output) / f"round-reading-{shape}.log"
    dest.write_text(log, encoding="utf-8")
    if status:
        print(f"::error::公告/选项实际 View 测试未完整通过：{dest.name}")
    if shape == "round":
        collect_round_announcements(adb, output, case_results(log, CASES)[CASES[0]] == 0, call=call)
    return status


def check_region_if_present(shape, shard, variant, serial, output, *,
                            root=Path(__file__).resolve().parents[2],
                            call=subprocess.run):
    # The recommendation/overlay work is a separate PR. Don't require its tests
    # before it lands; when present, both the registration and test must be present.
    if shard != "0" or variant != "production":
        return 0
    if os.environ.get("GITHUB_ACTIONS") != "true" or serial != "emulator-5554" or shape not in SIZES:
        return 2
    script = root / "scripts/watch-ui/calibration_region_smoke.py"
    suite = root / "app/src/androidTest/java/com/RobinNotBad/BiliClient/uitest/CalibrationRegionJourneyTest.kt"
    if not script.is_file() and not suite.is_file():
        return 0
    if not script.is_file() or not suite.is_file():
        print("::error::校准推荐/区域测试登记不完整")
        return 2
    try:
        result = call([sys.executable, str(script), shape, shard, variant, serial, output],
                      timeout=135, check=False)
    except (OSError, subprocess.SubprocessError) as exc:
        print(f"::error::校准推荐/区域测试未完成：{exc}")
        return 2
    if result.returncode not in (0, 1, 2):
        print(f"::error::校准推荐/区域测试异常退出：{result.returncode}")
        return 2
    return result.returncode


def check_layout(shape, shard, variant, serial, output, *, call=subprocess.check_output):
    # 在已有 square-0 / round-0 AVD 上分别测试校准圆角顶栏与播放器弧形热区；
    # 不启动新模拟器，不在其他分片或实验包上重复。实际类/方法必须运行到成功终态。
    if shard != "0" or variant != "production":
        return 0
    if os.environ.get("GITHUB_ACTIONS") != "true" or serial != "emulator-5554" or shape not in LAYOUT_CASES:
        return 2
    adb = ["adb", "-s", serial]
    expected = LAYOUT_CASES[shape]
    try:
        avd = call(adb + ["emu", "avd", "name"], text=True, timeout=15).splitlines()
        if not avd or avd[0].strip() != "watch-ui-" + shape:
            raise ValueError("unexpected AVD")
        w, h = SIZES[shape]
        # 显式选择方法名；遗漏、skip、环境异常、非唯一终态均不得算成功。
        log = call(adb + ["shell", "am", "instrument", "-w", "-r", "-e", "class", ",".join(expected),
                          "-e", "cleanTestDevice", "yes", "-e", "watchShape", shape,
                          "-e", "watchWidthPx", w, "-e", "watchHeightPx", h, RUNNER],
                   text=True, errors="replace", stderr=subprocess.STDOUT, timeout=105)
    except (OSError, subprocess.SubprocessError, ValueError) as exc:
        log = f"环境错误：{exc}\n{getattr(exc, 'output', '')}"
        status = 2
    else:
        status = max(case_results(log, expected).values())
    dest = Path(output) / f"round-layout-{shape}.log"
    dest.write_text(log, encoding="utf-8")
    if status:
        print(f"::error::圆角顶栏或弧形播放器实际 View 测试未完整通过：{dest.name}")
    return status


def run_combined(shape, shard, variant, serial, output, *,
                 reading=check, region=check_region_if_present, layout=check_layout):
    # 即使前面的实际页面测试失败，也继续其他项目；CI 仍记录最坏结果。
    args = (shape, shard, variant, serial, output)
    reader_status = reading(*args)
    region_status = region(*args)
    layout_status = layout(*args)
    return max(reader_status, region_status, layout_status)


if __name__ == "__main__":
    raise SystemExit(run_combined(*sys.argv[1:]))
