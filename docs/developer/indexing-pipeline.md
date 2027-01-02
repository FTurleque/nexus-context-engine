# Pipeline d'indexation locale

Ce chapitre décrit le pipeline d'indexation actuellement implémenté et validé.

## 1. Objectif

Transformer un repository local multi-langage en deux représentations complémentaires :

```text
SQLite
→ source de vérité structurelle

Lucene
→ index de recherche dérivé et reconstructible
```

L'indexation reste locale, incrémentale, idempotente et capable de propager les suppressions.

## 2. Séquence complète

```mermaid
sequenceDiagram
    actor User as Utilisateur
    participant CLI as NexusCli
    participant SVC as ProjectIndexingService
    participant Repo as ProjectRepository
    participant Scanner as ProjectScanner
    participant Ignore as ProjectIgnoreMatcher (scan.rules)
    participant Hash as FileHasher
    participant Analyzer as LanguageAnalyzer(s)
    participant SQLite as IndexRepository / SQLite
    participant Lucene as SearchIndex / Lucene

    User->>CLI: nexus index project
    CLI->>SVC: index(projectId)
    SVC->>Repo: findById(projectId)
    SVC->>SQLite: findFiles(projectId)
    SQLite-->>SVC: fichiers connus + SHA-256

    SVC->>Scanner: scan(rootPath)
    Scanner->>Ignore: appliquer ignore rules
    Scanner->>Hash: SHA-256
    Scanner-->>SVC: ScannedFile[]

    SVC->>Lucene: openSession (un writer par index dérivé)
    SVC->>SQLite: openWriteSession

    loop fichier nouveau ou modifié
        SVC->>Analyzer: analyze(projectRoot, file) si un analyseur structurel le supporte
        Analyzer-->>SVC: AnalysisResult
        opt lot de 128 fichiers ou 16 MiB atteint
            SVC->>Lucene: applyChanges du lot, sans commit
            SVC->>SQLite: stage(analyses du lot), courte transaction
        end
    end

    SVC->>Lucene: commit unique (ou rollback si échec)
    SVC->>SQLite: publish (faits canoniques + génération), une transaction
    SVC->>Scanner: scan de contrôle de cohérence
    SVC->>Repo: status READY + lastIndexedAt
    SVC-->>CLI: IndexingReport
```

La barrière de publication enchaîne dans cet ordre : commit des index Lucene, publication canonique (qui incrémente la génération), scan de contrôle, puis `READY`. Rien n'est servi avant `READY` : un échec avant le commit Lucene laisse la génération, les faits canoniques et les index dérivés précédents intacts ; un échec après laisse le projet `FAILED`, reconstruit au prochain passage. Un fichier refusé par son analyseur ou une entrée illisible n'arrête pas l'indexation ([§ 8](#refus-danalyse-et-entrées-illisibles)). Voir [§ 9](#9-coûts-mesurés-du-pipeline).

## 3. Enregistrement d'un projet

La commande :

```powershell
.\mvnw.cmd -q -pl core exec:java "-Dexec.args=project add C:\src\my-project my-project"
```

passe par `ProjectRegistry`.

Le projet possède un UUID métier durable :

```text
ProjectDescriptor
├── id : UUID
├── name
├── rootPath
├── sourceType
├── languages
├── technologies
├── lastIndexedAt
└── indexStatus
```

La racine réelle du projet est canonisée avec `toRealPath()` afin d'éviter d'enregistrer deux fois le même repository via des chemins équivalents.

## 4. `NEXUS_HOME`

`NexusPaths` centralise les données locales.

La variable :

```powershell
$env:NEXUS_HOME = "N:\nexus-data"
```

permet de déplacer le stockage.

Le self-smoke utilise :

```text
target/nexus-self-smoke-home
```

pour isoler les données de validation.

Conceptuellement :

```text
NEXUS_HOME/
├── base SQLite
└── index Lucene par UUID projet
```

Toujours utiliser `NexusPaths` pour résoudre ces emplacements.

## 5. Scan du filesystem

`ProjectScanner.scan(Path projectRoot)` :

1. construit un `ProjectPathGuard` sur la racine réelle ;
2. initialise `ProjectIgnoreMatcher` ;
3. parcourt l'arbre avec `Files.walkFileTree` sans suivre les liens symboliques ;
4. par `ProjectScanVisitor`, applique les exclusions, refuse liens symboliques et entrées non régulières, puis applique les bornes de nombre, de taille et de volume, avant toute ouverture ;
5. lit chaque fichier une fois, par blocs, pour son SHA-256 et sa nature ; la lecture d'un binaire s'arrête au bloc du premier octet nul, et chaque bloc lu est débité du volume total ;
6. donne un langage par `SourceLanguage`, `text` à défaut, et une `FileCategory` ;
7. écarte une entrée dont le système refuse l'accès, avec un diagnostic ([refus et entrées illisibles](#refus-danalyse-et-entrées-illisibles)) ;
8. trie les fichiers par chemin repository canonique, puis les diagnostics d'entrée par chemin et par code, et ajoute les agrégats (binaires, générés, sensibles, ISO-8859-1).

Tout fichier texte est retenu : ni l'extension ni le langage ne filtrent. Règle de décodage, langages et catégories : [multi-language.md](multi-language.md#openspec-universal-text-indexing).

Vue de composants (organigramme à sous-graphes) — qui décide qu'un fichier est du texte, et qui le décode ?

```mermaid
flowchart LR
    subgraph indexation["Projets et indexation"]
        scanner["ProjectScanner"]
        registry["SourceLanguage"]
        publisher["IndexDocumentPublisher"]
    end
    subgraph securite["Sécurité"]
        ignore["ProjectIgnoreMatcher et SensitiveFiles"]
        fileio["SafeFileIO"]
        decoder["ProjectTextDecoder"]
    end
    subgraph contexte["Contexte"]
        factory["ContextFragmentFactory"]
    end
    scanner --> ignore
    scanner --> registry
    scanner -->|texte ou binaire| decoder
    publisher -->|décodage de l'instantané| decoder
    factory -->|texte du fragment| decoder
    fileio -->|décodage| decoder
```

Vue d'activité (organigramme, adaptation UML) — dans quel ordre le scanner décide-t-il d'indexer un fichier ?

```mermaid
flowchart TD
    A["entrée visitée"] --> B{"budget d'entrées dépassé ?"}
    B -- oui --> Z["échec du scan"]
    B -- non --> C{"exclue, ignorée, sensible ou générée ?"}
    C -- oui --> X["écartée, jamais ouverte"]
    C -- non --> D{"lien symbolique ou entrée non régulière ?"}
    D -- oui --> X2["écartée avec diagnostic"]
    D -- non --> E{"taille > maximum ?"}
    E -- oui --> X3["écartée avec diagnostic de taille"]
    E -- non --> F["lecture par blocs : SHA-256 et nature du contenu"]
    F -- "accès refusé" --> X5["écartée, comptée, INDEX_ENTRY_UNREADABLE"]
    F -- "autre erreur de lecture" --> Z
    F --> V{"volume total dépassé ?"}
    V -- oui --> Z
    V -- non --> G{"binaire ?"}
    G -- oui --> X4["écartée, comptée"]
    G -- non --> H["langage : nom, extension, première ligne, sinon text"]
    H --> I["fichier retenu"]
```

Chaque `ScannedFile` contient notamment :

```text
absolutePath
relativePath
language
sizeBytes
contentHash
modifiedAt
estimatedTokens
category
```

### Catégories

`FileCategory` définit actuellement :

```text
SOURCE
TEST
RESOURCE
DOCUMENTATION
INSTRUCTION
AGENT_PROFILE
SKILL
OTHER
```

Les règles d'attribution sont dans [multi-language.md](multi-language.md#langage).

## 6. Règles d'exclusion et sécurité filesystem

`ProjectIgnoreMatcher` réutilise JGit pour la sémantique des patterns.

Sources :

- `.gitignore` ;
- `.nexusignore` ;
- règles imbriquées avec leur scope ;
- exclusions intégrées de sécurité, contenus générés et worktrees d'outils.

Les exclusions intégrées s'appliquent avant les fichiers d'ignore et sans configuration :

- répertoires d'un segment, à toute profondeur et sans tenir compte de la casse : `.git`, `.idea`, `.gradle`, `.nexus`, `.aws`, `.ssh`, `.gnupg`, `.kube`, `.secrets`, `target`, `build`, `out`, `node_modules`, `dist`, `coverage`. Un fichier ordinaire nommé `target`, `build`, `out`, `dist` ou `coverage` n'est pas un répertoire de sortie : un script `build` reste indexé ;
- suites de segments consécutifs, à toute profondeur et sans tenir compte de la casse : `.claude/worktrees` (worktrees Git de Claude Code, copies complètes du dépôt), décidée par [BE-0083](../architecture/adr/BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md). Le reste de `.claude/` (skills, agents, règles) reste indexé, de même que `docs/worktrees/` ou `.claude/worktrees-notes.md` ;
- fichiers sensibles, listés ci-dessous.

### Fichiers sensibles

Le chemin seul décide, sans tenir compte de la casse et à toute profondeur : le fichier n'est jamais ouvert. `SensitiveFiles` porte cette liste.

| Forme | Entrées |
|---|---|
| Comptes et environnement | `.env`, `.envrc`, `.npmrc`, `.pypirc`, `.netrc`, `_netrc`, `.authinfo`, `.git-credentials`, `.cvspass`, `.dockercfg`, `.dockerconfigjson`, `.docker/config.json`, `.msmtprc`, `.fetchmailrc`, `.erlang.cookie`, `rclone.conf`, `.rclone.conf`, `.s3cfg`, `.boto`, `.terraformrc`, `terraform.rc`, `.passwd-s3fs`, `passwd-s3fs`, `sitemanager.xml`, `recentservers.xml`, `filezilla.xml`, `settings-security.xml` |
| Clés | `id_rsa`, `id_dsa`, `id_ecdsa`, `id_ecdsa_sk`, `id_ed25519`, `id_ed25519_sk`, `privatekey`, `presharedkey`, `encrypted_data_bag_secret`, `key.properties` |
| Bases et système | `.pgpass`, `pgpass.conf`, `.my.cnf`, `.mylogin.cnf`, `htpasswd`, `.htdigest`, `shadow`, `gshadow`, `chap-secrets`, `pap-secrets`, `ipsec.secrets`, `wpa_supplicant.conf`, `password.txt`, `db_password.txt` ; `password`, `passwords`, `pwd`, `token` et `tokens`, sans extension ou en `.txt` ou `.csv` ; `passwords` et `secret` en `json`, `yml`, `yaml`, `toml`, `ini`, `properties`, `xml`, `csv`, `conf` ou `txt` ; `client_secret*.json` ; `*-credentials.json` et `*_credentials.json` |
| Historiques | `.bash_history`, `.zsh_history`, `.sh_history`, `.psql_history`, `.mysql_history`, `.python_history`, `.rediscli_history`, `fish_history`, `.sqlite_history`, `.node_repl_history`, `.irb_history` |
| Coffres et orchestrateurs | `.vault_pass`, `.vault-pass`, `.vault_password`, `.vault_pass.txt`, `vault_pass.txt`, `.vault-token`, `kubeconfig`, `k3s.yaml` |
| Noms explicites | `credentials`, `rootkey.csv`, `application_default_credentials.json`, `service-account.json`, `local.settings.json` ; `credentials`, `secrets`, `application-secrets` ou `kubeconfig` suivi de `-`, `.` ou `_`, avec une extension `json`, `yml`, `yaml`, `toml`, `ini`, `properties`, `xml`, `csv`, `conf` ou `txt`, sauf `*.schema.json` ; sans extension, après `_`, ou après `-` quand un mot est un environnement (`secrets-prod`, mais pas `credentials-store`) ; `kubeconfig-*` toujours |
| Suffixes | `.pem`, `.key`, `.p8`, `.p12`, `.pfx`, `.pkcs12`, `.jks`, `.jceks`, `.bks`, `.keystore`, `.keytab`, `.kdbx`, `.1pif`, `.ppk`, `.private`, `.agekey`, `.tfstate`, `.tfvars`, `.tfvars.json`, `.env`, `.token`, `.htpasswd`, `.kubeconfig`, `.ovpn`, `.nmconnection`, `.publishsettings`, `_credentials.csv`, `_accesskeys.csv` |
| Variantes accolées | `*.env.*`, `.env~*`, `.env-*`, `.env_*`, `wp-config.php*`, `*.tfstate.*` |
| Répertoires | tout fichier sous `.config/gcloud` ; sous `.azure`, `accessTokens.json`, `azureProfile.json`, `AzureRmContext*`, `TokenCache.dat`, `config`, `msal_token_cache*`, `service_principal_entries*`, `*.cache` et `*.bin` ; `.config/gh/hosts.yml` ; sous `secrets`, un fichier sans extension ou en `.txt`, `.password`, `.secret`, `.token` ou `.pass` |

`*.env.*` ne vise pas un nom qui finit par une extension de code ou de documentation (`vite.env.d.ts`, `process.env.md`) ; un script shell, un `.sql` ou un `.txt` reste écarté, comme tout nom qui commence par `.env`.

Une copie suit la règle de son original. Sont retirés en fin de nom ou juste avant l'extension, seize fois au plus :

- `~`, `-`, `#…#`, un numéro, une date, ` (n)` ;
- après `.`, `_`, `-` ou une espace, avec un numéro facultatif : `bak`, `backup`, `old`, `orig`, `original`, `save`, `sav`, `swp`, `swo`, `tmp`, `copy`, `copie`, `disabled`, `rpmsave`, `rpmnew`, `dpkg-old`, `dpkg-dist` (`.pgpass - Copie`, `credentials (1).json`) ; avant le nom, `Copie de ` et `copy of `.

Le rapport d'indexation donne le nombre de fichiers sensibles écartés, sans nom ni chemin.

**Restent indexés, avec une valeur que la redaction peut laisser visible** : `auth.json` (`bearer` de Composer), `settings.xml` (`<passphrase>`), toute clé au nom non sensible sous `data` ou `stringData` d'un Secret Kubernetes, une clé entourée d'espaces insécables, `.yarnrc.yml` (`npmAuthIdent`), `NuGet.Config`, `pip.conf`, `.curlrc`, `wg0.conf` (`PresharedKey`), `unattend.xml`, `*.jwk`, `keys.txt` (clé `age`) et une constante PHP `define('DB_PASSWORD', …)`. Écarter ces fichiers par `.nexusignore`. Une racine de projet elle-même nommée `.kube` ou `.aws` n'est pas reconnue : seul le chemin sous la racine compte.

Le contexte Git applique ces mêmes exclusions aux diffs et aux chemins de l'historique.

### Fichiers générés

Sont exclus par défaut `package-lock.json`, `npm-shrinkwrap.json`, `yarn.lock`, `pnpm-lock.yaml`, `Cargo.lock`, `poetry.lock`, `Pipfile.lock`, `composer.lock`, `Gemfile.lock`, `go.sum`, `*.min.js`, `*.min.css` et `*.map`. Une négation dans `.nexusignore`, par exemple `!package-lock.json`, réinclut le fichier ; une négation dans `.gitignore` ne le fait pas.

### Négation

La négation est supportée dans les fichiers d'ignore :

```gitignore
*.generated.java
!important.generated.java
```

Elle ne réintègre jamais un chemin d'une exclusion intégrée : `!.claude/worktrees/` dans un `.nexusignore` reste sans effet, de même que `!prod.tfvars`.

Les liens symboliques et entrées non régulières sont refusés pour les fichiers indexables. Les chemins retenus sont revalidés par `ProjectPathGuard` avant hash et lecture.

## 7. Détection incrémentale par SHA-256

Pour chaque chemin fonctionnel `(projectId, relativePath)` :

```text
même SHA-256, même langage et même catégorie
→ inchangé
→ pas de nouvelle analyse structurelle

SHA-256, langage ou catégorie différent
→ modifié
→ nouvelle analyse

chemin ancien absent du scan, ou devenu illisible
→ supprimé
→ suppression SQLite + Lucene
```

Le self-smoke valide qu'une seconde indexation sans modification retourne :

```text
0 modifié
0 supprimé
```

`IndexedFile.differsFrom` porte cette règle pour l'indexation et pour la vérification de fraîcheur.

Un projet en cours d'indexation passe par `INDEXING`. Une défaillance du projet entier le positionne en `FAILED` ; un état non `READY` impose ensuite une reconstruction cohérente avant que recherche et contexte ne soient servis.

## 8. Analyse structurelle embarquée

Le contrat commun reste :

```java
public interface LanguageAnalyzer {
    boolean supports(Path file);
    AnalysisResult analyze(Path projectRoot, Path file) throws IOException;
}
```

Les analyseurs embarqués actuellement composés par `NexusApplication` sont :

- `JavaParserLanguageAnalyzer` pour Java ;
- `MarkdownLanguageAnalyzer` pour Markdown.

JavaParser est configuré explicitement au niveau Java 21. Les autres fichiers texte restent indexés lexicalement et peuvent recevoir une intelligence structurelle externe, notamment via SCIP. L'analyse Java profonde par JDT Language Server est un provider optionnel distinct et n'est activée que par configuration explicite.

### UML du modèle d'analyse

```mermaid
classDiagram
    class LanguageAnalyzer {
        <<interface>>
        +supports(Path file) boolean
        +analyze(Path projectRoot, Path file) AnalysisResult
    }

    class JavaParserLanguageAnalyzer
    class MarkdownLanguageAnalyzer

    class AnalysisResult {
        +List~CodeSymbol~ symbols
        +List~SymbolRelation~ relations
    }

    class CodeSymbol {
        +SymbolKind kind
        +String name
        +String qualifiedName
        +String signature
        +int startLine
        +int endLine
    }

    class SymbolRelation {
        +RelationKind kind
        +String source
        +String target
    }

    LanguageAnalyzer <|.. JavaParserLanguageAnalyzer
    LanguageAnalyzer <|.. MarkdownLanguageAnalyzer
    JavaParserLanguageAnalyzer --> AnalysisResult
    MarkdownLanguageAnalyzer --> AnalysisResult
    AnalysisResult --> CodeSymbol
    AnalysisResult --> SymbolRelation
```

### Refus d'analyse et entrées illisibles

Un seul fichier ne fait pas échouer l'indexation. Quatre natures d'échec se distinguent :

| Nature | Reconnue à | Sort |
|---|---|---|
| Refus d'analyse : syntaxe invalide, trop de symboles ou d'imports, imbrication qui épuise la pile | `AnalysisRefusedException` | fichier gardé dans l'index lexical, sans symbole ni relation, avec `INDEX_ANALYSIS_REFUSED` ; projet `READY` |
| Refus d'accès | `AccessDeniedException` sur l'entrée elle-même ; sous POSIX, un répertoire listé mais non traversable ; sous Windows, une `FileSystemException` simple à l'ouverture du contenu d'un fichier, par exemple un fichier ouvert sans partage | entrée écartée et comptée, avec `INDEX_ENTRY_UNREADABLE` ; projet `READY` |
| Dépassement d'une borne du corpus | `ScanBudgetExceededException`, « Corpus d'indexation trop volumineux » | projet `FAILED` |
| Erreur réelle ou arbre qui change : racine illisible ou non traversable, fichier d'ignore illisible, erreur de lecture, région verrouillée, scans différents | toute autre `IOException`, ou une `Error` de la JVM, relancée telle quelle | projet `FAILED` ; `ProjectReadException` nomme le chemin relatif |

- `UnreadableEntryPolicy` décide du refus d'accès. Hors de l'ouverture d'un fichier sous Windows, une `FileSystemException` simple peut signaler un manque de descripteurs ou une panne du disque : elle reste un échec. `ProjectPathGuard` signale ses propres refus par `UnsafeProjectPathException`, qu'`INDEX_ENTRY_UNSAFE` rapporte. Le refus d'un répertoire au-dessus du projet reste aussi un échec, pour ne pas vider l'index.
- Les règles d'exclusion passent avant : une entrée ignorée et illisible ne donne aucun diagnostic. Elle compte dans la borne d'entrées, comme les autres.
- Un fichier d'ignore illisible fait échouer l'indexation : continuer sans ses règles pourrait indexer un fichier exclu.
- Un fichier indexé devenu illisible est retiré comme un fichier supprimé. `INDEX_UNREADABLE_REMOVED` donne l'entrée et le nombre de fichiers retirés, une seule fois ; `INDEX_ENTRY_UNREADABLE` revient à chaque indexation. Le retour des droits suffit à les réindexer.
- `INDEX_ANALYSIS_REFUSED` apparaît quand le fichier est nouveau, modifié ou reconstruit, donc pas à l'indexation suivante s'il n'a pas changé, même si l'index sémantique seul est reconstruit. L'index est le même en incrémental et en reconstruction.
- La relecture d'un fichier à la publication reste stricte : un accès perdu après le premier scan fait échouer l'indexation.
- La CLI et le journal nomment le fichier dont la lecture échoue. REST et MCP rendent une erreur interne avec un identifiant de corrélation, sans nom de fichier : le journal du serveur le donne.
- Un fichier est identifié, classé et signalé par son chemin parcouru, auquel s'appliquent les règles d'ignore du projet. Derrière une jonction Windows interne au projet, le chemin réel contrôlé sert aux seules lectures : le même contenu donne deux entrées. Les exclusions intégrées et les fichiers sensibles se jugent sur les deux chemins.
- Une jonction qui ne mène à aucun répertoire, dont la cible est hors du projet, ou contient un répertoire déjà traversé pour l'atteindre, est écartée seule avec `INDEX_ENTRY_UNSAFE`.
- L'analyseur Java initialise les classes de JavaParser sur un source interne avant son premier fichier : une classe dont l'initialisation épuise la pile resterait inutilisable jusqu'à l'arrêt de la JVM.

Vue d'activité (organigramme, adaptation UML) — quel sort pour une entrée que le système refuse ?

```mermaid
flowchart TD
    A["échec signalé sur une entrée"] --> R{"racine du projet ?"}
    R -- oui --> Z["échec : projet FAILED"]
    R -- non --> B{"borne d'entrées dépassée ?"}
    B -- oui --> Z
    B -- non --> I{"ignorée par les règles d'exclusion ?"}
    I -- oui --> S["écartée par la règle d'exclusion, sans diagnostic d'illisibilité"]
    I -- non --> P{"refus d'accès ?"}
    P -- non --> Z
    P -- oui --> E["écartée, comptée, INDEX_ENTRY_UNREADABLE"]
    E --> X{"couvre des fichiers déjà indexés ?"}
    X -- oui --> D["retirés, INDEX_UNREADABLE_REMOVED"]
    X -- non --> F["suite du scan"]
    D --> F
```

Vue UML de séquence — quel échec reste local, lequel arrête le projet ?

```mermaid
sequenceDiagram
    participant S as ProjectIndexingService
    participant N as ProjectScanner
    participant P as IndexDocumentPublisher
    participant A as JavaParserLanguageAnalyzer
    participant Q as SQLite et Lucene

    S->>N: scanWithDiagnostics(racine)
    alt racine illisible, borne dépassée, fichier d'ignore illisible ou erreur de lecture
        N-->>S: IOException
        S->>Q: état FAILED
    else entrées illisibles écartées
        N-->>S: fichiers lisibles et diagnostics
        S->>Q: fichiers indexés
        S->>S: INDEX_UNREADABLE_REMOVED pour ceux qu'une entrée illisible couvre
        loop chaque fichier modifié
            P->>A: analyze(contenu)
            alt analyse acceptée
                A-->>P: symboles et relations
            else syntaxe, borne ou imbrication
                A-->>P: AnalysisRefusedException
                P->>P: analyse vide et INDEX_ANALYSIS_REFUSED
            end
            P->>Q: document lexical et analyse
        end
        S->>N: second scan
        alt fingerprint différent
            S->>Q: état FAILED
        else fingerprint identique
            S->>Q: état READY
        end
    end
```

Exigences : `project-indexing-pipeline › Un fichier refusé par son analyseur reste indexé sans symboles`, `› Une entrée illisible est écartée sans arrêter l'indexation`, `› Un fichier indexé devenu illisible est retiré avec un diagnostic`, `› Une défaillance du projet entier reste un échec d'indexation` ; `project-indexing-exclusions › Une entrée ignorée et illisible n'est pas signalée`.

### Diagnostics d'indexation

Un diagnostic est un `IndexingDiagnostic` typé dans tout le cœur. `PublicOutputProjection` le rend seule en texte, `<code>: <message>[ : <chemin relatif>][ (<détail>)]`, le même en CLI, REST et MCP.

| Code | Origine | Chemin |
|---|---|---|
| `INDEX_ENTRY_SYMLINK` | lien symbolique | oui |
| `INDEX_ENTRY_NOT_REGULAR` | entrée non régulière | oui |
| `INDEX_ENTRY_UNSAFE` | refus de `ProjectPathGuard`, ou répertoire redirigé hors du projet, vers un ancêtre ou vers une cible absente | oui |
| `INDEX_FILE_TOO_LARGE` | taille au-delà de la limite | oui |
| `INDEX_FILES_BINARY`, `INDEX_FILES_LATIN1`, `INDEX_FILES_GENERATED`, `INDEX_FILES_SENSITIVE` | agrégats du scan | non |
| `INDEX_ENTRY_UNREADABLE` | refus d'accès | oui |
| `INDEX_UNREADABLE_REMOVED` | fichiers indexés retirés | oui |
| `INDEX_ANALYSIS_REFUSED` | refus de l'analyseur | oui |
| `INDEX_SUPERTYPE_LIMIT`, `INDEX_REDACTION_LIMIT`, `INDEX_SEMANTIC_SEGMENT_LIMIT` | supertype omis, valeur sensible hors borne, segments sémantiques hors borne | oui |
| `INDEX_EXTERNAL_IMPORT`, `INDEX_EXTERNAL_PROVIDER` | durée et volume d'un import ou d'un fournisseur | non |
| `INDEX_EXTERNAL_INVALIDATED` | faits externes invalidés | non |

Un rapport détaille au plus 1 000 diagnostics par code (`IndexingDiagnostic.MAX_DETAILED_PER_CODE`), les premiers dans son ordre. Il finit par le nombre des autres, avec le même code : `INDEX_ENTRY_SYMLINK: autres diagnostics non détaillés : 12`.

Vue de composants (organigramme à sous-graphes) — qui produit un diagnostic et qui le rend ?

```mermaid
flowchart LR
    subgraph indexation["Projets et indexation"]
        service["ProjectIndexingService"]
        scanner["ProjectScanner"]
        visitor["ProjectScanVisitor"]
        policy["UnreadableEntryPolicy"]
        publisher["IndexDocumentPublisher"]
        java["JavaParserLanguageAnalyzer"]
        external["ExternalCodeIntelligenceRefresher"]
        semantic["SemanticIndexing.Session"]
        report["IndexingReport"]
    end
    subgraph sortie["Sécurité et sortie publique"]
        projection["PublicOutputProjection"]
        diagnostics["PublicDiagnosticPolicy"]
    end
    service --> scanner
    scanner --> visitor
    visitor --> policy
    service --> publisher
    publisher --> java
    publisher --> semantic
    service --> external
    service -->|diagnostics typés| report
    projection -->|lit| report
    projection -->|filtre le texte| diagnostics
```

Vue UML de classes — quels contrats portent les diagnostics ?

```mermaid
classDiagram
    class IndexingDiagnostic {
        <<record>>
        +String code
        +String message
        +String repositoryPath
        +String detail
    }
    class ProjectScanResult {
        <<record>>
        +List~ScannedFile~ files
        +int skippedFiles
        +List~IndexingDiagnostic~ diagnostics
    }
    class IndexingReport {
        <<record>>
        +int skippedFiles
        +List~IndexingDiagnostic~ diagnostics
    }
    class SemanticIndexingSession {
        <<interface>>
        +applyChanges(documents, removedPaths) List~IndexingDiagnostic~
    }
    class AnalysisRefusedException {
        +String reason
    }
    class IndexedFile {
        <<record>>
        +differsFrom(ScannedFile) boolean
    }
    class IndexFreshness {
        <<record>>
        +compare(scanned, indexed, date) IndexFreshness
    }
    ProjectScanResult *-- IndexingDiagnostic
    IndexingReport *-- IndexingDiagnostic
    SemanticIndexingSession ..> IndexingDiagnostic
    IndexFreshness ..> IndexedFile
    AnalysisRefusedException --|> IOException
```

`SemanticIndexingSession` désigne l'interface imbriquée `SemanticIndexing.Session`. `repositoryPath` et `detail` peuvent être absents : un agrégat n'a pas de chemin. Exigences : `public-output-projection › Les diagnostics d'indexation portent un code stable`, `project-lifecycle-operations › La fraîcheur d'un index se vérifie à la demande sans écriture`.

## 9. Coûts mesurés du pipeline

Cette section porte les conclusions durables des mesures de coût du pipeline ; les valeurs relevées, leur date, leur environnement et leur protocole sont dans [le relevé du 2026-11-07](../project/history/indexing-heap-and-hashing-measures-2026-11-07.md).

### Rétention des analyses et écriture SQLite

Avant la tâche 2.2 de `sprint-05-indexation-et-ecriture-sqlite`, `IndexDocumentPublisher.publish` bornait les **documents** retenus (128 fichiers ou 16 MiB par lot) mais accumulait les `IndexedFileUpdate` de **tous** les fichiers modifiés jusqu'à une écriture SQLite unique : le heap vivant d'un rebuild croissait linéairement avec le nombre de fichiers modifiés, de l'ordre de quelques Kio par fichier pour des sources Java courants (valeur dans le relevé). Chaque lot ouvrait en outre un `IndexWriter` Lucene et le committait.

Écrire les analyses dans SQLite au rythme des flushs, **dans la transaction d'indexation unique**, n'est pas viable : la transaction resterait ouverte pendant toute l'indexation (scan, analyse, Lucene) au lieu de la seule écriture finale. SQLite n'admet qu'un écrivain à la fois et la politique de reprise est de 5 s de `busy_timeout` et deux tentatives (voir [sqlite-write-contention.md](sqlite-write-contention.md)) : tout autre écrivain, y compris l'indexation d'un autre projet, échouerait en `SQLITE_BUSY` dès que l'indexation dépasse une dizaine de secondes. La durée de la transaction d'écriture finale représente déjà une fraction mesurable de la durée d'indexation ; la tenir pendant toute l'indexation multiplie le temps de verrou d'un facteur de l'ordre de vingt.

L'alternative du design D2 est donc retenue (décision [DATA-0074](../architecture/adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md)) : une **table de mise en attente** (migration V014) alimentée par de courtes transactions au rythme des flushs, vidée dans les tables canoniques par la transaction de publication.

### Écritures d'une indexation

`IndexDocumentPublisher.openPublication` ouvre, pour la durée d'une indexation :

- une session lexicale (`SearchIndex.openSession`) et, si la recherche sémantique est composée, une session sémantique (`SemanticIndexingService.openSession`) : **un seul `IndexWriter` par index dérivé**, alimenté à chaque lot sans commit, committé **une seule fois** à la barrière de publication et annulé par `rollback` si l'indexation échoue (design D4, [DATA-0074](../architecture/adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md)). Un rebuild vide l'index dans la session : le contenu précédent reste servi par le dernier commit jusqu'à la barrière. Une indexation sans changement n'ouvre ni ne committe aucun writer. Les ports `SearchIndex` et `SemanticSearchIndex` n'écrivent que par `openSession`, sans implémentation par défaut ni session de repli : une implémentation sans writer propre doit fournir sa session, et la reconstruction est une session ouverte avec `rebuild`. Une recherche sémantique désactivée est `SemanticSearchIndex.disabled()` (aucune session, aucune recherche), jamais `null` ;
- une session d'écriture canonique (`IndexRepository.openWriteSession`) : les analyses des fichiers modifiés sont mises en attente, au plus 128 fichiers ou 16 MiB de sources par lot, par de courtes transactions (`stage`) qui ne modifient ni les tables canoniques ni la génération. `publish` les applique ensuite aux tables canoniques par pages d'au plus 128 fichiers, supprime les chemins retirés, vide la mise en attente et incrémente la génération, en **une** transaction.

La rétention **des analyses** est donc bornée par le lot de publication, non par le nombre de fichiers modifiés (le heap vivant d'un rebuild reste en revanche croissant avec le nombre de fichiers par des structures que cette tâche ne borne pas et que la mesure n'a pas attribuées : voir le [relevé après mise en attente](../project/history/indexing-staged-writes-measures-2026-11-07.md)) ; `PublishOutcome` ne retient que le nombre de fichiers mis à jour et un indicateur de sources de code modifiées. Fermer la publication sans la publier annule les écritures Lucene non committées et écarte les analyses en attente ; l'ouverture d'une session d'un projet écarte aussi ce qu'une indexation interrompue y aurait laissé.

### Import MINOS explicite

L'import d'un export MINOS n'est pas une indexation : il remplace le snapshot externe d'un projet déjà `READY` sans scanner ni analyser. Il emprunte pourtant le même point d'entrée d'écriture que l'indexation : `ProjectIndexingService.importExternalCodeIntelligence` prend le verrou single-flight du projet puis le verrou inter-processus, et refuse une indexation ou un import concurrent du même projet avec le même diagnostic. `NexusApplication` et `NexusCli` ne composent ni n'instancient plus `MinosCodeIndexImporter` (composé par `NexusApplicationFactory`) ; la lecture bornée du payload passe par la façade. Le contrat JSON, la borne de transport et la provenance sont décrits dans [minos-code-intelligence.md](minos-code-intelligence.md).

### Ordre de la barrière de publication

Le design ne fixe pas l'ordre entre le commit Lucene, le contrôle de cohérence et la publication de la génération. Choix retenu, du plus prudent au plus tardif :

1. commit Lucene lexical, puis sémantique ;
2. publication canonique (faits et génération) ;
3. imports et providers externes, puis scan de contrôle de cohérence ;
4. statut `READY`.

Le commit Lucene précède la génération pour que tout lecteur qui suit la génération voie un Lucene déjà committé ; le scan de contrôle reste le dernier garde-fou et son échec laisse le projet `FAILED`. Un échec avant le commit Lucene laisse la génération, les faits canoniques et les deux index dérivés précédents intacts. Un échec ou un arrêt brutal entre le commit Lucene et le statut `READY` laisse le projet non `READY` (`FAILED` ou `INDEXING`), donc reconstruit au prochain passage ; rien n'est servi avant `READY`, les lectures prenant le verrou partagé du projet ([DATA-0074](../architecture/adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md)).

### Double hachage

`ProjectScanner` hache chaque fichier retenu (`FileHasher.sha256`), au scan initial puis au scan final de contrôle de cohérence ; `IndexDocumentPublisher.publish` relit en plus les octets des fichiers modifiés et les hache en mémoire. `ProjectScannerCorpusBudgetBenchmarkTest` rapporte la part du hachage seul dans un scan complet (`hashingSmallFiles`, `hashingMediumFiles`, scan initial et scan final).

Décision du design D3 : **aucun raccourci par taille et date de modification n'est introduit**, DATA-0023 reste inchangé.

- Le coût relevé par fichier est le même pour des fichiers de quelques dizaines d'octets et de 16 Kio : il vient de l'ouverture du fichier (`SafeFileIO.newInputStreamNoFollow` : validation du chemin sans suivi de lien, puis ouverture), pas du calcul SHA-256 dont la durée ne dépend pas mesurablement de la taille jusqu'à 16 Kio.
- Un raccourci metadata-first supprimerait cette ouverture pour les fichiers inchangés, mais il retirerait aussi au scan final sa propriété de détecter une mutation qui préserve taille et date. Fixer le seuil qui justifie ce compromis exige une mesure sur le runner de référence (Linux, `scanner-corpus-benchmark.yml` en déclenchement manuel, profil `full`), pas sur un poste de développement Windows chargé.
- Si cette mesure montre que l'ouverture domine un scan de contrôle d'indexation incrémentale sans modification, le raccourci se décide alors par un ADR qui complète DATA-0023 et fixe le seuil ; tant qu'elle n'existe pas, le constat reste fermé par la mesure sans changement de code.

### Reproduire les mesures

Les trois classes sont désactivées par défaut (`nexus.scale.benchmark.enabled`) :

```powershell
# Pic de heap d'un rebuild complet (corpus synthétique, 20 000 fichiers en profil full)
./mvnw -B -ntp -pl core test -Dtest=IndexingHeapPeakBenchmarkTest -Dnexus.scale.benchmark.enabled=true -Dnexus.scale.benchmark.profile=full -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true

# Part du hachage dans le scan initial et final
./mvnw -B -ntp -pl core test -Dtest=ProjectScannerCorpusBudgetBenchmarkTest -Dnexus.scale.benchmark.enabled=true -Dnexus.scale.benchmark.profile=full -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true

# Coût des passes de jetons à préfixe de la redaction
./mvnw -B -ntp -pl core test -Dtest=RedactionThroughputBenchmarkTest -Dnexus.scale.benchmark.enabled=true -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true
```

`IndexingHeapPeakBenchmarkTest` écrit `target/indexing-heap-benchmark.json` (`nexus.indexing.heap.benchmark.output`). Il relève le heap occupé maximal échantillonné et le heap **vivant** maximal après collection forcée ; le nombre de fichiers se règle par `nexus.scale.benchmark.indexing.files`, la période de la sonde par `nexus.indexing.heap.benchmark.liveProbeMillis` et le heap de la JVM de test par `-DargLine=-Xmx…`. Le workflow `.github/workflows/indexing-heap-benchmark.yml` le lance en profil `ci` (2 000 fichiers) sur `ubuntu-24.04`, puis `scripts/verify-benchmark-thresholds.py heap` fait échouer le job quand `peakLiveHeapBytes` dépasse son seuil ; [déclencheurs et seuils](ci-and-supply-chain.md#openspec-performance-benchmark-thresholds) sont dans une seule page ; le relevé local reste utile avant et après toute modification de la rétention des analyses. Préférer les rapports (heap vivant par fichier, parts du hachage et de l'écriture) aux durées absolues, très sensibles à la charge de la machine.

`RedactionThroughputBenchmarkTest` écrit `target/redaction-throughput-benchmark.json` (`nexus.redaction.benchmark.output`), relatif au répertoire de lancement. Sur 1 Mo de code ordinaire et sur le corpus synthétique d'`IndexingHeapPeakBenchmarkTest` (2 000 fichiers), il relève la médiane de `SensitiveContentRedactor.redact`, des treize passes de `STRUCTURED_TOKENS` sans filtre et des mêmes passes précédées du test de leurs préfixes littéraux (`STRUCTURED_TOKEN_PREFIXES`), tel que `redact` les applique ; il vérifie que les deux variantes rendent le même texte. Il mesure aussi un corpus par format hors Java et le coût de 18 motifs hostiles à deux tailles. `tokenPassesShareOfRedact` et `prefilterGainRatio` sont des rapports, à comparer d'une exécution à l'autre plutôt que les durées. Le workflow `.github/workflows/redaction-throughput-benchmark.yml` lance ce banc, puis `scripts/verify-benchmark-thresholds.py redaction` fait échouer le job hors des [seuils](ci-and-supply-chain.md#openspec-performance-benchmark-thresholds). La part `tokenPassesShareOfRedact` mesure la présence du pré-filtre (le pré-filtre ne retire alors plus le coût des passes), pas un débit, que seul le plancher en Mio/s garde. Les relevés datés vont dans `docs/project/history/`.

## OpenSpec project-indexing-exclusions

Spec : [`openspec/specs/project-indexing-exclusions/spec.md`](../../openspec/specs/project-indexing-exclusions/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

### Comportement existant vérifié

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | `decide` calcule le chemin relatif à la racine du projet et évalue d'abord les exclusions intégrées, sur le chemin parcouru puis sur le chemin réel ; les règles `.gitignore` puis `.nexusignore` ne sont évaluées que si aucune exclusion intégrée ne s'applique. | `ProjectIgnoreMatcher.decide` |
| [Existant vérifié] | La suite de segments consécutifs `.claude`, `worktrees` est exclue à toute profondeur, sans tenir compte de la casse, pour un fichier comme pour un répertoire. | `ProjectIgnoreMatcher.isBuiltInDirectory` |
| [Existant vérifié] | Le scanner élague un répertoire exclu (`SKIP_SUBTREE`) avant de lire ses fichiers d'ignore et ignore un fichier exclu avant de l'analyser. | `ProjectScanVisitor.preVisitDirectory` et `visitFile` |
| [Existant vérifié] | Une entrée illisible passe par les mêmes règles d'exclusion avant d'être signalée ; un fichier d'ignore illisible fait échouer le scan, et l'erreur le nomme. | `ProjectScanVisitor.visitFileFailed`, `ProjectIgnoreMatcher` ; `UnreadableEntriesIndexingTest` |
| [Existant vérifié] | Identité, langage, catégorie, règles d'ignore du projet et diagnostics suivent le chemin parcouru ; les exclusions intégrées et les fichiers sensibles se jugent aussi sur le chemin réel. Un fichier d'ignore atteint par une jonction interne s'applique aux chemins parcourus par elle. | `ProjectScanVisitor.retain`, `ProjectIgnoreMatcher.registerDirectory`, `ScannedFile.traversedPath` ; `JunctionIndexingTest` |
| [Existant vérifié] | Les mêmes exclusions intégrées s'appliquent à la découverte native d'instructions et de skills, qui réutilisent `ProjectIgnoreMatcher`. | `core/src/main/java/com/nexus/context/source/instruction/InstructionDiscoverySupport.java:40`, `:46`, `:50` ; `core/src/main/java/com/nexus/context/source/skill/LocalAgentSkillsProvider.java:41`, `:85`, `:91` |
| [Existant vérifié] | Une négation d'un fichier d'ignore ne réintègre pas le chemin : l'évaluation des règles n'est atteinte qu'après le retour `true` des exclusions intégrées. | `ProjectIgnoreMatcher.decide` ; `ProjectScannerTest#ignoreNegationCannotReincludeClaudeWorktrees` |
| [Existant vérifié] | Le chemin est mesuré relativement à la racine du projet : un projet dont la racine est elle-même un worktree `.claude/worktrees/x` voit ses fichiers indexés (déduction de `relativize`, sans test). | `ProjectIgnoreMatcher.decide` |
| [Existant vérifié] | Les autres exclusions intégrées (répertoires d'un segment, noms de fichiers sensibles, suffixes de clés) sont décrites en [§ Règles d'exclusion](#6-règles-dexclusion-et-sécurité-filesystem) ; la spec ne couvre que `.claude/worktrees`. | `ProjectIgnoreMatcher.isBuiltInDirectory` ; `SensitiveFiles` |

### Vues

Vue Organigramme — Dans quel ordre le scan décide-t-il d'exclure un chemin, et pourquoi une négation ne le réintègre-t-elle pas ? (existant)

```mermaid
flowchart TD
    S["ProjectScanVisitor : preVisitDirectory, visitFile ou visitFileFailed"] --> I["ProjectIgnoreMatcher.decide(chemin, directory)"]
    I --> R{"chemin relatif vide ?"}
    R -- oui --> N["non exclu"]
    R -- non --> B{"exclusions intégrées"}
    B --> B1{"un segment parmi .git, target, node_modules, …"}
    B1 -- oui --> E["exclu"]
    B1 -- non --> B2{"segments consécutifs .claude puis worktrees, casse ignorée"}
    B2 -- oui --> E
    B2 -- non --> B3{"répertoire ?"}
    B3 -- oui --> G
    B3 -- non --> B4{"fichier sensible : .env, clé, identifiants"}
    B4 -- oui --> E
    B4 -- non --> G["evaluate gitScopes puis nexusScopes (négations comprises)"]
    G --> D{"décision"}
    D -- exclu --> E
    D -- "réinclus par .nexusignore" --> N
    D -- aucune --> F{"fichier généré ?"}
    F -- oui --> E
    F -- non --> N
    E --> X["répertoire : SKIP_SUBTREE ; fichier : ignoré"]
```

L'exclusion intégrée `.claude/worktrees` est testée avant toute lecture des règles d'ignore : une négation `!.claude/worktrees/` dans `.gitignore` ou `.nexusignore` n'est jamais consultée pour ce chemin. Un voisin proche (`.claude/skills/…`, `docs/worktrees/…`, `.claude/worktrees-notes.md`, `worktrees/.claude/…`, `.claude/autre/worktrees/…`) ne forme pas la suite `.claude` puis `worktrees` consécutifs et passe aux règles habituelles.

Exigences : `project-indexing-exclusions › Les worktrees Claude Code sont exclus du scan`, `project-indexing-exclusions › L'exclusion ne touche pas le reste de .claude`, `project-indexing-exclusions › L'exclusion intégrée n'est pas réversible par les fichiers d'ignore`.

### Écarts et limites

- [Écart] 1 — La casse n'est pas dans la spec : le code et `ProjectIgnoreMatcherBuiltInExclusionTest#excludesClaudeWorktreesAtAnyDepthIgnoringCase` excluent aussi `.Claude/WorkTrees/…`. Comportement existant non exigé.
- [Écart] 2 — Le scénario « Worktree à la racine du projet » parle de « résultats » ; `ProjectScannerTest#excludesClaudeWorktreesWithoutAnyIgnoreRule` vérifie la liste scannée, pas les résultats d'une recherche après indexation.
- [Écart] 3 — L'exigence dit « le scan » ; le code applique la même règle à la découverte native d'instructions et de skills (voir ci-dessus) sans que la spec ni un test la couvre.
- Limite : « Skills et instructions voisins » est vérifié au niveau du scan (`.claude/skills/exemple/SKILL.md` est dans la liste scannée), pas au niveau de la découverte native de skills.
- Limite : ni la spec ni un test ne couvrent un projet dont la racine est déjà un worktree (déduit seulement de `ProjectIgnoreMatcher.decide`).

### Propositions et questions ouvertes

- [Proposition] Ajouter un scénario « Casse du nom » (`.Claude/WorkTrees/demo/README.md` exclu) si l'insensibilité à la casse doit devenir contractuelle ; le test existe déjà.
- [Proposition] Ajouter une exigence sur la découverte native (instructions, skills) si l'exclusion y est voulue, avec un test dédié.
- [Question] Les exclusions intégrées autres que `.claude/worktrees` (`.git`, `node_modules`, fichiers sensibles…) doivent-elles recevoir leur propre exigence OpenSpec ? Le Purpose parle de contenu « généré, sensible ou dupliqué » alors que les trois exigences ne visent que `.claude/worktrees`.

## OpenSpec project-indexing-pipeline

Spec : [`openspec/specs/project-indexing-pipeline/spec.md`](../../openspec/specs/project-indexing-pipeline/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

### Comportement existant vérifié

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | `ProjectIndexingService.importExternalCodeIntelligence` prend le `LockSlot` single-flight (refus immédiat, même message qu'une indexation concurrente), puis le verrou inter-processus (même diagnostic « mutation d'index »), vérifie que le projet est `READY`, appelle le port `ExternalCodeIntelligencePayloadImporter` puis `replaceExternalCodeIntelligence`. | `core/src/main/java/com/nexus/index/service/ProjectIndexingService.java` ; `ProjectIndexingServiceMinosImportTest` |
| [Existant vérifié] | `MinosCodeIndexImporter` est composé dans `NexusApplicationFactory` ; `NexusCli` lit le payload par `NexusApplication.readMinosPayload`, donc par la façade, et ne référence pas l'importeur. | `core/src/main/java/com/nexus/application/NexusApplicationFactory.java` ; `core/src/main/java/com/nexus/cli/NexusCli.java` |
| [Existant vérifié] | La borne de transport du payload est `MinosCodeIndexImporter.MAX_EXPORT_BYTES` (128 MiB, ARCH-0080), comptée en octets encodés. REST et MCP n'exposent aucun import MINOS en production : la borne commune est cette constante. Au-delà, la lecture lève `ExternalIndexTooLargeException` ; la CLI reconnaît ce type et rend le code 2, contre 1 pour toute autre erreur de lecture. | `MinosPayloadTransportBoundTest` ; `NexusCliTest#anExportBeyondTheTransportBoundIsAUsageErrorAndLeavesTheIndexUnchanged` |
| [Existant vérifié] | `ProjectIndexingService` n'expose qu'un constructeur public, qui exige un `ProjectIndexLockManager` ; la fabrique `processLocalOnly()` n'existe plus en production : elle est une fabrique de test (`ProjectIndexLockManagers`). | `ProjectIndexingServiceCompositionTest` |
| [Existant vérifié] | Chaque index Lucene (lexical, sémantique) ouvre un `IndexWriter` à la première écriture d'une session (`openSession`), committe une fois à la barrière de publication et annule les écritures non committées à la fermeture sans commit ; une indexation sans changement n'ouvre ni ne committe rien. | `LuceneSearchIndexSessionTest` ; `LuceneSemanticSearchIndexSessionTest` |
| [Existant vérifié] | Un échec de la publication canonique après le commit Lucene, ou du commit sémantique après le commit lexical, propage l'exception et laisse le projet `FAILED`, la génération canonique et les faits inchangés, sans analyse en attente ; la recherche est refusée par `ProjectReadiness` avant toute stratégie ; la même instance reprend au passage suivant par un rebuild complet qui finit `READY`. Le second cas ne publie rien. | `ProjectIndexingPublicationTest#aCanonicalPublishFailureAfterTheLuceneCommitLeavesTheProjectFailedUntilAFullRebuild`, `#aSemanticCommitFailureAfterTheLexicalCommitSkipsThePublicationUntilAFullRebuild` |
| [Existant vérifié] | Le benchmark d'échelle rapporte `reindexExistingFiles` (réindexation incrémentale et rebuild sur base peuplée, hors `sqliteOnly`) par le chemin d'écriture de l'indexation : session ouverte, mise en attente par lots de 128 fichiers, publication ; chaque variante rapporte la durée de la session et celle de la publication. Le benchmark de pic mémoire rapporte `singleWriteTransactionMs`, durée de la publication d'une session. Aucun plafond n'est posé sur ces scénarios. | `ScaleRegressionBenchmarkTest#benchmarkReindexExistingFiles` ; `IndexingHeapPeakBenchmarkTest` |
| [Existant vérifié] | Les ports `SearchIndex` et `SemanticSearchIndex` n'exposent, pour écrire des documents, que `openSession` (abstraite, sans défaut) ; `SemanticSearchIndex.openSession` exige une provenance non nulle (`NullPointerException` qui nomme `provenance`, avant tout writer) ; le service `SemanticIndexingService` n'expose que ce que le port `SemanticIndexing` déclare, plus `modelId`, `profileId` et `defaultProfileId`. | `core/src/test/java/com/nexus/search/IndexPortsSurfaceTest.java` ; `LuceneSemanticSearchIndexSessionTest#openingASessionWithoutProvenanceFailsNamingItAndOpensNoWriter` ; `SemanticIndexingServiceTest#exposesNoPublicWriteMethodAbsentFromItsPort` |
| [Existant vérifié] | Les tests écrivent dans un index dérivé par les fabriques `SearchIndexWrites` et `SemanticIndexWrites`, qui ouvrent une session, appliquent le lot et committent. | `core/src/test/java/com/nexus/search/SearchIndexWrites.java` ; `core/src/test/java/com/nexus/search/semantic/SemanticIndexWrites.java` |
| [Existant vérifié] | Les tests obtiennent un verrou limité au processus de `ProjectIndexLockManagers.processLocalOnly()` (source de test, package `com.nexus.index.lock`) ; `ProjectIndexLockManager` n'a plus de fabrique publique sans `NEXUS_HOME`. | `ProjectIndexingServiceCompositionTest#productionLockManagerExposesNoProcessLocalFactory` |
| [Existant vérifié] | Le port `IndexRepository` n'écrit les analyses de fichiers que par `openWriteSession` (mise en attente, publication) ; il ne déclare aucune écriture directe. Les tests écrivent par le support `IndexRepositoryWrites.apply`, qui ouvre une session, met en attente par lots de `SqliteBatchInsert.ROW_LIMIT` fichiers et publie. | `core/src/main/java/com/nexus/index/IndexRepository.java` ; `core/src/test/java/com/nexus/index/IndexRepositoryWrites.java` |
| [Existant vérifié] | Le port `IndexRepository` ne lit jamais tous les symboles ni toutes les relations d'un projet : chaque lecture a une borne ou une liste de chemins. Un test qui vérifie tout le contenu persisté le lit par `SqliteIndexReader`. | `SqliteIndexReaderTest#theProductionPortReadsNeitherEverySymbolNorEveryRelation` |
| [Existant vérifié] | Un fichier refusé par son analyseur est publié avec son document lexical et une analyse vide ; toute autre erreur d'analyse laisse le projet `FAILED` ([§ 8](#refus-danalyse-et-entrées-illisibles)). | `core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java` ; `AnalysisRefusalIndexingTest` |
| [Existant vérifié] | Une entrée illisible est écartée seule ; un fichier indexé qu'elle couvre est retiré avec un diagnostic. | `core/src/main/java/com/nexus/index/scan/UnreadableEntryPolicy.java`, `core/src/main/java/com/nexus/index/service/ProjectIndexingService.java` ; `UnreadableEntriesIndexingTest` |

### Vues

Vue Diagramme de séquence — Comment un import MINOS prend-il les mêmes verrous qu'une indexation ? (existant)

```mermaid
sequenceDiagram
    participant CLI as NexusCli
    participant APP as NexusApplication
    participant PIS as ProjectIndexingService
    participant IMP as ExternalCodeIntelligencePayloadImporter
    participant REP as IndexRepository
    CLI->>APP: readMinosPayload (lecture bornée)
    CLI->>APP: importMinos
    APP->>PIS: importExternalCodeIntelligence
    PIS->>PIS: LockSlot single-flight (tryLock)
    alt indexation du même projet en cours
        PIS-->>APP: refus, même message qu'une indexation concurrente
    else projet libre
        PIS->>PIS: verrou inter-processus
        PIS->>IMP: importPayload
        PIS->>REP: replaceExternalCodeIntelligence
    end
```

Vue UML de séquence — Que rend `minos-import` quand la lecture de l'export échoue ? (existant)

```mermaid
sequenceDiagram
    actor U as Utilisateur
    participant CLI as NexusCli
    participant APP as NexusApplication
    U->>CLI: minos-import, export sur stdin
    CLI->>APP: readMinosPayload
    alt au plus 134 217 728 octets
        APP-->>CLI: texte, puis import
        CLI-->>U: code 0
    else un octet de plus
        APP-->>CLI: ExternalIndexTooLargeException
        CLI-->>U: message du cœur, code 2
    else lecture en échec
        APP-->>CLI: autre IOException
        CLI-->>U: cause filtrée, code 1
    end
```

Exigence : `project-indexing-pipeline › Un export MINOS trop gros est un argument invalide`.

Vue Diagramme de séquence — Comment une indexation enchaîne-t-elle les lots, le commit Lucene et la publication ? (existant)

```mermaid
sequenceDiagram
    participant PIS as ProjectIndexingService
    participant LUC as Index Lucene (lexical, sémantique)
    participant REP as IndexRepository (session d'écriture)
    loop chaque lot de 128 fichiers ou 16 MiB
        PIS->>LUC: ajoute les documents, sans commit
        PIS->>REP: met les analyses en attente (index_staged_*)
    end
    alt indexation réussie
        PIS->>LUC: commit unique, lexical puis sémantique
        PIS->>REP: publication canonique et génération
        PIS->>PIS: imports externes, providers, scan de cohérence
        PIS->>REP: statut READY
    else échec avant le commit Lucene
        PIS->>LUC: rollback
        PIS->>REP: écarte la mise en attente
    end
```

Exigences : `project-indexing-pipeline › Toute écriture d'index passe par ProjectIndexingService`, `project-indexing-pipeline › Le service d'indexation exige un gestionnaire de verrou explicite`, `project-indexing-pipeline › Un writer Lucene par indexation, committé à la publication`, `project-indexing-pipeline › La réindexation sur base peuplée est mesurée`.

Exigences ajoutées par `audit-1116-s5-frontieres-coeur-api-index` (archivé ; specs synchronisées dans `openspec/specs/`) : `project-indexing-pipeline › Les index dérivés n'écrivent les documents que par session` (scénarios « Surface des ports », « Écriture dans un test », « Rebuild par session »), `› La provenance d'un index sémantique n'est jamais ignorée` (« Provenance persistée au commit », « Provenance absente »), `› Le service d'indexation sémantique n'expose que son port` (« Méthodes publiques du service »), et le scénario modifié « Verrouillage limité au processus dans les tests » de `› Le service d'indexation exige un gestionnaire de verrou explicite`. Les tests réels de chaque scénario sont dans la traçabilité du changement (`openspec/changes/archive/2026-12-18-audit-1116-s5-frontieres-coeur-api-index/design.md`, section « Traçabilité ») et dans [openspec-traceability.md](openspec-traceability.md).

Vue Diagramme de séquence — Que se passe-t-il quand la barrière de publication échoue après un commit Lucene ? (existant)

```mermaid
sequenceDiagram
    participant PIS as ProjectIndexingService
    participant PUB as IndexPublication
    participant LUC as Index Lucene (lexical, sémantique)
    participant W as IndexWriteSession
    participant PR as ProjectRepository
    PIS->>PUB: commitDerivedIndexes
    PUB->>LUC: commit lexical
    alt commit sémantique en échec
        PUB->>LUC: commit sémantique lève
        PUB-->>PIS: exception, publish jamais appelé
    else commits réussis
        PIS->>PUB: publishCanonical
        PUB->>W: publish lève, transaction annulée
        PUB-->>PIS: exception
    end
    PIS->>W: close écarte les analyses en attente
    PIS->>PR: FAILED, génération N conservée
    PIS-->>PIS: relance l'exception, verrou libéré
```

Vue Diagramme d'états — Comment un projet revient-il à `READY` après un échec à la barrière ? (existant)

```mermaid
stateDiagram-v2
    READY --> INDEXING: réindexation
    INDEXING --> FAILED: échec à la barrière (publish ou commit sémantique)
    FAILED --> INDEXING: indexation suivante, rebuild complet car non READY
    INDEXING --> READY: publication et scan de cohérence réussis
    note right of FAILED
        recherche refusée par ProjectReadiness,
        Lucene committé jamais servi
    end note
```

Exigences : `project-indexing-pipeline › Un échec à la barrière de publication rend le projet à reconstruire`.

### Écarts et limites

- Limite : la barrière de publication n'est pas atomique entre Lucene et SQLite. Un échec de la publication canonique après le commit Lucene laisse Lucene sur le nouveau contenu et SQLite sur la génération précédente ; seule la garde `READY` empêche de servir ce Lucene, puis le rebuild complet réaligne les deux (DATA-0062, DATA-0074).
- [Écart] 2 — Levé par `audit-1116-s5-frontieres-coeur-api-index` : `DirectSearchIndexSession` et `DirectSemanticIndexSession` n'existent plus, les ports n'exposent que `openSession`, et les garanties « un commit » et « génération précédente servie » valent pour toute implémentation.
- Limite : le heap vivant d'un rebuild reste proportionnel au nombre de fichiers (listes du scan, table des fichiers existants, ensemble des chemins) ; mesure dans `docs/project/history/indexing-staged-writes-measures-2026-11-07.md`.
- Limite : sous Windows, une région verrouillée d'un fichier reste un échec de l'indexation : le JDK rend la même `IOException` que pour une panne. Le message nomme le fichier, à ajouter au besoin à `.nexusignore`.
- Limite : l'imbrication acceptée dépend de la taille de pile de la JVM ; deux postes peuvent différer sur un fichier extrême.

### Propositions et questions ouvertes

- [Question] Faut-il poser un plafond de régression sur `reindexExistingFiles` une fois des mesures répétées disponibles sur le runner CI ?

## OpenSpec project-lifecycle-operations

Vérifier la fraîcheur d'un index et retirer un projet. Commandes, endpoints et outils : [cli.md](cli.md), [rest-api.md](rest-api.md), [mcp.md](mcp.md).

### Comportement existant vérifié (project-lifecycle-operations)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | La fraîcheur compare le scan du projet aux fichiers indexés, par chemin, puis par SHA-256, langage et catégorie (`IndexedFile.differsFrom`), avec le scanner et les bornes de l'indexation ; elle prend le verrou partagé et n'écrit rien. Un fichier indexé devenu illisible compte comme supprimé. | `NexusApplicationFreshnessTest`, `UnreadableEntriesIndexingTest` |
| [Existant vérifié] | Deux vérifications de fraîcheur au plus s'exécutent à la fois par processus, une seule par projet ; la suivante est refusée sans attente par l'erreur de capacité d'indexation, sans prendre de place à l'indexation. | `NexusApplicationFreshnessTest`, `NexusProjectLifecycleResourceTest`, `NexusMcpIndexToolsTest` |
| [Existant vérifié] | Une analyse profonde d'une racine absente de `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS` est refusée avant tout changement d'état ; JDT LS revérifie la confiance à son démarrage. | `NexusApplicationDeepJavaTrustTest`, `NexusMcpServerIntegrationTest` |
| [Existant vérifié] | Le retrait prend le verrou exclusif sans attente et une place de `NEXUS_MAX_CONCURRENT_INDEXING` ; s'il est refusé, rien n'est modifié. | `NexusApplicationRemoveProjectTest` |
| [Existant vérifié] | Un composant symbolique ou une jonction dans le chemin des index ou du workspace JDT LS fait refuser le retrait avant toute suppression ; un lien rencontré dans l'arborescence est supprimé comme lien, sa cible reste intacte. | `PrivateStorageDeletionTest`, `NexusApplicationRemoveProjectTest` |
| [Existant vérifié] | Le retrait supprime le workspace JDT LS de la racine canonique, sauf si un autre projet enregistré a la même. Si le registre est illisible à cette étape, le workspace est conservé et nommé dans l'erreur. | `NexusApplicationRemoveProjectTest` |
| [Existant vérifié] | La suppression SQLite retire dans la même transaction les faits du projet, par cascade, et ses lignes FTS5, par le signal de vidage de la projection de recherche. | `SqliteProjectRepositoryDeleteTest` |
| [Existant vérifié] | Un répertoire d'index sans projet enregistré produit un avertissement au démarrage, avec dix identifiants au plus ; NEXUS ne le supprime pas de lui-même. | `NexusApplicationRemoveProjectTest` |

### Vues (project-lifecycle-operations)

Vue UML de séquence — dans quel ordre un projet est-il retiré, et que se passe-t-il s'il est occupé ?

```mermaid
sequenceDiagram
    actor User as Utilisateur
    participant Surface as CLI ou REST
    participant App as NexusApplication
    participant Lock as ProjectIndexLockManager
    participant Storage as DerivedIndexStorage
    participant Projects as ProjectRepository
    User->>Surface: retirer(projet)
    Surface->>App: removeProject(projectId)
    alt projet inconnu
        App-->>Surface: erreur d'argument
    else projet connu
        App->>Lock: verrou exclusif, sans attente
        alt verrou tenu ou capacité saturée
            Lock-->>App: ProjectIndexBusyException ou IndexingCapacityExceededException
            App-->>Surface: erreur, rien n'est modifié
        else verrou obtenu
            App->>Storage: requireRemovable, refus des liens symboliques
            App->>Projects: delete(projectId), une transaction
            App->>Storage: remove(projet, registre), caches fermés puis répertoires supprimés
            alt un fichier dérivé résiste
                Storage-->>App: IOException
                App-->>Surface: erreur, projet retiré et répertoire à supprimer
            else tout est supprimé
                App-->>Surface: projet retiré
            end
        end
    end
```

SQLite passe en premier : un arrêt entre les deux suppressions laisse des répertoires que plus rien ne sert, signalés au démarrage suivant. Sous Windows, un autre processus NEXUS qui garde un segment Lucene ouvert empêche la suppression de ce fichier.

Vue UML de classes — quels types portent la fraîcheur et le retrait ?

```mermaid
classDiagram
    class IndexFreshness {
        <<record>>
        +boolean stale
        +int addedFiles
        +int changedFiles
        +int removedFiles
        +Instant lastIndexedAt
    }
    class FreshnessOperation {
        <<record>>
        +ProjectDescriptor project
        +IndexFreshness freshness
        +long durationMs
    }
    class NexusApplication {
        +freshness(UUID) FreshnessOperation
        +removeProject(UUID) ProjectDescriptor
    }
    class ProjectRepository {
        <<interface>>
        +delete(UUID) boolean
    }
    class SearchIndex {
        <<interface>>
        +delete(UUID)
    }
    class SemanticSearchIndex {
        <<interface>>
        +delete(UUID)
    }
    class DerivedIndexStorage {
        ~requireRemovable(ProjectDescriptor)
        ~remove(ProjectDescriptor, ProjectRepository)
        ~reportOrphans(ProjectRepository)
    }
    NexusApplication --> FreshnessOperation
    FreshnessOperation --> IndexFreshness
    NexusApplication --> ProjectRepository
    NexusApplication --> DerivedIndexStorage
    DerivedIndexStorage --> SearchIndex
    DerivedIndexStorage --> SemanticSearchIndex
```

Vue d'états — où le retrait s'insère-t-il dans le cycle de vie d'un projet ?

```mermaid
stateDiagram-v2
    [*] --> NOT_INDEXED: project add
    NOT_INDEXED --> INDEXING: index
    INDEXING --> READY: publication réussie
    INDEXING --> FAILED: échec
    FAILED --> INDEXING: index
    READY --> INDEXING: index
    NOT_INDEXED --> [*]: project remove
    READY --> [*]: project remove
    FAILED --> [*]: project remove
```

Un état `INDEXING` laissé par un arrêt brutal, sans verrou tenu, se retire comme les autres.

Vue d'états — quel état prend un projet quand une nouvelle version de NEXUS change l'analyse ou la redaction de ses index ?

```mermaid
stateDiagram-v2
    [*] --> READY: projet indexé avant la mise à jour
    READY --> NOT_INDEXED: migration d'invalidation à l'ouverture de la base
    NOT_INDEXED --> INDEXING: indexation demandée
    INDEXING --> READY: index lexical reconstruit, versions courantes
    INDEXING --> FAILED: échec
    FAILED --> INDEXING: nouvelle indexation, reconstruction complète
```

Un projet `READY` dont l'index lexical a été restauré ou copié d'une autre version d'analyse ou de redaction ne change pas d'état : l'indexation suivante, même incrémentale, reconstruit entièrement cet index ([analyse lexicale](search-ranking.md#openspec-lexical-text-analysis)).

### Écarts et limites (project-lifecycle-operations)

- Limite : NEXUS signale les répertoires d'index orphelins sans les supprimer.
- Limite : la fraîcheur n'est vérifiée qu'à la demande ; rien ne surveille les fichiers. Elle porte sur les fichiers que le scan retient, ni sur les imports externes, ni sur la configuration de NEXUS.
- Limite : sans `SecureDirectoryStream` (Windows NTFS), la suppression relève l'identité de chaque répertoire avant de l'ouvrir et la revalide avant chaque entrée. Une substitution faite entre la revalidation et la suppression, ou restaurée avant elle (ABA), n'est pas détectée ([SEC-0082](../architecture/adr/SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md)). Avec `SecureDirectoryStream`, chaque suppression est relative à un répertoire ouvert sans suivre de lien depuis `NEXUS_HOME`. Le parent de `NEXUS_HOME` n'est jamais ouvert.
- Limite : un projet de même racine enregistré puis analysé en profondeur par un autre processus pendant la fin du retrait peut perdre son workspace JDT LS ; c'est un cache, une nouvelle analyse le reconstruit.
