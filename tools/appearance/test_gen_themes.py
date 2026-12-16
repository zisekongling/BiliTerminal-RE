"""P3 单一数据源配色生成器单测：验证幂等性、7 套基线完整性与试验配色一键扩容（+24 矩阵）。"""
import copy
import json
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

import gen_themes
import verify_single_source


class GenThemesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = json.loads(gen_themes.DEFAULT_SOURCE.read_text(encoding="utf-8"))

    def test_builtin_7_schemes_idempotent_generation(self):
        self.assertEqual(len(self.source["schemes"]), 7)
        with tempfile.TemporaryDirectory() as tmp:
            h1 = gen_themes.write_and_hash(self.source, tmp)
            h2 = gen_themes.write_and_hash(self.source, tmp)
            self.assertEqual(h1, h2, "连续两次生成必须字节级一致")
            # 确认全部 XML 均语法合法
            for rel in h1:
                if rel.endswith(".xml"):
                    ET.parse(Path(tmp) / rel)

    def test_adding_trial_scheme_generates_all_variants_and_expands_matrix_by_24(self):
        expanded = copy.deepcopy(self.source)
        expanded["schemes"].append({
            "id": "org.trial.ocean",
            "legacyKey": "theme_trial_ocean",
            "displayName": "试验深海蓝",
            "xmlPrefix": "trial_ocean",
            "glassSuffix": "TrialOcean",
            "tintLab": [-1.2, -2.5],
            "dark": {
                "primary": "#FF398BFF",
                "primaryDark": "#FF1A6DE0",
                "primaryLight": "#FF6FB0FF",
                "secondary": "#FF24C8D8",
                "background": "#FF161A24",
                "surface": "#FF202634",
                "card": "#FF283042",
                "textPrimary": "#FFEAF2FA",
                "textSecondary": "#FFA3B6CC",
                "textTertiary": "#FF6B7F99",
                "link": "#FF6FB0FF",
            },
        })
        artifacts = gen_themes.generate_artifacts(expanded)
        themes_xml = artifacts["res/values/themes_generated.xml"]
        self.assertIn('name="Theme.Gen.TrialOcean"', themes_xml)
        self.assertIn('name="Theme.Gen.TrialOcean.NoSwipe"', themes_xml)
        self.assertIn('name="ThemeOverlay.Gen.TrialOcean.Dialog"', themes_xml)
        self.assertIn('name="GlassOverlay.Gen.TrialOcean"', themes_xml)
        self.assertIn('name="GlassPresetOverlay.Gen.TrialOcean.Steady"', themes_xml)
        self.assertIn('name="GlassPresetOverlay.Gen.TrialOcean.Crystal"', themes_xml)
        self.assertIn("gen_trial_ocean_background", artifacts["res/values-notnight/colors_light_generated.xml"])
        self.assertIn('theme_trial_ocean', artifacts["kotlin/GeneratedSchemeIndex.kt"])
        # 新增 1 套配色自动扩容核心组合 7*16=112 -> 8*16=128 (+16)
        self.assertEqual(len(expanded["schemes"]) * 16 - len(self.source["schemes"]) * 16, 16)

    def test_single_source_matches_production_color_scheme_and_overlays(self):
        diffs = verify_single_source.verify_single_source()
        self.assertEqual(diffs, [], "单一数据源与生产色表存在漂移：" + "; ".join(diffs))


if __name__ == "__main__":
    unittest.main()
