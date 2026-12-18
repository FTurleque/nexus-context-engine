# adapter-contract-tests Specification

## Purpose
Définit la granularité des tests de contrat des adaptateurs REST et MCP, pour qu'un contrat en échec ne masque pas les autres.
Documentation durable : docs/developer/adapter-coverage-gates.md#openspec-adapter-contract-tests

## Requirements

### Requirement: Un test par endpoint REST
`NexusResourceTest` SHALL contenir une méthode `@Test` distincte pour chaque endpoint REST public de l'adaptateur et pour chaque endpoint Quarkus exposé (`/q/health/ready`, `/q/metrics`).

#### Scenario: Endpoint en régression
- **WHEN** la réponse de `POST /api/v1/projects/{projectId}/search` ne respecte plus son contrat
- **THEN** seul le test de cet endpoint échoue et les tests des autres endpoints s'exécutent et sont rapportés

#### Scenario: Nombre de tests
- **WHEN** on lit le rapport Surefire de `NexusResourceTest`
- **THEN** il compte au moins un test par endpoint

### Requirement: Un test par outil MCP
`NexusMcpServerIntegrationTest` SHALL contenir une méthode `@Test` distincte pour chaque outil MCP exposé par le serveur.

#### Scenario: Outil en régression
- **WHEN** la réponse de l'outil `build_context` ne respecte plus son contrat
- **THEN** seul le test de cet outil échoue et les tests des autres outils sont rapportés

### Requirement: Chaque test de contrat vérifie la non-fuite
Chaque test qui lit une réponse REST ou MCP SHALL vérifier que la réponse ne contient ni chemin absolu de la machine, ni secret de la fixture, ni type du modèle interne du cœur.

#### Scenario: Secret de la fixture
- **GIVEN** la fixture contient la valeur synthétique `synthetic-unquoted-secret-123456`
- **WHEN** un test de contrat lit une réponse REST ou MCP
- **THEN** aucune réponse testée ne contient cette valeur

#### Scenario: Chemin absolu de la fixture
- **GIVEN** la fixture est écrite sous un répertoire temporaire de la machine
- **WHEN** un test de contrat lit une réponse REST ou MCP
- **THEN** la réponse ne contient pas le chemin absolu de ce répertoire, quelle que soit la forme des séparateurs

#### Scenario: Type du modèle interne
- **WHEN** un test de contrat lit une réponse REST ou MCP
- **THEN** la réponse ne contient aucun type du modèle interne du cœur

### Requirement: Les tests de contrat ne dépendent pas de leur ordre
Les tests de contrat REST et MCP SHALL passer quel que soit leur ordre d'exécution.

#### Scenario: Ordre inversé
- **WHEN** les méthodes de test s'exécutent dans un ordre différent de leur déclaration
- **THEN** elles passent toutes

### Requirement: Un job planifié exécute les tests REST et MCP en ordre aléatoire
Un job CI planifié SHALL exécuter tous les tests des modules REST et MCP avec un ordre aléatoire des classes et des méthodes, SHALL publier dans son journal la graine utilisée, et SHALL échouer si un test échoue.

#### Scenario: Exécution hebdomadaire
- **WHEN** le job planifié s'exécute sur `main`
- **THEN** les tests des modules REST et MCP s'exécutent dans un ordre de classes et de méthodes tiré au hasard, et la graine figure dans le journal du job

#### Scenario: Dépendance d'ordre introduite
- **GIVEN** un test dont le résultat dépend de l'exécution préalable d'un autre test de la même classe
- **WHEN** le job tire un ordre où ce test s'exécute en premier
- **THEN** le job échoue

#### Scenario: Rejeu d'un échec
- **GIVEN** la graine publiée par un job en échec
- **WHEN** le job est relancé manuellement avec cette graine
- **THEN** les tests s'exécutent dans le même ordre
