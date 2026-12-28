#!/usr/bin/env bash
# Vérifie que le Java embarqué dans une image Docker est java.runtime.version de
# config/tool-integrity.properties (AUD-DEP-01).
# Usage : verify-image-java.sh <image>
# NEXUS_TOOL_INTEGRITY : autre fichier de versions, pour les tests.
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "usage: verify-image-java.sh <image>" >&2
  exit 2
fi
IMAGE="$1"
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
INTEGRITY="${NEXUS_TOOL_INTEGRITY:-$ROOT/config/tool-integrity.properties}"

EXPECTED="$(awk -F= '$1 == "java.runtime.version" { sub(/\r$/, "", $2); print $2 }' "$INTEGRITY")"
if [[ -z "$EXPECTED" ]]; then
  echo "java.runtime.version is missing from $INTEGRITY" >&2
  exit 1
fi

SETTINGS="$(docker run --rm --network none --entrypoint java "$IMAGE" -XshowSettings:properties -version 2>&1)" || {
  printf 'image %s: java did not start\n%s\n' "$IMAGE" "$SETTINGS" >&2
  exit 1
}
ACTUAL="$(printf '%s\n' "$SETTINGS" | tr -d '\r' | awk '$1 == "java.runtime.version" && $2 == "=" { print $3 }')"
if [[ "$ACTUAL" != "$EXPECTED" ]]; then
  echo "image $IMAGE runs Java '${ACTUAL:-unreadable}', expected '$EXPECTED' (java.runtime.version)" >&2
  exit 1
fi
echo "image-java=$ACTUAL ($IMAGE)"
