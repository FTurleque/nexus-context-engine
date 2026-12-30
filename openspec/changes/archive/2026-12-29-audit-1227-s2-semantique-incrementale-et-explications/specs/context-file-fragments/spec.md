# Spec Delta

## ADDED Requirements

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
