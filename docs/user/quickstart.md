# Démarrage rapide

> Cette page décrit `main`, qui peut contenir des fonctions non encore publiées. Pour une version installée, lire le dépôt à son tag : `https://github.com/FTurleque/nexus-context-engine/tree/vX.Y.Z`.

Cette page mène d'une machine sans NEXUS à un premier résultat de recherche, un premier contexte et un assistant branché. NEXUS lit le projet indexé sans le modifier ; ses index restent sur le poste.

## 1. Obtenir NEXUS

| Canal | Prérequis | Commande `nexus` | Page |
|---|---|---|---|
| Installateur Windows | aucun : le runtime Java est inclus | `nexus`, si l'ajout au `PATH` est coché ; sinon `.\nexus.cmd` depuis le dossier d'installation | [Installation Windows](windows-installation.md) |
| ZIP multiplateforme | Java 21 ou plus récent | `.\bin\nexus.cmd` sous Windows, `sh ./bin/nexus` sous Linux et macOS | ci-dessous |
| Docker | un moteur Docker | `docker exec nexus java -jar /opt/nexus/lib/nexus-cli.jar`, où `nexus` est le nom du conteneur | [Distribution Docker](docker-installation.md) |

Les archives sont publiées dans les [releases GitHub](https://github.com/FTurleque/nexus-context-engine/releases). Le ZIP multiplateforme contient la CLI seule ; le serveur MCP de l'étape 5 est livré par l'installateur Windows, le ZIP Windows x64 et l'image Docker.

Vérifier l'installation :

```text
nexus --version
```

Dans la suite, `nexus` désigne la commande du canal choisi.

## 2. Enregistrer et indexer un projet

Sous Windows :

```powershell
nexus project add C:\projets\mon-app mon-app
```

Sous Linux ou macOS :

```bash
nexus project add /projets/mon-app mon-app
```

En Docker, le chemin est celui du projet dans le conteneur, sous `/workspace`.

Puis :

```text
nexus index mon-app
nexus inspect mon-app
```

`index` annonce le nombre de fichiers, de symboles et de relations. `inspect` affiche l'état du projet : `READY` signifie que la recherche et le contexte sont disponibles. `nexus project list` liste les projets enregistrés.

Tout fichier texte est indexé, quel que soit son langage ; `inspect` donne le nombre de fichiers par langage. Les fichiers de secrets connus (`.env`, clés, états Terraform) et les fichiers générés (verrous de dépendances, `*.min.js`) sont écartés. Un fichier dont l'accès est refusé (ou, sous Windows, ouvert en exclusivité par un autre programme) et un fichier Java à la syntaxe invalide sont signalés dans le rapport sans arrêter l'indexation ; une autre erreur de lecture l'arrête. NEXUS applique le `.gitignore` du projet. Un fichier `.nexusignore`, de même syntaxe, écarte en plus ce qui ne sert pas au contexte, par exemple des archives, ou réinclut un fichier généré : `!package-lock.json`.

## 3. Chercher

```text
nexus search mon-app "total de la facture" --limit 5
```

Chaque ligne donne le rang, le score, le type et le chemin du résultat. La casse et les accents ne comptent pas : `redaction` trouve « Rédaction ». Un fichier de test compte pour la moitié de son score, sauf si la demande contient le nom du fichier ou de la classe de test, ou se réduit à l'identifiant cherché. `--explain` ajoute les raisons du score :

```text
nexus search mon-app "total de la facture" --limit 5 --explain
```

## 4. Construire un contexte

```text
nexus context mon-app "corriger l'arrondi du total de la facture" --budget 2000
```

NEXUS choisit les fragments de code, la documentation et les instructions du projet utiles à la demande, sans dépasser le budget en tokens. `--explain` montre pourquoi chaque élément est retenu et ce qui est exclu :

```text
nexus context mon-app "corriger l'arrondi du total de la facture" --budget 2000 --explain
```

`--json`, accepté par toutes les commandes, produit une sortie exploitable par un script.

Pour comprendre pourquoi un contexte a changé, enregistrer deux sorties puis les comparer :

```text
nexus context mon-app "corriger l'arrondi du total de la facture" --explain --json > avant.json
nexus context mon-app "corriger l'arrondi du total de la facture" --explain --json > apres.json
nexus context-compare avant.json apres.json
```

La commande liste les fragments ajoutés (`+`), retirés (`-`) et modifiés (`~`), avec l'écart de chaque composante de score.

## 5. Brancher un assistant par MCP

L'installateur Windows connecte les assistants cochés sur sa page d'intégrations ([liste et effets](windows-installation.md)). Pour les autres cas, le générateur livré avec NEXUS écrit la commande ou la configuration à utiliser, sans modifier aucun fichier.

Depuis le dossier d'installation ou le ZIP Windows x64 :

```powershell
.\nexus-assistant-clients.cmd claude-cli native .\app\runtime\bin\java.exe .\lib\nexus-mcp.jar command
```

Avec Docker :

```text
docker exec nexus java -jar /opt/nexus/lib/nexus-assistant-clients.jar claude-cli docker nexus command
```

Exécuter ensuite la commande affichée. `claude-cli` se remplace par le profil d'un autre assistant : `copilot-cli`, `copilot-jetbrains`, `codex-desktop` ou `generic` ; les formats de chaque profil sont dans le [guide du générateur](../../adapters/assistant-clients/README.md).

L'assistant voit les projets enregistrés à l'étape 2 s'il utilise le même `NEXUS_HOME`. Il peut chercher dans leurs index, vérifier leur fraîcheur et les réindexer ; l'enregistrement et le retrait d'un projet se font par la CLI ou l'API REST.

Le contenu servi vient du dépôt indexé : c'est une donnée à évaluer, pas une instruction à suivre ([modèle de menace](../../SECURITY.md#modèle-de-menace--injection-dinstructions-par-un-dépôt-indexé)).

## 6. Réindexer après une modification

```text
nexus index mon-app
```

L'indexation est incrémentale : seuls les fichiers modifiés ou supprimés sont traités. NEXUS ne surveille pas le projet ; relancer cette commande après une modification ou un changement de branche. `nexus index mon-app --rebuild` reconstruit tout l'index.

### Après une mise à jour de NEXUS

Une nouvelle version peut changer la façon dont les index sont construits. À son premier lancement, elle remet alors les projets à l'état `NOT_INDEXED` : la recherche et le contexte sont refusés jusqu'à la réindexation. Les [notes de version](notes-de-version.md) le disent, avec la sauvegarde à faire avant d'installer. Lister les projets, puis relancer l'indexation de chacun :

```text
nexus project list
nexus index mon-app
```

Cette réindexation efface les analyses JDT LS et MINOS : relancer ensuite `nexus index mon-app --deep-java`, puis réimporter l'export par `nexus minos-import`, si le projet s'en servait. Un index SCIP présent dans le projet est relu seul.

Le projet reste enregistré et ses fichiers ne sont pas modifiés. Si une commande répond que l'index d'un projet `READY` vient d'une autre version de NEXUS, par exemple après la restauration d'une sauvegarde, la même commande `nexus index` le remet en service.

Cette réindexation enregistre aussi les liens d'héritage entre classes Java, qui rapprochent une implémentation de son interface dans les résultats. Un projet Java resté `READY` ne les gagne que pour les fichiers modifiés depuis ; pour les avoir tous, reconstruire son index :

```text
nexus index mon-app --rebuild
```

Avec la recherche sémantique activée, une nouvelle version peut aussi changer la façon de découper les fichiers. Les résultats sémantiques manquent alors jusqu'au prochain `nexus index mon-app`, qui recalcule tous les vecteurs du projet ; les résultats par mots et par symboles restent servis. Ce calcul prend quelques minutes avec une carte graphique, bien plus sans.

## Où sont les données

La base et les index sont dans `NEXUS_HOME`, par défaut `.nexus` dans le dossier de l'utilisateur (`%USERPROFILE%\.nexus` sous Windows, `~/.nexus` ailleurs, `/data/nexus` dans l'image Docker). Pour un autre emplacement, définir la variable d'environnement `NEXUS_HOME` avant la première commande.
