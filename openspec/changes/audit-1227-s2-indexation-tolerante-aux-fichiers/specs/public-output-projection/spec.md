# Spec Delta

## ADDED Requirements

### Requirement: Les diagnostics d'indexation portent un code stable
Chaque diagnostic d'un rapport d'indexation SHALL commencer par un code stable en majuscules suivi de `: `, puis d'un message en français. Un diagnostic qui porte sur une entrée du projet SHALL donner son chemin relatif. Le JSON SHALL garder ses clés et ses types : `diagnostics` reste une liste de textes, identique en CLI, REST et MCP. Les textes des diagnostics `INDEX_SUPERTYPE_LIMIT`, `INDEX_REDACTION_LIMIT` et `INDEX_SEMANTIC_SEGMENT_LIMIT` SHALL rester inchangés.

#### Scenario: Rapport avec plusieurs diagnostics
- **GIVEN** un projet qui contient un fichier au-delà de la taille maximale, deux fichiers sensibles et un fichier refusé par la redaction
- **WHEN** le projet est indexé
- **THEN** chaque élément de `diagnostics` est un texte qui commence par un code suivi de `: `
- **AND** le rapport contient `fichiers sensibles non indexés : 2`, et le texte `INDEX_REDACTION_LIMIT` d'avant ce changement

#### Scenario: Intelligence de code externe invalidée
- **GIVEN** un projet avec des faits importés de MINOS
- **WHEN** une reconstruction les invalide
- **THEN** le diagnostic commence par `INDEX_EXTERNAL_INVALIDATED: ` et son message est en français

#### Scenario: Même rapport sur les trois canaux
- **GIVEN** un projet dont un fichier est illisible
- **WHEN** il est indexé par la CLI en JSON, par REST et par MCP
- **THEN** les trois rapports ont les mêmes clés et le même texte pour ce fichier, sans chemin absolu
