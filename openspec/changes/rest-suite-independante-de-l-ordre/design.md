# Design

**Profil :** court (changement d'outillage : tests et CI, aucun code de production, aucun contrat public).

## Contexte

- [Existant vérifié] La suite de `adapters/rest-quarkus` compte 123 tests dans 25 classes ; 9 sont des `@QuarkusTest` qui partagent une seule application Quarkus démarrée par la première d'entre elles (`adapters/rest-quarkus/src/test/java/com/nexus/api/`).
- [Existant vérifié] Quarkus enregistre un orderer de classes qui exécute les `@QuarkusTest` en premier ; l'ordre par défaut ne révèle donc jamais une dépendance d'ordre. Le job `random-order` le remplace par `ClassOrderer$Random` (`.github/workflows/test-order-and-floor-proof.yml`, étape « Run MCP tests in random class and method order »).
- [Existant vérifié] Les propriétés système lues à chaque requête ou à chaque validation par l'adaptateur sont `nexus.rest.api-token`, `nexus.rest.trust-local`, `nexus.rest.harden-local`, `nexus.rest.exposure-mode`, `nexus.rest.allowed-project-roots`, `nexus.requireStrictPathIo` et `nexus.requirePrivateStorage` (`adapters/rest-quarkus/src/main/java/com/nexus/api/NexusRestSecurity.java:16-22`, `NexusRestProjectRootPolicy.java:21`, `core/src/main/java/com/nexus/config/SecurityPolicy.java`).
- Motivation et écarts : voir `proposal.md`.

## Objectifs / Hors objectifs

**Objectifs :**
- La suite REST passe sur chaque graine du balayage défini ci-dessous, en `ClassOrderer$Random` et `MethodOrderer$Random` (`adapter-contract-tests › Un test REST ne laisse aucun état de processus et ne dépend d'aucun état laissé`). **Balayage défini** : graines 1 à 20, 99 et 424242 pour le module REST ; graines 1 à 10, 99 et 424242 pour le module MCP. Une graine qui échoue hors du balayage est publiée par le job et se rejoue ; elle ouvre un correctif, pas une dérogation.
- Deux runs à graine égale exécutent les classes dans le même ordre (`adapter-contract-tests › L'ordre aléatoire rejoué à graine égale est identique d'un runner à l'autre`).

**Hors objectifs :**
- Réécrire les tests pour supprimer l'application Quarkus partagée : un profil par classe imposerait un redémarrage dans un nouveau chargeur de classes (limite déjà décrite dans `NexusRestLoopbackTransportTokenTest`).
- Rendre le core ou `assistant-clients` indépendants de l'ordre.

## Composants et responsabilités

Non applicable : aucun composant ni frontière ne change ; seuls des tests, une ressource de test et un job CI sont touchés.

## Modèle de domaine et invariants

Non applicable : aucun modèle de domaine.

## Traitements et interactions

- [Décision] Cause 1, `NexusRestExposureGuardTest#rememberAndSet` : la valeur d'origine d'une propriété absente est `null` ; `Map.putIfAbsent` traite une valeur `null` comme absente et la remplace au deuxième appel par la valeur déjà posée. L'assistant mémorise désormais l'origine une seule fois (`containsKey`).
- [Décision] Cause 2, pilote JDBC : `DriverManager` ne rend utilisable un pilote que si le chargeur de l'appelant résout la même classe. Un test hors Quarkus (`Class.forName("org.sqlite.JDBC")` dans `ApiMapperPrivacyTest`, ou la construction du core par `NexusApiApplicationService*Test`) enregistre la classe du chargeur applicatif ; l'application Quarkus, démarrée après, appelle `DriverManager` depuis le `QuarkusClassLoader` et échoue (`No suitable driver found`). `quarkus.class-loading.parent-first-artifacts=org.xerial:sqlite-jdbc` (ressources de test seulement) donne une seule classe de pilote aux deux chargeurs. Alternative écartée : forcer `Class.forName` dans `SqliteDatabase`, qui modifierait du code de production pour un défaut propre aux tests.
- [Décision] Rejeu : `ClassOrderer$Random` mélange la liste qu'il reçoit ; `-Dsurefire.runOrder=alphabetical` fixe cette liste, indépendamment de l'ordre du système de fichiers du runner.

## États et transitions

Non applicable : aucune entité à cycle de vie.

## Contrats d'interface

Non applicable : aucun contrat d'interface ne change ; l'interface de rejeu (`gh workflow run test-order-and-floor-proof.yml -f seed=<graine>`) est inchangée.

## Persistance et intégrité

Non applicable : aucun schéma ni migration.

## Transactions, concurrence et idempotence

Non applicable : les tests restent séquentiels (aucun parallélisme JUnit configuré).

## Sécurité et isolation

- [Exigence] Aucun test ne relâche `NexusRestExposureGuard` ni un contrôle de transport pour passer en désordre : seule la restauration d'état change.
- [Existant vérifié] Le job `random-order` garde `permissions: contents read`, `persist-credentials: false` et la graine par `env:`.
- [Décision] Les rapports Surefire sont publiés sur un dépôt public : le job n'en conserve que `TEST-*.xml` et `*.txt` (7 jours) des deux modules, pas les autres fichiers de `surefire-reports`. Ces rapports contiennent les propriétés système de la JVM forkée et `system-out` / `system-err` : un journal de test ne doit jamais contenir d'en-tête `Authorization`, de jeton ni de secret de CI (les jetons de test sont des valeurs synthétiques, voir `NexusRestLoopbackTransportTokenTest`).

## Erreurs et reprise

Non applicable : aucun diagnostic public ne change. Un échec du job se rejoue avec la graine du journal.

## Observabilité

- [Décision] Le journal du job publie la graine et la commande de rejeu avant la construction et avant chaque module testé, et les rapports Surefire des deux modules sont conservés 7 jours.

## Performance et mesure

Non applicable : aucun seuil. [Existant vérifié] La suite REST dure entre 30 et 60 secondes en local (voir `tasks.md`).

## Compatibilité, migration et retour arrière

Retour arrière : retirer `adapters/rest-quarkus` de `-pl` dans le workflow ; les corrections de tests sont neutres dans l'ordre par défaut.

## Décisions

- [Décision] Pas d'ADR : changement de tests et d'outillage CI, réversible, sans effet sur un module, une surface publique ou un format persisté (`.claude/rules/documentation.md`, « Quand écrire un ADR »).
- [Décision] Aucun plancher de couverture ne change : `coverage_floors.py` et la table de `docs/developer/adapter-coverage-gates.md` restent identiques.

## Risques / Compromis

- [Risque] Une graine non essayée révèle une autre dépendance → le job hebdomadaire la trouve, la graine est publiée pour le rejeu ; la liste des graines essayées figure dans `tasks.md`.
- [Risque] `parent-first-artifacts` masque un défaut de chargeur dans l'application → limité aux ressources de test, au seul pilote JDBC, qui n'a pas de code applicatif.

## Stratégie de vérification

- Balayage de graines de `ClassOrderer$Random` et `MethodOrderer$Random` sur `adapters/rest-quarkus`, plus `-Dsurefire.runOrder=random` et `reversealphabetical`, avant et après correction (`tasks.md`).
- Rejeu à graine égale : mêmes classes dans le même ordre dans les rapports Surefire (`tasks.md`).
- `python scripts/release/workflow_hygiene.py .github/workflows/*.yml`, `bash .claude/scripts/contracts.sh`, `./mvnw -B -ntp clean install`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `adapter-contract-tests › Un test REST ne laisse aucun état de processus et ne dépend d'aucun état laissé` | Propriété absente avant le test | Traitements, cause 1 | 1.1, 1.2 | voir `tasks.md` 1.2 |
| idem | Classe sans application avant une classe avec application | Traitements, cause 2 | 1.1, 1.3 | voir `tasks.md` 1.3 |
| idem | Ordre aléatoire de classes et de méthodes | Stratégie de vérification | 1.4 | voir `tasks.md` 1.4 |
| `adapter-contract-tests › L'ordre aléatoire rejoué à graine égale est identique d'un runner à l'autre` | Deux exécutions à graine égale | Traitements, rejeu | 2.1, 2.2 | voir `tasks.md` 2.2 |
| idem | Graine publiée | Observabilité | 2.1 | voir `tasks.md` 2.1 |
