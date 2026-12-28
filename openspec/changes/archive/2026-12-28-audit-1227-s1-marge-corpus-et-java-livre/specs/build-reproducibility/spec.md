# Spec Delta

## ADDED Requirements

### Requirement: L'API SLF4J et son fournisseur ont la même version
Le build SHALL résoudre `slf4j-api` et `slf4j-jdk14` à la même version dans les modules qui embarquent le fournisseur, et SHALL échouer si une dépendance exige une API plus récente que cette version.

#### Scenario: Versions résolues
- **WHEN** on lit l'arbre des dépendances de `core` et de `adapters/mcp-java`
- **THEN** `slf4j-api` et `slf4j-jdk14` y portent la même version

#### Scenario: API plus récente exigée
- **GIVEN** une dépendance qui exige `slf4j-api` au-dessus de la version gérée
- **WHEN** le build s'exécute
- **THEN** l'enforcer le fait échouer en nommant `org.slf4j:slf4j-api`
