# Tasks

## 1. Exigence de redaction

- [x] 1.1 Synchroniser le delta dans `openspec/specs/secret-redaction/spec.md` ; couvre `secret-redaction › Une valeur sensible trop longue n'exclut que son fichier` ; vérifier : `openspec validate --all --strict` sans échec, et diff limité à la ligne de texte de l'exigence

## 2. Documentation durable

- [x] 2.1 Ajouter la vue 1 à la section `coverage-gates` de `docs/developer/adapter-coverage-gates.md` et remplacer la phrase qui annonce l'absence de diagramme ; couvre les exigences citées sous la vue 1 ; vérifier : `bash .claude/scripts/contracts.sh`
- [x] 2.2 Ajouter la vue 2 à la section `adapter-contract-tests` de la même page, garder les deux tableaux, remplacer la phrase d'absence et le texte « Aucune » de « Vues » ; couvre les exigences citées sous la vue 2 ; vérifier : `bash .claude/scripts/contracts.sh`
- [x] 2.3 Ajouter les vues 3 et 4 à `docs/developer/branch-governance.md` ; couvre les exigences citées sous ces vues ; vérifier : `bash .claude/scripts/contracts.sh`
- [x] 2.4 Ajouter la vue 5 à `docs/developer/scale-regression-benchmark.md` ; couvre les exigences citées sous la vue 5 ; vérifier : `bash .claude/scripts/contracts.sh`, dont `check_population_hard_ceiling`
- [x] 2.5 Pointer la colonne « Vue ou conception » de `docs/developer/openspec-traceability.md` vers les nouvelles ancres pour les exigences illustrées ; vérifier : `scripts/release/test-openspec-doc-contracts.sh`
- [x] 2.6 Contrôler la syntaxe des diagrammes des trois pages ; vérifier : `node scripts/openspec/check-mermaid.mjs` sur les trois pages, 0 invalide

## 3. Validation

- [ ] 3.1 Rejouer la validation complète ; couvre toutes les exigences citées ; vérifier : `./mvnw -B -ntp clean install`, `scripts/self-smoke.ps1`, `archgate check`

## Workflow follow-up

- Archiver le changement après la fusion et la demande du mainteneur.
