# Gouvernance des branches

NEXUS intègre et publie depuis une seule branche ([GEN-0089](../architecture/adr/GEN-0089-integrer-et-publier-depuis-la-seule-branche-main.md)) :

```text
main     = branche d'intégration et source des releases
tag v*   = release, posée sur un SHA de main
```

Toute branche de travail part de `origin/main` et revient par une PR vers `main`. Aucune autre branche longue durée n'existe.

## Modèle de maintenance

NEXUS est actuellement maintenu par **un seul mainteneur**. Cette contrainte est une décision de projet, pas un défaut de gouvernance.

Tant que ce modèle n'est pas explicitement changé :

- aucune approbation humaine distincte du mainteneur n'est requise avant merge ;
- aucune règle ne doit être ajoutée uniquement pour simuler une revue à plusieurs personnes qui n'existe pas ;
- la barrière de confiance avant merge repose sur la pull request, les checks automatisés exact-head, l'interdiction des force-pushes/suppressions et la résolution des conversations lorsqu'il y en a ;
- les checks requis sont stricts : une PR doit être à jour avec `main` avant merge, et ses checks qualifient le HEAD qui combine la PR et `main` (voir [Méthode d'intégration](#méthode-dintégration--merge-commit-uniquement)).

Les audits NEXUS ne doivent donc pas remonter l'absence d'approbation humaine obligatoire comme vulnérabilité ou hardening résiduels sans changement explicite de cette politique.

## État GitHub effectif

Le ruleset repository actif `Protect main` (id 20503835) cible `~DEFAULT_BRANCH`, c'est-à-dire `main`.

Il impose actuellement :

- passage par pull request ;
- intégration par merge commit uniquement ;
- résolution des conversations de review ;
- interdiction de suppression ;
- interdiction des non-fast-forward / force pushes ;
- bypass `Repository admin` limité au mode `pull_request` ;
- checks requis en mode strict (`strict_required_status_checks_policy` à `true`) : la branche d'une PR doit être à jour avec `main` avant merge ;
- huit checks permanents requis :
  - `Windows gate` ;
  - `Linux reactor Maven build` ;
  - `CodeQL Java analysis` ;
  - `OSV new-vulnerability delta gate / osv-scan` ;
  - `Build aggregate reactor SBOM` ;
  - `OSV aggregate SBOM vulnerability gate / osv-scan` ;
  - `SonarCloud Code Analysis` ;
  - `Hermetic scale benchmark`.

`Hermetic scale benchmark` (`.github/workflows/scale-benchmark.yml`) est produit sur toute PR et conclut en succès sans mesurer lorsque la PR ne touche aucun chemin surveillé (voir [scale-regression-benchmark.md](scale-regression-benchmark.md)) : il peut donc être requis sans laisser en attente les PR qui ne touchent pas ses chemins.

### Rulesets de tags

À côté du ruleset des branches, [SEC-0068](../architecture/adr/SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md) exige pour les tags de version `refs/tags/v*` deux rulesets de cible `tag` :

- « Immutable version tags » : règles `update`, `deletion` et `non_fast_forward`, aucun acteur de contournement ;
- « Protect tags » (id 26777159) : règle `creation`, contournement par le rôle `Repository admin`.

**[Existant vérifié]** Lecture du 2026-11-11 : seul « Protect tags » existe ; il porte les quatre règles `creation`, `update`, `deletion` et `non_fast_forward`, avec le contournement admin en mode `always`. La séparation en deux rulesets est un geste du mainteneur, consigné avec ses lectures `gh api` dans [le relevé du 2026-11-11](../project/history/releases-immuables-et-tags-2026-11-11.md) et dans les relevés qui le suivent. La lecture et la procédure de reprise d'une release sans recréer son tag sont décrites dans [immutable-release-publishing.md](immutable-release-publishing.md#politique-de-publication-cible-sec-0068-proposée) et [release-and-recovery.md](release-and-recovery.md#reprise-dune-release-échouée).

## Méthode d'intégration : merge commit uniquement

Une PR vers `main` s'intègre **uniquement par merge commit**, exact-head (`gh pr merge <n> --merge --match-head-commit <sha>`). Le squash et le rebase sont interdits : ils réécrivent les SHA qualifiés par la CI exact-head, alors que les qualifications post-merge et le tag de release doivent porter sur le SHA que la PR a qualifié.

Les checks requis sont stricts : une PR en retard sur `main` (`mergeStateStatus` à `BEHIND`) n'est pas fusionnable. Quand une PR fusionnée fait avancer `main`, `gh pr update-branch <n>` fusionne `main` dans chaque autre PR ouverte, sans force-push ; la CI qualifie ce nouveau HEAD, qui combine la PR et `main`, avant le merge exact-head.

La règle est portée par GitHub, pas seulement par le hook local de Claude Code :

- le ruleset `Protect main` (id 20503835) n'autorise que la méthode `merge` : `allowed_merge_methods = ["merge"]` ;
- les réglages du dépôt désactivent les deux autres méthodes : `allow_squash_merge = false` et `allow_rebase_merge = false` (`allow_merge_commit` reste à `true`).

Ces réglages sont modifiés à la main par le mainteneur dans GitHub. Ils se vérifient en lecture :

```bash
gh api repos/FTurleque/nexus-context-engine/rulesets/20503835 --jq '.rules[]|select(.type=="pull_request").parameters.allowed_merge_methods'
gh api repos/FTurleque/nexus-context-engine --jq '[.allow_squash_merge,.allow_rebase_merge]'
```

Résultats attendus : `["merge"]` puis `[false,false]`.

- **[Existant vérifié]** Lecture du 2026-11-09 : le ruleset renvoie `["merge"]` et les réglages du dépôt `[false,false]`.

## Propriétaires déclarés

[`.github/CODEOWNERS`](../../.github/CODEOWNERS) désigne le mainteneur comme propriétaire des fichiers qui gouvernent la qualification et la chaîne d'approvisionnement : `.github/workflows/`, `scripts/release/`, `config/tool-integrity.properties`, les wrappers Maven (`mvnw`, `mvnw.cmd`, `.mvn/`) et `packaging/`. GitHub affiche ce propriétaire sur les PR qui touchent ces chemins.

La revue code owner n'est **pas** obligatoire (`require_code_owner_review = false`) : avec un seul mainteneur, elle simulerait une revue à plusieurs personnes qui n'existe pas (voir [Modèle de maintenance](#modèle-de-maintenance)).

Le signalement des vulnérabilités suit [`SECURITY.md`](../../SECURITY.md#signaler-une-vulnérabilité) : signalement privé GitHub, aucune issue publique.

## Contrat attendu pour `main`

La configuration GitHub doit conserver :

- passage par pull request avant toute modification de `main` ;
- intégration par merge commit uniquement (`allowed_merge_methods = ["merge"]`) ;
- les checks exact-head permanents définis par la politique du dépôt ;
- prise en compte des gates distribution/benchmark applicables au diff avant merge ;
- interdiction des **force pushes** ;
- interdiction de suppression de la branche ;
- bypass administrateur explicite, minimal et limité au flux pull request.

Les gates qui utilisent des filtres de chemins ne doivent pas être configurés comme checks globaux requis si GitHub peut ne pas créer le check pour un diff hors périmètre. La politique de merge doit néanmoins exiger leur succès lorsqu'ils sont applicables. Une release conteneur exige ensuite un tag SemVer `vX.Y.Z` sur le HEAD exact de `main`, posé après lecture des qualifications post-merge de ce SHA.

Une correction urgente qui contourne le flux normal doit rester exceptionnelle et conserver une qualification exact-head équivalente ainsi qu'une justification GitHub.

## Qualifications après merge

Les workflows versionnés qualifient aussi chaque push sur `main`, ce qui couvre les combinaisons de merges et un éventuel push direct si la gouvernance GitHub venait à se relâcher :

- `NEXUS CI`, `CodeQL` et `OSV-Scanner` écoutent directement les pushes `main` ;
- `Docker Distribution` écoute les pushes `main` sur ses chemins ;
- Scale Benchmark, Scanner Corpus Benchmark et Windows Installer disposent de callers `Main Push ...` (`main-push-*.yml`) qui réutilisent les workflows qualifiants via `workflow_call` avec les mêmes périmètres de fichiers ;
- la qualification sémantique réelle exécute le corpus `full` (le dépôt sans documents datés, archives d'ADR, tests ni sources de contrôle) sur les pushes `main` qui touchent ses chemins ([BE-0090](../architecture/adr/BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md), complété par [BE-0091](../architecture/adr/BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md) et [BE-0099](../architecture/adr/BE-0099-exclure-les-sources-de-controle-du-corpus-full.md)).

Ces qualifications interviennent **après** l'arrivée du commit sur `main`. Elles ne remplacent pas le ruleset GitHub exigeant une pull request et les checks applicables avant merge.

## Vérification effective

La documentation et les workflows ne peuvent pas remplacer une règle GitHub de repository. Après toute modification de ruleset/branch protection, vérifier l'état effectif via l'API GitHub et confirmer au minimum :

```text
protected = true
required pull request = true
force push = disabled
deletion = disabled
required checks = politique approuvée
strict required status checks = true
allowed merge methods = ["merge"]
allow_squash_merge = false
allow_rebase_merge = false
```

Aucune approbation humaine additionnelle n'est requise par le modèle solo courant. Si le projet passe un jour à plusieurs mainteneurs, cette section devra être revue explicitement avant de changer les règles GitHub.

## OpenSpec repository-security-settings

Spec : [`openspec/specs/repository-security-settings/spec.md`](../../openspec/specs/repository-security-settings/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Le dépôt public est surveillé en continu, indépendamment des PR : les gates OSV des PR ne couvrent que le code en revue, les alertes GitHub couvrent l'état fusionné.

### Comportement existant vérifié

- **[Existant vérifié]** `gh api repos/FTurleque/nexus-context-engine --jq '.security_and_analysis'` renvoie `dependabot_security_updates`, `secret_scanning` et `secret_scanning_push_protection` à `enabled`, et `gh api repos/FTurleque/nexus-context-engine/vulnerability-alerts -i` répond `204` (lecture du 2026-11-05). Aucune alerte Dependabot ni secret scanning n'est ouverte à cette date.
- **[Existant vérifié]** La procédure de traitement (délai de 7 jours, triage, fermeture `used_in_tests` d'une fixture de redaction avec son chemin) vit dans [`SECURITY.md`](../../SECURITY.md#traitement-des-alertes-de-sécurité) ; `scripts/release/operational_doc_contracts.py:514-525` exige ses sections, le motif `used_in_tests` et l'existence de la fixture citée.

- **[Existant vérifié]** `gh api repos/FTurleque/nexus-context-engine/private-vulnerability-reporting` renvoie `{"enabled":true}` (lecture du 2026-11-09) ; `SECURITY.md` décrit ce canal, les versions prises en charge et le délai de réponse, exigés par `scripts/release/operational_doc_contracts.py:541-548`.

- **[Existant vérifié]** Dependabot suit les images de base : l'entrée `docker` de `.github/dependabot.yml` vise `/packaging/docker` et ignore les montées majeures d'`eclipse-temurin`, car NEXUS livre Java 21 ([GEN-0002](../architecture/adr/GEN-0002-compiler-le-coeur-en-java-21.md)). `scripts/release/docker_contracts.py` échoue si l'une ou l'autre manque. Une PR de cette entrée ne met à jour que l'image : la reprendre avec le skill `nexus-dependency-bump`, section « JDK livré ».

- **[Existant vérifié]** Les marketplaces de plugins Claude Code de `.claude/settings.json` sont épinglés par le SHA complet d'un commit relu, hooks compris : ces hooks s'exécutent sur le poste du mainteneur. `scripts/release/plugin_marketplace_contracts.py`, lancé par `scripts/release/test-tool-integrity-anchors.sh`, nomme un marketplace sans `ref`, sur une branche, un tag ou un SHA abrégé, et un plugin activé sans marketplace déclaré. Montée : skill `nexus-dependency-bump`, section « Marketplace de plugins Claude Code ».

### Vues (repository-security-settings)

Vue Activité (organigramme) — Que devient un secret poussé, une dépendance vulnérable ou un signalement ? (existant)

```mermaid
flowchart TD
    P["Push contenant un secret reconnu"] --> PP{"push protection : contournement pour une fixture ?"}
    PP -- non --> PX(["Push bloqué : retirer le secret du commit"])
    PP -- oui --> S["Alerte de secret scanning"]
    M["Secret déjà présent dans le dépôt"] --> S
    S --> T{"triage sous 7 jours"}
    T -- "secret réel, sans attendre" --> R(["Révoquer, retirer par PR, fermer : revoked"])
    T -- "fixture de redaction" --> U(["Fermer : used_in_tests, avec le chemin"])
    T -- "autre faux positif" --> FP(["Fermer : false_positive, avec la raison"])
    D["Dépendance vulnérable sur main"] --> DA["Alerte Dependabot"]
    DA --> DT{"triage sous 7 jours"}
    DT -- "vulnérabilité atteinte" --> DC(["PR de montée de version vers main"])
    DT -- "non atteinte, inexacte ou risque accepté" --> DF(["Fermer avec motif et preuve"])
    V["Vulnérabilité trouvée par un tiers"] --> VP["Signalement privé GitHub"]
    VP --> VR(["Accusé de réception sous 7 jours"])
```

`SECURITY.md` reste la procédure de référence ; la vue n'en donne que les aiguillages.

Exigences : `repository-security-settings › Les dépendances fusionnées sont surveillées en continu`, `repository-security-settings › Les secrets poussés sont bloqués ou signalés`, `repository-security-settings › Le traitement des alertes est documenté`, `repository-security-settings › Un canal privé de signalement est ouvert et documenté`, `repository-security-settings › Dependabot suit les images de base dans la ligne Java 21`. L'exigence `repository-security-settings › Les marketplaces de plugins du dépôt sont épinglés par commit` n'a pas de vue : le contrat ci-dessus la porte.

### Écarts et limites

- **[Limite]** Le marketplace `archgate` ne publie qu'un commit sans historique. Si une nouvelle publication rend le SHA épinglé inaccessible, Claude Code ne charge plus ce plugin : relire le contenu publié et monter le `ref`. Le contrat contrôle la forme du SHA, pas son accessibilité.
- **[Limite]** Les réglages sont modifiés à la main par le mainteneur ; aucun contrôle automatique du dépôt ne détecte leur désactivation. La vérification reste la lecture `gh api` ci-dessus.
- **[Limite]** Que Dependabot reconnaisse les trois images ne se lit que dans son journal GitHub (Insights, Dependency graph, Dependabot) ; le contrôle hebdomadaire `java-upstream` ([Java livré](ci-and-supply-chain.md#java-livré)) n'en dépend pas.

## OpenSpec repository-governance

Spec : [`openspec/specs/repository-governance/spec.md`](../../openspec/specs/repository-governance/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section reprend les règles des sections « Méthode d'intégration : merge commit uniquement » et « Propriétaires déclarés » ci-dessus.

### Comportement existant vérifié (repository-governance)

- **[Existant vérifié]** Lecture du 2026-11-09 : `allowed_merge_methods` du ruleset 20503835 vaut `["merge"]` et `[allow_squash_merge, allow_rebase_merge]` vaut `[false,false]`.
- **[Existant vérifié]** Lecture du 2026-11-12 : le ruleset 20503835 s'appelle « Protect main » et ne cible que `~DEFAULT_BRANCH`.
- **[Existant vérifié]** `scripts/release/operational_doc_contracts.py:527-568` exige la politique merge commit dans cette page et dans le skill `nexus-pr-workflow`, et un propriétaire pour chaque chemin sensible de `.github/CODEOWNERS`.

### Vues (repository-governance)

Vue Activité (organigramme) — À quelles conditions une PR entre-t-elle dans `main` ? (existant)

```mermaid
flowchart TD
    A["PR vers main"] --> B["GitHub affiche le code owner des fichiers sensibles, sans exiger sa revue"]
    B --> C{"branche à jour avec main ?"}
    C -- non --> C1["Mettre la branche à jour"] --> D
    C -- oui --> D{"checks obligatoires verts sur ce HEAD ?"}
    D -- non --> D1["Corriger et pousser"] --> C
    D -- oui --> E{"conversations de revue résolues ?"}
    E -- non --> E1["Résoudre les conversations"] --> C
    E -- oui --> F{"méthode d'intégration"}
    F -- "squash ou rebase" --> X(["Refusé : ruleset et réglages du dépôt"])
    F -- "merge commit" --> G(["Intégrée dans main"])
```

Le contournement `Repository admin`, limité au mode `pull_request`, n'est pas représenté. La liste des checks obligatoires reste dans « État GitHub effectif ».

Exigences : `repository-governance › Seul le merge commit est accepté`, `repository-governance › Les fichiers sensibles ont un propriétaire déclaré`.

### Écarts et limites (repository-governance)

- **[Limite]** Les réglages GitHub se modifient à la main ; aucun contrôle automatique ne détecte leur retour en arrière. La vérification reste la lecture `gh api` de la section « Méthode d'intégration ».
- **[Limite]** L'affichage du code owner par GitHub sur une PR n'est vérifié par aucun test.
