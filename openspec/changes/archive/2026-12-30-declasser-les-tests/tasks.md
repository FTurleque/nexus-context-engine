# Tasks

## 1. Poids des fichiers de test

- [x] 1.1 Marquer les candidats et pondérer à 0,5 ; couvre `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié` et `› L'explication dit le poids appliqué aux fichiers de test` ; vérifier : `DeterministicContextRankerTestFileTest`
- [x] 1.2 Lever le poids quand la requête vise le test ; couvre `test-file-ranking › Une requête qui vise un test lui garde son score` ; vérifier : `DeterministicContextRankerTestFileTest`

## 2. Mesure

- [x] 2.1 Comparer à `f3b9bb84` par `scripts/compare-search-quality.sh` ; couvre `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié` ; vérifier : aucune valeur sous le départ
- [x] 2.2 Mettre à jour la référence du corpus ; même exigence ; vérifier : `RepositoryReferenceCorpusTest` avec `-Dnexus.search.quality=true`

## 3. Documentation durable

- [x] 3.1 Page `search-ranking.md`, documentation utilisateur, BE-0101 proposé et matrice de traçabilité ; vérifier : `bash .claude/scripts/contracts.sh`, `archgate check`

## 4. Validation

- [ ] 4.1 `./mvnw -B -ntp clean install` ; vérifier : `BUILD SUCCESS`
- [ ] 4.2 `scripts/self-smoke.ps1` ; vérifier : sortie réussie

## Workflow follow-up

- La pull request et sa fusion restent au mainteneur ; l'acceptation de BE-0101 aussi.
