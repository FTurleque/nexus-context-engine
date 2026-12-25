# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Corpus et chargeur

- [ ] 1.1 Faire arrêter par le mainteneur la liste fermée des familles, le nombre de requêtes visé et les valeurs de K (questions ouvertes de `proposal.md`). Couvre `search-quality-reference-corpus › Chaque famille du corpus est représentée`. Vérifier : décisions consignées dans `design.md` (Décisions), les `[Question]` correspondantes retirées.
- [ ] 1.2 Écrire le chargeur du corpus à trois colonnes et son test `RepositoryReferenceCorpusLoaderTest` : entrée complète retenue, famille inconnue refusée, famille vide refusée, chemin pertinent absent refusé avec la requête et le chemin dans le message. Couvre `› Chaque requête déclare sa famille et ses chemins pertinents`, `› Un chemin pertinent absent fait échouer la mesure`, `› Chaque famille du corpus est représentée`. Vérifier : `TEST(RepositoryReferenceCorpusLoaderTest)`.
- [ ] 1.3 Rédiger `core/src/test/resources/corpus/repository-reference-queries.tsv` : requêtes reprises de demandes réelles, source en commentaire, au moins une requête par famille. Couvre `› Chaque famille du corpus est représentée`. Vérifier : `TEST(RepositoryReferenceCorpusLoaderTest)` charge le fichier réel sans erreur et relève un nombre de requêtes non nul par famille.

## 2. Mesure, rapport et référence

- [ ] 2.1 Écrire `RepositoryReferenceCorpusTest` : indexation du dépôt dans un `NEXUS_HOME` temporaire, même composition de `SearchService` que `GoldenSearchCorpusTest` (`core/src/test/java/com/nexus/search/GoldenSearchCorpusTest.java:64-69`), une recherche par requête. Couvre `› Le corpus de référence porte sur le dépôt réel`. Vérifier : `TEST(RepositoryReferenceCorpusTest)` ; l'arbre de travail est inchangé après le test (`git status --porcelain` vide, relevé avant et après, le relevé « avant » étant lui aussi vide).
- [ ] 2.2 Écrire le rapport par famille sous `core/target/search-quality/` avec `SearchQualityMetrics`. Couvre `› La mesure produit un rapport par famille`. Vérifier : deux exécutions successives de `TEST(RepositoryReferenceCorpusTest)` produisent deux rapports identiques octet pour octet, non vides.
- [ ] 2.3 Versionner `core/src/test/resources/corpus/repository-reference-baseline.tsv` à partir du premier rapport et comparer chaque mesure à cette référence. Couvre `› Une valeur inférieure à la référence versionnée échoue` (trois scénarios). Vérifier : `TEST(RepositoryReferenceCorpusTest)` vert ; un test du comparateur échoue sur une valeur abaissée d'un cran et réussit sur la valeur égale.

## 3. Intégration au build

- [ ] 3.1 Vérifier que le test passe sous Windows et Linux (séparateurs de chemins, fins de ligne du corpus). Couvre `› Le corpus de référence porte sur le dépôt réel`. Vérifier : jobs Windows et Linux de NEXUS CI verts sur le HEAD de la PR.
- [ ] 3.2 Vérifier l'isolation exigée par `openspec/specs/test-filesystem-isolation/spec.md` : aucune écriture hors `core/target/` et du répertoire temporaire. Vérifier : relecture des chemins écrits par le test et `git status --porcelain` vide après `TEST(RepositoryReferenceCorpusTest)`.
- [ ] 3.3 Relever la durée ajoutée à `./mvnw -B -ntp -pl core test` par le test, sur le poste du mainteneur et en CI. Vérifier : durée consignée dans `design.md` (Performance et mesure), la `[Question]` retirée ; si la durée est jugée excessive, le test passe dans un profil Maven dédié, décision consignée.

## 4. Documentation durable

- [ ] 4.1 Ajouter à `docs/developer/search-ranking.md` la section `## OpenSpec search-quality-reference-corpus` (familles, format du corpus, règle de mise à jour de la référence) et mettre à jour la section « Explicabilité et qualité ». Vérifier : `bash .claude/scripts/contracts.sh`.
- [ ] 4.2 Ajouter les six exigences à `docs/developer/openspec-traceability.md` avec leurs tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 5. Validation complète

- [ ] 5.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 5.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.

## Workflow follow-up

- Archiver le changement après la revue du projet.
