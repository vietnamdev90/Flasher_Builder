#!/usr/bin/env bash
# Prepares arm64-v8a lpmake binary at app/src/main/jniLibs/arm64-v8a/liblpmake.so.
# Usage:
#   ./scripts/build_lpmake_arm64.sh --prebuilt     # Fetch static musl aarch64 lpmake (fast, default)
#   ./scripts/build_lpmake_arm64.sh --from-source  # Cross-compile lpmake from AOSP source via Android NDK + Meson
set -euo pipefail

MODE="${1:---prebuilt}"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
OUT_BIN="$ROOT_DIR/app/src/main/jniLibs/arm64-v8a/liblpmake.so"
WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT

mkdir -p "$(dirname "$OUT_BIN")"

verify_arm64_elf() {
  local bin="$1"
  file "$bin" | grep -qiE "aarch64|arm64" || {
    echo "ERROR: $bin is not an ARM64 ELF executable:" >&2
    file "$bin" >&2
    exit 1
  }
}

if [[ "$MODE" == "--from-source" ]]; then
  echo "[lpmake] Cross-compiling lpmake for arm64-v8a from meator/android-tools-static..."
  if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    echo "ERROR: ANDROID_NDK_HOME is not set." >&2
    exit 1
  fi
  TOOLCHAIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
  cat > "$WORK_DIR/android-arm64.ini" <<EOF
[binaries]
c = '$TOOLCHAIN/aarch64-linux-android28-clang'
cpp = '$TOOLCHAIN/aarch64-linux-android28-clang++'
ar = '$TOOLCHAIN/llvm-ar'
strip = '$TOOLCHAIN/llvm-strip'
pkg-config = 'false'

[built-in options]
c_args = ['-O2', '-fPIE']
cpp_args = ['-O2', '-fPIE']
c_link_args = ['-static-libstdc++', '-fPIE', '-pie']
cpp_link_args = ['-static-libstdc++', '-fPIE', '-pie']

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
EOF

  git clone --depth 1 --branch 36.0.1 https://github.com/meator/android-tools-static.git "$WORK_DIR/src"
  meson setup "$WORK_DIR/build" "$WORK_DIR/src"     --cross-file "$WORK_DIR/android-arm64.ini"     --buildtype=release     --default-library=static     -Dbuild_adb=false     -Dbuild_fastboot=false     -Dbuild_mke2fs=false     -Dbuild_e2fsdroid=false     -Dbuild_ext2simg=false     -Dbuild_lpmake=true
  ninja -C "$WORK_DIR/build" lpmake
  FOUND="$(find "$WORK_DIR/build" -maxdepth 3 -type f -name lpmake | head -n 1)"
  if [[ -z "$FOUND" ]]; then
    echo "ERROR: lpmake binary not found after build." >&2
    exit 1
  fi
  "$TOOLCHAIN/llvm-strip" "$FOUND" || true
  verify_arm64_elf "$FOUND"
  cp "$FOUND" "$OUT_BIN"
  chmod +x "$OUT_BIN"
  echo "[lpmake] Built from source -> $OUT_BIN"
  file "$OUT_BIN"
else
  echo "[lpmake] Fetching static aarch64 lpmake (meator/android-tools-static 36.0.1)..."
  URL="https://github.com/meator/android-tools-static/releases/download/36.0.1/android-tools-static-36.0.1-linux-nativelayout-aarch64.tar.gz"
  curl -fSL "$URL" -o "$WORK_DIR/android-tools.tar.gz"
  tar -xzf "$WORK_DIR/android-tools.tar.gz" -C "$WORK_DIR"
  FOUND="$(find "$WORK_DIR" -type f -name lpmake | head -n 1)"
  if [[ -z "$FOUND" ]]; then
    echo "ERROR: lpmake not found inside downloaded archive." >&2
    exit 1
  fi
  verify_arm64_elf "$FOUND"
  cp "$FOUND" "$OUT_BIN"
  chmod +x "$OUT_BIN"
  echo "[lpmake] Installed static prebuilt -> $OUT_BIN"
  file "$OUT_BIN"

  # Also bundle companion ROM build tools from the same android-tools-static archive if present
  for EXTRA in lpunpack lpdump simg2img img2simg; do
    EXTRA_FOUND="$(find "$WORK_DIR" -type f -name "$EXTRA" | head -n 1 || true)"
    if [[ -n "$EXTRA_FOUND" ]]; then
      if file "$EXTRA_FOUND" | grep -qiE "aarch64|arm64"; then
        cp "$EXTRA_FOUND" "$ROOT_DIR/app/src/main/jniLibs/arm64-v8a/lib${EXTRA}.so"
        chmod +x "$ROOT_DIR/app/src/main/jniLibs/arm64-v8a/lib${EXTRA}.so"
        echo "[$EXTRA] Installed static prebuilt -> lib${EXTRA}.so"
      fi
    fi
  done
fi
