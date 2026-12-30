---
id: BE-0098
title: "Étendre le graphe de classement aux relations d'héritage, d'implémentation et d'appel résolues"
domain: backend
rules: false
---

# Étendre le graphe de classement aux relations d'héritage, d'implémentation et d'appel résolues

## Context

[BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md) construit le graphe de classement avec les seuls imports. Deux classes du même package ne s'importent pas : une implémentation n'y est donc pas reliée à son interface. Les relations d'héritage et d'appel fournies par JDT LS ou SCIP sont persistées dans `symbol_relations` sans servir au classement. [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md) prévoit son réexamen quand d'autres types de relations deviennent nécessaires.

Alternatives, analyse du 2026-12-25 :

- **Ajouter `REFERENCES`** — une arête par usage sature la borne et rapproche presque tous les fichiers.
- **Donner un poids à chaque genre** — réglage sans mesure qui le justifie.
- **Résoudre les types par `javaparser-symbol-solver-core`** — dépendance nouvelle, qui charge le chemin de classes.

## Decision

**Statut : acceptée (2026-12-25).** Responsable : propriétaire du dépôt.

Une arête du graphe relie deux fichiers du projet par une relation résolue de genre `IMPORTS`, `EXTENDS`, `IMPLEMENTS` ou `CALLS`. Ce choix ajoute les liens structurels que les imports manquent, sous la même borne.

- La liste des genres est fermée et portée par une constante unique. Une relation non résolue ou externe ne crée aucune arête et ne consomme pas la borne.
- Le fichier porteur d'une relation structurelle est celui que désigne `file_id`. La cible est le fichier qui définit le type ou la méthode visés.
- L'analyseur Java embarqué enregistre `EXTENDS` et `IMPLEMENTS` seulement quand le nom se résout sans ambiguïté : import explicite, nom qualifié ou type du même package. Il ne produit aucun `CALLS` ; les appels viennent de JDT LS ou de SCIP.
- Les imports sont servis d'abord, puis les relations structurelles dans le reste de `MAX_NEIGHBOR_EDGES`, paginées par clé et lues par index.
- Poids et facteurs de saut sont ceux des imports.

Périmètre : `com.nexus.ranking.graph`, requêtes du voisinage et analyseur Java embarqué. Hors périmètre, inchangés : projection à la demande sans matérialisation, cache ni `OFFSET` ([BE-0087](BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md)), formule du score.

## Do's and Don'ts

### Do

- Tenir les genres du graphe dans une constante unique.
- Servir les imports avant les relations structurelles, sous une borne commune.
- Mesurer tout nouveau genre sur le corpus de référence avant de l'ajouter.

### Don't

- Ne pas créer d'arête pour `REFERENCES`, `USES`, `TYPE_DEFINITION` ou `DEFINITION_OF`.
- Ne pas enregistrer un supertype dont la résolution est ambiguë.
- Ne pas déduire d'appel avec l'analyseur embarqué.

## Consequences

### Positive

- Une implémentation remonte avec son interface, même sans import.
- Les relations JDT LS et SCIP servent au classement sans nouveau stockage.

### Negative

- Le voisinage coûte des requêtes de plus quand la borne n'est pas atteinte.
- L'héritage par import à la demande reste absent sans fournisseur externe.

### Risks

- Un index riche en `CALLS` remplit la borne : les imports gardent la priorité, coût mesuré par le « Scale Benchmark ».
- Retour arrière : réduire la constante, sans migration de données. Réexaminer la décision si une famille du corpus de référence baisse.

## Compliance and Enforcement

### Automated Enforcement

- `SqliteGraphNeighborhoodProjectionTest` (borne, relations non résolues, déterminisme) et `SqliteGraphQueryPlanTest` (plans indexés), lancés par `mvnw verify`.

### Manual Enforcement

- La revue vérifie la liste fermée des genres et l'absence d'appel déduit par l'analyseur embarqué.

### Écarts constatés

- Constat du 2026-12-30 : les relations structurelles sortantes se lisent au fil d'un curseur par fichier et par genre, et non par pages de clé ; seule leur résolution se fait par pages (`SqliteGraphQueries#projectStructuralOutgoingNeighbors`). Les entrantes se lisent en une requête bornée (`#projectStructuralIncomingNeighbors`).

## References

- Changement OpenSpec : `graphe-de-relations-etendu`.
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md).
- Étude ou PR : [recherche et ranking](../../developer/search-ranking.md).
- Complète : [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md), [BE-0087](BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md).
- Remplace : — · Remplacé par : —
