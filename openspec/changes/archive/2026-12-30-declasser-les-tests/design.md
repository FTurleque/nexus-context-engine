# Design

**Profil :** complet

## Contexte

- [Existant vérifié] `ProjectScanner#classify` donne la catégorie `TEST` aux seuls langages de code, par le chemin (`/src/test/`, `/src/it/`, `/test/`, `/tests/`, `/__tests__/`) ou par le nom (`TestFileNaming`). Une ressource de test reste `RESOURCE`.
- [Existant vérifié] Un candidat « fichier » porte le type `TEST` (`CandidateType#of`), pas un candidat « symbole », qui est `SYMBOL` : le type ne suffit pas à reconnaître un symbole de test.
- [Existant vérifié] `com.nexus.ranking` ne dépend que de `search.candidate` (ARCH-0092).

## Objectifs / Hors objectifs

**Objectifs :** les trois exigences de `test-file-ranking`.

**Hors objectifs :** un poids configurable ; une pondération propre au signal sémantique.

## Composants et responsabilités

Les stratégies de recherche marquent le candidat d'après la catégorie indexée ; le classement applique le poids ; aucun adaptateur ne change.

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme | Qui marque, qui pondère ? | Recherche et classement, Contexte | `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié` | search-ranking.md |
| Séquence nominale et erreurs | UML | Où le poids entre-t-il dans une recherche ? | Adaptateurs, Recherche et classement | `test-file-ranking › L'explication dit le poids appliqué aux fichiers de test` | search-ranking.md |
| Domaine | UML | Forme de la marque | Recherche et classement | `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié` | search-ranking.md |
| États | UML | Non applicable : aucun cycle de vie ne change | | | |
| Persistance | entité-relation | Non applicable : la catégorie est déjà persistée | | | |
| Packages | organigramme | Non applicable : aucune dépendance entre packages ajoutée | | | |
| Activité | organigramme | Quand le poids s'applique-t-il ? | Recherche et classement | `test-file-ranking › Une requête qui vise un test lui garde son score` | search-ranking.md |
| Cas d'utilisation | organigramme | Non applicable : ni commande, ni outil, ni endpoint ajouté | | | |
| Déploiement | C4 | Non applicable : aucun processus ni port | | | |
| Contexte externe | C4 | Non applicable : aucun système externe | | | |

Les diagrammes sont dans la page durable `docs/developer/search-ranking.md`, section `OpenSpec test-file-ranking` ; la vue de composants ci-dessous en donne la cible.

### Vue de composants (organigramme)

```mermaid
flowchart LR
    subgraph recherche["Recherche et classement"]
        strategies["Stratégies et GraphCandidateEnricher"]
        candidat["SearchCandidate.testFile"]
        ranker["DeterministicContextRanker"]
        vise["TestTargeting"]
    end
    strategies -->|catégorie indexée| candidat
    candidat --> ranker
    ranker --> vise
```

## Modèle de domaine et invariants

`SearchCandidate` gagne la composante `testFile`. La fusion la garde dès qu'un des deux candidats la porte (`CandidateMerger`), l'enrichissement de récence la recopie. Invariant : le score reste la somme des composantes.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    participant App as NexusApplication
    participant Service as SearchService
    participant Strategy as SearchStrategy
    participant Ranker as DeterministicContextRanker
    App->>Service: search(projet, requête, limite, explain)
    Service->>Strategy: search(...)
    Strategy-->>Service: candidats marqués testFile
    Service->>Ranker: rank(requête, candidats)
    alt fichier de test non visé
        Ranker->>Ranker: contributions x 0,5
    else autre candidat ou test visé
        Ranker->>Ranker: contributions inchangées
    end
    Ranker-->>Service: classement et raisons
```

## États et transitions

Non applicable : aucune entité ne change d'état.

## Contrats d'interface

Aucun champ de sortie ajouté : `scoreComponents` et les raisons de `PublicOutputProjection` portent les contributions pondérées, identiques en CLI, REST et MCP.

## Persistance et intégrité

Non applicable : la catégorie est déjà dans SQLite et Lucene ; aucune migration, aucune réindexation.

## Transactions, concurrence et idempotence

Non applicable : calcul pur, sans état.

## Sécurité et isolation

Non applicable : aucune lecture de fichier ni donnée nouvelle.

## Erreurs et reprise

Non applicable : aucune erreur nouvelle.

## Observabilité

La raison d'explication est la seule trace.

## Performance et mesure

Le travail ajouté est proportionnel au nombre de candidats, lui-même borné (`ResultLimitPolicy`). La qualité se mesure par `scripts/compare-search-quality.sh`.

## Compatibilité, migration et retour arrière

Les scores des fichiers de test et donc le contexte produit changent. Retour arrière : revert, sans migration.

## Décisions

- [Décision] Catégorie du scan plutôt que motif de chemin : une seule définition d'un test, qui couvre aussi les noms de test hors `/src/test/`.
- [Décision] Facteur sur chaque contribution plutôt qu'une composante négative : aucune clé nouvelle dans la sortie publique.
- [Décision] En classement sémantique hybride, le poids agit par le rang de base seulement : diviser un score RRF par deux ferait passer un test premier derrière des dizaines de résultats.
- La formule du score change pour une catégorie : BE-0101, proposé, complète BE-0071.

## Risques / Compromis

- [Risque] Une demande qui cherche des tests sans les nommer les voit descendre → le poids est levé quand la demande contient le nom du fichier ou de la classe de test (seul, qualifié, ou avec un membre), ou se réduit à l'identifiant du symbole ; un identifiant cité dans une phrase sans son type ne le lève pas.
- [Risque] La mesure porte sur un seul dépôt, en Java → limite dite dans la page durable.

## Stratégie de vérification

`DeterministicContextRankerTestFileTest`, `GoldenSearchCorpusTest`, `RepositoryReferenceCorpusTest`, build complet et self-smoke.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié` | Fichier de test | Vue de séquence | 1.1 | `DeterministicContextRankerTestFileTest#halvesEveryContributionOfATestFileAndSaysSo` |
| `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié` | Autre catégorie | Vue de séquence | 1.1 | `DeterministicContextRankerTestFileTest#keepsTheScoreOfEveryOtherCategory` |
| `test-file-ranking › Le score d'un fichier de test est pondéré à la moitié` | Code de production devant un test mieux noté | Vue de séquence | 1.1 | `DeterministicContextRankerTestFileTest#ranksProductionCodeBeforeATestThatMatchesBetter` |
| `test-file-ranking › Une requête qui vise un test lui garde son score` | Nom de la classe de test | Vue d'activité | 1.2 | `DeterministicContextRankerTestFileTest#aQueryThatNamesTheTestKeepsItFirst` |
| `test-file-ranking › Une requête qui vise un test lui garde son score` | Identifiant exact d'un symbole de test | Vue d'activité | 1.2 | `DeterministicContextRankerTestFileTest#aQueryThatIsTheExactIdentifierOfATestSymbolKeepsIt` |
| `test-file-ranking › Une requête qui vise un test lui garde son score` | Mot ordinaire | Vue d'activité | 1.2 | `DeterministicContextRankerTestFileTest#anOrdinaryWordInASentenceDoesNotTargetATestFileOfThatName` |
| `test-file-ranking › L'explication dit le poids appliqué aux fichiers de test` | Poids appliqué | Vue de séquence | 1.1 | `DeterministicContextRankerTestFileTest#halvesEveryContributionOfATestFileAndSaysSo` |
| `test-file-ranking › L'explication dit le poids appliqué aux fichiers de test` | Test visé | Vue de séquence | 1.2 | `DeterministicContextRankerTestFileTest#aQueryThatNamesTheTestKeepsItFirst` |
