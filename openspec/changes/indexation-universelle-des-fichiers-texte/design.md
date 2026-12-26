# Design

**Profil :** complet (changement architectural).

## Contexte

- [Existant vérifié] `ProjectScanner.visitFile` applique, dans l'ordre : budget d'entrées visitées, règles d'ignore, filtre d'extension, refus des liens symboliques et des entrées non régulières, `ProjectPathGuard.requireRegularFile`, taille maximale, budget d'octets, puis lit le fichier pour son SHA-256 (`core/src/main/java/com/nexus/index/scan/ProjectScanner.java:108-166`).
- [Existant vérifié] Le filtre d'extension est `SourceLanguage.detect(file).isPresent()` (`ProjectScanner.java:197-199`) ; le langage d'un fichier retenu vient de la même énumération, et son absence lève une `IOException` (`:201-205`).
- [Existant vérifié] `IndexDocumentPublisher.readVerifiedSnapshot` relit les octets, vérifie leur SHA-256 contre celui du scan, puis décode en UTF-8 (`core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java:164-171`). Hash, recherche et analyse portent sur le même instantané d'octets (`core/src/main/java/com/nexus/index/LanguageAnalyzer.java`, javadoc de `analyze(Path, Path, String)`).
- [Existant vérifié] La construction de contexte relit les fichiers par `SafeFileIO.readStringNoFollow`, en UTF-8 (`core/src/main/java/com/nexus/security/SafeFileIO.java:113-115`).
- [Existant vérifié] La catégorie d'un fichier vient de son chemin : profil d'agent, skill, instruction, documentation (`.md`), test, sinon `SOURCE` (`ProjectScanner.java:207-227`). `FileCategory` porte aussi `RESOURCE` et `OTHER`, non attribuées par le scanner (`core/src/main/java/com/nexus/index/FileCategory.java`).
- [Existant vérifié] La recherche générique n'écarte que `INSTRUCTION`, `AGENT_PROFILE` et `SKILL` (`core/src/main/java/com/nexus/search/lucene/LuceneFileSearchStrategy.java:60-64`) : `RESOURCE` et `OTHER` y sont déjà éligibles.
- [Existant vérifié] Le langage de chaque fichier est persisté (colonne `language`, `core/src/main/resources/db/migration/V001__initial_schema.sql:28`) et les langages d'un projet sont recalculés à chaque indexation (`core/src/main/java/com/nexus/index/service/ProjectIndexingService.java:355-359`).
- [Existant vérifié] Un fichier dont une valeur sensible dépasse la borne de redaction est exclu des index lexical et sémantique avec le diagnostic `INDEX_REDACTION_LIMIT` (`IndexDocumentPublisher.java:184`).

## Objectifs / Hors objectifs

**Objectifs :**
- Indexer tout fichier texte (`universal-text-indexing › Tout fichier texte non exclu est indexé quelle que soit son extension`).
- Décider « texte ou binaire » et l'encodage sans devinette (`› Un fichier binaire n'est pas indexé`, `› Le texte est décodé par une règle fixe`).
- Garder les barrières de sécurité (`› Les exclusions et les bornes existantes précèdent la lecture du contenu`).
- Rendre la couverture visible (`› Les statistiques d'index donnent le nombre de fichiers par langage`).

**Hors objectifs :**
- Extraire des symboles (change `structure-multi-langage`).
- Ajouter une branche par langage dans le contexte ou le classement (interdit par BE-0038 et conservé par l'ADR qui le remplace).

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Qui décide qu'un fichier est du texte, et qui le décode ? | Projets et indexation, Sécurité et sortie publique, Contexte | `universal-text-indexing › Le texte est décodé par une règle fixe` | `docs/developer/indexing-pipeline.md`, arc42 §5 (`docs/architecture/arc42/05-vue-blocs.md`) |
| Séquence nominale et erreurs | UML | Comment un fichier d'extension inconnue traverse-t-il l'indexation ? | Adaptateurs, Composition et CLI, Projets et indexation, Persistance | `› Tout fichier texte non exclu est indexé quelle que soit son extension`, `› Un fichier binaire n'est pas indexé` | `docs/developer/multi-language.md#openspec-universal-text-indexing` |
| Domaine | UML | Quelle forme prennent le registre de langages et les statistiques ? | Projets et indexation, Sécurité et sortie publique | `› Le langage d'un fichier vient d'une règle fermée`, `› Les statistiques d'index donnent le nombre de fichiers par langage` | `docs/developer/multi-language.md#openspec-universal-text-indexing` |
| États | UML | Non applicable : les états d'un projet (`IndexStatus`) et leurs transitions ne changent pas ; aucune invalidation n'est introduite. | | | |
| Persistance | entité-relation | Non applicable : la colonne `language` existe déjà (`V001__initial_schema.sql:28`) ; les nombres par langage sont un `GROUP BY` sur cette colonne ; aucune migration. | | | |
| Packages | organigramme | Une arête entre packages du cœur est-elle ajoutée ? | Projets et indexation, Sécurité et sortie publique, Contexte | `› Le texte est décodé par une règle fixe` | `docs/architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md` (inchangé si la vue le confirme) |
| Activité | organigramme | Dans quel ordre le scanner décide-t-il d'indexer un fichier ? | Projets et indexation | `› Les exclusions et les bornes existantes précèdent la lecture du contenu`, `› Un fichier binaire n'est pas indexé` | `docs/developer/indexing-pipeline.md` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, outil ou endpoint n'est ajouté ; `inspect` gagne une clé. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe ni dépendance. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph indexation["Projets et indexation"]
        scanner["ProjectScanner (existant)"]
        registry["SourceLanguage (registre étendu)"]
        publisher["IndexDocumentPublisher (existant)"]
    end
    subgraph securite["Sécurité et sortie publique"]
        ignore["ProjectIgnoreMatcher (existant)"]
        fileio["SafeFileIO (existant)"]
        decoder["ProjectTextDecoder (cible)"]
    end
    subgraph contexte["Contexte"]
        factory["ContextFragmentFactory (existant)"]
    end
    scanner --> ignore
    scanner --> registry
    scanner -.->|texte ou binaire| decoder
    publisher -.->|décodage de l'instantané| decoder
    factory --> fileio
    fileio -.->|décodage| decoder
```

`ProjectTextDecoder` est le seul endroit qui décide « texte ou binaire » et choisit l'encodage. Trait plein : existant ; pointillé : ajouté.

### Vue de packages (organigramme, adaptation du diagramme de packages UML)

```mermaid
flowchart TD
    subgraph coeur["Packages du cœur concernés"]
        scan["index.scan"]
        service["index.service"]
        index["index"]
        security["security"]
        context["context"]
        rules["scan.rules"]
    end
    scan --> index
    scan --> rules
    scan --> security
    service --> index
    service --> security
    context --> security
    context --> index
```

Toutes les arêtes sont existantes : `ProjectTextDecoder` vit dans `com.nexus.security`, déjà importé par `index.scan` (`ProjectScanner.java`, imports de `ProjectPathGuard`), par `index.service` (`IndexDocumentPublisher.java`, import de `Closeables`) et par `context` (`ContextFragmentFactory.java:7-11`). La tâche 2.4 le prouve par `CoreArchitectureTest`.

## Modèle de domaine et invariants

```mermaid
classDiagram
    class SourceLanguage {
        <<registre>>
        +String id
        +detect(Path file, String firstLine) SourceLanguage
    }
    class ProjectTextDecoder {
        <<utilitaire>>
        +classify(byte[] content) TextKind
        +decode(byte[] content) String
    }
    class TextKind {
        <<enumeration>>
        UTF_8
        UTF_16_BOM
        ISO_8859_1
        BINARY
    }
    class IndexStatistics {
        <<record>>
        +long files
        +long symbols
        +long relations
        +Map filesByLanguage
    }
    ProjectTextDecoder --> TextKind
    IndexStatistics ..> SourceLanguage : clés
```

- [Décision] `SourceLanguage.detect` ne rend plus un `Optional` : tout fichier texte a un langage, `text` par défaut. L'ordre est nom exact, extension, interpréteur de première ligne.
- [Décision] Règle « binaire » : marque UTF-16 en tête → texte UTF-16 ; sinon un octet nul n'importe où → binaire ; sinon UTF-8 strict (`CharsetDecoder` avec `CodingErrorAction.REPORT`) → UTF-8 ; sinon ISO-8859-1, qui décode toute suite d'octets. La marque UTF-8 est retirée du texte.
- [Décision] Catégories : langages de programmation et de script → `SOURCE` (ou `TEST` selon les règles de chemin existantes) ; formats de configuration et de données (`yaml`, `json`, `xml`, `toml`, `properties`, `ini`) → `RESOURCE` ; `text` → `OTHER` ; Markdown reste `DOCUMENTATION`.
- [Décision] `.rst`, `.adoc` et `.txt` → `DOCUMENTATION` (mainteneur, 25/12/2026).
- Invariants conservés : la détection ne dépend que des octets de l'instantané vérifié par SHA-256 ; même contenu, même décision ; aucune branche par langage dans `DefaultContextBuilder` ni dans le classement.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    actor Client as Utilisateur ou assistant
    participant Surface as CLI / REST
    participant App as NexusApplication
    participant Service as ProjectIndexingService
    participant Scanner as ProjectScanner
    participant Decoder as ProjectTextDecoder
    participant Publisher as IndexDocumentPublisher
    participant Store as SQLite et Lucene
    Client->>Surface: index(projet)
    Surface->>App: index(...)
    App->>Service: index(projectId)
    Service->>Scanner: scanWithDiagnostics(racine)
    loop chaque fichier non exclu, sous les bornes
        Scanner->>Decoder: classify(octets)
        alt contenu binaire
            Decoder-->>Scanner: BINARY
            Scanner-->>Scanner: compteur « binaires » + 1, fichier écarté
        else contenu texte
            Decoder-->>Scanner: UTF_8, UTF_16_BOM ou ISO_8859_1
            Scanner-->>Scanner: ScannedFile(langage, hash, catégorie)
        end
    end
    Scanner-->>Service: fichiers et diagnostics agrégés
    Service->>Publisher: publish(fichiers modifiés)
    Publisher->>Decoder: decode(instantané vérifié)
    Publisher->>Store: faits canoniques, documents lexicaux
    alt publication réussie
        Service-->>App: rapport READY
    else échec à la barrière de publication
        Service-->>App: projet FAILED, génération précédente conservée
    end
    App-->>Surface: rapport d'indexation
    Surface-->>Client: sortie projetée
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["entrée visitée"] --> B{"budget d'entrées dépassé ?"}
    B -- oui --> Z["échec du scan : corpus trop volumineux"]
    B -- non --> C{"ignorée ou sensible ?"}
    C -- oui --> X["écartée, contenu non lu"]
    C -- non --> D{"lien symbolique ou entrée non régulière ?"}
    D -- oui --> X2["écartée avec diagnostic"]
    D -- non --> E{"taille > maximum ?"}
    E -- oui --> X3["écartée avec diagnostic de taille"]
    E -- non --> F["lecture : SHA-256 et classification"]
    F --> G{"binaire ?"}
    G -- oui --> X4["écartée, compteur binaires"]
    G -- non --> H["langage : nom, extension, première ligne, sinon text"]
    H --> I["fichier retenu"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML. Les quatre premières décisions sont l'ordre existant ; les deux dernières remplacent le filtre d'extension.

## États et transitions

Non applicable : `IndexStatus` et ses transitions ne changent pas.

## Contrats d'interface

- [Décision] `inspect` (CLI JSON, REST `GET /api/v1/projects/{projectId}/index`) : clé ajoutée `filesByLanguage`, objet dont les clés sont les identifiants de langage triés et les valeurs des entiers. Les clés `files`, `symbols`, `relations` sont inchangées. Rendu humain de la CLI : une ligne par langage.
- [Existant vérifié] La sortie JSON de `inspect` en CLI est une map construite hors projection et hors test de parité (`docs/developer/rest-api.md:400`). [Décision] Ce change fait passer `inspect` par `PublicOutputProjection.statistics` sur les deux canaux et l'ajoute au test de parité.
- Rapport d'indexation : deux diagnostics agrégés, en français, sans chemin : nombre de fichiers binaires écartés, nombre de fichiers décodés en ISO-8859-1.

## Persistance et intégrité

- Non applicable pour le schéma : aucune migration. [Décision] Requête de statistiques : `SELECT language, COUNT(*) ... GROUP BY language ORDER BY language`, sur l'index existant des fichiers par projet ; le plan est vérifié par un test.
- [Décision] Aucune invalidation : un projet `READY` reste servi, et l'indexation incrémentale suivante ajoute les fichiers nouvellement reconnus (diff par chemin et hash, `DATA-0023`).

## Transactions, concurrence et idempotence

Inchangé : une mutation d'index par projet sous `ProjectIndexLockManager`, publication par session, second scan au fingerprint identique avant `READY`. Les fichiers ajoutés suivent le même chemin que tout fichier nouveau.

## Sécurité et isolation

- [Décision] Les exclusions par nom et par suffixe restent évaluées avant toute ouverture du fichier ; la classification du contenu ne s'applique qu'aux fichiers qui les ont passées.
- [Risque assumé à lever avant activation] La liste blanche d'extensions était une barrière implicite. Avec ce change, tout fichier texte non listé comme sensible est indexé, donc exposé à la recherche et au contexte après redaction. La liste sensible est étendue (mainteneur, 25/12/2026) : `*.tfstate`, `*.tfstate.backup`, `*.tfvars`, `*.tfvars.json`, `.htpasswd`, `id_ecdsa`, `id_dsa`, `.dockercfg`, `.docker/config.json`, `kubeconfig`, `*.kubeconfig`, `*.ovpn`, `wp-config.php`, `.pgpass`, `.my.cnf`, `.vault_pass`.
- [Existant vérifié] La redaction s'applique avant l'index lexical, avant l'embedding et à la frontière du contexte (`README.md`, « Sémantique, Ollama et secrets ») ; elle s'applique aux nouveaux fichiers sans changement. La redaction reste une liste fermée de formes (`openspec/config.yaml`, « Faits constatés ») : les formats de configuration ajoutés (`yaml`, `toml`, `ini`, `tfvars`) sont couverts par `redaction-formats-de-configuration`, intégré avant ce change.
- Lecture : toujours par `ProjectPathGuard` et `SafeFileIO`.

## Erreurs et reprise

- Aucune erreur nouvelle. Un fichier binaire ou mal encodé n'échoue pas l'indexation.
- Les bornes existantes échouent comme avant quand le corpus élargi les dépasse (`NEXUS_MAX_INDEX_FILES`, octets totaux) : message inchangé, à documenter dans `docs/developer/indexing-corpus-limits.md` car plus de projets les atteindront.

## Observabilité

Diagnostics agrégés du rapport d'indexation ; nombres par langage dans `inspect`.

## Performance et mesure

- [Décision] La classification se fait dans la lecture déjà faite pour le SHA-256 : pas de seconde lecture au scan.
- Effet sur la durée d'indexation et la taille des index : à mesurer par « Scanner Corpus Benchmark », « Indexing heap benchmark » et « Scale Benchmark » avant et après, en mesures alternées (tâche 5.2). Aucun budget n'est modifié par ce design ; un dépassement se traite par une décision explicite du mainteneur, jamais par un seuil abaissé.
- Qualification sémantique réelle : BE-0097 garde le volume du corpus `full` ; `FULL_EMBEDDING_CHARS_BUDGET` (`RealSemanticBenchmarkCorpus.java:79`) le vérifie à chaque build (tâche 5.3).

## Compatibilité, migration et retour arrière

- Montée : aucune action obligatoire ; relancer `index` ajoute les fichiers. Annoncé en note de version.
- Retour arrière vers une version antérieure : les fichiers des langages inconnus de l'ancienne version restent en base avec un identifiant de langage qu'elle ne connaît pas ; une reconstruction (`index --rebuild`) les retire. À vérifier à la tâche 4.3.
- Clients de `inspect` : ajout de clé seulement.

## Décisions

- [Décision] Nouvel ADR `BE-0096 — Indexer tout fichier texte, reconnu par son contenu`, acceptée le 25/12/2026, qui remplace BE-0038 pour le niveau lexical et reprend ses interdits (pas de branche par langage, pas de symbole approximatif). BE-0038 reçoit la mention « Remplacé par ». Skill `nexus-adr` ; contrôle `archgate check --base HEAD`.
- [Décision] La règle Archgate `source-language-declares-decided-extensions` est remplacée par une règle qui vérifie que `ProjectScanner` ne filtre plus par extension et que le langage par défaut existe.
- [Décision] Octet nul comme critère binaire. Cherché dans le JDK 21 : `Files.probeContentType` dépend de la plateforme et de l'extension, donc non déterministe entre Windows et Linux ; `CharsetDecoder` en mode strict sert au test UTF-8. Aucune bibliothèque de détection (Tika, ICU) n'est une dépendance et aucune n'est ajoutée.
- [Décision] Repli ISO-8859-1 plutôt qu'exclusion : la règle est fixe, tout fichier texte reste cherchable par ses identifiants ASCII, et le diagnostic dit combien de fichiers sont concernés. Alternative écartée : détection statistique d'encodage, non déterministe.
- [Décision] Fichiers générés exclus par défaut, réversible par une négation dans `.nexusignore` (mainteneur, 25/12/2026) : `package-lock.json`, `npm-shrinkwrap.json`, `yarn.lock`, `pnpm-lock.yaml`, `Cargo.lock`, `poetry.lock`, `Pipfile.lock`, `composer.lock`, `Gemfile.lock`, `go.sum`, `*.min.js`, `*.min.css`, `*.map`.
- [Décision] Le corpus de la qualification sémantique garde sept langages et un segment par fichier (BE-0097).
- [Décision] `.nexusignore` du dépôt exclut `core/src/test/resources/corpus/` : indexés, les fichiers de requêtes répondraient à leurs propres requêtes et fausseraient la mesure.
- Alternative écartée : allonger la liste d'extensions. Elle laisse toujours un langage dehors et doit être gouvernée à chaque demande.

## Risques / Compromis

- [Risque] Fichier sensible non listé indexé → liste étendue et revue de sécurité bloquantes (tâche 1.1) ; redaction inchangée en seconde barrière.
- [Risque] Bruit : fichiers générés, verrouillages de dépendances, minifiés → question ouverte tranchée à la tâche 1.2 ; `.nexusignore` reste le recours par projet.
- [Risque] Un format binaire qui ne contient aucun octet nul serait pris pour du texte et décodé en ISO-8859-1 → résidu accepté : il est borné par la taille maximale par fichier, compté dans le diagnostic ISO-8859-1, et `.nexusignore` reste le recours.
- [Risque] Dépassement des bornes de scan sur de gros dépôts → message existant, documentation mise à jour.
- [Risque] Coût de la recherche sémantique multiplié → mesuré à la tâche 5.3 avant toute activation par défaut de quoi que ce soit ; le sémantique reste optionnel (BE-0090).

## Stratégie de vérification

- Tests à écrire : `ProjectTextDecoderTest` (quatre classes de contenu, marques d'ordre d'octets, octet nul en fin de fichier), cas nouveaux de `ProjectScannerTest` et `SourceLanguageTest`, `MultiLanguageIndexingIntegrationTest` étendu (yml, Dockerfile, extension inconnue, binaire, non UTF-8), test de contexte sur fichier non UTF-8, test de statistiques par langage et de parité CLI/REST de `inspect`, test « projet indexé avant l'élargissement ».
- Tests existants à garder verts : `MultiLanguageIndexingIntegrationTest`, `SourceLanguageTest`, `ProjectScannerTest`, `CoreArchitectureTest`, tests de redaction, `*OutputParityTest`.
- Contrôles : `archgate check --base HEAD`, `bash .claude/scripts/contracts.sh`, `scripts/openspec/check-mermaid.mjs`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `universal-text-indexing › Tout fichier texte non exclu est indexé quelle que soit son extension` | Extension hors de la liste historique ; Fichier sans extension ; Extension inconnue ; Fichier servi en contexte | Séquence, Activité | 3.1, 3.2 | test non écrit |
| `universal-text-indexing › Un fichier binaire n'est pas indexé` | Image ; Diagnostic agrégé ; Texte UTF-16 avec marque d'ordre d'octets | Modèle de domaine, Activité | 2.1, 2.2, 3.2 | test non écrit |
| `universal-text-indexing › Le texte est décodé par une règle fixe` | UTF-8 valide ; Octets non UTF-8 ; Même contenu à l'indexation et en contexte | Composants, Modèle de domaine | 2.1, 2.2, 2.3 | test non écrit |
| `universal-text-indexing › Le langage d'un fichier vient d'une règle fermée` | Extension connue ; Nom de fichier exact ; Interpréteur de première ligne ; Langage par défaut ; Langage ajouté au projet | Modèle de domaine | 3.1 | test non écrit |
| `universal-text-indexing › Les exclusions et les bornes existantes précèdent la lecture du contenu` | Fichier sensible au contenu textuel ; Suffixe sensible ; Fichier au-delà de la taille maximale ; Fichier à la taille maximale ; Fichier ignoré par `.nexusignore` | Activité, Sécurité et isolation | 1.1, 3.3 | test non écrit |
| `universal-text-indexing › Les fichiers générés connus sont exclus par défaut` | Fichier de verrouillage ; Réinclusion par le projet | Décisions | 3.3 | test non écrit |
| `universal-text-indexing › Les statistiques d'index donnent le nombre de fichiers par langage` | Projet polyglotte ; Projet non prêt | Contrats d'interface | 4.1, 4.2 | test non écrit |
| `universal-text-indexing › Une indexation incrémentale ajoute les fichiers nouvellement reconnus` | Projet indexé avant l'élargissement | Persistance et intégrité | 4.3 | test non écrit |

## Questions ouvertes

Aucune : décisions du mainteneur du 25/12/2026, consignées ci-dessus.
