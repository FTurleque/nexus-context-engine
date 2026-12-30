# Spec Delta

## ADDED Requirements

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
