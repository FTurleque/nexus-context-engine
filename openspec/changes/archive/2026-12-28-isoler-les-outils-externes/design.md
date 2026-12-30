# Design

**Profil :** complet (changement architectural), volontairement bref : le détail dépend du cas accepté à la porte.

## Contexte

| Outil | Où il s'exécute | Bloqué | Plante | Mémoire épuisée |
|---|---|---|---|---|
| JDT LS | processus séparé | arrêté, puis détruit de force | échec de l'indexation | limité à 1 Gio dans son processus |
| Import SCIP | code NEXUS, dans la JVM | délai, puis tâche vivante jusqu'à sa fin | échec de l'indexation | touche NEXUS ; fichier de 256 Mio et nombre de faits bornés |
| Import MINOS | code NEXUS, dans la JVM, sans `ExternalTaskRunner` | pas de délai | échec de l'import | touche NEXUS ; export de 128 Mio et nombre de faits bornés |

Sources : `core/src/main/java/com/nexus/index/service/ExternalTaskRunner.java`, `ExternalCodeIntelligenceRefresher.java`, `ProjectIndexingService.java:159-180`, packages `index/jdt`, `index/scip` et `index/minos`.

- [Existant vérifié] L'issue #151, fermée le 2 septembre 2026, avait déjà cherché un cas dans la composition de production et n'en avait trouvé aucun. L'issue #51, qui gardait la veille, est fermée depuis le 7 septembre.
- [Écart] Une `OutOfMemoryError` dans une tâche n'est pas interceptée par `ProjectIndexingService` (`:257`, `IOException | RuntimeException`) : le projet reste `INDEXING`, puis est reconstruit à la demande suivante.

## Objectifs / Hors objectifs

**Objectifs :** décider sur un cas prouvé ; si la porte s'ouvre, réutiliser ce que JDT LS fait déjà (`external-tool-isolation › Un outil externe bloqué est réellement arrêté`).

**Hors objectifs :** concevoir un système d'extensions, ou isoler un outil qui n'a pas montré de panne.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Qu'est-ce qui s'exécute dans la JVM, et qu'est-ce qui en sortirait ? | Projets et indexation, Intelligence de code externe | `external-tool-isolation › La panne d'un outil externe ne touche pas NEXUS` | `docs/developer/code-intelligence.md`, section à créer |
| Séquence nominale et erreurs | UML | Que se passe-t-il quand l'outil se bloque ou s'arrête ? | mêmes parties | les trois exigences | `docs/developer/code-intelligence.md`, section à créer |
| Domaine | UML | Non applicable avant la porte : aucun port ni record n'est retenu. | | | |
| États | UML | Non applicable : `FAILED` et `INDEXING` existent et leurs transitions ne changent pas. | | | |
| Persistance | entité-relation | Non applicable : aucune table ni migration. | | | |
| Packages | organigramme | Non applicable avant la porte : le package d'accueil dépend de l'outil en cause ; ARCH-0092 s'applique. | | | |
| Activité | organigramme | Quand le change s'arrête-t-il sans code ? | Intelligence de code externe | aucune : règle de conduite du change | aucune, vue propre au change |
| Cas d'utilisation | organigramme | Non applicable : aucun acteur, commande, outil ou endpoint n'est ajouté. | | | |
| Déploiement | C4 | Non applicable avant la porte : à dessiner dans l'ADR si un processus est ajouté. | | | |
| Contexte externe | C4 | Non applicable : aucun système externe nouveau. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph jvm["Processus NEXUS"]
        refresher["ExternalCodeIntelligenceRefresher"]
        runner["ExternalTaskRunner"]
        jdt["JdtStdioSession"]
        scip["ScipCodeIndexImporter"]
        client["Client de l'outil isolé (proposition)"]
    end
    jdtls["Processus JDT LS"]
    outil["Processus de l'outil en cause (proposition)"]
    refresher --> runner
    runner --> jdt
    runner --> scip
    jdt -->|"messages bornés"| jdtls
    runner -.-> client
    client -.->|"messages bornés"| outil
```

Trait plein : existant ; pointillé : seulement si la porte s'ouvre.

## Modèle de domaine et invariants

- Un cas recevable remplit les quatre conditions :
  1. il touche un fournisseur ou un importeur de la composition de production, pas une fixture écrite pour échouer ;
  2. il se reproduit depuis un dépôt ou un fichier identifié, avec une procédure rejouable par le mainteneur ;
  3. il produit au moins un de ces effets : tâche vivante après son délai, NEXUS arrêté ou incapable de servir un autre projet, mémoire de NEXUS épuisée ;
  4. une borne existante ou une correction simple de l'outil ne suffit pas à le régler.
- Un outil déjà isolé n'est jamais enregistré partiellement : le snapshot est accepté entier ou refusé.

## Traitements et interactions

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    debut([Change ouvert]) --> cas{"Cas recevable reproduit ?"}
    cas -- non --> clos["Noter les cas examinés, clore sans code"]
    cas -- oui --> simple{"Une borne ou une correction suffit ?"}
    simple -- oui --> correctif["Ouvrir un correctif séparé, clore"]
    simple -- non --> accord{"Accord du mainteneur ?"}
    accord -- non --> clos
    accord -- oui --> adr["ADR accepté, puis code"]
```

### Séquence (UML)

```mermaid
sequenceDiagram
    actor Client as Utilisateur
    participant Index as ProjectIndexingService
    participant Runner as ExternalTaskRunner
    participant Outil as Processus isolé
    participant Store as SQLite
    Client->>Index: nexus index
    Index->>Runner: tâche de l'outil
    Runner->>Outil: démarrer, demander l'analyse
    alt réponse dans les bornes
        Outil-->>Index: snapshot complet
        Index->>Store: données de l'outil, projet READY
    else délai dépassé
        Runner->>Outil: arrêt, puis destruction avec ses enfants
        Index->>Store: projet FAILED
        Index-->>Client: outil et délai
    else arrêt brutal, mémoire épuisée ou réponse trop grande
        Outil-->>Index: fin du processus ou borne atteinte
        Index->>Store: projet FAILED
        Index-->>Client: outil et cause
    end
```

## États et transitions

Non applicable : aucun état n'est ajouté.

## Contrats d'interface

Aucun contrat public n'est ajouté. Le protocole entre NEXUS et l'outil serait interne : messages sur l'entrée et la sortie standard, avec les bornes déjà en vigueur pour JDT LS (16 Mio par message, 256 messages en attente) et pour les snapshots (100 000 symboles, 250 000 relations, 64 Mio de métadonnées).

## Persistance et intégrité

Le remplacement des données d'un outil reste une seule opération, faite après réception complète (`replaceExternalCodeIntelligence`).

## Transactions, concurrence et idempotence

La limite de huit tâches et le blocage des relances s'appliquent aussi à un outil isolé. La place est rendue quand le processus est réellement terminé.

## Sécurité et isolation

- Mêmes règles que JDT LS : liste fermée de variables d'environnement, racine de projet approuvée si l'outil exécute du code du dépôt, aucun secret transmis.
- Un processus séparé contient une panne. Il ne protège pas d'un outil malveillant, qui garde les droits du compte.

## Erreurs et reprise

Le message nomme l'outil et la cause (délai, arrêt, mémoire, borne), sans chemin local. La reprise est une nouvelle indexation.

## Observabilité

Le diagnostic par fournisseur existe déjà. Un arrêt forcé serait journalisé avec le nom de l'outil, sans la sortie brute de celui-ci.

## Performance et mesure

[Question] Coût de démarrage d'un processus par indexation : aucune mesure n'existe. La tâche 2.1 le mesure avant l'ADR ; aucun seuil n'est fixé ici.

## Compatibilité, migration et retour arrière

Aucune migration. Le retour arrière remet l'outil dans la JVM.

## Décisions

- [Décision] Porte stricte avant tout code, avec clôture sans code comme issue normale.
- [Proposition] Si la porte s'ouvre : un processus enfant sur le modèle de JDT LS, avec `ProcessBuilder`, `ProcessHandle.descendants()` et `-Xmx`, déjà présents dans le JDK. Seul l'outil en cause est isolé.

| Option | Pour | Contre |
|---|---|---|
| Processus enfant, modèle JDT LS (recommandée) | arrêt réel, mémoire séparée, code et bornes réutilisables | démarrage à payer, un lanceur à livrer |
| Garder la JVM et resserrer les bornes | aucun processus | n'arrête pas une tâche qui ignore l'interruption |
| Conteneur ou service séparé | isolation plus forte | impose Docker ou un service, contraire à un outil local |

- [Décision] ADR : si la porte s'ouvre, un nouvel ADR (prochain numéro libre) complète ARCH-0080. ARCH-0080 interdit de lancer `scip-java` ou MINOS, et deux règles refusent tout lancement de processus dans `index/scip` et `index/minos`. Exécuter un importeur NEXUS dans un processus enfant est différent, mais ces règles le refuseraient : l'ADR doit trancher. Si la porte reste fermée, aucun ADR.

## Risques / Compromis

- [Risque] Une fixture écrite pour échouer sert de justification. → Condition 1 du cas recevable.
- [Risque] Le change reste ouvert sans fin. → La tâche 1.3 impose une décision datée, même négative.

## Stratégie de vérification

- Porte : procédure de reproduction rejouée sur Windows et Linux.
- Suite : processus de test qui ignore l'arrêt, plante, épuise un petit tas ou dépasse une borne d'un octet, sur Windows et Linux. Chaque absence de processus est vérifiée à côté d'un cas où il existe.

## Traçabilité

Toutes les lignes dépendent de l'ouverture de la porte.

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `external-tool-isolation › Un outil externe bloqué est réellement arrêté` | Outil qui ignore la demande d'arrêt | Séquence | 3.1 | test non écrit |
| idem | Nouvelle tentative | Séquence | 3.1 | test non écrit |
| `external-tool-isolation › La panne d'un outil externe ne touche pas NEXUS` | Plantage pendant l'indexation | Séquence | 3.2 | test non écrit |
| idem | Mémoire épuisée | Séquence | 3.2 | test non écrit |
| `external-tool-isolation › La sortie d'un outil externe isolé est bornée` | Réponse à la borne | Contrats d'interface | 3.3 | test non écrit |
| idem | Réponse au-delà de la borne | Contrats d'interface | 3.3 | test non écrit |

## Questions ouvertes

- [Question] État du projet après la panne d'un outil demandé : voir `proposal.md`, question 1.

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- La porte est fermée au 28/12/2026 : l'issue #151 n'a trouvé aucun fournisseur de production en cause, l'issue #51 n'y voit « pas un défaut actif », et aucun constat des audits du 17/10 et du 16/11/2026 ne décrit une tâche bloquée ni une mémoire épuisée.
- L'archivage emploie `--skip-specs`. La question 1 de la proposition est sans objet tant que la porte est fermée.
