# Tasks

`TEST(<classes>)` désigne `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`. Les chemins `core/…` partent de la racine du dépôt.

## 1. Indexation sémantique incrémentale (AUD-PRF-01)

- [x] 1.1 Écrire `core/src/test/java/com/nexus/search/semantic/SemanticIncrementalIndexingTest.java` : fournisseur de test qui compte les segments reçus, projet de N fichiers d'un segment, cas modifié, ajouté, supprimé, `AGENTS.md` seul et sans changement, chacun suivi d'une recherche sémantique ; couvre `semantic-embedding-indexing › Une indexation incrémentale ne vectorise que les fichiers modifiés ou ajoutés` ; vérifier : le test échoue avant 1.2 avec un compteur de N
- [x] 1.2 Dans `core/src/main/java/com/nexus/index/service/ProjectIndexingService.java`, comparer la provenance à `CanonicalIndexFingerprint.fromIndexedFiles(diff.existingFiles())` et continuer à publier l'empreinte du nouveau scan ; préciser la Javadoc de `core/src/main/java/com/nexus/index/SemanticIndexing.java` ; couvre la même exigence ; vérifier : `TEST(SemanticIncrementalIndexingTest,SemanticSegmentationIntegrationTest,IndexPortsSurfaceTest)`
- [x] 1.3 Compléter `SemanticIndexProvenanceIntegrationTest` et `ProjectIndexingPublicationTest` d'un compteur de segments, et `SemanticIncrementalIndexingTest` du cas de l'index supprimé avec un seul fichier modifié ; couvre `semantic-embedding-indexing › Un index sémantique qui ne décrit pas l'état canonique précédent est reconstruit` ; vérifier : `TEST(SemanticIndexProvenanceIntegrationTest,ProjectIndexingPublicationTest,SemanticIncrementalIndexingTest)`
- [x] 1.4 Tester qu'après chaque publication, l'empreinte des fichiers enregistrés est celle du commit sémantique, puis rejouer les bancs existants ; couvre les deux exigences ci-dessus ; vérifier : `TEST(SemanticIncrementalIndexingTest,ScaleRegressionBenchmarkTest,ProjectIndexingSemanticRetryTest,ProjectIndexingBatchingTest,SemanticIndexingDisabledTest)`

## 2. Délai de matérialisation (AUD-QUA-03)

- [x] 2.1 Ajouter `pause()` à `core/src/main/java/com/nexus/context/ContextMaterializationBudget.java`, imbricable, et tester avec une horloge injectée : temps suspendu non compté, 29 999 ms acceptées, 30 000 ms refusées ; couvre `context-file-fragments › Le délai de matérialisation ne compte pas la recherche` ; vérifier : `TEST(ContextMaterializationBudgetTest)`
- [x] 2.2 Dans `core/src/main/java/com/nexus/context/DefaultContextBuilder.java`, suspendre le budget pendant la recherche, la découverte native et les personnalisations ; tester une recherche plus longue que le délai ; couvre la même exigence ; vérifier : `TEST(DefaultContextBuilderIntegrationTest)`
- [x] 2.3 Tester le budget partagé dans `FederatedContextServiceTest` : deux recherches de 20 000 ms sont sans effet, 30 000 ms de matérialisation sur le premier projet ferment la lecture du second ; couvre la même exigence ; vérifier : `TEST(FederatedContextServiceTest)`

## 3. Explication et journal (AUD-ARC-03)

- [x] 3.1 Créer `SearchExplanations` dans `core/src/main/java/com/nexus/search/candidate/`, l'ajouter par une méthode par défaut à `SearchStrategy` et à `CandidateEnricher` à la place du `Consumer<String>`, et adapter `SearchService` et `GitRecencyCandidateEnricher` ; couvre `lexical-text-analysis › Le repli à un terme est expliqué` ; vérifier : `TEST(SearchServiceExplanationReasonTest,GitRecencyCandidateEnricherTest,CoreArchitectureTest)`
- [x] 3.2 Retirer `SearchSignals.LEXICAL_FALLBACK` et sa lecture dans `DeterministicContextRanker` ; `LuceneFileSearchStrategy` donne la raison au candidat ; tester le repli à côté d'un symbole, avec des scores et composantes égaux à ceux d'avant ; déplacer la preuve de `SemanticHybridContextRankerTest#theLexicalFallbackStaysExplainedAfterTheFusion` ; couvre la même exigence ; vérifier : `TEST(SearchServiceIntegrationTest,DeterministicContextRankerGitTest,DeterministicContextRankerValidationTest,SemanticHybridContextRankerTest)` et `git grep LEXICAL_FALLBACK core/src` ne montre que le texte de la raison
- [x] 3.3 Dans `core/src/main/java/com/nexus/search/semantic/SemanticSearchStrategy.java`, donner une raison en français pour un index incompatible, un index illisible et un fournisseur indisponible ; tester aussi le signal disponible et la recherche sans `explain` ; couvre `semantic-embedding-indexing › Une recherche privée du signal sémantique le dit dans son explication` ; vérifier : `TEST(SemanticSearchStrategyTest,SearchServiceIntegrationTest)`
- [x] 3.4 Journaliser `code=semantic_index_incompatible` une fois par projet et par génération, sans chemin ni requête ; couvre `operational-logging › Un index sémantique incompatible est journalisé une fois par génération` ; vérifier : `TEST(SemanticSearchStrategyTest)`
- [x] 3.5 Vérifier les trois surfaces : mêmes champs JSON avant et après, raisons identiques en CLI, REST et MCP ; couvre les exigences du groupe ; vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true`

- [x] 3.6 Ajouter à BE-0071 une section datée `### Écarts constatés` : les raisons de score viennent du ranker, celles d'un repli ou d'un signal absent viennent du canal d'explication ; la section « Decision » ne change pas ; vérifier : `archgate check --base HEAD`
- [x] 3.7 Mesurer le corpus de référence avant et après (`RepositoryReferenceCorpusTest`, `-Dnexus.search.quality=true`) ; vérifier : aucune famille en baisse

## 4. Documentation durable

- [x] 4.1 `docs/developer/semantic-search.md`, section `## OpenSpec semantic-embedding-indexing` : trois exigences, séquence, table des cas, diagnostic de borne limité aux fichiers vectorisés ; vérifier : `node scripts/openspec/check-mermaid.mjs`
- [x] 4.2 `docs/developer/context-building.md` (délai et `elapsedMillis`), `docs/developer/search-ranking.md` (canal d'explication, fin de `SearchSignals.LEXICAL_FALLBACK`), `docs/developer/reproduce-and-debug.md` (nouveau code de journal) ; vérifier : `git grep -n "SearchSignals.LEXICAL_FALLBACK" docs/developer` ne renvoie rien
- [x] 4.3 `docs/developer/openspec-traceability.md` : une ligne par scénario ajouté, avec le test réel ; vérifier : `python scripts/release/openspec_doc_contracts.py`

## 5. Validation finale

- [x] 5.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés
- [x] 5.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [x] 5.3 `bash .claude/scripts/contracts.sh`
- [x] 5.4 `archgate check --base HEAD`

## 6. Suites de la relecture

- [x] 6.1 `context-file-fragments › Le délai de matérialisation ne compte pas la recherche` : en contexte fédéré avec `explain=true`, rendre dans `excluded` les diagnostics de lecture de chaque projet, bornés ; vérifier : `TEST(FederatedContextServiceTest)`
- [x] 6.2 `semantic-embedding-indexing › Un index sémantique qui ne décrit pas l'état canonique précédent est reconstruit` : isoler la dimension dans le test ; documenter le modèle remplacé sous le même nom et l'incrément de `CONTENT_PROFILE_VERSION` ; vérifier : `TEST(SemanticIndexProvenanceIntegrationTest)`
- [x] 6.3 Tester que les deux projections communes à CLI, REST et MCP rendent les raisons sans les changer ; vérifier : `TEST(PublicOutputProjectionTest)`
- [x] 6.4 Accorder design.md aux tests livrés et recalculer les références `fichier:ligne` ; vérifier : `bash .claude/scripts/contracts.sh`
