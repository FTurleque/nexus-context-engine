# Proposition

## Why

L'issue #217 (10 septembre 2026) demande de découper le connecteur JDT LS, qui concentrait alors session, protocole, collecte et conversion. Une grande partie est faite depuis : `core/src/main/java/com/nexus/index/jdt/` compte douze classes. Il reste une classe de 378 lignes, qui porte à la fois la configuration, les contrats internes et une méthode `analyze` de 83 lignes, inscrite dans la liste des méthodes trop longues.

Faits relus au HEAD `f9262740` de `main` (27/12/2026).

## What Changes

État de l'issue #217 :

| Demande de l'issue | État | Où |
|---|---|---|
| Cadrage JSON-RPC borné | fait | `JdtJsonRpcFrameReader` |
| Cycle de vie, identifiants, délais, file bornée | fait, dans une seule classe | `JdtStdioSession` |
| Messages LSP | fait | `JdtDocumentMessages`, `JdtWorkspaceMessages` |
| Collecte des relations et hiérarchies | fait | `JdtRelationCollector` |
| Conversion des symboles et des positions | fait | `JdtSymbolMapper`, `JdtLocationMapper` |
| Lancement et confiance dans la frontière du processus | fait | `JdtProcessLauncher`, `BoundedJdtProcessBuilder` |
| Collecte des symboles hors du fournisseur | **reste** | `JdtLanguageServerCodeIntelligenceProvider#analyze` |
| Fournisseur réduit à l'orchestration | **reste** | même classe |

Critères d'acceptation : « protocole et conversion testables isolément » est rempli pour le cadrage et la conversion ; « collecte testable isolément » l'est pour les relations, pas pour les symboles ; « le fournisseur devient principalement un orchestrateur » n'est pas rempli.

- [Existant vérifié] `analyze` (`JdtLanguageServerCodeIntelligenceProvider.java:123`) choisit les fichiers, ouvre les documents, collecte les symboles, choisit ceux à interroger, répartit les relations et assemble le résultat.
- [Existant vérifié] La même classe porte la lecture des variables `NEXUS_JDTLS_*`, le record `Configuration` et sa résolution de fichiers, `SnapshotLimits`, `Session` et `SessionFactory`. Quatre classes du package importent ces types imbriqués : la dépendance va des collaborateurs vers le fournisseur.
- [Proposition] Sortir la configuration, les contrats internes, la sélection des fichiers et la collecte des symboles. `analyze` ne fait plus qu'enchaîner ces étapes et sort de `core/src/test/resources/architecture/long-methods.txt`.
- [Existant vérifié] La liste des méthodes longues contient deux entrées, dont `analyze` (`docs/developer/architecture-implementation.md:473`).

## Type de changement

outillage (réorganisation interne, sans effet observable) : profil court, `skip_specs: true`.

## Périmètre et exclusions

**Dans le périmètre :**

- Partie « Intelligence de code externe », package `com.nexus.index.jdt`, et les deux classes de composition qui lisent la configuration JDT.

**Hors périmètre :**

- Tout comportement observable : variables, bornes, délais, messages d'erreur, ordre des requêtes LSP, contenu du snapshot.
- La confiance par racine canonique, la liste des variables d'environnement transmises et la destruction du processus.
- Le découpage de `JdtStdioSession` (voir `design.md`, « Décisions »).

**Dépendances entre changes :** après `audit-1227-s5-frontieres-et-contrats-types`, qui réduit les constructeurs publics de la même classe (AUD-ARC-05). `audit-1227-s2-indexation-tolerante-aux-fichiers` modifie aussi le contrôle des méthodes longues (AUD-QUA-07) : reprendre son format de liste.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

Aucune : aucun comportement exigé ne change.

## Impact

- Code : `core/src/main/java/com/nexus/index/jdt/`, `core/src/main/java/com/nexus/application/NexusConfiguration.java`, `NexusApplicationFactory.java`.
- Contrôles : `core/src/test/resources/architecture/long-methods.txt` et la règle `jdt-cost-bounds-match-decision` d'ARCH-0080, qui lit quatre constantes dans la classe du fournisseur.
- Documentation durable : `docs/developer/architecture-implementation.md`.
- Surfaces CLI, REST et MCP : aucun effet. Rien n'est coûteux à inverser.
