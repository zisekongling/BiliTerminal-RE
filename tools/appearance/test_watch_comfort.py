"""对外的 ZIP 校验须与安卓导入器使用相同能力声明与字段边界。"""
import json
import unittest

import theme_pack
from test_theme_pack import VALID_MANIFEST, _build_zip


class WatchComfortPackageTest(unittest.TestCase):
    def validate(self, block, *, declare=True):
        manifest = dict(VALID_MANIFEST, optional=["watch.comfort_v1"] if declare else [])
        raw = _build_zip([("manifest.json", json.dumps(manifest)),
                          ("theme.json", json.dumps({"watchComfort": block}))])
        return theme_pack.validate_rebtheme_zip(raw)

    def test_valid_uses_optional_capability(self):
        for n in (0, 12, 24):
            self.assertTrue(self.validate({"roundInsetDp": n, "reduceMotion": True})["ok"])

    def test_invalid_values_do_not_silently_coerce(self):
        for value in (None, [], {"roundInsetDp": -1}, {"roundInsetDp": 25}, {"roundInsetDp": 0.5},
                      {"roundInsetDp": True}, {"highContrast": 1}, {"reduceMotion": "false"}, {"allowScripts": True}):
            with self.subTest(value=value):
                self.assertFalse(self.validate(value)["ok"])

    def test_requires_declaration(self):
        self.assertFalse(self.validate({}, declare=False)["ok"])
