# Proposition

## Why

Avec un réglage invalide, le conteneur REST restait « healthy » alors que l'API répondait 500. Un modèle Ollama remplacé sous le même tag laissait l'index sémantique compatible et mêlait deux espaces vectoriels.

## What Changes

- [Exigence] L'adaptateur REST échoue au démarrage sur un réglage invalide, sans répéter de valeur ni de chemin.
- [Exigence] La provenance sémantique porte l'empreinte du modèle ; aucun vecteur n'est écrit sans modèle vérifié.

## Type de changement

fonctionnel. Parties : Adaptateurs, Recherche et classement. Effet coûteux à inverser : un index Ollama existant est recalculé une fois.

## Périmètre et exclusions

**Dans le périmètre :** démarrage REST ; recherche et indexation sémantiques, communes à la CLI, REST et MCP.

**Hors périmètre :** schéma SQLite, index lexical, démarrage de la CLI et du serveur MCP, erreurs de contrat de `/api/embed`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `semantic-embedding-indexing`: empreinte du modèle et nouveaux motifs de signal absent.
- `operational-logging`: échec au démarrage REST.

## Impact

`com.nexus.search.semantic`, `adapters/rest-quarkus`, `ContextDiscoveryLimits`. DATA-0100 (proposée).

## Questions ouvertes

Aucune.
