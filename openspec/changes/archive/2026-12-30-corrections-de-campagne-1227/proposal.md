# Proposition

## Why

La campagne AUDIT-1227 a relevé des défauts qui rendent NEXUS muet ou font échouer un projet entier pour une seule entrée. Leur correction crée cinq règles observables qu'aucune spec n'énonce.

## What Changes

- [Exigence] Une trame MCP que le lecteur JSON refuse reçoit une erreur JSON-RPC, et la session continue. Le SDK fermait la session sans arrêter le processus.
- [Exigence] Une trame au-delà de la borne d'octets met fin au processus : comportement existant, désormais énoncé.
- [Exigence] Une jonction qui ne mène à aucun répertoire est écartée seule à l'indexation.
- [Exigence] Une instruction, un skill ou une personnalisation écarté par une jonction est signalé une fois.
- [Exigence] Un tube nommé est refusé à la lecture sans attente.

## Type de changement

fonctionnel : profil court.

## Périmètre et exclusions

**Dans le périmètre :** Adaptateurs (serveur MCP), Projets et indexation, Contexte, Sécurité et sortie publique.

**Hors périmètre :** les bornes elles-mêmes, inchangées ; les corrections internes de JDT LS, des diagnostics publics et de l'outillage, qui ne créent aucune règle observable nouvelle.

## Capabilities

### New Capabilities

- `mcp-stdio-framing`: réponse du serveur MCP à une ligne d'entrée qu'il ne peut pas traiter.

### Modified Capabilities

- `project-indexing-exclusions`: jonction sans cible.
- `project-path-confinement`: signalement des instructions et des skills écartés.
- `safe-file-reads`: entrée non régulière.

## Impact

- Code : `adapters/mcp-java`, `com.nexus.index.scan`, `com.nexus.context.source`, `com.nexus.security`.
- Aucune migration, dépendance ni borne modifiée. Un contexte peut porter des diagnostics de plus.

## Questions ouvertes

Aucune.
