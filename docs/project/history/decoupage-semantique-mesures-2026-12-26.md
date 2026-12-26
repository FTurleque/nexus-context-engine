# Découpage sémantique par segments : mesures (2026-12-26)

Relevé du change OpenSpec `decoupage-semantique-par-segments` (tâches 5.1 et 5.2). Il compare un vecteur par fichier et un vecteur par segment de 12 000 caractères au plus.

## Verdict

- Aucune métrique ne passe sous son seuil, mais les trois baissent par rapport au code de `main` : `recallAt3` de 0,389 à 0,306, `hitAt3` de 0,833 à 0,667 et `mrrAt3` de 0,667 à 0,444 avec 32 segments au plus. Ce banc ne vise que des sujets traités au début des fichiers : il ne mesure pas l'apport du découpage pour un sujet placé plus loin.
- L'indexation complète du dépôt passe de 220 s à 276 s, et l'index vectoriel de 4,79 Mo à 6,08 Mo, d'un segment à 32 segments par fichier.

## Conditions

Windows 10, RTX 3060, Ollama 0.40.25 local, `qwen3-embedding:0.6b`, 1 024 dimensions. Une exécution par cas ; arbre et code de référence de `main` : `a88eb577`.

## Qualité, corpus `pr`

`RealSemanticSearchBenchmarkTest`, six requêtes, 116 fichiers. La durée est celle de l'indexation.

| Cas | Segments | Indexation | Index vectoriel | recallAt3 | hitAt3 | mrrAt3 |
|---|---:|---:|---:|---:|---:|---:|
| seuil | | | | 0,25 | 0,33 | 0,20 |
| code de `main`, un vecteur par fichier | 116 | 32,3 s | 507 Ko | 0,389 | 0,833 | 0,667 |
| découpage, un segment par fichier | 116 | 23,1 s | 508 Ko | 0,306 | 0,667 | 0,472 |
| découpage, 32 segments au plus | 215 | 39,2 s | 935 Ko | 0,306 | 0,667 | 0,444 |
| découpage, 256 segments au plus | 227 | 39,8 s | 986 Ko | 0,306 | 0,667 | 0,444 |
| découpage, 256 segments, fenêtre de 6 000 | 394 | 40,8 s | 1 702 Ko | 0,278 | 0,500 | 0,389 |

`docs/developer/openspec-traceability.md` entre dans le top 3 de cinq requêtes sur six dès 32 segments. Ce fichier est exclu du corpus `full` et reste dans le corpus `pr`.

## Indexation du dépôt

`index --rebuild` par la CLI, 1 133 fichiers.

| Cas | Durée | Index vectoriel |
|---|---:|---:|
| sémantique désactivé | 152,5 s | |
| code de `main` | 248,8 s | 4,79 Mo |
| découpage, un segment par fichier | 220,2 s | 4,79 Mo |
| découpage, 32 segments au plus | 276,3 s | 6,08 Mo |
| découpage, 256 segments au plus | 295,1 s | 6,13 Mo |

Avec 32 segments au plus, un seul fichier dépasse la borne : `docs/developer/openspec-traceability.md`, 282 lignes non couvertes.
