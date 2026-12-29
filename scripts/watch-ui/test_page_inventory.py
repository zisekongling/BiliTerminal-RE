import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from page_inventory import check, discover, main

NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'
HEADER = '<View android:id="@+id/top"/>'
BAR = '<Button android:id="@+id/confirm" android:layout_alignParentBottom="true"/>'
BASE = '<RelativeLayout ' + NS + '>{}</RelativeLayout>'


class PageInventoryTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def put(self, path, text):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8")

    def source(self, name, code, variant="main"):
        self.put(f"app/src/{variant}/java/sample/{name}.kt", code)

    def xml(self, name, body, variant="main", configuration="layout"):
        self.put(f"app/src/{variant}/res/{configuration}/{name}.xml", BASE.format(body))

    def test_candidates_resolve_include_and_subclass_instead_of_counting_layout(self):
        self.xml("activity_sample", HEADER + '<include layout="@layout/shared_footer"/>')
        self.xml("shared_footer", BAR)
        self.source("SampleActivity", "open class SampleActivity : Base() { val x = R.layout.activity_sample }")
        self.source("FolderActivity", "class FolderActivity : SampleActivity()")
        self.assertEqual({"FolderActivity": ["activity_sample"], "SampleActivity": ["activity_sample"]},
                         discover(self.root))

    def test_variants_stay_separate_and_lookalike_cell_controls_are_excluded(self):
        self.xml("activity_split", HEADER)
        self.xml("activity_split", BAR, configuration="layout-land")
        self.xml("activity_content", HEADER + "<ScrollView>" + BAR + "</ScrollView>")
        self.xml("cell_fake", HEADER + BAR)
        self.xml("test_fixture", HEADER + BAR, variant="androidTest")
        self.assertEqual({}, discover(self.root))

    def test_shared_layout_without_footer_does_not_hide_other_shared_candidates(self):
        self.xml("activity_simple_refresh", HEADER)
        self.xml("activity_simple_main_refresh", HEADER + '<ViewStub android:layout="@layout/shared_footer"/>')
        self.xml("shared_footer", BAR)
        self.source("SampleActivity", """
            class SampleActivity : Base() {
                val layouts = listOf(R.layout.activity_simple_refresh, R.layout.activity_simple_main_refresh)
                val button = R.id.confirm
            }
        """)
        self.assertEqual({"SampleActivity": ["activity_simple_main_refresh"]}, discover(self.root))

    def test_shared_layout_requires_runtime_activation_on_concrete_host(self):
        self.xml("activity_simple_refresh", HEADER + '<View android:id="@+id/manageBar"/>')
        self.source("RefreshListActivity", "open class RefreshListActivity : Base() { val x = R.layout.activity_simple_refresh }")
        self.source("TopOnlyActivity", "class TopOnlyActivity : RefreshListActivity() { /* R.id.manageBar */ }")
        self.source("HistoryActivity", "class HistoryActivity : RefreshListActivity() { val bar = R.id.manageBar }")
        self.assertEqual({"HistoryActivity": ["activity_simple_refresh"]}, discover(self.root))

    def test_shared_layout_expands_viewstub_and_ignores_footerless_shared_layout(self):
        self.xml("activity_simple_refresh", HEADER + '<ViewStub android:id="@+id/manageBarStub" android:layout="@layout/list_manage_bar"/>')
        self.xml("list_manage_bar", '<LinearLayout android:id="@+id/manageBar"/>')
        self.xml("activity_simple_main_refresh", HEADER)
        self.source("RefreshListActivity", "open class RefreshListActivity : Base() { val x = R.layout.activity_simple_refresh }")
        self.source("EmptyRefreshActivity", "class EmptyRefreshActivity : Base() { val x = R.layout.activity_simple_main_refresh }")
        self.source("ManageActivity", "class ManageActivity : RefreshListActivity() { val bar = R.id.manageBar }")
        self.assertEqual({"ManageActivity": ["activity_simple_refresh"]}, discover(self.root))

    def test_code_created_footer_cannot_escape_review_by_renaming_view(self):
        self.source("FloatingActivity", """
            class FloatingActivity : Base() {
                fun makeBar() { RoundBottomBar.inset(this, newlyCreatedView) }
            }
        """)
        self.assertEqual({"FloatingActivity": ["runtime:RoundBottomBar"]}, discover(self.root))

    def test_unmapped_layout_is_not_silently_ignored(self):
        self.xml("activity_unmapped", HEADER + BAR)
        self.assertIn("layout:activity_unmapped", discover(self.root))

    def test_roster_new_obsolete_and_blocked_status_are_not_product_red(self):
        self.xml("activity_missing", HEADER + BAR)
        row = {"id": "layout:activity_missing", "activity": "MissingActivity", "states": ["展开"], "blocker": "缺夹具"}
        self.assertEqual(([], []), check(discover(self.root), [row])[:2])
        self.assertEqual((["layout:activity_missing"], []), check(discover(self.root), [])[:2])
        self.put("roster.json", json.dumps([row]))
        args = ["page_inventory.py", "check", "--repo", str(self.root), "--roster", str(self.root / "roster.json")]
        with contextlib.redirect_stdout(io.StringIO()), patch("sys.argv", args + ["--require-complete"]):
            self.assertEqual(3, main())
        with self.assertRaises(ValueError):
            check(discover(self.root), [row | {"tests": ["sample.Runner#test"]}])
