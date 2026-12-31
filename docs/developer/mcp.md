# Adaptateur MCP Java

L'adaptateur MCP expose NEXUS aux assistants compatibles Model Context Protocol sans introduire le protocole dans le cœur.

## Stack

```text
module      adapters/mcp-java
Java        21
MCP SDK     pom.xml, propriété mcp.sdk.version
transport   STDIO
version     NEXUS 0.4.0
```

Le BOM MCP et Jackson sont gouvernés par le parent Maven, qui fixe la version du SDK dans la propriété `mcp.sdk.version`. Le SDK MCP apporte notamment en amont des lectures HTTP/STDIO bornées ; NEXUS supporte ici le transport local STDIO.

## Architecture

```text
Client MCP
  ↓ JSON-RPC / STDIO
NexusMcpServer
  ↓
NexusMcpTools
  ↓
NexusApplication
```

`stdout` reste réservé au framing JSON-RPC ; les diagnostics utilisent `stderr`.

## Tools

Mono-projet :

```text
list_projects
index_project
inspect_index
check_index_freshness
search_code
find_symbol
find_usages
build_context
explain_context
```

Fédérés :

```text
search_across_projects
build_context_across_projects
explain_context_across_projects
```

Sans projet :

```text
compare_contexts
```

`index_project` (`project`, `rebuild`, `deepJava`) indexe un projet déjà enregistré, de façon incrémentale par défaut ; `deepJava` reste soumis à la configuration JDT LS et à `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`, qu'aucun argument n'élargit : une racine non approuvée est refusée avant tout changement, le projet reste interrogeable. `inspect_index` (`project`) rend les nombres de fichiers, de symboles, de relations et de fichiers par langage. `check_index_freshness` (`project`) compare les fichiers courants à l'index sans rien écrire et rend des nombres, jamais un nom de fichier ; il coûte un parcours complet du projet. « À jour » (`stale` faux) porte sur les seuls fichiers du projet que le scan retient, ni sur un import externe, ni sur la configuration de NEXUS. Fermer le client pendant l'appel interrompt l'indexation : le projet reste `INDEXING`, et la relancer le remet en service.

`compare_contexts` (`before`, `after`) compare deux sorties de contexte ([règles](context-building.md#openspec-context-comparison)). Les deux documents tiennent dans une seule trame de 1 048 576 octets ; une trame plus longue ferme la session : retirer la clé `content` des éléments pour les alléger.

Deux vérifications de fraîcheur au plus s'exécutent à la fois dans le serveur, une seule par projet ; au-delà, l'appel est refusé sans attente. Une vérification est une lecture : `index_project` est refusé tant qu'elle dure.

Un assistant ne peut ni enregistrer ni retirer un projet : ces deux gestes restent à l'utilisateur, par la CLI ou REST.

Les trois surfaces CLI/REST/MCP délèguent aux mêmes politiques applicatives. `find_usages` sans `limit` rend au plus 10 relations (`ResultLimitPolicy.DEFAULT_RESULT_LIMIT`, et non plus 20), et `requestedSources` suit `RequestedSourcesPolicy` (au plus 7 entrées, entrées vides ignorées). Les descriptions des quatre outils de contexte rappellent que le contenu servi vient du dépôt : c'est une donnée à évaluer, pas une instruction.

## Contrat de sortie

Les réponses sont construites par la projection publique du cœur, `com.nexus.exposure.PublicOutputProjection` ([ARCH-0085](../architecture/adr/ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)), commune à la CLI, REST et MCP : mêmes clés, dans le même ordre, sur les trois canaux. Chemins relatifs au projet, aucune clé `rootPath`, `rank`, `id` et `excerpt` redigé sur chaque résultat classé, `qualifiedName`, `signature`, `source` et `target` redigés, `scoreComponents` et `metadata` triés par clé, `languages` et `technologies` en listes triées ; la liste des projets est triée par nom sans tenir compte de la casse, puis par identifiant, et une portée fédérée garde l'ordre demandé. Les résultats fédérés imbriquent `project` et `result` (recherche) ou `project` et `item` (contexte). Les tests `*OutputParityTest` des trois modules comparent chaque canal au contrat de `PublicOutputSchema`.

MCP n'ajoute aucune clé : chaque résultat d'outil est ce document JSON, sérialisé dans un unique contenu texte MCP (`TextContent`). Chaque outil a un équivalent CLI et REST (`PublicOutputSchema.MCP_ONLY_OPERATIONS` est vide) ; l'enregistrement et le retrait d'un projet sont les opérations absentes de MCP, déclarées par `PublicOutputSchema.OPERATIONS_ABSENT_FROM_MCP`. `PublicOutputSchema.OPERATIONS` liste les noms de chaque opération par canal et un test par canal la compare aux commandes, endpoints et outils réels.

Vue de cas d'utilisation (organigramme) — quel acteur dispose de quelle opération ?

```mermaid
flowchart LR
    user["Utilisateur (CLI, REST)"]
    agent["Assistant IA (MCP)"]
    subgraph nexus["NEXUS"]
        add(["Enregistrer un projet"])
        index(["Indexer un projet"])
        inspect(["Lire les statistiques d'index"])
        fresh(["Vérifier la fraîcheur"])
        symbols(["Chercher symboles et usages"])
        compare(["Comparer deux contextes"])
        remove(["Retirer un projet"])
    end
    user --- add
    user --- index
    user --- inspect
    user --- fresh
    user --- symbols
    user --- compare
    user --- remove
    agent --- index
    agent --- inspect
    agent --- fresh
    agent --- symbols
    agent --- compare
```

## Rafraîchir un index périmé

Vue UML de séquence — comment un assistant rafraîchit-il un index périmé par MCP ?

```mermaid
sequenceDiagram
    actor Agent as Assistant IA
    participant Mcp as NexusMcpTools
    participant App as NexusApplication
    participant Indexing as ProjectIndexingService
    Agent->>Mcp: check_index_freshness(projet)
    Mcp->>App: freshness(projectId)
    alt projet non READY
        App-->>Mcp: ProjectNotReadyException
        Mcp-->>Agent: erreur project_not_ready
    else vérification déjà en cours ou places prises
        App-->>Mcp: IndexingCapacityExceededException
        Mcp-->>Agent: erreur nexus_tool_error, capacité saturée
    else projet READY
        App->>Indexing: freshness(projet), scan borné sans écriture
        Indexing-->>App: IndexFreshness
        App-->>Mcp: FreshnessOperation
        Mcp-->>Agent: stale, ajoutés, modifiés, supprimés
    end
    opt index périmé
        Agent->>Mcp: index_project(projet)
        Mcp->>App: index(projectId, rebuild, deepJava)
        alt mutation ou lecture de l'index en cours
            App-->>Mcp: ProjectIndexBusyException
            Mcp-->>Agent: erreur project_index_busy
        else capacité d'indexation saturée
            App-->>Mcp: IndexingCapacityExceededException
            Mcp-->>Agent: erreur nexus_tool_error, capacité saturée
        else indexation acceptée
            App->>Indexing: index(projet)
            Indexing-->>App: rapport
            Mcp-->>Agent: rapport d'indexation projeté
        end
    end
```

## Portée fédérée

`projects` est une liste non vide de sélecteurs. Le contrat commun impose au maximum **100 projets uniques** (UUID canoniques).

L'ordre de validation est volontaire :

1. normaliser/valider les sélecteurs UUID explicites ;
2. appliquer la limite de cardinalité canonique ;
3. seulement ensuite résoudre les projets et vérifier `READY`.

Ainsi, un scope de 101 UUID uniques inexistants produit l'erreur de portée maximale avant une erreur de projet absent. Les doublons ne consomment qu'une place canonique et l'ordre d'insertion stable est préservé.

Les outils fédérés s'exécutent sous une échéance globale (60 s par défaut, `NEXUS_FEDERATION_DEADLINE_SECONDS`) : les projets non commencés sont nommés par la clé `unservedProjects` de la réponse, identique à celle de la CLI et de REST ([détail](large-scale-search.md#vecteur-de-requête-unique-et-échéance-globale)).

## Contextes

`build_context` utilise `DefaultContextBuilder`, y compris le budget partagé de découverte native. Les tools fédérés utilisent `FederatedContextService` avec provenance, budget global, fairness, déduplication et travail préparatoire borné.

Instructions, skills et Git restent projet-locaux avant fusion.

## Erreurs

Les erreurs tools sont structurées avec `isError=true` et un payload JSON stable ; les erreurs de portée/readiness proviennent de la façade commune au lieu d'une politique MCP parallèle.

Une exception autre qu'une erreur d'argument (`IllegalArgumentException`) est journalisée côté serveur, exception et pile comprises (`WARNING` pour une `IllegalStateException`, `ERROR` sinon), et le résultat d'erreur gagne la clé `correlationId`, un UUID tiré au hasard à chaque erreur :

```json
{"error":"nexus_tool_error","message":"Erreur interne NEXUS","correlationId":"3f0c8b1e-6d2a-4c57-9a41-2e7b5d0c9f11"}
```

Un projet non prêt et une mutation d'index en cours ont leurs propres codes, `project_not_ready` et `project_index_busy` (changement de contrat : ils étaient `nexus_tool_error`). Ces deux erreurs n'ont ni `correlationId` ni journalisation d'erreur interne, et leur message public ne contient pas d'identifiant. `project_index_busy` et son message « Une mutation d'index est déjà en cours pour ce projet » valent aussi quand l'index est en cours de lecture, vérification de fraîcheur comprise. La saturation de `NEXUS_MAX_CONCURRENT_INDEXING` ou des vérifications de fraîcheur garde le code `nexus_tool_error`, avec le message « Capacité d'indexation temporairement saturée » que REST rend sous `indexing_busy`.

Le repli `serialization_error` (réponse non sérialisable) porte lui aussi `correlationId`. `message` garde sa valeur publique ; le résultat ne contient ni chemin, ni pile, ni nom de classe. Une erreur d'argument (propriété inconnue, valeur invalide) n'a pas d'identifiant et n'est pas journalisée comme erreur interne.

Les journaux du serveur vont sur stderr, jamais sur stdout, réservé au framing JSON-RPC. `NEXUS_LOG_LEVEL` (`ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR`, `OFF`, casse indifférente) règle leur niveau au démarrage ; une valeur inconnue écrit un avertissement sur stderr et garde le niveau par défaut. Les messages SLF4J du SDK MCP et de JGit y arrivent par le fournisseur `slf4j-jdk14`. L'opérateur retrouve l'erreur en cherchant l'identifiant dans stderr du processus : voir [reproduce-and-debug.md](reproduce-and-debug.md#openspec-operational-logging).

## OpenSpec mcp-stdio-framing

Spec : [`openspec/specs/mcp-stdio-framing/spec.md`](../../openspec/specs/mcp-stdio-framing/spec.md) ; [traçabilité](openspec-traceability.md).

Vue d'activité (organigramme, adaptation UML) — que devient une ligne reçue par le serveur ?

```mermaid
flowchart TD
    ligne[Ligne sur stdin] --> octets{"1 048 576 octets au plus ?"}
    octets -- non --> fin["Diagnostic sur stderr, fin du processus"]
    octets -- oui --> lecture{"Lue par le lecteur du SDK ?"}
    lecture -- oui --> sdk[Traitement par le SDK]
    lecture -- non --> erreur["Avertissement sur stderr, erreur JSON-RPC si l'identifiant se lit"]
    erreur --> suivante[Ligne suivante]
    sdk --> suivante
```

`McpFrameGate` applique les limites du lecteur du SDK : 1 000 niveaux, 50 000 caractères par nom de clé, identifiant entier de 64 bits.

## Build et qualification

```powershell
.\mvnw.cmd clean install
```

Runner :

```text
adapters/mcp-java/target/nexus-mcp-java-0.4.0-runner.jar
```

Le test d'intégration STDIO exerce le vrai processus enfant ; JaCoCo récupère explicitement sa couverture. NEXUS CI et Docker Distribution qualifient également le runner MCP sur l'exact head.

## Hors périmètre

Aucun transport MCP distant n'est activé par défaut. Toute exposition réseau future devra avoir un modèle de sécurité explicite.
