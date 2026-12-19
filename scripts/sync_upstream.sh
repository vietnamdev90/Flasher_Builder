#!/usr/bin/env bash
# Syncs upstream koaaN/Flasher_Builder Python backend + templates into this Android project.
# Usage: ./scripts/sync_upstream.sh [upstream_branch_or_tag]
set -euo pipefail

REF="${1:-main}"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT

echo "[1/3] Cloning koaaN/Flasher_Builder ($REF)..."
git clone --depth 1 --branch "$REF" https://github.com/koaaN/Flasher_Builder.git "$WORK_DIR/upstream"

echo "[2/3] Copying Python backend modules (excluding desktop PySide6 gui.py)..."
STAGE_DIR="$WORK_DIR/repo_assets"
mkdir -p "$STAGE_DIR/.github/workflows"
cp "$WORK_DIR/upstream/.github/workflows/build_tools.yml" "$STAGE_DIR/.github/workflows/"
cp -a "$WORK_DIR/upstream/flasher_builder" "$STAGE_DIR/"
rm -f "$STAGE_DIR/flasher_builder/gui.py"
cp -a "$WORK_DIR/upstream/scripts" "$STAGE_DIR/"
cp -a "$WORK_DIR/upstream/bloat" "$STAGE_DIR/"
cp -a "$WORK_DIR/upstream/build_tools_assets" "$STAGE_DIR/"
cp -a "$WORK_DIR/upstream/flasher_scripts" "$STAGE_DIR/"
cp -a "$WORK_DIR/upstream/build_scripts" "$STAGE_DIR/"
cp -a "$WORK_DIR/upstream/Platform-Tools" "$STAGE_DIR/"
mkdir -p "$STAGE_DIR/otaripper" "$STAGE_DIR/lpmake" "$STAGE_DIR/Platform-Tools"


echo "[3/3] Packaging app/src/main/assets/repo_assets.zip..."
mkdir -p "$ROOT_DIR/app/src/main/assets"
(cd "$STAGE_DIR" && zip -qr "$ROOT_DIR/app/src/main/assets/repo_assets.zip" .)
ls -lh "$ROOT_DIR/app/src/main/assets/repo_assets.zip"
echo "Done. Now place arm64-v8a binaries in app/src/main/jniLibs/arm64-v8a/:"
echo "  - libotaripper.so (otaripper v3.5.0 android-arm64)"
echo "  - liblpmake.so    (android-tools lpmake arm64-v8a)"
echo "  - libaria2c.so    (aria2c 1.37.0 android-arm64 static)"
echo "  - libfastzip.so   (optional: fastzip Rust crate compiled for aarch64-linux-android)"
