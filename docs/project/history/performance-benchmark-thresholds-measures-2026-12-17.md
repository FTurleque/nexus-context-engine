# Seuils des bancs de performance secondaires (2026-12-17)

Relevé de `AUD-PRF-04` (audit du 2026-11-16, changement OpenSpec `audit-1116-s1-ci-et-mesures`, tâches 5.1 à 5.6). Il fonde les constantes de `scripts/verify-benchmark-thresholds.py` ; la page durable est [ci-and-supply-chain.md](../../developer/ci-and-supply-chain.md#openspec-performance-benchmark-thresholds).

## Conditions et réserves

- **Relevés locaux** (redaction, heap, scanner, Lucene, Git) : poste de développement Windows 10, 16 processeurs logiques, JDK `21.0.12.1` (Microsoft), `./mvnw -B -ntp -pl core test -Dnexus.scale.benchmark.enabled=true …` avec le profil `ci`. Le poste était **chargé** : plusieurs sessions d'implémentation compilaient et testaient en parallèle dans d'autres worktrees. Les durées absolues ne sont donc pas comparables à un runner ; les rapports entre mesures d'un même run le sont davantage.
- **Relevés runner** (scanner, Lucene, Git) : journaux des runs GitHub Actions existants, lus avec `gh run view <run> --log` sans télécharger d'artefact. Les workflows tournent sur `ubuntu-24.04` (Linux) et `windows-2025` (Windows), JDK `21` flottant au moment des runs. Aucun run n'a encore pris les mesures de redaction ni de heap sur `ubuntu-24.04` avec le JDK `21.0.12+101.0.LTS` : ces deux seuils sont posés depuis les relevés locaux avec une marge, et suivis comme `partiel` dans la matrice de traçabilité jusqu'au premier run des nouveaux workflows.
- Un seuil absolu n'est jamais posé sur un rapport de durées d'un poste de développement : les marges ci-dessous sont des marges contre la variance observée.

## Débit de redaction (`RedactionThroughputBenchmarkTest`, politique `secret-redaction-v11`)

Trois exécutions locales consécutives, médiane de 7 tours après 3 tours de chauffe, débit en Mio de caractères par seconde (`chars / 1 048 576 / redactMs`), et part des neuf passes de jetons sans filtre dans `redact` :

| Exécution | Code ordinaire 1 Mo : débit / part | Corpus synthétique (2 000 fichiers) : débit / part |
|---|---|---|
| 1 | 3,22 Mio/s / 0,94 | 5,31 Mio/s / 0,85 |
| 2 | 4,82 Mio/s / 0,82 | 6,87 Mio/s / 1,14 |
| 3 | 4,60 Mio/s / 1,08 | 1,69 Mio/s / 1,07 |

La troisième exécution du corpus synthétique (`redact` à 2 051 ms contre 506 à 654 ms ailleurs) est celle d'un poste chargé : elle sert de pire cas. Avant le pré-filtre, la part des passes valait 0,43 à 0,49 ([relevé du 2026-11-11](redaction-token-passes-measures-2026-11-11.md)).

**Seuils retenus** : débit minimal de 1,0 Mio/s sur chacun des deux corpus (le pire relevé local, 1,69 Mio/s, vaut 1,69 fois le seuil ; le relevé courant, 3 fois ou plus) et part minimale de 0,60, qui sépare les 0,82 à 1,14 mesurés des 0,43 à 0,49 d'avant le pré-filtre. La part de passes de jetons mesure la présence du pré-filtre, pas un débit : elle ne voit pas une régression de `redact` hors des neuf passes, que seul le plancher de débit attrape. Le rapport à la base de la PR (option de l'audit, comme `scale-benchmark`) est écarté : il doublerait la durée du job pour un gain que la part de passes, rapport interne à un même run, donne déjà.

## Pic de heap de l'indexation (`IndexingHeapPeakBenchmarkTest`, profil `ci`, 2 000 fichiers)

| Exécution | `peakLiveHeapBytes` | `peakUsedHeapBytes` | `liveGrowthBytesPerFile` |
|---|---|---|---|
| 1 | 21,18 Mo (20,2 MiB) | 310,6 Mo | 6 161 |
| 2 | 21,17 Mo (20,2 MiB) | 100,9 Mo | 6 156 |

Le heap vivant, mesuré après collection forcée, est stable à 0,03 % près d'une exécution à l'autre et concorde avec le [relevé du 2026-11-07](indexing-heap-and-hashing-measures-2026-11-07.md) (22,3 MiB pour 2 000 fichiers, 111,9 MiB pour 20 000). Le heap occupé échantillonné varie d'un facteur 3 selon le moment du ramasse-miettes : il n'est pas retenu.

**Seuils retenus** : `peakLiveHeapBytes` au plus 48 MiB en profil `ci` et 256 MiB en profil `full`, soit 2,4 fois le relevé local du profil `ci` (20,2 MiB) et 2,7 fois celui du runner (17,7 MiB, voir ci-dessous) ; le profil `full` (256 MiB) vaut 2,3 fois le relevé du 2026-11-07 pour 20 000 fichiers (111,9 MiB). Une rétention doublée par un changement du pipeline passe encore sous 48 MiB ; une rétention de plus de 2,4 fois échoue. Le rapport doit porter au moins une sonde de heap vivant (`liveProbes`) : un rebuild trop court pour être sondé laisse `peakLiveHeapBytes` à 0 et échoue au lieu de passer. Le profil `full` n'est pas relevé dans ce document : son seuil dérive du relevé du 2026-11-07.

## Gain p95 du cycle de vie Lucene et du cache Git

Relevés des runs de PR et de `push` sur `main` entre le 2026-11-09 et le 2026-11-26 (journaux de `lucene-lifecycle-benchmark.yml` : runs 42719958424, 42907072107, 42913657274, 43174326940, 43217709487, 45886557634, 45894732278 ; de `git-context-cache-qualification.yml` : runs 42719958304, 42907072362, 42913657229, 43174327004, 43217709820, 45886557764, 45894732533, 45901232918).

| Gain | Linux (`ubuntu-24.04`) | Windows (`windows-2025`) | Poste local, 2 exécutions |
|---|---|---|---|
| Lucene lexical, `p95ImprovementRatio` | 0,78 à 0,84 | 0,89 à 0,92 | 0,898 et 0,882 |
| Lucene sémantique, `p95ImprovementRatio` | 0,86 à 0,89 | 0,95 à 0,96 | 0,959 et 0,953 |
| Git, `warmP95ImprovementRatio` | 0,34 à 0,71 sur les deux systèmes confondus | idem | 0,638 et 0,699 |

**Planchers retenus** : 0,50 pour chaque domaine Lucene (0,28 sous le minimum observé) et 0,20 pour le cache Git (0,14 sous le minimum observé, dispersion plus large). Le seuil relatif à la base de la PR est écarté pour la même raison que pour la redaction. Réserve sur Lucene : `p95ImprovementRatio` compare le prototype de readers persistants au cycle de vie operation-scoped ; un plancher sur ce gain garde le harnais de qualification, pas directement le cache de readers de production. L'exigence est conservée parce que la spec la porte ; si le mainteneur la juge sans objet, le retrait est un changement du script et de la page.

## Budget du banc du scanner (`ProjectScannerCorpusBudgetBenchmarkTest`, profil `ci`, 2 000 fichiers)

`scanMs` relevé dans les journaux de `scanner-corpus-benchmark.yml` sur `ubuntu-24.04` (runs 43075258929, 43088168160, 43090406551, 43219861802, 45271270388, 45867721791, 45886557679, 45894732297) : 357, 359, 239, 258, 452, 382, 301 et 184 ms. Le budget d'avant était de 30 000 ms, soit 66 fois le pire scan relevé.

Relevé local pour mémoire (deux exécutions) : 20 307 et 24 551 ms pour le même corpus. Le disque d'un poste Windows chargé et l'antivirus rendent ce relevé sans valeur pour un budget de runner ; il montre seulement qu'un budget fondé sur le poste local aurait été faux de deux ordres de grandeur.

**Budgets retenus** : 5 000 ms pour le profil `ci` (plus de 11 fois le pire scan sur le runner), et 30 000 ms inchangé pour le profil `full` (10 000 fichiers, déclenché à la main), faute de relevé de ce profil sur le runner.

## Ce qui reste à confirmer sur le runner

- Premier run de `redaction-throughput-benchmark.yml` et de `indexing-heap-benchmark.yml` sur `ubuntu-24.04` avec le JDK `21.0.12+101.0.LTS` (PR 427, 2026-12-17, mesures affichées par l'étape de vérification) : redaction 4,85 Mio/s (code ordinaire, part 0,82) et 7,33 Mio/s (corpus synthétique, part 1,17) ; heap vivant 17,7 MiB pour 2 000 fichiers. Les seuils (1,0 Mio/s, 0,60, 48 MiB) sont respectés avec 4,9 fois, 1,4 fois et 2,7 fois de marge ; aucun n'est modifié. Un seul run par banc : les seuils de redaction et de heap restent `partiel` jusqu'à une série de runs.
- Relevé du profil `full` du scanner et du heap sur le runner.
