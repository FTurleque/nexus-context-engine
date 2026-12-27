# Spec Delta

## ADDED Requirements

### Requirement: Le profil ci plafonne le travail d'un graphe riche en appels
Le benchmark d'échelle SHALL mesurer, dans son profil `ci`, les deux sauts du voisinage d'un contrat très implémenté dont les implémentations s'appellent. Il SHALL compter les pas de la machine virtuelle SQLite et échouer quand un compte dépasse son plafond versionné, en affichant le saut, le compte et le plafond.

#### Scenario: Compte égal au plafond
- **GIVEN** un rapport dont le compte de pas du second saut vaut exactement le plafond
- **WHEN** `scripts/verify-scale-budgets.py` lit ce rapport
- **THEN** le contrôle passe

#### Scenario: Compte au-dessus du plafond
- **GIVEN** un rapport dont le compte de pas du second saut vaut le plafond plus un
- **WHEN** `scripts/verify-scale-budgets.py` lit ce rapport
- **THEN** le contrôle échoue en nommant le saut, le compte et le plafond

#### Scenario: Rapport du graphe d'appels absent
- **GIVEN** un run dont le rapport du graphe d'appels est absent ou sans compteur
- **WHEN** la vérification s'exécute
- **THEN** elle échoue en nommant le rapport ou le champ manquant

### Requirement: Le profil ci compte les segments vectorisés de fichiers longs
Le benchmark d'échelle SHALL indexer, dans son profil `ci`, des fichiers à plusieurs segments avec un fournisseur d'embeddings factice, puis réindexer après la modification d'un seul fichier. Il SHALL échouer quand le nombre de segments envoyés diffère du nombre attendu du corpus, ou quand le nombre d'appels au fournisseur dépasse son plafond versionné.

#### Scenario: Première indexation
- **GIVEN** un corpus dont chaque fichier donne un nombre connu de segments, dont un fichier à la borne et un fichier un segment au-delà
- **WHEN** le corpus est indexé
- **THEN** le nombre de segments envoyés est la somme attendue
- **AND** le fichier au-delà de la borne n'envoie que le nombre de segments permis

#### Scenario: Réindexation d'un fichier modifié
- **GIVEN** ce corpus indexé, puis un seul fichier modifié
- **WHEN** le projet est réindexé
- **THEN** seuls les segments de ce fichier sont envoyés au fournisseur

#### Scenario: Un segment de trop
- **GIVEN** un rapport dont le nombre de segments envoyés dépasse d'une unité le nombre attendu
- **WHEN** `scripts/verify-scale-budgets.py` lit ce rapport
- **THEN** le contrôle échoue en affichant les deux nombres
