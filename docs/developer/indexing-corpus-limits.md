# Limites globales du corpus d'indexation

NEXUS borne séparément le parcours, le volume lu et les documents retenus en mémoire : un repository hostile ou très volumineux ne donne pas un travail non borné.

## Limites par défaut

| Limite | Défaut | Maximum | Portée |
|---|---:|---:|---|
| `NEXUS_MAX_INDEX_FILES` | `100000` | `1000000` | nombre d'entrées non racine rencontrées par le walk : fichiers, répertoires et entrées ensuite ignorées |
| `NEXUS_MAX_INDEX_TOTAL_BYTES` | `2147483648` (2 GiB) | `17179869184` (16 GiB) | octets lus dans les fichiers retenus par les contrôles |
| `NEXUS_MAX_FILE_SIZE_BYTES` | `8388608` (8 MiB) | `268435456` (256 MiB) | taille maximale d'un fichier individuel |
| batch index dérivé | `128` documents | non réglable | nombre maximal de contenus source retenus simultanément avant flush Lucene |
| batch index dérivé | `16777216` octets (16 MiB) | non réglable | volume source maximal retenu simultanément avant flush Lucene |

Une valeur nulle, négative, illisible ou au-delà du maximum est une erreur.

## Parcours et volume

Chaque entrée non racine compte avant la décision d'exclusion. Un sous-arbre exclu compte pour une entrée, car il n'est pas visité.

Les octets se débitent bloc par bloc, au fil de la lecture, après les exclusions, le refus des liens et des entrées non régulières, le confinement `ProjectPathGuard` et la limite par fichier. Un binaire ne coûte que les blocs lus jusqu'à son premier octet nul. Un fichier d'ignore est débité deux fois, comme règle puis comme texte.

Le premier octet ou la première entrée au-delà d'une borne lève une `IOException` : aucun corpus tronqué n'est rendu. Au scan initial comme au contrôle final, le projet passe `FAILED` et n'est plus servi.

Tout fichier texte compte, configuration et jeux de données compris : écarter ces derniers par `.nexusignore` avant de relever une borne.

## Durée

L'indexation n'a pas d'échéance. La redaction en est la part dominante sur de gros fichiers de données : 2 à 5 Mio/s sur un poste, soit 41 s pour 84 Mio de JSON.

## Diagnostics

Les binaires, les fichiers générés, les fichiers sensibles et les fichiers décodés en ISO-8859-1 donnent chacun un nombre, sans chemin. Un fichier trop gros, un lien symbolique, une entrée non régulière ou illisible et un fichier refusé par son analyseur donnent chacun un diagnostic à leur nom. Un rapport en borne le détail par code et compte les autres ([règle et valeur](indexing-pipeline.md#diagnostics-dindexation)).

## Mémoire

Les documents partent vers Lucene et les embeddings par lots, vidés avant 128 documents ou 16 MiB ; un fichier plus grand forme seul un lot. Un échec en cours de reconstruction laisse le projet `FAILED`, et l'indexation suivante reconstruit tout.

## Preuves et benchmarks

`.github/workflows/scanner-corpus-benchmark.yml` exécute un benchmark hermétique dédié :

- profil PR `ci` : 2 000 petits fichiers ;
- profil manuel `full` : 10 000 ;
- le rapport `target/scanner-corpus-benchmark.json` vérifie le nombre de fichiers et le volume exact ; `scripts/verify-benchmark-thresholds.py scanner` y applique le budget de scan de `ci` : 5 000 ms, `full` : 30 000 ms. Le budget `ci` vaut plus de dix fois le pire scan relevé sur `ubuntu-24.04` (452 ms), le budget `full` reste celui d'avant faute de relevé du profil sur ce runner ; voir [le relevé daté](../project/history/performance-benchmark-thresholds-measures-2026-12-17.md) ;
- un corpus mixte du même nombre de fichiers, à parts égales de YAML, JSON, Markdown et scripts, suit le même budget de durée ; le contrôle échoue si un fichier généré n'est pas retenu, en nommant le type et les deux nombres ;
- il rapporte aussi, sans budget, la part du hachage dans le scan initial et dans le scan final (`hashingSmallFiles`, `hashingMediumFiles`) ; voir [indexing-pipeline.md](indexing-pipeline.md#double-hachage).

`ProjectScannerCorpusLimitTest` et `ProjectScannerTest` couvrent chaque borne à N et N+1.
