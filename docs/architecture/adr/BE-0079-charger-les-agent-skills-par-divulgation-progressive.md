---
id: BE-0079
title: "Charger les Agent Skills par divulgation progressive, avec AI Skills Registry en snapshot local optionnel"
domain: backend
rules: true
---

# Charger les Agent Skills par divulgation progressive, avec AI Skills Registry en snapshot local optionnel

## Context

Le standard Agent Skills définit un dossier avec un `SKILL.md`, des métadonnées légères (`name`, `description`) et une procédure complète, lue seulement quand la tâche le justifie. Des ressources l'accompagnent (`scripts/`, `references/`, `assets/`).

Charger tous les `SKILL.md` dans chaque contexte consommerait le budget ; les ignorer priverait NEXUS d'une configuration déjà présente. AI Skills Registry, dépôt externe de skills partagés, doit aussi servir sans devenir obligatoire ([ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md), [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md)).

### Critères de décision

1. Rien de non retenu n'est chargé, et rien n'est jamais exécuté. Ce critère prime.
2. La sélection est locale, déterministe et explicable.
3. NEXUS fonctionne sans registre ni réseau.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([BE-0034](../../project/history/adr/BE-0034-adopter-la-divulgation-progressive-pour-les-agent-skills.md), [ARCH-0042](../../project/history/adr/ARCH-0042-consommer-ai-skills-registry-comme-snapshot-local-optionnel.md)) :

- **Indexer les `SKILL.md` comme documentation** — peu de code, mais le corps de tous les skills influence la recherche et crée des faux positifs.
- **Injecter tous les skills découverts** — aucun skill manqué, mais budget saturé et contraire au standard.
- **AI Skills Registry obligatoire ou lu par le réseau** — contraire au fonctionnement local.

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Un provider dédié découvre les métadonnées des skills, un sélecteur retient ceux qui servent la requête, et seul un skill retenu est lu en entier. AI Skills Registry est un snapshot local optionnel. Ce choix garde un coût de contexte presque nul pour les skills non retenus.

**Trois phases**, derrière le port `SkillSourceProvider`, distinct de `ContextSourceProvider` ([ARCH-0078](ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.md)) :

1. **Découverte** : lire le seul frontmatter et construire un `SkillDescriptor`, sans corps Markdown.
2. **Sélection** : comparer la requête à `name` et `description`, avec score déterministe et raisons. Un provider sémantique pourra l'enrichir sans rendre les embeddings obligatoires.
3. **Activation** : lire le `SKILL.md` complet, en faire un `ContextItem` de type `SKILL` et inventorier ses ressources.

**Emplacements et validation**

- Racines reconnues : `.github/skills/**/SKILL.md`, `.claude/skills/**/SKILL.md`, `.agents/skills/**/SKILL.md`. D'autres s'ajoutent par le provider.
- `name` est obligatoire : 1 à 64 caractères, minuscules alphanumériques et tirets, identique au dossier parent.
- `description` est obligatoire, non vide, de 1 024 caractères au plus.
- `license`, `compatibility`, `metadata` et `allowed-tools` sont optionnels.

**Ressources et budget**

- Les ressources sont inventoriées comme métadonnées. NEXUS ne lance aucun script, n'interprète pas les permissions et ne charge pas automatiquement les assets binaires.
- Les skills ont un budget séparé et borné. Un skill qui n'y tient pas est exclu avec une raison, jamais tronqué.

**AI Skills Registry**

- Le snapshot est sous `.nexus/registry/skills` dans le projet courant, non versionné. Sa synchronisation est une opération externe explicite.
- `AiSkillsRegistryProvider` n'en lit que les métadonnées ; le corps se charge après sélection. À nom identique, le skill local du projet l'emporte.
- Sans snapshot, le registre rend zéro skill, sans erreur ni changement de comportement.

Périmètre : `com.nexus.context.source.skill`. Hors périmètre : exécution des skills et synchronisation du registre.

## Do's and Don'ts

### Do

- Découvrir les skills par `SkillSourceProvider`, en ne lisant que le frontmatter.
- Sélectionner localement à partir de la requête, de `name` et de `description`, avec score et raisons.
- Lire le `SKILL.md` complet à l'activation seulement, comme `ContextItem` de type `SKILL`.
- Reconnaître les trois racines et valider `name` et `description` selon les contraintes fixées.
- Inventorier les ressources comme métadonnées.
- Exclure avec une raison un skill trop grand pour son budget.
- Lire le registre dans `.nexus/registry/skills` et donner la priorité aux skills locaux.

### Don't

- Ne pas charger le corps Markdown dans le `SkillDescriptor`.
- Ne jamais lancer `scripts/`, interpréter les permissions ni charger automatiquement les assets binaires.
- Ne pas tronquer un skill en silence.
- Ne pas rendre les embeddings obligatoires.
- Ne pas accéder au réseau pour le registre pendant la construction du contexte.
- Ne pas traiter l'absence du snapshot comme une erreur.

## Consequences

### Positive

- Les skills existants servent sans migration, et leur nombre ne pèse presque pas sur le contexte.
- NEXUS explique quels skills étaient disponibles et lesquels ont été retenus.
- Un projet surcharge localement un skill partagé.

### Negative

- Un skill mal décrit peut être manqué.
- La découverte dépend d'un parseur YAML.
- Le snapshot peut être périmé.

### Risks

- Une ressource est exécutée implicitement : inventaire seul, contrôlé par `skill-resources-never-executed`.
- Une procédure incomplète est transmise : exclusion plutôt que troncature.
- Un skill partagé masque un skill local : priorité locale.

### Réversibilité

Le provider se retire sans toucher aux projets. Réexaminer la décision si le standard change son mécanisme de découverte, si les clients imposent une sélection par modèle, si AI Skills Registry exige un contrat différent (sans devenir obligatoire) ou si un classement sémantique apporte un gain mesuré.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0079-charger-les-agent-skills-par-divulgation-progressive.rules.ts` / `skill-resources-never-executed` : aucun processus, moteur de script ni ouverture par le bureau dans `com.nexus.context.source.skill`.
- Règle `core-network-only-in-opt-in-providers` d'[ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md) : aucun client réseau dans `AiSkillsRegistryProvider`.
- Tests de `core` : `AgentSkillsIntegrationTest`, `LocalAgentSkillsProviderTest`, `SkillFrontmatterParserTest`, `SkillSelectorTest`, `SkillContextSelectorTest`, `AiSkillsRegistryProviderTest`, lancés par `./mvnw -B clean install`.
- `scripts/self-smoke.ps1` : un item `SKILL` retenu porte le `SKILL.md` complet, sans snapshot.

### Manual Enforcement

- La revue vérifie que l'absence de snapshot reste sans erreur.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : [Agent Skills](../../developer/agent-skills.md), [AI Skills Registry](../../developer/ai-skills-registry.md) ; [spécification Agent Skills](https://agentskills.io/specification), [Agent Skills de GitHub Copilot](https://docs.github.com/en/copilot/how-tos/copilot-cli/customize-copilot/add-skills) ; décision liée [BE-0072](BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md).
- Remplace : [BE-0034](../../project/history/adr/BE-0034-adopter-la-divulgation-progressive-pour-les-agent-skills.md), [ARCH-0042](../../project/history/adr/ARCH-0042-consommer-ai-skills-registry-comme-snapshot-local-optionnel.md) · Remplacé par : —
