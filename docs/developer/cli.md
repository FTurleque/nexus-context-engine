# CLI NEXUS — surface de `main`

> Cette page décrit `main`, qui peut contenir des fonctions non encore publiées. Pour une version installée, lire le dépôt à son tag : `https://github.com/FTurleque/nexus-context-engine/tree/vX.Y.Z`.

Ce document décrit la CLI Phase 6. Le contrat historique MVP reste dans [`cli-mvp.md`](../project/history/cli-mvp.md).

## Commandes

```text
nexus project add <chemin> [nom] [--json]
nexus project list [--json]
nexus project remove <id-ou-nom> [--json]
nexus index <id-ou-nom> [--rebuild] [--deep-java] [--json]
nexus minos-import <id-ou-nom> < export-minos.json [--json]
nexus search <id-ou-nom> <requête> [--limit N] [--explain] [--json]
nexus search-federated <projet1,projet2,...> <requête> [--limit N] [--explain] [--json]
nexus context <id-ou-nom> <requête> [--budget N] [--explain] [--json]
nexus context-federated <projet1,projet2,...> <requête> [--budget N] [--explain] [--json]
nexus context-compare <avant.json> <après.json> [--json]
nexus inspect <id-ou-nom> [--json]
nexus freshness <id-ou-nom> [--json]
nexus symbols <id-ou-nom> <requête> [--limit N] [--json]
nexus usages <id-ou-nom> <symbole> [--limit N] [--json]
nexus --help [--json]
nexus --version [--json]
```

`--json` est global. `stdout` porte les résultats, `stderr` les erreurs.

`inspect` lit les statistiques de l'index, dont le nombre de fichiers par langage (`filesByLanguage`, une ligne par langage sans `--json`), et exige un projet `READY` : sur un projet non indexé, en cours d'indexation ou en échec, la commande échoue en erreur runtime (code 1). `freshness`, `symbols` et `usages` ont la même exigence.

`freshness` compare les fichiers courants du projet à son index, par chemin et par SHA-256, sans rien écrire : elle rend le nombre de fichiers ajoutés, modifiés et supprimés et la date de la dernière indexation, jamais un nom de fichier. « À jour » porte sur les seuls fichiers du projet que le scan retient : le résultat ne dit rien d'un import externe (MINOS, SCIP), d'une analyse `--deep-java`, ni d'un changement de version ou de configuration de NEXUS. La commande coûte un parcours complet du projet, sous les bornes du scan.

`symbols` et `usages` appliquent la limite par défaut et le maximum de `search` ; `--explain` y est refusé (code 2). Pour un nom d'un ou deux caractères, `usages` ne rend que les relations du symbole de ce nom exact : un nom plus long ou qualifié trouve aussi celles de ses membres.

`context-compare` compare deux fichiers produits par `context --json` ou `context-federated --json` ([règles](context-building.md#openspec-context-comparison)). Elle rend le code 0, avec ou sans différence, et n'ouvre ni ne crée `NEXUS_HOME`. Les deux fichiers font ensemble 1 048 576 octets au plus, en UTF-8, ou en UTF-16 avec une marque d'ordre (redirection de Windows PowerShell 5.1) ; au-delà, ou pour un document invalide, le code est 2. Un fichier absent, illisible ou non ordinaire (lien symbolique, tube) donne le code 1. `NEXUS_REQUIRE_STRICT_PATH_IO` s'applique à cette lecture.

`project remove` retire le projet du registre de NEXUS et supprime ses index et son workspace JDT LS ; aucun fichier du dépôt n'est touché. Une indexation ou une lecture en cours, vérification de fraîcheur comprise, fait échouer la commande sans rien modifier. Un répertoire symbolique la fait échouer aussi, avant toute suppression. Si un processus NEXUS encore ouvert empêche la suppression d'un fichier, le projet est retiré quand même et l'erreur (code 1) nomme ce qui reste à supprimer, `NEXUS_HOME/indexes/<id>` en général ([détail](indexing-pipeline.md#openspec-project-lifecycle-operations)).

Les réponses sont construites par la projection publique du cœur, `com.nexus.exposure.PublicOutputProjection` ([ARCH-0085](../architecture/adr/ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)), commune à la CLI, REST et MCP : mêmes clés, dans le même ordre, sur les trois canaux. Chemins relatifs au projet, aucune clé `rootPath`, `rank`, `id` et `excerpt` redigé sur chaque résultat classé, `qualifiedName`, `signature`, `source` et `target` redigés, `scoreComponents` et `metadata` triés par clé, `languages` et `technologies` en listes triées ; la liste des projets est triée par nom sans tenir compte de la casse, puis par identifiant, et une portée fédérée garde l'ordre demandé. Les résultats fédérés imbriquent `project` et `result` (recherche) ou `project` et `item` (contexte). Les tests `*OutputParityTest` des trois modules comparent chaque canal au contrat de `PublicOutputSchema`.

En JSON, la CLI ajoute la clé `command` en tête de chaque objet de premier niveau : c'est la seule divergence de forme de ce canal. Autre divergence déclarée : `context` et `context-federated` n'ont pas d'option de sources demandées (`PublicOutputSchema.CLI_COMMANDS_WITHOUT_REQUESTED_SOURCES`). `minos-import` n'existe que dans la CLI (`PublicOutputSchema.CLI_ONLY_OPERATIONS`), et `project add` et `project remove` n'existent pas en MCP (`PublicOutputSchema.OPERATIONS_ABSENT_FROM_MCP`). Le rendu humain lit les mêmes structures, signatures redigées comprises.

| Code | Sens |
|---:|---|
| 0 | succès |
| 1 | erreur runtime |
| 2 | erreur d'usage |

## Composition

Phase 6 supprime le second composition root historique de la CLI :

```text
arguments
  ↓
NexusCli — parsing / validation
  ↓
NexusApplication
  ↓
repositories / indexing / search / context / federation
  ↓
CliRenderer
```

REST et MCP utilisent la même façade. Les règles READY, providers, ranking et opt-ins sont donc communes.

## Build

```powershell
.\mvnw.cmd clean install
```

Fat JAR :

```powershell
java -jar .\target\nexus-context-engine-0.4.0-cli.jar --help
```

Archive installable :

```text
target/distribution/nexus-context-engine-0.4.0.zip
```

Voir [`release-and-recovery.md`](release-and-recovery.md).

## Projet et indexation

```powershell
java -jar .\target\nexus-context-engine-0.4.0-cli.jar project add C:\projets\mon-app mon-app
java -jar .\target\nexus-context-engine-0.4.0-cli.jar index mon-app
java -jar .\target\nexus-context-engine-0.4.0-cli.jar index mon-app --rebuild
```

JDT LS reste explicite et exige désormais une racine projet approuvée avant tout démarrage du subprocess :

```powershell
$env:NEXUS_JDTLS_HOME = 'C:\tools\jdtls'
$env:NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS = (Resolve-Path 'C:\projets\mon-app').Path
java -jar .\target\nexus-context-engine-0.4.0-cli.jar index mon-app --deep-java
```

`NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS` compare les chemins réels exacts (`;` sous Windows, `:` sous Unix). Ne placez dans cette allowlist que des repositories dont vous acceptez l'import des métadonnées Maven/Gradle.

Hardening Phase 6 :

- une seule indexation active par projet/processus ;
- `NEXUS_MAX_FILE_SIZE_BYTES` limite les fichiers avant hash/lecture ;
- `NEXUS_CODE_INTELLIGENCE_TIMEOUT_SECONDS` limite les providers externes ;
- `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS` ferme l'analyse JDT sur les repositories non approuvés ;
- exclusions/providers sont visibles dans les diagnostics d'indexation.

## MINOS

NEXUS ne lance jamais MINOS.

```powershell
Get-Content -Raw .\minos-export.json |
    java -jar .\target\nexus-context-engine-0.4.0-cli.jar minos-import mon-app --json
```

Le payload reste borné à 128 MiB ; au-delà, la commande finit avec le code 2, celui d'un argument invalide. Les chemins sont validés contre les fichiers canoniques déjà indexés et les métadonnées décodées sont soumises aux plafonds communs de Code Intelligence avant canonicalisation.

## Recherche mono-projet

```powershell
java -jar .\target\nexus-context-engine-0.4.0-cli.jar search mon-app "service de facturation" --limit 10 --explain
```

Le projet doit être `READY`.

## Recherche fédérée

```powershell
java -jar .\target\nexus-context-engine-0.4.0-cli.jar search-federated app-api,app-domain "facturation" --limit 20 --explain
```

La portée accepte noms uniques ou UUID séparés par des virgules. Chaque projet doit être `READY`. NEXUS sur-récupère localement avant diversification globale par `(projectId,path)` pour éviter un top-K artificiellement sous-rempli. Une échéance globale (60 s par défaut, `NEXUS_FEDERATION_DEADLINE_SECONDS`) borne la requête : les projets non commencés sont listés par la clé JSON `unservedProjects` et par la ligne « Projets non servis » du rendu humain, pour la recherche comme pour le contexte fédéré ([détail](large-scale-search.md#vecteur-de-requête-unique-et-échéance-globale)).

## ContextBundle mono-projet

```powershell
java -jar .\target\nexus-context-engine-0.4.0-cli.jar context mon-app "Corriger la facturation" --budget 2000 --explain
```

## Contexte fédéré

```powershell
java -jar .\target\nexus-context-engine-0.4.0-cli.jar context-federated app-api,app-domain "Corriger la facturation" --budget 4000 --explain
```

Le budget est global. Les quotas projet sont déterministes, les items portent leur provenance, le merge est round-robin et les contenus identiques sont dédupliqués. Instructions, skills et Git restent évalués dans leur projet d'origine.

## Sémantique

Désactivé par défaut. Activation explicite :

```powershell
$env:NEXUS_SEMANTIC_PROVIDER = "ollama"
$env:NEXUS_OLLAMA_EMBEDDING_MODEL = "qwen3-embedding:0.6b"
java -jar .\target\nexus-context-engine-0.4.0-cli.jar index mon-app --rebuild
java -jar .\target\nexus-context-engine-0.4.0-cli.jar search mon-app "adapter une requête au modèle métier"
```

La CLI n'a pas de flag sémantique dédié : l'opt-in commun par environnement évite un comportement différent entre CLI, REST et MCP.

## Qualification

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\validate-phase-6.ps1
```

Ce script inclut le reactor complet et `scripts/self-smoke.ps1` et vérifie également release, checksums, SBOM et archive installable.
