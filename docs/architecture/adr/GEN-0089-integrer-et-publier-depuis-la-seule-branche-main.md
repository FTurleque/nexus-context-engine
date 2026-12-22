---
id: GEN-0089
title: "Intégrer et publier depuis la seule branche main"
domain: general
rules: false
---

# Intégrer et publier depuis la seule branche main

## Context

NEXUS a un seul mainteneur et un seul contributeur régulier. Une branche d'intégration `develop`, promue vers `main` avant chaque release, impose un second tour de CI et un risque de divergence. Constats du 2026-11-12 :

- la promotion FTurleque/nexus-context-engine#381 ne portait que deux PR documentaires et a demandé les huit checks requis ;
- un correctif fusionné directement sur `main` oblige à resynchroniser `develop` avant la promotion suivante ;
- le ruleset 20503835 « Protect main » protège `main` et ne cible pas `develop`.

Alternative étudiée à l'époque : garder `develop` pour l'intégration et `main` pour la release sépare le code intégré du code publié, mais double les tours de CI par release, sans second relecteur pour en tirer parti.

## Decision

**Statut : acceptée (2026-11-12).** Responsable : propriétaire du dépôt.

`main` est la seule branche d'intégration et la seule source des releases. Chaque PR y est qualifiée avant d'entrer, et la release reste un geste explicite sur un SHA déjà qualifié.

1. Une branche de travail part de `origin/main` et revient par une PR vers `main`, intégrée par merge commit exact-head.
2. Le ruleset « Protect main » porte les checks requis de toute PR. Les qualifications longues (benchmarks, corpus sémantique `full`, installateur, distribution Docker) se déclenchent sur un push de `main`.
3. Une release est un tag `vX.Y.Z` ou `vX.Y.Z-rc.N`, posé par le mainteneur sur un SHA de `main` après lecture des qualifications post-merge de ce SHA.
4. Dependabot cible `main` et Archgate compare à `origin/main`.
5. Le dépôt n'a aucune autre branche de longue durée.

Périmètre : branches, workflows, Dependabot, Archgate, processus de release. Hors périmètre : règles du ruleset, politique des tags et des releases immuables, `release.yml`.

## Do's and Don'ts

### Do

- Partir de `origin/main` et ouvrir chaque PR vers `main`.
- Déclencher les qualifications post-merge sur un push de `main`.
- Lire les qualifications post-merge du SHA avant de poser un tag de release.

### Don't

- Ne pas recréer de branche d'intégration de longue durée (`develop` ou autre).
- Ne pas faire cibler une autre branche que `main` par un workflow, Dependabot ou Archgate.
- Ne pas pousser directement sur `main`.

## Consequences

### Positive

- Un changement demande une seule PR, sans promotion ni resynchronisation.
- Les qualifications post-merge mesurent le SHA que le tag publie.

### Negative

- Une régression visible seulement après la fusion atteint `main` ; elle se corrige par une PR et la release attend que les qualifications soient vertes.
- `main` contient du code non publié : l'état publié se lit au dernier tag `v*`.

### Risks

- Un tag est posé sur un SHA dont une qualification a échoué : le skill `nexus-pr-workflow` impose de lire les runs avant le tag.
- Un workflow cible une branche disparue et ne se déclenche pas : un contrat refuse toute mention de `develop` dans `.github/`.
- Un second contributeur régulier ou des versions maintenues en parallèle justifieraient de réexaminer ce choix ; recréer une branche d'intégration demande de reprendre les déclencheurs et la protection. (Analyse du 2026-12-22.)

## Compliance and Enforcement

### Automated Enforcement

- Ruleset GitHub 20503835 « Protect main » : PR obligatoire, merge commit seul, checks requis.
- `scripts/release/test-final-audit-contracts.sh` : aucune mention de `develop` dans `.github/`.
- `scripts/release/test-operational-doc-contracts.sh` : Dependabot cible `main` ; le benchmark d'échelle post-merge surveille exactement `WATCHED_PATHS`.
- Hook `.claude/hooks/guard-command.ps1` : refuse un push direct vers `main`.

### Manual Enforcement

- Le mainteneur lit les qualifications du SHA avant de poser un tag.

## References

- Changement OpenSpec : `flux-sur-main-seule`.
- Vues arc42 : sans objet ; processus décrit dans [branch-governance.md](../../developer/branch-governance.md) et [release-and-recovery.md](../../developer/release-and-recovery.md).
- Étude ou PR : FTurleque/nexus-context-engine#381 ; décisions liées [GEN-0095](GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.md) (base d'Archgate), [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) (qualification sémantique après fusion), [SEC-0068](SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md) (publication).
- Complète : [GEN-0095](GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.md) (base de comparaison d'Archgate).
- Remplace : — · Remplacé par : —
