# Sujets traités tard dans un fichier : mesures (2026-12-29)

Relevé du change OpenSpec `audit-1227-s3-bancs-et-graphe` (tâche 4.3). Il compare un segment par fichier, réglage de la CI, et 32 segments par fichier, réglage par défaut du produit, sur des requêtes dont la réponse commence après le 12 000e caractère de son fichier. Page durable : [semantic-search.md](../../developer/semantic-search.md#mesurer-les-sujets-traités-tard-dans-un-fichier).

## Verdict

- Avec 32 segments, trois des six fichiers attendus entrent dans les trois premiers résultats, tous au premier rang, contre deux avec un seul segment.
- Le gain n'est pas général : deux requêtes gagnent le premier rang, une perd son troisième rang, deux échouent dans les deux cas.
- Six requêtes et une exécution par cas situent un ordre de grandeur. Aucun seuil n'en découle.

## Conditions

Windows 10, Ryzen 7 5700G, RTX 3060, Ollama 0.40.26 local, `qwen3-embedding:0.6b` (`ac6da0dfba84`), 1 024 dimensions. Code et documentation de `11b158bb`, avec les pages modifiées par le change. Corpus `pr`, 117 fichiers, jeu de requêtes `late`. Le poste était chargé par d'autres compilations : les durées sont indicatives. Le runner `ubuntu-24.04` n'est pas mesuré.

## Mesures

| Cas | Segments | Indexation | Index vectoriel | recallAt3 | hitAt3 | mrrAt3 | Recherche moyenne |
|---|---:|---:|---:|---:|---:|---:|---:|
| recherche lexicale seule | | 12,5 à 19,8 s | | 0,000 | 0,000 | 0,000 | 119 à 135 ms |
| un segment par fichier | 117 | 50,8 s | 512 Ko | 0,333 | 0,333 | 0,222 | 218 ms |
| 32 segments au plus | 224 | 43,7 s | 974 Ko | 0,500 | 0,500 | 0,500 | 181 ms |

La recherche lexicale ne trouve aucun des fichiers : les requêtes sont en anglais et reformulent des passages en français.

Rang du fichier attendu, absent au-delà de trois :

| Fichier attendu | Un segment | 32 segments |
|---|---:|---:|
| `docs/developer/reproduce-and-debug.md` | absent | 1 |
| `docs/developer/ci-and-supply-chain.md` | absent | 1 |
| `docs/developer/indexing-pipeline.md` | absent | absent |
| `docs/developer/search-ranking.md` | 1 | 1 |
| `docs/developer/release-and-recovery.md` | 3 | absent |
| `core/src/main/java/com/nexus/context/FederatedContextService.java` | absent | absent |

`docs/developer/openspec-traceability.md` entre dans les trois premiers résultats des six requêtes à 32 segments, contre une à un segment. Ce fichier est exclu du corpus `full` et reste dans le corpus `pr`.
