import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from calibration_region_smoke import CASES, SUITE, check


def event(case, code):
    cls, method = case.split("#")
    return (f"INSTRUMENTATION_STATUS: class={cls}\nINSTRUMENTATION_STATUS: test={method}\n"
            f"INSTRUMENTATION_STATUS: stack=java.lang.AssertionError: region\n"
            f"INSTRUMENTATION_STATUS_CODE: {code}\n")


class CalibrationRegionSmokeTest(unittest.TestCase):
    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    def test_no_source_no_adb_invocation(self):
        def invocation(*args, **kwargs):
            self.fail("Skip must never invoke adb")
        with tempfile.TemporaryDirectory() as tmp:
            with patch("calibration_region_smoke.SOURCE", Path(tmp) / "absent.kt"):
                self.assertEqual(0, check("square", "0", "production", "emulator-5554", tmp,
                                          call=invocation))

    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    def test_only_one_suite_per_representative_shape(self):
        for shape, w, h in (("round", "466", "466"), ("square", "378", "496")):
            calls = []
            def invoke(args, **unused):
                calls.append(args)
                return ("watch-ui-" + shape + "\nOK\n" if "emu" in args else
                        "".join(event(c, 0) for c in CASES) + "INSTRUMENTATION_CODE: -1\n")
            with tempfile.TemporaryDirectory() as tmp:
                for variant in ("experiment", "production"):
                    for shard in ("0", "1", "2"):
                        self.assertEqual(0, check(shape, shard, variant, "emulator-5554", tmp, call=invoke))
                self.assertTrue((Path(tmp) / f"calibration-region-{shape}.log").is_file())
            self.assertEqual(2, len(calls))
            self.assertIn(SUITE, calls[1])
            self.assertIn(w, calls[1])
            self.assertIn(h, calls[1])

    @patch.dict(os.environ, {"GITHUB_ACTIONS": "true"})
    @patch("builtins.print", lambda *args, **kwargs: None)
    def test_no_green_for_incomplete_failed_or_unsafe_runs(self):
        end = "INSTRUMENTATION_CODE: -1\n"
        with tempfile.TemporaryDirectory() as tmp:
            for log, expected in (
                    (end, 2), (event(CASES[0], 0) + end, 2),
                    (event(CASES[0], -2) + event(CASES[1], 0) + end, 1)):
                def invoke(args, **unused):
                    return "watch-ui-round" if "emu" in args else log
                self.assertEqual(expected, check("round", "0", "production", "emulator-5554", tmp, call=invoke))
            def timeout(*args, **kwargs):
                raise subprocess.TimeoutExpired("adb", 105)
            self.assertEqual(2, check("round", "0", "production", "emulator-5554", tmp, call=timeout))
            self.assertEqual(2, check("round", "0", "production", "emulator-5554", tmp,
                                      call=lambda *a, **k: "wrong avd"))
            self.assertEqual(2, check("round", "0", "production", "physical", tmp, call=timeout))
            with patch.dict(os.environ, {"GITHUB_ACTIONS": "false"}):
                self.assertEqual(2, check("square", "0", "production", "emulator-5554", tmp, call=timeout))
