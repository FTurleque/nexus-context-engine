# Spec Delta

## MODIFIED Requirements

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
