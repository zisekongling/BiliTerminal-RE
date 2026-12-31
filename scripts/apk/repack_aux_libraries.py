"""Optionally improve DEFLATE for native libraries *before signing* a trusted build.

Requires Info-ZIP zip and Android SDK zipalign/aapt2. Never changes native code.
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


TARGET = re.compile(r"lib/(?:armeabi-v7a|arm64-v8a|x86)/lib[A-Za-z0-9_+.-]+\.so\Z")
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
        raise ValueError("no supported compressed native libraries")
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


def check_manifest(source, zipalign):
    # aapt2 与 zipalign 来自同一版 Android Build Tools；不自行猜测二进制 XML。
    executable = shutil.which(str(zipalign))
    if not executable:
        raise FileNotFoundError("cannot locate SDK zipalign")
    aapt2 = Path(executable).with_name("aapt2" + Path(executable).suffix)
    tree = subprocess.check_output([str(aapt2), "dump", "xmltree", "--file",
                                    "AndroidManifest.xml", str(source)], text=True)
    check_extraction_policy(tree)


def check_extraction_policy(tree):
    if not re.search(r"^\s*E: application(?:\s|$)", tree, re.M):
        raise ValueError("invalid or unsupported application manifest")
    for line in tree.splitlines():
        if "(0x010104ea)" not in line:  # android.R.attr.extractNativeLibs
            continue
        if line.rsplit("=", 1)[-1].strip() not in ("true", "(type 0x12)0xffffffff"):
            raise ValueError("refusing extractNativeLibs=false or indirect value")


def repack(source, output, zipalign="zipalign"):
    source, output = Path(source).resolve(), Path(output).absolute()
    if output.exists() or output.is_symlink():
        raise FileExistsError(output)
    env = {k: v for k, v in os.environ.items() if k not in ("ZIPOPT", "ZIP")}
    env["TZ"] = "UTC"
    # No wildcard extraction or re-signing. No release keys are needed.
    with zipfile.ZipFile(source) as src, tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        targets = validate_input(src)
        check_manifest(source, zipalign)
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
        # 单独试压：只有仍为 DEFLATE 且严格变小的条目才替换。
        # 小文件可能被 zip 转成 STORE；已是最佳的条目保留原压缩流。
        probe = work / "probe.zip"
        subprocess.run(["zip", "-qX9", str(probe), *targets], cwd=work, env=env, check=True)
        with zipfile.ZipFile(probe) as trial:
            changed = [n for n in targets if trial.getinfo(n).compress_type == zipfile.ZIP_DEFLATED
                       and trial.getinfo(n).compress_size < src.getinfo(n).compress_size]
        if not changed:
            raise ValueError("no native entry shrank")
        improved = set(changed)
        subprocess.run(["zip", "-qd", str(archive), *changed], cwd=work, env=env, check=True)
        subprocess.run(["zip", "-qX9", str(archive), *changed], cwd=work, env=env, check=True)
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
                if before.filename in improved and after.compress_size >= before.compress_size:
                    raise ValueError("selected library did not shrink: " + before.filename)
                if before.filename not in improved and contents(src, before, True) != contents(new, after, True):
                    raise ValueError("non-target compressed bytes changed: " + before.filename)
        # Do not ship a larger "optimization", overwrite the input or race to
        # replace an existing output. Both files are on the destination FS.
        if aligned.stat().st_size >= source.stat().st_size:
            raise ValueError("no net APK size reduction")
        os.link(aligned, output)
    return len(changed), source.stat().st_size - output.stat().st_size


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("unsigned_apk")
    parser.add_argument("output_apk")
    parser.add_argument("--zipalign", default="zipalign", help="SDK zipalign executable (path or PATH name)")
    args = parser.parse_args()
    count, saved = repack(args.unsigned_apk, args.output_apk, args.zipalign)
    print(f"{count} native entries improved; saved {saved:,} bytes. Output is unsigned; sign separately.")
