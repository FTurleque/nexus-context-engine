---
id: BE-0096
title: "Indexer tout fichier texte, reconnu par son contenu"
domain: backend
rules: true
files: ["core/src/main/java/com/nexus/index/SourceLanguage.java", "core/src/main/java/com/nexus/index/scan/ProjectScanner.java", "core/src/main/java/com/nexus/index/scan/ProjectScanVisitor.java"]
---

# Indexer tout fichier texte, reconnu par son contenu

## Context

NEXUS indexe sept langages reconnus par leur extension. Le reste d'un dépôt est invisible à la recherche et au contexte : fichiers de build, workflows, scripts, configuration et tout langage hors liste. Dans le dépôt NEXUS, 97 fichiers `.yml`, 45 `.ps1`, 18 `.sh`, 12 `.xml` et 7 `.json` suivis par Git sont dans ce cas (relevé du 2026-12-25), alors qu'`AGENTS.md` renvoie à `scripts/` et à `.github/workflows/`.

Alternatives, analyse du 2026-12-25 :

- **Allonger la liste d'extensions** — laisse toujours un langage dehors et se gouverne à chaque demande.
- **Détecter le type par `Files.probeContentType` ou une bibliothèque** — le premier dépend de la plateforme, la seconde ajoute une dépendance et une devinette d'encodage.

## Decision

**Statut : acceptée (2026-12-25).** Responsable : propriétaire du dépôt.

NEXUS indexe tout fichier régulier non exclu dont le contenu est du texte, quelle que soit son extension. Ce choix rend tout le dépôt cherchable par une règle fixe, sans liste à gouverner.

- **Texte ou binaire.** Marque UTF-16 en tête : texte UTF-16. Sinon, un octet nul : binaire, écarté et compté dans un diagnostic agrégé. Sinon UTF-8 strict. Sinon ISO-8859-1, compté aussi. `ProjectTextDecoder` porte seul cette règle, à l'indexation et à la lecture du contexte.
- **Langage.** `SourceLanguage` le déduit du nom exact, de l'extension, puis de l'interpréteur de première ligne. À défaut, le langage est `text`. Aucun fichier texte n'est écarté faute de langage.
- **Barrières.** Règles d'ignore, noms et suffixes sensibles, liens symboliques, taille et budgets s'appliquent avant toute lecture du contenu. La liste sensible de `ProjectIgnoreMatcher` et la redaction protègent seules les secrets : un format sensible connu s'ajoute à l'une ou à l'autre.
- **Structure.** Symboles et relations restent optionnels. Ils viennent d'un `LanguageAnalyzer`, d'un `CodeIndexImporter` ou d'un `CodeIntelligenceProvider`, avec leur provenance ([ARCH-0080](ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md)). Sans analyseur, le résultat est un `AnalysisResult` vide et l'indexation lexicale continue.
- **Tests.** `FileCategory.TEST` est une heuristique de nom : répertoires `src/test`, `src/it`, `test`, `tests`, `__tests__` ; suffixes `*Test`, `*Tests`, `*IT` en Java et Kotlin ; `test_*.py` et `*_test.py` ; `*.test.*` et `*.spec.*` en JavaScript et TypeScript.

Périmètre : `SourceLanguage`, scan, décodage et indexation. Hors périmètre : analyse Java ([BE-0008](BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.md)), extraction de texte d'un format binaire.

## Do's and Don'ts

### Do

- Décider « texte ou binaire » et l'encodage dans `ProjectTextDecoder` seul.
- Rendre `text` quand aucun langage nommé ne convient.
- Évaluer les exclusions et les bornes avant de lire le contenu.
- Ajouter symboles et relations par les ports existants, avec leur provenance.

### Don't

- Ne pas filtrer un fichier par son extension dans `ProjectScanner`.
- Ne pas exiger de `LanguageAnalyzer` pour indexer un fichier, ni produire de symbole approximatif.
- Ne pas deviner un encodage par statistique.
- Ne pas ajouter d'adaptateur Tree-sitter sans mesures qui le justifient.
- Ne pas ajouter de branche par langage dans `ContextBuilder` ou le ranking.

## Consequences

### Positive

- Scripts, workflows, configuration et langages non nommés sont cherchables et servis en contexte.
- Un projet déjà indexé se complète à l'indexation incrémentale suivante.

### Negative

- Index plus gros et indexation plus longue ; un gros dépôt atteint plus tôt ses bornes de scan.
- L'extension ne fait plus barrière : un fichier sensible inconnu de la liste et de la redaction est indexé.

### Risks

- Un binaire sans octet nul est lu en ISO-8859-1 : borné par la taille maximale et compté au diagnostic.
- Retour arrière : une version antérieure demande `index --rebuild` pour retirer les fichiers ajoutés. Réexaminer la décision si le bruit dégrade le corpus de référence.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.rules.ts` / `scanner-does-not-filter-by-extension` : `ProjectScanner` classe par `ProjectTextDecoder` ; ni lui ni `ProjectScanVisitor` n'écartent un fichier sur le résultat de `SourceLanguage`, qui déclare le langage `text`.
- `SourceLanguageTest`, `ProjectScannerTest` et `MultiLanguageIndexingIntegrationTest` (`core/src/test/java/com/nexus/index/`), lancés par `mvnw clean install`.

### Manual Enforcement

- La revue vérifie l'absence de branche par langage dans `ContextBuilder` et le ranking, et toute modification de la liste sensible.

## References

- Changement OpenSpec : `indexation-universelle-des-fichiers-texte`.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : aucune.
- Remplace : [BE-0038](../../project/history/adr/BE-0038-indexer-les-langages-additionnels-lexicalement-et-enrichir-la-structure-via-providers.md) · Remplacé par : —
