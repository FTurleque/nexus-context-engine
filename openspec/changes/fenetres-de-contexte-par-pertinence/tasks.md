# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : le change `corpus-de-reference-qualite-recherche` est fusionné et son rapport de référence existe.

## 1. Mots vides

- [ ] 1.1 Faire arrêter par le mainteneur la liste fermée des mots vides français et anglais (question ouverte de `proposal.md`). Couvre `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu`. Vérifier : liste consignée dans `design.md` (Décisions), la `[Question]` retirée.
- [ ] 1.2 Écrire `QueryStopWords` dans `com.nexus.search` et son test `QueryStopWordsTest` : un mot de la liste est écarté, un identifiant qui le contient (`deploy` pour `de`) est gardé, une requête faite seulement de mots vides les garde tous, l'ordre des termes retenus est stable. Couvre la même exigence. Vérifier : `TEST(QueryStopWordsTest,CoreArchitectureTest)` ; `CoreArchitectureTest` prouve qu'aucune arête de package n'est ajoutée.

## 2. Choix des fenêtres

- [ ] 2.1 Ajouter à `core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java` les scénarios « Ligne mieux notée plus bas dans le fichier », « Même terme répété sur une ligne », « Requête en français avec mots vides », « Requête faite seulement de mots vides » et « Mot vide inclus dans un identifiant ». Couvre `context-file-fragments › Au plus quatre lignes correspondantes ouvrent une fenêtre` et `› Un mot vide de la requête n'est pas un terme retenu`. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` échoue sur le code actuel pour ces cinq cas et seulement pour eux.
- [ ] 2.2 Modifier `ContextFragmentFactory.queryRanges` et `queryTerms` : termes retenus par `QueryStopWords`, note par ligne, sélection des quatre meilleures (note décroissante, ligne croissante), tri par ligne avant `mergeRanges`. Couvre les deux mêmes exigences. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` vert, cas nouveaux compris.
- [ ] 2.3 Vérifier que les 12 tests existants de `ContextFragmentFactoryFileWindowsTest` passent sans modification de leurs attentes. Couvre `› Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre` et les scénarios conservés de `› Au plus quatre lignes correspondantes ouvrent une fenêtre`. Vérifier : `git diff` du fichier de test ne montre que des ajouts ; `TEST(ContextFragmentFactoryFileWindowsTest)` vert.

## 3. Explication

- [ ] 3.1 Écrire le test « Lignes écartées » et « Sans explication » : avec `explain=true`, chaque fragment d'un fichier à sept lignes correspondantes porte la raison avec 7 et 4 ; sans `explain`, aucune raison de ce type. Couvre `context-file-fragments › Le choix des fenêtres est expliqué`. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest)` échoue sur le code actuel pour le premier cas.
- [ ] 3.2 Ajouter la raison dans `ContextFragmentFactory.fileFragments`, en français, sans terme ni extrait. Couvre la même exigence. Vérifier : `TEST(ContextFragmentFactoryFileWindowsTest,ContextContentProvenanceTest)` verts.

## 4. Mesure et non-régression

- [ ] 4.1 Exécuter le corpus de référence avant et après le changement, sur le même poste, et consigner les valeurs des familles en langage naturel. Vérifier : rapport de `core/target/search-quality/` joint à la PR ; aucune valeur sous la référence versionnée.
- [ ] 4.2 Exécuter les tests des adaptateurs qui consomment le contexte. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java -am test -Djacoco.skip=true` vert, décomptes consignés.

## 5. Documentation durable

- [ ] 5.1 Mettre à jour `docs/developer/context-building.md` : section « Fragments et sélection sous budget » (`:60`) et section `## OpenSpec context-file-fragments` (comportement vérifié avec les nouvelles lignes de code, organigramme remplacé par la vue d'activité du design, vue de composants et séquence ajoutées). Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [ ] 5.2 Mettre à jour `docs/developer/openspec-traceability.md` pour les exigences modifiées et ajoutées, avec les tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 6. Validation complète

- [ ] 6.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 6.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD, étape 9 comprise.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
