# Proposition

## Why

Les règles OpenSpec de `openspec/config.yaml` demandent une exigence de 500 caractères ou moins et des vues UML dans la page durable de chaque capacité. Deux écarts subsistent sur les 44 specs de référence.

- [Écart] `secret-redaction › Une valeur sensible trop longue n'exclut que son fichier` compte 552 caractères (`openspec/specs/secret-redaction/spec.md:26`) : `openspec validate --all --strict` échoue sur cette seule spec.
- [Écart] Trois pages durables, qui portent cinq capacités, n'ont aucun diagramme : `docs/developer/adapter-coverage-gates.md`, `docs/developer/branch-governance.md` et `docs/developer/scale-regression-benchmark.md`.

[Existant vérifié] `adapter-coverage-gates.md` justifie cette absence pour ses deux sections : des listes de règles et de correspondances que des tableaux rendent mieux. Cette raison vaut pour les tableaux, qui restent. Elle ne couvre pas les enchaînements décrits en prose dans les mêmes sections : contrôle des planchers, rejeu d'une graine.

## What Changes

- [Proposition] Raccourcir le texte de l'exigence de `secret-redaction` sans changer son sens. Titre et scénarios inchangés.
- [Proposition] Ajouter cinq vues, une par capacité, chacune sur un enchaînement que les tableaux ne montrent pas.
- [Proposition] Remplacer les deux phrases qui annoncent l'absence de diagramme.

## Type de changement

documentaire

## Périmètre et exclusions

**Dans le périmètre :**

- parties « Sécurité et confinement » (texte d'une exigence) et « Distribution et chaîne d'approvisionnement » (vues) ;
- surfaces CLI, REST et MCP : aucune n'est modifiée.

**Hors périmètre :**

- code, tests, workflows, politique de redaction et sa version, migrations, réglages GitHub ;
- écarts déjà consignés dans les pages (endpoint sans test dans `NexusResourceTest`, réglages GitHub non surveillés) ;
- vues des 39 autres capacités et exigences qui n'ont qu'un scénario.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `secret-redaction`: texte raccourci de « Une valeur sensible trop longue n'exclut que son fichier », comportement identique.

## Impact

- `openspec/specs/secret-redaction/spec.md`, à la synchronisation du delta.
- `docs/developer/adapter-coverage-gates.md`, `docs/developer/branch-governance.md`, `docs/developer/scale-regression-benchmark.md`.
- `docs/developer/openspec-traceability.md` : colonne « Vue ou conception » des exigences illustrées.
- `docs/developer/scale-regression-benchmark.md` est un chemin surveillé (`.github/workflows/scale-benchmark.yml`, `WATCHED_PATHS`) : la PR déclenchera la mesure complète du benchmark d'échelle.
- Aucun effet coûteux à inverser : ni migration, ni reconstruction d'index, ni contrat public, ni dépendance.
