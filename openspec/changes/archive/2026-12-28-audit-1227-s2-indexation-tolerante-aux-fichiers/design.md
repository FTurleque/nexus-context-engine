**Profil :** complet

# Conception

## Contexte

[Existant vérifié] `ProjectIndexingService.indexLocked` (`core/src/main/java/com/nexus/index/service/ProjectIndexingService.java:208-261`) enchaîne scan, comparaison, publication, second scan et passage à `READY`. Toute `IOException` mène à `FAILED`. Or une `IOException` peut venir d'un seul fichier : refus de l'analyseur, droits insuffisants, verrou Windows.

[Existant vérifié] Les liens, tailles excessives et binaires sont déjà écartés un par un. La redaction refusée aussi, avec `INDEX_REDACTION_LIMIT` (`core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java:187-196`). Ce changement étend cette règle.

Sonde hors dépôt, Windows, JDK 24, 27/12/2026 :

| Cas | Ce que rend le JDK ou JavaParser 3.29.0 |
|---|---|
| Répertoire refusé par ACL | `visitFileFailed` avec `AccessDeniedException`, sans `preVisitDirectory` ; `Files.isDirectory` sans suivre les liens répond vrai |
| Fichier refusé par ACL | `visitFile` appelé, puis `AccessDeniedException` à l'ouverture |
| Fichier ouvert sans partage par un autre processus | `FileSystemException` simple à l'ouverture |
| Région verrouillée par un autre processus | Ouverture réussie, puis `IOException` simple à la lecture |
| 100 parenthèses imbriquées | Analyse réussie |
| 1 000 parenthèses imbriquées | `StackOverflowError` |

## Objectifs / Hors objectifs

**Objectifs :** un fichier en défaut ne coûte que lui-même ; chaque perte est nommée ; reconstruction et incrémental donnent le même index ; un client reconnaît un diagnostic à son code.

**Hors objectifs :** récupérer un AST partiel ; accepter Java au-delà de 21 ; tolérer une erreur du disque ; indexer un arbre qui change pendant l'indexation.

## Composants et responsabilités

| Composant | État | Responsabilité |
|---|---|---|
| `ProjectScanner` | modifié | Ouvre la racine, lance le parcours, construit `ProjectScanResult` |
| `ProjectScanVisitor` | nouveau, `com.nexus.index.scan`, visibilité package | Décide du sort de chaque entrée ; compteurs en champs |
| `UnreadableEntryPolicy` | nouveau, `com.nexus.index.scan`, visibilité package | Dit si une `IOException` est un refus d'accès |
| `ProjectReadException` | nouvelle, `com.nexus.security`, sous-classe d'`IOException` | Chemin relatif et raison d'une lecture impossible ; texte public pour la CLI |
| `UnsafeProjectPathException` | nouvelle, `com.nexus.security`, sous-classe d'`IOException` | Refus de `ProjectPathGuard`, distinct d'une erreur d'entrée-sortie |
| `IndexingDiagnostic` | nouveau record, `com.nexus.index` | Code, message, chemin et détail ; borne des diagnostics détaillés par code |
| `AnalysisRefusedException` | nouvelle, `com.nexus.index`, sous-classe d'`IOException` | Refus d'un fichier par son analyseur, sans chemin absolu |
| `JavaParserLanguageAnalyzer` | modifié | Lève `AnalysisRefusedException` pour ses quatre refus |
| `IndexDocumentPublisher` | modifié | Capte ce refus et publie une analyse vide |
| `ProjectIndexingService` | modifié | Signale les fichiers indexés devenus illisibles |
| `IndexedFile` | modifié | `differsFrom(ScannedFile)`, seule règle « fichier modifié » |
| `PublicOutputProjection` | modifié | Seul rendu en texte des diagnostics d'indexation |

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | `flowchart` à sous-graphes | Qui produit un diagnostic et qui le rend ? | Projets et indexation, Sécurité et sortie publique | `public-output-projection › Les diagnostics d'indexation portent un code stable` | `docs/developer/indexing-pipeline.md` |
| Séquence nominale et erreurs | `sequenceDiagram` | Quel échec reste local, lequel arrête le projet ? | Projets et indexation, Persistance | `project-indexing-pipeline › Un fichier refusé par son analyseur reste indexé sans symboles` ; `› Un fichier indexé devenu illisible est retiré avec un diagnostic` ; `› Une défaillance du projet entier reste un échec d'indexation` | `docs/developer/indexing-pipeline.md` |
| Domaine | `classDiagram` | Quels contrats portent les diagnostics ? | Projets et indexation | `public-output-projection › Les diagnostics d'indexation portent un code stable` ; `project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture` | `docs/developer/indexing-pipeline.md` |
| États | Non applicable : états et transitions inchangés, seules les causes de `FAILED` se réduisent | | | | |
| Persistance | Non applicable : aucune table, colonne ni migration | | | | |
| Packages | Non applicable : aucun arc nouveau dans la matrice d'ARCH-0092 | | | | |
| Activité | `flowchart` | Quel sort pour une entrée que le système refuse ? | Projets et indexation | `project-indexing-pipeline › Une entrée illisible est écartée sans arrêter l'indexation` ; `project-indexing-exclusions › Une entrée ignorée et illisible n'est pas signalée` | `docs/developer/indexing-pipeline.md` |
| Cas d'utilisation | Non applicable : mêmes acteurs et mêmes commandes | | | | |
| Déploiement | Non applicable : aucun processus ni fichier livré de plus | | | | |
| Contexte externe | Non applicable : aucun système externe nouveau | | | | |

L'exigence `core-package-boundaries › Les méthodes du cœur restent sous 80 lignes hors baseline décroissante` n'a pas de vue : c'est une règle de test.

Vue de composants (organigramme à sous-graphes) — qui produit un diagnostic et qui le rend ?

```mermaid
flowchart LR
    subgraph indexation["Projets et indexation"]
        service["ProjectIndexingService"]
        scanner["ProjectScanner"]
        visitor["ProjectScanVisitor"]
        policy["UnreadableEntryPolicy"]
        publisher["IndexDocumentPublisher"]
        java["JavaParserLanguageAnalyzer"]
        external["ExternalCodeIntelligenceRefresher"]
        semantic["SemanticIndexing.Session"]
        report["IndexingReport"]
    end
    subgraph sortie["Sécurité et sortie publique"]
        projection["PublicOutputProjection"]
        diagnostics["PublicDiagnosticPolicy"]
    end
    service --> scanner
    scanner --> visitor
    visitor --> policy
    service --> publisher
    publisher --> java
    publisher --> semantic
    service --> external
    service -->|diagnostics typés| report
    projection -->|lit| report
    projection -->|filtre le texte| diagnostics
```

Vue d'activité (organigramme, adaptation UML) — quel sort pour une entrée que le système refuse ?

```mermaid
flowchart TD
    A["échec signalé sur une entrée"] --> R{"racine du projet ?"}
    R -- oui --> Z["échec : projet FAILED"]
    R -- non --> B{"borne d'entrées dépassée ?"}
    B -- oui --> Z
    B -- non --> I{"ignorée par les règles d'exclusion ?"}
    I -- oui --> S["écartée comme aujourd'hui, sans diagnostic d'illisibilité"]
    I -- non --> P{"refus d'accès ?"}
    P -- non --> Z
    P -- oui --> E["écartée, comptée, INDEX_ENTRY_UNREADABLE"]
    E --> X{"couvre des fichiers déjà indexés ?"}
    X -- oui --> D["retirés, INDEX_UNREADABLE_REMOVED"]
    X -- non --> F["suite du scan"]
    D --> F
```

## Modèle de domaine et invariants

```mermaid
classDiagram
    class IndexingDiagnostic {
        <<record>>
        +String code
        +String message
        +String repositoryPath
        +String detail
    }
    class ProjectScanResult {
        <<record>>
        +List~ScannedFile~ files
        +int skippedFiles
        +List~IndexingDiagnostic~ diagnostics
    }
    class IndexingReport {
        <<record>>
        +int skippedFiles
        +List~IndexingDiagnostic~ diagnostics
    }
    class SemanticIndexingSession {
        <<interface>>
        +applyChanges(documents, removedPaths) List~IndexingDiagnostic~
    }
    class AnalysisRefusedException {
        +String reason
    }
    class IndexedFile {
        <<record>>
        +differsFrom(ScannedFile) boolean
    }
    class IndexFreshness {
        <<record>>
        +compare(scanned, indexed, date) IndexFreshness
    }
    ProjectScanResult *-- IndexingDiagnostic
    IndexingReport *-- IndexingDiagnostic
    SemanticIndexingSession ..> IndexingDiagnostic
    IndexFreshness ..> IndexedFile
    AnalysisRefusedException --|> IOException
```

`SemanticIndexingSession` désigne l'interface imbriquée `SemanticIndexing.Session`.

- `repositoryPath` et `detail` peuvent être absents. Un agrégat n'a pas de chemin.
- `repositoryPath` est toujours relatif, au format `RepositoryPath`.
- `differsFrom` compare SHA-256, langage et catégorie. `IndexDocumentPublisher` et `IndexFreshness` l'utilisent tous les deux.
- `IndexingReport` garde ses trois constructeurs, avec le nouveau type. `AnalysisResult.diagnostics` reste une liste de textes : c'est le détail que le publisher range dans `INDEX_SUPERTYPE_LIMIT`.

### Codes

| Code | Origine | Chemin |
|---|---|---|
| `INDEX_ENTRY_SYMLINK` | lien symbolique | oui |
| `INDEX_ENTRY_NOT_REGULAR` | entrée non régulière | oui |
| `INDEX_ENTRY_UNSAFE` | refus de `ProjectPathGuard` | oui |
| `INDEX_FILE_TOO_LARGE` | taille au-delà de la limite | oui |
| `INDEX_FILES_BINARY`, `INDEX_FILES_LATIN1`, `INDEX_FILES_GENERATED`, `INDEX_FILES_SENSITIVE` | agrégats du scan | non |
| `INDEX_ENTRY_UNREADABLE` | nouveau : refus d'accès | oui |
| `INDEX_UNREADABLE_REMOVED` | nouveau : fichiers indexés retirés | oui |
| `INDEX_ANALYSIS_REFUSED` | nouveau : refus de l'analyseur | oui |
| `INDEX_SUPERTYPE_LIMIT`, `INDEX_REDACTION_LIMIT`, `INDEX_SEMANTIC_SEGMENT_LIMIT` | existants, texte inchangé | oui |
| `INDEX_EXTERNAL_IMPORT`, `INDEX_EXTERNAL_PROVIDER` | durée et volume d'un import ou d'un fournisseur | non |
| `INDEX_EXTERNAL_INVALIDATED` | faits externes invalidés, message traduit | non |

## Traitements et interactions

```mermaid
sequenceDiagram
    participant S as ProjectIndexingService
    participant N as ProjectScanner
    participant P as IndexDocumentPublisher
    participant A as JavaParserLanguageAnalyzer
    participant Q as SQLite et Lucene

    S->>N: scanWithDiagnostics(racine)
    alt racine illisible, borne dépassée, fichier d'ignore illisible ou erreur de lecture
        N-->>S: IOException
        S->>Q: état FAILED
    else entrées illisibles écartées
        N-->>S: fichiers lisibles et diagnostics
        S->>Q: fichiers indexés
        S->>S: INDEX_UNREADABLE_REMOVED pour ceux qu'une entrée illisible couvre
        loop chaque fichier modifié
            P->>A: analyze(contenu)
            alt analyse acceptée
                A-->>P: symboles et relations
            else syntaxe, borne ou imbrication
                A-->>P: AnalysisRefusedException
                P->>P: analyse vide et INDEX_ANALYSIS_REFUSED
            end
            P->>Q: document lexical et analyse
        end
        S->>N: second scan
        alt fingerprint différent
            S->>Q: état FAILED
        else fingerprint identique
            S->>Q: état READY
        end
    end
```

### Quatre natures d'échec

| Nature | Reconnue à | Sort |
|---|---|---|
| Refus d'analyse | `AnalysisRefusedException` | Fichier gardé sans symboles, projet `READY` |
| Refus d'accès | `AccessDeniedException` ; sous POSIX, un répertoire listé mais non traversable ; sous Windows, une `FileSystemException` simple à l'ouverture du contenu d'un fichier | Entrée écartée, projet `READY` |
| Dépassement de budget | `IOException` « Corpus d'indexation trop volumineux » | Projet `FAILED` |
| Erreur réelle ou arbre qui change | toute autre `IOException`, ou une `Error` de la JVM, relancée telle quelle | Projet `FAILED`, chemin relatif dans le message d'une erreur de lecture |

Ailleurs, une `FileSystemException` simple peut signaler un manque de descripteurs ou une panne du disque. L'accepter viderait l'index sans raison : elle reste un échec. Une racine listée mais non traversable est un échec pour la même raison.

La CLI et le journal nomment le fichier dont la lecture échoue. REST et MCP rendent leur erreur interne habituelle, avec un identifiant de corrélation et sans nom de fichier.

### Chemin parcouru et chemin réel

Derrière une jonction Windows interne au projet, `ProjectPathGuard` rend le chemin réel. Il sert aux seules lectures. L'identité, le langage, la catégorie, les règles d'ignore du projet et les diagnostics suivent le chemin parcouru : sinon deux entrées porteraient le même chemin et la publication échouerait.

Les exclusions intégrées et les fichiers sensibles se jugent sur les deux chemins. Une jonction dont la cible est hors du projet, ou contient un répertoire déjà traversé, est écartée seule avec `INDEX_ENTRY_UNSAFE`, comme un lien symbolique l'est avec `INDEX_ENTRY_SYMLINK`.

### Fichier déjà indexé devenu illisible

- **Index** : retiré, comme un fichier supprimé, avec `INDEX_UNREADABLE_REMOVED`. Une entrée répertoire donne un seul diagnostic avec le nombre de fichiers. Le préfixe comparé est `chemin/`, pour ne pas confondre `data` et `database.txt`.
- **Fingerprint** : il porte sur les fichiers lisibles. Il est donc le même pour une reconstruction et un incrémental.
- **Second scan** : même règle. Si les droits changent entre les deux scans, le fingerprint diffère et le projet passe en `FAILED`, comme pour toute modification.
- **Fraîcheur** : le fichier compte comme supprimé, puis l'index redevient à jour après l'indexation.
- **Indexation suivante** : `INDEX_ENTRY_UNREADABLE` reste affiché tant que l'entrée est illisible ; `INDEX_UNREADABLE_REMOVED` n'apparaît qu'une fois.

## États et transitions

`NOT_INDEXED`, `INDEXING`, `READY` et `FAILED` ne changent pas. Un refus d'analyse ou d'accès ne mène plus à `FAILED`. `StackOverflowError`, qui laissait le projet en `INDEXING`, devient un refus d'analyse ; toute autre `Error` laisse le projet `FAILED`. JavaParser est initialisé avant le premier fichier, pour qu'une pile épuisée ne laisse aucune de ses classes inutilisable.

## Contrats d'interface

Rendu unique dans `PublicOutputProjection` :

```text
<code>: <message>[ : <chemin relatif>][ (<détail>)]

INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : pgdata
INDEX_UNREADABLE_REMOVED: fichiers indexés retirés, entrée illisible : data (2 fichier(s))
INDEX_ANALYSIS_REFUSED: fichier indexé sans symboles : src/Casse.java (syntaxe Java 21 invalide, 1 problème(s))
INDEX_FILE_TOO_LARGE: fichier ignoré : depasse.txt (21 octets > limite 20 octets)
INDEX_FILES_SENSITIVE: fichiers sensibles non indexés : 2
```

Ce format redonne à l'identique les trois textes déjà codés. Clés et types JSON inchangés (ARCH-0085). Le message et le détail passent par `PublicDiagnosticPolicy`, qui masque les chemins absolus et les secrets. Le chemin relatif suit `PublicProjectPathPolicy` puis la redaction : `PublicDiagnosticPolicy` masquerait à tort un chemin comme `app/[id]/page.tsx`.

Ordre : diagnostics d'entrée triés par chemin puis par code, agrégats du scan dans leur ordre actuel, puis publication et fournisseurs. Le rapport détaille au plus 1 000 diagnostics par code et finit par le nombre des autres : la projection publique refuse plus de 100 000 valeurs, et un projet `READY` doit toujours rendre son rapport.

## Persistance et intégrité

Aucune migration. Un fichier refusé par l'analyseur a une ligne de fichier, sans symbole ni relation. Ses anciens symboles sont remplacés dans la même publication.

## Transactions, concurrence et idempotence

La barrière de publication (DATA-0074) et les verrous de projet ne changent pas. La relecture d'un fichier par `readVerifiedSnapshot` reste stricte : un accès perdu ou un contenu changé entre le scan et la publication fait échouer l'indexation, car les deux scans ne peuvent plus concorder.

`INDEX_ANALYSIS_REFUSED` suit la règle d'`INDEX_SUPERTYPE_LIMIT` : il apparaît quand le fichier est nouveau, modifié ou reconstruit, donc pas à l'incrémental suivant s'il n'a pas changé, même si l'index sémantique seul est reconstruit. L'index, lui, est identique.

## Sécurité et isolation

- Une entrée illisible n'est jamais ouverte autrement : pas de changement de droits ni de nouvelle tentative.
- Un fichier d'ignore illisible fait échouer l'indexation. Continuer sans ses règles pourrait indexer un fichier que l'utilisateur a exclu.
- Un lien, une entrée non régulière et un refus de `ProjectPathGuard` gardent leur traitement.
- Messages et exceptions portent un chemin relatif, jamais absolu.

## Erreurs et reprise

Un projet `FAILED` à cause d'un seul fichier se répare à la prochaine indexation, qui reconstruit tout. Pour une région verrouillée ou un disque en erreur, le message nomme le fichier : l'utilisateur peut l'ajouter à `.nexusignore`.

## Observabilité

`skippedFiles` compte les entrées illisibles. `removedFiles` compte les fichiers retirés. Les codes permettent de séparer un index incomplet d'une information.

## Performance et mesure

Pas de lecture de plus. `INDEX_UNREADABLE_REMOVED` parcourt une fois les fichiers supprimés, seulement si le scan a trouvé une entrée illisible. Aucun seuil nouveau.

## Compatibilité, migration et retour arrière

Les textes de diagnostic changent hors des trois codes existants : à signaler dans les notes de version. Retour arrière : annuler le commit. Les index restent lisibles, mais un projet qui contient un fichier refusé repasse en `FAILED` à l'indexation suivante si ce fichier est de nouveau analysé.

## Décisions

1. [Décision] Ordre : AUD-QUA-07, AUD-ARC-07, AUD-QUA-02, AUD-QUA-01, AUD-QUA-04. Le visiteur nommé et le type de diagnostic existent avant les cas qui s'en servent.
2. [Décision] Retirer un fichier indexé devenu illisible, avec un diagnostic.
   - Rejeté : garder son ancien contenu. Une reconstruction ne pourrait pas le reproduire, et NEXUS servirait un texte qu'il ne peut plus vérifier.
   - Rejeté : passer en `FAILED`. C'est le défaut à corriger.
3. [Décision] Un type `IndexingDiagnostic` dans `com.nexus.index`.
   - Rejeté : réutiliser `PublicDiagnosticPolicy.Diagnostic`. Son rendu exige un chemin et une cause ; un agrégat n'en a pas. Il lierait aussi le rapport interne à la sortie publique.
4. [Décision] Garder `diagnostics` en liste de textes dans le JSON.
   - Rejeté : une liste d'objets. Elle casserait les clients pour un constat de sévérité faible ; le code en tête suffit à filtrer.
5. [Décision] `AnalysisRefusedException` étend `IOException`. La signature de `LanguageAnalyzer.analyze` et le test `JavaParserLanguageAnalyzerTest.rejectsRecoveredPartialAstWhenSyntaxIsInvalid` restent valables.
6. [Décision] La baseline enregistre la longueur exacte. Une hausse échoue, une baisse demande de l'enregistrer : le gain ne peut pas être reperdu.
   - Rejeté : tolérer une longueur inférieure sans mise à jour. La méthode pourrait regrossir jusqu'à l'ancienne valeur.
7. [Décision] Aucun ADR. BE-0008 demande de poursuivre l'indexation, BE-0096 admet une analyse vide, ARCH-0085 est respecté.

## Risques / Compromis

- [Risque] L'imbrication acceptée dépend de la taille de pile de la JVM : deux postes peuvent différer sur un fichier extrême. → Le diagnostic nomme le fichier. Aucun seuil d'imbrication n'est inventé.
- [Risque] Un droit retiré par erreur sur un répertoire vide une partie de l'index. → Deux diagnostics, dont un avec le nombre de fichiers retirés ; le retour des droits suffit à les réindexer.
- [Risque] Deux changements modifient `ProjectIndexingService`. → Rebase et tests complets du second.
- [Limite] Une région verrouillée sous Windows reste un échec : le JDK rend la même `IOException` que pour une panne. → Le message nomme le fichier.
- [Limite] Les droits POSIX n'ont pas été rejoués ici ; l'audit les a sondés. → Tests de la tâche 3.4 sous Linux dans la CI, en compte non root.

## Stratégie de vérification

- Droits : ACL sous Windows, `chmod 000` sous Linux. Le test vérifie d'abord que l'entrée est vraiment illisible, sinon il est ignoré avec sa raison.
- Équivalence : comparer fichiers, symboles et relations après incrémental puis après reconstruction.
- Bornes à N et N+1 : symboles, imports, entrées du scan, longueur de méthode.
- Sortie : même rapport en CLI JSON, REST et MCP.

## Traçabilité

| Exigence | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| Un fichier refusé par son analyseur reste indexé sans symboles | Syntaxe invalide parmi d'autres fichiers | Séquence | 4.1, 4.2 | `docs/developer/openspec-traceability.md` |
| Un fichier refusé par son analyseur reste indexé sans symboles | Fichier à la borne de symboles | Quatre natures d'échec | 4.1 | `docs/developer/openspec-traceability.md` |
| Un fichier refusé par son analyseur reste indexé sans symboles | Fichier au-delà de la borne de symboles | Quatre natures d'échec | 4.1, 4.2 | `docs/developer/openspec-traceability.md` |
| Un fichier refusé par son analyseur reste indexé sans symboles | Expression trop imbriquée | États et transitions | 4.1, 4.2 | `docs/developer/openspec-traceability.md` |
| Un fichier refusé par son analyseur reste indexé sans symboles | Fichier valide devenu invalide | Persistance et intégrité | 4.2 | `docs/developer/openspec-traceability.md` |
| Un fichier refusé par son analyseur reste indexé sans symboles | Fichier refusé et inchangé | Transactions, concurrence et idempotence | 8.4 | `docs/developer/openspec-traceability.md` |
| Une entrée illisible est écartée sans arrêter l'indexation | Fichier dont la lecture est refusée | Activité | 3.1, 3.2, 3.4 | `docs/developer/openspec-traceability.md` |
| Une entrée illisible est écartée sans arrêter l'indexation | Répertoire dont l'ouverture est refusée | Activité | 3.1, 3.4 | `docs/developer/openspec-traceability.md` |
| Une entrée illisible est écartée sans arrêter l'indexation | Fichier ouvert en exclusivité sous Windows | Quatre natures d'échec | 3.1, 3.4 | `docs/developer/openspec-traceability.md` |
| Une entrée illisible est écartée sans arrêter l'indexation | Répertoire listé mais non traversable | Quatre natures d'échec | 8.2 | `docs/developer/openspec-traceability.md` |
| Un fichier indexé devenu illisible est retiré avec un diagnostic | Fichier indexé devenu illisible | Fichier déjà indexé devenu illisible | 3.3 | `docs/developer/openspec-traceability.md` |
| Un fichier indexé devenu illisible est retiré avec un diagnostic | Répertoire indexé devenu illisible | Fichier déjà indexé devenu illisible | 3.3 | `docs/developer/openspec-traceability.md` |
| Un fichier indexé devenu illisible est retiré avec un diagnostic | Fichier redevenu lisible | Fichier déjà indexé devenu illisible | 3.3 | `docs/developer/openspec-traceability.md` |
| Une défaillance du projet entier reste un échec d'indexation | Corpus au-delà de la borne d'entrées | Activité | 3.4 | `docs/developer/openspec-traceability.md` |
| Une défaillance du projet entier reste un échec d'indexation | Corpus à la borne d'entrées | Activité | 3.4 | `docs/developer/openspec-traceability.md` |
| Une défaillance du projet entier reste un échec d'indexation | Erreur de lecture du disque | Quatre natures d'échec | 3.2 | `docs/developer/openspec-traceability.md` |
| Une défaillance du projet entier reste un échec d'indexation | Fichier d'ignore illisible | Sécurité et isolation | 3.2 | `docs/developer/openspec-traceability.md` |
| Une défaillance du projet entier reste un échec d'indexation | Droits modifiés entre les deux scans | Séquence | 3.4 | `docs/developer/openspec-traceability.md` |
| Une défaillance du projet entier reste un échec d'indexation | Racine listée mais non traversable | Quatre natures d'échec | 8.2 | `docs/developer/openspec-traceability.md` |
| Une défaillance du projet entier reste un échec d'indexation | Mémoire épuisée pendant une analyse | États et transitions | 8.2 | `docs/developer/openspec-traceability.md` |
| Une entrée ignorée et illisible n'est pas signalée | Répertoire ignoré et illisible | Activité | 3.1, 3.4 | `docs/developer/openspec-traceability.md` |
| Une entrée ignorée et illisible n'est pas signalée | Répertoire illisible non ignoré | Activité | 3.1, 3.4 | `docs/developer/openspec-traceability.md` |
| Un fichier est identifié par son chemin parcouru | Jonction interne au projet | Chemin parcouru et chemin réel | 8.1 | `docs/developer/openspec-traceability.md` |
| Un fichier est identifié par son chemin parcouru | Règle du projet sur un des deux chemins | Chemin parcouru et chemin réel | 8.1 | `docs/developer/openspec-traceability.md` |
| Un fichier est identifié par son chemin parcouru | Fichier d'ignore derrière la jonction | Chemin parcouru et chemin réel | 8.1 | `docs/developer/openspec-traceability.md` |
| Un fichier est identifié par son chemin parcouru | Exclusion intégrée sur le chemin réel | Chemin parcouru et chemin réel | 9.2 | `docs/developer/openspec-traceability.md` |
| Un répertoire redirigé hors du projet ou vers un ancêtre est écarté seul | Jonction vers l'extérieur du projet | Chemin parcouru et chemin réel | 9.1 | `docs/developer/openspec-traceability.md` |
| Un répertoire redirigé hors du projet ou vers un ancêtre est écarté seul | Jonction vers un de ses ancêtres | Chemin parcouru et chemin réel | 9.1 | `docs/developer/openspec-traceability.md` |
| Un répertoire redirigé hors du projet ou vers un ancêtre est écarté seul | Jonction ignorée | Chemin parcouru et chemin réel | 9.1 | `docs/developer/openspec-traceability.md` |
| Les diagnostics d'indexation portent un code stable | Rapport avec plusieurs diagnostics | Codes, Domaine | 2.1, 2.2, 2.3 | `docs/developer/openspec-traceability.md` |
| Les diagnostics d'indexation portent un code stable | Intelligence de code externe invalidée | Codes | 2.2 | `docs/developer/openspec-traceability.md` |
| Les diagnostics d'indexation portent un code stable | Même rapport sur les trois canaux | Composants | 2.4 | `docs/developer/openspec-traceability.md` |
| Les diagnostics d'indexation détaillés sont bornés par code | Code à la borne | Contrats d'interface | 8.3 | `docs/developer/openspec-traceability.md` |
| Les diagnostics d'indexation détaillés sont bornés par code | Code au-delà de la borne | Contrats d'interface | 8.3 | `docs/developer/openspec-traceability.md` |
| Les diagnostics d'indexation détaillés sont bornés par code | Rapport très long | Contrats d'interface | 8.3 | `docs/developer/openspec-traceability.md` |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Langage ou catégorie seul différent | Domaine | 5.1 | `docs/developer/openspec-traceability.md` |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Fichier indexé devenu illisible | Fichier déjà indexé devenu illisible | 5.2 | `docs/developer/openspec-traceability.md` |
| La fraîcheur d'un index se vérifie à la demande sans écriture | Les cinq scénarios existants | Inchangés | 5.1 | tests existants, `docs/developer/openspec-traceability.md` |
| Les méthodes du cœur restent sous 80 lignes hors baseline décroissante | Méthode de la baseline à sa longueur enregistrée | Décision 6 | 1.2 | `docs/developer/openspec-traceability.md` |
| Les méthodes du cœur restent sous 80 lignes hors baseline décroissante | Méthode de la baseline qui grossit | Décision 6 | 1.2 | `docs/developer/openspec-traceability.md` |
| Les méthodes du cœur restent sous 80 lignes hors baseline décroissante | Méthode de la baseline qui raccourcit | Décision 6 | 1.2 | `docs/developer/openspec-traceability.md` |
| Les méthodes du cœur restent sous 80 lignes hors baseline décroissante | Scan sorti de la baseline | Composants | 1.1, 1.2 | `docs/developer/openspec-traceability.md` |
| Les méthodes du cœur restent sous 80 lignes hors baseline décroissante | Les quatre scénarios existants | Inchangés | 1.2 | tests existants, `docs/developer/openspec-traceability.md` |

## Questions ouvertes

Aucune.

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- La baseline des méthodes longues compte trois entrées à la fin de ce change ; les changes suivants peuvent la réduire.
- Le test d'épuisement de pile provoque l'erreur sans supposer un nombre fixe de parenthèses : la sonde du design vient d'un JDK 24.
