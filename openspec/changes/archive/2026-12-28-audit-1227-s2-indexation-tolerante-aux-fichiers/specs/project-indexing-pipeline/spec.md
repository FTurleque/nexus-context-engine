# Spec Delta

## ADDED Requirements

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
