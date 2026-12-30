# Design

**Profil :** complet (changement fonctionnel).

## Contexte

- [Existant vérifié] `PublicOutput.Context` porte `project`, `query`, `explain`, `durationMs`, `tokenBudget`, `estimatedTokens`, `items`, `excluded` et `metadata` ; `FederatedContext` porte `projects`, des couples `project` / `item` et `unservedProjects` (`core/src/main/java/com/nexus/exposure/PublicOutput.java:133-168`).
- [Existant vérifié] `PublicOutputSchema.keys` et `divergences` lisent déjà un arbre JSON désérialisé (`Map`, `List`, scalaires) face aux records du contrat, sans dépendre de Jackson (`core/src/main/java/com/nexus/exposure/PublicOutputSchema.java:147`, `:157`).
- [Existant vérifié] Un fragment est fusionné avec ses voisins : son symbole devient une liste (`a, b`) et sa plage s'étend (`core/src/main/java/com/nexus/context/FragmentMerger.java:65-77`, `:103-111`). Une clé exacte ne suffit donc pas pour apparier.
- [Existant vérifié] `ContextBudgetAllocator` vide les exclusions sans `explain` (`core/src/main/java/com/nexus/context/ContextBudgetAllocator.java:123`) : le compteur `excludedItems` dépend d'`explain`.
- [Existant vérifié] `PublicDiagnosticPolicy.text` masque chemins internes et secrets (`core/src/main/java/com/nexus/security/PublicDiagnosticPolicy.java`). La classe borne à 100 000 valeurs chaque liste ou map (`MAX_VALUES`, privée) : elle ne borne ni la profondeur d'un arbre, ni son total.
- [Existant vérifié] `NexusCli.run` ouvre `NexusApplication`, donc `NEXUS_HOME`, avant toute autre commande que l'aide et la version (`core/src/main/java/com/nexus/cli/NexusCli.java:102`).
- [Existant vérifié] REST remplace le détail d'un argument invalide par « Requête invalide » (`adapters/rest-quarkus/src/main/java/com/nexus/api/IllegalArgumentExceptionMapper.java`).

## Objectifs / Hors objectifs

**Objectifs :**
- Montrer ce qui a changé et pourquoi, composante par composante (`context-comparison › Les éléments ajoutés, retirés et modifiés sont rapportés`).
- Ne rien affirmer sur ce qui n'est pas comparable (`› Un écart de version de schéma n'est pas présenté comme un changement`).
- Traiter les documents comme une entrée hostile (`› Tout texte restitué est traité comme non fiable`, bornes de taille et de structure).

**Hors objectifs :**
- Trouver l'appariement optimal : l'ordre fixe suffit et s'explique.
- Lire un document plus gros que les bornes de transport existantes.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Qui lit les documents, qui compare, qui projette ? | Adaptateurs, Composition et CLI, Sécurité et sortie publique | `context-comparison › Deux sorties de contexte fournies par l'appelant sont comparées sans état`, `› La comparaison a le même contrat sur la CLI, REST et MCP` | `docs/developer/context-building.md#openspec-context-comparison` |
| Séquence nominale et erreurs | UML | Où une demande est-elle refusée ? | Adaptateurs, Composition et CLI, Sécurité et sortie publique | `› La taille des deux documents est bornée avant désérialisation`, `› La structure d'un document est bornée avant la comparaison`, `› Un document qui n'est pas une sortie de contexte est refusé` | `docs/developer/context-building.md#openspec-context-comparison` |
| Domaine | UML | Quelles clés porte la réponse ? | Sécurité et sortie publique | `› Les éléments ajoutés, retirés et modifiés sont rapportés`, `› Les changements de demande, de budget et de métadonnées sont rapportés` | `docs/developer/context-building.md#openspec-context-comparison` |
| États | UML | Non applicable : l'opération est sans état, aucun cycle de vie n'existe. | | | |
| Persistance | entité-relation | Non applicable : rien n'est lu ni écrit en base. | | | |
| Packages | organigramme | Non applicable : `cli` et `application` référencent déjà `exposure`, qui référence déjà `context`, `index`, `paths` et `security` (ARCH-0092) ; aucune arête nouvelle. | | | |
| Activité | organigramme | Comment un élément est-il apparié ? | Sécurité et sortie publique | `› Chaque élément est apparié au plus une fois selon un ordre fixe` | `docs/developer/context-building.md#openspec-context-comparison` |
| Cas d'utilisation | organigramme | Qui dispose de la nouvelle opération ? | Adaptateurs | `› La comparaison a le même contrat sur la CLI, REST et MCP` | `docs/developer/mcp.md` (vue existante complétée) |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe n'intervient. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph adaptateurs["Adaptateurs"]
        rest["ContextComparisonResource (cible)"]
        mcp["NexusMcpTools"]
    end
    subgraph composition["Composition et CLI"]
        cli["NexusCli, CliRenderer"]
        app["NexusApplication"]
    end
    subgraph sortie["Sécurité et sortie publique"]
        document["ContextDocument (cible)"]
        comparator["ContextComparator (cible)"]
        projection["PublicOutputProjection"]
        schema["PublicOutputSchema"]
        policy["PublicDiagnosticPolicy, SensitiveContentRedactor"]
    end
    rest -.->|arbre JSON| app
    mcp -.->|arbre JSON| app
    cli -.->|arbre JSON| app
    app -.-> document
    app -.-> comparator
    app -.-> projection
    document -.->|clés attendues| schema
    projection -->|masquage| policy
```

Trait plein : existant ; pointillé : ajouté. Aucune flèche ne mène à SQLite, à Lucene ni à un projet.

### Vue de cas d'utilisation (organigramme, adaptation UML)

```mermaid
flowchart LR
    user["Utilisateur (CLI, REST)"]
    agent["Assistant IA (MCP)"]
    subgraph nexus["NEXUS"]
        build(["Construire un contexte (existant)"])
        compare(["Comparer deux contextes (cible)"])
    end
    user --- build
    agent --- build
    user -.- compare
    agent -.- compare
```

## Modèle de domaine et invariants

```mermaid
classDiagram
    class ContextComparison {
        <<record>>
        +String kind
        +boolean changed
        +int unchangedItems
        +List~String~ addedExclusions
        +List~String~ removedExclusions
        +List~String~ notCompared
    }
    class ComparedContext {
        <<record>>
        +String query
        +Boolean explain
        +Integer tokenBudget
        +Integer estimatedTokens
        +int items
        +int unknownFields
        +List~ComparedProject~ unservedProjects
    }
    class ComparedProject {
        <<record>>
        +String id
        +String name
    }
    class ComparedItem {
        <<record>>
        +ComparedProject project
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
    class ItemChange {
        <<record>>
        +Double scoreDelta
        +List~String~ addedReasons
        +List~String~ removedReasons
        +ContentChange content
    }
    class ScoreComponentChange {
        <<record>>
        +String component
        +Double before
        +Double after
        +Double delta
    }
    class ContentChange {
        <<record>>
        +String beforeSha256
        +String afterSha256
    }
    class MetadataChange {
        <<record>>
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
    ItemChange --> "2" ComparedItem : before, after
    ItemChange --> "*" ScoreComponentChange : scoreComponents
    ItemChange --> "0..1" ContentChange
```

Records publics de `PublicOutput`. Invariants :

- `addedItems + changedItems + unchangedItems = after.items` et `removedItems + changedItems + unchangedItems = before.items` ;
- `changed` est vrai si au moins une différence est rapportée ; il ne dit rien des champs de `notCompared` ;
- `content` vaut `null` quand le contenu est égal ou non comparé ; `notCompared` distingue les deux ;
- une valeur absente du document vaut `null` : les types sont donc les types objets ; `origin` et `trust` rendent visible un écart qui, sinon, ferait un élément modifié sans raison ;
- `kind` vaut `context` ou `context-federated`, noms de `PublicOutputSchema.OPERATIONS`.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    actor Client
    participant Surface as CLI / REST / MCP
    participant App as NexusApplication
    participant Doc as ContextDocument
    participant Comp as ContextComparator
    participant Proj as PublicOutputProjection
    Client->>Surface: before, after
    alt plus de 1 048 576 octets
        Surface-->>Client: refus avant désérialisation
    else dans la borne
        Surface->>App: compareContexts(arbre before, arbre after)
        App->>Doc: lire et vérifier chaque arbre
        alt structure hors borne ou document invalide
            Doc-->>App: IllegalArgumentException
            App-->>Surface: requête invalide
            Surface-->>Client: CLI code 2, REST 400, MCP erreur
        else documents valides et de même nature
            App->>Comp: compare(before, after)
            Comp-->>App: écarts bruts
            App->>Proj: masquer et trier les écarts
            Proj-->>App: textes masqués, listes triées
            App-->>Surface: PublicOutput.ContextComparison
            Surface-->>Client: JSON ou rendu humain
        end
    end
```

### Activité (organigramme, adaptation UML)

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
    paire --> diff{"un champ comparé diffère ?"}
    diff -- oui --> modifie["modifié"]
    diff -- non --> egal["inchangé"]
```

Chaque étape traite tous les éléments restants avant la suivante. Les groupes sont triés par ligne de début, ligne de fin puis rang et parcourus par deux curseurs : le coût reste celui du tri, même quand tous les éléments ont le même chemin.

## États et transitions

Non applicable : aucun état n'existe entre deux appels.

## Contrats d'interface

| Canal | Forme | Erreurs |
|---|---|---|
| CLI | `nexus context-compare <avant.json> <après.json> [--json]` | 2 : usage, borne, document invalide ; 1 : fichier illisible ; 0 : comparaison rendue, différences ou non |
| REST | `POST /api/v1/context/compare`, corps `{"before": {...}, "after": {...}}`, authentification des autres endpoints | `400 bad_request`, `401`, `413` |
| MCP | `compare_contexts`, arguments `before` et `after` de type objet, obligatoires | `nexus_tool_error` avec message |

Extrait de réponse :

```json
{
  "kind": "context",
  "changed": true,
  "unchangedItems": 3,
  "changedItems": [{
    "before": {"rank": 2, "path": "src/Order.java", "symbol": "total", "startLine": 10, "endLine": 20, "score": 0.61},
    "after": {"rank": 1, "path": "src/Order.java", "symbol": "total", "startLine": 14, "endLine": 24, "score": 0.74},
    "scoreDelta": 0.13,
    "scoreComponents": [{"component": "graph", "before": 0.2, "after": 0.5, "delta": 0.3}]
  }],
  "notCompared": ["excluded", "items.reasons"]
}
```

- `operation("context-compare", ["POST /api/v1/context/compare"], ["compare_contexts"])` s'ajoute à `PublicOutputSchema.OPERATIONS`. Aucune liste de divergences ne change.
- Pas de pagination : la réponse ne contient que des éléments des documents, eux-mêmes bornés, sans leur contenu.
- Les clés de métadonnées comparées viennent des records du contrat. Une clé imbriquée ou de projet s'écrit avec un point (`allocationByProject.<id>`).
- Jamais comparés, sans figurer dans `notCompared` : `durationMs`, `metadata.gitContextCache`, `metadata.nativeDiscoveryWork` (un résultat Git servi du cache réduit ses compteurs), `metadata.query` (déjà rendue) et, dans `taskMaterializationWork`, `elapsedMillis` et `remainingDurationMillis`. Il en va de même des champs d'un projet autres que son identifiant (nom, langages, date d'indexation), qui changent à chaque réindexation.
- Les listes (raisons, exclusions, métadonnées) se comparent sans leur ordre, répétitions comptées.

## Persistance et intégrité

Non applicable : l'opération ne lit et n'écrit aucune table.

## Transactions, concurrence et idempotence

Non applicable aux verrous : aucun projet n'est ouvert. L'opération est idempotente et sans effet.

## Sécurité et isolation

- [Décision] Les documents sont non fiables, même produits par NEXUS : l'appelant a pu les modifier.
- [Décision] `ContextDocument` porte ses deux bornes de structure, 16 niveaux racine comprise et 100 000 valeurs pour tout le document, et les vérifie avant toute autre lecture. `PublicDiagnosticPolicy` n'est pas modifiée.
- [Décision] La comparaison se fait sur les valeurs brutes, en mémoire ; le masquage s'applique à la projection. Une différence entre deux secrets sort donc comme un changement dont les deux côtés sont masqués.
- [Décision] Requêtes et chemins passent par `SensitiveContentRedactor.redactField` ; tout autre texte par `PublicDiagnosticPolicy.text`, comme le symbole dans une sortie de contexte. La requête ne passe pas par le filtre des chemins, comme aujourd'hui.
- [Décision] Un chemin est validé par `RepositoryPath.fromProvider`, qui refuse absolu, lecteur Windows et `..`. Il n'est jamais ouvert.
- [Décision] La CLI lit les deux fichiers nommés par l'utilisateur avec `SafeFileIO.newInputStreamNoFollow` et la borne cumulée, après avoir vérifié que chacun est un fichier ordinaire (un tube bloquerait à l'ouverture). Ce ne sont pas des fichiers de projet : `ProjectPathGuard` ne s'applique pas. Un lien symbolique est refusé.
- [Décision] Le rendu humain passe par `TerminalTextSanitizer`, comme les autres commandes, après avoir échappé séparateurs de ligne, tabulations et contrôles de sens. Il annonce, sans la montrer, une différence masquée que rien d'autre ne montre.
- REST : aucun projet n'est résolu, donc `NEXUS_REST_ALLOWED_PROJECT_ROOTS` n'a rien à filtrer ; l'authentification reste exigée.

## Erreurs et reprise

Un refus ne rend aucun résultat partiel. Le message de la CLI et de MCP nomme le document (`before` ou `after`) et le champ du contrat, jamais une valeur. REST garde son message générique.

## Observabilité

Non applicable : une erreur d'argument n'est pas journalisée (règle existante des adaptateurs) et l'opération ne produit pas de métrique.

## Performance et mesure

Aucun seuil de durée : aucune source n'en donne. Le travail est borné par la taille d'entrée et vérifié par le nombre de valeurs, pas par un chronomètre.

## Compatibilité, migration et retour arrière

- Ajout seulement. Retour arrière : retirer l'opération des trois canaux.
- Un document d'une version plus ancienne ou plus récente se compare sur les champs communs. Une politique de redaction différente entre les deux versions peut faire apparaître un contenu modifié : limite à écrire dans la page durable.

## Décisions

- [Décision] Accord du porteur le 27/12/2026 : conception sans état, deux sorties JSON fournies par l'appelant, rien n'est conservé. La condition de départ de la roadmap est levée.
- [Décision] Le cœur reçoit un arbre `Map` / `List`, chaque adaptateur désérialise. Écartés : Jackson dans `exposure` (ARCH-0085 le réserve à la CLI) ; des chaînes JSON en argument, qui doublent l'échappement en MCP.
- [Décision] La comparaison vit dans `com.nexus.exposure`, car son entrée est le contrat public. Écarté : un package neuf, qui ajoute une entrée à ARCH-0092 sans isoler d'entrée-sortie.
- [Décision] Borne commune de 1 048 576 octets pour les deux documents. Écartée : une borne plus haute en CLI, qui donnerait des limites différentes selon le canal. Conséquence : deux contextes proches du budget maximal de 200 000 tokens ne se comparent pas.
- [Décision] La CLI lit l'UTF-8 et, si le fichier porte une marque d'ordre, l'UTF-16 : `>` sous Windows PowerShell 5.1 écrit ce format. La borne compte les octets lus.
- [Décision] `NexusApplication.compareContexts` est statique et la CLI l'appelle sans ouvrir l'application. Écarté : une méthode d'instance, qui créerait `NEXUS_HOME` pour une opération sans état.
- [Décision] Parité MCP malgré le coût en tokens pour un assistant : l'appelant peut retirer `content` des documents, la comparaison reste utile. Écartée : une divergence déclarée, contraire au principe d'un équivalent par canal.
- [Décision] Empreinte SHA-256 du contenu fourni, par `FileHasher.sha256` : elle permet de relier deux comparaisons successives sans réafficher le texte.
- [Décision] Aucun ADR : la décision est locale, réversible et suit ARCH-0075, ARCH-0085 et SEC-0094.
- Cherché avant d'écrire un mécanisme : JDK 21 (pas de comparaison structurée), Jackson (`JsonNode.equals` ne donne qu'un booléen), JGit (diff de texte, hors périmètre). Une bibliothèque de diff JSON ignorerait l'appariement par symbole.

## Risques / Compromis

- [Risque] Une insertion en tête décale tous les rangs → chaque élément le dit par ses rangs ; les autres champs restent vides.
- [Risque] Une trame MCP de plus de 1 048 576 octets ferme la session (comportement existant) → la description de l'outil donne la borne et conseille de retirer `content`.
- [Risque] Les records de métadonnées changent avec AUD-ARC-09 → ce change passe après ; les clés sont lues sur les records.

## Stratégie de vérification

- Tests à écrire : `ContextDocumentTest`, `ContextComparatorTest`, `ContextCompareCliTest`, tests REST et MCP, parité des trois canaux.
- Tests existants à garder verts : `PublicOutputSchemaTest`, `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest`, `NexusMcpToolSchemaContractTest`, `CoreArchitectureTest`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `context-comparison › Deux sorties de contexte fournies par l'appelant sont comparées sans état` | Comparaison sans installation préalable ; Projet inconnu du registre ; Deux contextes identiques | Composants | 3.2, 4.1, 4.2, 4.3 | `ContextCompareCliTest#differencesAreASuccess`, `ContextCompareCliTest#theHomeIsNeverCreated`, `ContextComparisonResourceTest#aProjectAbsentFromTheRegistryIsComparedAndNothingIsRegistered`, `NexusMcpOutputParityTest#contextComparisonGivesTheReferenceAnswerSharedByTheThreeChannels`, `ContextComparatorTest#anExplainedOutputComparedToItselfHasNoDifference` |
| `› La comparaison a le même contrat sur la CLI, REST et MCP` | Même résultat sur les trois canaux ; Document produit par la CLI ; Différences trouvées | Contrats d'interface | 4.1, 4.4 | `CliOutputParityTest#contextComparisonGivesTheReferenceAnswerSharedByTheThreeChannels`, `NexusRestOutputParityTest#contextComparisonGivesTheReferenceAnswerSharedByTheThreeChannels`, `NexusMcpOutputParityTest#contextComparisonGivesTheReferenceAnswerSharedByTheThreeChannels`, `ContextDocumentTest#aRealOutputIsReadWithoutUnknownFieldNorAbsentFieldOutsideTheGitCache`, `CliOutputParityTest#theOutputsOfTheContextCommandsAreAcceptedByTheComparison`, `ContextCompareCliTest#differencesAreASuccess` |
| `› Un document qui n'est pas une sortie de contexte est refusé` | Sortie de recherche ; Contexte simple et contexte fédéré ; Valeur du mauvais type ; Chemin absolu | Séquence | 2.1, 4.1, 4.2, 4.3 | `ContextCompareCliTest#aSearchOutputIsAUsageErrorWithoutPartialResult`, `ContextComparisonResourceTest#anInvalidRequestIsABadRequestThatRepeatsNothing`, `NexusMcpServerIntegrationTest#compareContextsAcceptsTheOutputsOfTheServerAndRefusesASearchOutput`, `ContextComparatorTest#aSimpleAndAFederatedContextAreNotComparedTogether`, `ContextDocumentTest#aValueOutsideTheContractIsRefusedWithoutBeingRepeated`, `ContextCompareCliTest#anInvalidDocumentGivesTheFieldAndNeverItsValue`, `ContextDocumentTest#aPathThatIsNotRelativeIsRefusedWithoutBeingRepeated` |
| `› La taille des deux documents est bornée avant désérialisation` | Deux fichiers à la borne ; Deux fichiers au-delà de la borne ; Corps REST au-delà de la borne | Séquence | 4.1, 4.2 | `ContextCompareCliTest#twoFilesAtTheBoundAreCompared`, `ContextCompareCliTest#twoFilesBeyondTheBoundAreRefusedBeforeAnyDeserialization`, `ContextComparisonResourceTest#theBodyIsAcceptedAtTheTransportBoundAndRefusedBeyond` |
| `› La structure d'un document est bornée avant la comparaison` | Nombre de valeurs à la borne ; Nombre de valeurs au-delà de la borne ; Profondeur | Séquence | 2.2 | `ContextDocumentTest#theNumberOfValuesIsAcceptedAtTheBoundAndRefusedBeyond`, `ContextDocumentTest#sixteenLevelsUnderAnUnknownFieldAreAcceptedAndSeventeenRefused` |
| `› Chaque élément est apparié au plus une fois selon un ordre fixe` | Symbole déplacé dans le fichier ; Extrait sans symbole décalé ; Deux extraits disjoints du même fichier ; Même chemin dans deux projets fédérés ; Projet enregistré de nouveau | Activité | 3.1 | `ContextComparatorTest#aSymbolMovedInItsFileIsChangedWithItsTwoRanges`, `ContextComparatorTest#anExcerptWithoutSymbolIsFollowedByItsContent`, `ContextComparatorTest#anExcerptWhoseRangeOverlapsIsChangedAndADisjointOneIsNot`, `ContextComparatorTest#theSamePathInTwoFederatedProjectsIsNotTheSameItem`, `ContextComparatorTest#aProjectRegisteredAgainIsReportedAndItsItemsArePairedByPath` |
| `› Les éléments ajoutés, retirés et modifiés sont rapportés` | Composante de score modifiée ; Composante apparue ; Déplacement de rang seul | Domaine | 3.2 | `ContextComparatorTest#onlyTheScoreComponentThatDiffersIsReported`, `ContextComparatorTest#aComponentThatAppearsHasNeitherPreviousValueNorDelta`, `ContextComparatorTest#twoItemsWhoseOrderIsReversedAreChangedByTheirRanksOnly` |
| `› Raisons et exclusions ne sont comparées qu'entre deux contextes expliqués` | Deux contextes expliqués ; Un seul contexte expliqué | Domaine | 3.3 | `ContextComparatorTest#reasonsAndExclusionsAreComparedBetweenTwoExplainedContexts`, `ContextComparatorTest#reasonsAndExclusionsAreNamedAsNotComparedWhenOneContextIsNotExplained` |
| `› Les changements de demande, de budget et de métadonnées sont rapportés` | Budget modifié ; Métadonnée de liste ; Ordre d'une liste | Contrats d'interface | 3.4 | `ContextComparatorTest#aBudgetChangeIsRenderedOnBothSides`, `ContextComparatorTest#aSkillAddedToAListIsTheOnlyValueReported`, `ContextComparatorTest#anotherOrderOfTheSameValuesIsNotADifferenceAndARepetitionIsOne` |
| `› Ce qui varie sans que le contexte change n'est pas comparé` | Seules les durées diffèrent ; Cache Git rempli entre deux constructions ; Seuls les autres champs du projet changent | Contrats d'interface | 3.4 | `ContextComparatorTest#durationsAndGitCacheCountersAreNotADifference`, `ContextComparisonRepeatabilityTest#identicalConstructionsAreEqualWhateverTheGitCacheAndTheRuntime`, `ContextComparatorTest#theOtherFieldsOfAProjectAreNeitherComparedNorNamed`, `ContextComparatorTest#everyFieldOfTheContractIsReportedOrNeverCompared` |
| `› Un écart de version de schéma n'est pas présenté comme un changement` | Champ absent d'une ancienne version ; Champ d'une version plus récente | Compatibilité | 2.3, 3.4 | `ContextComparatorTest#aFieldAbsentFromAnOlderVersionIsNamedAndNotAChange`, `ContextComparatorTest#anUnknownKeyIsCountedForItsDocumentAndNeverNamed` |
| `› Le contenu des éléments n'est jamais réaffiché` | Contenu modifié ; Contenu retiré par l'appelant | Domaine | 3.2 | `ContextComparatorTest#aChangedContentGivesItsTwoFingerprintsAndNeverItsText`, `ContextComparatorTest#aContentRemovedByTheCallerIsNotComparedAndTheOtherFieldsAre` |
| `› Tout texte restitué est traité comme non fiable` | Secret dans une raison ; Chemin interne dans une exclusion ; Chemin interne dans un symbole ; Saut de ligne dans un symbole ; Valeurs différentes rendues égales ; Liste des outils MCP | Sécurité et isolation | 3.5, 4.1, 4.3 | `ContextComparatorTest#aSecretIsMaskedInEveryRestoredText`, `ContextComparatorTest#anInternalPathIsNeverRestored`, `ContextComparatorTest#anInternalPathIsMaskedInEveryIdentifierAndAnOrdinaryOneIsKept`, `ContextCompareCliTest#aValueCannotForgeALineOfTheHumanRendering`, `ContextCompareCliTest#aDifferenceHiddenByTheMaskingIsAnnounced`, `NexusMcpServerIntegrationTest#compareContextsDeclaresThatItsTextsAreDataAndItsBound` |
| `› Le résultat de la comparaison est déterministe` | Ordre des clés d'entrée | Activité | 3.5 | `ContextComparatorTest#theOrderOfTheInputKeysDoesNotChangeTheAnswer` |

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- ADR applicables : ARCH-0075, ARCH-0085, ARCH-0086, SEC-0082, SEC-0094 et DATA-0049. La relecture se fait avant l'intégration, par les relecteurs de la fiche du dépôt.
