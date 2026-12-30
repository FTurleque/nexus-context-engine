---
id: BE-0071
title: "Rechercher les candidats dans Lucene, SQLite et le graphe d'imports, puis les classer par un score composé explicable"
domain: backend
rules: true
---

# Rechercher les candidats dans Lucene, SQLite et le graphe d'imports, puis les classer par un score composé explicable

## Context

NEXUS classe les éléments d'un projet selon leur pertinence pour une demande. La recherche lexicale seule manque les fichiers reliés à un symbole ou importés par un fichier pertinent. Un classement opaque empêcherait la reproductibilité, la mesure et l'explication.

Lucene indexe chemins, contenus et noms de symboles ; SQLite est la source de vérité des fichiers, symboles et relations ([DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md)). Leurs signaux n'ont ni la même échelle ni le même sens : additionnés bruts, le plus grand écrase les autres. JavaParser fournit des imports fiables, mais ni résolution profonde ni graphe d'appels.

### Critères de décision

1. Le classement est reproductible et explicable, sans LLM. Ce critère prime.
2. Aucun second référentiel des symboles.
3. Chaque signal se mesure et se compare.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([BE-0010](../../project/history/adr/BE-0010-adopter-un-ranking-hybride-deterministe-et-explicable.md), [BE-0024](../../project/history/adr/BE-0024-combiner-lucene-et-sqlite-pour-la-recherche-de-candidats.md), [BE-0025](../../project/history/adr/BE-0025-normaliser-les-signaux-et-calculer-un-score-compose-explicable.md), [BE-0026](../../project/history/adr/BE-0026-construire-un-graphe-minimal-de-fichiers-a-partir-des-imports.md)) :

- **Classement** : BM25 seul (aveugle à la structure) ; graphe ou PageRank seul (importance sans lien avec la requête) ; reranking LLM (coût, non-déterminisme, fuite de code) ; RepoMap d'Aider tel quel (hypothèses non valides hors code).
- **Stockage** : un document Lucene par symbole (duplication) ; Lucene seul (relations mal servies) ; SQLite seul (perte de BM25).
- **Score** : somme brute (échelles incompatibles) ; meilleur score seul (perd le consensus) ; apprentissage du classement (corpus nécessaire, explication réduite).
- **Structure** : attendre SCIP ; graphe d'appels par JavaParser (coûteux et inexact).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Les candidats viennent de stratégies spécialisées, sont fusionnés, puis classés par une somme pondérée de signaux normalisés. Ce choix combine texte et structure en gardant chaque score recomposable.

```text
score = Σ(normalizedSignal × weight)
```

**Recherche des candidats**

- Lucene sert la recherche de fichiers (BM25, boosts par champ). SQLite sert la recherche de symboles, exacte, par sous-chaîne ou approchée, et de relations.
- Lucene indexe les noms de symboles dans le document du fichier. Les `CodeSymbol` complets se lisent dans SQLite, qu'une reconstruction de Lucene ne modifie pas.
- La fusion utilise des identifiants déterministes. Un candidat trouvé plusieurs fois est dédupliqué et garde tous ses signaux.

**Graphe minimal d'imports**

- Nœud : `relativePath`. Arête : import résolu vers un type du repository. Un import externe ne crée aucune arête. Le graphe se déduit de SQLite de façon déterministe.
- `graphScore` mesure la proximité avec les fichiers déjà pertinents et l'importance structurelle locale, par une propagation sur un ou deux sauts.
- Un PageRank personnalisé ne s'ajoute que sur un gain mesuré de `precision@K` ou `recall@K`. Tant que les relations se limitent aux imports, la propagation globale de RepoMap n'est pas reproduite.

**Score**

- Chaque signal est ramené dans `[0,1]`. Les poids sont explicites, centralisés et versionnés dans le code, et validés sur le corpus de référence sans être tenus pour optimaux.
- Les signaux sont `lexicalScore`, `symbolExactScore`, `symbolFuzzyScore`, `pathScore` et `graphScore`. Un nouveau signal suit la même formule et se mesure avant d'être généralisé.
- Même requête, même index et même configuration donnent le même ordre. Les égalités se départagent par type, chemin, puis identifiant.

**Explication**

Chaque `RankedCandidate` expose score final, composantes et raisons. Le ranker produit les raisons à partir des composantes non nulles du calcul ; aucun LLM ne calcule, n'explique ni ne reformule un score.

Périmètre : `com.nexus.search` et `com.nexus.ranking`. Hors périmètre : sélection sous budget ([BE-0072](BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md)), signal sémantique ([BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md)), récence Git ([BE-0070](BE-0070-integrer-le-contexte-git-local-borne-mis-en-cache-et-confine.md)), fédération ([BE-0081](BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md)).

## Do's and Don'ts

### Do

- Chercher les fichiers dans Lucene, les symboles et relations dans SQLite, puis fusionner avant le ranking.
- Lire les `CodeSymbol` complets dans SQLite.
- Dédupliquer par identifiants déterministes en gardant tous les signaux.
- Construire le graphe à partir des imports résolus et borner la propagation.
- Normaliser chaque signal dans `[0,1]` et centraliser les poids dans le code.
- Départager les égalités par un ordre stable et exposer score, composantes et raisons.
- Mesurer tout nouveau signal et tout principe repris de RepoMap.

### Don't

- Ne pas faire de Lucene une source des `CodeSymbol`.
- Ne pas créer d'arête pour un import externe.
- Ne pas ajouter de PageRank personnalisé sans gain mesuré.
- Ne pas additionner des scores bruts.
- Ne pas générer ni reformuler une explication par un LLM.
- Ne pas copier l'algorithme ni le code d'Aider.
- Ne pas tenir les poids pour définitivement optimaux.

## Consequences

### Positive

- Chaque stockage sert sa spécialité, sans copie des symboles.
- Chaque résultat se justifie, se reproduit et se compare dans le temps.
- Un signal s'ajoute sans que son échelle dicte le classement.

### Negative

- La recherche combine deux backends et le moteur porte la fusion.
- La normalisation perd l'information absolue des scores bruts.
- Les imports ignorent le même package, les appels dynamiques et l'injection.
- Trop de signaux rendraient le score difficile à lire.

### Risks

- Des poids arbitraires ou ajustés à un cas : corpus de référence, `precision@K`, `recall@K`.
- Une explication contredit le score : raisons tirées des composantes utilisées.
- Lucene et SQLite divergent : Lucene est dérivé et se reconstruit.
- Le graphe donne une fausse précision ou propage du bruit : imports non résolus ignorés, profondeur et poids bornés, comparaison avec et sans `graphScore`.

### Réversibilité

Les poids et signaux changent sans migration ; changer de stockage demande une réindexation. Réexaminer la décision si la qualité stagne ou montre un biais, si le corpus s'élargit, si SCIP, JDT ou un autre provider apporte un signal important, si la recherche approchée SQLite ne suit plus, si un schéma Lucene plus fin, un PageRank ou un reranker optionnel démontre un gain en restant local et explicable, ou si d'autres types de relations deviennent nécessaires. Le ranking par défaut reste déterministe et explicable.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.rules.ts` :
  - `ranking-has-no-network-or-llm-call` : ni réseau, ni processus, ni embedding dans `com.nexus.ranking` ;
  - `lucene-search-does-not-touch-sqlite` : aucune référence à la persistance dans `com.nexus.search.lucene`.
- Tests de `core/src/test/java/com/nexus/` : `ranking/` (`DeterministicContextRankerValidationTest`, `DeterministicContextRankerGitTest`, `SemanticRankingTest`, `graph/GraphNeighborhoodProjectionTest`), `search/` (`SearchServiceIntegrationTest`, `GoldenSearchCorpusTest`, `candidate/SearchCandidateValidationTest`), lancés par `mvnw verify`.

### Manual Enforcement

- La revue vérifie les bornes `[0,1]`, la centralisation des poids et la résolution des imports, qu'aucun contrôle ne fige.

### Écarts constatés

- Constat du 2026-12-29 : la décision ne prévoit que des raisons produites par le ranker à partir des composantes. Les raisons de score viennent bien du ranker ; celle d'un repli lexical ou d'un signal absent (sémantique, récence Git) vient de la stratégie ou de l'enrichisseur, par le canal `SearchExplanations`, et `SearchService` l'ajoute après le classement. Elle ne modifie ni score, ni composante, ni ordre, et aucun LLM ne la produit.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md), [section 6, vue d'exécution](../arc42/06-vue-execution.md).
- Étude ou PR : [recherche et ranking](../../developer/search-ranking.md) ; [Aider Repository Map](https://aider.chat/docs/repomap.html) ; décision liée [ARCH-0080](ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md).
- Complété par : [BE-0087](BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md) (obtention du voisinage du graphe), [BE-0098](BE-0098-etendre-le-graphe-de-classement-aux-relations-structurelles-resolues.md) (arêtes d'héritage, d'implémentation et d'appel), [BE-0101](BE-0101-ponderer-a-la-moitie-le-score-des-fichiers-de-test.md) (poids des fichiers de test).
- Remplace : [BE-0010](../../project/history/adr/BE-0010-adopter-un-ranking-hybride-deterministe-et-explicable.md), [BE-0024](../../project/history/adr/BE-0024-combiner-lucene-et-sqlite-pour-la-recherche-de-candidats.md), [BE-0025](../../project/history/adr/BE-0025-normaliser-les-signaux-et-calculer-un-score-compose-explicable.md), [BE-0026](../../project/history/adr/BE-0026-construire-un-graphe-minimal-de-fichiers-a-partir-des-imports.md) · Remplacé par : —
