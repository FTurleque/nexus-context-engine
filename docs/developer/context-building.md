# Construction du contexte et gestion des budgets

Ce chapitre décrit les contrats courants de `DefaultContextBuilder` et de la fédération après NXA3 + NXA4.

## Validation de requête

`ContextRequest` valide le budget, copie défensivement les sources/contraintes et refuse explicitement toute map `constraints` non vide :

```text
Les contraintes ne sont pas encore prises en charge ; omettez le champ ou fournissez un objet vide
```

Le message est la constante `ContextRequest.UNSUPPORTED_CONSTRAINTS_MESSAGE`, que l'adaptateur REST transmet tel quel.

Le champ reste présent pour compatibilité de contrat, mais une contrainte non implémentée n'est jamais ignorée silencieusement.

## Deux niveaux de bornes

NEXUS borne le travail **avant** et **après** la découverte :

1. `ContextDiscoveryLimits` limite visites, candidats, octets et durée des sources natives/Git avant sélection ;
2. le budget de tokens limite le `ContextBundle` final.

Defaults :

```text
visited entries  100000
candidates       5000
bytes            32 MiB
elapsed          15 s
```

Voir [`native-context-discovery-limits.md`](native-context-discovery-limits.md).

## Pipeline mono-projet

```text
ContextRequest validé
  ↓
SearchService
  ↓
instructions / skills / Git
  │  même ContextDiscoveryBudget
  ↓
fragments + déduplication
  ↓
SensitiveContentRedactor
  ↓
BudgetedContextSelector
  ↓
ContextBundle
```

Invariant : `estimatedTokens <= tokenBudget`.

Les fichiers sont lus via les frontières filesystem durcies. Les ressources de skills sont inventoriées, jamais exécutées automatiquement.

`ContextFragmentFactory` redige les secrets à forte confiance dans le contenu source avant de construire les fragments exposés. La redaction des blocs multilignes conserve les séparateurs de lignes afin de maintenir l'alignement avec les ranges persistés.

## Fragments et sélection sous budget

Les lignes d’un fragment sont jointes par `LF`, quel que soit le système. Les instructions et les skills écrits en `CRLF` sont ramenés à `LF` avant la redaction et l’estimation des tokens : contenu et compteurs sont les mêmes sous Windows et sous Linux, en CLI, REST et MCP. Un `CR` isolé reste dans le contenu des instructions et des skills ; la sortie texte de la CLI le neutralise.

`ContextFragmentFactory` regroupe les candidats classés par chemin :

- un chemin qui a des candidats symboles ne produit que des fragments symboliques : plage AST `startLine..endLine` élargie de 2 lignes de chaque côté ;
- sinon, le fichier entier est retenu si son estimation ne dépasse pas `max(120, min(800, tokenBudget / 4))` tokens ;
- au-delà, jusqu'à 4 fenêtres de ±5 lignes, fusionnées entre elles, autour des lignes qui contiennent le plus de termes distincts de la requête (à égalité, la plus haute) ; sans correspondance, la plage du segment sémantique du candidat, ou à défaut les 40 premières lignes. Lignes et termes sont comparés sans tenir compte de la casse ni des signes diacritiques ([détail et bornes](#openspec-context-file-fragments)). Les termes comptent au moins 2 caractères ; les mots vides français et anglais (`QueryStopWords`) sont ignorés, sauf si la requête n'en contient pas d'autres. Avec `explain=true`, chaque fenêtre porte la raison `fenêtres : <retenues> ligne(s) retenue(s) sur <correspondantes>`.

`FragmentMerger` fusionne ensuite, par fichier, les plages qui se chevauchent ou se touchent : le fragment fusionné garde le score et les composantes du mieux classé, les raisons et symboles des deux sont dédupliqués.

`BudgetedContextSelector` redige chaque fragment avant toute estimation, trie par score décroissant, puis chemin, ligne de début et ligne de fin, et parcourt la liste :

- un fragment est plafonné à `max(24, tokenBudget / 2)` tokens, sans dépasser le reste du budget ;
- s'il tient, il est retenu entier ;
- sinon, s'il reste au moins 24 tokens, il est tronqué ligne à ligne et suffixé par `... [fragment tronqué par NEXUS]` ; l'item porte `truncated=true` et, avec `explain=true`, une raison de troncature ;
- sinon il est exclu avec un motif.

`tokenEstimator` (identité de l'estimateur), `excludedItems`, `truncatedItems` et `reductionRatio` (calculé sur les tokens des fragments uniques avant sélection) figurent dans les métadonnées du bundle. `ContextBudgetAllocator` sert d'abord les instructions (`min(600, max(24, budget / 4))`), puis les skills (`min(2 000, max(64, budget / 5))`), puis Git (`min(500, max(64, 15 % du budget))`, seulement si le budget total atteint 500), chaque part bornée par le reste disponible ; le contexte de tâche reçoit le solde.

Décision : [BE-0072](../architecture/adr/BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md).

## Recherche sémantique

Lorsque le sémantique est activé, `SemanticIndexingService` applique la même redaction, une fois par document, avant l'appel au provider d'embeddings. Un index d'un autre [profil](semantic-search.md#protection-des-secrets) est reconstruit. Un candidat sémantique porte la plage de lignes de son meilleur segment ; quand aucune ligne du fichier ne contient un terme de la requête, le fragment part de la première ligne de cette plage et s'arrête à sa part de budget, sans garantie d'atteindre le sujet ([limite](semantic-search.md#openspec-semantic-embedding-indexing)).

Voir [`semantic-search.md`](semantic-search.md).

## Git

Git est local/read-only et soumis au budget de découverte partagé. Historique, chemins et patch sont bornés avant le sélecteur de tokens ; le diff utilise `BoundedOutput` à capacité fixe.

## Fédération : ordre de validation

```text
sélecteurs explicites
  ↓
normalisation / UUID
  ↓
cardinalité canonique <= 100 projets uniques
  ↓
résolution projet
  ↓
gate READY
  ↓
service fédéré
```

La limite de 100 uniques est fail-fast : le 101e UUID unique provoque l'erreur de portée avant les lookups/readiness ultérieurs.

## FederatedContextService

Pour une portée valide et READY :

- budget global ;
- budget de travail préparatoire ;
- fair floor ;
- provenance projet ;
- round-robin/refill ;
- déduplication inter-projet ;
- metadata de starvation.

Les sources natives sont évaluées dans leur projet d'origine. Une instruction, un skill ou un fragment Git n'est jamais propagé implicitement d'un projet à un autre.

Les limites REST de budget contexte fédéré réutilisent `ContextBudgetPolicy` ; elles ne définissent pas un plafond parallèle.

## Métadonnées et validation

Le bundle explicable expose notamment les métriques de découverte, sélection, déduplication, Git, skills et budget de travail. En sortie publique, ces clés sont les composantes de records typés (voir [rest-api.md](rest-api.md#métadonnées-de-contexte-typées)).

Validation :

- `ContextDiscoveryLimitsTest` : frontière exacte et N+1 ;
- `NativeContextDiscoveryBudgetBenchmarkTest` : 1 000 skills filesystem ;
- tests fédérés application/CLI : cardinalité avant résolution ;
- tests REST : limites centrales + rejet de `constraints` ;
- tests `SensitiveContentRedactor` et fragments : secrets non exposés et lignes préservées ;
- benchmark fédéré : 100 projets et budget de travail global ;
- `ContextMaterializationBudgetTest` : limites d'octets, d'ouvertures physiques et de durée.

Les mêmes contrats métier sont réutilisés par CLI, REST et MCP.

## Budget physique de matérialisation

Les fichiers candidats du contexte de tâche partagent un budget d'I/O physique par requête. Trois dimensions sont bornées indépendamment :

```text
NEXUS_MAX_CONTEXT_MATERIALIZATION_BYTES   64 MiB par défaut   512 MiB maximum
NEXUS_MAX_CONTEXT_MATERIALIZATION_FILES   10000 par défaut    100000 maximum
NEXUS_MAX_CONTEXT_MATERIALIZATION_MILLIS  30000 par défaut    300000 maximum
```

Le plafond de fichiers est consommé avant chaque ouverture physique, y compris pour un fichier vide. La deadline est contrôlée avant l'ouverture, pendant la lecture par blocs et à chaque ligne notée pour le choix des fenêtres ; elle borne donc le travail cumulé et empêche qu'un grand nombre de petits fichiers échappe au seul budget d'octets.

Ce délai compte la lecture, la notation, la redaction et la sélection des fragments. `ContextMaterializationBudget.pause()` le suspend pendant la recherche et la découverte des instructions, skills et personnalisations, qui ont leurs propres bornes. `taskMaterializationWork.elapsedMillis` donne ce seul temps.

Un candidat plus gros que le reste du budget d'octets est passé sans être ouvert, et le suivant est essayé. Le délai ou le nombre d'ouvertures épuisé arrête la lecture. Dans les deux cas, `taskMaterializationDiagnostics` donne le nombre de candidats non lus.

La sélection contrôle le même délai avant chaque redaction, dans l'ordre du score. Écoulé, il laisse le fragment le mieux classé de chaque catégorie et ceux déjà traités ; `CONTEXT_SELECTION_TIME_LIMIT` donne le nombre des autres.

En contexte fédéré, une seule instance de `ContextMaterializationBudget` est partagée par tous les projets : augmenter le nombre de projets ne multiplie ni le volume maximal lu, ni le nombre maximal d'ouvertures, ni la durée de matérialisation autorisée.

Quand la matérialisation d'un projet épuise ce budget, les fichiers des projets suivants ne sont pas ouverts. Avec `explain=true`, `excluded` reprend les diagnostics de lecture de chaque projet, précédés de son nom et dans l'ordre de la portée ; 1 000 diagnostics détaillés au plus, à parts égales entre les projets, les derniers de chacun étant gardés et les autres comptés. Sans `explain`, la réponse ne dit pas pourquoi : un projet sans aucun élément retenu figure dans `starvedProjects`, et `taskMaterializationWork` donne le travail consommé.

## OpenSpec context-file-fragments

Spec : [`openspec/specs/context-file-fragments/spec.md`](../../openspec/specs/context-file-fragments/spec.md) (synchronisée depuis le changement archivé `audit-1116-s2-couverture-et-erreurs-tracees`) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit quelles lignes d'un fichier entrent dans un contexte quand aucun candidat symbole ne cible ce fichier.

### Comportement vérifié

- **[Existant vérifié]** Seuil plein : `max(120, min(800, tokenBudget / 4))` tokens ; sous ce seuil, un seul fragment couvre les lignes 1 à la dernière (`ContextFragmentFactory.fileFragments`).
- **[Existant vérifié]** Au-delà, une ligne correspond quand elle contient, sans tenir compte de la casse ni des signes diacritiques, au moins un terme retenu ; sa note est le nombre de termes retenus distincts qu'elle contient, sans compter les répétitions. `QueryWindowSelector` garde les quatre meilleures, comptées avant fusion ; à note égale, la ligne la plus proche du début l'emporte. Chacune ouvre une fenêtre de `n - 5` à `n + 5`, bornée au fichier ; sans correspondance, un fragment couvre les lignes 1 à `min(40, nombre de lignes)`.
- **[Existant vérifié]** Sans correspondance, si un candidat du fichier porte la plage d'un segment sémantique (`SearchCandidate.semanticRange`), ce seul fragment est servi, à la place des 40 premières lignes. Une plage qui dépasse le contenu courant est ignorée, avec un avertissement dans le journal. La plage passe par les mêmes bornes : `BudgetedContextSelector` tronque ligne à ligne un segment plus grand que sa part de budget, en gardant son début (`aSegmentLargerThanTheBudgetIsTruncatedInsteadOfBeingDropped`). Un segment court couvre tout le fichier : c'est alors le fichier, tronqué au budget, qui est servi.
- **[Existant vérifié]** Ligne et termes passent par `DiacriticFolding.fold`, la règle de l'index lexical ([search-ranking.md](search-ranking.md#openspec-lexical-text-analysis)) : `redaction` ouvre une fenêtre sur `rédaction`, et l'inverse. Les mots vides sont écartés avant ce pliage : `sûr` reste un terme. Le fragment garde le texte d'origine.
- **[Existant vérifié]** Une ligne est comparée aux 128 premiers termes distincts de la requête (`QueryWindowSelector.MAX_SCORED_TERMS`). Au-delà, `taskMaterializationDiagnostics` porte `CONTEXT_QUERY_TERM_LIMIT` et le nombre de termes ignorés, sans les citer. Un délai de matérialisation écoulé pendant la notation écarte le fichier (`CONTEXT_READ_REFUSED`).
- **[Existant vérifié]** `QueryWindowSelector.queryTerms` ignore les termes de moins de 2 caractères et passe les autres à `QueryStopWords.retainedTerms`, qui retire les mots de sa liste fermée ; quand tous les termes sont des mots vides, ils sont tous retenus. Un mot vide est comparé au terme entier : `deploy` n'est pas écarté par `de`. La liste ne contient aucun mot réservé de Java, Kotlin, TypeScript, JavaScript, Python ou SQL. `comment`, mot de code autant que mot français, n'est un mot vide que si la requête contient un autre mot vide français ; parmi les élisions, seules `l'` et `d'` comptent. Limite : `I'd` fait donc passer une requête anglaise pour française.
- **[Existant vérifié]** `windowReasons` ajoute aux fragments issus d'une fenêtre le nombre de lignes retenues et le nombre de lignes correspondantes, sans terme de la requête ni extrait ; `BudgetedContextSelector` ne sert les raisons qu'avec `explain=true`.
- **[Existant vérifié]** `QueryWindowSelector.mergeRanges` fusionne deux fenêtres dont la seconde commence au plus une ligne après la fin de la première : `range.startLine() <= last.endLine() + 1`.
- **[Existant vérifié]** Une recherche ou une découverte plus longue que le délai de matérialisation n'empêche pas de lire les candidats ; 29 999 ms de matérialisation passent, 30 000 ms arrêtent la lecture (`DefaultContextBuilderIntegrationTest#aSearchAndADiscoveryLongerThanTheMaterializationDeadlineDoNotConsumeIt`, `ContextMaterializationBudgetTest#theSuspendedTimeDoesNotCountUpToTheExactDeadline`). En contexte fédéré, le délai cumule la matérialisation de tous les projets (`FederatedContextServiceTest#theSearchesOfEveryProjectDoNotConsumeTheSharedMaterializationDeadline`, `#theMaterializationOfOneProjectClosesTheReadingOfTheNext`, `#withoutExplainAProjectLeftUnreadIsOnlySeenAsStarved`, `#theReadDiagnosticsOfAProjectAreBoundedAndKeepTheLastOnes`).
- **[Existant vérifié]** `ContextFragmentFactoryFileWindowsTest` (38 tests, fichiers générés dans un `@TempDir`, un token par caractère et un budget de 1 000 tokens, soit un seuil de 250) couvre chaque scénario ; remplacer `last.endLine() + 1` par `last.endLine()` fait échouer `contiguousWindowsAreMergedIntoOneFragment`. `QueryStopWordsTest` couvre la liste de mots vides.

### Vues

Composants (organigramme à sous-graphes) — où vivent la liste de mots vides et la règle de pliage, et qui les lit ?

```mermaid
flowchart LR
    subgraph contexte["Contexte (com.nexus.context)"]
        factory["ContextFragmentFactory"]
        windows["QueryWindowSelector"]
        merger["FragmentMerger"]
        selector["BudgetedContextSelector"]
    end
    subgraph recherche["Recherche et classement (com.nexus.search)"]
        stopwords["QueryStopWords"]
        folding["DiacriticFolding"]
        filter["DiacriticFoldingFilter (search.lucene)"]
    end
    factory --> merger
    merger --> selector
    factory --> windows
    windows -->|termes retenus| stopwords
    windows -->|lignes et termes| folding
    filter -->|index et requête lexicale| folding
```

`QueryStopWords` et `DiacriticFolding` sont des classes finales sans état ; la dépendance de `context` vers `search` est permise par [ARCH-0092](../architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md).

Exigence : `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu`.

Séquence (UML) — comment une demande de contexte arrive-t-elle au choix des fenêtres ?

```mermaid
sequenceDiagram
    actor Client as Assistant ou utilisateur
    participant Surface as CLI / REST / MCP
    participant App as NexusApplication
    participant Builder as DefaultContextBuilder
    participant Factory as ContextFragmentFactory
    participant Stop as QueryStopWords
    Client->>Surface: contexte(requête, budget, explain)
    Surface->>App: context(...)
    App->>Builder: build(ContextRequest)
    Builder->>Factory: fragments du fichier candidat
    alt fichier sous le seuil plein
        Factory-->>Builder: un fragment, fichier entier
    else fichier au-dessus du seuil
        Factory->>Stop: termes retenus(requête)
        Stop-->>Factory: termes sans mots vides
        alt au moins une ligne correspondante
            Factory-->>Builder: fenêtres des 4 lignes les mieux notées, raison si explain
        else aucune ligne, candidat sémantique
            Factory-->>Builder: lignes du segment
        else aucune ligne, autre candidat
            Factory-->>Builder: lignes 1 à 40
        end
    end
    Builder-->>App: ContextBundle
    App-->>Surface: résultat
    Surface-->>Client: sortie projetée
```

Exigences : `context-file-fragments › Au plus quatre lignes correspondantes ouvrent une fenêtre`, `› Le choix des fenêtres est expliqué`.

Activité (organigramme, adaptation UML) — quelles lignes d'un fichier sans candidat symbole sont servies ?

```mermaid
flowchart TD
    A["fichier sans candidat symbole"] --> B{"estimation ≤ seuil plein ?"}
    B -- oui --> C["un fragment : fichier entier"]
    B -- non --> D["termes ≥ 2 caractères de la requête"]
    D --> E{"tous sont des mots vides ?"}
    E -- oui --> F["termes retenus : tous"]
    E -- non --> G["termes retenus : sans mots vides"]
    F --> P["pliage sans accents, 128 premiers termes distincts"]
    G --> P
    P --> H["noter chaque ligne pliée : nombre de termes contenus"]
    H --> I{"au moins une ligne notée ≥ 1 ?"}
    I -- non --> S{"plage de segment sémantique valide ?"}
    S -- oui --> T["un fragment : lignes du segment"]
    S -- non --> J["un fragment : lignes 1 à min(40, n)"]
    I -- oui --> K["garder les 4 mieux notées, à égalité la plus haute"]
    K --> L["fenêtres n-5 à n+5, fusion, raison si explain"]
```

Exigences : `context-file-fragments › Un fichier sous le seuil plein est servi entier`, `› Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre`, `› Les fenêtres qui se chevauchent ou se touchent sont fusionnées`, `› Au plus quatre lignes correspondantes ouvrent une fenêtre`, `› Un mot vide de la requête n'est pas un terme retenu`, `› Le travail de notation des lignes est borné`, `› Le choix des fenêtres est expliqué`, `› Sans correspondance, les quarante premières lignes sont servies`.

### Écarts et limites

- **[Limite]** Aucune règle JaCoCo `CLASS` ne vise `ContextFragmentFactory` ; la protection vient du test ci-dessus et du plancher `PACKAGE` de `com.nexus.context` (question ouverte du change, à décider après la remesure).
- **[Limite]** Un terme compte dès qu'il est contenu dans la ligne, même à l'intérieur d'un autre mot, et tous les termes pèsent autant : la rareté d'un terme dans le projet n'entre pas dans la note.
- **[Limite]** Le test utilise un estimateur d'un token par caractère ; l'estimateur de production (`TokenEstimator`) n'est pas exercé ici.

## OpenSpec context-content-provenance

Le contenu servi vient du dépôt indexé, y compris `AGENTS.md`, `CLAUDE.md`, `SKILL.md` et fichiers référencés. Chaque élément porte `origin` = `repository` et `trust` = `untrusted` ([SEC-0094](../architecture/adr/SEC-0094-marquer-le-contenu-de-contexte-issu-du-depot-comme-non-fiable.md)), posés par `PublicOutputProjection` sans filtrer le contenu. Bornes existantes, limites et conduite attendue : [SECURITY.md](../../SECURITY.md). Preuve : `ContextContentProvenanceTest`.

## OpenSpec context-comparison

`context-compare` (CLI), `POST /api/v1/context/compare` (REST) et `compare_contexts` (MCP) comparent deux sorties JSON de contexte fournies par l'appelant, `before` et `after`, toutes deux simples ou toutes deux fédérées. L'opération est sans état : ni index, ni registre, ni `NEXUS_HOME`, ni fichier de projet. Spec : [`context-comparison`](../../openspec/specs/context-comparison/spec.md).

### Règles

- **Document** : `items`, le projet (`project` ou `projects`), et `type` et `path` de chaque élément sont obligatoires ; une valeur hors du type du contrat ou un chemin non relatif est refusé. Le message nomme le document et le champ, jamais une valeur ; REST garde « Requête invalide ». Un nombre dont la valeur absolue dépasse la moitié du plus grand `double` est refusé. Une clé JSON répétée garde sa dernière valeur.
- **Bornes** : 1 048 576 octets pour les deux documents ensemble, contrôlés avant désérialisation (CLI : les deux fichiers ; REST et MCP : le corps ou la trame, enveloppe comprise), puis 16 niveaux, racine comprise, et 100 000 valeurs par document (`ContextDocument`).
- **Listes** : raisons, exclusions et listes de métadonnées se comparent sans leur ordre, répétitions comptées.
- **`notCompared`** : champ facultatif et comparé absent d'un document (`items.origin`, `metadata.x.y`), et `items.reasons`, `excluded`, `metadata.excludedItems` quand `explain` ne permet pas de les comparer. Un champ inconnu est compté dans `unknownFields`, sans être nommé.
- **Jamais comparés** (`ContextComparator.NEVER_COMPARED`) : `durationMs`, `metadata.gitContextCache`, `metadata.nativeDiscoveryWork` (réduit par le cache Git), `metadata.query` (déjà rendue), les durées de `taskMaterializationWork`, et les champs d'un projet autres que son identifiant.
- **Texte rendu** : aucun contenu, seulement deux empreintes SHA-256. Les autres textes passent par la redaction et, sauf la requête et les chemins, par le filtre des chemins internes. Ils restent des données non fiables.

### Vues

Composants (organigramme à sous-graphes) — qui lit, compare et projette ?

```mermaid
flowchart LR
    subgraph adaptateurs["Adaptateurs"]
        rest["ContextComparisonResource"]
        mcp["NexusMcpTools"]
    end
    subgraph composition["Composition et CLI"]
        cli["NexusCli, ContextCompareCommand"]
        app["NexusApplication.compareContexts"]
    end
    subgraph sortie["com.nexus.exposure"]
        document["ContextDocument"]
        comparator["ContextComparator, ContextItemPairing"]
        projection["ContextComparisonProjection"]
        records["PublicOutput"]
    end
    rest -->|arbre JSON| app
    mcp -->|arbre JSON| app
    cli -->|arbre JSON| app
    app --> document
    document --> comparator
    comparator -->|écarts bruts| projection
    document -->|composantes attendues| records
    projection -->|textes masqués| records
```

Vue UML de séquence — où une demande est-elle refusée ?

```mermaid
sequenceDiagram
    actor Client
    participant Surface as CLI / REST / MCP
    participant App as NexusApplication
    participant Exposure as com.nexus.exposure
    Client->>Surface: before, after
    alt plus de 1 048 576 octets
        Surface-->>Client: refus avant désérialisation (CLI 2, REST 413, MCP fin de session)
    else dans la borne
        Surface->>App: compareContexts(arbres)
        App->>Exposure: bornes de structure, puis lecture
        alt document hors borne, invalide ou d'une autre nature
            Exposure-->>Surface: IllegalArgumentException
            Surface-->>Client: CLI 2, REST 400, MCP nexus_tool_error
        else documents valides
            Exposure->>Exposure: appariement, écarts, masquage
            Exposure-->>Surface: ContextComparison
            Surface-->>Client: JSON ou rendu humain
        end
    end
```

Vue UML de domaine — quelles clés porte la réponse ?

```mermaid
classDiagram
    class ContextComparison {
        +String kind
        +boolean changed
        +int unchangedItems
        +List~String~ addedExclusions
        +List~String~ removedExclusions
        +List~String~ notCompared
    }
    class ComparedContext {
        +String query
        +Boolean explain
        +Integer tokenBudget
        +Integer estimatedTokens
        +int items
        +int unknownFields
    }
    class ComparedItem {
        +int rank
        +String type
        +String path
        +String symbol
        +Integer startLine
        +Integer endLine
        +Double score
        +Integer estimatedTokens
        +Boolean truncated
        +String origin
        +String trust
    }
    class ComparedProject {
        +String id
        +String name
    }
    class ItemChange {
        +Double scoreDelta
        +List~String~ addedReasons
        +List~String~ removedReasons
    }
    class ScoreComponentChange {
        +String component
        +Double before
        +Double after
        +Double delta
    }
    class ContentChange {
        +String beforeSha256
        +String afterSha256
    }
    class MetadataChange {
        +String key
        +String before
        +String after
        +List~String~ added
        +List~String~ removed
    }
    ContextComparison --> "2" ComparedContext : before, after
    ContextComparison --> "*" ComparedProject : addedProjects, removedProjects
    ContextComparison --> "*" ComparedItem : addedItems, removedItems
    ContextComparison --> "*" ItemChange : changedItems
    ContextComparison --> "*" MetadataChange : metadata
    ComparedContext --> "*" ComparedProject : unservedProjects
    ComparedItem --> "0..1" ComparedProject : project
    ItemChange --> "2" ComparedItem : before, after
    ItemChange --> "*" ScoreComponentChange : scoreComponents
    ItemChange --> "0..1" ContentChange : content
```

`addedItems + changedItems + unchangedItems` égale `after.items`, et `removedItems + changedItems + unchangedItems` égale `before.items`. Une valeur absente du document vaut `null`.

Activité (organigramme, adaptation UML) — comment un élément est-il apparié ?

```mermaid
flowchart TD
    debut(["éléments restants du même chemin, et du même projet si fédéré"]) --> e1{"même type, symbole et plage ?"}
    e1 -- oui --> paire["appariés"]
    e1 -- non --> e2{"même symbole non vide ?"}
    e2 -- oui --> paire
    e2 -- non --> e3{"contenus présents et égaux ?"}
    e3 -- oui --> paire
    e3 -- non --> e4{"plages qui se chevauchent ?"}
    e4 -- oui --> paire
    e4 -- non --> seul["ajouté ou retiré"]
    paire --> diff{"un champ comparé ou le rang diffère ?"}
    diff -- oui --> modifie["modifié"]
    diff -- non --> egal["inchangé"]
```

Chaque étape traite tous les éléments restants avant la suivante, dans l'ordre ligne de début, ligne de fin, rang : le coût reste celui du tri.

### Limites

- Une insertion en tête décale tous les rangs : les éléments suivants sortent modifiés, avec leurs seuls rangs différents.
- Deux versions de NEXUS dont la redaction diffère peuvent rendre un contenu « modifié » sans que le fichier ait changé.
- Une empreinte permet à qui la reçoit de confirmer un contenu court qu'il devine.
- Deux contextes trop gros pour la borne se comparent après retrait de la clé `content` de leurs éléments.
