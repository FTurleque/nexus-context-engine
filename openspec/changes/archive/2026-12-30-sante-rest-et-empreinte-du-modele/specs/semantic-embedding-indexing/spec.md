# Spec Delta

## ADDED Requirements

### Requirement: L'index sémantique identifie le modèle par son empreinte
Quand le fournisseur d'embeddings publie une empreinte du modèle, la provenance de l'index SHALL la porter. Un index dont l'empreinte diffère de celle servie SHALL être incompatible : la recherche n'en tire aucun candidat et l'indexation suivante revectorise tous les fichiers éligibles. Un fournisseur sans liste des modèles (404, 405, 501) SHALL garder l'identité par le nom.

#### Scenario: Modèle remplacé sous le même nom
- **GIVEN** un projet indexé avec un modèle, puis ce modèle remplacé sous le même nom et la même dimension
- **WHEN** le projet est réindexé sans option de reconstruction
- **THEN** tous les fichiers éligibles sont vectorisés
- **AND** avant cette indexation, la recherche ne tire aucun candidat de l'ancien index

#### Scenario: Index sans empreinte
- **GIVEN** un index écrit sans empreinte et un fournisseur qui en publie une
- **WHEN** le projet est réindexé
- **THEN** tous les fichiers éligibles sont vectorisés une fois

#### Scenario: Serveur sans liste des modèles
- **GIVEN** un serveur Ollama qui répond 404, 405 ou 501 à `/api/tags`
- **WHEN** l'empreinte est demandée
- **THEN** aucune empreinte n'est donnée et aucune erreur n'est levée

### Requirement: Aucun vecteur n'est écrit sans modèle vérifié
Une indexation qui vectorise SHALL lire l'empreinte servie avant le premier vecteur et avant la publication, et SHALL échouer sans publier si elle ne peut pas la lire ou si elle diffère de celle de l'index écrit. Une indexation incrémentale qui ne vectorise rien SHALL garder l'empreinte de l'index.

#### Scenario: Première lecture en échec après un remplacement
- **GIVEN** un index d'un modèle remplacé, un fichier modifié et une première lecture de l'empreinte en échec
- **WHEN** le projet est réindexé
- **THEN** le fournisseur ne reçoit aucun segment, le projet est `FAILED` et l'empreinte de l'index ne change pas

#### Scenario: Suppression seule
- **GIVEN** le même remplacement et un fichier supprimé
- **WHEN** le projet est réindexé
- **THEN** l'index garde son ancienne empreinte et la recherche le dit incompatible

#### Scenario: Modèle remplacé pendant l'indexation
- **GIVEN** un modèle remplacé après le premier vecteur
- **WHEN** l'indexation se termine
- **THEN** elle échoue et rien n'est publié

## MODIFIED Requirements

### Requirement: Une erreur de contrat du fournisseur n'est pas reprise
Pendant l'indexation, une erreur de protocole ou de contrat du fournisseur d'embeddings, sur un appel d'embeddings (statut HTTP 4xx autre que 429, réponse illisible, nombre de vecteurs ou dimension incorrects, valeur non finie) SHALL NOT être reprise : l'indexation SHALL échouer au premier appel et laisser le projet `FAILED`.

#### Scenario: Dimension incorrecte
- **GIVEN** un fournisseur d'embeddings qui renvoie des vecteurs d'une dimension différente de celle de l'index
- **WHEN** le projet est indexé avec recherche sémantique active
- **THEN** l'indexation échoue par une erreur de contrat et le projet est `FAILED`
- **AND** le fournisseur n'a reçu qu'un appel et aucun index dérivé n'est committé

#### Scenario: HTTP 400
- **GIVEN** un fournisseur Ollama qui répond HTTP 400
- **WHEN** le projet est indexé avec recherche sémantique active
- **THEN** l'indexation échoue sans reprise et le projet est `FAILED`

### Requirement: Une recherche privée du signal sémantique le dit dans son explication
Quand la recherche sémantique est activée mais ne peut pas servir un projet, chaque résultat rendu avec `explain=true` SHALL porter une raison qui dit que le signal sémantique est absent et pourquoi : index absent ou incompatible, index illisible, fournisseur indisponible, ou liste des modèles inexploitable. Sans `explain`, ou quand le signal est disponible, les résultats SHALL NOT porter cette raison.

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

#### Scenario: Liste des modèles inexploitable
- **GIVEN** un index sémantique compatible et un fournisseur dont la liste des modèles ne peut pas être lue
- **WHEN** la même recherche est exécutée avec `explain=true`
- **THEN** la recherche réussit et chaque résultat porte une raison qui indique une liste des modèles inexploitable

#### Scenario: Index inutilisable
- **GIVEN** un projet dont l'index sémantique est absent
- **WHEN** une recherche est exécutée
- **THEN** la liste des modèles n'est pas demandée au fournisseur
