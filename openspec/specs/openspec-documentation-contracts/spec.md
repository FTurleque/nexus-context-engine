# openspec-documentation-contracts Specification

## Purpose
Définit les contrôles statiques que la documentation OpenSpec du dépôt subit à chaque build, pour que les liens qui relient un changement, actif ou archivé, à ses pages durables restent valides.
Documentation durable : docs/developer/openspec.md#openspec-openspec-documentation-contracts

## Requirements

### Requirement: Les liens relatifs des changements archivés sont contrôlés
Le contrat OpenSpec SHALL vérifier que chaque lien relatif des fichiers Markdown de `openspec/changes/`, archives comprises, désigne un fichier existant et, pour une ancre, un titre existant de ce fichier.

#### Scenario: Lien d'archive cassé
- **GIVEN** un `design.md` archivé qui pointe vers `../../../docs/developer/git-context.md`
- **WHEN** `bash scripts/release/test-openspec-doc-contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le fichier et le lien
- **AND** la commande se termine avec un code non nul

#### Scenario: Ancre inexistante
- **GIVEN** un lien d'archive vers `docs/developer/secret-redaction.md#section-absente`
- **WHEN** le contrat s'exécute
- **THEN** le contrat échoue en signalant l'ancre introuvable

#### Scenario: Archives conformes
- **WHEN** tous les liens relatifs des changements actifs et archivés résolvent
- **THEN** le contrat passe

### Requirement: Les liens relatifs de la documentation du dépôt sont contrôlés
Le contrat OpenSpec SHALL vérifier que chaque lien relatif de `docs/**/*.md`, `README.md` et `SECURITY.md` désigne un fichier existant et, pour une ancre de titre, un titre existant. Un lien écrit dans du code SHALL être ignoré. Pour une ancre de ligne `#L<n>`, seule l'existence du fichier SHALL être vérifiée.

#### Scenario: Lien d'ADR cassé
- **GIVEN** un ADR qui pointe vers un fichier déplacé dans `docs/project/history/adr/`
- **WHEN** `bash scripts/release/test-openspec-doc-contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant l'ADR et le lien

#### Scenario: Ancre de titre inexistante
- **GIVEN** une page de `docs/` qui pointe vers `secret-redaction.md#section-absente`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en signalant l'ancre introuvable

#### Scenario: Exemple de lien dans du code
- **GIVEN** un gabarit qui montre un lien fictif dans un bloc de code
- **WHEN** le contrat s'exécute
- **THEN** il ignore ce lien

#### Scenario: Ancre de ligne d'un relevé daté
- **GIVEN** un relevé archivé qui pointe vers `docs/developer/README.md#L17`
- **WHEN** le contrat s'exécute
- **THEN** il passe si le fichier existe
