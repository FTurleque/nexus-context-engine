---
id: DATA-0073
title: "Tenir SQLite pour source de vérité locale et Lucene pour index de recherche dérivé et reconstructible"
domain: data
rules: true
---

# Tenir SQLite pour source de vérité locale et Lucene pour index de recherche dérivé et reconstructible

## Context

NEXUS conserve des projets, fichiers et empreintes, symboles, relations et états d'indexation. Il lui faut des mises à jour incrémentales et transactionnelles, sans serveur. Il doit aussi chercher vite dans les chemins, noms, contenus et documentation, avec pondération par champ et ranking lexical (BM25).

Une indexation modifie donc deux stockages qui ne partagent aucune transaction. Une atomicité parfaite serait très complexe ; ignorer la divergence donnerait des résultats incohérents après une interruption.

### Critères de décision

1. Un seul stockage fait autorité et la reprise après incident est simple. Ce critère prime.
2. Aucun serveur à installer.
3. La recherche offre un ranking multi-champs.
4. Le métier ne dépend ni de SQL ni de Lucene.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([DATA-0006](../../project/history/adr/DATA-0006-utiliser-sqlite-comme-source-de-verite-structurelle.md), [DATA-0007](../../project/history/adr/DATA-0007-utiliser-lucene-comme-index-de-recherche-local.md), [DATA-0022](../../project/history/adr/DATA-0022-traiter-lucene-comme-un-index-derive-reconstructible-de-sqlite.md)) :

- **Source de vérité** : fichiers JSON ou YAML (mises à jour partielles, relations difficiles) ; H2 (moins inspectable, sans besoin propre) ; Lucene seul (ni relations ni transactions métier) ; base serveur (infrastructure obligatoire).
- **Recherche** : SQLite FTS (ranking multi-champs limité, index mêlé aux données) ; Zoekt ou OpenGrok (surdimensionnés) ; Elasticsearch ou OpenSearch (serveur) ; moteur maison (coûteux, sans valeur propre).
- **Cohérence** : deux sources égales (état ambigu après incident) ; Lucene écrit avant SQLite (référence des données jamais validées) ; transaction distribuée ou journal (complexité disproportionnée).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

SQLite est la source de vérité locale. Lucene est l'index de recherche local, dérivé, jetable et reconstructible depuis SQLite et les sources du projet. Un incident sur l'index se règle ainsi par une reconstruction, sans perte.

**SQLite**

- Il stocke registre des projets, fichiers indexés, empreintes, dates et états d'indexation, symboles, relations et provenance, métadonnées des sources de contexte et paramètres de cohérence.
- Les opérations d'indexation critiques s'y font en transaction.
- Les accès passent par des ports de persistance. Aucun type JDBC ou SQLite n'apparaît dans le métier, et remplacer SQLite ne change pas ces contrats.

**Lucene**

- Il indexe des documents dérivés, avec pour champs candidats `projectId`, `path`, `module`, `packageName`, `language`, `symbolName`, `symbolKind`, `qualifiedName`, `content`, `comments`, `documentation` et `sourceType`.
- La recherche utilise BM25, boosts par champ, correspondances exactes et approchées et filtres. Ses scores se mesurent sur un corpus de référence.
- Elle passe par `SearchIndex`, et par `SemanticSearchIndex` pour l'index sémantique. Aucune API Lucene n'apparaît dans `ContextRequest`, `ContextBundle` ou les modèles métier.

**Cohérence**

- Supprimer le répertoire Lucene d'un projet ne détruit aucune donnée canonique. Une corruption de l'index n'affecte ni l'identité du projet ni l'état SQLite.
- L'état d'indexation est enregistré dans SQLite avant toute écriture Lucene. Un échec Lucene laisse le projet hors `READY`, ce qui impose une reconstruction complète au passage suivant.
- Les documents ont une clé stable tirée de `(projectId, relativePath)` : mises à jour et suppressions sont idempotentes. Un fichier supprimé du projet disparaît de Lucene.

Périmètre : persistance et recherche du cœur. Hors périmètre : atomicité stricte entre les deux stockages, recherche strictement à jour en temps réel, et ordre de publication ou cohérence des lectures ([DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md)).

## Do's and Don'ts

### Do

- Persister dans SQLite toutes les données canoniques listées.
- Passer par des ports de persistance et des transactions adaptées.
- Utiliser Lucene derrière `SearchIndex` ou `SemanticSearchIndex` et mesurer ses scores.
- Garder l'index supprimable et reconstructible.
- Enregistrer l'état dans SQLite avant d'écrire Lucene, et laisser le projet hors `READY` après un échec.
- Identifier les documents par `(projectId, relativePath)` et retirer les fichiers supprimés.

### Don't

- Ne pas exposer de type JDBC ou SQLite dans le métier.
- Ne pas exposer de classe Lucene dans le métier ni dans les contrats de contexte.
- Ne pas traiter Lucene comme une source de vérité.
- Ne pas laisser un échec Lucene annuler ou corrompre l'état SQLite validé.
- Ne pas exiger de base de données ni de moteur de recherche serveur.

## Consequences

### Positive

- Stockage et recherche sont locaux, sans serveur.
- La base se sauvegarde et s'inspecte sans Lucene.
- La reprise se fait sans transaction distribuée.

### Negative

- SQLite ne vise ni plusieurs nœuds ni une forte concurrence, et son schéma demande des migrations.
- Les deux stockages divergent brièvement et un index obsolète doit être détecté.
- Reconstruire un gros projet coûte cher.
- Schéma d'index et analyzers demandent des mesures.

### Risks

- Un arrêt survient entre les deux écritures : le projet reste hors `READY` et se reconstruit.
- Un document orphelin subsiste : suppression par clé stable.
- Une migration est incorrecte : schéma versionné et tests ([DATA-0020](DATA-0020-versionner-le-schema-sqlite-avec-des-migrations-sql-embarquees.md)).
- Le ranking par défaut est mauvais : `precision@K` et `recall@K` sur corpus.
- Base ou index grossissent trop : mesurer la taille avant d'ajouter des champs stockés.

### Réversibilité

Lucene se remplace derrière ses ports par une reconstruction. Remplacer SQLite demande une migration des données. Réexaminer la décision si de nombreux utilisateurs ou plusieurs nœuds partagent un registre, si la charge dépasse les capacités mesurées, si un moteur externe apporte un gain suffisant, si la synchronisation coûte plus qu'elle ne rapporte, si une cohérence en temps réel devient nécessaire ou si un stockage unique couvre les deux besoins sans perte.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.rules.ts` :
  - `core-jdbc-confined-to-sqlite-adapter` : JDBC et SQLite sous `com.nexus.persistence.sqlite`, avec `SQLException` tolérée dans `NexusApplication`, `NexusApplicationFactory` et `NexusCli` ;
  - `lucene-confined-to-search-adapters` : Lucene sous `com.nexus.search.lucene` et `com.nexus.search.semantic.lucene`.
- `CoreArchitectureTest` : `sqliteAndJdbcAreConfinedToPersistence`, `luceneIsConfinedToItsAdapters`.
- Tests de `core` : `ProjectRegistryTest`, `SqliteIndexedSubstringSearchTest`, `SchemaMigratorTest`, `ProjectIndexingServiceTest`, `ProjectIndexingBatchingTest`, `LuceneSearchIndexTest`, `LuceneFileSearchStrategyLocaleTest`, `LuceneSemanticSearchIndexTest`, `FederatedGoldenSearchCorpusTest`, lancés par `mvnw clean install`.

### Manual Enforcement

- La revue vérifie qu'un nouvel accès passe par un port et que l'état SQLite précède l'écriture Lucene.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md), [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : [provenance des index](../../developer/index-provenance.md) ; décisions liées [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md), [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md), [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md).
- Complété par : [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md).
- Remplace : [DATA-0006](../../project/history/adr/DATA-0006-utiliser-sqlite-comme-source-de-verite-structurelle.md), [DATA-0007](../../project/history/adr/DATA-0007-utiliser-lucene-comme-index-de-recherche-local.md), [DATA-0022](../../project/history/adr/DATA-0022-traiter-lucene-comme-un-index-derive-reconstructible-de-sqlite.md) · Remplacé par : —
