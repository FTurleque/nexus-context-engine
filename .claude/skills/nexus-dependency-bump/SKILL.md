---
name: nexus-dependency-bump
description: Monter une dépendance, un outil épinglé ou une action GitHub dans NEXUS sans casser les ancres d'intégrité ni les contrats documentaires — propriétés Maven du pom, wrapper Maven, Quarkus et SDK MCP, actions épinglées par SHA, CodeQL, marketplaces de plugins Claude Code. Utiliser pour une montée de version manuelle ou pour corriger une PR Dependabot.
argument-hint: "<dépendance> <version>"
---

# Montée de version NEXUS

## Propriété Maven (`pom.xml`)

1. Modifier la propriété `<x.version>` du pom parent.
2. Rechercher la version dans la doc courante : `git grep -n "<ancienne>" -- README.md docs ':!docs/project/audits' ':!docs/project/history'`.
3. Quarkus / SDK MCP : la version est documentée dans `docs/developer/README.md`, `docs/developer/architecture-implementation.md`, `docs/developer/rest-api.md` et vérifiée par `scripts/release/test-operational-doc-contracts.sh`.
4. Quarkus : lire la liste des versions publiées, pas seulement `<latest>`, et prendre la version d'urgence la plus haute (suffixe `.N`, comme `4.0.2.1`) de la ligne visée. `<latest>` et Dependabot peuvent l'ignorer :
   ```bash
   curl -sf https://repo.maven.apache.org/maven2/io/quarkus/platform/quarkus-bom/maven-metadata.xml | grep '<version>'
   ```
   Lire son annonce sur <https://quarkus.io/blog/>, puis revoir les exclusions de `requireUpperBoundDeps` et les planchers gérés au-dessus du BOM (Jackson, `reactor-core`).
5. `bash .claude/scripts/contracts.sh`, puis validation complète (skill `nexus-validate`).

## Plugin Maven

- Chaque plugin du build a sa propriété de version dans le pom parent et son entrée de `pluginManagement`, y compris les plugins du cycle de vie (`maven.clean-plugin.version`, `maven.resources-plugin.version`, `maven.jar-plugin.version`, `maven.install-plugin.version`, `maven.deploy-plugin.version`, `maven.site-plugin.version`). Un nouveau plugin sans version fait échouer `requirePluginVersions` : ajouter sa propriété et son entrée plutôt qu'une version en ligne dans un module.
- Ne retenir que des versions stables (pas de `-beta`, `-M`, `-alpha` ni `-rc`), vérifiées sur Maven Central (`maven-metadata.xml` du plugin).
- Monter `maven-enforcer-plugin` ne doit pas assouplir `requireMavenVersion`, qui suit la version du wrapper.

## Échec `requireUpperBoundDeps`

L'enforcer nomme la dépendance et chaque chemin qui la résout (« Require upper bound dependencies error for g:a:v »). Une montée de dépendance ou du BOM Quarkus peut le déclencher ; l'échec est voulu.

1. Lire les chemins : la version retenue est souvent imposée par un BOM (« version managed from »).
2. Correction préférée : gérer la dépendance dans `dependencyManagement` du pom parent à la version la plus haute exigée, par la propriété existante quand elle existe (exemple : `jna` suit `jna.version` avec `jna-platform`).
3. Si la version est fixée par le BOM Quarkus et qu'aucun correctif de sécurité n'est en jeu, ajouter une exclusion à `requireUpperBoundDeps`, avec sa justification (versions en présence) dans le commentaire du pom. À chaque montée de `quarkus.platform.version`, retirer les exclusions devenues inutiles.
4. Vérifier que `target/licenses/THIRD_PARTY_NOTICES.txt` ne change que de la version attendue.

## Licence hors liste blanche

`failOnBlacklist=true` sur `aggregate-third-party-notices` refuse une dépendance livrée dont aucune licence ne figure dans `includedLicenses` (message « There are N forbidden licenses used »).

- Libellé différent d'une licence déjà acceptée : l'ajouter comme variante dans l'entrée `licenseMerges` correspondante (libellé normalisé en premier).
- Licence nouvelle : décision revue. Ne l'ajouter à `includedLicenses` que si elle est permissive ou faiblement réciproque et compatible avec la licence propriétaire du produit ; sinon, refuser la dépendance.

## Wrapper Maven

Les wrappers `mvnw`/`mvnw.cmd` sont **durcis** (ancre SHA-512 versionnée, vérification du cache extrait par `scripts/release/ToolArchiveVerifier.java`). Dependabot les remplace par les scripts Apache standards : ne jamais merger cette version.

1. Récupérer et vérifier l'archive officielle :
   ```bash
   U=https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/<v>/apache-maven-<v>-bin.zip
   curl -sfSLO "$U" && curl -sfSL "$U.sha512"; sha512sum apache-maven-<v>-bin.zip
   ```
   Les deux empreintes doivent être identiques.
2. Remplacer la version dans : `mvnw` (`MAVEN_VERSION="<v>"`), `mvnw.cmd` (`SET "MAVEN_VERSION=<v>"`), `.mvn/wrapper/maven-wrapper.properties`, `config/tool-integrity.properties` (`maven.<v>.sha512=<empreinte>`), `scripts/release/test-tool-integrity-anchors.sh` (regex échappée `maven\.<v>\.sha512`), `scripts/release/test-operational-doc-contracts.sh`, `scripts/validate-phase-6.ps1`, `packaging/docker/Dockerfile` (commentaire), doc courante (README, `docs/developer/*`, arc42, registre des risques). Ne pas réécrire `docs/project/audits/**` ni `docs/project/history/**`.
3. Préserver les CRLF de `mvnw.cmd` et des `.ps1` : outil Edit ou `perl -pi`, jamais `sed -i`.
4. `bash .claude/scripts/contracts.sh`, build complet via le nouveau wrapper (il télécharge et vérifie l'archive), self-smoke.
5. Ouvrir une PR dédiée, fermer la PR Dependabot en expliquant le remplacement.

## Action GitHub

- Pin par SHA complet + commentaire de version : `uses: owner/action@<sha40> # vX.Y.Z`.
- `github/codeql-action/init` et `github/codeql-action/analyze` : toujours ensemble à la même version (deux PR Dependabot séparées → combiner sur l'une, fermer l'autre).
- Vérifier que le nom des jobs portant des checks obligatoires ne change pas.
- Le workflow `Action pin upstream tags` (`.github/workflows/action-pin-upstream.yml`) compare chaque SHA au commit du tag amont de son commentaire ; en local : `python scripts/release/workflow_hygiene.py upstream .github/workflows .github/actions` (réseau).

## JDK livré

`config/tool-integrity.properties` porte `java.runtime.version` (version réelle) et `java.setup-java.version` (nom attendu par `actions/setup-java`). Un run rouge du job `java-upstream` (`Action pin upstream tags`) ou une PR Dependabot sur `eclipse-temurin` annonce une montée.

1. Lire les deux valeurs de la dernière version chez Adoptium, champs `openjdk_version` et `semver` ; ne jamais calculer l'une depuis l'autre :
   ```bash
   curl -sf 'https://api.adoptium.net/v3/info/release_versions?version=%5B21%2C22%29&release_type=ga&vendor=eclipse&sort_order=DESC&page_size=1'
   ```
   Une version d'urgence ajoute un composant `.N` (`21.0.13.1+2-LTS`) : prendre la plus haute, même si Dependabot propose le tag sans `.N`.
2. Relever le digest de l'index multi-architecture. Le tag est la version réelle sans `-LTS`, `+` remplacé par `_` ; il est réécrit quand sa base est mise à jour, donc relever le digest le jour de la montée :
   ```bash
   docker buildx imagetools inspect eclipse-temurin:21.0.13.1_2-jre-ubi10-minimal
   ```
3. Changer ensemble les deux clés, les `java-version` 21 de `.github/workflows/` et le `FROM` d'exécution de `packaging/docker/Dockerfile` et de `packaging/docker/Dockerfile.runtime` (même tag, même digest). Ne pas toucher aux étapes Java 24.
4. Contrôler, puis construire les deux images et lire leur Java :
   ```bash
   python scripts/release/workflow_hygiene.py java-runtime .github/workflows .github/actions
   python scripts/release/workflow_hygiene.py java-upstream
   bash scripts/release/verify-image-java.sh <image>
   ```
5. PR Dependabot sur ces images : elle ne change que les Dockerfiles et reste rouge. Reprendre sa version dans une PR qui suit les étapes 1 à 4. Si elle ne change que le digest d'un même tag, les deux Dockerfiles doivent le prendre ensemble.

## Archgate

Version `archgate.version` et ancre `archgate.<v>.linux-x64.sha256` dans `config/tool-integrity.properties`, à changer ensemble. Relever l'empreinte sur deux sources au moins : `gh release view v<v> -R archgate/cli --json assets` (champ `digest`) et le fichier `archgate-linux-x64.tar.gz.sha256` de la release, puis `sha256sum` sur l'archive téléchargée. Lancer `archgate check` avec la nouvelle version avant la PR.

## Marketplace de plugins Claude Code

`.claude/settings.json` épingle chaque marketplace par le SHA complet d'un commit relu (`ref`). Les plugins y sont en chemin relatif : ce SHA fixe aussi leurs hooks, qui s'exécutent sur le poste.

1. Relever la tête courante, puis cloner le marketplace sans extraire ses fichiers, dans un dossier temporaire :
   ```bash
   git ls-remote <url> HEAD
   git clone --no-checkout <url> <dossier-temporaire>
   ```
2. Lire le diff entre le SHA épinglé et le nouveau (`git diff <ancien> <nouveau>`), les hooks d'abord (`hooks/`, champ `hooks` des manifestes), puis les scripts qu'ils lancent, les commandes, les serveurs MCP, les réglages et les skills. Le marketplace `archgate` ne publie qu'un commit sans historique : si l'ancien SHA n'y existe plus, relire tout le contenu.
3. Un contenu suspect arrête la montée. Sinon, changer `ref` et citer dans la PR les deux SHA et ce que font les hooks.
4. Un plugin retiré du marketplace se retire de `enabledPlugins`.
5. `bash scripts/release/test-tool-integrity-anchors.sh` refuse un `ref` absent, mobile ou abrégé, et un plugin sans marketplace déclaré.

## Vulnérabilités

Monter `osv-scanner-action` exige d'aligner `docs/developer/ci-and-supply-chain.md` (contrat).

OSV (`osv-scanner`) et Trivy (job Docker) échouent sur une CVE High : identifier la version corrigée dans le rapport (`GHSA-…`, colonne « Fixed Version ») et prioriser cette montée avant les autres PR.
