---
id: ARCH-0092
title: "Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée"
domain: architecture
rules: false
---

# Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée

## Context

[ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) garantit un graphe de packages acyclique et interdit quatre sens de dépendance. Ces règles laissent passer une dépendance descendante non voulue, comme `context` vers `persistence.sqlite`, tant qu'elle ne ferme pas de cycle. L'audit du 2026-11-16 a aussi relevé des dépendances réelles qu'aucune règle ne décrit, et trois types sans rapport avec le modèle dans `com.nexus.index` : un verrou de fichier, une jauge et un exécuteur de threads.

### Critères de décision

1. Toute dépendance non prévue échoue au build, même sans cycle. Ce critère prime.
2. Un package nouveau ne passe pas inaperçu.
3. La matrice se relit dans la décision et ne diverge pas du test.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque (changement `audit-1116-s5-frontieres-coeur-api-index`) :

- **Interdictions ajoutées une à une** — ne disent rien d'un package ou d'un sens oublié (analyse du 2026-12-22).
- **ArchUnit** — écarté par [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md).
- **`ProjectIgnoreMatcher` dans `com.nexus.paths`** — fait entrer JGit dans une fondation.
- **`context.source` autorisé à dépendre d'`index.scan`** — lie les sources de contexte au scanner pour un seul type (analyse du 2026-12-22).
- **Tableau dans une page générée, fixtures écrites à la main** — écartés au profit d'un tableau relu dans l'ADR et de fixtures dont la complétude est contrôlée.

## Decision

**Statut : acceptée (2026-12-17).** Responsable : propriétaire du dépôt.

Une table fermée donne, pour chaque package du cœur, les seuls packages `com.nexus` qu'il peut référencer, par import ou par nom qualifié. Un package absent de la table échoue. Seule une liste fermée couvre aussi les dépendances auxquelles personne n'a pensé.

### Matrice des sens

| Package (sans `com.nexus.`) | Packages qu'il peut référencer |
|---|---|
| `application` | tous les autres packages, sauf `cli` |
| `cli` | `application`, `config`, `context`, `exposure`, `index`, `project`, `ranking`, `search`, `security` |
| `config` | aucun |
| `context` | `context.model`, `context.source`, `context.source.git`, `context.source.skill`, `index`, `paths`, `project`, `ranking`, `search`, `search.candidate`, `security`, `security.redaction`, `token` |
| `context.model` | `search.candidate` |
| `context.source` | `context.model`, `paths`, `project`, `search.candidate`, `security` |
| `context.source.git` | `context.model`, `context.source`, `paths`, `project`, `search.candidate` |
| `context.source.instruction` | `context.source`, `paths`, `project`, `scan.rules`, `search.candidate`, `security` |
| `context.source.skill` | `context.model`, `context.source`, `paths`, `project`, `scan.rules`, `search.candidate`, `security`, `security.redaction`, `token` |
| `exposure` | `context`, `context.model`, `context.source`, `index`, `paths`, `project`, `ranking`, `search`, `security`, `security.redaction` |
| `index` | `paths`, `security`, `security.redaction` |
| `index.java` | `index`, `paths`, `security` |
| `index.jdt` | `config`, `index`, `index.scan`, `paths`, `security` |
| `index.lock` | `config`, `index`, `security` |
| `index.markdown` | `index` |
| `index.minos` | `index`, `index.scan`, `paths`, `security` |
| `index.scan` | `index`, `paths`, `scan.rules`, `security` |
| `index.scip` | `index`, `paths`, `security` |
| `index.service` | `index`, `index.lock`, `index.scan`, `project`, `search`, `security`, `security.redaction` |
| `paths` | aucun |
| `persistence` | aucun |
| `persistence.sqlite` | `config`, `index`, `persistence`, `project`, `security` |
| `project` | aucun |
| `ranking` | `search.candidate` |
| `ranking.graph` | `config`, `index`, `paths`, `project`, `search.candidate` |
| `scan.rules` | `paths`, `security` |
| `search` | `config`, `index`, `paths`, `project`, `ranking`, `search.candidate` |
| `search.candidate` | `index`, `project` |
| `search.lucene` | `config`, `index`, `paths`, `project`, `search`, `search.candidate`, `security`, `security.redaction` |
| `search.semantic` | `index`, `paths`, `project`, `search`, `search.candidate`, `security.redaction` |
| `search.semantic.lucene` | `config`, `index`, `search.lucene`, `search.semantic`, `security` |
| `search.semantic.ollama` | `search.semantic` |
| `security` | `config`, `paths`, `security.redaction` |
| `security.redaction` | `paths` |
| `token` | aucun |

- **Composition root** : `application` construit seule les adaptateurs techniques (`persistence.sqlite`, `search.lucene`, `search.semantic.lucene`, `search.semantic.ollama`, `index.jdt`, `index.scip`, `index.minos`), sauf les dépendances nommées ci-dessous. Seul `cli` référence `application` ; aucun package ne référence `cli`.
- **Fondations** : `config`, `paths`, `project`, `token` et `persistence` ne référencent aucun autre package ; `security` référence `config`, `paths` et `security.redaction` ; `security.redaction` ne référence que `paths`.
- **Dépendances nommées** : `context` vers `index` (`CodeSymbol`), `search.semantic.lucene` vers `search.lucene` (`PersistentLuceneReaderSupport`), `index.jdt` et `index.minos` vers `index.scan` (`ProjectScanner`).
- **Placements** : `ProjectIgnoreMatcher` dans `scan.rules` ; `ProjectIndexLockManager` et `IndexingCapacityGate` dans `index.lock` ; `ExternalTaskRunner`, de visibilité package, dans `index.service`. `index` ne porte ni verrou, ni jauge, ni exécuteur.
- **Preuve** : pour chaque entrée, le test génère une fixture qui importe un type non autorisé et doit échouer sur la règle de cette entrée. Il nomme toute entrée sans fixture. Il lit le tableau ci-dessus et échoue s'il diffère de `CoreDependencyMatrix`.

Périmètre : packages de production de `core`. Hors périmètre : cycles voulus entre espaces de premier niveau ; imports des adaptateurs Maven ([ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md)).

## Do's and Don'ts

### Do

- Déclarer toute nouvelle dépendance dans `CoreDependencyMatrix` et dans ce tableau, avec sa fixture négative.
- Ne référencer un adaptateur technique que depuis `application`, hors dépendances nommées.

### Don't

- Ne pas référencer `cli` depuis un autre package.
- Ne pas faire importer `index.scan` par `context.source`.
- Ne pas remettre de verrou, de jauge ou d'exécuteur dans `com.nexus.index`.

## Consequences

### Positive

- Une dépendance non voulue échoue au build avec la règle, la classe et le type fautifs.

### Negative

- La matrice fige des dépendances aujourd'hui fortuites.
- Une dépendance nouvelle demande deux éditions, dans le test et dans l'ADR.

### Risks

- Une dépendance autorisée devient superflue sans que l'égalité ADR-test le montre : la revue de la matrice la retire.
- Le parseur ne voit que les imports et les noms qualifiés.
- Un chemin déplacé reste cité ailleurs : `git grep`, `contracts.sh` et `archgate check` le détectent.

### Réversibilité

Retirer la matrice ne change aucun comportement du produit. La réexaminer lors d'un passage à des modules Maven ou à `module-info.java`, si un nom de package devient inadapté, si le tableau est trop long pour une revue humaine ou si une règle doit porter sur le bytecode.

## Compliance and Enforcement

### Automated Enforcement

- `CoreArchitectureTest` (`core/src/test/java/com/nexus/architecture/`) : `matrice-dependances:<package>`, `matrice-package-non-classe`, fixtures, complétude et égalité avec ce tableau ; lancé par `./mvnw test`.
- Aucune règle Archgate compagnon.

### Manual Enforcement

- La revue vérifie qu'une dépendance ajoutée est voulue et retire celles qui ne servent pas.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-12-18-audit-1116-s5-frontieres-coeur-api-index/`.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : audit `docs/project/audits/archive/2026-11-16/` (AUD-ARC-01, 02, 04 et 12) ; [architecture d'implémentation](../../developer/architecture-implementation.md).
- Complète : [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md).
- Remplace : — · Remplacé par : —
