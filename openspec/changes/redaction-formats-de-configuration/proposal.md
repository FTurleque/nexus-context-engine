# Proposition

## Why

`indexation-universelle-des-fichiers-texte` fait entrer dans l'index les fichiers de configuration, de déploiement et de script. Plusieurs formes d'affectation propres à ces formats laissent un secret littéral en clair dans les index et les sorties servies aux agents.

- [Existant vérifié] Sonde du 25/12/2026 sur `SensitiveContentRedactor` (`fbd4a10a`, valeurs fictives, 45 formes). Restent en clair : la paire nom et valeur (YAML `env`, JSON, `<property name="password" value="…"/>`), le scalaire YAML de bloc `password: |`, `ENV DB_PASSWORD valeur` d'un Dockerfile, `#define DB_PASSWORD "…"`, `variable "db_password" { default = "…" }` et le heredoc de Terraform, la chaîne triple-quotée sur plusieurs lignes, la continuation `=\` d'un fichier `.properties`, `DB_PASSWORD ?= valeur` d'un Makefile, `ConvertTo-SecureString "…"` et `curl -u utilisateur:motdepasse`.
- [Existant vérifié] Le scalaire YAML de bloc et le corps multiligne d'une triple quote sont déjà déclarés comme limites (`docs/developer/secret-redaction.md`, « Écarts et limites ») ; les autres formes ne le sont pas.

## What Changes

- [Exigence] Masquer ces formes, dans une politique `secret-redaction-v14`.
- [Exigence] Passer le profil sémantique à `content-v13` et ajouter la migration d'invalidation.
- [Décision] Restent des limites déclarées : une clé séparée de sa valeur par un seul blanc hors `ENV` et `#define` (`password hunter2`, `AuthPassword x`, `.properties` à séparateur blanc) et l'option courte `-p` (`sshpass -p x`). Les reconnaître masquerait de la prose et des options ordinaires.

## Type de changement

fonctionnel (sécurité).

## Périmètre et exclusions

**Dans le périmètre :**
- Redacteur, sonde, migration, profil sémantique, documentation et contrats.

**Hors périmètre :**
- Les autres limites déjà déclarées ; la liste des fichiers sensibles, portée par `indexation-universelle-des-fichiers-texte`.

## Capabilities

### New Capabilities

### Modified Capabilities
- `secret-redaction`: quatre exigences ajoutées, trois modifiées (invalidation, triple quote, formats de l'audit).

## Impact

- `core/src/main/java/com/nexus/security/`, `SemanticIndexingService`, `SchemaMigrator`, `core/src/main/resources/db/migration/`.
- Après mise à jour, chaque projet repasse en `NOT_INDEXED` : ses index lexical et sémantique se reconstruisent à la prochaine indexation.
- Pages et contrats qui citent `content-v12` ou `secret-redaction-v13`.
- Dépendance entre changes : avant `indexation-universelle-des-fichiers-texte`.
