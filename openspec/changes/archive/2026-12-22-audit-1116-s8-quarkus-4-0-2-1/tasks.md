# Tasks

## 1. Montée

- [x] 1.1 `AUD-DEP-13` — Passer `quarkus.platform.version` à `4.0.2.1` ; vérifier : `./mvnw -B -ntp clean install`, `pwsh -NoProfile -File scripts/self-smoke.ps1`
- [x] 1.2 `AUD-DEP-13` — Relire exclusions et planchers face au BOM 4.0.2.1 et corriger les commentaires qui citent 4.0.2 ; vérifier : `requireUpperBoundDeps` passe, versions de Vert.x HTTP, Jackson et `reactor-core` relevées par `dependency:tree`
- [x] 1.3 `AUD-DEP-13` — Contrôler les vulnérabilités et les notices ; vérifier : OSV vert sur le SBOM agrégé de la PR, `THIRD_PARTY_NOTICES.txt` ne change que des versions attendues

## 2. Documentation durable

- [x] 2.1 `AUD-DEP-13` — Ajouter au skill `nexus-dependency-bump` la consultation des versions d'urgence de Quarkus ; vérifier : relecture
- [x] 2.2 `AUD-DEP-13` — Relire les renvois `pom.xml:ligne` de `docs/developer/` ; vérifier : `bash .claude/scripts/contracts.sh`
