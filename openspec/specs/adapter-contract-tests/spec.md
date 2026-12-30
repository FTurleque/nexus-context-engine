# adapter-contract-tests Specification

## Purpose
Définit la granularité des tests de contrat des adaptateurs REST et MCP, pour qu'un contrat en échec ne masque pas les autres.
Documentation durable : docs/developer/adapter-coverage-gates.md#openspec-adapter-contract-tests

## Requirements

### Requirement: Un test par endpoint REST
Chaque endpoint REST public de l'adaptateur SHALL avoir une méthode `@Test` distincte dans `NexusResourceTest`, `NexusProjectLifecycleResourceTest`, `NexusRestOutputParityTest` ou `ContextComparisonResourceTest`. Chaque endpoint Quarkus exposé (`/q/health/ready`, `/q/metrics`) SHALL avoir la sienne dans `NexusResourceTest`. La page durable de la capacité SHALL donner le test de chaque endpoint.

#### Scenario: Endpoint en régression
- **WHEN** la réponse de `POST /api/v1/projects/{projectId}/search` ne respecte plus son contrat
- **THEN** seuls les tests de cet endpoint échouent et les tests des autres endpoints s'exécutent et sont rapportés

#### Scenario: Nombre de tests
- **WHEN** on lit les rapports Surefire de ces classes
- **THEN** ils comptent au moins un test par endpoint

#### Scenario: Lecture d'un projet
- **WHEN** la réponse de `GET /api/v1/projects/{projectId}` ne respecte plus son contrat
- **THEN** une méthode de test propre à cet endpoint échoue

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

### Requirement: Un test REST ne laisse aucun état de processus et ne dépend d'aucun état laissé
Chaque test du module REST SHALL restaurer à la fin les propriétés système et l'état statique de processus qu'il modifie, et la suite SHALL passer sans échec sur chaque graine du balayage défini dans le design, quelle que soit la classe exécutée avant, y compris une classe qui ne démarre pas l'application.

#### Scenario: Propriété absente avant le test
- **GIVEN** une propriété système absente avant un test qui la pose plusieurs fois avec des valeurs différentes
- **WHEN** ce test s'achève
- **THEN** la propriété est de nouveau absente
- **AND** la classe de test suivante ne lit aucune valeur posée par ce test

#### Scenario: Classe sans application avant une classe avec application
- **GIVEN** une classe de test qui construit le cœur directement et l'ouvre sur SQLite
- **WHEN** elle s'exécute avant la première classe qui démarre l'application REST
- **THEN** toutes les classes qui démarrent l'application passent

#### Scenario: Balayage de graines
- **GIVEN** chaque graine du balayage défini dans le design, en ordre aléatoire de classes et de méthodes
- **WHEN** la suite complète du module REST s'exécute
- **THEN** aucun test n'échoue pour une cause d'ordre
- **AND** aucun test n'est désactivé et aucune assertion ni aucun seuil de couverture n'est abaissé

#### Scenario: Échec sur une autre graine
- **GIVEN** une graine hors du balayage pour laquelle un test échoue
- **WHEN** le job d'ordre aléatoire s'exécute avec cette graine
- **THEN** le job échoue et son journal publie la graine pour le rejeu

### Requirement: L'ordre aléatoire rejoué à graine égale est identique d'un runner à l'autre
Le job d'ordre aléatoire SHALL fixer l'ordre de découverte des classes avant de les mélanger avec la graine, de sorte que, à graine égale, la suite des classes exécutées ne dépende ni du système de fichiers ni du runner.

#### Scenario: Deux exécutions à graine égale
- **GIVEN** deux exécutions du job avec la même graine, sur deux runners distincts
- **WHEN** on compare les rapports de test de chaque module
- **THEN** les classes y figurent dans la même suite

#### Scenario: Graine publiée
- **WHEN** le job s'exécute
- **THEN** son journal indique la graine utilisée et la commande de rejeu
