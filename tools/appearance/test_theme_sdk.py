"""作者工具链（init / inspect / diff / unpack）与校验对齐测试。"""
import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

import theme_pack


def _valid_dsl():
    return {
        "dslVersion": 2,
        "root": {
            "type": "column",
            "children": [
                {"type": "text", "text": "标题"},
                {"type": "slot", "slot": "page_body"},
                {"type": "button", "text": "返回", "action": "@action/back"},
            ],
        },
    }


def _make_source(root: Path, tid="org.example.demo", primary="#398BFF"):
    res = theme_pack.init_theme(root, tid, "演示主题", "测试作者")
    theme_path = root / "theme.json"
    theme = json.loads(theme_path.read_text(encoding="utf-8"))
    theme["colors"]["primary"] = primary
    theme["icons"] = {"btn_more": "assets/icons/more.svg"}
    theme["layouts"] = {"home.recommend": "layouts/home.recommend.json"}
    theme_path.write_text(json.dumps(theme, ensure_ascii=False, indent=2), encoding="utf-8")
    (root / "assets" / "icons").mkdir(parents=True, exist_ok=True)
    (root / "assets" / "icons" / "more.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="8"/></svg>',
        encoding="utf-8")
    (root / "layouts").mkdir(parents=True, exist_ok=True)
    (root / "layouts" / "home.recommend.json").write_text(
        json.dumps(_valid_dsl(), ensure_ascii=False), encoding="utf-8")
    return res


class ThemeSdkTest(unittest.TestCase):
    def test_init_creates_valid_minimal_theme_and_refuses_overwrite(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td) / "ocean"
            res = theme_pack.init_theme(root, "org.example.ocean", "深海", "作者")
            self.assertTrue(res["ok"])
            self.assertTrue((root / "manifest.json").is_file())
            self.assertTrue((root / "theme.json").is_file())
            self.assertTrue(theme_pack.validate_theme_path(root)["ok"])
            with self.assertRaises(FileExistsError):
                theme_pack.init_theme(root, "org.example.ocean", "深海", "作者")
            res2 = theme_pack.init_theme(root, "org.example.ocean", "深海 2", "作者", force=True)
            self.assertTrue(res2["ok"])
            manifest = json.loads((root / "manifest.json").read_text(encoding="utf-8"))
            self.assertEqual(manifest["name"], "深海 2")

    def test_init_rejects_invalid_id_without_writing(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td) / "bad"
            with self.assertRaises(ValueError):
                theme_pack.init_theme(root, "Bad Id", "坏主题", "作者")
            self.assertFalse(root.exists())

    def test_pack_inspect_unpack_roundtrip_and_diff_identical(self):
        with tempfile.TemporaryDirectory() as td:
            src = Path(td) / "src"
            _make_source(src)
            pkg = Path(td) / "demo.rebtheme"
            res = theme_pack.pack_directory(src, pkg)
            self.assertTrue(res["ok"])
            info = theme_pack.inspect_theme(pkg)
            self.assertTrue(info["ok"], info["errors"])
            self.assertEqual(info["id"], "org.example.demo")
            self.assertEqual(info["format"], "rebtheme")
            self.assertEqual(info["counts"]["layouts"], 1)
            self.assertEqual(info["counts"]["assets"], 1)
            self.assertEqual(info["counts"]["icons"], 1)
            self.assertEqual(info["layouts"], {"home.recommend": "layouts/home.recommend.json"})
            self.assertEqual(info["pages"], [])
            self.assertEqual([a["path"] for a in info["assets"]], ["assets/icons/more.svg"])
            self.assertIn("layouts/home.recommend.json", info["files"])
            # 目录摘要与包摘要一致
            dir_info = theme_pack.inspect_theme(src)
            self.assertEqual(dir_info["counts"], info["counts"])

            out = Path(td) / "unpacked"
            unpacked = theme_pack.unpack_rebtheme(pkg, out)
            self.assertTrue(unpacked["ok"])
            self.assertEqual(sorted(unpacked["files"]), info["files"])
            for name in info["files"]:
                self.assertEqual((src / name).read_bytes(), (out / name).read_bytes(), name)
            self.assertTrue(theme_pack.diff_themes(src, out)["identical"])
            self.assertTrue(theme_pack.diff_themes(pkg, out)["identical"])

    def test_diff_detects_theme_layout_and_asset_changes(self):
        with tempfile.TemporaryDirectory() as td:
            a = Path(td) / "a"
            b = Path(td) / "b"
            _make_source(a)
            _make_source(b, primary="#FF0000")
            theme_b = json.loads((b / "theme.json").read_text(encoding="utf-8"))
            theme_b["layouts"]["downloads.list"] = "layouts/downloads.list.json"
            (b / "theme.json").write_text(json.dumps(theme_b, ensure_ascii=False), encoding="utf-8")
            (b / "layouts" / "downloads.list.json").write_text(
                json.dumps(_valid_dsl(), ensure_ascii=False), encoding="utf-8")
            (b / "assets" / "icons" / "more.svg").unlink()
            (b / "assets" / "icons" / "other.svg").write_text("<svg></svg>", encoding="utf-8")

            diff = theme_pack.diff_themes(a, b)
            self.assertFalse(diff["identical"])
            paths = [c["path"] for c in diff["changes"]]
            self.assertIn("theme.colors.primary", paths)
            self.assertIn("theme.layouts.downloads.list", paths)
            statuses = {c["path"]: c["status"] for c in diff["layoutChanges"]}
            self.assertEqual(statuses.get("layouts/downloads.list.json"), "added")
            ast = {c["path"]: c["status"] for c in diff["assetChanges"]}
            self.assertEqual(ast.get("assets/icons/more.svg"), "removed")
            self.assertEqual(ast.get("assets/icons/other.svg"), "added")

    def test_validate_aligns_light_page_and_effects_ranges(self):
        manifest = {
            "schemaVersion": 1, "id": "org.example.bad", "name": "坏", "author": "作者",
            "version": "1.0.0", "requires": [], "optional": [], "supportedScopes": ["global"],
        }
        theme = {
            "colors": {"primary": "#112233"},
            "light": {"colors": {"primary": "not-a-color"}},
            "effects": {"backgroundScrimPercent": 150, "glassEnabled": "yes"},
            "pages": {
                "video.detail": {
                    "template": "compact",
                    "colors": {"primary": "#GGGGGG"},
                    "shapes": {"cardStrokeDp": "12dp"},
                    "effects": {"backgroundScrimPercent": -1},
                }
            },
        }
        errors, _ = theme_pack.validate_manifest_and_theme(manifest, theme)
        joined = "\n".join(errors)
        self.assertIn("light.colors.primary", joined)
        self.assertIn("theme.effects.backgroundScrimPercent", joined)
        self.assertIn("theme.effects.glassEnabled", joined)
        self.assertIn("pages.video.detail.colors.primary", joined)
        self.assertIn("pages.video.detail.shapes.cardStrokeDp", joined)
        self.assertIn("pages.video.detail.effects.backgroundScrimPercent", joined)

        ok_theme = {
            "colors": {"primary": "#112233"},
            "light": {"colors": {"primary": "#FFFFFF"}, "shapes": {"cardRadiusDp": "20dp"}},
            "effects": {"backgroundScrimPercent": 80, "glassEnabled": "@off",
                        "ambientGlowEnabled": False, "backgroundAsset": "assets/bg.png"},
            "pages": {"video.detail": {"colors": {"primary": "@inherit"}, "effects": {"glassEnabled": True}}},
        }
        errors2, _ = theme_pack.validate_manifest_and_theme(manifest, ok_theme)
        self.assertEqual(errors2, [])

    def test_invalid_inputs_are_reported_not_raised(self):
        with tempfile.TemporaryDirectory() as td:
            empty = Path(td) / "empty"
            empty.mkdir()
            res = theme_pack.validate_theme_path(empty)
            self.assertFalse(res["ok"])
            self.assertTrue(any("manifest.json" in e for e in res["errors"]))
            info = theme_pack.inspect_theme(empty)
            self.assertFalse(info["ok"])
            broken = Path(td) / "broken.rebtheme"
            broken.write_bytes(b"not a zip")
            res2 = theme_pack.validate_theme_path(broken)
            self.assertFalse(res2["ok"])
            self.assertIn("损坏", res2["errors"][0])
            info2 = theme_pack.inspect_theme(broken)
            self.assertFalse(info2["ok"])
            with self.assertRaises(ValueError):
                theme_pack.unpack_rebtheme(broken, Path(td) / "x")

    def test_unpack_refuses_nonempty_target_without_force(self):
        with tempfile.TemporaryDirectory() as td:
            src = Path(td) / "src"
            _make_source(src)
            pkg = Path(td) / "demo.rebtheme"
            theme_pack.pack_directory(src, pkg)
            out = Path(td) / "out"
            out.mkdir()
            (out / "keep.txt").write_text("mine", encoding="utf-8")
            with self.assertRaises(FileExistsError):
                theme_pack.unpack_rebtheme(pkg, out)
            self.assertEqual((out / "keep.txt").read_text(encoding="utf-8"), "mine")
            res = theme_pack.unpack_rebtheme(pkg, out, force=True)
            self.assertTrue(res["ok"])
            self.assertTrue((out / "manifest.json").is_file())
            self.assertTrue((out / "keep.txt").is_file())

    def test_cli_smoke_init_validate_inspect_diff(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td) / "cli"
            script = str(Path(theme_pack.__file__).resolve())

            def run(*args):
                return subprocess.run([sys.executable, "-X", "utf8", script, *args],
                                      capture_output=True, text=True, encoding="utf-8")

            r = run("init", str(root), "--id", "org.example.cli", "--name", "命令行", "--author", "作者")
            self.assertEqual(r.returncode, 0, r.stderr + r.stdout)
            self.assertEqual(json.loads(r.stdout)["id"], "org.example.cli")
            r = run("validate", str(root))
            self.assertEqual(r.returncode, 0, r.stdout)
            self.assertTrue(json.loads(r.stdout)["ok"])
            r = run("inspect", str(root))
            self.assertEqual(r.returncode, 0, r.stdout)
            self.assertEqual(json.loads(r.stdout)["counts"]["colors"], 2)
            pkg = Path(td) / "cli.rebtheme"
            r = run("pack", str(root), str(pkg))
            self.assertEqual(r.returncode, 0, r.stderr + r.stdout)
            self.assertTrue(zipfile.is_zipfile(pkg))
            r = run("diff", str(root), str(pkg))
            self.assertEqual(r.returncode, 0, r.stdout)
            self.assertTrue(json.loads(r.stdout)["identical"])
            other = Path(td) / "other"
            run("init", str(other), "--id", "org.example.other", "--name", "别的", "--author", "作者")
            r = run("diff", str(root), str(other))
            self.assertEqual(r.returncode, 1, r.stdout)
            self.assertFalse(json.loads(r.stdout)["identical"])


if __name__ == "__main__":
    unittest.main()
