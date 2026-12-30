# Spec Delta

## ADDED Requirements

### Requirement: Un fichier de test est reconnu par son nom selon son langage
Hors des répertoires de test, un fichier source SHALL être classé TEST si son nom sans extension finit par `Test`, `Tests` ou `IT` en Java et Kotlin, commence par `test_` ou finit par `_test` dans un fichier Python `.py`, ou finit par `.test` ou `.spec` en JavaScript et TypeScript, pour toutes les extensions de ces deux langages. La casse compte en Java et Kotlin seulement. Un autre langage SHALL NOT avoir de règle de nom.

#### Scenario: Suffixe IT en Kotlin
- **GIVEN** un projet qui contient `src/main/kotlin/demo/OrderIT.kt`
- **WHEN** le projet est indexé
- **THEN** ce fichier a la catégorie TEST

#### Scenario: Modules JavaScript et TypeScript
- **GIVEN** un projet qui contient `web/a.test.mts`, `web/b.spec.cts`, `web/c.test.mjs` et `web/d.spec.cjs`
- **WHEN** le projet est indexé
- **THEN** les quatre fichiers ont la catégorie TEST

#### Scenario: Nom proche d'un test
- **GIVEN** un projet qui contient `src/main/kotlin/demo/Credit.kt` et `web/latest.mts`
- **WHEN** le projet est indexé
- **THEN** les deux fichiers ont la catégorie SOURCE

#### Scenario: Langage sans règle de nom
- **GIVEN** un projet qui contient `pkg/order_test.go`
- **WHEN** le projet est indexé
- **THEN** ce fichier a la catégorie SOURCE

#### Scenario: Projet indexé avant la règle
- **GIVEN** un projet prêt dont `OrderIT.kt`, inchangé, est enregistré comme SOURCE
- **WHEN** sa fraîcheur est vérifiée, puis une indexation incrémentale est lancée
- **THEN** la vérification signale ce fichier comme modifié
- **AND** l'indexation lui donne la catégorie TEST sans reconstruire les autres fichiers
