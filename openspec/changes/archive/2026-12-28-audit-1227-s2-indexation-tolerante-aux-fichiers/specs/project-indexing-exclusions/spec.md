# Spec Delta

## ADDED Requirements

### Requirement: Une entrée ignorée et illisible n'est pas signalée
Le scan SHALL appliquer les règles d'exclusion à une entrée que le système refuse d'ouvrir avant de la déclarer illisible. Une entrée ignorée MUST NOT produire de diagnostic d'illisibilité ni faire échouer l'indexation. Une entrée générée ou sensible SHALL rester comptée comme telle.

#### Scenario: Répertoire ignoré et illisible
- **GIVEN** un projet dont `.gitignore` contient `pgdata/`, et dont le répertoire `pgdata` est illisible
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, le nombre d'entrées écartées est 0 et aucun diagnostic ne nomme `pgdata`

#### Scenario: Répertoire illisible non ignoré
- **GIVEN** le même projet sans la règle `pgdata/`
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, le nombre d'entrées écartées est 1 et un diagnostic nomme `pgdata`

### Requirement: Un fichier est identifié par son chemin parcouru
Le scan SHALL employer le chemin parcouru depuis la racine pour l'identité d'un fichier, son langage, sa catégorie, les règles d'ignore du projet et ses diagnostics. Les exclusions intégrées et les fichiers sensibles SHALL se juger sur le chemin parcouru et sur le chemin réel. Le chemin réel contrôlé SHALL servir aux seules lectures. Un fichier atteint directement et par une jonction Windows interne au projet SHALL donner deux entrées distinctes.

#### Scenario: Jonction interne au projet
- **GIVEN** sous Windows, un projet qui contient `real/A.java` et une jonction `link` vers `real`
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` et contient `link/A.java` et `real/A.java`, une fois chacun

#### Scenario: Règle du projet sur un des deux chemins
- **GIVEN** le même projet, dont `.nexusignore` contient `real/`
- **WHEN** le projet est indexé
- **THEN** `real/A.java` n'est pas indexé et `link/A.java` l'est

#### Scenario: Fichier d'ignore derrière la jonction
- **GIVEN** le même projet, dont `real/.nexusignore` contient `prive.txt`
- **WHEN** le projet est indexé
- **THEN** ni `real/prive.txt` ni `link/prive.txt` ne sont indexés

#### Scenario: Exclusion intégrée sur le chemin réel
- **GIVEN** le même projet, avec un répertoire `.kube`, un fichier sensible `.docker/config.json`, et une jonction vers chacun de ces deux répertoires
- **WHEN** le projet est indexé
- **THEN** aucun fichier de `.kube` n'est indexé et `config.json` compte comme fichier sensible, par les deux chemins

### Requirement: Un répertoire redirigé hors du projet ou vers un ancêtre est écarté seul
Le scan SHALL écarter une jonction Windows non ignorée dont la cible est hors du projet, ou contient un répertoire déjà traversé pour l'atteindre. Il SHALL la compter parmi les entrées écartées et la nommer par le diagnostic `INDEX_ENTRY_UNSAFE`, sans parcourir sa cible. Les autres fichiers SHALL être indexés et le projet devenir `READY`.

#### Scenario: Jonction vers l'extérieur du projet
- **GIVEN** sous Windows, un projet qui contient `real/A.java` et une jonction `externe` vers un répertoire hors du projet
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, `real/A.java` est indexé et un diagnostic `INDEX_ENTRY_UNSAFE` nomme `externe`

#### Scenario: Jonction vers un de ses ancêtres
- **GIVEN** sous Windows, un projet qui contient `real/A.java` et une jonction `real/boucle` vers `real`
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, `real/A.java` est indexé une fois et un diagnostic `INDEX_ENTRY_UNSAFE` nomme `real/boucle`

#### Scenario: Jonction ignorée
- **GIVEN** le projet du premier scénario, dont `.gitignore` contient `externe/`
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` et aucun diagnostic ne nomme `externe`
