# Design

**Profil :** complet (changement fonctionnel).

## Contexte

- [Existant vérifié] Écriture : `LuceneSession.open` crée un `IndexWriter` avec `new StandardAnalyzer()` (`core/src/main/java/com/nexus/search/lucene/LuceneSearchIndex.java:373`). Lecture : `search` crée un `StandardAnalyzer` par requête (`:184`) et le passe à un `MultiFieldQueryParser` sur cinq champs (`:81-87`, `:201`).
- [Existant vérifié] `analyzeUniqueTerms` extrait les termes analysés uniques, bornés à 128 (`:62`, `:225-239`). Un seul terme : requête directe (`:208-209`). Plusieurs : une clause `SHOULD` par terme et `setMinimumNumberShouldMatch(2)` (`:212-219`).
- [Existant vérifié] `identifierSearchText` découpe les identifiants camelCase pour le champ `code_terms` avant l'analyse (`:284-288`) ; ce découpage n'est pas modifié.
- [Existant vérifié] `LuceneFileSearchStrategy` normalise le score lexical par le meilleur score de la liste (`core/src/main/java/com/nexus/search/lucene/LuceneFileSearchStrategy.java:44-48`) : le premier résultat vaut toujours 1.
- [Existant vérifié] Les runtimes longue durée lisent par `PersistentLuceneSearchIndex`, qui délègue la recherche à `LuceneSearchIndex.search(IndexSearcher, ...)` (`LuceneSearchIndex.java:183`).
- [Existant vérifié] Invalidation des index après un changement de contenu indexé : migration `V025` (projets à `NOT_INDEXED`, génération incrémentée) et donnée de commit `nexus.redaction.policy` (`LuceneSearchIndex.java:73`, `:161-169`).

## Objectifs / Hors objectifs

**Objectifs :**
- Rendre la recherche insensible aux accents (`lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes`).
- Ne plus rendre une liste vide quand un seul terme existe (`› Une requête de plusieurs termes sans document à deux termes retombe sur un terme`, `› Le repli à un terme est expliqué`).
- Ne jamais servir un index analysé autrement (`› Un projet indexé avec une autre version d'analyse n'est pas servi`).

**Hors objectifs :**
- Racinisation, synonymes.
- Modifier les poids de champs ou la normalisation du score.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Quel analyseur l'écriture et la lecture partagent-elles ? | Recherche et classement, Persistance | `lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| Séquence nominale et erreurs | UML | Comment une requête multi-termes est-elle servie, repli compris, et que se passe-t-il sur un projet non réindexé ? | Adaptateurs, Composition et CLI, Recherche et classement | `› Une requête de plusieurs termes sans document à deux termes retombe sur un terme`, `› Un projet indexé avec une autre version d'analyse n'est pas servi` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| Domaine | UML | Non applicable : aucun record ni port public ne change ; `LexicalSearchHit` et `SearchIndex` gardent leur forme, le repli est porté par un signal de candidat. | | | |
| États | UML | Quel état prend un projet à la mise à jour, puis à la réindexation ? | Projets et indexation | `› Un projet indexé avec une autre version d'analyse n'est pas servi` | `docs/developer/indexing-pipeline.md` (complète la vue d'états existante) |
| Persistance | entité-relation | Non applicable : la migration ne modifie aucune table ni colonne ; elle met à jour `projects.index_status` et `project_index_generations.generation`, comme `V025`. | | | |
| Packages | organigramme | Non applicable : le filtre et l'analyseur vivent dans `com.nexus.search.lucene`, qui dépend déjà de Lucene ; aucune arête entre packages du cœur n'est ajoutée. | | | |
| Activité | organigramme | Comment la requête Lucene est-elle construite selon le nombre de termes et de résultats ? | Recherche et classement | `› Une requête de plusieurs termes sans document à deux termes retombe sur un terme` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe ; aucune dépendance ajoutée. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph lucene["Recherche et classement (com.nexus.search.lucene)"]
        index["LuceneSearchIndex (existant)"]
        persistent["PersistentLuceneSearchIndex (existant)"]
        analyzer["NexusTextAnalyzer (cible)"]
        fold["DiacriticFoldingFilter (cible)"]
        strategy["LuceneFileSearchStrategy (existant)"]
    end
    subgraph persistance["Persistance (db/migration)"]
        migration["V0NN invalidation (cible)"]
    end
    strategy --> index
    persistent --> index
    index -.->|écriture et requête| analyzer
    analyzer -.-> fold
    migration -.->|projets à NOT_INDEXED| index
```

`NexusTextAnalyzer` remplace les deux `new StandardAnalyzer()` : même découpage (`StandardTokenizer`), minuscules, puis `DiacriticFoldingFilter`. Trait plein : existant ; pointillé : ajouté.

## Modèle de domaine et invariants

- [Décision] Pliage : décomposition canonique `java.text.Normalizer.Form.NFD`, suppression des caractères de catégorie Unicode `M` (marques), puis recomposition inutile (les marques sont retirées). Les caractères sans décomposition (`œ`, `æ`, `ß`, `ø`) restent tels quels.
- [Décision] Version d'analyse : constante `LEXICAL_ANALYSIS_VERSION`, écrite dans les données de commit sous la clé `nexus.lexical.analysis`, à côté de `nexus.redaction.policy`. `isPresent` exige les deux.
- Invariant : l'analyseur d'écriture et celui de requête sont la même classe ; un test le vérifie en comparant les termes produits des deux côtés.

## Traitements et interactions

### Séquence (UML)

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
    alt projet non READY après la migration d'invalidation
        App-->>Surface: ProjectNotReadyException
        Surface-->>Client: erreur project_not_ready, aucun résultat
    else projet READY
        App->>Service: search(...)
        Service->>Strategy: search(projet, requête, limite)
        Strategy->>Index: requête coordonnée, deux termes au moins
        alt au moins un document
            Index-->>Strategy: résultats
        else aucun document et requête de plusieurs termes
            Strategy->>Index: requête de repli, un terme au moins
            Index-->>Strategy: résultats marqués « repli »
        end
        Strategy-->>Service: candidats, raison de repli si explain
        Service-->>App: résultats classés
        App-->>Surface: résultat
        Surface-->>Client: sortie projetée
    end
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["requête"] --> B["analyse : découpage, minuscules, pliage"]
    B --> C{"nombre de termes uniques"}
    C -- 0 --> D["aucun résultat lexical"]
    C -- 1 --> E["requête sur ce terme"]
    C -- "2 ou plus" --> F["requête coordonnée : 2 termes au moins"]
    F --> G{"au moins un document ?"}
    G -- oui --> H["résultats sans repli"]
    G -- non --> I["requête de repli : 1 terme au moins"]
    I --> J["résultats marqués repli, ou liste vide"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML.

## États et transitions

```mermaid
stateDiagram-v2
    [*] --> READY: projet indexé avant la mise à jour
    READY --> NOT_INDEXED: migration d'invalidation à l'ouverture de la base
    NOT_INDEXED --> INDEXING: indexation demandée
    INDEXING --> READY: index lexical reconstruit, version d'analyse courante
    INDEXING --> FAILED: échec
    FAILED --> INDEXING: nouvelle indexation, reconstruction complète
```

Les états sont ceux de `IndexStatus` (`core/src/main/java/com/nexus/project/IndexStatus.java`) ; aucune valeur n'est ajoutée.

## Contrats d'interface

- [Décision] Aucun champ de sortie nouveau. La raison de repli entre dans `reasons`, en français : `repli lexical : un seul terme de la requête trouvé` (libellé proposé).
- [Décision] Le port `SearchIndex` gagne une indication de repli sur ses résultats. Port examiné : `com.nexus.search.SearchIndex` (`search(UUID, String, int)`), implémenté par `LuceneSearchIndex` et `PersistentLuceneSearchIndex`, et par des doubles de test à recenser par une recherche sur `implements SearchIndex`.

## Persistance et intégrité

- [Décision] Migration `V0NN__invalidate_lexical_analysis_indexes.sql`, calquée sur `V025` : génération incrémentée, `index_status = 'NOT_INDEXED'`, `last_indexed_at = NULL`. Les faits canoniques (fichiers, symboles, relations) sont conservés. Skill `nexus-schema-migration`, DATA-0020.
- [Décision] Donnée de commit Lucene `nexus.lexical.analysis` pour le cas d'un index restauré ou copié (DATA-0074).

## Transactions, concurrence et idempotence

- [Existant vérifié] La publication n'est pas atomique entre Lucene et SQLite ; seule la garde `READY` évite de servir un index décalé (`openspec/config.yaml`, « Faits constatés »). Ce change s'appuie sur cette garde et ne spécifie aucune atomicité nouvelle.
- La migration est idempotente par construction (`INSERT OR IGNORE`, mises à jour sans condition d'état), comme `V025`.

## Sécurité et isolation

- [Décision] Le pliage s'applique après la redaction, sur le contenu déjà masqué (`SearchDocument.safeContent()`, `LuceneSearchIndex.java:253`). Il ne peut pas faire réapparaître une valeur masquée.
- [Décision] La raison de repli ne contient aucun terme de la requête.

## Erreurs et reprise

- Projet non réindexé : `ProjectNotReadyException`, déjà projetée en `project_not_ready` par MCP et par `ProjectNotReadyExceptionMapper` en REST.
- Aucune erreur nouvelle pour le repli : une liste vide reste une réponse valide.

## Observabilité

Raison `explain` pour le repli ; diagnostic existant de reconstruction complète dans le rapport d'indexation (`fullSearchRebuild`).

## Performance et mesure

- [Décision] Le repli n'exécute une seconde requête que lorsque la première ne rend rien : le chemin nominal garde une seule requête.
- [Décision] Pliage par jeton, sans allocation quand le jeton est ASCII (cas majoritaire du code).
- Mesure : corpus de référence, familles en langage naturel, avant et après, sur le même poste. Aucun seuil n'est posé ici.
- Coût d'indexation du pliage sur un grand corpus : relevé sur le poste à la tâche 4.2 ; les workflows « Scanner Corpus Benchmark » et « Lucene lifecycle benchmark » appliquent leurs seuils à la PR.

## Compatibilité, migration et retour arrière

- Montée : à l'ouverture de la base, tous les projets passent à `NOT_INDEXED` ; l'utilisateur relance `index`. La note de version et `docs/user/` le disent.
- Retour arrière : une version antérieure de NEXUS refuse une base dont le schéma est plus récent ; revenir en arrière impose de restaurer `NEXUS_HOME` (`docs/developer/sqlite-upgrade-recovery.md`).

## Décisions

- [Décision] Pliage écrit dans le cœur. Cherché : JDK 21 (`java.text.Normalizer`, présent) ; `lucene-core` 10.6.1 (`pom.xml:45`) : `TokenFilter`, `StandardTokenizer`, `LowerCaseFilter` présents, pas de filtre de pliage ; `ASCIIFoldingFilter` vit dans `lucene-analysis-common`, absent de `core/pom.xml:32-37`. Un filtre d'une trentaine de lignes évite une dépendance, son entrée au SBOM et sa veille Dependabot.
- [Décision] Repli séquentiel plutôt que `minimumShouldMatch(1)` permanent : garder deux termes exigés quand ils existent préserve la précision actuelle des requêtes longues.
- [Décision] Aucun ADR : DATA-0074 couvre déjà la reconstruction d'un dérivé incompatible, BE-0071 le score composé ; l'analyse du texte est un détail de `LuceneSearchIndex`.
- Alternative écartée : analyseur par langue (détection de la langue du document). Elle rendrait le classement dépendant d'une détection probabiliste, contraire à l'invariant de déterminisme explicable.

## Risques / Compromis

- [Risque] Le pliage fusionne deux identifiants distincts par leurs accents → rare dans le code ; le champ `symbol_exact` non analysé (`LuceneSearchIndex.java:271`) garde la forme exacte.
- [Risque] Le repli rend des résultats peu pertinents sur une requête longue dont un mot courant est seul présent → le repli est signalé par une raison, et le classement composé pondère toujours par les autres signaux.
- [Risque] Réindexation obligatoire de tous les projets → annoncée en note de version.

## Stratégie de vérification

- Tests à écrire : `DiacriticFoldingFilterTest`, cas d'accents et de repli dans `LuceneSearchIndexTest`, test de mise à niveau de la migration sur le modèle de `SchemaMigratorLowerNameIndexUpgradeTest`, test de version de commit.
- Tests existants à garder verts : `LuceneSearchIndexTest`, `LuceneSearchIndexSessionTest`, `LuceneFileSearchStrategyLocaleTest`, `GoldenSearchCorpusTest`, `FederatedGoldenSearchCorpusTest`, tests de parité des adaptateurs.
- Diagrammes : `scripts/openspec/check-mermaid.mjs`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes` | Requête sans accent, document accentué ; Requête accentuée, document sans accent ; Chemin accentué ; Caractère sans décomposition | Composants, Modèle de domaine | 2.1, 2.2, 2.3 | test non écrit |
| `lexical-text-analysis › Une requête de plusieurs termes sans document à deux termes retombe sur un terme` | Un seul terme existe dans le projet ; Un document contient deux termes ; Aucun terme n'existe | Activité, Séquence | 3.1, 3.2 | test non écrit |
| `lexical-text-analysis › Le repli à un terme est expliqué` | Résultat du repli ; Résultat sans repli | Contrats d'interface | 3.3 | test non écrit |
| `lexical-text-analysis › Un projet indexé avec une autre version d'analyse n'est pas servi` | Projet indexé avant la mise à jour ; Réindexation après la mise à jour | États, Persistance et intégrité | 1.2 | test non écrit |
| `lexical-text-analysis › Un projet indexé avec une autre version d'analyse n'est pas servi` | Index restauré d'une autre version ; Index à la version courante | Modèle de domaine | 1.3 | test non écrit |

## Questions ouvertes

Racinisation : mesurée à la tâche 5.1, hors de ce change. Le relevé est rendu au mainteneur, qui décide d'un change dédié ou de l'abandon.
