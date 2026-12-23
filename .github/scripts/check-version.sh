#!/usr/bin/env bash
# Checks that a release tag says the version the build has. Usage: check-version.sh <tag>
#
# The tag is v<versionName>, such as v0.38.0-beta1. versionCode must be higher than
# on any earlier release, or Play refuses the build and a phone won't install it.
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
echo "$name, versionCode $code"
