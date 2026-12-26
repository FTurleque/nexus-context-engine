# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Redacteur et sonde

- [ ] 1.1 Ajouter à `SecretRedactionProbeTest` un cas par scénario du delta, plus un cas intact voisin pour chaque forme (`name: LOG_LEVEL` et `value: debug`, `ENV PATH /opt/bin`, `curl -u "$USER"`, `ConvertTo-SecureString $value`), et constater leur échec sur la v13. Couvre toutes les exigences ajoutées et modifiées. Vérifier : `TEST(SecretRedactionProbeTest)`, liste des cas rouges consignée ici.
- [ ] 1.2 Masquer la paire nom et valeur. Couvre `secret-redaction › La valeur associée à un nom sensible par une paire nom et valeur est redigée`. Vérifier : `TEST(SecretRedactionProbeTest,SensitiveContentRedactorTest)`.
- [ ] 1.3 Masquer les valeurs sur plusieurs lignes : scalaire YAML de bloc, triple quote, heredoc, continuation. Couvre `› Une valeur sensible écrite sur plusieurs lignes est redigée en entier` et `› Une valeur sensible triple-quotée est redigée en entier`. Vérifier : mêmes tests, LF, CRLF et CR, borne à `N` et `N + 1`.
- [ ] 1.4 Masquer `ENV`, `#define`, `variable`, `?=`, `curl -u` et `ConvertTo-SecureString`. Couvre `› Une déclaration de déploiement à nom sensible est redigée` et `› Le secret passé à une commande reconnue est redigé`. Vérifier : mêmes tests.
- [ ] 1.5 Prouver la non-régression. Couvre `› La redaction marquée est bornée et stable`. Vérifier : `TEST(SensitiveContentRedactorIdempotenceTest,SensitiveContentRedactorTest)` ; comparaison v13 et v14 sur un corpus généré, sur des diffs et sur tous les fichiers texte suivis du dépôt, différences relues et comptées ici.

## 2. Invalidation des index

- [ ] 2.1 Passer à `secret-redaction-v14` et `content-v13`. Couvre `secret-redaction › Un changement de politique invalide les index dérivés`. Vérifier : `TEST(LuceneSearchIndexTest,SemanticIndexingServiceTest)`.
- [ ] 2.2 Ajouter la migration d'invalidation et son enregistrement dans `SchemaMigrator`. Couvre la même exigence. Vérifier : test d'upgrade depuis la migration précédente (projets en `NOT_INDEXED`, registre conservé, checksums antérieurs inchangés), `TEST(SchemaMigrator*Test)`.

## 3. Documentation durable

- [ ] 3.1 Mettre à jour `docs/developer/secret-redaction.md` (formes, limites), `docs/developer/release-and-recovery.md` (migration) et les pages qui citent `content-v12` ou `secret-redaction-v13`, avec les contrats. Vérifier : `bash .claude/scripts/contracts.sh`, aucune mention courante périmée.
- [ ] 3.2 Citer les preuves relues dans la section « Traçabilité » de `design.md` et dans `docs/developer/openspec-traceability.md`. Vérifier : `bash scripts/release/test-openspec-doc-contracts.sh`.

## 4. Validation complète

- [ ] 4.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows), `scripts/self-smoke.ps1`, `archgate check`. Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 4.2 Relecture par l'agent `nexus-security-auditor`. Vérifier : aucun constat bloquant ouvert.
