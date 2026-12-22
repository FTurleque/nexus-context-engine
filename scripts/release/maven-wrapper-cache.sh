#!/usr/bin/env bash
# Cache GitHub Actions de l'archive Maven du wrapper (.github/actions/maven-wrapper-cache).
#   resolve  imprime `version=` et `sha512=`, lus dans mvnw et config/tool-integrity.properties
#   verify   compare l'archive restaurée à l'ancre ; une archive altérée est supprimée, et le
#            wrapper la retélécharge alors depuis l'URL épinglée
set -euo pipefail

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
VERSION="$(tr -d '\r' < "$ROOT/mvnw" | sed -n 's/^MAVEN_VERSION="\([0-9][0-9A-Za-z.-]*\)"$/\1/p')"
SHA512="$(tr -d '\r' < "$ROOT/config/tool-integrity.properties" \
  | awk -F= -v key="maven.${VERSION}.sha512" '$1 == key { print $2 }')"
if [[ -z "$VERSION" || ! "$SHA512" =~ ^[0-9a-f]{128}$ ]]; then
  echo "::error::Version Maven ou ancre SHA-512 absente ou invalide (version='$VERSION')" >&2
  exit 1
fi
ARCHIVE="$HOME/.m2/wrapper/dists/nexus/apache-maven-${VERSION}/apache-maven-${VERSION}-bin.zip"

case "${1:-}" in
  resolve)
    printf 'version=%s\nsha512=%s\n' "$VERSION" "$SHA512"
    ;;
  verify)
    if [[ ! -e "$ARCHIVE" && ! -L "$ARCHIVE" ]]; then
      echo "Aucune archive Maven en cache : le wrapper va la télécharger."
    elif [[ -f "$ARCHIVE" && ! -L "$ARCHIVE" ]] \
      && sh "$ROOT/scripts/release/verify-pinned-checksum.sh" sha512 "$SHA512" "$ARCHIVE"; then
      echo "Archive Maven ${VERSION} restaurée du cache et conforme à l'ancre SHA-512 : $ARCHIVE"
    else
      rm -rf -- "$ARCHIVE"
      # Une clé de cache est immuable : sans suppression de l'entrée, chaque job retéléchargera.
      echo "::warning::Archive Maven du cache altérée, refusée et supprimée ; entrée à effacer : gh cache delete '${CACHE_KEY:-}'"
    fi
    ;;
  *)
    echo "usage: $0 <resolve|verify>" >&2
    exit 64
    ;;
esac
