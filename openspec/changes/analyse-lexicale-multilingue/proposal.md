# Proposition

## Why

La documentation de NEXUS et celle de nombreux dépôts indexés sont en français, et les requêtes des utilisateurs aussi. L'index lexical traite « rédaction » et « redaction » comme deux termes sans rapport : une requête saisie sans accent ne trouve pas un document accentué, et inversement. Par ailleurs, une requête de plusieurs termes exige que deux termes au moins soient présents dans un même document : quand un seul terme existe dans le projet (`OrderService timeout` où seul `OrderService` existe), la recherche lexicale ne rend rien.

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] L'index et la requête utilisent `StandardAnalyzer` sans paramètre (`core/src/main/java/com/nexus/search/lucene/LuceneSearchIndex.java:373` à l'écriture, `:184` à la lecture) : découpage Unicode et minuscules, sans pliage des accents.
- [Existant vérifié] Une requête de plusieurs termes analysés est une disjonction dont deux clauses au moins doivent correspondre (`LuceneSearchIndex.java:218`, `setMinimumNumberShouldMatch(2)`) ; une requête d'un seul terme passe directement (`:208-209`).
- [Existant vérifié] Le commit Lucene porte déjà une donnée de version, celle de la politique de redaction (`LuceneSearchIndex.java:73`, `:161-169`), et un index dont la version diffère est déclaré absent (`:143-157`), ce qui impose une reconstruction complète à l'indexation suivante (`core/src/main/java/com/nexus/index/service/ProjectIndexingService.java:218-220`). Cette donnée ne bloque pas la lecture : seule la sonde de disponibilité la consulte (`core/src/main/java/com/nexus/application/NexusApplication.java:300-305`).
- [Existant vérifié] Ce qui empêche de servir un index périmé après un changement de politique de redaction est une migration qui repasse chaque projet à `NOT_INDEXED` et incrémente sa génération (`core/src/main/resources/db/migration/V025__invalidate_concatenation_and_call_form_indexes.sql`).
- [Existant vérifié] Le cœur ne dépend que de `lucene-core` et `lucene-queryparser` (`core/pom.xml:32-37`) ; le filtre de pliage et les analyseurs par langue de Lucene vivent dans `lucene-analysis-common`, absent.
- [Exigence] Deux termes qui ne diffèrent que par la casse ou par des signes diacritiques sont le même terme, à l'indexation comme à la requête, sur les cinq champs de recherche.
- [Exigence] Une requête de plusieurs termes qui ne trouve aucun document à deux termes retombe sur les documents qui en contiennent un, et le signale avec `explain=true`.
- [Exigence] Un projet indexé avec une autre version d'analyse n'est pas servi tant qu'il n'est pas réindexé, et son index lexical est alors reconstruit entièrement.
- [Décision] Deux mécanismes existants sont réutilisés : une migration d'invalidation (comme `V025`) pour les projets déjà indexés, et la version d'analyse dans les données de commit Lucene pour un index restauré ou copié.
- [Décision] Le pliage est écrit dans le cœur avec `java.text.Normalizer` (JDK) et l'API `TokenFilter` de `lucene-core` : aucune dépendance ajoutée.
- [Proposition] La racinisation (formes fléchies : « index », « indexation », « indexer ») n'entre pas dans ce change. Elle demande `lucene-analysis-common` et peut dégrader la recherche d'identifiants ; elle fera l'objet d'une mesure sur le corpus de référence, puis d'un change dédié si la mesure la justifie.
- [Écart] Le tableau de cadrage présenté au mainteneur le 25/12/2026 annonçait « racinisation FR/EN » et l'ajout de `lucene-analysis-common` dans ce change. L'étude du code montre que le pliage ne demande aucune dépendance et que la racinisation n'a pas de mesure : elle est sortie du périmètre et posée en question.

## Type de changement

fonctionnel (analyse de l'index lexical et forme de la requête) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Partie « Recherche et classement » (`com.nexus.search.lucene`).
- Surfaces : CLI `search`, `search-federated`, `context`, `context-federated` ; REST `/search`, `/explain/search`, `/context`, `/explain/context` et leurs équivalents fédérés ; outils MCP de recherche et de contexte. Comportement porté par le cœur, identique sur les trois.

**Hors périmètre :**
- La recherche de symboles SQLite (`SymbolSearchStrategy`, index trigramme FTS5) : elle a ses propres règles (`openspec/specs/symbol-search-scoping/spec.md`).
- La recherche sémantique.
- La racinisation, les synonymes, la traduction de la requête.
- Les poids des champs (`LuceneSearchIndex.java:89-94`) et la borne de 128 termes (`:62`).
- Les ligatures et caractères sans décomposition canonique (`œ`, `æ`, `ß`) : non pliés, limite déclarée.

## Capabilities

### New Capabilities
- `lexical-text-analysis`: règles d'analyse du texte de l'index lexical et de la requête (casse, signes diacritiques), repli d'une requête multi-termes sans résultat et version d'analyse de l'index.

### Modified Capabilities

Aucune. Les specs existantes ne décrivent ni l'analyseur ni la coordination des termes (recherche de « analyseur », « accent », « minimum » dans `openspec/specs/` : aucun résultat).

## Impact

- Code : `core/src/main/java/com/nexus/search/lucene/LuceneSearchIndex.java`, `PersistentLuceneSearchIndex.java` (lecture avec le même analyseur), nouveau filtre et nouvel analyseur dans `com.nexus.search.lucene`.
- Tests : `core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java`, `LuceneFileSearchStrategyLocaleTest.java`, corpus de démonstration et de référence.
- Schéma : une migration d'invalidation `core/src/main/resources/db/migration/V0NN__invalidate_lexical_analysis_indexes.sql` (nom indicatif), enregistrée dans `core/src/main/java/com/nexus/persistence/sqlite/SchemaMigrator.java` après `V025` (`:45`).
- Effet coûteux à inverser : **tous les projets repassent à `NOT_INDEXED` à la mise à jour** et doivent être réindexés (index lexical et, s'il est activé, index sémantique reconstruits) ; c'est le même effet que les migrations `V023` et `V025`.
- Documentation durable : `docs/developer/search-ranking.md` (section « Recherche Lucene », `:35`), `docs/developer/current-limitations.md`, `docs/developer/openspec-traceability.md`, note de version utilisateur.
- Dépendance entre changes : après `corpus-de-reference-qualite-recherche`.

## Questions ouvertes

- [Question] Numéro de la migration d'invalidation : le suivant de la dernière migration de `main` au moment de l'implémentation (tâche 1.1).
- [Question] La racinisation : à mesurer sur le corpus de référence (tâche 5.1) avant toute décision.
