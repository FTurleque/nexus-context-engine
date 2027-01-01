# git-context-discovery Specification

## Purpose
Définit quel dépôt Git peut alimenter le contexte d'un projet, afin que l'historique, les diffs et la configuration Git d'un autre compte n'entrent jamais dans un `ContextBundle`.
Documentation durable : docs/developer/git-context.md#openspec-git-context-discovery

## Requirements

### Requirement: La découverte Git est plafonnée à la racine du projet
Le moteur SHALL retenir sans condition un dépôt Git situé à la racine du projet enregistré. Un dépôt trouvé dans un répertoire parent de la racine SHALL n'être retenu que si son répertoire Git appartient à l'utilisateur qui exécute NEXUS.

#### Scenario: Dépôt à la racine
- **WHEN** le projet enregistré contient son propre répertoire `.git`
- **THEN** le contexte Git (historique récent, état de l'arbre de travail) est produit comme avant

#### Scenario: Sous-module d'un dépôt de l'utilisateur
- **WHEN** le projet enregistré est un sous-répertoire d'un dépôt dont le répertoire Git appartient à l'utilisateur courant
- **THEN** le contexte Git de ce dépôt est produit

#### Scenario: Dépôt parent d'un autre compte
- **WHEN** le projet enregistré n'a pas de `.git` et un répertoire parent contient un dépôt dont le répertoire Git appartient à un autre compte
- **THEN** aucun élément Git (commit, message, diff) n'apparaît dans le contexte et aucune configuration de ce dépôt n'est lue

### Requirement: Un dépôt écarté produit un diagnostic public
Lorsque le contexte Git est ignoré pour cause de propriétaire, le moteur SHALL l'indiquer par un diagnostic stable qui ne contient aucun chemin absolu.

#### Scenario: Diagnostic sans chemin
- **WHEN** le contexte Git d'un projet est ignoré parce que le dépôt parent appartient à un autre compte
- **THEN** le résultat de `explain` ou du contexte porte un diagnostic Git identifiable, sans chemin absolu ni nom de compte

### Requirement: Les trois usages de Git appliquent la même règle
Le contexte Git local, le contexte Git persistant des runtimes longue durée et l'enrichissement par récence SHALL appliquer la même règle de découverte.

#### Scenario: Runtime longue durée
- **WHEN** un runtime MCP ou REST longue durée sert un projet situé sous un dépôt parent d'un autre compte
- **THEN** ni le contexte Git ni le signal de récence n'utilisent ce dépôt

### Requirement: Le contexte Git ne lance aucune commande définie par un dépôt
La production du contexte Git, la validation de son cache et le calcul de récence MUST NOT lancer de commande définie par la configuration, les attributs, les inclusions de configuration ou les hooks d'un dépôt, sous-modules compris. Une tentative SHALL être refusée avant la création du processus. Le refus SHALL retirer seulement le statut et le diff locaux, et produire un diagnostic sans commande, nom de filtre ni chemin.

#### Scenario: Filtre clean dans la configuration du dépôt
- **GIVEN** un dépôt dont `.git/config` définit `filter.x.clean` par une commande qui crée un fichier témoin, et dont `.gitattributes` applique `filter=x` à `A.java`, modifié
- **WHEN** un contexte retient `A.java`, avec puis sans le cache des runtimes longue durée
- **THEN** le fichier témoin n'existe pas
- **AND** le même dépôt, lu avec l'ouverture standard de JGit, crée le fichier témoin

#### Scenario: Filtre apporté par une inclusion
- **GIVEN** le même dépôt, où la section `filter "x"` vient d'un fichier désigné par `include.path`
- **WHEN** un contexte retient `A.java`
- **THEN** le fichier témoin n'existe pas

#### Scenario: Attribut présent seulement dans l'index Git
- **GIVEN** un dépôt dont l'index Git applique `filter=x` à `A.java`, alors que le `.gitattributes` du répertoire de travail ne l'applique plus
- **WHEN** un contexte retient `A.java`
- **THEN** le fichier témoin n'existe pas

#### Scenario: Filtre d'un sous-module
- **GIVEN** un dépôt dont le sous-module `sub` définit un filtre `clean` et contient un fichier filtré modifié
- **WHEN** le statut Git est demandé pour le chemin `sub`
- **THEN** le fichier témoin n'existe pas

#### Scenario: Tentative refusée par le verrou
- **GIVEN** une commande de filtre que JGit tente de lancer malgré l'omission des fichiers filtrés
- **WHEN** le contexte Git est produit
- **THEN** aucun processus n'est créé et l'historique reste servi
- **AND** `gitDiagnostics` contient `contexte Git partiel : statut et diff locaux omis, commande externe refusée`

### Requirement: Un fichier soumis à un filtre Git est omis du statut et du diff
Le contexte Git SHALL omettre du statut, du diff indexé et du diff non indexé tout fichier candidat dont l'attribut Git `filter` a une valeur, dans le répertoire de travail ou dans l'index, que la commande du filtre soit configurée ou non. Il SHALL produire un seul diagnostic avec le nombre de fichiers omis, sans chemin ni nom de filtre. Commits récents, historique, co-changements et récence SHALL rester servis pour ces fichiers.

#### Scenario: Dépôt qui utilise Git LFS
- **GIVEN** un dépôt où `.gitattributes` applique `filter=lfs` à `modele.json` mais pas à `A.java`, tous deux modifiés et candidats
- **WHEN** le contexte Git est produit
- **THEN** le statut et le diff contiennent `A.java` et ne contiennent pas `modele.json`
- **AND** l'historique de `modele.json` est servi
- **AND** `gitDiagnostics` contient `contexte Git partiel : statut et diff locaux omis pour 1 fichier(s) soumis à un filtre Git`

#### Scenario: Tous les candidats sont filtrés
- **GIVEN** un dépôt où les deux seuls fichiers candidats sont soumis à un filtre et où un fichier non candidat est modifié
- **WHEN** le contexte Git est produit
- **THEN** aucun fragment de statut ou de diff n'est servi, y compris pour le fichier non candidat
- **AND** le diagnostic indique 2 fichiers

#### Scenario: Aucun filtre
- **GIVEN** un dépôt dont aucun candidat n'a d'attribut `filter` avec une valeur
- **WHEN** le contexte Git est produit
- **THEN** le statut et le diff sont ceux servis avant ce changement
- **AND** `gitDiagnostics` ne contient aucun diagnostic de filtre
