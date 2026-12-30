# Fiche FURY

Ce que les agents d'une campagne FURY doivent savoir de ce dépôt et que `AGENTS.md` et `.claude/rules/` ne disent pas.

## Contrôles par zone

| Zone | Contrôle ciblé, lancé par l'agent | Durée |
|---|---|---|
| `core/**` | `./mvnw -B -ntp -pl core test -Dtest=<Classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` | 1 min |
| `core/**`, avant le commit | `./mvnw -B -ntp -pl core test` | 7 à 9 min |
| `adapters/<module>/**` | `./mvnw -B -ntp -pl adapters/<module> -am test`, qui rejoue les tests de `core` | 9 à 10 min |
| `docs/**`, `scripts/release/**`, workflows, versions | `bash .claude/scripts/contracts.sh` | 1 à 2 min |
| recherche, extraits, analyse du texte | `bash scripts/compare-search-quality.sh <commit de départ>` | 2 à 5 min |
| toute zone | `archgate check --base HEAD` | 10 s |
| `openspec/changes/<change>/**` | `openspec validate <change> --strict` | 5 s |
| `.claude/**`, `.nexusignore` | `pwsh -NoProfile -File .claude/hooks/tests/Test-Hooks.ps1` | non mesurée |

Suite complète, lancée par le pilote : skill `nexus-validate`, mode `full`. 10 à 15 min.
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

- Un seul build Maven complet à la fois sur ce dépôt : les tests à délai court ont besoin du processeur. Depuis Git Bash, chercher un `java` en cours avec `pwsh`, pas `powershell`.
- Deux changes développés en parallèle peuvent fusionner sans conflit et ne plus compiler : lancer `./mvnw test-compile` après chaque intégration.
- `archgate check` écrit deux `rules.d.ts` ignorés par Git (`.archgate/`, `docs/architecture/`), comptés dans le corpus `full` : les supprimer avant un build complet.
- Le corpus `full` est plafonné, et chaque fichier y compte pour 12 000 caractères au plus : une page ajoutée peut faire échouer `RealSemanticBenchmarkCorpusTest`, et découper un gros fichier augmente le volume.
- Ne jamais copier dans `docs/` une requête du corpus de référence : elle fausse la mesure de recherche.
- `scripts/release/coverage_floors.py` refuse un écart de plus de 3 points : du code déplacé impose de remesurer les planchers. Du code propre à Windows dans `com.nexus.security` fait baisser la couverture Linux.
- `scripts/verify-scale-budgets.py` dépasse ses budgets de temps sur un poste chargé, `main` compris : comparer les deux branches en alternance, la CI tranche.
- Une variable `NEXUS_*` se déclare dans `docs/user/environment-variables.md`, et dans le Compose ou `COMPOSE_EXCLUSIONS` ; une page de `docs/developer/`, dans son index.
- Archiver un change casse les liens relatifs de `design.md` : y écrire les chemins en code.
- Tests Linux : conteneur, compte non root ; `-pl core verify` demande `-am`.
- `scripts/openspec/check-mermaid.mjs` se lance depuis un dossier qui contient `mermaid` et `jsdom`, avec des chemins absolus.
- `mvnw.cmd`, les `.cmd` et les `.ps1` gardent leurs CRLF : outil Edit, jamais `sed -i`.
- Un chemin de worktree long fait dépasser la limite Windows dans `target/`. Les hooks ne couvrent pas les worktrees.
