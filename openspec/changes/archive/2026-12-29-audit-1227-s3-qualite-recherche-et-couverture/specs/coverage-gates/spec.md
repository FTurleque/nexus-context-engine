# Spec Delta

## MODIFIED Requirements

### Requirement: Les paquets critiques du core ont un plancher par paquet
Les paquets `persistence.sqlite`, `search.lucene`, `context`, `cli`, `application`, `index.scan`, `scan.rules`, `index.java`, `search.semantic` et `search.semantic.lucene` de `com.nexus`, dans le module `core`, SHALL porter chacun une règle JaCoCo de niveau paquet, en lignes et en branches, qui fait échouer `./mvnw clean install` sous son plancher. Une règle SHALL nommer un seul paquet, sans joker.

#### Scenario: Régression concentrée sur un paquet critique
- **GIVEN** une modification qui fait passer la couverture de lignes de `com.nexus.persistence.sqlite` sous son plancher sans faire passer le module `core` sous son plancher `BUNDLE`
- **WHEN** `./mvnw clean install` s'exécute
- **THEN** l'exécution JaCoCo du core échoue en nommant le paquet

#### Scenario: Plancher publié
- **WHEN** le contrôle des planchers compare les `pom.xml` à la page de couverture
- **THEN** chacun des dix paquets a une ligne de seuil et une ligne de mesure de référence, et le contrôle passe

#### Scenario: Mesure courante sur les deux plateformes
- **WHEN** `./mvnw clean install` puis le contrôle des planchers s'exécutent sous Linux et sous Windows sur le HEAD
- **THEN** les dix règles de paquet sont respectées et le contrôle passe sur chaque plateforme

#### Scenario: Tests d'un paquet d'indexation retirés
- **GIVEN** une copie de travail où les tests de `com.nexus.index.scan` ne s'exécutent plus et où ce paquet passe sous son plancher
- **WHEN** `./mvnw clean install` s'exécute
- **THEN** l'exécution JaCoCo du core échoue en nommant `com.nexus.index.scan`
