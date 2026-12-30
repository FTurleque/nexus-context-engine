# Design

**Profil :** complet (changement architectural).

## Contexte

- [Existant vérifié] `com.nexus.security` contient 23 classes. Les 12 classes de redaction ne référencent aucun autre type du package. Une seule classe qui reste, `PublicDiagnosticPolicy`, utilise le redacteur : le découpage ne crée pas de cycle.
- [Existant vérifié] ARCH-0092 associe chaque package à ses dépendances permises. `CoreArchitectureTest.adrTableMatchesTheDependencyMatrix` exige l'égalité entre son tableau et `CoreDependencyMatrix`.
- [Existant vérifié] `SearchService` accepte un `GraphCandidateEnricher` dans un constructeur que la production n'appelle pas (`core/src/main/java/com/nexus/search/SearchService.java:28-33`). C'est la seule raison de l'arête `search` → `ranking.graph`.
- [Existant vérifié] `DefaultContextBuilder.java:222-241` complète les métadonnées, retire la requête, filtre tous les textes par `PublicDiagnosticPolicy.metadata`, puis remet la requête. `PublicContextPolicy.java:42-50` refait ce filtrage à la sortie.
- [Existant vérifié] `IndexRepository` promet des lectures bornées dans sa Javadoc (`core/src/main/java/com/nexus/index/IndexRepository.java:8-12`). Quatre méthodes la contredisent.

## Objectifs / Hors objectifs

**Objectifs :**

- Une seule définition pour chaque règle de catégorie (`structural-relation-graph › Un voisin du graphe garde la nature de son fichier`).
- Des erreurs reconnues par leur type (`project-indexing-pipeline › Un export MINOS trop gros est un argument invalide`, `query-parameter-normalization › Une requête trop longue est reconnue par le type de l'erreur`).
- Un package de redaction fermé (`core-package-boundaries › La redaction des secrets forme un package fermé`).
- Des métadonnées vérifiées par le compilateur (`public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique`).

**Hors objectifs :**

- Changer une politique de redaction, un classement ou un format persistant.
- Remplacer tous les `Map` internes : seules les métadonnées de contexte sont visées.

## Composants et responsabilités

| Composant | Rôle après le changement |
|---|---|
| `FileCategory` (`com.nexus.index`) | Dit si sa catégorie entre dans la recherche générique, par un `switch` exhaustif sans `default`. |
| `CandidateType` (`com.nexus.search.candidate`) | Donne le type d'un candidat fichier à partir d'une `FileCategory`. |
| `SqliteIndexSql` | Porte la liste SQL des genres de type, lue par les trois requêtes de `SqliteGraphQueries` (`:67`, `:85`, `:156`). La quatrième copie disparaît avec `findTypeOwners`. |
| `ExternalIndexTooLargeException` (`com.nexus.index`, cible) | `IOException` levée quand un export externe dépasse sa borne de transport. |
| `OversizedQueryException` (`com.nexus.search`, cible) | `IllegalArgumentException` levée par `QueryPolicy`. |
| `com.nexus.security.redaction` (cible) | Les 12 classes de redaction. Trois publiques : `SensitiveContentRedactor`, `RedactedText`, `OversizedSecretException`. |
| `ContextMetadata`, `FederatedContextMetadata` (`com.nexus.context`, cible) | Métadonnées internes typées des deux bundles. |
| `ContextMetadataProjection` (`com.nexus.exposure`) | Copie les records internes vers les records publics, sans réflexion. |

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Qui produit, filtre et projette les métadonnées de contexte ? | Contexte, Sécurité et sortie publique, Adaptateurs | `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` | `docs/developer/architecture-implementation.md#openspec-core-package-boundaries` |
| Séquence nominale et erreurs | UML | Comment un dépassement de borne devient-il un code de sortie ou une réponse HTTP ? | Composition et CLI, Intelligence de code externe, Adaptateurs | `project-indexing-pipeline › Un export MINOS trop gros est un argument invalide`, `query-parameter-normalization › Une requête trop longue est reconnue par le type de l'erreur` | `docs/developer/indexing-pipeline.md`, `docs/developer/query-size-policy.md` |
| Domaine | UML | Quels records remplacent les maps de métadonnées ? | Contexte, Sécurité et sortie publique | `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` | `docs/developer/architecture-implementation.md#openspec-core-package-boundaries` |
| États | UML | Non applicable : aucun cycle de vie ne change ; les métadonnées sont des valeurs immuables. | | | |
| Persistance | entité-relation | Non applicable : aucune table ni index SQLite ne change ; quatre lectures disparaissent. | | | |
| Packages | organigramme | Quelles arêtes de la matrice changent ? | Sécurité et sortie publique, Contexte, Recherche et classement, Projets et indexation | `core-package-boundaries › La redaction des secrets forme un package fermé` | `docs/architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md` (tableau) |
| Activité | organigramme | Non applicable : la règle de catégorie tient dans le tableau de la section « Modèle de domaine et invariants ». | | | |
| Cas d'utilisation | organigramme | Non applicable : aucun acteur, commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe n'est ajouté ; l'export MINOS garde son format. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph contexte["Contexte (com.nexus.context)"]
        build["ContextBuildMetadata"]
        builder["DefaultContextBuilder"]
        fed["FederatedContextService"]
        meta["ContextMetadata et FederatedContextMetadata (cible)"]
    end
    subgraph sortie["Sécurité et sortie publique"]
        policy["PublicContextPolicy"]
        diag["PublicDiagnosticPolicy"]
        projection["ContextMetadataProjection"]
        output["PublicOutput, records publics"]
    end
    subgraph canaux["Adaptateurs et CLI"]
        clients["CLI JSON, REST, MCP"]
    end
    build -->|construit| meta
    fed -->|construit| meta
    builder -->|filtre les textes par| diag
    policy -->|filtre les textes par| diag
    policy -->|rend un bundle filtré| projection
    projection -->|lit| meta
    projection -->|copie vers| output
    output --> clients
```

Exigence : `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique`.

### Vue des packages (organigramme)

```mermaid
flowchart LR
    context["context"]
    skill["context.source.skill"]
    source["context.source"]
    exposure["exposure"]
    index["index"]
    service["index.service"]
    lucene["search.lucene"]
    semantic["search.semantic"]
    graphpkg["ranking.graph"]
    search["search"]
    security["security"]
    redaction["security.redaction (cible)"]
    context -->|ajoutée| redaction
    skill -->|ajoutée| redaction
    exposure -->|ajoutée| redaction
    exposure -->|ajoutée| source
    index -->|ajoutée| redaction
    service -->|ajoutée| redaction
    lucene -->|ajoutée| redaction
    semantic -->|remplace security| redaction
    security -->|ajoutée| redaction
    search -.->|retirée| graphpkg
```

Trait plein : arête ajoutée ; pointillé : arête retirée. Hormis `search.semantic`, chaque package garde aussi son arête vers `security`. `application`, la composition, reçoit l'arête avec toutes les autres.

## Modèle de domaine et invariants

Règle de catégorie, écrite une fois :

| `FileCategory` | Recherche générique | `CandidateType` d'un fichier |
|---|---|---|
| SOURCE, RESOURCE, OTHER | oui | FILE |
| TEST | oui | TEST |
| DOCUMENTATION | oui | DOCUMENTATION |
| INSTRUCTION, AGENT_PROFILE, SKILL | non | sans objet |

- Le `switch` n'a pas de `default` : une catégorie ajoutée ne compile pas tant que la règle ne la traite pas.
- `index` ne dépend pas de `search` (`core-package-boundaries › Le modèle et les ports d'indexation ne dépendent pas de la recherche`). L'éligibilité est donc sur `FileCategory`, la correspondance sur `CandidateType`.

```mermaid
classDiagram
    class ContextBundle {
        +List~ContextItem~ items
        +ContextMetadata metadata
    }
    class ContextMetadata {
        +String query
        +CandidateCounts candidates
        +InstructionUsage instructions
        +SkillUsage skills
        +GitUsage git
        +SelectionTotals selection
        +ContextWork work
        +filtered(PublicDiagnosticPolicy, String) ContextMetadata
    }
    class FederatedContextBundle {
        +FederatedContextMetadata metadata
    }
    class FederatedContextMetadata {
        +ProjectBudgets budgets
        +RefillTotals refill
        +ContextWork work
        +GitCacheStatistics gitContextCache
        +filtered(PublicDiagnosticPolicy) FederatedContextMetadata
    }
    class ContextWork {
        +discoveryLimits
        +discoveryWork
        +materializationLimits
        +materializationWork
    }
    class ContextMetadataProjection {
        +context(ContextMetadata) PublicContextMetadata
        +federated(FederatedContextMetadata) PublicFederatedMetadata
    }
    ContextBundle *-- ContextMetadata
    FederatedContextBundle *-- FederatedContextMetadata
    ContextMetadata *-- ContextWork
    FederatedContextMetadata *-- ContextWork
    ContextMetadataProjection ..> ContextMetadata
    ContextMetadataProjection ..> FederatedContextMetadata
```

Diagramme de classes UML. Les noms des sous-records sont une [Proposition] ; leur regroupement est une [Décision], pour qu'aucun constructeur n'ait 50 paramètres. `PublicContextMetadata` et `PublicFederatedMetadata` abrègent `PublicOutput.ContextMetadata` et `PublicOutput.FederatedContextMetadata`, qui ne changent pas.

Invariants :

- Les records refusent `null`, sauf le cache Git, absent hors `explain` ou sans statistiques.
- Les collections sont copiées à la construction. Un ordre visible vient d'une liste ou d'une map triée.
- Chaque texte produit par NEXUS passe par le filtre public. La requête du client reste séparée et n'est pas filtrée, comme aujourd'hui.

## Traitements et interactions

### Export MINOS trop gros (diagramme de séquence UML)

```mermaid
sequenceDiagram
    actor U as Utilisateur
    participant Cli as NexusCli
    participant App as NexusApplication
    participant Reader as MinosPayloadReader
    U->>Cli: minos-import, export sur stdin
    Cli->>App: readMinosPayload(input)
    App->>Reader: lecture bornée
    alt au plus 134 217 728 octets
        Reader-->>App: texte
        App-->>Cli: texte, puis import
        Cli-->>U: code 0
    else au moins un octet de plus
        Reader-->>Cli: ExternalIndexTooLargeException
        Cli-->>U: message du cœur, code 2
    else lecture en échec
        Reader-->>Cli: autre IOException
        Cli-->>U: cause filtrée, code 1
    end
```

L'exception est traitée dans `NexusCli.execute`, à côté d'`IllegalArgumentException`. Un dépassement détecté pendant l'import, après la lecture, suit ainsi la même règle. Exigence : `project-indexing-pipeline › Un export MINOS trop gros est un argument invalide`.

### Requête trop longue sur REST (diagramme de séquence UML)

```mermaid
sequenceDiagram
    actor C as Client REST
    participant R as NexusResource
    participant Q as QueryPolicy
    participant M as IllegalArgumentExceptionMapper
    C->>R: recherche(query)
    R->>Q: normalize(query)
    alt au plus 16 384 octets
        Q-->>R: requête normalisée
        R-->>C: 200
    else au-delà
        Q-->>M: OversizedQueryException
        M-->>C: 400 bad_request, limite et taille
    else autre argument invalide
        Q-->>M: IllegalArgumentException
        M-->>C: 400 bad_request, Requête invalide
    end
```

Exigence : `query-parameter-normalization › Une requête trop longue est reconnue par le type de l'erreur`.

### Construction et sortie d'un contexte (diagramme de séquence UML)

```mermaid
sequenceDiagram
    participant B as DefaultContextBuilder
    participant M as ContextBuildMetadata
    participant P as PublicContextPolicy
    participant J as ContextMetadataProjection
    participant S as CLI, REST ou MCP
    B->>M: étapes du contexte et budgets
    M-->>B: ContextMetadata complet
    B->>B: filtre les textes, garde la requête
    B-->>P: ContextBundle
    P->>P: filtre de nouveau, pose la requête du client
    alt cache Git présent
        P->>J: métadonnées avec cache
        J-->>S: ExplainedContextMetadata
    else cache Git absent
        P->>J: métadonnées sans cache
        J-->>S: StandardContextMetadata
    end
```

`FederatedContextService` lit le cache Git du contexte local par son champ, au lieu de la clé `gitContextCache` (`FederatedContextService.java:191`).

## États et transitions

Sans objet : aucun état persistant ou de session ne change.

## Contrats d'interface

| Contrat | Avant | Après |
|---|---|---|
| CLI, `minos-import` au-delà de 128 Mio | code 1 | code 2, message « L'export MINOS dépasse la limite de transport de 128 Mio » |
| CLI, code 0, 1, 2 | ARCH-0085 | inchangé |
| REST, requête trop longue | 400, message mesuré | identique |
| MCP, requête trop longue | message de l'exception, filtré | identique ; MCP choisit déjà par type |
| `metadata` | 49 clés, plus le cache Git sous `explain` | identiques |
| Candidat documentation atteint par le graphe | type FILE | type DOCUMENTATION |

Effet du dernier point : avec `requestedSources` limité à FILE, un tel fichier n'est plus retenu ; avec DOCUMENTATION, il l'est. Le compteur `documentationCandidates` le compte.

## Persistance et intégrité

Aucune migration. `IndexRepository` perd quatre lectures ; leurs requêtes SQL quittent `SqliteFileQueries` et `SqliteRelationQueries`. La fixture de test les reprend avec le même tri.

## Transactions, concurrence et idempotence

Aucun changement : les records sont immuables, les exceptions sont levées avant l'ouverture d'une session d'écriture.

## Sécurité et isolation

- Le déplacement ne change ni motif, ni borne, ni version de politique. Les tests de redaction gardent leurs valeurs attendues.
- La visibilité est resserrée : les neuf scanners restent invisibles hors de leur package.
- Risque de typage : un texte ajouté au record mais oublié par le filtre sortirait avec un chemin absolu. Un test remplit chaque texte du record avec la racine du projet et vérifie qu'aucun ne sort.
- Supprimer le constructeur qui passe `null` ferme la voie d'une recherche sémantique sans contrôle de provenance.

## Erreurs et reprise

- Les deux exceptions gardent le type parent d'aujourd'hui. Un appelant qui attrape `IOException` ou `IllegalArgumentException` fonctionne sans changement.
- Le message reste construit par le cœur. Aucun adaptateur ne le relit.

## Observabilité

Rien de nouveau. Les messages d'erreur et les diagnostics publics restent les mêmes.

## Performance et mesure

Aucun effet attendu. La projection perd la réflexion ; ce gain n'est pas un objectif et n'est pas mesuré.

## Compatibilité, migration et retour arrière

- Un index existant reste valide : ni la politique de redaction, ni le schéma, ni l'empreinte ne changent.
- Un script qui attend le code 1 pour un export MINOS trop gros verra 2, comme ARCH-0085 le décrit pour un argument invalide.
- Retour arrière : annuler les commits. Le déplacement est dans son propre commit, donc annulable seul tant que rien ne s'appuie dessus.

## Décisions

- [Décision] Déplacer la redaction dans `com.nexus.security.redaction`, sans autre découpage. Écartés : extraire aussi le stockage privé (plus de fichiers touchés, aucun constat ne le demande) ; laisser le package entier (le constat reste ouvert).
- [Décision] Mettre à jour le tableau d'ARCH-0092 et sa ligne sur les fondations, sans nouvel ADR. L'ADR le prévoit : « Déclarer toute nouvelle dépendance dans `CoreDependencyMatrix` et dans ce tableau », et une dépendance superflue est retirée à la revue. Sa décision, une matrice fermée vérifiée par un test, ne change pas.
- [Décision] Isoler le déplacement dans un commit fait par `git mv`. Il touche environ 48 fichiers : 12 classes et 7 fichiers de test déplacés, 13 classes et 5 tests dont seul l'import change, la matrice, l'ADR et 9 documents ou scripts. Un relecteur le contrôle avec `git diff -M --stat` : chaque fichier Java déplacé doit être un renommage, et le reste du diff ne contenir que des lignes `package`, `import` ou des chemins.
- [Décision] Deux exceptions propres à leur domaine. Écartés : un code d'erreur dans une exception commune (rien d'autre ne le demande) ; une constante de message partagée (elle laisse l'erreur reconnue par son texte).
- [Décision] Reconnaître la requête trop longue par une sous-classe d'`IllegalArgumentException`. Un nouveau mapper REST serait plus long pour la même réponse.
- [Décision] Fabriques de test publiques, dans les sources de test du package de la classe. Elles appellent le constructeur public avec des valeurs par défaut. Précédent : la fabrique de test du service d'indexation. Écarté : garder des constructeurs de package, car beaucoup de tests sont dans un autre package.
- [Décision] Records imbriqués par famille plutôt qu'un record à plat. Écarté : un builder, qui laisserait de nouveau oublier une valeur sans erreur de compilation.
- [Décision] Ajouter l'arête `exposure` → `context.source` à la matrice et à ARCH-0092. Sans réflexion, `ContextMetadataProjection` nomme les records de bornes et de travail de la découverte (`ContextDiscoveryLimits`, `ContextDiscoveryBudget.Snapshot`), qui sont dans ce package. Écarté : les recopier dans `context`, ce qui ferait deux définitions des mêmes compteurs.
- [Décision] Répartir le plancher de `com.nexus.security` (93 % / 88 %) entre les deux packages : 97 % / 90 % pour `security.redaction`, 83 % / 76 % pour le reste. La couverture reste stable en lignes (0,1 point de moins au plus) et progresse en branches : sous Windows, 115 à 117 lignes manquées selon le passage, contre 115 avant, et 297 branches au lieu de 308. Respecter les deux planchers impose au moins 93,65 % des lignes ((0,83 × 644 + 0,97 × 2 051) / 2 695) et 88,41 % des branches ((0,76 × 357 + 0,90 × 2 784) / 3 141) de l'ensemble, donc plus que l'ancien plancher commun.
- [Décision] Aucune bibliothèque ajoutée. Un générateur de copie entre records ajouterait une dépendance pour quatre méthodes ; les records et les `switch` du JDK suffisent.

## Risques / Compromis

- Conflits avec d'autres branches pendant le déplacement → livrer ce groupe seul, après toute évolution en cours de la politique de redaction.
- Un chemin codé en dur dans un contrat ou une fixture casse après `git mv` → `git grep` de l'ancien chemin et du nom qualifié avant de committer. Les documents datés gardent l'ancien chemin.
- Des doubles de test construits avec `Map.of()` ne compilent plus dans le cœur et les deux adaptateurs → une fixture neutre partagée, puis des valeurs explicites là où le test les lit.
- Une copie champ par champ peut intervertir deux compteurs du même type → la référence JSON utilise une valeur différente par clé.

## Stratégie de vérification

- Enregistrer la référence JSON avant toute modification des métadonnées.
- Bornes testées à N et N+1 : 134 217 728 et 134 217 729 octets par un flux généré ; l'entrée n'est pas un tableau de 128 Mio, mais la lecture accumule l'export accepté en mémoire ; 16 384 et 16 385 octets.
- Un test par réflexion compte les constructeurs publics sur une liste fermée de neuf classes.
- La matrice de dépendances génère d'elle-même la fixture négative du nouveau package.

## Traçabilité

| Exigence | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `core-package-boundaries › La redaction des secrets forme un package fermé` | Dépendance sortante | Vue des packages | 1.2 | `CoreArchitectureTest`, fixture générée par `DependencyMatrixFixtures`, test non écrit |
| idem | Scanner interne | Composants | 1.1 | compilation, visibilité de package |
| idem | Déplacement sans effet | Sécurité et isolation | 1.1 | `SensitiveContentRedactorTest`, `SecretRedactionProbeTest`, existants |
| `› Les services du cœur n'ont qu'un constructeur public` | Constructeur ajouté pour un test | Décisions | 5.4 | `CoreConstructorSurfaceTest`, test non écrit |
| idem | Dépôt d'index absent | Sécurité et isolation | 5.2 | `SemanticSearchStrategyTest`, test non écrit |
| idem | Composition de production | Composants | 5.3 | `NexusApplicationSemanticConfigurationTest`, `NexusApplicationDeepJavaTrustTest`, existants |
| `project-indexing-pipeline › Un export MINOS trop gros est un argument invalide` | Export à la borne | Séquence export MINOS | 3.1 | `MinosPayloadTransportBoundTest`, cas non écrit |
| idem | Export au-delà de la borne | Séquence export MINOS | 3.2 | test CLI non écrit |
| idem | Lecture en échec | Séquence export MINOS | 3.2 | test CLI non écrit |
| `› Le port canonique ne lit pas tous les symboles ni toutes les relations d'un projet` | Surface du port | Persistance et intégrité | 4.2 | test de surface non écrit |
| idem | Contenu persisté vérifié par un test | Persistance et intégrité | 4.1 | `SqliteIndexWriteSessionTest` et tests listés en 4.1, à adapter |
| `query-parameter-normalization › Une requête trop longue est reconnue par le type de l'erreur` | Requête à la borne | Séquence requête REST | 3.3 | `QueryPolicyTest`, cas à vérifier |
| idem | Requête au-delà de la borne | Séquence requête REST | 3.4 | `ExceptionMapperDisclosureTest`, à étendre |
| idem | Message imité | Séquence requête REST | 3.4 | `ExceptionMapperDisclosureTest`, test non écrit |
| `structural-relation-graph › Un voisin du graphe garde la nature de son fichier` | Documentation atteinte par le graphe | Modèle de domaine | 2.2 | test du graphe non écrit |
| idem | Documentation trouvée par le texte et par le graphe | Modèle de domaine | 2.2 | test du graphe non écrit |
| idem | Test et source | Modèle de domaine | 2.2 | test du graphe non écrit |
| idem | Instruction voisine | Modèle de domaine | 2.2 | test du graphe non écrit |
| `public-output-projection › Les métadonnées de contexte suivent le contrat typé de la sortie publique` | Clé de métadonnée renommée | Domaine | 6.4 | `ContextMetadataContractTest`, à adapter |
| idem | Clés lues par le self-smoke | Contrats d'interface | 8.2 | `scripts/self-smoke.ps1` |
| idem | Forme JSON inchangée | Contrats d'interface | 6.4 | `ContextMetadataContractTest`, à adapter |
| idem | Valeurs redigées et filtrées | Sécurité et isolation | 6.5 | test de filtrage non écrit |
| idem | JSON identique octet pour octet | Contrats d'interface | 6.1 | référence JSON et test non écrits |
| idem | Métadonnée non fournie par le cœur | Domaine | 6.2 | compilation |

## Questions ouvertes

Aucune.

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- `security.redaction` peut référencer `paths` : `OversizedSecretException` utilise `RepositoryPath`. ARCH-0092 et `CoreDependencyMatrix` reçoivent cette arête.
- ARCH-0092 : les lignes de la matrice et la phrase sur les fondations suivent la procédure que cet ADR prévoit pour une dépendance ajoutée ou retirée ; le principe de la décision ne change pas.
- Le delta de `performance-benchmark-thresholds` reprend l'exigence livrée par `audit-1227-s3-bancs-et-graphe` et n'en change que le chemin du redacteur.
