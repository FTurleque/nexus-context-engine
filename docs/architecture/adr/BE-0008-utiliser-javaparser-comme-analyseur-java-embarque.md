---
id: BE-0008
title: "Utiliser JavaParser comme analyseur Java embarqué du MVP"
domain: backend
rules: true
files: ["core/src/main/java/**", "adapters/*/src/main/java/**"]
---

# Utiliser JavaParser comme analyseur Java embarqué du MVP

## Context

NEXUS identifie les fichiers et symboles pertinents d'un dépôt Java local. Il lui faut une structure fiable du code, avec les positions qui servent à construire des extraits, sans serveur de langage, processus natif ni chaîne de compilation.

### Critères de décision

Critères de l'époque (2026-07-19) ; la priorité donnée au premier relève de l'analyse du 2026-12-22 :

1. analyse locale toujours disponible, sans processus externe ;
2. AST réel, avec types, méthodes, imports et positions ;
3. coût d'intégration limité ;
4. analyseur remplaçable ou enrichissable.

### Alternatives

Étudiées à l'époque (2026-07-19) :

- **Expressions régulières** — fragiles face aux imbrications, annotations, generics et commentaires.
- **Eclipse JDT comme analyseur principal** — intelligence plus riche, mais intégration disproportionnée pour une première tranche.
- **Tree-sitter** — contraintes de bindings, sans la sémantique, alors qu'un seul langage est nécessaire.
- **SCIP comme seule source** — rend le fonctionnement de base dépendant d'un index externe.

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

JavaParser est l'implémentation embarquée par défaut de `LanguageAnalyzer` pour Java. Il donne un AST réel dans le même processus, sans outil à installer.

- Il extrait package, imports, classes, interfaces, records, enums, méthodes, signatures, positions et plages de lignes.
- Son résultat est converti aussitôt dans les modèles NEXUS (`CodeSymbol`, `SymbolRelation`). Aucun type JavaParser n'apparaît dans les contrats métier.
- Il n'est pas le moteur sémantique de NEXUS : références précises, usages, implémentations et hiérarchies viennent de `CodeIntelligenceProvider` distincts ([ARCH-0080](ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md)).

Périmètre : `com.nexus.index.java`. Hors périmètre : autres langages ([BE-0038](BE-0038-indexer-les-langages-additionnels-lexicalement-et-enrichir-la-structure-via-providers.md)) et résolution sémantique.

## Do's and Don'ts

### Do

- Utiliser JavaParser comme implémentation par défaut de `LanguageAnalyzer` pour Java.
- Convertir son résultat dans `CodeSymbol` et `SymbolRelation`.
- Confier la résolution sémantique à des `CodeIntelligenceProvider` distincts.

### Don't

- Ne pas faire dépendre un contrat métier de JavaParser.
- Ne pas désigner JavaParser comme moteur sémantique de NEXUS.

## Consequences

### Positive

- L'analyse structurelle est locale, rapide et déterministe.
- Les positions des symboles permettent des extraits ciblés.

### Negative

- JavaParser seul ne résout pas toutes les références d'un projet complexe.
- Le code généré ou les builds complexes peuvent être compris en partie.

### Risks

- Une extraction syntaxique est prise pour une résolution sémantique : `LanguageAnalyzer` et `CodeIntelligenceProvider` restent séparés.
- Un fichier non standard fait échouer l'analyse : enregistrer l'erreur du fichier et poursuivre l'indexation lorsque c'est possible.

### Réversibilité

Le contrat `LanguageAnalyzer` survit au remplacement de JavaParser, qui demande un nouvel adaptateur et une réindexation. Réexaminer la décision si les corpus montrent un taux d'échec significatif, si un autre analyseur apporte un gain net à coût comparable ou si une stratégie multi-langage commune s'impose.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.rules.ts` / `javaparser-confined-to-java-analyzer` : aucune référence à `com.github.javaparser` hors de `com.nexus.index.java`, et `JavaParserLanguageAnalyzer` implémente `LanguageAnalyzer`.
- `JavaParserLanguageAnalyzerTest`, `JavaParserSymbolRangeValidationTest` (`core/src/test/java/com/nexus/index/java/`), lancés par `mvnw verify`.

### Manual Enforcement

- La revue vérifie que les besoins sémantiques avancés n'entrent pas dans `LanguageAnalyzer`.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : décision liée [GEN-0002](GEN-0002-compiler-le-coeur-en-java-21.md).
- Remplace : — · Remplacé par : —
