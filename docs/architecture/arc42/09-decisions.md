# Section 9 — Décisions d'architecture

Le [registre des ADR](../adr/README.md) contient les décisions proposées ou en vigueur. Cette section en donne
l'index et les regroupe par thème. Les décisions remplacées, rejetées ou reclassées sont dans
l'[historique du projet](../../project/history/adr/README.md).

> **Règle** (GEN-0095) : le sens d'un ADR accepté ne change pas et un ADR n'est jamais supprimé.
> Une décision modifiée donne un nouvel ADR, qui remplace l'ancien.

## Index des ADR

| ADR | Titre | Statut | Date |
|---|---|---|---|
| [GEN-0002](../adr/GEN-0002-compiler-le-coeur-en-java-21.md) | Compiler le cœur avec Java 21 comme niveau minimal | Acceptée | 2026-07-19 |
| [ARCH-0005](../adr/ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md) | Adopter un fonctionnement local-first et des intégrations externes opt-in | Acceptée | 2026-07-19 |
| [BE-0008](../adr/BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.md) | Utiliser JavaParser comme analyseur Java embarqué du MVP | Acceptée | 2026-07-19 |
| [DATA-0018](../adr/DATA-0018-utiliser-des-uuid-pour-les-identites-metier-et-des-ids-locaux-pour-la-persistance.md) | Utiliser des UUID pour les identités métier et des identifiants locaux pour la persistance | Acceptée | 2026-07-19 |
| [DATA-0020](../adr/DATA-0020-versionner-le-schema-sqlite-avec-des-migrations-sql-embarquees.md) | Versionner le schéma SQLite avec des migrations SQL embarquées | Acceptée | 2026-07-19 |
| [DATA-0023](../adr/DATA-0023-utiliser-sha-256-pour-detecter-les-changements-de-fichiers.md) | Utiliser SHA-256 pour détecter les changements de fichiers | Acceptée | 2026-07-19 |
| [GEN-0031](../adr/GEN-0031-packager-la-cli-dans-un-jar-autonome.md) | Packager la CLI dans un JAR autonome | Acceptée | 2026-07-19 |
| [SEC-0033](../adr/SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md) | Séparer les instructions contextuelles de la configuration opérationnelle des agents | Acceptée | 2026-07-19 |
| [BE-0038](../adr/BE-0038-indexer-les-langages-additionnels-lexicalement-et-enrichir-la-structure-via-providers.md) | Indexer les langages additionnels lexicalement et enrichir la structure via des providers | Acceptée | 2026-07-20 |
| [DATA-0049](../adr/DATA-0049-identite-repository-par-composants-et-diagnostics-publics.md) | Identité repository par composants et diagnostics publics | Acceptée | 2026-09-09 |
| [SEC-0068](../adr/SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md) | Publier les releases depuis un environnement protégé, avec des assets attestés et des tags de pré-version | Proposée | 2026-11-07 |
| [BE-0070](../adr/BE-0070-integrer-le-contexte-git-local-borne-mis-en-cache-et-confine.md) | Intégrer le contexte Git local, borné, mis en cache en mémoire et confiné au dépôt du projet | Acceptée | 2026-11-08 |
| [BE-0071](../adr/BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md) | Rechercher les candidats dans Lucene, SQLite et le graphe d'imports, puis les classer par un score composé explicable | Acceptée | 2026-11-08 |
| [BE-0072](../adr/BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md) | Construire le ContextBundle sous budget de tokens : estimateur local, fragments symboliques, sélection gloutonne déterministe | Acceptée | 2026-11-08 |
| [DATA-0073](../adr/DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md) | Tenir SQLite pour source de vérité locale et Lucene pour index de recherche dérivé et reconstructible | Acceptée | 2026-11-08 |
| [DATA-0074](../adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md) | Garantir le cycle de vie et la cohérence des index dérivés : verrous par projet, writers par opération, readers en cache, publication atomique | Acceptée | 2026-11-08 |
| [ARCH-0075](../adr/ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md) | Exposer le cœur par des adaptateurs minces isolés : REST Quarkus, MCP STDIO sur le SDK Java officiel, clients assistants | Acceptée | 2026-11-08 |
| [ARCH-0076](../adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) | Garder un cœur Java sans framework, aux packages acycliques vérifiés par un test d'architecture, et n'extraire un module Maven que sur besoin réel | Acceptée | 2026-11-08 |
| [ARCH-0077](../adr/ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md) | Positionner NEXUS comme moteur de contexte indépendant des modèles, des clients et des orchestrateurs | Acceptée | 2026-11-08 |
| [ARCH-0078](../adr/ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.md) | Découvrir et normaliser les sources de contexte natives des projets derrière des providers | Acceptée | 2026-11-08 |
| [BE-0079](../adr/BE-0079-charger-les-agent-skills-par-divulgation-progressive.md) | Charger les Agent Skills par divulgation progressive, avec AI Skills Registry en snapshot local optionnel | Acceptée | 2026-11-08 |
| [ARCH-0080](../adr/ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md) | Enrichir l'intelligence de code par des providers et importers optionnels : SCIP, JDT Language Server, MINOS | Acceptée | 2026-11-08 |
| [BE-0081](../adr/BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md) | Fédérer la recherche locale par projet, avec provenance conservée et une échéance globale sans parallélisme | Acceptée | 2026-11-08 |
| [SEC-0082](../adr/SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md) | Borner le support aux filesystems locaux qualifiés et distinguer traversée stricte et compatibilité | Acceptée | 2026-11-08 |
| [BE-0083](../adr/BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md) | Appliquer des règles d'exclusion du scan de type gitignore, avec des exclusions intégrées | Acceptée | 2026-11-08 |
| [ARCH-0085](../adr/ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md) | Stabiliser le contrat de sortie publique dans la projection du cœur : CLI humaine ou JSON, codes de sortie, parité REST et MCP | Acceptée | 2026-11-08 |
| [ARCH-0086](../adr/ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md) | Résoudre la configuration NEXUS, dont NEXUS_HOME, dans la composition root et l'injecter | Acceptée | 2026-11-08 |
| [BE-0087](../adr/BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md) | Projeter le voisinage du graphe d'imports à la demande depuis SQLite, borné, sans matérialisation ni cache | Acceptée | 2026-12-25 |
| [DATA-0088](../adr/DATA-0088-conserver-le-journal-rollback-sqlite.md) | Conserver le journal rollback SQLite et ne réévaluer WAL que sur mesure répétée | Proposée | 2026-11-09 |
| [GEN-0089](../adr/GEN-0089-integrer-et-publier-depuis-la-seule-branche-main.md) | Intégrer et publier depuis la seule branche main | Acceptée | 2026-11-12 |
| [BE-0090](../adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) | Garder la recherche sémantique optionnelle et la qualifier en deux corpus, hors du chemin de release | Acceptée | 2026-11-12 |
| [BE-0091](../adr/BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) | Borner le corpus full de la qualification sémantique réelle : le dépôt sans documents datés ni tests, ajusté avant la borne de temps | Acceptée | 2026-12-17 |
| [ARCH-0092](../adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md) | Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée | Acceptée | 2026-12-17 |
| [ARCH-0093](../adr/ARCH-0093-journaliser-les-erreurs-internes-avec-identifiant-et-regler-le-niveau-par-nexus-log-level.md) | Journaliser les erreurs internes avec un identifiant de corrélation et régler le niveau de journal par NEXUS_LOG_LEVEL | Acceptée | 2026-12-17 |
| [SEC-0094](../adr/SEC-0094-marquer-le-contenu-de-contexte-issu-du-depot-comme-non-fiable.md) | Marquer le contenu de contexte issu du dépôt indexé comme non fiable, sans le filtrer | Acceptée | 2026-12-18 |
| [GEN-0095](../adr/GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.md) | Tenir le registre d'ADR au format Archgate, avec trois gabarits et l'archive dans l'historique du projet | Acceptée | 2026-12-22 |
| [BE-0097](../adr/BE-0097-qualifier-la-recherche-semantique-reelle-sur-un-corpus-de-volume-fixe.md) | Qualifier la recherche sémantique réelle sur sept langages et un segment par fichier | Acceptée | 2026-12-25 |
| [BE-0098](../adr/BE-0098-etendre-le-graphe-de-classement-aux-relations-structurelles-resolues.md) | Étendre le graphe de classement aux relations d'héritage, d'implémentation et d'appel résolues | Acceptée | 2026-12-25 |

## Regroupements thématiques

### Fondations

ARCH-0077, GEN-0002, ARCH-0005, ARCH-0076, ARCH-0092, ARCH-0086 — positionnement, Java 21, local-first et
opt-in, cœur sans framework aux packages acycliques, configuration résolue par la composition root.

### Persistance et indexation

DATA-0073, DATA-0074, DATA-0088, DATA-0018, DATA-0020, DATA-0023, DATA-0049, BE-0083 — SQLite canonique
et Lucene dérivé, cycle de vie et cohérence des index dérivés, journal rollback SQLite, identités,
migrations, SHA-256, identité repository, règles d'exclusion du scan.

### Recherche, ranking et contexte

BE-0071, BE-0087, BE-0098, BE-0072, BE-0090, BE-0091, BE-0097 — recherche de candidats et score composé, voisinage du
graphe projeté à la demande et étendu aux relations structurelles, ContextBundle sous budget, recherche sémantique optionnelle et sa
qualification.

### Sources contextuelles

ARCH-0078, SEC-0033, SEC-0094, BE-0079, BE-0070 — sources natives normalisées, séparation des instructions
et de la configuration opérationnelle, marquage non fiable du contenu issu du dépôt, Agent Skills,
contexte Git local.

### Intelligence de code

BE-0008, BE-0038, ARCH-0080 — JavaParser, langages additionnels, providers et importers optionnels
(SCIP, JDT LS, MINOS).

### Surfaces d'exposition et fédération

ARCH-0075, ARCH-0085, ARCH-0093, BE-0081 — adaptateurs REST, MCP et clients assistants, contrat de sortie
publique, journalisation des erreurs internes, fédération locale bornée.

### Confinement et chaîne de release

SEC-0082, GEN-0031, SEC-0068 — filesystems supportés et traversée, JAR autonome, publication depuis
l'environnement protégé `release`.

### Gouvernance

GEN-0095 — registre des ADR au format Archgate, trois gabarits, archive dans l'historique du projet.
GEN-0089 — intégration et release depuis la seule branche `main`.
