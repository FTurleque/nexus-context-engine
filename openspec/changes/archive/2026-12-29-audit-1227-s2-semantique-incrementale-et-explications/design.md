# Design

**Profil :** complet (changement fonctionnel).

Les chemins courts sont relatifs à `core/src/main/java/com/nexus/`.

## Contexte

- [Existant vérifié] La provenance d'un index sémantique est l'empreinte canonique, le fournisseur, le modèle, la dimension, le profil de contenu et la version de schéma, écrits dans le commit Lucene. `SemanticSearchIndex.isCompatible` exige l'égalité de tous ces champs.
- [Existant vérifié] `ProjectIndexingService.diffAgainstIndex` lit déjà les fichiers canoniques précédents (`diff.existingFiles()`). `CanonicalIndexFingerprint.fromIndexedFiles` calcule leur empreinte avec le même algorithme que `fromScannedFiles`.
- [Existant vérifié] Ordre de publication (`index/service/ProjectIndexingService.java:310-343`) : commit lexical, commit sémantique, puis publication SQLite. Un échec met le projet en `FAILED`, et un projet non `READY` est toujours reconstruit (`:229`).
- [Existant vérifié] Toute évolution de l'empreinte écrit dans l'index sémantique : un fichier éligible a au moins un segment, même vide (`DocumentSegmenter.segment`), et un fichier retiré, refusé par la redaction ou non éligible est supprimé par son chemin. La nouvelle provenance est donc toujours publiée au commit.
- [Existant vérifié] `ContextDiscoveryBudget.pause()` suspend déjà l'horloge de découverte pendant la recherche et la matérialisation (`context/DefaultContextBuilder.java:210-215`, `:254-270`). La fédération parcourt les projets sans parallélisme (`context/FederatedContextService.java`, Javadoc de `collectPerProject`).
- [Existant vérifié] `PublicOutputProjection.rankedResult` expose `components` et `reasons`, jamais `signals` (`exposure/PublicOutputProjection.java:82-94`). Le classement parcourt une liste fixe de sept signaux, sans `LEXICAL_FALLBACK` : retirer ce signal ne change ni score, ni composante, ni champ JSON.

## Objectifs / Hors objectifs

**Objectifs :**

- Coût d'embeddings proportionnel aux fichiers modifiés (`semantic-embedding-indexing › Une indexation incrémentale ne vectorise que les fichiers modifiés ou ajoutés`).
- Aucune réutilisation d'un index qui ne correspond pas (`semantic-embedding-indexing › Un index sémantique qui ne décrit pas l'état canonique précédent est reconstruit`).
- Délai de matérialisation consacré à la matérialisation (`context-file-fragments › Le délai de matérialisation ne compte pas la recherche`).
- Une raison pour chaque signal absent, sans détourner un signal de score.

**Hors objectifs :**

- Changer un score, un poids, une borne ou un délai par défaut.
- Expliquer une recherche sans résultat : une raison est portée par un résultat. Le journal couvre ce cas.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Qui écrit une raison et qui la lit ? | Recherche et classement, Contexte | `semantic-embedding-indexing › Une recherche privée du signal sémantique le dit dans son explication`, `lexical-text-analysis › Le repli à un terme est expliqué` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| Séquence nominale et erreurs | UML | Dans quel ordre l'index sémantique est-il comparé, écrit et publié ? | Projets et indexation, Recherche et classement | les deux exigences d'indexation de `semantic-embedding-indexing` | `docs/developer/semantic-search.md#openspec-semantic-embedding-indexing` |
| Domaine | UML | Quelle est la forme du canal d'explication et de la pause ? | Recherche et classement, Contexte | `lexical-text-analysis › Le repli à un terme est expliqué`, `context-file-fragments › Le délai de matérialisation ne compte pas la recherche` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| États | UML | Non applicable : les états d'un projet et leurs transitions ne changent pas (`ProjectIndexingService.java:229-262`). | | | |
| Persistance | entité-relation | Non applicable : aucune table ni migration ; le format du commit Lucene est conservé. | | | |
| Packages | organigramme | Non applicable : `search`, `search.lucene`, `search.semantic` et `context.source.git` dépendent déjà de `search.candidate` ; aucune arête nouvelle dans ARCH-0092. | | | |
| Activité | organigramme | Dans quels cas l'index sémantique est-il reconstruit ? | Projets et indexation | `semantic-embedding-indexing › Un index sémantique qui ne décrit pas l'état canonique précédent est reconstruit` | `docs/developer/semantic-search.md#openspec-semantic-embedding-indexing` |
| Cas d'utilisation | organigramme | Non applicable : aucun acteur, commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : le contrat avec Ollama est inchangé ; seul le nombre d'appels baisse. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph recherche["Recherche et classement"]
        service["SearchService"]
        lexical["LuceneFileSearchStrategy"]
        semantic["SemanticSearchStrategy"]
        canal["SearchExplanations (cible)"]
        ranker["ContextRanker"]
    end
    subgraph contexte["Contexte"]
        git["GitRecencyCandidateEnricher"]
    end
    journal["System.Logger"]
    service --> lexical
    service --> semantic
    service --> git
    service --> ranker
    lexical -.->|"raison d'un candidat"| canal
    semantic -.->|"raison du résultat"| canal
    git -.->|"raison du résultat"| canal
    service -.->|"ajoute les raisons après classement"| canal
    semantic -->|"code et projet"| journal
```

Trait plein : existant ; pointillé : cible.

## Modèle de domaine et invariants

```mermaid
classDiagram
    class SearchExplanations {
        <<interface>>
        +result(String reason)
        +candidate(String candidateId, String reason)
    }
    class SearchStrategy {
        <<interface>>
        +search(project, query, limit) candidats
        +search(project, query, limit, queryContext, explanations) candidats
    }
    class CandidateEnricher {
        <<interface>>
        +enrich(project, candidates) candidats
        +enrich(project, candidates, explanations) candidats
    }
    class ContextMaterializationBudget {
        +pause() Pause
        +snapshot() Snapshot
    }
    SearchStrategy ..> SearchExplanations
    CandidateEnricher ..> SearchExplanations
```

- Une raison de candidat est rattachée à l'identifiant du candidat, que la fusion des candidats conserve. Une raison dont le candidat n'est pas rendu est oubliée.
- Une raison de résultat est ajoutée à chaque résultat, une seule fois, dans l'ordre d'arrivée des stratégies puis des enrichisseurs.
- Le temps écoulé du budget de matérialisation est le temps total moins le temps suspendu ; les suspensions s'imbriquent.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    participant Index as ProjectIndexingService
    participant Store as SQLite
    participant Sem as SemanticIndexingService
    participant Lucene as LuceneSemanticSearchIndex
    participant Embed as EmbeddingProvider
    Index->>Store: findFiles (état canonique précédent)
    Index->>Sem: isCompatible(empreinte des fichiers précédents)
    Sem->>Lucene: provenance du commit
    alt provenance égale
        Index->>Sem: openSession(empreinte du nouveau scan, sans reconstruction)
        Index->>Sem: fichiers modifiés ou ajoutés, chemins supprimés
        Sem->>Embed: segments de ces seuls fichiers
    else absente ou différente
        Index->>Sem: openSession(empreinte du nouveau scan, reconstruction)
        Sem->>Embed: segments de tous les fichiers éligibles
    end
    Sem->>Lucene: commit avec la nouvelle empreinte
    alt publication réussie
        Index->>Store: fichiers et génération canoniques
    else arrêt ou échec avant SQLite
        Index->>Store: projet non READY
        Note over Index,Lucene: indexation suivante reconstruite en entier
    end
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    debut([Indexation demandée]) --> active{"Sémantique activée ?"}
    active -- non --> rien["Index sémantique laissé en place"]
    active -- oui --> complet{"Reconstruction demandée, projet non READY ou index lexical absent ?"}
    complet -- oui --> tout["Tout vectoriser"]
    complet -- non --> prov{"Commit sémantique = état canonique précédent et configuration courante ?"}
    prov -- non --> tout
    prov -- oui --> delta["Vectoriser modifiés et ajoutés, retirer les supprimés"]
```

| Cas | Ce qui le détecte | Effet |
|---|---|---|
| Sémantique désactivée entre-temps, avec modifications | empreinte du commit ≠ état canonique précédent | tout vectoriser |
| Sémantique désactivée puis contenu revenu à l'identique | empreintes égales, vecteurs exacts | incrémental, correct |
| Fournisseur, modèle, dimension, borne de segments ou version de profil changés | provenance différente | tout vectoriser |
| Arrêt entre le commit Lucene et SQLite | projet resté `INDEXING` ou `FAILED` | tout vectoriser |
| Commit sémantique en échec après le commit lexical | projet `FAILED` | tout vectoriser |
| Index absent | `isCompatible` rend faux | tout vectoriser |
| Index illisible sur un projet `READY` | `isCompatible` lève une erreur | projet `FAILED`, puis reconstruction dans une génération de secours : comportement actuel, inchangé |

## États et transitions

Non applicable : aucun état ni transition ne change.

## Contrats d'interface

- JSON public : aucun champ ajouté ni retiré. `reasons` peut contenir trois nouveaux textes et le texte du repli reste le même.
- [Écart] Après fusion sémantique, la raison de repli perd le préfixe `baseline:` et se place après les raisons de composantes, car elle n'est plus produite par le classement de base.
- `taskMaterializationWork.elapsedMillis` garde son nom et exclut désormais la recherche et la découverte. Sa description dans `docs/developer/context-building.md` est mise à jour.
- [Écart] En contexte fédéré avec `explain=true`, `excluded` reprend les diagnostics de lecture de chaque projet, précédés de son nom et bornés : la réponse ne les portait pas. Aucun champ n'est ajouté.
- Port `SemanticIndexing.isCompatible` : signature inchangée. Sa Javadoc précise que l'empreinte est celle de l'état canonique précédent.

## Persistance et intégrité

Aucun format ne change. Un index au profil courant, `content-v14`, porte l'empreinte de son état canonique : il est réutilisé dès la première indexation incrémentale. Un index de la version 0.3.1, au profil `content-v12`, est incompatible et reconstruit en entier une fois.

## Transactions, concurrence et idempotence

- L'ordre des commits (DATA-0074) et le verrou d'indexation par projet sont inchangés.
- La mémoire « déjà journalisé » associe un projet à la dernière génération signalée, comme le cache d'empreintes voisin (`search/semantic/SemanticSearchStrategy.java:264-276`). L'opération est atomique : deux recherches simultanées écrivent un seul avertissement.
- `pause()` est synchronisée, comme les autres méthodes du budget.

## Sécurité et isolation

Le nouvel avertissement porte un code, un identifiant de projet et une action ; une raison porte la cause et, pour un index, l'action. Ils ne contiennent ni chemin, ni requête, ni message du fournisseur. Les deux avertissements existants gardent leur contenu, qui comprend le nom du modèle et l'exception. La redaction avant embedding est inchangée.

## Erreurs et reprise

La reprise reste la réindexation. Pour un index incompatible, `nexus index <projet>` suffit, car la reconstruction est automatique ; pour un index illisible, le message actuel garde `--rebuild`.

## Observabilité

- Avertissement `code=semantic_index_incompatible`, par le rapporteur de dégradation existant.
- [Existant vérifié] Le diagnostic `INDEX_SEMANTIC_SEGMENT_LIMIT` n'est émis que pour les fichiers vectorisés. Une indexation incrémentale ne le répète donc plus pour les fichiers inchangés ; la page durable le dit.

## Performance et mesure

- La preuve est un compteur de segments reçus par un fournisseur de test, pas une durée : 1, 1, 0 et 0 pour un fichier modifié, ajouté, supprimé et sans changement.
- L'empreinte des fichiers précédents est calculée en mémoire depuis une liste déjà chargée. Aucune requête SQL n'est ajoutée.
- Aucun seuil de durée n'est fixé ici. Le banc dédié relève de `audit-1227-s3-bancs-et-graphe`.

## Compatibilité, migration et retour arrière

Aucune migration. Un retour au code précédent, au même profil, relit le même index et revectorise tout au premier changement ; un retour à la version 0.3.1 le reconstruit, son profil étant différent.

## Décisions

- [Décision] Comparer la provenance à l'état canonique précédent, puis publier la nouvelle empreinte au commit. Écarté : retirer l'empreinte de la provenance, qui protège des désynchronisations ; stocker une génération, qui changerait le format.
- [Décision] Ajouter `pause()` au budget de matérialisation, sur le modèle de `ContextDiscoveryBudget`, et l'ouvrir autour de la recherche, de la découverte native et des personnalisations. Écarté : créer le budget après la recherche, impossible en fédéré où il est partagé ; une horloge arrêtée par défaut, qui laisserait un nouvel appelant sans délai s'il oublie de la démarrer.
- [Décision] Interface `SearchExplanations` dans `com.nexus.search.candidate`, passée en paramètre et avec une implémentation par défaut dans les ports, qui restent utilisables par lambda. Elle remplace le `Consumer<String>` des enrichisseurs. Écarté : la placer dans `SearchQueryContext`, partagé entre les projets d'une fédération ; un `Consumer<String>` seul, qui attribuerait le repli lexical aux résultats trouvés par symbole.
- [Décision] Mécanismes existants examinés : `CandidateEnricher` (canal limité au résultat entier) et `degradationReporter` (journal seul). Rien dans le JDK ni dans Lucene ne porte une raison par résultat.
- [Décision] Pas de nouvel ADR : DATA-0074, ARCH-0092 et BE-0081 sont respectés, et aucune borne ni aucun format ne change.

## Risques / Compromis

- [Risque] Un index vectoriel mis à jour par morceaux peut classer différemment d'un index reconstruit, car la recherche de voisins de Lucene est approchée. → `SemanticSegmentationIntegrationTest` compare les deux ; la page durable indique `--rebuild` pour repartir d'un index neuf.
- [Risque] Une requête dont la recherche est lente dure plus longtemps, puisqu'elle ne coupe plus la matérialisation. → La recherche garde ses propres délais, et la fédération son échéance globale (BE-0081).
- [Risque] Une empreinte publiée différente de l'état enregistré rendrait l'index toujours incompatible. → Test d'égalité après publication, rejoué par `audit-1227-s2-indexation-tolerante-aux-fichiers`.

## Stratégie de vérification

- Compteur : fournisseur de test qui compte les textes reçus, comme dans `SemanticIndexProvenanceIntegrationTest`. Chaque assertion « 0 segment » est accompagnée d'une recherche sémantique qui rend un résultat attendu.
- Délais : `LongSupplier` injecté dans les deux budgets, sans attente réelle.
- Explication et journal : rapporteur de dégradation injecté.
- Tests existants à garder verts sans les affaiblir : `ProjectIndexingPublicationTest`, `ScaleRegressionBenchmarkTest`, `ContextMaterializationBudgetTest`, `SearchServiceExplanationReasonTest`, `IndexPortsSurfaceTest`.
- `SemanticHybridContextRankerTest#theLexicalFallbackStaysExplainedAfterTheFusion` construit le signal retiré : sa preuve passe à `SearchServiceIntegrationTest`.

## Traçabilité

Le relevé complet, avec les chemins, est dans `docs/developer/openspec-traceability.md`. `sem` = `semantic-embedding-indexing`, `ctx` = `context-file-fragments`, `log` = `operational-logging`, `lex` = `lexical-text-analysis`.

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `sem › Une indexation incrémentale ne vectorise que les fichiers modifiés ou ajoutés` | Un fichier modifié parmi N | Séquence | 1.1, 1.2 | `SemanticIncrementalIndexingTest#aModifiedFileIsTheOnlyOneSent` |
| idem | Un fichier ajouté parmi N | Séquence | 1.1, 1.2 | `SemanticIncrementalIndexingTest#anAddedFileIsTheOnlyOneSent` |
| idem | Un fichier supprimé parmi N | Séquence | 1.1, 1.2 | `SemanticIncrementalIndexingTest#aDeletedFileSendsNothing` |
| idem | Seul un fichier d'instructions change | Activité | 1.1, 1.2 | `SemanticIncrementalIndexingTest#aChangeOfInstructionsOnlySendsNothing` |
| idem | Aucun changement | Activité | 1.1, 1.2 | `SemanticIncrementalIndexingTest#anUnchangedProjectSendsNothing` |
| `sem › Un index sémantique qui ne décrit pas l'état canonique précédent est reconstruit` | Sémantique désactivée entre deux indexations | Activité | 1.3 | `SemanticIndexProvenanceIntegrationTest#everyIncompatibilityRevectorizesEveryEligibleFileEvenUnchanged` |
| idem | Modèle ou profil changé | Activité | 1.3 | `SemanticIndexProvenanceIntegrationTest#everyIncompatibilityRevectorizesEveryEligibleFileEvenUnchanged` |
| idem | Publication interrompue entre les deux index | Séquence | 1.3 | `ProjectIndexingPublicationTest#anInterruptedPublicationRevectorizesEveryFileEvenWhenOneChanged` |
| idem | Index sémantique supprimé | Activité | 1.3 | `SemanticIncrementalIndexingTest#aDeletedSemanticIndexIsRebuiltWhenOneFileChanges` |
| `sem › Une recherche privée du signal sémantique le dit dans son explication` | Index sémantique incompatible | Composants | 3.3 | `SearchServiceIntegrationTest#everyResultExplainsWhyTheSemanticSignalIsMissing`, `SemanticSearchStrategyTest#anIncompatibleIndexIsExplainedAndReportedOncePerGenerationWithoutPathNorQuery` |
| idem | Fournisseur indisponible | Composants | 3.3 | `SearchServiceIntegrationTest#everyResultExplainsWhyTheSemanticSignalIsMissing` |
| idem | Signal disponible | Composants | 3.3 | `SearchServiceIntegrationTest#theFallbackStaysExplainedAfterTheSemanticFusion`, `SemanticSearchStrategyTest#anAvailableSignalGivesNeitherReasonNorReport` |
| idem | Sans explication | Composants | 3.3 | `SearchServiceIntegrationTest#everyResultExplainsWhyTheSemanticSignalIsMissing` |
| `ctx › Le délai de matérialisation ne compte pas la recherche` | Recherche plus longue que le délai | Domaine | 2.1, 2.2 | `DefaultContextBuilderIntegrationTest#aSearchAndADiscoveryLongerThanTheMaterializationDeadlineDoNotConsumeIt` |
| idem | Matérialisation juste sous le délai | Domaine | 2.1 | `ContextMaterializationBudgetTest#theSuspendedTimeDoesNotCountUpToTheExactDeadline` |
| idem | Matérialisation au délai | Domaine | 2.1 | `ContextMaterializationBudgetTest#theSuspendedTimeDoesNotCountUpToTheExactDeadline`, `FederatedContextServiceTest#theMaterializationOfOneProjectClosesTheReadingOfTheNext` |
| idem | Recherches longues en contexte fédéré | Domaine | 2.3 | `FederatedContextServiceTest#theSearchesOfEveryProjectDoNotConsumeTheSharedMaterializationDeadline` |
| idem | Matérialisation cumulée en contexte fédéré | Domaine | 2.3 | `FederatedContextServiceTest#theMaterializationOfOneProjectClosesTheReadingOfTheNext`, `#withoutExplainAProjectLeftUnreadIsOnlySeenAsStarved` |
| `log › Un index sémantique incompatible est journalisé une fois par génération` | Recherches répétées | Transactions, concurrence et idempotence | 3.4 | `SemanticSearchStrategyTest#anIncompatibleIndexIsExplainedAndReportedOncePerGenerationWithoutPathNorQuery` |
| idem | Nouvelle génération toujours incompatible | Transactions, concurrence et idempotence | 3.4 | `SemanticSearchStrategyTest#anIncompatibleIndexIsExplainedAndReportedOncePerGenerationWithoutPathNorQuery` |
| idem | Deux projets | Transactions, concurrence et idempotence | 3.4 | `SemanticSearchStrategyTest#aFederatedSearchReportsEachProjectWithAnIncompatibleIndex` |
| `lex › Le repli à un terme est expliqué` | Résultat du repli | Composants | 3.2 | `SearchServiceIntegrationTest#explainsTheFallbackToASingleTerm` |
| idem | Résultat sans repli | Composants | 3.2 | `SearchServiceIntegrationTest#doesNotExplainAFallbackWhenADocumentHoldsTwoTerms` |
| idem | Repli lexical et symbole trouvé dans la même recherche | Domaine | 3.2 | `SearchServiceIntegrationTest#aSymbolFoundBesideASingleTermFallbackDoesNotCarryItsReason` |

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- Un test existant qui exige l'égalité exacte de résultats vectoriels entre incrémental et reconstruction peut être reformulé sur le contenu de l'index (chemins, segments, provenance), jamais assoupli sur ces points.
