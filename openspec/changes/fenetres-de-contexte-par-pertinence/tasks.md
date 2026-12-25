# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : le change `corpus-de-reference-qualite-recherche` est fusionné et son rapport de référence existe.

## 1. Mots vides

- [x] 1.1 Arrêter la liste fermée des mots vides français et anglais. Couvre `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu`. Preuve : décision du mainteneur du 25/12/2026, `design.md` (Décisions).
- [x] 1.2 Écrire `QueryStopWords` dans `com.nexus.search` et son test `QueryStopWordsTest` : un mot de la liste est écarté, un identifiant qui le contient (`deploy` pour `de`) est gardé, une requête faite seulement de mots vides les garde tous, l'ordre des termes retenus est stable. Couvre la même exigence. Vérifier : `TEST(QueryStopWordsTest,CoreArchitectureTest)` ; `CoreArchitectureTest` prouve qu'aucune arête de package n'est ajoutée. Preuve : 6 et 39 tests verts ; `of`, `to`, `at` et `are` retirés comme mots réservés SQL (`design.md`, Décisions).

## 2. Choix des fenêtres

- [x] 2.1 Ajouter à `core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java` les scénarios « Ligne mieux notée plus bas dans le fichier », « Même terme répété sur une ligne », « Requête en français avec mots vides », « Requête faite seulement de mots vides » et « Mot vide inclus dans un identifiant ». Couvre `context-file-fragments › Au plus quatre lignes correspondantes ouvrent une fenêtre` et `› Un mot vide de la requête n'est pas un terme retenu`. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` échoue sur le code de départ pour les quatre cas dont le résultat change ; « Requête faite seulement de mots vides » y passe déjà, car il fixe un résultat conservé. Preuve : sur le code de départ, 20 tests dont 5 échecs, ces quatre cas et celui de 3.1.
- [x] 2.2 Modifier `ContextFragmentFactory.queryRanges` et `queryTerms` : termes retenus par `QueryStopWords`, note par ligne, sélection des quatre meilleures (note décroissante, ligne croissante), tri par ligne avant `mergeRanges`. Couvre les deux mêmes exigences. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` vert, cas nouveaux compris. Preuve : 20 tests, 0 échec.
- [x] 2.3 Vérifier que les 12 tests existants de `ContextFragmentFactoryFileWindowsTest` passent sans modification de leurs attentes. Couvre `› Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre` et les scénarios conservés de `› Au plus quatre lignes correspondantes ouvrent une fenêtre`. Vérifier : `git diff` du fichier de test ne montre que des ajouts ; `TEST(ContextFragmentFactoryFileWindowsTest)` vert. Preuve : `git diff --numstat` donne 111 lignes ajoutées, 0 retirée ; 20 tests, 0 échec.
- [x] 2.4 Comparer lignes et termes sans signes diacritiques, avec la règle de l'index lexical (`DiacriticFolding`), mots vides écartés avant le pliage. Couvre `› Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre` et `› Un mot vide de la requête n'est pas un terme retenu` (« Terme accentué proche d'un mot vide »). Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest,DiacriticFoldingFilterTest,QueryStopWordsTest,CoreArchitectureTest)`. Preuve : trois cas rouges avant, verts après ; aucune arête de package ajoutée.
- [x] 2.5 Borner la notation à 128 termes, avec diagnostic, et contrôler le délai de matérialisation à chaque ligne. Couvre `› Le travail de notation des lignes est borné`. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)`. Preuve : 129 termes et délai rouges avant, verts après ; 128 termes sans diagnostic ; 29 tests, 0 échec.

## 3. Explication

- [x] 3.1 Écrire le test « Lignes écartées » et « Sans explication » : avec `explain=true`, chaque fragment d'un fichier à sept lignes correspondantes porte la raison avec 7 et 4 ; sans `explain`, aucune raison de ce type. Couvre `context-file-fragments › Le choix des fenêtres est expliqué`. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` échoue sur le code de départ pour le premier cas. Preuve : `explainedWindowsGiveTheMatchingAndRetainedLineCounts` rouge avant 3.2, vert après.
- [x] 3.2 Ajouter la raison dans `ContextFragmentFactory.fileFragments`, en français, sans terme ni extrait. Couvre la même exigence. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest,ContextContentProvenanceTest)` verts. Preuve : 20 et 5 tests, 0 échec.

## 4. Mesure et non-régression

- [x] 4.1 Exécuter le corpus de référence avant et après le changement, sur le même poste, et consigner les valeurs des familles en langage naturel. Vérifier : valeurs du rapport de `core/target/search-quality/` consignées dans `design.md` ; aucune valeur sous le point de départ (`docs/developer/search-ranking.md`, « Mettre à jour la référence »). Deux valeurs sous la référence versionnée le sont déjà au point de départ, sans changement. Preuve : `design.md`, « Mesure du corpus de référence ».
- [x] 4.2 Exécuter les tests des adaptateurs qui consomment le contexte. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true` vert, décomptes consignés. Preuve : `BUILD SUCCESS`, cœur 1 688 tests dont 28 sautés, REST 139, MCP 80, 0 échec.

## 5. Documentation durable

- [x] 5.1 Mettre à jour `docs/developer/context-building.md` : section « Fragments et sélection sous budget » (`:60`) et section `## OpenSpec context-file-fragments` (comportement vérifié avec les nouvelles lignes de code, organigramme remplacé par la vue d'activité du design, vue de composants et séquence ajoutées). Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`). Preuve : 4 contrats PASS ; 6 diagrammes, 0 invalide (page et design, mermaid 11.4.1, jsdom 25.0.1).
- [x] 5.2 Préparer les lignes de `docs/developer/openspec-traceability.md` pour les exigences modifiées et ajoutées, avec les tests réels ; elles entrent dans la matrice avec la spec, à l'archivage. Vérifier : chaque scénario nouveau du delta a sa ligne et chaque test cité existe. Preuve : `design.md`, « Lignes de matrice prêtes à copier », 13 lignes pour 13 scénarios.

## 6. Validation complète

- [x] 6.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris. Preuve : `BUILD SUCCESS` sous Windows sur `fe2f84ef`, 1 931 tests, 28 sautés, 0 échec ; `coverage_floors.py --platform windows` PASS.
- [x] 6.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD, étape 9 comprise. Preuve : `SELF-SMOKE SUCCESS` sur `fe2f84ef`, étape 9 comprise.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
