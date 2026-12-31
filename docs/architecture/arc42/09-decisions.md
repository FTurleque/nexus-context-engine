# Section 9 — Décisions d'architecture

Le [registre des ADR](../adr/README.md) contient les décisions proposées ou en vigueur. Son index donne
le titre, la date et le statut de chacune ; cette section les regroupe par thème. Les décisions remplacées, rejetées ou reclassées sont dans
l'[historique du projet](../../project/history/adr/README.md).

> **Règle** (GEN-0095) : le sens d'un ADR accepté ne change pas et un ADR n'est jamais supprimé.
> Une décision modifiée donne un nouvel ADR, qui remplace l'ancien.

## Décisions par thème

### Fondations

[ARCH-0077](../adr/ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md), [GEN-0002](../adr/GEN-0002-compiler-le-coeur-en-java-21.md), [ARCH-0005](../adr/ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md), [ARCH-0076](../adr/ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md), [ARCH-0092](../adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md), [ARCH-0086](../adr/ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md) — positionnement, Java 21, local-first et
opt-in, cœur sans framework aux packages acycliques, configuration résolue par la composition root.

### Persistance et indexation

[DATA-0073](../adr/DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md), [DATA-0074](../adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md), [DATA-0088](../adr/DATA-0088-conserver-le-journal-rollback-sqlite.md), [DATA-0100](../adr/DATA-0100-identifier-le-modele-d-embeddings-par-son-empreinte.md), [DATA-0018](../adr/DATA-0018-utiliser-des-uuid-pour-les-identites-metier-et-des-ids-locaux-pour-la-persistance.md), [DATA-0020](../adr/DATA-0020-versionner-le-schema-sqlite-avec-des-migrations-sql-embarquees.md), [DATA-0023](../adr/DATA-0023-utiliser-sha-256-pour-detecter-les-changements-de-fichiers.md), [DATA-0049](../adr/DATA-0049-identite-repository-par-composants-et-diagnostics-publics.md), [BE-0083](../adr/BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md) — SQLite canonique
et Lucene dérivé, cycle de vie et cohérence des index dérivés, journal rollback SQLite, identités,
migrations, SHA-256, identité repository, règles d'exclusion du scan.

### Recherche, ranking et contexte

[BE-0071](../adr/BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md), [BE-0087](../adr/BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md), [BE-0098](../adr/BE-0098-etendre-le-graphe-de-classement-aux-relations-structurelles-resolues.md), [BE-0101](../adr/BE-0101-ponderer-a-la-moitie-le-score-des-fichiers-de-test.md), [BE-0072](../adr/BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md), [BE-0090](../adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md), [BE-0091](../adr/BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md), [BE-0097](../adr/BE-0097-qualifier-la-recherche-semantique-reelle-sur-un-corpus-de-volume-fixe.md), [BE-0099](../adr/BE-0099-exclure-les-sources-de-controle-du-corpus-full.md), [BE-0102](../adr/BE-0102-exclure-les-specs-de-reference-du-corpus-full.md) (proposée) — recherche de candidats et score composé, voisinage du
graphe projeté à la demande et étendu aux relations structurelles, ContextBundle sous budget, recherche sémantique optionnelle et sa
qualification.

### Sources contextuelles

[ARCH-0078](../adr/ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.md), [SEC-0033](../adr/SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md), [SEC-0094](../adr/SEC-0094-marquer-le-contenu-de-contexte-issu-du-depot-comme-non-fiable.md), [BE-0079](../adr/BE-0079-charger-les-agent-skills-par-divulgation-progressive.md), [BE-0070](../adr/BE-0070-integrer-le-contexte-git-local-borne-mis-en-cache-et-confine.md) — sources natives normalisées, séparation des instructions
et de la configuration opérationnelle, marquage non fiable du contenu issu du dépôt, Agent Skills,
contexte Git local.

### Intelligence de code

[BE-0008](../adr/BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.md), [BE-0096](../adr/BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.md), [ARCH-0080](../adr/ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md) — JavaParser, tout fichier texte, providers et importers optionnels
(SCIP, JDT LS, MINOS).

### Surfaces d'exposition et fédération

[ARCH-0075](../adr/ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md), [ARCH-0085](../adr/ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md), [ARCH-0093](../adr/ARCH-0093-journaliser-les-erreurs-internes-avec-identifiant-et-regler-le-niveau-par-nexus-log-level.md), [BE-0081](../adr/BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md) — adaptateurs REST, MCP et clients assistants, contrat de sortie
publique, journalisation des erreurs internes, fédération locale bornée.

### Confinement et chaîne de release

[SEC-0082](../adr/SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md), [GEN-0031](../adr/GEN-0031-packager-la-cli-dans-un-jar-autonome.md), [SEC-0068](../adr/SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md) — filesystems supportés et traversée, JAR autonome, publication depuis
l'environnement protégé `release`.

### Gouvernance

[GEN-0095](../adr/GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.md) — registre des ADR au format Archgate, trois gabarits, archive dans l'historique du projet.
[GEN-0089](../adr/GEN-0089-integrer-et-publier-depuis-la-seule-branche-main.md) — intégration et release depuis la seule branche `main`.
