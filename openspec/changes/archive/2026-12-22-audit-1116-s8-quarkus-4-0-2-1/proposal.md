# Proposition

## Why

`AUD-DEP-13` : la plate-forme est en Quarkus 4.0.2, visée par deux CVE critiques corrigées dans 4.0.2.1.

- [Existant vérifié] `pom.xml:62` fixe `4.0.2`. Maven Central publie `4.0.2.1` mais annonce encore `4.0.2` comme dernière version (`maven-metadata.xml`, lu le 2026-12-22).
- [Existant vérifié] D'après l'audit, les deux failles ne sont pas atteignables dans la configuration livrée : aucune politique `quarkus.http.auth.permission.*`, pas d'extension Keycloak, jeton exigé sur toutes les routes.
- [Existant vérifié] Le BOM 4.0.2.1 garde `reactor-core` 3.8.7, `jctools-core` 4.0.5 et `smallrye-common-constraint` 2.20.0.

## What Changes

- [Décision] Monter `quarkus.platform.version` en `4.0.2.1`.
- [Décision] Relire les exclusions de `requireUpperBoundDeps` et les planchers de Jackson et de `reactor-core` ; ne retirer que ceux que le nouveau BOM rend inutiles.
- [Décision] Ajouter au skill `nexus-dependency-bump` la recherche des versions d'urgence (suffixe `.N`) avant toute montée de Quarkus.

## Type de changement

outillage (dépendance et procédure).

## Périmètre et exclusions

**Dans le périmètre :**
- `pom.xml`, `.claude/skills/nexus-dependency-bump/SKILL.md`.

**Hors périmètre :**
- Une autre ligne de Quarkus, toute autre montée, toute politique d'autorisation par chemin.

## Capabilities

### New Capabilities

### Modified Capabilities

## Impact

- Adaptateur REST et ses transitifs, notices de licences, SBOM, image Docker, installeur Windows.
