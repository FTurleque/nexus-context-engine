# Proposition

## Why

La qualité de la recherche de NEXUS n'est gardée que par un corpus de démonstration. Les changes `fenetres-de-contexte-par-pertinence`, `analyse-lexicale-multilingue`, `indexation-universelle-des-fichiers-texte`, `structure-multi-langage`, `decoupage-semantique-par-segments` et `graphe-de-relations-etendu` modifient tous le classement ou le contenu servi : sans mesure de référence sur un dépôt réel, aucun d'eux ne peut prouver un gain ni exclure une régression.

Ce change est le préalable des six autres. Les faits ci-dessous sont relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] `GoldenSearchCorpusTest` charge `core/src/test/resources/corpus/search-golden-queries.tsv`, 12 requêtes (13 lignes dont l'en-tête), et exige au moins 10 requêtes (`core/src/test/java/com/nexus/search/GoldenSearchCorpusTest.java:41`, `:72`).
- [Existant vérifié] Ces requêtes portent sur un projet de démonstration écrit par le test lui-même (`GoldenSearchCorpusTest.java:49`), composé de fichiers Java et d'un fichier Markdown sous `src/main/java/demo/` et `docs/` ; toutes les requêtes sont en anglais.
- [Existant vérifié] Les planchers sont globaux : précision moyenne à 3 de 0,30, rappel à 3 de 0,90, MRR de 0,80, nDCG à 3 de 0,80 (`GoldenSearchCorpusTest.java:96-99`). Aucun plancher par famille de requêtes.
- [Existant vérifié] Les métriques sont calculées par `core/src/test/java/com/nexus/search/evaluation/SearchQualityMetrics.java`, déjà testé par `SearchQualityMetricsTest`.
- [Existant vérifié] Les poids du classement sont des constantes sans mesure associée sur un dépôt réel (`core/src/main/java/com/nexus/ranking/DeterministicContextRanker.java:20-24`) ; la documentation les nomme « poids historiques » (`docs/developer/search-ranking.md:100`).
- [Exigence] Un corpus de référence porte sur le dépôt NEXUS lui-même, au HEAD testé : chaque requête déclare sa famille et ses chemins pertinents.
- [Exigence] Une requête dont un chemin pertinent n'existe plus fait échouer la mesure en nommant la requête et le chemin.
- [Exigence] Chaque famille déclarée par le corpus contient au moins une requête, et la liste des familles couvre les cas que les changes suivants modifient.
- [Exigence] La mesure écrit un rapport par famille (précision, rappel, MRR, nDCG à K) et le compare à une référence versionnée : une valeur inférieure échoue.
- [Décision] Le corpus de démonstration existant et son test restent en place : ils gardent le comportement sur un projet minimal, sans dépendre du contenu du dépôt.
- [Proposition] La mesure s'exécute dans `mvnw clean install` (module `core`), sur les fichiers suivis par Git, sans réseau ni fournisseur d'embeddings.

## Type de changement

outillage (corpus de test, rapport de mesure, référence versionnée) : profil court.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Recherche et classement » (tests de `com.nexus.search`) et « Distribution et CI » (exécution dans NEXUS CI).
- Surfaces : aucune. Le corpus exerce `SearchService`, commun à la CLI, à REST et à MCP.
- Fichier de corpus, test de mesure, rapport et référence versionnée, page durable.

**Hors périmètre :**
- Toute modification du classement, des poids ou de l'indexation : ce change mesure, il ne règle rien.
- La recherche sémantique : sa qualification réelle a son propre corpus et ses propres seuils (`openspec/specs/semantic-search-qualification/spec.md`, BE-0090, BE-0091).
- La recherche fédérée (`FederatedGoldenSearchCorpusTest`).
- La mesure de durée : les scénarios portent sur des rangs, pas sur des temps.

## Capabilities

### New Capabilities
- `search-quality-reference-corpus`: corpus de requêtes de référence sur le dépôt réel, rapport de qualité par famille et comparaison à une référence versionnée.

### Modified Capabilities

Aucune.

## Impact

- Tests : `core/src/test/resources/corpus/` (nouveau fichier de corpus et référence), nouveau test sous `core/src/test/java/com/nexus/search/`, réutilisation de `SearchQualityMetrics`.
- CI : aucun workflow nouveau ; durée de `mvnw clean install` augmentée d'une indexation lexicale du dépôt.
- Documentation durable : `docs/developer/search-ranking.md` (section « Explicabilité et qualité », `:155`), `docs/developer/openspec-traceability.md`.
- Effet coûteux à inverser : aucun (ni migration, ni contrat public, ni dépendance).

## Questions ouvertes

- [Question] Nombre minimal de requêtes par famille. Aucune source ne le fixe ; la spec n'exige qu'une requête par famille, et la proposition initiale est de 50 à 100 requêtes au total, à arrêter par le mainteneur à la rédaction du corpus.
- [Question] Valeur de K. Le test existant utilise 3 (`GoldenSearchCorpusTest.java:40`) ; un contexte sous budget retient souvent plus de 3 fichiers. Proposition : mesurer à K = 3 et K = 10 et versionner les deux.
- [Question] Le dépôt indexé pour la mesure change à chaque commit. Proposition : la référence est remise à jour dans le même change que toute évolution qui déplace une valeur, hausse comprise, pour que l'écart soit relu.
