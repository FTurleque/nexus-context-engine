# semantic-embedding-indexing Specification

## Purpose
Définit comment l'indexation sémantique prépare chaque document et appelle le fournisseur d'embeddings : extrait borné, reprise bornée d'une indisponibilité transitoire, erreur de contrat bloquante et délai par défaut du fournisseur Ollama. Définit aussi quels fichiers une indexation incrémentale vectorise, quand l'index est reconstruit et comment une recherche signale que le signal sémantique manque.
Documentation durable : docs/developer/semantic-search.md#openspec-semantic-embedding-indexing

## Requirements

### Requirement: L'extrait sémantique ne normalise qu'un préfixe borné
L'extrait d'un document vectorisé SHALL être identique au préfixe de 320 caractères, sans paire de substitution coupée, du contenu redigé dont chaque suite de blancs est remplacée par une espace puis rogné. Son calcul SHALL NOT allouer de chaîne de la taille du contenu, et SHALL s'arrêter dès que les caractères lus suffisent à fixer l'extrait.

#### Scenario: Équivalence de sortie
- **GIVEN** des contenus redigés avec blancs en tête, suites de tabulations, CR, LF et espaces, caractères de contrôle en tête et en fin, caractère hors BMP à cheval sur la 320e position, contenu plus court que 320 caractères
- **WHEN** l'extrait de chacun est calculé
- **THEN** il est identique à celui de la normalisation du contenu entier suivie de la troncature à 320 caractères

#### Scenario: Contenu vide ou blanc
- **GIVEN** un document dont le contenu redigé ne contient que des blancs
- **WHEN** son extrait est calculé
- **THEN** l'extrait est le chemin relatif du document

#### Scenario: Gros document
- **GIVEN** un contenu redigé de 8 Mio dont les 1 000 premiers caractères ne sont pas blancs
- **WHEN** son extrait est calculé
- **THEN** l'extrait est identique à celui de la normalisation du contenu entier
- **AND** le calcul n'a pas lu le contenu au-delà de ses 1 000 premiers caractères

### Requirement: Une indisponibilité transitoire du fournisseur est reprise un nombre borné de fois
Pendant l'indexation, quand l'appel d'embedding d'un lot échoue par indisponibilité transitoire du fournisseur (HTTP 429 ou 5xx, connexion impossible), l'appel SHALL être repris après une attente croissante et plafonnée, au plus un nombre fixe de fois. Si une reprise réussit, l'indexation SHALL se poursuivre comme sans échec.

#### Scenario: 503 puis 200
- **GIVEN** un projet et un fournisseur d'embeddings dont le premier appel d'un lot répond HTTP 503 et le suivant HTTP 200 avec des vecteurs valides
- **WHEN** le projet est indexé avec recherche sémantique active
- **THEN** l'indexation réussit et le projet est `READY`
- **AND** les index lexical, structurel et sémantique sont publiés, et le fournisseur a reçu deux appels pour ce lot

#### Scenario: Indisponibilité persistante
- **GIVEN** un fournisseur d'embeddings qui répond HTTP 503 à chaque appel
- **WHEN** le projet est indexé avec recherche sémantique active
- **THEN** l'indexation échoue par l'indisponibilité du fournisseur après le nombre maximal de reprises, et le projet est `FAILED`
- **AND** aucun index dérivé n'est committé et la génération canonique est inchangée

#### Scenario: Délai dépassé
- **GIVEN** un fournisseur d'embeddings qui ne répond pas dans le délai configuré
- **WHEN** le projet est indexé avec recherche sémantique active
- **THEN** l'appel n'est pas repris : le fournisseur n'a reçu qu'un appel et le projet est `FAILED`
- **AND** la recherche traite toujours ce délai dépassé comme une indisponibilité du fournisseur

#### Scenario: Interruption pendant l'attente
- **GIVEN** un fournisseur d'embeddings qui répond HTTP 503, et le fil d'indexation interrompu pendant l'attente avant une reprise
- **WHEN** l'interruption survient
- **THEN** l'indexation s'arrête sans nouvel appel au fournisseur, le projet est `FAILED` et le fil reste marqué interrompu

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

### Requirement: Le délai Ollama par défaut est celui de la qualification réelle
Sans `NEXUS_OLLAMA_TIMEOUT_SECONDS`, le fournisseur Ollama SHALL appliquer un délai de 120 secondes par appel, valeur que retient la qualification sémantique réelle sur CPU, et la documentation de la recherche sémantique SHALL énoncer cette même valeur par défaut.

#### Scenario: Variable absente
- **WHEN** la recherche sémantique Ollama est activée sans `NEXUS_OLLAMA_TIMEOUT_SECONDS`
- **THEN** le fournisseur construit applique un délai de 120 secondes

#### Scenario: Variable fournie
- **WHEN** la recherche sémantique Ollama est activée avec `NEXUS_OLLAMA_TIMEOUT_SECONDS=30`
- **THEN** le fournisseur construit applique un délai de 30 secondes

#### Scenario: Valeur documentée divergente
- **GIVEN** une copie de travail où la valeur par défaut de `NEXUS_OLLAMA_TIMEOUT_SECONDS` dans `docs/developer/semantic-search.md` diffère de celle du code
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue

### Requirement: Un document plus long que la fenêtre d'embedding est découpé en segments
Un document dont le texte d'embedding dépasserait la fenêtre d'embedding SHALL être découpé en segments dont chacun tient dans la fenêtre, de sorte que chaque caractère du contenu appartienne à exactement un segment. Un document qui tient dans la fenêtre SHALL donner un seul segment qui couvre toutes ses lignes.

#### Scenario: Document court
- **GIVEN** une fenêtre d'embedding de `W` caractères et un document dont le texte d'embedding fait `W` caractères ou moins
- **WHEN** le document est préparé pour l'indexation sémantique
- **THEN** un seul segment est produit, de la ligne 1 à la dernière

#### Scenario: Document long
- **GIVEN** la même fenêtre et un document de 3 000 lignes dont le contenu fait environ trois fois `W`
- **WHEN** le document est préparé
- **THEN** plusieurs segments sont produits, chacun de `W` caractères au plus
- **AND** les plages de lignes des segments se suivent sans trou ni recouvrement, de la ligne 1 à la ligne 3 000

#### Scenario: Contenu en fin de fichier retrouvé
- **GIVEN** un document long dont seule la dernière fonction traite de la rotation des jetons, indexé avec un fournisseur d'embeddings de test
- **WHEN** une recherche sémantique porte sur ce sujet
- **THEN** le document figure dans les résultats sémantiques, avec la plage de lignes du segment qui contient cette fonction

### Requirement: Les frontières des segments suivent la structure du document
Les segments SHALL commencer sur une ligne de début de symbole quand le document a des symboles, sur une ligne de titre quand le document est en Markdown, et à défaut sur une limite de ligne. Une unité de structure qui dépasse seule la fenêtre SHALL être coupée à des limites de ligne, et une ligne qui dépasse seule la fenêtre SHALL être coupée à la taille de la fenêtre.

#### Scenario: Fichier à symboles
- **GIVEN** un document long qui définit dix fonctions de taille voisine
- **WHEN** il est découpé
- **THEN** chaque segment après le premier commence sur la première ligne d'une fonction

#### Scenario: Markdown
- **GIVEN** un document Markdown long structuré par des titres
- **WHEN** il est découpé
- **THEN** chaque segment après le premier commence sur une ligne de titre

#### Scenario: Fonction plus longue que la fenêtre
- **GIVEN** un document dont une seule fonction dépasse la fenêtre
- **WHEN** il est découpé
- **THEN** cette fonction est répartie sur plusieurs segments coupés à des limites de ligne, et aucune de ses lignes n'est perdue

#### Scenario: Ligne plus longue que la fenêtre
- **GIVEN** un document dont une ligne dépasse seule la fenêtre
- **WHEN** il est découpé
- **THEN** cette ligne est répartie sur plusieurs segments qui portent tous son numéro de ligne, sans couper un caractère hors du plan multilingue de base

### Requirement: Un fichier figure au plus une fois dans les résultats sémantiques
La recherche sémantique SHALL rendre au plus un résultat par fichier, celui de son segment le mieux noté, accompagné de la plage de lignes de ce segment.

#### Scenario: Deux segments du même fichier parmi les plus proches
- **GIVEN** un fichier dont deux segments sont parmi les plus proches de la requête
- **WHEN** la recherche sémantique s'exécute
- **THEN** le fichier figure une seule fois dans les résultats, avec la note et la plage de lignes de son meilleur segment

#### Scenario: Nombre de fichiers rendus
- **GIVEN** une limite de 10 résultats et un projet dont les 10 segments les plus proches appartiennent à 3 fichiers, 20 autres fichiers ayant des segments plus éloignés
- **WHEN** la recherche sémantique s'exécute
- **THEN** elle rend 10 fichiers distincts

### Requirement: Le nombre de segments d'un fichier est borné
Un document dont le découpage produirait plus de segments que la borne par fichier SHALL n'être indexé sémantiquement que pour ses premiers segments, dans la limite de la borne, avec un diagnostic public qui nomme le chemin, la borne et le nombre de lignes non couvertes.

#### Scenario: À la borne
- **GIVEN** une borne de `S` segments par fichier et un document qui se découpe en exactement `S` segments
- **WHEN** il est indexé sémantiquement
- **THEN** `S` segments sont indexés et aucun diagnostic de borne n'est produit

#### Scenario: Au-delà de la borne
- **GIVEN** la même borne et un document qui se découperait en `S + 1` segments
- **WHEN** il est indexé sémantiquement
- **THEN** les `S` premiers segments sont indexés
- **AND** le rapport d'indexation contient un diagnostic qui nomme le chemin, la borne `S` et le nombre de lignes non couvertes
- **AND** le document reste entièrement indexé dans l'index lexical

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
