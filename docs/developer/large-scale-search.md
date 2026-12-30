# Recherche multi-repository et passage à l'échelle

Les documents `iteration-*` conservent les baselines historiques. Ce fichier décrit le contrat courant après NXA3 + NXA4.

## Portée fédérée

Toutes les surfaces partagent une limite maximale de **100 projets uniques**.

```text
sélecteurs
  ↓
normalisation / déduplication stable
  ↓
FederatedScopePolicy <= 100 uniques
  ↓
résolution + READY
  ↓
SearchService / ContextBuilder par projet
```

La cardinalité est appliquée avant les lookups/readiness afin qu'un scope surdimensionné échoue sans résoudre 101 projets.

## Recherche fédérée

Pour une portée valide :

```text
SearchService(A, localOverfetch)
SearchService(B, localOverfetch)
...
  ↓
tri global déterministe
  ↓
diversification (projectId,path)
  ↓
top-K global
```

Le pool local est borné et la limite publique des résultats est commune à CLI/REST/MCP via `ResultLimitPolicy`.

## Requêtes Lucene à forte cardinalité

`LuceneSearchIndex` analyse les termes uniques de la requête puis s'arrête à :

```text
MAX_ANALYZED_QUERY_TERMS = 128
```

La limite opérationnelle est donc de **128 termes analysés uniques** avant expansion multi-champs. Le `MultiFieldQueryParser` développe ensuite ces termes sur cinq champs ; cette borne conserve une marge sous la limite Lucene par défaut de 1 024 clauses imbriquées, en incluant la coordination externe.

Un test de non-régression utilise une requête de 1 500 termes et vérifie qu'elle ne déclenche pas `TooManyClauses`.

## SQLite et symboles

Les connexions utilisent `temp_store=MEMORY` pour éviter le coût des temporaires
sur disque pendant les insertions avec triggers. Le journal canonique et la
durabilité restent inchangés. La mémoire temporaire native dépend du travail SQL
et n'est pas comptée par le gate de heap Java ; voir [réglages des connexions SQLite](sqlite-write-contention.md#réglages-des-connexions-et-lots-décriture).

Chaque connexion fixe aussi `cache_size` à 64 MiB : les index qui commencent par
`file_id` (V005, V012, V015, V024) reçoivent des clés hors ordre pendant une indexation de
nombreux fichiers et dépassent le cache par défaut de 2 MiB au-delà de quelques
centaines de milliers de lignes. SQLite alloue ces pages à l'usage, hors heap Java ;
voir [réglages des connexions SQLite](sqlite-write-contention.md#réglages-des-connexions-et-lots-décriture).

Les recherches symbole/relation filtrent côté repository avant matérialisation. La recherche de symboles est scopée au projet ciblé (AUD-PRF-09) :

- le préfiltre approché choisit son index selon la part du projet dans la base (AUD-PRF-29). Pour un projet qui possède moins de la moitié des fichiers indexés, il part des fichiers du projet (`UNIQUE (project_id, relative_path)`) puis sonde `idx_symbols_file_fuzzy_prefilter` (V015, première colonne `file_id`) : son plan ne contient aucun parcours de la table ou d'un index des symboles et ne change pas quand la base passe de 25 à 100 projets (`SqliteSymbolSearchScopingTest`). Pour un projet qui en possède au moins la moitié, dont un projet seul dans sa base, il parcourt l'intervalle (premier caractère, longueur) de l'index global `idx_symbols_fuzzy_prefilter` (V017) puis vérifie le projet par la clé du fichier : sonder chacun de ses fichiers coûterait plus. Une requête de deux comptages de fichiers (`PROJECT_FILE_SHARE_SQL`) fait ce choix une fois par recherche. Sur un projet seul de 100 000 fichiers, l'index scopé comptait 2,3 fois et récupérait 5,6 fois plus lentement que l'index global ; mesure et décision dans [le relevé du 2026-11-10](../project/history/recherche-approchee-projet-seul-2026-11-10.md), scénario `singleProjectFuzzy` du [benchmark d'échelle](scale-regression-benchmark.md#recherche-approchée-dun-projet-seul) ;
- les termes d'une requête (jusqu'à 8, plus la requête entière) sont interrogés en lot par `IndexRepository.searchSymbols(projectId, queries, limit)` : au plus une requête SQL par famille (plein texte trigram, préfiltre approché, égalité et préfixe du nom pour une requête entière de moins de trois points de code) quel que soit le nombre de termes. `SymbolSearchStrategy` n'envoie plus au lot un terme de moins de trois points de code ; la requête entière part toujours, même courte, et les termes courts comptent toujours dans le score (AUD-PRF-01). La requête est composée (`UNION ALL`) : chaque terme porte son propre `LIMIT`, donc SQLite s'arrête tôt par terme, et le préfiltre approché choisit par terme, d'après un comptage plafonné à 10 000, le parcours de l'index retenu ci-dessus ou le parcours ordonné de `idx_symbols_qualified_name`. Une fenêtre `ROW_NUMBER` sur tous les candidats a été écartée : à 100 000 symboles dans un projet, elle portait le p95 de la recherche exacte de 40 à 532 ms. Le résultat est identique aux requêtes par terme d'avant V015 ;
- l'index plein texte `symbol_search_fts` est contentless, sans colonne de projet : sa correspondance reste globale et le filtre de projet s'applique par les jointures sur la clé primaire. Une restriction par `rowid IN (symboles du projet)` a été mesurée le 2026-11-07 sur 60 projets et 240 000 symboles : 0,67 à 1,0 s contre 3 à 87 ms pour la correspondance globale, donc non retenue.

V005 impose également :

```text
start_line >= 1
end_line >= start_line
```

## Graphe

Le voisinage est projeté à la demande depuis SQLite, sans cache ni graphe matérialisé ([BE-0087](../architecture/adr/BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md)). Son nombre d'arêtes est borné et le benchmark vérifie son coût à grande échelle ; le travail maximal des relations structurelles est décrit dans [search-ranking.md](search-ranking.md#openspec-structural-relation-graph).

## Contexte fédéré

`FederatedContextService` combine :

- budget final global ;
- budget de travail préparatoire ;
- provenance ;
- fair floor / round-robin / refill ;
- déduplication ;
- sources natives projet-locales.

Le budget de découverte natif de chaque construction est partagé entre instructions, skills, customisations et Git avant le budget final de tokens.

Les limites REST de résultats et de budget contexte fédérés sont alignées sur les politiques centrales ; le REST ne peut pas demander un plafond supérieur au cœur.

## Vecteur de requête unique et échéance globale

Une requête fédérée (recherche ou contexte) crée un `SearchQueryContext` pour toute la requête et le transmet aux stratégies de chaque projet. `SemanticSearchStrategy` y mémorise le vecteur de la requête **redactée** sous une clé qui nomme le fournisseur, le modèle et le texte redacté (AUD-QUA-23) : un autre texte servi par le même contexte déclenche un nouveau calcul. Le fournisseur d'embeddings reçoit au plus un appel `embedQuery`, quel que soit le nombre de projets, et zéro si aucun projet n'a d'index sémantique compatible. Une indisponibilité du fournisseur est mémorisée de la même façon : un seul appel est tenté et chaque projet porte le même diagnostic de dégradation. Le contexte n'est pas conservé entre requêtes.

Une échéance globale (`FederationDeadlinePolicy`, [BE-0081](../architecture/adr/BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md)) est vérifiée avant chaque projet, dans l'ordre du scope, sans parallélisme :

| Paramètre | Valeur |
|---|---|
| `NEXUS_FEDERATION_DEADLINE_SECONDS` | entier de 1 à 600, défaut 60 ; toute autre valeur est refusée |
| Projet commencé | jamais interrompu |
| Délai d'embedding | `min(timeout du fournisseur, temps restant)`, au moins 1 ms |

Les projets non commencés à l'échéance ne sont pas servis et sont nommés, dans l'ordre du scope, par `unservedProjects` (identifiant et nom) : composante des réponses fédérées `FederatedSearch` et `FederatedContext` de la projection publique, donc identique en CLI (clé JSON et ligne « Projets non servis »), REST et MCP. La liste est vide, et les résultats identiques à ceux d'une exécution sans échéance, lorsque tous les projets sont traités à temps. En mode `explain`, le contexte fédéré ajoute une exclusion « projet non servi » par projet concerné. Les tests injectent une horloge (`InstantSource`) et n'affirment rien sur la durée réelle.

## Providers externes et scale

Les providers/importers externes utilisent `ExternalTaskRunner` avec timeout et maximum **8 workers réellement actifs**. Un provider qui ignore l'interruption conserve sa place de capacité jusqu'à sa terminaison réelle.

JDT LS borne en plus son framing à 16 MiB par message, 64 KiB de headers cumulés, 8 KiB par ligne et 256 messages en attente.

## Scale Benchmark courant

`.github/workflows/scale-benchmark.yml` qualifie :

- SQLite jusqu'aux tiers configurés ;
- portefeuille jusqu'à 100 projets ;
- graphe ;
- budget fédéré ;
- découverte native filesystem avec 1 000 skills.

Les rapports sont des preuves du SHA qui les a produits, pas des garanties intemporelles.

## Moteurs externes

Zoekt/OpenGrok/OpenSearch, FTS supplémentaire, vector DB, cache Git persistant ou lifecycle Lucene partagé ne sont introduits qu'après mesure reproductible démontrant un besoin réel.

## OpenSpec federated-search-bounds

Spec : [`openspec/specs/federated-search-bounds/spec.md`](../../openspec/specs/federated-search-bounds/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit les bornes de coût et de temps d'une requête fédérée (recherche et contexte) ; la section « Vecteur de requête unique et échéance globale » plus haut en donne le détail opérationnel.

### Comportement existant vérifié

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Le vecteur de requête est calculé une seule fois par requête fédérée, sur la requête redactée, puis partagé par les `SemanticSearchStrategy` de chaque projet ; un échec n'est pas mémorisé au-delà de la requête. | `core/src/test/java/com/nexus/search/semantic/FederatedQueryVectorTest#federatedSearchEmbedsTheQueryOnceForThreeProjects`, `#federatedSearchTransmitsTheRedactedQueryToTheProvider`, `#sharedComputationRunsOnceAndFailuresAreNotMemoized` |
| [Existant vérifié] | Un fournisseur d'embeddings indisponible n'est appelé qu'une fois et dégrade chaque projet avec le même diagnostic. | `core/src/test/java/com/nexus/search/semantic/FederatedQueryVectorTest#unavailableProviderIsCalledOnceAndDegradesEveryProjectWithTheSameDiagnostic` |
| [Existant vérifié] | La clé du vecteur partagé nomme le fournisseur, le modèle et le texte redacté (`SemanticSearchStrategy.queryVectorKey`) : un même contexte qui sert deux textes calcule deux vecteurs et rend à chaque texte ses propres résultats ; la même requête sur 3 projets n'appelle le fournisseur qu'une fois. | `core/src/test/java/com/nexus/search/semantic/SemanticQueryVectorKeyTest#aContextReusedForTwoQueriesEmbedsEachQueryAndReturnsItsOwnResults`, `#theSameQueryOverThreeProjectsEmbedsOnce`, `#theKeyNamesTheProviderTheModelAndTheRedactedText` |
| [Existant vérifié] | Le délai d'embedding est plafonné par le temps restant de l'échéance globale. | `core/src/test/java/com/nexus/search/semantic/FederatedQueryVectorTest#embeddingDelayIsCappedByTheRemainingGlobalDeadline` |
| [Existant vérifié] | L'échéance globale (`FederationDeadlinePolicy`, variable `NEXUS_FEDERATION_DEADLINE_SECONDS`, 60 s par défaut, bornée entre 1 s et 600 s) est vérifiée avant chaque projet, sans parallélisme ; les projets non commencés sont nommés dans l'ordre du scope. | `core/src/main/java/com/nexus/project/FederationDeadlinePolicy.java`, `core/src/test/java/com/nexus/context/FederatedContextServiceTest#stopsStartingProjectsAtTheGlobalDeadlineAndNamesUnservedProjectsInScopeOrder`, `core/src/test/java/com/nexus/search/FederatedSearchServicePolicyTest#stopsStartingProjectsAtTheGlobalDeadlineAndNamesUnservedProjectsInScopeOrder` |
| [Existant vérifié] | Sans échéance atteinte, aucun diagnostic de projet non servi n'est produit et les résultats sont ceux d'une exécution sans échéance. | `core/src/test/java/com/nexus/context/FederatedContextServiceTest#servesEveryProjectWithoutDiagnosticWhenTheDeadlineIsNotReached`, `core/src/test/java/com/nexus/search/FederatedSearchServicePolicyTest#servesEveryProjectWithoutDiagnosticAndSameHitsWhenTheDeadlineIsNotReached` |
| [Existant vérifié] | La projection publique et la CLI (JSON et texte) portent le même diagnostic de projets non servis, pour la recherche et pour le contexte. | `core/src/test/java/com/nexus/cli/FederatedUnservedProjectsDiagnosticTest#projectionNamesUnservedProjectsInScopeOrderForSearchAndContext`, `#cliJsonCarriesTheSameDiagnosticAsTheProjection`, `#cliTextNamesUnservedProjectsOnlyWhenThereAreSome` |

### Vues

Vue UML séquence — Dans quel ordre une requête fédérée calcule-t-elle le vecteur, vérifie-t-elle l'échéance et nomme-t-elle les projets non servis ? (existant)

```mermaid
sequenceDiagram
    participant F as Service fédéré
    participant E as EmbeddingProvider
    participant P as Projet du scope
    F->>E: embedQuery(requête redactée), une seule fois
    loop projets dans l'ordre du scope
        F->>F: échéance atteinte ?
        alt échéance non atteinte
            F->>P: recherche ou contexte avec le vecteur partagé
        else échéance atteinte
            F->>F: projet ajouté au diagnostic des non servis
        end
    end
```

Exigences : `federated-search-bounds › Le vecteur de requête est calculé une fois par requête fédérée`, `federated-search-bounds › La fédération respecte une échéance globale`, `federated-search-bounds › Les projets non servis sont nommés`, `federated-search-bounds › Un vecteur de requête partagé n'est réutilisé que pour la même requête`.

### Écarts et limites

- [Écart] 1 — Le scénario « Parité des interfaces » est vérifié sur la projection publique et sur la CLI ; aucun test dédié ne sert la même requête interrompue par REST et par MCP, qui consomment la même projection.
- Limite : les tests d'échéance simulent l'horloge ; aucun test ne mesure une durée réelle.

### Propositions et questions ouvertes

- [Proposition] Ajouter un test de parité qui sert la même requête interrompue par REST et MCP et compare le diagnostic à celui de la CLI.
- Questions : aucune.

## OpenSpec symbol-search-scoping

Spec : [`openspec/specs/symbol-search-scoping/spec.md`](../../openspec/specs/symbol-search-scoping/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit le périmètre de travail de la recherche de symboles SQLite (`SqliteSymbolSearch`) ; la section « SQLite et symboles » plus haut en donne les mesures.

### Comportement existant vérifié

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | La migration `V015` crée un index de préfiltre approché dont la première colonne est `file_id` : le projet fournit ses fichiers, puis chaque fichier est sondé dans l'index. La migration `V017` recrée l'index global (premier caractère, longueur) à côté. | `core/src/main/resources/db/migration/V015__index_symbols_by_file_for_fuzzy_search.sql` ; `core/src/main/resources/db/migration/V017__index_symbols_for_dominant_project_fuzzy_search.sql` |
| [Existant vérifié] | Le préfiltre force l'index global quand le projet possède au moins la moitié des fichiers indexés (seuil exact compris, un fichier de moins exclu), l'index scopé sinon ; un projet seul parcourt l'intervalle de l'index global sans parcours complet des symboles, avec des résultats identiques aux requêtes par terme. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteSymbolSearchScopingTest#theGlobalPrefilterIsChosenFromHalfOfTheIndexedFilesAndNotBelow`, `#aProjectAloneInItsBaseUsesTheGlobalPrefilterRangeWithoutAnyFullSymbolScan`, `#aProjectAmongManyKeepsTheFileScopedPrefilter`, `#globalPrefilterResultsAreIdenticalToThePerTermQueriesForAProjectAloneInItsBase` |
| [Existant vérifié] | Le benchmark d'échelle mesure la recherche approchée d'un projet seul (`singleProjectFuzzy` : 100 000 fichiers en `full`, 20 000 en `ci`) avec l'index scopé et sur le schéma d'avant V015. | `core/src/test/java/com/nexus/benchmark/ScaleRegressionBenchmarkTest.java` ; [relevé du 2026-11-10](../project/history/recherche-approchee-projet-seul-2026-11-10.md) |
| [Existant vérifié] | Le plan `EXPLAIN QUERY PLAN` du préfiltre approché utilise l'index scopé et ne contient aucun parcours complet des symboles sur une base de 25 et de 100 projets. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteSymbolSearchScopingTest#fuzzyPrefilterPlanUsesTheFileScopedIndexWithoutAnyFullSymbolScanAt25And100Projects` |
| [Existant vérifié] | Les termes sont interrogés en lot par une requête composée dont chaque bras porte son `LIMIT` ; le nombre de requêtes SQL ne dépend pas du nombre de termes, et la borne de lot est `MAX_QUERIES_PER_BATCH` (16). | `core/src/test/java/com/nexus/persistence/sqlite/SqliteSymbolSearchScopingTest#numberOfSqlStatementsDoesNotGrowWithTheNumberOfTerms`, `#rejectsMoreQueriesThanTheBatchBoundAndAcceptsExactlyTheBound` |
| [Existant vérifié] | Les symboles rendus par le lot et leur ordre sont identiques à ceux des requêtes par terme d'avant `V015`, pour les requêtes d'au moins trois points de code. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteSymbolSearchScopingTest#batchedResultsAreIdenticalToThePerTermQueriesOfBeforeV015` |
| [Existant vérifié] | `SymbolSearchStrategy` n'ajoute pas au lot un terme de moins de trois points de code (`MIN_STORE_TERM_CODE_POINTS`) mais envoie toujours la requête entière en tête ; un terme court compte toujours dans le score. | `core/src/test/java/com/nexus/search/SymbolSearchStrategyShortTermTest` |
| [Existant vérifié] | Une requête entière de moins de trois points de code ne cherche que l'égalité puis le préfixe strict du nom en minuscules (`LIKE` retiré) : le caractère `%` ou `_` y est littéral, `getId` n'est plus rendu pour `id`, le rendu est `Id` puis `idle`, et un projet voisin n'est pas touché. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteSymbolSearchScopingTest#shortQueryReturnsTheEqualityThenThePrefixAndNoSubstring`, `#shortQueryTreatsLikeWildcardsAsLiteralCharacters`, `#shortQueryDoesNotReturnTheSymbolsOfANeighbourProject`, `#prefixUpperBoundIsTheSmallestStringAboveEveryStringWithThePrefix` |
| [Existant vérifié] | Le plan `EXPLAIN QUERY PLAN` du bras court contraint `LOWER(name)` par `idx_symbols_lower_name` (projet qui possède au moins la moitié des fichiers) ou `idx_symbols_file_lower_name` (sinon), sans parcours des symboles contraint seulement par `file_id` ; le bras ordonné suit `idx_symbols_qualified_name` sans tri temporaire. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteSymbolSearchScopingTest#shortQueryPlansConstrainTheLowerCaseNameByAnIndexWithoutAnyFullSymbolScan`, `#shortQueryOrderedArmWalksTheQualifiedNameIndexAndFiltersTheLowerCaseName` |
| [Existant vérifié] | Au-delà de 10 000 candidats par bras (comptage plafonné à 10 001), la requête courte passe au parcours ordonné de `idx_symbols_qualified_name`, qui s'arrête à la limite ; l'ordre est celui du bras trié. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteSymbolSearchScopingTest#shortQueryBeyondTheCandidateThresholdKeepsTheOrderAndStopsAtTheLimit` |
| [Existant vérifié] | Les usages d'une requête de moins de trois points de code se cherchent par nom exact : les symboles de ce nom, par un des deux index de V024 choisi comme ci-dessus, puis les relations dont ils sont la source ou la cible, par `idx_symbol_relations_source` et `idx_symbol_relations_target`. Ordre et limite sont ceux des requêtes plus longues. `CROSS JOIN` fixe l'ordre de lecture : sans lui, SQLite parcourt les relations du projet. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteIndexedSubstringSearchTest#shortUsageQueryReturnsOnlyTheRelationsOfTheSymbolOfThatName`, `#shortUsageQueryPlansSeekTheNameThenTheSourceAndTheTarget` |
| [Existant vérifié] | La migration `V024` crée `idx_symbols_lower_name` et `idx_symbols_file_lower_name` sans invalider aucun dérivé ; le benchmark d'échelle mesure `symbolShort` à chaque palier sous un budget. | `core/src/test/java/com/nexus/persistence/sqlite/SchemaMigratorLowerNameIndexUpgradeTest` ; `core/src/test/java/com/nexus/benchmark/ScaleRegressionBenchmarkTest.java` ; [scale-regression-benchmark.md](scale-regression-benchmark.md#recherche-courte-symbolshort) |

### Vues

Vue organigramme de composants (non UML, lecture C4 simplifiée) — Comment une requête de symboles restreint-elle son travail au projet ciblé ? (existant)

```mermaid
flowchart LR
    Q["Termes de la requête (16 au plus)"] --> L["Requête composée, un bras par terme"]
    L --> P{"Le projet possède-t-il au moins la moitié des fichiers ?"}
    P -- non --> F["Fichiers du projet (UNIQUE project_id, relative_path)"]
    F --> I["idx_symbols_file_fuzzy_prefilter (file_id en tête)"]
    P -- oui --> G["idx_symbols_fuzzy_prefilter (premier caractère, longueur)"]
    G --> K["Projet vérifié par la clé du fichier"]
    I --> R["Symboles triés, LIMIT par terme"]
    K --> R
```

Vue organigramme de composants (non UML, lecture C4 simplifiée) — Comment une requête courte est-elle servie sans chercher de sous-chaîne ? (AUD-PRF-01)

```mermaid
flowchart LR
    S["Requête et termes de SymbolSearchStrategy"] --> T{"Terme de moins de 3 points de code ?"}
    T -- oui --> N["Non envoyé au lot, compte dans le score"]
    T -- non --> B["Envoyé au lot"]
    S --> W["Requête entière, toujours envoyée"]
    W --> C{"Moins de 3 points de code ?"}
    C -- non --> F["Plein texte trigram et préfiltre approché"]
    C -- oui --> E["Bras égalité : LOWER(name) = ?"]
    C -- oui --> X["Bras préfixe : LOWER(name) > ? et < borne haute"]
    E --> H{"Projet : au moins la moitié des fichiers ?"}
    X --> H
    H -- oui --> G["idx_symbols_lower_name"]
    H -- non --> I["idx_symbols_file_lower_name (file_id, LOWER(name))"]
    G --> K["Plus de 10 000 candidats : parcours ordonné de idx_symbols_qualified_name, arrêt à la limite"]
    I --> K
    K --> R["Fusion triée : rang, nom qualifié, chemin, ligne, fournisseur"]
```

Vue de séquence (UML) — comment les usages d'un nom court sont-ils trouvés ?

```mermaid
sequenceDiagram
    participant Queries as SqliteRelationQueries
    participant Db as SQLite
    Queries->>Db: moins de 3 points de code : symboles du nom exact, par index
    Db->>Db: relations par source, puis par cible
    Db-->>Queries: relations triées, jusqu'à la limite
```

Exigences : `symbol-search-scoping › La recherche de symboles est scopée projet avant le tri`, `symbol-search-scoping › Les termes d'une requête sont interrogés en lot`, `symbol-search-scoping › La recherche approchée d'un projet seul est mesurée`, `symbol-search-scoping › Les termes courts d'une requête ne déclenchent pas de recherche par sous-chaîne`, `symbol-search-scoping › Une requête entière courte ne cherche que l'égalité et le préfixe du nom`, `symbol-search-scoping › La recherche courte est mesurée sous budget`, `symbol-search-scoping › Les usages d'un symbole de moins de trois caractères se cherchent par nom exact`, `symbol-search-scoping › La recherche courte d'usages est mesurée sous budget`.

### Écarts et limites

- Limite : la mesure de latence à 100 000 symboles relève du benchmark de scale (`docs/developer/scale-regression-benchmark.md`), pas de ces tests.
- Limite : le seuil de la moitié des fichiers vient du cas mesuré (projet seul) ; une base partagée par deux gros projets de taille voisine n'a pas été mesurée.
- [Écart] Une requête courte de symboles ne trouve plus une sous-chaîne au milieu du nom (`getId` pour `id`) ou du nom qualifié, comme l'audit l'a demandé. Le scénario « Résultats inchangés » du lot ne vaut que pour trois points de code ou plus ; l'oracle de `SqliteSymbolSearchScopingTest` applique « égalité puis préfixe » aux autres.
- Limite : les usages d'un ou deux caractères ne rendent ni les relations vers un membre du type (`demo.Id#value()`), ni une sous-chaîne au milieu d'un nom, ni un nom externe au projet. Chercher un nom plus long ou qualifié (`demo.Id`) les trouve.
- Limite : leur coût suit le nombre d'homonymes et de relations du symbole et, pour un projet minoritaire dans la base, le nombre de ses fichiers. Le budget ne mesure qu'un symbole peu utilisé (21 relations).
- Limite : `LOWER()` de SQLite ne met en minuscules que l'ASCII ; un nom à majuscule non ASCII (`Éa`) n'est pas trouvé par la requête `éa`, comme avec l'ancien bras `LIKE`.
- Limite : une requête courte dont tous les points de code valent U+10FFFF n'a pas de borne haute de préfixe : seule l'égalité est cherchée, sans les noms qui commencent par cette séquence (`SqliteSymbolSearchScopingTest#shortQueryWithNonBmpAndReplacementCharactersReturnsTheEqualityAndThePrefixWithoutError`). Les points de code hors plan de base et U+FFFD donnent la borne attendue.
- Limite : aucune mesure ne couvre plusieurs gros projets. Au-delà de 10 000 candidats, le bras ordonné parcourt l'index global `idx_symbols_qualified_name` puis filtre par projet : le coût d'une requête courte d'un projet minoritaire n'y est pas borné par sa taille. Les deux index de `V024` ont un [coût de peuplement et de taille](scale-regression-benchmark.md#coût-de-peuplement-des-index-de-v024) ; l'index global seul coûterait moins mais ferait dépendre la requête courte d'un projet minoritaire des autres projets.

### Propositions et questions ouvertes

- Questions : aucune.

## OpenSpec query-path-performance

Spec : [`openspec/specs/query-path-performance/spec.md`](../../openspec/specs/query-path-performance/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit les coûts admis sur trois chemins de requête et d'import. Les sorties sont identiques à celles des implémentations de référence.

### Comportement existant vérifié (query-path-performance)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | `BudgetedContextSelector.truncate` cherche le nombre de lignes conservées par dichotomie ; le résultat est identique à la boucle ligne à ligne de référence, y compris pour l'Unicode hors BMP et les fins de ligne CRLF et CR. | `core/src/test/java/com/nexus/context/BudgetedContextSelectorTruncationTest.java#dichotomyMatchesTheLinearReferenceOnUnicodeMultilineFragments` |
| [Existant vérifié] | Un fragment de 4 096 lignes demande au plus log2(n) + 2 estimations ; `TokenEstimator` documente l'exigence de croissance avec le préfixe. | `core/src/test/java/com/nexus/context/BudgetedContextSelectorTruncationTest.java#largeFragmentUsesALogarithmicNumberOfEstimations` |
| [Existant vérifié] | Le voisinage sortant de `SqliteGraphQueries` est paginé par la clé `(source_ref, target_ref)`, sans `OFFSET` ; la concaténation des pages égale le parcours complet ordonné. | `core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#keysetPagesConcatenateToTheFullOrderedOutgoingScan` |
| [Existant vérifié] | `RepositoryPath.fromProvider` refuse une lettre de lecteur par comparaison de caractères ; `RepositoryGlobMatcher` garde au plus 256 motifs compilés dans un cache LRU. | `core/src/test/java/com/nexus/context/source/instruction/RepositoryGlobMatcherTest.java#cacheNeverExceedsItsBoundAndEvictsTheLeastRecentlyUsedGlob` |

### Coût de la redaction d'un contexte

`ContextRedactionCostBenchmarkTest` construit deux fois chaque contexte dans un processus durable, puis rejoue la redaction des mêmes textes. La redaction est le premier poste de la matérialisation, environ 80 à 90 % de sa durée, et le second passage la refait en entier ([relevé provisoire du 2026-12-30](../project/history/usages-courts-et-redaction-de-contexte-2026-12-30.md)).

[Proposition] Essayer un cache borné du texte redigé dans un change séparé, avec son ADR, et le garder seulement si le second passage gagne plus que la dispersion. Aucun cache n'existe aujourd'hui.

Exigence : `query-path-performance › Le coût de la redaction d'un contexte est mesuré`.

### Écarts et limites (query-path-performance)

- L'index `(project_id, kind, source_ref)` ne contient pas `target_ref` : chaque page relit les entrées d'index des chemins demandés. BE-0087 fixe la condition de réexamen d'un index couvrant.
