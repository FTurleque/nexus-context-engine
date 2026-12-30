# universal-text-indexing Specification

## Purpose

Définit quels fichiers d'un projet entrent dans l'index de NEXUS : tout fichier texte, quel que soit son langage, reconnu par son contenu et non par son extension, sous les exclusions et les bornes existantes.
Documentation durable : docs/developer/multi-language.md#openspec-universal-text-indexing

## Requirements

### Requirement: Tout fichier texte non exclu est indexé quelle que soit son extension
Un fichier régulier du projet qui n'est écarté par aucune exclusion ni aucune borne, et dont le contenu est du texte, SHALL être indexé : il est persisté, cherchable par la recherche lexicale et utilisable dans un contexte, que son extension soit connue, inconnue ou absente. Les instructions, les profils d'agents et les fichiers sous un répertoire de skills SHALL être indexés sans figurer dans la recherche générique : leur propre parcours les donne au contexte.

#### Scenario: Extension hors de la liste historique
- **GIVEN** un projet qui contient `.github/workflows/ci.yml`, fichier texte
- **WHEN** le projet est indexé puis interrogé avec un terme présent seulement dans ce fichier
- **THEN** ce fichier figure dans les résultats de recherche

#### Scenario: Fichier sans extension
- **GIVEN** un projet qui contient `Dockerfile`, fichier texte sans extension
- **WHEN** le projet est indexé
- **THEN** `Dockerfile` fait partie des fichiers indexés

#### Scenario: Extension inconnue
- **GIVEN** un projet qui contient `notes.xyz`, fichier texte dont l'extension n'est associée à aucun langage
- **WHEN** le projet est indexé
- **THEN** `notes.xyz` fait partie des fichiers indexés

#### Scenario: Fichier servi en contexte
- **GIVEN** un projet indexé qui contient `scripts/deploy.sh`
- **WHEN** un contexte est construit pour une requête dont les termes ne figurent que dans ce fichier
- **THEN** le contexte contient un fragment de `scripts/deploy.sh`

#### Scenario: Script d'un skill
- **GIVEN** un projet qui contient `.claude/skills/deploy/scripts/run.py`, fichier texte
- **WHEN** le projet est indexé puis interrogé avec un terme présent seulement dans ce fichier
- **THEN** ce fichier fait partie des fichiers indexés
- **AND** il ne figure pas dans les résultats de recherche

### Requirement: Un fichier binaire n'est pas indexé
Un fichier dont le contenu contient un octet nul SHALL être tenu pour binaire et ne pas être indexé, sauf s'il commence par une marque d'ordre d'octets UTF-16 et que son texte ne contient pas le caractère U+0000. La construction de contexte SHALL refuser un contenu binaire avec un diagnostic, sans échouer. Les fichiers binaires écartés SHALL être signalés par un diagnostic unique qui donne leur nombre.

#### Scenario: Image
- **GIVEN** un projet qui contient `logo.png`
- **WHEN** le projet est indexé
- **THEN** `logo.png` ne fait pas partie des fichiers indexés

#### Scenario: Diagnostic agrégé
- **GIVEN** un projet qui contient trois fichiers binaires et aucun autre fichier écarté
- **WHEN** le projet est indexé
- **THEN** le rapport d'indexation contient un seul diagnostic sur les fichiers binaires, avec le nombre 3
- **AND** ce diagnostic ne liste pas les chemins

#### Scenario: Texte UTF-16 avec marque d'ordre d'octets
- **GIVEN** un projet qui contient `notes.txt` encodé en UTF-16 avec sa marque d'ordre d'octets
- **WHEN** le projet est indexé puis interrogé avec un mot du fichier
- **THEN** `notes.txt` figure dans les résultats

#### Scenario: Texte UTF-32 avec marque d'ordre d'octets
- **GIVEN** un projet qui contient `notes.txt` encodé en UTF-32 petit-boutiste avec sa marque, dont les deux premiers octets sont ceux d'UTF-16
- **WHEN** le projet est indexé
- **THEN** `notes.txt` ne fait pas partie des fichiers indexés

#### Scenario: Instruction binaire
- **GIVEN** un projet indexé dont `AGENTS.md` contient un octet nul
- **WHEN** un contexte est construit
- **THEN** le contexte est servi sans `AGENTS.md`
- **AND** un diagnostic nomme ce fichier par son chemin relatif

### Requirement: Le texte est décodé par une règle fixe
Le contenu d'un fichier texte SHALL être décodé en UTF-16 quand il en porte la marque d'ordre d'octets, sinon en UTF-8 quand le contenu, marque UTF-8 comprise, est de l'UTF-8 valide, sinon en ISO-8859-1. Les marques SHALL être retirées du texte. L'indexation et la construction de contexte SHALL appliquer la même règle. Les fichiers décodés en ISO-8859-1 SHALL être signalés par un diagnostic unique qui donne leur nombre.

#### Scenario: UTF-8 valide
- **GIVEN** un fichier UTF-8 sans marque d'ordre d'octets qui contient `déploiement`
- **WHEN** le projet est indexé puis interrogé avec `déploiement`
- **THEN** le fichier figure dans les résultats

#### Scenario: Octets non UTF-8
- **GIVEN** un fichier dont un octet `0xE9` isolé rend le contenu invalide en UTF-8
- **WHEN** le projet est indexé
- **THEN** le fichier est indexé, son contenu décodé en ISO-8859-1
- **AND** le rapport d'indexation contient un diagnostic sur les fichiers décodés en ISO-8859-1, avec le nombre 1

#### Scenario: Marque UTF-8 suivie d'octets invalides
- **GIVEN** un fichier qui commence par la marque UTF-8 et contient un octet `0xE9` isolé
- **WHEN** le projet est indexé
- **THEN** son contenu est décodé en ISO-8859-1, sans la marque

#### Scenario: Même contenu à l'indexation et en contexte
- **GIVEN** le même fichier non UTF-8, indexé
- **WHEN** un contexte est construit et retient un fragment de ce fichier
- **THEN** le texte du fragment est celui du décodage ISO-8859-1, sans caractère de remplacement

### Requirement: Le langage d'un fichier vient d'une règle fermée
Le langage d'un fichier indexé SHALL être déterminé, dans cet ordre, par son nom de fichier exact, par son extension, puis par l'interpréteur nommé sur sa première ligne quand elle commence par `#!` ; à défaut, le langage SHALL être `text`. La détection SHALL NOT dépendre du reste du contenu.

#### Scenario: Extension connue
- **GIVEN** le fichier `service/handler.go`
- **WHEN** il est indexé
- **THEN** son langage est `go`

#### Scenario: Nom de fichier exact
- **GIVEN** le fichier `Dockerfile`
- **WHEN** il est indexé
- **THEN** son langage est `dockerfile`

#### Scenario: Interpréteur de première ligne
- **GIVEN** le fichier `bin/release` sans extension, dont la première ligne est `#!/usr/bin/env python3`
- **WHEN** il est indexé
- **THEN** son langage est `python`

#### Scenario: Langage par défaut
- **GIVEN** le fichier texte `notes.xyz`
- **WHEN** il est indexé
- **THEN** son langage est `text`

#### Scenario: Langage ajouté au projet
- **GIVEN** un projet dont le seul fichier Go vient d'être indexé
- **WHEN** la liste des projets est demandée
- **THEN** les langages du projet contiennent `go`

### Requirement: Les exclusions et les bornes existantes précèdent la lecture du contenu
Les règles d'ignore, la liste des fichiers et suffixes sensibles, la taille maximale par fichier et les bornes de scan SHALL être appliquées avant toute lecture du contenu d'un fichier, et un fichier qu'elles écartent SHALL NOT être indexé quel que soit son contenu. La copie d'un fichier sensible, reconnue à sa marque de copie, SHALL être écartée comme lui. Le volume total SHALL être débité des octets lus, au fil de la lecture.

#### Scenario: Fichier sensible au contenu textuel
- **GIVEN** un projet qui contient `.env.production`, fichier texte
- **WHEN** le projet est indexé
- **THEN** `.env.production` ne fait pas partie des fichiers indexés

#### Scenario: Suffixe sensible
- **GIVEN** un projet qui contient `deploy.pem`
- **WHEN** le projet est indexé
- **THEN** `deploy.pem` ne fait pas partie des fichiers indexés

#### Scenario: Copie d'un fichier sensible
- **GIVEN** un projet qui contient `.pgpass.bak`, `id_rsa~` et `build-1.sh`
- **WHEN** le projet est indexé
- **THEN** seul `build-1.sh` fait partie des fichiers indexés

#### Scenario: Fichier au-delà de la taille maximale
- **GIVEN** une taille maximale par fichier de `N` octets et un fichier texte de `N + 1` octets
- **WHEN** le projet est indexé
- **THEN** le fichier n'est pas indexé et le rapport contient le diagnostic de dépassement de taille pour ce chemin

#### Scenario: Fichier à la taille maximale
- **GIVEN** la même limite et un fichier texte de `N` octets exactement
- **WHEN** le projet est indexé
- **THEN** le fichier est indexé

#### Scenario: Fichier ignoré par `.nexusignore`
- **GIVEN** un projet dont `.nexusignore` contient `vendor/` et qui contient `vendor/lib.c`
- **WHEN** le projet est indexé
- **THEN** `vendor/lib.c` ne fait pas partie des fichiers indexés

### Requirement: Le contexte Git applique les exclusions du scan
Le contexte Git SHALL n'inclure ni diff, ni chemin d'historique, d'un fichier que le scan exclut, présent ou supprimé.

#### Scenario: Répertoire remplacé par un fichier
- **GIVEN** un dépôt Git qui suivait `deploy/.pgpass`, où `deploy` est maintenant un fichier texte indexé
- **WHEN** un contexte retient `deploy`
- **THEN** le diff servi ne contient aucune ligne de `deploy/.pgpass`

#### Scenario: Fichier exclu dans l'historique
- **GIVEN** un commit qui modifie `src/OrderService.java` et `infra/client-acme-prod.tfvars`
- **WHEN** un contexte retient `src/OrderService.java`
- **THEN** le contexte cite ce commit sans nommer `infra/client-acme-prod.tfvars`

### Requirement: Les statistiques d'index donnent le nombre de fichiers par langage
La sortie de `inspect` SHALL donner, en plus des totaux existants, le nombre de fichiers indexés par langage, trié par identifiant de langage, avec les mêmes clés sur la CLI en JSON et sur REST.

#### Scenario: Projet polyglotte
- **GIVEN** un projet indexé de deux fichiers `java`, un fichier `yaml` et un fichier `text`
- **WHEN** `inspect` est demandé en JSON par la CLI et par REST
- **THEN** les deux sorties donnent `java` 2, `text` 1 et `yaml` 1, dans cet ordre
- **AND** la somme des nombres par langage est égale au total des fichiers

#### Scenario: Projet non prêt
- **GIVEN** un projet non indexé
- **WHEN** `inspect` est demandé
- **THEN** la commande échoue avec l'erreur de projet non prêt, comme avant ce changement

### Requirement: Une indexation incrémentale ajoute les fichiers nouvellement reconnus
Sur un projet `READY` indexé par une version qui ne reconnaissait pas un fichier, une indexation incrémentale SHALL ajouter ce fichier sans reconstruction complète et sans réécrire les fichiers inchangés.

#### Scenario: Projet indexé avant l'élargissement
- **GIVEN** un projet `READY` indexé quand seul `App.java` était reconnu, et qui contient aussi `ci.yml`
- **WHEN** une indexation est demandée sans option de reconstruction
- **THEN** le rapport compte un fichier modifié ou ajouté, `ci.yml`
- **AND** le rapport n'indique pas de reconstruction complète de l'index lexical
- **AND** `App.java` n'est pas réécrit

### Requirement: Les fichiers sensibles écartés sont comptés
Les fichiers écartés parce que leur chemin est celui d'un fichier sensible SHALL être signalés par un diagnostic unique qui donne leur nombre, sans nom ni chemin.

#### Scenario: Deux fichiers sensibles
- **WHEN** un projet contient `.pgpass` et `credentials (1).json`
- **THEN** le rapport d'indexation contient `fichiers sensibles non indexés : 2`

### Requirement: Les fichiers générés connus sont exclus par défaut
Un fichier dont le nom figure dans la liste intégrée des fichiers générés (verrouillage de dépendances, `*.min.js`, `*.min.css`, `*.map`) SHALL être exclu de l'index, sauf si une négation de `.nexusignore` le réinclut. Les fichiers écartés à ce titre SHALL être signalés par un diagnostic unique qui donne leur nombre, sans chemin.

#### Scenario: Fichier de verrouillage
- **GIVEN** un projet qui contient `package-lock.json` et `package.json`
- **WHEN** le projet est indexé
- **THEN** `package.json` est indexé et `package-lock.json` ne l'est pas

#### Scenario: Réinclusion par le projet
- **GIVEN** le même projet, avec la ligne `!package-lock.json` dans `.nexusignore`
- **WHEN** le projet est indexé
- **THEN** `package-lock.json` est indexé

### Requirement: Un fichier de test est reconnu par son nom selon son langage
Hors des répertoires de test, un fichier source SHALL être classé TEST si son nom sans extension finit par `Test`, `Tests` ou `IT` en Java et Kotlin, commence par `test_` ou finit par `_test` dans un fichier Python `.py`, ou finit par `.test` ou `.spec` en JavaScript et TypeScript, pour toutes les extensions de ces deux langages. La casse compte en Java et Kotlin seulement. Un autre langage SHALL NOT avoir de règle de nom.

#### Scenario: Suffixe IT en Kotlin
- **GIVEN** un projet qui contient `src/main/kotlin/demo/OrderIT.kt`
- **WHEN** le projet est indexé
- **THEN** ce fichier a la catégorie TEST

#### Scenario: Modules JavaScript et TypeScript
- **GIVEN** un projet qui contient `web/a.test.mts`, `web/b.spec.cts`, `web/c.test.mjs` et `web/d.spec.cjs`
- **WHEN** le projet est indexé
- **THEN** les quatre fichiers ont la catégorie TEST

#### Scenario: Nom proche d'un test
- **GIVEN** un projet qui contient `src/main/kotlin/demo/Credit.kt` et `web/latest.mts`
- **WHEN** le projet est indexé
- **THEN** les deux fichiers ont la catégorie SOURCE

#### Scenario: Langage sans règle de nom
- **GIVEN** un projet qui contient `pkg/order_test.go`
- **WHEN** le projet est indexé
- **THEN** ce fichier a la catégorie SOURCE

#### Scenario: Projet indexé avant la règle
- **GIVEN** un projet prêt dont `OrderIT.kt`, inchangé, est enregistré comme SOURCE
- **WHEN** sa fraîcheur est vérifiée, puis une indexation incrémentale est lancée
- **THEN** la vérification signale ce fichier comme modifié
- **AND** l'indexation lui donne la catégorie TEST sans reconstruire les autres fichiers
