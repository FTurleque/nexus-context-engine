---
id: SEC-0068
title: "Publier les releases depuis un environnement protégé, avec des assets attestés et des tags de pré-version"
domain: security
rules: false
---

# Publier les releases depuis un environnement protégé, avec des assets attestés et des tags de pré-version

## Context

[GEN-0031](GEN-0031-packager-la-cli-dans-un-jar-autonome.md) décide ce que le build produit, pas comment les livrables sont publiés : ZIP, installeur Windows et image GHCR. Le [contrat de publication immuable](../../developer/immutable-release-publishing.md) fixe un build unique de l'image, un contrôle préalable et des tags version et SHA immuables, `latest` étant déplacé en dernier.

Faits relevés le 2026-11-07 (audit du 2026-10-17) :

- `release.yml` transmettait tous les secrets du dépôt au build Windows par `secrets: inherit` (AUD-DEP-21).
- La publication n'avait aucun environnement protégé, et aucune règle ne couvrait les tags `v*` (AUD-DEP-03).
- Seule l'image était attestée ; ZIP et `setup.exe` n'avaient qu'une empreinte publiée à côté d'eux (AUD-DEP-09).
- Seuls les tags `vX.Y.Z` étaient acceptés : la chaîne ne pouvait pas être répétée sans version finale (AUD-DEP-02).

Faits relevés le 2026-11-11, après `v0.2.0` (AUD-DEP-37) :

- Un ruleset unique avec contournement administrateur a permis de supprimer le tag `v0.2.0` et de le reposer sur un autre commit. Retirer ce contournement interdirait aussi de créer un tag.
- Les releases n'étaient pas immuables, et GitHub n'applique ce réglage qu'aux releases publiées après son activation.

### Critères de décision

1. Rien n'est publié sans approbation, et la protection ne se modifie pas dans une PR. Ce critère prime.
2. Chaque asset publié a une preuve de provenance vérifiable par l'utilisateur.
3. Le coût financier est nul.
4. La chaîne se répète avant une version finale.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque (2026-11-07) :

| Option | Protection | Provenance | Coût | Verdict |
|---|---|---|---|---|
| A. Statu quo | un tag poussé suffit à publier | image seule | nul | écartée : critère 1 |
| B. Conditions dans le workflow | modifiable par toute PR | image seule | nul | écartée : critère 1 |
| C. Environnement protégé, attestations, pré-versions, sans Authenticode | réglage du dépôt, lisible par `gh api` | tous les assets | réglages manuels, une approbation par release, avertissement SmartScreen | retenue |
| D. Clé gérée hors GitHub (Sigstore, KMS) | comme C | indépendante de GitHub | outillage et gestion de clé | écartée : disproportionnée sans consommateur externe |
| E. C avec Authenticode | comme C | tous les assets, plus signature | certificat payant, clé sur matériel ou service distant | écartée : critère 3 |

Une signature sans coût ou des consommateurs exigeant une preuve indépendante inverseraient ce choix.

## Decision

**Statut : proposée (2026-11-07).** Responsable : propriétaire du dépôt.

La release se publie depuis un environnement GitHub protégé, avec des assets tous attestés et des tags de pré-version (option C). C'est l'option gratuite la plus simple dont la protection est hors du code des PR.

1. **Secrets.** Aucun workflow n'écrit `secrets: inherit`. Un workflow réutilisable reçoit par leur nom les seuls secrets qu'il déclare. `release.yml` n'en transmet aucun à `windows-installer.yml`, appelé avec `require_authenticode: false`.
2. **Environnement.** Le job `publish` déclare `environment: release` : reviewer requis (le mainteneur) et déploiement limité aux tags `v*`. L'environnement ne porte aucun secret. Le job Windows n'y entre qu'avec `require_authenticode: true`, que `release.yml` n'utilise pas. Rien n'est écrit dans GHCR ni dans les releases avant l'approbation.
3. **Tags et releases immuables.** Deux rulesets couvrent `refs/tags/v*` : création réservée au mainteneur ; mise à jour et suppression interdites à tous. Les releases publiées sont immuables.
4. **Attestations.** Avant l'upload, `actions/attest`, épinglé au même SHA que pour l'image, atteste en `subject-path` chaque ZIP et chaque `setup.exe`, puis `gh attestation verify` les vérifie. Un échec arrête le job avant tout upload et avant `latest`.
5. **Assets Windows non signés.** Leur provenance est l'attestation. La signature optionnelle de `windows-installer.yml` reste réservée à une qualification manuelle.
6. **Pré-versions.** Le tag est `vX.Y.Z` ou `vX.Y.Z-rc.N`, égal à la version Maven et sur la tête de `main`. Une pré-version publie une release marquée comme telle, sous des tags d'image immuables, sans déplacer `latest`. La première exécution est une répétition sur `X.Y.Z-rc.1`, prouvée par un relevé daté.

Périmètre : `release.yml`, `windows-installer.yml`, scripts de `scripts/release/` et réglages GitHub. Hors périmètre : build unique et contrôle préalable GHCR, confinement des secrets dans le job Windows.

### Architecture et migration

Avant : un tag `v*` déclenche build et publication avec les secrets du dépôt. Après :

```mermaid
flowchart LR
  T[Tag v* créé par le mainteneur] --> B[Build image et assets Windows, sans secret]
  B --> A{Approbation de l'environnement release}
  A --> G[Publication et attestation de l'image]
  G --> S[Attestation puis vérification des assets Windows]
  S --> P[Publication de la release]
  P --> I{Release immuable ?}
  I -->|oui| L[latest, sauf pré-version]
```

L'environnement et les rulesets sont créés et relus par `gh api` avant la fusion du workflow, car GitHub crée sans protection un environnement absent. L'immuabilité est activée avant toute release ; `v0.2.0`, publiée avant, reste modifiable. La première version finale suit une répétition réussie sur pré-version.

## Do's and Don'ts

### Do

- Transmettre par leur nom les seuls secrets déclarés.
- Déclarer `environment: release` sur `publish`, avec reviewer requis et tags `v*` seulement.
- Protéger `refs/tags/v*` par deux rulesets actifs : création réservée au mainteneur ; mise à jour et suppression interdites, sans contournement.
- Activer les releases immuables, et vérifier le champ `immutable` avant de déplacer `latest`.
- Attester chaque ZIP et `setup.exe` et les vérifier avant tout upload.
- Documenter `gh attestation verify` pour l'utilisateur, seule preuve de provenance des assets Windows.
- Accepter `vX.Y.Z-rc.N` égal à la version Maven et à la tête de `main`, sans toucher à `latest`.
- Reprendre une release échouée sur le même tag si le commit n'a pas changé, sinon publier une nouvelle version.
- Consigner la répétition dans `docs/project/history/`.

### Don't

- Ne pas écrire `secrets: inherit` dans `.github/workflows/`.
- Ne pas exiger Authenticode dans `release.yml` sans certificat ni décision de remplacement.
- Ne pas publier dans GHCR ou les releases sans approbation.
- Ne pas téléverser un asset dont l'attestation n'est pas vérifiée.
- Ne pas déplacer `latest` pour une pré-version.
- Ne pas déplacer ni réutiliser un tag d'image version ou SHA.
- Ne pas supprimer, déplacer ni recréer un tag `v*`, même après un échec.
- Ne pas ajouter de contournement aux règles `update` et `deletion`.

## Consequences

### Positive

- Un tag poussé par un tiers ou un jeton volé ne publie rien sans approbation.
- L'utilisateur vérifie image, ZIP et `setup.exe` par la même commande.
- La chaîne s'exécute de bout en bout avant une version finale.
- Un tag désigne toujours le même commit ; le déplacer exige de modifier un ruleset, geste visible dans le journal d'audit.

### Negative

- Chaque release attend l'approbation du mainteneur.
- Windows affiche « éditeur inconnu » à l'installation.
- Les réglages vivent hors du dépôt et ne se vérifient qu'en lecture.
- Une version `-rc` peut rester sur `main` et occupe le registre GHCR réel.
- Un échec suivi d'un correctif consomme un numéro de version.
- Le contrôle `immutable` suit la publication : il signale sans dépublier.

### Risks

- Un asset Windows est remplacé avant son téléchargement : attestation, vérification documentée et empreintes `.sha256`.
- L'environnement manque au premier run : création et relevé avant la fusion.
- Un réglage GitHub change hors revue : lecture par `gh api` à chaque répétition.
- Le mainteneur approuve seul : la protection vise la publication non sollicitée, pas la revue à deux.
- Une pré-version est prise pour finale : marquage, `latest` inchangé, tags distincts.
- L'immuabilité est désactivée : code 79 avant `latest` et lecture avant chaque tag.

### Réversibilité

Le mainteneur retire l'environnement ou les rulesets dans les réglages, et une PR rétablit le workflow. Le point de non-retour est la publication : release, tags et numéro de version immuables ne se reprennent pas. Une release fautive se corrige par une nouvelle version, selon la [procédure de reprise](../../developer/release-and-recovery.md#reprise-dune-release-échouée). Réexaminer la décision si Authenticode devient gratuit, si des consommateurs exigent une signature indépendante de GitHub, si un second mainteneur permet une revue à deux, si GitHub change ses attestations ou si un autre registre que GHCR est visé.

## Compliance and Enforcement

### Automated Enforcement

- `scripts/release/test-final-audit-contracts.sh`, lancé par `bash .claude/scripts/contracts.sh` : refus de `secrets: inherit`, environnement de `publish`, appel Windows sans secret, attestation et vérification avant upload, références à cet ADR.
- `scripts/release/test-release-tag-policy.sh` : tags acceptés et refusés.
- `scripts/release/publish-github-release-assets.sh` : code 79 si la release n'est pas immuable, couvert par `test-publish-github-release-assets.sh`.
- `scripts/release/test-operational-doc-contracts.sh` : procédure de reprise présente, commandes qui déplacent ou suppriment un tag `v*` refusées dans `docs/developer/`.

### Manual Enforcement

- La revue de `release.yml` et `windows-installer.yml` vérifie secrets, environnement et ordre des attestations.
- Le mainteneur relit les réglages, qu'aucun contrôle automatique ne couvre pour les rulesets :

```powershell
gh api repos/FTurleque/nexus-context-engine/environments
```

```powershell
gh api repos/FTurleque/nexus-context-engine/immutable-releases
```

```powershell
gh api repos/FTurleque/nexus-context-engine/rulesets
```

### Suivi après déploiement

Seuils et échéances proposés par l'analyse du 2026-12-22.

| Indicateur | Seuil de réexamen | Échéance | Responsable | Action |
|---|---|---|---|---|
| Environnement, rulesets et immuabilité | un réglage absent ou modifié | à chaque répétition et avant chaque tag | mainteneur | rétablir le réglage avant de publier |
| Champ `immutable` de la release | valeur autre que `true` | à chaque publication | mainteneur | ne pas déplacer `latest`, corriger le réglage |
| Attestations des assets | une vérification en échec | à chaque publication | mainteneur | arrêter la release |

## References

- Changement OpenSpec : `openspec/changes/archive/2026-11-08-sprint-09-chaine-de-release-executable/` (D1, D3, D4, D9), `sprint-14-plafond-charge-et-release-immuable` ; spécification `openspec/specs/release-pipeline/`.
- Vues arc42 : [section 7, déploiement](../arc42/07-vue-deploiement.md).
- Étude ou PR : audit du 2026-10-17, section S9 ; [répétition du 2026-11-08](../../project/history/release-rehearsal-0.2.0-rc.2-2026-11-08.md) ; [reprise d'une release](../../developer/release-and-recovery.md), [gouvernance des branches](../../developer/branch-governance.md).
- Complète : [GEN-0031](GEN-0031-packager-la-cli-dans-un-jar-autonome.md).
- Remplace : — · Remplacé par : —
