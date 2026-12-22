---
id: BE-0072
title: "Construire le ContextBundle sous budget de tokens : estimateur local, fragments symboliques, sélection gloutonne déterministe"
domain: backend
rules: true
---

# Construire le ContextBundle sous budget de tokens : estimateur local, fragments symboliques, sélection gloutonne déterministe

## Context

NEXUS fournit à un assistant un contexte utile qui tient dans une entrée bornée. Un projet dépasse de loin cette limite : il faut garder les fragments les plus utiles et expliquer ce qui a été écarté.

Envoyer des fichiers complets par ordre de score gaspille des tokens : un symbole peut suffire, des extraits se chevauchent, des sources se répètent. Les tokenizers diffèrent selon les modèles, alors que l'estimation doit rester locale et stable. Choisir des fragments sous capacité est une variante du sac à dos.

### Critères de décision

1. Le budget n'est jamais dépassé selon l'estimateur actif. Ce critère prime.
2. Même entrée, même contexte, sans réseau ni LLM.
3. Le contrat ne dépend d'aucun fournisseur de modèle.
4. Chaque arbitrage s'explique.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([BE-0013](../../project/history/adr/BE-0013-construire-un-contextbundle-sous-budget-de-tokens.md), [BE-0027](../../project/history/adr/BE-0027-utiliser-un-estimateur-de-tokens-local-deterministe-et-remplacable.md), [BE-0028](../../project/history/adr/BE-0028-construire-le-contexte-a-partir-de-fragments-de-code-prioritairement-symboliques.md), [BE-0029](../../project/history/adr/BE-0029-selectionner-le-contextbundle-par-un-algorithme-glouton-deterministe-sous-budget.md)) :

- **Contrat** : simple liste de fichiers (pas de budget) ; budget géré par chaque client (résultats incohérents) ; sélection par un LLM (coût, confidentialité, non-déterminisme).
- **Estimation** : tokenizer d'un fournisseur (couplage) ; API distante (réseau, confidentialité) ; budget en caractères (peu naturel pour un client LLM).
- **Extraits** : fichiers complets (gaspillage) ; fenêtres lexicales seules (ignorent la structure) ; résumé par LLM (perte d'information).
- **Sélection** : arrêt au premier dépassement (sans fusion ni troncature utile) ; optimisation globale (prématurée).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

NEXUS construit un `ContextBundle` canonique à partir d'un `ContextRequest`, avec des fragments d'abord symboliques, choisis par un algorithme glouton déterministe sous un budget estimé localement. Ce choix garantit le budget et un arbitrage identique pour tous les clients.

**Contrat**

- `ContextRequest` porte au minimum projet, requête, budget, sources demandées, contraintes et `explain`.
- `ContextBundle` porte au minimum les éléments retenus avec score et raisons, l'estimation, le budget configuré, les exclusions significatives et leurs motifs, les stratégies d'origine et les métadonnées de construction.

**Estimation**

- Toute estimation passe par le port `TokenEstimator`. L'implémentation par défaut est locale : `estimatedTokens = ceil(codePointCount / 3.5)`, en points de code Unicode.
- C'est une unité de budget prudente, pas le comptage exact d'un modèle. Un adaptateur consommateur peut fournir un tokenizer précis sans changer le contrat. Le bundle nomme l'estimateur utilisé.

**Fragments**

- Un symbole classé donne ses lignes AST et quelques lignes autour. Sans symbole précis, un fichier court est pris entier et un fichier long donne des fenêtres autour des termes de la requête.
- Les plages qui se chevauchent ou se touchent sont fusionnées avant estimation. Un fichier qui a déjà des fragments symboliques n'est pas ajouté entier, sauf s'il est assez petit pour rester sous les limites.
- Chaque fragment garde chemin, type, symbole éventuel, lignes, score, raisons, estimation et indication de troncature.

**Sélection**

```text
fragments → normalisation → fusion des plages → déduplication entre sources
  → tri par score, chemin, ligne
  → fragment complet s'il tient, tronqué s'il reste un budget utile, exclu avec motif sinon
```

- La somme des `estimatedTokens` ne dépasse jamais `tokenBudget`.
- Un fragment n'est tronqué que si une portion significative reste ; la troncature apparaît dans le contenu et les métadonnées. Exclusions et troncatures sont enregistrées avec `explain=true`.
- Le pipeline garde les relations indispensables à la compréhension et peut appliquer des sous-budgets par type de source.
- Le bundle expose candidats classés, fragments matérialisés, items retenus, exclusions, troncatures, tokens avant et après sélection et ratio de réduction.

Périmètre : `com.nexus.context` et `com.nexus.token`. Hors périmètre : classement ([BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md)), bornes des sources natives ([ARCH-0078](ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.md), [BE-0079](BE-0079-charger-les-agent-skills-par-divulgation-progressive.md), [BE-0070](BE-0070-integrer-le-contexte-git-local-borne-mis-en-cache-et-confine.md)) et tokenizer d'un fournisseur, qui relève d'un adaptateur.

## Do's and Don'ts

### Do

- Construire dans NEXUS le `ContextBundle` sous budget, avec les champs du contrat.
- Estimer par `TokenEstimator` et exposer l'identité de l'estimateur.
- Matérialiser d'abord les fragments symboliques, puis les fichiers en repli.
- Fusionner les plages et dédupliquer entre sources avant la sélection.
- Trier par score, chemin, puis ligne.
- Marquer chaque troncature, motiver chaque exclusion et les enregistrer avec `explain=true`.
- Exposer les métriques de sélection et le ratio de réduction.

### Don't

- Ne jamais dépasser `tokenBudget` selon l'estimateur actif.
- Ne pas calculer de tokens hors de `TokenEstimator`, ni nommer l'heuristique par défaut dans le pipeline.
- Ne pas présenter l'estimation comme un comptage exact.
- Ne pas ajouter en entier un fichier déjà couvert par des fragments symboliques, sauf petit fichier.
- Ne pas tronquer un fragment sans portion significative.
- Ne pas confier sélection, résumé ou comptage à un LLM ou à un service distant.

## Consequences

### Positive

- Le budget est tenu au même endroit pour tous les clients et les économies se mesurent.
- Les extraits symboliques concentrent l'information utile.
- Le résultat est reproductible, au coût d'un tri.

### Negative

- L'estimation diffère du tokenizer réel : un client à limite stricte fournit un estimateur ou garde une marge.
- L'algorithme glouton n'est pas optimal et ne modélise pas la diversité des sources.
- Un symbole isolé peut manquer de contexte ; les langages sans symboles sont découpés moins finement.
- L'explication des exclusions grossit les métadonnées.

### Risks

- Le modèle réel est dépassé : ratio prudent, estimateur injectable, marge du client.
- Un extrait est trop étroit : lignes de contexte autour des bornes AST.
- Un premier fragment consomme le budget : symboles d'abord, plafond par fragment.
- La déduplication perd une raison : raisons fusionnées, score maximal conservé.
- Le ratio de réduction trompe : il se calcule sur les fragments uniques avant sélection.

### Réversibilité

L'estimateur, les extraits et l'algorithme changent derrière le contrat ; modifier le contrat touche tous les clients. Réexaminer la décision si le corpus montre une perte de rappel sous budget ou un gain par diversité, si plusieurs tokenizers montrent une sous-estimation fréquente ou exigent une limite stricte, si SCIP, JDT ou d'autres langages imposent un autre découpage ou si les modèles demandent un contexte structuré. Construire le bundle dans NEXUS, et non dans chaque client, reste à préserver.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0072-construire-le-contextbundle-sous-budget-de-tokens.rules.ts` / `token-estimation-behind-port` : `HeuristicTokenEstimator` implémente le port sans réseau ; `com.nexus.context` ne le nomme pas et ne code pas le ratio `3.5`.
- `ContextBundle` refuse à la construction un `estimatedTokens` hors de `[0, tokenBudget]`.
- Tests de `core/src/test/java/com/nexus/` : `context/` (`DefaultContextBuilderIntegrationTest`, `FragmentMergerTest`, `ContextFragmentFactoryRangeValidationTest`, `ContextFragmentFactoryPathBoundaryTest`, `BudgetedContextSelectorUnicodeTest`, `BudgetedContextSelectorRedactionTest`, `ContextBudgetPolicyTest`, `ContextMaterializationBudgetTest`) et `token/HeuristicTokenEstimatorTest`, lancés par `mvnw verify`.

### Manual Enforcement

- La revue vérifie les champs minimaux du contrat, le choix des fragments et la règle de troncature.

### Écarts constatés

- Constat du 2026-12-22 : `ContextRequest` porte `constraints` mais refuse toute map non vide. Aucune contrainte n'est implémentée, et aucune n'est ignorée en silence.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md), [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : [construction du contexte](../../developer/context-building.md) ; décisions liées [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md), [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md).
- Remplace : [BE-0013](../../project/history/adr/BE-0013-construire-un-contextbundle-sous-budget-de-tokens.md), [BE-0027](../../project/history/adr/BE-0027-utiliser-un-estimateur-de-tokens-local-deterministe-et-remplacable.md), [BE-0028](../../project/history/adr/BE-0028-construire-le-contexte-a-partir-de-fragments-de-code-prioritairement-symboliques.md), [BE-0029](../../project/history/adr/BE-0029-selectionner-le-contextbundle-par-un-algorithme-glouton-deterministe-sous-budget.md) · Remplacé par : —
