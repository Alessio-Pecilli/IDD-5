#!/usr/bin/env bash
# Scarica il dataset "tables" del progetto Mentor (Git LFS, ~1 GB compresso, ~15 GB estratto).
# Uso: scripts/download-dataset.sh [cartella-destinazione]
set -euo pipefail
DEST="${1:-data}"
OID="50f467d250a303df9e331828ffc10ddd97807277a5b6db99b5f6c20eaf5f0fd0"
SIZE=1037351407
mkdir -p "$DEST"
if [ -f "$DEST/tables.tar.gz" ] && echo "$OID  $DEST/tables.tar.gz" | sha256sum -c --status; then
  echo "Dataset già presente: $DEST/tables.tar.gz"; exit 0
fi
HREF=$(curl -sf -X POST \
  -H "Accept: application/vnd.git-lfs+json" -H "Content-Type: application/vnd.git-lfs+json" \
  https://gitlab.com/Rm3UofA/Mentor/Datasets.git/info/lfs/objects/batch \
  -d "{\"operation\":\"download\",\"transfers\":[\"basic\"],\"objects\":[{\"oid\":\"$OID\",\"size\":$SIZE}]}" \
  | python3 -c "import json,sys; print(json.load(sys.stdin)['objects'][0]['actions']['download']['href'])")
echo "Download di $HREF ..."
curl -fL --progress-bar "$HREF" -o "$DEST/tables.tar.gz"
echo "$OID  $DEST/tables.tar.gz" | sha256sum -c
echo "OK: $DEST/tables.tar.gz (il programma lo legge direttamente, non serve estrarlo)"
