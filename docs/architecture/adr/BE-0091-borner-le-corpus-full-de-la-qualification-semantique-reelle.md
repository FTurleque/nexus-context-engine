---
id: BE-0091
title: "Borner le corpus full de la qualification sémantique réelle : le dépôt sans documents datés ni tests, ajusté avant la borne de temps"
domain: backend
rules: false
---

# Borner le corpus full de la qualification sémantique réelle : le dépôt sans documents datés ni tests, ajusté avant la borne de temps

- **Statut** : Accepted
- **Date** : 2026-12-17
- **Origine** : PR #426, runs `full` annulés à 180 minutes sur `main` (45904977189, 47028183558, 50017325261)
- **Complète** : [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md)

## Context

[BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) fixe un corpus `full`, « le dépôt entier », exécuté sur `main` avec `timeout-minutes: 180`, établi pour environ 620 000 tokens embarqués (1 h à 2 h 05 selon le CPU alloué, mesures d'octobre 2026). Le travail de ce job est le temps des embeddings Ollama séquentiels : il est proportionnel au texte indexé, plafonné à 12 000 caractères par fichier.

Le dépôt a grossi plus vite que la marge : les runs réels du 2026-11-12 (1 311 891 tokens, 2 h 02 à 179 tok/s) et du 2026-11-14 (1 350 130 tokens, 2 h 35 à 145 tok/s) ont réussi, puis chaque run `full` a été annulé à 180 minutes (2026-11-26, 2026-12-03, 2026-12-17 ; 79 à 120 tok/s). À HEAD le corpus entier représente environ 1,44 M de tokens, soit 2 h 15 à 5 h 05 aux débits observés. La croissance vient de `openspec/changes/`, des audits et relevés datés de `docs/project/`, de l'archive des ADR et des tests de `core`, qu'aucune requête du benchmark ne vise. Le détail chiffré est dans [`semantic-search.md`](../../developer/semantic-search.md).

La question : comment garder une qualification `full` qui termine sans modifier la borne de 180 minutes ni les seuils de BE-0090 ?

## Options envisagées

- **Relever `timeout-minutes`** : aucune perte de couverture, mais un run `main` de 4 à 5 h, une borne épinglée par BE-0090 et le contrat de workflow à remplacer, et une croissance du corpus qui reprendrait la même pente.
- **Réduire `full` au corpus `pr`** : verdict rapide, mais plus de distracteurs à l'échelle du dépôt, ce que BE-0090 veut précisément conserver sur `main`.
- **Borner `full` par exclusion de ce que la mesure n'utilise pas, avec une garde au build** (retenu) : la charge revient à celle pour laquelle les 180 minutes ont été fixées, et la dérive est vue sur la PR.

## Decision

**Option retenue : borner le corpus `full`, ajuster le corpus avant la borne de temps.**

- Le corpus `full` est le dépôt privé de ses documents datés ou archivés et de ses tests : `openspec/changes/`, `docs/project/audits/`, `docs/project/history/`, `docs/architecture/adr/archive/` et toute source sous `src/test/`. `RealSemanticBenchmarkCorpus.FULL_EXCLUDED_PREFIXES` en est la liste ; elle est copiée avant indexation, comme le corpus `pr`. Le mot « complet » de BE-0090 s'entend ainsi.
- Un plafond de texte embarqué, `FULL_EMBEDDING_CHARS_BUDGET` (2 900 000 caractères, soit environ 702 000 tokens et environ 157 minutes de job au débit le plus lent observé de 78,6 tok/s), est vérifié à chaque build par `RealSemanticBenchmarkCorpusTest`, avec la présence de chaque chemin pertinent des requêtes.
- Quand le corpus approche de la borne de temps, il est ajusté (exclusions, plafond) **avant** d'augmenter `timeout-minutes`. Relever la borne de 180 minutes passe par un ADR qui remplace BE-0090.
- Ne changent pas : les six requêtes et leurs chemins pertinents, les seuils `recallAt3`, `hitAt3`, `mrrAt3`, la borne de 45 minutes du corpus `pr`, la règle « un run `main` n'est jamais annulé ».

## Do's and Don'ts

### Do

- Garder `FULL_EXCLUDED_PREFIXES` limité à des documents datés, archivés ou produits par la livraison, et aux sources de test.
- Garder dans le corpus `full` chaque chemin jugé pertinent par une requête du benchmark.
- Réduire le corpus ou son plafond avant d'augmenter `timeout-minutes`.

### Don't

- Ne pas relever `FULL_EMBEDDING_CHARS_BUDGET` sans une mesure de débit (`throughput.json`) qui justifie la marge restante sous 180 minutes.
- Ne pas exclure un chemin pertinent pour faire tenir le corpus.
- Ne pas abaisser un seuil pour compenser un corpus plus petit.

## Consequences

### Positives

- Le run `full` retrouve la charge d'octobre à environ 4 % près (environ 646 000 tokens mesurés avec les spécifications OpenSpec, contre environ 620 000 ; environ 2 h 25 de job au plus lent, environ 1 h au plus rapide) sans changer la borne de BE-0090. Le run réel du 2026-12-18 sur ce corpus tient en 1 h 39 de job et respecte les trois seuils de qualité.
- Une croissance trop forte du texte embarqué échoue sur la PR qui l'apporte, pas après trois heures sur `main`.

### Négatives

- Le corpus `full` n'est plus le dépôt entier : une régression qui ne se voit que sur les tests ou sur les documents datés n'est pas détectée par ce run.

### Risques

| Risque | Impact | Mesure de maîtrise |
|---|---|---|
| Qualité sous un seuil sur le corpus plus petit | Moyen | Run `workflow_dispatch` `full` après fusion ; seuils inchangés et jamais abaissés |
| Plafond dépassé par la seule documentation courante | Faible | Échec du build de la PR ; exclusions réexaminées avant toute augmentation |
| Débit runner inférieur à 78,6 tok/s | Moyen | `throughput.json` conservé à chaque run ; plafond révisé sur mesure |

## Compliance and Enforcement

- `RealSemanticBenchmarkCorpusTest` (`core/src/test/java/com/nexus/search/semantic/`) : exclusions du corpus `full` (`fullCorpusDropsDatedDocumentsTestsBuildOutputsAndUnsupportedFilesOnly`), plafond à N et N+1 (`fullEmbeddingBudgetAcceptsTheLimitAndRefusesOneCharacterMore`), plafond et chemins pertinents sur le dépôt (`repositoryFullCorpusContainsEveryRelevantPathAndStaysWithinEmbeddingBudget`), lancés par `mvnw verify`.
- Contrat `scripts/release/test-final-audit-contracts.sh` : borne de 180 minutes du workflow, inchangée.
- Revue : toute exclusion ajoutée à `FULL_EXCLUDED_PREFIXES` est un document que les requêtes ne visent pas.

## Conditions de réexamen

La décision est réévaluée si un run `full` sur le corpus borné passe sous un seuil de qualité ; si le débit des runners baisse sous 78,6 tok/s ; si un modèle ou un runtime plus rapide permet un corpus plus large ; ou si une requête du benchmark vise un document exclu.

## Mise en œuvre

- Corpus, exclusions et plafond : `core/src/test/java/com/nexus/search/semantic/RealSemanticBenchmarkCorpus.java`.
- Mesures et budget de temps : [`semantic-search.md`](../../developer/semantic-search.md), section « Dépassement de décembre 2026 et borne du corpus `full` ».
- Preuve réelle : run `full` du 2026-12-18 sur le corpus borné (535 fichiers, run 50361197531) : 646 137 tokens embarqués, job de 1 h 39, `recallAt3` 0,417, `hitAt3` 0,833, `mrrAt3` 0,583 pour des seuils de 0,25, 0,33 et 0,20.

## References

- [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) — deux corpus et borne de 180 minutes.
- PR #426.
