# Recherche sémantique optionnelle

## Statut

La capacité sémantique est **strictement opt-in**. Elle s'active de la même façon pour CLI, REST et MCP.

Sans configuration :

```java
NexusApplication.create(paths)
```

résout la configuration sémantique de l'environnement (`NexusApplicationFactory`) en mode désactivé. Aucun provider d'embeddings ni index sémantique n'est créé.

## Activation commune

```powershell
$env:NEXUS_SEMANTIC_PROVIDER = "ollama"
```

Variables :

```text
NEXUS_SEMANTIC_PROVIDER                 ollama | disabled/off
NEXUS_SEMANTIC_RRF_WEIGHT               8.0 par défaut, <= 10
NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE    32 par défaut, entre 1 et 256
NEXUS_OLLAMA_BASE_URL                   http://localhost:11434 par défaut
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA      false par défaut
NEXUS_OLLAMA_EMBEDDING_MODEL            qwen3-embedding:0.6b par défaut
NEXUS_OLLAMA_EMBEDDING_DIMENSIONS       1024 par défaut
NEXUS_OLLAMA_TIMEOUT_SECONDS            120 par défaut
```

L'activation programmable reste disponible avec `SemanticSearchConfiguration.enabled(...)` pour les tests/intégrations spécialisées.

### Politique transport Ollama

Une URL HTTP est autorisée sans opt-in uniquement lorsqu'elle cible une adresse de bouclage (`localhost`, `127.0.0.0/8`, `::1`). Un endpoint distant doit utiliser HTTPS.

L'exception volontaire pour un environnement administré exige :

```text
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true
```

Cette option doit rester exceptionnelle : elle autorise le transport du contenu d'embedding sur HTTP. Les credentials intégrés directement dans l'URI Ollama sont refusés.

En runtime Docker, une URL de bouclage configurée est adaptée vers `host.docker.internal` après validation de la politique ; une URL distante n'est jamais réécrite.

## Protection des secrets

Avant chaque embedding, `SemanticIndexingService` applique une redaction conservatrice des secrets à forte confiance : clés privées, tokens structurés connus, JWT, affectations évidentes de mots de passe/secrets et credentials d'URI. La redaction est également appliquée aux excerpts sémantiques.

Le profil d'index sémantique est `content-v14` ; il porte la version de politique `secret-redaction-v14`, la fenêtre d'embedding et la borne de segments par fichier. Un index créé avec un autre profil n'est pas compatible : la prochaine indexation reconstruit les vecteurs. Tout changement du texte vectorisé, y compris le décodage des fichiers, les symboles extraits et le découpage, impose d'incrémenter `CONTENT_PROFILE_VERSION` : une indexation incrémentale garde les vecteurs des fichiers inchangés. Chaque document est redigé une seule fois, en entier, avant son découpage en segments et son envoi au provider : par le pipeline d'indexation, qui marque son contenu comme redigé à la version de politique courante (redaction bornée à trois passes, voir `secret-redaction.md`) et que `SemanticIndexingService` réutilise tel quel, ou par `SemanticIndexingService` lui-même pour un contenu non marqué ou marqué sous une autre version ; un document qu'il est impossible de rediger (valeur sensible de plus de 4 096 caractères) n'est pas envoyé.

Cette protection complète, sans la remplacer, la politique d'exclusion des chemins sensibles du scanner.

## Pipeline

```text
indexation
SearchDocument[]
  ↓ redaction secrets à forte confiance
  ↓ découpage en segments d'une fenêtre de 12 000 caractères au plus
  ↓ lots de 32 par défaut
EmbeddingProvider.embedAll(...)
  ↓
SemanticSearchIndex (Lucene dérivé)

recherche
lexical + symbole + graphe/Git + sémantique
  ↓
SemanticHybridContextRanker
  ↓ RRF k=60, poids sémantique 8 par défaut
résultats explicables
```

`EmbeddingProvider.embedAll` possède un fallback séquentiel pour les providers existants. `OllamaEmbeddingProvider` l'implémente réellement en envoyant plusieurs textes dans une requête `/api/embed`.

### Borne de réponse Ollama

`OllamaEmbeddingProvider` lit la réponse HTTP comme un `InputStream`, sous une limite stricte, avant de la convertir en UTF-8 et de la parser.

Le plafond par défaut est **1 MiB (1 048 576 octets)**. Le lot par défaut contient au plus 32 entrées et un embedding est borné à 1024 dimensions, soit 32 768 floats. En comptant environ 16 octets par valeur JSON (valeur, signe/exposant éventuel et séparateur), cette forme représente environ 512 KiB ; 1 MiB fournit donc une marge supérieure à 2× pour les crochets et métadonnées Ollama sans rendre la protection symbolique.

La lecture consomme au maximum `limite + 1` octets :

- exactement à la limite : réponse acceptée ;
- un octet au-dessus : `IOException` explicite avec provider, opération `/api/embed`, endpoint et limite ;
- réponse chunked ou sans `Content-Length` : même contrôle, car la borne porte sur les octets réellement lus ;
- réponse HTTP non-2xx : body soumis à la même borne avant abréviation du message d'erreur ;
- aucun méga-body n'est inclus dans l'exception d'overflow.

Cette limite n'est pas exposée comme configuration opérationnelle : elle reste une politique interne cohérente avec les bornes de batching/dimensions, ce qui évite qu'une configuration arbitrairement élevée neutralise la protection.

### Empreinte du modèle

Un tag Ollama est mutable. NEXUS lit l'empreinte (`digest`) du modèle configuré dans `GET /api/tags` et l'écrit dans la [provenance de l'index](index-provenance.md#index-sémantique-lucene) ([DATA-0100](../architecture/adr/DATA-0100-identifier-le-modele-d-embeddings-par-son-empreinte.md), proposée). La réponse a la borne de `/api/embed` (1 MiB) ; l'attente est de 10 s au plus, ou moins si `NEXUS_OLLAMA_TIMEOUT_SECONDS` ou l'échéance fédérée est plus courte.

| Situation | Recherche | Indexation |
|---|---|---|
| empreinte égale à celle de l'index | signal sémantique | incrémentale |
| empreinte différente, ou absente de l'index | aucun candidat, `semantic_index_incompatible` | tous les vecteurs recalculés |
| fournisseur indisponible (connexion, délai, tout statut hors 2xx sauf 404, 405 et 501) | aucun candidat, `embedding_provider_unavailable` | voir ci-dessous |
| réponse 2xx inexploitable (JSON illisible, sans `models`, plus de 1 MiB) | aucun candidat, `embedding_model_unverified` | voir ci-dessous |
| 404, 405 ou 501, modèle absent de la liste | identité par le nom seul ; un index qui portait une empreinte est incompatible | idem |
| modèle remplacé pendant l'indexation | — | projet `FAILED` ; la suivante reconstruit |

Sans empreinte lisible, une indexation incrémentale qui ne vectorise rien (aucun changement, suppressions seules) garde l'index et son empreinte. Une indexation qui vectorise vérifie le modèle avant le premier vecteur et le relit avant de publier : si l'une des deux lectures échoue après ses reprises, le projet passe `FAILED` et les vecteurs calculés sont perdus.

La recherche vérifie d'abord l'index local : sans index utilisable, le fournisseur n'est pas appelé. Chaque recherche sémantique ajoute ensuite un appel `GET /api/tags`, un par requête même sur plusieurs projets. Un index Ollama écrit par une version antérieure n'a pas d'empreinte : `nexus index <projet>` le recalcule une fois, sans `--rebuild`.

## Dégradation et récupération

La recherche sémantique est un signal optionnel. Une indisponibilité transitoire du provider d'embeddings ou une panne I/O du Lucene sémantique ne doit donc pas rendre indisponibles les stratégies lexicales et symboliques déjà cohérentes.

En recherche :

- timeout, connexion impossible, HTTP 429 ou HTTP 5xx Ollama → `EmbeddingProviderUnavailableException`, zéro candidat sémantique pour cette requête et poursuite avec les autres stratégies ;
- erreur I/O de lecture/compatibilité du Lucene sémantique → même fallback ;
- chacune de ces recherches journalise un diagnostic stable, `code=embedding_provider_unavailable` ou `code=semantic_index_unavailable` ;
- index sémantique absent ou incompatible (autre modèle, autre profil, autre état canonique) → zéro candidat sémantique, `code=semantic_index_incompatible`, écrit une fois par projet et par génération d'index dans un même processus ;
- dans ces trois cas, `explain=true` ajoute à chaque résultat une raison `signal sémantique absent : …` qui dit pourquoi ; une recherche sans résultat ne le dit que dans le journal ;
- une erreur de protocole ou de contrat, par exemple JSON invalide, dimension incorrecte ou valeur non finie, reste une `IOException` bloquante : elle ne doit pas être masquée comme indisponibilité transitoire. La lecture de l'[empreinte du modèle](#empreinte-du-modèle) fait exception : elle n'interrompt jamais une recherche.

Le retry Ollama est automatique à la requête suivante : aucun circuit ouvert persistant n'est conservé. Une instance de provider qui reçoit temporairement HTTP 503 ou dépasse son timeout peut donc reprendre sans redémarrer NEXUS dès que le service répond à nouveau.

L'**indexation**, elle, reste fail-closed. Si la construction des embeddings ou de l'index dérivé échoue, le projet passe `FAILED` et n'est pas publié `READY`. Cette règle protège la cohérence canonique ; la dégradation sémantique ne s'applique qu'à la lecture d'un projet déjà READY.

Pendant l'indexation, une indisponibilité transitoire (`EmbeddingProviderUnavailableException` : connexion impossible, HTTP 429 ou 5xx) est reprise : l'appel `embedAll` d'un lot est tenté trois fois au plus, après des attentes de 2 s puis 4 s (facteur 2, plafond 10 s), interruptibles. Un **délai dépassé** (`EmbeddingProviderTimeoutException`, sous-classe de la précédente) n'est **pas** repris : un nouvel appel attendrait de nouveau le délai entier et triplerait la durée de l'échec ; il dégrade toujours la recherche comme une indisponibilité. Chaque reprise journalise un avertissement `code=embedding_provider_unavailable` sans texte de document. Si la dernière tentative échoue, le projet passe `FAILED` comme avant, avec toutes les causes conservées. Une erreur de contrat (JSON invalide, dimension incorrecte, valeur non finie, HTTP 400) reste bloquante et n'est jamais reprise : un seul appel, projet `FAILED`.

Pendant l'indexation d'un projet, l'index est tenu en écriture par `ProjectIndexLockManager` : **toute lecture de ce projet** (recherche, construction de contexte) passe par `acquireRead` (`ProjectIndexLockManager#acquireRead`, `processGate.acquireUninterruptibly()`) et **attend sans délai** la fin de l'indexation, reprises et attentes comprises. Le permis de `IndexingCapacityGate` reste aussi tenu pendant ce temps. Pire cas pour un lot, sans plafond cumulé par indexation : un délai dépassé coûte un seul délai (120 s par défaut) ; trois réponses 429 ou 5xx lentes coûtent 3 × le délai + 6 s (366 s par défaut, 1 806 s avec `NEXUS_OLLAMA_TIMEOUT_SECONDS=600`) ; et chaque lot suivant peut recommencer, la reprise n'ayant pas d'état d'un lot à l'autre.

### Procédure normale pour un index sémantique corrompu

La première action est toujours une reconstruction explicite :

```text
nexus index <id-ou-nom> --rebuild
```

Le Lucene sémantique est dérivé de l'index canonique et des fichiers du repository. Un rebuild normal utilise `OpenMode.CREATE` sans supprimer préalablement les fichiers : Lucene conserve la progression des générations et les lecteurs indépendants voient le nouveau commit. Une erreur pendant la construction ne publie pas les documents partiellement ajoutés.

Si le commit `segments_*` est corrompu ou illisible, NEXUS construit un index complet dans `semantic-lucene/recovery-<uuid>`, puis publie atomiquement ce répertoire via `semantic-lucene/current-generation`. Les lecteurs persistants changent de répertoire à leur prochaine opération. Le pointeur est borné, validé et lu sans suivre de lien symbolique. Voir [DATA-0074](../architecture/adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md).

Les anciennes générations corrompues restent présentes pour préserver les fichiers encore ouverts par d'autres processus. Après des récupérations répétées, la procédure de quarantaine ci-dessous permet de récupérer cet espace, après arrêt de tous les processus NEXUS. Un retour à une version antérieure ne comprenant pas `current-generation` exige également une quarantaine du seul index sémantique et sa reconstruction.

La qualification utilise deux instances indépendantes, corrompt physiquement les fichiers de commit et vérifie que le lecteur déjà ouvert suit la récupération. Elle couvre aussi les rebuilds répétés, l'index vide et les changements de dimension sous Windows et Linux.

### Mise en quarantaine manuelle — dernier recours

Ne supprimer ni `nexus.db` ni l'index lexical. Si un problème de filesystem empêche même le rebuild du répertoire dérivé :

1. arrêter **tous** les processus NEXUS utilisant le même `NEXUS_HOME` ;
2. identifier l'UUID exact du projet et le répertoire `${NEXUS_HOME}/indexes/<uuid>/semantic-lucene` ;
3. vérifier que ce chemin reste sous `NEXUS_HOME`, qu'aucun composant n'est un lien symbolique et qu'il s'agit bien du seul répertoire `semantic-lucene` ciblé ;
4. renommer ce répertoire en quarantaine, par exemple `semantic-lucene.quarantine`, plutôt que de le supprimer immédiatement ;
5. relancer `nexus index <uuid> --rebuild` ;
6. vérifier que le projet revient `READY` et qu'une recherche fonctionne ;
7. seulement après cette validation, supprimer la quarantaine.

Cette procédure conserve une possibilité de rollback opérateur et limite l'action manuelle au cache vectoriel reconstructible.

## Baseline de décision

Corpus hermétique historique : 236 fichiers, 946 symboles, 1 539 relations, 6 requêtes.

```text
baseline lexical top-3 : tous les indicateurs sémantiques à zéro
semantic precision@3  : 0,1667
semantic recall@3     : 0,4167
semantic hit@3        : 0,5000
semantic MRR@3        : 0,3056
indexation            : 1 943 ms → 64 332 ms (~33,11×)
recherche             : 208,8 ms → 298,7 ms (~1,43×)
```

Cette baseline justifie toujours :

- sémantique désactivé par défaut ;
- pas de vector DB ;
- pas de promotion automatique du sémantique en moteur principal ;
- optimisation mesurée avant toute complexification supplémentaire.

Phase 6 implémente le batching. Les mesures historiques restent une référence de décision, pas une preuve suffisante de la qualité d'un runtime/modèle futur.

## Qualification réelle exact-head

`.github/workflows/semantic-search-qualification.yml` qualifie le chemin complet **runtime Ollama → modèle réel → embeddings → index Lucene sémantique → ranking**.

Le workflow n'est pas exécuté sur les PR sans rapport avec le sémantique. Ses déclencheurs suivent [BE-0090](../architecture/adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) :

- une PR vers `main` qui modifie le workflow, l'ancre Ollama ou le code/test sémantique ciblé exécute le corpus réduit `pr` ;
- un `push` vers `main` qui touche ces mêmes chemins, c'est-à-dire la fusion d'une telle PR, exécute le corpus complet `full` sur le SHA de `main` ; le groupe de concurrence est ce SHA, donc un push ultérieur n'annule pas ce run, et un run en cours n'est jamais annulé (seul un run en attente sur le même SHA peut être remplacé) ;
- `workflow_dispatch` choisit le corpus (`full` par défaut) ; la planification mensuelle exécute `full` sur `main`.

Le corpus `full` est le snapshot NEXUS privé de ses documents datés, de ses sources de test et de ses sources de contrôle : `RealSemanticBenchmarkCorpus.FULL_EXCLUDED_PREFIXES` retire `openspec/changes/` (changements en cours et archivés), `docs/project/audits/`, `docs/project/history/` (ADR archivés compris), `docs/project/rapport-supervisor/` (rapports locaux, ignorés par Git), `docs/project/sprints/` (suivi de livraison), `scripts/tests/` et `scripts/release/fixtures/` (tests des contrats), `.claude/agent-memory/` (mémoire de clôture), `docs/developer/openspec-traceability.md` (matrice écrite à l'archivage de chaque changement), `scripts/archive/` (scripts archivés), le runbook de baseline de l'itération 16, et toute source sous `src/test/`. Il retire aussi `openspec/specs/`, les spécifications de référence, qui grossissent à chaque changement archivé ([BE-0102](../architecture/adr/BE-0102-exclure-les-specs-de-reference-du-corpus-full.md), proposée). `FULL_EXCLUDED_SUFFIXES` retire les règles exécutables des ADR (`*.rules.ts`) et les contrats de CI (`*_contracts.py`), qui cherchent une violation et échouent comme un test ([BE-0099](../architecture/adr/BE-0099-exclure-les-sources-de-controle-du-corpus-full.md)), et le fichier `rules.d.ts` qu'`archgate check` écrit et que Git ignore ; cette liste de suffixes est fermée. Les corpus `full` et `pr` ne gardent que Java, Markdown, Kotlin, TypeScript, JavaScript, Python et SQL ([BE-0097](../architecture/adr/BE-0097-qualifier-la-recherche-semantique-reelle-sur-un-corpus-de-volume-fixe.md)). Restent le code de production de chaque module, la documentation courante (`docs/developer/`, `docs/architecture/`, `docs/user/`), les ADR en vigueur, les autres scripts et l'outillage `.claude/`. Les fichiers retirés ne portent aucun chemin jugé pertinent par les requêtes, leur volume croît à chaque sprint, et le corpus `pr` montre que la mesure ne dépend pas d'eux. Comme le corpus `pr`, il est copié dans un répertoire temporaire avant indexation, avec les fichiers `.gitignore` et `.nexusignore` pour que le scanner applique à la copie les mêmes exclusions qu'au dépôt, et `RealSemanticBenchmarkCorpusTest` vérifie à chaque build qu'il contient chaque chemin pertinent **et** que son texte embarqué reste sous `FULL_EMBEDDING_CHARS_BUDGET` (voir le budget de temps ci-dessous). Le diagnostic `RealSemanticRetrievalDiagnosticTest` indexe ce même corpus.

Le corpus `pr` est déclaré dans `RealSemanticBenchmarkCorpus` (test de `core`) : `docs/developer/`, ADR `BE-*` et `DATA-*`, classes de premier niveau des paquets `com.nexus.context` et `com.nexus.search` de `core`, paquet `com.nexus.context.source.git`, sources de `adapters/mcp-java`. Il est copié dans un répertoire temporaire avant indexation et contient chaque chemin jugé pertinent par les requêtes ; `RealSemanticBenchmarkCorpusTest` vérifie cette inclusion sur le dépôt à chaque build. Les seuils sont les mêmes pour les deux corpus.

Contrat courant :

```text
Ollama runtime      0.33.3 Linux amd64
modèle              qwen3-embedding:0.6b
manifest ID attendu ac6da0dfba84
dimensions          1024
endpoint            127.0.0.1:11434 uniquement
corpus              copie du checkout exact de NEXUS_HEAD_SHA : snapshot hors documents datés et tests (full) ou sous-ensemble déclaré (pr)
benchmark           RealSemanticSearchBenchmarkTest
```

Sur pull request, `NEXUS_HEAD_SHA` vaut explicitement `github.event.pull_request.head.sha` et le workflow vérifie `git rev-parse HEAD` après checkout. Hors PR, il vaut le SHA exact de l'événement. Le rapport final doit réémettre ce même SHA ; un merge ref GitHub ne peut donc pas être pris silencieusement pour la preuve du HEAD candidat.

L'archive Ollama est téléchargée depuis la release officielle mais **n'est jamais crue sur parole** : son SHA-256 attendu est stocké indépendamment dans `config/tool-integrity.properties` et vérifié avant extraction. Après pull, `ollama list` doit en plus exposer l'ID de manifest attendu `ac6da0dfba84` pour le modèle ; une mutation du tag fait échouer le gate au lieu de changer silencieusement le corpus d'embeddings.

Le rapport doit démontrer :

- SHA exact, corpus, modèle et endpoint attendus ;
- au moins les six requêtes de référence ;
- index sémantique non vide ;
- `recall@3 >= 0,25` ;
- `hit@3 >= 0,33` ;
- `MRR@3 >= 0,20` ;
- aucune baisse supérieure à `0,10` face au baseline lexical sur recall/hit/MRR.

Ces floors sont des garde-fous de régression, pas des objectifs à optimiser artificiellement. Un échec doit conduire à analyser runtime, modèle, corpus, pipeline ou ranking ; il ne doit pas être résolu en abaissant automatiquement les seuils. Le rapport JSON, la version Ollama, la liste des modèles, le CPU du runner, le résumé de débit `throughput.json` et les logs sont conservés comme artefacts pendant 90 jours.

### Budget de temps de la qualification réelle

Mesures d'octobre 2026 sur les runners GitHub `ubuntu-latest` (4 vCPU = 2 cœurs physiques avec hyper-threading, sans GPU) :

```text
corpus            ~574 entrées embarquées, ~620 000 tokens, 324 requêtes /api/embed
indexation        ≈ 100 % du temps passé dans les embeddings Ollama séquentiels
débit observé     86 à 165 tokens/s selon le CPU alloué
                  (Xeon 8573C : 100 à 165, Xeon 8370C : 103, EPYC 7763 : 86 à 88)
durée du job      1 h 00 à 2 h 01 réussis ; 2 h 00 atteint après 318/324 requêtes sur EPYC 7763
```

La variabilité provient du CPU alloué par GitHub et non du code NEXUS : le nombre de requêtes et de tokens est identique d'un run à l'autre pour un même corpus, et le temps Java entre deux requêtes est négligeable.

Une calibration ABBA sur le même runner (EPYC 7763, 12 documents de 12 000 caractères) a comparé 2 threads llama.cpp (défaut Ollama : cœurs physiques) et 4 threads (`LLAMA_ARG_THREADS=4` ou option `num_thread`) : 383,1 s contre 370,9 s, soit **−3,2 %** seulement. L'hyper-threading n'apporte presque rien à ce calcul vectoriel saturé ; le workflow conserve donc la configuration par défaut d'Ollama. Mettre le modèle en cache est sans intérêt (pull ≈ 5 s). Réutiliser des vecteurs d'un run précédent affaiblirait la preuve (transport d'embeddings non exercé) et n'est pas retenu. Le corpus réduit `pr` a moins de distracteurs : il donne un verdict rapide sur PR, et le corpus complet reste la mesure de référence, sur `main` après fusion.

Le budget du corpus `full` est donc fixé à **180 minutes** : le runner le plus lent observé exige environ 2 h 05 de bout en bout, et 180 minutes laissent environ 45 % de marge pour la croissance du corpus.

#### Dépassement de décembre 2026 et borne du corpus `full`

Le corpus `full` était alors le dépôt entier, qui a grossi plus vite que la marge. Le job a réussi jusqu'au 2026-11-14 (run 43217709767, 2026-11-12 : 2 h 02, 1 001 fichiers, 1 311 891 tokens à 179 tokens/s ; run 43647019964, 2026-11-14 : 2 h 35, 1 021 fichiers, 1 350 130 tokens à 145 tokens/s), puis a été annulé à 180 minutes sur chaque run `full` suivant sur `main`. Les tokens du total viennent de l'estimation ci-dessous, appliquée au commit du run :

```text
run         date        commit    CPU        débit     tokens à l'annulation   total estimé
45904977189 2026-11-26  61725f1f  EPYC 9V74  119 tok/s 1 274 260               ~1,47 M
47028183558 2026-12-03  8bb6b0ad  EPYC 9V74  120 tok/s 1 279 029               ~1,44 M
50017325261 2026-12-17  0f5fcbbe  EPYC 9V74   79 tok/s   842 689               ~1,44 M
```

Estimation : les runs réels donnent 4,13 caractères par token (5,42 M de caractères pour les 1 311 891 tokens du 2026-11-12, 5,58 M pour les 1 350 130 tokens du 2026-11-14), et le texte embarqué est la somme, sur les sources supportées par le scanner (`.java`, `.md`, `.kt`, `.ts`, `.js`, `.py`, `.sql`), de la taille de chaque fichier plafonnée à 12 000 caractères.

Cause : le texte indexé a plus que doublé depuis la mesure d'octobre. La borne de 180 minutes a été établie sur environ 620 000 tokens (snapshot du 2026-10-17). Au 2026-10-30, le même calcul donne 3,87 M de caractères, soit environ 0,94 M de tokens, déjà 50 % de plus (le diagnostic de ce jour a d'ailleurs duré 2 h 58) ; il atteint 5,42 M le 2026-11-12 (1 001 fichiers, 1,31 M de tokens, mesurés), 5,58 M le 2026-11-14 (1,35 M, mesurés) et 5,94 M le 2026-12-17 (1 073 fichiers, environ 1,44 M de tokens). Le total de décembre est donc 2,3 fois la base d'octobre. L'essentiel de la croissance depuis le 2026-10-30 vient de `openspec/changes/` (0,28 M à 1,22 M de caractères : changements d'audit et archive des sprints), de `docs/project/` (audits et relevés datés, 0,22 M à 0,38 M) et de `docs/architecture/` (ADR et archive, 0,82 M à 1,11 M), qui s'ajoutent aux tests de `core` (1,2 M). Au débit mesuré de 79 à 179 tokens/s, 1,44 M de tokens demandent 2 h 15 à 5 h 05 ; la borne de 180 minutes n'était plus tenable que sur un runner rapide. Aucun défaut de code n'est en cause : une requête `/api/embed` par lot de 12 000 caractères au plus, sans nouvelle tentative, et le temps Java entre deux requêtes reste négligeable.

Correctif : borner le corpus, pas la durée. `FULL_EXCLUDED_PREFIXES` et l'exclusion des sources de test ramènent le corpus `full` à 508 fichiers et environ 2,5 M de caractères, soit environ 610 000 tokens, comme au moment où la borne de 180 minutes a été établie. Au débit le plus lent observé (78,6 tokens/s) cela représente environ 2 h 10 d'embeddings et, avec environ 8 minutes de préparation du runner, 2 h 20 de job : 40 minutes de marge, soit 22 % de la borne de 180 minutes ; à 179 tokens/s, environ 1 h. La borne de 180 minutes reste donc celle de [BE-0090](../architecture/adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md), complétée par [BE-0091](../architecture/adr/BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md). `FULL_EMBEDDING_CHARS_BUDGET` (2 900 000 caractères, environ 702 000 tokens, soit environ 2 h 37 de job au débit le plus lent : 23 minutes, soit 13 % de la borne, de marge) plafonne le texte embarqué et fait échouer `RealSemanticBenchmarkCorpusTest` au build de la PR qui le dépasse, au lieu d'une annulation de trois heures sur `main`. Le corpus du 2026-12-18, avec `openspec/specs/`, comptait 2 726 367 caractères sur un checkout aux fins de ligne LF, soit 646 137 tokens mesurés et environ 2 h 25 de job au débit le plus lent (35 minutes, soit 19 % de la borne, de marge). La marge courante se lit dans la sortie de chaque build, que le contrôle réussisse ou non : `RealSemanticBenchmarkCorpusTest` écrit `Corpus full : <volume> caractères, plafond 2900000, marge <reste> caractères (<part> %)`. Le run `full` du 2026-12-18 sur ce corpus (535 fichiers, run 50361197531, AMD EPYC 9V74) a embarqué 646 137 tokens en 97,8 minutes d'embeddings (110,2 tokens/s) pour un job de 1 h 39, avec `recallAt3` 0,417, `hitAt3` 0,833 et `mrrAt3` 0,583 pour des seuils de 0,25, 0,33 et 0,20. Avant de relever ce plafond ou la borne, réanalyser le corpus. Les durées projetées au débit le plus lent sont des bornes hautes ; le run du 2026-12-18 mesure la durée et la qualité réelles sur le corpus borné.

Le corpus `pr` compte environ 130 fichiers. Un premier découpage, avec les paquets `com.nexus.context` et `com.nexus.search` entiers (191 fichiers), a embarqué 224 479 tokens en 30 min 25 s (123 tokens/s, AMD EPYC 9V74) pour un job de 31 min 40 s : au débit le plus lent observé (86 tokens/s), il aurait dépassé 45 minutes. Le découpage courant garde les classes de premier niveau de ces paquets et le paquet `com.nexus.context.source.git` : 133 fichiers et 180 599 tokens embarqués, en 16 min 55 s (178 tokens/s, AMD EPYC 9V45) pour un job de 18 min 13 s, seuils atteints (run du 2026-10-30 sur `1fdc5723`). Au débit le plus lent observé, ces tokens demandent environ 35 minutes. Son budget est fixé à **45 minutes**, préparation du runner et build de `core` compris (environ 1 minute 30).

Si `throughput.json` montre un corpus ou un débit qui rapproche la durée projetée d'un de ces budgets, il faut réanalyser le travail embarqué, ou réduire le corpus `pr`, avant d'augmenter le délai.

### Qualification réelle et release

La release n'exige pas la qualification sémantique réelle ([BE-0090](../architecture/adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md)) : `release.yml` ne la place pas dans les `needs` du job `publish`. La recherche sémantique est désactivée par défaut (BE-0090). La preuve de qualité d'une release est le dernier run `full` réussi sur `main`, à consulter avant de poser le tag :

```bash
gh run list -w semantic-search-qualification.yml --branch main
```

### Mesurer le découpage sur le poste

La CI embarque un segment par fichier, le premier : `nexus.semantic.realBenchmark.segments` vaut 1 par défaut. Avec Ollama en local, la même mesure accepte jusqu'à 256 segments par fichier, et le rapport consigne `maxSegmentsPerFile` et `semanticSegments` :

```bash
./mvnw -B -ntp -pl core -Dtest=RealSemanticSearchBenchmarkTest \
  -Dnexus.semantic.realBenchmark.enabled=true \
  -Dnexus.semantic.realBenchmark.root="$PWD" \
  -Dnexus.semantic.realBenchmark.commit="$(git rev-parse HEAD)" \
  -Dnexus.semantic.realBenchmark.corpus=pr \
  -Dnexus.semantic.realBenchmark.segments=32 \
  -Dnexus.semantic.realBenchmark.output=target/semantic-segments.json \
  -Djacoco.skip=true test
```

### Mesurer les sujets traités tard dans un fichier

`-Dnexus.semantic.realBenchmark.queries=late` remplace les requêtes de la qualification par un jeu dont chaque réponse commence après le 12 000e caractère de son fichier, donc hors du seul segment que la CI embarque. La commande est la même que ci-dessus, avec `segments=1` puis `segments=32` ; le rapport consigne `querySet`, `maxSegmentsPerFile` et les métriques. Sans la propriété (`default`), les requêtes, le segment unique et les seuils de la qualification ne changent pas ; une autre valeur est refusée avant toute indexation.

Chaque requête est déclarée dans `RealSemanticBenchmarkCorpus#lateQueries` avec son fichier du corpus `pr` et un passage témoin. Le build par défaut (`RealSemanticBenchmarkCorpusTest`) échoue si le fichier quitte ce corpus ou si le passage remonte dans la première fenêtre, en nommant le fichier et la position. Une page ou un changement désigne une de ces requêtes par son fichier attendu, sans la recopier : le texte recopié entrerait dans le corpus et fausserait la mesure.

Ce jeu n'a pas de seuil et n'entre dans aucun workflow. Mesures : [relevé du 2026-12-29](../project/history/sujets-tardifs-mesures-2026-12-29.md).

## Correctness

Le mode sémantique respecte les mêmes gates `READY` que le lexical. Si une indexation sémantique échoue, le projet ne doit pas être servi comme cohérent ; la prochaine indexation d'un état non-READY force un rebuild complet.

## OpenSpec semantic-search-qualification

Spec : [`openspec/specs/semantic-search-qualification/spec.md`](../../openspec/specs/semantic-search-qualification/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section relie les exigences de la spec au workflow, au test de corpus et aux contrats qui les portent. Elle ne modifie ni les seuils, ni les bornes, ni la décision [BE-0090](../architecture/adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) ; les valeurs numériques citées sont celles relues dans le workflow, pas de nouvelles mesures.

### Comportement existant vérifié

**[Existant vérifié]** Déclencheurs de `.github/workflows/semantic-search-qualification.yml` :

| Événement | Condition | Source |
|---|---|---|
| `pull_request` | branche `main`, filtre `paths` de cinq motifs (le workflow, l'action `ollama-embedding-runtime`, `config/tool-integrity.properties`, `core/src/main/java/com/nexus/search/semantic/**`, `core/src/test/java/com/nexus/search/semantic/RealSemantic*.java`) | `on.pull_request` du workflow |
| `push` | branche `main`, mêmes cinq motifs | `on.push` |
| `workflow_dispatch` | input `corpus` (`full` par défaut, ou `pr`), input booléen `diagnostics` | `on.workflow_dispatch` |
| `schedule` | `17 3 3 * *` (mensuel) ; le commentaire d'en-tête le dit exécuté sur `main` | `on.schedule` |

**[Existant vérifié]** Ce que le job `real-ollama` fixe selon l'événement :

- corpus : `pr` sur `pull_request`, sinon `inputs.corpus`, sinon `full` (`SEMANTIC_CORPUS`) ;
- `timeout-minutes` : 45 sur `pull_request`, 180 sinon ; l'expression ne regarde que `github.event_name`, donc un `workflow_dispatch` avec `corpus=pr` a aussi 180 ;
- SHA qualifié : `github.event.pull_request.head.sha` sur PR, `github.sha` sinon (`NEXUS_HEAD_SHA`), vérifié par `git rev-parse HEAD` à l'étape `Verify exact checkout` ;
- concurrence : groupe `pr-<numéro>` avec annulation sur PR, groupe `github.sha` sans annulation sinon. Un run en attente du même SHA peut être remplacé ; un run en cours n'est jamais annulé hors PR.

**[Existant vérifié]** Contrôle du rapport (étape `Enforce semantic quality floor` du job `real-ollama`), identique pour les deux corpus : `snapshotCommit` égal au SHA attendu, `corpus` égal à `SEMANTIC_CORPUS`, `modelId` attendu, endpoint loopback, au moins 6 requêtes, index sémantique non vide, seuils `recallAt3` 0,25, `hitAt3` 0,33, `mrrAt3` 0,20, et aucune baisse de plus de 0,10 face au baseline lexical. Le rapport est écrit par `RealSemanticSearchBenchmarkTest` (propriété `nexus.semantic.realBenchmark.commit`, passée à l'étape `Run real semantic benchmark`). Le rapport, les `.txt` et les `.log` sont téléversés avec `if: always()` et `retention-days: 90` (étape `Retain semantic qualification evidence`).

**[Existant vérifié]** Le corpus `pr` est déclaré dans `RealSemanticBenchmarkCorpus` : sept tranches (`docs/developer/**`, ADR `BE-*.md` et `DATA-*.md`, classes de premier niveau de `com.nexus.context` et de `com.nexus.search`, `com.nexus.context.source.git`, `adapters/mcp-java/src/main`) (`RealSemanticBenchmarkCorpus#PR_SLICES`). La copie du corpus refuse un chemin pertinent absent (`#missingRelevantPaths`). Le paquet `com.nexus.search.semantic` lui-même n'est dans aucune tranche : seuls les `*.java` de premier niveau de `com.nexus.search` y sont.

**[Existant vérifié]** Rôle dans la release : le job `publish` de `release.yml` liste quinze `needs`, dont aucun n'est la qualification sémantique (`jobs.publish.needs`). Cette règle est écrite dans cette page (« Qualification réelle et release », ligne `La release n'exige pas la qualification sémantique réelle`) et épinglée par le contrat `scripts/release/test-final-audit-contracts.sh`.

**[Existant vérifié]** Ce qui s'exécute où :

| Élément | Où | Source |
|---|---|---|
| Forme du workflow (déclencheurs, `NEXUS_HEAD_SHA`, borne 45/180, sélection du corpus, concurrence, absence dans les `needs` de `publish`) | local et CI, par `bash .claude/scripts/contracts.sh` et le job `Linux reactor Maven build` | `scripts/release/test-final-audit-contracts.sh`, `.github/workflows/ci.yml` |
| Tranches du corpus `pr` et présence des chemins pertinents | local et CI, dans le build normal de `core` | `core/src/test/java/com/nexus/search/semantic/RealSemanticBenchmarkCorpusTest.java#repositoryPrCorpusContainsEveryRelevantPath`, `#materializationFailsWhenARelevantPathLeavesThePrCorpus`, `#corpusDefaultsToFullAndAcceptsOnlyFullOrPr` |
| Jeu de requêtes `late` : fichiers dans le corpus `pr`, passages après la première fenêtre, jeu inconnu refusé | local et CI, dans le build normal de `core` | `RealSemanticBenchmarkCorpusTest#repositoryLateQueriesTargetPassagesBeyondTheFirstWindowOfAPrCorpusFile`, `#latePassageIsRefusedAtTheEndOfTheWindowAndAcceptedOneCharacterLater`, `#querySetDefaultsToTheQualificationQueriesAndAcceptsOnlyDefaultOrLate` |
| Run Ollama réel, seuils, `snapshotCommit` du rapport, durée réelle | **preuve CI seulement** (runtime Ollama et modèle téléchargés ; `RealSemanticSearchBenchmarkTest` est désactivé sans `nexus.semantic.realBenchmark.enabled=true`) | étapes `Run real semantic benchmark` et `Enforce semantic quality floor` |

### Vues

#### Vue organigramme — Quand, sur quel corpus et avec quelle borne la qualification sémantique s'exécute-t-elle ? (existant)

```mermaid
flowchart TD
    subgraph Declencheurs["Déclencheurs de semantic-search-qualification.yml"]
        PR["pull_request vers main, filtre paths"]
        PUSH["push sur main, mêmes paths"]
        DISP["workflow_dispatch, input corpus, défaut full"]
        CRON["schedule 17 3 3 * *, mensuel"]
    end

    PR --> JPR["job real-ollama, SEMANTIC_CORPUS = pr, timeout 45 min, SHA = head de la PR, run précédent de la même PR annulé"]
    PUSH --> JFULL["job real-ollama, SEMANTIC_CORPUS = full, timeout 180 min, SHA = github.sha, groupe de concurrence = SHA, jamais annulé en cours"]
    DISP --> JDISP["job real-ollama, SEMANTIC_CORPUS = inputs.corpus, timeout 180 min dans les deux cas"]
    CRON --> JFULL

    JPR --> ETAPES
    JFULL --> ETAPES
    JDISP --> ETAPES

    ETAPES["Mêmes étapes pour les trois cas, checkout exact du SHA, runtime Ollama épinglé,, RealSemanticSearchBenchmarkTest, Enforce semantic quality floor"]
    ETAPES --> SEUILS{"Rapport conforme ?, recallAt3 0,25, hitAt3 0,33, mrrAt3 0,20, mêmes seuils pour pr et full"}
    SEUILS -- oui --> VERT["job vert"]
    SEUILS -- non --> ROUGE["job rouge, artefacts conservés 90 jours"]

    REL["tag vX.Y.Z"] --> PUB["release.yml: job publish, needs sans qualification sémantique"]
    PUB -. "preuve de qualité consultée à la main:, dernier run full réussi sur main" .-> VERT
```

Le schéma répond à la question « où le corpus `pr` s'arrête-t-il et où commence le `full` ». Les alternatives d'erreur sont l'échec du seuil (branche rouge) et, non représenté, le dépassement du `timeout-minutes` : le job est alors annulé par GitHub. Le trait pointillé est la règle de release : le workflow de release ne dépend d'aucun run sémantique, c'est le mainteneur qui consulte `gh run list -w semantic-search-qualification.yml --branch main` (cette page, « Qualification réelle et release »). `schedule` suit le commentaire d'en-tête du workflow (branche `main`) ; la branche par défaut du dépôt n'est pas relue ici.

Exigences : `semantic-search-qualification › Une PR exécute un corpus réduit borné`, `semantic-search-qualification › Le corpus complet s'exécute sur main`, `semantic-search-qualification › Le rôle de la qualification dans la release est explicite`.

#### Vue organigramme — Dans quel ordre un rapport est-il refusé par l'étape de contrôle ? (existant)

```mermaid
flowchart TD
    BENCH["RealSemanticSearchBenchmarkTest, écrit target/semantic-real/benchmark.json"] --> C1{"snapshotCommit = NEXUS_HEAD_SHA ?"}
    C1 -- non --> KO["SystemExit: étape en échec"]
    C1 -- oui --> C2{"corpus = SEMANTIC_CORPUS ?"}
    C2 -- non --> KO
    C2 -- oui --> C3{"modelId = ollama/OLLAMA_MODEL ?"}
    C3 -- non --> KO
    C3 -- oui --> C4{"localEndpoint vrai ?"}
    C4 -- non --> KO
    C4 -- oui --> C5{"queries au moins 6 ?"}
    C5 -- non --> KO
    C5 -- oui --> C6{"semanticIndexBytes > 0 ?"}
    C6 -- non --> KO
    C6 -- oui --> C7{"recallAt3 >= 0,25, hitAt3 >= 0,33, mrrAt3 >= 0,20 ?"}
    C7 -- non --> KO
    C7 -- oui --> C8{"pour les trois métriques:, sémantique + 0,10 >= baseline ?"}
    C8 -- non --> KO
    C8 -- oui --> OK["JSON résumé imprimé, étape verte"]
```

Le contrôle est le même quel que soit le corpus : aucune branche ne lit `SEMANTIC_CORPUS` pour choisir un seuil. La première garde (`snapshotCommit`) est celle du scénario « Rapport rattaché au SHA ».

Exigences : `semantic-search-qualification › Une PR exécute un corpus réduit borné`, `semantic-search-qualification › Le corpus complet s'exécute sur main`.

### Écarts et limites

- **[Écart]** Renvoi de la spec. L'exigence « Le rôle de la qualification dans la release est explicite » renvoie à « l'ADR qui complète ADR-0014 ». La décision est portée par [BE-0090](../architecture/adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) (`Accepted`), qui réunit la recherche sémantique optionnelle et la qualification en deux corpus ; la spec garde l'ancienne formulation.
- **[Écart]** Seuils non épinglés par un contrat. Le contrat final d'audit vérifie le nom de l'étape (`scripts/release/test-final-audit-contracts.sh`) mais aucune valeur de seuil ; les valeurs 0,25 / 0,33 / 0,20 et 0,10 ne figurent que dans le workflow, l'ADR et cette page. L'exigence « mêmes seuils » n'a donc pas de test local ; elle découle du fait que le script de contrôle ne dépend pas du corpus.
- **Limite** « sous-ensemble représentatif » n'a pas de critère mesurable dans la spec : le seul invariant vérifié est que chaque chemin jugé pertinent par les six requêtes est dans le corpus `pr` (`RealSemanticBenchmarkCorpusTest#repositoryPrCorpusContainsEveryRelevantPath`).
- **Limite** Ce qui s'exécute uniquement en CI n'a pas été rejoué pour cette section : durée réelle du job `pr`, échec effectif sous un seuil, `snapshotCommit` du rapport d'un run `full`. Les chiffres de débit et de durée de « Budget de temps » sont ceux de cette page et ne sont pas re-mesurés.

### Propositions et questions ouvertes

- **[Proposition]** Épingler dans `scripts/release/test-final-audit-contracts.sh` les trois seuils et la tolérance 0,10 du workflow, pour que l'exigence « mêmes seuils » ait une preuve locale.
- **[Proposition]** Remplacer dans la spec « l'ADR qui complète ADR-0014 » par un renvoi à BE-0090.
- **[Question]** Un `workflow_dispatch` avec `corpus=pr` doit-il être borné à 45 minutes comme une PR ? Aujourd'hui l'expression de `timeout-minutes` ne dépend que de `github.event_name`.
- **[Question]** Faut-il un critère mesurable pour « sous-ensemble représentatif » (part de tokens, de fichiers ou de requêtes) plutôt que la seule inclusion des chemins pertinents ?

## OpenSpec semantic-embedding-indexing

Spec : [`openspec/specs/semantic-embedding-indexing/spec.md`](../../openspec/specs/semantic-embedding-indexing/spec.md) (capacité ajoutée par le changement archivé `audit-1116-s4-robustesse-requete-indexation`) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

### Comportement existant vérifié

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | L'extrait sémantique d'un document est celui de la normalisation complète (blancs en tête retirés, suites de blancs réduites à une espace, blancs de fin retirés, 320 caractères au plus sans couper une paire de substituts), calculé par un balayage unique qui lit au plus 321 caractères du tampon puis s'arrête au premier caractère supérieur à U+0020 : un contenu de 8 Mio est lu sur moins de 1 000 caractères. Un contenu blanc donne le chemin relatif. | `core/src/test/java/com/nexus/search/semantic/SemanticIndexingServiceTest#excerptEqualsTheFullNormalizationOnWhitespaceAndControlCharacterCases`, `#excerptEqualsTheFullNormalizationAroundTheBoundAndASurrogatePair`, `#blankExcerptFallsBackToTheRelativePath`, `#excerptOfAnEightMebibyteContentStopsReadingAfterTheFirstThousandCharacters`, `#excerptOfALongTrailingBlankRunReadsToTheEndButKeepsTheSameResult` |
| [Existant vérifié] | Une indisponibilité transitoire (connexion impossible, HTTP 429 ou 5xx) est reprise, mais pas un délai dépassé (`EmbeddingProviderTimeoutException`) : trois appels au plus pour un lot, attentes 2 s puis 4 s (`EmbeddingRetryPolicy`), un projet `READY` quand le deuxième appel aboutit, `FAILED` avec la génération inchangée quand les trois échouent, les causes précédentes conservées en `suppressed`. | `core/src/test/java/com/nexus/search/semantic/ProjectIndexingSemanticRetryTest#a503ThenA200IndexesTheProjectToReadyWithTwoCallsForTheBatch`, `#persistent503StopsAtTheMaximumCallsAndLeavesTheProjectFailedWithTheGenerationUnchanged`, `#aTimeoutIsNotRetriedAndLeavesTheProjectFailedAfterASingleCall` ; `core/src/test/java/com/nexus/search/semantic/EmbeddingRetryPolicyTest` ; `SemanticIndexingServiceTest#retriesAnUnavailableProviderWithGrowingDelaysThenIndexesTheSameBatch`, `#persistentUnavailabilityStopsAtTheMaximumAttemptsAndKeepsEveryCause`, `#aTimeoutIsNeverRetriedButStillDegradesAsAnUnavailableProvider` |
| [Existant vérifié] | L'interruption pendant l'attente arrête la reprise sans nouvel appel, conserve l'indicateur d'interruption et lève `InterruptedIOException`. | `SemanticIndexingServiceTest#anInterruptionDuringTheWaitStopsWithoutAnotherCallAndKeepsTheInterruptFlag`, `#anAlreadyInterruptedThreadDoesNotCallTheProviderAgainWithTheDefaultPause` |
| [Existant vérifié] | Une dimension incorrecte, un HTTP 400 et un échec d'exécution ne sont jamais repris : un seul appel, projet `FAILED`. | `ProjectIndexingSemanticRetryTest#aWrongDimensionIsAContractErrorWithASingleCallAndAFailedProject`, `#anHttp400IsNotRetriedAndLeavesTheProjectFailed` ; `SemanticIndexingServiceTest#aContractErrorIsNeverRetried`, `#aRuntimeFailureIsNeverRetried` |
| [Existant vérifié] | Le délai Ollama par défaut est de 120 s, valeur de la qualification réelle (`.github/workflows/semantic-search-qualification.yml`) ; `NEXUS_OLLAMA_TIMEOUT_SECONDS` le remplace dans ses bornes. Le contrat documentaire relit `DEFAULT_TIMEOUT` et exige la même valeur dans la page, avec son auto-test. | `core/src/test/java/com/nexus/application/NexusConfigurationTest#ollamaTimeoutDefaultsToTheRealQualificationValueWhenTheVariableIsAbsent`, `#ollamaTimeoutFollowsTheVariableWhenItIsProvided` ; `scripts/release/test-operational-doc-contracts.sh` (bloc `ollama-timeout-contract`) |

### Découpage en segments

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Un document dont l'en-tête (`path:`, `language:`, `symbols:`) et le contenu tiennent dans la fenêtre donne un segment, de la ligne 1 à la dernière. Au-delà, ses segments se suivent sans trou ni recouvrement. Chacun répète le chemin et le langage, et ne nomme que les symboles qui y débutent. L'en-tête prend au plus la moitié de la fenêtre, ou la place que le contenu restant laisse libre. | `DocumentSegmenterTest#aDocumentThatFillsTheWindowExactlyIsOneSegment`, `#oneMoreCharacterThanTheWindowOpensASecondSegment`, `#aLongDocumentIsCoveredByContiguousRangesWithinTheWindow`, `#theHeaderNamesOnlyTheSymbolsThatStartInTheSegment` |
| [Existant vérifié] | Un segment s'arrête au dernier début de symbole qui tient dans la fenêtre ; pour un Markdown, au dernier titre hors bloc de code clôturé ; à défaut au dernier début de ligne ; une ligne plus longue que la fenêtre est coupée sans séparer une paire de substitution. | `DocumentSegmenterTest#everySegmentAfterTheFirstStartsOnAFunction`, `#everyMarkdownSegmentAfterTheFirstStartsOnAHeadingOutsideAFence`, `#aFunctionLongerThanTheWindowIsCutAtLineStarts`, `#aLineLongerThanTheWindowIsCutWithoutSplittingASurrogatePair` |
| [Existant vérifié] | La redaction précède le découpage : une valeur sensible à cheval sur deux fenêtres n'atteint jamais le fournisseur. | `SemanticIndexingServiceTest#aSensitiveValueAcrossASegmentBoundaryIsMaskedBeforeTheCut` |
| [Existant vérifié] | `NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE` borne les segments d'un fichier : 32 par défaut, de 1 à 256, toute autre valeur est refusée. Au-delà, les premiers segments sont indexés et le rapport d'indexation porte `INDEX_SEMANTIC_SEGMENT_LIMIT` avec le chemin, la borne et le nombre de lignes non couvertes. L'index lexical couvre tout le fichier. La borne entre dans le profil : la changer reconstruit l'index. | `DocumentSegmenterTest#theSegmentLimitIsExactAndCountsTheLinesLeftOut` ; `SemanticIndexingServiceTest#theSegmentLimitIsReportedOnlyWhenItLeavesLinesOut`, `#theSegmentLimitDiagnosticKeepsAnyRepositoryPath` ; `SemanticSegmentationIntegrationTest#theSegmentLimitIsReportedAndTheLexicalIndexKeepsTheWholeFile`, `#anotherSegmentLimitRebuildsTheSemanticIndex` ; `NexusConfigurationTest#theSegmentLimitDefaultsTo32AndIsRefusedOutsideItsBounds` |
| [Existant vérifié] | Le découpage lit une fois le texte que la borne peut couvrir : ligne unique, lignes vides, `#` ou clôtures sur 8 Mio, et 200 000 symboles imbriqués, se découpent en temps linéaire. | `DocumentSegmenterTest#hostileContentIsCutInLinearTimeWithinTheSegmentLimit`, `#manyNestedSymbolsOnTheSameLinesAreCutInLinearTime` |
| [Existant vérifié] | La recherche rend un résultat par fichier : son meilleur segment, avec sa plage de lignes. Tant qu'il manque des fichiers, une nouvelle requête exclut ceux déjà trouvés et double le nombre de segments demandés, au plus 16 requêtes de 2 000 segments (ou de `limit`, s'il est plus grand). À note égale, le chemin départage les fichiers, le rang du segment départage un fichier. | `LuceneSemanticSearchIndexTest#aFileFiguresOnceWithItsBestSegment`, `#theLimitCountsFilesNotSegments`, `#filesWithTheMaximumNumberOfCloseSegmentsDoNotHideTheOthers`, `#theNumberOfRequestsIsBoundedAndAnIncompleteSearchIsReported`, `#equalScoresAreOrderedByPathThenBySegment` |
| [Existant vérifié] | Réécrire un fichier supprime d'abord tous ses segments ; une indexation incrémentale et une reconstruction rendent les mêmes résultats. | `LuceneSemanticSearchIndexTest#anUpdateReplacesEverySegmentOfTheFile` ; `SemanticSegmentationIntegrationTest#anIncrementalIndexingGivesTheSameResultsAsARebuild` |
| [Existant vérifié] | Un sujet traité à la fin d'un fichier long est trouvé, avec la plage de son segment. Le contexte sert ce segment depuis sa première ligne, dans la limite de sa part de budget : le sujet n'est servi que si le budget l'atteint (voir « Écarts et limites » ci-dessous). | `SemanticSearchStrategyTest#aSubjectAtTheEndOfALongDocumentIsFoundWithTheRangeOfItsSegment` ; `SemanticSegmentationIntegrationTest#aSegmentLargerThanItsBudgetShareIsServedWithoutTheSubjectAtItsEnd`, `#aBudgetOfTwiceTheSegmentServesItWholeWithTheSubjectAtItsEnd` |

#### Coût du découpage

Le temps d'embedding et la taille de l'index vectoriel suivent le nombre de segments, et aucune borne globale ne limite le nombre de segments d'un projet. Durées, tailles et métriques avec un segment par fichier puis avec 32 : [relevé du découpage](../project/history/decoupage-semantique-mesures-2026-12-26.md).

Un fichier long et générique a autant de chances que de segments d'être proche d'une requête. Pour qu'il pèse moins, réduire `NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE` ou l'exclure par `.nexusignore`.

### Indexation incrémentale et signal absent

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Avant d'écrire, `ProjectIndexingService` compare la provenance du commit sémantique à l'empreinte des fichiers enregistrés par l'indexation précédente. Égale : seuls les segments des fichiers modifiés ou ajoutés vont au fournisseur, et ceux des fichiers supprimés ou devenus illisibles sont retirés. Un `AGENTS.md`, non éligible, ne coûte aucun embedding. | `SemanticIncrementalIndexingTest#aModifiedFileIsTheOnlyOneSent`, `#anAddedFileIsTheOnlyOneSent`, `#aDeletedFileSendsNothing`, `#aChangeOfInstructionsOnlySendsNothing`, `#anUnchangedProjectSendsNothing`, `#aFileThatBecomesUnreadableIsRemovedAndLaterSentAlone` |
| [Existant vérifié] | Le commit sémantique porte l'empreinte des fichiers que cette indexation enregistre, fichiers illisibles écartés et fichiers refusés par leur analyseur compris : la recherche suivante l'accepte. | `SemanticIncrementalIndexingTest` (contrôle après chaque indexation), `#aFileRefusedByItsAnalyzerIsSentOnlyWhenItChanges` |
| [Existant vérifié] | Provenance absente ou différente : tous les fichiers éligibles sont vectorisés, sans `--rebuild`. | `SemanticIndexProvenanceIntegrationTest#everyIncompatibilityRevectorizesEveryEligibleFileEvenUnchanged` ; `ProjectIndexingPublicationTest#anInterruptedPublicationRevectorizesEveryFileEvenWhenOneChanged` ; `SemanticIncrementalIndexingTest#aDeletedSemanticIndexIsRebuiltWhenOneFileChanges` |
| [Existant vérifié] | Une recherche activée mais privée du signal donne sa cause par le [canal d'explication](search-ranking.md#openspec-lexical-text-analysis) : index absent ou incompatible, index illisible, fournisseur indisponible. La raison ne change ni les résultats ni leur ordre. | `SearchServiceIntegrationTest#everyResultExplainsWhyTheSemanticSignalIsMissing` ; `SemanticSearchStrategyTest#anIncompatibleIndexIsExplainedAndReportedOncePerGenerationWithoutPathNorQuery`, `#anUnreadableCommitIsExplainedAsAnUnreadableIndex`, `#anAvailableSignalGivesNeitherReasonNorReport` |

| Cas | Ce qui le détecte | Effet |
|---|---|---|
| Recherche sémantique désactivée entre-temps, avec modifications | empreinte du commit différente de l'état canonique précédent | tout vectoriser |
| Recherche sémantique désactivée, puis contenu revenu à l'identique | empreintes égales, vecteurs exacts | incrémental |
| Fournisseur, nom du modèle, dimension, borne de segments ou version de profil changés | provenance différente | tout vectoriser |
| Autre modèle servi sous le même nom et la même dimension | empreinte différente ([Empreinte du modèle](#empreinte-du-modèle)) | tout vectoriser |
| Arrêt ou échec entre le commit sémantique et la publication SQLite | projet resté `INDEXING` ou `FAILED` | tout vectoriser |
| Index sémantique absent | `isCompatible` rend faux | tout vectoriser |
| Index sémantique illisible sur un projet `READY` | `isCompatible` lève une erreur | projet `FAILED`, puis reconstruction dans une génération de secours |

`INDEX_SEMANTIC_SEGMENT_LIMIT` ne porte que sur les fichiers vectorisés : une indexation incrémentale ne le répète pas pour un fichier inchangé.

### Vues

Vue composants (organigramme) — Où le découpage s'insère-t-il entre le document et l'index vectoriel ?

```mermaid
flowchart LR
    subgraph semantique["Recherche et classement (search.semantic)"]
        service["SemanticIndexingService"]
        segmenter["DocumentSegmenter"]
        provider["EmbeddingProvider (port)"]
        index["LuceneSemanticSearchIndex"]
        strategy["SemanticSearchStrategy"]
    end
    subgraph contexte["Contexte"]
        factory["ContextFragmentFactory"]
    end
    service -->|document redigé| segmenter
    service -->|textes des segments| provider
    service -->|un document par segment| index
    strategy -->|plus proches voisins| index
    strategy -->|candidat avec plage de lignes| factory
```

Vue domaine (UML) — Quels types portent la plage de lignes d'un segment ?

```mermaid
classDiagram
    class DocumentSegment {
        <<record>>
        +LineRange lines
        +String header
        +String content
    }
    class SemanticVectorDocument {
        <<record>>
        +String relativePath
        +FileCategory category
        +String excerpt
        +int startLine
        +int endLine
        +float[] vector
    }
    class SemanticSearchHit {
        <<record>>
        +String relativePath
        +FileCategory category
        +String excerpt
        +double score
        +int startLine
        +int endLine
    }
    class SearchCandidate {
        <<record>>
        +String id
        +CandidateType type
        +Path path
        +LineRange semanticRange
    }
    class LineRange {
        <<record>>
        +int startLine
        +int endLine
    }
    DocumentSegment ..> SemanticVectorDocument : vecteur du segment
    SemanticVectorDocument ..> SemanticSearchHit : meilleur segment du fichier
    SemanticSearchHit ..> SearchCandidate : plage transmise
    DocumentSegment --> LineRange
    SearchCandidate --> "0..1" LineRange
```

Vue activité (organigramme) — Comment les frontières d'un segment sont-elles choisies ?

```mermaid
flowchart TD
    A["document redigé"] --> B{"en-tête + contenu dans la fenêtre ?"}
    B -- oui --> C["un segment : lignes 1 à n"]
    B -- non --> D["repérer les débuts de ligne, de symbole, ou de titre Markdown sans symbole"]
    D --> E["en-tête du segment, borné à la moitié de la fenêtre"]
    E --> F{"le reste tient dans la fenêtre ?"}
    F -- oui --> G["dernier segment"]
    F -- non --> H{"un symbole ou un titre débute dans la fenêtre ?"}
    H -- oui --> I["couper avant le dernier d'entre eux"]
    H -- non --> J{"une ligne débute dans la fenêtre ?"}
    J -- oui --> K["couper avant la dernière"]
    J -- non --> L["couper à la fenêtre, sans séparer une paire de substitution"]
    I --> M{"borne de segments atteinte ?"}
    K --> M
    L --> M
    M -- non --> E
    M -- oui --> N["diagnostic INDEX_SEMANTIC_SEGMENT_LIMIT"]
```

Vue séquence — Comment un document long est-il indexé, puis retrouvé avec sa plage ?

```mermaid
sequenceDiagram
    participant Publisher as IndexDocumentPublisher
    participant Service as SemanticIndexingService
    participant Segmenter as DocumentSegmenter
    participant Provider as EmbeddingProvider
    participant Index as LuceneSemanticSearchIndex
    participant Strategy as SemanticSearchStrategy
    Publisher->>Service: applyChanges(documents, chemins supprimés)
    loop chaque document redigé
        Service->>Segmenter: segment(document, contenu)
        Segmenter-->>Service: segments, lignes non couvertes
    end
    loop lots d'une fenêtre de texte au plus
        Service->>Provider: embedAll(textes des segments)
        Provider-->>Service: vecteurs
    end
    Service->>Index: suppression par chemin, puis un document par segment
    Service-->>Publisher: diagnostics de borne
    Strategy->>Index: search(vecteur, limite de fichiers)
    loop fichiers manquants, 16 requêtes au plus
        Index->>Index: plus proches segments, hors fichiers trouvés
    end
    Index-->>Strategy: meilleur segment de chaque fichier
```

Exigences : `semantic-embedding-indexing › Un document plus long que la fenêtre d'embedding est découpé en segments`, `› Les frontières des segments suivent la structure du document`, `› Un fichier figure au plus une fois dans les résultats sémantiques`, `› Le nombre de segments d'un fichier est borné`.

Vue séquence — Dans quel ordre l'index sémantique est-il comparé, écrit et publié ?

```mermaid
sequenceDiagram
    participant Index as ProjectIndexingService
    participant Store as SQLite
    participant Sem as SemanticIndexingService
    participant Lucene as LuceneSemanticSearchIndex
    participant Embed as EmbeddingProvider
    Index->>Store: findFiles (état canonique précédent)
    Index->>Sem: isCompatible(empreinte des fichiers précédents)
    Sem->>Lucene: provenance du commit
    alt provenance égale
        Index->>Sem: openSession(empreinte des fichiers à enregistrer, sans reconstruction)
        Index->>Sem: fichiers modifiés ou ajoutés, chemins supprimés
        Sem->>Embed: segments de ces seuls fichiers
    else absente ou différente
        Index->>Sem: openSession(empreinte des fichiers à enregistrer, reconstruction)
        Sem->>Embed: segments de tous les fichiers éligibles
    end
    Sem->>Lucene: commit avec la nouvelle empreinte
    alt publication réussie
        Index->>Store: fichiers et génération canoniques
    else arrêt ou échec avant SQLite
        Index->>Store: projet non READY
        Note over Index,Lucene: indexation suivante reconstruite en entier
    end
```

Vue activité (organigramme) — Dans quels cas l'index sémantique est-il reconstruit ?

```mermaid
flowchart TD
    debut([Indexation demandée]) --> active{"Sémantique activée ?"}
    active -- non --> rien["Index sémantique laissé en place"]
    active -- oui --> complet{"Reconstruction demandée, projet non READY ou index lexical absent ?"}
    complet -- oui --> tout["Tout vectoriser"]
    complet -- non --> prov{"Commit sémantique = état canonique précédent et configuration courante ?"}
    prov -- non --> tout
    prov -- oui --> delta["Vectoriser modifiés et ajoutés, retirer les supprimés"]
```

Exigences : `semantic-embedding-indexing › Une indexation incrémentale ne vectorise que les fichiers modifiés ou ajoutés`, `› Un index sémantique qui ne décrit pas l'état canonique précédent est reconstruit`, `› Une recherche privée du signal sémantique le dit dans son explication`.

Vue séquence — Comment l'indexation reprend-elle une indisponibilité transitoire du fournisseur d'embeddings ? (AUD-PRF-02)

```mermaid
sequenceDiagram
    participant I as ProjectIndexingService
    participant S as SemanticIndexingService
    participant P as OllamaEmbeddingProvider
    I->>S: vectorize(lot)
    S->>P: embedAll(lot) tentative 1
    P-->>S: EmbeddingProviderUnavailableException (HTTP 503)
    Note over S: avertissement code=embedding_provider_unavailable, attente 2 s interruptible
    S->>P: embedAll(lot) tentative 2
    P-->>S: vecteurs valides
    S-->>I: lot indexé, projet READY
    Note over S,P: Trois échecs de suite : dernière exception levée avec les précédentes en suppressed, projet FAILED. Erreur de contrat : un seul appel, jamais repris.
```

Exigences : `semantic-embedding-indexing › L'extrait sémantique ne normalise qu'un préfixe borné`, `› Une indisponibilité transitoire du fournisseur est reprise un nombre borné de fois`, `› Une erreur de contrat du fournisseur n'est pas reprise`, `› Le délai Ollama par défaut est celui de la qualification réelle`.

### Écarts et limites

- Limite : la recherche de voisins de Lucene est approchée. Quand plusieurs segments de même note se disputent la dernière place d'une requête, l'ordre des documents de l'index décide lequel est rendu ; il est stable pour un même index.
- Limite : la recherche de voisins étant approchée, un index mis à jour fichier par fichier peut classer deux segments proches autrement qu'un index reconstruit. `nexus index <projet> --rebuild` repart d'un index neuf.
- Limite : sans empreinte (serveur sans `/api/tags`, autre fournisseur), la provenance compare le nom du modèle seul : après un remplacement, lancer `nexus index <projet> --rebuild` pour chaque projet. Avec empreinte, un remplacement survenu entre la lecture de l'empreinte et l'embedding d'une requête n'est vu qu'à la requête suivante.
- Limite : une recherche arrêtée à ses 16 requêtes rend moins de fichiers que demandé. Seul le journal le signale (niveau WARNING) : la sortie de recherche CLI, REST et MCP n'a pas de champ de diagnostic, et en ajouter un changerait le contrat public.
- Limite : un segment a un seul vecteur, qui ne dit pas où est le sujet dans le segment. Le contexte sert le segment depuis sa première ligne. Un fragment reçoit au plus la moitié du budget de tâche, c'est-à-dire du budget demandé moins les instructions, skills et contexte Git retenus. Un segment de 12 000 caractères vaut 3 429 tokens estimés : il est servi entier à partir d'un budget de tâche de 6 858 tokens, un peu plus sous Windows, où chaque fin de ligne compte deux caractères. Le budget par défaut de la CLI, de REST et de MCP, 2 000 tokens, n'en sert que les 1 000 premiers, environ 3 500 caractères ; le fragment porte alors `truncated`. Pour lire un sujet placé plus loin : augmenter le budget (`--budget`, `tokenBudget`) ou lire le fichier à partir des lignes rendues. En contexte fédéré, le budget est d'abord réparti entre les projets : il en faut davantage.
- [Écart] Le délai par défaut de 120 s est celui du fournisseur : il vaut pour l'indexation et pour le vecteur de requête. Aucun paramètre propre à l'indexation ou à la requête n'a été ajouté (voir la limite sur le vecteur de requête ci-dessous).
- [Écart] Un délai dépassé n'est pas repris (revue de S4) : `EmbeddingProviderTimeoutException`, sous-classe de `EmbeddingProviderUnavailableException`, sort de `SemanticIndexingService#retrying` au premier appel ; la recherche la traite toujours comme une indisponibilité (dégradation).
- [Écart] Le délai du fournisseur est lu par `OllamaEmbeddingProvider.timeout()`, accesseur public, et non par un accès de package : le test de configuration est dans le paquet `com.nexus.application`.
- [Écart] `ProjectIndexingSemanticRetryTest` est dans le paquet `com.nexus.search.semantic` et non `com.nexus.index` : le constructeur de reprise du service est de package.
- Limite : les trois tentatives, l'attente initiale de 2 s, le facteur 2 et le plafond de 10 s n'ont pas de source mesurée ; ce sont des valeurs retenues par défaut. L'attente ajoutée à un lot est de 6 s au plus, hors durée des appels. Un délai dépassé coûte un seul délai ; seules des réponses 429 ou 5xx lentes portent le pire cas à 3 × le délai + 6 s (366 s par défaut, 1 806 s avec `NEXUS_OLLAMA_TIMEOUT_SECONDS=600`).
- Limite : pendant ce temps, `acquireRead` (`ProjectIndexLockManager#acquireRead`, `processGate.acquireUninterruptibly()`) bloque sans délai toute lecture du projet (recherche, contexte) et le permis de `IndexingCapacityGate` reste tenu. Aucun plafond cumulé n'existe pour une indexation entière : chaque lot peut recommencer son cycle. C'est une limite de disponibilité (déni de service local par un fournisseur lent) ouverte.
- Limite : le vecteur de requête (`SemanticSearchStrategy`) garde le délai de 120 s du fournisseur quand la requête n'a pas d'échéance globale (projet unique). Un délai propre de 60 s, remplaçable par `NEXUS_OLLAMA_TIMEOUT_SECONDS` explicite, aurait exigé un second délai dans le fournisseur, la fabrique et le contrat de configuration : écarté comme non petit. La recherche fédérée reste plafonnée par son échéance (`BE-0081`).
- Limite : la reprise est par lot, sans état conservé d'un lot à l'autre ; un fournisseur dont la connexion est refusée ou qui répond 429 ou 5xx pendant plus de 6 s fait passer le projet `FAILED`, de même qu'un seul délai dépassé, et le passage suivant reconstruit tout.

### Propositions et questions ouvertes

- Questions : aucune.
