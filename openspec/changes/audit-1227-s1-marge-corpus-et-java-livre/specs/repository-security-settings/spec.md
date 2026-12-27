# Spec Delta

## ADDED Requirements

### Requirement: Dependabot suit les images de base dans la ligne Java 21
`.github/dependabot.yml` SHALL déclarer l'écosystème `docker` sur `/packaging/docker` et SHALL ignorer les montées majeures de `eclipse-temurin`.

#### Scenario: Configuration du dépôt
- **WHEN** `bash .claude/scripts/contracts.sh` lit `.github/dependabot.yml`
- **THEN** l'entrée `docker` vise `/packaging/docker` et porte l'exclusion `version-update:semver-major` pour `eclipse-temurin`

#### Scenario: Exclusion retirée
- **GIVEN** une copie de travail sans cette exclusion
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le fichier et la dépendance

#### Scenario: Images reconnues
- **WHEN** le mainteneur lit le dernier journal Dependabot de l'écosystème `docker` après la fusion
- **THEN** `eclipse-temurin` et `maven` y figurent comme dépendances analysées
