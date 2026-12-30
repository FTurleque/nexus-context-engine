# lexical-text-analysis Specification

## Purpose

Définit comment le texte des documents et celui de la requête sont analysés pour la recherche lexicale, afin qu'une requête retrouve un document quelles que soient la casse et l'accentuation, et qu'une requête de plusieurs termes ne reste pas sans réponse quand un seul terme existe.
Documentation durable : docs/developer/search-ranking.md#openspec-lexical-text-analysis

## Requirements

### Requirement: La casse et les signes diacritiques ne distinguent pas deux termes
Deux termes qui ne diffèrent que par la casse ou par des signes diacritiques SHALL être le même terme pour la recherche lexicale, à l'indexation et à la requête, sur les champs de contenu, de termes de code, de chemin, de nom de symbole et de nom qualifié.

#### Scenario: Requête sans accent, document accentué
- **GIVEN** un projet indexé dont un seul document contient `rédaction`
- **WHEN** la recherche lexicale reçoit la requête `redaction`
- **THEN** ce document figure dans les résultats

#### Scenario: Requête accentuée, document sans accent
- **GIVEN** un projet indexé dont un seul document contient `redaction`
- **WHEN** la recherche lexicale reçoit la requête `Rédaction`
- **THEN** ce document figure dans les résultats

#### Scenario: Chemin accentué
- **GIVEN** un projet indexé qui contient le fichier `docs/développeur/guide.md`
- **WHEN** la recherche lexicale reçoit la requête `developpeur`
- **THEN** ce fichier figure dans les résultats

#### Scenario: Caractère sans décomposition
- **GIVEN** un projet indexé dont un seul document contient `cœur`
- **WHEN** la recherche lexicale reçoit la requête `coeur`
- **THEN** ce document ne figure pas dans les résultats de la recherche lexicale

#### Scenario: Identifiant en forme décomposée
- **GIVEN** un projet indexé dont un seul document contient `créerDépôt`, écrit avec des marques séparées des lettres
- **WHEN** la recherche lexicale reçoit la requête `depot`
- **THEN** ce document figure dans les résultats

### Requirement: Une requête de plusieurs termes sans document à deux termes retombe sur un terme
Quand une requête d'au moins deux termes analysés ne trouve aucun document contenant deux de ses termes, la recherche lexicale SHALL rendre les documents qui contiennent au moins un terme. Quand au moins un document contient deux termes, ce repli SHALL NOT s'appliquer.

#### Scenario: Un seul terme existe dans le projet
- **GIVEN** un projet indexé où `OrderService` existe dans un document et où `timeout` n'existe dans aucun
- **WHEN** la recherche lexicale reçoit la requête `OrderService timeout`
- **THEN** le document qui contient `OrderService` figure dans les résultats

#### Scenario: Un document contient deux termes
- **GIVEN** un projet indexé où un document contient `order` et `timeout`, et un autre seulement `order`
- **WHEN** la recherche lexicale reçoit la requête `order timeout`
- **THEN** seul le document qui contient les deux termes figure dans les résultats lexicaux

#### Scenario: Aucun terme n'existe
- **GIVEN** un projet indexé où ni `zzalpha` ni `zzbeta` n'existent
- **WHEN** la recherche lexicale reçoit la requête `zzalpha zzbeta`
- **THEN** la recherche lexicale ne rend aucun résultat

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

### Requirement: Un projet indexé avec une autre version d'analyse n'est pas servi
Un projet dont l'index lexical a été construit avec une version d'analyse différente de la version courante SHALL NOT être servi en recherche ni en contexte tant qu'il n'a pas été réindexé, et l'indexation suivante SHALL reconstruire entièrement son index lexical.

#### Scenario: Projet indexé avant la mise à jour
- **GIVEN** un projet `READY` indexé par une version de NEXUS antérieure au changement d'analyse
- **WHEN** la version à jour de NEXUS ouvre la base puis reçoit une recherche sur ce projet
- **THEN** la recherche est refusée avec l'erreur de projet non prêt
- **AND** les fichiers, symboles et relations canoniques du projet sont conservés

#### Scenario: Réindexation après la mise à jour
- **GIVEN** le même projet, non prêt après la mise à jour
- **WHEN** une indexation est demandée sans option de reconstruction
- **THEN** l'index lexical est reconstruit entièrement, porte la version d'analyse courante, et le projet redevient `READY`

#### Scenario: Index restauré d'une autre version
- **GIVEN** un projet `READY` dont le répertoire d'index lexical a été remplacé par un index sans version d'analyse
- **WHEN** une indexation incrémentale est demandée
- **THEN** l'index lexical est reconstruit entièrement

#### Scenario: Lecture d'un index d'une autre version
- **GIVEN** un projet `READY` dont l'index lexical porte une autre version d'analyse que la version courante
- **WHEN** une recherche, un contexte ou une demande fédérée qui l'inclut est reçu
- **THEN** la demande est refusée avec l'erreur de projet non prêt, et le message du cœur demande de réindexer
- **AND** après une indexation sans option de reconstruction, la même demande est servie

#### Scenario: Index à la version courante
- **GIVEN** un projet `READY` dont l'index lexical porte la version d'analyse courante
- **WHEN** une indexation incrémentale est demandée sans fichier modifié
- **THEN** aucun document n'est réécrit dans l'index lexical
