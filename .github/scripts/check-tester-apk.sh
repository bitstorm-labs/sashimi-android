#!/usr/bin/env bash
# Checks what a TV tester needs of an APK. Usage: check-tester-apk.sh <apk> <version suffix>
#
# Cheap TV sticks run a 32-bit system, where an APK with native code for 64-bit alone
# doesn't install, and one that lacks a library in 32-bit installs and then crashes.
set -euo pipefail

apk="$1"
suffix="$2"
aapt="$(find "$ANDROID_HOME/build-tools" -name aapt2 | sort -V | tail -1)"
badging="$("$aapt" dump badging "$apk")"
fail() {
  echo "::error::$1"
  exit 1
}

libraries() { unzip -Z1 "$apk" "lib/$1/*" 2>/dev/null | xargs -n1 basename | sort; }
[ "$(libraries armeabi-v7a)" = "$(libraries arm64-v8a)" ] || fail "The 32-bit and 64-bit native libraries differ."
grep -q "^native-code:.*'armeabi-v7a'" <<<"$badging" || fail "No 32-bit native code."

grep -q "^leanback-launchable-activity: name='dev.bitstorm.sashimi.ui.tv.TvActivity'" <<<"$badging" || fail "A TV's home screen wouldn't list it."
grep -q "banner='res/" <<<"$badging" || fail "No banner for a TV's home screen."
grep -qE "^  uses-feature: name='android.hardware.(touchscreen|faketouch)'" <<<"$badging" && fail "It asks for a touchscreen."
version="$(sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p" <<<"$badging")"
[[ "$version" == *"$suffix" ]] || fail "The version is $version, without $suffix."
echo "Version $version: 32-bit and 64-bit, listed on a TV's home screen, no touchscreen needed."
