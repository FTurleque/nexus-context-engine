# Proposition

## Why

Trois défauts de prise en main et d'hygiène, sans rapport avec le code du moteur, gênent l'usage de NEXUS au quotidien, y compris par son mainteneur.

1. La documentation utilisateur renvoie à un démarrage rapide qui n'existe pas. Un nouvel utilisateur n'a nulle part la suite « enregistrer un projet, l'indexer, chercher, brancher un assistant ».
2. NEXUS n'est pas utilisé sur son propre dépôt en dehors du self-smoke : le 25/12/2026, le serveur MCP NEXUS installé sur le poste du mainteneur rendait une liste de projets vide.
3. Quand le dépôt NEXUS est indexé, plus des deux tiers de ses fichiers Markdown sont des archives et des relevés datés. Ils concurrencent la documentation courante dans les résultats, alors que la qualification sémantique les exclut déjà de son corpus pour cette raison.

Faits relus au HEAD `9701c2c8` de `main` (25/12/2026).

## What Changes

- [Existant vérifié] `docs/user/README.md:3` : « Le démarrage rapide et les commandes de base sont dans le README du dépôt ». Le `README.md` n'a pas de section de démarrage rapide : ses titres de niveau 2 sont « Pourquoi NEXUS ? », « État courant », « Capacités », « Invariants de hardening », « Build », « CLI », « Distribution », « CI et supply-chain », « Publication Docker », « Configuration importante », « Documentation », « Licence » ; la section « CLI » liste les commandes sans exemple d'enchaînement (`README.md:176-200`).
- [Existant vérifié] Les exemples d'enchaînement existent, mais dans la documentation développeur (`docs/developer/cli.md`, section « Projet et indexation »).
- [Existant vérifié] `docs/user/` ne contient que l'installation Windows, le modèle de l'assistant de déploiement et l'installation Docker.
- [Existant vérifié] Sur 559 fichiers Markdown suivis, 389 sont sous `openspec/changes/archive/`, `docs/project/history/`, `docs/project/audits/` ou `docs/architecture/adr/` (relevé `git ls-files` du 25/12/2026) ; les trois premiers répertoires ne contiennent que des documents figés.
- [Existant vérifié] `.nexusignore` n'exclut que le contenu généré, les métadonnées d'IDE, `CLAUDE.md` et les secrets ; il n'exclut aucun de ces répertoires.
- [Existant vérifié] La qualification sémantique réelle exclut déjà de son corpus `openspec/changes/`, `docs/project/audits/` et `docs/project/history/` (`docs/architecture/adr/BE-0091-borner-le-corpus-full-de-la-qualification-semantique-reelle.md:24`), et `docs/developer/semantic-search.md:239` attribue à ces répertoires l'essentiel de la croissance du texte indexé.
- [Existant vérifié] `scripts/self-smoke.ps1` enregistre et indexe le dépôt, puis vérifie que le contexte réutilise `AGENTS.md` (`:103`, `:166-168`).
- [Proposition] Ajouter au `README.md` une section « Démarrage rapide » : installer ou construire, `project add`, `index`, `search`, `context`, puis brancher un assistant par MCP ; et une page `docs/user/quickstart.md` plus détaillée, vers laquelle `docs/user/README.md` renvoie.
- [Proposition] Exclure du propre index de NEXUS, par `.nexusignore`, `openspec/changes/archive/`, `docs/project/history/` et `docs/project/audits/`. Les ADR courants (`docs/architecture/adr/`) restent indexés : ce sont des décisions en vigueur.
- [Proposition] Documenter l'usage de NEXUS sur son propre dépôt (enregistrement, indexation, configuration MCP du poste de développement) dans `docs/developer/claude-code.md`.
- [Décision] Le suivi des campagnes FURY passe de `docs/sprints/` à `docs/project/sprints/` (mainteneur, 25/12/2026), avec la règle de rangement, les index et la table de correspondance.
- [Décision] Aucune exigence nouvelle : ce change modifie de la documentation et la configuration d'indexation du dépôt NEXUS lui-même, pas le comportement du moteur.

## Type de changement

documentaire (documentation utilisateur et développeur, fichier d'exclusion du dépôt) : profil court, `skip_specs: true`.

## Périmètre et exclusions

**Dans le périmètre :**
- Parties « Distribution et CI » (contrats documentaires) et documentation de « Composition et CLI ».
- Fichiers : `README.md`, `docs/user/README.md`, `docs/user/quickstart.md` (nouveau), `docs/developer/claude-code.md`, `.nexusignore`, `docs/project/sprints/`, `docs/README.md`, `docs/project/README.md`, `.claude/rules/documentation.md`.
- Surfaces : aucune modifiée ; la documentation décrit la CLI et MCP tels qu'ils sont au HEAD.

**Hors périmètre :**
- Une catégorie « archive » ou une pondération par chemin dans le moteur : ce serait un comportement nouveau, à spécifier dans un change fonctionnel si le besoin se confirme chez d'autres utilisateurs.
- La réorganisation ou la suppression des archives : elles restent dans le dépôt, hors de l'index.
- Les commandes ajoutées par `fraicheur-et-cycle-de-vie-des-projets` : le démarrage rapide sera complété quand elles existeront.
- Le rythme du travail fonctionnel du projet (4 commits `feat` sur les 30 jours précédant le 25/12/2026, contre 43 `docs`, 32 `fix` et 27 `chore`) : c'est un constat de pilotage, pas un objet de spécification.

## Capabilities

### New Capabilities

Aucune (`skip_specs: true`).

### Modified Capabilities

Aucune.

## Impact

- Documentation : les fichiers du périmètre ; contrats documentaires qui citent des faits du `README.md` (`scripts/release/test-operational-doc-contracts.sh`, `scripts/release/maven_doc_contracts.py`).
- Index du dépôt NEXUS : moins de fichiers indexés ; le corpus de référence de `corpus-de-reference-qualite-recherche` ne doit citer aucun chemin exclu, et sa référence versionnée est recalculée dans ce change si elle existe déjà.
- `scripts/self-smoke.ps1` : ses étapes indexent le dépôt ; à réexécuter, aucune modification attendue.
- Effet coûteux à inverser : aucun. Retirer trois lignes de `.nexusignore` et réindexer rétablit l'état antérieur.

## Questions ouvertes

- [Décision] Exclure aussi `openspec/changes/` hors archive (changements actifs)  ? Option recommandée retenue à la préparation, réversible : non, ils décrivent le travail en cours et sont utiles au contexte.
- [Décision] Le démarrage rapide doit-il recommander un canal d'installation (ZIP, installateur Windows, Docker)  ? Option recommandée retenue à la préparation, réversible : présenter les trois en une ligne chacun et renvoyer aux pages existantes de `docs/user/`.
