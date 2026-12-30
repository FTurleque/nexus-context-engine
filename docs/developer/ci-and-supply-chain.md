# CI, couverture et supply-chain

Ce document décrit le contrat courant de qualification et de publication de NEXUS 0.3.1 après les campagnes **NXA3 + NXA4 + NXA7**. Le code et les workflows versionnés restent l'autorité exécutable.

## Branches et exact-head

`main` est la seule branche d'intégration et la source des releases ([GEN-0089](../architecture/adr/GEN-0089-integrer-et-publier-depuis-la-seule-branche-main.md)). Une PR n'entre sur `main` qu'après qualification de son **HEAD exact**, et une release est un tag `vX.Y.Z` posé sur un SHA de `main`.

NEXUS CI et CodeQL checkoutent explicitement `github.event.pull_request.head.sha` sur pull request. CodeQL vérifie ensuite que `git rev-parse HEAD` correspond au SHA attendu.

Le ruleset GitHub actif `Protect main` protège `main`, exige le passage par pull request et le merge commit, interdit suppression/non-fast-forward et impose les checks permanents approuvés.

NEXUS est actuellement maintenu par **un seul mainteneur**. La politique de merge repose donc sur la PR, le SHA candidat et les gates automatisés ; elle n'exige pas de seconde approbation humaine. Les audits ne doivent pas traiter cette absence comme un hardening tant que le modèle de maintenance n'est pas explicitement modifié.

Les workflows versionnés qualifient aussi chaque push sur `main` : NEXUS CI, CodeQL et OSV écoutent directement la branche, Docker Distribution écoute ses chemins, et les benchmarks et l'installateur Windows sont réutilisés par des callers `main-push-*.yml` avec leurs filtres de chemins.

## NEXUS CI

`.github/workflows/ci.yml` qualifie les PR vers `main` et les pushes sur `main` :

- Windows : Temurin 21 à la version déclarée et livrée ([Java livré](#java-livré)), tests des hooks Claude Code et du contrat token REST, puis qualification locale `scripts/validate-phase-6.ps1` ; en CI (`CI` ou `GITHUB_ACTIONS` définie), ce script échoue si le Maven Wrapper vérifié échoue, sans repli sur le Maven du runner ;
- Linux : le même Java sur `ubuntu-24.04`, **Maven 3.10.3**, reactor complet, tests, distribution, JaCoCo, SBOM et notices ;
- vérification explicite des ancres d'intégrité Maven/JDT LS et des autres outils de qualification versionnés ;
- vérification des contrats documentaires machine-vérifiables **avant** le reactor ;
- job `Archgate ADR rules` : règles `docs/architecture/adr/*.rules.ts` exécutées par `archgate check` avec la version épinglée et vérifiée d'Archgate (section [OpenSpec adr-rule-enforcement](#openspec-adr-rule-enforcement)).

Le profil Maven `ci-strict-specified-tests` s'active automatiquement lorsque `CI=true`. Il force alors `surefire.failIfNoSpecifiedTests=true` : toute commande CI ciblée avec `-Dtest=...` échoue si le sélecteur ne correspond à aucun test. Hors CI, la valeur reste `false` afin de préserver les scripts développeur historiques qui sélectionnent un test `core` depuis le reactor multi-module.

JaCoCo est un gate du lifecycle `verify`, pas seulement un rapport : chaque bundle de code doit conserver les seuils de lignes et de branches versionnés dans les POM. Les seuils sont placés sous la baseline courante afin de bloquer les régressions significatives sans transformer l'ajout du gate en hausse artificielle immédiate de couverture.

Le gate documentaire contrôle notamment :

- listener management `127.0.0.1:9000` séparé du listener API ;
- politique Ollama distante et opt-in HTTP ;
- redaction de secrets + [profil sémantique](semantic-search.md#protection-des-secrets) ;
- JDT LS : confiance racine exacte + framing 16 MiB / 64 KiB / 8 KiB / 256 messages ;
- maximum 8 tâches externes actives et circuit-breaker linéarisé ;
- métadonnées Code Intelligence bornées avant canonicalisation ;
- Lucene : 128 termes analysés uniques ;
- stockage POSIX : 0700/0600 et mode ACL fail-closed optionnel ;
- revalidation filesystem du fallback `SafeFileIO` ;
- `constraints` non supportées rejetées ;
- installateur JDT LS vérifié contre l'ancre repository-pinned ;
- qualification sémantique réelle exact-head disponible avec runtime Ollama épinglé ;
- non-adoption mesurée du Vector API dans les launchers de production ;
- politique de maintenance solo documentée.

## Hygiène des workflows

`scripts/release/workflow_hygiene.py` vérifie les workflows de `.github/workflows/` et les actions composites `.github/actions/*/action.yml` ; chaque contrôle rejette aussi une fixture négative de `scripts/release/fixtures/workflow-hygiene/`.

- **Épinglage** (`test-tool-integrity-anchors.sh`) : chaque `uses:` externe est épinglé par SHA complet suivi de `# vX.Y.Z` ; un même SHA porte le même commentaire partout ; une action n'a qu'une version majeure dans l'ensemble des workflows. Les workflows réutilisables OSV sont épinglés sur le SHA de **commit** d'un tag publié, jamais sur le SHA de l'objet tag.
- **Tags amont** (`.github/workflows/action-pin-upstream.yml`, chaque lundi, sur `workflow_dispatch` et sur toute PR qui touche `.github/workflows/`, `.github/actions/` ou `workflow_hygiene.py`, PR Dependabot comprises) : la commande `upstream` compare chaque SHA épinglé au commit du tag nommé par son commentaire (`git ls-remote --tags`, tag annoté déréférencé par `^{}`). Ce job a besoin du réseau et ne fait pas partie des checks obligatoires ; les contrats hors réseau rejouent la comparaison sur des sorties `ls-remote` enregistrées.
- **Formes YAML** (les deux scripts de contrat) : l'analyseur lit ligne à ligne ; la commande `forms`, aussi lancée en tête de `inputs` et `timeouts`, refuse ce qu'il ne sait pas lire : un job écrit en flow mapping (`b: { runs-on: … }`), une collection en flow comme élément de séquence (`- {uses: …}`) ou comme valeur de `jobs`, `steps`, `with`, `env`, `run`, `uses`, `script`, `runs-on`, `timeout-minutes`, une ancre, un alias ou une clé de fusion (`&x`, `*x`, `<<:`), une clé citée parmi `jobs`, `steps`, `runs-on`, `timeout-minutes`, `run`, `uses`, `with`, `script`, une clé suivie d'espaces avant « : » (`- run : …`, `runs-on : …`), une clé de job placée entre l'indentation de l'identifiant du job et celle de sa première clé, et un `run:` ou `script:` qui n'est pas un bloc `|`/`>` mais se poursuit sur les lignes suivantes (valeur vide, scalaire simple continué, chaîne citée non refermée). Un `run:` multiligne s'écrit en bloc `|` ; un `run:` vide suivi d'une clé (`defaults: run: shell: bash`) est un mapping et reste accepté. Les clés d'un job se lisent à l'indentation de sa première clé, quelle qu'elle soit. Les lignes de texte d'un bloc `run:`/`script:` sont du script, pas du YAML : `forms` ne les lit pas (`label : valeur` y reste accepté), `inputs` les lit.
- **Inputs** (`test-operational-doc-contracts.sh`) : aucune expression `${{ inputs.` dans un bloc `run:` ni dans le paramètre `script:` d'une étape (`actions/github-script`), workflows et actions composites compris ; la valeur passe par une variable d'environnement de l'étape (`REQUESTED: ${{ inputs.profile }}`), puis la validation `ci|full` s'applique à la variable.
- **Jeton du checkout** (`credentials`, `test-operational-doc-contracts.sh`) : chaque étape `actions/checkout` de `.github/workflows/` et de `.github/actions/` déclare `persist-credentials: false` sous `with:` ; une étape sans clé, sans bloc `with:`, avec plusieurs blocs `with:`, avec la clé répétée (même avec `false` en premier) ou avec une autre valeur que `false` fait échouer le contrôle en nommant le fichier et la ligne. Le code exécuté après le checkout ne trouve donc pas de jeton dans `.git/config`. Aucune étape ne pousse avec Git après un checkout (aucun `git push` ni `git tag` dans `.github/workflows/`) ; `release.yml` lit `origin/main` par `git fetch --no-tags origin main`, qui n'exige pas de jeton sur un dépôt public, et ses étapes de publication s'authentifient par `GHCR_TOKEN` et `GH_TOKEN`.
- **Contexte dans le shell** (`contexts`, `test-operational-doc-contracts.sh`) : liste blanche : dans le texte d'un bloc `run:` et dans le paramètre `script:` d'une étape, seules les expressions `github.event_name`, `github.sha`, `github.run_id`, `runner.*`, `matrix.*`, `env.*` et `inputs.*` (ce dernier refusé aussi par `inputs`) sont admises, lues après passage en minuscules, suppression des blancs autour du point et réécriture de `['nom']` en `.nom`, sur une ou plusieurs lignes ; tout autre contexte (`github.actor`, `github.head_ref`, `github.triggering_actor`, `github.event.*`, `steps.*`, `needs.*`), toute fonction ou tout opérateur fait échouer le contrôle. La valeur passe par `env:` (`GHCR_USER: ${{ github.actor }}`, `BENCHMARK_PROFILE: ${{ steps.profile.outputs.value }}`, `PR_BASE_SHA: ${{ github.event.pull_request.base.sha }}`), puis le shell lit `"$GHCR_USER"`. Le dépôt n'interpole aujourd'hui que `github.event_name` dans un bloc `run:`.
- **JDK et image des gates requis Linux** (`toolchain`, `test-operational-doc-contracts.sh`) : les jobs `linux-reactor` de `ci.yml` et `build-sbom` de `osv-scanner.yml` tournent sur `ubuntu-24.04` avec la `java-version` du job `windows-gate`, elle-même égale à la version déclarée ([Java livré](#java-livré)). Le contrôle refuse une image qui n'est pas `ubuntu-NN.NN`, une version non exacte, et une version différente de celle de `windows-gate`. Les noms de checks requis ne changent pas ([branch-governance.md](branch-governance.md)). La montée du JDK change toutes les étapes Java 21 ensemble.
- **Java déclaré** (`java-runtime`, `test-operational-doc-contracts.sh`) : chaque étape Java 21 et les images d'exécution des deux Dockerfiles suivent la version déclarée ; voir [Java livré](#java-livré).
- **Filtres de chemins** (`paths`, `test-operational-doc-contracts.sh`) : les filtres `pull_request` et `push` de `docker-distribution.yml` listent `mvnw`, `mvnw.cmd`, `.mvn/**`, `config/tool-integrity.properties`, `scripts/release/verify-pinned-checksum.sh` et `scripts/release/ToolArchiveVerifier.java` (le Dockerfile construit avec `./mvnw`) et `LICENSE` (copié dans l'image) ; ceux de `windows-installer.yml` et `main-push-windows-installer.yml` listent `config/tool-integrity.properties`. Le contrôle refuse aussi tout motif des trois workflows dont le premier segment littéral n'est pas suivi par Git (`git ls-files`), comme l'ancien `'src/**'` ; hors dépôt Git il sort en code 2.
- **Durée** (`test-operational-doc-contracts.sh`) : tout job qui déclare `runs-on:` déclare `timeout-minutes`. Un job qui appelle un workflow réutilisable (`uses:`) n'accepte pas `timeout-minutes` : il est borné par les jobs du workflow appelé, eux-mêmes soumis à ce contrôle, ou, pour un workflow externe comme OSV, par ce workflow et la borne de 6 h de GitHub.
- **Images de runner** (`test-operational-doc-contracts.sh`) : les jobs de benchmark et de qualification de performance (`scale-benchmark.yml`, `lucene-lifecycle-benchmark.yml`, `scanner-corpus-benchmark.yml`, `git-context-cache-qualification.yml`, job `scale-comparison` de `runtime-flags-qualification.yml`, jobs `minos-replay` et `index-baselines` de `measurement-tools.yml`, job `search-quality` de `search-quality.yml`, job `semantic-diagnostics` de `semantic-search-qualification.yml`) tournent sur `ubuntu-24.04` et `windows-2025`, pour que leurs budgets comparent des mesures prises sur la même image. Les autres jobs restent sur `ubuntu-latest` et `windows-latest`, sauf les deux gates requis Linux (voir « JDK et image des gates requis Linux » ci-dessous). Le retrait d'une image épinglée par GitHub fait échouer le benchmark ; la montée d'image est alors explicite.
- **Cache Maven** : `setup-java` `cache: maven` n'est activé sur aucun job. Mesure du 2026-10-30 sur `linux-reactor` (`ubuntu-latest`) : sans cache, l'étape `Run Maven reactor` dure 80, 102 et 114 s sur trois runs de PR ; avec cache, 102 s au premier run (cache absent, puis 5 s de sauvegarde) et 90 s au second (≈ 270 Mo restaurés en 2 s). L'écart reste dans la variance d'un run à l'autre : le cache n'apporte pas de gain mesurable et ajouterait une surface d'empoisonnement. Les jobs de release et de qualification d'artefacts publiés restent de toute façon construits sans cache.

## Ordre aléatoire et preuve de règle de classe

`.github/workflows/test-order-and-floor-proof.yml` porte deux jobs hors des checks obligatoires de `main` (liste de `.claude/rules/ci-and-scripts.md`), car leur coût (build complet du reactor ou du module REST) ne se justifie pas à chaque PR :

- `random-order` (`:41`, planification du lundi 04:23 UTC et `workflow_dispatch`, jamais sur `pull_request`) exécute les tests de `adapters/mcp-java` et de `adapters/rest-quarkus` dans un ordre aléatoire de classes (`ClassOrderer$Random`) et de méthodes (`MethodOrderer$Random`).
  - Graine : l'input `seed` ou, à défaut, l'identifiant du run ; elle passe par `env:`, est validée (`^[0-9]{1,18}$`) et est imprimée dans le log avec la commande de rejeu (`gh workflow run test-order-and-floor-proof.yml -f seed=<graine>`).
  - Rapports : seuls `TEST-*.xml` et `*.txt` de `surefire-reports` des deux modules sont conservés, 7 jours (`nexus-random-order-reports-<run_id>`) ; le dépôt est public, et ces rapports portent les propriétés système de la JVM forkée et `system-out` / `system-err` : un journal de test ne contient jamais d'en-tête `Authorization`, de jeton ni de secret de CI.
  - Rejouabilité : `-Dsurefire.runOrder=alphabetical` (`:85-94`) fixe la liste de classes que `ClassOrderer$Random` mélange. Sans lui Surefire la découvre dans l'ordre du système de fichiers du runner, et deux runs à graine égale exécutent des classes dans un ordre différent (constaté sur MCP, runs 50360550557 et 50361021387).
  - Préparation : le POM parent et le `core` sont installés sans leurs tests (`-pl core -am install -DskipTests`, `:83` ; le POM parent doit y figurer, sinon Maven ne résout pas les dépendances transitives du `core` pour les modules) ; JaCoCo est coupé (`-Djacoco.skip=true`).
  - Module REST : l'ordre par défaut n'y révèle rien, car Quarkus y exécute les `@QuarkusTest` avant les autres classes ; `-Dsurefire.runOrder=alphabetical` ou `reversealphabetical` n'y change pas l'ordre des classes. Voir [adapter-coverage-gates.md](adapter-coverage-gates.md#openspec-adapter-contract-tests) pour l'indépendance de la suite REST vis-à-vis de l'ordre.
  - Rejeu local d'un échec :

    ```bash
    ./mvnw -B -ntp -pl adapters/mcp-java,adapters/rest-quarkus verify -Djacoco.skip=true -Dsurefire.runOrder=alphabetical \
      '-Djunit.jupiter.testclass.order.default=org.junit.jupiter.api.ClassOrderer$Random' \
      '-Djunit.jupiter.testmethod.order.default=org.junit.jupiter.api.MethodOrderer$Random' \
      -Djunit.jupiter.execution.order.random.seed=<graine>
    ```

- `class-floor-proof` (`:109`, planification, `workflow_dispatch` et `pull_request` sur le workflow, `scripts/release/prove-class-floor-regression.sh`, `pom.xml` et `adapters/rest-quarkus/pom.xml`) rejoue la preuve qu'une règle JaCoCo `CLASS` fait échouer le build : voir [adapter-coverage-gates.md](adapter-coverage-gates.md#openspec-coverage-gates).

Le workflow respecte l'hygiène ci-dessus : actions épinglées par SHA, `timeout-minutes`, `ubuntu-24.04`, `persist-credentials: false`, input hors de `run:`.

## Scripts de validation

Les seuls points d'entrée de validation sont `scripts/validate-phase-6.ps1` (qualification Windows complète, appelée par le job `Windows gate`) et `scripts/self-smoke.ps1` (self-smoke du JAR, exigé avant toute PR). Les runners d'itération `validate-iteration-*.ps1` sont archivés, non maintenus, dans `scripts/archive/`.

Les scripts actifs de `scripts/` importent `scripts/lib/NexusScript.psm1`, seul endroit qui définit `Invoke-Maven`, `Resolve-AbsolutePath` et `Invoke-NexusJson`. `Invoke-Maven` appelle le Maven Wrapper vérifié (`mvnw.cmd` ou `mvnw`) ; en CI (`CI` ou `GITHUB_ACTIONS` définie), un wrapper absent ou en échec lève une exception, sans repli ; hors CI, le repli sur le Maven installé est averti. Un code de sortie Maven non nul lève une exception qui porte ce code. `scripts/tests/Test-NexusScript.ps1` couvre ces cas sur des wrappers factices et tourne dans le job `Windows gate` ; le contrat `test-operational-doc-contracts.sh` échoue si un script actif hors `scripts/lib/` et `scripts/archive/` appelle Maven directement ou redéfinit ces fonctions.

## Windows Installer

`.github/workflows/windows-installer.yml` est un gate exact-head de packaging et de comportement Windows. Ses filtres PR couvrent les sources qui peuvent modifier le payload distribué :

- `core/src/**` ;
- `adapters/**` ;
- POM, wrapper Maven et configuration `.mvn/**` ;
- scripts/distribution/packaging Windows.

Une modification Java ordinaire ne peut donc plus contourner le smoke du ZIP self-contained et de l'installateur Windows avant intégration dans `main`.

Signature Authenticode (`AUD-DEP-21`, `AUD-SEC-06`, `AUD-DEP-03`) :

- les assets Windows d'une release ne sont pas signés Authenticode (pas de certificat de signature de code payant, [SEC-0068](../architecture/adr/SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md)) : `release.yml` appelle `windows-installer.yml` avec `require_authenticode: false` et sans aucun secret ; leur provenance est l'attestation GitHub vérifiée par le job `publish` ;
- `secrets: inherit` est refusé dans `.github/workflows/` ; un workflow réutilisable ne reçoit, par leur nom, que les secrets qu'il déclare ;
- `windows-installer.yml` garde une signature optionnelle pour une qualification manuelle (`workflow_dispatch` avec `require_authenticode: true`) : le job entre alors dans l'environnement `release`, et seules les étapes « Build self-contained Windows distribution » et « Build production installer » reçoivent les secrets PFX, jamais sur `pull_request` ; l'installeur de smoke n'est jamais signé ;
- `build-windows-distribution.ps1` et `build-windows-installer.ps1` retirent ces variables de l'environnement du processus avant Maven, jpackage, le smoke CLI et Inno Setup, puis les passent en paramètres à `sign-windows-artifact.ps1` ;
- `sign-windows-artifact.ps1` décode le PFX dans un répertoire propre à l'appel sous `RUNNER_TEMP` et l'efface dans un bloc `finally` ; aucun chemin n'est publié dans `GITHUB_ENV`, et l'étape `always()` de nettoyage reste en défense en profondeur.

Le contrat `scripts/release/test-final-audit-contracts.sh` (bloc « Sprint 9 : secrets-signature ») vérifie ces règles.

NXA7 a également durci le bootstrap `mvnw.cmd` après qu'un runner Windows a reçu un HTTP 403 via `Invoke-WebRequest` sur Maven Central. Le wrapper :

1. conserve Maven **3.10.3** comme version de bootstrap ;
2. préfère `curl.exe` avec suivi des redirections et retries (le wrapper Unix `mvnw` retente aussi, par `curl --retry` ou `wget --retry-on-http-error`, un téléchargement refusé en HTTP 429 par Maven Central ; durées dans [Reprises sur un refus HTTP 429](#reprises-sur-un-refus-http-429)) ;
3. bascule vers Windows PowerShell avec un User-Agent explicite si `curl.exe` est absent ou échoue ;
4. refuse toujours l'archive si son SHA-512 ne correspond pas à l'ancre versionnée dans `config/tool-integrity.properties` ;
5. conserve cette archive vérifiée comme ancre locale et l'extrait par la classe .NET `System.IO.Compression.ZipFile`, après avoir retiré un arbre partiel (`Expand-Archive` échoue sous Windows PowerShell 5.1 sur les images `windows-2025` récentes ; contrat de fin de `scripts/release/test-tool-integrity-anchors.sh`) ;
6. compare l'arbre Maven extrait, fichier par fichier, à l'archive vérifiée **avant chaque réutilisation** ;
7. reconstruit automatiquement l'arbre extrait si une mutation ou un fichier inattendu est détecté.

La résilience réseau ne modifie donc pas la racine de confiance du bootstrap et une compromission du cache extrait n'est plus silencieusement réutilisée.

## CodeQL, OSV et SonarCloud

- CodeQL : Java/Kotlin `security-extended`, `build-mode: manual` (compilation des sources et des tests par `./mvnw` sur le Java déclaré), contrat exact-head ;
- OSV : delta PR + scan bloquant du SBOM CycloneDX agrégé ;
- workflows réutilisables OSV épinglés sur `v2.8.0` (SHA de commit), qui échouent fermé lorsqu'un scan est incomplet ;
- SonarQube Cloud : GitHub App en Automatic Analysis, avec Quality Gate externe sur les changements de PR.

Un check externe n'apparaît pas nécessairement dans la liste des workflows GitHub Actions ; la qualification finale d'une PR doit donc regarder les **check-runs du commit**, pas seulement les workflow runs.

## Benchmarks

`scale-benchmark.yml` couvre :

- SQLite ;
- graphe ;
- fédération ;
- découverte native filesystem sous `ContextDiscoveryLimits` ;
- travail d'un graphe riche en appels et segments vectorisés de fichiers longs, par des compteurs ([scale-regression-benchmark.md](scale-regression-benchmark.md#travail-du-graphe-et-segments-de-fichiers-longs)).

Le benchmark natif crée un corpus hermétique de 1 000 skills et vérifie frontière exacte, compteurs, déterminisme et durée. Voir [`native-context-discovery-limits.md`](native-context-discovery-limits.md).

`redaction-throughput-benchmark.yml` (PR qui modifie `core/src/main/java/com/nexus/security/**`, à la demande, release) et `indexing-heap-benchmark.yml` (PR qui modifie `index/**`, `search/**`, `security/**` ou `persistence/sqlite/**` de `com.nexus`, chaque lundi, à la demande, release) lancent `RedactionThroughputBenchmarkTest` et `IndexingHeapPeakBenchmarkTest` sur `ubuntu-24.04`, avec un seuil qui fait échouer le job ; les bancs Lucene, Git et scanner ont eux aussi un seuil. Le job `publish` de `release.yml` les exige tous les deux. Voir « OpenSpec performance-benchmark-thresholds » ci-dessous.

`scanner-corpus-benchmark.yml` qualifie séparément le comportement/performance du scanner sur son corpus dédié. Les tests du reactor couvrent en plus l'explosion de répertoires vides et le batching mémoire des index dérivés ; voir [`indexing-corpus-limits.md`](indexing-corpus-limits.md).

La borne Lucene de 128 termes est couverte par un test de non-régression du reactor plutôt que par une baisse de seuil benchmark.

### Qualification sémantique réelle

`.github/workflows/semantic-search-qualification.yml` n'est pas exécuté sur chaque PR. Ses déclencheurs et ses corpus suivent [BE-0090](../architecture/adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md) :

- sur une PR vers `main`, lorsque le workflow, l'ancre d'intégrité ou le code/test sémantique concerné change : corpus réduit `pr` ;
- sur un `push` vers `main` qui touche ces mêmes chemins, donc après fusion : corpus complet `full` (le dépôt sans ses documents datés, ses tests ni ses contrôles, borné par `RealSemanticBenchmarkCorpusTest` ; voir [`semantic-search.md`](semantic-search.md#dépassement-de-décembre-2026-et-borne-du-corpus-full)), groupé par SHA : un push ultérieur ne l'annule pas et un run en cours n'est jamais annulé ;
- manuellement, corpus au choix (`full` par défaut) ;
- selon une planification mensuelle, sur `main` : corpus `full`.

La release n'exige pas cette qualification ; voir [`semantic-search.md`](semantic-search.md#qualification-réelle-et-release).

Le workflow :

1. résout `NEXUS_HEAD_SHA` vers le **HEAD exact de la PR** ou le SHA exact du run hors PR, checkout ce SHA puis vérifie `git rev-parse HEAD` ;
2. télécharge Ollama **0.33.3** depuis sa release officielle, par l'action locale `.github/actions/ollama-embedding-runtime` (étapes 2 à 5) ;
3. vérifie l'archive Linux amd64 contre le SHA-256 versionné dans `config/tool-integrity.properties` ;
4. démarre Ollama uniquement sur `127.0.0.1:11434` ;
5. pull `qwen3-embedding:0.6b` et vérifie que son ID de manifest attendu commence par **`ac6da0dfba84`** ;
6. exécute `RealSemanticSearchBenchmarkTest` sur le snapshot NEXUS exact, avec le corpus `SEMANTIC_CORPUS`, et exige que le rapport référence `NEXUS_HEAD_SHA` et ce corpus ;
7. exige un index sémantique non vide et des floors de recall/hit/MRR, ainsi qu'une absence de régression supérieure à 0,10 face au baseline ;
8. résume le débit d'embeddings (CPU du runner, requêtes, tokens, secondes, tokens/s) dans `throughput.json` et dans le résumé du job ;
9. conserve versions, logs et rapport JSON comme artefacts pendant 90 jours.

Le job dispose d'un budget de **45 minutes** pour le corpus `pr` et d'un budget de **180 minutes** pour le corpus `full`. Ces budgets sont dérivés des mesures et non d'un confort arbitraire ; voir [`semantic-search.md`](semantic-search.md#budget-de-temps-de-la-qualification-réelle).

Sur `workflow_dispatch` avec `diagnostics` à `true`, le job `semantic-diagnostics` lance en plus, sur le même runtime, `SemanticSearchBenchmarkTest` (corpus synthétique de 8 documents) et `RealSemanticRetrievalDiagnosticTest` (corpus `full` borné, un rapport par poids RRF), sans seuil : ce sont des outils de mesure dont les rapports JSON sont conservés 90 jours. Le job dispose d'un budget de **240 minutes** : le diagnostic a duré 2 h 58 le 2026-10-30 (run 41122508294), dont l'indexation sémantique du snapshot complet d'alors (environ 0,94 M de tokens estimés), avant la borne du corpus `full` ; sa durée sur le corpus borné n'est pas encore mesurée.

Ce gate est une sentinelle de qualité réelle et un gate ciblé des changements sémantiques, pas une dépendance nécessaire au fonctionnement lexical ni un téléchargement imposé aux PR sans rapport avec cette surface.

### Tests de mesure opt-in

Un test de `src/test` désactivé par défaut par une propriété système a un lanceur automatisé (contrat `test-final-audit-contracts.sh`) :

| Test | Lanceur | Déclencheurs | Prérequis installé par le job |
|---|---|---|---|
| `MinosRealIntegrationTest` | job `minos-replay` de `measurement-tools.yml`, via `scripts/validate-minos-integration.ps1`, qui prépare son bac à sable sous `target/m13-replay` à la racine du dépôt, répertoire de travail des tests de `core` | PR qui touche le workflow, le script ou un de ces tests ; `workflow_dispatch` ; chaque lundi | distribution MINOS 1.2.0 Windows x64 vérifiée contre `config/tool-integrity.properties`, Java 24, fixture `fixtures/typescript/typescript-modules` du dépôt MINOS au commit du tag `v1.2.0` |
| `LargeScaleSearchBaselineTest` | job `index-baselines` de `measurement-tools.yml` | idem | snapshot `git archive` du commit testé |
| `SmallDeltaIndexingBaselineTest` | job `index-baselines` de `measurement-tools.yml` | idem | snapshot `git archive` du commit testé |
| `ContextRedactionCostBenchmarkTest` | job `index-baselines` de `measurement-tools.yml` | idem | idem |
| `SemanticSearchBenchmarkTest` | job `semantic-diagnostics` de `semantic-search-qualification.yml` | `workflow_dispatch` avec `diagnostics` | runtime Ollama de la qualification réelle |
| `RealSemanticRetrievalDiagnosticTest` | job `semantic-diagnostics` de `semantic-search-qualification.yml` | `workflow_dispatch` avec `diagnostics` | runtime Ollama de la qualification réelle |
| `RedactionThroughputBenchmarkTest` | job `benchmark` de `redaction-throughput-benchmark.yml` (`-Dtest=RedactionThroughputBenchmarkTest`, `-Dnexus.scale.benchmark.enabled=true`) | PR vers `main` qui touche `core/src/main/java/com/nexus/security/**`, le banc, son corpus synthétique (`IndexingHeapPeakBenchmarkTest`), le script de seuils, son test ou le workflow ; `workflow_dispatch` ; release | JDK déclaré, `ubuntu-24.04` |
| `IndexingHeapPeakBenchmarkTest` | job `benchmark` de `indexing-heap-benchmark.yml` (`-Dtest=IndexingHeapPeakBenchmarkTest`, `-Dnexus.scale.benchmark.enabled=true`, profil `ci`) | PR vers `main` qui touche `index/**`, `search/**`, `security/**` ou `persistence/sqlite/**` de `core/src/main/java/com/nexus/`, le banc, le script de seuils, son test ou le workflow ; chaque lundi 04:23 UTC ; `workflow_dispatch` ; release | JDK déclaré, `ubuntu-24.04` |
| `RepositoryReferenceCorpusTest` | job `search-quality` de `search-quality.yml`, via `scripts/compare-search-quality.sh` (`-Dtest=RepositoryReferenceCorpusTest`, `-Dnexus.search.quality=true`), une fois par côté | PR vers `main` qui touche `search/**`, `ranking/**`, `index/**`, `scan/**`, `persistence/sqlite/**`, `security/**`, `paths/**` ou `config/**` de `core/src/main/java/com/nexus/`, les migrations SQLite, la mesure, ses ressources, le script ou le workflow ; `workflow_dispatch` avec un commit de départ facultatif | historique Git complet ; compare la tête à son point de départ, sur le contenu du départ ([search-ranking.md](search-ranking.md#openspec-search-quality-reference-corpus)) |

En CI, les baselines mesurent le snapshot NEXUS lui-même : elles vérifient que l'outil de mesure fonctionne et produisent un rapport de référence, sans seuil. Les deux bancs de redaction et de heap, eux, font échouer leur job sous un seuil versionné. La mesure sur un portefeuille de dépôts externes reste locale, par les scripts `scripts/measure-iteration-16-*.ps1` et `scripts/measure-iteration-17-*.ps1` (voir [`large-scale-baseline-runbook.md`](large-scale-baseline-runbook.md)). Ces scripts restent actifs et importent `scripts/lib/NexusScript.psm1` ; seuls les runners `validate-iteration-*.ps1` sont archivés.

### Vector API

`runtime-flags-qualification.yml` conserve la comparaison ABBA same-runner entre le contrat de production et `--add-modules=jdk.incubator.vector`. La mesure historique a montré un léger gain global mais une légère régression du p95 graphe ; le module incubateur reste donc **non adopté par défaut**. Le contrat final d'audit interdit son ajout silencieux dans les launchers de production sans nouvelle décision mesurée.

## Docker Distribution : construire une fois

`.github/workflows/docker-distribution.yml` ne publie rien dans GHCR. Il construit l'image une seule fois et exécute sur cette image les smokes CLI/MCP/REST, Trivy, SBOM et gates de vulnérabilités.

Les images de base builder/runtime sont écrites en clair dans `FROM`, avec tag et digest, et `verify-image-java.sh` lit le Java de l'image qualifiée et de l'image de repli avant l'export ([Java livré](#java-livré)). Les Dockerfiles n'exécutent **aucun `apt-get`** après ces bases :

- le builder utilise le wrapper repository-pinned `./mvnw`, donc Maven **3.10.3** après vérification de l'ancre SHA-512 versionnée et de l'arbre extrait ;
- le runtime n'installe pas `curl`/`wget` uniquement pour le healthcheck ;
- `/usr/local/bin/nexus-healthcheck` utilise le support TCP de Bash contre le listener management local.

Le contenu OS de ces couches dépend donc des digests de base, et non de l'état courant d'un miroir APT au moment de la build.

Le smoke REST respecte la séparation NXA4 :

- health sondé **dans le conteneur** par `/usr/local/bin/nexus-healthcheck` sur `127.0.0.1:9000/q/health/live` ;
- endpoint métier vérifié séparément via le port applicatif publié ;
- le port management n'est pas exposé à l'hôte uniquement pour satisfaire la CI.

Le template Compose réutilise le même probe embarqué : il ne tente plus de lire `/q/health/live` sur le listener applicatif.

Avant les smokes, le workflow vérifie sur l'image construite que l'UID `10001` ne peut écrire ni les JAR ni les scripts d'entrée, que `/opt/nexus/LICENSE` et `/opt/nexus/THIRD_PARTY_NOTICES.txt` sont présents, que les labels `org.opencontainers.image.{source,licenses,revision,version}` portent le SHA testé et la version du `pom.xml` (passés par `--build-arg`), et que l'image déclare son `HEALTHCHECK`. Le smoke REST attend l'état `healthy` de cette sonde sans Compose. Le smoke de l'image de repli reconstruit `Dockerfile.runtime` depuis un staging qui contient aussi un `docker/.env` et un répertoire de données ; une sonde de contexte vérifie que `Dockerfile.runtime.dockerignore` les laisse hors du contexte. Le détail utilisateur (immuabilité, fichiers d'ignore, durcissement Compose) est dans [docs/user/docker-installation.md](../user/docker-installation.md).

Pour une release, Docker Distribution exporte ensuite l'image qualifiée avec son SHA-256 d'archive, son ID Docker et le SHA Git. Le job de publication vérifie ce handoff et **ne reconstruit jamais l'image**.

## Publication GHCR

`.github/workflows/release.yml` est déclenché par un tag `vX.Y.Z` (ou `vX.Y.Z-rc.N` pour une pré-version) sur le HEAD exact de `main`.

Le préflight GHCR :

- autorise un tag réellement absent ;
- échoue sur auth/réseau/timeout/serveur ou réponse ambiguë ;
- autorise une reprise idempotente si le tag existant correspond à l'image qualifiée ;
- échoue définitivement si un tag immuable contient un autre contenu ;
- exige que tags version et SHA convergent sur le même digest.

Les attestations de provenance et SBOM portent sur le digest publié. `latest` n'est déplacé qu'après succès des références immuables.

## Ancres d'intégrité

`config/tool-integrity.properties` contient les ancres indépendantes :

- Maven 3.10.3 : SHA-512 ;
- Eclipse JDT LS 1.60.0-202606262232 : SHA-256 ;
- Ollama 0.33.3 Linux amd64, utilisé uniquement par la qualification sémantique réelle et ses diagnostics : SHA-256 ;
- MINOS 1.2.0 Windows x64, utilisé uniquement par le replay `minos-replay` de `measurement-tools.yml` : SHA-256 ;
- Archgate (`archgate.version`, 0.61.0) Linux x64, utilisé par le job `Archgate ADR rules` de NEXUS CI : SHA-256 de l'archive de release `archgate-linux-x64.tar.gz`, vérifié par `scripts/release/install-archgate.sh` avant extraction ;
- Java 21 livré : deux versions, sans empreinte ([Java livré](#java-livré)).

### Java livré

`config/tool-integrity.properties` est la seule déclaration du Java 21 que NEXUS livre et avec lequel la CI le qualifie. Elle porte deux clés, publiées ensemble par Adoptium et qui ne se calculent pas l'une depuis l'autre :

| Clé | Contenu | Qui la suit |
|---|---|---|
| `java.runtime.version` | version réelle, celle de la propriété Java du même nom | tag de l'image d'exécution (`-LTS` retiré, `+` remplacé par `_`), Java lu dans les livrables |
| `java.setup-java.version` | nom de cette version pour `actions/setup-java` | chaque `java-version` de version majeure 21 dans `.github/workflows/` et `.github/actions/` |

```mermaid
flowchart LR
    DECL["config/tool-integrity.properties : java.runtime.version, java.setup-java.version"]
    subgraph local["Sans réseau : contracts.sh"]
        JR["workflow_hygiene.py java-runtime"]
    end
    subgraph hebdo["Hebdomadaire : action-pin-upstream.yml"]
        JU["workflow_hygiene.py java-upstream"]
    end
    subgraph livrables["Livrables qualifiés"]
        IMG["docker-distribution.yml : verify-image-java.sh"]
        WIN["build-windows-distribution.ps1 : Assert-NexusBundledJava"]
    end
    WF["java-version 21 des workflows"] --> JR
    DF["dernier FROM des deux Dockerfiles"] --> JR
    DECL --> JR
    DECL --> JU
    API["API Adoptium"] --> JU
    DECL --> IMG
    DECL --> WIN
    JR -- divergence --> KO["échec : fichier et ligne"]
    JU -- version dépassée --> KO2["code 1 : deux versions"]
    JU -- source illisible --> KO4["code 2 : rien n'a été comparé"]
    IMG -- version différente --> KO3["échec avant export"]
    WIN -- version différente en CI --> KO3
```

- **Textes** (`java-runtime`) : une version flottante, en retard ou non littérale (`${{ … }}`, `java-version-file`) échoue avec le fichier et la ligne ; les étapes d'une autre version majeure ne sont pas contrôlées. Les images d'exécution des deux Dockerfiles sont la même, digest compris.
- **Non couvert** : l'étape `build` de `packaging/docker/Dockerfile` compile avec le JDK de l'image `maven` épinglée. Ce JDK n'est ni livré ni comparé à la déclaration.
- **Livrables** : `verify-image-java.sh` lit `java.runtime.version` dans un conteneur de l'image ; `build-windows-distribution.ps1` la lit dans le runtime produit par jpackage. Ce contrôle porte sur la version, pas sur le fournisseur du JDK. Hors CI, un écart de la distribution Windows ne produit qu'un avertissement : un build du poste avec un autre JDK reste possible.
- **Fraîcheur** (`java-upstream`) : chaque lundi et sur `workflow_dispatch`, jamais sur une PR, le job `java-upstream` compare la déclaration à la dernière Temurin 21 stable d'Adoptium. Une source indisponible sort en code 2, distinct du code 1 d'une version dépassée.
- **Montée** : skill `nexus-dependency-bump`, section « JDK livré ». Une PR Dependabot sur `eclipse-temurin` reste rouge tant que les deux clés, les workflows et l'autre Dockerfile ne suivent pas.

Sur Unix et Windows, les wrappers Maven conservent l'archive dont le checksum correspond à l'ancre versionnée. `scripts/release/ToolArchiveVerifier.java`, lancé en mode source Java avant Maven, exige ensuite que l'installation extraite soit une projection exacte de cette archive : contenu identique, aucun symlink et aucun fichier supplémentaire. Un écart reconstruit le cache extrait depuis l'archive vérifiée.

### Cache GitHub Actions du wrapper

Maven Central limite le débit des runners (HTTP 429, au-delà des reprises de `mvnw`). Chaque job qui lance Maven sur le runner appelle donc, après `setup-java`, l'action locale `.github/actions/maven-wrapper-cache` :

1. elle lit la version dans `mvnw` et l'empreinte dans `config/tool-integrity.properties`, qui forment avec l'OS la clé `nexus-maven-wrapper-<OS>-<version>-<sha512>`, sans `restore-keys` : une montée de Maven change la clé ;
2. elle restaure la seule archive ZIP, `~/.m2/wrapper/dists/nexus/apache-maven-<version>/apache-maven-<version>-bin.zip` (`%USERPROFILE%` sous Windows), jamais l'arbre extrait ;
3. `scripts/release/maven-wrapper-cache.sh verify` compare l'archive à l'ancre : une archive altérée est supprimée avec un avertissement, et le wrapper la retélécharge. La clé étant immuable, effacer alors l'entrée par `gh cache delete` ;
4. `mvnw --version` ou `mvnw.cmd --version` refait la vérification du wrapper et extrait Maven ;
5. sans entrée en cache, l'archive vérifiée est enregistrée aussitôt, même si le job échoue ensuite.

Une PR lit les entrées de `main` et les siennes ; ce qu'elle écrit n'est pas lu par `main`. Trois limites :

- le build Windows signé (`require_authenticode: true`) ne lit aucun cache partagé et télécharge Maven ;
- le build de l'image Docker lance le wrapper dans le conteneur, hors de portée de ce cache : il télécharge Maven et ses dépendances, avec les reprises décrites plus bas ;
- les dépendances (`~/.m2/repository`) relèvent d'une autre action, décrite ci-dessous.

### Cache GitHub Actions des dépendances

Maven Central refuse aussi des dépendances en HTTP 429. Les qualifications et benchmarks **non obligatoires** appellent donc, après l'action du wrapper, `.github/actions/maven-dependency-cache`, qui restaure `~/.m2/repository` et l'enregistre en fin de job réussi :

- clé `nexus-maven-deps-<OS>-<scope>-<année-mois>-<empreinte des pom>`, avec `scope` égal à `core` ou `adapters`. Après un changement de pom, l'entrée la plus récente du même mois est reprise et seul l'écart est téléchargé ; le mois borne l'accumulation d'anciennes versions ;
- les modules NEXUS (`io/github/fturleque`) sont supprimés après restauration : un module installé par un autre commit n'est jamais utilisé.

Ces artefacts n'ont pas d'ancre versionnée, contrairement à l'archive Maven. Les checks obligatoires de `main` et l'installateur Windows n'appellent donc pas l'action, et elle ne restaure ni n'enregistre rien sur un tag : ces builds prouvent que les dépendances restent téléchargeables, et ne comptent que sur les reprises ci-dessous face à un 429. Le contrat `scripts/release/test-tool-integrity-anchors.sh` refuse l'action dans leurs workflows.

### Reprises sur un refus HTTP 429

Lors de la release 0.3.1 (run `51467819704`, tentative 1), Maven Central a refusé un runner pendant au moins 165 s, sans en-tête `Retry-After`. Les reprises couvrent donc plusieurs minutes, sans cache ni miroir supplémentaire :

| Téléchargement | Réglage | Attente maximale |
|---|---|---|
| archive Maven, `mvnw` et `mvnw.cmd` avec `curl` | `--retry 8 --retry-max-time 300`, attente doublée à chaque essai | 255 s |
| archive Maven, `mvnw` avec `wget` | `--tries=24 --waitretry=60` | 276 s |
| POM, plugins et dépendances | `.mvn/maven.config` : 8 reprises, 10 s de plus à chaque essai | 360 s par artefact |

- `curl` et Maven respectent un `Retry-After` ; `wget` l'ignore. `curl` abandonne si l'attente demandée dépasse sa borne de 300 s. Dans les wrappers, il retente toute erreur (`--retry-all-errors`) : un premier build hors ligne, ou un 403 avant le repli PowerShell de `mvnw.cmd`, attend donc jusqu'à 255 s, chaque échec étant affiché.
- Maven lit `.mvn/maven.config` dans tous les builds du dépôt, y compris celui de l'image Docker et les builds locaux. Ces attentes ne concernent que les réponses 429 et 503 : un artefact absent (404) échoue aussitôt.
- Les vérifications ne changent pas : l'archive reste comparée à l'ancre SHA-512 après téléchargement.
- Le `timeout-minutes` du job reste la borne finale. Un blocage plus long que ces attentes fait encore échouer le job ; relancer alors les jobs échoués, sans toucher au tag.

Le contrat `scripts/release/test-tool-integrity-anchors.sh` refuse un retour à des attentes plus courtes.

`scripts/install-jdtls.ps1` conserve l'archive JDT LS sous le cache NEXUS, la re-hashe contre **l'ancre versionnée dans le repository**, puis reconstruit un staging propre à chaque invocation avant de remplacer l'installation existante. Un simple dossier `plugins/` préexistant n'est donc plus une preuve d'intégrité.

`scripts/release/test-tool-integrity-anchors.sh` est exécuté par NEXUS CI. Il vérifie la présence/formulation des ancres et altère volontairement un cache extrait synthétique afin de confirmer que mutations et fichiers inattendus sont rejetés. Une montée de version doit modifier version + hash dans la même revue.

## SQLite

Les migrations sont forward-only et protégées par checksum `script_sha256`. Depuis V005, `symbols` impose :

```text
start_line >= 1
end_line >= start_line
```

V004 invalide les index historiques incompatibles avant V005. Les tests couvrent base fraîche, upgrade V004, conservation des données valides, idempotence et rejet d'INSERT SQL invalide.

## Outillage Maven épinglé et licences

Le `pluginManagement` du pom racine épingle par propriété chaque plugin du build, y compris ceux du cycle de vie que Maven lierait sinon à sa propre distribution : `maven.clean-plugin.version`, `maven.resources-plugin.version`, `maven.jar-plugin.version`, `maven.install-plugin.version`, `maven.deploy-plugin.version` et `maven.site-plugin.version` (le site n'est pas produit, mais `requirePluginVersions` contrôle aussi ce cycle). Dependabot suit ces propriétés comme les autres.

L'exécution `enforce-nexus-toolchain` de `maven-enforcer-plugin` applique :

- `requireJavaVersion` `[21,)` et `requireMavenVersion` `[3.10.0,)`, plancher de la ligne Maven 3.10 du wrapper ;
- `requirePluginVersions` : un plugin sans version explicite, ou en `LATEST`/`RELEASE`/`SNAPSHOT`, fait échouer le build ;
- `requireUpperBoundDeps` : un transitif résolu sous la version qu'exige un autre chemin du graphe fait échouer le build en nommant la dépendance et ses chemins. Les exclusions (`org.jctools:jctools-core`, `org.jspecify:jspecify` et six artefacts `io.smallrye.common:smallrye-common-*`, tous fixés par le BOM Quarkus) sont listées et justifiées dans le pom, à revoir à chaque montée de `quarkus.platform.version`. `jna` est géré avec `jna-platform` pour que le BOM Quarkus ne le ramène pas sous la version qu'exige `jna-platform`.

`requireUpperBoundDeps` est préféré à `dependencyConvergence`, trop bruyant avec les BOM Quarkus.

L'exécution `aggregate-third-party-notices` de `license-maven-plugin` produit `target/licenses/THIRD_PARTY_NOTICES.txt` pour les portées `compile` et `runtime`. `licenseMerges` regroupe les variantes de libellé sous un libellé unique (par exemple « The Apache Software License, Version 2.0 » et « Apache-2.0 » sous « Apache License, Version 2.0 »). `includedLicenses` est la liste blanche — Apache 2.0, BSD 2-Clause, BSD 3-Clause, MIT, MIT No Attribution, CC0 1.0, EPL 1.0, EPL 2.0, EDL 1.0 — et `failOnBlacklist=true` fait échouer le build si une dépendance livrée ne porte aucune licence de cette liste. Une dépendance multi-licence est acceptée lorsque l'une de ses licences y figure (cas de JNA, JavaParser et des API Jakarta sous EPL 2.0 ou GPL 2.0 avec exception Classpath). `failOnMissing=true` refuse une dépendance sans licence déclarée. Toute nouvelle licence exige une modification revue du pom.

## Dependabot

`.github/dependabot.yml` cible explicitement `main` pour Maven, GitHub Actions et Docker ; `main` est la seule branche d'intégration. L'entrée GitHub Actions liste aussi `/.github/actions/*`, que `/` ne couvre pas. L'entrée Docker suit les images de `/packaging/docker` et ignore les montées majeures d'`eclipse-temurin` : NEXUS livre Java 21. Le contrat `scripts/release/docker_contracts.py` exige cette exclusion et l'écriture des images en clair, car Dependabot ne suit pas une image passée par `ARG`.

## Politique d'échec

Un résultat rouge ou ambigu n'est pas un PASS :

- tests/JaCoCo : corriger code ou test ;
- CodeQL/OSV/Trivy/SonarCloud : traiter le finding/gate ;
- contrat documentaire divergent : corriger doc ou source de vérité, jamais supprimer le contrôle sans justification ;
- artefact/hash/digest incohérent : échec ;
- registry ambiguë : échec ;
- benchmark hors budget : analyser le run exact-head ;
- qualification sémantique réelle sous les floors ou manifest modèle divergent : analyser modèle/runtime/ranking avant de modifier les seuils ;
- tag immuable divergent : échec définitif, jamais d'écrasement automatique.

## OpenSpec build-reproducibility

Spec : [`openspec/specs/build-reproducibility/spec.md`](../../openspec/specs/build-reproducibility/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section porte la conception et l'existant vérifié des quatre exigences de reproductibilité du build et d'épinglage de son outillage. La description courante de l'outillage reste celle de la section « Outillage Maven épinglé et licences » ci-dessus ; la procédure de release (mise à jour de l'horodatage, comparaison des empreintes) est dans [release-and-recovery.md](release-and-recovery.md#horodatage-reproductible).

### Conception (build-reproducibility)

- **Build reproductible.** Le pom racine fixe `project.build.outputTimestamp` (`pom.xml:36`) ; sa valeur est mise à jour avec la version à chaque release. La vérification compare les SHA-256 du JAR CLI et du ZIP de distribution entre deux `./mvnw -B -ntp clean verify -DskipTests` successifs : le ZIP est assemblé en phase `verify`, un `clean package` ne le produit pas. Hors périmètre : l'image Docker et l'installeur Inno Setup, dont les outils tiers écrivent des horodatages.
- **Outillage épinglé.** `pluginManagement` épingle `maven-clean-plugin`, `maven-resources-plugin`, `maven-jar-plugin`, `maven-install-plugin`, `maven-deploy-plugin` et `maven-site-plugin` par propriétés, suivies par Dependabot. L'exécution `enforce-nexus-toolchain` de `maven-enforcer-plugin` ajoute `requirePluginVersions` (`pom.xml:344`) et `requireUpperBoundDeps` (`pom.xml:350`) et fixe `requireMavenVersion` à `[3.10.0,)` (`pom.xml:339-342`), plancher de la ligne Maven 3.10 du wrapper.
- **Bornes supérieures.** `requireUpperBoundDeps` est préféré à `dependencyConvergence`, trop bruyant avec les BOM Quarkus. Les exclusions (`org.jctools:jctools-core`, `org.jspecify:jspecify` et six artefacts `io.smallrye.common:smallrye-common-*`) sont listées et justifiées dans le pom, qui porte aussi les versions en présence et l'action de revue ; à revoir à chaque montée de `quarkus.platform.version`. `jna` est géré à `5.19.1` (`pom.xml:55`) pour que le BOM Quarkus ne le ramène pas sous la version qu'exige `jna-platform`.
- **SLF4J.** `slf4j.version` gère `slf4j-api` et `slf4j-jdk14` : l'API et son fournisseur ont la même version dans les JAR CLI et MCP. `requireUpperBoundDeps` fait échouer le build en nommant `org.slf4j:slf4j-api` dès qu'une dépendance en demande une plus récente ; la réponse est de monter la propriété.

### Comportement existant vérifié (build-reproducibility)

**[Existant vérifié]** Le contrat `scripts/release/test-final-audit-contracts.sh:403-470` (bloc « Sprint 9 : maven-build ») lit `pom.xml` et exige : un `project.build.outputTimestamp` ISO-8601 UTC, les six plugins épinglés par propriété en version stable, `requireMavenVersion` à `[3.10.0,)`, `requirePluginVersions` et `requireUpperBoundDeps` présents. La procédure de release documente la mise à jour de l'horodatage (`scripts/release/test-final-audit-contracts.sh:471-472`) et la skill `nexus-dependency-bump` l'échec `requireUpperBoundDeps` (`:473-474`).

**[Existant vérifié]** Le build `./mvnw -B -ntp clean install` passe avec ces règles. Deux `./mvnw -B -ntp clean verify -DskipTests` successifs ont donné les mêmes SHA-256 pour le JAR CLI, le ZIP de distribution, le JAR principal, les JAR des adaptateurs et `bom.json` (mesure manuelle, sans relevé conservé).

### Sortie précédente d'une construction Windows (`audit-1116-s7-hygiene-code-scripts-installateur`)

`build-windows-distribution.ps1` (`:204-205`) et `build-windows-installer.ps1` (`:114`) appellent `Remove-NexusBuildOutput` (`scripts/lib/NexusScript.psm1:263`) au lieu de `Remove-Item -ErrorAction SilentlyContinue` : la suppression garde `SilentlyContinue` pour qu'un chemin absent ne soit pas une erreur, puis un `Test-Path -LiteralPath` lève `Previous build output could not be removed: <chemin>` si un chemin subsiste, avant tout dossier recréé, ZIP, `.sha256` ou appel d'ISCC. Les filtres `paths` de `windows-installer.yml` et `main-push-windows-installer.yml` couvrent `scripts/lib/**`.

```mermaid
flowchart TD
    S["build-windows-distribution.ps1 ou build-windows-installer.ps1"] --> R["Remove-NexusBuildOutput : Remove-Item -ErrorAction SilentlyContinue sur chaque chemin"]
    R --> C{"Test-Path -LiteralPath : un chemin subsiste ?"}
    C -- oui --> E["throw : nomme le premier chemin restant ; ni dossier recréé, ni ZIP, ni .sha256, ni ISCC"]
    C -- non --> N["New-Item des dossiers de travail, puis copies ou compilation"]
```

Preuve : `Test-NexusScript.ps1` ouvre un fichier en `FileShare.None` sous Windows et vérifie l'échec qui nomme le chemin, pour un dossier et pour un fichier seul.

### Écarts et limites (build-reproducibility)

- Le scénario de la spec écrit `clean package` ; le ZIP n'existe qu'après `clean verify`. La procédure de release utilise `verify`.
- Aucun contrat ni job de CI ne lance deux builds pour comparer les empreintes : la comparaison reste une étape de la procédure de release.
- Le build rouge sur un plugin sans version, sur une borne supérieure violée ou sur un Maven antérieur à 3.10.0 n'est pas exercé : les contrats vérifient la configuration de l'enforcer, pas l'échec qu'elle produit.

## OpenSpec adr-rule-enforcement

Spec : [`openspec/specs/adr-rule-enforcement/spec.md`](../../openspec/specs/adr-rule-enforcement/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section relie l'exécution des règles Archgate des ADR à la CI. Le contenu des règles relève de chaque ADR (`docs/architecture/adr/*.rules.ts`).

### Comportement existant vérifié (adr-rule-enforcement)

- **[Existant vérifié]** Installation. Archgate ne s'installe pas par un gestionnaire de paquets. L'installateur officiel (`cli.archgate.dev/install-unix`) accepte une version fixée (`ARCHGATE_VERSION`) mais ne vérifie aucune empreinte. `scripts/release/install-archgate.sh` télécharge donc l'asset de release `https://github.com/archgate/cli/releases/download/v<version>/archgate-linux-x64.tar.gz` de la version `archgate.version` de `config/tool-integrity.properties`, le vérifie contre l'ancre `archgate.<version>.linux-x64.sha256` par `scripts/release/verify-pinned-checksum.sh`, puis seulement extrait le binaire `archgate`. L'ancre a été relevée sur trois sources concordantes : l'empreinte publiée par l'API des releases GitHub, le fichier `archgate-linux-x64.tar.gz.sha256` de la release, et le calcul local sur l'archive téléchargée.
- **[Existant vérifié]** Job `archgate` (`Archgate ADR rules`) de `.github/workflows/ci.yml` : `ubuntu-24.04`, `timeout-minutes: 10`, checkout épinglé par SHA sans jeton persistant, installation vérifiée, puis `archgate check --base HEAD --output github`. Par défaut, `archgate check` compare la branche à sa base et n'exécute que les règles des ADR dont les fichiers ont changé ; `--base HEAD` sur un checkout propre ne laisse aucun fichier modifié, et toutes les règles de tous les fichiers `docs/architecture/adr/*.rules.ts` s'exécutent. Une violation produit une annotation `::error` qui nomme l'ADR, la règle et le fichier, et le code de sortie 1 fait échouer le job.
- **[Existant vérifié]** `scripts/release/test-tool-integrity-anchors.sh` vérifie la forme de l'ancre et de la version, la présence de `install-archgate.sh` et de `archgate check` dans `ci.yml`, puis exécute le script d'installation hors réseau (`ARCHGATE_ARCHIVE`, `NEXUS_TOOL_INTEGRITY`) sur une archive synthétique : installée avec l'empreinte juste, refusée sans binaire extrait avec une empreinte altérée.
- **[Existant vérifié]** Une violation fait sortir `archgate check` en code 1, avec une annotation qui nomme l'ADR, la règle, le fichier et la ligne (par exemple `GEN-0002/core-compiles-with-release-21` sur `pom.xml` quand `maven.compiler.release` ne vaut pas 21). Preuve : matrice de traçabilité, capacité `adr-rule-enforcement`.

### Écarts et limites (adr-rule-enforcement)

- **[Limite]** Le job n'est pas dans la liste des checks obligatoires de `main` (réglage GitHub, [branch-governance.md](branch-governance.md)) : une violation rend la PR rouge sans bloquer techniquement l'intégration tant que le check n'y est pas ajouté.
- **[Limite]** Seul l'asset Linux x64 est ancré : `archgate check` en local reste à la charge du poste de développement, avec la version de son choix.
- **[Limite]** `docs/architecture/adr/README.md` n'est pas un ADR : Archgate le signale (« unparsed-adr ») en avertissement, sans échec.

## OpenSpec ci-workflow-tooling

Spec : [`openspec/specs/ci-workflow-tooling/spec.md`](../../openspec/specs/ci-workflow-tooling/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section relie les exigences d'hygiène des workflows aux contrôles qui les portent. Les contrôles de la section « Hygiène des workflows » ci-dessus restent la description courante ; ici sont ajoutés les emplacements exacts, ce qui est testé et ce qui ne l'est pas.

### Comportement existant vérifié (ci-workflow-tooling)

**[Existant vérifié]** Les contrôles sont des sous-commandes de `scripts/release/workflow_hygiene.py` (`pins`, `forms`, `inputs`, `timeouts`, `runners`, `credentials`, `contexts`, `toolchain`, `paths`, table `CHECKS`, `upstream`, traitée par `main`, puis `java-runtime` et `java-upstream`, traitées par `java_main`). Le script lit les workflows ligne à ligne, sans bibliothèque YAML (docstring du module). Un argument répertoire couvre ses `*.yml`/`*.yaml` et les actions composites `*/action.yml` en dessous (`workflow_files`).

| Exigence | Contrôle | Source (`scripts/release/workflow_hygiene.py`) |
|---|---|---|
| Les inputs ne sont jamais interpolés dans du shell | `inputs` : refuse toute expression `${{ … inputs … }}` (y compris `github.event.inputs`) sur une ligne d'un bloc `run:` ou d'un paramètre `script:`, valeur en ligne, bloc `\|` / `>` ou scalaire continué à la ligne suivante | `EXPRESSION`, `has_input_expression`, `RUN`, `run_blocks`, `check_inputs` |
| Le commentaire de version d'une action concorde avec son SHA | `pins` : SHA de 40 hexadécimaux, commentaire de forme version, un commentaire par SHA, une version majeure par action | `PINNED`, `VERSION_COMMENT`, `external_pins`, `check_pins` |
| Chaque job non réutilisable est borné dans le temps | `timeouts` : tout job avec `runs-on:` et sans `uses:` doit déclarer `timeout-minutes` | `jobs_of`, `check_timeouts` |
| Les benchmarks tournent sur des images de runner épinglées | `runners` : pour une liste fixe de jobs, chaque `runs-on:`, `os:` ou `- os:` littéral doit correspondre à `ubuntu-NN.NN`, `windows-NNNN` ou `macos-N` | `PINNED_RUNNER_JOBS`, `VERSIONED_RUNNER`, `check_runners` |
| Aucun checkout ne conserve le jeton dans la configuration Git | `credentials` : toute étape `uses: actions/checkout@…` porte `persist-credentials: false` sous `with:` (cinq messages : sans bloc `with:`, plusieurs blocs `with:`, sans la clé, clé répétée, avec une autre valeur) | `step_range`, `check_credentials` (`scripts/release/workflow_hygiene.py`) |
| Le contexte GitHub et les sorties d'étape arrivent dans le shell par l'environnement | `contexts` : liste blanche (`github.event_name`, `github.sha`, `github.run_id`, `runner.*`, `matrix.*`, `env.*`, `inputs.*`) appliquée à chaque expression d'un bloc `run:` ou `script:`, une ou plusieurs lignes, après normalisation des blancs, de la casse et de la notation `['nom']` | `SAFE_CONTEXT`, `normalise_expression`, `check_contexts` (`:485-530`) |
| Les gates requis Linux tournent sur un JDK et une image épinglés | `toolchain` : `runs-on` des jobs `linux-reactor` et `build-sbom` de la forme `ubuntu-NN.NN`, `java-version` exacte et égale à celle de `windows-gate` | `TOOLCHAIN_REFERENCE`, `TOOLCHAIN_JOBS`, `LINUX_RUNNER`, `EXACT_JDK`, `check_toolchain` (`:533-611`) |
| Le filtre de chemins d'un gate couvre le wrapper Maven et son ancre ; … ne contient aucun motif mort | `paths` : entrées exigées par workflow et par événement, premier segment littéral de chaque motif présent dans `git ls-files` | `WRAPPER_PATHS`, `REQUIRED_PATHS`, `path_filters`, `tracked_entries`, `check_paths` (`:614-706`) |
| Le contrôle d'hygiène refuse les formes YAML qu'il ne sait pas lire | `forms` (aussi en tête de `pins`, `inputs` et `timeouts`) : formes listées dans la section « Hygiène des workflows » ci-dessus | `QUOTED_KEY`, `ALIAS`, `FLOW`, `jobs_of` (marque `__inline__`), `scalar_form`, `unread_line_form`, `check_forms` |
| Le contrôle d'hygiène refuse une clé espacée avant les deux-points | `forms` : toute clé, élément de séquence compris, suivie d'espaces avant « : », hors des lignes de texte d'un bloc `run:`/`script:` | `SPACED_KEY`, `block_text_lines`, `unread_line_form`, `check_forms` |
| Le contrôle d'hygiène lit les clés de job à l'indentation de leur corps | `timeouts`, `runners` et `forms` lisent les clés d'un job à l'indentation de sa première clé ; `forms` refuse une clé placée entre l'identifiant du job et cette indentation | `jobs_of` (marque `__misaligned__`), `check_forms` |
| Le contrôle d'hygiène couvre les scripts d'actions et les actions composites | `inputs` sur `script:` et sur `.github/actions/*/action.yml` | `RUN`, `workflow_files` |
| Le SHA épinglé correspond au tag amont annoncé | `upstream` : `git ls-remote --tags https://github.com/<owner>/<repo>.git refs/tags/<tag> refs/tags/<tag>^{}` par couple (dépôt, tag) ; le commit du tag est l'entrée `^{}` d'un tag annoté, sinon le tag lui-même | `parse_ls_remote`, `tag_commit`, `compare_upstream`, `check_upstream` |
| Chaque étape Java 21 des workflows utilise la version Java déclarée | `java-runtime` : chaque `java-version` de version majeure 21 égale à `java.setup-java.version`, étape `actions/setup-java` sans valeur littérale refusée, au moins une étape lue | `declared_java`, `java_step_errors`, `check_java_runtime` |
| Un contrôle hebdomadaire signale un Java 21 dépassé | `java-upstream` : les deux clés comparées à la plus haute version 21 de l'API d'Adoptium ; code 2 si la réponse est absente ou illisible | `latest_temurin`, `check_java_upstream` |

**[Existant vérifié]** Où chaque contrôle est lancé, avec ses fixtures négatives (le contrat n'accepte la fixture que si le code de sortie est 1 et que le message de la règle apparaît) :

- `pins` et `forms` sur `.github/workflows` et `.github/actions` : `scripts/release/test-tool-integrity-anchors.sh`, fixtures `pins-comment-mismatch`, `pins-version-two-shas`, `pins-two-majors`, `pins-not-a-version`, `pins-tag-reference`, puis `forms-flow-mapping-job`, `forms-quoted-key`, `forms-run-plain-next-line`, `forms-spaced-run` (`forms` et `inputs`), `forms-spaced-runs-on` (`timeouts`), `forms-misaligned-job-key`, `timeout-missing-indent-4`, `inputs-github-script`, `inputs-composite-action` ;
- `upstream` hors réseau : même script, `upstream --recorded scripts/release/fixtures/workflow-hygiene/upstream/recorded` sur `match.yml` et `annotated.yml` (acceptés) et `sha-changed.yml`, `annotated-tag-object.yml`, `tag-missing.yml` (rejetés, message avec action, SHA, tag et commit du tag) ;
- `credentials`, `contexts`, `toolchain`, `paths` sur `.github/workflows` et `.github/actions` : `scripts/release/test-operational-doc-contracts.sh` (boucle de `:13`), fixtures `credentials-missing.yml`, `credentials-no-with.yml` (et `-uppercase`), `credentials-true.yml`, `credentials-duplicated.yml`, `credentials-two-with.yml`, quatorze fixtures `contexts-*.yml` (une par forme : `github.actor`, champ de `pull_request`, `github.head_ref`, `github.event['…']`, `steps['…']`, `needs.<job>.outputs`, `github.event.head_commit.message`, `github.triggering_actor`, `github . actor`, majuscules, fonction, expression sur plusieurs lignes, `script:` de `github-script`, sortie d'étape), `toolchain-floating-jdk/`, `toolchain-latest-runner/`, `toolchain-divergent-jdk/`, `toolchain-no-java-version/`, `toolchain-job-missing/`, `paths-missing-wrapper/`, `paths-missing-license/`, `paths-missing-anchor/` (les deux workflows de l'installateur) et `paths-dead-pattern/`, chacune rejetée avec fichier, ligne et message ; fixtures positives `valid-defaults-and-env.yml` (checkout avec `persist-credentials: false` et expressions dans `env:`), `toolchain-valid/` et `paths-valid/` acceptées ;
- `forms`, `inputs`, `timeouts`, `runners` sur `.github/workflows` et `.github/actions` : `scripts/release/test-operational-doc-contracts.sh`, fixtures `forms-*` (dont `forms-spaced-run.yml` aussi pour `inputs`, `forms-spaced-runs-on.yml` aussi pour `timeouts`), `inputs-*` (dont `inputs-github-script.yml` et `inputs-composite-action`), `timeout-missing`, `timeout-missing-indent-4` et `runners/scale-benchmark`, avec fichier et ligne dans le message attendu pour les fixtures `forms-*`, `timeout-missing-indent-4` (avec le job), `inputs-format-braces`, `inputs-nested-action`, `inputs-github-script` et `inputs-composite-action` ; la fixture positive `valid-defaults-and-env.yml` (dont une ligne `label : valeur` dans un bloc `run: |`) doit passer `pins`, `forms`, `inputs` et `timeouts` ;
- `java-runtime` sur `.github/workflows` et `.github/actions` : fin de `scripts/release/test-operational-doc-contracts.sh`, fixtures de `java-runtime/` : `floating.yml`, `partial.yml`, `expression.yml`, `version-file.yml`, `setup-java-case.yml`, `only-java-24.yml`, puis les arbres `other-tag/`, `one-dockerfile/` et `other-digest/` ; `valid-with-java-24.yml` avec l'arbre `valid/` est accepté ;
- `java-upstream` hors réseau : `scripts/release/test-tool-integrity-anchors.sh`, réponses enregistrées de `java-runtime/upstream/` (à jour, dépassée, illisible, vide) et proxy local fermé (aucune réponse) ; le même script vérifie la condition du job et `verify-image-java.sh` avec un `docker` factice ;
- `upstream` et `java-upstream` avec réseau : `.github/workflows/action-pin-upstream.yml` ;
- en CI : étapes du job `Linux reactor Maven build` de `ci.yml` qui lancent les deux scripts de contrat ; en local : `bash .claude/scripts/contracts.sh` ou directement `python scripts/release/workflow_hygiene.py <contrôle> .github/workflows .github/actions`.

**[Existant vérifié]** État des workflows pour les scénarios :

- profil de benchmark : `REQUESTED: ${{ inputs.profile }}` en `env:` dans `scale-benchmark.yml:127`, `lucene-lifecycle-benchmark.yml:98`, `scanner-corpus-benchmark.yml:77`, puis refus si la valeur n'est ni `ci` ni `full` (`scale-benchmark.yml:132-135`, `lucene-lifecycle-benchmark.yml:103-106`, `scanner-corpus-benchmark.yml:82-85`) avant l'écriture de `value=` dans `GITHUB_OUTPUT` (`scale-benchmark.yml:136`, `lucene-lifecycle-benchmark.yml:107`, `scanner-corpus-benchmark.yml:86`) ; tous sous `.github/workflows/` ;
- épinglage : `actions/checkout` n'a qu'une version (`# v7.0.1`) dans `.github/workflows/` ; les deux workflows réutilisables OSV partagent dans `osv-scanner.yml` le même SHA de commit, pas celui de l'objet tag. La commande `upstream` le vérifie pour chaque action externe ;
- bornes de durée des quatre gates : `windows-gate` et `linux-reactor` à 45 minutes (`.github/workflows/ci.yml:24`, `:88`), `analyze` à 30 (`.github/workflows/codeql.yml:28`), `validate-release` à 10 (`.github/workflows/release.yml:19`) ; les jobs `uses:` de `release.yml` (par exemple `nexus-ci`, `.github/workflows/release.yml:50-53`) n'en déclarent pas et passent le contrôle (`check_timeouts`, test `"uses" in keys`) ;
- images de runner : `scale-benchmark.yml:38` (`ubuntu-24.04`), `lucene-lifecycle-benchmark.yml:66` et `:69`, `git-context-cache-qualification.yml:60` et `:63` (`ubuntu-24.04`, `windows-2025`).

### Vues (ci-workflow-tooling)

#### Vue organigramme — Quel script lance quel contrôle d'hygiène, en CI et en local ? (existant)

```mermaid
flowchart LR
    WF[".github/workflows/*.yml<br>.github/actions/*/action.yml"]
    FX["scripts/release/fixtures/workflow-hygiene/"]

    subgraph HY["scripts/release/workflow_hygiene.py"]
        P["pins"]
        F["forms"]
        I["inputs"]
        T["timeouts"]
        R["runners"]
        CR["credentials"]
        CX["contexts"]
        TC["toolchain"]
        PA["paths"]
        JR["java-runtime"]
        U["upstream"]
        JU["java-upstream"]
    end

    A["test-tool-integrity-anchors.sh"]
    O["test-operational-doc-contracts.sh"]
    UP["action-pin-upstream.yml, réseau"]
    CIJ["ci.yml › linux-reactor, Linux reactor Maven build"]
    LOC["bash .claude/scripts/contracts.sh, local"]

    CIJ --> A
    CIJ --> O
    LOC --> A
    LOC --> O

    A --> P
    A --> F
    A -->|"sorties ls-remote enregistrées"| U
    O --> F
    O --> I
    O --> T
    O --> R
    O --> CR
    O --> CX
    O --> TC
    O --> PA
    O --> JR
    A -->|"réponses Adoptium enregistrées"| JU
    UP -->|"git ls-remote"| U
    UP -->|"API Adoptium, hors PR"| JU
    I -.->|"lance d'abord"| F
    T -.->|"lance d'abord"| F

    WF -->|"lu par chaque contrôle"| HY
    FX -->|"chaque règle doit rejeter sa fixture, code de sortie 1 + message de la règle"| HY
    HY -->|"code 1 et message nommant fichier:ligne, ou fichier et job"| A
    HY -->|"idem"| O
```

Le schéma répond à « où est vérifiée chaque règle » : `pins`, `forms` et `upstream` hors réseau vivent dans le script des ancres d'intégrité, `forms`, `inputs`, `timeouts`, `runners`, `credentials`, `contexts`, `toolchain`, `paths` et `java-runtime` dans celui des contrats opérationnels, `upstream` et `java-upstream` avec réseau dans un workflow à part.

Exigences : `ci-workflow-tooling › Les inputs ne sont jamais interpolés dans du shell`, `ci-workflow-tooling › Le commentaire de version d'une action concorde avec son SHA`, `ci-workflow-tooling › Chaque job non réutilisable est borné dans le temps`, `ci-workflow-tooling › Les benchmarks tournent sur des images de runner épinglées`, `ci-workflow-tooling › Le contrôle d'hygiène refuse les formes YAML qu'il ne sait pas lire`, `ci-workflow-tooling › Le contrôle d'hygiène couvre les scripts d'actions et les actions composites`.

#### Vue organigramme — Quelle décision `check_forms` prend-il pour une ligne ?

```mermaid
flowchart TD
    L["ligne du fichier"] --> C{"commentaire ?"}
    C -- oui --> OK["acceptée"]
    C -- non --> B{"texte d'un bloc run: ou script: ?"}
    B -- oui --> OK
    B -- non --> S{"clé suivie d'espaces avant « : » ?"}
    S -- oui --> E1["échec : key followed by a space before ':'"]
    S -- non --> J{"sous jobs:, entre l'indentation du job et celle de sa première clé ?"}
    J -- oui --> E2["échec : job key indented differently from the first key of job"]
    J -- non --> Q{"clé citée, ancre ou alias, collection en flow, run: scalaire continué ?"}
    Q -- oui --> E3["échec : forme non prise en charge"]
    Q -- non --> OK
```

Le schéma répond à « une ligne YAML valide peut-elle échapper aux contrôles » : toute forme que les autres contrôles ne lisent pas mène à un échec. Le texte d'un bloc `run:`/`script:` n'est pas lu par `forms` ; la ligne de la clé `run:` elle-même passe par `scalar_form` (branche `E3`). La branche `E2` est vérifiée par `check_forms` sur la marque `__misaligned__` de `jobs_of`, les autres par `unread_line_form`.

Exigences : `ci-workflow-tooling › Le contrôle d'hygiène refuse une clé espacée avant les deux-points`, `ci-workflow-tooling › Le contrôle d'hygiène lit les clés de job à l'indentation de leur corps`, `ci-workflow-tooling › Le contrôle d'hygiène refuse les formes YAML qu'il ne sait pas lire`.

#### Vue séquence — Comment un SHA épinglé est-il comparé à son tag amont ?

```mermaid
sequenceDiagram
    participant W as action-pin-upstream.yml
    participant H as workflow_hygiene.py upstream
    participant G as github.com (git ls-remote)
    W->>H: .github/workflows et .github/actions
    loop chaque uses: owner/repo@sha # vX.Y.Z
        H->>G: ls-remote --tags owner/repo refs/tags/vX.Y.Z refs/tags/vX.Y.Z^{}
        alt tag absent
            G-->>H: aucune ligne
            H-->>W: échec : tag introuvable
        else commit du tag (entrée ^{} si annoté) différent du SHA
            G-->>H: sha du tag
            H-->>W: échec : action, SHA, tag, commit du tag
        else concordance
            G-->>H: sha identique
        end
    end
    H-->>W: code 0 si aucune divergence
```

Un même couple (dépôt, tag) n'est interrogé qu'une fois. Un échec de `git ls-remote` (réseau, dépôt introuvable) est signalé une fois pour ce couple et fait échouer le job. Exigence : `ci-workflow-tooling › Le SHA épinglé correspond au tag amont annoncé`.

### Écarts et limites (ci-workflow-tooling)

- **[Écart]** Périmètre « qualification de performance ». L'exigence cible les jobs de benchmark et de qualification de performance. Le job `real-ollama` de `semantic-search-qualification.yml` est une qualification dont les budgets (45 et 180 minutes) dépendent du débit CPU du runner (voir `semantic-search.md`, « Budget de temps de la qualification réelle »), mais il tourne sur `ubuntu-latest` (`.github/workflows/semantic-search-qualification.yml:60`) et n'est pas dans la liste du contrôle, qui ne contient que `semantic-diagnostics` pour ce workflow (`scripts/release/workflow_hygiene.py`, `PINNED_RUNNER_JOBS`). Le texte de la section « Hygiène des workflows » ci-dessus (images de runner) dit explicitement que les autres jobs restent sur `-latest`. Le périmètre de la spec n'est pas défini par une liste.
- **[Écart]** Forme du commentaire de version. L'exigence écrit `# vX.Y.Z` ; le contrôle accepte `vN`, `vN.N` et `vN.N.N` (`scripts/release/workflow_hygiene.py`, `VERSION_COMMENT`).
- **Limite** Le contrôle `runners` est un dictionnaire fixe de workflows et de jobs (`scripts/release/workflow_hygiene.py`, `PINNED_RUNNER_JOBS`) : un nouveau job de benchmark sur `-latest` n'est pas vu tant qu'il n'y est pas ajouté. Il accepte aussi toute image `ubuntu-NN.NN`, `windows-NNNN` ou `macos-N` (`VERSIONED_RUNNER`), pas seulement `ubuntu-24.04` et `windows-2025`.
- **Limite** Une valeur de `runs-on` suivie d'un commentaire est rejetée par `runners`. Le contrôle `forms` reste une liste de formes connues : une forme YAML absente de cette liste (clé complexe `? …`, identifiant de job cité `"b":`, tag `!!str`, document multiple) n'est pas refusée ; un identifiant de job cité n'est pas lu par `jobs_of`, et ses clés sont rattachées au job précédent.
- **Limite** Seul le texte des blocs `run:` et `script:` est exclu du refus des clés espacées : une ligne `Note : texte` dans un autre bloc `|`/`>` (`body: |`, `description: |`, variable `env:` en bloc) fait échouer `forms`. Le refus reste fail-closed ; un tel texte s'écrit sans espace avant « : » ou passe par une variable.
- **Limite** Le paramètre `script:` est reconnu quel que soit son parent, pas seulement sous `with:`.
- **Limite** Les boucles de fixtures de `pins` et `runners`, et la fixture `timeout-missing`, vérifient le code de sortie 1 et un fragment du message ; elles n'assertent ni le nom du fichier ou de la ligne, ni le nom du job. Le message produit les contient. La fixture `timeout-missing-indent-4` asserte le fichier, la ligne et le job dans `test-operational-doc-contracts.sh`.
- **Limite** Le workflow `action-pin-upstream.yml` dépend du réseau et n'est pas un check obligatoire : un SHA divergent sur une PR qui ne touche pas `.github/` n'est vu qu'au run hebdomadaire.
- **Limite** Le contrôle `inputs` ne regarde que `inputs` ; tous les autres contextes sont refusés par la liste blanche de `contexts`, y compris `github.head_ref`, `github.ref_name`, `needs.<job>.outputs` et `github.event.*`. La liste blanche juge l'expression entière : une expression qui combine un contexte admis et un opérateur ou une fonction (`github.event_name == 'push'`) est refusée dans un bloc `run:`, il faut la mettre dans `env:`. Dans `git-context-cache-qualification.yml`, `BENCHMARK_PROFILE` (`:68`) est transmis entre guillemets (`:106`) mais n'est pas validé par une étape shell ; seul le rapport l'est après coup (`:139`, `:184`).
- **Limite** Aucun test n'envoie une valeur hostile à un workflow : le scénario « Valeur hostile » repose sur l'absence d'interpolation (contrôle `inputs`) et sur la lecture de l'étape de validation, pas sur un run.

### Propositions et questions ouvertes (ci-workflow-tooling)

- **[Question]** Le job `real-ollama` (`semantic-search-qualification.yml`) est-il une « qualification de performance » au sens de l'exigence sur les images de runner ? Si oui, il faut l'ajouter à `PINNED_RUNNER_JOBS` ; si non, la spec devrait nommer le périmètre.
- **[Proposition]** Resserrer `VERSION_COMMENT` à `vX.Y.Z` (trois composantes) ou reformuler l'exigence en `vN[.N[.N]]`.
- **[Proposition]** Faire asserter par les boucles de fixtures de `pins` et `runners`, et par la fixture `timeout-missing`, le nom du fichier et, pour `timeouts` et `runners`, celui du job, afin de couvrir « en nommant le fichier et la ligne » et « en nommant le workflow et le job ».
- **[Proposition]** Remplacer le dictionnaire `PINNED_RUNNER_JOBS` par une détection (par exemple une marque dans le job) pour qu'un nouveau benchmark ne puisse pas y échapper.
- **[Décision]** Une valeur dérivée d'un input (`steps.<id>.outputs.value`) dans un bloc `run:` est refusée par `contexts` ; les bancs la lisent par `BENCHMARK_PROFILE`.

## OpenSpec performance-benchmark-thresholds

Spec : [`openspec/specs/performance-benchmark-thresholds/spec.md`](../../openspec/specs/performance-benchmark-thresholds/spec.md) (synchronisée depuis le changement `audit-1116-s1-ci-et-mesures`) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section porte l'existant vérifié et les seuils des bancs de performance secondaires. Le benchmark d'échelle (`scale-benchmark.yml`) relève de `scale-benchmark-gate` et de `scripts/verify-scale-budgets.py`.

### Comportement existant vérifié (performance-benchmark-thresholds)

- **[Existant vérifié]** Les cinq bancs sont vérifiés par `scripts/verify-benchmark-thresholds.py <banc> <rapport>` (code 0 dans le seuil, 1 hors seuil, rapport absent ou champ manquant, 2 banc ou usage inconnu), testé par `scripts/tests/test_benchmark_thresholds.py` (`python3 -m unittest discover -s scripts/tests -p 'test_benchmark_thresholds.py'`), qui les workflows dédiés lancent avant le banc et que le contrat `scripts/release/test-operational-doc-contracts.sh` (fin du script, donc `bash .claude/scripts/contracts.sh` et NEXUS CI sur toute PR) lance aussi.
- **[Existant vérifié]** Lanceurs : `redaction-throughput-benchmark.yml` (étape « Verify redaction throughput thresholds »), `indexing-heap-benchmark.yml` (« Verify indexing heap thresholds »), `lucene-lifecycle-benchmark.yml` (fin des étapes de vérification Linux `:193` et Windows `:248`), `git-context-cache-qualification.yml` (`:175` et `:230`), `scanner-corpus-benchmark.yml` (`:121`). Chaque rapport est conservé en artefact (`if: always()`).
- **[Existant vérifié]** Seuils, tous des constantes en tête du script ; les mesures qui les fondent sont dans [le relevé du 2026-12-17](../project/history/performance-benchmark-thresholds-measures-2026-12-17.md) et, pour les formats hors Java et le coût de deux tailles, dans [celui du 2026-12-29](../project/history/bancs-code-neuf-mesures-2026-12-29.md) :

| Banc | Mesure retenue | Seuil | Marge |
|---|---|---|---|
| Redaction | débit de `redact` par corpus (`chars / redactMs`) | au moins 1,0 Mio/s (`ordinaryCode1MiB`, `indexingHeapSyntheticCorpus`, `yaml`, `json`, `markdown`), au moins 0,74 Mio/s (`script`) | pire relevé local du code Java : 1,69 Mio/s le 2026-12-17, 1,55 Mio/s le 2026-12-29 ; runner du 2026-12-17 : 4,85 et 7,33 Mio/s ; YAML, JSON et Markdown : pire relevé 1,74, 2,15 et 2,00 Mio/s ; scripts : pire relevé 1,25 Mio/s, divisé par 1,69 pour donner le plancher |
| Redaction | `tokenPassesShareOfRedact` par corpus | au moins 0,60 | mesure la présence du pré-filtre, pas un débit : sépare 0,82 à 1,17 mesurés (0,66 au plus bas le 2026-12-29) de 0,43 à 0,49 sans pré-filtre |
| Redaction par format | valeurs factices masquées, par format (YAML, JSON, Markdown, scripts) | autant que de valeurs semées | égalité, sans marge |
| Redaction hostile | durée de chaque motif hostile (18) à la taille double | moins de 3 fois la taille simple, plus 200 ms | une lecture quadratique la quadruple ; meilleure de trois exécutions |
| Heap | `peakLiveHeapBytes` | au plus 48 Mio (`ci`), 256 Mio (`full`) | 2,4 fois le relevé local du profil `ci` (20,2 Mio), 2,7 fois le run du runner (17,7 Mio) ; au moins une sonde de heap vivant (`liveProbes`) exigée |
| Lucene | `p95ImprovementRatio` de la recherche, par domaine | au moins 0,50 | minimum observé 0,78 |
| Git | `latency.warmP95ImprovementRatio` | au moins 0,20 | minimum observé 0,34 |
| Scanner | `scanMs` | au plus 5 000 ms (`ci`), 30 000 ms (`full`) | pire scan `ci` relevé 452 ms ; le corpus mixte a le même nombre de fichiers et le même budget |
| Scanner mixte | fichiers retenus, par type (YAML, JSON, Markdown, scripts) | autant que de fichiers générés | égalité, sans marge |

- **[Existant vérifié]** Le contrat `scripts/release/test-operational-doc-contracts.sh` (dernier bloc, « Performance benchmark thresholds ») exige que chaque seuil du tableau ci-dessus (redaction, heap, Lucene, Git, scanner) soit celui que `scripts/verify-benchmark-thresholds.py` applique, que chaque workflow appelle le script pour son banc, que `docs/developer/indexing-corpus-limits.md` énonce le budget du scanner, cite un relevé daté existant, et rejette une copie dont un seuil diverge. Il compare les planchers de débit corpus par corpus, le nombre de motifs hostiles, leur facteur et leur tolérance, et rapproche de `scripts/verify-scale-budgets.py` les limites des compteurs de [scale-regression-benchmark.md](scale-regression-benchmark.md#travail-du-graphe-et-segments-de-fichiers-longs), dont chaque plafond vaut 1,20 fois le relevé affiché. Le contrat `scripts/release/test-final-audit-contracts.sh:233-251` exige que les deux bancs soient nommés dans un `-Dtest=` de leur workflow et documentés dans le tableau « Tests de mesure opt-in ».

### Vues (performance-benchmark-thresholds)

#### Vue organigramme — Comment un rapport de banc secondaire fait-il échouer son job ? (existant)

```mermaid
flowchart TD
    T["Déclencheur : PR sur le code mesuré, schedule, workflow_dispatch ou release"] --> M["./mvnw -pl core test -Dtest=&lt;banc&gt; -Dnexus.scale.benchmark.enabled=true"]
    M --> R{"rapport JSON présent et complet ?"}
    R -- non --> F1["échec : rapport ou champ manquant"]
    R -- oui --> V["verify-benchmark-thresholds.py &lt;banc&gt; &lt;rapport&gt;"]
    V --> S{"mesure retenue dans le seuil versionné ?"}
    S -- non --> F2["échec : corpus, mesure et seuil affichés"]
    S -- oui --> OK["succès : mesure et seuil affichés"]
    F1 --> A["rapport attaché au run (if: always())"]
    F2 --> A
    OK --> A
```

L'étape d'upload s'exécute même en échec pour garder la mesure qui a fait rougir le job. Le test JUnit ne porte pas le seuil : il mesure et écrit le rapport, ce qui permet de le relancer à la main sans échec. Exigences : `performance-benchmark-thresholds › Le banc de débit de redaction échoue sous son seuil`, `› Le pic de heap de l'indexation est mesuré par un job planifié et seuillé`, `› Les bancs Lucene et Git échouent sous un plancher de gain`, `› Le budget du banc du scanner suit un relevé retenu`, `› Les bancs du scanner et de la redaction couvrent les fichiers hors Java`, `› Le banc de redaction compare le coût de deux tailles`.

#### Vue de composants (organigramme à sous-graphes) — Qui mesure, qui juge et qui lance ? (existant)

```mermaid
flowchart LR
    subgraph production["Code mesuré (core/src/main)"]
        requetes["SqliteGraphQueries"]
        semantique["SemanticIndexingService"]
        scanner["ProjectScanner"]
        masque["SensitiveContentRedactor"]
        indexation["ProjectIndexingService"]
    end
    subgraph bancs["Bancs (core/src/test)"]
        graphe["StructuralGraphWorkBenchmarkTest"]
        segments["SemanticSegmentScaleBenchmarkTest"]
        scan["ProjectScannerCorpusBudgetBenchmarkTest"]
        debit["RedactionThroughputBenchmarkTest"]
        tas["IndexingHeapPeakBenchmarkTest"]
    end
    subgraph juges["Scripts de seuils"]
        echelle["verify-scale-budgets.py"]
        seuils["verify-benchmark-thresholds.py"]
    end
    subgraph ci["Workflows"]
        wscale["scale-benchmark.yml"]
        wscan["scanner-corpus-benchmark.yml"]
        wtas["indexing-heap-benchmark.yml"]
        wdebit["redaction-throughput-benchmark.yml"]
        release["release.yml"]
    end
    graphe --> requetes
    segments --> semantique
    scan --> scanner
    debit --> masque
    tas --> indexation
    graphe & segments -->|rapport JSON| echelle
    scan & debit & tas -->|rapport JSON| seuils
    wscale --> echelle
    wscan & wtas & wdebit --> seuils
    release -->|workflow_call| wscale & wscan & wtas & wdebit
```

#### Vue de séquence — Comment un banc bloque-t-il une release ? (existant)

```mermaid
sequenceDiagram
    actor M as Mainteneur
    participant R as release.yml
    participant H as indexing-heap-benchmark.yml
    participant D as redaction-throughput-benchmark.yml
    participant V as verify-benchmark-thresholds.py
    participant P as job publish
    M->>R: tag de version sur un commit de main
    R->>R: validate-release
    par en parallèle des autres contrôles
        R->>H: workflow_call, contents read
        H->>V: rapport de mémoire, profil ci
    and
        R->>D: workflow_call, contents read
        D->>V: rapport de débit
    end
    alt une mesure hors seuil ou un rapport absent
        V-->>R: code 1
        R-->>M: publish non démarré, rapport en artefact
    else mesures dans les seuils
        V-->>R: code 0
        R->>P: needs satisfaits
        P-->>M: release publiée
    end
```

La release appelle le banc de mémoire en profil `ci`, dont le seuil repose sur un relevé de runner. Le contrat `scripts/release/test-final-audit-contracts.sh` (bloc « Bancs de mémoire et de débit exigés par la release ») exige les deux appels, leurs `needs`, leurs permissions et les chemins de PR ; il refuse une condition sur `publish`, sur les deux jobs appelants et sur les étapes de banc et de vérification, ainsi que `continue-on-error`. Il se vérifie sur des copies modifiées. Exigence : `release-pipeline › La publication exige les bancs de mémoire et de débit de redaction`.

### Écarts et limites (performance-benchmark-thresholds)

- **[Limite]** Les seuils de redaction et de heap sont posés depuis des relevés locaux (Windows 10, poste chargé) et, pour le heap, le relevé du 2026-11-07 ; aucun run `ubuntu-24.04` avec le JDK déclaré ne les a encore confirmés. Le premier run de chaque workflow les confirme ou les corrige par PR.
- **[Limite]** `tokenPassesShareOfRedact` mesure la présence du pré-filtre (rapport interne à un run), pas un débit : il ne détecte pas une régression de `redact` hors des neuf passes de jetons, que seul le plancher de 1,0 Mio/s attrape, avec la marge indiquée ci-dessus.
- **[Limite]** Un rapport de heap sans sonde de heap vivant (`liveProbes` à 0, `peakLiveHeapBytes` à 0 : rebuild trop court pour la sonde périodique) échoue au lieu de passer.
- **[Limite]** Le gain Lucene mesure le prototype de readers persistants face au cycle de vie operation-scoped, pas directement le cache de readers de production : le plancher garde le harnais de qualification.
- **[Limite]** Le budget `full` du scanner (30 000 ms) et le seuil `full` du heap n'ont pas de relevé sur le runner.
- **[Limite]** Les corpus par format et le corpus mixte du scanner sont relevés sur un poste chargé, sous Windows et dans un conteneur Linux ([relevé du 2026-12-29](../project/history/bancs-code-neuf-mesures-2026-12-29.md)) ; aucun run `ubuntu-24.04` ne les a encore mesurés.
- **[Limite]** La comparaison de deux tailles tolère 200 ms : un motif au coût quadratique passe tant que sa taille simple prend moins de 200 ms, car quatre fois cette durée reste sous trois fois elle plus 200 ms. Plus le runner est rapide, plus un tel motif échappe au contrôle. Le délai préemptif de `ConfigurationSecretRedactionTest` ne le voit pas non plus.
- **[Limite]** L'appel des deux bancs par `release.yml` ne se constate qu'au prochain tag de version.
- **[Limite]** Aucun de ces jobs n'est un check requis de `main`.

## OpenSpec license-compliance

Spec : [`openspec/specs/license-compliance/spec.md`](../../openspec/specs/license-compliance/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section porte la conception et l'existant vérifié du contrôle des licences des dépendances livrées. La description courante (liste blanche, multi-licences) reste celle de la section « Outillage Maven épinglé et licences » ci-dessus.

### Conception (license-compliance)

- **Liste blanche.** L'exécution `aggregate-third-party-notices` de `license-maven-plugin` reçoit `includedLicenses` (`pom.xml:402-412`) et `failOnBlacklist=true` (`pom.xml:401`). La liste regroupe les licences permissives et faiblement réciproques compatibles avec la licence propriétaire du produit, établies à partir des notices du build. Toute nouvelle licence exige une modification revue du pom.
- **Libellés normalisés.** `licenseMerges` (`pom.xml:414-426`) regroupe les variantes d'une même licence sous un libellé unique, placé en premier de chaque entrée ; chaque entrée de la liste blanche est le libellé normalisé d'un `licenseMerge`.
- **Licence manquante.** `failOnMissing=true` (`pom.xml:397`) refuse une dépendance sans licence déclarée.

### Comportement existant vérifié (license-compliance)

**[Existant vérifié]** Le contrat `scripts/release/test-final-audit-contracts.sh:403-470` (bloc « Sprint 9 : maven-build ») exige `failOnBlacklist=true`, une liste `includedLicenses` non vide, des `licenseMerges`, et que chaque licence de la liste soit le libellé normalisé d'un merge. `scripts/release/test-final-audit-contracts.sh:475-476` exige que `ci-and-supply-chain.md` documente `failOnBlacklist=true`.

**[Existant vérifié]** `./mvnw -B -ntp clean install` passe avec la liste blanche ; `target/licenses/THIRD_PARTY_NOTICES.txt` ne diffère de l'état antérieur que par la normalisation des libellés et par `jna` 5.19.1 au lieu de 5.8.0.

### Écarts et limites (license-compliance)

- Aucun test ne fait échouer le build sur une licence hors liste ou sur une dépendance sans licence : les contrats lisent la configuration du pom, pas le comportement du plugin.
- Aucun contrat ne vérifie `failOnMissing` ; sa présence est lue dans `pom.xml:397`.

## OpenSpec powershell-script-tooling

Spec : [`openspec/specs/powershell-script-tooling/spec.md`](../../openspec/specs/powershell-script-tooling/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

### Comportement existant vérifié (powershell-script-tooling)

**[Existant vérifié]** Module partagé `scripts/lib/NexusScript.psm1` : `Invoke-Maven` (`scripts/lib/NexusScript.psm1:73`), `Resolve-AbsolutePath` (`:105`), `Invoke-NexusJson` (`:117`), puis cinq fonctions ajoutées par le sprint 7 (section « Mode strict et fonctions partagées » ci-dessous) et deux qui lisent la version de Java, `Get-JavaRuntimeVersion` (`:319`) et `Assert-NexusBundledJava` (`:345`), toutes exportées (`:370`). Les scripts actifs qui appellent Maven ou ces fonctions l'importent par `Import-Module (Join-Path $PSScriptRoot "lib/NexusScript.psm1") -Force` : `compare-jdt.ps1`, `compare-scip.ps1`, `measure-iteration-16-baseline.ps1`, `measure-iteration-16-portfolio.ps1`, `measure-iteration-16-small-delta.ps1`, `measure-iteration-17-real-semantic-diagnostic.ps1`, `measure-iteration-17-real-semantic.ps1`, `measure-iteration-17-semantic.ps1`, `measure-scale-regression.ps1`, `self-smoke.ps1`, `validate-minos-integration.ps1`, `validate-phase-6.ps1` (tous sous `scripts/`) et `scripts/release/build-windows-distribution.ps1`.

**[Existant vérifié]** Contrat local, dans `scripts/release/test-operational-doc-contracts.sh` : motif des fonctions partagées (`SHARED_SCRIPT_FUNCTION`), motifs d'appel de Maven (`DIRECT_MAVEN_CALL`), liste d'exceptions explicite (`MAVEN_CALL_EXCEPTIONS`, couples script et ligne exacte, vide au HEAD ; une exception qui ne correspond plus à aucune ligne fait échouer le contrat), détection par ligne (`powershell_maven_violations`), parcours de tous les `*.ps1` et `*.psm1` de `scripts/` hors `scripts/lib/` et `scripts/archive/` (`active_powershell_scripts`), auto-test sur vingt-neuf fixtures qui doivent être détectées et cinq qui ne doivent pas l'être, présence de l'export et du message « exige le Maven Wrapper verifie » dans le module, appel de `Test-NexusScript.ps1` par `ci.yml`.

**[Existant vérifié]** Motifs de `DIRECT_MAVEN_CALL`, appliqués à toute ligne qui n'est pas un commentaire :

| Forme refusée | Exemple de fixture détectée |
|---|---|
| appel `&` d'un nom ou chemin Maven (`mvn`, `mvn.cmd`, `mvnw`, `mvnw.cmd`), cité ou non | `& mvn @arguments`, `& '.\mvnw.cmd' @mavenArgs` |
| commande Maven en début de ligne | `mvn clean install` |
| nom ou chemin Maven en position de commande après `=`, `;`, `{`, `(` ou `\|`, ou après un `.` de dot-sourcing seul entre blancs | `$output = mvn clean install 2>&1`, `Push-Location $root; mvn clean install`, `if ($full) { mvn clean install }`, `Write-Output $(mvn -v)`, `Get-Content x \| mvn -f -`, `. mvn clean install` |
| `Get-Command mvn`, `Start-Process … mvn`, `Join-Path … mvnw.cmd` (cité ou non) | `$m = Get-Command mvn -ErrorAction SilentlyContinue`, `$m = Join-Path $root mvnw.cmd` |
| chaîne littérale réduite à un nom ou chemin Maven affectée à une variable | `$m = "mvn"; & $m clean install`, `$wrapper = '.\mvnw.cmd'`, `$m = "${root}/mvnw"`, `${m} = 'mvn'` |
| `cmd /c` ou `/k`, `cmd.exe /c` ou `$env:ComSpec /c`, options intercalées comprises, suivi d'un nom Maven | `cmd /c mvn clean install`, `cmd /d /c mvn verify`, `& $env:ComSpec /c mvn verify`, `cmd /k mvn clean install` |
| `pwsh` ou `powershell` avec `-c` ou `-Command`, suivi d'un nom Maven | `pwsh -Command "mvn clean install"`, `powershell.exe -NoProfile -c 'mvnw.cmd -B verify'` |
| `Invoke-Expression` ou `iex` d'une chaîne qui nomme Maven | `Invoke-Expression "mvn clean install"`, `iex "$PSScriptRoot\..\mvnw.cmd test"` |

Ne sont pas signalés : `Invoke-Maven`, une ligne de commentaire, un message qui cite le wrapper dans une phrase (`Write-Error "Lancez d'abord : .\mvnw.cmd clean package"`, y compris affecté à une variable), un nom passé en paramètre nommé (`-BaseName 'mvnw'` dans `scripts/tests/Test-NexusScript.ps1`). Une violation dans un script actif fait échouer le contrat avec `<script>:<ligne>: calls Maven directly instead of Invoke-Maven`.

**[Limite]** Le contrat reste un filtre de motifs, pas une analyse de PowerShell : une affectation à une propriété (`$psi.FileName = 'mvn'`), une concaténation (`'mv' + 'n'`), `Set-Alias`, `Set-Variable -Value 'mvn'`, un tableau (`@('mvn')`), `[scriptblock]::Create(…)`, `[Diagnostics.Process]::Start(…)` ou `pwsh -EncodedCommand …` ne sont pas détectés, pas plus qu'un nom Maven sans argument collé à `)`, `}` ou `;` (`$(mvn)`, `{mvn}`) ni un nom Maven après un mot-clé (`return mvn …`). Un message qui cite à la fois `cmd /c` et `mvn`, ou qui place un nom Maven suivi d'un blanc après `;`, `=`, `(`, `{` ou `|` (`Write-Host "Étape (mvnw.cmd -B verify)"`), est signalé et passe par `MAVEN_CALL_EXCEPTIONS`.

**[Existant vérifié]** Comportement de `Invoke-Maven` : le wrapper est `mvnw.cmd` sous Windows et `mvnw` ailleurs (`scripts/lib/NexusScript.psm1:13-20`) ; le wrapper est testé par `--version` (`:33`) ; en cas d'échec, `CI` ou `GITHUB_ACTIONS` non vide (`:9-11`) lève une exception sans repli (`:54-56`) ; hors CI un avertissement « Repli local » précède la recherche de `mvn.cmd` puis `mvn` (`:57-68`) ; la sélection est mémorisée par racine (`:90-92`) ; un code Maven non nul lève une exception dont `Data['ExitCode']` porte le code (`:95-102`).

**[Existant vérifié]** Tests de `scripts/tests/Test-NexusScript.ps1`, sur des wrappers factices (aucun Maven réel) : wrapper présent, wrapper en échec avec `CI` défini et un `mvn` factice dans le `PATH`, code retour 3 propagé, repli averti hors CI, `Resolve-AbsolutePath`. Ils tournent dans `Windows gate` sous PowerShell 7 puis Windows PowerShell 5.1 (`.github/workflows/ci.yml:50-56`) ; la version PowerShell 7 a été exécutée en local à cette rédaction (tous PASS).

**[Existant vérifié]** Scripts d'itération : `validate-iteration-9`, `10`, `11`, `12`, `13`, `14`, `16` et `17` sont sous `scripts/archive/` ; aucun `validate-iteration-15.ps1` n'existe, et le contrat l'ignore. `scripts/archive/README.md` les déclare non maintenus. La phrase « Les seuls points d'entrée de validation sont `scripts/validate-phase-6.ps1` … » de cette page est épinglée par `scripts/release/operational_doc_contracts.py`.

**[Existant vérifié]** La version de développement des premières itérations, tenue par la constante `STALE_DEV_VERSION` de `scripts/release/test-operational-doc-contracts.sh`, n'apparaît dans aucun script actif : le contrat la cherche dans les `*.ps1` et `*.psm1` de `scripts/` hors `scripts/archive/`, module `scripts/lib/NexusScript.psm1` compris, et échoue en nommant le script. Elle reste dans `scripts/archive/validate-iteration-12.ps1:10` et `scripts/archive/validate-iteration-13.ps1:10-11`, non maintenus.

### Vues (powershell-script-tooling)

#### Vue organigramme — Quel Maven Invoke-Maven sélectionne-t-il, et quand échoue-t-il ? (existant)

```mermaid
flowchart TD
    START["Invoke-Maven -Arguments"] --> MEMO{"Maven déjà sélectionné, pour cette racine ?"}
    MEMO -- oui --> RUN
    MEMO -- non --> PRESENT{"mvnw.cmd ou mvnw présent ?"}
    PRESENT -- oui --> PROBE["wrapper --version"]
    PROBE --> CODE{"code de sortie 0 ?"}
    CODE -- oui --> USEW["sélection = le wrapper"]
    CODE -- non --> CI
    PRESENT -- non --> CI
    CI{"CI ou GITHUB_ACTIONS non vide ?"}
    CI -- oui --> ERRCI["exception: exige le Maven Wrapper verifie,, aucun repli sur le Maven du runner"]
    CI -- non --> WARN["avertissement: Repli local"]
    WARN --> FALLBACK{"mvn.cmd ou mvn installé, et --version à 0 ?"}
    FALLBACK -- oui --> USEF["sélection = Maven installé"]
    FALLBACK -- non --> ERRNO["exception: wrapper et Maven système indisponibles"]
    USEW --> RUN
    USEF --> RUN
    RUN["exécute Maven avec les arguments"] --> RC{"code de sortie Maven = 0 ?"}
    RC -- oui --> DONE["retour normal"]
    RC -- non --> ERRMVN["exception: La commande Maven a echoue avec le code N, Data ExitCode = N"]
```

Le schéma répond à « dans quels cas un script actif échoue sans Maven vérifié », car l'exigence ne cite que la branche CI. Parmi les trois sorties en exception, `ERRCI` et `ERRMVN` ont un cas de test dédié ; `ERRNO` n'en a pas, et le repli n'est testé que dans le cas où un `mvn` factice existe.

Exigences : `powershell-script-tooling › Maven est appelé par le wrapper vérifié`.

### Mode strict et fonctions partagées (`audit-1116-s7-hygiene-code-scripts-installateur`)

- **Fonctions partagées.** `scripts/lib/NexusScript.psm1` porte `Measure-Quality` (`:161`, reçoit `-CliJar` et `-ProjectName` au lieu de lire les variables du script appelant), `Get-JavaVersionText` (`:211`, `$null` si `java -version` échoue, code de sortie dans `-ExitCode`, processus libéré), `Get-JavaMajorVersion` (`:250`, `$null` si le texte est mal formé), `Remove-NexusBuildOutput` (`:263`) et `Get-NexusToolIntegrityValue` (`:291`), exportées à `:370`. `compare-jdt.ps1`, `compare-scip.ps1`, `validate-phase-6.ps1` et `validate-minos-integration.ps1` n'en ont pas de copie ; `Get-PinnedHash` de `install-jdtls.ps1` enveloppe `Get-NexusToolIntegrityValue`.
- **Mode strict.** Tout script actif déclare `Set-StrictMode -Version Latest` avant `$ErrorActionPreference = "Stop"`. `Test-NexusScript.ps1` prouve qu'une propriété absente d'un objet JSON lève une exception.
- **Contrat.** `scripts/release/script_hygiene_contracts.py` refuse un script actif sans mode strict, une redéfinition des cinq fonctions hors de `scripts/lib/` et un bloc `python3 - <<` dans `test-operational-doc-contracts.sh` ; `scripts/archive/` n'est pas contrôlé. Tests : `scripts/tests/test_contract_scripts.py`.
- [Écart] `scripts/release/test-mcp-protocol.ps1` reste hors mode strict : il déclare `Set-StrictMode -Off` parce que les réponses JSON-RPC ont des membres facultatifs. Le contrat l'admet tant qu'il garde cette déclaration (`STRICT_MODE_EXCEPTIONS`).

### Écarts et limites (powershell-script-tooling)

- **[Écart]** Code de retour. Le scénario « Code retour Maven propagé » dit que le script appelant échoue « avec ce code ». `Invoke-Maven` lève une exception qui porte le code dans `Data['ExitCode']` (`scripts/lib/NexusScript.psm1:97-102`) et le test vérifie ce code (`scripts/tests/Test-NexusScript.ps1:172-174`). Aucun script de `scripts/` ne lit `Data['ExitCode']` (recherche du 2026-11-04) : l'exception remonte avec `$ErrorActionPreference = "Stop"` (par exemple dans `scripts/validate-phase-6.ps1`). Un script PowerShell qui laisse échapper une exception se termine avec le code 1 (vérifié sur un script minimal en PowerShell 7, pas sur ces scripts) : il échoue, mais le code de sortie n'est pas celui de Maven.
- **[Écart]** Variable `GITHUB_ACTIONS`. Le scénario « Wrapper indisponible en CI » pose `GITHUB_ACTIONS` ; le test pose `CI` (`scripts/tests/Test-NexusScript.ps1:99-102`, appelé à `:139`). La branche `GITHUB_ACTIONS` seule (`scripts/lib/NexusScript.psm1:10`) n'est pas testée isolément ; sur un runner GitHub, les deux variables sont définies.
- **Limite** Le contrat interdit de redéfinir et d'appeler Maven en direct, mais n'impose pas qu'un script importe le module (aucune vérification d'`Import-Module` dans `scripts/release/test-operational-doc-contracts.sh`) ; `Invoke-NexusJson` n'a aucun test dans `scripts/tests/Test-NexusScript.ps1`.
- **Limite** L'auto-test de `DIRECT_MAVEN_CALL` vérifie que les fixtures sont détectées, pas que le message nomme le script. Le scénario « Script d'itération obsolète » est vérifié par l'absence à la racine ; la présence sous `scripts/archive/` n'est pas assertée.
- **Limite** Hors CI, le repli sur un Maven installé non ancré est permis et seulement averti (`scripts/lib/NexusScript.psm1:57-68`) ; l'exigence ne l'interdit que « en CI ».

### Propositions et questions ouvertes (powershell-script-tooling)

- **[Question]** « Le script appelant échoue avec ce code » : faut-il propager le code Maven comme code de sortie du processus (lecture de `Data['ExitCode']` par les scripts), ou reformuler le scénario en « le script appelant échoue » ?
- **[Proposition]** Ajouter à `Test-NexusScript.ps1` un cas avec seule `GITHUB_ACTIONS` définie.
- **[Proposition]** Ajouter au contrat `test-operational-doc-contracts.sh` une vérification de l'import du module par tout script qui appelle `Invoke-Maven`, `Resolve-AbsolutePath` ou `Invoke-NexusJson`.
- **[Proposition]** Couvrir `Invoke-NexusJson` (code de sortie non nul, sortie vide) dans `Test-NexusScript.ps1`.
- **[Question]** Le repli local hors CI sur un Maven installé non ancré est-il compatible avec l'intention « Maven est appelé par le wrapper vérifié » ? La spec ne l'interdit pas.

## OpenSpec operational-documentation-contracts

Spec : [`openspec/specs/operational-documentation-contracts/spec.md`](../../openspec/specs/operational-documentation-contracts/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit ce que `scripts/release/test-operational-doc-contracts.sh` impose à la documentation courante et à l'instruction primaire des agents. Le script tourne dans `bash .claude/scripts/contracts.sh` et dans la CI.

### Comportement existant vérifié (operational-documentation-contracts)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | `docs/developer/search-ranking.md` décrit le voisinage graphe comme une projection bornée ; le contrat refuse « ProjectGraph cache », « ProjectGraphBuilder » et « Graphe dérivé par génération ». | `scripts/release/operational_doc_contracts.py` |
| [Existant vérifié] | Les documents de la liste `current_docs`, dont `docs/developer/reproduce-and-debug.md`, ne contiennent pas la version de développement tenue par la constante `STALE_DEV_VERSION` ; le guide de reproduction nomme les artefacts `target/nexus-context-engine-<version>.jar` et `-cli.jar`, la version étant celle de `pom.xml`. Les relevés datés (`docs/project/history/`) et les ADR hors de la liste la citent sans être contrôlés. | `scripts/release/test-operational-doc-contracts.sh`, liste `current_docs` et constante `STALE_DEV_VERSION` |
| [Existant vérifié] | `docs/developer/current-limitations.md` ne présente pas le moteur FTS5 trigram livré par V008 comme une évolution à venir. | `scripts/release/test-operational-doc-contracts.sh:129-137` |
| [Existant vérifié] | `AGENTS.md` prescrit `./mvnw clean install` et ne contient aucune commande `mvn` hors wrapper. | `scripts/release/test-operational-doc-contracts.sh:138-146` |
| [Existant vérifié] | Les documents courants (`README.md`, `AGENTS.md`, `CONTRIBUTING.md`, `SECURITY.md` et `docs/**/*.md` hors `docs/architecture/adr/`, `docs/project/audits/`, `docs/project/history/`, `docs/project/rapport-supervisor/`) n'écrivent `mvn` ni `mvn.cmd` en position de commande dans un bloc de code non Mermaid ou un code en ligne. Le périmètre est parcouru par motif : une nouvelle page est couverte sans édition du contrat. Une violation échoue avec `<document>:<ligne>: calls Maven directly instead of ./mvnw or .\mvnw.cmd`. | `scripts/release/maven_doc_contracts.py:7-133` (périmètre `:10-16` et `:44-50`, grammaire `:33-41` et `:53-82`, parcours `:117-131`) |
| [Existant vérifié] | Position de commande : début du texte, après une invite facultative `PS…>`, `$ ` ou `> `, ou après `&&`, `\|\|`, `;`, `\|`, `&`, `(`, `{`. Une invite est suivie d'un blanc : `$mvn` (une variable) n'est pas une commande. Dans un bloc, le jeton est suivi d'un blanc ou de la fin de ligne ; dans un code en ligne, d'un blanc, si bien que `` `mvn` `` ou `` `mvn.cmd` `` seuls désignent l'outil sans être signalés. `mvnw`, `.mvn/`, `./mvnw` et `.\mvnw.cmd` ne correspondent pas au jeton. | `scripts/release/maven_doc_contracts.py:33-38` |
| [Existant vérifié] | Une commande Maven du wrapper (`./mvnw`, `.\mvnw.cmd`, `mvnw`, `mvnw.cmd`) qui lance `exec:java` sélectionne `core` par `-pl core` ou `--projects core` ; sinon le contrat échoue avec `<document>:<ligne>: exec:java must select the core module (-pl core)`. Le POM racine est un agrégateur (`pom.xml:10`) et seul `core/pom.xml:442-448` configure `exec-maven-plugin` avec `com.nexus.cli.NexusCli`. | `scripts/release/maven_doc_contracts.py:39`, `:78-80` |
| [Existant vérifié] | `MAVEN_DOC_EXCEPTIONS` liste, par document et texte exact de ligne, les trois lignes de `docs/developer/ci-and-supply-chain.md:786-788` qui citent les fixtures de `DIRECT_MAVEN_CALL`. Une exception dont la ligne a disparu ou changé échoue avec `obsolete Maven exception <document>: <ligne>`. | `scripts/release/maven_doc_contracts.py:17-31`, `:128-129` |
| [Existant vérifié] | L'auto-test en mémoire exige que chacune de douze formes soit détectée une fois, avec le bon type (dont `mvn.cmd` avec arguments, un appel Maven après `cd core &&` ou après `{`, une invite `PS>`, un code en ligne à trois accents graves en début de ligne, qui n'ouvre pas de bloc, un bloc indenté dans une liste, un bloc `~~~`, un `exec:java` du wrapper sans `-pl core`) et l'absence de signalement de dix autres (wrapper, `` `mvn` `` seul, bloc Mermaid, prose hors code, `.mvn/wrapper/…`, une variable `$mvn`, `-pl core` et `--projects core`, `cmd /c mvnw.cmd`). | `scripts/release/maven_doc_contracts.py:84-115` |
| [Existant vérifié] | L'index développeur a un lien vers chaque page de `docs/developer/`. | `developer_index_errors` de `scripts/release/operational_doc_contracts.py` |
| [Existant vérifié] | `docs/user/environment-variables.md` décrit exactement les variables rendues par `scripts/release/environment_variables.py`. Un défaut numérique égale la constante `Classe#CONSTANTE` citée : littéral, produit de littéraux ou `Duration.ofSeconds(…)` ; une autre forme échoue. | `variable_page_errors`, même module |
| [Existant vérifié] | Une page courante ne donne ni un autre seuil JaCoCo commun que `pom.xml` (pourcentage de lignes ou de branches, dans une phrase qui donne les deux ou qui parle de seuil), ni une autre version OSV que son workflow, ni un numéro de profil sémantique hors de trois pages (`PROFILE_PAGES`). | `copied_value_errors`, même module |
| [Existant vérifié] | La vue d'exécution arc42 publie Lucene avant SQLite ; la vue de contexte dit le token REST exigé en loopback, sauf `NEXUS_REST_TRUST_LOCAL=true`. | `execution_view_errors` et `context_view_errors`, même module |
| [Existant vérifié] | Les pages de `MAIN_PAGES` portent la phrase `MAIN_NOTICE` : elles décrivent `main`, et une version installée se lit au tag. | `main_notice_errors`, même module |
| [Existant vérifié] | Les [notes de version](../user/notes-de-version.md) ont une section au numéro final du `pom.xml`, suffixe de pré-version retiré ; seuls le titre d'un numéro supérieur, qui le doit, et celui d'une pré-version disent « non publiée ». | `release_notes_errors`, même module |
| [Existant vérifié] | L'étape 9 du self-smoke vérifie que le contexte construit sur le dépôt retient le `AGENTS.md` natif. | `scripts/self-smoke.ps1:166` |
| [Existant vérifié] | La documentation courante nomme `quarkus.platform.version` et `mcp.sdk.version` du `pom.xml` ; le contrat lit ces propriétés, refuse leur valeur et tout littéral `Quarkus x.y.z` ou `SDK MCP x.y.z` dans les documents contrôlés. | `managed_versions` de `scripts/release/operational_doc_contracts.py` |
| [Existant vérifié] | `docs/user/docker-installation.md` attribue les tags GHCR `<version>` et `latest` à `.github/workflows/release.yml` : le dernier workflow cité avant la liste des tags doit être celui-ci, et aucune phrase n'attribue une publication à `docker-distribution.yml`. Le même bloc refuse `docker push`, `ghcr.io`, `docker login`, `imagetools create` et `--push` dans `docker-distribution.yml`, et réserve la permission `packages: write` à `release.yml` parmi `.github/workflows/` et `.github/actions/`. | `scripts/release/ghcr_publication_contracts.py:12-43` |

Vue organigramme — quelle décision le contrat du wrapper prend-il pour une ligne d'un document courant ; exigences `operational-documentation-contracts › Les guides courants n'appellent Maven que par le wrapper` et `› Les commandes exec:java de la documentation visent le module core`.

```mermaid
flowchart TD
    L["ligne d'un document courant"] --> F{"délimiteur de bloc ?"}
    F -- oui --> T["ouvre ou ferme le bloc"]
    F -- non --> M{"dans un bloc mermaid ?"}
    M -- oui --> OK["acceptée"]
    M -- non --> B{"dans un bloc de code ?"}
    B -- oui --> C1["texte examiné : la ligne"]
    B -- non --> C2["texte examiné : chaque code en ligne"]
    C1 --> P{"mvn ou mvn.cmd en position de commande ?"}
    C2 --> P
    P -- oui --> X{"exception listée ?"}
    X -- non --> E1["échec : document:ligne, Maven direct"]
    X -- oui --> OK
    P -- non --> J{"commande wrapper avec exec:java sans -pl core ?"}
    J -- oui --> E2["échec : document:ligne, exec:java hors core"]
    J -- non --> OK
```

Lecture : la prose hors code n'est jamais examinée ; une exception listée dont la ligne a disparu fait échouer le contrat en fin de parcours.

### Modules Python des contrats (`audit-1116-s7-hygiene-code-scripts-installateur`)

- `scripts/release/test-operational-doc-contracts.sh` n'embarque plus de Python : ses huit blocs sont les modules `operational_doc_contracts.py`, `docker_contracts.py`, `ghcr_publication_contracts.py`, `benchmark_release_contracts.py`, `maven_doc_contracts.py`, `benchmark_threshold_contracts.py`, `ollama_timeout_contracts.py` et `lower_name_index_contracts.py` de `scripts/release/`, lancés par `python3 scripts/release/<module>.py` depuis la racine (`main() -> int`, messages d'échec conservés). Le contrat d'hygiène `script_hygiene_contracts.py` est lancé en dernier.
- `scripts/release/contract_checks.py` porte `Checker` (`text`, `require`, `forbid`, `fail`, préfixe de message en paramètre). Aucun module ne redéfinit `require` ni `forbid`.
- Le script lance d'abord `python3 -m unittest discover -s scripts/tests -p 'test_contract*.py'` (dont `test_contract_current_docs.py`, qui modifie une copie des pages pour prouver chaque refus) : un test en échec arrête le script avant les contrôles documentaires.
- Les contrôles sont inchangés : 92 appels `require`/`forbid` et 19 appels `fail` avant et après ; la comparaison des littéraux de chaîne des huit blocs d'origine et des modules ne montre que les préfixes déplacés dans `Checker` et l'export `Export-ModuleMember` élargi aux cinq fonctions ajoutées.
- [Écart] Le change comptait cinq blocs ; le script en portait huit au HEAD, tous extraits. `test-final-audit-contracts.sh` n'est pas touché.

### Écarts et limites (operational-documentation-contracts)

- Aucun contrôle permanent ne vérifie l'absence d'un type `ProjectGraph` dans le code : la recherche `git grep` a été exécutée à la livraison du sprint 11.
- **Limite** Le contrat du wrapper ne lit que le code (blocs et code en ligne) : une commande Maven écrite en prose hors code passe.
- **Limite** Une affectation (`$output = mvn …`) n'est pas en position de commande pour la grammaire documentaire ; cette forme propre aux scripts relève de `DIRECT_MAVEN_CALL`.
- **Limite** Les exceptions de `docs/developer/ci-and-supply-chain.md:786-788` portent sur le texte exact de ligne : toute réécriture de ces lignes fait échouer le contrat en nommant l'exception, qu'il faut alors mettre à jour.
- **Limite** Le contrôle `exec:java` ne voit que les commandes en position de commande : un appel par `cmd /c` ou une commande coupée sur plusieurs lignes n'est pas vérifié.
- **Limite** Seul le jeton nu `mvn` ou `mvn.cmd` en position de commande est reconnu : un chemin vers Maven, un préfixe (`VAR=…`, `sudo`, `cmd /c`), un appel cité (`& 'mvn'`), un bloc de code indenté sans délimiteur ou un bloc HTML ne sont pas lus comme des commandes.

## OpenSpec container-image-hardening

Spec : [`openspec/specs/container-image-hardening/spec.md`](../../openspec/specs/container-image-hardening/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit les propriétés de l'image Docker et de son exécution par le compose officiel ; la section « Docker Distribution : construire une fois » plus haut décrit le workflow qui les qualifie.

### Comportement existant vérifié (container-image-hardening)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Root possède `/opt/nexus` et les scripts de `/usr/local/bin` ; l'UID 10001 ne possède que `/data/nexus` et `/workspace`. Le contrat refuse un `COPY --chown` vers ces deux chemins et vérifie qu'il rejette sa fixture négative. | `scripts/release/docker_contracts.py` |
| [Existant vérifié] | Le build depuis les sources lit le `.dockerignore` racine (liste d'exclusion) ; le build runtime lit `packaging/docker/Dockerfile.runtime.dockerignore` (liste d'autorisation), livré avec le payload Windows et le staging de repli. | `check_ignore_files` de `scripts/release/docker_contracts.py` |
| [Existant vérifié] | L'image porte `LICENSE`, `THIRD_PARTY_NOTICES.txt`, les labels OCI `source`, `licenses`, `revision`, `version` et un `HEALTHCHECK` ; le compose déclare `read_only`, `tmpfs: /tmp:exec`, `cap_drop: [ALL]` et `no-new-privileges`. | `check_dockerfiles` et `check_compose` de `scripts/release/docker_contracts.py` |
| [Existant vérifié] | Le workflow `Docker distribution` vérifie l'immuabilité, les notices et les labels, attend l'état `healthy` sans compose, teste le compose durci et sonde le contexte de repli. | `.github/workflows/docker-distribution.yml:143-176`, `.github/workflows/docker-distribution.yml:277-337`, `.github/workflows/docker-distribution.yml:339-415` |
| [Existant vérifié] | L'image construite sur le poste porte sa version : le compose généré passe `NEXUS_IMAGE_VERSION` et `NEXUS_IMAGE_REVISION` en `build.args`, lus dans le `.env` que l'installateur écrit (version de l'installeur, commit empaqueté s'il est connu) ; le repli `docker build` de `nexus-docker-up.cmd` passe les mêmes arguments. Sans révision, `Dockerfile.runtime` pose `org.opencontainers.image.revision=unknown` : l'image de base UBI porte son propre label `revision`, qu'un label vide ou absent laisserait apparaître. `build-windows-installer.ps1` n'écrit la révision que pour un arbre de travail non modifié dont HEAD est le commit construit. | `packaging/docker/docker-compose.yml.template:6-13`, `packaging/windows/nexus-installer.iss.template:1664-1669`, `packaging/windows/nexus-installer.iss.template:1698-1700`, `scripts/release/build-windows-installer.ps1:126-149`, `packaging/docker/Dockerfile.runtime:6-15` |
| [Existant vérifié] | Le workflow `Docker distribution` vérifie le label `version` de l'image de repli et la valeur `unknown` du label `revision` sans révision ; `scripts/release/test-docker-runtime.ps1` refuse une image dont le label `version` diffère du `pom.xml` ou dont le label `revision` est vide ; `scripts/release/test-windows-installer.ps1` vérifie les arguments du compose, du `.env` et du repli. | `.github/workflows/docker-distribution.yml:383-393`, `scripts/release/test-docker-runtime.ps1:44-55`, `scripts/release/test-windows-installer.ps1:263-268` |
| [Existant vérifié] | Les trois images externes (une pour le build, deux pour l'exécution) sont écrites en clair dans `FROM`, avec tag et digest : une variable ou un digest absent échoue avec le fichier et la ligne, comme un `COPY --from=` ou un `RUN --mount=…,from=` qui ne nomme pas une étape déclarée plus haut. Les deux images d'exécution sont identiques et leur tag est celui du Java déclaré ([Java livré](#java-livré)). | `scripts/release/docker_contracts.py` (`base_images`, `stage_sources`), `scripts/release/workflow_hygiene.py` (`runtime_image_errors`) |
| [Existant vérifié] | Le compose transmet chaque variable `NEXUS_*` lue par `core/src/main` et `adapters/*/src/main`, ou `COMPOSE_EXCLUSIONS` la nomme avec sa raison : les cinq `NEXUS_JDTLS_*` (l'image n'embarque pas JDT LS), `NEXUS_REST_HARDEN_LOCAL` et `NEXUS_REST_TRUST_LOCAL` (lues seulement pour une écoute loopback, le conteneur écoute sur `0.0.0.0`). Chaque variable vaut `"${NEXUS_X:-}"`, sous son propre nom : vide, NEXUS applique sa valeur par défaut. `COMPOSE_ASSIGNED` donne la valeur exacte et la raison des exceptions : valeurs imposées par le conteneur, dérivées de la publication, obligatoires ou chiffrées dans le Compose. Le contrat nomme une variable oubliée, une exclusion ou une exception devenue inutile, et refuse un autre nom, un littéral ou un défaut non prévu, dont toute valeur par défaut de `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA`. `test-docker-dotenv-roundtrip.sh` vérifie par `docker compose config` qu'une borne du fichier d'environnement atteint le service, et que les bornes et l'exception HTTP sont vides sans réglage. | `scripts/release/environment_variables.py`, `scripts/release/docker_contracts.py` (`compose_environment_errors`), `scripts/release/test-docker-dotenv-roundtrip.sh`, `packaging/docker/docker-compose.yml.template` |

### Vue (container-image-hardening)

Vue Déploiement (C4) — Par où passe une variable jusqu'au conteneur ? (existant)

```mermaid
C4Deployment
    title Transmission des variables au conteneur NEXUS
    Deployment_Node(poste, "Poste Windows", "Docker Desktop") {
        Deployment_Node(dossier, "Dossier d'installation", "docker") {
            Container(env, ".env", "Fichier", "Écrit par l'assistant, complété par l'utilisateur")
            Container(compose, "docker-compose.yml", "Compose", "Transmet ou exclut chaque variable")
        }
        Deployment_Node(conteneur, "Conteneur nexus", "Java 21") {
            Container(nexus, "NEXUS REST", "Quarkus", "Vide : valeur par défaut du code")
        }
    }
    System_Ext(ollama, "Ollama", "Local, ou distant en HTTPS")
    Rel(env, compose, "valeurs")
    Rel(compose, nexus, "environment")
    Rel(nexus, ollama, "embeddings, si activé")
```

Exigence portée : « Le compose officiel transmet les variables lues par NEXUS ».

### Écarts et limites (container-image-hardening)

- L'extracteur lit les littéraux Java `"NEXUS_*"` : une variable lue seulement par une expression de configuration Quarkus (`${NEXUS_X}` dans `application.properties`) ou composée à l'exécution lui échappe. Aucune ne l'est aujourd'hui dans les sources de production.
- Le tmpfs `/tmp` est monté `exec` : SQLite et JNA chargent depuis `/tmp` les bibliothèques natives qu'ils extraient.
- L'absence de `/workspace/.git` dans l'étape `build` n'est vérifiée que par le contrat sur `.dockerignore` ; aucun job ne construit cette étape seule.
- La construction par `docker compose build` d'une installation Docker réelle n'est exécutée par aucun workflow : la CI construit `Dockerfile.runtime` avec les mêmes arguments, et le smoke de l'installateur reste en mode natif.
