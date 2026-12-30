# test-file-ranking Specification

## Purpose

Définit la place des fichiers de test dans le classement de recherche, afin qu'une demande en langage naturel serve d'abord le code et les pages qui portent le comportement, sans cacher un test demandé.
Documentation durable : docs/developer/search-ranking.md#openspec-test-file-ranking

## Requirements

### Requirement: Le score d'un fichier de test est pondéré à la moitié
Le classement déterministe SHALL multiplier par 0,5 chaque contribution d'un candidat, fichier ou symbole, dont le fichier est classé `TEST` par le scan. Le score d'un candidat d'une autre catégorie SHALL NOT changer.

#### Scenario: Fichier de test
- **GIVEN** un candidat d'un fichier classé `TEST` avec le seul signal lexical à 1
- **WHEN** une requête qui ne le vise pas est classée
- **THEN** son score et sa composante lexicale valent 0,20

#### Scenario: Autre catégorie
- **GIVEN** un candidat d'un fichier `SOURCE`, `RESOURCE`, `DOCUMENTATION` ou `OTHER` avec le même signal
- **WHEN** la requête est classée
- **THEN** son score vaut 0,40

#### Scenario: Code de production devant un test mieux noté
- **GIVEN** un test au signal lexical 1 et un fichier de production au signal lexical 0,6
- **WHEN** une requête qui ne vise pas le test est classée
- **THEN** le fichier de production est premier

### Requirement: Une requête qui vise un test lui garde son score
Le poids SHALL NOT s'appliquer quand la requête entière est le nom du fichier ou du symbole, ni quand un mot est le nom du fichier avec extension, `Type#membre` ou `Type.membre` désignant le symbole, ou le nom de test du fichier, seul, qualifié ou suivi d'un membre. La casse est ignorée.

#### Scenario: Nom de la classe de test
- **GIVEN** `OrderServiceTest.java` classé `TEST` et un fichier de production au signal lexical 0,9
- **WHEN** la requête est `OrderServiceTest`, `OrderServiceTest#rejectsAnEmptyOrder`, ou une phrase qui contient ce nom ou `com.x.OrderServiceTest`
- **THEN** le test est premier avec le score 0,40

#### Scenario: Identifiant exact d'un symbole de test
- **GIVEN** une méthode `rejectsAnEmptyOrder` d'un fichier de test
- **WHEN** la requête est ce nom ou son nom qualifié
- **THEN** le poids ne s'applique pas

#### Scenario: Mot ordinaire
- **GIVEN** un fichier `search.py` classé `TEST`
- **WHEN** la requête est `how does search work`
- **THEN** le poids s'applique

### Requirement: L'explication dit le poids appliqué aux fichiers de test
En classement déterministe, avec l'explication demandée, chaque résultat d'un fichier de test SHALL porter une raison qui donne le poids appliqué, ou qui dit qu'il ne l'est pas parce que la requête vise le test. Les contributions citées SHALL avoir pour somme le score.

#### Scenario: Poids appliqué
- **GIVEN** un résultat d'un fichier de test non visé
- **WHEN** la recherche est demandée avec l'explication
- **THEN** ses raisons contiennent `fichier de test : poids 0.50 appliqué à chaque contribution`

#### Scenario: Test visé
- **GIVEN** un résultat d'un fichier de test visé par la requête
- **WHEN** la recherche est demandée avec l'explication
- **THEN** ses raisons contiennent `fichier de test visé par la requête : poids de test non appliqué`
