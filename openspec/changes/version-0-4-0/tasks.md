# Tasks

Les tâches « Mainteneur » demandent son accord explicite au moment de l'action. Aucune n'est couverte par l'accord donné pour une autre.

## 1. Documentation durable (AUD-DOC-01)

- [ ] 1.1 Créer `docs/user/notes-de-version.md` avec la section 0.4.0 décrite dans `design.md`, et la lier depuis `docs/user/README.md` et `docs/user/quickstart.md` ; relire la liste des migrations et des PR depuis `v0.3.1` ; couvre `operational-documentation-contracts › Chaque version finale a sa section dans les notes de version` ; vérifier : chaque PR `feat` et `fix` visible par l'utilisateur, S1 et S2 compris, a sa ligne ou un motif d'omission dans la PR
- [ ] 1.2 Ajouter la mention « décrit `main` » à `README.md`, `docs/user/README.md`, `docs/user/quickstart.md` et `docs/developer/cli.md`, et son contrôle à `scripts/release/operational_doc_contracts.py` ; couvre `› Les pages d'entrée signalent qu'elles décrivent la branche main` ; vérifier : contrat vert, puis rouge sur une copie sans la mention
- [ ] 1.3 Ajouter au même script le contrôle de la section de version, pré-version comprise ; couvre `› Chaque version finale a sa section dans les notes de version` ; vérifier : cas 0.4.0 sans section rejeté, cas 0.4.0-rc.1 accepté
- [ ] 1.4 Mettre à jour la section `operational-documentation-contracts` de `docs/developer/ci-and-supply-chain.md`, la procédure de `docs/developer/release-and-recovery.md` (notes de version) et `docs/developer/openspec-traceability.md` ; vérifier : `bash .claude/scripts/contracts.sh`

## 2. Conditions de départ

- [ ] 2.1 Vérifier que tous les changes S1 et S2 sont fusionnés et qu'aucune PR prévue pour la 0.4.0 n'est ouverte ; vérifier : `gh pr list --base main --state open` et `openspec list`
- [ ] 2.2 Vérifier les runs du HEAD de `main`, dont la qualification sémantique `full` et le contrôle de fraîcheur de Java ; vérifier : `gh run list --branch main` sans run rouge ni en cours sur ce HEAD

## 3. Pré-version 0.4.0-rc.1

- [ ] 3.1 Préparer la PR de version : cinq `pom.xml`, `project.build.outputTimestamp` à la date UTC du commit ; vérifier : `git grep -n "0\.3\.1" -- "*pom.xml"` vide et contrats verts ; si un contrat exige la version dans les documents, les aligner dans la même PR
- [ ] 3.2 Prouver la reproductibilité ; vérifier : deux `./mvnw -B -ntp clean verify -DskipTests` donnent les mêmes SHA-256, selon `docs/developer/release-and-recovery.md`
- [ ] 3.3 Passer la validation du groupe 6 sur ce HEAD ; vérifier : quatre commandes vertes
- [ ] 3.4 Mainteneur : fusionner la PR de version ; vérifier : runs post-merge verts sur le nouveau HEAD de `main`
- [ ] 3.5 Mainteneur : poser et pousser le tag `v0.4.0-rc.1` sur ce HEAD ; vérifier : `release.yml` démarre et `validate-release-tag.sh` passe
- [ ] 3.6 Mainteneur : approuver l'environnement `release` ; vérifier : run `release.yml` vert
- [ ] 3.7 Vérifier la pré-version : `immutable` et `prerelease` à `true`, `latest` toujours sur 0.3.1, attestations de l'image, du ZIP et de l'installateur, version de Java embarquée ; vérifier : sorties `gh api` et `gh attestation verify` consignées
- [ ] 3.8 Installer la pré-version sur une copie d'un `NEXUS_HOME` de la 0.3.1 ; vérifier : projets conservés, état `NOT_INDEXED`, `nexus index` puis recherche réussis, retour à la 0.3.1 par la sauvegarde
- [ ] 3.9 Écrire le relevé daté de la pré-version dans `docs/project/history/` et l'ajouter à son `README.md` ; vérifier : `bash .claude/scripts/contracts.sh`

## 4. Version finale 0.4.0

- [ ] 4.1 Préparer la PR de version : cinq `pom.xml`, `outputTimestamp`, et tous les documents courants à la version, sur le modèle du commit `3ddccc5b`, avec `docs/developer/claude-code.md` ; vérifier : `git grep -n "0\.3\.1"` hors `docs/project/`, archives, tests et faits datés ne rend rien, et contrats verts
- [ ] 4.2 Prouver la reproductibilité ; vérifier : comme 3.2
- [ ] 4.3 Passer la validation du groupe 6 sur ce HEAD ; vérifier : quatre commandes vertes
- [ ] 4.4 Mainteneur : fusionner la PR de version ; vérifier : runs post-merge verts, dont la qualification sémantique `full`
- [ ] 4.5 Mainteneur : poser et pousser le tag `v0.4.0` sur ce HEAD ; vérifier : `release.yml` démarre
- [ ] 4.6 Mainteneur : approuver l'environnement `release` ; vérifier : run `release.yml` vert
- [ ] 4.7 Vérifier la publication : `gh api repos/FTurleque/nexus-context-engine/releases/latest --jq '{tag_name, immutable}'` rend `v0.4.0` et `true`, attestations valides, image `latest` au digest de `0.4.0` ; vérifier : sorties consignées
- [ ] 4.8 Mainteneur : remplacer les notes de la release par la section 0.4.0 (`gh release edit v0.4.0 --notes-file <fichier>`) ; vérifier : la page de la release affiche la consigne de réindexation

## 5. Après la publication

- [ ] 5.1 Écrire le relevé daté de la 0.4.0 dans `docs/project/history/`, sur le modèle de `release-0.3.1-immuable-2026-12-24.md`, et l'ajouter à son `README.md` ; vérifier : `bash .claude/scripts/contracts.sh`
- [ ] 5.2 Mettre à jour `docs/project/governance/ROADMAP.md` : version publiée, étape 7 livrée, limite de l'étape 5 retirée, décision n° 2 retirée, ligne dans « Livré » ; vérifier : `bash .claude/scripts/contracts.sh`
- [ ] 5.3 Passer AUD-DOC-01 à « fermé » dans `docs/project/audits/2026-12-27/findings.json` et `findings.md`, et noter la version publiée sur AUD-DEP-01 ; vérifier : les deux fichiers donnent le même statut

## 6. Validation complète

À passer sur le HEAD de chaque PR de version ; les cases se cochent sur la version finale.

- [ ] 6.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows) ; vérifier : `BUILD SUCCESS`, décomptes de tests consignés
- [ ] 6.2 `scripts/self-smoke.ps1` ; vérifier : sortie sans erreur
- [ ] 6.3 `bash .claude/scripts/contracts.sh` ; vérifier : code 0
- [ ] 6.4 `archgate check --base HEAD` ; vérifier : aucune violation

## Workflow follow-up

- Synchroniser les specs puis archiver le changement, sur demande explicite du mainteneur.
