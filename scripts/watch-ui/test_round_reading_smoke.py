import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from round_reading_smoke import CASES, check, check_region_if_present, run_combined


def event(case, code):
    cls, method = case.split("#")
    return (f"INSTRUMENTATION_STATUS: class={cls}\nINSTRUMENTATION_STATUS: test={method}\n"
            f"INSTRUMENTATION_STATUS: stack=java.lang.AssertionError: bounds\n"
            f"INSTRUMENTATION_STATUS_CODE: {code}\n")


class ReadingSmokeTest(unittest.TestCase):
    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    def test_runs_exactly_one_suite_on_each_original_profile(self):
        for shape in ("round", "square"):
            calls = []
            def invoke(args, **unused):
                calls.append(args)
                return ("watch-ui-" + shape + "\nOK\n" if "emu" in args else
                        "".join(event(c, 0) for c in CASES) + "INSTRUMENTATION_CODE: -1\n")
            with tempfile.TemporaryDirectory() as tmp:
                for variant in ("experiment", "production"):
                    for shard in ("0", "1", "2"):
                        self.assertEqual(0, check(shape, shard, variant, "emulator-5554", tmp, call=invoke))
                self.assertTrue((Path(tmp) / f"round-reading-{shape}.log").is_file())
            self.assertEqual(2, len(calls))
            self.assertIn("466" if shape == "round" else "378", calls[1])

    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_missing_failed_and_environment_error_are_not_successes(self):
        end = "INSTRUMENTATION_CODE: -1\n"
        with tempfile.TemporaryDirectory() as tmp:
            for log, expected in ((end, 2), (event(CASES[0], 0) + end, 2),
                                  (event(CASES[0], -2) + event(CASES[1], 0) + end, 1)):
                def invoke(args, **unused):
                    return "watch-ui-round" if "emu" in args else log
                self.assertEqual(expected, check("round","0","production","emulator-5554",tmp,call=invoke))
            def timeout(*args, **kwargs):
                raise subprocess.TimeoutExpired("adb", 105)
            self.assertEqual(2, check("round","0","production","emulator-5554",tmp,call=timeout))
            self.assertEqual(2, check("round","0","production","emulator-5554",tmp,call=lambda *a,**k:"wrong avd"))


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

    def test_both_suites_run_and_worst_result_is_retained(self):
        for c, b in [(0, 0), (0, 1), (1, 0), (2, 1), (1, 2)]:
            ran = []
            def reader(*args):
                ran.append("C")
                return c
            def region(*args):
                ran.append("B")
                return b
            self.assertEqual(max(c,b), run_combined("round","0","production","emulator-5554","out",
                                                   reading=reader,region=region))
            self.assertEqual(["C","B"], ran)
