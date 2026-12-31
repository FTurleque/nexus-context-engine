---
id: BE-0102
title: "Exclure du corpus full les spécifications OpenSpec de référence"
domain: backend
rules: false
---

# Exclure du corpus full les spécifications OpenSpec de référence

## Context

[BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) plafonne le corpus `full` à 2 900 000 caractères et [BE-0099](BE-0099-exclure-les-sources-de-controle-du-corpus-full.md) en retire les sources de contrôle. Le 2026-12-31, la CI mesure 2 889 609 caractères sur `main` (commit `ea051654`), soit une marge de 10 391 caractères (0,36 %) : quelques pages ajoutées font échouer le build.

`openspec/specs/` pèse environ 326 000 caractères. Ces spécifications grossissent à chaque changement archivé et aucune requête du benchmark ne les vise.

Sur un poste, `archgate check` écrit en outre deux fichiers `rules.d.ts`, ignorés par Git, que le test compte : environ 24 000 caractères, assez pour dépasser le plafond.

Alternatives, analyse du 2026-12-31 :

- **Relever le plafond** : [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) l'interdit sans mesure de débit.
- **Exclure l'outillage `.claude/` et les schémas OpenSpec** : environ 3,5 % de marge, vite consommée.

## Decision

**Statut : acceptée (2026-12-31).** Responsable : propriétaire du dépôt.

Le corpus `full` exclut `openspec/specs/`. Ce choix rend environ 11 % de marge sans retirer du code de production ni une page de `docs/`.

- `openspec/specs/` rejoint les préfixes exclus. `openspec/schemas/` reste dans le corpus.
- La liste fermée des suffixes exclus reçoit `/rules.d.ts`, fichier généré à côté des règles d'ADR.
- Le plafond, les requêtes, leurs chemins pertinents et les seuils de qualité restent ceux de [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md).

Périmètre : `RealSemanticBenchmarkCorpus`, corpus `full`. Hors périmètre : corpus `pr` et indexation des projets par NEXUS.

## Do's and Don'ts

### Do

- Garder dans `full` chaque chemin pertinent d'une requête.
- Confirmer les seuils par un run `full` avant de fusionner.

### Don't

- Ne pas abaisser un seuil pour compenser un corpus plus petit.
- Ne pas exclure `openspec/specs/` de l'indexation des projets par NEXUS.

## Consequences

### Positive

- Une page ou une classe ajoutée ne fait plus échouer le build à elle seule.
- Le build local réussit après `archgate check`.

### Negative

- Des documents en vigueur ne servent plus de distracteurs dans la mesure `full`, et une régression visible seulement sur eux n'est pas détectée.

### Risks

- La mesure `full` passe sous un seuil : retirer l'exclusion et réexaminer [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md).

## Compliance and Enforcement

### Automated Enforcement

- `RealSemanticBenchmarkCorpusTest` : exclusions, plafond à N et N+1 et chemins pertinents, lancé par `mvnw verify`.

### Manual Enforcement

- La revue vérifie qu'aucune requête ne vise une spécification de référence.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 10, exigences de qualité](../arc42/10-exigences-qualite.md).
- Étude ou PR : [recherche sémantique](../../developer/semantic-search.md).
- Complète : [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md).
- Remplace : — · Remplacé par : —
