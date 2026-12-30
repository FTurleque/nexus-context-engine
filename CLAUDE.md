@AGENTS.md

# NEXUS — repères et outillage Claude Code

Les règles du projet sont dans `AGENTS.md`, importé en première ligne : dès qu'un `CLAUDE.md` existe, Claude Code ne charge pas `AGENTS.md` de lui-même. Ce fichier ajoute l'outillage Claude Code. Il est exclu de l'indexation NEXUS par `.nexusignore` : comme instruction native, il passerait devant `AGENTS.md` dans les contextes sous budget serré (étape 9 de `scripts/self-smoke.ps1`). Il ne contient ni chemin local ni secret.

## Travailler avec Claude Code

- Les règles de `.claude/rules/` se chargent d'elles-mêmes quand un fichier qu'elles ciblent est lu.
- Avant une évolution structurante, demander un plan à l'agent `nexus-architect` ; après une implémentation, faire relire par `nexus-reviewer`, et par `nexus-security-auditor` si `security/`, `context/`, `index/`, REST ou un workflow sont touchés.
- Valider par `/nx-validate` : `quick` pendant le développement, `full` avant une PR. Lancer le build complet en arrière-plan.
- Sous Windows, lancer les scripts bash par l'outil Bash (Git Bash) : depuis PowerShell, `bash` peut désigner WSL, où les contrats échouent à tort.
- Modifier un `.cmd` ou un `.ps1` avec l'outil Edit, qui garde les fins de ligne CRLF.
- Créer les worktrees sous `.claude/worktrees/`, ignoré par Git et par NEXUS.
- PR, merge et release suivent le skill `nexus-pr-workflow` : merge commit exact-head, tag `vX.Y.Z` sur un SHA de `main` (GEN-0089). Ne pas merger ni poser de tag sans l'accord du mainteneur.

## Outillage du dépôt

| Besoin | Outil |
|---|---|
| Valider une itération | `/nx-validate [quick\|full]`, skill `nexus-validate` |
| Relire un changement | `/nx-review [PR]`, agents `nexus-reviewer`, `nexus-security-auditor` |
| Concevoir une évolution | `/nx-feature <description>`, agent `nexus-architect`, skill `nexus-new-capability` |
| Spécifier un changement | skills `openspec-*` du poste, schéma `detailed-uml` (`docs/developer/openspec.md`) |
| Écrire des tests | agent `nexus-test-engineer` |
| CI rouge | `/nx-triage <PR>`, agent et skill `nexus-ci-triage` |
| Dépendances / Dependabot | `/nx-deps`, agent `nexus-dependency-steward`, skill `nexus-dependency-bump` |
| Migration SQLite | skill `nexus-schema-migration` |
| Politique de secrets | skill `nexus-redaction-change` |
| Décision d'architecture | `/nx-adr <sujet>`, skill `nexus-adr`, contrôle `archgate check` |
| Qualité du contexte produit par NEXUS | skill `nexus-context-validation` |
| Doc courante et contrats | agent `nexus-doc-keeper` |
| Préparer une release | `/nx-release`, skill `nexus-pr-workflow` |
| Bilan d'entretien | `/nx-health` |

Les hooks de `.claude/hooks/` refusent ou font confirmer les actions contraires à la gouvernance (liste dans `docs/developer/claude-code.md`). Un refus se traite à la cause, sans chercher une autre façon de passer.
