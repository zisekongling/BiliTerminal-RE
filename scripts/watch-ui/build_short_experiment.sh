#!/usr/bin/env bash
set -euo pipefail

# 只在隔离 CI 临时检出中改变实验常量；不改工作区里的生产源码，也不使用发版任务。
test "${GITHUB_ACTIONS:-}" = true
switch='app/src/main/java/com/RobinNotBad/BiliClient/player/PlayerUiSwitch.kt'
out="$PWD/dist/watch-short-experiment"
temp="$(mktemp -d "${RUNNER_TEMP:?}/short-ui.XXXXXXXX")"
git worktree add --detach "$temp" HEAD
# 允许以后正式打开总闸；不允许用模糊匹配修改不相关的配置。
python3 - "$temp/$switch" <<'PY'
import pathlib
import sys

p = pathlib.Path(sys.argv[1])
source = p.read_text(encoding="utf-8")
off = "const val EXPERIMENT_ENABLED = false"
on = "const val EXPERIMENT_ENABLED = true"
if source.count(off) == 1 and on not in source:
    p.write_text(source.replace(off, on, 1), encoding="utf-8")
elif source.count(on) != 1 or off in source:
    raise SystemExit("无法定位短视频实验总闸，不构建实验 APK")
PY
grep -Fq 'const val EXPERIMENT_ENABLED = true' "$temp/$switch"
git diff --exit-code -- "$switch"
cd "$temp"
chmod +x gradlew
./gradlew :app:assembleStandardDebug :app:assembleStandardDebugAndroidTest \
  --no-configuration-cache --no-parallel --max-workers=2
mkdir -p "$out"
cp app/build/outputs/apk/standard/debug/app-standard-universal-debug.apk "$out/app.apk"
cp app/build/outputs/apk/androidTest/standard/debug/app-standard-debug-androidTest.apk "$out/test.apk"
