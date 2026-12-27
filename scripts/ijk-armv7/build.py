"""从上游的三份源码归档离线重建 ARMv7 libijkplayer，复用项目的 FFmpeg 和 SDL。"""
import argparse
import hashlib
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile


HERE = Path(__file__).resolve().parent
PROJECT = HERE.parents[1]
ARCHIVES = {
    "ijk.tar.gz": "ef54cec44fc9f7f0515a48b32c1f1a80aef4e76887316dda84e7ca1d2e4c09b0",
    "ff-full.tar.gz": "58f01eaa93c91db3ed42a687f2489dcd937ecd0f443c261fb976fac30d114ad9",
    "sound.tar.gz": "a8850dd7e1465681b55b2ab12fe86d593b6a9198e77b08bb99b6ec58d5f64a44",
}


def prepare(sources, base):
    for name, expected in ARCHIVES.items():
        archive = sources / name
        if hashlib.sha256(archive.read_bytes()).hexdigest() != expected:
            raise SystemExit(f"源码归档校验失败 {archive}")
        with tarfile.open(archive, "r:gz") as source:
            # 上游工程还带有跨目录软链接。构建直接使用各模块的源码目录。
            files = (entry for entry in source if entry.isfile())
            source.extractall(base, members=files, filter="data")
    # 补丁在临时目录里应用。Windows 检出可能把补丁转成 CRLF。
    patch = (HERE / "avc.patch").read_text(encoding="utf-8")
    subprocess.run(["git", "apply", "--no-index", "-"], cwd=base / "ijkplayer-k0.8.8",
                   input=patch.encode("utf-8"), check=True)


def build(ndk, base):
    hosts = {"win32": "windows-x86_64", "darwin": "darwin-x86_64", "linux": "linux-x86_64"}
    toolchain = ndk / "toolchains/llvm/prebuilt" / hosts[sys.platform]
    extension = ".exe" if sys.platform == "win32" else ""
    player = base / "ijkplayer-k0.8.8/ijkmedia/ijkplayer"
    media = player.parent
    ff = base / "FFmpeg-ff3.4-ijk0.8.7-20180103-001"
    sound = base / "soundtouch-ijk-r0.1.2-dev"
    libs = PROJECT / "app/libs/armeabi-v7a"
    out = base / "build"
    out.mkdir()

    def header(name, content):
        path = out / name
        path.parent.mkdir(exist_ok=True, parents=True)
        path.write_text(content, encoding="utf-8")

    header("libffmpeg/config.h", """#define HAVE_UNISTD_H 1
#define CONFIG_AVDEVICE 0
#define CONFIG_MMSH_PROTOCOL 0
#define CONFIG_RTSP_DEMUXER 0
""")
    header("libavutil/avconfig.h", """#define AV_HAVE_BIGENDIAN 0
#define AV_HAVE_FAST_UNALIGNED 1
""")
    header("ijkversion.h", '#define IJKPLAYER_VERSION "k0.8.8"\n')
    header("ijksoundtouch/ijksoundtouch_wrap.h", '#include <ijksoundtouch_wrap.h>\n')

    includes = [out, player, media, media / "ijkj4a", ff, sound, sound / "include"]
    target = ["--target=armv7a-linux-androideabi19", "--sysroot=" + str(toolchain / "sysroot"),
              "-march=armv7-a", "-mfpu=vfpv3-d16", "-mfloat-abi=softfp", "-mthumb"]
    flags = ["-fPIC", "-DANDROID", "-DNDEBUG", "-Oz", "-ffunction-sections", "-fdata-sections",
             "-fstack-protector-strong", "-Wno-deprecated-declarations", "-Wno-pointer-sign",
             "-Wno-unused-command-line-argument", "-Wno-incompatible-pointer-types-discards-qualifiers",
             "-Werror=implicit-function-declaration", "-fno-strict-aliasing", "-fvisibility-inlines-hidden"]
    objects = []
    for folder in (player, sound, media.parent / "ijkprof/android-ndk-profiler-dummy/jni"):
        mk = (folder / "Android.mk").read_text(encoding="utf-8")
        for path in re.findall(r"^LOCAL_SRC_FILES\s*[:+]=\s*(\S+)", mk, re.MULTILINE):
            src = folder / path
            obj = out / (src.name + ".o")
            objects.append(obj)
            cpp = src.suffix == ".cpp"
            compiler = ("clang++" if cpp else "clang") + extension
            args = ["-std=c++11", "-fno-rtti", "-fno-exceptions"] if cpp else ["-std=c11", "-include", "pthread.h", "-include", "unistd.h"]
            if src.name == "ff_ffplay.c":
                args.append("-Disnanf=__builtin_isnan")
            if folder == player:
                args.append("-mfloat-abi=soft")
            args += ["-I" + str(item) for item in includes]
            subprocess.run([toolchain / "bin" / compiler, *target, *flags, *args, "-c", src, "-o", obj], check=True)

    result = out / "libijkplayer.so"
    subprocess.run([toolchain / ("bin/clang++" + extension), *target, "-shared", "-static-libstdc++",
                    "-fuse-ld=lld", "-Wl,--gc-sections,--no-undefined,--exclude-libs,ALL,-soname,libijkplayer.so",
                    "-Wl,-z,relro,-z,now,--build-id=sha1,--hash-style=both", "-o", result, *objects,
                    "-L" + str(libs), "-lijkffmpeg", "-lijksdl", "-llog", "-landroid", "-ldl", "-lm", "-latomic"], check=True)
    subprocess.run([toolchain / ("bin/llvm-strip" + extension), "--strip-unneeded", result], check=True)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, required=True, help="解压后的 NDK r21e 根目录")
    parser.add_argument("--sources", type=Path, required=True, help="源码归档所在目录，见 docs/agents/build.md")
    args = parser.parse_args()
    dest = PROJECT / "outputs/ijk-armv7/libijkplayer.so"
    with tempfile.TemporaryDirectory(prefix="ijk-armv7-") as directory:
        base = Path(directory)
        prepare(args.sources, base)
        result = build(args.ndk.resolve(), base)
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(result, dest)
    print(dest, hashlib.sha256(dest.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
