# Spec Delta

## ADDED Requirements

### Requirement: La publication exige les bancs de mémoire et de débit de redaction
Le job de publication de `release.yml` SHALL dépendre du banc de pic de heap de l'indexation et du banc de débit de redaction, exécutés sur le commit du tag. Un échec de l'un d'eux SHALL empêcher la publication. Leurs appels SHALL recevoir la seule permission `contents: read` et aucun secret.

#### Scenario: Bancs dans le seuil
- **GIVEN** un tag de version dont tous les contrôles de release réussissent, ces deux bancs compris
- **WHEN** `release.yml` atteint le job de publication
- **THEN** la publication démarre

#### Scenario: Pic de heap au-dessus du seuil
- **GIVEN** un tag de version dont le banc de pic de heap échoue
- **WHEN** `release.yml` s'exécute
- **THEN** le job de publication ne démarre pas et aucun asset n'est publié

#### Scenario: Banc retiré des dépendances
- **GIVEN** une copie de `release.yml` où l'un des deux bancs manque dans les `needs` de la publication
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le banc manquant
