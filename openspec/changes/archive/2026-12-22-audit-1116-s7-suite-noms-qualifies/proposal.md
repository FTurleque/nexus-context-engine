# Proposition

## Why

`AUD-QUA-07` reste partiel. Le suivi du sprint 7 déclare qu'il ne reste aucun nom pleinement qualifié, mais son motif `adapters/*/src/main/java` ne sélectionnait aucun fichier.

- [Existant vérifié] À `b74e284a`, il en reste 11 dans les adaptateurs : `NexusRestExposureGuard.java:29,59,92`, `NexusApiApplicationService.java:44,45,48` (deux) et `:54`, `ApiMapper.java:22` (deux), `McpProjectResolver.java:49`.

## What Changes

- [Décision] Remplacer ces noms par des imports, sans changer de comportement.
- [Décision] Refaire le relevé avec un motif qui sélectionne bien les fichiers, et refaire les autres relevés du suivi S7 qui utilisaient le motif vide.

## Type de changement

outillage (lisibilité du code ; aucun comportement ni contrat public ne change).

## Périmètre et exclusions

**Dans le périmètre :**
- Les quatre fichiers cités et les relevés du suivi S7.

**Hors périmètre :**
- `LocalGitContextSourceProvider.failureDescription` : la matrice ARCH-0092 n'autorise pas `context.source.git` à dépendre de `security`.
- Une règle automatique contre les noms qualifiés.
- L'archive du sprint 7, relevé figé.

## Capabilities

### New Capabilities

### Modified Capabilities

## Impact

- `adapters/rest-quarkus/src/main/java/com/nexus/api/`, `adapters/mcp-java/src/main/java/com/nexus/mcp/McpProjectResolver.java`.
