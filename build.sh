#!/usr/bin/env bash
# Build SankaMirror.apk tanpa Gradle: javac + d8 + aapt2 + apksigner.
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/android-tools/jdk-17.0.21.1+2}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_SDK:-$HOME/workspace/android-tools/sdk}"
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
OUT="${1:-$HOME/workspace/your_files/sankamirror/SankaMirror.apk}"
mkdir -p build "$(dirname "$OUT")"

rm -rf build/classes build/dex build/res.zip
mkdir -p build/classes build/dex

"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/unsigned.apk \
  --manifest AndroidManifest.xml \
  -I "$ANDROID_JAR" \
  -A assets \
  build/res.zip

find src -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
  -d build/classes @build/sources.txt
"$BT/d8" --lib "$ANDROID_JAR" --min-api 29 --output build/dex \
  $(find build/classes -name '*.class')

cd build/dex && zip -q ../unsigned.apk classes.dex && cd ../..
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=SankaMirror Debug,O=Ikzir,C=ID"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT"
"$BT/aapt2" dump badging "$OUT" | head -5 || true
ls -lh "$OUT"
echo "OK: $OUT"
