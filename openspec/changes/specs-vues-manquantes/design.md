# Design

**Profil :** court

## Contexte

[Existant vérifié] Les cinq capacités sans vue décrivent des contrôles de CI et des réglages GitHub. Leurs sections durables portent déjà les faits, les preuves et les limites ; seuls les enchaînements manquent.

| Capacité | Section durable | Enchaînement décrit en prose |
|---|---|---|
| `coverage-gates` | `adapter-coverage-gates.md#openspec-coverage-gates` | build JaCoCo, contrôle d'écart, preuve planifiée |
| `adapter-contract-tests` | `adapter-coverage-gates.md#openspec-adapter-contract-tests` | graine publiée puis rejouée |
| `repository-governance` | `branch-governance.md#openspec-repository-governance` | conditions d'un merge sur `main` |
| `repository-security-settings` | `branch-governance.md#openspec-repository-security-settings` | traitement d'une alerte |
| `scale-benchmark-gate` | `scale-regression-benchmark.md#openspec-scale-benchmark-gate` | mesurer ou non, puis borner le palier 1M |

## Objectifs / Hors objectifs

**Objectifs :** `openspec validate --all --strict` sans échec ; au moins une vue dans la page durable de chaque capacité.

**Hors objectifs :** dessiner les correspondances endpoint → test et outil → test, que les tableaux rendent mieux.

## Composants et responsabilités

Non applicable : aucun composant, port ou dépendance ne change.

## Modèle de domaine et invariants

Non applicable : aucun type du domaine ne change.

## Traitements et interactions

Les vues ci-dessous sont le texte cible des pages durables. Elles décrivent l'existant. Mermaid n'a pas de notation UML stricte pour une activité : ces vues sont des organigrammes, losange pour une décision et rectangle arrondi pour une issue.

### Vue 1 : activité (organigramme), `coverage-gates`

Question : qu'est-ce qui fait échouer un build sur la couverture, et à quel moment ?

```mermaid
flowchart TD
    A["./mvnw clean install"] --> B{"jacoco:check : BUNDLE, PACKAGE et CLASS au-dessus du plancher ?"}
    B -- non --> F1(["Build en échec : la règle nomme le module, le paquet ou la classe"])
    B -- oui --> C["coverage_floors.py lit pom.xml, jacoco.csv et la table de référence"]
    C --> D{"chaque règle CLASS ou PACKAGE désigne une cible compilée ?"}
    D -- non --> F2(["Contrôle en échec : règle nommée"])
    D -- oui --> E{"plancher publié, et au plus 3 points sous la référence ?"}
    E -- non --> F3(["Contrôle en échec : cible, plancher et mesure"])
    E -- oui --> G{"mesure du build proche de la mesure publiée ?"}
    G -- non --> F4(["Contrôle en échec : table à remesurer"])
    G -- oui --> OK(["Couverture acceptée"])
    P["Job planifié class-floor-proof : trois tests exclus"] --> Q{"le build échoue en nommant NexusRestTransportPolicy ?"}
    Q -- oui --> OK2(["Job vert : la règle mord"])
    Q -- non --> F5(["Job en échec : règle inopérante"])
```

Le script cumule ses erreurs : l'ordre des losanges aide à la lecture, il n'interrompt pas les contrôles suivants. La preuve planifiée est un parcours séparé, hors des checks obligatoires.

Exigences : `coverage-gates › Les classes de bornes ont un plancher de couverture par classe`, `coverage-gates › Les paquets critiques du core ont un plancher par paquet`, `coverage-gates › Un plancher de couverture suit la mesure de référence`, `coverage-gates › La page de couverture publie la mesure de référence des planchers`, `coverage-gates › La preuve qu'une règle de classe fait échouer le build est rejouée automatiquement`.

### Vue 2 : séquence (UML), `adapter-contract-tests`

Question : comment un échec dû à l'ordre des tests est-il rejoué à l'identique ?

```mermaid
sequenceDiagram
    actor M as Mainteneur
    participant J as Job random-order
    participant S as Surefire
    participant U as JUnit
    participant T as Tests MCP et REST
    alt Lundi, ou lancement manuel sans graine
        J->>J: graine = identifiant du run
    else Lancement manuel avec graine
        M->>J: seed
    end
    alt Graine refusée : autre chose que 1 à 18 chiffres
        J-->>M: job en échec avant tout test
    else Graine acceptée
        J->>J: publie la graine et la commande de rejeu
        J->>S: verify avec runOrder=alphabetical
        S->>U: liste des classes dans un ordre fixe
        U->>U: mélange classes et méthodes avec la graine
        U->>T: exécute
        alt Tous les tests passent
            T-->>J: succès
            J-->>M: job vert
        else Un test dépend de l'ordre
            T-->>J: échec
            J-->>M: job en échec, graine dans le journal
            M->>J: relance avec la même graine
            Note over J,T: même suite de classes et de méthodes
        end
    end
```

L'ordre alphabétique imposé à Surefire fixe la liste que JUnit mélange. Sans lui, la même graine donnerait un ordre différent selon le système de fichiers du runner.

Exigences : `adapter-contract-tests › Les tests de contrat ne dépendent pas de leur ordre`, `adapter-contract-tests › Un job planifié exécute les tests REST et MCP en ordre aléatoire`, `adapter-contract-tests › Un test REST ne laisse aucun état de processus et ne dépend d'aucun état laissé`, `adapter-contract-tests › L'ordre aléatoire rejoué à graine égale est identique d'un runner à l'autre`.

### Vue 3 : activité (organigramme), `repository-governance`

Question : à quelles conditions une PR entre-t-elle dans `main` ?

```mermaid
flowchart TD
    A["PR vers main"] --> B["GitHub affiche le code owner des fichiers sensibles, sans exiger sa revue"]
    B --> C{"branche à jour avec main ?"}
    C -- non --> C1["Mettre la branche à jour"] --> D
    C -- oui --> D{"checks obligatoires verts sur ce HEAD ?"}
    D -- non --> D1["Corriger et pousser"] --> C
    D -- oui --> E{"conversations de revue résolues ?"}
    E -- non --> E1["Résoudre les conversations"] --> C
    E -- oui --> F{"méthode d'intégration"}
    F -- "squash ou rebase" --> X(["Refusé : ruleset et réglages du dépôt"])
    F -- "merge commit" --> G(["Intégrée dans main"])
```

Le contournement `Repository admin`, limité au mode `pull_request`, n'est pas représenté. La liste des checks obligatoires reste dans « État GitHub effectif ».

Exigences : `repository-governance › Seul le merge commit est accepté`, `repository-governance › Les fichiers sensibles ont un propriétaire déclaré`.

### Vue 4 : activité (organigramme), `repository-security-settings`

Question : que devient un secret poussé, une dépendance vulnérable ou un signalement ?

```mermaid
flowchart TD
    P["Push contenant un secret reconnu"] --> PP{"push protection : contournement pour une fixture ?"}
    PP -- non --> PX(["Push bloqué : retirer le secret du commit"])
    PP -- oui --> S["Alerte de secret scanning"]
    M["Secret déjà présent dans le dépôt"] --> S
    S --> T{"triage sous 7 jours"}
    T -- "secret réel, sans attendre" --> R(["Révoquer, retirer par PR, fermer : revoked"])
    T -- "fixture de redaction" --> U(["Fermer : used_in_tests, avec le chemin"])
    T -- "autre faux positif" --> FP(["Fermer : false_positive, avec la raison"])
    D["Dépendance vulnérable sur main"] --> DA["Alerte Dependabot"]
    DA --> DT{"triage sous 7 jours"}
    DT -- "vulnérabilité atteinte" --> DC(["PR de montée de version vers main"])
    DT -- "non atteinte, inexacte ou risque accepté" --> DF(["Fermer avec motif et preuve"])
    V["Vulnérabilité trouvée par un tiers"] --> VP["Signalement privé GitHub"]
    VP --> VR(["Accusé de réception sous 7 jours"])
```

`SECURITY.md` reste la procédure de référence ; la vue n'en donne que les aiguillages.

Exigences : `repository-security-settings › Les dépendances fusionnées sont surveillées en continu`, `repository-security-settings › Les secrets poussés sont bloqués ou signalés`, `repository-security-settings › Le traitement des alertes est documenté`, `repository-security-settings › Un canal privé de signalement est ouvert et documenté`.

### Vue 5 : activité (organigramme), `scale-benchmark-gate`

Question : quand le check mesure-t-il, et quel plafond de peuplement s'applique à 1M ?

```mermaid
flowchart TD
    A["Check Hermetic scale benchmark"] --> B{"événement pull_request ?"}
    B -- non --> M["Mesurer"]
    B -- oui --> C{"le diff touche un chemin de WATCHED_PATHS ?"}
    C -- non --> N(["Succès sans mesure, avec une notice"])
    C -- oui --> M
    M --> V["verify-scale-budgets.py lit les rapports"]
    V --> P["Plafond proportionnel à 1M : max du plafond de base et du palier 500k multiplié par son ratio"]
    P --> H["Plafond appliqué : min du plafond proportionnel et du plafond absolu"]
    H --> D{"population 1M sous ce plafond ?"}
    D -- non --> F(["Échec population-safety : palier, population et plafonds"])
    D -- oui --> R{"autres budgets respectés ?"}
    R -- non --> F2(["Échec du budget concerné"])
    R -- oui --> OK(["Succès"])
```

Les valeurs des plafonds ne figurent pas dans la vue : la page les énonce déjà, et un contrat exige qu'elle ne le fasse qu'une fois. Le run post-merge reprend la même liste de chemins ; les contrats échouent si elles divergent.

Exigences : `scale-benchmark-gate › Le check est produit sur toute PR`, `scale-benchmark-gate › Une seule liste de chemins surveillés`, `scale-benchmark-gate › Le check est requis sur main`, `scale-benchmark-gate › Le peuplement 1M est borné par un plafond absolu`.

## États et transitions

Non applicable : aucun cycle de vie ne change.

## Contrats d'interface

Non applicable : aucun contrat CLI, REST ou MCP ne change.

## Persistance et intégrité

Non applicable : aucun schéma ni format persistant ne change.

## Transactions, concurrence et idempotence

Non applicable : aucun code ne change.

## Sécurité et isolation

Non applicable au code. La vue 4 ne reprend que des informations déjà publiques dans `SECURITY.md`.

## Erreurs et reprise

Non applicable : aucun comportement d'erreur ne change.

## Observabilité

Non applicable : aucun diagnostic ne change.

## Performance et mesure

Aucun code mesuré ne change. La PR déclenche pourtant le benchmark d'échelle, car la page modifiée est un chemin surveillé.

## Compatibilité, migration et retour arrière

Aucune donnée ni installation touchée. Retour arrière par revert.

## Décisions

- [Décision] Le texte de l'exigence garde ses bornes et ses quatre obligations. Un seul `SHALL` les introduit toutes ; le renvoi aux bornes étroites cite toujours le titre exact.
- [Décision] Aucun incrément de `SensitiveContentRedactor.POLICY_VERSION` : le comportement de redaction est identique.
- [Décision] Un titre de section propre à chaque capacité (`### Vues (<capacité>)`) évite deux ancres identiques dans une même page.

## Risques / Compromis

- Une vue peut diverger du workflow qu'elle décrit → elle nomme le job, le script ou la variable, et ne recopie aucune valeur chiffrée déjà publiée ailleurs, sauf l'écart de 3 points et le délai de 7 jours.
- La PR mesurera le benchmark d'échelle alors qu'aucun code ne change → comportement voulu de `WATCHED_PATHS`, à prévoir dans la durée de la CI.

## Stratégie de vérification

Validation stricte OpenSpec, contrats du dépôt, syntaxe Mermaid des pages modifiées, puis build complet et self-smoke. La fidélité de chaque vue au workflow ou au script qu'elle décrit relève de la relecture.

## Traçabilité

| Exigence | Scénario | Vue | Tâche | Preuve |
|---|---|---|---|---|
| `secret-redaction › Une valeur sensible trop longue n'exclut que son fichier` | les cinq, inchangés | `secret-redaction.md#vues` | 1.1 | `openspec validate --all --strict` ; tests déjà cités par la matrice |
| exigences citées sous les vues 1 et 2 | inchangés | vues 1 et 2 | 2.1, 2.2 | `contracts.sh`, `check-mermaid.mjs` |
| exigences citées sous les vues 3 et 4 | inchangés | vues 3 et 4 | 2.3 | `contracts.sh`, `check-mermaid.mjs` |
| exigences citées sous la vue 5 | inchangés | vue 5 | 2.4 | `contracts.sh`, `check-mermaid.mjs` |

## Questions ouvertes

Aucune.
