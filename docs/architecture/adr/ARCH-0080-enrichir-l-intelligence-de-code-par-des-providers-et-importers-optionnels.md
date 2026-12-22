---
id: ARCH-0080
title: "Enrichir l'intelligence de code par des providers et importers optionnels : SCIP, JDT Language Server, MINOS"
domain: architecture
rules: true
files: ["core/src/main/java/com/nexus/index/*.java", "**/src/main/java/**", "core/src/main/java/**", "core/pom.xml", "**/src/*/java/**/*.java", "**/pom.xml"]
---

# Enrichir l'intelligence de code par des providers et importers optionnels : SCIP, JDT Language Server, MINOS

## Context

JavaParser analyse le Java dans NEXUS ([BE-0008](BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.md)) et les autres langages sont indexés lexicalement ([BE-0038](BE-0038-indexer-les-langages-additionnels-lexicalement-et-enrichir-la-structure-via-providers.md)). Cette base locale donne la structure d'un fichier, mais pas les références résolues, les implémentations, les hiérarchies ni le classpath Maven ou Gradle.

Des outils matures produisent ces faits, chacun avec ses contraintes :

- un `index.scip` est produit hors de NEXUS et peut être périmé ;
- Eclipse JDT Language Server (JDT LS) est un processus externe lourd ;
- MINOS, le moteur de Code Intelligence de l'écosystème, est compilé en Java 24 alors que NEXUS reste en Java 21.

### Critères de décision

1. NEXUS fonctionne pleinement sans aucun de ces outils ([ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md)). Ce critère prime.
2. Aucun format externe n'entre dans le modèle du cœur.
3. Chaque fait garde sa provenance et sa confiance.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([ARCH-0009](../../project/history/adr/ARCH-0009-rendre-intelligence-code-extensible-via-providers.md), [BE-0036](../../project/history/adr/BE-0036-importer-scip-comme-enrichissement-opportuniste.md), [BE-0037](../../project/history/adr/BE-0037-integrer-jdt-language-server-comme-provider-java-profond-optionnel.md), [ARCH-0044](../../project/history/adr/ARCH-0044-consommer-minos-via-un-contrat-json-local-versionne.md)) :

- **Étendre JavaParser à toute la sémantique** — réimplémente des outils existants et ne prépare pas d'autres langages.
- **SCIP comme modèle interne, ou à la place de JavaParser** — couple NEXUS à un standard et ne fonctionne pas sans index.
- **Lancer `scip-java` pendant `nexus index`** — build implicite et effets de bord.
- **JDT LS comme backend Java unique, ou lancé à chaque indexation** — dépendance lourde, coût permanent, propre à Java.
- **Tree-sitter comme fondation commune** — sémantique limitée et contraintes de bindings.
- **Dépendance Maven vers MINOS** — bytecode Java 24 et modèles couplés.
- **Serveur MINOS en MCP ou HTTP** — couche réseau inutile pour un transfert local.
- **Processus MINOS lancé par NEXUS** — oblige à orchestrer un runtime Java 24 et élargit la surface d'exécution.

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Deux ports, `CodeIntelligenceProvider` et `CodeIndexImporter`, enrichissent l'analyse embarquée par des implémentations optionnelles. C'est la seule option qui combine plusieurs sources sans en rendre une obligatoire.

**Ports et modèle**

- `LanguageAnalyzer` extrait la structure embarquée ; `CodeIntelligenceProvider` calcule à la demande ; `CodeIndexImporter` importe un index externe.
- Les ports et leur modèle (`CodeIntelligenceSnapshot`, `CodeSymbol`, `SymbolRelation`, `IndexedSymbol`, `IndexedRelation`) ne dépendent d'aucun format externe. Recherche, ranking et `ContextBuilder` ne connaissent que ce modèle, inchangé quand un langage ou un provider s'ajoute.
- JavaParser reste le socle ; un analyseur spécifique est admis lorsqu'il est plus adapté à un langage. SCIP, `scip-java`, JDT LS, Tree-sitter et MINOS sont optionnels. Un provider s'adopte durablement sur un gain mesuré : faits supplémentaires, `precision@K`, `recall@K`, coût d'indexation.

**Provenance et fusion**

- `CodeSymbol` et `SymbolRelation` portent `sourceProvider` ; la relation porte aussi une `confidence` entre 0 et 1. Par défaut : `javaparser` et 1,0. SQLite stocke ces données avec les symboles et les relations.
- Le rafraîchissement d'un provider remplace atomiquement ses anciennes données.
- Un symbole externe de mêmes fichier, type, nom et ligne de début qu'une définition existante, ou une relation identique à une relation connue, n'est pas dupliqué. Les autres sont ajoutés avec leur provenance.
- Aucun fait externe n'est rattaché à un fichier absent de `indexed_files`.

**SCIP : import opportuniste**

- `ScipCodeIndexImporter` importe `index.scip` s'il existe à la racine du projet. Sans lui, l'indexation continue ; s'il disparaît, les données `scip` sont purgées. NEXUS ne lance jamais `scip-java`.
- Le format reste dans `com.nexus.index.scip` ; hors de ce package, seule la composition référence l'importeur. Les bindings officiels peuvent remplacer le parseur sans changer le port.
- Les champs inconnus sont ignorés. Les lignes à base zéro passent à base un. Les plages typées priment sur le champ compact `range`. Un kind sans équivalent fiable n'est pas inventé.

**JDT LS : analyse profonde à la demande**

- Disponible si `NEXUS_JDTLS_HOME` désigne une distribution, il ne s'exécute qu'avec `nexus index <projet> [--rebuild] --deep-java`. Sans provider configuré, `--deep-java` échoue explicitement.
- Il tourne dans un processus Java distinct, en LSP sur `stdio`, et s'arrête après chaque analyse. Chaque projet a son workspace sous `NEXUS_HOME/jdtls-workspaces`. Aucun pool ni daemon sans mesure qui le justifie. Le cœur ne dépend ni d'Eclipse JDT ni de LSP.
- Il fournit symboles, références, implémentations et hiérarchies de types et d'appels, avec la provenance `jdtls` et une confiance de 1,0.
- Une indexation normale conserve ces données tant qu'aucun fichier Java ne change ; une modification ou une suppression Java les purge.
- Bornes : 250 symboles (`NEXUS_JDTLS_MAX_SYMBOLS`, plafond 10 000) et 120 secondes par échange (`NEXUS_JDTLS_TIMEOUT_SECONDS`, plafond 3 600). Une valeur absente ou vide prend le défaut ; une valeur non entière, nulle, négative ou au-dessus du plafond est rejetée. `NEXUS_JDTLS_JAVA` choisit le binaire Java.
- NEXUS refuse les `workspace/applyEdit` du serveur.

**MINOS : contrat JSON local**

- L'appelant enchaîne les deux processus ; NEXUS n'en lance aucun, ne cherche aucun JAR et n'a aucun type `com.minos`.

```text
MINOS (Java 24)  nexus-export --root <project>  ── JSON ──▶  NEXUS (Java 21)  minos-import <project> < stdin
```

- `minos-import` lit au plus 128 MiB, valide la version du contrat, le producteur et la racine, puis remplace les données `sourceProvider=minos`. `nexus index` ne le déclenche jamais.
- Seuls les faits `RESOLVED` représentables dans le modèle sont convertis ; les autres sont ignorés, jamais reclassés.
- Les chemins externes sont normalisés lexicalement et comparés à la liste des fichiers réellement présents sous la racine de confiance. Un chemin absolu, remontant ou absent de la liste est ignoré. Aucun chemin externe ne sert d'argument à une API d'entrée-sortie.

Périmètre : `com.nexus.index` et ses sous-packages `scip`, `jdt` et `minos`. Hors périmètre : contexte multi-projet, génération des index externes, rafraîchissement automatique des faits MINOS.

## Do's and Don'ts

### Do

- Faire passer toute intelligence de code externe par `CodeIntelligenceProvider` ou `CodeIndexImporter` et la convertir dans le modèle NEXUS, avec sa provenance et sa confiance.
- Remplacer atomiquement les données d'un provider à son rafraîchissement.
- Importer `index.scip` s'il existe, continuer sans lui et purger `scip` quand il disparaît.
- Lancer JDT LS par `--deep-java` seulement, dans un processus distinct, borné et arrêté après l'analyse, avec un workspace par projet.
- Purger les données JDT quand une indexation normale détecte un changement Java.
- Lire le payload MINOS sur `stdin`, borné à 128 MiB, et filtrer ses chemins par la liste des fichiers locaux.

### Don't

- Ne pas faire dépendre les ports, le modèle, la recherche ou le contexte d'un format externe.
- Ne rendre obligatoire ni SCIP, ni `scip-java`, ni JDT LS, ni Tree-sitter, ni MINOS.
- Ne pas lancer `scip-java` ni un processus MINOS, ni déclencher `minos-import` par `nexus index`.
- Ne pas dupliquer un fait externe déjà connu, ni le rattacher à un fichier absent de `indexed_files`.
- Ne pas accepter une borne JDT non entière, nulle, négative ou au-dessus du plafond.
- Ne pas appliquer de `workspace/applyEdit` ; ne pas ajouter de pool ni de daemon JDT sans mesure.
- Ne pas reclasser un kind non représentable ni utiliser un chemin externe dans une entrée-sortie.

## Consequences

### Positive

- NEXUS fonctionne à l'identique sans aucun outil externe.
- Plusieurs sources se combinent dans un modèle unique, à la provenance consultable.
- Le coût de chaque provider est borné et mesurable.

### Negative

- L'appelant régénère et réimporte lui-même `index.scip` et les faits MINOS.
- JDT LS s'installe à part, son workspace coûte cher à initialiser et son client JSON-RPC est à maintenir.
- La conversion des kinds est volontairement réduite.

### Risks

- Deux providers se contredisent : provenance, confiance et règles de fusion arbitrent.
- SCIP évolue : les champs inconnus sont ignorés et les deux formes de plages sont testées.
- Un document externe contient des chemins hostiles : liste locale, normalisation lexicale, aucune entrée-sortie induite.

### Réversibilité

Une implémentation se retire et ses données se purgent par provider ; l'abstraction multi-provider reste. Réexaminer la décision si la licence ou la maintenance d'un provider devient incompatible, si un autre est nettement meilleur, si un enrichissement dégrade la précision, si les bindings SCIP officiels ou un parseur streaming s'imposent, si la fraîcheur de `index.scip` doit être contrôlée, si un daemon JDT ou une bibliothèque LSP apporte un gain mesuré, si NEXUS atteint le niveau Java de MINOS, si un contrat standard remplace l'échange JSON ou si un besoin mesuré exige un rafraîchissement automatique.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.rules.ts` :
  - `code-intelligence-contracts-free-of-external-formats`, `scip-format-confined-to-scip-package`, `core-has-no-eclipse-jdt-or-lsp-dependency`, `no-minos-types-in-nexus` : aucun format externe hors de son package ;
  - `scip-import-launches-no-process`, `minos-import-launches-no-process` : aucun processus lancé ;
  - `jdt-cost-bounds-match-decision`, `jdt-workspace-edits-refused` : bornes et lecture seule.
- Tests de `core` (`core/src/test/java/com/nexus/index/` : `scip`, `jdt`, `minos`, `ProjectIndexingServiceTest`, `ProviderProvenanceCollisionTest`), lancés par `./mvnw -B clean install`.

### Manual Enforcement

- La revue vérifie qu'un nouveau provider passe par un port, reste optionnel et arrive avec une mesure de gain.
- `scripts/validate-minos-integration.ps1` rejoue l'import d'un vrai export MINOS.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 3, contexte et périmètre](../arc42/03-contexte-perimetre.md), [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : [intelligence de code](../../developer/code-intelligence.md), [JDT LS](../../developer/jdt-language-server.md), [MINOS](../../developer/minos-code-intelligence.md) ; décisions liées [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md), [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md).
- Remplace : [ARCH-0009](../../project/history/adr/ARCH-0009-rendre-intelligence-code-extensible-via-providers.md), [BE-0036](../../project/history/adr/BE-0036-importer-scip-comme-enrichissement-opportuniste.md), [BE-0037](../../project/history/adr/BE-0037-integrer-jdt-language-server-comme-provider-java-profond-optionnel.md), [ARCH-0044](../../project/history/adr/ARCH-0044-consommer-minos-via-un-contrat-json-local-versionne.md) · Remplacé par : —
