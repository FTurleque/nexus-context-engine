# NEXUS Context Engine

> Moteur local d'intelligence de contexte pour projets logiciels : recherche hybride, ranking explicable et construction de contexte sous budget.

NEXUS n'est ni un chatbot, ni un LLM, ni un orchestrateur d'agents. Il se place entre les repositories et les consommateurs IA afin de sélectionner un contexte technique pertinent, borné et traçable.

## Pourquoi NEXUS ?

**NEXUS est le point de convergence du contexte** : il relie la demande de l'utilisateur, le code, la documentation, les instructions et les skills pour fournir à l'IA les éléments pertinents, sous un budget maîtrisé et avec une provenance explicable.

### Blade Runner : la référence d'origine

Le nom rend hommage à *Blade Runner* (Ridley Scott, 1982), où **Nexus** désigne les séries de réplicants, notamment les Nexus-6. Cette référence de science-fiction évoque l'intelligence artificielle, la mémoire et la place des connaissances dans la construction d'une identité.

> “More human than human.”
>
> — Devise de la Tyrell Corporation, énoncée par Eldon Tyrell dans *Blade Runner* (1982).

Pour le projet, ce clin d'œil donne une identité au nom ; la mission concrète reste de préparer le contexte dont les outils IA ont besoin.

> “All those moments will be lost in time, like tears in rain.”
>
> — Roy Batty, interprété par Rutger Hauer, *Blade Runner* (1982).

Cette seconde citation évoque la fragilité des souvenirs. Nous y voyons un écho à la connaissance d'un projet lorsqu'elle reste dispersée ou difficile à retrouver : NEXUS vise à rendre les informations utiles accessibles au moment de la demande. Ce rapprochement est une interprétation propre au projet.

### Charmed : un écho à la convergence

Dans *Charmed*, le manoir Halliwell se trouve au-dessus d'un **Nexus spirituel**, un point de puissance à égale distance de cinq éléments mystiques : la terre, le feu, l'eau, le bois et le métal.

Cette référence complémentaire illustre la convergence de plusieurs sources vers un même centre. Dans NEXUS, ce sont les sources de contexte qui se rejoignent pour former un ensemble sélectionné, cohérent et exploitable. Il s'agit d'une analogie symbolique, sans correspondance technique imposée entre les cinq éléments et les sources du moteur.

### Signature du projet

> **NEXUS — Là où les connaissances convergent, le contexte prend forme.**

*Formulation originale du projet, distincte des citations de fiction.*

Références culturelles et citations :

- [*Blade Runner* — répliques du film et attributions (IMDb)](https://www.imdb.com/title/tt0083658/quotes/).
- [*Blade Runner* — contexte et citations (Wikiquote)](https://en.wikiquote.org/wiki/Blade_Runner).
- [*Charmed* — Nexus spirituel (encyclopédie communautaire)](https://charmed.fandom.com/wiki/Nexus).

## État courant

```text
repository  FTurleque/nexus-context-engine
visibility  public
main        intégration, qualification et release (tags v*)
version     0.3.1
Java        runtime >=21 / release 21
Maven       3.10.3 via wrapper vérifié par SHA-512 versionné
```

La stratégie de branche est explicite : `main` est la seule branche d'intégration ; chaque changement y entre par une PR qualifiée, et une release est un tag `vX.Y.Z` posé sur un SHA de `main` (GEN-0089). La protection effective de `main` est un contrôle GitHub de gouvernance distinct du code versionné. NEXUS est actuellement maintenu par un seul mainteneur ; la qualité de merge repose sur les PR et gates automatisés exact-head plutôt que sur une seconde approbation humaine artificielle.

## Capacités

- indexation locale incrémentale de tout fichier texte, avec détection fail-closed des mutations concurrentes ;
- SQLite canonique et index Lucene reconstructibles ;
- JavaParser, Markdown, SCIP opportuniste borné, JDT LS opt-in et import MINOS ;
- recherche fichier/symbole/graphe/Git ;
- recherche sémantique locale opt-in ;
- fédération multi-projet avec limite de cardinalité appliquée avant résolution/readiness ;
- `ContextBundle` projet-local et fédéré avec budget final et travail préparatoire borné ;
- instructions AGENTS/Copilot/Claude/Gemini ;
- Agent Skills locaux + AI Skills Registry local ;
- contexte Git local à historique et diff bornés ;
- CLI, REST Quarkus et MCP Java STDIO ;
- distribution ZIP, installateur Windows self-contained et runtime Docker ;
- CodeQL, OSV, Trivy, SBOM, attestations et benchmarks de régression.

## Démarrage rapide

1. **Obtenir NEXUS** : installateur Windows, ZIP multiplateforme (Java 21 ou plus récent) ou image Docker, publiés avec chaque [release](https://github.com/FTurleque/nexus-context-engine/releases) ; ou construire le dépôt ([Build](#build)). `nexus` désigne ci-dessous la commande installée ; depuis un build, c'est `.\scripts\nexus.cmd` sous Windows ou `java -jar target/nexus-context-engine-0.3.1-cli.jar` ailleurs.
2. **Enregistrer et indexer un projet** :

   ```text
   nexus project add <chemin-du-projet> mon-app
   nexus index mon-app
   ```

3. **Chercher** :

   ```text
   nexus search mon-app "total de la facture" --limit 5 --explain
   ```

4. **Construire un contexte sous budget** :

   ```text
   nexus context mon-app "corriger l'arrondi du total de la facture" --budget 2000
   ```

5. **Brancher un assistant par MCP** : l'installateur Windows connecte les assistants choisis ; le [générateur de configurations](adapters/assistant-clients/README.md) couvre les autres cas.

Le détail, canal par canal, est dans [`docs/user/quickstart.md`](docs/user/quickstart.md).

## Invariants de hardening

### Filesystem et stockage

`ProjectPathGuard` protège les lectures sensibles sous la racine canonique et refuse traversal, symlink final et symlink d'ancêtre. Les sources SCIP, skills et customisations durcies passent par cette frontière.

`SafeFileIO` utilise `SecureDirectoryStream` lorsque le filesystem le supporte. Le fallback portable capture le chemin réel, le type et l'identité filesystem de chaque composant avant l'ouverture finale puis les revalide immédiatement après l'ouverture `NOFOLLOW_LINKS`, afin de détecter les substitutions visibles sans prétendre sandboxer un filesystem local hostile.

`NEXUS_MAX_FILE_SIZE_BYTES` vaut 8 MiB par défaut et possède un plafond dur de **256 MiB**. Les artefacts SCIP sont bornés séparément à **256 MiB maximum pour l'index complet** et **16 MiB maximum par message Protobuf**. `NEXUS_MAX_SCIP_INDEX_BYTES` et `NEXUS_MAX_SCIP_MESSAGE_BYTES` peuvent uniquement réduire ces plafonds, jamais les augmenter.

La découverte native partage un budget avant sélection de tokens :

```text
NEXUS_CONTEXT_DISCOVERY_MAX_VISITED_ENTRIES
NEXUS_CONTEXT_DISCOVERY_MAX_CANDIDATES
NEXUS_CONTEXT_DISCOVERY_MAX_BYTES
NEXUS_CONTEXT_DISCOVERY_MAX_MILLIS
```

Les défauts sont respectivement 100000 entrées, 5000 candidats, 32 MiB et 15 s. Un dépassement est fail-closed.

Sur POSIX, `NEXUS_HOME`, `indexes` et `locks` sont rendus privés (`0700`) et le fichier SQLite est durci en `0600`. Les chemins persistants NEXUS sont créés et revalidés composant par composant avec `NOFOLLOW_LINKS` : un symlink enfant précréé sous `indexes`, `locks` ou `jdtls-workspaces` est refusé. Sur Windows/filesystems sans vue POSIX, les ACL natives ne sont pas réécrites destructivement ; chaque chemin sensible créé/durci est inspecté lorsqu'une vue ACL existe, avec comparaison exacte du principal utilisateur et des principaux Windows attendus. `NEXUS_REQUIRE_PRIVATE_STORAGE=true` transforme une ACL sensible inattendue, un échec d'inspection ou l'impossibilité de démontrer la confidentialité via POSIX/ACL en échec fermé.

### Recherche et fédération

Le scope fédéré est limité à 100 projets uniques. La cardinalité canonique est vérifiée avant résolution/readiness.

Les limites REST fédérées réutilisent les politiques centrales de résultats et de budget contexte. Une map `constraints` non vide est rejetée tant qu'aucune sémantique de contrainte n'est implémentée.

La recherche Lucene borne une requête analysée à **128 termes uniques** avant expansion sur les cinq champs de recherche pour rester sous le budget de clauses du moteur.

Le Vector API reste volontairement absent des launchers de production : la qualification ABBA same-runner n'a pas démontré un bénéfice suffisamment robuste sans régression du p95 graphe. Toute adoption future exige une nouvelle mesure probante.

### Code Intelligence externe et indexation

Le framing JDT LS est borné avant allocation : message 16 MiB, headers 64 KiB, ligne de header 8 KiB et file entrante 256 messages maximum. Les URI JDT externes non `file:` sont ignorées plutôt que converties en chemins locaux.

L'analyse `--deep-java` est une frontière de confiance explicite : JDT LS ne démarre que si la racine canonique exacte du repository figure dans `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`. Une racine parente n'approuve pas implicitement ses descendants. Cette allowlist est locale à NEXUS et n'est pas transmise au subprocess.

Les tâches externes sont limitées à **8 workers réellement actifs** à l'échelle JVM et leur timeout global est plafonné à **3 600 s**. Le circuit-breaker par provider linéarise validation+démarrage et ouverture après timeout afin qu'une vérification devenue obsolète ne puisse pas lancer un nouveau worker. Les mutations d'index file-backed disposent en plus d'un budget global non bloquant : `NEXUS_MAX_CONCURRENT_INDEXING` vaut **2** par défaut, accepte de 1 à 16 et rejette explicitement la surcharge au lieu d'empiler un travail sans borne.

Toutes les sources de Code Intelligence convergent vers une politique commune de métadonnées décodées : champs UTF-8 bornés, **100 000 symboles**, **250 000 relations** et **64 MiB de métadonnées UTF-8 cumulées** maximum par snapshot avant canonicalisation/déduplication secondaire.

L'import MINOS conserve une limite de transport de **128 MiB** et le JSON est traité en streaming : l'arbre complet n'est pas matérialisé. Le parseur conserve ses limites internes de faits, puis le snapshot est soumis aux plafonds communs ci-dessus. La CLI lit stdin sous la même borne sans conserver un `byte[]` complet du payload en parallèle.

### REST et observabilité

Le listener applicatif reste local-first sur `127.0.0.1:8080`. Health et métriques vivent sur un listener de management distinct, loopback-only :

```text
127.0.0.1:9000/q/health
127.0.0.1:9000/q/health/ready
127.0.0.1:9000/q/metrics
```

Les endpoints `/q/*` ne sont pas servis par le listener applicatif. Hors loopback, l'API métier échoue fermé si transport sécurisé effectif, token robuste ou allowlist de racines ne sont pas démontrés.

Les corps HTTP applicatifs sont limités explicitement à **1 MiB** avant désérialisation. Les mappers d'erreur REST retournent des messages publics stables sans recopier les chemins ou diagnostics internes des exceptions ; une saturation du budget d'indexation est exposée en `503 Service Unavailable` avec `Retry-After`.

### Sémantique, Ollama et secrets

Le sémantique reste désactivé par défaut. Une URL Ollama distante doit utiliser HTTPS ; HTTP distant exige explicitement :

```text
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true
```

Les credentials intégrés dans `NEXUS_OLLAMA_BASE_URL` sont refusés. Les secrets à forte confiance sont redigés avant embeddings et à la frontière finale de chaque `ContextBundle`, y compris pour instructions natives, skills et diff Git. Les clés JSON/JavaScript entre guillemets, les assignments contenant des espaces, les assignments sensibles cités ou scalaires non cités, y compris les valeurs courtes, ainsi que les clés composées usuelles (`DB_PASSWORD`, `AWS_SECRET_ACCESS_KEY`, `MY_CLIENT_SECRET`, `database.password`), les clés camelCase qui se terminent par un composant sensible (`dbPassword`, `jwtSecret`), les clés `AccountKey` et `SharedAccessKey`, les clés placées en tête d'une chaîne citée (`"POSTGRES_PASSWORD=…"`), les indices cités (`config["password"] =`), les appels `put`, `putIfAbsent`, `setProperty`, `setenv` et `Map.entry`, y compris à clé constante (`PASSWORD_KEY`), les paires `to`, les littéraux SQL (`IDENTIFIED BY`, `PASSWORD`, `SET PASSWORD FOR`), les valeurs triple-quotées, concaténées ou parenthésées et le mot de passe d'une URL dès 1 caractère, même sans utilisateur, sont pris en charge. Le sont aussi les formes des fichiers de configuration, de déploiement et de script : paires nom et valeur (YAML, JSON, attributs XML), scalaires YAML de bloc, heredocs, continuations de ligne, `ENV`, `ARG`, `#define`, `?=`, `default` d'une `variable` Terraform, `curl -u` et `ConvertTo-SecureString`. Les composants `token`, `auth`, `pwd`, `credentials`, `private_key`, `access_key`, `secretKey` et `Authorization`, les en-têtes `Bearer`, les jetons `sk-`, `sk_live_`, `xoxb-`, `AIza`, `glpat-`, `npm_`, `hf_`, `SG.` et `ya29.`, le chemin d'un webhook Slack, les lignes privées d'une clé PuTTY, un jeton dans la partie utilisateur d'une URL, les blocs `PGP PRIVATE KEY BLOCK`, la balise `<password>` et les éléments XML au nom composé (`<db-password>`, `<db_password>`), l'option `--password` et les options au nom composé (`--api-key`, `--db-password`) sont aussi redigés (politique `secret-redaction-v14`). Les clés privées reconnues mais tronquées sont redigées jusqu'à la fin du contenu ; un bloc de clé privée reste redigé derrière un marqueur `-----BEGIN ` qui n'ouvre pas de clé, seul un marqueur dont les tirets de fin sont sur sa ligne ouvre une clé, et ses mots se lisent sans tenir compte de la casse, toute suite d'espaces, de tabulations ou d'espaces insécables valant un blanc ; un `-----END` placé après d'autres caractères ferme le bloc à la fin de sa ligne. Un fichier dont une valeur sensible dépasse 4 096 caractères est exclu seul des index et des contextes, avec un diagnostic public. Le profil sémantique courant est `content-v14`, ce qui force le rebuild d'un ancien index incompatible.

La configuration Ollama est bornée à **1 024 dimensions** et **600 s** de timeout maximum afin qu'une variable d'environnement ne puisse pas neutraliser les protections de ressources.

Une qualification réelle périodique/manuelle télécharge Ollama **0.33.3**, vérifie son archive Linux amd64 contre un SHA-256 versionné, lance `qwen3-embedding:0.6b` uniquement sur loopback, exécute `RealSemanticSearchBenchmarkTest`, impose des seuils de qualité/non-régression et conserve le rapport comme preuve.

### SQLite

SQLite reste l'autorité canonique. Depuis V005, `symbols` impose aussi au niveau base :

```text
start_line >= 1
end_line >= start_line
```

Les snapshots de Code Intelligence externes sont persistés avec des `PreparedStatement` réutilisés et des batches bornés de 1 000 faits afin d'éviter un statement SQL par symbole/relation.

## Build

Sous Windows :

```powershell
.\mvnw.cmd clean install
```

Sous Linux/macOS :

```bash
sh ./mvnw clean install
```

Le wrapper utilise **Maven 3.10.3**. Son archive est vérifiée contre une ancre SHA-512 stockée dans `config/tool-integrity.properties`. JDT LS utilise de la même façon une ancre SHA-256 versionnée. Le runtime Ollama utilisé par la qualification réelle possède également une ancre SHA-256 repository-pinned.

Pour l'installateur Windows, tout `ISCC.exe` réutilisé doit correspondre à la version Inno Setup épinglée et présenter une signature Authenticode valide de l'éditeur attendu ; sinon le bootstrap versionné est utilisé puis requalifié.

## CLI

Après build :

```powershell
java -jar .\target\nexus-context-engine-0.3.1-cli.jar --help
```

Commandes principales :

```text
project add
project list
project remove
index [--rebuild] [--deep-java]
minos-import
search
search-federated
context
context-federated
context-compare
inspect
freshness
symbols
usages
--help
--version
```

Pour `--deep-java`, configurez `NEXUS_JDTLS_HOME` **et** la racine canonique approuvée dans `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`.

## Distribution

`clean install` produit notamment :

```text
target/nexus-context-engine-0.3.1-cli.jar
target/nexus-context-engine-0.3.1-cli.jar.sha256
target/distribution/nexus-context-engine-0.3.1.zip
target/distribution/nexus-context-engine-0.3.1.zip.sha256
target/licenses/THIRD_PARTY_NOTICES.txt
target/sbom/bom.json
```

La distribution Windows x64 ajoute le ZIP self-contained et le setup EXE avec leurs SHA-256.

## CI et supply-chain

Les gates comprennent :

- **NEXUS CI** : Windows et Linux (`ubuntu-24.04`) sur le Java 21 livré, tests, distribution, JaCoCo, SBOM/notices, ancres d'intégrité et contrats documentaires ;
- **Windows Installer** ;
- **Docker Distribution** : smokes CLI/MCP/REST, Trivy, SBOM image et gate de vulnérabilités ;
- **Scale Benchmark** : SQLite, graphe, fédération, découverte native filesystem et segments vectorisés ;
- **Scanner Corpus Benchmark** ;
- **Indexing Heap Benchmark** et **Redaction Throughput Benchmark** : mémoire d'une indexation et débit de masquage des secrets ;
- **CodeQL** exact-head ;
- **OSV-Scanner** : delta PR + SBOM agrégé ;
- **SonarCloud** : Quality Gate sur les changements de PR ;
- **Semantic Search Real Qualification** : périodique/manuelle, Ollama réel épinglé + benchmark de qualité.

Les Actions contrôlées sont épinglées par SHA immuable.

## Publication Docker

La release est déclenchée uniquement par un tag `vX.Y.Z` (ou `vX.Y.Z-rc.N` pour une pré-version) sur le HEAD exact de `main`.

Docker Distribution construit l'image une fois, la qualifie, puis l'exporte avec hash et ID. `release.yml` charge et vérifie cette **image exacte déjà qualifiée** ; il ne la reconstruit pas.

Les tags version et SHA sont immuables. Le préflight GHCR échoue fermé sur les erreurs ambiguës et n'autorise une reprise que lorsque le contenu existant est identique au contenu qualifié. `latest` est le seul pointeur mutable.

## Configuration importante

```text
NEXUS_HOME
NEXUS_REQUIRE_PRIVATE_STORAGE
NEXUS_MAX_FILE_SIZE_BYTES
NEXUS_MAX_SCIP_INDEX_BYTES
NEXUS_MAX_SCIP_MESSAGE_BYTES
NEXUS_CODE_INTELLIGENCE_TIMEOUT_SECONDS
NEXUS_MAX_CONCURRENT_INDEXING
NEXUS_JDTLS_HOME
NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS
NEXUS_CONTEXT_DISCOVERY_MAX_VISITED_ENTRIES
NEXUS_CONTEXT_DISCOVERY_MAX_CANDIDATES
NEXUS_CONTEXT_DISCOVERY_MAX_BYTES
NEXUS_CONTEXT_DISCOVERY_MAX_MILLIS
NEXUS_SEMANTIC_PROVIDER
NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE
NEXUS_OLLAMA_BASE_URL
NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA
NEXUS_OLLAMA_EMBEDDING_MODEL
NEXUS_OLLAMA_EMBEDDING_DIMENSIONS
NEXUS_OLLAMA_TIMEOUT_SECONDS
NEXUS_REST_API_TOKEN
NEXUS_REST_ALLOWED_PROJECT_ROOTS
NEXUS_REST_EXPOSURE_MODE
NEXUS_RUNTIME
```

## Documentation

- démarrage rapide : [`docs/user/quickstart.md`](docs/user/quickstart.md) ;
- architecture : [`docs/architecture/overview.md`](docs/architecture/overview.md) ;
- CI/supply-chain : [`docs/developer/ci-and-supply-chain.md`](docs/developer/ci-and-supply-chain.md) ;
- release/recovery : [`docs/developer/release-and-recovery.md`](docs/developer/release-and-recovery.md) ;
- REST : [`docs/developer/rest-api.md`](docs/developer/rest-api.md) ;
- sémantique : [`docs/developer/semantic-search.md`](docs/developer/semantic-search.md) ;
- Code Intelligence/JDT : [`docs/developer/code-intelligence.md`](docs/developer/code-intelligence.md) ;
- gouvernance des branches : [`docs/developer/branch-governance.md`](docs/developer/branch-governance.md) ;
- limites courantes : [`docs/developer/current-limitations.md`](docs/developer/current-limitations.md) ;
- roadmap : [`docs/project/governance/ROADMAP.md`](docs/project/governance/ROADMAP.md).

## Licence

NEXUS Context Engine est un logiciel **propriétaire source-available**. Copyright © 2026 Fabrice Turleque. Tous droits réservés. Les conditions complètes figurent dans [`LICENSE`](LICENSE).
