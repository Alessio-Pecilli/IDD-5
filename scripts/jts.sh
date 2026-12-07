#!/usr/bin/env bash
# Wrapper della CLI con le opzioni JVM consigliate per Lucene.
# Uso: scripts/jts.sh <comando> [opzioni]   (vedi: scripts/jts.sh help)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR="$ROOT/target/jts.jar"
[ -f "$JAR" ] || (cd "$ROOT" && mvn -q -DskipTests package)
exec java ${JTS_JAVA_OPTS:--Xmx6g} --enable-native-access=ALL-UNNAMED --add-modules jdk.incubator.vector \
  -Djava.util.logging.config.file=/dev/null -jar "$JAR" "$@"
