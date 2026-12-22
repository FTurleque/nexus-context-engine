---
id: ARCH-0077
title: "Positionner NEXUS comme moteur de contexte indépendant des modèles, des clients et des orchestrateurs"
domain: architecture
rules: true
---

# Positionner NEXUS comme moteur de contexte indépendant des modèles, des clients et des orchestrateurs

## Context

Les assistants et les agents IA (GitHub Copilot, Claude, ChatGPT, agents d'IDE, JARVIS, Alfred, Brainiac) ont chacun leurs fichiers d'instructions, skills, outils et mémoires. Certains fournissent une interface, d'autres choisissent un modèle ou orchestrent des agents.

NEXUS répond à une question située en amont : parmi les informations disponibles pour une demande, lesquelles sont utiles, dans quel ordre, sous quel budget et avec quelle justification ? Sans frontière nette, il deviendrait à la fois chatbot, orchestrateur, routeur de modèles et registre de skills. Un cœur dépendant d'un de ces outils ne pourrait plus servir les autres.

### Critères de décision

1. Le même contexte sert tous les consommateurs. Ce critère prime.
2. La qualité de la sélection se mesure sans LLM ni clé API.
3. Aucun outil externe ne bloque l'évolution du cœur.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([ARCH-0001](../../project/history/adr/ARCH-0001-positionner-nexus-comme-moteur-intelligence-contexte.md), [ARCH-0017](../../project/history/adr/ARCH-0017-decoupler-nexus-des-outils-et-orchestrateurs-externes.md)) :

- **Chatbot complet** — concurrence des assistants matures, dépend des API de modèles et se réutilise mal dans Copilot ou Claude.
- **Orchestrateur et routeur de modèles** — chevauche JARVIS et couple NEXUS aux fournisseurs.
- **Moteur de recherche de code seul** — ignore instructions, skills, documentation et Git.
- **JARVIS comme orchestrateur obligatoire** — retire à NEXUS son indépendance et permet des dépendances circulaires.
- **Copilot et Claude intégrés dans le cœur** — soumet le cœur à leurs évolutions.
- **AI Skills Registry obligatoire** — empêche NEXUS de fonctionner seul, contre [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md).

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

NEXUS est un moteur indépendant d'intelligence et de construction du contexte. Des adaptateurs l'exposent ; tout outil externe est un consommateur ou un fournisseur optionnel. Cette frontière est la seule qui serve plusieurs assistants avec la même sélection.

```text
Utilisateur / IDE / agent / orchestrateur
        │ ContextRequest
        ▼
      NEXUS : découvre, recherche, enrichit, classe, élimine le bruit,
        │     applique le budget, explique
        ▼ ContextBundle
Copilot / Claude / MCP / JARVIS / autre → LLM ou agent
```

- **Ce que NEXUS décide ou recommande** : sources applicables, fichiers et symboles pertinents, instructions, skills utiles, documentation et contexte Git à inclure, éléments à exclure ou à tronquer.
- **Ce qu'il ne décide pas** : le modèle, l'agent qui exécute la tâche, l'exécution d'un skill, la répartition du travail, la réponse finale.
- **Contrat** : le `ContextBundle` est la sortie canonique, identique quel que soit le canal. `ContextRequest` et `ContextBundle` ne dépendent d'aucun protocole client ni fournisseur.
- **Copilot et Claude** : des providers découvrent leurs fichiers ([ARCH-0078](ARCH-0078-normaliser-les-sources-de-contexte-natives-derriere-des-providers.md)). NEXUS ne remplace pas leurs mécanismes natifs, et leurs formats ne deviennent pas les modèles du cœur.
- **AI Skills Registry** : résolution optionnelle ; NEXUS découvre des skills locaux sans lui ([BE-0079](BE-0079-charger-les-agent-skills-par-divulgation-progressive.md)).
- **JARVIS, Alfred, Brainiac** : intégration par API, MCP ou contrat dédié, sans dépendance de compilation ni routage dans le cœur.
- **Adaptateurs** : tous appellent les mêmes services du cœur et ne portent aucune logique de sélection ([ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md)).

Une intégration peut être recommandée ou livrée par défaut sans devenir une dépendance du cœur.

Périmètre : mission du produit, contrats du cœur, dépendances de `core`. Hors périmètre : réalisation de chaque adaptateur.

## Do's and Don'ts

### Do

- Produire un `ContextBundle` indépendant du consommateur comme sortie canonique.
- Limiter les décisions de NEXUS au contexte.
- Garder `ContextRequest` et `ContextBundle` indépendants des protocoles clients.
- Traiter Copilot, Claude, AI Skills Registry, JARVIS, Alfred et Brainiac comme des consommateurs ou fournisseurs optionnels, reliés par des adaptateurs.
- Découvrir les skills locaux sans AI Skills Registry.

### Don't

- Ne pas choisir dans NEXUS le modèle, l'agent, l'exécution d'un skill, la répartition du travail ni la réponse finale.
- Ne pas faire dépendre le cœur de JARVIS, Alfred, Brainiac ou d'un SDK Copilot, Anthropic, OpenAI ou d'un autre fournisseur de LLM.
- Ne pas placer de routage de modèles dans le cœur.
- Ne pas faire des formats natifs Copilot ou Claude les modèles du cœur, ni remplacer leurs mécanismes natifs.
- Ne pas placer de logique de sélection dans les adaptateurs MCP, REST ou IDE.

## Consequences

### Positive

- Le cœur s'utilise et se teste sans fournisseur IA ni clé API.
- La même sélection sert Copilot, Claude, la CLI ou un agent maison.
- Les responsabilités de chaque projet restent claires.

### Negative

- NEXUS n'offre pas d'expérience conversationnelle : chaque consommateur l'invoque et exploite le `ContextBundle`.
- Des adaptateurs sont à maintenir, avec un mapping parfois imparfait des fonctions natives.
- Certains environnements limitent le contexte injectable.

### Risks

- Le cœur glisse vers l'orchestration ou le routage : refuser en revue tout choix de modèle et toute exécution d'agent.
- Un type du domaine s'oriente vers un fournisseur : garder des types neutres et traduire aux frontières.
- Les résultats divergent selon l'adaptateur : tous appellent les mêmes services.
- Un skill sélectionné est pris pour un skill exécuté : le bundle le référence ou le fournit, l'exécution reste externe.

### Réversibilité

La décision ne se réexamine que si NEXUS change volontairement de mission (orchestrateur complet, produit lié à un fournisseur). Ajouter une API, un serveur MCP ou un connecteur ne la remet pas en cause.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.rules.ts` / `core-depends-on-no-assistant-or-orchestrator` : refuse dans `core/pom.xml` et `core/src/main/java` les SDK et projets Anthropic, OpenAI, Copilot, Claude, JARVIS, Alfred et Brainiac.
- Règles d'[ARCH-0075](ARCH-0075-exposer-le-coeur-par-des-adaptateurs-minces-isoles.md) : les adaptateurs REST et MCP délèguent à la façade du cœur.
- Tests du cœur sans clé API ni outil externe, lancés par `./mvnw -B clean install`.

### Manual Enforcement

- La revue vérifie l'absence de choix de modèle, de routage et d'exécution d'agent dans le cœur, et la neutralité de `ContextRequest` et `ContextBundle`.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 1, introduction et objectifs](../arc42/01-introduction-objectifs.md), [section 3, contexte et périmètre](../arc42/03-contexte-perimetre.md) ; [vue d'ensemble](../overview.md).
- Étude ou PR : décisions liées [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md), [BE-0072](BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md).
- Remplace : [ARCH-0001](../../project/history/adr/ARCH-0001-positionner-nexus-comme-moteur-intelligence-contexte.md), [ARCH-0017](../../project/history/adr/ARCH-0017-decoupler-nexus-des-outils-et-orchestrateurs-externes.md) · Remplacé par : —
