# Redaction des contenus sensibles

`SensitiveContentRedactor` (politique `secret-redaction-v15`, profil sémantique `content-v15`) masque les clés
privées (y compris `PGP PRIVATE KEY BLOCK`), les jetons structurés, les JWT, les
credentials URI et les affectations sensibles :

| Forme | Exemples |
|---|---|
| Jetons à préfixe | `ghp_`, `github_pat_`, `AKIA`/`ASIA`, `sk-` (`sk-proj-`, `sk-ant-`), `sk_live_`/`rk_test_`, `xoxb-` et autres `xox?-`, `AIza`, `glpat-`, `gldt-`, `glrt-`, `hvs.`, `dop_v1_`, `shpat_`, `pypi-AgE`, `xapp-`, `whsec_`, `GOCSPX-`, `dckr_pat_`, `npm_`, `hf_` (Hugging Face), `ya29.` (jeton d'accès Google, point compris dans le corps : `ya29.c.…`), `SG.<22>.<43>` (SendGrid) ; `hf_` et `ya29.` dès 20 caractères de corps |
| Webhook Slack | le chemin (lettres, chiffres, `_`, `/` et `\`, 4 096 au plus) qui suit `hooks.slack.com/services/`, barres obliques échappées en JSON comprises ; schéma et hôte restent visibles |
| Clé PuTTY | de `Private-Lines:` à la ligne `Private-MAC:` incluse (jusqu'à la fin du contenu sans `Private-MAC:`), dans un contenu qui porte `PuTTY-User-Key-File-` ; séparateurs de lignes conservés |
| En-tête HTTP | `Bearer <jeton>`, quelle que soit la clé qui le porte |
| URL | `scheme://user:motdepasse@hôte`, utilisateur éventuellement vide (`redis://:motdepasse@hôte`), dès 1 caractère de mot de passe, `@` compris (jusqu'au dernier `@` de l'autorité, que terminent `/`, `?`, `#` ou un blanc), `scheme://<jeton de 20 caractères ou plus>@hôte` |
| Ligne de commande | `--password <valeur>`, valeur citée, ou non citée jusqu'au prochain blanc, quotes intérieures comprises, et les options dont le nom se termine par `password`, `pwd`, `token`, `secret`, `api-key`, `access-token`…, en début de nom ou après un `-` (`--db-password`, `--api-key`, `--private-key`, `-token`) ; `--password-file` et `--tokenizer` ne sont pas sensibles |
| XML | `<password>…</password>` et les éléments dont le nom se termine par `secret`, `token`, `api_key`, `client_secret`, `access_key`, `private_key`…, en début de nom ou après `.`, `-`, `_` ou `:` (`<wsse:Password>`, `<db.password>`, `<db-password>`, `<db_password>`, `<my-token>`), avec des attributs ou un bloc CDATA, sur une ligne ; `<password_hint>`, `<mytoken>` et `<tokenizer>` ne sont pas sensibles |
| Affectations | voir ci-dessous |

`SecretAssignmentScanner` traite les affectations sans parser JSON/YAML complet :
clé ASCII simple ou composite avec séparateurs `.`, `_`, `-`, éventuellement
citée, puis `:` ou `=`, avec au plus 32 espaces/tabulations autour du séparateur.
Les composants sensibles sont `api_key`, `access_token`, `auth_token`,
`client_secret`, `secret_access_key`, `shared_access_key`, `access_key`,
`account_key`, `private_key`, `secret_key`, `pgpassword`, `password`, `passwd`,
`pwd`, `pass`, `secret`, `token`, `auth`, `credentials`, `authorization`, `passphrase`,
`encryption_key`, `signing_key`, `master_key`, `passwords`, `api_tokens`, `access_tokens` et `auth_tokens` ; les
séparateurs `_` ou `-` internes sont facultatifs (`secretKey`, `accessKey`). Un
composant est comparé à un segment entier de la clé : `tokenizer`, `author`,
`oauth`, `max_tokens` ou une sous-chaîne comme `notasecretvalue` ne constituent pas
une clé sensible. Une clé camelCase est sensible quand ses derniers segments,
découpés aux transitions d'une minuscule vers une majuscule, forment un composant
(`dbPassword`, `jwtSecret`, `keystorePassword`, `myApiKey`, `awsSecretAccessKey`,
`accountKey`, `sharedAccessKey`) ; un composant suivi d'un autre segment
(`passwordHint`, `passwordEncoder`, `tokenService`) ne l'est pas, ni une suite de
majuscules (`DBPassword`).

Formes d'affectation reconnues en plus du couple clé et `:` ou `=` (AUD-SEC-01 à AUD-SEC-03 de l'audit du 16/11/2026) :

| Forme | Exemple | Rendu |
|---|---|---|
| Clé en tête d'une chaîne citée (AUD-SEC-01) | `docker run -e "POSTGRES_PASSWORD=FAKE" postgres`, `String cs = "password=FAKE;user=sa";`, `- "POSTGRES_PASSWORD=FAKE"`, `curl -H "Authorization: token FAKE"`, `String s = "secret: FAKE";`, `env: ["TOKEN=FAKE"]` | `"POSTGRES_PASSWORD=[REDACTED]" postgres` : la valeur s'arrête à la quote non échappée qui ferme la chaîne, qui reste visible |
| Indice cité (AUD-SEC-02) | `os.environ["DB_PASSWORD"] = "FAKE"`, `config['password'] = 'FAKE'` | `config["password"] = "[REDACTED]"` |
| Appel `put`, `putIfAbsent`, `setProperty`, `setenv`, `Map.entry` (AUD-SEC-02, AUD-SEC-17) | `props.put("password", "FAKE")`, `System.setProperty("javax.net.ssl.keyStorePassword", "FAKE")`, `setenv("API_TOKEN", "FAKE", 1)`, `props.put(Constants.DB_PASSWORD, "FAKE")` | second argument littéral masqué, sur la ligne de la virgule ou la suivante ; premier argument visible. Une constante est sensible par son dernier segment après `.` |
| Paire Kotlin (AUD-SEC-17) | `mapOf("password" to "FAKE")` | `"password" to "[REDACTED]"` |
| Constructeur `PasswordAuthentication` (AUD-SEC-02) | `new PasswordAuthentication("user", "FAKE".toCharArray())` | second argument littéral masqué |
| SQL (AUD-SEC-02, AUD-SEC-17) | `CREATE USER app IDENTIFIED BY 'FAKE'`, `ALTER ROLE app WITH PASSWORD E'FAKE'`, `SET PASSWORD FOR 'u'@'%' = 'FAKE'` | littéral entre apostrophes masqué, casse indifférente ; le compte reste visible |
| Triple quote (AUD-SEC-03) | `password = """FAKE"""`, `password: str = dedent("""` | `"""[REDACTED]"""` jusqu'au même délimiteur, sur la même ligne ou une ligne suivante ; sans délimiteur fermant dans le contenu, jusqu'à la fin de la ligne |
| Concaténation (AUD-SEC-03, AUD-SEC-15) | `password = "abc" + sep + "FAKE";`, `"password=abc" + "FAKE"` | `"[REDACTED]";` : le masquage va jusqu'au dernier littéral que `+` relie à la valeur, opérandes intermédiaires compris (noms, appels, `new X(…)`, transtypages, méthodes appelées sur un littéral) ; un `+` peut finir une ligne ou ouvrir la suivante, et les séparateurs de lignes sont conservés. Un opérande final sans littéral reste visible |
| Arguments d'un appel (AUD-SEC-15) | `auth=HTTPBasicAuth('user', 'FAKE')` | `auth=[REDACTED]` : jusqu'à la `)` correspondante de la ligne, si un argument contient un littéral cité |
| Diff | `-token = "FAKE"`, puis `+  "token": "FAKE"` | les deux valeurs sont masquées : un opérande suivi de `=`, ou de `:` derrière un `+` en tête de ligne, est une clé et arrête la concaténation ; une option suivie d'un séparateur isolé est une affectation. Une expression sur plusieurs lignes n'est pas suivie dans un diff (limites) |
| Parenthèses (AUD-SEC-03) | `requests.get(url, auth=('user', 'FAKE'))` | `auth=([REDACTED]))` : jusqu'à la `)` correspondante de la ligne, parenthèses conservées ; si la valeur se prolonge après la `)` (`password = (String) "x";`), toute l'étendue de la valeur non citée est masquée sans parenthèses |

Formes propres aux fichiers de configuration, de déploiement et de script (politique v14) :

| Forme | Exemple | Rendu |
|---|---|---|
| Paire nom et valeur | `- name: DB_PASSWORD` puis `value: FAKE` ; `{"name": "DB_PASSWORD", "value": "FAKE"}` ; `<property name="password" value="FAKE"/>` | la valeur de `value` est masquée quand `name` ou `key`, casse indifférente, porte une clé sensible, dans les deux ordres. Les deux entrées sont dans le même objet : même accolade, même balise, ou même retrait dans la même entrée de liste. Un commentaire, une chaîne, un scalaire de bloc ou un objet imbriqué placé entre elles ne les sépare pas, ni une ligne d'action de modèle (`{{- if … }}`, `{% if … %}`, `<% if … %>`), quel que soit son retrait. Un `;` les sépare, sauf entre accolades quand il suit un membre affecté à un littéral (`{ name = "DB_PASSWORD"; value = "FAKE"; }`). Une paire commentée ligne à ligne (`#` ou `//`) est masquée, comme une valeur commentée derrière un nom sensible (`# value: FAKE`). Une liste ou un objet en `value` est masqué en entier, par la chaîne `"[REDACTED]"` derrière une clé citée. Au-delà de 128 portées imbriquées, un contenu qui porte un nom sensible est refusé ; un commentaire, une chaîne ou un scalaire a son propre compte, et ses ouvrants n'entrent pas dans celui du contenu. `valueFrom` n'est pas une valeur ; un nom à plusieurs mots n'est pas une clé |
| Scalaire YAML de bloc | `password: \|` ou `>-`, étiquette `!!binary` et commentaire admis | chaque ligne plus indentée que la clé devient `[REDACTED]` derrière son retrait ; les lignes vides restent |
| Heredoc | `db_password = <<EOF`, `<<-EOF`, `<<~EOF`, `<< EOF`, mot cité ou à tirets admis, y compris dans la parenthèse de la valeur (`$(cat <<EOF`, `trimspace(<<EOF`) | chaque ligne jusqu'au mot de fin, qui reste visible ; sans mot de fin, la seule ligne d'ouverture |
| Continuation | `db.password=\` ou `db.password=FAKE\`, puis la ligne suivante | chaque ligne reliée par un `\` final. Un `\` précédé d'un blanc derrière une valeur (`-e PASSWORD=x \`) continue une commande : la ligne suivante reste visible, sauf si un littéral reste ouvert (`PASSWORD="a \`) |
| Dockerfile | `ENV DB_PASSWORD FAKE`, `ARG DB_PASSWORD FAKE`, `ONBUILD ENV …`, casse indifférente | `ENV DB_PASSWORD [REDACTED]`, jusqu'à la fin de la ligne et de ses continuations ; une ligne vide ou de commentaire reste visible et n'arrête pas l'instruction. Hors majuscules et sans `ONBUILD`, la valeur doit être un seul mot ou un littéral cité, pour laisser la prose intacte |
| Directive C | `#define DB_PASSWORD "FAKE"` | `#define DB_PASSWORD [REDACTED]` ; avec un blanc derrière `#`, même exigence d'un seul mot ou d'un littéral. Une macro à paramètres (`DB_PASSWORD(x)`) est masquée quand sa valeur est un littéral |
| Affectation conditionnelle | `DB_PASSWORD ?= FAKE`, `??=`, `\|\|=` | `DB_PASSWORD ?= [REDACTED]` |
| Bloc Terraform `variable` | `variable "db_password" { default = "FAKE" }` | le `default` de premier niveau est masqué : littéral, heredoc, liste, objet ou appel (`tomap({…})`) entier. Les accolades des commentaires, des chaînes et des heredocs ne ferment pas le bloc |
| `curl`, casse indifférente, nom cité admis | `curl -u admin:FAKE`, `-uadmin:FAKE`, `-sSu`, `--user admin:FAKE`, `--user=admin:FAKE` | ce qui suit le premier `:` placé hors de `${…}` ; l'utilisateur et un `;` collé restent visibles. Une ligne prolongée, un commentaire entre deux lignes et un littéral de plusieurs lignes ne finissent pas la commande |
| `ConvertTo-SecureString` | `ConvertTo-SecureString "FAKE" -AsPlainText`, `-String 'FAKE'`, `-String:"FAKE"`, `$("FAKE")`, `"FAKE" \| ConvertTo-SecureString …` | littéral cité masqué, quotes doublées ou échappées comprises ; un mot nu l'est quand `-AsPlainText`, éventuellement abrégé, figure dans la commande, sauf entre parenthèses |

### Formes ajoutées par la politique v15

| Forme | Exemple | Rendu |
|---|---|---|
| Noms composés | `passphrase`, `encryption_key`, `signing_key`, `master_key`, `passwords`, `api_tokens`, `access_tokens`, `auth_tokens`, séparateurs facultatifs | sensibles dans une affectation, une option (`--passphrase`) et un élément XML. Les pluriels isolés `tokens` et `secrets` et les noms génériques en `_KEY` restent ordinaires |
| Option en élément de liste | `["app","--password","FAKE"]`, `args: [--password, FAKE]`, `- --password` puis `- FAKE` | l'élément suivant est masqué, 4 096 caractères au plus ; un élément qui commence par `-` reste visible ; derrière `(` ou `{` (`List.of(…)`, `new String[]{…}`), seul un littéral est masqué |
| Liste affectée à une clé sensible | `passwords: [FAKE, FAKE]`, `"password": [` sur plusieurs lignes, `password := []byte("FAKE")` | `[REDACTED]` jusqu'au `]` correspondant avec l'expression collée, séparateurs de lignes conservés ; jusqu'à la fin de la ligne sans `]` ; au-delà de 4 096 caractères, refus, sauf pour un tableau de routes ou de fonctions affecté à `auth` ; une liste vide reste visible ; les accolades de littéraux d'un tableau déclaré ou d'un nom en `passwords` ou `tokens` sont traitées de même |
| Tableau et déclaration typée | `char password[16] = "FAKE";`, `var dbPassword string = "FAKE"` | le littéral est masqué, nom, indice et type restent visibles ; `==` est ignoré |
| Accent grave | `` password = `FAKE` `` | masqué jusqu'à la fermeture non échappée, même sur une ligne suivante ; sans fermeture, jusqu'à la fin de la ligne ; 4 096 caractères au plus |
| Familles de jetons | `gldt-`, `glrt-`, `hvs.`, `dop_v1_`, `shpat_`, `pypi-AgE`, `xapp-<chiffre>-`, `whsec_`, `GOCSPX-`, `dckr_pat_` | corps de 20 à 255 caractères, refus à 256 ; le point fait partie du corps de `glpat-`, `gldt-` et `glrt-` |
| Webhook Discord et signature d'URL | `https://discord.com/api/webhooks/…`, `discordapp.com`, `/api/v10/webhooks/…`, `?sig=…` | le chemin ou la valeur (4 096 au plus) est masqué ; hôte, autres paramètres et `&` restent visibles |
| Élément XML à espace de noms | `<wsse:Password Type="…">FAKE</wsse:Password>` | le contenu est masqué |
| `curl` au-delà de ses bornes | cinq littéraux multilignes puis `-u nom:motdepasse` | le contenu entier est refusé (`OversizedSecretException`) : la commande ne serait pas lue jusqu'aux identifiants |

Les formats de jetons viennent du change de sécurité ; la documentation publique des fournisseurs confirme les préfixes
GitLab, Vault, Shopify et Stripe, mais aucun jeu de caractères ni aucune longueur maximale.

#### Fin d'une valeur non citée

Une clé sensible non citée, seule en tête de sa ligne (retrait, signe de diff, tiret de liste, `export` ou `ENV` admis)
et hors de tout groupe ouvert, voit sa valeur masquée jusqu'à la fin de la ligne ou jusqu'à un commentaire :
`db.password=FAKE,FAKE` ne laisse aucun fragment. Une virgule ou un point-virgule ne la termine que s'il finit la ligne
ou précède une autre paire (`Password=[REDACTED];User=sa`). La règle ne masque jamais moins que la lecture ordinaire,
qui s'applique partout ailleurs. Une valeur de plus de 4 096 caractères fait refuser le contenu.

```mermaid
flowchart TD
    debut(["Valeur nue après une clé sensible"]) --> tete{"Clé non citée, seule en tête de ligne ?"}
    tete -- non --> court["Fin au premier séparateur"]
    tete -- oui --> groupe{"Groupe ouvert avant la clé ?"}
    groupe -- oui --> court
    groupe -- non --> lire["Lire jusqu'à une virgule, un point-virgule, un commentaire ou la fin de ligne"]
    lire --> sep{"Virgule ou point-virgule ?"}
    sep -- non --> fin["Fin de la valeur"]
    sep -- oui --> suite{"Fin de ligne ou autre paire derrière ?"}
    suite -- oui --> fin
    suite -- non --> lire
```

Adaptation UML : diagramme d'activité écrit en flowchart ; un losange est une décision.

#### Limites déclarées de la politique v15

Restent visibles : `tokens = x` et `secrets: x` ; `APP_KEY=x`, `OPENAI_KEY=x` et les autres noms génériques en `_KEY` ;
une liste YAML sous `passwords:` dont les éléments sont sur les lignes suivantes ; un nom de paire de plus de
255 caractères ; un scalaire à trois propriétés de nœud ; un préfixe de littéral de trois lettres (`rbf"""`) ; une URL
de webhook Teams (`webhook.office.com/webhookb2/…`). En contrepartie, la redaction masque en trop le `}}` qui ferme une
expression `${{ … }}` en fin de ligne, `$env:` devant un nom de variable PowerShell affectée à un mot de passe, et
l'élément qui suit une option sensible citée dans une liste en prose.

Restent aussi visibles : le dictionnaire d'un nom au singulier au-delà de sa première virgule
(`password = {"a": "x", "b": "y"}`) ; les éléments qui suivent la première ligne d'un tableau de plus de
4 096 caractères affecté à `auth` et ouvert par un objet ou un nom (`auth = [ { value: "x" }, …`) ; les
identifiants de `curl` placés derrière plus de quatre littéraux multilignes quand la commande est écrite
à l'intérieur d'un littéral (`bash -c "curl …`, ou un guillemet seul devant elle sur sa ligne), y compris
quand une fin de ligne échappée ne vient qu'après le cinquième littéral ; le mot de passe de `curl` appelé par un
chemin cité (`"/usr/bin/curl" -u …`). Une liste ou une accolade trop longue fait refuser le contenu, même en prose
ou en code, et même sans longue liste quand son `]` est écrit dans une chaîne (`"token=[" + x + ']'`). L'exception
`auth` ne vaut que pour ce nom exact : ni `auth_routes`, ni un premier élément qui est un appel ou une fonction. Entre un élément à préfixe sensible et
une affectation, la règle ne distingue que `Name` : `<token:Name>x</token:Name>` reste visible, y compris si
`x` est un secret ; les autres éléments sont masqués. Un accent grave ouvert derrière une clé sensible et
refermé plus de 4 096 caractères plus loin fait refuser le contenu, même en prose. Une valeur vide suivie de `#`
(`passwords: #`) ou collée à `[]byte` peut être masquée davantage à une seconde passe, jamais moins.

Pour `curl` et `ConvertTo-SecureString`, une variable seule (`$PASS`, `${PASS}`, `$env:PASS`, `%PASS%`,
`{{ … }}`) reste visible. Le type du fichier n'est pas lu : une forme est reconnue par son texte, y compris
dans un diff, où le signe de tête de ligne compte comme du retrait.

Une virgule hors parenthèse de la valeur termine toujours la valeur
(`{"password": "FAKEa", "token": "FAKEb"}` masque les deux). Les modes de masquage sont
décrits par les deux organigrammes de la section « Vues ». `account_key` rend sensible une
colonne métier `account_key = 42` et `pass` une clé `pass_through: true` : c'est un
masquage en trop, jamais une fuite.

Les valeurs simples/doubles citées sont masquées en conservant les quotes,
y compris les échappements et apostrophes YAML doublées. Les scalaires non cités
(incluant nombres, booléens, `null`, valeurs courtes et vides) deviennent
`[REDACTED]`. Les espaces internes, Unicode, `:` et `#` sans espace précédent
font partie du scalaire. Virgule, `}`, `]`, point-virgule et fin de ligne le
terminent ; un `#` initial ou précédé d’espace/tabulation introduit un commentaire.
Hors de la règle de tête de ligne ci-dessus, une valeur qui contient une virgule
ou un crochet doit être citée. Les structures imbriquées ne sont pas interprétées.

Une quote simple ou double non fermée masque la valeur jusqu’à la fin de la ligne courante :
sa fermeture n'est jamais cherchée sur une autre ligne. LF, CRLF
et CR sont conservés à l’identique. La redaction est déterministe ; elle est idempotente sur les formes courantes (y compris une valeur vide derrière plus de 32 blancs, laissée telle quelle), mais pas sur trois classes d'entrées, où une seconde passe masque ou refuse ce que la première laisse : une valeur qui commence par `#` (`password = #`, `token=#x` : `password = [REDACTED]#` puis `password = [REDACTED]`, hérité de la v11) ; un jeton `hf_`, `ya29.`, `SG.` ou un chemin Slack collé devant une clé (`hf_…"password": FAKE1`) : les familles ajoutées en v12 passent après le scanner, dont le début de clé change une fois le jeton remplacé, de sorte que la valeur n'est masquée qu'à la seconde passe ; une option `--password "a\"FAKE1"` à guillemet échappé (hérité de la v11 : `PASSWORD_OPTION` s'arrête au premier guillemet, le suffixe reste visible). Le chemin d'indexation ne s'appuie donc pas sur l'idempotence : `redactMarked` repasse la redaction sur son résultat tant qu'il change, en trois passes au plus (écart 2) : sur main, chaque index dérivé recevait `redact²`, et le texte marqué masque au moins autant (`redact³`, égal à `redact²` dès que la redaction se stabilise) ; `SensitiveContentRedactorIdempotenceTest` rejoue chaque cas de la sonde en LF et en CRLF et des contenus générés à graine fixe, et vérifie que le texte marqué égale `redact³` et reste stable. Le plafond de trois passes ne garantit pas un point fixe : une forme rare peut encore changer à la quatrième passe, sans fuite démontrée. Les trois classes restent des limites connues de `redact` seul, sans fuite nouvelle par rapport à la v11 pour la première et la troisième.
Les noms composites sont parcourus linéairement, sans répétition regex récursive.
Une valeur dépassant 4 096 caractères (1 024 pour la partie utilisateur d’une
URL, 255 pour le corps d’un jeton à préfixe, compté après le préfixe `proj-` ou
`ant-` d’un jeton `sk-`) provoque un refus du contenu entier par `OversizedSecretException`, sans
suffixe secret ni valeur dans le message d’erreur. L’indexation exclut alors le
seul fichier concerné des index lexical et sémantique (diagnostic
`INDEX_REDACTION_LIMIT` dans le rapport) et le garde dans l’index structurel ; la
construction de contexte écarte le fragment, le skill ou l’élément concerné
(diagnostic `CONTEXT_REDACTION_LIMIT` ou exclusion publique). Le reste du projet
s’indexe et le contexte se construit avec les autres fragments.

Le refus d’un jeton à préfixe compte le corps sur la même classe de caractères
que le masquage (`\w` après `gh?_`, `github_pat_`, `sk_` et `rk_` ; lettres,
chiffres, `_` et `-` après `sk-`, `glpat-` et `xox?-`) et lit le même texte, après
remplacement des blocs de clé privée complets : un jeton collé à la ligne de fin
d’un tel bloc est masqué ou refusé comme un jeton isolé. Un jeton `sk-`, `glpat-`
ou `xox?-` précédé d’un `-` hors de ce cas (marqueur PEM d’un certificat, ligne
`-----END` sans bloc, identifiant à tirets comme `a-sk-…`) n’est ni masqué ni
refusé : l’ancrage écarte le milieu d’un identifiant à tirets.

Le test `SecretRedactionProbeTest` versionne la sonde de 132 cas : les 34 cas de
l’audit du 2026-10-17 (formats couverts, identifiants ordinaires laissés intacts) et
les 34 cas de l’audit du 16/11/2026, un par forme d’`AUD-SEC-01` à `AUD-SEC-05`
(clé en tête de chaîne, camelCase, indice, appels, SQL, constructeur, `PGPASSWORD`,
`DB_PASS`, triple quote, concaténation, tuple, URL à `@` ou à mot de passe court,
`AccountKey`, `SharedAccessKey`, `hf_`, `SG.`, `ya29.`, webhook Slack, clé PuTTY), les 18 cas d’`AUD-SEC-15` à `AUD-SEC-17` (15 formes
masquées depuis la v13 et 3 témoins laissés intacts), la limite `sshpass -p`, les deux côtés d’un diff et les 34
cas des formats de configuration (20 formes masquées depuis la v14 et 14 témoins laissés
intacts). Douze formes sont épinglées comme limite connue, dont les neuf de la v15 ci-dessus et : la valeur placée
sur la ligne suivant sa clé, la clé séparée de sa valeur par un blanc (`password hunter2`)
et l'option courte `sshpass -p`. `ConfigurationSecretRedactionTest` vérifie les rendus exacts
de ces formes en LF, CRLF et CR, leurs bornes et leur coût sur un contenu hostile : chaque
motif répété sur 400 000 caractères rend son résultat, ou son refus, sous un délai préemptif
de 10 s. La comparaison des durées de deux tailles, qui révèle une lecture quadratique, est
dans `RedactionThroughputBenchmarkTest` ([seuils](ci-and-supply-chain.md#openspec-performance-benchmark-thresholds)).

La protection s’applique avant indexation lexicale, embeddings, estimation et
sélection des fragments, puis à nouveau dans la projection publique
(`PublicOutputProjection`, `PublicContextPolicy`) aux frontières CLI/REST/MCP,
qui redige aussi `signature`, `qualifiedName`, `source` et `target` des symboles
et relations issus de SCIP, MINOS ou JDT. Les requêtes fournies par le client restent des données client et
ne sont pas assimilées aux diagnostics internes. Le code est dans le package fermé
`com.nexus.security.redaction` ([frontières](architecture-implementation.md#openspec-core-package-boundaries)). Voir
[recovery V011](release-and-recovery.md#mise-à-niveau-v011--formats-de-secrets),
[recovery V018](release-and-recovery.md#mise-à-niveau-v018--borne-des-jetons-sk-)
[recovery V019](release-and-recovery.md#mise-à-niveau-v019--voisinage-et-classe-des-jetons-à-préfixe),
[recovery V020](release-and-recovery.md#mise-à-niveau-v020--noms-composés)
[recovery V021](release-and-recovery.md#mise-à-niveau-v021--marqueur-begin-incomplet)
[recovery V022](release-and-recovery.md#mise-à-niveau-v022--end-puis-begin-sur-une-ligne)
[recovery V023](release-and-recovery.md#mise-à-niveau-v023--formes-daffectation)
[recovery V025](release-and-recovery.md#mise-à-niveau-v025--concaténations-et-formes-dappel)
[recovery V027](release-and-recovery.md#mise-à-niveau-v027--formats-de-configuration)
et [recovery V028](release-and-recovery.md#mise-à-niveau-v028--formes-de-valeur)
pour l’invalidation des dérivés construits sous une politique antérieure.

## OpenSpec secret-redaction

Spec : [`openspec/specs/secret-redaction/spec.md`](../../openspec/specs/secret-redaction/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

### Comportement existant vérifié

Les références renvoient aux méthodes et aux tests ; les numéros de ligne cités le sont pour les fichiers de redaction relus le 2026-11-11.

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | `POLICY_VERSION` vaut `secret-redaction-v15`. | `core/src/main/java/com/nexus/security/redaction/SensitiveContentRedactor.java:21` |
| [Existant vérifié] | Borne générale d'une valeur : `MAX_SECRET_CHARS = 4096` (redactor et scanner d'assignations). Bornes plus étroites : 1 024 pour la partie utilisateur d'une URL, et un corps de jeton à préfixe borné à 255 caractères (`OVERSIZED_TOKENS`). Pour `sk-`, `sk-proj-` et `sk-ant-`, masquage et refus comptent le même corps, après le préfixe optionnel : 255 caractères sont masqués, 256 refusés. Chaque famille bornée compte son corps sur la même classe au masquage et au refus : un jeton `xox?-`, `gh?_` ou `sk_live_` qui contient un `_` est masqué jusqu'à 255 caractères de corps et refusé à 256. | `SensitiveContentRedactor#MAX_SECRET_CHARS`, `#STRUCTURED_TOKENS` (un motif par famille), `#OVERSIZED_TOKENS` et les autres motifs `OVERSIZED_*` (dont le chemin de webhook Slack, refusé à 4 097 caractères) ; `SensitiveContentRedactorTest#masksSkTokenWhoseBodyHas255CharactersAfterItsPrefix`, `#refusesSkTokenWhoseBodyHas256CharactersWithoutPublishingAnyPartOfIt`, `#refusesSkTokensWhoseBodyHas256To260Characters`, `#masksShortTokenContainingAnUnderscore`, `#masksTokenWhoseBodyHas255CharactersIncludingAnUnderscore`, `#refusesTokenWhoseBodyHas256CharactersIncludingAnUnderscore` ; `SecretAssignmentScanner#MAX_SECRET_CHARS` |
| [Existant vérifié] | `redact` remplace d'abord les blocs de clés privées par `[REDACTED]`, puis refuse le contenu entier (`OversizedSecretException`) si une valeur de ce texte dépasse sa borne, puis masque sur ce même texte dans l'ordre : les neuf familles de jetons à préfixe de la v11 (une passe par famille, sautée quand le contenu ne contient pas son préfixe littéral), JWT, `Bearer`, option `--password`, éléments XML, assignations, puis (si le texte contient `://`) jeton et mot de passe d'URL, puis les familles ajoutées en v12 (`ya29.`, `SG.`, `hf_`, chemin de webhook Slack ; `EARLY_TOKEN_COUNT`) : placées avant, leur `[REDACTED]` couperait une valeur que la v11 masquait en entier (`Bearer hf_…-suite`, `password = a hf_… b`), et enfin les lignes des valeurs multilignes et les formes de configuration. Un jeton collé à la ligne de fin d'un bloc a donc le même voisinage au refus et au masquage. | `SensitiveContentRedactor.java:214-252` ; `SensitiveContentRedactorTest#masksTokenGluedToAPrivateKeyBlockWhoseBodyHas255Characters`, `#refusesTokenGluedToAPrivateKeyBlockWhoseBodyHas256Characters` |
| [Existant vérifié] | `replacePrivateKeyBlocks` cherche les tirets de fin d'un marqueur `-----BEGIN ` sur sa ligne seulement, en un balayage qui s'arrête au premier CR, LF ou `-----`. Un marqueur dont la fin n'est pas sur sa ligne, ou qui ne se termine ni par `PRIVATE KEY-----` ni par `PRIVATE KEY BLOCK-----`, n'ouvre pas de clé : la recherche reprend juste après son `-----BEGIN `. `BEGIN`, `END` et le type se comparent sans tenir compte de la casse ASCII ; toute suite d'espaces, de tabulations ou d'espaces insécables (U+00A0) vaut un seul blanc après `BEGIN` ou `END` et entre les mots du type, et les blancs de tête du type sont ignorés. Un bloc ouvert se ferme au premier `-----END` qui porte le même type, à la casse et aux suites de blancs près : après ses tirets si le marqueur commence sa ligne (précédé au plus de blancs ou de tirets), à la fin de sa ligne sinon. Un `-----BEGIN ` de clé privée placé après ce `-----END` sur sa ligne arrête le bloc avant lui, tirets partagés compris (`opensPrivateKeyAt`), et ouvre le bloc suivant ; la recherche s'arrête à ce `BEGIN` ou à la fin de la ligne, sans chercher la fin de ligne d'abord. Sans marqueur `-----END`, le bloc court jusqu'à la fin du contenu. Le remplacement conserve les CR et LF du bloc. | `SensitiveContentRedactor.java:526-565`, `nextMarker`, normalisation du type et recherche de la fin `:596-800`, `closingDashesOnMarkerLine` `:802-813` ; `SensitiveContentRedactorTest#privateKeyBlockAfterAMarkerThatOpensNoKeyIsRedacted`, `#markerWhoseClosingDashesAreNotOnItsLineOpensNoKey`, `#privateKeyMarkerIsRecognizedWhateverItsCaseAndBlanks`, `#endMarkerInTheMiddleOfALineClosesTheBlockAtTheEndOfItsLine`, `#endMarkerPrecededByBlanksOnItsLineClosesTheBlock`, `#serviceAccountKeyWithEscapedNewlinesHidesOnlyItsLine`, `#privateKeyBlockAfterAnEndMarkerOnTheSameLineIsRedacted`, `#twoKeysOnOneJsonLineAreBothRedacted`, `#beginOfAnotherTypeOnTheEndLineStillHidesTheRestOfTheLine`, `#endMarkerFollowedByAnIncompleteBeginKeepsClosingAtTheEndOfItsLine`, `#generatedBlocksFollowedByAnotherBlockOnTheSameLineNeverLeakABody`, `#privateKeyBlockRenderingWithoutTheV9DefectsIsUnchanged`, `#generatedPrivateKeyMarkerContentsRenderAsV9WhenV9HasNoDefect`, `#forgedPrivateKeyMarkerRepetitionsHaveBoundedCost`, `#endThenBeginRepetitionsHaveBoundedCost` |
| [Existant vérifié] | À 4 096 caractères la valeur est masquée ; à 4 097 le contenu est refusé et le message de l'exception ne contient pas la valeur. | `SecretAssignmentScanner.java:1020-1042` (`scalarEnd`), `:1063` (`requireWithinLimit`) ; `SensitiveContentRedactorTest#rejectsOversizedValuesWithoutPublishingAnySuffix` |
| [Existant vérifié] | `redactField` convertit un refus en `[REDACTED]` pour un champ court de sortie publique (signature, nom qualifié) au lieu de faire échouer la réponse. | `SensitiveContentRedactor.java:295-304` ; `PublicContextPolicy.java:43`, `:52` |
| [Existant vérifié] | À l'indexation, le fichier fautif est exclu des index lexical et sémantique, reçoit le diagnostic `INDEX_REDACTION_LIMIT` (chemin relatif et `valeur sensible dépassant la limite de redaction`, jamais la valeur) et reste analysé pour l'index structurel (la mise à jour SQLite est enregistrée avant la redaction). | `core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java` (`redactedOrNull` et son appelant, qui ajoute le chemin à `excludedPaths` et le diagnostic) |
| [Existant vérifié] | Un fichier indexé puis devenu non redigeable est retiré des index lexical et sémantique (`removeStaleDocuments`) ; en reconstruction complète, il n'est simplement pas réécrit. | `IndexDocumentPublisher.removeStaleDocuments` ; `ProjectIndexingServiceTest#anOversizedSecretExcludesOnlyItsFileFromDerivedIndexes` (partie lexicale) |
| [Existant vérifié] | `LuceneSearchIndex` et `SemanticIndexingService` écartent aussi, document par document, un contenu refusé (`WARNING` sur `System.Logger`, chemin relatif). | `LuceneSearchIndex.toLuceneDocumentOrNull` ; `SemanticIndexingService.redactOnce` |
| [Existant vérifié] | Construction de contexte : le fragment refusé est écarté seul, par `BudgetedContextSelector` (exclusion `<chemin> exclu : …`), `ContextBundle`, `ContextBudgetAllocator`, `SkillContextSelector` et, à la matérialisation, `ContextFragmentFactory` (diagnostic `CONTEXT_REDACTION_LIMIT`). | `BudgetedContextSelector.java:45-50` ; `ContextBundle.java:21-31` ; `ContextBudgetAllocator.java:96-102` ; `SkillContextSelector.java:38-44` ; `ContextFragmentFactory#create` |
| [Existant vérifié] | Un index Lucene n'est « présent » que si la donnée de commit `nexus.redaction.policy` égale `POLICY_VERSION` (et si sa [version d'analyse](search-ranking.md#openspec-lexical-text-analysis) est courante) ; sinon la recherche et le contexte sont refusés et l'indexation force une reconstruction complète. | `LuceneSearchIndex.isPresent`, `hasCurrentRedactionPolicy` ; `ProjectIndexingService` (`!searchIndex.isPresent(projectId)` force `fullRebuild`) ; `LuceneSearchIndexTest#redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy` |
| [Existant vérifié] | Les migrations `V011`, `V018`, `V019`, `V020`, `V021`, `V022`, `V023`, `V025`, `V027` et `V028` incrémentent `generation` de tous les projets et les repassent en `NOT_INDEXED` (`last_indexed_at = NULL`) ; le registre `projects` est conservé. | `core/src/main/resources/db/migration/V011__invalidate_secret_format_indexes.sql:6-21` ; `V018__invalidate_sk_token_bound_indexes.sql:6-15` ; `V019__invalidate_token_context_bound_indexes.sql:6-15` ; `V020__invalidate_composite_name_indexes.sql:6-15` ; `V021__invalidate_private_key_marker_indexes.sql:7-16` ; `V022__invalidate_end_begin_same_line_indexes.sql:6-15` ; `V023__invalidate_assignment_form_indexes.sql:8-17` ; `V025__invalidate_concatenation_and_call_form_indexes.sql:7-16` ; `V027__invalidate_configuration_format_indexes.sql:6-15` ; `SchemaMigratorConfigurationFormatUpgradeTest`, `SchemaMigratorConcatenationFormUpgradeTest`, `SchemaMigratorSkTokenBoundUpgradeTest`, `SchemaMigratorTokenContextBoundUpgradeTest`, `SchemaMigratorCompositeNameUpgradeTest`, `SchemaMigratorPrivateKeyMarkerUpgradeTest`, `SchemaMigratorEndBeginSameLineUpgradeTest`, `SchemaMigratorAssignmentFormUpgradeTest` (lignes relues le 2026-12-22, celles de `V027` le 2026-12-26) |
| [Existant vérifié] | Le profil sémantique est `content-v` + `CONTENT_PROFILE_VERSION` + `;redactionPolicy=` + `POLICY_VERSION` + bornes d'embedding ; un changement de `POLICY_VERSION` modifie donc le profil même sans toucher `CONTENT_PROFILE_VERSION`. | `SemanticIndexingService.CONTENT_PROFILE_VERSION`, `SemanticIndexingService.profileId` |
| [Existant vérifié] | v12 : `SecretAssignmentScanner` réexamine à `cursor + 1` une quote dont la clé n'est pas refermée, reconnaît les clés camelCase (transition d'une minuscule vers une majuscule, `COMPONENTS`), l'indice cité, les appels `put`, `setProperty` et `setenv`, `PasswordAuthentication`, le littéral SQL, la triple quote, la continuation `+` et la valeur parenthésée ; `SensitiveContentRedactor` ajoute `URI_CREDENTIAL` à mot de passe de 1 à 4 096 caractères jusqu'au dernier `@` de l'autorité (`URI_CREDENTIAL_LEGACY` conserve la forme v11 en second passage), les familles `hf_`, `ya29.`, `SG.` et le chemin du webhook Slack dans `STRUCTURED_TOKENS`, et `replacePuttyPrivateLines`. | `SecretAssignmentScanner.java:49` (`COMPONENTS`, composants développés), `:194` (`redactQuoted`), `:394` (`redactParenthesized`), `:479` (`nextValueStart`), `:660` (`quotedKeyValueStart`), `:728` (`passwordAuthenticationSecret`), `:761` (`firstArgumentEnd`), `:1020` (`scalarEnd`) ; `SensitiveContentRedactor.java:76` (`SLACK_WEBHOOK_PATH`), `:101` (`STRUCTURED_TOKENS`), `:166-176` (`URI_CREDENTIAL`), `:189` (`OVERSIZED_URI`), `:567` (`replacePuttyPrivateLines`) ; `SensitiveContentRedactorTest#sensitiveKeyRightAfterAnOpeningQuoteIsRedacted`, `#camelCaseKeyEndingWithASensitiveComponentIsRedacted`, `#quotedIndexWithASensitiveKeyIsRedacted`, `#sensitiveFirstArgumentRedactsTheSecondLiteral`, `#sqlPasswordLiteralIsRedacted`, `#tripleQuotedValueIsRedactedWholeOnItsLine`, `#concatenatedLiteralsAreRedactedToTheEndOfTheExpression`, `#parenthesizedValueIsRedactedToItsClosingParenthesis`, `#uriPasswordWithAtSignsOrFewCharactersIsRedacted`, `#azureConnectionStringKeysAreRedacted`, `#newTokenFamiliesAreRedactedAtNominalLength`, `#slackWebhookPathIsRedacted`, `#puttyPrivateLinesAreRedacted` |
| [Existant vérifié] | v13 : la suite d'une valeur citée va jusqu'au dernier littéral que `+` lui relie ; un appel ou un transtypage qui porte un littéral est masqué avec cette suite ; l'utilisateur d'une URL peut être vide ; `SET PASSWORD FOR`, `E'…'`, clé constante, `putIfAbsent`, `Map.entry` et l'infixe `to` sont reconnus. Un littéral suivi de `:` ou `=` est une clé, jamais la valeur de ces formes. | `SecretAssignmentScanner.java:160` (`literalCallEnd`), `:214` (`concatenationEnd`), `:288` (`operandEnd`), `:617` (`constantKeyValueStart`), `:680` (`literalValue`), `:818` (`setPasswordValue`), `:848` (`accountEnd`) ; `SensitiveContentRedactorTest#concatenationIsMaskedUpToItsLastLiteral`, `#concatenationCoversCastsConstructorsAndMethodCalls`, `#authenticationCallsAreMaskedWhateverTheirNameForm`, `#uriPasswordWithoutUserIsMaskedAtItsBoundAndRefusedJustAbove`, `#setPasswordForIsMaskedWhateverClosesItsHostString`, `#constantKeyIsSensitiveByItsLastSegmentOnly`, `#aLiteralThatIsItselfAKeyIsNotTakenForTheValue` |
| [Existant vérifié] | v14 : après le remplacement des clés privées et le refus des formes hors borne, `MultilineSecretScanner.find` repère les lignes qui prolongent une affectation sensible ; `apply` les masque dans le résultat des passes v13, par leur rang en CR et LF. `NamedValueSecretScanner`, `DeploymentSecretScanner` puis `CommandSecretScanner` lisent ce résultat et n'y remplacent que des valeurs : sur une même passe, aucune valeur masquée sous v13 ne redevient visible (exception entre passes : limites). Les deux premiers partagent `ConfigurationLexer` (commentaires, littéraux, heredocs, groupes) ; `NamedValueSecretScanner` tient la pile des portées ouvertes (`ConfigurationScope`) et lit le texte une fois, plus une fois les suites de lignes commentées. `MultilineSecretValue` borne un corps à 4 096 caractères. | `SensitiveContentRedactor.redact`, `redactConfigurationForms` ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#ordinaryConfigurationStaysIntact`, `#valueIsMaskedAtTheBoundAndRefusedJustAbove`, `#mixedLineSeparatorsDoNotShiftTheMaskedLines`, `#pairIsReadAtTheNestingBoundAndRefusedJustAbove`, `#hostileRepetitionHasBoundedCost`, `#costGrowsLinearlyWithTheContent`, `#generatedConfigurationKeepsItsLineSeparatorsAndStabilizes` |
| [Existant vérifié] | Non-régression : `RedactionV11Reference` recopie la boucle du scanner, la passe `Bearer` et les motifs d'URL v11 ; `#generatedAssignmentsNeverShowWhatV11Hid` vérifie sur un corpus généré qu'aucun fragment masqué sous v11 n'est visible sous v12. | `core/src/test/java/com/nexus/security/redaction/RedactionV11Reference.java` ; `SensitiveContentRedactorTest#generatedAssignmentsNeverShowWhatV11Hid`, `#v12RedactionIsIdempotent`, `#composedFragmentsOfTheNewFamiliesNeverShowWhatV11Hid`, `#v12AssignmentFormsHaveBoundedCost` |
| [Existant vérifié] | Un fichier de clé PuTTY (`.ppk`) n'est jamais indexé, comme tout [fichier sensible](indexing-pipeline.md#fichiers-sensibles). | `SensitiveFiles.SUFFIXES` ; `ProjectIgnoreMatcherSensitiveSuffixTest` |
| [Existant vérifié] | `SemanticIndexingService.vectorize` obtient le texte sûr de chaque document par `SearchDocument.safeContent()` (une fois par document) puis part de ce texte pour l'embedding et l'extrait. | `SemanticIndexingService.vectorize`, `redactOnce` ; `SemanticIndexingServiceTest#embedsAndExcerptsRedactedTextForEveryMarkKind` |
| [Existant vérifié] | `IndexDocumentPublisher` redige le contenu de chaque fichier une fois, par `SensitiveContentRedactor.redactMarked` (`redact³` borné : un appel pour un texte propre, deux pour un texte masqué puis stable, trois au plus), et publie un `SearchDocument` porteur d'un `RedactedText` marqué de `POLICY_VERSION`. `RedactedText` n'a aucun constructeur public ni fabrique hors du redacteur. Les sessions lexicale et sémantique réutilisent un contenu marqué à la version courante et redigent tout autre contenu (brut, ou marqué sous une autre version). | `core/src/main/java/com/nexus/security/redaction/RedactedText.java` ; `RedactedTextTest` ; `SensitiveContentRedactorIdempotenceTest#markedRedactionHidesAValueThatNeedsASecondPass` ; `LuceneSearchIndexTest#doesNotRedactAgainContentMarkedAtTheCurrentPolicyButRedactsOtherMarks` ; `ProjectIndexingBatchingTest#publishesEveryDocumentRedactedOnceAndMarkedAtTheCurrentPolicy` |

### Vues

Vue UML séquence — Que devient un fichier dont une valeur sensible dépasse la borne pendant l'indexation, et le reste du projet ? (existant)

```mermaid
sequenceDiagram
    participant Pub as IndexDocumentPublisher
    participant Red as SensitiveContentRedactor
    participant Lex as LuceneSearchIndex
    participant Sem as SemanticIndexingService
    participant Rep as IndexingReport

    loop chaque fichier scanné à publier
        Pub->>Pub: analyzeScannedFile puis updates.add (index structurel)
        Pub->>Red: redactMarked(contenu) via redactedOrNull
        alt valeur sensible trop longue (OversizedSecretException)
            Red-->>Pub: refus du contenu entier
            Pub->>Rep: diagnostic INDEX_REDACTION_LIMIT (chemin relatif, sans valeur)
            Note over Pub: chemin ajouté à excludedPaths, aucun SearchDocument créé
        else contenu redigé
            Red-->>Pub: texte avec [REDACTED]
            Pub->>Lex: document marqué dans le lot (texte réutilisé tel quel par la session)
            Pub->>Sem: document marqué dans le lot (texte réutilisé tel quel avant embedding)
        end
    end
    Pub->>Lex: removeStaleDocuments (applyChanges avec excludedPaths)
    Pub->>Sem: removeStaleDocuments (applyChanges avec excludedPaths)
    Note over Pub,Rep: le projet reste READY, les autres fichiers restent recherchables
```

Le fichier fautif n'entre ni dans le lot lexical ni dans le lot sémantique et son éventuelle ancienne version en est retirée ; les autres fichiers sont indexés normalement. Il reste dans l'index structurel. Les sessions lexicale et sémantique ne rejouent pas la redaction sur ce texte, marqué comme redigé à la version courante ; la barrière reste en place pour tout contenu non marqué ou marqué sous une autre version, qu'elles redigent avant indexation (voir [semantic-search.md](semantic-search.md)).

Exigences : `secret-redaction › Une valeur sensible trop longue n'exclut que son fichier`, `secret-redaction › Chaque document est redigé une fois avant l'embedding`.

Exigences ajoutées par `audit-1116-s5-frontieres-coeur-api-index` (archivé ; specs synchronisées dans `openspec/specs/`) : `secret-redaction › La redaction marquée est bornée et stable` (« Corpus de la sonde de redaction », « Contenus générés »), `› Un contenu redigé par l'indexation n'est pas redigé de nouveau par les index dérivés` (« Contenu marqué par le pipeline », « Contenu non marqué », « Contenu non marqué que la redaction refuse ») et le scénario modifié « Document redigé par le pipeline ». Les tests réels de chaque scénario sont dans la traçabilité du changement (`openspec/changes/archive/2026-12-18-audit-1116-s5-frontieres-coeur-api-index/design.md`, section « Traçabilité ») et dans [openspec-traceability.md](openspec-traceability.md).

Vue Organigramme — Dans quel ordre `redact` refuse-t-il ou masque-t-il, et que font les appelants d'un refus ? (existant)

```mermaid
flowchart TD
    A["redact(contenu)"] --> C["blocs de clés privées, y compris PGP, puis lignes privées PuTTY, remplacés par [REDACTED]"]
    C --> B{"valeur au-delà de sa borne dans ce texte ?; OVERSIZED_TOKENS, OVERSIZED_VALUE, OVERSIZED_URI"}
    B -- oui --> X["OversizedSecretException; contenu entier refusé, aucun suffixe publié"]
    B -- non --> ML["lignes des valeurs multilignes repérées"]
    ML --> D["jetons à préfixe hérités de v11, JWT, Bearer"]
    D --> E["option --password, éléments XML"]
    E --> F["SecretAssignmentScanner : assignations clé et valeur"]
    F --> G{"le texte contient ://"}
    G -- oui --> H["jeton et mot de passe d'URL"]
    G -- non --> L["jetons ajoutés en v12 : ya29., SG., hf_, webhook Slack"]
    H --> L
    L --> CF["lignes repérées, paires nom et valeur, déclarations de déploiement, curl et ConvertTo-SecureString"]
    CF --> R["texte redigé"]
    F -. "valeur d'assignation au-delà de 4 096" .-> X
    ML -. "corps multiligne au-delà de 4 096" .-> X
    CF -. "valeur au-delà de 4 096" .-> X
    X --> I{"appelant"}
    I -- "indexation" --> I1["fichier exclu des index lexical et sémantique; INDEX_REDACTION_LIMIT"]
    I -- "construction de contexte" --> I2["fragment, skill ou élément écarté; CONTEXT_REDACTION_LIMIT ou exclusion publique"]
    I -- "sortie publique d'un champ court" --> I3["redactField renvoie [REDACTED]"]
```

Le refus et le masquage lisent le même texte : un jeton collé à un bloc de clé privée y a le même voisinage. Le refus du contenu entier évite de publier le suffixe d'un secret trop long ; chaque appelant le transforme en exclusion locale plutôt qu'en échec global. Le test de bornes `SensitiveContentRedactorTest#boundedFormsAreRedactedAtTheBoundAndRefusedJustAbove` épingle N et N+1 pour `Bearer`, `--password`, `<password>` et la partie utilisateur d'une URL. `#unquotedOptionValueContainingAQuoteIsRedactedUpToTheNextBlank` et `#xmlValueAboveTheBoundIsRefusedEvenWhenItContainsABracket` couvrent une valeur d'option non citée qui contient une quote et une valeur XML simple qui contient `]`.

Exigences : `secret-redaction › Une valeur sensible trop longue n'exclut que son fichier`, `secret-redaction › Les formats de secrets courants sont redigés`, `secret-redaction › Les bornes étroites de redaction refusent le contenu`, `secret-redaction › Un jeton collé à un bloc de clé privée est masqué ou refusé`, `secret-redaction › Le masquage et le refus d'un jeton comptent la même classe de caractères`.

Vue Organigramme — Un jeton de la famille `sk-` est-il masqué ou refusé ? (existant)

```mermaid
flowchart TD
    A[contenu] --> B{"OVERSIZED_TOKENS : sk-, préfixe proj- ou ant- optionnel, 256 caractères de corps"}
    B -- trouvé --> R["OversizedSecretException, aucun extrait du jeton"]
    B -- absent --> C{"motif sk- : corps de 20 à 255"}
    C -- trouvé --> M["remplacement par [REDACTED]"]
    C -- absent --> N["aucun jeton sk- reconnu"]
```

Les deux motifs comptent le corps après le même préfixe optionnel, consommé de façon possessive : la borne de refus vaut la borne de masquage plus un, et aucune longueur de corps ne laisse un jeton reconnu en clair. `SensitiveContentRedactorTest` épingle 255 (masqué) et 256 (refusé) pour `sk-`, `sk-proj-` et `sk-ant-`, puis chaque longueur de 256 à 260 pour `sk-` ; `SecretRedactionProbeTest#skTokenFormatIsRedactedAtItsBoundAndRefusedAboveIt` garde le format de la sonde à sa borne.

Exigences : `secret-redaction › Un jeton sk- est masqué ou refusé à toute longueur de corps`.

Vue Organigramme — Quand une tentative du motif JWT peut-elle être sautée sans changer le résultat ? (existant)

```mermaid
flowchart TD
    A["candidat : eyJ à la position p"] --> W{"frontière de mot avant p ?"}
    W -- non --> P["échec de p seul : reprise en p + 1, le eyJ suivant peut suivre un tiret"]
    W -- oui --> B["fin e de la suite de caractères base64url qui contient p, calculée une fois par suite"]
    B --> C{"caractère en e égal à '.' et e - p - 3 au moins 10 ?"}
    C -- non --> R["aucun eyJ de la suite ne peut réussir : reprise en e"]
    C -- oui --> L{"e - p - 3 au plus 4096 ?"}
    L -- non --> S["seul un eyJ situé à partir de e - 4099 peut réussir : reprise au plus loin entre p + 1 et e - 4099"]
    L -- oui --> D["tentative du motif JWT à la position p"]
    D -- succès --> M["remplacement par [REDACTED], reprise après la fin du jeton"]
    D -- échec --> E["les segments 2 et 3 sont les mêmes pour tout eyJ suivant de la suite : reprise en e"]
```

Tous les `eyJ` d'une même suite base64url partagent la fin de leur premier segment : `redactJwts` ne retente donc pas les débuts qui ne peuvent pas réussir, et rend exactement le texte du motif seul, y compris pour un JWT précédé d'un `-`. Un `eyJ` collé à un caractère de mot échoue seul, et le début suivant de la suite est encore essayé. L'alternative CDATA des éléments XML suit la même idée : `redactXmlSecretElements` mémorise la fin du corps CDATA (premier `]`, CR ou LF) par un pointeur qui ne recule jamais, et les ouvertures comprises dans ce corps la partagent ; l'alternative de valeur simple reste évaluée à chaque ouverture, donc `<password><![CDATA[x <password>v</password>` masque la seconde valeur. Chaque caractère est balayé un nombre borné de fois : `SensitiveContentRedactorTest#forgedRepetitionOfJwtStartsIsRedactedUnchangedInUnderOneSecond` et `#forgedRepetitionOfCdataOpeningsIsRedactedUnchangedInUnderOneSecond` redigent 1 Mo de `eyJ-` ou de `<password><![CDATA[` en moins d'une seconde ; `#jwtAndCdataRenderingMatchesTheV8Patterns` et `#generatedJwtAndCdataContentsRenderAsWithTheV8Patterns` comparent le rendu aux motifs `JWT` et `XML_SECRET_ELEMENT` appliqués par `replaceAll`.

Exigences : `secret-redaction › Une répétition forgée de débuts de JWT ou de CDATA ne bloque pas la redaction`, `secret-redaction › Un JWT reste masqué quel que soit le séparateur qui le précède`.

Les noms d'élément XML et d'option sont consommés de façon possessive, puis un lookbehind de longueur bornée vérifie qu'ils se terminent par une entrée de `SENSITIVE_NAME` précédée du début du nom ou d'un séparateur (`.`, `-` ou `_` pour XML, `-` pour une option). Une clé qui contient elle-même un séparateur (`api_key`, `private-key`) reste reconnue, et un nom de 500 000 composants est traité sans retour arrière ni récursion (`SensitiveContentRedactorTest#compositeNameOfHalfAMillionComponentsHasBoundedCost`). `#xmlElementWhoseNameEndsWithASensitiveKeyIsRedacted`, `#xmlElementWhoseNameDoesNotEndWithASensitiveKeyIsKept`, `#compositeXmlNameValueIsRedactedAtTheBoundAndRefusedJustAbove`, `#optionWhoseNameEndsWithASensitiveKeyIsRedacted` et `#optionWhoseNameDoesNotEndWithASensitiveKeyIsKept` couvrent les scénarios.

Exigences : `secret-redaction › Un élément XML au nom composé est redigé`, `secret-redaction › Une option de ligne de commande au nom composé est redigée`.

Vue Organigramme — Où s'arrête un marqueur `-----BEGIN `, et où reprend la recherche quand il n'ouvre pas une clé ? (existant)

```mermaid
flowchart TD
    A["begin : prochain -----BEGIN à partir de cursor"] --> B{"trouvé ?"}
    B -- non --> Z["copier le reste, fin"]
    B -- oui --> C["balayer depuis begin + 11 jusqu'au premier CR, LF ou -----"]
    C --> L{"----- trouvé avant CR ou LF ?"}
    L -- non --> E["copier jusqu'à begin + 11; cursor = begin + 11"]
    L -- oui --> M["markerEnd : position des -----, plus 5"]
    M --> D{"marqueur terminé par PRIVATE KEY----- ou PRIVATE KEY BLOCK----- ?"}
    D -- non --> E
    E --> A
    D -- oui --> F{"-----END type----- trouvé après markerEnd ?"}
    F -- oui --> G["bloc remplacé par [REDACTED], CR et LF conservés; cursor = fin du bloc : après les tirets d'un END en début de ligne, avant un BEGIN de clé privée de sa ligne, sinon fin de sa ligne"]
    F -- non --> H["reste du contenu remplacé par [REDACTED], CR et LF conservés"]
    G --> A
```

Un marqueur dont la fin n'est pas sur sa ligne n'ouvre pas de clé. Une ligne `-----BEGIN ` incomplète, un littéral de code comme `if (line.startsWith("-----BEGIN ")) {}` ou une ligne `-----BEGIN CERT` ne font donc ni sauter le bloc suivant ni masquer la suite du contenu, quel que soit le séparateur (LF, CRLF ou CR). Un littéral dont la ligne se termine elle-même par `PRIVATE KEY-----` ouvre en revanche une clé (voir « Écarts et limites »). La reprise juste après `-----BEGIN ` retrouve aussi un vrai marqueur collé à un marqueur d'un autre type, dont les tirets de fin ouvrent la clé (`-----BEGIN CERTIFICATE-----BEGIN RSA PRIVATE KEY-----`). Entre ce point et les tirets trouvés il n'y a aucun `-----` : la reprise ne retrouve jamais le même marqueur, et chaque zone n'est balayée qu'un nombre borné de fois. `SensitiveContentRedactorTest#privateKeyBlockAfterAMarkerThatOpensNoKeyIsRedacted` couvre les blocs RSA et PGP placés derrière un marqueur qui n'ouvre pas de clé, et `#markerWhoseClosingDashesAreNotOnItsLineOpensNoKey` la fin de marqueur cherchée sur sa ligne, en LF, CRLF et CR. `#privateKeyBlockRenderingWithoutTheV9DefectsIsUnchanged` et `#generatedPrivateKeyMarkerContentsRenderAsV9WhenV9HasNoDefect` comparent le rendu à la boucle de `secret-redaction-v9`, recopiée dans le test, sur les contenus où elle ne saute aucun marqueur et ne cherche pas la fin au-delà de la ligne. `#forgedPrivateKeyMarkerRepetitionsHaveBoundedCost` redige sans changement 1 Mo de `-----BEGIN ` suivi de LF, de `-----BEGIN CERTIFICATE-----` suivi de LF, de `-----BEGIN ` répété sans séparateur, de `-----begin` suivi d'une tabulation et de `-----BEGIN` suivi d'une espace insécable, et masque un bloc ouvert suivi de 1 Mo de lignes `-----END ` incomplètes, sous 10 s.

Les mots `BEGIN`, `END` et le type se comparent sans tenir compte de la casse ASCII, et toute suite d'espaces, de tabulations ou d'espaces insécables vaut un seul blanc : `-----begin rsa private key-----`, `-----BEGIN\tRSA PRIVATE KEY-----` ou `-----BEGIN RSA PRIVATE  KEY-----` ouvrent une clé, et la ligne de fin peut porter le type avec d'autres suites de blancs. Le type du marqueur d'ouverture est normalisé une fois ; chaque occurrence de `-----` est examinée en temps constant, sans expression régulière. `#privateKeyMarkerIsRecognizedWhateverItsCaseAndBlanks` couvre ces variantes en LF et CRLF, pour un bloc complet et un bloc tronqué.

Un `-----END` qui commence sa ligne, précédé au plus de blancs ou de tirets, ferme le bloc après ses tirets. Un `-----END` placé après d'autres caractères ferme le bloc à la fin de sa ligne : dans `AAA-----END RSA PRIVATE KEY-----SECRETBODY`, `SECRETBODY` est masqué avec le bloc, et les lignes suivantes restent visibles. Une clé de compte de service JSON écrite sur une ligne avec des `\n` échappés ne masque ainsi que sa ligne, comme un bloc écrit en concaténation de chaînes ou en commentaire (`#endMarkerInTheMiddleOfALineClosesTheBlockAtTheEndOfItsLine`, `#endMarkerPrecededByBlanksOnItsLineClosesTheBlock`, `#serviceAccountKeyWithEscapedNewlinesHidesOnlyItsLine`, `#javaConcatenatedKeyHidesUpToTheEndOfItsEndLine`, `#commentedKeyHidesUpToTheEndOfItsEndLine`). `#forgedPrivateKeyMarkerRepetitionsHaveBoundedCost` couvre aussi un type de 500 000 blancs suivi de 40 000 lignes `-----END` candidates.

Quand un `-----BEGIN ` de clé privée suit le `-----END` sur la même ligne, le bloc s'arrête avant lui et le bloc suivant est masqué à son tour : `# -----END RSA PRIVATE KEY----------BEGIN EC PRIVATE KEY-----` ouvre le second bloc, que le `END` commence sa ligne ou non, et quel que soit le nombre de tirets entre le type du `END` et `BEGIN` : les tirets qui suivent le type forment une seule suite, dont les cinq derniers peuvent être les tirets d'ouverture du marqueur suivant (`-----END X-----BEGIN Y-----`, ou six à neuf tirets entre `X` et `BEGIN`). Le texte entre le `END` et ce `BEGIN` reste dans le bloc masqué. Un `BEGIN` d'un autre type n'arrête pas le bloc : tout le reste de la ligne est masqué, un `BEGIN` incomplet aussi. La recherche s'arrête au premier `BEGIN` de clé privée ou au premier CR ou LF, sans chercher d'abord la fin de la ligne : une longue ligne de blocs successifs resterait sinon quadratique. `#privateKeyBlockAfterAnEndMarkerOnTheSameLineIsRedacted` couvre les formes en LF, CRLF et CR, `#twoKeysOnOneJsonLineAreBothRedacted` deux clés de compte de service sur une ligne, `#beginOfAnotherTypeOnTheEndLineStillHidesTheRestOfTheLine` et `#endMarkerFollowedByAnIncompleteBeginKeepsClosingAtTheEndOfItsLine` le `BEGIN` qui n'ouvre pas de clé. `#generatedBlocksFollowedByAnotherBlockOnTheSameLineNeverLeakABody` génère 20 000 contenus de un à trois blocs (types RSA, EC, `PRIVATE KEY` et PGP, préfixes de commentaire, jonctions vides, avec espace, avec texte collé, avec tirets partagés ou avec six à neuf tirets ; LF, CRLF et CR) et vérifie qu'aucun corps ne reste en clair. `#endThenBeginRepetitionsHaveBoundedCost` redige en moins de 10 s environ 1 Mo de cycles `BEGIN … END` sur une seule ligne ou à raison d'un par ligne, de `-----BEGIN CERTIFICATE ` répétés après un `END`, de tirets après un `END`, et de `-----x ` après un `END` en début de ligne.

Exigences : `secret-redaction › Un marqueur BEGIN qui n'ouvre pas une clé privée ne fait pas sauter le bloc suivant`, `secret-redaction › La fin d'un marqueur BEGIN est cherchée sur sa ligne`, `secret-redaction › Un marqueur de clé privée est reconnu quelles que soient sa casse et ses blancs`, `secret-redaction › Un marqueur END hors début de ligne ferme le bloc à la fin de sa ligne`, `secret-redaction › Un marqueur END n'avale pas le marqueur BEGIN qui le suit sur sa ligne`.

Vue Organigramme — Comment le scanner décide-t-il qu'une position ouvre une valeur sensible ? (cible v12)

```mermaid
flowchart TD
    A["position cursor : caractère de clé ou quote, non précédé d'un caractère d'identifiant"] --> Q{"quote ouvrante ?"}
    Q -- non --> K["lire la clé non citée"]
    Q -- oui --> C{"quote fermante juste après la clé ?"}
    C -- non --> R["réexaminer à cursor + 1 comme clé non citée (AUD-SEC-01), fin de valeur bornée par cette quote"]
    R --> K
    C -- oui --> KC["clé citée"]
    K --> S{"clé sensible ? segments _ . - à toute position, ou segments camelCase finaux, account_key, shared_access_key, pgpassword et pass compris"}
    KC --> S
    S -- non --> SQ{"IDENTIFIED BY ou PasswordAuthentication ?"}
    SQ -- non --> N["cursor suivant"]
    SQ -- oui --> V
    S -- oui --> T{"ce qui suit la clé"}
    T -- "blancs puis : ou =" --> V["début de valeur"]
    T -- "clé citée : quote puis ] puis blancs puis =" --> V
    T -- "clé citée : quote puis , puis littéral, dans put, setProperty ou setenv" --> V
    T -- "clé non citée password : blancs puis apostrophe" --> V
    T -- autre --> N
```

Le seul changement de chemin pour `AUD-SEC-01` est la branche « quote fermante absente », qui reprend à `cursor + 1` au lieu de sauter la clé. Une clé trouvée ainsi, juste après la quote ouvrante, borne sa valeur à la quote non échappée qui ferme la chaîne ; si la chaîne se ferme juste après la clé (`"Authorization: " + header`), la valeur est vide et rien n'est masqué. Les deux sorties ajoutées pour un indice et pour un appel ne s'ouvrent que pour une clé citée ; le nom de l'appel est lu à rebours depuis la parenthèse qui précède la quote ouvrante.

Exigences : `secret-redaction › Une clé sensible placée en tête d'une chaîne citée est redigée`, `secret-redaction › Une clé camelCase qui se termine par un composant sensible est redigée`, `secret-redaction › Une clé sensible écrite en indice cité est redigée`, `secret-redaction › Le second argument d'un appel put, setProperty ou setenv à clé sensible est redigé`, `secret-redaction › Le littéral SQL d'un mot de passe est redigé`, `secret-redaction › Les clés AccountKey et SharedAccessKey sont sensibles`.

Vue Organigramme — Où s'arrête une valeur sensible ? (cible v12)

```mermaid
flowchart TD
    V["début de valeur"] --> T3{"commence par triple quote ?"}
    T3 -- oui --> E3["fin = même délimiteur, sinon fin de ligne ; les lignes suivantes sont masquées par MultilineSecretScanner"]
    T3 -- non --> Q1{"commence par une quote ?"}
    Q1 -- oui --> E1["fin = quotedEnd"]
    Q1 -- non --> P{"commence par ( ?"}
    P -- oui --> EP["fin = ) correspondante sur la ligne, sinon fin de ligne"]
    P -- non --> ES["fin = scalarEnd, bornée par la quote englobante si réexamen"]
    E3 --> PL{"blancs, +, blancs, littéral cité ?"}
    E1 --> PL
    PL -- oui --> E1
    PL -- non --> F["remplacer par [REDACTED], délimiteurs conservés"]
    EP --> F
    ES --> F
```

Une virgule hors parenthèse termine toujours la valeur : `{"password": "FAKEa", "token": "FAKEb"}` garde la clé `"token"` reconnue. La borne de 4 096 caractères compte toute l'étendue masquée (littéraux concaténés ou parenthèses comprises) ; au-delà, `OversizedSecretException`. Le SQL et les familles de `SensitiveContentRedactor` (URL, jetons, webhook, PuTTY) sont des motifs ou boucles indépendants, appliqués à leur place dans `redact`.

Exigences : `secret-redaction › Une valeur sensible triple-quotée est redigée en entier`, `secret-redaction › Une valeur sensible concaténée ou parenthésée est redigée jusqu'à la fin de l'expression`, `secret-redaction › Le mot de passe d'une URL est redigé quels que soient sa longueur et ses @`, `secret-redaction › Les jetons hf_, SG. et ya29. sont masqués ou refusés`, `secret-redaction › L'URL d'un webhook Slack est masquée`, `secret-redaction › Les lignes privées d'une clé PuTTY sont masquées`.

Vue Organigramme — Comment un changement de politique invalide-t-il les index dérivés ? (existant)

```mermaid
flowchart TD
    P["POLICY_VERSION = secret-redaction-v15"] --> L["Lucene : commit nexus.redaction.policy"]
    P --> S["profileId sémantique : content-vN;redactionPolicy=secret-redaction-v15;…"]
    M["migrations V011, V018, V019, V020, V021, V022, V023, V025, V027 et V028 : generation + 1, NOT_INDEXED, last_indexed_at NULL"] --> N["registre des projets conservé"]
    L --> Q{"isPresent : version du commit égale POLICY_VERSION ?"}
    Q -- non --> F["lecture refusée, puis fullRebuild lexical à l'indexation"]
    Q -- oui --> K["index lexical réutilisable"]
    S --> T{"SemanticIndexProvenance compatible ?"}
    T -- non --> V["vecteurs reconstruits à la prochaine indexation sémantique"]
    T -- oui --> W["vecteurs réutilisables"]
```

Trois mécanismes se complètent : la dernière migration d'invalidation liée à la redaction (`V028`) invalide les projets déjà enregistrés, la donnée de commit Lucene invalide un index d'une autre politique, et le profil sémantique rend incompatible un index d'un autre profil. Le second mécanisme est testé sur son prédicat, pas de bout en bout (écart 1).

Exigences : `secret-redaction › Un changement de politique invalide les index dérivés`.

### Écarts et limites

- [Écart] 1 — Index lexical d'une ancienne politique : le code invalide et reconstruit (`LuceneSearchIndex.isPresent`, `ProjectIndexingService`). `LuceneSearchIndexTest#redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy` prouve qu'une donnée de commit `nexus.redaction.policy` absente ou différente de `POLICY_VERSION` est rejetée ; aucun test n'enchaîne ce rejet et la reconstruction complète dans `ProjectIndexingService`. Scénario partiellement prouvé.
- [Écart] 2 — « redigé une seule fois ». Seconde barrière retirée volontairement par `audit-1116-s5-frontieres-coeur-api-index` (AUD-PRF-03, gain non encore mesuré : tâche 8.4) : `IndexDocumentPublisher` redige et marque, les sessions réutilisent un contenu marqué à la version courante. La v12 n'étant pas idempotente sur quelques formes (écart ci-dessus), `redactMarked` repasse la redaction sur son résultat tant qu'il change, trois passes au plus. Sur main, l'éditeur redigeait une fois puis l'index lexical et l'index sémantique redigeaient chacun ce texte, en parallèle : chaque index recevait `redact²`, pour trois appels par fichier. Le texte marqué masque au moins autant (`redact³`) pour un ou deux appels (un contenu sans secret n'en coûte qu'un) ; le gain n'est pas encore mesuré (tâche 8.4). Aucun compteur d'appels n'est ajouté au redacteur (une commodité de test dans l'API de production) ; la preuve est structurelle : un test vérifie que le pipeline ne publie que des documents marqués à la version courante, un autre qu'une session ne redige pas de nouveau un contenu marqué courant (texte forgé laissé intact), contrairement à un contenu brut ou marqué sous une autre version, et `SensitiveContentRedactorIdempotenceTest` que le texte marqué égale `redact³` et reste stable sur la sonde et les contenus générés.
- [Écart] 3 — Profil `content-vN`. L'exigence demande d'incrémenter le profil sémantique à chaque changement de politique ; le profil inclut déjà `redactionPolicy=<POLICY_VERSION>` (`SemanticIndexingService.profileId`), donc il change de toute façon. L'incrément manuel de `CONTENT_PROFILE_VERSION` (règle de `.claude/rules/search-and-redaction.md`) n'est vérifié par aucun test ; seuls les contrats de documentation épinglent `secret-redaction-v14` et `content-v14` (`scripts/release/operational_doc_contracts.py`).
- [Écart] 4 — Le motif « chaque modification de redaction s'accompagne d'une migration » est une règle de processus : aucun test ne détecte une évolution de `SensitiveContentRedactor` sans nouvelle migration (preuve manquante).
- Limites vérifiées : les 19 formats de la spec sont les 19 cas `auditFormat` de la sonde de 132 cas ; `SecretRedactionProbeTest#probeCountsItsCasesIncludingTheNineteenAuditFormats` affirme 132, 19, 12 limites connues et les 34 cas d'`AUD-SEC-01` à `AUD-SEC-05`. Les valeurs `secret-redaction-v5`, `secret-redaction-v6`, `secret-redaction-v7`, `secret-redaction-v8`, `secret-redaction-v9`, `secret-redaction-v10`, `secret-redaction-v11`, `secret-redaction-v12` et `secret-redaction-v13` (scénarios de migration) et `secret-redaction-v14` (courante) correspondent à `SchemaMigratorSecretFormatUpgradeTest`, `SchemaMigratorSkTokenBoundUpgradeTest`, `SchemaMigratorTokenContextBoundUpgradeTest`, `SchemaMigratorCompositeNameUpgradeTest`, `SchemaMigratorPrivateKeyMarkerUpgradeTest`, `SchemaMigratorEndBeginSameLineUpgradeTest`, `SchemaMigratorAssignmentFormUpgradeTest`, `SchemaMigratorConcatenationFormUpgradeTest`, `SchemaMigratorConfigurationFormatUpgradeTest` et à `POLICY_VERSION`. Aucun écart sur ces trois points.
- Limite : un jeton `sk-`, `glpat-` ou `xox?-` précédé d'un `-` qui n'appartient pas à un bloc de clé privée complet (après `-----END CERTIFICATE-----`, après une ligne `-----END … PRIVATE KEY-----` sans `BEGIN`, ou dans `a-sk-…`) n'est ni masqué ni refusé, à toute longueur : le masquage et le refus partagent l'ancrage `(?<![A-Za-z0-9_-])` (`SensitiveContentRedactor.notAfterDashToken`, appelé par `dashToken` et `OVERSIZED_TOKENS`). Aucun test n'épingle ce comportement.
- Limite : un marqueur coupé sur deux lignes n'ouvre pas de clé, conséquence de la règle « fin du marqueur sur sa ligne » : concaténation Java (`"-----BEGIN RSA " +` suivie de `"PRIVATE KEY-----\n" +`), chaîne Python implicite, coupure par CRLF. Le corps reste en clair ; la politique `secret-redaction-v9` le masquait. Aucun encodeur PEM ne coupe un marqueur. Le masquer ferait aussi masquer toute la suite d'une ligne `-----BEGIN ` suivie d'une ligne `"PRIVATE KEY-----"` (scénario « Marqueur incomplet suivi plus loin d'un suffixe de clé ») : une règle bornée ne distingue pas la coupure d'un littéral de parseur de celle d'une clé réelle. `SensitiveContentRedactorTest#markerSplitAcrossTwoSourceLinesOpensNoKey` et `#splitMarkerVariantsOpenNoKey` figent ce rendu.
- Limite : une ligne qui porte à la fois `-----BEGIN ` et `PRIVATE KEY-----`, quelle que soit leur casse, ouvre une clé ; sans ligne `-----END` du même type, tout le reste du contenu est masqué. C'est le cas d'un littéral de code comme `if (l.startsWith("-----BEGIN ") && l.endsWith("PRIVATE KEY-----")) {}`, ou d'une simple mention `-----begin private key-----` dans une page de documentation. C'est un masquage en trop, jamais une fuite. `SensitiveContentRedactorTest#codeLiteralEndingWithAKeySuffixMasksTheRestOfTheContent` fige ce rendu.
- Limite : ne sont pas reconnus comme marqueurs de clé privée, et leur corps reste en clair : moins de cinq tirets, une espace avant les tirets de fin (`-----BEGIN RSA PRIVATE KEY -----`), `BEGIN` collé au type (`-----BEGINRSA PRIVATE KEY-----`), des homoglyphes (tiret demi-cadratin U+2013, `E` cyrillique U+0415), un blanc Unicode autre que l'espace, la tabulation et l'espace insécable (cadratin U+2003, espace idéographique U+3000, espace sans chasse U+200B) dans `BEGIN`, `END` ou `PRIVATE KEY`. `SensitiveContentRedactorTest#unrecognizedPrivateKeyMarkerFormsStayInClear` fige ces rendus. Le format PuTTY n'est plus une limite depuis v12 : ses lignes privées sont masquées (`#puttyPrivateLinesAreRedacted`).
- [Écart] 5 — Exclusion `.ppk` : `.ppk` rejoint les suffixes de clés exclus du scan sans exigence OpenSpec dédiée (décision du design ; la `[Question]` sur les exclusions intégrées de [indexing-pipeline.md](indexing-pipeline.md) reste ouverte). `ProjectIgnoreMatcherSensitiveSuffixTest` épingle chaque suffixe.
- Limite : `password hunter2` (clé et valeur séparées par un blanc, comme `AuthPassword x` ou un `.properties` à séparateur blanc), `sshpass -p x` (option courte `-p`) et une valeur sur la ligne suivant sa clé restent en clair : les reconnaître masquerait de la prose et des options ordinaires. Ils sont épinglés `KNOWN_LIMIT` dans la sonde. `DBPassword` (acronyme sans transition d'une minuscule vers une majuscule) et `<dbPassword>` (nom d'élément XML camelCase) restent en clair. L'hôte `hooks.slack.com` n'est reconnu qu'en minuscules.
- Limite (v12) : masquage en trop, jamais une fuite. Les clés camelCase qui se terminent par `Token`, `Auth`, `Secret`… sont masquées (`isAuth`, `hasToken`, `userToken`, `configuredToken`, `valueToken`) : mesuré le 2026-12-17 sur tous les types de fichiers indexés du dépôt (Java, Kotlin, TypeScript, JavaScript, Python, SQL, Markdown, PowerShell, YAML, shell, XML, JSON…), hors `security/`, audits datés et `openspec/` : 121 485 lignes, 65 changent de rendu sous v12 (25 `.java`, 22 `.ps1`, 16 `.md`, 2 `.yml`), 0 refus et 0 valeur masquée sous v11 devenue visible. Clés camelCase concernées : `configuredToken`, `previousToken`, `valueToken`, `restToken`, `NativeToken` (`build-windows-installer.ps1:178` : `NativeToken := GenerateLocalToken();` devient `NativeToken :[REDACTED];`), `PfxPassword`, `signingPfxPassword`, `securePassword`. Le composant `pass` n'ajoute que du bruit : `=== NEXUS QUALIFICATION PASS ===` (`validate-phase-6.ps1`) devient `PASS =[REDACTED]`, et la prose `n'est pas un PASS :` et `pass_through: true` de la documentation sont masqués ; il est conservé car le restreindre rouvrirait `DB_PASS=` et `pass: valeur` (effet de sécurité nul, décision du 2026-12-17). Les clés `account_key`, un `PASSWORD` suivi d'un littéral entre apostrophes dans de la prose et une valeur parenthésée non refermée (masquée jusqu'à la fin de sa ligne) sont masquées de même. `"token: " + x` n'est pas masqué : la chaîne se ferme juste après la clé.
- Limite (v12) : formes laissées en clair par la v11 et par la v12, relevées à la relecture de sécurité : `IDENTIFIED WITH <plugin> BY '…'` et `IDENTIFIED BY "…"` (guillemets doubles), `os.putenv("PASSWORD", "…")`, `config[ "password" ] = …` (blancs dans les crochets), un littéral triple-quoté enchaîné par `+`, la concaténation PHP (`'a' . 'secret'`) ou implicite (`"a" "secret"`), `"password=" + "secret"`, `db2Password` et `password1`. Un `PasswordAuthentication` dont le mot de passe n'est pas un littéral reste visible.
- Limite (v12, inchangée en v13) : autres formes non masquées, déjà en clair sous la v11 (aucune régression) : un JSON échappé dans une chaîne Java ou JavaScript (`"{\"password\":\"x\"}"`, `Scan.examine`, `SecretAssignmentScanner.java:493-525` : la clé n'est pas reconnue derrière la barre oblique inverse) ; `new java.net.PasswordAuthentication(...)` qualifié (la clé `PasswordAuthentication` est comparée en entier et ne suit pas un `.`) ; `ALTER USER … IDENTIFIED BY valeur_non_citée` ; `Map.of("password", …)`, `os.environ.get("DB_PASSWORD", …)`, `os.environ.setdefault(…)`, `.password(…)`, `setPassword(…)` et `.header("X-Api-Key", …)` (seuls `put`, `putIfAbsent`, `setProperty`, `setenv` et `Map.entry` sont des appels reconnus) ; un blanc Unicode autour du séparateur (seuls l'espace et la tabulation comptent) ; les webhooks `hooks.slack.com/workflows/` (seul `/services/` est reconnu) ; l'en-tête `PuTTY-User-Key-File-` dans une autre casse. Deux assemblages artificiels de la preuve de non-régression sont connus : `'it''s token=' FAKE…` derrière une clé `dbPassword`, et un jeton `sk-` collé à `Private-Lines:`.
- Limite (v14) : restent en clair, dans les formats de configuration : les éléments XML `<name>password</name><value>…</value>` (seuls les attributs forment une paire) ; une paire dont le nom est `Env`, `id` ou un autre mot que `name` et `key` ; un scalaire YAML ordinaire replié sur plusieurs lignes sans `|` ni `>` ; un scalaire de bloc commenté ligne à ligne (`# password: |` puis `#   FAKE`) ; un littéral cité ordinaire sur plusieurs lignes (`password: "FAKE1` puis `  FAKE2"`), dont seule la première ligne est masquée ; un heredoc ou une triple quote sans délimiteur fermant, comme dans un extrait tronqué, dont seule la ligne d'ouverture est masquée ; un objet JSON échappé dans une chaîne (`{\"name\": …}`) ; le texte d'un élément dont seul un attribut porte le nom (`<entry key="password">FAKE</entry>`), car la même forme porte des libellés d'interface ; `value: #FAKE`, lu comme un commentaire ; `ENV \` suivi de la clé sur une autre ligne ; la continuation par accent grave (`# escape`) d'un Dockerfile ; `"default"` cité et une accolade ouvrante sur sa propre ligne dans un bloc `variable` ; une valeur `.properties` prolongée par un `\` précédé d'un blanc (`db.password=a \`) ; `+=` et `!=` ; `-U` et `--proxy-user` de `curl`, sa forme en tableau (`["curl", "-u", "admin:x"]`), une option placée derrière un littéral de plus de 4 096 caractères, ou derrière un littéral multiligne quand la commande est la cinquième ouverte dans la partie lue par une autre et qu'elle est écrite à l'intérieur d'un littéral, l'abréviation `--use`, un `-u` qu'un scalaire YAML replié sépare de `curl`, et tout autre client (`wget --http-password=x` suit la règle des affectations) ; un argument de `ConvertTo-SecureString` placé sur une autre ligne que la commande, chaîne `@'…'@` comprise ; en casse mixte ou en minuscules, `env` et `arg` à valeur de plusieurs mots ; `define DB_PASSWORD` … `endef` de Make ; une paire commentée ligne à ligne par `--` ou `;` ; une valeur Nix qui n'est pas un simple littéral entre guillemets (`lib.mkForce "…"`, `(toString "…")`, `''…''` sur une ou plusieurs lignes) ; une macro à paramètres dont la valeur est `L"…"` ou `("…")` ; une paire commentée coupée par une ligne vide sans `#`, ou placée dans un `/* … */` dont chaque ligne s'ouvre par `*` ; une paire de diff coupée par une ligne `@@ … @@` ; une déclaration commentée (`# ENV DB_PASSWORD …`, `# variable "db_password" {` puis `#   default = "…"`) ; un commentaire libre près d'une valeur sensible (`# ancien: …`).
- Limite (v14) : une paire reste en clair quand un signe isolé, placé avant elle ou entre son nom et sa valeur, est lu comme une ouverture : un `{`, `[` ou `(` seul dans un texte replié sans `|` ni `>`, dans une chaîne de plusieurs lignes ou dans une valeur INI (`pattern=^[a-z`) ; un `<` collé à un mot (`if a <b`) ; sur une même ligne, une quote seule (`rock 'n roll`, `'C:\'`), un `//` (`//cdn/x`) ou un `#` (`"color": #fff`) lus comme un commentaire, si le nom vient après ; un crochet dans une expression régulière sans quotes (`/[}]/`). Un `*/` collé à un mot (`*/const c = {`, `*/default = "…"`) n'est pas lu comme la fin d'un commentaire ouvert sur une autre ligne : ce qui le suit peut rester en clair. Il en va de même d'un attribut XML dont la valeur tient sur deux lignes et d'un commentaire `<!-- … -->` placé dans une balise.
- Limite (v14) : `redactMarked` répète la redaction, et la v13 masque à la deuxième passe une valeur qui commence par `#` (`token: #FAKE`). Quand une forme v14 masque d'abord la clé, cette deuxième passe ne la voit plus : `curl -u admin:token: #FAKE` laisse `#FAKE` visible en v14 et pas en v13. Il faut une clé sensible, son séparateur et un `#` à l'intérieur d'une valeur masquée par la v14 : identifiants `curl`, `?=`, attribut `value` d'une paire. Derrière `curl`, un blanc puis `#` ouvrent un commentaire de l'interpréteur ; `curl -u admin:password:#a b` laisse `b` visible.
- Limite (v14) : masquage en trop, jamais une fuite : une déclaration masque toute sa ligne, commentaire compris ; un objet `default` d'une variable sensible disparaît en entier ; `name: db-password` rend sensible une entrée `value` voisine même quand ce nom est celui d'une ressource : la tolération Kubernetes `key: token`, `value: "true"` est rendue `value: "[REDACTED]"`. Une prose courte reste prise pour une déclaration (`env token expired`, `# define password rules`). Dans une chaîne de connexion à `;`, une paire `name=…;value=…` n'est pas reconnue. Une valeur vide d'une paire est rendue `"[REDACTED]"`. Un corps multiligne de plus de 4 096 caractères (certificat ou configuration sous `credentials: |`, longue chaîne sous `token_doc = """`) fait refuser le contenu : le fichier quitte les index lexical et sémantique avec son diagnostic.
- Limite (v13) : restent en clair un littéral qu'un commentaire sépare du `+` (`"a" + // note`, puis `"b"` à la ligne suivante), un littéral de la ligne suivante quand la valeur commence par un opérande non littéral (`password = prefix +`, puis `"b"`), un littéral derrière une ligne vide, le premier argument d'un appel placé sur une autre ligne que son nom, une clé constante écrite avec `$` ou associée par `to`, et un littéral derrière un opérande qui n'est ni un nom, ni un appel, ni un transtypage (`"a" + i * 2 + "b"`, `"a" + -1 + "b"`, lambda, appel générique `List.<String>of(…)`), ou derrière un appel qui tient sur plusieurs lignes ou dont le nom contient `::` ou `<>` ; `.trim()` séparé du littéral par un blanc ou une ligne, `?.`, `!!` et `[0]` derrière le littéral ; la suite d'une chaîne dont la valeur est parenthésée (`"password=(x)" + "b"`) ; et ce qui suit une virgule derrière un premier opérande qui n'est ni littéral ni appel à littéral (`prefix + "a,b"`). La concaténation suit les mêmes bornes que les autres valeurs : au-delà de 4 096 caractères, ou de 32 blancs de suite sur une ligne devant un littéral, le contenu est refusé, y compris quand la suite de l'expression ne porte aucun littéral : une ligne de JavaScript minifié (`var token=n(function(){…})`) peut ainsi exclure un fichier que la v12 indexait.
- Limite (v13) : `SET PASSWORD FOR` n'est reconnu que sur une ligne, pour un compte `nom`, `'nom'@'hôte'` ou `CURRENT_USER()` suivi de `=`, puis d'un littéral (`'…'`, `"…"`, `E'…'`) ou d'un appel. Restent en clair un compte qui contient `:` hors d'une adresse IPv6, un compte échappé (`\"u\"`), une valeur entre parenthèses et un littéral auquel un nom est collé (`'…'WHERE`). La comparaison avec la v12 sur des contenus générés laisse quelques assemblages artificiels où des quotes mal appariées ferment un littéral au mauvais endroit et où le texte collé derrière devient visible, ainsi que des affectations en chaîne sur une ligne supprimée d'un diff (`-token = "auth":X`, `-token = password = "a;b"`).
- Limite (v13) : dans un diff, le `+` ou le `-` qui ouvre la seconde ligne coupe une expression écrite sur plusieurs lignes. Le second littéral de `+password = "a" +` suivi de `+    "b"`, et la valeur de `+props.put("password",` suivie de `+    "b");`, restent en clair, comme en v12 ; hors diff, les deux formes sont masquées. À l'inverse, une ligne ajoutée peut être masquée en entier, son `+` compris, quand elle suit une affectation sensible sans `;` ni `,`.
- Limite (v13) : une ligne `-token =` ou `--password =` à séparateur isolé suit les bornes des affectations : au-delà de 4 096 caractères, ou de 32 blancs autour du séparateur, le contenu est refusé, là où la v12 le rendait avec la valeur en clair.
- Limite (v13) : masquage en trop, jamais une fuite : les opérandes placés entre deux littéraux disparaissent avec eux, un appel concaténé qui contient un littéral est masqué en entier (`"a" + config.get("host")`), et la prose `"password" to "x"` est lue comme une paire Kotlin.
- Limite (v12) : `Private-Lines:` d'une clé PuTTY n'est pas ancré en début de ligne (un jeton court collé devant reste visible) ; une valeur parenthésée de plus de 4 096 caractères est refusée (`requireWithinLimit`, `OversizedSecretException`) comme toute valeur trop longue : sur un JavaScript minifié sur une seule ligne, le fichier entier est alors exclu des index (disponibilité, échec fermé) au lieu d'être masqué comme en v11. Il en va de même d'un chemin de webhook Slack de plus de 4 096 caractères, d'un premier argument non littéral de `PasswordAuthentication` de plus de 4 096 caractères et de plus de 32 blancs (`MAX_BLANKS`) dans une forme reconnue, avant ou après son séparateur (`"password":` suivi de 33 blancs et d'une valeur citée, `IDENTIFIED BY` ou `PASSWORD` suivi de 33 blancs et d'un littéral, blancs autour du `+` d'une concaténation) : le contenu est refusé plutôt que publié avec un suffixe visible. Un `put(` précédé de plus de 32 blancs avant sa clé est refusé de même. Une valeur vide derrière plus de 32 blancs (fin de ligne, fin de texte, commentaire `#` précédé d'un blanc, ou quote qui referme la chaîne englobant la clé, par exemple `password:` suivi de blancs de fin de ligne ou `"password:` + 40 blancs + `"`) n'est ni refusée ni masquée : la sortie est identique à l'entrée, donc stable à une seconde passe (un marqueur ajouté serait lu comme une valeur au second passage et ferait refuser le document réindexé) ; un `#` collé au séparateur (`password` + 40 blancs + `=#x`) est une valeur, pas un commentaire, et une valeur non citée précédée de plus de 32 blancs (`password:` + 33 blancs + `x`) est refusée.
- Limite (v12) : masquage en trop supplémentaire, jamais une fuite : un identifiant `hf_` de 20 caractères ou plus (`hf_model_config_override_value`) est masqué comme un jeton ; le premier passage `URI_CREDENTIAL` s'arrête au premier guillemet, apostrophe ou chevron (un mot de passe d'URL qui en contient un est masqué jusqu'à lui, puis par la passe de repli `URI_CREDENTIAL_LEGACY`).
- Limite (v12), relevée à la revue de `audit-1116-s5-frontieres-coeur-api-index`, préexistante : un jeton à préfixe collé devant une clé sensible absorbe ou protège le nom de la clé. `ya29.` suivi de 50 caractères puis `token=abcdefsecret` devient `[REDACTED]=abcdefsecret` (le jeton consomme le nom de clé collé, la valeur reste visible), et `SG.` suivi de 22 caractères, d'un point et de 43 caractères puis `password=zzzsecret` n'est pas modifié. Même cause que la classe 2 d'idempotence ci-dessus (ordre des passes) ; `redactMarked` ne la corrige pas, car aucune passe supplémentaire ne change ces deux textes. Hors périmètre de ce changement : à traiter dans le sprint de redaction (`nexus-redaction-change`).
- Limite (v12) : la non-régression contre la v11 est prouvée sur des corpus générés et sur les formes composées de `#composedFragmentsOfTheNewFamiliesNeverShowWhatV11Hid`. Un tirage aléatoire de fragments (trois cent mille contenus par graine, six graines, relevé du 2026-12-17) laisse encore quelques assemblages artificiels où une valeur masquée par la v11 reste visible (un littéral SQL ou une chaîne qui englobe une seconde clé ; `PasswordAuthentication(Authorization==…`). Aucun n'est une forme de code réelle ; ils ne sont pas épinglés par un test. Trois entrées malformées, où la v11 masquait une valeur que la v12 laisse visible, sont des limites connues : `// "token=abc then export API_KEY="FAKE1 FAKE2"` (la clé `token` ouverte en tête de chaîne englobe `API_KEY=`, et le scalaire s'arrête sur la quote qui ouvre la valeur suivante), `"dbPassword=x'  secret_access_key:  "FAKE1 # c` et `config["password"] = x 'secret'='FAKE1 # FAKE2'` (le scalaire de forme nouvelle s'arrête sur ` #` avant la fin d'une valeur citée). Une règle qui lirait une quote collée à `=` ou `:` comme l'ouverture d'une valeur citée a été essayée puis retirée : une quote fermante suivie de `=` (`"token=abc=" + p; settings["api_key"] = "FAKE1"`) saute alors jusqu'à l'ouverture de la clé suivante et la laisse sans masque, ce que `aa93d25f` ne faisait pas. Un fuzz de fragments quotés (300 000 contenus par graine, cinq graines, aléatoires et ciblés, relevé du 2026-12-18) ne trouve aucune fuite par rapport à `aa93d25f` et en trouve par rapport à la v11 (de l'ordre de 6 à 15 par graine en aléatoire et de 470 à 500 par graine en ciblé avec le générateur de la preuve ; les effectifs dépendent du générateur et du nombre de contenus, jusqu'à plusieurs milliers sur 900 000 contenus ciblés), toutes d'un de ces types : clé placée en tête d'une chaîne citée, `'` ou `"` non refermés, `# c` dans une valeur citée, et un littéral cité ou concaténé qui est lui-même une clé sensible suivie de `:` (`pass:"passwd":FAKE2`, `["pwd"]="pwd":FAKE2`, `password:""+"password":FAKE1`, `IDENTIFIED BY ''+"pwd":FAKE3` : le littéral est masqué comme valeur de la première clé et la clé qu'il forme n'est plus lue, de sorte que la valeur qui la suit reste visible). `#aClosingQuoteGluedToAnEqualsSignNeverHidesTheNextSensitiveKey` et `#generatedHeadsAndTailsNeverShowWhatV11Hid` épinglent ce qui reste masqué.
- Limite : une option n'est sensible que si sa clé suit un `-` : `--db_password valeur` reste en clair, alors que `<db_password>` est masqué (`secret-redaction › Une option de ligne de commande au nom composé est redigée`). À l'inverse, tout nom qui se termine par une clé sensible est masqué, y compris `--no-password valeur` ou `<csrf-token>` : c'est un masquage en trop, jamais une fuite.
- Limite : un élément XML n'est reconnu que si son nom est formé de lettres, chiffres, `.`, `-`, `_` et `:` et si ses attributs tiennent en 256 caractères. `<dbPassword>` (clé non séparée) ou un élément aux attributs plus longs restent en clair. Un corps CDATA est lu jusqu'au premier `]` : `<password><![CDATA[a]b]]></password>` reste en clair, et un corps CDATA de plus de 4 096 caractères qui contient `<` ou `]` n'est ni masqué ni refusé.
- Limite : seul le chemin lexical est couvert de bout en bout pour l'indexation d'un fichier trop long ; `ProjectIndexingServiceTest#anOversizedSecretExcludesOnlyItsFileFromDerivedIndexes` n'active pas l'index sémantique, le test sémantique `SemanticIndexingServiceTest#excludesOnlyTheDocumentWhoseSecretExceedsTheRedactionBound` reste au niveau du service.

### Propositions et questions ouvertes

- [Proposition] Écrire un test d'indexation qui part d'un index Lucene dont `nexus.redaction.policy` diffère de `POLICY_VERSION`, sur un projet `READY`, et vérifie la reconstruction complète.
- [Proposition] Écrire un test d'indexation sémantique de bout en bout (fichier de 5 000 caractères dans un projet de trois fichiers, index sémantique activé).
- [Question] « redigé une seule fois » vise-t-il `SemanticIndexingService` seul, ou l'ensemble du chemin d'indexation (trois appels de `redact` au total, dont deux volontaires) ?
- [Question] Faut-il un test d'architecture ou de contrat qui impose migration, `POLICY_VERSION` et `CONTENT_PROFILE_VERSION` ensemble ?
