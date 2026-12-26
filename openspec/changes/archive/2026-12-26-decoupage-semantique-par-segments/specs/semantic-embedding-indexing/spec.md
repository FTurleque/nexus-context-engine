# Spec Delta

## ADDED Requirements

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
