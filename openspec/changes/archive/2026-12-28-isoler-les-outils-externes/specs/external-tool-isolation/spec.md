# Spec Delta

## Purpose

Décrit ce que voit l'utilisateur quand un outil externe d'analyse de code, exécuté hors du processus NEXUS, se bloque, plante ou épuise sa mémoire. Les délais et la limite de tâches simultanées sont couverts ailleurs.
Documentation durable : docs/developer/code-intelligence.md

## ADDED Requirements

### Requirement: Un outil externe bloqué est réellement arrêté
Quand un outil externe isolé dépasse son délai, NEXUS SHALL arrêter cet outil et les processus qu'il a lancés, même s'il ignore la demande d'arrêt. Une nouvelle indexation avec le même outil SHALL être possible sans redémarrer NEXUS.

#### Scenario: Outil qui ignore la demande d'arrêt
- **GIVEN** un outil isolé qui ne répond plus et ignore la demande d'arrêt
- **WHEN** son délai est dépassé pendant une indexation
- **THEN** l'indexation échoue avec un message qui nomme l'outil et le délai
- **AND** aucun processus de cet outil ne reste actif

#### Scenario: Nouvelle tentative
- **GIVEN** la situation précédente et un outil redevenu normal
- **WHEN** le projet est réindexé dans le même processus NEXUS
- **THEN** l'indexation réussit et le projet est `READY`

### Requirement: La panne d'un outil externe ne touche pas NEXUS
Quand un outil externe isolé plante ou épuise sa mémoire, NEXUS SHALL continuer à servir les autres projets et SHALL donner au projet concerné un état d'échec explicite, jamais un état `INDEXING` durable.

#### Scenario: Plantage pendant l'indexation
- **GIVEN** un serveur NEXUS avec un projet `READY` et un second projet en cours d'indexation avec un outil isolé
- **WHEN** cet outil s'arrête brutalement
- **THEN** le second projet est `FAILED` avec un message qui nomme l'outil
- **AND** une recherche sur le premier projet répond normalement

#### Scenario: Mémoire épuisée
- **GIVEN** la même situation
- **WHEN** l'outil dépasse la mémoire qui lui est accordée
- **THEN** seul l'outil s'arrête, le second projet est `FAILED` et le premier reste servi

### Requirement: La sortie d'un outil externe isolé est bornée
NEXUS SHALL refuser la réponse d'un outil externe isolé qui dépasse les bornes de message ou de snapshot en vigueur, avant de la charger entièrement en mémoire, et SHALL NOT enregistrer de résultat partiel.

#### Scenario: Réponse à la borne
- **GIVEN** un outil isolé qui rend un message dont la taille est exactement la borne
- **WHEN** NEXUS le lit
- **THEN** le message est accepté

#### Scenario: Réponse au-delà de la borne
- **GIVEN** un outil isolé qui rend un message d'un octet de plus que la borne
- **WHEN** NEXUS le lit
- **THEN** l'indexation échoue avec un message qui nomme la borne
- **AND** les données précédentes de cet outil ne sont pas remplacées par un résultat partiel
