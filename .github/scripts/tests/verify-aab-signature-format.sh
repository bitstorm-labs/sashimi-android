#!/usr/bin/env bash
# Both apksigner output formats must yield the same certificate digest.
# Uses a stand-in apksigner (APKSIGNER) and stand-in keytool/jarsigner on PATH.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
digest=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
colon=$(echo "$digest" | sed -E 's/(..)/\1:/g; s/:$//' | tr 'a-f' 'A-F')
touch "$tmp/a.aab" "$tmp/a.apk"
mkdir "$tmp/bin"
printf '#!/bin/sh\necho "jar verified."\n' > "$tmp/bin/jarsigner"
printf '#!/bin/sh\necho "  SHA256: %s"\n' "$colon" > "$tmp/bin/keytool"
chmod +x "$tmp/bin/"*
for fmt in "Signer #1 certificate SHA-256 digest: $digest" "V2 Signer: certificate SHA-256 digest: $digest"; do
  printf '#!/bin/sh\necho "%s"\n' "$fmt" > "$tmp/apksigner"; chmod +x "$tmp/apksigner"
  out=$(PATH="$tmp/bin:$PATH" APKSIGNER="$tmp/apksigner" bash "$here/../verify-aab-signature.sh" "$tmp/a.aab" "$tmp/a.apk")
  grep -q "matches the APK" <<<"$out" || { echo "FAIL for format: $fmt"; echo "$out"; exit 1; }
done
echo "verify-aab-signature: both apksigner formats OK"
