# Proposition

## Why

Les améliorations de recherche de l'étape 5 ne sont disponibles qu'en construisant `main`. Les utilisateurs de la 0.3.1 lisent pourtant une documentation qui les décrit.

Ce change réalise l'étape 7 de `docs/project/governance/ROADMAP.md` : publier la 0.4.0, après les changes S1 et S2 de l'audit.

## What Changes

| Constat | Traitement | Tâches |
|---|---|---|
| AUD-DOC-01 | Publier la 0.4.0 ; signaler dans quatre pages d'entrée qu'elles décrivent `main` | groupes 1 à 5 |
| AUD-DEP-01 (part utilisateur) | Livrer la version de Java déclarée par le change S1 | groupes 3 et 4 |

- [Existant vérifié] `pom.xml` porte 0.3.1, publiée le 24/12/2026. `README.md`, `docs/developer/cli.md` et `docs/user/README.md` présentent sous ce numéro `freshness`, `project remove`, `symbols` et `usages`, arrivées après elle.
- [Décision] Numéro 0.4.0, publiée après S1 et S2 : choix du mainteneur, le 27/12/2026.
- [Exigence] Une page `docs/user/notes-de-version.md` donne les apports, la rupture, la réindexation, la version de Java livrée et les limites.
- [Exigence] Quatre pages d'entrée disent qu'elles décrivent `main` et renvoient au tag de la version installée.
- [Proposition] Une pré-version `0.4.0-rc.1` précède la version finale, car S1 change le Java, les images et les contrôles de la chaîne.
- [Écart] La demande citait les migrations V025 à V027. V025 est déjà dans la 0.3.0 et la 0.3.1. Depuis la 0.3.1, V026 et V027 invalident les index, plus celles que S2 ajouterait.

## Type de changement

documentaire et outillage (version, documentation, contrat) : profil court.

## Périmètre et exclusions

**Dans le périmètre :** partie « Distribution et CI » et documentation utilisateur. Aucune surface CLI, REST ou MCP ne change.

**Hors périmètre :**
- Les autres écarts de documentation de l'audit (S7).
- Une 0.3.2 corrective : la 0.4.0 porte la montée de Java.
- La chaîne de publication et ses gardes, inchangées.
- L'étape 6 de la feuille de route.

**Dépendances :** `audit-1227-s1-marge-corpus-et-java-livre`, `audit-1227-s2-indexation-tolerante-aux-fichiers` et `audit-1227-s2-semantique-incrementale-et-explications`, tous fusionnés.

**Accord du mainteneur :** la fusion de chaque PR de version, la pose de chaque tag, l'approbation de l'environnement `release` et la modification des notes GitHub. Chacun est une tâche à part.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities
- `operational-documentation-contracts`: les pages d'entrée signalent qu'elles décrivent `main` ; chaque version finale a sa section dans les notes de version.

## Impact

- `pom.xml` (version et `project.build.outputTimestamp`) et les quatre `pom.xml` de module.
- Documents qui portent la version : environ 25 fichiers, sur le modèle du commit `3ddccc5b`.
- Nouvelle page `docs/user/notes-de-version.md` et relevé daté dans `docs/project/history/`.
- `scripts/release/operational_doc_contracts.py`.
- Chez l'utilisateur : chaque projet doit être réindexé après la mise à niveau.
- Effet coûteux à inverser : un tag et une release immuables ne se corrigent pas ; une erreur demande une 0.4.1.

## Questions ouvertes

- [Question] Le mainteneur veut-il la pré-version `0.4.0-rc.1` ? Recommandée ; sans elle, le groupe 3 est retiré et le groupe 4 reste inchangé.
