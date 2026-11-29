#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT_DIR="${1:-$ROOT/app/build/generated/aether/jniLibs}"
TARGET="aarch64-linux-android"
ABI="arm64-v8a"

SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
NDK_ROOT="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$NDK_ROOT" && -n "$SDK_ROOT" ]]; then
  NDK_ROOT="$SDK_ROOT/ndk/27.2.12479018"
fi
if [[ ! -d "$NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin" ]]; then
  echo "Android NDK 27.2.12479018 is required (set ANDROID_NDK_HOME)" >&2
  exit 1
fi
if ! command -v cargo >/dev/null 2>&1 || ! command -v rustup >/dev/null 2>&1; then
  echo "Rust cargo and rustup are required to build the Aether Android core" >&2
  exit 1
fi

export ANDROID_NDK_HOME="$NDK_ROOT"
export ANDROID_NDK_ROOT="$NDK_ROOT"
export BORING_BSSL_RUST_CPPLIB_aarch64_linux_android='static:-bundle=c++'
export CARGO_TARGET_DIR="$ROOT/app/build/generated/aether/cargo-target"
rustup target add "$TARGET" >/dev/null
if ! command -v cargo-ndk >/dev/null 2>&1; then
  cargo install cargo-ndk --locked
fi

BUILD_LOG="${TMPDIR:-/tmp}/devcop-aether-android-build.log"
cd "$ROOT/engine/aether-android"
if cargo ndk -t "$ABI" --platform 26 build \
  --manifest-path "$ROOT/engine/aether-android/Cargo.toml" --release 2>&1 | tee "$BUILD_LOG"; then
  :
else
  status=${PIPESTATUS[0]}
  if [[ -n "${GITHUB_ACTIONS:-}" ]]; then
    details="$(tail -n 70 "$BUILD_LOG" | python3 -c 'import sys; s=sys.stdin.read(); print(s.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A").replace(":", "%3A").replace(",", "%2C"))')"
    echo "::error title=Aether Android native build failed::$details"
  fi
  exit "$status"
fi

NATIVE_LIB="$CARGO_TARGET_DIR/$TARGET/release/libdevcop_aether_android.so"
LLVM_READELF="$NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
if "$LLVM_READELF" --dyn-syms --wide "$NATIVE_LIB" | grep -Eq 'UND +SSL_CTX_set_grease_sigalgs_enabled([@[:space:]]|$)'; then
  echo "Android Aether library still imports unsupported SSL_CTX_set_grease_sigalgs_enabled" >&2
  exit 1
fi

mkdir -p "$OUT_DIR/$ABI"
install -m 0644 "$NATIVE_LIB" "$OUT_DIR/$ABI/libdevcop_aether_android.so"
