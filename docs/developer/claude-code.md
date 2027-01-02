# Outillage Claude Code du dépôt

Le dépôt versionne une configuration Claude Code destinée au développement et à la maintenance de NEXUS. Elle n'est pas utilisée par le runtime NEXUS et ne crée aucune dépendance du produit envers un fournisseur d'agent (ARCH-0077).

## Contenu

```text
AGENTS.md                     instructions du projet, communes à tous les agents
CLAUDE.md                     importe AGENTS.md ; repères, flux de travail et table de l'outillage Claude Code
.claude/settings.json         permissions et hooks partagés
.claude/rules/                règles chargées selon les fichiers touchés
.claude/agents/               sous-agents spécialisés
.claude/skills/               procédures réutilisables (Agent Skills)
.claude/commands/             commandes /nx-*
.claude/hooks/                hooks PowerShell 7 et leurs tests
.claude/scripts/contracts.sh  contrats CI exécutables localement
```

`.claude/settings.local.json` reste local et ignoré par Git.

## Chargement des instructions

Par défaut, Claude Code ne lit `AGENTS.md` que si aucun `CLAUDE.md` n'existe, ni à la racine ni sous `.claude/`. Le `CLAUDE.md` racine l'importe donc en première ligne (`@AGENTS.md`), avec les documents qu'`AGENTS.md` désigne par `@docs/...`. La commande `/memory` liste les fichiers chargés.

## Interaction avec NEXUS

Conformément à SEC-0033, NEXUS sépare les sources contextuelles des configurations opérationnelles :

- `.claude/skills/*/SKILL.md` sont des sources contextuelles que NEXUS peut sélectionner dans un `ContextBundle` ; ils ne contiennent donc ni chemin local, ni secret ;
- `.claude/settings.json`, les hooks et les commandes sont des configurations opérationnelles : NEXUS ne les injecte pas et n'exécute jamais leurs scripts ;
- `CLAUDE.md` est exclu par `.nexusignore`. NEXUS le traiterait sinon comme instruction native de priorité 80 : sous un budget serré, il ne retient qu'une instruction et ce fichier passerait devant `AGENTS.md`, cas que l'étape 9 du self-smoke refuse.

Le skill de dogfooding `nexus-context-validation` vit dans `.claude/skills/` : il est à la fois utilisable par Claude Code et sélectionné par l'étape 11 du self-smoke. Toute évolution de `CLAUDE.md`, d'`AGENTS.md` ou des skills doit être suivie d'un `scripts/self-smoke.ps1`.

## Utiliser NEXUS sur ce dépôt

NEXUS sert aussi de source de contexte pendant le développement de NEXUS. Les commandes se lancent à la racine de la copie principale, après un build ; elles écrivent dans le `NEXUS_HOME` du poste.

Enregistrer et indexer :

```powershell
.\scripts\nexus.cmd project add . nexus-context-engine
.\scripts\nexus.cmd index nexus-context-engine
.\scripts\nexus.cmd inspect nexus-context-engine
```

Brancher Claude Code : le générateur affiche la commande `claude mcp add` à exécuter, sans rien modifier. Il écrit des chemins absolus propres au poste : la configuration se range dans la portée utilisateur, jamais dans un fichier suivi.

```powershell
java -jar .\adapters\assistant-clients\target\nexus-assistant-clients-0.4.1-runner.jar claude-cli .\adapters\mcp-java\target\nexus-mcp-java-0.4.1-runner.jar command
```

Un poste où NEXUS est installé par l'installateur Windows a déjà cette entrée si Claude Code y a été coché ; il suffit d'enregistrer et d'indexer le dépôt avec la commande `nexus` installée, sous le même `NEXUS_HOME`. Une liste de projets vide rendue par `list_projects` signifie que le serveur lit un `NEXUS_HOME` où rien n'est enregistré.

L'index ne suit pas le dépôt : relancer `index` après un changement de branche, une fusion ou une série de modifications. L'indexation est incrémentale.

`.nexusignore` écarte de cet index les archives et les relevés datés (`openspec/changes/archive/`, `docs/project/history/`, `docs/project/audits/`), qui passaient devant la documentation courante. Les ADR en vigueur et les changes en cours restent indexés. Pour chercher dans une archive, utiliser `git grep`.

## Plugins

Prérequis : Claude Code 2.1.324 ou plus. Une version antérieure n'accepte pas un SHA comme `ref` et ne charge pas les marketplaces du dépôt.

`.claude/settings.json` déclare deux marketplaces, chacun épinglé par le SHA complet d'un commit relu, et active `archgate@archgate` et `code-supervisor@ai-toolkit-registry`. Le second lance un relecteur local aux événements `Stop` et `SubagentStop`. Le contrat `scripts/release/plugin_marketplace_contracts.py` refuse une branche, un tag, un SHA abrégé ou un plugin sans marketplace déclaré. Montée : skill `nexus-dependency-bump`.

## Hooks

Prérequis : PowerShell 7 (`pwsh`) dans le `PATH`.

| Hook | Effet |
|---|---|
| `SessionStart` | résume branche, copie de travail et retard sur `origin/main` (sans réseau) |
| `PreToolUse` Bash/PowerShell | refuse force-push, push direct ou suppression de `main`, `git push --mirror`/`--all`, `--no-verify`, `git rebase -i`, `mvn` hors wrapper, `gh pr merge` sans `--match-head-commit`, en squash/rebase ou avec `--admin`, `archgate init`/`adr create`, `sed -i` sur `.cmd`/`.ps1` ; demande confirmation avant `git reset --hard`/`git clean -f` ; s'applique aussi derrière `rtk` et `git -C` |
| `PreToolUse` Edit/Write | refuse l'écriture de secrets et la modification d'une migration publiée ; demande confirmation pour un ADR accepté, un audit daté ou une ancre d'intégrité |
| `PostToolUse` Edit/Write | rappelle les effets de bord (contrats doc, versions de politique, ancres, index ADR, self-smoke après une instruction ou un skill) et détecte les fins de ligne LF dans les `.cmd` |

Tests de non-régression, qui vérifient aussi l'import d'`AGENTS.md` et l'exclusion de `CLAUDE.md` dans `.nexusignore` :

```powershell
pwsh -NoProfile -File .claude/hooks/tests/Test-Hooks.ps1
```

## Maintenance

- Une nouvelle règle de gouvernance (check obligatoire, borne, procédure) se reflète dans la règle, le skill ou le hook concerné, et dans cette page.
- Un nouveau hook ou une nouvelle règle de garde s'accompagne d'un cas dans `Test-Hooks.ps1`.
