# Design

**Profil :** complet

## Contexte

L'état relu est celui de la proposition (preuves au HEAD `6e0a5aaf`, code identique au commit audité `7ec5c5dc`). Ce qui compte pour l'approche :

- [Existant vérifié] Les trois canaux sérialisent les records de `PublicOutput` produits par `PublicOutputProjection` (`ARCH-0085`, `docs/developer/rest-api.md:195-203`). `PublicOutputSchema.divergences` descend dans les composantes de type record et les listes de records, mais pas dans les `Map` (`core/src/main/java/com/nexus/exposure/PublicOutputSchema.java:56-86`) : `Context.metadata` et `FederatedContext.metadata`, des `SortedMap<String, Object>` (`PublicOutput.java:126,147`), échappent au contrat.
- [Existant vérifié] Avant projection, `PublicContextPolicy.metadata` retire `query`, passe le reste par `PublicDiagnosticPolicy.metadata` (filtrage des chemins et bornes de profondeur et de nombre de valeurs), puis remet la requête du client (`core/src/main/java/com/nexus/exposure/PublicContextPolicy.java:41-49`, `core/src/main/java/com/nexus/security/PublicDiagnosticPolicy.java:76-101`). Cette politique doit continuer de s'appliquer aux valeurs textuelles des records.
- [Existant vérifié] Le cœur a déjà un précédent d'erreur d'état typée mappée par type : `IndexingCapacityExceededException extends IllegalStateException` et `IndexingCapacityExceededExceptionMapper` (`core/src/main/java/com/nexus/index/IndexingCapacityExceededException.java:4`, `adapters/rest-quarkus/src/main/java/com/nexus/api/IndexingCapacityExceededExceptionMapper.java:11-15`).
- [Existant vérifié] REST masque le message d'une `IllegalArgumentException` en « Requête invalide » sauf deux cas listés (`adapters/rest-quarkus/src/main/java/com/nexus/api/IllegalArgumentExceptionMapper.java:20-35`) ; MCP renvoie le message filtré par `PublicDiagnosticPolicy` (`adapters/mcp-java/src/main/java/com/nexus/mcp/NexusMcpTools.java:262-267`). Les deux canaux n'ont donc pas le même texte d'erreur pour une entrée invalide, et ce change ne les aligne pas.
- [Existant vérifié] Les états de processus et leurs appelants : `NexusConfiguration.java:70-73`, `NexusApplicationFactory.java:133`, `NexusRestExposureGuard.java:29`, `ProjectIndexLockManager.java:76,94` (`IndexingCapacityGate.configuredLimit` puis `acquireShared`). `SecurityPolicy.Posture` est un record de deux chaînes brutes, validées à la lecture (`core/src/main/java/com/nexus/config/SecurityPolicy.java:52-64,76-78`).
- Prérequis : `audit-1116-s2-couverture-et-erreurs-tracees` modifie les mêmes mappers (journalisation, corrélation) ; `audit-1116-s5-frontieres-coeur-api-index` déplace `IndexingCapacityGate` et `ProjectIgnoreMatcher` et écrit l'ADR qui complète `ARCH-0076`. Les noms de paquet cités ci-dessous pour ces classes sont ceux d'avant S5 ; l'implémentation suit l'emplacement fixé par S5.

## Objectifs / Hors objectifs

**Objectifs :**
- `query-parameter-normalization` : les cinq exigences.
- `project-state-conflicts` : les cinq exigences.
- `process-wide-configuration` : les quatre exigences.
- `context-content-provenance` : les quatre exigences.
- `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique`.

**Hors objectifs :** aligner le texte des erreurs `400` REST sur MCP ; découper `ContextBuildMetadata.metadata` en étapes (`AUD-QUA-03`, S7) ; changer la sélection ou la priorité des instructions ; journaliser les erreurs (S2).

## Composants et responsabilités

Vue de composants (C4 niveau composant, rendue en `flowchart` à sous-graphes) : qui porte chaque contrat après le change ? La cible est en traits pleins ; la flèche pointillée est le chemin supprimé.

```mermaid
flowchart LR
    subgraph core["core (cœur)"]
        RSP["RequestedSourcesPolicy.parse (nouveau)"]
        RLP["ResultLimitPolicy.DEFAULT_RESULT_LIMIT"]
        PNR["ProjectNotReadyException (nouveau)"]
        PIB["ProjectIndexBusyException (nouveau)"]
        POP["PublicOutputProjection → PublicOutput.ContextMetadata / FederatedContextMetadata / ContextItem(origin, trust)"]
        POS["PublicOutputSchema (divergence CLI déclarée)"]
        PWS["ProjectFileLimits / SecurityPolicy / IndexingCapacityGate : refus d'une valeur différente"]
    end
    subgraph rest["adapters/rest-quarkus"]
        RAS["NexusApiApplicationService"]
        PNRM["ProjectNotReadyExceptionMapper (nouveau)"]
        PIBM["ProjectIndexBusyExceptionMapper (nouveau)"]
        ISEM["IllegalStateExceptionMapper : 500 seul"]
    end
    subgraph mcp["adapters/mcp-java"]
        MTA["McpToolArguments.requestedSources"]
        MCT["NexusMcpTools : codes par type, descriptions"]
    end
    RAS --> RSP
    MTA --> RSP
    MCT --> RLP
    PNRM --> PNR
    PIBM --> PIB
    MCT --> PNR
    MCT --> PIB
    ISEM -. "analyse de message supprimée" .-> PNR
```

- [Décision] La normalisation des sources est une classe du cœur (`com.nexus.search.candidate.RequestedSourcesPolicy`, à côté de `CandidateType`), sans dépendance vers un adaptateur. Elle prend une `Collection<?>` (MCP reçoit des objets JSON non typés, REST des `String`) et rend un `Set<CandidateType>` non modifiable. Couvre `query-parameter-normalization › REST et MCP convertissent les sources demandées par une même règle du cœur`.
- [Décision] Les deux exceptions vivent près de leur émetteur : `ProjectNotReadyException` dans `com.nexus.project` (levée par `ProjectReadiness.requireReady`), `ProjectIndexBusyException` dans le paquet du verrou d'index (levée par `ProjectIndexLockManager.busy`, emplacement fixé par S5). Les adaptateurs ont déjà le droit d'importer ces paquets pour des types d'erreur (précédent de `IndexingCapacityExceededExceptionMapper`, règles `ARCH-0075`).
- [Décision] Les adaptateurs restent minces : un mapper par type en REST, un `switch` par type dans `NexusMcpTools.tool(...)` en MCP. Aucune logique d'état n'y entre.

## Modèle de domaine et invariants

Vue de classes (UML) de la sortie publique cible : que devient le contrat de clés ? Couvre `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` et `context-content-provenance › Chaque élément de contexte porte sa provenance et sa confiance`.

```mermaid
classDiagram
    class Context {
        Project project
        String query
        ...
        List~ContextItem~ items
        ContextMetadata metadata
    }
    class FederatedContext {
        ...
        FederatedContextMetadata metadata
        List~Project~ unservedProjects
    }
    class ContextItem {
        String type
        String path
        ...
        boolean truncated
        String origin
        String trust
    }
    class ContextMetadata {
        double availableEstimatedTokens
        ...
        boolean gitEnabled
        int nativeSourcesDiscovered
        double reductionRatio
        boolean skillsExecuted
        "45 composantes, ordre lexicographique"
    }
    class FederatedContextMetadata {
        SortedMap~String,Integer~ allocationByProject
        ...
        String nativeSourceScope
        "23 composantes, ordre lexicographique"
    }
    Context *-- "1" ContextMetadata
    Context *-- "0..*" ContextItem
    FederatedContext *-- "1" FederatedContextMetadata
```

Adaptation de notation : les `...` remplacent les composantes inchangées ; la note entre guillemets résume la liste complète, qui vit dans le code.

- [Décision] Invariant d'ordre : les composantes des deux records de métadonnées sont déclarées dans l'ordre lexicographique de leur nom, qui est l'ordre JSON actuel (tri par clé de `PublicOutputProjection.sortedMetadata`). Un test compare la liste des composantes à sa version triée.
- [Décision] Invariant de types : chaque composante a un type scalaire, `String`, `List<String>`, `SortedMap<String, Integer|Long>` pour les tableaux par projet (clés libres : identifiant de projet), ou un record public dédié quand la structure a des clés fixes (limites et compteurs de découverte et de matérialisation). Aucune composante n'a le type `Object`.
- [Décision] Invariant d'alignement : une même notion dans les deux contextes porte le même nom de composante et le même type (par exemple les limites et le travail de découverte native).
- [Décision] Invariant de confiance : `origin` vaut `repository` et `trust` vaut `untrusted` pour tout élément construit à partir du contenu du dépôt indexé, c'est-à-dire tous les types actuels (`FILE`, `SYMBOL`, `TEST`, `DOCUMENTATION`, `INSTRUCTION`, `SKILL`, `GIT`). Les valeurs sont des constantes du cœur ; aucune n'est dérivée du contenu.
- [Proposition] Les valeurs sont des chaînes plutôt qu'un booléen, pour laisser place à une future provenance hors dépôt (par exemple une instruction fournie par l'opérateur) sans changer de type ; aucune autre valeur n'est créée par ce change.

## Traitements et interactions

### Conversion des sources demandées

Organigramme (cible) : comment une liste de sources devient-elle un filtre ? Couvre les trois premières exigences de `query-parameter-normalization`.

```mermaid
flowchart TD
    A["entrée : null, liste REST (Set<String>) ou valeur JSON MCP"] --> N{"null ?"}
    N -- oui --> E["Set.of() : aucun filtre"]
    N -- non --> L{"collection ?"}
    L -- non --> X1["IllegalArgumentException : requestedSources doit être un tableau"]
    L -- oui --> C{"taille > CandidateType.values().length ?"}
    C -- oui --> X2["IllegalArgumentException : au plus N éléments"]
    C -- non --> S{"chaque élément est une chaîne ?"}
    S -- non --> X3["IllegalArgumentException : uniquement des chaînes"]
    S -- oui --> T["trim, puis retrait des entrées vides"]
    T --> V{"chaque valeur restante est un CandidateType (casse ignorée, Locale.ROOT) ?"}
    V -- non --> X4["IllegalArgumentException : Source de contexte inconnue : valeur"]
    V -- oui --> R["Set<CandidateType> non modifiable (vide si tout a été retiré)"]
```

- [Décision] La règle retenue est celle de MCP (`McpToolArguments.java:72-99`), la plus tolérante sur les blancs et la seule bornée. Pour REST, une entrée vide passe de « refusée » à « ignorée » : c'est un assouplissement, sans requête jusque-là acceptée qui deviendrait refusée, hormis une liste de plus de sept entrées distinctes, qui échouait déjà sur une valeur inconnue.
- [Décision] Le message « Source de contexte inconnue » reste le même texte dans le cœur ; REST continue de le masquer en « Requête invalide » (`IllegalArgumentExceptionMapper`), MCP de l'exposer filtré.

### Conflits d'état

Séquence (UML) : comment un conflit d'état parvient-il au client ? Couvre `project-state-conflicts` (cinq exigences).

```mermaid
sequenceDiagram
    participant Client
    participant Adapter as REST mapper / NexusMcpTools
    participant App as NexusApplication
    participant Ready as ProjectReadiness
    participant Lock as ProjectIndexLockManager
    Client->>Adapter: lecture ou indexation
    Adapter->>App: opération
    alt projet non READY
        App->>Ready: requireReady(project)
        Ready-->>Adapter: ProjectNotReadyException (extends IllegalStateException)
        Adapter-->>Client: REST 409 project_not_ready / MCP isError, error=project_not_ready
    else mutation d'index en cours
        App->>Lock: acquire(projectId)
        Lock-->>Adapter: ProjectIndexBusyException (extends IllegalStateException)
        Adapter-->>Client: REST 409 project_index_busy + Retry-After: 1 / MCP isError, error=project_index_busy
    else autre IllegalStateException
        App-->>Adapter: IllegalStateException
        Adapter-->>Client: REST 500 internal_state_error / MCP isError, error=nexus_tool_error
    end
```

- [Existant vérifié] JAX-RS choisit le mapper du type le plus proche (`IndexingCapacityExceededExceptionMapper` coexiste déjà avec `IllegalStateExceptionMapper`). Les deux nouveaux mappers prennent donc le pas sans ordre à configurer.
- [Décision] En MCP, le `catch (Exception exception)` de `NexusMcpTools.tool` (`:235-238`) choisit le code d'erreur par type avant `safeMessage` ; les messages publics sont ceux de REST (« Le projet n'est pas prêt pour cette opération », « Une mutation d'index est déjà en cours pour ce projet »), sans identifiant.

## États et transitions

Vue d'états (UML) d'un état de processus : que se passe-t-il à la seconde installation ? Couvre `process-wide-configuration` (trois premières exigences).

```mermaid
stateDiagram-v2
    [*] --> NonInstalle
    NonInstalle --> Installe: configure(v) / acquireShared(v)
    Installe --> Installe: configure(v) même valeur, sans effet
    Installe --> Installe: configure(w ≠ v) refusé, IllegalStateException
    Installe --> NonInstalle: resetForTests() (tests seulement)
```

- [Décision] Valeur de référence comparée : pour `ProjectFileLimits`, la borne en octets ; pour `IndexingCapacityGate`, la limite du sémaphore ; pour `SecurityPolicy`, chaque posture normalisée (`trim`, casse ignorée, `null` et blanc équivalents). La normalisation évite qu'un `TRUE` de l'environnement et un `true` filtré soient vus comme différents ; une valeur invalide reste refusée à la lecture comme aujourd'hui.
- [Décision] La comparaison et l'installation se font sous verrou de classe (`synchronized`) pour que deux compositions concurrentes ne contournent pas le refus. Le champ reste `volatile` pour les lectures.
- [Décision] Avant installation, les valeurs par défaut et les propriétés JVM s'appliquent comme aujourd'hui (`ARCH-0086`, « avant leur installation… »). Une lecture n'installe rien.
- [Décision] `resetForTests()` est une méthode statique de chaque état, de visibilité la plus réduite que permettent les tests appelants ; un test d'architecture de `CoreArchitectureTest` (et son équivalent dans les adaptateurs) interdit tout appel depuis `src/main/java`. Couvre `process-wide-configuration › Les tests remettent les états de processus à zéro explicitement`.

## Contrats d'interface

- REST (`docs/developer/rest-api.md`) : `requestedSources` de `POST /api/v1/projects/{projectId}/context`, `/explain/context` et des endpoints fédérés ignore désormais les entrées vides et refuse plus de sept entrées (`400 bad_request`). `409 project_not_ready` et `409 project_index_busy` (+ `Retry-After: 1`) inchangés pour le client ; `500 internal_state_error` pour toute autre `IllegalStateException`.
- MCP (`docs/developer/mcp.md`) : résultat en erreur `{"error":"project_not_ready",…}` ou `{"error":"project_index_busy",…}` au lieu de `nexus_tool_error` pour ces deux cas (**BREAKING** pour un client qui testait l'ancien code) ; `find_usages` sans `limit` rend au plus `ResultLimitPolicy.DEFAULT_RESULT_LIMIT` relations au lieu de 20 ; descriptions des quatre outils de contexte complétées.
- Sortie publique (trois canaux) : `ContextItem` gagne `origin` et `trust` en fin de record (ajout de composante permis par `ARCH-0085`, « Ajouter un champ public en ajoutant une composante au record ») ; `metadata` garde ses clés et leur ordre.
- CLI (`docs/developer/cli.md`) : aucune option nouvelle ; `PublicOutputSchema` déclare l'absence de sources demandées en CLI (par exemple `CLI_WITHOUT_REQUESTED_SOURCES`), en plus de `CLI_COMMAND_FIELD` et `MCP_ONLY_OPERATIONS`.
- Port Java : `RequestedSourcesPolicy.parse(Object)` ou `parse(Collection<?>)` ; `ProjectNotReadyException(UUID, IndexStatus)` et `ProjectIndexBusyException(UUID)`, messages internes inchangés.

## Persistance et intégrité

Non applicable : aucun schéma SQLite ni index dérivé ne change ; métadonnées et provenance sont calculées à la construction du contexte.

## Transactions, concurrence et idempotence

- L'installation d'un état de processus est idempotente pour la même valeur et atomique sous verrou de classe (voir États et transitions).
- `ProjectIndexBusyException` est levée au même point que l'actuelle `IllegalStateException` (`ProjectIndexLockManager.java:222-231`) : aucun verrou n'est tenu quand elle sort.

## Sécurité et isolation

- [Décision] `trust` = `untrusted` sur tout contenu du dépôt ; NEXUS n'affirme jamais qu'un contenu est fiable. La mise en garde des descriptions MCP s'adresse au modèle qui lit la liste des outils.
- [Existant vérifié] Bornes déjà en place, reprises par le modèle de menace : `AGENTS.md` imbriqué servi seulement pour des cibles sous son répertoire, skills limitées à trois racines (`ProjectScanner.java:266-270`), `node_modules`, `dist`, `build` exclus (`ProjectIgnoreMatcher.java:40-54`), références `@chemin` confinées et limitées à cinq niveaux (`InstructionReferenceResolver.java:20-28`), configuration opérationnelle des agents écartée (`SEC-0033`), sources natives fédérées `project-local` (`FederatedContextService.java:370`).
- [Décision] Le modèle de menace écrit couvre : acteur (auteur d'un dépôt, d'une dépendance vendorisée, d'un sous-module ou d'une contribution externe), vecteurs (`AGENTS.md`, `CLAUDE.md`, `SKILL.md`, références `@chemin`), amplification par NEXUS (priorité et budget réservé), bornes existantes, marquage `trust`, limites restantes (pas de désactivation par projet, `vendor/` et `third_party/` découverts) et conduite attendue de l'agent.
- Les records de métadonnées gardent le filtrage de `PublicDiagnosticPolicy` sur leurs valeurs textuelles (`skillDiagnostics`, `gitDiagnostics`, `skillsSelected`…). Couvre le scénario « Valeurs redigées et filtrées ».

## Erreurs et reprise

- Nouvelles erreurs utilisateur, en français (`user-facing-error-language`) : refus d'une configuration de processus différente (nomme la variable, sans valeur sensible) ; refus d'une liste de sources trop longue (message MCP existant repris).
- Un refus de configuration à la composition empêche l'ouverture de la seconde `NexusApplication` ; la première reste utilisable.

## Observabilité

Non applicable dans ce change : la journalisation serveur des erreurs des mappers et du `catch` MCP est livrée par `audit-1116-s2-couverture-et-erreurs-tracees`. Les nouveaux mappers par type suivent la règle que S2 aura fixée pour les `409` (prérequis).

## Performance et mesure

Non applicable : aucune borne ni seuil nouveau. La conversion des sources porte sur sept entrées au plus ; la construction de records remplace des `put` dans une `LinkedHashMap`.

## Compatibilité, migration et retour arrière

- JSON de `metadata` : identique hors `explain` (test « Forme JSON inchangée »). Sous `explain`, la forme de `gitContextCache` dépend de Q3.
- Clés `origin` et `trust` ajoutées : un client qui ignore les clés inconnues n'est pas affecté ; un client à schéma strict doit les accepter. Changement signalé dans la section « Changements de contrat » de la description de la PR et dans `docs/developer/mcp.md` / `docs/developer/rest-api.md` (le dépôt n'a pas de fichier de notes de version).
- MCP : codes `project_not_ready` et `project_index_busy` (**BREAKING** ciblé), limite par défaut de `find_usages` passée de 20 à 10.
- REST : entrée vide de `requestedSources` acceptée (assouplissement), liste de plus de sept entrées refusée.
- Processus : une composition qui changeait silencieusement une valeur échoue désormais ; la CLI, le serveur MCP et le serveur REST composent une seule application par processus, donc aucun déploiement documenté n'est touché.
- Retour arrière : revenir au binaire précédent ; aucune donnée persistée n'est concernée.

## Décisions

- [Décision] Records typés pour toutes les clés de métadonnées, pas seulement les 11 du self-smoke : l'audit pose ce minimum, mais un record partiel et une `Map` résiduelle au même niveau JSON ne se comparent pas par `PublicOutputSchema` sans annotation Jackson dans le cœur, contraire à `ARCH-0085`. Alternative écartée : constantes partagées de noms de clés (le compilateur ne voit pas une clé oubliée).
- [Décision] Champs `origin` et `trust` sur tout `ContextItem`, valeurs constantes pour ce change. Alternative écartée : champ présent seulement pour `INSTRUCTION` et `SKILL` (clé conditionnelle, contraire au contrat de clés fixes des records).
- [Décision] Divergence CLI déclarée plutôt qu'une option `--sources` (besoin non exprimé ; ajout possible plus tard sans casser).
- [Décision] Sous-classes d'`IllegalStateException` plutôt que nouvelle hiérarchie, pour la compatibilité des appelants (`project-state-conflicts › Les conflits d'état restent des erreurs d'état pour les appelants existants`).
- [Décision] Refus d'une valeur différente plutôt que remise à zéro publique : la seule remise à zéro est réservée aux tests.
- [Proposition] ADR de sécurité qui complète `SEC-0033` pour le marquage de confiance et le modèle de menace (Q1 de la proposition), écrit par le skill `nexus-adr` hors de ce change, avant la PR qui ajoute `origin`/`trust`.
- [Question] ADR qui complète `ARCH-0086` pour la règle « une valeur par processus » et la borne de concurrence d'indexation (Q2 de la proposition). À défaut, la règle est documentée dans `docs/developer/architecture-implementation.md` seulement ; aucune entrée « Écarts constatés » n'est nécessaire, car la décision d'`ARCH-0086` est respectée et seule sa mise en œuvre se durcit.
- Aucun ADR pour les métadonnées typées, la normalisation des sources et les exceptions typées : elles appliquent `ARCH-0085` et `ARCH-0075` sans changer leur décision.

### Décisions prises à l'implémentation (S6)

- [Décision] Q3 (forme de `gitContextCache` sous `explain`) : proposition recommandée retenue. `Context.metadata` et `FederatedContext.metadata` sont des interfaces scellées à deux records chacune (standard et « expliqué » avec `gitContextCache`), de sorte que le JSON hors `explain` reste identique (une clé toujours présente mais nulle l'aurait changé, Jackson sérialisant les `null`). La variante « expliquée » est choisie quand le bundle porte `gitContextCache`.
- [Décision] Q1 : ADR de sécurité retenu, [SEC-0094](../../../../docs/architecture/adr/SEC-0094-marquer-le-contenu-de-contexte-issu-du-depot-comme-non-fiable.md), statut `Proposed`, qui complète `SEC-0033` et `ARCH-0085`, écrit par le skill `nexus-adr` avant la tâche 5.1. Numéro : 0094 était le premier libre sur `main` (`BE-0091`, `ARCH-0092` et `ARCH-0093` pris) ; la PR 431 (S4) ne réserve aucun numéro.
- [Décision] Q2 : pas d'ADR pour la règle « une valeur par processus » ; elle est documentée dans `docs/developer/architecture-implementation.md` (`## OpenSpec process-wide-configuration`).
- [Décision] Q4 (désactivation par projet des sources `INSTRUCTION` et `SKILL`, exclusion de `vendor/` et `third_party/`) : hors périmètre, consignée comme réserve d'`AUD-SEC-06` dans `SECURITY.md`, `current-limitations.md` et SEC-0094.
- [Décision] Le typage se fait à la frontière de projection (`ContextMetadataProjection`, lecture réflexive des composantes du record) : `ContextBundle.metadata` reste une `Map` interne, car des tests et le builder la lisent par clé et que `exposure` ne peut pas importer `context.source` (matrice `ARCH-0092`). Les records de budget internes sont lus par noms de composantes. Une clé absente prend la valeur neutre de son type (producteurs tiers, tests), une valeur d'un autre type est refusée, une clé hors record ne sort pas ; `ContextMetadataContractTest` compare les clés produites aux composantes.

### Écarts constatés (S6)

- [Écart] Le nombre de clés de `ContextMetadata` est **49** (et non 45) hors `explain`, 50 sous `explain` : `ContextBuildMetadata` pose 44 clés, `DefaultContextBuilder` en ajoute 5 (`nativeDiscoveryLimits`, `nativeDiscoveryWork`, `taskMaterializationLimits`, `taskMaterializationWork`, `taskMaterializationDiagnostics`). `FederatedContextMetadata` compte 22 clés hors `explain` (23 avec `gitContextCache`) comme prévu. La liste figée de la tâche 2.4 relève ces 49 et 22 clés sur le code d'avant le typage.
- [Écart] Tâche 3.4 : il n'existe pas de test d'architecture des adaptateurs ; la règle `resetForTestsIsNeverCalledByProductionCode` de `CoreArchitectureTest` parcourt `core/src/main/java` et chaque `adapters/*/src/main/java`. `IndexingCapacityGate.resetForTests()` est de visibilité paquet (le paquet d'un test d'architecture interdit un delegate public) ; les tests d'autres paquets passent par la fixture `ProjectIndexLockManagers.resetCapacity()`.
- [Existant vérifié] Le refus « Une indexation est déjà en cours pour le projet » de `ProjectIndexingService` (verrou interne au service) lève lui aussi `ProjectIndexBusyException` (seconde revue : `index` et `importExternalCodeIntelligence`) ; son message interne est conservé pour `ProjectIndexingServiceMinosImportTest`, qui vérifie maintenant le type. Les mappers REST et `NexusMcpTools` le traitent comme tout conflit d'index (409 `project_index_busy` + `Retry-After: 1`, code MCP `project_index_busy`), avec un test par adaptateur sur ce message.
- [Écart] Tâche 6.6 laissée ouverte : `scripts/release/openspec_doc_contracts.py` refuse une section de la matrice `openspec-traceability.md` sans spec dans `openspec/specs/`, et exige une ligne par scénario des specs synchronisées ; les lignes des quatre nouvelles capacités et du delta de `public-output-projection` s'ajoutent à la synchronisation des specs (demandée plus tard). La table « Traçabilité » ci-dessus porte en attendant les tests réels.
- [Écart] `docs/project/audits/2026-11-16/findings.json` n'est pas modifié (consigne du coordinateur : document daté) ; les statuts d'`AUD-ARC-03`, `AUD-QUA-04`, `AUD-QUA-05`, `AUD-QUA-06` et `AUD-SEC-06` restent à mettre à jour avec la PR.
- [Écart] Corpus `full` de la qualification sémantique (plafond 2 700 000 caractères, `RealSemanticBenchmarkCorpusTest`) : avec ce change, l'arbre de travail Windows (fins de ligne CRLF, sans les rapports ignorés de `docs/project/rapport-supervisor/`, déplacés hors du dépôt pour la mesure) compte 2 686 917 caractères, et 2 651 785 avec les fins de ligne LF d'un checkout CI. Aucun préfixe n'est ajouté à `FULL_EXCLUDED_PREFIXES` et le plafond n'est pas relevé ; les additions de documentation restent sous le plafond de 12 000 caractères par fichier. [Existant vérifié] un rapport du superviseur de code laissé dans `docs/project/rapport-supervisor/` ajoute environ 7 000 caractères et fait échouer ce test en local.
- [Existant vérifié] Seconde revue, limite de concurrence d'indexation : avant elle, `ProjectIndexLockManager.fileBacked` ne faisait que mémoriser la limite et le refus d'une limite différente n'arrivait qu'au premier permis. `NexusConfiguration.installProcessPolicies()` vérifie maintenant les trois valeurs de processus (`ProjectFileLimits.requireCompatible`, `SecurityPolicy.requireCompatible`, `ProjectIndexLockManager.requireCompatibleCapacity`) avant d'en installer aucune : le refus a lieu à la composition, sans consommer de permis, et un refus laisse les trois états intacts (tests `NexusConfigurationTest`). [Écart] La vérification et l'installation ne forment pas une section critique unique : deux compositions simultanées de valeurs différentes restent départagées par la comparaison sous verrou de chaque installation, qui peut laisser une borne installée avant le refus d'une autre ; le cas est limité à un démarrage concurrent dans un même processus.
- [Existant vérifié] Seconde revue, posture de sécurité : `SecurityPolicy` compare les valeurs résolues ; variable absente, blanche ou `false` (casse et espaces ignorés) donnent la même posture, `true` et `false` diffèrent (`SecurityPolicyTest`).
- [Existant vérifié] Seconde revue, `reset-for-tests-production` : la règle détecte toute référence à `resetForTests` hors déclaration, y compris la référence de méthode `X::resetForTests` (fixture négative dans `CoreArchitectureTest`).
- [Existant vérifié] Seconde revue, `requestedSources` REST : les champs `ContextRequestDto` et `FederatedContextRequest` sont des `List<String>` ; huit entrées identiques sont refusées en REST comme en MCP (test HTTP `NexusResourceTest#repeatedRequestedSourcesAreCountedBeforeAnyDeduplicationLikeOnMcp`). Une liste d'entrées vides ou blanches vaut « aucun filtre » (assouplissement documenté dans `rest-api.md`).
- [Existant vérifié] Seconde revue, périmètre du marquage `origin`/`trust` : `build_context`, `explain_context` et leurs variantes fédérées ; extraits de recherche, signatures et usages non marqués, à traiter comme non fiables, ce que disent `SECURITY.md`, `current-limitations.md`, `SEC-0094` et les descriptions de `search_code` et `search_across_projects` (schéma de sortie inchangé ; les descriptions de `find_symbol` et `find_usages` ne sont pas touchées pour éviter les conflits avec la PR 431).
- [Écart] Seconde revue, tests de refus d'indexation concurrente : `ProjectIndexingServiceMinosImportTest` vérifie le type levé par le service avec un vrai verrou tenu ; les adaptateurs ne peuvent pas tenir ce verrou (interne au service), leurs tests passent donc par l'exception typée portant le message du service (`ProjectIndexBusyExceptionMapperTest`, `NexusMcpErrorSanitizationTest`) et non par une indexation concurrente réelle de bout en bout.

## Risques / Compromis

- [Risque] Un test du dépôt compose deux applications avec des valeurs différentes et casse au refus. → `resetForTests()` dans le `@AfterEach` des tests concernés ; recensement par une exécution complète `./mvnw -B -ntp clean install` avant la PR.
- [Risque] Un record de métadonnées change l'ordre JSON par erreur. → Test de l'ordre lexicographique des composantes et test « Forme JSON inchangée » sur les trois canaux.
- [Risque] Un client MCP s'appuyait sur `nexus_tool_error`. → Changement signalé dans `docs/developer/mcp.md` et dans la section « Changements de contrat » de la description de la PR ; le code reste `nexus_tool_error` pour toutes les autres erreurs.
- [Risque] Le marquage `trust` donne une fausse impression de protection. → Le modèle de menace écrit dit explicitement que le marquage informe l'agent sans filtrer le contenu.
- [Risque] Conflit de fusion avec S2 sur les mappers et `NexusMcpTools`. → Ce change part d'une branche à jour de `main` après la fusion de S2.

## Stratégie de vérification

- Cœur : `./mvnw -B -ntp -pl core test -Dtest=RequestedSourcesPolicyTest,ProjectReadinessTest,ProjectIndexLockManagerTest,ProjectFileLimitsTest,SecurityPolicyTest,IndexingCapacityGateTest,NexusConfigurationTest,PublicOutputProjectionTest,CliOutputParityTest,CoreArchitectureTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` (classes de test nouvelles ou complétées).
- REST : `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Dtest=IllegalStateExceptionMapperTest,NexusProjectStateConflictIntegrationTest,NexusRestOutputParityTest,NexusApiApplicationServiceRequestedSourcesTest,NexusRestExposureGuardTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.
- MCP : `./mvnw -B -ntp -pl adapters/mcp-java -am test -Dtest=NexusMcpServerIntegrationTest,NexusMcpOutputParityTest,NexusMcpErrorSanitizationTest,NexusMcpNegativeContractTest,McpToolArgumentsTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.
- Intégration : `./mvnw -B -ntp clean install`, `pwsh -NoProfile -File scripts/self-smoke.ps1` (11 clés de `metadata` lues sans modification du script), `bash .claude/scripts/contracts.sh`, `archgate check`, `openspec validate audit-1116-s6-contrats-adaptateurs-contexte --strict`.
- Diagrammes : rendu Mermaid vérifié à la recopie dans les pages durables.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `query-parameter-normalization › REST et MCP convertissent les sources demandées par une même règle du cœur` | Valeurs valides avec casse et blancs | Organigramme de conversion | 1.1, 1.2, 1.3 | `RequestedSourcesPolicyTest`, `NexusApiApplicationServiceRequestedSourcesTest`, `NexusMcpRequestedSourcesTest` |
| `query-parameter-normalization › REST et MCP convertissent les sources demandées par une même règle du cœur` | Valeur inconnue | Organigramme de conversion | 1.1, 1.2, 1.3 | `RequestedSourcesPolicyTest`, `NexusApiApplicationServiceRequestedSourcesTest`, `NexusMcpRequestedSourcesTest` (`anUnknownValueIsRefused…`) |
| `query-parameter-normalization › Une entrée vide des sources demandées est traitée de la même façon par tous les canaux` | Entrée vide parmi des valeurs valides | Organigramme de conversion | 1.1, 1.2, 1.3 | `RequestedSourcesPolicyTest`, `NexusApiApplicationServiceRequestedSourcesTest`, `NexusMcpRequestedSourcesTest` (`anEmptyEntryIsIgnored…`) |
| `query-parameter-normalization › Une entrée vide des sources demandées est traitée de la même façon par tous les canaux` | Seulement des entrées vides | Organigramme de conversion | 1.1, 1.2, 1.3 | `RequestedSourcesPolicyTest`, `NexusApiApplicationServiceRequestedSourcesTest`, `NexusMcpRequestedSourcesTest` (`onlyEmptyEntries…`) |
| `query-parameter-normalization › Le nombre de sources demandées est borné de la même façon par tous les canaux` | Liste trop longue | Organigramme de conversion | 1.1, 1.2 | `RequestedSourcesPolicyTest#cardinalityIsBoundedAtTheNumberOfSourceTypes`, `moreEntriesThanSourceTypesAreRefused*` |
| `query-parameter-normalization › Les limites par défaut viennent de la politique commune` | find_usages sans limite | Contrats d'interface (MCP) | 1.4 | `NexusMcpRequestedSourcesTest#findUsagesWithoutLimitUsesTheCommonDefaultLimit` |
| `query-parameter-normalization › L'absence de sources demandées en CLI est une divergence déclarée` | Divergence lue dans le contrat | Contrats d'interface (CLI) | 1.5, 6.1 | `CliOutputParityTest#theAbsenceOfRequestedSourcesOptionIsADeclaredDivergence` |
| `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` | Clé de métadonnée renommée | Vue de classes | 2.1, 2.2, 2.3 | `PublicOutputProjectionTest#aRenamedOrAddedMetadataKeyIsReportedByTheContract`, `*OutputParityTest#aRenamedContextMetadataKeyIsReportedByTheContract` (trois canaux), `ContextMetadataContractTest` |
| `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` | Clés lues par le self-smoke | Vue de classes | 2.3, 7.2 | `CliOutputParityTest#contextMetadataKeepsItsFrozenKeysAndOrderWithoutExplain`, `PublicOutputProjectionTest#metadataKeysAreTheOnesTheSelfSmokeReads` ; `scripts/self-smoke.ps1` : voir « Preuves » |
| `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` | Forme JSON inchangée | Modèle de domaine (ordre) | 2.4 | `CliOutputParityTest#contextMetadataKeepsItsFrozenKeysAndOrderWithoutExplain`, `#federatedContextMetadataKeepsItsFrozenKeysAndOrderWithoutExplain`, `PublicOutputProjectionTest#metadataRecordsDeclareTheirComponentsInLexicographicOrder` |
| `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` | Valeurs redigées et filtrées | Sécurité et isolation | 2.2 | `PublicOutputProjectionTest#metadataTextValuesAreFilteredAndTheClientQueryIsKept`, `adapters/rest-quarkus/.../ApiMapperPrivacyTest` |
| `process-wide-configuration › Une borne de taille différente de celle installée est refusée` | Seconde composition avec une autre borne | Vue d'états | 3.1 | `ProjectFileLimitsTest#aDifferentLimitIsRefusedAndTheInstalledLimitStaysInForce`, `NexusConfigurationTest#aSecondCompositionWithAnotherFileSizeLimitIsRefusedAndTheFirstLimitStaysInForce` |
| `process-wide-configuration › Une borne de taille différente de celle installée est refusée` | Seconde composition avec la même borne | Vue d'états | 3.1 | `ProjectFileLimitsTest#theSameLimitIsAcceptedWithoutEffect`, `NexusConfigurationTest#aSecondCompositionWithTheSameFileSizeLimitSucceeds` |
| `process-wide-configuration › Une posture de sécurité différente de celle installée est refusée` | Adaptateur REST puis composition root | Vue d'états | 3.2 | `NexusRestExposureGuardTest#theRestGuardThenTheCompositionRootInstallTheSameProcessPosture`, `#aPostureDifferentFromTheOneInstalledByTheRestGuardIsRefused` |
| `process-wide-configuration › Une posture de sécurité différente de celle installée est refusée` | Posture stricte remplacée | Vue d'états | 3.2 | `SecurityPolicyTest#aStrictPostureReplacedByAnotherIsRefusedAndStaysInForce`, `#theSamePostureIsAcceptedWhateverTheCaseAndSurroundingBlanks` |
| `process-wide-configuration › Une limite de concurrence d'indexation différente est refusée` | Deux limites dans le même processus | Vue d'états | 3.3 | `IndexingCapacityGateTest#aDifferentLimitIsRefusedWithoutConsumingAPermitAndTheExistingBudgetStaysInForce` |
| `process-wide-configuration › Les tests remettent les états de processus à zéro explicitement` | Deux tests aux bornes différentes | États et transitions | 3.4 | `NexusConfigurationTest#twoTestsWithDifferentLimitsPassOnceTheStateIsResetBetweenThem`, `ProjectFileLimitsTest#resetForTestsAllowsAnotherLimitAndRestoresTheDefault` |
| `process-wide-configuration › Les tests remettent les états de processus à zéro explicitement` | Remise à zéro appelée par du code de production | États et transitions | 3.4 | `CoreArchitectureTest#resetForTestsIsNeverCalledByProductionCode`, `#resetForTestsCalledByProductionCodeFailsTheResetRule` |
| `project-state-conflicts › REST signale un projet non prêt par son type d'erreur` | Statistiques d'un projet non indexé | Séquence des conflits | 4.1, 4.2 | `NexusProjectStateConflictIntegrationTest#indexStatisticsBeforeIndexingReturnConflictWithoutRetryAfterAndLeaveTheProjectUntouched`, `ProjectNotReadyExceptionMapperTest` |
| `project-state-conflicts › REST signale une mutation d'index en cours comme conflit relançable` | Deux indexations concurrentes | Séquence des conflits | 4.1, 4.2 | `ProjectIndexBusyExceptionMapperTest`, `ProjectIndexLockManagerTest#aMutationAlreadyInProgressRaisesTheTypedErrorThatIsStillAnIllegalStateException` |
| `project-state-conflicts › La classification REST ne dépend pas du texte des messages du cœur` | Message du cœur reformulé | Séquence des conflits | 4.2 | `IllegalStateExceptionMapperTest` (le mapper ne lit plus le texte) ; `grep` de préfixe vide |
| `project-state-conflicts › La classification REST ne dépend pas du texte des messages du cœur` | Erreur d'état quelconque qui imite un message de conflit | Séquence des conflits | 4.2 | `IllegalStateExceptionMapperTest#anErrorThatImitatesAProjectNotReadyMessageStaysAnInternalFailure`, `#anErrorThatImitatesAnIndexBusyMessageStaysAnInternalFailure` |
| `project-state-conflicts › MCP distingue un projet non prêt d'une mutation d'index en cours` | Recherche sur un projet non indexé | Séquence des conflits | 4.3 | `NexusMcpServerIntegrationTest#searchCodeOnANotIndexedProjectReturnsProjectNotReadyWithoutIdentifierNorState`, `NexusMcpNegativeContractTest`, `NexusMcpErrorSanitizationTest#projectNotReadyHasItsOwnCodeAndAPublicMessageWithoutIdentifierNorState`, `#concurrentIndexMutationHasItsOwnCodeAndAPublicMessageWithoutIdentifier` |
| `project-state-conflicts › MCP distingue un projet non prêt d'une mutation d'index en cours` | Autre erreur d'état | Séquence des conflits | 4.3 | `NexusMcpErrorSanitizationTest#otherStateErrorsKeepTheGenericCodeWhateverTheirText` |
| `project-state-conflicts › Les conflits d'état restent des erreurs d'état pour les appelants existants` | Appelant qui attrape IllegalStateException | Décisions | 4.1 | `ProjectReadinessTest#theTypedErrorStaysAnIllegalStateExceptionForExistingCallers`, `ProjectIndexLockManagerTest` |
| `context-content-provenance › Chaque élément de contexte porte sa provenance et sa confiance` | Élément de code | Vue de classes | 5.1 | `ContextContentProvenanceTest#everyServedItemIsMarkedAsUntrustedRepositoryContent`, `PublicOutputProjectionTest` |
| `context-content-provenance › Chaque élément de contexte porte sa provenance et sa confiance` | Clés absentes d'un canal | Vue de classes | 5.1 | `*OutputParityTest#contextItemsCarryTheirProvenanceAndTheContractReportsAMissingMarker` (trois canaux), `ContextContentProvenanceTest#anItemWithoutItsTrustMarkerIsReportedByTheContract` |
| `context-content-provenance › Les instructions et skills du dépôt ne sont jamais marquées fiables` | AGENTS.md imbriqué | Modèle de domaine (confiance) | 5.2 | `ContextContentProvenanceTest#aNestedInstructionFileUnderVendorIsMarkedUntrustedWhateverItsName` |
| `context-content-provenance › Les instructions et skills du dépôt ne sont jamais marquées fiables` | Skill sélectionnée | Modèle de domaine (confiance) | 5.2 | `ContextContentProvenanceTest#aSkillOfTheRepositoryIsMarkedUntrusted` |
| `context-content-provenance › Les outils MCP de contexte déclarent que le contenu servi est une donnée` | Liste des outils | Sécurité et isolation | 5.3 | `NexusMcpServerIntegrationTest#contextToolsDeclareThatTheServedContentIsRepositoryDataAndNotAnInstruction` |
| `context-content-provenance › Le modèle de menace d'injection d'instructions est écrit` | Contrat documentaire | Sécurité et isolation | 5.4 | `scripts/release/test-operational-doc-contracts.sh` (section de `SECURITY.md` et de `current-limitations.md`) |

## Questions ouvertes

- [Question] Nom exact des constantes et de la classe de normalisation (`RequestedSourcesPolicy`, `CLI_WITHOUT_REQUESTED_SOURCES`) : détail d'implémentation, sans effet sur les specs.
- Q1 à Q4 sont tranchées (voir « Décisions prises à l'implémentation (S6) ») ; plus aucune question n'est posée au porteur.

- [Écart] Planchers de couverture : `coverage_floors.py` a signalé trois cibles plus couvertes que leur mesure publiée (`rest-quarkus` `CLASS NexusApiApplicationService`, `mcp-java` `BUNDLE` branches). Mesures Windows relevées (`./mvnw -B -ntp clean install`) : classe 72/79 lignes (91,14 %) et 6/8 branches (75,00 %), bundle MCP 314/342 lignes (91,81 %) et 96/117 branches (82,05 %). Table de `docs/developer/adapter-coverage-gates.md` et planchers relevés (classe REST 0,89 et 0,73 ; bundle MCP 0,89 et 0,80). [Existant vérifié] Seconde revue : les cellules Linux provisoires sont remplacées par les mesures réelles des artefacts `nexus-ci-evidence-132c826a…` (Linux) et `nexus-windows-coverage-132c826a…` (Windows) du run NEXUS CI 50310204663, avec correction des lignes `BUNDLE`/`PACKAGE` de REST (486 / 525 lignes, 217 / 275 branches). Planchers relevés selon la règle (partie entière de la plus basse mesure moins 2 points) : `BUNDLE` du core 0,86 / 0,73, `com.nexus.context` branches 0,79, `BUNDLE` et `com.nexus.api` de REST 0,90 / 0,76. `coverage_floors.py` passe sur les rapports Linux et Windows de ce commit.
