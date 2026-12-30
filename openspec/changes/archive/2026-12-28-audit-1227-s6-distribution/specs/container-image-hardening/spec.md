## ADDED Requirements

### Requirement: Le compose officiel transmet les variables lues par NEXUS
Le compose officiel SHALL transmettre au conteneur chaque variable `NEXUS_*` lue par le code de production, ou le contrat du conteneur SHALL la nommer dans une liste d'exclusions avec sa raison. Une variable facultative que le compose ne fixe pas SHALL avoir une valeur vide par défaut, pour laisser NEXUS appliquer la sienne.

#### Scenario: Borne réglée dans le fichier .env
- **GIVEN** `NEXUS_MAX_INDEX_FILES=200000` dans `docker\.env`
- **WHEN** on lit la configuration rendue par `docker compose config`
- **THEN** le service `nexus` reçoit `NEXUS_MAX_INDEX_FILES` à `200000`

#### Scenario: Exception Ollama non réglée
- **GIVEN** aucune valeur pour `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA`
- **WHEN** on lit la configuration rendue par `docker compose config`
- **THEN** la variable est vide et NEXUS refuse une URL Ollama HTTP distante

#### Scenario: Variable oubliée
- **GIVEN** une variable `NEXUS_*` lue par le code, absente du compose et des exclusions
- **WHEN** le contrat du conteneur s'exécute
- **THEN** il échoue en nommant la variable

#### Scenario: Exclusion devenue inutile
- **GIVEN** une exclusion dont la variable n'est plus lue par le code, ou est transmise par le compose
- **WHEN** le contrat du conteneur s'exécute
- **THEN** il échoue en nommant l'exclusion à retirer
