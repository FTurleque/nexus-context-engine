---
id: BE-0038
title: "Indexer les langages additionnels lexicalement et enrichir la structure via des providers"
domain: backend
rules: true
files: ["core/src/main/java/com/nexus/index/SourceLanguage.java"]
---

# Indexer les langages additionnels lexicalement et enrichir la structure via des providers

> **Archivé le 2026-12-25** : remplacé par [BE-0096](../../../architecture/adr/BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.md) (indexation de tout fichier texte, reconnu par son contenu). Ce document est conservé pour l'historique ; il n'est plus lu par Archgate.

## Context

Le pipeline d'indexation est générique : `ProjectScanner` découvre les fichiers, SQLite les conserve, Lucene sert la recherche lexicale. Étendre NEXUS à d'autres langages que Java et Markdown recouvre deux besoins de coût très différent : rendre un fichier recherchable et utilisable dans un contexte, ou en extraire des symboles et relations précis. Exiger un parser par langage bloquerait le premier besoin.

### Critères de décision

Critères de l'époque (2026-07-20) ; la priorité donnée au premier relève de l'analyse du 2026-12-22 :

1. cœur local, hors ligne, sans parser externe obligatoire ;
2. aucun faux symbole tiré d'expressions régulières fragiles ;
3. enrichissement structurel ultérieur sans changer `ContextBuilder` ni le ranking ;
4. coût d'installation et d'indexation proportionné au besoin.

### Alternatives

Étudiées à l'époque (2026-07-20) :

- **Un parser structurel embarqué par langage** — symboles dès la première indexation, mais dépendances multipliées et délai avant qu'un langage soit simplement recherchable.
- **Tree-sitter obligatoire** — modèle commun et large couverture, mais dépendance potentiellement native, imposée même quand le lexical suffit, sans sémantique inter-fichiers.

## Decision

**Statut : remplacée (2026-12-25), acceptée le 2026-07-20.** Responsable : propriétaire du dépôt.

NEXUS indexe lexicalement tout langage reconnu et laisse l'analyse structurelle optionnelle. Ce choix rend un langage recherchable sans dépendance nouvelle ni symbole approximatif.

**Niveau 1, lexical natif.** `SourceLanguage` centralise les extensions reconnues :

| Langage | Extensions |
|---|---|
| Kotlin | `.kt`, `.kts` |
| TypeScript | `.ts`, `.tsx` |
| JavaScript | `.js`, `.jsx`, `.mjs`, `.cjs` |
| Python | `.py` |
| SQL | `.sql` |

Java et Markdown restent reconnus. Un fichier d'extension non reconnue est ignoré. Un fichier reconnu est persisté dans SQLite, indexé dans Lucene s'il appartient à une catégorie de recherche générique, et son langage est ajouté aux métadonnées du projet. Sans `LanguageAnalyzer` compatible, l'analyse rend un `AnalysisResult` vide et l'indexation lexicale continue.

**Niveau 2, structure optionnelle.** Symboles et relations viennent d'un `LanguageAnalyzer` spécialisé, d'un `CodeIndexImporter` (notamment SCIP), d'un `CodeIntelligenceProvider` ou d'un futur adaptateur Tree-sitter justifié par des mesures. Tous utilisent `CodeSymbol` et `SymbolRelation` et gardent leur provenance ([ARCH-0080](../../../architecture/adr/ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md)).

**Tests.** `FileCategory.TEST` est une heuristique de nom : répertoires `src/test`, `src/it`, `test`, `tests`, `__tests__` ; suffixes `*Test`, `*Tests`, `*IT` en Java et Kotlin ; `test_*.py` et `*_test.py` ; `*.test.*` et `*.spec.*` en JavaScript et TypeScript.

Périmètre : `SourceLanguage`, scan et indexation. Hors périmètre : analyse Java ([BE-0008](../../../architecture/adr/BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.md)).

## Do's and Don'ts

### Do

- Centraliser les extensions reconnues dans `SourceLanguage`.
- Persister tout fichier reconnu, l'indexer dans Lucene s'il appartient à une catégorie de recherche générique et ajouter son langage au projet.
- Rendre un `AnalysisResult` vide et poursuivre quand aucun `LanguageAnalyzer` ne convient.
- Ajouter symboles et relations par les ports existants, avec leur provenance.
- Classer les tests selon les répertoires et suffixes listés.

### Don't

- Ne pas exiger de `LanguageAnalyzer` pour indexer un fichier.
- Ne pas ajouter d'adaptateur Tree-sitter sans mesures qui le justifient.
- Ne pas faire de `FileCategory.TEST` une analyse syntaxique.
- Ne pas ajouter de branche par langage dans `ContextBuilder` ou le ranking.

## Consequences

### Positive

- Un nouveau langage est recherchable et utilisable en contexte sans runtime externe.
- Un analyseur structurel s'ajoute sans changer les consommateurs.
- SCIP enrichit tous les langages, pas seulement Java.

### Negative

- Sans index externe, ces langages n'alimentent ni la recherche de symboles ni le graphe.
- Leur qualité dépend surtout de Lucene.
- La liste des extensions est à gouverner.

### Risks

- La recherche lexicale est insuffisante sur un corpus réel : enrichir ce langage par un port, sans l'imposer aux autres.

### Réversibilité

Le niveau lexical reste valable si un analyseur structurel s'ajoute. Réexaminer la décision si le lexical ne suffit pas sur un corpus réel, si un parser commun apporte un gain supérieur à son coût, si un binding Tree-sitter stable se justifie pour plusieurs langages ou si la majorité des projets exige une navigation symbolique sans index SCIP.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0038-indexer-les-langages-additionnels-lexicalement-et-enrichir-la-structure-via-providers.rules.ts` / `source-language-declares-decided-extensions` : chaque langage et chaque extension de la décision est déclaré.
- `MultiLanguageIndexingIntegrationTest`, `SourceLanguageTest`, `ProjectScannerTest` (`core/src/test/java/com/nexus/index/`), lancés par `mvnw clean install`.

### Manual Enforcement

- La revue vérifie l'absence de branche par langage dans `ContextBuilder` et le ranking.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 5, vue des blocs](../../../architecture/arc42/05-vue-blocs.md).
- Étude ou PR : aucune.
- Remplace : — · Remplacé par : [BE-0096](../../../architecture/adr/BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.md)
