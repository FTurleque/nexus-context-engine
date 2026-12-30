# Design

**Profil :** complet (tests, workflow et règles de couverture ; aucun code de production).

## Contexte

- [Existant vérifié] `GoldenSearchCorpusTest` indexe onze fichiers générés, exécute douze requêtes et compare quatre moyennes à des seuils écrits dans le test (`:62-100`). Aucun fichier concurrent n'est hors Java et Markdown.
- [Existant vérifié] L'indexation universelle a fait passer des fichiers de configuration courts devant la page ou la classe attendue (`docs/developer/search-ranking.md`, « Écarts et limites »).
- [Existant vérifié] `RepositoryReferenceCorpusTest` indexe l'arbre de travail, écrit `report.tsv`, `queries.tsv` et `baseline.tsv` sous `core/target/search-quality/`, puis compare à la référence versionnée, sans tolérance, à six décimales. Il efface d'abord ses anciens rapports et écrit les nouveaux avant de comparer.
- [Existant vérifié] `RepositoryReferenceCorpus.repositoryRoot()` lit la racine dans une propriété système ; les requêtes viennent des ressources du module.
- [Existant vérifié] `scale-benchmark.yml` mesure déjà la base d'une PR sur le même runner, dans un arbre de travail Git temporaire.
- [Existant vérifié] La règle d'écart de couverture : plancher à la partie entière de la plus basse mesure Linux ou Windows, moins 2 points ; au plus 3 points sous la mesure ; jamais abaissé sans décision ; table remesurée en entier au commit cité (`docs/developer/adapter-coverage-gates.md`, « Règle d'écart »). `scripts/release/coverage_floors.py` la contrôle.

## Objectifs / Hors objectifs

**Objectifs :**
- Faire échouer le build quand un fichier de configuration évince la réponse attendue.
- Faire ressortir une régression nouvelle du corpus de référence, sans relire deux rapports à la main.
- Garder la couverture des paquets d'indexation et de recherche vectorielle.

**Hors objectifs :**
- Améliorer le classement.
- Rendre le nouveau job obligatoire sur `main`.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences | Destination durable |
|---|---|---|---|---|---|
| Composants C4 | organigramme à sous-graphes | Quel contrôle garde quoi, et où tourne-t-il ? | Recherche et classement, Distribution et CI | les quatre exigences du change | `docs/developer/search-ranking.md`, section `search-quality-reference-corpus` |
| Séquence UML | `sequenceDiagram` | Comment la tête est-elle comparée à son point de départ ? | Distribution et CI | `search-quality-reference-corpus › La tête est comparée à son point de départ sur le même contenu`, `› Une valeur inférieure à la référence versionnée échoue` | `docs/developer/search-ranking.md`, même section |
| Domaine | UML | Non applicable : aucun type de production ; les types modifiés sont des classes de test. | | | |
| États | UML | Non applicable : aucun cycle de vie persistant. | | | |
| Persistance | entité-relation | Non applicable : aucune table ni migration ; les index de mesure sont temporaires. | | | |
| Packages | organigramme | Non applicable : aucune dépendance de `core/src/main` ne change. | | | |
| Activité | organigramme | Comment fixe-t-on un seuil ou un plancher sans l'abaisser ? | Recherche et classement, Distribution et CI | `search-quality-reference-corpus › Le build par défaut mesure la recherche avec des fichiers de configuration et du français`, `coverage-gates › Les paquets critiques du core ont un plancher par paquet` | `docs/developer/search-ranking.md` et `docs/developer/adapter-coverage-gates.md` |
| Cas d'utilisation | organigramme | Non applicable : aucune commande, route ni outil MCP. | | | |
| Déploiement | C4 | Non applicable : aucun livrable ni processus ne change. | | | |
| Contexte externe | C4 | Non applicable : la mesure n'a ni réseau ni fournisseur d'embeddings. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph build["Build par défaut"]
        golden["GoldenSearchCorpusTest"]
        requetes["search-golden-queries.tsv"]
        jacoco["règles JaCoCo de core/pom.xml"]
        planchers["coverage_floors.py"]
    end
    subgraph demande["PR de recherche ou lancement manuel"]
        workflow["search-quality.yml (cible)"]
        depart["arbre du point de départ (cible)"]
        mesure["RepositoryReferenceCorpusTest"]
        rapport["RepositoryReferenceReport"]
        cible["repository-reference-baseline.tsv"]
    end
    subgraph moteur["Moteur mesuré"]
        recherche["SearchService"]
        classement["DeterministicContextRanker"]
    end
    requetes --> golden
    golden --> recherche
    jacoco --> planchers
    workflow -.-> depart
    workflow -.-> mesure
    depart -.->|fichiers et requêtes| mesure
    mesure --> recherche
    mesure --> rapport
    cible --> rapport
    recherche --> classement
```

Trait plein : lien existant ; pointillé : lien ajouté.

## Modèle de domaine et invariants

- Une valeur du corpus de référence est un quadruplet famille, rang K, métrique, valeur à six décimales. Le format ne change pas.
- Une comparaison entre départ et tête n'a de sens que si les fichiers indexés et les requêtes sont les mêmes. Seul le code du moteur diffère.
- [Décision] Le corpus du build a trois familles : `anglais` (les douze requêtes actuelles), `francais` et `configuration`. Une troisième colonne du fichier de requêtes porte la famille, comme dans le corpus de référence.

## Traitements et interactions

### Comparaison du départ et de la tête

```mermaid
sequenceDiagram
    actor Dev as Contributeur
    participant W as search-quality.yml
    participant D as Arbre du point de départ
    participant TD as Mesure, code du départ
    participant TH as Mesure, code de la tête
    participant R as RepositoryReferenceReport
    Dev->>W: PR de recherche, ou lancement manuel
    W->>W: base commune avec main, vérifiée comme commit
    W->>D: git worktree add --detach
    W->>TD: mvnw test dans l'arbre du départ
    TD->>D: indexe les fichiers, exécute les requêtes
    TD-->>W: baseline.tsv du départ, écart à la référence toléré
    alt baseline.tsv du départ absent
        W-->>Dev: échec : mesure du départ manquante
    else départ mesuré
        W->>TH: mvnw test dans la tête, point de départ = D
        TH->>D: indexe les mêmes fichiers, mêmes requêtes
        TH->>R: valeurs de tête, de départ et de référence
        R-->>TH: écarts à la référence, affichés
        alt une valeur de tête sous celle du départ
            R-->>TH: famille, métrique, deux valeurs
            TH-->>W: échec
            W-->>Dev: check rouge, rapports en artefact
        else toutes égales ou supérieures
            TH-->>W: succès
            W-->>Dev: check vert, rapports en artefact
        end
    end
```

- [Décision] Le point de départ est la base commune de la tête et de `main`. Sur `main` même, c'est le premier parent. Un lancement manuel peut donner un autre commit.
- [Décision] Chaque côté utilise son propre test, compilé avec son propre code. Écarté : copier le test de la tête sur la base, comme le benchmark d'échelle ; il ne compilerait plus dès qu'un constructeur change.
- [Décision] Une seule propriété, `nexus.search.quality.start`, donne à la tête le chemin de l'arbre du départ. Elle fixe les fichiers indexés, les requêtes lues et les valeurs de départ. La tête écrit toujours ses rapports dans son propre `core/target/search-quality/`.
- [Décision] Le job quitte `measurement-tools.yml` pour son propre workflow : un filtre de chemins ajouté là-bas lancerait aussi le rejeu MINOS et les baselines.
- [Décision] Chemins surveillés en PR : `search/**`, `ranking/**`, `index/**`, `scan/**`, `persistence/sqlite/**`, `security/**` (la redaction change le texte indexé), `paths/**` et `config/**` (bornes des candidats et des arêtes) de `core/src/main/java/com/nexus/`, `db/migration/**`, la mesure et ses ressources, le workflow.

### Fixer un seuil ou un plancher (organigramme, adaptation UML)

```mermaid
flowchart TD
    A{"seuil de recherche ou plancher de couverture ?"}
    A -- recherche --> B["écrire fichiers et requêtes avant de mesurer"]
    B --> C["mesurer deux fois : valeurs identiques"]
    C --> D{"moyenne de l'ensemble sous un seuil actuel ?"}
    D -- oui --> E["garder le seuil, arrêter, consigner la décision à prendre"]
    D -- non --> F["seuil = mesure tronquée à deux décimales, jamais sous l'actuel"]
    A -- couverture --> G["mesures Linux et Windows au même commit"]
    G --> H["plancher = partie entière de la plus basse, moins 2 points"]
    F --> I{"une régression simulée échoue ?"}
    H --> I
    I -- non --> J["corriger le contrôle"]
    J --> I
    I -- oui --> K["versionner la valeur et documenter la mesure"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML.

## États et transitions

Non applicable : aucun état persistant.

## Contrats d'interface

- `search-golden-queries.tsv` : requête, chemins pertinents, famille. Une famille inconnue ou vide fait échouer le chargement.
- Workflow `search-quality.yml` : `pull_request` filtré et `workflow_dispatch` avec une entrée facultative `base`. Artefacts : les rapports des deux côtés.
- Aucun contrat public de NEXUS ne change.

## Persistance et intégrité

Non applicable : chaque mesure écrit dans un `NEXUS_HOME` temporaire.

## Transactions, concurrence et idempotence

- Les deux mesures se suivent dans le même job : elles ne se partagent ni index ni répertoire de sortie.
- Le groupe de concurrence annule le run précédent de la même PR seulement.
- À code et contenu égaux, deux mesures donnent les mêmes valeurs : le classement est déterministe.

## Sécurité et isolation

- `permissions: contents: read`, `persist-credentials: false`, actions épinglées par SHA, aucun secret, runner versionné `ubuntu-24.04`.
- [Décision] L'entrée `base` passe par une variable d'environnement et `git rev-parse --verify --end-of-options "$BASE^{commit}"` ; elle n'est jamais interpolée dans un script.
- Les fichiers de configuration du corpus ne portent aucun secret, même factice : le masquage n'est pas l'objet de ce test.

## Erreurs et reprise

- Le test du départ échoue tant que des familles sont sous la référence. Le job tolère cet échec seulement si `baseline.tsv` existe, ce qui prouve que la mesure a abouti.
- Départ non mesuré : échec explicite, sans verdict sur la tête.
- Baisse voulue d'une famille : le job reste rouge et la PR justifie le choix. Il n'est pas obligatoire, il ne bloque donc pas la fusion à lui seul.

## Observabilité

Le journal liste, par famille, la valeur de départ, la valeur de tête et la référence. `queries.tsv` donne le rang de chaque réponse attendue.

## Performance et mesure

- Build par défaut : quelques fichiers et requêtes de plus dans un test existant. La durée de `GoldenSearchCorpusTest` est relevée avant et après.
- Job de comparaison : deux constructions et deux indexations du dépôt. Durée relevée sur le poste : 5 min 36 s ; délai maximal de 20 min, trois fois cette durée arrondies. À relire au premier run sur `ubuntu-24.04`.
- [Décision] Les seuils du corpus du build se posent à la mesure tronquée à deux décimales, sans autre marge : la mesure est déterministe, donc sans bruit.

## Compatibilité, migration et retour arrière

- Aucune migration ni réindexation chez l'utilisateur.
- Le code de départ antérieur à ce change se mesure sans adaptation : il indexe déjà l'arbre où il tourne.
- Retour arrière : annuler le commit du workflow ou celui des règles ; ils sont indépendants.

## Décisions

| Sujet | Choix | Options écartées |
|---|---|---|
| Garde du corpus de référence (AUD-TST-02) | Mesurer le départ et la tête dans le même job | Valeur constatée par famille, versionnée et datée : tout commit de documentation la déplace, elle se périmerait en quelques jours et redeviendrait un rouge permanent |
| Contenu comparé | Fichiers et requêtes du départ pour les deux côtés | Chacun son arbre : une page ajoutée par la PR ferait baisser une valeur sans régression du moteur |
| Référence versionnée | Conservée, affichée comme cible dans ce job, bloquante dans une mesure seule | L'abaisser : la décision du 26/12/2026 l'a exclu ; la supprimer : la cible serait perdue |
| Tolérance entre départ et tête | Aucune, à six décimales | Une tolérance : aucune mesure ne la justifie, le classement est déterministe |
| Seuils du corpus du build | Ensemble et par famille (rappel et MRR) | Ensemble seul : les douze requêtes en anglais masqueraient une famille en échec |
| Paquets avec plancher | Les cinq de l'action d'audit | Tous les paquets du cœur : beaucoup de petits paquets où une ligne pèse plus de 3 points |

## Risques / Compromis

- [Les fichiers concurrents font passer une moyenne sous un seuil actuel] → c'est peut-être la régression que l'audit décrit. Le seuil ne baisse pas et le fichier concurrent n'est pas retiré en silence. Le groupe s'arrête, la mesure est consignée, et le choix (corriger le classement d'abord, ou accepter l'écart) remonte au propriétaire.
- [Des fixtures écrites pour réussir] → elles sont écrites et relues avant la première mesure ; la PR montre cette mesure.
- [Une PR change `.nexusignore` ou ajoute une requête] → le job utilise ceux du départ et ne mesure pas cet effet. La page le dit ; la mesure seule reste disponible.
- [Un paquet change de nom dans `audit-1227-s5-frontieres-et-contrats-types`] → `coverage_floors.py` échoue sur une règle qui ne vise rien : la règle suit le paquet dans la même PR.
- [Une petite part de branches rend un plancher sensible] → la règle d'écart en place le prévoit : une unité du compteur ou 3 points, la plus grande des deux.

## Stratégie de vérification

- Corpus du build : inverser l'ordre des résultats, ou favoriser les fichiers de configuration, doit faire échouer le test ; la modification n'est pas gardée.
- Comparaison : tests unitaires de `RepositoryReferenceReport` (égalité, baisse de 0,000001, hausse, famille absente), puis un run réel avec un classement dégradé sur une branche d'essai.
- Couverture : `coverage_floors.py` avec les rapports des deux plateformes, et un plancher relevé localement au-dessus de la mesure pour voir la règle échouer.

## Traçabilité

| Exigence | Scénario | Conception | Tâche | Test ou preuve |
|---|---|---|---|---|
| `search-quality-reference-corpus › Le build par défaut mesure la recherche avec des fichiers de configuration et du français` | Configuration courte devant la classe attendue | Fixer un seuil ou un plancher | 1.4 | régression simulée, test non écrit |
| idem | Requête qui vise une configuration ; Requête en français | Modèle de domaine | 1.1, 1.2 | `GoldenSearchCorpusTest`, cas non écrits |
| idem | Famille vidée | Contrats d'interface | 1.1 | test non écrit |
| `search-quality-reference-corpus › La tête est comparée à son point de départ sur le même contenu` | Valeurs égales ; Baisse d'une seule valeur | Comparaison du départ et de la tête | 2.1, 2.4 | test unitaire non écrit et run réel |
| idem | Contenu ajouté par la PR ; Mesure du départ absente | idem | 2.2, 2.3, 2.4 | run réel |
| `search-quality-reference-corpus › Une valeur inférieure à la référence versionnée échoue` | trois scénarios d'origine | Contexte | 2.1 | tests existants du rapport |
| idem | Écart accepté avec un point de départ | Erreurs et reprise | 2.1 | test non écrit |
| `coverage-gates › Les paquets critiques du core ont un plancher par paquet` | Plancher publié ; Mesure courante sur les deux plateformes | Fixer un seuil ou un plancher | 3.1, 3.2, 3.3 | `coverage_floors.py` |
| idem | Régression concentrée sur un paquet critique ; Tests d'un paquet d'indexation retirés | idem | 3.2 | règle relevée localement |

## Questions ouvertes

Aucune question bloquante. Un plancher pour `com.nexus.search` et `com.nexus.exposure` reste au choix du propriétaire.

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- Les seuils actuels restent attachés aux douze requêtes d'origine, mesurées avec les nouveaux fichiers ; les nouvelles familles ont leur propre seuil. Aucun seuil ne baisse.
- Vérifications d'après fusion : run de `search-quality.yml`, planchers de couverture sur les jobs Linux et Windows de NEXUS CI.
