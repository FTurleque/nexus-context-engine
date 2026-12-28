# Distribution Docker NEXUS

NEXUS 0.3.1 peut être exécuté nativement ou dans Docker. Docker reste **optionnel** et n'est jamais requis pour le mode Windows natif.

Lorsque `Docker` ou `Natif + Docker` est sélectionné dans l'assistant Windows, le setup peut désormais **installer Docker Desktop automatiquement s'il est absent**.

## Docker Desktop sur Windows

Le wizard distingue le runtime NEXUS Docker du moteur Docker nécessaire pour l'exécuter.

Comportement :

```text
Docker/CLI déjà détecté
  -> aucune installation Docker Desktop

Docker/CLI absent
  -> option "Installer automatiquement Docker Desktop s'il est absent"
     cochée par défaut
  -> téléchargement officiel
  -> vérification Authenticode Docker Inc
  -> installation per-user / backend WSL 2
```

Source de téléchargement utilisée par le setup :

```text
https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe
```

Commande d'installation :

```text
Docker Desktop Installer.exe install --user --backend=wsl-2 --quiet
```

NEXUS ne passe **pas** `--accept-license`. La Docker Subscription Service Agreement reste à accepter par l'utilisateur au premier démarrage de Docker Desktop.

Le mode per-user installe normalement Docker Desktop sous :

```text
%LOCALAPPDATA%\Programs\DockerDesktop
```

et ne requiert pas de privilèges administrateur pour l'installation Docker Desktop elle-même. En revanche, la première activation ou mise à jour de WSL 2 peut nécessiter une élévation et éventuellement un redémarrage Windows.

Le setup vérifie l'Authenticode du binaire téléchargé et refuse de l'exécuter si la signature n'est pas valide ou si le signataire n'est pas `Docker Inc`.

Docker Desktop est un prérequis partagé : **la désinstallation de NEXUS ne désinstalle jamais Docker Desktop ni WSL**.

Après une installation Docker Desktop effectuée par NEXUS, Docker Desktop est lancé. Au premier démarrage, l'utilisateur doit accepter les conditions Docker et terminer si nécessaire la préparation WSL 2.

Le script généré `nexus-docker-up.cmd` :

1. cherche `docker` dans le `PATH` ;
2. cherche aussi la CLI dans les emplacements Docker Desktop per-user/all-users ;
3. teste `docker info` ;
4. démarre Docker Desktop si le moteur n'est pas prêt ;
5. attend jusqu'à environ 180 secondes ;
6. lance ensuite `docker compose up -d`.

Si Docker n'est toujours pas prêt, le script sort avec un code d'erreur et peut être relancé après la fin de l'onboarding Docker Desktop/WSL 2.

## Image

L'image contient les mêmes surfaces applicatives que la distribution Windows :

```text
/opt/nexus/lib/nexus-cli.jar
/opt/nexus/lib/nexus-mcp.jar
/opt/nexus/lib/nexus-assistant-clients.jar
/opt/nexus/rest/quarkus-run.jar
/opt/nexus/LICENSE
/opt/nexus/THIRD_PARTY_NOTICES.txt
```

Le processus s'exécute avec un utilisateur non-root UID `10001`.

### Image immuable pour son processus

Les JAR, `/opt/nexus/rest/`, les notices et les scripts `/usr/local/bin/nexus-entrypoint` et `/usr/local/bin/nexus-healthcheck` appartiennent à root : fichiers en `0644`, répertoires et scripts en `0755`. L'UID `10001` ne possède que `/data/nexus` et `/workspace`. Un processus compromis ne peut donc réécrire ni le code ni la sonde, même lancé par `docker run` sans Compose.

L'image porte les labels OCI suivants :

```text
org.opencontainers.image.source    https://github.com/FTurleque/nexus-context-engine
org.opencontainers.image.licenses  LicenseRef-NEXUS-Proprietary
org.opencontainers.image.revision  SHA du commit construit
org.opencontainers.image.version   version du pom.xml
```

`revision` et `version` sont passés par `--build-arg NEXUS_IMAGE_REVISION=...` et `--build-arg NEXUS_IMAGE_VERSION=...`. La CI et `scripts/release/build-docker-image.ps1` les fournissent ; sur un poste installé par le setup Windows, le Compose les lit dans `docker\.env` (`NEXUS_IMAGE_VERSION`, version de l'installeur, et `NEXUS_IMAGE_REVISION`, commit empaqueté s'il est connu). Sans révision, le label `revision` vaut `unknown` : jamais vide, et jamais le label `revision` hérité de l'image de base UBI. Lecture :

```bash
docker inspect --format '{{json .Config.Labels}}' nexus-context-engine:0.3.1
```

### Sonde de santé intégrée

L'image déclare `HEALTHCHECK` sur `/usr/local/bin/nexus-healthcheck`, avec les intervalles du Compose (10 s, délai 5 s, 6 essais, démarrage 20 s). Un conteneur REST lancé par `docker run` passe donc `healthy` sans Compose. La sonde interroge l'écouteur de management du mode REST : un conteneur lancé en mode `cli`, `mcp` ou `assistant` reste dans l'état `starting` puis `unhealthy`, sans conséquence sur son exécution.

### Contexte de build

Chaque Dockerfile a son fichier d'ignore, lu par BuildKit (builder par défaut de Docker Desktop et de la CI) :

| Dockerfile | Contexte | Fichier d'ignore |
|---|---|---|
| `packaging/docker/Dockerfile` | racine du dépôt | `.dockerignore` : exclut `.git`, les `target/`, les fichiers `.env`, les données et espaces de travail locaux, `docs/project/audits/`, les worktrees d'outils |
| `packaging/docker/Dockerfile.runtime` | racine d'installation Windows, ou staging de la CI | `Dockerfile.runtime.dockerignore`, livré à côté : liste d'autorisation (`lib/`, `rest/`, les deux scripts de `docker/`, `LICENSE`, `THIRD_PARTY_NOTICES.txt`) |

`docker/.env` (token REST) et le répertoire de données de la racine d'installation n'entrent donc pas dans le contexte. Un builder classique sans BuildKit ignore `Dockerfile.runtime.dockerignore` : utiliser `docker compose` ou `docker build` avec BuildKit.

## Modes de l'entrypoint

```text
rest       API REST Quarkus, mode par défaut
cli        CLI NEXUS
mcp        serveur MCP JSON-RPC / STDIO
assistant  générateur de configurations assistants
shell      shell de diagnostic
```

Exemples :

```powershell
docker run --rm nexus-context-engine:0.3.1 cli --version --json
docker run --rm -i nexus-context-engine:0.3.1 mcp
docker run --rm nexus-context-engine:0.3.1 assistant generic docker nexus json
```

CLI et MCP ne dépendent pas du contrat de publication REST.

### `docker run` REST en loopback

Un lancement REST manuel en mode `loopback-forward` doit déclarer **explicitement** l'adresse de publication hôte. L'image ne fournit volontairement aucune valeur par défaut pour cette déclaration : le conteneur ne peut pas savoir quelle adresse le daemon Docker a réellement utilisée pour `-p`.

Exemple sûr :

```bash
TOKEN="$(openssl rand -hex 32)"
docker run --rm \
  -e NEXUS_REST_API_TOKEN="$TOKEN" \
  -e NEXUS_DOCKER_HOST_FORWARD_ADDRESS=127.0.0.1 \
  -p 127.0.0.1:8080:8080 \
  nexus-context-engine:0.3.1 rest
```

Les deux valeurs doivent décrire le même déploiement :

```text
NEXUS_DOCKER_HOST_FORWARD_ADDRESS=127.0.0.1
-p 127.0.0.1:8080:8080
```

Ces lancements sont volontairement refusés :

```text
# déclaration absente
docker run ... -p 127.0.0.1:8080:8080 nexus-context-engine:0.3.1 rest

# déclaration distante déguisée en loopback-forward
NEXUS_DOCKER_HOST_FORWARD_ADDRESS=0.0.0.0
-p 0.0.0.0:8080:8080
NEXUS_REST_EXPOSURE_MODE=loopback-forward
```

Attention : `docker run -p 8080:8080 ...` publie généralement sur toutes les interfaces hôte. Il ne doit donc pas être utilisé en `loopback-forward`.

### Exposition distante volontaire

Une exposition distante ne doit pas être présentée comme `loopback-forward`. Elle doit utiliser un mode prévu pour une topologie HTTPS, par exemple `reverse-proxy-https`, avec un reverse proxy TLS de confiance devant NEXUS, un token fort et une allowlist de racines projet.

Exemple de variables NEXUS pour cette topologie :

```text
NEXUS_REST_EXPOSURE_MODE=reverse-proxy-https
NEXUS_REST_API_TOKEN=<au moins 32 octets aléatoires>
NEXUS_REST_ALLOWED_PROJECT_ROOTS=/workspace
```

Le mode d'exposition exprime le contrat de déploiement ; il ne configure pas à lui seul le certificat ou le reverse proxy.

## Construire localement

```powershell
$image = & .\scripts\release\build-docker-image.ps1
```

Image par défaut :

```text
nexus-context-engine:0.3.1
```

Smoke :

```powershell
& .\scripts\release\test-docker-runtime.ps1 `
  -Image "nexus-context-engine:0.3.1" `
  -HostPort 18080
```

Le test vérifie CLI, MCP STDIO, REST loopback positif (sonde embarquée, endpoint métier, état `healthy` du `HEALTHCHECK` de l'image), l'absence de déclaration de forward et le refus d'un forward distant déclaré en `loopback-forward`.

## Persistance

Dans le conteneur :

```text
NEXUS_HOME=/data/nexus
```

Le volume `/data/nexus` doit être persistant.

## Repositories

Le Compose monte la racine choisie en lecture seule :

```text
<Windows path>:/workspace:ro
```

Exemple :

```text
C:/projets:/workspace:ro
```

Docker Desktop doit avoir accès au lecteur concerné.

## REST et ports

Variables :

```text
NEXUS_DOCKER_BIND_ADDRESS
NEXUS_DOCKER_HOST_PORT
NEXUS_DOCKER_CONTAINER_PORT
```

Défauts :

```text
127.0.0.1
8080
8080
```

Mapping :

```text
<bind-address>:<host-port>:<container-port>
```

Le port hôte est celui à changer en priorité.

Le wizard Windows vérifie le **port hôte externe** demandé avant installation. S'il est occupé, il sélectionne automatiquement le premier port TCP libre suivant. Le port interne du conteneur n'est pas sondé sur Windows.

### Contrat `loopback-forward`

À l'intérieur du conteneur, NEXUS écoute volontairement sur `0.0.0.0:8080`. Cette adresse interne ne prouve rien sur l'adresse utilisée par le daemon Docker côté hôte.

Le Compose officiel ferme cette ambiguïté avec une déclaration explicite transmise au conteneur :

```text
NEXUS_DOCKER_BIND_ADDRESS
        │
        ├── ports: <bind>:<host-port>:<container-port>
        └── NEXUS_DOCKER_HOST_FORWARD_ADDRESS=<bind>
```

Le défaut officiel reste `127.0.0.1`. Si `NEXUS_DOCKER_BIND_ADDRESS=0.0.0.0` est configuré tout en conservant `NEXUS_REST_EXPOSURE_MODE=loopback-forward`, NEXUS refuse de démarrer.

Le `.env` généré par le wizard conserve **une seule source de vérité**, `NEXUS_DOCKER_BIND_ADDRESS`. Le Compose dérive lui-même `NEXUS_DOCKER_HOST_FORWARD_ADDRESS`; l'utilisateur n'a pas deux adresses indépendantes à synchroniser.

## REST et token

À l'intérieur de Docker, Quarkus écoute sur `0.0.0.0` pour pouvoir être publié. La politique de sécurité NEXUS exige donc un `NEXUS_REST_API_TOKEN`.

L'assistant Windows génère un token local **cryptographiquement sûr** (BCryptGenRandom, 256 bits, encodé en hexadécimal) si Docker est choisi et que l'utilisateur n'en fournit pas.

Le template Compose est **fail-fast** : `NEXUS_REST_API_TOKEN` y est déclaré obligatoire (`${NEXUS_REST_API_TOKEN:?...}`). En utilisation autonome (hors assistant), `docker compose` refuse donc de démarrer immédiatement et explicitement tant qu'aucun token n'est fourni. Définissez-le dans le fichier `.env` à côté du `docker-compose.yml` :

```dotenv
NEXUS_REST_API_TOKEN=<votre-token>
```

Vous pouvez générer un token robuste avec, par exemple :

```bash
openssl rand -hex 32
```

## Threat model du forward Docker

NEXUS **peut vérifier** depuis le conteneur :

- `NEXUS_RUNTIME=docker` ;
- le mode d'exposition déclaré ;
- la présence et la robustesse du Bearer token ;
- l'allowlist de racines ;
- la déclaration `NEXUS_DOCKER_HOST_FORWARD_ADDRESS` ;
- que cette déclaration est une adresse loopback en mode `loopback-forward`.

NEXUS **ne peut pas introspecter de manière fiable** depuis le conteneur l'adresse de publication réellement choisie par le daemon Docker. Le processus ne peut donc pas prouver cryptographiquement qu'un opérateur manuel n'a pas menti, par exemple en combinant :

```text
NEXUS_DOCKER_HOST_FORWARD_ADDRESS=127.0.0.1
-p 0.0.0.0:8080:8080
```

Le packaging officiel élimine ce mauvais état en utilisant la **même variable** pour le bind Docker et la déclaration transmise au guard. Un lancement manuel qui fournit volontairement une fausse déclaration sort du contrat vérifiable par le processus ; l'administrateur doit garder `-p` et `NEXUS_DOCKER_HOST_FORWARD_ADDRESS` cohérents.

## MCP Docker

MCP reste STDIO. Il n'existe pas de port MCP Docker.

```text
docker exec -i nexus java -jar /opt/nexus/lib/nexus-mcp.jar
```

Cette commande est réutilisée par toutes les intégrations assistants quand le runtime MCP Docker est sélectionné.

## Journaux

Le serveur REST du conteneur journalise sur la sortie du conteneur (`docker logs nexus`). Son niveau se règle avec `quarkus.log.level`, ou la variable `QUARKUS_LOG_LEVEL` ajoutée à la section `environment` du service Compose ; `NEXUS_LOG_LEVEL` ne s'applique pas à REST. Une erreur interne renvoyée au client porte un identifiant `correlationId` que l'on retrouve dans ce journal (voir [`reproduce-and-debug.md`](../developer/reproduce-and-debug.md#openspec-operational-logging)).

Le format est du texte. Un format JSON structuré pour un collecteur de journaux est possible avec l'extension Quarkus `quarkus-logging-json`, qui remplace le format de la console par du JSON (`quarkus.log.console.json.enabled=false` le désactive). NEXUS ne l'embarque pas : elle suppose une image construite avec cette extension.

Le serveur MCP du conteneur lit `NEXUS_LOG_LEVEL` (`ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR`, `OFF`, casse indifférente ; une valeur inconnue produit un avertissement sur stderr et garde le niveau par défaut). Ses journaux restent sur stderr, jamais sur stdout, réservé au protocole. Pour le passer à `docker exec` :

```text
docker exec -i -e NEXUS_LOG_LEVEL=DEBUG nexus java -jar /opt/nexus/lib/nexus-mcp.jar
```

## Intégrations assistants avec Docker

La matrice est identique au mode natif :

- GitHub Copilot CLI ;
- GitHub Copilot JetBrains ;
- Claude CLI / Claude Code ;
- Codex Desktop ;
- client MCP générique.

Exemples générés :

```text
copilot mcp add nexus --tools "*" -- docker exec -i nexus java -jar /opt/nexus/lib/nexus-mcp.jar
claude mcp add --scope user nexus -- docker exec -i nexus java -jar /opt/nexus/lib/nexus-mcp.jar
codex mcp add nexus -- docker exec -i nexus java -jar /opt/nexus/lib/nexus-mcp.jar
```

Assets :

```text
integrations\copilot-jetbrains.mcp.json
integrations\codex-desktop.mcp.toml
integrations\generic-mcp.json
```

Une entrée `nexus` existante est préservée. NEXUS ne gère pas l'authentification Copilot/Claude/Codex.

## Compose

Template :

```text
packaging/docker/docker-compose.yml.template
```

L'assistant Windows génère :

```text
<install>\docker\.env
<install>\docker\docker-compose.yml
<install>\nexus-docker-up.cmd
<install>\nexus-docker-down.cmd
```

Le wizard limite la publication Docker à loopback. Le `.env` généré fixe `NEXUS_REST_EXPOSURE_MODE=loopback-forward`; le Compose dérive la déclaration de forward de `NEXUS_DOCKER_BIND_ADDRESS` et la transmet au conteneur.

### Durcissement d'exécution

Le service `nexus` du Compose déclare :

```yaml
read_only: true
tmpfs:
  - "/tmp:exec,mode=1777"
cap_drop:
  - ALL
security_opt:
  - "no-new-privileges:true"
```

- `read_only: true` : la racine du conteneur est en lecture seule ; NEXUS n'écrit que dans le volume `/data/nexus` et dans `/tmp`.
- `tmpfs: /tmp:exec` : SQLite et JNA y extraient puis chargent leurs bibliothèques natives. Le tmpfs Docker est `noexec` par défaut, ce qui empêcherait ce chargement (erreur `failed to map segment from shared object`, HTTP 500 sur l'API) : l'option `exec` est requise. Le contenu de `/tmp` disparaît à l'arrêt du conteneur.
- `cap_drop: ALL` : aucune capacité Linux ; le processus non-root n'en a pas besoin.
- `no-new-privileges:true` : aucun binaire setuid ne peut élever les privilèges.

Le repository reste monté en lecture seule (`/workspace:ro`) et la sonde du Compose reprend celle de l'image. Le workflow `docker-distribution.yml` démarre ce Compose durci, attend l'état `healthy`, vérifie que le code n'est pas modifiable puis enregistre, indexe et interroge un projet de test.

### Bornes et réglages facultatifs

Le Compose transmet au conteneur les variables ci-dessous si elles figurent dans `.env`. Absentes ou vides, NEXUS garde ses valeurs par défaut.

| Variable | Ce qu'elle règle | Défaut et maximum |
|---|---|---|
| `NEXUS_MAX_INDEX_FILES` | entrées parcourues par projet : fichiers, dossiers et entrées ignorées, pas seulement les fichiers indexés | [corpus](../developer/indexing-corpus-limits.md#limites-par-défaut) |
| `NEXUS_MAX_INDEX_TOTAL_BYTES` | octets lus par projet | [corpus](../developer/indexing-corpus-limits.md#limites-par-défaut) |
| `NEXUS_CONTEXT_DISCOVERY_MAX_VISITED_ENTRIES`, `NEXUS_CONTEXT_DISCOVERY_MAX_CANDIDATES`, `NEXUS_CONTEXT_DISCOVERY_MAX_BYTES`, `NEXUS_CONTEXT_DISCOVERY_MAX_MILLIS` | découverte des instructions et des skills | [découverte native](../developer/native-context-discovery-limits.md) |
| `NEXUS_MAX_CONTEXT_MATERIALIZATION_FILES`, `NEXUS_MAX_CONTEXT_MATERIALIZATION_MILLIS` | lecture des fichiers d'un contexte | [contexte](../developer/context-building.md) |
| `NEXUS_FEDERATION_DEADLINE_SECONDS` | durée d'une requête sur plusieurs projets | [fédération](../developer/large-scale-search.md#vecteur-de-requête-unique-et-échéance-globale) |
| `NEXUS_SEMANTIC_RRF_WEIGHT` | poids de la recherche sémantique dans le classement | [recherche sémantique](../developer/semantic-search.md) |
| `NEXUS_REQUIRE_PRIVATE_STORAGE`, `NEXUS_REQUIRE_STRICT_PATH_IO` | `true` exige un stockage privé et une lecture stricte des chemins, sinon NEXUS refuse | sans objet |
| `NEXUS_LOG_LEVEL` | journaux de la CLI et du serveur MCP lancés dans le conteneur ; sans effet sur l'API REST | sans objet |

```env
NEXUS_MAX_INDEX_FILES=200000
```

Relancez ensuite `docker compose up -d` (ou `nexus-docker-up.cmd`) : le conteneur est recréé avec la nouvelle valeur.

- Une variable de même nom définie dans l'environnement du poste l'emporte sur `docker\.env`. `docker compose config` montre les valeurs retenues, jeton REST compris : ne partagez pas sa sortie.
- Une borne invalide n'arrête pas le conteneur, qui reste `healthy` : l'API répond par une erreur 500 et la raison est dans `docker logs <conteneur>`.

Une réinstallation Windows réécrit tout le fichier `docker\.env` : remettez-y vos réglages.

## Sémantique / Ollama

La recherche sémantique reste désactivée par défaut.

Dans le wizard Windows, le provider n'est pas un champ texte :

```text
[ ] Activer Ollama pour la recherche sémantique
```

Si cochée :

```text
NEXUS_SEMANTIC_PROVIDER=ollama
```

URL par défaut :

```text
http://127.0.0.1:11434
```

Le setup NEXUS peut **installer automatiquement Ollama** (sémantique activée + Ollama absent + option d'installation automatique cochée + signature Authenticode `CN=Ollama Inc.` vérifiée) ; sinon il configure uniquement la connexion. Ollama n'est jamais installé si la sémantique est désactivée, ni réinstallé s'il est déjà présent.

Dans un conteneur, `127.0.0.1` désigne le conteneur lui-même. Pour un Ollama tournant sur l'hôte, gardez l'URL locale (`http://127.0.0.1:11434`) dans `.env` : NEXUS la valide, puis la redirige lui-même vers `host.docker.internal` (`NEXUS_RUNTIME=docker`). Le service Compose déclare `extra_hosts: host.docker.internal:host-gateway` pour rester portable sur Docker Engine Linux.

Un Ollama distant se joint en HTTPS. Une URL `http://` vers un autre hôte, `http://host.docker.internal:11434` compris, est refusée : l'assistant Windows la bloque dès l'installation ; écrite à la main dans `.env`, elle fait répondre l'API par une erreur 500, dont `docker logs` donne la raison, alors que le conteneur reste `healthy`. Pour l'accepter malgré tout, ajoutez à `.env` :

```env
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true
```

Le code indexé et les requêtes circulent alors en clair sur le réseau. Le Compose ne donne jamais cette exception par défaut.

## Récapitulatif Windows avant déploiement Docker

Avant le bouton Installer, le setup affiche la page Ready avec :

- état Docker Desktop/CLI : détecté ou installation automatique prévue ;
- rappel que la licence Docker reste à accepter au premier démarrage ;
- image ;
- conteneur ;
- adresse/ports REST résolus ;
- repository ;
- restart policy ;
- Ollama activé/désactivé ;
- cinq intégrations assistants ;
- runtime MCP choisi ;
- démarrage Docker post-install.

Aucun téléchargement ni installation Docker Desktop n'est lancé avant la validation de ce récapitulatif.

## Désinstallation

La désinstallation NEXUS :

- arrête le Compose NEXUS géré ;
- supprime les fichiers NEXUS installés ;
- conserve `NEXUS_HOME` et les repositories ;
- **conserve Docker Desktop**, même lorsqu'il a été installé par le wizard ;
- conserve WSL ;
- ne retire aucune image ou configuration Docker qui n'appartient pas au déploiement NEXUS géré.

## Publication GHCR

Seul le workflow de release, déclenché par un tag `v*.*.*`, publie dans GHCR :

```text
.github/workflows/release.yml
```

Il pousse l'image qualifiée sous ces tags, avec une attestation de provenance signée par ce workflow :

```text
ghcr.io/fturleque/nexus-context-engine:<version>
ghcr.io/fturleque/nexus-context-engine:latest
```

Le workflow `.github/workflows/docker-distribution.yml` construit et smoke l'image sur les PR concernées et sur `main`, sans rien publier. Il vérifie aussi que le Compose par défaut publie sur `127.0.0.1`, que la déclaration interne correspond au bind, et qu'un Compose explicitement distant en `loopback-forward` est rejeté.

Le setup utilise l'image versionnée par défaut. Vérifier la provenance d'un tag :

```bash
gh attestation verify oci://ghcr.io/fturleque/nexus-context-engine:<version> --repo FTurleque/nexus-context-engine --signer-workflow FTurleque/nexus-context-engine/.github/workflows/release.yml
```
