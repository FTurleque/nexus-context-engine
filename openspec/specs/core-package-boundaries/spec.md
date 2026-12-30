# core-package-boundaries Specification

## Purpose
Définit les frontières technologiques du cœur `com.nexus` et la baseline de cycles de packages, vérifiées par le test d'architecture de la suite par défaut.
Documentation durable : docs/developer/architecture-implementation.md#openspec-core-package-boundaries

## Requirements

### Requirement: Le test d'architecture fait partie de la suite par défaut
Le module `core` SHALL contenir un test d'architecture exécuté par `./mvnw test` sans propriété d'activation, qui analyse le code de production du cœur sans dépendance de test supplémentaire, et dont chaque échec nomme la règle, la classe et l'import fautifs.

#### Scenario: Build standard
- **WHEN** on lance `./mvnw -B -ntp -pl core test`
- **THEN** le test d'architecture s'exécute et passe sur le code courant

#### Scenario: Message d'échec
- **WHEN** une règle est violée
- **THEN** le message cite le nom de la règle, la classe source et l'import interdit

### Requirement: Le cœur ne dépend d'aucun framework applicatif
Le code de production du cœur SHALL NOT importer de type des packages `io.quarkus`, `jakarta`, `javax.ws`, `org.springframework` ou `io.modelcontextprotocol`.

#### Scenario: Import Quarkus dans le cœur
- **WHEN** une classe de `com.nexus.search` importe `io.quarkus.runtime.Startup`
- **THEN** le test d'architecture échoue sur la règle `core-sans-framework`

### Requirement: Lucene est confiné à ses adaptateurs
Les types `org.apache.lucene` SHALL être importés uniquement depuis `com.nexus.search.lucene` et `com.nexus.search.semantic.lucene`.

#### Scenario: Lucene hors de son package
- **WHEN** une classe de `com.nexus.ranking` importe `org.apache.lucene.search.Query`
- **THEN** le test d'architecture échoue sur la règle `lucene-confine`

#### Scenario: Nom pleinement qualifié
- **WHEN** une classe hors des packages autorisés utilise `org.apache.lucene.document.Document` sans import
- **THEN** le test d'architecture échoue sur la règle `lucene-confine`

### Requirement: SQLite et JDBC sont confinés à la persistance
Les types `org.sqlite` et `java.sql` SHALL être importés uniquement depuis `com.nexus.persistence.sqlite`, à l'exception d'une liste fermée, versionnée dans le test, d'usages de `java.sql.SQLException` dans la composition et la CLI.

#### Scenario: JDBC dans le contexte
- **WHEN** une classe de `com.nexus.context` importe `java.sql.Connection`
- **THEN** le test d'architecture échoue sur la règle `sqlite-confine`

#### Scenario: Exception autorisée
- **WHEN** `com.nexus.application.NexusApplicationFactory` importe `java.sql.SQLException`
- **THEN** la règle `sqlite-confine` passe

#### Scenario: Usage hors de la liste fermée
- **WHEN** une classe de `com.nexus.application` absente de la liste fermée importe `java.sql.SQLException`
- **THEN** le test d'architecture échoue sur la règle `sqlite-confine`

### Requirement: Le package project est une feuille
Le package `com.nexus.project` SHALL NOT importer de type d'un autre package `com.nexus`.

#### Scenario: Dépendance montante
- **WHEN** une classe de `com.nexus.project` importe un type de `com.nexus.index`
- **THEN** le test d'architecture échoue sur la règle `project-feuille`

### Requirement: Les cycles de packages ne peuvent que décroître
Le test d'architecture SHALL comparer les arêtes de cycle du graphe des packages du cœur à une baseline versionnée : une arête de cycle absente de la baseline SHALL faire échouer le test, et une entrée de baseline qui n'est plus une arête de cycle SHALL aussi le faire échouer.

#### Scenario: Nouveau cycle
- **WHEN** une modification introduit une dépendance qui crée un cycle absent de la baseline
- **THEN** le test d'architecture échoue et nomme les packages du cycle

#### Scenario: Cycle cassé sans mise à jour de la baseline
- **WHEN** une modification casse un cycle listé dans la baseline sans retirer l'entrée
- **THEN** le test d'architecture échoue et demande de retirer l'entrée

### Requirement: La politique de sortie ne dépend pas du package security
La politique d'exposition des contextes SHALL résider hors du package `com.nexus.security`, et ce package SHALL NOT importer de type du package `com.nexus.context`.

#### Scenario: Contrôle des imports
- **WHEN** on recherche `import com.nexus.context` dans `core/src/main/java/com/nexus/security/`
- **THEN** aucune occurrence n'est trouvée

### Requirement: Le graphe des packages du cœur est acyclique
Le graphe des dépendances entre packages du code de production du cœur SHALL ne contenir aucun cycle, et le test d'architecture SHALL échouer dès qu'un cycle apparaît, sans baseline de cycles tolérés.

#### Scenario: Graphe courant
- **WHEN** le test d'architecture analyse le code de production du cœur
- **THEN** il ne trouve aucune composante fortement connexe de plus d'un package

#### Scenario: Cycle introduit
- **WHEN** une classe de `com.nexus.ranking` importe un type de `com.nexus.search`
- **THEN** le test d'architecture échoue et nomme les packages du cycle

### Requirement: Le modèle et les ports d'indexation ne dépendent pas de la recherche
Le package `com.nexus.index` (modèle et ports) SHALL NOT importer de type de `com.nexus.search` ni de ses sous-packages ; le service d'indexation SHALL dépendre d'un port d'indexation sémantique plutôt que d'une classe concrète.

#### Scenario: Imports du package index
- **WHEN** le test d'architecture contrôle les imports des classes du package `com.nexus.index`
- **THEN** aucun ne désigne `com.nexus.search` ou un de ses sous-packages

#### Scenario: Indexation sémantique désactivée
- **WHEN** l'application est composée sans recherche sémantique
- **THEN** le service d'indexation reçoit une implémentation sans effet du port, et l'indexation lexicale produit le même rapport qu'avant

### Requirement: Les sources de contexte ne dépendent pas du builder de contexte
Les packages `com.nexus.context.source` et ses sous-packages SHALL NOT importer de type du package `com.nexus.context` ; les types de modèle de contexte qu'ils partagent avec le builder SHALL résider dans un package feuille.

#### Scenario: Imports des sources
- **WHEN** le test d'architecture contrôle les imports de `com.nexus.context.source`, `.git` et `.skill`
- **THEN** aucun ne désigne le package `com.nexus.context`

### Requirement: Le ranking ne dépend pas du service de recherche
Les packages `com.nexus.ranking` et `com.nexus.ranking.graph` SHALL NOT importer de type du package `com.nexus.search` ; les candidats et signaux qu'ils manipulent SHALL résider dans un package de modèle dont dépendent la recherche et le ranking.

#### Scenario: Imports du ranking
- **WHEN** le test d'architecture contrôle les imports de `com.nexus.ranking` et `com.nexus.ranking.graph`
- **THEN** aucun ne désigne le package `com.nexus.search`

### Requirement: Le port d'embeddings ne construit pas son adaptateur
Le package `com.nexus.search.semantic` SHALL NOT importer de type de `com.nexus.search.semantic.ollama` ; le fournisseur d'embeddings SHALL être construit par le composition root.

#### Scenario: Imports du port sémantique
- **WHEN** le test d'architecture contrôle les imports de `com.nexus.search.semantic`
- **THEN** aucun ne désigne `com.nexus.search.semantic.ollama`

#### Scenario: Configuration Ollama inchangée
- **WHEN** l'application est créée avec les variables d'environnement sémantiques existantes
- **THEN** le fournisseur d'embeddings obtenu a le même endpoint, le même modèle et les mêmes bornes qu'avant le déplacement

### Requirement: Le découpage ne change aucun comportement observable
Les déplacements de packages SHALL laisser inchangés les réponses CLI, REST et MCP et les formats persistants SQLite et Lucene.

#### Scenario: Contrats publics
- **WHEN** les tests de contrat REST et MCP et le self-smoke sont exécutés après le découpage
- **THEN** ils passent sans modification de leurs valeurs attendues

### Requirement: Le test d'architecture lit les références pleinement qualifiées du cœur
Le test d'architecture SHALL compter comme dépendance entre packages toute référence pleinement qualifiée `com.nexus.<package>.<Type>` du code de production du cœur, importée ou non, pour le graphe des cycles comme pour les règles de sens.

#### Scenario: Cycle par nom pleinement qualifié
- **GIVEN** une classe de `com.nexus.ranking` qui référence `com.nexus.search.SearchService` sans import
- **WHEN** le test d'architecture analyse ce code
- **THEN** il échoue et nomme les packages du cycle

#### Scenario: Remontée depuis project par nom pleinement qualifié
- **GIVEN** une classe de `com.nexus.project` qui référence `com.nexus.search.SearchService` sans import
- **WHEN** le test d'architecture analyse ce code
- **THEN** la règle « Le package project est une feuille » échoue en nommant la classe

#### Scenario: Graphe courant
- **WHEN** le test d'architecture analyse le code de production du cœur avec les références qualifiées
- **THEN** il ne trouve aucun cycle et aucune violation des règles de sens

### Requirement: Les dépendances entre packages du cœur suivent une matrice d'autorisations complète
Le test d'architecture SHALL associer chaque package de production du cœur à l'ensemble fermé des packages `com.nexus` qu'il peut référencer, et SHALL échouer sur toute référence, importée ou pleinement qualifiée, hors de cet ensemble, en nommant la règle, la classe et le type référencé. Un package de production absent de la matrice SHALL faire échouer le test.

#### Scenario: Dépendance non autorisée
- **GIVEN** une classe de `com.nexus.context` qui importe un type de `com.nexus.persistence.sqlite`
- **WHEN** le test d'architecture analyse ce code
- **THEN** il échoue en nommant la règle de `com.nexus.context`, la classe et le type importé

#### Scenario: Référence pleinement qualifiée non autorisée
- **GIVEN** une classe de `com.nexus.exposure` qui référence `com.nexus.search.lucene.LuceneSearchIndex` sans import
- **WHEN** le test d'architecture analyse ce code
- **THEN** il échoue sur la règle de `com.nexus.exposure` en nommant la classe

#### Scenario: Package non classé
- **GIVEN** une classe d'un package `com.nexus` qui ne figure pas dans la matrice
- **WHEN** le test d'architecture analyse ce code
- **THEN** il échoue en nommant ce package comme absent de la matrice

#### Scenario: Graphe courant
- **WHEN** le test d'architecture analyse le code de production du cœur
- **THEN** il ne trouve aucune référence hors matrice et aucun package non classé

### Requirement: Chaque règle de la matrice a une fixture négative
Chaque entrée de la matrice d'autorisations SHALL être accompagnée d'une fixture négative, sources en répertoire temporaire, qui fait échouer le test d'architecture sur cette entrée et sur aucune autre.

#### Scenario: Fixture par règle
- **WHEN** la suite par défaut exécute les fixtures négatives
- **THEN** chaque fixture échoue sur la règle qu'elle vise, et seulement sur elle

#### Scenario: Règle sans fixture
- **GIVEN** une entrée ajoutée à la matrice sans fixture négative
- **WHEN** le test d'architecture s'exécute
- **THEN** il échoue en nommant l'entrée sans fixture

### Requirement: Les adaptateurs techniques du cœur ne sont référencés que par la composition
Les packages `com.nexus.persistence.sqlite`, `com.nexus.search.lucene`, `com.nexus.search.semantic.lucene`, `com.nexus.search.semantic.ollama`, `com.nexus.index.jdt`, `com.nexus.index.scip` et `com.nexus.index.minos` SHALL n'être référencés que par `com.nexus.application`, ou par un autre package de cette liste quand la matrice l'autorise nommément.

#### Scenario: Adaptateur Lucene référencé par l'exposition
- **WHEN** une classe de `com.nexus.exposure` importe un type de `com.nexus.search.lucene`
- **THEN** le test d'architecture échoue sur la règle de `com.nexus.exposure`

#### Scenario: Adaptateur SQLite référencé par le contexte
- **WHEN** une classe de `com.nexus.context` importe un type de `com.nexus.persistence.sqlite`
- **THEN** le test d'architecture échoue sur la règle de `com.nexus.context`

### Requirement: Aucun package du cœur ne dépend des points d'entrée
Les packages du cœur autres que `com.nexus.cli` SHALL NOT référencer `com.nexus.cli`, et seul `com.nexus.cli` SHALL référencer `com.nexus.application` hors de ce package lui-même.

#### Scenario: Remontée vers la CLI
- **WHEN** une classe de `com.nexus.search` importe un type de `com.nexus.cli`
- **THEN** le test d'architecture échoue sur la règle de `com.nexus.search`

#### Scenario: Remontée vers la composition
- **WHEN** une classe de `com.nexus.index.service` importe un type de `com.nexus.application`
- **THEN** le test d'architecture échoue sur la règle de `com.nexus.index.service`

#### Scenario: Point d'entrée CLI
- **WHEN** le test d'architecture contrôle `com.nexus.cli`
- **THEN** ses références à `com.nexus.application` sont autorisées

### Requirement: La politique d'exclusion de fichiers est hors du package de scan d'indexation
Le type qui évalue les règles d'exclusion de type gitignore SHALL résider hors de `com.nexus.index.scan`, dans un package qui ne référence, dans `com.nexus`, que des packages de fondation ; les packages `com.nexus.context.source` et ses sous-packages SHALL NOT référencer `com.nexus.index.scan`.

#### Scenario: Imports des sources de contexte
- **WHEN** le test d'architecture contrôle `com.nexus.context.source.instruction` et `com.nexus.context.source.skill`
- **THEN** aucune référence ne désigne `com.nexus.index.scan`

#### Scenario: Exclusions inchangées
- **GIVEN** un projet qui porte un `.gitignore`, un `.nexusignore` et un répertoire exclu par défaut
- **WHEN** le projet est scanné pour l'indexation et que ses instructions et skills sont découverts
- **THEN** les fichiers exclus sont les mêmes qu'avant le déplacement, pour le scan comme pour la découverte

### Requirement: Le package du modèle d'index ne porte ni verrou ni exécution de tâches
Le package `com.nexus.index` SHALL NOT contenir le gestionnaire de verrou de projet, la jauge de capacité d'indexation ni l'exécuteur de tâches externes, et l'exécuteur de tâches externes SHALL NOT être un type public.

#### Scenario: Contenu du package index
- **WHEN** on liste les types de `com.nexus.index`
- **THEN** aucun ne verrouille un fichier, ne limite la concurrence d'indexation ni ne lance de thread

#### Scenario: Visibilité de l'exécuteur
- **WHEN** une classe hors du package de l'exécuteur de tâches externes tente de l'utiliser
- **THEN** la compilation échoue

#### Scenario: Verrouillage inchangé
- **WHEN** deux indexations du même projet sont demandées en même temps, dans un processus ou dans deux
- **THEN** la seconde est refusée avec le même diagnostic qu'avant le déplacement

### Requirement: Une recherche sémantique désactivée est une implémentation sans effet du port
Quand la recherche sémantique est désactivée, la façade applicative SHALL recevoir une implémentation sans effet du port d'index sémantique, jamais `null`, et l'état « recherche sémantique activée » SHALL être dérivé de cette seule implémentation ou de la configuration, sans second champ à synchroniser.

#### Scenario: Composition sans recherche sémantique
- **GIVEN** une configuration où la recherche sémantique est désactivée
- **WHEN** l'application est créée, interrogée sur sa disponibilité puis fermée
- **THEN** la disponibilité rapporte la recherche sémantique désactivée et la fermeture réussit
- **AND** aucun champ de la façade ne vaut `null`

#### Scenario: Composition avec recherche sémantique
- **GIVEN** une configuration où la recherche sémantique est activée
- **WHEN** l'application est créée et interrogée sur sa disponibilité
- **THEN** la disponibilité rapporte la recherche sémantique activée, comme avant le changement

### Requirement: Le code de production n'expose pas de commodité réservée aux tests
Le code de production du cœur SHALL NOT exposer publiquement de fabrique de verrou limité au processus, de conversion `RepositoryPath` depuis un `Path` ni de test de lien symbolique sur un chemin candidat de `ProjectPathGuard` sans appelant de production ; un test qui en a besoin SHALL les obtenir d'une fabrique de test.

#### Scenario: Verrou limité au processus
- **WHEN** on cherche dans `core/src/main` une méthode publique qui renvoie un gestionnaire de verrou sans `NEXUS_HOME`
- **THEN** il n'y en a aucune, et les tests l'obtiennent de la fabrique de test du service d'indexation

#### Scenario: Méthodes de chemins
- **WHEN** une classe de production hors de leur package appelle `RepositoryPath.fromPath` ou `ProjectPathGuard.containsSymbolicLink`
- **THEN** la compilation échoue, ou la méthode n'existe plus

### Requirement: Les méthodes du cœur restent sous 80 lignes hors baseline décroissante
Le test d'architecture SHALL mesurer chaque méthode et constructeur du code de production du cœur, de sa déclaration à son accolade fermante incluse. SHALL faire échouer le test : une méthode de 80 lignes ou plus absente de la baseline versionnée ; une entrée qui n'atteint plus 80 lignes ou n'existe plus ; une entrée dont la longueur mesurée diffère de la longueur enregistrée ; une baseline de plus de trois entrées. Le seuil de 80 vient du sprint 7 de l'audit du 16/11/2026.

#### Scenario: Nouvelle méthode longue
- **GIVEN** une méthode du code de production du cœur absente de la baseline
- **WHEN** une modification la porte à 80 lignes ou plus
- **THEN** le test d'architecture échoue et nomme la classe, la méthode, sa ligne de déclaration et sa longueur
- **AND** la baseline versionnée n'est pas modifiée par le test

#### Scenario: Méthode découpée sans mise à jour de la baseline
- **GIVEN** une méthode listée dans la baseline
- **WHEN** une modification la ramène sous 80 lignes, la renomme ou la supprime sans retirer l'entrée
- **THEN** le test d'architecture échoue et demande de retirer l'entrée

#### Scenario: Méthodes visées par le sprint 7
- **WHEN** le test d'architecture s'exécute sur le code de production du cœur
- **THEN** `LocalGitContextSourceProvider.discover`, `SemanticHybridContextRanker.rank` et `ScipSnapshotMapper.importDocument` mesurent moins de 80 lignes
- **AND** aucune des trois ne figure dans la baseline

#### Scenario: Corps d'un record
- **GIVEN** une déclaration de record de plus de 80 lignes dont chaque méthode mesure moins de 80 lignes
- **WHEN** le test d'architecture s'exécute
- **THEN** il ne signale pas ce record

#### Scenario: Méthode de la baseline à sa longueur enregistrée
- **GIVEN** une méthode enregistrée à `N` lignes et mesurée à `N` lignes
- **WHEN** le test d'architecture s'exécute
- **THEN** il ne signale pas cette méthode

#### Scenario: Méthode de la baseline qui grossit
- **GIVEN** une méthode enregistrée à `N` lignes et mesurée à `N + 1` lignes
- **WHEN** le test d'architecture s'exécute
- **THEN** il échoue et donne la méthode, `N` et `N + 1`

#### Scenario: Méthode de la baseline qui raccourcit
- **GIVEN** une méthode enregistrée à `N` lignes, mesurée à `N - 1` lignes et encore à 80 lignes ou plus
- **WHEN** le test d'architecture s'exécute
- **THEN** il échoue et demande d'enregistrer `N - 1`

#### Scenario: Scan sorti de la baseline
- **WHEN** le test d'architecture s'exécute sur le code de production du cœur
- **THEN** aucune méthode de `ProjectScanner` n'atteint 80 lignes ni ne figure dans la baseline, qui compte trois entrées au plus

### Requirement: La redaction des secrets forme un package fermé
Les classes qui détectent et masquent les secrets SHALL être dans `com.nexus.security.redaction`. Ce package SHALL NOT référencer un autre package `com.nexus` que `com.nexus.paths`, et SHALL n'exposer publiquement que le redacteur, le texte redigé marqué et l'erreur de secret trop long.

#### Scenario: Dépendance sortante
- **GIVEN** une classe de `com.nexus.security.redaction` qui référence `com.nexus.config.NexusConfiguration`
- **WHEN** le test d'architecture analyse ce code
- **THEN** il échoue en nommant la règle de `com.nexus.security.redaction`, la classe et le type

#### Scenario: Scanner interne
- **WHEN** une classe hors du package référence `SecretAssignmentScanner`
- **THEN** la compilation échoue

#### Scenario: Déplacement sans effet
- **WHEN** les tests de redaction s'exécutent après le déplacement, avec leurs valeurs attendues inchangées
- **THEN** ils réussissent
- **AND** `SensitiveContentRedactor.POLICY_VERSION` est la même qu'avant le déplacement

### Requirement: Les services du cœur n'ont qu'un constructeur public
Le constructeur de contexte, le contexte et la recherche fédérés, la recherche, la recherche et l'indexation sémantiques, le scanner de projet, l'importeur MINOS et le fournisseur JDT LS SHALL exposer un seul constructeur public, celui de la composition. Ce constructeur SHALL refuser une dépendance obligatoire nulle ; un test qui veut des valeurs par défaut SHALL les obtenir d'une fabrique de test.

#### Scenario: Constructeur ajouté pour un test
- **GIVEN** un second constructeur public ajouté à `SearchService`
- **WHEN** la suite par défaut s'exécute
- **THEN** elle échoue en nommant `SearchService`

#### Scenario: Dépôt d'index absent
- **WHEN** `SemanticSearchStrategy` est construit sans dépôt d'index
- **THEN** la construction échoue en nommant la dépendance absente
- **AND** aucune recherche sémantique ne s'exécute sans contrôle de provenance

#### Scenario: Composition de production
- **WHEN** `NexusApplicationFactory` construit l'application
- **THEN** les neuf classes sont construites et la recherche répond
