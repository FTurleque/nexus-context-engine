# Limites actuelles et dette de consolidation

Ce registre décrit l'état courant après les campagnes **NXA3 + NXA4** et les remédiations des audits des 2, 6 et 7 septembre 2026. Les anciens numéros de PR/runs ne constituent pas une preuve permanente ; la preuve de qualification est toujours le run attaché au HEAD exact concerné.

## Invariants techniques désormais couverts

### Filesystem, stockage et sources natives

- `ProjectPathGuard` protège les lectures sensibles sous la racine canonique ;
- traversal, symlink final et symlink d'ancêtre sont refusés sur les chemins durcis ;
- `SafeFileIO` traverse les composants par `SecureDirectoryStream` lorsque le filesystem le supporte, puis ouvre le fichier final en `NOFOLLOW_LINKS` ; le fallback portable capture chemin réel + identité filesystem de chaque composant avant ouverture et les revalide immédiatement après l'ouverture finale ;
- SCIP relit ses sources canoniques via la même frontière et vérifie ses bounds protobuf sans overflow arithmétique ;
- skills/customisations projet utilisent la frontière commune ;
- la découverte native partage `ContextDiscoveryLimits` avant sélection de tokens ;
- tout fichier texte non exclu est indexé ([multi-language.md](multi-language.md)) ; les fichiers sensibles sont écartés par leur chemin, sur une liste fermée dont les limites sont dans [indexing-pipeline.md](indexing-pipeline.md#fichiers-sensibles) ;
- `NEXUS_MAX_INDEX_FILES` conserve son nom historique mais borne toutes les entrées non racine rencontrées par le walk, y compris les répertoires et entrées ensuite ignorées ;
- les rebuilds d'index dérivés ne conservent plus le corpus source complet en heap : les documents sont flushés par batches bornés à 128 fichiers / 16 MiB ;
- l'analyse Java locale refuse un fichier de plus de **20 000 symboles** ou **10 000 imports**, avant matérialisation des collections de faits, un fichier à la syntaxe invalide ou à l'imbrication trop profonde : il reste trouvable par son texte, sans symboles, avec le diagnostic `INDEX_ANALYSIS_REFUSED`. Un supertype ne fait pas refuser un fichier : au-delà de 10 000 relations (imports et supertypes ensemble), de 1 048 576 caractères de supertypes, ou quand sa référence est trop longue, il est omis avec le diagnostic `INDEX_SUPERTYPE_LIMIT` ;
- un fichier ou un répertoire que le compte NEXUS ne peut pas lire est écarté avec `INDEX_ENTRY_UNREADABLE`, et retiré de l'index s'il y était. Sous Windows, une région verrouillée d'un fichier fait échouer l'indexation : le message nomme le fichier, à écarter par `.nexusignore` ([détail](indexing-pipeline.md#refus-danalyse-et-entrées-illisibles)) ;
- `NEXUS_HOME`, `indexes` et `locks` sont forcés à `0700` sur POSIX ; le fichier SQLite est forcé à `0600` ;
- les chemins persistants NEXUS durcis concernés sont refusés lorsqu'ils sont symboliques ;
- sur les filesystems exposant une vue ACL, chaque répertoire/fichier sensible créé ou durci est inspecté, pas seulement la racine `NEXUS_HOME` ;
- le principal utilisateur courant est résolu via le `UserPrincipalLookupService` lorsque possible et les principaux Windows privilégiés sont comparés exactement (`NT AUTHORITY\SYSTEM`, `BUILTIN\Administrators`, `CREATOR OWNER`) au lieu d'utiliser des suffixes ambigus ;
- `NEXUS_REQUIRE_PRIVATE_STORAGE=true` transforme une ACL sensible inattendue, un échec d'inspection ACL ou l'absence simultanée de vues POSIX/ACL en échec fermé ; par défaut NEXUS conserve le comportement diagnostic sans réécriture destructive des ACL Windows ;
- la sémantique du lock projet est qualifiée avec **deux JVM distinctes** sur Linux et Windows locaux ;
- la mutation déterministe validation→ouverture où le fichier final devient un symlink échoue fermée via `SafeFileIO`.

Sur Windows/filesystems sans vue POSIX, NEXUS conserve les ACL natives au lieu de les réécrire naïvement. Par défaut, l'inspection ACL avertit lorsqu'un principal inattendu dispose de droits sensibles afin de ne pas retirer par erreur SYSTEM/Administrators ou casser une politique d'entreprise. Les environnements qui exigent une preuve de confidentialité du stockage activent `NEXUS_REQUIRE_PRIVATE_STORAGE=true` et obtiennent alors un refus explicite si cette preuve échoue.

Le contrat de support courant reste volontairement borné aux filesystems locaux qualifiés Linux/Windows. Une fixture **SMB 3.1.1 loopback Windows** est désormais qualifiée comme preuve ciblée (round-trip UNC + lock inter-JVM), mais SMB/CIFS général, NFS, volumes distribués/synchronisés et montages à sémantique spéciale restent non supportés faute de qualification multi-client, panne/reconnexion et stockage complet SQLite/Lucene. Voir [`filesystem-support.md`](filesystem-support.md) et SEC-0082.

Limite résiduelle : sur les providers Java ne fournissant pas `SecureDirectoryStream`, la capture/revalidation de l'identité filesystem réduit encore la fenêtre TOCTOU et détecte les substitutions visibles entre validation et ouverture. Elle ne prétend toutefois pas supprimer mathématiquement un échange puis rétablissement extrêmement rapide par un acteur local hostile, ni les sémantiques particulières de hard-links/points de montage.

### Git local

- commits, historique et chemins modifiés sont bornés ;
- les statuts sont filtrés aux cibles ;
- un fichier soumis à un filtre Git (Git LFS compris) n'a ni statut ni diff, avec un diagnostic ([détail](git-context.md#aucune-commande-du-dépôt)) ;
- les diffs utilisent un sink à capacité fixe et sont tronqués déterministiquement ;
- un test de diff massif empêche le retour à un buffer extensible non borné ;
- l'enrichisseur de récence de recherche ne scanne plus les diffs complets : il refuse plus de 512 chemins candidats et borne les entrées modifiées par commit/cumul avant de dégrader fail-open vers les candidats non enrichis ; il mémorise les chemins modifiés par (dépôt, HEAD) dans ces bornes et, au-delà, filtre Git aux chemins candidats ([détail](git-context.md#cache-des-runtimes-longue-durée)) ;
- les runtimes longue durée REST/MCP utilisent un cache mémoire LRU borné à `FederatedScopePolicy.MAX_PROJECTS` résultats, validé par HEAD/status/diffs avant chaque hit ;
- la CLI et les usages one-shot conservent le recalcul operation-scoped.

### Recherche et fédération

- maximum de 100 projets uniques ;
- validation de cardinalité avant résolution/readiness ;
- CLI, application et MCP partagent le contrat ;
- le travail préparatoire du contexte fédéré est borné indépendamment du budget final ;
- les limites publiques REST utilisent les politiques centrales de résultats et de budget contexte ;
- une requête Lucene analysée est bornée à **128 termes uniques** avant expansion sur les cinq champs de recherche ;
- la recherche lexicale ignore la casse et les signes diacritiques, mais ne plie ni `œ`, `æ`, `ß`, `ø`, ni les formes fléchies (`index`, `indexation`) ; la recherche de symboles reste sensible aux accents ([détail](search-ranking.md#openspec-lexical-text-analysis)) ;
- la recherche fuzzy de symboles réutilise une seule projection bornée à **8 termes** de **128 caractères maximum** pour la collecte, le scoring exact/fuzzy et le score de chemin ;
- REST/MCP conservent des readers/searchers Lucene bornés entre requêtes, avec writers toujours operation-scoped afin de préserver les verrous inter-processus ;
- un projet retiré par un autre processus n'est plus servi, mais un serveur REST/MCP qui a déjà interrogé ce projet garde son lecteur Lucene en cache jusqu'à son éviction ou l'arrêt du serveur ; sous Windows, ses fichiers restent verrouillés et le retrait signale le répertoire à supprimer.
- la comparaison de deux contextes est bornée à 1 048 576 octets pour les deux documents : deux contextes proches du budget maximal ne se comparent qu'après retrait de leurs contenus ([limites](context-building.md#limites)).

Le champ `constraints` existe encore dans certains contrats DTO/records pour compatibilité, mais aucune sémantique n'est implémentée : une map non vide est rejetée explicitement.

### Code Intelligence externe

- JDT LS reste opt-in ;
- un échec de JDT LS (démarrage, délai, protocole) sur une racine approuvée fait passer le projet en `FAILED`, quel que soit le canal, `index_project` avec `deepJava` par MCP compris ; ses recherches sont refusées jusqu'à une indexation réussie, que l'indexation standard suffit à rétablir ;
- `--deep-java` exige désormais que la racine canonique exacte du repository figure dans `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS` avant le démarrage du subprocess ; une racine parente n'approuve pas implicitement ses descendants ;
- cette frontière de confiance est distincte de l'authentification REST : un appel REST autorisé ne peut pas forcer JDT LS à démarrer sur un repository qui n'est pas localement approuvé ;
- les tâches externes sont bornées en temps et à **8 workers actifs maximum** à l'échelle JVM ;
- l'ouverture du circuit-breaker et la validation+démarrage d'un nouveau worker sont linéarisées par provider afin d'éliminer la fenêtre check-then-start après timeout ;
- le framing JDT LS borne message (16 MiB), headers (64 KiB), ligne de header (8 KiB) et queue entrante (256) ;
- le subprocess JDT LS reçoit une allowlist d'environnement minimale (runtime, chemins utilisateur/temp et outils de build usuels) ; tokens NEXUS/CI/cloud, `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS`, sockets d'agents et allowlist de confiance JDT ne sont pas hérités ;
- saturation ou framing invalide déclenchent un échec fermé et l'arrêt de la session concernée ;
- `CodeIntelligenceMetadataPolicy` borne les chemins, noms, qualified names, signatures, références et providers en octets UTF-8 ;
- un snapshot est refusé au-delà de **100 000 symboles**, **250 000 relations** ou **64 MiB de métadonnées UTF-8 cumulées**, et ces bornes sont contrôlées avant la canonicalisation/déduplication secondaire ;
- `index.scip` reste borné à **256 MiB** et un message protobuf à **16 MiB** ; les variables `NEXUS_MAX_SCIP_INDEX_BYTES` / `NEXUS_MAX_SCIP_MESSAGE_BYTES` peuvent uniquement réduire ces ceilings, jamais les agrandir.

La composition de production courante n'expose pas un provider Java tiers arbitraire : SCIP est importé localement et JDT LS est déjà isolé dans un subprocess. `ExternalTaskRunner` conserve néanmoins une défense générique pour les intégrations in-process : timeout, interruption, maximum 8 workers réels, maintien du slot jusqu'à terminaison et circuit-breaker. Une isolation processus générique ne sera introduite que si un cas réel remplit les conditions du [registre des risques](../architecture/risks/register.md) ; ce n'est pas un défaut actif du runtime actuel.

La politique de confiance JDT réduit explicitement la surface d'exécution sur dépôt non fiable, mais elle n'est pas une sandbox. Une racine déclarée fiable reste exécutée avec les droits du compte NEXUS ; seuls des repositories effectivement approuvés doivent donc être ajoutés à `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`.

### SQLite et verrous d'indexation

SQLite reste canonique. V004 invalide les index historiques contenant des plages de symboles impossibles ; V005 impose ensuite :

```text
start_line >= 1
end_line >= start_line
```

Les index Lucene restent dérivés et reconstructibles.

La libération du verrou inter-processus ne transforme plus une mutation déjà validée en faux échec lorsque `FileLock.release()` signale une erreur mais que la fermeture du channel réussit effectivement. Une erreur de fermeture du channel reste propagée et conserve l'échec de release en exception supprimée.

### REST et management

- listener applicatif par défaut : `127.0.0.1:8080` ;
- health/metrics sont isolés sur le listener de management `127.0.0.1:9000` ;
- `/q/*` n'est pas servi par le listener applicatif ;
- hors loopback, le démarrage échoue fermé si transport sécurisé effectif, token généré par CSPRNG conforme au gate structurel ou allowlist de racines ne sont pas démontrés ;
- sur loopback, un token robuste est désormais requis par défaut ; l'ancien mode local sans authentification n'est disponible qu'avec l'opt-out explicite `NEXUS_REST_TRUST_LOCAL=true` ;
- `NEXUS_REST_HARDEN_LOCAL=true` exige en plus une allowlist de racines et prend priorité sur `NEXUS_REST_TRUST_LOCAL` ;
- le profil de test Quarkus déclare explicitement `nexus.rest.trust-local=true`, de sorte que les tests fonctionnels non liés à l'authentification ne dépendent pas d'une exception implicite du runtime ;
- l'installateur Windows génère un token CSPRNG lorsque REST natif est sélectionné sans token fourni, puis réutilise la même valeur pour Docker dans un déploiement combiné.

Le gate structurel du token vérifie longueur et diversité de caractères pour éliminer des valeurs manifestement faibles ; il ne mesure pas l'entropie cryptographique et ne remplace pas une génération CSPRNG.

Le listener de management est volontairement loopback-only et ne doit pas être publié par un reverse proxy. Le runtime Docker et Compose sondent ce listener via le probe embarqué `/usr/local/bin/nexus-healthcheck`, sans exposer le port management.

### Sémantique / Ollama / secrets

- sémantique désactivé par défaut ;
- Ollama HTTP sans opt-in est limité aux adresses de bouclage ; un endpoint distant doit utiliser HTTPS ;
- `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true` est l'exception administrative explicite pour HTTP distant ;
- credentials intégrés dans `NEXUS_OLLAMA_BASE_URL` refusés ;
- secrets à forte confiance redigés avant embeddings et avant restitution des fragments de contexte ;
- les troncatures embedding/excerpt ne coupent plus une paire surrogate UTF-16 ;
- un index sémantique d'un autre [profil](semantic-search.md#protection-des-secrets) est reconstruit ;
- un fichier donne au plus 32 vecteurs, un par segment de 12 000 caractères (`NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE`, 256 au plus) ; au-delà, la fin du fichier n'est pas dans l'index sémantique et le rapport d'indexation porte `INDEX_SEMANTIC_SEGMENT_LIMIT` ; l'index lexical couvre tout le fichier ;
- une recherche sémantique interroge l'index vectoriel au plus 16 fois ; si quelques fichiers très découpés occupent toutes ces requêtes, elle rend moins de fichiers que demandé ; seul le journal le signale, la sortie de recherche CLI, REST et MCP n'ayant pas de champ de diagnostic ;
- le segment d'un candidat sémantique est servi depuis sa première ligne, dans la moitié du budget de tâche : avec le budget par défaut de 2 000 tokens, un sujet placé après les 3 500 premiers caractères environ d'un segment n'est pas dans le contexte ([budget nécessaire](semantic-search.md#openspec-semantic-embedding-indexing)) ;
- le nombre de segments est borné par fichier, sans borne globale par projet ;
- un fichier dont une valeur sensible dépasse 4 096 caractères est exclu des index lexical et sémantique et des contextes (diagnostics `INDEX_REDACTION_LIMIT` et `CONTEXT_REDACTION_LIMIT`) ; il reste dans l'index structurel ;
- une indisponibilité provider dégrade la recherche de façon sûre ; un commit sémantique corrompu est reconstruit dans une génération publiée atomiquement, en conservant les anciens fichiers tant que des lecteurs externes peuvent les utiliser (voir DATA-0074 et la procédure de quarantaine) ;
- `.github/workflows/semantic-search-qualification.yml` exécute le vrai benchmark (corpus réduit sur PR, corpus `full` sur `main` après fusion, c'est-à-dire le dépôt sans documents datés, archives d'ADR, specs OpenSpec de référence, tests ni sources de contrôle, manuel et mensuel) avec Ollama `0.33.3` vérifié par SHA-256 repository-pinned et `qwen3-embedding:0.6b`, puis applique des seuils de qualité/non-régression et conserve le rapport comme artefact.

La redaction conservatrice réduit les fuites accidentelles mais ne remplace pas un scanner de secrets spécialisé.

### CI, release et supply-chain

- exact-head explicite pour NEXUS CI/CodeQL ;
- OSV, CodeQL, Trivy et SBOM actifs ;
- Maven/JDT LS et le runtime Ollama de qualification sont vérifiés contre des ancres versionnées indépendantes ;
- le gate `test-final-audit-contracts.sh` verrouille maintenant aussi la confiance JDT, les plafonds de métadonnées décodées, les ceilings SCIP non extensibles, le matching ACL exact, le mode de stockage privé, la revalidation filesystem, la qualification sémantique réelle, la non-adoption mesurée du Vector API et la linéarisation du circuit-breaker ;
- le gate Windows Installer couvre désormais `core/src/**`, `adapters/**`, les POM et le wrapper Maven ;
- les images Docker builder/runtime sont épinglées par digest et les Dockerfiles n'exécutent plus de `apt-get` dépendant de l'état courant d'un miroir ;
- image Docker construite une fois, qualifiée puis publiée sans rebuild ;
- GHCR preflight fail-closed avec reprise idempotente uniquement pour le même contenu ;
- Dependabot cible `main` ;
- les contrats documentaires courants sont vérifiés automatiquement par NEXUS CI ;
- les changements de frontière filesystem déclenchent une qualification locale dédiée Linux/Windows ;
- la preuve SMB sélectionnée dispose d'un gate Windows séparé qui crée un vrai partage SMB, impose l'usage UNC et conserve les informations protocole/configuration ;
- NEXUS CI, CodeQL et OSV couvrent aussi les pushes sur `main` en défense en profondeur ; Docker Distribution écoute directement les pushes `main`, et Scale Benchmark, Scanner Corpus Benchmark et Windows Installer sont réutilisés par des callers `Main Push ...` avec leurs filtres de chemins respectifs.

Le Vector API reste volontairement **non activé par défaut** : la qualification ABBA same-runner a montré un léger gain global mais une légère régression du p95 graphe. Une adoption future exige une nouvelle mesure démontrant un bénéfice robuste sans régression des chemins critiques.

## Modèle de menace : injection d'instructions par un dépôt indexé

Un dépôt indexé peut porter des instructions rédigées par un tiers (`AGENTS.md`, `CLAUDE.md`, `SKILL.md`, références `@chemin`) que NEXUS sert comme contexte. Le modèle complet (acteur, vecteurs, bornes) est dans [`SECURITY.md`](../../SECURITY.md) ; chaque élément servi par `build_context` et `explain_context` (et leurs variantes fédérées) porte `origin` = `repository` et `trust` = `untrusted` (SEC-0094). Les extraits de recherche, les signatures de symboles et les usages ne sont pas marqués : ils viennent du même dépôt et se traitent aussi comme non fiables. Limites restantes : pas de désactivation par projet des sources `INSTRUCTION` et `SKILL`, et `vendor/`, `third_party/` et les sous-modules sont découverts comme le reste du dépôt ; ces réserves restent ouvertes.

## Contrôle de gouvernance externe au code

La protection GitHub de `main` est un état repository-admin, pas un fichier versionné. Le contrat attendu est décrit dans [`branch-governance.md`](branch-governance.md).

Le ruleset GitHub actif `Protect main` protège `main`, impose le passage par pull request et le merge commit, interdit suppression/non-fast-forward et exige les checks permanents approuvés. Après toute modification repository-admin, cet état doit être revalidé par API.

NEXUS est actuellement un projet à **un seul mainteneur**. L'absence d'approbation humaine distincte est un choix explicite du modèle solo ; elle n'est pas suivie comme finding. Toute évolution de cette politique doit être décidée explicitement avant de modifier les règles GitHub.

## Watch items

Les sujets suivants ne doivent pas être changés sans mesure ou scénario reproductible :

- isolation processus générique uniquement si un provider in-process concret démontre un comportement non coopératif ;
- extension de support vers un filesystem réseau/distribué précis : elle exige désormais de dépasser la preuve SMB loopback et de qualifier le protocole/configuration réellement visé, idéalement multi-client avec injection de panne ;
- toute évolution au-delà de l'index FTS5 trigram livré par la migration V008 pour les recherches substring (autre tokenizer, autre moteur, seuil sous 3 caractères) ;
- réévaluation du Vector API uniquement après nouvelle qualification same-runner.

Le watch item légal #55 reste un gate conditionnel pour toute dépendance ou modalité de redistribution inhabituelle ; il ne déclenche aucune modification tant qu'un candidat concret n'existe pas.

## Règle de clôture audit

Un finding n'est déclaré fermé que si :

1. le comportement est implémenté ;
2. les preuves/tests/benchmarks exigés existent ;
3. la documentation correspond au code ;
4. les gates applicables sont verts sur le HEAD exact ;
5. les contrôles GitHub externes réellement requis par la politique courante sont effectivement configurés lorsqu'ils font partie du finding.

Voir aussi [`ci-and-supply-chain.md`](ci-and-supply-chain.md), [`release-and-recovery.md`](release-and-recovery.md), [`rest-api.md`](rest-api.md), [`semantic-search.md`](semantic-search.md), [`filesystem-support.md`](filesystem-support.md) et [`branch-governance.md`](branch-governance.md).