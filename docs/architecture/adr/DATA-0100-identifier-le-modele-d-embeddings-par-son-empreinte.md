---
id: DATA-0100
title: "Identifier le modèle d'embeddings par son empreinte dans la provenance de l'index sémantique"
domain: data
rules: false
---

# Identifier le modèle d'embeddings par son empreinte dans la provenance de l'index sémantique

## Context

Chaque commit de l'index sémantique porte sa provenance, et un index ne sert que si elle égale celle attendue ([DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md), [provenance des index](../../developer/index-provenance.md)). Elle ne portait que le nom du modèle. Un tag Ollama est mutable : un modèle remplacé sous le même tag, à dimensions égales, laissait l'index compatible, et une indexation incrémentale mêlait deux espaces vectoriels sans signal (limite relevée dans [recherche sémantique](../../developer/semantic-search.md)). La liste `/api/tags` d'Ollama donne l'empreinte (`digest`) du manifeste de chaque modèle local.

Alternatives (analyse du 2026-12-30) : demander un `--rebuild` manuel après chaque changement de modèle (l'oubli reste sans signal) ; comparer le vecteur d'un texte témoin (un embedding de plus par recherche, et une égalité de flottants non garantie d'une machine à l'autre) ; lire l'empreinte une fois et la garder en cache dans les processus longs (le mélange redevient possible pendant la durée du cache).

## Decision

**Statut : acceptée (2026-12-30).** Responsable : propriétaire du dépôt.

La provenance de l'index sémantique porte l'empreinte du modèle quand le fournisseur la donne (`EmbeddingProvider#modelDigest`). Le critère décisif est qu'aucun vecteur d'un autre modèle ne doit être comparé ni ajouté à l'index.

- Une empreinte différente, apparue ou disparue rend l'index incompatible : la recherche n'en tire aucun candidat, l'indexation suivante recalcule tous les vecteurs.
- L'empreinte est demandée à chaque recherche sémantique, une fois par requête, fédération comprise, sans cache.
- Sans empreinte lisible, la recherche perd son seul signal sémantique ; une indexation incrémentale qui ne vectorise rien garde l'empreinte de l'index ; une indexation qui vectorise échoue tant que le modèle n'est pas vérifié.
- L'empreinte est relue avant la publication : un modèle remplacé pendant l'indexation la fait échouer. Une relecture sans réponse la fait échouer aussi, et les vecteurs calculés sont perdus.
- Un fournisseur sans empreinte, dont un serveur qui répond 404, 405 ou 501 à `/api/tags`, garde l'identité par le nom. Tout autre statut hors 2xx est une indisponibilité.
- La lecture est bornée à 1 MiB, comme `/api/embed`, et à 10 s.

Périmètre : `com.nexus.search.semantic`, données de commit de l'index sémantique. Hors périmètre : schéma SQLite, index lexical, profil `content-vN`, contrats CLI, REST et MCP.

## Do's and Don'ts

### Do
- Ajouter à la provenance tout ce qui change l'espace vectoriel.
- Vérifier le modèle avant d'écrire un vecteur à côté d'anciens.

### Don't
- Ne pas servir ni compléter un index dont le modèle n'est pas vérifié.
- Ne pas mettre l'empreinte en cache au-delà d'une requête.

## Consequences

### Positive
- Un modèle remplacé sous le même tag est détecté sans action de l'utilisateur.

### Negative
- Un appel `GET /api/tags` par recherche sémantique.
- Un index Ollama écrit avant ce changement est recalculé une fois.
- Un `ollama pull` qui publie un nouveau manifeste recalcule tous les vecteurs, même si les poids sont équivalents.

### Risks
- Un remplacement entre la lecture de l'empreinte et l'embedding d'une requête échappe à cette requête seulement ; la suivante le voit.
- Un remplacement puis un retour au premier modèle entre deux lectures d'une indexation n'est pas vu.

## Compliance and Enforcement

### Automated Enforcement
- `SemanticModelReplacementTest` et `OllamaModelDigestTest` (module `core`, build Maven). Aucune règle Archgate.

### Manual Enforcement
- La revue vérifie qu'un nouveau fournisseur d'embeddings donne une empreinte, ou dit pourquoi il ne le peut pas.

## References

- Complète : [DATA-0074](DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md), [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md)
- Documentation : [recherche sémantique](../../developer/semantic-search.md), [provenance des index](../../developer/index-provenance.md)
