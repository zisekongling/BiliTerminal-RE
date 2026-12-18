"""宿主打包器和运行时必须对同一份声明给出显式的成功或失败。"""
import unittest
from theme_pack import validate_manifest_and_theme


class ScrollOverlayPackageTest(unittest.TestCase):
    manifest = {"schemaVersion": 1, "id": "org.test.scroll", "name": "随行",
                "version": "1", "author": "测试", "requires": ["page.scroll_overlay_v1"]}

    def test_supported(self):
        errors, _ = validate_manifest_and_theme(self.manifest, {"scrollOverlay": {"actions": ["top", "menu"]}})
        self.assertFalse(errors, errors)

    def test_rejects_hidden_or_invalid_overlay(self):
        for manifest, fields in ((dict(self.manifest, requires=[]), {}), (self.manifest, {"status": "messages"}),
                                 (self.manifest, {"endPaddingDp": True}), (self.manifest, {"run": "code"})):
            with self.subTest(fields=fields):
                errors, _ = validate_manifest_and_theme(manifest, {"scrollOverlay": fields})
                self.assertTrue(errors)
