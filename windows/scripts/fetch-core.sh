#!/bin/bash
# Скачивает официальные ядра для Windows, сверяет их и раскладывает в .tools/core.
set -euo pipefail
. "$(dirname "$0")/env.sh"
DL="$ROOT/.tools/dl"; CORE="$ROOT/.tools/core"; mkdir -p "$DL" "$CORE/licenses"
get() { [ -f "$DL/$1" ] || curl -fSL -o "$DL/$1" "$2"; echo "$3  $DL/$1" | shasum -a 256 -c - >/dev/null; }
get xray.zip https://github.com/XTLS/Xray-core/releases/download/v26.12.22/Xray-windows-64.zip 911102b2e68f91e38c44a54081657c25c586a1f4119a809b68e24c2e382a369d
get singbox.zip https://github.com/SagerNet/sing-box/releases/download/v1.14.11/sing-box-1.14.11-windows-amd64.zip 8cccfc8e6c8f1fe5c52095f62140b86c0b507a94b94010db4281b7dec7c27405
get wintun.zip https://www.wintun.net/builds/wintun-0.14.1.zip 07c256185d6ee3652e09fa55c0b673e2624b565e02c4b9091c79ca7d2f24ef51
unzip -p "$DL/xray.zip" xray.exe > "$CORE/deal-xray.exe"
unzip -p "$DL/xray.zip" LICENSE > "$CORE/licenses/Xray-core.txt"
unzip -p "$DL/singbox.zip" '*/sing-box.exe' > "$CORE/deal-sing-box.exe"
unzip -p "$DL/singbox.zip" '*/LICENSE' > "$CORE/licenses/sing-box.txt"
unzip -p "$DL/wintun.zip" wintun/bin/amd64/wintun.dll > "$CORE/wintun.dll"
unzip -p "$DL/wintun.zip" wintun/LICENSE.txt > "$CORE/licenses/wintun.txt"
cat > "$CORE/licenses/README.txt" <<'T'
Deal Connect запускает эти программы без изменений:
Xray-core 26.12.22 (MPL-2.0)      https://github.com/XTLS/Xray-core/tree/v26.12.22
sing-box 1.14.11 (GPL-3.0)        https://github.com/SagerNet/sing-box/tree/v1.14.11
Wintun 0.14.1                     https://www.wintun.net
T
echo "Ядра готовы"
