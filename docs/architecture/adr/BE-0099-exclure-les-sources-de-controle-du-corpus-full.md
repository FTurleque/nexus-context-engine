---
id: BE-0099
title: "Exclure du corpus full les règles d'ADR et les contrats de CI, qui sont des sources de contrôle"
domain: backend
rules: false
---

# Exclure du corpus full les règles d'ADR et les contrats de CI, qui sont des sources de contrôle

## Context

[BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) exclut du corpus `full` des dossiers de documents datés et les sources sous `src/test/`, et plafonne son volume à 2 900 000 caractères. Le 2026-12-28, le corpus en compte 2 899 489 : la moindre page ajoutée fait échouer le build.

Les règles `*.rules.ts` et les contrats `*_contracts.py` sont du code de contrôle : ils cherchent une violation et échouent, comme un test. Ils pèsent 239 682 caractères en 35 fichiers, et aucune requête du benchmark ne les vise. Ils vivent à côté des ADR et des scripts, hors de tout dossier exclu.

Alternatives, analyse du 2026-12-28 :

- **Relever le plafond** : [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) l'interdit sans mesure de débit.
- **Exclure `openspec/specs/`** : rend davantage, mais retire des documents en vigueur.
- **Exclure les seules règles d'ADR** : marge de 6,22 % au lieu de 8,28 %, vite consommée.

## Decision

**Statut : acceptée (2026-12-28).** Responsable : propriétaire du dépôt.

Le corpus `full` exclut aussi, par suffixe, les sources de contrôle : `*.rules.ts` et `*_contracts.py`. Ce choix rend environ 8 % de marge sans retirer un document ni du code de production.

- L'exclusion par suffixe s'ajoute aux préfixes et à `src/test/`. La liste des suffixes est fermée.
- Le plafond, les requêtes, leurs chemins pertinents et les seuils de qualité restent ceux de [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md).
- Le build affiche le volume, le plafond et la marge.

Périmètre : `RealSemanticBenchmarkCorpus`, corpus `full`. Hors périmètre : corpus `pr` et indexation des projets par NEXUS.

## Do's and Don'ts

### Do

- Limiter les suffixes exclus à du code dont le seul rôle est de contrôler le dépôt.
- Garder dans `full` chaque chemin pertinent d'une requête.

### Don't

- Ne pas exclure par suffixe une source de production ni une page de documentation.
- Ne pas abaisser un seuil pour compenser un corpus plus petit.

## Consequences

### Positive

- Une page ou une classe ajoutée ne fait plus échouer le build à elle seule.

### Negative

- Ces fichiers ne servent plus de distracteurs dans la mesure `full`.

### Risks

- La mesure `full` passe sous un seuil : retirer l'exclusion et réexaminer [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md).

## Compliance and Enforcement

### Automated Enforcement

- `RealSemanticBenchmarkCorpusTest` : plafond à N et N+1 et chemins pertinents, lancé par `mvnw verify`.

### Manual Enforcement

- La revue vérifie qu'un suffixe ajouté ne désigne que des sources de contrôle.

## References

- Changement OpenSpec : `audit-1227-s1-marge-corpus-et-java-livre`.
- Vues arc42 : [section 10, exigences de qualité](../arc42/10-exigences-qualite.md).
- Étude ou PR : [recherche sémantique](../../developer/semantic-search.md).
- Complète : [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md).
- Remplace : — · Remplacé par : —
