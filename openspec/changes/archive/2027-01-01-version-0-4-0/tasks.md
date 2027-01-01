# Tasks

Les tâches « Mainteneur » demandent son accord explicite au moment de l'action. Aucune n'est couverte par l'accord donné pour une autre.

## 2. Conditions de départ

- [x] 2.1 Vérifier que tous les changes S1 et S2 et `notes-de-version-0-4-0` sont fusionnés et qu'aucune PR prévue pour la 0.4.0 n'est ouverte ; vérifier : `gh pr list --base main --state open` et `openspec list` Preuve : au 31/12/2026, aucune PR ouverte sur `main`, seul `version-0-4-0` actif.
- [x] 2.2 Vérifier les runs du HEAD de `main`, dont la qualification sémantique `full` et le contrôle de fraîcheur de Java ; vérifier : `gh run list --branch main` sans run rouge ni en cours sur ce HEAD Preuve : runs de `903ecaa1` verts (NEXUS CI, CodeQL, OSV) ; qualification sémantique `full` verte sur `affa8534`, dont il ne diffère que par des documents ; `workflow_hygiene.py java-upstream` PASS.

## 3. Pré-version 0.4.0-rc.1

- [x] 3.1 Préparer la PR de version : cinq `pom.xml`, `project.build.outputTimestamp` à la date UTC du commit ; vérifier : `git grep -n "0\.3\.1" -- "*pom.xml"` vide et contrats verts ; si un contrat exige la version dans les documents, les aligner dans la même PR
- [x] 3.2 Prouver la reproductibilité ; vérifier : deux `./mvnw -B -ntp clean verify -DskipTests` donnent les mêmes SHA-256, selon `docs/developer/release-and-recovery.md`
- [x] 3.3 Passer la validation du groupe 6 sur ce HEAD ; vérifier : quatre commandes vertes
- [x] 3.4 Mainteneur : fusionner la PR de version ; vérifier : runs post-merge verts sur le nouveau HEAD de `main`
- [x] 3.5 Mainteneur : poser et pousser le tag `v0.4.0-rc.1` sur ce HEAD ; vérifier : `release.yml` démarre et `validate-release-tag.sh` passe
- [x] 3.6 Mainteneur : approuver l'environnement `release` ; vérifier : run `release.yml` vert
- [x] 3.7 Vérifier la pré-version : `immutable` et `prerelease` à `true`, `latest` toujours sur 0.3.1, attestations de l'image, du ZIP et de l'installateur, version de Java embarquée ; vérifier : sorties `gh api` et `gh attestation verify` consignées Preuve : installateur rc.1 téléchargé sans exécution, SHA-256 et attestation conformes ; le reste dans le relevé de la rc.1.
- [x] 3.8 Installer la pré-version sur une copie d'un `NEXUS_HOME` de la 0.3.1 ; vérifier : projets conservés, état `NOT_INDEXED`, `nexus index` puis recherche réussis, retour à la 0.3.1 par la sauvegarde
- [x] 3.9 Écrire le relevé daté de la pré-version dans `docs/project/history/` et l'ajouter à son `README.md` ; vérifier : `bash .claude/scripts/contracts.sh`

## 4. Version finale 0.4.0

- [x] 4.1 Préparer la PR de version : cinq `pom.xml`, `outputTimestamp`, et tous les documents courants à la version, sur le modèle du commit `3ddccc5b`, avec `docs/developer/claude-code.md` ; vérifier : `git grep -n "0\.3\.1"` hors `docs/project/`, archives, tests et faits datés ne rend rien, et contrats verts Preuve : `0.3.1` ne reste que dans des faits datés, la feuille de route (5.2), les notes de version et les tests.
- [x] 4.9 Retirer la marque « non publiée » de la section 0.4.0 de `docs/user/notes-de-version.md` dans la même PR ; vérifier : `bash .claude/scripts/contracts.sh` Preuve : section « 0.4.0 » sans marque, contrats verts.
- [x] 4.2 Prouver la reproductibilité ; vérifier : comme 3.2 Preuve : deux `clean verify -DskipTests` sous Windows, SHA-256 identiques (JAR, runners, ZIP).
- [x] 4.3 Passer la validation du groupe 6 sur ce HEAD ; vérifier : quatre commandes vertes Preuve : groupe 6 vert sous Windows sur la version 0.4.0.
- [x] 4.4 Mainteneur : fusionner la PR de version ; vérifier : runs post-merge verts, dont la qualification sémantique `full` Preuve : PR #508 fusionnée (`2f8e60c7`), runs post-merge verts, qualification `full` 53044936545 verte.
- [x] 4.5 Mainteneur : poser et pousser le tag `v0.4.0` sur ce HEAD ; vérifier : `release.yml` démarre Preuve : tag `v0.4.0` sur `2f8e60c7`.
- [x] 4.6 Mainteneur : approuver l'environnement `release` ; vérifier : run `release.yml` vert Preuve : run 53055543341 vert.
- [x] 4.7 Vérifier la publication : `gh api repos/FTurleque/nexus-context-engine/releases/latest --jq '{tag_name, immutable}'` rend `v0.4.0` et `true`, attestations valides, image `latest` au digest de `0.4.0` ; vérifier : sorties consignées Preuve : relevé de la 0.4.0.
- [x] 4.8 Mainteneur : remplacer les notes de la release par la section 0.4.0 (`gh release edit v0.4.0 --notes-file <fichier>`) ; vérifier : la page de la release affiche la consigne de réindexation Preuve : notes de la release remplacées, consigne de réindexation affichée, lu par `gh release view v0.4.0` le 2027-01-01.

## 5. Après la publication

- [x] 5.1 Écrire le relevé daté de la 0.4.0 dans `docs/project/history/`, sur le modèle de `release-0.3.1-immuable-2026-12-24.md`, et l'ajouter à son `README.md` ; vérifier : `bash .claude/scripts/contracts.sh` Preuve : `release-0.4.0-immuable-2027-01-01.md`.
- [x] 5.2 Mettre à jour `docs/project/governance/ROADMAP.md` : version publiée, étape 7 livrée, limite de l'étape 5 retirée, décision n° 2 retirée, ligne dans « Livré » ; vérifier : `bash .claude/scripts/contracts.sh` Preuve : feuille de route à la 0.4.0, étape 7 livrée.

## 6. Validation complète

À passer sur le HEAD de chaque PR de version ; les cases se cochent sur la version finale.

- [x] 6.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows) ; vérifier : `BUILD SUCCESS`, décomptes de tests consignés Preuve : `BUILD SUCCESS` ; 3 502 (36 sautés), 160, 103 et 24 tests, aucun échec.
- [x] 6.2 `scripts/self-smoke.ps1` ; vérifier : sortie sans erreur Preuve : sortie sans erreur.
- [x] 6.3 `bash .claude/scripts/contracts.sh` ; vérifier : code 0 Preuve : code 0.
- [x] 6.4 `archgate check --base HEAD` ; vérifier : aucune violation Preuve : 44 règles, aucune violation.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement, sur demande explicite du mainteneur.
