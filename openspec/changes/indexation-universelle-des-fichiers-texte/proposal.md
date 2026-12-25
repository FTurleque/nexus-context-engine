# Proposition

## Why

NEXUS n'indexe que les fichiers de sept langages, choisis par leur extension. Tout le reste d'un dépôt est invisible à la recherche et au contexte : fichiers de build, workflows de CI, scripts, configuration, et tout langage hors liste (Go, Rust, C#, C, C++, PHP, Ruby, Swift…). Dans le dépôt NEXUS lui-même, 97 fichiers `.yml`, 45 `.ps1`, 18 `.sh`, 12 `.xml` et 7 `.json` suivis par Git ne sont pas indexés, alors que `AGENTS.md` renvoie à `scripts/` et à `.github/workflows/`. Le mainteneur a fixé l'objectif le 25/12/2026 : indexer un fichier quel que soit son langage, sans demi-mesure.

Ce change porte le premier niveau de cet objectif : tout fichier texte est indexé, cherchable et servi en contexte. Le second niveau (symboles par grammaire) est porté par `structure-multi-langage`.

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] Le scanner écarte sans diagnostic tout fichier dont l'extension n'est pas reconnue (`core/src/main/java/com/nexus/index/scan/ProjectScanner.java:117-119`, `:197-199`).
- [Existant vérifié] La liste reconnue est une énumération fermée de sept langages : Java, Markdown, Kotlin, TypeScript, JavaScript, Python, SQL (`core/src/main/java/com/nexus/index/SourceLanguage.java:18-24`).
- [Existant vérifié] Cette liste est une décision acceptée : « Un fichier d'extension non reconnue est ignoré » (`docs/architecture/adr/BE-0038-indexer-les-langages-additionnels-lexicalement-et-enrichir-la-structure-via-providers.md`, section Decision), contrôlée par la règle Archgate `source-language-declares-decided-extensions`.
- [Existant vérifié] Le contenu est décodé en UTF-8 sans contrôle : une séquence invalide devient un caractère de remplacement, et aucun test de contenu binaire n'existe (`core/src/main/java/com/nexus/security/SafeFileIO.java:114`, `core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java:171`).
- [Existant vérifié] Les exclusions et bornes existantes s'appliquent avant le filtre d'extension : règles d'ignore et noms sensibles (`core/src/main/java/com/nexus/scan/rules/ProjectIgnoreMatcher.java:39-83`, `:260`), taille par fichier de 8 Mio (`core/src/main/java/com/nexus/security/ProjectFileLimits.java:22`), 100 000 entrées et 2 Gio par scan (`core/src/main/java/com/nexus/index/scan/ProjectScanLimits.java:22-23`).
- [Existant vérifié] Le pipeline aval ne branche pas sur le langage : un fichier sans analyseur reçoit un `AnalysisResult` vide et reste indexé lexicalement (`docs/developer/multi-language.md`, section « Analyse structurelle »).
- [Existant vérifié] `inspect` ne rend que trois nombres : fichiers, symboles, relations (`core/src/main/java/com/nexus/index/IndexStatistics.java`, `core/src/main/java/com/nexus/exposure/PublicOutput.java:455`).
- [Exigence] Tout fichier régulier non exclu dont le contenu est du texte est indexé, quelle que soit son extension, et servi en recherche et en contexte.
- [Exigence] Un fichier binaire n'est pas indexé ; un fichier texte non UTF-8 est décodé par une règle fixe, sans devinette.
- [Exigence] Le langage d'un fichier vient d'une règle fermée (extension, nom de fichier, première ligne), avec le langage générique `text` par défaut.
- [Exigence] Les exclusions de sécurité et les bornes existantes restent appliquées avant toute lecture de contenu.
- [Exigence] `inspect` donne le nombre de fichiers par langage.
- [Exigence] Après mise à jour, une indexation incrémentale ajoute les fichiers nouvellement reconnus sans reconstruction complète.
- [Décision] Un nouvel ADR remplace BE-0038 pour le niveau lexical ; la règle Archgate associée est réécrite. Statut « proposée » jusqu'à l'acceptation du mainteneur.
- [Écart] BE-0038 liste dans ses conséquences négatives « la liste des extensions est à gouverner » et prévoit son réexamen « si le lexical ne suffit pas sur un corpus réel ». Le relevé ci-dessus sur le dépôt NEXUS est ce cas.

## Type de changement

architectural (remplace un ADR accepté, change le périmètre de ce qui entre dans l'index) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Projets et indexation » (`com.nexus.index`, `com.nexus.index.scan`), « Sécurité et sortie publique » (décodage du texte, `com.nexus.security` ; statistiques, `com.nexus.exposure`), « Contexte » (lecture des fichiers à la matérialisation).
- Surfaces : CLI `index` et `inspect`, REST `POST` et `GET /api/v1/projects/{projectId}/index`. MCP n'a pas d'outil `inspect` aujourd'hui (`adapters/mcp-java/src/main/java/com/nexus/mcp/NexusMcpTools.java:65-75`) ; cette absence est antérieure et traitée par `fraicheur-et-cycle-de-vie-des-projets`.

**Hors périmètre :**
- Symboles et relations des langages ajoutés : `structure-multi-langage`.
- L'extraction de texte depuis un format binaire (PDF, bureautique, archives, images).
- La détection statistique d'encodage.
- Le découpage sémantique des fichiers : `decoupage-semantique-par-segments`.
- Les règles `.gitignore` et `.nexusignore` (BE-0083) : inchangées.

## Capabilities

### New Capabilities
- `universal-text-indexing`: quels fichiers d'un projet entrent dans l'index (détection du texte par contenu, décodage, langage, exclusions conservées) et ce que `inspect` en rapporte.

### Modified Capabilities

Aucune. `project-indexing-exclusions` ne décrit que l'exclusion des worktrees Claude Code et n'est pas contredite ; `project-indexing-pipeline` décrit l'orchestration des écritures, inchangée.

## Impact

- Code : `core/src/main/java/com/nexus/index/SourceLanguage.java`, `core/src/main/java/com/nexus/index/scan/ProjectScanner.java`, `core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java`, `core/src/main/java/com/nexus/security/SafeFileIO.java` (décodage commun), `core/src/main/java/com/nexus/context/ContextFragmentFactory.java` et `TaskContextMaterializer.java` (même décodage), `core/src/main/java/com/nexus/index/IndexStatistics.java`, `core/src/main/java/com/nexus/exposure/PublicOutput.java`, `PublicOutputProjection.java`, `core/src/main/java/com/nexus/cli/CliRenderer.java`, requêtes de statistiques SQLite.
- Contrat public : **ajout** d'une clé à la sortie de `inspect` (CLI, REST) ; aucune clé retirée ni renommée.
- ADR : nouvel ADR `BE-0096` (numéro à confirmer par le skill `nexus-adr`), BE-0038 marqué remplacé, règle Archgate réécrite.
- Effets coûteux à inverser : le volume indexé de chaque projet augmente (index SQLite et Lucene plus gros, indexation plus longue) ; si la recherche sémantique est activée, le nombre d'embeddings augmente d'autant, et le corpus `full` de la qualification réelle doit être réexaminé (`BE-0091`, `core/src/test/java/com/nexus/search/semantic/RealSemanticBenchmarkCorpus.java:79`).
- Sécurité : la liste blanche d'extensions jouait aussi le rôle de barrière ; elle disparaît. Les fichiers sensibles ne sont plus protégés que par la liste noire de `ProjectIgnoreMatcher` et par la redaction. Revue par l'agent `nexus-security-auditor` exigée (`CLAUDE.md`).
- Documentation durable : `docs/developer/multi-language.md`, `docs/developer/indexing-pipeline.md`, `docs/developer/indexing-corpus-limits.md`, `docs/developer/current-limitations.md`, `docs/developer/cli.md`, `docs/developer/rest-api.md`, `README.md` (section « Capacités »), `docs/user/`, `docs/developer/openspec-traceability.md`.
- Dépendance entre changes : après `corpus-de-reference-qualite-recherche` (famille « fichier hors Java et Markdown ») ; avant `structure-multi-langage`.

## Questions ouvertes

- [Question] Extension de la liste des fichiers sensibles avant l'activation. Candidats relevés, aucun n'étant exclu aujourd'hui : `*.tfstate`, `*.tfvars`, `.htpasswd`, `id_ecdsa`, `id_dsa`, `.dockercfg`, `kubeconfig`, `*.ovpn`, `wp-config.php`. Liste à arrêter par le mainteneur avec `nexus-security-auditor` (tâche 1.1) ; l'activation est bloquée tant qu'elle ne l'est pas.
- [Question] Fichiers générés volumineux (fichiers de verrouillage de dépendances, JavaScript minifié, cartes de sources). Ils sont du texte et seraient indexés. Proposition : exclusion intégrée d'une liste fermée de noms (`package-lock.json`, `yarn.lock`, `pnpm-lock.yaml`, `Cargo.lock`, `*.min.js`, `*.map`…), réversible par `.nexusignore` ; à arrêter à la tâche 1.2.
- [Question] Catégorie des fichiers de documentation hors Markdown (`.rst`, `.adoc`, `.txt`) : `DOCUMENTATION` ou `OTHER` ? Proposition du design : `DOCUMENTATION`.
