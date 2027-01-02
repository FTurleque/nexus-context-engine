# secret-redaction Specification

## Purpose
Définit les formats de secrets que NEXUS redige avant indexation, embedding et sortie, le comportement face à une valeur trop longue, et l'invalidation des index dérivés quand la politique change.
Documentation durable : docs/developer/secret-redaction.md#openspec-secret-redaction

## Requirements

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

#### Scenario: Limites déclarées de la politique v15
- **GIVEN** `tokens = FAKE1`, `secrets: FAKE1`, `APP_KEY=FAKE1`, `OPENAI_KEY=FAKE1`, une liste YAML `passwords:` dont l'élément `- FAKE1` est sur la ligne suivante, un nom de paire de 255 caractères, un scalaire YAML à trois propriétés de nœud et une URL de webhook Teams `webhook.office.com/webhookb2/FAKE1`
- **WHEN** la sonde s'exécute
- **THEN** le test épingle chaque valeur visible comme limite connue
- **AND** `docs/developer/secret-redaction.md` nomme chacune de ces formes

### Requirement: Une valeur sensible trop longue n'exclut que son fichier
Quand la redaction refuse un fichier parce qu'une valeur sensible dépasse la borne de son motif (4 096 caractères pour une assignation, une option, un élément XML ou un jeton `Bearer` ; sinon, voir « Les bornes étroites de redaction refusent le contenu »), NEXUS SHALL exclure ce seul fichier des index lexical et sémantique, le conserver dans l'index structurel, ajouter au rapport un diagnostic public `INDEX_REDACTION_LIMIT` sans valeur ni contenu, et poursuivre l'indexation des autres fichiers.

#### Scenario: Indexation d'un projet
- **WHEN** un projet de trois fichiers contient un fichier avec `password = "` suivi de 5 000 caractères
- **THEN** l'indexation réussit, les deux autres fichiers sont recherchables et le rapport signale l'exclusion du fichier fautif

#### Scenario: Fichier conservé dans l'index structurel
- **GIVEN** un fichier exclu parce qu'il porte une valeur sensible trop longue
- **WHEN** l'indexation se termine
- **THEN** le fichier reste enregistré dans l'index structurel
- **AND** la recherche lexicale ne renvoie pas son contenu

#### Scenario: Aucune fuite
- **GIVEN** un fichier exclu parce qu'il porte une valeur sensible trop longue
- **WHEN** l'index lexical, l'index sémantique et un contexte sont construits
- **THEN** ni l'index lexical, ni l'index sémantique, ni un contexte ne contient sa valeur

#### Scenario: Construction de contexte
- **GIVEN** un contexte qui inclurait un fragment portant une valeur sensible de plus de 4 096 caractères
- **WHEN** le contexte est construit
- **THEN** ce fragment est écarté et le contexte est construit avec les autres fragments

#### Scenario: Valeur à la borne
- **GIVEN** une assignation sensible dont la valeur compte exactement 4 096 caractères
- **WHEN** le texte est redigé
- **THEN** la valeur est masquée par `[REDACTED]` et le contenu n'est pas refusé
- **AND** la même assignation avec une valeur de 4 097 caractères est refusée et son contenu n'est pas publié

### Requirement: Un changement de politique invalide les index dérivés
Toute modification du comportement de redaction SHALL incrémenter `SensitiveContentRedactor.POLICY_VERSION` et le profil sémantique `content-vN`, et SHALL être accompagnée d'une migration qui repasse les projets indexés en `NOT_INDEXED`.

#### Scenario: Mise à jour d'une base existante
- **GIVEN** une base migrée avec la politique `secret-redaction-v14`
- **WHEN** la nouvelle version l'ouvre
- **THEN** la migration d'invalidation incrémente la génération d'index des projets, les repasse en `NOT_INDEXED` et conserve le registre des projets

#### Scenario: Index lexical d'une ancienne politique
- **GIVEN** un index Lucene dont la version de politique diffère de `secret-redaction-v15`
- **WHEN** l'indexation d'un projet vérifie la présence de l'index lexical
- **THEN** il est traité comme invalide et reconstruit

### Requirement: Chaque document est redigé une fois avant l'embedding
L'indexation sémantique SHALL envoyer au fournisseur d'embeddings un texte redigé une seule fois avant normalisation et troncature : par le pipeline d'indexation pour un contenu marqué comme redigé, par l'indexation sémantique elle-même sinon.

#### Scenario: Document envoyé au fournisseur
- **GIVEN** un document non marqué contenant un secret
- **WHEN** il est préparé pour l'embedding
- **THEN** le texte envoyé est redigé et la redaction n'a été appliquée qu'une fois au document

#### Scenario: Document redigé par le pipeline
- **GIVEN** un document dont le contenu a été redigé et marqué par le pipeline d'indexation
- **WHEN** il est préparé pour l'embedding
- **THEN** le texte envoyé provient de ce contenu redigé, sans nouvel appel au redacteur

### Requirement: Les bornes étroites de redaction refusent le contenu
La redaction SHALL refuser le contenu qui porte une partie utilisateur d'URL de plus de 1 024 caractères ou un jeton à préfixe fixe dont le corps dépasse la borne de son motif, sans le tronquer ni le publier en clair.

#### Scenario: Partie utilisateur d'URL trop longue
- **GIVEN** un contenu contenant `https://` suivi de 1 025 caractères d'identifiant puis `@hôte`
- **WHEN** le contenu est redigé
- **THEN** la redaction est refusée et le message d'erreur ne contient aucune partie de la valeur
- **AND** aucun contenu partiellement redigé n'est publié

#### Scenario: Partie utilisateur d'URL à la borne
- **GIVEN** un contenu contenant `https://` suivi de 1 024 caractères d'identifiant puis `@hôte`
- **WHEN** le contenu est redigé
- **THEN** la valeur est masquée par `[REDACTED]`

#### Scenario: Jeton à préfixe trop long
- **GIVEN** un contenu contenant un jeton `ghp_` suivi de 256 caractères alphanumériques
- **WHEN** le contenu est redigé
- **THEN** la redaction est refusée et le message d'erreur ne contient aucune partie du jeton

### Requirement: Un jeton sk- est masqué ou refusé à toute longueur de corps
Pour un jeton `sk-`, `sk-proj-` ou `sk-ant-`, la redaction SHALL masquer un corps, compté après le préfixe, de 20 à 255 caractères et SHALL refuser le contenu dès 256 caractères de corps, sans jamais publier le jeton en clair.

#### Scenario: Corps de 255 caractères
- **GIVEN** un contenu contenant `sk-` suivi de 255 caractères alphanumériques
- **WHEN** le contenu est redigé
- **THEN** le jeton est remplacé par `[REDACTED]`

#### Scenario: Corps de 256 caractères
- **GIVEN** un contenu contenant `sk-` suivi de 256 caractères alphanumériques
- **WHEN** le contenu est redigé
- **THEN** la redaction est refusée et le message d'erreur ne contient aucune partie du jeton

#### Scenario: Préfixe sk-ant- à la borne
- **GIVEN** un contenu contenant `sk-ant-` suivi de 255 caractères, puis un autre contenu avec `sk-ant-` suivi de 256 caractères
- **WHEN** chacun est redigé
- **THEN** le premier jeton est masqué et le second contenu est refusé

#### Scenario: Préfixe sk-proj- à la borne
- **GIVEN** un contenu contenant `sk-proj-` suivi de 255 caractères, puis un autre contenu avec `sk-proj-` suivi de 256 caractères
- **WHEN** chacun est redigé
- **THEN** le premier jeton est masqué et le second contenu est refusé

#### Scenario: Fenêtre sans fuite
- **WHEN** des contenus portant `sk-` suivi de 256 à 260 caractères sont redigés
- **THEN** chacun est refusé et aucun n'est publié en clair

### Requirement: Un jeton collé à un bloc de clé privée est masqué ou refusé
Pour un jeton à préfixe placé juste après la ligne de fin d'un bloc de clé privée, sans séparateur, la redaction SHALL masquer un corps de 255 caractères au plus et SHALL refuser le contenu dès 256 caractères de corps, comme pour le même jeton isolé.

#### Scenario: Corps de 255 caractères après le bloc
- **GIVEN** un bloc de clé privée complet suivi immédiatement de `sk-`, `glpat-` ou `xoxb-` et d'un corps de 255 caractères
- **WHEN** le contenu est redigé
- **THEN** le bloc et le jeton sont remplacés par `[REDACTED]`
- **AND** aucun fragment du corps n'apparaît dans le contenu publié

#### Scenario: Corps de 256 caractères après le bloc
- **GIVEN** un bloc de clé privée complet suivi immédiatement de `sk-`, `sk-ant-`, `glpat-` ou `xoxb-` et d'un corps de 256 caractères
- **WHEN** le contenu est redigé
- **THEN** la redaction est refusée et le message d'erreur ne contient aucune partie du jeton

### Requirement: Le masquage et le refus d'un jeton comptent la même classe de caractères
Pour chaque famille de jetons à préfixe dont la longueur est bornée, la redaction SHALL compter le corps sur la même classe de caractères au masquage et au refus, de sorte qu'un corps de 255 caractères au plus est masqué et qu'un corps de 256 caractères ou plus est refusé, y compris quand il contient un `_`.

#### Scenario: Jeton court contenant un tiret bas
- **GIVEN** un contenu contenant `xoxb-`, `ghp_` ou `sk_live_` suivi de 25 caractères, d'un `_` et de 10 caractères
- **WHEN** le contenu est redigé
- **THEN** le jeton entier est remplacé par `[REDACTED]`

#### Scenario: Corps de 255 caractères contenant un tiret bas
- **GIVEN** un contenu contenant `xoxb-`, `ghp_` ou `sk_live_` suivi d'un corps de 255 caractères dont un `_`
- **WHEN** le contenu est redigé
- **THEN** le jeton entier est remplacé par `[REDACTED]`

#### Scenario: Corps de 256 caractères contenant un tiret bas
- **GIVEN** un contenu contenant `xoxb-`, `ghp_` ou `sk_live_` suivi d'un corps de 256 caractères dont un `_`
- **WHEN** le contenu est redigé
- **THEN** la redaction est refusée et le message d'erreur ne contient aucune partie du jeton

### Requirement: Une répétition forgée de débuts de JWT ou de CDATA ne bloque pas la redaction
La redaction d'un contenu de 1 Mo formé de la répétition de `eyJ-`, ou de la répétition de `<password><![CDATA[`, SHALL se terminer en moins d'une seconde et SHALL rendre ce contenu inchangé, sans le refuser.

#### Scenario: Répétition de débuts de JWT
- **GIVEN** un contenu formé de 262 144 répétitions de `eyJ-` (1 Mo)
- **WHEN** le contenu est redigé
- **THEN** la redaction se termine en moins d'une seconde
- **AND** le texte rendu est identique au contenu, sans `OversizedSecretException`

#### Scenario: Répétition d'ouvertures CDATA
- **GIVEN** un contenu de 1 Mo formé de la répétition de `<password><![CDATA[`, sans `]]>` ni élément fermant
- **WHEN** le contenu est redigé
- **THEN** la redaction se termine en moins d'une seconde
- **AND** le texte rendu est identique au contenu, sans `OversizedSecretException`

#### Scenario: CDATA légitime contenant un chevron
- **GIVEN** un contenu `<password><![CDATA[a<b-secret]]></password>`
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est `<password>[REDACTED]</password>`

### Requirement: Un JWT reste masqué quel que soit le séparateur qui le précède
Un JWT, formé de trois segments base64url séparés par `.` dont le premier commence par `eyJ`, SHALL être remplacé par `[REDACTED]` lorsqu'il est précédé d'un début de texte, d'une espace, d'un `=`, d'un `:` ou d'un `-`.

#### Scenario: JWT isolé
- **GIVEN** un contenu `jwt ` suivi d'un JWT de trois segments de 10 caractères ou plus
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est `jwt [REDACTED]`

#### Scenario: JWT après un tiret
- **GIVEN** un contenu `id-` suivi immédiatement d'un JWT de trois segments de 10 caractères ou plus
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est `id-[REDACTED]`
- **AND** aucun segment du JWT n'apparaît dans le texte rendu

### Requirement: Un élément XML au nom composé est redigé
Un élément XML sur une ligne, dont le nom se termine par une clé sensible placée en début de nom ou après `.`, `-`, `_` ou `:`, SHALL voir sa valeur ou son CDATA remplacé par `[REDACTED]`. Si cette valeur dépasse 4 096 caractères, la redaction SHALL refuser le contenu sans publier la valeur.

#### Scenario: Nom composé par un tiret ou un tiret bas
- **GIVEN** les contenus `<db-password>v</db-password>`, `<db_password>v</db_password>`, `<my-token>v</my-token>` et `<app.db-password>v</app.db-password>`, où `v` vaut `hunter2-value`
- **WHEN** chacun est redigé
- **THEN** la valeur de chaque élément est remplacée par `[REDACTED]` et les balises sont conservées

#### Scenario: Clé sensible contenant un séparateur
- **GIVEN** les éléments `<api_key>`, `<api-key>`, `<access_key>`, `<private_key>`, `<client_secret>` et `<db.password>` portant chacun la valeur `hunter2-value`
- **WHEN** chacun est redigé
- **THEN** la valeur de chaque élément est remplacée par `[REDACTED]`

#### Scenario: Nom qui ne se termine pas par une clé sensible
- **GIVEN** les éléments `<tokenizer>`, `<mytoken>` et `<password_hint>` portant chacun une valeur
- **WHEN** chacun est redigé
- **THEN** le texte rendu est identique au contenu

#### Scenario: Valeur d'un nom composé au-delà de la borne
- **GIVEN** un élément `<db-password>` dont la valeur compte 4 097 caractères, puis le même élément avec 4 096 caractères
- **WHEN** chacun est redigé
- **THEN** le premier contenu est refusé et le message d'erreur ne contient aucune partie de la valeur
- **AND** la valeur du second est remplacée par `[REDACTED]`

#### Scenario: Préfixe d'espace de noms
- **GIVEN** le contenu `<wsse:Password Type="PasswordText">FAKE1</wsse:Password>`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `<wsse:Password Type="PasswordText">[REDACTED]</wsse:Password>`

#### Scenario: Préfixe d'espace de noms sensible
- **GIVEN** le contenu `<token:Name>visible</token:Name>`
- **WHEN** il est redigé
- **THEN** le texte rendu est identique au contenu

#### Scenario: Autre élément à préfixe sensible
- **GIVEN** `<secret:Value>FAKE1</secret:Value>` et `<credentials:Key>FAKE2</credentials:Key>`
- **WHEN** la redaction est appliquée
- **THEN** les deux valeurs sont masquées

### Requirement: Une option de ligne de commande au nom composé est redigée
Une option `-` ou `--` dont le nom se termine par une clé sensible placée en début de nom ou après un `-` SHALL voir sa valeur, séparée par des espaces, remplacée par `[REDACTED]`.

#### Scenario: Clé sensible composée dans une option
- **GIVEN** les contenus `--api-key hunter2-value`, `--private-key hunter2-value`, `--access-key hunter2-value` et `--db-password hunter2-value`
- **WHEN** chacun est redigé
- **THEN** chaque valeur est remplacée par `[REDACTED]` et le nom de l'option est conservé

#### Scenario: Option qui ne se termine pas par une clé sensible
- **GIVEN** les contenus `--password-file conf.txt` et `--tokenizer simple`
- **WHEN** chacun est redigé
- **THEN** le texte rendu est identique au contenu

### Requirement: Un marqueur BEGIN qui n'ouvre pas une clé privée ne fait pas sauter le bloc suivant
Un bloc de clé privée complet, PGP compris, SHALL être remplacé par `[REDACTED]` en conservant ses séparateurs de lignes quand un marqueur `-----BEGIN ` qui n'ouvre pas une clé privée le précède : marqueur incomplet, littéral de code ou marqueur complet d'un autre type collé au sien. Un contenu sans bloc de clé privée SHALL rester inchangé par le remplacement des blocs.

#### Scenario: Ligne BEGIN incomplète avant un bloc RSA
- **GIVEN** un contenu formé d'une ligne `-----BEGIN `, puis d'un bloc `RSA PRIVATE KEY` complet dont le corps vaut `MIIfakebodyNOTAKEY0123`
- **WHEN** le contenu est redigé
- **THEN** le corps n'apparaît pas dans le texte rendu et le bloc est remplacé par `[REDACTED]`
- **AND** le texte rendu compte autant de séparateurs de lignes que le contenu

#### Scenario: Littéral de code avant un bloc RSA
- **GIVEN** un contenu formé de la ligne `if (line.startsWith("-----BEGIN ")) {}`, puis d'un bloc `RSA PRIVATE KEY` complet
- **WHEN** le contenu est redigé
- **THEN** la ligne de code est conservée et le corps du bloc n'apparaît pas dans le texte rendu

#### Scenario: Marqueur d'un autre type sans tirets de fin sur sa ligne
- **GIVEN** un contenu formé d'une ligne `-----BEGIN CERT`, puis d'un bloc `RSA PRIVATE KEY` complet
- **WHEN** le contenu est redigé
- **THEN** le corps du bloc n'apparaît pas dans le texte rendu

#### Scenario: Marqueur complet d'un autre type collé au vrai marqueur
- **GIVEN** un contenu dont la première ligne est `-----BEGIN CERTIFICATE-----BEGIN RSA PRIVATE KEY-----`, les deux marqueurs se terminant sur cette ligne, suivie d'un corps et de la ligne `-----END RSA PRIVATE KEY-----`
- **WHEN** le contenu est redigé
- **THEN** le corps n'apparaît pas dans le texte rendu

#### Scenario: Bloc PGP après une ligne BEGIN incomplète
- **GIVEN** un contenu formé d'une ligne `-----BEGIN `, puis d'un bloc `PGP PRIVATE KEY BLOCK` complet
- **WHEN** le contenu est redigé
- **THEN** le corps du bloc n'apparaît pas dans le texte rendu

#### Scenario: Marqueur incomplet sans bloc de clé privée
- **GIVEN** le contenu `x -----BEGIN foo` suivi d'une ligne `bar`
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est identique au contenu, sans `OversizedSecretException`

### Requirement: La fin d'un marqueur BEGIN est cherchée sur sa ligne
Un marqueur `-----BEGIN ` SHALL n'ouvrir une clé privée que si ses tirets de fin `-----` se trouvent avant le premier CR ou LF qui le suit. Un marqueur dont la fin n'est pas sur sa ligne SHALL ne déclencher aucun masquage au-delà de sa ligne, quel que soit le séparateur (LF, CRLF ou CR).

#### Scenario: Marqueur incomplet suivi plus loin d'un suffixe de clé
- **GIVEN** un contenu formé d'une ligne `-----BEGIN `, puis d'une ligne `"PRIVATE KEY-----"`, puis d'une ligne `visible`, sans ligne `-----END `
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est identique au contenu et ne contient pas `[REDACTED]`

#### Scenario: Suffixe de clé plus loin puis vrai bloc
- **GIVEN** le contenu du scénario précédent, suivi d'un bloc `RSA PRIVATE KEY` complet dont le corps vaut `MIIfakebodyNOTAKEY0123`
- **WHEN** le contenu est redigé
- **THEN** les trois premières lignes sont rendues inchangées, et le bloc seul est remplacé par `[REDACTED]`
- **AND** le corps n'apparaît pas dans le texte rendu et le texte rendu compte autant de séparateurs de lignes que le contenu

#### Scenario: Séparateurs CRLF et CR
- **GIVEN** le contenu de « Suffixe de clé plus loin puis vrai bloc », dont chaque séparateur est CRLF, ou chaque séparateur est CR
- **WHEN** le contenu est redigé
- **THEN** les trois premières lignes sont rendues inchangées, le corps n'apparaît pas dans le texte rendu, et chaque CR et LF du contenu est conservé

#### Scenario: Marqueur coupé sur deux lignes
- **GIVEN** un bloc dont le marqueur d'ouverture est coupé sur deux lignes : concaténation Java `"-----BEGIN RSA " +` puis `"PRIVATE KEY-----\n" +`, chaîne Python implicite, ou coupure par CRLF, avec un corps factice `MIIfakebodyNOTAKEY0123` et une ligne de fin
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est identique au contenu : ce marqueur n'ouvre pas de clé, limite connue et documentée

### Requirement: Un marqueur de clé privée est reconnu quelles que soient sa casse et ses blancs
Les mots `BEGIN`, `END` et le type d'un marqueur de clé privée SHALL être comparés sans tenir compte de la casse ASCII, et toute suite d'espaces, de tabulations ou d'espaces insécables (U+00A0) SHALL valoir un seul blanc après `BEGIN` ou `END` et entre les mots du type. La reconnaissance SHALL garder un coût linéaire et la règle de la fin du marqueur sur sa ligne.

#### Scenario: Marqueurs en minuscules
- **GIVEN** un bloc dont les marqueurs sont `-----begin rsa private key-----` et `-----end rsa private key-----`, avec le corps `MIIfakebodyNOTAKEY0123`
- **WHEN** le contenu est redigé
- **THEN** le bloc est remplacé par `[REDACTED]`, le corps n'apparaît pas dans le texte rendu et chaque CR et LF du contenu est conservé

#### Scenario: Tabulation ou espace insécable comme blanc
- **GIVEN** un bloc dont le marqueur d'ouverture porte une tabulation après `BEGIN`, ou une espace insécable entre les mots du type, et dont la ligne de fin porte le même type avec des espaces
- **WHEN** le contenu est redigé
- **THEN** le bloc est remplacé par `[REDACTED]` et le corps n'apparaît pas dans le texte rendu

#### Scenario: Suites de blancs différentes
- **GIVEN** un bloc dont le marqueur d'ouverture porte deux espaces entre `PRIVATE` et `KEY`, ou dont les marqueurs d'ouverture et de fin portent des suites de blancs différentes entre les mêmes mots
- **WHEN** le contenu est redigé
- **THEN** le bloc seul est remplacé par `[REDACTED]` et le corps n'apparaît pas dans le texte rendu

#### Scenario: Séparateur CRLF
- **GIVEN** le contenu de « Marqueurs en minuscules », dont chaque séparateur est CRLF
- **WHEN** le contenu est redigé
- **THEN** le corps n'apparaît pas dans le texte rendu et chaque CR et LF du contenu est conservé

#### Scenario: Variantes non reconnues
- **GIVEN** un bloc dont les marqueurs ont moins de cinq tirets, une espace avant les tirets de fin, `BEGIN` collé au type, des tirets demi-cadratin, une lettre cyrillique ou un autre blanc Unicode (U+2003, U+3000, U+200B), ou un fichier au format PuTTY
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est identique au contenu

### Requirement: Un marqueur END hors début de ligne ferme le bloc à la fin de sa ligne
Un marqueur `-----END <type>-----` du type du bloc SHALL fermer ce bloc où qu'il se trouve sur sa ligne. S'il commence sa ligne, précédé au plus d'espaces, de tabulations, d'espaces insécables ou de tirets, le bloc SHALL s'arrêter après ses tirets de fin. Sinon, le bloc SHALL s'arrêter à la fin de la ligne du marqueur, avant son CR ou son LF, et le texte des lignes suivantes SHALL rester visible.

#### Scenario: Marqueur END au milieu d'une ligne
- **GIVEN** un bloc `RSA PRIVATE KEY` dont une ligne vaut `AAA-----END RSA PRIVATE KEY-----SECRETBODY`, suivie d'une ligne `-----END RSA PRIVATE KEY-----` puis d'une ligne `after`
- **WHEN** le contenu est redigé
- **THEN** le bloc est remplacé par `[REDACTED]` jusqu'à la fin de la ligne qui porte `SECRETBODY`, `SECRETBODY` n'apparaît pas dans le texte rendu, les deux lignes suivantes restent visibles et chaque CR et LF est conservé

#### Scenario: Clé de compte de service sur une ligne
- **GIVEN** un fichier JSON dont la ligne `"private_key"` porte tout le bloc, ses retours à la ligne échappés en `\n`, suivie d'une ligne `"client_email"`
- **WHEN** le contenu est redigé
- **THEN** le corps n'apparaît pas dans le texte rendu et la ligne `"client_email"` reste visible

#### Scenario: Concaténation de code et commentaire
- **GIVEN** un bloc écrit en concaténation de chaînes Java, ou en commentaire `//`, dont la ligne de fin porte `-----END RSA PRIVATE KEY-----` après d'autres caractères
- **WHEN** le contenu est redigé
- **THEN** le bloc est remplacé par `[REDACTED]` jusqu'à la fin de la ligne de fin, et la ligne suivante reste visible

#### Scenario: Blancs avant le marqueur END
- **GIVEN** un bloc dont la ligne de fin commence par une espace, une tabulation et une espace insécable avant `-----END RSA PRIVATE KEY-----`
- **WHEN** le contenu est redigé
- **THEN** le bloc est fermé par cette ligne et le texte qui la suit reste visible

### Requirement: Un marqueur END n'avale pas le marqueur BEGIN qui le suit sur sa ligne
Quand un marqueur `-----BEGIN ` qui ouvre une clé privée suit un `-----END <type>-----` sur la même ligne, le bloc fermé par ce `END` SHALL s'arrêter avant ce `BEGIN`, et le bloc suivant SHALL être remplacé par `[REDACTED]`. Les tirets qui suivent le type du `END` forment une seule suite, dont les cinq derniers valent tirets d'ouverture du `BEGIN`. Le texte entre le `END` et le `BEGIN` reste dans le bloc masqué.

#### Scenario: END au milieu d'une ligne puis BEGIN
- **GIVEN** un bloc `RSA PRIVATE KEY` dont la ligne de fin vaut `# -----END RSA PRIVATE KEY-----`, suivie sur la même ligne de `-----BEGIN EC PRIVATE KEY-----`, puis d'un corps `MIIfakebodyNOTAKEY0123` et d'une ligne `-----END EC PRIVATE KEY-----`
- **WHEN** le contenu est redigé, avec des séparateurs LF, CRLF ou CR
- **THEN** le corps des deux blocs n'apparaît pas dans le texte rendu et chaque CR et LF du contenu est conservé

#### Scenario: END en début de ligne puis BEGIN sur la même ligne
- **GIVEN** un bloc dont la ligne de fin commence par `-----END RSA PRIVATE KEY-----`, suivie sur la même ligne de `-----BEGIN EC PRIVATE KEY-----`, puis d'un corps et de la ligne de fin du second bloc
- **WHEN** le contenu est redigé
- **THEN** le corps du second bloc n'apparaît pas dans le texte rendu

#### Scenario: Tirets de fin partagés avec l'ouverture
- **GIVEN** un contenu où les tirets de fin de `-----END RSA PRIVATE KEY-----` sont aussi les tirets d'ouverture de `BEGIN EC PRIVATE KEY-----`, que le `END` commence sa ligne ou non
- **WHEN** le contenu est redigé
- **THEN** le corps du second bloc n'apparaît pas dans le texte rendu

#### Scenario: Six à neuf tirets entre le END et le BEGIN
- **GIVEN** un contenu où `-----END RSA PRIVATE KEY` est suivi, sur la même ligne, de six, sept, huit ou neuf tirets puis de `BEGIN EC PRIVATE KEY-----`, que le `END` commence sa ligne ou non
- **WHEN** le contenu est redigé, avec des séparateurs LF, CRLF ou CR
- **THEN** le corps des deux blocs n'apparaît pas dans le texte rendu et chaque CR et LF du contenu est conservé

#### Scenario: Deux clés sur une ligne JSON
- **GIVEN** une ligne JSON qui porte deux clés privées dont les retours à la ligne sont échappés en `\n`, suivie d'une ligne `"client_email"`
- **WHEN** le contenu est redigé
- **THEN** le corps des deux clés n'apparaît pas dans le texte rendu et la ligne `"client_email"` reste visible

#### Scenario: BEGIN d'un autre type sur la ligne du END
- **GIVEN** un bloc dont la ligne de fin porte `-----END RSA PRIVATE KEY-----` suivi de `-----BEGIN CERTIFICATE-----` et d'un texte
- **WHEN** le contenu est redigé
- **THEN** le bloc est remplacé par `[REDACTED]` jusqu'à la fin de cette ligne, texte compris, comme sans marqueur `BEGIN`

### Requirement: Une clé sensible placée en tête d'une chaîne citée est redigée
Quand une clé sensible suivie de `:` ou `=` commence juste après la quote ouvrante d'une chaîne qui ne se referme pas après la clé, la redaction SHALL remplacer la valeur par `[REDACTED]`, comme pour la même clé non citée. La valeur s'arrête au plus tard à la quote non échappée qui ferme la chaîne, et cette quote reste visible. Une clé citée suivie de sa quote fermante garde son traitement actuel.

#### Scenario: Six formes de l'audit
- **GIVEN** les contenus `String cs = "password=FAKEpass123;user=sa";`, `docker run -e "POSTGRES_PASSWORD=FAKEpass" postgres`, `- "POSTGRES_PASSWORD=FAKEpass"`, `curl -H "Authorization: token FAKEtok1234"`, `String s = "secret: FAKEsec";` et `env: ["TOKEN=FAKEtok123"]`
- **WHEN** chacun est redigé
- **THEN** aucune des valeurs factices n'apparaît dans le texte rendu et chaque clé reste visible

#### Scenario: Quote fermante conservée
- **GIVEN** le contenu `docker run -e "POSTGRES_PASSWORD=FAKEpass" postgres`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `docker run -e "POSTGRES_PASSWORD=[REDACTED]" postgres`

#### Scenario: Clés citées JSON inchangées
- **GIVEN** le contenu `{"password": "FAKEa", "token": "FAKEb"}`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `{"password": "[REDACTED]", "token": "[REDACTED]"}`

### Requirement: Une clé camelCase qui se termine par un composant sensible est redigée
Une clé d'affectation SHALL être sensible quand ses derniers segments, découpés aux transitions d'une minuscule vers une majuscule, forment un composant sensible. Un composant sensible suivi d'un autre segment camelCase SHALL ne pas rendre la clé sensible. Les clés à séparateurs `_`, `.` ou `-` gardent leur règle.

#### Scenario: Champs camelCase de l'audit
- **GIVEN** les affectations `String dbPassword = "FAKEdb1";`, `private String jwtSecret = "FAKEjwt1";`, `String keystorePassword = "FAKEks1";`, `String myApiKey = "FAKEapi1";` et `awsSecretAccessKey = "FAKEaws1"`
- **WHEN** chacune est redigée
- **THEN** chaque valeur est remplacée par `[REDACTED]` et le nom du champ reste visible

#### Scenario: Composant sensible suivi d'un autre segment
- **GIVEN** les affectations `passwordHint="ordinary value"`, `passwordEncoder = "bcrypt"`, `tokenService = "svc"`, `maxTokens = 4096` et `Tokenizer tokenizer = new Tokenizer();`
- **WHEN** chacune est redigée
- **THEN** le texte rendu est identique au contenu

### Requirement: Une clé sensible écrite en indice cité est redigée
Une clé sensible écrite entre crochets comme littéral cité (`["clé"]` ou `['clé']`) et suivie de `=` SHALL voir sa valeur remplacée par `[REDACTED]`. L'indice reste visible.

#### Scenario: Indice de dictionnaire
- **GIVEN** les contenus `os.environ["DB_PASSWORD"] = "FAKEenv1"`, `config["password"] = "FAKEcfg1"` et `config['password'] = 'FAKEcfg2'`
- **WHEN** chacun est redigé
- **THEN** aucune valeur factice n'apparaît dans le texte rendu et chaque indice reste visible

#### Scenario: Indice non sensible
- **GIVEN** le contenu `config["timeout"] = "30"`
- **WHEN** il est redigé
- **THEN** le texte rendu est identique au contenu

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

#### Scenario: Préfixe de chaîne à la borne
- **GIVEN** une ligne `password: str = rb"""FAKE1` suivie d'une ligne `FAKE2"""`
- **WHEN** le contenu est redigé
- **THEN** ni `FAKE1` ni `FAKE2` n'apparaît dans le texte rendu
- **AND** avec le préfixe de trois lettres `rbf`, qu'aucune version de Python n'admet, la seconde ligne reste visible : limite connue

### Requirement: Une valeur sensible concaténée ou parenthésée est redigée jusqu'à la fin de l'expression
La redaction d'une valeur sensible citée SHALL s'étendre à chaque littéral cité relié par `+`, y compris derrière un opérande non littéral ou un retour à la ligne, sans supprimer de séparateur de lignes. Une valeur ouverte par `(`, ou un appel `Nom(…)` dont un argument est un littéral cité, SHALL être masqué jusqu'à la `)` correspondante sur sa ligne, ou jusqu'à la fin de la ligne. Hors de ces parenthèses, une virgule SHALL terminer la valeur, sauf pour une valeur non citée en tête de ligne.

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

### Requirement: Les clés AccountKey et SharedAccessKey sont sensibles
Les composants `account_key` et `shared_access_key`, avec séparateurs facultatifs comme les autres composants composés, SHALL être des composants de clé sensibles. La valeur d'une affectation `AccountKey=` ou `SharedAccessKey=` dans une chaîne de connexion est masquée jusqu'au `;` suivant.

#### Scenario: Chaînes de connexion Azure
- **GIVEN** les contenus `DefaultEndpointsProtocol=https;AccountName=acct;AccountKey=FAKEkey0==;EndpointSuffix=core.windows.net` et `Endpoint=sb://ns.servicebus.windows.net/;SharedAccessKeyName=root;SharedAccessKey=FAKEsak0=`
- **WHEN** chacun est redigé
- **THEN** ni `FAKEkey0==` ni `FAKEsak0=` n'apparaissent dans le texte rendu, et `AccountName=acct` et `EndpointSuffix=core.windows.net` restent visibles

### Requirement: Les jetons hf_, SG. et ya29. sont masqués ou refusés
Un jeton `hf_`, un jeton `SG.` suivi de 22 caractères, d'un `.` et de 43 caractères, ou un jeton `ya29.` SHALL être remplacé par `[REDACTED]`. Les familles `hf_` et `ya29.` SHALL appliquer la borne de corps des jetons à préfixe : masquage jusqu'à 255 caractères de corps, refus du contenu au-delà, sans publier le jeton.

#### Scenario: Jetons nominaux
- **GIVEN** des contenus portant un jeton factice `hf_`, `SG.` ou `ya29.` de longueur nominale, assemblé à l'exécution du test
- **WHEN** chacun est redigé
- **THEN** le jeton est remplacé par `[REDACTED]`

#### Scenario: Jeton ya29. contenant des points
- **GIVEN** un jeton factice `ya29.c.<40 caractères>.<10 caractères>` : le point fait partie du corps d'un jeton `ya29.`
- **WHEN** il est redigé
- **THEN** le jeton entier est remplacé par `[REDACTED]`, sans suffixe visible après le premier point

#### Scenario: Corps trop long
- **GIVEN** un contenu portant `hf_` ou `ya29.` suivi de 256 caractères de corps
- **WHEN** il est redigé
- **THEN** la redaction est refusée et le message d'erreur ne contient aucune partie du jeton

### Requirement: L'URL d'un webhook Slack est masquée
Dans une URL `https://hooks.slack.com/services/…`, la redaction SHALL remplacer par `[REDACTED]` le chemin qui suit `/services/` (barres obliques éventuellement échappées en JSON), pour les caractères alphanumériques, `_`, `-`, `/` et `\`, jusqu'à 4 096 caractères ; un chemin plus long SHALL faire refuser le contenu, sans publier de suffixe. Le schéma et l'hôte restent visibles.

#### Scenario: Webhook dans du code
- **GIVEN** le contenu `url = "https://hooks.slack.com/services/TFAKE0001/BFAKE0001/FAKEhookSecret0001"` placé dans un fichier JavaScript
- **WHEN** il est redigé
- **THEN** `FAKEhookSecret0001` n'apparaît pas dans le texte rendu et `https://hooks.slack.com/services/` reste visible

#### Scenario: Chemin borné
- **GIVEN** un chemin de webhook de 4 096 caractères, puis de 4 097 caractères
- **WHEN** chacun est redigé
- **THEN** le premier est remplacé par `[REDACTED]` et le second fait refuser la redaction (`OversizedSecretException`)

#### Scenario: Barres obliques échappées
- **GIVEN** une URL JSON `https:\/\/hooks.slack.com\/services\/T0\/B0\/FAKEslackesc`
- **WHEN** elle est redigée
- **THEN** `FAKEslackesc` n'apparaît pas dans le texte rendu

### Requirement: Le mot de passe d'un PasswordAuthentication, PGPASSWORD et DB_PASS sont redigés
Le mot de passe littéral de `new PasswordAuthentication(utilisateur, "…")` SHALL être remplacé par `[REDACTED]`, quel que soit le premier argument. Les composants `pgpassword` et `pass` SHALL être sensibles (`PGPASSWORD=`, `DB_PASS=`). Une forme dont la borne est dépassée SHALL faire refuser le contenu plutôt que laisser la valeur en clair.

#### Scenario: PasswordAuthentication
- **GIVEN** `new PasswordAuthentication("user", "FAKEpa".toCharArray())` et `new PasswordAuthentication(getUser(), "FAKEpa".toCharArray())`
- **WHEN** chacun est redigé
- **THEN** le mot de passe factice n'apparaît pas dans le texte rendu et les arguments non secrets restent visibles

#### Scenario: Variables PGPASSWORD et DB_PASS
- **GIVEN** `PGPASSWORD=FAKEpg` et `DB_PASS=FAKEpass`
- **WHEN** chacun est redigé
- **THEN** les valeurs factices n'apparaissent pas dans le texte rendu

#### Scenario: Premier argument ou blancs hors borne
- **GIVEN** un premier argument de 4 097 caractères avant le mot de passe, ou 33 blancs avant la valeur d'un `put("password", …)`
- **WHEN** chacun est redigé
- **THEN** la redaction est refusée (`OversizedSecretException`) ; à 4 000 caractères ou 32 blancs, le mot de passe est redigé

#### Scenario: Blancs entre le séparateur et la valeur
- **GIVEN** `"password":`, `config["password"] =`, `ALTER USER app IDENTIFIED BY` et `CREATE USER app PASSWORD`, chacun suivi de 32 puis de 33 blancs et d'une valeur citée
- **WHEN** chacun est redigé
- **THEN** à 32 blancs la valeur est redigée ; à 33 la redaction est refusée (`OversizedSecretException`)

#### Scenario: Valeur vide et valeur non citée
- **GIVEN** `password:` suivi de 40 blancs en fin de ligne, `password =` suivi de 40 blancs et d'un commentaire `#`, `"password:` suivi de 40 blancs et d'une quote qui referme la chaîne, `password:` suivi de 33 blancs et d'une valeur non citée, et `password` suivi de 40 blancs puis de `=#x`
- **WHEN** chacun est redigé
- **THEN** les trois premiers contenus sont rendus tels quels, sans refus ni marqueur (la valeur est vide), et une seconde redaction rend le même texte ; les deux derniers sont refusés (`OversizedSecretException`) : une valeur non citée derrière trop de blancs, et un `#` collé au séparateur, qui n'est pas un commentaire faute de blanc avant lui

### Requirement: Les familles ajoutées en v12 ne coupent pas une valeur masquée en entier
Les passes des familles ajoutées depuis la v12 (`ya29.`, `SG.`, `hf_`, webhook Slack, puis celles de la v15) SHALL s'appliquer après les passes de la v11 (jetons, `Bearer`, option, XML, affectations, URL) : une valeur que la politique précédente masquait en entier ne SHALL pas être coupée par le `[REDACTED]` d'une famille ajoutée, et nulle valeur masquée par elle ne SHALL devenir visible.

#### Scenario: Famille ajoutée dans une valeur masquée par la v11
- **GIVEN** `password = a hf_<24 caractères> b` et `Authorization: Bearer hf_<24 caractères>-suite`
- **WHEN** chacun est redigé
- **THEN** aucune partie de la valeur n'apparaît dans le texte rendu

#### Scenario: Famille de la v15 dans une valeur déjà masquée
- **GIVEN** `password = a dckr_pat_<27 caractères> b` et `Authorization: Bearer hvs.<24 caractères>-suite`
- **WHEN** chacun est redigé
- **THEN** aucune partie de la valeur n'apparaît dans le texte rendu

### Requirement: Les lignes privées d'une clé PuTTY sont masquées
Dans un contenu qui porte une ligne `PuTTY-User-Key-File-`, les lignes comprises entre une ligne `Private-Lines:` et la ligne `Private-MAC:` suivante SHALL être remplacées par `[REDACTED]`, ligne `Private-MAC:` comprise, en conservant chaque séparateur de lignes. Sans ligne `Private-MAC:`, le masquage va jusqu'à la fin du contenu. Les lignes publiques restent visibles.

#### Scenario: Fichier PuTTY dans un README
- **GIVEN** un bloc `PuTTY-User-Key-File-3: ssh-rsa`, `Encryption: none`, `Comment: fixture`, `Public-Lines: 1`, une ligne publique, `Private-Lines: 1`, un corps factice et `Private-MAC: 00`
- **WHEN** le contenu est redigé, avec des séparateurs LF, CRLF ou CR
- **THEN** le corps factice n'apparaît pas dans le texte rendu, la ligne publique reste visible et chaque CR et LF du contenu est conservé

#### Scenario: Ligne Private-MAC absente
- **GIVEN** le même bloc sans ligne `Private-MAC:`
- **WHEN** le contenu est redigé
- **THEN** le corps factice n'apparaît pas dans le texte rendu et la ligne publique reste visible

### Requirement: La redaction marquée est bornée et stable
Le texte que l'indexation marque comme redigé par la politique courante SHALL égaler trois passes successives de la redaction (qui valent deux passes dès que la redaction se stabilise) et SHALL rester inchangé par une passe de plus sur la sonde versionnée, séparateurs de lignes compris, sans refus.

#### Scenario: Corpus de la sonde de redaction
- **GIVEN** chaque cas de la sonde versionnée de redaction, en LF et en CRLF
- **WHEN** le contenu est redigé par la redaction marquée, puis redigé une fois de plus
- **THEN** le texte marqué égale la troisième passe de la redaction
- **AND** le second résultat est égal au premier, caractère pour caractère

#### Scenario: Contenus générés
- **GIVEN** des contenus générés, à graine fixe, qui mêlent blocs de clé privée, jetons et affectations de secrets
- **WHEN** chaque contenu est redigé par la redaction marquée, puis redigé une fois de plus
- **THEN** le texte marqué égale la troisième passe de la redaction et le second résultat est égal au premier
- **AND** aucune redaction ne lève de refus de redaction

#### Scenario: Forme que la politique ne rend pas idempotente
- **GIVEN** un contenu qui ne se stabilise qu'à la troisième passe (jeton à préfixe collé devant une clé, valeur commençant par `#`, valeur entre parenthèses)
- **WHEN** le contenu est redigé par la redaction marquée
- **THEN** la valeur n'apparaît pas dans le texte marqué

### Requirement: Un contenu redigé par l'indexation n'est pas redigé de nouveau par les index dérivés
Les sessions des index lexical et sémantique SHALL NOT repasser dans le redacteur un contenu que le pipeline d'indexation a marqué comme redigé par la politique courante, et SHALL rediger avant indexation tout contenu non marqué.

#### Scenario: Contenu marqué par le pipeline
- **GIVEN** un fichier contenant un secret, indexé par le pipeline d'indexation
- **WHEN** ses documents sont appliqués aux sessions lexicale et sémantique
- **THEN** le redacteur n'est appelé qu'une fois pour ce fichier, par le pipeline
- **AND** le texte indexé et le texte envoyé au fournisseur d'embeddings sont égaux au contenu redigé par le pipeline

#### Scenario: Contenu non marqué
- **GIVEN** un document dont le contenu contient un secret et n'est pas marqué comme redigé
- **WHEN** il est appliqué à une session lexicale ou sémantique
- **THEN** le secret n'apparaît ni dans l'index lexical ni dans le texte envoyé au fournisseur d'embeddings

#### Scenario: Contenu non marqué que la redaction refuse
- **GIVEN** un document non marqué qui contient une valeur sensible trop longue
- **WHEN** il est appliqué à une session lexicale ou sémantique
- **THEN** il est exclu de cet index seul et le reste du lot est indexé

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

#### Scenario: Nom à la borne de longueur
- **GIVEN** le contenu `{"name": "<nom>", "value": "FAKE1"}`, dont le nom compte 254 caractères et se termine par `_password`
- **WHEN** il est redigé
- **THEN** `FAKE1` n'apparaît pas dans le texte rendu
- **AND** avec un nom de 255 caractères, `FAKE1` reste visible : limite connue

#### Scenario: Propriétés de nœud devant le nom
- **GIVEN** les lignes `- name: !!str &x DB_PASSWORD` et `  value: FAKE1`
- **WHEN** le contenu est redigé
- **THEN** `FAKE1` n'apparaît pas dans le texte rendu
- **AND** avec trois propriétés (`!!str &x !y`), que YAML n'admet pas, `FAKE1` reste visible : limite connue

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

#### Scenario: Propriétés de nœud devant un scalaire de bloc
- **GIVEN** une ligne `password: !!str &x |` suivie d'une ligne `  FAKE1`
- **WHEN** le contenu est redigé
- **THEN** `FAKE1` n'apparaît pas dans le texte rendu
- **AND** avec trois propriétés (`!!str &x !y |`), que YAML n'admet pas, `FAKE1` reste visible : limite connue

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
Le mot de passe de l'option `-u` ou `--user` de `curl` et le littéral passé à `ConvertTo-SecureString` SHALL être masqués. Une variable passée à ces commandes reste visible. Quand les littéraux de plusieurs lignes d'une commande `curl` dépassent la borne de lecture et qu'une option d'identifiants les suit, la redaction SHALL refuser le contenu.

#### Scenario: Identifiants curl
- **WHEN** le contenu `curl -u admin:FAKEpass123 https://exemple.test` est redigé
- **THEN** le texte rendu vaut `curl -u admin:[REDACTED] https://exemple.test`

#### Scenario: Chaîne sécurisée PowerShell
- **WHEN** le contenu `ConvertTo-SecureString "FAKEpass123" -AsPlainText` est redigé
- **THEN** `FAKEpass123` n'apparaît pas dans le texte rendu

#### Scenario: Variable
- **WHEN** le contenu `ConvertTo-SecureString $value -AsPlainText` est redigé
- **THEN** le texte est inchangé

#### Scenario: Littéraux de plusieurs lignes devant les identifiants
- **GIVEN** une commande `curl` qui porte quatre options `-d` à littéral de deux lignes, puis `-u admin:FAKE1`
- **WHEN** le contenu est redigé
- **THEN** le texte rendu porte `-u admin:[REDACTED]`
- **AND** avec cinq littéraux de deux lignes, la redaction est refusée (`OversizedSecretException`) et le message ne contient pas `FAKE1`

#### Scenario: Littéraux nombreux sans identifiants
- **GIVEN** une commande `curl` qui porte cinq options `-d` à littéral de deux lignes, sans option `-u` ni `--user`
- **WHEN** le contenu est redigé
- **THEN** le texte rendu est identique au contenu, sans refus

#### Scenario: Commandes emboîtées
- **GIVEN** quatre commandes `curl` ouvertes chacune dans le littéral de la précédente, dont la dernière porte un littéral de deux lignes puis `-u admin:FAKE1`
- **WHEN** le contenu est redigé
- **THEN** `FAKE1` n'apparaît pas dans le texte rendu
- **AND** avec cinq commandes emboîtées, `FAKE1` n'est jamais publié : le contenu est refusé

### Requirement: Les noms de phrase de passe, de clé de chiffrement et les pluriels composés sont sensibles
Les composants `passphrase`, `encryption_key`, `signing_key`, `master_key`, `passwords`, `api_tokens`, `access_tokens` et `auth_tokens`, avec séparateurs facultatifs comme les autres composants, SHALL être sensibles dans une affectation, une option de ligne de commande et un élément XML. Les pluriels isolés `tokens` et `secrets` et les noms génériques en `_KEY` SHALL rester ordinaires.

#### Scenario: Affectations
- **GIVEN** `SSH_PASSPHRASE=FAKE1`, `passphrase: FAKE1`, `ENCRYPTION_KEY=FAKE1`, `JWT_SIGNING_KEY=FAKE1`, `masterKey = "FAKE1"`, `db_passwords=FAKE1` et `api_tokens=FAKE1`
- **WHEN** chacun est redigé
- **THEN** `FAKE1` n'apparaît dans aucun texte rendu et chaque clé reste visible

#### Scenario: Option et élément XML
- **GIVEN** `gpg --passphrase FAKE1 -d x` et `<passphrase>FAKE1</passphrase>`
- **WHEN** chacun est redigé
- **THEN** les textes rendus valent `gpg --passphrase [REDACTED] -d x` et `<passphrase>[REDACTED]</passphrase>`

#### Scenario: Témoins ordinaires
- **GIVEN** `maxTokens = 4096`, `max_tokens: 4096`, `tokens = 12`, `secrets: inherit`, `primary_key: id`, `masterKeyboard = 1` et `passphraseLength = 12`
- **WHEN** chacun est redigé
- **THEN** le texte rendu est identique au contenu

### Requirement: Une option sensible écrite en élément de liste voit l'élément suivant redigé
Quand un élément de liste est formé d'une seule option au nom sensible, la redaction SHALL remplacer par `[REDACTED]` l'élément suivant : littéral cité ou élément nu derrière une virgule, ou élément derrière le tiret de liste suivant au même retrait. Un élément suivant qui commence par `-` SHALL rester visible. Une quote doublée reste dans le littéral et un préfixe `b`, `r`, `f` ou `u` en fait partie. Derrière `(` ou `{`, seul un littéral cité est masqué. Un élément de plus de 4 096 caractères SHALL faire refuser le contenu.

#### Scenario: Forme exec et tableau JSON
- **GIVEN** `ENTRYPOINT ["app","--password","FAKE1"]`, `{"args": ["--api-key", "FAKE1"]}` et `args: [--password, FAKE1]`
- **WHEN** chacun est redigé
- **THEN** `FAKE1` n'apparaît dans aucun texte rendu, et l'option, les quotes et les crochets restent visibles

#### Scenario: Éléments sur des lignes successives
- **GIVEN** les lignes `args:`, `  - --password`, `  - FAKE1` et `  - --verbose`, puis un tableau JSON dont `"--password",` et `"FAKE1"` sont sur deux lignes, en LF, CRLF et CR
- **WHEN** chacun est redigé
- **THEN** `FAKE1` n'apparaît dans aucun texte rendu, `--verbose` reste visible et chaque séparateur de lignes est conservé

#### Scenario: Témoins ordinaires
- **GIVEN** `["--password-file", "conf.txt"]`, `["--tokenizer", "simple"]` et `["--password", "--verbose"]`
- **WHEN** chacun est redigé
- **THEN** le texte rendu est identique au contenu

#### Scenario: Élément à la borne
- **GIVEN** `["--password", "<valeur>"]` avec une valeur de 4 096 caractères
- **WHEN** il est redigé
- **THEN** la valeur est remplacée par `[REDACTED]`
- **AND** avec 4 097 caractères, la redaction est refusée et le message ne contient aucune partie de la valeur

#### Scenario: Quotes doublées et littéral préfixé
- **GIVEN** `['--password', 'FAKE1''FAKE2']` et `["--password", b"FAKE3,FAKE4"]`
- **WHEN** la redaction est appliquée
- **THEN** aucune des valeurs ne reste visible

#### Scenario: Option derrière une parenthèse ou une accolade
- **GIVEN** `List.of("--password","FAKE1")` et `new String[]{"--password", "FAKE2"}`
- **WHEN** la redaction est appliquée
- **THEN** les deux valeurs sont masquées
- **AND** `add_argument("--password", help="x")` reste inchangé

### Requirement: Une liste affectée à une clé sensible est redigée en entier
La valeur d'une clé sensible ouverte par `[` SHALL être remplacée par `[REDACTED]` jusqu'au `]` correspondant, sur la même ligne ou une ligne suivante, avec l'expression qui lui est collée. Les séparateurs de lignes SHALL être conservés. Sans `]` correspondant, le masquage va jusqu'à la fin de la ligne. Une apostrophe sans fermeture sur sa ligne et le contenu d'un commentaire ne cachent pas le `]`. Une liste de plus de 4 096 caractères SHALL faire refuser le contenu. Seule exception : un tableau affecté au nom `auth` dont le premier élément est un objet ou un nom suivi d'une virgule (routes, fonctions), lu comme une valeur ordinaire. Une classe niée et quantifiée (`[^"]*`) et, dans du code cité, ``[` `` n'ouvrent pas une liste. Des accolades de littéraux affectées à un tableau déclaré (`x[16] = {…}`) ou à un nom en `passwords` ou `tokens` SHALL être masquées comme une liste. Des accolades dont le début n'est pas lisible dans les 4 096 premiers caractères SHALL faire refuser le contenu sous ces noms.

Au-delà de quatre littéraux de plusieurs lignes dans une commande `curl` qui porte plus loin une option d'identifiants, le contenu SHALL être refusé, sauf quand la commande est écrite à l'intérieur d'un littéral de code source et qu'aucune fin de ligne échappée ne la prolonge avant le cinquième littéral.

#### Scenario: Liste sur une ligne
- **GIVEN** `passwords: [FAKE1, FAKE2]` et `{"password": ["FAKE1","FAKE2"], "user": "bob"}`
- **WHEN** chacun est redigé
- **THEN** ni `FAKE1` ni `FAKE2` n'apparaît dans les textes rendus et `"user": "bob"` reste visible

#### Scenario: Liste sur plusieurs lignes
- **GIVEN** un objet JSON dont `"password": [`, `"FAKE1",`, `"FAKE2"`, `],` et `"user": "bob"` occupent cinq lignes
- **WHEN** il est redigé
- **THEN** ni `FAKE1` ni `FAKE2` n'apparaît dans le texte rendu, `"user": "bob"` reste visible et le nombre de lignes est conservé

#### Scenario: Conversion Go
- **GIVEN** `password := []byte("FAKE1")`
- **WHEN** il est redigé
- **THEN** `FAKE1` n'apparaît pas dans le texte rendu

#### Scenario: Liste à la borne
- **GIVEN** `password = [<contenu>]` dont la liste, crochets compris, compte 4 096 caractères
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `password = [REDACTED]`
- **AND** avec 4 097 caractères, la redaction est refusée

#### Scenario: Long contenu ordinaire
- **GIVEN** un tableau de routes de plus de 4 096 caractères derrière `const auth = [`, l'expression `s/token=[^"]*//` et `"password": [` cité en code dans une page
- **WHEN** la redaction est appliquée
- **THEN** le contenu n'est pas refusé

#### Scenario: Liste dont la fermeture est masquée par un commentaire ou une apostrophe
- **GIVEN** `password = [` suivi de `/* l'un */ "FAKE1"]`, puis `passwords: [` suivi de `hunter'2, FAKE2 ]`
- **WHEN** la redaction est appliquée
- **THEN** aucune des valeurs ne reste visible

#### Scenario: Longue liste sous un nom de secret
- **GIVEN** `passwords`, `api_tokens` ou `password` suivi d'une liste de plus de 4 096 caractères dont le premier élément vaut `b"FAKE1"`, `"FAKE2".to_string()` ou `{ value: 'FAKE3' }`
- **WHEN** la redaction est appliquée
- **THEN** le contenu est refusé

#### Scenario: Liste niée qui n'est pas une expression rationnelle
- **GIVEN** `{"password": [^a,FAKE1]}`
- **WHEN** la redaction est appliquée
- **THEN** la valeur n'est pas publiée

#### Scenario: Identifiants de curl derrière plus de quatre littéraux
- **GIVEN** une commande `curl` portant cinq littéraux de plusieurs lignes, `$'…'`, collés à `-F` ou interpolés, puis `-u bob:FAKE1`
- **WHEN** la redaction est appliquée
- **THEN** `FAKE1` n'est pas publié

#### Scenario: Accolades de littéraux
- **GIVEN** `passwords = {"bob": "FAKE1", "eve": "FAKE2"}` et `char password[16] = {"FAKE3"}`
- **WHEN** la redaction est appliquée
- **THEN** aucune des valeurs ne reste visible

### Requirement: Une valeur non citée en tête de ligne est redigée au-delà de ses séparateurs internes
Pour une clé sensible non citée, seule en tête de ligne et hors de tout groupe ouvert, la valeur non citée SHALL être masquée jusqu'à la fin de la ligne ou jusqu'à un commentaire. Une virgule ou un point-virgule SHALL terminer la valeur seulement s'il finit la ligne ou précède une autre paire nom et séparateur. Dans un groupe ouvert, `,`, `;`, `}` et `]` SHALL continuer de terminer la valeur.

#### Scenario: Séparateur dans la valeur
- **GIVEN** `db.password=FAKE1,FAKE2`, `db.password=FAKE1;FAKE2`, `password: FAKE1}FAKE2`, `- DB_PASSWORD=FAKE1,FAKE2`, `export DB_PASSWORD=FAKE1,FAKE2` et `ENV DB_PASSWORD=FAKE1,FAKE2`
- **WHEN** chacun est redigé
- **THEN** ni `FAKE1` ni `FAKE2` n'apparaît dans les textes rendus

#### Scenario: Collections en ligne et objets
- **GIVEN** `{password: FAKE1, user: bob}`, `{"password": "FAKE1", "user": "bob"}` et un objet ouvert sur la ligne précédente qui contient `  password: FAKE1, user: bob`
- **WHEN** chacun est redigé
- **THEN** `FAKE1` n'apparaît dans aucun texte rendu, et `user`, `bob` et les accolades restent visibles

#### Scenario: Paire suivante d'une chaîne de connexion
- **GIVEN** la ligne `Password=FAKE1;User=sa`
- **WHEN** elle est redigée
- **THEN** le texte rendu vaut `Password=[REDACTED];User=sa`

#### Scenario: Séparateur ou commentaire final
- **GIVEN** `password = FAKE1;` et `password: FAKE1,FAKE2 # note`
- **WHEN** chacun est redigé
- **THEN** les textes rendus valent `password = [REDACTED];` et `password: [REDACTED] # note`

#### Scenario: Ligne prolongée
- **GIVEN** une ligne `db.password=FAKE1,FAKE2\` suivie d'une ligne `  FAKE3`
- **WHEN** le contenu est redigé
- **THEN** ni `FAKE1`, ni `FAKE2`, ni `FAKE3` n'apparaît dans le texte rendu

#### Scenario: Valeur à la borne
- **GIVEN** `db.password=` suivi d'une valeur de 4 096 caractères qui contient une virgule
- **WHEN** le contenu est redigé
- **THEN** la valeur est remplacée par `[REDACTED]`
- **AND** avec 4 097 caractères, la redaction est refusée

### Requirement: Une déclaration de tableau ou une déclaration typée à nom sensible est redigée
La redaction SHALL masquer le littéral cité affecté par `=` à un nom sensible suivi d'un indice de tableau (`[]`, `[16]`, `[MAX]`) ou d'un type d'un mot. Le nom, l'indice et le type restent visibles. Une comparaison (`==`) SHALL laisser le contenu inchangé.

#### Scenario: Déclarations C et Go
- **GIVEN** `char password[] = "FAKE1";`, `char password[16] = "FAKE1";`, `var dbPassword string = "FAKE1"` et `const password string = "FAKE1"`
- **WHEN** chacun est redigé
- **THEN** `FAKE1` n'apparaît dans aucun texte rendu, et le nom, l'indice et le type restent visibles

#### Scenario: Témoins ordinaires
- **GIVEN** `if (token[i] == "x")`, `char name[] = "visible";`, `var userName string = "visible"` et `password string`
- **WHEN** chacun est redigé
- **THEN** le texte rendu est identique au contenu

### Requirement: Une valeur sensible entre accents graves est redigée jusqu'à sa fermeture
Une valeur sensible ouverte par un accent grave SHALL être masquée au moins jusqu'à l'accent grave non échappé qui la ferme, sur la même ligne ou une ligne suivante, séparateurs de lignes conservés. Sans fermeture dans le contenu, elle SHALL être masquée jusqu'à la fin de la ligne. Au-delà de 4 096 caractères avant la fermeture, le contenu SHALL être refusé.

#### Scenario: Littéral JavaScript sur deux lignes
- **GIVEN** une ligne ``const password = `FAKE1`` , une ligne ``FAKE2`;`` et une ligne `const region = "eu";`
- **WHEN** le contenu est redigé, en LF, CRLF et CR
- **THEN** ni `FAKE1` ni `FAKE2` n'apparaît dans le texte rendu, et `const region = "eu";` et chaque séparateur de lignes sont conservés

#### Scenario: Fermeture absente
- **GIVEN** une ligne ``password = `FAKE1`` suivie d'une ligne `visible`, sans autre accent grave
- **WHEN** le contenu est redigé
- **THEN** `FAKE1` n'apparaît pas dans le texte rendu et `visible` y reste

#### Scenario: Littéral à la borne
- **GIVEN** un littéral de 4 096 caractères ouvert par ``password = ` `` et refermé
- **WHEN** le contenu est redigé
- **THEN** la valeur est remplacée par `[REDACTED]`
- **AND** avec 4 097 caractères, la redaction est refusée

### Requirement: Les familles de jetons ajoutées en v15 sont masquées ou refusées
Un jeton `gldt-`, `glrt-`, `hvs.`, `dop_v1_`, `shpat_`, `pypi-AgE`, `xapp-` suivi d'un chiffre et d'un tiret, `whsec_`, `GOCSPX-` ou `dckr_pat_` SHALL être remplacé par `[REDACTED]` quand son corps compte de 20 à 255 caractères. Dès 256 caractères, le contenu SHALL être refusé. Le point SHALL faire partie du corps d'un jeton `glpat-`, `gldt-` ou `glrt-`.

#### Scenario: Jetons nominaux
- **GIVEN** la phrase `see <jeton> here` pour un jeton factice de chaque famille, assemblé à l'exécution du test
- **WHEN** chacune est redigée
- **THEN** le texte rendu vaut `see [REDACTED] here`

#### Scenario: Jeton GitLab à points
- **GIVEN** `see glpat-<27 caractères>.01.<9 caractères> here`
- **WHEN** il est redigé
- **THEN** le texte rendu vaut `see [REDACTED] here`, sans suffixe visible

#### Scenario: Corps à la borne
- **GIVEN** pour chaque famille, un jeton dont le corps compte 255 caractères
- **WHEN** il est redigé
- **THEN** le jeton est remplacé par `[REDACTED]`
- **AND** avec 256 caractères, la redaction est refusée et le message ne contient aucune partie du jeton

#### Scenario: Identifiants voisins
- **GIVEN** `pypi-publish-with-attestations-v2`, `xapp-configuration-of-the-client`, `whsec_short` et `my-dckr_pat`
- **WHEN** chacun est redigé
- **THEN** le texte rendu est identique au contenu

### Requirement: Le jeton d'un webhook Discord et la signature d'une URL sont masqués
La redaction SHALL remplacer par `[REDACTED]` le chemin qui suit `/api/webhooks/`, numéro de version admis (`/api/v10/webhooks/`), sur `discord.com` ou `discordapp.com`, et la valeur du paramètre `sig` d'une URL. Le reste de l'URL reste visible. Au-delà de 4 096 caractères, le contenu SHALL être refusé.

#### Scenario: Webhook et URL signée
- **GIVEN** `https://discord.com/api/webhooks/1/FAKE1` et `https://acct.blob.core.windows.net/c?sv=1&sig=FAKE2%3D&se=2027`
- **WHEN** chacun est redigé
- **THEN** ni `FAKE1` ni `FAKE2` n'apparaît dans les textes rendus, et l'hôte, `sv=1` et `se=2027` restent visibles

#### Scenario: Paramètre voisin
- **GIVEN** `https://example.test/?design=1&signal=2`
- **WHEN** il est redigé
- **THEN** le texte rendu est identique au contenu

#### Scenario: Valeurs à la borne
- **GIVEN** un chemin de webhook Discord, puis une valeur `sig`, de 4 096 caractères
- **WHEN** chacun est redigé
- **THEN** la valeur est remplacée par `[REDACTED]`
- **AND** avec 4 097 caractères, la redaction est refusée

#### Scenario: Webhook Discord versionné
- **GIVEN** `https://discord.com/api/v10/webhooks/1/FAKE1`
- **WHEN** la redaction est appliquée
- **THEN** le chemin qui suit `/webhooks/` est masqué

### Requirement: Le diff Git servi en contexte est masqué d'après les versions complètes
Les lignes d'un diff Git local placé dans un contexte SHALL être celles des versions complètes du fichier après redaction : une valeur masquée dans le fichier entier SHALL l'être dans le diff, même quand son ouverture est hors du hunk. Les hunks et leurs numéros de ligne SHALL rester ceux des versions d'origine. Une ligne dont seul le secret change SHALL figurer dans le diff, valeurs masquées.

#### Scenario: Ouverture hors du hunk
- **GIVEN** un fichier suivi qui porte un scalaire YAML `token: |` de cinq lignes factices, un bloc de clé privée ou un heredoc sensible, et une modification de la seule ligne qui le suit
- **WHEN** un contexte qui retient ce fichier est construit, pour une modification non indexée puis indexée
- **THEN** aucune ligne factice de la valeur n'apparaît dans le contexte
- **AND** la ligne modifiée et l'en-tête `@@` du hunk sont présents

#### Scenario: Secret modifié
- **GIVEN** une ligne `password=FAKE1` remplacée par `password=FAKE2`
- **WHEN** le diff est servi
- **THEN** il porte une ligne supprimée et une ligne ajoutée `password=[REDACTED]`, sans `FAKE1` ni `FAKE2`

#### Scenario: Fichier ajouté ou supprimé
- **GIVEN** un fichier ajouté à l'index et un fichier supprimé de l'arbre de travail, chacun avec un secret factice
- **WHEN** le diff est servi
- **THEN** la version absente compte pour vide et aucun secret factice n'apparaît

#### Scenario: Diff sans secret
- **GIVEN** un fichier sans valeur sensible, dont une ligne change
- **WHEN** le diff est servi
- **THEN** ses hunks sont identiques à ceux que JGit produit pour les versions d'origine

### Requirement: Une version de fichier non redigeable retire son seul patch du diff
Quand une version d'un fichier du diff dépasse la taille maximale par fichier ou le reste du budget de découverte, est illisible, manque du dépôt ou est refusée par la redaction, le contexte Git SHALL omettre le patch de ce fichier, servir ceux des autres et ajouter un diagnostic avec son chemin relatif. Aucun extrait non redigé SHALL NOT être servi à sa place.

#### Scenario: Taille maximale
- **GIVEN** une taille maximale par fichier de `N` octets et un fichier modifié de `N` octets
- **WHEN** le diff est servi
- **THEN** son patch est présent
- **AND** avec `N + 1` octets, le patch est absent, les autres patchs sont présents et `gitDiagnostics` porte un diagnostic avec le chemin relatif

#### Scenario: Valeur sensible trop longue hors du hunk
- **GIVEN** un fichier qui porte une valeur sensible de 4 097 caractères et une modification sur une ligne éloignée
- **WHEN** le diff est servi
- **THEN** le patch de ce fichier est absent et le diagnostic ne contient aucune partie de la valeur

#### Scenario: Objet Git manquant
- **GIVEN** un dépôt dont l'objet de la version `HEAD` d'un fichier modifié est absent
- **WHEN** un contexte est construit
- **THEN** le patch de ce fichier est absent, les autres éléments Git restent servis et un diagnostic nomme ce fichier
