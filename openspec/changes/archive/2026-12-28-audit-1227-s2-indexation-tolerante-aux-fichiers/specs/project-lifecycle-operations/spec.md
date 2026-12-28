# Spec Delta

## MODIFIED Requirements

### Requirement: La fraîcheur d'un index se vérifie à la demande sans écriture
Les trois canaux SHALL exposer une vérification de fraîcheur d'un projet `READY` qui rend si l'index est périmé, les nombres de fichiers ajoutés, modifiés et supprimés et la date de dernière indexation. Un fichier SHALL être modifié selon la règle de l'indexation incrémentale : contenu, langage ou catégorie différent. Un fichier indexé devenu illisible SHALL compter comme supprimé. La vérification SHALL NOT modifier l'index ni l'état du projet.

#### Scenario: Index à jour
- **GIVEN** un projet `READY` dont aucun fichier n'a changé depuis l'indexation
- **WHEN** la fraîcheur est vérifiée
- **THEN** le résultat indique un index à jour, avec 0 ajouté, 0 modifié et 0 supprimé

#### Scenario: Fichiers modifiés depuis l'indexation
- **GIVEN** un projet `READY` où, depuis l'indexation, un fichier a été créé, un autre modifié et un troisième supprimé
- **WHEN** la fraîcheur est vérifiée
- **THEN** le résultat indique un index périmé, avec 1 ajouté, 1 modifié et 1 supprimé
- **AND** le projet reste `READY`, sa génération d'index et sa date de dernière indexation sont inchangées

#### Scenario: Même résultat sur les trois canaux
- **GIVEN** le projet précédent
- **WHEN** la fraîcheur est vérifiée par la CLI en JSON, par REST et par MCP
- **THEN** les trois sorties portent les mêmes clés et les mêmes nombres

#### Scenario: Projet non prêt
- **GIVEN** un projet en cours d'indexation ou en échec
- **WHEN** la fraîcheur est vérifiée
- **THEN** la vérification est refusée avec l'erreur de projet non prêt

#### Scenario: Corpus au-delà des bornes de scan
- **GIVEN** un projet dont l'arbre courant dépasse la borne d'entrées du scan
- **WHEN** la fraîcheur est vérifiée
- **THEN** la vérification échoue avec le message de corpus trop volumineux du scan
- **AND** l'index n'est pas modifié

#### Scenario: Langage ou catégorie seul différent
- **GIVEN** un projet `READY` où le contenu de deux fichiers est inchangé, mais où l'index porte un autre langage pour l'un et une autre catégorie pour l'autre
- **WHEN** la fraîcheur est vérifiée, puis le projet indexé en incrémental
- **THEN** la vérification compte 2 fichiers modifiés et l'indexation en met 2 à jour

#### Scenario: Fichier indexé devenu illisible
- **GIVEN** un projet `READY` dont un fichier indexé est devenu illisible
- **WHEN** la fraîcheur est vérifiée, puis de nouveau après une indexation
- **THEN** la première vérification réussit et compte 1 fichier supprimé
- **AND** la seconde indique un index à jour
