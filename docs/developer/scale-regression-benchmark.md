# Benchmark de régression scale

Ce benchmark complète les portfolios réels de l'Itération 16 avec un corpus **synthétique, hermétique et reproductible**. Il couvre les limites historiques de #23 et la qualification de la recherche SQLite indexée de #216. Il ne remplace pas les baselines réelles I16.

## Harness et rapports

Harness principal :

```text
core/src/test/java/com/nexus/benchmark/ScaleRegressionBenchmarkTest.java
```

Workflow :

```text
.github/workflows/scale-benchmark.yml
```

Ce workflow s'exécute sur **toute** pull request vers `main` : son déclencheur `pull_request` ne filtre aucun chemin, ce qui garantit que le check `Hermetic scale benchmark` existe sur chaque PR. Sa première étape après le checkout, `Detect scale-sensitive changes`, compare la PR à sa base (`git diff base...head`) et confronte les fichiers modifiés à la liste `WATCHED_PATHS`. Si aucun chemin surveillé n'est touché, le job conclut en succès sans mesurer, avec une notice et un résumé de job « Aucun chemin surveillé n'est touché » ; sinon il mesure et compare aux budgets. Les déclenchements `workflow_call` et `workflow_dispatch` mesurent toujours.

`WATCHED_PATHS` est la liste unique des chemins surveillés. Après merge, `.github/workflows/main-push-scale-benchmark.yml` rappelle le workflow sur chaque push `main` qui touche **exactement ces chemins** (wrapper inclus) : un merge, ou une combinaison de merges, est donc re-benchmarké sur `main` dès qu'il touche une zone surveillée. GitHub Actions ne partage pas un filtre `paths` entre deux fichiers de workflow ; le filtre push du wrapper recopie donc la liste, et `scripts/release/test-operational-doc-contracts.sh` fait échouer NEXUS CI si les deux divergent, si le déclencheur `pull_request` retrouve un filtre `paths`, ou si le nom du check change.

Le groupe de concurrence commence par `github.workflow`, qui désigne le workflow appelant en `workflow_call`. Sur une PR qui modifie le wrapper, le run direct (`Hermetic scale benchmark`) et celui du wrapper (`benchmark / Hermetic scale benchmark`) ont donc des groupes distincts et aucun n'annule l'autre.

Le check `Hermetic scale benchmark` est obligatoire dans le ruleset `Protect main`, et le run post-merge sur `main` reprend toute combinaison de merges qui touche un chemin surveillé.

Pour vérifier la détection sur une PR de documentation seule, ouvrir le run du check `Hermetic scale benchmark` : l'étape `Detect scale-sensitive changes` affiche la notice, les étapes suivantes sont marquées ignorées et le job dure quelques secondes.

Version du protocole :

```text
config/scale-benchmark-protocol
```

Le rapport général est écrit dans `target/scale-benchmark.json`. Sur toute pull request scale-sensitive, le workflow lance en plus `ScaleRegressionBenchmarkTest` avec le profil `full` et `sqliteOnly=true`, puis conserve `target/scale-benchmark-sqlite-full.json` comme preuve dédiée de la courbe SQLite 10k / 100k / 500k / 1M. Le reste des gates graph, fédération, concurrence et sémantique utilise le profil demandé (`ci` par défaut en PR) ; une qualification `full` globale reste disponible par déclenchement explicite.

Cette séparation évite qu'un changement SQLite soit confondu avec une dérive indépendante du graphe à 1M, tout en imposant réellement les quatre paliers demandés par #216.

Le workflow conserve `target/scale-benchmark-base.json` et compare la population base/candidat sur le même runner avec **le même harness candidat**. Ce harness est copié dans le worktree de base, sans modifier son code de production. La compatibilité est admise pour une même version et pour les transitions 4 → 6 et 5 → 6 : ces transitions conservent donc le gate relatif. Pour une base antérieure incompatible, le stockage reste comparé et les plafonds absolus du candidat restent obligatoires.

Le job possède un timeout de 45 minutes et les tests scale un timeout JUnit de 20 minutes.

## Profils

### `ci`

Profil général des pull requests :

- SQLite général : 10k et 100k ;
- portfolio : 10 et 25 projets ;
- concurrence : 25k symboles par projet ;
- sémantique : 5k documents ;
- graphe : 100k symboles/relations.

En complément, une PR scale-sensitive exécute la courbe SQLite dédiée en `full` : 10k, 100k, 500k et 1M symboles/relations.

### `full`

Profil global de décision/régression :

- SQLite : 10k, 100k, 500k et 1M ;
- portfolio : 10, 25, 50 et 100 projets ;
- concurrence : 100k symboles par projet ;
- sémantique : 20k documents ;
- graphe : 1M symboles/relations.

Exécution locale Windows :

```powershell
.\scripts\measure-scale-regression.ps1 -Profile full
```

### Graphe riche en appels

Le graphe de `GraphScaleRegressionBenchmarkTest` ne porte que des imports, dans les profils `ci` et `full`. `-Dnexus.scale.benchmark.callPercent=<0 à 100>` remplace cette part des relations par des `CALLS`, pour mesurer à la demande les requêtes structurelles de [search-ranking.md](search-ranking.md#openspec-structural-relation-graph). `-Dnexus.scale.benchmark.callsRepeatImports=true` donne à chaque appel la cible d'un import du même fichier : la projection lit alors tous les appels sans y trouver d'arête nouvelle, son cas le plus coûteux. Aucun budget ne porte sur ces variantes.

```bash
./mvnw -B -ntp -pl core test -Dtest=GraphScaleRegressionBenchmarkTest -Dnexus.scale.benchmark.enabled=true -Dnexus.scale.benchmark.callPercent=90 -Djacoco.skip=true
```

## Qualification SQLite #216

Pour chaque palier, `ScaleRegressionBenchmarkTest` mesure :

- symbole exact : `BenchSymbol00000010` ;
- substring présent : `ScaleNeedle` ;
- substring absent : `DefinitelyAbsentScaleToken` ;
- relation substring : `TargetNeedle` ;
- usages d'un symbole de deux caractères : `Zq`, cible de 21 relations, puis `qx`, absent ; ce symbole est ajouté après les autres mesures ;
- chargement ciblé de 100 chemins via `findFiles(projectId, paths)` ;
- population et taille des fichiers SQLite.

Depuis V008, les recherches de trois points de code Unicode ou plus passent par deux projections dérivées FTS5/trigram :

```text
symbol_search_fts
relation_search_fts
```

Les projections sont **contentless**, utilisent `detail=none` et `columnsize=0`. Elles ne dupliquent donc ni le contenu canonique, ni les positions, ni la table FTS `docsize`; elles conservent uniquement les posting lists nécessaires à la découverte de candidats. Les valeurs de référence restent dans `symbols` et `symbol_relations`.

Les mutations canoniques sont placées par triggers dans `symbol_search_pending` / `relation_search_pending`. Chaque entrée pending mémorise le premier texte ancien lorsqu'une suppression de tokens est nécessaire ; le texte à insérer est relu depuis les tables canoniques au flush. Les suppressions sont appliquées avec la commande FTS5 spéciale `delete`, puis les insertions sont projetées par `INSERT ... SELECT`. Le repository regroupe les écritures canoniques par lots SQL bornés de 128 lignes. Le benchmark vide le lot SQL résiduel toutes les 5 000 lignes et commit toutes les 50 000 lignes ; la projection FTS est mise à jour au bump de `project_index_generations`.

Le repository transforme une requête en intersection de trigrams de trois points de code. Comme `detail=none` ne conserve pas les positions, les candidats FTS sont ensuite revalidés contre les valeurs canoniques avec la sémantique `contains`. Cette étape élimine les faux positifs possibles d'une simple intersection de trigrams sans réintroduire un scan complet de la table.

Le préfiltre fuzzy reste compatible avec la sémantique historique (premier caractère + longueur ±3), mais son jeu de candidats est borné **avant** son union avec les candidats FTS. Depuis V015, le préfiltre part des fichiers du projet et sonde `idx_symbols_file_fuzzy_prefilter` (première colonne `file_id`) ; la sélection reste déterministe (tri par nom qualifié, chemin, ligne, fournisseur) et son coût ne dépend que du projet ciblé ([large-scale-search.md](large-scale-search.md#sqlite-et-symboles)).

Un trigram ne peut pas indexer une chaîne d'un ou deux points de code. Une requête de symboles aussi courte cherche l'égalité puis le préfixe du nom par index (V024) ; une requête de relations cherche les symboles de ce nom exact, puis leurs relations, par index.

`SqliteIndexedSubstringSearchTest` qualifie explicitement :

- SQLite embarqué >= 3.34 ;
- `ENABLE_FTS5` ;
- tokenizer `trigram` ;
- projection `content=''`, `detail=none`, `columnsize=0` ;
- commande FTS5 `delete` avec l'ancien texte ;
- plan `VIRTUAL TABLE INDEX` ;
- flush de génération ;
- maintien de 5 000 lignes en attente jusqu'au flush de génération ;
- recherche par nom des requêtes très courtes.

Le scénario de recovery vérifie qu'une ancienne table `schema_migrations` sans `script_sha256` est complétée additivement avant la reprise du migrateur. Les FTS sont dérivés : une reconstruction commence par `delete-all` puis les reconstruit depuis les tables canoniques.

## Protocole 6

Le protocole 4 a introduit le regroupement des écritures canoniques en lots SQL bornés. Le protocole 5 a introduit l'échauffement et les échantillons bruts. Le protocole **6** conserve ces écritures et répète les peuplements de tous les paliers de la courbe dédiée :

- deux peuplements de 10k sur des bases séparées chauffent le chemin JVM/JDBC/FTS ; leurs durées restent publiées dans `populationWarmupSamplesMs`, à titre de diagnostic, sans être comparées aux plafonds des mesures après échauffement ;
- la courbe dédiée `sqliteOnly=true` utilise la médiane de trois peuplements de bases neuves à chaque palier, publiés dans `populationSamplesMs` ; le rapport général conserve trois mesures à 10k et une mesure aux grands paliers pour borner son coût ;
- les lectures et le portfolio utilisent deux échauffements et vingt mesures, publiées dans `samplesMicros` ; le p95 est la 19e valeur triée, au lieu du maximum de cinq valeurs (trois pour le contexte) ;
- `nexus.scale.benchmark.sqliteOnly=true` limite les runs dédiés à la courbe SQLite ; le rapport général conserve tous les scénarios.

Les plafonds absolus de latence sont ceux des [budgets SQLite p95](#budgets-sqlite-p95) ; ceux de population sont décrits ci-dessous, avec le plafond absolu de 1M. Le stockage est comparé à la base de la PR sur le même runner.

Le gate vérifie que les deux durées d'échauffement sont présentes, finies et positives ou nulles. Le plafond 10k de 1,4 s et la comparaison relative s'appliquent à la médiane des trois peuplements suivants. La durée globale du profil `full` (au plus 240 s, tous scénarios du rapport général compris : `stagedPublication` et `singleProjectFuzzy` y comptent pour une cinquantaine de secondes) et les timeouts du job bornent toujours l'exécution complète, échauffement compris.

Les plafonds de population portent sur la courbe dédiée quand `scale-benchmark-sqlite-full.json` est présent (pull request), sinon sur le rapport général (`workflow_call` d'une release, `workflow_dispatch`). Dans la courbe dédiée, le palier 1M est la médiane de trois peuplements : un unique échantillon perturbé est conservé dans le rapport sans changer la médiane, et un ralentissement présent dans au moins deux échantillons reste détecté. Le rapport général n'a qu'un peuplement à 1M. La courbe dédiée, plus longue, est exécutée séparément du rapport général et demeure soumise au timeout JUnit de 20 minutes et au timeout du job de 45 minutes.

À 1M, la durée de peuplement dépend surtout de la vitesse du runner, qui ralentit tous les paliers dans la même proportion, alors que les échantillons d'un même run sont proches et que le rapport 1M/500k d'un même rapport est stable, rapport général ou courbe dédiée ; l'ordre des scénarios, le heap et l'échauffement sont identiques dans les deux rapports ([relevé du 2026-11-11](../project/history/population-1m-runners-2026-11-11.md)). Le plafond de 1M vaut donc `min(48 906 ms, max(40 s, 2,6 × population 500k du même rapport))`. Le plafond absolu de 1M, **48 906 ms**, vaut 1,20 fois la plus grande mesure admise du relevé (40 755 ms, run de release v0.2.0) ; il s'applique au rapport général comme à la courbe dédiée, avec ou sans base comparable. Une croissance plus que proportionnelle de 1M est refusée par le rapport 2,6. Hors PR, où aucune base comparable n'existe, un ralentissement uniforme de tous les paliers est refusé dès que 1M dépasse 48 906 ms ou que 500k dépasse 20 s. En PR, la comparaison relative à la base sur le même runner le refuse en plus au-delà de 20 % (ou du jitter). Le message `population-safety` de 1M donne la population, le plafond appliqué, le plafond proportionnel et le plafond absolu. Relever le plafond absolu demande une PR qui change le script et cette page, avec un relevé de mesures dans `docs/project/history/`.

Le gate est exécutable localement avec `python scripts/verify-scale-budgets.py target`. L'option `--require-base` impose la preuve PR et les quatre paliers. Un lancement manuel `full` peut être vérifié sans baseline de PR. Les tests `python -m unittest discover -s scripts/tests -p test_scale_budgets.py` vérifient notamment que les régressions 990/289 ms de population et 168,577/160 ms de recherche sont toujours refusées.

### Budgets SQLite p95

| Palier | Exact | Contains | Miss | Relation | Short | Usage court | Usage court absent |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 10k | 50 ms | 30 ms | 30 ms | 25 ms | 30 ms | 10 ms | 8 ms |
| 100k | 250 ms | 150 ms | 150 ms | 100 ms | 60 ms | 10 ms | 8 ms |
| 500k | 1 000 ms | 600 ms | 600 ms | 400 ms | 120 ms | 10 ms | 8 ms |
| 1M | 2 000 ms | 1 200 ms | 1 200 ms | 800 ms | 150 ms | 15 ms | 12 ms |

#### Usages d'un nom court (`relationShort`, `relationShortMissing`)

Les deux budgets valent environ quatre fois le plus grand p95 de deux lancements locaux ([relevé du 2026-12-30](../project/history/usages-courts-et-redaction-de-contexte-2026-12-30.md)). Ils sont provisoires : à relire au premier run complet sur `ubuntu-24.04`. L'ancienne recherche `LIKE` les dépasse à chaque palier. Le protocole reste en version 6 : la population et les mesures existantes ne changent pas.

#### Recherche courte (`symbolShort`)

`symbolShort` mesure `SqliteSymbolSearch.searchSymbols` pour la requête `be`, préfixe de presque tous les symboles `BenchSymbol%08d` : c'est le cas le plus coûteux du bras court (égalité puis préfixe du nom en minuscules, index V024). Avant V024 ce bras cherchait une sous-chaîne (`LIKE '%be%'`) et parcourait tous les symboles du projet, à un coût linéaire.

Source des budgets `Short` (mesure locale du 2026-12-18, sqlite-jdbc, profil `ci`, `-Dnexus.scale.benchmark.sqliteOnly=true`, p95 de la requête `be`) :

| Palier | Avant V024 (LIKE) | Après V024 |
|---:|---:|---:|
| 10k | 12,4 ms | 7,8 ms (7,6 à 8,8 sur trois lancements) |
| 100k | 106,8 ms | 7,5 ms (7,0 à 9,4 sur trois lancements) |

Les budgets 10k et 100k valent environ quatre fois la mesure après V024 (30 et 60 ms), de même ordre que le rapport entre budget et mesure des autres requêtes. Les budgets 500k et 1M (120 et 150 ms) étaient extrapolés d'un coût indépendant de la taille de la base : le bras trié lit au plus 10 001 candidats avant de passer au parcours ordonné. Deux lancements locaux du 2026-12-30 le confirment, à 10 ms au plus.

Coût des deux index de V024 : voir [Coût de peuplement des index de V024](#coût-de-peuplement-des-index-de-v024).

#### Coût de peuplement des index de V024

Mesure locale du 2026-12-18 (`-Dnexus.scale.benchmark.profile=full -Dnexus.scale.benchmark.sqliteOnly=true`, trois lancements chacun en alternance base / deux index / index global seul, médiane de chaque `populationMs`, qui est déjà la médiane de trois peuplements) :

| Palier | Base (`main`) | Deux index (V024) | Index global seul |
|---:|---:|---:|---:|
| 10k | 245 ms | 256 ms (+4,5 %) | 243 ms (-1 %) |
| 100k | 2 305 ms | 2 559 ms (+11 %) | 2 499 ms (+8 %) |
| 500k | 13 420 ms | 15 423 ms (+15 %) | 13 768 ms (+2,6 %) |
| 1M | 31 830 ms | 38 427 ms (+20,7 %) | 33 056 ms (+3,8 %) |

Taille de la base à 1M : 922,9 Mo, 989,1 Mo (+7,2 %) et 954,9 Mo (+3,5 %). Le `symbolShort` p95 reste de 5 à 10 ms avec l'une ou l'autre variante sur ce banc à projet seul.

Le run CI de la PR (même runner pour la base et le candidat) a donné à 1M 33 278 ms pour la base et 40 773 ms pour le candidat (+22,5 %), au-dessus du plafond relatif de 1,20 (39 933 ms) ; les autres paliers passaient (500k : 16 990 ms contre 14 580 ms, plafond 17 496 ms).

Arbitrage : l'index `(file_id, LOWER(name))` porte presque tout le surcoût. Le retirer ramènerait le peuplement à +4 % mais ferait dépendre le coût de la requête courte d'un projet minoritaire des symboles des autres projets : l'index global seul est parcouru sur tout l'intervalle du préfixe, tous projets confondus, avant le filtre de projet (le plan « contraint par `file_id` » que `symbol-search-scoping › La recherche de symboles est scopée projet avant le tri` exige n'existerait plus). L'équité entre projets, dans la portée démontrée par `SqliteSymbolSearchScopingTest` (voir la limite ci-dessous), prime sur un surcoût de peuplement ponctuel (indexation, une fois par projet) : les deux index sont conservés et le facteur relatif du palier 1M passe de 1,20 à 1,35, soit le coût mesuré (+20,7 % local, +22,5 % en CI) plus une marge d'environ 0,12. Le plafond absolu (48 906 ms) et le plafond proportionnel au palier 500k ne changent pas. Les paliers 10k à 500k gardent 1,20 : le palier 500k (+15 % local, +16,5 % en CI) n'a que 3 à 5 points de marge, donc un risque de faux rouge au moindre bruit, et est à surveiller.

Portée démontrée : la requête courte d'un projet seul dans sa base (index global) et, pour un projet minoritaire, la phase de comptage et le bras trié sous le seuil de 10 000 candidats (index `(file_id, LOWER(name))`, plan vérifié par `SqliteSymbolSearchScopingTest`). Non mesuré : au-delà de 10 000 candidats, le bras ordonné parcourt l'index global `idx_symbols_qualified_name` puis filtre par projet ; le coût d'un projet minoritaire dans une base à plusieurs projets n'y est donc pas borné par sa taille et dépend des autres projets. Cette limite est consignée, sans mesure multi-projet.

Réserve sur le facteur 1,35 : une fois ce changement fusionné, la base de comparaison de la PR suivante contiendra déjà `V024` ; le facteur reste pourtant 1,35 pour toute régression future, ce qui desserre le contrôle de 1,20 à 1,35 sur le palier 1M sans qu'une régression le justifie. C'est un relâchement à revoir à la première base mesurée avec `V024` (suite à créer par le mainteneur : revenir à 1,20 si le peuplement mesuré sur cette base ne dépasse pas 1,20 de la précédente).

#### Index ordonné par fichier et par genre, écarté

Un index `symbol_relations(file_id, kind, target_ref)` donnerait au voisinage structurel du graphe les relations d'un fichier déjà triées. Il coûte trop au peuplement, sur les runners de la PR #484 (médianes à 1M) :

| Variante | Peuplement à 1M par rapport à `main` | Plafond franchi |
|---|---|---|
| ajouté à l'index de `V012` | +22 à +31 % de 100k à 1M ; 49 626 ms à 1M | absolu à 1M (48 906 ms) |
| à la place de l'index de `V012` | 43 918 ms pour 40 047 ms (+10 %) | proportionnel au palier 500k (43 693 ms) |

Le graphe lit donc par l'index de `V012` et trie les relations de chaque fichier demandé ([search-ranking.md](search-ranking.md#openspec-structural-relation-graph)).

Autres plafonds SQLite :

- lookup de 100 fichiers : <= 30 ms p95 ;
- population : <= 1,4 s / 5 s / 20 s aux paliers 10k / 100k / 500k, plafond de 1M décrit au [protocole 6](#protocole-6) ;
- base à 1M : taille candidat <= taille de la base de la PR × 1,20, mesurées sur le même runner ;
- lorsque base et candidat sont mesurés avec le même harness compatible, population candidat <= `max(base × facteur, base + jitter)` avec jitters 0,2 / 0,5 / 1,5 / 3 s et un facteur de 1,20, sauf à 1M où il vaut 1,35 (`population_relative_factor` de `scripts/verify-scale-budgets.py`, voir [Coût de peuplement des index de V024](#coût-de-peuplement-des-index-de-v024)) ;

Le gate dédié PR exige exactement les quatre paliers SQLite dans `scale-benchmark-sqlite-full.json`.

## Réindexation sur base peuplée

Le rapport général (hors `sqliteOnly=true`) porte la clé `reindexExistingFiles`. `ScaleRegressionBenchmarkTest` peuple d'abord un projet de 100 000 symboles et 100 000 relations (1 000 fichiers de 100 symboles), puis réécrit des fichiers **déjà indexés** par le chemin d'écriture de l'indexation (`writePath` : `openWriteSession/stage/publish`) : session ouverte, analyses mises en attente par lots de 128 fichiers, publication qui upserte chaque fichier, supprime ses symboles et relations et les réinsère.

- `incremental` : 50 fichiers modifiés ;
- `rebuild` : les 1 000 fichiers ;
- chaque variante est répétée trois fois et publie la durée de toute la session (`samplesMs`, `medianMs`) et celle de la seule publication (`publishSamplesMs`, `publishMedianMs`) ;
- le scénario vérifie que les comptes de fichiers, symboles et relations restent inchangés (aucune duplication).

La suppression des relations d'un fichier est servie par `idx_symbol_relations_file_provider` (migration `V012`) ; sans cet index elle parcourait toute la table à chaque fichier. Le scénario ne porte pas de plafond dans `scripts/verify-scale-budgets.py` : il rend la durée visible et reste hors du protocole de population, dont la version n'change pas. Un plafond ne se fixe qu'après des mesures répétées sur le runner CI.

## Publication de la mise en attente

La clé `stagedPublication` (hors `sqliteOnly=true`) mesure l'indexation complète d'un projet neuf par une session d'écriture : 50 000 fichiers en `ci`, 100 000 en `full`, un symbole et une relation par fichier, mis en attente par lots de 128. Le rapport donne `stagingMs` (somme des mises en attente), `publishMs` (transaction de publication, qui relit la mise en attente par pages servies par `idx_index_staged_files_project_id`, migration V016) et `totalMs`. La durée de publication est celle pendant laquelle le verrou d'écriture SQLite est tenu d'un seul tenant ; aucun plafond n'est posé.

## Recherche approchée d'un projet seul

La clé `singleProjectFuzzy` (hors `sqliteOnly=true`) mesure la recherche approchée d'un projet seul dans sa base : 20 000 fichiers en `ci`, 100 000 en `full`, 5 symboles par fichier dont les noms varient par premier caractère et par longueur, et les 9 termes d'une recherche de symboles (requête entière et 8 termes). Le rapport donne :

- `productionSearch` : la recherche de production (`IndexRepository.searchSymbols` en lot) sur le schéma courant ;
- `fileScopedPrefilter` : comptage plafonné (`count`) et récupération (`retrieval`) du préfiltre approché avec l'index scopé par fichier `idx_symbols_file_fuzzy_prefilter` (V015) forcé ;
- `globalPrefilterSchemaBeforeV015` : les mêmes requêtes après suppression de l'index scopé, avec l'index global `idx_symbols_fuzzy_prefilter` (créé s'il manque), c'est-à-dire sur le schéma qui précède V015 ;
- `fileScopedCountSlowdownRatio` et `fileScopedRetrievalSlowdownRatio` : rapports des médianes, index scopé sur index global ;
- les comptes de candidats, les lignes rendues (identiques pour les deux index, vérifié par le scénario) et le plan du comptage.

Le harnais porte ses propres requêtes de comptage et de récupération, copies de celles de `SqliteSymbolSearch` avec l'index forcé en paramètre : il s'exécute donc aussi sur le code de base d'une PR. La décision prise sur cette mesure (AUD-PRF-29) est consignée dans [le relevé du 2026-11-10](../project/history/recherche-approchee-projet-seul-2026-11-10.md) ; [large-scale-search.md](large-scale-search.md#sqlite-et-symboles) décrit le choix d'index qui en découle. Aucun plafond n'est posé.

## Sélection des scénarios

`-Dnexus.scale.benchmark.scenarios=<liste>` (séparée par des virgules) restreint l'exécution aux scénarios nommés parmi `sqliteTiers`, `portfolio`, `concurrentReadWrite`, `semanticRecovery`, `reindexExistingFiles`, `stagedPublication` et `singleProjectFuzzy` ; un nom inconnu est refusé. Sans cette propriété, `sqliteOnly=true` n'exécute que `sqliteTiers` et le rapport général exécute tous les scénarios. Le rapport liste les scénarios exécutés sous `scenarios`. Les workflows n'utilisent pas cette propriété ; elle sert aux mesures locales ciblées, par exemple :

```bash
./mvnw -B -ntp -pl core test -Dtest=ScaleRegressionBenchmarkTest -Dnexus.scale.benchmark.enabled=true -Dnexus.scale.benchmark.profile=full -Dnexus.scale.benchmark.scenarios=singleProjectFuzzy -Dnexus.scale.benchmark.output=target/scale-benchmark.json -Djacoco.skip=true
```

## Travail du graphe et segments de fichiers longs

Deux bancs comptent un travail au lieu d'une durée : leurs comptes sont les mêmes d'une exécution à l'autre et ne dépendent pas de la charge du runner. Ils tournent dans les profils `ci` et `full`, avec le même corpus.

| Banc | Corpus | Rapport |
|---|---|---|
| `StructuralGraphWorkBenchmarkTest` | un contrat, 800 implémentations, dix appels de chacune vers la suivante | `target/structural-graph-work-benchmark.json` : pas de la machine virtuelle SQLite pour les deux sauts du voisinage |
| `SemanticSegmentScaleBenchmarkTest` | 20 fichiers de 1 à 20 segments, un fichier à la borne de segments, un fichier un segment au-delà, 128 fichiers courts | `target/semantic-segment-benchmark.json` : segments et appels reçus par un fournisseur d'embeddings factice, à la première indexation puis après la modification d'un seul fichier |

`scripts/verify-scale-budgets.py` contrôle les deux rapports et affiche chaque compte avec sa limite :

| Compte | Règle | Relevé |
|---|---|---|
| Pas SQLite du premier saut | au plus 58 560 | 48 800 |
| Pas SQLite du second saut | au plus 3 090 348 | 2 575 290 |
| Appels au fournisseur, première indexation | au plus 334 | 279 |
| Segments envoyés, première indexation | exactement 402 | 402 |
| Segments envoyés pour le fichier à la borne et pour le fichier au-delà | exactement 32 chacun, et un seul fichier signalé tronqué | 32 et 32 |
| Segments envoyés après la modification d'un fichier | exactement les siens (19) | 19 |

Un plafond vaut 1,20 fois la plus grande mesure du [relevé du 2026-12-29](../project/history/bancs-code-neuf-mesures-2026-12-29.md). Un compte calculable depuis le corpus se vérifie par égalité, sans marge. Un rapport absent, un champ manquant ou un compte nul fait échouer le contrôle. Un appel regroupe au plus une fenêtre de texte : un segment plein prend un appel à lui seul, les fichiers courts en partagent un.

## Autres scénarios scale

Le benchmark général conserve les scénarios #23 : recherche/contexte fédérés, comparaison DELETE/WAL, recovery sémantique déterministe et mesure de graphe. Le journal SQLite de production est le journal rollback (`delete`), fixé par [DATA-0088](../architecture/adr/DATA-0088-conserver-le-journal-rollback-sqlite.md) : WAL n'est réévalué que si une contention lecture/écriture réelle est démontrée et que des mesures répétées montrent, à chaque exécution, un gain reader p95 >=25 % sans régression writer/recovery.

Les budgets graph/fédération/sémantique restent ceux du workflow. Une anomalie d'un de ces domaines doit être traitée dans son chantier propre et ne doit pas être masquée par une modification des plafonds SQLite.

## Décision #216

FTS5/trigram est retenu comme index secondaire **local, dérivé et reconstructible** pour les recherches substring >=3 caractères. SQLite (`symbols`, `symbol_relations`) reste l'autorité canonique. Aucun moteur externe ni service réseau n'est ajouté.

La qualification de #216 n'est acquise que si le HEAD exact passe le reactor Linux/Windows, les tests de migration/replay, CodeQL/OSV/SonarCloud et la courbe SQLite 10k→1M avec les plafonds absolus ci-dessus.

Les résultats historiques du protocole 2 restent disponibles dans [`scale-regression-results.md`](../project/history/scale-regression-results.md) comme référence pré-FTS, et non comme baseline relative homogène.

## OpenSpec scale-benchmark-gate

Spec : [`openspec/specs/scale-benchmark-gate/spec.md`](../../openspec/specs/scale-benchmark-gate/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

### Comportement existant vérifié

- **[Existant vérifié]** Le déclencheur `pull_request` de `.github/workflows/scale-benchmark.yml:11-13` ne filtre aucun chemin. L'étape `Detect scale-sensitive changes` (`:49-109`) compare le diff de la PR à `WATCHED_PATHS` (`:59`) et écrit `measure=false` avec la notice « Aucun chemin surveillé n'est touché » (`:106-109`) ; les étapes de mesure sont conditionnées par `measure == 'true'` (`:112` à `:228`).
- **[Existant vérifié]** `check_scale_benchmark_paths` de `scripts/release/operational_doc_contracts.py` fait échouer les contrats si le filtre push de `main-push-scale-benchmark.yml` diverge de `WATCHED_PATHS` ou si le déclencheur `pull_request` retrouve un filtre `paths` ; son auto-test vérifie que les trois dérives sont détectées, dont un chemin ajouté à `WATCHED_PATHS` seul.
- **[Existant vérifié]** Le ruleset `Protect main` (20503835) liste `Hermetic scale benchmark` dans sa règle `required_status_checks` (lecture `gh api repos/FTurleque/nexus-context-engine/rulesets/20503835` du 2026-11-12).
- **[Existant vérifié]** `scripts/verify-scale-budgets.py:127-129` déclare `population_hard_ceiling = {1_000_000: 48_906}` ; `:181-187` borne le plafond de 1M par `min(48 906, max(40 000, int(population 500k × 2,6)))` et l'`AssertionError` `population-safety` porte la population, le plafond appliqué, le plafond proportionnel et le plafond absolu. La règle s'applique au rapport général comme à la courbe dédiée, avec ou sans base comparable. La valeur vaut 1,20 fois la plus grande des seize mesures du [relevé du 2026-11-11](../project/history/population-1m-runners-2026-11-11.md) (40 755 ms).
- **[Existant vérifié]** `scripts/tests/test_scale_budgets.py` refuse le ralentissement uniforme 20 000 / 52 000 ms sur le rapport général (`test_uniform_slowdown_fails_on_million_symbol_hard_ceiling`) et sur la courbe dédiée répétée (`test_uniform_slowdown_on_repeated_curve_fails_on_million_symbol_hard_ceiling`), vérifie la borne incluse (`test_million_symbol_hard_ceiling_is_inclusive`) et son application avec une base comparable (`test_million_symbol_hard_ceiling_also_bounds_comparable_base_runs`) ; il admet le run de release v0.2.0 (`test_slow_runner_million_symbol_population_follows_same_report_scaling`, 16 810 / 40 755 ms) et refuse la croissance plus que proportionnelle (`test_super_linear_million_symbol_slowdown_still_fails`, plafond 43 706 ms).
- **[Existant vérifié]** `scripts/release/test-operational-doc-contracts.sh` (fonction `check_population_hard_ceiling`) relit la valeur de `population_hard_ceiling` dans le script, exige que cette page l'énonce une seule fois comme plafond absolu de 1M et la reprenne dans la formule, et refuse toute affirmation que les plafonds de population sont inchangés ; son auto-test vérifie la détection d'une valeur changée dans la page, d'une valeur changée dans le script et de l'affirmation rétablie.

### Vues (scale-benchmark-gate)

Vue Activité (organigramme) — Quand le check mesure-t-il, et quel plafond de peuplement s'applique à 1M ? (existant)

```mermaid
flowchart TD
    A["Check Hermetic scale benchmark"] --> B{"événement pull_request ?"}
    B -- non --> M["Mesurer"]
    B -- oui --> C{"le diff touche un chemin de WATCHED_PATHS ?"}
    C -- non --> N(["Succès sans mesure, avec une notice"])
    C -- oui --> M
    M --> V["verify-scale-budgets.py lit les rapports"]
    V --> P["Plafond proportionnel à 1M : max du plafond de base et du palier 500k multiplié par son ratio"]
    P --> H["Plafond appliqué : min du plafond proportionnel et du plafond absolu"]
    H --> D{"population 1M sous ce plafond ?"}
    D -- non --> F(["Échec population-safety : palier, population et plafonds"])
    D -- oui --> R{"autres budgets respectés ?"}
    R -- non --> F2(["Échec du budget concerné"])
    R -- oui --> OK(["Succès"])
```

Vue Activité (organigramme) — Comment fixer la limite d'un compte de travail ? (existant)

```mermaid
flowchart TD
    A["Compte relevé, deux exécutions"] --> B{"valeur calculable depuis le corpus ?"}
    B -- "oui : segments, fichiers, valeurs masquées" --> C["Égalité avec la valeur calculée"]
    B -- "non : pas SQLite, appels" --> D["Plafond : 1,20 fois la plus grande mesure"]
    C --> E["Relevé daté dans docs/project/history/"]
    D --> E
    E --> F{"un rapport une unité au-delà est-il refusé ?"}
    F -- non --> G["Corriger le contrôle"]
    G --> F
    F -- oui --> H(["Limite versionnée et documentée"])
```

Les valeurs des plafonds ne figurent pas dans les vues : la page les énonce déjà, et un contrat exige qu'elle ne le fasse qu'une fois. Le run post-merge reprend la même liste de chemins ; les contrats échouent si elles divergent.

Exigences : `scale-benchmark-gate › Le check est produit sur toute PR`, `scale-benchmark-gate › Une seule liste de chemins surveillés`, `scale-benchmark-gate › Le check est requis sur main`, `scale-benchmark-gate › Le peuplement 1M est borné par un plafond absolu`, `scale-benchmark-gate › Le profil ci plafonne le travail d'un graphe riche en appels`, `scale-benchmark-gate › Le profil ci compte les segments vectorisés de fichiers longs`.

### Écarts et limites

- **[Limite]** Le comportement du check sur une PR (succès sans mesure ou mesure) ne se prouve que par un run GitHub Actions ; aucun test local ne l'exécute.
- **[Limite]** Les comptes de pas SQLite et d'appels sont relevés sur un poste, sous Windows et dans un conteneur Linux ; aucun run `ubuntu-24.04` ne les a encore confirmés. Une montée de SQLite peut les déplacer : au-delà de la marge, elle demande un nouveau relevé daté.
- **[Limite]** La présence du check dans le ruleset n'est contrôlée par aucun script du dépôt.
