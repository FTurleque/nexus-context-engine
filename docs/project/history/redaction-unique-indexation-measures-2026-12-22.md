# Redaction unique à l'indexation : avant et après (2026-12-22)

Relevé de `AUD-PRF-03` (audit du 2026-11-16, change OpenSpec `audit-1116-s5-suite-mesure-redaction`). Il compare la durée d'une indexation complète avant et après le commit `0234472f`, qui ne redige chaque fichier qu'une fois par indexation.

## Verdict

**Gain démontré** selon le critère fixé avant la mesure (médiane des différences positive et au moins 9 paires sur 10 dans le même sens) : 9 paires sur 10 sont plus rapides après le changement, avec une différence médiane de 4,5 s. La médiane passe de 42,4 s à 36,1 s. L'ampleur est indicative : les différences vont de −0,7 s à +12,4 s.

## Protocole

- Versions : `c461ef96` (avant, parent direct) et `0234472f` (après), construites par `./mvnw`. SHA-256 des JAR : `1511c84a…fb390` et `98a68bcb…34bd37`.
- Corpus : export Git de `b74e284a`, soit 1 424 fichiers dont 1 168 indexés dans chacune des 22 exécutions.
- Commande : `index <projet> --rebuild --json` sur un `NEXUS_HOME` neuf à chaque exécution ; la durée est `report.durationMs`.
- Une paire de chauffe exclue, puis dix paires dont l'ordre alterne (avant puis après, après puis avant).
- Poste de développement Windows 10, JDK 24.0.1. Aucune compilation ni aucun test pendant la série, mais le poste n'était pas au repos : des fichiers y étaient édités.

## Valeurs

| Paire | Avant (ms) | Après (ms) | Différence (ms) |
|---|---|---|---|
| 0 (chauffe, exclue) | 40 911 | 38 693 | 2 218 |
| 1 | 38 214 | 34 334 | 3 880 |
| 2 | 37 112 | 37 770 | −658 |
| 3 | 44 784 | 38 682 | 6 102 |
| 4 | 44 310 | 33 224 | 11 086 |
| 5 | 46 986 | 43 270 | 3 716 |
| 6 | 36 444 | 30 501 | 5 943 |
| 7 | 40 517 | 39 613 | 904 |
| 8 | 46 493 | 41 278 | 5 215 |
| 9 | 44 440 | 32 057 | 12 383 |
| 10 | 31 767 | 31 530 | 237 |

## Limites

- L'index sémantique est désactivé : seule la redaction évitée sur le chemin lexical est mesurée.
- `portfolio.totalFullIndexMs`, la mesure demandée par l'audit, indexe environ 60 Ko : le gain attendu y est de l'ordre de 30 ms sur 21 s, sous la variation d'une exécution à l'autre. Elle ne peut pas trancher ce constat.
