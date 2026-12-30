# Spec Delta

## ADDED Requirements

### Requirement: Un réglage invalide empêche le démarrage de l'adaptateur REST
Avec un réglage invalide, l'adaptateur REST SHALL NOT démarrer : il SHALL s'arrêter avec un message en français qui commence par « NEXUS REST ne démarre pas », SHALL NOT répéter la valeur d'une URL, un chemin ou un secret, et SHALL couper le message au premier emplacement qu'il désigne.

#### Scenario: Borne hors limites
- **GIVEN** une variable `NEXUS_*` hors de ses bornes
- **WHEN** l'adaptateur démarre
- **THEN** le démarrage échoue et le message nomme la variable

#### Scenario: URL illisible
- **GIVEN** une URL Ollama qui n'est pas une URI et contient un secret
- **WHEN** l'adaptateur démarre
- **THEN** le message ne contient ni l'URL ni le secret

#### Scenario: Chemin dans le message d'origine
- **GIVEN** une erreur de configuration ou un chemin illisible dont le message désigne un emplacement
- **WHEN** l'adaptateur démarre
- **THEN** ni le message ni la trace ne contiennent cet emplacement
