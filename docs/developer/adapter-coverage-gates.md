# Gates de couverture des adaptateurs

NXA2-09 contractualise la couverture JaCoCo des trois modules d'adaptation NEXUS : REST, MCP et assistant-clients. Ce document décrit aussi le gate du core et les planchers par paquet et par classe qui complètent le niveau `BUNDLE`.

## Principe

Les seuils sont des planchers de non-régression exécutés par `jacoco:check` pendant la phase Maven `verify`. Ils ne remplacent pas les tests fonctionnels et ne doivent pas être abaissés pour faire passer une régression.

Aucune classe ni aucun package de production n'est exclu du calcul pour atteindre les seuils.

## Baselines mesurées

La première mesure sur GitHub Actions, avant correction de l'instrumentation MCP, a donné :

| Module | Lignes | Branches |
|---|---:|---:|
| core | 79,07 % | 61,85 % |
| REST | 61,19 % | 64,38 % |
| MCP | 6,71 % | 13,79 % |
| assistant-clients | 66,39 % | 49,44 % |

Le score MCP initial ne reflétait pas les scénarios réellement exécutés : `NexusMcpServerIntegrationTest` démarre le serveur MCP dans une JVM enfant, alors que l'agent JaCoCo hérité de Surefire instrumentait seulement la JVM de test.

NXA2-09 ajoute donc un agent JaCoCo à la JVM enfant. Pour rester fiable sur Linux **et Windows**, la collecte ne dépend ni d'une écriture concurrente ni du dump automatique à l'arrêt du processus :

- la JVM Surefire écrit `target/jacoco.exec` ;
- le serveur MCP enfant expose son agent JaCoCo en `tcpserver` uniquement sur `127.0.0.1`, sur un port éphémère réservé par le test ;
- avant `client.closeGracefully()`, `NexusMcpServerIntegrationTest` récupère explicitement les données d'exécution avec `ExecDumpClient` et les enregistre dans `target/jacoco-mcp-child.exec` ;
- `jacoco:merge` fusionne ensuite `jacoco.exec` et `jacoco-mcp-child.exec` dans `target/jacoco-merged.exec` ;
- le rapport MCP et `jacoco:check` utilisent exclusivement ce fichier fusionné.

Le dump explicite avant arrêt est nécessaire parce que le transport STDIO client du SDK MCP peut terminer le processus serveur ; la couverture ne doit donc pas dépendre d'un flush de fin de JVM dont la sémantique diffère selon le système d'exploitation.

### Baseline NXA7

L'audit NXA7 a ajouté une qualification CLI directe de `assistant-clients` couvrant les profils, modes, formats et erreurs d'arguments. Le reactor Linux qualifié sur le code NXA7 mesure :

| Module | Lignes couvertes | Lignes | Branches couvertes | Branches |
|---|---:|---:|---:|---:|
| core | 6 066 / 7 574 | 80,09 % | 2 058 / 3 257 | 63,19 % |
| REST | 360 / 518 | 69,50 % | 145 / 215 | 67,44 % |
| MCP | 291 / 328 | 88,72 % | 35 / 58 | 60,34 % |
| assistant-clients | 119 / 122 | **97,54 %** | 77 / 89 | **86,52 %** |

Le nouveau plancher `assistant-clients` est volontairement inférieur à cette mesure de plusieurs points afin de conserver une marge d'évolution tout en empêchant un retour vers la baseline historique de 66,39 % / 49,44 %.

## Seuils bloquants

Chaque module exécute deux `jacoco:check` : `jacoco-check`, hérité du `pom.xml` racine (`BUNDLE`, 65 % des lignes, 55 % des branches, propriétés `nexus.coverage.line.minimum` et `nexus.coverage.branch.minimum`), et l'exécution propre au module. Le seuil effectif est le plus strict des deux ; les tableaux ci-dessous donnent ce seuil effectif.

### Niveau module (`BUNDLE`)

| Module | Exécution | Minimum lignes | Minimum branches |
|---|---|---:|---:|
| core | `jacoco-check-core` | 88 % | 80 % |
| REST | `jacoco-check-rest` | 91 % | 78 % |
| MCP | `jacoco-check-mcp` | 90 % | 80 % |
| assistant-clients | `jacoco-check-assistant-clients` | 92 % | 84 % |

### Niveau paquet et classe

Le niveau `BUNDLE` laisse une marge de plusieurs centaines de lignes dans le core : une régression concentrée sur un paquet de confinement, sur un importeur de code intelligence ou sur l'un des dix paquets critiques du cœur (persistance, recherche lexicale et sémantique, contexte, CLI, façade, indexation, exclusions, analyse Java) ne le fait pas échouer. De même, une règle `PACKAGE` reste verte quand une seule classe de bornes perd ses tests. Des règles `PACKAGE` et `CLASS` fixent donc un plancher pour ces zones :

| Module | Élément | Cible | Minimum lignes | Minimum branches |
|---|---|---|---:|---:|
| core | `PACKAGE` | `com.nexus.security` | 83 % | 76 % |
| core | `PACKAGE` | `com.nexus.security.redaction` | 97 % | 90 % |
| core | `PACKAGE` | `com.nexus.persistence.sqlite` | 88 % | 81 % |
| core | `PACKAGE` | `com.nexus.search.lucene` | 85 % | 70 % |
| core | `PACKAGE` | `com.nexus.context` | 92 % | 81 % |
| core | `PACKAGE` | `com.nexus.cli` | 84 % | 69 % |
| core | `PACKAGE` | `com.nexus.application` | 90 % | 74 % |
| core | `PACKAGE` | `com.nexus.index.scan` | 90 % | 85 % |
| core | `PACKAGE` | `com.nexus.scan.rules` | 86 % | 80 % |
| core | `PACKAGE` | `com.nexus.index.java` | 95 % | 93 % |
| core | `PACKAGE` | `com.nexus.search.semantic` | 92 % | 85 % |
| core | `PACKAGE` | `com.nexus.search.semantic.lucene` | 88 % | 76 % |
| core | `PACKAGE` | `com.nexus.index.jdt` | 69 % | 56 % |
| core | `PACKAGE` | `com.nexus.index.minos` | 74 % | 60 % |
| core | `PACKAGE` | `com.nexus.index.scip` | 81 % | 61 % |
| REST | `PACKAGE` | `com.nexus.api` | 91 % | 78 % |
| core | `CLASS` | `com.nexus.index.jdt.JdtStdioSession` | 40 % | 16 % |
| core | `CLASS` | `com.nexus.index.minos.MinosPayloadReader` | 60 % | 36 % |
| core | `CLASS` | `com.nexus.search.semantic.SemanticSearchConfiguration` | 84 % | 73 % |
| REST | `CLASS` | `com.nexus.api.NexusApiApplicationService` | 89 % | 81 % |
| REST | `CLASS` | `com.nexus.api.NexusRestTransportPolicy` | 77 % | 49 % |

Le plancher de branches de `JdtStdioSession` (16 %) est une garde contre la régression, pas un objectif de couverture : la classe pilote le processus JDT LS, que la suite par défaut n'exécute pas de bout en bout.

### Règle d'écart

Un plancher est au plus 3 points sous la mesure de référence de sa cible, et jamais au-dessus. La mesure de référence est la plus basse des mesures du reactor complet dans les jobs `Linux reactor Maven build` et `Windows gate` de NEXUS CI, car le même plancher s'applique aux deux builds. Un plancher se fixe à la partie entière de la mesure de référence moins 2 points ; il n'est jamais abaissé sans décision explicite, et un plancher déjà au-dessus de cette valeur reste en place tant qu'il respecte l'écart.

La PR qui améliore durablement la couverture d'une cible remonte son plancher et met à jour la table ci-dessous. Une PR qui fait varier la mesure d'une cible de plus de 3 points sur sa plateforme, ou d'une ligne ou d'une branche quand cette unité dépasse 3 points (`MinosPayloadReader`, `SemanticSearchConfiguration`, branches de `NexusApiApplicationService`), met elle aussi la table à jour. La table est remesurée en entier sur les deux plateformes au commit qu'elle cite.

`scripts/release/coverage_floors.py` vérifie ces règles :

- chaque plancher des `pom.xml` (seuil effectif par module, élément, cible et compteur) a une ligne dans la table, et chaque ligne a un plancher ;
- chaque plancher est au plus 3 points sous la mesure de référence publiée ;
- chaque règle `CLASS` ou `PACKAGE` désigne une classe ou un paquet présent dans le `jacoco.csv` du module, car JaCoCo accepte une inclusion qui ne correspond à rien et laisse la règle vide ;
- la mesure du build courant n'est ni sous le plancher, ni plus loin de la mesure publiée pour sa plateforme que 3 points ou une unité du compteur, la plus grande des deux ;
- les formes de configuration qu'il ne lit pas (inclusion à joker, exclusions, règles au niveau du plugin, exécutions JaCoCo hors de `build/plugins`) le font échouer.

NEXUS CI l'exécute après le build du reactor dans les jobs `Linux reactor Maven build` et `Windows gate`, qui conservent les `jacoco.csv` en artefact (`nexus-ci-evidence-<sha>`, `nexus-windows-coverage-<sha>`) ; `/nx-validate` l'exécute après le build local (plateforme détectée, `--platform` pour la forcer). `bash .claude/scripts/contracts.sh` le lance sans rapports (`--skip-reports`, comparaison des `pom.xml` à la table) et vérifie qu'il rejette ses fixtures négatives (`scripts/release/fixtures/coverage-floors/`).

### Mesure de référence

Mesures **locales et provisoires** du reactor complet (`./mvnw clean install`) au commit `48552bb1` : colonnes Windows relevées sous Windows 10, colonnes Linux dans un conteneur `eclipse-temurin:21-jdk-noble` (JDK 21.0.11) avec un utilisateur non root. Les artefacts `nexus-ci-evidence-<sha>` et `nexus-windows-coverage-<sha>` de NEXUS CI les remplacent après la fusion. Les lignes `com.nexus.security` et `com.nexus.security.redaction` font exception : elles sont mesurées par le même build sur le code de `audit-1227-s5-frontieres-et-contrats-types`, qui sépare ces paquets. La ligne `com.nexus.index.jdt` vient des tests de `core` sur le code de `jdt-ls-decoupage-du-fournisseur`, la ligne `com.nexus.index.scan` est mesurée sur `audit-1227-s6-classement-et-couts-de-requete`, et la ligne `com.nexus.cli` sur `comparer-deux-contextes`. Aucune cellule n'est recopiée d'une autre plate-forme. Le contrôle `coverage_floors.py` de chaque job signale toute cellule éloignée de plus de 3 points de la mesure du build.

| Module | Élément | Cible | Lignes Linux | Branches Linux | Lignes Windows | Branches Windows |
|---|---|---|---:|---:|---:|---:|
| `core` | `BUNDLE` | — | 13 642 / 14 987 (91,03 %) | 6 890 / 8 372 (82,30 %) | 13 631 / 14 987 (90,95 %) | 6 888 / 8 372 (82,27 %) |
| `core` | `PACKAGE` | `com.nexus.security` | 559 / 644 (86,80 %) | 289 / 357 (80,95 %) | 545 / 644 (84,63 %) | 279 / 357 (78,15 %) |
| `core` | `PACKAGE` | `com.nexus.security.redaction` | 2 033 / 2 051 (99,12 %) | 2 565 / 2 784 (92,13 %) | 2 033 / 2 051 (99,12 %) | 2 565 / 2 784 (92,13 %) |
| `core` | `PACKAGE` | `com.nexus.persistence.sqlite` | 1 432 / 1 577 (90,81 %) | 459 / 552 (83,15 %) | 1 432 / 1 577 (90,81 %) | 459 / 552 (83,15 %) |
| `core` | `PACKAGE` | `com.nexus.search.lucene` | 444 / 508 (87,40 %) | 120 / 165 (72,73 %) | 443 / 508 (87,20 %) | 120 / 165 (72,73 %) |
| `core` | `PACKAGE` | `com.nexus.context` | 1 054 / 1 117 (94,36 %) | 283 / 338 (83,73 %) | 1 054 / 1 117 (94,36 %) | 283 / 338 (83,73 %) |
| `core` | `PACKAGE` | `com.nexus.cli` | 471 / 542 (86,90 %) | 166 / 233 (71,24 %) | 471 / 542 (86,90 %) | 166 / 233 (71,24 %) |
| `core` | `PACKAGE` | `com.nexus.application` | 460 / 496 (92,74 %) | 104 / 136 (76,47 %) | 460 / 496 (92,74 %) | 104 / 136 (76,47 %) |
| `core` | `PACKAGE` | `com.nexus.index.scan` | 271 / 283 (95,76 %) | 162 / 182 (89,01 %) | 263 / 283 (92,93 %) | 159 / 182 (87,36 %) |
| `core` | `PACKAGE` | `com.nexus.scan.rules` | 214 / 242 (88,43 %) | 160 / 194 (82,47 %) | 229 / 242 (94,63 %) | 178 / 194 (91,75 %) |
| `core` | `PACKAGE` | `com.nexus.index.java` | 180 / 184 (97,83 %) | 78 / 82 (95,12 %) | 180 / 184 (97,83 %) | 78 / 82 (95,12 %) |
| `core` | `PACKAGE` | `com.nexus.search.semantic` | 563 / 595 (94,62 %) | 297 / 339 (87,61 %) | 563 / 595 (94,62 %) | 297 / 339 (87,61 %) |
| `core` | `PACKAGE` | `com.nexus.search.semantic.lucene` | 286 / 316 (90,51 %) | 93 / 118 (78,81 %) | 286 / 316 (90,51 %) | 93 / 118 (78,81 %) |
| `core` | `PACKAGE` | `com.nexus.index.jdt` | 587 / 825 (71,15 %) | 222 / 377 (58,89 %) | 587 / 825 (71,15 %) | 222 / 377 (58,89 %) |
| `core` | `PACKAGE` | `com.nexus.index.minos` | 247 / 303 (81,52 %) | 131 / 195 (67,18 %) | 233 / 303 (76,90 %) | 121 / 195 (62,05 %) |
| `core` | `PACKAGE` | `com.nexus.index.scip` | 390 / 467 (83,51 %) | 167 / 261 (63,98 %) | 390 / 467 (83,51 %) | 167 / 261 (63,98 %) |
| `core` | `CLASS` | `com.nexus.index.jdt.JdtStdioSession` | 76 / 177 (42,94 %) | 13 / 70 (18,57 %) | 76 / 177 (42,94 %) | 13 / 70 (18,57 %) |
| `core` | `CLASS` | `com.nexus.index.minos.MinosPayloadReader` | 17 / 27 (62,96 %) | 7 / 18 (38,89 %) | 17 / 27 (62,96 %) | 7 / 18 (38,89 %) |
| `core` | `CLASS` | `com.nexus.search.semantic.SemanticSearchConfiguration` | 32 / 37 (86,49 %) | 18 / 24 (75,00 %) | 32 / 37 (86,49 %) | 18 / 24 (75,00 %) |
| `rest-quarkus` | `BUNDLE` | — | 510 / 548 (93,07 %) | 219 / 273 (80,22 %) | 510 / 548 (93,07 %) | 219 / 273 (80,22 %) |
| `rest-quarkus` | `PACKAGE` | `com.nexus.api` | 510 / 548 (93,07 %) | 219 / 273 (80,22 %) | 510 / 548 (93,07 %) | 219 / 273 (80,22 %) |
| `rest-quarkus` | `CLASS` | `com.nexus.api.NexusApiApplicationService` | 72 / 79 (91,14 %) | 5 / 6 (83,33 %) | 72 / 79 (91,14 %) | 5 / 6 (83,33 %) |
| `rest-quarkus` | `CLASS` | `com.nexus.api.NexusRestTransportPolicy` | 49 / 62 (79,03 %) | 28 / 54 (51,85 %) | 49 / 62 (79,03 %) | 28 / 54 (51,85 %) |
| `mcp-java` | `BUNDLE` | — | 334 / 362 (92,27 %) | 93 / 113 (82,30 %) | 334 / 362 (92,27 %) | 93 / 113 (82,30 %) |
| `assistant-clients` | `BUNDLE` | — | 121 / 128 (94,53 %) | 77 / 89 (86,52 %) | 121 / 128 (94,53 %) | 79 / 89 (88,76 %) |

`MinosCodeIndexImporter` est mieux couvert sous Linux : `MinosProjectPathGuardTest` ne s'exécute que sur un système de fichiers à séparateur `/`. Les écarts de `com.nexus.security` viennent des tests propres à chaque système (`WindowsStoragePrincipalsTest`, `SafeFileIOTest`) ; le plancher de ce paquet suit la mesure Windows, la plus basse des deux. Les planchers de `com.nexus.security` et de `com.nexus.security.redaction` sont propres à chacun : la redaction, presque entièrement couverte, ne compense pas les branches de l'autre paquet propres à un système. `com.nexus.scan.rules` est mieux couvert sous Windows, seul système où `JunctionIndexingTest` s'exécute ; `com.nexus.index.scan` l'est mieux sous Linux, où tournent les cas POSIX de `UnreadableEntriesIndexingTest`.

Un `./mvnw -B clean install` échoue si l'un des planchers n'est plus respecté.

## Chemins critiques couverts

### REST

Les `@QuarkusTest` chargent les classes de l'application dans le `QuarkusClassLoader`, que l'agent JaCoCo de Surefire ne crédite pas pour les beans CDI : `NexusApiApplicationService`, exercé par `NexusResourceTest`, n'apparaît alors qu'à 13 lignes sur 95. L'extension `io.quarkus:quarkus-jacoco` (scope test, version gérée par le BOM Quarkus) instrumente ces classes. La configuration conjointe suit la documentation Quarkus « Tests with coverage » :

- l'exécution `jacoco-prepare` du module exclut `*QuarkusClassLoader` et ajoute ses données (`append`) ;
- Surefire fixe `quarkus.jacoco.data-file` sur `target/jacoco.exec`, avec `quarkus.jacoco.reuse-data-file=true` et `quarkus.jacoco.report=false` ;
- le rapport `target/site/jacoco` et les deux `jacoco:check` lisent ce fichier unique.

La règle `CLASS` sur `NexusApiApplicationService` échoue si cette instrumentation disparaît.

La qualification couvre notamment :

- exposition loopback/non-loopback ;
- posture loopback durcie opt-in et ses échecs fermés ;
- robustesse du token distant/local durci ;
- comparaison Bearer ;
- filtre d'authentification sans token, avec token valide et réponse 401 structurée ;
- politiques de racines projet ;
- ressources REST locales et fédérées.

### MCP

Le serveur STDIO réel est instrumenté, pas simulé. La qualification couvre les handlers publics et leurs validations, y compris les contrats de limites NXA2-06 et NXA2-08.

La JVM enfant doit conserver l'agent défini via `nexus.mcp.child.jacoco.argLine`, le dump explicite loopback via `ExecDumpClient` avant fermeture du client MCP, puis le merge de ces données avec celles de Surefire. Supprimer l'un de ces mécanismes provoquerait une chute de couverture et ferait échouer le gate MCP.

### assistant-clients

Les tests couvrent désormais :

- les sorties structurées JSON/TOML ;
- l'échappement des commandes portables : espaces, métacaractères, quotes, backslashes, arguments vides et Unicode ;
- les syntaxes legacy et explicites ;
- les modes `native` et `docker` ;
- les profils Copilot, JetBrains, Claude, Codex et générique ;
- les branches d'erreur pour profil inconnu, arguments incomplets, container vide et commande vide.

Le test Windows réel d'argv reste conditionné à Windows ; les autres tests restent multiplateformes.

## Rapports et diagnostic CI

Les rapports sont générés aux emplacements :

```text
core/target/site/jacoco/jacoco.xml
adapters/rest-quarkus/target/site/jacoco/jacoco.xml
adapters/mcp-java/target/site/jacoco/jacoco.xml
adapters/assistant-clients/target/site/jacoco/jacoco.xml
```

NEXUS CI :

- vérifie que les quatre XML existent et ne sont pas vides ;
- imprime les ratios lignes/branches dans le log Linux ;
- conserve les XML et `index.html` comme artefacts de qualification ;
- le gate Windows exige également la présence des quatre rapports après le reactor complet.

La source d'autorité du PASS reste `jacoco:check` dans le lifecycle Maven ; l'impression CI sert au diagnostic et au suivi de tendance.

## OpenSpec coverage-gates

Spec : [`openspec/specs/coverage-gates/spec.md`](../../openspec/specs/coverage-gates/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit les planchers JaCoCo bloquants par classe et par paquet critique, la preuve qu'une règle de classe mord et la remesure qui les fonde. Les règles et les mesures sont dans les tableaux de la section « Seuils bloquants » ; la vue montre leur enchaînement.

### Comportement existant vérifié

- **[Existant vérifié]** L'exécution `jacoco-check-core` de `core/pom.xml` porte une règle `PACKAGE` lignes et branches pour les dix paquets critiques (`com.nexus.persistence.sqlite`, `com.nexus.search.lucene`, `com.nexus.context`, `com.nexus.cli`, `com.nexus.application`, `com.nexus.index.scan`, `com.nexus.scan.rules`, `com.nexus.index.java`, `com.nexus.search.semantic`, `com.nexus.search.semantic.lucene`) et pour `com.nexus.security`, `com.nexus.security.redaction`, `com.nexus.index.jdt`, `com.nexus.index.minos` et `com.nexus.index.scip` (un paquet exact par règle, sans joker, que `coverage_floors.py` refuse), et une règle `CLASS` lignes et branches pour `JdtStdioSession`, `MinosPayloadReader` et `SemanticSearchConfiguration` ; l'exécution `jacoco-check-rest` de `adapters/rest-quarkus/pom.xml` en porte une pour `NexusApiApplicationService` et une pour `NexusRestTransportPolicy`. Seuils : section « Niveau paquet et classe » ; mesures : section « Mesure de référence ».
- **[Existant vérifié]** Une règle `CLASS` non respectée fait échouer `jacoco:check` avec un message qui nomme la classe. `scripts/release/prove-class-floor-regression.sh` le rejoue : il construit le module REST avec `./mvnw -B -ntp -pl adapters/rest-quarkus -am clean verify "-Dtest=!NexusRestExposureGuardTest#rejectsReverseProxyHttps*"`, c'est-à-dire sans les trois tests `rejectsReverseProxyHttps*`, et réussit seulement si le build échoue en nommant la classe. Exécution locale Windows au commit `fa0913ef` : « Rule violated for class com.nexus.api.NexusRestTransportPolicy: lines covered ratio is 0.75, but expected minimum is 0.77 » et « branches covered ratio is 0.48, but expected minimum is 0.49 », alors que `com.nexus.api` reste au-dessus de son plancher de paquet. Le job `class-floor-proof` de `.github/workflows/test-order-and-floor-proof.yml` l'exécute chaque lundi, à la demande et sur toute PR qui touche le workflow, le script, `pom.xml` ou `adapters/rest-quarkus/pom.xml` ([ci-and-supply-chain.md](ci-and-supply-chain.md#ordre-aléatoire-et-preuve-de-règle-de-classe)).
- **[Existant vérifié]** Preuve négative du script : dans une copie de travail où la règle `CLASS` de `NexusRestTransportPolicy` est retirée de `adapters/rest-quarkus/pom.xml`, le build réussit et le script échoue avec « Régression attendue non détectée » (sortie de code 1) ; voir la section « Preuves » de `openspec/changes/audit-1116-s2-couverture-et-erreurs-tracees/tasks.md`.
- **[Existant vérifié]** Une règle `PACKAGE` mord de la même façon : `./mvnw -B -ntp -pl core clean verify '-Dtest=!com/nexus/persistence/sqlite/**'` (923 tests, sans ceux du paquet) laisse le `BUNDLE` du core vert et échoue sur `jacoco-check-core` avec « Rule violated for package com.nexus.persistence.sqlite: lines covered ratio is 0.78, but expected minimum is 0.87 » et « branches covered ratio is 0.66, but expected minimum is 0.78 » (Windows, `fa0913ef`). Sans les tests de `com.nexus.index.scan` (3 198 tests, Windows, sur la base de `48552bb1`), seul ce paquet échoue : 0.83 pour 0.89 en lignes, 0.66 pour 0.77 en branches.
- **[Existant vérifié]** `scripts/release/coverage_floors.py` refuse une règle `CLASS` ou `PACKAGE` dont l'inclusion ne correspond à aucune classe ni aucun paquet du `jacoco.csv` du module, en nommant la règle : la fixture `scripts/release/fixtures/coverage-floors/rule-typo` (inclusion `com.nexus.api.NexusRestTransportPolicyTypo`) est rejetée par `scripts/release/test-operational-doc-contracts.sh`, et NEXUS CI exécute le contrôle sur les rapports des builds Linux et Windows.
- **[Existant vérifié]** Le même script vérifie l'écart de chaque plancher à la mesure de référence publiée et la présence d'une ligne de mesure pour chaque plancher (section « Règle d'écart ») ; ses fixtures `floor-too-low` et `floor-without-measure` sont rejetées par le même contrat.
- **[Existant vérifié]** Le module REST ajoute ses données d'exécution à `target/jacoco.exec` (`append`) : un `verify` sans `clean` relit les données d'une exécution précédente et peut masquer la perte d'un test. La mesure et la preuve d'une règle se font après `clean`.

### Vues (coverage-gates)

Vue Activité (organigramme) — Qu'est-ce qui fait échouer un build sur la couverture, et à quel moment ? (existant)

```mermaid
flowchart TD
    A["./mvnw clean install"] --> B{"jacoco:check : BUNDLE, PACKAGE et CLASS au-dessus du plancher ?"}
    B -- non --> F1(["Build en échec : la règle nomme le module, le paquet ou la classe"])
    B -- oui --> C["coverage_floors.py lit pom.xml, jacoco.csv et la table de référence"]
    C --> D{"chaque règle CLASS ou PACKAGE désigne une cible compilée ?"}
    D -- non --> F2(["Contrôle en échec : règle nommée"])
    D -- oui --> E{"plancher publié, et au plus 3 points sous la référence ?"}
    E -- non --> F3(["Contrôle en échec : cible, plancher et mesure"])
    E -- oui --> G{"mesure du build proche de la mesure publiée ?"}
    G -- non --> F4(["Contrôle en échec : table à remesurer"])
    G -- oui --> OK(["Couverture acceptée"])
    P["Job planifié class-floor-proof : trois tests exclus"] --> Q{"le build échoue en nommant NexusRestTransportPolicy ?"}
    Q -- oui --> OK2(["Job vert : la règle mord"])
    Q -- non --> F5(["Job en échec : règle inopérante"])
```

Vue Activité (organigramme) — Comment fixe-t-on le plancher d'un paquet sans l'abaisser ? (existant)

```mermaid
flowchart TD
    G["mesures Linux et Windows au même commit"] --> H["valeur = partie entière de la plus basse, moins 2 points"]
    H --> I{"plancher en place plus haut, et à 3 points au plus ?"}
    I -- oui --> J["garder le plancher"]
    I -- non --> K["poser la valeur : elle est plus haute, ou la règle est nouvelle"]
    J --> L["publier les deux mesures et leur commit"]
    K --> L
```

Dans la première vue, le script cumule ses erreurs : l'ordre des losanges aide à la lecture, il n'interrompt pas les contrôles suivants. La preuve planifiée est un parcours séparé, hors des checks obligatoires.

Exigences : `coverage-gates › Les classes de bornes ont un plancher de couverture par classe`, `coverage-gates › Les paquets critiques du core ont un plancher par paquet`, `coverage-gates › Un plancher de couverture suit la mesure de référence`, `coverage-gates › La page de couverture publie la mesure de référence des planchers`, `coverage-gates › La preuve qu'une règle de classe fait échouer le build est rejouée automatiquement`.

### Écarts et limites

- **[Limite]** Le job `class-floor-proof` n'est pas un check obligatoire de `main` et ne démarre sur une PR que si elle touche l'un de ses chemins surveillés ; hors de ces cas il ne tourne que le lundi ou à la demande. Une règle `PACKAGE` n'a pas de preuve rejouée : les deux preuves ci-dessus sont des exécutions locales uniques.
- **[Limite]** La table « Mesure de référence » porte des mesures locales au commit `48552bb1`, à remplacer par celles de NEXUS CI. Les planchers suivent la règle d'écart sur la plus basse des deux mesures.
- **[Limite]** Un plancher commun aux deux builds suit la plus basse des deux mesures. Il laisse une marge de plus de 3 points sous Linux à `com.nexus.index.minos`, `com.nexus.index.scan` et `com.nexus.security` (lignes et branches) et au `BUNDLE` du core (lignes) ; sous Windows à `com.nexus.scan.rules` (lignes et branches) et au `BUNDLE` d'`assistant-clients` (branches). Seul le contrôle de la mesure du build contre la colonne de sa plateforme borne ces marges.

## OpenSpec adapter-contract-tests

Spec : [`openspec/specs/adapter-contract-tests/spec.md`](../../openspec/specs/adapter-contract-tests/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit la granularité des tests de contrat REST et MCP, les tests de bout en bout dont dépendent aussi les gates de couverture ci-dessus. Deux tableaux donnent les correspondances endpoint → test et outil → test ; la vue montre le rejeu d'un ordre aléatoire.

### Comportement existant vérifié

- **[Existant vérifié]** `NexusResourceTest` est un `@QuarkusTest` à cycle de vie `PER_CLASS` (`adapters/rest-quarkus/src/test/java/com/nexus/api/NexusResourceTest.java:39-41`). Sa Javadoc annonce « un test par endpoint public et par endpoint Quarkus attendu » (`:32-38`).
- **[Existant vérifié]** L'adaptateur REST publie 12 endpoints applicatifs : 1 dans `ContextComparisonResource` (tests dans `ContextComparisonResourceTest`), 9 dans `NexusResource` (`adapters/rest-quarkus/src/main/java/com/nexus/api/NexusResource.java:28-103`) et 2 dans `FederatedResource` (`adapters/rest-quarkus/src/main/java/com/nexus/api/FederatedResource.java:22-62`). Correspondance avec `NexusResourceTest` :

| Endpoint | Test dans `NexusResourceTest` |
|---|---|
| `GET /api/v1/projects` | `listProjectsIncludesTheFixtureWithoutRootPaths` |
| `POST /api/v1/projects` | `createProjectReturnsANotIndexedProjectWithoutRootPath` |
| `GET /api/v1/projects/{projectId}` | **aucun** (voir Écarts) |
| `POST /api/v1/projects/{projectId}/index` | `indexMarksAFreshProjectReadyAndReportsStatistics` (et le `@BeforeEach` de la fixture) |
| `GET /api/v1/projects/{projectId}/index` | `inspectIndexReturnsTheFixtureStatistics` |
| `POST …/search` | `searchReturnsExplainedResultsWithPublicPaths`, `searchRejectsBlankAndOversizedQueries` |
| `POST …/explain/search` | `explainSearchForcesExplanation` |
| `POST …/context` | `contextRespectsTheBudgetAndRedactsSecrets`, `contextRejectsConstraintsAndOversizedQueries` |
| `POST …/explain/context` | `explainContextForcesExplanation` |
| `POST /api/v1/federated/search` | `federatedSearchAcceptsTheMaximumLimitAndRejectsMaximumPlusOne` |
| `POST /api/v1/federated/context` | `federatedContextRespectsTheBudgetAndRejectsMaximumPlusOne` |
| `/q/health/ready` | `readinessIsNotPublishedOnTheApplicationListener` (attend `404`) |
| `/q/metrics` | `metricsAreNotPublishedOnTheApplicationListener` (attend `404`) |

- **[Existant vérifié]** Health et métriques ne sont plus servis par le listener applicatif : `quarkus.management.enabled=true`, hôte `127.0.0.1`, port `9000` (`adapters/rest-quarkus/src/main/resources/application.properties:11-13`). Leur exposition effective (`200`) est vérifiée dans une autre classe, `ManagementEndpointIsolationTest#exposesHealthAndMetricsOnlyOnTheDedicatedManagementListener` (`adapters/rest-quarkus/src/test/java/com/nexus/api/ManagementEndpointIsolationTest.java:24-25`).
- **[Existant vérifié]** `NexusMcpServerIntegrationTest` lance un vrai serveur STDIO et a une méthode `@Test` au moins par outil. Le serveur enregistre 13 outils (`NexusMcpTools#specifications`). Chaque outil a au moins un test propre :

| Outil MCP | Test dans `NexusMcpServerIntegrationTest` |
|---|---|
| `list_projects` | `listProjectsReturnsTheRegisteredProjectWithoutRootPath` |
| `index_project` | `indexProjectRefreshesAStaleIndex` (erreurs dans `NexusMcpIndexToolsTest`) |
| `inspect_index` | `inspectIndexReturnsTheIndexedCounts` (erreurs dans `NexusMcpIndexToolsTest`) |
| `check_index_freshness` | `checkIndexFreshnessReportsAnUpToDateIndex` (erreurs dans `NexusMcpIndexToolsTest`) |
| `search_code` | `searchCodeReturnsTheDirectSearchResultWithAPublicPath`, `searchCodeRejectsAnOversizedUtf8Query`, `searchCodeRejectsSensitiveSelectorsAndUnexpectedArgumentsWithoutEchoingThem` |
| `build_context` | `buildContextRedactsSecretsAndMatchesTheDirectContextBudget` |
| `explain_context` | `explainContextReturnsAnExplainedContext` (et `explainToolsDoNotLeakPathsWhenIndexedFilesHaveDisappeared`) |
| `find_symbol` | `findSymbolReturnsTheIndexedSymbol` |
| `find_usages` | `findUsagesReturnsARelationArray` |
| `search_across_projects` | `searchAcrossProjectsDeduplicatesTheScope`, `searchAcrossProjectsRejectsTooManyDistinctProjects` |
| `build_context_across_projects` | `buildContextAcrossProjectsCoversTheRequestedProject` |
| `explain_context_across_projects` | `explainContextAcrossProjectsReturnsAnExplainedContext` (et le test de disparition de fichiers) |
| `compare_contexts` | `compareContextsAcceptsTheOutputsOfTheServerAndRefusesASearchOutput`, `compareContextsDeclaresThatItsTextsAreDataAndItsBound` |

  `listsExactlyTheExpectedTools` compare l'ensemble des outils exposés à `EXPECTED_TOOLS` (13 noms) : un outil ajouté sans mise à jour de ce test le fait échouer, mais il n'impose pas de méthode `@Test` dédiée au nouvel outil.
- **[Existant vérifié]** Non-fuite REST : la plupart des tests appellent `assertNoLeak` sur les corps lus (`NexusResourceTest.java:460-469`). Elle vérifie l'absence du répertoire de fixture (formes `\`, `\\` et `/`), de `synthetic-unquoted-secret-123456` et de six marqueurs de modèle interne (`com.nexus.`, `ProjectDescriptor`, `RankedCandidate`, `IndexingReport`, `FederatedSearchHit`, `CodeSymbol`).
- **[Existant vérifié]** Non-fuite MCP : `assertNoLeak` (méthode privée de `NexusMcpServerIntegrationTest`) inspecte la charge sérialisée et le texte décodé, avec la racine du projet, la home NEXUS, le répertoire de classe, les noms `Alice Smith` et `Build Secret`, le secret de fixture et cinq marqueurs de modèle interne (`com.nexus.`, `ProjectDescriptor`, `RankedCandidate`, `ContextBundle`, `FederatedSearchHit`). Les tests d'outils l'appellent ; `listsExactlyTheExpectedTools` ne lit aucune réponse d'outil et ne l'appelle pas.
- **[Existant vérifié]** Indépendance d'ordre : ni `@Order` ni `@TestMethodOrder` dans `adapters/*/src/test`, et aucune option d'ordre (`runOrder`, `junit.jupiter.testmethod.order`) dans les `pom.xml`, `.java` ou `.properties` du dépôt (recherche par Grep). Par construction, REST crée la fixture paresseusement dans un `@BeforeEach` car un `@BeforeAll` précède la fixation du port RestAssured (`NexusResourceTest.java:58-76`), et les tests qui mutent l'état créent leur propre projet (`indexMarksAFreshProjectReadyAndReportsStatistics`). MCP prépare serveur et projet dans un `@BeforeAll` ; les tests mutants (`explainToolsDoNotLeakPathsWhenIndexedFilesHaveDisappeared`, `indexProjectRefreshesAStaleIndex`) démarrent leur propre home et leur propre serveur (Javadoc de classe, `NexusMcpServerIntegrationTest.java:42-49`).

### Vues (adapter-contract-tests)

La correspondance endpoint → test et outil → test est donnée par les deux tableaux ci-dessus. Exigences : `adapter-contract-tests › Un test par endpoint REST`, `adapter-contract-tests › Un test par outil MCP`.

Vue Séquence (UML) — Comment un échec dû à l'ordre des tests est-il rejoué à l'identique ? (existant)

```mermaid
sequenceDiagram
    actor M as Mainteneur
    participant J as Job random-order
    participant S as Surefire
    participant U as JUnit
    participant T as Tests MCP et REST
    alt Lundi, ou lancement manuel sans graine
        J->>J: graine = identifiant du run
    else Lancement manuel avec graine
        M->>J: seed
    end
    alt Graine refusée : autre chose que 1 à 18 chiffres
        J-->>M: job en échec avant tout test
    else Graine acceptée
        J->>J: publie la graine et la commande de rejeu
        J->>S: verify avec runOrder=alphabetical
        S->>U: liste des classes dans un ordre fixe
        U->>U: mélange classes et méthodes avec la graine
        U->>T: exécute
        alt Tous les tests passent
            T-->>J: succès
            J-->>M: job vert
        else Un test dépend de l'ordre
            T-->>J: échec
            J-->>M: job en échec, graine dans le journal
            M->>J: relance avec la même graine
            Note over J,T: même suite de classes et de méthodes
        end
    end
```

L'ordre alphabétique imposé à Surefire fixe la liste que JUnit mélange. Sans lui, la même graine donnerait un ordre différent selon le système de fichiers du runner.

Exigences : `adapter-contract-tests › Les tests de contrat ne dépendent pas de leur ordre`, `adapter-contract-tests › Un job planifié exécute les tests REST et MCP en ordre aléatoire`, `adapter-contract-tests › Un test REST ne laisse aucun état de processus et ne dépend d'aucun état laissé`, `adapter-contract-tests › L'ordre aléatoire rejoué à graine égale est identique d'un runner à l'autre`.

### Écarts et limites

- **[Écart]** `GET /api/v1/projects/{projectId}` (`NexusResource#getProject`, `NexusResource.java:57-58`) n'a pas de test dans `NexusResourceTest`, alors que l'exigence demande « une méthode `@Test` distincte pour chaque endpoint REST public ». Il est exercé ailleurs, dans `NexusRestOutputParityTest#indexAndProjectMatchThePublicContract` (`adapters/rest-quarkus/src/test/java/com/nexus/api/NexusRestOutputParityTest.java:154-164`), classe qui n'est pas celle visée. La tâche archivée 2.1 ne listait pas cet endpoint.
- **[Écart]** Pour `/q/health/ready` et `/q/metrics`, l'exigence parle d'endpoints « exposés » ; `NexusResourceTest` vérifie au contraire qu'ils ne sont **pas** publiés sur le listener applicatif (`404`). La preuve d'exposition sur le listener de management vit dans `ManagementEndpointIsolationTest`, hors de `NexusResourceTest`. Le texte de l'exigence n'a pas été modifié.
- **[Écart]** « Seul le test de cet endpoint échoue » : `POST …/search` et `POST …/context` sont chacun visés par deux méthodes (nominal et rejets) ; une régression de contrat sur l'un de ces endpoints peut donc faire échouer deux tests.
- **[Écart]** « Ni chemin absolu de la machine » : les assertions ne cherchent que les chemins de la fixture (répertoire de classe, racine projet, home NEXUS), pas un chemin absolu quelconque ; la liste des marqueurs de modèle interne est fermée (six en REST, cinq en MCP, listes différentes).
- **[Existant vérifié]** Le job `random-order` de `.github/workflows/test-order-and-floor-proof.yml` exécute les tests de `adapters/mcp-java` et de `adapters/rest-quarkus` avec `ClassOrderer$Random`, `MethodOrderer$Random`, `-Dsurefire.runOrder=alphabetical` et une graine publiée (input `seed`, sinon l'identifiant du run) : [ci-and-supply-chain.md](ci-and-supply-chain.md#ordre-aléatoire-et-preuve-de-règle-de-classe). Preuves locales du change `rest-suite-independante-de-l-ordre` (Windows) : voir son `tasks.md` archivé, [openspec/changes/archive/2026-12-19-rest-suite-independante-de-l-ordre/tasks.md](../../openspec/changes/archive/2026-12-19-rest-suite-independante-de-l-ordre/tasks.md) (graines essayées, suites de classes à graine égale).
- **[Existant vérifié]** La suite REST dépendait de l'ordre (état global partagé entre tests). Deux causes, corrigées à la source sans désactiver de test ni abaisser d'assertion : (1) l'assistant `rememberAndSet` de `NexusRestExposureGuardTest` restaurait, pour une propriété absente à l'origine, la valeur qu'il venait de poser (`Map.putIfAbsent` écrase une valeur `null`) : jeton, `nexus.rest.trust-local=false` ou `nexus.requireStrictPathIo=true` fuyaient vers les classes suivantes ; (2) `DriverManager` est global au processus et un test qui construit le core avant le démarrage de Quarkus y enregistre le pilote SQLite du chargeur applicatif, que le `QuarkusClassLoader` ne résout plus (`No suitable driver`) : `adapters/rest-quarkus/src/test/resources/application.properties` charge `org.xerial:sqlite-jdbc` côté parent (`quarkus.class-loading.parent-first-artifacts`). Le module REST est donc rejoué par le job `random-order`. Les exigences « les tests REST et MCP » et « ne dépendent pas de leur ordre » de `adapter-contract-tests` sont tenues localement ; deux `workflow_dispatch` à graine égale (runs 50407595266 et 50407611417 sur la branche du change) donnent le même ordre de classes ; le déclenchement planifié du lundi reste à observer.
- **[Limite]** Le job `random-order` ne tourne que le lundi et à la demande, jamais sur PR : une dépendance d'ordre introduite entre deux lundis n'est détectée qu'au lundi suivant.
- **[Limite]** Le rapport Surefire du HEAD courant n'a pas été relu (aucune exécution Maven pour cette documentation) ; les méthodes de chaque classe sont lues dans les sources.

### Propositions et questions ouvertes

- **[Proposition]** Ajouter dans `NexusResourceTest` un test dédié à `GET /api/v1/projects/{projectId}` (avec `assertNoLeak`), ou préciser dans l'exigence que la couverture de cet endpoint peut résider dans `NexusRestOutputParityTest`.
- **[Question]** L'exigence « un test par endpoint Quarkus exposé » doit-elle être reformulée pour distinguer le `404` du listener applicatif de l'exposition sur l'interface de management (port `9000`) ?
- **[Proposition]** Un test de complétude qui dérive les endpoints JAX-RS (ou les outils MCP) par réflexion et exige un `@Test` référencé pour chacun, au lieu de la seule égalité d'ensemble de `listsExactlyTheExpectedTools`.
