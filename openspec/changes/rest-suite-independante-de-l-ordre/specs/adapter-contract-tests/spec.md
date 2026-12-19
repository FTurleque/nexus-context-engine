# Spec Delta

## ADDED Requirements

### Requirement: Un test REST ne laisse aucun état de processus et ne dépend d'aucun état laissé
Chaque test du module REST SHALL restaurer à la fin les propriétés système et l'état statique de processus qu'il modifie, et la suite SHALL passer sans échec sur chaque graine du balayage défini dans le design, quelle que soit la classe exécutée avant, y compris une classe qui ne démarre pas l'application.

#### Scenario: Propriété absente avant le test
- **GIVEN** une propriété système absente avant un test qui la pose plusieurs fois avec des valeurs différentes
- **WHEN** ce test s'achève
- **THEN** la propriété est de nouveau absente
- **AND** la classe de test suivante ne lit aucune valeur posée par ce test

#### Scenario: Classe sans application avant une classe avec application
- **GIVEN** une classe de test qui construit le cœur directement et l'ouvre sur SQLite
- **WHEN** elle s'exécute avant la première classe qui démarre l'application REST
- **THEN** toutes les classes qui démarrent l'application passent

#### Scenario: Balayage de graines
- **GIVEN** chaque graine du balayage défini dans le design, en ordre aléatoire de classes et de méthodes
- **WHEN** la suite complète du module REST s'exécute
- **THEN** aucun test n'échoue pour une cause d'ordre
- **AND** aucun test n'est désactivé et aucune assertion ni aucun seuil de couverture n'est abaissé

#### Scenario: Échec sur une autre graine
- **GIVEN** une graine hors du balayage pour laquelle un test échoue
- **WHEN** le job d'ordre aléatoire s'exécute avec cette graine
- **THEN** le job échoue et son journal publie la graine pour le rejeu

### Requirement: L'ordre aléatoire rejoué à graine égale est identique d'un runner à l'autre
Le job d'ordre aléatoire SHALL fixer l'ordre de découverte des classes avant de les mélanger avec la graine, de sorte que, à graine égale, la suite des classes exécutées ne dépende ni du système de fichiers ni du runner.

#### Scenario: Deux exécutions à graine égale
- **GIVEN** deux exécutions du job avec la même graine, sur deux runners distincts
- **WHEN** on compare les rapports de test de chaque module
- **THEN** les classes y figurent dans la même suite

#### Scenario: Graine publiée
- **WHEN** le job s'exécute
- **THEN** son journal indique la graine utilisée et la commande de rejeu
