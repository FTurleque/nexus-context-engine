---
id: ARCH-0093
title: "Journaliser les erreurs internes avec un identifiant de corrélation et régler le niveau de journal par NEXUS_LOG_LEVEL"
domain: architecture
rules: false
---

# Journaliser les erreurs internes avec un identifiant de corrélation et régler le niveau de journal par NEXUS_LOG_LEVEL

## Context

Une erreur interne se présente au client REST ou MCP sous un message public constant, sans détail sensible ([ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md)). Sans trace côté serveur, un opérateur ne retrouve ni la cause d'une 500 ni l'événement dont un client se plaint. La CLI et le serveur MCP ont aussi besoin d'un réglage du niveau de journal, alors que `stdout` y est réservé aux données ou au protocole.

Contraintes : ne rien ajouter de sensible à la réponse publique, ne rien écrire sur `stdout`, garder le cœur sans framework, ne lire l'environnement que dans la composition root ([ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md)) et ne pas doubler le fournisseur SLF4J que Quarkus apporte à REST.

### Critères de décision

1. La sortie publique ne révèle rien de plus sur l'erreur. Ce critère prime.
2. Une erreur signalée par un client se retrouve de façon certaine dans le journal.
3. Le réglage fonctionne de la même façon pour la CLI et le serveur MCP.

Analyse du 2026-12-22, d'après les contraintes et alternatives de l'époque.

### Alternatives

Étudiées à l'époque (changement `audit-1116-s2-couverture-et-erreurs-tracees`) :

- **Aucun identifiant** — l'heure donnée par le client ne permet pas une recherche fiable.
- **Identifiant dérivé de la requête ou de l'exception** — peut révéler du contenu.
- **SLF4J direct dans le cœur** — ajoute une dépendance que `System.Logger` évite.
- **`slf4j-jdk-platform-logging`** — relie `System.Logger` vers SLF4J, le sens inverse du besoin (essai fait).
- **Fournisseur SLF4J dans le module REST** — double celui de Quarkus.
- **`-Djava.util.logging.config.file` seul** — reste possible, mais peu pratique depuis un client MCP.
- **Option de ligne de commande** — la CLI et le serveur MCP n'ont pas de mécanisme commun.

## Decision

**Statut : acceptée (2026-12-17).** Responsable : propriétaire du dépôt.

Chaque erreur interne reçoit un UUID aléatoire, écrit dans le journal avec l'exception et rendu au client dans `correlationId`. `NEXUS_LOG_LEVEL` règle le niveau de journal de la CLI et du serveur MCP. Un identifiant aléatoire relie les deux côtés sans rien révéler.

- **Trace** : `InternalFailureTrace` (cœur) journalise par `System.Logger` le code interne, l'UUID et l'exception. `ErrorResponse` (REST) et l'erreur d'outil MCP portent `correlationId` pour les seules erreurs internes ; le champ est omis sinon. `error` et `message` restent constants, sans chemin, pile ni nom de classe.
- **Disponibilité** : `NexusApplication.readiness()` et `NexusReadinessCheck` journalisent la cause en `WARNING` à l'apparition de la panne et en `INFO` au rétablissement, pas à chaque appel de la sonde. L'instantané et la donnée `error` ne changent pas.
- **Assainissement** : le journal reçoit une copie de l'exception où `LogText` remplace les caractères de contrôle, les séparateurs de ligne Unicode et les contrôles bidirectionnels, et borne le message à 512 points de code. La pile est conservée. Le contenu n'est pas expurgé.
- **Niveau** : `NEXUS_LOG_LEVEL` accepte `ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR` et `OFF`, sans tenir compte de la casse. Elle règle le niveau racine `java.util.logging` et celui des gestionnaires console.
  - Absente : le niveau de la plateforme reste et les dépendances SLF4J (`io.modelcontextprotocol`, `org.eclipse.jgit`) sont limitées à `WARNING`, donc le fonctionnement nominal n'écrit aucune ligne `INFO`.
  - Valide : elle lève cette limite.
  - Inconnue : un avertissement, à la valeur assainie et tronquée, part sur `stderr`.
- **Lecture** : `NexusConfiguration.applyLogLevelFromEnvironment()` est la première instruction de `NexusCli.main` et de `NexusMcpServer.main`. Les journaux vont sur `stderr`, jamais sur `stdout`.
- **Fournisseur SLF4J** : `org.slf4j:slf4j-jdk14` entre dans le JAR ombré `cli` (`optional` dans `core`) et dans le JAR MCP, pas dans le module REST.

Périmètre : cœur, CLI, serveur MCP et réponses d'erreur REST et MCP. Hors périmètre : redaction du message journalisé, limitation du débit des avertissements de la sonde, format JSON, journalisation des erreurs CLI.

## Do's and Don'ts

### Do

- Journaliser toute nouvelle erreur interne publique par `InternalFailureTrace` et ne rendre au client que l'identifiant.
- Lire `NEXUS_LOG_LEVEL` par `NexusConfiguration` seulement.
- Écrire les journaux de la CLI et du serveur MCP sur `stderr`.

### Don't

- Ne pas mettre de chemin, de pile ni de nom de classe dans une réponse qui porte `correlationId`.
- Ne pas dériver l'identifiant de la requête ou de l'exception.
- Ne pas ajouter de fournisseur SLF4J au module REST.
- Ne pas ajouter au cœur de dépendance de journalisation autre que `System.Logger`.

## Consequences

### Positive

- Une 500 ou une erreur d'outil se retrouve dans le journal par son identifiant.
- Les messages SLF4J de JGit et du SDK MCP atteignent `stderr`.
- Le niveau se règle sans option de lancement, y compris depuis un client MCP.

### Negative

- Le contrat public compte un champ facultatif de plus, à documenter sur chaque surface.
- Le message journalisé peut contenir un chemin absolu local.
- À `DEBUG`, `TRACE` ou `ALL`, le SDK MCP écrit chaque message JSON-RPC entrant en entier : arguments d'outils et chemins arrivent sur `stderr`, que le client capture.

### Risks

- Un journal exporté contient des chemins ou des charges de requêtes : réserver `DEBUG` au diagnostic, comme le documentent [windows-installation.md](../../user/windows-installation.md) et [reproduce-and-debug.md](../../developer/reproduce-and-debug.md).
- Le fournisseur SLF4J se désaligne de `slf4j-api` : version unique `slf4j.version`, `dependency:tree` relu à chaque montée.
- Une panne durable inonde le journal : elle n'est écrite qu'au changement d'état.

### Réversibilité

`correlationId` est facultatif, mais un client peut s'y fier : le retirer change le contrat public. Réexaminer la décision si le message journalisé doit être expurgé ou passer en JSON, si REST a besoin d'un second fournisseur SLF4J ou si le contrat d'erreur change de forme.

## Compliance and Enforcement

### Automated Enforcement

- Tests REST (`InternalErrorLoggingTest`, `InternalErrorLoggingQuarkusTest`, `ExceptionMapperDisclosureTest`, `NexusReadinessCheckTest`), MCP (`NexusMcpToolErrorLoggingTest`, `NexusMcpNegativeContractTest`, `NexusMcpServerLifecycleTest`) et cœur (`LogLevelConfigurationTest`, `NexusCliLogLevelProcessTest`, `NexusApplicationHardeningTest`).
- `CoreArchitectureTest` : lecture de l'environnement dans la composition root seulement.
- `scripts/self-smoke.ps1` : exécute le JAR CLI. Aucune règle Archgate compagnon.

### Manual Enforcement

- La revue vérifie qu'une nouvelle erreur publique ne porte que l'identifiant, que rien n'écrit sur `stdout` et que le `dependency:tree` du module REST ne contient pas `slf4j-jdk14`.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-12-18-audit-1116-s2-couverture-et-erreurs-tracees/` (spécification `operational-logging`).
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : audit du 2026-11-16 (AUD-QUA-01, AUD-DEP-05) ; [journalisation](../../developer/reproduce-and-debug.md#openspec-operational-logging), [REST](../../developer/rest-api.md), [MCP](../../developer/mcp.md).
- Complète : [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md), [ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md), [GEN-0031](GEN-0031-packager-la-cli-dans-un-jar-autonome.md).
- Remplace : — · Remplacé par : —
