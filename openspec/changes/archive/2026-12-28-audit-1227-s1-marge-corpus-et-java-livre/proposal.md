# Proposition

## Why

Deux problèmes bloquent la suite de l'audit du 27/12/2026.

- Le corpus `full` de la qualification sémantique occupe 99,98 % de son plafond. Au HEAD `f9262740`, il reste **511 caractères** : la prochaine classe ou la prochaine page rendra le build rouge.
- L'image Docker et la distribution Windows n'embarquent pas la dernière version de Java 21, et rien ne l'a signalé.

Le groupe 1 (corpus) se livre seul et passe avant tout autre change.

## What Changes

| Constat | Traitement | Tâches |
|---|---|---|
| AUD-TST-04 | Exclure du corpus `full` les règles exécutables des ADR et les contrats de CI ; afficher la marge à chaque build | groupe 1 |
| AUD-DEP-01 | Passer les deux Dockerfiles et le JDK Windows à Temurin 21.0.13.1+2 | groupe 2 |
| AUD-DEP-03 | Épingler les 13 étapes flottantes et contrôler toutes les références à Java 21 | groupe 2 |
| AUD-DEP-02 | Écrire les images dans `FROM`, borner Dependabot à Java 21, ajouter un contrôle hebdomadaire | groupe 3 |
| AUD-DEP-04 | Gérer `slf4j-api` et `slf4j-jdk14` par la même propriété, en 2.0.20 | groupe 4 |

### Corpus sémantique (AUD-TST-04)

- [Existant vérifié] `FULL_EMBEDDING_CHARS_BUDGET` vaut 2 900 000 et `repositoryFullCorpusContainsEveryRelevantPathAndStaysWithinEmbeddingBudget` le vérifie à chaque build (`core/src/test/java/com/nexus/search/semantic/RealSemanticBenchmarkCorpus.java`, `RealSemanticBenchmarkCorpusTest.java:259`).
- [Existant vérifié] Recalcul des mêmes règles sur les fichiers suivis au HEAD `f9262740` : 575 fichiers, 2 899 489 caractères.
- [Écart] L'audit annonçait 5 412 caractères de marge, relevés sur `83a5a3a2`. La feuille de route fusionnée depuis en a pris 4 901.
- [Exigence] Le corpus `full` laisse de côté les règles `*.rules.ts` et les contrats `*_contracts.py`, en plus des exclusions actuelles.
- [Exigence] Chaque build affiche le volume, le plafond et la marge.
- [Décision] La marge passe à 240 193 caractères, soit 8,28 % (chiffrage dans `design.md`). Le plafond, les requêtes, les seuils et les bornes de temps ne changent pas.

### Java livré (AUD-DEP-01, AUD-DEP-03)

- [Existant vérifié] `packaging/docker/Dockerfile:4` et `packaging/docker/Dockerfile.runtime:3` désignent `eclipse-temurin:21.0.12_8-jre-ubi10-minimal`. `.github/workflows/windows-installer.yml:74` désigne `21.0.12+101.0.LTS`, notation d'Adoptium pour 21.0.12.1+1.
- [Existant vérifié] 21.0.13.1+2 est la dernière version 21 rendue par l'API d'Adoptium le 27/12/2026, sous le nom semver `21.0.13+100000002.0.LTS`. Docker Hub publie le tag `21.0.13.1_2-jre-ubi10-minimal`.
- [Existant vérifié] 13 étapes de 9 workflows demandent `java-version: '21'`, sans patch.
- [Exigence] Une seule déclaration porte la version de Java livrée ; les workflows, les images et les livrables qualifiés doivent lui correspondre.

### Surveillance (AUD-DEP-02)

- [Existant vérifié] Les deux Dockerfiles passent par `ARG` puis `FROM ${…}`. Aucune PR Dependabot n'a porté sur ces images.
- [Écart] L'audit dit que Dependabot saute toujours ces lignes. Le dépôt `dependabot-core` sait les lire depuis le 22/12/2026 (commit `6fd37c66f`), mais derrière l'option expérimentale `docker_global_args`. L'écriture littérale reste la voie sûre.
- [Exigence] Les images de base sont écrites en clair dans `FROM`, et un contrôle hebdomadaire compare le Java déclaré à la dernière version Temurin 21.

### SLF4J (AUD-DEP-04)

- [Existant vérifié] `pom.xml:54` fixe `slf4j.version` à 2.0.18 pour le seul `slf4j-jdk14` ; `mcp-core` 2.2.1 demande `slf4j-api` 2.0.20.
- [Exigence] L'API et son fournisseur ont la même version dans les JAR CLI et MCP.

## Type de changement

outillage (corpus de test, build, workflows, images, dépendance) : profil court.

## Périmètre et exclusions

**Dans le périmètre :** partie « Distribution et CI », et le corpus de test de la partie « Recherche et classement ». Aucune surface CLI, REST ou MCP ne change.

**Hors périmètre :**
- Le plafond de 2 900 000 caractères, les seuils de qualité, les bornes de 45 et 180 minutes.
- La publication d'une version corrigée : change `version-0-4-0`.
- Les étapes Java 24 (`measurement-tools.yml`, `runtime-flags-qualification.yml`), qui servent MINOS et une comparaison.
- Le JDK de l'image `maven`, qui compile sans être livré.

**Dépendances :** aucune en amont. Le groupe 1 précède tous les autres changes. Le change entier précède `version-0-4-0` et `audit-1227-s6-distribution`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities
- `semantic-search-qualification`: contenu du corpus complet ; volume borné et marge affichée.
- `ci-workflow-tooling`: version unique de Java 21, vérifiée dans les workflows et les livrables ; contrôle hebdomadaire de fraîcheur.
- `container-image-hardening`: images de base en clair dans `FROM` ; image d'exécution égale à la version déclarée.
- `repository-security-settings`: suivi des images de base par Dependabot.
- `build-reproducibility`: même version pour l'API SLF4J et son fournisseur.

## Impact

- Tests : `RealSemanticBenchmarkCorpus.java` et son test.
- Configuration : `config/tool-integrity.properties`, `pom.xml`, `.github/dependabot.yml`.
- Workflows : les 16 fichiers portant une version de Java 21, et `action-pin-upstream.yml` et `docker-distribution.yml`.
- Images : `packaging/docker/Dockerfile`, `packaging/docker/Dockerfile.runtime`.
- Scripts : `scripts/release/workflow_hygiene.py`, `docker_contracts.py`, `test-operational-doc-contracts.sh`, `build-windows-distribution.ps1`.
- Documentation : `docs/developer/ci-and-supply-chain.md`, `semantic-search.md`, `branch-governance.md`, `README.md`, skill `nexus-dependency-bump`.
- Effet coûteux à inverser : aucun. Ni migration, ni reconstruction d'index, ni nouvelle dépendance.
