# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : `corpus-de-reference-qualite-recherche` et `redaction-formats-de-configuration` sont intégrés.

## 1. Décisions préalables (mainteneur)

- [ ] 1.1 Faire relire par l'agent `nexus-security-auditor` la liste étendue des fichiers sensibles arrêtée dans `design.md` (Sécurité et isolation) et y ajouter toute omission relevée, sans rien en retirer. Couvre `universal-text-indexing › Les exclusions et les bornes existantes précèdent la lecture du contenu`. Vérifier : conclusions consignées dans `design.md`. Cette tâche précède le groupe 3.
- [x] 1.2 Arrêter l'exclusion intégrée des fichiers générés et la catégorie de `.rst`, `.adoc`, `.txt`. Preuve : décisions du mainteneur du 25/12/2026, `design.md` ; exigence ajoutée au delta.
- [ ] 1.3 Vérifier que `redaction-formats-de-configuration` est intégré : relancer sa sonde sur les formats `yaml`, `toml`, `ini`, `properties`, `tfvars` et `Dockerfile`. Vérifier : `TEST(SecretRedactionProbeTest)` ; seules les limites déclarées restent en clair.
- [x] 1.4 Rédiger l'ADR `BE-0096`, le faire accepter et archiver BE-0038. Preuve : `docs/architecture/adr/BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.md`, acceptée le 25/12/2026.

## 2. Décodage commun du texte

- [ ] 2.1 Écrire `ProjectTextDecoderTest` : UTF-8 valide, marque UTF-8 retirée, UTF-16 petit et gros boutiste avec marque, octet nul au début, au milieu et en dernier octet, octet `0xE9` isolé décodé en ISO-8859-1, contenu vide. Couvre `universal-text-indexing › Un fichier binaire n'est pas indexé` et `› Le texte est décodé par une règle fixe`. Vérifier : `TEST(ProjectTextDecoderTest)` échoue tant que la classe n'existe pas.
- [ ] 2.2 Écrire `ProjectTextDecoder` dans `com.nexus.security` (classification et décodage, sans dépendance nouvelle). Couvre les deux mêmes exigences. Vérifier : `TEST(ProjectTextDecoderTest)` vert.
- [ ] 2.3 Remplacer les décodages UTF-8 directs par `ProjectTextDecoder` dans `IndexDocumentPublisher.readVerifiedSnapshot` (`:171`) et `SafeFileIO.readStringNoFollow` (`:114`) ; recenser les autres par `git grep -n "StandardCharsets.UTF_8" core/src/main` et classer chacun (contenu de projet : à remplacer ; protocole, configuration, hash : à laisser, avec la raison). Écrire le test « Même contenu à l'indexation et en contexte ». Couvre `› Le texte est décodé par une règle fixe`. Vérifier : `TEST(ProjectTextDecoderTest,ContextFragmentFactoryFileWindowsTest,SafeFileIOTest)` ; relevé classé consigné dans `design.md`.
- [ ] 2.4 Vérifier qu'aucune arête de package n'est ajoutée. Vérifier : `TEST(CoreArchitectureTest,CorePackageCyclesTest)` verts sans modification de `CoreDependencyMatrix`.

## 3. Scanner et registre de langages

- [ ] 3.1 Étendre `SourceLanguage` (registre par nom exact, extension, interpréteur de première ligne, défaut `text`) et `SourceLanguageTest` avec les cinq scénarios de langage. Couvre `universal-text-indexing › Le langage d'un fichier vient d'une règle fermée`. Vérifier : `TEST(SourceLanguageTest)` ; recenser les appelants de `SourceLanguage.detect` et de `SourceLanguage.values()` par `git grep` et les adapter.
- [ ] 3.2 Remplacer dans `ProjectScanner` le filtre d'extension par la classification du contenu, dans la lecture du SHA-256 ; compteurs et diagnostics agrégés (binaires, ISO-8859-1) ; catégories du design. Étendre `ProjectScannerTest` et `MultiLanguageIndexingIntegrationTest` : `ci.yml`, `Dockerfile`, `notes.xyz`, `logo.png`, trois binaires et un seul diagnostic, UTF-16 avec marque, fichier servi en contexte. Couvre `› Tout fichier texte non exclu est indexé quelle que soit son extension` et `› Un fichier binaire n'est pas indexé`. Vérifier : `TEST(ProjectScannerTest,MultiLanguageIndexingIntegrationTest)` ; les nouveaux cas échouent sur le code actuel.
- [ ] 3.3 Ajouter à `ProjectScannerTest` les cinq scénarios d'exclusions et de bornes (`.env.production`, `deploy.pem`, taille `N` et `N + 1`, `.nexusignore`), avec une assertion positive qu'un fichier voisin non exclu est bien indexé, et un test qui prouve que le contenu d'un fichier exclu n'est pas ouvert (accès instrumenté de package ou fichier illisible). Appliquer la liste sensible de la tâche 1.1 et l'exclusion des fichiers générés, avec les scénarios « Fichier de verrouillage » et « Réinclusion par le projet ». Couvre `› Les exclusions et les bornes existantes précèdent la lecture du contenu`. Vérifier : `TEST(ProjectScannerTest,ProjectIgnoreMatcherTest)`.
- [ ] 3.4 Satisfaire la règle Archgate de BE-0096, présente dans le registre et en échec tant que le groupe 3 n'est pas livré. Vérifier : `archgate check` vert ; la règle échoue sur une copie de `ProjectScanner` qui rétablit le filtre d'extension (fixture), et réussit sur le code livré.

## 4. Statistiques et compatibilité

- [ ] 4.1 Ajouter `filesByLanguage` à `IndexStatistics` et à `PublicOutput.IndexStatistics` ; recenser tous les constructeurs par `git grep -n "new IndexStatistics(\|new PublicOutput.IndexStatistics(" -- core adapters` (tests compris) et les adapter ; requête `GROUP BY` et test de plan. Couvre `universal-text-indexing › Les statistiques d'index donnent le nombre de fichiers par langage`. Vérifier : `TEST(SqliteIndexRepository*Test,PublicOutputProjection*Test)`.
- [ ] 4.2 Faire passer la sortie JSON de `inspect` en CLI par `PublicOutputProjection.statistics`, l'ajouter aux tests de parité, et écrire les scénarios « Projet polyglotte » et « Projet non prêt » sur la CLI et sur REST. Couvre la même exigence. Vérifier : `TEST(CliOutputParityTest)` et `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Djacoco.skip=true` ; noms réels des tests de parité relevés par `git ls-files "*OutputParityTest.java"`.
- [ ] 4.3 Écrire le test « Projet indexé avant l'élargissement » (index construit avec un scanner restreint à `.java`, puis indexation incrémentale avec le scanner livré : un fichier ajouté, pas de reconstruction complète, `App.java` non réécrit) et vérifier le retour arrière documenté (`index --rebuild`). Couvre `› Une indexation incrémentale ajoute les fichiers nouvellement reconnus`. Vérifier : `TEST(ProjectIndexingIncremental*Test)` ou le test ajouté, nom consigné ici.

## 5. Mesure et non-régression

- [ ] 5.1 Exclure `core/src/test/resources/corpus/` par `.nexusignore`, puis exécuter le corpus de référence avant et après ; relever la référence de la famille « fichier hors Java et Markdown » dans ce change. Vérifier : valeurs consignées dans `design.md` ; aucune autre famille sous sa référence.
- [ ] 5.2 Relever sur le poste durée d'indexation, tas et taille des index avec les programmes des bancs « Scanner Corpus Benchmark », « Indexing heap benchmark » et « Scale Benchmark », avant et après, en mesures alternées. Vérifier : valeurs consignées dans `design.md` (Performance et mesure) ; `python scripts/verify-benchmark-thresholds.py` et `python scripts/verify-scale-budgets.py` verts sans budget modifié.
- [ ] 5.3 Appliquer BE-0097 : `RealSemanticBenchmarkCorpus` filtre les corpus `full` et `pr` par une liste fermée de sept langages, indépendante de `SourceLanguage`. Vérifier : `TEST(RealSemanticBenchmarkCorpus*Test)` ; volume `full` sous `FULL_EMBEDDING_CHARS_BUDGET` sans le modifier ; un fichier `.yml` n'entre dans aucun corpus.
- [ ] 5.4 Exécuter les tests des adaptateurs. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java,adapters/assistant-clients -am test -Djacoco.skip=true` vert, décomptes consignés.

## 6. Documentation durable

- [ ] 6.1 Réécrire `docs/developer/multi-language.md` (principe, règle de détection, tableau des langages nommés, limites) avec la section `## OpenSpec universal-text-indexing` et les vues de séquence et de domaine du design. Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [ ] 6.2 Reporter les vues de composants et d'activité dans `docs/developer/indexing-pipeline.md` et la vue de blocs dans `docs/architecture/arc42/05-vue-blocs.md` ; mettre à jour `docs/developer/indexing-corpus-limits.md`, `docs/developer/current-limitations.md`, `docs/developer/cli.md`, `docs/developer/rest-api.md`, `README.md` (« Capacités ») et `docs/user/`. Vérifier : `bash .claude/scripts/contracts.sh` ; les contrats qui citent des faits chiffrés du README passent (`scripts/release/test-operational-doc-contracts.sh`).
- [ ] 6.3 Mettre à jour `docs/developer/openspec-traceability.md` avec les sept exigences et leurs tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 7. Validation complète

- [ ] 7.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 7.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD ; l'étape 9 (rang de `AGENTS.md` sous budget serré) reste satisfaite avec le corpus élargi.
- [ ] 7.3 Revue par les agents `nexus-reviewer` et `nexus-security-auditor`. Vérifier : comptes rendus joints à la PR, constats traités ou arbitrés.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
