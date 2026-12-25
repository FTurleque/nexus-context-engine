# Proposition

## Why

Un assistant qui utilise NEXUS par MCP modifie du code, puis redemande du contexte : il reçoit l'état du dépôt à la dernière indexation, sans le savoir et sans pouvoir y remédier, car MCP n'expose ni l'indexation ni aucun signal de fraîcheur. Par ailleurs, les capacités ne sont pas les mêmes d'un canal à l'autre : la recherche de symboles et d'usages n'existe qu'en MCP, les statistiques d'index n'existent pas en MCP, et aucun canal ne permet de retirer un projet enregistré, dont les index restent sur le disque. `AGENTS.md` pose pourtant la règle : « Une capacité exposée garde les mêmes limites et les mêmes erreurs en CLI, REST et MCP ».

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] MCP expose neuf outils : `list_projects`, `search_code`, `search_across_projects`, `find_symbol`, `find_usages`, `build_context`, `explain_context` et les deux variantes fédérées de contexte (`adapters/mcp-java/src/main/java/com/nexus/mcp/NexusMcpTools.java:65-75`). Aucun n'indexe, n'inspecte ni ne retire un projet.
- [Existant vérifié] L'indexation existe en CLI (`index`, `core/src/main/java/com/nexus/cli/NexusCli.java:89`, options `--rebuild` et `--deep-java` en `:135-136`) et en REST (`POST /api/v1/projects/{projectId}/index`, paramètres `rebuild` et `deepJava`, `adapters/rest-quarkus/src/main/java/com/nexus/api/NexusResource.java:62-69`), toutes deux par `NexusApplication.index` (`core/src/main/java/com/nexus/application/NexusApplication.java:171`).
- [Existant vérifié] Les statistiques d'index existent en CLI (`inspect`, `NexusCli.java:95`) et en REST (`GET /api/v1/projects/{projectId}/index`, `NexusResource.java:71-75`), pas en MCP.
- [Existant vérifié] `find_symbol` et `find_usages` sont déclarés propres à MCP (`core/src/main/java/com/nexus/exposure/PublicOutputSchema.java:28`), alors que le cœur les porte déjà (`NexusApplication.java:279`, `:286`).
- [Existant vérifié] `ProjectRepository` n'a aucune opération de suppression : `save`, `findById`, `findByIds`, `findByRootPath`, `findAll` (`core/src/main/java/com/nexus/project/ProjectRepository.java`) ; la CLI ne connaît que `project add` et `project list` (`NexusCli.java:107`, `:114`).
- [Existant vérifié] Le seul repère de fraîcheur est `lastIndexedAt` dans la description d'un projet (`core/src/main/java/com/nexus/exposure/PublicOutput.java:24-31`) ; rien ne compare l'index à l'état courant des fichiers hors d'une indexation.
- [Exigence] MCP expose l'indexation d'un projet et ses statistiques, avec le même contrat que la CLI et REST.
- [Exigence] Les trois canaux exposent une vérification de fraîcheur à la demande, sans écriture.
- [Exigence] La CLI et REST exposent la recherche de symboles et d'usages, avec le même contrat que MCP.
- [Exigence] La CLI et REST permettent de retirer un projet : ses données d'index sont supprimées, son dépôt n'est pas touché.
- [Décision] Le retrait n'est pas exposé en MCP : c'est une opération destructrice qu'un assistant n'a pas à déclencher ; la divergence est déclarée dans `PublicOutputSchema`, comme les divergences existantes.
- [Écart] La règle de parité d'`AGENTS.md` n'est pas tenue aujourd'hui pour trois capacités (indexation, statistiques, symboles et usages). Ce change la rétablit et laisse une seule divergence, déclarée.

## Type de changement

fonctionnel (nouvelles commandes, nouveaux endpoints, nouveaux outils, suppression de données) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Adaptateurs » (REST, MCP), « Composition et CLI », « Projets et indexation », « Persistance », « Sécurité et sortie publique » (projection, schéma de sortie).
- Surfaces : CLI (`symbols`, `usages`, `freshness`, `project remove`), REST (quatre endpoints), MCP (trois outils).

**Hors périmètre :**
- La surveillance continue du système de fichiers et la réindexation automatique : la fraîcheur se vérifie à la demande, et l'indexation reste une action explicite.
- Un signal de fraîcheur calculé à chaque recherche : il coûterait un scan par requête.
- L'enregistrement d'un projet par MCP (`project add`) : il fait entrer un chemin arbitraire du poste dans NEXUS ; le laisser à l'utilisateur est un choix de sécurité, déclaré comme divergence.
- Le renommage d'un projet.
- La suppression de `NEXUS_HOME` ou de la base entière.

## Capabilities

### New Capabilities
- `project-lifecycle-operations`: indexation, statistiques, vérification de fraîcheur, recherche de symboles et d'usages, et retrait d'un projet, avec leur parité entre CLI, REST et MCP et les divergences déclarées.

### Modified Capabilities

Aucune. `public-output-projection › Les trois canaux exposent les mêmes clés` admet déjà les divergences déclarées ; `adapter-contract-tests` impose un test par endpoint et par outil, appliqué aux ajouts par les tâches.

## Impact

- Code : `NexusCli.java`, `CliRenderer.java`, `NexusApplication.java` (fraîcheur, retrait), `ProjectRepository.java` et `SqliteProjectRepository.java` (suppression), `SearchIndex` et `SemanticSearchIndex` (suppression d'un index dérivé), caches des runtimes longue durée, `NexusResource.java`, `ApiModels.java`, `NexusApiApplicationService.java`, `NexusMcpTools.java`, `PublicOutput.java`, `PublicOutputProjection.java`, `PublicOutputSchema.java`.
- Contrat public : **ajouts** seulement (commandes, endpoints, outils, records de sortie) ; `MCP_ONLY_OPERATIONS` se vide et une liste de divergence inverse apparaît.
- Effets coûteux à inverser : le retrait d'un projet supprime ses index ; il se répare par `project add` puis `index`, au prix d'une indexation complète. Aucune migration : les suppressions en cascade existent (`core/src/main/resources/db/migration/V001__initial_schema.sql`, six clés `ON DELETE CASCADE`).
- Sécurité : un outil MCP d'indexation permet à un assistant de déclencher un travail coûteux ; il reste borné par le budget d'indexation concurrente et, pour l'analyse profonde Java, par la liste de confiance JDT. Revue `nexus-security-auditor` exigée (REST touché).
- Documentation durable : `docs/developer/cli.md`, `docs/developer/rest-api.md`, `docs/developer/mcp.md`, `docs/developer/indexing-pipeline.md`, `docs/user/`, `README.md` (liste des commandes), `adapters/assistant-clients` (instructions générées, si elles citent les outils), `docs/developer/openspec-traceability.md`.
- Dépendance entre changes : indépendant des autres ; si `indexation-universelle-des-fichiers-texte` est livré avant, l'outil MCP de statistiques rend aussi les nombres par langage.

## Questions ouvertes

- [Question] Noms publics. Propositions : CLI `symbols`, `usages`, `freshness`, `project remove` ; REST `POST /api/v1/projects/{projectId}/symbols`, `POST /api/v1/projects/{projectId}/usages`, `GET /api/v1/projects/{projectId}/freshness`, `DELETE /api/v1/projects/{projectId}` ; MCP `index_project`, `inspect_index`, `check_index_freshness`. Un nom public est coûteux à changer : à arrêter par le mainteneur à la tâche 1.1.
- [Question] Analyse profonde Java par MCP : exposer le paramètre `deepJava` dans `index_project` (parité stricte, sous la liste de confiance JDT existante) ou le réserver à la CLI et à REST (divergence déclarée). Proposition : parité stricte.
- [Question] Coût de la vérification de fraîcheur : comparer les empreintes impose de lire tous les fichiers, comme une indexation sans changement. Un raccourci par taille et date de modification serait plus rapide mais moins sûr. Proposition : empreintes, coût mesuré à la tâche 5.1.
