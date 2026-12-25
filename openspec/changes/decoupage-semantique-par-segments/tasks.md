# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : `fenetres-de-contexte-par-pertinence` est fusionné (même capacité `context-file-fragments`).

## 1. Décisions préalables (mainteneur)

- [ ] 1.1 Relever la distribution du nombre de segments par fichier sur le dépôt de référence (fenêtre de 12 000 caractères) et faire fixer la borne `S` par défaut et son plafond dur. Couvre `semantic-embedding-indexing › Le nombre de segments d'un fichier est borné`. Vérifier : distribution et décision consignées dans `design.md` (Performance et mesure), la `[Question]` de `proposal.md` retirée.
- [ ] 1.2 Refaire le relevé du volume du corpus `full` sans plafond par fichier, par une méthode de `RealSemanticBenchmarkCorpus` et non par un script ponctuel, et faire décider son traitement (exclusions réexaminées, plafond relevé sur mesure de débit, ou autre) selon BE-0091. Vérifier : relevé et décision consignés ; ADR rédigé et accepté si le plafond ou la borne de 180 minutes changent (`archgate check --base HEAD`). Cette tâche bloque le groupe 3.
- [ ] 1.3 Faire trancher la taille de fenêtre de ce change (proposition : inchangée, 12 000). Vérifier : décision consignée, la `[Question]` retirée.

## 2. Découpage

- [ ] 2.1 Relire les composantes réelles de `SemanticSearchHit` et de `SearchCandidate`, recenser leurs constructeurs par `git grep -n "new SemanticSearchHit(\|new SearchCandidate(\|new SemanticVectorDocument(" -- core adapters` (tests compris) et corriger le diagramme de domaine du design si besoin. Vérifier : liste des sites d'appel consignée dans la PR ; `design.md` à jour.
- [ ] 2.2 Écrire `DocumentSegmenterTest` : document court, document long sans structure (plages contiguës, sans trou), fichier à symboles, Markdown (titres hors bloc de code clôturé), unité plus longue que la fenêtre, ligne plus longue que la fenêtre, caractère hors du plan multilingue de base à la coupure, déterminisme (deux appels, mêmes segments). Couvre `semantic-embedding-indexing › Un document plus long que la fenêtre d'embedding est découpé en segments` et `› Les frontières des segments suivent la structure du document`. Vérifier : `TEST(DocumentSegmenterTest)` échoue tant que la classe n'existe pas.
- [ ] 2.3 Écrire `DocumentSegmenter` dans `com.nexus.search.semantic` et l'appeler dans `SemanticIndexingService.vectorize`, après la redaction ; en-tête par segment, extrait par segment. Couvre les deux mêmes exigences. Vérifier : `TEST(DocumentSegmenterTest,SemanticIndexingServiceTest,ProjectIndexingSemanticRetryTest,CoreArchitectureTest)`.
- [ ] 2.4 Appliquer la borne `S` avec son diagnostic et écrire les tests « À la borne » et « Au-delà de la borne » (borne réduite injectée ; le document reste entier dans l'index lexical). Couvre `› Le nombre de segments d'un fichier est borné`. Vérifier : `TEST(DocumentSegmenterTest,SemanticIndexingServiceTest)`.
- [ ] 2.5 Passer le profil à `content-v13` et vérifier la reconstruction : un index au profil précédent est incompatible, ne rend aucun candidat sémantique, puis est reconstruit à l'indexation suivante. Vérifier : `TEST(SemanticIndexProvenance*Test,LuceneSemanticSearchIndexTest,ProjectIndexingPublicationTest)` ; relever par `git grep -n "content-v12"` chaque mention du profil dans le code, les tests, la documentation et les contrats, et les mettre à jour.

## 3. Index vectoriel et recherche

- [ ] 3.1 Écrire dans `LuceneSemanticSearchIndexTest` : « Deux segments du même fichier parmi les plus proches », « Nombre de fichiers rendus », et la mise à jour d'un fichier qui passe de trois segments à un (aucun segment orphelin : le nombre de documents du chemin vaut 1 après la mise à jour). Couvre `semantic-embedding-indexing › Un fichier figure au plus une fois dans les résultats sémantiques`. Vérifier : `TEST(LuceneSemanticSearchIndexTest)` échoue sur le code actuel pour les deux premiers cas.
- [ ] 3.2 Écrire un document Lucene par segment, sur-récupérer et regrouper par fichier dans `LuceneSemanticSearchIndex` et `PersistentLuceneSemanticSearchIndex` ; porter la plage jusqu'à `SemanticSearchHit` puis au candidat. Couvre la même exigence. Vérifier : `TEST(LuceneSemanticSearchIndexTest,SemanticSearchStrategyTest,SemanticHybridContextRankerTest,SemanticSearchBenchmarkTest)`.
- [ ] 3.3 Écrire le test « Contenu en fin de fichier retrouvé » avec un fournisseur d'embeddings de test déterministe. Couvre `› Un document plus long que la fenêtre d'embedding est découpé en segments`. Vérifier : `TEST(SemanticSearchStrategyTest)` ; assertion positive : le même test, avec un document court, rend la plage 1 à la dernière ligne.

## 4. Fragment de contexte

- [ ] 4.1 Ajouter à `ContextFragmentFactoryFileWindowsTest` les scénarios « Candidat sémantique sans terme présent » et « Candidat sémantique avec terme présent ». Couvre `context-file-fragments › Sans correspondance, les quarante premières lignes sont servies`. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` échoue sur le code actuel pour le premier cas.
- [ ] 4.2 Utiliser la plage du segment dans `ContextFragmentFactory.queryRanges` quand aucune ligne ne correspond ; le scénario « Aucun terme présent » garde son résultat. Couvre la même exigence. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest,ContextFragmentFactoryRangeValidationTest)` ; les attentes des tests existants ne sont pas modifiées (`git diff` du fichier ne montre que des ajouts).

## 5. Mesure et non-régression

- [ ] 5.1 Exécuter la qualification sémantique réelle sur la PR (corpus réduit) puis, après fusion, sur `main` (corpus `full` selon la décision 1.2). Vérifier : workflow « Semantic Search Real Qualification » vert, seuils inchangés, durée et rapport consignés.
- [ ] 5.2 Sur une branche de mesure, comparer la fenêtre de 12 000 caractères à une fenêtre plus petite sur le corpus réduit (qualité et durée). Aucune exigence couverte : réponse à la `[Question]` de `proposal.md`. Vérifier : tableau consigné dans `design.md` ; décision du mainteneur.
- [ ] 5.3 Exécuter les tests des adaptateurs. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true` vert, décomptes consignés.

## 6. Documentation durable

- [ ] 6.1 Mettre à jour `docs/developer/semantic-search.md` : section `## OpenSpec semantic-embedding-indexing` (comportement vérifié, vues de composants, de séquence, de domaine et d'activité), profil `content-v13`, coût, borne. Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [ ] 6.2 Mettre à jour `docs/developer/context-building.md` (section `## OpenSpec context-file-fragments`), `docs/developer/current-limitations.md`, `README.md` et `docs/architecture/overview.md` (profil), la note de version et `docs/user/` (reconstruction de l'index sémantique). Vérifier : `bash .claude/scripts/contracts.sh` ; `git grep -n "content-v12" -- README.md docs` ne renvoie plus que les relevés datés et l'historique.
- [ ] 6.3 Mettre à jour `docs/developer/openspec-traceability.md` avec les exigences ajoutées et modifiée et leurs tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 7. Validation complète

- [ ] 7.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 7.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
