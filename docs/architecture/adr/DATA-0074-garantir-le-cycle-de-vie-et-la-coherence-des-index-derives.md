---
id: DATA-0074
title: "Garantir le cycle de vie et la cohérence des index dérivés : verrous par projet, writers par opération, readers en cache, publication atomique"
domain: data
rules: true
---

# Garantir le cycle de vie et la cohérence des index dérivés : verrous par projet, writers par opération, readers en cache, publication atomique

## Context

SQLite est la source de vérité et les index Lucene sont des dérivés ([DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md)). Leur cycle de vie pose quatre problèmes :

- **Coût des lectures.** Des readers persistants gagnent de 79 à 92 % sur le p95 de recherche (PR #159, Linux et Windows). Un `IndexWriter` gardé ouvert tiendrait en revanche le `write.lock` pendant toute la vie du processus, alors que deux processus doivent pouvoir muter un projet l'un après l'autre.
- **Lecture pendant une reconstruction.** Sans coordination, une lecture peut voir un index partiel, altéré ou construit avec une autre politique de redaction.
- **Reconstruction avec des lecteurs ouverts.** Purger les fichiers échoue sous Windows et peut laisser servir l'ancien corpus sous Linux. Un commit corrompu ne se rouvre pas en mode `CREATE`.
- **Mémoire et verrous.** Garder toutes les analyses en mémoire coûte 5 à 7 Kio par fichier. Un commit Lucene par lot multiplie les fsync. Une transaction SQLite tenue pendant toute l'indexation multiplierait par environ 21 le temps de verrou.

### Critères de décision

1. Aucun état partiel n'est jamais servi. Ce critère prime.
2. Aucun verrou d'écriture n'est tenu longtemps, y compris entre processus.
3. La mémoire est bornée par lot.
4. Le gain mesuré des readers est conservé.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([DATA-0045](../../project/history/adr/DATA-0045-conserver-les-writers-operation-scoped-et-mettre-en-cache-les-readers-lucene.md), [DATA-0052](../../project/history/adr/DATA-0052-garantir-la-coherence-des-lectures-et-des-index-derives.md), [DATA-0055](../../project/history/adr/DATA-0055-preserver-les-lecteurs-lors-des-reconstructions-semantiques.md), [DATA-0062](../../project/history/adr/DATA-0062-mettre-en-attente-les-analyses-d-indexation-dans-sqlite.md)) :

- **Cycle de vie Lucene** : tout ouvrir par opération (coût des readers confirmé) ; readers et writers persistants (le writer garde le verrou) ; service de recherche externe (contraire au local).
- **Reconstruction sémantique** : purge préalable (invalide les lecteurs) ; répertoires versionnés à chaque fois (collecte inutile dans le cas normal).
- **Écriture** : transaction SQLite unique (verrou trop long) ; faits canoniques écrits au fil des lots (faits partiels visibles après un échec).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

Lectures et mutations partagent des verrous par projet. Les readers Lucene sont en cache borné et les writers vivent le temps d'une opération. Les analyses sont mises en attente dans SQLite, puis publiées avec un commit unique par index. Ce choix ne sert jamais d'état partiel et garde des verrous courts.

**Verrous et lectures**

- `ProjectIndexLockManager` fait autorité pour sérialiser les mutations entre processus. Une mutation prend le verrou d'écriture ; une lecture garde un verrou partagé pendant toute la façade de recherche, de contexte ou d'inspection. Les lecteurs d'un même processus partagent le `FileLock`.
- Les lectures fédérées prennent leurs verrous dans l'ordre des UUID.
- Chaque commit Lucene et le profil sémantique portent la version de la redaction. `isPresent` vérifie existence, intégrité minimale et version ; un dérivé absent, altéré ou ancien est reconstruit.
- `READY` n'est pas un snapshot atomique du système de fichiers.

**Readers et writers**

- Un `SearcherManager` et son `Directory` sont gardés par projet, pour 100 projets au plus par index. Au-delà, la recherche ouvre un reader par opération.
- Le `SearcherManager` est rafraîchi avant chaque recherche et après une mutation locale. Une reconstruction invalide d'abord le reader. Un UUID qui change de répertoire remplace le lecteur.
- Un writer s'ouvre pour une indexation, un `applyChanges` ou un `rebuild`, puis se ferme. Il n'est jamais partagé, et le cache ne référence pas `IndexWriter`.
- Seule `NexusApplication.createLongLived(...)` (REST, MCP) active le cache. Elle est `AutoCloseable` : REST la ferme avec son bean, MCP dans son shutdown hook. `create(...)` ouvre par opération.

**Reconstruction et récupération sémantiques**

- Une reconstruction normale utilise le mode `CREATE`, sans purge. Le corpus n'est validé qu'une fois complet ; une exception ne publie rien.
- Si le commit est illisible, l'index est construit dans `semantic-lucene/recovery-<uuid>`, puis publié en remplaçant atomiquement le fichier `current-generation`. Sans remplacement atomique, l'opération échoue.
- Ce pointeur est borné, lu sans suivre de lien et limité à un nom local validé. En son absence, l'emplacement historique est lu. Les lecteurs le résolvent avant chaque opération.
- Une génération corrompue est conservée ; son nettoyage suit la procédure de quarantaine, tous les processus arrêtés.

**Écriture et publication**

- La migration V014 crée `index_staged_files`, `index_staged_symbols` et `index_staged_relations`, vides hors indexation et sans valeur canonique.
- `IndexWriteSession` écarte d'abord les restes d'une indexation interrompue. `stage` met en attente des lots de 128 fichiers ou 16 MiB de sources au plus, chacun dans une transaction courte.
- `publish` applique tout en une transaction, par pages de 128 fichiers au plus : analyses, chemins retirés, vidage de l'attente et nouvelle génération. Fermer la session sans publier garde la génération précédente.
- Chaque index dérivé garde un `IndexWriter` par indexation, committé une fois ou annulé.
- L'ordre est : commit Lucene, publication canonique, contrôle de cohérence, `READY`. Un échec après le commit laisse le projet hors `READY`, donc à reconstruire.

Périmètre : index dérivés et publication d'une indexation. Hors périmètre : granularité de la génération, scan final, contrats CLI, REST et MCP. Aucun verrou global entre JVM ni thread de rafraîchissement n'est ajouté.

## Do's and Don'ts

### Do

- Prendre le verrou d'écriture du projet pour une mutation, et un verrou partagé pendant toute lecture publique.
- Prendre les verrous fédérés dans l'ordre des UUID.
- Porter et vérifier la version de la redaction dans chaque dérivé, et reconstruire s'il ne convient pas.
- Rafraîchir le `SearcherManager` avant chaque recherche en cache et invalider le reader avant une reconstruction.
- Borner le cache à 100 projets par index.
- N'activer le cache que par `createLongLived(...)` et fermer cette façade.
- Reconstruire en mode `CREATE` et publier une récupération par remplacement atomique, après son commit.
- Mettre en attente par lots courts, puis publier en une transaction après le commit unique de chaque dérivé.

### Don't

- Ne pas ouvrir Lucene pour une lecture publique sans verrou partagé.
- Ne pas présenter `READY` comme un snapshot atomique.
- Ne pas garder un `IndexWriter` pendant la vie d'un processus, ni le partager.
- Ne pas retirer à `ProjectIndexLockManager` son autorité.
- Ne pas purger avant une reconstruction normale ni publier un corpus partiel.
- Ne pas tenir une transaction SQLite pendant toute l'indexation, ni garder toutes les analyses en mémoire, ni committer Lucene à chaque lot.
- Ne pas lire les tables d'attente comme une vérité.

## Consequences

### Positive

- Les serveurs gardent l'essentiel du gain de recherche, sans verrou Lucene permanent.
- Une lecture publique ne traverse pas un remplacement d'index, et les lecteurs ouverts suivent reconstructions et récupérations, y compris sous Windows.
- La mémoire est bornée par lot, avec un fsync par index et par indexation.
- Un échec avant le commit Lucene laisse l'état précédent intact.

### Negative

- La façade longue durée se ferme explicitement, et un projet au-delà de 100 n'a pas de reader en cache.
- Chaque lecture paie un petit coût de verrou et de vérification.
- Les analyses sont écrites deux fois.
- Des corruptions répétées accumulent des générations. Revenir à un binaire sans `current-generation` après une récupération impose de mettre l'index sémantique en quarantaine et de le reconstruire.

### Risks

- Un reader est périmé après une mutation externe : rafraîchissement avant chaque recherche.
- Un handle Windows bloque une reconstruction : invalidation préalable et absence de purge.
- Deux processus se gênent : aucun writer persistant, tests entre JVM.
- Un échec survient entre commit Lucene et publication : projet hors `READY`, reconstruction.
- Les performances régressent : workflows de benchmark.

### Réversibilité

Le cache se désactive en revenant à la composition par opération. Retirer la mise en attente demande une migration. Réexaminer la décision si le rafraîchissement annule le gain, si 100 projets ne suffisent plus, si un writer persistant se justifie avec un protocole entre processus, si Lucene change le cycle de vie de `SearcherManager`, si la publication pèse sur l'indexation d'un très gros dépôt, si `busy_timeout` ou la reprise SQLite changent, si SQLite admet plusieurs écrivains ou si un changement d'échelle prouvé demande un service externe.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `DATA-0074-garantir-le-cycle-de-vie-et-la-coherence-des-index-derives.rules.ts` : `reader-cache-holds-no-index-writer`, `reader-cache-bounded-to-100-projects`, `long-lived-composition-only-in-rest-and-mcp`.
- Tests de `core`, lancés par `mvnw clean install` :
  - verrous et façade : `ProjectIndexLockManagerTest`, `NexusApplicationFederatedScopePolicyTest`, `NexusApplicationLongLivedLifecycleTest` ;
  - index : `LuceneSearchIndexTest`, `LuceneSemanticSearchIndexTest`, `SemanticIndexProvenanceIntegrationTest` ;
  - publication : `SqliteIndexWriteSessionTest`, `ProjectIndexingPublicationTest`, `LuceneSearchIndexSessionTest`, `LuceneSemanticSearchIndexSessionTest`.
- Workflows `lucene-lifecycle-benchmark.yml`, `filesystem-semantics-qualification.yml` et `scale-benchmark.yml`.

### Manual Enforcement

- La revue vérifie les verrous autour des façades, le mode de reconstruction, la publication du pointeur et le passage des écritures par la session.

## References

- Changement OpenSpec : `sprint-05-indexation-et-ecriture-sqlite`.
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md), [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : issue #50, PR #159, PR #161 ; [mesures du 2026-11-07](../../project/history/indexing-heap-and-hashing-measures-2026-11-07.md) ; [pipeline d'indexation](../../developer/indexing-pipeline.md), [contention d'écriture](../../developer/sqlite-write-contention.md), [cycle de vie Lucene](../../developer/lucene-lifecycle-qualification.md), [recherche sémantique](../../developer/semantic-search.md) (quarantaine) ; décision liée [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md).
- Complète : [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md).
- Complété par : [BE-0081](BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md), [DATA-0088](DATA-0088-conserver-le-journal-rollback-sqlite.md) (proposée).
- Remplace : [DATA-0045](../../project/history/adr/DATA-0045-conserver-les-writers-operation-scoped-et-mettre-en-cache-les-readers-lucene.md), [DATA-0052](../../project/history/adr/DATA-0052-garantir-la-coherence-des-lectures-et-des-index-derives.md), [DATA-0055](../../project/history/adr/DATA-0055-preserver-les-lecteurs-lors-des-reconstructions-semantiques.md), [DATA-0062](../../project/history/adr/DATA-0062-mettre-en-attente-les-analyses-d-indexation-dans-sqlite.md) · Remplacé par : —
