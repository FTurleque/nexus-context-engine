---
id: DATA-0088
title: "Conserver le journal rollback SQLite et ne réévaluer WAL que sur mesure répétée"
domain: data
rules: false
---

# Conserver le journal rollback SQLite et ne réévaluer WAL que sur mesure répétée

## Context

SQLite n'admet qu'un écrivain à la fois. Le mode WAL améliore surtout la coexistence des lecteurs et de l'écrivain ; il ne supprime pas la sérialisation des écritures, traitée par des transactions courtes, une publication unique et une politique de reprise ([DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md)).

Le benchmark de scale compare les deux modes : 40 transactions sur un projet de 100 000 symboles pendant des recherches sur un autre (deux exécutions Linux, [résultats](../../project/history/scale-regression-results.md)).

| Mesure | Run 1 DELETE | Run 1 WAL | Run 2 DELETE | Run 2 WAL |
|---|---:|---:|---:|---:|
| Reader p95 | 104,4 ms | 72,6 ms | 73,6 ms | 73,4 ms |
| Writer total | 225 ms | 39 ms | 139 ms | 36 ms |
| Erreurs reader | 0 | 0 | 0 | 0 |

La règle fixée avant la mesure demandait un gain reader p95 répété d'au moins 25 %, sans régression writer ni recovery. Le gain est de 30,4 % puis de 0,3 % : il n'est pas répété.

Alternative étudiée à l'époque (2026-11-09) : WAL, plus rapide en écriture et sans blocage des lecteurs, mais avec des fichiers `-wal` et `-shm` à protéger comme la base, des checkpoints à surveiller et une incompatibilité avec les systèmes de fichiers réseau, que [SEC-0082](SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md) ne qualifie pas.

## Decision

**Statut : proposée (2026-11-09).** Responsable : propriétaire du dépôt.

La base canonique garde le journal rollback (`delete`), mode par défaut de SQLite. Le gain de lecture attendu de WAL n'est pas reproduit, et `delete` ne laisse qu'un fichier persistant à protéger.

- Aucun code de production, migration ou helper n'émet de `PRAGMA journal_mode` qui change ce mode. Le benchmark de scale garde la comparaison sur ses propres bases.
- WAL n'est réévalué que si deux conditions sont réunies : une charge réelle ou un scénario reproductible montre une contention lecture/écriture qui pénalise l'utilisateur ; des exécutions répétées, sur protocole identique, montrent chacune un gain reader p95 d'au moins 25 %, sans régression writer ni recovery.

Périmètre : bases ouvertes par `SqliteDatabase`. Hors périmètre : `synchronous`, transaction de publication et reprise des écritures.

## Do's and Don'ts

### Do

- Laisser chaque connexion de `SqliteDatabase` en journal `delete`.
- Réévaluer WAL par le benchmark répété, selon la règle des 25 %.
- Tenir la comparaison DELETE/WAL dans le seul benchmark de scale.

### Don't

- Ne pas activer WAL, `truncate`, `persist`, `memory` ou `off` sur la base canonique sans un ADR qui remplace celui-ci.
- Ne pas adopter WAL sur une exécution unique ou sur le seul gain writer.

## Consequences

### Positive

- Permissions, sauvegarde et suppression portent sur un seul fichier persistant.
- Le comportement est le même sur tous les systèmes de fichiers qualifiés.
- Un changement de mode échoue en CI.

### Negative

- L'écriture est plus lente qu'en WAL dans la mesure citée.
- Les lecteurs attendent le commit d'un écrivain concurrent.

### Risks

- Une charge multi-processus révèle une contention : benchmark conservé et condition de réévaluation.
- Une dépendance ou un helper change le mode : test du mode sur une connexion de `SqliteDatabase`.
- Retour en arrière : passer à WAL inscrit le mode dans le fichier de base. Réexaminer la décision si les deux conditions sont réunies, si SQLite admet plusieurs écrivains, si un système de fichiers qualifié pose un problème mesuré ou si la politique `synchronous` change.

## Compliance and Enforcement

### Automated Enforcement

- `SqliteDatabaseHardeningTest.keepsTheRollbackJournalOnEveryConnection` : `PRAGMA journal_mode` vaut `delete`.
- `ScaleRegressionBenchmarkTest`, dans son workflow dédié : mesure les deux modes et exige zéro erreur reader.

### Manual Enforcement

- La revue vérifie qu'un `PRAGMA journal_mode` ajouté en production cite l'ADR de remplacement et ses mesures.

## References

- Changement OpenSpec : `sprint-11-finitions-et-micro-optimisations` (D3).
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : audit du 2026-10-17 (AUD-PRF-10) ; [protocole du benchmark](../../developer/scale-regression-benchmark.md), [contention d'écriture](../../developer/sqlite-write-contention.md) ; décision liée [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md).
- Complète : [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md).
- Remplace : — · Remplacé par : —
