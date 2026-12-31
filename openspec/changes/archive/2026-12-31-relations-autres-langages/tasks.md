# Tasks

Commande de test ciblé, notée `TEST(<classes>)` : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Porte d'entrée (avant tout code)

- [ ] 1.1 Vérifier que `structure-multi-langage` est archivé et relever les langages qu'il livre. Vérifier : `ls openspec/changes/archive | grep structure-multi-langage` ; liste lue dans l'énumération des langages à grammaire et consignée dans `design.md`. **Sans cet archivage, ou si l'étape 6 a été arrêtée, ne pas continuer.**
- [ ] 1.2 Mesurer la qualité des symboles livrés, par langage : sur un échantillon de fichiers réels relu à la main, part des définitions trouvées et part des symboles exacts (nom et lignes). Vérifier : chiffres, échantillon et date consignés dans `design.md` ; décision du porteur de poursuivre, par langage.
- [ ] 1.3 Relever pour chaque langage retenu sa règle d'import officielle : forme relative, racine fixe, ordre des extensions, part qui demande une configuration. Vérifier : tableau sourcé dans `design.md` ; un langage est couvert seulement si une forme d'import se résout sans configuration ni environnement. **Aucun langage couvert : clore ce change.**
- [ ] 1.4 Relire `proposal.md`, `design.md` et le delta avec les noms, packages et specs réels, dont `structural-relation-graph` et sa phrase sur la borne d'imports. Vérifier : plus aucune [Proposition] non tranchée ; `openspec validate relations-autres-langages --strict`.
- [ ] 1.5 Mesurer, par un prototype non fusionné, le coût de la réanalyse après l'ajout d'un fichier et la part d'imports résolus, non résolus et ambigus sur le dépôt de référence. Vérifier : mesures alternées avec et sans, consignées ; coût admis décidé par le porteur, ou autre option de `design.md` retenue.
- [ ] 1.6 Rédiger l'ADR au prochain numéro d'ADR libre (skill `nexus-adr`), qui complète BE-0087, BE-0098 et l'ADR de l'étape 6, et le faire accepter. Vérifier : `archgate check --base HEAD` ; statut « acceptée » daté avant le groupe 2.

## 2. Lecture et résolution des imports (`core`, package de l'étape 6)

- [ ] 2.1 Écrire `ImportResolverTest`, puis une règle par langage couvert. Couvre `multi-language-import-relations › Un import résolu vers un seul fichier du projet crée une relation` et `› Un import non résolu ne crée aucune relation`. Vérifier : `TEST(ImportResolverTest)` ; le nombre de langages testés est celui des langages couverts ; chaque refus est apparié à un import voisin qui se résout.
- [ ] 2.2 Transmettre les chemins du scan à l'analyseur et enregistrer les relations, sans doublon. Couvre les mêmes exigences et `› Aucune autre relation n'est déduite sans les types`. Vérifier : `TEST(GrammarImportRelationsTest,MultiLanguageIndexingIntegrationTest,CoreArchitectureTest)`, sous Windows et Linux.
- [ ] 2.3 Compter les imports ambigus et produire un diagnostic par langage, trié par langage. Couvre `› Un import ambigu est signalé sans créer de relation`. Vérifier : `TEST(GrammarImportRelationsTest)`.
- [ ] 2.4 Appliquer la borne de relations avec une `AnalysisLimits` réduite injectée, et donner aux diagnostics d'import leur propre libellé (`IndexDocumentPublisher.java:129` les nommerait « héritage incomplet »). Couvre `› Les imports d'un fichier sont bornés`. Vérifier : `TEST(GrammarImportRelationsTest)` à `R` et `R + 1`.

## 3. Incrémental (`core`, `IndexDocumentPublisher`)

- [ ] 3.1 Réanalyser les fichiers des langages couverts quand l'ensemble des chemins change (ou l'option retenue en 1.5). Couvre `› Une indexation incrémentale donne les mêmes relations qu'une reconstruction`. Vérifier : `TEST(ImportRelationsIncrementalTest,ProjectIndexingServiceTest)` ; après chaque scénario, les relations sont comparées à celles d'une reconstruction ; assertion positive : une indexation sans changement ne réanalyse aucun fichier.

## 4. Graphe (`core`, `SqliteGraphQueries`)

- [ ] 4.1 Résoudre une cible par chemin, dans les deux sens, et écarter ces relations des requêtes par nom de type. Couvre `› Une relation d'import vers un fichier relie les deux fichiers dans le graphe`. Vérifier : `TEST(SqliteGraphNeighborhoodProjectionTest,GraphNeighborhoodProjectionTest)` à `M` et `M + 1`, avec le cas « Type et chemin homonymes » et un lien fourni aussi par SCIP.
- [ ] 4.2 Ajouter les nouvelles requêtes au contrôle des plans. Couvre `› Le voisinage des imports vers un fichier est lu par index`. Vérifier : `TEST(SqliteGraphQueryPlanTest)`.
- [ ] 4.3 Mesurer le classement et la durée, avant et après. Vérifier : `TEST(RepositoryReferenceCorpusTest)` vert sans seuil abaissé, résultats consignés ; `python scripts/verify-benchmark-thresholds.py` vert sur les mesures du Scale Benchmark.

## 5. Documentation durable

- [ ] 5.1 Ajouter à `docs/developer/multi-language.md` la section `## OpenSpec multi-language-import-relations` : langages couverts, règle par langage, ce qui n'est pas résolu, vues du change. Vérifier : `bash .claude/scripts/contracts.sh` et `scripts/openspec/check-mermaid.mjs`.
- [ ] 5.2 Mettre à jour `docs/developer/search-ranking.md` (graphe), `code-intelligence.md`, `current-limitations.md` et `docs/user/` (reconstruction conseillée). Vérifier : `bash .claude/scripts/contracts.sh`.
- [ ] 5.3 Mettre à jour `docs/project/governance/ROADMAP.md` et préparer les lignes de `docs/developer/openspec-traceability.md`. Vérifier : une ligne par scénario, chaque test cité existe.

## 6. Validation complète

- [ ] 6.1 `./mvnw clean install`. Vérifier : `BUILD SUCCESS`, décomptes consignés, sautés compris.
- [ ] 6.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD.
- [ ] 6.3 `bash .claude/scripts/contracts.sh`. Vérifier : tous les contrats passent.
- [ ] 6.4 `archgate check --base HEAD`. Vérifier : aucune violation.
- [ ] 6.5 Revue par `nexus-reviewer` et `nexus-security-auditor`. Vérifier : comptes rendus joints à la PR.

## Workflow follow-up

- Synchroniser les specs puis archiver après la revue, sur demande explicite.
