# Tasks

Commande de test ciblé, notée `TEST(<classes>)` : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : les changes `audit-1227-s1-marge-corpus-et-java-livre`, `audit-1227-s2-indexation-tolerante-aux-fichiers` et `audit-1227-s2-semantique-incrementale-et-explications` sont intégrés à la branche de campagne.

## 1. Corpus de recherche du build (AUD-TST-03)

- [x] 1.1 Ajouter une colonne famille à `core/src/test/resources/corpus/search-golden-queries.tsv` et la lire dans `core/src/test/java/com/nexus/search/GoldenSearchCorpusTest.java` ; une famille inconnue ou vide échoue. Couvre `search-quality-reference-corpus › Le build par défaut mesure la recherche avec des fichiers de configuration et du français`. Vérifier : `TEST(GoldenSearchCorpusTest)` vert, moyennes des douze requêtes d'origine inchangées.
- [x] 1.2 Ajouter à `writeFixtures` des fichiers YAML, properties, JSON et un script shell, courts, qui portent les mots des requêtes, puis les requêtes en français et celles qui visent une configuration. Les écrire avant toute mesure et ne plus les ajuster à la mesure. Même exigence. Vérifier : `TEST(GoldenSearchCorpusTest)` affiche les moyennes par famille ; deux exécutions donnent les mêmes valeurs.
- [x] 1.3 Fixer les seuils sur la mesure : les douze requêtes d'origine, prises sur le corpus enrichi, gardent au moins les seuils actuels (0,30 ; 0,90 ; 0,80 ; 0,80) ; chaque famille, ancienne ou nouvelle, a son seuil de rappel et de MRR à la mesure tronquée à deux décimales. Même exigence. Vérifier : `TEST(GoldenSearchCorpusTest)` vert et `git diff` ne montre aucun seuil abaissé. Si les douze requêtes passent sous un seuil actuel, arrêter et rapporter la mesure.
- [x] 1.4 Prouver que le test mord : favoriser localement les fichiers de configuration dans le classement, constater l'échec, puis annuler. Même exigence. Vérifier : message d'échec consigné, `git status` propre après annulation.

## 2. Comparaison au point de départ (AUD-TST-02)

- [x] 2.1 Ajouter à `core/src/test/java/com/nexus/search/RepositoryReferenceReport.java` la comparaison à un départ, et l'affichage sans échec des écarts à la référence dans ce cas. Couvre `search-quality-reference-corpus › La tête est comparée à son point de départ sur le même contenu` et `› Une valeur inférieure à la référence versionnée échoue`. Vérifier : tests unitaires à valeur égale, à moins 0,000001, en hausse et à famille absente ; `TEST(RepositoryReference*Test)` vert.
- [x] 2.2 Lire `nexus.search.quality.start` dans `RepositoryReferenceCorpusTest` : fichiers indexés, requêtes et valeurs du départ viennent de cet arbre ; les rapports restent dans `core/target/search-quality/` de la tête. Un arbre sans `baseline.tsv` échoue avant l'indexation. Même exigence. Vérifier : deux mesures locales du même commit, l'une comme départ de l'autre, donnent des valeurs égales.
- [x] 2.3 Écrire la mesure (base, arbre temporaire, deux mesures, verdict) dans un script de `scripts/`, puis créer `.github/workflows/search-quality.yml` qui l'appelle (déclencheurs, artefacts) et retirer le job de `measurement-tools.yml`. Mettre à jour `scripts/release/test-final-audit-contracts.sh` (lanceur) et `PINNED_RUNNER_JOBS` de `scripts/release/workflow_hygiene.py`. Même exigence. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 2.4 Lancer ce script en local avec le commit parent pour départ. Vérifier : succès, durée relevée ; ajuster le délai du job à cette durée avec une marge de trois.
- [x] 2.5 Dégrader temporairement le classement dans l'arbre de travail, lancer le script, constater l'échec, puis annuler. Même exigence. Vérifier : le journal nomme la famille, la métrique et les deux valeurs ; `git status` ne garde rien de l'essai.

## 3. Planchers de couverture (AUD-TST-06)

- [x] 3.1 Mesurer au même commit parent, par `./mvnw clean install`, sous Windows et dans un conteneur Linux JDK 21 avec un utilisateur non root, et remesurer toute la table de `docs/developer/adapter-coverage-gates.md`, avec les cinq paquets nouveaux ; la page dit que la référence est locale et que les artefacts de NEXUS CI la remplacent après la fusion. Couvre `coverage-gates › Les paquets critiques du core ont un plancher par paquet`. Vérifier : la page cite le commit mesuré.
- [x] 3.2 Ajouter à `core/pom.xml` une règle `PACKAGE` pour `com.nexus.index.scan`, `com.nexus.scan.rules`, `com.nexus.index.java`, `com.nexus.search.semantic` et `com.nexus.search.semantic.lucene`, au plancher de la règle d'écart. Même exigence. Vérifier : `./mvnw -B clean install` vert ; un plancher relevé localement à 1,00 le fait échouer en nommant le paquet, puis la modification est annulée.
- [x] 3.3 Ajouter les cinq lignes au tableau « Niveau paquet et classe » et corriger la phrase qui parle de cinq paquets. Même exigence. Vérifier : `python3 scripts/release/coverage_floors.py` passe sur les rapports du build local.
- [x] 3.4 Lancer `coverage_floors.py --platform` sur les deux jeux de rapports de 3.1. Même exigence. Vérifier : contrôle vert sur chaque plateforme.

## 4. Documentation durable

- [x] 4.1 Mettre à jour `docs/developer/search-ranking.md`, section `search-quality-reference-corpus` : mesure avec départ, corpus du build, mise à jour de la référence, limites, vues. Ne citer le texte d'aucune requête. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 4.2 Mettre à jour `docs/developer/ci-and-supply-chain.md` (workflow, tableau des tests opt-in) et `docs/developer/reproduce-and-debug.md` (emplacement du job, diagramme), et recalculer les références `chemin:ligne` déplacées. Vérifier : `bash .claude/scripts/contracts.sh`.
- [x] 4.3 Compléter `docs/developer/adapter-coverage-gates.md` : comportement vérifié et vue de la règle d'écart pour les dix paquets. Vérifier : `python3 scripts/release/coverage_floors.py --skip-reports`.
- [x] 4.4 Préparer les lignes de `docs/developer/openspec-traceability.md` pour les exigences modifiées et ajoutées ; elles entrent dans la matrice à l'archivage. Vérifier : chaque scénario du delta a sa ligne et chaque test cité existe.

## 5. Validation finale

- [x] 5.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés ; `coverage_floors.py` demande le build complet du module `core`
- [x] 5.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [x] 5.3 `bash .claude/scripts/contracts.sh`.
- [x] 5.4 `archgate check --base HEAD`.

## Preuves

Mesures locales et provisoires, Windows 10 sauf mention contraire, départ `48552bb1`. Les runs de NEXUS CI et de `search-quality.yml` sur `ubuntu-24.04` les relisent après la fusion.

- 1.1 : douze requêtes d'origine sur le corpus d'origine, avant et après la colonne famille : précision@3 0,3889, rappel@3 1, MRR 1, nDCG@3 1.
- 1.2 et 1.3 : corpus enrichi, deux exécutions identiques. `anglais` : 0,3889, 1, 0,9167, 0,9318. `francais` (sept requêtes) : 0,3333, 1, 1, 1. `configuration` (sept requêtes) : 0,3333, 1, 0,9286, 0,9473. Aucun seuil abaissé.
- 1.4 : bonus ajouté aux configurations dans `DeterministicContextRanker` : « anglais MRR : mesuré 0.6250 < seuil 0.91 », « anglais nDCG@3 : mesuré 0.7336 < seuil 0.93 », « francais MRR : mesuré 0.7500 < seuil 1.00 ». Essai annulé.
- 1.4 : `DiacriticFolding` neutralisé : « francais rappel@3 : mesuré 0.8571 < seuil 1.00 », « francais MRR : mesuré 0.8857 < seuil 1.00 ». Essai annulé.
- 2.2 : `RepositoryReferenceMeasurementTest` mesure deux arbres dont un seul porte un fichier ; il échoue si la mesure indexe la tête au lieu du départ.
- 2.3 : le contrat refuse une tête ignorée malgré un ancien `comparison.tsv`, et couvre un arbre du départ effacé à la main. L'arbre du départ d'un autre worktree, fichier non suivi compris, reste en place quand le script tourne à côté : les deux cas échouent si `git worktree remove` reçoit le chemin relatif.
- 2.4 : script contre `48552bb1`, toutes les valeurs égales ; départ 190 s, tête 142 s, 5 min 36 s au total ; délai du job 20 min.
- 2.5 : même bonus : sortie 1, « identifiant-exact mrr@3 : mesuré 0.133333 < départ 0.900000 ». Essai annulé.
- 3.1 : `clean install` à `48552bb1` vert sous Windows et dans un conteneur `eclipse-temurin:21-jdk-noble`, utilisateur 1000.
- 3.2 : `clean install` de l'arbre vert (core 3247 tests dont 32 ignorés, REST 141, MCP 81, clients 24). Plancher de `com.nexus.index.java` à 1,00 : « Rule violated for package com.nexus.index.java: lines covered ratio is 0.97, but expected minimum is 1.00 », puis annulé. Tests de `com.nexus.index.scan` retirés : 0.83 pour 0.89 en lignes, 0.66 pour 0.77 en branches.
- 3.2 : la remesure porte quatre planchers existants à plus de 3 points de leur mesure ; ils montent d'un point (`BUNDLE` du core et `com.nexus.context` en branches, `com.nexus.cli` en lignes et en branches).
- 5.1 : corpus sémantique `full` à 2 742 547 caractères, marge 5,43 %.
- 5.2 : sans objet : ni code de production, ni `AGENTS.md`, ni page qu'il importe, ni skill modifié.

## Workflow follow-up

Specs de référence synchronisées ; le pilote de la campagne archive le changement.
