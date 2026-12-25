# Tasks

Commandes de test ciblé, notées ci-dessous : `TEST(<classes>)` = `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` ; `REST` = `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Djacoco.skip=true` ; `MCP` = `./mvnw -B -ntp -pl adapters/mcp-java -am test -Djacoco.skip=true`.

## 1. Décisions préalables (mainteneur)

- [ ] 1.1 Faire arrêter les noms publics des commandes, endpoints, outils et clés de sortie (propositions de `design.md`, « Contrats d'interface »), et la fusion éventuelle des outils MCP de statistiques et de fraîcheur. Vérifier : noms consignés dans `design.md`, la `[Question]` de `proposal.md` retirée ; si un nom change, la spec et les diagrammes sont mis à jour avant le groupe 2.
- [ ] 1.2 Faire trancher l'exposition de `deepJava` par MCP et la méthode de comparaison de la fraîcheur (empreintes, ou taille et date). Vérifier : décisions consignées, les `[Question]` retirées.

## 2. Cœur

- [ ] 2.1 Relire les records de sortie existants pour les symboles, les usages, l'indexation et les statistiques (`core/src/main/java/com/nexus/exposure/PublicOutput.java`, `PublicOutputProjection.java`) et corriger les noms cités dans `design.md`. Vérifier : noms réels consignés ; aucun record existant n'est modifié.
- [ ] 2.2 Écrire `NexusApplication.freshness` et ses tests : index à jour, un fichier ajouté, un modifié et un supprimé, projet non prêt, corpus au-delà de la borne d'entrées (borne réduite injectée, à `N` et `N + 1`), et preuve d'absence d'écriture (génération d'index, date de dernière indexation et contenu des répertoires d'index identiques avant et après, relevés non vides). Couvre `project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture`. Vérifier : `TEST(NexusApplicationFreshnessTest)`.
- [ ] 2.3 Ajouter `ProjectRepository.delete`, la suppression d'un index dérivé sur `SearchIndex` et `SemanticSearchIndex` (implémentations Lucene simples et persistantes, invalidation des caches), puis `NexusApplication.removeProject` ; recenser les implémentations et doubles de ces trois ports par `git grep -n "implements ProjectRepository\|implements SearchIndex\|implements SemanticSearchIndex"` et les adapter. Tests : cinq scénarios du retrait, test de cascade (aucune ligne du projet dans aucune table portant `project_id`, tables FTS5 comprises, et les lignes du second projet toujours présentes), test « aucun fichier du dépôt modifié » (relevé de l'arbre du dépôt avant et après). Couvre `› Un projet peut être retiré par la CLI et par REST`. Vérifier : `TEST(NexusApplicationRemoveProjectTest,SqliteProjectRepository*Test,LuceneSearchIndexTest,LuceneSemanticSearchIndexTest)`.
- [ ] 2.4 Vérifier les frontières du cœur. Vérifier : `TEST(CoreArchitectureTest,CorePackageCyclesTest)` verts sans modification de `CoreDependencyMatrix`.

## 3. MCP

- [ ] 3.1 Ajouter l'outil d'indexation à `NexusMcpTools` avec son test de contrat (un test par outil, `openspec/specs/adapter-contract-tests/spec.md`) : quatre scénarios, parité des clés avec le rapport d'indexation REST, non-fuite. Couvre `project-lifecycle-operations › MCP expose l'indexation d'un projet avec le contrat des autres canaux`. Vérifier : `MCP` ; `NexusMcpToolSchemaContractTest` mis à jour et vert.
- [ ] 3.2 Ajouter l'outil de statistiques avec son test de contrat (projet prêt, projet non prêt). Couvre `› MCP expose les statistiques d'index`. Vérifier : `MCP`.
- [ ] 3.3 Ajouter la vérification de fraîcheur aux trois canaux (commande CLI, endpoint REST, outil MCP, record de sortie et projection) avec un test de contrat par canal et le scénario « Même résultat sur les trois canaux » dans les trois tests de parité. Couvre `› La fraîcheur d'un index se vérifie à la demande sans écriture`. Vérifier : `TEST(CliOutputParityTest,NexusCliTest)`, `REST`, `MCP`.

## 4. CLI et REST

- [ ] 4.1 Ajouter les commandes `symbols` et `usages` à `NexusCli` et à `CliRenderer` (rendu humain et JSON par la projection existante), avec l'aide, l'usage et les codes de sortie. Couvre `project-lifecycle-operations › La CLI et REST exposent la recherche de symboles et d'usages`. Vérifier : `TEST(NexusCliTest,CliOutputParityTest,CliRendererSymbolRedactionTest)`.
- [ ] 4.2 Ajouter les endpoints REST de symboles et d'usages (modèles de requête, validation des limites par la politique commune) avec un test de contrat par endpoint et les trois scénarios de parité. Couvre la même exigence. Vérifier : `REST` ; `NexusRestOutputParityTest` étendu.
- [ ] 4.3 Ajouter `project remove` à la CLI et `DELETE /api/v1/projects/{projectId}` à REST, avec un test de contrat par surface : succès, projet inconnu, index occupé, authentification refusée sans jeton, non-fuite. Couvre `› Un projet peut être retiré par la CLI et par REST`. Vérifier : `TEST(NexusCliTest)`, `REST`.
- [ ] 4.4 Mettre à jour `PublicOutputSchema` (opérations propres à MCP : aucune ; opérations absentes de MCP : enregistrement et retrait) et écrire les trois scénarios de divergences. Couvre `› Les divergences entre canaux sont déclarées`. Vérifier : `TEST(PublicOutputSchema*Test)`, `MCP` ; assertion positive : la liste des outils MCP contient bien les trois outils ajoutés.

## 5. Mesure, sécurité et intégration

- [ ] 5.1 Mesurer la durée d'une vérification de fraîcheur sur le dépôt de référence et sur le corpus du « Scanner Corpus Benchmark ». Vérifier : valeurs consignées dans `design.md` (Performance et mesure), la `[Question]` retirée.
- [ ] 5.2 Exécuter les contrats de protocole et de distribution qui listent les outils ou les commandes (`scripts/release/test-mcp-protocol.ps1`, smokes Docker CLI, REST et MCP). Vérifier : workflow « Docker Distribution » vert sur le HEAD de la PR.
- [ ] 5.3 Mettre à jour les instructions générées par `adapters/assistant-clients` si elles citent les outils MCP. Vérifier : `./mvnw -B -ntp -pl adapters/assistant-clients -am test -Djacoco.skip=true`.
- [ ] 5.4 Revue par les agents `nexus-reviewer` et `nexus-security-auditor` (REST et suppression de données touchés). Vérifier : comptes rendus joints à la PR.

## 6. Documentation durable

- [ ] 6.1 Mettre à jour `docs/developer/cli.md`, `docs/developer/rest-api.md` et `docs/developer/mcp.md` (commandes, endpoints, outils, divergences, vue de cas d'utilisation et séquence « rafraîchir par MCP »). Vérifier : `bash .claude/scripts/contracts.sh` et syntaxe Mermaid (`scripts/openspec/check-mermaid.mjs`).
- [ ] 6.2 Ajouter à `docs/developer/indexing-pipeline.md` la section `## OpenSpec project-lifecycle-operations` (séquence du retrait, domaine, états), reporter la vue de composants dans `docs/developer/architecture-implementation.md` et arc42 §5, mettre à jour `README.md` (liste des commandes) et `docs/user/`. Vérifier : `bash .claude/scripts/contracts.sh`.
- [ ] 6.3 Mettre à jour `docs/developer/openspec-traceability.md` avec les six exigences et leurs tests réels. Vérifier : `bash .claude/scripts/contracts.sh`.

## 7. Validation complète

- [ ] 7.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris.
- [ ] 7.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
