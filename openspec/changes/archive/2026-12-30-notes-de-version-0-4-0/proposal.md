# Proposition

## Why

Les pages d'entrée décrivent des commandes présentes sur `main` et absentes de la 0.3.1 publiée, sans le dire. L'utilisateur n'a pas non plus de page qui annonce les effets d'une mise à niveau, dont la réindexation de chaque projet.

## What Changes

- [Existant vérifié] `pom.xml` porte 0.3.1. `README.md`, `docs/developer/cli.md` et `docs/user/README.md` présentent sous ce numéro `freshness`, `project remove`, `symbols` et `usages`, arrivées après elle.
- [Exigence] `docs/user/notes-de-version.md` donne, pour la 0.4.0 en préparation, les apports, la rupture, la réindexation, la version de Java livrée et les limites, et une courte section 0.3.1.
- [Exigence] Quatre pages d'entrée disent qu'elles décrivent `main` et renvoient au dépôt au tag de la version installée. Le renvoi vise le dépôt et non la page, car `docs/user/quickstart.md` n'existe pas au tag `v0.3.1`.

## Type de changement

documentaire et outillage (documentation, contrat) : profil court.

## Périmètre et exclusions

**Dans le périmètre :** documentation utilisateur et contrat documentaire. Aucune surface CLI, REST ou MCP ne change.

**Hors périmètre :** numéro de version, tag et publication, portés par `version-0-4-0`.

**Dépendances :** tous les autres changes de la campagne, dont les notes décrivent les effets.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `operational-documentation-contracts`: les pages d'entrée signalent qu'elles décrivent `main` ; chaque version finale a sa section dans les notes de version.

## Impact

- Nouvelle page `docs/user/notes-de-version.md`, quatre pages d'entrée, `scripts/release/operational_doc_contracts.py`.

## Questions ouvertes

Aucune.
