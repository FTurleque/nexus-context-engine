#!/usr/bin/env bash
# Compare la qualité de recherche de l'arbre courant à celle de son point de départ, sur le même contenu
# (capacité OpenSpec search-quality-reference-corpus, docs/developer/search-ranking.md).
#
# Usage : compare-search-quality.sh [commit de départ]
#
# Sans argument, le départ est la base commune de HEAD et de origin/main, ou le premier parent de HEAD quand
# HEAD est déjà dans main. Chaque côté exécute RepositoryReferenceCorpusTest avec son propre code ; la tête
# indexe les fichiers du départ et lit ses requêtes. Le script échoue si une valeur de la tête est sous celle
# du départ, ou si l'un des deux côtés n'a pas pu être mesuré.
set -euo pipefail

cd "$(dirname "$0")/.."

START_TREE="target/quality-start"
ROOT="$(git rev-parse --show-toplevel)"
# Chemin complet : `git worktree remove` prend un chemin relatif pour la fin du chemin de n'importe quel arbre
# du dépôt, et retirerait celui d'un autre worktree.
START_PATH="$ROOT/$START_TREE"
REPORTS="core/target/search-quality"
START_REPORTS="$REPORTS/start"
COMPARISON="$REPORTS/comparison.tsv"

die() {
  echo "::error::$*" >&2
  exit 1
}

commit_of() {
  git rev-parse --verify --quiet --end-of-options "$1^{commit}" || die "Point de départ introuvable : $1"
}

resolve_start() {
  local base
  if [[ -n "$1" ]]; then
    commit_of "$1"
    return
  fi
  base="$(git merge-base HEAD origin/main)" || die "Aucune base commune entre HEAD et origin/main"
  if [[ "$base" == "$(git rev-parse HEAD)" ]]; then
    commit_of 'HEAD^1'
  else
    echo "$base"
  fi
}

start_tree_is_registered() {
  grep -qxF "worktree $START_PATH" <<< "$(git worktree list --porcelain)"
}

# Retire l'arbre du départ, ou sa seule entrée Git quand le dossier a été effacé à la main. Jamais
# `git worktree prune`, qui oublierait aussi les arbres d'autres sessions.
remove_start_tree() {
  if [[ -e "$START_TREE" ]] || start_tree_is_registered; then
    git worktree remove --force "$START_PATH" || echo "::warning::Arbre du départ à retirer à la main : $START_PATH" >&2
  fi
}

# measure <arbre> [option Maven...]
measure() {
  local tree="$1"
  shift
  (cd "$tree" && sh ./mvnw -B -ntp -pl core \
    -Dtest=RepositoryReferenceCorpusTest \
    -Dnexus.search.quality=true \
    -Djacoco.skip=true \
    "$@" test)
}

START_SHA="$(resolve_start "${1:-}")"
echo "Point de départ : $START_SHA"

remove_start_tree
[[ ! -e "$START_TREE" ]] || die "Un arbre du départ existe déjà : $START_TREE"
trap remove_start_tree EXIT
git worktree add --detach "$START_TREE" "$START_SHA"

# Le départ peut être sous la référence versionnée : son test échoue alors après avoir écrit ses valeurs.
# Seules ces valeurs, écrites dans un arbre neuf, prouvent que la mesure a abouti.
SECONDS=0
measure "$START_TREE" || echo "Le test du départ échoue : toléré si ses valeurs sont écrites."
[[ -s "$START_TREE/$REPORTS/baseline.tsv" ]] \
  || die "La mesure du point de départ $START_SHA manque : aucun verdict sur la tête"
echo "Départ mesuré en $SECONDS s"
rm -rf -- "$START_REPORTS"
mkdir -p "$START_REPORTS"
cp "$START_TREE/$REPORTS"/*.tsv "$START_REPORTS/"

# Un test ignoré laisse Maven sortir en 0 : seule une comparaison écrite par cette mesure prouve le verdict.
rm -f -- "$COMPARISON"
SECONDS=0
measure . "-Dnexus.search.quality.start=$START_TREE" \
  || die "La tête échoue face au point de départ $START_SHA : valeurs en baisse, ou erreur, dans le journal ci-dessus"
[[ -s "$COMPARISON" ]] || die "La mesure de la tête manque : aucun verdict face au point de départ $START_SHA"
echo "Tête mesurée en $SECONDS s : aucune valeur sous le point de départ $START_SHA"
