# Design

**Profil :** complet (changement architectural).

## Contexte

- [Existant vérifié] `IndexDocumentPublisher` appelle, pour chaque fichier modifié, le premier `LanguageAnalyzer` qui le prend en charge, avec le contenu déjà lu et vérifié ; sans analyseur, l'analyse est vide (`core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java:118`, `:280-301`, `core/src/main/java/com/nexus/index/LanguageAnalyzer.java`).
- [Existant vérifié] `JavaParserLanguageAnalyzer` produit des symboles de type, de méthode et de constructeur et des relations `IMPORTS` (`core/src/main/java/com/nexus/index/java/JavaParserLanguageAnalyzer.java:94`, `:107`, `:126`), sous `AnalysisLimits` (20 000 symboles, 10 000 relations par fichier).
- [Existant vérifié] Un symbole valide a `startLine >= 1`, `endLine >= startLine`, des champs bornés en octets UTF-8 par `CodeIntelligenceMetadataPolicy`, et une provenance non vide (`core/src/main/java/com/nexus/index/CodeSymbol.java:25-41`).
- [Existant vérifié] Un chemin qui a des candidats symboles ne produit que des fragments symboliques, plage élargie de 2 lignes (`core/src/main/java/com/nexus/context/ContextFragmentFactory.java:46`, `docs/developer/context-building.md:64`).
- [Existant vérifié] L'indexation de plusieurs projets peut être concurrente dans une même JVM : `NEXUS_MAX_CONCURRENT_INDEXING` vaut 2 par défaut (`README.md`, « Code Intelligence externe et indexation »).
- [Existant vérifié] `ExternalTaskRunner` borne les tâches des fournisseurs externes (délai, 8 workers, disjoncteur) ; il concerne les intégrations in-process optionnelles (`docs/developer/current-limitations.md`, « Code Intelligence externe »).
- [Existant vérifié] Source externe, relue le 25/12/2026 : `treesitter4j` fournit `TreeSitter` (fabrique, cycle de vie du module), `TreeSitterParser`, `TreeSitterTree`, `TreeSitterNode` (types de nœuds, enfants, plages d'octets), un pool d'instances, et un répertoire `wasm-build` qui compile tree-sitter et les grammaires listées dans `Cargo.toml` en un seul `tree-sitter.wasm` (https://github.com/roastedroot/treesitter4j).

## Objectifs / Hors objectifs

**Objectifs :**
- Donner des symboles aux langages courants sans outil externe (`multi-language-structure › Un fichier d'un langage doté d'une grammaire produit des symboles`).
- Ne jamais faire dépendre l'indexation de la réussite de l'analyse (`› Un fichier syntaxiquement invalide n'échoue pas l'indexation`, `› Un échec du moteur sur un fichier n'affecte pas les suivants`, bornes en cardinalité et en durée).
- Garder le cœur sans code natif et le contenu du dépôt hors de portée du moteur (`› Le moteur d'analyse n'embarque aucun code natif et ne reçoit que le contenu`, `› Le module de grammaires embarqué correspond à l'empreinte versionnée`).

**Hors objectifs :**
- Résoudre des relations entre fichiers pour ces langages.
- Atteindre la précision sémantique d'un compilateur : tree-sitter est syntaxique.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Où se place l'analyseur par grammaire et que charge-t-il ? | Projets et indexation, Composition et CLI, Distribution et CI | `multi-language-structure › Un fichier d'un langage doté d'une grammaire produit des symboles`, `› Java reste analysé par l'analyseur embarqué existant` | `docs/developer/multi-language.md#openspec-multi-language-structure`, arc42 §5 |
| Séquence nominale et erreurs | UML | Que devient un fichier quand l'analyse réussit, dépasse une borne ou échoue ? | Projets et indexation, Persistance | les cinq exigences de repli et de bornes | `docs/developer/multi-language.md#openspec-multi-language-structure` |
| Domaine | UML | Quels types portent une grammaire et son extraction ? | Projets et indexation | `› Un fichier d'un langage doté d'une grammaire produit des symboles`, `› Un langage sans grammaire ne reçoit aucun symbole` | `docs/developer/multi-language.md#openspec-multi-language-structure` |
| États | UML | Quel est le cycle de vie d'une instance du moteur ? | Projets et indexation | `› Un échec du moteur sur un fichier n'affecte pas les suivants` | `docs/developer/code-intelligence.md` |
| Persistance | entité-relation | Non applicable : les symboles vont dans la table `symbols` existante avec la colonne de provenance existante ; aucune migration. | | | |
| Packages | organigramme | Quelle arête de package le nouvel analyseur ajoute-t-il ? | Projets et indexation, Composition et CLI | `› Java reste analysé par l'analyseur embarqué existant` | `docs/architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md` (une entrée ajoutée) |
| Activité | organigramme | Comment un fichier est-il aiguillé vers un analyseur ou vers le niveau lexical ? | Projets et indexation | les exigences de bornes et de repli | `docs/developer/multi-language.md#openspec-multi-language-structure` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, outil ou endpoint n'est ajouté ; `inspect` gagne une clé. | | | |
| Déploiement | C4 | Que contient désormais le JAR autonome ? | Distribution et CI | `› Le moteur d'analyse n'embarque aucun code natif et ne reçoit que le contenu`, `› Le module de grammaires embarqué correspond à l'empreinte versionnée` | `docs/architecture/arc42/07-vue-deploiement.md` (nom du fichier à confirmer à la tâche 7.2) |
| Contexte externe | C4 | Non applicable à l'exécution : le moteur n'appelle aucun système externe. Les dépôts des grammaires n'interviennent qu'à la construction du module, décrite dans `docs/developer/ci-and-supply-chain.md`. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph composition["Composition et CLI"]
        factory["NexusApplicationFactory"]
    end
    subgraph indexation["Projets et indexation"]
        publisher["IndexDocumentPublisher (existant)"]
        port["LanguageAnalyzer (port existant)"]
        java["JavaParserLanguageAnalyzer (existant)"]
        md["MarkdownLanguageAnalyzer (existant)"]
        ts["GrammarLanguageAnalyzer (cible)"]
        pool["GrammarEnginePool (cible)"]
        queries["Requêtes de définitions par langage (cible, ressources)"]
    end
    subgraph distribution["Distribution et CI"]
        wasm["Module de grammaires WebAssembly (cible, ressource)"]
        anchor["config/tool-integrity.properties (existant)"]
    end
    factory -->|enregistre, Java d'abord| port
    publisher --> port
    port --> java
    port --> md
    port -.-> ts
    ts -.-> pool
    ts -.-> queries
    pool -.->|charge| wasm
    anchor -.->|empreinte vérifiée au build| wasm
```

Trait plein : existant ; pointillé : ajouté. `GrammarLanguageAnalyzer` est enregistré après `JavaParserLanguageAnalyzer`, de sorte qu'un `.java` n'atteint jamais le nouvel analyseur.

### Vue de packages (organigramme, adaptation du diagramme de packages UML)

```mermaid
flowchart TD
    application["application"]
    index["index"]
    indexjava["index.java"]
    indexgrammar["index.grammar (cible)"]
    security["security"]
    application --> indexjava
    application -.->|cible| indexgrammar
    indexjava --> index
    indexgrammar -.->|cible| index
    indexgrammar -.->|cible| security
```

Adaptation : organigramme. Les arêtes en pointillé sont à ajouter à la matrice d'ARCH-0092 et à `CoreDependencyMatrix` ; `index.grammar` suit le modèle d'`index.java` (seule la composition le référence).

### Vue de déploiement (C4)

```mermaid
C4Deployment
    title JAR autonome après le changement
    Deployment_Node(poste, "Poste local ou conteneur", "Windows ou Linux") {
        Deployment_Node(jvm, "JVM", "Java 21") {
            Container(cli, "nexus-context-engine-cli.jar", "Java", "Cœur, analyseurs, runtime WebAssembly en Java pur, module de grammaires en ressource")
        }
        ContainerDb(home, "NEXUS_HOME", "SQLite et Lucene", "Stockage privé")
    }
    Rel(cli, home, "Lit / écrit")
```

Aucun processus, port ni bibliothèque native n'est ajouté : le module de grammaires est une ressource du JAR, exécutée dans la JVM.

## Modèle de domaine et invariants

```mermaid
classDiagram
    class LanguageAnalyzer {
        <<interface>>
        +supports(Path file) boolean
        +analyze(Path root, Path file, String content) AnalysisResult
    }
    class GrammarLanguageAnalyzer {
        +supports(Path file) boolean
        +analyze(Path root, Path file, String content) AnalysisResult
    }
    class GrammarLanguage {
        <<enumeration>>
        +String languageId
        +String definitionsQuery
    }
    class GrammarEnginePool {
        +borrow() GrammarEngine
        +discard(GrammarEngine engine)
    }
    class AnalysisLimits {
        <<record>>
        +int maxSymbolsPerFile
        +int maxRelationsPerFile
    }
    LanguageAnalyzer <|.. GrammarLanguageAnalyzer
    GrammarLanguageAnalyzer --> GrammarLanguage
    GrammarLanguageAnalyzer --> GrammarEnginePool
    GrammarLanguageAnalyzer --> AnalysisLimits
```

- [Décision] `GrammarLanguage` est la liste fermée des langages dotés d'une grammaire ; elle associe un identifiant de `SourceLanguage` à une grammaire du module et à sa requête de définitions. Un langage absent de cette liste ne produit aucun symbole.
- [Décision] Correspondance des genres : définition de type → `CLASS`, `INTERFACE`, `ENUM` ou `TYPE` selon le nœud ; fonction ou méthode → `METHOD` ; constructeur quand la grammaire le distingue → `CONSTRUCTOR`. Table par langage versionnée avec la requête.
- [Décision] Nom qualifié : chemin relatif du fichier, puis la chaîne des définitions englobantes, puis le nom. Cette forme est stable, ne prétend pas reproduire le système de modules du langage, et reste unique dans le fichier.
- [Décision] Provenance : `tree-sitter` (constante), distincte de `javaparser`, `scip`, `jdt` et `minos`.
- Invariants : plage de lignes valide et dans le fichier (`CodeSymbol.isWithinLineCount`) ; un fichier produit soit tous ses symboles, soit aucun (pas de liste tronquée) ; même contenu et même module, mêmes symboles dans le même ordre (tri par ligne de début, puis nom qualifié).

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    participant Publisher as IndexDocumentPublisher
    participant Analyzer as GrammarLanguageAnalyzer
    participant Pool as GrammarEnginePool
    participant Engine as Instance du moteur
    participant Store as Session SQLite
    Publisher->>Analyzer: analyze(racine, fichier, contenu vérifié)
    Analyzer->>Pool: borrow()
    Pool-->>Analyzer: instance
    Analyzer->>Engine: analyser(contenu, grammaire, délai D)
    alt analyse terminée dans les bornes
        Engine-->>Analyzer: définitions
        Analyzer-->>Publisher: AnalysisResult(symboles)
    else plus de N symboles
        Analyzer-->>Publisher: AnalysisResult vide et diagnostic de borne
    else délai D dépassé
        Analyzer->>Pool: discard(instance)
        Analyzer-->>Publisher: AnalysisResult vide et diagnostic de délai
    else échec du moteur
        Analyzer->>Pool: discard(instance)
        Analyzer-->>Publisher: AnalysisResult vide et diagnostic d'échec
    end
    Publisher->>Store: fichier, symboles éventuels
    Note over Publisher,Store: le document lexical est écrit dans tous les cas
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["fichier modifié, contenu vérifié"] --> B{"langage java ?"}
    B -- oui --> C["JavaParserLanguageAnalyzer"]
    B -- non --> D{"langage dans GrammarLanguage ?"}
    D -- non --> E["aucun symbole, niveau lexical"]
    D -- oui --> F["analyse par grammaire sous délai D"]
    F --> G{"terminée sans échec ?"}
    G -- non --> H["instance écartée, diagnostic, niveau lexical"]
    G -- oui --> I{"symboles ≤ N ?"}
    I -- non --> J["diagnostic de borne, niveau lexical"]
    I -- oui --> K["symboles triés, provenance tree-sitter"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML.

## États et transitions

```mermaid
stateDiagram-v2
    [*] --> Disponible: instance créée par le pool
    Disponible --> Empruntee: borrow
    Empruntee --> Disponible: analyse terminée, instance rendue
    Empruntee --> Ecartee: délai dépassé ou échec
    Ecartee --> [*]: mémoire du module libérée
```

Une instance écartée n'est jamais réutilisée ; le pool en crée une nouvelle à l'emprunt suivant.

## Contrats d'interface

- [Décision] Aucun contrat de recherche ou de contexte ne change : les symboles `tree-sitter` empruntent les sorties existantes (`qualifiedName`, `signature`, redigés à la sortie, `openspec/specs/public-output-projection/spec.md`).
- [Décision] `inspect` : clé ajoutée `symbolsByLanguage`, objet trié par identifiant de langage ; un langage présent dans `filesByLanguage` y figure toujours, avec 0 s'il n'a pas de symbole.
- [Décision] Configuration : une variable `NEXUS_STRUCTURE_ANALYSIS_TIMEOUT_MILLIS` (nom proposé), résolue dans la composition root (ARCH-0086), bornée par un plafond dur ; valeur par défaut fixée à la tâche 1.3.
- Diagnostics du rapport d'indexation, en français, par fichier : borne de symboles, délai dépassé, échec du moteur. Ils passent par `PublicDiagnosticPolicy` (chemin relatif, pas de trace).

## Persistance et intégrité

Non applicable pour le schéma : table `symbols` et colonne de provenance existantes. Les contraintes `start_line >= 1` et `end_line >= start_line` (V005) s'appliquent aux nouveaux symboles.

## Transactions, concurrence et idempotence

- [Décision] Une instance du moteur n'est jamais partagée entre fils (contrainte de la bibliothèque, source externe citée) : le pool en prête une par analyse. Taille du pool bornée par `NEXUS_MAX_CONCURRENT_INDEXING`.
- Idempotence : réanalyser un fichier inchangé donne les mêmes symboles ; l'incrémental ne réanalyse que les fichiers modifiés.

## Sécurité et isolation

- [Décision] Le contenu d'un dépôt est non fiable (SEC-0094). Le code C de tree-sitter et des grammaires s'exécute dans le bac à sable WebAssembly : une faute mémoire reste dans la mémoire linéaire du module et se traduit par un échec de l'instance, pas par un plantage de la JVM. C'est le critère qui a fait écarter la liaison JNI au cadrage.
- [Décision] Le moteur n'accorde au module ni répertoire, ni socket, ni variable d'environnement, ni horloge au-delà du strict nécessaire ; il lui transmet le contenu par sa mémoire.
- [Décision] Le contenu transmis est le contenu lu par `SafeFileIO` et vérifié par SHA-256 ; le moteur n'ouvre aucun fichier lui-même.
- [Décision] Les noms et signatures extraits sont redigés à la sortie comme toute métadonnée de symbole (`openspec/specs/public-output-projection/spec.md`, « Les métadonnées de symbole sont redigées à la sortie »).
- Intégrité : empreinte SHA-256 du module dans `config/tool-integrity.properties`, contrôlée au build et couverte par `scripts/release/test-tool-integrity-anchors.sh`.

## Erreurs et reprise

Trois diagnostics par fichier, aucun n'échoue l'indexation. Un module absent ou d'empreinte inattendue au démarrage est une erreur de composition : l'application refuse de démarrer l'analyse par grammaire et le dit, plutôt que d'indexer sans structure en silence.

## Observabilité

`symbolsByLanguage` dans `inspect` ; diagnostics du rapport ; journal `WARNING` à chaque instance écartée, sans contenu de fichier.

## Performance et mesure

- [Décision] Critères d'acceptation fixés par le mainteneur le 27/12/2026, avant toute mesure. Durée et mémoire comparent la même indexation du dépôt de référence avec et sans l'analyseur ; la taille compare les deux JAR :

  | Mesure | Écart admis |
  |---|---|
  | Durée d'indexation | +25 % au plus |
  | Pic mémoire | +20 % au plus |
  | Taille du JAR autonome | +30 Mio au plus |

  Aucun critère propre n'est fixé pour le débit d'analyse : il est relevé, et la durée d'indexation en tient lieu.
- [Question] Débit d'analyse du moteur en WebAssembly sur JVM : non mesuré. Le groupe 1 des tâches le mesure sur le dépôt de référence, en mesures alternées avec et sans l'analyseur (règle AUD-PRF-03 de `openspec/config.yaml`), avant toute intégration.
- [Question] Taille ajoutée au JAR par le runtime et le module : à relever au groupe 1, puis à comparer au critère ci-dessus.
- Aucun budget existant n'est modifié par ce design.

## Compatibilité, migration et retour arrière

- Un projet déjà indexé garde ses symboles actuels ; les fichiers inchangés ne sont pas réanalysés. Pour obtenir les symboles des autres langages : `index --rebuild`. Annoncé en note de version.
- Retour arrière : retirer l'analyseur de la composition ; les symboles `tree-sitter` déjà en base disparaissent à la reconstruction suivante. Aucune migration.
- Mise à jour d'une grammaire : nouveau module, nouvelle empreinte, et les symboles peuvent changer ; la reconstruction est conseillée, pas imposée.

## Étude du groupe 1 (relevé du 31/12/2026, au commit `affa8534`)

### Bibliothèques

| Composant | Coordonnées | Version (date) | Licence | JDK |
|---|---|---|---|---|
| `treesitter4j` | `io.roastedroot:treesitter4j` | 0.1.1 (07/12/2026) | Apache-2.0 | 17 |
| Endive | `run.endive:runtime`, `wasm`, `wasi`, `compiler`, `build-time-compiler` | 1.3.1 (10/12/2026) | Apache-2.0 | 21 vérifié |

Sources : <https://github.com/roastedroot/treesitter4j>, <https://repo1.maven.org/maven2/io/roastedroot/treesitter4j/0.1.1/>, <https://repo1.maven.org/maven2/run/endive/>.

`treesitter4j` 0.1.1 prend en charge les requêtes tree-sitter, mais ne convient pas tel quel :

- ses sept grammaires (JSON, Java, Properties, HTML, XML, Markdown, YAML) ne comptent ni Python ni TypeScript ;
- son POM tire `com.github.jnr:jffi` avec son classificateur `native` et les exécuteurs `redline`, ce que l'exigence « aucun code natif » refuse.

NEXUS construirait donc son module sur Endive seul.

### Grammaires

Crates publiées sur <https://crates.io> pour toute la liste cible, sous licence MIT (Apache-2.0 pour Elixir) : Python 0.25.0, TypeScript et TSX 0.23.2, JavaScript 0.25.0, Kotlin (`kotlin-ng`) 1.2.0, Go 0.25.0, Rust 0.24.2, C 0.24.2, C++ 0.23.4, C# 0.25.2, PHP 0.26.0, Ruby 0.23.1, Swift 0.7.8, Scala 0.26.15, Bash 0.25.1, PowerShell 0.26.6, Lua 0.5.0, Dart 0.3.0, Elixir 0.3.5, SQL (`sequel`) 0.3.13.

Compilation en WebAssembly vérifiée pour Python, TypeScript et TSX seulement (tree-sitter 0.27.3, wasi-sdk 33, rustc 1.101.0). La compilation et les requêtes de définitions des autres langages ne sont pas vérifiées.

### Mesures

Machine : AMD Ryzen 7 5700G, 48 Go, Windows 10, Java 21.0.13.1. Prototype hors du cœur, un seul fil, sans écriture des symboles ; module Python et TypeScript compilé à l'avance en classes Java, avec découpage des grandes méthodes. Le prototype est sur la branche locale `mesure/structure-multi-langage`, non fusionnée.

| Corpus | Fichiers Python et TypeScript | Analyse à froid | Indexation actuelle | Surcoût de durée estimé |
|---|---|---|---|---|
| NEXUS | 51 (493 Ko), 631 définitions | 3,8 s | 39,2 s | environ +10 % |
| Bibliothèque standard Python 3.13 | 1 753 (33 Mo), 76 984 définitions | 57,5 s | 65,7 s | environ +88 % |
| `zod` (`43ef1883`) | 518 (3,7 Mo), 4 471 définitions | 16,8 à 17,1 s | 29,6 s | environ +57 % |

- Aucun échec d'analyse. Fichier le plus long : 1,0 s (TypeScript de 101 Ko, à froid).
- Débit à froid : 0,13 à 0,57 Mo/s. Avec une compilation au chargement et trois passes : jusqu'à 0,66 Mo/s, et `zod` en 9,3 s à la première passe (+31 %). L'écart avec la compilation à l'avance sur TypeScript n'est pas expliqué.
- Sans découpage des grandes méthodes, les analyseurs lexicaux sont interprétés et le débit tombe à 0,16 Mo/s. Une fonction de compilation des requêtes (`regex_syntax`) reste interprétée.
- Mémoire : le processus du prototype culmine à 380 à 400 Mo, contre 98 Mo pour la JVM et le moteur sans fichier, avec un tas sous 256 Mo. L'indexation actuelle culmine à 620 à 680 Mo. Le pic cumulé n'est pas mesuré ; le surcoût peut dépasser les +20 % admis.
- Taille : environ 1,5 Mo (classes et données compilées 1,0 Mo, moteur 0,5 Mo), pour les grammaires Python et TypeScript. Bien sous les 30 Mio ; la taille avec les autres grammaires n'est pas mesurée.

**Lecture au regard des critères du 27/12/2026** : le critère de durée est tenu sur NEXUS, qui compte peu de Python et de TypeScript, et ne l'est pas sur un projet écrit dans ces langages. Pistes non mesurées : analyse parallèle des fichiers, liaison native dans un sous-processus.

**Analyse en parallèle** (même machine, 8 cœurs et 16 fils matériels ; une instance du moteur par fil, création comprise ; deux essais par cas, à froid). Durée ajoutée : analyse rapportée à l'indexation actuelle.

| Fils | NEXUS | `zod` | Bibliothèque standard Python |
|---|---|---|---|
| 1 | 4,3 à 5,3 s (+11 à +14 %) | 16,6 à 16,8 s (+57 %) | 64,6 à 64,8 s (+98 %) |
| 2 | 3,6 à 3,8 s (+9 à +10 %) | 11,5 à 11,7 s (+39 %) | 46 à 51 s (+71 à +78 %) |
| 4 | 3,0 à 3,3 s (+8 %) | 8,2 à 8,6 s (+28 %) | 22,9 à 24,0 s (+35 à +37 %) |
| 8 | 3,1 à 3,4 s (+8 à +9 %) | 6,9 à 7,2 s (+23 à +24 %) | 15,5 à 16,0 s (+24 %) |

- Le critère de durée n'est tenu sur les trois projets qu'avec 8 fils, à un point près, sans l'écriture des symboles. À 4 fils, il est dépassé sur `zod` et sur la bibliothèque standard.
- Le pic mémoire du prototype monte à 700 à 850 Mo sur les deux gros projets à 8 fils (un essai à 1,46 Go), contre 620 à 680 Mo pour l'indexation actuelle. Le critère de +20 % reste non tranché et risque d'être dépassé.
- L'indexation analyse les fichiers un par un (`IndexDocumentPublisher`) : le parallèle demande de modifier ce traitement, hors du périmètre actuel du change.

[Proposition] Délai par fichier par défaut : 30 s. Un fichier à la borne d'indexation (8 Mio) prendrait 15 à 60 s aux débits mesurés. L'interruption d'une analyse en cours par le moteur n'est pas vérifiée.

## Décisions

- [Décision] **Arrêt du change, décidé par le mainteneur le 31/12/2026** au vu de l'Étude du groupe 1 : le moteur mesuré ne tient pas les critères du 27/12/2026 de façon fiable (durée tenue à un point près avec 8 fils, dépassée en dessous ; mémoire non tranchée, avec risque de dépassement). Aucun ADR n'est rédigé, aucune dépendance ajoutée. Le repli (liaison native isolée dans un sous-processus) reste à étudier si le besoin est avéré ; aucun change n'est ouvert. `relations-autres-langages`, qui en dépend, est clos avec lui.
- [Décision] Moteur : tree-sitter en WebAssembly sur un runtime Java pur, choisi par le mainteneur le 25/12/2026 parmi trois options. Écartées : liaison JNI (`tree-sitter-ng`), mûre et riche en grammaires, mais code natif exécuté sur un contenu non fiable dans la JVM, et une bibliothèque par plateforme dans un JAR autonome ; `universal-ctags` en outil externe, qui ne donne rien par défaut et aucune relation ; liaison officielle `jtreesitter`, qui exige JDK 22.
- [Décision] ADR « Extraire la structure des langages par tree-sitter compilé en WebAssembly », au prochain numéro d'ADR libre, statut « proposée » jusqu'à la mesure ; il complète BE-0096 et cite ARCH-0080 (port et provenance), GEN-0031 (JAR autonome) et SEC-0094.
- [Décision] Cherché avant d'ajouter une dépendance : JDK 21 (aucun analyseur multi-langage) ; JavaParser 3.29.0 (`pom.xml:43`, Java seulement) ; Lucene (aucun) ; port `CodeIndexImporter` et SCIP (demandent un outil externe par langage, donc rien par défaut). La solution vit dans une dépendance absente : l'ajout a été arbitré par le mainteneur, sous la condition de mesure du groupe 1.
- [Proposition] Source du module : d'abord la bibliothèque publiée si elle existe et couvre les requêtes ; sinon un module construit par NEXUS (répertoire `packaging/grammars/`, workflow dédié, chaîne épinglée par empreinte).

## Risques / Compromis

- [Risque] Bibliothèque jeune, peu de grammaires fournies → la mesure du groupe 1 décide ; repli documenté (liaison native dans un sous-processus isolé, autre change).
- [Risque] Chaîne Rust et WASI à maintenir par une seule personne → workflow reproductible, versions épinglées, reconstruction seulement à la mise à jour d'une grammaire.
- [Risque] Débit insuffisant → critères fixés avant la mesure ; l'analyse reste désactivable par configuration si le mainteneur le décide.
- [Risque] Grammaire incorrecte ou requête incomplète pour un langage → symboles manquants, jamais inventés ; corpus de test par langage.
- [Risque] Licences des grammaires → gate légal #55 avant la fusion.

## Stratégie de vérification

- Tests à écrire : un test par langage de la liste (fichier d'exemple → symboles attendus), bornes `N` et `N + 1`, délai, échec isolé, absence de symbole pour `text`, non-duplication Java, statistiques, contenu du JAR, capacités du module, empreinte.
- Tests existants à garder verts : `MultiLanguageIndexingIntegrationTest`, `CoreArchitectureTest` (matrice mise à jour), tests de parité, `scripts/release/test-tool-integrity-anchors.sh`.
- Contrôles : `archgate check --base HEAD`, `bash .claude/scripts/contracts.sh`, `scripts/openspec/check-mermaid.mjs`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `multi-language-structure › Un fichier d'un langage doté d'une grammaire produit des symboles` | Classe et fonction Python ; Symbole trouvé par la recherche de symboles ; Fragment symbolique en contexte | Composants, Domaine | 3.1, 3.2, 3.3 | test non écrit |
| `multi-language-structure › Java reste analysé par l'analyseur embarqué existant` | Fichier Java | Composants, Activité | 3.4 | test non écrit |
| `multi-language-structure › Un langage sans grammaire ne reçoit aucun symbole` | Langage générique | Domaine, Activité | 3.4 | test non écrit |
| `multi-language-structure › Un fichier syntaxiquement invalide n'échoue pas l'indexation` | Fichier tronqué | Séquence | 4.1 | test non écrit |
| `multi-language-structure › L'analyse structurelle d'un fichier est bornée en cardinalité` | À la borne ; Au-delà de la borne | Séquence, Activité | 4.2 | test non écrit |
| `multi-language-structure › L'analyse structurelle d'un fichier est bornée en durée` | Analyse trop longue | Séquence, États | 4.3 | test non écrit |
| `multi-language-structure › Un échec du moteur sur un fichier n'affecte pas les suivants` | Échec isolé | États | 4.4 | test non écrit |
| `multi-language-structure › Les statistiques d'index donnent le nombre de symboles par langage` | Projet à deux niveaux | Contrats d'interface | 5.1 | test non écrit |
| `multi-language-structure › Le moteur d'analyse n'embarque aucun code natif et ne reçoit que le contenu` | Contenu du JAR autonome ; Capacités accordées au module ; Tentative d'accès par le module | Déploiement, Sécurité et isolation | 2.3, 6.1 | test non écrit |
| `multi-language-structure › Le module de grammaires embarqué correspond à l'empreinte versionnée` | Empreinte conforme ; Module modifié | Sécurité et isolation | 2.2 | test non écrit |

## Questions ouvertes

Aucune qui puisse attendre : les quatre questions de `proposal.md` conditionnent l'approche et sont résolues par le groupe 1 des tâches avant toute implémentation.
