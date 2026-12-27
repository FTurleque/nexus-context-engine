# Spec Delta

## ADDED Requirements

### Requirement: Une indexation incrémentale ne vectorise que les fichiers modifiés ou ajoutés
Quand l'index sémantique décrit l'état canonique précédent avec la configuration courante, une indexation incrémentale SHALL envoyer au fournisseur d'embeddings les seuls segments des fichiers modifiés ou ajoutés, SHALL retirer ceux des fichiers supprimés, et la recherche sémantique SHALL être servie dès la fin de cette indexation.

#### Scenario: Un fichier modifié parmi N
- **GIVEN** un projet `READY` de N fichiers d'un segment chacun, indexé avec la recherche sémantique
- **WHEN** un fichier est modifié, toujours en un segment, puis le projet réindexé
- **THEN** le fournisseur reçoit exactement 1 segment
- **AND** la recherche sémantique retrouve le nouveau contenu et ne retrouve plus l'ancien

#### Scenario: Un fichier ajouté parmi N
- **GIVEN** le même projet
- **WHEN** un fichier d'un segment est ajouté, puis le projet réindexé
- **THEN** le fournisseur reçoit exactement 1 segment
- **AND** la recherche sémantique retrouve ce fichier et les N autres

#### Scenario: Un fichier supprimé parmi N
- **GIVEN** le même projet
- **WHEN** un fichier est supprimé, puis le projet réindexé
- **THEN** le fournisseur ne reçoit aucun segment
- **AND** la recherche sémantique ne rend plus ce fichier et rend encore les autres

#### Scenario: Seul un fichier d'instructions change
- **GIVEN** le même projet, avec un `AGENTS.md` qui n'entre pas dans l'index sémantique
- **WHEN** `AGENTS.md` est modifié, puis le projet réindexé
- **THEN** le fournisseur ne reçoit aucun segment
- **AND** la recherche sémantique reste servie

#### Scenario: Aucun changement
- **GIVEN** le même projet
- **WHEN** il est réindexé sans modification
- **THEN** le fournisseur ne reçoit aucun segment

### Requirement: Un index sémantique qui ne décrit pas l'état canonique précédent est reconstruit
Si l'index sémantique est absent, s'il décrit un autre état canonique que le dernier publié, ou s'il a été produit par un autre fournisseur, modèle ou profil, l'indexation suivante SHALL revectoriser tous les fichiers éligibles, même non modifiés, sans option de reconstruction.

#### Scenario: Sémantique désactivée entre deux indexations
- **GIVEN** un projet indexé avec la recherche sémantique, puis modifié et réindexé sans elle
- **WHEN** la recherche sémantique est réactivée et le projet réindexé sans autre modification
- **THEN** tous les fichiers éligibles sont vectorisés

#### Scenario: Modèle ou profil changé
- **GIVEN** un projet indexé avec un modèle et un profil de contenu
- **WHEN** le modèle, la dimension ou la borne de segments change, puis le projet est réindexé
- **THEN** tous les fichiers éligibles sont vectorisés, même si aucun fichier n'a changé

#### Scenario: Publication interrompue entre les deux index
- **GIVEN** une indexation arrêtée après l'écriture de l'index sémantique et avant la publication canonique
- **WHEN** le projet est réindexé
- **THEN** tous les fichiers éligibles sont vectorisés et le projet redevient `READY`

#### Scenario: Index sémantique supprimé
- **GIVEN** un projet `READY` dont le répertoire d'index sémantique a été supprimé
- **WHEN** un seul fichier est modifié, puis le projet réindexé
- **THEN** tous les fichiers éligibles sont vectorisés

### Requirement: Une recherche privée du signal sémantique le dit dans son explication
Quand la recherche sémantique est activée mais ne peut pas servir un projet, chaque résultat rendu avec `explain=true` SHALL porter une raison qui dit que le signal sémantique est absent et pourquoi : index absent ou incompatible, index illisible, ou fournisseur indisponible. Sans `explain`, ou quand le signal est disponible, les résultats SHALL NOT porter cette raison.

#### Scenario: Index sémantique incompatible
- **GIVEN** un projet `READY` dont l'index sémantique a été produit avec un autre modèle
- **WHEN** une recherche qui a des résultats lexicaux est exécutée avec `explain=true`
- **THEN** chaque résultat porte une raison qui indique un index sémantique absent ou incompatible et conseille de réindexer

#### Scenario: Fournisseur indisponible
- **GIVEN** un projet dont l'index sémantique est compatible et un fournisseur d'embeddings arrêté
- **WHEN** la même recherche est exécutée avec `explain=true`
- **THEN** chaque résultat porte une raison qui indique le fournisseur indisponible

#### Scenario: Signal disponible
- **GIVEN** un index sémantique compatible et un fournisseur qui répond
- **WHEN** la même recherche est exécutée avec `explain=true`
- **THEN** aucun résultat ne porte une raison de signal absent

#### Scenario: Sans explication
- **GIVEN** un index sémantique incompatible
- **WHEN** la recherche est exécutée sans `explain`
- **THEN** les résultats sont les mêmes, dans le même ordre, sans aucune raison
