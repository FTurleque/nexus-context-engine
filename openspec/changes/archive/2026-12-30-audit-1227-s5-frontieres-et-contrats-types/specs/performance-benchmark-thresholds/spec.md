# Spec Delta

## MODIFIED Requirements

### Requirement: Le débit de redaction est mesuré quand la redaction change
Un workflow SHALL exécuter le banc de débit de redaction sur toute PR vers `main` qui modifie un fichier sous `core/src/main/java/com/nexus/security/`, sur demande manuelle et sur appel du workflow de release, et sur une image de runner versionnée, et SHALL conserver le rapport JSON du banc comme artefact du run.

#### Scenario: PR qui modifie le redacteur
- **WHEN** une PR vers `main` modifie `core/src/main/java/com/nexus/security/redaction/SensitiveContentRedactor.java`
- **THEN** le workflow exécute `RedactionThroughputBenchmarkTest`, nommé dans un `-Dtest=`
- **AND** le rapport `redaction-throughput-benchmark.json` est attaché au run

#### Scenario: PR hors du paquet security
- **WHEN** une PR ne modifie que de la documentation
- **THEN** le banc de débit de redaction n'est pas exécuté par ce workflow

#### Scenario: Appel par la release
- **WHEN** `release.yml` appelle ce workflow pour un tag de version
- **THEN** le banc s'exécute sur le commit du tag et son rapport est attaché au run de release
