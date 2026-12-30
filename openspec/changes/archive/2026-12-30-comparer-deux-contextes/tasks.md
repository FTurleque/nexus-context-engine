# Tasks

Commande de test ciblé, notée `TEST(<classes>)` : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Conditions de départ

- [x] 1.1 Relire l'accord du porteur du 27/12/2026 (`design.md`, Décisions) et le périmètre qu'il fixe : sans état, documents fournis par l'appelant, rien de conservé. Vérifier : aucune tâche ci-dessous n'écrit ni ne lit l'index.
- [x] 1.2 Vérifier que `audit-1227-s5-frontieres-et-contrats-types` est archivé et relire les records de métadonnées qu'il laisse. Vérifier : `ls openspec/changes/archive | grep audit-1227-s5` ; noms des types et lignes citées dans `design.md` corrigés avant le groupe 2. **Sans cet archivage, ne pas coder.**

## 2. Lecture et contrôle des documents (`core`, `com.nexus.exposure`)

- [x] 2.1 Écrire `ContextDocumentTest` puis `ContextDocument` : lecture d'un arbre `Map`, simple ou fédéré, clé `command` admise, refus des quatre scénarios d'invalidité sans recopier de valeur. Couvre `context-comparison › Un document qui n'est pas une sortie de contexte est refusé`. Vérifier : `TEST(ContextDocumentTest)` ; assertion positive : la sortie réelle de `PublicOutputProjection.context` est acceptée.
- [x] 2.2 Déclarer dans `ContextDocument` les bornes de structure (16 niveaux racine comprise, 100 000 valeurs pour tout le document) et les vérifier sur l'arbre avant toute autre lecture. Couvre `› La structure d'un document est bornée avant la comparaison`. Vérifier : `TEST(ContextDocumentTest)` avec N et N+1 pour les deux bornes.
- [x] 2.3 Relever les champs absents et compter les champs inconnus d'après les records du contrat. Couvre `› Un écart de version de schéma n'est pas présenté comme un changement`. Vérifier : `TEST(ContextDocumentTest)` ; un champ ajouté à un record sans être géré fait échouer un test qui parcourt ses composantes.

## 3. Comparaison et projection (`core`, `com.nexus.exposure`)

- [x] 3.1 Écrire `ContextComparatorTest` puis l'appariement en quatre étapes. Couvre `› Chaque élément est apparié au plus une fois selon un ordre fixe`. Vérifier : `TEST(ContextComparatorTest)` avec les cinq scénarios, des doublons exacts et les deux égalités de comptage du design.
- [x] 3.2 Rapporter éléments, rangs, scores, contenu et compteur d'inchangés. Couvre `› Les éléments ajoutés, retirés et modifiés sont rapportés`, `› Le contenu des éléments n'est jamais réaffiché` et « Deux contextes identiques ». Vérifier : `TEST(ContextComparatorTest)` ; la réponse sérialisée ne contient aucune ligne du contenu, et ses deux empreintes sont celles de `FileHasher.sha256`.
- [x] 3.3 Comparer raisons et exclusions selon `explain`. Couvre `› Raisons et exclusions ne sont comparées qu'entre deux contextes expliqués`. Vérifier : `TEST(ContextComparatorTest)`.
- [x] 3.4 Comparer demande, budget et métadonnées ; tenir en une constante la liste des clés jamais comparées. Couvre `› Les changements de demande, de budget et de métadonnées sont rapportés` et « Champ absent d'une ancienne version ». Vérifier : `TEST(ContextComparatorTest)` ; un test montre que chaque clé de cette liste existe dans les records.
- [x] 3.5 Ajouter les records à `PublicOutput` et `PublicOutputProjection.contextComparison`, avec masquage et tri. Couvre `› Tout texte restitué est traité comme non fiable` et `› Le résultat de la comparaison est déterministe`. Vérifier : `TEST(PublicOutputProjectionTest,ContextComparatorTest,CoreArchitectureTest)` ; valeurs factices seulement (`FAKE1`).

## 4. Surfaces

- [x] 4.1 CLI : `NexusApplication.compareContexts`, commande `context-compare`, lecture bornée des deux fichiers, rendu humain et JSON, aide. Les postures de sécurité (`SecurityPolicy`) sont installées par la composition avant toute lecture par `SafeFileIO`, sans ouvrir ni créer `NEXUS_HOME`. Couvre `› Deux sorties de contexte fournies par l'appelant sont comparées sans état`, `› La taille des deux documents est bornée avant désérialisation` et « Différences trouvées ». Vérifier : `TEST(ContextCompareCliTest,NexusCliTest)` avec 1 048 576 et 1 048 577 octets, `NEXUS_HOME` non créé, `NEXUS_REQUIRE_STRICT_PATH_IO=true` appliqué, un fichier UTF-16 avec marque (redirection de Windows PowerShell 5.1) et un lien symbolique refusé.
- [x] 4.2 REST : `ContextComparisonResource` et modèle de requête. Couvre les mêmes exigences et « Corps REST au-delà de la borne ». Vérifier : `./mvnw -B -ntp -pl adapters/rest-quarkus -am test -Djacoco.skip=true` ; tests `200`, `400`, `401`, `413` sur l'application démarrée, comme `NexusResourceTest`.
- [x] 4.3 MCP : outil `compare_contexts`, propriété objet libre dans `McpToolSchemas`, mise en garde et borne dans la description. Couvre « Liste des outils MCP » et « Projet inconnu du registre ». Vérifier : `./mvnw -B -ntp -pl adapters/mcp-java -am test -Djacoco.skip=true`, dont `NexusMcpToolSchemaContractTest` et `NexusMcpServerIntegrationTest`.
- [x] 4.4 Inscrire l'opération dans `PublicOutputSchema.OPERATIONS` et comparer les trois canaux sur la même paire de documents. Couvre `› La comparaison a le même contrat sur la CLI, REST et MCP`. Vérifier : `PublicOutputSchemaTest`, `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest`.
- [x] 4.5 Recenser les listes d'outils et de commandes à compléter par `git grep -n "explain_context_across_projects\|context-federated"`, dont `scripts/release/test-mcp-protocol.ps1`. Vérifier : chaque occurrence est mise à jour ou écartée avec sa raison dans le compte rendu.

## 5. Documentation durable

- [x] 5.1 Ajouter à `docs/developer/context-building.md` la section `## OpenSpec context-comparison` : vues de composants, séquence, domaine et activité, règles d'appariement, champs jamais comparés, limites. Vérifier : `bash .claude/scripts/contracts.sh` et `scripts/openspec/check-mermaid.mjs`.
- [x] 5.2 Mettre à jour `docs/developer/cli.md`, `rest-api.md`, `mcp.md` (vue de cas d'utilisation), `adapter-coverage-gates.md`, `current-limitations.md`, `docs/user/quickstart.md` et `README.md`. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 5.3 Mettre à jour `docs/project/governance/ROADMAP.md` (idée devenue livrée) et préparer les lignes de `docs/developer/openspec-traceability.md`. Vérifier : une ligne par scénario, chaque test cité existe.

## 6. Validation complète

- [x] 6.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés (30/12/2026, Windows : core 3 372 tests, REST 150, MCP 85, aucun échec)
- [x] 6.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [x] 6.3 `bash .claude/scripts/contracts.sh`. Vérifier : tous les contrats passent.
- [x] 6.4 `archgate check --base HEAD`. Vérifier : aucune violation.

## Workflow follow-up

- Synchroniser les specs puis archiver après la revue, sur demande explicite.
