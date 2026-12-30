# Spec Delta

## ADDED Requirements

### Requirement: Un index sémantique incompatible est journalisé une fois par génération
Quand une recherche ignore l'index sémantique d'un projet parce qu'il est absent ou incompatible, NEXUS SHALL écrire un avertissement qui porte un code stable, l'identifiant du projet et l'action à mener. Dans un même processus, cet avertissement SHALL être écrit une seule fois par projet et par génération d'index, et SHALL NOT contenir de chemin local ni le texte de la requête.

#### Scenario: Recherches répétées
- **GIVEN** un projet `READY` dont l'index sémantique est incompatible
- **WHEN** deux recherches sont exécutées dans le même processus
- **THEN** le journal contient un seul avertissement pour ce projet

#### Scenario: Nouvelle génération toujours incompatible
- **GIVEN** le même projet, modifié puis réindexé sans la recherche sémantique par un autre processus
- **WHEN** une nouvelle recherche est exécutée
- **THEN** le journal contient un second avertissement

#### Scenario: Deux projets
- **GIVEN** deux projets dont l'index sémantique est incompatible
- **WHEN** une recherche fédérée porte sur les deux
- **THEN** le journal contient un avertissement par projet
