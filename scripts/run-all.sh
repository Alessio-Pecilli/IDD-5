#!/usr/bin/env bash
# Pipeline completa: download -> statistiche -> indice -> statistiche indice -> valutazione.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
DATA=data/tables.tar.gz
INDEX=index
OUT=results
scripts/download-dataset.sh data
mvn -q package
scripts/jts.sh stats       --data "$DATA" --out "$OUT"
scripts/jts.sh index       --data "$DATA" --index "$INDEX" --merge --out "$OUT"
scripts/jts.sh index-stats --index "$INDEX" --out "$OUT" --top 50
scripts/jts.sh eval        --index "$INDEX" --out "$OUT" --queries 2000 --k 10 --min-size 5 \
                           --data "$DATA" --subset 20000
echo "Risultati in $OUT/"
