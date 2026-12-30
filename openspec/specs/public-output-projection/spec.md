# public-output-projection Specification

## Purpose
Définit la projection unique par laquelle passent les résultats publics de NEXUS sur la CLI, REST et MCP : champs exposés, chemins, ordre et redaction des métadonnées.
Documentation durable : docs/developer/rest-api.md#openspec-public-output-projection

## Requirements

### Requirement: Les trois canaux exposent les mêmes clés
Pour un même résultat (recherche, symbole, contexte, contexte fédéré), les sorties JSON de la CLI, de REST et de MCP SHALL contenir le même ensemble de clés, sauf divergence déclarée par la projection publique du cœur.

#### Scenario: Recherche sur un projet de fixture
- **GIVEN** un projet de fixture indexé
- **WHEN** la même requête de recherche est exécutée par la CLI en JSON, par l'endpoint REST et par l'outil MCP
- **THEN** chaque résultat classé porte les mêmes clés sur les trois canaux, dont `path`, `excerpt`, `id` et `scoreComponents`

#### Scenario: Divergence non déclarée
- **WHEN** un adaptateur ajoute, retire ou renomme une clé sans que la projection publique la déclare
- **THEN** le test de parité échoue

### Requirement: Les chemins publics sont relatifs au projet
La projection SHALL exposer tout chemin de fichier relativement à la racine du projet, de la même manière sur les trois canaux, et SHALL NOT exposer de chemin absolu.

#### Scenario: Élément de contexte
- **GIVEN** un contexte qui contient un fragment de `src/main/java/App.java`
- **WHEN** ce contexte est produit par la CLI, par REST et par MCP
- **THEN** la clé `path` vaut `src/main/java/App.java` sur la CLI, REST et MCP

#### Scenario: Chemin hors de la racine du projet
- **WHEN** la projection reçoit un chemin situé hors de la racine du projet
- **THEN** elle refuse de l'exposer
- **AND** aucun chemin absolu n'est produit

### Requirement: L'ordre des composantes de score est déterministe
La projection SHALL ordonner les entrées de `scoreComponents` par clé, pour les résultats classés et les éléments de contexte, simples ou fédérés.

#### Scenario: Deux ordres d'insertion
- **GIVEN** deux résultats identiques dont les composantes sont insérées dans des ordres différents
- **WHEN** ils sont sérialisés en JSON sur MCP et sur REST
- **THEN** les deux sérialisations sont identiques et suivent l'ordre lexicographique des clés

#### Scenario: Deux processus
- **GIVEN** deux démarrages distincts de la JVM
- **WHEN** la même requête est servie par chacun
- **THEN** les deux réponses JSON sont identiques octet pour octet, à l'exception des métriques de durée

### Requirement: Les métadonnées de symbole sont redigées à la sortie
La projection SHALL appliquer la redaction des secrets à `signature`, `qualifiedName`, `source` et `target` avant toute sortie CLI (JSON et rendu humain), REST ou MCP.

#### Scenario: Signature externe porteuse d'un secret
- **GIVEN** un symbole importé de SCIP, MINOS ou JDT dont la signature est `String TOKEN = "ghp_` suivie de 36 caractères alphanumériques
- **WHEN** `find_symbol`, `search_code` ou la recherche REST le renvoient
- **THEN** aucune sortie ne contient le jeton en clair

#### Scenario: Signature trop longue pour la redaction
- **GIVEN** un symbole externe dont la signature dépasse la longueur que la redaction accepte de traiter
- **WHEN** il est projeté pour une sortie publique
- **THEN** la signature sort sous la forme `[REDACTED]`
- **AND** la réponse n'échoue pas

### Requirement: Le REST réutilise les records d'opération du cœur
Le service applicatif REST SHALL renvoyer les records d'opération de `NexusApplication` et SHALL NOT en définir de copie.

#### Scenario: Ajout d'un champ côté cœur
- **WHEN** un champ est ajouté à `NexusApplication.SearchOperation`
- **THEN** il est disponible dans le service REST sans modification de celui-ci

### Requirement: Les métadonnées de contexte suivent le contrat typé de la sortie publique
Les clés de `metadata` d'un contexte simple ou fédéré SHALL être fixées par des records de la sortie publique et comparées par le contrat de clés, sur la CLI en JSON, REST et MCP. Le cœur SHALL produire ces métadonnées dans un type fermé, sans correspondance par nom de clé ni valeur neutre pour une valeur absente. Les clés publiques et leur ordre lexicographique SHALL rester ceux d'avant le typage.

#### Scenario: Clé de métadonnée renommée
- **WHEN** une clé de `metadata` d'un contexte est renommée, retirée ou ajoutée dans le cœur sans que le record public change
- **THEN** la compilation ou un test de parité échoue

#### Scenario: Clés lues par le self-smoke
- **WHEN** un contexte simple est produit par la CLI en JSON
- **THEN** `metadata` contient `nativeSourcesDiscovered`, `gitEnabled`, `gitRepositoryAvailable`, `gitCommitsInspected`, `gitRelatedCommits`, `gitSelectedItems`, `skillsDiscovered`, `skillSelectedItems`, `skillResourcesDiscovered`, `skillsExecuted` et `reductionRatio`
- **AND** `scripts/self-smoke.ps1` réussit sans modification de ses accès à `metadata`

#### Scenario: Forme JSON inchangée
- **GIVEN** une fixture et une requête de contexte simple et de contexte fédéré
- **WHEN** les réponses sont produites avant et après le typage, sans `explain`
- **THEN** les clés de `metadata` et leur ordre sont identiques

#### Scenario: Valeurs redigées et filtrées
- **GIVEN** une métadonnée textuelle qui contient le chemin absolu de la racine du projet
- **WHEN** le contexte est produit sur un canal public
- **THEN** la valeur exposée ne contient pas ce chemin absolu

#### Scenario: JSON identique octet pour octet
- **GIVEN** un contexte simple et un contexte fédéré dont chaque métadonnée a une valeur fixe et non neutre, avec et sans cache Git
- **WHEN** ils sont projetés puis écrits en JSON
- **THEN** le JSON est identique, octet pour octet, à la référence enregistrée avant le typage

#### Scenario: Métadonnée non fournie par le cœur
- **WHEN** le code qui construit les métadonnées ne fournit pas l'une d'elles
- **THEN** la compilation échoue

### Requirement: Les diagnostics d'indexation portent un code stable
Chaque diagnostic d'un rapport d'indexation SHALL commencer par un code stable en majuscules suivi de `: `, puis d'un message en français. Un diagnostic qui porte sur une entrée du projet SHALL donner son chemin relatif. Le JSON SHALL garder ses clés et ses types : `diagnostics` reste une liste de textes, identique en CLI, REST et MCP. Les textes des diagnostics `INDEX_SUPERTYPE_LIMIT`, `INDEX_REDACTION_LIMIT` et `INDEX_SEMANTIC_SEGMENT_LIMIT` SHALL rester inchangés.

#### Scenario: Rapport avec plusieurs diagnostics
- **GIVEN** un projet qui contient un fichier au-delà de la taille maximale, deux fichiers sensibles et un fichier refusé par la redaction
- **WHEN** le projet est indexé
- **THEN** chaque élément de `diagnostics` est un texte qui commence par un code suivi de `: `
- **AND** le rapport contient `fichiers sensibles non indexés : 2`, et le texte `INDEX_REDACTION_LIMIT` d'avant ce changement

#### Scenario: Intelligence de code externe invalidée
- **GIVEN** un projet avec des faits importés de MINOS
- **WHEN** une reconstruction les invalide
- **THEN** le diagnostic commence par `INDEX_EXTERNAL_INVALIDATED: ` et son message est en français

#### Scenario: Même rapport sur les trois canaux
- **GIVEN** un projet dont un fichier est illisible
- **WHEN** il est indexé par la CLI en JSON, par REST et par MCP
- **THEN** les trois rapports ont les mêmes clés et le même texte pour ce fichier, sans chemin absolu

### Requirement: Les diagnostics d'indexation détaillés sont bornés par code
Un rapport d'indexation SHALL détailler au plus 1 000 diagnostics d'un même code, les premiers dans l'ordre du rapport. Le nombre des autres SHALL figurer à la fin du rapport, avec le même code, dans l'ordre des codes. Une indexation réussie SHALL rendre son rapport quel que soit le nombre de ses diagnostics.

#### Scenario: Code à la borne
- **GIVEN** une indexation qui produit 1 000 diagnostics d'un même code
- **WHEN** son rapport est rendu
- **THEN** les 1 000 diagnostics sont détaillés, sans nombre agrégé

#### Scenario: Code au-delà de la borne
- **GIVEN** une indexation qui produit 1 001 diagnostics d'un même code
- **WHEN** son rapport est rendu
- **THEN** les 1 000 premiers sont détaillés et le rapport finit par ce code et `autres diagnostics non détaillés : 1`

#### Scenario: Rapport très long
- **GIVEN** une indexation réussie qui produit 100 001 diagnostics d'un même code
- **WHEN** son rapport est rendu par un canal public
- **THEN** le rapport est rendu, avec 1 000 diagnostics détaillés et le nombre des autres
