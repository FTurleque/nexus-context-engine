---
id: SEC-0094
title: "Marquer le contenu de contexte issu du dépôt indexé comme non fiable, sans le filtrer"
domain: security
rules: false
---

# Marquer le contenu de contexte issu du dépôt indexé comme non fiable, sans le filtrer

- **Statut** : Proposed
- **Date** : 2026-12-18
- **Origine** : audit du 16/11/2026 (AUD-SEC-06), changement OpenSpec `audit-1116-s6-contrats-adaptateurs-contexte` (capacité `context-content-provenance`)
- **Complète** : [SEC-0033](SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md), [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)

## Context

NEXUS sert à un agent consommateur, sous budget de tokens, des éléments de contexte lus dans le dépôt indexé : fichiers de code, documentation, instructions natives (`AGENTS.md`, `CLAUDE.md`, `.github/copilot-instructions.md`, références `@chemin`) et `SKILL.md`. [SEC-0033](SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md) sépare les instructions contextuelles de la configuration opérationnelle des agents et interdit à NEXUS d'exécuter hooks ou serveurs MCP, mais ne dit rien de la confiance due au texte servi.

Un dépôt cloné ou une dépendance vendorisée peut porter des instructions rédigées par un tiers : le texte d'un `AGENTS.md` placé dans un sous-répertoire, d'un `SKILL.md` ou d'un fichier référencé arrive dans la réponse de `build_context` avec le même format qu'une instruction de l'utilisateur. L'audit du 16/11/2026 (AUD-SEC-06) relève que rien dans la réponse ne distingue ce contenu d'une consigne légitime, et qu'aucun document ne décrit ce vecteur d'injection d'instructions. Le contrat de sortie publique ([ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)) fait des records de `PublicOutput` la seule source des clés, construits par `PublicOutputProjection`.

Question : que doit faire NEXUS pour que le consommateur sache qu'un élément servi provient du dépôt et ne doit pas être suivi comme une instruction, sans que NEXUS prétende lui-même juger le contenu ?

## Options envisagées

- **Option A : filtrer ou neutraliser le contenu suspect** (motifs d'injection, désactivation par projet). Avantage : réduit l'exposition. Inconvénients : heuristique contournable et source de faux positifs qui retirent des instructions légitimes du contexte ; décision de politique par projet non tranchée.
- **Option B : marquer chaque élément servi avec sa provenance et son niveau de confiance, sans modifier ni filtrer le contenu.** Avantages : contrat explicite, vérifiable par les tests de parité, sans heuristique ; le consommateur décide. Inconvénient : ne protège que si le consommateur lit la clé.
- **Option C : ne rien changer et documenter seulement.** Insuffisant : aucune signalisation dans la réponse elle-même.

## Decision

**Option retenue : Option B.**

- Chaque `ContextItem` public porte deux clés, ajoutées en dernières composantes du record : `origin` (`repository` : le contenu est lu dans le dépôt indexé) et `trust` (`untrusted` : donnée à évaluer, pas instruction à suivre). Les valeurs sont des constantes du cœur posées par `PublicOutputProjection`, jamais recomposées par un adaptateur ; les trois canaux les portent à l'identique.
- Le marquage est uniforme : tout élément servi aujourd'hui vient du dépôt, y compris les éléments de type `INSTRUCTION` et `SKILL`, quels que soient leur nom de fichier, leur profondeur ou leur priorité de sélection. Une valeur de confiance supérieure ne pourra être introduite que par un ADR qui complète celui-ci.
- Le contenu servi n'est ni filtré ni modifié par ce marquage ; la redaction des secrets et le confinement des chemins restent ceux des ADR existants.
- Les descriptions des outils MCP de contexte rappellent que le contenu servi est une donnée à évaluer.
- Le périmètre du marquage est `build_context`, `explain_context` et leurs variantes fédérées. Les extraits de `search_code` et `search_across_projects` (`RankedResult.excerpt`), les signatures de `find_symbol` et les usages de `find_usages` ne portent ni `origin` ni `trust` : leur schéma de sortie ne change pas. Ils viennent du même dépôt et se traitent comme non fiables ; les descriptions des outils MCP de recherche le rappellent, et `SECURITY.md` et `docs/developer/current-limitations.md` le disent.
- Le modèle de menace (acteur, vecteurs, amplification, bornes existantes, limites restantes, conduite attendue de l'agent) est documenté dans `SECURITY.md` et `docs/developer/current-limitations.md` ; un contrat de documentation vérifie la présence de la section.

Cette décision ne décide pas de la désactivation par projet des sources `INSTRUCTION` et `SKILL`, ni d'une exclusion des répertoires `vendor` ou `third_party` : ces réserves restent ouvertes.

## Do's and Don'ts

### Do

- Porter `origin` et `trust` sur chaque élément de contexte exposé par la CLI en JSON, REST et MCP, depuis les constantes du cœur.
- Marquer `trust` = `untrusted` tout élément lu dans le dépôt, de type `INSTRUCTION` ou `SKILL` compris.
- Rappeler dans la description des outils de contexte que le contenu servi est une donnée.

### Don't

- Ne pas filtrer ni réécrire le contenu servi au nom de ce marquage.
- Ne pas poser `origin` ou `trust` dans un adaptateur : ils viennent de `PublicOutputProjection`.
- Ne pas présenter `trust` comme une garantie de sûreté du contenu : c'est une indication destinée au consommateur.

## Consequences

### Positives

- Le consommateur dispose d'un signal machine-lisible, identique sur les trois canaux.
- Le contrat est vérifié par les tests de parité : une clé retirée ou renommée est signalée.
- Aucune heuristique de filtrage à maintenir.

### Négatives

- Deux clés de plus sur chaque élément de contexte (clés ajoutées en fin de record, donc sans déplacer les clés existantes).
- La protection dépend de la conduite du consommateur.

### Risques

| Risque | Impact | Mesure de maîtrise |
|---|---|---|
| Un consommateur ignore `trust` et suit une instruction du dépôt | Élevé | Modèle de menace publié, description des outils, conduite attendue documentée |
| Un futur élément non issu du dépôt reçoit `untrusted` par défaut | Faible | Toute autre valeur exige un ADR qui complète celui-ci |
| Un consommateur prend un extrait de recherche, non marqué, pour un contenu fiable | Moyen | Périmètre du marquage explicite (`SECURITY.md`), avertissement dans les descriptions de `search_code` et `search_across_projects` ; marquer ces sorties exigerait un changement de schéma et reste ouvert |
| Absence de désactivation par projet des sources d'instructions | Moyen | Réserve consignée (AUD-SEC-06), non décidée ici |

## Compliance and Enforcement

- Contrôle automatique : `PublicOutputProjectionTest` et les tests de parité `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest` (clés `origin` et `trust` présentes, cas négatif si l'une est retirée) ; test d'intégration d'un `AGENTS.md` sous `vendor/` et d'un `SKILL.md` (`trust` = `untrusted`) ; `NexusMcpServerIntegrationTest` pour la description des outils.
- Contrôle automatique : `scripts/release/test-operational-doc-contracts.sh` vérifie la section « Modèle de menace » de `SECURITY.md` et de `docs/developer/current-limitations.md`.
- Revue : un relecteur vérifie qu'aucun adaptateur ne pose `origin` ou `trust` et que le contenu n'est pas filtré au nom de ce marquage.

## Conditions de réexamen

La décision est réévaluée si : un élément servi ne provient plus du dépôt indexé (source externe, contenu généré) ; un consommateur démontre que le marquage seul ne suffit pas et qu'une désactivation par projet est requise ; un standard de marquage de confiance des contextes d'agents est largement adopté. Une modification substantielle donne lieu à un nouvel ADR qui remplace explicitement celui-ci.

## Mise en œuvre

Changement OpenSpec `audit-1116-s6-contrats-adaptateurs-contexte`, capacité `context-content-provenance` ; `docs/developer/context-building.md` (section « OpenSpec context-content-provenance »).
