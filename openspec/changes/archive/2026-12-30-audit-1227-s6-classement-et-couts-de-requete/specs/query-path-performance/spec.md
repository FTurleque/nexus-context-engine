# Spec Delta

## ADDED Requirements

### Requirement: Le coût de la redaction d'un contexte est mesuré
Un benchmark SHALL construire des contextes réels sur un corpus fixe et SHALL rapporter, pour chaque requête, la durée totale, la durée de matérialisation et la part passée à rediger. Il SHALL distinguer un premier contexte et le même contexte demandé une seconde fois dans le même processus. La redaction, rejouée une fois après les deux passages, SHALL leur être commune.

#### Scenario: Rapport du benchmark
- **GIVEN** le corpus et les requêtes fixes du benchmark
- **WHEN** il s'exécute
- **THEN** le rapport donne pour chaque requête les trois durées, le nombre de fichiers et le nombre d'octets redigés, au premier puis au second passage

#### Scenario: Contenu servi inchangé par la mesure
- **WHEN** un contexte est construit avec et sans la mesure active
- **THEN** les deux contextes ont les mêmes éléments, dans le même ordre
