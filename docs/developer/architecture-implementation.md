# Architecture d'implémentation — NEXUS 0.3.1

Ce chapitre décrit l'organisation concrète du code versionné après NXA3 + NXA4 et les remédiations d'audit du 7 septembre 2026. `main` reçoit l'intégration qualifiée et porte les tags de release (GEN-0089).

## Repository

```text
nexus-context-engine/
├── pom.xml
├── core/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/nexus/
│       ├── main/resources/db/migration/
│       ├── test/java/com/nexus/
│       └── test/resources/
├── adapters/rest-quarkus/
├── adapters/mcp-java/
├── adapters/assistant-clients/
├── distribution/
├── packaging/
├── scripts/
├── .github/workflows/
└── docs/
```

Le module `core` possède physiquement son layout Maven standard. Aucun `src/` applicatif n'existe à la racine et `core/pom.xml` ne redirige plus `sourceDirectory`, `testSourceDirectory`, resources ou test-resources vers le parent. Les artefacts publics et la distribution restent publiés sous les emplacements historiques de `target/` pour compatibilité.

Le parent gouverne Java 21, BOM/plugins, JaCoCo, SBOM et dépendances communes. Les versions de Quarkus et du SDK MCP sont celles des propriétés `quarkus.platform.version` et `mcp.sdk.version` du `pom.xml`.

## Composition root

`NexusApplication` compose les ports communs :

```text
NexusPaths
  ↓
SqliteDatabase
  ├─ SqliteProjectRepository
  └─ SqliteIndexRepository
  ↓
ProjectRegistry
ProjectIndexingService
SearchService
FederatedSearchService
DefaultContextBuilder
FederatedContextService
```

CLI, REST et MCP délèguent à cette façade.

Vue de composants (organigramme à sous-graphes) — quelles opérations de cycle de vie chaque canal appelle-t-il ?

```mermaid
flowchart LR
    subgraph adaptateurs["Adaptateurs"]
        cli["NexusCli : project add, project remove, index, inspect, freshness"]
        rest["NexusResource : POST et DELETE projects, index, freshness"]
        mcp["NexusMcpTools : index_project, inspect_index, check_index_freshness"]
    end
    subgraph composition["Composition"]
        app["NexusApplication"]
        storage["DerivedIndexStorage"]
    end
    subgraph coeur["Projets, indexation et persistance"]
        indexing["ProjectIndexingService"]
        scanner["ProjectScanner"]
        projects["ProjectRepository"]
        derived["SearchIndex et SemanticSearchIndex"]
        deletion["PrivateStorageDeletion"]
    end
    cli --> app
    rest --> app
    mcp --> app
    app -->|index, fraîcheur| indexing
    indexing --> scanner
    app -->|retrait| projects
    app -->|retrait| storage
    storage --> derived
    storage --> deletion
```

Le retrait est détaillé dans [indexing-pipeline.md](indexing-pipeline.md#openspec-project-lifecycle-operations).

### Configuration résolue en composition root

`NexusApplicationFactory` est la seule classe de `core/src/main` qui lit l'environnement du processus ([ARCH-0086](../architecture/adr/ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md), complète [ARCH-0076](../architecture/adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)). Elle résout les variables `NEXUS_*` du cœur en un record `NexusConfiguration` depuis une `Map<String, String>` (l'environnement en production, une table en test), puis passe à chaque composant sa part par constructeur :

| Part | Résolue par | Injectée dans |
|---|---|---|
| taille maximale d'un fichier, bornes du scan | `ProjectFileLimits.maxFileSize(Map)`, `ProjectScanLimits.from(Map)` | `ProjectScanner`, partagé par l'indexation, JDT LS et MINOS |
| bornes de matérialisation et de découverte du contexte | `ContextMaterializationLimits.from(Map)`, `ContextDiscoveryLimits.from(Map)` | `ContextFragmentFactory`, `DefaultContextBuilder`, `FederatedContextService` |
| bornes SCIP | `ScipIndexLimits.from(Map)` | `ScipCodeIndexImporter` |
| indexations concurrentes | `ProjectIndexLockManager.maxConcurrentIndexing(Map)` | `ProjectIndexLockManager.fileBacked(paths, limite)` |
| timeout des providers | `ProjectIndexingService.providerTimeout(Map)` | `ProjectIndexingService` |
| JDT LS (opt-in, racines approuvées comprises) | `JdtConfiguration.from(paths, Map)` | provider JDT, puis `BoundedJdtProcessBuilder` |

Deux parts valent pour tout le processus et sont installées par la composition root avant l'ouverture du stockage : la borne de taille des lectures `SafeFileIO` sans borne explicite (`ProjectFileLimits.configure`) et les postures `NEXUS_REQUIRE_STRICT_PATH_IO` / `NEXUS_REQUIRE_PRIVATE_STORAGE` (`SecurityPolicy.configure`, propriété JVM prioritaire). Les points d'entrée obtiennent `NEXUS_HOME` par `NexusConfiguration.pathsFromEnvironment()` ; l'adaptateur REST installe aussi les postures avant `NexusRestExposureGuard`. La configuration sémantique reste un paramètre explicite des fabriques de `NexusApplication`. Noms de variables, bornes, valeurs par défaut et messages d'erreur sont ceux des classes de limites. La règle `getenv-composition-root` du test d'architecture interdit tout autre `System.getenv` dans le cœur.

## Indexation et persistance

`ProjectIndexingService` orchestre mutex JVM + `FileLock`, scan borné, fingerprint canonique, analyses, SQLite, index dérivés, revalidation puis `READY`. Les lectures de la façade prennent le verrou partagé du projet pendant toute leur exécution afin de ne pas traverser un rebuild.

Une erreur de provider/importer ou une mutation canonique détectée pendant l'opération fait passer le projet à `FAILED` avant propagation de l'échec. Un provider explicitement demandé ne produit pas un succès dégradé silencieux.

V004 invalide les anciens index contenant des plages invalides ; V005 reconstruit `symbols` avec les `CHECK` :

```text
start_line >= 1
end_line >= start_line
```

Les migrations sont forward-only et enregistrées avec `script_sha256`.

## Stockage NEXUS

`PrivateStoragePolicy.ensurePrivateStorage(paths)` (package `com.nexus.security` ; `NexusPaths` ne fait que résoudre les chemins) précède l'ouverture/migration de SQLite :

```text
home / indexes / locks  -> 0700 sur POSIX
nexus.db                -> 0600 sur POSIX
```

Les chemins persistants durcis concernés sont refusés lorsqu'ils sont symboliques. Sur Windows/filesystems sans vue POSIX, les ACL natives sont conservées et inspectées sur chaque chemin sensible.

Par défaut, un principal inattendu disposant de droits sensibles déclenche un diagnostic sans réécriture destructive. `NEXUS_REQUIRE_PRIVATE_STORAGE=true` active le mode strict : ACL sensible inattendue, échec d'inspection ou absence simultanée de vues POSIX/ACL ⇒ `IOException` fail-closed.

## Frontière filesystem

`ProjectPathGuard` est la frontière partagée pour les lectures projet durcies. SCIP, instructions/références, skills locaux/registry et customisations concernées refusent traversal, symlink final et symlink d'ancêtre.

`SafeFileIO` utilise `SecureDirectoryStream` lorsqu'il est exposé par le provider. Le fallback portable capture, avant ouverture, le chemin réel, le type et le `fileKey` de chaque composant ; après ouverture `NOFOLLOW_LINKS`, les mêmes informations sont revalidées et le channel est fermé si une substitution visible est détectée. Cette stratégie réduit fortement la fenêtre TOCTOU sans prétendre sandboxer un filesystem local hostile capable d'un échange/rétablissement extrêmement rapide ou de sémantiques de montage particulières.

Le scanner n'ouvre jamais un [fichier sensible](indexing-pipeline.md#fichiers-sensibles).

La découverte native utilise un `ContextDiscoveryBudget` commun à `DefaultContextBuilder` :

- entrées visitées ;
- candidats ;
- octets cumulés ;
- deadline.

Les limites sont consommées avant le travail coûteux lorsque possible et un dépassement échoue fermé.

## Code Intelligence

### JavaParser

Le parcours AST cible directement les `TypeDeclaration`, méthodes, constructeurs, imports et supertypes ; il ne visite pas les autres `Node`.

### SCIP

SCIP reste opportuniste et confiné. Les vérifications de bounds protobuf utilisent une formulation résistante aux overflows (`length > data.length - position`) avant lecture. Les plafonds transport sont non extensibles : 256 MiB pour l'index et 16 MiB par message maximum.

### Politique commune de métadonnées

`CodeIntelligenceMetadataPolicy` borne les champs en octets UTF-8 puis refuse un snapshot au-delà de :

```text
100 000 symboles
250 000 relations
64 MiB de métadonnées UTF-8 cumulées
```

La validation intervient avant les maps de canonicalisation/déduplication secondaires.

### JDT LS

`JdtJsonRpcFrameReader` borne :

```text
MAX_MESSAGE_BYTES      16 MiB
MAX_HEADER_BYTES       64 KiB
MAX_HEADER_LINE_BYTES  8 KiB
MAX_PENDING_MESSAGES   256
```

La file entrante est bornée ; saturation/framing invalide détruit la session fail-closed.

Avant `Process.start()`, la racine canonique exacte du projet doit figurer dans `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`. Une racine parente ne donne pas confiance implicitement à ses descendants et la variable de confiance n'est pas transmise au subprocess.

`ExternalTaskRunner` borne les intégrations externes à **8 workers réellement actifs**. La capacité n'est rendue qu'à la fin réelle du worker, même si l'appelant a déjà reçu un timeout. Le circuit-breaker linéarise validation+démarrage contre l'ouverture liée au timeout.

La composition de production courante n'exécute pas de provider Java tiers arbitraire : JDT LS est déjà un subprocess et SCIP un import local. Une isolation processus générique supplémentaire n'est donc pas introduite sans provider réel démontrant un comportement non coopératif.

## Recherche

`LuceneSearchIndex` utilise cinq champs de recherche et borne l'analyse à **128 termes uniques** avant expansion par `MultiFieldQueryParser`, afin de rester sous le budget par défaut de clauses Lucene.

Les recherches symboles/usages et les projections de graphe sont ciblées/bornées côté repository.

La comparaison ABBA `runtime-flags-qualification.yml` a mesuré le contrat de production face à `--add-modules=jdk.incubator.vector`. Le gain global observé n'était pas suffisamment robuste et le p95 graphe régressait légèrement ; le Vector API reste donc absent des launchers de production jusqu'à nouvelle mesure probante.

## Fédération

`FederatedScopePolicy` limite la portée à **100 projets uniques**. Les surfaces valident la cardinalité canonique avant `requireReadyProject` ou résolution équivalente.

Une portée valide est ensuite transmise à `FederatedSearchService`/`FederatedContextService` sous budget de travail et budget final.

Les limites REST fédérées réutilisent `ResultLimitPolicy` et `ContextBudgetPolicy` ; elles ne possèdent pas une limite parallèle plus permissive.

## Contexte et secrets

`ContextRequest` refuse une map `constraints` non vide tant que la fonctionnalité n'est pas implémentée.

`SensitiveContentRedactor` est appliqué :

- aux contenus avant embeddings sémantiques ;
- aux fragments de contexte retournés au client.

Les blocs privés multilignes conservent leurs séparateurs de lignes après redaction afin de ne pas déplacer les ranges source.

Le profil sémantique est `content-v14`, ce qui rend un index historique incompatible et force sa reconstruction.

## Ollama

`OllamaEndpointResolver` valide le transport avant adaptation runtime :

- HTTP loopback autorisé ;
- HTTPS distant autorisé ;
- HTTP distant refusé par défaut ;
- HTTP distant possible uniquement avec `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true` ;
- URI avec userinfo/credentials refusée ;
- en Docker, un loopback validé peut être adapté vers `host.docker.internal`.

`OllamaEmbeddingProvider` borne la réponse `/api/embed` avant matérialisation JSON et valide dimension/valeurs finies.

`.github/workflows/semantic-search-qualification.yml` apporte la preuve réelle (corpus réduit sur PR, corpus `full` sur `main` après fusion, c'est-à-dire le dépôt sans documents datés, archives d'ADR, tests ni sources de contrôle, manuelle et mensuelle ; BE-0090, BE-0091 et BE-0099) : téléchargement Ollama 0.33.3 depuis la release officielle, vérification SHA-256 repository-pinned, endpoint loopback, modèle `qwen3-embedding:0.6b`, `RealSemanticSearchBenchmarkTest`, floors de qualité/non-régression et artefacts de preuve.

## Git local

`LocalGitContextSourceProvider` borne commits récents, chemins, historique, co-changements et patches cibles. Les arbres de commits sont parcourus incrémentalement sous budget avant collecte. Le patch working-tree est écrit dans `BoundedOutput`, sink à capacité fixe, avant conversion/troncature à 6 000 caractères.

## REST

`NexusRestExposureGuard` et `NexusRestTransportPolicy` valident une exposition API non-loopback : token généré par CSPRNG et conforme au gate structurel, roots autorisées et transport effectif.

Le gate de token rejette les valeurs trop courtes ou à diversité de caractères manifestement insuffisante, mais ne prétend pas mesurer l'entropie cryptographique d'une chaîne statique.

Quarkus possède deux listeners distincts :

```text
application  127.0.0.1:8080
management   127.0.0.1:9000
```

Health/metrics `/q/*` sont servis par le management listener uniquement. Le reverse proxy métier ne doit pas le publier.

## MCP

Le module utilise le SDK MCP (propriété `mcp.sdk.version` du `pom.xml`) en STDIO. `stdout` reste réservé au framing JSON-RPC. NEXUS conserve STDIO comme transport local supporté.

## Supply-chain

NEXUS CI vérifie les ancres Maven/JDT LS, l'ancre Ollama de qualification et les contrats documentaires avant le reactor. CodeQL qualifie l'exact head. OSV scanne delta PR + SBOM reactor. SonarCloud fournit le Quality Gate externe de PR.

Docker Distribution construit une image unique, exécute smokes/Trivy/SBOM puis exporte l'image exacte si la release la demande. `release.yml` ne rebuild pas cette image : il vérifie archive/ID et publie les tags immuables sous preflight GHCR fail-closed/resumable.

## Gouvernance

Le ruleset GitHub actif `Protect main` protège `main` : pull request obligatoire, merge commit seul, suppression/non-fast-forward interdits et checks permanents requis.

NEXUS est actuellement maintenu par **une seule personne**. Le modèle solo n'exige pas de seconde approbation humaine ; cette absence n'est pas un hardening ouvert. La qualification repose sur le SHA candidat et les gates automatisés applicables. Voir [`branch-governance.md`](branch-governance.md).

## Séparation des capacités internes (septembre 2026)

Les contrats publics restent portés par leurs façades. Les nouveaux collaborateurs
sont internes au package et utilisent la composition, sans framework ni registre global.

| Façade | Responsabilités déléguées |
|---|---|
| `NexusApplication` | `NexusApplicationFactory` compose les ports ; la façade conserve les gates publics et la fermeture des ressources. |
| `JdtLanguageServerCodeIntelligenceProvider` | `JdtConfiguration` lit `NEXUS_JDTLS_*` ; `JdtProcessLauncher` localise le lanceur et l'espace de travail, puis démarre via le constructeur de processus sécurisé ; `JdtStdioSession` porte la session JSON-RPC bornée ; `JdtWorkspaceMessages` et `JdtDocumentMessages` construisent les messages ; `JdtSymbolCollector` et `JdtRelationCollector` collectent les faits, que `JdtSymbolMapper` et `JdtLocationMapper` convertissent. |
| `SqliteIndexRepository` | `SqliteFileQueries`, `SqliteSymbolSearch`, `SqliteRelationQueries`, `SqliteGraphQueries`, `SqliteFileWriter`, `SqliteProviderWriter` partagent la même `SqliteDatabase`. `SqliteIndexRows` porte le mapping JDBC et `SqliteIndexSql` les primitives communes. Aucune connexion ni transaction n’est déplacée hors de son ancienne portée. |
| `ScipCodeIndexImporter` | `ScipWireInput`, `ScipProtoReader`, `ScipDocumentParser`, `ScipParseBudget` et `ScipPayload` lisent le flux borné ; `ScipSnapshotMapper` accumule un snapshot par import avec vérification des chemins, plages et cardinalités. Aucun outil externe n’est exécuté par cet importeur. |
| `MinosCodeIndexImporter` | `MinosPayloadReader`, `MinosDocumentParser`, `MinosFactMapper`, `MinosPathPolicy` séparent transport, contrat JSON, conversion et identité des chemins. |
| `ProjectIndexingService` | `IndexDocumentPublisher` analyse les fichiers revalidés et publie les lots lexicaux/sémantiques ; `ExternalCodeIntelligenceRefresher` gère imports/providers via `ExternalTaskRunner`. La façade conserve verrous, delta canonique et transitions d’état. |
| `DefaultContextBuilder` | `NativeContextPipeline`, `TaskContextMaterializer`, `ContextBudgetAllocator`, `ContextBuildMetadata` exposent les étapes ; les résultats intermédiaires immuables sont regroupés dans `ContextPipelineState`. L’ordre, les budgets partagés et les scores sont préservés. |
| `LocalGitContextSourceProvider` | `GitWorkingTreeContext` produit le diff borné ; `GitContextFragments` rend les fragments d’historique et co-changements. |
| `NexusMcpTools` | `McpToolArguments`, `McpToolSchemas`, `McpProjectResolver` isolent validation, schémas et résolution via la façade ; la réponse vient de `PublicOutputProjection`. |
| `CliRenderer` | Sérialise les structures de `PublicOutputProjection` (clé `command` en tête) et conserve la présentation terminal et sa sanitation. |

Les frontières ports/adaptateurs et les décisions architecturales existantes ne
changent pas : les adapters appellent toujours `NexusApplication`, SQLite reste
canonique et Lucene reconstructible. Ce découpage ne remplace aucun ADR accepté.

## Frontières vérifiées du cœur

`core/src/test/java/com/nexus/architecture/CoreArchitectureTest.java` ([ARCH-0076](../architecture/adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)) lit les sources de `core/src/main/java` sans dépendance de test supplémentaire : déclarations `package` et `import` (dont `import static` et les jokers), plus les noms pleinement qualifiés des préfixes surveillés, dont la racine `com.nexus.` ; commentaires, chaînes et blocs de texte sont ignorés. Une dépendance entre packages du cœur compte de la même façon qu'elle soit importée ou écrite par nom pleinement qualifié, pour le graphe des cycles comme pour les règles de sens. Il s'exécute dans la suite par défaut du module `core`.

| Règle | Contrainte |
|---|---|
| `core-sans-framework` | aucun type `io.quarkus`, `jakarta`, `javax.ws`, `org.springframework`, `io.modelcontextprotocol` |
| `lucene-confine` | `org.apache.lucene` seulement dans `com.nexus.search.lucene` et `com.nexus.search.semantic.lucene` |
| `sqlite-confine` | `org.sqlite` et `java.sql` seulement dans `com.nexus.persistence.sqlite`, plus la liste fermée `SQLITE_EXCEPTIONS` de `CoreArchitectureRules` (`java.sql.SQLException` dans `NexusApplicationFactory`, qui l'enveloppe en `PersistenceException`) |
| `project-feuille` | `com.nexus.project` n'importe ni ne référence par nom qualifié aucun autre package `com.nexus` |
| `cycles-baseline` | les arêtes de cycle du graphe des packages sont égales à `core/src/test/resources/architecture/package-cycles.txt`, vide ([ARCH-0076](../architecture/adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)) : tout cycle échoue |
| `index-sans-search` | `com.nexus.index` et ses sous-packages, hors `com.nexus.index.service`, n'importent rien de `com.nexus.search` |
| `context-source-sans-context` | `com.nexus.context.source` et ses sous-packages n'importent aucun type du package `com.nexus.context` (`context.model` reste permis) |
| `ranking-sans-search` | `com.nexus.ranking` et `ranking.graph` n'importent aucun type du package `com.nexus.search` (`search.candidate` reste permis) |
| `search-semantic-sans-ollama` | `com.nexus.search.semantic` n'importe rien de `com.nexus.search.semantic.ollama` |
| `matrice-dependances:<package>` | tout package de production ne référence que les packages que la matrice de [ARCH-0092](../architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md) lui autorise ; `matrice-package-non-classe` échoue pour un package absent de la matrice |
| `getenv-composition-root` | aucun `System.getenv` (simple, pleinement qualifié ou importé en statique) hors de `com.nexus.application.NexusApplicationFactory` ([ARCH-0086](../architecture/adr/ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md)) |

Un message d'échec a la forme `[règle] classe -> nom importé`. La baseline de cycles liste une arête `source -> cible` par ligne, triée ; elle est vide : une arête de cycle nouvelle échoue, et une entrée qui ne forme plus de cycle échoue aussi. Lancement ciblé :

```bash
./mvnw -B -ntp -pl core test -Dtest='*Architecture*' -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true
```

## OpenSpec core-package-boundaries

Spec : [`openspec/specs/core-package-boundaries/spec.md`](../../openspec/specs/core-package-boundaries/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md). La section « Frontières vérifiées du cœur » ci-dessus décrit les règles ; celle-ci ajoute l'état réel de la baseline, les vues structurelles et les écarts. Le changement `sprint-07-casser-le-bloc-cyclique-du-coeur` ([ARCH-0076](../architecture/adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)) a cassé les cycles : le graphe est acyclique et la baseline vide. Sa spec n'est pas encore fusionnée dans `openspec/specs/`, qui garde l'exigence « Les cycles de packages ne peuvent que décroître ».

### Comportement existant vérifié

| Fait | Nature | Source |
|---|---|---|
| Le test d'architecture est `CoreArchitectureTest` ; il ne dépend pas d'ArchUnit mais d'un analyseur maison de sources (`JavaSourceGraph`), sans dépendance de test supplémentaire dans le module. | [Existant vérifié] | `core/src/test/java/com/nexus/architecture/CoreArchitectureTest.java:29-44`, `core/src/test/java/com/nexus/architecture/JavaSourceGraph.java:36`, `core/pom.xml` (aucune occurrence d'`archunit`) |
| Aucun tag, aucune condition d'activation sur le test ; la configuration Surefire du module ne fixe que la racine du dépôt (`maven.multiModuleProjectDirectory`) et le répertoire de travail (`..`), que le test suppose en lisant `core/src/main/java`. | [Existant vérifié] | `core/src/test/java/com/nexus/architecture/CoreArchitectureTest.java:31,42`, `core/pom.xml:66-77` |
| Dix règles nommées : `core-sans-framework`, `lucene-confine`, `sqlite-confine`, `project-feuille`, `cycles-baseline`, `index-sans-search`, `context-source-sans-context`, `ranking-sans-search`, `search-semantic-sans-ollama`, `getenv-composition-root`. Une violation est rendue `[règle] classe -> nom importé`. | [Existant vérifié] | `core/src/test/java/com/nexus/architecture/CoreArchitectureRules.java:18-27`, `CoreArchitectureTest#getenvOutsideTheCompositionRootFailsGetenvRule` |
| Le message d'échec est vérifié exactement pour chaque règle de confinement et de sens. | [Existant vérifié] | `CoreArchitectureTest#frameworkImportFailsCoreWithoutFramework`, `#luceneImportOutsideItsPackagesFailsLuceneConfined`, `#jdbcImportInContextFailsSqliteConfined`, `#upwardImportFromProjectFailsProjectLeaf`, `#searchImportFromIndexFailsIndexWithoutSearchButNotFromTheServicePackage`, `#contextImportFromASourceFailsContextSourceWithoutContext`, `#searchImportFromRankingFailsRankingWithoutSearchButNotTheCandidateModel`, `#ollamaImportFromThePortFailsSearchSemanticWithoutOllama` |
| Une référence pleinement qualifiée sans import compte pour les préfixes surveillés (framework, Lucene, SQLite/JDBC, `System.getenv` et la racine `com.nexus.`) ; commentaires, chaînes et blocs de texte sont ignorés. | [Existant vérifié] | `CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES`, `CoreArchitectureTest#qualifiedLuceneNameWithoutImportFailsLuceneConfined`, `#qualifiedSearchNameWithoutImportInProjectFailsProjectLeaf`, `#qualifiedCoreNameInCommentsOrStringsIsNotADependency`, `#parserReadsStaticWildcardAndQualifiedNamesAndIgnoresCommentsAndStrings` |
| La liste fermée de `sqlite-confine` compte une seule entrée `java.sql.SQLException` : `NexusApplicationFactory`, qui enveloppe l'échec d'ouverture du stockage en `PersistenceException` (cause conservée). `NexusApplication`, `NexusCli` et toute autre classe qui importe `java.sql` échouent. | [Existant vérifié] | `CoreArchitectureRules.java:49-54`, `CoreArchitectureTest#closedSqlExceptionListPassesSqliteConfinedButNothingElse` |
| La baseline de cycles ne contient plus aucune arête : son fichier ne porte que trois lignes de commentaire, et un test l'exige vide. Le graphe des packages est acyclique. | [Existant vérifié] | `core/src/test/resources/architecture/package-cycles.txt`, `CoreArchitectureTest#cycleBaselineIsEmpty` |
| Le graphe des packages est construit depuis les `import` et les références `com.nexus.*` pleinement qualifiées de chaque fichier ; une arête de cycle est une arête dont les deux extrémités sont dans une même composante de plus d'un package. Une classe de `ranking` qui désigne `com.nexus.search.SearchService` sans import ferme un cycle avec `search`. | [Existant vérifié] | `JavaSourceGraph#packageGraph`, `CoreArchitectureTest#qualifiedSearchNameWithoutImportInRankingFailsTheEmptyBaseline` |
| Avec les références qualifiées, le graphe courant reste acyclique et aucune règle de sens n'échoue. Les références `com.nexus.*` qualifiées du code de production vont de `context`, `exposure` et `application` vers `security`, `security.redaction`, `project`, `index` et `context.model`, de `search` vers `project` et de `security` vers `paths` ; `cli` importe `PublicDiagnosticPolicy` de `security`, comme `context` et `exposure`. | [Existant vérifié] | `CorePackageCyclesTest#packageCyclesMatchTheBaseline`, `CoreArchitectureTest#projectPackageIsALeaf`, `core/src/main/java/com/nexus/cli/CliRenderer.java` |
| La baseline doit être triée et sans doublon (test dédié). Une arête nouvelle et une entrée devenue fausse sont deux échecs distincts ; un cycle `ranking` ↔ `search` contre la baseline vide échoue en nommant les deux arêtes. | [Existant vérifié] | `CorePackageCyclesTest#cycleBaselineIsSorted`, `#newCycleEdgeFailsTheBaselineAndNamesThePackages`, `#staleBaselineEntryFailsAndAsksForItsRemoval`, `CoreArchitectureTest#rankingImportingSearchFailsTheEmptyBaselineAndNamesBothPackages`, `CoreArchitectureRules.java:82-98` |
| `PublicContextPolicy` est dans `com.nexus.exposure` et aucun fichier de `com.nexus.security` n'importe `com.nexus.context` ; les imports `com.nexus` de `security` sont `config`, `paths` et `security.redaction`. | [Existant vérifié] | `core/src/main/java/com/nexus/exposure/PublicContextPolicy.java:1-14`, relevé des `import` de `core/src/main/java/com/nexus/security/` au HEAD |
| Le package `com.nexus.project` n'importe aucun autre package `com.nexus` au HEAD (relevé des imports). | [Existant vérifié] | relevé des `import` de `core/src/main/java/com/nexus/project/`, règle `CoreArchitectureRules.java:73-76` |
| L'orchestration de l'indexation (`ProjectIndexingService`, `IndexDocumentPublisher`, `IndexPublication`, `ExternalCodeIntelligenceRefresher`) est dans `com.nexus.index.service` ; `SearchDocument` est dans `com.nexus.index` et `ResultLimitPolicy` dans `com.nexus.config`. | [Existant vérifié] | `core/src/main/java/com/nexus/index/service/`, `core/src/main/java/com/nexus/index/SearchDocument.java`, `core/src/main/java/com/nexus/config/ResultLimitPolicy.java` |
| L'indexation sémantique est un port : `SemanticIndexing` (`enabled()`, `isCompatible`, `openSession`), implémenté par `SemanticIndexingService` ; `SemanticIndexing.disabled()` remplace `null`, et l'orchestration teste `enabled()`. | [Existant vérifié] | `core/src/main/java/com/nexus/index/SemanticIndexing.java:18-23`, `core/src/main/java/com/nexus/index/service/ProjectIndexingService.java:247`, `core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java:74`, `core/src/main/java/com/nexus/application/NexusApplicationFactory.java:243`, `core/src/test/java/com/nexus/index/SemanticIndexingDisabledTest.java` |
| Le modèle de contexte (`ContextFragment`, `ContextItem`, `ContextSelectionResult`) est dans `com.nexus.context.model` ; les candidats de recherche (`SearchCandidate`, `SearchSignals`, `CandidateType`, `CandidateEnricher`, `CandidateMerger`) et le canal d'explication `SearchExplanations` sont dans `com.nexus.search.candidate`. | [Existant vérifié] | `core/src/main/java/com/nexus/context/model/`, `core/src/main/java/com/nexus/search/candidate/` |
| La lecture de l'environnement sémantique et la construction d'`OllamaEmbeddingProvider` sont dans `NexusApplicationFactory` ; `SemanticSearchConfiguration` ne garde que les valeurs, les noms de variables et les bornes. | [Existant vérifié] | `core/src/main/java/com/nexus/application/NexusApplicationFactory.java:313,362` |

### Vues

Vue organigramme de composants (non UML, lecture C4 simplifiée) — quels packages du cœur sont confinés par une règle et quelles bibliothèques leur sont interdites (existant) ?

```mermaid
flowchart TB
    FW["Interdits au cœur : io.quarkus, jakarta, javax.ws, org.springframework, io.modelcontextprotocol"]
    JDBC["org.sqlite, java.sql"]
    LUC["org.apache.lucene"]

    subgraph Coeur["Cœur com.nexus (Java 21, sans framework)"]
        subgraph Facade["Composition et présentation"]
            application["application"]
            cli["cli"]
            exposure["exposure"]
        end
        subgraph Metier["Métier (graphe acyclique, voir la vue suivante)"]
            context["context, context.model, context.source.*"]
            index["index, index.scan, index.service"]
            search["search, search.candidate, search.semantic"]
            ranking["ranking, ranking.graph"]
        end
        subgraph Confines["Adaptateurs confinés"]
            sqlite["persistence.sqlite"]
            lucene["search.lucene"]
            semlucene["search.semantic.lucene"]
        end
        subgraph Socle["Socle"]
            project["project, feuille"]
            security["security, security.redaction"]
            paths["paths"]
            config["config"]
        end
    end

    sqlite --> JDBC
    lucene --> LUC
    semlucene --> LUC
    application -.->|SQLException seulement, NexusApplicationFactory| JDBC
    Coeur -.-x|core-sans-framework| FW
```

Le groupement « Facade, Métier, Confinés, Socle » est une aide de lecture, pas une règle du test. Les flèches vers les bibliothèques, la feuille `project` et les quatre règles de sens sont imposées ; les autres dépendances entre packages ne sont contrôlées que par l'absence de cycle. Exigences : `core-package-boundaries › Le cœur ne dépend d'aucun framework applicatif`, `core-package-boundaries › Lucene est confiné à ses adaptateurs`, `core-package-boundaries › SQLite et JDBC sont confinés à la persistance`, `core-package-boundaries › Le package project est une feuille`, `core-package-boundaries › La politique de sortie ne dépend pas du package security`.

Vue organigramme (non UML) — quel est le sens de dépendance entre les packages du cœur après les déplacements, et lesquels sont des feuilles de modèle (existant, graphe acyclique) ?

```mermaid
flowchart TD
    app["application"]
    idxsvc["index.service"]
    idx["index"]
    lock["index.lock"]
    scan["index.scan"]
    rules["scan.rules"]
    srch["search"]
    cand["search.candidate"]
    rank["ranking"]
    rankg["ranking.graph"]
    sem["search.semantic"]
    oll["search.semantic.ollama"]
    ctx["context"]
    ctxm["context.model"]
    ctxs["context.source.*"]
    app --> idxsvc
    app --> oll
    app --> sem
    app --> lock
    idxsvc --> idx
    idxsvc --> lock
    idxsvc --> scan
    idxsvc --> srch
    lock --> idx
    scan --> idx
    scan --> rules
    sem --> idx
    sem --> srch
    srch --> idx
    srch --> rank
    app --> rankg
    srch --> cand
    rank --> cand
    rankg --> cand
    rankg --> idx
    oll --> sem
    ctx --> ctxm
    ctx --> ctxs
    ctxs --> ctxm
    ctxs --> cand
    ctxs --> rules
```

Une flèche va du package dépendant vers le package dont il dépend. `index.service` est le seul package d'orchestration de l'indexation ; `index`, `search.candidate` et `context.model` ne dépendent d'aucun package orchestrateur. La vue ne montre que les arêtes que l'ADR nomme ; le graphe complet est vérifié par `cycles-baseline`. Exigences : `core-package-boundaries › Les cycles de packages ne peuvent que décroître`.

Vue organigramme (non UML) — comment le test `cycles-baseline` décide-t-il de l'échec (existant) ?

```mermaid
flowchart TD
    S["sources de core/src/main/java"] --> P["JavaSourceGraph.scan : package, imports et références com.nexus.* qualifiées, hors commentaires et chaînes"]
    P --> U["union des noms référencés par fichier"]
    U --> R["règles de sens : project-feuille, index-sans-search, ranking-sans-search, ..."]
    U --> G["graphe des packages com.nexus, sans arête vers soi-même"]
    G --> C["composantes fortement connexes"]
    C --> E["arêtes de cycle : extrémités dans la même composante de plus d'un package"]
    E --> D{"comparaison avec package-cycles.txt (vide)"}
    D -- "arête réelle absente de la baseline" --> F1["échec : nouvelle arête de cycle entre packages"]
    D -- "entrée de baseline qui n'est plus une arête de cycle" --> F2["échec : retirer l'entrée de la baseline"]
    D -- "ensembles égaux (aucune arête)" --> OK["règle cycles-baseline satisfaite"]
```

Les deux échecs peuvent survenir ensemble. Une baseline non triée ou avec doublon échoue par un test distinct (`cycleBaselineIsSorted`). Exigences : `core-package-boundaries › Les cycles de packages ne peuvent que décroître`, `core-package-boundaries › Le test d'architecture fait partie de la suite par défaut`.

### Matrice complète des dépendances (`audit-1116-s5-frontieres-coeur-api-index`)

Le changement `audit-1116-s5-frontieres-coeur-api-index` (archivé) a ajouté à `core-package-boundaries` huit exigences, synchronisées dans `openspec/specs/` ; la décision est dans [ARCH-0092](../architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md) (complète [ARCH-0076](../architecture/adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)), qui porte le tableau des 35 packages et de leurs dépendances autorisées. Tests : `CoreArchitectureTest`, `CoreArchitectureRules`, `CoreDependencyMatrix`, `DependencyMatrixFixtures`.

Les tests sont `CoreArchitectureTest` (matrice, égalité avec le tableau de l'ADR, fixture négative par entrée et contrôle de complétude, adaptateurs référencés par la seule composition, points d'entrée), `ExclusionPolicyConsistencyTest`, `DisabledSemanticSearchIndexTest` et `ProjectIndexingServiceCompositionTest#productionLockManagerExposesNoProcessLocalFactory` ; `ExternalTaskRunner` est package-privé dans `index.service`, et `ProjectIndexLockManagerTest` et `IndexingCapacityGateTest` ont suivi leur type.

Vue organigramme (non UML) — quelles familles de packages le test autorise-t-il à se référencer (cible) ?

```mermaid
flowchart TD
    cli["cli (point d'entrée)"] --> app["application (composition)"]
    app --> adapters["adaptateurs techniques : persistence.sqlite, search.lucene, search.semantic.lucene, search.semantic.ollama, index.jdt, index.scip, index.minos"]
    app --> metier["métier : index.service, search, context, exposure, ranking"]
    metier --> modeles["modèles et ports : index, index.lock, index.scan, search.candidate, context.model, search.semantic"]
    metier --> rules["scan.rules (politique d'exclusion)"]
    modeles --> socle["socle : config, paths, project, token, security, persistence"]
    rules --> socle
    adapters --> modeles
    adapters -.->|arête nommée| lucene["search.semantic.lucene → search.lucene"]
```

Aucune flèche ne remonte : ni `application` ni `cli` ne sont référencés par un autre package, et seules quatre arêtes nommées (`context ─► index`, `index.jdt ─► index.scan`, `index.minos ─► index.scan`, `search.semantic.lucene ─► search.lucene`) sortent du schéma en couches (décidées dans ARCH-0092, sans déplacement de type).

### Longueur des méthodes et utilitaires uniques (`audit-1116-s7-hygiene-code-scripts-installateur`)

- **Règle.** `CoreMethodLengthTest` mesure chaque méthode et constructeur de `core/src/main/java`, de la ligne de déclaration à l'accolade fermante incluse, avec `JavaMemberReader` (même neutralisation des commentaires et des chaînes que `JavaSourceGraph`). Le seuil de 80 lignes est celui du critère de sortie du sprint 7 de l'audit du 16/11/2026. Un membre de 80 lignes ou plus absent de `core/src/test/resources/architecture/long-methods.txt` échoue en nommant la classe, la méthode et la longueur ; une entrée qui n'atteint plus 80 lignes ou n'existe plus échoue aussi, comme une entrée dont la longueur mesurée diffère de la longueur enregistrée. Le corps d'un record n'est pas un membre. Entrée de baseline : `type#méthode(types simples)`, une espace, la longueur exacte ; une ligne triée par entrée, une au plus.
- **Baseline.** Une entrée : `AiSkillsRegistryProvider#discover` (85 lignes).
- **Tests.** `CoreMethodLengthTest#methodsUnderEightyLinesOrInBaseline`, `#longMethodBaselineHasNoStaleEntry`, `#baselineIsSortedAndFreeOfDuplicates`, `#sprintSevenTargetsAreUnderTheLimitAndOutOfTheBaseline`, `#theProjectScanIsUnderTheLimitAndOutOfTheBaseline`, `#baselineNeverGrowsBeyondItsMaximumSize`, et des fixtures (80 lignes refusées, 79 acceptées, entrée à sa longueur, plus longue, plus courte ou périmée, corps de record) ; `JavaMemberReaderTest` couvre le lecteur.
- **Utilitaires uniques.** `PublicDiagnosticPolicy.causeMessage(Throwable)` (message, ou nom simple de la classe si le message est nul ou blanc) remplace `NexusCli.safeMessage` ; `NexusMcpTools.safeMessage` devient `publicErrorMessage`, car sa projection MCP reste propre à l'adaptateur. `Closeables.closeSuppressing(Throwable, AutoCloseable...)` remplace les quatre `closeQuietly` (`ProjectIndexLockManager`, `IndexDocumentPublisher`, `LuceneSearchIndex`, `SqliteFileWriter`). Le proxy de `SqliteDatabase` est la classe imbriquée `ThreadBoundConnectionHandler`, et les noms pleinement qualifiés du code de production sont des imports.
- **Tests de cycles.** Les tests de cycles de packages sont dans `CorePackageCyclesTest` (hors `cycleBaselineIsEmpty`, resté dans `CoreArchitectureTest`) pour tenir ce fichier sous 800 lignes.
- [Écart] La règle de longueur vit dans `CoreMethodLengthTest`, pas dans `CoreArchitectureTest` : celui-ci dépassait déjà 800 lignes.
- [Écart] `LocalGitContextSourceProvider` garde sa description d'échec locale `Type: message` : la matrice ARCH-0092 interdit `context.source.git ─► security`, donc `causeMessage` n'y est pas appelée.

### Redaction, constructeurs et métadonnées de contexte (`audit-1227-s5-frontieres-et-contrats-types`)

- **Redaction.** Les classes qui détectent et masquent les secrets forment `com.nexus.security.redaction`. Ce package ne référence que `paths` et n'expose que `SensitiveContentRedactor`, `RedactedText` et `OversizedSecretException` ; ses scanners sont invisibles ailleurs.
- **Constructeurs.** Les neuf services que `NexusApplicationFactory` compose et que les tests construisent aussi (recherche, contexte, fédération, sémantique, scanner, MINOS, JDT LS) n'ont qu'un constructeur public. Il refuse une dépendance nulle : `SemanticSearchStrategy` ne peut pas chercher sans contrôle de provenance. Les valeurs par défaut des tests viennent de fabriques de test. `CoreConstructorSurfaceTest` porte la liste fermée.
- **Métadonnées.** `ContextMetadata` et `FederatedContextMetadata` groupent les valeurs par famille : une valeur oubliée ne compile pas. Leur méthode `filtered` traite chaque texte ; la requête du client n'est pas filtrée. `ContextMetadataProjection` les copie vers les records publics, sans réflexion.

Vue organigramme de composants (non UML) — qui produit, filtre et projette les métadonnées de contexte (existant) ?

```mermaid
flowchart LR
    subgraph contexte["context"]
        build["ContextBuildMetadata"]
        builder["DefaultContextBuilder"]
        fed["FederatedContextService"]
        meta["ContextMetadata, FederatedContextMetadata"]
    end
    diag["security : PublicDiagnosticPolicy"]
    subgraph sortie["exposure"]
        policy["PublicContextPolicy"]
        projection["ContextMetadataProjection"]
        output["PublicOutput"]
    end
    build -->|construit| meta
    fed -->|construit| meta
    builder -->|filtre par| diag
    policy -->|filtre de nouveau par| diag
    policy -->|bundle filtré| projection
    projection -->|lit| meta
    projection -->|copie vers| output
    output --> clients["CLI JSON, REST, MCP"]
```

Vue UML de classes — quels records portent ces métadonnées (existant) ?

```mermaid
classDiagram
    class ContextMetadata {
        +String query
        +filtered(policy, clientQuery) ContextMetadata
    }
    class FederatedContextMetadata {
        +filtered(policy) FederatedContextMetadata
    }
    ContextBundle *-- ContextMetadata
    FederatedContextBundle *-- FederatedContextMetadata
    ContextMetadata *-- CandidateCounts
    ContextMetadata *-- InstructionUsage
    ContextMetadata *-- SkillUsage
    ContextMetadata *-- GitUsage
    ContextMetadata *-- SelectionTotals
    ContextMetadata *-- ContextWork
    FederatedContextMetadata *-- ProjectBudgets
    FederatedContextMetadata *-- RefillTotals
    FederatedContextMetadata *-- ContextWork
    GitUsage o-- "0..1" GitCacheStatistics
    FederatedContextMetadata o-- "0..1" GitCacheStatistics
```

Exigences : `core-package-boundaries › La redaction des secrets forme un package fermé`, `core-package-boundaries › Les services du cœur n'ont qu'un constructeur public`, `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique`.

### Écarts et limites

- [Écart] Le scénario « Nouveau cycle » demande que le test « nomme les packages du cycle ». Le message nomme l'arête (`com.nexus.b -> com.nexus.a`), pas le cycle complet (`CorePackageCyclesTest#newCycleEdgeFailsTheBaselineAndNamesThePackages`).
- [Écart] Le scénario « Contrôle des imports » (aucun `import com.nexus.context` dans `security`) est désormais couvert par la matrice complète : `security` ne peut référencer que `config`, `paths` et `security.redaction` (`CoreArchitectureTest#productionCodeRespectsTheDependencyMatrix`). La première moitié de l'exigence (politique d'exposition hors de `security`) n'a pas de garde dédiée.
- [Écart] Le scénario « Build standard » (le test s'exécute et passe par `./mvnw -B -ntp -pl core test`) n'est pas démontré par un test : c'est le comportement de la suite par défaut, prouvé par le run CI du reactor (`NEXUS CI`, job « Linux reactor Maven build », `./mvnw -B clean install`, `.github/workflows/ci.yml:108-111`). Rien n'a été exécuté pour cette documentation.
- [Écart] Le design du sprint 7 range `ResultLimitPolicy` et `SearchDocument` dans un même package feuille. Impossible : `SearchDocument` dépend de `CodeSymbol` et `FileCategory` (`index`), que `index` ne peut pas importer en retour. `SearchDocument` est donc dans `index` et `ResultLimitPolicy` dans `config`.
- [Écart] Le design du sprint 7 laissait le package du port sémantique « à fixer » ; le port `SemanticIndexing` est dans `index`, avec `SearchDocument` qu'il manipule.
- [Écart] La baseline n'a pas été supprimée : le fichier reste, vide, et la règle `cycles-baseline` l'applique ; la spec du changement dit « sans baseline de cycles tolérés ». Ajouter une ligne contredit [ARCH-0076](../architecture/adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) et se voit dans le diff.
- Limite : l'extraction des noms qualifiés est textuelle. Elle retient tout jeton qui commence par un préfixe surveillé et le rattache au plus long package connu ; elle ne résout pas les types ni les membres.
- Limite : la baseline est une égalité d'ensembles, pas un plafond. Ajouter une arête dans une composante qui contient déjà ses deux extrémités échoue aussi.
- Limite : la matrice contrôle les packages (une arête autorisée vaut pour tous les types du package), pas les types ; quatre arêtes sont autorisées nommément, `context ─► index`, `index.jdt ─► index.scan`, `index.minos ─► index.scan` et `search.semantic.lucene ─► search.lucene` (voir ARCH-0092 ; `CoreDependencyMatrix.NAMED_EDGES`). `CoreDependencyMatrix` et le tableau de l'ADR doivent rester égaux (test dédié) ; un nouveau package se range dans la matrice avant d'être référencé.

### Propositions et questions ouvertes

- [Question] Faut-il une garde dédiée pour la politique d'exposition hors de `security` ? (`security` sans `context` est couvert par la matrice.)
- [Question] Faut-il supprimer le fichier de baseline et la règle `cycles-baseline` au profit d'une règle d'acyclicité sans baseline, comme l'énonce la spec du sprint 7 ?

## OpenSpec user-facing-error-language

Spec : [`openspec/specs/user-facing-error-language/spec.md`](../../openspec/specs/user-facing-error-language/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Un message d'exception atteignable depuis la CLI, REST, MCP, un fichier fourni ou une variable `NEXUS_*` est en français ; les préconditions internes suivent la langue du fichier. La frontière est écrite dans `.claude/rules/java-core.md`.

### Comportement existant vérifié (user-facing-error-language)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Une requête fédérée vide, un budget nul ou inférieur au scope et un scope vide sont refusés en français par la façade. | `core/src/test/java/com/nexus/application/FederatedContextServiceUserMessageTest.java#blankFederatedQueryIsRejectedInFrenchThroughTheFacade` |
| [Existant vérifié] | Une dimension Ollama hors de 1 à 1024 est refusée en français, par la composition comme par le provider. | `core/src/test/java/com/nexus/application/OllamaEmbeddingProviderUserMessageTest.java#outOfRangeConfiguredDimensionsAreRejectedInFrenchByTheComposition` |
| [Existant vérifié] | Un chemin fourni invalide et un budget de sélection non positif sont refusés en français. | `core/src/test/java/com/nexus/paths/RepositoryPathTest.java#reportsAnInvalidProviderPathInFrench`, `core/src/test/java/com/nexus/context/BudgetedContextSelectorBudgetMessageTest.java#nonPositiveBudgetIsRejectedInFrench` |

### Écarts et limites (user-facing-error-language)

- Aucun contrat ne lit la règle de `.claude/rules/java-core.md` ; les tests ci-dessus vérifient les messages, pas la règle.

## OpenSpec query-parameter-normalization

Capacité livrée par `audit-1116-s6-contrats-adaptateurs-contexte` (specs synchronisées dans `openspec/specs/`) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

REST et MCP convertissent la liste `requestedSources` par la même fonction du cœur, `RequestedSourcesPolicy.parse` (`core/src/main/java/com/nexus/search/candidate/RequestedSourcesPolicy.java`), au lieu de deux copies qui divergeaient sur l'entrée vide et sur la borne.

```mermaid
flowchart TD
    A["entrée : null, liste REST ou valeur JSON MCP"] --> N{"null ?"}
    N -- oui --> E["Set.of() : aucun filtre"]
    N -- non --> L{"collection ?"}
    L -- non --> X1["refus : doit être un tableau"]
    L -- oui --> C{"taille > nombre de CandidateType (7) ?"}
    C -- oui --> X2["refus : au plus 7 éléments"]
    C -- non --> S{"chaque élément est une chaîne ?"}
    S -- non --> X3["refus : uniquement des chaînes"]
    S -- oui --> T["trim, retrait des entrées vides"]
    T --> V{"valeur connue, casse ignorée ?"}
    V -- non --> X4["refus : Source de contexte inconnue"]
    V -- oui --> R["Set de CandidateType non modifiable"]
```

### Comportement existant vérifié (query-parameter-normalization)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Avant le changement, REST refusait l'entrée vide (`Source de contexte inconnue`) et MCP l'ignorait ; seul MCP bornait la liste. | `NexusApiApplicationService.parseRequestedSources`, `McpToolArguments.requestedSources` (code retiré) |
| [Existant vérifié] | Le message « Source de contexte inconnue » reste celui du cœur ; REST le masque en « Requête invalide », MCP l'expose filtré. | `adapters/rest-quarkus/src/test/java/com/nexus/api/NexusApiApplicationServiceRequestedSourcesTest.java`, `adapters/mcp-java/src/test/java/com/nexus/mcp/NexusMcpRequestedSourcesTest.java` |
| [Existant vérifié] | `find_usages` sans `limit` utilise `DEFAULT_LIMIT` (`ResultLimitPolicy.DEFAULT_RESULT_LIMIT`, 10) au lieu du littéral 20. | `NexusMcpRequestedSourcesTest#findUsagesWithoutLimitUsesTheCommonDefaultLimit` |

### Exigences (query-parameter-normalization)

- Une règle du cœur pour REST et MCP : `RequestedSourcesPolicyTest` (null, vide, casse et blancs, inconnue, non textuelle, non tableau, 7 et 8 entrées).
- Une entrée vide est ignorée par les deux canaux : les deux tests `*RequestedSourcesTest`.
- La CLI n'a pas d'option de sources : divergence déclarée (`PublicOutputSchema.CLI_COMMANDS_WITHOUT_REQUESTED_SOURCES`, assertée par `CliOutputParityTest#theAbsenceOfRequestedSourcesOptionIsADeclaredDivergence`).

## OpenSpec process-wide-configuration

Capacité livrée par `audit-1116-s6-contrats-adaptateurs-contexte` ; elle durcit la mise en œuvre d'[ARCH-0086](../architecture/adr/ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md) sans changer sa décision, d'où l'absence d'ADR dédié.

Trois états sont valables par processus : la borne de taille de fichier (`ProjectFileLimits`, `NEXUS_MAX_FILE_SIZE_BYTES`), la posture de sécurité (`SecurityPolicy`, deux variables dont `NEXUS_REQUIRE_STRICT_PATH_IO`) et la limite de concurrence d'indexation (`IndexingCapacityGate`, `NEXUS_MAX_CONCURRENT_INDEXING`). Installer une seconde fois la même valeur est sans effet ; installer une valeur différente échoue en `IllegalStateException` française nommant la variable, sans consommer de permis ni ouvrir la seconde `NexusApplication`. La comparaison et l'installation se font sous verrou.

`NexusConfiguration.installProcessPolicies()` vérifie d'abord les trois valeurs (`ProjectFileLimits.requireCompatible`, `SecurityPolicy.requireCompatible`, `ProjectIndexLockManager.requireCompatibleCapacity`), sans consommer de permis ni rien installer, puis installe : un refus laisse donc les trois états intacts, et la limite d'indexation différente est refusée à la composition, avant le premier permis. Le délai entre la vérification et l'installation n'est pas verrouillé : deux compositions simultanées avec des valeurs différentes restent départagées par l'installation, qui compare sous verrou.

La posture de sécurité se compare sur les valeurs résolues : variable absente, blanche ou égale à `false` (casse et espaces ignorés) donnent la même posture ; `true` et `false` diffèrent.

```mermaid
stateDiagram-v2
    [*] --> NonInstalle
    NonInstalle --> Installe: configure(v) ou acquireShared(v)
    Installe --> Installe: même valeur, sans effet
    Installe --> Installe: valeur différente, refusée
    Installe --> NonInstalle: resetForTests(), tests seulement
```

`resetForTests()` remet un état à zéro pour les tests qui composent plusieurs configurations ; `CoreArchitectureTest#resetForTestsIsNeverCalledByProductionCode` interdit toute référence à `resetForTests` (appel ou référence de méthode `X::resetForTests`) depuis `core/src/main/java` et `adapters/*/src/main/java`, avec des fixtures négatives.

- [Écart] Le test d'architecture des adaptateurs n'existe pas : la règle unique de `CoreArchitectureTest` parcourt aussi `adapters/*/src/main/java`.
- [Écart] `IndexingCapacityGate.resetForTests()` est de visibilité paquet : les tests d'autres paquets passent par `ProjectIndexLockManagers.resetCapacity()` (fixture de test).
