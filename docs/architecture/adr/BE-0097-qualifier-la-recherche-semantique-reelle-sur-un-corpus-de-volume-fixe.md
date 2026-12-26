---
id: BE-0097
title: "Qualifier la recherche sémantique réelle sur sept langages et un segment par fichier"
domain: backend
rules: false
---

# Qualifier la recherche sémantique réelle sur sept langages et un segment par fichier

## Context

[BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) plafonne le corpus `full` à 2 900 000 caractères, pour tenir en 180 minutes. Relevé du 2026-12-25 : 558 fichiers et 2,68 millions de caractères, à 12 000 au plus par fichier. Indexer tout fichier texte porte ce volume à 3,38 millions, découper chaque fichier en segments à 3,83 millions, les deux ensemble à 4,84 millions. Le corpus `pr`, qui tourne en 28 minutes environ sur une borne de 45, doublerait : 0,73 à 1,57 million.

Alternatives, analyse du 2026-12-25 :

- **Relever le plafond et `timeout-minutes`** — run de 4 à 5 heures, sans mesure de débit qui le justifie.
- **Exclure d'autres chemins** — il faudrait retirer près de la moitié du dépôt, donc les distracteurs que `full` doit garder.

## Decision

**Statut : acceptée (2026-12-25).** Responsable : propriétaire du dépôt.

Les corpus `full` et `pr` gardent le volume pour lequel leurs bornes ont été fixées. Ce choix laisse seuils, plafond et bornes de temps inchangés quand l'index s'élargit.

- Les deux corpus contiennent les seuls fichiers Java, Markdown, Kotlin, TypeScript, JavaScript, Python et SQL. `RealSemanticBenchmarkCorpus` porte cette liste fermée.
- La qualification en CI embarque un segment par fichier : le premier, de 12 000 caractères au plus.
- L'effet du découpage complet se mesure hors CI, sur le corpus `pr`, avec le même modèle : un segment puis tous les segments, mêmes requêtes, mêmes métriques. Le relevé est consigné dans le change qui modifie le découpage, et aucune métrique ne passe sous son seuil.

Périmètre : contenu des corpus de la qualification réelle. Hors périmètre, inchangés : exclusions et plafond de [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md), requêtes, seuils et bornes de temps. Le nombre de segments servi en production n'est pas concerné.

## Do's and Don'ts

### Do

- Tenir la liste des langages du corpus dans `RealSemanticBenchmarkCorpus`, indépendante de `SourceLanguage`.
- Mesurer tout changement du découpage avec tous les segments, hors CI, avant sa fusion.

### Don't

- Ne pas élargir la liste des langages ni le nombre de segments en CI sans mesure de débit qui tient dans les bornes.
- Ne pas présenter un run de CI comme la preuve de la qualité des segments suivants.

## Consequences

### Positive

- La durée des runs ne dépend ni du nombre de langages indexés ni du découpage.
- Les résultats restent comparables aux runs précédents.

### Negative

- La CI ne détecte pas une régression propre aux segments suivants ou aux autres langages ; des tests à fournisseur factice couvrent le mécanisme.

### Risks

- La mesure hors CI est oubliée : elle est une tâche du change et un point de revue.
- Retour arrière : aucune migration. Réexaminer la décision si un modèle ou un runtime plus rapide laisse la place au découpage complet.

## Compliance and Enforcement

### Automated Enforcement

- `RealSemanticBenchmarkCorpusTest` : plafond et chemins pertinents, lancé par `mvnw verify`.

### Manual Enforcement

- La revue vérifie que le relevé hors CI accompagne tout changement du découpage.

## References

- Changement OpenSpec : `indexation-universelle-des-fichiers-texte`, `decoupage-semantique-par-segments`.
- Vues arc42 : [section 10, exigences de qualité](../arc42/10-exigences-qualite.md).
- Étude ou PR : [recherche sémantique](../../developer/semantic-search.md).
- Complète : [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md).
- Remplace : — · Remplacé par : —
