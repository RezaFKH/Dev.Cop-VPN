#!/usr/bin/env bash
set -euo pipefail

ENGINE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_ROOT="$(cd "$ENGINE_DIR/.." && pwd)"
OUTPUT_DIR="${1:-$REPO_ROOT/app/build/generated/engine}"
TARGETS="${GO_MOBILE_TARGETS:-android/arm64}"

if ! command -v gomobile >/dev/null 2>&1; then
  echo "gomobile is required; see engine/GO_TOOLS.md" >&2
  exit 1
fi
if ! grep -q '^tool golang.org/x/mobile/cmd/gomobile$' "$ENGINE_DIR/go.mod"; then
  echo "Register gomobile in the engine module first: go get -tool golang.org/x/mobile/cmd/gomobile@v0.0.0-20261117202452-47699113848a" >&2
  exit 1
fi
if [[ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ]]; then
  echo "ANDROID_HOME (or ANDROID_SDK_ROOT) must point to an Android SDK" >&2
  exit 1
fi

mkdir -p "$OUTPUT_DIR"
cd "$ENGINE_DIR"
gomobile bind \
  -target="$TARGETS" \
  -androidapi=26 \
  -javapkg=app.devcop.engine \
  -o "$OUTPUT_DIR/devcop-engine.aar" \
  ./android

printf 'Built %s\n' "$OUTPUT_DIR/devcop-engine.aar"
