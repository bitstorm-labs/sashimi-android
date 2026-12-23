#!/usr/bin/env bash
# Prints what a release APK declares, as Markdown: size, startup profile, permissions, features,
# and activities with their launcher entries. Usage: release-apk-report.sh <apk>
set -euo pipefail

apk="$1"
aapt="$(find "$ANDROID_HOME/build-tools" -name aapt2 | sort -V | tail -1)"
badging="$("$aapt" dump badging "$apk")"
manifest="$("$aapt" dump xmltree "$apk" --file AndroidManifest.xml)"

echo "### Release APK"
echo
echo "- Size: $(wc -c <"$apk" | tr -d ' ') bytes"
# Ours compiles the app's own screens; without it only the libraries' lists are in.
echo "- Startup profile: $(unzip -p "$apk" assets/dexopt/baseline.prof | wc -c | tr -d ' ') bytes"
echo "- Manifest: $(shasum -a 256 <<<"$manifest" | cut -c1-16) (first 16 of its SHA-256)"
echo
echo '```'
grep -E '^ *(uses-permission|uses-feature|uses-implied-feature|launchable-activity|leanback-launchable-activity)' <<<"$badging" | sed 's/^ *//' | sort
echo "activities:"
awk '/^ *E: /{tag=$2} /android:name\(/ && tag ~ /^activity/ {match($0, /"[^"]+"/); print "  " substr($0, RSTART+1, RLENGTH-2); tag=""}' <<<"$manifest"
echo '```'
