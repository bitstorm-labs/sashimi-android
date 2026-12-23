#!/usr/bin/env bash
# check-version.sh and release-notes.sh, in a made-up repository with a stand-in gh.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/bin" "$tmp/repo/app"
printf '#!/bin/sh\nprintf "%%s\\n" "$*" | sed -E "s/.*tag_name=(v[^ ]*) -f previous_tag_name=(v[^ ]*).*/\\1 since \\2/"\n' > "$tmp/bin/gh"
chmod +x "$tmp/bin/gh"
export PATH="$tmp/bin:$PATH"
cd "$tmp/repo"
git init -q
git config user.name test; git config user.email test@example.invalid

release() { # <versionName> <versionCode> <tag>
  printf '        versionCode = %s\n        versionName = "%s"\n' "$2" "$1" > app/build.gradle.kts
  git add -A; git commit -q --allow-empty -m "$1"; git tag "$3"
}
passes() { bash "$here/check-version.sh" "$1" > "$tmp/out" || { echo "FAIL: $1 should pass"; cat "$tmp/out"; exit 1; }; }
refused() { # <tag> <why>
  if bash "$here/check-version.sh" "$1" > "$tmp/out"; then echo "FAIL: $1 should be refused"; exit 1; fi
  grep -q "$2" "$tmp/out" || { echo "FAIL: $1 was refused for another reason"; cat "$tmp/out"; exit 1; }
}

release 0.9.0 1 v0.9.0
release 0.37.1 69 v0.37.1; passes v0.37.1
release 0.38.0-beta1 70 v0.38.0-beta1; passes v0.38.0-beta1
refused v0.38.0 "the version is 0.38.0-beta1"
release 0.38.0-beta2 70 v0.38.0-beta2; refused v0.38.0-beta2 "not higher than the 70 of v0.38.0-beta1"
release 0.38.0-beta2 71 v0.38.0-beta2x; git tag -d v0.38.0-beta2x > /dev/null; git tag -f v0.38.0-beta2 > /dev/null; passes v0.38.0-beta2
release 0.38.0-beta10 72 v0.38.0-beta10
release 0.38.0 73 v0.38.0; passes v0.38.0
release 0.38.0.1 74 v0.38.0.1; refused v0.38.0.1 "It looks like"; git tag -d v0.38.0.1 > /dev/null

notes() { bash "$here/release-notes.sh" "$1" some/repo | grep . | paste -sd '|' -; }
expect() { [ "$2" = "$1" ] || { printf 'FAIL\nwanted %s\ngot    %s\n' "$1" "$2"; exit 1; }; }
expect "# 0.38.0 (beta 1)|v0.38.0-beta1 since v0.37.1" "$(notes v0.38.0-beta1)"
expect "# 0.38.0|v0.38.0 since v0.38.0-beta10|# 0.38.0 (beta 10)|v0.38.0-beta10 since v0.38.0-beta2|# 0.38.0 (beta 2)|v0.38.0-beta2 since v0.38.0-beta1|# 0.38.0 (beta 1)|v0.38.0-beta1 since v0.37.1" "$(notes v0.38.0)"
expect "# 0.37.1|v0.37.1 since v0.9.0" "$(notes v0.37.1)"

# Notes written by hand come instead, for that version only.
mkdir release-notes; echo "Plain words." > release-notes/0.38.0-beta10.md
expect "Plain words.|**Every change**: https://github.com/some/repo/compare/v0.37.1...v0.38.0-beta10" "$(notes v0.38.0-beta10)"
expect "# 0.37.1|v0.37.1 since v0.9.0" "$(notes v0.37.1)"

# Play takes 500 characters, however many bytes they are.
whats_new=fastlane/metadata/android/en-US/changelogs/73.txt
git tag -d v0.38.0 > /dev/null
release 0.38.0 73 v0.38.0; passes v0.38.0; grep -q "no What's new" "$tmp/out"
mkdir -p "$(dirname "$whats_new")"
python3 -c 'print("é" * 500, end="")' > "$whats_new"; passes v0.38.0; grep -q "500 characters" "$tmp/out"
python3 -c 'print("é" * 501, end="")' > "$whats_new"; refused v0.38.0 "is 501 characters"
# A pull request has no tag yet, and is told all the same.
refused "" "is 501 characters"
python3 -c 'print("é" * 500)' > "$whats_new"; passes ""; grep -q "500 characters" "$tmp/out"
grep -q "::warning::.*no release-notes/0.38.0.md" "$tmp/out"
echo "Plain words." > release-notes/0.38.0.md; passes ""
if grep -q "::warning::" "$tmp/out"; then echo "FAIL: nothing is missing"; exit 1; fi
rm "$whats_new"; passes ""; grep -q "::warning::.*no $whats_new" "$tmp/out"
git remote add origin "$tmp/repo"; passes ""
if grep -q "::warning::" "$tmp/out"; then echo "FAIL: 0.38.0 is out already"; exit 1; fi
echo "version scripts OK"
