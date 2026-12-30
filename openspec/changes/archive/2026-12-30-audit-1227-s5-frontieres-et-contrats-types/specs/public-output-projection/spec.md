# Spec Delta

## MODIFIED Requirements

### Requirement: Les métadonnées de contexte suivent le contrat typé de la sortie publique
Les clés de `metadata` d'un contexte simple ou fédéré SHALL être fixées par des records de la sortie publique et comparées par le contrat de clés, sur la CLI en JSON, REST et MCP. Le cœur SHALL produire ces métadonnées dans un type fermé, sans correspondance par nom de clé ni valeur neutre pour une valeur absente. Les clés publiques et leur ordre lexicographique SHALL rester ceux d'avant le typage.

#### Scenario: Clé de métadonnée renommée
- **WHEN** une clé de `metadata` d'un contexte est renommée, retirée ou ajoutée dans le cœur sans que le record public change
- **THEN** la compilation ou un test de parité échoue

#### Scenario: Clés lues par le self-smoke
- **WHEN** un contexte simple est produit par la CLI en JSON
- **THEN** `metadata` contient `nativeSourcesDiscovered`, `gitEnabled`, `gitRepositoryAvailable`, `gitCommitsInspected`, `gitRelatedCommits`, `gitSelectedItems`, `skillsDiscovered`, `skillSelectedItems`, `skillResourcesDiscovered`, `skillsExecuted` et `reductionRatio`
- **AND** `scripts/self-smoke.ps1` réussit sans modification de ses accès à `metadata`

#### Scenario: Forme JSON inchangée
- **GIVEN** une fixture et une requête de contexte simple et de contexte fédéré
- **WHEN** les réponses sont produites avant et après le typage, sans `explain`
- **THEN** les clés de `metadata` et leur ordre sont identiques

#### Scenario: Valeurs redigées et filtrées
- **GIVEN** une métadonnée textuelle qui contient le chemin absolu de la racine du projet
- **WHEN** le contexte est produit sur un canal public
- **THEN** la valeur exposée ne contient pas ce chemin absolu

#### Scenario: JSON identique octet pour octet
- **GIVEN** un contexte simple et un contexte fédéré dont chaque métadonnée a une valeur fixe et non neutre, avec et sans cache Git
- **WHEN** ils sont projetés puis écrits en JSON
- **THEN** le JSON est identique, octet pour octet, à la référence enregistrée avant le typage

#### Scenario: Métadonnée non fournie par le cœur
- **WHEN** le code qui construit les métadonnées ne fournit pas l'une d'elles
- **THEN** la compilation échoue
