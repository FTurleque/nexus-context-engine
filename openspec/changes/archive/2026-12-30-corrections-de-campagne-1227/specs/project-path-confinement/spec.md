# Spec Delta

## ADDED Requirements

### Requirement: Une instruction ou un skill écarté par une jonction est signalé
La découverte des instructions, des skills et des personnalisations SHALL écarter une jonction Windows non ignorée qui sort du projet, mène à un répertoire déjà parcouru ou à aucun répertoire, sans interrompre la recherche des autres éléments. Chaque refus SHALL figurer une fois dans les diagnostics du contexte, avec son chemin relatif et sa raison.

#### Scenario: Instructions
- **GIVEN** sous Windows, un projet avec un `AGENTS.md` et, à côté, une jonction vers l'extérieur et une autre sans cible
- **WHEN** les instructions sont découvertes
- **THEN** `AGENTS.md` est retenu et chaque jonction donne un diagnostic `CONTEXT_READ_REFUSED`

#### Scenario: Skills
- **GIVEN** sous Windows, un dossier de skills qui contient un skill valide et les deux mêmes jonctions
- **WHEN** les skills sont découverts
- **THEN** le skill est retenu et chaque jonction donne un seul diagnostic

#### Scenario: Jonction vers un ancêtre
- **GIVEN** sous Windows, une jonction vers un répertoire parent dans un dossier de skills, dans le registre de skills et dans `.claude/agents`
- **WHEN** le contexte découvre ses sources
- **THEN** aucune n'est suivie et chacune donne un seul diagnostic
