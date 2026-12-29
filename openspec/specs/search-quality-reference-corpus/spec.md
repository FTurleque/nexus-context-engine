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
Lancée sans point de départ, la mesure SHALL comparer chaque valeur du rapport à la référence versionnée dans le dépôt et échouer dès qu'une valeur lui est inférieure, en nommant la famille, la métrique, la valeur mesurée et la valeur de référence. Lancée avec un point de départ, elle SHALL afficher ces mêmes écarts sans échouer pour eux.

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

#### Scenario: Écart accepté avec un point de départ
- **GIVEN** une famille sous sa référence versionnée au point de départ, et inchangée à la tête
- **WHEN** la mesure s'exécute avec ce point de départ
- **THEN** elle affiche la famille, la métrique, la valeur mesurée et la valeur de référence
- **AND** elle réussit

### Requirement: La tête est comparée à son point de départ sur le même contenu
Sur toute PR vers `main` qui modifie la recherche, le classement ou l'indexation, et à la demande, un job SHALL mesurer le corpus de référence avec le code du point de départ puis avec celui de la tête, sur les fichiers et les requêtes du point de départ. Il SHALL échouer dès qu'une valeur de la tête est inférieure à celle du départ, en nommant la famille, la métrique et les deux valeurs.

#### Scenario: Valeurs égales
- **GIVEN** une PR qui ne change aucun classement
- **WHEN** le job compare les deux mesures
- **THEN** il réussit, même si des familles sont sous la référence versionnée

#### Scenario: Baisse d'une seule valeur
- **GIVEN** une tête dont une métrique d'une famille est inférieure de 0,000001 à celle du départ
- **WHEN** le job compare les deux mesures
- **THEN** il échoue en nommant la famille, la métrique, la valeur de départ et la valeur de tête

#### Scenario: Contenu ajouté par la PR
- **GIVEN** une PR qui ajoute des pages de documentation sans changer le code de recherche
- **WHEN** la mesure est lancée à la demande sur cette PR
- **THEN** les deux mesures portent sur les fichiers du point de départ et sont égales

#### Scenario: Mesure du départ absente
- **GIVEN** un point de départ dont le code ne se construit pas ou n'écrit aucun rapport
- **WHEN** le job s'exécute
- **THEN** il échoue en disant que la mesure du départ manque, sans juger la tête

### Requirement: Le build par défaut mesure la recherche avec des fichiers de configuration et du français
Le corpus de recherche exécuté à chaque build SHALL contenir des fichiers YAML, properties, JSON et des scripts qui portent les mots de ses requêtes, des requêtes en français et d'autres dont la réponse est une configuration. Il SHALL échouer quand une moyenne des douze requêtes d'origine ou d'une famille passe sous son seuil versionné. Les seuils des douze requêtes SHALL valoir au moins 0,30 (précision), 0,90 (rappel), 0,80 (MRR) et 0,80 (nDCG).

#### Scenario: Configuration courte devant la classe attendue
- **GIVEN** le corpus du build et un classement qui place un fichier de configuration concurrent devant la classe attendue pour toutes les requêtes en anglais
- **WHEN** le test s'exécute
- **THEN** il échoue en nommant la famille, la métrique, la valeur et le seuil

#### Scenario: Requête qui vise une configuration
- **GIVEN** une requête dont la réponse attendue est un fichier YAML
- **WHEN** le test s'exécute sur le classement courant
- **THEN** ce fichier compte dans le rappel de la famille `configuration`

#### Scenario: Requête en français
- **GIVEN** une requête en français avec des accents, dont la réponse les écrit sans accent
- **WHEN** le test s'exécute sur le classement courant
- **THEN** cette réponse compte dans le rappel de la famille `francais`

#### Scenario: Famille vidée
- **GIVEN** un corpus dont la famille `francais` ne contient plus aucune requête
- **WHEN** le corpus est chargé
- **THEN** le test échoue en nommant la famille vide
