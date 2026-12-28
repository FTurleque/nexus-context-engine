# Spec Delta

## ADDED Requirements

### Requirement: Les images de base sont écrites en clair dans FROM
Chaque instruction `FROM` de `Dockerfile` et `Dockerfile.runtime` qui désigne une image externe SHALL porter son nom, son tag et son digest `sha256` en clair, sans variable. Un contrôle local SHALL échouer sur toute autre forme.

#### Scenario: Image passée par un ARG
- **GIVEN** un Dockerfile qui contient `FROM ${RUNTIME_IMAGE}`
- **WHEN** `bash .claude/scripts/contracts.sh` s'exécute
- **THEN** le contrat échoue en nommant le fichier et la ligne

#### Scenario: Digest absent
- **GIVEN** un Dockerfile qui contient `FROM eclipse-temurin:21.0.13.1_2-jre-ubi10-minimal`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le fichier, la ligne et le digest manquant

#### Scenario: Dockerfiles du dépôt
- **WHEN** le contrat s'exécute sur les deux Dockerfiles du dépôt
- **THEN** il accepte leurs trois images externes : une pour le build, deux pour l'exécution

### Requirement: Les deux Dockerfiles partent de l'image du Java déclaré
L'image d'exécution de `Dockerfile` et celle de `Dockerfile.runtime` SHALL être identiques, digest compris, et leur tag SHALL correspondre à la version Java déclarée dans `config/tool-integrity.properties`.

#### Scenario: Correspondance entre version et tag
- **GIVEN** une version déclarée `21.0.13.1+2-LTS`
- **WHEN** le contrat lit le tag `21.0.13.1_2-jre-ubi10-minimal`
- **THEN** il l'accepte

#### Scenario: Tag d'une autre version
- **GIVEN** une version déclarée `21.0.13.1+2-LTS` et un tag `21.0.12_8-jre-ubi10-minimal`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en donnant le fichier, le tag lu et la version attendue

#### Scenario: Un seul Dockerfile monté
- **GIVEN** deux Dockerfiles dont les images d'exécution diffèrent par leur tag ou leur digest
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant les deux fichiers
