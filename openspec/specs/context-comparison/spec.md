# context-comparison Specification

## Purpose
Permet de comprendre pourquoi un contexte a changé : compare deux sorties JSON de contexte fournies par l'appelant, sans lire l'index ni rien conserver.
Documentation durable : docs/developer/context-building.md#openspec-context-comparison

## Requirements

### Requirement: Deux sorties de contexte fournies par l'appelant sont comparées sans état
La comparaison SHALL porter sur deux documents JSON de contexte fournis par l'appelant, nommés `before` et `after`. Elle SHALL NOT lire l'index, le registre des projets ni un fichier de projet, et SHALL NOT conserver les documents ni le résultat.

#### Scenario: Comparaison sans installation préalable
- **GIVEN** deux sorties de contexte et un `NEXUS_HOME` qui n'existe pas
- **WHEN** la CLI les compare
- **THEN** la comparaison réussit avec le code 0
- **AND** `NEXUS_HOME` n'est pas créé

#### Scenario: Projet inconnu du registre
- **GIVEN** deux contextes d'un projet qui n'est plus enregistré
- **WHEN** ils sont comparés par REST ou par MCP
- **THEN** la comparaison réussit
- **AND** aucune donnée n'est écrite

#### Scenario: Deux contextes identiques
- **WHEN** une sortie construite avec `explain` est comparée à elle-même
- **THEN** `changed` vaut `false`, aucun élément n'est ajouté, retiré ou modifié et `notCompared` est vide

### Requirement: La comparaison a le même contrat sur la CLI, REST et MCP
La comparaison SHALL être exposée par une commande CLI, un endpoint REST et un outil MCP qui rendent les mêmes clés dans le même ordre et refusent les mêmes documents. Un document produit par un canal SHALL être accepté par les deux autres.

#### Scenario: Même résultat sur les trois canaux
- **GIVEN** deux sorties de contexte
- **WHEN** elles sont comparées par la CLI en JSON, par REST et par MCP
- **THEN** les trois réponses sont identiques, hors la clé `command` de la CLI

#### Scenario: Document produit par la CLI
- **GIVEN** une sortie de `nexus context --json`, qui commence par la clé `command`
- **WHEN** elle est comparée à la sortie REST de la même demande
- **THEN** la clé `command` n'est ni un changement ni un champ inconnu

#### Scenario: Différences trouvées
- **WHEN** la CLI compare deux contextes différents
- **THEN** le code de sortie est 0

### Requirement: Un document qui n'est pas une sortie de contexte est refusé
Un document sans `items`, sans `project` ni `projects`, dont un élément n'a ni `type` ni `path`, dont une valeur n'a pas le type du contrat, ou dont un chemin n'est pas relatif SHALL être refusé comme requête invalide, sans résultat partiel. Un contexte simple et un contexte fédéré SHALL NOT être comparés entre eux.

#### Scenario: Sortie de recherche
- **WHEN** une sortie de `search` est fournie comme `after`
- **THEN** la demande est refusée : CLI code 2, REST `400` avec `bad_request`, MCP résultat en erreur
- **AND** aucune comparaison partielle n'est rendue

#### Scenario: Contexte simple et contexte fédéré
- **WHEN** `before` est un contexte simple et `after` un contexte fédéré
- **THEN** la demande est refusée comme requête invalide

#### Scenario: Valeur du mauvais type
- **WHEN** le `score` d'un élément est une chaîne
- **THEN** la demande est refusée comme requête invalide
- **AND** le message de la CLI nomme le document et le champ, sans recopier la valeur

#### Scenario: Chemin absolu
- **WHEN** un élément porte le chemin `/home/user/App.java`
- **THEN** la demande est refusée comme requête invalide et la réponse ne contient pas ce chemin

### Requirement: La taille des deux documents est bornée avant désérialisation
La taille cumulée des deux documents SHALL être bornée à 1 048 576 octets, borne existante d'un corps REST et d'une trame MCP. La CLI SHALL la vérifier avant toute désérialisation ; REST et MCP SHALL garder leur borne de transport, enveloppe comprise.

#### Scenario: Deux fichiers à la borne
- **GIVEN** deux fichiers valides qui totalisent exactement 1 048 576 octets
- **WHEN** la CLI les compare
- **THEN** la comparaison est rendue

#### Scenario: Deux fichiers au-delà de la borne
- **GIVEN** deux fichiers qui totalisent 1 048 577 octets
- **WHEN** la CLI les compare
- **THEN** elle échoue avec le code 2 et un message qui donne la borne
- **AND** aucun document n'est désérialisé

#### Scenario: Corps REST au-delà de la borne
- **WHEN** le corps de la demande REST dépasse 1 048 576 octets
- **THEN** REST répond `413` et la comparaison n'est pas appelée

### Requirement: La structure d'un document est bornée avant la comparaison
Un document qui dépasse 16 niveaux, racine comprise, ou 100 000 valeurs au total SHALL être refusé comme requête invalide avant tout appariement.

#### Scenario: Nombre de valeurs à la borne
- **GIVEN** un document valide de 100 000 valeurs
- **WHEN** il est comparé à lui-même
- **THEN** la comparaison est rendue

#### Scenario: Nombre de valeurs au-delà de la borne
- **GIVEN** un document de 100 001 valeurs
- **WHEN** il est comparé
- **THEN** la demande est refusée comme requête invalide

#### Scenario: Profondeur
- **GIVEN** un document de 16 niveaux, racine comprise, dont le plus profond est sous un champ inconnu, puis le même avec 17
- **WHEN** chacun est comparé
- **THEN** le premier est accepté et le second refusé

### Requirement: Chaque élément est apparié au plus une fois selon un ordre fixe
Les éléments des deux contextes SHALL être appariés dans le même projet et le même chemin, dans cet ordre : même type, symbole et plage ; même symbole ; même contenu ; plages qui se chevauchent. À égalité, la ligne de début, la ligne de fin puis le rang SHALL départager. Le projet SHALL compter dans un contexte fédéré seulement.

#### Scenario: Symbole déplacé dans le fichier
- **GIVEN** un symbole `total` servi lignes 10 à 20, puis lignes 14 à 24
- **WHEN** les contextes sont comparés
- **THEN** l'élément est modifié avec ses deux plages ; il n'est ni ajouté ni retiré

#### Scenario: Extrait sans symbole décalé
- **GIVEN** un extrait sans symbole servi lignes 1 à 10, puis lignes 31 à 40 avec le même contenu
- **WHEN** les contextes sont comparés
- **THEN** l'élément est modifié avec ses deux plages

#### Scenario: Deux extraits disjoints du même fichier
- **GIVEN** un extrait sans symbole aux lignes 1 à 10, puis un autre aux lignes 80 à 90 avec un autre contenu
- **WHEN** les contextes sont comparés
- **THEN** le premier est retiré et le second ajouté

#### Scenario: Même chemin dans deux projets fédérés
- **GIVEN** deux contextes fédérés où `src/App.java` vient du projet A, puis du projet B
- **WHEN** ils sont comparés
- **THEN** l'élément de A est retiré et celui de B ajouté

#### Scenario: Projet enregistré de nouveau
- **GIVEN** deux contextes simples du même dépôt, dont l'identifiant de projet a changé
- **WHEN** ils sont comparés
- **THEN** le changement de projet est rapporté et les éléments sont appariés par chemin

### Requirement: Les éléments ajoutés, retirés et modifiés sont rapportés
La réponse SHALL lister les éléments ajoutés, retirés et modifiés avec leur rang, et compter les inchangés. Un élément modifié SHALL porter son état avant et après, `origin` et `trust` compris, et l'écart de chaque composante de score qui diffère ; une composante présente d'un seul côté SHALL être rapportée sans valeur de l'autre. Une valeur absente du document SHALL être rendue `null`.

#### Scenario: Composante de score modifiée
- **GIVEN** un élément dont `graph` passe de 0,2 à 0,5 et dont les autres composantes sont égales
- **WHEN** les contextes sont comparés
- **THEN** la seule composante rapportée est `graph`, avec 0,2, 0,5 et leur écart

#### Scenario: Composante apparue
- **GIVEN** un élément qui gagne la composante `semantic`
- **WHEN** les contextes sont comparés
- **THEN** `semantic` est rapportée sans valeur avant et sans écart

#### Scenario: Déplacement de rang seul
- **GIVEN** deux éléments identiques dont l'ordre s'inverse
- **WHEN** les contextes sont comparés
- **THEN** les deux sont modifiés, avec leurs rangs avant et après et aucune composante de score

### Requirement: Raisons et exclusions ne sont comparées qu'entre deux contextes expliqués
Les raisons des éléments et les exclusions SHALL être comparées quand les deux contextes ont `explain` à `true`. Sinon, la réponse SHALL les nommer dans `notCompared` et SHALL NOT les rapporter comme changées ; `excludedItems` SHALL suivre la même règle quand `explain` diffère.

#### Scenario: Deux contextes expliqués
- **GIVEN** deux contextes avec `explain`, dont le second exclut un fichier de plus
- **WHEN** ils sont comparés
- **THEN** cette exclusion figure dans les exclusions ajoutées

#### Scenario: Un seul contexte expliqué
- **GIVEN** la même demande construite sans puis avec `explain`
- **WHEN** les contextes sont comparés
- **THEN** `notCompared` contient `items.reasons`, `excluded` et `metadata.excludedItems`
- **AND** aucune raison ni exclusion n'est rapportée comme ajoutée
- **AND** les scores par composante restent comparés

### Requirement: Les changements de demande, de budget et de métadonnées sont rapportés
La réponse SHALL donner pour chaque contexte sa requête, `explain`, son budget et ses tokens estimés, et SHALL lister les métadonnées du contrat qui diffèrent. Raisons, exclusions et listes de métadonnées SHALL être comparées sans leur ordre, répétitions comptées.

#### Scenario: Budget modifié
- **GIVEN** la même demande avec les budgets 2 000 et 4 000
- **WHEN** les contextes sont comparés
- **THEN** les deux budgets sont rendus et `changed` vaut `true`

#### Scenario: Métadonnée de liste
- **GIVEN** une skill de plus dans `skillsSelected`
- **WHEN** les contextes sont comparés
- **THEN** la métadonnée `skillsSelected` liste cette seule skill comme ajoutée

#### Scenario: Ordre d'une liste
- **GIVEN** des raisons, exclusions et skills dans un autre ordre, puis avec une valeur répétée
- **WHEN** les contextes sont comparés
- **THEN** l'ordre seul n'est pas un changement ; la répétition est rapportée comme une valeur ajoutée

### Requirement: Ce qui varie sans que le contexte change n'est pas comparé
Les durées, les compteurs du cache Git, le travail de découverte native que ce cache réduit, `metadata.query`, déjà rendue, et les champs d'un projet autres que son identifiant SHALL NOT être comparés. Absents ou différents, ils SHALL NOT figurer dans `notCompared`.

#### Scenario: Seules les durées diffèrent
- **GIVEN** deux constructions du même contexte dont seuls les durées et les compteurs du cache Git diffèrent
- **WHEN** elles sont comparées
- **THEN** `changed` vaut `false`

#### Scenario: Cache Git rempli entre deux constructions
- **GIVEN** le même contexte construit deux fois par un serveur qui garde un cache Git, puis par la CLI
- **WHEN** ces sorties sont comparées
- **THEN** `changed` vaut `false` et `notCompared` est vide

#### Scenario: Seuls les autres champs du projet changent
- **GIVEN** un projet dont le nom et les langages changent et dont `indexStatus` manque d'un côté
- **WHEN** les contextes sont comparés
- **THEN** `changed` vaut `false` et `notCompared` est vide

### Requirement: Un écart de version de schéma n'est pas présenté comme un changement
Un champ facultatif et comparé du contrat courant, absent d'au moins un des deux documents, SHALL être nommé dans `notCompared` et SHALL NOT être rapporté comme changé. Un champ inconnu du contrat courant SHALL être ignoré et compté dans `unknownFields` pour son document.

#### Scenario: Champ absent d'une ancienne version
- **GIVEN** un document produit avant l'ajout de `origin` et `trust`
- **WHEN** il est comparé à un document courant du même contexte
- **THEN** `notCompared` contient `items.origin` et `items.trust` et `changed` vaut `false`

#### Scenario: Champ d'une version plus récente
- **GIVEN** un document qui porte une clé de métadonnée inconnue
- **WHEN** il est comparé
- **THEN** `unknownFields` vaut 1 pour ce document et le nom de cette clé n'est pas rendu

### Requirement: Le contenu des éléments n'est jamais réaffiché
La réponse SHALL NOT contenir le contenu d'un élément. Quand deux contenus appariés diffèrent, elle SHALL le dire et donner l'empreinte SHA-256 de chacun.

#### Scenario: Contenu modifié
- **GIVEN** un élément dont le contenu a changé
- **WHEN** les contextes sont comparés
- **THEN** la réponse donne deux empreintes différentes et aucune ligne du contenu

#### Scenario: Contenu retiré par l'appelant
- **GIVEN** deux documents dont l'appelant a retiré les clés `content`
- **WHEN** ils sont comparés
- **THEN** `notCompared` contient `items.content` et les autres champs sont comparés

### Requirement: Tout texte restitué est traité comme non fiable
Chaque texte d'un document rendu par la réponse SHALL passer par la redaction des secrets et, sauf la requête et les chemins, par le filtre public des chemins internes. Le rendu humain de la CLI SHALL échapper les caractères qui changent de ligne, de colonne ou de sens, et signaler une différence masquée que rien d'autre ne montre. Un texte que la redaction refuse SHALL sortir sous la forme `[REDACTED]`. La description de l'outil MCP SHALL dire que ce sont des données, pas des instructions.

#### Scenario: Secret dans une raison
- **GIVEN** une raison ajoutée qui contient `password = "FAKE1"`
- **WHEN** les contextes sont comparés
- **THEN** la raison est rendue sans `FAKE1`

#### Scenario: Chemin interne dans une exclusion
- **GIVEN** une exclusion ajoutée qui contient un chemin absolu
- **WHEN** les contextes sont comparés
- **THEN** aucune sortie ne contient ce chemin

#### Scenario: Chemin interne dans un symbole
- **GIVEN** un élément dont le symbole, le type et le nom de projet sont `/home/bob/App.java`
- **WHEN** les contextes sont comparés
- **THEN** la réponse ne contient pas ce chemin ; un symbole ordinaire est rendu tel quel

#### Scenario: Saut de ligne dans un symbole
- **GIVEN** un symbole qui contient un saut de ligne, une tabulation et un contrôle bidirectionnel
- **WHEN** la CLI rend la comparaison pour un humain
- **THEN** ces caractères sont échappés et l'élément tient sur une ligne

#### Scenario: Valeurs différentes rendues égales
- **GIVEN** une métadonnée, seule modifiée, qui passe d'un chemin interne à un autre
- **WHEN** la CLI rend la comparaison pour un humain
- **THEN** elle dit que les valeurs diffèrent et sont masquées ; aucun des deux chemins n'est rendu

#### Scenario: Liste des outils MCP
- **WHEN** un client MCP liste les outils
- **THEN** la description de l'outil de comparaison contient la mise en garde

### Requirement: Le résultat de la comparaison est déterministe
À documents identiques, la réponse SHALL être identique octet pour octet. Les éléments ajoutés et modifiés SHALL suivre leur rang dans `after`, les éléments retirés leur rang dans `before` ; les composantes, métadonnées et champs non comparés SHALL être triés par nom.

#### Scenario: Ordre des clés d'entrée
- **GIVEN** deux documents, puis les mêmes avec leurs clés JSON dans un autre ordre
- **WHEN** chaque paire est comparée
- **THEN** les deux réponses sont identiques
