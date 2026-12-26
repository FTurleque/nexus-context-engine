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
- [Décision] Règle « binaire » : marque UTF-16 en tête → texte UTF-16 ; sinon un octet nul n'importe où → binaire ; sinon UTF-8 strict (`CharsetDecoder` avec `CodingErrorAction.REPORT`) → UTF-8 ; sinon ISO-8859-1, qui décode toute suite d'octets. Un fichier à marque UTF-8 dont la suite est invalide suit BE-0096 : ISO-8859-1. La marque UTF-8 est retirée du texte.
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

- [Décision] `inspect` (CLI JSON, REST `GET /api/v1/projects/{projectId}/index`) : clé ajoutée `filesByLanguage`, objet dont les clés sont les identifiants de langage triés et les valeurs des entiers. Les clés `files`, `symbols`, `relations` sont inchangées. `IndexStatistics` est un record partagé : le rapport d'indexation et l'outil MCP `inspect_index` portent aussi la clé. Rendu humain de la CLI : une ligne par langage.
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

### Conclusions de l'auditeur de sécurité (tâche 1.1)

L'auditeur garde toute la liste du mainteneur et l'étend. La liste appliquée est dans `SensitiveFiles` et, pour le lecteur, dans `docs/developer/indexing-pipeline.md` (« Fichiers sensibles ») :

- comptes et environnement : `_netrc`, `.authinfo`, `.msmtprc`, `.fetchmailrc`, `.passwd-s3fs`, `passwd-s3fs`, `.cvspass`, `.erlang.cookie`, `.envrc`, `.dockerconfigjson`, `sitemanager.xml`, `recentservers.xml`, `filezilla.xml`, `settings-security.xml`, `rclone.conf`, `.rclone.conf` ;
- bases, système et clés : `pgpass.conf`, `htpasswd`, `.htdigest`, `chap-secrets`, `pap-secrets`, `ipsec.secrets`, `shadow`, `gshadow`, `wpa_supplicant.conf`, `password.txt`, `db_password.txt`, `privatekey`, `presharedkey`, `id_ed25519_sk`, `id_ecdsa_sk`, `encrypted_data_bag_secret` ;
- coffres et orchestrateurs : `.vault-token`, `.vault-pass`, `.vault_password`, `.vault_pass.txt`, `vault_pass.txt`, `kubeconfig.yaml`, `kubeconfig.yml`, `k3s.yaml` ;
- noms explicites : `credentials.{csv,toml,yml,yaml,xml,properties,ini,tfrc.json}`, `rootkey.csv`, `secrets.{toml,properties,ini}`, `application-secrets.{yml,yaml}` ;
- suffixes : `.htpasswd`, `.nmconnection`, `.token`, `_credentials.csv`, `_accesskeys.csv`, `.env`, `.publishsettings`, `.jceks`, `.bks`, `.pkcs12`, `.p8`, `.keytab`, `.1pif`, `.private` ;
- variantes accolées : `.env~`, `.env-`, `.env_`, `wp-config.php` en préfixe (`wp-config-sample.php` reste indexé), `*.tfstate.*` ;
- sous un répertoire `secrets`, à toute profondeur, un fichier sans extension ou en `.txt`.

Ajouts de la revue avant fusion :

- [Décision] Copies : chaque règle s'applique au nom, puis à ce nom privé une à une de ses marques de copie, seize au plus. Une marque se retire aussi en début de nom (`Copie de credentials.json`) et juste avant l'extension (`credentials (1).json`).
- [Décision] `*.env.*` ne s'applique pas à un nom qui finit par une extension de code ou de documentation (`vite.env.d.ts`, `docs/process.env.md`). `scan.rules` ne peut pas dépendre de `SourceLanguage`, du package `index` (ARCH-0092) : `SensitiveFiles.CODE_EXTENSIONS` est une liste fermée, dont un test vérifie l'accord avec `SourceLanguage`. Les scripts shell et PowerShell, `.sql` et `.txt` n'y sont pas : ils portent souvent des valeurs, l'exclusion prime. Un nom qui commence par `.env` reste écarté.
- [Décision] Historiques de commandes, configurations d'outils en ligne de commande, `*.agekey`, tout fichier sous `.config/gcloud`, les seuls fichiers de jetons et de profil sous `.azure`, et les noms qui commencent par `credentials`, `secrets`, `application-secrets` ou `kubeconfig`, limités aux extensions de données, hors `*.schema.json`. Sans extension, un mot après `-` n'est retenu que s'il nomme un environnement ; `kubeconfig-*` est toujours écarté, car le mot y nomme un cluster.

Règles : comparaison en minuscules ; `.docker/config.json` par ses deux derniers segments ; aucune négation ne réinclut un fichier sensible ; les fichiers générés sont une liste distincte, réincluable. Les formes que la redaction laisse visibles dans des fichiers indexés sont déclarées dans la même page.

Autres chemins de lecture vérifiés :

- Contexte Git : le diff ne porte que sur des chemins exactement égaux aux candidats, et chaque chemin de diff ou d'historique passe par `ProjectIgnoreMatcher`. `PathFilterGroup` filtre par préfixe : il servait le contenu supprimé d'un répertoire remplacé par un fichier. Le port `GitPathExclusions`, implémenté par la composition root, évite une arête de `context.source.git` vers `scan.rules` (ARCH-0092). `UniversalTextIndexingIntegrationTest#theGitContextIgnoresTheDirectoryThatATargetFileReplaces`, `LocalGitContextSourceProviderTest#historyNeverNamesAFileExcludedFromTheScan`.
- SCIP : un document hors des fichiers scannés est ignoré ; `ScipCodeIndexImporterTest#ignoresADocumentThatNamesAFileLeftOutOfTheScan`.
- MINOS : seuls les fichiers indexés sont admis ; `MinosProjectPathGuardTest#excludesInvalidOrUnknownProviderPaths`.
- JDT LS : il reçoit les seuls fichiers Java rendus par `ProjectScanner`.

### Écart avec BE-0083, à arbitrer

BE-0083 dit que les exclusions intégrées priment et qu'aucune négation ne les réintègre. Les fichiers générés sont donc des exclusions **par défaut**, distinctes des exclusions intégrées, évaluées après les fichiers d'ignore. Les noms `target`, `build`, `out`, `dist`, `coverage` restent dans `BUILT_IN_DIRECTORIES`, mais ne visent plus un fichier ordinaire de ce nom : la décision les décrit comme des répertoires. L'ADR n'est pas modifié.

### Relevé des décodages UTF-8 (tâche 2.3)

`git grep -n "StandardCharsets.UTF_8" core/src/main`, classé :

| Emplacement | Contenu | Décision |
|---|---|---|
| `IndexDocumentPublisher`, `SafeFileIO.readStringNoFollow`, `ContextMaterializationBudget`, `ContextDiscoveryBudget` | fichier du projet | remplacé par `ProjectTextDecoder` |
| `GitWorkingTreeContext` | diff tronqué de plusieurs fichiers | laissé : la règle porte sur un fichier entier ; limite déclarée |
| `SkillFrontmatterParser` | en-tête d'un `SKILL.md`, lu progressivement sous borne | laissé ; limite déclarée |
| `ContextSourceDiscoveryService`, `CanonicalIndexFingerprint` | entrée d'un hash | laissé |
| `JdtStdioSession`, `MinosPayloadReader`, `ScipProtoReader`, `OllamaEmbeddingProvider` | protocole ou format qui impose UTF-8 | laissé |
| `NexusPaths`, `SchemaMigrator`, `LuceneSemanticSearchIndex`, `QueryPolicy` | fichiers et chaînes propres à NEXUS | laissé |

## Erreurs et reprise

- Aucune erreur nouvelle. Un fichier binaire ou mal encodé n'échoue pas l'indexation. Une instruction, une référence ou un skill binaire est écarté du contexte avec un diagnostic.
- L'horloge de la découverte native est suspendue pendant la recherche, la matérialisation et la sélection : de gros fichiers de données ne font plus échouer le contexte. Leur lecture et leur redaction restent bornées par `ContextMaterializationBudget`, qui rend un contexte partiel et un diagnostic. Un candidat trop gros pour le reste du budget d'octets laisse sa place au suivant ; le délai est aussi contrôlé avant chaque redaction de la sélection, qui garde toujours le fragment le mieux classé de chaque catégorie. Aucune borne ne change.
- Faits externes : ARCH-0080 purge quand les sources changent. Avec les scripts et `Dockerfile` en `SOURCE`, la catégorie ne suffit plus : un provider est purgé par un changement dans un langage des fichiers qui portent ses faits (`IndexRepository.findExternalProviderLanguages`, sans schéma nouveau).
- Les bornes existantes échouent comme avant quand le corpus élargi les dépasse (`NEXUS_MAX_INDEX_FILES`, octets totaux) : message inchangé, à documenter dans `docs/developer/indexing-corpus-limits.md` car plus de projets les atteindront.

## Observabilité

Diagnostics agrégés du rapport d'indexation (binaires, générés, sensibles, ISO-8859-1) ; nombres par langage dans `inspect`.

## Performance et mesure

- [Décision] La classification se fait dans la lecture déjà faite pour le SHA-256 : pas de seconde lecture au scan. La lecture d'un binaire s'arrête au bloc de son premier octet nul, et le budget d'octets est débité bloc par bloc : sans cela, un dépôt riche en binaires échouerait sur une borne qui ne concerne que le texte.
- Mesures du 26/12/2026, un poste Windows 10 (16 processeurs, JDK 21.0.12.1), trois tours alternés avant (`4c104080`) et après, profil `ci` :

  | Mesure | Avant | Après |
  |---|---|---|
  | Scanner, 2 000 petits fichiers (`scanMs`) | 18 489, 17 315, 16 111 | 16 887, 15 562, 15 747 |
  | Indexation de 2 000 fichiers (`indexDurationMs`) | 155 292, 135 306, 129 218 | 123 235, 121 256, 132 509 |
  | Tas vivant au pic (Mio, seuil 48) | 20,5 ; 21,2 ; 21,0 | 19,6 ; 20,3 ; 21,4 |
  | Dépôt NEXUS, même arbre : fichiers | 917 | 1 136 |
  | Dépôt NEXUS : durée d'indexation (ms) | 103 590, 102 582, 104 415 | 111 862, 119 712, 117 802 |
  | Dépôt NEXUS : SQLite (octets) | 11 620 352 | 11 825 152 |
  | Dépôt NEXUS : Lucene (octets) | 4 075 097 | 4 606 618 |

  À corpus égal, aucun ralentissement. Sur le dépôt, 24 % de fichiers en plus coûtent 13 % de durée (médianes) et 5 % de taille d'index.
- Seuils sur ce poste : le tas passe. Le scanner dépasse son budget de 5 000 ms et `NativeContextDiscoveryBudgetBenchmarkTest` son délai de 15 000 ms, avant comme après : ouvrir un fichier coûte ici environ 8 ms. [Décision] La preuve de ces deux budgets est celle des workflows « Scanner Corpus Benchmark » et « Scale Benchmark » de la PR. Aucun budget n'est modifié.
- Corpus de référence de la recherche, avant (`4c104080`) puis après, aux mêmes requêtes :

  | Famille | P@3 | R@3 | MRR@3 | nDCG@3 | R@10 | nDCG@10 |
  |---|---|---|---|---|---|---|
  | identifiant-exact | 0,400 → 0,400 | 1,000 → 1,000 | 0,950 → 0,900 | 0,963 → 0,926 | 1,000 → 1,000 | 0,963 → 0,926 |
  | langage-naturel-anglais | 0,233 → 0,233 | 0,175 → 0,175 | 0,600 → 0,550 | 0,311 → 0,294 | 0,300 → 0,300 | 0,326 → 0,312 |
  | langage-naturel-francais | 0,367 → 0,367 | 0,311 → 0,311 | 0,583 → 0,583 | 0,432 → 0,432 | 0,599 → 0,599 | 0,516 → 0,516 |
  | fichier-hors-java-et-markdown | 0,033 → 0,233 | 0,100 → 0,600 | 0,050 → 0,483 | 0,063 → 0,513 | 0,100 → 0,700 | 0,063 → 0,549 |
  | contenu-au-dela-de-la-fenetre | 0,167 → 0,133 | 0,325 → 0,225 | 0,250 → 0,200 | 0,243 → 0,179 | 0,508 → 0,408 | 0,305 → 0,251 |
  | ensemble | 0,240 → 0,273 | 0,382 → 0,462 | 0,487 → 0,543 | 0,402 → 0,469 | 0,501 → 0,601 | 0,435 → 0,511 |

  [Décision] L'écart de quatre familles est accepté dans ce change : il est consigné ici, et aucune valeur de la référence n'est abaissée (pilote, 26/12/2026). Trois l'étaient déjà sur le point de départ, et `identifiant-exact` le devient. Cause : des fichiers nouvellement indexés passent devant le fichier jugé pertinent, par exemple `docker-compose.yml.template` devant la classe qui déclare une variable. Une page (`indexing-pipeline.md`, rang 10 → 11) descend parce qu'elle s'est allongée. Seules les lignes en hausse de `fichier-hors-java-et-markdown` et d'`ensemble` sont relevées dans la référence. Le classement et les jugements ne changent pas dans ce change.
- Qualification sémantique réelle : volume du corpus `full` de 2 872 904 à 2 887 573 caractères, plafond 2 900 000, après exclusion de `.claude/agent-memory/` et du runbook de baseline de l'itération 16. La spec, une fois archivée, ajoutera au plus 12 000 caractères, la part comptée par fichier ; le tableau de traçabilité n'ajoute rien, sa page dépassant déjà cette part. BE-0097 garde le volume du corpus `full` ; `FULL_EMBEDDING_CHARS_BUDGET` (`RealSemanticBenchmarkCorpus.java:79`) le vérifie à chaque build (tâche 5.3).

## Compatibilité, migration et retour arrière

- Montée depuis une version publiée : la migration V027, livrée avec `redaction-formats-de-configuration`, remet les projets à `NOT_INDEXED`. Il faut réindexer chaque projet ; cette indexation ajoute aussi les fichiers. Annoncé en note de version. Sur un projet `READY` déjà passé par V027, une indexation incrémentale suffit.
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
| `universal-text-indexing › Tout fichier texte non exclu est indexé quelle que soit son extension` | Extension hors de la liste historique ; Fichier sans extension ; Extension inconnue ; Fichier servi en contexte ; Script d'un skill | Séquence, Activité | 3.1, 3.2 | `ProjectScannerTest#indexesEveryTextFileAndNamesItsLanguageAndCategory`, `ScanWideningIncrementalIndexingTest` (recherche dans `ci.yml`), `UniversalTextIndexingIntegrationTest#aScriptIsFoundByItsContentAndServedInContext`, `#aSkillScriptIsIndexedButNotSearchable` |
| `universal-text-indexing › Un fichier binaire n'est pas indexé` | Image ; Diagnostic agrégé ; Texte UTF-16 avec marque d'ordre d'octets ; Texte UTF-32 avec marque d'ordre d'octets ; Instruction binaire | Modèle de domaine, Activité | 2.1, 2.2, 3.2 | `ProjectScannerTest#countsBinaryFilesInOneDiagnosticWithoutNamingThem`, `#aBinaryFileOnlyConsumesTheBytesReadBeforeItsFirstNullByte`, `ProjectTextDecoderTest`, `UniversalTextIndexingIntegrationTest#aFileServesInContextTheTextThatWasIndexed`, `#anUnreadableInstructionIsReportedWithoutFailingTheContext` |
| `universal-text-indexing › Le texte est décodé par une règle fixe` | UTF-8 valide ; Octets non UTF-8 ; Marque UTF-8 suivie d'octets invalides ; Même contenu à l'indexation et en contexte | Composants, Modèle de domaine | 2.1, 2.2, 2.3 | `ProjectTextDecoderTest`, `ProjectScannerTest#indexesUtf16WithItsMarkAndReportsFilesDecodedAsLatin1`, `UniversalTextIndexingIntegrationTest#aFileServesInContextTheTextThatWasIndexed`, `ContextFragmentFactoryFileWindowsTest#aFileThatBecameBinaryAfterItsIndexingIsRefused` |
| `universal-text-indexing › Le langage d'un fichier vient d'une règle fermée` | Extension connue ; Nom de fichier exact ; Interpréteur de première ligne ; Langage par défaut ; Langage ajouté au projet | Modèle de domaine | 3.1 | `SourceLanguageTest`, `MultiLanguageIndexingIntegrationTest` (`go` dans les langages du projet) |
| `universal-text-indexing › Les exclusions et les bornes existantes précèdent la lecture du contenu` | Fichier sensible au contenu textuel ; Suffixe sensible ; Copie d'un fichier sensible ; Fichier au-delà de la taille maximale ; Fichier à la taille maximale ; Fichier ignoré par `.nexusignore` | Activité, Sécurité et isolation | 1.1, 3.3 | `ProjectScannerTest#neverOpensAnExcludedFile`, `SensitiveFilesTest`, `ProjectScannerTest#aBinaryFileIsDebitedBlockByBlock`, `ProjectIgnoreMatcherBuiltInExclusionTest#buildOutputNamesExcludeDirectoriesButNotOrdinaryFiles` |
| `universal-text-indexing › Le contexte Git applique les exclusions du scan` | Répertoire remplacé par un fichier ; Fichier exclu dans l'historique | Sécurité et isolation | 3.3 | `UniversalTextIndexingIntegrationTest#theGitContextIgnoresTheDirectoryThatATargetFileReplaces`, `LocalGitContextSourceProviderTest#historyNeverNamesAFileExcludedFromTheScan` |
| `universal-text-indexing › Les fichiers générés connus sont exclus par défaut` | Fichier de verrouillage ; Réinclusion par le projet | Décisions | 3.3 | `ProjectIgnoreMatcherGeneratedFileTest`, `ProjectScannerTest#aProjectReincludesAGeneratedFileWithANegation`, `#countsGeneratedFilesInOneDiagnosticWithoutNamingThem` |
| `universal-text-indexing › Les statistiques d'index donnent le nombre de fichiers par langage` | Projet polyglotte ; Projet non prêt | Contrats d'interface | 4.1, 4.2 | `CliOutputParityTest#inspectGivesTheNumberOfFilesByLanguageSortedByLanguage`, `#inspectRefusesAProjectThatIsNotReady`, `NexusRestOutputParityTest#indexStatisticsGiveTheNumberOfFilesByLanguage`, `NexusMcpOutputParityTest#indexToolsMatchThePublicContract`, `SqliteFileStatisticsTest` |
| `universal-text-indexing › Une indexation incrémentale ajoute les fichiers nouvellement reconnus` | Projet indexé avant l'élargissement | Persistance et intégrité | 4.3 | `ScanWideningIncrementalIndexingTest#anIncrementalIndexingAddsNewlyRecognizedFilesAndARebuildGoesBack` |

Ces lignes entrent dans `docs/developer/openspec-traceability.md` à la synchronisation de la spec : le contrat documentaire refuse une section de matrice dont la capacité n'est pas dans `openspec/specs/`.

## Questions ouvertes

Aucune : décisions du mainteneur du 25/12/2026, consignées ci-dessus.
