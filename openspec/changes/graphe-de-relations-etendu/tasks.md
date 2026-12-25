# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : `corpus-de-reference-qualite-recherche` est fusionné.

## 1. Décisions préalables

- [ ] 1.1 Écrire les requêtes structurelles sortante et entrante sur une base de test peuplée (relations de plusieurs projets, plusieurs genres) et relever leur `EXPLAIN QUERY PLAN`. Si un parcours complet de `symbol_relations` subsiste, concevoir l'index et fixer le numéro de migration (`ls core/src/main/resources/db/migration | sort | tail -1` sur `main` à jour). Couvre `structural-relation-graph › Le voisinage structurel est lu par index, sans parcours complet`. Vérifier : plans et décision consignés dans `design.md` (Persistance et intégrité), la `[Question]` de `proposal.md` retirée.
- [ ] 1.2 Faire confirmer par le mainteneur la liste fermée des genres du graphe (`IMPORTS`, `EXTENDS`, `IMPLEMENTS`, `CALLS`). Couvre `› Les autres genres de relation ne créent pas d'arête`. Vérifier : décision consignée dans `design.md` (Décisions), la `[Question]` retirée.
- [ ] 1.3 Rédiger l'ADR `BE-0098` (skill `nexus-adr`) et le faire accepter. Vérifier : `archgate check --base HEAD` ; statut « acceptée » daté avant le groupe 3.

## 2. Héritage par l'analyseur Java embarqué

- [ ] 2.1 Ajouter à `core/src/test/java/com/nexus/index/java/JavaParserLanguageAnalyzerTest.java` les scénarios « Import explicite », « Même package », « Import à la demande » et « Borne de relations par fichier », plus : nom qualifié en toutes lettres, interface qui étend deux interfaces, record et énumération qui implémentent une interface, type générique (`extends Base<T>` rend `Base`). Couvre `structural-relation-graph › L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté`. Vérifier : `TEST(JavaParserLanguageAnalyzerTest)` échoue sur le code actuel pour les cas d'héritage.
- [ ] 2.2 Émettre les relations `EXTENDS` et `IMPLEMENTS` dans `JavaParserLanguageAnalyzer` selon les trois règles du design ; compter imports et supertypes ensemble sous la borne par fichier. Couvre la même exigence. Vérifier : `TEST(JavaParserLanguageAnalyzerTest,JavaParserSymbolRangeValidationTest,MultiLanguageIndexingIntegrationTest)`.
- [ ] 2.3 Vérifier que les relations nouvelles n'altèrent pas les consommateurs existants : `find_usages` les rend, l'import SCIP et JDT ne produit pas de doublon quand un fournisseur émet la même relation (clé de déduplication relue dans `IndexWriteSession`). Vérifier : test ajouté, nom consigné ici ; `TEST(SqliteIndexRepository*Test,ExternalCodeIntelligence*Test)`.

## 3. Voisinage structurel

- [ ] 3.1 Ajouter à `core/src/test/java/com/nexus/persistence/sqlite/SqliteGraphNeighborhoodProjectionTest.java` les dix scénarios des quatre exigences de voisinage (implémentation dans les deux sens, appel, relation interne, superclasse externe, relations externes avant une relation résolue, référence simple, borne `M` et `M + 1`, déterminisme), avec pour chaque assertion d'absence une assertion positive sur une arête voisine. Couvre les exigences « relie deux fichiers », « non résolue », « autres genres » et « borne commune ». Vérifier : `TEST(SqliteGraphNeighborhoodProjectionTest)` échoue sur le code actuel pour les cas structurels seulement.
- [ ] 3.2 Ajouter les requêtes structurelles à `SqliteGraphQueries` (porteur par `file_id`, cible par propriétaire du symbole, pagination par clé, reste de la borne) sans modifier `OUTGOING_GRAPH_SQL` ni `INCOMING_GRAPH_SQL`. Couvre les mêmes exigences. Vérifier : `TEST(SqliteGraphNeighborhoodProjectionTest,GraphNeighborhoodProjectionTest)` ; `git diff` ne modifie pas le texte des deux requêtes existantes.
- [ ] 3.3 Ajouter les plans des nouvelles requêtes à `SqliteGraphQueryPlanTest` et, si la tâche 1.1 l'a décidé, la migration d'index avec son test de mise à niveau. Couvre `› Le voisinage structurel est lu par index, sans parcours complet`. Vérifier : `TEST(SqliteGraphQueryPlanTest,SchemaMigrator*Test)`.
- [ ] 3.4 Écrire un test d'intégration de recherche : projet de fixture où `StripeGateway` implémente `PaymentGateway` sans l'importer ; la recherche d'un terme propre à l'interface donne un signal de graphe à l'implémentation, visible dans les composantes de score avec `explain=true`. Couvre `› Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers`. Vérifier : `TEST(SearchServiceIntegrationTest)` ou le test ajouté, nom consigné ici.

## 4. Mesure et non-régression

- [ ] 4.1 Exécuter le corpus de référence avant et après, sur le même poste. Vérifier : rapport joint à la PR ; aucune valeur sous la référence d'avant ; référence relevée dans ce change si des valeurs montent.
- [ ] 4.2 Exécuter le « Scale Benchmark », volet graphe, avant et après en mesures alternées sur le même runner. Vérifier : `python scripts/verify-scale-budgets.py` vert sans budget modifié, valeurs consignées dans `design.md` (Performance et mesure), la `[Question]` retirée.
- [ ] 4.3 Exécuter les tests existants du classement et des adaptateurs. Vérifier : `TEST(GoldenSearchCorpusTest,FederatedGoldenSearchCorpusTest)` et `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true` verts, décomptes consignés.

## 5. Documentation durable

- [ ] 5.1 Mettre à jour `docs/developer/search-ranking.md` : section « Graphe d'imports projeté à la demande » (titre et contenu étendus aux relations structurelles) et section `## OpenSpec structural-relation-graph` avec les vues de composants, de séquence et de persistance. Vérifier : `bash .claude/scripts/contracts.sh` (dont le contrat qui refuse « ProjectGraph cache ») et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [ ] 5.2 Reporter la vue d'activité dans `docs/developer/code-intelligence.md`, mettre à jour arc42 §5.4 si une migration est ajoutée, `docs/developer/current-limitations.md` et la note de version (reconstruction conseillée). Vérifier : `bash .claude/scripts/contracts.sh`, `archgate check --base HEAD`.
- [ ] 5.3 Mettre à jour `docs/developer/openspec-traceability.md` avec les six exigences et leurs tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 6. Validation complète

- [ ] 6.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 6.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
