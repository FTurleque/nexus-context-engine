# Construction du contexte et gestion des budgets

Ce chapitre décrit les contrats courants de `DefaultContextBuilder` et de la fédération après NXA3 + NXA4.

## Validation de requête

`ContextRequest` valide le budget, copie défensivement les sources/contraintes et refuse explicitement toute map `constraints` non vide :

```text
Les contraintes ne sont pas encore prises en charge ; omettez le champ ou fournissez un objet vide
```

Le message est la constante `ContextRequest.UNSUPPORTED_CONSTRAINTS_MESSAGE`, que l'adaptateur REST transmet tel quel.

Le champ reste présent pour compatibilité de contrat, mais une contrainte non implémentée n'est jamais ignorée silencieusement.

## Deux niveaux de bornes

NEXUS borne le travail **avant** et **après** la découverte :

1. `ContextDiscoveryLimits` limite visites, candidats, octets et durée des sources natives/Git avant sélection ;
2. le budget de tokens limite le `ContextBundle` final.

Defaults :

```text
visited entries  100000
candidates       5000
bytes            32 MiB
elapsed          15 s
```

Voir [`native-context-discovery-limits.md`](native-context-discovery-limits.md).

## Pipeline mono-projet

```text
ContextRequest validé
  ↓
SearchService
  ↓
instructions / skills / Git
  │  même ContextDiscoveryBudget
  ↓
fragments + déduplication
  ↓
SensitiveContentRedactor
  ↓
BudgetedContextSelector
  ↓
ContextBundle
```

Invariant : `estimatedTokens <= tokenBudget`.

Les fichiers sont lus via les frontières filesystem durcies. Les ressources de skills sont inventoriées, jamais exécutées automatiquement.

`ContextFragmentFactory` redige les secrets à forte confiance dans le contenu source avant de construire les fragments exposés. La redaction des blocs multilignes conserve les séparateurs de lignes afin de maintenir l'alignement avec les ranges persistés.

## Fragments et sélection sous budget

`ContextFragmentFactory` regroupe les candidats classés par chemin :

- un chemin qui a des candidats symboles ne produit que des fragments symboliques : plage AST `startLine..endLine` élargie de 2 lignes de chaque côté ;
- sinon, le fichier entier est retenu si son estimation ne dépasse pas `max(120, min(800, tokenBudget / 4))` tokens ;
- au-delà, jusqu'à 4 fenêtres de ±5 lignes autour des lignes qui contiennent un terme de la requête (termes d'au moins 2 caractères), fusionnées entre elles ; sans correspondance, les 40 premières lignes.

`FragmentMerger` fusionne ensuite, par fichier, les plages qui se chevauchent ou se touchent : le fragment fusionné garde le score et les composantes du mieux classé, les raisons et symboles des deux sont dédupliqués.

`BudgetedContextSelector` redige chaque fragment avant toute estimation, trie par score décroissant, puis chemin, ligne de début et ligne de fin, et parcourt la liste :

- un fragment est plafonné à `max(24, tokenBudget / 2)` tokens, sans dépasser le reste du budget ;
- s'il tient, il est retenu entier ;
- sinon, s'il reste au moins 24 tokens, il est tronqué ligne à ligne et suffixé par `... [fragment tronqué par NEXUS]` ; l'item porte `truncated=true` et, avec `explain=true`, une raison de troncature ;
- sinon il est exclu avec un motif.

`tokenEstimator` (identité de l'estimateur), `excludedItems`, `truncatedItems` et `reductionRatio` (calculé sur les tokens des fragments uniques avant sélection) figurent dans les métadonnées du bundle. `ContextBudgetAllocator` sert d'abord les instructions (`min(600, max(24, budget / 4))`), puis les skills (`min(2 000, max(64, budget / 5))`), puis Git (`min(500, max(64, 15 % du budget))`, seulement si le budget total atteint 500), chaque part bornée par le reste disponible ; le contexte de tâche reçoit le solde.

Décision : [BE-0072](../architecture/adr/BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md).

## Recherche sémantique

Lorsque le sémantique est activé, `SemanticIndexingService` applique la même redaction, une fois par document, avant l'appel au provider d'embeddings. Le profil `content-v11` force la reconstruction d'un index historique incompatible.

Voir [`semantic-search.md`](semantic-search.md).

## Git

Git est local/read-only et soumis au budget de découverte partagé. Historique, chemins et patch sont bornés avant le sélecteur de tokens ; le diff utilise `BoundedOutput` à capacité fixe.

## Fédération : ordre de validation

```text
sélecteurs explicites
  ↓
normalisation / UUID
  ↓
cardinalité canonique <= 100 projets uniques
  ↓
résolution projet
  ↓
gate READY
  ↓
service fédéré
```

La limite de 100 uniques est fail-fast : le 101e UUID unique provoque l'erreur de portée avant les lookups/readiness ultérieurs.

## FederatedContextService

Pour une portée valide et READY :

- budget global ;
- budget de travail préparatoire ;
- fair floor ;
- provenance projet ;
- round-robin/refill ;
- déduplication inter-projet ;
- metadata de starvation.

Les sources natives sont évaluées dans leur projet d'origine. Une instruction, un skill ou un fragment Git n'est jamais propagé implicitement d'un projet à un autre.

Les limites REST de budget contexte fédéré réutilisent `ContextBudgetPolicy` ; elles ne définissent pas un plafond parallèle.

## Métadonnées et validation

Le bundle explicable expose notamment les métriques de découverte, sélection, déduplication, Git, skills et budget de travail. En sortie publique, ces clés sont les composantes de records typés (voir [rest-api.md](rest-api.md#métadonnées-de-contexte-typées)).

Validation :

- `ContextDiscoveryLimitsTest` : frontière exacte et N+1 ;
- `NativeContextDiscoveryBudgetBenchmarkTest` : 1 000 skills filesystem ;
- tests fédérés application/CLI : cardinalité avant résolution ;
- tests REST : limites centrales + rejet de `constraints` ;
- tests `SensitiveContentRedactor` et fragments : secrets non exposés et lignes préservées ;
- benchmark fédéré : 100 projets et budget de travail global ;
- `ContextMaterializationBudgetTest` : limites d'octets, d'ouvertures physiques et de durée.

Les mêmes contrats métier sont réutilisés par CLI, REST et MCP.

## Budget physique de matérialisation

Les fichiers candidats du contexte de tâche partagent un budget d'I/O physique par requête. Trois dimensions sont bornées indépendamment :

```text
NEXUS_MAX_CONTEXT_MATERIALIZATION_BYTES   64 MiB par défaut   512 MiB maximum
NEXUS_MAX_CONTEXT_MATERIALIZATION_FILES   10000 par défaut    100000 maximum
NEXUS_MAX_CONTEXT_MATERIALIZATION_MILLIS  30000 par défaut    300000 maximum
```

Le plafond de fichiers est consommé avant chaque ouverture physique, y compris pour un fichier vide. La deadline est contrôlée avant l'ouverture et pendant la lecture par blocs ; elle borne donc le travail cumulé et empêche qu'un grand nombre de petits fichiers échappe au seul budget d'octets.

En contexte fédéré, une seule instance de `ContextMaterializationBudget` est partagée par tous les projets : augmenter le nombre de projets ne multiplie ni le volume maximal lu, ni le nombre maximal d'ouvertures, ni la durée de matérialisation autorisée.

## OpenSpec context-file-fragments

Spec : [`openspec/changes/audit-1116-s2-couverture-et-erreurs-tracees/specs/context-file-fragments/spec.md`](../../openspec/changes/audit-1116-s2-couverture-et-erreurs-tracees/specs/context-file-fragments/spec.md) (déplacée sous `openspec/specs/context-file-fragments/` à la synchronisation) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit quelles lignes d'un fichier entrent dans un contexte quand aucun candidat symbole ne cible ce fichier.

### Comportement vérifié

- **[Existant vérifié]** Seuil plein : `max(120, min(800, tokenBudget / 4))` tokens ; sous ce seuil, un seul fragment couvre les lignes 1 à la dernière (`core/src/main/java/com/nexus/context/ContextFragmentFactory.java:240`).
- **[Existant vérifié]** Au-delà, `queryRanges` ouvre une fenêtre de `n - 5` à `n + 5` (bornée au fichier) pour chaque ligne qui contient, sans tenir compte de la casse, un terme de la requête, et s'arrête à quatre fenêtres, comptées avant fusion ; `queryTerms` ignore les termes de moins de 2 caractères ; sans correspondance, un fragment couvre les lignes 1 à `min(40, nombre de lignes)` (`core/src/main/java/com/nexus/context/ContextFragmentFactory.java:271`, `:291`, constantes `:45-47`).
- **[Existant vérifié]** `mergeRanges` fusionne deux fenêtres dont la seconde commence au plus une ligne après la fin de la première : `range.startLine() <= last.endLine() + 1` (`core/src/main/java/com/nexus/context/ContextFragmentFactory.java:301`).
- **[Existant vérifié]** `ContextFragmentFactoryFileWindowsTest` (12 tests, fichiers générés dans un `@TempDir`, un token par caractère et un budget de 1 000 tokens, soit un seuil de 250) couvre chaque scénario ; remplacer `last.endLine() + 1` par `last.endLine()` fait échouer `contiguousWindowsAreMergedIntoOneFragment` (`core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java`).

### Vues

Organigramme — comment un fichier sans candidat symbole est-il découpé ?

```mermaid
flowchart TD
    A["fichier sans candidat symbole"] --> B{"estimation ≤ max(120, min(800, budget / 4)) ?"}
    B -- oui --> C["un fragment : lignes 1 à la dernière"]
    B -- non --> D["queryRanges : quatre premières lignes qui contiennent un terme (≥ 2 caractères)"]
    D --> E{"au moins une ligne ?"}
    E -- non --> F["un fragment : lignes 1 à min(40, nombre de lignes)"]
    E -- oui --> G["fenêtres n-5 à n+5, bornées au fichier"]
    G --> H["mergeRanges : fusion si début ≤ fin précédente + 1"]
    H --> I["un fragment par fenêtre fusionnée"]
```

Exigences : `context-file-fragments › Un fichier sous le seuil plein est servi entier`, `› Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre`, `› Les fenêtres qui se chevauchent ou se touchent sont fusionnées`, `› Au plus quatre lignes correspondantes ouvrent une fenêtre`, `› Sans correspondance, les quarante premières lignes sont servies`.

### Écarts et limites

- **[Limite]** Aucune règle JaCoCo `CLASS` ne vise `ContextFragmentFactory` ; la protection vient du test ci-dessus et du plancher `PACKAGE` de `com.nexus.context` (question ouverte du change, à décider après la remesure).
- **[Limite]** Le test utilise un estimateur d'un token par caractère ; l'estimateur de production (`TokenEstimator`) n'est pas exercé ici.

## OpenSpec context-content-provenance

Le contenu servi vient du dépôt indexé, y compris `AGENTS.md`, `CLAUDE.md`, `SKILL.md` et fichiers référencés. Chaque élément porte `origin` = `repository` et `trust` = `untrusted` ([SEC-0094](../architecture/adr/SEC-0094-marquer-le-contenu-de-contexte-issu-du-depot-comme-non-fiable.md)), posés par `PublicOutputProjection` sans filtrer le contenu. Bornes existantes, limites et conduite attendue : [SECURITY.md](../../SECURITY.md). Preuve : `ContextContentProvenanceTest`.
