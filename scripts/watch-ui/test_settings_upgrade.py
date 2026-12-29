import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from ci_profiles import check_settings_upgrade


class SettingsUpgradeGateTest(unittest.TestCase):
    def check_result(self, shape, code, glass_code=0, initial_scale="1.0"):
        scale = "0.75" if shape == "round" else "2.0"
        current = {"font_scale": initial_scale}
        puts = []

        def adb(*args):
            if args[:2] == ("pm", "clear"):
                return "Success"
            if args[:2] == ("settings", "get"):
                return current["font_scale"]
            if args[:2] == ("settings", "put"):
                current["font_scale"] = args[-1]
                puts.append(args[-1])
            return ""

        def run(profile, device, cases):
            self.assertEqual(2, len(cases))
            self.assertTrue(cases[0].endswith("#retiredCalibrationIsAbsentAndOldDataUntouched"))
            self.assertTrue(cases[1].endswith("#confirmBeforeWritingCancelBackAndDisableWithoutPrompt"))
            return {case: result for case, result in zip(cases, [code, glass_code]) if result is not None}

        with tempfile.TemporaryDirectory() as path, patch("ci_profiles.wait_for_configuration"), patch(
                "ci_profiles.run_pages", side_effect=run):
            ok = check_settings_upgrade(adb, shape, Path(path))
        self.assertEqual([scale, initial_scale], puts)
        self.assertEqual(initial_scale, current["font_scale"])
        return ok

    def test_requires_an_actual_pass_on_each_shape(self):
        for shape in ("round", "square"):
            self.assertTrue(self.check_result(shape, 0))
            self.assertFalse(self.check_result(shape, 1))
            self.assertFalse(self.check_result(shape, None))
            self.assertFalse(self.check_result(shape, 0, 1))
            self.assertFalse(self.check_result(shape, 0, None))
