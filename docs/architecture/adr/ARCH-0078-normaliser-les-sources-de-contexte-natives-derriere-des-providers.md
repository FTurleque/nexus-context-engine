---
id: ARCH-0078
title: "Découvrir et normaliser les sources de contexte natives des projets derrière des providers"
domain: architecture
rules: true
---

# Découvrir et normaliser les sources de contexte natives des projets derrière des providers

## Context

Beaucoup de dépôts portent déjà un contexte destiné aux assistants : `AGENTS.md`, `.github/copilot-instructions.md`, `.github/instructions/**/*.instructions.md`, `CLAUDE.md`, `GEMINI.md`, fichiers `SKILL.md`. Dans un monorepo, plusieurs de ces fichiers coexistent à différents niveaux, certains déclarent un scope `applyTo` et d'autres référencent des documents par `@chemin`.

Traiter chaque convention dans le cœur le remplirait de conditions propres à Copilot, Claude ou Gemini, contre [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md). Concaténer tous les fichiers trouvés injecterait des instructions hors scope.

### Critères de décision

1. Une instruction n'est injectée que là où elle s'applique. Ce critère prime.
2. Un projet s'utilise sans créer ni migrer de fichier.
3. Recherche, classement et budget restent communs à toutes les sources.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([ARCH-0011](../../project/history/adr/ARCH-0011-normaliser-les-sources-de-contexte.md), [ARCH-0012](../../project/history/adr/ARCH-0012-reutiliser-les-standards-instructions-et-agent-skills.md), [BE-0032](../../project/history/adr/BE-0032-preserver-et-normaliser-le-contexte-natif-des-projets.md)) :

- **Chaque type codé dans `ContextBuilder`** — complexité croissante et couplage aux formats.
- **Un pipeline par fournisseur** — recherche, classement et budget dupliqués, résultats différents selon le client.
- **Tout convertir en texte brut** — perd scope, provenance, type et priorité.
- **Formats propriétaires NEXUS** — obligent à dupliquer la configuration existante.
- **Formats Copilot seuls, ou `AGENTS.md` et Agent Skills seuls** — couplent à un fournisseur ou imposent une migration.
- **Déléguer la résolution au client final** — écartée au profit d'une normalisation qui conserve scope et priorité.

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Des providers découvrent les fichiers natifs et les normalisent dans un modèle commun ; un pipeline unique les recherche, les classe et les budgète. NEXUS privilégie `AGENTS.md` pour les instructions portables et adopte le standard Agent Skills (`SKILL.md`). Les chemins cibles de la requête décident de l'applicabilité. Ce choix conserve le scope sans demander de migration.

**Providers et modèle commun**

- Chaque famille de sources a son provider, seul à comprendre la convention native. Ajouter une source ne modifie pas les contrats des autres.
- Les types de contexte sont `CODE`, `SYMBOL`, `TEST`, `DOCUMENTATION`, `INSTRUCTION`, `SKILL`, `AGENT_PROFILE`, `PROMPT` et `GIT`. Un même `ContextBundle` en combine plusieurs ; un poids propre à un type reste possible.
- Le modèle conserve au minimum `id`, `provider`, `origin`, `path`, `type`, `scope`, `applyTo`, `priority`, `content`, `metadata` et `reasons`. Chaque candidat garde son origine et sa stratégie de découverte.
- `ContextBuilder` et le pipeline commun ne lisent aucun fichier natif et ne contiennent aucune condition propre à un fournisseur.

**Conventions d'instructions**

| Fichier | Scope |
|---|---|
| `.github/copilot-instructions.md` | dépôt |
| `.github/instructions/**/*.instructions.md` | motifs `applyTo` ; sans `applyTo` valide, signalé comme non applicable |
| `AGENTS.md` | arborescence de son répertoire, à plusieurs niveaux |
| `AGENT.md` | alias de compatibilité d'`AGENTS.md` |
| `CLAUDE.md` | arborescence de son répertoire |
| `.claude/CLAUDE.md` à la racine | dépôt |
| `GEMINI.md` | arborescence de son répertoire |

**Applicabilité et priorité**

- Les chemins cibles viennent des meilleurs candidats de `SearchService`.
- Une instruction de dépôt s'applique toujours, une instruction de répertoire si un chemin cible est dans son arborescence, une instruction `applyTo` si un chemin cible correspond à un motif.
- L'ordre de spécificité est : `applyTo`, puis instruction imbriquée proche du fichier cible, puis instruction de dépôt, puis alias ou convention générique. Il sert au classement et à l'arbitrage sous budget ; les instructions parentes restent disponibles.
- Deux instructions au contenu normalisé identique ne comptent qu'une fois : NEXUS garde la source de plus forte priorité et l'explique.

**Références `@chemin`**

Pour les formats qui les acceptent, NEXUS charge seulement les références résolues dans le dépôt, sur cinq niveaux au plus, cycles détectés. Il refuse les chemins absolus et le répertoire personnel, et n'interprète pas une référence placée dans un bloc de code Markdown. Une référence hors du dépôt est ignorée et expliquée, même si l'outil natif l'accepterait.

**Skills**

Les skills suivent la divulgation progressive de [BE-0079](BE-0079-charger-les-agent-skills-par-divulgation-progressive.md). NEXUS sélectionne ou recommande un skill et ne l'exécute pas.

Périmètre : `com.nexus.context` et ses providers. Hors périmètre : configuration opérationnelle des agents ([SEC-0033](SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.md)), contexte Git ([BE-0070](BE-0070-integrer-le-contexte-git-local-borne-mis-en-cache-et-confine.md)).

## Do's and Don'ts

### Do

- Découvrir chaque famille de sources natives par un provider (`ContextSourceProvider` pour les instructions) et la normaliser dans le modèle commun.
- Conserver pour chaque candidat son origine et sa stratégie de découverte.
- Privilégier `AGENTS.md` comme format portable et traiter `AGENT.md` comme un alias.
- Résoudre l'applicabilité à partir des chemins cibles tirés de `SearchService`.
- Favoriser l'instruction la plus spécifique quand le budget ne permet pas de tout inclure.
- Dédupliquer les instructions au contenu normalisé identique et l'expliquer.
- Adopter le standard Agent Skills en divulgation progressive.

### Don't

- Ne pas lire `.github/`, `AGENTS.md`, `CLAUDE.md`, `GEMINI.md` ou `SKILL.md` depuis `ContextBuilder`, ni y placer de condition propre à Copilot, Claude ou Gemini.
- Ne pas modifier les contrats des autres providers pour ajouter une source.
- Ne pas remplacer les fichiers natifs, exiger leur migration ni imposer un format propriétaire.
- Ne pas traiter comme globale une instruction Copilot sans `applyTo` valide.
- Ne pas supprimer les instructions parentes au profit d'une plus spécifique.
- Ne pas charger une référence `@chemin` absolue, vers le répertoire personnel ou hors du dépôt, ni au-delà de cinq niveaux ou à travers un cycle, ni celles d'un bloc de code Markdown.
- Ne pas exécuter de skill dans le cœur.

## Consequences

### Positive

- Les projets gardent leurs fichiers natifs et leurs scopes locaux.
- Une source s'ajoute sans réécrire le moteur.
- Provenance, scope et exclusions s'expliquent de façon uniforme.

### Negative

- Le modèle commun approche le comportement de certains clients sans le reproduire exactement.
- NEXUS ne résout pas les contradictions de sens entre instructions.
- Chaque format demande un provider, et certaines conventions propriétaires évoluent.

### Risks

- Une instruction hors scope est injectée : l'applicabilité se calcule sur les chemins candidats.
- Une instruction spécifique est perdue sous budget : la priorité croît avec la spécificité.
- Une référence lit un fichier hors du dépôt : elle est refusée et testée, liens symboliques compris.
- Les scores de sources différentes se comparent mal : normalisation, sous-budgets et poids par type.

### Réversibilité

Un provider se retire sans toucher aux autres ni aux fichiers des projets. Réexaminer la décision si plusieurs providers contournent le contrat commun, si des sources exigent des notions absentes du modèle, si le classement ne s'explique plus, si un standard universel d'instructions s'impose, si Agent Skills évolue de façon incompatible ou si les providers coûtent trop à maintenir.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.rules.ts` : `context-builder-reads-no-native-format` et `context-builder-has-no-vendor-condition` interdisent au package `com.nexus.context`, hors providers, de nommer un fichier natif ou un fournisseur.
- Tests de `core`, lancés par `./mvnw -B clean install` : `NativeContextSourcesIntegrationTest` (instructions, code et documentation dans un bundle), `InstructionReferenceResolverTest` (références, cycles, liens symboliques sortants), `InstructionDiscoverySupportTest`.

### Manual Enforcement

- La revue vérifie qu'une nouvelle convention passe par un provider de `com.nexus.context.source.instruction` et respecte les contraintes des références `@`.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md), [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : [sources natives](../../developer/native-context-sources.md), [limites de découverte](../../developer/native-context-discovery-limits.md) ; décision liée [BE-0072](BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md) ; [AGENTS.md](https://agents.md/), [instructions Copilot](https://docs.github.com/en/copilot/how-tos/copilot-on-github/customize-copilot/add-custom-instructions/add-repository-instructions), [mémoire Claude Code](https://docs.anthropic.com/en/docs/claude-code/memory).
- Remplace : [ARCH-0011](../../project/history/adr/ARCH-0011-normaliser-les-sources-de-contexte.md), [ARCH-0012](../../project/history/adr/ARCH-0012-reutiliser-les-standards-instructions-et-agent-skills.md), [BE-0032](../../project/history/adr/BE-0032-preserver-et-normaliser-le-contexte-natif-des-projets.md) · Remplacé par : —
