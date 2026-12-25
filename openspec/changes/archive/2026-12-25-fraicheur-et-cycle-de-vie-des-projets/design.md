# Design

**Profil :** complet (changement fonctionnel).

## Contexte

- [Existant vérifié] `NexusApplication` est le seul point d'entrée des adaptateurs (`AGENTS.md`, « Où travailler »). Il porte `index(projectId, rebuild, deepJava)` (`core/src/main/java/com/nexus/application/NexusApplication.java:171-185`), `inspect` (`:202-204`), `findSymbols` (`:279`) et `findUsages` (`:286`).
- [Existant vérifié] REST : `POST /api/v1/projects` enregistre un projet, `POST /{projectId}/index` l'indexe avec `rebuild` et `deepJava` en paramètres de requête, `GET /{projectId}/index` rend les statistiques (`adapters/rest-quarkus/src/main/java/com/nexus/api/NexusResource.java:47-75`). Aucun `DELETE`.
- [Existant vérifié] MCP résout un projet par identifiant ou nom unique (`McpProjectResolver`), construit chaque réponse par `PublicOutputProjection` et projette `ProjectNotReadyException` et `ProjectIndexBusyException` en codes `project_not_ready` et `project_index_busy` (`docs/developer/mcp.md`, section « Erreurs »).
- [Existant vérifié] La saturation du budget d'indexation concurrente lève `IndexingCapacityExceededException`, projetée en `503` avec `Retry-After` en REST (`adapters/rest-quarkus/src/main/java/com/nexus/api/IndexingCapacityExceededExceptionMapper.java`, `README.md`, « REST et observabilité »).
- [Existant vérifié] L'indexation compare un scan du projet aux fichiers indexés par chemin et par SHA-256 (DATA-0023 ; `IndexRepository.findFiles(UUID)`, `core/src/main/java/com/nexus/index/IndexRepository.java:22`).
- [Existant vérifié] Les données d'un projet vivent dans SQLite (suppression en cascade depuis `projects`, `core/src/main/resources/db/migration/V001__initial_schema.sql`) et dans trois chemins de `NEXUS_HOME` : verrou, index lexical, index sémantique (`core/src/main/java/com/nexus/config/NexusPaths.java:57-67`).
- [Existant vérifié] Les runtimes longue durée gardent des lecteurs Lucene en cache, invalidables par projet (`core/src/main/java/com/nexus/search/lucene/BoundedLuceneSearcherCache.java:124`).
- [Existant vérifié] Les tests de parité existent par canal : `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest` ; `NexusMcpToolSchemaContractTest` fige les schémas d'outils.

## Objectifs / Hors objectifs

**Objectifs :**
- Permettre à un assistant de voir qu'un index est périmé et de le rafraîchir (`project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture`, `› MCP expose l'indexation d'un projet avec le contrat des autres canaux`).
- Rétablir la parité (`› MCP expose les statistiques d'index`, `› La CLI et REST exposent la recherche de symboles et d'usages`, `› Les divergences entre canaux sont déclarées`).
- Permettre de retirer un projet proprement (`› Un projet peut être retiré par la CLI et par REST`).

**Hors objectifs :**
- Réindexer automatiquement.
- Ajouter une logique aux adaptateurs : ils valident, appellent `NexusApplication` et projettent (ARCH-0075).

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Quelles opérations chaque canal appelle-t-il sur la façade ? | Adaptateurs, Composition et CLI, Projets et indexation, Persistance | les sept exigences | `docs/developer/architecture-implementation.md`, arc42 §5 |
| Séquence nominale et erreurs | UML | Comment un assistant rafraîchit-il un index périmé par MCP ? | Adaptateurs, Composition et CLI, Projets et indexation | `› La fraîcheur d'un index se vérifie à la demande sans écriture`, `› MCP expose l'indexation d'un projet avec le contrat des autres canaux` | `docs/developer/mcp.md` |
| Séquence du retrait | UML | Dans quel ordre un projet est-il retiré, et que se passe-t-il s'il est occupé ? | Adaptateurs, Composition et CLI, Persistance | `› Un projet peut être retiré par la CLI et par REST` | `docs/developer/indexing-pipeline.md#openspec-project-lifecycle-operations` |
| Domaine | UML | Quels records et quelles opérations de port sont ajoutés ? | Projets et indexation, Persistance, Sécurité et sortie publique | `› La fraîcheur d'un index se vérifie à la demande sans écriture`, `› Un projet peut être retiré par la CLI et par REST` | `docs/developer/indexing-pipeline.md#openspec-project-lifecycle-operations` |
| États | UML | Comment le retrait s'insère-t-il dans le cycle de vie d'un projet ? | Projets et indexation | `› Un projet peut être retiré par la CLI et par REST` | `docs/developer/indexing-pipeline.md` (complète la vue d'états existante) |
| Persistance | entité-relation | Non applicable : aucune table, colonne ni migration ; le retrait s'appuie sur les suppressions en cascade existantes (`V001__initial_schema.sql`). | | | |
| Packages | organigramme | Non applicable : les opérations s'ajoutent à `application`, `project`, `search`, `exposure` et aux adaptateurs sans nouvelle arête ; `CoreArchitectureTest` le vérifie (tâche 2.4). | | | |
| Activité | organigramme | Non applicable : aucune règle de décision à embranchements n'est ajoutée ; la comparaison de fraîcheur est celle du diff d'indexation. | | | |
| Cas d'utilisation | organigramme | Quel acteur dispose de quelle opération ? | Adaptateurs | `› Les divergences entre canaux sont déclarées` | `docs/developer/mcp.md`, `docs/developer/cli.md`, `docs/developer/rest-api.md` |
| Déploiement | C4 | Non applicable : aucun processus, port réseau ni conteneur n'est ajouté ; les endpoints nouveaux sont servis par le listener applicatif existant. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe nouveau. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph adaptateurs["Adaptateurs"]
        cli["NexusCli : symbols, usages, freshness, project remove (cible)"]
        rest["NexusResource : symbols, usages, freshness, DELETE (cible)"]
        mcp["NexusMcpTools : index_project, inspect_index, check_index_freshness (cible)"]
    end
    subgraph composition["Composition et CLI"]
        app["NexusApplication"]
    end
    subgraph coeur["Projets et indexation, Persistance"]
        indexing["ProjectIndexingService (existant)"]
        scanner["ProjectScanner (existant)"]
        projects["ProjectRepository (suppression ajoutée)"]
        derived["SearchIndex et SemanticSearchIndex (suppression ajoutée)"]
    end
    cli --> app
    rest --> app
    mcp --> app
    app -->|index, existant| indexing
    app -.->|fraîcheur| indexing
    indexing -.->|scan sans écriture| scanner
    app -.->|retrait| projects
    app -.->|retrait, par DerivedIndexStorage| derived
```

### Vue de cas d'utilisation (organigramme, adaptation UML)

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
        remove(["Retirer un projet"])
    end
    user --- add
    user --- index
    user --- inspect
    user --- fresh
    user --- symbols
    user --- remove
    agent --- index
    agent --- inspect
    agent --- fresh
    agent --- symbols
```

Adaptation : organigramme. L'assistant n'a ni « Enregistrer » ni « Retirer » : ce sont les deux divergences déclarées.

## Modèle de domaine et invariants

```mermaid
classDiagram
    class IndexFreshness {
        <<record>>
        +boolean stale
        +int addedFiles
        +int changedFiles
        +int removedFiles
        +Instant lastIndexedAt
    }
    class ProjectRepository {
        <<interface>>
        +save(ProjectDescriptor project) ProjectDescriptor
        +findById(UUID projectId) Optional
        +delete(UUID projectId) boolean
    }
    class SearchIndex {
        <<interface>>
        +delete(UUID projectId)
    }
    class SemanticSearchIndex {
        <<interface>>
        +delete(UUID projectId)
    }
    class NexusApplication {
        +freshness(UUID projectId) FreshnessOperation
        +removeProject(UUID projectId) ProjectDescriptor
    }
    class FreshnessOperation {
        <<record>>
        +ProjectDescriptor project
        +IndexFreshness freshness
        +long durationMs
    }
    class DerivedIndexStorage {
        ~requireRemovable(ProjectDescriptor project)
        ~remove(ProjectDescriptor project, ProjectRepository projects)
        ~reportOrphans(ProjectRepository projects)
    }
    NexusApplication --> FreshnessOperation
    FreshnessOperation --> IndexFreshness
    NexusApplication --> ProjectRepository
    NexusApplication --> DerivedIndexStorage
    DerivedIndexStorage --> SearchIndex
    DerivedIndexStorage --> SemanticSearchIndex
```

- [Décision] `stale` est vrai si et seulement si au moins un des trois nombres est non nul.
- [Décision] La fraîcheur compare les mêmes éléments que l'indexation (chemin et SHA-256 des fichiers que le scanner retient). « À jour » porte donc sur les seuls fichiers du projet : ni un import externe (MINOS, SCIP), ni une analyse profonde, ni un changement de version ou de configuration de NEXUS n'y entrent.
- Invariants : la vérification ne prend que le verrou partagé de lecture et n'écrit rien ; le retrait prend le verrou exclusif d'indexation du projet.

## Traitements et interactions

### Séquence (UML) : rafraîchir par MCP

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
    else vérification du projet en cours ou places prises
        App-->>Mcp: IndexingCapacityExceededException
        Mcp-->>Agent: erreur de capacité
    else projet READY
        App->>Indexing: freshness(projet), scan sous les bornes existantes
        Indexing-->>App: IndexFreshness
        App-->>Mcp: FreshnessOperation
        Mcp-->>Agent: stale, ajoutés, modifiés, supprimés
    end
    opt index périmé
        Agent->>Mcp: index_project(projet)
        Mcp->>App: index(projectId, rebuild, deepJava)
        alt index en cours de mutation ou de lecture
            App-->>Mcp: ProjectIndexBusyException
            Mcp-->>Agent: erreur project_index_busy
        else budget concurrent saturé
            App-->>Mcp: IndexingCapacityExceededException
            Mcp-->>Agent: erreur de capacité
        else indexation acceptée
            App->>Indexing: index(projectId)
            Indexing-->>App: rapport
            App-->>Mcp: IndexOperation
            Mcp-->>Agent: rapport d'indexation projeté
        end
    end
```

### Séquence (UML) : retrait

```mermaid
sequenceDiagram
    actor User as Utilisateur
    participant Surface as CLI / REST
    participant App as NexusApplication
    participant Lock as ProjectIndexLockManager
    participant Projects as ProjectRepository
    participant Derived as Index dérivés et caches
    User->>Surface: retirer(projet)
    Surface->>App: removeProject(projectId)
    alt projet inconnu
        App-->>Surface: erreur de projet introuvable
    else projet connu
        App->>Lock: verrou exclusif, sans attente
        alt verrou tenu par une indexation ou une lecture
            Lock-->>App: ProjectIndexBusyException
            App-->>Surface: erreur d'index occupé, rien n'est modifié
        else verrou obtenu
            App->>Derived: refuser un composant symbolique, avant toute suppression
            App->>Projects: delete(projectId)
            Note over Projects: cascade SQLite : fichiers, symboles, relations, générations, puis vidage FTS5
            App->>Derived: invalider les caches, supprimer les répertoires d'index et le workspace JDT LS
            App-->>Surface: confirmation
        end
    end
    Surface-->>User: sortie projetée
```

## États et transitions

```mermaid
stateDiagram-v2
    [*] --> NOT_INDEXED: project add
    NOT_INDEXED --> INDEXING: index
    INDEXING --> READY: publication réussie
    INDEXING --> FAILED: échec
    FAILED --> INDEXING: index
    READY --> INDEXING: index
    NOT_INDEXED --> [*]: project remove
    READY --> [*]: project remove
    FAILED --> [*]: project remove
```

Le retrait n'est pas possible depuis `INDEXING` quand une indexation tient le verrou ; un état `INDEXING` laissé par un arrêt brutal, sans verrou tenu, peut être retiré.

## Contrats d'interface

Noms arrêtés (mainteneur, 25/12/2026).

- CLI : `nexus symbols <id-ou-nom> <requête> [--limit N] [--json]` ; `nexus usages <id-ou-nom> <symbole> [--limit N] [--json]` ; `nexus freshness <id-ou-nom> [--json]` ; `nexus project remove <id-ou-nom> [--json]`. Codes de sortie existants : 0, 1 (erreur runtime), 2 (erreur d'usage).
- REST, sous l'authentification et la politique de racines existantes : `POST /api/v1/projects/{projectId}/symbols` (corps : `query`, `limit`) ; `POST /api/v1/projects/{projectId}/usages` (corps : `symbol`, `limit`) ; `GET /api/v1/projects/{projectId}/freshness` ; `DELETE /api/v1/projects/{projectId}` (réponse `204`). Projet inconnu : erreur d'argument existante ; index occupé : mapper existant `ProjectIndexBusyExceptionMapper`.
- MCP : `index_project` (`project`, `rebuild`, `deepJava`), `inspect_index` (`project`), `check_index_freshness` (`project`). Schémas avec `additionalProperties: false`, comme les outils existants (`adapters/mcp-java/src/main/java/com/nexus/mcp/McpToolSchemas.java`).
- Sorties : `PublicOutput.SymbolSearch` et `PublicOutput.Usages` existants pour les symboles et usages ; `PublicOutput.Index` et `PublicOutput.IndexStatistics` existants pour MCP ; nouveau `PublicOutput.Freshness` (`project`, `stale`, `addedFiles`, `changedFiles`, `removedFiles`, `lastIndexedAt`, `durationMs`) ; noms réels des records existants à relire à la tâche 2.1.
- Limites : `ResultLimitPolicy` (défaut et maximum) pour symboles et usages sur les trois canaux (`openspec/specs/query-parameter-normalization/spec.md`, « Les limites par défaut viennent de la politique commune »).
- Déclaration de divergences dans `PublicOutputSchema` : `MCP_ONLY_OPERATIONS` vide ; nouvelle liste des opérations absentes de MCP : enregistrement et retrait de projet (`OPERATIONS_ABSENT_FROM_MCP`). `OPERATIONS` porte les noms de chaque opération par canal ; `undeclaredOperations` nomme une opération exposée sans déclaration, ou déclarée et absente. `minos-import`, propre à la CLI, est déclaré dans `CLI_ONLY_OPERATIONS`.

## Persistance et intégrité

- Non applicable pour le schéma. [Décision] `ProjectRepository.delete` supprime la ligne `projects` dans une transaction ; les clés étrangères en cascade suppriment le reste. Un test vérifie qu'aucune ligne du projet ne subsiste dans aucune table qui porte `project_id`, tables FTS5 dérivées comprises. Les triggers de V008 mettent les suppressions FTS5 en file jusqu'à la génération d'index suivante, qui n'arrive jamais pour un projet retiré : `delete` déclenche donc le vidage (`search_projection_flush_signal`) dans la même transaction.
- [Décision] Un composant symbolique du chemin des index ou du workspace JDT LS fait refuser le retrait avant la suppression SQLite ; le message nomme le répertoire relativement à `NEXUS_HOME` et dit que rien n'est supprimé. Un fichier qui résiste (segment Lucene ouvert par un autre processus sous Windows) laisse le projet retiré et rend une erreur qui nomme `NEXUS_HOME/indexes/<projectId>`, jamais le répertoire commun des index.
- [Décision du pilote] Le retrait supprime aussi `NEXUS_HOME/jdtls-workspaces/<uuid>`, sous le même verrou. Ce nom vient de la racine canonique, pas du projet : le workspace est gardé si un autre projet enregistré a la même. Le registre est relu après la suppression des index ; s'il est illisible, le workspace est conservé et nommé dans l'erreur ; un projet de même racine enregistré ensuite et analysé pendant la suppression peut perdre ce cache reconstructible.
- [Décision] Ordre du retrait : SQLite d'abord (le projet cesse d'être servi), répertoires d'index ensuite. Un arrêt entre les deux laisse des répertoires orphelins sans effet fonctionnel ; ils sont supprimés au retrait suivant du même identifiant, qui n'arrivera pas, donc signalés par un avertissement de démarrage qui nomme dix identifiants au plus. [Proposition] Nettoyage des répertoires orphelins au démarrage : hors de ce change.

## Transactions, concurrence et idempotence

- Fraîcheur : verrou partagé de lecture pendant le scan, comme toute lecture (`docs/architecture/overview.md`, invariant 11). `index_project` et le retrait sont donc refusés tant qu'elle dure.
- [Décision du pilote] Les vérifications de fraîcheur ont leur propre borne non bloquante, distincte des places d'indexation : deux à la fois par application NEXUS, la valeur par défaut de l'indexation, et une seule par projet. Au-delà, `IndexingCapacityExceededException` donne les réponses existantes : `503` `indexing_busy` avec `Retry-After` en REST, `nexus_tool_error` avec le même message en MCP, code 1 en CLI. Aucune variable d'environnement ne règle cette valeur.
- Retrait : verrou exclusif obtenu sans attente ; échec immédiat s'il est tenu. Il prend une place de `NEXUS_MAX_CONCURRENT_INDEXING` : une capacité saturée le refuse aussi. Un second retrait du même identifiant échoue en « projet introuvable ».
- Indexation par MCP : mêmes verrous et même budget que les autres canaux, aucune file d'attente.

## Sécurité et isolation

- [Décision] La vérification de fraîcheur lit les fichiers par `ProjectScanner`, donc par `ProjectPathGuard` et `SafeFileIO`, avec les exclusions existantes ; elle ne rend que des nombres, aucun chemin.
- [Décision] Le retrait ne supprime que des chemins calculés par `NexusPaths` sous `NEXUS_HOME`, revalidés composant par composant sans suivre de lien (règles de `PrivateStoragePolicy`) ; jamais un chemin fourni par l'appelant, jamais la racine du dépôt.
- [Décision] REST `DELETE` : authentification par jeton et politique de racines existantes ; hors loopback, mêmes exigences d'exposition (ARCH-0005).
- [Décision] MCP : pas de retrait, pas d'enregistrement. L'indexation par MCP est bornée par `NEXUS_MAX_CONCURRENT_INDEXING` ; `deepJava` reste soumis à `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`, qu'un appel ne peut pas élargir. `CodeIntelligenceProvider.requireAuthorized` porte ce contrôle dans le domaine : `ProjectIndexingService` l'appelle avant `INDEXING`, le refus est une erreur d'argument sans chemin et le projet reste `READY`. Le lanceur JDT LS garde son contrôle au démarrage du processus.
- [Décision] La suppression parcourt l'arborescence par `SecureDirectoryStream` quand le provider l'offre, depuis `NEXUS_HOME` dont l'identité est contrôlée avant et après l'ouverture ; le parent de `NEXUS_HOME` n'est pas ouvert. Sinon, elle relève l'identité de chaque répertoire avant de l'ouvrir et la revalide avant chaque entrée supprimée ; comme dans SEC-0082, ce repli ne détecte ni une substitution après la dernière revalidation, ni un ABA.
- [Risque] Un contenu de dépôt malveillant incite un assistant à relancer l'indexation en boucle → chaque appel est borné, refusé s'il y en a déjà un, et ne produit aucun effet hors `NEXUS_HOME`.

## Erreurs et reprise

Erreurs réutilisées : projet introuvable (argument), `project_not_ready`, `project_index_busy`, capacité d'indexation, bornes de scan. Aucun code d'erreur nouveau : en MCP, la saturation garde `nexus_tool_error` avec le message public de REST, constante du cœur `IndexingCapacityExceededException.PUBLIC_MESSAGE`. Les messages publics ne contiennent pas de chemin (`PublicDiagnosticPolicy`).

## Observabilité

Journal `INFO` au retrait d'un projet (identifiant, pas de chemin) ; `durationMs` dans la sortie de fraîcheur.

## Performance et mesure

- Durée d'une vérification de fraîcheur sur un grand dépôt : équivalente à un scan d'indexation sans changement. Aucun seuil n'est posé. Relevé du 25/12/2026, Windows 10, JDK 24, poste chargé à 100 % par d'autres builds : les rapports comptent, pas les durées.

| Corpus | Fichiers | Indexation complète | Vérifications de fraîcheur |
|---|---:|---:|---|
| Dépôt de référence (export du HEAD) | 1 249 | 346,6 s | 131,9 s ; 135,7 s ; 78,4 s |
| Corpus du « Scanner Corpus Benchmark », profil `ci` (petits fichiers) | 2 000 | 199,9 s | 55,5 s ; 54,2 s |

  Le coût est celui du scan : quatre piles relevées pendant une vérification sont toutes dans la revalidation de chemin de `SafeFileIO` (repli Windows de SEC-0082), appelée par `ProjectScanner`. Le profil `full` (10 000 fichiers) et Linux ne sont pas mesurés.
- Les nouvelles recherches de symboles et d'usages en CLI et REST réutilisent les chemins bornés existants (`openspec/specs/symbol-search-scoping/spec.md`).

## Compatibilité, migration et retour arrière

Ajouts seulement. Un client MCP existant voit trois outils de plus. Retour arrière : retirer les commandes, endpoints et outils ; aucune donnée à migrer.

## Décisions

- [Décision] Fraîcheur à la demande plutôt que surveillance de fichiers. Cherché : JDK 21 `WatchService`, dont le comportement diffère entre Windows et Linux et n'est pas fiable sur les montages réseau (hors support, SEC-0082) ; JGit, déjà présent, ne voit que les dépôts Git et pas les fichiers ignorés par Git mais indexés. Une comparaison par scan réutilise le scanner et ses bornes.
- [Décision] Statistiques et fraîcheur sont deux outils MCP distincts ; `index_project` accepte `deepJava`, sous la liste de confiance JDT existante ; la fraîcheur compare les empreintes SHA-256 (mainteneur, 25/12/2026).
- [Décision] Pas de retrait ni d'enregistrement par MCP, divergences déclarées.
- [Décision] Aucun ADR : ARCH-0075 (adaptateurs minces) et ARCH-0085 (contrat de sortie commun) couvrent ces ajouts ; aucune décision structurante nouvelle.
- [À clarifier par le mainteneur] ARCH-0085, rubrique « Parité », énumère comme seules divergences la clé `command` et les outils MCP `find_symbol` et `find_usages`, sans équivalent CLI ni REST. Ce change leur donne un équivalent et déclare d'autres divergences dans `PublicOutputSchema`. Le principe de l'ADR (toute divergence est déclarée dans ce schéma) reste respecté ; son énumération ne décrit plus l'état du code. L'ADR n'est pas modifié ici : sa clarification revient au mainteneur.
- Alternative écartée : ajouter un champ « périmé » à chaque réponse de recherche. Il coûterait un scan par requête ou reposerait sur une heuristique (date du dernier commit Git) trompeuse pour un arbre de travail modifié.

## Risques / Compromis

- [Risque] Vérification de fraîcheur lente sur un gros dépôt → mesurée ; documentée comme une opération du coût d'un scan.
- [Risque] Répertoires orphelins après un arrêt pendant le retrait → sans effet fonctionnel, signalés, nettoyage proposé hors change.
- [Risque] Surface REST élargie par `DELETE` → mêmes gardes que les autres endpoints, test de non-fuite et test d'authentification dédiés.
- [Risque] Trois outils MCP de plus alourdissent la liste vue par les assistants → descriptions courtes ; `inspect_index` et `check_index_freshness` pourraient être fusionnés si le mainteneur le préfère (tâche 1.1).

## Stratégie de vérification

- Tests à écrire : un test par endpoint REST et par outil MCP ajouté (`openspec/specs/adapter-contract-tests/spec.md`), avec non-fuite ; scénarios de fraîcheur, de retrait, de parité symboles et usages ; test de cascade SQLite ; test de divergences déclarées.
- Tests existants à mettre à jour : `NexusMcpToolSchemaContractTest` (schémas figés), `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest`, `NexusCliTest` (aide et usage), contrat `scripts/release/test-mcp-protocol.ps1` s'il liste les outils.
- Contrôles : `bash .claude/scripts/contracts.sh`, `scripts/openspec/check-mermaid.mjs`.

## Conclusions des revues

Revues du 25/12/2026 par `nexus-reviewer` et `nexus-security-auditor`, puis contre-vérification des corrections. Aucun constat bloquant.

| Revue | Constats | Suite |
|---|---|---|
| `nexus-reviewer` et `nexus-security-auditor` | confiance JDT LS vérifiée après le changement d'état ; fraîcheur sans borne de concurrence ; message d'échec partiel qui nomme le répertoire commun ; preuves manquantes ou inexactes ; workspace JDT LS survivant au retrait ; refus symbolique illisible en CLI ; portée de « à jour », index occupé par une lecture, références périmées ; fenêtre entre contrôle et parcours de la suppression ; lecteur en cache après un retrait par un autre processus | corrigés ; la fenêtre résiduelle du repli sans `SecureDirectoryStream` et le lecteur en cache sont des limites documentées |
| Contre-vérification | constats précédents résolus ; deux défauts mineurs : registre relu avant la suppression des index, ouverture du parent de `NEXUS_HOME` | corrigés, avec un test pour chacun |

- [Reste antérieur] Un échec de JDT LS sur une racine approuvée rend le projet `FAILED`. Ce comportement précède le change, qui le rend accessible par MCP avec `deepJava` ; il est décrit dans `docs/developer/current-limitations.md`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `project-lifecycle-operations › MCP expose l'indexation d'un projet avec le contrat des autres canaux` | Indexation incrémentale par MCP ; Indexation déjà en cours ; Budget d'indexation concurrente saturé ; Projet inconnu ; Analyse profonde d'une racine non approuvée | Séquence « rafraîchir par MCP », Contrats d'interface | 3.1 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#anAssistantDetectsAndRefreshesAStaleIndex<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#indexingAProjectUnderMutationIsRefusedAsBusy<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#indexingBeyondTheCapacityIsRefusedWithTheCapacityMessage<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#unknownProjectsAndInvalidArgumentsAreRefusedWithoutEchoingAPath<br>core/src/test/java/com/nexus/application/NexusApplicationDeepJavaTrustTest.java#anUntrustedRootIsRefusedBeforeTheProjectLeavesReady<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpServerIntegrationTest.java#deepJavaOnAnUntrustedRootIsRefusedAndTheProjectStaysSearchable |
| `project-lifecycle-operations › MCP expose les statistiques d'index` | Projet prêt ; Projet non prêt | Contrats d'interface | 3.2 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#anAssistantDetectsAndRefreshesAStaleIndex<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#readsOfANotReadyProjectAreRefused |
| `project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture` | Index à jour ; Fichiers modifiés depuis l'indexation ; Projet non prêt ; Corpus au-delà des bornes de scan | Domaine, Séquence « rafraîchir par MCP » | 2.2 | core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#anUnchangedProjectIsUpToDate<br>core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#countsAddedChangedAndRemovedFilesWithoutWritingAnything<br>core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#refusesEveryStatusOtherThanReady<br>core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#appliesTheScanEntryBoundAtTheLimitAndRefusesOneMoreEntry |
| `project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture` | Même résultat sur les trois canaux | Contrats d'interface | 3.3 | core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#freshnessCountsTheChangesWithoutNamingAFile<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#freshnessCountsTheChangesWithoutNamingAFile<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#anAssistantDetectsAndRefreshesAStaleIndex |
| `project-lifecycle-operations › Les vérifications de fraîcheur simultanées sont bornées` | Troisième vérification simultanée ; Seconde vérification du même projet | Transactions, concurrence et idempotence | 2.5 | core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#refusesOneMoreCheckThanTheCapacityAndASecondCheckOfTheSameProject<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#aSecondFreshnessCheckOfTheSameProjectIsRefusedAsBusy<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#aSecondFreshnessCheckOfTheSameProjectIsRefusedWithTheCapacityMessage |
| `project-lifecycle-operations › La CLI et REST exposent la recherche de symboles et d'usages` | Symboles sur les trois canaux ; Usages sur les trois canaux ; Limite au-delà du maximum | Composants, Contrats d'interface | 4.1, 4.2 | core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#symbolsReturnTheOrderedListOfTheCore<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#symbolsReturnTheOrderedListOfTheCore<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#findSymbolReturnsTheOrderedListOfTheCore<br>core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#usagesReturnTenRelationsByDefault<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#usagesReturnTenRelationsByDefault<br>core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#symbolsMatchThePublicContract<br>core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#usagesMatchThePublicContract<br>core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#symbolAndUsageLimitsAreThoseOfSearch<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#symbolsMatchThePublicContract<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#usagesMatchThePublicContract<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#symbolAndUsageBoundsAreThoseOfSearch<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpOutputParityTest.java#symbolToolsMatchThePublicContract |
| `project-lifecycle-operations › Un projet peut être retiré par la CLI et par REST` | Retrait d'un projet indexé ; Recherche après retrait ; Retrait pendant une indexation ; Retrait répété ; Autres projets intacts ; Répertoire dérivé symbolique ; Fichier d'index encore ouvert par un autre processus | Séquence « retrait », États, Persistance et intégrité | 2.3, 4.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#removesTheProjectAndItsIndexesButNoRepositoryFileAndNoOtherProject<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#aRemovedProjectIsUnknownToSearchesAndToASecondRemoval<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#refusesWhileAnIndexingOrAReadHoldsTheProjectAndChangesNothing<br>core/src/test/java/com/nexus/persistence/sqlite/SqliteProjectRepositoryDeleteTest.java#deletesEveryRowOfTheProjectAndNoneOfTheOther<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#removesTheJdtWorkspaceOfTheProjectOnly<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#keepsAJdtWorkspaceSharedWithAnotherProjectOfTheSameCanonicalRoot<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#refusesASymbolicIndexDirectoryBeforeDeletingAnything<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#aDerivedIndexThatCannotBeDeletedIsReportedAndTheOthersAreStillRemoved<br>core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#removeDropsTheProjectAndKeepsItsFiles<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#deleteRemovesTheProjectAndKeepsItsFiles<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#deleteIsRefusedWhileAnIndexMutationHoldsTheProject<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#deleteWithoutTheConfiguredTokenIsUnauthorizedAndChangesNothing |
| `project-lifecycle-operations › Les divergences entre canaux sont déclarées` | Liste des outils MCP ; Divergence non déclarée ; Aucune opération propre à MCP | Cas d'utilisation, Contrats d'interface | 4.4 | core/src/test/java/com/nexus/exposure/PublicOutputSchemaTest.java#everyMcpToolHasACliAndARestEquivalent<br>core/src/test/java/com/nexus/exposure/PublicOutputSchemaTest.java#registrationAndRemovalAreTheDeclaredOperationsAbsentFromMcp<br>core/src/test/java/com/nexus/exposure/PublicOutputSchemaTest.java#anUndeclaredDivergenceNamesTheOperation<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpOutputParityTest.java#theToolsAreExactlyTheDeclaredOperationsWithoutRegistrationNorRemoval |

### Lignes de matrice prêtes à copier

À l'archivage, avec la spec de référence, le pilote ajoute à `docs/developer/openspec-traceability.md` la ligne de page durable et la section ci-dessous. Marqueurs à remplacer : `PAGE` par un lien de texte `docs/developer/indexing-pipeline.md` et `VUE` par un lien de texte `indexing-pipeline.md#openspec-project-lifecycle-operations`, tous deux vers `indexing-pipeline.md#openspec-project-lifecycle-operations` ; `ARCHIVE` par le nom du dossier archivé.

```text
| `project-lifecycle-operations` | PAGE |

## project-lifecycle-operations

| Exigence | Scénario | Vue ou conception | Tâche | Test ou preuve | Statut |
|---|---|---|---|---|---|
| MCP expose l'indexation d'un projet avec le contrat des autres canaux | Indexation incrémentale par MCP | VUE | ARCHIVE › 3.1 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#anAssistantDetectsAndRefreshesAStaleIndex<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpOutputParityTest.java#indexToolsMatchThePublicContract | couvert |
| MCP expose l'indexation d'un projet avec le contrat des autres canaux | Indexation déjà en cours | VUE | ARCHIVE › 3.1 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#indexingAProjectUnderMutationIsRefusedAsBusy | couvert |
| MCP expose l'indexation d'un projet avec le contrat des autres canaux | Budget d'indexation concurrente saturé | VUE | ARCHIVE › 3.1 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#indexingBeyondTheCapacityIsRefusedWithTheCapacityMessage | couvert |
| MCP expose l'indexation d'un projet avec le contrat des autres canaux | Projet inconnu | VUE | ARCHIVE › 3.1 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#unknownProjectsAndInvalidArgumentsAreRefusedWithoutEchoingAPath | couvert |
| MCP expose l'indexation d'un projet avec le contrat des autres canaux | Analyse profonde d'une racine non approuvée | VUE | ARCHIVE › 3.1 | core/src/test/java/com/nexus/application/NexusApplicationDeepJavaTrustTest.java#anUntrustedRootIsRefusedBeforeTheProjectLeavesReady<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpServerIntegrationTest.java#deepJavaOnAnUntrustedRootIsRefusedAndTheProjectStaysSearchable | couvert |
| MCP expose les statistiques d'index | Projet prêt | VUE | ARCHIVE › 3.2 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#anAssistantDetectsAndRefreshesAStaleIndex<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpOutputParityTest.java#indexToolsMatchThePublicContract | couvert |
| MCP expose les statistiques d'index | Projet non prêt | VUE | ARCHIVE › 3.2 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#readsOfANotReadyProjectAreRefused | couvert |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Index à jour | VUE | ARCHIVE › 2.2 | core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#anUnchangedProjectIsUpToDate | couvert |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Fichiers modifiés depuis l'indexation | VUE | ARCHIVE › 2.2 | core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#countsAddedChangedAndRemovedFilesWithoutWritingAnything | couvert |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Même résultat sur les trois canaux | VUE | ARCHIVE › 3.3 | core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#freshnessCountsTheChangesWithoutNamingAFile<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#freshnessCountsTheChangesWithoutNamingAFile<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#anAssistantDetectsAndRefreshesAStaleIndex | partiel : chaque canal vérifie les clés du contrat commun et ses nombres sur sa propre fixture, aucun test ne compare les canaux entre eux |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Projet non prêt | VUE | ARCHIVE › 2.2 | core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#refusesEveryStatusOtherThanReady | couvert |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Corpus au-delà des bornes de scan | VUE | ARCHIVE › 2.2 | core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#appliesTheScanEntryBoundAtTheLimitAndRefusesOneMoreEntry | couvert |
| Les vérifications de fraîcheur simultanées sont bornées | Troisième vérification simultanée | VUE | ARCHIVE › 2.5 | core/src/test/java/com/nexus/application/NexusApplicationFreshnessTest.java#refusesOneMoreCheckThanTheCapacityAndASecondCheckOfTheSameProject | couvert |
| Les vérifications de fraîcheur simultanées sont bornées | Seconde vérification du même projet | VUE | ARCHIVE › 2.5 | adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#aSecondFreshnessCheckOfTheSameProjectIsRefusedAsBusy<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#aSecondFreshnessCheckOfTheSameProjectIsRefusedWithTheCapacityMessage | couvert |
| La CLI et REST exposent la recherche de symboles et d'usages | Symboles sur les trois canaux | VUE | ARCHIVE › 4.1<br>ARCHIVE › 4.2 | core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#symbolsReturnTheOrderedListOfTheCore<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#symbolsReturnTheOrderedListOfTheCore<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpIndexToolsTest.java#findSymbolReturnsTheOrderedListOfTheCore | couvert |
| La CLI et REST exposent la recherche de symboles et d'usages | Usages sur les trois canaux | VUE | ARCHIVE › 4.1<br>ARCHIVE › 4.2 | core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#usagesReturnTenRelationsByDefault<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#usagesReturnTenRelationsByDefault<br>adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpOutputParityTest.java#symbolToolsMatchThePublicContract | partiel : la limite par défaut est vérifiée avec plus de dix relations en CLI et en REST, pas en MCP |
| La CLI et REST exposent la recherche de symboles et d'usages | Limite au-delà du maximum | VUE | ARCHIVE › 4.1<br>ARCHIVE › 4.2 | core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#symbolAndUsageLimitsAreThoseOfSearch<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#symbolAndUsageBoundsAreThoseOfSearch | couvert |
| Un projet peut être retiré par la CLI et par REST | Retrait d'un projet indexé | VUE | ARCHIVE › 2.3<br>ARCHIVE › 4.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#removesTheProjectAndItsIndexesButNoRepositoryFileAndNoOtherProject<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#removesTheJdtWorkspaceOfTheProjectOnly<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#keepsAJdtWorkspaceSharedWithAnotherProjectOfTheSameCanonicalRoot<br>core/src/test/java/com/nexus/persistence/sqlite/SqliteProjectRepositoryDeleteTest.java#deletesEveryRowOfTheProjectAndNoneOfTheOther<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#deleteRemovesTheProjectAndKeepsItsFiles | couvert |
| Un projet peut être retiré par la CLI et par REST | Recherche après retrait | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#aRemovedProjectIsUnknownToSearchesAndToASecondRemoval | couvert |
| Un projet peut être retiré par la CLI et par REST | Retrait pendant une indexation | VUE | ARCHIVE › 2.3<br>ARCHIVE › 4.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#refusesWhileAnIndexingOrAReadHoldsTheProjectAndChangesNothing<br>adapters/rest-quarkus/src/test/java/com/nexus/api/NexusProjectLifecycleResourceTest.java#deleteIsRefusedWhileAnIndexMutationHoldsTheProject | couvert |
| Un projet peut être retiré par la CLI et par REST | Retrait répété | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#aRemovedProjectIsUnknownToSearchesAndToASecondRemoval | couvert |
| Un projet peut être retiré par la CLI et par REST | Autres projets intacts | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#removesTheProjectAndItsIndexesButNoRepositoryFileAndNoOtherProject | couvert |
| Un projet peut être retiré par la CLI et par REST | Répertoire dérivé symbolique | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#refusesASymbolicIndexDirectoryBeforeDeletingAnything<br>core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#refusesASymbolicJdtWorkspaceBeforeDeletingAnything<br>core/src/test/java/com/nexus/cli/NexusCliProjectLifecycleTest.java#theRefusalOfASymbolicIndexNamesItsLocationUnderTheHomeWithoutAnAbsolutePath | couvert |
| Un projet peut être retiré par la CLI et par REST | Fichier d'index encore ouvert par un autre processus | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/application/NexusApplicationRemoveProjectTest.java#aDerivedIndexThatCannotBeDeletedIsReportedAndTheOthersAreStillRemoved | couvert |
| Les divergences entre canaux sont déclarées | Liste des outils MCP | VUE | ARCHIVE › 4.4 | adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpOutputParityTest.java#theToolsAreExactlyTheDeclaredOperationsWithoutRegistrationNorRemoval | couvert |
| Les divergences entre canaux sont déclarées | Divergence non déclarée | VUE | ARCHIVE › 4.4 | core/src/test/java/com/nexus/exposure/PublicOutputSchemaTest.java#anUndeclaredDivergenceNamesTheOperation | couvert |
| Les divergences entre canaux sont déclarées | Aucune opération propre à MCP | VUE | ARCHIVE › 4.4 | core/src/test/java/com/nexus/exposure/PublicOutputSchemaTest.java#everyMcpToolHasACliAndARestEquivalent | couvert |
```

## Questions ouvertes

Une seule, au mainteneur : la clarification de l'énumération d'ARCH-0085 (voir Décisions). Les trois questions de `proposal.md` sont résolues par le groupe 1 des tâches.
