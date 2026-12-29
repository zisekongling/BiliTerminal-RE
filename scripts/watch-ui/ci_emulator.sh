#!/usr/bin/env bash
set -euo pipefail

shape="${1:?需要屏形}"
packages="${2:?需要 APK 目录}"
results="${3:?需要输出目录}"
shard="${4:?需要分片编号}"
case "$shape" in round|square) ;; *) exit 2 ;; esac
test "${GITHUB_ACTIONS:-}" = true  # wm 与 pm clear 仅限 CI 临时设备。
mkdir -p "$results"
serial=emulator-5554
avd="watch-ui-${shape}"
image='system-images;android-34;android-wear;x86_64'
export ANDROID_AVD_HOME
ANDROID_AVD_HOME="$(mktemp -d "${RUNNER_TEMP:?}/watch-ui-avd.XXXXXXXX")"

adb start-server
if adb devices | awk 'NR>1 && NF>1 {found=1} END {exit !found}'; then
  echo "::error::CI runner 上已有设备，拒绝修改设备设置"
  exit 2
fi
avdmanager create avd --name "$avd" --package "$image" --path "$ANDROID_AVD_HOME/$avd.avd" <<< no
profile="$ANDROID_AVD_HOME/$avd.avd/config.ini"
sed -i -E '/^(hw\.lcd\.(circular|width|height|density)|disk\.dataPartition\.size|hw\.sdCard)=/d' "$profile"
if [[ "$shape" == round ]]; then
  printf 'hw.lcd.circular=true\nhw.lcd.width=466\nhw.lcd.height=466\n' >> "$profile"
else
  printf 'hw.lcd.circular=false\nhw.lcd.width=378\nhw.lcd.height=496\n' >> "$profile"
fi
printf 'hw.lcd.density=320\ndisk.dataPartition.size=2048M\nhw.sdCard=no\n' >> "$profile"
"$ANDROID_HOME/emulator/emulator" -avd "$avd" -port 5554 -no-window -no-audio -no-boot-anim \
  -no-snapshot -gpu swiftshader_indirect -accel on >"$results/emulator-$shape.log" 2>&1 &
pid=$!
cleanup() {
  timeout 8s adb -s "$serial" emu kill >/dev/null 2>&1 || true
  kill "$pid" 2>/dev/null || true
  wait "$pid" 2>/dev/null || true
}
trap cleanup EXIT

for ((attempt=0; attempt<60; attempt++)); do
  kill -0 "$pid" 2>/dev/null || { tail -n 35 "$results/emulator-$shape.log"; exit 2; }
  boot="$(timeout 5s adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [[ "$boot" == 1 ]]; then break; fi
  sleep 5
done
[[ "$boot" == 1 ]] || { echo "::error::手表模拟器没有完成启动"; exit 2; }
[[ "$(adb -s "$serial" emu avd name | sed -n '1p' | tr -d '\r')" == "$avd" ]] || exit 2
adb -s "$serial" shell input keyevent 82
adb -s "$serial" install -g "$packages/app.apk"
adb -s "$serial" install -g "$packages/test.apk"
variant="${5:-production}"
test_mode=()
case "$variant" in
  production) ;;
  experiment) test_mode+=(--short-experiment) ;;
  *) echo "::error::不支持的测试包类型"; exit 2 ;;
esac
if [[ -n "${WATCH_SHARD_COUNT:-}" ]]; then
  test_mode+=(--shard-count "$WATCH_SHARD_COUNT")
fi
# On the existing clean CI AVD, before the profile sweep mutates its physical defaults.
reading_status=0
python3 scripts/watch-ui/round_reading_smoke.py "$shape" "$shard" "$variant" "$serial" "$results" || reading_status=$?
profiles_status=0
python3 scripts/watch-ui/ci_profiles.py --shape "$shape" --serial "$serial" --output "$results" --shard "$shard" "${test_mode[@]}" || profiles_status=$?
if (( reading_status != 0 && profiles_status != 0 )); then
  echo "::error::round_reading_smoke 退出码=${reading_status}，ci_profiles 退出码=${profiles_status}"
fi
if (( reading_status != 0 )); then
  exit "$reading_status"
fi
exit "$profiles_status"
