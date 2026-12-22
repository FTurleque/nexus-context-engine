---
id: ARCH-0076
title: "Garder un cœur Java sans framework, aux packages acycliques vérifiés par un test d'architecture, et n'extraire un module Maven que sur besoin réel"
domain: architecture
rules: true
---

# Garder un cœur Java sans framework, aux packages acycliques vérifiés par un test d'architecture, et n'extraire un module Maven que sur besoin réel

## Context

NEXUS s'utilise en CLI, en API REST, en serveur MCP, en bibliothèque ou depuis un orchestrateur. Un framework applicatif apporte injection, configuration et observabilité, mais ferait dépendre les contrats métier d'un runtime inutile à la plupart de ces usages.

Un module Maven unique ne sépare pas ses packages à la compilation. Sans contrôle automatique, les frontières (Lucene, SQLite, sens des dépendances) reposent sur la revue. L'audit du 2026-10-17 a mesuré un bloc de packages mutuellement dépendants (`context`, `index`, `ranking`, `search` et leurs sous-packages), dû à des types de modèle rangés avec leur orchestration et à un port qui construisait son propre adaptateur Ollama.

### Critères de décision

1. Les contrats métier ne dépendent d'aucun runtime. Ce critère prime.
2. Une dérive de frontière échoue au build, sans dépendre de la revue.
3. La structure Maven reste la plus simple qui réponde aux besoins réels.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([ARCH-0003](../../project/history/adr/ARCH-0003-conserver-un-coeur-java-sans-framework-applicatif.md), [ARCH-0004](../../project/history/adr/ARCH-0004-demarrer-avec-un-seul-module-maven.md), [ARCH-0059](../../project/history/adr/ARCH-0059-verifier-les-frontieres-du-coeur-par-un-test-d-architecture.md), [ARCH-0063](../../project/history/adr/ARCH-0063-casser-les-cycles-de-packages-du-coeur-par-des-packages-de-modele-feuilles.md)) :

- **Quarkus ou un autre framework dans tout le projet** — couple le moteur à un runtime et place ses annotations dans le domaine.
- **Aucun framework, API comprise** — réimplémente HTTP et l'observabilité.
- **Tous les modules Maven envisagés, ou un ensemble de modules principaux, dès le départ** — fige des frontières avant d'en connaître les critères.
- **ArchUnit** — ajoute une dépendance de test et son graphe transitif.
- **Modules Maven ou `module-info.java` dans le cœur** — impossibles tant que des cycles existent.
- **Inversion des cycles par déplacement de types** — le cycle change de sens sans disparaître.

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Le cœur est du Java simple, dans un seul module Maven aux packages acycliques, et un test JUnit sur les sources vérifie ses frontières. Les frameworks vivent dans les adaptateurs. Ce choix garde le moteur embarquable et rend toute dérive visible au build, sans dépendance nouvelle.

**Cœur sans framework**

- Le domaine et les services dépendent de contrats Java propres à NEXUS.
- Le module `core` ne déclare et n'importe ni Quarkus, ni CDI/Jakarta, ni Spring, ni Micronaut, ni Guice. Un adaptateur peut employer un framework ([ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md)), sans que ses annotations, ses types ou ses DTO entrent dans les contrats du cœur.
- Un port n'est introduit que pour un besoin réel.

**Modules Maven**

- `core` est un module unique, organisé en packages par responsabilité.
- Un module n'est extrait que si au moins un critère est réuni : runtime distinct, packaging distinct, dépendance lourde ou native à isoler, cycle de livraison indépendant, dépendance indésirable à empêcher structurellement, gain mesurable pour le build ou l'intégration. Une contrainte documentée ou un nouvel ADR motive toute création.

**Frontières vérifiées**

`CoreArchitectureTest` fait partie de la suite par défaut de `core`. Chaque échec cite la règle, la classe et le nom importé :

- `core-sans-framework` : aucun type `io.quarkus`, `jakarta`, `javax.ws`, `org.springframework` ni `io.modelcontextprotocol` ;
- `lucene-confine` : `org.apache.lucene` seulement dans `com.nexus.search.lucene` et `com.nexus.search.semantic.lucene` ;
- `sqlite-confine` : `org.sqlite` et `java.sql` seulement dans `com.nexus.persistence.sqlite`, plus une liste fermée de couples classe et nom importé, versionnée dans le test ;
- `project-feuille` : `com.nexus.project` n'importe aucun autre package `com.nexus` ;
- `cycles-baseline` : le graphe des packages est acyclique ; la baseline est vide et le reste ;
- `index-sans-search`, `context-source-sans-context`, `ranking-sans-search`, `search-semantic-sans-ollama` : sens interdits.

Imports et noms pleinement qualifiés comptent ; commentaires, chaînes et blocs de texte sont ignorés. Chaque règle a un cas négatif sur une fixture temporaire.

**Organisation des packages**

- Un type partagé entre orchestration, ranking, sources ou stockage vit dans un package de modèle feuille, comme `search.candidate` ou `context.model`. `index.service` porte l'orchestration de l'indexation ; `index` garde le modèle et les ports.
- `application` est la composition root, seule à construire les adaptateurs : `NexusApplicationFactory` construit Ollama, Lucene et SQLite.
- Une capacité désactivée est une implémentation sans effet de son port, comme `NoopSemanticIndexing`.
- La matrice complète des sens autorisés est celle d'[ARCH-0092](ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md).

Périmètre : module `core` et création de modules Maven. Hors périmètre : règles de score, formats SQLite et Lucene, champs publics, visibilité des types, imports des adaptateurs ([ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md)).

## Do's and Don'ts

### Do

- Faire dépendre le domaine et les services de contrats Java NEXUS ; réserver les frameworks aux adaptateurs.
- Motiver toute extraction de module par l'un des critères listés, documenté, ou par un ADR.
- Ranger un type partagé dans un package de modèle feuille.
- Construire les adaptateurs dans `NexusApplicationFactory` et faire dépendre l'orchestration d'un port.
- Représenter une capacité désactivée par une implémentation sans effet, pas par `null`.
- Ajouter une règle de frontière dans `CoreArchitectureRules`, avec un nom stable et un cas négatif.
- Limiter une exception à `sqlite-confine` à un couple classe et nom importé exact, justifié dans la PR.

### Don't

- Ne pas déclarer ni importer Quarkus, CDI/Jakarta, Spring, Micronaut ou Guice dans `core`.
- Ne pas faire entrer de DTO REST dans une signature métier.
- Ne pas créer de module Maven sans contrainte documentée ou ADR.
- Ne pas ajouter d'arête à la baseline de cycles.
- Ne pas importer `search` depuis `index`, `context` depuis `context.source`, `search` depuis `ranking`, ni `search.semantic.ollama` depuis `search.semantic`.
- Ne pas déplacer un type de modèle vers le package qui l'orchestre.
- Ne pas élargir une exception à un package ou à un préfixe.
- Ne pas désactiver ni filtrer `CoreArchitectureTest` hors de la suite par défaut.

## Consequences

### Positive

- Le moteur s'embarque comme bibliothèque et se teste sans conteneur.
- Une dérive de frontière ou un cycle échoue au build local et en CI, avec l'import fautif.
- Un graphe acyclique laisse possible une extraction ultérieure en modules.

### Negative

- Le câblage du cœur est explicite.
- Maven ne protège pas les frontières internes : le test et la revue les portent.
- Le parseur ne voit ni la réflexion ni un nom `com.nexus.x.Type` employé sans import.

### Risks

- `core` devient un monolithe sans structure : packages par capacité et règles de sens.
- Le parseur manque une forme de référence : il a ses propres tests (import statique, joker, nom qualifié, commentaire, chaîne, bloc de texte).

### Réversibilité

Introduire un framework dans le cœur se propage aux contrats et se défait difficilement ; extraire un module reste possible à tout moment. Réexaminer la décision si le cœur ne vise qu'un runtime, si le câblage coûte plus qu'il n'apporte, si une fonction fondamentale exige un framework partagé, si un provider exige un runtime spécifique, si les temps de build ou les conflits de dépendances deviennent significatifs, si le cœur est découpé en modules ou si une règle doit porter sur le bytecode.

## Compliance and Enforcement

### Automated Enforcement

- `core/src/test/java/com/nexus/architecture/CoreArchitectureTest.java` : règles ci-dessus et baseline vide ; lancé par `./mvnw test` dans `core`, sous Windows et Linux.
- Règle Archgate `ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.rules.ts` : `core-imports-no-application-framework` (sources) et `core-pom-declares-no-application-framework` (`core/pom.xml`).
- Tests unitaires de `core`, sans conteneur applicatif.

### Manual Enforcement

- La PR justifie toute modification de `package-cycles.txt` ou de `SQLITE_EXCEPTIONS` et cite le critère d'extraction d'un nouveau module.

### Écarts constatés

- Constat du 2026-10-29, vérifié le 2026-12-22 : le `pom.xml` racine est un réacteur de quatre modules (`core` et trois adaptateurs). Aucun ADR ne décide ce parent commun ; [ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md) ne décide que les adaptateurs.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-10-31-sprint-03-filets-de-test-et-traces/`, `openspec/changes/archive/2026-11-07-sprint-07-casser-le-bloc-cyclique-du-coeur/` ; spécification `openspec/specs/core-package-boundaries/spec.md`.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : [architecture d'implémentation](../../developer/architecture-implementation.md), « Frontières vérifiées du cœur » ; décisions liées [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md), [ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md) (règle `getenv-composition-root` du même test), [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md), [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md).
- Complété par : [ARCH-0092](ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md) (matrice complète).
- Remplace : [ARCH-0003](../../project/history/adr/ARCH-0003-conserver-un-coeur-java-sans-framework-applicatif.md), [ARCH-0004](../../project/history/adr/ARCH-0004-demarrer-avec-un-seul-module-maven.md), [ARCH-0059](../../project/history/adr/ARCH-0059-verifier-les-frontieres-du-coeur-par-un-test-d-architecture.md), [ARCH-0063](../../project/history/adr/ARCH-0063-casser-les-cycles-de-packages-du-coeur-par-des-packages-de-modele-feuilles.md) · Remplacé par : —
