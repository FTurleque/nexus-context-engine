# Proposition

## Why

Les bancs de performance restent verts sans passer par le code livré fin décembre 2026 : graphe sans appels, un seul segment par fichier, corpus de fichiers Java. Une requête quadratique du graphe est ainsi passée en CI verte. Le banc de mémoire ne tourne ni sur les PR d'indexation ni avant une release, la qualification sémantique ne vise aucun sujet traité tard dans un fichier, et un test du build juge une durée murale.

Constats de l'audit du 27/12/2026, relus au HEAD `f9262740`.

| Constat | Traitement |
|---|---|
| AUD-PRF-03 (moyenne) | Trois volets ajoutés aux bancs : graphe avec appels, fichiers à plusieurs segments, corpus YAML, JSON, Markdown et scripts. Chacun a un plafond ou une égalité sur un compteur. |
| AUD-PRF-02 (moyenne) | L'exclusion de la requête entrante devient une recherche par clé. Résultats et ordre inchangés. |
| AUD-DEP-06 (faible) | Le banc de mémoire tourne sur les PR d'indexation, de recherche et de masquage. La release exige ce banc et celui de débit de masquage. |
| AUD-TST-08 (faible) | Un jeu de requêtes à part vise des sujets traités après 12 000 caractères ; mesure à la demande à 1 et 32 segments. |
| AUD-TST-09 (faible) | La comparaison de deux durées quitte le build par défaut pour le banc de débit de masquage. |

## What Changes

- [Existant vérifié] `STRUCTURAL_INCOMING_SQL` exclut par `(i.bearer_id, i.target_ref) NOT IN (…)` (`core/src/main/java/com/nexus/persistence/sqlite/SqliteGraphQueries.java:196`). SQLite relit la liste entière à chaque ligne : le travail quadruple quand le nombre de fichiers double.
- [Existant vérifié] Le banc du graphe ne crée des appels que sur demande (`GraphScaleRegressionBenchmarkTest.java:66`, défaut 0 %) et aucun budget ne porte sur ce cas (`docs/developer/scale-regression-benchmark.md:75`).
- [Existant vérifié] `indexing-heap-benchmark.yml` ne surveille que son propre fichier en PR ; `release.yml` n'exige ni ce banc ni celui de débit de masquage.
- [Existant vérifié] BE-0097 garde un segment par fichier en CI et place l'effet du découpage dans une mesure hors CI.
- [Exigence] Le travail de la projection entrante reste proportionnel au nombre de fichiers demandés.
- [Exigence] Le profil `ci` compte les pas SQLite d'un contrat très implémenté, et les segments envoyés pour des fichiers longs.
- [Exigence] Les bancs du scanner et du masquage mesurent aussi des fichiers YAML, JSON, Markdown et des scripts.
- [Exigence] La publication dépend du pic de mémoire et du débit de masquage.
- [Exigence] Aucun test du build par défaut ne compare deux durées mesurées.
- [Décision] Aucun plafond n'est écrit ici : chaque valeur vient d'une mesure faite pendant l'implémentation, avec la règle de marge déjà en usage (`design.md`, Performance et mesure).

## Type de changement

Outillage pour les bancs et les workflows, fonctionnel sans effet visible pour la requête du graphe : profil complet.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Persistance », « Recherche et classement » (bancs sémantiques), « Sécurité et sortie publique » (tests et banc) et « Distribution et CI ».
- Surfaces CLI, REST et MCP : aucune commande, option ni sortie ne change. Une recherche rend les mêmes résultats dans le même ordre, plus vite sur un graphe dense.

**Hors périmètre :**
- Le banc de mémoire garde son corpus Java : ses relevés et son seuil portent dessus.
- Le nombre de segments en CI et la place de la qualification sémantique hors de la release (BE-0097, BE-0090).
- Les autres coûts de requête : `audit-1227-s6-classement-et-couts-de-requete`.

**Dépendances :**
- Après `audit-1227-s2-semantique-incrementale-et-explications`, qui limite la réindexation aux segments du fichier modifié : le compteur ajouté ici le vérifie à l'échelle.
- Après `audit-1227-s1-marge-corpus-et-java-livre`, qui rend au corpus sémantique la place de la documentation ajoutée.
- Avant toute évolution de la politique de redaction, dont l'effet sur le débit sera mesuré par les nouveaux corpus.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `structural-relation-graph` : l'exigence « Le voisinage structurel est lu par index, sans parcours complet » couvre aussi le nombre de fichiers demandés.
- `scale-benchmark-gate` : deux exigences ajoutées (travail du graphe d'appels, segments des fichiers longs).
- `performance-benchmark-thresholds` : déclencheurs du banc de mémoire et du banc de masquage modifiés ; deux exigences ajoutées (corpus hors Java, comparaison de deux tailles).
- `release-pipeline` : une exigence ajoutée (bancs exigés par la publication).
- `semantic-search-qualification` : une exigence ajoutée (requêtes tardives à la demande).
- `test-suite-reliability` : l'exigence « La suite par défaut n'impose pas de durée murale serrée » interdit aussi de comparer deux durées.

## Impact

- Code de production : une requête de `SqliteGraphQueries`. Rien d'autre.
- Tests et bancs : deux classes de banc nouvelles, quatre classes modifiées, `scripts/verify-scale-budgets.py`, `scripts/verify-benchmark-thresholds.py` et leurs tests.
- Workflows : `scale-benchmark.yml`, `main-push-scale-benchmark.yml`, `indexing-heap-benchmark.yml`, `redaction-throughput-benchmark.yml`, `release.yml`. Aucun secret, `contents: read` partout.
- Durée des PR : un job parallèle, non obligatoire. Les six derniers runs du banc de mémoire ont duré de 41 s à 2 min 43 s, ceux du masquage moins d'une minute (`gh run list`, 17 au 26/12/2026).
- Effet coûteux à inverser : aucun. Ni migration, ni reconstruction d'index, ni dépendance, ni contrat public.
- ADR : aucun nouveau. BE-0087, BE-0090, BE-0097 et BE-0098 gardent leur sens.

## Questions ouvertes

Aucune question bloquante. Si une mesure contredit un choix, `design.md` (Risques) dit quoi faire.
