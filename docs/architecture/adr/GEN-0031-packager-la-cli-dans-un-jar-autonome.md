---
id: GEN-0031
title: "Packager la CLI dans un JAR autonome"
domain: general
rules: true
files: ["core/pom.xml", "core/src/main/java/com/nexus/cli/NexusCli.java"]
---

# Packager la CLI dans un JAR autonome

## Context

La CLI NEXUS doit s'utiliser comme un outil local, sans Maven, sans dépôt source et sans résolution de dépendances au lancement. `mvn exec:java` ne convient qu'au développement. Le JAR Maven standard doit rester disponible pour les projets qui consomment NEXUS comme bibliothèque.

Alternatives étudiées à l'époque (2026-07-19) : un JAR avec `Main-Class` mais sans dépendances oblige à reconstruire le classpath à la main ; une image native ou un runtime jlink demande un packaging par plateforme, disproportionné pour le MVP.

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

Le build produit deux artefacts : le JAR standard et un JAR autonome, attaché par Maven Shade Plugin avec le classifier `cli`. C'est la seule option qui donne un outil directement exécutable tout en préservant la bibliothèque.

```text
target/nexus-context-engine-<version>.jar      JAR standard
target/nexus-context-engine-<version>-cli.jar  JAR autonome : dépendances et Main-Class
```

La classe principale est `com.nexus.cli.NexusCli`. Le JAR autonome se lance par `java -jar target/nexus-context-engine-<version>-cli.jar ...`. Un script Windows peut chercher ce JAR dans `target/` et déléguer à `java -jar`.

Périmètre : build du module `core` et adaptateur CLI. Hors périmètre : cœur métier, installateurs, paquets système et image native.

## Do's and Don'ts

### Do

- Produire, en plus du JAR standard, le JAR autonome avec le classifier `cli`.
- Garder `com.nexus.cli.NexusCli` comme classe principale.
- Limiter les scripts Windows à trouver ce JAR dans `target/` et à lancer `java -jar`.

### Don't

- Ne pas remplacer le JAR standard par le JAR autonome.

## Consequences

### Positive

- La CLI fonctionne sans Maven après le build, sur tout système doté de Java 21.
- Le JAR standard reste consommable comme dépendance.

### Negative

- Le JAR autonome est plus volumineux et le build produit deux artefacts.
- Java 21 reste requis sur la machine cible.

### Risks

- Des fichiers de signature de dépendances invalident le JAR ombré : exclure `META-INF/*.SF`, `*.DSA` et `*.RSA`.
- Les bibliothèques natives de SQLite manquent dans l'artefact : le self-smoke lance le JAR empaqueté.
- Une distribution par installateurs, paquets système ou image native rend ce choix insuffisant : le réexaminer. Le retour consiste à retirer la configuration Shade et les scripts qui utilisent le JAR.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `GEN-0031-packager-la-cli-dans-un-jar-autonome.rules.ts` / `cli-uber-jar-attached-with-cli-classifier` : dans `core/pom.xml`, artefact ombré attaché avec le classifier `cli`, `Main-Class` et `exec-maven-plugin` sur `com.nexus.cli.NexusCli`, copie des deux JAR dans le `target/` racine.
- `scripts/self-smoke.ps1` : échoue si le JAR `-cli.jar` est absent, puis le lance.
- `.github/workflows/ci.yml`, étape « Run packaged Linux distribution » : décompresse et lance la distribution qui embarque ce JAR.

### Manual Enforcement

- Un changement de packaging conserve le JAR standard dans le dépôt Maven local.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 7, déploiement](../arc42/07-vue-deploiement.md).
- Étude ou PR : décisions liées [ARCH-0085](ARCH-0085-stabiliser-le-contrat-de-sortie-publique-cli-rest-mcp.md) (contrat CLI) et [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md) (modules Maven).
- Complété par : [SEC-0068](SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md) (publication), [ARCH-0093](ARCH-0093-journaliser-les-erreurs-internes-avec-identifiant-et-regler-le-niveau-par-nexus-log-level.md) (journalisation).
- Remplace : — · Remplacé par : —
