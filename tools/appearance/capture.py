"""收集已安装的普通版仪器测试证据。仅限空白测试设备。"""
import argparse
import hashlib
import json
import re
import subprocess
import tarfile
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "com.RobinNotBad.BiliClient"
TEST = PACKAGE + ".uitest.AppearanceBaselineTest"
RUNNER = PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner"
CASES = ("default", "classic", "energy", "glass", "override", "light", "restore")


def unpack(archive):
    expected = {f"{case}-{page}.{ext}" for case in CASES
                for page in ("settings", "downloads") for ext in ("json", "png")}
    hashes = {}
    with tarfile.open(archive) as files:
        for item in files:
            if not item.isfile():
                continue
            name = Path(item.name).name
            if name not in expected or name in hashes:
                raise ValueError("出现未计划的证据文件或文件重名")
            data = files.extractfile(item).read()
            if name.endswith(".json"):
                json.loads(data)
            elif not data.startswith(b"\x89PNG\r\n\x1a\n"):
                raise ValueError(f"截图无效 {name}")
            (archive.parent / name).write_bytes(data)
            hashes[name] = hashlib.sha256(data).hexdigest()
    if set(hashes) != expected:
        raise ValueError(f"缺少证据 {sorted(expected - set(hashes))}")
    return hashes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("--clean-test-device", action="store_true", required=True,
                        help="确认设备无账号、个人数据或自定义配置")
    parser.add_argument("--revision", required=True, help="所安装公开版的源码提交")
    args = parser.parse_args()
    adb = ["adb", "-s", args.serial]
    out = ROOT / "outputs/theme-audit" / datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    out.mkdir(parents=True)
    print(out, flush=True)

    def shell(*cmd):
        return subprocess.check_output(adb + ["shell", *cmd], timeout=360).decode("utf-8", errors="replace")

    environment = shell("wm size; wm density; settings get system font_scale; "
                        "settings get global animator_duration_scale; getprop ro.build.fingerprint; "
                        f"dumpsys package {PACKAGE} | grep -E 'versionCode=|versionName=|lastUpdateTime='")
    def directories():
        names = shell("run-as", PACKAGE, "ls", ".").splitlines()
        if "files" not in names:
            return set()
        return {s for s in shell("run-as", PACKAGE, "ls", "files").splitlines()
                if re.fullmatch(r"appearance-\d+", s)}

    previous = directories()
    output = shell("am", "instrument", "-w", "-e", "class", TEST, "-e", "cleanTestDevice", "yes", RUNNER)
    (out / "instrument.txt").write_text(output, encoding="utf-8")
    if not re.search(r"^OK \(1 test\)\s*$", output, re.M):
        raise RuntimeError(output[-1800:])
    dirs = directories() - previous
    if len(dirs) != 1:
        raise RuntimeError("无法唯一确定本次采样目录")
    target = dirs.pop()
    archive = out / "samples.tar"
    with archive.open("wb") as fp:
        subprocess.run(adb + ["exec-out", "run-as", PACKAGE, "tar", "-cf", "-", "files/" + target],
                       stdout=fp, timeout=60, check=True)
    manifest = dict(revision=args.revision, test=TEST, environment=environment, directory=target,
                    sha256=unpack(archive))
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    for case in CASES:
        row = json.loads((out / f"{case}-settings.json").read_bytes())
        print(case, {k: row.get(k) for k in ("round", "night", "declaredPx", "titlePx", "strokePx",
                                             "radiusPx", "switch", "lineSpacing")})


if __name__ == "__main__":
    main()
