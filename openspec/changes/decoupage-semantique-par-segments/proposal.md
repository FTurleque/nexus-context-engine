# Proposition

## Why

Quand la recherche sémantique est activée, NEXUS calcule un seul vecteur par fichier, sur ses 12 000 premiers caractères. Tout ce qui se trouve au-delà est invisible à la recherche sémantique : une fonction située en fin d'un gros fichier ne peut pas être retrouvée par son sens. Au HEAD relu, 186 des 1 201 fichiers indexables du dépôt NEXUS dépassent cette fenêtre. De plus, un vecteur unique pour un fichier de plusieurs centaines de lignes dilue son contenu, et le résultat ne dit pas quelle partie du fichier correspond.

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] `embeddingText` construit un texte « chemin, langage, noms de symboles, contenu » tronqué à `maxEmbeddingChars`, 12 000 par défaut (`core/src/main/java/com/nexus/search/semantic/SemanticIndexingService.java:25`, `:231-248`).
- [Existant vérifié] Un document donne un seul `SemanticVectorDocument` : chemin, catégorie, extrait, vecteur, sans plage de lignes (`SemanticIndexingService.java:193-197`, `core/src/main/java/com/nexus/search/semantic/SemanticVectorDocument.java:11-15`).
- [Existant vérifié] L'index vectoriel a un document Lucene par chemin : la mise à jour supprime par le terme `path` puis ajoute (`core/src/main/java/com/nexus/search/semantic/lucene/LuceneSemanticSearchIndex.java:63`, `:214-219`, `:321`).
- [Existant vérifié] L'extrait est le début du contenu, 320 caractères (`SemanticIndexingService.java:26`, javadoc de `excerpt`).
- [Existant vérifié] Le profil sémantique `content-v12` identifie la préparation des documents ; un index d'un autre profil est reconstruit (`SemanticIndexingService.java:28`, `:302-307` ; `openspec/specs/project-indexing-pipeline/spec.md`, « La provenance d'un index sémantique n'est jamais ignorée »).
- [Existant vérifié] Une requête au fournisseur porte au plus 12 000 caractères de texte cumulé (`SemanticIndexingService.java:173`), et le coût de l'indexation sémantique est déjà le facteur limitant de la qualification réelle : 79 à 179 tokens par seconde mesurés, borne de 180 minutes (`docs/developer/semantic-search.md:239`).
- [Existant vérifié] Le corpus `full` de cette qualification est plafonné à 2 900 000 caractères embarqués, somme des tailles de fichiers plafonnées à 12 000 (`core/src/test/java/com/nexus/search/semantic/RealSemanticBenchmarkCorpus.java:79`, BE-0091).
- [Existant vérifié] Relevé du 25/12/2026 sur ce corpus (fichiers suivis des sept extensions, hors `openspec/changes/`, `docs/project/audits/`, `docs/project/history/` et `src/test/`) : 557 fichiers, 2,68 millions de caractères avec le plafond par fichier, 3,83 millions sans, soit 1,43 fois plus ; 72 fichiers dépassent 12 000 caractères. Relevé fait par un script ponctuel, à refaire à la tâche 1.2.
- [Exigence] Un document plus long que la fenêtre d'embedding est découpé en segments qui couvrent tout son contenu.
- [Exigence] Les frontières des segments suivent les symboles quand le fichier en a, les titres pour le Markdown, sinon les lignes.
- [Exigence] Un fichier figure au plus une fois dans les résultats sémantiques, par son meilleur segment, avec la plage de lignes de ce segment.
- [Exigence] Le nombre de segments d'un fichier est borné, avec un diagnostic au-delà.
- [Exigence] Sans ligne correspondant à la requête, un contexte sert la plage du segment d'un candidat sémantique au lieu du début du fichier.
- [Décision] Le profil sémantique passe à `content-v13`, ce qui impose la reconstruction de tout index sémantique existant par le mécanisme en place.
- [Écart] Lever le plafond de 12 000 caractères par fichier fait dépasser le plafond du corpus `full` (3,83 millions contre 2,9 millions autorisés). BE-0091 interdit de relever ce plafond sans mesure de débit et impose de réexaminer les exclusions d'abord : ce change ne peut pas être livré sans cette décision.

## Type de changement

fonctionnel (préparation des documents sémantiques, forme des résultats sémantiques, fragments de contexte) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Recherche et classement » (`com.nexus.search.semantic`, `com.nexus.search.semantic.lucene`) et « Contexte » (`com.nexus.context`).
- Surfaces : toutes celles de recherche et de contexte, CLI, REST et MCP, quand le sémantique est activé (`NEXUS_SEMANTIC_PROVIDER`). Sans sémantique, aucun comportement ne change.

**Hors périmètre :**
- Le fournisseur d'embeddings, son modèle, ses délais et sa reprise (`openspec/specs/semantic-embedding-indexing/spec.md`, exigences existantes inchangées).
- La fusion des rangs (`SemanticHybridContextRanker`, RRF) et ses poids.
- Le recouvrement entre segments (fenêtres glissantes) : chaque ligne appartient à un seul segment.
- Le découpage de l'index lexical : il reste d'un document par fichier.
- La réutilisation des vecteurs des fichiers inchangés après un échec d'indexation.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities
- `semantic-embedding-indexing`: quatre exigences ajoutées (découpage en segments, frontières, un résultat par fichier avec sa plage, borne du nombre de segments). Les quatre exigences existantes ne sont pas modifiées : l'extrait borné s'applique désormais à chaque segment, sans changer sa règle.
- `context-file-fragments`: l'exigence « Sans correspondance, les quarante premières lignes sont servies » est modifiée pour servir la plage du segment d'un candidat sémantique.

## Impact

- Code : `SemanticIndexingService.java`, `SemanticVectorDocument.java`, `SemanticSearchHit.java`, `SemanticSearchStrategy.java`, `LuceneSemanticSearchIndex.java`, `PersistentLuceneSemanticSearchIndex.java` ; `SearchCandidate` (plage de lignes d'un candidat sémantique) et `ContextFragmentFactory.java`.
- Effets coûteux à inverser : **reconstruction complète de l'index sémantique** de chaque projet à la première indexation ; durée d'indexation sémantique et taille de l'index vectoriel en hausse, proportionnelles au texte situé au-delà de 12 000 caractères par fichier.
- Qualification : `RealSemanticBenchmarkCorpus`, `.github/workflows/semantic-search-qualification.yml`, BE-0090 et BE-0091 ; nouvel ADR si le plafond du corpus ou la borne de 180 minutes changent.
- Documentation durable : `docs/developer/semantic-search.md`, `docs/developer/context-building.md`, `docs/developer/current-limitations.md`, `README.md` (profil `content-v12` cité), `docs/developer/openspec-traceability.md` ; contrats documentaires qui citent le profil.
- Dépendance entre changes : après `fenetres-de-contexte-par-pertinence` (même capacité `context-file-fragments`) ; profite de `structure-multi-langage` (frontières par symboles pour plus de langages) sans en dépendre.

## Questions ouvertes

- [Question] Borne du nombre de segments par fichier. Aucune source. Avec la taille maximale par fichier de 8 Mio et une fenêtre de 12 000 caractères, un fichier pourrait donner environ 700 segments ; la valeur est fixée par le mainteneur à la tâche 1.1 à partir de la distribution mesurée.
- [Question] Corpus `full` de la qualification réelle : exclure d'autres chemins, relever le plafond sur mesure de débit, ou ne segmenter que jusqu'à un volume donné. Décision du mainteneur à la tâche 1.2, par ADR si elle touche BE-0090 ou BE-0091.
- [Question] Taille de la fenêtre : garder 12 000 caractères par segment, ou réduire pour des segments plus précis. Aucune mesure ; proposition : garder la valeur existante dans ce change et mesurer une variante à la tâche 5.2.
