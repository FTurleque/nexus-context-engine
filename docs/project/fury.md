# Fiche FURY

Ce que les agents d'une campagne FURY doivent savoir de ce dépôt et que `AGENTS.md` et `.claude/rules/` ne disent pas.

## Contrôles par zone

| Zone | Contrôle ciblé, lancé par l'agent | Durée |
|---|---|---|
| `core/**` | `./mvnw -B -ntp -pl core test -Dtest=<Classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` | 1 min |
| `core/**`, avant le commit | `./mvnw -B -ntp -pl core test` | 7 min |
| `adapters/<module>/**` | `./mvnw -B -ntp -pl adapters/<module> -am test` | non mesurée |
| `docs/**`, `scripts/release/**`, workflows, versions | `bash .claude/scripts/contracts.sh` | 1 min |
| toute zone | `archgate check --base HEAD` | 10 s |
| `openspec/changes/<change>/**` | `openspec validate <change> --strict` | 5 s |
| `.claude/**`, `.nexusignore` | `pwsh -NoProfile -File .claude/hooks/tests/Test-Hooks.ps1` | non mesurée |

Suite complète, lancée par le pilote : skill `nexus-validate`, mode `full`. Plus de 8 min pour le seul build.
Seulement dans la CI : SonarCloud, CodeQL, OSV, bancs sur `ubuntu-24.04`, qualification sémantique réelle.
Secrets : aucun outil de recherche n'est installé. Relire le diff ; une valeur fictive de test contient `FAKE`.

## Relecteurs par zone

La première ligne qui correspond l'emporte. Deux relecteurs au plus par change.

| Fichiers touchés | Relecteur |
|---|---|
| `core/**/security/**`, `core/**/context/**`, `core/**/index/**`, `adapters/rest-quarkus/**`, `.github/workflows/**`, `packaging/**` | `nexus-security-auditor` et `nexus-reviewer` |
| `core/**`, `adapters/**` | `nexus-reviewer` |
| autres | `fury:reviewer` |

## Ressources Docker

| Besoin | Démarrer | Arrêter et tout retirer |
|---|---|---|
| Image d'essai | `docker build -t <préfixe>:essai -f <Dockerfile> .` | `docker rmi <préfixe>:essai` |
| Conteneur d'essai | Compose avec un projet, un nom, un port et un volume au préfixe du change | `docker compose -p <préfixe> down -v` |

Un conteneur `nexus-context-engine` peut servir sur le poste, au port 8080 : ne jamais employer ce nom ni ce port.

## Skills du projet

| Travail | Skill |
|---|---|
| ADR | `nexus-adr` |
| Dépendance, JDK, action GitHub | `nexus-dependency-bump` |
| Migration SQLite | `nexus-schema-migration` |
| Règle de redaction | `nexus-redaction-change` |

## Commandes qui demandent une confirmation

| Règle ou hook | Commandes à éviter | À la place |
|---|---|---|
| `guard-command.ps1` | `git reset --hard`, `git clean -f`, `git checkout -- .`, `git restore .` | annuler fichier par fichier |
| `Bash(gh pr close *)` | fermer une PR | la laisser ouverte et le signaler |
| `guard-command.ps1` | `archgate init`, `archgate adr create` | copier un gabarit de `docs/architecture/adr/gabarit/` |

## Pièges connus

- Un seul build Maven complet à la fois sur le poste.
- `archgate check` écrit deux `rules.d.ts` ignorés par Git (`.archgate/`, `docs/architecture/`), comptés dans le corpus `full` : les supprimer avant un build complet.
- Le corpus `full` est plafonné : une page ajoutée sous `docs/` peut faire échouer `RealSemanticBenchmarkCorpusTest`.
- `scripts/release/coverage_floors.py` refuse un écart de plus de 3 points : du code déplacé impose de remesurer les planchers.
- `mvnw.cmd`, les `.cmd` et les `.ps1` gardent leurs CRLF : outil Edit, jamais `sed -i`.
- Un chemin de worktree long fait dépasser la limite Windows dans `target/`.
