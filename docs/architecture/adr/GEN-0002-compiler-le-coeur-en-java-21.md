---
id: GEN-0002
title: "Compiler le cœur avec Java 21 comme niveau minimal"
domain: general
rules: true
files: ["pom.xml", "core/pom.xml"]
---

# Compiler le cœur avec Java 21 comme niveau minimal

## Context

NEXUS est un projet open source destiné à s'intégrer dans des environnements Java variés. Son niveau de compilation équilibre la modernité du langage, la stabilité d'une version LTS et la facilité d'adoption. Un premier réglage à `release 25` a fait échouer la compilation avec le JDK 24 du poste de développement (`release version 25 not supported`). Aucune fonctionnalité propre à Java 24 ou 25 n'est nécessaire au cœur.

Alternatives étudiées à l'époque (2026-07-19) : Java 25 impose ce JDK à tous les contributeurs sans besoin fonctionnel ; Java 24 n'est pas une version LTS ; un niveau inférieur à 21 prive le cœur d'API utiles sans qu'aucun utilisateur ne le demande.

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

Le cœur se compile avec `--release 21`. Java 21 est la version LTS la plus récente qui n'impose pas de changer de JDK et que les bibliothèques prévues prennent en charge. Le `pom.xml` racine fixe :

```xml
<maven.compiler.release>21</maven.compiler.release>
```

Un JDK plus récent peut servir au développement et à la compilation, tant que le code du cœur reste compatible avec Java 21. Un adaptateur optionnel peut exiger un runtime plus récent si cette contrainte est isolée et justifiée par un ADR.

Périmètre : niveau minimal de compilation du cœur (`pom.xml`, `core/pom.xml`). Hors périmètre : runtime des adaptateurs optionnels futurs.

## Do's and Don'ts

### Do

- Fixer `<maven.compiler.release>21</maven.compiler.release>` dans le `pom.xml` racine.
- Garder le code du cœur compatible avec Java 21, quel que soit le JDK de développement.
- Isoler dans un adaptateur optionnel, avec son ADR, toute contrainte de runtime plus récent.

### Don't

- Ne pas relever le niveau de compilation du cœur au-delà de Java 21.
- Ne pas imposer un runtime plus récent à un adaptateur sans ADR.

## Consequences

### Positive

- Le JAR s'exécute sur tout runtime Java 21 ou plus récent.
- Un contributeur travaille avec une version LTS largement disponible.

### Negative

- Le cœur n'utilise aucune fonctionnalité introduite après Java 21.
- Une bibliothèque qui exige un runtime supérieur doit être isolée.

### Risks

- Une API postérieure à Java 21 entre par erreur dans le cœur : `maven.compiler.release=21` fait échouer la compilation.
- Le niveau vieillit : le réexaminer si une dépendance structurante abandonne Java 21, si une fonctionnalité essentielle exige une version supérieure, si la compatibilité coûte plus qu'elle ne rapporte ou lors d'une version majeure de NEXUS. Le relever consiste à changer une propriété Maven, mais rompt la compatibilité des utilisateurs restés en Java 21.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `GEN-0002-compiler-le-coeur-en-java-21.rules.ts` / `core-compiles-with-release-21` : une seule propriété `maven.compiler.release`, de valeur 21, et aucun autre niveau fixé dans `pom.xml` ou `core/pom.xml`.
- `maven-enforcer-plugin` du `pom.xml` racine (`requireJavaVersion` `[21,)`) : JDK de build au moins Java 21.
- `.github/workflows/ci.yml` : les jobs compilent avec un JDK 21.

### Manual Enforcement

- Une dépendance du cœur qui exige un runtime plus récent est isolée dans un adaptateur, avec son ADR.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 2, contraintes](../arc42/02-contraintes.md) (T1).
- Étude ou PR : décisions liées [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md), [BE-0008](BE-0008-utiliser-javaparser-comme-analyseur-java-embarque.md), [ARCH-0080](ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.md).
- Remplace : — · Remplacé par : —
