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

### Requirement: Un fichier refusé par son analyseur reste indexé sans symboles
Quand l'analyseur d'un langage refuse un fichier pour sa syntaxe, son nombre de symboles ou d'imports, ou son imbrication, l'indexation SHALL garder le fichier et son document lexical, remplacer ses anciens symboles et relations par une analyse vide, et produire le diagnostic `INDEX_ANALYSIS_REFUSED` avec son chemin relatif et la raison. Le projet SHALL devenir `READY`. L'index obtenu SHALL être le même en reconstruction et en incrémental.

#### Scenario: Syntaxe invalide parmi d'autres fichiers
- **GIVEN** un projet `READY` de deux fichiers Java valides, auquel on ajoute `Casse.java`, dont la syntaxe est invalide
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, les symboles des deux autres fichiers sont trouvés et un mot présent dans `Casse.java` le retrouve
- **AND** le rapport contient un diagnostic `INDEX_ANALYSIS_REFUSED` qui nomme `Casse.java`

#### Scenario: Fichier à la borne de symboles
- **GIVEN** une borne de `N` symboles par fichier et un fichier Java de `N` symboles
- **WHEN** le projet est indexé
- **THEN** les `N` symboles sont indexés, sans diagnostic de refus

#### Scenario: Fichier au-delà de la borne de symboles
- **GIVEN** la même borne et un fichier Java de `N + 1` symboles
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, le fichier est indexé sans symbole et le diagnostic de refus le nomme

#### Scenario: Expression trop imbriquée
- **GIVEN** un fichier Java dont l'imbrication épuise la pile de l'analyseur
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` et le diagnostic de refus nomme le fichier

#### Scenario: Fichier refusé et inchangé
- **GIVEN** un projet `READY` dont `Casse.java` est refusé, et dont seul l'index sémantique est à reconstruire
- **WHEN** le projet est indexé
- **THEN** `Casse.java` entre dans l'index sémantique et le rapport ne contient pas de nouveau diagnostic de refus

#### Scenario: Fichier valide devenu invalide
- **GIVEN** un projet `READY` où `A.java` déclare la classe `Alpha`, puis devient invalide
- **WHEN** le projet est indexé en incrémental, puis reconstruit
- **THEN** le symbole `Alpha` n'est plus trouvé après chacune des deux indexations
- **AND** les fichiers, symboles et relations indexés sont identiques après les deux

### Requirement: Une entrée illisible est écartée sans arrêter l'indexation
Quand le système refuse l'accès à un fichier ou à un répertoire non ignoré, ou qu'un autre processus empêche l'ouverture d'un fichier sous Windows, l'indexation SHALL écarter cette entrée seule, l'ajouter au nombre d'entrées écartées et produire le diagnostic `INDEX_ENTRY_UNREADABLE` avec son chemin relatif. Le projet SHALL devenir `READY` avec les autres fichiers. L'index obtenu SHALL être le même en reconstruction et en incrémental.

#### Scenario: Fichier dont la lecture est refusée
- **GIVEN** un projet de trois fichiers, dont `dump.data`, que le compte NEXUS ne peut pas lire
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` avec deux fichiers, et une entrée écartée
- **AND** le rapport contient un diagnostic `INDEX_ENTRY_UNREADABLE` qui nomme `dump.data`

#### Scenario: Répertoire dont l'ouverture est refusée
- **GIVEN** un projet qui contient `A.java` et un répertoire `pgdata` illisible, non ignoré
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, `A.java` est indexé et un seul diagnostic nomme `pgdata`

#### Scenario: Répertoire listé mais non traversable
- **GIVEN** sous POSIX, un répertoire `data` de deux fichiers, que le compte NEXUS peut lister mais pas traverser
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, le nombre d'entrées écartées est 1 et un seul diagnostic nomme `data`

#### Scenario: Fichier ouvert en exclusivité sous Windows
- **GIVEN** sous Windows, un fichier qu'un autre processus a ouvert sans partage
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` et le diagnostic `INDEX_ENTRY_UNREADABLE` nomme ce fichier

### Requirement: Un fichier indexé devenu illisible est retiré avec un diagnostic
Quand une entrée illisible couvre des fichiers déjà indexés, l'indexation SHALL les retirer de l'index et produire le diagnostic `INDEX_UNREADABLE_REMOVED` avec le chemin de l'entrée et le nombre de fichiers retirés. Ces fichiers SHALL être comptés parmi les fichiers supprimés du rapport.

#### Scenario: Fichier indexé devenu illisible
- **GIVEN** un projet `READY` où `notes.txt` est indexé, puis devient illisible
- **WHEN** le projet est indexé
- **THEN** `notes.txt` n'est plus trouvé, le rapport compte 1 fichier supprimé et le diagnostic indique `notes.txt` et 1 fichier retiré

#### Scenario: Répertoire indexé devenu illisible
- **GIVEN** un projet `READY` où `data` contient deux fichiers indexés, et où `database.txt` est indexé
- **WHEN** `data` devient illisible et que le projet est indexé
- **THEN** le diagnostic indique `data` et 2 fichiers retirés
- **AND** `database.txt` reste indexé

#### Scenario: Fichier redevenu lisible
- **GIVEN** le projet du premier scénario, après cette indexation
- **WHEN** `notes.txt` redevient lisible et que le projet est indexé
- **THEN** `notes.txt` est de nouveau trouvé et aucun diagnostic ne le nomme

### Requirement: Une défaillance du projet entier reste un échec d'indexation
Une racine illisible ou non traversable, un dépassement des bornes de scan, un fichier d'ignore illisible, une erreur de lecture, une erreur de la machine virtuelle et une différence entre les deux scans SHALL faire échouer l'indexation et laisser le projet `FAILED`. Pour une erreur de lecture, la CLI et le journal SHALL nommer le chemin relatif ; REST et MCP SHALL rendre une erreur interne avec un identifiant de corrélation, sans nom de fichier.

#### Scenario: Corpus au-delà de la borne d'entrées
- **GIVEN** une borne de `N` entrées et un projet de `N + 1` entrées, dont une illisible
- **WHEN** le projet est indexé
- **THEN** l'indexation échoue avec le message de corpus trop volumineux et le projet est `FAILED`

#### Scenario: Corpus à la borne d'entrées
- **GIVEN** la même borne et un projet de `N` entrées, dont une illisible
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` et l'entrée illisible est écartée

#### Scenario: Racine listée mais non traversable
- **GIVEN** sous POSIX, un projet `READY` dont la racine peut être listée mais plus traversée
- **WHEN** le projet est indexé
- **THEN** l'indexation échoue, le projet est `FAILED` et les fichiers déjà indexés ne sont pas retirés

#### Scenario: Erreur de lecture du disque
- **GIVEN** un fichier `app/[id]/A.txt` qui s'ouvre, mais dont la lecture échoue
- **WHEN** le projet est indexé
- **THEN** le projet est `FAILED` et l'erreur affichée par la CLI nomme `app/[id]/A.txt`, sans chemin absolu

#### Scenario: Fichier d'ignore illisible
- **GIVEN** un projet dont `sub/.gitignore` est illisible
- **WHEN** le projet est indexé
- **THEN** le projet est `FAILED` et l'erreur nomme `sub/.gitignore`

#### Scenario: Mémoire épuisée pendant une analyse
- **GIVEN** un analyseur dont l'exécution épuise la mémoire de la machine virtuelle
- **WHEN** le projet est indexé
- **THEN** le projet est `FAILED` et l'erreur d'origine est relancée sans être remplacée

#### Scenario: Droits modifiés entre les deux scans
- **GIVEN** un fichier lu au premier scan et illisible au second
- **WHEN** l'indexation compare les deux scans
- **THEN** l'indexation échoue avec le message de repository modifié et le projet est `FAILED`

### Requirement: Un export MINOS trop gros est un argument invalide
L'import MINOS par la CLI SHALL refuser un export de plus de 134 217 728 octets avec le code de sortie 2 et le message français du cœur, et SHALL reconnaître ce refus par le type de l'erreur, sans lire son texte. Une autre erreur de lecture SHALL garder le code 1.

#### Scenario: Export à la borne
- **GIVEN** un export de 134 217 728 octets sur l'entrée standard
- **WHEN** la CLI le lit
- **THEN** la limite de transport ne le refuse pas

#### Scenario: Export au-delà de la borne
- **GIVEN** un export de 134 217 729 octets sur l'entrée standard
- **WHEN** `nexus minos-import` s'exécute
- **THEN** le code de sortie est 2 et le message cite la limite de transport de 128 Mio
- **AND** l'index du projet est inchangé

#### Scenario: Lecture en échec
- **GIVEN** une entrée standard dont la lecture échoue
- **WHEN** `nexus minos-import` s'exécute
- **THEN** le code de sortie est 1

### Requirement: Le port canonique ne lit pas tous les symboles ni toutes les relations d'un projet
Le port de persistance de l'index SHALL NOT déclarer de lecture de symboles ou de relations sans borne de résultats ni liste de chemins. Un test qui vérifie tout le contenu persisté SHALL le lire par une fixture de test.

#### Scenario: Surface du port
- **WHEN** on liste les méthodes d'`IndexRepository` dont le seul paramètre est l'identifiant du projet
- **THEN** aucune ne rend des symboles ou des relations

#### Scenario: Contenu persisté vérifié par un test
- **GIVEN** un projet indexé par un test
- **WHEN** le test lit tous ses symboles et toutes ses relations par la fixture
- **THEN** il obtient les mêmes lignes, dans le même ordre, qu'avant le retrait
