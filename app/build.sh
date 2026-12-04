#!/bin/bash
# Build Muse Timeline (Device Assistance plugin for Google Maps
# Timeline export automation; framework-only, no AndroidX — the
# same raw javac/d8/aapt2 pattern as the host build and the Duo
# and Buds plugins).
#
# Signing: the Muse FAMILY keystore (the Device Assistance
# project's keystore). Sharing the host's cert is what makes the
# signature-level COMMANDS permission real. The keystore itself
# is never committed anywhere.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-$HOME/workspace/meta-muse-widget/tools/sdk}"
export JAVA_HOME="$HOME/workspace/custom-skills/local-rea/tools/jdk"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
KS="$HOME/workspace/muse-device-assistance/app/keystore/musephonebridge.keystore"
KS_PASS_FILE="$HOME/workspace/muse-device-assistance/app/keystore/keystore-password.txt"
FAMILY_CERT_SHA256="4dcb45fa69b2d82ffad68f877ab491b29d989188b09bcad55f3578906d477236"
VERSION_CODE=4
VERSION_NAME="1.0.3"
PKG_PATH="com/jonathancruzate/metamusetimeline"

if [ ! -f "$KS" ]; then
  echo "GUARD FAIL: family keystore not found at $KS" >&2; exit 1
fi
if [ ! -f "$ANDROID_JAR" ]; then
  echo "GUARD FAIL: android.jar not found at $ANDROID_JAR" >&2; exit 1
fi
PASS="$(cat "$KS_PASS_FILE")"

rm -rf build
mkdir -p build/gen build/classes build/dex

echo "== aapt2 compile + link =="
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --java build/gen \
  --min-sdk-version 29 --target-sdk-version 35 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  build/res.zip

echo "== javac =="
find src build/gen -name "*.java" > build/sources.txt
javac -source 11 -target 11 -cp "$ANDROID_JAR" -d build/classes @build/sources.txt

CLASS_COUNT="$(find build/classes/$PKG_PATH -name '*.class' | wc -l)"
if [ "$CLASS_COUNT" -lt 10 ]; then
  echo "GUARD FAIL: only $CLASS_COUNT app classes compiled" >&2; exit 1
fi
echo "app classes: $CLASS_COUNT"

echo "== d8 =="
"$BT/d8" --release --min-api 29 --lib "$ANDROID_JAR" \
  --output build/dex $(find build/classes -name "*.class")

"$BT/dexdump" -f build/dex/classes.dex > build/dexdump.txt
for cls in $(cd build/classes && find $PKG_PATH -name '*.class' | sed 's#/#.#g; s#\.class$##'); do
  grep -q "Class descriptor.*L$(echo "$cls" | tr '.' '/');" build/dexdump.txt \
    || { echo "GUARD FAIL: $cls missing from dex" >&2; exit 1; }
done
if grep -q "Landroidx/" build/dexdump.txt; then
  echo "GUARD FAIL: androidx reference in dex" >&2; exit 1
fi
# Plugin drawer rule guard: no launcher intent may ship.
if grep -q "android.intent.category.LAUNCHER" build/dexdump.txt; then
  echo "GUARD FAIL: LAUNCHER category in dex" >&2; exit 1
fi
echo "dex guards passed"

echo "== package + sign =="
cp build/unsigned.apk build/app.apk
cd build
zip -j app.apk dex/classes.dex >/dev/null
cd ..
"$BT/zipalign" -f 4 build/app.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out "Muse-Timeline-${VERSION_NAME}.apk" build/aligned.apk
"$BT/apksigner" verify --print-certs "Muse-Timeline-${VERSION_NAME}.apk"
CERT_LINE="$("$BT/apksigner" verify --print-certs "Muse-Timeline-${VERSION_NAME}.apk" | grep -i 'SHA-256 digest' | head -1 | tr -d ' :' | sed 's/.*SHA-256digest//I' | tr 'A-F' 'a-f')"
if [ "$CERT_LINE" != "$FAMILY_CERT_SHA256" ]; then
  echo "GUARD FAIL: signer cert $CERT_LINE != family cert $FAMILY_CERT_SHA256" >&2; exit 1
fi
echo "cert guard passed"
ls -la "Muse-Timeline-${VERSION_NAME}.apk"
sha256sum "Muse-Timeline-${VERSION_NAME}.apk"
