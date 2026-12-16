"""P1 审计引擎验证：5 类故意异常测试夹具 + 合法风格差异反例 + 幂等性与 HTML 报告验证。"""
import copy
import json
import tempfile
import unittest
from pathlib import Path

import audit_engine
import inventory
import pairwise

VALID_PNG_HEADER = b"\x89PNG\r\n\x1a\n" + b"\x00" * 32


class AuditEngineTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.sources = {
            p.relative_to(inventory.JAVA).as_posix(): p.read_text(encoding="utf-8")
            for p in sorted(inventory.JAVA.rglob("*"))
            if p.suffix in {".kt", ".java"}
        }
        cls.styles, cls.layouts = inventory.resources()

    def _make_valid_device_obs(self, tmp_dir: Path):
        png = tmp_dir / "sample.png"
        png.write_bytes(VALID_PNG_HEADER)
        return {
            "L1.T01.downloads.pageTitle.energy.dark": dict(
                actual=26.0, declaredPx=26.0, unit="px", source="TextView.getTextSize",
                requireScreenshot=True, evidence=[str(png)], steps=["打开下载页"],
            ),
            "L1.T02.settings.card.energy.glass": dict(
                actual=-123456, nonGlassColor=-654321, unit="argb", source="MaterialCardView",
                statusOverride="pass", requireScreenshot=True, evidence=[str(png)], steps=["开关玻璃"],
            ),
            "L1.T03.settings.stroke.restore": dict(
                actual=0, baselineStrokePx=0, unit="px", source="MaterialCardView.getStrokeWidth",
                requireScreenshot=True, evidence=[str(png)], steps=["theme->bold->theme"],
            ),
            "L1.T03.settings.spacing.restore": dict(
                actual=1.0, unit="multiplier", source="TextView.getLineSpacingMultiplier",
                requireScreenshot=True, evidence=[str(png)], steps=["standard->compact->standard"],
            ),
            "L1.T04.switch.classic.class": dict(
                actual="SwitchMaterial", unit="class", source="View.getClass",
                requireScreenshot=True, evidence=[str(png)], steps=["切换经典"],
            ),
            "L1.GEOM.round.font2x.bounds": dict(
                windowWidth=466, windowHeight=466, bounds=[100, 100, 266, 80], marginPx=8,
                siblings=[dict(id="btnA", bounds=[100, 100, 120, 40]), dict(id="btnB", bounds=[230, 100, 120, 40])],
                requireScreenshot=True, evidence=[str(png)], steps=["圆屏2倍字号"],
            ),
            "L1.LIGHT.player.forceDark": dict(
                actual="UI_MODE_NIGHT_YES", unit="uiMode", source="Configuration.uiMode",
                requireScreenshot=True, evidence=[str(png)], steps=["亮色进播放器"],
            ),
        }

    def test_plan_is_deterministic_168_core_and_full_pairwise(self):
        plan1 = audit_engine.build_plan(self.sources, self.styles, self.layouts)
        plan2 = audit_engine.build_plan(self.sources, self.styles, self.layouts)
        self.assertEqual(plan1["coreCount"], 168)
        self.assertEqual([c["checkId"] for c in plan1["checks"]], [c["checkId"] for c in plan2["checks"]])
        self.assertEqual(len(plan1["checks"]), len({c["checkId"] for c in plan1["checks"]}))
        self.assertEqual(plan1["pairwise"]["uncoveredPairs"], [])
        self.assertGreater(plan1["pairwise"]["totalValidPairs"], 100)
        self.assertGreaterEqual(len(plan1["highRisk"]), 7)

    def test_fixture_1_unregistered_setting_node_fails(self):
        # 故意注入一个未在 ROLES 登记的新设置节点（匹配真实多行 Node 写法）
        bad_sources = copy.deepcopy(self.sources)
        tree_key = "activity/settings/AppearanceTree.kt"
        anchor = '        Node(\n            "ui_size",'
        injected = (
            '        Node(\n'
            '            "ghost_unregistered_node", GROUP_THEME, Kind.SWITCH,\n'
            '            R.string.section_ui_round, key = SettingsKeys.UI_STYLE, default = "false"\n'
            '        ),\n' + anchor
        )
        self.assertIn(anchor, bad_sources[tree_key])
        bad_sources[tree_key] = bad_sources[tree_key].replace(anchor, injected, 1)
        plan = audit_engine.build_plan(bad_sources, self.styles, self.layouts)
        res = audit_engine.evaluate_audit(plan, bad_sources, self.styles, self.layouts)
        row = next(r for r in res["results"] if r["checkId"] == "L0.registry.settings_mapped")
        self.assertEqual(row["status"], "fail")
        self.assertEqual(row["ruleRef"], "R-REG-001")
        self.assertIn("ghost_unregistered_node", row["reason"])
        self.assertEqual(res["coverage"]["verdict"], "FAILED")

    def test_fixture_1b_missing_theme_glass_overlay_fails(self):
        # 故意删除一个玻璃覆盖层，验证核心 168 矩阵能准确抓出缺失
        bad_styles = copy.deepcopy(self.styles)
        bad_styles.pop("GlassOverlay.Zhihu")
        plan = audit_engine.build_plan(self.sources, bad_styles, self.layouts)
        res = audit_engine.evaluate_audit(plan, self.sources, bad_styles, self.layouts)
        failed = [r for r in res["results"] if r["category"] == "core_matrix" and r["status"] == "fail"]
        # 1 个配色 × 3 风格 × 2 明暗 × 3 开启玻璃档 = 18 组必失败
        self.assertEqual(len(failed), 18)
        self.assertEqual(res["coverage"]["verdict"], "FAILED")

    def test_fixture_2_text_size_override_detected(self):
        with tempfile.TemporaryDirectory() as tmp:
            obs = self._make_valid_device_obs(Path(tmp))
            obs["L1.T01.downloads.pageTitle.energy.dark"]["actual"] = 28.0
            obs["L1.T01.downloads.pageTitle.energy.dark"]["declaredPx"] = 26.0
            plan = audit_engine.build_plan(self.sources, self.styles, self.layouts)
            res = audit_engine.evaluate_audit(plan, self.sources, self.styles, self.layouts, device_observations=obs)
            row = next(r for r in res["results"] if r["checkId"] == "L1.T01.downloads.pageTitle.energy.dark")
            self.assertEqual(row["status"], "fail")
            self.assertEqual(row["ruleRef"], "R-TYPO-001")
            self.assertIn("字号被覆盖", row["reason"])
            self.assertEqual(res["coverage"]["verdict"], "FAILED")

    def test_fixture_3_stroke_restore_failure_detected(self):
        with tempfile.TemporaryDirectory() as tmp:
            obs = self._make_valid_device_obs(Path(tmp))
            obs["L1.T03.settings.stroke.restore"]["actual"] = 4
            obs["L1.T03.settings.stroke.restore"]["baselineStrokePx"] = 0
            plan = audit_engine.build_plan(self.sources, self.styles, self.layouts)
            res = audit_engine.evaluate_audit(plan, self.sources, self.styles, self.layouts, device_observations=obs)
            row = next(r for r in res["results"] if r["checkId"] == "L1.T03.settings.stroke.restore")
            self.assertEqual(row["status"], "fail")
            self.assertEqual(row["ruleRef"], "R-INTERACT-STROKE")
            self.assertIn("描边恢复失败", row["reason"])

    def test_fixture_4_round_screen_overflow_and_overlap_detected(self):
        with tempfile.TemporaryDirectory() as tmp:
            obs = self._make_valid_device_obs(Path(tmp))
            # 故意把控件放到圆屏左上角外侧
            obs["L1.GEOM.round.font2x.bounds"]["bounds"] = [4, 4, 200, 60]
            plan = audit_engine.build_plan(self.sources, self.styles, self.layouts)
            res = audit_engine.evaluate_audit(plan, self.sources, self.styles, self.layouts, device_observations=obs)
            row = next(r for r in res["results"] if r["checkId"] == "L1.GEOM.round.font2x.bounds")
            self.assertEqual(row["status"], "fail")
            self.assertEqual(row["ruleRef"], "R-GEOM-ROUND")
            self.assertIn("圆屏越界", row["reason"])

            # 故意制造两个按钮重叠
            obs["L1.GEOM.round.font2x.bounds"]["bounds"] = [100, 100, 266, 80]
            obs["L1.GEOM.round.font2x.bounds"]["siblings"] = [
                dict(id="btnA", bounds=[100, 100, 150, 40]),
                dict(id="btnB", bounds=[200, 100, 150, 40]),
            ]
            res2 = audit_engine.evaluate_audit(plan, self.sources, self.styles, self.layouts, device_observations=obs)
            row2 = next(r for r in res2["results"] if r["checkId"] == "L1.GEOM.round.font2x.bounds")
            self.assertEqual(row2["status"], "fail")
            self.assertIn("控件遮挡", row2["reason"])

    def test_fixture_5_missing_screenshot_marks_evidence_incomplete(self):
        with tempfile.TemporaryDirectory() as tmp:
            obs = self._make_valid_device_obs(Path(tmp))
            obs["L1.T04.switch.classic.class"]["evidence"] = [str(Path(tmp) / "does-not-exist.png")]
            plan = audit_engine.build_plan(self.sources, self.styles, self.layouts)
            res = audit_engine.evaluate_audit(plan, self.sources, self.styles, self.layouts, device_observations=obs)
            row = next(r for r in res["results"] if r["checkId"] == "L1.T04.switch.classic.class")
            self.assertEqual(row["status"], "blocked")
            self.assertIn("证据不完整", row["reason"])
            self.assertTrue(res["coverage"]["evidenceIncomplete"])
            self.assertEqual(res["coverage"]["verdict"], "INCOMPLETE")

    def test_counterexample_allowed_style_differences_not_flagged(self):
        st1, msg1 = audit_engine.evaluate_style_difference("card", "strokeDp", "m3", 0, "energy", 1)
        st2, msg2 = audit_engine.evaluate_style_difference("switch", "widgetClass", "m3", "MaterialSwitch", "classic", "SwitchMaterial")
        st3, msg3 = audit_engine.evaluate_style_difference("button", "cornerRadiusDp", "m3", 6, "energy", 999)
        st_bad, msg_bad = audit_engine.evaluate_style_difference("card", "elevationDp", "m3", 0, "energy", 8)
        self.assertEqual(st1, "pass", msg1)
        self.assertEqual(st2, "pass", msg2)
        self.assertEqual(st3, "pass", msg3)
        self.assertEqual(st_bad, "fail", msg_bad)

    def test_end_to_end_bundle_and_offline_html_generation(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            obs = self._make_valid_device_obs(tmp_path)
            plan = audit_engine.build_plan(self.sources, self.styles, self.layouts)
            res = audit_engine.evaluate_audit(plan, self.sources, self.styles, self.layouts, device_observations=obs)
            out_dir = tmp_path / "run-001"
            manifest = audit_engine.write_audit_bundle(out_dir, plan, res, baseline_id="base-f4f6f36c")
            self.assertTrue((out_dir / "manifest.json").is_file())
            self.assertTrue((out_dir / "plan.json").is_file())
            self.assertTrue((out_dir / "results.jsonl").is_file())
            self.assertTrue((out_dir / "metrics.jsonl").is_file())
            html_file = out_dir / "index.html"
            self.assertTrue(html_file.is_file())
            html = html_file.read_text(encoding="utf-8")
            self.assertIn("RE:哔哩终端 外观主题离线审计报告", html)
            self.assertIn("同组件跨主题", html)
            self.assertIn("同主题跨屏幕", html)
            self.assertIn("同主题跨版本", html)
            # 确保零外链资源
            self.assertNotIn("https://", html)
            self.assertNotIn("http://", html)
            self.assertEqual(manifest["coverage"]["byLayer"]["static"]["passed"], 169)

    def test_import_showcase_sample_extracts_t01_and_t04_metrics(self):
        with tempfile.TemporaryDirectory() as tmp:
            sample = Path(tmp) / "showcase.json"
            sample.write_text(json.dumps({
                "api": 34, "model": "WearAVD",
                "config": {"scheme": "theme_classic_terminal", "uiStyle": "energy", "glassEnabled": False},
                "measured": {"titleDeclaredPx": 26.0, "titleActualPx": 28.0},
                "perfT04": {"resolveTotalNs": 1200, "traverseTotalNs": 8800, "totalRuntimeNs": 10000, "visitedViews": 42},
            }), encoding="utf-8")
            obs, metrics = audit_engine.import_showcase_sample(sample)
            self.assertIn("L1.T01.downloads.pageTitle.energy.dark", obs)
            self.assertEqual(obs["L1.T01.downloads.pageTitle.energy.dark"]["actual"], 28.0)
            self.assertEqual(len(metrics), 1)
            self.assertEqual(metrics[0]["visitedViews"], 42)


if __name__ == "__main__":
    unittest.main()
