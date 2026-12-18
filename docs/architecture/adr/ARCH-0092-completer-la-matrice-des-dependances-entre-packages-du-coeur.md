---
id: ARCH-0092
title: "Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée"
domain: architecture
rules: false
---

# Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée

- **Statut** : Accepted
- **Date** : 2026-12-17
- **Origine** : audit du 2026-11-16, sprint S5 (`AUD-ARC-12`, `AUD-ARC-01`, `AUD-ARC-02`, `AUD-ARC-04`) ; changement OpenSpec `audit-1116-s5-frontieres-coeur-api-index`
- **Complète** : [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)

## Context

[ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) garantit l'acyclicité du graphe des packages du cœur et automatise quatre règles de sens, mais son tableau ignore `cli`, `exposure`, les adaptateurs techniques et les fondations : une dépendance descendante non voulue (`context` vers `persistence.sqlite`) passe le build tant qu'elle ne ferme pas de cycle. Le relevé du graphe réel montre en outre trois arêtes hors tableau (`context.source.* ─► index.scan` pour `ProjectIgnoreMatcher`, `context ─► index` pour `CodeSymbol`, `search.semantic.lucene ─► search.lucene` pour `PersistentLuceneReaderSupport`) et trois types mal rangés dans `com.nexus.index` : `ProjectIndexLockManager` (verrou de fichier), `IndexingCapacityGate` (jauge) et `ExternalTaskRunner` (threads, public pour un seul utilisateur).

**Quelle matrice complète imposer, où placer ces types, et comment prouver que chaque entrée est vérifiée ?**

## Options envisagées

- Matrice : interdictions ajoutées une à une, ArchUnit (refusé par ARCH-0076), ou **table fermée `package → packages autorisés`, échec sur tout package non classé**.
- `ProjectIgnoreMatcher` : `com.nexus.paths` (JGit entrerait dans une fondation), autoriser `context.source.* ─► index.scan`, ou **package feuille `com.nexus.scan.rules`**.
- Verrou, jauge, exécuteur : les garder dans `com.nexus.index`, ou **`com.nexus.index.lock` et `ExternalTaskRunner` en visibilité package dans `com.nexus.index.service`**.
- Arêtes `context ─► index` et `search.semantic.lucene ─► search.lucene` : déplacer les types, ou **les autoriser nommément**.
- Tableau : page générée, ou **tenu dans l'ADR avec un test d'égalité**. Fixtures : à la main, ou **générées par entrée avec contrôle de complétude**.

## Decision

**Table fermée `package → packages autorisés`, package feuille `com.nexus.scan.rules`, sous-package `com.nexus.index.lock`, `ExternalTaskRunner` package-private, quatre arêtes nommées, tableau tenu dans l'ADR, fixtures générées avec contrôle de complétude.**

### Matrice des sens

`CoreArchitectureRules` encode, par package de production, l'ensemble fermé des packages `com.nexus` qu'il peut référencer (imports ou noms qualifiés) ; un package absent de la table échoue.

| Package (sans `com.nexus.`) | Packages qu'il peut référencer |
|---|---|
| `application` | tous les autres packages, sauf `cli` |
| `cli` | `application`, `config`, `context`, `exposure`, `index`, `project`, `ranking`, `search`, `security` |
| `config` | aucun |
| `context` | `context.model`, `context.source`, `context.source.git`, `context.source.skill`, `index`, `paths`, `project`, `ranking`, `search`, `search.candidate`, `security`, `token` |
| `context.model` | `search.candidate` |
| `context.source` | `context.model`, `paths`, `project`, `search.candidate`, `security` |
| `context.source.git` | `context.model`, `context.source`, `paths`, `project`, `search.candidate` |
| `context.source.instruction` | `context.source`, `paths`, `project`, `scan.rules`, `search.candidate`, `security` |
| `context.source.skill` | `context.model`, `context.source`, `paths`, `project`, `scan.rules`, `search.candidate`, `security`, `token` |
| `exposure` | `context`, `context.model`, `index`, `paths`, `project`, `ranking`, `search`, `security` |
| `index` | `paths`, `security` |
| `index.java` | `index`, `paths`, `security` |
| `index.jdt` | `config`, `index`, `index.scan`, `paths`, `security` |
| `index.lock` | `config`, `index`, `security` |
| `index.markdown` | `index` |
| `index.minos` | `index`, `index.scan`, `paths`, `security` |
| `index.scan` | `index`, `paths`, `scan.rules`, `security` |
| `index.scip` | `index`, `paths`, `security` |
| `index.service` | `index`, `index.lock`, `index.scan`, `project`, `search`, `security` |
| `paths` | aucun |
| `persistence` | aucun |
| `persistence.sqlite` | `config`, `index`, `persistence`, `project`, `security` |
| `project` | aucun |
| `ranking` | `search.candidate` |
| `ranking.graph` | `config`, `index`, `paths`, `project`, `search.candidate` |
| `scan.rules` | `paths`, `security` |
| `search` | `config`, `index`, `paths`, `project`, `ranking`, `ranking.graph`, `search.candidate` |
| `search.candidate` | `index`, `project` |
| `search.lucene` | `config`, `index`, `paths`, `project`, `search`, `search.candidate`, `security` |
| `search.semantic` | `index`, `paths`, `project`, `search`, `search.candidate`, `security` |
| `search.semantic.lucene` | `config`, `index`, `search.lucene`, `search.semantic`, `security` |
| `search.semantic.ollama` | `search.semantic` |
| `security` | `config`, `paths` |
| `token` | aucun |

- `application` est la composition root, seul à construire les adaptateurs techniques (`persistence.sqlite`, `search.lucene`, `search.semantic.lucene`, `search.semantic.ollama`, `index.jdt`, `index.scip`, `index.minos`), sauf les arêtes nommées. Seul `cli` référence `application`, aucun package ne référence `cli`. Les fondations (`config`, `paths`, `project`, `token`, `persistence`) ne référencent aucun autre package ; `security` référence `config` et `paths`.
- Arêtes nommées : `context ─► index` (`CodeSymbol`), `search.semantic.lucene ─► search.lucene` (`PersistentLuceneReaderSupport`), `index.jdt ─► index.scan` et `index.minos ─► index.scan` (`ProjectScanner`). Les types ne bougent pas.
- Placements : `ProjectIgnoreMatcher` dans `com.nexus.scan.rules` (ne référence que `paths` et `security`, plus JGit) ; `ProjectIndexLockManager` et `IndexingCapacityGate` dans `com.nexus.index.lock` ; `ExternalTaskRunner` package-private dans `com.nexus.index.service`. `com.nexus.index` ne porte plus ni verrou, ni jauge, ni exécuteur.
- Le test génère par entrée une fixture qui importe un type non autorisé et n'échoue que sur la règle de l'entrée, et nomme toute entrée sans fixture ; `CoreArchitectureTest` lit ce tableau et échoue s'il diffère de `CoreDependencyMatrix`. Hors décision : les cycles entre espaces de premier niveau voulus, les règles d'import des adaptateurs Maven ([ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md)).

## Do's and Don'ts

- Déclarer toute nouvelle dépendance dans `CoreDependencyMatrix` et dans ce tableau, avec sa fixture négative ; ne référencer un adaptateur technique que depuis `application` ; ne jamais référencer `cli`.
- Ne pas faire importer `index.scan` par `context.source`, ni remettre verrou, jauge ou exécuteur dans `com.nexus.index`.

## Consequences

Une dépendance descendante non voulue échoue au build avec la règle, la classe et le type fautifs. La matrice fige des arêtes aujourd'hui fortuites ; une arête nouvelle exige deux éditions (test et ADR), l'égalité attrapant l'oubli mais pas une arête superflue. Le parseur ne voit que les imports et noms qualifiés. Un chemin déplacé peut rester épinglé ailleurs : `git grep`, `contracts.sh` et `archgate check` le détectent.

## Compliance and Enforcement

`CoreArchitectureTest` (règles `matrice-dependances:<package>`, `matrice-package-non-classe`, fixtures, complétude, égalité avec l'ADR), `archgate check` et `bash .claude/scripts/contracts.sh`.

## Conditions de réexamen

Passage à des modules Maven ou à `module-info.java`, nom de package devenu inadapté, tableau trop long pour une revue humaine, règle portant sur le bytecode.

## Mise en œuvre

Chemins courants, sans réécrire [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md), [SEC-0082](SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md), [BE-0083](BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md) ni ARCH-0076 qui citent les anciens :

- `core/src/main/java/com/nexus/index/lock/ProjectIndexLockManager.java` et `IndexingCapacityGate.java` (anciennement `index/`) ;
- `core/src/main/java/com/nexus/scan/rules/ProjectIgnoreMatcher.java` (anciennement `index/scan/`) ; la règle `BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.rules.ts` lit ce chemin et `index/scan/` ;
- `core/src/main/java/com/nexus/index/service/ExternalTaskRunner.java` (anciennement `index/`) ;
- `core/src/test/java/com/nexus/architecture/` : `CoreArchitectureTest`, `CoreArchitectureRules`, `CoreDependencyMatrix`, `DependencyMatrixFixtures`.

## References

[ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md), [ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md) ; changement `openspec/changes/archive/2026-12-18-audit-1116-s5-frontieres-coeur-api-index/` ; audit `docs/project/audits/2026-11-16/`. Description : [architecture d'implémentation](../../developer/architecture-implementation.md).
