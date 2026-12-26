# Design

**Profil :** complet (changement architectural).

## Contexte

Les références `chemin:ligne` de cette section décrivent le point de départ du change, `2fbf4424`.

- [Existant vérifié] `GraphCandidateEnricher` part des candidats directs, demande le voisinage de leurs chemins à `GraphNeighborhoodProjection`, attribue `seedScore × 0,65` au premier saut et `× 0,35` au second (`core/src/main/java/com/nexus/ranking/graph/GraphCandidateEnricher.java:24-25`, `:50-89`). Il ne connaît que des chemins de fichiers.
- [Existant vérifié] `GraphNeighborhoodProjection.neighbors` délègue à `IndexRepository.findGraphNeighbors(projectId, chemins, MAX_NEIGHBOR_EDGES)` (`core/src/main/java/com/nexus/ranking/graph/GraphNeighborhoodProjection.java:34`).
- [Existant vérifié] Sens sortant : `OUTGOING_GRAPH_SQL` sélectionne les couples `(source_ref, target_ref)` des relations `IMPORTS` dont `source_ref` est un chemin demandé, par pages reprises après le dernier couple lu ; `TARGET_TYPE_OWNERS_SQL` résout chaque `target_ref` vers le fichier qui définit ce type (`core/src/main/java/com/nexus/persistence/sqlite/SqliteGraphQueries.java:31-57`).
- [Existant vérifié] Sens entrant : `INCOMING_GRAPH_SQL` part des types définis dans les chemins demandés et cherche les relations `IMPORTS` dont `target_ref` est ce type ou l'un de ses membres, par l'index `idx_symbol_relations_project_kind_target` (`SqliteGraphQueries.java:61-94`).
- [Existant vérifié] `symbol_relations` porte `project_id`, `file_id`, `kind`, `source_ref`, `target_ref`, `confidence`, `source_provider` (`core/src/main/resources/db/migration/V001__initial_schema.sql:66-77`). Pour une relation `IMPORTS` de l'analyseur embarqué, `source_ref` est le chemin relatif du fichier (`core/src/main/java/com/nexus/index/java/JavaParserLanguageAnalyzer.java:123-129`) ; pour les relations JDT, c'est le nom qualifié d'un symbole, et le fichier porteur est le premier argument d'`addRelation` (`core/src/main/java/com/nexus/index/jdt/JdtRelationCollector.java:49-54`, `:71-76`, `:144-149`).
- [Existant vérifié] `SqliteGraphQueryPlanTest` vérifie les plans des requêtes existantes ; `SqliteGraphNeighborhoodProjectionTest` la borne, les imports non résolus, la pagination et le déterminisme (BE-0087, « Compliance and Enforcement »).
- [Existant vérifié] L'analyse Java refuse un fichier au-delà de la borne de relations par fichier (`JavaParserLanguageAnalyzer.java:118-122`).

## Objectifs / Hors objectifs

**Objectifs :**
- Utiliser les relations déjà stockées (`structural-relation-graph › Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers`).
- Garder la borne, le déterminisme et les plans indexés (`› La borne d'arêtes du voisinage est commune à tous les genres`, `› Le voisinage structurel est lu par index, sans parcours complet`).
- Donner l'héritage aux projets sans fournisseur externe (`› L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté`).

**Hors objectifs :**
- Modifier `GraphCandidateEnricher`, les facteurs de saut ou le poids du signal.
- Pondérer différemment les genres de relation.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Quelle partie change, et laquelle reste identique ? | Recherche et classement, Persistance, Projets et indexation | `structural-relation-graph › Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers` | `docs/developer/search-ranking.md#openspec-structural-relation-graph` |
| Séquence nominale et erreurs | UML | Dans quel ordre les arêtes sont-elles projetées sous la borne ? | Recherche et classement, Persistance | `› La borne d'arêtes du voisinage est commune à tous les genres`, `› Une relation non résolue ne crée pas d'arête et ne consomme pas la borne` | `docs/developer/search-ranking.md#openspec-structural-relation-graph` |
| Domaine | UML | Non applicable : aucun record ni port ne change ; `IndexRepository.findGraphNeighbors` garde sa signature et rend toujours des chemins voisins par chemin. | | | |
| États | UML | Non applicable : aucun cycle de vie n'est modifié. | | | |
| Persistance | entité-relation | Par quelles tables une relation structurelle devient-elle une arête entre deux fichiers ? | Persistance | `› Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers`, `› Le voisinage structurel est lu par index, sans parcours complet` | arc42 §5.4 et `docs/developer/search-ranking.md` |
| Packages | organigramme | Non applicable : les requêtes restent dans `persistence.sqlite`, l'émission dans `index.java` ; aucune arête de package n'est ajoutée. | | | |
| Activité | organigramme | Quand l'analyseur Java enregistre-t-il un supertype ? | Projets et indexation | `› L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté` | `docs/developer/code-intelligence.md` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus ni port ne change. | | | |
| Contexte externe | C4 | Non applicable : JDT LS et SCIP gardent leur contrat ; leurs relations sont déjà importées. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph classement["Recherche et classement"]
        enricher["GraphCandidateEnricher (inchangé)"]
        projection["GraphNeighborhoodProjection (inchangé)"]
    end
    subgraph persistance["Persistance"]
        port["IndexRepository.findGraphNeighbors (signature inchangée)"]
        queries["SqliteGraphQueries (requêtes structurelles ajoutées)"]
    end
    subgraph indexation["Projets et indexation"]
        javaparser["JavaParserLanguageAnalyzer (émet EXTENDS et IMPLEMENTS)"]
        jdt["JDT LS et SCIP (inchangés)"]
    end
    enricher --> projection
    projection --> port
    port --> queries
    javaparser -.->|relations nouvelles| queries
    jdt -->|relations déjà stockées| queries
```

Trait plein : existant ; pointillé : ajouté. Le changement est contenu dans `SqliteGraphQueries` et `JavaParserLanguageAnalyzer`.

## Modèle de domaine et invariants

- [Décision] Fichier porteur d'une relation structurelle : le fichier désigné par `file_id`, et non `source_ref`. Pour `IMPORTS`, la requête existante sur `source_ref` est conservée telle quelle.
- [Décision] Cible : le fichier qui définit un symbole, de n'importe quel genre, dont le nom qualifié est `target_ref`. JDT LS et SCIP rendent aussi des `IMPLEMENTS` entre méthodes : les limiter aux types contredirait l'exigence, qui relie le porteur au fichier qui définit la cible. Pour `CALLS`, à défaut de symbole, le type dont `target_ref` est un membre ; le séparateur est `.`, comme pour les imports, ou `#`, employé par JDT LS et l'analyseur embarqué.
- [Décision] Une relation dont le porteur définit lui-même la cible est interne : elle est écartée dans la requête, avant la pagination et la résolution. Sans cela, un homonyme dans un autre module créerait une arête fausse.
- [Décision] Genres du graphe : `IMPORTS`, `EXTENDS`, `IMPLEMENTS`, `CALLS`. Liste fermée, portée par une constante unique, `SqliteGraphQueries.GRAPH_RELATION_KINDS` (mainteneur, 25/12/2026). `USES`, `TYPE_DEFINITION` et `DEFINITION_OF` n'y entrent pas.
- Invariants : une arête relie deux fichiers distincts du même projet ; un couple de fichiers ne compte qu'une fois quel que soit le nombre de relations qui le fondent ; ordre de service `IMPORTS` sortant, `IMPORTS` entrant, puis structurel sortant, puis structurel entrant. Les imports sortants sont triés par chemin source puis cible ; les relations structurelles sortantes par chemin source, genre (`EXTENDS`, `IMPLEMENTS`, `CALLS`) puis cible ; les sens entrants par chemin source puis chemin voisin.

## Traitements et interactions

### Séquence (UML)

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
        opt reste de M > 0
            Queries->>Store: relations structurelles sortantes, par fichier, genre et page
            Queries->>Store: propriétaires des cibles
            Queries->>Store: relations structurelles entrantes, en une lecture
        end
        Queries-->>Repo: chemins voisins par chemin, M arêtes au plus
        Repo-->>Projection: voisinage
        Projection-->>Enricher: voisinage
    end
```

Une cible sans propriétaire dans le projet est écartée sans consommer `M`, comme un import externe aujourd'hui.

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["supertype déclaré par extends ou implements"] --> S{"son premier segment nomme un type déclaré autour, dans le fichier ?"}
    S -- oui --> N["aucune relation"]
    S -- non --> C{"un import explicite finit par ce segment ?"}
    C -- oui --> R2["relation vers le nom importé"]
    C -- non --> B{"nom qualifié écrit en toutes lettres ?"}
    B -- oui --> R["relation vers ce nom"]
    B -- non --> D{"le fichier a un import à la demande ?"}
    D -- oui --> N
    D -- non --> E["relation vers package du fichier + nom"]
    R --> F{"référence et bornes par fichier respectées ?"}
    R2 --> F
    E --> F
    F -- oui --> G["relation enregistrée, portée par le fichier"]
    F -- non --> H["supertype omis, diagnostic"]
```

- [Décision] Un type membre d'un corps englobant (classe, corps de classe anonyme, constante d'énumération), ou local au bloc ou au `switch` englobant, masque les imports et le package : le nom ne désigne pas un type du package, aucune relation n'est enregistrée. Un `Base` imbriqué ne crée donc pas de lien vers un `Base` homonyme du package.
- [Décision] Un nom à plusieurs segments est écrit en toutes lettres quand le premier ne commence pas par une majuscule ; sinon, c'est un type membre (`Map.Entry`), résolu par son premier segment.
- [Décision] Un import statique à la demande compte comme import à la demande : il peut importer des types membres.

Adaptation : un organigramme tient lieu de diagramme d'activité UML. Une cible ainsi nommée mais absente du projet (par exemple une classe de `java.lang`) ne crée aucune arête à la projection.

## États et transitions

Non applicable : aucun état nouveau.

## Contrats d'interface

- [Décision] Port `IndexRepository.findGraphNeighbors` inchangé. Ports examinés : `IndexRepository`, `LanguageAnalyzer`.
- [Décision] Aucune clé de sortie nouvelle ; la raison `explain` existante « proximité dans le graphe » est conservée.
- [Proposition] Détailler la raison (fichier source du lien, genre de relation) demanderait que le voisinage rende les genres : hors de ce change, à ouvrir si le corpus de référence montre que l'explication manque.

## Persistance et intégrité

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

Tables, colonnes et index existants. Arête structurelle sortante : `SYMBOL_RELATIONS.file_id` → `INDEXED_FILES` (porteur) et `target_ref` = `SYMBOLS.qualified_name` → `INDEXED_FILES` (cible). Arête entrante : symboles définis dans le chemin demandé → relations dont `target_ref` les désigne → fichier porteur.

### Plans et décision (tâche 1.1)

- [Décision] Aucune migration : les index existants servent les requêtes. Un index `symbol_relations(file_id, kind, target_ref)` éviterait le tri du sens sortant, mais dépasse les plafonds de peuplement du « Scale Benchmark », ajouté à celui de `V012` comme à sa place ; mesures dans `docs/developer/scale-regression-benchmark.md` (« Index ordonné par fichier et par genre, écarté »).

| Requête | Accès à `symbol_relations` | Autres accès |
|---|---|---|
| `STRUCTURAL_OUTGOING_SQL`, par fichier et par genre | `SEARCH r USING INDEX idx_symbol_relations_file_provider (file_id=?)` (`V012`), puis filtre sur le genre et tri par cible | `indexed_files` par son index unique `(project_id, relative_path)` ; symboles du fichier par `file_id`, lus une fois, pour écarter une relation interne |
| `STRUCTURAL_INCOMING_SQL`, égalité | `SEARCH r USING INDEX idx_symbol_relations_project_kind_target (project_id=? AND kind=? AND target_ref=?)` (`V003`) | symboles des chemins demandés par `file_id` ; porteur par clé primaire ; définitions des cibles par `idx_symbols_qualified_name`, lues une fois |
| `STRUCTURAL_INCOMING_SQL`, préfixes `.` et `#` | même index, `(project_id=? AND kind=? AND target_ref>? AND target_ref<?)` | idem |
| `TARGET_SYMBOL_OWNERS_SQL` | aucun | `idx_symbols_qualified_name (qualified_name=?)` |

- Deux formes sont écartées, car leurs coûts se multiplient. Une recherche corrélée de la définition interne relit toutes les définitions homonymes pour chaque relation. Une requête relancée pour chaque page relit et trie à chaque fois toutes les relations du fichier. Mesure de ces formes en pas de la machine SQLite : quand relations et définitions homonymes doublent, le travail est multiplié par 3,9 dans les deux sens ; quand doublent les appels qui répètent un import, par 4,0.
- Sens sortant : une seule lecture par fichier et par genre, au fil d'un curseur ; les cibles sont résolues par pages de `OUTGOING_SCAN_PAGE_SIZE`. Le travail maximal est une lecture des relations du fichier pour chacun des trois genres, le tri de celles de ce genre, une lecture des symboles du fichier et une résolution des cibles distinctes par page. Rien n'est tronqué avant la borne d'arêtes.
- Sens entrant : une seule lecture, limitée à `M` porteurs. Les arêtes déjà projetées sont au plus `M` : il n'y a pas de page suivante, donc pas de page qui rétrécit. Le travail suit le nombre de relations qui visent les symboles des fichiers demandés.
- [Décision] Pas d'index sur `symbols`. Les noms que les porteurs définissent eux-mêmes sont lus une fois par requête, par une sous-requête non corrélée : au sens sortant, les symboles du fichier ; au sens entrant, les définitions des cibles atteintes, par `idx_symbols_qualified_name`, conservé. Le travail reste une somme. Un index `(qualified_name, file_id)` rendrait `idx_symbols_qualified_name` redondant, ce que `SqliteGraphQueryPlanTest#noIndexIsAStrictPrefixOfAnotherIndexOfTheSameTable` refuse, alors que `SqliteSymbolSearch` le nomme. L'ordre inverse, essayé, borne le même travail mais alourdit chaque écriture de symbole (voir « Coût de peuplement »).
- Preuve : `SqliteGraphQueryPlanTest#structuralPlansSeekRelationsByFileAndByTarget`, sur trois projets, tous les genres et des statistiques `ANALYZE` ; travail borné par `SqliteGraphNeighborhoodProjectionTest#theWorkStaysProportionalWithManyHomonyms` et `#callsThatRepeatAnImportAreReadOnce`, qui comptent les pas de la machine SQLite et non une durée.

### Relations d'un même fait par plusieurs fournisseurs (tâche 2.3)

`IndexWriteSession` ne déduplique pas : `SqliteFileWriter` supprime puis réécrit les relations `javaparser` du fichier, `SqliteProviderWriter` celles du fournisseur externe. La clé d'un fait comprend donc `source_provider`. Un supertype fourni aussi par JDT LS donne deux lignes de provenance distincte, que `find_usages` rend toutes deux, comme pour deux fournisseurs externes ; aucune n'est répétée par une réindexation. Limite et ordre (`kind`, source, cible, fournisseur) sont inchangés : les lignes `EXTENDS` et `IMPLEMENTS` passent avant `IMPORTS` et peuvent occuper des places d'un résultat limité. Le graphe n'en tire qu'une arête.

## Transactions, concurrence et idempotence

Lectures seules sur une connexion, sous le verrou partagé de lecture existant ; aucune écriture. L'émission de relations par l'analyseur suit la session d'écriture existante.

## Sécurité et isolation

- [Décision] Les chemins demandés et les noms qualifiés sont passés en paramètres liés (`json_each`), comme les requêtes existantes ; aucune concaténation SQL.
- [Décision] Aucune lecture de fichier : la projection ne lit que SQLite.

## Erreurs et reprise

- [Décision du pilote, 26/12/2026] Un supertype ne fait pas échouer l'indexation d'un projet que ses imports laissent passer. Trop d'imports restent un refus. Les supertypes, eux, s'arrêtent à la borne de relations par fichier (10 000, imports compris) ; une référence trop longue pour `SymbolRelation` est omise seule.
- [Décision] Volume cumulé des supertypes : 1 048 576 caractères par fichier (`AnalysisLimits.DEFAULT_MAX_SUPERTYPE_CHARACTERS_PER_FILE`), sources et cibles comprises. Un import de 16 000 caractères repris par 10 000 supertypes donnerait sinon 160 millions de caractères. Aucune limite existante ne convient : celle de 64 MiB porte sur un snapshot entier.
- [Décision] Canal : `AnalysisResult.diagnostics`, repris par le rapport d'indexation sous la forme `INDEX_SUPERTYPE_LIMIT: héritage incomplet : <chemin relatif> (<raison>)`. Le nom du supertype n'y figure pas.
- Une source trop longue ne se rencontre pas seule : le symbole du même nom qualifié est refusé avant elle, comportement antérieur au change.

## Observabilité

Inchangée. Les métriques de candidats et de signaux du mode `explain` montrent le signal de graphe quand il contribue.

## Performance et mesure

- [Décision] Les requêtes structurelles ne s'exécutent que s'il reste de la borne après les imports, et sont paginées par clé.
- Coût sur un index riche en relations JDT (`CALLS` nombreux) : mesuré sur le poste avec le volet graphe du « Scale Benchmark », avant et après en mesures alternées (tâche 4.2). Aucun budget n'est modifié par ce design.
- Mesure de qualité : corpus de référence avant et après, avec les relations de l'analyseur embarqué. JDT LS n'a pas été lancé : l'effet des `CALLS` sur le classement du dépôt n'est pas mesuré.

### Mesure du corpus de référence (25/12/2026, même poste)

Point de départ `2fbf4424`, puis code et tests du change : les huit valeurs de chaque famille sont identiques à six décimales.

| Famille | precision@3 | rappel@3 | mrr@3 | ndcg@3 | precision@10 | rappel@10 | mrr@10 | ndcg@10 |
|---|---|---|---|---|---|---|---|---|
| identifiant-exact | 0,400000 | 1,000000 | 0,950000 | 0,963093 | 0,120000 | 1,000000 | 0,950000 | 0,963093 |
| langage-naturel-anglais | 0,233333 | 0,175000 | 0,600000 | 0,311175 | 0,130000 | 0,333333 | 0,637500 | 0,339707 |
| langage-naturel-francais | 0,366667 | 0,330238 | 0,633333 | 0,437851 | 0,210000 | 0,598810 | 0,683333 | 0,518138 |
| fichier-hors-java-et-markdown | 0,033333 | 0,100000 | 0,050000 | 0,063093 | 0,010000 | 0,100000 | 0,050000 | 0,063093 |
| contenu-au-dela-de-la-fenetre | 0,166667 | 0,325000 | 0,250000 | 0,242456 | 0,090000 | 0,533333 | 0,298611 | 0,317165 |
| ensemble | 0,240000 | 0,386048 | 0,496667 | 0,403534 | 0,112000 | 0,513095 | 0,523889 | 0,440239 |

- Un seul rang change dans `queries.tsv` : pour une requête de `fichier-hors-java-et-markdown`, `V005__enforce_symbol_range_constraints.sql` passe du rang 11 au rang 12, au-delà de la fenêtre mesurée.
- `mrr@10` et `ndcg@10` de `contenu-au-dela-de-la-fenetre` sont sous la référence versionnée (0,300397 et 0,318471) au point de départ comme après : le change ne les déplace pas.
- Les pages écrites par ce change déplacent ensuite des rangs. En français, `docs/developer/code-intelligence.md` passe du rang 5 au rang 3 et `docs/developer/scale-regression-benchmark.md` du rang 5 au rang 4, chacune pour une requête qui la juge pertinente. Aucune valeur ne baisse.

| Famille | Relevé | precision@3 | rappel@3 | ndcg@3 | ndcg@10 |
|---|---|---|---|---|---|
| langage-naturel-francais | départ | 0,366667 | 0,330238 | 0,437851 | 0,518138 |
| langage-naturel-francais | code et documentation | 0,400000 | 0,344524 | 0,461315 | 0,524791 |
| ensemble | départ | 0,240000 | 0,386048 | 0,403534 | 0,440239 |
| ensemble | code et documentation | 0,246667 | 0,388905 | 0,408227 | 0,441570 |

- La référence versionnée reçoit ces huit hausses, comme le demande sa règle de mise à jour. Elles viennent du contenu du dépôt, pas du classement. Sur une copie où le change est archivé, `ndcg@10` monte encore (0,525352 et 0,441682) et aucune valeur ne passe sous la référence relevée.
- Remesure du 26/12/2026, après les corrections de relecture des trois changes du sprint (lecture bornée du voisinage, tri des ex æquo par Lucene, fenêtres sans accents) : les quarante-huit valeurs et tous les rangs de `queries.tsv` sont identiques au relevé « code et documentation ».

### Coût du voisinage (25 et 26/12/2026, même poste, autres travaux en cours)

`GraphScaleRegressionBenchmarkTest`, profil `ci` (100 000 symboles, 100 000 relations, 1 000 fichiers), processus alternés. Chaque passe prend le p95 de trois enrichissements, soit le plus lent.

| Relations | Code | Passes | p95, médiane (extrêmes) | Fichiers portés par le graphe |
|---|---|---|---|---|
| imports seuls | départ | 10 | 67,1 ms (51,4 à 146,6) | 120 |
| imports seuls | change | 10 | 71,6 ms (56,9 à 113,7) | 120 |
| imports seuls | change, code livré, poste plus chargé | 5 | 98,3 ms (61,6 à 114,8) | 120 |
| 90 % d'appels | départ | 5 | 78,8 ms (63,8 à 123,3) | 172 |
| 90 % d'appels | change, essai avec index ordonné | 5 | 132,6 ms (117,5 à 189,9) | 291 |
| 90 % d'appels | change, code livré, poste plus chargé | 5 | 136,6 ms (120,9 à 244,3) | 291 |
| 90 % d'appels qui doublonnent les imports | départ | 5 | 72,7 ms (60,5 à 96,1) | 172 |
| 90 % d'appels qui doublonnent les imports | change, essai avec index ordonné | 5 | 208,5 ms (182,1 à 310,9) | 172 |
| 90 % d'appels qui doublonnent les imports | change, code livré, poste plus chargé | 5 | 314,8 ms (256,3 à 558,7) | 172 |

- Imports seuls : les imports remplissent la borne aux deux sauts, aucune requête structurelle n'est lancée ; l'écart est dans la dispersion.
- 90 % d'appels : les relations structurelles coûtent environ 55 à 60 ms de plus pour les deux sauts et rapprochent 119 fichiers de plus. Quand les appels doublonnent les imports, ils sont tous lus sans donner d'arête, pour environ 240 ms de plus avec le code livré. Le budget du graphe est de 15 000 ms.
- Le code livré n'a pas l'index ordonné et trie les relations de chaque fichier. Ses mesures ont été prises plus tard, sur un poste plus chargé : la ligne « imports seuls », que l'index ne concerne pas, monte aussi. La borne du travail est prouvée par le compte de pas de la machine SQLite, indépendant du poste.
- Les variantes sont ajoutées au banc par `nexus.scale.benchmark.callPercent`, à 0 par défaut, et `nexus.scale.benchmark.callsRepeatImports`, faux par défaut : le profil budgété ne change pas.
- [Écart] `verify-scale-budgets.py` n'a pas pu conclure sur ce poste : `NativeContextDiscoveryBudgetBenchmarkTest` dépasse son délai de 15 000 ms avec le code de départ comme avec celui du change, en suite et seul, et ne rend pas de rapport. Il mesure la lecture de 1 000 skills, sans le graphe. Le workflow « Scale Benchmark » de la pull request apporte cette preuve.

### Coût de peuplement (26/12/2026, même poste, autres travaux en cours)

`ScaleRegressionBenchmarkTest`, profil `full` limité à SQLite, `populationMs`, processus alternés.

| Code | Passes | 100 000 symboles, minimum (médiane) | 500 000 symboles, minimum (médiane ; maximum) | Base à 500 000 |
|---|---|---|---|---|
| départ | 4 | 3 511 ms (4 925) | 20 248 ms (24 909 ; 32 127) | 491,5 Mo |
| essai : un index de plus sur `symbol_relations` | 3 | 3 253 ms (3 698) | 19 899 ms (20 021 ; 37 507) | 514,5 Mo (+4,7 %) |
| essai : un second index sur `symbols` | 4 | 3 215 ms (4 227) | 26 476 ms (29 055 ; 39 363) | 540,3 Mo (+9,9 %) |

- Un index de plus sur `symbol_relations` : la dispersion de ce poste cache son coût, mesuré à +22 à +31 % de 100 000 à 1 million de symboles par le « Scale Benchmark » de la pull request ; mis à la place de l'index de `V012`, il coûte encore 10 % à 1 million et dépasse le plafond proportionnel. Deux index de plus : +31 % entre les minimums à 500 000 symboles, au-dessus du facteur de 1,20 appliqué à ce palier. Aucun index n'est ajouté.
- La dispersion est forte : ce relevé départage les deux variantes, il ne remplace pas la comparaison sur un même runner faite par la pull request.

## Compatibilité, migration et retour arrière

- Projets Java existants : l'héritage n'est enregistré que pour un fichier réanalysé. Un projet que `V026` a repassé à `NOT_INDEXED` n'a besoin que d'un `index` ordinaire : tout état autre que `READY` impose une reconstruction complète, qui réanalyse chaque fichier (`ProjectIndexingService.java:226`, `IndexDocumentPublisher.java:153`), même si ses faits canoniques sont conservés. Un projet déjà `READY` au schéma `V026` demande `index --rebuild`. Annoncé dans `docs/user/quickstart.md`, le dépôt n'ayant pas de fichier de notes de version.
- Retour arrière : restreindre la constante des genres à `IMPORTS` rétablit le comportement actuel sans toucher aux données.

## Décisions

- [Décision] ADR `BE-0098 — Étendre le graphe de classement aux relations d'héritage, d'implémentation et d'appel résolues`, acceptée le 25/12/2026. Il complète BE-0071 (définition du graphe) et BE-0087 (projection à la demande, borne, pagination), sans changer leurs interdits : pas de matérialisation, pas de cache, pas d'`OFFSET`, pas de graphe d'appels par JavaParser.
- [Décision] `REFERENCES` hors du graphe. Alternative écartée : l'inclure avec un poids faible, ce qui demanderait un poids par genre et une mesure qui n'existe pas.
- [Décision] Résolution des supertypes par règles syntaxiques sûres seulement. Cherché : JavaParser 3.29.0 (`pom.xml:43`) fournit un résolveur de symboles dans un module séparé (`javaparser-symbol-solver-core`), absent des dépendances et coûteux (il charge le chemin de classes) ; il n'est pas ajouté. Les trois règles retenues ne demandent que l'AST du fichier.
- [Décision] Aucun poids par genre : la borne et l'ordre de service suffisent tant que le corpus de référence ne montre pas le contraire.

## Risques / Compromis

- [Risque] Sur un projet indexé avec JDT, les appels saturent la borne et évincent des arêtes plus utiles → les imports sont servis d'abord ; mesure sur le corpus de référence ; la liste des genres est réductible par une constante.
- [Risque] Résolution par package erronée quand une classe imbriquée ou héritée porte le même nom simple → la cible nommée n'existe alors pas comme type du projet et aucune arête n'est créée ; au pire une arête manque, jamais une arête fausse vers un fichier sans rapport, sauf homonyme réel dans le même package.
- [Risque] Plan de requête dégradé sur une grande base → test de plan bloquant et banc d'échelle.
- [Risque] Héritage incomplet sur un fichier hors norme → diagnostic dans le rapport d'indexation, imports conservés.
- [Risque] Un index de plus à maintenir à l'écriture → mesure du peuplement ci-dessus, et facteur du « Scale Benchmark » sur la pull request.

## Stratégie de vérification

- Tests ajoutés : cas d'héritage dans `JavaParserLanguageAnalyzerTest`, usages et provenance dans `EmbeddedSupertypeRelationsTest`, cas structurels dans `SqliteGraphNeighborhoodProjectionTest`, plans dans `SqliteGraphQueryPlanTest`, un test d'intégration de recherche où le signal de graphe vient d'une relation `IMPLEMENTS`.
- Tests existants à garder verts : `GraphNeighborhoodProjectionTest`, `SqliteGraphNeighborhoodProjectionTest`, `SqliteGraphQueryPlanTest`, `GoldenSearchCorpusTest`, `FederatedGoldenSearchCorpusTest`, `scripts/release/test-operational-doc-contracts.sh` (refus de « ProjectGraph cache »).
- Contrôles : `archgate check --base HEAD`, `bash .claude/scripts/contracts.sh`, `scripts/openspec/check-mermaid.mjs`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `structural-relation-graph › Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers` | Implémentation, du contrat vers l'implémentation ; Implémentation, de l'implémentation vers le contrat ; Appel ; Relation interne au fichier | Composants, Persistance, Séquence | 3.1, 3.2, 3.4 | `SqliteGraphNeighborhoodProjectionTest`, `SearchServiceIntegrationTest` |
| `structural-relation-graph › Une relation non résolue ne crée pas d'arête et ne consomme pas la borne` | Superclasse externe ; Relations externes avant une relation résolue | Séquence | 3.1, 3.2 | `SqliteGraphNeighborhoodProjectionTest` |
| `structural-relation-graph › Les autres genres de relation ne créent pas d'arête` | Référence simple | Modèle de domaine | 3.1, 3.2 | `SqliteGraphNeighborhoodProjectionTest` |
| `structural-relation-graph › La borne d'arêtes du voisinage est commune à tous les genres` | À la borne ; Au-delà de la borne ; Deux projections identiques | Séquence, Modèle de domaine | 3.1, 3.2 | `SqliteGraphNeighborhoodProjectionTest` |
| `structural-relation-graph › Le voisinage structurel est lu par index, sans parcours complet` | Plan de requête ; Cible aux nombreuses définitions homonymes ; Appels qui doublonnent un import | Persistance | 1.1, 3.3, 3.5 | `SqliteGraphQueryPlanTest`, `SqliteGraphNeighborhoodProjectionTest` |
| `structural-relation-graph › L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté` | Import explicite ; Même package ; Import à la demande ; Borne de relations par fichier | Activité | 2.1, 2.2, 2.4 | `JavaParserLanguageAnalyzerTest` |
| `structural-relation-graph › Un supertype hors borne est omis sans faire refuser le fichier` | Imports au-delà de la borne ; Référence de supertype trop longue ; Volume cumulé des supertypes ; Projet avec un supertype omis | Activité, Erreurs et reprise | 2.4 | `JavaParserLanguageAnalyzerTest`, `EmbeddedSupertypeRelationsTest` |

### Lignes de matrice

À l'archivage, avec la spec de référence, le pilote ajoute à `docs/developer/openspec-traceability.md` la ligne de page durable et la section ci-dessous. Marqueurs à remplacer : `PAGE` par un lien de texte `docs/developer/search-ranking.md` et `VUE` par un lien de texte `search-ranking.md#openspec-structural-relation-graph`, tous deux vers `search-ranking.md#openspec-structural-relation-graph` ; `ARCHIVE` par le nom du dossier archivé.

```text
| `structural-relation-graph` | PAGE |

## structural-relation-graph

| Exigence | Scénario | Vue ou conception | Tâche | Test ou preuve | Statut |
|---|---|---|---|---|---|
| Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers | Implémentation, du contrat vers l'implémentation | VUE | ARCHIVE › 3.4 | core/src/test/java/com/nexus/search/SearchServiceIntegrationTest.java#anImplementationOfTheFoundContractReceivesAGraphSignalWithoutAnyImport<br>core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#anImplementationIsLinkedToItsContractInBothDirections | couvert |
| Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers | Implémentation, de l'implémentation vers le contrat | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#anImplementationIsLinkedToItsContractInBothDirections | couvert |
| Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers | Appel | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#aCallIsLinkedToTheFileThatDefinesTheMethodInBothDirections | couvert |
| Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers | Relation interne au fichier | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#aRelationInsideOneFileCreatesNoEdge<br>core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#aRelationInsideOneFileIgnoresAnotherDefinitionOfTheSameName | couvert |
| Une relation non résolue ne crée pas d'arête et ne consomme pas la borne | Superclasse externe | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#anExternalSuperclassCreatesNoEdge | couvert |
| Une relation non résolue ne crée pas d'arête et ne consomme pas la borne | Relations externes avant une relation résolue | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#externalRelationsDoNotConsumeTheBoundEvenAcrossPages | couvert |
| Les autres genres de relation ne créent pas d'arête | Référence simple | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#theOtherRelationKindsCreateNoEdge | couvert |
| La borne d'arêtes du voisinage est commune à tous les genres | À la borne | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#theBoundIsReachedExactlyThenKeepsTheImportFirst | couvert |
| La borne d'arêtes du voisinage est commune à tous les genres | Au-delà de la borne | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#theBoundIsReachedExactlyThenKeepsTheImportFirst | couvert |
| La borne d'arêtes du voisinage est commune à tous les genres | Deux projections identiques | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#theSameNeighborhoodIsProjectedTwice | couvert |
| Le voisinage structurel est lu par index, sans parcours complet | Plan de requête | VUE | ARCHIVE › 3.3 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphQueryPlanTest.java#structuralPlansSeekRelationsByFileAndByTarget | couvert |
| Le voisinage structurel est lu par index, sans parcours complet | Cible aux nombreuses définitions homonymes | VUE | ARCHIVE › 3.5 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#theWorkStaysProportionalWithManyHomonyms | couvert |
| Le voisinage structurel est lu par index, sans parcours complet | Appels qui doublonnent un import | VUE | ARCHIVE › 3.5 | core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java#callsThatRepeatAnImportAreReadOnce | couvert |
| L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté | Import explicite | VUE | ARCHIVE › 2.1 | core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#anExplicitImportResolvesTheImplementedInterface | couvert |
| L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté | Même package | VUE | ARCHIVE › 2.1 | core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#theFilePackageResolvesASupertypeThatIsNotImported | couvert |
| L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté | Import à la demande | VUE | ARCHIVE › 2.1 | core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#anOnDemandImportLeavesTheSimpleNameUnresolved | couvert |
| L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté | Borne de relations par fichier | VUE | ARCHIVE › 2.4 | core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#supertypesAboveTheRelationLimitAreOmittedAndTheImportsStay<br>core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#acceptsImportsAndSupertypesUpToTheRelationLimit | couvert |
| Un supertype hors borne est omis sans faire refuser le fichier | Imports au-delà de la borne | VUE | ARCHIVE › 2.4 | core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#refusesImportsAboveTheRelationLimit | couvert |
| Un supertype hors borne est omis sans faire refuser le fichier | Référence de supertype trop longue | VUE | ARCHIVE › 2.4 | core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#aSupertypeReferenceIsKeptUpToItsLengthBoundAndOmittedBeyond | couvert |
| Un supertype hors borne est omis sans faire refuser le fichier | Volume cumulé des supertypes | VUE | ARCHIVE › 2.4 | core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java#theVolumeOfSupertypeReferencesIsBoundedPerFile | couvert |
| Un supertype hors borne est omis sans faire refuser le fichier | Projet avec un supertype omis | VUE | ARCHIVE › 2.4 | core/src/test/java/com/nexus/index/EmbeddedSupertypeRelationsTest.java#anOmittedSupertypeIsReportedAndTheProjectStaysIndexed | couvert |
```

## Questions ouvertes

Aucune qui puisse attendre : les deux questions de `proposal.md` sont résolues par le groupe 1 des tâches.
