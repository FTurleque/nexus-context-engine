# container-image-hardening Specification

## Purpose
Définit les propriétés de l'image Docker de NEXUS et de son exécution par le compose officiel : code immuable pour l'UID d'exécution, contexte de build réduit, notices et métadonnées publiées, sonde de santé et privilèges minimaux.
Documentation durable : docs/developer/ci-and-supply-chain.md#openspec-container-image-hardening

## Requirements

### Requirement: Le code de l'image n'est pas modifiable par l'UID d'exécution
Les images construites par `Dockerfile` et `Dockerfile.runtime` SHALL donner à root la propriété de `/opt/nexus` et des scripts de `/usr/local/bin`, et SHALL réserver l'écriture de l'UID 10001 à `/data/nexus` et `/workspace`.

#### Scenario: Écriture refusée sur le code
- **WHEN** un processus de l'UID 10001 teste l'écriture sur `/opt/nexus/lib/nexus-cli.jar` ou `/usr/local/bin/nexus-entrypoint`
- **THEN** le test échoue, et le même test sur `/data/nexus` réussit

#### Scenario: Contrat sur les Dockerfiles
- **WHEN** un `COPY --chown=10001` vers `/opt/nexus` ou `/usr/local/bin` est ajouté à l'un des Dockerfiles
- **THEN** `scripts/release/test-operational-doc-contracts.sh` échoue

### Requirement: Le contexte de build ne contient que les entrées du build
Le build par `Dockerfile` SHALL exclure l'historique Git, les sorties `target/`, les fichiers d'environnement locaux et les données locales ; le build par `Dockerfile.runtime` SHALL n'accepter que les fichiers qu'il copie.

#### Scenario: Historique Git absent de l'étape build
- **WHEN** l'étape `build` de `Dockerfile` est construite depuis la racine du dépôt
- **THEN** `/workspace/.git` n'existe pas dans cette étape et le build Maven réussit

#### Scenario: Fichiers d'installation non copiés dans le contexte runtime
- **WHEN** l'image est reconstruite par le compose depuis une racine d'installation contenant `docker/.env` et un répertoire de données
- **THEN** ni ce fichier ni ce répertoire ne font partie du contexte de build

### Requirement: L'image publie ses notices et ses métadonnées
L'image SHALL contenir `/opt/nexus/LICENSE` et `/opt/nexus/THIRD_PARTY_NOTICES.txt` et SHALL porter les labels `org.opencontainers.image.source`, `org.opencontainers.image.licenses`, `org.opencontainers.image.revision` et `org.opencontainers.image.version`.

#### Scenario: Inspection de l'image construite par la CI
- **WHEN** le workflow `Docker distribution` inspecte l'image construite pour un commit
- **THEN** les deux fichiers sont non vides et `org.opencontainers.image.revision` vaut le SHA du commit

### Requirement: La sonde de santé et les privilèges minimaux sont déclarés
L'image SHALL déclarer un `HEALTHCHECK` qui appelle `/usr/local/bin/nexus-healthcheck`, et le compose officiel SHALL déclarer `read_only: true`, un `tmpfs` sur `/tmp`, `cap_drop: [ALL]` et `security_opt: [no-new-privileges:true]`.

#### Scenario: Conteneur lancé sans compose
- **WHEN** l'image est lancée par `docker run` en mode REST
- **THEN** Docker rapporte un état de santé `healthy` sans configuration supplémentaire

#### Scenario: Conteneur lancé par le compose
- **WHEN** le service est démarré par le compose officiel
- **THEN** la sonde rapporte `UP` alors que la racine du conteneur est en lecture seule et qu'aucune capacité n'est conservée

### Requirement: L'image construite par le compose porte sa version
L'image construite sur le poste par le compose généré par l'installateur SHALL porter dans `org.opencontainers.image.version` la version de NEXUS installée et SHALL NOT laisser ce label vide.

#### Scenario: Construction locale après installation Docker
- **GIVEN** une installation Docker de NEXUS dont le compose construit l'image (`pull_policy: build`)
- **WHEN** l'image est construite par `docker compose build`
- **THEN** `docker inspect` de l'image rend `org.opencontainers.image.version` égal à la version de l'installateur

#### Scenario: Révision inconnue sur le poste
- **WHEN** la construction locale n'a pas accès au SHA du commit source
- **THEN** `org.opencontainers.image.revision` porte la révision écrite par l'installateur au packaging, ou `unknown` ; il n'est jamais une chaîne vide ni la révision héritée de l'image de base

### Requirement: Les images de base sont écrites en clair dans FROM
Chaque instruction `FROM` de `Dockerfile` et `Dockerfile.runtime` qui désigne une image externe SHALL porter son nom, son tag et son digest `sha256` en clair, sans variable. Un contrôle local SHALL échouer sur toute autre forme.

#### Scenario: Image passée par un ARG
- **GIVEN** un Dockerfile qui contient `FROM ${RUNTIME_IMAGE}`
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le fichier et la ligne

#### Scenario: Digest absent
- **GIVEN** un Dockerfile qui contient `FROM eclipse-temurin:21.0.13.1_2-jre-ubi10-minimal`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le fichier, la ligne et le digest manquant

#### Scenario: Dockerfiles du dépôt
- **WHEN** le contrat s'exécute sur les deux Dockerfiles du dépôt
- **THEN** il accepte leurs trois images externes : une pour le build, deux pour l'exécution

### Requirement: Les deux Dockerfiles partent de l'image du Java déclaré
L'image d'exécution de `Dockerfile` et celle de `Dockerfile.runtime` SHALL être identiques, digest compris, et leur tag SHALL correspondre à la version Java déclarée dans `config/tool-integrity.properties`.

#### Scenario: Correspondance entre version et tag
- **GIVEN** une version déclarée `21.0.13.1+2-LTS`
- **WHEN** le contrat lit le tag `21.0.13.1_2-jre-ubi10-minimal`
- **THEN** il l'accepte

#### Scenario: Tag d'une autre version
- **GIVEN** une version déclarée `21.0.13.1+2-LTS` et un tag `21.0.12_8-jre-ubi10-minimal`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en donnant le fichier, le tag lu et la version attendue

#### Scenario: Un seul Dockerfile monté
- **GIVEN** deux Dockerfiles dont les images d'exécution diffèrent par leur tag ou leur digest
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant les deux fichiers

### Requirement: Le compose officiel transmet les variables lues par NEXUS
Le compose officiel SHALL transmettre au conteneur chaque variable `NEXUS_*` lue par le code de production, ou le contrat du conteneur SHALL la nommer dans une liste d'exclusions avec sa raison. Une variable facultative que le compose ne fixe pas SHALL avoir une valeur vide par défaut, pour laisser NEXUS appliquer la sienne.

#### Scenario: Borne réglée dans le fichier .env
- **GIVEN** `NEXUS_MAX_INDEX_FILES=200000` dans `docker\.env`
- **WHEN** on lit la configuration rendue par `docker compose config`
- **THEN** le service `nexus` reçoit `NEXUS_MAX_INDEX_FILES` à `200000`

#### Scenario: Exception Ollama non réglée
- **GIVEN** aucune valeur pour `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA`
- **WHEN** on lit la configuration rendue par `docker compose config`
- **THEN** la variable est vide et NEXUS refuse une URL Ollama HTTP distante

#### Scenario: Variable oubliée
- **GIVEN** une variable `NEXUS_*` lue par le code, absente du compose et des exclusions
- **WHEN** le contrat du conteneur s'exécute
- **THEN** il échoue en nommant la variable

#### Scenario: Exclusion devenue inutile
- **GIVEN** une exclusion dont la variable n'est plus lue par le code, ou est transmise par le compose
- **WHEN** le contrat du conteneur s'exécute
- **THEN** il échoue en nommant l'exclusion à retirer
