---
id: BE-0083
title: "Appliquer des règles d'exclusion du scan de type gitignore, avec des exclusions intégrées"
domain: backend
rules: true
---

# Appliquer des règles d'exclusion du scan de type gitignore, avec des exclusions intégrées

## Context

Le scan doit écarter les fichiers ignorés par le projet, les contenus générés et les fichiers sensibles. La syntaxe `.gitignore` est subtile (jokers, `**`, négations, fichiers imbriqués), et `.nexusignore` doit reprendre la même grammaire.

Certains répertoires doivent être exclus sans configuration. Claude Code crée ses worktrees sous `.claude/worktrees/<nom>/` : chacun est une copie complète du dépôt, qui concurrence l'original dans l'index et les contextes. Il ne les déclare que dans `.git/info/exclude`, que NEXUS ne lit pas. Le reste de `.claude/` doit rester découvrable.

### Critères de décision

1. L'index est le même sur chaque machine pour un même contenu de dépôt. Ce critère prime.
2. La sémantique est celle de Git, sans exécutable externe.
3. Une exclusion intégrée ne touche aucun contenu légitime voisin.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([BE-0021](../../project/history/adr/BE-0021-reutiliser-jgit-pour-les-regles-gitignore-et-nexusignore.md), [BE-0058](../../project/history/adr/BE-0058-exclure-les-worktrees-claude-code-du-scan-par-defaut.md)) :

- **Moteur d'ignore** : syntaxe propriétaire (nouvelle convention à maintenir) ; conversion vers `PathMatcher` (sémantique incomplète) ; `git check-ignore` (Git obligatoire, appels coûteux).
- **Worktrees Claude Code** : `worktrees` dans `BUILT_IN_DIRECTORIES` (exclut aussi `docs/worktrees/`) ; lecture de `.git/info/exclude` ou de `git worktree list` (index différent selon la machine) ; motif JGit synthétique (exposé aux négations).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Le moteur d'ignore de JGit évalue `.gitignore` et `.nexusignore`, et des exclusions intégrées s'appliquent avant eux, dont la suite de segments `.claude`, `worktrees`. Ce choix reprend la sémantique Git en Java pur et ne dépend pas de la copie de travail.

**Règles d'ignore**

1. Les règles héritées des répertoires parents sont évaluées.
2. Les `.gitignore` et `.nexusignore` du répertoire courant sont chargés pour ses descendants.
3. La règle applicable la plus spécifique complète ou annule la précédente, selon la sémantique Git.

JGit ne sert ici qu'à cette sémantique ; l'exécutable `git` n'est pas requis.

**Exclusions intégrées**

- Elles priment sur les fichiers d'ignore : aucune règle, négation comprise, ne réintègre un chemin qu'elles excluent.
- `BUILT_IN_DIRECTORIES` contient des noms d'un seul segment, exclus à toute profondeur : au minimum `.git`, `.idea`, `.gradle`, `target`, `build`, `out`, `node_modules`, `dist`, `coverage` et équivalents configurés.
- Les fichiers sensibles évidents sont exclus : `.env`, clés privées, conteneurs de certificats. `.nexusignore` permet d'en ajouter.
- `BUILT_IN_DIRECTORY_SEQUENCES` contient la seule suite `.claude`, `worktrees`. Tout chemin relatif dont deux segments consécutifs la forment, en minuscules (`Locale.ROOT`), est exclu à toute profondeur.
- Restent indexables les autres chemins de `.claude/`, les noms proches (`.claude/worktrees-notes.md`) et un `worktrees` hors de `.claude`.

Une nouvelle suite de segments passe par un ADR. Une nouvelle exclusion ne demande aucune migration : la réindexation suivante retire les fichiers concernés.

Périmètre : `com.nexus.index.scan` et `com.nexus.scan.rules`. Hors périmètre : exclusion d'autres outils (`.cursor/`, `.codex/`, `.aider*`) et liste configurable.

## Do's and Don'ts

### Do

- Évaluer `.gitignore` et `.nexusignore` avec JGit, par règles scopées à chaque répertoire.
- Appliquer d'abord les exclusions intégrées, fichiers sensibles compris.
- Exclure `.claude` suivi de `worktrees`, sans casse et à toute profondeur.
- Exprimer toute exclusion de plusieurs segments dans `BUILT_IN_DIRECTORY_SEQUENCES`.
- Laisser le reste de `.claude/` aux règles habituelles.

### Don't

- Ne pas utiliser JGit dans le scanner pour autre chose que l'ignore, ni `PathMatcher`, ni l'exécutable `git`.
- Ne pas ajouter `worktrees` seul ou `.claude` seul à `BUILT_IN_DIRECTORIES`.
- Ne pas lire `.git/info/exclude` ni `git worktree list`.
- Ne pas laisser une négation réintégrer un chemin d'une exclusion intégrée.

## Consequences

### Positive

- La grammaire Git n'est pas réimplémentée et `.nexusignore` se comprend immédiatement.
- Un projet qui utilise des worktrees Claude Code est protégé sans configuration.
- L'index ne dépend pas de la machine.

### Negative

- JGit pèse plusieurs mégaoctets pour un besoin ciblé.
- Un projet ne peut pas annuler une exclusion intégrée, ni indexer du contenu versionné sous `.claude/worktrees` ou `.Claude/WorkTrees`.

### Risks

- Un écart avec Git : tests de négations, de `**` et de fichiers imbriqués.
- Un répertoire ignoré contient une négation profonde : `SKIP_SUBTREE` suit la sémantique Git.
- Un fichier légitime est exclu : liste intégrée prudente.
- Un autre outil place ses worktrees ailleurs : un nouvel ADR ajoute la suite.

### Réversibilité

Le moteur d'ignore se remplace derrière `ProjectIgnoreMatcher`, avec une réindexation. Réexaminer la décision si JGit impose un Java incompatible, si son API d'ignore devient instable, si une bibliothèque plus légère prouve une meilleure compatibilité, si Claude Code déplace ses worktrees, si d'autres outils posent le même problème ou si des exclusions configurables deviennent nécessaires.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.rules.ts` / `scanner-ignore-rules-use-jgit` : `ProjectIgnoreMatcher` utilise `IgnoreNode` ; aucun autre usage de JGit, aucun `PathMatcher`, aucun processus dans les deux packages.
- Tests de `core` : `ProjectScannerTest`, `ProjectIgnoreMatcherBuiltInExclusionTest`, `ProjectIgnoreMatcherBudgetTest`, `ProjectIgnoreMatcherSensitiveSuffixTest`, lancés par `./mvnw clean install`.
- `scripts/self-smoke.ps1`, étape 9 : le contexte du dépôt NEXUS retient son propre `AGENTS.md`.

### Manual Enforcement

- La revue vérifie qu'une exclusion de plusieurs segments a son ADR et qu'aucune configuration locale à la copie de travail n'est lue.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-10-30-exclude-claude-worktrees-by-default/` ; spécification `openspec/specs/project-indexing-exclusions/`.
- Vues arc42 : [section 5, vue des blocs](../arc42/05-vue-blocs.md).
- Étude ou PR : [pipeline d'indexation](../../developer/indexing-pipeline.md) ; décision liée [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md).
- Remplace : [BE-0021](../../project/history/adr/BE-0021-reutiliser-jgit-pour-les-regles-gitignore-et-nexusignore.md), [BE-0058](../../project/history/adr/BE-0058-exclure-les-worktrees-claude-code-du-scan-par-defaut.md) · Remplacé par : —
