# Guide développeur NEXUS

Ce répertoire contient la documentation développeur **courante** : elle suit l'exact head. Les résultats d'itération et de benchmark, datés, sont dans [`../project/history/`](../project/history/README.md) ; les décisions, append-only, dans le [registre des ADR](../architecture/adr/README.md).

## État courant

```text
version      0.3.1
Java         >=21, release 21
Maven        3.10.3 via wrapper vérifié
integration  main
release      tag v* sur main
Quarkus      pom.xml, propriété quarkus.platform.version
MCP SDK      pom.xml, propriété mcp.sdk.version
```

Le build courant utilise **Maven 3.10.3** via le wrapper et son ancre d'intégrité versionnée.

Les campagnes NXA3 et NXA4 constituent la baseline de hardening courante. Une ancienne PR ou un ancien run vert n'est jamais une preuve pour un nouveau HEAD : la preuve applicable reste le run exact-head du commit concerné.

## Parcours recommandé

| Sujet | Document |
|---|---|
| architecture globale | [Architecture](../architecture/overview.md) |
| Arc42 | [Documentation d'architecture](../architecture/README.md) |
| architecture concrète | [Architecture d'implémentation](architecture-implementation.md) |
| limites et watch items | [Limites actuelles](current-limitations.md) |
| filesystem / locks / support réseau | [Support filesystem](filesystem-support.md) |
| roadmap | [Roadmap](../project/governance/ROADMAP.md) |
| provenance et fraîcheur des index | [Index provenance](index-provenance.md) |
| release / migration / recovery | [Release et recovery](release-and-recovery.md) |
| CI / supply-chain | [CI et supply-chain](ci-and-supply-chain.md) |
| gouvernance branches | [Gouvernance](branch-governance.md) |
| contexte et budgets | [Construction du contexte](context-building.md) |
| découverte native | [Limites de découverte](native-context-discovery-limits.md) |
| REST | [API REST](rest-api.md) |
| sémantique / Ollama | [Recherche sémantique](semantic-search.md) |
| Code Intelligence | [Code Intelligence](code-intelligence.md) |
| JDT LS | [JDT Language Server](jdt-language-server.md) |
| MCP | [MCP](mcp.md) |
| Git | [Contexte Git](git-context.md) |
| CLI | [CLI](cli.md) |
| AI Skills Registry | [AI Skills Registry](ai-skills-registry.md) |
| indexation | [Pipeline](indexing-pipeline.md), [bornes du corpus](indexing-corpus-limits.md), [autres langages](multi-language.md), [lectures bornées](bounded-file-io.md) |
| SQLite | [Mise à niveau](sqlite-upgrade-recovery.md), [contention d'écriture](sqlite-write-contention.md) |
| recherche et classement | [Classement](search-ranking.md), [taille des requêtes](query-size-policy.md), [portée fédérée](federated-scope-fail-fast.md) |
| sources de contexte | [Sources natives](native-context-sources.md), [Agent Skills](agent-skills.md) |
| secrets et exposition | [Redaction](secret-redaction.md), [exposition REST](rest-exposure-security.md) |
| imports externes | [MINOS](minos-code-intelligence.md), [sécurité MINOS](minos-import-security.md), [sécurité SCIP](scip-import-security.md) |
| tests et diagnostic | [Reproduire et déboguer](reproduce-and-debug.md), [couverture des adaptateurs](adapter-coverage-gates.md) |
| scale | [Recherche à grande échelle](large-scale-search.md), [mesure de référence](large-scale-baseline-runbook.md), [garde de régression](scale-regression-benchmark.md) |
| qualifications | [Cycle de vie Lucene](lucene-lifecycle-qualification.md), [options de la JVM](runtime-flags-qualification.md) |
| publication | [Release immuable](immutable-release-publishing.md) |
| outillage Claude Code | [Outillage Claude Code](claude-code.md) |
| specs OpenSpec (schéma, conventions, contrôles) | [OpenSpec](openspec.md) |
| traçabilité exigence → preuve | [Traçabilité OpenSpec](openspec-traceability.md) |

## Contrats à préserver

Les [invariants d'architecture](../architecture/overview.md#invariants) listent les contrats des campagnes NXA3, NXA4 et de leur suite, avec leurs valeurs ; la même page décrit la [composition](../architecture/overview.md#composition). S'y ajoutent :

- filesystems locaux qualifiés Linux/Windows seulement : SMB/NFS et filesystems distribués ne sont pas supportés sans qualification dédiée ([support](filesystem-support.md)) ;
- Git local et en lecture seule ; chaque entrée d'arbre est débitée du budget de découverte avant collecte ([contexte Git](git-context.md)) ;
- limites REST fédérées alignées sur les politiques centrales ;
- un dérivé Lucene absent ou issu d'une autre politique force sa reconstruction ;
- Dependabot cible `main`.

## Build

```powershell
.\mvnw.cmd clean install
```

ou :

```bash
./mvnw clean install
```

## Contribution

1. Modifier la documentation courante lorsque le contrat change.
2. Ajouter une preuve automatique lorsqu'un fait documentaire est machine-vérifiable.
3. Ne pas présenter un ancien run vert comme preuve d'un nouveau head.
4. Ne pas abaisser un budget/seuil pour masquer une régression.
5. Toute décision structurante durable implique un ADR lorsque le changement dépasse un simple durcissement d'implémentation.

Protection de `main` et modèle à **un seul mainteneur** : [gouvernance](branch-governance.md).

## Chemins et identité

Traversée strict ou compatibility, projection des chemins publics et identité `RepositoryPath` : voir la [vue d'architecture](../architecture/overview.md#contrat-de-hardening-du-9-septembre-2026).
