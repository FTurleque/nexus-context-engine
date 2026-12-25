# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : le change `corpus-de-reference-qualite-recherche` est fusionné.

## 1. Version d'analyse et invalidation

- [ ] 1.1 Relire le dernier numéro de migration sur `main` à jour et fixer celui de ce change. Vérifier : `ls core/src/main/resources/db/migration | sort | tail -1` consigné dans `design.md` (Persistance et intégrité), la `[Question]` de `proposal.md` retirée.
- [ ] 1.2 Ajouter la migration d'invalidation (commentaire SQL en français, forme de `V025`), l'enregistrer dans `SchemaMigrator.java` et écrire son test de mise à niveau : base à la migration précédente avec un projet `READY`, puis projet `NOT_INDEXED`, génération incrémentée, fichiers et symboles conservés ; une recherche sur ce projet lève `ProjectNotReadyException` ; une indexation le rend `READY`. Skill `nexus-schema-migration`, DATA-0020. Couvre `lexical-text-analysis › Un projet indexé avec une autre version d'analyse n'est pas servi` (« Projet indexé avant la mise à jour », « Réindexation après la mise à jour »). Vérifier : `TEST(SchemaMigrator*Test)` ; ajuster les tests qui comptent les migrations.
- [ ] 1.3 Écrire la version d'analyse dans les données de commit Lucene et l'exiger dans `isPresent` ; tests « Index restauré d'une autre version » (index sans la clé, indexation incrémentale, reconstruction complète constatée par `fullSearchRebuild`) et « Index à la version courante » (aucun document réécrit). Couvre la même exigence. Vérifier : `TEST(LuceneSearchIndexTest,LuceneSearchIndexSessionTest,ProjectIndexingPublicationTest)`.

## 2. Pliage des signes diacritiques

- [ ] 2.1 Écrire `DiacriticFoldingFilterTest` : `rédaction` → `redaction`, `ÉTÉ` après minuscules → `ete`, jeton ASCII inchangé, `cœur` inchangé, caractère hors BMP conservé, positions et offsets conservés. Couvre `lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes`. Vérifier : `TEST(DiacriticFoldingFilterTest)` échoue tant que le filtre n'existe pas.
- [ ] 2.2 Écrire `DiacriticFoldingFilter` et `NexusTextAnalyzer` dans `com.nexus.search.lucene`, et remplacer les deux `new StandardAnalyzer()` de `LuceneSearchIndex` (`:184`, `:373`). Couvre la même exigence. Vérifier : `TEST(DiacriticFoldingFilterTest,CoreArchitectureTest)` ; `git grep -n "new StandardAnalyzer" core/src/main` ne renvoie plus rien, et `git grep -n "NexusTextAnalyzer" core/src/main` renvoie au moins deux usages.
- [ ] 2.3 Ajouter à `LuceneSearchIndexTest` les quatre scénarios d'accents (contenu, casse, chemin, caractère sans décomposition) et un test qui compare les termes produits à l'écriture et à la requête pour un même texte. Couvre la même exigence. Vérifier : `TEST(LuceneSearchIndexTest,LuceneFileSearchStrategyLocaleTest)`.

## 3. Repli à un terme

- [ ] 3.1 Ajouter à `LuceneSearchIndexTest` les scénarios « Un seul terme existe dans le projet », « Un document contient deux termes » et « Aucun terme n'existe ». Couvre `lexical-text-analysis › Une requête de plusieurs termes sans document à deux termes retombe sur un terme`. Vérifier : `TEST(LuceneSearchIndexTest)` échoue sur le code actuel pour le premier cas seulement.
- [ ] 3.2 Implémenter le repli dans `LuceneSearchIndex.search` (seconde requête seulement si la première ne rend rien et que la requête a plusieurs termes) et porter l'indication de repli jusqu'au candidat ; recenser les implémentations et doubles de `SearchIndex` par `git grep -n "implements SearchIndex"` et les adapter. Couvre la même exigence. Vérifier : `TEST(LuceneSearchIndexTest,SearchServiceIntegrationTest,GoldenSearchCorpusTest,FederatedGoldenSearchCorpusTest)`.
- [ ] 3.3 Ajouter la raison de repli avec `explain=true` et ses deux tests (« Résultat du repli », « Résultat sans repli »). Couvre `lexical-text-analysis › Le repli à un terme est expliqué`. Vérifier : `TEST(SearchServiceIntegrationTest)` et les tests de parité de sortie des trois canaux (`*OutputParityTest`).

## 4. Mesure et non-régression

- [ ] 4.1 Exécuter le corpus de référence avant et après, sur le même poste ; mettre à jour la référence versionnée dans ce change si des valeurs montent. Vérifier : rapport joint à la PR ; aucune valeur sous la référence d'avant.
- [ ] 4.2 Relever le coût d'indexation par les bancs existants (workflows « Scanner Corpus Benchmark » et « Lucene lifecycle benchmark »), avant et après, en mesures alternées sur le même runner. Vérifier : valeurs consignées dans `design.md` (Performance et mesure), la `[Question]` retirée ; aucun budget existant dépassé (`scripts/verify-benchmark-thresholds.py`).
- [ ] 4.3 Exécuter les tests des adaptateurs. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true` vert, décomptes consignés.

## 5. Racinisation (mesure seulement)

- [ ] 5.1 Sur une branche de mesure non fusionnée, ajouter `lucene-analysis-common` et un filtre de racinisation légère français et anglais sur le champ `content` seul, exécuter le corpus de référence et consigner l'écart par famille. Aucune exigence couverte : c'est la réponse à la `[Question]` de `design.md`. Vérifier : tableau avant et après dans `design.md` (Questions ouvertes) ; décision du mainteneur consignée (change dédié ou abandon).

## 6. Documentation durable

- [ ] 6.1 Ajouter à `docs/developer/search-ranking.md` la section `## OpenSpec lexical-text-analysis` (comportement vérifié, vues de composants, de séquence et d'activité du design, limites sur `œ`, `æ`, `ß`) et corriger la section « Recherche Lucene ». Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [ ] 6.2 Reporter la vue d'états dans `docs/developer/indexing-pipeline.md` et la réindexation obligatoire dans `docs/developer/sqlite-upgrade-recovery.md`, `docs/user/` et la note de version. Vérifier : `bash .claude/scripts/contracts.sh`.
- [ ] 6.3 Mettre à jour `docs/developer/openspec-traceability.md` avec les quatre exigences et leurs tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 7. Validation complète

- [ ] 7.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 7.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
