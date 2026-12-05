#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT_DIR"

SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="$SDK_ROOT/build-tools/35.0.0"
ANDROID_JAR="$SDK_ROOT/platforms/android-35/android.jar"

AAPT2="$BUILD_TOOLS/aapt2"
D8="$BUILD_TOOLS/d8"
ZIPALIGN="$BUILD_TOOLS/zipalign"
APKSIGNER="$BUILD_TOOLS/apksigner"

KEYSTORE="android/keystore/newyearvibe.jks"
KEY_ALIAS="newyearvibe"
KEY_PASS="newyearvibe2026"

WORK_DIR="build/android"
rm -rf "$WORK_DIR"
mkdir -p "$WORK_DIR/gen" "$WORK_DIR/classes" "$WORK_DIR/dex"

if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -v -keystore "$KEYSTORE" \
    -storepass "$KEY_PASS" -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=NewYearVibe, OU=DesktopAndMobile, O=AlexanderStarchenko, L=Moscow, C=RU"
fi

echo "[1/5] Compiling Android resources with aapt2..."
"$AAPT2" compile --dir android/res -o "$WORK_DIR/res.zip"

echo "[2/5] Linking resources and generating R.java..."
"$AAPT2" link \
  -o "$WORK_DIR/unaligned.apk" \
  -I "$ANDROID_JAR" \
  --manifest android/AndroidManifest.xml \
  --java "$WORK_DIR/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --version-code 5 \
  --version-name 1.1.2 \
  "$WORK_DIR/res.zip"

echo "[3/5] Compiling Java sources..."
mapfile -t JAVA_SRCS < <(find android/src "$WORK_DIR/gen" -name '*.java' | sort)
javac -encoding UTF-8 -source 11 -target 11 -Xlint:all,-options \
  -classpath "$ANDROID_JAR" \
  -d "$WORK_DIR/classes" \
  "${JAVA_SRCS[@]}"

echo "[4/5] Converting bytecode to DEX with d8..."
mapfile -t CLASS_FILES < <(find "$WORK_DIR/classes" -name '*.class' | sort)
"$D8" --min-api 26 --lib "$ANDROID_JAR" --output "$WORK_DIR/dex" "${CLASS_FILES[@]}"

echo "[5/5] Packaging, zipaligning, and signing APK..."
python3 - <<'EOF'
import zipfile
with zipfile.ZipFile('build/android/unaligned.apk', 'a', compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write('build/android/dex/classes.dex', 'classes.dex')
EOF

"$ZIPALIGN" -f -p 4 "$WORK_DIR/unaligned.apk" "$WORK_DIR/aligned.apk"

"$APKSIGNER" sign \
  --ks "$KEYSTORE" \
  --ks-pass "pass:$KEY_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --ks-key-alias "$KEY_ALIAS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out build/NewYearVibe.apk \
  "$WORK_DIR/aligned.apk"

"$APKSIGNER" verify --verbose build/NewYearVibe.apk
echo "Built and signed: build/NewYearVibe.apk"
