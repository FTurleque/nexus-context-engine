# Spec Delta

## MODIFIED Requirements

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
