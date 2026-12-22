---
id: ARCH-0075
title: "Exposer le cœur par des adaptateurs minces isolés : REST Quarkus, MCP STDIO sur le SDK Java officiel, clients assistants"
domain: architecture
rules: true
files: ["**/src/*/java/**/*.java", "core/src/main/java/**", "adapters/*/src/main/java/**", "adapters/rest-quarkus/src/main/java/**", "adapters/assistant-clients/**", "core/pom.xml", "adapters/rest-quarkus/pom.xml", "adapters/mcp-java/pom.xml", "adapters/assistant-clients/pom.xml"]
---

# Exposer le cœur par des adaptateurs minces isolés : REST Quarkus, MCP STDIO sur le SDK Java officiel, clients assistants

## Context

Le cœur NEXUS est une bibliothèque Java sans framework ([ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)), utilisable par la CLI et hors ligne. D'autres applications l'appellent par HTTP, avec santé et métriques, et des assistants par le Model Context Protocol (MCP). Plusieurs clients (Claude, Copilot, IDE) attendent une configuration prête à l'emploi.

Trois risques se cumulent : un framework HTTP ou un SDK de protocole entre dans le cœur ; chaque surface compose le moteur à sa façon et les résultats divergent ; NEXUS réimplémente un protocole qui a déjà un SDK Java officiel.

### Critères de décision

1. Le cœur ne dépend d'aucune surface. Ce critère prime.
2. Toutes les surfaces donnent le même résultat.
3. NEXUS maintient le moins possible de code de protocole.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([ARCH-0039](../../project/history/adr/ARCH-0039-isoler-l-adaptateur-rest-quarkus-du-coeur-nexus.md), [ARCH-0040](../../project/history/adr/ARCH-0040-exposer-nexus-via-un-adaptateur-mcp-stdio-mince.md), [ARCH-0041](../../project/history/adr/ARCH-0041-reutiliser-le-serveur-mcp-pour-les-clients-assistants.md), [BE-0016](../../project/history/adr/BE-0016-utiliser-le-sdk-java-officiel-pour-mcp.md)) :

- **Quarkus dans le module racine** — en fait une dépendance du cœur.
- **Conversion immédiate du dépôt en multi-module** — déplacement massif sans bénéfice direct.
- **Réimplémentation de MCP ou SDK communautaire** — maintenance du protocole ou retard sur lui.
- **MCP par proxy vers REST** — exige un serveur HTTP et un saut réseau pour un usage local.
- **Composition des services dans chaque adaptateur** — câblage dupliqué et divergence.
- **MCP dans le cœur** — fait entrer un protocole client dans le moteur.

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Le cœur s'expose par des adaptateurs minces : un adaptateur REST Quarkus isolé, un adaptateur MCP sur le SDK Java officiel et des intégrations clientes qui réutilisent le serveur MCP. Tous délèguent à la façade `NexusApplication`. Seule cette organisation garde le cœur sans dépendance et fonde la parité sur un service unique.

**Principe commun**

- `NexusApplication` compose le moteur ; la CLI, REST et MCP lui délèguent.
- Chaque adaptateur dépend du JAR cœur, jamais l'inverse. Le cœur n'a aucune dépendance Quarkus ni MCP.
- Un adaptateur valide et traduit la requête, résout le projet, appelle `NexusApplication` et traduit le résultat. Il n'indexe pas, ne classe pas, ne calcule aucun score et ne reconstruit aucun `ContextBundle`.
- La projection du cœur fixe la forme des réponses publiques ([ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)) ; aucun adaptateur ne la recompose.
- La CLI et l'usage en bibliothèque fonctionnent sans serveur REST ni MCP.

**REST** (`adapters/rest-quarkus`)

- Quarkus n'est déclaré que dans `adapters/rest-quarkus/pom.xml` ; le `pom.xml` racine ne reçoit aucune dépendance Quarkus.
- L'adaptateur porte le runtime HTTP, les DTO de requête et d'erreur, les ressources, les erreurs HTTP, la santé (SmallRye Health) et les métriques (Micrometer/Prometheus).
- Le contrat est versionné sous `/api/v1` : projets, indexation, statistiques, recherche, contexte et variantes d'explication. Aucun modèle métier du cœur n'est un contrat HTTP public.

**MCP** (`adapters/mcp-java`)

- Le SDK Java MCP officiel fournit le framing et le transport. Aucun type du SDK n'apparaît dans `ContextRequest`, `ContextBundle`, `SearchStrategy` ni les modèles métier.
- Le premier transport est STDIO. `stdout` est réservé au flux JSON-RPC : aucun diagnostic applicatif n'y est écrit.
- Les outils se limitent aux capacités stables : `list_projects`, `search_code`, `find_symbol`, `find_usages`, `build_context`, `explain_context`. Un outil s'ajoute sur un besoin réel, sans variante redondante de `build_context`.
- Les réponses sont du JSON dans un contenu texte MCP.

**Clients assistants** (`adapters/assistant-clients`)

- Le module génère des commandes ou des fragments de configuration vers le serveur MCP. Il ne modifie pas les préférences de l'utilisateur et n'ouvre aucun autre chemin vers le cœur, qui reste indépendant de lui, comme le serveur MCP.

Périmètre : `adapters/*` et `NexusApplication`. Hors périmètre : transport MCP distant (Streamable HTTP) ; structure du build Maven et extraction de modules ([ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)).

## Do's and Don'ts

### Do

- Faire déléguer la CLI, REST et MCP à `NexusApplication`.
- Déclarer Quarkus dans le seul `adapters/rest-quarkus/pom.xml` et le SDK MCP dans le seul `adapters/mcp-java/pom.xml`.
- Limiter une ressource REST ou un handler MCP à valider, résoudre le projet, appeler la façade et traduire.
- Versionner le contrat HTTP sous `/api/v1` et définir ses DTO dans l'adaptateur.
- Limiter `adapters/assistant-clients` à générer des commandes ou des fragments de configuration.

### Don't

- Ne pas ajouter de dépendance Quarkus ou MCP au `pom.xml` racine ni à `core/pom.xml`.
- Ne pas calculer de score ni reconstruire de `ContextBundle` dans un adaptateur.
- Ne pas faire apparaître un type du SDK MCP hors de l'adaptateur MCP.
- Ne pas écrire sur `stdout` dans l'adaptateur MCP hors du transport STDIO.
- Ne pas ajouter de variante redondante de `build_context` ni traiter la liste des outils candidats comme une API figée.
- Ne pas faire dépendre `adapters/assistant-clients` du cœur ou du serveur MCP, ni modifier par lui les préférences de l'utilisateur.

## Consequences

### Positive

- Quarkus et MCP restent optionnels ; le cœur demeure une bibliothèque et la CLI reste autonome.
- La parité entre CLI, REST et MCP tient à une façade unique.
- La compatibilité MCP suit le SDK officiel ; un autre transport s'ajoute sans toucher au moteur.

### Negative

- La façade et les traductions aux frontières sont à maintenir.
- Une version majeure du SDK peut imposer une migration.
- STDIO ne couvre pas un serveur distant.

### Risks

- De la logique métier entre dans un handler ou une ressource : les règles de délégation échouent.
- Un journal corrompt le transport STDIO : la règle `mcp-stdout-reserved-for-transport` limite l'usage de `System.out`.
- REST et MCP divergent : tests de parité ([ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)).
- Le SDK rompt sa compatibilité : version gérée par `mcp-bom`, artefact empaqueté testé par `scripts/release/test-mcp-protocol.ps1`.

### Réversibilité

Un adaptateur se remplace sans modifier le cœur. Réexaminer la décision si STDIO ne suffit pas ou si une exposition distante devient nécessaire, si le SDK officiel est abandonné ou incompatible, si un proxy standard devient plus simple et plus fiable, si la façade devient trop large ou si la composition du moteur se dédouble.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.rules.ts` :
  - `quarkus-dependencies-only-in-rest-adapter` : aucun `groupId` Quarkus dans les `pom.xml` de `core`, `mcp-java` et `assistant-clients` ; le `pom.xml` racine n'est pas couvert ;
  - `rest-adapter-delegates-business-logic`, `mcp-handlers-delegate-to-nexus-application` : aucun service technique du moteur nommé, aucun `ContextBundle` ni `RankedCandidate` construit ;
  - `mcp-sdk-only-in-mcp-adapter`, `mcp-sdk-confined-to-mcp-adapter`, `mcp-adapter-uses-official-sdk` : SDK officiel, dans le seul adaptateur MCP ;
  - `mcp-stdout-reserved-for-transport` : `System.out` seulement pour construire le transport STDIO ;
  - `assistant-clients-independent-of-engine`, `assistant-clients-write-no-file` : module autonome, sans écriture de fichier.
- Tests des trois adaptateurs (`adapters/*/src/test/java`), dont `NexusMcpServerIntegrationTest`, qui compare un vrai client STDIO à `NexusApplication` ; lancés par `./mvnw -B clean install`.
- `scripts/release/test-mcp-protocol.ps1` : dialogue MCP réel avec l'artefact empaqueté, sous Docker et avec l'installateur Windows.

### Manual Enforcement

- La revue vérifie qu'un handler ne calcule aucun score et qu'un nouvel outil MCP répond à un besoin réel.

### Écarts constatés

- Constat du 2026-10-29, vérifié le 2026-12-22 : le `pom.xml` racine importe la BOM Quarkus et gère `quarkus-maven-plugin`, alors que la décision l'exclut.
- Constat du 2026-10-29, vérifié le 2026-12-22 : l'adaptateur REST est un module du réacteur Maven racine et hérite de son parent, alors que l'option étudiée était un sous-projet Maven séparé.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 3, contexte et périmètre](../arc42/03-contexte-perimetre.md), [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : [REST](../../developer/rest-api.md), [MCP](../../developer/mcp.md), [architecture d'implémentation](../../developer/architecture-implementation.md) ; décision liée [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md) ; [Model Context Protocol](https://modelcontextprotocol.io/), [SDK Java MCP](https://github.com/modelcontextprotocol/java-sdk).
- Remplace : [ARCH-0039](../../project/history/adr/ARCH-0039-isoler-l-adaptateur-rest-quarkus-du-coeur-nexus.md), [ARCH-0040](../../project/history/adr/ARCH-0040-exposer-nexus-via-un-adaptateur-mcp-stdio-mince.md), [ARCH-0041](../../project/history/adr/ARCH-0041-reutiliser-le-serveur-mcp-pour-les-clients-assistants.md), [BE-0016](../../project/history/adr/BE-0016-utiliser-le-sdk-java-officiel-pour-mcp.md) · Remplacé par : —
