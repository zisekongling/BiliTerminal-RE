import os
from pathlib import Path
import struct
import subprocess
import tempfile
import unittest
import zlib
from unittest.mock import patch

from round_reading_smoke import (CASES, LAYOUT_CASES, check, check_layout, check_region_if_present, collect_round_announcements,
                                 run_combined, valid_round_png)


def event(case, code):
    cls, method = case.split("#")
    return (f"INSTRUMENTATION_STATUS: class={cls}\nINSTRUMENTATION_STATUS: test={method}\n"
            f"INSTRUMENTATION_STATUS: stack=java.lang.AssertionError: bounds\n"
            f"INSTRUMENTATION_STATUS_CODE: {code}\n")


def fake_png(w=466, h=466):
    # Valid small uniform fixture for the binary collector tests; not a device screenshot.
    def chunk(kind, body):
        return (struct.pack(">I", len(body)) + kind + body +
                struct.pack(">I", zlib.crc32(kind + body) & 0xffffffff))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 0, 0, 0, 0)) +
            chunk(b"IDAT", zlib.compress(b"\0" * (w+1) * h)) + chunk(b"IEND", b""))


class ReadingSmokeTest(unittest.TestCase):
    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    def test_runs_exactly_one_suite_on_each_original_profile(self):
        for shape in ("round", "square"):
            calls = []
            def invoke(args, **unused):
                calls.append(args)
                if "exec-out" in args:
                    return fake_png()
                return ("watch-ui-" + shape + "\nOK\n" if "emu" in args else
                        "".join(event(c, 0) for c in CASES) + "INSTRUMENTATION_CODE: -1\n")
            with tempfile.TemporaryDirectory() as tmp:
                for variant in ("experiment", "production"):
                    for shard in ("0", "1", "2"):
                        self.assertEqual(0, check(shape, shard, variant, "emulator-5554", tmp, call=invoke))
                self.assertTrue((Path(tmp) / f"round-reading-{shape}.log").is_file())
                captures = sorted(Path(tmp).glob("round-announcement-*.png"))
                if shape == "round":
                    self.assertEqual(4, len(captures))
                    self.assertTrue(all(f.read_bytes() == fake_png() for f in captures))
                    self.assertIn("original bytes", (Path(tmp) / "round-announcement-capture.log").read_text())
                else:
                    self.assertEqual([], captures)
            self.assertEqual(6 if shape == "round" else 2, len(calls))
            self.assertEqual(shape == "round", "captureRoundAnnouncement" in calls[1])
            self.assertIn("466" if shape == "round" else "378", calls[1])

    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_missing_failed_and_environment_error_are_not_successes(self):
        end = "INSTRUMENTATION_CODE: -1\n"
        with tempfile.TemporaryDirectory() as tmp:
            for log, expected in ((end, 2), (event(CASES[0], 0) + end, 2),
                                  (event(CASES[0], -2) + event(CASES[1], 0) + end, 1)):
                def invoke(args, **unused):
                    if "exec-out" in args:
                        return fake_png()
                    return "watch-ui-round" if "emu" in args else log
                self.assertEqual(expected, check("round","0","production","emulator-5554",tmp,call=invoke))
            def timeout(*args, **kwargs):
                raise subprocess.TimeoutExpired("adb", 105)
            self.assertEqual(2, check("round","0","production","emulator-5554",tmp,call=timeout))
            self.assertEqual(2, check("round","0","production","emulator-5554",tmp,call=lambda *a,**k:"wrong avd"))


class RoundAnnouncementCaptureTest(unittest.TestCase):
    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_exact_dimensions_crc_and_truncation(self):
        proof = fake_png()
        self.assertTrue(valid_round_png(proof))
        self.assertFalse(valid_round_png(fake_png(465, 466)))
        self.assertFalse(valid_round_png(proof[:-8]))
        self.assertFalse(valid_round_png(proof[:-1] + b"X"))
        self.assertFalse(valid_round_png("cat: file missing"))
        self.assertFalse(valid_round_png(b"not a png"))

    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_failed_announcement_does_not_pull_stale_capture(self):
        with tempfile.TemporaryDirectory() as tmp:
            def must_not_run(*a, **k):
                self.fail("must not retrieve screenshots if the announcement test failed")
            self.assertFalse(collect_round_announcements(["adb"], tmp, False, call=must_not_run))
            self.assertEqual([], list(Path(tmp).glob("*.png")))
            self.assertIn("not pass", (Path(tmp) / "round-announcement-capture.log").read_text())

    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_window_capture_failure_is_distinct_from_optional_display(self):
        with tempfile.TemporaryDirectory() as tmp:
            def get_partial(args, **unused):
                if args[-1].endswith("-last-window.png"):
                    return b"bad data"
                if args[-1].endswith("-screen.png"):
                    raise subprocess.CalledProcessError(1, args)
                return fake_png()
            self.assertFalse(collect_round_announcements(["adb"], tmp, True, call=get_partial))
            self.assertEqual(1, len(list(Path(tmp).glob("*.png"))))
            self.assertTrue((Path(tmp) / "round-announcement-first-window.png").is_file())
            self.assertIn("last-window.png: unavailable", (Path(tmp) / "round-announcement-capture.log").read_text())

    @patch("builtins.print", lambda *args, **kwargs: None)
    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    def test_screenshot_failure_does_not_change_core_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            def invoke(args, **unused):
                if "exec-out" in args:
                    raise subprocess.TimeoutExpired("adb", 15)
                if "emu" in args:
                    return "watch-ui-round"
                return "".join(event(c, 0) for c in CASES) + "INSTRUMENTATION_CODE: -1\n"
            self.assertEqual(0, check("round","0","production","emulator-5554",tmp,call=invoke))
            self.assertIn("window.png: unavailable", (Path(tmp) / "round-announcement-capture.log").read_text())
            self.assertEqual([], list(Path(tmp).glob("*.png")))


class OptionalRegionSmokeTest(unittest.TestCase):
    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_absent_optional_suite_skips_and_partial_registration_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            script = root / "scripts/watch-ui/calibration_region_smoke.py"
            suite = root / "app/src/androidTest/java/com/RobinNotBad/BiliClient/uitest/CalibrationRegionJourneyTest.kt"
            def no_run(*args, **kwargs):
                self.fail("must not invoke an absent or partial suite")
            def run():
                return check_region_if_present("round", "0", "production", "emulator-5554", tmp,
                                               root=root, call=no_run)
            self.assertEqual(0, run())
            script.parent.mkdir(parents=True)
            script.touch()
            self.assertEqual(2, run())
            script.unlink()
            suite.parent.mkdir(parents=True)
            suite.touch()
            self.assertEqual(2, run())

    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_only_calls_full_overlay_suite_once_per_shape_and_propagates_failures(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in ("scripts/watch-ui/calibration_region_smoke.py",
                         "app/src/androidTest/java/com/RobinNotBad/BiliClient/uitest/CalibrationRegionJourneyTest.kt"):
                p = root / name
                p.parent.mkdir(parents=True)
                p.touch()
            calls = []
            def invoke(args, **kwargs):
                calls.append((args, kwargs))
                return subprocess.CompletedProcess(args, 1)
            for shape in ("round", "square"):
                for shard in ("0", "1", "2"):
                    for variant in ("production", "experiment"):
                        status = check_region_if_present(shape, shard, variant, "emulator-5554", tmp,
                                                         root=root, call=invoke)
                        self.assertEqual(1 if shard == "0" and variant == "production" else 0, status)
            self.assertEqual(2, len(calls))
            for shape, (args, kwargs) in zip(("round", "square"), calls):
                self.assertEqual([shape,"0","production","emulator-5554",tmp], args[-5:])
                self.assertFalse(kwargs["check"])
            self.assertEqual(2, check_region_if_present("round", "0", "production", "bad-device", tmp,
                                                       root=root, call=invoke))
            self.assertEqual(2, len(calls))
            def timeout(*args, **kwargs):
                raise subprocess.TimeoutExpired("python", 135)
            self.assertEqual(2, check_region_if_present("round", "0", "production", "emulator-5554", tmp,
                                                       root=root, call=timeout))

    def test_all_suites_run_and_worst_result_is_retained(self):
        for c, b, d in [(0, 0, 0), (0, 1, 0), (1, 0, 2), (2, 1, 1), (1, 2, 0), (0, 0, 2)]:
            ran = []
            def reader(*args):
                ran.append("C")
                return c
            def region(*args):
                ran.append("B")
                return b
            def layout(*args):
                ran.append("D")
                return d
            self.assertEqual(max(c,b,d), run_combined("round","0","production","emulator-5554","out",
                                                     reading=reader,region=region,layout=layout))
            self.assertEqual(["C","B","D"], ran)


class LayoutSmokeTest(unittest.TestCase):
    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    def test_selects_expected_methods_once_per_existing_production_avd(self):
        for shape in ("square", "round"):
            calls = []
            def invoke(args, **unused):
                calls.append(args)
                if "emu" in args:
                    return f"watch-ui-{shape}\nOK\n"
                return "".join(event(case, 0) for case in LAYOUT_CASES[shape]) + "INSTRUMENTATION_CODE: -1\n"
            with tempfile.TemporaryDirectory() as tmp:
                for shard in ("0", "1", "2"):
                    for variant in ("production", "experiment"):
                        self.assertEqual(0, check_layout(shape, shard, variant, "emulator-5554", tmp, call=invoke))
                self.assertTrue((Path(tmp) / f"round-layout-{shape}.log").is_file())
                self.assertEqual(2, len(calls))
                command = calls[1]
                expected = ",".join(LAYOUT_CASES[shape])
                self.assertIn(expected, command)
                self.assertEqual(["-e", "class", expected], command[8:11])
                self.assertIn("cleanTestDevice", command)
                self.assertIn(shape, command)

    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_skipped_missing_failed_duplicate_and_wrong_avd_cannot_pass(self):
        end = "INSTRUMENTATION_CODE: -1\n"
        for shape in ("square", "round"):
            with tempfile.TemporaryDirectory() as tmp:
                cases = LAYOUT_CASES[shape]
                others = "".join(event(case, 0) for case in cases[1:])
                expected = cases[0]
                for log, status in (
                    (others + end, 2),
                    (event(expected, -3) + others + end, 2),
                    (event(expected, -4) + others + end, 2),
                    (event(expected, -2) + others + end, 1),
                    (event(expected, 0) + event(expected, 0) + others + end, 2),
                    (event(expected, 0) + others, 2),
                ):
                    def invoke(args, **unused):
                        return "watch-ui-" + shape if "emu" in args else log
                    self.assertEqual(status, check_layout(shape, "0", "production", "emulator-5554", tmp, call=invoke))
                self.assertEqual(2, check_layout(shape, "0", "production", "emulator-5554", tmp,
                                                 call=lambda *a, **k: "wrong-avd"))
                def timeout(*args, **kwargs):
                    raise subprocess.TimeoutExpired("adb", 15)
                self.assertEqual(2, check_layout(shape, "0", "production", "emulator-5554", tmp, call=timeout))
