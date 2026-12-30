# Spec Delta

## ADDED Requirements

### Requirement: Une jonction dont la cible n'existe plus est écartée seule
Le scan SHALL écarter une jonction Windows non ignorée qui ne mène à aucun répertoire (cible absente, boucle, fichier), la compter parmi les entrées écartées et la nommer par le diagnostic `INDEX_ENTRY_UNSAFE`. Les autres fichiers SHALL être indexés et le projet devenir `READY`. Une autre erreur du système SHALL rester un échec.

#### Scenario: Cible supprimée
- **GIVEN** sous Windows, un projet qui contient `real/A.java` et une jonction dont la cible a été supprimée
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, `real/A.java` est indexé et un diagnostic `INDEX_ENTRY_UNSAFE` nomme la jonction

#### Scenario: Jonction en boucle ou vers un fichier
- **GIVEN** sous Windows, une jonction vers elle-même, deux jonctions croisées et une vers un fichier
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` et un diagnostic `INDEX_ENTRY_UNSAFE` nomme chaque jonction
