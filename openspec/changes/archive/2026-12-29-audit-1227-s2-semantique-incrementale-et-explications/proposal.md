# Proposition

## Why

Trois constats de l'audit du 27/12/2026 touchent la recherche par le sens et ce que NEXUS en dit :

- modifier un fichier sur 200 renvoie les 200 fichiers au fournisseur d'embeddings, alors qu'un seul a changé ;
- une recherche lente consomme le délai réservé à la lecture des fichiers, et le contexte sort partiel sans avoir rien lu de trop ;
- quand l'index sémantique ne sert plus, la recherche redevient lexicale sans journal ni explication.

Faits relus au HEAD `f9262740` de `main` (27/12/2026).

## What Changes

| Constat | Gravité | Traitement | Statut au HEAD |
|---|---|---|---|
| AUD-PRF-01 | Élevée | L'index sémantique est comparé à l'état canonique précédent : seuls les fichiers modifiés ou ajoutés sont vectorisés | confirmé |
| AUD-QUA-03 | Moyenne | Le délai de matérialisation est suspendu pendant la recherche et la découverte native | confirmé |
| AUD-ARC-03 | Faible | Canal d'explication commun aux stratégies et aux enrichisseurs, journal une fois par génération, retrait de `SearchSignals.LEXICAL_FALLBACK` | confirmé |

- [Existant vérifié] `ProjectIndexingService.java:242-243` compare la provenance de l'index sémantique à l'empreinte du **nouveau** scan. Dès qu'un fichier change, l'empreinte diffère et tout est revectorisé. Relevé de l'audit pour 200 fichiers : 200 segments pour 1 fichier modifié, 201 pour 1 ajouté, 200 pour 1 supprimé, 0 sans changement.
- [Existant vérifié] La publication incrémentale existe déjà : `IndexDocumentPublisher.requirementsFor` ne demande un document sémantique que pour un fichier modifié quand la reconstruction n'est pas demandée. Elle n'est jamais atteinte.
- [Exigence] Une indexation incrémentale n'envoie au fournisseur que les segments des fichiers modifiés ou ajoutés.
- [Exigence] Un index sémantique absent, ou qui ne décrit pas l'état canonique précédent avec la configuration courante, est reconstruit en entier.
- [Existant vérifié] `ContextMaterializationBudget` démarre son horloge à la construction (`ContextMaterializationBudget.java:42`) et n'a pas de pause. `DefaultContextBuilder` le crée avant la recherche (`:158`), et `FederatedContextService` en partage un entre tous les projets (`:79`). `ContextDiscoveryBudget` sait déjà se suspendre (`:56`).
- [Exigence] Le délai de matérialisation ne compte ni la recherche ni la découverte native, en mono-projet comme en fédéré.
- [Existant vérifié] `SemanticSearchStrategy.java:137-139` rend une liste vide si l'index est incompatible, sans journal. Les deux autres dégradations (`:214`, `:225`) sont journalisées mais jamais expliquées.
- [Existant vérifié] Une stratégie n'a pas de canal pour expliquer : `LuceneFileSearchStrategy.java:50-52` détourne un signal de score, `LEXICAL_FALLBACK`, que `DeterministicContextRanker.java:94-96` retraduit en raison.
- [Exigence] Avec `explain=true`, une recherche privée du signal sémantique le dit dans ses résultats. Un index sémantique incompatible est journalisé une fois par génération.
- [Écart] `docs/developer/index-provenance.md:67` annonce une mise à jour incrémentale de l'index sémantique que le code n'atteint pas. La phrase devient vraie avec ce changement.
- [Écart] `SemanticSegmentationIntegrationTest#anIncrementalIndexingGivesTheSameResultsAsARebuild` passe aujourd'hui par une reconstruction. Il ne prouve l'équivalence qu'après la correction.

## Type de changement

fonctionnel : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**

- Parties « Projets et indexation », « Recherche et classement » et « Contexte ».
- Surfaces CLI, REST et MCP : le comportement est porté par le cœur, donc identique. Aucun champ n'est ajouté ni retiré ; de nouvelles raisons apparaissent dans `reasons` avec `explain=true`.

**Hors périmètre :**

- Le découpage en segments, le profil `content-v14`, la reprise du fournisseur et ses délais.
- Une revectorisation partielle après un changement de modèle ou de profil : elle resterait incohérente.
- Le sort d'un fichier illisible ou d'un langage reclassé : `audit-1227-s2-indexation-tolerante-aux-fichiers`.
- La réécriture de `docs/developer/index-provenance.md` (AUD-DOC-06) : `audit-1227-s7-documentation`, après ce changement.

**Dépendances entre changes :**

- Après `audit-1227-s1-marge-corpus-et-java-livre` (AUD-TST-04).
- À coordonner avec `audit-1227-s2-indexation-tolerante-aux-fichiers`, qui touche aussi `ProjectIndexingService` : l'empreinte publiée doit rester celle des fichiers réellement enregistrés. Le second des deux à fusionner rejoue les tests de compteur.
- Avant `version-0-4-0`, `audit-1227-s3-bancs-et-graphe` (qui réutilise le compteur de segments), `audit-1227-s5-frontieres-et-contrats-types` (constructeurs de `SemanticSearchStrategy`) et `audit-1227-s6-classement-et-couts-de-requete`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `semantic-embedding-indexing`: trois exigences ajoutées (vectorisation limitée aux fichiers modifiés, reconstruction d'un index qui ne correspond pas, signal sémantique absent expliqué).
- `context-file-fragments`: une exigence ajoutée (le délai de matérialisation ne compte pas la recherche).
- `operational-logging`: une exigence ajoutée (index sémantique incompatible journalisé une fois par génération).
- `lexical-text-analysis`: « Le repli à un terme est expliqué » garde son texte et gagne un scénario sur un résultat trouvé hors de la recherche lexicale.

## Impact

- Code : `core/src/main/java/com/nexus/index/service/ProjectIndexingService.java`, `index/SemanticIndexing.java` (Javadoc), `context/ContextMaterializationBudget.java`, `context/DefaultContextBuilder.java`, `search/SearchStrategy.java`, `search/SearchService.java`, `search/candidate/`, `search/lucene/LuceneFileSearchStrategy.java`, `search/semantic/SemanticSearchStrategy.java`, `ranking/DeterministicContextRanker.java`, `context/source/git/GitRecencyCandidateEnricher.java`.
- Tests : voir `design.md`, « Stratégie de vérification ».
- Documentation durable : `docs/developer/semantic-search.md`, `context-building.md`, `reproduce-and-debug.md`, `search-ranking.md`, `openspec-traceability.md`.
- Effet coûteux à inverser : aucun. Ni migration, ni nouveau format, ni reconstruction imposée aux index existants, ni dépendance.
