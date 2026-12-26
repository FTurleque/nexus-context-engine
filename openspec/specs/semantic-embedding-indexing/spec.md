# semantic-embedding-indexing Specification

## Purpose
Définit comment l'indexation sémantique prépare chaque document et appelle le fournisseur d'embeddings : extrait borné, reprise bornée d'une indisponibilité transitoire, erreur de contrat bloquante et délai par défaut du fournisseur Ollama.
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
Pendant l'indexation, une erreur de protocole ou de contrat du fournisseur d'embeddings (statut HTTP 4xx autre que 429, réponse illisible, nombre de vecteurs ou dimension incorrects, valeur non finie) SHALL NOT être reprise : l'indexation SHALL échouer au premier appel et laisser le projet `FAILED`.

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
