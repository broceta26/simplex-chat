#!/usr/bin/env bash
# Checks a release APK that is signed later, outside CI:
# it has no signature, its manifest isn't debuggable, and its images are the given assets'.
# Usage: check-release-apk.sh <apk> <assets dir>
set -euo pipefail

apk=$1
assets=$2

tool() {
  local path
  path=$(find "$ANDROID_HOME/build-tools" -name "$1" -type f | sort -V | tail -n 1)
  [ -n "$path" ] || { echo "::error::no $1 in $ANDROID_HOME/build-tools"; exit 1; }
  echo "$path"
}
aapt2=$(tool aapt2)
apksigner=$(tool apksigner)
failed=0
fail() { echo "::error::$1"; failed=1; }

echo "== APK"
ls -l "$apk"
sha256sum "$apk"

echo "== signature"
# v1 signs with META-INF files, v2 and later with a block whose magic is "APK Sig Block 42"
v1=$(unzip -Z1 "$apk" | grep -E '^META-INF/[^/]+\.(SF|RSA|DSA|EC)$' || true)
v2=$(LC_ALL=C grep -a -c 'APK Sig Block 42' "$apk" || true)
echo "v1 signature files: ${v1:-none}"
echo "APK signing blocks: $v2"
[ -z "$v1" ] || fail "the APK has v1 signature files"
[ "$v2" = 0 ] || fail "the APK has an APK signing block"
if "$apksigner" verify --print-certs "$apk" > "$RUNNER_TEMP/apksigner.log" 2>&1; then
  cat "$RUNNER_TEMP/apksigner.log"
  fail "apksigner verifies the APK, so it is signed"
else
  echo "apksigner verify fails as expected for an unsigned APK:"
  cat "$RUNNER_TEMP/apksigner.log"
fi

echo "== manifest"
"$aapt2" dump badging "$apk" > "$RUNNER_TEMP/badging.txt"
grep -E "^(package|sdkVersion|targetSdkVersion|application-label|native-code):" "$RUNNER_TEMP/badging.txt"
grep -q "^package: name='com.balkanbug.chat' " "$RUNNER_TEMP/badging.txt" || fail "the package isn't com.balkanbug.chat"
if grep -q '^application-debuggable' "$RUNNER_TEMP/badging.txt"; then
  fail "badging says application-debuggable"
else
  echo "badging: no application-debuggable"
fi
"$aapt2" dump xmltree --file AndroidManifest.xml "$apk" > "$RUNNER_TEMP/manifest.txt"
grep -E 'android:(debuggable|testOnly|allowBackup|extractNativeLibs|usesCleartextTraffic)' "$RUNNER_TEMP/manifest.txt" || true
if grep -E 'android:debuggable' "$RUNNER_TEMP/manifest.txt" | grep -q -- '=true\|0xffffffff'; then
  fail "the manifest has android:debuggable=true"
else
  echo "manifest: android:debuggable is not true"
fi
if grep -E 'android:testOnly' "$RUNNER_TEMP/manifest.txt" | grep -q -- '=true\|0xffffffff'; then
  fail "the manifest has android:testOnly=true"
fi

echo "== native libraries"
unzip -l "$apk" | grep -E ' lib/' || fail "the APK has no native libraries"
if unzip -Z1 "$apk" | grep -E '^lib/' | grep -v '^lib/arm64-v8a/'; then
  fail "the APK has native libraries for other ABIs"
fi

echo "== assets"
images="$assets/multiplatform/resources/MR/images"
total=0
same=0
while IFS= read -r file; do
  name=${file#"$images"/}
  total=$((total + 1))
  if [ "$(unzip -p "$apk" "assets/simplex/MR/images/$name" 2>/dev/null | sha256sum)" = "$(sha256sum < "$file")" ]; then
    same=$((same + 1))
  else
    echo "differs or missing: assets/simplex/MR/images/$name"
  fi
done < <(find "$images" -type f | sort)
echo "$same of $total images in $images are in the APK unchanged"
[ "$total" -gt 0 ] && [ "$same" = "$total" ] || fail "the APK doesn't have all of $images"

exit "$failed"
