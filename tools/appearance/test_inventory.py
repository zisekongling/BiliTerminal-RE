"""P0 清单、覆盖来源和证据完整性检查。"""
import io
import tarfile
import tempfile
import unittest
from pathlib import Path

import capture
import inventory


class InventoryTest(unittest.TestCase):
    def test_nodes_and_settings(self):
        files = {}
        for sub in ("activity/settings/AppearanceTree.kt", "util/SettingsKeys.kt",
                    "ui/appearance/CardStrokeStyle.kt", "ui/appearance/BackgroundImage.kt"):
            files[sub] = (inventory.JAVA / sub).read_text(encoding="utf-8")
        nodes = inventory.settings_inventory(files)
        self.assertEqual(nodes["card_stroke"]["default"], "theme")
        self.assertEqual(nodes["card_stroke"]["keys"]["CardStrokeStyle.KEY"], "ui_card_stroke")
        self.assertEqual(len(nodes["padding"]["keys"]), 3)
        self.assertEqual(nodes["bg_scrim"]["default"], "50")
        self.assertTrue(all(v["role"] and v["control"] for v in nodes.values()))

    def test_matrix_add_scheme(self):
        sources = {"activity/settings/SettingGroupActivity.kt":
                   "Options.THEME -> listOf(a) to listOf(ColorScheme.PINK)",
                   "ui/appearance/ColorScheme.kt": 'const val PINK = "pink"\nconst val BLUE = "blue"'}
        for module, keys in [("UiStyle", "ABC"), ("ColorMode", "XY"), ("GlassPreset", "PQR")]:
            sources[f"ui/appearance/{module}.kt"] = (
                "val VALUES = listOf(" + ",".join(keys) + ")\n" +
                "\n".join(f'const val {k} = "{k}"' for k in keys))
        self.assertEqual(len(inventory.matrix(sources)), 24)
        sources["activity/settings/SettingGroupActivity.kt"] = (
            "Options.THEME -> listOf(a,b) to listOf(ColorScheme.PINK,ColorScheme.BLUE)")
        self.assertEqual(len(inventory.matrix(sources)), 48)

    def test_style_candidates(self):
        styles, layouts = inventory.resources()
        self.assertNotIn("ThemeOverlay.ReBili.UiStyle.Energy", styles)
        self.assertIn("ThemeOverlay.ReBili.UiStyle.Classic", styles)
        self.assertTrue(any(v["role"] == "@style/TextAppearance.ReBili.PageTitle"
                            for views in layouts.values() for v in views))

    def test_analyze_findings_t01_to_t04(self):
        sources = {
            sub: (inventory.JAVA / sub).read_text(encoding="utf-8")
            for sub in (
                "ui/appearance/AppearanceManager.kt",
                "ui/appearance/AppearanceApplier.kt",
                "ui/appearance/ClassicSwitchFactory.kt",
            )
        }
        styles, layouts = inventory.resources()
        findings = inventory.analyze_findings(sources, styles, layouts)
        self.assertTrue(findings["t01"]["energyRetired"])
        self.assertIsNone(findings["t01"]["energyDeclaredPageTitle"])
        self.assertGreaterEqual(findings["t01"]["withoutExplicitTextSize"], 50)
        self.assertEqual(findings["t02"]["conflictCount"], 0)
        missing_fields = {x["expectedField"] for x in findings["t03"]["missingInSnapshot"]}
        self.assertTrue({"cardStroke", "textLineSpacing", "videoCardStyle"}.issubset(missing_fields))
        self.assertTrue(findings["t04"]["hasPerfStatsHook"])
        self.assertIn("color_candidate", findings["literalSummary"])

    def test_incomplete_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            archive = Path(tmp) / "samples.tar"
            with tarfile.open(archive, "w") as output:
                info = tarfile.TarInfo("files/appearance-1/default-settings.json")
                info.size = 2
                output.addfile(info, io.BytesIO(b"{}"))
            with self.assertRaisesRegex(ValueError, "缺少证据"):
                capture.unpack(archive)


if __name__ == "__main__":
    unittest.main()
