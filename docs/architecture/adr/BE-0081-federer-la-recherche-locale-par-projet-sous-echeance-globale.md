---
id: BE-0081
title: "Fédérer la recherche locale par projet, avec provenance conservée et une échéance globale sans parallélisme"
domain: backend
rules: true
---

# Fédérer la recherche locale par projet, avec provenance conservée et une échéance globale sans parallélisme

## Context

NEXUS cherche dans plusieurs dépôts locaux à la fois, en rattachant chaque résultat à son dépôt. Registre, SQLite et Lucene isolent déjà chaque projet par `projectId`, et `SearchService` traite un projet à la fois.

Une requête fédérée parcourt jusqu'à 100 projets. Relire chaque descripteur avant, pendant et après la lecture ouvrait 75 connexions SQLite pour 25 projets. La boucle coûte peu (90 ms pour 100 projets simulés) : la latence vient de la recherche, de Git, de SQLite et de l'embedding de la requête, dont le timeout Ollama est de 120 s par défaut. Sans échéance, un projet lent retarde tout et la réponse ne dit pas ce qui manque.

### Critères de décision

1. La provenance de chaque résultat est explicite et les index restent isolés par projet. Ce critère prime.
2. La latence est bornée et toute coupe est nommée.
3. Aucun moteur externe ni parallélisme sans mesure qui le justifie.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([BE-0043](../../project/history/adr/BE-0043-federer-la-recherche-locale-par-projet-avant-un-moteur-externe.md), [BE-0064](../../project/history/adr/BE-0064-borner-la-federation-par-une-echeance-globale-sans-parallelisme.md), [DATA-0054](../../project/history/adr/DATA-0054-lectures-registre-federees-groupees.md)) :

- **Fédération** : Zoekt ou OpenGrok (dépendance avant mesure) ; index Lucene global (perd l'isolation et la reconstruction par projet) ; `SearchService` multi-projet (modifie ranking et contrats sans mesure).
- **Registre** : relecture projet par projet (connexions proportionnelles au scope) ; verrous acquis sur des threads virtuels (propriété compliquée, blocage observé).
- **Latence** : exécuteur avec timeout par projet (threads, annulation) ; aucune échéance (latence non bornée).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

`FederatedSearchService` enchaîne des recherches projet-locales au-dessus de `SearchService`, avec des lectures de registre groupées et une échéance globale vérifiée avant chaque projet. Ce choix garde l'isolation et borne la latence sans moteur ni thread supplémentaire.

**Fédération**

- La portée est une liste explicite de projets, dédupliquée par `projectId`, de `FederatedScopePolicy.MAX_PROJECTS` (100) au plus. Aucune recherche implicite sur tous les projets n'existe.
- Chaque projet garde son index, ses données, ses stratégies et son ranking.
- Deux résultats de projets distincts ne sont jamais dédupliqués, même à chemin identique. Le tri global est déterministe et chaque résultat porte son `ProjectDescriptor`.
- `NexusApplication.searchAcrossProjects(...)` est la façade commune de la CLI, de REST et de MCP.
- `ContextBuilder` reste mono-projet : un contexte multi-projet relève d'une décision séparée, car instructions, skills et Git sont propres à chaque projet et doivent partager un budget unique.

**Registre et verrous**

- `ProjectRepository.findByIds` charge les projets demandés, sans doublon et dans l'ordre de la portée, par une connexion et un snapshot transactionnel, en lots de 500 identifiants au plus.
- La façade garde trois contrôles de disponibilité, groupés : trois ouvertures du registre quelle que soit la portée. Aucun cache de statut ne masque une mutation.
- Les verrous de lecture se prennent un par un dans l'ordre des UUID et se libèrent en ordre inverse, sur le même thread. Une acquisition partielle libère tout et conserve l'exception initiale.

**Échéance globale**

- Elle vaut pour la recherche et le contexte fédérés et démarre après validation de la requête et de la portée. Elle est vérifiée avant chaque projet, dans l'ordre de la portée. Un projet commencé n'est jamais interrompu.
- La boucle est synchrone et séquentielle. L'horloge est injectée (`InstantSource`).
- Le défaut est de 60 s, réglable de 1 à 600 s par `NEXUS_FEDERATION_DEADLINE_SECONDS` ; une autre valeur est refusée au démarrage, avec un message en français. `FederationDeadlinePolicy` porte ces valeurs.
- L'embedding de la requête reçoit `min(timeout du provider, temps restant)`, au moins 1 ms. Le vecteur est calculé une fois et partagé.
- `unservedProjects` donne l'identifiant et le nom des projets non commencés, dans l'ordre de la portée, à l'identique sur les trois canaux ([ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)). Sans coupe, la liste est vide et les résultats sont ceux d'une exécution sans échéance.
- L'échéance décide du nombre de projets servis, jamais de leur ordre ni de leur score.

**Moteur externe**

Il n'est évalué que si une baseline reproductible (volumes, temps d'indexation, latences, temps de contexte, `precision@3`, `recall@3`, mémoire) montre une limite significative de l'architecture locale ou un besoin réel d'index distants. Il reste derrière un port et n'est jamais requis pour une recherche locale.

Périmètre : recherche fédérée, et échéance globale des requêtes fédérées (recherche et contexte). Hors périmètre : parallélisme, échéance par projet ou mono-projet, construction d'un contexte multi-projet.

## Do's and Don'ts

### Do

- Fédérer par `FederatedSearchService`, au-dessus de `SearchService`, et exposer `searchAcrossProjects(...)`.
- Exiger une liste explicite de projets, dédupliquée par `projectId`.
- Trier de façon déterministe et garder le `ProjectDescriptor` avec chaque résultat.
- Charger les projets par `findByIds`, en lots de 500.
- Prendre les verrous par UUID et les libérer en ordre inverse sur le même thread, même après une acquisition partielle.
- Vérifier l'échéance avant chaque projet avec une horloge injectée, et plafonner l'embedding par le temps restant.
- Nommer chaque projet non servi dans `unservedProjects`.
- Lire défaut et bornes dans `FederationDeadlinePolicy`.

### Don't

- Ne pas dédupliquer des résultats de projets distincts.
- Ne pas introduire de recherche implicite sur tous les projets.
- Ne pas rendre `ContextBuilder` multi-projet.
- Ne pas relire les descripteurs un par un.
- Ne pas manipuler les verrous hors du thread propriétaire.
- Ne pas paralléliser la boucle ni ajouter d'exécuteur.
- Ne pas interrompre un projet commencé ni changer ordre ou score selon l'échéance.
- Ne pas mesurer une durée réelle ni dormir dans un test d'échéance.
- Ne pas rendre un moteur externe obligatoire.

## Consequences

### Positive

- La recherche multi-dépôt fonctionne sans moteur, réseau ni serveur.
- Le coût du registre ne dépend plus du nombre de projets.
- La latence est bornée à l'échéance plus le dernier projet commencé, et aucun abandon n'est silencieux.

### Negative

- Le coût total croît avec le nombre de projets.
- Les scores lexicaux sont normalisés par projet : leur comparabilité est à mesurer.
- Une réponse peut être partielle, et le dernier projet peut dépasser l'échéance.

### Risks

- Une réponse partielle est prise pour complète : `unservedProjects` sur tous les canaux.
- Le défaut de 60 s est trop court : variable bornée et recalibrage par qualification.
- Deux portées qui se recouvrent se bloquent : ordre global des UUID.

### Réversibilité

Un moteur externe se place derrière un port sans changer la façade. Réexaminer la décision si la recherche par projet, SQLite ou la reconstruction des index ne suffisent plus à l'échelle, si une mesure montre qu'un parallélisme borné réduit la latence en restant déterministe ou si le défaut de 60 s ne convient plus.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.rules.ts` : `federated-search-built-on-search-service` (pas d'accès direct à Lucene, à la persistance ni au réseau) et `context-builder-stays-single-project`.
- Tests de `core` : `FederatedSearchServiceIntegrationTest`, `FederatedSearchServicePolicyTest`, `FederatedSearchScopePolicyTest`, `FederatedGoldenSearchCorpusTest`, `SqliteProjectRepositoryBulkReadTest`, `NexusApplicationFederatedScopePolicyTest`, `FederatedContextServiceTest`, `FederationDeadlinePolicyTest` (horloge simulée), lancés par `mvnw clean install`.
- `FederatedUnservedProjectsDiagnosticTest` et tests de parité : `unservedProjects` identique sur les trois canaux.

### Manual Enforcement

- La revue vérifie l'absence d'exécuteur ou de flux parallèle, et de moteur externe sans mesures.

### Écarts constatés

- Constat du 2026-10-29, vérifié le 2026-12-22 : `FederatedContextService` construit un contexte sur plusieurs projets en composant des `ContextBuilder` mono-projet, sans que la décision séparée exigée ici existe.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-11-07-sprint-06-federation-et-runtimes-longue-duree/` (D3).
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md).
- Étude ou PR : [recherche à grande échelle](../../developer/large-scale-search.md), [portée fédérée](../../developer/federated-scope-fail-fast.md), `FederatedContextBudgetScaleBenchmarkTest` ; décisions liées [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md), [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md), [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md), [BE-0072](BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md).
- Complète : [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md).
- Remplace : [BE-0043](../../project/history/adr/BE-0043-federer-la-recherche-locale-par-projet-avant-un-moteur-externe.md), [BE-0064](../../project/history/adr/BE-0064-borner-la-federation-par-une-echeance-globale-sans-parallelisme.md), [DATA-0054](../../project/history/adr/DATA-0054-lectures-registre-federees-groupees.md) · Remplacé par : —
