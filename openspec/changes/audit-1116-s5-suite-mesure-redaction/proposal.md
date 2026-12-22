# Proposition

## Why

`AUD-PRF-03` reste partiel : la redaction unique est livrée, mais son gain n'est pas démontré (tâche 8.4 de `openspec/changes/archive/2026-12-18-audit-1116-s5-frontieres-coeur-api-index/tasks.md`, non cochée).

- [Existant vérifié] Le commit `0234472f` ajoute `RedactedText` ; les sessions lexicale et sémantique réutilisent le texte marqué (`SearchDocument.safeContent`).
- [Écart] La métrique demandée, `portfolio.totalFullIndexMs`, ne peut pas montrer ce gain. `ScaleRegressionBenchmarkTest#createPortfolioProject` écrit deux fichiers de quelques centaines d'octets par projet : au plus 100 projets, soit de l'ordre de 60 Ko. Au débit relevé par l'audit (environ 0,23 s par Mo et par passe), deux passes évitées valent de l'ordre de 30 ms, pour un total mesuré d'environ 21 s.

## What Changes

- [Décision] Mesurer avant (`0234472f^`) et après (`0234472f`) l'indexation complète d'un corpus de plusieurs Mo de sources, en paires alternées sur le même poste.
- [Décision] Fermer `AUD-PRF-03` sur cette mesure, que le gain soit démontré ou non (porteur, 2026-12-22).
- [Décision] Consigner les valeurs dans un relevé daté de `docs/project/history/`, quel que soit le résultat, avec la raison pour laquelle `portfolio.totalFullIndexMs` ne convient pas.

## Type de changement

documentaire (mesure et relevé ; aucun code de production).

## Périmètre et exclusions

**Dans le périmètre :**
- La mesure, le relevé daté et son entrée d'index.

**Hors périmètre :**
- Tout seuil ou job CI nouveau, tout changement du banc `ScaleRegressionBenchmarkTest`.
- La correction d'un éventuel résultat défavorable : il est consigné et remonté.

## Capabilities

### New Capabilities

### Modified Capabilities

## Impact

- `docs/project/history/redaction-unique-indexation-measures-<date>.md`, `docs/project/history/README.md`.
