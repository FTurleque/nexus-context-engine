# Design

**Profil :** complet (changement fonctionnel).

## Contexte

Lignes relues au point de départ `c07f5731`.

- [Existant vérifié] Écriture : `LuceneSession.open` crée un `IndexWriter` avec `new StandardAnalyzer()` (`core/src/main/java/com/nexus/search/lucene/LuceneSearchIndex.java:379`). Lecture : `search` crée un `StandardAnalyzer` par requête (`:190`) et le passe à un `MultiFieldQueryParser` sur cinq champs (`:82-88`, `:207`).
- [Existant vérifié] `analyzeUniqueTerms` extrait les termes analysés uniques, bornés à 128 (`:63`, `:231-245`). Un seul terme : requête directe (`:214-216`). Plusieurs : une clause `SHOULD` par terme et `setMinimumNumberShouldMatch(2)` (`:218-225`).
- [Existant vérifié] `identifierSearchText` découpe les identifiants camelCase pour le champ `code_terms` avant l'analyse (`:290-294`) ; ce découpage n'est pas modifié.
- [Existant vérifié] `LuceneFileSearchStrategy` normalise le score lexical par le meilleur score de la liste (`core/src/main/java/com/nexus/search/lucene/LuceneFileSearchStrategy.java:44-48`) : le premier résultat vaut toujours 1.
- [Existant vérifié] Les runtimes longue durée lisent par `PersistentLuceneSearchIndex`, qui délègue la recherche à `LuceneSearchIndex.search(IndexSearcher, ...)` (`LuceneSearchIndex.java:189`).
- [Existant vérifié] Invalidation des index après un changement de contenu indexé : migration `V025` (projets à `NOT_INDEXED`, génération incrémentée) et donnée de commit `nexus.redaction.policy` (`LuceneSearchIndex.java:74`, `:167-176`).

## Objectifs / Hors objectifs

**Objectifs :**
- Rendre la recherche insensible aux accents (`lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes`).
- Ne plus rendre une liste vide quand un seul terme existe (`› Une requête de plusieurs termes sans document à deux termes retombe sur un terme`, `› Le repli à un terme est expliqué`).
- Ne jamais servir un index analysé autrement (`› Un projet indexé avec une autre version d'analyse n'est pas servi`).

**Hors objectifs :**
- Racinisation, synonymes.
- Modifier les poids de champs ou la normalisation du score.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Quel analyseur l'écriture et la lecture partagent-elles ? | Recherche et classement, Persistance | `lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| Séquence nominale et erreurs | UML | Comment une requête multi-termes est-elle servie, repli compris, et que se passe-t-il sur un projet non réindexé ? | Adaptateurs, Composition et CLI, Recherche et classement | `› Une requête de plusieurs termes sans document à deux termes retombe sur un terme`, `› Un projet indexé avec une autre version d'analyse n'est pas servi` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| Domaine | UML | Non applicable : le port `SearchIndex` garde sa forme et un seul record interne, `LexicalSearchHit`, gagne un booléen ; aucune relation entre types ne change. | | | |
| États | UML | Quel état prend un projet à la mise à jour, puis à la réindexation ? | Projets et indexation | `› Un projet indexé avec une autre version d'analyse n'est pas servi` | `docs/developer/indexing-pipeline.md` (complète la vue d'états existante) |
| Persistance | entité-relation | Non applicable : la migration ne modifie aucune table ni colonne ; elle met à jour `projects.index_status` et `project_index_generations.generation`, comme `V025`. | | | |
| Packages | organigramme | Non applicable : le filtre et l'analyseur vivent dans `com.nexus.search.lucene`, qui dépend déjà de Lucene ; aucune arête entre packages du cœur n'est ajoutée. | | | |
| Activité | organigramme | Comment la requête Lucene est-elle construite selon le nombre de termes et de résultats ? | Recherche et classement | `› Une requête de plusieurs termes sans document à deux termes retombe sur un terme` | `docs/developer/search-ranking.md#openspec-lexical-text-analysis` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe ; aucune dépendance ajoutée. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph lucene["Recherche et classement (com.nexus.search.lucene)"]
        index["LuceneSearchIndex (existant)"]
        persistent["PersistentLuceneSearchIndex (existant)"]
        analyzer["NexusTextAnalyzer (cible)"]
        fold["DiacriticFoldingFilter (cible)"]
        strategy["LuceneFileSearchStrategy (existant)"]
    end
    subgraph persistance["Persistance (db/migration)"]
        migration["V026 invalidation (cible)"]
    end
    strategy --> index
    persistent --> index
    index -.->|écriture et requête| analyzer
    analyzer -.-> fold
    migration -.->|projets à NOT_INDEXED| index
```

`NexusTextAnalyzer` remplace les deux `new StandardAnalyzer()` : même découpage (`StandardTokenizer`), minuscules, puis `DiacriticFoldingFilter`. Trait plein : existant ; pointillé : ajouté.

## Modèle de domaine et invariants

- [Décision] Pliage : décomposition canonique `java.text.Normalizer.Form.NFD`, suppression des caractères de catégorie Unicode `M` (marques), sans recomposition. Une syllabe hangul reste donc décomposée en jamos, qui sont des lettres et non des marques : le terme est plus long, mais l'index et la requête subissent la même transformation et rendent le même terme. Les caractères sans décomposition (`œ`, `æ`, `ß`, `ø`) restent tels quels.
- [Décision] `identifierSearchText` découpe la forme composée (NFC) du texte : dans la forme décomposée, une marque séparée de sa lettre couperait un nom camelCase.
- [Décision] La règle de pliage est `com.nexus.search.DiacriticFolding`, partagée avec le choix des fenêtres de contexte ; `DiacriticFoldingFilter` l'applique aux jetons.
- [Décision] Un jeton fait seulement de marques garde sa forme : un terme vide ne se cherche pas.
- [Décision] Version d'analyse : constante `NexusTextAnalyzer.LEXICAL_ANALYSIS_VERSION` (`lexical-analysis-v1`), écrite dans les données de commit sous la clé `nexus.lexical.analysis`, à côté de `nexus.redaction.policy`. `isPresent` exige les deux, et `LuceneSearchIndex.search` les vérifie à chaque lecture.
- Invariant : l'analyseur d'écriture et celui de requête sont la même classe ; un test le vérifie en comparant les termes produits des deux côtés.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    actor Client as Assistant ou utilisateur
    participant Surface as CLI / REST / MCP
    participant App as NexusApplication
    participant Service as SearchService
    participant Strategy as LuceneFileSearchStrategy
    participant Index as LuceneSearchIndex
    Client->>Surface: recherche(projet, requête, explain)
    Surface->>App: search(...)
    alt projet non READY après la migration d'invalidation
        App-->>Surface: ProjectNotReadyException
        Surface-->>Client: erreur project_not_ready, aucun résultat
    else projet READY
        App->>Service: search(...)
        Service->>Strategy: search(projet, requête, limite)
        Strategy->>Index: search(projet, requête, limite)
        alt index lexical d'une autre version
            Index-->>App: ProjectNotReadyException
            App-->>Surface: ProjectNotReadyException
            Surface-->>Client: erreur project_not_ready, réindexer
        else version courante
            Index->>Index: requête coordonnée, deux termes au moins
            opt aucun document et requête de plusieurs termes
                Index->>Index: requête de repli, un terme au moins
            end
            Index-->>Strategy: résultats, marqués si repli
            Strategy-->>Service: candidats
            Service-->>App: résultats classés, raison de repli si explain
            App-->>Surface: résultat
            Surface-->>Client: sortie projetée
        end
    end
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["requête"] --> B["analyse : découpage, minuscules, pliage"]
    B --> C{"nombre de termes uniques"}
    C -- 0 --> D["aucun résultat lexical"]
    C -- 1 --> E["requête sur ce terme"]
    C -- "2 ou plus" --> F["requête coordonnée : 2 termes au moins"]
    F --> G{"au moins un document ?"}
    G -- oui --> H["résultats sans repli"]
    G -- non --> I["requête de repli : 1 terme au moins"]
    I --> J["résultats marqués repli, ou liste vide"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML.

## États et transitions

```mermaid
stateDiagram-v2
    [*] --> READY: projet indexé avant la mise à jour
    READY --> NOT_INDEXED: migration d'invalidation à l'ouverture de la base
    NOT_INDEXED --> INDEXING: indexation demandée
    INDEXING --> READY: index lexical reconstruit, version d'analyse courante
    INDEXING --> FAILED: échec
    FAILED --> INDEXING: nouvelle indexation, reconstruction complète
```

Les états sont ceux de `IndexStatus` (`core/src/main/java/com/nexus/project/IndexStatus.java`) ; aucune valeur n'est ajoutée.

## Contrats d'interface

- [Décision] Aucun champ de sortie nouveau. La raison de repli entre dans `reasons`, en français : `repli lexical : un seul terme de la requête trouvé`.
- [Décision] Le port `com.nexus.search.SearchIndex` (`search(UUID, String, int)`) garde sa forme. `LexicalSearchHit` gagne `singleTermFallback` : le repli porte sur tous les résultats d'une recherche, mais un booléen par résultat évite un type d'enveloppe et ne touche ni `PersistentLuceneSearchIndex` ni les doubles de test. `LuceneFileSearchStrategy` en fait le signal `SearchSignals.LEXICAL_FALLBACK`, sans poids (BE-0071 inchangé), que la fusion des candidats conserve ; `DeterministicContextRanker` en fait la raison. Implémentations recensées par `git grep -n "implements SearchIndex"` : `LuceneSearchIndex`, `PersistentLuceneSearchIndex` et le double `ProjectIndexingBatchingTest.CapturingSearchIndex`, sans changement.
- [Décision] Les résultats lexicaux sont triés par score, puis par chemin, par Lucene (`Sort` sur le score et le champ `path_order`, un `SortedDocValuesField`). Un tri fait après la recherche laisserait la limite couper une égalité dans l'ordre d'indexation. Les scores sont ceux du tri par défaut.
- [Existant vérifié] La recherche fédérée appelle `SearchService.search` projet par projet : le repli, sa borne et sa raison y sont ceux d'un projet (`FederatedSearchServiceIntegrationTest#theFallbackIsDecidedAndExplainedPerProject`). Limite : le score lexical est normalisé par projet, donc un résultat de repli peut égaler un résultat à deux termes d'un autre projet.

## Persistance et intégrité

- [Décision] Migration `V026__invalidate_lexical_analysis_indexes.sql`, calquée sur `V025` : génération incrémentée, `index_status = 'NOT_INDEXED'`, `last_indexed_at = NULL`. Les faits canoniques (fichiers, symboles, relations) sont conservés. Skill `nexus-schema-migration`, DATA-0020. Numéro relu au point de départ : `ls core/src/main/resources/db/migration | sort | tail -1` rend `V025__invalidate_concatenation_and_call_form_indexes.sql`.
- [Décision] Donnée de commit Lucene `nexus.lexical.analysis` pour le cas d'un index restauré ou copié (DATA-0074).

## Transactions, concurrence et idempotence

- [Existant vérifié] La publication n'est pas atomique entre Lucene et SQLite ; seule la garde `READY` évite de servir un index décalé (`openspec/config.yaml`, « Faits constatés »). Ce change s'appuie sur cette garde et ne spécifie aucune atomicité nouvelle.
- La migration est idempotente par construction (`INSERT OR IGNORE`, mises à jour sans condition d'état), comme `V025`.

## Sécurité et isolation

- [Décision] Le pliage s'applique après la redaction, sur le contenu déjà masqué (`SearchDocument.safeContent()`, `LuceneSearchIndex.java:259`). Il ne peut pas faire réapparaître une valeur masquée.
- [Décision] La raison de repli ne contient aucun terme de la requête.

## Erreurs et reprise

- Projet non réindexé : `ProjectNotReadyException`, déjà projetée en `project_not_ready` par MCP et par `ProjectNotReadyExceptionMapper` en REST.
- Index lexical d'une autre version, d'analyse ou de redaction, sur un projet `READY` : `LuceneSearchIndex.search` lit les données de commit du lecteur déjà ouvert, sans en ouvrir un autre, et lève la même `ProjectNotReadyException`, avec un message qui demande `nexus index`. Le statut enregistré reste `READY`. REST et MCP gardent leur message public générique. En fédération, un seul projet dans ce cas fait refuser la demande, comme un projet non prêt.
- Index lexical absent : liste vide, comportement conservé (`LuceneSearchIndexTest#deleteClosesTheCachedReaderAndLeavesTheOtherProjects`).
- Aucune erreur nouvelle pour le repli : une liste vide reste une réponse valide.

## Observabilité

Raison `explain` pour le repli ; diagnostic existant de reconstruction complète dans le rapport d'indexation (`fullSearchRebuild`).

## Performance et mesure

- [Décision] Le repli n'exécute une seconde requête que lorsque la première ne rend rien : le chemin nominal garde une seule requête.
- [Décision] Pliage par jeton, sans allocation quand le jeton est ASCII (cas majoritaire du code).
- Mesure : corpus de référence, familles en langage naturel, avant et après, sur le même poste. Aucun seuil n'est posé ici.
- Coût d'indexation du pliage sur un grand corpus : relevé sur le poste à la tâche 4.2 ; les workflows « Scanner Corpus Benchmark » et « Lucene lifecycle benchmark » appliquent leurs seuils à la PR.

### Mesure du corpus de référence (25/12/2026, même poste)

`RepositoryReferenceCorpusTest` avec `-Dnexus.search.quality=true`, avant sur `c07f5731`, après sur l'arbre de travail du change (code, tests et documentation durable).

| Famille | Relevé | precision@3 | rappel@3 | mrr@3 | ndcg@3 | precision@10 | rappel@10 | mrr@10 | ndcg@10 |
|---|---|---|---|---|---|---|---|---|---|
| langage-naturel-anglais | avant | 0,233333 | 0,175000 | 0,550000 | 0,293856 | 0,130000 | 0,333333 | 0,587500 | 0,328538 |
| langage-naturel-anglais | après | 0,233333 | 0,175000 | 0,600000 | 0,311175 | 0,130000 | 0,333333 | 0,637500 | 0,339707 |
| langage-naturel-francais | avant | 0,366667 | 0,330238 | 0,633333 | 0,437851 | 0,210000 | 0,598810 | 0,683333 | 0,518699 |
| langage-naturel-francais | après | 0,366667 | 0,330238 | 0,633333 | 0,437851 | 0,210000 | 0,598810 | 0,683333 | 0,518138 |
| contenu-au-dela-de-la-fenetre | avant | 0,166667 | 0,325000 | 0,250000 | 0,242456 | 0,090000 | 0,533333 | 0,298611 | 0,318196 |
| contenu-au-dela-de-la-fenetre | après | 0,166667 | 0,325000 | 0,250000 | 0,242456 | 0,090000 | 0,533333 | 0,298611 | 0,317165 |
| ensemble | avant | 0,240000 | 0,386048 | 0,486667 | 0,400070 | 0,112000 | 0,513095 | 0,513889 | 0,438324 |
| ensemble | après | 0,240000 | 0,386048 | 0,496667 | 0,403534 | 0,112000 | 0,513095 | 0,523889 | 0,440239 |

- Les familles `identifiant-exact` et `fichier-hors-java-et-markdown` sont identiques à six décimales.
- Mesure croisée (ancien et nouveau code, ancien et nouveau contenu du dépôt) : tout l'écart vient du code, le contenu ajouté ne déplace aucune valeur.
- [Écart] Deux ndcg@10 baissent à cause du pliage. `contenu-au-dela-de-la-fenetre` perd 0,001031 et reste sous la référence (0,318471), où il était déjà au point de départ (0,318196). `langage-naturel-francais` perd 0,000561 et reste au-dessus de la sienne (0,513223).
- Cause, requête par requête : pour la première famille, `docs/developer/release-and-recovery.md` passe du rang 8 au rang 10, son score lexical de 0,27160 à 0,26705, derrière deux fichiers à 0,002 près. Pour la seconde, `docs/developer/large-scale-search.md` passe du rang 9 au rang 10 derrière un ADR que le pliage rapproche de la requête.
- Essai, non retenu : ne pas plier un jeton d'une seule lettre rend 0,318196 à la première famille sans changer les autres familles. La baisse vient donc de `à`, confondu avec `a`. Cette exception contredit l'exigence « La casse et les signes diacritiques ne distinguent pas deux termes ».
- Essai, non retenu : retirer les mots vides de la requête lexicale porte cette famille à 0,374096, mais le français descend à 0,511037, sous sa référence ; ce changement est hors du périmètre.
- [Décision du pilote, 25/12/2026] Le change est gardé : la baisse de `contenu-au-dela-de-la-fenetre` découle de l'exigence sur les signes diacritiques, et les autres écarts à la référence sont des hausses. La référence versionnée reçoit les valeurs qui montent ; aucune n'est abaissée. `mrr@10` et `ndcg@10` de `contenu-au-dela-de-la-fenetre` y gardent leur valeur : la mesure à la demande échoue sur ces deux lignes.
- Le refus d'un index d'une autre version, la forme composée des identifiants et le tri des ex æquo par Lucene ne déplacent aucun rang du corpus (26/12/2026).

### Coût d'indexation (25/12/2026, même poste, autres travaux en cours)

| Mesure | Code de départ | Code du change |
|---|---|---|
| Reconstruction lexicale de 903 fichiers du dépôt, contenu déjà redigé, 4 processus alternés de 10 relevés : médiane (quartiles ; extrêmes) | 1 555 ms (1 431 à 1 719 ; 1 207 à 2 330) | 1 455 ms (1 349 à 1 578 ; 1 214 à 1 893) |
| Taille de l'index lexical de ces fichiers | 3 329 956 octets | 3 292 662 octets |
| Banc « Lucene lifecycle », profil `ci`, petite écriture lexicale, p50 des 3 passes | 167 ; 152 ; 158 ms | 176 ; 266 ; 177 ms |
| Même banc, recherche lexicale par lecteur en cache, p50 des 3 passes | 0,85 ; 0,87 ; 0,97 ms | 0,78 ; 0,84 ; 0,82 ms |
| Banc « Scanner Corpus », profil `ci`, `scanMs` des 3 passes | 25 346 ; 22 714 ; 30 483 ms | 24 324 ; 38 823 ; 24 830 ms |

- La dispersion dépasse l'écart entre les deux codes pour la reconstruction : aucun surcoût n'y est visible. La petite écriture est plus lente dans les trois passes du nouveau code, avec trop peu de passes et trop de bruit pour conclure.
- Le banc « Lucene lifecycle » respecte son budget dans les six passes. Le banc « Scanner Corpus » dépasse le sien (5 000 ms) dans les six passes, code de départ compris : ce poste ne peut pas le prouver. Ce banc mesure le scan et n'exécute pas l'analyse lexicale.
- Contrôle de version à la lecture, forme composée et tri des ex æquo par Lucene (26/12/2026, banc « Lucene lifecycle », profil `ci`, 4 passes alternées) : p50 d'une recherche par lecteur en cache de 0,71 ms (0,55 à 0,89) avant, 0,94 ms (0,48 à 0,99) après ; par opération ponctuelle, 9,0 ms (7,1 à 11,0) et 10,6 ms (7,1 à 10,9). Les plages se recouvrent ; un surcoût de l'ordre de 0,2 ms par recherche n'est pas exclu. Il est accepté pour un ordre stable à la limite.

## Compatibilité, migration et retour arrière

- Montée : à l'ouverture de la base, tous les projets passent à `NOT_INDEXED` ; l'utilisateur relance `index`. La note de version et `docs/user/` le disent.
- Retour arrière : V026 ne change pas le schéma et `SchemaMigrator.migrate` ne contrôle pas une version supérieure ; un binaire antérieur ouvre donc la base, sans contrôler la version d'analyse. Restaurer `NEXUS_HOME` ou reconstruire avec `--rebuild` (`docs/developer/release-and-recovery.md`, « Mise à niveau V026 »).
- Note de version : le dépôt n'a pas de fichier de notes ; l'avis de réindexation est dans `docs/user/quickstart.md` (« Après une mise à jour de NEXUS »).

## Décisions

- [Décision] Pliage écrit dans le cœur. Cherché : JDK 21 (`java.text.Normalizer`, présent) ; `lucene-core` 10.6.1 (`pom.xml:45`) : `TokenFilter`, `StandardTokenizer`, `LowerCaseFilter` présents, pas de filtre de pliage ; `ASCIIFoldingFilter` vit dans `lucene-analysis-common`, absent de `core/pom.xml:32-37`. Un filtre d'une trentaine de lignes évite une dépendance, son entrée au SBOM et sa veille Dependabot.
- [Décision] Repli séquentiel plutôt que `minimumShouldMatch(1)` permanent : garder deux termes exigés quand ils existent préserve la précision actuelle des requêtes longues.
- [Décision] Aucun ADR : DATA-0074 couvre déjà la reconstruction d'un dérivé incompatible, BE-0071 le score composé ; l'analyse du texte est un détail de `LuceneSearchIndex`.
- Alternative écartée : analyseur par langue (détection de la langue du document). Elle rendrait le classement dépendant d'une détection probabiliste, contraire à l'invariant de déterminisme explicable.

## Risques / Compromis

- [Risque] Le pliage fusionne deux identifiants distincts par leurs accents → rare dans le code ; le champ `symbol_exact` non analysé (`LuceneSearchIndex.java:277`) garde la forme exacte.
- [Risque] Le repli rend des résultats peu pertinents sur une requête longue dont un mot courant est seul présent → le repli est signalé par une raison, et le classement composé pondère toujours par les autres signaux.
- [Risque] Réindexation obligatoire de tous les projets → annoncée en note de version.

## Stratégie de vérification

- Tests ajoutés : `DiacriticFoldingFilterTest`, cas d'accents, de repli et de version dans `LuceneSearchIndexTest`, `SchemaMigratorLexicalAnalysisUpgradeTest`, index restauré dans `ProjectIndexingPublicationTest`, refus d'une autre version puis reprise dans `NexusApplicationLexicalVersionTest`, raison du repli dans `SearchServiceIntegrationTest`, `FederatedSearchServiceIntegrationTest` et `SemanticHybridContextRankerTest`.
- Tests existants à garder verts : `LuceneSearchIndexTest`, `LuceneSearchIndexSessionTest`, `LuceneFileSearchStrategyLocaleTest`, `GoldenSearchCorpusTest`, `FederatedGoldenSearchCorpusTest`, tests de parité des adaptateurs.
- Diagrammes : `scripts/openspec/check-mermaid.mjs`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `lexical-text-analysis › La casse et les signes diacritiques ne distinguent pas deux termes` | Requête sans accent, document accentué ; Requête accentuée, document sans accent ; Chemin accentué ; Caractère sans décomposition ; Identifiant en forme décomposée | Composants, Modèle de domaine | 2.1, 2.2, 2.3, 2.4 | `DiacriticFoldingFilterTest`, `LuceneSearchIndexTest` |
| `lexical-text-analysis › Une requête de plusieurs termes sans document à deux termes retombe sur un terme` | Un seul terme existe dans le projet ; Un document contient deux termes ; Aucun terme n'existe | Activité, Séquence | 3.1, 3.2 | `LuceneSearchIndexTest` |
| `lexical-text-analysis › Le repli à un terme est expliqué` | Résultat du repli ; Résultat sans repli | Contrats d'interface | 3.3 | `SearchServiceIntegrationTest` |
| `lexical-text-analysis › Un projet indexé avec une autre version d'analyse n'est pas servi` | Projet indexé avant la mise à jour ; Réindexation après la mise à jour | États, Persistance et intégrité | 1.2 | `SchemaMigratorLexicalAnalysisUpgradeTest` |
| `lexical-text-analysis › Un projet indexé avec une autre version d'analyse n'est pas servi` | Index restauré d'une autre version ; Index à la version courante | Modèle de domaine | 1.3 | `ProjectIndexingPublicationTest` |
| `lexical-text-analysis › Un projet indexé avec une autre version d'analyse n'est pas servi` | Lecture d'un index d'une autre version | Séquence, Erreurs et reprise | 1.4 | `NexusApplicationLexicalVersionTest` |

### Lignes de matrice

À l'archivage, avec la spec de référence, le pilote ajoute à `docs/developer/openspec-traceability.md` la ligne de page durable et la section ci-dessous. Marqueurs à remplacer : `PAGE` par un lien de texte `docs/developer/search-ranking.md` et `VUE` par un lien de texte `search-ranking.md#openspec-lexical-text-analysis`, tous deux vers `search-ranking.md#openspec-lexical-text-analysis` ; `ARCHIVE` par le nom du dossier archivé.

```text
| `lexical-text-analysis` | PAGE |

## lexical-text-analysis

| Exigence | Scénario | Vue ou conception | Tâche | Test ou preuve | Statut |
|---|---|---|---|---|---|
| La casse et les signes diacritiques ne distinguent pas deux termes | Requête sans accent, document accentué | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#anUnaccentedQueryFindsTheAccentedDocument | couvert |
| La casse et les signes diacritiques ne distinguent pas deux termes | Requête accentuée, document sans accent | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#anAccentedQueryFindsTheUnaccentedDocumentWhateverTheCase | couvert |
| La casse et les signes diacritiques ne distinguent pas deux termes | Chemin accentué | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#anUnaccentedQueryFindsTheAccentedPath | couvert |
| La casse et les signes diacritiques ne distinguent pas deux termes | Caractère sans décomposition | VUE | ARCHIVE › 2.3 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#aCharacterWithoutDecompositionIsNotFolded<br>core/src/test/java/com/nexus/search/lucene/DiacriticFoldingFilterTest.java#keepsCharactersWithoutCanonicalDecomposition | couvert |
| La casse et les signes diacritiques ne distinguent pas deux termes | Identifiant en forme décomposée | VUE | ARCHIVE › 2.4 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#aDecomposedIdentifierIsSplitLikeItsComposedForm | couvert |
| Une requête de plusieurs termes sans document à deux termes retombe sur un terme | Un seul terme existe dans le projet | VUE | ARCHIVE › 3.2 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#fallsBackToOneTermWhenNoDocumentHoldsTwo | couvert |
| Une requête de plusieurs termes sans document à deux termes retombe sur un terme | Un document contient deux termes | VUE | ARCHIVE › 3.2 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#doesNotFallBackWhenADocumentHoldsTwoTerms | couvert |
| Une requête de plusieurs termes sans document à deux termes retombe sur un terme | Aucun terme n'existe | VUE | ARCHIVE › 3.2 | core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest.java#returnsNothingWhenNoTermExists | couvert |
| Le repli à un terme est expliqué | Résultat du repli | VUE | ARCHIVE › 3.3 | core/src/test/java/com/nexus/search/SearchServiceIntegrationTest.java#explainsTheFallbackToASingleTerm<br>core/src/test/java/com/nexus/search/FederatedSearchServiceIntegrationTest.java#theFallbackIsDecidedAndExplainedPerProject | couvert |
| Le repli à un terme est expliqué | Résultat sans repli | VUE | ARCHIVE › 3.3 | core/src/test/java/com/nexus/search/SearchServiceIntegrationTest.java#doesNotExplainAFallbackWhenADocumentHoldsTwoTerms | couvert |
| Un projet indexé avec une autre version d'analyse n'est pas servi | Projet indexé avant la mise à jour | VUE | ARCHIVE › 1.2 | core/src/test/java/com/nexus/persistence/sqlite/SchemaMigratorLexicalAnalysisUpgradeTest.java#refusesAProjectIndexedBeforeV026ThenRebuildsIt | couvert |
| Un projet indexé avec une autre version d'analyse n'est pas servi | Réindexation après la mise à jour | VUE | ARCHIVE › 1.2 | core/src/test/java/com/nexus/persistence/sqlite/SchemaMigratorLexicalAnalysisUpgradeTest.java#refusesAProjectIndexedBeforeV026ThenRebuildsIt<br>core/src/test/java/com/nexus/index/ProjectIndexingPublicationTest.java#anIndexRestoredWithoutAnalysisVersionIsRebuiltByAnIncrementalIndexing | couvert |
| Un projet indexé avec une autre version d'analyse n'est pas servi | Index restauré d'une autre version | VUE | ARCHIVE › 1.3 | core/src/test/java/com/nexus/index/ProjectIndexingPublicationTest.java#anIndexRestoredWithoutAnalysisVersionIsRebuiltByAnIncrementalIndexing | couvert |
| Un projet indexé avec une autre version d'analyse n'est pas servi | Lecture d'un index d'une autre version | VUE | ARCHIVE › 1.4 | core/src/test/java/com/nexus/application/NexusApplicationLexicalVersionTest.java#aReadyProjectWithAnotherVersionIsRefusedThenServedAfterIndexing<br>core/src/test/java/com/nexus/application/NexusApplicationLexicalVersionTest.java#aCommandLineApplicationRefusesTheSameIndex | couvert |
| Un projet indexé avec une autre version d'analyse n'est pas servi | Index à la version courante | VUE | ARCHIVE › 1.3 | core/src/test/java/com/nexus/index/ProjectIndexingPublicationTest.java#anIndexAtTheCurrentAnalysisVersionIsNotRewrittenWithoutChange | couvert |
```

## Questions ouvertes

Racinisation : mesurée à la tâche 5.1, hors de ce change. Le relevé est rendu au mainteneur, qui décide d'un change dédié ou de l'abandon.

Branche de mesure locale `mesure/racinisation`, sur le code de ce change : `lucene-analysis-common` 10.6.1, `FrenchLightStemFilter` ou `FrenchMinimalStemFilter`, puis `EnglishMinimalStemFilter`, avant le pliage, sur le champ `content` seul. Contenu du dépôt au commit de code de ce change.

| Famille | Variante | mrr@3 | ndcg@3 | rappel@10 | mrr@10 | ndcg@10 |
|---|---|---|---|---|---|---|
| langage-naturel-anglais | sans racinisation | 0,600000 | 0,311175 | 0,333333 | 0,637500 | 0,339707 |
| langage-naturel-anglais | française légère | 0,600000 | 0,305031 | 0,333333 | 0,637500 | 0,336685 |
| langage-naturel-anglais | française minimale | 0,600000 | 0,311175 | 0,333333 | 0,637500 | 0,340599 |
| langage-naturel-anglais | française légère, mots vides retirés de la requête | 0,600000 | 0,305031 | 0,333333 | 0,637500 | 0,336685 |
| langage-naturel-francais | sans racinisation | 0,633333 | 0,437851 | 0,598810 | 0,683333 | 0,518138 |
| langage-naturel-francais | française légère | 0,650000 | 0,443995 | 0,598810 | 0,700000 | 0,530473 |
| langage-naturel-francais | française minimale | 0,650000 | 0,443995 | 0,598810 | 0,700000 | 0,530473 |
| langage-naturel-francais | française légère, mots vides retirés de la requête | 0,700000 | 0,467459 | 0,638810 | 0,725000 | 0,561058 |
| contenu-au-dela-de-la-fenetre | sans racinisation | 0,250000 | 0,242456 | 0,533333 | 0,298611 | 0,317165 |
| contenu-au-dela-de-la-fenetre | française légère | 0,283333 | 0,273114 | 0,433333 | 0,295833 | 0,293934 |
| contenu-au-dela-de-la-fenetre | française minimale | 0,283333 | 0,273114 | 0,533333 | 0,305833 | 0,321947 |
| contenu-au-dela-de-la-fenetre | française légère, mots vides retirés de la requête | 0,300000 | 0,281142 | 0,633333 | 0,352500 | 0,379332 |
| ensemble | sans racinisation | 0,496667 | 0,403534 | 0,513095 | 0,523889 | 0,440239 |
| ensemble | française légère | 0,506667 | 0,409665 | 0,493095 | 0,526667 | 0,437455 |
| ensemble | française minimale | 0,506667 | 0,410894 | 0,513095 | 0,528667 | 0,443841 |
| ensemble | française légère, mots vides retirés de la requête | 0,520000 | 0,415964 | 0,541095 | 0,543000 | 0,460652 |

- `identifiant-exact` et `fichier-hors-java-et-markdown` ne changent dans aucune variante.
- La variante légère améliore le français mais fait baisser `contenu-au-dela-de-la-fenetre` (rappel@10 et ndcg@10) et l'anglais (ndcg).
- La variante minimale ne fait baisser aucune valeur de ce relevé par rapport au code du change ; `contenu-au-dela-de-la-fenetre` repasse au-dessus de la référence versionnée. Sur 50 requêtes, l'écart tient à quelques rangs.
- [Proposition] Étudier la variante minimale dans un change dédié, avec sa dépendance et une nouvelle version d'analyse.
