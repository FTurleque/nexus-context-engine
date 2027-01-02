# Notes de version

Ce que chaque version apporte, ce qu'elle change et ce qu'il faut faire en l'installant.

## 0.4.1

### À faire après la mise à niveau

La recherche et le contexte sont refusés pour chaque projet tant qu'il n'est pas réindexé.

1. Arrêter NEXUS et les assistants qui l'utilisent, puis copier le dossier `NEXUS_HOME` ([emplacement](quickstart.md#où-sont-les-données) ; en Docker, le volume `/data/nexus`).
2. Installer la nouvelle version.
3. Lancer `nexus project list`, puis `nexus index <projet>` pour chaque projet.
4. Cette indexation efface les analyses JDT LS et MINOS. Pour les projets qui s'en servaient, relancer `nexus index <projet> --deep-java`, puis réimporter l'export par `nexus minos-import`.

Pour revenir à la 0.4.0, restaurer la copie de `NEXUS_HOME`.

### Apports

**Sécurité**

- La lecture du statut et des diffs Git ne lance aucune commande définie par le dépôt indexé. Un fichier soumis à un filtre Git est omis du contexte, avec un diagnostic.
- La redaction couvre davantage de formes de secrets, et les diffs Git sont masqués à partir des fichiers complets. Les [limites connues](../developer/secret-redaction.md#limites-déclarées-de-la-politique-v15) sont publiées.
- Les fichiers dont le nom annonce des mots de passe, des jetons ou des identifiants ne sont plus indexés.

## 0.4.0

### À faire après la mise à niveau

La recherche et le contexte sont refusés pour chaque projet tant qu'il n'est pas réindexé.

1. Arrêter NEXUS et les assistants qui l'utilisent, puis copier le dossier `NEXUS_HOME` ([emplacement](quickstart.md#où-sont-les-données) ; en Docker, le volume `/data/nexus`).
2. Installer la nouvelle version.
3. Lancer `nexus project list`, puis `nexus index <projet>` pour chaque projet.
4. Cette indexation efface les analyses JDT LS et MINOS. Pour les projets qui s'en servaient, relancer `nexus index <projet> --deep-java`, puis réimporter l'export par `nexus minos-import`. Un index SCIP présent dans le projet est relu seul.

Avec la recherche sémantique, l'étape 3 recalcule tous les vecteurs : prévoir du temps. Pour revenir à la 0.3.1, restaurer la copie de `NEXUS_HOME`.

### Apports

**Recherche et contexte**

- Les accents ne comptent plus : `redaction` trouve « Rédaction ». Si aucun fichier ne contient deux mots de la requête, ceux qui en contiennent un sont proposés.
- Les extraits s'ouvrent sur les lignes les plus proches de la demande, et non sur les premières trouvées.
- Une classe Java est rapprochée de ses interfaces, de ses classes parentes et, après une analyse `--deep-java` ou un import MINOS, du code qui l'appelle.
- La recherche sémantique ne s'arrête plus au début des fichiers longs : elle couvre 32 segments par fichier, réglables par `NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE`. Une indexation ne recalcule que les fichiers modifiés.
- Un modèle Ollama remplacé sous le même nom est détecté : NEXUS recalcule les vecteurs au lieu de les mêler aux anciens. Un proxy placé devant Ollama doit laisser passer `GET /api/tags`.
- `--explain` dit en français pourquoi le signal sémantique manque et combien de lignes ont été retenues.
- Le score d'un fichier de test compte pour moitié, sauf si la demande contient le nom du fichier ou de la classe de test, ou se réduit à l'identifiant cherché. Un test peut rester devant le code. Les scores et le contexte d'une même demande changent donc.
- `nexus context-compare` montre ce qui change entre deux contextes (REST : `POST /api/v1/context/compare` ; MCP : `compare_contexts`).

**Projets et index**

- Tout fichier texte est indexé, quel que soit son langage. `nexus inspect` donne le nombre de fichiers par langage.
- Un fichier dont l'accès est refusé (ou, sous Windows, ouvert en exclusivité par un autre programme) et un fichier Java invalide sont signalés sans arrêter l'indexation. Une autre erreur de lecture l'arrête.
- `nexus freshness` dit si un index est périmé ; `nexus project remove` retire un projet et ses index, sans toucher à ses fichiers.
- `nexus symbols` et `nexus usages` cherchent un symbole et ses usages, jusque-là réservés à MCP. Pour un nom d'un ou deux caractères, `usages` exige le nom exact ; `symbols` rend aussi ceux qui commencent ainsi.
- L'API REST offre aussi fraîcheur, retrait, symboles et usages. Un assistant MCP peut réindexer un projet, lire ses statistiques et vérifier sa fraîcheur, mais pas le retirer.
- Les tests sont reconnus selon la règle de nommage de Java, Kotlin, Python, JavaScript et TypeScript.

**Sécurité et fiabilité**

- Les secrets des fichiers de configuration et de déploiement (YAML, JSON, Terraform, Dockerfile) sont masqués. Davantage de fichiers de secrets et leurs copies sont écartés, y compris du contexte Git.
- `--deep-java` sur un projet non approuvé est refusé sans rendre son index inutilisable.
- Une requête MCP illisible n'arrête plus le serveur ; elle reçoit une erreur si son identifiant se lit.
- Sous Windows, un dossier lié refusé ou dont la cible a disparu est ignoré et signalé, y compris dans la recherche des instructions et des skills.
- Un serveur JDT LS bloqué est arrêté dans les délais.
- Sous Linux et macOS, un tube nommé est refusé sans attente.

### Ce qui change

- **Fins de ligne du contexte** : les extraits de fichiers et les instructions et skills écrits en `CRLF` sont servis en `LF`, sous Windows aussi. La sortie texte n’y montre plus `\u000D`, et le contenu JSON ainsi que les tokens estimés peuvent différer de ceux de la 0.3.1 sous Windows.
- **Plus de fichiers indexés** : un projet peut atteindre `NEXUS_MAX_INDEX_TOTAL_BYTES` ([bornes](environment-variables.md)). Écarter le superflu par `.nexusignore`. Les verrous de dépendances et les fichiers minifiés sont écartés d'office.
- **Diagnostics d'indexation** : chaque ligne commence par un code stable, comme `INDEX_FILE_TOO_LARGE`. Adapter un script qui lisait l'ancien texte.
- **Type des documents** : un document trouvé par ses relations a le type `DOCUMENTATION`, et non plus `FILE`.
- **`nexus minos-import`** : au-delà de 128 Mio, le code de sortie est 2, et non plus 1.
- **Ollama** : l'assistant Windows refuse une URL distante en `http://` ou qui contient `^`, comme NEXUS à son démarrage. Passer en HTTPS, ou demander l'[exception HTTP](windows-installation.md).
- **REST et Docker** : un réglage invalide (borne `NEXUS_*`, URL Ollama) empêche désormais le démarrage, avec sa raison dans le journal. Auparavant le service démarrait, le conteneur passait `healthy` et chaque requête répondait 500.
- **Docker** : le Compose transmet les [réglages facultatifs](docker-installation.md#bornes-et-réglages-facultatifs) écrits dans `.env`. L'installateur Windows réécrit `docker\.env` : y remettre ses réglages ensuite.

### Java embarqué

L'installateur, le ZIP Windows et l'image Docker embarquent Java 21.0.13.1. Le ZIP multiplateforme utilise le Java du poste, 21 ou plus récent.

### Limites

- Les dossiers partagés sur le réseau ne sont pas pris en charge.
- Hors de Java et des titres Markdown, les symboles viennent seulement d'un index importé (SCIP ou MINOS).

## 0.3.1

Version corrective du 24 décembre 2026. Ni commande ni format ne change depuis la 0.3.0 : aucune réindexation n'est nécessaire.
