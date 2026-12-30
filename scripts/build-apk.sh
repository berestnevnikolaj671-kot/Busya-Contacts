#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
BUILD_DIR="${BUILD_DIR:-$HOME/.cache/busya-contacts-build}"
OUT_APK="${OUT_APK:-$PROJECT_DIR/BusyaContacts.apk}"
KEYSTORE="${KEYSTORE:-$BUILD_DIR/busya-contacts.keystore}"
ANDROID_JAR="${ANDROID_JAR:-$HOME/.cache/busya-timer-build/android-34.jar}"
ANDROID_JAR_URL="https://raw.githubusercontent.com/Sable/android-platforms/master/android-34/android.jar"

if ! command -v javac >/dev/null 2>&1; then
    JAVAC_FOUND="$(find "${PREFIX:-/usr}/lib/jvm" -maxdepth 3 -name javac -type f 2>/dev/null | head -n 1 || true)"
    if [ -n "$JAVAC_FOUND" ]; then
        PATH="$(dirname "$JAVAC_FOUND"):$PATH"
    fi
fi

mkdir -p "$BUILD_DIR/res_compiled" "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$BUILD_DIR/apk_root"

if [ ! -f "$ANDROID_JAR" ]; then
    echo "[0/5] Downloading android-34.jar..."
    mkdir -p "$(dirname "$ANDROID_JAR")"
    curl -sSL "$ANDROID_JAR_URL" -o "$ANDROID_JAR"
fi

echo "[1/5] Compiling & linking Android resources + assets with aapt2..."
rm -rf "$BUILD_DIR/res_compiled"/* "$BUILD_DIR/gen"/* "$BUILD_DIR/classes"/* "$BUILD_DIR/dex"/* \
       "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

aapt2 compile --dir "$PROJECT_DIR/android/app/src/main/res" -o "$BUILD_DIR/res_compiled"
aapt2 link \
    -I "$ANDROID_JAR" \
    --manifest "$PROJECT_DIR/android/app/src/main/AndroidManifest.xml" \
    -A "$PROJECT_DIR/android/app/src/main/assets" \
    --java "$BUILD_DIR/gen" \
    -o "$BUILD_DIR/unaligned.apk" \
    "$BUILD_DIR/res_compiled"/*.flat

echo "[2/5] Compiling Java sources..."
JAVA_SOURCES=()
while IFS= read -r f; do
    JAVA_SOURCES+=("$f")
done < <(find "$PROJECT_DIR/android/app/src/main/java" -name '*.java' -type f)

javac \
    --release 8 \
    -encoding UTF-8 \
    -cp "$ANDROID_JAR" \
    -d "$BUILD_DIR/classes" \
    "$BUILD_DIR/gen/org/busya/contacts/R.java" \
    "${JAVA_SOURCES[@]}"

echo "[3/5] Converting bytecode to DEX with d8..."
CLASS_FILES=()
while IFS= read -r f; do
    CLASS_FILES+=("$f")
done < <(find "$BUILD_DIR/classes" -name '*.class' -type f)

d8 \
    --lib "$ANDROID_JAR" \
    --min-api 24 \
    --output "$BUILD_DIR/dex" \
    "${CLASS_FILES[@]}"

cp "$BUILD_DIR/dex/classes.dex" "$BUILD_DIR/apk_root/classes.dex"

echo "[4/5] Packaging classes.dex into APK..."
(
    cd "$BUILD_DIR/apk_root"
    zip -r -u "$BUILD_DIR/unaligned.apk" classes.dex
)

echo "[5/5] Aligning & signing APK with permanent release keystore..."
zipalign -f -p 4 "$BUILD_DIR/unaligned.apk" "$BUILD_DIR/aligned.apk"

KEY_ALIAS="${KEY_ALIAS:-localdev}"
KEYSTORE_PASS="${KEYSTORE_PASS:-changeme}"
KEY_PASS="${KEY_PASS:-$KEYSTORE_PASS}"

if [ -f "$BUILD_DIR/keystore.env" ]; then
    # Optional local-only credentials file kept outside the repository
    # shellcheck disable=SC1091
    . "$BUILD_DIR/keystore.env"
fi

if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair \
        -v \
        -keystore "$KEYSTORE" \
        -storepass "$KEYSTORE_PASS" \
        -alias "$KEY_ALIAS" \
        -keypass "$KEY_PASS" \
        -keyalg RSA \
        -keysize 2048 \
        -validity 10000 \
        -dname "CN=BusyaTM Contacts,O=BusyaTM,C=RU"
fi

apksigner sign \
    --ks "$KEYSTORE" \
    --ks-pass "pass:$KEYSTORE_PASS" \
    --key-pass "pass:$KEY_PASS" \
    --ks-key-alias "$KEY_ALIAS" \
    --out "$OUT_APK" \
    "$BUILD_DIR/aligned.apk"

apksigner verify --verbose "$OUT_APK"
ls -lh "$OUT_APK"
echo "Done! APK saved to: $OUT_APK"
