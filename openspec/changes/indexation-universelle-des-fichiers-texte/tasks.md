# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : le change `corpus-de-reference-qualite-recherche` est fusionné.

## 1. Décisions préalables (mainteneur)

- [ ] 1.1 Faire arrêter la liste étendue des fichiers et suffixes sensibles, avec la revue de l'agent `nexus-security-auditor` (candidats dans `proposal.md`). Couvre `universal-text-indexing › Les exclusions et les bornes existantes précèdent la lecture du contenu`. Vérifier : liste consignée dans `design.md` (Sécurité et isolation), la `[Question]` retirée ; compte rendu de la revue joint. Cette tâche bloque le groupe 3.
- [ ] 1.2 Faire trancher l'exclusion intégrée des fichiers générés (verrouillages, minifiés, cartes de sources) et la catégorie de `.rst`, `.adoc`, `.txt`. Vérifier : décisions consignées dans `design.md` (Décisions), les `[Question]` retirées ; si une exclusion intégrée est retenue, ajouter son exigence au delta `universal-text-indexing` avant le groupe 3.
- [ ] 1.3 Passer au banc de redaction des fichiers d'exemple `yaml`, `toml`, `ini`, `properties`, `tfvars` et `Dockerfile` qui contiennent des affectations sensibles, et consigner les formes laissées en clair. Vérifier : résultat consigné dans `design.md` ; toute forme en clair ouvre une évolution de politique par le skill `nexus-redaction-change`, hors de ce change, et bloque le groupe 3 tant que le mainteneur ne l'a pas arbitrée.
- [ ] 1.4 Rédiger l'ADR `BE-0096` (skill `nexus-adr`, statut « proposée ») et le faire accepter ; marquer BE-0038 « Remplacé par ». Vérifier : `archgate check --base HEAD` ; statut « acceptée » daté dans l'ADR avant toute tâche des groupes 2 à 4.

## 2. Décodage commun du texte

- [ ] 2.1 Écrire `ProjectTextDecoderTest` : UTF-8 valide, marque UTF-8 retirée, UTF-16 petit et gros boutiste avec marque, octet nul au début, au milieu et en dernier octet, octet `0xE9` isolé décodé en ISO-8859-1, contenu vide. Couvre `universal-text-indexing › Un fichier binaire n'est pas indexé` et `› Le texte est décodé par une règle fixe`. Vérifier : `TEST(ProjectTextDecoderTest)` échoue tant que la classe n'existe pas.
- [ ] 2.2 Écrire `ProjectTextDecoder` dans `com.nexus.security` (classification et décodage, sans dépendance nouvelle). Couvre les deux mêmes exigences. Vérifier : `TEST(ProjectTextDecoderTest)` vert.
- [ ] 2.3 Remplacer les décodages UTF-8 directs par `ProjectTextDecoder` dans `IndexDocumentPublisher.readVerifiedSnapshot` (`:171`) et `SafeFileIO.readStringNoFollow` (`:114`) ; recenser les autres par `git grep -n "StandardCharsets.UTF_8" core/src/main` et classer chacun (contenu de projet : à remplacer ; protocole, configuration, hash : à laisser, avec la raison). Écrire le test « Même contenu à l'indexation et en contexte ». Couvre `› Le texte est décodé par une règle fixe`. Vérifier : `TEST(ProjectTextDecoderTest,ContextFragmentFactoryFileWindowsTest,SafeFileIOTest)` ; relevé classé consigné dans la PR.
- [ ] 2.4 Vérifier qu'aucune arête de package n'est ajoutée. Vérifier : `TEST(CoreArchitectureTest,CorePackageCyclesTest)` verts sans modification de `CoreDependencyMatrix`.

## 3. Scanner et registre de langages

- [ ] 3.1 Étendre `SourceLanguage` (registre par nom exact, extension, interpréteur de première ligne, défaut `text`) et `SourceLanguageTest` avec les cinq scénarios de langage. Couvre `universal-text-indexing › Le langage d'un fichier vient d'une règle fermée`. Vérifier : `TEST(SourceLanguageTest)` ; recenser les appelants de `SourceLanguage.detect` et de `SourceLanguage.values()` par `git grep` et les adapter.
- [ ] 3.2 Remplacer dans `ProjectScanner` le filtre d'extension par la classification du contenu, dans la lecture du SHA-256 ; compteurs et diagnostics agrégés (binaires, ISO-8859-1) ; catégories du design. Étendre `ProjectScannerTest` et `MultiLanguageIndexingIntegrationTest` : `ci.yml`, `Dockerfile`, `notes.xyz`, `logo.png`, trois binaires et un seul diagnostic, UTF-16 avec marque, fichier servi en contexte. Couvre `› Tout fichier texte non exclu est indexé quelle que soit son extension` et `› Un fichier binaire n'est pas indexé`. Vérifier : `TEST(ProjectScannerTest,MultiLanguageIndexingIntegrationTest)` ; les nouveaux cas échouent sur le code actuel.
- [ ] 3.3 Ajouter à `ProjectScannerTest` les cinq scénarios d'exclusions et de bornes (`.env.production`, `deploy.pem`, taille `N` et `N + 1`, `.nexusignore`), avec une assertion positive qu'un fichier voisin non exclu est bien indexé, et un test qui prouve que le contenu d'un fichier exclu n'est pas ouvert (accès instrumenté de package ou fichier illisible). Appliquer la liste sensible de la tâche 1.1. Couvre `› Les exclusions et les bornes existantes précèdent la lecture du contenu`. Vérifier : `TEST(ProjectScannerTest,ProjectIgnoreMatcherTest)`.
- [ ] 3.4 Remplacer la règle Archgate de BE-0038 par celle de BE-0096. Vérifier : `archgate check --base HEAD` ; la règle échoue sur une copie de `ProjectScanner` qui rétablit le filtre d'extension (fixture), et réussit sur le code livré.

## 4. Statistiques et compatibilité

- [ ] 4.1 Ajouter `filesByLanguage` à `IndexStatistics` et à `PublicOutput.IndexStatistics` ; recenser tous les constructeurs par `git grep -n "new IndexStatistics(\|new PublicOutput.IndexStatistics(" -- core adapters` (tests compris) et les adapter ; requête `GROUP BY` et test de plan. Couvre `universal-text-indexing › Les statistiques d'index donnent le nombre de fichiers par langage`. Vérifier : `TEST(SqliteIndexRepository*Test,PublicOutputProjection*Test)`.
- [ ] 4.2 Faire passer la sortie JSON de `inspect` en CLI par `PublicOutputProjection.statistics`, l'ajouter aux tests de parité, et écrire les scénarios « Projet polyglotte » et « Projet non prêt » sur la CLI et sur REST. Couvre la même exigence. Vérifier : `TEST(CliOutputParityTest)` et `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Djacoco.skip=true` ; noms réels des tests de parité relevés par `git ls-files "*OutputParityTest.java"`.
- [ ] 4.3 Écrire le test « Projet indexé avant l'élargissement » (index construit avec un scanner restreint à `.java`, puis indexation incrémentale avec le scanner livré : un fichier ajouté, pas de reconstruction complète, `App.java` non réécrit) et vérifier le retour arrière documenté (`index --rebuild`). Couvre `› Une indexation incrémentale ajoute les fichiers nouvellement reconnus`. Vérifier : `TEST(ProjectIndexingIncremental*Test)` ou le test ajouté, nom consigné ici.

## 5. Mesure et non-régression

- [ ] 5.1 Exécuter le corpus de référence avant et après ; relever la référence de la famille « fichier hors Java et Markdown » dans ce change. Vérifier : rapport joint à la PR ; aucune autre famille sous sa référence.
- [ ] 5.2 Relever durée d'indexation, tas et taille des index par les bancs existants (workflows « Scanner Corpus Benchmark », « Indexing heap benchmark », « Scale Benchmark »), avant et après, en mesures alternées sur le même runner. Vérifier : valeurs consignées dans `design.md` (Performance et mesure) ; `python scripts/verify-benchmark-thresholds.py` et `python scripts/verify-scale-budgets.py` verts sans budget modifié, ou décision du mainteneur consignée.
- [ ] 5.3 Recalculer le volume du corpus `full` de la qualification sémantique réelle et le confronter à `FULL_EMBEDDING_CHARS_BUDGET` ; appliquer la procédure de BE-0091 (exclusions réexaminées avant toute hausse). Vérifier : `TEST(RealSemanticBenchmarkCorpus*Test)` ; décision consignée, et ADR si le plafond ou la borne de 180 minutes change.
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
