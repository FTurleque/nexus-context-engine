---
id: ARCH-0005
title: "Adopter un fonctionnement local-first et des intégrations externes opt-in"
domain: architecture
rules: true
files: ["core/src/main/java/**"]
---

# Adopter un fonctionnement local-first et des intégrations externes opt-in

## Context

NEXUS lit du code source, des instructions, de la documentation et des historiques Git qui appartiennent souvent à des projets privés. Dans un environnement professionnel, envoyer ce contenu à un service externe sans accord explicite peut être interdit. Des services distants (embeddings, index de code hébergé, registre de skills) peuvent pourtant enrichir certains résultats.

### Critères de décision

Critères de l'époque ; la priorité donnée au premier relève de l'analyse du 2026-12-22 :

1. confidentialité du code et traitement de dépôts privés ;
2. fonctionnement hors ligne et sans fournisseur obligatoire ;
3. maîtrise des coûts et traçabilité des échanges ;
4. possibilité d'ajouter des intégrations cloud.

### Alternatives

- **Services cloud par défaut** — transfert de code, coût récurrent, dépendance au réseau et à des fournisseurs, conflit possible avec les politiques d'entreprise. Étudiée à l'époque (2026-07-19).
- **Mode hybride à appels externes automatiques** — l'utilisateur ne prévoit ni les données envoyées ni leur coût, et le comportement s'audite mal. Étudiée à l'époque (2026-07-19).

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

NEXUS fonctionne localement par défaut et toute intégration externe est explicitement activée. C'est la seule option où aucun contenu ne quitte la machine sans une décision de l'utilisateur.

Le chemin critique (indexer, rechercher, construire un contexte) fonctionne sans LLM distant, fournisseur d'embeddings, base vectorielle distante, index de code hébergé, GitHub ou GitLab, ni registre de skills externe.

Une intégration externe est :

- activée explicitement et identifiable dans la configuration ;
- observable dans les journaux ou les métadonnées ;
- désactivable sans empêcher le cœur de fonctionner ;
- documentée quant aux données qui peuvent quitter la machine.

Les contrats de providers peuvent signaler leur caractère local ou externe et leur provenance.

L'indexation respecte `.gitignore` lorsqu'il est pertinent, `.nexusignore`, les exclusions intégrées des contenus générés courants et les exclusions des secrets manifestes (`.env`, clés privées, certificats sensibles).

Périmètre : cœur (`core/src/main/java`) et toute intégration externe. Hors périmètre : choix de chaque intégration ; un transfert de code ou de données personnelles, un coût significatif, une contrainte réglementaire ou une dépendance structurante peut demander son propre ADR.

## Do's and Don'ts

### Do

- Garder le chemin critique complet sans aucun service externe.
- Rendre toute intégration externe explicitement activée, identifiable, observable, désactivable et documentée sur les données transmises.
- Respecter à l'indexation `.gitignore`, `.nexusignore` et les exclusions intégrées des contenus générés et des secrets manifestes.

### Don't

- Ne pas faire d'appel réseau dans le chemin local.
- Ne pas exiger de clé API pour indexer, rechercher ou construire un contexte.

## Consequences

### Positive

- NEXUS traite du code privé, hors ligne, sans transfert implicite ni coût externe.
- Chaque intégration externe s'évalue séparément.

### Negative

- Les capacités sémantiques ou distribuées ne sont pas disponibles sans configuration.
- L'utilisateur dimensionne et protège le stockage local ; les règles d'exclusion demandent un entretien.

### Risks

- Un secret est indexé : combiner `.nexusignore`, exclusions intégrées, filtrage avant persistance et tests ; une extension de fichier seule ne prouve rien.
- Une intégration devient obligatoire de fait : garder un test du flux local complet.
- L'index local est copié vers un cloud : documenter son emplacement.

### Réversibilité

Le principe ne s'abandonne que si la mission du projet change. Ajouter une intégration opt-in ne le remet pas en cause ; rendre un service externe obligatoire romprait la garantie donnée aux utilisateurs de dépôts privés.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.rules.ts` / `core-network-only-in-opt-in-providers` : refuse dans `core/src/main/java` tout client réseau Java et tout transport distant JGit hors de `com.nexus.search.semantic.ollama`.
- `ProjectScannerTest.respectsGitignoreNexusignoreAndBuiltInExclusions` (`core/src/test/java/com/nexus/index/scan`), lancé par `./mvnw -B clean install`.

### Manual Enforcement

- La revue vérifie l'activation explicite, l'observabilité et la documentation de toute intégration externe.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 2, contraintes](../arc42/02-contraintes.md) (T3).
- Étude ou PR : décisions liées [ARCH-0077](ARCH-0077-positionner-nexus-comme-moteur-de-contexte-independant.md), [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md), [BE-0090](BE-0090-garder-la-recherche-semantique-optionnelle-et-qualifiee-hors-release.md), [BE-0083](BE-0083-appliquer-des-regles-d-exclusion-du-scan-de-type-gitignore.md).
- Remplace : — · Remplacé par : —
