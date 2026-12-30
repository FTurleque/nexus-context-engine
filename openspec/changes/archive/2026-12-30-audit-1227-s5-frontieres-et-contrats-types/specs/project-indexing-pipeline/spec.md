# Spec Delta

## ADDED Requirements

### Requirement: Un export MINOS trop gros est un argument invalide
L'import MINOS par la CLI SHALL refuser un export de plus de 134 217 728 octets avec le code de sortie 2 et le message français du cœur, et SHALL reconnaître ce refus par le type de l'erreur, sans lire son texte. Une autre erreur de lecture SHALL garder le code 1.

#### Scenario: Export à la borne
- **GIVEN** un export de 134 217 728 octets sur l'entrée standard
- **WHEN** la CLI le lit
- **THEN** la limite de transport ne le refuse pas

#### Scenario: Export au-delà de la borne
- **GIVEN** un export de 134 217 729 octets sur l'entrée standard
- **WHEN** `nexus minos-import` s'exécute
- **THEN** le code de sortie est 2 et le message cite la limite de transport de 128 Mio
- **AND** l'index du projet est inchangé

#### Scenario: Lecture en échec
- **GIVEN** une entrée standard dont la lecture échoue
- **WHEN** `nexus minos-import` s'exécute
- **THEN** le code de sortie est 1

### Requirement: Le port canonique ne lit pas tous les symboles ni toutes les relations d'un projet
Le port de persistance de l'index SHALL NOT déclarer de lecture de symboles ou de relations sans borne de résultats ni liste de chemins. Un test qui vérifie tout le contenu persisté SHALL le lire par une fixture de test.

#### Scenario: Surface du port
- **WHEN** on liste les méthodes d'`IndexRepository` dont le seul paramètre est l'identifiant du projet
- **THEN** aucune ne rend des symboles ou des relations

#### Scenario: Contenu persisté vérifié par un test
- **GIVEN** un projet indexé par un test
- **WHEN** le test lit tous ses symboles et toutes ses relations par la fixture
- **THEN** il obtient les mêmes lignes, dans le même ordre, qu'avant le retrait
