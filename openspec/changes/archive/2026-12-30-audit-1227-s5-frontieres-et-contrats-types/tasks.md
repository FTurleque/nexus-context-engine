# Tasks

`TEST(<classes>)` désigne `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Le groupe 1 est un déplacement mécanique d'environ 48 fichiers. Il se développe dans son propre commit local, sans autre modification.

## 1. Package de redaction (AUD-ARC-04)

- [x] 1.1 Recompter les classes de redaction, puis les déplacer par `git mv` de `core/src/main/java/com/nexus/security/` vers `core/src/main/java/com/nexus/security/redaction/`, avec leurs tests ; n'adapter que les lignes `package` et `import` ; couvre `core-package-boundaries › La redaction des secrets forme un package fermé` ; vérifier : `git diff -M --stat` ne montre que des renommages et des imports, `git diff -M` ne touche aucune ligne `POLICY_VERSION`, `TEST(SensitiveContentRedactorTest,SensitiveContentRedactorIdempotenceTest,SecretRedactionProbeTest,ConfigurationSecretRedactionTest,RedactedTextTest)` vert
- [x] 1.2 Dans le même commit, ajouter `security.redaction` à `core/src/test/java/com/nexus/architecture/CoreDependencyMatrix.java` et au tableau d'ARCH-0092, avec les arêtes du design, retirer `search.semantic` → `security` et corriger la ligne sur les fondations ; couvre la même exigence ; vérifier : `TEST(CoreArchitectureTest)` vert
- [x] 1.3 Dans le même commit, corriger l'ancien chemin dans `.claude/skills/nexus-redaction-change/SKILL.md`, `SECURITY.md`, `core/src/test/resources/corpus/repository-reference-queries.tsv`, `docs/developer/` et `scripts/release/operational_doc_contracts.py` ; vérifier : `git grep -n -e "security/SensitiveContentRedactor" -e "security.SensitiveContentRedactor" -e "security/RedactedText" -e "security.RedactedText" -e "OversizedSecretException.java" -e "SecretScanner.java"`, sans les chemins qui contiennent `redaction`, ne rend que des documents datés, des archives ou des ADR ; `bash .claude/scripts/contracts.sh` réussit

- [x] 1.4 Répartir le plancher JaCoCo de `com.nexus.security` entre les deux packages, dans `core/pom.xml` et `docs/developer/adapter-coverage-gates.md`, sans baisser 93 % et 88 % pour `security.redaction` ; le package restant prend un plancher mesuré selon la règle d'écart de la page ; vérifier : `python scripts/release/coverage_floors.py` après un build de `core`
- [x] 1.5 Adapter le motif de `.claude/hooks/post-edit-reminders.ps1` au nouveau chemin du redacteur, avec son test ; vérifier : `pwsh -NoProfile -File .claude/hooks/tests/Test-Hooks.ps1`

## 2. Règle unique par catégorie (AUD-ARC-01)

- [x] 2.1 Ajouter l'éligibilité à `core/src/main/java/com/nexus/index/FileCategory.java` et la correspondance à `core/src/main/java/com/nexus/search/candidate/CandidateType.java`, par `switch` exhaustif, avec un test sur les huit catégories ; couvre `structural-relation-graph › Un voisin du graphe garde la nature de son fichier` ; vérifier : `TEST(FileCategoryTest,CandidateTypeTest)`, classes à créer, vert
- [x] 2.2 Remplacer les cinq copies de l'éligibilité et les trois correspondances, puis tester le graphe avec documentation, fusion lexicale, test, source et instruction ; couvre les quatre scénarios de la même exigence ; vérifier : `git grep -n "isGenericSearchEligible" -- core/src/main` ne rend rien, `TEST(GraphCandidateEnricherTest,LuceneFileSearchStrategyLocaleTest,SemanticSearchStrategyTest)` vert, la première classe étant à créer
- [x] 2.3 Mettre la liste SQL des genres de type dans `core/src/main/java/com/nexus/persistence/sqlite/SqliteIndexSql.java` et la lire dans `SqliteGraphQueries` ; vérifier : `git grep -c "'CLASS', 'INTERFACE'" -- core/src/main` rend une seule occurrence après la tâche 4.2, `TEST(SqliteGraphQueryPlanTest,SqliteGraphNeighborhoodProjectionTest)` vert

## 3. Erreurs typées (AUD-ARC-02)

- [x] 3.1 Créer `ExternalIndexTooLargeException` dans `com.nexus.index` et la lever dans `core/src/main/java/com/nexus/index/minos/MinosPayloadReader.java` ; tester N et N+1 par un flux généré ; couvre `project-indexing-pipeline › Un export MINOS trop gros est un argument invalide` ; vérifier : `TEST(MinosPayloadTransportBoundTest)` vert
- [x] 3.2 Traiter ce type dans `NexusCli.execute` avec le code 2 et supprimer le test de texte de `importMinos` ; tester le dépassement, une lecture en échec qui garde le code 1, et l'index inchangé ; couvre la même exigence ; vérifier : `git grep -n "transport limit" -- core/src/main` ne rend rien, les tests CLI ajoutés sont verts
- [x] 3.3 Créer `OversizedQueryException` dans `com.nexus.search` et la lever dans `QueryPolicy` avec le message actuel ; tester 16 384 et 16 385 octets ; couvre `query-parameter-normalization › Une requête trop longue est reconnue par le type de l'erreur` ; vérifier : `TEST(QueryPolicyTest)` vert
- [x] 3.4 Remplacer l'analyse de texte d'`IllegalArgumentExceptionMapper` par le type ; tester le corps exact et un message imité ; couvre la même exigence ; vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Dtest=ExceptionMapperDisclosureTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` vert

## 4. Lectures non bornées du port (AUD-ARC-06)

- [x] 4.1 Créer dans `core/src/test/java/com/nexus/persistence/sqlite/` une fixture publique qui lit tous les symboles et toutes les relations d'un projet avec le tri actuel, et y passer `ExternalCodeIntelligenceInvalidationTest`, `ProjectIndexingServiceTest`, `MinosRealIntegrationTest`, `ProviderProvenanceCollisionTest`, `SchemaMigratorSymbolRangeUpgradeTest`, `SqliteIndexWriteSessionTest` et `SqliteWriteContentionIntegrationTest` ; couvre `project-indexing-pipeline › Le port canonique ne lit pas tous les symboles ni toutes les relations d'un projet` ; vérifier : ces tests sont verts sans changement de valeur attendue
- [x] 4.2 Retirer `findSymbols(UUID)`, `findTypeOwners`, `findRelations` et `findImportRelations` d'`IndexRepository`, de `SqliteIndexRepository`, de `SqliteFileQueries`, de `SqliteRelationQueries` et du double de `GraphNeighborhoodProjectionTest` ; ajouter le test de surface du port ; couvre la même exigence ; vérifier : la compilation des trois modules réussit, `SqliteGraphQueryPlanTest` ne garde plus les plans des requêtes retirées, et `searchSymbols`, `searchRelations` et `statistics` sont encore déclarés par le port

## 5. Un constructeur public par classe (AUD-ARC-05)

- [x] 5.1 Créer dans les sources de test de chaque package une fabrique qui appelle le constructeur public avec des valeurs par défaut, puis y passer les tests : `ProjectScanner` (30 fichiers), `SearchService` (17), et les sept autres classes ; relister les appels par `git grep`, adaptateurs compris ; couvre `core-package-boundaries › Les services du cœur n'ont qu'un constructeur public` ; vérifier : seuls des fichiers sous `src/test` changent et la suite `core` est verte
- [x] 5.2 Retirer les constructeurs surnuméraires de `DefaultContextBuilder`, `SemanticIndexingService`, `ProjectScanner`, `SemanticSearchStrategy`, `FederatedContextService`, `FederatedSearchService`, `SearchService`, `MinosCodeIndexImporter` et `JdtLanguageServerCodeIntelligenceProvider` ; refuser un `IndexRepository` nul dans `SemanticSearchStrategy` et supprimer le test `!= null` ; couvre la même exigence ; vérifier : `TEST(SemanticSearchStrategyTest)` vert, dont le refus de `null`
- [x] 5.3 Fournir le `ProjectScanner` à l'importeur MINOS et au fournisseur JDT LS depuis `NexusApplicationFactory` ; couvre la même exigence ; vérifier : `git grep -n "new ProjectScanner" -- core/src/main` ne rend que la composition, `TEST(NexusApplicationHardeningTest)` vert
- [x] 5.4 Ajouter `CoreConstructorSurfaceTest`, sur la liste fermée des neuf classes ; prouver l'échec en ajoutant un second constructeur temporaire ; couvre la même exigence ; vérifier : `TEST(CoreConstructorSurfaceTest)` vert, l'échec provoqué nomme la classe, puis l'essai est annulé
- [x] 5.5 Retirer `search` → `ranking.graph` de `CoreDependencyMatrix` et du tableau d'ARCH-0092 ; vérifier : `git grep -n "ranking.graph" -- core/src/main/java/com/nexus/search` ne rend rien, `TEST(CoreArchitectureTest)` vert

## 6. Métadonnées de contexte typées (AUD-ARC-09)

- [x] 6.1 Avant tout autre changement du groupe, enregistrer dans les ressources de test le JSON d'un contexte simple et d'un contexte fédéré à valeurs fixes et toutes différentes, avec et sans cache Git, et le test qui le compare ; couvre `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` ; vérifier : le test est vert sur le code non modifié
- [x] 6.2 Créer les records de métadonnées dans `core/src/main/java/com/nexus/context/`, y compris les cinq valeurs ajoutées par `DefaultContextBuilder`, et les statistiques du cache Git ; les construire dans `ContextBuildMetadata`, `DefaultContextBuilder` et `FederatedContextService` ; couvre la même exigence ; vérifier : aucune `Map<String, Object>` dans `ContextBundle` ni `FederatedContextBundle`
- [x] 6.3 Réécrire `ContextMetadataProjection` en copie directe, sans `java.lang.reflect`, et adapter `PublicContextPolicy` et `PublicOutputProjection` ; couvre la même exigence ; vérifier : le test de la tâche 6.1 est vert sans modifier la référence
- [x] 6.4 Créer une fixture de métadonnées neutres et y passer les tests qui construisent un bundle, dans `core`, `adapters/rest-quarkus` et `adapters/mcp-java` ; adapter `ContextMetadataContractTest` et les tests qui lisent la map ; couvre la même exigence ; vérifier : les suites des trois modules sont vertes
- [x] 6.5 Tester le filtrage : chaque texte des deux records reçoit la racine du projet, aucun ne la rend, et la requête du client sort inchangée ; couvre le scénario « Valeurs redigées et filtrées » ; vérifier : le test échoue si le filtre oublie un champ, par essai temporaire
- [x] 6.6 Retirer les entrées devenues inutiles de `core/src/test/resources/architecture/long-methods.txt` et baisser `MAX_BASELINE_SIZE` au nombre d'entrées restantes ; vérifier : `TEST(CoreArchitectureTest,CoreMethodLengthTest)` vert, aucune entrée ajoutée

## 7. Documentation durable

- [x] 7.1 Mettre à jour `docs/developer/architecture-implementation.md` : package de redaction, constructeur unique, métadonnées typées, vues du design ; vérifier : `bash .claude/scripts/contracts.sh`
- [x] 7.2 Mettre à jour `docs/developer/indexing-pipeline.md`, dont la limite et la proposition sur l'export MINOS, `docs/developer/query-size-policy.md`, `docs/developer/secret-redaction.md` et `docs/developer/search-ranking.md` ; vérifier : `git grep -n "128 MiB transport limit" -- docs/developer` ne rend rien
- [x] 7.3 Ajouter à `docs/developer/openspec-traceability.md` une ligne par scénario des cinq deltas, lors de la synchronisation des specs ; vérifier : `bash scripts/release/test-openspec-doc-contracts.sh`

## 8. Validation complète

- [x] 8.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés (Windows : 3 283 tests core, 142 REST, 81 MCP, 24 clients d'assistants ; aucun échec, 32 ignorés dans core)
- [x] 8.2 `scripts/self-smoke.ps1`, sans modifier ses accès à `metadata`, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur
- [x] 8.3 `bash .claude/scripts/contracts.sh` ; vérifier : code 0
- [x] 8.4 `archgate check --base HEAD` ; vérifier : aucune violation

## Workflow follow-up

- Synchroniser les specs puis archiver le changement, sur demande explicite du mainteneur.
