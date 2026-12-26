import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from ci_profiles import check_settings_upgrade


class SettingsUpgradeGateTest(unittest.TestCase):
    def check_result(self, shape, code):
        scale = "0.75" if shape == "round" else "2.0"
        def adb(*args):
            if args[:2] == ("pm", "clear"):
                return "Success"
            if args[:2] == ("settings", "get"):
                return scale
            return ""
        def run(profile, device, cases):
            self.assertEqual(1, len(cases))
            self.assertTrue(cases[0].endswith("#retiredCalibrationIsAbsentAndOldDataUntouched"))
            return {} if code is None else {cases[0]: code}
        with tempfile.TemporaryDirectory() as path, patch("ci_profiles.wait_for_configuration"), patch(
                "ci_profiles.run_pages", side_effect=run):
            return check_settings_upgrade(adb, shape, Path(path))

    def test_requires_an_actual_pass_on_each_shape(self):
        for shape in ("round", "square"):
            self.assertTrue(self.check_result(shape, 0))
            self.assertFalse(self.check_result(shape, 1))
            self.assertFalse(self.check_result(shape, None))
