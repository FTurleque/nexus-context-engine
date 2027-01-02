# Release, installation et recovery

Ce document décrit le contrat opérationnel courant de NEXUS Context Engine 0.4.1 après NXA3 + NXA4.

## Toolchain

- Java runtime : 21 ou supérieur ;
- bytecode/API : Java 21 (`maven.compiler.release=21`) ;
- wrapper : **Maven 3.10.3** avec SHA-512 versionné dans `config/tool-integrity.properties` ;
- Eclipse JDT LS optionnel : archive vérifiée contre le SHA-256 versionné dans le même fichier.

Les scripts d'installation échouent si l'ancre attendue manque ou ne correspond pas aux octets téléchargés. L'installateur JDT LS ne fait pas confiance à un checksum récupéré depuis le même origin que l'archive.

## Livrables

Le reactor produit notamment :

```text
target/nexus-context-engine-0.4.1-cli.jar
target/nexus-context-engine-0.4.1-cli.jar.sha256
target/distribution/nexus-context-engine-0.4.1.zip
target/distribution/nexus-context-engine-0.4.1.zip.sha256
target/licenses/THIRD_PARTY_NOTICES.txt
target/sbom/bom.json
```

La distribution Windows x64 self-contained produit également :

```text
target\dist\nexus-context-engine-0.4.1-windows-x64.zip
target\dist\nexus-context-engine-0.4.1-windows-x64.zip.sha256
target\dist\NEXUS-0.4.1-windows-x64-setup.exe
target\dist\NEXUS-0.4.1-windows-x64-setup.exe.sha256
```

## Contrat de release

`main` est la seule branche d'intégration et la source des releases (GEN-0089). Une publication GHCR est déclenchée uniquement par un tag `vX.Y.Z` (ou `vX.Y.Z-rc.N` pour une pré-version) qui pointe sur le HEAD exact de `main` et dont la version correspond au `pom.xml`.

La release réutilise les gates exécutables : NEXUS CI, Windows Installer, Docker Distribution, Scale Benchmark, Scanner Corpus Benchmark, Indexing Heap Benchmark, Redaction Throughput Benchmark, CodeQL et OSV-Scanner selon le contrat du workflow. SonarCloud reste un Quality Gate PR externe, pas un job de release.

L'image Docker est **construite une seule fois** dans Docker Distribution, qualifiée, exportée avec preuve d'intégrité puis chargée dans le job de publication. Le workflow de release ne reconstruit pas l'image.

Les tags version et SHA sont immuables. Le préflight GHCR est fail-closed sur toute erreur ambiguë et accepte une reprise idempotente uniquement si le contenu déjà publié correspond à l'image qualifiée. Les deux seuls pointeurs mutables sont le tag d'image `latest` et le badge Latest de la release GitHub ; tous deux ne désignent qu'une version finale dont la release est immuable. `scripts/release/publish-github-release-assets.sh` publie toute release hors Latest, lit son champ `immutable`, puis pose le badge Latest sur une version finale immuable ; l'étape suivante de `release.yml` déplace ensuite le tag d'image `latest`.

Voir [`immutable-release-publishing.md`](immutable-release-publishing.md).

### Vérification des assets publiés

L'image, le ZIP Windows et le `setup.exe` portent chacun une attestation de provenance, vérifiée par le job `publish` avant l'upload des assets. Avant d'installer un asset téléchargé depuis une release :

```text
gh attestation verify <asset> --repo FTurleque/nexus-context-engine
```

Une vérification en échec signifie que l'asset ne doit pas être installé. Le détail (workflow signataire, image par digest) figure dans [`immutable-release-publishing.md`](immutable-release-publishing.md#vérification-consommateur).

### Horodatage reproductible

Le pom racine fixe `project.build.outputTimestamp` : les JAR (dont le JAR CLI ombré), le ZIP de distribution et le SBOM CycloneDX portent cet horodatage au lieu de l'heure du build. Deux `./mvnw -B -ntp clean verify -DskipTests` successifs sur le même commit produisent donc les mêmes SHA-256 pour `target/nexus-context-engine-<version>-cli.jar` et `target/distribution/nexus-context-engine-<version>.zip` (le ZIP est assemblé en phase `verify`).

À chaque release, dans le commit qui fixe la version des pom :

1. mettre `project.build.outputTimestamp` à la date UTC de ce commit, au format `AAAA-MM-JJT00:00:00Z` ;
2. lancer deux fois `./mvnw -B -ntp clean verify -DskipTests` et comparer `sha256sum target/nexus-context-engine-*-cli.jar target/distribution/*.zip` : une empreinte différente bloque la release.

L'image Docker et l'installeur Windows ne sont pas couverts (horodatages des outils tiers).

### Notes de version

Les [notes de version](../user/notes-de-version.md) se relisent dans la PR de version : apports, ruptures, réindexation, Java embarqué et limites. Une pré-version utilise la section de sa version finale, marquée « non publiée ». La PR de la version finale retire cette marque et la phrase « Version en préparation ». Le contrat documentaire refuse une version sans section et une version finale encore marquée.

### Reprise d'une release échouée

Un tag `v*` poussé désigne son commit pour toujours. La politique de publication de SEC-0068 exige, avant toute release, le ruleset « Immutable version tags », qui interdit à tous, mainteneur compris, de mettre à jour ou de supprimer un tag `v*`, et le réglage « releases immuables », qui verrouille toute release publiée. Ces réglages GitHub se relisent par `gh api` ; leur état relevé figure dans [le relevé du 2026-11-11](../project/history/releases-immuables-et-tags-2026-11-11.md). La reprise d'un run `release.yml` en échec dépend donc de ce qui a déjà été publié et de ce que demande le correctif :

1. **Échec transitoire, commit inchangé, release GitHub non publiée** (runner, réseau, mesure de charge instable) : relancer les jobs échoués du même run, sur le même tag. Le préflight GHCR et la release en brouillon reprennent de façon idempotente ([Échec partiel](immutable-release-publishing.md#échec-partiel)). La relance d'un gate de charge ne vaut que pour le même commit ; le plafond absolu du gate borne ce qu'elle peut admettre.
2. **Correctif qui change le commit** : le tag en échec est conservé sans release et consigné dans un relevé daté de `docs/project/history/` (tag, run, cause). La version des pom passe à une nouvelle version, que `scripts/release/validate-release-tag.sh` exige égale au tag :
   - version finale `X.Y.Z` en échec : `X.Y.(Z+1)`, précédée de `X.Y.(Z+1)-rc.1` si le correctif touche la chaîne de release ;
   - pré-version `X.Y.Z-rc.N` en échec : `X.Y.Z-rc.(N+1)`.

   Le correctif suit le flux habituel (PR vers `main`) et le nouveau tag est posé sur la tête de `main`.
3. **Release GitHub déjà publiée** : elle ne se corrige pas ; une nouvelle version suit le point 2. Si `scripts/release/publish-github-release-assets.sh` sort en code 79 (release publiée non immuable), ni le badge Latest de la release GitHub ni le tag d'image `latest` n'ont bougé : activer les releases immuables, puis publier une nouvelle version. S'il sort en code 80 (version finale publiée et immuable que la relecture ne désigne pas comme Latest), relancer les jobs échoués du même run : la reprise pose le badge Latest puis déplace le tag d'image `latest`.

La relance du job `publish` d'une version finale plus ancienne que la dernière publiée repose le badge Latest puis le tag d'image `latest` sur cette version : aucune comparaison SemVer n'est faite. Ne relancer ce job que pour la dernière version finale, ou relancer ensuite celui de la version qui doit rester Latest. Après une release finale, `gh api repos/FTurleque/nexus-context-engine/releases/latest --jq '{tag_name, immutable}'` doit rendre le nouveau tag et `true`.

Aucun tag `v*` n'est supprimé, déplacé ni recréé. Le détail des réglages GitHub et leurs commandes de lecture figurent dans [`immutable-release-publishing.md`](immutable-release-publishing.md#politique-de-publication-sec-0068).

## SQLite : autorité, migrations et recovery

SQLite reste l'autorité canonique. Les migrations sont forward-only, enregistrées dans `schema_migrations` et protégées par `script_sha256`.

Les migrations de durcissement et de performance récentes sont :

- `V004__invalidate_invalid_symbol_ranges.sql` : invalide les index historiques contenant des plages que le domaine Java ne peut plus représenter et force un rebuild déterministe ;
- `V005__enforce_symbol_range_constraints.sql` : reconstruit `symbols` et impose :

```text
start_line >= 1
end_line >= start_line
```

- `V006__invalidate_unredacted_lexical_indexes.sql` : invalide une fois les projets existants et incrémente leur génération afin que la prochaine indexation effectue un rebuild complet. Ce rebuild supprime les anciens segments Lucene qui avaient tokenisé le contenu brut avant que la redaction des secrets ne soit appliquée au pipeline lexical.
- `V007__invalidate_legacy_repository_paths.sql` : invalide les index persistants qui utilisaient l'ancienne représentation ambiguë des chemins, incrémente la génération des projets et force un rebuild avec l'identité par composants. La migration ne tente pas de deviner si une ancienne valeur `a/b.java` désignait un chemin séparé ou un nom POSIX contenant un backslash.
- `V008__indexed_substring_search.sql` : construit les index dérivés FTS5/trigram `symbol_search_fts` et `relation_search_fts`, backfill les faits canoniques existants et installe des triggers `INSERT` / `UPDATE` / `DELETE` pour maintenir ces projections. Elle ajoute également `idx_symbols_fuzzy_prefilter` pour le préfiltrage fuzzy.

Une base V004 valide est migrée vers V005 en conservant ses données/index. V006 conserve également SQLite mais marque les projets `NOT_INDEXED` pour reconstruire les index dérivés avec la représentation redacted. V008 ne remplace pas les tables canoniques `symbols` et `symbol_relations` : ses tables FTS sont reconstructibles à partir d'elles. Un `INSERT` SQL direct invalide est rejeté. Réexécuter le migrateur sur une base déjà migrée est idempotent.

Si un index FTS V008 est physiquement corrompu, la procédure sûre consiste à restaurer SQLite depuis une sauvegarde cohérente ou à reconstruire l'état dérivé via une migration/recovery contrôlé ; ne jamais considérer les tables FTS comme l'autorité à sauvegarder indépendamment des tables canoniques.

### Permissions de `NEXUS_HOME`

Avant l'ouverture/migration SQLite, NEXUS crée/durcit le stockage persistant :

```text
NEXUS_HOME/          0700 sur POSIX
NEXUS_HOME/indexes/  0700 sur POSIX
NEXUS_HOME/locks/    0700 sur POSIX
NEXUS_HOME/nexus.db  0600 sur POSIX
```

Les chemins persistants durcis concernés sont refusés lorsqu'ils sont symboliques. Sur Windows ou filesystem sans vue POSIX, NEXUS conserve les ACL natives au lieu de les remplacer destructivement. Lorsqu'une vue ACL Windows est disponible, NEXUS inspecte `NEXUS_HOME` et émet un warning si des principaux inattendus disposent de permissions permettant de lire ou modifier les données persistantes.

Un backup/restauration doit conserver les protections adaptées au système cible. Ne pas déduire de `0700/0600` qu'une ACL Windows doit être remplacée par un équivalent artisanal.

### Recovery après échec d'indexation

- une lecture indexée exige un projet `READY` ;
- toute `IOException`/erreur runtime durant l'indexation marque le projet `FAILED` avant propagation ;
- un projet persistant non-READY est reconstruit lors de la prochaine indexation ;
- SQLite doit être conservé ; Lucene lexical/sémantique reste dérivé et reconstructible ;
- une mutation concurrente détectée pendant l'indexation provoque un échec fail-closed ;
- un timeout/failure d'un provider externe explicitement demandé n'est pas converti silencieusement en `READY` ;
- `index_generation` ne progresse pas pour un no-op effectif.

Avant une migration de production, sauvegarder SQLite service arrêté. Ne jamais restaurer uniquement un index Lucene en ignorant SQLite.

## Recovery sémantique

Le profil de contenu sémantique courant est `content-v15` : un vecteur par segment de fichier, sous la politique de redaction `secret-redaction-v15`. Un index d'un autre profil est incompatible : NEXUS ne lit pas ses vecteurs et le reconstruit à l'indexation suivante ([montée](#mise-à-niveau-du-profil-sémantique-content-v14)).

La redaction de secrets réduit la fuite accidentelle de tokens/clés/mots de passe structurés, mais n'est pas une sauvegarde ni un scanner de secrets complet.

Indisponibilité d'Ollama ou corruption physique de l'index Lucene sémantique : [dégradation et récupération](semantic-search.md#dégradation-et-récupération).

## Concurrence et providers externes

Une mutation d'index par projet est protégée par :

1. mutex JVM par `projectId` ;
2. `FileLock` OS sous `NEXUS_HOME/locks`.

La garantie cible un `NEXUS_HOME` sur filesystem local. Les mêmes garanties ne sont pas revendiquées sur filesystem réseau.

Les tâches providers/importers sont bornées en temps et à **8 workers réellement actifs maximum**. La capacité n'est rendue que lorsque le worker se termine effectivement. Un provider ignorant l'interruption peut donc vivre plus longtemps que l'appelant, mais il ne peut pas provoquer une croissance non bornée du nombre de workers NEXUS. Après timeout ou interruption, un circuit-breaker par nom de tâche bloque les nouvelles relances de cette intégration tant que ses workers timeoutés restent vivants. `ExternalTaskRunner.status()`, package-privée dans `com.nexus.index.service`, donne le nombre de tâches actives et de workers timeoutés au code de l'indexation et à ses tests, pas à un appelant externe.

## Recovery Docker

`NEXUS_HOME` contient l'état persistant et doit être sauvegardé. Une image Docker est remplaçable.

Pour diagnostiquer une release :

- identifier le digest réellement exécuté ;
- vérifier les tags version/SHA et les attestations liées à ce digest ;
- utiliser les preuves Trivy/SBOM du run exact ;
- ne jamais considérer `latest` seul comme identité immuable.

## Sécurité REST et management

Listener applicatif par défaut : `127.0.0.1:8080`.

Health/metrics sont servis sur le listener management séparé `127.0.0.1:9000`. `/q/*` ne doit pas être disponible sur le listener applicatif ni publié par le reverse proxy métier.

Une écoute REST loopback exige un Bearer token robuste par défaut. L'ancien mode local sans authentification n'est disponible que par opt-out explicite `NEXUS_REST_TRUST_LOCAL=true`; `NEXUS_REST_HARDEN_LOCAL=true` reste prioritaire et impose token + allowlist. Une écoute API hors loopback exige transport réellement sécurisé, token robuste et allowlist de racines. `direct-https` doit correspondre à un listener TLS effectif ; `reverse-proxy-https` doit respecter la frontière proxy/backend. `loopback-forward` reste limité à une publication Docker hôte sur loopback.

Contourner les gardes REST ou exposer le listener management n'est jamais une procédure de recovery valide.

## Ollama

Un endpoint Ollama distant doit utiliser HTTPS par défaut. HTTP distant nécessite `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true`. Les credentials intégrés à `NEXUS_OLLAMA_BASE_URL` sont refusés.

## Qualification

Une version, un merge ou une release n'est qualifié que si les gates applicables ont terminé en succès sur le **HEAD exact** concerné. Un ancien run vert n'est pas une preuve pour un nouveau commit.

Voir aussi [`ci-and-supply-chain.md`](ci-and-supply-chain.md), [`branch-governance.md`](branch-governance.md), [`semantic-search.md`](semantic-search.md) et [`current-limitations.md`](current-limitations.md).
## Mise à niveau V010 — scalaires sensibles

V010 est une nouvelle migration ; V009 et ses empreintes restent inchangées.
Elle incrémente la génération de chaque projet, passe son état à `NOT_INDEXED`
et efface `last_indexed_at`. Les lectures publiques sont refusées jusqu’à la
prochaine indexation, qui reconstruit intégralement les dérivés lexicaux.
SQLite conserve les faits canoniques (fichiers, symboles et relations), pas le
contenu brut des documents. Les termes Lucene issus des anciens scalaires sont
supprimés par le rebuild. Cette invalidation ne constitue pas un effacement
forensique des anciens fichiers, sauvegardes ou blocs disque.

Le profil sémantique courant rend également incompatibles les vecteurs des
profils antérieurs, même si le corpus n’a pas changé et si la sémantique était désactivée
pendant la migration ou le rebuild lexical. Leur prochaine activation impose une
reconstruction ; les vecteurs incompatibles ne participent pas aux recherches.
Le mécanisme transactionnel et les empreintes de migrations garantissent que V010
n’incrémente pas à nouveau les générations lors d’une seconde ouverture.

## Mise à niveau V011 — formats de secrets

`V011__invalidate_secret_format_indexes.sql` accompagne la politique
`secret-redaction-v6` : 19 formats de secrets supplémentaires sont redigés et une
valeur sensible trop longue n’exclut que son fichier. Comme V010, elle
incrémente la génération de chaque projet, le passe à `NOT_INDEXED` et efface
`last_indexed_at` ; le registre et les faits canoniques sont conservés. La
prochaine indexation reconstruit les dérivés lexicaux, et le profil `content-v5`
impose la reconstruction des vecteurs sémantiques. Un index Lucene dont la version
de politique diffère de `secret-redaction-v6` est traité comme absent et reconstruit.
V001 à V010 et leurs empreintes restent inchangées.

## Mise à niveau V012 et V013 — index du chemin d'écriture SQLite

Ces deux migrations ne modifient que des index : aucun rebuild n'est imposé. Elles
ne changent ni les faits canoniques (fichiers, symboles, relations), ni la
génération, ni le statut d'indexation des projets, et les index Lucene et
sémantiques restent valides. V001 à V011 et leurs empreintes restent inchangées.

- `V012__index_symbol_relations_by_file.sql` crée
  `idx_symbol_relations_file_provider` sur `symbol_relations(file_id, source_provider)`.
  Il sert la suppression des relations d'un fichier par fournisseur et la
  vérification de la cascade de clé étrangère depuis `indexed_files`, qui
  parcouraient toute la table. La création de l'index sur une grande base prend un
  temps proportionnel au nombre de relations, au premier démarrage qui applique la
  migration.
- `V013__drop_redundant_prefix_indexes.sql` supprime par `DROP INDEX IF EXISTS`
  trois index qui sont des préfixes stricts d'autres index :
  `idx_symbol_relations_project`, `idx_indexed_files_project` et `idx_symbols_file`.
  Les requêtes qu'ils servaient restent servies par un index plus large, ce que
  `SqliteGraphQueryPlanTest` vérifie par `EXPLAIN QUERY PLAN`. Un index supprimé se
  recrée par une migration ultérieure si une requête nouvelle en a besoin.

`SchemaMigratorFileIndexUpgradeTest` migre une base peuplée et vérifie que les
données et le statut des projets sont conservés. Une seconde ouverture n'applique
plus aucune des deux migrations.

## Mise à niveau V014 — mise en attente des analyses d'indexation

`V014__index_staged_analyses.sql` crée trois tables transitoires,
`index_staged_files`, `index_staged_symbols` et `index_staged_relations`, où une
indexation met ses analyses en attente par lots avant de les publier (décision
DATA-0074, [indexing-pipeline.md](indexing-pipeline.md#9-coûts-mesurés-du-pipeline)).
Elle ne modifie ni les faits canoniques, ni la génération, ni le statut des
projets : aucun rebuild n'est imposé et les index Lucene et sémantiques restent
valides. V001 à V013 et leurs empreintes restent inchangées.

Ces tables sont vides hors indexation : la transaction de publication les vide, une
indexation qui échoue les vide à sa fermeture et toute nouvelle indexation d'un
projet écarte d'abord ce qu'une indexation interrompue (arrêt brutal du processus) y
aurait laissé. Elles ne contiennent donc rien à sauvegarder ni à restaurer ; une
base restaurée depuis une sauvegarde prise pendant une indexation reste cohérente,
le projet étant alors dans un état non `READY` qui impose un rebuild complet.

## Mise à niveau V015 — préfiltre approché des symboles scopé par fichier

`V015__index_symbols_by_file_for_fuzzy_search.sql` crée `idx_symbols_file_fuzzy_prefilter` sur
`symbols(file_id, SUBSTR(LOWER(name), 1, 1), LENGTH(name))` et supprime
`idx_symbols_fuzzy_prefilter` (V008), qui n'avait aucune colonne de projet et que plus aucune requête
n'utilise (AUD-PRF-09). La recherche de symboles part des fichiers du projet ciblé, puis sonde le
nouvel index : son coût ne dépend plus des autres projets de la base. La migration ne modifie ni les
faits canoniques, ni la génération, ni le statut des projets : aucun rebuild n'est imposé et les index
Lucene et sémantiques restent valides. V001 à V014 et leurs empreintes restent inchangées.
`SchemaMigratorFileIndexUpgradeTest` migre une base peuplée et vérifie les index, les données et le statut.

## Mise à niveau V016 — pagination indexée de la mise en attente

`V016__index_staged_files_by_project.sql` crée `idx_index_staged_files_project_id` sur
`index_staged_files(project_id, id)` (AUD-PRF-27). La transaction de publication d'une indexation lit
la mise en attente par pages de 128 fichiers ordonnées par `id` : l'index fournit l'intervalle et
l'ordre de chaque page, sans arbre temporaire de tri. La migration ne modifie ni les analyses en
attente, ni les faits canoniques, ni la génération, ni le statut des projets : aucun rebuild n'est
imposé et les index Lucene et sémantiques restent valides. V001 à V015 et leurs empreintes restent
inchangées. `SchemaMigratorFileIndexUpgradeTest` migre une base V015 qui contient des analyses en
attente et vérifie l'index, les données et le statut.

## Mise à niveau V017 — préfiltre approché global d'un projet dominant

`V017__index_symbols_for_dominant_project_fuzzy_search.sql` recrée `idx_symbols_fuzzy_prefilter` sur
`symbols(SUBSTR(LOWER(name), 1, 1), LENGTH(name))` à côté de `idx_symbols_file_fuzzy_prefilter`
(AUD-PRF-29). La recherche de symboles parcourt l'index global pour un projet qui possède au moins la
moitié des fichiers indexés de la base, et l'index scopé par fichier sinon (voir
[large-scale-search.md](large-scale-search.md#sqlite-et-symboles)). La migration ne modifie ni les
faits canoniques, ni la génération, ni le statut des projets : aucun rebuild n'est imposé et les index
Lucene et sémantiques restent valides. Sa création parcourt une fois la table `symbols` au premier
démarrage ; chaque écriture de symbole maintient ensuite un index de plus. V001 à V016 et leurs
empreintes restent inchangées. `SchemaMigratorFileIndexUpgradeTest` migre une base V016 peuplée et
vérifie les deux index, les données et le statut.

## Mise à niveau V018 — borne des jetons sk-

`V018__invalidate_sk_token_bound_indexes.sql` accompagne la politique
`secret-redaction-v7` : un jeton `sk-`, `sk-proj-` ou `sk-ant-` est masqué jusqu'à
255 caractères de corps, compté après le préfixe, et refusé dès 256. Sous
`secret-redaction-v6`, un jeton `sk-` de 256 à 260 caractères de corps (`sk-ant-` à
256) n'était ni masqué ni refusé : les dérivés existants peuvent le contenir en
clair. Comme V011, la migration incrémente la génération de chaque projet, le passe
à `NOT_INDEXED` et efface `last_indexed_at` ; le registre et les faits canoniques
sont conservés. La prochaine indexation reconstruit les dérivés lexicaux, et le
profil `content-v6` impose la reconstruction des vecteurs sémantiques. Un index
Lucene dont la version de politique diffère de `secret-redaction-v7` est traité
comme absent et reconstruit. Un fichier qui porte un jeton refusé est exclu des
index lexical et sémantique avec le diagnostic `INDEX_REDACTION_LIMIT`. V001 à V017
et leurs empreintes restent inchangées. `SchemaMigratorSkTokenBoundUpgradeTest`
migre une base V017 dont l'index Lucene contient un tel jeton et vérifie la
génération, le statut, le registre et la reconstruction.

Retour arrière : V018 ne change pas le schéma et un binaire antérieur ignore les
migrations qu'il ne connaît pas ; il ouvre donc la base et reconstruit ses dérivés
sous `secret-redaction-v6`, qui ne masque ni ne refuse un jeton `sk-` de 256 à 260
caractères de corps. Pour revenir en arrière sans rouvrir cette fenêtre, restaurer
la sauvegarde de `NEXUS_HOME` prise avant la mise à niveau.

## Mise à niveau V019 — voisinage et classe des jetons à préfixe

`V019__invalidate_token_context_bound_indexes.sql` accompagne la politique
`secret-redaction-v8` : le refus d'un jeton trop long lit le même texte que le
masquage, après remplacement des blocs de clé privée, et le corps des jetons
`xox?-`, `gh?_`, `sk_` et `rk_` est compté sur la même classe de caractères au
masquage et au refus. Sous `secret-redaction-v7`, un jeton `sk-`, `glpat-` ou
`xox?-` de plus de 255 caractères de corps collé à la ligne de fin d'un bloc de clé
privée, ou un jeton `xox?-`, `gh?_`, `sk_` ou `rk_` contenant un `_`, n'était ni
masqué ni refusé : les dérivés existants peuvent le contenir en clair. Comme V018,
la migration incrémente la génération de chaque projet, le passe à `NOT_INDEXED`
et efface `last_indexed_at` ; le registre et les faits canoniques sont conservés.
La prochaine indexation reconstruit les dérivés lexicaux, et le profil `content-v7`
impose la reconstruction des vecteurs sémantiques. Un fichier qui porte un jeton
refusé est exclu des index lexical et sémantique avec le diagnostic
`INDEX_REDACTION_LIMIT`. V001 à V018 et leurs empreintes restent inchangées.
`SchemaMigratorTokenContextBoundUpgradeTest` migre une base V018 dont l'index
Lucene contient ces deux formes de jeton et vérifie la génération, le statut, le
registre, le diagnostic et la reconstruction.

Retour arrière : V019 ne change pas le schéma ; un binaire antérieur ouvre la base
et reconstruit ses dérivés sous sa propre politique, qui laisse passer ces jetons.
Pour revenir en arrière sans rouvrir ces cas, restaurer la sauvegarde de
`NEXUS_HOME` prise avant la mise à niveau.

## Mise à niveau V020 — noms composés

`V020__invalidate_composite_name_indexes.sql` accompagne la politique
`secret-redaction-v9` : la valeur d'un élément XML ou d'une option dont le nom
composé se termine par une clé sensible (`<db-password>`, `<db_password>`,
`<my-token>`, `--api-key`, `--private-key`) est masquée, et une telle valeur XML
au-delà de 4 096 caractères fait refuser le fichier. Sous `secret-redaction-v8`,
ces valeurs n'étaient ni masquées ni refusées : les dérivés existants peuvent les
contenir en clair. Comme V019, la migration incrémente la génération de chaque
projet, le passe à `NOT_INDEXED` et efface `last_indexed_at` ; le registre et les
faits canoniques sont conservés. La prochaine indexation reconstruit les dérivés
lexicaux, et le profil `content-v8` impose la reconstruction des vecteurs
sémantiques. Un fichier qui porte une valeur refusée est exclu des index lexical
et sémantique avec le diagnostic `INDEX_REDACTION_LIMIT`. V001 à V019 et leurs
empreintes restent inchangées. `SchemaMigratorCompositeNameUpgradeTest` migre une
base V019 dont l'index Lucene contient ces valeurs et vérifie la génération, le
statut, le registre, le diagnostic et la reconstruction.

Retour arrière : V020 ne change pas le schéma ; un binaire antérieur ouvre la base
et reconstruit ses dérivés sous sa propre politique, qui laisse passer ces valeurs.
Pour revenir en arrière sans rouvrir ces cas, restaurer la sauvegarde de
`NEXUS_HOME` prise avant la mise à niveau.

## Mise à niveau V021 — marqueur BEGIN incomplet

`V021__invalidate_private_key_marker_indexes.sql` accompagne la politique
`secret-redaction-v10` : les tirets de fin d'un marqueur `-----BEGIN ` sont
cherchés sur sa ligne, et la recherche reprend juste après le `-----BEGIN ` d'un
marqueur qui n'ouvre pas de clé privée. Sous `secret-redaction-v9`, une ligne
`-----BEGIN ` incomplète, un littéral de code qui la contient ou un marqueur d'un
autre type collé au vrai marqueur faisait sauter le bloc de clé privée suivant,
laissé en clair ; un marqueur sans fin sur sa ligne pouvait au contraire masquer
tout le reste du contenu. Les dérivés existants peuvent donc contenir le corps
d'une clé privée en clair, ou un contenu masqué à tort. Comme V020, la migration
incrémente la génération de chaque projet, le passe à `NOT_INDEXED` et efface
`last_indexed_at` ; le registre et les faits canoniques sont conservés. La
prochaine indexation reconstruit les dérivés lexicaux, et le profil `content-v9`
impose la reconstruction des vecteurs sémantiques. V001 à V020 et leurs empreintes
restent inchangées. `SchemaMigratorPrivateKeyMarkerUpgradeTest` migre une base
V020 dont l'index Lucene contient le corps d'un bloc placé derrière une ligne
`-----BEGIN ` incomplète et vérifie la génération, le statut, le registre et la
reconstruction.

Retour arrière : V021 ne change pas le schéma ; un binaire antérieur ouvre la base
et reconstruit ses dérivés sous sa propre politique, qui laisse ces blocs en clair.
Pour revenir en arrière sans rouvrir ces cas, restaurer la sauvegarde de
`NEXUS_HOME` prise avant la mise à niveau.

## Mise à niveau V022 — END puis BEGIN sur une ligne

`V022__invalidate_end_begin_same_line_indexes.sql` accompagne la politique
`secret-redaction-v11` : un bloc de clé privée s'arrête avant le `-----BEGIN ` d'une
clé privée qui suit son `-----END` sur la même ligne, tirets partagés compris. Sous
`secret-redaction-v10`, le curseur passait au-delà de ce marqueur et le corps de la
seconde clé restait en clair (fichier commenté, concaténation de code, JSON à
plusieurs clés sur une ligne, fixture à plusieurs clés). Les dérivés existants peuvent
donc contenir le corps d'une clé privée en clair. Comme V021, la migration incrémente
la génération de chaque projet, le passe à `NOT_INDEXED` et efface `last_indexed_at` ;
le registre et les faits canoniques sont conservés. La prochaine indexation reconstruit
les dérivés lexicaux, et le profil `content-v10` impose la reconstruction des vecteurs
sémantiques. V001 à V021 et leurs empreintes restent inchangées.
`SchemaMigratorEndBeginSameLineUpgradeTest` migre une base V021 dont l'index Lucene
contient le corps d'un second bloc placé après un `-----END` sur sa ligne et vérifie la
génération, le statut, le registre et la reconstruction.

Retour arrière : V022 ne change pas le schéma ; un binaire antérieur ouvre la base
et reconstruit ses dérivés sous sa propre politique, qui laisse ces blocs en clair.
Pour revenir en arrière sans rouvrir ces cas, restaurer la sauvegarde de
`NEXUS_HOME` prise avant la mise à niveau.

## Mise à niveau V023 — formes d'affectation

`V023__invalidate_assignment_form_indexes.sql` accompagne la politique
`secret-redaction-v12` et le profil sémantique `content-v11`. La politique v11 laissait en
clair des valeurs que la v12 masque : clé placée en tête d'une chaîne citée
(`"POSTGRES_PASSWORD=…"`), clé camelCase (`dbPassword`), indice cité
(`config["password"] =`), second argument de `put`, `setProperty` et `setenv`, littéral SQL
(`IDENTIFIED BY`, `PASSWORD`), valeur triple-quotée, concaténée ou parenthésée, mot de passe
d'URL de moins de 3 caractères ou qui contient `@`, clés `AccountKey` et `SharedAccessKey`,
jetons `hf_`, `SG.` et `ya29.`, chemin d'un webhook Slack et lignes privées d'une clé PuTTY.
Les termes lexicaux et les embeddings existants peuvent donc contenir ces valeurs en clair.
Comme V022, la migration incrémente la génération de chaque projet, le passe à
`NOT_INDEXED` et efface `last_indexed_at` ; le registre et les faits canoniques sont
conservés. La prochaine indexation reconstruit les dérivés lexicaux, et le profil
`content-v11` impose la reconstruction des vecteurs sémantiques. V001 à V022 et leurs
empreintes restent inchangées. `SchemaMigratorAssignmentFormUpgradeTest` migre une base
V022 dont l'index Lucene contient en clair la valeur d'une affectation de chaîne citée et
vérifie la génération, le statut, le registre, la reconstruction et la migration unique.

Reconstruire : ouvrir NEXUS avec la nouvelle version, puis relancer l'indexation de chaque
projet (`nexus index`, ou l'outil d'indexation REST/MCP) ; un projet repassé en
`NOT_INDEXED` n'est ni cherchable ni utilisable en contexte avant cette reconstruction.

Retour arrière : V023 ne change pas le schéma ; un binaire antérieur ouvre la base et
reconstruit ses dérivés sous sa propre politique, qui laisse ces valeurs en clair. Pour
revenir en arrière sans rouvrir ces cas, restaurer la sauvegarde de `NEXUS_HOME` prise
avant la mise à niveau.

## Mise à niveau V024 — index du nom en minuscules

`V024__index_symbols_by_lower_name.sql` ajoute deux index sur `symbols` pour la recherche de
symboles d'une requête de moins de trois points de code (`AUD-PRF-01`) :
`idx_symbols_lower_name` sur `LOWER(name)` et `idx_symbols_file_lower_name` sur
`(file_id, LOWER(name))`. Ces requêtes ne cherchent plus de sous-chaîne : l'égalité puis le
préfixe du nom en minuscules sont servis par l'un de ces index, choisi selon la part du projet
dans la base, comme pour le préfiltre approché (V015, V017). La migration est une évolution de
schéma, pas une invalidation : aucune génération n'est incrémentée, aucun projet ne repasse
`NOT_INDEXED` et aucun dérivé n'est reconstruit. V001 à V023 et leurs empreintes restent
inchangées. `SchemaMigratorLowerNameIndexUpgradeTest` migre une base V023 et vérifie les deux
index, la conservation des projets, des générations et des symboles, et la migration unique.

Coût : le premier démarrage crée les deux index, en un temps proportionnel au nombre de symboles
(non mesuré isolément : voir [Mesure de la recherche courte](scale-regression-benchmark.md#recherche-courte-symbolshort)) ;
la base grossit d'environ 7 % (989 Mo contre 923 Mo à 1 million de symboles), et chaque écriture de
symbole maintient deux index de plus : le peuplement d'un projet de 1 million de symboles passe de
31,8 s à 38,4 s (+21 %), 11 % à 100 000 symboles ([coût de peuplement](scale-regression-benchmark.md#coût-de-peuplement-des-index-de-v024)).

Retour arrière : V024 ne change aucune donnée et un binaire antérieur ignore les migrations
qu'il ne connaît pas (`SchemaMigrator.migrate` ne contrôle pas une version de schéma
supérieure) ; il ouvre donc la base. Les deux index restent, sans effet sur ses requêtes, et
alourdissent ses écritures de symboles. Pour les retirer, restaurer la sauvegarde de
`NEXUS_HOME` prise avant la mise à niveau.

## Mise à niveau V025 — concaténations et formes d'appel

`V025__invalidate_concatenation_and_call_form_indexes.sql` accompagne la politique
`secret-redaction-v13` et le profil sémantique `content-v12`. La politique v12 laissait en
clair des valeurs que la v13 masque : littéral concaténé derrière un opérande non littéral ou
sur la ligne suivante, arguments d'un appel (`auth=HTTPBasicAuth('user', '…')`), mot de passe
d'une URL sans utilisateur (`redis://:…@hôte`), `SET PASSWORD FOR … = '…'`, chaîne
PostgreSQL `E'…'`, clé constante (`put(PASSWORD_KEY, "…")`), `putIfAbsent`, `Map.entry`,
infixe Kotlin `to` et second argument placé sur la ligne suivante. Les termes lexicaux et les
embeddings existants peuvent donc contenir ces valeurs en clair. Comme V023, la migration
incrémente la génération de chaque projet, le passe à `NOT_INDEXED` et efface
`last_indexed_at` ; le registre et les faits canoniques sont conservés. La prochaine
indexation reconstruit les dérivés lexicaux, et le profil `content-v12` impose la
reconstruction des vecteurs sémantiques. V001 à V024 et leurs empreintes restent inchangées.
`SchemaMigratorConcatenationFormUpgradeTest` migre une base V024 dont l'index Lucene contient
en clair un littéral concaténé et vérifie la génération, le statut, le registre, la
reconstruction et la migration unique.

Reconstruire : ouvrir NEXUS avec la nouvelle version, puis relancer l'indexation de chaque
projet (`nexus index`, ou l'outil d'indexation REST/MCP) ; un projet repassé en
`NOT_INDEXED` n'est ni cherchable ni utilisable en contexte avant cette reconstruction.

Retour arrière : V025 ne change pas le schéma ; un binaire antérieur ouvre la base et
reconstruit ses dérivés sous sa propre politique, qui laisse ces valeurs en clair. Pour
revenir en arrière sans rouvrir ces cas, restaurer la sauvegarde de `NEXUS_HOME` prise
avant la mise à niveau.

## Mise à niveau V026 — analyse lexicale sans signes diacritiques

`V026__invalidate_lexical_analysis_indexes.sql` accompagne l'analyse lexicale
`lexical-analysis-v1` : l'index et la requête retirent les signes diacritiques. Un index
construit avec une autre analyse garde des termes accentués qu'une requête pliée ne retrouve
pas. Comme V025, la migration incrémente la génération de chaque projet, le passe à
`NOT_INDEXED` et efface `last_indexed_at` ; le registre et les faits canoniques (fichiers,
symboles, relations) sont conservés. La prochaine indexation reconstruit l'index lexical et,
s'il est activé, l'index sémantique. V001 à V025 et leurs empreintes restent inchangées.
`SchemaMigratorLexicalAnalysisUpgradeTest` migre une base V025 qui contient un projet `READY`
et vérifie la génération, le statut, les faits conservés, le refus de la recherche, la
reconstruction et la migration unique.

La version d'analyse est aussi écrite dans les données de commit Lucene
(`nexus.lexical.analysis`). Un projet `READY` dont l'index lexical porte une autre version, ou
aucune, n'est pas servi : recherche, contexte et fédération le refusent comme un projet non prêt,
avec un message qui demande de réindexer. L'indexation suivante reconstruit entièrement cet index.
Le cas se présente après la restauration du seul dossier d'index, ou quand un binaire antérieur a
réindexé un projet avant une nouvelle mise à niveau : V026, déjà appliquée, ne s'exécute pas une
seconde fois, et ce contrôle la remplace.

Reconstruire : ouvrir NEXUS avec la nouvelle version, puis relancer l'indexation de chaque
projet (`nexus index`, ou l'outil d'indexation REST/MCP) ; un projet repassé en
`NOT_INDEXED` n'est ni cherchable ni utilisable en contexte avant cette reconstruction.

Héritage Java : une indexation lancée sur un projet `NOT_INDEXED` réanalyse tous ses fichiers ;
elle enregistre donc aussi les supertypes ([code-intelligence.md](code-intelligence.md#supertypes-java)).
Un projet resté `READY`, indexé par un binaire qui n'enregistrait pas les
supertypes, ne les gagne que pour ses fichiers modifiés : lancer `nexus index <projet> --rebuild`.

Retour arrière : V026 ne change pas le schéma et un binaire antérieur ouvre la base, mais il
ne contrôle pas la version d'analyse : sur un projet déjà reconstruit, une requête accentuée ne
trouverait plus les termes pliés. Restaurer la sauvegarde de `NEXUS_HOME` prise avant la mise à
niveau, ou lancer `nexus index <projet> --rebuild` avec le binaire antérieur. Au retour à la
version courante, ce projet est refusé jusqu'à `nexus index <projet>`.

## Mise à niveau V027 — formats de configuration

`V027__invalidate_configuration_format_indexes.sql` accompagne la politique
`secret-redaction-v14`. La politique v13 laisse en clair
des valeurs que la v14 masque : paire nom et valeur (YAML, JSON, attributs XML), scalaire YAML
de bloc, heredoc, triple quote sur plusieurs lignes, continuation de ligne, `ENV` et `ARG` à
séparateur blanc, `#define`, `?=`, `default` d'un bloc Terraform `variable`, `curl -u` et
`ConvertTo-SecureString` ([formes détaillées](secret-redaction.md)). Les termes lexicaux et les
embeddings d'un index antérieur peuvent donc contenir ces valeurs. Comme V025, la migration
incrémente la génération de chaque projet, le passe à `NOT_INDEXED` et efface
`last_indexed_at` ; le registre et les faits canoniques sont conservés. La prochaine indexation
reconstruit les dérivés lexicaux, et la version de politique, portée par le profil sémantique,
impose la reconstruction des vecteurs. V001 à V026 et leurs empreintes restent inchangées.
`SchemaMigratorConfigurationFormatUpgradeTest` migre une base V026 dont l'index Lucene contient
en clair la valeur d'une paire et vérifie la génération, le statut, le registre, la
reconstruction et la migration unique.

Reconstruire : ouvrir NEXUS avec la nouvelle version, puis relancer l'indexation de chaque
projet (`nexus index`, ou l'outil d'indexation REST/MCP) ; un projet repassé en
`NOT_INDEXED` n'est ni cherchable ni utilisable en contexte avant cette reconstruction.

Retour arrière : V027 ne change pas le schéma ; un binaire antérieur ouvre la base et
reconstruit ses dérivés sous sa propre politique, qui laisse ces valeurs en clair. Pour
revenir en arrière sans rouvrir ces cas, restaurer la sauvegarde de `NEXUS_HOME` prise
avant la mise à niveau.

## Mise à niveau V028 — formes de valeur

`V028__invalidate_redacted_value_form_indexes.sql` accompagne la politique `secret-redaction-v15`. La politique v14
laisse en clair des noms de phrase de passe, de clé et des pluriels composés, des options et des listes, des valeurs
non citées au-delà d'un séparateur, des tableaux et déclarations typées, des accents graves, de nouvelles familles de
jetons, les webhooks Discord et les signatures d'URL : les index dérivés peuvent les contenir.

La migration incrémente la génération de chaque projet et le repasse en `NOT_INDEXED` ; le registre est conservé. Les
fichiers désormais exclus (mots de passe, jetons, historiques de commandes) disparaissent à la reconstruction. Après la
mise à niveau, réindexer chaque projet (`nexus index <projet>`). Le profil sémantique passe à `content-v15`.

Retour arrière : V028 ne change pas le schéma ; un binaire antérieur ouvre la base et reconstruit les index sous sa
propre politique, avec les formes ci-dessus de nouveau en clair.

## OpenSpec installer-client-configuration

Spec : [`openspec/specs/installer-client-configuration/spec.md`](../../openspec/specs/installer-client-configuration/spec.md) ; les exigences sur l'accent circonflexe, les messages en installation silencieuse, le chargement de la configuration par les lanceurs natifs et les connecteurs MCP natifs sont dans le changement archivé [`2026-12-16-sprint-15-installateur-caret`](../../openspec/changes/archive/2026-12-16-sprint-15-installateur-caret/specs/installer-client-configuration/spec.md), celles sur l'avis de Docker Desktop en installation silencieuse et sur le contrôle de toutes les boîtes du gabarit dans le changement archivé [`2026-11-15-sprint-16-installateur-msgbox-docker`](../../openspec/changes/archive/2026-11-15-sprint-16-installateur-msgbox-docker/specs/installer-client-configuration/spec.md) ; matrice de traçabilité : [openspec-traceability.md](openspec-traceability.md). Le comportement vu de l'utilisateur est décrit dans [Installation Windows](../user/windows-installation.md) (« Écran 4 — Configuration runtime », « Écran 8 — Configuration Docker », « Écran 9 — Clients IA », « Fichiers générés » et « Désinstallation »).

### Comportement existant vérifié (installer-client-configuration)

| Étiquette | Fait | Source |
|---|---|---|
| [Existant vérifié] | Les scripts de connexion et de déconnexion sont du texte PowerShell assemblé par l'installateur, écrit dans `{app}\integrations\` par `SavePowerShellScript` en UTF-8 avec BOM, et exécuté par `{sys}\WindowsPowerShell\v1.0\powershell.exe` (Windows PowerShell 5.1). Sans BOM, 5.1 lirait le script dans la page ANSI, où `SaveStringToFile` convertit U+FF07 ou U+02BC en apostrophe ASCII. | `packaging/windows/nexus-installer.iss.template:1910-1918`, `:2028`, `:2199`, `:2274` |
| [Existant vérifié] | `nexus-json.ps1` est le seul lecteur et écrivain des fichiers JSON des clients : `Read-ClientJson` lit en UTF-8 et lève une exception si le contenu n'est pas un objet JSON, `Get-ClientSection` si la section `servers` ou `mcpServers` n'en est pas un ; `Save-CleanJson` écrit un fichier temporaire du même dossier puis appelle `[System.IO.File]::Replace`, qui garde l'original sous `<fichier>.nexus-backup-<yyyyMMddHHmmss>` (suffixe `-N` si ce nom existe), et remet l'original en place si le remplacement échoue après l'avoir renommé. | `packaging/windows/nexus-installer.iss.template:1964-2027` |
| [Existant vérifié] | `Add-NexusServerEntry` lit et contrôle tous les fichiers avant d'en écrire un. `Remove-NexusServerEntry` continue après un fichier illisible et lève une exception à la fin. | `packaging/windows/nexus-installer.iss.template:2000-2027` |
| [Existant vérifié] | Les quatre scripts JSON (`connect-copilot-jetbrains.ps1`, `connect-claude-desktop.ps1`, `disconnect-copilot-jetbrains.ps1`, `disconnect-claude-desktop.ps1`) commencent par `$ErrorActionPreference = 'Stop'` et un `trap` qui affiche `NEXUS: <message>` puis sort en 1 ; le message nomme le fichier, jamais son contenu. | `packaging/windows/nexus-installer.iss.template:2188-2199`, `:2261-2274`, `:2371-2385` |
| [Existant vérifié] | `PowerShellSingleQuote` double U+0027, U+2018, U+2019, U+201A et U+201B, que PowerShell traite tous comme délimiteurs de chaîne simple. | `packaging/windows/nexus-installer.iss.template:631` |
| [Existant vérifié] | La désinstallation conserve le drapeau `CopilotJetBrainsManaged` ou `ClaudeDesktopManaged` et journalise le code quand le script de déconnexion échoue : une désinstallation ultérieure réessaie. | `packaging/windows/nexus-installer.iss.template:2843-2860` |
| [Existant vérifié] | `config\nexus-native.env.cmd`, `docker\.env`, `integrations\codex-desktop.mcp.toml`, `integrations\copilot-jetbrains.mcp.json` et `integrations\generic-mcp.json` sont écrits par `SaveUtf8TextFile`, c'est-à-dire `SaveStringsToUTF8FileWithoutBOM` : UTF-8 sans BOM, suivi d'un saut de ligne final que `cmd.exe`, Compose, TOML et JSON ignorent. Un BOM ferait partie de la première clé du `.env` lue par Compose. | `packaging/windows/nexus-installer.iss.template:1617-1631`, `:1658`, `:1703`, `:2178-2180`, `:2212-2214`, `:2220-2222` |
| [Existant vérifié] | Dans `config\nexus-native.env.cmd`, `NEXUS_HOME` est écrit par `CmdEnvPathValue` : une valeur qui contient un caractère non ASCII et commence, sans tenir compte de la casse ASCII et à une frontière de dossier, par `LOCALAPPDATA` ou `USERPROFILE` (préfixe le plus long) devient `%LOCALAPPDATA%\…` ou `%USERPROFILE%\…`, que `cmd.exe` développe depuis l'environnement Unicode ; une valeur ASCII reste littérale ; le reste du chemin et les autres valeurs sont échappés par `CmdEnvEscape` (`%` doublé). Sous un profil accentué, le `NEXUS_HOME` par défaut s'écrit donc `set "NEXUS_HOME=%USERPROFILE%\.nexus"`, en ASCII. | `scripts/release/harden-windows-installer-source.ps1:35-84`, `:247-255` |
| [Existant vérifié] | Si les lignes `set` gardent un caractère non ASCII, `CmdUtf8Frame` les encadre : page de code courante relevée par `for /f "tokens=2 delims=:." %%P in ('chcp')`, `chcp 65001 >nul`, lignes `set`, puis `chcp <page d'origine> >nul`. Un contenu ASCII est écrit sans cadre. Les sorties de `chcp` vont vers `nul` : le canal JSON-RPC de `nexus-mcp.cmd` n'est pas pollué. | `scripts/release/harden-windows-installer-source.ps1:35-46`, `:86-102`, `scripts/release/harden-windows-rest-auth-source.ps1:15`, `:38` |
| [Existant vérifié] | L'assistant refuse un dossier d'installation dont le nom ne fait pas l'aller-retour `String` → `AnsiString` → `String` (page ANSI active) : `NextButtonClick` reste sur la page du dossier, `PrepareToInstall` arrête une réinstallation où cette page est sautée, avec un message qui nomme la limite du runtime Java embarqué. Le message passe par `SuppressibleMsgBox` : en installation silencieuse avec `/SUPPRESSMSGBOXES`, il est journalisé sans fenêtre et l'installation s'interrompt. | `packaging/windows/nexus-installer.iss.template:1339-1356`, `:1369-1374`, `:1606-1611` |
| [Existant vérifié] | L'installateur smoke coche Codex Desktop et le client générique : il écrit `codex-desktop.mcp.toml`, `connect-codex-desktop.ps1` et `generic-mcp.json`, sans connecter aucun client. | `packaging/windows/nexus-installer.iss.template:1256-1272`, `:2811` |
| [Existant vérifié] | `ContainsUnsafeConfigChars` refuse dans `NEXUS_HOME`, le token REST et le dossier de dépôt Docker le retour chariot (`#13`), le saut de ligne (`#10`) et le guillemet double, seuls caractères qui cassent un format écrit : une fin de ligne ajoute une ligne au fichier, le guillemet ferme `set "…"`. Invariant : une valeur acceptée est littérale pour son lecteur. Dans `config\nexus-native.env.cmd`, chaque valeur est entre guillemets (`set "NOM=valeur"`, `%` doublé par `CmdEnvEscape`) et les lanceurs désactivent l'expansion retardée, si bien que `^` y reste littéral ; dans `docker\.env`, `DotEnvQuoted` met la valeur entre apostrophes. Un profil `C:\Users\a^b` donne `set "NEXUS_HOME=C:\Users\a^b\.nexus"` et `NEXUS_REPOSITORY_BIND='C:/Users/a^b'`. La page Docker contrôle aussi `NEXUS_HOME`, même quand la page Runtime est sautée. L'URL Ollama a sa propre règle, `OllamaUrlRefusal`, appliquée sur sa page et sur la page « Prêt », jamais sur la page Docker. | `scripts/release/harden-windows-installer-source.ps1:104-121`, `:166-172`, `:227-234`, `:249`, `:284`, `scripts/release/build-windows-distribution.ps1:260` |
| [Existant vérifié] | Toutes les boîtes de la validation des pages passent par `SuppressibleMsgBox(…, MB_OK, IDOK)` : refus de `NextButtonClick`, chacun suivi de `Result := False; exit;`, avis de port réservé au REST natif et avis de port remplacé de `NotifyPortSelection`. En installation silencieuse avec `/SUPPRESSMSGBOXES`, le message est journalisé sans fenêtre et un refus arrête l'installation ; sans ce paramètre, la boîte reste affichée. Les blocs ajoutés par le durcissement suivent la même forme. | `packaging/windows/nexus-installer.iss.template:873-880`, `:1357-1538`, `scripts/release/harden-windows-installer-source.ps1:157-235` |
| [Existant vérifié] | `StartDockerDesktopAfterInstall` quitte si Docker Desktop n'a pas été installé par l'installateur, lance Docker Desktop (`ewNoWait`), journalise le lancement, puis n'affiche sa boîte d'information (conditions Docker à accepter au premier démarrage) que sous `not WizardSilent()`. `MsgBox` n'est supprimée par aucun paramètre : sans cette garde, un déploiement `/VERYSILENT`, avec ou sans `/SUPPRESSMSGBOXES`, attendrait une fenêtre invisible. | `packaging/windows/nexus-installer.iss.template:2593-2612`, appel `:2813` |
| [Existant vérifié] | Chaque `MsgBox(` du code de l'installateur est précédé, dans sa routine, d'une garde de mode silencieux : `RunWhileClaudeDesktopClosed` (`WizardSilent()` ou `UninstSilent` quittent la boucle avant la boîte), l'avis d'échec des clients IA (`not WizardSilent()`), la question de suppression des données à la désinstallation (`not UninstSilent`) et l'avis de Docker Desktop. `[Run]` démarre Docker avec `skipifsilent`. | `packaging/windows/nexus-installer.iss.template:2136-2141`, `:2605-2606`, `:2825-2826`, `:2935-2939`, `:75` |
| [Existant vérifié] | Le contrôle de la source durcie lit la section `[Code]` sans ses chaînes ni ses commentaires, routine par routine : tout `MsgBox(`, `TaskDialogMsgBox(`, `InputBox(` ou `InputQuery(` doit suivre `WizardSilent()` ou `UninstSilent` dans sa routine, et `SuppressibleMsgBox(` n'est admis que dans `NextButtonClick` et `NotifyPortSelection`. Une garde retirée de l'avis Docker Desktop, un `MsgBox` ou un `SuppressibleMsgBox` ajouté à une routine sans garde, et la sortie anticipée retirée de `StartDockerDesktopAfterInstall` sont chacun rejetés (contrôles négatifs). | `scripts/release/test-windows-config-escaping.ps1:458-560`, exécuté par `.github/workflows/windows-installer.yml:85` |
| [Existant vérifié] | `nexus.cmd`, `nexus-mcp.cmd`, `nexus-assistant-clients.cmd` et `nexus-rest.cmd` chargent `config\nexus-native.env.cmd` par `if not exist "%~dp0config\nexus-native.env.cmd" goto run`, `pushd "%~dp0config" || goto configError`, `call .\nexus-native.env.cmd`, `popd`, puis lancent leur programme après `:run`, depuis le dossier courant de l'appelant. `CALL` double un `^` de son argument même entre guillemets : il ne reçoit qu'un chemin relatif fixe, et `%~dp0` reste entre guillemets dans `if exist` et `pushd`. Si `pushd` échoue alors que le fichier existe, `:configError` écrit `NEXUS: cannot load "<dossier>\config\nexus-native.env.cmd"` sur la sortie d'erreur et rend `exit /b 1` sans lancer le programme. Sans le fichier, le lanceur garde ses défauts ; `nexus-rest.cmd` pose `127.0.0.1` et `8080` après `:run`. | `scripts/release/build-windows-distribution.ps1:258-318` |
| [Existant vérifié] | Les lanceurs sont écrits par `Write-NexusLauncher`, qui ramène chaque fin de ligne à CRLF avant l'écriture ASCII : la recherche d'une étiquette `goto` par `cmd.exe` ne dépend pas des fins de ligne du checkout. | `scripts/release/build-windows-distribution.ps1:251-256` |
| [Existant vérifié] | Le runtime jlinké de la distribution Windows porte `jdk.zipfs` et `jdk.management` en plus de `java.se`, `jdk.crypto.ec` et `jdk.unsupported` : `jdeps` ne lit que les JAR CLI, MCP et assistant, jamais le fast-jar Quarkus. Sans `jdk.zipfs`, `quarkus-run.jar` ne démarre pas (`Unable to find provider supporting jar scheme`) ; sans `jdk.management`, les métriques `jvm_gc_*` sont absentes. Avant le ZIP, le script démarre `rest\quarkus-run.jar` sur `app\runtime\bin\java.exe` : ports loopback libres, `NEXUS_HOME` et répertoire temporaire isolés, `NEXUS_REST_TRUST_LOCAL=true`, et les variables `NEXUS_REST_*`, `NEXUS_RUNTIME` et `NEXUS_DOCKER_HOST_FORWARD_ADDRESS` de l'appelant retirées puis restaurées. Chaque argument qui contient une espace est entouré de guillemets, car `Start-Process -ArgumentList` ne les ajoute pas sous Windows PowerShell 5.1. Il exige, dans un délai de 120 s, `/q/health/live`, `/api/v1/projects`, des métriques `jvm_gc_*`, puis l'indexation et la recherche lexicale d'un projet jouet ; le processus doit rester vivant, le journal doit porter `Listening on: http://127.0.0.1:<port>` et ne citer ni `jar scheme`, ni `ProviderNotFoundException`, ni `Address already in use`, ni `BindException`. L'inventaire de la distribution (chemins, tailles, SHA-256) doit être identique avant et après. Le smoke ne qualifie ni la recherche sémantique ni les autres surfaces. | `scripts/release/build-windows-distribution.ps1:187-190`, `:379-383`, `:391-533`, `:535` |
| [Existant vérifié] | Une entrée MCP native, écrite par un connecteur (`McpEntryPsLiteral` pour Copilot JetBrains et Claude Desktop, `McpCommandArrayPs` pour les `mcp add` de Copilot CLI, Claude Code et Codex CLI) ou dans un fragment d'import (`NativeMcpCommandJson`, `NativeCodexToml`), lance directement `{app}\app\runtime\bin\java.exe --enable-native-access=ALL-UNNAMED -jar {app}\lib\nexus-mcp.jar`, sans `cmd.exe` : `cmd.exe /d /s /c <chemin>` retire les guillemets et analyse le chemin sans protection, si bien qu'une espace coupe la commande et qu'un `^` disparaît. `NativeMcpEnvironment` donne à l'entrée `NEXUS_HOME` (sans barre oblique finale) et, s'ils ne sont pas vides, `NEXUS_SEMANTIC_PROVIDER` et `NEXUS_OLLAMA_BASE_URL`, puis l'exception HTTP si l'URL en a besoin, valeurs que `config\nexus-native.env.cmd` donne à `nexus-mcp.cmd` ; elles sont écrites dans l'objet `env` des entrées JSON, la table `env` du TOML Codex, ou passées par `--env` (Copilot CLI, Codex CLI) et `-e` (Claude Code) avant `--`. | `packaging/windows/nexus-installer.iss.template:1755-1851`, `:1853-1896`, `:2031-2076`, `:2240`, `:2296`, `:2316` |
| [Existant vérifié] | `OllamaUrlRefusal` applique à l'URL Ollama la règle d'`OllamaEndpointResolver` : HTTP ou HTTPS, hôte et caractères valides pour `java.net.URI`, aucun identifiant, HTTP réservé au bouclage (`localhost`, `::1`, IPv4 valide en `127.`) sauf si `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA` vaut `true` dans l'environnement de l'installateur. `NextButtonClick` l'appelle sur la page Ollama et sur la page « Prêt », atteinte même quand la page Ollama est sautée ou l'installation silencieuse : aucun fichier n'est encore écrit. Le message ne recopie pas l'URL, qui peut contenir un mot de passe. Une URL vide enregistrée par une installation sans Ollama laisse l'URL par défaut. Quand Ollama est désactivé, la page « Prêt » remplace par l'URL locale par défaut une URL que NEXUS refuserait sans exception, saisie ou reprise du registre : un guillemet y fermerait `set "…"` et lancerait une commande à chaque démarrage. | `packaging/windows/nexus-installer.iss.template` (`OllamaUrlRefusal`, `NextButtonClick`, `LoadPreviousOllamaSettings`) |
| [Existant vérifié] | `OllamaInsecureExceptionNeeded` écrit `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true` dans `docker\.env`, `config\nexus-native.env.cmd` et l'`env` des entrées MCP natives, seulement pour une URL acceptée grâce à l'exception : les programmes installés n'héritent pas de l'environnement de l'assistant. Les lignes suivent les blocs que les scripts de durcissement remplacent. | `packaging/windows/nexus-installer.iss.template` (`WriteNativeConfiguration`, `WriteDockerConfiguration`, `NativeMcpEnvironment`), `scripts/release/test-windows-config-escaping.ps1` (`Get-OllamaPolicyViolations`) |
| [Existant vérifié] | Les verdicts sont comparés sur une table commune, `core/src/test/resources/ollama/endpoint-policy-cases.tsv` : `OllamaEndpointResolverTest` l'applique au runtime, `test-ollama-endpoint-policy.ps1` aux fonctions Pascal extraites du gabarit et compilées dans un installateur qui n'installe rien. Une copie qui accepte tout hôte en `127.` doit échouer sur `http://127.evil.example`. | `scripts/release/test-ollama-endpoint-policy.ps1`, exécuté par `.github/workflows/windows-installer.yml` |
| [Existant vérifié] | L'installateur smoke lit `SemanticProvider` et `OllamaBaseUrl` dans sa seule clé `NEXUS-Smoke` et ne télécharge jamais Ollama : `test-windows-installer.ps1` joue le refus silencieux, l'exception écrite, l'exception inutile et l'URL refusée avec Ollama désactivé. | `packaging/windows/nexus-installer.iss.template` (`InitializeWizard`, `InstallOllamaIfNeeded`), `scripts/release/test-windows-installer.ps1` (`Install-WithOllamaUrl`) |

### Empreintes des prérequis téléchargés (`audit-1116-s7-hygiene-code-scripts-installateur`)

Les versions, le build et les SHA-256 de Docker Desktop et d'Ollama que l'installateur vérifie avant de les lancer sont écrits une seule fois, dans `config/tool-integrity.properties` (`docker-desktop.version`, `docker-desktop.build`, `docker-desktop.<build>.windows.sha256`, `ollama.windows-setup.version`, `ollama.<version>.windows-setup.sha256`). `build-windows-installer.ps1` (`:162-166`) les lit par `Get-NexusToolIntegrityValue` (clé absente ou valeur qui n'est pas 64 caractères hexadécimaux : échec qui nomme la clé, aucun setup produit) et remplace les jetons `@@DOCKER_DESKTOP_*@@` et `@@OLLAMA_*@@` du template (`packaging/windows/nexus-installer.iss.template:11-15`). Le code Pascal lit ces `#define` par `{#…}` : URL versionnées (`:714`, `:1560`), `VerifyFileSha256` (`:641`) puis Authenticode avant exécution (`:728`, `:1574`). `harden-windows-installer-source.ps1` ne contient plus aucune empreinte.

```mermaid
flowchart LR
    subgraph Source["Sources versionnées"]
        P["config/tool-integrity.properties<br/>docker-desktop.* / ollama.windows-setup.*"]
        T["nexus-installer.iss.template<br/>#define @@…@@, URL {#…}, VerifyFileSha256"]
    end
    M["NexusScript.psm1<br/>Get-NexusToolIntegrityValue"]
    B["build-windows-installer.ps1<br/>remplace les jetons"]
    H["harden-windows-installer-source.ps1<br/>transformations sans empreinte"]
    W["test-windows-installer.ps1"]
    A["test-tool-integrity-anchors.sh<br/>aucune empreinte en littéral"]
    G["source .iss générée → ISCC"]
    P --> M
    M --> B
    M --> W
    T --> B
    B --> H --> G
    P --> A
```

**Monter Docker Desktop ou Ollama.** Modifier `config/tool-integrity.properties` seul (version, build ou version d'Ollama, et l'empreinte correspondante, relevée sur le fichier officiel), puis `distribution/README.md` (version et empreinte citées, égales au fichier d'intégrité : `test-tool-integrity-anchors.sh`). Aucun script ni le template ne change ; `bash .claude/scripts/contracts.sh` refuse une empreinte recopiée dans `scripts/` ou `packaging/`.

### Vue (installer-client-configuration)

#### Vue UML de séquence — Comment un script de connexion modifie-t-il les fichiers de configuration d'un client ? (existant)

```mermaid
sequenceDiagram
    participant S as connect-claude-desktop.ps1
    participant J as nexus-json.ps1
    participant F as Fichiers de configuration
    S->>J: Add-NexusServerEntry(fichiers, mcpServers, entrée)
    loop chaque fichier, état remis à vide
        J->>F: ReadAllText(fichier, UTF-8)
        alt JSON invalide, racine ou section non objet
            J-->>S: exception
            S-->>S: trap : NEXUS: message, code 1, aucun fichier écrit
        else entrée nexus déjà présente
            J-->>J: fichier suivant
        else objet lu sans entrée nexus
            J-->>J: fichier retenu pour écriture
        end
    end
    loop chaque fichier retenu
        J->>F: WriteAllText(fichier.nexus-guid.tmp, UTF-8 sans BOM)
        J->>F: File.Replace(tmp, fichier, fichier.nexus-backup-horodatage)
    end
    J-->>S: nombre d'entrées ajoutées
```

Notation : UML de séquence. Exigences portées : « Les configurations des clients sont lues et écrites en UTF-8 », « Un fichier de configuration illisible n'est jamais réécrit », « Une sauvegarde précède toute réécriture d'une configuration existante ».

Codes de sortie des scripts JSON : `0` entrée ajoutée (connexion) ou entrée retirée de chaque fichier lisible (déconnexion), `10` client absent, `20` entrée déjà présente partout, `30` Claude Desktop ouvert, `1` fichier ou section illisible, ou remplacement impossible.

#### Vue UML de séquence — Comment un lanceur natif charge-t-il la configuration native ? (existant)

```mermaid
sequenceDiagram
    participant A as Appelant (dossier courant caller)
    participant L as nexus.cmd (dossier in^st)
    participant E as nexus-native.env.cmd
    participant C as Console (page d'origine, ex. 850)
    participant P as nexus.exe ou java.exe
    A->>L: démarrage (setlocal DisableDelayedExpansion)
    alt fichier absent (distribution portable)
        L->>L: goto run, valeurs par défaut
    else fichier présent
        L->>L: pushd "%~dp0config"
        alt pushd échoue
            L-->>A: NEXUS: cannot load "…\config\nexus-native.env.cmd" (sortie d'erreur), code 1, programme non lancé
        else pushd réussit
            L->>E: call .\nexus-native.env.cmd (chemin relatif, sans ^)
            alt contenu ASCII (NEXUS_HOME écrit %USERPROFILE%\.nexus)
                E->>E: set "NEXUS_HOME=%USERPROFILE%\.nexus"
                Note over E: expansion par cmd.exe depuis la variable Unicode
            else contenu avec caractère non ASCII
                E->>C: chcp : page d'origine relevée
                E->>C: chcp 65001
                E->>E: set "NEXUS_HOME=D:\Données\Łódź\nexus" (lignes lues en UTF-8)
                E->>C: chcp <page d'origine>
            end
            E-->>L: variables posées
            L->>L: popd (dossier courant = caller)
        end
    end
    L->>P: :run, "%~dp0…" %* depuis caller, hérite de NEXUS_HOME
    P-->>L: code de sortie
    L-->>A: exit /b %ERRORLEVEL%
```

Notation : UML de séquence. Exigences portées : « Les lanceurs natifs reçoivent les valeurs de la configuration native telles qu'elles ont été saisies », « Un lanceur natif charge sa configuration quel que soit le dossier d'installation » et, pour l'écriture du fichier, « Les fichiers de configuration générés par l'installateur sont écrits en UTF-8 sans BOM ». La branche ASCII couvre les valeurs par défaut sous un profil accentué sans dépendre de `chcp` ; la branche `chcp` sert à une valeur saisie hors profil ou à un caractère non ASCII dans une autre variable (token REST).

#### Vue UML de séquence — Comment la page Docker valide-t-elle ses valeurs en installation silencieuse ? (existant)

```mermaid
sequenceDiagram
    participant S as Setup (/VERYSILENT /SUPPRESSMSGBOXES)
    participant N as NextButtonClick(DockerPage)
    participant V as ContainsUnsafeConfigChars
    participant L as Journal (/LOG)
    S->>N: clic Suivant simulé
    N->>V: NEXUS_HOME, dossier de dépôt
    alt valeur avec CR, LF ou guillemet double
        V-->>N: vrai
        N->>L: SuppressibleMsgBox (supprimée, IDOK) : message journalisé
        N-->>S: False
        S->>S: arrêt, code de sortie non nul, aucune configuration écrite
    else valeur sans ces caractères (C:\Users\a^b compris)
        V-->>N: faux
        N-->>S: True
        S->>S: page suivante, puis écriture de docker\.env (NEXUS_REPOSITORY_BIND='C:/Users/a^b')
    end
```

Notation : UML de séquence. Exigences portées : « L'assistant accepte un accent circonflexe dans les valeurs de la configuration générée » et « En installation silencieuse, les messages de l'assistant n'attendent aucune réponse ». Les autres refus de `NextButtonClick` suivent la même branche « vrai » ; un avis de port est journalisé de la même façon sans rendre `False`.

#### Vue UML de séquence — Que fait l'étape post-installation après l'installation de Docker Desktop ? (réalisée par `2026-11-15-sprint-16-installateur-msgbox-docker`)

```mermaid
sequenceDiagram
    participant S as Setup (/VERYSILENT)
    participant P as CurStepChanged(ssPostInstall)
    participant D as StartDockerDesktopAfterInstall
    participant X as Docker Desktop
    participant L as Journal (/LOG)
    S->>P: ssPostInstall
    P->>D: si Docker Desktop installé par l'installateur
    D->>X: Exec (ewNoWait)
    X-->>D: lancé
    D->>L: lancement journalisé
    alt installation interactive
        D->>S: MsgBox (conditions Docker à accepter)
        S-->>D: OK
    else installation silencieuse
        D-->>P: retour sans boîte
    end
    P-->>S: fin de l'étape
```

Notation : UML de séquence. Exigence portée : « Une installation silencieuse n'attend aucune réponse après l'installation de Docker Desktop ». Si `Exec` échoue, ni journal de lancement ni boîte : comportement inchangé.

#### Organigramme — Comment le contrôle de la source durcie juge-t-il les boîtes modales ? (cible)

```mermaid
flowchart TD
    A["Section [Code] de la source durcie"] --> B["Retirer chaînes et commentaires"]
    B --> C["Découper en routines"]
    C --> D{"MsgBox, TaskDialogMsgBox, InputBox ou InputQuery ?"}
    D -- non --> G
    D -- oui --> E{"WizardSilent() ou UninstSilent avant l'appel, dans la routine ?"}
    E -- non --> F["Violation : routine et appel"]
    E -- oui --> G{"SuppressibleMsgBox hors NextButtonClick et NotifyPortSelection ?"}
    G -- oui --> F
    G -- non --> H["Contrôle réussi"]
```

Notation : organigramme (pas UML). Exigence portée : « Le contrôle de la source durcie refuse toute boîte modale sans garde de mode silencieux ».

#### Organigramme à sous-graphes — Qui porte la règle de l'URL Ollama et qui la compare ? (existant)

```mermaid
flowchart LR
    subgraph assistant["Assistant Windows"]
        page["NextButtonClick : pages Ollama et Prêt"]
        regle["OllamaUrlRefusal"]
        loopback["IsLoopbackOllamaHost"]
    end
    subgraph coeur["Cœur NEXUS"]
        resolver["OllamaEndpointResolver"]
        lecture["Lectures NEXUS_* de src/main"]
    end
    subgraph controles["Contrôles"]
        table["endpoint-policy-cases.tsv"]
        testjava["OllamaEndpointResolverTest"]
        testwin["test-ollama-endpoint-policy.ps1"]
        extracteur["environment_variables.py"]
        contrat["docker_contracts.py"]
    end
    compose["docker-compose.yml.template"]
    page --> regle
    regle --> loopback
    table --> testjava
    table --> testwin
    testjava --> resolver
    testwin --> regle
    lecture --> extracteur
    extracteur --> contrat
    compose --> contrat
```

Notation : organigramme à sous-graphes (pas UML). Exigences portées : « La règle Ollama de l'assistant est comparée à celle du runtime » et, pour les variables du Compose, « Le compose officiel transmet les variables lues par NEXUS » ([conteneur](ci-and-supply-chain.md#openspec-container-image-hardening)).

#### Vue UML de séquence — Quand l'URL Ollama est-elle contrôlée, page affichée ou sautée ? (existant)

```mermaid
sequenceDiagram
    actor U as Utilisateur
    participant A as Assistant Windows
    participant R as OllamaUrlRefusal
    participant F as Configurations générées
    U->>A: valide la page Ollama
    A->>R: URL, exception lue dans l'environnement
    alt URL refusée
        R-->>A: raison
        A-->>U: message, reste sur la page
    else URL acceptée
        R-->>A: vide
        A-->>U: page suivante
    end
    Note over A: page sautée hors du profil personnalisé
    U->>A: valide la page Prêt
    A->>R: URL finale, saisie ou reprise du registre
    alt URL refusée
        R-->>A: raison
        A-->>U: message ou journal, aucune écriture
    else URL acceptée
        R-->>A: vide
        A->>F: URL, et exception si HTTP distant
    end
```

Notation : UML de séquence. Exigences portées : « L'assistant refuse une URL Ollama que NEXUS refuserait au démarrage », « L'exception HTTP de l'assistant est transmise aux programmes installés ».

#### Organigramme — Quelle URL Ollama est acceptée ? (existant)

```mermaid
flowchart TD
    debut([URL et exception]) --> forme{"Schéma http ou https, hôte valide, caractères d'URI ?"}
    forme -- non --> refus([Refus])
    forme -- oui --> identifiants{"Identifiants dans l'URL ?"}
    identifiants -- oui --> refus
    identifiants -- non --> https{"HTTPS ?"}
    https -- oui --> accepte([Acceptée])
    https -- non --> local{"localhost, ::1 ou IPv4 valide en 127. ?"}
    local -- oui --> accepte
    local -- non --> exception{"NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true ?"}
    exception -- oui --> accepteHttp([Acceptée, exception écrite])
    exception -- non --> refus
```

Notation : organigramme (pas UML). Exigence portée : « L'assistant refuse une URL Ollama que NEXUS refuserait au démarrage ».

### Écarts et limites (installer-client-configuration)

- Un fichier déjà corrompu par une version antérieure de l'installateur n'est pas réparé.
- `chcp` exige une console. Un lanceur démarré avec une console cachée (`CREATE_NO_WINDOW`, mode mesuré) lit correctement une valeur littérale non ASCII ; un lanceur démarré sans aucune console (`DETACHED_PROCESS`) garde sa page de code et la lit mal (relevé local en page 850). Les valeurs littérales non ASCII de `config\nexus-native.env.cmd` sont donc réservées aux lanceurs qui disposent d'une console ; les entrées MCP natives des clients ne lisent pas ce fichier et reçoivent leurs valeurs en Unicode dans leur environnement ; un `NEXUS_HOME` accentué sous le profil, écrit `%USERPROFILE%\…`, n'est pas concerné.
- Un `NEXUS_HOME` accentué sous le profil, écrit `%USERPROFILE%\…` ou `%LOCALAPPDATA%\…`, suppose la variable définie au lancement du lanceur : un programme qui démarre un lanceur avec un environnement sans cette variable donne `\.nexus`, à la racine du lecteur courant. Une valeur ASCII reste littérale et n'en dépend pas.
- Le runtime Java embarqué ne démarre pas depuis un dossier d'installation qui contient un caractère absent de la page ANSI du poste (par exemple `Ł` en page 1252) : `nexus.exe` signale `could not find java.dll`, `java.exe -jar` `Unable to access jarfile` (relevé local, Temurin 21). L'assistant refuse donc un tel dossier ; un dossier limité aux caractères de la page ANSI (accents compris) fonctionne. Les données (`NEXUS_HOME`) ne sont pas concernées : NEXUS lit la variable en Unicode.
- Le message `Docker Desktop n'est pas prêt` de `nexus-docker-up.cmd` est écrit par `SaveStringToFile` dans la page ANSI et s'affiche altéré dans une console OEM ; le comportement du lanceur n'en dépend pas (`packaging/windows/nexus-installer.iss.template:1723`, `:1749`).
- La page Docker n'est exercée par aucun smoke (Docker exclu du mode smoke) : l'acceptation d'un profil `C:\Users\a^b` en mode Docker est prouvée par le rejeu des règles Pascal (`ContainsUnsafeConfigChars`, `DockerPath`, `DotEnvQuoted`) dans `scripts/release/test-windows-config-escaping.ps1`, et l'absence de boîte modale par le contrat textuel de `NextButtonClick` ; ni l'installateur non smoke sous un tel profil avec Docker Desktop, ni une réinstallation silencieuse refusée sur la page Docker n'ont été rejoués.
- Un script tiers qui appelle un lanceur par `call "<dossier contenant ^>\nexus.cmd"` échoue avant que le lanceur soit lu : `CALL` double le `^` de son argument. Un lanceur démarré comme processus (raccourci, `cmd /c`) ou appelé sans `CALL` n'est pas concerné.
- Aucun client MCP réel n'est lancé par les tests : l'entrée native est démarrée comme un client la démarre, ligne de commande construite selon les règles de `CreateProcess` de Node, Rust, .NET et Java, dans un dossier qui contient `^` puis une espace ; l'entrée `cmd.exe /d /s /c <dossier>\nexus-mcp.cmd` du même dossier échoue (« Le chemin d'accès spécifié est introuvable » avec `^`, `'…\in' n'est pas reconnu…` avec une espace). Un client qui lancerait son serveur à travers un shell (`cmd.exe /c` avec la commande entière) analyserait de nouveau le chemin ; aucun des clients connectés n'est documenté comme le faisant, ce n'est pas mesuré.
- Une entrée `nexus` déjà présente n'est jamais réécrite : une entrée `cmd.exe /d /s /c …\nexus-mcp.cmd` écrite par une version précédente reste en place après la réinstallation et ne démarre pas depuis un dossier qui contient une espace ou un `^`. La supprimer dans le client, puis relancer le script de connexion.
- Les valeurs de l'environnement d'une entrée native sont celles de l'installation : une modification ultérieure de `config\nexus-native.env.cmd` ne les atteint pas.
- Le `.env` Docker n'est pas écrit par l'installateur smoke (déploiement natif seul) : son encodage est vérifié par le contrat statique (aucun `SaveStringToFile` sur `.env`, `.toml`, `.json` ni `nexus-native.env.cmd`), pas par une lecture Compose.
- La grammaire Pascal de l'URL Ollama est plus stricte que `java.net.URI` sur quelques formes rares : port vide, nul ou supérieur à 65535, zone IPv6 (`%eth0`) et caractère non ASCII sont refusés. L'assistant ne peut donc pas laisser passer une URL que NEXUS refuserait ; une telle forme se règle dans la configuration générée.
- L'écriture de l'exception dans `docker\.env` est prouvée par le contrat textuel de la source durcie, pas par un smoke : l'installateur smoke est natif seul.
- Les sauvegardes ne sont jamais supprimées ni relues par NEXUS ; elles contiennent ce que contenait le fichier, secrets d'autres serveurs MCP compris, et leur nettoyage revient à l'utilisateur.
- `File.Replace` remplace un lien symbolique par un fichier ordinaire et rompt un lien dur : une configuration tenue dans un dépôt de dotfiles par lien n'est plus suivie après la connexion.
- Un client ouvert peut réécrire son fichier entre la lecture et le remplacement ; Claude Desktop est attendu fermé (code 30), pas Copilot JetBrains. La version écrasée reste dans la sauvegarde.
- Le smoke `scripts/release/test-windows-installer.ps1` exécute `nexus-json.ps1`, les scripts de déconnexion installés et `connect-codex-desktop.ps1` ; les scripts de connexion JSON ne sont générés que pour un client détecté, ce que l'installateur smoke ne fait pas : le smoke appelle `Add-NexusServerEntry` comme eux, et des contrats textuels verrouillent leur forme. Le test d'échappement analyse la ligne générée en mémoire ; l'écriture UTF-8 avec BOM est vérifiée sur les scripts installés.
- [Limite] Le contrôle des boîtes lit tout le code de l'installateur, mais cherche la garde dans la routine avant l'appel, pas dans le bloc qui l'enveloppe : une garde placée sur une autre branche d'un `if` le satisfait à tort (revue). Chaînes et commentaires sont retirés par expression régulière, pas par un analyseur Pascal.
- Balayage du 15/11 (gabarit, deux scripts de durcissement, `scripts/release/build-windows-distribution.ps1`, lanceurs générés, `packaging/windows/detect-assistant-clients.ps1`) : aucune autre primitive modale (`TaskDialogMsgBox`, `InputBox`, `InputQuery`, `ExitSetupMsgBox`), aucun `pause`, `set /p` ni `Read-Host`. Les `Exec(…, ewWaitUntilTerminated)` (installeurs Docker Desktop et Ollama, scripts d'intégration, `docker compose down`) n'ont pas de délai borné : Inno Setup n'en offre pas ; un enfant bloqué suspend l'installation, ce qui n'est ni mesuré ni corrigé ici.
- En installation silencieuse, Docker Desktop est lancé sans attente : son propre écran de licence n'est pas supprimé et reste à accepter dans la session de l'utilisateur. L'étape `docker-desktop` de la liste de progression passe à `done` même si `Exec` n'a pas pu lancer Docker Desktop, sans message : écart connu de présentation, sans effet sur la fin de l'installation.
- Une installation silencieuse réelle avec installation automatique de Docker Desktop (poste sans Docker, WSL 2) n'a pas été rejouée : la garde est prouvée par le contrôle textuel de la source durcie et par la compilation de cette source avec Inno Setup 6, pas par une exécution.

## Mise à niveau du profil sémantique `content-v14`

Le profil `content-v14` indexe un vecteur par segment de fichier ([découpage](semantic-search.md#openspec-semantic-embedding-indexing)).
Aucune migration SQLite ne l'accompagne : la provenance de l'index vectoriel suffit. Seuls les projets
indexés avec la recherche sémantique activée sont concernés.

- Un index sémantique d'un autre profil ne rend aucun candidat ; la recherche lexicale, les symboles
  et le graphe répondent normalement.
- L'indexation suivante du projet (`nexus index <projet>`, REST ou MCP) reconstruit tout l'index
  sémantique, même sans fichier modifié. Sa durée suit le nombre de segments : prévoir plus de temps
  qu'avec un vecteur par fichier sur un dépôt aux fichiers longs ([mesures](../project/history/decoupage-semantique-mesures-2026-12-26.md)).
- Le fournisseur d'embeddings reçoit jusqu'à 32 segments par fichier (256 au plus) au lieu d'un : le
  texte situé après les 12 000 premiers caractères d'un fichier lui parvient, redigé comme le début. À
  savoir avant de monter avec un Ollama distant ; `NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE=1` limite
  l'envoi au premier segment, `.nexusignore` retire un fichier de l'indexation.
- Le nombre de segments est borné par fichier, pas par projet : la durée et le volume envoyé croissent
  avec la taille du dépôt.
- Changer `NEXUS_SEMANTIC_MAX_SEGMENTS_PER_FILE` change aussi le profil et entraîne la même reconstruction.

Retour arrière : un binaire antérieur tient l'index `content-v14` pour incompatible et le reconstruit
à l'indexation suivante. SQLite et l'index lexical ne sont pas touchés.
