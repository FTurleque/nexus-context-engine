# Spec Delta

## Purpose

Définit les relations d'import entre fichiers d'un même projet pour les langages dotés d'une grammaire : ce qui est certain est enregistré, le reste ne l'est pas.
Documentation durable : docs/developer/multi-language.md#openspec-multi-language-import-relations

## ADDED Requirements

### Requirement: Un import résolu vers un seul fichier du projet crée une relation
Pour un langage couvert, un import dont la règle du langage désigne exactement un fichier indexé du même projet SHALL créer une relation `IMPORTS` du fichier porteur vers ce fichier, avec la provenance de l'analyse par grammaire. Plusieurs imports de la même cible SHALL créer une seule relation, et un fichier qui s'importe lui-même SHALL NOT en créer.

#### Scenario: Import d'un fichier voisin
- **GIVEN** un langage couvert, un fichier `src/a` qui importe par sa forme relative le fichier indexé `src/b`
- **WHEN** le projet est indexé
- **THEN** une relation `IMPORTS` relie `src/a` à `src/b`

#### Scenario: Même cible importée deux fois
- **GIVEN** un fichier qui importe deux noms du même fichier du projet, par deux déclarations
- **WHEN** le projet est indexé
- **THEN** une seule relation est enregistrée vers ce fichier

#### Scenario: Import de soi-même
- **GIVEN** un fichier dont un import désigne ce même fichier
- **WHEN** le projet est indexé
- **THEN** aucune relation n'est enregistrée pour cet import

### Requirement: Un import non résolu ne crée aucune relation
Un import qui ne désigne aucun fichier indexé du projet, ou dont la résolution demande une configuration, l'environnement ou l'exécution de code, SHALL NOT créer de relation. Une cible SHALL NOT être devinée d'après une ressemblance de nom.

#### Scenario: Bibliothèque externe
- **GIVEN** un fichier qui importe une bibliothèque externe et un fichier du projet
- **WHEN** le projet est indexé
- **THEN** la seule relation enregistrée est celle vers le fichier du projet

#### Scenario: Fichier de même nom ailleurs
- **GIVEN** un import relatif dont la cible n'existe pas, et un fichier de même nom dans un autre dossier
- **WHEN** le projet est indexé
- **THEN** aucune relation n'est enregistrée vers ce fichier

#### Scenario: Cible hors du projet
- **GIVEN** un import relatif qui remonte au-dessus de la racine du projet
- **WHEN** le projet est indexé
- **THEN** aucune relation n'est enregistrée et aucun fichier hors du projet n'est ouvert

#### Scenario: Cible exclue de l'index
- **GIVEN** un import vers un fichier que les règles d'exclusion écartent
- **WHEN** le projet est indexé
- **THEN** aucune relation n'est enregistrée vers ce fichier

### Requirement: Un import ambigu est signalé sans créer de relation
Un import que la règle du langage peut résoudre vers plusieurs fichiers indexés, sans ordre défini par ce langage, SHALL NOT créer de relation. Le rapport d'indexation SHALL donner, par langage, le nombre d'imports ambigus, dans un seul diagnostic par langage.

#### Scenario: Deux cibles possibles
- **GIVEN** un import qui peut désigner deux fichiers indexés, sans ordre défini par le langage
- **WHEN** le projet est indexé
- **THEN** aucune relation n'est enregistrée pour cet import
- **AND** le rapport contient un diagnostic qui nomme le langage et compte 1 import ambigu

#### Scenario: Ordre défini par le langage
- **GIVEN** un import qui peut désigner deux fichiers indexés, dont le langage fixe le premier
- **WHEN** le projet est indexé
- **THEN** la relation est enregistrée vers ce premier fichier, sans diagnostic

### Requirement: Aucune autre relation n'est déduite sans les types
L'analyse par grammaire SHALL NOT enregistrer de relation d'un genre autre que `IMPORTS`. Les appels, l'héritage et l'implémentation des langages autres que Java SHALL rester fournis par les imports externes et les fournisseurs optionnels.

#### Scenario: Appel d'une fonction importée
- **GIVEN** un fichier qui importe un fichier du projet et appelle une de ses fonctions
- **WHEN** le projet est indexé sans index externe
- **THEN** la relation `IMPORTS` est enregistrée et aucune relation `CALLS` ne l'est

### Requirement: Les imports d'un fichier sont bornés
Un fichier qui déclare plus d'imports que la borne de relations par fichier SHALL être indexé avec ses symboles et sans aucune relation d'import de l'analyse par grammaire. Un diagnostic SHALL nommer son chemin relatif et la borne, et le projet SHALL devenir `READY`.

#### Scenario: Imports à la borne
- **GIVEN** une borne de `R` relations et un fichier qui déclare `R` imports résolus vers `R` fichiers
- **WHEN** le projet est indexé
- **THEN** `R` relations sont enregistrées pour ce fichier

#### Scenario: Imports au-delà de la borne
- **GIVEN** la même borne et un fichier qui déclare `R + 1` imports
- **WHEN** le projet est indexé
- **THEN** ce fichier garde ses symboles et n'a aucune relation d'import
- **AND** le rapport contient un diagnostic avec son chemin relatif et `R`, et le projet est `READY`

### Requirement: Une indexation incrémentale donne les mêmes relations qu'une reconstruction
À contenu de projet identique, les relations d'import après une indexation incrémentale SHALL être celles d'une reconstruction complète, y compris quand un fichier cible est ajouté, supprimé ou renommé sans que le fichier porteur change.

#### Scenario: Cible ajoutée après le porteur
- **GIVEN** un projet indexé où `src/a` importe `src/b`, qui n'existe pas encore
- **WHEN** `src/b` est ajouté et le projet est indexé sans reconstruction
- **THEN** la relation de `src/a` vers `src/b` est enregistrée

#### Scenario: Cible supprimée
- **GIVEN** un projet indexé avec une relation de `src/a` vers `src/b`
- **WHEN** `src/b` est supprimé et le projet est indexé sans reconstruction
- **THEN** aucune relation ne vise plus `src/b`

#### Scenario: Import devenu ambigu
- **GIVEN** un projet indexé avec une relation de `src/a` vers son unique cible
- **WHEN** l'ajout d'un fichier rend cet import ambigu et le projet est indexé sans reconstruction
- **THEN** la relation disparaît et le diagnostic d'ambiguïté est présent

### Requirement: Une relation d'import vers un fichier relie les deux fichiers dans le graphe
Le voisinage de graphe SHALL relier le fichier porteur et le fichier cible d'un import résolu vers un chemin, dans les deux sens, sous la borne d'arêtes commune et au même titre que les imports Java. Un chemin SHALL NOT être confondu avec un nom de type, ni l'inverse.

#### Scenario: Du porteur vers la cible
- **GIVEN** une relation d'import de `src/a` vers `src/b`
- **WHEN** une recherche retient `src/a` comme candidat direct
- **THEN** `src/b` reçoit un signal de graphe

#### Scenario: De la cible vers le porteur
- **GIVEN** la même relation
- **WHEN** une recherche retient `src/b` comme candidat direct
- **THEN** `src/a` reçoit un signal de graphe

#### Scenario: Type et chemin homonymes
- **GIVEN** un type Java `demo` et un import d'un autre langage vers le fichier `demo.x`
- **WHEN** le voisinage du fichier Java est projeté
- **THEN** il ne contient pas le porteur de cet import

#### Scenario: Borne commune
- **GIVEN** une borne de `M` arêtes et des imports résolus, Java et autres, qui en donneraient `M + 1`
- **WHEN** le voisinage est projeté
- **THEN** il contient `M` arêtes, et deux projections sont identiques

### Requirement: Le voisinage des imports vers un fichier est lu par index
Les requêtes qui projettent les imports vers un chemin SHALL être servies par un index, sans parcours complet de la table des relations ni de celle des fichiers, et sans décalage.

#### Scenario: Plan de requête
- **GIVEN** un index peuplé de relations de plusieurs projets
- **WHEN** le plan de chacune de ces requêtes est demandé
- **THEN** chaque plan cherche par un index des tables des relations et des fichiers
