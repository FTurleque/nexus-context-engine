# semantic-search-qualification Specification

## Purpose
Définit quand et sur quel corpus la qualification sémantique réelle (Ollama local, modèle épinglé) s'exécute, pour qu'elle termine et produise une mesure sur `main`.
Documentation durable : docs/developer/semantic-search.md#openspec-semantic-search-qualification

## Requirements

### Requirement: Une PR exécute un corpus réduit borné
Sur une pull request, la qualification sémantique réelle SHALL exécuter un sous-ensemble représentatif du corpus, avec un `timeout-minutes` inférieur ou égal à 45, et SHALL appliquer les mêmes seuils `recallAt3`, `hitAt3` et `mrrAt3` que le corpus complet.

#### Scenario: PR touchant la recherche sémantique
- **WHEN** une PR vers `main` modifie `core/src/main/java/com/nexus/search/semantic/**`
- **THEN** le job exécute le corpus réduit, avec un timeout de 45 minutes au plus, et échoue si un seuil n'est pas atteint
- **AND** le rapport, les journaux et les fichiers texte du run sont conservés comme artefacts, même en cas d'échec

### Requirement: Le corpus complet s'exécute sur main
Le corpus complet SHALL s'exécuter sur `main` après la fusion d'un changement des chemins surveillés, et ce run SHALL NOT être annulé par un run ultérieur.

#### Scenario: Fusion sur main
- **GIVEN** une PR qui touche les chemins surveillés
- **WHEN** elle est fusionnée dans `main`
- **THEN** un run du corpus complet démarre sur le SHA de `main` et va jusqu'à son terme
- **AND** son groupe de concurrence est ce SHA : un push ultérieur sur `main` ne l'annule pas

#### Scenario: Rapport rattaché au SHA
- **WHEN** le run du corpus complet se termine
- **THEN** son rapport porte `snapshotCommit` égal au SHA de `main` qualifié
- **AND** le run échoue si le `snapshotCommit` du rapport diffère du SHA attendu

### Requirement: Le rôle de la qualification dans la release est explicite
`release.yml` SHALL refléter la décision de l'ADR qui complète ADR-0014 : soit le job de publication dépend d'une qualification sémantique réussie, soit `docs/developer/semantic-search.md` indique que la release ne l'exige pas.

#### Scenario: Lecture du workflow de release
- **WHEN** on lit les `needs` du job `publish` de `release.yml` et `docs/developer/semantic-search.md`
- **THEN** l'un des deux exprime la règle de l'ADR, sans contradiction avec l'autre

### Requirement: Le corpus complet laisse de côté les sources de contrôle
Le corpus complet SHALL exclure les règles exécutables des ADR (`*.rules.ts`) et les contrats de CI (`*_contracts.py`), comme il exclut les documents datés, les documents de livraison et les sources de test. Il SHALL conserver chaque chemin jugé pertinent par une requête.

#### Scenario: Règle d'un ADR
- **GIVEN** un ADR en vigueur `docs/architecture/adr/BE-0072-….md` et sa règle `BE-0072-….rules.ts`
- **WHEN** le corpus complet est constitué
- **THEN** il contient l'ADR et ne contient pas sa règle

#### Scenario: Contrat de CI
- **GIVEN** `scripts/release/docker_contracts.py` et `scripts/release/workflow_hygiene.py`
- **WHEN** le corpus complet est constitué
- **THEN** il ne contient pas le premier et contient le second

#### Scenario: Chemin pertinent exclu
- **GIVEN** une exclusion qui retire un chemin jugé pertinent par une requête
- **WHEN** le build vérifie le corpus complet du dépôt
- **THEN** il échoue en nommant ce chemin

### Requirement: Le volume du corpus complet est borné et sa marge affichée à chaque build
Le build SHALL échouer quand le texte embarqué du corpus complet dépasse 2 900 000 caractères, au plus 12 000 par fichier. Il SHALL afficher le volume, le plafond et la marge restante, en caractères et en pourcentage, que le contrôle réussisse ou non.

#### Scenario: Volume au plafond
- **GIVEN** un corpus complet de 2 900 000 caractères
- **WHEN** le build contrôle son volume
- **THEN** le contrôle réussit et la marge affichée est de 0 caractère

#### Scenario: Volume au-dessus du plafond
- **GIVEN** un corpus complet de 2 900 001 caractères
- **WHEN** le build contrôle son volume
- **THEN** il échoue avec un message qui donne le volume, le plafond et le dépassement

#### Scenario: Marge visible sur un build vert
- **WHEN** le build contrôle le corpus complet du dépôt et que le volume tient sous le plafond
- **THEN** la sortie du build contient une ligne avec le volume, le plafond et la marge

### Requirement: Les sujets traités tard dans un fichier se mesurent à la demande
Le banc sémantique réel SHALL offrir un jeu de requêtes dont chaque réponse commence après le 12 000e caractère de son fichier, choisi par une propriété et mesurable à un nombre de segments donné. Sans cette propriété, la qualification SHALL garder ses requêtes, son segment unique par fichier et ses seuils. Ce jeu SHALL NOT entrer dans la qualification de PR, de `main` ou de release.

#### Scenario: Mesure à la demande
- **GIVEN** le corpus `pr` et le jeu de requêtes tardives demandé
- **WHEN** le banc s'exécute à un segment, puis à 32 segments par fichier
- **THEN** chaque rapport nomme le jeu de requêtes, le nombre de segments par fichier et les métriques

#### Scenario: Qualification sans propriété
- **WHEN** `semantic-search-qualification.yml` exécute la qualification
- **THEN** le rapport porte les requêtes d'origine et un segment par fichier

#### Scenario: Passage remonté dans la fenêtre
- **GIVEN** une requête tardive dont le passage témoin commence au 12 000e caractère ou avant
- **WHEN** le build par défaut contrôle le jeu de requêtes tardives
- **THEN** le test échoue en nommant le fichier et la position du passage
- **AND** il passe quand le passage commence au 12 001e caractère

#### Scenario: Jeu inconnu
- **WHEN** la propriété nomme un jeu de requêtes qui n'existe pas
- **THEN** le banc échoue avant toute indexation en citant les valeurs admises
