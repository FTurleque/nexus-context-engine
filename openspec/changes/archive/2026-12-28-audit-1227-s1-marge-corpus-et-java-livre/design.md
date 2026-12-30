# Design

**Profil :** court (changement d'outillage). Une vue montre où vit la version de Java, car c'est la frontière que ce change crée.

## Contexte

- [Existant vérifié] `RealSemanticBenchmarkCorpus.fullCorpusFiles` filtre par extension, par `FULL_EXCLUDED_PREFIXES` et par le segment `/src/test/`. `embeddingChars` compte au plus 12 000 caractères par fichier.
- [Existant vérifié] Le contrôle `toolchain` ne lit que `linux-reactor`, `build-sbom` et leur référence `windows-gate` (`scripts/release/workflow_hygiene.py`, `TOOLCHAIN_JOBS`).
- [Existant vérifié] `scripts/release/build-windows-distribution.ps1` tire le runtime livré du JDK désigné par `JAVA_HOME`. Le JDK de `windows-installer.yml` est donc le Java livré sous Windows.
- [Existant vérifié] `docker-distribution.yml` reconstruit aussi l'image de repli depuis `Dockerfile.runtime` ; l'installateur embarque ce fichier.
- [Existant vérifié] L'enforcer applique déjà `requireUpperBoundDeps` (`pom.xml`, exécution `enforce-nexus-toolchain`).

## Objectifs / Hors objectifs

**Objectifs :** rendre au moins 5 % de marge au corpus, livrer la version de Java déclarée et faire échouer un contrôle quand une référence diverge ou vieillit.

**Hors objectifs :** réduire la durée de la qualification réelle, ou automatiser la montée de Java.

## Composants et responsabilités

### Marge du corpus

Mesure au HEAD `f9262740`, avec les règles de `RealSemanticBenchmarkCorpus`. Cinq pour cent de marge demandent 2 755 000 caractères au plus, donc au moins 144 489 retirés.

| Option | Fichiers | Retirés | Total | Marge | Chemins pertinents perdus |
|---|---|---|---|---|---|
| Aucune | 0 | 0 | 2 899 489 | 0,02 % | 0 |
| Contrats `scripts/release/*_contracts.py` | 10 | 59 876 | 2 839 613 | 2,08 % | 0 |
| Outillage `.claude/` | 34 | 76 002 | 2 823 487 | 2,64 % | 0 |
| Règles `docs/architecture/adr/*.rules.ts` | 25 | 179 806 | 2 719 683 | 6,22 % | 0 |
| **Règles et contrats (retenue)** | **35** | **239 682** | **2 659 807** | **8,28 %** | **0** |
| Specs `openspec/specs/` | 49 | 262 573 | 2 636 916 | 9,07 % | 0 |

- [Décision] Écarter les règles d'ADR et les contrats de CI. Ce sont des tests : ils cherchent une violation et échouent. BE-0091 permet d'exclure les sources de test, et les fixtures et tests de `scripts/` le sont déjà. Le corpus `pr` n'a jamais contenu les règles d'ADR.
- [Décision] Écarter les règles seules donnerait 6,22 %. Les deux ensemble laissent la place aux changes suivants de l'audit.
- [Écart] Exclure `openspec/specs/` rendrait davantage. Ce choix a déjà été fait puis annulé le 18/12/2026 (commit `c095b40e`), et le plafond a été relevé pour garder les specs (`b8a03a10`). Le reprendre contredirait une décision récente.
- [Décision] Relever le plafond est écarté : BE-0091 l'interdit sans mesure de débit.
- [Décision] BE-0099 porte l'exclusion, dans la ligne des catégories de BE-0091 ; BE-0097 ne fixe que les langages et les segments. Si la mesure `full` passe sous un seuil, l'exclusion est retirée et la question revient à BE-0091.

### Version de Java

- [Décision] `config/tool-integrity.properties` porte deux clés : `java.runtime.version=21.0.13.1+2-LTS`, la version réelle, et `java.setup-java.version=21.0.13+100000002.0.LTS`, le nom qu'attend `actions/setup-java`. Adoptium publie les deux ; la seconde ne se calcule pas depuis la première.
- [Décision] Le tag d'image se déduit de la première : `-LTS` retiré, `+` remplacé par `_`. Le contrat compare le tag jusqu'à `-jre-`.
- [Décision] Le digest reste dans les Dockerfiles. Relevé du 28/12/2026 : Adoptium publie `21.0.13.1+2-LTS` (semver `21.0.13+100000002.0.LTS`) comme dernière Temurin 21 ; `docker buildx imagetools inspect eclipse-temurin:21.0.13.1_2-jre-ubi10-minimal` rend `sha256:2154870d112bfbc361a06abfa59dca0a3b82a7cc397f8998e170aef54be8ce81`.
- [Décision] Nouvelle sous-commande `java-runtime` de `workflow_hygiene.py` pour les workflows et les Dockerfiles, et `java-upstream` pour la comparaison en ligne. `toolchain` ne change pas.
- [Décision] Une PR Dependabot sur l'image fera donc échouer le contrat tant que les deux clés et les workflows ne suivent pas. C'est voulu : elle signale, et la procédure du skill complète la montée. Une PR qui ne change que le digest d'un même tag doit toucher les deux Dockerfiles.

Organigramme : quel contrôle lit la version de Java, et où ? Exigences `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée`, `› Les livrables qualifiés exécutent la version Java déclarée`, `› Un contrôle hebdomadaire signale un Java 21 dépassé` et `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré`.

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
        IMG["docker-distribution.yml : image"]
        WIN["build-windows-distribution.ps1 : runtime"]
    end
    WF["java-version 21 de .github/workflows"] --> JR
    DF["FROM de packaging/docker"] --> JR
    DECL --> JR
    DECL --> JU
    API["API Adoptium"] --> JU
    DECL --> IMG
    DECL --> WIN
    JR -- divergence --> KO["échec : fichier et ligne"]
    JU -- version dépassée --> KO2["run rouge : deux versions"]
    IMG -- version différente --> KO3["échec avant export"]
    WIN -- version différente --> KO3
```

La déclaration est lue partout et recopiée nulle part sans contrôle. Le contrôle local prouve l'accord des textes, celui des livrables prouve le Java réellement embarqué.

### SLF4J

- [Décision] `slf4j.version` passe à 2.0.20 et gère les deux artefacts, avant les BOM. `requireUpperBoundDeps` fait alors échouer le build dès qu'une dépendance demande une API plus récente ; aucun contrôle nouveau n'est nécessaire.
- [Décision] Écarté : gérer seulement le fournisseur et relire l'arbre à chaque montée. C'est ce qui a échoué.

## Modèle de domaine et invariants

Non applicable : aucune classe de production ne change.

## Traitements et interactions

Non applicable : aucun échange entre composants de NEXUS ne change.

## États et transitions

Non applicable : aucun cycle de vie n'est touché.

## Contrats d'interface

`workflow_hygiene.py java-runtime <workflows> <actions>` et `java-upstream` sortent en 0 ou en 1, avec `fichier:ligne: message`. Une source en ligne indisponible sort en 2, comme `paths` hors d'un dépôt Git.

## Persistance et intégrité

Non applicable : ni migration ni index.

## Transactions, concurrence et idempotence

Non applicable : contrôles en lecture seule.

## Sécurité et isolation

- `java-upstream` n'envoie qu'une requête de lecture publique, sans donnée du dépôt.

## Erreurs et reprise

Une version introuvable pour `setup-java` fait échouer l'étape : revenir à la version précédente dans la même PR, sans version flottante.

## Observabilité

Le build affiche une ligne de marge du corpus. Le contrôle hebdomadaire rouge apparaît dans les runs GitHub Actions du mainteneur.

## Performance et mesure

- La montée de Java peut déplacer une mesure. Les bancs obligatoires tournent sur la PR avec leurs seuils actuels ; un dépassement s'analyse, il ne se corrige pas en relevant le seuil.
- Un corpus plus petit de 58 000 tokens environ (4,13 caractères par token, `docs/developer/semantic-search.md`) raccourcit la qualification.

## Compatibilité, migration et retour arrière

Le bytecode reste en Java 21 (GEN-0002). Retour arrière : annuler le commit du groupe concerné. Les groupes 1, 2 et 4 sont indépendants ; le groupe 3 suit le groupe 2.

## Décisions

Les décisions sont dans « Composants et responsabilités ». BE-0099 porte l'exclusion du corpus ; BE-0091, BE-0097, GEN-0002 et ARCH-0093 gardent leur sens.

## Risques / Compromis

- [Risque] Retirer 239 682 caractères de distracteurs embellit la mesure → comparer les trois métriques au dernier run `full`, sans changer de seuil.
- [Risque] La marge de 8,28 % s'use à son tour → la ligne affichée la montre à chaque build.
- [Risque] Le tag Docker est réécrit quand sa base est mise à jour → le digest fait foi et se relève le jour de la montée.
- [Risque] Le gate Trivy n'a pas arrêté la 0.3.1 → le contrôle hebdomadaire ne dépend pas de lui.
- [Risque] Un run planifié rouge passe inaperçu → `/nx-health` lit déjà les runs de `main`.

## Stratégie de vérification

`RealSemanticBenchmarkCorpusTest`, fixtures de `scripts/release/fixtures/workflow-hygiene/`, runs CI de la PR, puis run `full`. Chaque contrôle nouveau est d'abord vu en échec sur sa fixture.

## Traçabilité

La dernière colonne nomme la preuve : test automatique, essai local, ou lecture que seule la fusion permet.

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `build-reproducibility › L'API SLF4J et son fournisseur ont la même version` | Versions résolues | SLF4J | 4.1 | essai local : `dependency:tree`, 2.0.20 pour les deux artefacts |
| `build-reproducibility › L'API SLF4J et son fournisseur ont la même version` | API plus récente exigée | SLF4J | 4.2 | essai local : `validate` échoue avec 2.0.18 en nommant `org.slf4j:slf4j-api` |
| `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` | Version flottante | Organigramme | 2.2 | `scripts/release/fixtures/workflow-hygiene/java-runtime/floating.yml`, lue par `test-operational-doc-contracts.sh` |
| `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` | Montée partielle | Organigramme | 2.2 | `scripts/release/fixtures/workflow-hygiene/java-runtime/partial.yml`, lue par `test-operational-doc-contracts.sh` |
| `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` | Valeur illisible | Organigramme | 2.2 | `scripts/release/fixtures/workflow-hygiene/java-runtime/expression.yml`, `version-file.yml`, lue par `test-operational-doc-contracts.sh` |
| `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` | Autre version majeure | Organigramme | 2.2 | `scripts/release/fixtures/workflow-hygiene/java-runtime/valid-with-java-24.yml`, lue par `test-operational-doc-contracts.sh` |
| `ci-workflow-tooling › Chaque étape Java 21 des workflows utilise la version Java déclarée` | Workflows du dépôt | Organigramme | 2.4 | `java-runtime` sur le dépôt, dans `test-operational-doc-contracts.sh` |
| `ci-workflow-tooling › Les livrables qualifiés exécutent la version Java déclarée` | Image Docker | Organigramme | 2.5 | essai local de `verify-image-java.sh` sur les deux images ; `docker-distribution.yml` à chaque run |
| `ci-workflow-tooling › Les livrables qualifiés exécutent la version Java déclarée` | Distribution Windows | Organigramme | 2.6 | `scripts/tests/Test-NexusScript.ps1` ; essai local de `build-windows-distribution.ps1`, variable de CI simulée |
| `ci-workflow-tooling › Les livrables qualifiés exécutent la version Java déclarée` | Java embarqué différent | Organigramme | 2.5 | `docker` factice dans `test-tool-integrity-anchors.sh` ; `Test-NexusScript.ps1` ; essais locaux image et Windows |
| `ci-workflow-tooling › Un contrôle hebdomadaire signale un Java 21 dépassé` | Version à jour | Organigramme | 3.3 | `scripts/release/fixtures/workflow-hygiene/java-runtime/upstream/published.json`, lue par `test-tool-integrity-anchors.sh` |
| `ci-workflow-tooling › Un contrôle hebdomadaire signale un Java 21 dépassé` | Version dépassée | Organigramme | 3.3 | `scripts/release/fixtures/workflow-hygiene/java-runtime/outdated/`, lue par `test-tool-integrity-anchors.sh` |
| `ci-workflow-tooling › Un contrôle hebdomadaire signale un Java 21 dépassé` | Source indisponible | Organigramme | 3.3 | `scripts/release/fixtures/workflow-hygiene/java-runtime/upstream/unreadable.json`, `empty.json` et proxy local fermé, lus par `test-tool-integrity-anchors.sh` |
| `container-image-hardening › Les images de base sont écrites en clair dans FROM` | Image passée par un ARG | Version de Java | 2.3, 3.1 | `scripts/tests/test_contract_modules.py`, `test_image_from_a_variable_is_named_with_its_line` |
| `container-image-hardening › Les images de base sont écrites en clair dans FROM` | Digest absent | Version de Java | 2.3, 3.1 | `scripts/tests/test_contract_modules.py`, `test_image_without_digest_is_named_with_its_line` |
| `container-image-hardening › Les images de base sont écrites en clair dans FROM` | Dockerfiles du dépôt | Version de Java | 2.3, 3.1 | `docker_contracts.py` ; `scripts/tests/test_contract_modules.py`, `test_repository_files_pass` |
| `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré` | Correspondance entre version et tag | Organigramme | 2.2, 2.3 | `scripts/release/fixtures/workflow-hygiene/java-runtime/valid/`, lue par `test-operational-doc-contracts.sh` |
| `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré` | Tag d'une autre version | Organigramme | 2.2, 2.3 | `scripts/release/fixtures/workflow-hygiene/java-runtime/other-tag/`, lue par `test-operational-doc-contracts.sh` |
| `container-image-hardening › Les deux Dockerfiles partent de l'image du Java déclaré` | Un seul Dockerfile monté | Organigramme | 2.2, 2.3 | `scripts/release/fixtures/workflow-hygiene/java-runtime/one-dockerfile/`, `other-digest/`, lue par `test-operational-doc-contracts.sh` |
| `repository-security-settings › Dependabot suit les images de base dans la ligne Java 21` | Configuration du dépôt | Version de Java | 3.2 | `docker_contracts.py` ; `scripts/tests/test_contract_modules.py`, `test_repository_files_pass` |
| `repository-security-settings › Dependabot suit les images de base dans la ligne Java 21` | Exclusion retirée | Version de Java | 3.2 | `scripts/tests/test_contract_modules.py`, `test_dependabot_without_the_major_exclusion_is_refused` |
| `semantic-search-qualification › Le corpus complet laisse de côté les sources de contrôle` | Règle d'un ADR | Marge du corpus | 1.1, 1.2 | `RealSemanticBenchmarkCorpusTest.fullCorpusDropsControlSourcesAndKeepsTheirNeighbours` |
| `semantic-search-qualification › Le corpus complet laisse de côté les sources de contrôle` | Contrat de CI | Marge du corpus | 1.1, 1.2 | `RealSemanticBenchmarkCorpusTest.fullCorpusDropsControlSourcesAndKeepsTheirNeighbours` |
| `semantic-search-qualification › Le corpus complet laisse de côté les sources de contrôle` | Chemin pertinent exclu | Marge du corpus | 1.2 | `RealSemanticBenchmarkCorpusTest.repositoryFullCorpusContainsEveryRelevantPathAndStaysWithinEmbeddingBudget` ; `RealSemanticBenchmarkCorpusTest.materializedFullCorpusCopiesSelectedFilesAndRefusesAMissingRelevantPath` |
| `semantic-search-qualification › Le volume du corpus complet est borné et sa marge affichée à chaque build` | Volume au plafond | Marge du corpus | 1.3 | `RealSemanticBenchmarkCorpusTest.fullEmbeddingBudgetAcceptsTheLimitAndRefusesOneCharacterMore` ; `RealSemanticBenchmarkCorpusTest.budgetReportGivesVolumeLimitAndMarginInCharactersAndPercent` |
| `semantic-search-qualification › Le volume du corpus complet est borné et sa marge affichée à chaque build` | Volume au-dessus du plafond | Marge du corpus | 1.3 | `RealSemanticBenchmarkCorpusTest.fullEmbeddingBudgetAcceptsTheLimitAndRefusesOneCharacterMore` |
| `semantic-search-qualification › Le volume du corpus complet est borné et sa marge affichée à chaque build` | Marge visible sur un build vert | Marge du corpus | 1.3 | `RealSemanticBenchmarkCorpusTest.budgetReportGivesVolumeLimitAndMarginInCharactersAndPercent` ; ligne `Corpus full` du build |

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- BE-0099 porte l'exclusion des sources de contrôle du corpus `full`.
- Vérifications d'après fusion : run sémantique `full` de `main`, bancs sur `ubuntu-24.04`, lancement manuel de `java-upstream`, journal Dependabot de l'écosystème `docker`.
- Images d'essai : étiquetées avec le préfixe Docker du change, puis retirées.
