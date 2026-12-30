# Spec Delta

## ADDED Requirements

### Requirement: Les pages d'entrée signalent qu'elles décrivent la branche main
`README.md`, `docs/user/README.md`, `docs/user/quickstart.md` et `docs/developer/cli.md` SHALL indiquer qu'ils décrivent `main`, qui peut contenir des fonctions non encore publiées, et SHALL renvoyer au dépôt au tag `vX.Y.Z` de la version installée. Un contrat local SHALL échouer si une de ces pages n'a plus cette mention.

#### Scenario: Pages du dépôt
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat trouve la mention dans les quatre pages et se termine avec le code 0

#### Scenario: Mention retirée
- **GIVEN** une copie de `docs/developer/cli.md` sans la mention
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant ce fichier

### Requirement: Chaque version finale a sa section dans les notes de version
`docs/user/notes-de-version.md` SHALL contenir une section au numéro de la version finale déclarée dans `pom.xml`, et signaler comme non publiée toute section d'un numéro supérieur. Un contrat local SHALL échouer quand cette section manque. Une pré-version SHALL utiliser la section de sa version finale, qui peut rester marquée non publiée. Quand `pom.xml` déclare une version finale, sa section MUST NOT porter cette marque.

#### Scenario: Version finale sans notes
- **GIVEN** un `pom.xml` en 0.4.0 et des notes sans section « 0.4.0 »
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la page et la version attendue

#### Scenario: Pré-version
- **GIVEN** un `pom.xml` en 0.4.0-rc.1 et des notes avec une section « 0.4.0 »
- **WHEN** le contrat s'exécute
- **THEN** il se termine avec le code 0

#### Scenario: Version en préparation
- **GIVEN** un `pom.xml` en 0.3.1 et des notes avec une section « 0.4.0 » qui ne dit pas qu'elle n'est pas publiée
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la section

#### Scenario: Marque oubliée sur la version finale
- **GIVEN** un `pom.xml` en 0.4.0 et des notes dont la section « 0.4.0 » est marquée non publiée
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la section 0.4.0
