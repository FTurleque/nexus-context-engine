# Spec Delta

## MODIFIED Requirements

### Requirement: La suite par défaut n'impose pas de durée murale serrée
Un test de la suite par défaut SHALL NOT comparer une durée mesurée à un seuil absolu inférieur à la durée de l'opération attendue (délai d'un worker, timeout configuré), ni comparer entre elles deux durées mesurées ; un garde-fou contre un blocage infini SHALL laisser une marge d'au moins cinq fois la durée nominale.

#### Scenario: Worker récalcitrant
- **GIVEN** un worker qui ignore l'interruption
- **WHEN** `ExternalTaskRunnerTest` vérifie que l'appelant n'attend pas ce worker
- **THEN** l'assertion porte sur l'état de la tâche ou sur une borne égale au délai du worker, non sur un seuil absolu inférieur

#### Scenario: Runner chargé
- **GIVEN** un runner Windows chargé
- **WHEN** la suite s'exécute
- **THEN** aucun des tests `ExternalTaskRunnerTest`, `ProjectIndexingServiceTimeoutTest`, `SqliteWriteContentionIntegrationTest`, `JdtLanguageServerCodeIntelligenceProviderTest` et `SensitiveContentRedactorTest` n'échoue pour la seule durée observée

#### Scenario: Coût de la redaction dans le build par défaut
- **GIVEN** un motif hostile répété dans un contenu long
- **WHEN** `ConfigurationSecretRedactionTest` le masque
- **THEN** le test vérifie le résultat sous un délai préemptif large
- **AND** il ne compare pas les durées de deux tailles
