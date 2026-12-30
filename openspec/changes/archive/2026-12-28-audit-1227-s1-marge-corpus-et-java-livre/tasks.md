# Tasks

`TEST(<classes>)` désigne `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Ce change passe avant tous les autres de la campagne.

## 1. Marge du corpus sémantique (AUD-TST-04)

- [x] 1.1 Dans `RealSemanticBenchmarkCorpusTest`, ajouter aux tests du corpus `full` une règle `*.rules.ts` à côté de son ADR, un contrat `*_contracts.py` et `workflow_hygiene.py` ; couvre `semantic-search-qualification › Le corpus complet laisse de côté les sources de contrôle` ; vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` échoue sur les deux exclusions avant 1.2
- [x] 1.2 Dans `RealSemanticBenchmarkCorpus`, exclure du corpus `full` les suffixes `.rules.ts` et `_contracts.py`, et mettre à jour la Javadoc de la classe et du plafond ; couvre la même exigence ; vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` vert, chemins pertinents présents, marge d'au moins 5 %
- [x] 1.3 Afficher le volume, le plafond et la marge dans le test du dépôt, avant l'assertion, et les ajouter au message d'échec ; tester N, N+1 et le texte affiché ; couvre `› Le volume du corpus complet est borné et sa marge affichée à chaque build` ; vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` vert et ligne de marge visible dans sa sortie
- [x] 1.4 Mettre à jour la liste des exclusions et le budget dans `docs/developer/semantic-search.md` ; couvre les deux exigences ; vérifier : `bash .claude/scripts/contracts.sh`

- [x] 1.6 Aligner la Javadoc et la page durable sur BE-0099 (exclusions par suffixe) ; vérifier : `archgate check --base HEAD`

## 2. Java livré et qualifié (AUD-DEP-01, AUD-DEP-03)

- [x] 2.1 Relire la dernière version Temurin 21 auprès d'Adoptium et relever le digest de l'image `eclipse-temurin:<version>-jre-ubi10-minimal` avec `docker buildx imagetools inspect` ; vérifier : version au moins égale à 21.0.13.1+2, digest identique à celui de Docker Hub, date du relevé consignée dans `design.md`
- [x] 2.2 Ajouter la sous-commande `java-runtime` à `scripts/release/workflow_hygiene.py`, ses fixtures (version flottante, montée partielle, valeur illisible, Java 24, tag d'une autre version, un seul Dockerfile monté, cas valide) et son appel dans `scripts/release/test-operational-doc-contracts.sh` ; couvre `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` et `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré` ; vérifier : chaque fixture est rejetée avec son message, le cas valide accepté, et le dépôt non monté signalé
- [x] 2.3 Déclarer `java.runtime.version` et `java.setup-java.version` dans `config/tool-integrity.properties`, puis remplacer les `ARG` d'image des deux Dockerfiles par des `FROM` littéraux à la version déclarée, commentaire de `Dockerfile.runtime` compris ; couvre `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré` ; vérifier : `bash scripts/release/test-tool-integrity-anchors.sh`, puis `docker build` des deux fichiers
- [x] 2.4 Passer à la version déclarée les 13 étapes `'21'` et les étapes déjà épinglées de `.github/workflows/`, sans toucher aux étapes Java 24 ; couvre `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` ; vérifier : `python scripts/release/workflow_hygiene.py java-runtime .github/workflows .github/actions` rend 0 et un nombre d'étapes supérieur à zéro
- [x] 2.5 Écrire dans un script de `scripts/release/` le contrôle de la version de Java d'une image, l'appeler dans `docker-distribution.yml` pour l'image qualifiée et l'image de repli, avant l'export ; couvre `› Les livrables qualifiés exécutent la version Java déclarée` ; vérifier : le script accepte les deux images construites en local et rejette une version attendue modifiée
- [x] 2.6 Vérifier dans `scripts/release/build-windows-distribution.ps1` la version du runtime embarqué quand le script tourne en CI ; un build du poste avec un autre JDK reste possible et affiche un avertissement ; couvre la même exigence ; vérifier : en local, variable de CI simulée, succès avec un JDK 21.0.13.1 et échec avec un JDK 21.0.12.1 ; écrire dans la page durable que ce contrôle porte sur la version, pas sur le fournisseur

## 3. Surveillance du Java embarqué (AUD-DEP-02)

- [x] 3.1 Refuser toute image externe qui n'est pas écrite en clair avec son digest dans `scripts/release/docker_contracts.py` ; couvre `container-image-hardening › Les images de base sont écrites en clair dans FROM` ; vérifier : le contrat rejette une variable et un digest absent, et accepte les trois images du dépôt
- [x] 3.2 Ajouter à l'entrée `docker` de `.github/dependabot.yml` l'exclusion des montées majeures de `eclipse-temurin`, contrôlée par `docker_contracts.py` ; couvre `repository-security-settings › Dependabot suit les images de base dans la ligne Java 21` ; vérifier : contrat vert, puis rouge sur une copie sans l'exclusion
- [x] 3.3 Ajouter la sous-commande `java-upstream` et ses réponses enregistrées (à jour, dépassée, illisible) à `test-tool-integrity-anchors.sh` ; couvre `ci-workflow-tooling › Un contrôle hebdomadaire signale un Java 21 dépassé` ; vérifier : codes 0, 1 et 2 avec leurs messages
- [x] 3.4 Ajouter à `.github/workflows/action-pin-upstream.yml` un job `java-upstream`, exécuté sur la planification et `workflow_dispatch` seulement ; couvre la même exigence ; vérifier : la sous-commande `java-upstream` réussit en local contre Adoptium, et un contrat lit la condition du job

## 4. Version SLF4J (AUD-DEP-04)

- [x] 4.1 Passer `slf4j.version` à 2.0.20 et gérer `slf4j-api` et `slf4j-jdk14` par cette propriété dans le `dependencyManagement` de `pom.xml`, avant les BOM ; couvre `build-reproducibility › L'API SLF4J et son fournisseur ont la même version` ; vérifier : `./mvnw -B -ntp dependency:tree -Dincludes=org.slf4j` donne la même version aux deux artefacts dans `core` et `adapters/mcp-java`, et `slf4j-jdk14` absent de `adapters/rest-quarkus`
- [x] 4.2 Prouver l'échec : mettre temporairement 2.0.18 pour les deux artefacts ; couvre le scénario « API plus récente exigée » ; vérifier : `./mvnw -B -ntp validate` échoue en nommant `org.slf4j:slf4j-api`, puis l'essai est annulé
- [x] 4.3 Vérifier les journaux des deux JAR et les notices ; vérifier : `TEST(NexusCliLogLevelProcessTest)` vert et `target/licenses/THIRD_PARTY_NOTICES.txt` ne change que de version SLF4J

## 5. Documentation durable

- [x] 5.1 Mettre à jour `docs/developer/ci-and-supply-chain.md` : version de Java, contrôles `java-runtime` et `java-upstream`, organigramme du design, sections OpenSpec `ci-workflow-tooling`, `container-image-hardening` et `build-reproducibility` ; vérifier : `bash .claude/scripts/contracts.sh` et `scripts/openspec/check-mermaid.mjs`
- [x] 5.2 Mettre à jour la version de Java dans `README.md` et le suivi Dependabot dans la section `repository-security-settings` de `docs/developer/branch-governance.md` ; vérifier : `git grep -n "21\.0\.12" -- README.md docs/developer .github packaging` ne rend plus que des relevés datés
- [x] 5.3 Ajouter au skill `.claude/skills/nexus-dependency-bump/SKILL.md` une section « JDK livré » : source Adoptium, deux clés, tag et digest, versions d'urgence en `.N`, reprise d'une PR Dependabot ; vérifier : les commandes de la section ont été rejouées
- [x] 5.4 Ajouter à `docs/developer/openspec-traceability.md` une ligne par scénario des cinq deltas, lors de la synchronisation des specs ; vérifier : `bash scripts/release/test-openspec-doc-contracts.sh`

## 6. Validation complète

- [x] 6.1 Le `./mvnw -B -ntp clean install` est lancé par le pilote sur la branche de campagne, il n'est pas prouvé ici ; cette case couvre les tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés
- [x] 6.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [x] 6.3 `bash .claude/scripts/contracts.sh` ; vérifier : code 0
- [x] 6.4 `archgate check --base HEAD` ; vérifier : aucune violation

## Workflow follow-up

- Synchroniser les specs puis archiver le changement, sur demande explicite du mainteneur.
- AUD-DEP-01 n'est fermé pour les utilisateurs qu'à la publication de la 0.4.0 (change `version-0-4-0`).
