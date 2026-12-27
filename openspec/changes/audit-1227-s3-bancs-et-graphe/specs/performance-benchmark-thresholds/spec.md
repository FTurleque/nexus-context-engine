# Spec Delta

## MODIFIED Requirements

### Requirement: Le débit de redaction est mesuré quand la redaction change
Un workflow SHALL exécuter le banc de débit de redaction sur toute PR vers `main` qui modifie un fichier sous `core/src/main/java/com/nexus/security/`, sur demande manuelle et sur appel du workflow de release, et sur une image de runner versionnée, et SHALL conserver le rapport JSON du banc comme artefact du run.

#### Scenario: PR qui modifie le redacteur
- **WHEN** une PR vers `main` modifie `core/src/main/java/com/nexus/security/SensitiveContentRedactor.java`
- **THEN** le workflow exécute `RedactionThroughputBenchmarkTest`, nommé dans un `-Dtest=`
- **AND** le rapport `redaction-throughput-benchmark.json` est attaché au run

#### Scenario: PR hors du paquet security
- **WHEN** une PR ne modifie que de la documentation
- **THEN** le banc de débit de redaction n'est pas exécuté par ce workflow

#### Scenario: Appel par la release
- **WHEN** `release.yml` appelle ce workflow pour un tag de version
- **THEN** le banc s'exécute sur le commit du tag et son rapport est attaché au run de release

### Requirement: Le pic de heap de l'indexation est mesuré par un job planifié et seuillé
Un job planifié, aussi déclenchable à la main, appelé par la release et lancé sur toute PR vers `main` qui modifie l'indexation, la recherche, la redaction ou la persistance SQLite, SHALL exécuter le banc de pic de heap d'un rebuild complet sur une image de runner versionnée, SHALL conserver son rapport JSON comme artefact, et SHALL échouer, en affichant la mesure et le seuil, quand le pic retenu dépasse le seuil versionné dans le dépôt.

#### Scenario: Run planifié dans le seuil
- **WHEN** le job planifié exécute `IndexingHeapPeakBenchmarkTest`, nommé dans un `-Dtest=`, et que le pic retenu respecte le seuil
- **THEN** le job réussit et affiche le pic retenu et le seuil
- **AND** le rapport `indexing-heap-benchmark.json` est attaché au run

#### Scenario: Rétention qui croît
- **GIVEN** un rapport dont le pic retenu dépasse le seuil versionné
- **WHEN** l'étape de vérification s'exécute
- **THEN** le job échoue avec un message qui nomme le pic retenu, le nombre de fichiers et le seuil

#### Scenario: PR d'indexation
- **WHEN** une PR vers `main` modifie un fichier sous `core/src/main/java/com/nexus/index/`
- **THEN** le banc de pic de heap s'exécute sur le commit de tête de la PR

#### Scenario: PR de documentation
- **WHEN** une PR ne modifie que de la documentation
- **THEN** le banc de pic de heap n'est pas exécuté par ce workflow

## ADDED Requirements

### Requirement: Les bancs du scanner et de la redaction couvrent les fichiers hors Java
Le banc du scanner et le banc de redaction SHALL mesurer aussi un corpus de fichiers YAML, JSON, Markdown et de scripts. Le banc du scanner SHALL échouer si un fichier généré n'est pas retenu. Le banc de redaction SHALL échouer si le nombre de valeurs factices masquées diffère du nombre semé, ou si un corpus passe sous son plancher de débit versionné.

#### Scenario: Corpus mixte retenu en entier
- **GIVEN** un corpus généré à parts égales de fichiers YAML, JSON, Markdown et de scripts
- **WHEN** le banc du scanner l'analyse
- **THEN** le rapport donne, par type, un nombre de fichiers retenus égal au nombre généré

#### Scenario: Fichier manquant
- **GIVEN** un rapport où un type compte un fichier retenu de moins que le nombre généré
- **WHEN** `scripts/verify-benchmark-thresholds.py scanner` lit ce rapport
- **THEN** le contrôle échoue en nommant le type et les deux nombres

#### Scenario: Valeur factice non masquée
- **GIVEN** un rapport où un corpus de redaction compte une valeur masquée de moins que le nombre semé
- **WHEN** `scripts/verify-benchmark-thresholds.py redaction` lit ce rapport
- **THEN** le contrôle échoue en nommant le corpus et les deux nombres

### Requirement: Le banc de redaction compare le coût de deux tailles
Le banc de débit de redaction SHALL mesurer, dans le même run, chaque motif hostile versionné à une taille puis au double, et la vérification SHALL échouer quand la durée du double atteint trois fois celle de la taille simple plus 200 ms, en nommant le motif et les deux durées.

#### Scenario: Coût proportionnel
- **GIVEN** un rapport où chaque motif coûte deux fois plus à la taille double
- **WHEN** `scripts/verify-benchmark-thresholds.py redaction` lit ce rapport
- **THEN** le contrôle passe

#### Scenario: Coût quadratique
- **GIVEN** un rapport où un motif passe de 1 000 ms à 4 000 ms
- **WHEN** `scripts/verify-benchmark-thresholds.py redaction` lit ce rapport
- **THEN** le contrôle échoue en nommant le motif et les deux durées

#### Scenario: Limite atteinte
- **GIVEN** un rapport où un motif passe de 1 000 ms à 3 200 ms, puis un autre où il passe à 3 199 ms
- **WHEN** `scripts/verify-benchmark-thresholds.py redaction` lit chaque rapport
- **THEN** le contrôle échoue pour le premier et passe pour le second
