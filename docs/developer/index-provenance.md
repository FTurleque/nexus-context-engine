# Provenance et fraîcheur des index (index provenance)

NEXUS garde plusieurs représentations d'un projet. Elles n'ont pas la même autorité et ne se réutilisent pas sous les mêmes conditions.

| Représentation | Autorité | Preuve de fraîcheur |
|---|---|---|
| index SQLite | canonique (canonical) | contenu scanné, revalidé avant `READY` |
| snapshots externes (JDT LS, SCIP, MINOS) | enrichissement (external code-intelligence snapshot) | langage de chaque fichier qui change |
| index Lucene lexical et sémantique | dérivé, jetable et reconstructible (derived, rebuildable) | manifeste de provenance |

## Index canonique

`CanonicalIndexFingerprint` calcule une empreinte SHA-256 (canonical fingerprint) sur les fichiers triés par chemin. Chaque fichier y apporte :

- son chemin relatif normalisé ;
- le hash de son contenu (content hash) ;
- son langage détecté ;
- sa catégorie.

Un index dérivé prouve ainsi qu'il correspond au même état canonique, sans se fier aux dates de fichiers.

`IndexRepository.generation(projectId)` reste le compteur monotone d'invalidation des caches. La garde sémantique s'en sert pour garder l'empreinte en cache et pour signaler un index incompatible une fois par génération. La preuve de compatibilité est l'empreinte.

## Snapshots externes de Code Intelligence (external snapshots)

Un snapshot d'intelligence de code (code intelligence) enrichit l'index, sans jamais primer sur lui. Quand un fichier change, `ProjectIndexingService#staleExternalProviders` choisit les fournisseurs à purger de SQLite (invalidate) :

- **Indexation incrémentale** : il relève les langages des fichiers ajoutés, modifiés ou supprimés. Un snapshot est invalidé s'il porte des faits (symbols, relations) dans l'un de ces langages.
- **Reconstruction complète** : tous les snapshots externes sont invalidés.
- **Aucun fichier ne change** : tous les snapshots restent disponibles.

Un fichier Python qui change laisse donc en place un snapshot qui ne porte que du Java. La règle vaut aussi pour un fournisseur absent de la configuration courante. Le rapport d'indexation nomme les fournisseurs purgés dans `INDEX_EXTERNAL_INVALIDATED`.

Après la purge :

- un importeur configuré relit son artefact externe ;
- un fournisseur Java profond demandé explicitement refait son analyse du code source ;
- un ancien snapshot JDT LS n'est pas gardé au motif que JDT LS manque ;
- un import MINOS explicite est à refaire avant de pouvoir influencer une recherche.

L'analyseur embarqué (`CodeSymbol.DEFAULT_SOURCE_PROVIDER`) fait partie de l'indexation canonique : ce cycle ne le purge jamais.

## Index sémantique Lucene

Chaque commit de l'index sémantique enregistre sa provenance :

- l'empreinte canonique ;
- l'identité du fournisseur d'embeddings (embedding provider) ;
- l'identité du modèle (embedding model) ;
- l'empreinte du modèle (model digest), quand le fournisseur la donne ([DATA-0100](../architecture/adr/DATA-0100-identifier-le-modele-d-embeddings-par-son-empreinte.md), proposée) ;
- les dimensions des vecteurs (vector dimensions) ;
- le profil de préparation du contenu (content preparation profile) ;
- la version du schéma sémantique.

`SemanticIndexingService#profileId` compose le profil de cinq valeurs : version de préparation, version de la politique de redaction, taille de la fenêtre envoyée au modèle, nombre maximal de segments par fichier et longueur de l'extrait. Le numéro courant est dans [semantic-search.md](semantic-search.md).

### Réutiliser (reuse)

Un index sémantique persistant sert seulement si toute sa provenance égale celle attendue. Une recherche la compare à l'état canonique publié. Une indexation la compare à l'état publié par la précédente, puis enregistre l'empreinte des fichiers qu'elle vient de lire : seuls les fichiers ajoutés ou modifiés repassent par le modèle.

Un manifeste absent est incompatible. Un index créé par une version ancienne se répare donc à l'indexation sémantique suivante.

### Reconstruire (rebuild)

NEXUS reconstruit tout l'index sémantique dès qu'un champ de provenance diffère :

- des fichiers ont changé pendant que la recherche sémantique était désactivée ;
- le fournisseur ou le modèle a changé, même à dimensions égales ;
- le modèle servi sous le même nom a une autre empreinte, ou l'index n'en porte pas alors que le fournisseur en donne une ;
- les dimensions des vecteurs ont changé ;
- le profil de préparation ou la politique de redaction a changé ;
- la version du schéma sémantique a changé.

### Garde à la recherche

Avant de calculer l'embedding de la requête, la stratégie sémantique compare la provenance du Lucene persistant à celle attendue, puis demande l'empreinte du modèle et la compare à celle de l'index. Un index périmé ne rend aucun candidat sémantique, et la requête n'est pas envoyée au modèle. Les stratégies lexicale et symbolique répondent toujours, y compris quand le fournisseur ne donne pas l'empreinte faute de répondre.

## Récupération (recovery)

SQLite reste la source de vérité ; snapshots externes et index Lucene se reconstruisent sans toucher à son contenu canonique. Une indexation en échec, avant ou après le commit Lucene, laisse le projet `FAILED`, ou `INDEXING` après un arrêt brutal : rien n'est servi, et la suivante reconstruit tout.

NEXUS préfère perdre un enrichissement pour un temps plutôt que servir une donnée dont la provenance n'est pas prouvée.
