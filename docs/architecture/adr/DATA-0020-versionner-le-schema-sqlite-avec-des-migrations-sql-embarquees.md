---
id: DATA-0020
title: "Versionner le schéma SQLite avec des migrations SQL embarquées"
domain: data
rules: true
files: ["**/src/main/java/**", "core/src/main/resources/db/migration/**"]
---

# Versionner le schéma SQLite avec des migrations SQL embarquées

## Context

Le schéma SQLite évolue avec le registre, les fichiers indexés, les symboles et les relations. Des tables créées dans les repositories rendraient cette évolution difficile à tracer. Un framework complet serait disproportionné pour un schéma local réduit.

Alternatives étudiées à l'époque (2026-07-19) : `CREATE TABLE IF NOT EXISTS` dispersés dans le code (historique faible, ordre difficile à maîtriser) ; Flyway ou Liquibase (éprouvés, mais dépendance et configuration disproportionnées, support SQLite à surveiller).

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

Des scripts SQL versionnés, embarqués dans `core`, sont appliqués dans l'ordre par un migrateur minimal et transactionnel. Ce choix trace le schéma dans Git, hors ligne et sans dépendance.

- Les scripts sont dans `core/src/main/resources/db/migration/`, nommés `V001__initial_schema.sql`, `V002__description.sql`.
- Le migrateur ouvre une transaction, crée `schema_migrations` si nécessaire, applique dans l'ordre les versions absentes, enregistre version et date, et annule tout en cas d'échec.
- Il se limite à l'application ordonnée de scripts et ne devient pas un framework.

Périmètre : schéma de la base canonique. Hors périmètre : index Lucene, reconstructibles ([DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md)).

## Do's and Don'ts

### Do

- Placer chaque migration dans `db/migration/`, nommée `Vnnn__description.sql`.
- Enregistrer version et date d'exécution dans `schema_migrations`.
- Appliquer les migrations dans l'ordre et dans une transaction, avec rollback en cas d'échec.
- Initialiser une base vierge par les migrations.
- Réévaluer Flyway ou Liquibase par ADR si le nombre ou la complexité des migrations augmente nettement.

### Don't

- Ne pas créer de table métier dans un repository.
- Ne pas rejouer une migration appliquée.
- Ne pas faire du migrateur un framework généraliste.

## Consequences

### Positive

- L'historique du schéma se lit dans Git.
- Base vierge et montées de version se testent.

### Negative

- Un petit composant de migration est à maintenir.
- Il offre moins de fonctions qu'un outil spécialisé, et une migration complexe demande de la prudence avec SQLite.

### Risks

- Une migration s'applique à moitié : transaction et rollback.
- Un numéro est dupliqué : liste ordonnée et règle automatique.
- Un script est incompatible avec SQLite : tests sur une base réelle temporaire.
- Retour en arrière : un outil standard peut reprendre les scripts sans changer les repositories. Réexaminer la décision si les migrations demandent des branches, des callbacks ou des validations avancées, si plusieurs SGBD sont visés ou si elles deviennent difficiles à tester.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `DATA-0020-versionner-le-schema-sqlite-avec-des-migrations-sql-embarquees.rules.ts` :
  - `migration-files-named-vnnn` : noms conformes, numéros uniques et contigus depuis `001` ;
  - `migrations-listed-in-schema-migrator` : chaque script déclaré une fois, dans l'ordre ;
  - `no-table-creation-outside-migrations` : aucun `CREATE TABLE` ailleurs, sauf `schema_migrations`.
- Tests `SchemaMigrator*Test` (`core/src/test/java/com/nexus/persistence/sqlite/`), lancés par `mvnw clean install`.
- `scripts/release/test-operational-doc-contracts.sh` : liste des migrations documentée.
- Hook `guard-edit.ps1` : refuse la modification d'une migration existante.

### Manual Enforcement

- La revue vérifie qu'une évolution du migrateur reste dans son rôle.

### Écarts constatés

- Constat du 2026-10-29, vérifié le 2026-12-22 : le migrateur calcule et vérifie aussi l'empreinte SHA-256 de chaque script, dans une colonne `script_sha256` ajoutée à `schema_migrations`. Aucun ADR actif ne décide cette vérification.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : décision liée [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md).
- Remplace : — · Remplacé par : —
