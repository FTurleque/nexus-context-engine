---
id: BE-0091
title: "Borner le corpus full de la qualification sémantique réelle : le dépôt sans documents datés ni tests, ajusté avant la borne de temps"
domain: backend
rules: false
---

# Borner le corpus full de la qualification sémantique réelle : le dépôt sans documents datés ni tests, ajusté avant la borne de temps

## Context

[BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) exécute le corpus `full` sur `main` en 180 minutes au plus, borne fixée pour environ 620 000 tokens. La durée suit le texte indexé, car les embeddings sont séquentiels, avec 12 000 caractères au plus par fichier.

Le dépôt a grossi plus vite que la marge : deux runs de novembre 2026 ont réussi avec environ 1,3 million de tokens (2 h 02 et 2 h 35), puis les suivants ont été annulés à 180 minutes. Le corpus entier, d'environ 1,44 million de tokens, demanderait de 2 h 15 à 5 h 05. La croissance vient de documents datés ou archivés et des tests, qu'aucune requête du benchmark ne vise.

Alternatives étudiées à l'époque (2026-12-17) : relever `timeout-minutes` (run de 4 à 5 h, borne de [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) à remplacer, croissance inchangée) ; réduire `full` au corpus `pr` (perd les distracteurs à l'échelle du dépôt, que `full` doit garder).

## Decision

**Statut : acceptée (2026-12-17).** Responsable : propriétaire du dépôt.

Le corpus `full` est le dépôt sans ses documents datés ou archivés ni ses tests, et son volume est plafonné au build. Ce choix ramène la charge à celle pour laquelle les 180 minutes ont été fixées, sans toucher aux seuils.

- Sont exclus `openspec/changes/`, `docs/project/audits/`, `docs/project/history/` (ADR remplacés compris) et toute source sous `src/test/`. `RealSemanticBenchmarkCorpus.FULL_EXCLUDED_PREFIXES` porte les préfixes. Le mot « complet » de [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) s'entend ainsi.
- `FULL_EMBEDDING_CHARS_BUDGET` vaut 2 900 000 caractères : environ 702 000 tokens, soit 157 minutes au débit le plus lent observé (78,6 tokens/s). Chaque build le vérifie, avec la présence des chemins pertinents.
- Quand le corpus approche de la borne de temps, il est ajusté avant `timeout-minutes`. Relever les 180 minutes demande un ADR qui remplace [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md).

Périmètre : contenu et volume de `full`. Hors périmètre, inchangés : les six requêtes et leurs chemins pertinents, les seuils `recallAt3`, `hitAt3` et `mrrAt3`, la borne de 45 minutes de `pr` et l'interdiction d'annuler un run de `main`.

## Do's and Don'ts

### Do

- Limiter `FULL_EXCLUDED_PREFIXES` à des documents datés, archivés ou produits par la livraison, et aux sources de test.
- Garder dans `full` chaque chemin pertinent d'une requête.
- Réduire le corpus ou son plafond avant d'augmenter `timeout-minutes`.

### Don't

- Ne pas relever `FULL_EMBEDDING_CHARS_BUDGET` sans une mesure de débit (`throughput.json`) qui justifie la marge sous 180 minutes.
- Ne pas exclure un chemin pertinent pour faire tenir le corpus.
- Ne pas abaisser un seuil pour compenser un corpus plus petit.

## Consequences

### Positive

- Le run `full` termine : celui du 2026-12-18 (535 fichiers, 646 137 tokens) a duré 1 h 39 et respecte les seuils (`recallAt3` 0,417, `hitAt3` 0,833, `mrrAt3` 0,583).
- Une croissance trop forte échoue sur la PR qui l'apporte.

### Negative

- Une régression visible seulement sur les tests ou les documents datés n'est pas détectée.

### Risks

- La qualité passe sous un seuil : seuils inchangés, vérifiés par un run `full`.
- La documentation courante dépasse seule le plafond : le build échoue et les exclusions sont réexaminées avant toute hausse.
- Le débit descend sous 78,6 tokens/s : plafond révisé sur mesure.
- Retour en arrière : aucune migration, mais retirer les exclusions impose de revoir le plafond et la borne de 180 minutes, donc un ADR qui remplace [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md). Réexaminer la décision si l'un de ces cas survient, si un modèle ou un runtime plus rapide permet un corpus plus large ou si une requête vise un document exclu.

## Compliance and Enforcement

### Automated Enforcement

- `RealSemanticBenchmarkCorpusTest` : exclusions, plafond à N et N+1, chemins pertinents et volume du dépôt, lancé par `mvnw verify`.
- `scripts/release/test-final-audit-contracts.sh` : borne de 180 minutes du workflow.

### Manual Enforcement

- La revue vérifie que toute exclusion ajoutée porte sur un document qu'aucune requête ne vise.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 10, exigences de qualité](../arc42/10-exigences-qualite.md).
- Étude ou PR : PR #426 ; runs annulés 45904977189, 47028183558, 50017325261 ; run de preuve 50361197531 ; [recherche sémantique](../../developer/semantic-search.md).
- Complète : [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md).
- Complété par : [BE-0097](BE-0097-qualifier-la-recherche-semantique-reelle-sur-un-corpus-de-volume-fixe.md) (langages et segments des corpus), [BE-0099](BE-0099-exclure-les-sources-de-controle-du-corpus-full.md) (sources de contrôle exclues par suffixe), [BE-0102](BE-0102-exclure-les-specs-de-reference-du-corpus-full.md) (spécifications de référence exclues).
- Remplace : — · Remplacé par : —
