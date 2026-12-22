---
id: DATA-0023
title: "Utiliser SHA-256 pour détecter les changements de fichiers"
domain: data
rules: true
files: ["core/src/main/java/com/nexus/index/**"]
---

# Utiliser SHA-256 pour détecter les changements de fichiers

## Context

Réindexer tous les fichiers à chaque exécution coûte cher. NEXUS doit reconnaître les fichiers nouveaux, modifiés, inchangés ou supprimés pour limiter l'analyse Java et les écritures SQLite et Lucene. La date et la taille seules peuvent manquer un changement : copie, restauration, horloge modifiée, outil qui préserve les dates.

Alternatives étudiées à l'époque (2026-07-19) : date seule, ou taille et date (rapides mais trompeuses) ; hash rapide non cryptographique (plus de collisions, aucun besoin de performance démontré) ; métadonnées d'abord, puis SHA-256 (évite des lectures, mais affaiblit la garantie ; à n'introduire qu'avec des métriques).

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

SHA-256 est l'empreinte canonique du contenu d'un fichier. Il est déterministe, disponible dans le JDK et détecte tout changement réel.

- Chaque fichier indexé garde `sizeBytes`, `modifiedAt` et `contentHash`, SHA-256 en hexadécimal. Taille et date restent des métadonnées.
- Le scanner calcule l'empreinte des fichiers éligibles, après les exclusions. À empreinte identique, symboles et document Lucene sont conservés sans nouvelle analyse.
- Un fichier disparu est supprimé de l'index structurel et de Lucene.
- Une optimisation par métadonnées ne s'ajoute qu'après une mesure qui la justifie.

Périmètre : `com.nexus.index`. Hors périmètre : empreintes de configuration des index dérivés.

## Do's and Don'ts

### Do

- Persister `sizeBytes`, `modifiedAt` et `contentHash` SHA-256 pour chaque fichier indexé.
- Calculer le SHA-256 des fichiers éligibles au scan.
- Conserver symboles et document Lucene d'un fichier à empreinte identique.
- Supprimer des deux index les fichiers disparus.

### Don't

- Ne pas prendre la date ou la taille seules comme preuve de l'identité du contenu.
- Ne pas introduire de stratégie par métadonnées sans mesure.

## Consequences

### Positive

- Les changements réels sont détectés de façon déterministe et la réindexation est idempotente.
- Les fichiers inchangés ne sont pas réanalysés.

### Negative

- Tous les octets des fichiers éligibles sont lus.
- SHA-256 coûte plus qu'un hash non cryptographique.

### Risks

- Le scan est lent sur un gros dépôt : mesurer avant d'optimiser.
- De gros binaires sont hachés pour rien : types éligibles et exclusions appliqués d'abord.
- L'analyse échoue après le calcul : un statut d'indexation permet de la retenter.
- Retour en arrière : changer d'empreinte impose une réindexation complète. Réexaminer la décision si le hachage domine le temps d'indexation sur les dépôts visés.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `DATA-0023-utiliser-sha-256-pour-detecter-les-changements-de-fichiers.rules.ts` / `content-hash-is-sha256-hex` : `ProjectScanner` passe par `FileHasher`, qui n'utilise que SHA-256 encodé en hexadécimal.
- `ProjectIndexingServiceTest.indexesIncrementallyAndPropagatesChangesAndDeletions`, lancé par `mvnw clean install`.

### Manual Enforcement

- La revue vérifie qu'aucun chemin d'indexation ne se fie à la date ou à la taille seules.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md).
- Étude ou PR : décision liée [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md).
- Remplace : — · Remplacé par : —
