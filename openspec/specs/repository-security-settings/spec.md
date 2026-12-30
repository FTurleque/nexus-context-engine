# repository-security-settings Specification

## Purpose
Définit la surveillance de sécurité active en permanence sur le dépôt public, indépendamment des PR en cours.
Documentation durable : docs/developer/branch-governance.md#openspec-repository-security-settings

## Requirements

### Requirement: Les dépendances fusionnées sont surveillées en continu
Le dépôt SHALL avoir les alertes Dependabot et les mises à jour de sécurité Dependabot activées.

#### Scenario: Lecture des réglages
- **WHEN** le mainteneur lit `security_and_analysis` du dépôt avec `gh api`
- **THEN** `dependabot_security_updates` vaut `enabled` et l'API des alertes de vulnérabilité répond 204

### Requirement: Les secrets poussés sont bloqués ou signalés
Le dépôt SHALL avoir le secret scanning et la push protection activés.

#### Scenario: Lecture des réglages
- **WHEN** le mainteneur lit `security_and_analysis` du dépôt
- **THEN** `secret_scanning` et `secret_scanning_push_protection` valent `enabled`

### Requirement: Le traitement des alertes est documenté
`SECURITY.md` SHALL décrire le délai de prise en charge, le triage et la fermeture justifiée des faux positifs.

#### Scenario: Faux positif d'une fixture de redaction
- **WHEN** le secret scanning signale une valeur d'une fixture de test de redaction
- **THEN** la procédure de `SECURITY.md` indique de fermer l'alerte comme utilisée en test, avec le chemin de la fixture

### Requirement: Un canal privé de signalement est ouvert et documenté
Le dépôt SHALL avoir le signalement privé de vulnérabilités activé, et `SECURITY.md` SHALL indiquer ce canal, les versions prises en charge et le délai de première réponse, en demandant de ne pas ouvrir d'issue publique.

#### Scenario: Lecture du réglage
- **WHEN** le mainteneur lit `private-vulnerability-reporting` avec `gh api`
- **THEN** la réponse vaut `{"enabled":true}`

#### Scenario: Profil communautaire
- **WHEN** le profil communautaire du dépôt est lu
- **THEN** il référence un fichier de politique de sécurité

### Requirement: Dependabot suit les images de base dans la ligne Java 21
`.github/dependabot.yml` SHALL déclarer l'écosystème `docker` sur `/packaging/docker` et SHALL ignorer les montées majeures de `eclipse-temurin`.

#### Scenario: Configuration du dépôt
- **WHEN** `bash .claude/scripts/contracts.sh` lit `.github/dependabot.yml`
- **THEN** l'entrée `docker` vise `/packaging/docker` et porte l'exclusion `version-update:semver-major` pour `eclipse-temurin`

#### Scenario: Exclusion retirée
- **GIVEN** une copie de travail sans cette exclusion
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le fichier et la dépendance

### Requirement: Les marketplaces de plugins du dépôt sont épinglés par commit
Chaque marketplace déclaré dans `extraKnownMarketplaces` de `.claude/settings.json` SHALL porter un `ref` égal au SHA complet, en minuscules, d'un commit relu. Chaque plugin activé SHALL désigner un marketplace déclaré dans ce fichier. Un contrat exécuté par la CI SHALL échouer en nommant l'entrée fautive.

#### Scenario: Marketplaces épinglés
- **WHEN** le contrat lit `.claude/settings.json` et que chaque `ref` est un SHA de 40 caractères hexadécimaux minuscules
- **THEN** il passe

#### Scenario: Référence mobile
- **GIVEN** un marketplace sans `ref`, ou dont le `ref` est une branche, un tag ou un SHA abrégé
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le marketplace

#### Scenario: Plugin sans marketplace déclaré
- **GIVEN** un plugin activé dont le marketplace n'est pas dans `extraKnownMarketplaces`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le plugin
