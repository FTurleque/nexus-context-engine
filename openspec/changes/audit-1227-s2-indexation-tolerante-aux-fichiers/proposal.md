# Proposition

## Why

Un seul fichier suffit à rendre un projet indisponible. Un `.java` en cours d'édition, un fichier verrouillé ou un répertoire de données d'un autre compte fait échouer l'indexation : le projet passe en `FAILED`, et la recherche comme le contexte sont refusés. Le message affiché, `[INTERNAL_PATH]`, ne nomme pas le fichier. Pour un répertoire illisible, `.gitignore` n'y change rien.

BE-0008 demande déjà l'inverse : « enregistrer l'erreur du fichier et poursuivre l'indexation lorsque c'est possible ».

Faits relus au HEAD `f9262740`. Les comportements du JDK et de JavaParser ont été rejoués par sonde hors dépôt, sous Windows, le 27/12/2026.

| Constat | Vérifié | Traitement |
|---|---|---|
| AUD-QUA-07 (faible) | Confirmé, un chiffre à corriger ci-dessous | `ProjectScanner.scanWithDiagnostics` découpée ; la baseline enregistre chaque longueur (groupe 1) |
| AUD-ARC-07 (faible) | Confirmé : 14 points d'émission | Diagnostics typés avec un code, rendus en texte à la sortie (groupe 2) |
| AUD-QUA-02 (élevée) | Confirmé | Fichier ou répertoire illisible écarté seul (groupe 3) |
| AUD-QUA-01 (élevée) | Confirmé, un cas de plus ci-dessous | Fichier refusé par l'analyseur gardé sans symboles (groupe 4) |
| AUD-QUA-04 (faible) | Confirmé | Une seule règle « fichier modifié » (groupe 5) |

## What Changes

- [Existant vérifié] `JavaParserLanguageAnalyzer` signale un refus par une `IOException` (`core/src/main/java/com/nexus/index/java/JavaParserLanguageAnalyzer.java:66-70`, `:125-127`), qui remonte jusqu'à `markFailed` (`core/src/main/java/com/nexus/index/service/ProjectIndexingService.java:257-259`).
- [Existant vérifié] Le visiteur de `ProjectScanner` n'a pas de `visitFileFailed`, et la lecture du contenu n'est pas protégée (`core/src/main/java/com/nexus/index/scan/ProjectScanner.java:133`, `:195`).
- [Exigence] Un fichier refusé par son analyseur reste cherchable par son contenu, sans symboles, avec un diagnostic qui le nomme.
- [Exigence] Une entrée illisible est écartée seule, comptée et nommée. Si elle est ignorée par les règles d'exclusion, rien n'est signalé.
- [Exigence] Un fichier déjà indexé et devenu illisible est retiré de l'index, et un diagnostic le dit.
- [Exigence] Un dépassement de budget, une erreur de lecture du disque et une racine illisible restent des échecs du projet.
- [Exigence] Chaque diagnostic d'indexation porte un code stable. Les clés et les types du JSON ne changent pas.
- [Exigence] La fraîcheur compte aussi un fichier dont seul le langage ou la catégorie change.
- [Écart] `docs/developer/current-limitations.md:18` décrit un refus par fichier ; aujourd'hui, tout le projet échoue. Le texte devient vrai avec ce changement.
- [Écart] L'audit demande `MAX_BASELINE_SIZE = 4`. Une fois `scanWithDiagnostics` découpée, il reste trois entrées : la valeur devient 3.
- [Écart] L'audit ne cite que la syntaxe et les bornes. Une expression très imbriquée fait aussi échouer JavaParser, par `StackOverflowError` (sonde : 1 000 parenthèses). `indexLocked` ne capte pas cette erreur, et le projet reste `INDEXING`. Elle est traitée comme un refus d'analyse.
- [Écart] `docs/developer/architecture-implementation.md` annonce cinq entrées de baseline ; le fichier en contient quatre.

## Type de changement

fonctionnel, architecture (contrat interne des diagnostics) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Partie « Projets et indexation » : scan, publication, fraîcheur, rapport.
- Partie « Sécurité et sortie publique » : rendu des diagnostics. CLI, REST et MCP reçoivent le même résultat.
- Garde-fou de longueur des méthodes.

**Hors périmètre :**
- Lire une version de Java postérieure à 21 ou récupérer un AST partiel : le refus de l'analyseur reste voulu.
- Un fichier modifié ou supprimé pendant l'indexation : refus actuel inchangé.
- Le découpage des trois autres méthodes longues, et le classement TEST (`audit-1227-s6-classement-et-couts-de-requete`).
- Les textes de diagnostic du contexte (skills, instructions), sauf le mot anglais « milliseconds » cité par AUD-ARC-07.

**Dépendances :**
- Après `audit-1227-s1-marge-corpus-et-java-livre` (AUD-TST-04).
- À coordonner avec `audit-1227-s2-semantique-incrementale-et-explications`, qui modifie aussi `ProjectIndexingService` et `SemanticIndexingService` : le second intégré se rebase sur le premier.
- Avant `audit-1227-s3-qualite-recherche-et-couverture`, `audit-1227-s5-frontieres-et-contrats-types`, `audit-1227-s6-classement-et-couts-de-requete` et `version-0-4-0`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities
- `project-indexing-pipeline` : quatre exigences ajoutées (refus d'analyse, entrée illisible, fichier devenu illisible, échecs du projet).
- `project-indexing-exclusions` : une exigence ajoutée (entrée ignorée et illisible).
- `public-output-projection` : une exigence ajoutée (code stable des diagnostics d'indexation).
- `project-lifecycle-operations` : « La fraîcheur d'un index se vérifie à la demande sans écriture » compare aussi langage et catégorie, et fixe le cas d'un fichier illisible.
- `core-package-boundaries` : « Les méthodes du cœur restent sous 80 lignes hors baseline décroissante » compare aussi les longueurs.

`universal-text-indexing` n'est pas modifiée : ses exigences portent sur les fichiers lisibles et restent vraies, y compris le texte `fichiers sensibles non indexés : 2`.

## Impact

- Code : `com.nexus.index`, `com.nexus.index.scan`, `com.nexus.index.service`, `com.nexus.index.java`, `com.nexus.search.semantic`, `com.nexus.exposure`, et un message de `com.nexus.context`. Aucune dépendance nouvelle entre packages.
- Contrat interne : `ProjectScanResult`, `IndexingReport` et `SemanticIndexing.Session` portent des diagnostics typés.
- Sortie publique : `diagnostics` reste une liste de textes. Les trois textes déjà codés ne changent pas. Les autres gagnent un code en tête ; ceux des fichiers écartés changent aussi de tournure. Un client qui compare le texte entier doit s'adapter : à écrire dans les notes de version.
- Tests qui figent les textes : `ProjectScannerTest`, `ProjectScannerFileSizeTest`, `ProjectIndexingServiceTest`, `PublicOutputProjectionTest`.
- Projets en `FAILED` : la prochaine indexation les reconstruit, sans migration.
- Aucun ADR : ce changement applique BE-0008 et BE-0096 et respecte ARCH-0085 (clés stables, projection unique).

## Questions ouvertes

Aucune.
