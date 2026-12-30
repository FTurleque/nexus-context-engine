# Section 10 — Exigences de qualité

## 10.1 Priorités

| Priorité | Attribut | Objectif mesurable |
|---|---|---|
| 1 | **Correctness** | résultats, budgets et états publiés déterministes et cohérents |
| 2 | **Sécurité locale/distante** | confinement filesystem, secrets, transports externes et REST fail-closed |
| 3 | **Résilience bornée** | travail externe, découverte, recherche et protocoles bornés avant épuisement de ressources |
| 4 | **Indépendance fournisseur** | aucune dépendance obligatoire vers LLM/IDE/orchestrateur |
| 5 | **Opérabilité** | health/readiness, métriques, recovery documenté, distributions qualifiées |
| 6 | **Supply-chain** | vulnérabilités, licences, SBOM et image Docker contrôlés avant intégration/publication |

## 10.2 Scénarios de qualité actifs

Les numéros QS sont ceux de [`scenarios.md`](../quality/scenarios.md), qui donne la couverture de chacun.

### Déterminisme du ranking (QS-01)

Deux appels identiques sans mutation du repository doivent produire les mêmes candidats, ordre, scores et budget consommé. Tolérance : 0 divergence non expliquée.

### Confinement filesystem et stockage (QS-02, QS-03)

Un chemin sortant de la racine ou passant par un symlink sur une frontière durcie ne doit pas provoquer une lecture externe. Sur POSIX, le stockage NEXUS doit rester privé (`0700` répertoires, `0600` SQLite). Sur Windows, les ACL natives ne doivent pas être remplacées destructivement ; `NEXUS_REQUIRE_PRIVATE_STORAGE=true` permet d'exiger un échec fermé si la confidentialité ne peut pas être démontrée.

Lorsque `SecureDirectoryStream` est absent, le fallback `SafeFileIO` doit capturer puis revalider chemin réel et identité filesystem autour de l'ouverture finale. Une substitution visible doit fermer le channel et échouer avant toute lecture.

### Exclusion mutuelle inter-processus (QS-04)

Deux processus partageant le même `NEXUS_HOME` local et le même projet ne doivent pas publier deux mutations concurrentes. Mutex JVM + `FileLock` OS ; 0 corruption tolérée.

### Budget de contexte et découverte (QS-05)

`ContextBundle.estimatedTokens` ne dépasse jamais le budget final. La découverte native consomme en plus `ContextDiscoveryBudget` (visites, candidats, octets, deadline) avant la sélection. Pour la fédération, le travail préparatoire est également borné.

### Démarrage/distribution (QS-26)

CLI, ZIP autonome et distribution Windows doivent démarrer sans checkout Maven sur la machine cible ; le setup Windows embarque son runtime Java.

### Provider/importer en timeout ou non coopératif (QS-06, QS-07)

Une dépendance externe lente ne doit pas bloquer indéfiniment l'appelant. `ExternalTaskRunner` borne le wall-clock et limite à **8 tâches externes réellement actives** à l'échelle JVM. Un provider explicitement demandé qui échoue fait échouer l'indexation et place le projet en `FAILED` ; il n'est pas silencieusement transformé en résultat `READY` dégradé.

La composition de production courante n'exécute pas de provider Java tiers arbitraire : SCIP est importé et JDT LS est déjà un subprocess. Une isolation processus générique supplémentaire ne devient une exigence que si un futur provider in-process démontre de façon reproductible qu'il ignore durablement l'interruption.

### Framing et confiance JDT LS (QS-08)

Avant allocation/accumulation, NEXUS doit imposer :

```text
message       <= 16 MiB
headers       <= 64 KiB
header line   <= 8 KiB
pending queue <= 256 messages
```

Framing invalide/tronqué ou queue saturée ⇒ échec fermé de la session. Avant `Process.start()`, la racine canonique exacte doit être explicitement présente dans `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`.

### Qualité et scale de recherche (QS-09)

Les optimisations doivent être justifiées par benchmark. Une requête Lucene à forte cardinalité est limitée à **128 termes analysés uniques** avant expansion multi-champs afin de ne pas dépasser le budget de clauses.

Le Vector API n'est pas activé par défaut : la mesure ABBA same-runner historique n'a pas montré un gain robuste et univoque. Toute adoption nécessite une nouvelle preuve sans régression des chemins critiques.

### Ajout d'un provider (QS-27)

Un nouveau provider doit rester optionnel, borné, sans couplage imposé aux providers existants et sans introduire de dépendance adaptateur dans le cœur.

### Recovery canonique (QS-19, QS-24)

SQLite reste l'autorité. Un état persistant non-READY impose le chemin de reconstruction prévu ; Lucene reste reconstructible. Le recovery sémantique corrompu dispose d'une procédure rebuild/quarantaine et l'indisponibilité transitoire du provider dégrade la lecture de façon sûre.

### Fédération bornée et fail-fast (QS-10)

Maximum 100 projets uniques, validé avant résolution/readiness. Fair floor, déduplication, refill et budget de travail doivent éviter starvation et travail préparatoire non borné.

### Mutation repository pendant indexation (QS-11)

Le snapshot canonique doit être revalidé avant publication. Si le repository change pendant l'opération, NEXUS échoue fail-closed au lieu de publier un état mixte.

### Graphe et repositories ciblés (QS-12)

Le ranking graphe ne doit pas nécessiter de matérialiser tous les symboles/relations du projet ; projections/voisinages et recherches symbole/usages sont ciblés côté repository.

### Limites cross-surface et contraintes (QS-13, QS-14)

CLI, REST et MCP partagent les politiques centrales de limites. Les endpoints fédérés REST ne doivent pas contourner `ResultLimitPolicy`/`ContextBudgetPolicy`.

Une map `constraints` non vide doit être rejetée explicitement tant qu'aucune sémantique de contrainte n'est implémentée.

### Sécurité REST distante et management (QS-15, QS-16)

Une écoute API hors loopback est refusée si auth, allowlist de racines ou transport effectif sont insuffisants. Le bearer token doit être généré par CSPRNG et satisfaire le gate structurel NEXUS ; ce gate rejette les chaînes manifestement faibles sans prétendre mesurer leur entropie cryptographique.

Health/metrics doivent rester sur le listener management `127.0.0.1:9000`; `/q/*` doit retourner 404 sur le listener applicatif. Le reverse proxy métier ne doit pas publier le listener management.

### Transport sémantique, secrets et qualité réelle (QS-17, QS-18)

Un endpoint Ollama distant doit utiliser HTTPS par défaut. HTTP distant exige `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true`; une URI contenant des credentials est refusée.

Les secrets à forte confiance sont redigés avant embeddings et fragments de contexte. Le [profil sémantique](../../developer/semantic-search.md#protection-des-secrets) force la reconstruction d'un index sémantique construit sous une politique de redaction autre que `secret-redaction-v14`. Une valeur sensible trop longue n'exclut que son fichier : le reste du projet s'indexe.

Une qualification périodique/manuelle doit exécuter `RealSemanticSearchBenchmarkTest` avec un runtime Ollama fixe vérifié par SHA-256, le modèle `qwen3-embedding:0.6b`, un endpoint loopback et des seuils de qualité/non-régression. Le rapport doit être conservé comme artefact.

### Supply-chain reactor (QS-20, QS-22)

- JaCoCo sous les seuils versionnés dans le POM ⇒ échec ;
- vulnérabilité nouvelle en PR ⇒ OSV delta en échec ;
- vulnérabilité dans le SBOM CycloneDX agrégé ⇒ OSV gate en échec ;
- dépendance distribuée sans licence exploitable ⇒ échec ;
- Action contrôlée non épinglée à un SHA ⇒ non conforme ;
- dérive d'un contrat documentaire machine-vérifiable ⇒ NEXUS CI en échec ;
- Maven/JDT LS et les outils de qualification téléchargés à version fixe doivent correspondre à leurs ancres d'intégrité repository-pinned.

### Supply-chain image Docker (QS-21)

- vulnérabilité conforme au seuil bloquant versionné du workflow Trivy ⇒ gate en échec ;
- image publiée depuis `main` ⇒ SBOM et provenance attestés sur le digest publié ;
- l'image publiée est l'image exacte déjà qualifiée, sans rebuild dans `release.yml`.

### Gouvernance `main` (QS-23)

Un merge dans `main` passe par une pull request et des checks verts sur le SHA candidat, imposés par le ruleset `Protect main` et non par les seuls workflows ; aucune seconde approbation humaine n'est exigée : [gouvernance](../overview.md#gouvernance).

### Métadonnées Code Intelligence bornées (QS-28)

Tous les providers/importers doivent converger vers les plafonds communs : champs UTF-8 bornés, **100 000 symboles**, **250 000 relations**, **64 MiB de métadonnées UTF-8 cumulées** maximum par snapshot avant canonicalisation/déduplication.

## 10.3 Watch items qualité

- isolation processus plus forte uniquement pour un provider in-process concret et reproductiblement non coopératif ;
- extension vers un filesystem réseau/distribué précis après qualification de ses vraies sémantiques ;
- moteur au-delà de l'index FTS5 trigram livré (V008) uniquement si les benchmarks le justifient ;
- revue juridique des dépendances inhabituelles ;
- réévaluation du Vector API uniquement après nouvelle mesure same-runner probante.

Ces sujets ne justifient pas un changement d'architecture sans benchmark, fixture ou incident démontrant le besoin.

## 10.4 Baselines et preuve

Les métriques historiques restent utiles pour comparer les régressions (par exemple hit@3, MRR@3, temps d'indexation et latences). Elles sont conservées dans les documents d'itération/benchmark dédiés.

**Elles ne constituent pas une preuve de qualification de l'état courant.** Pour un merge, une release ou une promotion, utiliser uniquement les checks attachés au **SHA exact** concerné. Pour le sémantique réel, utiliser en plus le dernier rapport du workflow dédié correspondant à la version/runtime qualifiés.

Voir également [`../quality/scenarios.md`](../quality/scenarios.md), [`../../developer/current-limitations.md`](../../developer/current-limitations.md) et [`../../developer/ci-and-supply-chain.md`](../../developer/ci-and-supply-chain.md).
