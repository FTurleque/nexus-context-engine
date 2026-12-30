---
paths:
  - ".github/**"
  - "scripts/**"
  - "mvnw"
  - "mvnw.cmd"
  - ".mvn/**"
  - "config/**"
  - "packaging/**"
---

# CI, scripts et supply-chain

- Les actions GitHub sont épinglées par SHA complet avec la version en commentaire (`uses: owner/action@<sha> # vX.Y.Z`), une seule version majeure par action. Un input de workflow n'entre dans un bloc `run:` que par `env:` ; tout job avec `runs-on:` a un `timeout-minutes` ; les benchmarks tournent sur `ubuntu-24.04`/`windows-2025`. Jobs en block mapping, clés non citées, `run:` multiligne en bloc `|`. Tout `actions/checkout` porte `persist-credentials: false` ; `github.actor`, les sorties d'étape et les champs de `github.event.pull_request` entrent dans un bloc `run:` par `env:` ; `linux-reactor` et `build-sbom` tournent sur `ubuntu-24.04` et le JDK de `windows-gate` ; chaque `java-version` 21 est `java.setup-java.version` de `config/tool-integrity.properties` ; les filtres `paths` de `docker-distribution.yml` couvrent le wrapper Maven et son ancre. Contrôles : `scripts/release/workflow_hygiene.py` (workflows et `.github/actions/*/action.yml`).
- Les scripts PowerShell actifs importent `scripts/lib/NexusScript.psm1` et appellent Maven par `Invoke-Maven` ; `scripts/archive/` n'est pas maintenu.
- `github/codeql-action/init` et `github/codeql-action/analyze` doivent toujours avoir **la même version** ; sinon l'analyse échoue (« Loaded a configuration file for version … »).
- Les outils téléchargés (Maven, JDT LS, runtime Ollama, Archgate) sont vérifiés contre `config/tool-integrity.properties`. Les wrappers `mvnw`/`mvnw.cmd` sont durcis : ne jamais les remplacer par les scripts Apache standards (piège Dependabot). Procédure : skill `nexus-dependency-bump`.
- Un job qui lance Maven sur le runner appelle `./.github/actions/maven-wrapper-cache` après `setup-java` (archive en cache, revérifiée contre l'ancre SHA-512) ; un job non obligatoire ajoute `./.github/actions/maven-dependency-cache` (`~/.m2/repository`), interdit aux checks obligatoires et à l'installateur Windows. Face à un HTTP 429 de Maven Central, ces builds comptent sur les reprises de `mvnw`, `mvnw.cmd` et `.mvn/maven.config` : ne pas les raccourcir.
- Fins de ligne : `*.sh` et `mvnw` en LF (`.gitattributes`) ; `*.cmd`/`*.ps1` doivent rester en CRLF dans la copie de travail Windows. `sed -i` sous Git Bash retire les CR et casse les labels `cmd` (`GOTO`) : utiliser l'outil Edit ou `perl -pi`.
- Les scripts de contrat bash appellent `python3`, absent sous Windows : passer par `bash .claude/scripts/contracts.sh` qui fournit un shim.
- La documentation cite un contrat par sa fonction ou sa constante, et un workflow par le nom du job ou de l'étape. Des citations `chemin:ligne` restent, y compris sous forme abrégée (`:360-399`) : ajouter un nouveau bloc de contrat en fin de script, et après toute insertion ou suppression de lignes, recalculer celles de la documentation courante (`git grep -n "<fichier>:"`).
- L'image Docker est construite une fois, qualifiée, puis publiée sans rebuild ; les tags version/SHA sont immuables.
- Dependabot cible `main`. Les checks obligatoires de `main` : `Windows gate`, `Linux reactor Maven build`, `CodeQL Java analysis`, `OSV new-vulnerability delta gate / osv-scan`, `Build aggregate reactor SBOM`, `OSV aggregate SBOM vulnerability gate / osv-scan`, `SonarCloud Code Analysis` et `Hermetic scale benchmark`. Ce dernier est produit sur toute PR : la liste des chemins surveillés est `WATCHED_PATHS` dans `scale-benchmark.yml`, reprise à l'identique par le filtre push de `main-push-scale-benchmark.yml` (contrat `test-operational-doc-contracts.sh`).
