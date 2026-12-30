## ADDED Requirements

### Requirement: Les marketplaces de plugins du dépôt sont épinglés par commit
Chaque marketplace déclaré dans `extraKnownMarketplaces` de `.claude/settings.json` SHALL porter un `ref` égal au SHA complet, en minuscules, d'un commit relu. Chaque plugin activé SHALL désigner un marketplace déclaré dans ce fichier. Un contrat exécuté par la CI SHALL échouer en nommant l'entrée fautive.

#### Scenario: Marketplaces épinglés
- **WHEN** le contrat lit `.claude/settings.json` et que chaque `ref` est un SHA de 40 caractères hexadécimaux minuscules
- **THEN** il passe

#### Scenario: Référence mobile
- **GIVEN** un marketplace sans `ref`, ou dont le `ref` est une branche, un tag ou un SHA abrégé
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le marketplace

#### Scenario: Plugin sans marketplace déclaré
- **GIVEN** un plugin activé dont le marketplace n'est pas dans `extraKnownMarketplaces`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant le plugin
