# Installation Windows et assistant de déploiement NEXUS

Ce document décrit le setup Windows NEXUS 0.3.1 et constitue la documentation fonctionnelle de l'assistant de déploiement.

La template exécutable est :

```text
packaging/windows/nexus-installer.iss.template
```

Le contrat exhaustif de chaque écran est :

```text
docs/user/deployment-wizard-template.md
```

## Livrables Windows

La release Windows x64 produit :

```text
target\dist\nexus-context-engine-0.3.1-windows-x64.zip
target\dist\nexus-context-engine-0.3.1-windows-x64.zip.sha256
target\dist\NEXUS-0.3.1-windows-x64-setup.exe
target\dist\NEXUS-0.3.1-windows-x64-setup.exe.sha256
```

Le ZIP et le `setup.exe` ne portent pas de signature Authenticode : au premier lancement, Windows SmartScreen affiche « Windows a protégé votre ordinateur » avec un éditeur inconnu. Pour vérifier que le fichier vient bien de la chaîne de release du projet avant de l'exécuter, contrôler son empreinte avec le `.sha256` publié, ou son attestation de provenance :

```powershell
gh attestation verify .\NEXUS-<version>-windows-x64-setup.exe --repo FTurleque/nexus-context-engine
```

Une fois la vérification faite, cliquer sur « Informations complémentaires » puis « Exécuter quand même ».

Le payload natif embarque son propre runtime Java construit avec `jpackage`. Une JVM système n'est pas requise après installation.

Le payload contient :

```text
app\                         app-image jpackage + runtime Java
lib\nexus-cli.jar             CLI
lib\nexus-mcp.jar             serveur MCP STDIO
lib\nexus-assistant-clients.jar générateur d'intégrations assistants
rest\                        application Quarkus
nexus.cmd                    launcher CLI natif
nexus-mcp.cmd                launcher MCP natif
nexus-rest.cmd               launcher REST natif
nexus-assistant-clients.cmd  launcher générateur assistants
nexus-docker.cmd             CLI dans le conteneur
nexus-docker-mcp.cmd         MCP STDIO via docker exec -i
docker\docker-compose.yml.template
```

## Modes de déploiement

### Natif Windows

- aucun Docker requis ;
- aucune JVM système requise après installation ;
- accès direct aux repositories Windows ;
- MCP local en STDIO.

### Docker

- si Docker Desktop/CLI est déjà présent, il est réutilisé ;
- si Docker est absent, le wizard peut télécharger et installer automatiquement Docker Desktop en mode utilisateur/WSL 2 ;
- image NEXUS configurable ;
- `NEXUS_HOME` persistant ;
- repository monté sous `/workspace:ro` ;
- REST publié sur un port hôte configurable et vérifié avant installation ;
- MCP reste en STDIO via `docker exec -i`.

### Natif + Docker

Les deux runtimes NEXUS sont installés. L'utilisateur choisit ensuite lequel sera utilisé par les intégrations MCP.

Si REST natif et REST Docker sont tous les deux configurés, leurs ports externes ne peuvent pas être identiques : le wizard réserve le port natif et déplace automatiquement le port hôte Docker si nécessaire.

## Dossier d'installation

Défaut :

```text
%LOCALAPPDATA%\Programs\NEXUS
```

Le nom du dossier doit se limiter aux caractères de la page de code ANSI de Windows : les accents français en font partie (`C:\Outils\Instàllé Hélène` convient), pas un caractère comme `Ł` sur un poste configuré en français. Le runtime Java embarqué ne démarre pas depuis un tel dossier ; l'assistant le refuse avec le message « Le dossier d'installation contient un caractère absent de la page de code ANSI de Windows » et reste sur la page du dossier. Si le dossier par défaut est concerné (profil Windows dont le nom contient un tel caractère), choisir un autre dossier, par exemple `C:\NEXUS`. En installation silencieuse, l'installation s'arrête avec le même message.

## Écran 1 — Mode de déploiement

Choix exclusifs :

```text
Natif Windows
Docker
Natif + Docker
```

Le mode natif est sélectionné par défaut.

## Écran 2 — Profil

```text
Recommandé
Personnalisé
```

Le profil recommandé garde les valeurs sûres par défaut. Le profil personnalisé expose les composants natifs et les paramètres runtime avancés.

## Écran 3 — Composants natifs

Visible uniquement en mode natif/both et profil personnalisé.

Choix :

```text
CLI NEXUS                  activé par défaut
Serveur MCP STDIO          activé par défaut
API REST Quarkus           désactivée par défaut
```

Au moins une surface native doit rester sélectionnée.

## Écran 4 — Configuration runtime

Visible en profil personnalisé.

### `NEXUS_HOME`

Défaut :

```text
%USERPROFILE%\.nexus
```

Il est conservé lors de la désinstallation.

Les chemins accentués sont pris en charge, y compris sous un profil Windows accentué (`C:\Users\Hélène`). Un `NEXUS_HOME` accentué placé sous le profil ou sous `%LOCALAPPDATA%` est enregistré dans `config\nexus-native.env.cmd` sous la forme `%USERPROFILE%\…` ou `%LOCALAPPDATA%\…` : sous un profil accentué, la valeur par défaut s'écrit `%USERPROFILE%\.nexus`. Un chemin sans accent est enregistré tel quel. Un dossier accentué saisi ailleurs, par exemple `D:\Données\nexus`, est lu correctement par les lanceurs ouverts dans une console, visible ou non ; un programme qui lancerait `nexus.cmd` sans aucune console ne le lirait pas correctement.

`NEXUS_HOME` et le token REST acceptent tout caractère sauf le retour à la ligne et le guillemet double, que l'assistant refuse avec le message « NEXUS_HOME et le token REST ne peuvent pas contenir de retour à la ligne ni de guillemet double ». L'accent circonflexe `^`, permis dans un nom de profil Windows, est accepté et écrit tel quel.

### REST natif

Défauts :

```text
host = 127.0.0.1
port = 8080
```

Le port doit être compris entre `1` et `65535`.

Lorsque REST natif est activé, NEXUS vérifie la disponibilité du port par une tentative de bind TCP sur l'adresse choisie :

```text
port demandé libre     -> le port est conservé
port demandé occupé    -> recherche du premier port disponible suivant
```

La recherche avance jusqu'à `65535`; si nécessaire elle reprend à `1024`. La valeur finale remplace automatiquement le champ du wizard et c'est cette valeur qui est persistée et affichée dans le récapitulatif final.

Exemple :

```text
8080 occupé
8081 occupé
8082 libre
=> REST natif utilisera 8082
```

Si REST écoute hors loopback, un token est obligatoire.

### Token REST

Sur loopback il peut rester vide. En Docker, le processus interne écoute nécessairement hors loopback ; si aucun token n'est fourni, le setup en génère un pour respecter la politique de sécurité NEXUS.

## Écran 5 — Recherche sémantique

Le provider sémantique n'est **plus saisi dans un champ texte libre**.

Le wizard propose une case unique :

```text
[ ] Activer Ollama pour la recherche sémantique
```

Défaut : désactivé.

Lorsque la case est cochée :

```text
NEXUS_SEMANTIC_PROVIDER=ollama
```

Lorsque la case est décochée :

```text
NEXUS_SEMANTIC_PROVIDER=
```

Important : le setup peut **installer automatiquement Ollama** sur Windows, mais **uniquement** si toutes les conditions suivantes sont réunies : la recherche sémantique est activée explicitement, aucun Ollama n'est détecté, et l'option d'installation automatique est cochée. Le binaire est alors téléchargé depuis le domaine officiel `ollama.com` et **sa signature Authenticode (CN=Ollama Inc.) est vérifiée avant exécution** ; toute signature absente, invalide ou d'un autre signataire annule l'installation (fail-closed, aucun fallback). Si l'installation automatique est décochée, le setup se contente de configurer la connexion et Ollama doit déjà être installé ou accessible. NEXUS ne télécharge jamais Ollama quand la sémantique est désactivée et ne le réinstalle jamais s'il est déjà présent.

## Écran 6 — Configuration Ollama

Visible uniquement si :

```text
Ollama activé + profil Personnalisé
```

URL par défaut :

```text
http://127.0.0.1:11434
```

En profil recommandé, cocher Ollama conserve cette URL sans afficher l'écran avancé.

En Docker, gardez l'URL locale si Ollama tourne sur le poste : NEXUS la redirige lui-même vers `host.docker.internal`.

L'assistant applique la règle du démarrage de NEXUS :

| URL | Verdict |
|---|---|
| `http://` vers `localhost`, `[::1]` ou une adresse `127.x.y.z` | acceptée |
| `https://` vers n'importe quel hôte | acceptée |
| `http://` vers un autre hôte, `host.docker.internal` compris | refusée, sauf exception |
| identifiants dans l'URL, autre schéma, espace, `^` ou autre caractère non encodé | refusée |

L'URL est contrôlée sur cet écran, puis avant d'installer : une URL reprise de l'installation précédente est donc vérifiée même en profil recommandé et en installation silencieuse. En silencieux avec `/SUPPRESSMSGBOXES`, le refus est écrit dans le journal (`/LOG`) et l'installation s'arrête avec un code de sortie non nul. Si Ollama est désactivé, une URL refusée sans exception n'arrête rien : l'URL par défaut est écrite à sa place, et le journal le signale.

**Exception HTTP.** Pour garder un Ollama distant en HTTP, définissez `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true` avant de lancer l'installateur :

```powershell
$env:NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA = 'true'
.\NEXUS-<version>-windows-x64-setup.exe
```

Le code indexé et les requêtes circulent alors en clair sur le réseau. L'assistant écrit la variable dans `config\nexus-native.env.cmd`, dans `docker\.env` et dans les entrées MCP natives des clients, seulement si l'URL en a besoin.

**Réinstallation bloquée** par une ancienne URL HTTP distante : passez-la en HTTPS dans le profil personnalisé, ou définissez la variable avant de relancer l'installateur.

## Écran 7 — Docker Desktop

Visible uniquement lorsqu'un mode Docker est sélectionné **et qu'aucun runtime Docker n'est détecté**.

Option :

```text
[x] Installer automatiquement Docker Desktop s'il est absent
```

Cette option est cochée par défaut.

Si elle reste cochée, après validation de la page **Ready to Install** et clic sur Installer, NEXUS :

1. télécharge l'installateur x64 officiel depuis :

   ```text
   https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe
   ```

2. vérifie la signature Authenticode ; le statut doit être valide et le certificat doit être signé pour `Docker Inc` ;
3. exécute :

   ```text
   Docker Desktop Installer.exe install --user --backend=wsl-2 --quiet
   ```

4. vérifie qu'un runtime Docker est ensuite détectable ;
5. lance Docker Desktop après l'installation NEXUS.

Le setup ne passe volontairement **pas** `--accept-license`. NEXUS ne doit pas accepter la Docker Subscription Service Agreement à la place de l'utilisateur. Au premier lancement Docker Desktop, l'utilisateur doit accepter les conditions Docker pour démarrer le moteur.

Une fenêtre le rappelle à la fin de l'installation. En installation silencieuse (`/SILENT` ou `/VERYSILENT`), elle n'est jamais affichée, avec ou sans `/SUPPRESSMSGBOXES` : le lancement de Docker Desktop est écrit dans le journal (`/LOG`) et l'installation se termine sans attendre. Les conditions Docker restent à accepter au premier démarrage de Docker Desktop, dans la session de l'utilisateur.

Le mode Docker Desktop per-user cible normalement :

```text
%LOCALAPPDATA%\Programs\DockerDesktop
```

L'installation Docker Desktop elle-même ne nécessite normalement pas de droits administrateur dans ce mode. En revanche, l'activation ou la mise à jour initiale de WSL 2 peut nécessiter une élévation et éventuellement un redémarrage.

Si l'installation automatique est décochée alors qu'aucun runtime Docker n'existe, le wizard bloque la poursuite du mode Docker.

Docker Desktop est considéré comme un **prérequis partagé** : le désinstalleur NEXUS ne le supprime jamais.

## Écran 8 — Configuration Docker

Visible dès que Docker est sélectionné.

Valeurs par défaut :

```text
Image                ghcr.io/fturleque/nexus-context-engine:<version de l'installeur>
Conteneur            nexus-context-engine
Adresse hôte         127.0.0.1
Port REST hôte       8080
Port REST conteneur  8080
Repository           %USERPROFILE%
Restart policy       unless-stopped
```

Lors d'une réinstallation ou d'une mise à jour, le wizard reprend les valeurs de l'installation précédente, sauf l'image officielle `ghcr.io/fturleque/nexus-context-engine` : elle passe toujours à la version de l'installeur. Une image personnalisée (autre registre ou dépôt) est conservée telle quelle.

Le port hôte est entièrement personnalisable. Avant de quitter l'écran, le wizard tente réellement de réserver temporairement ce port TCP sur l'adresse hôte choisie. S'il est déjà utilisé, il teste automatiquement les ports suivants jusqu'à trouver le premier disponible, met le champ à jour et informe l'utilisateur du changement. Il garde le port demandé quand c'est le conteneur NEXUS de l'installation précédente qui le publie déjà (`docker port`) : ce conteneur est recréé par l'installation et reprend son port.

Exemple :

```text
Port demandé : 8080
8080 occupé
8081 occupé
8082 disponible
=> Port REST hôte retenu : 8082
```

En mode `Natif + Docker`, si le REST natif utilise déjà `8080`, Docker ne pourra pas reprendre `8080` même s'il est encore libre au niveau OS au moment du wizard : ce port est considéré comme réservé au runtime natif et Docker reçoit le premier autre port disponible.

Il est généralement préférable de conserver `8080` dans le conteneur et de changer uniquement le port hôte. Le **port REST interne du conteneur n'est pas testé sur Windows**, car il appartient à l'espace réseau du conteneur.

Exemples :

```text
127.0.0.1:9080  -> container:8080
127.0.0.1:18080 -> container:8080
```

Le repository choisi est monté :

```text
<chemin Windows> -> /workspace:ro
```

Les données du conteneur (`/data/nexus`) vivent dans le volume Docker nommé `nexus-context-engine-data`, distinct du `NEXUS_HOME` natif. Un dossier Windows monté dans un conteneur refuse le `chmod` avec lequel NEXUS rend son stockage privé, et une base SQLite ne se partage pas sans risque entre Windows et Linux. Les projets indexés en natif ne sont donc pas visibles du conteneur, et inversement. Le volume est conservé à la désinstallation ; `docker volume rm nexus-context-engine-data` le supprime.

Une URL Ollama de bouclage (`http://127.0.0.1:11434`) est écrite telle quelle dans le `.env` : NEXUS la valide puis la redirige lui-même vers `host.docker.internal`.

L'installation réécrit entièrement `docker\.env` : remettez après une réinstallation les réglages ajoutés à la main ([bornes réglables](docker-installation.md#bornes-et-réglages-facultatifs)).

Le repository et `NEXUS_HOME` (écran 4, dont la valeur par défaut dérive du profil même quand cet écran est sauté) sont refusés s'ils contiennent un retour à la ligne ou un guillemet double, avec le message « Les chemins générés ne peuvent pas contenir de retour à la ligne ni de guillemet double ». Un profil dont le nom contient `^`, par exemple `C:\Users\a^b`, est accepté : le `.env` reçoit `NEXUS_REPOSITORY_BIND='C:/Users/a^b'`.

En installation silencieuse (`/VERYSILENT`), ajouter `/SUPPRESSMSGBOXES` : les refus et les avis de port des écrans de l'assistant sont alors écrits dans le journal (`/LOG`) sans fenêtre, et un refus arrête l'installation avec un code de sortie non nul. Sans `/SUPPRESSMSGBOXES`, la fenêtre du message reste affichée et attend une réponse. L'avis de fin d'installation de Docker Desktop (écran 7) n'est, lui, jamais affiché en installation silencieuse.

### Démarrage Docker généré

`nexus-docker-up.cmd` ne dépend pas uniquement du `PATH` courant. Il recherche aussi la CLI Docker Desktop dans les emplacements per-user et all-users.

Avant `docker compose up -d`, le script :

1. teste `docker info` ;
2. démarre Docker Desktop si nécessaire ;
3. attend le moteur jusqu'à environ 180 secondes ;
4. lance le Compose NEXUS lorsque le moteur est prêt.

Si l'onboarding Docker Desktop/WSL 2 n'est pas terminé dans ce délai, le script se termine avec un code non nul et peut être relancé ensuite.

## Écran 9 — Clients IA

À l'arrivée sur l'écran, le setup lance une détection (une dizaine de secondes) et affiche une ligne par client, avec son état en dessous :

| État affiché | Case | Effet |
|---|---|---|
| `Détecté` | active, décochée | cochez-la pour connecter NEXUS à ce client |
| `Détecté — déjà configuré` | cochée, grisée | le client déclare déjà un serveur MCP `nexus` : le setup n'y touche pas |
| `Non disponible — …` | grisée | le client est absent ; la raison est indiquée |

La détection lit la configuration de chaque client sans la modifier. Pour une CLI, elle vérifie aussi que la commande `mcp` répond, avec un délai maximal de 5 secondes par appel. Si la détection échoue, toutes les cases restent actives : chaque script de connexion vérifie lui-même la présence du client pendant l'installation.

Une entrée `nexus` existante n'est jamais écrasée. Pour faire pointer un client vers une nouvelle installation, supprimez d'abord son entrée `nexus`, puis relancez le setup. Quand une entrée existante lance NEXUS (sa commande mentionne `nexus-mcp.cmd` ou `nexus-mcp.jar`), le setup se l'attribue : la désinstallation la retirera comme une entrée qu'il a écrite. Une entrée `nexus` qui lance un autre programme reste à son propriétaire.

| Ligne | Connexion faite par le setup | Script généré |
|---|---|---|
| GitHub Copilot CLI | `copilot mcp add nexus --tools "*" -- <commande MCP NEXUS>` | `connect-copilot-cli.cmd` |
| GitHub Copilot — JetBrains / IntelliJ | entrée `nexus` (schéma `servers`) dans `%LOCALAPPDATA%\github-copilot\intellij\mcp.json` | `connect-copilot-jetbrains.cmd`, plus `copilot-jetbrains.mcp.json` pour un import manuel |
| Claude Code (CLI) | `claude mcp add --scope user nexus -- <commande MCP NEXUS>` ; la CLI est cherchée dans le `PATH`, puis dans la copie embarquée par Claude Desktop | `connect-claude-cli.cmd` |
| Claude Desktop | entrée `nexus` dans `mcpServers` de chaque `claude_desktop_config.json` présent : dossier de l'installation Microsoft Store et `%APPDATA%\Claude`, une machine pouvant garder les deux | `connect-claude-desktop.cmd` |
| OpenAI Codex CLI | `codex mcp add nexus -- <commande MCP NEXUS>` | `connect-codex-cli.cmd` |
| OpenAI Codex Desktop | bloc `[mcp_servers.nexus]` entre `# BEGIN NEXUS-MCP` et `# END NEXUS-MCP` dans `~/.codex/config.toml` | `connect-codex-desktop.cmd`, plus `codex-desktop.mcp.toml` |
| Autre client MCP | aucune ; fichier à importer dans le client | `generic-mcp.json` (schéma `mcpServers`) |

Les scripts sont générés dans `{installation}\integrations\` et peuvent être relancés après l'installation.

Les fichiers JSON des clients (Copilot JetBrains `mcp.json`, Claude Desktop `claude_desktop_config.json`) sont lus et réécrits en UTF-8 sans BOM : les autres entrées, chemins accentués compris, restent identiques. Avant de réécrire un fichier existant, le script en garde une copie exacte dans le même dossier, `<fichier>.nexus-backup-<aaaaMMjjHHmmss>`, puis remplace le fichier en une opération. Ces copies ne sont jamais supprimées par NEXUS ; effacez-les une fois la connexion vérifiée. Relancer un script sur un client déjà connecté ne réécrit rien et ne crée pas de copie.

Un fichier qui ne se lit pas comme un objet JSON, ou dont la section `servers` ou `mcpServers` n'est pas un objet, n'est jamais modifié : le script se termine avec le code 1 et la ligne du client passe en échec. Avec plusieurs `claude_desktop_config.json`, le script les lit tous avant d'en écrire un : un seul fichier illisible les laisse tous intacts. Pour connaître le fichier en cause, lancez `{installation}\integrations\connect-claude-desktop.cmd` (ou `connect-copilot-jetbrains.cmd`) : il affiche `NEXUS: Invalid JSON: <chemin>`. Corrigez ce fichier, puis relancez le script.

Codex CLI et Codex Desktop lisent le même fichier `~/.codex/config.toml` : une seule entrée `nexus` sert aux deux. Cocher l'une des deux lignes décoche l'autre.

En mode natif, la commande MCP NEXUS est `{installation}\app\runtime\bin\java.exe --enable-native-access=ALL-UNNAMED -jar {installation}\lib\nexus-mcp.jar`, sans `cmd.exe` : elle démarre aussi depuis un dossier d'installation qui contient une espace (profil `C:\Users\John Doe`) ou un `^`. L'entrée `nexus` porte dans son environnement `NEXUS_HOME` et, s'ils ne sont pas vides, `NEXUS_SEMANTIC_PROVIDER` et `NEXUS_OLLAMA_BASE_URL`, avec les valeurs choisies dans l'assistant : objet `env` des fichiers JSON, table `env` du TOML Codex, options `--env` (Copilot CLI, Codex CLI) ou `-e` (Claude Code). Une modification ultérieure de `config\nexus-native.env.cmd` n'atteint pas ces entrées : supprimer l'entrée `nexus` du client, puis relancer le setup ou le script de connexion. En Docker, la commande est `docker exec -i <conteneur> java -jar /opt/nexus/lib/nexus-mcp.jar`.

Pendant l'installation, sous la barre de copie des fichiers, chaque étape de configuration a sa propre barre : configuration NEXUS, scripts d'intégration, lancement de Docker Desktop s'il vient d'être installé, puis un client coché par ligne. Une barre animée signale l'étape en cours. Une barre pleine verte signale une étape terminée, jaune une entrée `nexus` déjà présente, rouge un échec (client introuvable ou code de sortie). Le libellé de la ligne précise le résultat.

Claude Desktop garde sa configuration en mémoire et réécrit `claude_desktop_config.json` à partir de cette copie : une entrée ajoutée pendant qu'il tourne est effacée à sa prochaine sauvegarde. Le setup n'écrit donc dans sa configuration, et ne la nettoie à la désinstallation, qu'une fois Claude Desktop fermé. S'il est ouvert, une fenêtre demande de le quitter (clic droit sur l'icône Claude près de l'horloge, puis Quitter), puis de cliquer sur Réessayer. Annuler laisse Claude Desktop inchangé ; `integrations\connect-claude-desktop.cmd` s'arrête de la même façon (code 30) tant que l'application est ouverte, et peut être relancé une fois Claude Desktop fermé.

En fin d'installation, une fenêtre liste les clients cochés qui n'ont pas pu être connectés. À la désinstallation, le setup retire les entrées `nexus` qu'il a ajoutées ou qu'il s'est attribuées, et aucune autre.

Le profil projet de Claude reste disponible avec `nexus-assistant-clients.cmd`.

### Authentification

NEXUS ne gère aucune authentification Copilot, Claude ou Codex et ne stocke aucun token externe.

## Écran 10 — Runtime MCP en mode Both

Visible uniquement en mode `Natif + Docker`.

Choix :

```text
MCP natif avec Java embarqué
MCP Docker via docker exec -i
```

Ce choix s'applique aux cinq intégrations assistants.

## Dernière étape — Récapitulatif avant installation

La page standard Inno Setup **Ready to Install** est obligatoire et affiche un récapitulatif construit par `UpdateReadyMemo`.

Elle est la dernière étape avant le bouton **Installer**.

Le récapitulatif contient :

- mode Natif / Docker / Both ;
- profil ;
- répertoire d'installation ;
- `NEXUS_HOME` ;
- composants natifs ;
- REST natif et **port externe final vérifié** ;
- ajout au PATH ;
- recherche sémantique désactivée ou Ollama activé ;
- endpoints Ollama réellement retenus par runtime (URL Native, et `host.docker.internal` côté Docker) ;
- action Ollama annoncée avant installation : détecté / installation automatique après vérification Authenticode / absent sans installation automatique ;
- état Docker Desktop/CLI : déjà détecté ou installation automatique prévue ;
- rappel que la licence Docker reste à accepter par l'utilisateur lorsqu'une installation Docker Desktop est prévue ;
- image Docker ;
- conteneur ;
- bind et **port hôte Docker final vérifié** ;
- port REST interne du conteneur ;
- repository ;
- restart policy ;
- démarrage Docker post-install ;
- GitHub Copilot CLI ;
- GitHub Copilot JetBrains ;
- Claude CLI / Claude Code ;
- Codex Desktop ;
- MCP générique ;
- runtime MCP utilisé par ces intégrations.

Exemple :

```text
RÉCAPITULATIF NEXUS

Mode : Natif + Docker
Profil : Personnalisé
NEXUS_HOME : C:\Users\<user>\.nexus

Docker :
  - Docker Desktop : sera téléchargé depuis desktop.docker.com et installé en mode utilisateur (WSL 2)
  - La licence Docker devra être acceptée par l'utilisateur au premier démarrage.
  - Image : ghcr.io/fturleque/nexus-context-engine:0.3.1
  - REST : 127.0.0.1:8081 -> conteneur:8080

Recherche sémantique : Ollama ACTIVÉ
  - URL (Natif) : http://127.0.0.1:11434
  - URL (Docker) : http://host.docker.internal:11434
  - Ollama : sera TÉLÉCHARGÉ depuis ollama.com puis INSTALLÉ (signature Authenticode vérifiée) avant NEXUS.

Assistants MCP :
  - GitHub Copilot CLI
  - GitHub Copilot JetBrains
  - Claude CLI / Claude Code
  - Codex Desktop
  - Client MCP générique
  - Runtime MCP : Natif / Java embarqué
```

Aucun téléchargement Docker Desktop, aucune configuration externe et aucun fichier applicatif n'est installé avant la confirmation de cette page.

## Fichiers générés

### Natif

```text
{installation}\config\nexus-native.env.cmd
```

Variables :

```text
NEXUS_HOME
NEXUS_REST_HOST
NEXUS_REST_PORT
NEXUS_REST_API_TOKEN
NEXUS_SEMANTIC_PROVIDER
NEXUS_OLLAMA_BASE_URL
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA   (seulement pour un Ollama distant en HTTP accepté par exception)
```

`NEXUS_REST_PORT` contient le port externe final retenu après vérification de disponibilité.

`nexus.cmd`, `nexus-mcp.cmd`, `nexus-assistant-clients.cmd` et `nexus-rest.cmd` chargent ce fichier quel que soit le dossier d'installation, y compris un dossier qui contient `^` (dossier par défaut sous un profil `C:\Users\a^b`), quand ils sont démarrés comme processus ou appelés sans `call`, et lancent leur programme depuis le dossier courant de l'appelant. Les entrées MCP natives des clients ne passent pas par `nexus-mcp.cmd` : elles reçoivent ces valeurs dans leur propre environnement (voir « Écran 9 — Clients IA »). Si le fichier existe mais que son dossier `config` ne peut pas être ouvert, le lanceur s'arrête avec le code 1 et le message `NEXUS: cannot load "<installation>\config\nexus-native.env.cmd"` sur la sortie d'erreur, sans lancer le programme : corriger les droits du dossier ou réinstaller. Sans ce fichier (distribution portable), les lanceurs gardent leurs valeurs par défaut, `127.0.0.1` et `8080` pour `nexus-rest.cmd`.

### Docker

```text
{installation}\docker\.env
{installation}\docker\docker-compose.yml
{installation}\nexus-docker-up.cmd
{installation}\nexus-docker-down.cmd
```

Variables principales :

```text
NEXUS_DOCKER_IMAGE
NEXUS_DOCKER_CONTAINER
NEXUS_DOCKER_RESTART_POLICY
NEXUS_DOCKER_BIND_ADDRESS
NEXUS_DOCKER_HOST_PORT
NEXUS_DOCKER_CONTAINER_PORT
NEXUS_HOME_BIND
NEXUS_REPOSITORY_BIND
NEXUS_SEMANTIC_PROVIDER
NEXUS_OLLAMA_BASE_URL
NEXUS_REST_API_TOKEN
NEXUS_IMAGE_VERSION
NEXUS_IMAGE_REVISION
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA   (seulement pour un Ollama distant en HTTP accepté par exception)
```

`NEXUS_IMAGE_VERSION` (version de l'installeur) et `NEXUS_IMAGE_REVISION` (commit empaqueté, absent s'il n'était pas connu) deviennent les labels OCI `version` et `revision` de l'image quand elle est construite sur le poste ; sans révision, le label `revision` vaut `unknown`.

`NEXUS_DOCKER_HOST_PORT` contient le port hôte final retenu après vérification ; il peut donc différer du port initialement demandé. `NEXUS_DOCKER_CONTAINER_PORT` reste la valeur interne explicitement choisie.

### Assistants

Selon les choix :

```text
integrations\connect-copilot-cli.cmd
integrations\connect-copilot-jetbrains.cmd
integrations\copilot-jetbrains.mcp.json
integrations\connect-claude-cli.cmd
integrations\connect-claude-desktop.cmd
integrations\connect-codex-cli.cmd
integrations\connect-codex-desktop.cmd
integrations\codex-desktop.mcp.toml
integrations\generic-mcp.json
```

## MCP Docker et ports

MCP n'a aucun port Docker :

```text
client IA -> STDIO -> docker exec -i -> NexusMcpServer
```

Seule l'API REST utilise un mapping TCP.

## Journalisation

Le niveau des journaux de la CLI et du serveur MCP se règle par la variable d'environnement `NEXUS_LOG_LEVEL`. L'assistant ne la génère pas : elle est facultative et s'ajoute au besoin.

| Valeur (casse indifférente) | Effet |
|---|---|
| `ALL`, `TRACE`, `DEBUG` | enregistrements détaillés, dont ceux des dépendances (SDK MCP, JGit) |
| `INFO` | niveau par défaut de la plateforme Java |
| `WARNING`, `ERROR` | avertissements et erreurs seulement |
| `OFF` | aucun journal |

Sans variable, le niveau reste celui par défaut. Une valeur inconnue n'empêche jamais le démarrage : NEXUS écrit un avertissement qui rappelle les valeurs acceptées sur la sortie d'erreur et garde le niveau par défaut.

Les journaux sont écrits sur la sortie d'erreur (stderr), jamais sur la sortie standard : la sortie de la CLI (`--json` compris) et le protocole du serveur MCP restent intacts. Sans la variable, seuls les avertissements et les erreurs sont écrits : les messages d'information du SDK MCP et de JGit n'apparaissent qu'avec une valeur explicite (`INFO`, `DEBUG`…). Pour activer le débogage d'un client MCP, ajouter `NEXUS_LOG_LEVEL` à l'environnement de l'entrée `nexus` du client (objet `env` des fichiers JSON, table `env` de `codex-desktop.mcp.toml`) ; pour une commande de CLI, le poser dans la session :

```powershell
$env:NEXUS_LOG_LEVEL = 'DEBUG'
nexus context mon-projet "ma requête" --json 2> nexus-debug.log
```

Les journaux ne sont pas expurgés : les erreurs internes y portent leur exception complète (chemins absolus compris), et aux niveaux `DEBUG`, `TRACE` et `ALL` les journaux des dépendances (SDK MCP, JGit) deviennent visibles et peuvent contenir des charges de requêtes. Réservez ces niveaux au diagnostic et ne partagez pas ces journaux sans les relire ; les clients MCP conservent souvent le stderr du serveur dans leurs propres fichiers de journal.

Côté REST, le niveau se règle avec `quarkus.log.level` ou la variable `QUARKUS_LOG_LEVEL` ; `NEXUS_LOG_LEVEL` ne s'applique pas. Pour rapprocher une erreur renvoyée d'une trace du journal, voir l'identifiant `correlationId` décrit dans [`reproduce-and-debug.md`](../developer/reproduce-and-debug.md#openspec-operational-logging).

## PATH Windows

La tâche :

```text
Ajouter NEXUS au PATH de l'utilisateur
```

est proposée lorsque le mode natif est installé.

L'entrée gérée est mémorisée sous :

```text
HKCU\Software\FTurleque\NEXUS\ManagedPath
```

La désinstallation retire uniquement cette entrée.

## Upgrade / reconfiguration

Les principaux choix sont persistés sous :

```text
HKCU\Software\FTurleque\NEXUS
```

Sont notamment conservés :

- mode de déploiement ;
- `NEXUS_HOME` ;
- paramètres REST et ports résolus ;
- état Ollama + URL ;
- préférence d'installation automatique Docker Desktop ;
- information qu'une installation Docker Desktop a été déclenchée par NEXUS ;
- image et conteneur Docker ;
- ports ;
- repository ;
- restart policy.

## Désinstallation

La désinstallation :

- arrête le Compose NEXUS géré ;
- retire l'entrée PATH gérée ;
- retire les entrées `nexus` des clients IA que le setup a ajoutées ou s'est attribuées (celles qui lancent NEXUS), et aucune autre, avec la même lecture UTF-8 et la même copie `<fichier>.nexus-backup-<aaaaMMjjHHmmss>` avant réécriture ; un fichier JSON illisible est laissé tel quel, son entrée `nexus` comprise, les autres fichiers du client étant nettoyés ; le setup garde alors la trace du client, et une désinstallation ultérieure réessaie (journal de désinstallation, option `/LOG`) ;
- supprime les fichiers applicatifs ;
- conserve `NEXUS_HOME` ;
- conserve les repositories utilisateur ;
- **ne désinstalle jamais Docker Desktop**, même si NEXUS l'a installé ;
- ne désinstalle pas WSL ;
- ne désinstalle pas Ollama ;
- ne supprime pas les configurations MCP qui n'ont pas été créées par NEXUS.

## Construire localement

Prérequis :

- Windows x64 ;
- `JAVA_HOME` vers JDK 21+ ;
- Inno Setup 7 (le script peut le préparer si nécessaire).

Distribution :

```powershell
.\scripts\release\build-windows-distribution.ps1
```

EXE :

```powershell
.\scripts\release\build-windows-installer.ps1
```

Setup produit :

```text
target\dist\NEXUS-0.3.1-windows-x64-setup.exe
```

Smoke install/uninstall :

```powershell
$setup = (Resolve-Path '.\target\dist\NEXUS-0.3.1-windows-x64-setup.exe').Path
.\scripts\release\test-windows-installer.ps1 -Setup $setup
```

Le smoke standard reste en mode natif et ne télécharge jamais Docker Desktop.

## Docker local

```powershell
$image = & .\scripts\release\build-docker-image.ps1
& .\scripts\release\test-docker-runtime.ps1 -Image $image -HostPort 18080
```
