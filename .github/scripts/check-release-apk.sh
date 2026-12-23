#!/usr/bin/env bash
# Checks that a release APK installs and starts on phones, tablets and TVs.
# Usage: check-release-apk.sh <apk> [tag]   With a tag, the version must be the tag's.
#
# Cheap TV sticks run a 32-bit system, where an APK with native code for 64-bit alone
# doesn't install, and one that lacks a library in 32-bit installs and then crashes.
set -euo pipefail

apk="$1"
tools="$(find "$ANDROID_HOME/build-tools" -name aapt2 | sort -V | tail -1 | xargs dirname)"
badging="$("$tools/aapt2" dump badging "$apk")"
fail() {
  echo "::error::$1"
  exit 1
}

libraries() { unzip -Z1 "$apk" "lib/$1/*" 2>/dev/null | xargs -n1 basename | sort; }
[ "$(libraries armeabi-v7a)" = "$(libraries arm64-v8a)" ] || fail "The 32-bit and 64-bit native libraries differ."
grep -q "^native-code:.*'arm64-v8a'.*'armeabi-v7a'" <<<"$badging" || fail "Native code is missing for 32-bit or 64-bit."

# Devices with 16 KB memory pages: Google Play asks for it, on TV since August 2026.
"$tools/zipalign" -c -P 16 4 "$apk" || fail "The APK isn't aligned for 16 KB pages."
python3 -I - "$apk" <<'PY' || fail "A native library isn't built for 16 KB pages."
import struct, sys, zipfile
apk, bad = zipfile.ZipFile(sys.argv[1]), []
for name in apk.namelist():
    if not name.startswith(("lib/arm64-v8a/", "lib/x86_64/")):
        continue
    elf = apk.read(name)
    start, size, count = struct.unpack_from("<Q", elf, 32)[0], *struct.unpack_from("<HH", elf, 54)
    headers = [elf[start + i * size:][:size] for i in range(count)]
    if any(struct.unpack_from("<I", h)[0] == 1 and struct.unpack_from("<Q", h, 48)[0] % 16384 for h in headers):
        bad.append(name)
print("\n".join(bad), end="")
sys.exit(bool(bad))
PY

grep -q "^launchable-activity: name='dev.bitstorm.sashimi.MainActivity'" <<<"$badging" || fail "A phone wouldn't list it."
grep -q "^leanback-launchable-activity: name='dev.bitstorm.sashimi.ui.tv.TvActivity'" <<<"$badging" || fail "A TV's home screen wouldn't list it."
grep -q "banner='res/" <<<"$badging" || fail "No banner for a TV's home screen."
# Each one keeps the app off every device without it.
if required="$(grep -E "^ *uses-(implied-)?feature: " <<<"$badging")"; then fail "It asks for hardware not every device has: $required"; fi

version="$(sed -n "s/^package:.*versionName='\([^']*\)'.*/\1/p" <<<"$badging")"
if [ $# -gt 1 ] && [ "v$version" != "$2" ]; then fail "The version is $version, but the tag is $2."; fi
echo "Version $version: phones and TVs, 32-bit and 64-bit, 16 KB pages, no hardware asked for."
