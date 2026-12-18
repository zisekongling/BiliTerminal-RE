import io
import json
import unittest
import zipfile
from theme_pack import validate_rebtheme_zip

class NoticeHostPackageTests(unittest.TestCase):
    def archive(self, spec, required=("notice.presentation_v1",)):
        manifest = dict(id="org.example.notice", schemaVersion=1, name="notice", author="test", version="1", requires=list(required))
        blob=io.BytesIO()
        with zipfile.ZipFile(blob, "w") as out:
            out.writestr("manifest.json",json.dumps(manifest))
            out.writestr("theme.json",json.dumps({"noticePresentation":spec}))
        return validate_rebtheme_zip(blob.getvalue())

    def test_accepts_static_but_no_authors_content_or_callbacks(self):
        self.assertTrue(self.archive({"form":"banner","unreadHint":False})["ok"])
        for key in ("body","onClick","origin","url","action","read","sender","durationMs","hide"):
            with self.subTest(key=key):
                self.assertFalse(self.archive({"form":"banner", key:"x"})["ok"])
        self.assertFalse(self.archive({"form":"banner"},required=())["ok"])

    def test_not_invisible_or_shortened(self):
        for bad in ({"form":"badge"}, {"form":"capsule","background":"#00112233"}, {"form":"capsule","timing":0},
                    {"form":"capsule","edge":None}, {"form":"banner","unreadHint":1}):
            self.assertFalse(self.archive(bad)["ok"])
