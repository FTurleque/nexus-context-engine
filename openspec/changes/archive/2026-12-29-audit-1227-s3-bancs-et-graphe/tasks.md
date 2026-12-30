# Tasks

Commande de test ciblé, notée `TEST(<classes>)` : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`. Un banc ajoute `-Dnexus.scale.benchmark.enabled=true -Dnexus.scale.benchmark.profile=ci`.

Prérequis : `audit-1227-s1-marge-corpus-et-java-livre` et `audit-1227-s2-semantique-incrementale-et-explications` sont intégrés à la branche de campagne.

## 1. Bancs qui voient le code neuf (AUD-PRF-03)

- [x] 1.1 Écrire `core/src/test/java/com/nexus/persistence/sqlite/StructuralGraphWorkBenchmarkTest.java` : un contrat, 800 implémentations, dix appels de chacune vers la suivante ; compter les pas SQLite du premier et du second saut par `ProgressHandler` ; écrire `target/structural-graph-work-benchmark.json`. Couvre `scale-benchmark-gate › Le profil ci plafonne le travail d'un graphe riche en appels`. Vérifier : `TEST(StructuralGraphWorkBenchmarkTest)` avec les propriétés de banc ; deux exécutions donnent les mêmes comptes ; relever les valeurs avant la correction du groupe 2.
- [x] 1.2 Lire ce rapport dans `scripts/verify-scale-budgets.py` : champs obligatoires et un plafond par saut. Ajouter à `scripts/tests/test_scale_budgets.py` les cas plafond, plafond plus un et rapport absent. Même exigence. Vérifier : `python3 -m unittest discover -s scripts/tests -p 'test_scale_budgets.py'`.
- [x] 1.3 Écrire `core/src/test/java/com/nexus/benchmark/SemanticSegmentScaleBenchmarkTest.java` : fichiers à nombre de segments connu, dont un à la borne et un au-delà ; fournisseur factice qui compte appels et segments ; indexation, modification d'un fichier, réindexation par `ProjectIndexingService` ; rapport `target/semantic-segment-benchmark.json`. Couvre `scale-benchmark-gate › Le profil ci compte les segments vectorisés de fichiers longs`. Vérifier : `TEST(SemanticSegmentScaleBenchmarkTest)` avec les propriétés de banc.
- [x] 1.4 Contrôler dans `scripts/verify-scale-budgets.py` l'égalité des segments attendus et envoyés, à l'indexation et à la réindexation, et le plafond d'appels ; tests Python à N et N+1. Même exigence. Vérifier : `python3 -m unittest discover -s scripts/tests -p 'test_scale_budgets.py'`.
- [x] 1.5 Ajouter à `ProjectScannerCorpusBudgetBenchmarkTest` un corpus mixte YAML, JSON, Markdown et scripts, du même nombre de fichiers que le corpus Java ; écrire le nombre généré et retenu par type ; contrôler l'égalité et le budget de scan dans `scripts/verify-benchmark-thresholds.py`. Couvre `performance-benchmark-thresholds › Les bancs du scanner et de la redaction couvrent les fichiers hors Java`. Vérifier : `TEST(ProjectScannerCorpusBudgetBenchmarkTest)` avec les propriétés de banc, puis `python3 -m unittest discover -s scripts/tests -p 'test_benchmark_thresholds.py'`.
- [x] 1.6 Ajouter à `RedactionThroughputBenchmarkTest` un corpus par format (YAML, JSON, Markdown, scripts) avec des valeurs factices évidentes (`FAKE1`) en nombre connu ; écrire le nombre semé et masqué ; contrôler l'égalité et le plancher de débit dans le script. Même exigence. Vérifier : `TEST(RedactionThroughputBenchmarkTest)` avec les propriétés de banc et les tests Python de 1.5.
- [x] 1.9 Produire les deux nouveaux rapports aussi en profil `full`, que la release appelle, avec les mêmes contrôles ; tests Python pour un rapport absent en `ci` et en `full`. Vérifier : `python -m unittest discover -s scripts/tests -p 'test_scale_budgets.py'`.
- [x] 1.7 Brancher les deux nouveaux bancs dans `.github/workflows/scale-benchmark.yml` (`-Dtest=`, propriétés de sortie, `test -s`, artefact) et ajouter le chemin de `StructuralGraphWorkBenchmarkTest` à `WATCHED_PATHS` et à `main-push-scale-benchmark.yml`. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 1.8 Relever les compteurs et les débits sur le poste, deux exécutions, puis écrire `docs/project/history/bancs-code-neuf-mesures-<date>.md`, qui dit que le runner `ubuntu-24.04` n'est pas mesuré. Fixer les plafonds de compteurs à 1,20 fois la mesure ; garder le plancher de débit actuel de 1,0 Mio/s par corpus si la mesure atteint 1,69 Mio/s, sinon poser pour ce corpus sa plus basse mesure divisée par 1,69 et la consigner. Vérifier : chaque constante des deux scripts cite ce relevé, et les contrôles `verify_structural_graph` et `verify_semantic_segments` passent sur les rapports réels. Les budgets de durée du banc d'échelle se prouvent sur `ubuntu-24.04`, par le check obligatoire « Hermetic scale benchmark » de la pull request.

## 2. Relations entrantes proportionnelles (AUD-PRF-02)

- [x] 2.1 Ajouter à `SqliteGraphNeighborhoodProjectionTest` un cas qui double le nombre d'implémentations demandées et exige moins de trois fois les pas. Couvre `structural-relation-graph › Le voisinage structurel est lu par index, sans parcours complet` (« Contrat aux nombreuses implémentations »). Vérifier : `TEST(SqliteGraphNeighborhoodProjectionTest)` échoue sur le code de départ pour ce seul cas.
- [x] 2.2 Écrire dans le même paquet un test oracle : ancienne requête gardée comme texte du test, bases générées à graine fixe (homonymes, préfixes `.` et `#`, noms avec espaces et accents, bornes 1, 2 et 1 000), comparaison de la liste ordonnée. Même exigence (« Relation vers un nom défini aussi dans le fichier porteur »). Vérifier : le test compte les cas non vides et échoue s'il n'y en a aucun ; il passe avec deux fois l'ancienne requête.
- [x] 2.3 Remplacer le `NOT IN` de `STRUCTURAL_INCOMING_SQL` par la table commune `own_targets` et `NOT EXISTS` (`core/src/main/java/com/nexus/persistence/sqlite/SqliteGraphQueries.java`). Même exigence. Vérifier : `TEST(SqliteGraphNeighborhoodProjectionTest)` et l'oracle passent.
- [x] 2.4 Adapter `SqliteGraphQueryPlanTest` pour la requête entrante : `own` cherché par `idx_symbols_qualified_name`, `own_targets` cherchée par ses deux colonnes, aucun parcours complet de `symbols` ni de `symbol_relations`. L'attente de la requête sortante ne change pas. Même exigence (« Plan de requête »). Vérifier : `TEST(SqliteGraphQueryPlanTest)`.
- [x] 2.5 Vérifier la non-régression du graphe et du classement. Vérifier : `TEST(SqliteGraph*Test,Graph*Test,GoldenSearchCorpusTest)` vert, sans autre attente modifiée.
- [x] 2.6 Relancer le banc de 1.1, ajouter les comptes après correction au relevé de 1.8 et resserrer les deux plafonds sur ces comptes. Couvre `scale-benchmark-gate › Le profil ci plafonne le travail d'un graphe riche en appels`. Vérifier : le contrôle passe avec la nouvelle requête et échoue au second saut avec l'ancienne, remise localement.

## 3. Bancs de mémoire et de débit avant fusion et avant release (AUD-DEP-06)

- [x] 3.1 Dans `indexing-heap-benchmark.yml`, ajouter les chemins PR de `design.md`, `workflow_call` et `github.workflow` au groupe de concurrence. Garder les actions épinglées par SHA et `contents: read`. Couvre `performance-benchmark-thresholds › Le pic de heap de l'indexation est mesuré par un job planifié et seuillé`. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 3.2 Faire de même dans `redaction-throughput-benchmark.yml` (`workflow_call`, groupe de concurrence). Couvre `performance-benchmark-thresholds › Le débit de redaction est mesuré quand la redaction change`. Vérifier : même commande.
- [x] 3.3 Appeler les deux workflows depuis `release.yml` (`needs: validate-release`, `contents: read`, aucun secret), les ajouter aux `needs` de `publish`, et ajouter en fin de `scripts/release/test-final-audit-contracts.sh` un contrôle qui les exige, avec un auto-test sur une copie amputée. Couvre `release-pipeline › La publication exige les bancs de mémoire et de débit de redaction`. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 3.4 Lancer `IndexingHeapPeakBenchmarkTest` en local puis `verify-benchmark-thresholds.py heap`, et contrôler par contrat les déclencheurs de PR et les `needs` de la release. Vérifier : banc sous le seuil, contrat vert, durée relevée.

## 4. Sujets traités tard dans un fichier (AUD-TST-08)

- [x] 4.1 Ajouter à `RealSemanticBenchmarkCorpus` le jeu `late`, choisi par `nexus.semantic.realBenchmark.queries` : chaque requête nomme son fichier du corpus `pr` et un passage témoin. Contrôler dans `RealSemanticBenchmarkCorpusTest` la présence du fichier, la position du passage à 12 000 et 12 001, le refus d'un jeu inconnu et le jeu par défaut inchangé. Couvre `semantic-search-qualification › Les sujets traités tard dans un fichier se mesurent à la demande`. Vérifier : `TEST(RealSemanticBenchmarkCorpusTest)`.
- [x] 4.2 Écrire le nom du jeu dans le rapport de `RealSemanticSearchBenchmarkTest`. Même exigence. Vérifier : `git diff --exit-code 11b158bb -- .github/workflows/semantic-search-qualification.yml` ne montre rien.
- [x] 4.3 Mesurer sur le poste avec Ollama et `qwen3-embedding:0.6b`, corpus `pr`, jeu `late`, à 1 puis 32 segments, et écrire `docs/project/history/sujets-tardifs-mesures-<date>.md` (commit, matériel, segments, durée, métriques). Ne poser aucun seuil. Vérifier : le relevé porte les deux séries, même si le découpage n'apporte aucun gain.

## 5. Coût du masquage hors du build par défaut (AUD-TST-09)

- [x] 5.1 Mesurer dans `RedactionThroughputBenchmarkTest` les 18 motifs de `costGrowsLinearlyWithTheContent` aux deux tailles actuelles et contrôler le rapport des durées dans `scripts/verify-benchmark-thresholds.py`, avec le facteur et la tolérance actuels ; tests Python à la limite et sous la limite. Couvre `performance-benchmark-thresholds › Le banc de redaction compare le coût de deux tailles`. Vérifier : `python3 -m unittest discover -s scripts/tests -p 'test_benchmark_thresholds.py'`, puis `TEST(RedactionThroughputBenchmarkTest)` avec les propriétés de banc.
- [x] 5.2 Retirer `costGrowsLinearlyWithTheContent` et `bestDuration` de `ConfigurationSecretRedactionTest`, après avoir ajouté à `hostileRepetitionHasBoundedCost` tout motif des 18 qui n'y est pas. Couvre `test-suite-reliability › La suite par défaut n'impose pas de durée murale serrée`. Vérifier : `TEST(ConfigurationSecretRedactionTest)` vert, `grep -n nanoTime` sans résultat dans cette classe, durée de la classe relevée avant et après.

## 6. Documentation durable

- [x] 6.1 Mettre à jour `docs/developer/search-ranking.md` (section `structural-relation-graph` et phrase sur le travail maximal) avec la séquence et la forme de l'exclusion. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 6.2 Mettre à jour `docs/developer/scale-regression-benchmark.md` (deux volets, plafonds, activité) et `docs/developer/ci-and-supply-chain.md` (tableau des seuils, tests opt-in, déclencheurs, bancs exigés par la release, vues). Recalculer les références `chemin:ligne` déplacées. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 6.3 Mettre à jour `docs/developer/semantic-search.md` (jeu `late`), `docs/developer/secret-redaction.md` (garde du coût) et `docs/developer/release-and-recovery.md` (contrôles de release). Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 6.4 Préparer les lignes de `docs/developer/openspec-traceability.md` pour les exigences modifiées et ajoutées ; elles entrent dans la matrice à l'archivage. Vérifier : chaque scénario du delta a sa ligne et chaque test cité existe.

## 7. Validation finale

- [x] 7.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés
- [x] 7.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [x] 7.3 `bash .claude/scripts/contracts.sh`.
- [x] 7.4 `archgate check --base HEAD`.

## Workflow follow-up

Specs de référence synchronisées ; le pilote de la campagne archive le changement.
