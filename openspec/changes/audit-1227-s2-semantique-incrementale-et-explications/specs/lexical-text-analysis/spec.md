# Spec Delta

## MODIFIED Requirements

### Requirement: Le repli à un terme est expliqué
Avec `explain=true`, un résultat obtenu par le repli à un terme SHALL porter une raison qui le dit. Un résultat obtenu sans repli SHALL NOT porter cette raison.

#### Scenario: Résultat du repli
- **GIVEN** la situation « Un seul terme existe dans le projet »
- **WHEN** la recherche est exécutée avec `explain=true`
- **THEN** le résultat porte une raison qui indique le repli à un terme

#### Scenario: Résultat sans repli
- **GIVEN** la situation « Un document contient deux termes »
- **WHEN** la recherche est exécutée avec `explain=true`
- **THEN** aucun résultat ne porte la raison de repli

#### Scenario: Repli lexical et symbole trouvé dans la même recherche
- **GIVEN** une requête dont la recherche lexicale passe par le repli et dont un symbole d'un autre fichier correspond aussi
- **WHEN** la recherche est exécutée avec `explain=true`
- **THEN** le résultat lexical porte la raison de repli
- **AND** le résultat trouvé par le seul symbole ne la porte pas
