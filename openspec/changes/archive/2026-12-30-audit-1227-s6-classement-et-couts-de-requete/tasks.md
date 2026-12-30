# Tasks

`TEST(<classes>)` désigne `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Fichiers de test (AUD-QUA-05)

- [x] 1.1 Créer la table de règles par langage dans `core/src/main/java/com/nexus/index/scan/` et l'appeler depuis `ProjectScanner.isTestFile` à la place des `endsWith` ; tester chaque ligne de la table, les noms proches et un fichier Go ; couvre `universal-text-indexing › Un fichier de test est reconnu par son nom selon son langage` ; vérifier : `TEST(ProjectScannerTest)` vert, cas existants compris
- [x] 1.2 Tester un projet dont un fichier inchangé est enregistré en SOURCE : fraîcheur signalée, puis catégorie corrigée par l'indexation incrémentale, autres fichiers non réécrits ; couvre le scénario « Projet indexé avant la règle » ; vérifier : `TEST(ProjectIndexingServiceTest)` vert

## 2. Mot « comment » (AUD-QUA-06)

- [x] 2.1 Séparer la liste française dans `core/src/main/java/com/nexus/search/QueryStopWords.java` et appliquer la règle de « comment » dans `retainedTerms` ; tester l'anglais, le français, `comment` seul et `COMMENT` ; couvre `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu` ; vérifier : `TEST(QueryStopWordsTest)` vert
- [x] 2.2 Ajouter les deux scénarios « Comment » à `ContextFragmentFactoryFileWindowsTest` ; couvre la même exigence ; vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` vert sans changement des cas existants

## 3. Usages d'un symbole court (AUD-PRF-05, issue #216)

- [x] 3.1 Remplacer `searchRelationsWithLike` dans `core/src/main/java/com/nexus/persistence/sqlite/SqliteRelationQueries.java` par la recherche par nom exact, avec le choix d'index de `SqliteSymbolSearch` ; tester nom exact, homonymes, 2 et 3 points de code, caractère hors plan de base, limite, projet voisin et nom absent ; couvre `symbol-search-scoping › Les usages d'un symbole de moins de trois caractères se cherchent par nom exact` ; vérifier : `TEST(SqliteIndexedSubstringSearchTest)` vert
- [x] 3.2 Contrôler le plan pour l'index de nom global et l'index par fichier : `SEARCH` sur `symbols` et sur les deux index de relations, aucun `SCAN` de ces tables ; couvre le scénario « Plan de requête » ; vérifier : le test échoue si `CROSS JOIN` est retiré ou si l'index est renommé
- [x] 3.3 Vérifier sur les fixtures JavaParser, JDT LS, SCIP et MINOS qu'une relation vers un symbole court est trouvée ; couvre le scénario « Nom exact » ; vérifier : un cas vert par fournisseur
- [x] 3.4 Ajouter à `ScaleRegressionBenchmarkTest` un symbole de deux caractères, cible de relations, et les mesures `relationShort` et `relationShortMissing`, sans modifier les mesures existantes ; relire dans `docs/developer/scale-regression-benchmark.md` si la version du protocole doit changer ; couvre `› La recherche courte d'usages est mesurée sous budget` ; vérifier : rapport `full` complet aux quatre paliers
- [x] 3.5 Fixer les budgets sur ces mesures dans `scripts/verify-scale-budgets.py`, avec leur source, et tester l'absence, la borne et le dépassement dans `scripts/tests/test_scale_budgets.py` ; couvre la même exigence ; vérifier : ces tests sont verts et aucun budget existant ne change

- [x] 3.6 Renommer `twoCharacterQueriesKeepCompatibilityFallback`, dont le nom décrit l'ancien repli ; vérifier : `TEST(SqliteIndexedSubstringSearchTest)` vert

## 4. Coût de la redaction d'un contexte (AUD-PRF-04)

- [x] 4.1 Écrire le benchmark dans `core/src/test/java/com/nexus/benchmark/`, activé par propriété comme les autres : corpus et requêtes fixes, processus durable, premier et second passage, part de la redaction ; aucun point de mesure ne reste dans le code de production ; couvre `query-path-performance › Le coût de la redaction d'un contexte est mesuré` ; vérifier : rapport produit, contextes identiques avec et sans mesure
- [x] 4.2 Lancer le benchmark sur ce dépôt ; vérifier : mesures, dispersion et résultat de la règle de décision consignés dans `design.md`
- [x] 4.3 Consigner dans `design.md` et la page durable si la règle recommande un cache ; aucun cache n'est écrit dans ce change ; vérifier : `openspec validate audit-1227-s6-classement-et-couts-de-requete --strict`

- [x] 4.4 Donner au benchmark opt-in son lanceur : workflow, ligne du contrat de `scripts/release/test-final-audit-contracts.sh`, ligne de `docs/developer/ci-and-supply-chain.md` (exigence de `test-suite-reliability`) ; vérifier : `bash .claude/scripts/contracts.sh`

## 5. Chemins d'échec non testés (AUD-TST-07)

- [x] 5.1 Tester `ContextBudgetAllocator` avec un budget entièrement pris par les instructions, un contexte Git sans budget, `explain` actif et inactif, et un secret trop long ; vérifier : `TEST(ContextBudgetAllocatorTest)`, classe à créer, vert ; les lignes 104 à 126 sont couvertes dans le rapport JaCoCo
- [x] 5.2 Tester `IndexPublication.close` avec un échec lexical, un échec sémantique, les deux, et une `RuntimeException` ; vérifier que la session canonique est fermée dans tous les cas et que la seconde erreur est jointe à la première ; vérifier : `TEST(IndexPublicationTest)`, classe à créer, vert ; les lignes 74 à 96 sont couvertes
- [x] 5.3 Vérifier que ces tests n'ont demandé aucun changement de production ; vérifier : `git diff --stat` ne montre ni `ContextBudgetAllocator.java` ni `IndexPublication.java`

## 6. Documentation durable

- [x] 6.1 Mettre à jour `docs/developer/large-scale-search.md` (limite de `find_usages`, séquence, écarts), `docs/developer/search-ranking.md` et `docs/developer/scale-regression-benchmark.md` ; vérifier : `git grep -n "garde son propre chemin\|garde une recherche .LIKE. par sous-chaîne" -- docs/developer` ne rend rien
- [x] 6.2 Mettre à jour `docs/developer/context-building.md` (mots vides) et la section `universal-text-indexing` (règle de nom des tests) ; vérifier : `bash .claude/scripts/contracts.sh`
- [x] 6.3 Retirer de `docs/project/governance/ROADMAP.md` la ligne « Recherche rapide d'un morceau de mot » et ajouter le résultat à la partie « Livré » ; mettre à jour le risque « Scale SQLite lexical » de `docs/architecture/risks/register.md` ; vérifier : `git grep -n "issue #216" -- docs/project/governance` ne rend rien
- [x] 6.4 Ajouter à `docs/developer/openspec-traceability.md` une ligne par scénario des quatre deltas, lors de la synchronisation des specs ; vérifier : `bash scripts/release/test-openspec-doc-contracts.sh`

## 7. Validation complète

- [x] 7.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés ; relevé du 30/12/2026 : `-pl core -am verify` sous Windows, 3311 tests, 0 échec, 33 ignorés ; suite `core` en conteneur Linux, 3311 tests, 0 échec, 41 ignorés
- [x] 7.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [x] 7.6 Mesurer le corpus de référence avant et après (`RepositoryReferenceCorpusTest`, `-Dnexus.search.quality=true`) ; vérifier : aucune famille en baisse ; relevé du 30/12/2026, valeurs égales avant (`b7b70eca`) et après, rappel, MRR et nDCG à 10 : `identifiant-exact` 1,000000 / 0,900000 / 0,926186 ; `langage-naturel-anglais` 0,300000 / 0,527778 / 0,295367 ; `langage-naturel-francais` 0,598810 / 0,653333 / 0,507159 ; `fichier-hors-java-et-markdown` 0,700000 / 0,533333 / 0,563907 ; `contenu-au-dela-de-la-fenetre` 0,608333 / 0,338056 / 0,332284 ; `ensemble` 0,641429 / 0,590500 / 0,524981
- [x] 7.3 `bash .claude/scripts/contracts.sh` ; vérifier : code 0
- [x] 7.4 `archgate check --base HEAD` ; vérifier : aucune violation

## Workflow follow-up

- Mainteneur : fermer l'issue #216 après la fusion, avec le lien du benchmark 1M.
- Synchroniser les specs puis archiver le changement, sur demande explicite du mainteneur.
