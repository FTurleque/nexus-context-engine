# Proposition

## Why

Une fois tout fichier texte indexé (`indexation-universelle-des-fichiers-texte`), la recherche de symboles, les fragments symboliques et le graphe restent réservés à Java : pour tout autre langage, NEXUS ne connaît ni les classes ni les fonctions d'un fichier, sauf si le projet fournit un index SCIP. Un fichier Python ou TypeScript de mille lignes est alors servi par fenêtres de lignes et non par la fonction demandée, et `find_symbol` ne le voit pas. L'objectif fixé par le mainteneur le 25/12/2026 (« quel que soit le langage, pas à moitié ») demande un second niveau : des symboles pour les langages courants, sans dépendre d'un outil externe.

Le mainteneur a retenu le 25/12/2026 le moteur à étudier : tree-sitter compilé en WebAssembly et exécuté en Java pur (option A du cadrage), avec une mesure préalable, et un repli sur une liaison native isolée si la mesure échoue.

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026) ; faits externes relus le même jour aux adresses citées.

## What Changes

- [Existant vérifié] Seul Java a un analyseur structurel embarqué : la composition n'enregistre que `JavaParserLanguageAnalyzer` et `MarkdownLanguageAnalyzer` (`core/src/main/java/com/nexus/application/NexusApplicationFactory.java:212`), et ce dernier ne produit aucun symbole (`core/src/main/java/com/nexus/index/markdown/MarkdownLanguageAnalyzer.java`).
- [Existant vérifié] Le port existe : un `LanguageAnalyzer` déclare les fichiers qu'il traite et rend des `CodeSymbol` et des `SymbolRelation` avec leur provenance (`core/src/main/java/com/nexus/index/LanguageAnalyzer.java`, `core/src/main/java/com/nexus/index/CodeSymbol.java:14`).
- [Existant vérifié] BE-0038 interdit d'ajouter un adaptateur Tree-sitter « sans mesures qui le justifient » et prévoit son réexamen « si un binding Tree-sitter stable se justifie pour plusieurs langages » (`docs/architecture/adr/BE-0038-indexer-les-langages-additionnels-lexicalement-et-enrichir-la-structure-via-providers.md`, sections Don't et Réversibilité).
- [Existant vérifié] Les genres de symboles sont fermés : classe, interface, record, énumération, annotation, méthode, constructeur, type (`core/src/main/java/com/nexus/index/SymbolKind.java`) ; l'import SCIP range déjà les fonctions sous `METHOD` (`core/src/main/java/com/nexus/index/scip/ScipSnapshotMapper.java`, `mapKind`).
- [Existant vérifié] L'analyse d'un fichier est bornée à 20 000 symboles et 10 000 relations (`core/src/main/java/com/nexus/index/AnalysisLimits.java`).
- [Existant vérifié] La CLI est livrée en JAR autonome (GEN-0031, `core/pom.xml:338-345`) et les outils téléchargés ont une empreinte versionnée (`config/tool-integrity.properties`).
- [Existant vérifié] Source externe : `treesitter4j` compile tree-sitter et ses grammaires en un module WebAssembly unique exécuté par Endive, runtime WebAssembly en Java pur, sans JNI ni binaire natif ; licence Apache-2.0 ; JDK 17 ou plus ; sept grammaires fournies (JSON, Java, Properties, HTML, XML, Markdown, YAML) ; une grammaire s'ajoute en recompilant le module avec la chaîne Rust et le WASI SDK ; une instance n'est pas partageable entre fils et un pool est fourni (https://github.com/roastedroot/treesitter4j, https://foojay.io/today/endive-1-0-wasm/).
- [Existant vérifié] Source externe : la liaison officielle `jtreesitter` exige JDK 22 (https://tree-sitter.github.io/java-tree-sitter/io/github/treesitter/jtreesitter/package-summary.html), incompatible avec le cœur en Java 21 (GEN-0002).
- [Exigence] Un fichier d'un langage doté d'une grammaire produit des symboles (types et fonctions) avec leur plage de lignes et leur provenance.
- [Exigence] Java reste analysé par l'analyseur embarqué existant.
- [Exigence] Un fichier invalide, trop gros ou trop long à analyser reste indexé au niveau lexical, avec un diagnostic.
- [Exigence] Aucun symbole approximatif n'est produit pour un langage sans grammaire.
- [Exigence] `inspect` donne le nombre de symboles par langage.
- [Exigence] Le moteur n'embarque aucun code natif, n'accorde au module de grammaires aucun accès aux fichiers, au réseau ni à l'environnement, et ce module est vérifié par une empreinte versionnée.
- [Décision] Aucun genre de symbole n'est ajouté : fonction → `METHOD`, structure → `CLASS`, trait ou protocole → `INTERFACE`, comme l'import SCIP.
- [Décision] Un ADR nouveau porte le choix du moteur ; il est « proposé » jusqu'à la mesure du groupe 1 des tâches et à l'acceptation du mainteneur.
- [Proposition] Les relations des langages ajoutés (imports résolus vers un fichier du projet, appels) ne font pas partie de ce change : la résolution d'un import est propre à chaque langage et n'a pas été étudiée. Tant qu'elle ne l'est pas, le graphe de ces langages reste alimenté par SCIP seulement.

## Type de changement

architectural (nouveau moteur d'analyse embarqué, nouvelle dépendance, nouvel artefact de build) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Projets et indexation » (nouveau `LanguageAnalyzer`), « Composition et CLI » (enregistrement), « Sécurité et sortie publique » (statistiques), « Distribution et CI » (construction et empreinte du module de grammaires, SBOM, notices, taille des artefacts).
- Surfaces : CLI `index` et `inspect`, REST `POST` et `GET /api/v1/projects/{projectId}/index` ; les symboles produits sont servis par les surfaces existantes de recherche, de contexte et de symboles, sans contrat nouveau.

**Hors périmètre :**
- Les relations des langages ajoutés (voir la proposition ci-dessus).
- Le remplacement de JavaParser (BE-0008) ou de JDT LS.
- L'analyse incrémentale de tree-sitter (réanalyse d'un arbre édité) : chaque fichier modifié est réanalysé entièrement.
- La coloration syntaxique et toute requête tree-sitter autre que l'extraction de définitions.
- L'exposition d'un transport ou d'un processus nouveau.

## Capabilities

### New Capabilities
- `multi-language-structure`: extraction embarquée de symboles pour les langages dotés d'une grammaire, ses bornes, son repli au niveau lexical, son isolation et ce que `inspect` en rapporte.

### Modified Capabilities

Aucune. Si `indexation-universelle-des-fichiers-texte` est archivé avant ce change, l'exigence « Les statistiques d'index donnent le nombre de fichiers par langage » de `universal-text-indexing` n'est pas modifiée : le nombre de symboles par langage est une exigence distincte de la présente capacité.

## Impact

- Dépendances : **nouvelles**, sous réserve de la mesure : `treesitter4j` et le runtime Endive (coordonnées Maven et version à relever, voir Questions ouvertes), ou à défaut un module de grammaires construit par NEXUS sur la même base. Gate légal #55 (`docs/developer/current-limitations.md:156`), SBOM et `THIRD_PARTY_NOTICES` (licences des grammaires).
- Build : nouvel artefact, le module WebAssembly des grammaires, soit pris tel quel d'une dépendance publiée, soit reconstruit par un workflow dédié (chaîne Rust et WASI SDK épinglés) ; empreinte dans `config/tool-integrity.properties`.
- Code : nouvel analyseur dans un package du cœur à créer sous `com.nexus.index` (arête à déclarer dans ARCH-0092), `NexusApplicationFactory.java:212`, `IndexStatistics`, `PublicOutput`, `CliRenderer`.
- Contrat public : **ajout** d'une clé à la sortie de `inspect`.
- Effets coûteux à inverser : taille du JAR autonome, de l'archive ZIP, de l'installateur Windows et de l'image Docker en hausse ; durée d'indexation en hausse ; les projets déjà indexés n'acquièrent les symboles qu'après une reconstruction (`index --rebuild`), car un fichier inchangé n'est pas réanalysé.
- ADR : nouvel ADR `BE-0097` (numéro à confirmer), lié à l'ADR qui remplace BE-0038 et à ARCH-0080.
- Documentation durable : `docs/developer/multi-language.md`, `docs/developer/code-intelligence.md`, `docs/developer/ci-and-supply-chain.md`, `docs/developer/current-limitations.md`, arc42 §5 et §7, `README.md`, `docs/developer/openspec-traceability.md`.
- Dépendance entre changes : après `indexation-universelle-des-fichiers-texte`.

## Questions ouvertes

- [Question] Critères d'acceptation de la mesure (débit d'analyse, mémoire, taille ajoutée au JAR, durée d'indexation du dépôt de référence). Ils sont fixés par le mainteneur **avant** la mesure (tâche 1.1) ; aucune valeur n'est proposée ici faute de source.
- [Question] Publication de `treesitter4j` : coordonnées Maven, version, date de dernière version et prise en charge des requêtes tree-sitter n'ont pas pu être relevées le 25/12/2026. À relever à la tâche 1.2 ; si la bibliothèque n'est pas publiée ou ne couvre pas le besoin, NEXUS construit son propre module sur Endive.
- [Question] Liste des langages dotés d'une grammaire à la première livraison. Cible proposée, à confirmer par la disponibilité de chaque grammaire en WebAssembly : Python, TypeScript, TSX, JavaScript, Kotlin, Go, Rust, C, C++, C#, PHP, Ruby, Swift, Scala, Bash, PowerShell, Lua, Dart, Elixir, SQL. Arrêtée à la tâche 1.4.
- [Question] Délai d'analyse par fichier par défaut : aucune source. Fixé à la tâche 1.3 à partir de la mesure.
- [Question] Qui maintient la compilation des grammaires. Un mainteneur unique doit pouvoir la reconstruire ; si la chaîne Rust et WASI est jugée trop lourde, le repli (liaison native isolée dans un sous-processus) fait l'objet d'un autre change.
