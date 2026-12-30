## ADDED Requirements

### Requirement: L'index développeur liste chaque page développeur
`docs/developer/README.md` SHALL contenir un lien vers chaque autre page Markdown de `docs/developer/`, et le contrat documentaire SHALL échouer en nommant chaque page absente.

#### Scenario: Index complet
- **WHEN** chaque page de `docs/developer/` a un lien dans l'index
- **THEN** le contrat passe

#### Scenario: Page oubliée
- **GIVEN** une page ajoutée à `docs/developer/` sans lien dans l'index
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la page

### Requirement: Une page de référence décrit chaque variable d'environnement lue par NEXUS
`docs/user/environment-variables.md` SHALL décrire chaque variable `NEXUS_*` lue par le code de production, avec son rôle, sa valeur par défaut et ses bornes, et nommer celles qui ne valent pas pour toutes les surfaces. Le contrat documentaire SHALL comparer les noms au code, et chaque valeur par défaut numérique à la constante citée par la page.

#### Scenario: Page conforme
- **WHEN** la page et le code ont les mêmes variables et les mêmes valeurs par défaut numériques
- **THEN** le contrat passe

#### Scenario: Variable non documentée
- **GIVEN** une variable lue par le code et absente de la page
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la variable

#### Scenario: Variable disparue
- **GIVEN** une variable décrite par la page et que le code ne lit plus
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la variable

#### Scenario: Valeur par défaut divergente
- **GIVEN** une valeur par défaut numérique différente de la constante citée
- **WHEN** le contrat s'exécute
- **THEN** il échoue en donnant la variable et les deux valeurs

### Requirement: Les valeurs techniques recopiées sont comparées à leur source
Le contrat documentaire SHALL lire dans leur source les seuils JaCoCo communs (`pom.xml`), la version OSV (`.github/workflows/osv-scanner.yml`) et le profil sémantique (`SemanticIndexingService`). Il SHALL échouer quand une page courante en donne une autre valeur, en nommant la page et les deux valeurs.

#### Scenario: Seuil de couverture divergent
- **GIVEN** `docs/architecture/quality/scenarios.md` qui annonce 70 % de lignes quand `pom.xml` fixe 0.65
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la page et les deux valeurs

#### Scenario: Version OSV divergente
- **GIVEN** une page qui annonce une version OSV autre que celle du workflow
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la page et les deux versions

#### Scenario: Profil sémantique recopié
- **GIVEN** une page courante, hors `semantic-search.md`, `secret-redaction.md` et `release-and-recovery.md` de `docs/developer/`, qui écrit un numéro de profil `content-vN`
- **WHEN** le contrat s'exécute
- **THEN** il échoue en demandant un renvoi vers `docs/developer/semantic-search.md`

### Requirement: Les vues d'architecture suivent la publication des index et le token local
`docs/architecture/arc42/06-vue-execution.md` SHALL montrer la publication des index dérivés avant celle de SQLite, comme `ProjectIndexingService`. `docs/architecture/arc42/03-contexte-perimetre.md` SHALL dire que REST exige un token en loopback, sauf `NEXUS_REST_TRUST_LOCAL=true`. Le contrat documentaire SHALL vérifier ces deux faits.

#### Scenario: Ordre inversé
- **GIVEN** une vue d'exécution qui montre SQLite publié avant Lucene
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la page

#### Scenario: Token présenté comme facultatif
- **GIVEN** une vue de contexte qui dit le token REST optionnel
- **WHEN** le contrat s'exécute
- **THEN** il échoue en nommant la page
