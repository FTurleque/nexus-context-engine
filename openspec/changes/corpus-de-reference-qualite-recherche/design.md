# Design

**Profil :** court (changement d'outillage, sans comportement nouveau du moteur).

## Contexte

- [Existant vérifié] `GoldenSearchCorpusTest` construit un projet de démonstration dans un `@TempDir`, l'indexe avec `JavaParserLanguageAnalyzer` et `MarkdownLanguageAnalyzer`, puis interroge un `SearchService` composé de `LuceneFileSearchStrategy`, `SymbolSearchStrategy`, `GraphCandidateEnricher` et `DeterministicContextRanker` (`core/src/test/java/com/nexus/search/GoldenSearchCorpusTest.java:49-69`).
- [Existant vérifié] Le corpus est un fichier TSV « requête, chemins pertinents séparés par `;` » (`core/src/test/resources/corpus/search-golden-queries.tsv`).
- [Existant vérifié] `SearchQualityMetrics` calcule précision, rappel, rang réciproque et nDCG (`core/src/test/java/com/nexus/search/evaluation/SearchQualityMetrics.java`).
- [Existant vérifié] Le classement est déterministe à index égal (`docs/architecture/overview.md`, invariant 10) : deux mesures sur le même HEAD donnent les mêmes rangs, ce qui autorise une comparaison exacte à une référence.

## Objectifs / Hors objectifs

**Objectifs :**
- Mesurer la recherche mono-projet sur le dépôt réel, par famille (`search-quality-reference-corpus › Le corpus de référence porte sur le dépôt réel`, `› La mesure produit un rapport par famille`).
- Rendre toute dérive visible à la revue (`› Une valeur inférieure à la référence versionnée échoue`).
- Empêcher un corpus périmé de mesurer autre chose que ce qu'il annonce (`› Un chemin pertinent absent fait échouer la mesure`, `› Chaque famille du corpus est représentée`).

**Hors objectifs :**
- Régler un poids ou un seuil du classement.
- Mesurer une durée.

## Composants et responsabilités

- [Décision] Nouveau test `RepositoryReferenceCorpusTest` dans `core/src/test/java/com/nexus/search/`, à côté de `GoldenSearchCorpusTest`, avec la même composition de `SearchService`. Aucune classe de production n'est ajoutée.
- [Décision] Corpus `core/src/test/resources/corpus/repository-reference-queries.tsv` à trois colonnes : requête, famille, chemins pertinents séparés par `;`. Le format à deux colonnes de l'existant n'est pas modifié.
- [Décision] Référence `core/src/test/resources/corpus/repository-reference-baseline.tsv` : famille, K, métrique, valeur. Rapport écrit sous `core/target/search-quality/`, non suivi par Git.
- [Décision] La racine du dépôt est résolue depuis une propriété système que Surefire transmet au test (`maven.multiModuleProjectDirectory`, à déclarer dans `core/pom.xml`) ; le projet indexé est limité aux fichiers suivis en appliquant les règles `.gitignore` et `.nexusignore`, que le scanner applique déjà (BE-0083).
- [Proposition] Les familles `fichier-hors-java-et-markdown` et `contenu-au-dela-de-la-fenetre` ont, au premier passage, une référence basse ou nulle : les fichiers concernés ne sont pas indexés avant `indexation-universelle-des-fichiers-texte`. Cette valeur basse est le point de départ mesuré, pas un défaut du corpus.

Vues : non applicable au profil court (règles `design` de `openspec/config.yaml`).

## Modèle de domaine et invariants

Non applicable : aucun record, port ou modèle de production n'est modifié ; le corpus et la référence sont des ressources de test.

## Traitements et interactions

Le test (1) charge et valide le corpus, (2) indexe le dépôt dans un `NEXUS_HOME` temporaire, (3) vérifie que chaque chemin pertinent d'un type pris en charge est indexé, (4) exécute chaque requête avec `limit = 20`, comme le test existant (`GoldenSearchCorpusTest.java:80`), (5) agrège par famille, (6) écrit le rapport, (7) compare à la référence.

## États et transitions

Non applicable : aucun cycle de vie n'est modifié.

## Contrats d'interface

Non applicable : aucune surface CLI, REST ou MCP n'est modifiée.

## Persistance et intégrité

Non applicable : aucune migration ; l'index de la mesure vit dans un répertoire temporaire supprimé en fin de test.

## Transactions, concurrence et idempotence

Non applicable : une seule indexation et des lectures séquentielles dans un `NEXUS_HOME` propre au test.

## Sécurité et isolation

- [Décision] Le test n'écrit que sous `core/target/` et dans son répertoire temporaire. Il respecte les règles de `.claude/rules/tests.md` sur l'isolation du système de fichiers (`openspec/specs/test-filesystem-isolation/spec.md`).

## Erreurs et reprise

Trois échecs distincts, chacun avec son message : corpus invalide (famille inconnue, famille vide), chemin pertinent absent, valeur sous la référence.

## Observabilité

Le rapport de `core/target/search-quality/` est le seul produit ; le job `search-quality` de `measurement-tools.yml` le conserve 30 jours en artefact.

## Performance et mesure

- La mesure tourne à la demande, hors du build par défaut ; `RepositoryReferenceCorpusTest` dure de 46 à 96 s sur le poste Windows du mainteneur selon sa charge (indexation du dépôt et 50 requêtes, trois mesures du 25/12/2026).

## Compatibilité, migration et retour arrière

Retirer le test et ses deux ressources suffit ; rien n'est persisté ni publié.

## Décisions

- [Décision] Comparaison exacte à la référence, sans tolérance : le classement est déterministe, une tolérance masquerait une régression réelle.
- [Décision] Cinq familles, celles de la spec ; environ 50 requêtes au total, huit au moins par famille ; K = 3 et K = 10, versionnés tous les deux (mainteneur, 25/12/2026).
- [Décision] Le build par défaut vérifie l'intégrité du corpus : familles, format, chemins pertinents présents dans le dépôt. La mesure et sa comparaison à la référence s'exécutent avec `-Dnexus.search.quality=true`, dans chaque change qui touche le classement, l'analyse, l'indexation ou `.nexusignore` (mainteneur, 25/12/2026). Tout commit déplace le classement du dépôt vivant : comparée à chaque build, la référence ferait échouer une PR de documentation ou de dépendance.
- [Décision] Un change mesuré relève d'abord la référence sur son point de départ, avant son code. Un écart déjà présent à ce point vient du contenu du dépôt et se consigne à part ; l'écart du change se lit entre ce relevé et le résultat final.
- [Décision] Aucun ADR : c'est un outillage de test local au module `core`, réversible sans coût (critères du skill `nexus-adr`).
- [Décision] Un chemin pertinent est contrôlé sur le disque, casse comprise. La mesure exige en plus qu'il soit indexé quand le scanner prend en charge son type ; un fichier d'un autre type reste dans la mesure, y compte zéro et porte la mention `non indexé` dans le détail par requête. Sans cela, la famille `fichier-hors-java-et-markdown` ne pourrait pas avoir la référence basse décrite plus haut.
- [Décision du pilote] L'exigence `› Un chemin pertinent absent fait échouer la mesure` vise un chemin qui ne désigne aucun fichier du dépôt, ou un fichier d'un type pris en charge par le scanner mais absent de l'index (25/12/2026).
- [Décision du pilote] Le job `search-quality` de `.github/workflows/measurement-tools.yml` lance la mesure, sur `workflow_dispatch` seulement, et conserve ses rapports : `openspec/specs/test-suite-reliability/spec.md` (`› Chaque test opt-in a un lanceur automatisé`) exige un lanceur, et la mesure reste à la demande (25/12/2026).
- Alternative écartée : un corpus figé copié dans les ressources de test. Il ne dériverait pas, mais ne mesurerait pas le dépôt réel et grossirait le dépôt.

## Risques / Compromis

- [Risque] Le corpus devient une contrainte à chaque renommage de fichier → le message d'échec nomme la requête et le chemin ; la correction est une ligne.
- [Risque] La référence est relevée pour faire passer une régression → `AGENTS.md` (Interdits) et `.claude/rules/tests.md:12` interdisent d'abaisser un seuil ; le diff de la référence est relu en PR.
- [Risque] Un corpus rédigé par la personne qui règle le classement est biaisé → les requêtes en langage naturel sont reprises de demandes réelles (issues, messages de PR, sessions d'assistant), source notée en commentaire du corpus.

## Stratégie de vérification

- Tests à écrire : `RepositoryReferenceCorpusTest`, un test unitaire du chargeur de corpus (famille inconnue, famille vide, chemin absent) et un test du rapport et de sa comparaison à la référence.
- Commande : `./mvnw -B -ntp -pl core test -Dtest=RepositoryReferenceCorpusTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.
- Contrats : `bash .claude/scripts/contracts.sh`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `search-quality-reference-corpus › Le corpus de référence porte sur le dépôt réel` | Exécution sur le dépôt | Traitements et interactions | 2.1, 3.1 | `core/src/test/java/com/nexus/search/RepositoryReferenceCorpusTest.java#searchQualityStaysAtOrAboveTheVersionedBaseline` ; `core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#readsLfAndCrlfCorporaIdentically` |
| `search-quality-reference-corpus › Chaque requête déclare sa famille et ses chemins pertinents` | Entrée complète ; Famille inconnue | Composants et responsabilités | 1.2 | `core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#keepsACompleteEntry`, `#rejectsAnUnknownFamily` |
| `search-quality-reference-corpus › Un chemin pertinent absent fait échouer la mesure` | Fichier déplacé ; Fichier d'un type pris en charge mais non indexé | Erreurs et reprise | 1.2 | `core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#rejectsAMissingRelevantPath`, `#rejectsAPathWhoseCaseDiffersFromTheRepository`, `#rejectsASupportedFileAbsentFromTheIndex` |
| `search-quality-reference-corpus › Chaque famille du corpus est représentée` | Famille vide | Composants et responsabilités | 1.2, 1.3 | `core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#rejectsAFamilyWithoutAnyQuery`, `#repositoryCorpusIsValidAndRepresentative` |
| `search-quality-reference-corpus › La mesure produit un rapport par famille` | Rapport complet | Traitements et interactions | 2.2 | `core/src/test/java/com/nexus/search/RepositoryReferenceReportTest.java#reportsOneLinePerFamilyAndOneOverallLine`, `#ranksBeyondTheCutOffDoNotCount` |
| `search-quality-reference-corpus › Une valeur inférieure à la référence versionnée échoue` | Régression d'une famille ; Valeur égale ou supérieure ; Famille absente de la référence | Décisions | 2.3 | `core/src/test/java/com/nexus/search/RepositoryReferenceReportTest.java#rejectsAValueOneStepBelowTheBaseline`, `#acceptsEqualAndHigherValues`, `#rejectsAFamilyWithoutBaseline` |

### Lignes de la matrice, à copier à l'archivage

À l'archivage, le pilote copie ces lignes dans `docs/developer/openspec-traceability.md`, avec la spec de référence. Le contrat des liens lit aussi les blocs de code : `VUE` et `PAGE` remplacent un lien vers `search-ranking.md#openspec-search-quality-reference-corpus`, dont le libellé est cette même cible pour `VUE` et `docs/developer/search-ranking.md` pour `PAGE`.

Ligne de la table « Page durable de chaque capacité », dans l'ordre alphabétique :

```text
| `search-quality-reference-corpus` | PAGE |
```

Section :

```text
## search-quality-reference-corpus

| Exigence | Scénario | Vue ou conception | Tâche | Test ou preuve | Statut |
|---|---|---|---|---|---|
| Le corpus de référence porte sur le dépôt réel | Exécution sur le dépôt | VUE | corpus-de-reference-qualite-recherche › 2.1 | core/src/test/java/com/nexus/search/RepositoryReferenceCorpusTest.java#searchQualityStaysAtOrAboveTheVersionedBaseline (à la demande : `-Dnexus.search.quality=true`, job `search-quality` de .github/workflows/measurement-tools.yml) | partiel : l'absence de modification du dépôt est relevée par `git status`, aucun test ne la vérifie |
| Chaque requête déclare sa famille et ses chemins pertinents | Entrée complète | VUE | corpus-de-reference-qualite-recherche › 1.2 | core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#keepsACompleteEntry | couvert |
| Chaque requête déclare sa famille et ses chemins pertinents | Famille inconnue | VUE | corpus-de-reference-qualite-recherche › 1.2 | core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#rejectsAnUnknownFamily | couvert |
| Un chemin pertinent absent fait échouer la mesure | Fichier déplacé | VUE | corpus-de-reference-qualite-recherche › 1.2 | core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#rejectsAMissingRelevantPath | partiel : l'absence de rapport tient à l'ordre de core/src/test/java/com/nexus/search/RepositoryReferenceCorpusTest.java, aucun test ne la vérifie |
| Un chemin pertinent absent fait échouer la mesure | Fichier d'un type pris en charge mais non indexé | VUE | corpus-de-reference-qualite-recherche › 1.2 | core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#rejectsASupportedFileAbsentFromTheIndex | partiel : l'absence de rapport tient à l'ordre de core/src/test/java/com/nexus/search/RepositoryReferenceCorpusTest.java, aucun test ne la vérifie |
| Chaque famille du corpus est représentée | Famille vide | VUE | corpus-de-reference-qualite-recherche › 1.2, 1.3 | core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#rejectsAFamilyWithoutAnyQuery<br>core/src/test/java/com/nexus/search/RepositoryReferenceCorpusLoaderTest.java#repositoryCorpusIsValidAndRepresentative | couvert |
| La mesure produit un rapport par famille | Rapport complet | VUE | corpus-de-reference-qualite-recherche › 2.2 | core/src/test/java/com/nexus/search/RepositoryReferenceReportTest.java#reportsOneLinePerFamilyAndOneOverallLine | partiel : l'identité de deux rapports est relevée à la tâche 2.2, aucun test ne la vérifie |
| Une valeur inférieure à la référence versionnée échoue | Régression d'une famille | VUE | corpus-de-reference-qualite-recherche › 2.3 | core/src/test/java/com/nexus/search/RepositoryReferenceReportTest.java#rejectsAValueOneStepBelowTheBaseline | couvert |
| Une valeur inférieure à la référence versionnée échoue | Valeur égale ou supérieure | VUE | corpus-de-reference-qualite-recherche › 2.3 | core/src/test/java/com/nexus/search/RepositoryReferenceReportTest.java#acceptsEqualAndHigherValues | couvert |
| Une valeur inférieure à la référence versionnée échoue | Famille absente de la référence | VUE | corpus-de-reference-qualite-recherche › 2.3 | core/src/test/java/com/nexus/search/RepositoryReferenceReportTest.java#rejectsAFamilyWithoutBaseline | couvert |
```
