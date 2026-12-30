# test-suite-reliability Specification

## Purpose
Définit les propriétés de fiabilité de la suite de tests : indépendance vis-à-vis de la charge du runner, absence de code de port non exécuté, exécution réelle des tests opt-in.
Documentation durable : docs/developer/reproduce-and-debug.md#openspec-test-suite-reliability

## Requirements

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

### Requirement: Le port IndexRepository ne porte pas de comportement non exécuté
Toute méthode `default` conservée dans `IndexRepository` SHALL être exécutée par au moins un test.

#### Scenario: Couverture du port
- **WHEN** on lit la ligne `IndexRepository` du rapport JaCoCo de `core` après `./mvnw clean install`
- **THEN** aucune ligne n'est manquée

### Requirement: Chaque test opt-in a un lanceur automatisé
Un test de `src/test` désactivé par défaut par une propriété système SHALL être lancé par au moins un workflow GitHub Actions ; sinon il SHALL être retiré de `src/test` et son statut d'outillage de mesure documenté.

#### Scenario: Intégration MINOS réelle
- **WHEN** on recherche `MinosRealIntegrationTest` dans `.github/workflows`
- **THEN** un workflow le lance, ou la classe n'est plus sous `src/test`

#### Scenario: Baselines de mesure
- **WHEN** on recherche `LargeScaleSearchBaselineTest`, `SmallDeltaIndexingBaselineTest`, `RealSemanticRetrievalDiagnosticTest` ou `SemanticSearchBenchmarkTest`
- **THEN** chacun est lancé par un workflow, ou se trouve hors de `src/test` avec son statut décrit dans `docs/developer/ci-and-supply-chain.md`

#### Scenario: Bancs de débit de redaction et de pic de heap
- **WHEN** on recherche `RedactionThroughputBenchmarkTest` et `IndexingHeapPeakBenchmarkTest` dans `.github/workflows`
- **THEN** chacun est nommé dans un argument `-Dtest=` d'un workflow, avec la propriété qui l'active
- **AND** `docs/developer/ci-and-supply-chain.md` nomme le workflow et le job qui le lancent

### Requirement: Le découpage d'un fichier en fenêtres de contexte est exécuté par la suite par défaut
Le choix des termes de la requête, l'ouverture des fenêtres et la fusion des fenêtres voisines d'un fichier au-dessus du seuil plein SHALL être exécutés par au moins un test de la suite par défaut du module `core`. Une régression de l'un de ces trois comportements SHALL faire échouer au moins un test.

#### Scenario: Couverture des trois méthodes
- **WHEN** on lit les lignes de `QueryWindowSelector` dans le `jacoco.xml` de `core` après `./mvnw clean install`
- **THEN** le choix des termes, l'ouverture des fenêtres et leur fusion ont chacun au moins une ligne couverte

#### Scenario: Régression de la fusion
- **GIVEN** une modification du découpage qui ne fusionne plus deux fenêtres contiguës
- **WHEN** la suite par défaut du core s'exécute
- **THEN** au moins un test échoue
