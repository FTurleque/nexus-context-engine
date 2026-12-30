# Spec Delta

## ADDED Requirements

### Requirement: Une entrée non régulière est refusée sans attente
La lecture d'un fichier de projet SHALL échouer par une `IOException` avant l'ouverture quand l'entrée n'est pas un fichier ordinaire, y compris un tube nommé, sans attendre un écrivain.

#### Scenario: Tube nommé sans écrivain
- **GIVEN** un système POSIX et un tube nommé qu'aucun processus n'écrit
- **WHEN** ce tube est lu comme un fichier de projet
- **THEN** la lecture échoue par une `IOException` sans rester bloquée
