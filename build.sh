#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
ANDROID_JAR="${ANDROID_JAR:-$HOME/workspace/framejp/tools/android-35/android.jar}"
SRC="$ROOT/app/src/main"; BUILD="$ROOT/build"; OUT="${OUT:-$ROOT/dist/FlipMusicJP-v5.2.27.apk}"
KEYSTORE="${KEYSTORE:-$ROOT/flipmusicjp-release.keystore}"; KEY_ALIAS="${KEY_ALIAS:-flipmusicjp}"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk-17.0.21.1+2}"
export PATH="$JAVA_HOME/bin:$HOME/workspace/tools/android-15:$PATH"
: "${KEYSTORE_PASS:?KEYSTORE_PASS required}"
rm -rf "$BUILD"; mkdir -p "$BUILD/classes" "$BUILD/dex" "$(dirname "$OUT")"
aapt2 compile --dir "$SRC/res" -o "$BUILD/res.zip"
aapt2 link -o "$BUILD/base.apk" -I "$ANDROID_JAR" --manifest "$SRC/AndroidManifest.xml" --version-code 79 --version-name 5.2.27 "$BUILD/res.zip" --java "$BUILD/gen"
# Shizuku連携用AIDL（IShellService）を生成
mkdir -p "$BUILD/aidl-gen"
for aidl_file in $(find "$SRC/aidl" -name '*.aidl'); do
  aidl -I"$SRC/aidl" -o"$BUILD/aidl-gen" "$aidl_file"
done
SHIZUKU_CP="$ROOT/libs/shizuku-api.jar:$ROOT/libs/shizuku-provider.jar:$ROOT/libs/shizuku-aidl.jar:$ROOT/libs/shizuku-shared.jar"
find "$SRC/java" "$BUILD/gen" "$BUILD/aidl-gen" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR:$SHIZUKU_CP" -d "$BUILD/classes" @"$BUILD/sources.txt"
# Shizuku API（公式、約60KB）もdexに含める
mkdir -p "$BUILD/shizuku-classes"
for jar in "$ROOT"/libs/shizuku-*.jar; do
  (cd "$BUILD/shizuku-classes" && jar xf "$jar")
done
d8 --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD/dex" $(find "$BUILD/classes" "$BUILD/shizuku-classes" -name '*.class')
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
cd "$BUILD/dex" && zip -q "$BUILD/unsigned.apk" classes.dex && cd "$ROOT"
zipalign -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" -dname "CN=flipmusicjp, O=flipmusicjp, C=JP"
fi
apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass "pass:$KEYSTORE_PASS" \
  --key-pass "pass:$KEYSTORE_PASS" --out "$OUT" "$BUILD/aligned.apk"
apksigner verify --verbose "$OUT" | head -5
zipalign -c -p 4 "$OUT" && echo "zipalign: OK"
ls -lh "$OUT"
