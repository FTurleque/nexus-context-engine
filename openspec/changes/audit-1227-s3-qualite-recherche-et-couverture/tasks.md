# Tasks

Commande de test ciblé, notée `TEST(<classes>)` : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Prérequis : les changes `audit-1227-s1-marge-corpus-et-java-livre`, `audit-1227-s2-indexation-tolerante-aux-fichiers` et `audit-1227-s2-semantique-incrementale-et-explications` sont intégrés à la branche de campagne.

## 1. Corpus de recherche du build (AUD-TST-03)

- [ ] 1.1 Ajouter une colonne famille à `core/src/test/resources/corpus/search-golden-queries.tsv` et la lire dans `core/src/test/java/com/nexus/search/GoldenSearchCorpusTest.java` ; une famille inconnue ou vide échoue. Couvre `search-quality-reference-corpus › Le build par défaut mesure la recherche avec des fichiers de configuration et du français`. Vérifier : `TEST(GoldenSearchCorpusTest)` vert, moyennes des douze requêtes d'origine inchangées.
- [ ] 1.2 Ajouter à `writeFixtures` des fichiers YAML, properties, JSON et un script shell, courts, qui portent les mots des requêtes, puis les requêtes en français et celles qui visent une configuration. Les écrire avant toute mesure et ne plus les ajuster à la mesure. Même exigence. Vérifier : `TEST(GoldenSearchCorpusTest)` affiche les moyennes par famille ; deux exécutions donnent les mêmes valeurs.
- [ ] 1.3 Fixer les seuils sur la mesure : les douze requêtes d'origine, prises sur le corpus enrichi, gardent au moins les seuils actuels (0,30 ; 0,90 ; 0,80 ; 0,80) ; chaque famille, ancienne ou nouvelle, a son seuil de rappel et de MRR à la mesure tronquée à deux décimales. Même exigence. Vérifier : `TEST(GoldenSearchCorpusTest)` vert et `git diff` ne montre aucun seuil abaissé. Si les douze requêtes passent sous un seuil actuel, arrêter et rapporter la mesure.
- [ ] 1.4 Prouver que le test mord : favoriser localement les fichiers de configuration dans le classement, constater l'échec, puis annuler. Même exigence. Vérifier : message d'échec consigné, `git status` propre après annulation.

## 2. Comparaison au point de départ (AUD-TST-02)

- [ ] 2.1 Ajouter à `core/src/test/java/com/nexus/search/RepositoryReferenceReport.java` la comparaison à un départ, et l'affichage sans échec des écarts à la référence dans ce cas. Couvre `search-quality-reference-corpus › La tête est comparée à son point de départ sur le même contenu` et `› Une valeur inférieure à la référence versionnée échoue`. Vérifier : tests unitaires à valeur égale, à moins 0,000001, en hausse et à famille absente ; `TEST(RepositoryReference*Test)` vert.
- [ ] 2.2 Lire `nexus.search.quality.start` dans `RepositoryReferenceCorpusTest` : fichiers indexés, requêtes et valeurs du départ viennent de cet arbre ; les rapports restent dans `core/target/search-quality/` de la tête. Un arbre sans `baseline.tsv` échoue avant l'indexation. Même exigence. Vérifier : deux mesures locales du même commit, l'une comme départ de l'autre, donnent des valeurs égales.
- [ ] 2.3 Écrire la mesure (base, arbre temporaire, deux mesures, verdict) dans un script de `scripts/`, puis créer `.github/workflows/search-quality.yml` qui l'appelle (déclencheurs, artefacts) et retirer le job de `measurement-tools.yml`. Mettre à jour `scripts/release/test-final-audit-contracts.sh` (lanceur) et `PINNED_RUNNER_JOBS` de `scripts/release/workflow_hygiene.py`. Même exigence. Vérifier : `bash .claude/scripts/contracts.sh`.
- [ ] 2.4 Lancer ce script en local avec le commit parent pour départ. Vérifier : succès, durée relevée ; ajuster le délai du job à cette durée avec une marge de trois.
- [ ] 2.5 Dégrader temporairement le classement dans l'arbre de travail, lancer le script, constater l'échec, puis annuler. Même exigence. Vérifier : le journal nomme la famille, la métrique et les deux valeurs ; `git status` ne garde rien de l'essai.

## 3. Planchers de couverture (AUD-TST-06)

- [ ] 3.1 Mesurer au même commit parent, par `./mvnw clean install`, sous Windows et dans un conteneur Linux JDK 21 avec un utilisateur non root, et remesurer toute la table de `docs/developer/adapter-coverage-gates.md`, avec les cinq paquets nouveaux ; la page dit que la référence est locale et que les artefacts de NEXUS CI la remplacent après la fusion. Couvre `coverage-gates › Les paquets critiques du core ont un plancher par paquet`. Vérifier : la page cite le commit mesuré.
- [ ] 3.2 Ajouter à `core/pom.xml` une règle `PACKAGE` pour `com.nexus.index.scan`, `com.nexus.scan.rules`, `com.nexus.index.java`, `com.nexus.search.semantic` et `com.nexus.search.semantic.lucene`, au plancher de la règle d'écart. Même exigence. Vérifier : `./mvnw -B clean install` vert ; un plancher relevé localement à 1,00 le fait échouer en nommant le paquet, puis la modification est annulée.
- [ ] 3.3 Ajouter les cinq lignes au tableau « Niveau paquet et classe » et corriger la phrase qui parle de cinq paquets. Même exigence. Vérifier : `python3 scripts/release/coverage_floors.py` passe sur les rapports du build local.
- [ ] 3.4 Lancer `coverage_floors.py --platform` sur les deux jeux de rapports de 3.1. Même exigence. Vérifier : contrôle vert sur chaque plateforme.

## 4. Documentation durable

- [ ] 4.1 Mettre à jour `docs/developer/search-ranking.md`, section `search-quality-reference-corpus` : mesure avec départ, corpus du build, mise à jour de la référence, limites, vues. Ne citer le texte d'aucune requête. Vérifier : `bash .claude/scripts/contracts.sh`.
- [ ] 4.2 Mettre à jour `docs/developer/ci-and-supply-chain.md` (workflow, tableau des tests opt-in) et `docs/developer/reproduce-and-debug.md` (emplacement du job, diagramme), et recalculer les références `chemin:ligne` déplacées. Vérifier : `bash .claude/scripts/contracts.sh`.
- [ ] 4.3 Compléter `docs/developer/adapter-coverage-gates.md` : comportement vérifié et vue de la règle d'écart pour les dix paquets. Vérifier : `python3 scripts/release/coverage_floors.py --skip-reports`.
- [ ] 4.4 Préparer les lignes de `docs/developer/openspec-traceability.md` pour les exigences modifiées et ajoutées ; elles entrent dans la matrice à l'archivage. Vérifier : chaque scénario du delta a sa ligne et chaque test cité existe.

## 5. Validation finale

- [ ] 5.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés ; `coverage_floors.py` demande le build complet du module `core`
- [ ] 5.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [ ] 5.3 `bash .claude/scripts/contracts.sh`.
- [ ] 5.4 `archgate check --base HEAD`.

## Workflow follow-up

- Synchroniser les specs puis archiver le changement après la revue du projet, sur demande explicite.
