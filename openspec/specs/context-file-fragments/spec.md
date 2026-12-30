# context-file-fragments Specification

## Purpose
Définit quelles lignes d'un fichier entrent dans un contexte quand aucun candidat symbole ne cible ce fichier : le fichier entier sous un seuil de tokens, sinon des fenêtres autour des termes de la requête, fusionnées et plafonnées, avec un repli sur le début du fichier.
Documentation durable : docs/developer/context-building.md#openspec-context-file-fragments

## Requirements

### Requirement: Un fichier sous le seuil plein est servi entier
Un fichier sans candidat symbole dont l'estimation ne dépasse pas `max(120, min(800, budget / 4))` tokens, `budget` étant le budget de tokens de la demande, SHALL produire un seul fragment qui couvre ses lignes de 1 à la dernière.

#### Scenario: Petit fichier
- **GIVEN** un fichier de 10 lignes courtes et un budget de 4 000 tokens
- **WHEN** ses fragments sont construits
- **THEN** un seul fragment est produit, de la ligne 1 à la ligne 10

### Requirement: Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre
Pour un fichier au-dessus du seuil plein, une ligne qui contient, sans tenir compte de la casse ni des signes diacritiques, un terme retenu de la requête SHALL être une ligne correspondante, et une ligne correspondante qui ouvre une fenêtre SHALL l'ouvrir de la ligne `n - 5` à la ligne `n + 5`, bornée à la première et à la dernière ligne du fichier. Un terme d'un seul caractère SHALL être ignoré, ainsi qu'un mot vide dans les conditions de l'exigence qui les définit.

#### Scenario: Terme au milieu du fichier
- **GIVEN** un fichier de 200 lignes au-dessus du seuil dont seule la ligne 100 contient `refreshToken`
- **WHEN** ses fragments sont construits pour la requête `refreshtoken`
- **THEN** un seul fragment est produit, des lignes 95 à 105

#### Scenario: Termes près des bords
- **GIVEN** un fichier de 200 lignes au-dessus du seuil dont seules les lignes 2 et 199 contiennent le terme
- **WHEN** ses fragments sont construits
- **THEN** deux fragments sont produits, des lignes 1 à 7 et des lignes 194 à 200

#### Scenario: Terme d'un seul caractère
- **GIVEN** un fichier au-dessus du seuil où le caractère `x` apparaît sur de nombreuses lignes et où aucune ligne ne contient `zz`
- **WHEN** ses fragments sont construits pour la requête `x zz`
- **THEN** le résultat est celui d'une requête sans correspondance

#### Scenario: Terme sans accent, ligne accentuée
- **GIVEN** un fichier de 200 lignes au-dessus du seuil dont seule la ligne 100 contient `rédaction`
- **WHEN** ses fragments sont construits pour la requête `redaction`
- **THEN** un seul fragment est produit, des lignes 95 à 105, et il contient `rédaction`

#### Scenario: Terme accentué, ligne sans accent
- **GIVEN** un fichier de 200 lignes au-dessus du seuil dont seule la ligne 100 contient `redaction`
- **WHEN** ses fragments sont construits pour la requête `RÉDACTION`
- **THEN** un seul fragment est produit, des lignes 95 à 105

### Requirement: Les fenêtres qui se chevauchent ou se touchent sont fusionnées
Deux fenêtres d'un même fichier dont la seconde commence au plus une ligne après la fin de la première SHALL être fusionnées en un seul fragment qui couvre les deux.

#### Scenario: Deux occurrences proches
- **GIVEN** un fichier de 200 lignes au-dessus du seuil dont seules les lignes 50 et 56 contiennent le terme
- **WHEN** ses fragments sont construits
- **THEN** un seul fragment est produit, des lignes 45 à 61

#### Scenario: Fenêtres contiguës
- **GIVEN** un fichier de 200 lignes au-dessus du seuil dont seules les lignes 50 et 61 contiennent le terme
- **WHEN** ses fragments sont construits
- **THEN** un seul fragment est produit, des lignes 45 à 66

#### Scenario: Fenêtres séparées
- **GIVEN** un fichier de 200 lignes au-dessus du seuil dont seules les lignes 50 et 62 contiennent le terme
- **WHEN** ses fragments sont construits
- **THEN** deux fragments sont produits, des lignes 45 à 55 et des lignes 57 à 67

### Requirement: Au plus quatre lignes correspondantes ouvrent une fenêtre
Seules les quatre lignes correspondantes les mieux notées SHALL ouvrir une fenêtre, avant fusion ; les autres lignes correspondantes SHALL NOT produire de fragment. La note d'une ligne est le nombre de termes retenus distincts qu'elle contient ; à note égale, la ligne la plus proche du début du fichier l'emporte.

#### Scenario: Cinq occurrences éloignées
- **GIVEN** un fichier de 300 lignes au-dessus du seuil dont seules les lignes 20, 80, 140, 200 et 260 contiennent le terme
- **WHEN** ses fragments sont construits
- **THEN** quatre fragments sont produits, autour des lignes 20, 80, 140 et 200, et aucun fragment ne contient la ligne 260

#### Scenario: Occurrences proches comptées avant fusion
- **GIVEN** un fichier de 300 lignes au-dessus du seuil dont seules les lignes 20, 21, 22, 23 et 200 contiennent le terme
- **WHEN** ses fragments sont construits
- **THEN** un seul fragment est produit, des lignes 15 à 28, et aucun fragment ne contient la ligne 200

#### Scenario: Ligne mieux notée plus bas dans le fichier
- **GIVEN** un fichier de 300 lignes au-dessus du seuil dont les lignes 20, 40, 60 et 80 contiennent seulement `token`, et dont la ligne 250 contient `token` et `rotation`
- **WHEN** ses fragments sont construits pour la requête `token rotation`
- **THEN** un fragment couvre les lignes 245 à 255
- **AND** aucun fragment ne contient la ligne 80

#### Scenario: Même terme répété sur une ligne
- **GIVEN** un fichier au-dessus du seuil dont une ligne contient trois fois `token` et une autre contient une fois `token` et une fois `rotation`
- **WHEN** ses fragments sont construits pour la requête `token rotation`
- **THEN** la ligne qui contient les deux termes est mieux notée que celle qui répète `token`

### Requirement: Sans correspondance, les quarante premières lignes sont servies
Pour un fichier au-dessus du seuil plein dont aucune ligne ne contient de terme retenu, un seul fragment SHALL couvrir les lignes 1 à `min(40, nombre de lignes)`, sauf quand le candidat porte la plage de lignes d'un segment sémantique : dans ce cas, un seul fragment SHALL couvrir cette plage.

#### Scenario: Aucun terme présent
- **GIVEN** un fichier de 200 lignes au-dessus du seuil qui ne contient aucun terme de la requête
- **WHEN** ses fragments sont construits
- **THEN** un seul fragment est produit, des lignes 1 à 40

#### Scenario: Candidat sémantique sans terme présent
- **GIVEN** un fichier de 3 000 lignes au-dessus du seuil qui ne contient aucun terme de la requête, retenu par la recherche sémantique pour son segment des lignes 2 400 à 2 650
- **WHEN** ses fragments sont construits
- **THEN** un seul fragment est produit, des lignes 2 400 à 2 650
- **AND** aucun fragment ne couvre les lignes 1 à 40

#### Scenario: Candidat sémantique avec terme présent
- **GIVEN** le même fichier et le même segment, la ligne 100 contenant un terme retenu de la requête
- **WHEN** ses fragments sont construits
- **THEN** les fragments sont ceux des fenêtres autour des lignes correspondantes, et la plage du segment n'est pas ajoutée

### Requirement: Un mot vide de la requête n'est pas un terme retenu
Un terme de la requête qui appartient à la liste fermée des mots vides du cœur SHALL NOT être un terme retenu pour l'ouverture des fenêtres. `comment` SHALL être un mot vide seulement si la requête contient un autre mot vide de la liste française. Quand tous les termes d'au moins 2 caractères de la requête sont des mots vides, ces termes SHALL tous être retenus.

#### Scenario: Requête en français avec mots vides
- **GIVEN** un fichier de 300 lignes au-dessus du seuil dont les lignes 1 à 10 contiennent `de` ou `le`, et dont seule la ligne 150 contient `budget`
- **WHEN** ses fragments sont construits pour la requête `le budget de contexte`
- **THEN** un seul fragment est produit, des lignes 145 à 155

#### Scenario: Requête faite seulement de mots vides
- **GIVEN** un fichier au-dessus du seuil dont seule la ligne 100 contient `the`
- **WHEN** ses fragments sont construits pour la requête `the an`
- **THEN** un fragment est produit, des lignes 95 à 105

#### Scenario: Mot vide inclus dans un identifiant
- **GIVEN** un fichier au-dessus du seuil dont seule la ligne 100 contient `deploy`
- **WHEN** ses fragments sont construits pour la requête `de deploy`
- **THEN** un seul fragment est produit, des lignes 95 à 105, ouvert par le terme `deploy`

#### Scenario: Terme accentué proche d'un mot vide
- **GIVEN** un fichier au-dessus du seuil dont seule la ligne 100 contient `sûr`
- **WHEN** ses fragments sont construits pour la requête `sûr absent`
- **THEN** un fragment est produit, des lignes 95 à 105

#### Scenario: Comment dans une requête en anglais
- **GIVEN** un fichier au-dessus du seuil dont seule la ligne 100 contient `comment`
- **WHEN** ses fragments sont construits pour la requête `strip the comment`
- **THEN** un fragment est produit, des lignes 95 à 105

#### Scenario: Comment dans une question en français
- **GIVEN** un fichier de 300 lignes au-dessus du seuil dont les lignes 1 à 10 contiennent `comment`, et dont seule la ligne 150 contient `budget`
- **WHEN** ses fragments sont construits pour la requête `comment calculer le budget`
- **THEN** un seul fragment est produit, des lignes 145 à 155

### Requirement: Le travail de notation des lignes est borné
Une ligne SHALL être comparée à 128 termes retenus distincts au plus, les premiers dans l'ordre de la requête. Quand des termes sont ignorés pour choisir une fenêtre, le contexte SHALL porter un diagnostic qui donne leur nombre sans les citer. Le délai de matérialisation SHALL s'appliquer aussi pendant la notation des lignes.

#### Scenario: Requête à la borne
- **GIVEN** un fichier au-dessus du seuil dont seule la ligne 100 contient le 128e terme de la requête
- **WHEN** ses fragments sont construits pour une requête de 128 termes distincts
- **THEN** un fragment est produit, des lignes 95 à 105, sans diagnostic

#### Scenario: Requête au-delà de la borne
- **GIVEN** un fichier au-dessus du seuil dont seule la ligne 100 contient le 129e terme de la requête
- **WHEN** ses fragments sont construits pour une requête de 129 termes distincts
- **THEN** le résultat est celui d'une requête sans correspondance
- **AND** un diagnostic indique qu'un terme a été ignoré

#### Scenario: Délai écoulé pendant la notation
- **GIVEN** un fichier au-dessus du seuil et un délai de matérialisation qui s'écoule après sa lecture
- **WHEN** ses lignes sont notées
- **THEN** aucun fragment de ce fichier n'est produit et un diagnostic le signale

### Requirement: Le choix des fenêtres est expliqué
Avec `explain=true`, un fragment issu d'une fenêtre SHALL porter une raison qui donne le nombre de lignes correspondantes du fichier et le nombre de lignes qui ont ouvert une fenêtre. Sans `explain`, cette raison SHALL NOT être ajoutée.

#### Scenario: Lignes écartées
- **GIVEN** un fichier au-dessus du seuil dont sept lignes correspondent
- **WHEN** son contexte est construit avec `explain=true`
- **THEN** chaque fragment de ce fichier porte une raison qui mentionne 7 lignes correspondantes et 4 lignes retenues

#### Scenario: Sans explication
- **GIVEN** le même fichier
- **WHEN** son contexte est construit sans `explain`
- **THEN** aucun fragment ne porte de raison sur le choix des fenêtres

### Requirement: Le délai de matérialisation ne compte pas la recherche
Le délai de matérialisation du contexte SHALL mesurer seulement la lecture, la notation, la redaction et la sélection des fragments. Le temps passé dans la recherche et dans la découverte des instructions, skills et personnalisations SHALL NOT le consommer. En contexte fédéré, le délai reste unique : il cumule la matérialisation de tous les projets.

#### Scenario: Recherche plus longue que le délai
- **GIVEN** un délai de matérialisation de 30 000 ms et une recherche qui dure 31 000 ms
- **WHEN** le contexte d'un projet est construit
- **THEN** les fichiers candidats sont lus et aucun diagnostic de délai de matérialisation n'est émis

#### Scenario: Matérialisation juste sous le délai
- **GIVEN** la même recherche, puis 29 999 ms de matérialisation
- **WHEN** un fichier est ouvert
- **THEN** il est lu

#### Scenario: Matérialisation au délai
- **GIVEN** la même recherche, puis 30 000 ms de matérialisation
- **WHEN** un autre fichier doit être ouvert
- **THEN** il n'est pas ouvert et le contexte partiel porte le diagnostic de matérialisation existant

#### Scenario: Recherches longues en contexte fédéré
- **GIVEN** deux projets, un délai de 30 000 ms et une recherche de 20 000 ms par projet
- **WHEN** le contexte fédéré est construit
- **THEN** les fichiers candidats des deux projets sont lus

#### Scenario: Matérialisation cumulée en contexte fédéré
- **GIVEN** deux projets, un délai de 30 000 ms et 30 000 ms de matérialisation sur le premier
- **WHEN** le contexte fédéré est construit
- **THEN** aucun fichier du second projet n'est ouvert
- **AND** avec `explain=true`, `excluded` porte le diagnostic de lecture, précédé du nom de ce projet
- **AND** sans `explain`, aucun diagnostic n'est rendu : un projet sans aucun élément retenu figure dans `starvedProjects`
