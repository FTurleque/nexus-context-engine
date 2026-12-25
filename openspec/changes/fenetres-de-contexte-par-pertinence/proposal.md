# Proposition

## Why

Quand un fichier dépasse le seuil plein et qu'aucun symbole ne le cible, NEXUS sert des fenêtres autour des lignes qui contiennent un terme de la requête. Les quatre fenêtres retenues sont les quatre premières du fichier, quel que soit le terme trouvé. Une requête en langage naturel contient des mots très courants (« le », « de », « the », « in ») : ils apparaissent dès les premières lignes de presque tout fichier, et les fenêtres servies sont alors l'en-tête du fichier, pas le passage demandé. Le budget de tokens est consommé par des lignes sans rapport avec la demande.

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] `queryRanges` parcourt les lignes dans l'ordre du fichier et s'arrête dès que quatre fenêtres sont ouvertes (`core/src/main/java/com/nexus/context/ContextFragmentFactory.java:276`, constante `MAX_QUERY_WINDOWS = 4` en `:48`).
- [Existant vérifié] Une ligne correspond dès qu'elle contient un terme, par sous-chaîne et sans tenir compte de la casse (`ContextFragmentFactory.java:278`) ; le nombre de termes trouvés sur la ligne n'est pas pris en compte.
- [Existant vérifié] Un terme est retenu dès deux caractères (`ContextFragmentFactory.java:296`) ; le cœur ne contient aucune liste de mots vides (`git grep -n -i "stopword\|StopFilter" core/src/main` ne renvoie rien).
- [Existant vérifié] La spec de référence fige ce comportement : « Seules les quatre premières lignes correspondantes, dans l'ordre du fichier » (`openspec/specs/context-file-fragments/spec.md`, exigence « Au plus quatre lignes correspondantes ouvrent une fenêtre »).
- [Exigence] Les quatre lignes qui ouvrent une fenêtre sont les mieux notées ; la note d'une ligne est le nombre de termes retenus distincts qu'elle contient ; à note égale, la ligne la plus proche du début l'emporte.
- [Exigence] Un mot vide de la requête n'est pas un terme retenu, sauf si la requête ne contient que des mots vides.
- [Exigence] Avec `explain=true`, le fragment indique combien de lignes correspondaient et combien ont ouvert une fenêtre.
- [Écart] Les fragments servis changent pour une requête dont plus de quatre lignes correspondent avec des notes différentes, et pour toute requête qui contient un mot vide. C'est l'effet recherché ; les scénarios existants de la spec gardent leur résultat, car leurs lignes ont toutes la même note.

## Type de changement

fonctionnel (sélection du contenu servi dans un `ContextBundle`) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Partie « Contexte » (`com.nexus.context`) et, pour la liste de mots vides, partie « Recherche et classement » (`com.nexus.search`).
- Surfaces : CLI `context` et `context-federated`, REST `/context` et `/explain/context`, MCP `build_context`, `explain_context` et leurs variantes fédérées. Le comportement est porté par le cœur, donc identique sur les trois.

**Hors périmètre :**
- La largeur de fenêtre (cinq lignes), le nombre de fenêtres (quatre), la règle de fusion, le seuil plein et le repli sur les quarante premières lignes : inchangés.
- Les fragments symboliques (un chemin qui a des candidats symboles).
- Le classement des fichiers eux-mêmes (`DeterministicContextRanker`).
- La recherche lexicale Lucene : son analyse est traitée par `analyse-lexicale-multilingue`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities
- `context-file-fragments`: l'exigence « Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre » ne retient plus les mots vides ; l'exigence « Au plus quatre lignes correspondantes ouvrent une fenêtre » choisit les quatre lignes les mieux notées ; deux exigences ajoutées (mots vides, explication du choix).

## Impact

- Code : `core/src/main/java/com/nexus/context/ContextFragmentFactory.java` ; nouvelle liste de mots vides dans `com.nexus.search` (dépendance `context` vers `search` déjà autorisée, `docs/architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md:45`).
- Tests : `core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java` (12 tests existants, à conserver verts) et nouveaux cas.
- Documentation durable : `docs/developer/context-building.md` (section `## OpenSpec context-file-fragments`, `:155`), `docs/developer/openspec-traceability.md`.
- Effet coûteux à inverser : aucun (ni migration, ni reconstruction d'index, ni contrat de sortie modifié, ni dépendance).
- Dépendance entre changes : la référence de `corpus-de-reference-qualite-recherche` doit exister avant, pour mesurer l'effet.

## Questions ouvertes

- [Question] Contenu de la liste de mots vides. Proposition : articles, prépositions, conjonctions et auxiliaires français et anglais, liste fermée versionnée dans le cœur, arrêtée par le mainteneur à la tâche 1.1. Aucun mot susceptible d'être un identifiant courant (`for`, `if`, `in` sont des mots clés de langages) ne doit y figurer sans décision explicite.
