# Spec Delta

## MODIFIED Requirements

### Requirement: Les méthodes du cœur restent sous 80 lignes hors baseline décroissante
Le test d'architecture SHALL mesurer chaque méthode et constructeur du code de production du cœur, de sa déclaration à son accolade fermante incluse. SHALL faire échouer le test : une méthode de 80 lignes ou plus absente de la baseline versionnée ; une entrée qui n'atteint plus 80 lignes ou n'existe plus ; une entrée dont la longueur mesurée diffère de la longueur enregistrée ; une baseline de plus de trois entrées. Le seuil de 80 vient du sprint 7 de l'audit du 16/11/2026.

#### Scenario: Nouvelle méthode longue
- **GIVEN** une méthode du code de production du cœur absente de la baseline
- **WHEN** une modification la porte à 80 lignes ou plus
- **THEN** le test d'architecture échoue et nomme la classe, la méthode, sa ligne de déclaration et sa longueur
- **AND** la baseline versionnée n'est pas modifiée par le test

#### Scenario: Méthode découpée sans mise à jour de la baseline
- **GIVEN** une méthode listée dans la baseline
- **WHEN** une modification la ramène sous 80 lignes, la renomme ou la supprime sans retirer l'entrée
- **THEN** le test d'architecture échoue et demande de retirer l'entrée

#### Scenario: Méthodes visées par le sprint 7
- **WHEN** le test d'architecture s'exécute sur le code de production du cœur
- **THEN** `LocalGitContextSourceProvider.discover`, `SemanticHybridContextRanker.rank` et `ScipSnapshotMapper.importDocument` mesurent moins de 80 lignes
- **AND** aucune des trois ne figure dans la baseline

#### Scenario: Corps d'un record
- **GIVEN** une déclaration de record de plus de 80 lignes dont chaque méthode mesure moins de 80 lignes
- **WHEN** le test d'architecture s'exécute
- **THEN** il ne signale pas ce record

#### Scenario: Méthode de la baseline à sa longueur enregistrée
- **GIVEN** une méthode enregistrée à `N` lignes et mesurée à `N` lignes
- **WHEN** le test d'architecture s'exécute
- **THEN** il ne signale pas cette méthode

#### Scenario: Méthode de la baseline qui grossit
- **GIVEN** une méthode enregistrée à `N` lignes et mesurée à `N + 1` lignes
- **WHEN** le test d'architecture s'exécute
- **THEN** il échoue et donne la méthode, `N` et `N + 1`

#### Scenario: Méthode de la baseline qui raccourcit
- **GIVEN** une méthode enregistrée à `N` lignes, mesurée à `N - 1` lignes et encore à 80 lignes ou plus
- **WHEN** le test d'architecture s'exécute
- **THEN** il échoue et demande d'enregistrer `N - 1`

#### Scenario: Scan sorti de la baseline
- **WHEN** le test d'architecture s'exécute sur le code de production du cœur
- **THEN** aucune méthode de `ProjectScanner` n'atteint 80 lignes ni ne figure dans la baseline, qui compte trois entrées au plus
