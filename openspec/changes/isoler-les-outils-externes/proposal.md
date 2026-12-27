# Proposition

## Why

La feuille de route envisage de « mieux isoler les outils externes » pour qu'une panne reste sans effet, à la condition d'« un cas réel qui échoue ». Le propriétaire a demandé ce change le 27/12/2026, alors qu'aucun cas n'est connu. Trois sources du dépôt demandent de ne rien ajouter sans ce cas : `docs/architecture/overview.md` (« Code Intelligence externe »), `docs/architecture/risks/register.md` (« Provider externe non coopératif ») et `docs/architecture/quality/scenarios.md` (#51).

Ce change commence donc par une porte. Sans cas réel reproduit et accepté, il se termine sans code.

Faits relus au HEAD `f9262740` de `main` (27/12/2026).

## What Changes

- [Décision] Le premier groupe de tâches fixe ce qu'est un cas recevable, cherche à le reproduire, puis demande la décision du mainteneur. Aucun code de production n'est écrit avant.
- [Existant vérifié] `ExternalTaskRunner` garantit déjà : retour à l'appelant au délai, interruption de la tâche, huit tâches vivantes au plus, refus explicite à saturation, et blocage des relances tant qu'une tâche dépassée est vivante. Ce change ne respécifie rien de cela.
- [Existant vérifié] JDT LS tourne déjà dans son propre processus, avec 1 Gio de mémoire au plus, des messages bornés et une destruction forcée (`core/src/main/java/com/nexus/index/jdt/`).
- [Existant vérifié] SCIP et MINOS sont lus par du code NEXUS, dans la JVM, avec des bornes de taille et de nombre. Aucun outil tiers ne s'y exécute.
- [Existant vérifié] Ce qui n'est pas couvert dans la JVM : une tâche qui ignore l'interruption vit jusqu'à l'arrêt de NEXUS, et une mémoire épuisée touche tout le processus.
- [Exigence] Si un cas est accepté : l'outil isolé est réellement arrêté, sa panne et son manque de mémoire ne touchent pas NEXUS, et l'utilisateur sait quel outil a échoué et pourquoi.
- [Écart] La feuille de route vise « une panne reste sans effet ». Aujourd'hui, la panne d'un outil explicitement demandé met le projet en `FAILED`, par choix (`docs/architecture/arc42/10-exigences-qualite.md:40`). Isoler le processus ne change pas ce choix ; le changer est une autre décision (question 1).

## Type de changement

architectural : profil complet, limité à ce qui est décidable avant la porte.

## Périmètre et exclusions

**Dans le périmètre :**

- Partie « Intelligence de code externe » : fournisseurs et importeurs lancés par l'indexation.
- Acteur : la personne ou l'assistant qui lance `nexus index`, avec ou sans `--deep-java`.

**Hors périmètre :**

- Les délais, le nombre de tâches et le blocage des relances, déjà en place.
- Ollama, service HTTP séparé, et Git, lu par JGit dans la JVM.
- Une isolation générique pour des extensions tierces : NEXUS n'en charge aucune.
- Un bac à sable de sécurité : un outil approuvé garde les droits du compte.

**Dépendances entre changes :** aucune à l'entrée, hormis le cas réel. Si la porte s'ouvre, passer après `jdt-ls-decoupage-du-fournisseur`, dont le lancement de processus serait réutilisé.

## Capabilities

### New Capabilities

- `external-tool-isolation`: ce que voit l'utilisateur quand un outil externe isolé se bloque, plante ou épuise sa mémoire. Capacité créée seulement si la porte s'ouvre.

### Modified Capabilities

Aucune.

## Impact

- Porte fermée : aucun code ; la feuille de route et le registre des risques notent la date et les cas examinés, puis le change est abandonné sans synchroniser sa spec.
- Porte ouverte : `core/src/main/java/com/nexus/index/service/`, le package du fournisseur en cause, un ADR qui complète ARCH-0080, `docs/developer/code-intelligence.md`, `docs/architecture/overview.md`.
- Surfaces : aucune commande, aucun endpoint ni outil MCP ajouté ; seuls les messages d'échec gagnent en précision.
- Effet coûteux à inverser : lancer un nouveau processus depuis NEXUS, d'où l'ADR.

## Questions ouvertes

1. [Question] Après la panne d'un outil demandé, le projet doit-il rester `FAILED` ou redevenir `READY` sans les données de cet outil ? Recommandation : garder `FAILED`, qui ne cache rien. À décider par le mainteneur en même temps que la porte.
