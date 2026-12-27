# Spec Delta

## ADDED Requirements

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
