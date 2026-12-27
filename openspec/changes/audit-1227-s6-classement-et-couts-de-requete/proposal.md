# Proposition

## Why

Trois défauts restent sur le chemin d'une requête, et deux morceaux de code ne sont pas testés.

- Un test Kotlin nommé `*IT` ou un `*.test.mts` est classé comme du code source, alors que BE-0096 promet l'inverse.
- Une question sur les commentaires de code (« strip the comment ») perd son mot utile, pris pour le mot vide français « comment ».
- La recherche d'usages d'un symbole d'un ou deux caractères parcourt toutes les relations du projet : c'est tout ce qui reste de l'issue #216.
- La redaction d'un contexte coûte cher sur de gros fichiers. Sa part réelle n'est pas mesurée.

Faits relus au HEAD `f9262740` de `main`.

## What Changes

| Constat | Fait relu | Traitement |
|---|---|---|
| AUD-QUA-05 | [Existant vérifié] `ProjectScanner.java:293-312` reconnaît `*IT.java` mais pas `*IT.kt`, ni les suffixes `.test.` et `.spec.` en `.mts`, `.cts`, `.mjs`, `.cjs`. `SourceLanguage` associe pourtant ces extensions à TypeScript et JavaScript. | Une table de règles par langage remplace la suite de `endsWith`. |
| AUD-QUA-06 | [Existant vérifié] `QueryStopWords.java:24` contient « comment ». `QueryWindowSelector.java:107` l'écarte donc aussi d'une requête en anglais. La recherche lexicale n'est pas touchée. | « comment » n'est un mot vide que si la requête contient un autre mot vide français. |
| AUD-PRF-05 et issue #216 | [Existant vérifié] `SqliteRelationQueries.java:61-62` envoie une requête de moins de trois points de code vers `LIKE '%…%'` (`:88-107`). | Recherche par nom exact du symbole, servie par les index de V024 et V002. |
| AUD-PRF-04 | [Existant vérifié] `ContextFragmentFactory.java:182` redige chaque fichier candidat en entier, jusqu'à 100 candidats (`DefaultContextBuilder.java:36`). Les fragments sont redigés de nouveau à la sélection, dans `ContextBundle` et à la sortie. | Mesurer d'abord. Un cache borné seulement si la mesure le justifie. |
| AUD-TST-07 | [Existant vérifié] Le budget épuisé (`ContextBudgetAllocator.java:104-126`) et les échecs de fermeture (`IndexPublication.java:74-96`) n'ont pas de test. | Tests seuls, aucun changement de comportement. |

### État de l'issue #216

| Critère de l'issue | État réel |
|---|---|
| Recherche exacte, par sous-chaîne et absente de symboles sans parcours complet | Livré par V008 (`symbol_search_fts`, FTS5 trigram) |
| Recherche approchée | Livré par V015 et V017 |
| Symboles de un ou deux caractères | Livré par V024, par égalité et préfixe du nom |
| `searchRelations` à partir de trois caractères | Livré par V008 (`relation_search_fts`) |
| `searchRelations` de un ou deux caractères | **Reste** : AUD-PRF-05, traité ici |
| SQLite embarqué qualifié avant FTS5 | Livré (`SqliteIndexedSubstringSearchTest`) |
| Mesures à 10k, 100k, 500k et 1M | Livré (`ScaleRegressionBenchmarkTest`), sauf la requête courte d'usages, ajoutée ici |
| Migration et reconstruction sûres | Livré ; ce change n'ajoute pas de structure |
| Stratégie et limites documentées | Livré, à compléter ici (`docs/developer/large-scale-search.md:250`) |

Une fois ce change fusionné et le benchmark 1M vert, l'issue peut être fermée.

## Type de changement

fonctionnel : classement d'un fichier, choix des fenêtres de contexte et résultats d'une recherche d'usages courte. Profil complet.

## Périmètre et exclusions

**Dans le périmètre :**

- Parties : Projets et indexation, Recherche et classement, Contexte, Persistance, Distribution et CI (benchmark).
- Surfaces : CLI, REST et MCP, par le cœur. Aucune option, clé ou outil n'est ajouté.

**Hors périmètre :**

- Les conventions de test de Go, C#, Ruby et des autres langages : BE-0096 ne les liste pas ; les ajouter demanderait un ADR qui le complète.
- Les autres mots communs aux deux langues : aucun autre cas n'est signalé.
- La recherche d'usages à partir de trois caractères.
- Le cache de redaction lui-même : son contrat s'ajoute aux specs seulement si la mesure le justifie.

**Dépendances entre changes :**

- Après `audit-1227-s2-indexation-tolerante-aux-fichiers` : AUD-QUA-04 fait voir un changement de catégorie au contrôle de fraîcheur. Sans lui, un projet dont seule la catégorie d'un fichier change serait dit à jour.
- Après `audit-1227-s2-semantique-incrementale-et-explications`, qui change le décompte du délai de matérialisation.
- Après toute évolution en cours de la politique de redaction : la mesure d'AUD-PRF-04 doit porter sur la politique livrée.
- Après `audit-1227-s5-frontieres-et-contrats-types`, qui déplace le redacteur et retire des méthodes de `SqliteRelationQueries`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `universal-text-indexing` : une exigence ajoutée (fichier de test reconnu selon son langage).
- `context-file-fragments` : l'exigence sur les mots vides traite « comment ».
- `symbol-search-scoping` : deux exigences ajoutées (usages d'un symbole court, mesure).
- `query-path-performance` : une exigence ajoutée (mesure de la redaction d'un contexte).

`secret-redaction` ne change pas : la redaction garde ses barrières et sa politique.

## Impact

- Code : `ProjectScanner`, `QueryStopWords`, `SqliteRelationQueries`, `ScaleRegressionBenchmarkTest`, `scripts/verify-scale-budgets.py`, un benchmark de contexte.
- [Écart] Les résultats de `find_usages` changent pour un ou deux caractères : une sous-chaîne au milieu d'un nom n'est plus trouvée, ni un type externe que le projet ne définit pas. Les limites sont dans `design.md`.
- Migration SQLite : aucune. Les index utiles existent.
- Réindexation : aucune forcée. La catégorie d'un fichier est corrigée à l'indexation incrémentale suivante.
- Politique de redaction, contrat public et dépendances : inchangés.
- ADR : aucun pour ce qui est spécifié ici. BE-0096 est appliqué tel quel. Si le cache est retenu, il demande un ADR, au prochain numéro libre, car il garde du contenu de projet en mémoire.
- Documentation : `docs/developer/large-scale-search.md`, `docs/developer/search-ranking.md`, `docs/developer/scale-regression-benchmark.md`, `docs/developer/context-building.md`, `docs/architecture/risks/register.md`, `docs/project/governance/ROADMAP.md` (ligne « Recherche rapide d'un morceau de mot »).

## Questions ouvertes

Aucune ne bloque le démarrage. La suite d'AUD-PRF-04 dépend d'une mesure ; la règle de décision est dans `design.md`.
