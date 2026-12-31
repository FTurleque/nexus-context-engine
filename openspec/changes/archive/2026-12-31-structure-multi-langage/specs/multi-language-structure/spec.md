# Spec Delta

## Purpose

Définit l'extraction embarquée de symboles pour les langages autres que Java : quels fichiers en reçoivent, sous quelles bornes, ce qui se passe quand l'analyse échoue, et les garanties d'isolation du moteur d'analyse.
Documentation durable : docs/developer/multi-language.md#openspec-multi-language-structure

## ADDED Requirements

### Requirement: Un fichier d'un langage doté d'une grammaire produit des symboles
Un fichier indexé dont le langage figure dans la liste fermée des langages dotés d'une grammaire SHALL produire un symbole par définition de type et par définition de fonction ou de méthode, avec son nom, son genre, sa plage de lignes et la provenance `tree-sitter`.

#### Scenario: Classe et fonction Python
- **GIVEN** un fichier `billing/invoice.py` qui définit la classe `Invoice`, sa méthode `total` et la fonction `load_invoice`
- **WHEN** le projet est indexé
- **THEN** trois symboles sont enregistrés pour ce fichier : `Invoice` de genre classe, `total` et `load_invoice` de genre méthode
- **AND** chacun porte la plage de lignes de sa définition et la provenance `tree-sitter`

#### Scenario: Symbole trouvé par la recherche de symboles
- **GIVEN** le projet précédent, indexé
- **WHEN** une recherche de symboles reçoit `load_invoice`
- **THEN** le symbole `load_invoice` du fichier `billing/invoice.py` figure dans les résultats

#### Scenario: Fragment symbolique en contexte
- **GIVEN** le même projet et un fichier `billing/invoice.py` au-dessus du seuil plein
- **WHEN** un contexte est construit pour la requête `load_invoice`
- **THEN** le contexte contient un fragment de ce fichier qui couvre la définition de `load_invoice`

### Requirement: Java reste analysé par l'analyseur embarqué existant
Un fichier `.java` SHALL être analysé par l'analyseur Java embarqué existant et SHALL NOT recevoir de symbole de provenance `tree-sitter`.

#### Scenario: Fichier Java
- **GIVEN** un fichier `Order.java` qui définit la classe `Order`
- **WHEN** le projet est indexé
- **THEN** le symbole `Order` est enregistré une seule fois, avec la provenance de l'analyseur Java embarqué

### Requirement: Un langage sans grammaire ne reçoit aucun symbole
Un fichier dont le langage ne figure pas dans la liste des langages dotés d'une grammaire SHALL NOT recevoir de symbole de l'analyse embarquée, et SHALL rester indexé au niveau lexical.

#### Scenario: Langage générique
- **GIVEN** un fichier `notes.xyz` de langage `text` qui contient la ligne `function demo()`
- **WHEN** le projet est indexé
- **THEN** aucun symbole n'est enregistré pour ce fichier
- **AND** le fichier figure dans les résultats d'une recherche lexicale sur `demo`

### Requirement: Un fichier syntaxiquement invalide n'échoue pas l'indexation
L'analyse d'un fichier dont le contenu n'est pas valide dans son langage SHALL NOT faire échouer l'indexation du projet ; le fichier SHALL rester indexé au niveau lexical.

#### Scenario: Fichier tronqué
- **GIVEN** un fichier `broken.py` qui se termine au milieu d'une définition de fonction
- **WHEN** le projet est indexé
- **THEN** l'indexation réussit et le projet est `READY`
- **AND** `broken.py` figure dans les résultats d'une recherche lexicale sur un de ses termes

### Requirement: L'analyse structurelle d'un fichier est bornée en cardinalité
Un fichier dont l'analyse produirait plus de symboles que la borne par fichier de la politique d'analyse SHALL être indexé au niveau lexical seulement, sans aucun symbole, avec un diagnostic public qui nomme le chemin et la borne.

#### Scenario: À la borne
- **GIVEN** une borne de `N` symboles par fichier et un fichier qui définit exactement `N` fonctions
- **WHEN** le projet est indexé
- **THEN** `N` symboles sont enregistrés pour ce fichier

#### Scenario: Au-delà de la borne
- **GIVEN** la même borne et un fichier qui définit `N + 1` fonctions
- **WHEN** le projet est indexé
- **THEN** aucun symbole n'est enregistré pour ce fichier
- **AND** le rapport d'indexation contient un diagnostic qui nomme le chemin et la borne `N`
- **AND** le fichier reste cherchable par la recherche lexicale

### Requirement: L'analyse structurelle d'un fichier est bornée en durée
L'analyse d'un fichier qui dépasse le délai d'analyse par fichier configuré SHALL être interrompue ; le fichier SHALL être indexé au niveau lexical seulement, avec un diagnostic public qui nomme le chemin, et l'indexation SHALL se poursuivre avec les fichiers suivants.

#### Scenario: Analyse trop longue
- **GIVEN** un délai d'analyse par fichier `D` et un fichier dont l'analyse ne se termine pas avant `D`
- **WHEN** le projet est indexé
- **THEN** aucun symbole n'est enregistré pour ce fichier et le rapport contient un diagnostic de délai dépassé pour ce chemin
- **AND** les fichiers suivants sont analysés et le projet est `READY`

### Requirement: Un échec du moteur sur un fichier n'affecte pas les suivants
Quand le moteur d'analyse échoue sur un fichier, l'instance utilisée SHALL être écartée, le fichier SHALL être indexé au niveau lexical avec un diagnostic public, et les fichiers suivants SHALL être analysés par une instance saine.

#### Scenario: Échec isolé
- **GIVEN** trois fichiers Python dont l'analyse du deuxième fait échouer le moteur
- **WHEN** le projet est indexé
- **THEN** le premier et le troisième ont leurs symboles, le deuxième n'en a aucun
- **AND** le rapport contient un diagnostic pour le deuxième, sans trace d'exécution ni chemin absolu

### Requirement: Les statistiques d'index donnent le nombre de symboles par langage
La sortie de `inspect` SHALL donner le nombre de symboles par langage, trié par identifiant de langage, avec les mêmes clés sur la CLI en JSON et sur REST ; un langage indexé sans symbole SHALL y figurer avec la valeur 0.

#### Scenario: Projet à deux niveaux
- **GIVEN** un projet indexé d'un fichier Python qui définit deux fonctions et d'un fichier `text`
- **WHEN** `inspect` est demandé en JSON par la CLI et par REST
- **THEN** les deux sorties donnent `python` 2 et `text` 0

### Requirement: Le moteur d'analyse n'embarque aucun code natif et ne reçoit que le contenu
Les artefacts livrés SHALL NOT contenir de bibliothèque native pour l'analyse structurelle, et le moteur SHALL exécuter le module de grammaires sans lui accorder d'accès au système de fichiers, au réseau ni aux variables d'environnement : le module ne reçoit que le contenu du fichier à analyser.

#### Scenario: Contenu du JAR autonome
- **WHEN** le JAR autonome de la CLI est construit
- **THEN** il ne contient aucun fichier `.so`, `.dll`, `.dylib` ni `.jnilib` apporté par le moteur d'analyse

#### Scenario: Capacités accordées au module
- **WHEN** le moteur instancie le module de grammaires
- **THEN** aucun répertoire, aucune socket et aucune variable d'environnement ne lui sont accordés

#### Scenario: Tentative d'accès par le module
- **GIVEN** un module de test qui tente d'ouvrir un fichier de l'hôte
- **WHEN** le moteur l'exécute avec la configuration de production
- **THEN** l'appel échoue dans le module et aucun fichier de l'hôte n'est ouvert

### Requirement: Le module de grammaires embarqué correspond à l'empreinte versionnée
Le build SHALL comparer l'empreinte SHA-256 du module de grammaires embarqué à l'ancre versionnée du dépôt et échouer si elles diffèrent.

#### Scenario: Empreinte conforme
- **GIVEN** un module de grammaires dont l'empreinte est celle de l'ancre versionnée
- **WHEN** le build s'exécute
- **THEN** le contrôle d'intégrité réussit

#### Scenario: Module modifié
- **GIVEN** un module de grammaires dont un octet diffère
- **WHEN** le build s'exécute
- **THEN** le build échoue en nommant le module et les deux empreintes
