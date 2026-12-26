# Spec Delta

## ADDED Requirements

### Requirement: La valeur associée à un nom sensible par une paire nom et valeur est redigée
Quand une entrée `name` ou `key` porte une clé sensible, la valeur de l'entrée `value` du même objet, de la même entrée de liste ou du même élément XML SHALL être remplacée par `[REDACTED]`. Le nom reste visible. Ce qui se trouve entre les deux entrées du même objet ne les sépare pas. Un contenu dont l'imbrication dépasse la borne et qui porte un nom sensible est refusé.

#### Scenario: Variable d'environnement YAML
- **GIVEN** une ligne `  - name: DB_PASSWORD` suivie d'une ligne `    value: FAKEpass123`
- **WHEN** le contenu est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu et `DB_PASSWORD` y reste

#### Scenario: Objet sur une ligne
- **GIVEN** le contenu `{"name": "DB_PASSWORD", "value": "FAKEpass123"}`
- **WHEN** il est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu

#### Scenario: Attributs XML
- **GIVEN** le contenu `<property name="password" value="FAKEpass123"/>`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `<property name="password" value="[REDACTED]"/>`

#### Scenario: Commentaire ou objet imbriqué entre les deux entrées
- **GIVEN** les lignes `- name: DB_PASSWORD`, `  # value: changeme` et `  value: FAKEpass123`, puis le contenu `{"name":"DB_PASSWORD","meta":{"name":"x"},"value":"FAKEpass123"}`
- **WHEN** chacun est redigé
- **THEN** `FAKEpass123` n'apparaît dans aucun des deux textes rendus

#### Scenario: Liste de valeurs
- **WHEN** le contenu `{"name":"DB_PASSWORD","value":["FAKE1","FAKE2"]}` est redigé
- **THEN** le texte rendu vaut `{"name":"DB_PASSWORD","value":"[REDACTED]"}`

#### Scenario: Imbrication au-delà de la borne
- **GIVEN** une paire à nom sensible placée sous 129 portées ouvertes
- **WHEN** le contenu est redigé
- **THEN** il est refusé en entier et aucune valeur n'est publiée

#### Scenario: Ouvrants nombreux dans un commentaire
- **GIVEN** une ligne de commentaire qui porte 129 parenthèses ouvrantes, suivie d'une paire à nom sensible
- **WHEN** le contenu est redigé
- **THEN** la valeur de la paire est remplacée par `[REDACTED]`

#### Scenario: Paire commentée
- **GIVEN** les lignes `# - name: DB_PASSWORD` et `#   value: FAKEpass123`
- **WHEN** le contenu est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu

#### Scenario: Action de modèle entre les deux entrées
- **GIVEN** les lignes `- name: DB_PASSWORD`, `{{- if .Values.a }}` et `  value: FAKEpass123`
- **WHEN** le contenu est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu

#### Scenario: Membres séparés par un point-virgule
- **WHEN** les contenus `{ name = "DB_PASSWORD"; value = "FAKEpass123"; }` et `String name = "password"; String value = compute();` sont redigés
- **THEN** `FAKEpass123` n'apparaît pas dans le premier texte rendu et le second est inchangé

#### Scenario: Nom ordinaire
- **GIVEN** une ligne `  - name: LOG_LEVEL` suivie d'une ligne `    value: debug`
- **WHEN** le contenu est redigé
- **THEN** le texte est inchangé

### Requirement: Une valeur sensible écrite sur plusieurs lignes est redigée en entier
La valeur d'une clé sensible écrite en scalaire YAML de bloc, en heredoc ou derrière une continuation de ligne SHALL être masquée sur toutes ses lignes, séparateurs de lignes conservés.

#### Scenario: Scalaire YAML de bloc
- **GIVEN** une ligne `password: |`, deux lignes indentées `  FAKEline1` et `  FAKEline2`, puis une ligne `visible: oui`
- **WHEN** le contenu est redigé
- **THEN** ni `FAKEline1` ni `FAKEline2` n'apparaît dans le texte rendu
- **AND** la ligne `visible: oui` et le nombre de lignes sont conservés

#### Scenario: Heredoc Terraform
- **GIVEN** une ligne `db_password = <<EOF`, une ligne `FAKEpass123`, une ligne `EOF`, puis une ligne `region = "eu"`
- **WHEN** le contenu est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu et `region = "eu"` y reste

#### Scenario: Continuation d'un fichier de propriétés
- **GIVEN** une ligne `db.password=\` suivie d'une ligne `  FAKEpass123`
- **WHEN** le contenu est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu

### Requirement: Une déclaration de déploiement à nom sensible est redigée
La valeur d'une instruction `ENV` ou `ARG`, d'une directive `#define`, d'une affectation `?=` ou du `default` d'un bloc Terraform `variable` SHALL être masquée quand le nom déclaré est une clé sensible. Une directive `#define` à paramètres l'est quand sa valeur est un littéral cité simple.

#### Scenario: Instruction ENV à séparateur blanc
- **GIVEN** le contenu `ENV DB_PASSWORD FAKEpass123`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `ENV DB_PASSWORD [REDACTED]`

#### Scenario: Instruction ENV prolongée
- **GIVEN** les lignes `ENV DB_PASSWORD FAKE1 \`, `# note` et `  FAKE2`
- **WHEN** le contenu est redigé
- **THEN** ni `FAKE1` ni `FAKE2` n'apparaît dans le texte rendu et la ligne `# note` y reste

#### Scenario: Prose qui commence par un mot-clé
- **WHEN** le contenu `arg password is required for login` est redigé
- **THEN** le texte est inchangé

#### Scenario: Valeur par défaut Terraform
- **GIVEN** une ligne `variable "db_password" {`, une ligne `  # ancien } bloc`, une ligne `  default = "FAKEpass123"` et une ligne `}`
- **WHEN** le contenu est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu

#### Scenario: Directive et affectation conditionnelle
- **WHEN** les contenus `#define DB_PASSWORD "FAKEpass123"`, `#define DB_PASSWORD(x) "FAKEpass123"` et `DB_PASSWORD ?= FAKEpass123` sont redigés
- **THEN** `FAKEpass123` n'apparaît dans aucun des textes rendus

#### Scenario: Instruction ENV ordinaire
- **WHEN** le contenu `ENV PATH /opt/bin` est redigé
- **THEN** le texte est inchangé

### Requirement: Le secret passé à une commande reconnue est redigé
Le mot de passe de l'option `-u` ou `--user` de `curl` et le littéral passé à `ConvertTo-SecureString` SHALL être masqués. Une variable passée à ces commandes reste visible.

#### Scenario: Identifiants curl
- **WHEN** le contenu `curl -u admin:FAKEpass123 https://exemple.test` est redigé
- **THEN** le texte rendu vaut `curl -u admin:[REDACTED] https://exemple.test`

#### Scenario: Chaîne sécurisée PowerShell
- **WHEN** le contenu `ConvertTo-SecureString "FAKEpass123" -AsPlainText` est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu

#### Scenario: Variable
- **WHEN** le contenu `ConvertTo-SecureString $value -AsPlainText` est redigé
- **THEN** le texte est inchangé

## MODIFIED Requirements

### Requirement: Les formats de secrets courants sont redigés
La redaction SHALL masquer la valeur des 19 formats retenus par l'audit : en-tête `Authorization: Bearer`, assignations `token=`, `"token": "…"`, `private_key:`, `pwd=`, `credentials:`, `secretKey = "…"`, `access_key=`, `auth=`, option `--password`, balise `<password>…</password>`, jetons `sk-`, `sk_live_`, `xoxb-`, `AIza`, `glpat-`, `npm_`, identifiant dans une URL `https://<jeton>@hôte`, et bloc `PGP PRIVATE KEY BLOCK`.

#### Scenario: Sonde versionnée
- **WHEN** le test de sonde s'exécute
- **THEN** aucun des 19 formats retenus ne laisse sa valeur en clair dans le texte redigé
- **AND** le test affirme son nombre de cas, dont un par forme listée dans les constats `AUD-SEC-01` à `AUD-SEC-05` de l'audit du 16/11/2026

#### Scenario: Cas négatifs
- **WHEN** le texte contient des identifiants ordinaires comme `tokenizer`, `author` ou `auth()` sans valeur assignée
- **THEN** le texte est inchangé

#### Scenario: Formats hors périmètre
- **WHEN** la sonde contient une clé séparée de sa valeur par un blanc (`password hunter2`), une valeur placée sur la ligne suivant sa clé sans continuation ni indicateur de bloc, ou l'option courte `sshpass -p`
- **THEN** le test les épingle comme limite connue, conformément à `docs/developer/secret-redaction.md`

### Requirement: Un changement de politique invalide les index dérivés
Toute modification du comportement de redaction SHALL incrémenter `SensitiveContentRedactor.POLICY_VERSION` et le profil sémantique `content-vN`, et SHALL être accompagnée d'une migration qui repasse les projets indexés en `NOT_INDEXED`.

#### Scenario: Mise à jour d'une base existante
- **GIVEN** une base migrée avec la politique `secret-redaction-v13`
- **WHEN** la nouvelle version l'ouvre
- **THEN** la migration d'invalidation incrémente la génération d'index des projets, les repasse en `NOT_INDEXED` et conserve le registre des projets

#### Scenario: Index lexical d'une ancienne politique
- **GIVEN** un index Lucene dont la version de politique diffère de `secret-redaction-v14`
- **WHEN** l'indexation d'un projet vérifie la présence de l'index lexical
- **THEN** il est traité comme invalide et reconstruit

### Requirement: Une valeur sensible triple-quotée est redigée en entier
Une valeur sensible ouverte par `"""` ou `'''` SHALL être remplacée par `[REDACTED]` jusqu'au même délimiteur, sur la même ligne ou sur une ligne suivante, délimiteurs et séparateurs de lignes conservés. Sans délimiteur fermant dans le contenu, la valeur est masquée jusqu'à la fin de la ligne.

#### Scenario: Chaîne Python triple-quotée
- **GIVEN** le contenu `password = """FAKEpass123"""`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `password = """[REDACTED]"""`

#### Scenario: Chaîne sur plusieurs lignes
- **GIVEN** une ligne `password = """`, une ligne `FAKEpass123"""`, puis une ligne `region = "eu"`
- **WHEN** le contenu est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu et `region = "eu"` y reste

#### Scenario: Délimiteur absent de la ligne
- **GIVEN** le contenu `password = '''FAKEpass123` suivi d'une ligne `visible`
- **WHEN** il est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu et la ligne `visible` est conservée
