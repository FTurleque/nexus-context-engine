# Proposition

## Why

Quand la même demande ne rend plus le même contexte, l'utilisateur ne voit que deux gros documents JSON. Rien ne lui dit quel extrait est entré, lequel est sorti, ni quelle composante du score a bougé. L'idée « Comparer deux contextes » de la roadmap répond à ce besoin : « comprendre pourquoi une réponse a changé » (`docs/project/governance/ROADMAP.md`, « Idées de fonctionnalités »).

Le porteur a donné son accord le 27/12/2026, pour une conception sans état : l'appelant fournit les deux sorties, NEXUS les compare, rien n'est lu dans l'index ni conservé.

Faits relus au HEAD `f9262740` de `main` (27/12/2026).

## What Changes

- [Existant vérifié] Une sortie de contexte a un contrat unique sur les trois canaux : `PublicOutput.Context` et `PublicOutput.FederatedContext` (`core/src/main/java/com/nexus/exposure/PublicOutput.java:133`, `:153`). La CLI y ajoute seulement la clé `command` (`core/src/main/java/com/nexus/exposure/PublicOutputSchema.java:26`).
- [Existant vérifié] `scoreComponents` est toujours servi ; `reasons` ne l'est qu'avec `explain` (`core/src/main/java/com/nexus/context/BudgetedContextSelector.java:154-165`), comme `excluded` (`core/src/main/java/com/nexus/context/DefaultContextBuilder.java:151`, `core/src/main/java/com/nexus/context/FederatedContextService.java:107`).
- [Existant vérifié] Un corps REST est borné à 1 Mio (`adapters/rest-quarkus/src/main/resources/application.properties:3`) et une trame MCP à 1 048 576 octets (`adapters/mcp-java/src/main/java/com/nexus/mcp/McpStdioInputStream.java:18`).
- [Existant vérifié] Une opération publique se déclare dans `PublicOutputSchema.OPERATIONS`, sinon les tests de parité échouent (`PublicOutputSchema.java:57`).
- [Exigence] Une opération compare deux sorties JSON de contexte, simples ou fédérées, et rend les éléments ajoutés, retirés et modifiés, avec rang, score par composante, raisons, budget, exclusions et métadonnées.
- [Exigence] Les documents fournis sont non fiables : taille bornée avant désérialisation, structure vérifiée, tout texte restitué repassé au masquage, contenu jamais réaffiché.
- [Exigence] Ce qui ne peut pas être comparé (`explain` d'un seul côté, champ absent d'une version) est nommé, jamais présenté comme un changement.
- [Décision] Même contrat sur les trois canaux : commande CLI `context-compare`, `POST /api/v1/context/compare`, outil MCP `compare_contexts`. Aucune divergence nouvelle.
- [Décision] Un contexte simple ne se compare pas à un contexte fédéré : la demande est refusée.

## Type de changement

fonctionnel (nouvelle opération publique) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Sécurité et sortie publique » (comparaison et projection dans `com.nexus.exposure`), « Composition et CLI », « Adaptateurs » (REST et MCP).
- Surfaces : CLI, REST et MCP.

**Hors périmètre :**
- Conserver un historique de contextes, ou reconstruire un ancien contexte.
- Relancer une recherche ou lire l'index pour expliquer un écart.
- Comparer deux résultats de recherche (`search`).
- Afficher un diff de texte : l'appelant possède déjà les deux contenus.
- Dire la cause d'un écart (commit, réindexation, réglage) : l'outil montre ce qui a changé dans les sorties.

**Dépendance entre changes :** après `audit-1227-s5-frontieres-et-contrats-types` (métadonnées typées, AUD-ARC-09), pour lire la liste des clés dans les records définitifs.

## Capabilities

### New Capabilities
- `context-comparison`: comparaison sans état de deux sorties JSON de contexte fournies par l'appelant, ses bornes, ses règles d'appariement et ce qu'elle restitue.

### Modified Capabilities

Aucune. `public-output-projection › Les trois canaux exposent les mêmes clés` et `context-content-provenance` s'appliquent sans changer.

## Impact

- Code : `com.nexus.exposure` (`PublicOutput`, `PublicOutputProjection`, `PublicOutputSchema`, lecture et comparaison des documents), `NexusApplication`, `NexusCli`, `CliRenderer`, une ressource REST, `NexusMcpTools`, `McpToolSchemas`.
- Contrat public : **ajout** d'une commande, d'un endpoint et d'un outil. Aucune sortie existante ne change.
- Tests : parité des trois canaux, `PublicOutputSchemaTest`, tests de l'opération.
- Documentation durable : `docs/developer/context-building.md`, `cli.md`, `rest-api.md`, `mcp.md`, `current-limitations.md`, `openspec-traceability.md`, `docs/user/quickstart.md`, `README.md`, `ROADMAP.md`.
- Effet coûteux à inverser : le contrat public ajouté. Ni migration, ni reconstruction, ni dépendance.
- ADR : aucun nouveau. L'opération suit ARCH-0075, ARCH-0085 et SEC-0094 sans les changer.
