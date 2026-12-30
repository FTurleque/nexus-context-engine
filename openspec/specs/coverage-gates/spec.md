# coverage-gates Specification

## Purpose
Définit les planchers de couverture JaCoCo qui font échouer le build, leur granularité (module, paquet, classe) et leur écart maximal à la mesure de référence, pour qu'une régression de couverture soit détectée avant de s'accumuler.
Documentation durable : docs/developer/adapter-coverage-gates.md#openspec-coverage-gates

## Requirements

### Requirement: Les classes de bornes ont un plancher de couverture par classe
Les classes `JdtStdioSession`, `MinosPayloadReader`, `SemanticSearchConfiguration` et `NexusRestTransportPolicy` SHALL porter chacune une règle JaCoCo de niveau classe, en lignes et en branches, qui fait échouer `./mvnw clean install` sous son plancher.

#### Scenario: Régression d'une classe de bornes
- **GIVEN** une modification qui fait passer la couverture de branches de `NexusRestTransportPolicy` sous son plancher sans faire passer son paquet sous le plancher du paquet
- **WHEN** `./mvnw clean install` s'exécute
- **THEN** l'exécution JaCoCo du module échoue en nommant la classe

#### Scenario: Règle mal nommée
- **GIVEN** une règle de classe dont l'inclusion ne correspond à aucune classe compilée
- **WHEN** le contrôle des planchers s'exécute
- **THEN** il échoue en nommant la règle sans classe correspondante

#### Scenario: Mesure courante
- **WHEN** `./mvnw clean install` s'exécute sur le HEAD
- **THEN** les quatre règles de classe sont respectées

### Requirement: Un plancher de couverture suit la mesure de référence
Chaque plancher JaCoCo de lignes et de branches SHALL être au plus 3 points sous la mesure de référence de sa cible, relevée sur le build complet du reactor et publiée dans la page de couverture.

#### Scenario: Plancher trop bas
- **GIVEN** une cible mesurée à 89,7 % de lignes dont le plancher vaut 78 %
- **WHEN** le contrôle d'écart compare le rapport JaCoCo aux planchers
- **THEN** le contrôle échoue en nommant la cible, le plancher et la mesure
- **AND** la commande se termine avec un code non nul

#### Scenario: Plancher dans l'écart admis
- **GIVEN** une cible mesurée à 89,7 % de lignes dont le plancher vaut 87 %
- **WHEN** le contrôle s'exécute
- **THEN** il passe pour cette cible

### Requirement: La page de couverture publie la mesure de référence des planchers
La page de couverture SHALL publier, pour chaque cible qui porte un plancher, la mesure de référence et le commit où elle a été relevée. Chaque ligne SHALL donner la mesure Linux et la mesure Windows du reactor complet, relevées au même commit, en lignes et en branches, avec le nombre couvert et le total du build de ce commit.

#### Scenario: Plancher sans mesure publiée
- **WHEN** un plancher existe dans un `pom.xml` sans ligne de mesure correspondante dans la page
- **THEN** le contrôle documentaire échoue en nommant la cible

#### Scenario: Mesure relevée au commit cité
- **GIVEN** le commit cité par la page de couverture
- **WHEN** le reactor complet est construit à ce commit sous Linux et sous Windows
- **THEN** pour chaque ligne de la table, le nombre couvert et le total de lignes et de branches de chaque plateforme sont ceux du rapport JaCoCo de cette plateforme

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

### Requirement: La preuve qu'une règle de classe fait échouer le build est rejouée automatiquement
Un job CI planifié SHALL rejouer la régression d'une règle JaCoCo de niveau classe en retirant de l'exécution les tests qui couvrent la classe, et SHALL échouer si le build qui en résulte n'échoue pas sur cette règle en nommant la classe.

#### Scenario: Règle qui mord
- **GIVEN** les trois tests `rejectsReverseProxyHttps*` de `NexusRestExposureGuardTest` exclus de l'exécution
- **WHEN** le job construit le module REST avec ses contrôles JaCoCo
- **THEN** le build échoue sur la règle de classe de `NexusRestTransportPolicy`
- **AND** le job est vert

#### Scenario: Règle devenue inopérante
- **GIVEN** une configuration JaCoCo où la règle de classe de `NexusRestTransportPolicy` ne s'applique plus
- **WHEN** le job s'exécute avec les mêmes tests exclus
- **THEN** le job échoue en indiquant que la régression attendue n'a pas été détectée
