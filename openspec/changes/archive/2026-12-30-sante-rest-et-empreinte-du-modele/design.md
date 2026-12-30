# Design

**Profil :** complet.

## Contexte

- [Existant vérifié] La sonde du conteneur ne lit que `/q/health/live` et `NexusApplication` s'ouvrait à la première requête.
- [Existant vérifié] La provenance sémantique ne portait que le nom du modèle.

## Objectifs / Hors objectifs

**Objectifs :** un réglage invalide se voit au démarrage ; aucun vecteur d'un autre modèle n'est ajouté ni comparé.

**Hors objectifs :** mettre l'empreinte en cache, changer la sonde du conteneur.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question | Parties | Exigences | Destination durable |
|---|---|---|---|---|---|
| Vérification du modèle | UML, séquence | Quand l'empreinte est-elle lue ? | Recherche et classement | Aucun vecteur n'est écrit sans modèle vérifié | arc42 06 |
| Composants | non applicable | aucune dépendance ni port réseau nouveau entre parties | — | — | — |

| Élément | Rôle |
|---|---|
| `SemanticIndexingService` | compare, vérifie avant le premier vecteur et avant la publication |
| `SemanticSearchStrategy` | vérifie l'index local, puis le modèle servi |
| `OllamaEmbeddingProvider` | lit `/api/tags`, borné en taille et en temps |
| `NexusApiApplicationService` | ouvre l'application au démarrage |

## Modèle de domaine et invariants

`SemanticIndexProvenance` gagne l'empreinte, vide quand le fournisseur n'en donne pas.

## Traitements et interactions

```mermaid
sequenceDiagram
    participant S as SemanticIndexingService
    participant I as SemanticSearchIndex
    participant O as Ollama
    S->>I: empreinte de l'index
    S->>O: GET /api/tags avant le premier vecteur
    alt illisible ou différente
        S-->>S: échec, rien n'est publié
    else égale
        S->>O: POST /api/embed
        S->>O: GET /api/tags avant la publication
        S->>I: commit
    end
```

L'exigence couverte est « Aucun vecteur n'est écrit sans modèle vérifié ».

## Décisions

- [Décision] DATA-0100 (proposée) : empreinte dans la provenance, sans cache.
- [Décision] Une mise à jour part de l'empreinte de l'index, jamais de la dernière lecture : la comparaison et l'écriture lisent séparément.
- [Décision] La forme des erreurs d'embedding de la requête ne change pas : une erreur de contrat reste bloquante.

## Risques / Compromis

- [Risque] Une relecture en échec avant publication perd une vectorisation → assumé, l'indexation se relance.

## Stratégie de vérification

Tests JUnit des modules `core` et `adapters/rest-quarkus`.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `semantic-embedding-indexing › L'index sémantique identifie le modèle par son empreinte` | tous | Modèle de domaine | 1.1 | `SemanticModelReplacementTest`, `OllamaModelDigestTest` |
| `semantic-embedding-indexing › Aucun vecteur n'est écrit sans modèle vérifié` | tous | Traitements | 1.1 | `SemanticModelReplacementTest` |
| `operational-logging › Un réglage invalide empêche le démarrage de l'adaptateur REST` | tous | Composants | 1.2 | `NexusApiApplicationServiceStartupTest` |
