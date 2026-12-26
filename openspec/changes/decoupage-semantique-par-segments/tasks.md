# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : `fenetres-de-contexte-par-pertinence` (même capacité `context-file-fragments`), `redaction-formats-de-configuration` et `indexation-universelle-des-fichiers-texte` sont fusionnés.

## 1. Décisions préalables (mainteneur)

- [x] 1.1 Relever la distribution du nombre de segments par fichier et fixer la borne `S` (32 par défaut, plafond 256). Couvre `semantic-embedding-indexing › Le nombre de segments d'un fichier est borné`. Preuve : décision du mainteneur du 25/12/2026, `design.md` (Performance et mesure).
- [x] 1.2 Appliquer BE-0097 au découpage : la qualification en CI embarque un segment par fichier ; le banc accepte un nombre de segments par propriété système pour la mesure sur le poste. Vérifier : `TEST(RealSemanticBenchmarkCorpusTest)`, volume `full` sous `FULL_EMBEDDING_CHARS_BUDGET` sans le modifier. Preuve : propriété `nexus.semantic.realBenchmark.segments`, 1 par défaut ; `RealSemanticBenchmarkCorpusTest` vert (15), corpus `full` à 2 893 904 caractères, plafond 2 900 000 inchangé.
- [x] 1.3 Arrêter la taille de fenêtre : inchangée, 12 000 caractères. Preuve : décision du mainteneur du 25/12/2026.

## 2. Découpage

- [x] 2.1 Relire les composantes réelles de `SemanticSearchHit` et de `SearchCandidate`, recenser leurs constructeurs par `git grep -n "new SemanticSearchHit(\|new SearchCandidate(\|new SemanticVectorDocument(" -- core adapters` (tests compris) et corriger le diagramme de domaine du design si besoin. Vérifier : liste des sites d'appel consignée dans la PR ; `design.md` à jour. Preuve : sites d'appel et diagramme de domaine dans `design.md`.
- [x] 2.2 Écrire `DocumentSegmenterTest` : document court, document long sans structure (plages contiguës, sans trou), fichier à symboles, Markdown (titres hors bloc de code clôturé), unité plus longue que la fenêtre, ligne plus longue que la fenêtre, caractère hors du plan multilingue de base à la coupure, déterminisme (deux appels, mêmes segments). Couvre `semantic-embedding-indexing › Un document plus long que la fenêtre d'embedding est découpé en segments` et `› Les frontières des segments suivent la structure du document`. Vérifier : `TEST(DocumentSegmenterTest)` échoue tant que la classe n'existe pas. Preuve : `DocumentSegmenterTest`, 32 cas, dont les entrées hostiles ; la première exécution a révélé un coût quadratique sur 8 Mio de lignes vides, corrigé dans `MarkdownHeadings`.
- [x] 2.3 Écrire `DocumentSegmenter` dans `com.nexus.search.semantic` et l'appeler dans `SemanticIndexingService.vectorize`, après la redaction ; en-tête par segment, extrait par segment. Couvre les deux mêmes exigences. Vérifier : `TEST(DocumentSegmenterTest,SemanticIndexingServiceTest,ProjectIndexingSemanticRetryTest,CoreArchitectureTest)`. Preuve : `DocumentSegmenterTest`, `SemanticIndexingServiceTest`, `ProjectIndexingSemanticRetryTest` et `CoreArchitectureTest` verts.
- [x] 2.4 Appliquer la borne `S` avec son diagnostic et écrire les tests « À la borne » et « Au-delà de la borne » (borne réduite injectée ; le document reste entier dans l'index lexical). Couvre `› Le nombre de segments d'un fichier est borné`. Vérifier : `TEST(DocumentSegmenterTest,SemanticIndexingServiceTest)`. Preuve : `#theSegmentLimitIsExactAndCountsTheLinesLeftOut`, `#theSegmentLimitIsReportedOnlyWhenItLeavesLinesOut`, `SemanticSegmentationIntegrationTest#theSegmentLimitIsReportedAndTheLexicalIndexKeepsTheWholeFile`.
- [x] 2.5 Passer le profil à `content-v14` et vérifier la reconstruction : un index au profil précédent est incompatible, ne rend aucun candidat sémantique, puis est reconstruit à l'indexation suivante. Vérifier : `TEST(SemanticIndexProvenance*Test,LuceneSemanticSearchIndexTest,ProjectIndexingPublicationTest)` ; relever par `git grep -n "content-v13"` chaque mention du profil dans le code, les tests, la documentation et les contrats, et les mettre à jour. Preuve : tests de provenance verts ; `SemanticSegmentationIntegrationTest#anotherSegmentLimitRebuildsTheSemanticIndex` ; mentions courantes du profil à jour.

## 3. Index vectoriel et recherche

- [x] 3.1 Écrire dans `LuceneSemanticSearchIndexTest` : « Deux segments du même fichier parmi les plus proches », « Nombre de fichiers rendus », et la mise à jour d'un fichier qui passe de trois segments à un (aucun segment orphelin : le nombre de documents du chemin vaut 1 après la mise à jour). Couvre `semantic-embedding-indexing › Un fichier figure au plus une fois dans les résultats sémantiques`. Vérifier : `TEST(LuceneSemanticSearchIndexTest)` échoue sur le code actuel pour les deux premiers cas. Preuve : les nouveaux tests ne compilent pas sur l'ancien code (records sans plage) ; avec une seule requête et sans suppression par chemin, `theLimitCountsFilesNotSegments`, `filesWithTheMaximumNumberOfCloseSegmentsDoNotHideTheOthers` et `anUpdateReplacesEverySegmentOfTheFile` échouent.
- [x] 3.2 Écrire un document Lucene par segment, sur-récupérer et regrouper par fichier dans `LuceneSemanticSearchIndex` et `PersistentLuceneSemanticSearchIndex` ; porter la plage jusqu'à `SemanticSearchHit` puis au candidat. Couvre la même exigence. Vérifier : `TEST(LuceneSemanticSearchIndexTest,SemanticSearchStrategyTest,SemanticHybridContextRankerTest,SemanticSearchBenchmarkTest)`. Preuve : tests cités verts ; `PersistentLuceneSemanticSearchIndex` délègue à `LuceneSemanticSearchIndex.search`. `SemanticSearchBenchmarkTest` reste sauté hors de son workflow.
- [x] 3.3 Écrire le test « Contenu en fin de fichier retrouvé » avec un fournisseur d'embeddings de test déterministe. Couvre `› Un document plus long que la fenêtre d'embedding est découpé en segments`. Vérifier : `TEST(SemanticSearchStrategyTest)` ; assertion positive : le même test, avec un document court, rend la plage 1 à la dernière ligne. Preuve : `SemanticSearchStrategyTest#aSubjectAtTheEndOfALongDocumentIsFoundWithTheRangeOfItsSegment`.

## 4. Fragment de contexte

- [x] 4.1 Ajouter à `ContextFragmentFactoryFileWindowsTest` les scénarios « Candidat sémantique sans terme présent » et « Candidat sémantique avec terme présent ». Couvre `context-file-fragments › Sans correspondance, les quarante premières lignes sont servies`. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` échoue sur le code actuel pour le premier cas. Preuve : quand la plage est ignorée, `withoutAnyMatchTheRangeOfTheSemanticSegmentIsServed` échoue (`expected: <2400> but was: <1>`).
- [x] 4.2 Utiliser la plage du segment dans `ContextFragmentFactory.queryRanges` quand aucune ligne ne correspond ; le scénario « Aucun terme présent » garde son résultat. Couvre la même exigence. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest,ContextFragmentFactoryRangeValidationTest)` ; les attentes des tests existants ne sont pas modifiées (`git diff` du fichier ne montre que des ajouts). Preuve : 35 tests verts, `git diff` du fichier de test sans suppression.

## 5. Mesure et non-régression

- [x] 5.1 Exécuter sur le poste la qualification réelle du corpus `pr` (Ollama local, `qwen3-embedding:0.6b`), avec un segment par fichier puis avec tous les segments. Vérifier : métriques et durées consignées dans `design.md` ; aucune métrique sous son seuil, seuils inchangés. Preuve : tableaux de `design.md`, aucune métrique sous son seuil.
- [x] 5.2 Mesurer de même une fenêtre de 6 000 caractères, sans modifier la valeur livrée. Aucune exigence couverte. Vérifier : tableau consigné dans `design.md`, rendu au mainteneur. Preuve : tableau de `design.md`, cas (d).
- [x] 5.3 Exécuter les tests des adaptateurs. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true` vert, décomptes consignés. Preuve : `./mvnw -B -ntp clean verify` joue les mêmes modules : `rest-quarkus`, `mcp-java` et `assistant-clients`, 244 tests, 0 échec, 0 saut.

## 6. Documentation durable

- [x] 6.1 Mettre à jour `docs/developer/semantic-search.md` : section `## OpenSpec semantic-embedding-indexing` (comportement vérifié, vues de composants, de séquence, de domaine et d'activité), profil `content-v14`, coût, borne. Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`). Preuve : contrats verts (4), 23 diagrammes valides.
- [x] 6.2 Mettre à jour `docs/developer/context-building.md` (section `## OpenSpec context-file-fragments`), `docs/developer/current-limitations.md`, `README.md` et `docs/architecture/overview.md` (profil), la note de version et `docs/user/` (reconstruction de l'index sémantique). Vérifier : `bash .claude/scripts/contracts.sh` ; `git grep -n "content-v13" -- README.md docs` ne renvoie plus que les relevés datés et l'historique. Preuve : contrats verts (4) ; `content-v13` n'apparaît plus dans `README.md` ni `docs`, hors relevés datés. Note de version : `release-and-recovery.md`, « Mise à niveau du profil sémantique `content-v14` ».
- [ ] 6.3 Mettre à jour `docs/developer/openspec-traceability.md` avec les exigences ajoutées et modifiée et leurs tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 7. Validation complète

- [ ] 7.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 7.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
