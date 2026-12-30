# Tasks

Prérequis : tous les changes `audit-1227-s1-*` à `audit-1227-s6-*` de la campagne sont intégrés à sa branche.

Un commit local par groupe, de 2 à 8. Chaque groupe relit ses faits au HEAD et passe `bash .claude/scripts/contracts.sh`.

`TEST(<classes>)` : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Relevé au HEAD

- [x] 1.1 Revérifier les treize constats sur le HEAD, à partir du tableau de `proposal.md`, puis noter dans `design.md` pour chacun : encore vrai, changé, ou déjà corrigé par S1 à S6. Relire les pages et le code cités. Vérifier : le relevé porte le SHA.
- [x] 1.2 Mesurer le point de départ : volume du corpus `full` et corpus de référence de recherche. Vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` et `TEST(RepositoryReferenceCorpusTest)` avec `-Dnexus.search.quality=true` ; valeurs consignées.

## 2. Liens (AUD-DOC-10)

- [x] 2.1 Corriger dans `docs/architecture/adr/BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.md` le lien vers BE-0038 : il est dans `docs/project/history/adr/`. Rien d'autre ne change dans l'ADR. Couvre `openspec-documentation-contracts › Les liens relatifs de la documentation du dépôt sont contrôlés`. Vérifier : tâche 2.2 verte.
- [x] 2.2 Étendre `scripts/release/openspec_doc_contracts.py` à `docs/**/*.md`, `README.md` et `SECURITY.md` ; ignorer le code ; accepter `#L<n>`. Ajouter les cas négatifs et positifs des quatre scénarios à `scripts/release/test-openspec-doc-contracts.sh`. Couvre la même exigence. Vérifier : `bash scripts/release/test-openspec-doc-contracts.sh` ; il échoue si 2.1 est annulée.

## 3. ADR (AUD-DOC-09, AUD-DOC-19)

- [x] 3.1 Vérifier que SEC-0068 et DATA-0088 portent le statut accepté par le mainteneur, et que `docs/architecture/adr/README.md` donne le même. Vérifier : `git grep -n "Statut : proposée" -- docs/architecture/adr` ne rend que les gabarits, la règle de GEN-0095 et la convention du `README.md`.
- [x] 3.2 Dans `docs/developer/immutable-release-publishing.md`, retirer « cible » et « proposée » du titre et du texte sur SEC-0068, et dire que les réglages sont appliqués, d'après le relevé daté `docs/project/history/releases-immuables-et-tags-reglages-2026-11-11.md`. Garder l'ancienne ancre par une balise `<a id>`, pour ne pas toucher aux relevés datés, et corriger les liens courants. Vérifier : `git grep -n -i "proposed\|proposée" docs/developer/immutable-release-publishing.md` sans résultat sur SEC-0068 ; `bash scripts/release/test-final-audit-contracts.sh`.
- [x] 3.3 Ajouter à ARCH-0085, sous « Écarts constatés », le constat daté sur les divergences entre canaux, avec renvoi à `PublicOutputSchema`. Vérifier : la section « Decision » est inchangée dans `git diff`.
- [x] 3.4 Créer « Écarts constatés » dans BE-0098 : les relations structurelles se lisent au fil d'un curseur, pas par page de clé. Vérifier : la section « Decision » est inchangée dans `git diff`.
- [x] 3.5 Contrôler les règles des ADR. Vérifier : `archgate check --base HEAD`.

## 4. Architecture (AUD-DOC-02, AUD-DOC-03, AUD-DOC-14 points 1, 4 et 5)

- [x] 4.1 `docs/architecture/arc42/06-vue-execution.md` : index dérivés publiés avant SQLite, avec l'effet sur la reprise ; ajouter la fraîcheur et le retrait d'un projet. Couvre `operational-documentation-contracts › Les vues d'architecture suivent la publication des index et le token local`. Vérifier : relecture avec `ProjectIndexingService` ; `node scripts/openspec/check-mermaid.mjs docs/architecture/arc42/06-vue-execution.md`.
- [x] 4.2 `docs/architecture/arc42/03-contexte-perimetre.md` : accès réseau limité à un Ollama distant choisi, token loopback, port de management 9000. Couvre la même exigence. Vérifier : relecture avec `NexusRestExposureGuard` et `application.properties`.
- [x] 4.3 Arc42/04 (Maven, SCIP), arc42/05 et `docs/architecture/quality/scenarios.md` (`PrivateStoragePolicy`), arc42/10 et `docs/architecture/risks/register.md` (FTS trigram livré), arc42/01, 02 et 04 (renvois morts). Couvre AUD-DOC-02. Vérifier : chaque renvoi cité existe ; relecture avec `pom.xml`, `NexusApplicationFactory` et `V008__indexed_substring_search.sql`.
- [x] 4.4 `docs/architecture/overview.md` : une phrase et un lien pour l'indexation universelle, les segments sémantiques, le graphe étendu, la fraîcheur et le retrait. `docs/architecture/arc42/12-glossaire.md` : « segment » et « fraîcheur ». Couvre AUD-DOC-03. Vérifier : quatre notions présentes ; `scripts/self-smoke.ps1`, car `AGENTS.md` importe la page.
- [x] 4.5 `docs/architecture/quality/scenarios.md` : seuils JaCoCo par renvoi à `docs/developer/adapter-coverage-gates.md`, issues #50 et #53 fermées. Arc42/10 : titres sans numéro, avec les QS de `scenarios.md`. Couvre AUD-DOC-14. Vérifier : aucun `### QS-` dans arc42/10 ; chaque QS cité existe.
- [x] 4.6 Ajouter le contrat sur l'ordre de publication et le token à `scripts/release/operational_doc_contracts.py`, avec deux cas négatifs dans `scripts/tests/`. Couvre la même exigence que 4.1. Vérifier : `bash scripts/release/test-operational-doc-contracts.sh`.

## 5. Frontières et tests (AUD-DOC-05, AUD-DOC-13, AUD-DOC-18)

- [x] 5.1 `docs/developer/architecture-implementation.md` : spec du sprint 7 fusionnée, liste des règles d'après `CoreArchitectureRules`, membres longs d'après `long-methods.txt`. Couvre `core-package-boundaries › Les cycles de packages ne peuvent que décroître` (retirée). Vérifier : `TEST(CoreArchitectureTest,CorePackageCyclesTest,CoreMethodLengthTest)` ; les listes de la page égalent celles du code.
- [x] 5.2 Retirer « la baseline de cycles » du `Purpose` de `openspec/specs/core-package-boundaries/spec.md`, au moment de la synchronisation des specs. Vérifier : `openspec validate --specs --strict`.
- [x] 5.3 `docs/developer/reproduce-and-debug.md` : découpage porté par `QueryWindowSelector`. Relire la couverture au HEAD. Couvre `test-suite-reliability › Le découpage d'un fichier en fenêtres de contexte est exécuté par la suite par défaut`. Vérifier : lignes de `QueryWindowSelector` dans `core/target/site/jacoco/jacoco.xml` ; `TEST(ContextFragmentFactoryFileWindowsTest)`.
- [x] 5.4 Ajouter à `NexusResourceTest` un test propre à `GET /api/v1/projects/{projectId}` : projet connu, projet inconnu, aucun chemin racine dans la réponse. Mettre à jour les compteurs et le tableau de `docs/developer/adapter-coverage-gates.md`. Couvre `adapter-contract-tests › Un test par endpoint REST`. Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Dtest='NexusResourceTest,NexusProjectLifecycleResourceTest,NexusRestOutputParityTest' -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` ; une ligne de tableau par endpoint.

## 6. Pages développeur et utilisateur (AUD-DOC-06, AUD-DOC-07, AUD-DOC-14 points 2, 3, 4, 6 et 7)

- [x] 6.1 Réécrire `docs/developer/index-provenance.md` en français, au même chemin : invalidation par langage d'après `ProjectIndexingService#staleExternalProviders`, profil d'après `SemanticIndexingService#profileId`. Couvre AUD-DOC-06. Vérifier : mesures de 1.2 rejouées, sans baisse due à la page ; sinon ajuster la page, pas la référence.
- [x] 6.2 Remplacer les onze citations fausses par `Classe#méthode` ou le nom de l'étape, dans `semantic-search.md`, `architecture-implementation.md`, `rest-api.md` et `git-context.md` de `docs/developer/`. Relire aussi `secret-redaction.md:153`. Mettre à jour la règle « Liens » de `.claude/rules/documentation.md`. Couvre AUD-DOC-07. Vérifier : `git grep` trouve chaque symbole cité dans le fichier nommé.
- [x] 6.3 `docs/developer/agent-skills.md` : retirer l'état « à valider ». `docs/developer/search-ranking.md` et `docs/developer/large-scale-search.md` : `SearcherManager` partagé déjà livré. `docs/user/windows-installation.md` : token généré aussi pour le REST natif. Couvre AUD-DOC-14. Vérifier : relecture avec `BoundedLuceneSearcherCache` et `scripts/release/harden-windows-rest-auth-source.ps1`.
- [x] 6.4 `docs/developer/ci-and-supply-chain.md` : version OSV du workflow. Ajouter le contrat qui lit la version OSV et les seuils JaCoCo dans leur source, avec un cas négatif chacun. Couvre `operational-documentation-contracts › Les valeurs techniques recopiées sont comparées à leur source`. Vérifier : `bash scripts/release/test-operational-doc-contracts.sh`.
- [x] 6.5 Remplacer le numéro de profil sémantique par un renvoi à `docs/developer/semantic-search.md`, sauf dans les trois pages admises. Inverser le contrat actuel, avec un cas négatif, et adapter `.claude/skills/nexus-redaction-change/SKILL.md`. Couvre la même exigence. Vérifier : `git grep -l "content-v[0-9]" -- README.md docs/architecture docs/developer docs/user` ne rend que ces trois pages.

## 7. Index et variables (AUD-DOC-12)

- [x] 7.1 Ajouter à `docs/developer/README.md` les pages manquantes, groupées par sujet, et le contrat avec un cas négatif. Couvre `operational-documentation-contracts › L'index développeur liste chaque page développeur`. Vérifier : `bash scripts/release/test-operational-doc-contracts.sh`.
- [x] 7.2 Écrire `docs/user/environment-variables.md` d'après le code, une ligne par variable. L'ajouter à `docs/user/README.md`. Remplacer la liste du `README.md` par un renvoi, et adapter les contrats qui y cherchent une variable. Couvre `› Une page de référence décrit chaque variable d'environnement lue par NEXUS`. Vérifier : chaque défaut et chaque borne relus dans la classe citée.
- [x] 7.3 Ajouter le contrat des variables avec `scripts/release/environment_variables.py`. Cas négatifs : variable absente, variable disparue, défaut divergent, constante illisible. Couvre la même exigence. Vérifier : `python3 -m unittest discover -s scripts/tests -p 'test_contract*.py'`.
- [x] 7.4 Mesurer le corpus sémantique après l'ajout de la page. Vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` vert, plafond inchangé ; volume avant et après consigné.

## 8. Audits clos (AUD-DOC-08)

- [x] 8.1 Obtenir du mainteneur la confirmation du déplacement, exigée pour les relevés datés. Preuve : accord donné le 27/12/2026, consigné dans `design.md` (décision 9) ; à citer dans la PR.
- [x] 8.2 Déplacer par `git mv` `docs/project/audits/2026-10-17/` et `docs/project/audits/2026-11-16/` sous `docs/project/audits/archive/`. Recalculer les liens relatifs, sans toucher à la prose. Mettre à jour les chemins vivants : `openspec/config.yaml`, la référence d'ARCH-0092, la table de `docs/project/README.md`. Vérifier : contrat de liens vert ; `git grep -n -E "audits/2026-(10-17|11-16)"` ne rend que des documents datés, la table et les jeux de test.
- [x] 8.3 `docs/project/audits/README.md` : aucun audit en cours ; les deux derniers sont clos, avec les vrais chemins de leurs changes archivés, sprint 8 compris. Vérifier : chaque chemin cité existe.
- [x] 8.4 Contrôler les hooks et l'indexation après le déplacement. Vérifier : `pwsh -NoProfile -File .claude/hooks/tests/Test-Hooks.ps1`.

## 9. Documentation durable

- [x] 9.1 `docs/developer/openspec.md#openspec-openspec-documentation-contracts` et `docs/developer/ci-and-supply-chain.md#openspec-operational-documentation-contracts` : contrats ajoutés, périmètre et cas négatifs. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 9.2 Préparer les lignes de `docs/developer/openspec-traceability.md` : exigences ajoutées et modifiées, deux lignes retirées avec l'exigence de baseline. La preuve « couvert » de `queryRanges` est remplacée par celle du HEAD. Vérifier : chaque scénario du delta a sa ligne.

## 10. Validation complète et clôture

- [x] 10.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés. Preuve du 2026-12-30, `./mvnw -B -ntp -pl adapters/rest-quarkus -am test` : `core` 3 404 tests, 0 échec, 34 ignorés ; `rest-quarkus` 151 tests, 0 échec. Le build complet reste au pilote.
- [x] 10.2 `scripts/self-smoke.ps1`, après `./mvnw -B -ntp -pl core -am package -DskipTests`. Vérifier : succès, étape 9 comprise.
- [x] 10.3 `bash .claude/scripts/contracts.sh`. Vérifier : quatre contrats `PASS`.
- [x] 10.4 `archgate check --base HEAD`. Vérifier : aucune violation.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
