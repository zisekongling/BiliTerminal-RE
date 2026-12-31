"""Optionally improve DEFLATE for auxiliary libraries *before signing* a trusted build.

Requires Info-ZIP zip and Android SDK zipalign. Never changes native code.
Only for APKs which already compress all their native libraries. Produces a
new, unsigned, 4-byte-aligned APK; the normal release workflow is unchanged.
"""
import argparse
from collections import Counter
import hashlib
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile
import zipfile


TARGET = re.compile(r"lib/(?:armeabi-v7a|arm64-v8a|x86)/lib(?:brotli|ndkbitmap)\.so\Z")
SIGNATURE = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC)|SIG-[^/]+)\Z", re.I)


def validate_input(z):
    names = z.namelist()
    if any(n != 1 for n in Counter(names).values()):
        raise ValueError("duplicate ZIP names")
    if any(SIGNATURE.fullmatch(n) for n in names):
        raise ValueError("refusing v1-signed APK")
    if z.start_dir >= 16:
        z.fp.seek(z.start_dir - 16)
        if z.fp.read(16) == b"APK Sig Block 42":
            raise ValueError("refusing APK with signing block")
    if "AndroidManifest.xml" not in names:
        raise ValueError("missing AndroidManifest.xml")
    if any(e.compress_type != zipfile.ZIP_DEFLATED for e in z.infolist()
           if e.filename.startswith("lib/") and e.filename.endswith(".so")):
        raise ValueError("refusing APK with stored or non-DEFLATE native libraries")
    targets = [n for n in names if TARGET.fullmatch(n)]
    if not targets:
        raise ValueError("no supported compressed auxiliary libraries")
    return targets


def digest(stream, remaining):
    h = hashlib.sha256()
    while remaining:
        chunk = stream.read(min(remaining, 65536))
        if not chunk:
            raise ValueError("truncated ZIP data")
        remaining -= len(chunk)
        h.update(chunk)
    return h.digest()


def contents(z, item, compressed=False):
    if not compressed:
        with z.open(item) as payload:
            return digest(payload, item.file_size)
    z.fp.seek(item.header_offset)
    local = z.fp.read(30)
    if len(local) != 30 or local[:4] != b"PK\x03\x04":
        raise ValueError("invalid local ZIP header")
    name_len, extra_len = struct.unpack_from("<HH", local, 26)
    z.fp.seek(name_len + extra_len, os.SEEK_CUR)
    return digest(z.fp, item.compress_size)


def repack(source, output, zipalign="zipalign"):
    source, output = Path(source).resolve(), Path(output).absolute()
    if output.exists() or output.is_symlink():
        raise FileExistsError(output)
    env = {**os.environ, "TZ": "UTC"}
    # No wildcard extraction or re-signing. No release keys are needed.
    with zipfile.ZipFile(source) as src, tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        targets = validate_input(src)
        work = Path(tmp)
        archive, aligned = work / "work.apk", work / "aligned.apk"
        shutil.copyfile(source, archive)
        for name in targets:
            path = work / name
            path.parent.mkdir(parents=True, exist_ok=True)
            with src.open(name) as inp, path.open("wb") as out:
                shutil.copyfileobj(inp, out)
            # Fixed time/mode: output does not depend on invocation time or umask.
            path.chmod(0o644)
            os.utime(path, (946684800, 946684800))
        # Delete and re-add only the allowlisted entries; update modes can skip
        # older/equal timestamps. Leave every other entry's deflate stream alone.
        subprocess.run(["zip", "-qd", str(archive), *targets], cwd=work, env=env, check=True)
        subprocess.run(["zip", "-qX9", str(archive), *targets], cwd=work, env=env, check=True)
        subprocess.run([str(zipalign), "4", str(archive), str(aligned)], check=True)
        subprocess.run([str(zipalign), "-c", "4", str(aligned)], check=True)
        with zipfile.ZipFile(aligned) as new:
            if set(new.namelist()) != set(src.namelist()) or len(new.namelist()) != len(src.namelist()):
                raise ValueError("ZIP entry inventory changed")
            for before in src.infolist():
                after = new.getinfo(before.filename)
                if ((before.compress_type, before.file_size, before.CRC) !=
                        (after.compress_type, after.file_size, after.CRC)
                        or contents(src, before) != contents(new, after)):
                    raise ValueError("changed payload or method: " + before.filename)
                if before.filename not in targets and contents(src, before, True) != contents(new, after, True):
                    raise ValueError("non-target compressed bytes changed: " + before.filename)
        # Do not ship a larger "optimization", overwrite the input or race to
        # replace an existing output. Both files are on the destination FS.
        if aligned.stat().st_size >= source.stat().st_size:
            raise ValueError("no net APK size reduction")
        os.link(aligned, output)
    return len(targets), source.stat().st_size - output.stat().st_size


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("unsigned_apk")
    parser.add_argument("output_apk")
    parser.add_argument("--zipalign", default="zipalign", help="SDK zipalign executable (path or PATH name)")
    args = parser.parse_args()
    count, saved = repack(args.unsigned_apk, args.output_apk, args.zipalign)
    print(f"{count} auxiliary entries; saved {saved:,} bytes. Output is unsigned; sign separately.")
