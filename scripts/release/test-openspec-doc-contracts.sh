#!/usr/bin/env bash
# Contrats documentaires OpenSpec : schéma detailed-uml, specs, matrice de traçabilité,
# liens et types de diagrammes Mermaid. Contrôle statique, sans la CLI OpenSpec.
set -euo pipefail

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
cd "$ROOT"

# Les diagnostics sont comparés avec leurs accents : même encodage sous Windows et Linux.
export PYTHONIOENCODING=utf-8

python3 scripts/release/openspec_doc_contracts.py

# Fixtures négatives du contrôle des liens des changements, archives comprises. Chacune vit sous
# target/<fixture>/archive/<changement>/ : la profondeur d'un changement archivé (quatre niveaux).
mkdir -p "$ROOT/target"
FIXTURES=()
trap 'rm -rf "${FIXTURES[@]}"' EXIT

new_fixture() {
  local base
  base="$(mktemp -d "$ROOT/target/openspec-link-fixture-$1.XXXXXX")"
  FIXTURES+=("$base")
  mkdir -p "$base/archive/2026-01-01-fixture"
  printf '# Design\n\n[page](%s)\n' "$2" > "$base/archive/2026-01-01-fixture/design.md"
  FIXTURE="$base"
}

expect_link_failure() {
  local name="$1" link="$2" diagnostic="$3" output
  new_fixture "$name" "$link"
  if output="$(python3 scripts/release/openspec_doc_contracts.py --links-under "$FIXTURE" 2>&1)"; then
    echo "openspec-doc-contracts fixture $name: le lien $link aurait dû être refusé" >&2
    exit 1
  fi
  for needle in "2026-01-01-fixture" "design.md" "$link" "$diagnostic"; do
    if [[ "$output" != *"$needle"* ]]; then
      echo "openspec-doc-contracts fixture $name: diagnostic sans « $needle » : $output" >&2
      exit 1
    fi
  done
}

expect_link_failure broken-file "../../../docs/developer/git-context.md" "lien cass"
expect_link_failure missing-anchor "../../../../docs/developer/secret-redaction.md#section-absente" "ancre introuvable"
new_fixture valid "../../../../docs/developer/secret-redaction.md#openspec-secret-redaction"
python3 scripts/release/openspec_doc_contracts.py --links-under "$FIXTURE" > /dev/null
echo "openspec-doc-contracts: fixtures de liens d'archive OK"

# Fixtures des liens de la documentation : un dépôt réduit par cas, page <page>, contenu <markdown>.
new_documentation() {
  FIXTURE="$(mktemp -d "$ROOT/target/openspec-docs-fixture-$1.XXXXXX")"
  FIXTURES+=("$FIXTURE")
  mkdir -p "$FIXTURE/docs/architecture/adr" "$FIXTURE/docs/developer" "$FIXTURE/docs/project/audits/archive"
  printf '# Page\n\n## Titre présent\n\n## Titre présent\n' > "$FIXTURE/docs/developer/page.md"
  printf '%s\n' "$3" > "$FIXTURE/$2"
}

expect_documentation_failure() {
  local name="$1" page="$2" diagnostic="$4" output
  new_documentation "$name" "$page" "$3"
  if output="$(python3 scripts/release/openspec_doc_contracts.py --documentation-links "$FIXTURE" 2>&1)"; then
    echo "openspec-doc-contracts fixture $name: la page $page aurait dû être refusée" >&2
    exit 1
  fi
  for needle in "$(basename "$page")" "$diagnostic"; do
    if [[ "$output" != *"$needle"* ]]; then
      echo "openspec-doc-contracts fixture $name: diagnostic sans « $needle » : $output" >&2
      exit 1
    fi
  done
}

expect_documentation_success() {
  local output
  new_documentation "$1" "$2" "$3"
  if ! output="$(python3 scripts/release/openspec_doc_contracts.py --documentation-links "$FIXTURE" 2>&1)"; then
    echo "openspec-doc-contracts fixture $1: refus à tort : $output" >&2
    exit 1
  fi
}

ADR_PAGE="docs/architecture/adr/BE-0001-fixture.md"
expect_documentation_failure moved-adr "$ADR_PAGE" "[BE-0002](BE-0002-deplace.md)" "BE-0002-deplace.md"
expect_documentation_failure readme "README.md" "[page](docs/absente.md)" "docs/absente.md"
expect_documentation_failure security "SECURITY.md" "[page](docs/absente.md)" "docs/absente.md"
expect_documentation_failure image-link "README.md" "[![logo](docs/developer/page.md)](docs/absente.md)" "docs/absente.md"
expect_documentation_failure docs-anchor "docs/developer/autre.md" "[page](page.md#section-absente)" "ancre introuvable"
expect_documentation_failure code-text "docs/developer/autre.md" '[`page`](absente.md)' "absente.md"
expect_documentation_failure after-fence "docs/developer/autre.md" $'```text\nexemple\n```\n[page](absente.md)' "absente.md"
expect_documentation_failure line-anchor-missing-file "docs/project/audits/archive/rapport.md" "[l](absente.md#L17)" "absente.md"
expect_documentation_failure open-fence "docs/developer/autre.md" $'```text\nexemple\n[page](absente.md)' "bloc de code non fermé"
expect_documentation_failure letter-case "docs/developer/autre.md" "[page](Page.md)" "lien cassé Page.md"
expect_documentation_success anchors "docs/developer/autre.md" "[a](page.md#titre-présent) [b](page.md#titre-présent-1) [c](page.md)"
expect_documentation_success code-block "$ADR_PAGE" $'```markdown\n[exemple](fictif.md)\n```\n\n````text\n```\n[exemple](fictif.md)\n````'
expect_documentation_success code-span "$ADR_PAGE" 'Écrire `[exemple](fictif.md)` ou ``[`x`](fictif.md)``.'
expect_documentation_success line-anchor "docs/project/audits/archive/rapport.md" "[l](../../../developer/page.md#L17)"
expect_documentation_success html-comment "docs/developer/autre.md" $'<!-- [exemple](fictif.md)\n[exemple](fictif.md) -->\n[c](page.md)'
expect_documentation_success upper-scheme "docs/developer/autre.md" "[site](HTTPS://example.org/page)"
echo "openspec-doc-contracts: fixtures de liens de la documentation OK"
