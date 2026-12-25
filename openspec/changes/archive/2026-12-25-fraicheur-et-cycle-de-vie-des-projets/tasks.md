# Tasks

Commandes de test ciblé, notées ci-dessous : `TEST(<classes>)` = `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` ; `REST` = `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Djacoco.skip=true` ; `MCP` = `./mvnw -B -ntp -pl adapters/mcp-java -am test -Djacoco.skip=true`.

## 1. Décisions préalables (mainteneur)

- [x] 1.1 Arrêter les noms publics des commandes, endpoints, outils et clés de sortie. Preuve : décision du mainteneur du 25/12/2026, `design.md` (Contrats d'interface).
- [x] 1.2 Arrêter l'exposition de `deepJava` par MCP et la méthode de comparaison de la fraîcheur. Preuve : décision du mainteneur du 25/12/2026, `design.md` (Décisions).

## 2. Cœur

- [x] 2.1 Relire les records de sortie existants pour les symboles, les usages, l'indexation et les statistiques (`core/src/main/java/com/nexus/exposure/PublicOutput.java`, `PublicOutputProjection.java`) et corriger les noms cités dans `design.md`. Vérifier : noms réels consignés ; aucun record existant n'est modifié.
- [x] 2.2 Écrire `NexusApplication.freshness` et ses tests : index à jour, un fichier ajouté, un modifié et un supprimé, projet non prêt, corpus au-delà de la borne d'entrées (borne réduite injectée, à `N` et `N + 1`), et preuve d'absence d'écriture (génération d'index, date de dernière indexation et contenu des répertoires d'index identiques avant et après, relevés non vides). Couvre `project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture`. Vérifier : `TEST(NexusApplicationFreshnessTest)`.
- [x] 2.3 Ajouter `ProjectRepository.delete`, la suppression d'un index dérivé sur `SearchIndex` et `SemanticSearchIndex` (implémentations Lucene simples et persistantes, invalidation des caches), puis `NexusApplication.removeProject` ; recenser les implémentations et doubles de ces trois ports par `git grep -n "implements ProjectRepository\|implements SearchIndex\|implements SemanticSearchIndex"` et les adapter. Tests : cinq scénarios du retrait, test de cascade (aucune ligne du projet dans aucune table portant `project_id`, tables FTS5 comprises, et les lignes du second projet toujours présentes), test « aucun fichier du dépôt modifié » (relevé de l'arbre du dépôt avant et après). Couvre `› Un projet peut être retiré par la CLI et par REST`. Vérifier : `TEST(NexusApplicationRemoveProjectTest,SqliteProjectRepository*Test,LuceneSearchIndexTest,LuceneSemanticSearchIndexTest)`.
- [x] 2.4 Vérifier les frontières du cœur. Vérifier : `TEST(CoreArchitectureTest,CorePackageCyclesTest)` verts sans modification de `CoreDependencyMatrix`.
- [x] 2.5 Borner les vérifications de fraîcheur simultanées (deux par application, une par projet, sans attente), refuser une racine JDT LS non approuvée avant tout changement d'état, supprimer le workspace JDT LS au retrait et réduire la fenêtre entre contrôle et parcours de la suppression. Couvre `› Les vérifications de fraîcheur simultanées sont bornées`. Vérifier : `TEST(NexusApplicationFreshnessTest,NexusApplicationDeepJavaTrustTest,NexusApplicationRemoveProjectTest,PrivateStorageDeletionTest)`, `REST`, `MCP`.

## 3. MCP

- [x] 3.1 Ajouter l'outil d'indexation à `NexusMcpTools` avec son test de contrat (un test par outil, `openspec/specs/adapter-contract-tests/spec.md`) : quatre scénarios, parité des clés avec le rapport d'indexation REST, non-fuite. Couvre `project-lifecycle-operations › MCP expose l'indexation d'un projet avec le contrat des autres canaux`. Vérifier : `MCP` ; `NexusMcpToolSchemaContractTest` mis à jour et vert.
- [x] 3.2 Ajouter l'outil de statistiques avec son test de contrat (projet prêt, projet non prêt). Couvre `› MCP expose les statistiques d'index`. Vérifier : `MCP`.
- [x] 3.3 Ajouter la vérification de fraîcheur aux trois canaux (commande CLI, endpoint REST, outil MCP, record de sortie et projection) avec un test de contrat par canal. Le scénario « Même résultat sur les trois canaux » est vérifié canal par canal contre le contrat de clés commun, chacun sur sa fixture : aucun test ne compare deux sorties entre elles. Couvre `› La fraîcheur d'un index se vérifie à la demande sans écriture`. Preuve : `NexusCliProjectLifecycleTest#freshnessCountsTheChangesWithoutNamingAFile`, `NexusProjectLifecycleResourceTest#freshnessCountsTheChangesWithoutNamingAFile`, `NexusMcpIndexToolsTest#anAssistantDetectsAndRefreshesAStaleIndex`, `NexusMcpOutputParityTest#indexToolsMatchThePublicContract`.

## 4. CLI et REST

- [x] 4.1 Ajouter les commandes `symbols` et `usages` à `NexusCli` et à `CliRenderer` (rendu humain et JSON par la projection existante), avec l'aide, l'usage et les codes de sortie. Couvre `project-lifecycle-operations › La CLI et REST exposent la recherche de symboles et d'usages`. Vérifier : `TEST(NexusCliTest,CliOutputParityTest,CliRendererSymbolRedactionTest)`.
- [x] 4.2 Ajouter les endpoints REST de symboles et d'usages (modèles de requête, validation des limites par la politique commune) avec un test de contrat par endpoint et les trois scénarios de parité. Couvre la même exigence. Preuve, dans `NexusProjectLifecycleResourceTest` et non dans `NexusRestOutputParityTest` : `symbolsMatchThePublicContract`, `usagesMatchThePublicContract`, `symbolAndUsageBoundsAreThoseOfSearch`, `usagesReturnTenRelationsByDefault` (plus de dix relations indexées) et `symbolsReturnTheOrderedListOfTheCore`, dont l'équivalent existe en CLI (`NexusCliProjectLifecycleTest`) et en MCP (`NexusMcpIndexToolsTest`).
- [x] 4.3 Ajouter `project remove` à la CLI et `DELETE /api/v1/projects/{projectId}` à REST, avec un test de contrat par surface : succès, projet inconnu, index occupé, authentification refusée sans jeton, non-fuite. Couvre `› Un projet peut être retiré par la CLI et par REST`. Vérifier : `TEST(NexusCliTest)`, `REST`.
- [x] 4.4 Mettre à jour `PublicOutputSchema` (opérations propres à MCP : aucune ; opérations absentes de MCP : enregistrement et retrait) et écrire les trois scénarios de divergences. Couvre `› Les divergences entre canaux sont déclarées`. Vérifier : `TEST(PublicOutputSchema*Test)`, `MCP` ; assertion positive : la liste des outils MCP contient bien les trois outils ajoutés.

## 5. Mesure, sécurité et intégration

- [x] 5.1 Mesurer la durée d'une vérification de fraîcheur sur le dépôt de référence et sur le corpus du « Scanner Corpus Benchmark ». Vérifier : valeurs consignées dans `design.md` (Performance et mesure).
- [x] 5.2 Exécuter les contrats de protocole et de distribution qui listent les outils ou les commandes (`scripts/release/test-mcp-protocol.ps1`, smokes Docker CLI, REST et MCP). Vérifier : `scripts/release/test-mcp-protocol.ps1` vert sur le poste ; image construite et smokes CLI, REST et MCP lancés en local par Docker.
- [x] 5.3 Mettre à jour les instructions générées par `adapters/assistant-clients` si elles citent les outils MCP. Vérifier : `./mvnw -B -ntp -pl adapters/assistant-clients -am test -Djacoco.skip=true`.
- [x] 5.4 Revue par les agents `nexus-reviewer` et `nexus-security-auditor` (REST et suppression de données touchés). Vérifier : aucun constat bloquant ouvert, conclusions consignées dans `design.md` (« Conclusions des revues »).

## 6. Documentation durable

- [x] 6.1 Mettre à jour `docs/developer/cli.md`, `docs/developer/rest-api.md` et `docs/developer/mcp.md` (commandes, endpoints, outils, divergences, vue de cas d'utilisation et séquence « rafraîchir par MCP »). Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [x] 6.2 Ajouter à `docs/developer/indexing-pipeline.md` la section `## OpenSpec project-lifecycle-operations` (séquence du retrait, domaine, états), reporter la vue de composants dans `docs/developer/architecture-implementation.md` et arc42 §5, mettre à jour `README.md` (liste des commandes) et `docs/user/`. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 6.3 Préparer les lignes de matrice dans `design.md` (« Lignes de matrice prêtes à copier »), copiées par le pilote à l'archivage avec la spec de référence. Vérifier : une ligne par scénario du delta, méthodes de test existantes, `bash .claude/scripts/contracts.sh`.

## 7. Validation complète

- [x] 7.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris. Résultat sur `a915e2e8` : `BUILD SUCCESS`, 1 917 tests, 28 sautés, 0 échec.
- [x] 7.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD. Résultat sur `a915e2e8` : `SELF-SMOKE SUCCESS`.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
