import unittest

from theme_pack import validate_manifest_and_theme


class HardwareInputPackTests(unittest.TestCase):
    def test_strict_optional_contract(self):
        manifest = {"schemaVersion": 1, "id": "org.example.crown", "name": "例", "version": "1",
                    "author": "RE", "optional": ["input.hardware_v1"]}
        for theme in ({}, {"hardwareInput": {"listStepDp": 96, "playerSeekSeconds": 1, "playerDpad": "focus"}}):
            self.assertEqual(([], []), validate_manifest_and_theme(manifest, theme))
        for bad in ({}, {"listStepDp": False}, {"playerSeekSeconds": 11}, {"playerDpad": "volume"},
                    {"keyCode": 4}):
            self.assertTrue(validate_manifest_and_theme(manifest, {"hardwareInput": bad})[0])
        self.assertTrue(validate_manifest_and_theme(dict(manifest, optional=[]), {"hardwareInput": {"listStepDp": 16}})[0])
