#!/usr/bin/env bash
# Verifies the phone and watch APKs from one build before anything is published.
# Usage: ci/verify-apks.sh <phone.apk> <wear.apk> <expected-app-id> <out-dir> [expected-cert-sha256]
set -euo pipefail

PHONE="$1"; WEAR="$2"; APP_ID="$3"; OUT="$4"; EXPECTED_CERT="${5:-}"
BT="${ANDROID_HOME}/build-tools/${BUILD_TOOLS_VERSION}"
APKSIGNER="${BT}/apksigner"
AAPT2="${BT}/aapt2"

fail() { echo "::error::$*"; exit 1; }

for f in "$PHONE" "$WEAR"; do
  [[ -s "$f" ]] || fail "Missing or empty APK: $f"
done

badging() { "$AAPT2" dump badging "$1"; }
# Leading space so "name" doesn't match "platformBuildVersionName".
field() { sed -n "s/.* $2='\([^']*\)'.*/\1/p" <<<"$1" | head -1; }

PB="$(badging "$PHONE")"; WB="$(badging "$WEAR")"
P_ID="$(field "$(grep '^package:' <<<"$PB")" name)"
W_ID="$(field "$(grep '^package:' <<<"$WB")" name)"
P_VC="$(field "$(grep '^package:' <<<"$PB")" versionCode)"
W_VC="$(field "$(grep '^package:' <<<"$WB")" versionCode)"
P_VN="$(field "$(grep '^package:' <<<"$PB")" versionName)"
W_VN="$(field "$(grep '^package:' <<<"$WB")" versionName)"

[[ "$P_ID" == "$APP_ID" ]] || fail "Phone application ID is '$P_ID', expected '$APP_ID'"
[[ "$W_ID" == "$APP_ID" ]] || fail "Watch application ID is '$W_ID', expected '$APP_ID'"
[[ "$P_VC" == "$W_VC" ]] || fail "versionCode differs: phone $P_VC, watch $W_VC"
[[ "$P_VN" == "$W_VN" ]] || fail "versionName differs: phone $P_VN, watch $W_VN"
[[ -n "$P_VC" && "$P_VC" -ge 1 ]] || fail "Invalid versionCode '$P_VC'"

grep -q "uses-feature: name='android.hardware.type.watch'" <<<"$WB" || fail "Watch APK does not declare android.hardware.type.watch"
if grep -q "uses-feature: name='android.hardware.type.watch'" <<<"$PB"; then fail "Phone APK must not require a watch"; fi

"$APKSIGNER" verify --verbose "$PHONE" >/dev/null || fail "Phone APK signature verification failed"
"$APKSIGNER" verify --verbose "$WEAR" >/dev/null || fail "Watch APK signature verification failed"

cert() { "$APKSIGNER" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p' | head -1; }
P_CERT="$(cert "$PHONE")"; W_CERT="$(cert "$WEAR")"
[[ -n "$P_CERT" ]] || fail "Could not read phone signing certificate"
[[ "$P_CERT" == "$W_CERT" ]] || fail "Signing certificates differ: phone $P_CERT, watch $W_CERT"
if [[ -n "$EXPECTED_CERT" && "$P_CERT" != "$EXPECTED_CERT" ]]; then fail "APKs are signed with $P_CERT, expected $EXPECTED_CERT"; fi

mkdir -p "$OUT/phone" "$OUT/wear"
cp "$PHONE" "$OUT/phone/repulse-phone-debug.apk"
cp "$WEAR" "$OUT/wear/repulse-wear-debug.apk"

write_meta() {
  local dir="$1" apk="$2"
  (cd "$dir" && sha256sum "$apk" > SHA256SUMS.txt)
  cat > "$dir/build-info.txt" <<META
artifact: $apk
application_id: $APP_ID
version_name: $P_VN
version_code: $P_VC
commit: ${GITHUB_SHA:-unknown}
run: ${GITHUB_SERVER_URL:-}/${GITHUB_REPOSITORY:-}/actions/runs/${GITHUB_RUN_ID:-}
run_attempt: ${GITHUB_RUN_ATTEMPT:-}
signing_cert_sha256: $P_CERT
signing_note: Fixed REPULSE debug key (signing/README.md). Debug builds update in place over each other.
META
}
write_meta "$OUT/phone" repulse-phone-debug.apk
write_meta "$OUT/wear" repulse-wear-debug.apk

{
  echo "PHONE_SHA256=$(cut -d' ' -f1 "$OUT/phone/SHA256SUMS.txt")"
  echo "WEAR_SHA256=$(cut -d' ' -f1 "$OUT/wear/SHA256SUMS.txt")"
  echo "CERT_SHA256=$P_CERT"
  echo "VERSION=$P_VN ($P_VC)"
} >> "${GITHUB_OUTPUT:-/dev/null}"

echo "Verified: $APP_ID $P_VN ($P_VC), cert $P_CERT"
