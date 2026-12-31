# Proposition

## Clôture

Clos sans réalisation le 31/12/2026 : le mainteneur a arrêté `structure-multi-langage`, dont ce change dépend.

## Why

Le voisinage de graphe rapproche un fichier de ceux qu'il importe. Hors de Java, il est vide, sauf si le projet fournit un index SCIP ou MINOS. L'étape 6 (`structure-multi-langage`) apporte les symboles d'autres langages, pas leurs relations : elle les écarte faute d'étude (`openspec/changes/structure-multi-langage/proposal.md`, « What Changes »).

La roadmap retient l'idée « Relations entre fichiers des autres langages », avec pour condition « Étape 6 livrée ». Le porteur a demandé ce change le 27/12/2026 sans attendre cette condition : le premier groupe de tâches la vérifie avant tout code.

Faits relus au HEAD `f9262740` de `main` (27/12/2026).

## What Changes

- [Existant vérifié] L'analyseur Java embarqué enregistre un `IMPORTS` du chemin du fichier vers le nom importé (`core/src/main/java/com/nexus/index/java/JavaParserLanguageAnalyzer.java`, `relationSource`). La cible est résolue à la lecture, par le nom qualifié d'un type (`core/src/main/java/com/nexus/persistence/sqlite/SqliteGraphQueries.java:57-70`). Une cible qui est un chemin de fichier n'est donc pas résolue aujourd'hui.
- [Existant vérifié] Un analyseur reçoit un fichier à la fois et ne connaît pas les autres fichiers du projet (`core/src/main/java/com/nexus/index/LanguageAnalyzer.java`).
- [Existant vérifié] Une indexation incrémentale ne réanalyse que les fichiers modifiés (`core/src/main/java/com/nexus/index/service/IndexDocumentPublisher.java:159-168`).
- [Existant vérifié] BE-0098 ferme la liste des genres d'arête (`IMPORTS`, `EXTENDS`, `IMPLEMENTS`, `CALLS`) et réserve les appels aux fournisseurs qui les vérifient.
- [Exigence] Un import d'un langage retenu crée une relation quand la règle du langage désigne exactement un fichier indexé du projet.
- [Exigence] Un import externe, non résolu ou ambigu ne crée aucune relation. L'ambiguïté est comptée dans un diagnostic.
- [Exigence] Aucun appel, héritage ni implémentation n'est déduit pour ces langages.
- [Exigence] Une indexation incrémentale donne les mêmes relations qu'une reconstruction.
- [Proposition] Les langages couverts sont ceux de l'étape 6 dont la règle d'import remplit le critère du groupe 1. Aucune liste n'est donnée ici.

## Type de changement

architectural (relations entre fichiers ajoutées à l'indexation, résolution étendue du graphe) : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Projets et indexation » (extraction et résolution des imports), « Persistance » (requêtes du voisinage), « Recherche et classement » (effet mesuré du signal de graphe).
- Surfaces : CLI, REST et MCP, sans contrat nouveau. Le signal de graphe existant profite à d'autres langages.

**Hors périmètre :**
- Les appels : sans les types, un nom appelé peut désigner plusieurs fonctions.
- L'héritage et l'implémentation : un autre change, si le besoin est mesuré.
- Les imports qui demandent de lire une configuration du projet ou l'environnement (alias, espace de travail, chemin de recherche) ou d'exécuter du code.
- Les relations entre projets fédérés.
- Java, SCIP, MINOS et JDT LS : leurs relations ne changent pas.

**Dépendance entre changes :** après `structure-multi-langage` archivé. Un arrêt de ce dernier clôt ce change.

## Capabilities

### New Capabilities
- `multi-language-import-relations`: relations d'import entre fichiers d'un même projet pour les langages dotés d'une grammaire, règle de certitude, bornes et cohérence de l'incrémental.

### Modified Capabilities

Aucune. `structural-relation-graph` s'applique telle quelle : genres fermés, borne commune, imports servis d'abord. Sa phrase « Un nombre d'imports au-delà de la borne SHALL continuer de faire refuser l'analyse » porte sur l'analyseur Java ; la tâche 1.4 confirme cette lecture avec les specs alors en vigueur.

## Impact

- Code : package de l'étape 6 (`com.nexus.index.grammar`, [Proposition] de `structure-multi-langage`), `IndexDocumentPublisher`, `SqliteGraphQueries`.
- Index : une reconstruction est conseillée (`index --rebuild`) pour obtenir les relations des fichiers inchangés. Pas de migration prévue.
- Coût à surveiller : un ajout ou une suppression de fichier réanalyse les fichiers des langages couverts.
- Classement : les résultats changent dans ces langages ; mesure sur le corpus de référence.
- ADR : nouvel ADR au prochain numéro d'ADR libre, qui complète BE-0087, BE-0098 et l'ADR de l'étape 6. À accepter avant le code.
- Documentation durable : `docs/developer/multi-language.md`, `search-ranking.md`, `code-intelligence.md`, `current-limitations.md`, `openspec-traceability.md`, `ROADMAP.md`.

## Questions ouvertes

- [Question] Langages couverts : dépend de la liste arrêtée par l'étape 6 et du relevé de la tâche 1.3.
- [Question] Seuil de qualité des symboles de l'étape 6 à partir duquel on poursuit : aucune source n'en donne. Décision du porteur sur la mesure de la tâche 1.2.
- [Question] Coût admis de la réanalyse après un ajout ou une suppression de fichier : aucune source. Décision du porteur sur la mesure de la tâche 1.5.
