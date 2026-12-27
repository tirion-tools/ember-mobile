#!/usr/bin/env bash
# Host-side JNI + loopback HTTP integration test for EmberNative & EmberHttp.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/LIBEMBER.env"

LIBEMBER="${LIBEMBER_DIR:-$ROOT/.cache/libember}"
if [[ ! -f "$LIBEMBER/Cargo.toml" ]]; then
  mkdir -p "$(dirname "$LIBEMBER")"
  git clone --quiet "$LIBEMBER_REPO" "$LIBEMBER"
  git -C "$LIBEMBER" checkout --quiet "$LIBEMBER_COMMIT"
fi

JAVA_HOME_DIR="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
CARGO_BIN="${CARGO:-$HOME/.cargo/bin/cargo}"
if [[ ! -x "$CARGO_BIN" ]]; then
  CARGO_BIN="$(command -v cargo)"
fi
CARGO_DIR="$(dirname "$CARGO_BIN")"

BUILD="$ROOT/build/host-test"
mkdir -p "$BUILD/classes"

PATH="$CARGO_DIR:$PATH" CARGO_TARGET_DIR="$BUILD/cargo" \
  "$CARGO_BIN" rustc --locked --release \
  --manifest-path "$LIBEMBER/Cargo.toml" -p ember-ffi --lib --crate-type staticlib

cc -shared -fPIC -O2 \
  -I"$JAVA_HOME_DIR/include" -I"$JAVA_HOME_DIR/include/linux" \
  -I"$LIBEMBER/ffi/include" \
  "$ROOT/android/jni/ember_jni.c" \
  "$BUILD/cargo/release/libember_ffi.a" \
  -lpthread -ldl -lm \
  -o "$BUILD/libember_jni.so"

"$JAVA_HOME_DIR/bin/javac" -d "$BUILD/classes" \
  "$ROOT/android/src/com/tirion/ember/EmberNative.java" \
  "$ROOT/android/src/com/tirion/ember/EmberHttp.java" \
  "$ROOT/android/tests/HostJniTest.java"

"$JAVA_HOME_DIR/bin/java" -Djava.library.path="$BUILD" -cp "$BUILD/classes" com.tirion.ember.HostJniTest
