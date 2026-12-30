# Design

**Profil :** complet (bancs, workflows et une requête de production).

## Contexte

- [Existant vérifié] `SqliteGraphQueries.projectNeighbors` lit les relations sortantes, puis lance `STRUCTURAL_INCOMING_SQL` (`SqliteGraphQueries.java:147-203`) si la borne de 2 000 arêtes n'est pas atteinte (`:482-507`). `GraphCandidateEnricher` projette deux sauts par recherche.
- [Existant vérifié] La clause `:196-200` écarte une relation dont le fichier porteur définit lui-même la cible. Pour un `NOT IN` sur un couple, SQLite distingue « faux » et « inconnu » (NULL), et parcourt donc toute la liste à chaque ligne.
- [Existant vérifié] `SqliteGraphQueryPlanTest` accepte ce plan, qui reste indexé. `SqliteGraphNeighborhoodProjectionTest` compte déjà les pas SQLite par `ProgressHandler` et exige moins de ×3 quand la taille double (`:578-588`, `:631`), mais ne fait pas varier le nombre de fichiers.
- [Existant vérifié] `scale-benchmark.yml` exécute quatre bancs en profil `ci`, puis `scripts/verify-scale-budgets.py`. Il copie `ScaleRegressionBenchmarkTest.java` sur la base de la PR : ce fichier est lié au protocole `config/scale-benchmark-protocol`.
- [Existant vérifié] Les bancs secondaires suivent une règle : le test JUnit mesure et écrit un rapport, `scripts/verify-benchmark-thresholds.py` porte le seuil (`docs/developer/ci-and-supply-chain.md`, section `performance-benchmark-thresholds`).
- [Existant vérifié] `scanner-corpus-benchmark.yml` montre la forme d'un banc appelable par la release : `workflow_call`, groupe de concurrence qui contient `github.workflow`, `contents: read`.
- [Existant vérifié] `ConfigurationSecretRedactionTest#costGrowsLinearlyWithTheContent` compare deux durées (`:486-491`). `#hostileRepetitionHasBoundedCost` masque déjà des répétitions de 400 000 caractères sous un délai préemptif de 10 s.

## Objectifs / Hors objectifs

**Objectifs :**
- Rendre visible par un compteur une régression du graphe, des segments ou des formats hors Java.
- Rendre linéaire la lecture des relations entrantes, sans changer un résultat.
- Mesurer la mémoire et le débit de masquage avant fusion et avant publication.

**Hors objectifs :**
- Poser un seuil de qualité sur les requêtes sémantiques tardives.
- Ajouter un check obligatoire sur `main`.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences | Destination durable |
|---|---|---|---|---|---|
| Composants C4 | organigramme à sous-graphes | Qui mesure, qui juge et qui lance ? | Persistance, Recherche et classement, Sécurité, Distribution et CI | les huit exigences des bancs et de la release | `docs/developer/ci-and-supply-chain.md`, section `performance-benchmark-thresholds` |
| Séquence UML | deux `sequenceDiagram` | Comment une recherche lit-elle les relations entrantes ? Comment un banc bloque-t-il une release ? | Persistance ; Distribution et CI | `structural-relation-graph › Le voisinage structurel est lu par index, sans parcours complet` ; `release-pipeline › La publication exige les bancs de mémoire et de débit de redaction` | `docs/developer/search-ranking.md`, section `structural-relation-graph` ; `docs/developer/ci-and-supply-chain.md` |
| Domaine | UML | Non applicable : aucun type de production ajouté ni modifié. | | | |
| États | UML | Non applicable : aucun cycle de vie ; un rapport est écrit puis lu une fois. | | | |
| Persistance | entité-relation | Non applicable : aucune table, colonne, index ni migration ; la requête lit des index existants. | | | |
| Packages | organigramme | Non applicable : `SqliteGraphQueries` ne change pas de dépendance ; les bancs sont dans `src/test`. | | | |
| Activité | organigramme | Comment décide-t-on d'un plafond ? | Distribution et CI | `scale-benchmark-gate › Le profil ci plafonne le travail d'un graphe riche en appels`, `› Le profil ci compte les segments vectorisés de fichiers longs` | `docs/developer/scale-regression-benchmark.md` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, option, route ni outil MCP. | | | |
| Déploiement | C4 | Non applicable : aucun livrable, processus ni port ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe nouveau ; le fournisseur d'embeddings des bancs CI est factice. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph bancs["Bancs (core/src/test)"]
        graphe["StructuralGraphWorkBenchmarkTest (cible)"]
        segments["SemanticSegmentScaleBenchmarkTest (cible)"]
        scan["ProjectScannerCorpusBudgetBenchmarkTest"]
        debit["RedactionThroughputBenchmarkTest"]
        tas["IndexingHeapPeakBenchmarkTest"]
    end
    subgraph production["Code mesuré (core/src/main)"]
        requetes["SqliteGraphQueries"]
        semantique["SemanticIndexingService"]
        scanner["ProjectScanner"]
        masque["SensitiveContentRedactor"]
        indexation["ProjectIndexingService"]
    end
    subgraph juges["Scripts de seuils"]
        echelle["verify-scale-budgets.py"]
        seuils["verify-benchmark-thresholds.py"]
    end
    subgraph ci["Workflows"]
        wscale["scale-benchmark.yml"]
        wscan["scanner-corpus-benchmark.yml"]
        wtas["indexing-heap-benchmark.yml"]
        wdebit["redaction-throughput-benchmark.yml"]
        release["release.yml"]
    end
    graphe -.-> requetes
    segments -.-> semantique
    scan --> scanner
    debit --> masque
    tas --> indexation
    graphe -.->|rapport JSON| echelle
    segments -.->|rapport JSON| echelle
    scan -->|rapport JSON| seuils
    debit -->|rapport JSON| seuils
    tas -->|rapport JSON| seuils
    wscale --> echelle
    wscan --> seuils
    wtas --> seuils
    wdebit --> seuils
    release --> wscale
    release --> wscan
    release -.->|workflow_call| wtas
    release -.->|workflow_call| wdebit
```

Trait plein : lien existant ; pointillé : lien ajouté.

- [Décision] `StructuralGraphWorkBenchmarkTest` vit dans le paquet de test `com.nexus.persistence.sqlite`, car `SqliteGraphQueries` n'est pas public. Son chemin est ajouté à `WATCHED_PATHS` et au filtre de `main-push-scale-benchmark.yml`. Écartés : rendre la requête publique pour un banc ; la lire par réflexion.
- [Décision] `SemanticSegmentScaleBenchmarkTest` est une classe nouvelle de `com.nexus.benchmark`. Écarté : l'ajouter à `ScaleRegressionBenchmarkTest`, que le workflow recopie et compile sur la base de la PR.

## Modèle de domaine et invariants

- Une arête du voisinage est un couple (fichier demandé, fichier voisin), trié par fichier demandé puis par voisin, borné par `MAX_NEIGHBOR_EDGES`. Rien de cela ne change.
- Une relation est écartée si et seulement si son fichier porteur définit un symbole du même nom que la cible.
- `symbols.file_id`, `symbols.qualified_name`, `symbol_relations.file_id` et `symbol_relations.target_ref` sont `NOT NULL` (V001, V005) : `NOT IN` et `NOT EXISTS` ont donc le même sens.

## Traitements et interactions

### Lecture des relations entrantes

L'exclusion passe par une table commune matérialisée, cherchée par ses deux colonnes :

```sql
own_targets(file_id, qualified_name) AS MATERIALIZED (
    SELECT own.file_id, own.qualified_name
    FROM (SELECT DISTINCT target_ref FROM incoming) t
    CROSS JOIN symbols own INDEXED BY idx_symbols_qualified_name
    WHERE own.qualified_name = t.target_ref
)
-- dans la requête finale, à la place du NOT IN :
AND NOT EXISTS (
    SELECT 1 FROM own_targets o
    WHERE o.file_id = i.bearer_id AND o.qualified_name = i.target_ref)
```

```mermaid
sequenceDiagram
    participant Rank as GraphCandidateEnricher
    participant Proj as GraphNeighborhoodProjection
    participant Repo as SqliteIndexRepository
    participant Sql as SqliteGraphQueries
    participant Db as SQLite
    loop deux sauts
        Rank->>Proj: neighbors(projet, chemins)
        Proj->>Repo: findGraphNeighbors(projet, chemins, 2000)
        Repo->>Sql: projectNeighbors(connexion, ...)
        Sql->>Db: relations sortantes
        Db-->>Sql: arêtes triées
        alt borne atteinte
            Sql-->>Repo: voisinage, sans lecture entrante
        else borne non atteinte
            Sql->>Db: STRUCTURAL_INCOMING_SQL (own_targets, NOT EXISTS)
            alt erreur SQL
                Db-->>Sql: SQLException
                Sql-->>Repo: exception propagée, comme aujourd'hui
            else succès
                Db-->>Sql: arêtes triées
                Sql-->>Repo: voisinage complété
            end
        end
        Repo-->>Proj: voisins par chemin
        Proj-->>Rank: voisins par chemin
    end
```

### Banc exigé par la release

```mermaid
sequenceDiagram
    actor M as Mainteneur
    participant R as release.yml
    participant H as indexing-heap-benchmark.yml
    participant D as redaction-throughput-benchmark.yml
    participant V as verify-benchmark-thresholds.py
    participant P as job publish
    M->>R: tag de version sur un commit de main
    R->>R: validate-release
    par en parallèle des autres contrôles
        R->>H: workflow_call, contents read
        H->>V: rapport de mémoire
    and
        R->>D: workflow_call, contents read
        D->>V: rapport de débit
    end
    alt une mesure hors seuil ou un rapport absent
        V-->>R: code 1
        R-->>M: publish non démarré, rapport en artefact
    else mesures dans les seuils
        V-->>R: code 0
        R->>P: needs satisfaits
        P-->>M: release publiée
    end
```

- [Décision] La release appelle le banc de mémoire en profil `ci` : son seuil de 48 Mio repose sur un relevé de runner. Le seuil `full` n'en a aucun (`docs/developer/ci-and-supply-chain.md`, limites) ; l'exiger bloquerait une release sur une valeur non prouvée.
- [Décision] Les PR qui déclenchent le banc de mémoire touchent `index/**`, `search/**`, `security/**` ou `persistence/sqlite/**` de `com.nexus`, le banc, le script de seuils ou le workflow. La persistance est ajoutée à la liste de l'audit : le rebuild mesuré écrit par elle.

### Fixer un plafond (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["compteur relevé sur le runner et sur un poste"] --> B{"valeur calculable depuis le corpus ?"}
    B -- "oui (segments, fichiers, valeurs masquées)" --> C["égalité avec la valeur calculée"]
    B -- "non (pas SQLite, appels)" --> D["plafond = 1,20 × la plus grande mesure"]
    D --> E["relevé daté dans docs/project/history/"]
    C --> E
    E --> F{"rapport à plafond + 1 refusé par le script ?"}
    F -- non --> G["corriger le contrôle"]
    G --> F
    F -- oui --> H["plafond versionné et documenté"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML.

## États et transitions

Non applicable : aucun état persistant.

## Contrats d'interface

- Rapports ajoutés : `target/structural-graph-work-benchmark.json` (implémentations, appels, pas du premier et du second saut) et `target/semantic-segment-benchmark.json` (fichiers, segments attendus et envoyés, appels, segments envoyés après modification).
- Rapports complétés : `scanner-corpus-benchmark.json` (fichiers générés et retenus par type) et `redaction-throughput-benchmark.json` (corpus par format, valeurs semées et masquées, durées des deux tailles par motif).
- Propriété ajoutée au banc sémantique réel : `nexus.semantic.realBenchmark.queries`, valeurs `default` et `late`. Toute autre valeur est refusée, comme pour `nexus.semantic.realBenchmark.corpus`.
- `workflow_call` sans entrée ni secret pour les deux bancs.

## Persistance et intégrité

Non applicable : aucune écriture ni migration. La table `own_targets` n'existe que le temps de la requête.

## Transactions, concurrence et idempotence

- La requête reste une lecture, sous le verrou partagé déjà pris par la recherche. Elle le tient moins longtemps.
- [Décision] Le groupe de concurrence des deux workflows appelables contient `github.workflow`, comme `scanner-corpus-benchmark.yml` : un appel de release n'annule jamais un run de PR.

## Sécurité et isolation

- Les workflows gardent leurs actions épinglées par SHA, `permissions: contents: read` et `persist-credentials: false`. Aucun `secrets: inherit`. `scripts/release/workflow_hygiene.py` le contrôle.
- Les corpus de masquage ne portent que des valeurs factices évidentes, par exemple `password: FAKE1`.
- Aucun chemin local ni contenu de projet n'entre dans un rapport.

## Erreurs et reprise

- Rapport absent, champ manquant ou compteur nul : échec du contrôle, jamais un succès par défaut.
- Un banc en échec pendant une release se relance par la reprise existante, sans nouveau tag.
- Une erreur SQL suit le chemin actuel, sans repli silencieux sur un voisinage partiel.

## Observabilité

Chaque contrôle affiche la mesure et son plafond, en succès comme en échec. Les rapports restent en artefacts (`if: always()`).

## Performance et mesure

**Expérience faite pour ce design.** Schéma des migrations V001 à V027, base en mémoire, SQLite 3.50.4 par Python (le projet livre 3.55.0). Un contrat, `N` implémentations demandées avec lui, dix appels de chacune vers la suivante, borne de 2 000 arêtes :

| N | Pas, requête actuelle | Pas, clé scalaire | Durée actuelle | Durée, clé scalaire |
|---:|---:|---:|---:|---:|
| 100 | 6,5 M | 0,19 M | 226 ms | 14 ms |
| 200 | 25,7 M | 0,39 M | 1 054 ms | 29 ms |
| 400 | 101,7 M | 0,78 M | 4 080 ms | 55 ms |
| 800 | 405,1 M | 1,55 M | 16 045 ms | 162 ms |

Sur un second graphe (neuf appels croisés par fichier, `N` = 800), les pas valent 37,48 M pour la requête actuelle, 0,99 M pour la clé scalaire et 1,01 M pour la forme retenue. Un seul fichier porteur de `N` symboles et `N` appels départage les variantes, avec `N` = 400 puis 1 600 : forme retenue de 0,07 à 0,28 M, `NOT EXISTS` direct sur `symbols` de 1,98 à 30,9 M.

Ces durées situent le problème ; elles ne prouvent pas un gain. Le gain se prouve dans le dépôt, avec le SQLite livré, par les compteurs avant et après.

**Règle des plafonds.** [Existant vérifié] Le dépôt pose déjà un plafond à 1,20 fois la plus grande mesure admise d'un relevé daté (`scripts/verify-scale-budgets.py:63-71`, `docs/project/history/population-1m-runners-2026-11-11.md`). [Décision] Les pas SQLite et le nombre d'appels au fournisseur suivent cette règle. Un compte calculable (segments, fichiers, valeurs masquées) se vérifie par égalité, sans marge.

**Débit des nouveaux corpus de masquage.** [Décision] Le plancher en place, 1,0 Mio/s par corpus, s'applique si la plus basse mesure relevée le dépasse d'au moins la marge actuelle (1,69 fois). Sinon, le plancher de ce corpus est sa mesure divisée par 1,69, consignée au relevé. La part minimale des passes de jetons ne s'applique pas à ces corpus : d'autres passes y dominent.

**Durée du scan mixte.** [Décision] Le corpus mixte a le même nombre de fichiers que le corpus Java et le même budget (5 000 ms en `ci`, 30 000 ms en `full`).

**Durée de la CI.** Les deux bancs tournent en parallèle des autres jobs et ne sont pas obligatoires. Dans la release, leurs délais maximaux (30 et 20 min) restent sous celui du benchmark d'échelle (45 min), déjà exigé : ils n'allongent pas le chemin le plus long en régime normal.

## Compatibilité, migration et retour arrière

Aucune migration ni réindexation. Retour arrière : annuler le commit de la requête, puis remettre les plafonds de pas mesurés avant elle.

## Décisions

| Sujet | Choix | Options écartées |
|---|---|---|
| Exclusion du graphe | Table commune matérialisée et `NOT EXISTS` sur deux colonnes | Voir ci-dessous |
| Preuve d'identité | Oracle : l'ancienne requête, gardée dans le test, comparée à la nouvelle sur des bases générées à graine fixe | Quelques exemples écrits à la main : ils ne couvrent pas les homonymes combinés aux préfixes `.` et `#` |
| Mesure du graphe | Pas de la machine virtuelle SQLite | Durée : varie avec le runner |
| Coût du masquage | Comparaison déplacée dans le banc, avec son facteur et sa tolérance actuels | Compter les caractères lus : les passes lisent des `String` par `java.util.regex`, `charAt` et `indexOf` ; il faudrait modifier toutes leurs signatures de production |
| Sujets tardifs | Jeu de requêtes séparé, lancé sur un poste | Job CI à 32 segments : BE-0097 l'exclut sans mesure de débit ; mêler ces requêtes aux six actuelles : les seuils de BE-0090 ne vaudraient plus |
| ADR | Aucun | Un ADR sur l'exigence de release : la liste des bancs exigés n'est figée par aucun ADR ; BE-0090 ne parle que de la qualification sémantique |

**Options comparées pour l'exclusion :**

- *Clé scalaire* `bearer_id || ' ' || target_ref`. Linéaire et sans collision : l'identifiant est un entier, donc le texte avant la première espace le donne sans ambiguïté, même si le nom contient des espaces. Écartée : cette preuve dépend du type de la colonne et du séparateur, et la requête construit une chaîne par ligne.
- *`NOT EXISTS` direct sur `symbols`*. Plus court, mais SQLite relit les symboles du fichier porteur à chaque relation : quadratique pour un gros fichier (mesure ci-dessus). Écarté.
- *`CASE WHEN … IN`*. Linéaire, mais la rapidité tient à un détail du planificateur et le sens de la requête devient obscur. Écarté.
- *Table commune et `NOT EXISTS`* (retenue). Comparaison colonne par colonne, sans chaîne construite. SQLite pose un index automatique sur la table commune ; aucun `PRAGMA automatic_index` ne le coupe dans `core/src/main`. Le test de plan le vérifie.

L'oracle a déjà tourné hors dépôt : 300 bases aléatoires, noms avec espaces, `#`, `$` et accents, bornes de 1, 2 et 1 000 ; 243 cas non vides, aucun écart de contenu ni d'ordre pour les quatre variantes.

## Risques / Compromis

- [Le SQLite livré choisit un autre plan] → `SqliteGraphQueryPlanTest` exige la recherche par les deux colonnes. S'il échoue, prendre la clé scalaire, déjà prouvée identique, et consigner l'écart.
- [Une montée de SQLite change le nombre de pas] → le plafond a 20 % de marge ; au-delà, nouveau relevé daté dans la PR de montée.
- [Un banc instable bloque une release] → le pic de mémoire a été relevé à 17,7 Mio pour un seuil de 48 ; le débit, à 4,85 et 7,33 Mio/s pour un plancher de 1,0.
- [La comparaison des deux tailles ne tourne plus à chaque build] → elle tourne sur toute PR qui touche `security/` et avant chaque release. Le build garde les délais préemptifs de 10 s sur les mêmes motifs.
- [Une page visée par une requête tardive est raccourcie] → le test du build par défaut nomme le fichier et la position.
- [Un document cite une requête tardive et fausse la mesure] → les pages et les changes désignent une requête par son fichier attendu, sans la recopier.

## Stratégie de vérification

- Requête : oracle, test de proportionnalité, test de plan, tests existants inchangés sauf l'attente de plan de l'exclusion.
- Bancs : tests Python des scripts à la limite et à la limite plus un ; exécution réelle en profil `ci`.
- Régression simulée : remettre l'ancienne requête doit faire échouer le plafond du second saut ; envoyer un segment de trop doit faire échouer l'égalité.
- Workflows : contrats du dépôt, puis un run réel de PR. L'appel par la release se constate au prochain tag.

## Traçabilité

| Exigence | Scénario | Conception | Tâche | Test ou preuve |
|---|---|---|---|---|
| `structural-relation-graph › Le voisinage structurel est lu par index, sans parcours complet` | Plan de requête | Lecture des relations entrantes | 2.4 | `SqliteGraphQueryPlanTest` |
| idem | Cible aux nombreuses définitions homonymes ; Appels qui doublonnent un import | idem | 2.5 | `SqliteGraphNeighborhoodProjectionTest` (existants) |
| idem | Contrat aux nombreuses implémentations | idem | 2.1 | `SqliteGraphNeighborhoodProjectionTest#theWorkStaysProportionalWithManyRequestedImplementations` |
| idem | Relation vers un nom défini aussi dans le fichier porteur | idem | 2.2 | `#aRelationInsideOneFileIgnoresAnotherDefinitionOfTheSameName` (existant) et `SqliteStructuralIncomingOracleTest` |
| `scale-benchmark-gate › Le profil ci plafonne le travail d'un graphe riche en appels` | les trois | Fixer un plafond | 1.1, 1.2, 2.6 | `StructuralGraphWorkBenchmarkTest`, `test_scale_budgets.py` |
| `scale-benchmark-gate › Le profil ci compte les segments vectorisés de fichiers longs` | les trois | Fixer un plafond | 1.3, 1.4 | `SemanticSegmentScaleBenchmarkTest`, `test_scale_budgets.py` |
| `performance-benchmark-thresholds › Les bancs du scanner et de la redaction couvrent les fichiers hors Java` | les trois | Performance et mesure | 1.5, 1.6 | `ProjectScannerCorpusBudgetBenchmarkTest`, `RedactionThroughputBenchmarkTest`, `test_benchmark_thresholds.py` |
| `performance-benchmark-thresholds › Le banc de redaction compare le coût de deux tailles` | les trois | Décisions | 5.1 | `RedactionThroughputBenchmarkTest`, `test_benchmark_thresholds.py` |
| `performance-benchmark-thresholds › Le pic de heap de l'indexation est mesuré par un job planifié et seuillé` | les quatre | Banc exigé par la release | 3.1, 3.4 | run de PR et liste des runs |
| `performance-benchmark-thresholds › Le débit de redaction est mesuré quand la redaction change` | les trois | Banc exigé par la release | 3.2, 3.4 | run de PR et liste des runs |
| `release-pipeline › La publication exige les bancs de mémoire et de débit de redaction` | les trois | Banc exigé par la release | 3.3 | `test-final-audit-contracts.sh`, bloc des bancs exigés par la release |
| `semantic-search-qualification › Les sujets traités tard dans un fichier se mesurent à la demande` | les quatre | Contrats d'interface | 4.1, 4.2 | `RealSemanticBenchmarkCorpusTest` |
| `test-suite-reliability › La suite par défaut n'impose pas de durée murale serrée` | les trois | Décisions | 5.2 | `ConfigurationSecretRedactionTest` |

## Questions ouvertes

Aucune.

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- Passe avant `audit-1227-s5-frontieres-et-contrats-types`, qui déplace le redacteur cité par `performance-benchmark-thresholds`.
- Vérifications d'après fusion : compteurs et débits sur `ubuntu-24.04`, run de PR du banc de mémoire, appel des deux bancs par la prochaine release.
