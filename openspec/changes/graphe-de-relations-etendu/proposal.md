# Proposition

## Why

Le signal de graphe du classement rapproche d'un fichier pertinent les fichiers qui lui sont liés. Aujourd'hui, le seul lien pris en compte est l'import. Or l'index contient d'autres relations, plus parlantes pour comprendre un code : une classe qui implémente une interface, une classe qui en étend une autre, une méthode qui en appelle une autre. NEXUS les stocke quand JDT LS ou SCIP les fournissent, les rend par `find_usages`, mais ne s'en sert pas pour classer. L'analyseur Java embarqué, lui, ne produit que des imports : sans JDT ni SCIP, l'héritage n'est même pas enregistré.

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] Le modèle porte huit genres de relation : `IMPORTS`, `EXTENDS`, `IMPLEMENTS`, `USES`, `CALLS`, `REFERENCES`, `TYPE_DEFINITION`, `DEFINITION_OF` (`core/src/main/java/com/nexus/index/RelationKind.java`).
- [Existant vérifié] Les requêtes de voisinage ne lisent que `IMPORTS`, dans les deux sens (`core/src/main/java/com/nexus/persistence/sqlite/SqliteGraphQueries.java:177`, `:229`), et supposent que `source_ref` est le chemin du fichier et `target_ref` le nom qualifié d'un type (`:33-41`, `:43-55`).
- [Existant vérifié] JDT LS fournit `REFERENCES`, `IMPLEMENTS`, `EXTENDS` et `CALLS` (`core/src/main/java/com/nexus/index/jdt/JdtRelationCollector.java:52`, `:74`, `:147` ; `core/src/main/java/com/nexus/index/jdt/JdtSymbolMapper.java:242-244`) ; SCIP fournit `IMPLEMENTS` et `REFERENCES` (`core/src/main/java/com/nexus/index/scip/ScipSnapshotMapper.java:120-139`). Pour ces relations, `source_ref` est un nom de symbole, et le fichier porteur est donné par `file_id` (`core/src/main/resources/db/migration/V001__initial_schema.sql:66-77`).
- [Existant vérifié] `JavaParserLanguageAnalyzer` n'émet que des relations `IMPORTS` (`core/src/main/java/com/nexus/index/java/JavaParserLanguageAnalyzer.java:123-129`).
- [Existant vérifié] La borne du voisinage est globale : `MAX_NEIGHBOR_EDGES`, arêtes sortantes servies d'abord, puis entrantes ; seules les arêtes résolues comptent (`core/src/main/java/com/nexus/ranking/graph/GraphNeighborhoodProjection.java:20`, BE-0087).
- [Existant vérifié] BE-0071 définit le graphe comme un graphe d'imports et a écarté « graphe d'appels par JavaParser (coûteux et inexact) » ; BE-0087 prévoit son réexamen « si des appels ou références SCIP ou JDT rendent la borne insuffisante ».
- [Exigence] Le voisinage de graphe relie aussi deux fichiers par une relation `EXTENDS`, `IMPLEMENTS` ou `CALLS` dont la cible est définie dans le projet.
- [Exigence] Une relation non résolue ne crée pas d'arête et ne consomme pas la borne ; les autres genres ne créent pas d'arête.
- [Exigence] La borne d'arêtes reste unique et l'ordre de service déterministe.
- [Exigence] L'analyseur Java embarqué enregistre l'héritage et l'implémentation quand le nom se résout sans ambiguïté.
- [Décision] `REFERENCES` reste hors du graphe : une référence par usage saturerait la borne et rapprocherait presque tous les fichiers.
- [Décision] Les appels ne viennent que de JDT LS ou de SCIP ; l'analyseur embarqué n'en produit pas (BE-0071).
- [Décision] Les poids et les facteurs de saut ne changent pas (`core/src/main/java/com/nexus/ranking/graph/GraphCandidateEnricher.java:24-25`).
- [Décision] Un ADR nouveau complète BE-0071 et BE-0087 ; statut « proposée » jusqu'à l'acceptation du mainteneur.

## Type de changement

architectural (étend la définition du graphe fixée par un ADR accepté) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Recherche et classement » (`com.nexus.ranking.graph`), « Persistance » (`SqliteGraphQueries`), « Projets et indexation » (`com.nexus.index.java`).
- Surfaces : toutes celles de recherche et de contexte, CLI, REST et MCP ; `find_usages` rend aussi les relations d'héritage nouvellement enregistrées. Aucun contrat de sortie ne change.

**Hors périmètre :**
- Les poids du classement et les facteurs de saut.
- Un cache ou une matérialisation du graphe (interdits par BE-0087 sans mesure).
- Un graphe d'appels calculé par l'analyseur embarqué.
- Les relations des langages autres que Java (voir `structure-multi-langage`).
- L'explication détaillée du lien de graphe (quel fichier, quel genre) : proposée dans le design, hors exigences.

## Capabilities

### New Capabilities
- `structural-relation-graph`: quelles relations structurelles relient deux fichiers dans le voisinage de graphe du classement, comment elles sont résolues et bornées, et lesquelles l'analyseur Java embarqué enregistre.

### Modified Capabilities

Aucune. `query-path-performance › Le voisinage sortant est paginé par clé` porte sur la requête d'imports existante, qui n'est pas modifiée.

## Impact

- Code : `SqliteGraphQueries.java`, `IndexRepository.findGraphNeighbors` (signature inchangée), `JavaParserLanguageAnalyzer.java`, tests de plan et de projection.
- Schéma : une migration d'index **seulement si** le plan des nouvelles requêtes l'exige (voir Questions ouvertes) ; index existants candidats : `idx_symbol_relations_project_kind_source`, `idx_symbol_relations_project_kind_target` (`V003`), `idx_symbol_relations_file_provider` (`V012`).
- Effets coûteux à inverser : le classement change pour les projets qui ont des relations structurelles ; les projets Java déjà indexés n'acquièrent l'héritage qu'après une reconstruction (`index --rebuild`), car un fichier inchangé n'est pas réanalysé.
- ADR : nouvel ADR `BE-0098` (numéro à confirmer), qui complète BE-0071 et BE-0087.
- Documentation durable : `docs/developer/search-ranking.md` (section « Graphe d'imports projeté à la demande », `:76`), `docs/developer/code-intelligence.md`, `docs/developer/openspec-traceability.md`, arc42 §5.4 si une migration est ajoutée.
- Dépendance entre changes : après `corpus-de-reference-qualite-recherche`.

## Questions ouvertes

- [Question] Les nouvelles requêtes sont-elles servies par les index existants ? À établir par `EXPLAIN QUERY PLAN` (tâche 1.1). Si un parcours complet de `symbol_relations` subsiste, une migration d'index est ajoutée et son numéro fixé à ce moment.
- [Question] `USES`, `TYPE_DEFINITION` et `DEFINITION_OF` : aucun fournisseur relu n'émet `USES` ; les deux autres sont des liens de navigation. Proposition : hors du graphe. À confirmer par le mainteneur à la tâche 1.2.
