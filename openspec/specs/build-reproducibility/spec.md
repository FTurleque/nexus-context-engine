# build-reproducibility Specification

## Purpose
Définit les garanties de reproductibilité du build Maven et d'épinglage de son outillage, afin qu'un artefact publié puisse être recalculé depuis ses sources.
Documentation durable : docs/developer/ci-and-supply-chain.md#openspec-build-reproducibility

## Requirements

### Requirement: Les JAR et le ZIP de distribution sont reproductibles
Deux builds successifs du même commit avec le wrapper Maven SHALL produire un JAR CLI et un ZIP de distribution aux empreintes SHA-256 identiques.

#### Scenario: Deux builds successifs
- **WHEN** `./mvnw -B -ntp clean package -DskipTests` est exécuté deux fois sur le même commit
- **THEN** les SHA-256 du JAR CLI et du ZIP de `target/distribution/` sont identiques entre les deux exécutions

### Requirement: Les plugins du build ont une version explicite
Le build SHALL échouer si un plugin utilisé n'a pas de version explicite, y compris les plugins du cycle de vie.

#### Scenario: Plugin sans version
- **WHEN** un pom déclare un plugin sans version et sans entrée de `pluginManagement`
- **THEN** l'enforcer fait échouer le build

### Requirement: Les dépendances résolues respectent les bornes supérieures
Le build SHALL échouer si une dépendance transitive est résolue à une version inférieure à celle qu'un autre chemin du graphe exige, sauf exclusion listée et justifiée dans le pom.

#### Scenario: Borne supérieure violée
- **WHEN** une montée de dépendance fait résoudre un transitif sous la version requise par un autre chemin
- **THEN** l'enforcer fait échouer le build en nommant la dépendance

### Requirement: La version minimale de Maven suit le wrapper
Le build SHALL refuser une version de Maven inférieure à celle que fixe le wrapper.

#### Scenario: Maven trop ancien
- **WHEN** le build est lancé avec un Maven antérieur à 3.10.0
- **THEN** l'enforcer fait échouer le build

### Requirement: Une construction Windows échoue si la sortie précédente subsiste
`scripts/release/build-windows-distribution.ps1` et `scripts/release/build-windows-installer.ps1` SHALL vérifier, après la suppression de leur sortie précédente et avant toute copie ou compilation, qu'aucun des chemins supprimés n'existe encore. Si l'un subsiste, le script SHALL échouer avec un message qui nomme ce chemin.

#### Scenario: Fichier verrouillé dans l'ancienne distribution
- **GIVEN** un dossier de distribution précédent dont un fichier est ouvert en exclusivité par un autre processus
- **WHEN** on lance `scripts/release/build-windows-distribution.ps1`
- **THEN** le script échoue avec un code non nul et un message qui nomme le chemin non supprimé
- **AND** aucun nouveau ZIP ni `.sha256` n'est produit

#### Scenario: Ancien programme d'installation verrouillé
- **GIVEN** un `setup.exe` précédent ouvert en exclusivité par un autre processus
- **WHEN** on lance `scripts/release/build-windows-installer.ps1`
- **THEN** le script échoue avec un code non nul et un message qui nomme ce fichier
- **AND** Inno Setup n'est pas lancé

#### Scenario: Sortie précédente absente ou supprimable
- **GIVEN** un dossier de sortie vide ou dont la sortie précédente peut être supprimée
- **WHEN** on lance l'un des deux scripts
- **THEN** la suppression ne fait pas échouer le script et la construction se poursuit

### Requirement: L'API SLF4J et son fournisseur ont la même version
Le build SHALL résoudre `slf4j-api` et `slf4j-jdk14` à la même version dans les modules qui embarquent le fournisseur, et SHALL échouer si une dépendance exige une API plus récente que cette version.

#### Scenario: Versions résolues
- **WHEN** on lit l'arbre des dépendances de `core` et de `adapters/mcp-java`
- **THEN** `slf4j-api` et `slf4j-jdk14` y portent la même version

#### Scenario: API plus récente exigée
- **GIVEN** une dépendance qui exige `slf4j-api` au-dessus de la version gérée
- **WHEN** le build s'exécute
- **THEN** l'enforcer le fait échouer en nommant `org.slf4j:slf4j-api`
