---
id: SEC-0033
title: "Séparer les instructions contextuelles de la configuration opérationnelle des agents"
domain: security
rules: true
files: ["core/src/main/java/com/nexus/context/**"]
---

# Séparer les instructions contextuelles de la configuration opérationnelle des agents

## Context

Un dépôt peut contenir des instructions destinées au travail sur le code (`AGENTS.md`, `CLAUDE.md`) et des configurations opérationnelles qui règlent un outil : permissions, hooks, serveurs MCP, modèle, variables d'environnement (`.claude/settings.json`, `.mcp.json`).

Injecter une configuration opérationnelle dans un contexte peut exposer des chemins locaux ou des secrets, consommer le budget et laisser croire que NEXUS doit l'exécuter.

### Critères de décision

Analyse du 2026-12-22, d'après les facteurs de décision de l'époque ; le premier critère prime :

1. sécurité locale et absence d'exécution implicite ;
2. contexte minimal ;
3. compatibilité avec les projets déjà configurés ;
4. explicabilité.

### Alternatives

Étudiées à l'époque (2026-07-19), évaluées dans l'analyse du 2026-12-22 :

- **Injecter tout `.github`, `.claude` et assimilés** — aucune perte, mais secrets, bruit et permissions dans le contexte.
- **Ignorer les configurations opérationnelles** — sûr, mais cache à l'utilisateur leur présence.
- **Confier leur interprétation au LLM** — envoie leur contenu au modèle, de façon non déterministe.

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

NEXUS sélectionne les sources contextuelles et ne fait que détecter et signaler les configurations opérationnelles. Leur contenu brut n'est jamais injecté automatiquement, ce qui évite fuite et exécution.

| Catégorie | Fichiers | Traitement |
|---|---|---|
| Sources contextuelles | `AGENTS.md`, `AGENT.md`, `CLAUDE.md`, `.claude/CLAUDE.md`, `GEMINI.md`, `.github/copilot-instructions.md`, `.github/instructions/**/*.instructions.md`, documentation Markdown pertinente, fichiers référencés explicitement par une instruction prise en charge | sélection et intégration possibles |
| Configurations opérationnelles | `.claude/settings.json`, `.claude/settings.local.json`, `.mcp.json`, permissions, hooks, serveurs MCP, modèle, variables d'environnement | détection et signalement |

- NEXUS ne lance aucun hook, ne démarre aucun serveur MCP et ne change pas des permissions en instructions.
- Une directive native qui désigne du contexte (`@docs/architecture.md`, `applyTo`) est interprétée par un provider qui la comprend et l'interprète de manière sûre, jamais par le LLM.
- Les configurations détectées apparaissent dans les métadonnées de diagnostic, sous `nativeConfigurationsDetected`.
- Une variante locale comme `.claude/settings.local.json` n'est jamais une source portable par défaut.

Périmètre : `com.nexus.context`. Hors périmètre : modèle commun des instructions ([ARCH-0078](ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.md)).

## Do's and Don'ts

### Do

- Sélectionner les seules sources contextuelles du tableau.
- Signaler les configurations opérationnelles dans les métadonnées de diagnostic.
- Confier une directive contextuelle à un provider qui la comprend.

### Don't

- Ne pas injecter automatiquement le contenu brut d'une configuration opérationnelle.
- Ne lancer aucun hook ni serveur MCP, et ne pas transformer des permissions en instructions.
- Ne pas demander au LLM d'interpréter un JSON de configuration.
- Ne pas faire d'une variante locale non versionnée une source portable par défaut.

## Consequences

### Positive

- NEXUS tient compte de l'existant sans l'exécuter.
- Le risque de fuite baisse et le budget reste au contexte utile.
- Un adaptateur peut exploiter les métadonnées sans changer le cœur.

### Negative

- Certains réglages propres à un outil ne sont pas reproduits.
- Un contexte caché dans une configuration propriétaire demande un provider.
- Détecter un fichier ne veut pas dire en comprendre toutes les options.

### Risks

- Un secret est injecté depuis un JSON de réglages : contenu brut jamais injecté par défaut.
- Un contexte déclaré dans une configuration est perdu : provider ciblé quand la convention est documentée.
- Un hook s'exécute par accident : découverte en lecture seule.
- Un serveur MCP configuré est pris pour un contexte : il est signalé, pas démarré.

### Réversibilité

Une source passe d'une catégorie à l'autre par son provider, sans migration. Réexaminer la décision si un standard portable de configuration contextuelle s'impose, si l'adaptateur MCP doit exposer une partie structurée des configurations ou si des projets réels montrent qu'elles contiennent des informations indispensables au ranking.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `SEC-0033-separer-instructions-contextuelles-et-configuration-operationnelle-des-agents.rules.ts` / `context-build-runs-no-hook-or-mcp-server` : aucun processus ni SDK MCP dans `com.nexus.context`. La signature `ProcessBuilder runInShell(…)` de `NonExecutingFileSystem` est admise quand son corps ne fait que lever le refus : le type est imposé par JGit et aucun processus n'est construit.
- `NativeContextSourcesIntegrationTest` : `.claude/CLAUDE.md` retenu, contenu de `.claude/settings.json` absent, présence signalée.
- `NativeProjectCustomizationDetectorTest` : symlinks finaux et d'ancêtre refusés.

### Manual Enforcement

- La revue vérifie le classement de tout nouveau fichier natif.

### Écarts constatés

- Constat du 2026-10-29, vérifié le 2026-12-22 : la métadonnée s'appelle `nativeCustomizationsDetected` dans le code et la sortie publique, et non `nativeConfigurationsDetected`.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : décision liée [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md).
- Complété par : [SEC-0094](SEC-0094-marquer-le-contenu-de-contexte-issu-du-depot-comme-non-fiable.md).
- Remplace : — · Remplacé par : —
