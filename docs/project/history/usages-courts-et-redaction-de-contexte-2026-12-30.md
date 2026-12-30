# Usages d'un nom court et redaction d'un contexte — 30 décembre 2026

Mesures **provisoires** du change `audit-1227-s6-classement-et-couts-de-requete` : poste de développement, conteneur Linux `eclipse-temurin:21-jdk`, 16 processeurs, autres conteneurs actifs. À relire sur `ubuntu-24.04` après la fusion.

## Usages d'un symbole de deux caractères

`ScaleRegressionBenchmarkTest`, profil `full`, `sqliteOnly=true`, vingt mesures par requête. Ordre : après, avant, après. « Avant » remplace seulement `SqliteRelationQueries` par sa version de `b7b70eca` (`LIKE`). p95 en ms :

| Palier | Présent, avant | Présent, après | Absent, avant | Absent, après |
|---:|---:|---:|---:|---:|
| 10k | 14,2 | 1,9 et 1,2 | 9,9 | 1,5 et 0,9 |
| 100k | 56,7 | 2,0 et 1,0 | 74,1 | 1,4 et 0,9 |
| 500k | 246,5 | 1,9 et 1,9 | 220,3 | 1,8 et 1,4 |
| 1M | 471,7 | 3,0 et 3,8 | 722,6 | 2,8 et 2,0 |

La population varie avec la charge du poste (48,9 s puis 33,3 s à 1M) ; son code ne change pas.

## Redaction d'un contexte

`ContextRedactionCostBenchmarkTest`, arbre de `b7b70eca`, première requête de chacune des cinq familles du corpus de référence, budget de 4 000 tokens, un tour de chauffe puis cinq tours, deux lancements. Médiane, minimum et maximum en ms sur les 25 contextes :

| Lancement | Passage | Total | Matérialisation | Redaction rejouée | Part de la redaction |
|---|---|---|---|---|---|
| 1 | premier | 1 111 (327 à 2 165) | 477 (87 à 1 343) | 326 (64 à 1 024) | 0,79 (0,51 à 1,47) |
| 1 | second | 1 116 (411 à 2 021) | 393 (97 à 1 286) | 326 (64 à 1 024) | 0,84 (0,46 à 1,27) |
| 2 | premier | 807 (292 à 1 272) | 316 (66 à 757) | 258 (52 à 789) | 0,86 (0,55 à 1,35) |
| 2 | second | 719 (294 à 1 420) | 264 (66 à 848) | 258 (52 à 789) | 0,88 (0,62 à 1,25) |

La redaction est rejouée une fois, après les deux passages : elle leur est commune, et la part ne varie que par la matérialisation. Ce décalage explique aussi une part supérieure à 1.

Médianes par requête du premier lancement, puis du second :

| Requête | Matérialisation, passages 1 et 2 | Redaction | Total, passages 1 et 2 |
|---:|---|---:|---|
| 1 | 103 et 138 | 83 | 479 et 525 |
| 2 | 477 et 393 | 326 | 1 157 et 1 291 |
| 3 | 707 et 715 | 521 | 1 215 et 1 258 |
| 4 | 222 et 241 | 213 | 854 et 741 |
| 5 | 906 et 989 | 831 | 1 557 et 1 572 |


| Requête | Fichiers redigés | Octets | Matérialisation, passages 1 et 2 | Redaction | Total, passages 1 et 2 |
|---:|---:|---:|---|---:|---|
| 1 | 23 | 170 822 | 112 et 93 | 79 | 423 et 458 |
| 2 | 86 | 628 644 | 316 et 264 | 258 | 871 et 721 |
| 3 | 83 | 1 063 255 | 491 et 425 | 479 | 939 et 835 |
| 4 | 32 | 316 056 | 186 et 167 | 161 | 581 et 510 |
| 5 | 80 | 1 483 683 | 643 et 583 | 597 | 1 178 et 991 |

La redaction médiane dépasse la moitié de la matérialisation médiane pour les cinq requêtes, dans les deux lancements : c'en est le premier poste. Le second passage relit les mêmes fichiers et octets, donc redige à nouveau.
