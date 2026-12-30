# Reproduire, tester et déboguer NEXUS

Ce chapitre permet de reconstruire les scénarios de développement depuis un poste Windows avec PowerShell et Maven.

## 1. Pré-requis

Le projet compile avec :

```text
Java --release 21
Maven, fourni par le wrapper (mvnw)
```

Un JDK plus récent peut être utilisé pour lancer Maven tant que le code compile avec la cible Java 21.

```powershell
java -version
.\mvnw.cmd -version
```

Maven n'est appelé que par le wrapper vérifié (`.\mvnw.cmd` sous Windows, `./mvnw` ailleurs), qui contrôle l'archive Maven contre l'ancre SHA-512 versionnée.

## 2. Récupérer la dernière version

```powershell
cd nexus-context-engine
git pull --ff-only
```

## 3. Build complet

```powershell
.\mvnw.cmd clean install
```

Hors Windows : `./mvnw clean install`.

Ce build doit :

1. nettoyer `target` ;
2. copier les migrations SQL ;
3. compiler le code avec `release 21` ;
4. compiler les tests ;
5. exécuter JUnit ;
6. publier les métriques du corpus golden ;
7. générer le JAR bibliothèque ;
8. générer le JAR CLI autonome avec classifier `cli` ;
9. installer les artefacts Maven locaux.

Artefacts attendus, où `<version>` est la valeur de `<version>` dans `pom.xml` :

```text
target/nexus-context-engine-<version>.jar
target/nexus-context-engine-<version>-cli.jar
```

Le second est directement exécutable :

```powershell
java -jar .\target\nexus-context-engine-<version>-cli.jar --version
```

## 4. Avertissements connus non bloquants

### Maven / Guice

```text
sun.misc.Unsafe::staticFieldBase
```

Ce warning provient des bibliothèques utilisées par Maven/Guice, pas du code métier NEXUS.

### SQLite JDBC

```text
Use --enable-native-access=ALL-UNNAMED
```

Le driver SQLite charge une bibliothèque native. Le warning ne bloque pas actuellement le build.

### SLF4J

```text
No SLF4J providers were found
```

Ce message ne doit plus apparaître avec la CLI ni avec le serveur MCP : leurs JAR embarquent le fournisseur `slf4j-jdk14`, qui transmet les messages SLF4J de JGit et du SDK MCP à `java.util.logging`, donc sur stderr avec les autres journaux. Le niveau se règle par `NEXUS_LOG_LEVEL` (`ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR`, `OFF`) ; `JDK_JAVA_OPTIONS=-Djava.util.logging.config.file=<fichier>` reste possible et `NEXUS_LOG_LEVEL`, s'il est posé, règle ensuite le niveau racine. Côté REST, Quarkus fournit son propre fournisseur SLF4J et se règle par `quarkus.log.level`. Voir [OpenSpec operational-logging](#openspec-operational-logging).

### Lucene Vector API

```text
Java vector incubator module is not readable
```

Le moteur lexical fonctionne sans le module vectoriel. Ce warning concerne une optimisation potentielle.

## 5. Lancer le self-smoke complet

```powershell
.\scripts\self-smoke.ps1 -KeepData
```

Le script utilise son propre `NEXUS_HOME` :

```text
target/nexus-self-smoke-home
```

L'Itération 7 étend le self-smoke à treize étapes sur le **JAR autonome** :

```text
1. construire le JAR CLI autonome
2. valider --version --json
3. enregistrer NEXUS avec project add --json
4. vérifier project list --json
5. première indexation complète --json
6. seconde indexation attendue avec 0 changement
7. inspect --json avec état READY
8. search --explain --json
9. contexte strict 180 tokens + instructions natives, Git désactivé
10. contexte multi-source code + documentation + instructions
11. activation progressive d'un Agent Skill
12. contexte Git local borné et explicable
13. sortie humaine sans --json
```

Les sorties JSON sont réellement parsées avec :

```powershell
ConvertFrom-Json
```

Le résultat attendu est :

```text
SELF-SMOKE SUCCESS
```

La section `=== METRICS ===` affiche notamment :

- indexation complète ;
- indexation incrémentale ;
- recherche ;
- contexte strict ;
- contexte multi-source ;
- contexte avec skill ;
- contexte Git ;
- commits Git inspectés et liés ;
- réduction du contexte candidat.

Avec `-KeepData`, les données SQLite/Lucene restent disponibles après le script.

## 6. Tester manuellement avec un NEXUS_HOME isolé

```powershell
$env:NEXUS_HOME = "$PWD\target\manual-nexus-home"
```

Pour repartir de zéro :

```powershell
Remove-Item -Recurse -Force $env:NEXUS_HOME -ErrorAction SilentlyContinue
```

## 7. Choisir le mode d'exécution CLI

Après `.\mvnw.cmd clean install`, le mode recommandé est :

```powershell
.\scripts\nexus.ps1 --help
```

Le launcher exécute le dernier JAR `*-cli.jar` disponible dans `target`.

Le launcher CMD reste disponible :

```cmd
scripts\nexus.cmd --help
```

L'exécution Maven reste possible pendant le développement :

```powershell
.\mvnw.cmd -q -pl core exec:java "-Dexec.args=--help"
```

`-pl core` sélectionne le module qui configure `exec-maven-plugin` et la classe `com.nexus.cli.NexusCli` ; le POM racine est un agrégateur (`packaging pom`). `exec:java` ne compile pas : la commande exécute les classes de `core/target/classes` produites par le build précédent. Elle n'est pas le chemin principal de validation.

## 8. Enregistrer un projet

```powershell
.\scripts\nexus.ps1 project add . nexus-manual
.\scripts\nexus.ps1 project list
```

Version JSON :

```powershell
.\scripts\nexus.ps1 project list --json
```

## 9. Indexer et vérifier l'idempotence

```powershell
.\scripts\nexus.ps1 index nexus-manual
.\scripts\nexus.ps1 inspect nexus-manual
.\scripts\nexus.ps1 index nexus-manual --json
```

Sans modification du repository, la seconde passe doit produire :

```text
report.changedFiles = 0
report.removedFiles = 0
```

Si ce n'est pas le cas :

1. identifier le chemin considéré comme changé ;
2. comparer son SHA-256 ;
3. vérifier si un outil modifie le fichier pendant le build ;
4. vérifier `.gitignore` / `.nexusignore` ;
5. ajouter un test de non-régression avant correction.

## 10. Forcer la reconstruction Lucene

```powershell
.\scripts\nexus.ps1 index nexus-manual --rebuild
```

Utiliser cette commande lorsque :

- l'index Lucene a été supprimé ;
- une évolution de schéma d'index l'exige ;
- une incohérence SQLite/Lucene est suspectée.

SQLite reste la source structurelle de référence.

## 11. Rechercher et inspecter le ranking

```powershell
.\scripts\nexus.ps1 search nexus-manual ProjectIndexingService --limit 5 --explain
```

À vérifier :

- le fichier attendu remonte ;
- le score est affiché ;
- les raisons sont cohérentes ;
- une deuxième exécution sans changement produit le même ordre ;
- la latence est affichée.

Dans un repository Git local, une raison supplémentaire peut apparaître :

```text
récence Git locale: 1.000 -> +0.050
```

Version JSON :

```powershell
$result = .\scripts\nexus.ps1 search nexus-manual ProjectIndexingService --limit 5 --explain --json |
    ConvertFrom-Json
$result.durationMs
$result.results[0].scoreComponents
$result.results[0].reasons
```

## 12. Comprendre le score de recherche

Le score par défaut est :

```text
score =
    lexical    × 0.40
  + exact      × 0.30
  + fuzzy      × 0.10
  + path       × 0.10
  + graph      × 0.10
  + gitRecency × 0.05
```

Le bonus Git est configurable dans `DeterministicContextRanker` entre `0.0` et `0.20`.

Avec :

```java
new DeterministicContextRanker(0.0d)
```

le signal Git ne contribue plus au score et le ranking historique est retrouvé.

Le mode `--explain` doit permettre de refaire le calcul à partir des composantes affichées.

## 13. Construire un contexte

```powershell
.\scripts\nexus.ps1 context nexus-manual ProjectIndexingService --budget 1200 --explain
```

Invariant :

```text
estimatedTokens <= tokenBudget
```

Le bundle peut contenir :

```text
INSTRUCTION
SKILL
GIT
SYMBOL
FILE
TEST
DOCUMENTATION
```

Les métadonnées et exclusions sont visibles avec `--explain`.

## 14. Tester un petit budget

```powershell
.\scripts\nexus.ps1 context nexus-manual ProjectIndexingService --budget 180 --explain --json
```

Pour un budget global inférieur à 500 tokens :

```text
gitEnabled = false
gitBudget = 0
```

Cette règle protège le code et les instructions essentielles lorsque le budget est très contraint.

## 15. Inspecter le contexte Git

```powershell
$gitContext = .\scripts\nexus.ps1 context nexus-manual `
    "DefaultContextBuilder git context budget recent changes" `
    --budget 1600 --explain --json |
    ConvertFrom-Json
```

Inspecter :

```powershell
$gitContext.items | Where-Object type -eq "GIT"
$gitContext.metadata.gitEnabled
$gitContext.metadata.gitRepositoryAvailable
$gitContext.metadata.gitCommitsInspected
$gitContext.metadata.gitRelatedCommits
$gitContext.metadata.gitCoChangeLinks
$gitContext.metadata.gitBudget
$gitContext.metadata.gitSelectedItems
$gitContext.metadata.gitSelectedTokens
$gitContext.metadata.gitDiagnostics
```

Chemins virtuels possibles :

```text
.nexus/git/recent-commits.md
.nexus/git/file-history.md
.nexus/git/working-tree-diff.md
.nexus/git/co-changes.md
```

Le contexte Git est local et en lecture seule. NEXUS ne doit jamais déclencher :

```text
fetch
pull
push
checkout
commit
```

## 16. Diagnostiquer un contexte Git absent

```mermaid
flowchart TD
    A[Pas d'item GIT] --> B{Budget global >= 500 ?}
    B -- Non --> C[Comportement attendu : Git désactivé]
    B -- Oui --> D{gitRepositoryAvailable = true ?}
    D -- Non --> E[Inspecter gitDiagnostics et la racine du projet]
    D -- Oui --> F{gitRelatedCommits > 0 ?}
    F -- Non --> G[Aucun commit récent ne touche les chemins candidats]
    F -- Oui --> H{gitBudget > 0 ?}
    H -- Non --> I[Instructions / skills ont consommé le budget restant]
    H -- Oui --> J[Inspecter gitSelectedItems et exclusions]
```

Dans un monorepo, vérifier que la racine du projet enregistrée dans NEXUS correspond bien au sous-projet attendu. NEXUS convertit les chemins entre la racine Git et la racine projet et exclut les co-changements situés hors du sous-projet.

## 17. Inspecter les Agent Skills

```powershell
$skillContext = .\scripts\nexus.ps1 context nexus-manual `
    "validate NEXUS context quality progressive disclosure" `
    --budget 1200 --explain --json |
    ConvertFrom-Json
```

Vérifier :

```text
skillsDiscovered
skillsMatched
skillsActivated
skillsSelected
skillResourcesDiscovered
skillsExecuted = false
```

Les scripts et ressources ne sont jamais exécutés automatiquement.

## 18. Vérifier les codes de sortie

Succès :

```powershell
.\scripts\nexus.ps1 --version
$LASTEXITCODE
# 0
```

Erreur d'utilisation :

```powershell
.\scripts\nexus.ps1 unknown-command --json
$LASTEXITCODE
# 2
```

Une erreur d'exécution inattendue utilise le code `1`.

## 19. Inspecter SQLite

Le fichier de base est résolu par `NexusPaths` sous `NEXUS_HOME`.

```sql
SELECT id, name, root_path, index_status
FROM projects;
```

```sql
SELECT relative_path, content_hash, category
FROM indexed_files
ORDER BY relative_path;
```

```sql
SELECT f.relative_path, s.kind, s.qualified_name, s.start_line, s.end_line
FROM symbols s
JOIN indexed_files f ON f.id = s.file_id
ORDER BY f.relative_path, s.start_line;
```

```sql
SELECT kind, source_ref, target_ref, source_provider
FROM symbol_relations
ORDER BY source_ref, target_ref;
```

Le contexte Git de l'Itération 7 n'est pas persisté dans SQLite : il est relu localement à la demande.

## 20. Comprendre un ContextBundle trop pauvre

```mermaid
flowchart TD
    A[Bundle pauvre] --> B{Recherche trouve-t-elle le bon candidat ?}
    B -- Non --> C[Diagnostiquer SearchService / ranking]
    B -- Oui --> D{Instructions applicables ?}
    D -- Oui --> E[Inspecter instructionBudget]
    D -- Non --> F{Skill pertinent ?}
    F -- Oui --> G[Inspecter skillBudget]
    F -- Non --> H{Contexte Git attendu ?}
    H -- Oui --> I[Inspecter gitBudget / gitRelatedCommits]
    H -- Non --> J{Fragment de tâche matérialisé ?}
    J -- Non --> K[Diagnostiquer ContextFragmentFactory]
    J -- Oui --> L[Inspecter BudgetedContextSelector]
```

Cette méthode évite de modifier le ranking lorsqu'en réalité le problème vient d'un sous-budget.

## 21. Diagnostiquer un problème JSON

```mermaid
flowchart TD
    A[JSON invalide ou pollué] --> B{stdout contient-il uniquement le JSON ?}
    B -- Non --> C[Inspecter CliRenderer]
    B -- Oui --> D{warnings présents sur stderr ?}
    D -- Oui --> E[Normal : séparer stderr dans le consommateur]
    D -- Non --> F{ConvertFrom-Json réussit ?}
    F -- Non --> G[Inspecter Jackson et le payload]
    F -- Oui --> H[Inspecter le contrat de champs attendu]
```

Les warnings JVM ou bibliothèques peuvent apparaître sur `stderr`, mais ne doivent jamais être concaténés au document JSON de succès sur `stdout`.

## 22. Encodage PowerShell 5.1

Windows PowerShell 5.1 peut afficher certains accents provenant des processus Java/Maven sous une forme incorrecte :

```text
modifiÚs
rÚsultat
```

Le self-smoke capture `stdout` / `stderr` dans des fichiers séparés et utilise des assertions ASCII-safe.

Ce problème d'affichage ne signifie pas que les données SQLite, Lucene ou Git sont corrompues.

## 23. Ajouter un test de non-régression

Ordre recommandé :

1. reproduire le bug dans un test ;
2. vérifier que le test échoue ;
3. corriger la classe la plus locale possible ;
4. exécuter `.\mvnw.cmd clean install` ;
5. exécuter le self-smoke ;
6. mettre à jour la documentation si le comportement observable change ;
7. créer un ADR si la correction modifie une décision structurante.

## 24. Nettoyer l'environnement de test

```powershell
Remove-Item -Recurse -Force .\target\nexus-self-smoke-home -ErrorAction SilentlyContinue
Remove-Item Env:NEXUS_HOME -ErrorAction SilentlyContinue
```

## 25. Matrice de diagnostic rapide

| Symptôme | Zone probable |
|---|---|
| fichier absent dès l'index | `ProjectScanner`, ignore rules |
| fichier toujours « modifié » | SHA-256 / contenu généré |
| symboles absents | `JavaParserLanguageAnalyzer` |
| SQLite correct, recherche absente | synchronisation / Lucene |
| fichier trouvé mais mal classé | signaux / `DeterministicContextRanker` |
| bonus Git inattendu | `GitRecencyCandidateEnricher` / poids `gitRecencyScore` |
| voisin pertinent absent | graphe de relations (`SqliteGraphQueries`) |
| recherche correcte, contexte absent | `ContextFragmentFactory` |
| contenu dupliqué | `FragmentMerger` |
| skill pertinent absent | `SkillSelector` / `SkillContextSelector` |
| item Git absent | `LocalGitContextSourceProvider` / `gitBudget` / chemins cibles |
| fuite hors sous-projet Git | mapping racine Git ↔ racine projet |
| budget dépassé | `BudgetedContextSelector` / `TokenEstimator` |
| bundle non déterministe | tri ou collection non ordonnée |
| JSON mélangé à des warnings | séparation stdout/stderr de la CLI ou du wrapper |
| `*-cli.jar` introuvable | phase Maven package / Shade Plugin |
| JAR autonome démarre mais SQLite échoue | services `META-INF/services` ou packaging natif |

## OpenSpec test-suite-reliability

Spec : [`openspec/specs/test-suite-reliability/spec.md`](../../openspec/specs/test-suite-reliability/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section complète la procédure de test ci-dessus par les propriétés de fiabilité de la suite par défaut de `core`. Le tableau des lanceurs de tests de mesure vit dans [ci-and-supply-chain.md](ci-and-supply-chain.md#tests-de-mesure-opt-in) ; la vue ci-dessous le recoupe avec les workflows.

### Comportement existant vérifié

**Durées dans la suite par défaut** (exigence `La suite par défaut n'impose pas de durée murale serrée`)

- **[Existant vérifié]** `ExternalTaskRunnerTest#returnsAtTimeoutEvenWhenTheTaskIgnoresInterruption` prouve que l'appelant n'attend pas le worker par l'état : `workerFinished.getCount()` vaut encore `1` après le timeout de 50 ms et `ExternalTaskRunner.status()` expose `timedOutTasks()` et `activeTasks()` (`core/src/test/java/com/nexus/index/service/ExternalTaskRunnerTest.java:29-52`). Le worker est borné par `WORKER_SAFETY_CAP` de 30 s (`:18`), annoncé en Javadoc comme borne de sûreté sur laquelle aucune assertion ne porte.
- **[Existant vérifié]** `ExternalTaskRunnerTest#opensCircuitBreakerUntilTimedOutWorkerActuallyStops` suit le même principe : état du circuit et attente conditionnelle `await` bornée à 10 s (`:56-78`, `:80-86`), sans comparaison de durée mesurée.
- **[Existant vérifié]** `ProjectIndexingServiceTimeoutTest#boundsCodeIndexImportersAndMarksTheProjectFailed` vérifie le message `timeout global de 50 ms`, l'importer encore bloqué (`importerFinished.getCount()` à `1`) et l'état `IndexStatus.FAILED` (`core/src/test/java/com/nexus/index/ProjectIndexingServiceTimeoutTest.java:39-83`).
- **[Existant vérifié]** `SqliteWriteContentionIntegrationTest` ne contient aucune assertion de durée murale (recherche de `assertTimeout`, `nanoTime`, `elapsed`, `Instant` sans résultat sur une comparaison de durée) ; les `Duration` y paramètrent seulement la politique de retry (`core/src/test/java/com/nexus/persistence/sqlite/SqliteWriteContentionIntegrationTest.java:203-258`).
- **[Existant vérifié]** Deux classes conservent un garde-fou `assertTimeoutPreemptively` contre un blocage infini, avec marge documentée en commentaire : `JdtLanguageServerCodeIntelligenceProviderTest` à 5 s pour un arrêt dédié de 1 s, soit cinq fois (`core/src/test/java/com/nexus/index/jdt/JdtLanguageServerCodeIntelligenceProviderTest.java:165` et `:189`) ; `SensitiveContentRedactorTest#malformedKeysAndOversizedValuesHaveBoundedLookahead` à 10 s pour une durée nominale d'environ 0,3 s à froid selon le commentaire du test (`core/src/test/java/com/nexus/security/redaction/SensitiveContentRedactorTest.java:66-68`). Cette valeur nominale est celle du commentaire ; elle n'a pas été remesurée.
- **[Existant vérifié]** `ConfigurationSecretRedactionTest#hostileRepetitionHasBoundedCost` masque chaque motif hostile, avec et sans quote finale, sous un délai préemptif de 10 s et vérifie le résultat ; il ne compare aucune durée. Le rapport des durées de deux tailles se juge dans `redaction-throughput-benchmark.yml` ([seuils](ci-and-supply-chain.md#openspec-performance-benchmark-thresholds)).
- **[Existant vérifié]** Dans `core/src/test`, hors tests de mesure, la recherche de `assertTimeout`, `nanoTime` et `currentTimeMillis` ne relève que deux comparaisons d'une durée mesurée à une borne fixe. La première est dans `ProjectIndexingPublicationTest` : une écriture concurrente prend moins de 4 000 ms, sous le `busy_timeout` (`core/src/test/java/com/nexus/index/ProjectIndexingPublicationTest.java:339`). La seconde est dans `OllamaEmbeddingProviderResponseLimitTest#deadlineCoversStalledBodyAndSameProviderRecovers` : timeout du provider de 800 ms, garde-fou `assertTimeoutPreemptively` de 4 s (cinq fois) et comparaison complémentaire `< 4000` ms (`core/src/test/java/com/nexus/search/semantic/ollama/OllamaEmbeddingProviderResponseLimitTest.java:44-79`).

**Port `IndexRepository`** (exigence `Le port IndexRepository ne porte pas de comportement non exécuté`)

- **[Existant vérifié]** `core/src/main/java/com/nexus/index/IndexRepository.java` ne contient aucune méthode `default` : la recherche du mot-clé `default` y est vide. Le commit `239af54c` (« make every IndexRepository projection abstract ») a rendu abstraites les neuf méthodes `default` jadis en repli mémoire, `SqliteIndexRepository` les implémentant toutes, et a adapté le fake du test de projection du voisinage, `core/src/test/java/com/nexus/ranking/graph/GraphNeighborhoodProjectionTest.java` (`delegatesOnlyToBoundedNeighborhoodProjection`, `:23`).
- **[Existant vérifié]** Le rapport JaCoCo de `core` est produit par le reactor (`core/target/site/jacoco/jacoco.xml`, lu par `.github/workflows/ci.yml:222`). Les règles de `jacoco:check` de `core` (`core/pom.xml:78-441`) sont au niveau `BUNDLE`, `PACKAGE` et, pour trois classes, `CLASS` (`JdtStdioSession`, `MinosPayloadReader`, `SemanticSearchConfiguration`, `core/pom.xml:381-436`) ; aucune ne nomme `IndexRepository`.

**Tests opt-in** (exigence `Chaque test opt-in a un lanceur automatisé`)

- **[Existant vérifié]** Dix-neuf classes de `core/src/test` ont une mesure désactivée par défaut : trois par `Assumptions` (les trois premières lignes du tableau), seize par `@EnabledIfSystemProperty`. Chacune a un lanceur dans un workflow :

| Test | Désactivé tant que | Lanceur (workflow, job) |
|---|---|---|
| `MinosRealIntegrationTest` | `nexus.minos.integration.replay` n'est pas `true` (`core/src/test/java/com/nexus/index/minos/MinosRealIntegrationTest.java:46`) | `measurement-tools.yml`, job `minos-replay` → `scripts/validate-minos-integration.ps1` (`.github/workflows/measurement-tools.yml:106`), qui passe `-Dtest=MinosRealIntegrationTest` et `-Dnexus.minos.integration.replay=true` (`scripts/validate-minos-integration.ps1:107-109`) |
| `LargeScaleSearchBaselineTest` | aucun dépôt fourni par `nexus.baseline.projects` ou `nexus.baseline.input` (`core/src/test/java/com/nexus/search/LargeScaleSearchBaselineTest.java:49`) | `measurement-tools.yml`, job `index-baselines` (`:153`) |
| `SmallDeltaIndexingBaselineTest` | `nexus.delta.source` vide (`core/src/test/java/com/nexus/index/SmallDeltaIndexingBaselineTest.java:44`) | idem |
| `ContextRedactionCostBenchmarkTest` (un de ses deux tests) | `nexus.context.redaction.corpus` vide | idem |
| `SemanticSearchBenchmarkTest` | `nexus.semantic.benchmark.enabled` (`core/src/test/java/com/nexus/search/semantic/SemanticSearchBenchmarkTest.java:33`) | `semantic-search-qualification.yml`, job `semantic-diagnostics`, `if: github.event_name == 'workflow_dispatch' && inputs.diagnostics` (job `:255`, condition `:259`, commande `:299`) |
| `RealSemanticRetrievalDiagnosticTest` | `nexus.semantic.realDiagnostic.enabled` (`core/src/test/java/com/nexus/search/semantic/RealSemanticRetrievalDiagnosticTest.java:30`) | idem |
| `RealSemanticSearchBenchmarkTest` | `nexus.semantic.realBenchmark.enabled` (`core/src/test/java/com/nexus/search/semantic/RealSemanticSearchBenchmarkTest.java:36`) | `semantic-search-qualification.yml`, job `real-ollama` (`:117-118`) |
| `ScaleRegressionBenchmarkTest`, `GraphScaleRegressionBenchmarkTest`, `FederatedContextBudgetScaleBenchmarkTest`, `NativeContextDiscoveryBudgetBenchmarkTest` | `nexus.scale.benchmark.enabled` (annotations dans `core/src/test/java/com/nexus/benchmark/`) | `scale-benchmark.yml` (`:145-146`, étape conditionnée par `steps.changes.outputs.measure == 'true'`, `:139`) et `runtime-flags-qualification.yml`, job `scale-comparison` (`:220-222`) |
| `StructuralGraphWorkBenchmarkTest` (`core/src/test/java/com/nexus/persistence/sqlite/`), `SemanticSegmentScaleBenchmarkTest` | `nexus.scale.benchmark.enabled` | `scale-benchmark.yml`, dans la même commande (`:145-146`) ; plafonds par `scripts/verify-scale-budgets.py` |
| `LuceneLifecycleQualificationBenchmarkTest` | `nexus.scale.benchmark.enabled` | `lucene-lifecycle-benchmark.yml` (`:113-115`) |
| `ProjectScannerCorpusBudgetBenchmarkTest` | `nexus.scale.benchmark.enabled` | `scanner-corpus-benchmark.yml` (`:94-95`) |
| `GitContextCacheQualificationBenchmarkTest` | `nexus.git.cache.benchmark.enabled` | `git-context-cache-qualification.yml` (`:100-102`) |
| `RedactionThroughputBenchmarkTest` | `nexus.scale.benchmark.enabled` | `redaction-throughput-benchmark.yml`, job `benchmark` ([déclencheurs](ci-and-supply-chain.md#openspec-performance-benchmark-thresholds)) ; seuil par `scripts/verify-benchmark-thresholds.py redaction` |
| `IndexingHeapPeakBenchmarkTest` | `nexus.scale.benchmark.enabled` | `indexing-heap-benchmark.yml`, job `benchmark` ([déclencheurs](ci-and-supply-chain.md#openspec-performance-benchmark-thresholds)) ; seuil par `scripts/verify-benchmark-thresholds.py heap` |
| `RepositoryReferenceCorpusTest` | `nexus.search.quality` | `search-quality.yml`, job `search-quality`, sur PR de recherche et à la demande → `scripts/compare-search-quality.sh` ; comparaison au [point de départ](search-ranking.md#comparer-à-un-point-de-départ) |

- **[Existant vérifié]** `IndexingHeapPeakBenchmarkTest` et `RedactionThroughputBenchmarkTest` ont un lanceur seuillé depuis le sprint S1 de l'audit du 2026-11-16 (`.github/workflows/indexing-heap-benchmark.yml`, `.github/workflows/redaction-throughput-benchmark.yml`) ; leurs seuils et le relevé qui les fonde sont décrits dans [ci-and-supply-chain.md](ci-and-supply-chain.md#openspec-performance-benchmark-thresholds). Avant, la page présentait l'absence de lanceur du premier comme volontaire.
- **[Existant vérifié]** Le contrat `scripts/release/test-final-audit-contracts.sh:233-251` épingle les cinq tests nommés par la spec (`MinosRealIntegrationTest`, `LargeScaleSearchBaselineTest`, `SmallDeltaIndexingBaselineTest`, `SemanticSearchBenchmarkTest`, `RealSemanticRetrievalDiagnosticTest`, lignes 237-241) et les deux bancs `RedactionThroughputBenchmarkTest` et `IndexingHeapPeakBenchmarkTest` (lignes 242-243, aiguille `-Dtest=<classe>` dans leur workflow), ainsi que `RepositoryReferenceCorpusTest` (ligne 239, aiguille `bash scripts/compare-search-quality.sh`), exige qu'ils soient documentés dans `docs/developer/ci-and-supply-chain.md` et vérifie la ligne `-Dtest=MinosRealIntegrationTest` du script (`:250-251`). `RealSemanticSearchBenchmarkTest` est contrôlé à part (`:149` et `:165`). Le contrat ne parcourt pas `src/test` : un nouveau test opt-in ne serait pas détecté.

**Découpage d'un fichier en fenêtres de contexte** (exigence `Le découpage d'un fichier en fenêtres de contexte est exécuté par la suite par défaut`)

- **[Existant vérifié]** `ContextFragmentFactory#queryRanges`, `#queryTerms` et `#mergeRanges` n'avaient aucune ligne couverte (audit du 16/11/2026, rapports Windows de `7ec5c5dc`) : aucun test de `core/src/test/java/com/nexus/context/` n'utilisait de fichier au-dessus du seuil plein. `ContextFragmentFactoryFileWindowsTest` les exécute avec des fichiers générés (comportement : [context-building.md](context-building.md#openspec-context-file-fragments)). La couverture relevée dans `core/target/site/jacoco/jacoco.xml` et l'échec du test « Fenêtres contiguës » sous la mutation `last.endLine() + 1` → `last.endLine()` sont consignés dans la section « Preuves » de `openspec/changes/audit-1116-s2-couverture-et-erreurs-tracees/tasks.md`.

### Vues

Vue organigramme (non UML) — quel lanceur exécute les cinq tests opt-in nommés par la spec et la mesure de recherche, et sous quelle condition (existant) :

```mermaid
flowchart LR
    subgraph MT["measurement-tools.yml"]
        MR["job minos-replay"]
        IB["job index-baselines"]
    end
    subgraph SS["semantic-search-qualification.yml"]
        SD["job semantic-diagnostics"]
    end
    subgraph SQ["search-quality.yml"]
        QJ["job search-quality"]
    end
    PS["scripts/validate-minos-integration.ps1"]
    CS["scripts/compare-search-quality.sh"]
    QJ -->|"appelle"| CS
    CS -->|"nexus.search.quality, départ puis tête"| T6["RepositoryReferenceCorpusTest"]
    MR -->|"appelle"| PS
    PS -->|"Dtest=MinosRealIntegrationTest + replay=true"| T1["MinosRealIntegrationTest"]
    IB -->|"nexus.baseline.projects"| T2["LargeScaleSearchBaselineTest"]
    IB -->|"nexus.delta.source"| T3["SmallDeltaIndexingBaselineTest"]
    SD -->|"nexus.semantic.benchmark.enabled"| T4["SemanticSearchBenchmarkTest"]
    SD -->|"nexus.semantic.realDiagnostic.enabled"| T5["RealSemanticRetrievalDiagnosticTest"]
    TR1["PR sur chemins surveillés, workflow_dispatch, lundi 04:23 UTC"] --> MT
    TR2["workflow_dispatch avec diagnostics"] --> SD
    TR3["PR de recherche, workflow_dispatch"] --> SQ
```

Le diagramme répond à la question « un test opt-in nommé par la spec est-il lancé, et quand ? ». Les trois workflows se déclenchent sur des conditions différentes : `measurement-tools.yml` sur PR touchant ses chemins, à la demande et chaque lundi (bloc `on:` des lignes 6-21 du workflow) ; `search-quality.yml` sur PR touchant la recherche ou l'indexation et à la demande ; `semantic-diagnostics` uniquement à la demande avec l'entrée `diagnostics`. Exigences : `test-suite-reliability › Chaque test opt-in a un lanceur automatisé`.

### Écarts et limites

- **[Écart]** La tâche archivée 5.1 désigne `SqliteWriteContentionIntegrationTest:244` pour une assertion de durée à remplacer ; ce test ne contient plus aucune assertion de durée, ce qui satisfait l'exigence mais rend la ligne citée obsolète. Aucune exigence n'est modifiée.
- **[Limite]** Aucun test ne vérifie la propriété « aucune assertion de durée serrée » ; elle repose sur la revue (règle `.claude/rules/tests.md`) et sur le comportement observé du Windows gate. Le comportement sur un runner chargé n'a pas été exécuté ici.
- **[Limite]** Le scénario `Couverture du port` ne se vérifie aujourd'hui que par un état de fait : `IndexRepository` n'a plus de méthode `default`. Aucun test ne garde contre l'ajout futur d'une `default` non exécutée, et aucune étape CI ne contrôle la ligne `IndexRepository` du rapport JaCoCo.
- **[Limite]** Le contrat d'audit final épingle huit tests opt-in sur dix-huit ; les benchmarks de scale, le travail du graphe, les segments de fichiers longs, le cycle de vie Lucene, le corpus du scanner, le cache Git et le benchmark sémantique réel sont lancés par leurs workflows sans contrôle automatique d'existence du lanceur.
- **[Limite]** Les workflows n'ont pas été exécutés pour cette documentation ; le tableau lit leurs commandes, pas leurs résultats.

### Propositions et questions ouvertes

- **[Proposition]** Ajouter un contrôle (script de contrat ou test) qui liste les classes de `src/test` portant `@EnabledIfSystemProperty` ou une `Assumptions` sur une propriété `nexus.*` et exige un lanceur dans `.github/workflows`, pour généraliser l'exigence aux dix-huit classes actuelles et aux suivantes.
- **[Proposition]** Ajouter un test de non-régression de `IndexRepository` (réflexion : aucune méthode `default` sans test, ou aucune méthode `default`) pour fermer le scénario `Couverture du port`.
- **[Question]** L'exigence de durée vise-t-elle aussi les garde-fous `assertTimeoutPreemptively` et comparaisons de `OllamaEmbeddingProviderResponseLimitTest` (marge exactement égale à cinq fois) ? La spec ne nomme que cinq classes dans le scénario `Runner chargé`.

## OpenSpec test-filesystem-isolation

Spec : [`openspec/specs/test-filesystem-isolation/spec.md`](../../openspec/specs/test-filesystem-isolation/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Un test crée tous ses fichiers sous le `@TempDir` que JUnit nettoie, y compris la cible « hors projet » d'un test d'évasion : la racine du projet simulé est `temporaryDirectory.resolve("project")` et la cible externe un autre enfant du `@TempDir`.

### Comportement existant vérifié

- **[Existant vérifié]** `NativeProjectCustomizationDetectorTest` place la racine sous `temporaryDirectory.resolve("project")` (`core/src/test/java/com/nexus/context/source/NativeProjectCustomizationDetectorTest.java:29`) et les cibles externes sous `outside-agents` et `outside-settings.json` (`:34`, `:47`).
- **[Existant vérifié]** `AiSkillsRegistryProviderTest` suit le même schéma (`core/src/test/java/com/nexus/context/source/skill/AiSkillsRegistryProviderTest.java:31`, `:107`, `:130`).
- **[Existant vérifié]** `git grep -n "temporaryDirectory.resolveSibling" -- core/src/test` ne renvoie rien (2026-11-05).

### Écarts et limites

- **[Limite]** Aucun contrôle automatique n'empêche un nouveau test de créer un fichier à côté du `@TempDir` ; la propriété repose sur la revue et sur le `git grep` ci-dessus.

## OpenSpec operational-logging

Spec : [`openspec/specs/operational-logging/spec.md`](../../openspec/specs/operational-logging/spec.md) (synchronisée depuis le changement archivé `audit-1116-s2-couverture-et-erreurs-tracees`) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section dit ce que NEXUS journalise côté serveur pour qu'un opérateur diagnostique une erreur interne REST ou MCP ou une disponibilité dégradée sans que la réponse publique expose un détail interne, et comment se règlent les journaux de la CLI et du serveur MCP.

### Comportement vérifié

- **[Existant vérifié]** `InternalFailureTrace.log(niveau, code, exception)` tire un `UUID.randomUUID()` par erreur, écrit `Erreur interne NEXUS <code> [<identifiant>]` avec l'exception (message et pile) dans le `System.Logger` de `com.nexus.application.InternalFailureTrace`, et rend l'identifiant. REST et MCP l'appellent ; aucun ne réimplémente le format (`core/src/main/java/com/nexus/application/InternalFailureTrace.java`).
- **[Existant vérifié]** REST : `IOExceptionMapper` (500 `io_error`) et `IllegalStateExceptionMapper` (réduit à la réponse 500 `internal_state_error`) journalisent au niveau `ERROR` et renvoient `correlationId` dans le corps (`adapters/rest-quarkus/src/main/java/com/nexus/api/IOExceptionMapper.java:17`, `adapters/rest-quarkus/src/main/java/com/nexus/api/IllegalStateExceptionMapper.java`). `ErrorResponse` porte un troisième composant `correlationId`, omis du JSON quand il est nul (`adapters/rest-quarkus/src/main/java/com/nexus/api/ApiModels.java:49`). Les conflits 409 et les 400 gardent leur corps et ne journalisent rien comme erreur interne.
- **[Existant vérifié]** MCP : le catch générique de chaque outil appelle `toolError`, qui journalise toute exception sauf `IllegalArgumentException`, `ProjectNotReadyException` et `ProjectIndexBusyException` (codes `project_not_ready` et `project_index_busy`, sans `correlationId`) (`WARNING` pour une `IllegalStateException`, `ERROR` sinon) et ajoute `correlationId` à `nexus_tool_error` ; le repli `serialization_error` de `textResult` journalise la `JsonProcessingException` et compose son JSON avec l'identifiant, sans Jackson (`adapters/mcp-java/src/main/java/com/nexus/mcp/NexusMcpTools.java:272`, `:286`, `:308`). Le message public reste celui de `publicErrorMessage`.
- **[Existant vérifié]** Disponibilité : `NexusApplication.readiness()` journalise en `WARNING`, avec l'identifiant du projet et l'exception, l'échec de `searchIndex.isPresent` avant de déclarer l'index absent, **une seule fois à l'apparition de la panne** (puis un `INFO` au rétablissement), car la sonde est appelée en boucle par le `HEALTHCHECK` Docker ; l'instantané ne change pas. `NexusReadinessCheck.call()` applique la même règle à l'exception de la sonde ; la donnée `error` de la sonde reste le nom simple de la classe.
- **[Existant vérifié]** Index sémantique ignoré : une recherche dont l'index sémantique est absent ou incompatible écrit en `WARNING` `semantic-search degraded: code=semantic_index_incompatible project=<id>; fallback=lexical-symbolic; recovery="nexus index <id>"`, sans chemin ni requête, une fois par projet et par génération d'index dans un même processus. Réindexer le projet rétablit le signal (`SemanticSearchStrategyTest#anIncompatibleIndexIsExplainedAndReportedOncePerGenerationWithoutPathNorQuery`, `#aFederatedSearchReportsEachProjectWithAnIncompatibleIndex`).
- **[Existant vérifié]** Assainissement : `InternalFailureTrace` et les deux journaux de disponibilité n'écrivent pas l'exception d'origine mais une copie assainie par `LogText` (`core/src/main/java/com/nexus/config/LogText.java`) : contrôles, `U+0085`, `U+2028`, `U+2029` et contrôles bidirectionnels remplacés par `?`, message borné à 512 points de code (suffixe `…[tronqué]`), pile conservée, huit causes au plus. Un nom de fichier fourni par un client (`rootPath` d'un `POST /projects`) ne forge donc pas de ligne de journal et ne gonfle pas le journal. Le contenu des messages n'est pas expurgé pour autant (chemins locaux conservés). Une racine de projet inexistante ou qui est un fichier est une 400, sans journal ; la copie assainie ne reprend pas les exceptions supprimées (`suppressed`) de l'exception d'origine.
- **[Existant vérifié]** `LogLevelConfiguration.apply(environnement)` lit `NEXUS_LOG_LEVEL` (`ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR`, `OFF`, casse indifférente), règle le niveau du logger racine `java.util.logging` et de ses gestionnaires console (stderr), et rend un avertissement en français pour une valeur inconnue (niveau par défaut conservé ; la CLI et le serveur MCP l'écrivent par leur logger, au niveau `WARNING`, donc sur stderr). Sans valeur valide, elle fixe à `WARNING` le niveau des journaux des dépendances SLF4J (`io.modelcontextprotocol`, `org.eclipse.jgit`) : ces lignes `INFO` de fonctionnement nominal, rendues visibles par `slf4j-jdk14`, faisaient échouer le smoke MCP de l'installateur Windows (`scripts/release/test-windows-installer.ps1`) qui lit la sortie du serveur ; une valeur explicite et valide lève cette limite. Elle est appelée en première instruction de `NexusCli.main` et `NexusMcpServer.main`, par `NexusConfiguration.applyLogLevelFromEnvironment()`, seule lecture de l'environnement du processus du cœur (`core/src/main/java/com/nexus/config/LogLevelConfiguration.java`, `core/src/main/java/com/nexus/application/NexusConfiguration.java:76`, `core/src/main/java/com/nexus/cli/NexusCli.java:52`, `adapters/mcp-java/src/main/java/com/nexus/mcp/NexusMcpServer.java:34`).
- **[Existant vérifié]** Le fournisseur SLF4J `org.slf4j:slf4j-jdk14` (version `slf4j.version` du `pom.xml` racine, qui gère aussi `slf4j-api`) transmet les messages SLF4J de JGit et du SDK MCP à `java.util.logging`, donc au même gestionnaire console que `System.Logger`. Il est `optional` dans `core` pour entrer dans le JAR ombré `cli` sans devenir transitif vers REST (où Quarkus fournit `slf4j-jboss-logmanager`), et direct dans `adapters/mcp-java` (`pom.xml:54`, `core/pom.xml:55`, `adapters/mcp-java/pom.xml:49`).

### Vues

Vue UML de séquence — que devient une erreur interne REST ou MCP (cible livrée) ?

```mermaid
sequenceDiagram
    participant C as Client REST ou MCP
    participant A as Mapper REST ou NexusMcpTools
    participant T as InternalFailureTrace
    participant L as System.Logger
    C->>A: requête ou appel d'outil
    A->>A: exception levée par le cœur
    alt IllegalArgumentException (400 REST, argument MCP)
        A-->>C: erreur publique sans identifiant, sans journal d'erreur
    else conflit de cycle de vie reconnu (REST)
        A-->>C: 409 inchangé, sans journal d'erreur
    else IllegalStateException (MCP)
        A->>T: log(WARNING, "nexus_tool_error", e)
        T->>L: enregistrement avec identifiant et pile
        T-->>A: correlationId
        A-->>C: nexus_tool_error, message public, correlationId
    else autre exception (500 REST, MCP, sérialisation)
        A->>T: log(ERROR, code, e)
        T->>L: enregistrement avec identifiant et pile
        T-->>A: correlationId
        A-->>C: code, message public inchangé, correlationId
    end
```

Vue de composants — qui journalise quoi, et où vont les enregistrements :

```mermaid
flowchart LR
    subgraph REST["adapters/rest-quarkus (Quarkus)"]
        IOM["IOExceptionMapper"]
        ISM["IllegalStateExceptionMapper (500)"]
        RC["NexusReadinessCheck"]
    end
    subgraph MCP["adapters/mcp-java (JAR ombré)"]
        TOOLS["NexusMcpTools (catch générique, repli de sérialisation)"]
        MSRV["NexusMcpServer.main"]
    end
    subgraph CORE["core (JAR ombré cli)"]
        APP["NexusApplication.readiness()"]
        CLI["NexusCli.main"]
        TRACE["InternalFailureTrace"]
        LVL["LogLevelConfiguration"]
    end
    SLF["Dépendances SLF4J (SDK MCP, JGit)"] --> BRIDGE["slf4j-jdk14"]
    IOM --> TRACE
    ISM --> TRACE
    TOOLS --> TRACE
    APP --> SL["System.Logger"]
    RC --> SL
    TRACE --> SL
    BRIDGE --> JUL
    CLI --> LVL
    MSRV --> LVL
    LVL --> JUL["java.util.logging : niveau racine et ConsoleHandler sur stderr"]
    SL --> JUL
    SL -. "sous Quarkus" .-> JBOSS["JBoss LogManager : journal Quarkus"]
```

Le trait pointillé est vérifié par `InternalErrorLoggingQuarkusTest` : une 500 produite dans le conteneur Quarkus atteint le logger de `InternalFailureTrace`.

Organigramme — la sonde de disponibilité :

```mermaid
flowchart TD
    A["readiness() : pour chaque projet READY"] --> B{"searchIndex.isPresent lève IOException ou RuntimeException ?"}
    B -- non --> C["présence rendue telle quelle ; absent = dégradé, sans journal"]
    B -- oui --> D["LOGGER WARNING : identifiant du projet + exception"]
    D --> E["index considéré absent : instantané dégradé (inchangé)"]
    F["NexusReadinessCheck.call()"] --> G{"readiness() lève RuntimeException ?"}
    G -- oui --> H["LOGGER WARNING : exception ; sonde DOWN (donnée error inchangée)"]
    G -- non --> I["sonde construite comme avant"]
```

Exigences : `operational-logging › Une erreur interne REST est journalisée avec un identifiant renvoyé au client`, `› Une erreur interne d'outil MCP est journalisée avec un identifiant renvoyé au client`, `› Une disponibilité dégradée journalise sa cause`, `› Les messages SLF4J des dépendances atteignent le journal de la CLI et du serveur MCP`, `› Le niveau de journalisation de la CLI et du serveur MCP se règle par une variable documentée`, `› Les journaux de la CLI et du serveur MCP ne s'écrivent pas sur stdout`.

### Retrouver une erreur dans le journal

Une réponse REST 500 ou un résultat d'erreur MCP qui porte `correlationId` correspond à un enregistrement `Erreur interne NEXUS <code> [<correlationId>]` du journal de l'opérateur, avec l'exception d'origine et sa pile : stderr de la CLI ou du processus MCP, journal Quarkus (sortie du conteneur Docker) pour REST. Chercher l'identifiant dans ce journal, sans autre information du client. L'identifiant est tiré au hasard à chaque erreur : deux erreurs identiques ont deux identifiants.

### Écarts et limites

- **[Décision]** Le fournisseur SLF4J retenu est `slf4j-jdk14` et non `slf4j-jdk-platform-logging`, que la conception citait : ce dernier (`SLF4JSystemLoggerFinder`) fait l'inverse, il envoie `System.Logger` vers SLF4J, et ne remplace donc pas l'implémentation NOP (l'essai l'a montré : l'avertissement « No SLF4J providers were found » persistait). `slf4j-jdk14` est un fournisseur `SLF4JServiceProvider` vers `java.util.logging`, cible par défaut de `System.Logger`.
- **[Limite]** Aux niveaux `DEBUG`, `TRACE` et `ALL`, les journaux des dépendances (SDK MCP, JGit) atteignent stderr. Vérifié dans `mcp-core` 2.2.1 : le SDK journalise chaque message JSON-RPC entrant en entier (`StdioServerTransportProvider$StdioMcpSessionTransport`, « Received JSON message », et `McpServerSession`, « Received request »), donc les arguments d'outils et les chemins du client sur stderr, que le client MCP capture. Ne pas laisser `DEBUG` actif en fonctionnement normal.
- **[Limite]** Le contenu du message d'exception journalisé n'est pas neutralisé (chemins locaux conservés, décision) ; seuls la forge de ligne et la taille sont traitées par `LogText`, ainsi que la valeur de `NEXUS_LOG_LEVEL`. Un corps de réponse de fournisseur d'embeddings repris dans un message (jusqu'à 500 caractères) est journalisé dans la même borne.
- **[Limite]** `InternalErrorLoggingQuarkusTest` enregistre un projet dont la racine est ensuite supprimée dans le registre partagé de l'application Quarkus, sans le retirer (aucun endpoint de suppression).
- **[Limite]** Le message d'exception écrit dans le journal n'est pas redigé : il peut contenir un chemin absolu local. Le journal reste local à l'opérateur (stderr, journal Quarkus) ; dans Docker, la sortie du conteneur peut atteindre un collecteur. Question ouverte du design : passer le message par `SensitiveContentRedactor`.
- **[Limite]** La sonde de disponibilité ne journalise qu'aux changements d'état (apparition, rétablissement) ; l'état est tenu en mémoire par instance (`NexusApplication`, `NexusReadinessCheck`) : un redémarrage journalise de nouveau une panne qui dure.
- **[Limite]** La donnée `error` de la sonde de management reste le nom simple de la classe de l'exception ; le listener de management est loopback par défaut.
- **[Limite]** Côté REST, le niveau se règle par `quarkus.log.level` ou `QUARKUS_LOG_LEVEL` ; `NEXUS_LOG_LEVEL` ne s'y applique pas. Les journaux JSON (`quarkus-logging-json`) sont décrits dans [la documentation Docker](../user/docker-installation.md#journaux), non ajoutés.
- **[Limite]** Un `-Djava.util.logging.config.file` explicite reste lu par la JVM ; `NEXUS_LOG_LEVEL`, s'il est posé, règle ensuite le niveau racine et celui des gestionnaires console.
- **[Limite]** Les exécutions réelles du JAR CLI de la distribution (`context` sur un projet Git indexé sans avertissement SLF4J) ne sont couvertes que par `scripts/self-smoke.ps1` et le test de processus `NexusCliLogLevelProcessTest` (classpath de test, pas JAR ombré).
