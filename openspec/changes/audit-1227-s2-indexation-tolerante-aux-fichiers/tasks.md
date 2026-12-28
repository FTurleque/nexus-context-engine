# Tâches

Commande ciblée : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Découper le scan (AUD-QUA-07)

- [ ] 1.1 `core-package-boundaries › Les méthodes du cœur restent sous 80 lignes hors baseline décroissante` — extraire le visiteur de `core/src/main/java/com/nexus/index/scan/ProjectScanner.java` dans `core/src/main/java/com/nexus/index/scan/ProjectScanVisitor.java`, compteurs en champs, sans changer de comportement. Vérifier : `-Dtest=ProjectScannerTest,ProjectScannerFileSizeTest,ProjectScannerCorpusLimitTest`, sans modifier ces tests
- [ ] 1.2 Même exigence — `core/src/test/java/com/nexus/architecture/CoreMethodLengthTest.java` et `core/src/test/resources/architecture/long-methods.txt` : retirer `ProjectScanner#scanWithDiagnostics`, enregistrer la longueur mesurée des trois autres entrées, comparer les longueurs, `MAX_BASELINE_SIZE = 3`. Fixtures à N, N+1 et N-1. Vérifier : `-Dtest=CoreMethodLengthTest`

- [ ] 1.3 Règle `scanner-does-not-filter-by-extension` de BE-0096 : lire aussi `ProjectScanVisitor.java`, l'ajouter au `files` de l'ADR et à la phrase « Automated Enforcement », sans toucher à la décision ; garder `readContent` dans `ProjectScanner` (DATA-0023). Vérifier : `archgate check --base HEAD` vert, puis rouge sur un filtre par langage ajouté temporairement au visiteur

## 2. Typer les diagnostics (AUD-ARC-07)

- [ ] 2.1 `public-output-projection › Les diagnostics d'indexation portent un code stable` — créer `core/src/main/java/com/nexus/index/IndexingDiagnostic.java` ; l'utiliser dans `core/src/main/java/com/nexus/index/scan/ProjectScanResult.java`, dans les trois constructeurs de `core/src/main/java/com/nexus/index/IndexingReport.java` et dans `core/src/main/java/com/nexus/index/SemanticIndexing.java`. Vérifier : test unitaire du record (code et message obligatoires, chemin relatif), `-Dtest=IndexingDiagnosticTest`
- [ ] 2.2 Même exigence — donner un code aux 14 émissions de `ProjectScanVisitor`, `IndexDocumentPublisher`, `ProjectIndexingService`, `ExternalCodeIntelligenceRefresher` (package `com.nexus.index.service`) et `core/src/main/java/com/nexus/search/semantic/SemanticIndexingService.java` ; traduire `external code intelligence invalidated`. Vérifier : `-Dtest=ProjectScannerTest,ProjectScannerFileSizeTest,ProjectIndexingServiceTest,ExternalCodeIntelligenceInvalidationTest,SemanticIndexingServiceTest,SemanticSegmentationIntegrationTest`
- [ ] 2.3 Même exigence — rendre le texte dans `core/src/main/java/com/nexus/exposure/PublicOutputProjection.java` seulement. Vérifier : `-Dtest=PublicOutputProjectionTest,EmbeddedSupertypeRelationsTest`, avec les trois textes déjà codés comparés mot pour mot et un cas sans chemin
- [ ] 2.4 Même exigence — comparer le rapport en CLI JSON, REST et MCP. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true`
- [ ] 2.5 AUD-ARC-07, partie fusionnée d'AUD-QUA-10 — `core/src/main/java/com/nexus/context/ContextMaterializationLimits.java:43-45` : « milliseconds » devient « millisecondes ». Vérifier : test du message dans `core/src/test/java/com/nexus/context/ContextMaterializationBudgetTest.java`, `-Dtest=ContextMaterializationBudgetTest`

## 3. Tolérer une entrée illisible (AUD-QUA-02)

- [ ] 3.1 `project-indexing-pipeline › Une entrée illisible est écartée sans arrêter l'indexation` et `project-indexing-exclusions › Une entrée ignorée et illisible n'est pas signalée` — `visitFileFailed` dans `ProjectScanVisitor`, `core/src/main/java/com/nexus/index/scan/UnreadableEntryPolicy.java`, protection de la lecture des attributs et du contenu. L'entrée compte dans la borne d'entrées. Vérifier : `-Dtest=UnreadableEntryPolicyTest,ProjectScannerTest`, règle Windows et règle POSIX testées sur les deux systèmes
- [ ] 3.2 `project-indexing-pipeline › Une défaillance du projet entier reste un échec d'indexation` — chemin relatif dans l'erreur de lecture d'un fichier et dans celle d'un fichier d'ignore (`core/src/main/java/com/nexus/scan/rules/ProjectIgnoreMatcher.java`). Vérifier : `-Dtest=ProjectScannerTest,ProjectIgnoreMatcherBudgetTest`, et message CLI sans `[INTERNAL_PATH]`
- [ ] 3.3 `project-indexing-pipeline › Un fichier indexé devenu illisible est retiré avec un diagnostic` — `ProjectIndexingService.java`. Vérifier : `-Dtest=ProjectIndexingServiceTest`, avec `data` et `database.txt`, puis retour des droits
- [ ] 3.4 Les quatre exigences ci-dessus — créer `core/src/test/java/com/nexus/index/UnreadableEntriesIndexingTest.java` : fichier et répertoire, ignorés ou non, ouverture exclusive sous Windows, bornes à N et N+1 entrées, droits changés entre les deux scans, index identique en incrémental et en reconstruction. Vérifier : `-Dtest=UnreadableEntriesIndexingTest` sous Windows, puis dans un conteneur Linux JDK 21 avec un utilisateur non root ; le compte rendu montre les tests exécutés, pas sautés

## 4. Tolérer un refus d'analyse (AUD-QUA-01)

- [ ] 4.1 `project-indexing-pipeline › Un fichier refusé par son analyseur reste indexé sans symboles` — créer `core/src/main/java/com/nexus/index/AnalysisRefusedException.java` ; la lever dans `core/src/main/java/com/nexus/index/java/JavaParserLanguageAnalyzer.java` pour la syntaxe, les symboles, les imports et `StackOverflowError`, sans chemin absolu. Vérifier : `-Dtest=JavaParserLanguageAnalyzerTest`, `rejectsRecoveredPartialAstWhenSyntaxIsInvalid` inchangé, bornes à N et N+1
- [ ] 4.2 Même exigence — `core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java` : capter ce seul type, publier une analyse vide et `INDEX_ANALYSIS_REFUSED`. Vérifier : créer `core/src/test/java/com/nexus/index/AnalysisRefusalIndexingTest.java`, `-Dtest=AnalysisRefusalIndexingTest` : projet `READY`, autres fichiers servis, ancien symbole disparu, recherche lexicale du fichier refusé, index identique en incrémental et en reconstruction ; une autre `IOException` donne toujours `FAILED`

## 5. Une seule règle « fichier modifié » (AUD-QUA-04)

- [ ] 5.1 `project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture` — `differsFrom` dans `core/src/main/java/com/nexus/index/IndexedFile.java`, utilisée par `IndexDocumentPublisher.java` et `core/src/main/java/com/nexus/index/IndexFreshness.java` ; corriger la Javadoc de ce dernier. Vérifier : créer `core/src/test/java/com/nexus/index/IndexedFileTest.java` (un test par critère : contenu, langage, catégorie, et un test sans différence), `-Dtest=IndexedFileTest,NexusApplicationFreshnessTest`
- [ ] 5.2 Même exigence — fraîcheur d'un projet dont un fichier indexé est illisible, avant et après indexation. Vérifier : `-Dtest=UnreadableEntriesIndexingTest`

## 6. Documentation durable

- [ ] 6.1 `docs/developer/indexing-pipeline.md` : §5, §7, §8, barrière de publication, table des codes, quatre natures d'échec, vues de composants, d'activité, de séquence et de domaine, sections `## OpenSpec project-indexing-pipeline`, `## OpenSpec project-indexing-exclusions` et `## OpenSpec project-lifecycle-operations`. Vérifier : `python scripts/release/openspec_doc_contracts.py`
- [ ] 6.2 `docs/developer/rest-api.md`, section `## OpenSpec public-output-projection` : format et codes des diagnostics. Vérifier : `python scripts/release/openspec_doc_contracts.py`
- [ ] 6.3 `docs/developer/architecture-implementation.md`, section sur la longueur des méthodes : trois entrées, longueurs enregistrées. Vérifier : `bash .claude/scripts/contracts.sh`
- [ ] 6.4 `docs/developer/current-limitations.md` : refus d'analyse par fichier, entrée illisible, région verrouillée sous Windows. Garder la mention `INDEX_REDACTION_LIMIT`, exigée par un contrat. Vérifier : `bash .claude/scripts/contracts.sh`
- [ ] 6.5 `docs/developer/openspec-traceability.md` : une ligne par scénario des cinq capacités, avec le chemin réel des tests. Vérifier : `python scripts/release/openspec_doc_contracts.py`

## 7. Validation

- [ ] 7.2 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés
- [ ] 7.3 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [ ] 7.6 Mesurer le corpus de référence avant et après : `RepositoryReferenceCorpusTest` avec `-Dnexus.search.quality=true`. Vérifier : aucune famille en baisse, valeurs dans le compte rendu
- [ ] 7.4 `bash .claude/scripts/contracts.sh`
- [ ] 7.5 `archgate check --base HEAD`

## Workflow follow-up

- Relecture par `nexus-reviewer` et `nexus-security-auditor`.
- PR en français depuis une branche issue de `origin/main`, après la marge de corpus (AUD-TST-04).
- Notes de la version 0.4.0 : nouveaux textes de diagnostic, fichiers refusés ou illisibles qui n'arrêtent plus l'indexation.
