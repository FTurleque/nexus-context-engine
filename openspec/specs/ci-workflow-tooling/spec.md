# ci-workflow-tooling Specification

## Purpose
Définit les règles d'hygiène vérifiables des workflows GitHub Actions du dépôt : épinglage des actions, passage des inputs et du contexte GitHub, jeton des checkouts, bornes de durée, images de runner, JDK des gates requis Linux et filtres de chemins.
Documentation durable : docs/developer/ci-and-supply-chain.md#openspec-ci-workflow-tooling

## Requirements

### Requirement: Les inputs ne sont jamais interpolés dans du shell
Un workflow SHALL NOT placer une expression `${{ inputs.<nom> }}` dans le texte d'un bloc `run:` ; la valeur SHALL être transmise par une variable d'environnement de l'étape ou du job.

#### Scenario: Profil de benchmark
- **WHEN** `scale-benchmark.yml`, `lucene-lifecycle-benchmark.yml` ou `scanner-corpus-benchmark.yml` lit `inputs.profile`
- **THEN** la valeur arrive dans le bloc `run:` par une variable d'environnement et la validation `ci|full` s'applique à cette variable
- **AND** aucune expression `${{ inputs.` ne figure dans le texte d'un bloc `run:` de ces workflows

#### Scenario: Valeur hostile
- **WHEN** un appelant transmet un profil contenant `"` ou `$(...)`
- **THEN** la valeur n'est pas exécutée et l'étape échoue sur la validation du profil
- **AND** aucune valeur de profil n'est écrite dans les sorties de l'étape

#### Scenario: Contrat d'interpolation
- **WHEN** un bloc `run:` d'un workflow contient `${{ inputs.`
- **THEN** `bash .claude/scripts/contracts.sh` échoue en nommant le fichier et la ligne
- **AND** la commande se termine avec un code non nul

### Requirement: Le commentaire de version d'une action concorde avec son SHA
Chaque `uses:` d'une action externe SHALL être épinglé par SHA complet suivi d'un commentaire `# vX.Y.Z` ; un même SHA SHALL porter le même commentaire partout, et une action SHALL n'avoir qu'une version majeure dans l'ensemble des workflows.

#### Scenario: Commentaire divergent
- **GIVEN** deux lignes qui épinglent `actions/upload-artifact` sur le même SHA
- **WHEN** leurs commentaires de version diffèrent
- **THEN** le contrat local échoue
- **AND** le message nomme la ligne en cause et l'autre ligne qui porte l'autre commentaire

#### Scenario: Deux majeures de checkout
- **GIVEN** un workflow qui épingle `actions/checkout` en v4
- **WHEN** un autre workflow l'épingle en v7
- **THEN** le contrat local échoue
- **AND** le message liste chaque version majeure avec son emplacement

#### Scenario: Workflow réutilisable OSV
- **WHEN** `osv-scanner.yml` appelle un workflow réutilisable de `google/osv-scanner-action`
- **THEN** le SHA est celui du commit d'un tag publié et le commentaire est la version de ce tag

#### Scenario: Action référencée par un tag
- **WHEN** un `uses:` d'une action externe désigne un tag ou une branche au lieu d'un SHA complet
- **THEN** le contrat local échoue en indiquant que la référence n'est pas épinglée par un SHA de commit complet

#### Scenario: Commentaire qui n'est pas une version
- **WHEN** un `uses:` épinglé par SHA complet porte un commentaire qui n'est pas une version `vX.Y.Z`
- **THEN** le contrat local échoue en indiquant le commentaire trouvé

### Requirement: Chaque job non réutilisable est borné dans le temps
Tout job qui n'appelle pas un workflow réutilisable SHALL déclarer `timeout-minutes`.

#### Scenario: Gates requis
- **WHEN** on lit les jobs `windows-gate` et `linux-reactor` de `ci.yml`, `analyze` de `codeql.yml` et `validate-release` de `release.yml`
- **THEN** chacun déclare `timeout-minutes`

#### Scenario: Job sans borne
- **WHEN** un job avec `runs-on:` ne déclare pas `timeout-minutes`
- **THEN** le contrat local échoue en nommant le workflow et le job
- **AND** le message indique aussi la ligne du job

#### Scenario: Job appelant un workflow réutilisable
- **WHEN** un job déclare `uses:` d'un workflow réutilisable et aucun `timeout-minutes`
- **THEN** le contrat local ne le signale pas

### Requirement: Les benchmarks tournent sur des images de runner épinglées
Les jobs de benchmark et de qualification de performance SHALL désigner une image de runner versionnée (`ubuntu-24.04`, `windows-2025`) et non un libellé `-latest`.

#### Scenario: Benchmark d'échelle
- **WHEN** on lit `runs-on` du job de `scale-benchmark.yml`
- **THEN** la valeur est une image versionnée

#### Scenario: Matrice multi-OS
- **WHEN** `lucene-lifecycle-benchmark.yml` ou `git-context-cache-qualification.yml` déclare sa matrice d'OS
- **THEN** chaque entrée est une image versionnée

#### Scenario: Libellé -latest refusé
- **WHEN** un job de benchmark déclare `runs-on: ubuntu-latest`
- **THEN** le contrat local échoue en nommant le workflow, la ligne et le job

### Requirement: Le contrôle d'hygiène refuse les formes YAML qu'il ne sait pas lire
Le contrôle d'hygiène des workflows SHALL échouer, en nommant le fichier et la ligne, sur un job en flow mapping, une clé citée parmi celles qu'il contrôle, ou un `run:` sans valeur suivi d'un scalaire simple sur la ligne suivante.

#### Scenario: Job en flow mapping
- **GIVEN** un workflow dont un job s'écrit `b: { runs-on: ubuntu-24.04, steps: [ { run: "echo ${{ inputs.profile }}" } ] }`
- **WHEN** le contrôle d'hygiène s'exécute
- **THEN** il échoue en signalant une forme non prise en charge

#### Scenario: Clé citée
- **GIVEN** un job dont la clé s'écrit `"runs-on"` sans `timeout-minutes`
- **WHEN** le contrôle s'exécute
- **THEN** il échoue en nommant le fichier et la ligne

#### Scenario: run suivi d'un scalaire simple
- **GIVEN** une étape `run:` dont la valeur `echo ${{ inputs.profile }}` est sur la ligne suivante, sans indicateur de bloc
- **WHEN** le contrôle s'exécute
- **THEN** il échoue en signalant l'interpolation ou la forme non prise en charge

### Requirement: Le contrôle d'hygiène couvre les scripts d'actions et les actions composites
Le contrôle des inputs SHALL s'appliquer au paramètre `script:` d'une étape `with:` et aux fichiers `.github/actions/*/action.yml`, en plus des blocs `run:` de `.github/workflows`.

#### Scenario: github-script
- **GIVEN** une étape `actions/github-script` dont `with: script:` contient `${{ inputs.profile }}`
- **WHEN** le contrôle s'exécute
- **THEN** il échoue en nommant le fichier et la ligne

#### Scenario: Action composite
- **GIVEN** une action composite de `.github/actions/` dont un `run:` contient `${{ inputs.model }}`
- **WHEN** le contrôle s'exécute
- **THEN** il échoue en nommant le fichier de l'action

### Requirement: Le SHA épinglé correspond au tag amont annoncé
Un contrôle avec accès réseau SHALL vérifier, pour chaque action externe épinglée, que le SHA désigne le commit du tag amont nommé par le commentaire `# vX.Y.Z`, tag annoté déréférencé compris.

#### Scenario: SHA changé sans le commentaire
- **GIVEN** un `uses:` dont le SHA a changé et dont le commentaire nomme toujours l'ancien tag
- **WHEN** le contrôle des tags amont s'exécute
- **THEN** il échoue en nommant l'action, le SHA, le tag et le commit du tag

#### Scenario: Tag annoté
- **GIVEN** une action dont le tag `vX.Y.Z` est annoté
- **WHEN** le contrôle compare le SHA au commit désigné par le tag déréférencé
- **THEN** il passe si le SHA est ce commit

### Requirement: Le contrôle d'hygiène refuse une clé espacée avant les deux-points
Le contrôle `forms` SHALL échouer, en nommant le fichier et la ligne, sur toute clé de mapping suivie d'un ou plusieurs espaces avant « : » (`run :`, `runs-on :`), élément de séquence compris, hors des lignes de texte d'un bloc `run:` ou `script:`.

#### Scenario: run espacé qui interpole un input
- **GIVEN** un workflow dont une étape s'écrit `- run : echo ${{ inputs.profile }}`
- **WHEN** le contrôle `forms` ou `inputs` s'exécute
- **THEN** il échoue avec le code 1 en signalant une forme non prise en charge sur cette ligne

#### Scenario: runs-on espacé sans timeout
- **GIVEN** un job qui déclare `runs-on : ubuntu-latest` et aucun `timeout-minutes`
- **WHEN** le contrôle `timeouts` s'exécute
- **THEN** il échoue avec le code 1 en nommant le fichier et la ligne

#### Scenario: Texte d'un bloc run
- **GIVEN** une étape `run: |` dont une ligne de script contient `label : valeur`
- **WHEN** le contrôle `forms` s'exécute
- **THEN** cette ligne n'est pas signalée

### Requirement: Le contrôle d'hygiène lit les clés de job à l'indentation de leur corps
Les contrôles d'hygiène SHALL lire les clés d'un job à l'indentation de la première clé de ce job, et le contrôle `forms` SHALL échouer, en nommant le fichier et la ligne, sur une clé placée entre l'indentation de l'identifiant du job et celle de sa première clé.

#### Scenario: Corps de job indenté de 4 sans timeout
- **GIVEN** un job dont toutes les clés sont indentées de 4 espaces sous son identifiant, avec `runs-on:` et sans `timeout-minutes`
- **WHEN** le contrôle `timeouts` s'exécute
- **THEN** il échoue avec le code 1 en nommant le fichier, la ligne et le job

#### Scenario: Clé de job désalignée
- **GIVEN** un job dont la première clé est indentée de 4 espaces sous son identifiant et une clé suivante de 2
- **WHEN** le contrôle `forms` s'exécute
- **THEN** il échoue avec le code 1 en signalant une forme non prise en charge sur la ligne de cette clé

#### Scenario: Corps de job indenté de 2
- **GIVEN** les workflows de `.github/workflows` et les actions de `.github/actions`, dont les corps de job sont indentés de 2
- **WHEN** les contrôles `forms`, `inputs` et `timeouts` s'exécutent
- **THEN** ils se terminent avec le code 0

### Requirement: Aucun checkout ne conserve le jeton dans la configuration Git
Chaque étape `actions/checkout` d'un workflow ou d'une action composite SHALL déclarer `persist-credentials: false` sous `with:`, et le contrôle d'hygiène des workflows SHALL échouer, en nommant le fichier et la ligne, sur une étape `actions/checkout` qui ne le déclare pas ou le déclare à une autre valeur.

#### Scenario: Checkout du job de publication
- **WHEN** on lit l'étape `actions/checkout` du job `publish` de `release.yml`
- **THEN** elle déclare `persist-credentials: false`
- **AND** le job s'authentifie par les variables et commandes explicites de ses étapes, sans jeton lu dans `.git/config`

#### Scenario: Checkout sans la clé
- **GIVEN** un workflow dont une étape `uses: actions/checkout@<sha>` a un bloc `with:` sans `persist-credentials`
- **WHEN** le contrôle d'hygiène des checkouts s'exécute
- **THEN** il se termine avec le code 1 en nommant le fichier et la ligne de l'étape
- **AND** aucun fichier n'est modifié

#### Scenario: Checkout sans bloc with
- **GIVEN** une étape `uses: actions/checkout@<sha>` sans bloc `with:`
- **WHEN** le contrôle d'hygiène des checkouts s'exécute
- **THEN** il se termine avec le code 1 en nommant le fichier et la ligne de l'étape

#### Scenario: Valeur true
- **GIVEN** une étape `actions/checkout` qui déclare `persist-credentials: true`
- **WHEN** le contrôle d'hygiène des checkouts s'exécute
- **THEN** il se termine avec le code 1 en nommant le fichier et la ligne

#### Scenario: Workflows du dépôt
- **WHEN** le contrôle d'hygiène des checkouts s'exécute sur `.github/workflows` et `.github/actions`
- **THEN** il se termine avec le code 0
- **AND** `bash .claude/scripts/contracts.sh` exécute ce contrôle et sa fixture négative

### Requirement: Le contexte GitHub et les sorties d'étape arrivent dans le shell par l'environnement
Un bloc `run:` SHALL NOT contenir d'expression `${{ github.actor }}`, `${{ steps.<id>.outputs.<nom> }}` ni `${{ github.event.pull_request.<champ> }}` ; la valeur SHALL être transmise par une variable d'environnement de l'étape ou du job, et le contrôle d'hygiène SHALL échouer en nommant le fichier et la ligne.

#### Scenario: Connexion au registre de la release
- **WHEN** on lit l'étape de `release.yml` qui exécute `docker login ghcr.io`
- **THEN** le nom d'utilisateur arrive par une variable d'environnement déclarée dans `env:`
- **AND** aucune expression `${{ github.actor }}` ne figure dans le texte du bloc `run:`

#### Scenario: Base de la PR du benchmark d'échelle
- **WHEN** `scale-benchmark.yml` lit le SHA de base de la PR
- **THEN** la valeur arrive dans le bloc `run:` par une variable d'environnement

#### Scenario: Sortie d'étape interpolée
- **GIVEN** un workflow dont un bloc `run:` contient `echo "${{ steps.preflight.outputs.version_exists }}"`
- **WHEN** le contrôle d'hygiène des expressions s'exécute
- **THEN** il se termine avec le code 1 en nommant le fichier et la ligne

#### Scenario: Expression dans env
- **GIVEN** une étape dont le bloc `env:` déclare `DIGEST: ${{ steps.publish.outputs.digest }}` et dont le bloc `run:` lit `"$DIGEST"`
- **WHEN** le contrôle d'hygiène des expressions s'exécute
- **THEN** l'étape n'est pas signalée

### Requirement: Les gates requis Linux tournent sur un JDK et une image épinglés
Les jobs `linux-reactor` de `ci.yml` et `build-sbom` de `osv-scanner.yml` SHALL déclarer une version exacte du JDK (`java-version`), identique à celle du job `windows-gate`, et une image de runner versionnée `ubuntu-NN.NN` ; un contrôle local SHALL échouer, en nommant le workflow, le job et la ligne, sur une version flottante ou un libellé `-latest`.

#### Scenario: Lecture des deux jobs
- **WHEN** on lit `runs-on` et `java-version` des jobs `linux-reactor` et `build-sbom`
- **THEN** `runs-on` vaut `ubuntu-24.04` et `java-version` vaut la version exacte déclarée par `windows-gate`

#### Scenario: JDK flottant
- **GIVEN** une copie de travail où `build-sbom` déclare `java-version: '21'`
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant `osv-scanner.yml`, le job `build-sbom` et la ligne

#### Scenario: Image -latest
- **GIVEN** une copie de travail où `linux-reactor` déclare `runs-on: ubuntu-latest`
- **WHEN** le contrôle des images de runner s'exécute
- **THEN** il échoue en nommant `ci.yml`, la ligne et le job

#### Scenario: Versions divergentes entre gates
- **GIVEN** une copie de travail où `windows-gate` et `linux-reactor` déclarent deux versions exactes différentes
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant les deux jobs et les deux versions

### Requirement: Le filtre de chemins d'un gate couvre le wrapper Maven et son ancre
Les filtres `paths:` `pull_request` et `push` de `docker-distribution.yml` SHALL contenir `mvnw`, `mvnw.cmd`, `.mvn/**`, `config/tool-integrity.properties`, `scripts/release/verify-pinned-checksum.sh` et `scripts/release/ToolArchiveVerifier.java`. Ceux de `windows-installer.yml` et `main-push-windows-installer.yml` SHALL contenir `config/tool-integrity.properties`. Un contrôle local SHALL échouer sur une entrée absente.

#### Scenario: PR qui ne modifie que l'ancre d'intégrité
- **WHEN** une PR vers `main` ne modifie que `config/tool-integrity.properties`
- **THEN** les workflows `docker-distribution.yml` et `windows-installer.yml` se déclenchent

#### Scenario: Push qui ne modifie que le wrapper
- **WHEN** un push sur `main` ne modifie que `mvnw`
- **THEN** `docker-distribution.yml` se déclenche

#### Scenario: Entrée retirée d'un filtre
- **GIVEN** une copie de travail où le filtre `push` de `docker-distribution.yml` ne contient plus `.mvn/**`
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le workflow, l'événement et l'entrée manquante

### Requirement: Le filtre de chemins d'un gate ne contient aucun motif mort
Un filtre `paths:` de `docker-distribution.yml`, `windows-installer.yml` ou `main-push-windows-installer.yml` SHALL NOT contenir de motif dont le premier segment littéral ne désigne aucun fichier ni répertoire suivi par Git, et un contrôle local SHALL échouer en nommant le workflow et le motif.

#### Scenario: Répertoire src absent
- **GIVEN** un filtre qui contient `'src/**'` alors qu'aucun répertoire `src` n'existe à la racine du dépôt
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le workflow et le motif `src/**`

#### Scenario: Filtres du dépôt
- **WHEN** le contrôle des motifs s'exécute sur les trois workflows
- **THEN** il se termine avec le code 0

### Requirement: Chaque étape Java 21 des workflows utilise la version Java déclarée
`config/tool-integrity.properties` SHALL déclarer la version de Java livrée. Chaque `java-version` de version majeure 21, dans un workflow ou une action composite, SHALL être égale à cette déclaration. Un contrôle local SHALL échouer, en nommant le fichier et la ligne, sur une valeur différente, flottante ou illisible.

#### Scenario: Version flottante
- **GIVEN** un workflow qui déclare `java-version: '21'`
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le fichier, la ligne, la valeur lue et la valeur attendue

#### Scenario: Montée partielle
- **GIVEN** une déclaration passée à une nouvelle version et un workflow resté sur l'ancienne version exacte
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant ce workflow et la ligne

#### Scenario: Valeur illisible
- **GIVEN** une étape `actions/setup-java` dont `java-version` est une expression `${{ … }}` ou est remplacée par `java-version-file`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en signalant une forme non prise en charge

#### Scenario: Autre version majeure
- **GIVEN** une étape qui déclare `java-version: '24'`
- **WHEN** le contrat s'exécute
- **THEN** cette étape n'est pas signalée

#### Scenario: Workflows du dépôt
- **WHEN** le contrat s'exécute sur `.github/workflows` et `.github/actions`
- **THEN** il se termine avec le code 0 et annonce un nombre d'étapes Java 21 contrôlées supérieur à zéro

### Requirement: Les livrables qualifiés exécutent la version Java déclarée
La qualification de l'image Docker et celle de la distribution Windows SHALL lire la version du Java embarqué et SHALL échouer si elle diffère de la version déclarée.

#### Scenario: Image Docker
- **WHEN** `docker-distribution.yml` qualifie l'image construite
- **THEN** la propriété `java.runtime.version` lue dans un conteneur de cette image est égale à la version déclarée

#### Scenario: Distribution Windows
- **WHEN** `windows-installer.yml` construit la distribution
- **THEN** la propriété `java.runtime.version` du runtime embarqué est égale à la version déclarée

#### Scenario: Java embarqué différent
- **GIVEN** une image dont le Java n'est pas la version déclarée
- **WHEN** la qualification lit sa version
- **THEN** elle échoue en donnant la version lue et la version attendue
- **AND** l'image qualifiée n'est pas exportée

### Requirement: Un contrôle hebdomadaire signale un Java 21 dépassé
Un workflow planifié chaque semaine SHALL comparer la version Java déclarée à la dernière version Temurin 21 stable publiée par Adoptium, et SHALL échouer si elles diffèrent. Il SHALL NOT être exécuté sur une pull request.

#### Scenario: Version à jour
- **GIVEN** une version déclarée égale à la dernière version publiée
- **WHEN** le contrôle s'exécute
- **THEN** il se termine avec le code 0

#### Scenario: Version dépassée
- **GIVEN** une version déclarée `21.0.12+8-LTS` et une dernière version publiée `21.0.13.1+2-LTS`
- **WHEN** le contrôle s'exécute
- **THEN** il se termine avec le code 1 et donne les deux versions

#### Scenario: Source indisponible
- **WHEN** l'API d'Adoptium ne répond pas ou rend une réponse illisible
- **THEN** le contrôle échoue avec un message distinct de « version dépassée »
- **AND** il n'annonce pas que la version est à jour
