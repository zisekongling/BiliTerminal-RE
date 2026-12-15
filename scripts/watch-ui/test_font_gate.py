from collections import Counter
import unittest
import xml.etree.ElementTree as ET
from font_gate import scan


class FontGateTest(unittest.TestCase):
    def xml(self, children):
        return '<LinearLayout xmlns:a="http://schemas.android.com/apk/res/android" xmlns:c="http://schemas.android.com/apk/res-auto" xmlns:tools="http://schemas.android.com/tools">' + children + '</LinearLayout>'

    def count(self, children):
        return scan('app/src/main/res/layout/watch.xml', self.xml(children))

    def test_legacy_does_not_fail_but_new_duplicate_does(self):
        before = self.count('<TextView a:textSize="12sp"/>')
        after = self.count('<TextView a:textSize="12sp"/><TextView a:textSize="12sp"/>')
        self.assertEqual(Counter(), before - before)
        self.assertEqual(1, (after - before).total())

    def test_new_size_and_new_id_cannot_hide_behind_removals(self):
        for new in ['<TextView a:id="@+id/bar" a:textSize="14sp"/>', '<TextView a:id="@+id/other" a:textSize="12sp"/>']:
            with self.subTest(new=new):
                self.assertEqual(1, (self.count(new) - self.count('<TextView a:id="@+id/bar" a:textSize="12sp"/>')).total())

    def test_resources_preview_and_comments_are_not_runtime_literals(self):
        self.assertFalse(self.count('<!-- 13sp --><TextView a:textSize="@dimen/text_topbar" tools:textSize="16sp"/>'
                                    '<TextView a:textSize="?attr/textAppearanceBodySmall"/>'))

    def test_auto_size_and_bad_units_are_seen(self):
        self.assertEqual(3, self.count('<TextView a:textSize="13dp" c:autoSizeMinTextSize="8sp" '
                                       'a:autoSizeMaxTextSize="12.5sp"/>').total())

    def test_invalid_xml_fails_closed(self):
        with self.assertRaises(ET.ParseError):
            self.count('<TextView>')


if __name__ == '__main__':
    unittest.main()
