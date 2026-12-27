# Spec Delta

## ADDED Requirements

### Requirement: Une entrée ignorée et illisible n'est pas signalée
Le scan SHALL appliquer les règles d'exclusion à une entrée que le système refuse d'ouvrir avant de la déclarer illisible. Une entrée ignorée MUST NOT produire de diagnostic d'illisibilité ni faire échouer l'indexation. Une entrée générée ou sensible SHALL rester comptée comme telle.

#### Scenario: Répertoire ignoré et illisible
- **GIVEN** un projet dont `.gitignore` contient `pgdata/`, et dont le répertoire `pgdata` est illisible
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, le nombre d'entrées écartées est 0 et aucun diagnostic ne nomme `pgdata`

#### Scenario: Répertoire illisible non ignoré
- **GIVEN** le même projet sans la règle `pgdata/`
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, le nombre d'entrées écartées est 1 et un diagnostic nomme `pgdata`
