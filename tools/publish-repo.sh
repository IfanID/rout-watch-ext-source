#!/usr/bin/env bash
# Bangun plugin lalu salin hasilnya ke checkout repo manifest (rout-watch-ext)
# yang disajikan lewat GitHub Pages.
#
# Pemakaian:
#   JAVA_HOME=/path/ke/jdk-21 ./tools/publish-repo.sh [direktori-manifest]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="${1:-$ROOT/../rout-watch-ext}"
BASE="${REPO_BASE_URL:-https://ifanid.github.io/rout-watch-ext}"

cd "$ROOT"
./gradlew makePluginsJson

if [[ ! -f build/plugins.json ]]; then
    echo "build/plugins.json belum ada — belum ada modul plugin yang dibangun" >&2
    exit 1
fi

mkdir -p "$OUT"

# Kumpulkan semua paket .cs3 dari tiap modul plugin.
find . -name '*.cs3' -path '*/build/*' -not -path './build/*' -exec cp {} "$OUT/" \;

# Arahkan url tiap entri ke host Pages repo manifest.
python3 - "$ROOT/build/plugins.json" "$OUT/plugins.json" "$BASE" <<'PY'
import json, os, sys

src, dst, base = sys.argv[1], sys.argv[2], sys.argv[3]
entries = json.load(open(src))
for entry in entries:
    entry["url"] = f"{base}/{os.path.basename(entry['url'])}"
json.dump(entries, open(dst, "w"), indent=2)
PY

cat > "$OUT/repo.json" <<JSON
{
  "name": "Rout Watch",
  "description": "Kumpulan sumber streaming subtitle Indonesia untuk Cloudstream.",
  "iconUrl": "https://amp.kazefuri.cloud/assets/favicon.webp",
  "manifestVersion": 1,
  "pluginLists": [
    "${BASE}/plugins.json"
  ]
}
JSON

# Matikan pemrosesan Jekyll di GitHub Pages.
touch "$OUT/.nojekyll"

echo
echo "Hasil publish siap di: $OUT"
echo "Langkah berikutnya (jalankan setelah disetujui):"
echo "  git -C \"$OUT\" add -A"
echo "  git -C \"$OUT\" commit -m \"build: perbarui plugin\""
echo "  git -C \"$OUT\" push origin main"
echo
echo "URL repository Cloudstream:"
echo "  ${BASE}/repo.json"
