# Design

**Profil :** complet (changement fonctionnel).

## Contexte

- [Existant vérifié] `SemanticIndexingService.vectorize` redige chaque document une fois, construit un texte d'embedding par document, regroupe les textes en lots dont le cumul ne dépasse pas `maxEmbeddingChars`, appelle le fournisseur, puis produit un `SemanticVectorDocument` par document (`core/src/main/java/com/nexus/search/semantic/SemanticIndexingService.java:151-201`).
- [Existant vérifié] Le texte d'embedding commence par un en-tête « `path:` », « `language:` », « `symbols:` » puis prend le préfixe du contenu redigé qui tient dans la fenêtre (`SemanticIndexingService.java:231-248`).
- [Existant vérifié] Le document reçu porte déjà ses symboles (`SearchDocument.symbols()`, lu en `:236-240`), donc leurs lignes de début.
- [Existant vérifié] `LuceneSemanticSearchIndex` écrit un document par chemin, avec un champ vectoriel cosinus, et interroge par plus proches voisins (`core/src/main/java/com/nexus/search/semantic/lucene/LuceneSemanticSearchIndex.java:321-324`, `:363`).
- [Existant vérifié] `SemanticSearchStrategy` vérifie la compatibilité de l'index (empreinte canonique, modèle, profil) ; un index incompatible ne rend aucun candidat sémantique et la recherche continue sans lui (`core/src/main/java/com/nexus/search/semantic/SemanticSearchStrategy.java:125-139`).
- [Existant vérifié] Un fichier au-dessus du seuil plein sans ligne correspondante est servi par ses 40 premières lignes (`core/src/main/java/com/nexus/context/ContextFragmentFactory.java:288`).
- [Existant vérifié] `MarkdownLanguageAnalyzer` ne produit aucun symbole pour les titres (`core/src/main/java/com/nexus/index/markdown/MarkdownLanguageAnalyzer.java`).

## Objectifs / Hors objectifs

**Objectifs :**
- Couvrir tout le contenu d'un fichier (`semantic-embedding-indexing › Un document plus long que la fenêtre d'embedding est découpé en segments`).
- Couper aux bons endroits (`› Les frontières des segments suivent la structure du document`).
- Garder un classement par fichier et dire où regarder (`› Un fichier figure au plus une fois dans les résultats sémantiques`, `context-file-fragments › Sans correspondance, les quarante premières lignes sont servies`).
- Borner le coût (`semantic-embedding-indexing › Le nombre de segments d'un fichier est borné`).

**Hors objectifs :**
- Changer le modèle, le fournisseur ou la fusion des rangs.
- Introduire un recouvrement entre segments.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Où le découpage s'insère-t-il entre le document et l'index vectoriel ? | Recherche et classement, Contexte | `semantic-embedding-indexing › Un document plus long que la fenêtre d'embedding est découpé en segments` | `docs/developer/semantic-search.md#openspec-semantic-embedding-indexing` |
| Séquence nominale et erreurs | UML | Comment un document long est-il indexé, puis retrouvé avec sa plage ? | Projets et indexation, Recherche et classement | `› Un fichier figure au plus une fois dans les résultats sémantiques`, `› Le nombre de segments d'un fichier est borné` | `docs/developer/semantic-search.md#openspec-semantic-embedding-indexing` |
| Domaine | UML | Quels records gagnent une plage de lignes ? | Recherche et classement, Contexte | `› Un fichier figure au plus une fois dans les résultats sémantiques` | `docs/developer/semantic-search.md#openspec-semantic-embedding-indexing` |
| États | UML | Non applicable : le cycle de vie de l'index sémantique (compatible, incompatible, reconstruit) existe et n'est pas modifié ; seul l'identifiant de profil change. | | | |
| Persistance | entité-relation | Non applicable : l'index vectoriel est un dérivé Lucene, sans table SQLite ; sa forme est décrite dans « Persistance et intégrité ». | | | |
| Packages | organigramme | Non applicable : la plage de lignes d'un candidat passe par `search.candidate`, déjà importé par `context` et `context.model` (`docs/architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md:45-46`). | | | |
| Activité | organigramme | Comment les frontières d'un segment sont-elles choisies ? | Recherche et classement | `› Les frontières des segments suivent la structure du document` | `docs/developer/semantic-search.md#openspec-semantic-embedding-indexing` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus ni port ne change ; le fournisseur d'embeddings reste celui configuré. | | | |
| Contexte externe | C4 | Non applicable : le contrat avec le fournisseur d'embeddings (`/api/embed` par lot) est inchangé ; seul le nombre d'appels augmente. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph semantique["Recherche et classement (search.semantic)"]
        service["SemanticIndexingService (existant)"]
        segmenter["DocumentSegmenter (cible)"]
        provider["EmbeddingProvider (port existant)"]
        index["LuceneSemanticSearchIndex (existant)"]
        strategy["SemanticSearchStrategy (existant)"]
    end
    subgraph contexte["Contexte"]
        factory["ContextFragmentFactory (existant)"]
    end
    service -.->|segments| segmenter
    service --> provider
    service -->|un document par segment| index
    strategy -->|plus proches voisins| index
    strategy -.->|candidat avec plage| factory
```

Trait plein : existant ; pointillé : ajouté ou modifié.

## Modèle de domaine et invariants

```mermaid
classDiagram
    class DocumentSegment {
        <<record>>
        +LineRange lines
        +String header
        +String content
    }
    class SemanticVectorDocument {
        <<record>>
        +String relativePath
        +FileCategory category
        +String excerpt
        +int startLine
        +int endLine
        +float[] vector
    }
    class SemanticSearchHit {
        <<record>>
        +String relativePath
        +FileCategory category
        +String excerpt
        +double score
        +int startLine
        +int endLine
    }
    class SearchCandidate {
        <<record>>
        +String id
        +CandidateType type
        +Path path
        +LineRange semanticRange
    }
    class LineRange {
        <<record>>
        +int startLine
        +int endLine
    }
    DocumentSegment ..> SemanticVectorDocument : vecteur du segment
    SemanticVectorDocument ..> SemanticSearchHit : meilleur segment du fichier
    SemanticSearchHit ..> SearchCandidate : plage transmise
    DocumentSegment --> LineRange
    SearchCandidate --> "0..1" LineRange
```

`SearchCandidate` porte aussi `symbol`, `excerpt` et `signals`, inchangés. `LineRange` est dans `search.candidate` ; `search.semantic.lucene` n'importe pas ce package (ARCH-0092), donc les records du port d'index portent deux entiers.

Sites d'appel de production (tâche 2.1) : `SemanticVectorDocument` est construit par `SemanticIndexingService` ; `SemanticSearchHit` par `LuceneSemanticSearchIndex` ; `SearchCandidate` par `SemanticSearchStrategy`, `CandidateMerger` et `GitRecencyCandidateEnricher`, qui transmettent la plage, et par `LuceneFileSearchStrategy`, `SymbolSearchStrategy` et `GraphCandidateEnricher`, sans plage, par le constructeur à six arguments. Les autres sites sont des tests de `core`, `adapters/rest-quarkus` et `adapters/mcp-java`.

- [Décision] Un segment est une plage de lignes contiguë et son texte ; les segments d'un document sont ordonnés par ligne de début.
- [Décision] Le texte d'embedding d'un segment garde l'en-tête existant (chemin, langage) ; la ligne `symbols:` ne liste que les symboles du segment. La fenêtre `W` s'applique à l'en-tête et au contenu ensemble. L'en-tête prend au plus `W / 2`, ou la place que le contenu restant laisse libre.
- [Décision] L'extrait d'un segment est le début du contenu du segment, par la règle existante (`openspec/specs/semantic-embedding-indexing/spec.md`, « L'extrait sémantique ne normalise qu'un préfixe borné »).
- Invariants : tout caractère du contenu redigé appartient à un segment et à un seul, sous réserve de la borne `S` ; même contenu, mêmes symboles et même fenêtre, mêmes segments.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    participant Publisher as IndexDocumentPublisher
    participant Service as SemanticIndexingService
    participant Segmenter as DocumentSegmenter
    participant Provider as EmbeddingProvider
    participant Index as LuceneSemanticSearchIndex
    participant Strategy as SemanticSearchStrategy
    Publisher->>Service: applyChanges(documents, chemins supprimés)
    Service->>Service: redaction, une fois par document
    Service->>Segmenter: segments(document redigé, symboles, fenêtre W)
    alt nombre de segments ≤ S
        Segmenter-->>Service: tous les segments
    else nombre de segments > S
        Segmenter-->>Service: S premiers segments et diagnostic
    end
    loop lots de W caractères au plus
        Service->>Provider: embedAll(textes des segments)
        alt fournisseur indisponible
            Provider-->>Service: indisponibilité, reprise bornée existante
        else réponse valide
            Provider-->>Service: vecteurs
        end
    end
    Service->>Index: suppression par chemin, puis un document par segment
    Note over Service,Index: publication à la barrière de commit existante
    Strategy->>Index: plus proches voisins, sur-récupération
    Index-->>Strategy: segments notés
    Strategy->>Strategy: meilleur segment par fichier, limite appliquée aux fichiers
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["document redigé"] --> B{"en-tête + contenu ≤ W ?"}
    B -- oui --> C["un segment : lignes 1 à n"]
    B -- non --> D{"le document a des symboles ?"}
    D -- oui --> E["unités : de chaque début de symbole au suivant"]
    D -- non --> F{"Markdown ?"}
    F -- oui --> G["unités : de chaque ligne de titre à la suivante"]
    F -- non --> H["unités : lignes"]
    E --> I["regrouper les unités voisines tant que le segment tient dans W"]
    G --> I
    H --> I
    I --> J{"une unité dépasse W seule ?"}
    J -- oui --> K["la couper à des limites de ligne, puis à W pour une ligne trop longue"]
    J -- non --> L["segments ordonnés"]
    K --> L
    L --> M{"plus de S segments ?"}
    M -- oui --> N["garder les S premiers, diagnostic"]
    M -- non --> O["tous les segments"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML.

## États et transitions

Non applicable : aucun état nouveau. Un index au profil `content-v13` est incompatible, ne rend aucun candidat sémantique, et est reconstruit à l'indexation suivante (mécanisme existant).

## Contrats d'interface

- [Décision] Aucune clé de sortie publique n'est ajoutée par ce change : la plage du segment sert au choix du fragment de contexte, déjà exposé par `startLine` et `endLine` des éléments de contexte. Exposer la plage sur un résultat de recherche serait un changement de contrat public, laissé à une décision ultérieure.
- [Décision] Port `SemanticSearchIndex.search` : rend des fichiers distincts ; la sur-récupération de segments est interne à l'index. Ports examinés : `SemanticSearchIndex`, `SemanticIndexSession`, `EmbeddingProvider` (inchangé).
- [Décision] Configuration : `NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE` (nom proposé), résolue dans la composition root, bornée par un plafond dur ; 32 par défaut, 256 au plus.
- [Décision] `SemanticIndexing.Session.applyChanges` rend les diagnostics internes du lot, que `IndexDocumentPublisher` ajoute au rapport d'indexation.
- [Décision] Diagnostic de borne en français, construit sans filtre, avec le chemin relatif tel quel, comme `INDEX_REDACTION_LIMIT`. `PublicOutputProjection.index` le filtre par `PublicDiagnosticPolicy` en sortie de la CLI, de REST et de MCP. Le filtrer à la construction ferait échouer l'indexation sur un chemin que la redaction refuse, et masquerait un chemin comme `app/[id]/`.
- [Écart] Une recherche arrêtée à sa borne de requêtes n'est signalée qu'au journal. `NexusApplication.SearchOperation` et `PublicOutput.Search` n'ont aucun champ de diagnostic ; `unservedProjects` de la recherche fédérée désigne un projet non servi, pas un résultat partiel. Un canal demanderait une clé publique, hors de ce change.

## Persistance et intégrité

- [Décision] Index vectoriel : un document Lucene par segment, avec le chemin (clé de suppression inchangée : tous les segments d'un chemin sont supprimés par le terme `path`), le rang du segment, la plage de lignes, l'extrait et le vecteur.
- [Décision] Profil `content-v14` (constante `CONTENT_PROFILE_VERSION`, `SemanticIndexingService.java:28`), qui entre dans la provenance avec `maxSegmentsPerFile` : un index d'un autre profil ou d'une autre borne est incompatible et reconstruit. Aucune migration SQLite : la provenance suffit, comme pour les changements de profil précédents.

## Transactions, concurrence et idempotence

Inchangé : écritures accumulées dans la session, provenance publiée au commit, échec avant commit sans effet visible (`openspec/specs/project-indexing-pipeline/spec.md`, « Les index dérivés n'écrivent les documents que par session »). La suppression par chemin avant réécriture rend la mise à jour d'un fichier idempotente quel que soit son ancien nombre de segments.

## Sécurité et isolation

- [Décision] Le découpage s'applique au contenu déjà redigé, et la redaction reste faite une fois par document avant tout appel au fournisseur (`SemanticIndexingService.java:208-220`). Une valeur sensible ne peut pas être coupée en deux segments avant d'avoir été masquée.
- [Existant vérifié] Un document dont une valeur sensible dépasse la borne de redaction est écarté entier de l'index sémantique (`SemanticIndexingService.java:208-220`) ; il n'est pas segmenté.

## Erreurs et reprise

Aucune erreur nouvelle : la reprise des indisponibilités et l'erreur de contrat du fournisseur suivent les exigences existantes, appliquées à des lots de segments. Un dépassement de la borne `S` est un diagnostic, pas un échec.

## Observabilité

Diagnostic de borne dans le rapport d'indexation. [Proposition] Nombre de segments indexés dans les métadonnées explicables de l'indexation sémantique, si le mainteneur le souhaite (hors exigences).

## Performance et mesure

- [Existant vérifié] Débit mesuré de la qualification réelle : 79 à 179 tokens par seconde sur CPU (`docs/developer/semantic-search.md:239`). Le volume embarqué passe, sur le corpus `full` relevé le 25/12/2026, de 2,68 à 3,83 millions de caractères.
- [Décision] Borne `S` : 32 segments par fichier par défaut, plafond dur 256 (mainteneur, 25/12/2026). Distribution relevée le 25/12/2026 sur le dépôt : un fichier à 29 segments, tous les autres à 10 au plus. Ce relevé divise la taille par la fenêtre ; `openspec-traceability.md` comptait alors 347 424 caractères. Au 26/12/2026 il en compte 414 353, soit 35 fenêtres pleines, et 44 segments réels, car une coupe à un titre ou à une ligne laisse un segment plus court que la fenêtre. Il dépasse donc la borne par défaut, seul du dépôt : 282 lignes ne sont pas couvertes par l'index sémantique, et le rapport d'indexation le signale. L'index lexical les couvre.
- [Décision] Fenêtre inchangée : 12 000 caractères (mainteneur, 25/12/2026).
- [Décision] Les corpus `full` et `pr` de la qualification en CI embarquent un segment par fichier (BE-0097). L'effet du découpage complet se mesure sur le poste, avec le même modèle, à la tâche 5.1.
- [Décision] Le profil suit celui que `redaction-formats-de-configuration` a livré.
- [Décision] Recherche : au plus 16 requêtes, chacune hors des fichiers déjà trouvés et de `max(limit, ResultLimitPolicy.MAX_INTERNAL_RETRIEVAL_LIMIT)` segments au plus, puis regroupement par fichier. Une seule sur-récupération ne suffit pas : huit fichiers de 256 segments proches occuperaient ses 2 000 places.
- [Décision] Corpus `full` : `docs/developer/openspec-traceability.md` (écrit à l'archivage) et `scripts/archive/` rejoignent les exclusions permises par BE-0091 ; aucune requête ne les vise. Cette exclusion retire aussi du corpus `full` le distracteur le plus gênant : `openspec-traceability.md` entre dans le top 3 de cinq requêtes sur six dès que tous ses segments sont indexés. Il reste dans le corpus `pr`, dont les métriques ci-dessous le subissent ; les métriques `full` ne le mesurent pas. Les pages `lucene-lifecycle-qualification.md`, `arc42/09-decisions.md` et `arc42/11-risques-dette.md` perdent leurs doublons, de même que `docs/developer/README.md`, `risks/register.md` et `arc42/07-vue-deploiement.md`. Le plafond ne change pas.

### Relevé du 26/12/2026 (tâches 5.1 et 5.2)

Conditions : Windows 10, RTX 3060, Ollama 0.40.25 local, `qwen3-embedding:0.6b`, 1 024 dimensions, `RealSemanticSearchBenchmarkTest`, six requêtes. Les cas (a) à (d) lisent le même corpus `pr` (116 fichiers, commit `a88eb577`). La durée est celle de l'indexation, une exécution par cas.

| Cas (corpus `pr` de `a88eb577`) | Segments | Indexation | Index vectoriel | recallAt3 | hitAt3 | mrrAt3 |
|---|---:|---:|---:|---:|---:|---:|
| seuil | | | | 0,25 | 0,33 | 0,20 |
| (a) code de `main`, un vecteur par fichier | 116 | 32,3 s | 507 Ko | 0,389 | 0,833 | 0,667 |
| (b) ce change, un segment par fichier | 116 | 23,1 s | 508 Ko | 0,306 | 0,667 | 0,472 |
| (c) ce change, 32 segments (valeur livrée) | 215 | 39,2 s | 935 Ko | 0,306 | 0,667 | 0,444 |
| (c) ce change, tous les segments (borne 256) | 227 | 39,8 s | 986 Ko | 0,306 | 0,667 | 0,444 |
| (d) tous les segments, fenêtre de 6 000 | 394 | 40,8 s | 1 702 Ko | 0,278 | 0,500 | 0,389 |

Une seconde exécution de (a) et de (b) rend les mêmes métriques, en 22,1 s et 20,7 s : l'écart de durée entre (a) et (b) vient du chargement du modèle.

| Ce que la CI exécute (un segment par fichier) | Fichiers | Indexation | recallAt3 | hitAt3 | mrrAt3 |
|---|---:|---:|---:|---:|---:|
| corpus `pr` de ce change | 116 | 30,6 s | 0,361 | 0,667 | 0,472 |
| corpus `full`, code et arbre de `a88eb577` | 576 | 116,0 s | 0,444 | 1,000 | 0,556 |
| corpus `full` de ce change | 576 | 115,4 s | 0,361 | 0,833 | 0,556 |

Lecture :

- Aucune métrique ne passe sous son seuil. Toutes baissent ou stagnent sur ce banc : le découpage n'y apporte pas de gain mesuré.
- Entre (a) et (b), une requête sort du top 3 (`git-context.md`, premier avec (a)) et une autre perd un rang. Le seul changement du texte embarqué est l'endroit de la coupe d'un fichier long et la liste de symboles de son en-tête. Couper à une ligne au lieu d'un titre, ou retirer les blancs de fin, déplace les mêmes rangs sans gain : sur six requêtes, le banc est sensible à la fin du texte. Aucun réglage n'a été retenu pour le satisfaire.
- Entre (b) et (c), `openspec-traceability.md`, le fichier le plus découpé, entre dans le top 3 de cinq requêtes sur six au lieu d'une : un fichier long et générique a autant de chances que de segments d'être proche d'une requête. Le banc ne vise que des sujets traités au début des fichiers ; il ne mesure pas le gain attendu : retrouver le fichier et le segment d'un sujet tardif, couvert par `SemanticSearchStrategyTest` et `SemanticSegmentationIntegrationTest`.
- La fenêtre de 6 000 caractères est moins bonne sur les trois métriques. La valeur livrée reste 12 000.

Indexation complète du dépôt par la CLI (`index --rebuild`, 1 133 fichiers de `a88eb577`, une exécution) :

| Cas | Durée | Index vectoriel |
|---|---:|---:|
| sémantique désactivé | 152,5 s | |
| code de `main` | 248,8 s | 4,79 Mo |
| ce change, un segment par fichier | 220,2 s | 4,79 Mo |
| ce change, 32 segments (valeur livrée) | 276,3 s | 6,08 Mo |
| ce change, 256 segments | 295,1 s | 6,13 Mo |

Avec la valeur livrée, un seul fichier dépasse la borne : `docs/developer/openspec-traceability.md`, 282 lignes non couvertes, signalées dans le rapport d'indexation.

Copie durable de ce relevé : `docs/project/history/decoupage-semantique-mesures-2026-12-26.md`.

### Budget nécessaire pour servir un segment entier

Un segment n'a qu'un vecteur, qui ne dit pas où est le sujet : le contexte sert le segment depuis sa première ligne, et `BudgetedContextSelector` donne à un fragment au plus la moitié du budget de tâche (budget demandé moins instructions, skills et Git retenus). `HeuristicTokenEstimator` compte 3,5 caractères par token.

| Cas | Caractères | Tokens | Budget de tâche minimal |
|---|---:|---:|---:|
| segment de 12 000 caractères, fins de ligne LF | 12 000 | 3 429 | 6 858 |
| segment de `SemanticSegmentationIntegrationTest` (lignes 613 à 901), LF | 11 251 | 3 215 | 6 430 |
| même segment servi sous Windows (fins de ligne CRLF) | 11 539 | 3 297 | 6 594 |

Le minimum exact est le double des tokens du segment : `aBudgetOfTwiceTheSegmentServesItWholeWithTheSubjectAtItsEnd` le vérifie à N et à N - 1. Le budget par défaut est de 2 000 tokens en CLI, en REST et en MCP (`ContextBudgetPolicy.DEFAULT_CONTEXT_TOKEN_BUDGET`) : aucun canal ne sert par défaut plus de 1 000 tokens d'un segment, soit environ 3 500 caractères. En fédéré, le budget candidat d'un projet est au plus trois fois sa part du budget global : le minimum croît avec le nombre de projets au-delà de trois. Ni la fenêtre ni le budget par défaut ne changent ici.
- Mesure de qualité : seuils existants de la qualification réelle (`openspec/specs/semantic-search-qualification/spec.md`), avant et après ; famille « contenu au-delà de la fenêtre » du corpus de référence quand le sémantique est activé localement.

## Compatibilité, migration et retour arrière

- Montée : l'index sémantique de chaque projet est reconstruit à la première indexation ; d'ici là, la recherche fonctionne sans candidat sémantique (dégradation existante). Annoncé en note de version avec la durée attendue.
- Retour arrière : revenir au profil précédent rend l'index `content-v14` incompatible et le fait reconstruire.

## Décisions

- [Décision] Frontières par symboles, titres, puis lignes. Cherché : Lucene 10.6.1 (aucun découpeur de documents) ; JavaParser (symboles Java déjà fournis par l'analyse) ; JDK (`BreakIterator`, orienté phrases, inadapté au code). Les lignes de titre Markdown sont reconnues par leur préfixe `#` hors bloc de code clôturé ; aucun analyseur Markdown n'est ajouté.
- [Décision] Pas de recouvrement entre segments : il multiplierait le coût d'embedding, déjà limitant, sans mesure qui le justifie.
- [Décision] Aucun ADR pour le découpage lui-même (détail de la préparation des documents, réversible par le profil). Le corpus de la qualification suit BE-0097.
- Alternative écartée : un vecteur par symbole. Elle laisse sans vecteur le code hors symbole et tout fichier sans structure.

## Risques / Compromis

- [Risque] Durée d'indexation sémantique en hausse, jusqu'à 1,43 fois sur le corpus relevé → borne `S`, décision 1.2, note de version.
- [Risque] La qualification réelle dépasse son plafond ou sa borne de temps → traité avant toute fusion (tâche 1.2), par la procédure de BE-0091.
- [Risque] Les seuils de qualité de la qualification bougent parce que les documents changent de forme → mesure avant et après ; un seuil n'est jamais abaissé pour passer (`AGENTS.md`, Interdits).
- [Risque] Un fichier très découpé domine les plus proches voisins → un résultat par fichier, sur-récupération bornée.

## Stratégie de vérification

- Tests à écrire : `DocumentSegmenterTest` (document court, long, symboles, Markdown, unité trop longue, ligne trop longue, paire de substitution, bornes `S` et `S + 1`), cas de `SemanticIndexingServiceTest`, `LuceneSemanticSearchIndexTest` (un résultat par fichier, nombre de fichiers rendus, mise à jour d'un fichier qui passe de 3 à 1 segment), `ContextFragmentFactoryFileWindowsTest` (trois scénarios de la capacité `context-file-fragments`).
- Tests existants à garder verts : `SemanticIndexingServiceTest`, `ProjectIndexingSemanticRetryTest`, `SemanticSearchStrategyTest`, `SemanticHybridContextRankerTest`, `SemanticSearchBenchmarkTest`.
- Qualification réelle : workflow « Semantic Search Real Qualification » sur la PR (corpus réduit) puis sur `main`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `semantic-embedding-indexing › Un document plus long que la fenêtre d'embedding est découpé en segments` | Document court ; Document long | Activité, Modèle de domaine | 2.2, 2.3 | `DocumentSegmenterTest#aDocumentThatFillsTheWindowExactlyIsOneSegment`, `#oneMoreCharacterThanTheWindowOpensASecondSegment`, `#aLongDocumentIsCoveredByContiguousRangesWithinTheWindow` |
| `semantic-embedding-indexing › Un document plus long que la fenêtre d'embedding est découpé en segments` | Contenu en fin de fichier retrouvé | Séquence | 3.3 | `SemanticSearchStrategyTest#aSubjectAtTheEndOfALongDocumentIsFoundWithTheRangeOfItsSegment` ; `SemanticSegmentationIntegrationTest#aSegmentLargerThanItsBudgetShareIsServedWithoutTheSubjectAtItsEnd`, `#aBudgetOfTwiceTheSegmentServesItWholeWithTheSubjectAtItsEnd` |
| `semantic-embedding-indexing › Les frontières des segments suivent la structure du document` | Fichier à symboles ; Markdown ; Fonction plus longue que la fenêtre ; Ligne plus longue que la fenêtre | Activité | 2.2, 2.3 | `DocumentSegmenterTest#everySegmentAfterTheFirstStartsOnAFunction`, `#everyMarkdownSegmentAfterTheFirstStartsOnAHeadingOutsideAFence`, `#aFunctionLongerThanTheWindowIsCutAtLineStarts`, `#aLineLongerThanTheWindowIsCutWithoutSplittingASurrogatePair` |
| `semantic-embedding-indexing › Un fichier figure au plus une fois dans les résultats sémantiques` | Deux segments du même fichier parmi les plus proches ; Nombre de fichiers rendus | Séquence, Contrats d'interface | 3.1, 3.2 | `LuceneSemanticSearchIndexTest#aFileFiguresOnceWithItsBestSegment`, `#theLimitCountsFilesNotSegments`, `#filesWithTheMaximumNumberOfCloseSegmentsDoNotHideTheOthers`, `#theNumberOfRequestsIsBoundedAndAnIncompleteSearchIsReported` |
| `semantic-embedding-indexing › Le nombre de segments d'un fichier est borné` | À la borne ; Au-delà de la borne | Séquence, Activité | 1.1, 2.4 | `DocumentSegmenterTest#theSegmentLimitIsExactAndCountsTheLinesLeftOut` ; `SemanticIndexingServiceTest#theSegmentLimitIsReportedOnlyWhenItLeavesLinesOut`, `#theSegmentLimitDiagnosticKeepsAnyRepositoryPath` ; `SemanticSegmentationIntegrationTest#theSegmentLimitIsReportedAndTheLexicalIndexKeepsTheWholeFile`, `#theSegmentLimitDiagnosticKeepsAPathWithBrackets` |
| `context-file-fragments › Sans correspondance, les quarante premières lignes sont servies` | Aucun terme présent | — | 4.2 | `ContextFragmentFactoryFileWindowsTest` (existant, à garder vert) |
| `context-file-fragments › Sans correspondance, les quarante premières lignes sont servies` | Candidat sémantique sans terme présent ; Candidat sémantique avec terme présent | Composants, Modèle de domaine | 4.1, 4.2 | `ContextFragmentFactoryFileWindowsTest#withoutAnyMatchTheRangeOfTheSemanticSegmentIsServed`, `#aMatchingLineTakesPrecedenceOverTheRangeOfTheSemanticSegment`, `#onlyASemanticRangeBeyondTheContentIsReportedAsStale` |

## Questions ouvertes

Aucune qui puisse attendre : les trois questions de `proposal.md` sont résolues par le groupe 1 des tâches avant l'implémentation.
