# Tasks

Commande de test ciblé, notée `TEST(<classes>)` ci-dessous : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : `indexation-universelle-des-fichiers-texte` est fusionné.

## 1. Faisabilité et mesure (avant toute intégration)

- [x] 1.1 Faire fixer par le mainteneur, avant toute mesure, les critères d'acceptation : débit d'analyse, mémoire, taille ajoutée au JAR autonome, durée d'indexation du dépôt de référence. Vérifier : critères consignés dans `design.md` (Performance et mesure) avec leur date, antérieure à celle de la tâche 1.5. Preuve : critères du 27/12/2026 consignés (durée +25 %, pic mémoire +20 %, JAR autonome +30 Mio au plus ; débit couvert par la durée), alors que la tâche 1.5 n'est pas commencée.
- [x] 1.2 Relever l'état de `treesitter4j` et d'Endive : coordonnées Maven, version, date de dernière version, licence, prise en charge des requêtes tree-sitter, JDK minimal. Vérifier : relevé consigné dans `design.md` avec les adresses consultées et la date ; la `[Question]` de `proposal.md` retirée. Preuve : relevé du 31/12/2026 dans `design.md` (Étude du groupe 1).
- [x] 1.3 Sur une branche de mesure non fusionnée, analyser les fichiers Python et TypeScript du dépôt de référence par un prototype hors du cœur, et relever débit, mémoire, délai par fichier le plus long. Vérifier : chiffres et machine consignés dans `design.md` ; valeur par défaut du délai d'analyse proposée à partir de ces chiffres, décidée par le mainteneur. Preuve : mesures consignées dans `design.md` ; le délai par défaut reste une proposition, sans objet après l'arrêt.
- [ ] 1.4 Vérifier, grammaire par grammaire, la liste cible de `proposal.md` : grammaire disponible, compilable en WebAssembly, licence, requête de définitions existante ou à écrire. Vérifier : tableau consigné dans `design.md` ; liste de première livraison arrêtée par le mainteneur.
- [x] 1.5 Confronter les mesures aux critères de 1.1 et faire décider : poursuite, poursuite avec une liste réduite, ou arrêt et ouverture du change de repli. Vérifier : décision datée dans `design.md` (Décisions). **Un arrêt clôt ce change sans autre tâche.** Preuve : arrêt daté du 31/12/2026 dans `design.md` (Décisions). Les tâches restantes ne seront pas faites.
- [ ] 1.6 Passer le gate légal #55 pour le runtime, la bibliothèque et chaque grammaire retenue. Vérifier : résultat consigné ; `THIRD_PARTY_NOTICES` généré contient chaque licence (`./mvnw -B -ntp -pl core package` puis lecture de `target/licenses/THIRD_PARTY_NOTICES.txt`).
- [ ] 1.7 Rédiger l'ADR au prochain numéro d'ADR libre (skill `nexus-adr`), qui complète BE-0096, et le faire accepter. Vérifier : `archgate check --base HEAD` ; statut « acceptée » daté avant le groupe 2.

## 2. Module de grammaires et intégrité

- [ ] 2.1 Intégrer le module de grammaires : dépendance publiée, ou construction par un workflow dédié avec la chaîne épinglée (décision de 1.2 et 1.4). Vérifier : le module est produit de façon reproductible ; deux constructions sur le même runner donnent la même empreinte, consignée.
- [ ] 2.2 Ajouter l'ancre SHA-256 du module à `config/tool-integrity.properties` et le contrôle au build, avec ses deux cas (empreinte conforme, module modifié d'un octet). Couvre `multi-language-structure › Le module de grammaires embarqué correspond à l'empreinte versionnée`. Vérifier : `bash scripts/release/test-tool-integrity-anchors.sh` ; le cas « module modifié » échoue en nommant le module et les deux empreintes.
- [ ] 2.3 Écrire le test « Capacités accordées au module » et « Tentative d'accès par le module » (module de test qui tente d'ouvrir un fichier de l'hôte). Couvre `› Le moteur d'analyse n'embarque aucun code natif et ne reçoit que le contenu`. Vérifier : `TEST(GrammarEngineIsolationTest)` ; assertion positive : le même module de test lit bien le contenu qui lui est transmis.

## 3. Analyseur par grammaire

- [ ] 3.1 Écrire, pour chaque langage de la liste arrêtée, un fichier d'exemple et ses symboles attendus (nom, genre, plage, nom qualifié), puis `GrammarLanguageAnalyzerTest`. Couvre `multi-language-structure › Un fichier d'un langage doté d'une grammaire produit des symboles` (« Classe et fonction Python »). Vérifier : `TEST(GrammarLanguageAnalyzerTest)` échoue tant que l'analyseur n'existe pas ; le nombre de langages testés est égal à la taille de `GrammarLanguage`.
- [ ] 3.2 Écrire `GrammarLanguage`, `GrammarEnginePool` et `GrammarLanguageAnalyzer` dans `com.nexus.index.grammar` ; ajouter les arêtes à ARCH-0092 et à `CoreDependencyMatrix`. Couvre la même exigence. Vérifier : `TEST(GrammarLanguageAnalyzerTest,CoreArchitectureTest,CorePackageCyclesTest)`.
- [ ] 3.3 Enregistrer l'analyseur dans `NexusApplicationFactory` après `JavaParserLanguageAnalyzer` ; étendre `MultiLanguageIndexingIntegrationTest` avec « Symbole trouvé par la recherche de symboles » et « Fragment symbolique en contexte ». Couvre la même exigence. Vérifier : `TEST(MultiLanguageIndexingIntegrationTest,NexusApplication*Test)`.
- [ ] 3.4 Écrire les tests « Fichier Java » (un seul symbole `Order`, provenance de l'analyseur Java) et « Langage générique » (aucun symbole, fichier trouvé par la recherche lexicale). Couvre `› Java reste analysé par l'analyseur embarqué existant` et `› Un langage sans grammaire ne reçoit aucun symbole`. Vérifier : `TEST(MultiLanguageIndexingIntegrationTest)`.

## 4. Bornes et repli

- [ ] 4.1 Test « Fichier tronqué » : indexation `READY`, fichier cherchable. Couvre `multi-language-structure › Un fichier syntaxiquement invalide n'échoue pas l'indexation`. Vérifier : `TEST(GrammarLanguageAnalyzerTest,MultiLanguageIndexingIntegrationTest)`.
- [ ] 4.2 Tests « À la borne » et « Au-delà de la borne » avec une `AnalysisLimits` réduite injectée (borne `N`, fichiers de `N` et `N + 1` fonctions) et le diagnostic produit. Couvre `› L'analyse structurelle d'un fichier est bornée en cardinalité`. Vérifier : `TEST(GrammarLanguageAnalyzerTest)`.
- [ ] 4.3 Test « Analyse trop longue » avec un moteur factice qui ne rend pas la main et un délai court injecté ; l'assertion porte sur l'état (aucun symbole, diagnostic, fichiers suivants analysés), pas sur une durée mesurée. Couvre `› L'analyse structurelle d'un fichier est bornée en durée`. Vérifier : `TEST(GrammarLanguageAnalyzerTest)`.
- [ ] 4.4 Test « Échec isolé » avec un moteur factice qui échoue au deuxième fichier : instance écartée, nouvelle instance au troisième. Couvre `› Un échec du moteur sur un fichier n'affecte pas les suivants`. Vérifier : `TEST(GrammarEnginePoolTest,GrammarLanguageAnalyzerTest)` ; le diagnostic ne contient ni trace ni chemin absolu.

## 5. Statistiques

- [ ] 5.1 Ajouter `symbolsByLanguage` à `IndexStatistics` et à `PublicOutput.IndexStatistics` ; recenser les constructeurs par `git grep -n "new IndexStatistics(\|new PublicOutput.IndexStatistics(" -- core adapters` ; test « Projet à deux niveaux » sur la CLI et sur REST. Couvre `multi-language-structure › Les statistiques d'index donnent le nombre de symboles par langage`. Vérifier : tests de parité des deux canaux et `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Djacoco.skip=true`.

## 6. Distribution

- [ ] 6.1 Écrire le contrôle « Contenu du JAR autonome » (aucun `.so`, `.dll`, `.dylib`, `.jnilib` apporté par le moteur) et l'ajouter aux contrats de release. Couvre `multi-language-structure › Le moteur d'analyse n'embarque aucun code natif et ne reçoit que le contenu`. Vérifier : contrôle vert sur le JAR construit ; assertion positive : le même contrôle trouve bien le module de grammaires dans le JAR.
- [ ] 6.2 Vérifier les artefacts : archive ZIP, installateur Windows, image Docker (SBOM, Trivy, smokes CLI, REST et MCP). Vérifier : workflows « Windows Installer » et « Docker Distribution » verts sur le HEAD de la PR ; tailles avant et après consignées.
- [ ] 6.3 Mesurer la durée d'indexation et le tas par les bancs existants, avant et après, en mesures alternées. Vérifier : valeurs confrontées aux critères de 1.1 ; `python scripts/verify-benchmark-thresholds.py` vert sans budget modifié, ou décision du mainteneur consignée.
- [ ] 6.4 Exécuter les tests des adaptateurs. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus,adapters/mcp-java,adapters/assistant-clients -am test -Djacoco.skip=true` vert, décomptes consignés.

## 7. Documentation durable

- [ ] 7.1 Ajouter à `docs/developer/multi-language.md` la section `## OpenSpec multi-language-structure` (liste des langages, correspondance des genres, bornes, repli, vues de composants, de séquence, de domaine et d'activité) et mettre à jour le tableau « Langages reconnus ». Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [ ] 7.2 Reporter la vue d'états dans `docs/developer/code-intelligence.md`, la vue de blocs et la vue de déploiement dans arc42 (`docs/architecture/arc42/`, fichiers des sections 5 et 7 relevés par `ls`), la vue de packages dans ARCH-0092, la construction du module dans `docs/developer/ci-and-supply-chain.md`. Vérifier : `bash .claude/scripts/contracts.sh`, `archgate check --base HEAD`.
- [ ] 7.3 Mettre à jour `docs/developer/current-limitations.md` (relations hors Java toujours par SCIP), `README.md`, `docs/user/` (reconstruction conseillée) et `docs/developer/openspec-traceability.md`. Vérifier : `bash .claude/scripts/contracts.sh`.

## 8. Validation complète

- [ ] 8.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 8.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.
- [ ] 8.3 Revue par les agents `nexus-reviewer` et `nexus-security-auditor`. Vérifier : comptes rendus joints à la PR.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
- Ouvrir un change pour les relations des langages ajoutés une fois la résolution des imports étudiée.
