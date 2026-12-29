# Proposition

## Why

Trois contrôles de qualité ne voient pas ce qu'ils devraient garder. Le test de recherche du build ne contient que du Java et du Markdown, alors que tout fichier texte est indexé. Le corpus de référence échoue en permanence, donc une régression nouvelle n'y ressort pas. Les paquets d'indexation et de recherche vectorielle n'ont pas de plancher de couverture.

Constats de l'audit du 27/12/2026, relus au HEAD `f9262740`.

| Constat | Traitement |
|---|---|
| AUD-TST-03 (moyenne) | Fichiers de configuration et scripts concurrents, requêtes en français et requêtes visant une configuration dans le corpus du build ; seuils posés sur la mesure, sans baisse. |
| AUD-TST-02 (faible) | Le point de départ et la tête sont mesurés dans le même job, sur le même contenu ; l'écart entre les deux fait échouer. La référence reste une cible affichée. |
| AUD-TST-06 (faible) | Cinq paquets reçoivent un plancher de couverture, selon la règle d'écart en place. |

## What Changes

- [Existant vérifié] `GoldenSearchCorpusTest.writeFixtures` écrit dix fichiers `.java` et un `.md` ; `search-golden-queries.tsv` porte douze requêtes, toutes en anglais. Seuils : précision@3 0,30, rappel@3 0,90, MRR 0,80, nDCG@3 0,80 (`core/src/test/java/com/nexus/search/GoldenSearchCorpusTest.java:96-99`).
- [Existant vérifié] `RepositoryReferenceCorpusTest` ne tourne qu'à la demande et échoue sur quatre familles sur cinq (`docs/developer/search-ranking.md`, « Écarts et limites »). L'écart a été accepté le 26/12/2026 sans abaisser la référence.
- [Existant vérifié] Le motif de ce lancement à la demande est que tout commit déplace le classement du dépôt vivant (`.github/workflows/measurement-tools.yml`, job `search-quality`).
- [Existant vérifié] `core/pom.xml` porte neuf règles de paquet. Aucune ne vise l'indexation, les exclusions, l'analyse Java ni la recherche sémantique.
- [Exigence] Le build par défaut mesure la recherche avec des fichiers de configuration concurrents et des requêtes en français.
- [Exigence] Une PR qui touche la recherche échoue si une famille du corpus de référence baisse par rapport à son point de départ, à contenu égal.
- [Exigence] Dix paquets critiques du cœur ont chacun leur plancher de lignes et de branches.
- [Décision] Aucun seuil ni plancher n'est écrit ici : chaque valeur vient d'une mesure faite pendant l'implémentation.

## Type de changement

Outillage (tests, workflow et règles de couverture) : profil complet, car un contrôle de CI et ses règles changent.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Recherche et classement » (tests) et « Distribution et CI ».
- Surfaces CLI, REST et MCP : aucune modifiée. Aucun code de production ne change.

**Hors périmètre :**
- Corriger le classement : `audit-1227-s6-classement-et-couts-de-requete`. Ce change lui donne l'instrument de mesure.
- Abaisser ou remplacer la référence versionnée.
- Les quinze autres paquets du cœur sans plancher, dont `com.nexus.search` (263 lignes à perdre) et `com.nexus.exposure` (404 lignes), relevés par l'audit mais absents de son action.

**Dépendances :**
- Après `audit-1227-s2-indexation-tolerante-aux-fichiers` et `audit-1227-s2-semantique-incrementale-et-explications`, qui modifient des paquets mesurés : les planchers se fixent sur leur code.
- Après `audit-1227-s1-marge-corpus-et-java-livre`, qui rend sa marge au corpus sémantique.
- Avant `audit-1227-s6-classement-et-couts-de-requete`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `search-quality-reference-corpus` : l'exigence « Une valeur inférieure à la référence versionnée échoue » distingue une mesure seule d'une mesure avec point de départ ; deux exigences ajoutées (comparaison au point de départ, corpus du build par défaut).
- `coverage-gates` : l'exigence « Les paquets critiques du core ont un plancher par paquet » passe de cinq à dix paquets.

## Impact

- Tests : `GoldenSearchCorpusTest`, `search-golden-queries.tsv`, `RepositoryReferenceCorpusTest`, `RepositoryReferenceReport` et leurs tests.
- CI : nouveau `.github/workflows/search-quality.yml`, job `search-quality` retiré de `measurement-tools.yml`, contrats `test-final-audit-contracts.sh` et `workflow_hygiene.py`. Aucun secret, `contents: read`. Le check n'est pas obligatoire.
- Durée des PR : un job parallèle, seulement quand la recherche ou l'indexation change ; deux constructions et deux indexations du dépôt, durée à relever.
- Couverture : `core/pom.xml` et `docs/developer/adapter-coverage-gates.md`.
- Effet coûteux à inverser : aucun. Ni migration, ni dépendance, ni contrat public.
- ADR : aucun nouveau ; ces contrôles suivent les règles déjà en place.

## Questions ouvertes

Aucune question bloquante. Faut-il aussi un plancher pour `com.nexus.search` et `com.nexus.exposure` ? Le propriétaire peut l'ajouter plus tard sans refaire ce change.
