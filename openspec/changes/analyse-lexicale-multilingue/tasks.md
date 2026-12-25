# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : le change `corpus-de-reference-qualite-recherche` est fusionné.

## 1. Version d'analyse et invalidation

- [x] 1.1 Relire le dernier numéro de migration sur `main` à jour et fixer celui de ce change. Vérifier : `ls core/src/main/resources/db/migration | sort | tail -1` consigné dans `design.md` (Persistance et intégrité). Preuve : `V025__invalidate_concatenation_and_call_form_indexes.sql` avant le change, consigné dans `design.md` ; numéro retenu `V026`.
- [x] 1.2 Ajouter la migration d'invalidation (commentaire SQL en français, forme de `V025`), l'enregistrer dans `SchemaMigrator.java` et écrire son test de mise à niveau : base à la migration précédente avec un projet `READY`, puis projet `NOT_INDEXED`, génération incrémentée, fichiers et symboles conservés ; une recherche sur ce projet lève `ProjectNotReadyException` ; une indexation le rend `READY`. Skill `nexus-schema-migration`, DATA-0020. Couvre `lexical-text-analysis › Un projet indexé avec une autre version d'analyse n'est pas servi` (« Projet indexé avant la mise à jour », « Réindexation après la mise à jour »). Vérifier : `TEST(SchemaMigrator*Test)` ; ajuster les tests qui comptent les migrations. Preuve : `SchemaMigratorLexicalAnalysisUpgradeTest` et les autres `SchemaMigrator*Test` verts dans la suite du cœur (1 724 tests, 28 sautés, 0 échec) ; comptages ajustés.
- [x] 1.3 Écrire la version d'analyse dans les données de commit Lucene et l'exiger dans `isPresent` ; tests « Index restauré d'une autre version » (index sans la clé, indexation incrémentale, reconstruction complète constatée par `fullSearchRebuild`) et « Index à la version courante » (aucun document réécrit). Couvre la même exigence. Vérifier : `TEST(LuceneSearchIndexTest,LuceneSearchIndexSessionTest,ProjectIndexingPublicationTest)`. Preuve : `ProjectIndexingPublicationTest#anIndexRestoredWithoutAnalysisVersionIsRebuiltByAnIncrementalIndexing` et `#anIndexAtTheCurrentAnalysisVersionIsNotRewrittenWithoutChange` verts, même suite.

## 2. Pliage des signes diacritiques

- [x] 2.1 Écrire `DiacriticFoldingFilterTest` : `rédaction` → `redaction`, `ÉTÉ` après minuscules → `ete`, jeton ASCII inchangé, `cœur` inchangé, caractère hors BMP conservé, positions et offsets conservés. Couvre `lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes`. Vérifier : `TEST(DiacriticFoldingFilterTest)` échoue tant que le filtre n'existe pas. Preuve : sur un squelette sans pliage ni repli, 62 tests ciblés, 21 échecs et 1 erreur ; verts après 2.2.
- [x] 2.2 Écrire `DiacriticFoldingFilter` et `NexusTextAnalyzer` dans `com.nexus.search.lucene`, et remplacer les deux `new StandardAnalyzer()` de `LuceneSearchIndex` (`:184`, `:373`). Couvre la même exigence. Vérifier : `TEST(DiacriticFoldingFilterTest,CoreArchitectureTest)` ; `git grep -n "new StandardAnalyzer" core/src/main` ne renvoie plus rien, et `git grep -n "NexusTextAnalyzer" core/src/main` renvoie au moins deux usages. Preuve : première recherche vide, seconde : `LuceneSearchIndex` à l'écriture et à la requête ; `CoreArchitectureTest` 39 tests, 0 échec. Lignes `:190` et `:379` au point de départ.
- [x] 2.3 Ajouter à `LuceneSearchIndexTest` les quatre scénarios d'accents (contenu, casse, chemin, caractère sans décomposition) et un test qui compare les termes produits à l'écriture et à la requête pour un même texte. Couvre la même exigence. Vérifier : `TEST(LuceneSearchIndexTest,LuceneFileSearchStrategyLocaleTest)`. Preuve : requête sans accent, requête accentuée et chemin accentué rouges avant le pliage, verts après ; « Caractère sans décomposition » fixe un résultat déjà obtenu ; suite du cœur verte.

## 3. Repli à un terme

- [x] 3.1 Ajouter à `LuceneSearchIndexTest` les scénarios « Un seul terme existe dans le projet », « Un document contient deux termes » et « Aucun terme n'existe ». Couvre `lexical-text-analysis › Une requête de plusieurs termes sans document à deux termes retombe sur un terme`. Vérifier : `TEST(LuceneSearchIndexTest)` échoue sur le code actuel pour le premier cas seulement. Preuve : `fallsBackToOneTermWhenNoDocumentHoldsTwo` rouge avant 3.2, vert après.
- [x] 3.2 Implémenter le repli dans `LuceneSearchIndex.search` (seconde requête seulement si la première ne rend rien et que la requête a plusieurs termes) et porter l'indication de repli jusqu'au candidat ; recenser les implémentations et doubles de `SearchIndex` par `git grep -n "implements SearchIndex"` et les adapter. Couvre la même exigence. Vérifier : `TEST(LuceneSearchIndexTest,SearchServiceIntegrationTest,GoldenSearchCorpusTest,FederatedGoldenSearchCorpusTest)`. Preuve : port inchangé, implémentations recensées dans `design.md` (Contrats d'interface) ; repli borné à 128 termes, vérifié à 128 et 129, par le lecteur en cache et en fédération ; suite du cœur verte.
- [x] 3.3 Ajouter la raison de repli avec `explain=true` et ses deux tests (« Résultat du repli », « Résultat sans repli »). Couvre `lexical-text-analysis › Le repli à un terme est expliqué`. Vérifier : `TEST(SearchServiceIntegrationTest)` et les tests de parité de sortie des trois canaux (`*OutputParityTest`). Preuve : deux tests de `SearchServiceIntegrationTest` verts ; parité CLI 10, REST 8, MCP 11 tests, 0 échec.

## 4. Mesure et non-régression

- [x] 4.1 Exécuter le corpus de référence avant et après, sur le même poste ; relever la référence versionnée des valeurs qui montent, sans en abaisser aucune. Vérifier : valeurs, écarts et cause de chaque baisse consignés dans `design.md`. Preuve : `design.md`, « Mesure du corpus de référence » ; `contenu-au-dela-de-la-fenetre` reste sous la référence à K = 10 (mrr 0,298611, déjà mesuré au point de départ ; ndcg 0,317165, contre 0,318196 au point de départ), décision du pilote consignée.
- [x] 4.2 Relever sur le poste le coût d'indexation avant et après, en mesures alternées, avec les programmes des bancs « Scanner Corpus Benchmark » et « Lucene lifecycle benchmark ». Vérifier : valeurs consignées dans `design.md` (Performance et mesure). Preuve : reconstruction lexicale sans surcoût visible, budget « Lucene lifecycle » respecté ; le budget « Scanner Corpus » est dépassé sur ce poste par l'ancien code comme par le nouveau, et le workflow du même nom l'applique à la pull request.
- [x] 4.3 Exécuter les tests des adaptateurs. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true` vert, décomptes consignés. Preuve : `BUILD SUCCESS`, cœur 1 724 tests dont 28 sautés, REST 139, MCP 80, 0 échec. Un premier lancement avait échoué sur la seule limite d'une seconde de `forgedRepetitionOfJwtStartsIsRedactedUnchangedInUnderOneSecond` (1,018 s), poste chargé.

## 5. Racinisation (mesure seulement)

- [x] 5.1 Sur une branche de mesure locale, jamais fusionnée, ajouter `lucene-analysis-common` et un filtre de racinisation légère français et anglais sur le champ `content` seul, exécuter le corpus de référence et consigner l'écart par famille. Aucune exigence couverte. Vérifier : tableau avant et après dans `design.md` (Questions ouvertes) ; aucune dépendance ajoutée à la branche livrée. Preuve : tableau dans `design.md` (Questions ouvertes) ; `core/pom.xml` et `pom.xml` sans différence avec `c07f5731` sur la branche livrée.

## 6. Documentation durable

- [x] 6.1 Ajouter à `docs/developer/search-ranking.md` la section `## OpenSpec lexical-text-analysis` (comportement vérifié, vues de composants, de séquence et d'activité du design, limites sur `œ`, `æ`, `ß`) et corriger la section « Recherche Lucene ». Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`). Preuve : 4 contrats PASS ; 26 diagrammes, 0 invalide (design et trois pages durables).
- [x] 6.2 Reporter la vue d'états dans `docs/developer/indexing-pipeline.md` et la réindexation obligatoire dans `docs/developer/sqlite-upgrade-recovery.md`, `docs/user/` et la note de version. Vérifier : `bash .claude/scripts/contracts.sh`. Preuve : 4 contrats PASS. Le dépôt n'a pas de fichier de notes de version : l'avis est dans `docs/user/quickstart.md` (« Après une mise à jour de NEXUS ») et `docs/developer/release-and-recovery.md` (« Mise à niveau V026 »).
- [x] 6.3 Préparer les lignes de `docs/developer/openspec-traceability.md` pour les quatre exigences, avec les tests réels ; elles entrent dans la matrice avec la spec, à l'archivage. Vérifier : chaque scénario du delta a sa ligne et chaque test cité existe. Preuve : `design.md`, « Lignes de matrice », 13 lignes pour 13 scénarios.

## 7. Validation complète

- [x] 7.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris. Preuve : `BUILD SUCCESS` sous Windows sur `72e05eb0`, 1 967 tests, 28 sautés, 0 échec.
- [x] 7.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD. Preuve : `SELF-SMOKE SUCCESS` sur `72e05eb0`.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
