import io
import os
from pathlib import Path
import shutil
import tempfile
import unittest
from unittest import mock
import zipfile
from repack_aux_libraries import check_extraction_policy, contents, repack, validate_input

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

    def test_manifest_extraction_policy(self):
        app = "  E: application (line=2)"
        attr = "\n    A: http://schemas.android.com/apk/res/android:extractNativeLibs(0x010104ea)="
        for value in ("true", "(type 0x12)0xffffffff"):
            check_extraction_policy(app + attr + value)
        check_extraction_policy(app)
        for tree in ("", app + attr + "false", app + attr + "@0x7f090001"):
            with self.assertRaises(ValueError):
                check_extraction_policy(tree)

    def test_all_packaged_abis_and_names(self):
        safe = ["lib/" + abi + "/" + so
                for abi in ("armeabi-v7a", "arm64-v8a", "x86")
                for so in ("libijkffmpeg.so", "libijksdl.so", "libbrotli.so", "libndkbitmap.so")]
        skipped = ["lib/x86_64/libijkffmpeg.so", "lib/x86/subdir/libtest.so",
                   "lib/x86/../libtest.so", "assets/libijkffmpeg.so"]
        def extra(z):
            for n in safe + skipped:
                if n != TARGET:
                    z.writestr(n, b"abc" * 4000)
        with zipfile.ZipFile(io.BytesIO(self.make(extra))) as z:
            names = set(validate_input(z))
            self.assertTrue(set(safe) <= names)
            self.assertFalse(set(skipped) & names)

    def test_split_apk_and_unknown_abi(self):
        for abi in ("armeabi-v7a", "arm64-v8a", "x86", "x86_64"):
            stream = io.BytesIO()
            with zipfile.ZipFile(stream, "w", compression=zipfile.ZIP_DEFLATED) as z:
                z.writestr("AndroidManifest.xml", b"manifest")
                z.writestr("lib/" + abi + "/libcodec.so", b"bin")
                if abi == "x86_64":
                    with self.assertRaisesRegex(ValueError, "no supported"):
                        validate_input(z)
                else:
                    self.assertEqual(validate_input(z), ["lib/" + abi + "/libcodec.so"])

    @mock.patch("repack_aux_libraries.check_manifest")
    def test_no_entry_regresses_or_becomes_stored(self, _check):
        za = os.environ.get("ZIPALIGN") or shutil.which("zipalign")
        if not za or not shutil.which("zip"):
            self.skipTest("set ZIPALIGN to an SDK zipalign and install Info-ZIP")
        stable = ["lib/x86/libtiny.so", "lib/x86_64/libforeign.so", "assets/config"]
        def extra(z):
            for n in stable:
                z.writestr(n, b"x")
        with tempfile.TemporaryDirectory() as tmp:
            source, output = Path(tmp) / "source.apk", Path(tmp) / "output.apk"
            source.write_bytes(self.make(extra))
            repack(source, output, za)
            with zipfile.ZipFile(source) as a, zipfile.ZipFile(output) as b:
                for n in stable:
                    self.assertEqual(contents(a, a.getinfo(n), True), contents(b, b.getinfo(n), True))
                    self.assertEqual(b.getinfo(n).compress_type, zipfile.ZIP_DEFLATED)
            with self.assertRaisesRegex(ValueError, "no native entry shrank"):
                repack(output, Path(tmp) / "again.apk", za)
            self.assertFalse((Path(tmp) / "again.apk").exists())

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

    @mock.patch("repack_aux_libraries.check_manifest")
    def test_repack_before_signing(self, _check):
        za = os.environ.get("ZIPALIGN") or shutil.which("zipalign")
        if not za or not shutil.which("zip"):
            self.skipTest("set ZIPALIGN to an SDK zipalign and install Info-ZIP")
        with tempfile.TemporaryDirectory() as t:
            p = Path(t)
            source, out = p / "unsigned.apk", p / "out.apk"
            original = self.make()
            source.write_bytes(original)
            count, saved = repack(source, out, za)
            self.assertEqual(count, 2)
            self.assertGreater(saved, 0)
            self.assertEqual(original, source.read_bytes())
            out2 = p / "second.apk"
            repack(source, out2, za)
            self.assertEqual(out.read_bytes(), out2.read_bytes())
            with self.assertRaises(FileExistsError):
                repack(source, out, za)


if __name__ == "__main__":
    unittest.main()
