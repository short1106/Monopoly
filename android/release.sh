#!/usr/bin/env bash
# Baut die APK und legt sie samt version.json unter apk/ ab.
# Danach committen und pushen: alle installierten Apps holen sich das Update selbst.
#   1. versionCode und versionName in app/build.gradle erhöhen
#   2. ./release.sh "was ist neu"
set -euo pipefail
cd "$(dirname "$0")"
NOTES="${1:-}"
./gradlew --max-workers=1 -q testDebugUnitTest assembleDebug
CODE=$(sed -n "s/.*versionCode \([0-9]*\).*/\1/p" app/build.gradle)
NAME=$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" app/build.gradle)
OUT=../apk
mkdir -p "$OUT"
# Jede Version bekommt einen eigenen Dateinamen: so kann GitHubs Cache nie eine alte APK
# unter der Adresse aus version.json ausliefern. april-kalender.apk ist der feste Link für Menschen.
find "$OUT" -name 'april-kalender-*.apk' -delete
cp app/build/outputs/apk/debug/app-debug.apk "$OUT/april-kalender-$NAME.apk"
cp app/build/outputs/apk/debug/app-debug.apk "$OUT/april-kalender.apk"
SHA=$(sha256sum "$OUT/april-kalender.apk" | cut -d' ' -f1)
BRANCH=$(git rev-parse --abbrev-ref HEAD)
python3 - "$OUT/version.json" "$CODE" "$NAME" "$SHA" "$BRANCH" "$NOTES" <<'PY'
import json, sys
path, code, name, sha, branch, notes = sys.argv[1:]
url = f"https://raw.githubusercontent.com/short1106/Monopoly/{branch}/apk/april-kalender-{name}.apk"
json.dump({"versionCode": int(code), "versionName": name, "apkUrl": url, "sha256": sha, "notes": notes},
          open(path, "w"), ensure_ascii=False, indent=2)
PY
sed -i "s/^Aktuelle Version: .*/Aktuelle Version: **$NAME**/" "$OUT/README.md"
echo "APK $NAME (versionCode $CODE) liegt in apk/. Jetzt committen und pushen."
