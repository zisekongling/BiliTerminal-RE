import tempfile
import unittest
from pathlib import Path
from regression import ROOT, verify, recommend


class RegressionTest(unittest.TestCase):
    def test_gradle_reports(self):
        with tempfile.TemporaryDirectory() as root:
            folder = Path(root)
            report = folder / "TEST-Sample.xml"
            good = f'<testcase classname="{ROOT}Sample" name="ok"/>'
            skipped = f'<testcase classname="{ROOT}Sample" name="skip"><skipped/></testcase>'
            def write(body, tests=1, skips=0):
                report.write_text(f'<testsuite tests="{tests}" skipped="{skips}" failures="0" errors="0">'
                                  + body + '</testsuite>', encoding="utf-8")
            def check():
                return verify(folder, ["Sample#ok"])
            self.assertRaises(ValueError, check)
            for body, tests, skips in [("", 0, 0), (good, 2, 0), (good * 2, 2, 0),
                                       (skipped, 1, 1), (good.replace("/>", "><error/></testcase>"), 1, 0)]:
                write(body, tests, skips)
                self.assertRaises(ValueError, check)
            write(good + skipped, 2, 1)
            self.assertEqual(check(), 1)
            self.assertRaises(ValueError, verify, folder, ["Sample#skip"])

    def test_shared_paths_suggest_multiple_groups(self):
        self.assertGreaterEqual(len(recommend("player/DashPlaybackProxy.kt")), 2)
        self.assertEqual([], recommend("readme.md"))
