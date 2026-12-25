# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Corpus et chargeur

- [x] 1.1 Arrêter les familles, le nombre de requêtes et les valeurs de K. Couvre `search-quality-reference-corpus › Chaque famille du corpus est représentée`. Preuve : décisions du mainteneur du 25/12/2026, `design.md` (Décisions).
- [x] 1.2 Écrire le chargeur du corpus à trois colonnes et son test `RepositoryReferenceCorpusLoaderTest` : entrée complète retenue, famille inconnue refusée, famille vide refusée, chemin pertinent absent refusé avec la requête et le chemin dans le message. Couvre `› Chaque requête déclare sa famille et ses chemins pertinents`, `› Un chemin pertinent absent fait échouer la mesure`, `› Chaque famille du corpus est représentée`. Vérifier : `TEST(RepositoryReferenceCorpusLoaderTest)`.
- [x] 1.3 Rédiger `core/src/test/resources/corpus/repository-reference-queries.tsv` : requêtes reprises de demandes réelles, source en commentaire, environ 50 requêtes, huit au moins par famille. Couvre `› Chaque famille du corpus est représentée`. Vérifier : `TEST(RepositoryReferenceCorpusLoaderTest)`, lancé dans le build par défaut, charge le fichier réel et vérifie les chemins pertinents sur le disque.

## 2. Mesure, rapport et référence

`RepositoryReferenceCorpusTest` ne s'exécute qu'avec `-Dnexus.search.quality=true`, à ajouter à `TEST(RepositoryReferenceCorpusTest)` dans toutes les tâches de mesure.

- [x] 2.1 Écrire `RepositoryReferenceCorpusTest` : indexation du dépôt dans un `NEXUS_HOME` temporaire, même composition de `SearchService` que `GoldenSearchCorpusTest` (`core/src/test/java/com/nexus/search/GoldenSearchCorpusTest.java:64-69`), une recherche par requête. Couvre `› Le corpus de référence porte sur le dépôt réel`. Vérifier : `TEST(RepositoryReferenceCorpusTest)` ; l'arbre de travail est inchangé après le test (`git status --porcelain` vide, relevé avant et après, le relevé « avant » étant lui aussi vide).
- [x] 2.2 Écrire le rapport par famille sous `core/target/search-quality/` avec `SearchQualityMetrics`. Couvre `› La mesure produit un rapport par famille`. Vérifier : deux exécutions successives de `TEST(RepositoryReferenceCorpusTest)` produisent deux rapports identiques octet pour octet, non vides.
- [x] 2.3 Versionner `core/src/test/resources/corpus/repository-reference-baseline.tsv` à partir du premier rapport et comparer chaque mesure à cette référence. Couvre `› Une valeur inférieure à la référence versionnée échoue` (trois scénarios). Vérifier : `TEST(RepositoryReferenceCorpusTest)` vert ; un test du comparateur échoue sur une valeur abaissée d'un cran et réussit sur la valeur égale.

## 3. Intégration au build

- [x] 3.1 Rendre le corpus et le rapport indépendants du système : séparateurs `/`, fins de ligne normalisées à la lecture. Couvre `› Le corpus de référence porte sur le dépôt réel`. Vérifier : `TEST(RepositoryReferenceCorpusLoaderTest)` avec un corpus en LF et le même en CRLF, et un chemin à barre oblique inverse refusé.
- [x] 3.2 Vérifier l'isolation exigée par `openspec/specs/test-filesystem-isolation/spec.md` : aucune écriture hors `core/target/` et du répertoire temporaire. Vérifier : relecture des chemins écrits par le test et `git status --porcelain` vide après `TEST(RepositoryReferenceCorpusTest)`.
- [x] 3.3 Prouver que la mesure est absente du build par défaut et relever sa durée sur le poste. Vérifier : `TEST(RepositoryReferenceCorpusTest)` sans la propriété compte le test comme sauté ; durée avec la propriété consignée dans `design.md` (Performance et mesure).
- [x] 3.4 Lancer la mesure à la demande par le job `search-quality` de `measurement-tools.yml`, l'ajouter aux contrats `workflow_hygiene.py` et `test-final-audit-contracts.sh` et aux deux tables des tests opt-in. Vérifier : `bash .claude/scripts/contracts.sh`. Le premier run ne se lit qu'après fusion.

## 4. Documentation durable

- [x] 4.1 Ajouter à `docs/developer/search-ranking.md` la section `## OpenSpec search-quality-reference-corpus` (familles, format du corpus, règle de mise à jour de la référence) et mettre à jour la section « Explicabilité et qualité ». Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 4.2 Préparer les lignes de la matrice de traçabilité dans `design.md` ; le pilote les copie à l'archivage avec la spec de référence. Vérifier : section « Lignes de la matrice, à copier à l'archivage » de `design.md`, six exigences présentes.

## 5. Validation complète

- [x] 5.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris. Résultat sur `7a1c4cbc` : `BUILD SUCCESS`, 1 843 tests, 27 sautés, 0 échec ; rejoué par le pilote sur la tête du sprint avant le push.
- [x] 5.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD. Résultat sur `7a1c4cbc` : `SELF-SMOKE SUCCESS` ; rejoué par le pilote sur la tête du sprint avant le push.

## Workflow follow-up

- Archiver le changement après la revue du projet.
