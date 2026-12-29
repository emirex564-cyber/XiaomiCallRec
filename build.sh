#!/bin/bash
set -e
ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="$HOME/android-sdk"
BT="$SDK/build-tools/36.0.0"
PLAT="$SDK/platforms/android-36/android.jar"
OUT="$ROOT/build"
APP="$ROOT/app"
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/obj" "$OUT/dex"
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLAT" --manifest "$APP/AndroidManifest.xml" -R "$OUT/res.zip" --java "$OUT/gen" --min-sdk-version 29 --target-sdk-version 36 --version-code 2 --version-name 1.1 --auto-add-overlay
find "$APP/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -source 11 -target 11 -encoding UTF-8 -classpath "$PLAT:$ROOT/dl/jump3r.jar" -d "$OUT/obj" @"$OUT/sources.txt" 2> "$OUT/javac.log" || { echo "JAVAC FAILED"; cat "$OUT/javac.log"; exit 1; }
grep -v "warning" "$OUT/javac.log" || true
(cd "$OUT/obj" && jar cf "$OUT/app.jar" .)
"$BT/d8" --release --min-api 29 --lib "$PLAT" --output "$OUT/dex" "$OUT/app.jar" "$ROOT/dl/jump3r.jar" 2> "$OUT/d8.log" || { echo "D8 FAILED"; tail -40 "$OUT/d8.log"; exit 1; }
grep -i "warning" "$OUT/d8.log" | head -5 || true
(cd "$OUT/dex" && zip -q -j "$OUT/base.apk" classes.dex)
"$BT/zipalign" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out "$ROOT/AramaKaydi-v1.1.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --print-certs "$ROOT/AramaKaydi-v1.1.apk" | head -5
ls -la "$ROOT/AramaKaydi-v1.1.apk"
