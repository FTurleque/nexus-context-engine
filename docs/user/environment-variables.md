# Variables d'environnement

Réglages lus par NEXUS au démarrage, avec leur défaut. Seul REST en exige un, son token. `NEXUS_LOG_LEVEL` est sans effet sur REST ; `NEXUS_REST_*` et `NEXUS_DOCKER_HOST_FORWARD_ADDRESS` ne concernent que REST ; les autres valent partout.

Une valeur hors de ses bornes est refusée avec un message, sauf :

- un niveau de journal inconnu, ignoré avec un avertissement ;
- `NEXUS_JDTLS_*` sans `NEXUS_JDTLS_HOME`, et les réglages de la recherche par le sens quand elle est désactivée : ils ne sont pas lus ;
- une racine JDT LS absente ou invalide, ignorée ;
- `NEXUS_REST_EXPOSURE_MODE`, `NEXUS_RUNTIME` et `NEXUS_DOCKER_HOST_FORWARD_ADDRESS`, non contrôlés quand REST écoute sur le poste.

Avec une borne invalide, REST ne démarre pas ; la ligne `NEXUS REST ne démarre pas` de son journal en donne la raison.

## Stockage et journal

| Variable | Rôle | Défaut | Bornes | Source |
|---|---|---|---|---|
| `NEXUS_HOME` | répertoire de la base, des index et des verrous | `.nexus` dans le dossier personnel | un chemin | `NexusPaths` |
| `NEXUS_REQUIRE_PRIVATE_STORAGE` | refuse de démarrer si le stockage peut être lu par un autre compte | `false` | `true` ou `false` | `NexusPaths` |
| `NEXUS_REQUIRE_STRICT_PATH_IO` | refuse la lecture d'un fichier quand le système ne protège pas tout son chemin | `false` | `true` ou `false` | `SecurityPolicy` |
| `NEXUS_LOG_LEVEL` | niveau du journal | `INFO`, `WARNING` pour les bibliothèques | `ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR`, `OFF` | `LogLevelConfiguration` |

## Indexation

| Variable | Rôle | Défaut | Bornes | Source |
|---|---|---|---|---|
| `NEXUS_MAX_INDEX_FILES` | entrées parcourues par projet | `100000` | 1 à 1 000 000 | `ProjectScanLimits#DEFAULT_MAX_FILES` |
| `NEXUS_MAX_INDEX_TOTAL_BYTES` | octets lus par projet | `2147483648` (2 Gio) | 1 à 16 Gio | `ProjectScanLimits#DEFAULT_MAX_TOTAL_BYTES` |
| `NEXUS_MAX_FILE_SIZE_BYTES` | taille d'un fichier | `8388608` (8 Mio) | 1 à 256 Mio | `ProjectFileLimits#DEFAULT_MAX_FILE_SIZE_BYTES` |
| `NEXUS_MAX_CONCURRENT_INDEXING` | indexations simultanées du processus | `2` | 1 à 16 | `IndexingCapacityGate#DEFAULT_MAX_CONCURRENT_INDEXING` |

## Analyse de code externe

| Variable | Rôle | Défaut | Bornes | Source |
|---|---|---|---|---|
| `NEXUS_CODE_INTELLIGENCE_TIMEOUT_SECONDS` | délai d'un fournisseur externe, en secondes | `180` | 1 à 3 600 | `ProjectIndexingService#DEFAULT_PROVIDER_TIMEOUT` |
| `NEXUS_JDTLS_HOME` | installation de JDT LS ; permet l'analyse Java profonde, lancée par `--deep-java` ou `deepJava` | aucun | un chemin | `JdtConfiguration` |
| `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS` | racines exactes où JDT LS peut démarrer | aucune : JDT LS refuse tout projet | chemins séparés par `;` sous Windows, `:` ailleurs | `BoundedJdtProcessBuilder` |
| `NEXUS_JDTLS_JAVA` | commande Java qui lance JDT LS | `java` | une commande | `JdtConfiguration` |
| `NEXUS_JDTLS_TIMEOUT_SECONDS` | délai de JDT LS, en secondes | `120` | 1 à 3 600 | `JdtConfiguration#DEFAULT_TIMEOUT_SECONDS` |
| `NEXUS_JDTLS_MAX_SYMBOLS` | symboles analysés par JDT LS | `250` | 1 à 10 000 | `JdtConfiguration#DEFAULT_MAX_SYMBOLS` |
| `NEXUS_MAX_SCIP_INDEX_BYTES` | taille d'un index SCIP importé | `268435456` (256 Mio) | 1 à 256 Mio | `ScipIndexLimits#DEFAULT_MAX_INDEX_BYTES` |
| `NEXUS_MAX_SCIP_MESSAGE_BYTES` | taille d'un message d'index SCIP | `16777216` (16 Mio) | 1 à 16 Mio | `ScipIndexLimits#DEFAULT_MAX_MESSAGE_BYTES` |

## Contexte et plusieurs projets

| Variable | Rôle | Défaut | Bornes | Source |
|---|---|---|---|---|
| `NEXUS_CONTEXT_DISCOVERY_MAX_VISITED_ENTRIES` | entrées visitées pour trouver instructions et skills | `100000` | 1 à 1 000 000 | `ContextDiscoveryLimits#DEFAULT_MAX_VISITED_ENTRIES` |
| `NEXUS_CONTEXT_DISCOVERY_MAX_CANDIDATES` | instructions et skills retenus avant le choix | `5000` | 1 à 100 000 | `ContextDiscoveryLimits#DEFAULT_MAX_CANDIDATE_RESOURCES` |
| `NEXUS_CONTEXT_DISCOVERY_MAX_BYTES` | octets lus pour les trouver | `33554432` (32 Mio) | 1 à 512 Mio | `ContextDiscoveryLimits#DEFAULT_MAX_CUMULATIVE_BYTES` |
| `NEXUS_CONTEXT_DISCOVERY_MAX_MILLIS` | durée de cette découverte, en millisecondes | `15000` | 1 à 120 000 | `ContextDiscoveryLimits#DEFAULT_MAX_ELAPSED_MILLIS` |
| `NEXUS_MAX_CONTEXT_MATERIALIZATION_BYTES` | octets lus pour écrire les extraits d'un contexte | `67108864` (64 Mio) | 1 à 512 Mio | `ContextMaterializationLimits#DEFAULT_MAX_CUMULATIVE_BYTES` |
| `NEXUS_MAX_CONTEXT_MATERIALIZATION_FILES` | fichiers ouverts pour ces extraits | `10000` | 1 à 100 000 | `ContextMaterializationLimits#DEFAULT_MAX_OPENED_FILES` |
| `NEXUS_MAX_CONTEXT_MATERIALIZATION_MILLIS` | durée de cette lecture, en millisecondes | `30000` | 1 à 300 000 | `ContextMaterializationLimits#DEFAULT_MAX_DURATION_MILLIS` |
| `NEXUS_FEDERATION_DEADLINE_SECONDS` | durée d'une demande sur plusieurs projets, en secondes | `60` | 1 à 600 | `FederationDeadlinePolicy#DEFAULT_DURATION` |

## Recherche par le sens

| Variable | Rôle | Défaut | Bornes | Source |
|---|---|---|---|---|
| `NEXUS_SEMANTIC_PROVIDER` | active la recherche par le sens | désactivée | `ollama`, `disabled` ou `off` | `SemanticSearchConfiguration` |
| `NEXUS_SEMANTIC_RRF_WEIGHT` | poids du sens dans le classement | `8.0` | plus de 0, au plus 10 | `SemanticSearchConfiguration#DEFAULT_SEMANTIC_RRF_WEIGHT` |
| `NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE` | segments vectorisés par fichier ; le changer reconstruit l'index | `32` | 1 à 256 | `SemanticSearchConfiguration#DEFAULT_MAX_SEGMENTS_PER_FILE` |
| `NEXUS_OLLAMA_BASE_URL` | adresse d'Ollama | `http://localhost:11434` | HTTPS hors du poste | `OllamaEmbeddingProvider` |
| `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA` | admet HTTP vers un Ollama distant : le code envoyé circule alors en clair | `false` | `true` ou `false` | `SemanticSearchConfiguration` |
| `NEXUS_OLLAMA_EMBEDDING_MODEL` | modèle d'embeddings | `qwen3-embedding:0.6b` | un modèle installé | `OllamaEmbeddingProvider` |
| `NEXUS_OLLAMA_EMBEDDING_DIMENSIONS` | dimensions des vecteurs | `1024` | 1 à 1 024 | `OllamaEmbeddingProvider#DEFAULT_DIMENSIONS` |
| `NEXUS_OLLAMA_TIMEOUT_SECONDS` | délai d'une requête Ollama, en secondes | `120` | 1 à 600 | `OllamaEmbeddingProvider#DEFAULT_TIMEOUT` |

## API REST et Docker

| Variable | Rôle | Défaut | Bornes | Source |
|---|---|---|---|---|
| `NEXUS_REST_API_TOKEN` | token demandé à chaque client | aucun : REST refuse de démarrer | 32 octets au moins, tirés au hasard | `NexusRestSecurity` |
| `NEXUS_REST_TRUST_LOCAL` | dispense du token sur le poste : tout programme local peut alors lire l'index | `false` | `true` ou `false` | `NexusRestSecurity` |
| `NEXUS_REST_HARDEN_LOCAL` | exige sur le poste un token robuste, `NEXUS_REST_ALLOWED_PROJECT_ROOTS`, `NEXUS_REQUIRE_PRIVATE_STORAGE=true` et `NEXUS_REQUIRE_STRICT_PATH_IO=true` ; prime sur la précédente | `false` | `true` ou `false` | `NexusRestSecurity` |
| `NEXUS_REST_ALLOWED_PROJECT_ROOTS` | dossiers où un projet peut être ouvert | aucun : tous sur le poste, obligatoire à distance | chemins séparés par `;` | `NexusRestProjectRootPolicy` |
| `NEXUS_REST_EXPOSURE_MODE` | façon d'exposer REST hors du poste ; en HTTPS, mêmes exigences que `NEXUS_REST_HARDEN_LOCAL` | aucun | `direct-https`, `reverse-proxy-https`, `loopback-forward` | `NexusRestSecurity` |
| `NEXUS_RUNTIME` | `docker` dans un conteneur : REST et l'adresse d'Ollama en dépendent | aucun | `docker` | `SemanticSearchConfiguration` |
| `NEXUS_DOCKER_HOST_FORWARD_ADDRESS` | adresse de l'hôte qui publie le port | aucun | une adresse de bouclage | `NexusRestSecurity` |

`NEXUS_REST_HOST` et `NEXUS_REST_PORT`, adresse et port de REST, ne sont lus que par le lanceur Windows (défauts `127.0.0.1` et `8080`) et le conteneur (`0.0.0.0` et `8080`).

Le Compose livré fixe `NEXUS_HOME` à `/data/nexus`, `NEXUS_REST_ALLOWED_PROJECT_ROOTS` à `/workspace` et l'adresse de l'hôte. `NEXUS_REST_EXPOSURE_MODE` y vaut par défaut `loopback-forward`, et `NEXUS_RUNTIME` `docker`. Il ne transmet ni `NEXUS_JDTLS_*`, ni `NEXUS_REST_TRUST_LOCAL`, ni `NEXUS_REST_HARDEN_LOCAL`. Port et adresse publiés, `NEXUS_DOCKER_*` : [distribution Docker](docker-installation.md).
