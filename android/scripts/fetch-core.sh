#!/bin/bash
# Скачивает официальное ядро Xray для Android и кладёт его в app/libs/.
set -euo pipefail
VERSION=v26.12.22
SHA=7625550ef0fae72b5687caf4966bb85341fd0f040c70b51d1e3aadbaac300c00
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
curl -fSL -o "$TMP/core.zip" "https://github.com/XTLS/libXray/releases/download/$VERSION/libxray-android.zip"
echo "$SHA  $TMP/core.zip" | shasum -a 256 -c -
unzip -q "$TMP/core.zip" -d "$TMP"
mkdir -p "$ROOT/app/libs"
cp "$TMP/libxray-android/libXray.aar" "$ROOT/app/libs/"
