---
id: BE-0090
title: "Garder la recherche sémantique optionnelle et la qualifier en deux corpus, hors du chemin de release"
domain: backend
rules: false
---

# Garder la recherche sémantique optionnelle et la qualifier en deux corpus, hors du chemin de release

## Context

La recherche par embeddings retrouve un contenu dont le vocabulaire diffère de la requête. Elle ajoute des questions de fournisseur, de confidentialité, de coût, de latence et de reproductibilité, alors que les recherches lexicale, symbolique et par graphe fonctionnent sans elle.

Son gain se mesure contre un runtime Ollama épinglé et un modèle verrouillé, avec des seuils : `recallAt3 ≥ 0,25`, `hitAt3 ≥ 0,33`, `mrrAt3 ≥ 0,20` et une régression maximale de 0,10 face au ranking sans embeddings. Sur le dépôt entier (environ 620 000 tokens), un run dure de 1 h à 2 h 05 selon le CPU alloué. Un run de PR annulé à chaque push ne termine pas, et une mesure limitée aux PR ne qualifie jamais le code fusionné dans `main` ([GEN-0089](GEN-0089-integrer-et-publier-depuis-la-seule-branche-main.md)).

### Critères de décision

1. NEXUS fonctionne et se construit sans aucun embedding. Ce critère prime.
2. Aucune donnée ne part vers un fournisseur sans activation explicite.
3. La mesure réelle termine et ne bloque pas une release pour une fonction optionnelle.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque (2026-11-12, [BE-0084](../../project/history/adr/BE-0084-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md)) :

- **Place de la sémantique** : embeddings obligatoires (dépendance à un modèle, hors ligne compromis) ; fournisseur externe systématique (code envoyé, coût, réseau) ; base vectorielle dédiée (nouvelle infrastructure, doublon avec Lucene).
- **Qualification** : corpus complet partout et exigé en release (jusqu'à 2 h 05, un run lent bloque sans rien dire du code) ; corpus réduit partout (une régression à l'échelle du dépôt n'est jamais vue).

## Decision

**Statut : acceptée (2026-11-12).** Responsable : propriétaire du dépôt.

`SemanticSearchStrategy` est optionnelle, désactivée par défaut et adoptée durablement sur gain mesuré. Sa qualification réelle utilise un corpus réduit sur PR et un corpus complet sur `main`, hors du chemin de release. Ce choix garde le moteur autonome et donne une mesure qui termine.

**Stratégie optionnelle**

- Les recherches lexicale et symbolique sont obligatoires, celle par graphe est progressive. Ce chemin reste complet sans embeddings, et `mvnw clean install` n'exige aucun modèle.
- La stratégie peut utiliser un modèle local, un fournisseur externe activé explicitement, les vecteurs de Lucene ou un stockage spécialisé justifié par des mesures. Une base vectorielle dédiée demande un ADR.
- L'évaluation compare avec et sans sémantique : précision, rappel, coût d'indexation, stockage, latence, coût financier, données envoyées et gain sur le contexte final.

**Qualification réelle**

| Déclencheur | Corpus | Borne |
|---|---|---|
| Pull request | `pr`, avec chaque chemin pertinent des requêtes | 45 minutes |
| Push sur `main` touchant les chemins surveillés | `full` | 180 minutes |
| Mensuel sur `main` | `full` | 180 minutes |
| Manuel (`workflow_dispatch`) | au choix, `full` par défaut | 180 minutes |

- Hors PR, le groupe de concurrence est le SHA qualifié : un run en cours n'est jamais annulé, et seul un run en attente sur le même SHA peut être remplacé. Le rapport porte ce SHA dans `snapshotCommit`.
- Les seuils sont les mêmes pour les deux corpus et ne sont jamais abaissés pour faire passer `pr`.
- `release.yml` n'exige pas cette qualification. Le mainteneur consulte le dernier run `full` réussi sur `main` avant de poser un tag :

```powershell
gh run list -w semantic-search-qualification.yml --branch main
```

Périmètre : `com.nexus.search.semantic` et son workflow. Hors périmètre : valeurs des seuils, modèle et runtime Ollama, décrits dans [recherche sémantique](../../developer/semantic-search.md).

## Do's and Don'ts

### Do

- Garder la recherche sémantique optionnelle et désactivée par défaut.
- L'adopter durablement sur un gain mesuré seulement.
- Exiger un opt-in explicite pour un fournisseur externe.
- Exécuter `pr` sur PR en 45 minutes au plus, et `full` sur `main` après fusion, sans annulation.
- Appliquer les mêmes seuils aux deux corpus.
- Garder dans `pr` chaque chemin pertinent d'une requête du benchmark.

### Don't

- Ne pas faire dépendre le build ou le fonctionnement par défaut d'un embedding.
- Ne pas ajouter de base vectorielle dédiée sans ADR.
- Ne pas ajouter la qualification aux `needs` du job `publish` sans un ADR qui remplace celui-ci.
- Ne pas abaisser un seuil pour faire passer `pr`.
- Ne pas annuler un run en cours hors PR.

## Consequences

### Positive

- Build et fonctionnement par défaut restent simples et locaux.
- Une PR obtient un verdict en moins de 45 minutes et `main` est qualifiée à l'échelle.
- La release ne dépend pas du débit d'un runner.

### Negative

- Certaines requêtes sont moins bien servies sans embeddings, et les résultats varient selon le modèle.
- Une régression visible seulement à l'échelle du dépôt apparaît après fusion.
- Une release peut partir alors que le dernier run `full` a échoué : le mainteneur doit le vérifier.

### Risks

- Du code fuit vers un fournisseur : opt-in et documentation des données envoyées.
- La sémantique est adoptée sans bénéfice : critères mesurés sur corpus.
- Un changement de modèle fausse la comparaison : configuration et identité versionnées.
- Le corpus `pr` dépasse 45 minutes : le réduire avant d'augmenter la borne.
- Un chemin pertinent sort de `pr` : le test échoue avant indexation.

### Réversibilité

La stratégie se retire sans toucher aux autres. Réexaminer la décision si le corpus montre une faiblesse persistante sans sémantique, si un modèle local léger offre un bon compromis, si un client demande cette recherche, si le moteur local l'intègre simplement, si elle devient active par défaut, si `full` tient sous 45 minutes ou s'il révèle une régression que `pr` n'a pas vue.

## Compliance and Enforcement

### Automated Enforcement

- `NexusApplicationSemanticConfigurationTest` : sémantique désactivée par défaut.
- `RealSemanticBenchmarkCorpusTest` : chaque chemin pertinent est dans `pr` ; un corpus inconnu est refusé.
- `SemanticSearchBenchmarkTest`, `SemanticSearchConfigurationBoundsTest`, `OllamaEndpointResolverTest`, `OllamaEmbeddingProviderEndpointPolicyTest`, lancés par `mvnw verify`.
- Workflow `semantic-search-qualification.yml` : `RealSemanticSearchBenchmarkTest` et seuils.
- `scripts/release/test-final-audit-contracts.sh` : déclencheurs, bornes, corpus, absence d'annulation hors PR et absence dans les `needs` de `publish`.

### Manual Enforcement

- La revue vérifie qu'aucune base vectorielle n'arrive sans ADR et qu'une requête modifiée garde ses chemins pertinents dans `pr`.

## References

- Changement OpenSpec : `flux-sur-main-seule`.
- Vues arc42 : [section 10, exigences de qualité](../arc42/10-exigences-qualite.md).
- Étude ou PR : audit du 2026-10-17 (AUD-DEP-19) ; [CI et supply chain](../../developer/ci-and-supply-chain.md) ; décisions liées [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md), [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md), [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md).
- Complété par : [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) (contenu du corpus `full`).
- Remplace : [BE-0084](../../project/history/adr/BE-0084-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) · Remplacé par : —
