# Design

**Profil :** complet (changement fonctionnel).

## Contexte

- [Existant vérifié] `ContextFragmentFactory.fileFragments` sert le fichier entier sous le seuil `max(120, min(800, tokenBudget / 4))` (`core/src/main/java/com/nexus/context/ContextFragmentFactory.java:242`), sinon appelle `queryRanges` (`:256`).
- [Existant vérifié] `queryRanges` (`:273-290`) parcourt les lignes dans l'ordre, ouvre une fenêtre de ±5 lignes (`QUERY_WINDOW_LINES`, `:47`) par ligne qui contient un terme, et s'arrête à quatre fenêtres (`MAX_QUERY_WINDOWS`, `:48`). Sans correspondance, il rend les 40 premières lignes (`FALLBACK_HEAD_LINES`, `:49`, `:288`).
- [Existant vérifié] `queryTerms` (`:293-300`) découpe la requête par `QUERY_TERM_SEPARATOR` (`:50`), met en minuscules et garde les termes d'au moins 2 caractères.
- [Existant vérifié] `mergeRanges` (`:303`) fusionne les fenêtres qui se chevauchent ou se touchent.
- [Existant vérifié] Chaque fragment reprend les raisons du candidat classé (`:253`, `:268`) ; rien n'indique combien de lignes ont été écartées.
- [Existant vérifié] `ContextFragmentFactoryFileWindowsTest` couvre les scénarios de la spec avec un estimateur d'un token par caractère (`docs/developer/context-building.md`, section `## OpenSpec context-file-fragments`).

## Objectifs / Hors objectifs

**Objectifs :**
- Servir les lignes les plus pertinentes d'un gros fichier (`context-file-fragments › Au plus quatre lignes correspondantes ouvrent une fenêtre`).
- Neutraliser les mots vides (`context-file-fragments › Un mot vide de la requête n'est pas un terme retenu`).
- Rendre le choix explicable (`context-file-fragments › Le choix des fenêtres est expliqué`).

**Hors objectifs :**
- Pondérer un terme par sa rareté dans le projet : cela demanderait une lecture de l'index pendant la matérialisation.
- Changer la largeur ou le nombre des fenêtres.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Où vit la liste de mots vides et qui la lit ? | Contexte, Recherche et classement | `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu` | `docs/developer/context-building.md#openspec-context-file-fragments` |
| Séquence nominale et erreurs | UML | Comment une demande de contexte arrive-t-elle au choix des fenêtres ? | Adaptateurs, Composition et CLI, Contexte | `context-file-fragments › Au plus quatre lignes correspondantes ouvrent une fenêtre`, `› Le choix des fenêtres est expliqué` | `docs/developer/context-building.md#openspec-context-file-fragments` |
| Domaine | UML | Non applicable : aucun record ni port public ne change ; `ContextFragment` garde ses composantes (`ContextFragmentFactory.java:245-253`). | | | |
| États | UML | Non applicable : la matérialisation d'un fragment n'a pas de cycle de vie persistant. | | | |
| Persistance | entité-relation | Non applicable : aucune table ni migration ; le calcul lit le fichier déjà matérialisé. | | | |
| Packages | organigramme | Non applicable : `context` dépend déjà de `search` (`docs/architecture/adr/ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md:45`) ; aucune arête nouvelle. | | | |
| Activité | organigramme | Quelles lignes d'un gros fichier ouvrent une fenêtre ? | Contexte | les cinq exigences modifiées ou ajoutées | `docs/developer/context-building.md#openspec-context-file-fragments` (remplace l'organigramme existant) |
| Cas d'utilisation | organigramme | Non applicable : aucun acteur, commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable : aucun processus, port ou conteneur ne change. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe n'intervient. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph contexte["Contexte (com.nexus.context)"]
        factory["ContextFragmentFactory"]
        windows["QueryWindowSelector (cible)"]
        merger["FragmentMerger"]
        selector["BudgetedContextSelector"]
    end
    subgraph recherche["Recherche et classement (com.nexus.search)"]
        stopwords["QueryStopWords (cible)"]
        folding["DiacriticFolding (cible)"]
    end
    factory -->|existant| merger
    merger -->|existant| selector
    factory -.->|cible| windows
    windows -.->|cible : termes retenus| stopwords
    windows -.->|cible : lignes et termes| folding
```

Trait plein : dépendance existante ; pointillé : appel ajouté. `QueryStopWords` et `DiacriticFolding` sont des classes finales sans état de `com.nexus.search` ; `QueryWindowSelector` porte le choix des fenêtres, une instance par matérialisation.

## Modèle de domaine et invariants

- [Décision] Note d'une ligne : nombre de termes retenus distincts contenus dans la ligne mise en minuscules et sans signes diacritiques. Les répétitions d'un même terme ne comptent pas.
- [Décision] Ordre de sélection : note décroissante, puis numéro de ligne croissant. Les lignes choisies sont ensuite triées par numéro de ligne avant fusion, pour que `mergeRanges` reste inchangé.
- [Décision] Ligne et termes passent par `com.nexus.search.DiacriticFolding`, la règle de l'index lexical : une page trouvée par `redaction` ouvre sa fenêtre sur `rédaction`. La dépendance de `context` vers `search` existe déjà ; aucune arête n'est ajoutée. Le fragment garde le texte d'origine.
- [Décision] Les mots vides sont écartés avant le pliage, sur la forme composée du terme ; deux formes du même mot, une fois pliées, comptent pour un seul terme.
- [Décision] Au plus 128 termes notent une ligne, comme pour la requête lexicale : les premiers distincts, dans l'ordre de la requête.
- Invariant conservé : au plus quatre fenêtres avant fusion ; sortie déterministe à contenu et requête identiques.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    actor Client as Assistant ou utilisateur
    participant Surface as CLI / REST / MCP
    participant App as NexusApplication
    participant Builder as DefaultContextBuilder
    participant Factory as ContextFragmentFactory
    participant Stop as QueryStopWords
    Client->>Surface: contexte(requête, budget, explain)
    Surface->>App: context(...)
    App->>Builder: build(ContextRequest)
    Builder->>Factory: fragments du fichier candidat
    alt fichier sous le seuil plein
        Factory-->>Builder: un fragment, fichier entier
    else fichier au-dessus du seuil
        Factory->>Stop: termes retenus(requête)
        Stop-->>Factory: termes sans mots vides
        alt au moins une ligne correspondante
            Factory-->>Builder: fenêtres des 4 lignes les mieux notées, raison si explain
        else aucune ligne correspondante
            Factory-->>Builder: lignes 1 à 40
        end
    end
    Builder-->>App: ContextBundle
    App-->>Surface: résultat
    Surface-->>Client: sortie projetée
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    A["fichier sans candidat symbole"] --> B{"estimation ≤ seuil plein ?"}
    B -- oui --> C["un fragment : fichier entier"]
    B -- non --> D["termes ≥ 2 caractères de la requête"]
    D --> E{"tous sont des mots vides ?"}
    E -- oui --> F["termes retenus : tous"]
    E -- non --> G["termes retenus : sans mots vides"]
    F --> P["pliage sans accents, 128 premiers termes distincts"]
    G --> P
    P --> H["noter chaque ligne pliée : nombre de termes contenus"]
    H --> I{"au moins une ligne notée ≥ 1 ?"}
    I -- non --> J["un fragment : lignes 1 à min(40, n)"]
    I -- oui --> K["garder les 4 mieux notées, à égalité la plus haute"]
    K --> L["fenêtres n-5 à n+5, fusion, raison si explain"]
```

Adaptation : un organigramme tient lieu de diagramme d'activité UML. Cette vue remplace l'organigramme de `docs/developer/context-building.md` (section « Vues » de la capacité).

## États et transitions

Non applicable : aucun état persistant.

## Contrats d'interface

- [Décision] Aucun champ de sortie nouveau. La raison ajoutée avec `explain=true` entre dans la liste `reasons` déjà projetée par `PublicOutputProjection` ; elle est rédigée en français (`AGENTS.md`, « Messages destinés à l'utilisateur en français »).
- [Proposition] Libellé : `fenêtres : <retenues> ligne(s) retenue(s) sur <correspondantes>`.

## Persistance et intégrité

Non applicable : rien n'est persisté.

## Transactions, concurrence et idempotence

Non applicable : calcul pur sur le contenu déjà lu, sans état partagé.

## Sécurité et isolation

- [Existant vérifié] Le contenu est redigé avant la construction des fragments (`docs/developer/context-building.md:58`). La note est calculée sur le contenu servi ; l'ordre « redaction puis fenêtres » n'est pas modifié.
- [Décision] La raison ajoutée ne contient ni terme de la requête ni extrait de ligne : seulement deux nombres.

## Erreurs et reprise

Une requête de plus de 128 termes donne un diagnostic `CONTEXT_QUERY_TERM_LIMIT` dans `taskMaterializationDiagnostics`, une fois par matérialisation et seulement si un fichier a demandé des fenêtres. Un délai écoulé pendant la notation écarte le fichier par `ContextMaterializationLimitExceededException`, comme pendant la lecture. Une requête sans terme retenu suit le repli existant (40 premières lignes).

## Observabilité

La raison `explain` et le diagnostic de borne sont les seuls signaux ajoutés.

## Performance et mesure

- [Décision] Le parcours ne s'arrête plus à la quatrième correspondance : toutes les lignes du fichier sont notées. Le fichier est déjà entièrement en mémoire et borné par `MAX_MATERIALIZED_SOURCE_LINES` (`ContextFragmentFactory.java:51`) et par le budget de matérialisation (`docs/developer/context-building.md:141`), dont le délai est contrôlé à chaque ligne. Le coût d'une ligne est borné par les 128 termes ; une ligne ASCII est pliée sans copie.
- [Décision] La sélection des quatre meilleures lignes se fait en un passage, sans trier toutes les lignes.
- Mesure : rapport du corpus de référence avant et après (`corpus-de-reference-qualite-recherche`), familles en langage naturel.

### Mesure du corpus de référence (25/12/2026, même poste)

`RepositoryReferenceCorpusTest` avec `-Dnexus.search.quality=true`, avant sur `6361f5ed`, après sur l'arbre de travail du change (code, tests et documentation durable).

| Famille | Relevé | precision@3 | rappel@3 | mrr@3 | ndcg@3 | precision@10 | rappel@10 | mrr@10 | ndcg@10 |
|---|---|---|---|---|---|---|---|---|---|
| langage-naturel-anglais | avant | 0,233333 | 0,175000 | 0,550000 | 0,293856 | 0,130000 | 0,333333 | 0,587500 | 0,328538 |
| langage-naturel-anglais | après | 0,233333 | 0,175000 | 0,550000 | 0,293856 | 0,130000 | 0,333333 | 0,587500 | 0,328538 |
| langage-naturel-francais | avant | 0,366667 | 0,330238 | 0,616667 | 0,431707 | 0,210000 | 0,598810 | 0,666667 | 0,514662 |
| langage-naturel-francais | après | 0,366667 | 0,330238 | 0,633333 | 0,437851 | 0,210000 | 0,598810 | 0,683333 | 0,518699 |
| ensemble | avant | 0,240000 | 0,386048 | 0,483333 | 0,398841 | 0,112000 | 0,513095 | 0,510556 | 0,437516 |
| ensemble | après | 0,240000 | 0,386048 | 0,486667 | 0,400070 | 0,112000 | 0,513095 | 0,513889 | 0,438324 |

- Les trois autres familles sont identiques à six décimales. Aucune valeur ne baisse par rapport au point de départ.
- Le corpus mesure le classement des fichiers, que ce change ne modifie pas : les hausses viennent du contenu indexé du dépôt (deux requêtes déplacées d'un rang), pas du choix des fenêtres. Le corpus ne mesure donc pas la qualité des fenêtres ; elle est prouvée par les scénarios de la spec.
- Deux valeurs restent sous la référence versionnée, déjà au point de départ et inchangées : `contenu-au-dela-de-la-fenetre` mrr@10 0,298611 (référence 0,300397) et ndcg@10 0,318196 (référence 0,318471). Le test échoue donc avant et après. Ni la référence ni les jugements ne sont modifiés.

## Compatibilité, migration et retour arrière

Aucune donnée persistée. Retour arrière : rétablir l'arrêt à la quatrième correspondance et retirer l'appel à `QueryStopWords`.

## Décisions

- [Décision] Note par nombre de termes distincts, sans pondération par rareté. Alternative écartée : IDF lu dans Lucene, qui couplerait la matérialisation à l'index dérivé et à son verrou.
- [Décision] Liste de mots vides propre au cœur. Cherché : JDK 21 (aucune liste), `lucene-core` 10.6.1 (`pom.xml:45`) qui ne fournit que `StandardAnalyzer` sans liste française ; `lucene-analysis-common`, qui porte les listes par langue, n'est pas une dépendance (`core/pom.xml:32-37`). Une liste courte et relue vaut mieux qu'une dépendance ajoutée pour elle seule.
- [Décision] Liste fermée des mots vides (mainteneur, 25/12/2026). Français : `le`, `la`, `les`, `l`, `un`, `une`, `des`, `du`, `de`, `d`, `au`, `aux`, `et`, `ou`, `ni`, `mais`, `donc`, `que`, `qui`, `quoi`, `dont`, `ce`, `cet`, `cette`, `ces`, `se`, `sa`, `ses`, `leur`, `leurs`, `notre`, `nos`, `votre`, `vos`, `il`, `elle`, `ils`, `elles`, `nous`, `vous`, `je`, `tu`, `est`, `sont`, `être`, `ont`, `avoir`, `pour`, `par`, `avec`, `sans`, `sous`, `sur`, `dans`, `en`, `vers`, `chez`, `entre`, `comme`, `si`, `ne`, `pas`, `quand`, `comment`, `quel`, `quelle`, `quels`, `quelles`. Anglais : `the`, `a`, `an`, `of`, `to`, `at`, `are`, `was`, `were`, `be`, `been`, `being`, `have`, `had`, `that`, `these`, `those`, `it`, `its`, `their`, `our`, `your`, `which`, `what`, `how`, `who`, `does`, `did`. Comparaison en minuscules, avec et sans signes diacritiques. Aucun mot réservé de Java, Kotlin, TypeScript, JavaScript, Python ou SQL n'y figure (`for`, `if`, `in`, `is`, `as`, `with`, `from`, `by`, `on`, `and`, `or`, `not`, `where`, `this`, `do`) ; un test le vérifie et tout mot en conflit est retiré.
- [Décision] Application de la règle « tout mot en conflit est retiré » : `of`, `to`, `at` et `are` sont des mots réservés de SQL-92, SQL:2016 et SQL:2023 (annexe C de la documentation de PostgreSQL 16) ; ils ne figurent pas dans `QueryStopWords`.
- [Décision] Diacritiques : un mot de la liste est reconnu sous sa forme accentuée et sans accents (`être`, `etre`). Un autre mot accentué n'est pas ramené à un mot de la liste : `sûr` n'est pas écarté par `sur` ; il est ensuite comparé aux lignes sous sa forme `sur`, comme dans l'index lexical.
- [Décision] La raison du choix des fenêtres est portée par le fragment comme les raisons du candidat ; `BudgetedContextSelector` retire toutes les raisons quand `explain` est faux (`core/src/main/java/com/nexus/context/BudgetedContextSelector.java:140`), pour la CLI, REST et MCP, fédération comprise.
- [Décision] Aucun ADR : BE-0072 fixe le budget et la sélection, pas le choix des fenêtres ; le changement reste local à `ContextFragmentFactory`.

## Risques / Compromis

- [Risque] Un mot vide est aussi un identifiant recherché (`in`, `for`) → liste arrêtée par le mainteneur ; la règle « requête faite seulement de mots vides » garde ces termes quand ils sont seuls.
- [Risque] Une ligne longue qui contient beaucoup de termes l'emporte sur plusieurs lignes ciblées → compromis accepté : la fenêtre de ±5 lignes couvre le voisinage.
- [Risque] Les contextes changent pour des requêtes existantes → mesure avant et après sur le corpus de référence, et `scripts/self-smoke.ps1`.

## Stratégie de vérification

- Tests existants à garder verts : `ContextFragmentFactoryFileWindowsTest` (12 tests).
- Tests ajoutés : ligne mieux notée plus bas, terme répété, trois scénarios de mots vides, raison `explain` présente, absente sans `explain` et absente hors fenêtre, cinq cas de signes diacritiques, bornes de 128 et 129 termes, délai pendant la notation, test unitaire de `QueryStopWords`.
- Commande : `./mvnw -B -ntp -pl core test -Dtest=ContextFragmentFactoryFileWindowsTest,QueryStopWordsTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.
- Diagrammes : `scripts/openspec/check-mermaid.mjs` (procédure de `docs/developer/openspec.md`).

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `context-file-fragments › Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre` | Terme au milieu du fichier ; Termes près des bords ; Terme d'un seul caractère | Activité | 2.3 | `ContextFragmentFactoryFileWindowsTest` (existant, à garder vert) |
| `context-file-fragments › Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre` | Terme sans accent, ligne accentuée ; Terme accentué, ligne sans accent | Composants, Activité | 2.4 | `ContextFragmentFactoryFileWindowsTest#aTermWithoutDiacriticsOpensTheWindowOfAnAccentedLineServedAsWritten`, `#anAccentedTermOpensTheWindowOfALineWithoutDiacritics` |
| `context-file-fragments › Le travail de notation des lignes est borné` | Requête à la borne ; Requête au-delà de la borne ; Délai écoulé pendant la notation | Activité, Erreurs et reprise | 2.5 | `ContextFragmentFactoryFileWindowsTest#theHundredAndTwentyEighthTermIsScoredWithoutDiagnostic`, `#termsBeyondTheLimitAreIgnoredWithOneDiagnostic`, `#theMaterializationDeadlineStopsTheScoringOfLines` |
| `context-file-fragments › Au plus quatre lignes correspondantes ouvrent une fenêtre` | Cinq occurrences éloignées ; Occurrences proches comptées avant fusion | Activité | 2.3 | `ContextFragmentFactoryFileWindowsTest` (existant, à garder vert) |
| `context-file-fragments › Au plus quatre lignes correspondantes ouvrent une fenêtre` | Ligne mieux notée plus bas dans le fichier ; Même terme répété sur une ligne | Modèle de domaine, Activité | 2.1, 2.2 | `ContextFragmentFactoryFileWindowsTest#aBetterScoredLineFurtherDownReplacesTheLowestTiedLine`, `#repeatingATermDoesNotRaiseTheScoreOfALine` |
| `context-file-fragments › Un mot vide de la requête n'est pas un terme retenu` | Requête en français avec mots vides ; Requête faite seulement de mots vides ; Mot vide inclus dans un identifiant ; Terme accentué proche d'un mot vide | Composants, Activité | 1.2, 2.1, 2.2, 2.4 | `ContextFragmentFactoryFileWindowsTest#frenchStopWordsDoNotOpenAWindow`, `#aQueryMadeOnlyOfStopWordsKeepsItsTerms`, `#anIdentifierThatContainsAStopWordStillOpensItsWindow`, `#anAccentedTermIsNotDroppedAsTheStopWordItFoldsTo` ; `QueryStopWordsTest` |
| `context-file-fragments › Le choix des fenêtres est expliqué` | Lignes écartées ; Sans explication | Séquence, Contrats d'interface | 3.1, 3.2 | `ContextFragmentFactoryFileWindowsTest#explainedWindowsGiveTheMatchingAndRetainedLineCounts`, `#windowsAreNotExplainedWithoutExplain`, `#aFragmentThatIsNotAWindowCarriesNoWindowReason` |

## Lignes de matrice prêtes à copier

À ajouter à la section `## context-file-fragments` de `docs/developer/openspec-traceability.md` à l'archivage, en ajustant la date du dossier archivé et en remplaçant `VUE` par le lien de vue des lignes voisines. Les lignes existantes restent exactes : aucune n'est à remplacer.

```text
| Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre | Terme sans accent, ligne accentuée | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.4 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#aTermWithoutDiacriticsOpensTheWindowOfAnAccentedLineServedAsWritten | couvert |
| Au-delà du seuil, chaque ligne qui contient un terme ouvre une fenêtre de cinq lignes de part et d'autre | Terme accentué, ligne sans accent | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.4 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#anAccentedTermOpensTheWindowOfALineWithoutDiacritics | couvert |
| Un mot vide de la requête n'est pas un terme retenu | Terme accentué proche d'un mot vide | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.4 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#anAccentedTermIsNotDroppedAsTheStopWordItFoldsTo | couvert |
| Le travail de notation des lignes est borné | Requête à la borne | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.5 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#theHundredAndTwentyEighthTermIsScoredWithoutDiagnostic | couvert |
| Le travail de notation des lignes est borné | Requête au-delà de la borne | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.5 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#termsBeyondTheLimitAreIgnoredWithOneDiagnostic | couvert |
| Le travail de notation des lignes est borné | Délai écoulé pendant la notation | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.5 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#theMaterializationDeadlineStopsTheScoringOfLines | couvert |
| Au plus quatre lignes correspondantes ouvrent une fenêtre | Ligne mieux notée plus bas dans le fichier | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.1 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#aBetterScoredLineFurtherDownReplacesTheLowestTiedLine | couvert |
| Au plus quatre lignes correspondantes ouvrent une fenêtre | Même terme répété sur une ligne | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.1 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#repeatingATermDoesNotRaiseTheScoreOfALine | couvert |
| Un mot vide de la requête n'est pas un terme retenu | Requête en français avec mots vides | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.1 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#frenchStopWordsDoNotOpenAWindow<br>core/src/test/java/com/nexus/search/QueryStopWordsTest.java#stopWordsAreDroppedAndTheOrderOfTheOthersIsKept | couvert |
| Un mot vide de la requête n'est pas un terme retenu | Requête faite seulement de mots vides | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.1 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#aQueryMadeOnlyOfStopWordsKeepsItsTerms<br>core/src/test/java/com/nexus/search/QueryStopWordsTest.java#aQueryMadeOnlyOfStopWordsKeepsThemAll | couvert |
| Un mot vide de la requête n'est pas un terme retenu | Mot vide inclus dans un identifiant | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 2.1 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#anIdentifierThatContainsAStopWordStillOpensItsWindow<br>core/src/test/java/com/nexus/search/QueryStopWordsTest.java#anIdentifierThatContainsAStopWordIsKept | couvert |
| Le choix des fenêtres est expliqué | Lignes écartées | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 3.1 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#explainedWindowsGiveTheMatchingAndRetainedLineCounts | couvert |
| Le choix des fenêtres est expliqué | Sans explication | VUE | 2026-12-25-fenetres-de-contexte-par-pertinence › 3.1 | core/src/test/java/com/nexus/context/ContextFragmentFactoryFileWindowsTest.java#windowsAreNotExplainedWithoutExplain | couvert |
```
