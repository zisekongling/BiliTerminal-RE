import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from ci_profiles import check_calibration_journey


class CalibrationGateTest(unittest.TestCase):
    def drive(self, second):
        calls, phases = [], []

        def adb(*cmd):
            calls.append(cmd)
            if cmd[:2] == ("pm", "clear"):
                return "Success"
            if cmd[:2] == ("settings", "get"):
                return "2.0"
            return ""

        def run(_, __, selectors, extra_args=()):
            if not extra_args:
                self.assertTrue(selectors[0].endswith("#controlsFollowHostAcrossFourStyles"))
                return {selectors[0]: 0}
            phase = extra_args[-1]
            phases.append(phase)
            return {selectors[0]: 0 if phase == "save" else second}
        with tempfile.TemporaryDirectory() as d, patch("ci_profiles.wait_for_configuration"), patch(
                "ci_profiles.run_pages", side_effect=run):
            result = check_calibration_journey(adb, "square", Path(d))
        self.assertEqual(phases, ["save", "reopen"])
        self.assertTrue(any(c[:2] == ("am", "force-stop") for c in calls))
        return result

    def test_both_processes_pass(self):
        self.assertTrue(self.drive(0))

    def test_missing_second_process_fails(self):
        self.assertFalse(self.drive(2))
