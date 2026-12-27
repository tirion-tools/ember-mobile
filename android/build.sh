#!/usr/bin/env bash
# Builds a self-contained signed Android APK for Tirion Ember using Android SDK Build-Tools
# (aapt2, javac, d8, zipalign, apksigner) + NDK clang + Cargo (libember_ffi).
# Zero Maven/Gradle downloads and zero Google Play Services.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/LIBEMBER.env"

ABI="arm64-v8a"
OUT_APK=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --abi) ABI="$2"; shift 2 ;;
    --out) OUT_APK="$2"; shift 2 ;;
    *) echo "unknown arg: $1" >&2; exit 2 ;;
  esac
done

case "$ABI" in
  arm64-v8a)
    RUST_TARGET="aarch64-linux-android"
    CLANG_TRIPLE="aarch64-linux-android26"
    ;;
  x86_64)
    RUST_TARGET="x86_64-linux-android"
    CLANG_TRIPLE="x86_64-linux-android26"
    ;;
  *) echo "unsupported ABI: $ABI (expected arm64-v8a or x86_64)" >&2; exit 2 ;;
esac

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -n1)}"
BT="${ANDROID_BUILD_TOOLS_DIR:-$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n1)}"
ANDROID_JAR="${ANDROID_JAR:-$(ls "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n1)}"
JAVA_BIN="${JAVA_HOME:+${JAVA_HOME}/bin}"
if [[ -z "$JAVA_BIN" ]]; then
  JAVA_BIN="$(dirname "$(command -v javac)")"
fi

RUST_BIN="${RUST_ANDROID_BIN:-$(dirname "$(command -v cargo)")}"

# Resolve pinned libember source directory
LIBEMBER="${LIBEMBER_DIR:-$ROOT/.cache/libember}"
if [[ ! -f "$LIBEMBER/Cargo.toml" ]]; then
  mkdir -p "$(dirname "$LIBEMBER")"
  git clone --quiet "$LIBEMBER_REPO" "$LIBEMBER"
  git -C "$LIBEMBER" checkout --quiet "$LIBEMBER_COMMIT"
fi

NDK_BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
CC="$NDK_BIN/${CLANG_TRIPLE}-clang"
AR="$NDK_BIN/llvm-ar"
STRIP="$NDK_BIN/llvm-strip"
TARGET_UPPER="$(echo "$RUST_TARGET" | tr 'a-z-' 'A-Z_')"
TARGET_UNDER="$(echo "$RUST_TARGET" | tr '-' '_')"

BUILD="$ROOT/build/android-${ABI}"
STAGE="$BUILD/stage"
rm -rf "$STAGE"
mkdir -p "$STAGE/res-flat" "$STAGE/gen" "$STAGE/classes" "$STAGE/dex" "$STAGE/lib/$ABI" "$ROOT/dist"

echo "[ember-android] building libember_ffi staticlib for $RUST_TARGET"
env \
  "PATH=$RUST_BIN:$PATH" \
  "CARGO_TARGET_DIR=$BUILD/cargo" \
  "CARGO_TARGET_${TARGET_UPPER}_LINKER=$CC" \
  "CC_${TARGET_UNDER}=$CC" \
  "AR_${TARGET_UNDER}=$AR" \
  "$RUST_BIN/cargo" rustc --locked --release --target "$RUST_TARGET" \
  --manifest-path "$LIBEMBER/Cargo.toml" -p ember-ffi --lib --crate-type staticlib

STATIC_LIB="$BUILD/cargo/$RUST_TARGET/release/libember_ffi.a"
echo "[ember-android] linking libember_jni.so ($ABI)"
"$CC" -shared -fPIC -O2 -Wl,--gc-sections \
  -I"$LIBEMBER/ffi/include" \
  "$ROOT/android/jni/ember_jni.c" \
  "$STATIC_LIB" \
  -o "$STAGE/lib/$ABI/libember_jni.so"
"$STRIP" --strip-unneeded "$STAGE/lib/$ABI/libember_jni.so"

echo "[ember-android] compiling resources and Java sources"
"$BT/aapt2" compile --dir "$ROOT/android/res" -o "$STAGE/res-flat/res.zip"
"$BT/aapt2" link \
  --manifest "$ROOT/android/AndroidManifest.xml" \
  -I "$ANDROID_JAR" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --java "$STAGE/gen" \
  -o "$STAGE/unsigned-res.apk" \
  "$STAGE/res-flat/res.zip"

mapfile -t JAVA_SRCS < <(find "$ROOT/android/src" "$STAGE/gen" -name '*.java' | sort)
"$JAVA_BIN/javac" -source 11 -target 11 -classpath "$ANDROID_JAR" -d "$STAGE/classes" "${JAVA_SRCS[@]}"

echo "[ember-android] dexing and packaging APK"
mapfile -t CLASS_FILES < <(find "$STAGE/classes" -name '*.class' | sort)
PATH="$JAVA_BIN:$PATH" "$BT/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$STAGE/dex" "${CLASS_FILES[@]}"

cp "$STAGE/unsigned-res.apk" "$STAGE/unaligned.apk"
(cd "$STAGE/dex" && "$JAVA_BIN/jar" uf "$STAGE/unaligned.apk" classes.dex)
(cd "$STAGE" && "$JAVA_BIN/jar" uf "$STAGE/unaligned.apk" "lib/$ABI/libember_jni.so")

"$BT/zipalign" -f 4 "$STAGE/unaligned.apk" "$STAGE/aligned.apk"

KEYSTORE="${EMBER_ANDROID_KEYSTORE:-$BUILD/debug.keystore}"
KEY_ALIAS="${EMBER_ANDROID_KEY_ALIAS:-emberdebug}"
KEY_PASS="${EMBER_ANDROID_KEY_PASS:-emberdebug}"
if [[ ! -f "$KEYSTORE" ]]; then
  "$JAVA_BIN/keytool" -genkeypair -v -keystore "$KEYSTORE" -storepass "$KEY_PASS" \
    -alias "$KEY_ALIAS" -keypass "$KEY_PASS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Ember Debug,O=Tirion Tools,C=US" >/dev/null 2>&1
fi

OUT_APK="${OUT_APK:-$ROOT/dist/ember-android-${ABI}.apk}"
PATH="$JAVA_BIN:$PATH" "$BT/apksigner" sign \
  --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass "pass:$KEY_PASS" --key-pass "pass:$KEY_PASS" \
  --out "$OUT_APK" "$STAGE/aligned.apk"
PATH="$JAVA_BIN:$PATH" "$BT/apksigner" verify "$OUT_APK"

echo "[ember-android] PASS: $OUT_APK ($(du -h "$OUT_APK" | cut -f1))"
