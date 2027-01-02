# Architecture de NEXUS

Ce document décrit l'architecture **courante versionnée** de NEXUS 0.4.1. `main` est la seule branche d'intégration et la source des releases (GEN-0089) ; les anciens résultats d'itération restent dans les documents historiques.

## Mission

NEXUS transforme :

```text
repositories + projets enregistrés + requête + budget
```

en recherche classée ou en contexte minimal, pertinent, explicable et borné.

## Invariants

1. JVM >= 21 ; bytecode/API Java 21.
2. `NexusApplication` est le composition root partagé CLI/REST/MCP.
3. SQLite est canonique ; Lucene et snapshots externes sont dérivés/reconstructibles.
4. Une lecture indexée exige `READY`, mais les limites de portée fédérée sont validées **avant** la résolution/readiness.
5. Maximum 100 projets uniques par portée fédérée.
6. `ProjectPathGuard` protège les lectures sensibles, y compris SCIP, instructions, skills et customisations projet.
7. La découverte native partage `ContextDiscoveryLimits`/`ContextDiscoveryBudget` avant sélection de tokens : visites, candidats, octets et deadline.
8. Les providers/importers externes sont optionnels, bornés en temps et en concurrence ; au plus 8 tâches externes restent réellement actives simultanément à l'échelle JVM.
9. Le transport JSON-RPC JDT LS borne messages, headers, lignes et backlog avant allocation/accumulation ; son démarrage exige une racine canonique explicitement approuvée.
10. Ranking, limites et budgets restent déterministes/explicables.
11. Une seule mutation d'index par projet est active sur un `NEXUS_HOME` local ; les lectures prennent le verrou partagé pendant toute l'opération et le snapshot est revalidé avant `READY`.
12. Le graphe, Git, la fédération et la découverte native sont bornés en travail, pas seulement en résultat final.
13. Une requête Lucene analysée est bornée à 128 termes uniques avant expansion multi-champs.
14. Une exposition REST hors loopback est fail-closed sans authentification, token CSPRNG conforme au gate structurel, roots et transport TLS effectif conformes.
15. Health/metrics ne sont pas servis par le listener applicatif : le management Quarkus reste sur `127.0.0.1:9000` par défaut.
16. La recherche sémantique reste opt-in ; Ollama distant exige HTTPS sauf opt-in administratif explicite pour HTTP.
17. Les secrets à forte confiance sont redigés avant embeddings et avant restitution des fragments de contexte.
18. Le [profil sémantique](../developer/semantic-search.md#protection-des-secrets) invalide/reconstruit les anciens vecteurs incompatibles.
19. `NEXUS_HOME`/SQLite sont durcis en permissions privées sur POSIX ; les ACL Windows natives ne sont pas remplacées destructivement et peuvent être exigées fail-closed via `NEXUS_REQUIRE_PRIVATE_STORAGE=true`.
20. Lorsque `SecureDirectoryStream` n'est pas disponible, `SafeFileIO` capture et revalide chemin réel + identité filesystem autour de l'ouverture finale afin de détecter les substitutions visibles.
21. Les snapshots Code Intelligence sont bornés en champs UTF-8, cardinalité et volume cumulé avant canonicalisation.
22. Les outils téléchargés à version fixe sont contrôlés par des ancres d'intégrité versionnées ; le runtime Ollama du benchmark réel suit la même politique.
23. Une image release est construite une fois, qualifiée puis publiée sans rebuild.
24. `jdk.incubator.vector` n'est pas activé en production tant qu'une nouvelle qualification same-runner ne démontre pas un bénéfice robuste sans régression critique.

## Composition

```text
CLI ───────┐
REST ──────┼──> NexusApplication
MCP ───────┘        │
                    ├─ ProjectRepository / IndexRepository (SQLite)
                    ├─ ProjectIndexingService
                    ├─ SearchService / FederatedSearchService
                    ├─ DefaultContextBuilder
                    └─ FederatedContextService
```

Les dépendances entre packages du cœur suivent une matrice complète, une entrée par package ([ARCH-0092](adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md), qui complète ARCH-0076) : seule la composition référence les adaptateurs techniques, aucun package ne référence `application` ni `cli` hors de la CLI. La politique d'exclusion `ProjectIgnoreMatcher` est dans `com.nexus.scan.rules`, les verrous de projet dans `com.nexus.index.lock` ; le port sémantique désactivé est `SemanticSearchIndex.disabled()`.

## Indexation et autorité

```text
ProjectScanner
  │  ProjectPathGuard + SafeFileIO + limites + exclusions sensibles
  ↓
analyses embarquées / enrichissements optionnels
  ↓
SQLite canonique + génération/fingerprint
  │
  ├─ SCIP borné et confiné
  ├─ JDT LS opt-in, confiance explicite, framing borné, timeout + SHA-256 versionné
  └─ MINOS explicite
  ↓
Lucene lexical dérivé
  └─ Lucene sémantique dérivé si opt-in
```

Tout fichier texte non exclu est indexé, quel que soit son langage ([indexation universelle](../developer/multi-language.md#openspec-universal-text-indexing)). La sémantique garde un vecteur par [segment](../developer/semantic-search.md#découpage-en-segments) de fichier ; le classement suit les imports, l'héritage, les implémentations et les appels résolus ([graphe étendu](../developer/search-ranking.md#openspec-structural-relation-graph)). Fraîcheur et retrait d'un projet : [cycle de vie](../developer/indexing-pipeline.md#openspec-project-lifecycle-operations).

V004 invalide les index historiques dont les plages de symboles sont incompatibles avec le domaine. V005 reconstruit `symbols` avec :

```text
start_line >= 1
end_line >= start_line
```

## Recherche et contexte

La recherche combine Lucene, SQLite ciblé, graphe borné, Git local et sémantique opt-in. Le score d'un fichier de test que la requête ne vise pas compte pour moitié ([BE-0101](adr/BE-0101-ponderer-a-la-moitie-le-score-des-fichiers-de-test.md)). La fédération valide la cardinalité canonique avant toute résolution coûteuse puis applique une sur-récupération locale contrôlée et un top-K global.

Lucene limite les requêtes à forte cardinalité à 128 termes analysés uniques avant expansion sur les cinq champs de recherche.

Le contexte mono-projet combine recherche, instructions, skills et Git sous deux familles de bornes :

- budget de découverte natif pré-sélection ;
- budget de tokens final.

Une map `constraints` non vide est rejetée tant que sa sémantique n'est pas implémentée ; elle n'est jamais ignorée silencieusement.

Le contexte fédéré conserve provenance, fair floor, déduplication, refill et budget de travail global.

## Secrets et sémantique

Les contenus à forte probabilité de secret sont redigés avant les embeddings et avant les fragments de contexte retournés. La redaction conserve les séparateurs de lignes des blocs multilignes pour ne pas décaler les ranges persistés.

Ollama HTTP est accepté sans opt-in uniquement sur loopback. Une URI distante doit utiliser HTTPS ; HTTP distant exige `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true`. Les credentials intégrés à l'URI sont refusés.

La qualité du chemin sémantique réel est qualifiée sur les PR qui touchent la recherche sémantique (corpus réduit), sur `main` après fusion (corpus `full` : le dépôt sans documents datés, archives d'ADR, specs OpenSpec de référence, tests ni sources de contrôle, BE-0090 complété par BE-0091, BE-0099 et BE-0102), manuellement et chaque mois, avec un runtime Ollama épinglé et vérifié par SHA-256, `qwen3-embedding:0.6b`, le vrai corpus NEXUS et des seuils explicites de qualité/non-régression. Ce workflow reste séparé des PR ordinaires en raison du coût du runtime et du modèle, et la release ne l'exige pas.

## Code Intelligence externe

JDT LS reste un processus opt-in. Son framing entrant applique :

```text
message       <= 16 MiB
headers       <= 64 KiB
header line   <= 8 KiB
pending queue <= 256 messages
```

Avant son démarrage, la racine canonique exacte doit appartenir à `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`. Les snapshots de Code Intelligence convergent ensuite vers une politique commune : **100 000 symboles**, **250 000 relations** et **64 MiB de métadonnées UTF-8 cumulées** maximum, en plus des bornes de champs.

Les tâches externes utilisent un budget de concurrence global de 8 workers actifs et un circuit-breaker linéarisé contre la race timeout/start. La composition de production courante n'exécute pas de provider Java tiers arbitraire : JDT LS est déjà un subprocess et SCIP est importé. Une isolation processus générique n'est donc pas ajoutée sans provider concret démontrant un comportement non coopératif.

## Persistance locale

`NEXUS_HOME`, `indexes` et `locks` sont rendus privés sur POSIX (`0700`) et SQLite en `0600`. Les chemins persistants durcis refusent les symlinks concernés. Sur Windows, NEXUS conserve les ACL natives au lieu d'appliquer des permissions POSIX fictives.

Par défaut, une ACL sensible accordée à un principal inattendu produit un diagnostic. Avec `NEXUS_REQUIRE_PRIVATE_STORAGE=true`, NEXUS échoue fermé si une ACL inattendue est détectée, si l'inspection échoue ou si le filesystem n'expose ni vue POSIX ni ACL permettant de démontrer la confidentialité.

## Sécurité REST

Listener applicatif par défaut :

```text
127.0.0.1:8080
```

Listener management séparé :

```text
127.0.0.1:9000/q/health
127.0.0.1:9000/q/health/ready
127.0.0.1:9000/q/metrics
```

Hors loopback :

- token généré par CSPRNG et conforme au gate structurel NEXUS ;
- `NEXUS_REST_ALLOWED_PROJECT_ROOTS` non vide ;
- `direct-https` : listener Quarkus TLS effectif et HTTP clair désactivé ;
- `reverse-proxy-https` : mêmes garanties TLS backend + forwarding activé + trusted proxies bornés ;
- `loopback-forward` : uniquement runtime Docker avec publication hôte loopback.

Le gate de token impose longueur et diversité minimales pour rejeter les chaînes manifestement faibles. Il ne constitue pas une estimation d'entropie cryptographique et ne remplace jamais la génération CSPRNG.

Le listener de management ne doit pas être publié par le reverse proxy.

## Supply-chain et release

Les gates exact-head comprennent NEXUS CI, CodeQL, OSV, Docker Distribution, Scale Benchmark, Scanner Corpus Benchmark et Windows Installer selon leur périmètre ; SonarCloud fournit en plus le Quality Gate de PR. La qualification sémantique réelle Ollama tourne sur les PR sémantiques et sur `main` après fusion, hors du chemin de release (BE-0090), et conserve ses propres preuves.

Docker Distribution construit et qualifie une image unique. La release charge l'artefact qualifié, vérifie hash/ID et publie ce contenu exact.

Les tags version/SHA sont immuables. Le préflight GHCR échoue fermé sur les erreurs ambiguës et permet une reprise idempotente seulement si le contenu existant correspond à l'image qualifiée.

## Gouvernance

Le ruleset GitHub actif `Protect main` protège `main`, impose le passage par pull request et le merge commit, interdit suppression/non-fast-forward et exige les checks permanents approuvés.

NEXUS est actuellement maintenu par **une seule personne**. L'absence d'une approbation humaine distincte du mainteneur ne constitue pas un finding sous ce modèle. La barrière de merge repose sur le HEAD candidat, les checks automatisés applicables, la PR obligatoire et les protections de branche. Voir [`developer/branch-governance.md`](../developer/branch-governance.md).

Voir aussi [`developer/architecture-implementation.md`](../developer/architecture-implementation.md), [`developer/ci-and-supply-chain.md`](../developer/ci-and-supply-chain.md), [`developer/current-limitations.md`](../developer/current-limitations.md) et [`roadmap.md`](../project/governance/ROADMAP.md).

## Contrat de hardening du 9 septembre 2026

Voir [SEC-0082](adr/SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md)
pour la distinction entre traversée strict et compatibility. Le fallback sans
`SecureDirectoryStream` est best-effort : la revalidation ne détecte pas un ABA
restauré. `NEXUS_REQUIRE_STRICT_PATH_IO=true` le refuse avant ouverture du fichier.
REST HTTPS distant et REST loopback hardened exigent ce flag ainsi que
`NEXUS_REQUIRE_PRIVATE_STORAGE=true`. Le mode Docker `loopback-forward` reste local
selon sa déclaration opérateur. Windows/UNC local conserve la compatibilité.
`READY` atteste la génération indexée revalidée, sans snapshot atomique du
filesystem vivant. Les mutations détectées restent refusées.

Les contextes REST/MCP/CLI projettent les chemins en repository-relative et
filtrent les diagnostics/métadonnées internes à la frontière de sortie. Les
requêtes client sont conservées séparément. La redaction des skills précède
estimation et sélection ; les compteurs décrivent le contenu effectivement fourni.


## Identité repository et upgrade V007

Le contrat unique `RepositoryPath` encode les composants filesystem sans remplacer
les backslashes POSIX. `a\b.java` et `a/b.java` sont deux identités distinctes sur
POSIX. La résolution sur un autre filesystem refuse les composants qui y seraient
réinterprétés. V007 invalide les anciens index et impose une reconstruction ; le
fingerprint `nexus-repository-path-v2` invalide également les dérivés sémantiques
restés désactivés pendant l'upgrade. Voir [DATA-0049](adr/DATA-0049-identite-repository-par-composants-et-diagnostics-publics.md).
