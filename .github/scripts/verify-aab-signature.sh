#!/usr/bin/env bash
# Checks that an Android App Bundle is signed, every entry verifies, and its
# signing certificate is the same one the APK was signed with.
#
#   verify-aab-signature.sh <app-release.aab> <app-release.apk>
#
# jarsigner exits 0 for an unsigned jar ("jar is unsigned."), so its exit code
# alone proves nothing: the output must say "jar verified.".
set -euo pipefail

aab=${1:?usage: verify-aab-signature.sh <aab> <apk>}
apk=${2:?usage: verify-aab-signature.sh <aab> <apk>}

for f in "$aab" "$apk"; do
  if [ ! -f "$f" ]; then
    echo "::error::$f is missing."
    exit 1
  fi
done

out=$(jarsigner -verify "$aab" 2>&1) || {
  echo "$out"
  echo "::error::jarsigner could not verify $aab."
  exit 1
}
if ! grep -qx "jar verified." <<<"$out"; then
  echo "$out"
  echo "::error::$aab is not signed (or not every entry is)."
  exit 1
fi

# SHA-256 of the signing certificate, lowercase hex without colons.
aab_cert=$(keytool -printcert -jarfile "$aab" | awk '/SHA256:/ {print $2; exit}' | tr -d ':' | tr 'A-F' 'a-f')
if [ -n "${APKSIGNER:-}" ]; then
  apksigner=$APKSIGNER
else
  apksigner=$(ls "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)
fi
# apksigner labels the line "Signer #1 certificate SHA-256 digest: ..." in
# some build-tools and "V2 Signer: certificate SHA-256 digest: ..." in others
# (the CI runner's), so match the digest label, not the signer prefix.
apk_cert=$("$apksigner" verify --print-certs "$apk" | awk -F'digest: ' '/certificate SHA-256 digest: / {print $2; exit}' | tr -d ':' | tr 'A-F' 'a-f')

if [ -z "$aab_cert" ] || [ -z "$apk_cert" ]; then
  echo "::error::Could not read a signing certificate (AAB: '${aab_cert}', APK: '${apk_cert}')."
  exit 1
fi
if [ "$aab_cert" != "$apk_cert" ]; then
  echo "::error::The AAB and the APK are signed with different certificates (AAB $aab_cert, APK $apk_cert)."
  exit 1
fi
echo "AAB signed and verified; certificate SHA-256 $aab_cert matches the APK."
