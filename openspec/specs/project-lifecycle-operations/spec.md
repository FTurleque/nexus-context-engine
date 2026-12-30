# project-lifecycle-operations Specification

## Purpose

Définit les opérations de cycle de vie d'un projet NEXUS (indexer, inspecter, vérifier la fraîcheur, chercher symboles et usages, retirer) et leur parité entre la CLI, REST et MCP, afin qu'un assistant puisse garder un index à jour et qu'aucune capacité ne dépende du canal.
Documentation durable : docs/developer/indexing-pipeline.md#openspec-project-lifecycle-operations

## Requirements

### Requirement: MCP expose l'indexation d'un projet avec le contrat des autres canaux
MCP SHALL exposer un outil qui indexe un projet désigné par son identifiant ou son nom unique, avec l'option de reconstruction complète, et SHALL rendre le même document de rapport d'indexation que la CLI en JSON et que REST. Les bornes et les erreurs SHALL être celles des autres canaux.

#### Scenario: Indexation incrémentale par MCP
- **GIVEN** un projet `READY` dont un fichier a été modifié depuis la dernière indexation
- **WHEN** l'outil d'indexation MCP est appelé pour ce projet sans reconstruction
- **THEN** le résultat porte les mêmes clés que le rapport d'indexation de REST, avec un fichier modifié
- **AND** le projet est `READY` et une recherche trouve le contenu modifié

#### Scenario: Indexation déjà en cours
- **GIVEN** une indexation en cours sur le projet
- **WHEN** l'outil d'indexation MCP est appelé pour ce projet
- **THEN** le résultat est une erreur de code `project_index_busy`
- **AND** l'indexation en cours n'est pas interrompue

#### Scenario: Budget d'indexation concurrente saturé
- **GIVEN** un budget d'indexation concurrente entièrement occupé par d'autres projets
- **WHEN** l'outil d'indexation MCP est appelé
- **THEN** le résultat est une erreur de capacité, sans mise en file d'attente

#### Scenario: Projet inconnu
- **WHEN** l'outil d'indexation MCP est appelé avec un nom qui ne désigne aucun projet
- **THEN** le résultat est une erreur d'argument qui ne contient aucun chemin

#### Scenario: Analyse profonde d'une racine non approuvée
- **GIVEN** un projet `READY` dont la racine ne figure pas dans la liste de confiance JDT LS de l'opérateur
- **WHEN** l'indexation est demandée avec l'analyse Java profonde
- **THEN** elle est refusée par une erreur d'argument qui ne contient aucun chemin absolu
- **AND** le projet reste `READY` et ses recherches répondent

### Requirement: MCP expose les statistiques d'index
MCP SHALL exposer un outil qui rend les statistiques d'index d'un projet `READY`, avec les mêmes clés que `inspect` en CLI JSON et en REST.

#### Scenario: Projet prêt
- **GIVEN** un projet `READY`
- **WHEN** l'outil de statistiques MCP est appelé
- **THEN** le résultat porte les mêmes clés et les mêmes valeurs que la sortie REST des statistiques d'index

#### Scenario: Projet non prêt
- **GIVEN** un projet non indexé
- **WHEN** l'outil de statistiques MCP est appelé
- **THEN** le résultat est une erreur de code `project_not_ready`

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

### Requirement: Les vérifications de fraîcheur simultanées sont bornées
Un processus NEXUS SHALL exécuter au plus deux vérifications de fraîcheur à la fois, et une seule par projet, sans consommer de place d'indexation. Une vérification au-delà de cette borne SHALL être refusée sans attente par l'erreur de capacité d'indexation existante.

#### Scenario: Troisième vérification simultanée
- **GIVEN** deux vérifications de fraîcheur en cours sur deux autres projets
- **WHEN** la fraîcheur d'un troisième projet est vérifiée
- **THEN** la vérification est refusée avec l'erreur de capacité, sans mise en file d'attente
- **AND** elle est acceptée dès qu'une place est rendue

#### Scenario: Seconde vérification du même projet
- **GIVEN** une vérification de fraîcheur en cours sur un projet
- **WHEN** la fraîcheur du même projet est vérifiée par REST ou par MCP
- **THEN** REST répond `503` `indexing_busy` avec `Retry-After`, et MCP rend l'erreur de capacité avec le même message public

### Requirement: La CLI et REST exposent la recherche de symboles et d'usages
La CLI et REST SHALL exposer la recherche de symboles et la recherche d'usages d'un projet `READY`, avec les mêmes paramètres, la même limite par défaut, la même limite maximale et les mêmes clés de sortie que les outils MCP existants.

#### Scenario: Symboles sur les trois canaux
- **GIVEN** un projet de fixture indexé
- **WHEN** la même recherche de symboles est exécutée par la CLI en JSON, par REST et par MCP
- **THEN** les trois sorties portent les mêmes clés et les mêmes symboles, dans le même ordre

#### Scenario: Usages sur les trois canaux
- **GIVEN** le même projet
- **WHEN** la même recherche d'usages est exécutée sans limite par les trois canaux
- **THEN** chaque sortie rend au plus le nombre de relations de la limite par défaut commune, avec les mêmes clés

#### Scenario: Limite au-delà du maximum
- **WHEN** une recherche de symboles est demandée avec une limite supérieure au maximum commun, par la CLI ou par REST
- **THEN** la demande est refusée avec la même erreur d'argument que par MCP

### Requirement: Un projet peut être retiré par la CLI et par REST
La CLI et REST SHALL permettre de retirer un projet : après le retrait, le projet n'apparaît plus dans la liste, n'est plus servi, et ses faits canoniques, ses index dérivés et son workspace JDT LS sont supprimés de `NEXUS_HOME`. Un workspace partagé avec un autre projet de même racine canonique SHALL être conservé. Un répertoire symbolique SHALL faire refuser le retrait avant toute suppression. Le retrait SHALL NOT modifier ni supprimer aucun fichier du dépôt du projet.

#### Scenario: Retrait d'un projet indexé
- **GIVEN** un projet `READY` avec ses index lexical et sémantique
- **WHEN** le projet est retiré
- **THEN** il n'apparaît plus dans la liste des projets, et ses répertoires d'index n'existent plus sous `NEXUS_HOME`
- **AND** aucun fichier sous la racine du dépôt n'est créé, modifié ou supprimé

#### Scenario: Recherche après retrait
- **GIVEN** un projet retiré
- **WHEN** une recherche le désigne par son ancien identifiant
- **THEN** la recherche est refusée avec l'erreur de projet introuvable

#### Scenario: Retrait pendant une indexation
- **GIVEN** une indexation en cours sur le projet
- **WHEN** le retrait est demandé
- **THEN** il est refusé avec l'erreur d'index occupé
- **AND** le projet et ses index sont inchangés

#### Scenario: Retrait répété
- **GIVEN** un projet déjà retiré
- **WHEN** le retrait est demandé de nouveau avec son ancien identifiant
- **THEN** la demande échoue avec l'erreur de projet introuvable

#### Scenario: Autres projets intacts
- **GIVEN** deux projets `READY`
- **WHEN** le premier est retiré
- **THEN** le second reste `READY` et ses résultats de recherche sont inchangés

#### Scenario: Répertoire dérivé symbolique
- **GIVEN** un projet dont un répertoire d'index sous `NEXUS_HOME` est un lien symbolique
- **WHEN** le retrait est demandé
- **THEN** il est refusé, rien n'est supprimé et le message nomme ce répertoire relativement à `NEXUS_HOME`, sans chemin absolu

#### Scenario: Fichier d'index encore ouvert par un autre processus
- **GIVEN** un fichier d'index que le système refuse de supprimer
- **WHEN** le retrait est demandé
- **THEN** le projet est retiré du registre et l'erreur nomme `NEXUS_HOME/indexes/<identifiant>`, jamais le répertoire commun des index

### Requirement: Les divergences entre canaux sont déclarées
Toute opération de cycle de vie exposée par un canal et absente d'un autre SHALL figurer dans la déclaration de divergences de la projection publique. Le retrait d'un projet et l'enregistrement d'un projet SHALL être absents de MCP, et MCP SHALL NOT exposer d'opération absente de la CLI et de REST.

#### Scenario: Liste des outils MCP
- **WHEN** la liste des outils MCP est demandée
- **THEN** elle ne contient aucun outil de retrait ni d'enregistrement de projet

#### Scenario: Divergence non déclarée
- **WHEN** une opération est ajoutée à un seul canal sans être inscrite dans la déclaration de divergences
- **THEN** le test de parité échoue en nommant l'opération

#### Scenario: Aucune opération propre à MCP
- **WHEN** la déclaration des opérations propres à MCP est lue
- **THEN** elle est vide
