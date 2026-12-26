# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Redacteur et sonde

- [x] 1.1 Ajouter à `SecretRedactionProbeTest` un cas par scénario du delta, plus un cas intact voisin pour chaque forme (`name: LOG_LEVEL` et `value: debug`, `ENV PATH /opt/bin`, `curl -u "$USER"`, `ConvertTo-SecureString $value`), et constater leur échec sur la v13. Couvre toutes les exigences ajoutées et modifiées. Vérifier : `TEST(SecretRedactionProbeTest)`, liste des cas rouges consignée ici. Preuve : Sur le redacteur v13, 20 cas échouent : paire nom et valeur (6), scalaire YAML de bloc (2), heredoc (2), continuation, triple quote sur plusieurs lignes, `ENV`, `ARG`, `#define`, `?=`, `default` Terraform, `curl -u`, `curl --user`, `ConvertTo-SecureString`. Les témoins intacts passent. Sonde : 123 cas, dont 3 `KNOWN_LIMIT`.
- [x] 1.2 Masquer la paire nom et valeur. Couvre `secret-redaction › La valeur associée à un nom sensible par une paire nom et valeur est redigée`. Vérifier : `TEST(SecretRedactionProbeTest,SensitiveContentRedactorTest)`. Preuve : `SecretRedactionProbeTest` 125 tests, `SensitiveContentRedactorTest` 329 tests, 0 échec.
- [x] 1.3 Masquer les valeurs sur plusieurs lignes : scalaire YAML de bloc, triple quote, heredoc, continuation. Couvre `› Une valeur sensible écrite sur plusieurs lignes est redigée en entier` et `› Une valeur sensible triple-quotée est redigée en entier`. Vérifier : mêmes tests, LF, CRLF et CR, borne à `N` et `N + 1`. Preuve : Mêmes tests ; `ConfigurationSecretRedactionTest` 114 tests, 0 échec : rendus exacts en LF, CRLF et CR, borne à 4 096 et 4 097, séparateurs mixtes.
- [x] 1.4 Masquer `ENV`, `#define`, `variable`, `?=`, `curl -u` et `ConvertTo-SecureString`. Couvre `› Une déclaration de déploiement à nom sensible est redigée` et `› Le secret passé à une commande reconnue est redigé`. Vérifier : mêmes tests. Preuve : Mêmes tests et mêmes décomptes.
- [x] 1.5 Prouver la non-régression. Couvre `› La redaction marquée est bornée et stable`. Vérifier : `TEST(SensitiveContentRedactorIdempotenceTest,SensitiveContentRedactorTest)` ; comparaison v13 et v14 sur un corpus généré, sur des diffs et sur tous les fichiers texte suivis du dépôt, différences relues et comptées ici. Preuve : `SensitiveContentRedactorIdempotenceTest` 251 tests, `SensitiveContentRedactorTest` 329 tests, 0 échec. Comparaison v13 et v14, fichiers `.env`, `.pem`, `.key`, `.p12`, `.pfx` et `secrets/` exclus : dépôt, 1 573 fichiers, 201 533 lignes, 38 modifiées, toutes relues, dans les exemples fabriqués du change, de sa documentation, de ses tests et de deux commentaires ; diffs de 150 commits, 1 327 contenus, 71 007 lignes, 6 modifiées, dans les textes du change ; corpus généré, 1 000 000 contenus, 2 349 365 lignes, 33 719 modifiées. Sur les trois : 0 valeur redevenue visible, 0 refus propre à la v14, 0 séparateur de ligne modifié, 0 seconde passe instable.

## 2. Invalidation des index

- [x] 2.1 Passer à `secret-redaction-v14` et `content-v13`. Couvre `secret-redaction › Un changement de politique invalide les index dérivés`. Vérifier : `TEST(LuceneSearchIndexTest,SemanticIndexingServiceTest)`. Preuve : `LuceneSearchIndexTest` 29 tests, `SemanticIndexingServiceTest` 23 tests, 0 échec.
- [x] 2.2 Ajouter la migration d'invalidation et son enregistrement dans `SchemaMigrator`. Couvre la même exigence. Vérifier : test d'upgrade depuis la migration précédente (projets en `NOT_INDEXED`, registre conservé, checksums antérieurs inchangés), `TEST(SchemaMigrator*Test)`. Preuve : `V027__invalidate_configuration_format_indexes.sql`. `SchemaMigratorConfigurationFormatUpgradeTest` 2 tests depuis une base V026 ; les 18 classes `SchemaMigrator*Test` passent, 0 échec.

## 3. Documentation durable

- [x] 3.1 Mettre à jour `docs/developer/secret-redaction.md` (formes, limites), `docs/developer/release-and-recovery.md` (migration) et les pages qui citent `content-v12` ou `secret-redaction-v13`, avec les contrats. Vérifier : `bash .claude/scripts/contracts.sh`, aucune mention courante périmée. Preuve : `bash .claude/scripts/contracts.sh` : tous les contrats en PASS. Les mentions restantes de `content-v12` et `secret-redaction-v13` décrivent V025 ou des tâches archivées.
- [x] 3.2 Citer les preuves relues dans la section « Traçabilité » de `design.md` et dans `docs/developer/openspec-traceability.md`. Vérifier : `bash scripts/release/test-openspec-doc-contracts.sh`. Preuve : `scripts/release/test-openspec-doc-contracts.sh` en PASS. Les lignes des exigences ajoutées entrent dans la matrice à l'archivage, quand la spec de référence les contient.

## 4. Validation complète

- [ ] 4.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows), `scripts/self-smoke.ps1`, `archgate check`. Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 4.2 Relecture par l'agent `nexus-security-auditor`. Vérifier : aucun constat bloquant ouvert.
