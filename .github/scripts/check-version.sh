#!/usr/bin/env bash
# Checks that a release tag says the version the build has. Usage: check-version.sh <tag>
#
# The tag is v<versionName>, such as v0.38.0-beta1. versionCode must be higher than
# on any earlier release, or Play refuses the build and a phone won't install it.
#
# Play's "What's new" for it is in fastlane/metadata/android/en-US/changelogs/<versionCode>.txt,
# and Play takes 500 characters at most. Checked here, before anything is published.
set -euo pipefail

tag="$1"
fail() {
  echo "::error::$1"
  exit 1
}
code_at() { git show "$1:app/build.gradle.kts" 2>/dev/null | sed -nE 's/^ *versionCode = ([0-9]+)$/\1/p'; }

name="$(sed -nE 's/^ *versionName = "([^"]+)"$/\1/p' app/build.gradle.kts)"
[[ "$name" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-beta[1-9][0-9]*)?$ ]] || fail "The version is $name. It looks like 0.38.0 or 0.38.0-beta1."
[ "$tag" = "v$name" ] || fail "The tag is $tag, but the version is $name."

code="$(sed -nE 's/^ *versionCode = ([0-9]+)$/\1/p' app/build.gradle.kts)"
[ -n "$code" ] || fail "No versionCode found."
while read -r earlier; do
  [ "$earlier" = "$tag" ] && continue
  was="$(code_at "$earlier")"
  if [ -n "$was" ] && [ "$code" -le "$was" ]; then fail "versionCode $code is not higher than the $was of $earlier."; fi
done < <(git tag --list 'v*' --merged HEAD)

whats_new="fastlane/metadata/android/en-US/changelogs/$code.txt"
if [ -f "$whats_new" ]; then
  length="$(python3 -c 'import sys; print(len(open(sys.argv[1], encoding="utf-8").read().encode("utf-16-le")) // 2)' "$whats_new")"
  [ "$length" -le 500 ] || fail "What's new for Play is $length characters. It takes 500: $whats_new"
  about="What's new for Play: $length characters"
else
  about="no What's new for Play"
fi
echo "$name, versionCode $code, $about"
