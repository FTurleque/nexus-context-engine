# Qualification du cycle de vie Lucene

Les runtimes longue durée (REST, MCP, composés par `NexusApplication.createLongLived(...)`) gardent en cache, par projet chaud, les readers Lucene lexical et sémantique ; les writers restent ouverts le temps d'une indexation ou d'un rebuild, et la CLI (`NexusApplication.create(...)`) reste entièrement operation-scoped. La décision est [DATA-0074](../architecture/adr/DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.md). Cette page décrit le benchmark qui qualifie ce cycle de vie (issue #50) et ce qu'il a mesuré.

## Résultat de la qualification

La qualification ABBA exact-head de la PR #159 a mesuré, pour le prototype persistant, un gain p95 de recherche d'environ 85 % (lexical) et 87 % (sémantique) sous Linux, 79 % et 92 % sous Windows, et un rollback suivi d'un rebuild de production réussi. Seuls les readers persistants ont été adoptés en production (PR #161) : un `IndexWriter` persistant garderait le `write.lock` Lucene pendant toute la vie du processus et concurrencerait le verrou NEXUS par projet (`ProjectIndexLockManager`), si bien que le gain du prototype sur les micro-écritures n'est pas repris. Le workflow `.github/workflows/lucene-lifecycle-benchmark.yml` rejoue cette qualification sous Linux et Windows ; les sections suivantes décrivent le harnais, qui compare toujours l'implémentation operation-scoped au prototype de test.

## Harnais

`LuceneLifecycleQualificationBenchmarkTest` est un benchmark hermétique, à activer explicitement ; ses classes persistantes sont des prototypes de test et ne changent pas l'exécution de production. Pour la recherche lexicale, la recherche kNN sémantique et la micro-mise à jour d'un document dans chaque index, il compare l'implémentation de production, qui ouvre ses ressources à chaque opération, à un prototype qui garde reader et writer ouverts.

L'ordre ABBA, après préchauffage, réduit le biais d'ordre. Le rapport donne p50, p95, moyenne et nombre d'échantillons. Le profil `ci` compte 3 000 documents lexicaux et 2 000 sémantiques ; le profil `full`, 10 000 et 8 000.

Le rapport consigne aussi :

- les ressources tenues : aucune en production entre deux appels ; quatre répertoires, deux readers, deux writers et un analyseur pour le prototype. L'écart de heap est indicatif : le GC le rend impropre à un seuil ;
- la reprise : une mise à jour lexicale et une sémantique non committées sont annulées, puis un rebuild de production doit rendre un index interrogeable. La corruption physique de l'index sémantique relève de la qualification de recovery (issue #54).

## Règle d'adoption

Le rapport recommande `candidate_requires_repeated_linux_windows_qualification_and_adr_before_production_change` seulement si, dans le même run :

- le p95 des recherches lexicale et sémantique gagne au moins 25 % chacun ;
- le p95 des micro-écritures lexicale et sémantique perd au plus 10 % chacun ;
- le rollback suivi du rebuild réussit pour les deux index.

Sinon il recommande `retain_operation_scoped_lifecycle`. Une adoption demande en plus des qualifications répétées sous Linux et Windows, et un ADR sur la propriété des ressources, le rafraîchissement, l'arrêt, le verrouillage et la reprise. Aucun seuil ne baisse pour faire qualifier l'état persistant.

## Plancher de non-régression en CI

Sous Linux et Windows, `.github/workflows/lucene-lifecycle-benchmark.yml` lance `scripts/verify-benchmark-thresholds.py lucene` sur le rapport : le job échoue quand le `p95ImprovementRatio` d'une des deux recherches passe sous 0,50. Le plus faible gain observé sur les runners GitHub est de 0,78 (lexical, Linux, [relevé daté](../project/history/performance-benchmark-thresholds-measures-2026-12-17.md)). Ce plancher signale une dégradation de la comparaison du harnais, à analyser avant de le changer ; il ne mesure pas directement le cache de readers de production.

## Lancer en local

```bash
./mvnw -B -pl core \
  -Dtest=LuceneLifecycleQualificationBenchmarkTest \
  -Dnexus.scale.benchmark.enabled=true \
  -Dnexus.scale.benchmark.profile=ci \
  -Dnexus.lucene.lifecycle.benchmark.output=target/lucene-lifecycle-benchmark.json \
  test
```

`nexus.scale.benchmark.profile=full` choisit le grand corpus. Le workflow conserve le rapport JSON 90 jours et affiche les métriques de décision dans le journal du job.

## OpenSpec lucene-reader-cache

Spec : [`openspec/specs/lucene-reader-cache/spec.md`](../../openspec/specs/lucene-reader-cache/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md).

Cette section décrit la lecture des métadonnées de commit Lucene sur le reader en cache des runtimes longue durée (`PersistentLuceneSemanticSearchIndex`, `PersistentLuceneSearchIndex`).

### Comportement existant vérifié

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | La compatibilité d'un index sémantique se lit sur le reader en cache quand il existe, sinon sur le dernier commit, sans ouvrir de `DirectoryReader` supplémentaire ; des recherches successives n'en ouvrent qu'un. | `core/src/test/java/com/nexus/search/semantic/lucene/LuceneSemanticSearchIndexTest#compatibilityIsReadOnTheCachedReaderAcrossSuccessiveSearches` |
| [Existant vérifié] | Une provenance différente ou un index absent rendent « incompatible » ; le commit d'un autre writer est vu par le reader en cache. | `core/src/test/java/com/nexus/search/semantic/lucene/LuceneSemanticSearchIndexTest#compatibilityIsReadOnTheCachedReaderAcrossSuccessiveSearches` |
| [Existant vérifié] | La présence de l'index lexical se lit sans reader hors du cache ; un répertoire absent rend « absent » sans erreur. | `core/src/test/java/com/nexus/search/lucene/LuceneSearchIndexTest#persistentPresenceProbeOpensNoReaderOutsideTheCache` |

### Vues

Vue organigramme de composants (non UML, lecture C4 simplifiée) — D'où viennent les métadonnées de commit lues par la compatibilité et la sonde de présence ? (existant)

```mermaid
flowchart LR
    Q["Compatibilité sémantique ou sonde de présence"] --> C{"Reader en cache ?"}
    C -->|oui| U["userData du reader en cache"]
    C -->|non| L["Dernier commit, sans charger les segments"]
```

Exigences : `lucene-reader-cache › La compatibilité sémantique est lue sur le reader en cache`, `lucene-reader-cache › La présence de l'index lexical est lue sans ouvrir l'index`.

### Écarts et limites

- Limite : le décompte d'ouvertures (`openedReaderCount`) est un compteur de test des classes persistantes ; il ne couvre pas les readers ouverts par d'autres composants.

### Propositions et questions ouvertes

- Questions : aucune.
