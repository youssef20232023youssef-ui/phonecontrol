#!/usr/bin/env bash
# Builds cloudflared from source for Android ABIs and places each binary as jniLibs/<abi>/libcloudflared.so
# Usage: third_party/cloudflared/build.sh app/src/main/jniLibs
set -euo pipefail
TAG="${CLOUDFLARED_TAG:-2025.2.1}"
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$(cd "${1:?usage: build.sh <jniLibs dir>}" 2>/dev/null && pwd || (mkdir -p "$1" && cd "$1" && pwd))"
WORK="$(mktemp -d)"
echo ">> cloudflared $TAG -> $OUT"
git clone --depth 1 --branch "$TAG" https://github.com/cloudflare/cloudflared "$WORK/cf"
cp "$HERE/patches/android_dns.go" "$WORK/cf/cmd/cloudflared/android_dns.go"
cd "$WORK/cf"
# Static linux binaries (CGO disabled) run fine on Android's kernel and need no NDK; the DNS patch fixes the missing resolv.conf.
build() { # abi goarch [goarm]
  local abi="$1" arch="$2" arm="${3:-}"
  mkdir -p "$OUT/$abi"
  env CGO_ENABLED=0 GOOS=linux GOARCH="$arch" ${arm:+GOARM=$arm} \
    go build -trimpath -ldflags "-s -w -X main.Version=$TAG -X main.BuildTime=$(date -u +%Y-%m-%dT%H:%M:%SZ)" -o "$OUT/$abi/libcloudflared.so" ./cmd/cloudflared
  chmod 755 "$OUT/$abi/libcloudflared.so"
  file "$OUT/$abi/libcloudflared.so"
  [ "$(stat -c %s "$OUT/$abi/libcloudflared.so")" -gt 5000000 ] || { echo "binary too small: build failed"; exit 1; }
}
build arm64-v8a arm64
build armeabi-v7a arm 7
build x86_64 amd64
echo ">> done"
