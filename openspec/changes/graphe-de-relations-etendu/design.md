# Design

**Profil :** complet (changement architectural).

## Contexte

- [Existant vérifié] `GraphCandidateEnricher` part des candidats directs, demande le voisinage de leurs chemins à `GraphNeighborhoodProjection`, attribue `seedScore × 0,65` au premier saut et `× 0,35` au second (`core/src/main/java/com/nexus/ranking/graph/GraphCandidateEnricher.java:24-25`, `:49-88`). Il ne connaît que des chemins de fichiers.
- [Existant vérifié] `GraphNeighborhoodProjection.neighbors` délègue à `IndexRepository.findGraphNeighbors(projectId, chemins, MAX_NEIGHBOR_EDGES)` (`core/src/main/java/com/nexus/ranking/graph/GraphNeighborhoodProjection.java:34`).
- [Existant vérifié] Sens sortant : `OUTGOING_GRAPH_SQL` sélectionne les couples `(source_ref, target_ref)` des relations `IMPORTS` dont `source_ref` est un chemin demandé, par pages reprises après le dernier couple lu ; `TARGET_TYPE_OWNERS_SQL` résout chaque `target_ref` vers le fichier qui définit ce type (`core/src/main/java/com/nexus/persistence/sqlite/SqliteGraphQueries.java:33-55`).
- [Existant vérifié] Sens entrant : `INCOMING_GRAPH_SQL` part des types définis dans les chemins demandés et cherche les relations `IMPORTS` dont `target_ref` est ce type ou l'un de ses membres, par l'index `idx_symbol_relations_project_kind_target` (`SqliteGraphQueries.java:59-88`).
- [Existant vérifié] `symbol_relations` porte `project_id`, `file_id`, `kind`, `source_ref`, `target_ref`, `confidence`, `source_provider` (`core/src/main/resources/db/migration/V001__initial_schema.sql:66-77`). Pour une relation `IMPORTS` de l'analyseur embarqué, `source_ref` est le chemin relatif du fichier (`core/src/main/java/com/nexus/index/java/JavaParserLanguageAnalyzer.java:123-129`) ; pour les relations JDT, c'est le nom qualifié d'un symbole, et le fichier porteur est le premier argument d'`addRelation` (`core/src/main/java/com/nexus/index/jdt/JdtRelationCollector.java:49-54`, `:71-76`, `:143-149`).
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
- [Décision] Cible : le fichier qui définit le symbole dont le nom qualifié est `target_ref`. Pour `EXTENDS` et `IMPLEMENTS`, la cible est un type (genres de `TARGET_TYPE_OWNERS_SQL`) ; pour `CALLS`, un symbole de genre `METHOD` ou `CONSTRUCTOR`, ou à défaut le type dont `target_ref` est un membre (même règle de préfixe que le sens entrant existant).
- [Décision] Genres du graphe : `IMPORTS`, `EXTENDS`, `IMPLEMENTS`, `CALLS`. Liste fermée, portée par une constante unique (mainteneur, 25/12/2026). `USES`, `TYPE_DEFINITION` et `DEFINITION_OF` n'y entrent pas.
- Invariants : une arête relie deux fichiers distincts du même projet ; un couple de fichiers ne compte qu'une fois quel que soit le nombre de relations qui le fondent ; ordre de service `IMPORTS` sortant, `IMPORTS` entrant, puis structurel sortant, puis structurel entrant, chacun trié par chemin source puis chemin voisin.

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
            Queries->>Store: relations structurelles sortantes, par pages
            Queries->>Store: propriétaires des cibles
            Queries->>Store: relations structurelles entrantes, dans le reste de M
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
    A["supertype déclaré par extends ou implements"] --> B{"nom qualifié écrit en toutes lettres ?"}
    B -- oui --> R["relation vers ce nom"]
    B -- non --> C{"un import explicite finit par ce nom simple ?"}
    C -- oui --> R2["relation vers le nom importé"]
    C -- non --> D{"le fichier a un import à la demande ?"}
    D -- oui --> N["aucune relation"]
    D -- non --> E["relation vers package du fichier + nom simple"]
    R --> F{"total des relations ≤ borne par fichier ?"}
    R2 --> F
    E --> F
    F -- oui --> G["relation enregistrée, portée par le fichier"]
    F -- non --> H["analyse refusée, message existant"]
```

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

Schéma existant, non modifié. Arête structurelle sortante : `SYMBOL_RELATIONS.file_id` → `INDEXED_FILES` (porteur) et `target_ref` = `SYMBOLS.qualified_name` → `INDEXED_FILES` (cible). Arête entrante : symboles définis dans le chemin demandé → relations dont `target_ref` les désigne → fichier porteur.

- Index : `idx_symbol_relations_project_kind_target` sert le sens entrant (`V003`) ; pour le sens sortant par `file_id`, `idx_symbol_relations_file_provider` (`V012`) est candidat. À confirmer par `EXPLAIN QUERY PLAN` (tâche 1.1) ; à défaut, une migration `CREATE INDEX IF NOT EXISTS` est ajoutée (skill `nexus-schema-migration`, DATA-0020) et cette section est mise à jour.

## Transactions, concurrence et idempotence

Lectures seules sur une connexion, sous le verrou partagé de lecture existant ; aucune écriture. L'émission de relations par l'analyseur suit la session d'écriture existante.

## Sécurité et isolation

- [Décision] Les chemins demandés et les noms qualifiés sont passés en paramètres liés (`json_each`), comme les requêtes existantes ; aucune concaténation SQL.
- [Décision] Aucune lecture de fichier : la projection ne lit que SQLite.

## Erreurs et reprise

Aucune erreur nouvelle. Le refus d'analyse au-delà de la borne de relations par fichier existe déjà et s'applique au total imports et supertypes.

## Observabilité

Inchangée. Les métriques de candidats et de signaux du mode `explain` montrent le signal de graphe quand il contribue.

## Performance et mesure

- [Décision] Les requêtes structurelles ne s'exécutent que s'il reste de la borne après les imports, et sont paginées par clé.
- Coût sur un index riche en relations JDT (`CALLS` nombreux) : mesuré sur le poste avec le volet graphe du « Scale Benchmark », avant et après en mesures alternées (tâche 4.2). Aucun budget n'est modifié par ce design.
- Mesure de qualité : corpus de référence avant et après, avec et sans relations JDT.

## Compatibilité, migration et retour arrière

- Projets Java existants : l'héritage apparaît pour les fichiers réanalysés ; `index --rebuild` pour tous. Annoncé en note de version.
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
- [Risque] Plus de relations par fichier Java : la borne par fichier est atteinte plus tôt → comportement existant, documenté.

## Stratégie de vérification

- Tests à écrire : cas d'héritage dans `JavaParserLanguageAnalyzerTest` (quatre scénarios), cas structurels dans `SqliteGraphNeighborhoodProjectionTest` (dix scénarios des exigences de voisinage), plans dans `SqliteGraphQueryPlanTest`, un test d'intégration de recherche où le signal de graphe vient d'une relation `IMPLEMENTS`.
- Tests existants à garder verts : `GraphNeighborhoodProjectionTest`, `SqliteGraphNeighborhoodProjectionTest`, `SqliteGraphQueryPlanTest`, `GoldenSearchCorpusTest`, `FederatedGoldenSearchCorpusTest`, `scripts/release/test-operational-doc-contracts.sh` (refus de « ProjectGraph cache »).
- Contrôles : `archgate check --base HEAD`, `bash .claude/scripts/contracts.sh`, `scripts/openspec/check-mermaid.mjs`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `structural-relation-graph › Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers` | Implémentation, du contrat vers l'implémentation ; Implémentation, de l'implémentation vers le contrat ; Appel ; Relation interne au fichier | Composants, Persistance, Séquence | 3.1, 3.2, 3.4 | test non écrit |
| `structural-relation-graph › Une relation non résolue ne crée pas d'arête et ne consomme pas la borne` | Superclasse externe ; Relations externes avant une relation résolue | Séquence | 3.1, 3.2 | test non écrit |
| `structural-relation-graph › Les autres genres de relation ne créent pas d'arête` | Référence simple | Modèle de domaine | 3.1, 3.2 | test non écrit |
| `structural-relation-graph › La borne d'arêtes du voisinage est commune à tous les genres` | À la borne ; Au-delà de la borne ; Deux projections identiques | Séquence, Modèle de domaine | 3.1, 3.2 | test non écrit |
| `structural-relation-graph › Le voisinage structurel est lu par index, sans parcours complet` | Plan de requête | Persistance | 1.1, 3.3 | test non écrit |
| `structural-relation-graph › L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté` | Import explicite ; Même package ; Import à la demande ; Borne de relations par fichier | Activité | 2.1, 2.2 | test non écrit |

## Questions ouvertes

Aucune qui puisse attendre : les deux questions de `proposal.md` sont résolues par le groupe 1 des tâches.
