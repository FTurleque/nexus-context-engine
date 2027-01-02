# project-indexing-exclusions Specification

## Purpose
Définit les exclusions que le scan de projet applique toujours, avant et indépendamment de `.gitignore` et de `.nexusignore`, afin que le contenu généré, sensible ou dupliqué n'entre jamais dans l'index.
Documentation durable : docs/developer/indexing-pipeline.md#openspec-project-indexing-exclusions

## Requirements

### Requirement: Les worktrees Claude Code sont exclus du scan
Le scan de projet SHALL exclure tout fichier et tout répertoire situé sous un répertoire `.claude/worktrees`, à toute profondeur, sans configuration du projet.

#### Scenario: Worktree à la racine du projet
- **GIVEN** le projet contient `.claude/worktrees/demo/AGENTS.md` et `AGENTS.md`
- **WHEN** le projet est scanné
- **THEN** seul `AGENTS.md` est indexé et aucun chemin sous `.claude/worktrees/` n'apparaît dans les résultats

#### Scenario: Worktree dans un sous-module
- **GIVEN** le projet contient `module/.claude/worktrees/demo/src/App.java`
- **WHEN** le projet est scanné
- **THEN** ce fichier n'est pas indexé

#### Scenario: Aucune règle d'ignore n'est nécessaire
- **GIVEN** le projet n'a ni `.gitignore` ni `.nexusignore` mentionnant `.claude/worktrees`
- **WHEN** le projet est scanné
- **THEN** le worktree est tout de même exclu

### Requirement: L'exclusion ne touche pas le reste de `.claude`
Le scan SHALL continuer à indexer les autres chemins sous `.claude/` (instructions, agents, skills, règles) selon les règles habituelles.

#### Scenario: Skills et instructions voisins
- **GIVEN** le projet contient `.claude/skills/exemple/SKILL.md` et `.claude/worktrees/demo/README.md`
- **WHEN** le projet est scanné
- **THEN** `.claude/skills/exemple/SKILL.md` reste découvrable et `.claude/worktrees/demo/README.md` est exclu

#### Scenario: Nom proche
- **GIVEN** le projet contient `docs/worktrees/guide.md` ou `.claude/worktrees-notes.md`
- **WHEN** le projet est scanné
- **THEN** ces fichiers ne sont pas exclus par cette règle

### Requirement: L'exclusion intégrée n'est pas réversible par les fichiers d'ignore
Une négation dans `.gitignore` ou `.nexusignore` SHALL NOT réintégrer un chemin sous `.claude/worktrees`.

#### Scenario: Négation explicite
- **GIVEN** un `.nexusignore` qui contient `!.claude/worktrees/`
- **WHEN** le projet est scanné
- **THEN** les fichiers du worktree restent exclus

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

### Requirement: Une jonction dont la cible n'existe plus est écartée seule
Le scan SHALL écarter une jonction Windows non ignorée qui ne mène à aucun répertoire (cible absente, boucle, fichier), la compter parmi les entrées écartées et la nommer par le diagnostic `INDEX_ENTRY_UNSAFE`. Les autres fichiers SHALL être indexés et le projet devenir `READY`. Une autre erreur du système SHALL rester un échec.

#### Scenario: Cible supprimée
- **GIVEN** sous Windows, un projet qui contient `real/A.java` et une jonction dont la cible a été supprimée
- **WHEN** le projet est indexé
- **THEN** le projet est `READY`, `real/A.java` est indexé et un diagnostic `INDEX_ENTRY_UNSAFE` nomme la jonction

#### Scenario: Jonction en boucle ou vers un fichier
- **GIVEN** sous Windows, une jonction vers elle-même, deux jonctions croisées et une vers un fichier
- **WHEN** le projet est indexé
- **THEN** le projet est `READY` et un diagnostic `INDEX_ENTRY_UNSAFE` nomme chaque jonction

### Requirement: Un fichier nommé d'après des mots de passe, des jetons ou des identifiants est exclu
Le scan SHALL exclure sans l'ouvrir, quelle que soit la casse et à toute profondeur, un fichier `password`, `passwords`, `pwd`, `token` ou `tokens` sans extension ou en `.txt` ou `.csv`, un fichier `passwords` ou `secret` à extension de données, un fichier `client_secret*.json` et un fichier dont le nom finit par `-credentials.json` ou `_credentials.json`. Une copie SHALL suivre la règle de son original.

#### Scenario: Valeurs nues et exports
- **GIVEN** un projet qui contient `passwords.txt`, `passwords.csv`, `pwd.txt`, `token.txt`, `tokens.csv`, `conf/Secret.yaml`, `gcp-credentials.json`, `client_secret.json`, `client_secret_12.apps.json`, `passwords (1).txt` et `App.java`
- **WHEN** le projet est indexé
- **THEN** seul `App.java` fait partie des fichiers indexés
- **AND** le rapport d'indexation contient `fichiers sensibles non indexés : 10`, sans nom ni chemin

#### Scenario: Noms voisins
- **GIVEN** un projet qui contient `tokens.json`, `tokens.css`, `Token.java`, `passwords.md`, `password-policy.txt`, `secret.md`, `external-secret.yaml`, `use-credentials.ts`, `my-credentials.schema.json` et `pwd.sh`
- **WHEN** le projet est indexé
- **THEN** les dix fichiers font partie des fichiers indexés

#### Scenario: Négation sans effet
- **GIVEN** un `.nexusignore` qui contient `!passwords.txt`
- **WHEN** le projet est indexé
- **THEN** `passwords.txt` ne fait pas partie des fichiers indexés

#### Scenario: Fichier indexé par une version antérieure
- **GIVEN** un projet dont l'index contient `token.txt`, puis une mise à niveau vers cette version
- **WHEN** le projet est réindexé
- **THEN** la recherche ne renvoie plus `token.txt` et l'index structurel ne le contient plus

### Requirement: Les historiques de commandes courants sont exclus
Le scan SHALL exclure sans les ouvrir les fichiers `.rediscli_history`, `fish_history`, `.sqlite_history`, `.node_repl_history` et `.irb_history`, comme les historiques déjà exclus.

#### Scenario: Historiques et voisins
- **GIVEN** un projet qui contient ces cinq fichiers, `history.fish` et `docs/history.md`
- **WHEN** le projet est indexé
- **THEN** seuls `history.fish` et `docs/history.md` font partie des fichiers indexés
