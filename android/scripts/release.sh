#!/bin/bash
# Прогоняет тесты, собирает подписанный APK и кладёт его в out/.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
SDK="$(sed -n 's/^sdk.dir=//p' local.properties)"
[ -f app/libs/libXray.aar ] || scripts/fetch-core.sh
[ -f ../deal-android-signing/keystore.properties ] || { echo "Нет ключа подписи в ../deal-android-signing"; exit 1; }
gradle --console=plain -q :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
VERSION="$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)"
mkdir -p out
cp app/build/outputs/apk/release/app-release.apk "out/Deal-Connect-$VERSION.apk"
"$SDK/build-tools/37.0.0/apksigner" verify --print-certs "out/Deal-Connect-$VERSION.apk" | grep -E 'SHA-256' | head -1
ls -lh "out/Deal-Connect-$VERSION.apk"

# Описание версии для окошка обновления.
python3 - "$VERSION" "$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts)" <<'PY'
import hashlib, json, sys
version, code = sys.argv[1], int(sys.argv[2])
name = f"Deal-Connect-{version}.apk"
with open(f"out/{name}", "rb") as apk:
    digest = hashlib.sha256(apk.read()).hexdigest()
with open("release-notes.json", encoding="utf-8") as notes:
    manifest = {"code": code, "version": version, "notes": json.load(notes), "url": f"https://dealands.com/app/{name}", "sha256": digest}
with open("out/android.json", "w", encoding="utf-8") as out:
    json.dump(manifest, out, ensure_ascii=False, indent=2)
PY
echo "out/android.json готов"
