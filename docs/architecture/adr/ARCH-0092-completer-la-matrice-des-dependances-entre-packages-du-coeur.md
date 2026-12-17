---
id: ARCH-0092
title: "Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée"
domain: architecture
rules: false
---

# Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée

- **Statut** : Proposed
- **Date** : 2026-12-17
- **Origine** : audit du 2026-11-16, sprint S5 (`AUD-ARC-12`, `AUD-ARC-01`, `AUD-ARC-02`, `AUD-ARC-04`) ; changement OpenSpec `audit-1116-s5-frontieres-coeur-api-index`
- **Complète** : [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)

## Context

[ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) est accepté : il garantit l'acyclicité du graphe des packages du cœur et automatise quatre règles de sens (`index-sans-search`, `context-source-sans-context`, `ranking-sans-search`, `search-semantic-sans-ollama`). Son tableau des sens autorisés (section « Graphe des packages acyclique ») ignore `cli`, `exposure`, `persistence.sqlite`, `search.lucene`, `index.jdt`, `index.scip`, `index.minos`, `index.java`, `index.markdown` et les fondations (`config`, `paths`, `token`, `security`). Aucun test ne vérifie le tableau pour ces packages : une dépendance descendante non voulue (`context` vers `persistence.sqlite`, `exposure` vers `search.lucene`) passerait le build tant qu'elle ne ferme pas de cycle. `docs/developer/architecture-implementation.md` le reconnaît : les règles de sens ne couvrent que quatre sens.

Le relevé du graphe réel (imports et noms `com.nexus.*` pleinement qualifiés de `core/src/main/java`, commentaires et chaînes retirés, rattachés au plus long package connu, comme le fait `JavaSourceGraph`) montre trois écarts avec le tableau d'ARCH-0076 :

- `context.source.instruction` et `context.source.skill` importent `com.nexus.index.scan` pour `ProjectIgnoreMatcher` ; ARCH-0076 limite `context.source.*` à `context.model` et `search.candidate` ;
- `com.nexus.context.ContextFragmentFactory` importe `com.nexus.index.CodeSymbol` ;
- `com.nexus.search.semantic.lucene.PersistentLuceneSemanticSearchIndex` importe `com.nexus.search.lucene.PersistentLuceneReaderSupport`.

Deux placements contredisent aussi la phrase d'ARCH-0076 « `com.nexus.index` garde le modèle et les ports » : `ProjectIndexLockManager` (verrou de fichier inter-processus, `FileChannel`/`FileLock`), `IndexingCapacityGate` (jauge de concurrence) et `ExternalTaskRunner` (threads plateforme, circuit-breaker) étaient dans le package racine de l'index, ce dernier en visibilité publique alors que son seul utilisateur est `ExternalCodeIntelligenceRefresher`. `ProjectIgnoreMatcher` (évaluation des règles d'exclusion de type gitignore, JGit) résidait dans le package de scan d'indexation.

La question est : **quelle matrice complète des sens de dépendance entre packages du cœur imposer, où placer les types mal rangés, et comment prouver que chaque entrée de la matrice est réellement vérifiée ?**

## Options envisagées

- **Matrice** : règles d'interdiction ajoutées une à une (quatre règles existantes plus quelques autres : la liste des interdits reste ouverte, un nouveau package est libre par défaut) ; ArchUnit (dépendance de test supplémentaire, refusée par ARCH-0076) ; **table `package → ensemble fermé de packages autorisés`, avec échec sur tout package non classé** (une nouvelle arête passe par la table, donc par l'ADR).
- **Place de `ProjectIgnoreMatcher`** : `com.nexus.paths` (cible proposée par l'audit : fait entrer JGit dans une fondation sans dépendance externe) ; autoriser `context.source.* ─► index.scan` (le package de scan resterait une dépendance des sources de contexte) ; **package feuille dédié, `com.nexus.scan.rules`, qui ne référence que `paths` et `security`** (plus JGit).
- **Verrous et exécuteur** : les laisser dans `com.nexus.index` (le modèle porte de l'infrastructure) ; **`com.nexus.index.lock` pour le verrou et la jauge, `ExternalTaskRunner` en visibilité package dans `com.nexus.index.service`**.
- **Arêtes `context ─► index` et `search.semantic.lucene ─► search.lucene`** : déplacer `CodeSymbol` et `PersistentLuceneReaderSupport` vers un package de modèle ou de support commun ; **les autoriser nommément** (le coût d'un déplacement dépasse le gain, les deux types ne portent pas d'autre dépendance).
- **Forme du tableau** : page générée depuis la table du test (une seule source, mais un fichier produit à committer) ; **tableau tenu dans l'ADR, avec un test d'égalité contre la table du test** (lecture humaine directe, contrôle mécanique de la dérive).
- **Fixtures négatives** : écrites à la main, une trentaine de cas qui divergeraient ; **générées par entrée, avec un contrôle de complétude**.

## Decision

**Options retenues : table fermée `package → packages autorisés`, package feuille `com.nexus.scan.rules`, sous-package `com.nexus.index.lock`, `ExternalTaskRunner` package-private, quatre arêtes autorisées nommément (`context ─► index` et `search.semantic.lucene ─► search.lucene`, relevées par l'audit, plus `index.jdt ─► index.scan` et `index.minos ─► index.scan`), tableau tenu dans l'ADR et contrôlé, fixtures générées avec contrôle de complétude.**

### Matrice des sens

`CoreArchitectureRules` encode, pour chaque package de production du cœur, l'ensemble fermé des packages `com.nexus` qu'il peut référencer, importés ou pleinement qualifiés. Toute référence hors de l'ensemble échoue avec la règle `matrice-dependances:<package>`, la classe et le type référencé. Un package de production absent de la table échoue avec la règle `matrice-package-non-classe`. Les noms sont donnés ci-dessous sans le préfixe `com.nexus.` ; un package qui ne figure pas dans la colonne de droite d'une ligne n'est pas référençable depuis cette ligne.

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

Lecture :

- `application` est la composition root : il référence tous les packages sauf `cli`, et seul il construit les adaptateurs techniques. Les adaptateurs `persistence.sqlite`, `search.lucene`, `search.semantic.lucene`, `search.semantic.ollama`, `index.jdt`, `index.scip` et `index.minos` ne sont référencés que par `application`, plus l'exception nommée ci-dessous.
- Seul `cli` référence `application`, et aucun package ne référence `cli`.
- Les fondations (`config`, `paths`, `project`, `token`, `persistence`, `security`) ne dépendent que d'elles-mêmes : `security` référence `config` et `paths` ; les cinq autres ne référencent aucun autre package `com.nexus`.
- Les quatre règles de sens d'ARCH-0076 gardent leur nom : la matrice les couvre, elles restent pour que les références de la documentation et des ADR tiennent.

### Arêtes autorisées nommément

- `context ─► index` : `ContextFragmentFactory` utilise `CodeSymbol`, type du modèle d'index. Le type ne bouge pas.
- `search.semantic.lucene ─► search.lucene` : `PersistentLuceneSemanticSearchIndex` utilise `PersistentLuceneReaderSupport`. Les deux packages sont des adaptateurs Lucene que seule `application` assemble ; le type ne bouge pas.
- `index.jdt ─► index.scan` et `index.minos ─► index.scan` : ces fournisseurs réutilisent `ProjectScanner`.

### Placements

- `ProjectIgnoreMatcher` et ses tests vivent dans `com.nexus.scan.rules`. Le package ne référence que `paths` et `security`, plus JGit ; `index.scan`, `context.source.instruction` et `context.source.skill` en dépendent. `com.nexus.context.source` et ses sous-packages ne référencent plus `com.nexus.index.scan`.
- `ProjectIndexLockManager`, `IndexingCapacityGate` et leurs tests vivent dans `com.nexus.index.lock`, référencé par `application` et `index.service` seulement. `IndexingCapacityExceededException` reste dans `com.nexus.index` : c'est une erreur publique que les adaptateurs REST associent à un statut HTTP.
- `ExternalTaskRunner` vit dans `com.nexus.index.service`, en visibilité package, à côté de son unique utilisateur `ExternalCodeIntelligenceRefresher`.
- `com.nexus.index` ne contient plus ni verrou de fichier, ni jauge de concurrence, ni exécuteur de tâches.

### Fixtures négatives et complétude

Pour chaque entrée de la table, le test génère une fixture de sources en répertoire temporaire : une classe du package qui importe un type d'un package que l'entrée n'autorise pas. La fixture échoue sur la règle de cette entrée et sur aucune autre. Un contrôle de complétude échoue en nommant toute entrée de la table qui n'a pas de fixture. Des fixtures écrites à la main couvrent en plus les scénarios `context ─► persistence.sqlite`, `exposure ─► search.lucene` pleinement qualifié sans import, package non classé, `search ─► cli` et `index.service ─► application`.

### Tableau tenu dans l'ADR

Le tableau ci-dessus est tenu à la main. Le test `CoreArchitectureTest` le lit dans ce fichier et échoue si une ligne diffère de la table de `CoreDependencyMatrix`. Une nouvelle arête se déclare donc deux fois, dans le test et dans l'ADR qui porte la matrice courante ; une modification de la matrice est un complément de cet ADR tant qu'elle ajoute une arête, un nouvel ADR qui le remplace quand elle change un principe.

### Hors décision

La matrice reste au niveau des packages : les cycles entre espaces de premier niveau (`index`, `search`, `ranking`), voulus, ne sont pas traités. Les règles d'import des adaptateurs Maven restent celles d'[ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md). La visibilité des autres types publics du cœur n'est pas réduite.

## Do's and Don'ts

### Do

- Déclarer toute nouvelle dépendance entre packages du cœur dans `CoreDependencyMatrix` et dans le tableau de cet ADR, dans le même changement.
- Ranger un nouveau package de production dans la matrice avant de le référencer.
- Garder `ProjectIgnoreMatcher` dans `com.nexus.scan.rules`, le verrou de projet et la jauge dans `com.nexus.index.lock`, `ExternalTaskRunner` en visibilité package dans `com.nexus.index.service`.
- Citer les chemins `index/lock`, `scan/rules` et `index/service/ExternalTaskRunner.java` dans les contrats, workflows et documents qui épinglent ces types.

### Don't

- Ne pas référencer un adaptateur technique (`persistence.sqlite`, `search.lucene`, `search.semantic.lucene`, `search.semantic.ollama`, `index.jdt`, `index.scip`, `index.minos`) hors de `application`, sauf l'exception nommée.
- Ne pas référencer `cli` depuis un autre package, ni `application` depuis un package autre que `cli`.
- Ne pas faire importer `com.nexus.index.scan` par `context.source` ni ses sous-packages.
- Ne pas remettre de verrou de fichier, de jauge de concurrence ni d'exécuteur de tâches dans `com.nexus.index`.
- Ne pas ajouter d'entrée à la matrice sans fixture négative, ni supprimer une fixture pour faire passer le contrôle de complétude.

## Consequences

### Positives

- Une dépendance descendante non voulue échoue au build local et en CI, avec la règle, la classe et le type fautifs.
- Les sources de contexte ne dépendent plus du package de scan ; le modèle d'index ne porte plus d'infrastructure ; l'exécuteur de tâches externes n'est plus une API publique.
- Chaque entrée de la matrice est prouvée par un cas qui échoue.

### Négatives

- La matrice fige des arêtes aujourd'hui fortuites : en retirer une plus tard est un changement de la table et de cet ADR.
- Une arête nouvelle exige deux éditions (test et ADR) ; un test d'égalité attrape l'oubli mais pas une arête superflue.
- Le parseur ne voit que les imports et les noms pleinement qualifiés (limite héritée d'ARCH-0076).

### Risques

| Risque | Impact | Mesure de maîtrise |
|---|---|---|
| Un chemin déplacé reste épinglé ailleurs (workflows, contrats, règle Archgate de BE-0083, « Mise en œuvre » d'ADR acceptés) | Moyen | `git grep` de l'ancien chemin, `bash .claude/scripts/contracts.sh`, `archgate check` ; chemins des ADR acceptés portés par la section « Mise en œuvre » ci-dessous |
| Le tableau de l'ADR dérive de la table du test | Moyen | Test d'égalité dans `CoreArchitectureTest` |
| Une fixture générée échoue pour une autre raison que sa règle | Faible | Le test exige exactement une violation, nommant la règle de l'entrée |

## Compliance and Enforcement

- `CoreArchitectureTest` (suite par défaut du module `core`) : règles `matrice-dependances:<package>` et `matrice-package-non-classe`, une fixture négative par entrée, contrôle de complétude des fixtures, test d'égalité entre cette ADR et `CoreDependencyMatrix`, absence d'entrée de matrice sans package de production.
- Tests de visibilité : `ExternalTaskRunner` n'est pas public ; `com.nexus.index` ne contient aucun type de verrou ni d'exécution.
- `archgate check` (nommage, index) et `bash .claude/scripts/contracts.sh` (chemins épinglés).
- Revue : toute modification de `CoreDependencyMatrix` est justifiée dans la PR et reportée dans le tableau de cet ADR.

## Conditions de réexamen

La décision est réévaluée si : le graphe des packages passe à un découpage en modules Maven ou à `module-info.java` ; une extraction rend un nom de package inadapté ; le tableau dépasse ce qu'une revue humaine peut relire (passage à une page générée) ; une règle doit porter sur le bytecode. Une modification substantielle donne lieu à un nouvel ADR qui remplace explicitement celui-ci.

## Mise en œuvre

Chemins courants des types déplacés, qui remplacent ceux cités par les ADR acceptés [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md) (« Mise en œuvre » : verrous), [SEC-0082](SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md) (verrou inter-processus), [BE-0083](BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md) (moteur d'ignore) et [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md), sans que ces ADR soient réécrits :

- `core/src/main/java/com/nexus/index/lock/ProjectIndexLockManager.java` (anciennement `index/ProjectIndexLockManager.java`) et `core/src/main/java/com/nexus/index/lock/IndexingCapacityGate.java` ;
- `core/src/main/java/com/nexus/scan/rules/ProjectIgnoreMatcher.java` (anciennement `index/scan/ProjectIgnoreMatcher.java`) ; la règle compagnon `BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.rules.ts` lit désormais ce chemin et `index/scan/` ;
- `core/src/main/java/com/nexus/index/service/ExternalTaskRunner.java` (anciennement `index/ExternalTaskRunner.java`) ;
- test d'architecture : `core/src/test/java/com/nexus/architecture/CoreArchitectureTest.java`, `CoreArchitectureRules.java`, `CoreDependencyMatrix.java`, `DependencyMatrixFixtures.java`.

Description technique : [architecture d'implémentation](../../developer/architecture-implementation.md).

## References

- [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) (décision complétée), [ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md), [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md), [SEC-0082](SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md), [BE-0083](BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md).
- Changement OpenSpec `openspec/changes/audit-1116-s5-frontieres-coeur-api-index/` ; spécification `core-package-boundaries`.
- Audit `docs/project/audits/2026-11-16/` (`architecture.md`, `findings.md`, `sprints.md`).
