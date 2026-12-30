# symbol-search-scoping Specification

## Purpose
Définit le périmètre de travail de la recherche de symboles SQLite, afin que son coût dépende du projet ciblé et du nombre de termes de la requête, et non du nombre total de symboles de la base.
Documentation durable : docs/developer/large-scale-search.md#openspec-symbol-search-scoping

## Requirements

### Requirement: La recherche de symboles est scopée projet avant le tri
La recherche de symboles SHALL restreindre la recherche plein texte et le préfiltre approché au projet ciblé par un index dont la première colonne identifie le projet, et SHALL NOT parcourir l'index des symboles de tous les projets.

#### Scenario: Plan de requête
- **WHEN** le plan `EXPLAIN QUERY PLAN` de la requête de préfiltre approché est calculé sur une base de 25 projets
- **THEN** il utilise l'index scopé projet et ne contient aucun parcours complet de la table ou de l'index des symboles

#### Scenario: Résultats inchangés
- **WHEN** la même recherche de symboles est exécutée avant et après la migration
- **THEN** les symboles rendus et leur ordre sont identiques

### Requirement: Les termes d'une requête sont interrogés en lot
La recherche de symboles SHALL interroger l'ensemble des termes d'une requête en un nombre de requêtes SQL qui ne croît pas avec le nombre de termes.

#### Scenario: Requête de plusieurs termes
- **WHEN** une requête de 8 termes est recherchée dans un projet
- **THEN** le nombre de requêtes SQL exécutées est le même que pour une requête d'un terme

### Requirement: La recherche approchée d'un projet seul est mesurée
Le benchmark d'échelle SHALL comporter un scénario où un seul projet occupe la base et SHALL y rapporter la durée du comptage et de la récupération de la recherche de symboles approchée, sur le schéma courant et sur le schéma qui précède le préfiltre scopé par fichier.

#### Scenario: Profil full du benchmark
- **WHEN** le benchmark d'échelle s'exécute avec le profil `full`
- **THEN** le rapport JSON contient, pour un projet seul de 100 000 fichiers, la durée de comptage et de récupération approchées avec le schéma courant et avec le schéma précédent

#### Scenario: Profil ci du benchmark
- **WHEN** le benchmark d'échelle s'exécute avec le profil `ci`
- **THEN** le rapport JSON contient le même scénario sur le palier mono-projet du profil `ci`

### Requirement: Les termes courts d'une requête ne déclenchent pas de recherche par sous-chaîne
La recherche de symboles SHALL NOT interroger par sous-chaîne un terme de moins de trois points de code issu du découpage d'une requête, et SHALL toujours interroger la requête entière. Ces termes SHALL rester pris en compte dans le score des symboles candidats.

#### Scenario: Requête en langage naturel
- **GIVEN** un projet indexé dont un symbole se nomme `mapDatabaseId`
- **WHEN** la requête `how is the db id mapped` est recherchée
- **THEN** les requêtes envoyées à la base de symboles comprennent la requête entière et les termes `how`, `the` et `mapped`
- **AND** aucune requête n'est envoyée pour les termes `is`, `db` et `id`

#### Scenario: Requête dont tous les termes sont courts
- **WHEN** la requête `db id` est recherchée
- **THEN** seule la requête entière `db id` est envoyée à la base de symboles
- **AND** le nombre de requêtes SQL exécutées est le même que pour une requête d'un terme

### Requirement: Une requête entière courte ne cherche que l'égalité et le préfixe du nom
Pour une requête entière de moins de trois points de code, la recherche de symboles SHALL ne retenir que les symboles du projet ciblé dont le nom en minuscules est égal à la requête ou commence par elle, l'égalité avant le préfixe, et SHALL contraindre le nom en minuscules par un index, sans comparaison par sous-chaîne.

#### Scenario: Égalité et préfixe
- **GIVEN** un projet dont les symboles se nomment `Id`, `idle`, `getId` et `Widget`
- **WHEN** la base de symboles est interrogée avec la requête `id`
- **THEN** les candidats rendus sont `Id` puis `idle`
- **AND** ils ne comprennent ni `getId` ni `Widget`

#### Scenario: Plan de requête
- **WHEN** le plan `EXPLAIN QUERY PLAN` de la requête de symboles courte est calculé sur le schéma courant
- **THEN** il contraint le nom en minuscules par un index, par égalité ou par intervalle
- **AND** il ne contient aucun parcours de la table des symboles contraint seulement par le fichier ou le projet

#### Scenario: Projet voisin
- **GIVEN** une base de deux projets dont seul le second contient un symbole `idle`
- **WHEN** la base de symboles est interrogée avec la requête `id` pour le premier projet
- **THEN** les candidats rendus ne comprennent pas `idle`

### Requirement: La recherche courte est mesurée sous budget
Le benchmark d'échelle SHALL mesurer la recherche de symboles d'une requête de moins de trois points de code à chaque palier de symboles, et `scripts/verify-scale-budgets.py` SHALL refuser un rapport dont le p95 de cette mesure dépasse le budget du palier.

#### Scenario: Rapport du benchmark
- **WHEN** le benchmark d'échelle s'exécute avec le profil `ci` ou `full`
- **THEN** le rapport JSON contient, pour chaque palier de symboles, le p95 de la recherche de la requête courte

#### Scenario: Budget dépassé
- **GIVEN** un rapport dont le p95 de la requête courte dépasse le budget d'un palier
- **WHEN** `python scripts/verify-scale-budgets.py` vérifie le rapport
- **THEN** la vérification échoue par une `AssertionError` qui nomme le palier, la mesure et sa valeur
- **AND** aucun rapport n'est modifié

#### Scenario: Mesure absente
- **GIVEN** un rapport dont un palier n'a pas de mesure de la requête courte
- **WHEN** `python scripts/verify-scale-budgets.py` vérifie le rapport
- **THEN** la vérification échoue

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
