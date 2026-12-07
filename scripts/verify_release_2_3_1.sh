#!/usr/bin/env bash
# 2.3.1 双源发布校验：GitHub Release / 国内镜像 / manifest / 统计登记
set -euo pipefail
VERSION=2.3.1
TAG=v$VERSION
APK=Rikkahub-M-$VERSION.apk
WORK=$(mktemp -d)
echo "workdir=$WORK"

echo "=== GitHub Release ==="
gh release view "$TAG" --json tagName,name,isPrerelease,assets \
  --jq '"tag=\(.tagName) prerelease=\(.isPrerelease) assets=" + ([.assets[]|.name+"("+(.size|tostring)+")"]|join(","))'
gh release download "$TAG" --pattern "$APK" --dir "$WORK/gh"
GH_SIZE=$(stat -c%s "$WORK/gh/$APK")
GH_SHA=$(sha256sum "$WORK/gh/$APK" | cut -d' ' -f1)
echo "github: $GH_SIZE B sha256=$GH_SHA"

echo "=== 国内镜像 ==="
curl -kfsS -o "$WORK/mirror/$APK" --create-dirs "https://8.133.167.195/updates/$APK"
M_SIZE=$(stat -c%s "$WORK/mirror/$APK")
M_SHA=$(sha256sum "$WORK/mirror/$APK" | cut -d' ' -f1)
echo "mirror: $M_SIZE B sha256=$M_SHA"
curl -kfsS "https://8.133.167.195/updates/manifest.json" -o "$WORK/manifest.json"
python3 - "$WORK/manifest.json" <<'PY'
import json,sys
d=json.load(open(sys.argv[1]))
latest=max(d["releases"], key=lambda r: r.get("publishedAt",""))
print("manifest latest:", latest["version"], latest["tag"], latest["apkSize"], latest.get("publishedAt"))
PY

echo "=== 一致性 ==="
[ "$GH_SIZE" = "$M_SIZE" ] && echo "size OK: $GH_SIZE" || { echo "SIZE MISMATCH"; exit 1; }
[ "$GH_SHA" = "$M_SHA" ] && echo "sha256 OK: $GH_SHA" || { echo "SHA MISMATCH"; exit 1; }
[ "$GH_SIZE" -le 26214400 ] && echo "size <= 25MB OK"
echo "DONE"
