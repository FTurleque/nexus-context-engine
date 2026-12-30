# Recherche, graphe et ranking explicable

Ce chapitre décrit le pipeline Phase 6. Les baselines historiques restent dans les documents d'itération et de benchmark.

## Pipeline mono-projet

```text
query
 ├─ LuceneFileSearchStrategy
 ├─ SymbolSearchStrategy          pool SQLite borné
 └─ SemanticSearchStrategy        opt-in
          ↓
CandidateMerger
          ↓
GraphCandidateEnricher            voisinage graphe borné
GitRecencyCandidateEnricher
          ↓
ContextRanker
 ├─ DeterministicContextRanker    défaut
 └─ SemanticHybridContextRanker   opt-in
          ↓
RankedCandidate[]
```

`SearchService` sur-récupère avant le ranking final :

```text
retrievalLimit = min(500, max(20, limit * 3))
```

## Gate de cohérence

Les surfaces applicatives passent par `NexusApplication` et exigent `IndexStatus.READY` avant recherche, symboles/usages, contexte ou fédération. Un index dérivé partiellement mis à jour n'est donc pas servi pendant `INDEXING`/`FAILED`. Un projet `READY` dont l'index lexical vient d'une autre version est refusé de la même façon ([version d'analyse](#openspec-lexical-text-analysis)).

## Recherche Lucene

`LuceneFileSearchStrategy` cherche les champs `symbol_name`, `qualified_name`, `path_text`, `code_terms` et `content` avec les boosts historiques. Les catégories `INSTRUCTION`, `AGENT_PROFILE` et `SKILL` restent hors recherche générique.

L'index et la requête passent par le même analyseur, `NexusTextAnalyzer` : découpage Unicode, minuscules, puis retrait des signes diacritiques. Une requête de plusieurs termes exige deux termes par document et retombe sur un seul quand aucun document n'en contient deux. Détail, vues et limites : [ci-dessous](#openspec-lexical-text-analysis).

En REST et en MCP, les lectures partagent un `SearcherManager` par projet, gardé ouvert par `BoundedLuceneSearcherCache` ([DATA-0074](../architecture/adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md)). Quand sa capacité est atteinte, la recherche ouvre un reader le temps de l'opération, comme le fait toujours la CLI. Le cache ne possède aucun `IndexWriter`.

## Recherche symbole bornée

`SymbolSearchStrategy` ne charge plus tous les symboles avant filtrage. Elle demande à `IndexRepository.searchSymbols(projectId, query, limit)` un pool borné et préfiltré côté SQLite, puis conserve le fuzzy Java :

- exact : 1.0 ;
- contains : 0.9 ;
- Levenshtein normalisé ;
- seuil fuzzy : 0.62 ;
- pool candidat : min 100, max 2 000.

Depuis V008, les recherches substring de **trois points de code Unicode ou plus** passent par `symbol_search_fts`, un index FTS5 utilisant le tokenizer `trigram`. Le pool SQL est l'union de :

- candidats `name` / `qualified_name` issus du trigram index ;
- candidats fuzzy préfiltrés, par projet, par `idx_symbols_file_fuzzy_prefilter` (V015) sur première lettre normalisée et longueur.

Le `LIKE` de classement (`prefix`) ne s'applique qu'au petit ensemble candidat déjà sélectionné. Une requête de symboles d'un ou deux points de code n'emploie ni le trigram, qui ne peut pas indexer une chaîne aussi courte, ni `LIKE` : elle cherche l'égalité puis le préfixe du nom en minuscules, par les index `idx_symbols_lower_name` et `idx_symbols_file_lower_name` (V024). Aucune sous-chaîne n'est cherchée : `id` trouve `Id` et `idle`, pas `getId`. Détail et preuves : [large-scale-search.md](large-scale-search.md#sqlite-et-symboles).

`symbol_search_fts` est un index **dérivé**. V008 backfill les symboles existants et des triggers `INSERT` / `UPDATE` / `DELETE` le gardent synchronisé avec la table canonique `symbols`. Sa reconstruction reste donc déterministe à partir de SQLite canonique.

Une recherche de symboles réutilise la même connexion SQLite pour le pool trigram
et le pool fuzzy. La connexion est fermée à la fin de l'opération ; cela évite une
seconde ouverture et un second chargement du schéma pour chaque projet d'une
recherche ou d'un contexte fédéré. Les filtres, limites et règles de classement
restent identiques.

Le runtime SQLite embarqué est qualifié par `SqliteIndexedSubstringSearchTest` : SQLite >= 3.34.0, `ENABLE_FTS5`, création effective d'un tokenizer `trigram`, plan `VIRTUAL TABLE INDEX` et synchronisation des triggers. La dépendance Xerial courante est définie au POM parent ; toute évolution de cette baseline doit conserver ce test vert.

`NexusApplication.findSymbols` utilise directement cette API bornée.

## Usages bornés

`findUsages` délègue à `IndexRepository.searchRelations(projectId, symbol, limit)`. Depuis V008, les recherches source/cible de trois points de code ou plus passent par `relation_search_fts`, également en FTS5 trigram, au lieu de `LOWER(...) LIKE '%...%'` sur toute la table. L'index dérivé est backfillé à la migration et maintenu par triggers. Une requête d'un ou deux points de code ne trouve que les usages des symboles du projet [de ce nom exact](large-scale-search.md#openspec-symbol-search-scoping), par index.

Les index B-tree de V002/V003 restent utilisés pour les parcours exacts du graphe et les projections `project/kind/source/target`; FTS5 ne les remplace pas.

## Graphe de relations projeté à la demande

Le graphe relie deux fichiers du projet par une relation résolue de genre `IMPORTS`, `EXTENDS`, `IMPLEMENTS` ou `CALLS` (`SqliteGraphQueries.GRAPH_RELATION_KINDS`, liste fermée, [BE-0098](../architecture/adr/BE-0098-etendre-le-graphe-de-classement-aux-relations-structurelles-resolues.md)). Une relation dont la cible n'est pas définie dans le projet ne crée aucune arête. Le graphe n'est ni matérialisé en entier ni mis en cache, par génération d'index ou autrement ([BE-0087](../architecture/adr/BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md)) : à chaque expansion, `GraphNeighborhoodProjection` demande à `IndexRepository.findGraphNeighbors` le seul voisinage des chemins courants, borné à `GraphNeighborhoodProjection.MAX_NEIGHBOR_EDGES` arêtes (`ResultLimitPolicy.MAX_INTERNAL_RETRIEVAL_LIMIT`) quelle que soit la taille de l'index. Un ensemble de chemins vide ne déclenche aucune requête.

`SqliteGraphQueries` projette ce voisinage en quatre étapes, dans cet ordre et sous une seule borne ; une étape ne lit rien quand la borne est atteinte :

1. imports sortants : imports du fichier, résolus vers le fichier qui définit le type importé. Les imports sont lus par pages triées sur `(source_ref, target_ref)` ; chaque page reprend strictement après le dernier couple lu (pagination par clé, sans `OFFSET`). L'index `(project_id, kind, source_ref)` ne contenant pas `target_ref`, chaque page relit les entrées d'index des chemins demandés et écarte les couples déjà lus avant tri. Seules les arêtes résolues comptent dans la borne : un import externe est parcouru puis écarté ;
2. imports entrants : fichiers qui importent un type défini dans le fichier (nom qualifié exact ou membre imbriqué du type) ;
3. relations structurelles sortantes et 4. entrantes : héritage, implémentation et appel, [ci-dessous](#openspec-structural-relation-graph).

`SqliteGraphQueryPlanTest` vérifie que ces requêtes cherchent par index dans `symbol_relations` : `(project_id, kind, source_ref)`, `(project_id, kind, target_ref)` et `(file_id, kind, target_ref)`.

`GraphCandidateEnricher` part des candidats directs (meilleur signal parmi lexical, symbole exact, symbole approché et chemin), charge uniquement les `IndexedFile` des voisins et ajoute `graphScore` sur deux sauts :

```text
premier saut = seedScore × 0.65
second saut  = seedScore × 0.35
```

Les fichiers `INSTRUCTION`, `AGENT_PROFILE` et `SKILL` ne reçoivent pas de signal de graphe. Un voisin garde le type que la recherche lexicale donne à sa catégorie : `TEST`, `DOCUMENTATION`, ou `FILE` pour les autres. `FileCategory` porte la règle d'éligibilité et `CandidateType.of` la correspondance, une fois pour toutes les stratégies. Un voisin `DOCUMENTATION` est donc retenu quand `requestedSources` demande ce type, écarté quand il se limite à `FILE`, et compté par `documentationCandidates`.

## Récence Git

`GitRecencyCandidateEnricher` reste local, read-only et faiblement pondéré. Aucun cache persistant Git n'est introduit sans mesure justifiant sa complexité.

## Ranking déterministe

Poids historiques principaux :

| Signal | Poids |
|---|---:|
| lexical | 0.40 |
| symbol exact | 0.30 |
| symbol fuzzy | 0.10 |
| path | 0.10 |
| graph | 0.10 |

Chaque signal est borné dans `[0,1]` avant pondération ; un candidat de score nul est écarté. Les signaux optionnels s'ajoutent par la même formule : `semanticScore` (poids par défaut 0.15, entre 0 et 1) et `gitRecencyScore` (poids par défaut 0.05, au plus 0.20).

Le score d'un candidat de fichier de test est ensuite multiplié par 0,5, sauf quand la requête vise ce test ([ci-dessous](#openspec-test-file-ranking)).

À score égal, l'ordre est stable : type (`SYMBOL`, `TEST`, `FILE`, `DOCUMENTATION`, `INSTRUCTION`, `SKILL`, `GIT`), puis chemin, puis identifiant. Avec `explain=true`, chaque composante non nulle produit une raison de la forme `libellé: valeur normalisée -> +contribution`. Les raisons qui ne viennent pas d'un score (repli lexical, signal sémantique ou récence Git absents) passent par `SearchExplanations` ; `SearchService` les ajoute à la suite, sans effet sur le score.

Décision : [BE-0071](../architecture/adr/BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md).

## Sémantique opt-in

Lorsque `NEXUS_SEMANTIC_PROVIDER=ollama` ou une configuration explicite active la capacité :

```text
EmbeddingProvider
  ↓
LuceneSemanticSearchIndex
  ↓
SemanticSearchStrategy
  ↓
SemanticHybridContextRanker
```

RRF historique : `k=60`, poids sémantique par défaut `8.0`, limité à `10`. Voir [`semantic-search.md`](semantic-search.md).

## Recherche fédérée

`FederatedSearchService` :

1. déduplique la portée par UUID ;
2. demande à chaque projet un pool local **supérieur au top-K final** ;
3. fusionne globalement par score ;
4. stabilise les égalités ;
5. diversifie par `(projectId,path)` ;
6. tronque au top-K global.

La sur-récupération fédérée est bornée entre 20 et 500 candidats par projet, avec facteur 4 sur le `limit`. Cela corrige le cas où FILE et SYMBOL d'un même chemin consommaient le cut-off local et sous-remplissaient ensuite le top-K diversifié.

La capacité est exposée via :

```text
CLI  search-federated
REST POST /api/v1/federated/search
MCP  search_across_projects
```

## Explicabilité et qualité

`explain=true` conserve composantes et raisons calculées, jamais générées par LLM.

Métriques de comparaison :

```text
precision@K
recall@K
hit@K
MRR@K
p50 / p95
```

La qualité est gardée par deux corpus : `GoldenSearchCorpusTest` exige des seuils par famille sur un projet de démonstration, à chaque build ; le corpus de référence mesure le dépôt NEXUS famille par famille, sur toute PR de recherche et à la demande ([ci-dessous](#openspec-search-quality-reference-corpus)).

La Phase 6 ne remplace pas Lucene par Zoekt/OpenGrok/OpenSearch : les optimisations locales sont appliquées d'abord et doivent être re-mesurées avant toute décision d'infrastructure.

Voir [`large-scale-search.md`](large-scale-search.md), [`current-limitations.md`](current-limitations.md) et la [`roadmap`](../project/governance/ROADMAP.md).

## OpenSpec test-file-ranking

Cette section décrit la place des fichiers de test dans le classement. Décision, proposée : [BE-0101](../architecture/adr/BE-0101-ponderer-a-la-moitie-le-score-des-fichiers-de-test.md).

### Comportement existant vérifié (test-file-ranking)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Un fichier de test est celui que le scan classe `TEST` : un langage de code sous `src/test/`, `src/it/`, `test/`, `tests/` ou `__tests__/`, ou au nom de test de son langage. Une ressource de test reste `RESOURCE` et garde son score. | `ProjectScanner#classify`, `TestFileNaming` |
| [Existant vérifié] | Chaque contribution d'un candidat de fichier de test, fichier ou symbole, est multipliée par `TEST_FILE_WEIGHT` = 0,5 : le score reste la somme des composantes. | `DeterministicContextRanker` ; `DeterministicContextRankerTestFileTest#halvesEveryContributionOfATestFileAndSaysSo` |
| [Existant vérifié] | Le poids ne s'applique pas quand la requête entière est le nom du fichier, avec ou sans extension, ou le nom ou le nom qualifié du symbole, ni quand un de ses mots est le nom du fichier avec extension, désigne le symbole avec son type (`Classe#methode`, `Classe.methode`), ou porte le nom de test du fichier, seul, qualifié par son package ou suivi d'un membre. Un nom de test suit les formes `…Test`, `…Tests`, `…IT`, `test_…`, `…_test`, `….test`, `….spec` ; « latest » ou « contest » sont des mots. La casse est ignorée. | `TestTargeting` ; `DeterministicContextRankerTestFileTest#aQueryThatNamesTheTestKeepsItFirst`, `#aQueryThatIsTheExactIdentifierOfATestSymbolKeepsIt`, `#anOrdinaryWordInASentenceDoesNotTargetATestFileOfThatName` |
| [Existant vérifié] | Chaque source de candidats (lexicale, symbole, sémantique, graphe) marque ceux d'un fichier de test, et la récence Git garde la marque. | `TestFileMarkingTest` ; `SemanticSearchStrategyTest#marksTheCandidateOfATestFile` ; `GitRecencyCandidateEnricherTest#recencyKeepsTheTestFileMark` |
| [Existant vérifié] | En classement déterministe avec `explain`, un résultat de fichier de test dit que le poids est appliqué, ou qu'il ne l'est pas parce que la requête vise le test. | `DeterministicContextRanker` |
| [Existant vérifié] | La recherche, le contexte et la fédération en CLI, REST et MCP passent par le même classement. | `NexusApplicationFactory` |

### Vues (test-file-ranking)

Vue de composants (organigramme à sous-graphes) — qui marque un candidat, qui le pondère ?

```mermaid
flowchart LR
    subgraph recherche["Recherche et classement"]
        strategies["Stratégies et GraphCandidateEnricher"]
        candidat["SearchCandidate.testFile"]
        ranker["DeterministicContextRanker"]
        vise["TestTargeting"]
    end
    strategies -->|catégorie indexée| candidat
    candidat --> ranker
    ranker --> vise
```

Vue de séquence (UML) — où le poids entre-t-il dans une recherche ?

```mermaid
sequenceDiagram
    participant App as NexusApplication
    participant Service as SearchService
    participant Strategy as SearchStrategy
    participant Ranker as DeterministicContextRanker
    App->>Service: search(projet, requête, limite, explain)
    Service->>Strategy: search(...)
    Strategy-->>Service: candidats marqués testFile
    Service->>Ranker: rank(requête, candidats)
    alt fichier de test non visé
        Ranker->>Ranker: contributions x 0,5
    else autre candidat ou test visé
        Ranker->>Ranker: contributions inchangées
    end
    Ranker-->>Service: classement et raisons
```

Vue d'activité (organigramme) — quand le poids s'applique-t-il ?

```mermaid
flowchart TD
    A["candidat"] --> B{"fichier classé TEST ?"}
    B -- non --> C["score inchangé"]
    B -- oui --> D{"la requête nomme le fichier ou son symbole ?"}
    D -- oui --> C
    D -- non --> E["contributions x 0,5"]
```

Vue domaine (UML) — quelle est la forme de la marque ?

```mermaid
classDiagram
    class SearchCandidate {
        <<record>>
        +String id
        +CandidateType type
        +boolean testFile
        +inCategory(FileCategory category) SearchCandidate
    }
```

Exigences : `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié`, `test-file-ranking › Une requête qui vise un test lui garde son score`, `test-file-ranking › L'explication dit le poids appliqué aux fichiers de test`.

### Écarts et limites (test-file-ranking)

- Limite : une demande qui cherche des tests sans les nommer les voit après le code de même pertinence.
- Limite : en classement sémantique hybride, le poids n'agit que sur le rang de base de la fusion ; le rang sémantique l'ignore, et un test trouvé par le seul sens n'est pas pondéré.
- Limite : un fichier de test sous un autre nom et un autre dossier que ceux reconnus par le scan n'est pas pondéré.
- Limite : l'effet est mesuré sur le seul dépôt NEXUS, en Java.

## OpenSpec lexical-text-analysis

Cette section décrit l'analyse du texte de l'index lexical et de la requête, le repli d'une requête de plusieurs termes et la version d'analyse de l'index.

### Comportement existant vérifié (lexical-text-analysis)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | `NexusTextAnalyzer` est le seul analyseur de l'index lexical, à l'écriture et à la requête, sur les cinq champs de recherche : `StandardTokenizer`, `LowerCaseFilter`, `DiacriticFoldingFilter`. | `NexusTextAnalyzer` ; `LuceneSearchIndexTest#theIndexHoldsTheTermsThatTheQueryAnalysisProduces` |
| [Existant vérifié] | Le pliage décompose le terme (NFD) et retire les marques Unicode. Un jeton ASCII n'est ni copié ni modifié ; la position et les offsets d'un jeton ne changent pas. | `DiacriticFolding`, partagé avec le [choix des fenêtres de contexte](context-building.md#openspec-context-file-fragments), `DiacriticFoldingFilter` ; `DiacriticFoldingFilterTest` |
| [Existant vérifié] | Le découpage des identifiants lit la forme composée (NFC) : un nom écrit avec des marques séparées se découpe comme sa forme composée. | `LuceneSearchIndex.identifierSearchText` ; `LuceneSearchIndexTest#aDecomposedIdentifierIsSplitLikeItsComposedForm` |
| [Existant vérifié] | Le pliage reçoit un contenu déjà redigé. | `SearchDocument.safeContent()` |
| [Existant vérifié] | Une requête garde au plus 128 termes analysés uniques, comptés après pliage, pour la requête coordonnée comme pour le repli. | `LuceneSearchIndex.MAX_ANALYZED_QUERY_TERMS` ; `LuceneSearchIndexTest#theFallbackKeepsTheBoundOnQueryTerms` |
| [Existant vérifié] | La seconde requête n'est exécutée que si la première ne rend rien et que la requête a plusieurs termes. Le lecteur en cache des serveurs passe par le même code. | `LuceneSearchIndex.search` ; `LuceneSearchIndexTest#theCachedReaderAppliesTheSameAnalysisAndFallback` |
| [Existant vérifié] | `LexicalSearchHit.singleTermFallback` porte le repli jusqu'à `LuceneFileSearchStrategy`, qui en donne la raison, `repli lexical : un seul terme de la requête trouvé`, au canal `SearchExplanations`. Aucun signal de candidat ne marque le repli : ni score, ni composante n'en dépend. | `SearchServiceIntegrationTest#explainsTheFallbackToASingleTerm`, `#theFallbackStaysExplainedAfterTheSemanticFusion` |
| [Existant vérifié] | `SearchExplanations` reçoit une raison pour un candidat (`candidate`) ou pour chaque résultat (`result`). `SearchService` les ajoute après le classement, celles du candidat d'abord, sans doublon, et seulement avec `explain=true`. Un symbole trouvé à côté d'un repli ne porte pas sa raison. | `SearchServiceExplanationReasonTest#appendsACandidateReasonToThatCandidateOnlyBeforeTheResultReasons`, `#leavesReasonsEmptyWithoutExplanation` ; `SearchServiceIntegrationTest#aSymbolFoundBesideASingleTermFallbackDoesNotCarryItsReason` |
| [Existant vérifié] | Les résultats lexicaux sont triés par score, puis par chemin, dans Lucene même (`path_order`) : quand la limite coupe une égalité, elle garde les premiers chemins, quel que soit l'ordre d'indexation. | `LuceneSearchIndexTest#theLimitCutsATieByPathWhateverTheIndexingOrder`, `#tiedFallbackHitsAreOrderedByPath` |
| [Existant vérifié] | Le commit Lucene porte la version d'analyse (`nexus.lexical.analysis`) à côté de la politique de redaction. `isPresent` exige les deux : une version absente ou différente impose une reconstruction complète à l'indexation suivante. | `LuceneSearchIndex.hasCurrentVersions` ; `ProjectIndexingPublicationTest#anIndexRestoredWithoutAnalysisVersionIsRebuiltByAnIncrementalIndexing` |
| [Existant vérifié] | Chaque recherche lexicale lit ces deux versions dans le lecteur déjà ouvert. Si l'une diffère, elle lève `ProjectNotReadyException`, même pour un projet `READY` : recherche, contexte et fédération sont refusés jusqu'à la réindexation. | `LuceneSearchIndex.search` ; `NexusApplicationLexicalVersionTest` |
| [Existant vérifié] | Un index lexical absent ne se refuse pas : la recherche lexicale rend une liste vide. | `LuceneSearchIndexTest#deleteClosesTheCachedReaderAndLeavesTheOtherProjects` |
| [Existant vérifié] | La migration `V026` repasse chaque projet à `NOT_INDEXED` et conserve ses fichiers, symboles et relations. | `SchemaMigratorLexicalAnalysisUpgradeTest` ; [mise à niveau V026](release-and-recovery.md#mise-à-niveau-v026--analyse-lexicale-sans-signes-diacritiques) |

Changer une règle d'analyse impose de changer `NexusTextAnalyzer.LEXICAL_ANALYSIS_VERSION`, qui suffit à refuser la lecture d'un ancien index, et d'ajouter une migration d'invalidation, pour que l'état du projet annonce la réindexation avant la première recherche.

### Vues (lexical-text-analysis)

Vue de composants — quel analyseur l'écriture et la lecture partagent-elles ?

```mermaid
flowchart LR
    subgraph lucene["Recherche et classement (com.nexus.search.lucene)"]
        strategy["LuceneFileSearchStrategy"]
        persistent["PersistentLuceneSearchIndex"]
        index["LuceneSearchIndex"]
        analyzer["NexusTextAnalyzer"]
        fold["DiacriticFoldingFilter"]
    end
    subgraph persistance["Persistance (db/migration)"]
        migration["V026 invalidation"]
    end
    strategy --> index
    strategy --> persistent
    persistent --> index
    index -->|écriture et requête| analyzer
    analyzer --> fold
    migration -->|projets à NOT_INDEXED| index
```

Vue de séquence — comment une requête de plusieurs termes est-elle servie ?

```mermaid
sequenceDiagram
    actor Client as Assistant ou utilisateur
    participant Surface as CLI / REST / MCP
    participant App as NexusApplication
    participant Service as SearchService
    participant Strategy as LuceneFileSearchStrategy
    participant Index as LuceneSearchIndex
    Client->>Surface: recherche(projet, requête, explain)
    Surface->>App: search(...)
    alt projet non READY
        App-->>Surface: ProjectNotReadyException
        Surface-->>Client: erreur project_not_ready, aucun résultat
    else projet READY
        App->>Service: search(...)
        Service->>Strategy: search(projet, requête, limite)
        Strategy->>Index: search(projet, requête, limite)
        alt index lexical d'une autre version
            Index-->>App: ProjectNotReadyException
            App-->>Surface: ProjectNotReadyException
            Surface-->>Client: erreur project_not_ready, réindexer
        else version courante
            Index->>Index: requête coordonnée, deux termes au moins
            opt aucun document et requête de plusieurs termes
                Index->>Index: requête de repli, un terme au moins
            end
            Index-->>Strategy: résultats, marqués si repli
            Strategy-->>Service: candidats
            Service-->>App: résultats classés, raison de repli si explain
            App-->>Surface: résultat
            Surface-->>Client: sortie projetée
        end
    end
```

Vue d'activité (organigramme) — comment la requête Lucene est-elle construite ?

```mermaid
flowchart TD
    A["requête"] --> B["analyse : découpage, minuscules, pliage"]
    B --> C{"nombre de termes uniques"}
    C -- 0 --> D["aucun résultat lexical"]
    C -- 1 --> E["requête sur ce terme"]
    C -- "2 à 128" --> F["requête coordonnée : 2 termes au moins"]
    F --> G{"au moins un document ?"}
    G -- oui --> H["résultats sans repli"]
    G -- non --> I["requête de repli : 1 terme au moins"]
    I --> J["résultats marqués repli, ou liste vide"]
```

Vue de composants (organigramme à sous-graphes) — qui donne une raison d'explication, et qui l'ajoute au résultat ?

```mermaid
flowchart LR
    subgraph recherche["Recherche et classement"]
        service["SearchService"]
        lexical["LuceneFileSearchStrategy"]
        semantic["SemanticSearchStrategy"]
        canal["SearchExplanations"]
        ranker["ContextRanker"]
    end
    subgraph contexte["Contexte"]
        git["GitRecencyCandidateEnricher"]
    end
    journal["System.Logger"]
    service --> lexical
    service --> semantic
    service --> git
    service --> ranker
    lexical -->|"raison d'un candidat"| canal
    semantic -->|"raison du résultat"| canal
    git -->|"raison du résultat"| canal
    service -->|"ajoute les raisons après classement"| canal
    semantic -->|"code et projet"| journal
```

Vue domaine (UML) — quelle est la forme du canal d'explication ?

```mermaid
classDiagram
    class SearchExplanations {
        <<interface>>
        +result(String reason)
        +candidate(String candidateId, String reason)
    }
    class SearchStrategy {
        <<interface>>
        +search(project, query, limit) candidats
        +search(project, query, limit, queryContext, explanations) candidats
    }
    class CandidateEnricher {
        <<interface>>
        +enrich(project, candidates) candidats
        +enrich(project, candidates, explanations) candidats
    }
    SearchStrategy ..> SearchExplanations
    CandidateEnricher ..> SearchExplanations
```

Exigences : `lexical-text-analysis › Le repli à un terme est expliqué`, `semantic-embedding-indexing › Une recherche privée du signal sémantique le dit dans son explication`.

### Écarts et limites (lexical-text-analysis)

- Limite : `œ`, `æ`, `ß` et `ø` n'ont pas de décomposition canonique et ne sont pas pliés : `coeur` ne trouve pas `cœur`.
- Limite : le pliage retire toutes les marques Unicode, y compris les signes voyelles d'écritures comme le devanagari ou les marques sonores du japonais ; des mots distincts de ces langues peuvent devenir le même terme.
- Limite : `à` et `a` sont le même terme, y compris dans un chemin. Les mots vides comptent parmi les termes de la requête : deux d'entre eux suffisent à satisfaire la requête coordonnée, donc à écarter le repli.
- Limite : le signal de chemin (`pathScore`) et la recherche de symboles SQLite comparent le texte sans pliage.
- Limite : en recherche fédérée, le repli se décide projet par projet. Le score lexical étant normalisé dans chaque projet, un résultat de repli d'un projet peut égaler un résultat à deux termes d'un autre ; `explain` les distingue.
- Limite : le message public de REST et de MCP pour un projet non prêt est le même dans tous les cas ; seule la CLI affiche la demande de réindexation propre à une autre version.
- Aucune racinisation : `index` et `indexation` sont deux termes.

## OpenSpec structural-relation-graph

Cette section décrit les relations d'héritage, d'implémentation et d'appel qui relient deux fichiers dans le graphe du classement. Leur enregistrement par l'analyseur Java embarqué est décrit dans [code-intelligence.md](code-intelligence.md#supertypes-java).

### Comportement existant vérifié (structural-relation-graph)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Le fichier porteur d'une relation structurelle est celui de `file_id` : `source_ref` y est un nom de symbole, pas un chemin. | `SqliteGraphQueries.STRUCTURAL_OUTGOING_SQL` |
| [Existant vérifié] | La cible est le fichier qui définit un symbole de nom qualifié `target_ref`, quel que soit son genre. Quand plusieurs fichiers le définissent, le sens sortant garde le premier par chemin, comme pour un import. | `SqliteGraphQueries.TARGET_SYMBOL_OWNERS_SQL` |
| [Existant vérifié] | Un appel vers un membre qu'aucun fournisseur n'a défini comme symbole est rattaché au type nommé avant `#` ou `.`. Ce repli ne vaut pas pour un supertype. | `SqliteGraphNeighborhoodProjectionTest#aCallToAMethodThatIsNotIndexedFallsBackToItsOwnerType`, `#theOwnerFallbackDoesNotApplyToASupertype` |
| [Existant vérifié] | Une relation dont le porteur définit lui-même la cible ne crée aucune arête, même si un autre fichier définit le même nom. | `SqliteGraphNeighborhoodProjectionTest#aRelationInsideOneFileIgnoresAnotherDefinitionOfTheSameName` |
| [Existant vérifié] | Deux fichiers liés par plusieurs relations comptent pour une seule arête ; une arête déjà fondée par un import ne prend pas la place d'une arête nouvelle. | `SqliteGraphNeighborhoodProjectionTest#severalRelationsBetweenTwoFilesCountAsOneEdge`, `#anEdgeAlreadyFoundedByAnImportDoesNotHideTheNextOnes` |
| [Existant vérifié] | Ordre de service : sortantes par (chemin, genre, cible), les genres dans l'ordre `EXTENDS`, `IMPLEMENTS`, `CALLS`, puis entrantes par (chemin, voisin). Au-delà de la borne, les dernières de cet ordre manquent. | `SqliteGraphNeighborhoodProjectionTest#theBoundIsReachedExactlyThenKeepsTheImportFirst`, `#outgoingEdgesAreServedBeforeIncomingOnes` |
| [Existant vérifié] | Travail maximal, sans troncature : au sens sortant, chaque relation structurelle des fichiers demandés est lue une fois au plus, par pages de `OUTGOING_SCAN_PAGE_SIZE` ; au sens entrant, une seule lecture parcourt les relations qui visent un symbole de ces fichiers. Ni le nombre de définitions homonymes d'une cible, ni le nombre de fichiers demandés ne multiplient le travail fait par relation lue. | `SqliteGraphNeighborhoodProjectionTest#theWorkStaysProportionalWithManyHomonyms`, `#callsThatRepeatAnImportAreReadOnce`, `#theWorkStaysProportionalWithManyRequestedImplementations` (pas de la machine SQLite comptés) ; plafonds de pas dans [scale-regression-benchmark.md](scale-regression-benchmark.md#travail-du-graphe-et-segments-de-fichiers-longs) |
| [Existant vérifié] | L'exclusion des relations internes, au sens entrant, cherche le couple (porteur, cible) dans une table commune matérialisée, `own_targets`, par un index automatique sur ses deux colonnes. Un `NOT IN` sur ce couple parcourrait toute la liste à chaque relation : le travail croîtrait comme le carré du nombre de fichiers demandés. | `SqliteGraphQueries.STRUCTURAL_INCOMING_SQL`, `SqliteGraphQueryPlanTest#structuralPlansSeekRelationsByFileAndByTarget`, `SqliteStructuralIncomingOracleTest#generatedGraphsGiveTheSameOrderedEdges` |
| [Existant vérifié] | Porteur, cible et voisin sont lus dans le seul projet demandé. | `SqliteGraphNeighborhoodProjectionTest#anotherProjectIsNeverRead` |
| [Existant vérifié] | Un voisin structurel reçoit les mêmes facteurs de saut et la même raison `explain` qu'un voisin d'import. | `SearchServiceIntegrationTest#anImplementationOfTheFoundContractReceivesAGraphSignalWithoutAnyImport` |

### Vues (structural-relation-graph)

Vue de composants (organigramme à sous-graphes) — d'où viennent les relations et qui les projette ?

```mermaid
flowchart LR
    subgraph indexation["Projets et indexation"]
        javaparser["JavaParserLanguageAnalyzer : IMPORTS, EXTENDS, IMPLEMENTS"]
        externes["JDT LS, SCIP, MINOS"]
    end
    subgraph persistance["Persistance"]
        port["IndexRepository.findGraphNeighbors"]
        queries["SqliteGraphQueries"]
        table[("symbol_relations")]
    end
    subgraph classement["Recherche et classement"]
        enricher["GraphCandidateEnricher"]
        projection["GraphNeighborhoodProjection"]
    end
    javaparser --> table
    externes --> table
    enricher --> projection
    projection --> port
    port --> queries
    queries --> table
```

Vue de séquence — dans quel ordre les arêtes sont-elles servies sous la borne `M` ?

```mermaid
sequenceDiagram
    participant Enricher as GraphCandidateEnricher
    participant Projection as GraphNeighborhoodProjection
    participant Repo as IndexRepository
    participant Queries as SqliteGraphQueries
    participant Store as SQLite
    Enricher->>Projection: neighbors(projet, chemins)
    alt aucun chemin
        Projection-->>Enricher: voisinage vide, aucune requête
    else au moins un chemin
        Projection->>Repo: findGraphNeighbors(projet, chemins, M)
        Repo->>Queries: projection sous la borne M
        Queries->>Store: imports sortants, par pages
        Queries->>Store: imports entrants, dans le reste de M
        loop par fichier et par genre, reste de M et page pleine
            Queries->>Store: page de cibles, après la dernière lue
            Queries->>Store: fichiers qui définissent les cibles
        end
        opt reste de M
            Queries->>Store: porteurs de relations structurelles entrantes, une lecture
            Note over Queries,Store: relation écartée si son porteur est dans own_targets avec la même cible
        end
        Queries-->>Repo: chemins voisins par chemin, M arêtes au plus
        Repo-->>Projection: voisinage
        Projection-->>Enricher: voisinage
    end
```

Vue de persistance (entité-relation) — par quelles tables une relation devient-elle une arête ?

```mermaid
erDiagram
    INDEXED_FILES ||--o{ SYMBOLS : definit
    INDEXED_FILES ||--o{ SYMBOL_RELATIONS : porte
    SYMBOL_RELATIONS {
        integer id PK
        text project_id FK
        integer file_id FK
        text kind "IMPORTS, EXTENDS, IMPLEMENTS, CALLS, autres"
        text source_ref "chemin pour IMPORTS, symbole sinon"
        text target_ref "nom qualifié de la cible"
        text source_provider
    }
    SYMBOLS {
        integer id PK
        integer file_id FK
        text kind
        text qualified_name
    }
    INDEXED_FILES {
        integer id PK
        text project_id FK
        text relative_path
    }
```

Le sens sortant lit les relations du fichier par `idx_symbol_relations_file_provider` et les trie par cible, une fois par genre et au fil d'un seul curseur ; le sens entrant lit par `idx_symbol_relations_project_kind_target`. Ces index sont imposés par `INDEXED BY`. Un index déjà trié par genre et par cible est [écarté pour son coût de peuplement](scale-regression-benchmark.md#index-ordonné-par-fichier-et-par-genre-écarté). Les noms que les porteurs définissent eux-mêmes, qui désignent les relations internes, sont lus une fois par requête dans `own_targets`, puis cherchés par index pour chaque relation.

### Écarts et limites (structural-relation-graph)

- Limite : `REFERENCES`, `USES`, `TYPE_DEFINITION` et `DEFINITION_OF` ne créent aucune arête. SCIP ne fournit pas d'appel : un projet enrichi par SCIP seul gagne des arêtes d'implémentation, pas d'appel.
- Limite : sur un index riche en appels, la borne peut se remplir d'appels ; les imports gardent la priorité, l'héritage et l'implémentation n'en ont pas sur les appels.
- Limite : le travail suit le nombre de relations des fichiers demandés, pas seulement la borne d'arêtes. Des appels qui doublonnent tous un import sont lus jusqu'au dernier sans donner d'arête.
- Limite : `explain` nomme le signal de graphe sans dire quel fichier ni quel genre de relation l'a fondé.

## OpenSpec search-quality-reference-corpus

Cette section décrit le corpus de recherche du build, le corpus de requêtes de référence sur le dépôt NEXUS, sa mesure par famille, sa comparaison à un point de départ et la règle de mise à jour de sa référence. Les deux corpus exercent `SearchService` en mono-projet, sans réseau ni fournisseur d'embeddings ; la recherche sémantique a son propre corpus ([semantic-search.md](semantic-search.md#openspec-semantic-search-qualification)).

### Corpus du build

`GoldenSearchCorpusTest` indexe un projet de démonstration écrit par le test : classes Java, pages Markdown, et des fichiers YAML, properties, JSON et des scripts shell courts qui portent les mots des requêtes et concurrencent donc les sources. `core/src/test/resources/corpus/search-golden-queries.tsv` porte une requête par ligne : requête, chemins pertinents, famille.

| Famille | Ce qu'elle garde |
|---|---|
| `anglais` | les douze requêtes d'origine : la réponse attendue reste dans les trois premiers résultats malgré les configurations, et le classement moyen ne recule pas |
| `francais` | une requête accentuée trouve un contenu écrit sans accents ; l'une des requêtes n'a que des mots utiles accentués et perd sa réponse sans le pliage des accents |
| `configuration` | une requête qui vise une configuration ou un script le trouve parmi les sources |

Chaque famille a ses seuils de rappel à 3 et de MRR ; `anglais` garde aussi ses seuils de précision et de nDCG. Ils sont dans l'énumération `Family` du test. Une moyenne sous son seuil échoue en nommant la famille, la métrique, la valeur et le seuil ; une famille inconnue ou à court de requêtes fait échouer le chargement.

Fichiers et requêtes s'écrivent avant la mesure et ne s'ajustent pas à elle. Un seuil est la mesure tronquée à deux décimales, sans autre marge : le classement est déterministe. Il ne s'abaisse pas.

### Corpus de référence

`core/src/test/resources/corpus/repository-reference-queries.tsv` porte une requête par ligne, en trois colonnes séparées par une tabulation : requête, famille, chemins pertinents séparés par `;`. Les chemins sont relatifs à la racine du dépôt, avec le séparateur `/`. Un commentaire nomme l'issue ou la pull request dont chaque requête reprend la demande ; l'en-tête du fichier donne les règles de jugement.

| Famille | Ce qu'elle mesure |
|---|---|
| `identifiant-exact` | retrouver le fichier qui déclare un identifiant |
| `langage-naturel-anglais` | répondre à une demande en anglais |
| `langage-naturel-francais` | répondre à une demande en français |
| `fichier-hors-java-et-markdown` | retrouver un script, un workflow, une migration ou une configuration |
| `contenu-au-dela-de-la-fenetre` | retrouver un passage situé après les 12 000 premiers caractères de son fichier |

La liste est fermée (`RepositoryReferenceCorpus.Family`). `RepositoryReferenceCorpusLoaderTest` contrôle le corpus dans le build par défaut : format, famille connue, huit requêtes au moins par famille, présence et casse exacte de chaque chemin. Un fichier renommé fait échouer ce test avec la requête et l'ancien chemin : corriger la ligne du corpus.

### Mesure

```bash
./mvnw -B -ntp -pl core test -Dtest=RepositoryReferenceCorpusTest -Dnexus.search.quality=true -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true
```

`RepositoryReferenceCorpusTest` indexe l'arbre de travail dans un `NEXUS_HOME` temporaire, exécute chaque requête avec `limit = 20` et calcule précision, rappel, MRR et nDCG à 3 et à 10. Il écrit sous `core/target/search-quality/` :

- `report.tsv` : une ligne par famille, puis l'ensemble ;
- `queries.tsv` : le rang de chaque chemin pertinent, `absent` s'il n'est pas dans les résultats, `non indexé` si le scan l'écarte ;
- `baseline.tsv` : les mêmes valeurs que `report.tsv`, au format de la référence.

Il compare ensuite chaque valeur, arrondie à six décimales, à `core/src/test/resources/corpus/repository-reference-baseline.tsv`, sans tolérance. Une valeur inférieure échoue en nommant la famille, la métrique, la valeur mesurée et la valeur de référence. Les ex æquo et les valeurs supérieures passent.

### Comparer à un point de départ

```bash
bash scripts/compare-search-quality.sh [commit]
```

Le script mesure le point de départ puis la tête, chacun avec son propre code, sur les fichiers et les requêtes du départ. Sans argument, le départ est la base commune avec `origin/main`, ou le premier parent quand `HEAD` est déjà dans `main`. Il pose l'arbre du départ sous `target/quality-start`, le retire à la fin, et donne son chemin à la tête par `-Dnexus.search.quality.start`.

- Une valeur de la tête sous celle du départ échoue, sans tolérance, en nommant la famille, la métrique et les deux valeurs. Les écarts à la référence versionnée s'affichent sans échec.
- Un départ sous sa référence est admis : son test échoue après avoir écrit `baseline.tsv`. Sans ce fichier, le script échoue sans juger la tête.
- La tête doit écrire `comparison.tsv` pendant ce lancement : un test ignoré, que Maven compte comme un succès, fait échouer le script.
- Un arbre du départ effacé à la main garde une entrée Git ; le script retire cette seule entrée.
- `comparison.tsv` donne, pour chaque famille et chaque métrique, le départ, la tête et la référence ; les rapports du départ sont sous `core/target/search-quality/start/`.

`.github/workflows/search-quality.yml` lance ce script sur toute PR vers `main` qui touche la recherche, le classement, l'indexation, les exclusions, la persistance SQLite et ses migrations, la redaction des secrets, l'encodage des chemins, les politiques de limites ou la mesure, et à la demande avec un commit facultatif. Le check n'est pas obligatoire : une baisse voulue le laisse rouge et se justifie dans la PR.

### Vues (search-quality-reference-corpus)

Vue de composants (organigramme à sous-graphes) — quel contrôle garde quoi, et où tourne-t-il ?

```mermaid
flowchart LR
    subgraph build["Build par défaut"]
        golden["GoldenSearchCorpusTest"]
        requetes["search-golden-queries.tsv"]
    end
    subgraph demande["PR de recherche ou lancement manuel"]
        workflow["search-quality.yml"]
        script["compare-search-quality.sh"]
        depart["arbre du point de départ"]
        mesure["RepositoryReferenceCorpusTest<br/>RepositoryReferenceMeasurement"]
        rapport["RepositoryReferenceReport"]
        cible["repository-reference-baseline.tsv"]
    end
    subgraph moteur["Moteur mesuré"]
        recherche["SearchService"]
        classement["DeterministicContextRanker"]
    end
    requetes --> golden
    golden --> recherche
    workflow --> script
    script --> depart
    script --> mesure
    depart -->|fichiers, requêtes et valeurs| mesure
    mesure --> recherche
    mesure --> rapport
    cible --> rapport
    recherche --> classement
```

Vue de séquence (UML) — comment la tête est-elle comparée à son point de départ ?

```mermaid
sequenceDiagram
    actor Dev as Contributeur
    participant S as compare-search-quality.sh
    participant D as Arbre du départ
    participant TD as Mesure, code du départ
    participant TH as Mesure, code de la tête
    Dev->>S: PR de recherche, ou lancement manuel
    S->>D: git worktree add --detach
    S->>TD: mvnw test dans l'arbre du départ
    TD->>D: indexe les fichiers, exécute les requêtes
    TD-->>S: baseline.tsv, écart à la référence toléré
    alt baseline.tsv absent
        S-->>Dev: échec : mesure du départ manquante
    else départ mesuré
        S->>TH: mvnw test dans la tête, départ = D
        TH->>D: indexe les mêmes fichiers, mêmes requêtes
        alt une valeur de tête sous celle du départ
            TH-->>S: famille, métrique, deux valeurs
            S-->>Dev: échec
        else toutes égales ou supérieures
            TH-->>S: comparison.tsv, écarts à la référence affichés
            S-->>Dev: succès
        else comparison.tsv absent
            S-->>Dev: échec : mesure de la tête manquante
        end
    end
```

Vue d'activité (organigramme) — comment un seuil du corpus du build se fixe-t-il ?

```mermaid
flowchart TD
    B["écrire fichiers et requêtes"] --> C["mesurer deux fois : valeurs identiques"]
    C --> D{"requêtes d'origine sous un seuil actuel ?"}
    D -- oui --> E["garder le seuil et consigner la décision à prendre"]
    D -- non --> F["seuil = mesure tronquée, jamais sous l'actuel"]
    F --> I{"une régression simulée échoue ?"}
    I -- non --> J["corriger le contrôle"]
    J --> I
    I -- oui --> K["versionner le seuil"]
```

### Mettre à jour la référence

La mesure s'exécute dans chaque changement qui touche le classement, l'analyse, l'indexation ou `.nexusignore`.

1. Comparer la tête à son point de départ par le script : l'écart est l'effet du code, à contenu égal.
2. Mesurer seule la tête : tout commit déplace légèrement le classement du dépôt vivant, et cette mesure porte aussi l'effet du contenu.
3. Quand des valeurs montent, ou quand une correction du corpus les déplace, copier `core/target/search-quality/baseline.tsv` sur la référence, dans le même changement, et justifier le diff dans la pull request.

Une valeur de référence ne s'abaisse pas pour faire passer une régression, et un jugement de pertinence ne se modifie pas pour améliorer une mesure.

### Écarts et limites

- Les fichiers de configuration et les scripts sont dans l'index : ils répondent à la famille `fichier-hors-java-et-markdown`, et passent devant une page ou une classe quand ils portent les mots d'une requête d'une autre famille.
- `.nexusignore` écarte `core/src/test/resources/corpus/` : indexé, le fichier des requêtes répondrait à ses propres requêtes.
- Les familles en langage naturel citent chaque page qui explique le comportement : avec plus de trois chemins pertinents, le rappel à 3 ne peut pas atteindre 1.
- Les familles autres que `fichier-hors-java-et-markdown` se mesurent sous leur référence, qui n'est pas abaissée : la mesure seule échoue. Un fichier de configuration court passe devant la page ou la classe attendue.
- La mesure porte sur l'arbre de travail : un fichier non suivi et non ignoré par `.gitignore` ou `.nexusignore` y entre. Mesurer sur un arbre propre.
- Une page indexée qui recopie le texte d'une requête du corpus passe devant les fichiers jugés pertinents. Une page courante ou un change en cours désigne une requête par sa famille et son fichier attendu, sans la citer.
- La comparaison à un départ emploie les fichiers, les requêtes et le `.nexusignore` du départ : l'effet d'une PR qui change l'un d'eux ne s'y voit pas. La mesure seule le montre.
- Une montée de dépendance comme Lucene ne déclenche pas le workflow : le lancer à la demande.
- Dans le corpus du build, une configuration courte précède la classe attendue pour deux des douze requêtes d'origine : `config/profile.json` devant `UserProfileController.java`, `config/cache.yml` devant `CacheEvictionJob.java`. La classe reste dans les trois premiers ; le seuil de MRR de `anglais` admet ces deux cas et aucun de plus.
- Le corpus du build est petit : il voit une réponse évincée, pas un déplacement fin du classement.
