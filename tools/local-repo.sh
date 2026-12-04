#!/usr/bin/env bash
# Tes plugin tanpa GitHub: build .cs3, susun repo.json/plugins.json lokal,
# lalu sajikan lewat HTTP supaya bisa ditambahkan sebagai repository di Cloudstream.
#
# Pemakaian:
#   JAVA_HOME=/path/ke/jdk-21 ./tools/local-repo.sh   # build lalu serve
#   ./tools/local-repo.sh --no-build                  # pakai hasil build terakhir
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PORT="${LOCAL_REPO_PORT:-8787}"
BASE="http://127.0.0.1:${PORT}"
OUT="$ROOT/build/local-repo"

BUILD=1
if [[ "${1:-}" == "--no-build" ]]; then BUILD=0; fi

cd "$ROOT"
if [[ "$BUILD" == "1" ]]; then
    ./gradlew makePluginsJson
fi

if [[ ! -f build/plugins.json ]]; then
    echo "build/plugins.json belum ada — belum ada modul plugin yang dibangun" >&2
    exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT"

# Kumpulkan semua paket .cs3 dari tiap modul plugin.
while IFS= read -r cs3; do
    cp "$cs3" "$OUT/"
done < <(find . -name '*.cs3' -path '*/build/*' -not -path './build/*')

# Arahkan url tiap entri ke server lokal, bukan ke GitHub.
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
  "name": "Rout Watch (lokal)",
  "description": "Repository plugin lokal untuk pengujian",
  "manifestVersion": 1,
  "pluginLists": [
    "${BASE}/plugins.json"
  ]
}
JSON

echo
echo "Repository siap dipakai di Cloudstream:"
echo "  ${BASE}/repo.json"
echo "Tekan Ctrl+C untuk berhenti."
echo

exec python3 -m http.server "$PORT" --bind 127.0.0.1 --directory "$OUT"
