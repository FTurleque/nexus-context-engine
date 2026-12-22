# Spec Delta

## ADDED Requirements

### Requirement: La valeur associée à une clé sensible par putIfAbsent, Map.entry ou to est redigée
La redaction SHALL remplacer par `[REDACTED]` le littéral cité associé à une clé citée sensible par `putIfAbsent(clé, valeur)`, `Map.entry(clé, valeur)` ou l'infixe Kotlin `clé to valeur`, quotes conservées. Une clé non sensible SHALL laisser le contenu inchangé.

#### Scenario: Formes Java et Kotlin
- **GIVEN** les contenus `props.putIfAbsent("password", "FAKEc1");`, `Map.entry("password", "FAKEc2")` et `mapOf("password" to "FAKEc3")`
- **WHEN** chacun est redigé
- **THEN** aucune valeur factice n'apparaît dans le texte rendu et la clé reste visible

#### Scenario: Clé non sensible
- **GIVEN** le contenu `mapOf("timeout" to "30")`
- **WHEN** il est redigé
- **THEN** le texte rendu est identique au contenu

### Requirement: La valeur d'un appel dont la clé est une constante au nom sensible est redigée
Pour un appel `put`, `putIfAbsent`, `setProperty` ou `setenv` dont le premier argument est un identifiant, qualifié ou non, la redaction SHALL remplacer par `[REDACTED]` le second argument littéral quand le dernier segment du nom, après le dernier `.`, est une clé sensible au même sens qu'une clé d'affectation.

#### Scenario: Constantes sensibles
- **GIVEN** les contenus `props.put(PASSWORD_KEY, "FAKEc4");` et `props.put(Constants.DB_PASSWORD, "FAKEc5");`
- **WHEN** chacun est redigé
- **THEN** ni `FAKEc4` ni `FAKEc5` n'apparaissent dans le texte rendu et le nom de la constante reste visible

#### Scenario: Constante non sensible
- **GIVEN** le contenu `props.put(TIMEOUT_KEY, "30");`
- **WHEN** il est redigé
- **THEN** le texte rendu est identique au contenu

### Requirement: Les deux côtés d'un diff sont redigés
Dans un diff textuel, la redaction SHALL masquer la valeur d'une affectation sensible sur la ligne supprimée comme sur la ligne ajoutée. Un `+` ou un `-` en tête de ligne SHALL NOT être lu comme une concaténation ou une option quand la ligne porte une affectation.

#### Scenario: Ligne ajoutée
- **GIVEN** la ligne `-  "password": "FAKEd1"` suivie de la ligne `+  "password": "FAKEd2"`, en LF puis en CRLF
- **WHEN** le texte est redigé
- **THEN** ni `FAKEd1` ni `FAKEd2` n'apparaissent dans le texte rendu et les deux clés restent visibles

#### Scenario: Ligne supprimée sans espace après le signe
- **GIVEN** la ligne `-token = "FAKEd3"`
- **WHEN** elle est redigée
- **THEN** le texte rendu vaut `-token = "[REDACTED]"`

## MODIFIED Requirements

### Requirement: Un changement de politique invalide les index dérivés
Toute modification du comportement de redaction SHALL incrémenter `SensitiveContentRedactor.POLICY_VERSION` et le profil sémantique `content-vN`, et SHALL être accompagnée d'une migration qui repasse les projets indexés en `NOT_INDEXED`.

#### Scenario: Mise à jour d'une base existante
- **GIVEN** une base migrée avec la politique `secret-redaction-v12`
- **WHEN** la nouvelle version l'ouvre
- **THEN** la migration d'invalidation incrémente la génération d'index des projets, les repasse en `NOT_INDEXED` et conserve le registre des projets

#### Scenario: Index lexical d'une ancienne politique
- **GIVEN** un index Lucene dont la version de politique diffère de `secret-redaction-v13`
- **WHEN** l'indexation d'un projet vérifie la présence de l'index lexical
- **THEN** il est traité comme invalide et reconstruit

### Requirement: Le second argument d'un appel put, setProperty ou setenv à clé sensible est redigé
Pour un appel `put`, `setProperty` ou `setenv` dont le premier argument est un littéral cité formant une clé sensible, la redaction SHALL remplacer par `[REDACTED]` le contenu du second argument quand c'est un littéral cité, sur la même ligne ou la suivante, quotes conservées. Un appel dont le premier argument n'est pas une clé sensible reste inchangé.

#### Scenario: Appels de l'audit
- **GIVEN** les contenus `props.put("password", "FAKEput1")`, `System.setProperty("javax.net.ssl.keyStorePassword", "FAKEprop1")` et `setenv("API_TOKEN", "FAKEenv2", 1)`
- **WHEN** chacun est redigé
- **THEN** aucune valeur factice n'apparaît dans le texte rendu et le premier argument reste visible

#### Scenario: Premier argument non sensible
- **GIVEN** le contenu `props.put("timeout", "30")`
- **WHEN** il est redigé
- **THEN** le texte rendu est identique au contenu

#### Scenario: Second argument sur la ligne suivante
- **GIVEN** le contenu `props.put("password",` suivi de la ligne `"FAKEput2");`
- **WHEN** il est redigé
- **THEN** `FAKEput2` n'apparaît pas dans le texte rendu et le séparateur de lignes est conservé

### Requirement: Le littéral SQL d'un mot de passe est redigé
Le littéral entre apostrophes, préfixé ou non par `E`, qui suit `IDENTIFIED BY` ou le mot `PASSWORD`, ou qui suit le `=` d'une instruction `SET PASSWORD` avec ou sans clause `FOR`, SHALL être remplacé par `[REDACTED]`, apostrophes conservées, sans distinction de casse des mots-clés.

#### Scenario: Création et modification d'un rôle
- **GIVEN** les contenus `CREATE USER app IDENTIFIED BY 'FAKEsql1';` et `ALTER ROLE app WITH PASSWORD 'FAKEsql2';`
- **WHEN** chacun est redigé
- **THEN** les textes rendus valent `CREATE USER app IDENTIFIED BY '[REDACTED]';` et `ALTER ROLE app WITH PASSWORD '[REDACTED]';`

#### Scenario: SET PASSWORD et chaîne échappée PostgreSQL
- **GIVEN** les contenus `SET PASSWORD FOR 'u'@'%' = 'FAKEsql3';` et `ALTER ROLE app WITH PASSWORD E'FAKEsql4';`
- **WHEN** chacun est redigé
- **THEN** ni `FAKEsql3` ni `FAKEsql4` n'apparaissent dans le texte rendu et le compte `'u'@'%'` reste visible

### Requirement: Une valeur sensible concaténée ou parenthésée est redigée jusqu'à la fin de l'expression
La redaction d'une valeur sensible citée SHALL s'étendre à chaque littéral cité relié par `+`, y compris derrière un opérande non littéral ou un retour à la ligne, sans supprimer de séparateur de lignes. Une valeur ouverte par `(`, ou un appel `Nom(…)` dont un argument est un littéral cité, SHALL être masqué jusqu'à la `)` correspondante sur sa ligne, ou jusqu'à la fin de la ligne. Hors de ces parenthèses, une virgule SHALL terminer la valeur.

#### Scenario: Concaténation
- **GIVEN** le contenu `password = "abc" + "FAKEtail123";`
- **WHEN** il est redigé
- **THEN** ni `abc` ni `FAKEtail123` n'apparaissent dans le texte rendu et le `;` final est conservé

#### Scenario: Tuple d'authentification
- **GIVEN** le contenu `requests.get(url, auth=('user', 'FAKEpass'))`
- **WHEN** il est redigé
- **THEN** `FAKEpass` n'apparaît pas dans le texte rendu et `requests.get(url, auth=` reste visible

#### Scenario: Virgule de premier niveau
- **GIVEN** le contenu `{"password": "FAKEa", "token": "FAKEb"}`
- **WHEN** il est redigé
- **THEN** la clé `"token"` reste visible et `FAKEb` n'apparaît pas dans le texte rendu

#### Scenario: Littéral derrière un opérande non littéral
- **GIVEN** le contenu `password = "FAKEk1" + sep + "FAKEk2";`
- **WHEN** il est redigé
- **THEN** ni `FAKEk1` ni `FAKEk2` n'apparaissent dans le texte rendu et le `;` final est conservé

#### Scenario: Concaténation sur deux lignes
- **GIVEN** le contenu `password = "FAKEk3" +` suivi de la ligne `"FAKEk4";`, en LF puis en CRLF, et sa variante où `+` ouvre la seconde ligne
- **WHEN** chacun est redigé
- **THEN** ni `FAKEk3` ni `FAKEk4` n'apparaissent dans le texte rendu
- **AND** le nombre et le type des séparateurs de lignes sont inchangés

#### Scenario: Clé en tête de chaîne puis concaténation
- **GIVEN** le contenu `String cs = "password=FAKEa" + "FAKEb";`
- **WHEN** il est redigé
- **THEN** ni `FAKEa` ni `FAKEb` n'apparaissent dans le texte rendu

#### Scenario: Appel d'authentification
- **GIVEN** le contenu `auth=HTTPBasicAuth('user', 'FAKEpass')`
- **WHEN** il est redigé
- **THEN** `FAKEpass` n'apparaît pas dans le texte rendu et `auth=` reste visible

### Requirement: Le mot de passe d'une URL est redigé quels que soient sa longueur et ses @
Dans une URL `scheme://utilisateur:motdepasse@hôte`, où `utilisateur` peut être vide, la redaction SHALL remplacer par `[REDACTED]` le mot de passe dès 1 caractère, jusqu'au dernier `@` qui précède le premier `/`, `?`, `#` ou blanc de l'autorité. L'utilisateur et l'hôte restent visibles. La borne de 4 096 caractères de la valeur est inchangée.

#### Scenario: Mot de passe contenant @
- **GIVEN** le contenu `https://admin:p@ssFAKE@db.example.com/`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `https://admin:[REDACTED]@db.example.com/`

#### Scenario: Mot de passe court
- **GIVEN** les contenus `https://u:ab@host/` et `https://u:a@host/`
- **WHEN** chacun est redigé
- **THEN** les textes rendus valent `https://u:[REDACTED]@host/`

#### Scenario: JSON minifié
- **GIVEN** le contenu `{"db":"https://u:pw@host","mail":"a@b.com"}`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `{"db":"https://u:[REDACTED]@host","mail":"a@b.com"}` : le mot de passe de la première passe s'arrête au premier guillemet, apostrophe, accent grave ou chevron et ne traverse pas le `@` suivant

#### Scenario: Forme de la v11 conservée
- **GIVEN** un mot de passe d'URL d'au moins 3 caractères qui contient `?` ou `#` (`https://u:ab?cd@host/`)
- **WHEN** il est redigé
- **THEN** la valeur n'apparaît plus dans le texte rendu : une seconde passe applique la forme de la v11 (`URI_CREDENTIAL_LEGACY`) à ce que la première laisse

#### Scenario: @ dans le chemin
- **GIVEN** le contenu `https://u:FAKEpw@host/path@v2`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `https://u:[REDACTED]@host/path@v2`

#### Scenario: Utilisateur vide
- **GIVEN** les contenus `redis://:FAKEe1@host:6379/0` et `https://:FAKEe1@host/`
- **WHEN** chacun est redigé
- **THEN** les textes rendus valent `redis://:[REDACTED]@host:6379/0` et `https://:[REDACTED]@host/`
