# Spec Delta

## MODIFIED Requirements

### Requirement: Le voisinage structurel est lu par index, sans parcours complet
Les requêtes qui projettent les arêtes structurelles SHALL être servies par un index de la table des relations, sans parcours complet de cette table et sans décalage. Une projection SHALL lire au plus une fois chaque relation structurelle sortante des fichiers demandés. Le nombre de définitions homonymes d'une cible et le nombre de fichiers demandés SHALL NOT multiplier le travail fait par relation lue.

#### Scenario: Plan de requête
- **GIVEN** un index peuplé de relations de plusieurs projets
- **WHEN** le plan de chaque requête du voisinage structurel est demandé
- **THEN** chaque plan cherche par un index de la table des relations et ne contient aucun parcours complet de cette table

#### Scenario: Cible aux nombreuses définitions homonymes
- **GIVEN** un fichier qui porte `N` relations structurelles vers un nom que partagent `N` définitions du projet
- **WHEN** le voisinage est projeté avec `N`, puis avec `2N`, dans les deux sens
- **THEN** le travail de SQLite est multiplié par moins de trois, et non par quatre

#### Scenario: Appels qui doublonnent un import
- **GIVEN** un fichier dont tous les appels visent un type déjà relié par un import
- **WHEN** son voisinage est projeté avec `N` appels, puis avec `2N`
- **THEN** le travail de SQLite est multiplié par moins de trois, et non par quatre

#### Scenario: Contrat aux nombreuses implémentations
- **GIVEN** un contrat implémenté par `N` fichiers qui s'appellent entre eux, avec moins d'arêtes sortantes que la borne
- **WHEN** le voisinage du contrat et de ses `N` implémentations est projeté, puis celui de `2N` implémentations
- **THEN** le travail de SQLite est multiplié par moins de trois, et non par quatre

#### Scenario: Relation vers un nom défini aussi dans le fichier porteur
- **GIVEN** un fichier qui appelle un nom défini à la fois chez lui et dans un fichier demandé
- **WHEN** le voisinage entrant du fichier demandé est projeté
- **THEN** cette relation ne donne aucune arête
- **AND** une relation du même fichier vers un nom défini seulement dans le fichier demandé donne une arête
