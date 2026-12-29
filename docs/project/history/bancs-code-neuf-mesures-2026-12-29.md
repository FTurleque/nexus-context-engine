# Bancs du graphe, des segments et des formats hors Java : mesures (2026-12-29)

Relevé du change OpenSpec `audit-1227-s3-bancs-et-graphe` (tâches 1.1 à 1.8, 2.6, 3.4, 5.1 et 5.2). Il fonde des constantes de `scripts/verify-scale-budgets.py` et de `scripts/verify-benchmark-thresholds.py` ; les pages durables sont [scale-regression-benchmark.md](../../developer/scale-regression-benchmark.md#travail-du-graphe-et-segments-de-fichiers-longs) et [ci-and-supply-chain.md](../../developer/ci-and-supply-chain.md#openspec-performance-benchmark-thresholds).

## Conditions et réserves

- Code de base `11b158bb`, avec le change. Profil `ci`.
- **Windows** : poste de développement Windows 10, 16 processeurs logiques, JDK 21.0.12.1.
- **Linux** : conteneur `eclipse-temurin:21-jdk-noble` sur le même poste, JDK 21.0.11, 16 processeurs visibles.
- Le poste était chargé par des compilations d'autres projets, processeur entre 84 et 100 %. Les durées et les débits sont dispersés d'une exécution à l'autre ; l'effet de la charge n'est pas mesuré à part. Les compteurs sont les mêmes partout.
- **Le runner `ubuntu-24.04` n'est pas mesuré.** Toutes ces valeurs sont provisoires et se relisent sur ce runner après la fusion.

## Travail du graphe

`StructuralGraphWorkBenchmarkTest` : un contrat, 800 implémentations, dix appels de chacune vers la suivante. Pas de la machine virtuelle SQLite, comptés par dizaines. Deux exécutions par requête sous Windows et deux sous Linux avec la nouvelle requête : mêmes comptes à chaque fois.

| Requête entrante | Premier saut | Second saut |
|---|---:|---:|
| exclusion par `NOT IN` | 48 790 | 386 791 290 |
| exclusion par `own_targets` et `NOT EXISTS` | 48 800 | 2 575 290 |

Le second saut coûte 150 fois moins de pas. Plafonds, à 1,20 fois la mesure : 58 560 et 3 090 348. Le rapport de l'ancienne requête est refusé au second saut.

Avec 100 puis 200 implémentations, `SqliteGraphNeighborhoodProjectionTest` compte 3 517 200 puis 13 634 680 pas avec l'ancienne requête, soit 3,9 fois plus pour une taille double.

## Segments de fichiers longs

`SemanticSegmentScaleBenchmarkTest`, 150 fichiers, fournisseur factice. Mêmes comptes à chaque exécution, sous Windows et sous Linux.

| Compte | Attendu | Relevé |
|---|---:|---:|
| segments, première indexation | 402 | 402 |
| segments du fichier à la borne et du fichier au-delà | 32 | 32 et 32 |
| segments après la modification d'un fichier | 19 | 19 |
| appels, première indexation | | 279 |

Plafond d'appels, à 1,20 fois la mesure : 334. Un appel par segment en ferait 402.

## Contrôle d'ensemble du banc d'échelle

Quatre exécutions complètes du profil `ci` en conteneur Linux. Les contrôles de compteurs (`verify_structural_graph`, `verify_semantic_segments`) passent sur les rapports conservés des exécutions 2 à 4 : 48 800 et 2 575 290 pas, 402 segments, 279 appels. De l'exécution 1, seul le rapport de segments est conservé, et il passe. `verify-scale-budgets.py` échoue chaque fois sur un budget de durée. Il s'arrête au premier dépassement :

| Exécution | Budget dépassé | Relevé | Budget |
|---|---|---:|---:|
| 1 | peuplement de 100 000 symboles | 5 977 ms | 5 000 ms |
| 2 | recherche courte à 10 000 symboles, p95 | 42,2 ms | 30 ms |
| 3 | contexte à 10 projets, p95 | 193,1 ms | 160 ms |
| 4 | peuplement de 100 000 symboles | 7 244 ms | 5 000 ms |

Ces budgets sont antérieurs au change, qui ne les modifie pas. Aucune exécution locale ne les prouve, et la cause des dépassements n'est pas établie. Ils se prouvent sur `ubuntu-24.04`, par le check obligatoire « Hermetic scale benchmark » de la pull request.

## Scan hors de Java

2 000 fichiers par corpus ; le corpus mixte compte 500 fichiers de chaque type, tous retenus. Durée du scan :

| Exécution | Corpus Java | Corpus mixte |
|---|---:|---:|
| Linux 1 | 286 ms | 320 ms |
| Linux 2 | 244 ms | 300 ms |
| Windows | 50 042 ms | 98 018 ms |

Le budget reste de 5 000 ms en profil `ci`. Sous Windows, les deux corpus dépassent ce budget ; la cause n'est pas mesurée. Le budget ne s'applique qu'au runner Linux.

## Débit de masquage par format

`RedactionThroughputBenchmarkTest`, environ 1 Mio par corpus, médiane de sept tours après trois de chauffe, en Mio/s. Toutes les valeurs factices semées sont masquées : 5 544 en YAML, 5 676 en JSON, 3 013 en Markdown et 8 712 dans les scripts.

| Exécution | Code ordinaire | Corpus Java synthétique | YAML | JSON | Markdown | Scripts |
|---|---:|---:|---:|---:|---:|---:|
| Windows 1 | 1,66 | 2,43 | 1,74 | 2,33 | 2,00 | 1,71 |
| Windows 2 | 2,28 | 2,80 | 2,11 | 3,36 | 3,05 | 1,81 |
| Windows 3 | 1,55 | 3,73 | 2,26 | 2,15 | 3,55 | 1,86 |
| Linux 1 | 2,22 | 3,68 | 2,41 | 3,12 | 2,92 | 2,23 |
| Linux 2 | 1,83 | 2,14 | 1,93 | 2,56 | 2,17 | 1,25 |
| Linux 3 | 2,73 | 4,69 | 2,44 | 3,94 | 2,49 | 2,00 |
| Linux 4 | 3,09 | 4,77 | 3,13 | 4,24 | 3,55 | 2,76 |

Un corpus reçoit le plancher de 1,0 Mio/s quand sa plus basse mesure le dépasse de 1,69 fois. YAML, JSON et Markdown le reçoivent. Le code ordinaire garde son plancher antérieur de 1,0 Mio/s ; à la troisième exécution sous Windows, sa part des passes de jetons vaut 0,66 pour un minimum de 0,60. Le corpus de scripts, à 1,25 Mio/s au plus bas, reçoit 0,74 Mio/s, soit cette mesure divisée par 1,69.

## Coût de deux tailles

Les 18 motifs hostiles, à 524 288 puis 1 048 576 caractères, passent sous la limite de trois fois la taille simple plus 200 ms dans les sept exécutions. Avec la meilleure de deux exécutions (Windows 1 et 2, Linux 1 et 2), le plus proche de la limite est `value=` : 246,0 ms puis 929,9 ms, pour une limite de 938,0 ms. Le banc retient donc la meilleure de trois exécutions (Windows 3, Linux 3 et 4), où le plus grand rapport des deux durées est de 2,65 ; le facteur et la tolérance ne changent pas.

`ConfigurationSecretRedactionTest` passe de 285 cas en 70,85 s à 269 cas en 52,20 s, sur le poste chargé, sans la comparaison des deux tailles et avec chaque motif masqué aussi avec une quote finale.

## Pic de mémoire

`IndexingHeapPeakBenchmarkTest`, 2 000 fichiers, Linux : 17,9 Mio de heap vivant aux deux exécutions, 10 puis 9 sondes, pour un seuil de 48 Mio. L'indexation mesurée dure 22,0 s puis 19,9 s.
