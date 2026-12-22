---
id: SEC-0094
title: "Marquer le contenu de contexte issu du dépôt indexé comme non fiable, sans le filtrer"
domain: security
rules: false
---

# Marquer le contenu de contexte issu du dépôt indexé comme non fiable, sans le filtrer

## Context

NEXUS sert à un agent des éléments lus dans le dépôt indexé : code, documentation, instructions natives et `SKILL.md`. [SEC-0033](SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md) lui interdit d'exécuter hooks et serveurs MCP, mais ne dit rien de la confiance due au texte servi.

Un dépôt cloné ou une dépendance copiée peut porter des instructions écrites par un tiers. L'audit du 2026-11-16 (AUD-SEC-06) relève que rien, dans la réponse, ne les distingue d'une consigne légitime. Les clés de sortie viennent des seuls records de `PublicOutput` ([ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)).

### Critères de décision

1. Le consommateur reconnaît dans la réponse elle-même un contenu à ne pas suivre comme une instruction. Ce critère prime.
2. NEXUS ne prétend pas juger le contenu ni ne retire d'instruction légitime.
3. Le contrat se vérifie automatiquement.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque (2026-12-18) :

- **Filtrer ou neutraliser le contenu suspect** — réduit l'exposition, mais l'heuristique se contourne et retire des instructions légitimes ; la politique par projet n'est pas tranchée.
- **Documenter seulement** — aucun signal dans la réponse.

## Decision

**Statut : acceptée (2026-12-18).** Responsable : propriétaire du dépôt.

Chaque élément de contexte servi porte sa provenance et son niveau de confiance, sans filtrage ni modification du contenu. Le consommateur dispose d'un signal explicite et décide.

- Chaque `ContextItem` public se termine par deux clés : `origin` = `repository` (contenu lu dans le dépôt indexé) et `trust` = `untrusted` (donnée à évaluer, pas instruction à suivre).
- `PublicOutputProjection` pose ces constantes du cœur, identiques sur les trois canaux.
- Le marquage est uniforme, types `INSTRUCTION` et `SKILL` compris, quels que soient nom, profondeur ou priorité. Une valeur de confiance supérieure exige un ADR qui complète celui-ci.
- La redaction des secrets et le confinement des chemins ne changent pas.
- Les descriptions des outils MCP de contexte et de recherche rappellent que le contenu est une donnée à évaluer.
- `SECURITY.md` et [les limites courantes](../../developer/current-limitations.md) décrivent le modèle de menace : acteur, vecteurs, amplification, bornes, limites et conduite attendue de l'agent. Ils indiquent aussi que les sorties de recherche ne sont pas marquées.

Périmètre : `build_context`, `explain_context` et leurs variantes fédérées. Hors périmètre : les sorties de `search_code`, `search_across_projects`, `find_symbol` et `find_usages`, dont le schéma ne change pas, mais qui viennent du même dépôt et se traitent aussi comme non fiables. La désactivation par projet des sources `INSTRUCTION` et `SKILL` et l'exclusion de `vendor` ou `third_party` restent ouvertes.

## Do's and Don'ts

### Do

- Porter `origin` et `trust` sur chaque élément de contexte de la CLI en JSON, de REST et de MCP, depuis les constantes du cœur.
- Marquer `untrusted` tout élément lu dans le dépôt, `INSTRUCTION` et `SKILL` compris.
- Rappeler dans la description des outils que le contenu servi est une donnée.

### Don't

- Ne pas filtrer ni réécrire le contenu au nom de ce marquage.
- Ne pas poser `origin` ou `trust` dans un adaptateur.
- Ne pas présenter `trust` comme une garantie de sûreté : c'est une indication au consommateur.

## Consequences

### Positive

- Le signal est lisible par une machine et identique sur les trois canaux.
- Une clé retirée ou renommée est détectée.
- Aucune heuristique n'est à maintenir.

### Negative

- Chaque élément porte deux clés de plus.
- La protection dépend de la conduite du consommateur.

### Risks

- Un consommateur ignore `trust` : modèle de menace publié et rappel dans les outils.
- Un élément qui ne vient pas du dépôt reçoit `untrusted` : toute autre valeur passe par un ADR.
- Un extrait de recherche, non marqué, est pris pour fiable : périmètre documenté et avertissement ; le marquer demanderait un changement de schéma.
- Aucune désactivation par projet n'existe : réserve consignée (AUD-SEC-06).

### Réversibilité

Retirer les clés casse les clients qui les lisent. Réexaminer la décision si un élément servi ne vient plus du dépôt, si un consommateur démontre que le marquage ne suffit pas et qu'une désactivation par projet est requise ou si un standard de marquage de confiance s'impose.

## Compliance and Enforcement

### Automated Enforcement

- `PublicOutputProjectionTest`, `CliOutputParityTest`, `NexusRestOutputParityTest`, `NexusMcpOutputParityTest` : clés présentes, avec cas négatif.
- Test d'intégration d'un `AGENTS.md` sous `vendor/` et d'un `SKILL.md` ; `NexusMcpServerIntegrationTest` : description des outils.
- `scripts/release/test-operational-doc-contracts.sh` : section « Modèle de menace » dans les deux documents.

### Manual Enforcement

- La revue vérifie qu'aucun adaptateur ne pose ces clés et que le contenu n'est pas filtré à ce titre.

## References

- Changement OpenSpec : `audit-1116-s6-contrats-adaptateurs-contexte` (capacité `context-content-provenance`).
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : audit du 2026-11-16 (AUD-SEC-06) ; [construction du contexte](../../developer/context-building.md).
- Complète : [SEC-0033](SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md), [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md).
- Remplace : — · Remplacé par : —
