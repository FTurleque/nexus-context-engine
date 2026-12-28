# Spec Delta

## ADDED Requirements

### Requirement: Chaque étape Java 21 des workflows utilise la version Java déclarée
`config/tool-integrity.properties` SHALL déclarer la version de Java livrée. Chaque `java-version` de version majeure 21, dans un workflow ou une action composite, SHALL être égale à cette déclaration. Un contrôle local SHALL échouer, en nommant le fichier et la ligne, sur une valeur différente, flottante ou illisible.

#### Scenario: Version flottante
- **GIVEN** un workflow qui déclare `java-version: '21'`
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le fichier, la ligne, la valeur lue et la valeur attendue

#### Scenario: Montée partielle
- **GIVEN** une déclaration passée à une nouvelle version et un workflow resté sur l'ancienne version exacte
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant ce workflow et la ligne

#### Scenario: Valeur illisible
- **GIVEN** une étape `actions/setup-java` dont `java-version` est une expression `${{ … }}` ou est remplacée par `java-version-file`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en signalant une forme non prise en charge

#### Scenario: Autre version majeure
- **GIVEN** une étape qui déclare `java-version: '24'`
- **WHEN** le contrat s'exécute
- **THEN** cette étape n'est pas signalée

#### Scenario: Workflows du dépôt
- **WHEN** le contrat s'exécute sur `.github/workflows` et `.github/actions`
- **THEN** il se termine avec le code 0 et annonce un nombre d'étapes Java 21 contrôlées supérieur à zéro

### Requirement: Les livrables qualifiés exécutent la version Java déclarée
La qualification de l'image Docker et celle de la distribution Windows SHALL lire la version du Java embarqué et SHALL échouer si elle diffère de la version déclarée.

#### Scenario: Image Docker
- **WHEN** `docker-distribution.yml` qualifie l'image construite
- **THEN** la propriété `java.runtime.version` lue dans un conteneur de cette image est égale à la version déclarée

#### Scenario: Distribution Windows
- **WHEN** `windows-installer.yml` construit la distribution
- **THEN** la propriété `java.runtime.version` du runtime embarqué est égale à la version déclarée

#### Scenario: Java embarqué différent
- **GIVEN** une image dont le Java n'est pas la version déclarée
- **WHEN** la qualification lit sa version
- **THEN** elle échoue en donnant la version lue et la version attendue
- **AND** l'image qualifiée n'est pas exportée

### Requirement: Un contrôle hebdomadaire signale un Java 21 dépassé
Un workflow planifié chaque semaine SHALL comparer la version Java déclarée à la dernière version Temurin 21 stable publiée par Adoptium, et SHALL échouer si elles diffèrent. Il SHALL NOT être exécuté sur une pull request.

#### Scenario: Version à jour
- **GIVEN** une version déclarée égale à la dernière version publiée
- **WHEN** le contrôle s'exécute
- **THEN** il se termine avec le code 0

#### Scenario: Version dépassée
- **GIVEN** une version déclarée `21.0.12+8-LTS` et une dernière version publiée `21.0.13.1+2-LTS`
- **WHEN** le contrôle s'exécute
- **THEN** il se termine avec le code 1 et donne les deux versions

#### Scenario: Source indisponible
- **WHEN** l'API d'Adoptium ne répond pas ou rend une réponse illisible
- **THEN** le contrôle échoue avec un message distinct de « version dépassée »
- **AND** il n'annonce pas que la version est à jour
