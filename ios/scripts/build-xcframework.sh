#!/usr/bin/env bash
# Builds EmberFFI.xcframework from pinned libember (ember-ffi staticlib) for iOS device + simulator.
# Run on macOS with Xcode Command Line Tools + rustup targets:
#   rustup target add aarch64-apple-ios aarch64-apple-ios-sim
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
source "$ROOT/LIBEMBER.env"

LIBEMBER="${LIBEMBER_DIR:-$ROOT/.cache/libember}"
if [[ ! -f "$LIBEMBER/Cargo.toml" ]]; then
  mkdir -p "$(dirname "$LIBEMBER")"
  git clone --quiet "$LIBEMBER_REPO" "$LIBEMBER"
  git -C "$LIBEMBER" checkout --quiet "$LIBEMBER_COMMIT"
fi

BUILD="$ROOT/build/ios"
HEADERS="$BUILD/headers"
OUT="$ROOT/ios/Frameworks/EmberFFI.xcframework"
rm -rf "$HEADERS" "$OUT"
mkdir -p "$HEADERS" "$(dirname "$OUT")"

cp "$LIBEMBER/ffi/include/ember.h" "$HEADERS/ember.h"
cat > "$HEADERS/module.modulemap" <<'EOF'
module EmberFFI {
    header "ember.h"
    export *
}
EOF

echo "[ember-ios] building libember_ffi.a for aarch64-apple-ios"
CARGO_TARGET_DIR="$BUILD/cargo" cargo rustc --locked --release --target aarch64-apple-ios \
  --manifest-path "$LIBEMBER/Cargo.toml" -p ember-ffi --lib --crate-type staticlib

echo "[ember-ios] building libember_ffi.a for aarch64-apple-ios-sim"
CARGO_TARGET_DIR="$BUILD/cargo" cargo rustc --locked --release --target aarch64-apple-ios-sim \
  --manifest-path "$LIBEMBER/Cargo.toml" -p ember-ffi --lib --crate-type staticlib

xcodebuild -create-xcframework \
  -library "$BUILD/cargo/aarch64-apple-ios/release/libember_ffi.a" -headers "$HEADERS" \
  -library "$BUILD/cargo/aarch64-apple-ios-sim/release/libember_ffi.a" -headers "$HEADERS" \
  -output "$OUT"

echo "[ember-ios] PASS: $OUT"
