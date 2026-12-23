#!/usr/bin/env bash
# Checks an APK on Android TV 12 with a remote: signing in, search and playing. See check.py.
#
# run.sh <apk> <folder for pictures>
#
# 32-bit and 1.5 GB, like a cheap TV stick. Android TV 12 is the newest image
# with Google's keyboard that a 32-bit APK runs on.
set -euo pipefail
apk=$1 pictures=$2
here=$(cd "$(dirname "$0")" && pwd)
image="system-images;android-31;android-tv;x86"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
adb="$ANDROID_HOME/platform-tools/adb"
export ANDROID_AVD_HOME="$RUNNER_TEMP/avd"
mkdir -p "$ANDROID_AVD_HOME" "$here/media"

(yes 2>/dev/null || true) | "$tools/sdkmanager" emulator platform-tools "$image" > /dev/null
echo no | "$tools/avdmanager" create avd -n tv -k "$image" -d tv_1080p --force > /dev/null

ffmpeg -v error -y -f lavfi -i testsrc2=s=1280x720:r=24:d=180 -f lavfi -i sine=440:d=180 \
  -c:v libx264 -preset veryfast -b:v 900k -pix_fmt yuv420p -c:a aac -movflags +faststart "$here/media/video.mp4"
ffmpeg -v error -y -f lavfi -i testsrc2=s=3200x1800 -frames:v 1 "$here/media/tiles.jpg"

python3 "$here/server.py" & server=$!
trap 'kill $server; "$adb" emu kill || true; sleep 5' EXIT
until curl -sf -o /dev/null http://127.0.0.1:18197/System/Info/Public; do sleep 1; done

# The key adb shows the emulator, made before either starts: left to themselves both make
# one at the same moment, and an emulator holding the other one turns adb away for good.
mkdir -p "$HOME/.android"
[ -f "$HOME/.android/adbkey" ] || "$adb" keygen "$HOME/.android/adbkey"
"$adb" start-server

boot() {
  "$ANDROID_HOME/emulator/emulator" -avd tv -no-window -no-audio -no-snapshot -no-boot-anim \
    -gpu swiftshader_indirect -memory 1536 -wipe-data > "$RUNNER_TEMP/emulator.log" 2>&1 &
  timeout 240 "$adb" wait-for-device || return 1
  timeout 300 "$adb" shell 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done' || return 1
  # Some come up without a network. This asks the server from the TV's shell, not from the app.
  for _ in $(seq 30); do
    answer=$(timeout 20 "$adb" shell 'printf "GET /System/Info/Public HTTP/1.0\r\n\r\n" | nc -w 5 10.0.2.2 18197' || true)
    [[ $answer == *ServerName* ]] && return 0
    sleep 2
  done
  echo "The TV has no way to the server."
  return 1
}

# An emulator that doesn't come up, or without a network, gets one more go. The check itself doesn't.
if ! boot; then
  tail -20 "$RUNNER_TEMP/emulator.log"
  echo "Starting the emulator again."
  pkill -9 -f qemu-system || true
  "$adb" kill-server
  sleep 5
  boot
fi
sleep 20
"$adb" shell 'getprop ro.product.cpu.abilist; grep MemTotal /proc/meminfo'
"$adb" install -g "$apk" | tail -1
timeout 1500 python3 -u "$here/check.py" "$pictures"
