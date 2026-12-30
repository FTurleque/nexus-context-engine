---
id: ARCH-0085
title: "Stabiliser le contrat de sortie publique dans la projection du cœur : CLI humaine ou JSON, codes de sortie, parité REST et MCP"
domain: architecture
rules: true
---

# Stabiliser le contrat de sortie publique dans la projection du cœur : CLI humaine ou JSON, codes de sortie, parité REST et MCP

## Context

La CLI sert à un développeur, à des scripts et à la validation du moteur de bout en bout, sans LLM. REST et MCP délèguent au même moteur ([ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md)). Ces trois canaux publient les mêmes objets : résultats, contextes, projets, symboles.

L'audit du 2026-10-17 a relevé trois projections écrites à part, avec des clés différentes pour le même objet, un ordre de `scoreComponents` dépendant de la JVM (AUD-QUA-01) et des `signature` et `qualifiedName` exposés sans redaction (AUD-SEC-03).

### Critères de décision

1. Une règle de sortie (redaction, chemin, ordre) s'applique partout à la fois. Ce critère prime.
2. Un script lit la CLI sans analyser un texte localisé.
3. Les packages métier ne dépendent d'aucun format de sérialisation.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([ARCH-0030](../../project/history/adr/ARCH-0030-stabiliser-le-contrat-cli-avec-sorties-humaines-json-et-codes-de-sortie.md), [ARCH-0061](../../project/history/adr/ARCH-0061-decider-le-contrat-de-sortie-publique-dans-la-projection-du-coeur.md), [GEN-0015](../../project/history/adr/GEN-0015-valider-le-mvp-par-la-cli-avant-les-integrations.md)) :

- **CLI en texte seul** — fragile pour l'automatisation.
- **CLI en JSON seul** — peu lisible pour un développeur.
- **Framework CLI et DTO publics versionnés** — dépendance et complexité sans besoin démontré.
- **Projection en `Map` ordonnées** — le compilateur ne voit pas une clé ajoutée.
- **Trois mappers et un test de parité** — chaque correctif s'écrit trois fois.

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Une projection unique du cœur construit toutes les réponses publiques, en records que la CLI, REST et MCP sérialisent tels quels. La CLI affiche du texte par défaut et du JSON avec `--json`. Un correctif de sortie s'écrit ainsi une seule fois.

**CLI**

- Elle passe par `NexusApplication` et ne contient ni recherche, ni ranking, ni politique de budget. Elle peut lire les bornes de `ContextBudgetPolicy` et `ResultLimitPolicy`.
- Elle offre au minimum `nexus project add`, `project list`, `index`, `search`, `context` et `inspect`, avec `--budget`, `--explain` et `--json`.
- Avec `--json`, chaque commande écrit un document JSON unique sur `stdout`. Les erreurs vont sur `stderr`, structurées en mode JSON ; `stdout` est réservé aux données de succès.
- Codes de sortie : `0` succès, `2` usage ou arguments invalides, `1` erreur d'exécution ou inattendue. Seul `main` appelle `System.exit`.
- Jackson ne sert qu'à la sérialisation de l'adaptateur CLI. Les packages `index`, `search`, `ranking`, `context` et `project` n'en dépendent pas.

**Projection**

- `com.nexus.exposure.PublicOutputProjection` construit seule les réponses de recherche, de contexte, d'indexation, de projet, de symbole et de relation, fédérées comprises. Elle produit les records de `PublicOutput`, dont l'ordre des composantes est celui des clés JSON.
- Elle applique la politique de sortie : chemins relatifs au projet (`PublicProjectPathPolicy`), diagnostics filtrés (`PublicDiagnosticPolicy`), contextes (`PublicContextPolicy`), redaction de `excerpt`, `id`, `qualifiedName`, `signature`, `source` et `target`, tri par clé de `scoreComponents` et des métadonnées.
- Chaque résultat classé porte `rank`, `id` et `excerpt` ; chaque symbole porte `sourceProvider`. Les résultats fédérés sont imbriqués (`project`, `result` ou `item`). Aucune clé `rootPath` n'existe.

**Parité**

- Les trois canaux n'ajoutent, ne retirent, ne renomment et ne réordonnent aucune clé. Le rendu texte de la CLI lit les mêmes records.
- `PublicOutputSchema` déclare les seules divergences : la clé `command` en tête des objets JSON de la CLI, et les outils MCP `find_symbol` et `find_usages`, sans équivalent CLI ni REST.

Périmètre : `com.nexus.exposure`, `com.nexus.cli`, sorties REST et MCP. Hors périmètre : sélection des résultats et persistance ; la redaction des métadonnées de symbole se fait à la sortie. Le parsing des arguments CLI reste manuel.

## Do's and Don'ts

### Do

- Construire toute réponse publique par `PublicOutputProjection`.
- Ajouter un champ public comme composante du record `PublicOutput`, pour les trois canaux à la fois.
- Déclarer dans `PublicOutputSchema` toute divergence voulue et trier par clé toute map exposée.
- Garder la sortie texte par défaut et écrire avec `--json` un document unique sur `stdout`.
- Écrire les erreurs sur `stderr` et rendre les codes `0`, `1` et `2` selon la décision.
- Faire déléguer chaque commande CLI à `NexusApplication`.

### Don't

- Ne pas appeler `System.exit` hors de `main`.
- Ne pas mettre de recherche, de ranking ni de politique de budget dans la CLI.
- Ne pas retirer une commande ou une option du flux minimal.
- Ne pas utiliser Jackson hors de la sérialisation de l'adaptateur CLI.
- Ne pas recomposer, compléter ou renommer dans un adaptateur une structure de la projection.
- Ne pas appeler `PublicContextPolicy`, `PublicProjectPathPolicy` ou `SensitiveContentRedactor` depuis un adaptateur pour façonner une réponse.
- Ne pas exposer une map dans son ordre d'itération interne.

## Consequences

### Positive

- Un correctif de sortie vaut pour les trois canaux.
- Deux exécutions de la même requête donnent le même JSON, aux durées près.
- Scripts et tests utilisent la CLI sans analyser de texte ni arrêter la JVM.

### Negative

- Le contrat JSON est une surface publique à faire évoluer avec prudence.
- La CLI maintient deux rendus et un parsing manuel.
- Le cœur porte les noms des clés publiques.

### Risks

- Une composante nouvelle expose une donnée sans redaction : la revue vérifie la politique appliquée à chaque ajout.
- Un journal pollue `stdout` : les diagnostics vont sur `stderr`.
- Jackson change l'ordre des records : les tests de parité comparent l'ordre des clés au contrat.

### Réversibilité

Changer une clé, un code de sortie ou un flux casse les clients existants. Réexaminer la décision si le parsing manuel devient difficile à maintenir, si un contrat CLI versionné exige des DTO dédiés, si plusieurs plateformes imposent une bibliothèque CLI, si un canal doit exposer une forme propre ou si un quatrième canal apparaît.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.rules.ts` : `cli-only-main-calls-system-exit`, `cli-delegates-to-application-services`, `cli-exposes-mvp-commands`.
- `PublicOutputProjectionTest` : chemins, redaction, tri et détection d'une clé ajoutée, retirée ou déplacée.
- `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest` : clés et ordre de chaque canal égaux à `PublicOutputSchema` sur la même fixture.
- `NexusCliTest` : aide, erreurs d'usage et flux minimal en JSON.
- Ces tests sont lancés par `./mvnw -B clean install` ; `scripts/self-smoke.ps1` exécute le JAR CLI.

### Manual Enforcement

- La revue vérifie qu'aucun adaptateur ne construit de `Map` de réponse ni n'appelle une politique de sortie. Aucun contrôle automatique ne confine Jackson.

### Écarts constatés

- Constat du 2026-10-29, vérifié le 2026-12-22 : Jackson est importé hors de `com.nexus.cli`, dans `index.jdt`, `index.minos`, `search.semantic.ollama` et `persistence.sqlite`, alors que la décision le réserve à la CLI.
- Constat du 2026-12-30 : les symboles et les usages se lisent sur les trois canaux, et d'autres divergences existent, comme l'import MINOS réservé à la CLI ou l'ajout et le retrait d'un projet absents de MCP. La liste courante est celle de `PublicOutputSchema`.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-10-31-sprint-04-sortie-publique-et-redaction/` ; spécification `openspec/specs/public-output-projection/`.
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : audit du 2026-10-17 (AUD-QUA-01, AUD-QUA-09, AUD-ARC-08, AUD-SEC-03) ; [CLI](../../developer/cli.md), [REST](../../developer/rest-api.md), [MCP](../../developer/mcp.md) ; décisions liées [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md), [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md), [BE-0072](BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md).
- Complète : [ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md). Complété par : [ARCH-0093](ARCH-0093-journaliser-les-erreurs-internes-avec-identifiant-et-regler-le-niveau-par-nexus-log-level.md) (`correlationId`).
- Remplace : [ARCH-0030](../../project/history/adr/ARCH-0030-stabiliser-le-contrat-cli-avec-sorties-humaines-json-et-codes-de-sortie.md), [ARCH-0061](../../project/history/adr/ARCH-0061-decider-le-contrat-de-sortie-publique-dans-la-projection-du-coeur.md), [GEN-0015](../../project/history/adr/GEN-0015-valider-le-mvp-par-la-cli-avant-les-integrations.md) · Remplacé par : —
