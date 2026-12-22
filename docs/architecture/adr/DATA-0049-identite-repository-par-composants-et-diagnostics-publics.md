---
id: DATA-0049
title: "Identité repository par composants et diagnostics publics"
domain: data
rules: false
---

# Identité repository par composants et diagnostics publics

## Context

Remplacer `\` par `/` dans les chemins confond, sous POSIX, le fichier `a\b.java` avec `a/b.java`. L'ambiguïté touche l'identité SQLite, les index dérivés et les relectures, et une clé ainsi produite ne permet pas de retrouver le fichier d'origine. Les diagnostics en texte libre peuvent aussi exposer la fin d'un chemin interne qui contient des espaces.

L'ADR d'origine (2026-09-09) ne mentionne aucune alternative étudiée.

## Decision

**Statut : acceptée (2026-09-09).** Responsable : propriétaire du dépôt.

`com.nexus.paths.RepositoryPath` définit seul l'identité d'un fichier : les composants de son `Path` relatif, joints par `/`. Ce choix donne une identité sans ambiguïté sur chaque système.

**Encodage et reconstruction**

- Casse, espaces et caractères de chaque composant sont conservés. Racine, composant vide, `.`, `..` et NUL sont refusés. La chaîne vide n'est admise que par `encode`, pour le scope racine.
- La reconstruction utilise le système de fichiers du projet, un composant à la fois, et refuse un composant non représentable à l'identique.
- Ce contrôle est lexical. `ProjectPathGuard` puis `SafeFileIO` gardent les accès physiques, les symlinks, la revalidation et les lectures bornées ([SEC-0082](SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md)).

**Frontières**

| Source | Règle |
|---|---|
| Système de fichiers | `fromPath` ou `encode` |
| Identité persistée | constructeur validant, puis `resolve` ou `toPath` |
| SCIP | `Document.relative_path` avec `/`, sans composant vide, `.` ni `..` ([protocole](https://github.com/sourcegraph/scip/blob/main/scip.proto)) |
| MINOS | `filePath` relatif avec `/`, sans correction ni suppression d'espaces ; appartenance exacte à la liste des fichiers NEXUS |
| Git | chaînes JGit non réinterprétées ; cibles encodées par composants pour la comparaison |
| JDT et LSP | URI `file:` puis `Path` natif avant encodage, sous les contrôles de confinement et de sélection |
| Instructions | références relatives avec `/`, validées avant résolution |
| Sortie publique | `PublicProjectPathPolicy`, distincte du contrôle d'accès |

- Le parseur des providers refuse les formes drive et UNC. Un `\` non initial dans un nom POSIX reste littéral. Aucun repli ne cherche un autre fichier.
- Le producteur MINOS historique remplaçait les séparateurs, et l'information perdue ne se répare pas. Pour un corpus qui contient un `\`, NEXUS exige `repositoryPathFormat=repository-components-v2` avant toute lecture. Les autres corpus acceptent les exports v1.

**Migration des index**

- La migration V007 supprime les fichiers indexés, donc leurs symboles et relations, incrémente les générations et remet chaque projet à `NOT_INDEXED` avec `last_indexed_at = NULL`. Projets, racines, langues et technologies restent. Aucun ancien chemin n'est deviné.
- La recherche est refusée hors de `READY` ; l'indexation suivante reconstruit complètement SQLite et Lucene avant `READY`.
- Le fingerprint porte le domaine `nexus-repository-path-v2` pour tous les corpus : un index sémantique désactivé pendant la mise à niveau ne redevient pas compatible par hasard.

**Diagnostics**

- Un diagnostic structuré sépare code, message, chemin repository et catégorie de cause. La matérialisation utilise cette projection. Les métadonnées publiques restent bornées, filtrées récursivement et fermées aux objets inconnus.
- Un chemin interne inconnu dans un texte libre fait remplacer tout le message par `[INTERNAL_PATH]` : espace, virgule ou parenthèse peuvent appartenir au nom et ne délimitent rien. Une racine connue peut être projetée en chemin relatif. Les requêtes du client restent séparées des diagnostics.

Périmètre : identités, imports et diagnostics. Hors périmètre : garanties REST, `SafeFileIO` et cache Git, qui est en mémoire.

## Do's and Don'ts

### Do

- Encoder toute identité repository par `RepositoryPath`, composant par composant.
- Refuser racine, composant vide, `.`, `..` et NUL ; n'admettre la chaîne vide que pour le scope racine.
- Reconstruire un chemin par le système de fichiers du projet et refuser un composant non représentable.
- Laisser les accès physiques à `ProjectPathGuard` puis `SafeFileIO`.
- Utiliser à chaque frontière le point d'entrée du tableau.
- Refuser les formes drive et UNC des providers.

### Don't

- Ne pas transformer un `\` POSIX en séparateur.
- Ne pas chercher un autre fichier quand un chemin provider est inconnu ou incompatible.
- Ne pas réinterpréter les chaînes JGit.

## Consequences

### Positive

- Deux fichiers distincts n'ont jamais la même identité.
- Un diagnostic ambigu ne divulgue pas la fin d'un chemin ; les producteurs structurés gardent code et chemin relatif.

### Negative

- Une réindexation complète est obligatoire après la mise à niveau.
- Un message libre ambigu perd son détail.
- Un corpus contenant un `\` exige un producteur MINOS au nouveau format.

### Risks

- Un remplacement de séparateur réapparaît : tests POSIX et revue.
- Un ancien index sémantique est réutilisé : domaine du fingerprint.
- Retour en arrière : changer l'encodage demande une nouvelle migration et une réindexation. Analyse du 2026-12-22 : réexaminer la décision si un provider ne peut pas exprimer ses chemins par composants.

## Compliance and Enforcement

### Automated Enforcement

- Tests lancés par `mvnw clean install` : `RepositoryPathTest`, `PosixPathIdentityIntegrationTest`, `SchemaMigratorRepositoryPathUpgradeTest`, `MinosProjectPathGuardTest`, `PublicProjectPathPolicyTest`, `PublicDiagnosticPolicyTest` dans `core` ; `ApiMapperPrivacyTest` (REST) et `NexusMcpNegativeContractTest` (MCP) pour `[INTERNAL_PATH]`.

### Manual Enforcement

- La revue vérifie qu'aucune identité ne passe par un remplacement de séparateur. Une règle textuelle toucherait aussi `PublicDiagnosticPolicy`, qui l'applique à une racine Windows pour filtrer la sortie.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : décisions liées [ARCH-0080](ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md), [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md), [DATA-0020](DATA-0020-versionner-le-schema-sqlite-avec-des-migrations-sql-embarquees.md).
- Remplace : — · Remplacé par : —
