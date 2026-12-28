# Design

**Profil :** court (changement documentaire, avec des contrats statiques).

## Contexte

- [Existant vérifié] `ProjectIndexingService` appelle `commitDerivedIndexes()` puis `publishCanonical()`. La vue d'exécution d'arc42 montre l'inverse.
- [Existant vérifié] `scripts/release/openspec_doc_contracts.py` a déjà `check_links`, mais ne l'applique qu'à la matrice, au guide, aux changes et aux sections OpenSpec. Il lit aussi les liens écrits dans du code.
- [Existant vérifié] Un relevé des liens de `docs/`, `README.md` et `SECURITY.md` hors code donne un fichier absent (BE-0096) et deux ancres de ligne (`#L17`, `#L29`) dans `docs/project/audits/archive/2026-09-14/rapport.md`.
- [Existant vérifié] `scripts/release/operational_doc_contracts.py` exige aujourd'hui `content-v14` dans sept fichiers. Il pousse donc à recopier la valeur.
- [Existant vérifié] `docs/developer/index-provenance.md` est une réponse attendue de la qualification sémantique (`RealSemanticBenchmarkCorpus`) et de deux requêtes du corpus de référence. La réduire à un renvoi ou la déplacer casserait ces mesures.
- [Existant vérifié] Le corpus sémantique `full` a un plafond de 2 900 000 caractères. Il restait 5 412 octets au commit `83a5a3a2`. Un fichier y compte pour 12 000 caractères au plus. La page des variables a donc besoin de la marge rendue par `audit-1227-s1-marge-corpus-et-java-livre`.
- [Existant vérifié] `docs/project/audits/`, `docs/project/history/` et `docs/developer/openspec-traceability.md` sont hors de ce corpus.
- [Existant vérifié] Les numéros QS d'arc42/10 (20 titres) et de `docs/architecture/quality/scenarios.md` (25 lignes) désignent des scénarios différents, pas seulement QS-12.

## Objectifs / Hors objectifs

**Objectifs :**
- Corriger chaque écart encore vrai au HEAD.
- Rendre automatique le contrôle des faits qui ont dérivé.

**Hors objectifs :**
- Réécrire des pages sans écart constaté.
- Contrôler par script toutes les citations de code.

## Composants et responsabilités

| Élément | Rôle après le change |
|---|---|
| `scripts/release/openspec_doc_contracts.py` | liens de `docs/**/*.md`, `README.md` et `SECURITY.md`, code ignoré |
| `scripts/release/operational_doc_contracts.py` | index développeur, variables, valeurs lues à la source, deux faits d'architecture |
| `scripts/release/environment_variables.py` | liste des variables lues par le code, partagée avec le contrat du Compose |
| `docs/user/environment-variables.md` | seule liste complète des variables ; le `README.md` y renvoie |
| `docs/architecture/quality/scenarios.md` | seule numérotation QS |

## Contrats d'interface

Page des variables, une ligne par variable :

| Colonne | Contenu |
|---|---|
| Variable | nom exact |
| Rôle | une phrase pour l'utilisateur |
| Défaut | valeur, ou « aucun » |
| Bornes | minimum et maximum, ou valeurs admises |
| Surfaces | CLI, REST, MCP, Docker |
| Source | `Classe#CONSTANTE` pour un défaut numérique, sinon la classe |

Le contrat évalue seulement un littéral numérique ou un produit de littéraux Java (`2L * 1024 * 1024 * 1024`). Une autre forme fait échouer le contrat avec le nom de la constante : il ne la saute pas.

## Sécurité et isolation

- La page des variables ne contient ni valeur de token, ni chemin local.
- Elle dit l'effet des réglages qui affaiblissent une protection : `NEXUS_REST_TRUST_LOCAL`, `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA`.

## Compatibilité, migration et retour arrière

- Les anciens chemins des deux audits entrent dans la table de `docs/project/README.md`.
- Retour arrière : annuler la PR du groupe concerné. Aucun format persistant ne change.

## Décisions

1. **[Décision] Statuts acceptés au 28/12/2026 pour SEC-0068 et DATA-0088**, sur décision du mainteneur. Seuls la ligne de statut, l'index et les pages qui les disent « proposées » changent. Aucun ADR nouveau.
2. **[Décision] Écarts d'ARCH-0085 et de BE-0098 consignés dans « Écarts constatés ».** Écarté : corriger le texte de la décision, ce qui réécrirait un ADR accepté. ARCH-0085 renvoie à `PublicOutputSchema` pour la liste courante.
3. **[Décision] Retirer l'exigence de baseline et garder le fichier vide.** Écarté : supprimer aussi le mécanisme de test ; il ne gêne rien et son test exige déjà zéro cycle.
4. **[Décision] Réécrire `index-provenance.md` en français, au même chemin.** Écarté : un simple renvoi, à cause des deux corpus de mesure.
5. **[Décision] Citer `Classe#méthode` dans les pages, sans script.** Écarté : vérifier chaque `chemin:ligne`, car environ 270 citations sont concernées et un numéro de ligne reste fragile. La règle de documentation préférera la méthode ; `chemin:ligne` reste admis pour un fichier sans nom stable à citer.
6. **[Décision] Une seule numérotation QS, celle de `scenarios.md`.** Les titres d'arc42/10 perdent leur numéro et citent le ou les QS correspondants. Écarté : renuméroter les deux pages.
7. **[Décision] Le numéro du profil sémantique reste dans trois pages.** `semantic-search.md` le définit ; `secret-redaction.md` et `release-and-recovery.md` en ont besoin pour décrire une mise à niveau. Les autres renvoient à la première. Écarté : le contrôler dans quinze fichiers.
8. **[Décision] La page des variables est dans `docs/user/`.** Son lecteur configure NEXUS. Écarté : `docs/developer/`.
9. **[Décision] Déplacer les deux audits clos.** La règle du dépôt demande une confirmation pour les relevés datés : le mainteneur l'a donnée le 27/12/2026. Seuls leurs liens relatifs changent.

## Risques / Compromis

- [Risque] Une page corrigée ici a déjà changé avec S1 à S6 → groupe 1, puis relecture au début de chaque PR.
- [Risque] La page des variables dépasse la marge du corpus → mesurer avant et après. Le plafond ne se relève pas pour ce change ; à défaut de marge, raccourcir la page.
- [Risque] La traduction de `index-provenance.md` fait baisser les requêtes en anglais qui l'attendent → mesurer le corpus de référence avant et après, et garder les termes techniques anglais utiles.
- [Risque] Le déplacement des audits casse un lien → le contrat de liens du groupe 2 passe avant le groupe 8.

## Stratégie de vérification

- Un cas négatif par contrat nouveau, dans `scripts/release/test-openspec-doc-contracts.sh` ou `scripts/tests/`.
- `RealSemanticBenchmarkCorpusTest` pour le plafond, `RepositoryReferenceCorpusTest` pour la qualité de recherche.
- Relecture au HEAD de chaque fait corrigé, avec la source citée dans la PR.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `core-package-boundaries › Les cycles de packages ne peuvent que décroître` (retirée) | Nouveau cycle, Cycle cassé sans mise à jour de la baseline | Décision 3 | 5.1 | `CoreArchitectureTest#cycleBaselineIsEmpty` |
| `test-suite-reliability › Le découpage d'un fichier en fenêtres de contexte est exécuté par la suite par défaut` | Couverture des trois méthodes | Contexte | 5.3 | preuve manquante : rapport JaCoCo à relire au HEAD |
| idem | Régression de la fusion | Contexte | 5.3 | `ContextFragmentFactoryFileWindowsTest#contiguousWindowsAreMergedIntoOneFragment` |
| `adapter-contract-tests › Un test par endpoint REST` | Endpoint en régression | Contexte | 5.4 | `NexusResourceTest#searchReturnsExplainedResultsWithPublicPaths` |
| idem | Nombre de tests | Contexte | 5.4 | preuve manquante : rapports Surefire à relire au HEAD |
| idem | Lecture d'un projet | Contexte | 5.4 | test non écrit |
| `openspec-documentation-contracts › Les liens relatifs de la documentation du dépôt sont contrôlés` | Lien d'ADR cassé | Composants | 2.1, 2.2 | test non écrit |
| idem | Ancre de titre inexistante | Composants | 2.2 | test non écrit |
| idem | Exemple de lien dans du code | Composants | 2.2 | test non écrit |
| idem | Ancre de ligne d'un relevé daté | Composants | 2.2 | test non écrit |
| `operational-documentation-contracts › L'index développeur liste chaque page développeur` | Index complet, Page oubliée | Composants | 7.1 | test non écrit |
| `operational-documentation-contracts › Une page de référence décrit chaque variable d'environnement lue par NEXUS` | Page conforme, Variable non documentée, Variable disparue, Valeur par défaut divergente | Contrats d'interface | 7.2, 7.3 | test non écrit |
| `operational-documentation-contracts › Les valeurs techniques recopiées sont comparées à leur source` | Seuil de couverture divergent, Version OSV divergente, Profil sémantique recopié | Décision 7 | 6.4, 6.5 | test non écrit |
| `operational-documentation-contracts › Les vues d'architecture suivent la publication des index et le token local` | Ordre inversé, Token présenté comme facultatif | Contexte | 4.1, 4.2, 4.6 | test non écrit |

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- ADR modifiés : lien de BE-0096, écarts datés d'ARCH-0085 et de BE-0098, chemin de l'audit dans ARCH-0092. Aucune section « Decision » ne change.
- Un relevé daté ne change que pour un lien cassé par le déplacement des audits.
