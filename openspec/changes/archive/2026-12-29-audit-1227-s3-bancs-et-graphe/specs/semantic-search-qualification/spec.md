# Spec Delta

## ADDED Requirements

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
