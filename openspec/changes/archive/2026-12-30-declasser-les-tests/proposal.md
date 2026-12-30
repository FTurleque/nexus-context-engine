# Proposition

## Why

[Existant vérifié] Sur les requêtes en anglais du corpus de référence, les fichiers de test tiennent une grande part des dix premiers résultats et repoussent les fichiers jugés pertinents : un test répète les mots de ce qu'il vérifie (`core/src/test/resources/corpus/repository-reference-queries.tsv`, rangs dans `core/target/search-quality/queries.tsv`).

## What Changes

- [Décision] Le score d'un candidat de fichier de test est multiplié par 0,5, sauf quand la requête vise ce test.
- [Décision] Un fichier de test est celui que le scan classe `TEST` (`ProjectScanner#classify`) ; aucun motif de chemin n'est ajouté.
- [Décision] L'explication du score dit que le poids est appliqué, ou qu'il ne l'est pas parce que la requête vise le test.

## Type de changement

fonctionnel

## Périmètre et exclusions

**Dans le périmètre :** le classement déterministe (`com.nexus.ranking`), la marque portée par le candidat (`com.nexus.search.candidate`), donc la recherche, le contexte et la fédération en CLI, REST et MCP par `NexusApplication`.

**Hors périmètre :** un réglage du poids par configuration ; le classement sémantique par son propre rang ; la classification des fichiers par le scan ; les jugements de pertinence du corpus de référence ; une migration ou une réindexation.

## Capabilities

### New Capabilities
- `test-file-ranking`: pondération des fichiers de test dans le classement et requêtes qui les visent.

### Modified Capabilities

## Impact

`core/src/main/java/com/nexus/ranking/`, `core/src/main/java/com/nexus/search/candidate/SearchCandidate.java` et les stratégies qui le construisent ; `docs/developer/search-ranking.md`, `docs/user/`, `docs/architecture/adr/BE-0101-*` (proposé) ; la référence `core/src/test/resources/corpus/repository-reference-baseline.tsv`. Aucun format persistant, aucune dépendance.
