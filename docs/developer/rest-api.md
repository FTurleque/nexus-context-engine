# Adaptateur REST NEXUS

L'adaptateur Quarkus expose `NexusApplication` sans introduire Quarkus dans le cœur.

## Stack

```text
module      adapters/rest-quarkus
Java        21
Quarkus     pom.xml, propriété quarkus.platform.version
version     NEXUS 0.4.0
```

Build :

```powershell
.\mvnw.cmd clean install
```

Lancement :

```powershell
java -jar .\adapters\rest-quarkus\target\quarkus-app\quarkus-run.jar
```

Par défaut, l'API reste local-first sur `127.0.0.1:8080`.

## Architecture

```text
Client HTTP
  ↓
Resources REST / DTO / ApiMapper → PublicOutputProjection (cœur)
  ↓
NexusApiApplicationService
  ↓
NexusApplication
```

## Endpoints principaux

Listener applicatif :

```text
GET  /api/v1/projects
POST /api/v1/projects
GET  /api/v1/projects/{projectId}
DELETE /api/v1/projects/{projectId}
POST /api/v1/projects/{projectId}/index
GET  /api/v1/projects/{projectId}/index
GET  /api/v1/projects/{projectId}/freshness
POST /api/v1/projects/{projectId}/symbols
POST /api/v1/projects/{projectId}/usages
POST /api/v1/projects/{projectId}/search
POST /api/v1/projects/{projectId}/context
POST /api/v1/federated/search
POST /api/v1/federated/context
POST /api/v1/context/compare
```

Listener de management séparé, lié par défaut à `127.0.0.1:9000` :

```text
GET  /q/health
GET  /q/health/ready
GET  /q/metrics
```

Les endpoints `/q/*` ne sont pas servis par le listener applicatif. Cette séparation évite de publier accidentellement les métriques/health lorsqu'un reverse proxy expose l'API métier.

Les lectures indexées exigent un projet `READY`. C'est le cas de `GET /api/v1/projects/{projectId}/index` (statistiques de l'index) : sur un projet qui n'est pas `READY`, il répond `409` avec l'erreur `project_not_ready`.

`GET …/freshness` compare les fichiers courants à l'index sans rien écrire et rend des nombres, jamais un nom de fichier ; il coûte un parcours complet du projet. « À jour » porte sur les seuls fichiers du projet que le scan retient, ni sur un import externe, ni sur la configuration de NEXUS. Deux vérifications au plus s'exécutent à la fois, une seule par projet : au-delà, la réponse est `503` `indexing_busy` avec `Retry-After: 1`. `POST …/symbols` (corps `query`, `limit`) et `POST …/usages` (corps `symbol`, `limit`) appliquent la limite par défaut et le maximum de la recherche.

`POST /api/v1/context/compare` (corps `before` et `after`, deux sorties de contexte) rend leurs écarts sans lire ni écrire aucun projet ([règles](context-building.md#openspec-context-comparison)). Document invalide ou hors borne : `400` `bad_request` ; corps de plus de 1 048 576 octets : `413`. Comme aucun projet n'est résolu, seul le jeton s'applique, pas les racines autorisées.

`POST …/index?deepJava=true` sur une racine absente de `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS` répond `400` `bad_request` et ne change pas l'état du projet.

`DELETE /api/v1/projects/{projectId}` retire le projet du registre et supprime ses index et son workspace JDT LS, sans toucher aux fichiers du dépôt, et répond `204`. Il prend une place de `NEXUS_MAX_CONCURRENT_INDEXING` pendant le retrait. Mêmes jeton et racines autorisées que les autres endpoints : un projet dont la racine n'existe plus est refusé quand `NEXUS_REST_ALLOWED_PROJECT_ROOTS` est défini ; il se retire par la CLI.

| Cas du `DELETE` | Réponse |
|---|---|
| projet inconnu, ou hors des racines autorisées | `400` `bad_request` |
| jeton absent ou invalide | `401` `UNAUTHORIZED` |
| indexation ou lecture en cours sur le projet, vérification de fraîcheur comprise | `409` `project_index_busy`, `Retry-After: 1`, rien n'est modifié |
| capacité d'indexation saturée | `503` `indexing_busy`, `Retry-After: 1`, rien n'est modifié |
| un répertoire d'index ou de workspace est symbolique | `500` `io_error`, rien n'est modifié |
| un fichier dérivé ne peut pas être supprimé | `500` `io_error` ; le projet est déjà retiré, le répertoire d'index restant est signalé au démarrage suivant |

## Contrat de sortie

Les réponses sont construites par la projection publique du cœur, `com.nexus.exposure.PublicOutputProjection` ([ARCH-0085](../architecture/adr/ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)), commune à la CLI, REST et MCP : mêmes clés, dans le même ordre, sur les trois canaux. Chemins relatifs au projet, aucune clé `rootPath`, `rank`, `id` et `excerpt` redigé sur chaque résultat classé, `qualifiedName`, `signature`, `source` et `target` redigés, `scoreComponents` et `metadata` triés par clé, `languages` et `technologies` en listes triées ; la liste des projets est triée par nom sans tenir compte de la casse, puis par identifiant, et une portée fédérée garde l'ordre demandé. Les résultats fédérés imbriquent `project` et `result` (recherche) ou `project` et `item` (contexte). Les tests `*OutputParityTest` des trois modules comparent chaque canal au contrat de `PublicOutputSchema`.

REST n'ajoute aucune clé : les endpoints renvoient les records `PublicOutput` tels quels.

## Limites de requête

Les endpoints mono-projet et fédérés appliquent les mêmes politiques centrales :

- requête textuelle : limite UTF-8 définie par `QueryPolicy` ;
- résultats publics : maximum `ResultLimitPolicy.MAX_RESULT_LIMIT` ;
- budget contexte : maximum `ContextBudgetPolicy.MAX_CONTEXT_TOKEN_BUDGET` ;
- portée fédérée : maximum **100 projets uniques** ;
- `requestedSources` : au plus 7 entrées (le nombre de types de source) ; une entrée vide ou blanche est ignorée, la casse et les blancs de bordure aussi, une valeur inconnue est refusée (`400 bad_request`). Le champ est lu comme une liste : huit entrées identiques sont refusées comme sur MCP, sans déduplication préalable. Une liste réduite à des entrées vides ou blanches (`[""]`, `[" "]`) vaut « aucun filtre » ; [Existant vérifié] c'est un assouplissement par rapport à l'ancien `400 Source de contexte inconnue` de REST sur l'entrée vide. La règle est `RequestedSourcesPolicy`, commune à REST et MCP ; la CLI n'a pas cette option (divergence déclarée).

Une valeur hors limite est rejetée en `400 bad_request` avant l'exécution de la recherche/construction de contexte.

Le champ `constraints` existe encore dans les DTO pour compatibilité de contrat, mais aucune sémantique de contrainte n'est actuellement implémentée. Une map non vide est donc **refusée explicitement en 400** ; elle n'est jamais ignorée silencieusement.

## Lecture et écriture JSON (Jackson 3)

Quarkus 4 sérialise avec Jackson 3 (`tools.jackson`), alors que le cœur, la CLI et le serveur MCP restent sur Jackson 2 ; seules les annotations (`com.fasterxml.jackson.annotation`) sont communes.

- Un champ inconnu (`quarkus.jackson.fail-on-unknown-properties=true`), un type invalide et un JSON tronqué sont refusés en `400`. En production le corps de ce `400` est vide ; en mode dev ou test, Quarkus y renvoie un objet JSON (`objectName`, `attributeName`, `line`, `column`, `value`) dont les clés sont triées par ordre alphabétique. Ces corps ne passent pas par `ErrorResponse`.
- Un jeton résiduel après l'objet JSON (`{"query":"x"} {}`) est ignoré (`quarkus.jackson.fail-on-trailing-tokens=false`) : le contrat des clients existants l'accepte, et seul le premier document est lu. Risque résiduel : un proxy ou un WAF qui validerait le dernier document, ou le corps entier, peut voir une requête différente de celle que NEXUS interprète. Pour durcir, retirer la propriété : le défaut de Jackson 3 répond alors `400`.
- L'ordre des clés est celui des composantes des records de `PublicOutput`.
- Les réponses nominales annoncent `Content-Type: application/json` sans paramètre `charset` ; l'encodage est UTF-8.

## Fédération

Les requêtes fédérées acceptent au maximum **100 projets uniques**. La cardinalité canonique est validée avant la résolution/readiness ; une requête contenant 101 UUID uniques échoue donc avec l'erreur de portée avant tout `PROJECT_NOT_FOUND` qui résulterait d'une résolution ultérieure.

Une portée valide est ensuite résolue, vérifiée `READY` et traitée par les services fédérés communs, sous une échéance globale : les projets non commencés à l'échéance sont nommés par la clé `unservedProjects` des réponses fédérées (voir [Vecteur de requête unique et échéance globale](large-scale-search.md#vecteur-de-requête-unique-et-échéance-globale)).

## Sécurité REST

### Loopback

Loopback est le défaut sûr. Le contrat distant ne s'applique pas à un listener strictement loopback.

Un listener loopback se déclare par l'un des hôtes littéraux `127.0.0.1`, `localhost` ou `::1` : `NexusRestExposureGuard` refuse au démarrage toute autre adresse ou alias loopback (par exemple `127.0.0.2`), auquel le contrôle d'hôte répondrait `403` à chaque requête.

Sur un listener loopback (trust-local, jeton loopback ou posture locale durcie), le filtre JAX-RS `@PreMatching` `NexusRestLoopbackTransportFilter` contrôle chaque requête avant la résolution de ressource et avant l'authentification :

- l'en-tête `Host` doit désigner littéralement `127.0.0.1`, `localhost` ou `[::1]`, avec ou sans port ; un autre nom, un en-tête absent ou un nom DNS qui se résoudrait vers loopback est refusé ;
- un en-tête `Origin` n'est accepté que s'il désigne `http://` ou `https://` suivi de l'un de ces hôtes ; `Origin: null` et toute origine distante sont refusés ;
- une requête sans `Origin` (client en ligne de commande, assistant) est acceptée.

Le refus est une réponse `403` au corps fixe `{"error":"FORBIDDEN","message":"Requête refusée par le contrôle de transport local"}`, sans la valeur reçue ni la configuration attendue. Un client local derrière un alias de nom ou un proxy local doit appeler `127.0.0.1`, ou passer par une exposition non-loopback authentifiée. Le filtre décide une fois, à sa construction, s'il s'applique : il reste actif sauf si `quarkus.http.host` se résout avec certitude vers une adresse non loopback, et un échec de résolution le garde actif. Hors loopback, ce filtre est inactif et seul le garde de démarrage s'applique. Le listener de management (`127.0.0.1:9000`, `/q/health`, `/q/metrics`) n'est pas couvert par ce filtre : voir le risque résiduel décrit dans [`rest-exposure-security.md`](rest-exposure-security.md).

Risque navigateur du mode trust-local : `NEXUS_REST_TRUST_LOCAL=true` supprime l'authentification. Le contrôle d'hôte et d'origine écarte les pages web distantes et le DNS rebinding, mais fait toujours confiance aux processus locaux et aux pages servies depuis une origine loopback (par exemple un autre serveur de développement sur `http://localhost:3000`). Sur un poste qui exécute des applications web locales, préférer le jeton loopback ; si trust-local est conservé, déclarer aussi `NEXUS_REST_ALLOWED_PROJECT_ROOTS` pour borner l'enregistrement de projets à une allowlist de racines. Cette allowlist reste une recommandation en trust-local. Voir [`rest-exposure-security.md`](rest-exposure-security.md).

### Exposition non-loopback

Elle exige simultanément :

- `NEXUS_REST_API_TOKEN` généré par un CSPRNG et conforme au gate structurel NEXUS ;
- `NEXUS_REST_ALLOWED_PROJECT_ROOTS` non vide ;
- un `NEXUS_REST_EXPOSURE_MODE` supporté ;
- un transport Quarkus effectif compatible avec ce mode.

Le gate de token exige au moins 32 octets et rejette les chaînes dont la diversité de caractères est manifestement insuffisante. Cette heuristique est uniquement un filtre structurel : elle **ne mesure pas l'entropie cryptographique** et ne peut pas prouver qu'une chaîne statique est imprévisible. Le secret doit donc être généré par une source cryptographiquement sûre, par exemple :

```bash
openssl rand -hex 32
```

Le listener de management doit rester non publié. Sa valeur par défaut NEXUS est `127.0.0.1:9000`.

### `direct-https`

Le démarrage échoue si :

- `quarkus.http.insecure-requests` n'est pas `disabled` ;
- aucun key material TLS serveur Quarkus effectif n'est configuré.

Une simple étiquette `direct-https` n'est pas une preuve de TLS.

### `reverse-proxy-https`

Le backend doit satisfaire les mêmes garanties TLS que `direct-https`, puis en plus :

- `quarkus.http.proxy.proxy-address-forwarding=true` ;
- `quarkus.http.proxy.trusted-proxies` explicite et non vide ;
- aucune plage de confiance globale telle que `0.0.0.0/0` ou `::/0`.

### `loopback-forward`

Réservé au runtime Docker avec publication hôte déclarée sur loopback.

### Réglage invalide : le démarrage échoue

`NexusApiApplicationService` ouvre NEXUS au démarrage (`@Startup`), après `NexusRestExposureGuard`. Une borne `NEXUS_*` hors limites, une URL Ollama refusée ou un stockage inutilisable arrêtent le processus, au lieu d'un service vivant qui répondrait `500` à chaque requête alors que sa sonde de liveness répond. CLI et MCP ne changent pas.

Le journal porte `NEXUS REST ne démarre pas :` suivi de la cause. Ce message est coupé au premier chemin ou à la première URL (`<masqué>`), ne reprend jamais une URL illisible, et la pile jointe ne garde que les types d'exception. Une panne de stockage n'y donne que le type de l'erreur : vérifier `NEXUS_HOME` et ses droits.

## Sémantique / Ollama

L'adaptateur utilise la même `SemanticSearchConfiguration` que CLI/MCP. Sans `NEXUS_SEMANTIC_PROVIDER`, aucun provider d'embeddings n'est créé.

Un endpoint Ollama distant doit utiliser HTTPS. HTTP reste autorisé pour `localhost`, `127.0.0.0/8` et `::1`. Une configuration HTTP distante nécessite un opt-in administratif explicite :

```text
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true
```

Les credentials intégrés dans `NEXUS_OLLAMA_BASE_URL` sont refusés. Les contenus à forte probabilité de secret sont redigés avant l'appel au provider d'embeddings.

## Observabilité

Les métriques applicatives n'utilisent ni requête, ni contenu source, ni chemin projet comme label. Readiness distingue état service et états projets.

En tests, `quarkus.management.test-port=0` laisse le système choisir un port libre ; des tests dédiés vérifient à la fois l'absence de `/q/*` sur le listener applicatif et leur présence sur le listener de management.

## Erreurs internes et identifiant de corrélation

Une erreur 500 produite par `IOExceptionMapper` (`io_error`) ou par `IllegalStateExceptionMapper` (`internal_state_error`, qui ne rend plus que cette réponse : les conflits 409 ont leurs propres mappers par type) est journalisée côté serveur, exception et pile comprises, au niveau `ERROR`, et son corps JSON porte un champ `correlationId` : un UUID tiré au hasard à chaque erreur, qui ne dérive ni de la requête, ni de l'exception, ni d'un chemin.

```json
{"error":"io_error","message":"Une erreur interne d'entrée/sortie s'est produite","correlationId":"3f0c8b1e-6d2a-4c57-9a41-2e7b5d0c9f11"}
```

Le champ est facultatif et absent des autres réponses : `400 bad_request`, `403`, `409 project_not_ready` et `project_index_busy`, `429`, `503 indexing_busy`, qui ne changent pas. `error` et `message` gardent leurs valeurs ; la réponse ne contient ni chemin, ni pile, ni nom de classe d'exception.

Pour diagnostiquer, l'opérateur cherche l'identifiant dans le journal Quarkus (sortie du conteneur Docker) : l'enregistrement `Erreur interne NEXUS <code> [<identifiant>]` porte l'exception d'origine. Le niveau se règle par `quarkus.log.level` ou `QUARKUS_LOG_LEVEL` ; voir [reproduce-and-debug.md](reproduce-and-debug.md#openspec-operational-logging).

## Qualification

Le reactor Maven, NEXUS CI et Docker Distribution qualifient l'adaptateur sur le SHA exact concerné. Le smoke Docker REST exerce le listener packagé ; les tests unitaires couvrent les combinaisons TLS/proxy acceptées et rejetées.

Voir [`ci-and-supply-chain.md`](ci-and-supply-chain.md) et [`../architecture.md`](../architecture/overview.md).

## Contrat de hardening du 9 septembre 2026

Voir [SEC-0082](../architecture/adr/SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md)
pour la distinction entre traversée strict et compatibility. Le fallback sans
`SecureDirectoryStream` est best-effort : la revalidation ne détecte pas un ABA
restauré. `NEXUS_REQUIRE_STRICT_PATH_IO=true` le refuse avant ouverture du fichier.
REST HTTPS distant et REST loopback hardened exigent ce flag ainsi que
`NEXUS_REQUIRE_PRIVATE_STORAGE=true`. Le mode Docker `loopback-forward` reste local
selon sa déclaration opérateur. Windows/UNC local conserve la compatibilité.
`READY` atteste la génération indexée revalidée, sans snapshot atomique du
filesystem vivant. Les mutations détectées restent refusées.

Les contextes REST/MCP/CLI projettent les chemins en repository-relative et
filtrent les diagnostics/métadonnées internes à la frontière de sortie. Les
requêtes client sont conservées séparément. La redaction des skills précède
estimation et sélection ; les compteurs décrivent le contenu effectivement fourni.

## OpenSpec public-output-projection

Spec : [`openspec/specs/public-output-projection/spec.md`](../../openspec/specs/public-output-projection/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md). Le contrat de sortie est décrit de la même façon dans [`mcp.md`](mcp.md) et [`cli.md`](cli.md) ; cette section porte la vue de la capacité pour les trois canaux.

### Comportement existant vérifié

| Fait | Nature | Source |
|---|---|---|
| Une seule classe construit les structures publiques (projets, symboles, résultats classés, recherche, recherche fédérée, contexte, contexte fédéré, usages, index) ; les adaptateurs les sérialisent sans les recomposer. | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutputProjection.java`, `core/src/main/java/com/nexus/exposure/PublicOutput.java` |
| Les trois canaux appellent cette projection : REST par `ApiMapper`, MCP par `NexusMcpTools`, CLI par `CliRenderer`. | [Existant vérifié] | `adapters/rest-quarkus/src/main/java/com/nexus/api/ApiMapper.java`, `adapters/mcp-java/src/main/java/com/nexus/mcp/NexusMcpTools.java`, `core/src/main/java/com/nexus/cli/CliRenderer.java` |
| L'ordre des clés JSON est l'ordre des composantes des records de `PublicOutput`. Le contrat de clés se lit sur ces records. | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutputSchema.java#keys` |
| Les divergences sont déclarées : la clé `command` ajoutée en tête des objets JSON de la CLI, l'absence d'option de sources demandées en CLI, `project add` et `project remove` absents de MCP, `minos-import` propre à la CLI. Aucune opération n'est propre à MCP. `PublicOutputSchema.OPERATIONS` porte les noms de chaque opération par canal. | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutputSchema.java`, `core/src/test/java/com/nexus/exposure/PublicOutputSchemaTest.java` |
| Les chemins passent par `PublicProjectPathPolicy.expose` pour les résultats classés, les symboles indexés et les éléments de contexte ; un chemin hors de la racine lève `IllegalStateException("Le chemin du résultat sort de la racine du projet")`. Un diagnostic d'indexation et l'erreur de fichier affichée par la CLI portent un `RepositoryPath` déjà validé, relatif par construction : la même politique le rend, avec redaction, sans ce contrôle. | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutputProjection.java#rankedResult`, `#symbolSearch`, `#contextItem`, `core/src/main/java/com/nexus/security/PublicProjectPathPolicy.java#expose`, `core/src/main/java/com/nexus/exposure/PublicContextPolicy.java#item` |
| Le record `Project` n'a pas de racine : aucune clé `rootPath` n'est exposée. | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutput.java#Project`, `core/src/test/java/com/nexus/exposure/PublicOutputProjectionTest.java` |
| `scoreComponents` est copié dans un `TreeMap` par la projection et trié de nouveau par les constructeurs des records ; les `metadata` de contexte sont des records typés (voir « Métadonnées de contexte typées »). | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutputProjection.java#rankedResult`, `#contextItem`, `core/src/main/java/com/nexus/exposure/ContextMetadataProjection.java`, `core/src/main/java/com/nexus/exposure/PublicOutput.java` |
| `qualifiedName` et `signature` (symbole) puis `source` et `target` (relation) passent par `SensitiveContentRedactor.redactField` ; `id` et `excerpt` d'un résultat classé aussi. | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutputProjection.java#symbol`, `#rankedResult`, `#relation` |
| `redactField` renvoie `[REDACTED]` quand la redaction refuse la valeur (`OversizedSecretException`), sans faire échouer la réponse. | [Existant vérifié] | `core/src/main/java/com/nexus/security/redaction/SensitiveContentRedactor.java#redactField`, `core/src/test/java/com/nexus/exposure/PublicOutputProjectionTest.java#anOversizedExternalSignatureIsMaskedWithoutFailingTheResponse` |
| Le rendu humain de la CLI lit la signature de la structure déjà projetée, donc redigée. | [Existant vérifié] | `core/src/main/java/com/nexus/cli/CliRenderer.java#renderSymbols`, `#target`, `core/src/test/java/com/nexus/cli/CliRendererSymbolRedactionTest.java#externalSignaturesAreRedactedOnEveryCliOutput` |
| `report.diagnostics` est une liste de textes `<code>: <message>[ : <chemin relatif>][ (<détail>)]`, la même en CLI, REST et MCP : le code, en majuscules, est stable. Le message et le détail passent par `PublicDiagnosticPolicy`, le chemin par `PublicProjectPathPolicy` puis la redaction. Liste des codes : [diagnostics d'indexation](indexing-pipeline.md#diagnostics-dindexation). | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicOutputProjection.java#indexingDiagnostics`, `core/src/test/java/com/nexus/exposure/PublicOutputProjectionTest.java#indexDiagnosticsAreRenderedWithTheirCodePathAndDetail`, `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest` |
| Le service REST renvoie les records `NexusApplication.*Operation` ; `ApiModels` ne contient que des DTO de requête et `ErrorResponse`. | [Existant vérifié] | `adapters/rest-quarkus/src/main/java/com/nexus/api/NexusApiApplicationService.java`, `adapters/rest-quarkus/src/main/java/com/nexus/api/ApiModels.java` |
| Une `IllegalStateException` qui n'est ni `ProjectNotReadyException` ni `ProjectIndexBusyException` devient un HTTP 500 `internal_state_error` côté REST, journalisé avec un `correlationId` (voir « Erreurs internes et identifiant de corrélation ») ; le mapper ne lit plus le texte du message. | [Existant vérifié] | `adapters/rest-quarkus/src/main/java/com/nexus/api/IllegalStateExceptionMapper.java`, `adapters/rest-quarkus/src/test/java/com/nexus/api/IllegalStateExceptionMapperTest.java` |

### Vues

Vue UML de séquence — comment une recherche devient-elle une sortie publique, et que deviennent un chemin hors racine ou un champ que la redaction refuse (existant) ?

```mermaid
sequenceDiagram
    autonumber
    participant Canal as CLI, REST ou MCP
    participant App as NexusApplication
    participant Proj as PublicOutputProjection
    participant Path as PublicProjectPathPolicy
    participant Red as SensitiveContentRedactor

    Canal->>App: search(projectId, query, limit, explain)
    App-->>Canal: SearchOperation avec RankedCandidate
    Canal->>Proj: search(project, query, limit, explain, durationMs, results)
    loop chaque RankedCandidate
        Proj->>Path: expose(project.rootPath(), candidate.path())
        alt chemin dans la racine du projet
            Path-->>Proj: chemin relatif, séparateur /
        else chemin hors de la racine
            Path-->>Proj: IllegalStateException
            Proj-->>Canal: l'exception remonte, aucune sortie produite
        end
        Proj->>Red: redactField(id, excerpt, qualifiedName, signature)
        alt valeur refusée par la redaction
            Red-->>Proj: [REDACTED]
        else valeur acceptée
            Red-->>Proj: valeur redigée
        end
        Proj->>Proj: scoreComponents copié dans un TreeMap
    end
    Proj-->>Canal: PublicOutput.Search
    Canal->>Canal: sérialisation, la CLI JSON ajoute command en tête
```

La projection est le seul endroit où le chemin, la redaction et l'ordre des composantes sont décidés ; l'erreur d'un chemin hors racine remonte au canal, dont le traitement n'est pas spécifié (voir Écarts). Exigences : `public-output-projection › Les chemins publics sont relatifs au projet`, `public-output-projection › L'ordre des composantes de score est déterministe`, `public-output-projection › Les métadonnées de symbole sont redigées à la sortie`.

Vue UML de classes — quelles structures portent le contrat de clés et où sont déclarées les divergences entre canaux (existant) ?

```mermaid
classDiagram
    class PublicOutputProjection {
        <<utility>>
        +project(ProjectDescriptor) Project
        +projectList(List) List
        +symbol(CodeSymbol) Symbol
        +rankedResult(ProjectDescriptor, RankedCandidate, int) RankedResult
        +search(...) Search
        +federatedSearch(...) FederatedSearch
        +context(...) Context
        +federatedContext(...) FederatedContext
        +symbolSearch(...) SymbolSearch
        +usages(...) Usages
        +index(...) Index
    }
    class PublicOutputSchema {
        <<utility>>
        +String CLI_COMMAND_FIELD
        +List OPERATIONS
        +List MCP_ONLY_OPERATIONS
        +List OPERATIONS_ABSENT_FROM_MCP
        +List CLI_ONLY_OPERATIONS
        +undeclaredOperations(Channel, Collection) List
        +undeclaredDivergences(List) List
        +keys(Class) List
        +divergences(Class, Object, List) List
    }
    class Search {
        +Project project
        +String query
        +int limit
        +boolean explain
        +long durationMs
        +List results
    }
    class FederatedSearch {
        +List projects
        +List results
    }
    class RankedResult {
        +int rank
        +String id
        +String type
        +String path
        +String excerpt
        +double score
        +SortedMap scoreComponents
        +List reasons
        +Symbol symbol
    }
    class Symbol {
        +String kind
        +String name
        +String qualifiedName
        +String signature
    }
    class Context {
        +List items
        +List excluded
        +ContextMetadata metadata
    }
    class ContextMetadata {
        <<sealed>>
    }
    class ContextItem {
        +String path
        +String content
        +SortedMap scoreComponents
        +String origin
        +String trust
    }
    class FederatedContext {
        +List projects
        +List items
    }
    class Project {
        +String id
        +String name
        +List languages
    }
    PublicOutputProjection ..> Search : produit
    PublicOutputProjection ..> FederatedSearch : produit
    PublicOutputProjection ..> Context : produit
    PublicOutputProjection ..> FederatedContext : produit
    PublicOutputSchema ..> Search : clés = composantes du record
    Search "1" *-- "0..*" RankedResult
    FederatedSearch "1" *-- "0..*" RankedResult
    RankedResult "1" --> "0..1" Symbol
    Context "1" *-- "0..*" ContextItem
    Context --> ContextMetadata
    ContextMetadata <|.. StandardContextMetadata
    ContextMetadata <|.. ExplainedContextMetadata
    FederatedContext "1" *-- "0..*" ContextItem
    Search --> Project
```

Les records sont imbriqués dans `PublicOutput` ; l'alias court est utilisé ici pour la lisibilité, et seuls les attributs utiles au contrat sont listés. `FederatedSearchResult` et `FederatedContextItem` (un `project` et un `result` ou un `item`) sont omis du schéma. Exigences : `public-output-projection › Les trois canaux exposent les mêmes clés`, `public-output-projection › Le REST réutilise les records d'opération du cœur`.

Vue organigramme (non UML) — comment un test de parité décide-t-il qu'un canal diverge du contrat (existant) ?

```mermaid
flowchart TD
    A[JSON réel d'un canal, désérialisé] --> B{objet JSON ?}
    B -- non --> X[écart : objet attendu]
    B -- oui --> C[retirer en tête les clés d'enveloppe admises, seulement command pour la CLI]
    C --> D{clés restantes = composantes du record, même ordre ?}
    D -- non --> Y[écart : clés trouvées au lieu des clés attendues]
    D -- oui --> E[descendre dans chaque record imbriqué et chaque liste de records]
    E --> D
    E --> F[liste d'écarts]
    X --> F
    Y --> F
    F --> G{liste vide ?}
    G -- oui --> H[parité conforme au contrat]
    G -- non --> I[le test de parité du canal échoue]
```

Chaque canal est comparé à `PublicOutputSchema.divergences` par son propre test ; aucun test ne compare deux canaux entre eux (voir Écarts). Exigences : `public-output-projection › Les trois canaux exposent les mêmes clés`.

### Métadonnées de contexte typées

`Context.metadata` et `FederatedContext.metadata` ne sont plus des maps : ce sont des interfaces scellées (`ContextMetadata`, `FederatedContextMetadata`) à deux records chacune. Sans `explain`, le record standard porte 49 clés (contexte simple) ou 22 clés (contexte fédéré) ; sous `explain`, quand le cache de contexte Git a des compteurs, le record « expliqué » ajoute `gitContextCache` (`capacity`, `entries`, `evictions`, `hits`, `misses`), si bien que le JSON hors `explain` est inchangé. Les composantes sont déclarées dans l'ordre lexicographique de leur nom, qui est l'ordre JSON historique ; les budgets de découverte et de matérialisation sont des sous-records (`NativeDiscoveryLimits`, `NativeDiscoveryWork`, `TaskMaterializationLimits`, `TaskMaterializationWork`). `PublicOutputSchema.divergences` descend dans ces records : une clé de `metadata` renommée ou ajoutée dans un canal est signalée. Les valeurs textuelles passent toujours par `PublicDiagnosticPolicy` (un chemin absolu y est remplacé), et `query` reste la requête du client. Sa borne de 100 000 valeurs se compte par collection, liste ou map, pas pour tout le contexte. Le cœur produit déjà des records ([métadonnées typées](architecture-implementation.md#openspec-core-package-boundaries)), que `ContextMetadataProjection` copie vers ceux-ci : une valeur absente ne compile pas, et `ContextMetadataReferenceTest` compare le JSON, octet pour octet, à une référence enregistrée. Les 11 clés lues par `scripts/self-smoke.ps1` sont des composantes du record standard.

### Écarts et limites

- [Écart] Le scénario « Recherche sur un projet de fixture » décrit la même requête exécutée sur les trois canaux et comparée. Trois tests, un par module, comparent chacun un canal au contrat `PublicOutputSchema` sur une fixture identique ; l'identité des clés entre canaux est donc transitive, sans comparaison directe des valeurs (`core/src/test/java/com/nexus/cli/CliOutputParityTest.java`, `adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpOutputParityTest.java`, `adapters/rest-quarkus/src/test/java/com/nexus/api/NexusRestOutputParityTest.java`).
- [Écart] Le scénario « Deux processus » (réponses identiques octet pour octet entre deux JVM, hors durée) n'a pas de test : les tests existants construisent les composantes dans deux ordres d'insertion au sein d'une seule JVM (`McpScoreComponentsOrderTest`, `RestScoreComponentsOrderTest`, `PublicOutputProjectionTest#scoreComponentsSerializeInKeyOrderWhateverTheInsertionOrder`). L'égalité octet pour octet de toute la réponse n'est pas vérifiée, et seul `scoreComponents` est comparé.
- [Écart] Le scénario « Élément de contexte » attend `path` = `src/main/java/App.java` sur les trois canaux. La valeur est vérifiée sur la projection (`PublicOutputProjectionTest#contextIsExposedWithRelativePathsAndSortedComponents`) et, pour la CLI, par l'absence de chemin absolu (`core/src/test/java/com/nexus/cli/NexusCliTest.java`) ; les tests REST et MCP ne comparent pas cette valeur.
- [Écart] Le scénario « Signature externe porteuse d'un secret » cite SCIP, MINOS et JDT et trois sorties (`find_symbol`, `search_code`, recherche REST). Le test MCP n'injecte que MINOS (`NexusMcpOutputParityTest#externalSymbolSignaturesAreRedactedBySymbolAndSearchTools`) ; le test REST appelle `ApiMapper.search` avec un symbole `scip` sans passer par HTTP (`NexusRestOutputParityTest#searchResponseRedactsExternalSymbolSignatures`) ; les trois fournisseurs ne sont couverts qu'au niveau de la projection (`PublicOutputProjectionTest#symbolMetadataFromExternalProducersIsRedacted`) et de la CLI (`CliRendererSymbolRedactionTest`).
- [Écart] Le scénario « Ajout d'un champ côté cœur » n'a pas de test. Le code est conforme au jour du relevé (aucun record d'opération dans `adapters/rest-quarkus/src/main`, hors `ApiModels`) ; la vérification archivée est une commande `git grep` ponctuelle (changement `2026-10-31-sprint-04-sortie-publique-et-redaction`, tâche 1.1), pas un test.
- [Écart] `docs/developer/rest-api.md` liste `POST /api/v1/projects/{projectId}/search` et `/context` mais pas les endpoints `/explain/search` et `/explain/context`, qui existent (`adapters/rest-quarkus/src/main/java/com/nexus/api/NexusResource.java`) et servent aux tests de parité. La liste existante n'est pas modifiée ici.
- Limite : la parité couvre, côté CLI, `search`, `search-federated`, `context`, `context-federated`, `context-compare`, `index`, `symbols`, `usages`, `freshness` et l'objet `index` de `inspect` ; les sorties JSON de `project add`, `project remove`, `minos-import`, `--help` et `--version` sont construites comme des maps ad hoc, avec ou sans morceaux projetés (`core/src/main/java/com/nexus/cli/CliRenderer.java#renderProject`, `#renderRemovedProject`, `#renderMinosImport`, `#renderUsage`, `#renderVersion`), et ne sont pas dans le test de parité.
- Limite : `Symbol.name` et `Symbol.sourceProvider` ne passent pas par `redactField` (`core/src/main/java/com/nexus/exposure/PublicOutputProjection.java#symbol`) ; la spec ne les liste pas. Le symbole d'un élément de contexte passe par `PublicDiagnosticPolicy.text`, avec repli `[REDACTED]` (`core/src/main/java/com/nexus/exposure/PublicContextPolicy.java#symbol`).
- Limite : le comportement des canaux face à un chemin hors racine n'est pas spécifié. Par lecture, REST renvoie HTTP 500 `internal_state_error` ; le comportement CLI et MCP n'a pas été relevé.

### Propositions et questions ouvertes

- [Proposition] Un test de parité unique indexant une fixture et comparant les valeurs de `path`, `id`, `excerpt` et `scoreComponents` des trois canaux rendrait le scénario « Recherche sur un projet de fixture » littéral.
- [Proposition] Un test qui lance deux JVM sur la même requête et compare les corps JSON, hors `durationMs`, fermerait le scénario « Deux processus ».
- [Proposition] Un contrôle automatisé (règle de `CoreArchitectureTest` étendue aux adaptateurs, ou test de réflexion) interdisant tout record d'opération dans le module REST fermerait le scénario « Ajout d'un champ côté cœur ».
- [Question] La redaction doit-elle aussi couvrir `Symbol.name` ? La spec ne liste que `signature`, `qualifiedName`, `source` et `target`.
- [Question] Quel doit être le comportement public des trois canaux quand la projection rencontre un chemin hors racine (erreur typée, résultat omis, code de sortie CLI) ?

## OpenSpec project-state-conflicts

Capacité livrée par `audit-1116-s6-contrats-adaptateurs-contexte` (specs synchronisées dans `openspec/specs/`) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Deux conflits d'état ont chacun un type d'exception, sous-classe d'`IllegalStateException` au message interne inchangé : `ProjectNotReadyException` (projet non `READY`, levée par `ProjectReadiness`) et `ProjectIndexBusyException` (mutation d'index déjà en cours, levée par `ProjectIndexLockManager` et par `ProjectIndexingService` quand une indexation ou un import du même projet est déjà en cours dans le processus). Les adaptateurs choisissent la réponse par le type, jamais par le texte du message.

```mermaid
sequenceDiagram
    participant Client
    participant Adapter as REST mapper ou NexusMcpTools
    participant App as NexusApplication
    Client->>Adapter: lecture ou indexation
    Adapter->>App: opération
    alt projet non READY
        App-->>Adapter: ProjectNotReadyException
        Adapter-->>Client: REST 409 project_not_ready, MCP error=project_not_ready
    else mutation d'index en cours
        App-->>Adapter: ProjectIndexBusyException
        Adapter-->>Client: REST 409 project_index_busy + Retry-After 1, MCP error=project_index_busy
    else autre IllegalStateException
        App-->>Adapter: IllegalStateException
        Adapter-->>Client: REST 500 internal_state_error, MCP error=nexus_tool_error
    end
```

Les messages publics sont ceux de REST (« Le projet n'est pas prêt pour cette opération », « Une mutation d'index est déjà en cours pour ce projet »), sans identifiant ni état. Les deux conflits ne sont ni journalisés comme erreurs internes ni accompagnés d'un `correlationId`.
