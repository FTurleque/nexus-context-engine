# Design

**Profil :** complet (changement architectural).

Ce design dépend d'une étape non livrée. Tout ce qui repose sur elle est une [Proposition], à relire au groupe 1 des tâches.

## Contexte

- [Existant vérifié] `SymbolRelation` porte genre, source, cible, confiance et fournisseur (`core/src/main/java/com/nexus/index/SymbolRelation.java`). Un `IMPORTS` a pour source un chemin relatif.
- [Existant vérifié] `TARGET_TYPE_OWNERS_SQL` résout une cible sortante par nom de type ; `INCOMING_GRAPH_SQL` cherche les relations entrantes par égalité ou par préfixe `<type>.` (`core/src/main/java/com/nexus/persistence/sqlite/SqliteGraphQueries.java:57-107`). Un type `demo` trouverait donc une cible `demo.x` : il faut distinguer chemins et noms.
- [Existant vérifié] `AnalysisLimits` borne un fichier à 20 000 symboles et 10 000 relations (`core/src/main/java/com/nexus/index/AnalysisLimits.java:11-17`).
- [Existant vérifié] `IndexDocumentPublisher` préfixe tout diagnostic d'analyse par `INDEX_SUPERTYPE_LIMIT` et « héritage incomplet » (`core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java:129`). Un diagnostic d'import ne peut pas passer par ce chemin tel quel.
- [Existant vérifié] BE-0087 : voisinage projeté à la demande, borné, sans cache ni matérialisation. BE-0098 : genres fermés, tout nouvel apport au graphe est mesuré.
- [Proposition] L'étape 6 crée `com.nexus.index.grammar` avec `GrammarLanguage` et `GrammarLanguageAnalyzer`, et la provenance `tree-sitter` (`openspec/changes/structure-multi-langage/design.md`).

## Objectifs / Hors objectifs

**Objectifs :**
- N'enregistrer que des relations certaines (`multi-language-import-relations › Un import résolu vers un seul fichier du projet crée une relation`, `› Un import non résolu ne crée aucune relation`).
- Garder l'incrémental égal à la reconstruction (`› Une indexation incrémentale donne les mêmes relations qu'une reconstruction`).
- Réutiliser le graphe existant et sa borne (`› Une relation d'import vers un fichier relie les deux fichiers dans le graphe`).

**Hors objectifs :**
- Reproduire le résolveur de modules complet d'un langage.
- Atteindre le rappel d'un index SCIP.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Qui lit un import, qui le résout, qui l'utilise ? | Projets et indexation, Persistance, Recherche et classement | `multi-language-import-relations › Un import résolu vers un seul fichier du projet crée une relation`, `› Une relation d'import vers un fichier relie les deux fichiers dans le graphe` | `docs/developer/multi-language.md#openspec-multi-language-import-relations` |
| Séquence nominale et erreurs | UML | Quand un fichier inchangé est-il réanalysé ? | Projets et indexation, Persistance | `› Une indexation incrémentale donne les mêmes relations qu'une reconstruction`, `› Les imports d'un fichier sont bornés` | `docs/developer/multi-language.md#openspec-multi-language-import-relations` |
| Domaine | UML | Que porte une relation d'import vers un fichier ? | Projets et indexation | `› Un import résolu vers un seul fichier du projet crée une relation` | `docs/developer/multi-language.md#openspec-multi-language-import-relations` |
| États | UML | Non applicable : aucun cycle de vie n'est ajouté ; l'état du projet garde ses transitions. | | | |
| Persistance | entité-relation | Quelles tables et quels index servent la résolution ? | Persistance | `› Le voisinage des imports vers un fichier est lu par index` | `docs/developer/search-ranking.md` (section existante du graphe complétée) |
| Packages | organigramme | Non applicable : [Proposition] le résolveur vit dans le package de l'étape 6 et n'ajoute aucune arête ; à confirmer à la tâche 1.4. | | | |
| Activité | organigramme | Un import est-il certain ? | Projets et indexation | `› Un import non résolu ne crée aucune relation`, `› Un import ambigu est signalé sans créer de relation` | `docs/developer/multi-language.md#openspec-multi-language-import-relations` |
| Cas d'utilisation | organigramme | Non applicable : aucune opération publique n'est ajoutée. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou artefact ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe n'intervient. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph indexation["Projets et indexation"]
        publisher["IndexDocumentPublisher"]
        analyzer["GrammarLanguageAnalyzer (étape 6)"]
        resolver["ImportResolver (cible)"]
        paths["chemins du scan"]
    end
    subgraph persistance["Persistance"]
        relations[("symbol_relations")]
        files[("indexed_files")]
        queries["SqliteGraphQueries"]
    end
    subgraph classement["Recherche et classement"]
        signal["signal de graphe"]
    end
    publisher -.-> analyzer
    analyzer -.->|imports lus| resolver
    paths -.->|cibles possibles| resolver
    resolver -.->|IMPORTS certains| relations
    queries --> relations
    queries -.->|cible par chemin| files
    signal --> queries
```

Trait plein : existant ; pointillé : ajouté par ce change ou par l'étape 6.

## Modèle de domaine et invariants

```mermaid
classDiagram
    class SymbolRelation {
        <<record>>
        +RelationKind kind
        +String source
        +String target
        +double confidence
        +String sourceProvider
    }
    class GrammarLanguage {
        <<enumeration>>
    }
    class ImportResolver {
        <<interface>>
        +resolve(String importer, String reference, Set~String~ projectPaths) ImportResolution
    }
    class ImportResolution {
        <<record>>
        +Outcome outcome
        +String target
    }
    class Outcome {
        <<enumeration>>
        RESOLVED
        UNRESOLVED
        AMBIGUOUS
    }
    GrammarLanguage --> "0..1" ImportResolver : langage couvert
    ImportResolver ..> ImportResolution
    ImportResolution --> Outcome
    ImportResolution ..> SymbolRelation : RESOLVED seulement
```

`ImportResolver`, `ImportResolution` et `Outcome` sont des [Proposition]. Invariants :

- cible = chemin relatif `RepositoryPath` d'un fichier du scan ; jamais un nom de module ;
- confiance 1,0 : une relation moins certaine n'est pas enregistrée ;
- une fonction pure des chemins et de la référence : aucune lecture de fichier, aucun processus.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    participant S as ProjectIndexingService
    participant P as IndexDocumentPublisher
    participant A as GrammarLanguageAnalyzer
    participant R as ImportResolver
    participant DB as SQLite
    S->>P: publish(fichiers du scan, fichiers déjà indexés)
    P->>P: comparer les deux ensembles de chemins
    loop fichier modifié, ou d'un langage couvert si l'ensemble des chemins a changé
        P->>A: analyser(contenu, chemins du scan)
        alt plus de R imports
            A-->>P: symboles seuls, diagnostic de borne
        else dans la borne
            A->>R: resolve(import)
            R-->>A: RESOLVED, UNRESOLVED ou AMBIGUOUS
            A-->>P: symboles et relations certaines
        end
        P->>DB: mise en attente
    end
    P->>DB: publication atomique existante
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    debut(["import lu dans un fichier d'un langage couvert"]) --> config{"règle du langage suffisante, sans configuration ni environnement ?"}
    config -- non --> rien["aucune relation"]
    config -- oui --> racine{"cible sous la racine du projet ?"}
    racine -- non --> rien
    racine -- oui --> nombre{"combien de fichiers indexés ?"}
    nombre -- aucun --> rien
    nombre -- un --> relation["relation IMPORTS"]
    nombre -- plusieurs --> ordre{"ordre défini par le langage ?"}
    ordre -- oui --> relation
    ordre -- non --> ambigu["aucune relation, import compté comme ambigu"]
```

## États et transitions

Non applicable : aucun état n'est ajouté.

## Contrats d'interface

Aucune commande, aucun endpoint ni outil MCP ne change. Le rapport d'indexation gagne deux diagnostics publics : imports au-delà de la borne (chemin relatif et borne) et imports ambigus (langage et nombre).

## Persistance et intégrité

```mermaid
erDiagram
    indexed_files ||--o{ symbol_relations : "file_id"
    indexed_files {
        integer id PK
        text project_id
        text relative_path "unique avec project_id"
    }
    symbol_relations {
        text project_id
        integer file_id FK
        text kind "IMPORTS"
        text source_ref "chemin du porteur"
        text target_ref "chemin de la cible, sans clé étrangère"
        text source_provider "tree-sitter"
    }
```

- [Proposition] Aucune migration : la cible se cherche par l'unicité (`project_id`, `relative_path`), les entrantes par `idx_symbol_relations_project_kind_target`. Si le plan de requête l'infirme, prochaine migration libre.
- [Proposition] Le fournisseur distingue un chemin d'un nom de type : les requêtes par nom écartent les `IMPORTS` de provenance `tree-sitter`, les requêtes par chemin ne lisent qu'eux.

## Transactions, concurrence et idempotence

La publication garde sa transaction, son verrou et sa revalidation. Réindexer un projet inchangé n'analyse rien, car l'ensemble des chemins est le même.

## Sécurité et isolation

- [Décision] Une référence d'import est une donnée non fiable. Elle est comparée à l'ensemble des chemins du scan ; aucun fichier n'est ouvert à partir d'elle.
- [Décision] Une référence qui remonte au-dessus de la racine est non résolue. Aucun chemin absolu n'est accepté.
- [Décision] Le diagnostic d'ambiguïté ne recopie pas la référence.

## Erreurs et reprise

Un import non résolu n'est pas une erreur et ne produit pas de diagnostic : les bibliothèques externes rempliraient le rapport. Un échec d'analyse suit le repli lexical de l'étape 6.

## Observabilité

Les deux diagnostics du rapport. [Proposition] Le nombre d'imports résolus, non résolus et ambigus est relevé par le banc de mesure, pas exposé.

## Performance et mesure

- [Proposition] Un ajout ou une suppression réanalyse tous les fichiers des langages couverts. Coût à mesurer (tâche 1.5) sur le dépôt de référence, en mesures alternées.
- [Question] Coût admis : aucune source.
- Voisinage : deux recherches par index de plus par projection, sous la borne d'arêtes existante. Le Scale Benchmark garde ses seuils.

## Compatibilité, migration et retour arrière

- Un index existant reste lisible. Les relations des fichiers inchangés arrivent à la première indexation qui change l'ensemble des chemins, ou à `index --rebuild`, conseillé en note de version.
- Retour arrière : retirer les résolveurs, puis reconstruire.

## Décisions

- [Décision] Seuls les imports sont traités. Écartés : les appels par nom, qui affirment un lien faux dès que deux fonctions ont le même nom ; BE-0098 les réserve aux fournisseurs qui les vérifient.
- [Décision] Un import ambigu n'entre pas, même avec une confiance réduite. Écartée : une confiance inférieure à 1, car le voisinage n'en tient pas compte et la présenterait comme certaine.
- [Décision] Pas de correspondance par fin de chemin. Écartée : elle augmente le rappel mais relie des fichiers sans rapport.
- [Décision] Au-delà de la borne, le fichier perd ses imports et garde ses symboles. Écartés : le refus du fichier, comme pour Java, qui ferait échouer l'indexation pour une donnée facultative ; les `R` premiers imports, qui présenteraient une liste tronquée comme complète.
- [Proposition] Résoudre à l'indexation et réanalyser quand l'ensemble des chemins change. Écartées à ce stade : garder les candidats en base (volume et migration) et résoudre à la lecture (la règle de chaque langage entrerait dans SQL). À confirmer par la mesure 1.5.
- [Proposition] Transmettre les chemins du scan par une surcharge du port `LanguageAnalyzer`, avec une implémentation par défaut qui les ignore.
- [Proposition] Nouvel ADR au prochain numéro d'ADR libre : relations d'import certaines des langages à grammaire, cible par chemin. Il complète BE-0087, BE-0098 et l'ADR de l'étape 6, sans en remplacer.
- Cherché avant d'écrire un mécanisme : JDK 21 (`Path.normalize` pour la forme relative) ; Lucene et JGit (rien) ; tree-sitter (syntaxe seulement, pas de résolution) ; SCIP et MINOS (résolution complète, mais outil externe). Les outils de résolution propres à chaque langage demandent leur environnement d'exécution.

## Risques / Compromis

- [Risque] Peu de langages ont une règle assez simple → le relevé 1.3 peut conclure à l'arrêt.
- [Risque] Un fichier très importé attire trop de voisins → borne d'arêtes existante et mesure du classement avant et après.
- [Risque] Double source si un index SCIP ou MINOS donne le même lien → le voisinage est un ensemble de chemins, l'arête n'est comptée qu'une fois ; un test le vérifie.
- [Risque] Règle d'un langage qui évolue → une règle par langage, avec ses exemples.

## Stratégie de vérification

- Tests à écrire : `ImportResolverTest` (par langage couvert), `GrammarImportRelationsTest`, `ImportRelationsIncrementalTest`, cas ajoutés à `SqliteGraphNeighborhoodProjectionTest` et `SqliteGraphQueryPlanTest`.
- Tests existants à garder verts : `GraphNeighborhoodProjectionTest`, `RepositoryReferenceCorpusTest`, `ProjectIndexingServiceTest`, `CoreArchitectureTest`, `GraphScaleRegressionBenchmarkTest`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `multi-language-import-relations › Un import résolu vers un seul fichier du projet crée une relation` | Import d'un fichier voisin ; Même cible importée deux fois ; Import de soi-même | Composants, Domaine | 2.1, 2.2 | test non écrit |
| `› Un import non résolu ne crée aucune relation` | Bibliothèque externe ; Fichier de même nom ailleurs ; Cible hors du projet ; Cible exclue de l'index | Activité | 2.1, 2.2 | test non écrit |
| `› Un import ambigu est signalé sans créer de relation` | Deux cibles possibles ; Ordre défini par le langage | Activité | 2.3 | test non écrit |
| `› Aucune autre relation n'est déduite sans les types` | Appel d'une fonction importée | Décisions | 2.2 | test non écrit |
| `› Les imports d'un fichier sont bornés` | Imports à la borne ; Imports au-delà de la borne | Séquence | 2.4 | test non écrit |
| `› Une indexation incrémentale donne les mêmes relations qu'une reconstruction` | Cible ajoutée après le porteur ; Cible supprimée ; Import devenu ambigu | Séquence | 3.1 | test non écrit |
| `› Une relation d'import vers un fichier relie les deux fichiers dans le graphe` | Du porteur vers la cible ; De la cible vers le porteur ; Type et chemin homonymes ; Borne commune | Persistance | 4.1 | test non écrit |
| `› Le voisinage des imports vers un fichier est lu par index` | Plan de requête | Persistance | 4.2 | test non écrit |

## Questions ouvertes

Aucune qui puisse attendre : les questions de `proposal.md` sont résolues par le groupe 1 des tâches, avant toute implémentation.
