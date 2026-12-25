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

Nombre de fichiers indexés du dépôt NEXUS avant et après l'exclusion, relevé par `inspect` (tâche 2.2) ; aucun seuil.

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

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| Aucune (`skip_specs: true`) : lien vrai de `docs/user/README.md` | — | Composants et responsabilités | 1.1, 1.2 | preuve manquante |
| Aucune : commandes du démarrage rapide exécutables | — | Stratégie de vérification | 1.3 | preuve manquante |
| Aucune : archives hors de l'index du dépôt | — | Composants et responsabilités | 2.1, 2.2 | preuve manquante |
| Aucune : usage sur le dépôt documenté | — | Composants et responsabilités | 3.1 | preuve manquante |
