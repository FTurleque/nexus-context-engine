# project-indexing-pipeline Specification

## Purpose
Définit l'orchestration de l'indexation d'un projet : point d'entrée unique d'écriture, verrouillage, cycle de vie des writers Lucene et construction du service d'indexation.
Documentation durable : docs/developer/indexing-pipeline.md#openspec-project-indexing-pipeline

## Requirements

### Requirement: Toute écriture d'index passe par ProjectIndexingService
Toute écriture d'index d'un projet, y compris l'import d'intelligence de code MINOS, SHALL passer par `ProjectIndexingService` et SHALL appliquer le même verrouillage single-flight et inter-processus que l'indexation.

#### Scenario: Import MINOS pendant une indexation
- **WHEN** un import MINOS est demandé pendant une indexation du même projet
- **THEN** il est refusé comme une indexation concurrente, avec le même diagnostic

#### Scenario: Lecture du payload par la CLI
- **WHEN** la CLI importe un payload MINOS
- **THEN** elle le lit par la façade, avec les mêmes bornes que REST et MCP, sans appeler `MinosCodeIndexImporter` directement

### Requirement: Le service d'indexation exige un gestionnaire de verrou explicite
`ProjectIndexingService` SHALL exposer un seul constructeur public, qui SHALL exiger un `ProjectIndexLockManager` explicite.

#### Scenario: Composition de production
- **WHEN** `NexusApplicationFactory` construit `ProjectIndexingService`
- **THEN** elle fournit le gestionnaire de verrou inter-processus et aucun constructeur public ne retombe sur un verrouillage limité au processus

#### Scenario: Verrouillage limité au processus dans les tests
- **WHEN** un test unitaire sans `NEXUS_HOME` a besoin d'un gestionnaire de verrou limité au processus
- **THEN** il l'obtient de la fabrique de test du service d'indexation, et le code de production n'en expose aucune fabrique publique

### Requirement: Un writer Lucene par indexation, committé à la publication
L'index lexical et l'index sémantique SHALL utiliser un seul `IndexWriter` par indexation, SHALL ne committer qu'à la barrière de publication, et SHALL annuler les écritures non committées si l'indexation échoue.

#### Scenario: Indexation de plusieurs lots
- **WHEN** une indexation publie plus de 128 fichiers, soit plusieurs lots
- **THEN** chaque index n'ouvre qu'un writer et ne committe qu'une fois

#### Scenario: Échec avant publication
- **WHEN** l'indexation échoue après plusieurs lots
- **THEN** les recherches lexicales et sémantiques servent le contenu de la génération précédente

### Requirement: La réindexation sur base peuplée est mesurée
Le benchmark d'échelle SHALL comporter un scénario qui réindexe des fichiers existants par le chemin d'écriture de l'indexation (ouverture de session, mise en attente par lots, publication) sur une base déjà peuplée.

#### Scenario: Profil CI du benchmark
- **WHEN** le benchmark d'échelle s'exécute avec le profil `ci`
- **THEN** il rapporte la durée de réindexation incrémentale et de rebuild sur base peuplée

#### Scenario: Durée de la transaction de publication
- **WHEN** le benchmark de pic mémoire de l'indexation rapporte la durée de transaction d'écriture
- **THEN** cette durée est celle de la publication de la session, mesurée sur des analyses mises en attente

### Requirement: Un échec à la barrière de publication rend le projet à reconstruire
Si la publication canonique échoue après le commit des index dérivés, ou si le commit sémantique échoue après le commit lexical, l'indexation SHALL échouer, SHALL laisser le projet `FAILED` avec la génération canonique précédente et sans analyse en attente, et le passage suivant SHALL reconstruire entièrement le projet.

#### Scenario: Publication canonique en échec après le commit Lucene
- **GIVEN** un projet `READY` à la génération N
- **WHEN** une réindexation commit les index dérivés puis la publication canonique lève une exception
- **THEN** l'indexation échoue avec cette exception et le projet est `FAILED`
- **AND** la génération canonique reste N et aucune analyse en attente ne subsiste pour ce projet

#### Scenario: Commit sémantique en échec après le commit lexical
- **GIVEN** un projet `READY` avec recherche sémantique active
- **WHEN** le commit lexical réussit puis le commit sémantique lève une exception
- **THEN** l'indexation échoue, le projet est `FAILED` et la publication canonique n'a pas lieu
- **AND** la génération canonique est inchangée

#### Scenario: Passage suivant
- **GIVEN** un projet laissé `FAILED` par l'un de ces échecs
- **WHEN** l'indexation suivante réussit
- **THEN** elle reconstruit entièrement le projet et le laisse `READY` avec des index dérivés cohérents avec la génération publiée

#### Scenario: Aucun service avant READY
- **GIVEN** un projet laissé `FAILED` par l'un de ces échecs
- **WHEN** une recherche porte sur ce projet
- **THEN** elle est refusée par la garde de disponibilité sans lire les index dérivés

### Requirement: Le port d'indexation n'écrit les faits canoniques que par session
Le port `IndexRepository` SHALL n'exposer, pour écrire les analyses de fichiers d'un projet, que l'ouverture d'une session d'écriture qui met en attente puis publie ; il SHALL NOT exposer d'écriture directe des analyses.

#### Scenario: Surface du port
- **WHEN** on lit le port `IndexRepository`
- **THEN** il ne déclare aucune méthode qui applique des analyses de fichiers hors d'une session d'écriture

#### Scenario: Écriture dans un test
- **WHEN** un test doit écrire des analyses de fichiers
- **THEN** il passe par l'ouverture d'une session, la mise en attente et la publication

### Requirement: Les index dérivés n'écrivent les documents que par session
Les ports d'index lexical et sémantique SHALL n'exposer, pour écrire les documents d'un projet, que l'ouverture d'une session qui applique des lots puis committe ou annule ; ils SHALL NOT exposer de reconstruction ni d'application de lot hors d'une session, et aucune session de repli qui applique chaque lot immédiatement SHALL NOT exister dans le code de production.

#### Scenario: Surface des ports
- **WHEN** on lit les ports d'index lexical et sémantique
- **THEN** aucune méthode n'écrit de documents hors de l'ouverture d'une session
- **AND** l'ouverture de session n'a pas d'implémentation par défaut dans le port

#### Scenario: Écriture dans un test
- **WHEN** un test doit écrire des documents dans un index lexical ou sémantique
- **THEN** il ouvre une session, applique ses lots et committe, directement ou par une fabrique de test

#### Scenario: Rebuild par session
- **GIVEN** un projet déjà indexé
- **WHEN** une session est ouverte en reconstruction puis committée avec de nouveaux documents
- **THEN** les recherches ne servent que les documents de cette session
- **AND** avant le commit, elles servent le contenu du commit précédent

### Requirement: La provenance d'un index sémantique n'est jamais ignorée
L'ouverture d'une session sémantique SHALL exiger une provenance non nulle, et le commit de la session SHALL persister cette provenance avec les vecteurs ; aucune implémentation par défaut du port SHALL NOT accepter une provenance sans la transmettre.

#### Scenario: Provenance persistée au commit
- **GIVEN** une session sémantique ouverte avec une provenance
- **WHEN** la session est committée
- **THEN** l'index sémantique du projet est compatible avec cette provenance et incompatible avec une autre

#### Scenario: Provenance absente
- **WHEN** une session sémantique est ouverte sans provenance
- **THEN** l'ouverture échoue avec une `NullPointerException` qui nomme la provenance
- **AND** aucun writer n'est ouvert

### Requirement: Le service d'indexation sémantique n'expose que son port
Le service qui implémente le port d'indexation sémantique SHALL NOT exposer de méthode publique d'écriture absente de ce port.

#### Scenario: Méthodes publiques du service
- **WHEN** on compare les méthodes publiques du service d'indexation sémantique à celles du port `SemanticIndexing`
- **THEN** le service n'expose aucune méthode qui reconstruit ou applique un lot hors du port
