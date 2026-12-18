---
id: ARCH-0093
title: "Journaliser les erreurs internes avec un identifiant de corrélation et régler le niveau de journal par NEXUS_LOG_LEVEL"
domain: architecture
rules: false
---

# Journaliser les erreurs internes avec un identifiant de corrélation et régler le niveau de journal par NEXUS_LOG_LEVEL

- **Statut** : Accepted
- **Date** : 2026-12-17
- **Origine** : audit du 16/11/2026 (AUD-QUA-01, AUD-DEP-05), changement OpenSpec `audit-1116-s2-couverture-et-erreurs-tracees`
- **Complète** : [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md), [ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md), [GEN-0031](GEN-0031-packager-la-cli-dans-un-jar-autonome.md)

## Context

Avant ce changement, les mappers d'exceptions REST (`IOExceptionMapper`, `IllegalStateExceptionMapper`) et le catch générique de `NexusMcpTools` renvoyaient une erreur publique constante sans rien écrire dans un journal : un opérateur ne pouvait ni retrouver la cause d'une 500, ni rapprocher la plainte d'un client d'un événement serveur. `NexusApplication.readiness()` et `NexusReadinessCheck` avalaient de la même façon l'exception qui rend la disponibilité dégradée. Côté CLI et serveur MCP, aucun fournisseur SLF4J n'était embarqué (« No SLF4J providers were found », repli NOP, [reproduce-and-debug.md](../../developer/reproduce-and-debug.md)) et aucun réglage du niveau de journal n'existait ; la sortie standard du serveur MCP est réservée au protocole JSON-RPC.

[ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md) fixe le contrat de sortie publique et sépare données et erreurs sans figer le corps d'erreur ; [ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md) impose que l'environnement du processus ne soit lu que dans la composition root ; [GEN-0031](GEN-0031-packager-la-cli-dans-un-jar-autonome.md) fait de la CLI un JAR autonome. Les contraintes : ne rien ajouter de sensible à la réponse publique, ne rien écrire sur stdout, rester sans framework dans le cœur, et ne pas doubler le fournisseur SLF4J que Quarkus fournit côté REST.

La question est : **comment rendre une erreur interne retrouvable côté serveur sans élargir la sortie publique, et comment régler le niveau de journal de la CLI et du serveur MCP ?**

## Options envisagées

- **Identifiant de corrélation** : aucun identifiant, le client décrit l'heure (non fiable, rien à chercher) ; identifiant dérivé de la requête ou de l'exception (fuite possible de contenu, déterminisme inutile) ; **UUID aléatoire par erreur, écrit dans le journal avec l'exception et rendu au client dans un champ facultatif `correlationId`** (champ ajouté, rien retiré).
- **Façade de journalisation du cœur** : SLF4J direct (dépendance dans le cœur) ; **`System.Logger`** (JDK, aucune dépendance, déjà la règle `.claude/rules/java-core.md`).
- **Fournisseur pour les messages SLF4J des dépendances** (SDK MCP, JGit) : ne rien faire (messages perdus, avertissement NOP) ; `slf4j-jdk-platform-logging` (relie `System.Logger` vers SLF4J, sens inverse, ne remplace pas le NOP, essai fait) ; **`slf4j-jdk14`** (fournisseur SLF4J vers `java.util.logging`, cible par défaut de `System.Logger`), `optional` dans le cœur pour entrer dans le JAR ombré `cli` sans devenir transitif vers REST, direct dans `adapters/mcp-java` ; un fournisseur côté REST (doublon avec `slf4j-jboss-logmanager` de Quarkus).
- **Réglage du niveau** : `-Djava.util.logging.config.file` seul (reste possible, peu ergonomique pour un client MCP) ; **variable `NEXUS_LOG_LEVEL`** lue au démarrage ; option de ligne de commande (la CLI et le serveur MCP n'ont pas de mécanisme commun).

## Decision

**Option retenue : UUID aléatoire dans un champ `correlationId` facultatif, `System.Logger` dans le cœur, `slf4j-jdk14` pour la CLI et le serveur MCP, `NEXUS_LOG_LEVEL`.**

- `InternalFailureTrace` (cœur) journalise le code interne, un UUID aléatoire et l'exception, et rend l'identifiant. `ErrorResponse` (REST) et le résultat d'erreur d'outil MCP gagnent `correlationId`, omis quand il est nul, pour les seules erreurs internes ; `error` et `message` publics restent constants (aucun chemin, pile ni nom de classe).
- `NexusApplication.readiness()` et `NexusReadinessCheck` journalisent la cause en `WARNING` à l'apparition de la panne seulement (un `INFO` au rétablissement : le `HEALTHCHECK` Docker les rappelle en boucle), sans changer l'instantané ni la donnée `error` de la sonde.
- Le journal reçoit une copie assainie de l'exception (`LogText`) : contrôles, séparateurs de ligne Unicode et contrôles bidirectionnels remplacés, message borné à 512 points de code, pile conservée. Le contenu n'est pas expurgé.
- `NEXUS_LOG_LEVEL` (`ALL`, `TRACE`, `DEBUG`, `INFO`, `WARNING`, `ERROR`, `OFF`, casse indifférente) règle le niveau racine `java.util.logging` et celui des gestionnaires console. Absente, le niveau de la plateforme reste et les journaux des dépendances SLF4J (`io.modelcontextprotocol`, `org.eclipse.jgit`) sont limités à `WARNING` : le fonctionnement nominal n'écrit aucune ligne `INFO` (le smoke MCP de l'installateur Windows lit cette sortie). Inconnue, un avertissement (valeur assainie et tronquée) passe par le logger, donc stderr. Une valeur valide lève la limite. Lecture par `NexusConfiguration.applyLogLevelFromEnvironment()` ([ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md)), première instruction de `NexusCli.main` et `NexusMcpServer.main` ; journaux sur stderr, jamais stdout.
- `org.slf4j:slf4j-jdk14` (`slf4j.version` du POM racine) entre dans le JAR ombré `cli` (`optional` dans `core`) et dans le JAR MCP, pas dans le module REST.

Non décidé : la redaction du message d'exception journalisé, la limitation du débit des avertissements de la sonde, un format JSON, la journalisation des erreurs CLI.

## Do's and Don'ts

### Do

- Journaliser toute nouvelle erreur interne publique par `InternalFailureTrace` et ne renvoyer au client que l'identifiant, sans détail.
- Lire `NEXUS_LOG_LEVEL` uniquement par `NexusConfiguration` ; écrire les journaux de la CLI et du serveur MCP sur stderr.

### Don't

- Ne pas mettre de chemin, de pile ni de nom de classe dans une réponse portant `correlationId`, ni dériver l'identifiant de la requête ou de l'exception.
- Ne pas ajouter de fournisseur SLF4J au module REST, ni de dépendance de journalisation autre que `System.Logger` dans le cœur.

## Consequences

### Positives

- Une 500 ou une erreur d'outil se retrouve dans le journal par son identifiant, sans élargir la sortie publique.
- Les messages SLF4J de JGit et du SDK MCP atteignent stderr ; l'avertissement NOP disparaît.
- Le niveau se règle sans option de lancement, y compris depuis la configuration d'un client MCP.

### Négatives

- Le contrat public gagne un champ (facultatif) à documenter dans les trois surfaces ([rest-api.md](../../developer/rest-api.md), [mcp.md](../../developer/mcp.md)).
- Le message d'exception journalisé peut contenir un chemin absolu local (contenu non expurgé, décision) ; aux niveaux `DEBUG`, `TRACE` et `ALL`, les journaux des dépendances deviennent visibles, et le SDK MCP (`mcp-core` 2.1.0) y écrit chaque message JSON-RPC entrant en entier : arguments d'outils et chemins sur stderr, capturés par le client. `DEBUG` ne doit pas rester actif en fonctionnement normal.

### Risques

| Risque | Impact | Mesure de maîtrise |
|---|---|---|
| Journal exporté (conteneur Docker) portant des chemins ou des charges de requêtes | Moyen | Limite et avertissement documentés dans `docs/user/windows-installation.md` et `reproduce-and-debug.md` ; réserver `DEBUG` au diagnostic ; message assaini et borné |
| Version du fournisseur SLF4J désalignée de `slf4j-api` à une montée | Faible | Propriété `slf4j.version` unique ; `dependency:tree` relu à chaque montée |
| Panne durable de lecture d'index sous un `HEALTHCHECK` périodique | Faible | Journalisée au changement d'état seulement |

## Compliance and Enforcement

- Tests : `InternalErrorLoggingTest`, `InternalErrorLoggingQuarkusTest`, `ExceptionMapperDisclosureTest`, `NexusReadinessCheckTest` (REST) ; `NexusMcpToolErrorLoggingTest`, `NexusMcpNegativeContractTest`, `NexusMcpServerLifecycleTest` (MCP) ; `LogLevelConfigurationTest`, `NexusCliLogLevelProcessTest`, `NexusApplicationHardeningTest` (cœur) ; `CoreArchitectureTest` (lecture de l'environnement dans la composition root seulement).
- `scripts/self-smoke.ps1` exécute le JAR CLI ; `dependency:tree` du module REST ne contient pas `slf4j-jdk14`.
- Revue : une nouvelle réponse d'erreur publique ne porte que l'identifiant ; aucune écriture sur stdout dans la CLI et le serveur MCP.
- Aucune règle Archgate compagnon (`rules: false`).

## Conditions de réexamen

La décision est réévaluée si : le message d'exception journalisé doit être redigé ou le format passer en JSON (exigence d'un collecteur), un second fournisseur SLF4J devient nécessaire côté REST, ou le contrat d'erreur public change de forme. Une modification substantielle donne lieu à un nouvel ADR qui remplace explicitement celui-ci.

## Mise en œuvre

Livrée par la PR du changement `audit-1116-s2-couverture-et-erreurs-tracees`. Écart à la conception : `slf4j-jdk14` à la place de `slf4j-jdk-platform-logging` (sens inverse), voir [reproduce-and-debug.md](../../developer/reproduce-and-debug.md#openspec-operational-logging).

## References

- [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md), [ARCH-0086](ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.md), [GEN-0031](GEN-0031-packager-la-cli-dans-un-jar-autonome.md).
- Changement OpenSpec `openspec/changes/archive/2026-12-18-audit-1116-s2-couverture-et-erreurs-tracees/` (spec `operational-logging`).
- [reproduce-and-debug.md](../../developer/reproduce-and-debug.md#openspec-operational-logging), [rest-api.md](../../developer/rest-api.md), [mcp.md](../../developer/mcp.md).
