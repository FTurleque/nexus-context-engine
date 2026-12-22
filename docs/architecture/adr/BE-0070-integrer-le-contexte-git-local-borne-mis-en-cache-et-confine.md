---
id: BE-0070
title: "Intégrer le contexte Git local, borné, mis en cache en mémoire et confiné au dépôt du projet"
domain: backend
rules: true
---

# Intégrer le contexte Git local, borné, mis en cache en mémoire et confiné au dépôt du projet

## Context

L'historique Git local apporte des signaux absents du code : fichiers récemment modifiés, commits qui expliquent un fichier, diff en cours, fichiers modifiés ensemble. Mal borné, il ferait de NEXUS un client Git, injecterait du bruit ou consommerait le budget.

Sa lecture coûte : jusqu'à 50 commits, leurs arbres, des status et des diffs, et un gros commit peut matérialiser un diff entier avant tout contrôle de budget. La PR #163 (6 dépôts × 24 commits) a mesuré l'effet d'un cache mémoire validé par fingerprint sur le p95 à chaud : de 14,375 à 3,910 ms sous Linux, de 55,686 à 19,528 ms sous Windows.

La recherche libre d'un dépôt dans les répertoires parents peut retenir celui d'un autre compte, cas que Git refuse (`safe.directory`). Le monorepo de l'utilisateur, enregistré par sous-projet, doit pourtant garder son contexte.

### Critères de décision

1. Aucune donnée d'un dépôt d'un autre compte, aucune écriture ni accès distant. Ce critère prime.
2. Travail et tokens bornés avant collecte.
3. Aucun contexte périmé servi par un cache.
4. Un projet sans dépôt Git fonctionne à l'identique.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([BE-0035](../../project/history/adr/BE-0035-integrer-le-contexte-git-local-comme-source-bornee-et-explicable.md), [BE-0046](../../project/history/adr/BE-0046-mettre-en-cache-le-contexte-git-dans-les-runtimes-longue-duree.md), [BE-0053](../../project/history/adr/BE-0053-borner-le-parcours-des-arbres-git-avant-collecte.md), [BE-0065](../../project/history/adr/BE-0065-dimensionner-les-caches-git-sur-le-scope-federe.md), [BE-0067](../../project/history/adr/BE-0067-plafonner-la-decouverte-du-depot-git-a-la-racine-du-projet.md)) :

- **Source** : tout l'historique dans SQLite et Lucene (volume, synchronisation avec les réécritures) ; tout l'historique récent dans le contexte (bruit, budget).
- **Parcours** : `DiffFormatter.scan`, qui matérialise le diff avant le premier débit du budget.
- **Réutilisation** : recalcul systématique ; cache disque partagé ; watcher à invalidation événementielle.
- **Capacité du cache** : 16 entrées fixes (aucun hit au-delà de 16 projets) ; valeur configurable, sans lien avec la politique de scope.
- **Découverte du dépôt** : plafond strict à la racine du projet (casse le monorepo) ; plafond configurable (remontée ouverte par défaut).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

NEXUS lit le dépôt Git local à la demande, par JGit et en lecture seule, borné aux chemins candidats, et garde le résultat dans un cache mémoire validé par fingerprint. Un dépôt parent n'est retenu que s'il appartient à l'utilisateur courant. Ce choix borne le travail et protège des dépôts d'autrui sans casser le monorepo.

**Deux responsabilités**

- `GitRecencyCandidateEnricher` ajoute `gitRecencyScore` aux candidats déjà trouvés.
- `GitContextSourceProvider` produit des fragments `GIT` pour les chemins les mieux classés : commits récents qui les touchent, historique court, diff local limité à ces chemins, fichiers souvent modifiés avec eux.

Aucun `fetch`, `pull`, `push`, `checkout` ni commit. L'historique n'est pas persisté dans SQLite.

**Bornes de collecte** (paramètres révisables après mesure)

| Élément | Borne |
|---|---|
| Commits récents analysés | 50 |
| Chemins cibles à historique détaillé | 5 |
| Commits par historique de fichier | 5 |
| Relations de co-changement | 8 |
| Diff local, par zone de patch | 6 000 caractères |

Les deux arbres d'un commit sont parcourus par un `TreeWalk` récursif avec `TreeFilter.ANY_DIFF`. Chaque entrée est débitée du budget avant sa collecte et les limites par commit et cumulées s'appliquent aussitôt, sans détection des renommages.

**Récence et budget**

- `gitRecencyScore`, entre 0 et 1, dépend de la position du fichier dans la fenêtre des commits récents. Il ajoute `gitRecencyScore × 0,05` au score, qui peut dépasser 1,0. Un candidat sans historique garde exactement son score.
- Le contexte Git est choisi après instructions et skills, avant le contexte de tâche : `gitBudget = min(budget restant, 500, max(64, budget total × 15 %))`. Il est désactivé sous 500 tokens de budget global. Ses fragments peuvent être tronqués.
- Hors dépôt valide : ni bonus, ni fragment, ni erreur ; un diagnostic peut apparaître avec `explain`.

**Découverte du dépôt**

- `GitRepositoryLocator` ouvre seul le dépôt, pour le contexte, le cache et la récence.
- La remontée part de la racine réelle du projet et s'arrête au premier répertoire qui contient `.git`, même invalide.
- Un `.git` à la racine du projet est retenu sans condition. Un dépôt parent ne l'est que si son entrée `.git`, et le répertoire qu'un gitlink désigne, appartiennent à l'utilisateur courant : nom de compte, ou propriétaire attribué à un fichier qu'il crée (sous Windows, un processus élevé attribue ses fichiers au groupe Administrateurs). Un propriétaire non déterminable vaut refus.
- Le contrôle précède toute lecture de la configuration du dépôt : un dépôt écarté n'est ni ouvert ni lu. Il produit deux messages stables, sans chemin ni nom de compte : `contexte Git ignoré : dépôt Git parent n'appartenant pas à l'utilisateur courant` dans `gitDiagnostics`, et `récence Git ignorée : dépôt Git parent n'appartenant pas à l'utilisateur courant` dans l'explication de la récence.

**Cache du contexte**

- `PersistentGitContextSourceProvider` encapsule `LocalGitContextSourceProvider`, source de vérité. Il n'existe que dans `NexusApplication.createLongLived(...)` (REST, MCP) ; `create(...)` garde le provider local.
- Un résultat n'est réutilisé que si le fingerprint calculé juste avant est inchangé : worktree réel, HEAD, status ciblé, SHA-256 des diffs staged et unstaged ciblés. Ce calcul débite le `ContextDiscoveryBudget`.
- La clé comprend racine du projet, requête, chemins cibles normalisés et mode `explain`. La capacité est `FederatedScopePolicy.MAX_PROJECTS` (100), avec éviction LRU. Un dépôt indisponible n'est jamais mis en cache.
- `gitContextCache` expose compteurs et capacité dans les métadonnées `explain` seulement.

**Cache de la récence**

- Par répertoire Git et HEAD, il garde les chemins modifiés des 50 derniers commits, dans la limite de 1 024 par commit et 4 096 au total. Un nouveau HEAD remplace l'entrée ; la capacité est `MAX_PROJECTS`.
- Au-delà, un marqueur « trop large » est gardé et le parcours filtré par les candidats donne le même résultat.

Périmètre : `com.nexus.context.source.git`. Hors périmètre : provider Git distant, suivi exhaustif des renommages, dépôt nu. Les caches n'ont ni fichier, ni schéma SQLite, ni protocole inter-processus, ni watcher, ni thread, ni capacité configurable.

## Do's and Don'ts

### Do

- Séparer le signal de recherche de la construction du contexte.
- Lire le seul dépôt local, par JGit, ouvert par `GitRepositoryLocator`.
- Respecter les bornes de collecte et débiter chaque entrée de `TreeWalk` avant de la collecter.
- Limiter la récence à `gitRecencyScore × 0,05` et le contexte Git à `gitBudget`.
- Vérifier le propriétaire d'un dépôt parent avant d'en lire la configuration.
- Valider le fingerprint, en débitant le budget de découverte, avant chaque hit.
- Dimensionner les caches sur `FederatedScopePolicy.MAX_PROJECTS`.

### Don't

- Ne pas appeler de commande JGit distante ou mutante.
- Ne pas inclure de diff hors des chemins cibles ni produire de contexte Git sous 500 tokens.
- Ne pas modifier le score d'un candidat sans historique Git.
- Ne pas utiliser `DiffFormatter.scan` avant le premier débit, ni détecter les renommages.
- Ne pas appeler `FileRepositoryBuilder.findGitDir`, ni chercher au-delà du premier `.git`, ni retenir un dépôt parent d'un autre compte.
- Ne pas mettre en cache un dépôt indisponible ni un historique hors bornes.
- Ne pas activer le cache hors du runtime longue durée, ni lui ajouter fichier, schéma, protocole, watcher, thread ou capacité configurable.

## Consequences

### Positive

- Ranking et contexte exploitent les changements récents, locaux et liés, sans copie dans SQLite.
- Une requête répétée, même fédérée sur 100 projets inchangés, est servie par le cache.
- Rien d'un dépôt d'autrui n'entre dans le contexte, et le monorepo fonctionne sans configuration.

### Negative

- Chaque hit paie le fingerprint, la clé dépend de la requête et le cache est propre au processus.
- La récence peut favoriser un fichier actif sans rapport ; les co-changements ne sont que des corrélations.
- Un dépôt parent partagé entre comptes ne fournit pas de contexte.

### Risks

- Un contexte périmé ou deux worktrees confondus : fingerprint avant chaque hit et racine du projet dans la clé.
- Le budget de découverte est contourné : débit par entrée et pendant le fingerprint.
- La mémoire des caches croît : capacités fixes et entrées déjà bornées.
- Un système de fichiers ou un compte de service sans propriétaire lisible : dépôt parent écarté avec diagnostic ; enregistrer le projet à la racine de son dépôt.

### Réversibilité

Le contexte Git et ses caches se retirent sans migration, car rien n'est persisté. Réexaminer la décision si la lecture ou le fingerprint coûte plus que le recalcul, si la mémoire des caches pose problème, si un index persistant ou un partage entre processus apporte un gain, si les renommages doivent être suivis, si la récence dégrade le corpus de référence, si un provider distant, un dépôt nu ou un dépôt partagé devient un besoin, si JGit offre un équivalent de `safe.directory` ou si les résultats dépendent d'autres entrées que la clé.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `BE-0070-integrer-le-contexte-git-local-borne-mis-en-cache-et-confine.rules.ts` : `git-context-reads-local-repository-only`, `git-trees-walked-before-collect`, `git-cache-only-in-long-lived-runtime`, `git-cache-in-memory-sixteen-entries` (vérifie `DEFAULT_CAPACITY = FederatedScopePolicy.MAX_PROJECTS`, malgré son identifiant).
- Tests de `core/src/test/java/com/nexus/context/source/git/` : `LocalGitContextSourceProviderTest`, `GitRecencyCandidateEnricherTest`, `PersistentGitContextSourceProviderTest`, `PersistentGitContextSourceProviderBudgetTest`, `GitRepositoryLocatorTest`, lancés par `mvnw clean install`.
- Workflow `git-context-cache-qualification.yml` (Linux et Windows) ; `scripts/self-smoke.ps1`, étape 12 : budget et seuil de 500 tokens.

### Manual Enforcement

- La revue vérifie que tout usage de JGit dans ce package passe par `GitRepositoryLocator` et que les capacités suivent `MAX_PROJECTS`.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-11-07-sprint-06-federation-et-runtimes-longue-duree/` (D5, D6), `openspec/changes/archive/2026-11-07-sprint-08-facade-configuration-durcissements/` (D7) ; spécification `openspec/specs/git-recency-diagnostics/`.
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md), [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : issue #53, PR #163 ; [contexte Git](../../developer/git-context.md) ; [`safe.directory`](https://git-scm.com/docs/git-config#Documentation/git-config.txt-safedirectory) ; décisions liées [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md), [BE-0081](BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md).
- Remplace : [BE-0035](../../project/history/adr/BE-0035-integrer-le-contexte-git-local-comme-source-bornee-et-explicable.md), [BE-0046](../../project/history/adr/BE-0046-mettre-en-cache-le-contexte-git-dans-les-runtimes-longue-duree.md), [BE-0053](../../project/history/adr/BE-0053-borner-le-parcours-des-arbres-git-avant-collecte.md), [BE-0065](../../project/history/adr/BE-0065-dimensionner-les-caches-git-sur-le-scope-federe.md), [BE-0067](../../project/history/adr/BE-0067-plafonner-la-decouverte-du-depot-git-a-la-racine-du-projet.md) · Remplacé par : —
