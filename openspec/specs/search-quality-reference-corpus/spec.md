# search-quality-reference-corpus Specification

## Purpose

Garde la qualité de la recherche de NEXUS par un corpus de requêtes de référence exécuté sur le dépôt réel, afin qu'un changement de classement ou d'indexation prouve son effet famille par famille.
Documentation durable : docs/developer/search-ranking.md#openspec-search-quality-reference-corpus

## Requirements

### Requirement: Le corpus de référence porte sur le dépôt réel
La mesure de référence SHALL indexer les fichiers suivis du dépôt NEXUS au HEAD testé, puis exécuter chaque requête du corpus par le service de recherche mono-projet, sans réseau ni fournisseur d'embeddings.

#### Scenario: Exécution sur le dépôt
- **GIVEN** un arbre de travail du dépôt et un `NEXUS_HOME` temporaire vide
- **WHEN** la mesure de référence s'exécute
- **THEN** le dépôt est indexé dans ce `NEXUS_HOME` et chaque requête du corpus rend un classement
- **AND** aucun fichier du dépôt n'est modifié

### Requirement: Chaque requête déclare sa famille et ses chemins pertinents
Chaque entrée du corpus SHALL porter une requête, une famille prise dans la liste fermée du corpus et au moins un chemin pertinent relatif à la racine du dépôt.

#### Scenario: Entrée complète
- **GIVEN** une entrée avec une requête, la famille `identifiant-exact` et un chemin pertinent
- **WHEN** le corpus est chargé
- **THEN** l'entrée est retenue pour la mesure

#### Scenario: Famille inconnue
- **GIVEN** une entrée dont la famille n'appartient pas à la liste fermée
- **WHEN** le corpus est chargé
- **THEN** la mesure échoue en nommant la requête et la famille

### Requirement: Un chemin pertinent absent fait échouer la mesure
Une entrée dont un chemin pertinent ne désigne aucun fichier du dépôt, ou désigne un fichier d'un type pris en charge par le scanner mais absent de l'index, SHALL faire échouer la mesure avant tout calcul, avec un message qui nomme la requête et le chemin.

#### Scenario: Fichier déplacé
- **GIVEN** une entrée dont le chemin pertinent a été renommé dans le dépôt
- **WHEN** la mesure de référence s'exécute
- **THEN** elle échoue et le message contient la requête et l'ancien chemin
- **AND** aucun rapport n'est écrit

#### Scenario: Fichier d'un type pris en charge mais non indexé
- **GIVEN** une entrée dont le chemin pertinent existe dans le dépôt, porte une extension prise en charge par le scanner et n'est pas dans l'index
- **WHEN** la mesure de référence s'exécute
- **THEN** elle échoue et le message contient la requête et le chemin
- **AND** aucun rapport n'est écrit

### Requirement: Chaque famille du corpus est représentée
La liste fermée des familles SHALL comprendre au moins : identifiant exact, langage naturel en anglais, langage naturel en français, fichier hors Java et Markdown, contenu situé au-delà de la fenêtre d'embedding. Une famille sans requête SHALL faire échouer la mesure.

#### Scenario: Famille vide
- **GIVEN** un corpus sans aucune requête de la famille `langage-naturel-francais`
- **WHEN** le corpus est chargé
- **THEN** la mesure échoue en nommant la famille vide

### Requirement: La mesure produit un rapport par famille
La mesure SHALL écrire un rapport qui donne, pour chaque famille et pour l'ensemble, la précision, le rappel, le MRR et le nDCG à K, ainsi que le nombre de requêtes de la famille.

#### Scenario: Rapport complet
- **WHEN** la mesure de référence se termine sans erreur de corpus
- **THEN** le rapport contient une ligne par famille de la liste fermée et une ligne d'ensemble
- **AND** deux exécutions sur le même HEAD produisent le même rapport

### Requirement: Une valeur inférieure à la référence versionnée échoue
La mesure SHALL comparer chaque valeur du rapport à la référence versionnée dans le dépôt et échouer dès qu'une valeur lui est inférieure, en nommant la famille, la métrique, la valeur mesurée et la valeur de référence.

#### Scenario: Régression d'une famille
- **GIVEN** une référence dont le MRR de la famille `langage-naturel-francais` vaut une valeur `r`
- **WHEN** la mesure obtient pour cette famille un MRR strictement inférieur à `r`
- **THEN** la mesure échoue et le message nomme la famille, la métrique, la valeur mesurée et `r`

#### Scenario: Valeur égale ou supérieure
- **GIVEN** la même référence
- **WHEN** la mesure obtient pour chaque famille une valeur égale ou supérieure à la référence
- **THEN** la mesure réussit

#### Scenario: Famille absente de la référence
- **GIVEN** une famille présente dans le corpus et absente de la référence versionnée
- **WHEN** la mesure s'exécute
- **THEN** elle échoue en nommant la famille sans valeur de référence
