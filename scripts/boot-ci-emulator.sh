#!/usr/bin/env bash
# Source in the GitHub Actions step that will use adb.
set -euo pipefail

export ANDROID_AVD_HOME="$RUNNER_TEMP/autoscroll-avds"
export ANDROID_USER_HOME="$RUNNER_TEMP/autoscroll-android"
avd="$ANDROID_AVD_HOME/autoscroll-ci.avd"
mkdir -p "$avd" "$ANDROID_USER_HOME"
test -f "$ANDROID_HOME/system-images/android-36/google_apis/x86_64/system.img"
cat > "$ANDROID_AVD_HOME/autoscroll-ci.ini" <<CONFIG
avd.ini.encoding=UTF-8
path=$avd
target=android-36
CONFIG
cat > "$avd/config.ini" <<'CONFIG'
AvdId=autoscroll-ci
abi.type=x86_64
avd.ini.displayname=AutoScroll Android 16
avd.ini.encoding=UTF-8
disk.dataPartition.size=3072M
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
hw.lcd.density=280
hw.lcd.height=1600
hw.lcd.width=800
hw.ramSize=4096
image.sysdir.1=system-images/android-36/google_apis/x86_64/
PlayStore.enabled=false
tag.display=Google APIs
tag.id=google_apis
target=android-36
CONFIG
emulator -list-avds | grep -Fx autoscroll-ci
adb start-server
emulator -avd autoscroll-ci -accel on -no-window -no-snapshot -no-audio -no-boot-anim \
  -gpu swiftshader_indirect -port 5554 > "$RUNNER_TEMP/emulator.log" 2>&1 &
emulator_pid=$!
trap 'adb emu kill 2>/dev/null || true; kill "$emulator_pid" 2>/dev/null || true' EXIT
deadline=$((SECONDS + 360))
while (( SECONDS < deadline )); do
  if ! kill -0 "$emulator_pid" 2>/dev/null; then
    tail -80 "$RUNNER_TEMP/emulator.log"
    exit 1
  fi
  boot="$(timeout 10 adb -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [[ "$boot" == 1 ]]; then
    adb -s emulator-5554 shell getprop ro.build.version.sdk
    return
  fi
  sleep 4
done

adb devices -l
tail -80 "$RUNNER_TEMP/emulator.log"
echo 'Emulator did not finish booting within 360 seconds.' >&2
exit 1
