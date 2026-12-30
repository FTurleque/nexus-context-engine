# Spec Delta

## MODIFIED Requirements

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

## ADDED Requirements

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
