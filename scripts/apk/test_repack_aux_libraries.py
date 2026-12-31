import io
import os
from pathlib import Path
import shutil
import tempfile
import unittest
import zipfile
from repack_aux_libraries import repack, validate_input

TARGET = "lib/armeabi-v7a/libbrotli.so"


class RepackTests(unittest.TestCase):
    def make(self, options=None):
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=1) as z:
            z.writestr("AndroidManifest.xml", b"<manifest/>")
            z.writestr(TARGET, bytes(range(256)) * 4096)
            z.writestr("lib/armeabi-v7a/libijkplayer.so", b"unchanged" * 1024)
            if options:
                options(z)
        return stream.getvalue()

    def test_refuses_v1(self):
        with zipfile.ZipFile(io.BytesIO(self.make(lambda z: z.writestr("META-INF/CERT.SF", b"x")))) as z:
            with self.assertRaisesRegex(ValueError, "v1-signed"):
                validate_input(z)

    def test_refuses_v2(self):
        data = self.make()
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            # Start-of-central-directory offset is interpreted by ZipFile.
            # Simulate the footer the reader checks, independently of zip signing tools.
            memory = z.fp
            memory.seek(z.start_dir - 16)
            memory.write(b"APK Sig Block 42")
            with self.assertRaisesRegex(ValueError, "signing block"):
                validate_input(z)

    def test_refuses_stored_native(self):
        def stored(z):
            z.writestr("lib/x86/libother.so", b"x", compress_type=zipfile.ZIP_STORED)
        with zipfile.ZipFile(io.BytesIO(self.make(stored))) as z:
            with self.assertRaisesRegex(ValueError, "non-DEFLATE"):
                validate_input(z)

    def test_repack_before_signing(self):
        za = os.environ.get("ZIPALIGN") or shutil.which("zipalign")
        if not za or not shutil.which("zip"):
            self.skipTest("set ZIPALIGN to an SDK zipalign and install Info-ZIP")
        with tempfile.TemporaryDirectory() as t:
            p = Path(t)
            source, out = p / "unsigned.apk", p / "out.apk"
            original = self.make()
            source.write_bytes(original)
            count, saved = repack(source, out, za)
            self.assertEqual(count, 1)
            self.assertGreater(saved, 0)
            self.assertEqual(original, source.read_bytes())
            out2 = p / "second.apk"
            repack(source, out2, za)
            self.assertEqual(out.read_bytes(), out2.read_bytes())
            with self.assertRaises(FileExistsError):
                repack(source, out, za)


if __name__ == "__main__":
    unittest.main()
