---
id: BE-0101
title: "Pondérer à la moitié le score des fichiers de test dans le classement"
domain: backend
rules: false
---

# Pondérer à la moitié le score des fichiers de test dans le classement

## Context

[BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md) classe par la somme pondérée de signaux normalisés, sans égard à la nature du fichier. Un test répète les mots du code qu'il vérifie : sur les requêtes en anglais du corpus de référence, les tests tiennent une grande part des dix premiers résultats et repoussent les fichiers jugés pertinents. Le scan classe déjà ces fichiers `TEST`.

Mesure du 2026-12-30, à contenu égal, sur le corpus de référence : avec ce poids, MRR à 10 passe en anglais de 0,408 à 0,463, le rappel à 10 de 0,258 à 0,417 ; aucune valeur d'aucune famille ne baisse.

Alternatives, analyse du 2026-12-30 :

- **Exclure les tests de la recherche** — un test demandé devient introuvable.
- **Reconnaître les tests par un motif de chemin dans le classement** — seconde définition d'un test, à côté de celle du scan.
- **Ajouter une composante négative** — clé nouvelle dans la sortie publique pour un même effet.
- **Diviser aussi le score de la fusion sémantique** — sur des scores de rang resserrés, un test premier passe derrière des dizaines de résultats.

## Decision

**Statut : proposée (2026-12-30).** Responsable : propriétaire du dépôt.

Le score composé d'un candidat de fichier classé `TEST` est multiplié par 0,5, contribution par contribution. Ce choix rapproche le code et les pages de la tête du classement sans retirer aucun test.

- Le poids est une constante unique du classement. La catégorie vient du scan.
- Le poids ne s'applique pas quand la requête vise le test : nom du fichier ou de la classe de test dans la requête, symbole désigné avec son type, ou requête réduite à l'identifiant du symbole.
- L'explication dit que le poids est appliqué, ou pourquoi il ne l'est pas. Le score reste la somme des composantes.
- En classement sémantique hybride, le poids agit par le seul rang de base.

Périmètre : `com.nexus.ranking` et la marque portée par `SearchCandidate`. Hors périmètre : graphe, récence Git, classification du scan, réglage par configuration.

## Do's and Don'ts

### Do

- Tenir le poids dans une constante unique du classement.
- Appliquer le poids aux fichiers et aux symboles d'un fichier de test.
- Dire dans l'explication que le poids est appliqué ou levé.
- Mesurer sur le corpus de référence tout changement du poids.

### Don't

- Ne pas reconnaître un test par un motif de chemin dans le classement.
- Ne pas exclure un test des résultats.
- Ne pas pondérer un test que la requête vise.

## Consequences

### Positive

- Les dix premiers résultats d'une demande en langage naturel portent davantage de code et de pages.
- Le retour arrière se fait sans migration ni réindexation.

### Negative

- Le score n'est plus indépendant de la nature du fichier.
- Une demande qui cherche des tests sans les nommer les voit descendre.
- Les scores, donc le contexte construit, changent pour une même demande.

### Risks

- Poids ajusté à un seul dépôt : mesure par famille avant et après ; réexaminer si une famille du corpus de référence baisse.

## Compliance and Enforcement

### Automated Enforcement

- `DeterministicContextRankerTestFileTest` (poids, catégories, requêtes visant un test, explication), lancé par `mvnw verify`.
- `.github/workflows/search-quality.yml` compare la mesure au point de départ sur toute PR de classement.

### Manual Enforcement

- La revue vérifie que le poids reste une constante unique et que la catégorie vient du scan.

## References

- Changement OpenSpec : `declasser-les-tests`.
- Vues arc42 : [section 6, vue d'exécution](../arc42/06-vue-execution.md).
- Étude ou PR : [recherche et ranking](../../developer/search-ranking.md#openspec-test-file-ranking).
- Complète : [BE-0071](BE-0071-rechercher-et-classer-les-candidats-par-un-score-compose-explicable.md).
- Remplace : — · Remplacé par : —
