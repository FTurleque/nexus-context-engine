# Proposition

## Why

Trois constats de l'audit laissent un secret littéral en clair dans les index et les sorties servies aux agents.

- [Existant vérifié] `AUD-SEC-15` : la suite d'une valeur concaténée reste visible derrière un opérande non littéral, sur la ligne suivante ou derrière une virgule d'appel (`SecretAssignmentScanner.concatenatedLiteral`, `endsScalar`).
- [Existant vérifié] `AUD-SEC-16` : `redis://:motdepasse@hôte` n'est pas masqué, car `URI_CREDENTIAL` et `URI_CREDENTIAL_LEGACY` exigent un utilisateur (`SensitiveContentRedactor`).
- [Existant vérifié] `AUD-SEC-17` : `SET PASSWORD FOR`, `PASSWORD E'…'`, `put(CONSTANTE, …)`, `putIfAbsent`, `Map.entry`, `mapOf(… to …)` et `put` sur deux lignes restent visibles sans être déclarés dans `docs/developer/secret-redaction.md`.

## What Changes

- [Décision] Masquer toutes ces formes dans une seule politique, `secret-redaction-v13` (porteur, 2026-12-22).
- [Exigence] Passer le profil sémantique à `content-v12` et ajouter la migration d'invalidation `V025`.
- [Décision] Les formes déjà déclarées comme limites (`Map.of`, `os.putenv`, `setdefault`, `.header`, `IDENTIFIED WITH`…) restent des limites.

## Type de changement

fonctionnel (sécurité).

## Périmètre et exclusions

**Dans le périmètre :**
- Redacteur, sonde, migration, profil sémantique, documentation et contrats.

**Hors périmètre :**
- Les limites déjà déclarées, le préfixe de jeton collé à une clé, toute refonte du scanner.

## Capabilities

### New Capabilities

### Modified Capabilities
- `secret-redaction`: trois exigences ajoutées, cinq modifiées (invalidation, appels, SQL, concaténation, URL).

## Impact

- `core/src/main/java/com/nexus/security/`, `SemanticIndexingService`, `SchemaMigrator`, `core/src/main/resources/db/migration/`.
- Après mise à jour, chaque projet repasse en `NOT_INDEXED` : ses index lexical et sémantique se reconstruisent à la prochaine indexation.
- Pages et contrats qui citent `content-v11` ou `secret-redaction-v12`.
