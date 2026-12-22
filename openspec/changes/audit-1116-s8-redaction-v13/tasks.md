# Tasks

## 1. Redacteur et sonde

- [x] 1.1 `AUD-SEC-15`, `16`, `17` — Ajouter à `SecretRedactionProbeTest` un cas par forme du delta, plus les cas intacts, et constater leur échec sur la v12 ; couvre tous les scénarios ajoutés ; vérifier : liste des cas rouges consignée
- [x] 1.2 `AUD-SEC-15` — Étendre la concaténation et les appels `Nom(…)` ; couvre `secret-redaction › Une valeur sensible concaténée ou parenthésée est redigée jusqu'à la fin de l'expression` ; vérifier : sonde, LF, CRLF et CR, borne de 4 096
- [x] 1.3 `AUD-SEC-16` — Admettre l'utilisateur vide dans les motifs de masquage et de refus d'URL ; couvre `secret-redaction › Le mot de passe d'une URL est redigé quels que soient sa longueur et ses @` ; vérifier : sonde et test de borne
- [x] 1.4 `AUD-SEC-17` — Couvrir `SET PASSWORD` et `E'…'` ; couvre `secret-redaction › Le littéral SQL d'un mot de passe est redigé` ; vérifier : sonde
- [x] 1.5 `AUD-SEC-17` — Couvrir `putIfAbsent`, `Map.entry`, `to`, les clés constantes et `put` sur deux lignes ; couvre les exigences ajoutées sur les appels et les clés constantes, et `secret-redaction › Le second argument d'un appel put, setProperty ou setenv à clé sensible est redigé` ; vérifier : sonde
- [x] 1.6 Prouver la non-régression ; couvre `secret-redaction › La redaction marquée est bornée et stable` ; vérifier : idempotence, comparaison v12 et v13 sur corpus généré et sur les sources du dépôt, différences relues
- [x] 1.7 Masquer les deux côtés d'un diff, défaut trouvé par la relecture de sécurité ; couvre `secret-redaction › Les deux côtés d'un diff sont redigés` ; vérifier : sonde, LF et CRLF

## 2. Invalidation des index

- [x] 2.1 Passer à `secret-redaction-v13` et `content-v12` ; couvre `secret-redaction › Un changement de politique invalide les index dérivés` ; vérifier : `LuceneSearchIndexTest`, `SemanticIndexingServiceTest`
- [x] 2.2 Ajouter `V025` et son enregistrement dans `SchemaMigrator` ; couvre la même exigence ; vérifier : test d'upgrade depuis V024 (projets en `NOT_INDEXED`, registre conservé, checksums antérieurs inchangés)

## 3. Documentation durable

- [x] 3.1 Mettre à jour `docs/developer/secret-redaction.md` (formes, limites), `docs/developer/release-and-recovery.md` (V025) et les pages qui citent `content-v11` ou `secret-redaction-v12`, avec les contrats ; vérifier : `bash .claude/scripts/contracts.sh`, aucune mention courante périmée
- [x] 3.2 Citer les preuves relues dans la section « Traçabilité » de `design.md` (les lignes de `docs/developer/openspec-traceability.md` entrent avec les specs, à la synchronisation) ; vérifier : `bash scripts/release/test-openspec-doc-contracts.sh`

## 4. Validation

- [ ] 4.1 Valider l'ensemble ; vérifier : `./mvnw -B -ntp clean install`, `pwsh -NoProfile -File scripts/self-smoke.ps1`, `archgate check`, débit de redaction conforme sur la PR
- [x] 4.2 Faire relire par l'agent `nexus-security-auditor` ; vérifier : aucun constat bloquant ouvert
