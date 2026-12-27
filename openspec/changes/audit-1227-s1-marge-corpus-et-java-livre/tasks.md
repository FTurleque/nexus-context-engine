# Tasks

`TEST(<classes>)` désigne `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

Le groupe 1 se livre dans sa propre PR, avant tout autre change de l'audit.

## 1. Marge du corpus sémantique (AUD-TST-04)

- [ ] 1.1 Dans `RealSemanticBenchmarkCorpusTest`, ajouter aux tests du corpus `full` une règle `*.rules.ts` à côté de son ADR, un contrat `*_contracts.py` et `workflow_hygiene.py` ; couvre `semantic-search-qualification › Le corpus complet laisse de côté les sources de contrôle` ; vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` échoue sur les deux exclusions avant 1.2
- [ ] 1.2 Dans `RealSemanticBenchmarkCorpus`, exclure du corpus `full` les suffixes `.rules.ts` et `_contracts.py`, et mettre à jour la Javadoc de la classe et du plafond ; couvre la même exigence ; vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` vert, chemins pertinents présents, marge d'au moins 5 %
- [ ] 1.3 Afficher le volume, le plafond et la marge dans le test du dépôt, avant l'assertion, et les ajouter au message d'échec ; tester N, N+1 et le texte affiché ; couvre `› Le volume du corpus complet est borné et sa marge affichée à chaque build` ; vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` vert et ligne de marge visible dans sa sortie
- [ ] 1.4 Mettre à jour la liste des exclusions et le budget dans `docs/developer/semantic-search.md` ; couvre les deux exigences ; vérifier : `bash .claude/scripts/contracts.sh`
- [ ] 1.5 Lancer la qualification réelle `full` sur la branche (`workflow_dispatch`, `corpus=full`) et comparer `recallAt3`, `hitAt3` et `mrrAt3` au dernier run `full` de `main` ; vérifier : run vert, valeurs et numéros des deux runs consignés dans `design.md`

## 2. Java livré et qualifié (AUD-DEP-01, AUD-DEP-03)

- [ ] 2.1 Relire la dernière version Temurin 21 auprès d'Adoptium et relever le digest de l'image `eclipse-temurin:<version>-jre-ubi10-minimal` avec `docker buildx imagetools inspect` ; vérifier : version au moins égale à 21.0.13.1+2, digest identique à celui de Docker Hub, date du relevé consignée dans `design.md`
- [ ] 2.2 Ajouter la sous-commande `java-runtime` à `scripts/release/workflow_hygiene.py`, ses fixtures (version flottante, montée partielle, valeur illisible, Java 24, tag d'une autre version, un seul Dockerfile monté, cas valide) et son appel dans `scripts/release/test-operational-doc-contracts.sh` ; couvre `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` et `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré` ; vérifier : chaque fixture est rejetée avec son message, le cas valide accepté, et le dépôt non monté signalé
- [ ] 2.3 Déclarer `java.runtime.version` et `java.setup-java.version` dans `config/tool-integrity.properties`, puis remplacer les `ARG` d'image des deux Dockerfiles par des `FROM` littéraux à la version déclarée, commentaire de `Dockerfile.runtime` compris ; couvre `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré` ; vérifier : `bash scripts/release/test-tool-integrity-anchors.sh`, puis `docker build` des deux fichiers
- [ ] 2.4 Passer à la version déclarée les 13 étapes `'21'` et les étapes déjà épinglées de `.github/workflows/`, sans toucher aux étapes Java 24 ; couvre `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` ; vérifier : `python scripts/release/workflow_hygiene.py java-runtime .github/workflows .github/actions` rend 0 et un nombre d'étapes supérieur à zéro
- [ ] 2.5 Vérifier dans `docker-distribution.yml` la version de Java de l'image qualifiée et de l'image de repli, avant l'export ; couvre `› Les livrables qualifiés exécutent la version Java déclarée` ; vérifier : run vert de la PR, et échec constaté en local avec une version attendue modifiée
- [ ] 2.6 Vérifier dans `scripts/release/build-windows-distribution.ps1` la version du runtime embarqué quand le script tourne en CI ; un build du poste avec un autre JDK reste possible et affiche un avertissement ; couvre la même exigence ; vérifier : run vert de `windows-installer.yml`, version lue dans son journal
- [ ] 2.7 Relire les bancs lancés par la PR (`scale-benchmark.yml` et ceux de `.github/workflows/` touchés) ; vérifier : runs verts sur le nouveau Java, seuils inchangés dans le diff

## 3. Surveillance du Java embarqué (AUD-DEP-02)

- [ ] 3.1 Refuser toute image externe qui n'est pas écrite en clair avec son digest dans `scripts/release/docker_contracts.py` ; couvre `container-image-hardening › Les images de base sont écrites en clair dans FROM` ; vérifier : le contrat rejette une variable et un digest absent, et accepte les trois images du dépôt
- [ ] 3.2 Ajouter à l'entrée `docker` de `.github/dependabot.yml` l'exclusion des montées majeures de `eclipse-temurin`, contrôlée par `docker_contracts.py` ; couvre `repository-security-settings › Dependabot suit les images de base dans la ligne Java 21` ; vérifier : contrat vert, puis rouge sur une copie sans l'exclusion
- [ ] 3.3 Ajouter la sous-commande `java-upstream` et ses réponses enregistrées (à jour, dépassée, illisible) à `test-tool-integrity-anchors.sh` ; couvre `ci-workflow-tooling › Un contrôle hebdomadaire signale un Java 21 dépassé` ; vérifier : codes 0, 1 et 2 avec leurs messages
- [ ] 3.4 Ajouter à `.github/workflows/action-pin-upstream.yml` un job `java-upstream`, exécuté sur la planification et `workflow_dispatch` seulement ; couvre la même exigence ; vérifier : lancement manuel vert, et job sauté dans le run de la PR
- [ ] 3.5 Mainteneur : après la fusion, lire le journal Dependabot de l'écosystème `docker` ; couvre le scénario « Images reconnues » ; vérifier : `eclipse-temurin` et `maven` y figurent, date consignée dans `design.md`

## 4. Version SLF4J (AUD-DEP-04)

- [ ] 4.1 Passer `slf4j.version` à 2.0.20 et gérer `slf4j-api` et `slf4j-jdk14` par cette propriété dans le `dependencyManagement` de `pom.xml`, avant les BOM ; couvre `build-reproducibility › L'API SLF4J et son fournisseur ont la même version` ; vérifier : `./mvnw -B -ntp dependency:tree -Dincludes=org.slf4j` donne la même version aux deux artefacts dans `core` et `adapters/mcp-java`, et `slf4j-jdk14` absent de `adapters/rest-quarkus`
- [ ] 4.2 Prouver l'échec : mettre temporairement 2.0.18 pour les deux artefacts ; couvre le scénario « API plus récente exigée » ; vérifier : `./mvnw -B -ntp validate` échoue en nommant `org.slf4j:slf4j-api`, puis l'essai est annulé
- [ ] 4.3 Vérifier les journaux des deux JAR et les notices ; vérifier : `TEST(NexusCliLogLevelProcessTest)` vert et `target/licenses/THIRD_PARTY_NOTICES.txt` ne change que de version SLF4J

## 5. Documentation durable

- [ ] 5.1 Mettre à jour `docs/developer/ci-and-supply-chain.md` : version de Java, contrôles `java-runtime` et `java-upstream`, organigramme du design, sections OpenSpec `ci-workflow-tooling`, `container-image-hardening` et `build-reproducibility` ; vérifier : `bash .claude/scripts/contracts.sh` et `scripts/openspec/check-mermaid.mjs`
- [ ] 5.2 Mettre à jour la version de Java dans `README.md` et le suivi Dependabot dans la section `repository-security-settings` de `docs/developer/branch-governance.md` ; vérifier : `git grep -n "21\.0\.12" -- README.md docs/developer .github packaging` ne rend plus que des relevés datés
- [ ] 5.3 Ajouter au skill `.claude/skills/nexus-dependency-bump/SKILL.md` une section « JDK livré » : source Adoptium, deux clés, tag et digest, versions d'urgence en `.N`, reprise d'une PR Dependabot ; vérifier : les commandes de la section ont été rejouées
- [ ] 5.4 Ajouter à `docs/developer/openspec-traceability.md` une ligne par scénario des cinq deltas, lors de la synchronisation des specs ; vérifier : `bash scripts/release/test-openspec-doc-contracts.sh`

## 6. Validation complète

- [ ] 6.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows) ; vérifier : `BUILD SUCCESS`, décomptes de tests consignés, sautés compris
- [ ] 6.2 `scripts/self-smoke.ps1` ; vérifier : sortie sans erreur sur le même HEAD
- [ ] 6.3 `bash .claude/scripts/contracts.sh` ; vérifier : code 0
- [ ] 6.4 `archgate check --base HEAD` ; vérifier : aucune violation
- [ ] 6.5 Mettre à jour le statut d'AUD-TST-04, AUD-DEP-01, AUD-DEP-02, AUD-DEP-03 et AUD-DEP-04 dans `docs/project/audits/2026-12-27/findings.json` et `findings.md`, une fois l'audit fusionné dans `main` ; vérifier : les deux fichiers donnent le même statut et citent la PR

## Workflow follow-up

- Synchroniser les specs puis archiver le changement, sur demande explicite du mainteneur.
- AUD-DEP-01 n'est fermé pour les utilisateurs qu'à la publication de la 0.4.0 (change `version-0-4-0`).
