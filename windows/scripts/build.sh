#!/bin/bash
# Собирает установщик: out/DealConnect-<версия>-setup.exe
set -euo pipefail
. "$(dirname "$0")/env.sh"
cd "$ROOT"
VERSION=$(sed -n 's:.*<Version>\(.*\)</Version>.*:\1:p' Directory.Build.props)
APP="$ROOT/out/app"; rm -rf "$APP"; mkdir -p "$APP"
bash scripts/fetch-core.sh
for part in Service App; do
  dotnet publish "src/$part" -c Release -r win-x64 --self-contained -o "$APP" -p:PublishReadyToRun=true -p:DebugType=none -v quiet
done
# Отладочные файлы чужих библиотек весят 200 МБ и людям не нужны.
find "$APP" -name '*.pdb' -delete
mkdir -p "$APP/core" "$APP/geo"
cp .tools/core/deal-xray.exe .tools/core/deal-sing-box.exe .tools/core/wintun.dll "$APP/core/"
cp -R .tools/core/licenses "$APP/licenses"
cp assets/geo/* "$APP/geo/"
LC_ALL=en_US.UTF-8 makensis -V2 -DROOT="$ROOT" -DAPP="$APP" -DVERSION="$VERSION" -DOUT="$ROOT/out/DealConnect-$VERSION-setup.exe" installer/deal.nsi
du -sh "$APP"; ls -la out/*.exe; shasum -a 256 out/*.exe
# Описание для окошка «Вышла версия».
python3 - "$VERSION" <<'PY'
import hashlib, json, sys
version = sys.argv[1]
name = f"DealConnect-{version}-setup.exe"
code = 0
for part in (version.split(".") + ["0", "0"])[:3]: code = code * 100 + int(part)
about = {"code": code, "version": version, "notes": json.load(open("release-notes.json")), "url": f"https://dealands.com/app/{name}",
         "sha256": hashlib.sha256(open("out/" + name, "rb").read()).hexdigest()}
json.dump(about, open("out/windows.json", "w"), ensure_ascii=False, indent=2)
PY
