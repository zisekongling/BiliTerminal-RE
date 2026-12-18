"""公开 src/main 独立验收：实际 Activity/XML 必须提供契约所列页的原生页头。"""
from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET

from native_frame import CAPABILITY, DOCKABLE, PAGES, PREFIX, validate_native_frame

MAIN = Path(__file__).resolve().parents[2] / "app" / "src" / "main"
ANDROID = "{http://schemas.android.com/apk/res/android}"


class NativeFramePublicCoverageTest(unittest.TestCase):
    def test_opt_in_public_pages_resolve_to_real_native_xml(self):
        found = set()
        for file in (MAIN / "java/com/RobinNotBad/BiliClient/activity").rglob("*.kt"):
            code = file.read_text(encoding="utf-8")
            chosen = re.search(r'override val appearancePageId\s*:\s*String\??\s*=\s*"([^"]+)"', code)
            if not chosen or chosen[1] not in PAGES:
                continue
            page = chosen[1]
            self.assertNotIn("override val allowDslPageRewrite: Boolean = false", code, page)
            res = re.search(r"(?:setContentView\(|asyncInflate\(|override fun contentLayoutRes\(\): Int = )R\.layout\.(\w+)", code)
            if res:
                layout = res[1]
            elif ": RefreshListActivity()" in code:
                layout = "activity_simple_refresh"
            else:
                self.assertIn(": RefreshMainActivity()", code, page)
                layout = "activity_simple_main_refresh"
            xml = ET.parse(MAIN / "res" / "layout" / (layout + ".xml")).getroot()
            head = [v for v in xml if v.get(ANDROID + "id") == "@+id/top"]
            self.assertEqual(len(head), 1, (page, layout))
            self.assertTrue(list(head[0]), (page, layout, "header must be native ViewGroup"))
            if page in DOCKABLE:
                self.assertEqual(xml.tag, "RelativeLayout", page)
                self.assertEqual(head[0].get(ANDROID + "layout_alignParentTop"), "true", page)
                for node in xml:
                    if node is not head[0]:
                        self.assertEqual(node.get(ANDROID + "layout_below"), "@id/top", (page, node.tag))
            found.add(page)
        self.assertEqual(found, set(PAGES))

    def test_explicit_registration_is_separate_from_sensitive_or_wildcard_targets(self):
        def problems(name):
            target = PREFIX + name
            doc = {"dslVersion": 2, "target": target, "root": {
                "type": "column", "children": [{"type": "slot", "slot": "header"}, {"type": "slot", "slot": "body"}]
            }}
            return validate_native_frame(doc, target, [CAPABILITY])
        self.assertEqual(problems("ext.example.catalog"), [])
        for name in ("page.default", "message.private", "disguise.calculator", "ext.*.catalog", "ext.example."):
            self.assertTrue(problems(name), name)
