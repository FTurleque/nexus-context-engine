---
id: ARCH-0086
title: "Résoudre la configuration NEXUS, dont NEXUS_HOME, dans la composition root et l'injecter"
domain: architecture
rules: true
---

# Résoudre la configuration NEXUS, dont NEXUS_HOME, dans la composition root et l'injecter

## Context

NEXUS conserve un registre de projets, une base SQLite et des index Lucene. Leur emplacement doit être local par défaut, déplaçable et identique sous Windows, Linux et macOS. Écrire ces données dans les dépôts analysés les polluerait et risquerait de les versionner.

Le cœur n'a pas de framework de configuration ([ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md)). Si chaque classe lit elle-même ses variables `NEXUS_*`, la configuration effective n'existe nulle part, une variable peut être relue à chaque requête et les tests doivent contourner l'environnement.

### Critères de décision

1. Aucune donnée n'est écrite dans un dépôt source ni, pendant les tests, dans le profil réel. Ce critère prime.
2. La configuration effective se lit en un seul endroit et se teste sans environnement réel.
3. Le comportement est le même sur chaque système.

Analyse du 2026-12-22, d'après les alternatives étudiées à l'époque.

### Alternatives

Étudiées à l'époque ([ARCH-0066](../../project/history/adr/ARCH-0066-resoudre-la-configuration-dans-la-composition-root.md), [DATA-0019](../../project/history/adr/DATA-0019-stocker-les-donnees-locales-dans-un-nexus-home-configurable.md)) :

- **`.nexus/` dans chaque dépôt** — pollution, risque de commit, permissions.
- **Chemins propres à chaque système (XDG, AppData)** — davantage de branches de code et de comportements à documenter.
- **`${user.home}/.nexus` fixe** — ne permet ni déplacement ni isolation.
- **Lecture de l'environnement dans chaque classe** — configuration dispersée et relue à chaque appel.
- **Registre statique de l'environnement** — état global implicite.

## Decision

**Statut : acceptée (2026-11-08).** Responsable : propriétaire du dépôt.

La composition root lit l'environnement une fois, le résout en un record typé et injecte à chaque composant sa part. Les données vivent sous `NEXUS_HOME`, avec un repli sur `${user.home}/.nexus`. Ce choix donne une configuration unique, déplaçable et testable.

**Données locales**

Le répertoire racine se résout dans cet ordre : propriété système `nexus.home`, variable `NEXUS_HOME`, repli `${user.home}/.nexus`. `NexusPaths` centralise les chemins :

```text
NEXUS_HOME/
├── nexus.db
└── indexes/<project-uuid>/lucene/
```

Un dépôt source ne reçoit aucun index par défaut ; `.nexusignore` est un fichier de projet qui peut être versionné. Les tests injectent un répertoire temporaire par `nexus.home`.

**Configuration**

- `NexusApplicationFactory` est la seule classe de `core/src/main` qui lit l'environnement du processus, par `processEnvironment()`. Elle construit `NexusConfiguration` depuis une `Map<String, String>` : l'environnement en production, une table en test.
- Chaque classe de limites offre une fabrique pure depuis une `Map` et garde ses noms de variables, bornes, défauts et messages. Les composants reçoivent leur part par constructeur. La priorité est : propriété système, variable, défaut.
- Deux parts valent pour tout le processus, parce que des primitives statiques les consultent : la taille maximale des lectures (`ProjectFileLimits.configure`) et les postures `NEXUS_REQUIRE_STRICT_PATH_IO` et `NEXUS_REQUIRE_PRIVATE_STORAGE` (`SecurityPolicy.configure`, [SEC-0082](SEC-0082-borner-le-support-filesystem-et-la-traversee-des-chemins.md)). La composition root les installe avant d'ouvrir le stockage ; la propriété JVM reste prioritaire.
- La CLI, MCP et REST obtiennent `NEXUS_HOME` par `NexusConfiguration.pathsFromEnvironment()`. REST, qui a sa propre composition root Quarkus, installe les postures avant son garde d'exposition et garde sa configuration propre dans l'adaptateur.
- La configuration sémantique reste un paramètre distinct des fabriques de `NexusApplication` et se résout aussi depuis une `Map`.

Périmètre : `core/src/main` et points d'entrée CLI, MCP et REST. Hors périmètre : configuration propre à l'adaptateur REST.

## Do's and Don'ts

### Do

- Résoudre la racine par `nexus.home`, puis `NEXUS_HOME`, puis `${user.home}/.nexus`, dans `NexusPaths`.
- Placer `nexus.db` et `indexes/<project-uuid>/lucene/` sous cette racine.
- Lire l'environnement du processus uniquement dans `NexusApplicationFactory`.
- Donner à toute variable `NEXUS_*` du cœur une fabrique depuis une `Map`, la porter par `NexusConfiguration` et l'injecter par constructeur.
- Tester une borne en passant une `Map` et isoler les tests par `nexus.home`.

### Don't

- Ne pas écrire d'index dans un dépôt source par défaut, ni dans le profil réel pendant les tests.
- Ne pas appeler `System.getenv` ni référencer `System::getenv` ailleurs dans `core/src/main`.
- Ne pas ajouter de constructeur ou de parseur dont le seul rôle est de contourner l'environnement en test.
- Ne pas changer un nom de variable, une borne, un défaut ou un message à l'occasion du câblage.

## Consequences

### Positive

- Les dépôts restent propres et les données se déplacent sur un autre volume.
- La configuration est résolue une fois ; une valeur invalide échoue à la composition, avec le message de sa classe.
- Limites et chemins se testent sans environnement réel.

### Negative

- Les données d'un projet ne suivent pas son dépôt, et un projet supprimé peut laisser des données à nettoyer.
- Le chemin par défaut n'utilise pas XDG ni AppData.
- Les constructeurs de composition sont longs et deux parts restent des états du processus.
- Une valeur invalide bloque la composition, même si la fonction concernée ne sert pas.

### Risks

- Un fichier est lu avant l'installation des postures : chaque point d'entrée compose l'application ou les installe d'abord.
- Une lecture d'environnement réapparaît hors de la composition root : `getenv-composition-root` échoue.
- Des index volumineux remplissent le disque système : déplacer `NEXUS_HOME`.
- Le répertoire n'est pas accessible : création au démarrage et erreur explicite.

### Réversibilité

Déplacer les données consiste à changer `NEXUS_HOME` ; changer leur organisation demande une migration des installations. Réexaminer la décision si NEXUS devient une application de bureau intégrée au système ou un service multi-utilisateur, si le cœur adopte un framework de configuration ou si deux instances d'un même processus doivent avoir des postures différentes.

## Compliance and Enforcement

### Automated Enforcement

- Règle Archgate `ARCH-0086-resoudre-la-configuration-et-nexus-home-dans-la-composition-root.rules.ts` : `nexus-home-resolution-order` (ordre de résolution) et `nexus-home-resolved-by-nexus-paths` (`NexusPaths` seul à nommer la propriété, la variable et `nexus.db`).
- `CoreArchitectureTest` (`getenv-composition-root`) : aucune lecture de l'environnement hors de `NexusApplicationFactory`.
- `NexusConfigurationTest`, `NexusPathsTest` et tests des classes de limites par `Map`, lancés par `./mvnw clean install`.

### Manual Enforcement

- La revue vérifie qu'une nouvelle variable passe par `NexusConfiguration` et qu'aucun index n'est écrit dans un dépôt source.

## References

- Changement OpenSpec : `openspec/changes/archive/2026-11-07-sprint-08-facade-configuration-durcissements/`.
- Vues arc42 : [section 7, déploiement](../arc42/07-vue-deploiement.md), [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : [architecture d'implémentation](../../developer/architecture-implementation.md) ; décisions liées [ARCH-0005](ARCH-0005-adopter-un-fonctionnement-local-first-et-opt-in.md), [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md).
- Complète : [ARCH-0076](ARCH-0076-garder-un-coeur-java-sans-framework-acyclique-et-verifie.md). Complété par : [ARCH-0093](ARCH-0093-journaliser-les-erreurs-internes-avec-identifiant-et-regler-le-niveau-par-nexus-log-level.md) (`NEXUS_LOG_LEVEL`).
- Remplace : [ARCH-0066](../../project/history/adr/ARCH-0066-resoudre-la-configuration-dans-la-composition-root.md), [DATA-0019](../../project/history/adr/DATA-0019-stocker-les-donnees-locales-dans-un-nexus-home-configurable.md) · Remplacé par : —
