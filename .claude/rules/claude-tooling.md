---
paths:
  - ".claude/**"
  - "CLAUDE.md"
  - "AGENTS.md"
  - ".nexusignore"
---

# Outillage Claude Code

- `AGENTS.md` porte les règles du projet, communes à tous les agents ; `CLAUDE.md`, à la racine, l'importe par `@AGENTS.md` et n'ajoute que l'outillage Claude Code. Sans cet import, Claude Code ne lit pas `AGENTS.md`. Pas de second `CLAUDE.md` sous `.claude/`.
- `CLAUDE.md` et tout ce qu'il importe se chargent à chaque session : rester bref. Une consigne propre à une zone du dépôt va dans `.claude/rules/` avec un `paths`, une procédure dans un skill.
- `CLAUDE.md` reste exclu par `.nexusignore`. Après une modification de `CLAUDE.md`, d'`AGENTS.md`, de `.nexusignore` ou d'un skill, lancer `scripts/self-smoke.ps1` (étapes 9 et 11).
- `AGENTS.md` énonce les règles essentielles, les plus importantes en tête car NEXUS peut n'en garder que le début ; `.claude/rules/` porte le détail par zone. Un agent ou un skill y renvoie au lieu de les recopier.
- Un ADR se cite par son identifiant courant (`DATA-0049`) ; un ADR archivé n'est pas une règle en vigueur.
- Chaque règle de garde a son cas dans `.claude/hooks/tests/Test-Hooks.ps1`, exécuté par `Windows gate`.
- Un agent, un skill, une commande ou un hook ajouté ou retiré se reflète dans la table de `CLAUDE.md` et dans `docs/developer/claude-code.md`.
- `.claude/settings.json` est partagé ; un réglage personnel va dans `.claude/settings.local.json`, non suivi.
