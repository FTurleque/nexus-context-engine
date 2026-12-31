# Registre des décisions d'architecture de NEXUS

Ce dossier contient les **Architecture Decision Records (ADR)** proposés ou en vigueur. Il répond à la question « pourquoi ce choix ? » ; [`overview.md`](../overview.md) décrit l'architecture qui en résulte et la [section 9 du dossier arc42](../arc42/09-decisions.md) regroupe les décisions par thème.

Les décisions remplacées, rejetées ou reclassées sont dans l'[historique du projet](../../project/history/adr/README.md).

## Convention

[GEN-0095](GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.md) fixe le format et la gouvernance du registre. En résumé :

- **Nom** : `{PRÉFIXE}-{NNNN}-{slug}.md`. Le préfixe suit le domaine : `architecture` → `ARCH`, `backend` → `BE`, `data` → `DATA`, `general` → `GEN`, `security` → `SEC`. Le numéro suit le dernier attribué, archive comprise.
- **En-tête YAML en ligne 1** : `id`, `title`, `domain`, `rules` (`true` seulement avec une règle compagnon `{même nom}.rules.ts` vue en échec), `files` facultatif. Le titre `#` reprend le `title`.
- **Plan** : `Context`, `Decision`, `Do's and Don'ts`, `Consequences`, `Compliance and Enforcement`, `References`.
- **Statut** en tête de `Decision` : `**Statut : proposée (AAAA-MM-JJ).**` ou `**Statut : acceptée (AAAA-MM-JJ).**`.

| Gabarit | Quand l'employer |
|---|---|
| [Light](gabarit/adr-light.md) | impact circonscrit, retour en arrière simple |
| [Standard](gabarit/template.md) | plusieurs modules ou plusieurs alternatives sérieuses |
| [Extended](gabarit/adr-extended.md) | migration difficile à inverser, risque majeur ou engagement transverse |

Le sens d'une décision acceptée ne change pas. Une décision modifiée donne un nouvel ADR, qui remplace l'ancien.

## Quand écrire un ADR

Oui si la décision est **durable et structurante** et tranche entre des options réelles : format persistant ou migration de schéma, contrat public CLI, REST ou MCP, borne ou politique de sécurité, dépendance majeure, nouveau provider, changement d'une décision existante.

Non pour un durcissement d'implémentation, un refactoring sans changement de contrat, une montée de version mineure ou une convention locale.

## Contrôles

- `archgate check` exécute les règles des ADR, dont celle de GEN-0095 (nom, numéro, titre, index, sections, statut).
- `archgate adr list` liste les ADR lus. Ce fichier n'a pas d'en-tête Archgate : la CLI le signale comme non lu.

## Index

38 ADR : architecture 10, backend 13, data 7, general 4, security 4.

| ADR | Décision | Date | Statut |
|---|---|---|---|
| [GEN-0002](GEN-0002-compiler-le-coeur-en-java-21.md) | Compiler le cœur avec Java 21 comme niveau minimal | 2026-07-19 | Acceptée |
| [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md) | Adopter un fonctionnement local-first et des intégrations externes opt-in | 2026-07-19 | Acceptée |
| [BE-0008](BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.md) | Utiliser JavaParser comme analyseur Java embarqué du MVP | 2026-07-19 | Acceptée |
| [DATA-0018](DATA-0018-utiliser-des-uuid-pour-les-identites-metier-et-des-ids-locaux-pour-la-persistance.md) | Utiliser des UUID pour les identités métier et des identifiants locaux pour la persistance | 2026-07-19 | Acceptée |
| [DATA-0020](DATA-0020-versionner-le-schema-sqlite-avec-des-migrations-sql-embarquees.md) | Versionner le schéma SQLite avec des migrations SQL embarquées | 2026-07-19 | Acceptée |
| [DATA-0023](DATA-0023-utiliser-sha-256-pour-detecter-les-changements-de-fichiers.md) | Utiliser SHA-256 pour détecter les changements de fichiers | 2026-07-19 | Acceptée |
| [GEN-0031](GEN-0031-packager-la-cli-dans-un-jar-autonome.md) | Packager la CLI dans un JAR autonome | 2026-07-19 | Acceptée |
| [SEC-0033](SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md) | Séparer les instructions contextuelles de la configuration opérationnelle des agents | 2026-07-19 | Acceptée |
| [DATA-0049](DATA-0049-identite-repository-par-composants-et-diagnostics-publics.md) | Identité repository par composants et diagnostics publics | 2026-09-09 | Acceptée |
| [SEC-0068](SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md) | Publier les releases depuis un environnement protégé, avec des assets attestés et des tags de pré-version | 2026-12-28 | Acceptée |
| [BE-0070](BE-0070-integrer-le-contexte-git-local-borne-mis-en-cache-et-confine.md) | Intégrer le contexte Git local, borné, mis en cache en mémoire et confiné au dépôt du projet | 2026-11-08 | Acceptée |
| [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md) | Rechercher les candidats dans Lucene, SQLite et le graphe d'imports, puis les classer par un score composé explicable | 2026-11-08 | Acceptée |
| [BE-0072](BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md) | Construire le ContextBundle sous budget de tokens : estimateur local, fragments symboliques, sélection gloutonne déterministe | 2026-11-08 | Acceptée |
| [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md) | Tenir SQLite pour source de vérité locale et Lucene pour index de recherche dérivé et reconstructible | 2026-11-08 | Acceptée |
| [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md) | Garantir le cycle de vie et la cohérence des index dérivés : verrous par projet, writers par opération, readers en cache, publication atomique | 2026-11-08 | Acceptée |
| [ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md) | Exposer le cœur par des adaptateurs minces isolés : REST Quarkus, MCP STDIO sur le SDK Java officiel, clients assistants | 2026-11-08 | Acceptée |
| [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) | Garder un cœur Java sans framework, aux packages acycliques vérifiés par un test d'architecture, et n'extraire un module Maven que sur besoin réel | 2026-11-08 | Acceptée |
| [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md) | Positionner NEXUS comme moteur de contexte indépendant des modèles, des clients et des orchestrateurs | 2026-11-08 | Acceptée |
| [ARCH-0078](ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.md) | Découvrir et normaliser les sources de contexte natives des projets derrière des providers | 2026-11-08 | Acceptée |
| [BE-0079](BE-0079-charger-les-agent-skills-par-divulgation-progressive.md) | Charger les Agent Skills par divulgation progressive, avec AI Skills Registry en snapshot local optionnel | 2026-11-08 | Acceptée |
| [ARCH-0080](ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md) | Enrichir l'intelligence de code par des providers et importers optionnels : SCIP, JDT Language Server, MINOS | 2026-11-08 | Acceptée |
| [BE-0081](BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md) | Fédérer la recherche locale par projet, avec provenance conservée et une échéance globale sans parallélisme | 2026-11-08 | Acceptée |
| [SEC-0082](SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md) | Borner le support aux filesystems locaux qualifiés et distinguer traversée stricte et compatibilité | 2026-11-08 | Acceptée |
| [BE-0083](BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md) | Appliquer des règles d'exclusion du scan de type gitignore, avec des exclusions intégrées | 2026-11-08 | Acceptée |
| [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md) | Stabiliser le contrat de sortie publique dans la projection du cœur : CLI humaine ou JSON, codes de sortie, parité REST et MCP | 2026-11-08 | Acceptée |
| [ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md) | Résoudre la configuration NEXUS, dont NEXUS_HOME, dans la composition root et l'injecter | 2026-11-08 | Acceptée |
| [BE-0087](BE-0087-projeter-le-voisinage-du-graphe-d-imports-a-la-demande.md) | Projeter le voisinage du graphe d'imports à la demande depuis SQLite, borné, sans matérialisation ni cache | 2026-12-25 | Acceptée |
| [DATA-0088](DATA-0088-conserver-le-journal-rollback-sqlite.md) | Conserver le journal rollback SQLite et ne réévaluer WAL que sur mesure répétée | 2026-12-28 | Acceptée |
| [GEN-0089](GEN-0089-integrer-et-publier-depuis-la-seule-branche-main.md) | Intégrer et publier depuis la seule branche main | 2026-11-12 | Acceptée |
| [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) | Garder la recherche sémantique optionnelle et la qualifier en deux corpus, hors du chemin de release | 2026-11-12 | Acceptée |
| [BE-0091](BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) | Borner le corpus full de la qualification sémantique réelle : le dépôt sans documents datés ni tests, ajusté avant la borne de temps | 2026-12-17 | Acceptée |
| [ARCH-0092](ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md) | Compléter la matrice des sens de dépendance entre packages du cœur, vérifiée par une fixture négative par entrée | 2026-12-17 | Acceptée |
| [ARCH-0093](ARCH-0093-journaliser-les-erreurs-internes-avec-identifiant-et-regler-le-niveau-par-nexus-log-level.md) | Journaliser les erreurs internes avec un identifiant de corrélation et régler le niveau de journal par NEXUS_LOG_LEVEL | 2026-12-17 | Acceptée |
| [SEC-0094](SEC-0094-marquer-le-contenu-de-contexte-issu-du-depot-comme-non-fiable.md) | Marquer le contenu de contexte issu du dépôt indexé comme non fiable, sans le filtrer | 2026-12-18 | Acceptée |
| [GEN-0095](GEN-0095-tenir-le-registre-d-adr-au-format-archgate-avec-trois-gabarits.md) | Tenir le registre d'ADR au format Archgate, avec trois gabarits et l'archive dans l'historique du projet | 2026-12-22 | Acceptée |
| [BE-0096](BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.md) | Indexer tout fichier texte, reconnu par son contenu | 2026-12-25 | Acceptée |
| [BE-0097](BE-0097-qualifier-la-recherche-semantique-reelle-sur-un-corpus-de-volume-fixe.md) | Qualifier la recherche sémantique réelle sur sept langages et un segment par fichier | 2026-12-25 | Acceptée |
| [BE-0098](BE-0098-etendre-le-graphe-de-classement-aux-relations-structurelles-resolues.md) | Étendre le graphe de classement aux relations d'héritage, d'implémentation et d'appel résolues | 2026-12-25 | Acceptée |
| [BE-0099](BE-0099-exclure-les-sources-de-controle-du-corpus-full.md) | Exclure du corpus full les règles d'ADR et les contrats de CI, qui sont des sources de contrôle | 2026-12-28 | Acceptée |
| [DATA-0100](DATA-0100-identifier-le-modele-d-embeddings-par-son-empreinte.md) | Identifier le modèle d'embeddings par son empreinte dans la provenance de l'index sémantique | 2026-12-30 | Acceptée |
| [BE-0101](BE-0101-ponderer-a-la-moitie-le-score-des-fichiers-de-test.md) | Pondérer à la moitié le score des fichiers de test dans le classement | 2026-12-30 | Acceptée |
| [BE-0102](BE-0102-exclure-les-specs-de-reference-du-corpus-full.md) | Exclure du corpus full les spécifications OpenSpec de référence | 2026-12-31 | Proposée |
