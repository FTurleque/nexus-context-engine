# Design

**Profil :** court (extension d'un scanner existant ; aucun composant ni frontière ne change).

## Contexte

Voir `proposal.md`. Procédures : skills `nexus-redaction-change` et `nexus-schema-migration`. DATA-0074 impose que chaque dérivé porte la version de la redaction.

## Traitements et interactions

- [Proposition] Paire nom et valeur : une entrée `name` ou `key` dont la valeur citée ou nue est une clé sensible rend sensible la valeur de l'entrée `value` voisine, sur la même ligne ou sur la ligne suivante au même retrait. Même règle pour les attributs `name` et `value` d'un même élément XML, dans les deux ordres. `valueFrom` n'est pas une valeur.
- [Proposition] Scalaire YAML de bloc : derrière une clé sensible suivie de `|` ou `>` (indicateurs `+`, `-` et chiffre admis), chaque ligne plus indentée que la clé est masquée, lignes vides comprises, jusqu'à la première ligne de retrait inférieur ou égal.
- [Proposition] Triple quote et heredoc Terraform (`<<FIN`, `<<-FIN`) : masquage jusqu'au délimiteur fermant, sur plusieurs lignes ; sans délimiteur fermant, jusqu'à la fin de la ligne.
- [Proposition] Mots-clés de tête de ligne : `ENV` et `ARG` suivis d'une clé sensible, `#define` suivi d'une clé sensible ; `default` dans le bloc `variable` dont le nom est sensible.
- [Proposition] `?=` compte comme séparateur ; `=\` en fin de ligne lit la valeur sur la ligne suivante.
- [Proposition] `curl` suivi de `-u` ou `--user` : la partie derrière le premier `:` est masquée. `ConvertTo-SecureString` suivi d'un littéral : le littéral est masqué, une variable reste intacte.
- [Exigence] Les séparateurs de lignes sont recopiés, pour que les plages de lignes ne bougent pas. Chaque boucle est bornée par les constantes existantes. Au-delà, le contenu est refusé (`OversizedSecretException`), jamais publié en clair.

## Persistance et intégrité

- [Décision] La migration d'invalidation reprend la forme de `V025` : génération incrémentée, projets en `NOT_INDEXED`, registre conservé. C'est `V027`, à la suite de `V026`. Aucune migration existante ne change.

## Transactions, concurrence et idempotence

- [Exigence] `secret-redaction › La redaction marquée est bornée et stable` reste vraie sur la sonde étendue.

## Performance et mesure

- [Limite] Des clés de modèle en escalier, chacune moins indentée d'un blanc que la précédente et suivies de lignes vides, font relire la suite retenue à chaque marche : le plus grand retrait retenu vient d'une ligne placée avant la clé. Un contenu de N octets compte au plus de l'ordre de √(2N) marches, donc un coût en N^1,5 : 29 s mesurées à 8 Mio, la taille maximale d'un fichier. Le résultat du masquage n'en dépend pas.
- [Exigence] Le coût croît linéairement : `ConfigurationSecretRedactionTest#costGrowsLinearlyWithTheContent` compare un contenu hostile et son double.
- [Décision] Aucun scanner ne relit une position un nombre non borné de fois :
  - `ConfigurationLexer` : les recherches vont vers l'avant. Une quote, un `${` ou un `*/` sans fermeture est retenu jusqu'à la fin de la zone cherchée, qui n'est plus parcourue pour ce signe. Une expression `${…}` est limitée à 8 niveaux. Le masquage relit les valeurs avec un lexer neuf, dans l'ordre du texte, et un groupe s'arrête à 4 096 caractères.
  - `NamedValueSecretScanner` : le curseur ne recule pas. Une ligne est regardée une fois d'avance pour sa clé YAML (256 caractères) et son scalaire. Une zone trop imbriquée est relue une fois, puis passée. Une ligne commentée est lue dans deux passes.
  - `DeploymentSecretScanner` : deux passes, `variable` puis les lignes ; chacune reprend à la position atteinte par la valeur masquée. La recherche arrière d'une clé s'arrête à l'opérateur précédent.
  - `MultilineSecretValue` : les lignes vides ou d'action de modèle qui suivent un scalaire sans corps sont retenues avec leur plus grand retrait. Une clé suivante les passe d'un coup si aucune ne lui appartient ; sinon elle y trouve un corps, et la lecture reprend derrière lui.
  - `MultilineSecretScanner` : la reprise se fait sur la dernière ligne du corps repéré ou après elle ; seul le début de cette ligne est relu. Un corps s'arrête à 4 096 caractères, et une triple quote sans fermeture n'est cherchée jusqu'à la fin qu'une fois par délimiteur.
  - `CommandSecretScanner` : une commande qui franchit un littéral de plusieurs lignes fait reprendre la lecture derrière la première ligne de ce littéral. Une commande ouverte dans la partie déjà lue compte comme relecture ; à la quatrième, elle finit avec sa ligne et ne fait plus reculer, jusqu'à la sortie de cette partie. Une position est donc lue par quatre commandes au plus qui reculent, puis une seule fois. La suite de lignes prolongées vides et de lignes commentées qui précède un argument est retenue en entier : une commande citée dans l'un de ces commentaires saute à sa fin. La recherche arrière du littéral envoyé à `ConvertTo-SecureString` ne repasse pas sur une zone où elle a échoué.

- [Existant vérifié] `.github/workflows/redaction-throughput-benchmark.yml` mesure le débit sur toute PR qui touche `core/src/main/java/com/nexus/security/**`. Aucun seuil ne change.

## Compatibilité, migration et retour arrière

Le retour à un binaire antérieur reconstruit les dérivés, car la version de politique diffère. La migration ne supprime aucune donnée canonique.

## Décisions

- [Décision] Pas d'ADR : DATA-0074 couvre l'invalidation, et le choix des formes relève de la spec.
- [Décision] Les lignes d'une valeur multiligne sont repérées avant les passes de la v13 et masquées après elles, par leur rang ; les autres formes sont des passes ajoutées en dernier. Sur une même passe, le résultat de la v13 n'est donc que masqué davantage. Entre deux passes de `redactMarked`, une valeur qui commence par `#` derrière une clé que la v14 masque (`curl -u admin:token: #x`) reste visible : limite déclarée.
- [Décision] Une triple quote collée à un mot, à un point ou à un accent grave n'ouvre pas de valeur : elle ferme une docstring qui cite une clé sensible.
- [Décision] `NamedValueSecretScanner` et `DeploymentSecretScanner` partagent une lecture lexicale, `ConfigurationLexer` : commentaires, littéraux cités avec leurs expressions `${…}`, heredocs et groupes. Un `/*` n'ouvre un commentaire que si un `*/` le ferme sur sa ligne, ou plus loin sans être collé à un mot : `rm -rf /data /*` suivi de `**/*.java` reste du texte.
- [Décision] Une paire appartient à la portée qui l'entoure (`ConfigurationScope`) : groupe, balise, entrées YAML d'un même retrait ou zone opaque. Les crochets d'un commentaire, d'une chaîne ou d'un scalaire YAML non cité ne comptent pas hors de cette zone. Au-delà de 128 portées, un contenu qui porte un nom sensible est refusé ; sans nom sensible, il reste tel quel. Chaque commentaire, chaîne ou scalaire a son propre compte : au-delà de la borne, cette seule zone est passée, ou le contenu refusé si elle porte un nom sensible, et la lecture reprend derrière elle.
- [Décision] Une suite d'au moins deux lignes commentées est lue une seconde fois, marques remplacées par des blancs : les mêmes règles s'y appliquent sans cas particulier.
- [Décision] Entre accolades, un `;` ne sépare pas deux membres affectés à des littéraux (Nix). Un type devant le nom, ou une valeur calculée, garde la séparation : `String name = "password"; String value = compute();` reste intact.
- [Décision] `ENV` et `ARG` se lisent sans tenir compte de la casse. Hors majuscules et sans `ONBUILD`, la valeur est un seul mot ou un littéral : la prose qui commence par `arg` ou `env` reste intacte.
- [Décision] Une déclaration, une liste ou un objet est masqué en entier. Un masquage en trop est accepté et déclaré, jamais une valeur partielle.
- [Décision] La forme est reconnue par le texte seul, sans connaître le type du fichier : la redaction s'applique aussi aux diffs et aux extraits.

## Risques / Compromis

- [Risque] Masquage en trop dans du code ordinaire → comparer v13 et v14 sur tous les fichiers texte du dépôt et relire chaque différence.
- [Risque] Une valeur masquée en v13 redevient visible → comparer les classes v13 et v14 sur un corpus généré et garder chaque cas trouvé en test.

## Traçabilité

| Exigence › scénario | Tâche | Preuve |
|---|---|---|
| Paire nom et valeur (tous les scénarios) | 1.1, 1.2, 1.6, 1.7 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « paire », « attributs XML ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#ordinaryConfigurationStaysIntact`, `#pairIsReadAtTheNestingBoundAndRefusedJustAbove`, `#openersOfALimitedZoneDoNotHideTheFollowingPair`, `#pairNestedTooDeepInALimitedZoneIsRefused` |
| Valeur sur plusieurs lignes (YAML, heredoc, continuation) | 1.1, 1.3 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « scalaire YAML », « heredoc », « continuation ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#valueIsMaskedAtTheBoundAndRefusedJustAbove`, `#mixedLineSeparatorsDoNotShiftTheMaskedLines` |
| Triple quote › trois scénarios | 1.1, 1.3 | `SensitiveContentRedactorTest#tripleQuotedValueIsRedactedWholeOnItsLine` ; `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « triple quote sur plusieurs lignes ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator` |
| Déclarations de déploiement (`ENV`, `#define`, `variable`, `?=`) | 1.1, 1.4 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « instruction », « directive », « affectation ?= », « valeur par défaut Terraform ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#ordinaryConfigurationStaysIntact` |
| Commandes (`curl -u`, `ConvertTo-SecureString`) | 1.1, 1.4 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « curl », « ConvertTo-SecureString ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#ordinaryConfigurationStaysIntact` |
| Formats hors périmètre | 1.1 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas `KNOWN_LIMIT`), `#probeCountsItsCasesIncludingTheNineteenAuditFormats` |
| La redaction marquée est bornée et stable | 1.5, 1.6, 1.7 | `SensitiveContentRedactorIdempotenceTest` ; `ConfigurationSecretRedactionTest#hostileRepetitionHasBoundedCost`, `#costGrowsLinearlyWithTheContent`, `#generatedConfigurationKeepsItsLineSeparatorsAndStabilizes` |
| Invalidation des index dérivés | 2.1, 2.2 | `SchemaMigratorConfigurationFormatUpgradeTest#upgradesRealV026SchemaOnceAndRebuildsDerivedIndexesUnderTheNewPolicy`, `#freshDatabaseRecordsV027WithChecksum` ; `LuceneSearchIndexTest#redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy` |
