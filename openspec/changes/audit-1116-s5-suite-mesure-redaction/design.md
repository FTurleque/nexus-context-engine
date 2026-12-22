# Design

**Profil :** court (mesure et documentation).

## Contexte

Voir `proposal.md`. Les deux commits comparés ne diffèrent, en production, que par la redaction unique (`git show --stat 0234472f`).

## Protocole de mesure

- [Proposition] Corpus : les sources texte suivies à `b74e284a`, exportées par `git archive` dans `target/`, identiques pour les deux versions.
- [Proposition] Un JAR par commit, construit depuis un worktree détaché sous `.claude/worktrees/`. Un `NEXUS_HOME` neuf et isolé par exécution, sous `target/`.
- [Proposition] Une paire de chauffe, puis dix paires alternées (AB, BA…), index sémantique désactivé. Aucun autre build pendant la mesure.
- [Proposition] Valeur retenue : la durée du rapport d'indexation. Relevé : médiane, étendue et différence de chaque paire.
- [Décision] Le gain est démontré si la médiane des différences est positive et si au moins neuf paires sur dix vont dans le même sens. Sinon, le relevé écrit « non démontré ».

## Décisions

- [Décision] Pas d'ADR : aucune décision durable.

## Risques / Compromis

- [Risque] Sans index sémantique, une seule passe évitée sur deux est mesurée : le relevé le précise.

## Traçabilité

| Constat | Tâche | Preuve |
|---|---|---|
| `AUD-PRF-03` | 1.1 à 2.1 | relevé daté |
