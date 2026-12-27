## MODIFIED Requirements

### Requirement: Le découpage d'un fichier en fenêtres de contexte est exécuté par la suite par défaut
Le choix des termes de la requête, l'ouverture des fenêtres et la fusion des fenêtres voisines d'un fichier au-dessus du seuil plein SHALL être exécutés par au moins un test de la suite par défaut du module `core`. Une régression de l'un de ces trois comportements SHALL faire échouer au moins un test.

#### Scenario: Couverture des trois méthodes
- **WHEN** on lit les lignes de `QueryWindowSelector` dans le `jacoco.xml` de `core` après `./mvnw clean install`
- **THEN** le choix des termes, l'ouverture des fenêtres et leur fusion ont chacun au moins une ligne couverte

#### Scenario: Régression de la fusion
- **GIVEN** une modification du découpage qui ne fusionne plus deux fenêtres contiguës
- **WHEN** la suite par défaut du core s'exécute
- **THEN** au moins un test échoue
