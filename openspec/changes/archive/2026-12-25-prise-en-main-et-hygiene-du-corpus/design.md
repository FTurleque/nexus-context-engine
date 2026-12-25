# Design

**Profil :** court (changement documentaire, sans comportement nouveau).

## Contexte

- [Existant vérifié] `README.md` porte l'état courant, les capacités, de longs invariants de durcissement et la liste des commandes ; il ne guide pas un premier usage (titres de niveau 2 relevés dans `proposal.md`).
- [Existant vérifié] `docs/developer/cli.md` contient les exemples `project add`, `index`, `index --rebuild` (section « Projet et indexation ») ; `docs/developer/mcp.md` décrit le serveur MCP et son runner (section « Build et qualification »).
- [Existant vérifié] `adapters/assistant-clients` génère les configurations des assistants (`adapters/assistant-clients/README.md`) ; le démarrage rapide y renvoie au lieu de recopier un fichier de configuration.
- [Existant vérifié] Les règles d'ignore de type `.gitignore` s'appliquent à `.nexusignore` (BE-0083) ; une exclusion de répertoire s'écrit `chemin/`.
- [Existant vérifié] Les contrats documentaires vérifient des faits chiffrés et des chemins du `README.md` et de `docs/` (`bash .claude/scripts/contracts.sh`, `openspec/specs/operational-documentation-contracts/spec.md`).

## Objectifs / Hors objectifs

**Objectifs :**
- Qu'un nouvel utilisateur obtienne un premier résultat de recherche et un premier contexte en suivant une seule page.
- Que le lien de `docs/user/README.md` vers le démarrage rapide soit vrai.
- Que l'index du dépôt NEXUS ne contienne plus ses archives.
- Que l'usage de NEXUS sur son propre dépôt soit décrit.

**Hors objectifs :**
- Réduire ou réécrire la section « Invariants de hardening » du `README.md`.
- Modifier le moteur.

## Composants et responsabilités

- [Décision] `README.md` : nouvelle section « Démarrage rapide » placée avant « Invariants de hardening », limitée à cinq étapes et à des commandes existantes au HEAD ; elle renvoie à `docs/user/quickstart.md`.
- [Décision] `docs/user/quickstart.md` : prérequis (Java 21 ou distribution autonome), obtention de NEXUS par l'un des trois canaux, enregistrement et indexation d'un projet, première recherche, premier contexte avec et sans `--explain`, branchement d'un assistant par MCP (renvoi à `adapters/assistant-clients`), réindexation après modification, et où trouver `NEXUS_HOME`.
- [Décision] `.nexusignore` : trois lignes ajoutées, sous un commentaire qui en donne la raison.
- [Décision] `docs/developer/claude-code.md` : section « Utiliser NEXUS sur ce dépôt ».
- [Décision] `docs/project/sprints/` reçoit le contenu de `docs/sprints/` par `git mv` ; seuls les liens et les index changent. La phrase du manifeste `audit-1116-s5-s7-s8.json` qui cite `docs/sprints/` reste : c'est une décision datée.

Vues : non applicable au profil court (règles `design` de `openspec/config.yaml`).

## Modèle de domaine et invariants

Non applicable : aucun modèle n'est modifié.

## Traitements et interactions

Non applicable : aucun traitement n'est modifié ; les commandes citées sont celles de `docs/developer/cli.md`.

## États et transitions

Non applicable : aucun cycle de vie n'est modifié.

## Contrats d'interface

Non applicable : la documentation décrit les contrats existants, sans en ajouter.

## Persistance et intégrité

Non applicable : aucune donnée persistée par le moteur ne change de forme.

## Transactions, concurrence et idempotence

Non applicable.

## Sécurité et isolation

- [Décision] Les exemples n'emploient ni chemin local réel ni jeton ; ils utilisent des chemins d'exemple neutres (`AGENTS.md`, Interdits : « Écrire un secret ou un chemin local dans un fichier suivi »).
- [Décision] Le démarrage rapide rappelle que le contenu servi vient du dépôt indexé et se traite comme non fiable (SEC-0094), en une phrase avec renvoi à `SECURITY.md`.

## Erreurs et reprise

Non applicable.

## Observabilité

Non applicable.

## Performance et mesure

Aucun seuil propre à ce change. Relevés du 25/12/2026 sous Windows.

### Index du dépôt (`inspect`)

| Arbre indexé | Fichiers | Symboles | Relations |
|---|---:|---:|---:|
| point de départ (`d0e34e75`) | 1 242 | 5 420 | 6 927 |
| `.nexusignore` seul modifié | 886 | 5 393 | 6 870 |
| avec la documentation ajoutée | 887 | 5 393 | 6 870 |

La réindexation après `.nexusignore` annonce 356 fichiers supprimés et 0 modifié.

- Assertion positive : `search nexus "recherche symbole bornée Levenshtein normalisé seuil fuzzy trigram"` rend `docs/developer/search-ranking.md` au rang 1 après l'exclusion.
- Assertion négative : `search nexus "préflight GHCR docker manifest inspect relevé 0.2.0"` rend `docs/project/history/provenance-ghcr-0.2.0-2026-11-11.md` et `docs/project/history/preflight-ghcr-0.2.0-2026-11-10.md` aux rangs 1 et 2 avant l'exclusion ; après, aucun chemin exclu parmi 100 résultats demandés.

### Corpus de référence (`RepositoryReferenceCorpusTest`)

Aucune requête du corpus ne cite un chemin exclu ni `docs/sprints/`. Le relevé du point de départ est égal à la référence versionnée.

| Famille | Mesure | Départ | `.nexusignore` seul | Avec la documentation |
|---|---|---:|---:|---:|
| `identifiant-exact` | nDCG@3 / nDCG@10 | 0,963093 / 0,963093 | 0,963093 / 0,963093 | 0,963093 / 0,963093 |
| `langage-naturel-anglais` | nDCG@3 / nDCG@10 | 0,246928 / 0,285951 | 0,293856 / 0,328538 | 0,293856 / 0,328538 |
| `langage-naturel-francais` | nDCG@3 / nDCG@10 | 0,355170 / 0,397384 | 0,431707 / 0,512184 | 0,431707 / 0,513223 |
| `fichier-hors-java-et-markdown` | nDCG@3 / nDCG@10 | 0,063093 / 0,063093 | 0,063093 / 0,063093 | 0,063093 / 0,063093 |
| `contenu-au-dela-de-la-fenetre` | nDCG@3 / nDCG@10 | 0,029608 / 0,176963 | 0,242456 / 0,318471 | 0,242456 / 0,318471 |
| `ensemble` | nDCG@3 / nDCG@10 | 0,331578 / 0,377297 | 0,398841 / 0,437076 | 0,398841 / 0,437284 |

- Effet de `.nexusignore` : aucune des 48 valeurs de la référence ne baisse. Les archives occupaient des rangs devant la documentation courante ; `docs/developer/immutable-release-publishing.md` passe par exemple du rang 11 au rang 1 pour sa requête anglaise. Deux chemins reculent d'un rang au-delà de K = 10, sans effet sur la mesure (`ContextDiscoveryLimits.java`, 13 à 14 ; `ProjectIndexingService.java`, 15 à 16).
- Effet des documents ajoutés ou corrigés : un seul rang change, `docs/developer/scale-regression-benchmark.md`, de 6 à 5 pour sa requête française.
- Ce document ne recopie pas le texte des requêtes : un change en cours est indexé, et y citer une requête le classe devant les fichiers jugés pertinents.
- La référence versionnée est relevée aux valeurs mesurées, sans changement de requête ni de jugement.

## Compatibilité, migration et retour arrière

Aucune migration. L'exclusion ne concerne que le dépôt NEXUS ; les projets des utilisateurs ne sont pas touchés.

## Décisions

- [Décision] Exclusion par `.nexusignore` plutôt que par une fonction du moteur : le mécanisme existe, il est déclaratif et réversible. Cherché : exclusions intégrées de `ProjectIgnoreMatcher` (réservées au contenu généré ou sensible, `openspec/specs/project-indexing-exclusions/spec.md`) ; elles ne conviennent pas à un choix propre à un dépôt.
- [Décision] ADR courants gardés dans l'index.
- [Décision] Aucun ADR : changement documentaire.

## Risques / Compromis

- [Risque] Une recherche sur l'historique d'une décision ne trouve plus l'archive → l'archive reste lisible dans le dépôt et par Git ; l'exclusion se lève en retirant une ligne.
- [Risque] Un contrat documentaire échoue sur un fait déplacé du `README.md` → `bash .claude/scripts/contracts.sh` à chaque étape.
- [Risque] Le démarrage rapide diverge des commandes réelles → chaque commande citée est exécutée à la tâche 1.3.

## Stratégie de vérification

- `bash .claude/scripts/contracts.sh` ; liens relatifs vérifiés par le même contrat.
- Exécution réelle, sur un projet d'exemple, de chaque commande du démarrage rapide.
- `scripts/self-smoke.ps1` après la modification de `.nexusignore`.

### Commandes du démarrage rapide exécutées

Relevé du 25/12/2026 sur un projet d'exemple de trois fichiers (une classe Java, une page Markdown, un `AGENTS.md`), JAR construits au commit `d0e34e75` (code de production inchangé depuis), `NEXUS_HOME` temporaire. Trois environnements : ZIP de distribution sous Windows ; le même ZIP dans `eclipse-temurin:21-jre-noble` ; image `ghcr.io/fturleque/nexus-context-engine:0.3.1` où les JAR construits remplacent ceux de l'image. Code de sortie 0 partout.

| Commande | Première ligne utile du résultat |
|---|---|
| `nexus --version` (dont `.\bin\nexus.cmd` et `sh ./bin/nexus`) | `NEXUS Context Engine 0.3.1` |
| `nexus project add <chemin> mon-app` | `<uuid> mon-app NOT_INDEXED [repository]` |
| `nexus index mon-app` | `Projet mon-app : 3 scannés, 3 modifiés, …, 3 fichiers / 2 symboles / 3 relations, … (reconstruction complète)` |
| `nexus inspect mon-app` | `<uuid> mon-app READY [repository]` |
| `nexus project list` | `<uuid> mon-app READY [repository]` |
| `nexus search mon-app "total de la facture" --limit 5` | `Recherche 'total de la facture' : 3 résultat(s), …` |
| la même avec `--explain` | même ligne, puis les raisons (`correspondance exacte de symbole: 1.000 -> +0.300`) |
| `nexus context mon-app "corriger l'arrondi du total de la facture" --budget 2000` | `Contexte '…' : 3 item(s), 120/2000 tokens estimés, …` (118 sous Linux) |
| la même avec `--explain` | même ligne, puis la raison de chaque élément |
| `nexus index mon-app`, sans modification | `Projet mon-app : 3 scannés, 0 modifiés, …` |
| `nexus index mon-app --rebuild` | `Projet mon-app : 3 scannés, 3 modifiés, … (reconstruction complète)` |
| `nexus-assistant-clients.cmd claude-cli native … command` (Windows) | `claude mcp add --scope user nexus -- <java.exe> --enable-native-access=ALL-UNNAMED -jar <nexus-mcp.jar>` |
| `java -jar /opt/nexus/lib/nexus-assistant-clients.jar claude-cli docker nexus command` (image) | `claude mcp add --scope user nexus -- docker exec -i nexus java … -jar /opt/nexus/lib/nexus-mcp.jar` |

Les profils `copilot-cli`, `copilot-jetbrains`, `codex-desktop` et `generic` rendent aussi 0. Limites : le dossier d'installation Windows est reconstitué (lanceur extrait de `scripts/release/build-windows-distribution.ps1`, JDK du poste à la place du runtime embarqué) ; dans l'image, les commandes sont lancées par `docker run` et non par `docker exec` ; la commande `claude mcp add` affichée n'est pas exécutée, car elle modifierait la configuration du poste.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| Aucune (`skip_specs: true`) : lien vrai de `docs/user/README.md` | — | Composants et responsabilités | 1.1, 1.2 | `bash .claude/scripts/contracts.sh` |
| Aucune : commandes du démarrage rapide exécutables | — | Stratégie de vérification | 1.3 | « Commandes du démarrage rapide exécutées » |
| Aucune : archives hors de l'index du dépôt | — | Composants et responsabilités | 2.1, 2.2, 2.3 | « Performance et mesure » ; self-smoke : tâche 4.2 |
| Aucune : usage sur le dépôt documenté | — | Composants et responsabilités | 3.1 | commandes de la section exécutées ; `bash .claude/scripts/contracts.sh` |
| Aucune : suivi des campagnes sous `docs/project/sprints/` | — | Composants et responsabilités | 3.3 | `git grep -n "docs/sprints"` ; `Test-Hooks.ps1` |
