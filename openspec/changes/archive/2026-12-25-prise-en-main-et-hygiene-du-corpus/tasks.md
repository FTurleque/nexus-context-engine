# Tasks

## 1. Démarrage rapide

- [x] 1.1 Écrire `docs/user/quickstart.md` (contenu listé dans `design.md`, « Composants et responsabilités ») et corriger `docs/user/README.md` pour qu'il y renvoie. Vérifier : `bash .claude/scripts/contracts.sh` (liens relatifs et ancres).
- [x] 1.2 Ajouter la section « Démarrage rapide » au `README.md`, avant « Invariants de hardening », en cinq étapes. Vérifier : `bash .claude/scripts/contracts.sh` ; les contrats qui citent des faits du `README.md` passent (`bash scripts/release/test-operational-doc-contracts.sh`).
- [x] 1.3 Exécuter chaque commande citée dans les deux pages sur un projet d'exemple, sous Windows avec la distribution construite au HEAD, et sous Linux dans un conteneur local qui monte le même JAR. Vérifier : sorties consignées dans `design.md` (commande, code de sortie, première ligne du résultat) ; toute commande qui échoue est corrigée dans la page, pas contournée.

## 2. Archives hors de l'index du dépôt

- [x] 2.1 Ajouter à `.nexusignore` les lignes `openspec/changes/archive/`, `docs/project/history/` et `docs/project/audits/`, sous un commentaire en anglais comme le reste du fichier. Vérifier : `git diff .nexusignore` ne montre que ces ajouts.
- [x] 2.2 Indexer le dépôt avant et après et relever `inspect`. Vérifier : nombre de fichiers consigné avant et après dans `design.md` (Performance et mesure) ; assertion positive : une recherche d'un terme propre à `docs/developer/search-ranking.md` trouve toujours ce fichier ; assertion négative : une recherche d'un terme propre à un fichier de `docs/project/history/` ne rend plus ce fichier.
- [x] 2.3 Si le corpus de `corpus-de-reference-qualite-recherche` existe, vérifier qu'aucune requête ne cite un chemin exclu et recalculer la référence versionnée. Vérifier : `./mvnw -B -ntp -pl core test -Dtest=RepositoryReferenceCorpusTest -Dnexus.search.quality=true -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` vert, ou tâche notée sans objet avec la raison.

## 3. Documentation durable

- [x] 3.1 Ajouter à `docs/developer/claude-code.md` la section « Utiliser NEXUS sur ce dépôt » (enregistrement, indexation, configuration MCP du poste, réindexation), sans chemin local. Vérifier : `bash .claude/scripts/contracts.sh` ; `git grep -n -i "workspace-dev\|C:\\\\Users" -- docs README.md` ne renvoie rien dans les fichiers modifiés.
- [x] 3.2 Mettre à jour `docs/developer/indexing-pipeline.md` si elle décrit le contenu de `.nexusignore` du dépôt. Vérifier : `git grep -n "nexusignore" docs/developer` relu ; `bash .claude/scripts/contracts.sh`. Relu : la page décrit le mécanisme, pas le contenu du fichier du dépôt ; aucune modification.
- [x] 3.3 Déplacer le suivi des campagnes de `docs/sprints/` vers `docs/project/sprints/` par `git mv` (décision du mainteneur du 25/12/2026) et mettre à jour `.claude/rules/documentation.md`, les index `docs/README.md` et `docs/project/README.md` (table de correspondance comprise) et les liens. Vérifier : `git grep -n "docs/sprints"` ne renvoie que des relevés datés, des archives et la table de correspondance ; `bash .claude/scripts/contracts.sh` ; `pwsh -NoProfile -File .claude/hooks/tests/Test-Hooks.ps1`.

## 4. Validation complète

- [x] 4.1 `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows). Vérifier : `BUILD SUCCESS`, décomptes de tests consignés ici, sautés compris. Résultat sur `f02238e2` : `BUILD SUCCESS`, 1 843 tests, 27 sautés, 0 échec.
- [x] 4.2 `scripts/self-smoke.ps1`. Vérifier : sortie sans erreur sur le même HEAD, étape 9 comprise (`AGENTS.md` toujours retenu sous budget serré). Résultat sur `f02238e2` : `SELF-SMOKE SUCCESS`.

## Workflow follow-up

- Archiver le changement après la revue du projet, sur demande explicite.
- Compléter le démarrage rapide quand `fraicheur-et-cycle-de-vie-des-projets` est livré.
