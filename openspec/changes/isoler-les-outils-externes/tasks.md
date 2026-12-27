# Tasks

Les groupes 2 à 5 ne commencent que si la tâche 1.3 ouvre la porte. Sinon, seul le groupe 6 est exécuté.

## 1. Porte : un cas réel, ou pas de code

- [ ] 1.1 Chercher un cas qui remplit les quatre conditions de `design.md` (« Modèle de domaine et invariants ») dans les issues, les journaux d'utilisation et la CI, pour JDT LS, SCIP et MINOS ; ouvrir une issue qui liste chaque piste et son résultat ; vérifier : l'issue nomme les trois outils
- [ ] 1.2 Reproduire le cas trouvé, à partir d'un dépôt ou d'un fichier identifié, et relever l'effet : tâche vivante après son délai, autre projet non servi ou mémoire épuisée ; vérifier : la procédure donne le même effet deux fois, sur le HEAD courant
- [ ] 1.3 Faire décider le mainteneur, par écrit et avec une date : ouvrir la porte, corriger autrement, ou clore ; joindre la réponse à la question 1 de `proposal.md` ; vérifier : la décision figure dans l'issue. Une absence de cas vaut décision de clore

## 2. Décision d'architecture (porte ouverte)

- [ ] 2.1 Mesurer le coût de démarrage d'un processus enfant pour l'outil en cause, sur Windows et Linux ; vérifier : relevé daté dans `docs/project/history/`
- [ ] 2.2 Rédiger l'ADR (prochain numéro libre) qui complète ARCH-0080 : outil isolé, protocole, bornes, sort des règles `scip-import-launches-no-process` et `minos-import-launches-no-process` ; le faire accepter par le mainteneur ; vérifier : `archgate check --base HEAD`
- [ ] 2.3 Compléter `design.md` avec les classes, le package et le nom des tests retenus ; vérifier : `openspec validate isoler-les-outils-externes --strict`

## 3. Isolation de l'outil en cause (porte ouverte)

- [ ] 3.1 Exécuter l'outil dans un processus enfant et l'arrêter réellement, avec ses propres enfants, au délai ; couvre `external-tool-isolation › Un outil externe bloqué est réellement arrêté` ; module `core`, package de l'outil et `core/src/main/java/com/nexus/index/service/` ; vérifier : test ciblé avec un processus qui ignore l'arrêt, puis une seconde indexation réussie
- [ ] 3.2 Traduire l'arrêt brutal et la mémoire épuisée en échec du seul projet concerné ; couvre `external-tool-isolation › La panne d'un outil externe ne touche pas NEXUS` ; mêmes fichiers ; vérifier : test ciblé avec un second projet `READY` interrogé pendant et après la panne
- [ ] 3.3 Appliquer les bornes de message et de snapshot existantes ; couvre `external-tool-isolation › La sortie d'un outil externe isolé est bornée` ; mêmes fichiers ; vérifier : test à la borne et à un octet de plus
- [ ] 3.4 Rejouer la procédure de 1.2 ; vérifier : l'effet relevé a disparu sur Windows et Linux

## 4. Documentation durable (porte ouverte)

- [ ] 4.1 Ajouter la section `## OpenSpec external-tool-isolation` à `docs/developer/code-intelligence.md`, avec les deux vues, et mettre à jour « Code Intelligence externe » dans `docs/architecture/overview.md`, `docs/architecture/risks/register.md` et `docs/developer/current-limitations.md` ; vérifier : `node scripts/openspec/check-mermaid.mjs`
- [ ] 4.2 Ajouter les six scénarios à `docs/developer/openspec-traceability.md` ; vérifier : `python scripts/release/openspec_doc_contracts.py`

## 5. Validation finale (porte ouverte)

- [ ] 5.1 `./mvnw clean install`
- [ ] 5.2 `scripts/self-smoke.ps1`
- [ ] 5.3 `bash .claude/scripts/contracts.sh`
- [ ] 5.4 `archgate check --base HEAD`

## 6. Clôture sans code (porte fermée)

- [ ] 6.1 Noter la date et les cas examinés dans `docs/architecture/risks/register.md`, et garder la ligne « Mieux isoler les outils externes » de `docs/project/governance/ROADMAP.md` avec sa condition ; vérifier : `bash .claude/scripts/contracts.sh`
- [ ] 6.2 Archiver avec `openspec archive isoler-les-outils-externes --skip-specs`, pour que la capacité non construite n'entre pas dans `openspec/specs/` ; vérifier : `openspec/specs/external-tool-isolation` n'existe pas
