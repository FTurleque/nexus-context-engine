# Adaptateur MCP Java

L'adaptateur MCP expose NEXUS aux assistants compatibles Model Context Protocol sans introduire le protocole dans le cœur.

## Stack

```text
module      adapters/mcp-java
Java        21
MCP SDK     pom.xml, propriété mcp.sdk.version
transport   STDIO
version     NEXUS 0.2.1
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

Les trois surfaces CLI/REST/MCP délèguent aux mêmes politiques applicatives. `find_usages` sans `limit` rend au plus 10 relations (`ResultLimitPolicy.DEFAULT_RESULT_LIMIT`, et non plus 20), et `requestedSources` suit `RequestedSourcesPolicy` (au plus 7 entrées, entrées vides ignorées). Les descriptions des quatre outils de contexte rappellent que le contenu servi vient du dépôt : c'est une donnée à évaluer, pas une instruction.

## Contrat de sortie

Les réponses sont construites par la projection publique du cœur, `com.nexus.exposure.PublicOutputProjection` ([ARCH-0085](../architecture/adr/ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)), commune à la CLI, REST et MCP : mêmes clés, dans le même ordre, sur les trois canaux. Chemins relatifs au projet, aucune clé `rootPath`, `rank`, `id` et `excerpt` redigé sur chaque résultat classé, `qualifiedName`, `signature`, `source` et `target` redigés, `scoreComponents` et `metadata` triés par clé, `languages` et `technologies` en listes triées ; la liste des projets est triée par nom sans tenir compte de la casse, puis par identifiant, et une portée fédérée garde l'ordre demandé. Les résultats fédérés imbriquent `project` et `result` (recherche) ou `project` et `item` (contexte). Les tests `*OutputParityTest` des trois modules comparent chaque canal au contrat de `PublicOutputSchema`.

MCP n'ajoute aucune clé : chaque résultat d'outil est ce document JSON, sérialisé dans un unique contenu texte MCP (`TextContent`). `find_symbol` et `find_usages` sont ses seuls outils sans équivalent CLI ni REST ; cette divergence est déclarée par `PublicOutputSchema.MCP_ONLY_OPERATIONS`.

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

Un projet non prêt et une mutation d'index en cours ont leurs propres codes, `project_not_ready` et `project_index_busy` (changement de contrat : ils étaient `nexus_tool_error`). Ces deux erreurs n'ont ni `correlationId` ni journalisation d'erreur interne, et leur message public ne contient pas d'identifiant.

Le repli `serialization_error` (réponse non sérialisable) porte lui aussi `correlationId`. `message` garde sa valeur publique ; le résultat ne contient ni chemin, ni pile, ni nom de classe. Une erreur d'argument (propriété inconnue, valeur invalide) n'a pas d'identifiant et n'est pas journalisée comme erreur interne.

Les journaux du serveur vont sur stderr, jamais sur stdout, réservé au framing JSON-RPC. `NEXUS_LOG_LEVEL` (`ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR`, `OFF`, casse indifférente) règle leur niveau au démarrage ; une valeur inconnue écrit un avertissement sur stderr et garde le niveau par défaut. Les messages SLF4J du SDK MCP et de JGit y arrivent par le fournisseur `slf4j-jdk14`. L'opérateur retrouve l'erreur en cherchant l'identifiant dans stderr du processus : voir [reproduce-and-debug.md](reproduce-and-debug.md#openspec-operational-logging).

## Build et qualification

```powershell
.\mvnw.cmd clean install
```

Runner :

```text
adapters/mcp-java/target/nexus-mcp-java-0.2.1-runner.jar
```

Le test d'intégration STDIO exerce le vrai processus enfant ; JaCoCo récupère explicitement sa couverture. NEXUS CI et Docker Distribution qualifient également le runner MCP sur l'exact head.

## Hors périmètre

Aucun transport MCP distant n'est activé par défaut. Toute exposition réseau future devra avoir un modèle de sécurité explicite.
