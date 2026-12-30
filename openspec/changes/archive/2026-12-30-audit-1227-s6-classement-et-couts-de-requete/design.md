# Design

**Profil :** complet (changement fonctionnel).

## Contexte

- [Existant vérifié] `ProjectScanner.classify` appelle `isTestFile` pour les seuls fichiers de catégorie SOURCE (`core/src/main/java/com/nexus/index/scan/ProjectScanner.java:144`). La règle reçoit des noms, pas le langage, alors que `classify` le connaît.
- [Existant vérifié] BE-0096 fixe la règle : « `*Test`, `*Tests`, `*IT` en Java et Kotlin », « `*.test.*` et `*.spec.*` en JavaScript et TypeScript ». Le code ne la suit pas entièrement.
- [Existant vérifié] `IndexDocumentPublisher.java:162-164` compare déjà la catégorie et réécrit le fichier. Le contrôle de fraîcheur ne la compare pas : c'est AUD-QUA-04.
- [Existant vérifié] V024 a créé `idx_symbols_lower_name` et `idx_symbols_file_lower_name`. V001 et V002 indexent `symbol_relations` par `(project_id, source_ref)` et `(project_id, target_ref)`.
- [Existant vérifié] `source_ref` et `target_ref` sont des noms qualifiés (`demo.OrderService#create(...)`), des symboles SCIP ou un chemin de fichier. Une égalité ou un préfixe sur la colonne ne trouverait donc jamais le nom court `Id`.
- [Existant vérifié] Les fournisseurs écrivent dans une relation le nom qualifié du symbole, celui de `symbols.qualified_name` (`JdtRelationCollector.java:163-184`, `ScipSnapshotMapper.java:101-139`).

## Objectifs / Hors objectifs

**Objectifs :**

- Appliquer BE-0096 à toutes les extensions déjà reconnues (`universal-text-indexing › Un fichier de test est reconnu par son nom selon son langage`).
- Garder le mot utile d'une requête en anglais (`context-file-fragments › Un mot vide de la requête n'est pas un terme retenu`).
- Fermer le dernier parcours complet de l'issue #216 (`symbol-search-scoping › Les usages d'un symbole de moins de trois caractères se cherchent par nom exact`).
- Décider du cache de redaction sur une mesure (`query-path-performance › Le coût de la redaction d'un contexte est mesuré`).

**Hors objectifs :**

- Détecter la langue d'une requête.
- Ajouter un index ou une table SQLite.
- Alléger les barrières de redaction de la sélection et de la sortie.

## Composants et responsabilités

| Composant | Rôle après le changement |
|---|---|
| `TestFileNaming` (`com.nexus.index.scan`, cible) | Table fermée des suffixes et préfixes de test par `SourceLanguage`. |
| `QueryStopWords` | Sépare la liste française de la liste anglaise et décide de « comment » selon les autres termes. |
| `SqliteRelationQueries` | Aiguille une requête courte vers la recherche par nom exact. |
| `SqliteSymbolSearch` | Garde le choix entre index global et index par fichier (`usesGlobalFuzzyPrefilter`), réutilisé tel quel. |
| `ScaleRegressionBenchmarkTest`, `scripts/verify-scale-budgets.py` | Mesurent et contrôlent la recherche courte d'usages. |
| Benchmark de redaction d'un contexte (`com.nexus.benchmark`, cible) | Donne la part de la redaction dans un contexte réel. |

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Quelles classes portent les quatre règles touchées ? | Projets et indexation, Recherche et classement, Contexte, Persistance | les quatre capacités modifiées | `docs/developer/large-scale-search.md#openspec-symbol-search-scoping` |
| Séquence nominale et erreurs | UML | Comment une recherche d'usages choisit-elle son chemin ? | Adaptateurs, Composition et CLI, Persistance | `symbol-search-scoping › Les usages d'un symbole de moins de trois caractères se cherchent par nom exact` | `docs/developer/large-scale-search.md#openspec-symbol-search-scoping` |
| Domaine | UML | Non applicable : aucun record ni port ne change ; `searchRelations(UUID, String, int)` garde sa signature. | | | |
| États | UML | Non applicable : le cycle de vie d'un projet indexé ne change pas. | | | |
| Persistance | entité-relation | Non applicable : aucune table, colonne ou migration ; les index de V001, V002 et V024 suffisent. | | | |
| Packages | organigramme | Non applicable : aucune arête nouvelle dans la matrice d'ARCH-0092 ; `index.scan` lit déjà `SourceLanguage`. | | | |
| Activité | organigramme | Quand « comment » est-il un mot vide ? Quand un cache de redaction est-il retenu ? | Recherche et classement, Contexte | `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu`, `query-path-performance › Le coût de la redaction d'un contexte est mesuré` | `docs/developer/context-building.md#openspec-context-file-fragments` |
| Cas d'utilisation | organigramme | Non applicable : aucun acteur, commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe n'intervient. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph indexation["Projets et indexation"]
        scanner["ProjectScanner"]
        naming["TestFileNaming (cible)"]
        publisher["IndexDocumentPublisher"]
    end
    subgraph contexte["Contexte"]
        windows["QueryWindowSelector"]
        factory["ContextFragmentFactory"]
        redactor["SensitiveContentRedactor"]
    end
    subgraph recherche["Recherche et classement"]
        stopwords["QueryStopWords"]
    end
    subgraph persistance["Persistance"]
        relations["SqliteRelationQueries"]
        symbols["SqliteSymbolSearch"]
        sqlite[("SQLite")]
    end
    scanner -.->|langage et nom| naming
    scanner -->|catégorie| publisher
    factory --> windows
    factory -->|fichier entier| redactor
    windows -->|termes retenus| stopwords
    relations -.->|choix de l'index de nom| symbols
    relations --> sqlite
    symbols --> sqlite
```

Trait plein : appel existant ; pointillé : appel ajouté.

## Modèle de domaine et invariants

Règle de nom d'un test, sur le nom sans sa dernière extension :

| `SourceLanguage` | Extensions | Règle | Casse |
|---|---|---|---|
| JAVA | `.java` | finit par `Test`, `Tests` ou `IT` | exacte |
| KOTLIN | `.kt`, `.kts` | finit par `Test`, `Tests` ou `IT` | exacte |
| PYTHON | `.py` seulement | commence par `test_` ou finit par `_test` | ignorée |
| JAVASCRIPT | `.js`, `.jsx`, `.mjs`, `.cjs` | finit par `.test` ou `.spec` | ignorée |
| TYPESCRIPT | `.ts`, `.tsx`, `.mts`, `.cts` | finit par `.test` ou `.spec` | ignorée |

- La règle des répertoires (`src/test`, `src/it`, `test`, `tests`, `__tests__`) ne change pas et passe avant.
- La règle suit le langage : une extension ajoutée à un langage reçoit la règle sans autre modification.
- Une règle ne retire aucun fichier de l'index. Elle change sa catégorie, donc son type de candidat.

Un usage d'un symbole court est une relation dont une extrémité est exactement un symbole du projet portant ce nom. Une relation d'un de ses membres (`demo.Id#value()`) n'est pas un usage de `Id`.

## Traitements et interactions

### Recherche d'usages (diagramme de séquence UML)

```mermaid
sequenceDiagram
    actor C as Client CLI, REST ou MCP
    participant App as NexusApplication
    participant Rel as SqliteRelationQueries
    participant Sym as SqliteSymbolSearch
    participant DB as SQLite
    C->>App: findUsages(projet, symbole, limite)
    App->>Rel: searchRelations
    alt trois points de code ou plus
        Rel->>DB: relation_search_fts, puis contrôle LIKE
        DB-->>Rel: relations triées
    else un ou deux points de code
        Rel->>Sym: part du projet dans la base
        Sym-->>Rel: index de nom global ou par fichier
        Rel->>DB: noms qualifiés, puis relations par source et par cible
        DB-->>Rel: relations triées, limitées
    else erreur SQLite
        DB-->>Rel: SQLException
        Rel-->>App: erreur de persistance, message actuel
    end
    Rel-->>App: liste, vide si aucun symbole ne porte ce nom
    App-->>C: réponse projetée
```

Forme de la requête courte : les noms qualifiés sont lus une fois (`WITH … AS MATERIALIZED`), puis joints par `CROSS JOIN` à chacun des deux index de relations. `CROSS JOIN` fixe l'ordre de jointure : dans un essai, SQLite avait sinon parcouru l'index des relations. Exigence : `symbol-search-scoping › Les usages d'un symbole de moins de trois caractères se cherchent par nom exact`.

### Statut de « comment » (organigramme, adaptation d'activité UML)

```mermaid
flowchart TD
    A["Termes distincts d'au moins 2 caractères"] --> B["Retirer les mots vides, sauf « comment »"]
    B --> C{"« comment » présent ?"}
    C -- non --> F["Termes restants"]
    C -- oui --> D{"Un autre mot vide français dans la requête ?"}
    D -- oui --> E["Retirer « comment »"]
    D -- non --> F
    E --> F
    F --> G{"Au moins un terme restant ?"}
    G -- oui --> H["Termes retenus"]
    G -- non --> I["Tous les termes d'origine sont retenus"]
```

Exigence : `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu`.

### Décision sur le cache de redaction (organigramme, adaptation d'activité UML)

```mermaid
flowchart TD
    A["Mesurer des contextes réels, premier et second passage"] --> B{"La redaction est-elle le premier poste de la matérialisation ?"}
    B -- non --> N["Pas de cache, constat fermé sur la mesure"]
    B -- oui --> C["Essayer un cache borné sur une branche"]
    C --> D{"Le second passage gagne-t-il plus que la dispersion entre exécutions ?"}
    D -- non --> N
    D -- oui --> E["Compléter les specs et l'ADR, puis livrer le cache"]
```

Exigence : `query-path-performance › Le coût de la redaction d'un contexte est mesuré`.

## États et transitions

Sans objet : aucun état ajouté.

## Contrats d'interface

- CLI `usages`, REST `/usages` et MCP `find_usages` gardent leurs paramètres, leurs clés, leur limite et leur ordre.
- Une requête courte sans symbole de ce nom rend une liste vide, sans erreur, comme aujourd'hui pour une recherche sans résultat.

## Persistance et intégrité

- [Décision] Aucune migration. Un index existant sert la nouvelle requête sans reconstruction.
- La recherche lit `symbols` et `symbol_relations`, canoniques. Aucun dérivé à synchroniser.
- La catégorie est corrigée par l'indexation incrémentale. Aucune migration d'invalidation : le fichier lexical est réécrit avec sa nouvelle catégorie, et les autres fichiers restent valides.
- Une nouvelle politique de redaction remet de toute façon les projets à `NOT_INDEXED` si les deux changes sortent dans la même version.

## Transactions, concurrence et idempotence

Lecture seule sur une connexion, sous le verrou partagé du projet, comme aujourd'hui. Aucune écriture ajoutée.

## Sécurité et isolation

- La requête reste paramétrée. Les noms d'index viennent de constantes.
- La recherche reste limitée au projet, pour les symboles comme pour les relations.
- La mesure de redaction ne rapporte que des durées et des compteurs, jamais un contenu, un chemin ou une requête du dépôt mesuré.
- [Proposition] Contraintes d'un éventuel cache, à reprendre dans les specs s'il est retenu :
  - seulement en mémoire, dans un processus durable (REST, MCP), borné en entrées et en octets, éviction du plus ancien accès ;
  - clé : empreinte SHA-256 du contenu et `SensitiveContentRedactor.POLICY_VERSION` ;
  - valeur : le texte déjà redigé, jamais le texte source ; un refus pour secret trop long n'est pas gardé ;
  - les redactions de la sélection, du bundle et de la sortie restent en place.

## Erreurs et reprise

Les erreurs SQLite gardent leur message. Aucune nouvelle erreur.

## Observabilité

Aucun journal ajouté. Les mesures sont dans les rapports de benchmark.

## Performance et mesure

Essais locaux du 27/12/2026, SQLite 3.50.4 par Python, base synthétique de 1 000 000 de symboles et 1 000 000 de relations, médiane de cinq passages. Ils comparent des formes de requête ; ils ne qualifient pas la version embarquée.

| Requête | `LIKE` actuel | Nom exact |
|---|---|---|
| Un symbole, 21 relations | 900 ms | 0,3 ms |
| 10 000 symboles du même nom | 313 ms | 104 ms |
| Aucun symbole | 760 ms | 0,2 ms |

- Le coût suit le nombre de symboles qui portent ce nom et leurs relations, plus le nombre total de relations.
- Les budgets de chaque palier sont fixés sur la mesure du benchmark Java, avec la méthode décrite pour `symbolShort` dans `docs/developer/scale-regression-benchmark.md`. Ils ne sont pas inventés ici.
- L'audit a mesuré la redaction seule : 172 ms de médiane pour 100 fichiers du dépôt (752 Ko), 2 662 ms pour un fichier de 8 Mio. Il manque sa part dans un contexte complet.

### Résultats du 30/12/2026 (provisoires)

Détail et dispersion : [relevé](../../../../docs/project/history/usages-courts-et-redaction-de-contexte-2026-12-30.md).

- Usages courts, p95 à 1 000 000 de relations : 3,8 ms au plus pour un nom présent et 2,8 ms pour un nom absent, contre 472 et 723 ms avec `LIKE`.
- Redaction d'un contexte, deux lancements de 25 contextes : part médiane de 0,79 à 0,88 de la matérialisation ; matérialisation médiane de 477 puis 393 ms au premier lancement, 316 puis 264 ms au second (premier et second passage).
- La redaction est rejouée une fois, après les deux passages : elle leur est commune, et la part ne varie que par la matérialisation.
- Règle de décision : la redaction est le premier poste. Recommandation : essayer un cache borné dans un change séparé, avec son ADR ; la dernière question de l'organigramme (gain contre dispersion) se tranche sur cet essai. Aucun cache n'est écrit ici.

## Compatibilité, migration et retour arrière

- [Écart] Pour un ou deux caractères, `find_usages` ne rend plus :
  - une relation dont le nom contient seulement la requête (`Grid` pour `id`) ;
  - une relation vers un membre de ce symbole, dont le nom est différent ;
  - une relation vers un type externe que le projet ne définit pas.
  Une requête de trois caractères ou plus les trouve toujours.
- Un symbole à majuscule non ASCII n'est pas trouvé par sa forme minuscule : `LOWER` de SQLite ne traite que l'ASCII. Cette limite existe déjà.
- Un fichier reclassé TEST peut changer de rang ou sortir d'un filtre `requestedSources` limité à FILE. C'est l'effet voulu par BE-0096.
- Retour arrière : annuler le commit. Pour les catégories, une version antérieure les recalcule à l'indexation suivante.

## Décisions

- [Décision] Usages courts : passer par le nom du symbole, puis par l'égalité du nom qualifié. Écartés, après essai sur la même base :
  - deux index d'expression sur le dernier segment des références : environ 13,6 s de plus pour écrire 1 000 000 de relations, soit plus que la marge du plafond de peuplement ;
  - une seconde table FTS5 par mots : une migration, des triggers et environ 3 s de plus par million de relations, pour trouver aussi des noms de packages.
- [Décision] Égalité sans préfixe, à la différence des symboles. Un préfixe d'une lettre désigne des milliers de symboles. Sur 300 000 lignes, il a demandé jusqu'à 1,1 s par les noms, et 0,5 s par un parcours ordonné sans résultat. Une coupure à un seuil serait muette, car la réponse n'a pas de champ de diagnostic. Pour élargir, l'utilisateur ajoute un caractère.
- [Décision] « comment » dépend des autres termes. Écarté : le retirer de la liste, solution plus courte de l'audit. Une question française comme « comment calculer le budget » ouvrirait alors ses fenêtres sur les premières lignes qui contiennent « comment ».
- [Décision] Table par langage dans `index.scan`, pas dans `SourceLanguage` : BE-0096 réserve ce type à la reconnaissance du langage.
- [Décision] Pas de cache de redaction dans ce change. La règle de décision ci-dessus évite un seuil inventé.
- [Décision] Aucune dépendance. Si un cache est retenu, `LinkedHashMap` en ordre d'accès suffit : `PersistentGitContextSourceProvider` et `RepositoryGlobMatcher` l'utilisent déjà.

## Risques / Compromis

- Le nom qualifié d'un fournisseur peut différer entre symboles et relations → l'usage court est alors manqué ; un test par fournisseur embarqué couvre JavaParser, JDT LS, SCIP et MINOS sur leurs fixtures.
- Une question française dont le seul mot vide est « comment » (« comment fonctionne Lucene ») garde ce terme → les lignes qui contiennent aussi `lucene` ont une meilleure note.
- `*IT` en majuscules classe aussi `AUDIT.kt` comme test → même comportement qu'en Java aujourd'hui, voulu par BE-0096.
- La mesure de redaction varie selon la machine → comparer deux passages du même processus et publier la dispersion.

## Stratégie de vérification

- Limite de longueur : 2 points de code, puis 3, et un caractère hors plan de base qui compte pour un seul.
- Limite de résultats : 10 relations rendues sur 11.
- Plan `EXPLAIN QUERY PLAN` contrôlé pour les deux index de nom, comme `SqliteGraphQueryPlanTest`.
- Tests positifs et négatifs pour chaque règle de nom.
- AUD-TST-07 : contexte dont le budget est épuisé, avec et sans `explain`, et secret refusé ; publication avec un puis deux échecs de fermeture, l'erreur secondaire étant jointe à la première.

## Traçabilité

| Exigence | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `universal-text-indexing › Un fichier de test est reconnu par son nom selon son langage` | Suffixe IT en Kotlin | Modèle de domaine | 1.1 | `ProjectScannerTest` |
| idem | Modules JavaScript et TypeScript | Modèle de domaine | 1.1 | `ProjectScannerTest` |
| idem | Nom proche d'un test | Modèle de domaine | 1.1 | `ProjectScannerTest` |
| idem | Langage sans règle de nom | Modèle de domaine | 1.1 | `ProjectScannerTest` |
| idem | Projet indexé avant la règle | Persistance et intégrité | 1.2 | `ProjectIndexingServiceTest` |
| `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu` | Requête en français avec mots vides | Statut de « comment » | 2.2 | `ContextFragmentFactoryFileWindowsTest` |
| idem | Requête faite seulement de mots vides | Statut de « comment » | 2.2 | `ContextFragmentFactoryFileWindowsTest` |
| idem | Mot vide inclus dans un identifiant | Statut de « comment » | 2.2 | `ContextFragmentFactoryFileWindowsTest` |
| idem | Terme accentué proche d'un mot vide | Statut de « comment » | 2.2 | `ContextFragmentFactoryFileWindowsTest` |
| idem | Comment dans une requête en anglais | Statut de « comment » | 2.1, 2.2 | `QueryStopWordsTest`, `ContextFragmentFactoryFileWindowsTest` |
| idem | Comment dans une question en français | Statut de « comment » | 2.1, 2.2 | `QueryStopWordsTest`, `ContextFragmentFactoryFileWindowsTest` |
| `symbol-search-scoping › Les usages d'un symbole de moins de trois caractères se cherchent par nom exact` | Nom exact | Recherche d'usages | 3.1 | `SqliteIndexedSubstringSearchTest` |
| idem | Deux symboles de même nom | Recherche d'usages | 3.1 | `SqliteIndexedSubstringSearchTest` |
| idem | Requête de trois caractères | Recherche d'usages | 3.1 | `SqliteIndexedSubstringSearchTest` |
| idem | Limite atteinte | Recherche d'usages | 3.1 | `SqliteIndexedSubstringSearchTest` |
| idem | Projet voisin | Sécurité et isolation | 3.1 | `SqliteIndexedSubstringSearchTest` |
| idem | Plan de requête | Recherche d'usages | 3.2 | `SqliteIndexedSubstringSearchTest` |
| `› La recherche courte d'usages est mesurée sous budget` | Rapport du benchmark | Performance et mesure | 3.4 | `ScaleRegressionBenchmarkTest` |
| idem | Mesure absente | Performance et mesure | 3.5 | `scripts/tests/test_scale_budgets.py` |
| idem | Budget dépassé | Performance et mesure | 3.5 | `scripts/tests/test_scale_budgets.py` |
| `query-path-performance › Le coût de la redaction d'un contexte est mesuré` | Rapport du benchmark | Décision sur le cache | 4.1 | `ContextRedactionCostBenchmarkTest` |
| idem | Contenu servi inchangé par la mesure | Sécurité et isolation | 4.1 | `ContextRedactionCostBenchmarkTest` |

## Questions ouvertes

Aucune.

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- Aucun cache de redaction dans ce change, quel que soit le résultat de la mesure : la branche « cache » de l'organigramme et de la proposition devient une recommandation pour un change séparé, avec son ADR.
- Python : la règle de nom vaut pour `.py` seulement, comme l'écrit BE-0096.
- Budgets de `relationShort` et `relationShortMissing` : environ quatre fois la mesure locale, comme `symbolShort` ; relecture sur `ubuntu-24.04` après la fusion.
