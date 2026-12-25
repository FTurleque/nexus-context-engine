---
id: BE-0087
title: "Projeter le voisinage du graphe d'imports à la demande depuis SQLite, borné, sans matérialisation ni cache"
domain: backend
rules: false
---

# Projeter le voisinage du graphe d'imports à la demande depuis SQLite, borné, sans matérialisation ni cache

## Context

[BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md) retient un graphe d'imports entre fichiers et un `graphScore` propagé sur un ou deux sauts, sans dire comment ce graphe s'obtient à l'exécution : matérialisé, mis en cache ou interrogé au besoin.

L'audit du 2026-10-17 a relevé une documentation qui décrivait un cache par génération et un nom de type qui laissait croire à un graphe entier (AUD-QUA-02), ainsi qu'une pagination par `OFFSET` qui relisait les pages précédentes (AUD-PRF-16). La mémoire doit être bornée et le coût dépendre des chemins demandés, pas de la taille de l'index.

### Critères de décision

1. La mémoire est bornée et le coût ne dépend pas de la taille de l'index. Ce critère prime.
2. Aucun état dérivé à invalider.
3. Le même index donne le même voisinage.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque (2026-11-09) :

- **Graphe complet en mémoire, par génération d'index** — lectures rapides, mais mémoire proportionnelle aux imports, invalidation à chaque réindexation et état partagé à protéger.
- **Graphe complet dans une table SQLite dérivée** — requêtes simples, mais migration, maintenance à chaque écriture et duplication des relations.

## Decision

**Statut : acceptée (2026-12-25).** Responsable : propriétaire du dépôt.

Le voisinage du graphe d'imports est projeté à la demande depuis SQLite, pour les seuls chemins demandés et sous une borne globale d'arêtes. Il n'est ni matérialisé en entier ni mis en cache. Ce choix borne la mémoire sans état à invalider.

- `GraphNeighborhoodProjection` est le seul accès du ranking au graphe. Il appelle `IndexRepository.findGraphNeighbors` avec `MAX_NEIGHBOR_EDGES` (2 000, valeur de `ResultLimitPolicy.MAX_INTERNAL_RETRIEVAL_LIMIT`). Sans chemin, aucune requête n'est émise.
- La borne couvre la somme des arêtes sortantes, servies d'abord, puis entrantes. Seules les arêtes résolues comptent : un import externe est parcouru puis écarté sans consommer le budget.
- Les imports sortants sont paginés par clé sur `(source_ref, target_ref)` : chaque page reprend après le dernier couple lu, sans `OFFSET`. Les couples étant uniques, aucun n'est sauté ni répété.
- Les requêtes utilisent les index `(project_id, kind, source_ref)` et `(project_id, kind, target_ref)` de `symbol_relations`. Le premier ne contient pas `target_ref` : chaque page relit les entrées d'index des chemins demandés.
- À index, chemins et borne identiques, le voisinage est identique.

Un cache ne s'ajoute que sur une mesure et par un nouvel ADR.

Périmètre : `com.nexus.ranking.graph` et requêtes du voisinage. Hors périmètre : définition du graphe et calcul de `graphScore`, fixés par [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md).

## Do's and Don'ts

### Do

- Obtenir le voisinage par `GraphNeighborhoodProjection`, pour les seuls chemins courants, sous `MAX_NEIGHBOR_EDGES`.
- Compter les seules arêtes résolues, sortantes puis entrantes.
- Paginer par clé `(source_ref, target_ref)`.
- Servir les requêtes par les index, vérifiés par un test de plan.

### Don't

- Ne pas matérialiser le graphe complet, en mémoire ou en table.
- Ne pas mettre en cache le graphe ou le voisinage sans mesure ni nouvel ADR.
- Ne pas paginer par `OFFSET`.
- Ne pas laisser un import externe consommer le budget.

## Consequences

### Positive

- La mémoire est bornée par une page et par la borne d'arêtes ; le temps suit les imports des chemins demandés.
- Le voisinage reflète toujours la dernière écriture SQLite.

### Negative

- Deux sauts coûtent au moins deux appels, sans réutilisation entre recherches.
- Au-delà de la borne, le voisinage est tronqué dans l'ordre de tri.
- Avec beaucoup d'imports externes, le parcours sortant est quadratique en nombre de pages. L'éviter demande un index couvrant `(project_id, kind, source_ref, target_ref)`, donc une migration, et des requêtes par chemin.

### Risks

- Un plan parcourt toute la table : `SqliteGraphQueryPlanTest` vérifie chaque page.
- Un cache non mesuré réapparaît : contrat documentaire et revue.

### Réversibilité

Rien n'est persisté : la projection se remplace derrière `GraphNeighborhoodProjection`. Réexaminer la décision si une mesure montre que ces requêtes dominent (première piste : l'index couvrant), si des appels ou références SCIP ou JDT rendent la borne insuffisante ou si un PageRank personnalisé, qui demande le graphe entier, est retenu.

## Compliance and Enforcement

### Automated Enforcement

- `GraphNeighborhoodProjectionTest` (délégation bornée), `SqliteGraphNeighborhoodProjectionTest` (borne, imports non résolus, pagination, déterminisme) et `SqliteGraphQueryPlanTest` (plans indexés), lancés par `mvnw verify`.
- `scripts/release/test-operational-doc-contracts.sh` refuse « ProjectGraph cache » dans `docs/developer/search-ranking.md`.

### Manual Enforcement

- La revue vérifie l'absence de cache du graphe et d'`OFFSET` dans `SqliteGraphQueries` ; aucune règle Archgate ne les fige.

## References

- Changement OpenSpec : `sprint-11-finitions-et-micro-optimisations`.
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md).
- Étude ou PR : audit du 2026-10-17 (AUD-QUA-02, AUD-PRF-16) ; [recherche et ranking](../../developer/search-ranking.md) ; décision liée [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md).
- Complète : [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md).
- Complété par : [BE-0098](BE-0098-etendre-le-graphe-de-classement-aux-relations-structurelles-resolues.md) (arêtes d'héritage, d'implémentation et d'appel).
- Remplace : — · Remplacé par : —
