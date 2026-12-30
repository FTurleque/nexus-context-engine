# Proposition

## Why

L'audit du 27/12/2026 relève six écarts de structure dans le cœur. Aucun ne casse une réponse aujourd'hui, sauf un code de sortie faux. Mais chacun laisse deux parties du code diverger sans que rien ne le signale : règles copiées cinq fois, erreur reconnue par le texte d'un message, métadonnées sans type, constructeurs qui sautent un contrôle.

Deux changes prévus s'appuient sur ce travail : `comparer-deux-contextes` lit les métadonnées typées, `jdt-ls-decoupage-du-fournisseur` part d'un constructeur unique.

Faits relus au HEAD `f9262740` de `main`.

## What Changes

| Constat | Fait relu | Traitement |
|---|---|---|
| AUD-ARC-01 | [Existant vérifié] `isGenericSearchEligible` est écrit cinq fois (`IndexDocumentPublisher.java:281`, `SymbolSearchStrategy.java:116`, `SemanticSearchStrategy.java:256`, `LuceneFileSearchStrategy.java:64`, `GraphCandidateEnricher.java:112`). Le type d'un candidat est calculé trois fois, et le graphe oublie DOCUMENTATION (`GraphCandidateEnricher.java:104`). La liste SQL des genres de type est écrite quatre fois. | Une règle par question : `FileCategory` dit si un fichier est cherchable, `CandidateType` se déduit de la catégorie en un seul endroit, une constante SQL porte les genres de type. Le graphe rend DOCUMENTATION. |
| AUD-ARC-02 | [Existant vérifié] `NexusCli.java:171` cherche « 128 MiB transport limit » ; le message produit est en français (`MinosPayloadReader.java:62`). La branche est morte et le code de sortie vaut 1 au lieu de 2. `IllegalArgumentExceptionMapper.java:15-56` analyse le texte de `QueryPolicy.java:46-51`. | Deux exceptions typées. La CLI et REST les reconnaissent par leur type. |
| AUD-ARC-04 | [Existant vérifié] `com.nexus.security` réunit 23 classes : 12 pour la redaction (4 337 lignes), 11 pour les chemins, les fichiers et le stockage. | Déplacer les 12 classes dans `com.nexus.security.redaction`. |
| AUD-ARC-05 | [Existant vérifié] Neuf classes ont 27 constructeurs publics ; `NexusApplicationFactory` en appelle un par classe. `SemanticSearchStrategy.java:44-52` passe `null` et saute le contrôle de provenance (`:125`). | Un constructeur public par classe, refus de `null`, fabriques dans les sources de test. |
| AUD-ARC-06 | [Existant vérifié] `IndexRepository.java:27,33,45,48` déclare quatre lectures non bornées sans appelant de production. | Les retirer du port et de SQLite ; les tests lisent par une fixture. |
| AUD-ARC-09 | [Existant vérifié] `ContextBuildMetadata` et `FederatedContextService` remplissent des `Map<String, Object>` ; `ContextMetadataProjection` les relit par réflexion et remplace une clé absente par 0 ou une chaîne vide. | Des records internes, copiés champ par champ. Le JSON public ne change pas. |

Écarts avec le texte de l'audit :

- [Écart] AUD-ARC-06 : `findTypeOwners` et `findImportRelations` ne sont lus par aucun test. Seul le double `GraphNeighborhoodProjectionTest` les implémente.
- [Écart] AUD-ARC-09 : `DefaultContextBuilder.java:222-241` ajoute cinq clés après `ContextBuildMetadata`. Le record doit aussi les porter.
- [Écart] AUD-ARC-02 : le texte `UNSUPPORTED_CONSTRAINTS` est comparé à une constante partagée par les deux côtés (`ContextRequest.UNSUPPORTED_CONSTRAINTS_MESSAGE`). Il ne peut pas diverger ; il reste tel quel.

## Type de changement

architectural : frontières de packages, port canonique et modèle des métadonnées. Profil complet.

Deux comportements observables changent :

- `nexus minos-import` rend le code 2 quand l'export dépasse 128 Mio ;
- un fichier de documentation atteint par le graphe porte le type DOCUMENTATION.

## Périmètre et exclusions

**Dans le périmètre :**

- Parties : Composition et CLI, Projets et indexation, Persistance, Recherche et classement, Contexte, Sécurité et sortie publique, Adaptateurs.
- Surfaces : la CLI (code de sortie de `minos-import`). REST et MCP gardent leurs réponses, leurs clés et leurs messages.

**Hors périmètre :**

- L'extraction du stockage privé hors de `com.nexus.security` : [Proposition], à reprendre si le package grossit encore.
- Le découpage du fournisseur JDT LS : `jdt-ls-decoupage-du-fournisseur`.
- Toute évolution de la politique de redaction. Le déplacement garde `POLICY_VERSION`.

**Dépendances entre changes :**

- Après `audit-1227-s2-indexation-tolerante-aux-fichiers` et `audit-1227-s2-semantique-incrementale-et-explications`, qui modifient `ProjectScanner`, `SemanticIndexingService` et `SemanticSearchStrategy`.
- Après toute évolution en cours de la politique de redaction, qui peut ajouter des classes de redaction : les déplacer avant obligerait à refaire le travail.
- Avant `audit-1227-s6-classement-et-couts-de-requete`, `jdt-ls-decoupage-du-fournisseur` et `comparer-deux-contextes`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `core-package-boundaries` : deux exigences ajoutées (package de redaction fermé, constructeur public unique).
- `project-indexing-pipeline` : deux exigences ajoutées (export MINOS trop gros, lectures du port).
- `public-output-projection` : l'exigence sur les métadonnées de contexte impose un type fermé côté cœur.
- `query-parameter-normalization` : une exigence ajoutée (requête trop longue reconnue par son type).
- `structural-relation-graph` : une exigence ajoutée (nature d'un voisin du graphe).

## Impact

- Code : environ 48 fichiers pour le seul déplacement d'AUD-ARC-04, isolé dans son groupe de tâches ; puis `context`, `exposure`, `search`, `index`, `persistence.sqlite`, `cli` et le mapper REST.
- Tests : fabriques de test pour neuf classes, fixture de lecture SQLite, métadonnées neutres typées, y compris dans les tests des deux adaptateurs.
- ADR : aucun nouveau. Le tableau d'ARCH-0092 est mis à jour comme cet ADR le prévoit lui-même ; sa décision ne change pas.
- Documentation : `docs/developer/architecture-implementation.md`, `docs/developer/indexing-pipeline.md`, `docs/developer/secret-redaction.md`, `docs/developer/query-size-policy.md`, `docs/developer/openspec-traceability.md`.
- Effets coûteux à inverser : aucun. Pas de migration SQLite, pas de réindexation, pas de changement de politique de redaction, pas de dépendance ajoutée, contrat public inchangé.

## Questions ouvertes

Aucune.
