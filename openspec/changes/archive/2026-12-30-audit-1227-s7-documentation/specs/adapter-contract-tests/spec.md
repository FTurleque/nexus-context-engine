## MODIFIED Requirements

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
