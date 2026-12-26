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

- [Existant vérifié] `.github/workflows/redaction-throughput-benchmark.yml` mesure le débit sur toute PR qui touche `core/src/main/java/com/nexus/security/**`. Aucun seuil ne change.

## Compatibilité, migration et retour arrière

Le retour à un binaire antérieur reconstruit les dérivés, car la version de politique diffère. La migration ne supprime aucune donnée canonique.

## Décisions

- [Décision] Pas d'ADR : DATA-0074 couvre l'invalidation, et le choix des formes relève de la spec.
- [Décision] Les lignes d'une valeur multiligne sont repérées avant les passes de la v13 et masquées après elles, par leur rang ; les autres formes sont des passes ajoutées en dernier. Le résultat de la v13 n'est donc que masqué davantage, et aucune valeur qu'elle cache ne redevient visible.
- [Décision] Une triple quote collée à un mot, à un point ou à un accent grave n'ouvre pas de valeur : elle ferme une docstring qui cite une clé sensible.
- [Décision] La forme est reconnue par le texte seul, sans connaître le type du fichier : la redaction s'applique aussi aux diffs et aux extraits.

## Risques / Compromis

- [Risque] Masquage en trop dans du code ordinaire → comparer v13 et v14 sur tous les fichiers texte du dépôt et relire chaque différence.
- [Risque] Une valeur masquée en v13 redevient visible → comparer les classes v13 et v14 sur un corpus généré et garder chaque cas trouvé en test.

## Traçabilité

| Exigence › scénario | Tâche | Preuve |
|---|---|---|
| Paire nom et valeur (quatre scénarios) | 1.1, 1.2 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « paire », « attributs XML ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#ordinaryConfigurationStaysIntact` |
| Valeur sur plusieurs lignes (YAML, heredoc, continuation) | 1.1, 1.3 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « scalaire YAML », « heredoc », « continuation ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#valueIsMaskedAtTheBoundAndRefusedJustAbove`, `#mixedLineSeparatorsDoNotShiftTheMaskedLines` |
| Triple quote › trois scénarios | 1.1, 1.3 | `SensitiveContentRedactorTest#tripleQuotedValueIsRedactedWholeOnItsLine` ; `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « triple quote sur plusieurs lignes ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator` |
| Déclarations de déploiement (`ENV`, `#define`, `variable`, `?=`) | 1.1, 1.4 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « instruction », « directive », « affectation ?= », « valeur par défaut Terraform ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#ordinaryConfigurationStaysIntact` |
| Commandes (`curl -u`, `ConvertTo-SecureString`) | 1.1, 1.4 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas « curl », « ConvertTo-SecureString ») ; `ConfigurationSecretRedactionTest#configurationFormsAreMaskedWhateverTheLineSeparator`, `#ordinaryConfigurationStaysIntact` |
| Formats hors périmètre | 1.1 | `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (cas `KNOWN_LIMIT`), `#probeCountsItsCasesIncludingTheNineteenAuditFormats` |
| La redaction marquée est bornée et stable | 1.5 | `SensitiveContentRedactorIdempotenceTest` ; `ConfigurationSecretRedactionTest#hostileRepetitionHasBoundedCost`, `#generatedConfigurationKeepsItsLineSeparatorsAndStabilizes` |
| Invalidation des index dérivés | 2.1, 2.2 | `SchemaMigratorConfigurationFormatUpgradeTest#upgradesRealV026SchemaOnceAndRebuildsDerivedIndexesUnderTheNewPolicy`, `#freshDatabaseRecordsV027WithChecksum` ; `LuceneSearchIndexTest#redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy` |
