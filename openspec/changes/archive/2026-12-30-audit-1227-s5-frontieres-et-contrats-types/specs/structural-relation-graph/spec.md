# Spec Delta

## ADDED Requirements

### Requirement: Un voisin du graphe garde la nature de son fichier
Un fichier atteint par le graphe SHALL porter le type de candidat que la recherche lexicale donne à sa catégorie : TEST pour un test, DOCUMENTATION pour une documentation, FILE pour les autres fichiers cherchables. Une instruction, un profil d'agent ou un fichier de skill SHALL NOT devenir candidat par le graphe.

#### Scenario: Documentation atteinte par le graphe
- **GIVEN** un fichier de documentation qui définit un symbole importé, relié à un candidat direct
- **WHEN** la recherche enrichit ses candidats par le graphe
- **THEN** ce fichier est candidat avec le type DOCUMENTATION

#### Scenario: Documentation trouvée par le texte et par le graphe
- **GIVEN** le même fichier, trouvé aussi par la recherche lexicale
- **WHEN** les deux candidats sont fusionnés
- **THEN** le candidat garde le type DOCUMENTATION et les deux signaux

#### Scenario: Test et source
- **GIVEN** un fichier de test et un fichier source reliés au même candidat direct
- **WHEN** la recherche enrichit ses candidats par le graphe
- **THEN** ils portent les types TEST et FILE

#### Scenario: Instruction voisine
- **GIVEN** un fichier d'instruction relié à un candidat direct
- **WHEN** la recherche enrichit ses candidats par le graphe
- **THEN** il n'est pas candidat
