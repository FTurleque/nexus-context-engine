# Design

<!-- Profil : `complet` (changement fonctionnel ou architectural) ou `court` (documentaire, outillage).
     Étiquettes : [Exigence] [Existant vérifié] [Décision] [Proposition] [Question] [Écart].
     Une section sans objet reste présente avec « Non applicable : <fait qui le justifie> ».
     Les diagrammes Mermaid répondent à une question précise, nomment leur type réel
     (UML, C4, entité-relation, organigramme) et citent les exigences concernées.
     Les blocs Mermaid du modèle sont des squelettes : remplacer tous les noms « Exemple… » par les noms
     réels, ou supprimer le bloc si la vue n'est pas attendue (profil court : supprimer tous les blocs). -->

**Profil :** <!-- complet | court -->

## Contexte

<!-- État actuel et contraintes utiles à l'approche, avec sources (`chemin:ligne`, test, document).
     Composants impactés. Motivation : voir proposal.md, sans la répéter. -->

## Objectifs / Hors objectifs

**Objectifs :**
<!-- Ce que cette conception atteint, avec les exigences visées (`capacité › titre`). -->

**Hors objectifs :**
<!-- Limites propres à la conception, sans répéter le périmètre de la proposition. -->

## Composants et responsabilités

<!-- Frontières, responsabilités et sens des dépendances. Vue de composants ou C4 si la structure change.
     Distinguer l'existant de la cible. -->

### Vues du changement

<!-- Une ligne par vue attendue (règles `design` de openspec/config.yaml), dessinée ou
     « Non applicable : <fait> ». Parties : noms de la carte des parties. -->

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | C4 | | | | |
| Séquence nominale et erreurs | UML | | | | |
| Domaine | UML | | | | |
| États | UML | | | | |
| Persistance | entité-relation | | | | |
| Packages | organigramme | | | | |
| Activité | organigramme | | | | |
| Cas d'utilisation | organigramme | | | | |
| Déploiement | C4 | | | | |
| Contexte externe | C4 | | | | |

### Vue de composants (C4)

```mermaid
C4Component
    title Exemple : composants touchés
    Container_Boundary(coeur, "NEXUS Core") {
        Component(exempleExistant, "ExempleService", "Java", "Existant")
        Component(exempleCible, "ExemplePort", "Java, port", "Cible : ajouté")
    }
    ContainerDb(exempleBase, "SQLite", "Source canonique")
    Rel(exempleExistant, exempleCible, "Délègue")
    Rel(exempleCible, exempleBase, "Lit / écrit")
```

### Vue de packages (organigramme, adaptation du diagramme de packages UML)

<!-- Si une dépendance entre packages change. Trait plein : existante ; pointillé : ajoutée. Comparer à ARCH-0092. -->

```mermaid
flowchart TD
    subgraph partieA["Exemple : partie amont"]
        pkgA["exemple.amont"]
    end
    subgraph partieB["Exemple : partie aval"]
        pkgB["exemple.aval"]
        pkgC["exemple.nouveau"]
    end
    pkgA --> pkgB
    pkgA -.->|cible| pkgC
```

### Vue de cas d'utilisation (organigramme, adaptation UML)

<!-- Si un acteur, une commande, un outil MCP ou un endpoint est ajouté. -->

```mermaid
flowchart LR
    acteur["Exemple : assistant IA"]
    subgraph nexus["NEXUS"]
        cas1(["Exemple : construire un contexte"])
        cas2(["Exemple : vérifier que le projet est READY"])
    end
    acteur --- cas1
    cas1 -.->|include| cas2
```

### Vue de déploiement (C4)

<!-- Si un processus, un port réseau, un conteneur ou l'installateur change. -->

```mermaid
C4Deployment
    title Exemple : déploiement
    Deployment_Node(exemplePoste, "Poste local", "Windows ou Linux") {
        Deployment_Node(exempleJvm, "JVM", "Java 21") {
            Container(exempleProcessus, "ExempleProcessus", "Java", "Rôle")
        }
        ContainerDb(exempleHome, "NEXUS_HOME", "SQLite et Lucene", "Stockage privé")
    }
    Rel(exempleProcessus, exempleHome, "Lit / écrit")
```

### Vue de contexte (C4)

<!-- Si un système externe est ajouté ou change de contrat. -->

```mermaid
C4Context
    title Exemple : système externe
    System(nexus, "NEXUS", "Moteur local de contexte")
    System_Ext(exempleExterne, "ExempleExterne", "Fournisseur optionnel")
    Rel(nexus, exempleExterne, "Appelle", "Protocole, délai, borne")
```

## Modèle de domaine et invariants

<!-- Entités, relations, cardinalités, invariants. classDiagram (UML) si utile. -->

```mermaid
classDiagram
    class ExempleAgregat {
        <<record>>
        +UUID id
        +ExempleStatut statut
    }
    class ExempleStatut {
        <<enumeration>>
        VALIDE
        REFUSE
    }
    class ExemplePort {
        <<interface>>
        +charger(UUID id) ExempleAgregat
    }
    ExempleAgregat --> "1" ExempleStatut
    ExemplePort ..> ExempleAgregat
```

## Traitements et interactions

<!-- Interactions nominales et alternatives d'erreur : sequenceDiagram (UML) ou flowchart (organigramme).
     Nommer les exigences couvertes. -->

### Séquence (UML)

<!-- Une par scénario principal, de la surface d'entrée à la persistance ou à la sortie. -->

```mermaid
sequenceDiagram
    actor Client as Exemple : client
    participant Surface as CLI / REST / MCP
    participant App as NexusApplication
    participant Service as ExempleService
    participant Store as SQLite
    Client->>Surface: requête
    Surface->>App: appel normalisé
    App->>Service: traiter(...)
    alt cas nominal
        Service->>Store: lire / écrire
        Store-->>Service: résultat
        Service-->>App: résultat et diagnostics
        App-->>Surface: résultat
        Surface-->>Client: sortie projetée
    else borne dépassée ou état refusé
        Service-->>App: exception typée
        App-->>Surface: erreur publique
        Surface-->>Client: code et message, aucun effet persisté
    end
```

### Activité (organigramme, adaptation UML)

<!-- Si une règle de décision ou un pipeline à embranchements change. -->

```mermaid
flowchart TD
    debut([Exemple : entrée]) --> borne{"Dans la borne ?"}
    borne -- oui --> traiter["Exemple : traitement"]
    borne -- non --> refuser["Exemple : refus et diagnostic"]
    traiter --> fin([Sortie])
    refuser --> fin
```

## États et transitions

<!-- Cycle de vie : stateDiagram-v2 (UML) si une entité change d'état. -->

```mermaid
stateDiagram-v2
    [*] --> ExempleInitial
    ExempleInitial --> ExempleEnCours: démarrage
    ExempleEnCours --> ExemplePret: succès vérifié
    ExempleEnCours --> ExempleEchec: erreur
    ExempleEchec --> ExempleEnCours: reprise
```

## Contrats d'interface

<!-- Référencer le contrat exécutable existant (OpenAPI, schéma JSON, port Java, CLI, outil MCP).
     API : opération et chemin, authentification et autorisations, champs requis ou facultatifs,
     types et contraintes, exemples de requête et de réponse, erreurs et codes,
     pagination, tri, filtrage, compatibilité, idempotence. -->

## Persistance et intégrité

<!-- Tables, contraintes, migrations. erDiagram (entité-relation) si le schéma change. -->

```mermaid
erDiagram
    PROJECTS ||--o{ EXEMPLE_TABLE : possede
    EXEMPLE_TABLE {
        integer id PK
        text project_id FK
        text exemple_colonne "NOT NULL"
    }
```

## Transactions, concurrence et idempotence

<!-- Frontières transactionnelles, verrous, rejeu. -->

## Sécurité et isolation

<!-- Confinement, droits d'accès, données sensibles, redaction. -->

## Erreurs et reprise

<!-- Erreurs attendues, diagnostics publics, reprise après échec. -->

## Observabilité

<!-- Journaux, métriques, diagnostics. -->

## Performance et mesure

<!-- Seulement des bornes sourcées et la stratégie de mesure. Ne pas inventer de seuil. -->

## Compatibilité, migration et retour arrière

<!-- Formats persistés, contrats publics, étapes de déploiement, retour arrière. -->

## Décisions

<!-- [Décision] ou [Proposition] avec alternatives écartées et compromis. Un ADR n'est justifié que pour
     une décision structurante, transversale, coûteuse à inverser ou à alternatives réelles :
     nommer l'ADR existant ou à écrire (skill `nexus-adr`). -->

## Risques / Compromis

<!-- [Risque] → mitigation. -->

## Stratégie de vérification

<!-- Tests existants, tests à écrire, commandes, contrats CI. Valider la syntaxe des diagrammes. -->

## Traçabilité

<!-- Une ligne par scénario. Écrire « test non écrit », « tâche non réalisée » ou « preuve manquante »
     quand c'est le cas. Références réelles uniquement. -->

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| | | | | |

## Questions ouvertes

<!-- [Question] qui peuvent attendre sans changer specs, approche ni tâches. Omettre s'il n'y en a pas. -->
