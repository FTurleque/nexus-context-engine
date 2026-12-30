# Spec Delta

## ADDED Requirements

### Requirement: Les usages d'un symbole de moins de trois caractères se cherchent par nom exact
Pour une requête de moins de trois points de code, la recherche d'usages SHALL ne rendre que les relations dont la source ou la cible est un symbole du projet nommé comme la requête, sans tenir compte de la casse ASCII. Elle SHALL trouver ces symboles et ces relations par index, sans comparaison par sous-chaîne, et SHALL garder l'ordre des relations et la limite de résultats actuels.

#### Scenario: Nom exact
- **GIVEN** un projet qui définit `demo.Id`, avec une relation de `demo.Order` vers `demo.Id` et une de `demo.OrderId` vers `demo.Grid`
- **WHEN** les usages de `id` sont recherchés
- **THEN** seule la relation vers `demo.Id` est rendue

#### Scenario: Deux symboles de même nom
- **GIVEN** un projet qui définit `a.Id` et `b.Id`, chacun cible d'une relation
- **WHEN** les usages de `Id` sont recherchés
- **THEN** les deux relations sont rendues, triées par genre, source, cible puis fournisseur

#### Scenario: Requête de trois caractères
- **GIVEN** un projet dont une relation cible `demo.OrderIdx`
- **WHEN** les usages de `idx` sont recherchés
- **THEN** la relation est rendue par la recherche de sous-chaîne indexée

#### Scenario: Limite atteinte
- **GIVEN** un symbole `Id` cible de 11 relations
- **WHEN** ses usages sont recherchés avec une limite de 10
- **THEN** les 10 premières relations de l'ordre sont rendues

#### Scenario: Projet voisin
- **GIVEN** deux projets qui définissent chacun un symbole `Id` et une relation vers lui
- **WHEN** les usages de `id` sont recherchés dans le premier
- **THEN** seule la relation du premier est rendue

#### Scenario: Plan de requête
- **WHEN** le plan `EXPLAIN QUERY PLAN` de cette recherche est calculé sur le schéma courant
- **THEN** il cherche le nom, puis la source et la cible, par index
- **AND** il ne contient aucun parcours complet de `symbols` ni de `symbol_relations`

### Requirement: La recherche courte d'usages est mesurée sous budget
Le benchmark d'échelle SHALL mesurer à chaque palier la recherche d'usages d'un symbole de deux caractères, présent puis absent. Le contrôle des budgets SHALL échouer si une mesure manque ou dépasse le budget de son palier.

#### Scenario: Rapport du benchmark
- **WHEN** le benchmark s'exécute sur la courbe SQLite complète
- **THEN** chaque palier de 10 000 à 1 000 000 de relations contient les deux mesures

#### Scenario: Mesure absente
- **GIVEN** un rapport dont un palier ne contient pas l'une des mesures
- **WHEN** le contrôle des budgets le lit
- **THEN** il échoue en nommant le palier et la mesure

#### Scenario: Budget dépassé
- **GIVEN** un rapport dont une mesure dépasse le budget de son palier
- **WHEN** le contrôle des budgets le lit
- **THEN** il échoue en nommant le palier et la durée
