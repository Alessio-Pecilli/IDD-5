#!/usr/bin/env bash
# Avvia la demo web interattiva (API REST Java/Lucene + frontend React statico).
# Uso: scripts/web.sh [indice] [porta] [normalizer]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
INDEX="${1:-}"
PORT="${2:-8080}"
NORMALIZER="${3:-standard}"
DIST="$ROOT/frontend/dist"

if [ -z "$INDEX" ]; then
  if [ -d "$ROOT/index" ]; then
    INDEX="$ROOT/index"
  else
    INDEX="$ROOT/toy-index"
  fi
fi

if [ ! -d "$INDEX" ]; then
  echo "Indice '$INDEX' non trovato: costruisco l'indice di esempio da src/test/resources/toy ..."
  "$ROOT/scripts/jts.sh" index --data "$ROOT/src/test/resources/toy" --index "$INDEX" --normalizer "$NORMALIZER"
fi

if [ ! -f "$DIST/index.html" ]; then
  echo "Build frontend React in corso..."
  (cd "$ROOT/frontend" && ([ -d node_modules ] || npm install) && npm run build)
fi

echo "Avvio demo web su http://127.0.0.1:${PORT} (indice: $INDEX)..."
exec "$ROOT/scripts/jts.sh" serve --index "$INDEX" --port "$PORT" --host 127.0.0.1 --normalizer "$NORMALIZER" --static "$DIST"
