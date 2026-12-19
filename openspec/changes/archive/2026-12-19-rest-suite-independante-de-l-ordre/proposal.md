# Proposition

## Why

Le job `random-order` de `.github/workflows/test-order-and-floor-proof.yml` ne rejoue que le module MCP : la suite de `adapters/rest-quarkus` échoue en ordre aléatoire (tâche 7.4 de `openspec/changes/archive/2026-12-18-audit-1116-s2-couverture-et-erreurs-tracees/tasks.md`). L'exigence `adapter-contract-tests › Un job planifié exécute les tests REST et MCP en ordre aléatoire` n'est donc tenue que pour MCP, et `adapter-contract-tests › Les tests de contrat ne dépendent pas de leur ordre` n'a jamais été prouvée côté REST.

- [Existant vérifié] Ordre par défaut : `QuarkusTestProfileAwareClassOrderer` de Quarkus place les `@QuarkusTest` avant les autres classes ; `-Dsurefire.runOrder=alphabetical` et `reversealphabetical` ne changent donc pas l'ordre des classes (rapports Surefire identiques, 2026-12-18, `./mvnw -B -ntp -pl adapters/rest-quarkus test`). Seul `-Djunit.jupiter.testclass.order.default=...ClassOrderer$Random` le remplace et révèle les dépendances.
- [Existant vérifié] Avec `ClassOrderer$Random`, `MethodOrderer$Random` et la graine 424242, la suite REST échoue en 25 tests (`ApiMapperPrivacyTest`, `NexusRestOutputParityTest`, `InternalErrorLoggingQuarkusTest`, `NexusProjectStateConflictIntegrationTest`, `NexusRestLoopbackTransportTrustLocalTest`, `NexusApiApplicationServiceRequestedSourcesTest`) ; la graine 2 échoue sur `NexusRestLoopbackTransportTrustLocalTest` (voir `tasks.md`, groupe 1, pour les commandes et résultats).
- [Écart] Critère de rejeu non tenu (tâche 7.1 de S2) : à graine égale, l'ordre des classes diffère d'un run `workflow_dispatch` à l'autre (runs 50360550557 et 50361021387, `seed=424242`, module MCP), parce que `ClassOrderer$Random` mélange la liste de classes dans l'ordre où Surefire la découvre (ordre du système de fichiers du runner, aucun `runOrder` fixé dans les POM : `pom.xml:217-226`).

## What Changes

- [Exigence] La suite de `adapters/rest-quarkus` passe quel que soit l'ordre des classes et des méthodes, sans désactiver de test ni abaisser d'assertion ni de seuil de couverture.
- [Décision] Cause 1, état de processus fuyant hors de `NexusRestExposureGuardTest` : l'assistant `rememberAndSet` appelait `Map.putIfAbsent`, qui écrase une valeur d'origine `null` (propriété absente) au deuxième appel et restaure alors la valeur posée par le test (jeton, `nexus.rest.trust-local=false`, `nexus.requireStrictPathIo=true`…) pour les classes suivantes. Correction à la source : mémorisation par `containsKey`.
- [Décision] Cause 2, pilote JDBC SQLite enregistré dans deux chargeurs de classes : `DriverManager` est global au processus ; un test qui construit le core directement (`ApiMapperPrivacyTest`, `NexusApiApplicationService*Test`) enregistre le pilote du chargeur applicatif avant le démarrage de Quarkus, et le `QuarkusClassLoader` échoue ensuite avec `No suitable driver found for jdbc:sqlite`. Correction : `quarkus.class-loading.parent-first-artifacts=org.xerial:sqlite-jdbc` dans les ressources de test du module REST.
- [Décision] Rejeu à graine égale : fixer `-Dsurefire.runOrder=alphabetical` dans le job `random-order`, de sorte que la liste que `ClassOrderer$Random` mélange ne dépende plus du système de fichiers du runner ; la graine reste publiée dans le journal.
- [Décision] Le job `random-order` rejoue `adapters/mcp-java` et `adapters/rest-quarkus`, comme l'exige la spec ; le nom du job et la documentation courante suivent.
- [Proposition] Un test de non-régression de l'assistant de restauration des propriétés n'est pas ajouté : la preuve est le job `random-order` lui-même et les graines consignées dans `tasks.md`.

## Type de changement

outillage (tests et CI ; aucun code de production ni contrat public ne change).

## Périmètre et exclusions

**Dans le périmètre :**
- Les tests et les ressources de test de `adapters/rest-quarkus`.
- Le job `random-order` de `.github/workflows/test-order-and-floor-proof.yml` (modules, `runOrder`, journal de la graine) et sa documentation (`docs/developer/ci-and-supply-chain.md`, `docs/developer/adapter-coverage-gates.md`, `docs/developer/reproduce-and-debug.md` si elle cite la commande).

**Hors périmètre :**
- Tout code de production (`core`, `adapters/*/src/main`) : le comportement de `SqliteDatabase`, de `SecurityPolicy` et des filtres REST ne change pas.
- Les planchers de couverture (`coverage_floors.py`, table de `adapter-coverage-gates.md`) : aucune règle JaCoCo ne bouge.
- Le module `adapters/assistant-clients` et le `core` : leur ordre d'exécution n'est pas demandé par `adapter-contract-tests`.
- L'archivage du change : il suit la fusion, par une PR séparée.

## Capabilities

### New Capabilities

### Modified Capabilities
- `adapter-contract-tests`: deux exigences ajoutées (indépendance de la suite REST vis-à-vis de l'état de processus laissé par une autre classe ; ordre rejoué à graine égale indépendant de la découverte des classes).

## Impact

- Tests : `adapters/rest-quarkus/src/test/java/com/nexus/api/NexusRestExposureGuardTest.java`, `adapters/rest-quarkus/src/test/resources/application.properties`, et les autres classes que les balayages de graines désignent (liste dans `tasks.md`).
- CI : `.github/workflows/test-order-and-floor-proof.yml` (job `random-order`), contrôlé par `scripts/release/workflow_hygiene.py`.
- Documentation courante : `docs/developer/ci-and-supply-chain.md` (références `chemin:ligne` du workflow à recalculer), `docs/developer/adapter-coverage-gates.md` (écart levé), `docs/developer/openspec-traceability.md` (lignes `adapter-contract-tests`).
- Aucun seuil de couverture, aucune dépendance, aucun contrat public.
