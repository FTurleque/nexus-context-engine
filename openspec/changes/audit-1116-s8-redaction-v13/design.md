# Design

**Profil :** court (extension d'un scanner existant ; aucun composant ni frontière ne change).

## Contexte

Voir `proposal.md`. Procédures : skills `nexus-redaction-change` et `nexus-schema-migration`. DATA-0074 impose que chaque dérivé porte la version de la redaction.

## Traitements et interactions

- [Proposition] Concaténation : après un littéral fermé, avancer d'opérande en opérande tant qu'un `+` les relie. Un opérande est un littéral cité, un identifiant qualifié ou un appel aux parenthèses équilibrées. Le masquage couvre jusqu'au dernier littéral ; un opérande final non littéral reste visible.
- [Proposition] Retour à la ligne : accepté juste après ou juste avant un `+`, et après la virgule d'un appel reconnu. Les séparateurs LF, CRLF et CR sont recopiés, pour que les plages de lignes ne bougent pas.
- [Proposition] URL : utilisateur de zéro à `MAX_URI_USER_CHARS` caractères, dans les motifs de masquage et de refus.
- [Exigence] Chaque boucle est bornée par les constantes existantes. Au-delà, le contenu est refusé (`OversizedSecretException`), jamais publié en clair.

## Persistance et intégrité

- [Décision] `V025` reprend la forme de `V023` : génération incrémentée, projets en `NOT_INDEXED`, registre conservé. V001 à V024 ne changent pas.

## Transactions, concurrence et idempotence

- [Exigence] `secret-redaction › La redaction marquée est bornée et stable` reste vraie sur la sonde étendue.

## Performance et mesure

- [Existant vérifié] `.github/workflows/redaction-throughput-benchmark.yml` mesure le débit sur toute PR qui touche `core/src/main/java/com/nexus/security/**`. Aucun seuil ne change.

## Compatibilité, migration et retour arrière

Le retour à un binaire v12 reconstruit les dérivés, car la version de politique diffère. La migration ne supprime aucune donnée canonique.

## Décisions

- [Décision] Pas d'ADR : DATA-0074 couvre l'invalidation, et le choix des formes relève de la spec.

## Risques / Compromis

- [Risque] Masquage en trop dans du code ordinaire → comparer v12 et v13 sur les sources du dépôt et relire chaque différence.
- [Risque] Une valeur masquée en v12 redevient visible → comparer les classes v12 et v13 sur un corpus généré et garder chaque cas trouvé en test.

## Traçabilité

Tests de `core/src/test/java/com/nexus/security/`, sauf mention contraire. La sonde est `SecretRedactionProbeTest#redactsInScopeFormatsAndLeavesOrdinaryCodeIntact` (89 cas, dont 20 ajoutés).

| Exigence › scénario | Tâche | Preuve |
|---|---|---|
| Concaténation › opérande non littéral, clé en tête de chaîne | 1.1, 1.2 | sonde ; `SensitiveContentRedactorTest#concatenationIsMaskedUpToItsLastLiteral`, `#concatenationIsMaskedAtTheBoundAndRefusedJustAbove` |
| Concaténation › deux lignes | 1.2 | `SensitiveContentRedactorTest#concatenationAcrossLinesIsMaskedAndKeepsItsLineSeparators` (LF, CRLF, CR) |
| Concaténation › appel d'authentification | 1.2 | sonde ; `SensitiveContentRedactorTest#callArgumentsAreMaskedToTheClosingParenthesis` |
| URL › utilisateur vide | 1.3 | sonde ; `SensitiveContentRedactorTest#uriPasswordWithoutUserIsMaskedAtItsBoundAndRefusedJustAbove` |
| SQL › `SET PASSWORD`, chaîne `E'…'` | 1.4 | sonde ; `SensitiveContentRedactorTest#sqlAccountPasswordIsMaskedAndTheAccountStaysVisible`, `#sqlAccountFormsKeepTheAccountAndMaskItsPassword` |
| `putIfAbsent`, `Map.entry`, `to` | 1.5 | sonde |
| Clé constante | 1.5 | sonde ; `SensitiveContentRedactorTest#constantKeyIsSensitiveByItsLastSegmentOnly` |
| Second argument à la ligne suivante | 1.5 | sonde ; `SensitiveContentRedactorTest#concatenationAcrossLinesIsMaskedAndKeepsItsLineSeparators` |
| Deux côtés d'un diff | 1.7 | sonde ; `SensitiveContentRedactorTest#addedLineOfADiffIsNotAConcatenation`, `#removedLineOfADiffIsAnAssignmentNotAnOption` |
| Redaction marquée stable | 1.6 | `SensitiveContentRedactorIdempotenceTest` |
| Non-régression contre la v12 | 1.6 | comparaison hors dépôt des classes v12 et v13 ; cas trouvés conservés dans `SensitiveContentRedactorTest#anAssignmentAfterSetPasswordForKeepsItsOwnMasking`, `#urlGluedToAConcatenatedLiteralKeepsItsSchemeAndItsMasking`, `#aKeyGluedToAConcatenatedLiteralKeepsItsOwnMasking` |
| Invalidation des index dérivés | 2.1, 2.2 | `LuceneSearchIndexTest#redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy` ; `SchemaMigratorConcatenationFormUpgradeTest` (`core/src/test/java/com/nexus/persistence/sqlite/`) |
