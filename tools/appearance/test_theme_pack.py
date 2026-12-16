"""`.rebtheme` 打包器与安全校验测试（路径穿越、重复文件、可执行代码、压缩炸弹、越权与脱敏）。"""
import io
import json
import unittest
import zipfile

import build_examples
import theme_pack


def _build_zip(entries):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for name, content in entries:
            data = content.encode("utf-8") if isinstance(content, str) else content
            zf.writestr(name, data)
    return buf.getvalue()


VALID_MANIFEST = {
    "schemaVersion": 1,
    "id": "org.example.ocean",
    "name": "深海",
    "author": "测试作者",
    "version": "1.0.0",
    "extends": "builtin.material3",
    "requires": ["colors.semantic"],
    "optional": ["effects.glass"],
    "supportedScopes": ["global", "page"],
}

VALID_THEME = {
    "colors": {"primary": "#398BFF", "secondary": "#24C8D8"},
    "shapes": {"cardRadiusDp": "12dp", "cardStrokeDp": "1dp"},
    "typography": {"pageTitleSp": "14sp", "lineSpacingMultiplier": 0.95},
}


class ThemePackSecurityTest(unittest.TestCase):
    def test_valid_minimal_rebtheme_passes(self):
        raw = _build_zip([
            ("manifest.json", json.dumps(VALID_MANIFEST)),
            ("theme.json", json.dumps(VALID_THEME)),
        ])
        res = theme_pack.validate_rebtheme_zip(raw)
        self.assertTrue(res["ok"], res["errors"])

    def test_rejects_path_traversal_and_absolute_path(self):
        raw = _build_zip([
            ("manifest.json", json.dumps(VALID_MANIFEST)),
            ("theme.json", json.dumps(VALID_THEME)),
            ("../evil.txt", "boom"),
            ("/etc/passwd", "boom"),
        ])
        res = theme_pack.validate_rebtheme_zip(raw)
        self.assertFalse(res["ok"])
        self.assertTrue(any("穿越" in e for e in res["errors"]))
        self.assertTrue(any("绝对路径" in e for e in res["errors"]))

    def test_rejects_duplicate_entries(self):
        raw = _build_zip([
            ("manifest.json", json.dumps(VALID_MANIFEST)),
            ("theme.json", json.dumps(VALID_THEME)),
            ("theme.json", json.dumps(VALID_THEME)),
        ])
        res = theme_pack.validate_rebtheme_zip(raw)
        self.assertFalse(res["ok"])
        self.assertTrue(any("重复条目" in e for e in res["errors"]))

    def test_rejects_executable_code_files(self):
        for bad in ("classes.dex", "plugin.apk", "libhack.so", "script.js", "run.lua"):
            raw = _build_zip([
                ("manifest.json", json.dumps(VALID_MANIFEST)),
                ("theme.json", json.dumps(VALID_THEME)),
                (bad, b"fake"),
            ])
            res = theme_pack.validate_rebtheme_zip(raw)
            self.assertFalse(res["ok"], f"{bad} 必须被拒绝")
            self.assertTrue(any("可执行" in e for e in res["errors"]))

    def test_rejects_zip_bomb_high_compression_ratio(self):
        # 2MB 全零压缩后极小，触发压缩比炸弹拦截
        raw = _build_zip([
            ("manifest.json", json.dumps(VALID_MANIFEST)),
            ("theme.json", json.dumps(VALID_THEME)),
            ("assets/pad.txt", b"0" * (2 * 1024 * 1024)),
        ])
        res = theme_pack.validate_rebtheme_zip(raw)
        self.assertFalse(res["ok"])
        self.assertTrue(any("压缩炸弹" in e for e in res["errors"]))

    def test_rejects_self_cycle_unknown_required_cap_and_cross_page_action(self):
        bad_manifest = dict(VALID_MANIFEST, extends=VALID_MANIFEST["id"], requires=["unknown.exec"])
        bad_theme = dict(VALID_THEME, pages={"home.recommend": {"addActions": ["watch_later"], "hiddenComponents": ["back_button"]}})
        errors, _ = theme_pack.validate_manifest_and_theme(bad_manifest, bad_theme)
        self.assertTrue(any("循环继承" in e for e in errors))
        self.assertTrue(any("未知必需能力" in e for e in errors))
        self.assertTrue(any("禁止新增功能入口" in e for e in errors))
        self.assertTrue(any("禁止隐藏必留返回入口" in e for e in errors))

    def test_rejects_sensitive_export_leak(self):
        bad_theme = dict(VALID_THEME, meta={"cookie": "SESSDATA=secret", "bg": "/storage/emulated/0/DCIM/me.jpg"})
        errors, _ = theme_pack.validate_manifest_and_theme(VALID_MANIFEST, bad_theme)
        self.assertTrue(any("敏感字段" in e for e in errors))

    def test_all_seven_example_rebthemes_pack_and_validate(self):
        import tempfile
        with tempfile.TemporaryDirectory() as tmp:
            summary = build_examples.build_all_examples(tmp)
            self.assertEqual(len(summary), 9)
            self.assertTrue(all(item["ok"] for item in summary))
            self.assertEqual(len({item["id"] for item in summary}), 9)

    def test_rejects_invalid_layout_dsl_node_and_action(self):
        manifest = dict(VALID_MANIFEST, requires=["layout.dsl_v2"])
        theme = dict(VALID_THEME, layouts={"home.recommend": "layouts/home.json"})
        bad_dsl = {"dslVersion": 2, "root": {"type": "webview", "action": "@action/evil"}}
        raw = _build_zip([
            ("manifest.json", json.dumps(manifest)),
            ("theme.json", json.dumps(theme)),
            ("layouts/home.json", json.dumps(bad_dsl)),
        ])
        res = theme_pack.validate_rebtheme_zip(raw)
        self.assertFalse(res["ok"])
        self.assertTrue(any("不支持的节点类型" in e for e in res["errors"]))


if __name__ == "__main__":
    unittest.main()
