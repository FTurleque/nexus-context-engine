# Proposition

## Why

L'audit du 27/12/2026 relève treize écarts entre la documentation courante et le code. Les plus gênants faussent une décision : la vue d'exécution inverse l'ordre de publication des index, et deux exigences sur les cycles de packages se contredisent. Plusieurs écarts ont une cause commune : un fait est recopié sans contrôle.

| Constat | Vérification au HEAD (`f9262740`) | Traitement |
|---|---|---|
| AUD-DOC-02 | Confirmé sur les huit points | Corriger arc42, `docs/architecture/quality/scenarios.md` et `docs/architecture/risks/register.md` ; contrat sur l'ordre de publication et le token loopback |
| AUD-DOC-03 | [Écart] À moitié réglé : la feuille de route, réécrite après l'audit, cite `structure-multi-langage` et les capacités livrées. L'indexation universelle est aussi citée dans `docs/architecture/arc42/05-vue-blocs.md` et `09-decisions.md` | Compléter seulement `docs/architecture/overview.md`, arc42/06 et arc42/12 |
| AUD-DOC-05 | Confirmé | Retirer l'exigence de baseline de cycles ; corriger trois affirmations de `docs/developer/architecture-implementation.md` |
| AUD-DOC-06 | Confirmé | Réécrire `docs/developer/index-provenance.md` en français d'après le code |
| AUD-DOC-07 | Confirmé pour les onze citations | Citer `Classe#méthode` ou le nom de l'étape ; adapter la règle de documentation |
| AUD-DOC-08 | Confirmé : 25 fichiers suivis dans les deux dossiers | Déplacer sous `docs/project/audits/archive/`, confirmé par le mainteneur le 27/12/2026 |
| AUD-DOC-09 | Confirmé. Le mainteneur a accepté SEC-0068 et DATA-0088 le 28/12/2026 | Passer les statuts, aligner l'index et `docs/developer/immutable-release-publishing.md` |
| AUD-DOC-10 | Confirmé : un seul lien de fichier cassé sur 2 228 | Corriger le lien de BE-0096 ; contrôler les liens de `docs/`, `README.md` et `SECURITY.md` |
| AUD-DOC-12 | Confirmé : 24 pages sur 44 et 13 variables sur 39 | Compléter l'index ; créer la page de référence des variables ; deux contrats |
| AUD-DOC-13 | Confirmé : `queryRanges` n'existe plus, les deux autres méthodes sont dans `QueryWindowSelector` | Modifier l'exigence pour décrire le comportement |
| AUD-DOC-14 | Confirmé sur les sept points. Point 4 : les issues #50 et #53 sont fermées | Corriger ; lire les seuils JaCoCo, la version OSV et le profil sémantique dans leur source |
| AUD-DOC-18 | [Écart] Confirmé, avec 17 tests dans `NexusResourceTest` et non 16. `GET /api/v1/projects/{projectId}` n'a toujours pas de test à lui | Modifier l'exigence, ajouter ce test, mettre le tableau à jour |
| AUD-DOC-19 | Confirmé | Consigner les deux écarts dans ARCH-0085 et BE-0098, sans changer leur décision |

AUD-DOC-01 est traité dans `version-0-4-0`. AUD-DOC-04 est corrigé directement dans `structure-multi-langage`. Aucun des deux n'a de tâche ici.

## What Changes

- [Exigence] Les liens relatifs de la documentation vivante sont contrôlés à chaque build.
- [Exigence] Chaque page développeur figure dans l'index, et chaque variable `NEXUS_*` dans une page de référence comparée au code.
- [Exigence] Les seuils JaCoCo, la version OSV et le profil sémantique cités par la documentation sont comparés à leur source.
- [Exigence] La documentation d'architecture donne l'ordre réel de publication et l'exigence du token en loopback.
- [Exigence] L'exigence de baseline de cycles est retirée ; deux exigences de tests décrivent le comportement au lieu de classes ou méthodes disparues.
- [Décision] SEC-0068 et DATA-0088 passent au statut accepté, au 28/12/2026.
- [Écart] Les autres erreurs des pages courantes sont corrigées d'après le code.

## Type de changement

documentaire

## Périmètre et exclusions

**Dans le périmètre :**
- pages courantes de `docs/`, `README.md`, `.claude/rules/documentation.md` ;
- contrats de `scripts/release/` qui vérifient ces pages ;
- un test REST manquant (`GET /api/v1/projects/{projectId}`).

**Hors périmètre :**
- le code de production ;
- la prose des relevés datés et le sens des ADR acceptés ;
- AUD-DOC-01 et AUD-DOC-04, traités ailleurs.

**Ordre :** après tous les changes `audit-1227-s1-*` à `audit-1227-s6-*`, qui modifient ces mêmes pages, et après l'arrivée sur `main` du dossier `docs/project/audits/2026-12-27/`. L'extracteur `scripts/release/environment_variables.py` vient de `audit-1227-s6-distribution`. Chaque écart est donc revérifié au HEAD avant correction (groupe 1).

**Découpage :** environ 80 fichiers, dont 25 déplacés sans changement de texte, sauf leurs liens. Livrer une PR par groupe de tâches 2 à 8, dans l'ordre. Le groupe 1 précède la première PR ; les groupes 9 et 10 accompagnent la dernière. Chaque PR passe seule les contrats et reste sous une quarantaine de fichiers.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `core-package-boundaries` : exigence de baseline de cycles retirée.
- `test-suite-reliability` : découpage en fenêtres décrit par son comportement.
- `adapter-contract-tests` : classes de test REST admises.
- `openspec-documentation-contracts` : contrôle des liens étendu à la documentation vivante.
- `operational-documentation-contracts` : index développeur, page des variables, valeurs lues à la source, vues d'architecture.

## Impact

- Architecture : `docs/architecture/overview.md`, `docs/architecture/README.md`, onze sections d'arc42 au plus, `quality/scenarios.md`, `risks/register.md`, ADR SEC-0068, DATA-0088, BE-0096, ARCH-0085, BE-0098, ARCH-0092 (chemin d'audit) et leur index.
- Développeur : `README.md`, `adapter-coverage-gates.md`, `agent-skills.md`, `architecture-implementation.md`, `ci-and-supply-chain.md`, `context-building.md`, `current-limitations.md`, `git-context.md`, `immutable-release-publishing.md`, `index-provenance.md`, `large-scale-search.md`, `openspec.md`, `openspec-traceability.md`, `release-and-recovery.md`, `reproduce-and-debug.md`, `rest-api.md`, `search-ranking.md`, `secret-redaction.md`, `semantic-search.md`, sous `docs/developer/`.
- Utilisateur : nouvelle page `docs/user/environment-variables.md`, `docs/user/README.md`, `docs/user/windows-installation.md`, `README.md`.
- Pilotage : `docs/project/audits/`, `docs/project/README.md`, `openspec/config.yaml`.
- Contrats et tests : `scripts/release/openspec_doc_contracts.py`, `scripts/release/operational_doc_contracts.py`, `scripts/tests/`, `NexusResourceTest`.
- Aucun nouvel ADR, aucune migration, aucun contrat public modifié.
