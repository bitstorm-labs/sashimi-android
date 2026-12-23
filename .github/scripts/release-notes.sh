#!/usr/bin/env bash
# Release notes for a tag. Usage: release-notes.sh <tag> <owner/repo>
#
# Written in release-notes/<version>.md, such as release-notes/0.38.0-beta2.md, with a
# link to every change below them. Without that file they cover the whole version: a part
# for every test build since the last finished version, newest first. GitHub writes each
# part from the pull requests in it.
set -euo pipefail

tag="$1"
repo="$2"
version="${tag#v}"
version="${version%%-*}"
finished="$(git tag --list 'v*' --merged "$tag" | grep -v -e - -e "^v$version\$" | sort -V | tail -1 || true)"

written="release-notes/${tag#v}.md"
if [ -f "$written" ]; then
  cat "$written"
  if [ -n "$finished" ]; then
    printf '\n**Every change**: https://github.com/%s/compare/%s...%s\n' "$repo" "$finished" "$tag"
  fi
  exit 0
fi

part() { # <tag> <tag before it, or nothing>
  local title="${1#v}"
  if [[ "$title" == *-beta* ]]; then title="${title%%-*} (beta ${title##*-beta})"; fi
  printf '# %s\n\n' "$title"
  local since=()
  if [ -n "$2" ]; then since=(-f "previous_tag_name=$2"); fi
  gh api "repos/$repo/releases/generate-notes" -f "tag_name=$1" ${since[@]+"${since[@]}"} --jq .body
  printf '\n'
}

newer=""
if [ "$tag" = "v$version" ]; then newer="$tag"; fi
while read -r beta; do
  [ -n "$beta" ] || continue
  if [ -n "$newer" ]; then part "$newer" "$beta"; fi
  newer="$beta"
done < <(git tag --list "v$version-beta*" --merged "$tag" | sort -rV)
part "$newer" "$finished"
