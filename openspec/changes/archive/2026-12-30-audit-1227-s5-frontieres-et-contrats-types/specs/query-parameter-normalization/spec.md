# Spec Delta

## ADDED Requirements

### Requirement: Une requête trop longue est reconnue par le type de l'erreur
Le cœur SHALL refuser une requête de plus de 16 384 octets UTF-8 par une erreur d'argument invalide d'un type dédié. REST SHALL rendre 400 `bad_request` avec le message de ce type sans analyser son texte, et SHALL garder le message générique pour toute autre erreur d'argument.

#### Scenario: Requête à la borne
- **GIVEN** une requête de 16 384 octets UTF-8
- **WHEN** une recherche REST la reçoit
- **THEN** elle est acceptée

#### Scenario: Requête au-delà de la borne
- **GIVEN** une requête de 16 385 octets UTF-8
- **WHEN** une recherche REST la reçoit
- **THEN** la réponse est 400 `bad_request` et donne la limite et la taille mesurée
- **AND** le corps est identique, octet pour octet, à celui d'avant le typage

#### Scenario: Message imité
- **GIVEN** une erreur d'argument ordinaire dont le texte reprend celui de la limite de requête
- **WHEN** REST la convertit
- **THEN** la réponse porte le message générique « Requête invalide »
