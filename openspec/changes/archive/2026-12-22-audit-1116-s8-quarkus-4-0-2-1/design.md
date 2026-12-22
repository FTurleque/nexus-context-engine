# Design

**Profil :** court (montée de version).

## Contexte

Voir `proposal.md`. Procédure : skill `nexus-dependency-bump`.

## Décisions

- [Décision] Conserver les planchers Jackson et `reactor-core` : le BOM reste en dessous.
- [Décision] Modifier `pom.xml` sans décaler ses lignes, citées par `docs/developer/`, ou réaligner les renvois.
- [Décision] Pas d'ADR : correctif de la même ligne, réversible par retour de la propriété.

## Sécurité et isolation

- [Exigence] Le gate OSV du SBOM agrégé passe sans exception nouvelle.

## Compatibilité, migration et retour arrière

Aucune donnée ne change. Retour arrière : remettre `4.0.2`.

## Traçabilité

| Constat | Tâche | Preuve |
|---|---|---|
| `AUD-DEP-13` | 1.1 à 2.2 | build, arbre de dépendances, OSV |
