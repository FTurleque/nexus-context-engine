# mcp-stdio-framing Specification

## Purpose
Définit ce que le serveur MCP répond à une ligne d'entrée qu'il ne peut pas traiter.
Documentation durable : docs/developer/mcp.md#openspec-mcp-stdio-framing

## Requirements

### Requirement: Une trame MCP illisible reçoit une erreur et la session continue
Quand une ligne reçue, dans la borne d'octets, ne se lit pas comme un message JSON-RPC, le serveur MCP SHALL répondre `-32700` pour un JSON illisible ou hors des limites du lecteur, `-32600` pour un message invalide, avec l'identifiant lu avant la rupture, puis servir la requête suivante. Sans identifiant lisible, il MUST NOT répondre. Il SHALL journaliser sur stderr les 20 premiers refus sans le contenu des trames, et sauter une ligne blanche en silence.

#### Scenario: Limites du lecteur JSON
- **GIVEN** un serveur initialisé et des requêtes `tools/call` à 1 000 puis 1 001 niveaux d'imbrication, avec un nom de clé de 50 000 puis 50 001 caractères, et avec la valeur `NaN`
- **WHEN** le serveur les reçoit l'une après l'autre
- **THEN** les requêtes à la borne sont servies, les autres reçoivent `-32700` avec leur identifiant
- **AND** la requête valide suivante est servie

#### Scenario: Identifiant illisible
- **WHEN** le serveur reçoit une ligne qui n'est pas du JSON, ou une requête dont l'identifiant entier dépasse 64 bits
- **THEN** le refus est journalisé sur stderr, aucune réponse n'est écrite et la requête suivante est servie

#### Scenario: Flot de lignes refusées
- **WHEN** le serveur reçoit des lignes blanches, puis plus de 20 lignes illisibles
- **THEN** stderr porte 20 refus, le dernier annonce que les suivants ne sont plus journalisés

### Requirement: Une trame MCP au-delà de la borne d'octets met fin au serveur
Le serveur MCP SHALL accepter une ligne de 1 048 576 octets. Au premier octet de plus, il SHALL cesser de lire l'entrée, l'écrire sur stderr et terminer son processus, comme à la fin de l'entrée. Il SHALL écrire les réponses prêtes en 5 secondes, puis s'arrêter dans les 5 suivantes.

#### Scenario: Borne d'octets
- **GIVEN** un serveur initialisé
- **WHEN** il reçoit une requête de 1 048 576 octets, puis une requête d'un octet de plus
- **THEN** la première est servie, la seconde donne un diagnostic sur stderr et le processus se termine

#### Scenario: Requête avant l'initialisation
- **GIVEN** un serveur qui a reçu un `ping` avant `initialize`
- **WHEN** l'entrée se ferme ou une trame dépasse la borne
- **THEN** le processus se termine

#### Scenario: Réponse due à la fin de l'entrée
- **WHEN** l'entrée se ferme après `initialize`, une trame refusée avec identifiant ou un appel d'outil
- **THEN** la réponse est écrite et le processus se termine
