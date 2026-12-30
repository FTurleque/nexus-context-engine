# structural-relation-graph Specification

## Purpose

Définit les relations structurelles, autres que l'import, qui relient deux fichiers dans le voisinage de graphe du classement, afin qu'un fichier lié par héritage, implémentation ou appel à un fichier pertinent soit rapproché de lui.
Documentation durable : docs/developer/search-ranking.md#openspec-structural-relation-graph

## Requirements

### Requirement: Une relation d'héritage, d'implémentation ou d'appel résolue relie deux fichiers
Le voisinage de graphe SHALL relier le fichier porteur d'une relation `EXTENDS`, `IMPLEMENTS` ou `CALLS` au fichier du projet qui définit la cible de cette relation, dans les deux sens, en plus des arêtes d'import. Une relation dont le porteur et la cible sont le même fichier SHALL NOT créer d'arête.

#### Scenario: Implémentation, du contrat vers l'implémentation
- **GIVEN** un projet indexé où `PaymentGateway.java` définit une interface, où `StripeGateway.java` porte une relation `IMPLEMENTS` vers elle et ne l'importe pas, les deux étant dans le même package
- **WHEN** une recherche retient `PaymentGateway.java` comme candidat direct
- **THEN** `StripeGateway.java` reçoit un signal de graphe

#### Scenario: Implémentation, de l'implémentation vers le contrat
- **GIVEN** le même projet
- **WHEN** une recherche retient `StripeGateway.java` comme candidat direct
- **THEN** `PaymentGateway.java` reçoit un signal de graphe

#### Scenario: Appel
- **GIVEN** un projet indexé avec un fournisseur d'intelligence de code, où une méthode de `OrderService.java` porte une relation `CALLS` vers une méthode définie dans `InvoiceWriter.java`
- **WHEN** une recherche retient `OrderService.java` comme candidat direct
- **THEN** `InvoiceWriter.java` reçoit un signal de graphe

#### Scenario: Relation interne au fichier
- **GIVEN** un fichier dont une classe imbriquée étend une autre classe du même fichier
- **WHEN** le voisinage de ce fichier est projeté
- **THEN** cette relation ne crée aucune arête

### Requirement: Une relation non résolue ne crée pas d'arête et ne consomme pas la borne
Une relation structurelle dont la cible n'est définie par aucun fichier du projet SHALL NOT créer d'arête et SHALL NOT être comptée dans la borne d'arêtes du voisinage.

#### Scenario: Superclasse externe
- **GIVEN** un fichier dont la classe étend `java.util.ArrayList`
- **WHEN** son voisinage est projeté
- **THEN** cette relation ne crée aucune arête

#### Scenario: Relations externes avant une relation résolue
- **GIVEN** une borne de `M` arêtes et un fichier qui porte `M` relations vers des cibles externes et une relation vers une cible du projet
- **WHEN** son voisinage est projeté
- **THEN** le voisinage contient l'arête vers la cible du projet

### Requirement: Les autres genres de relation ne créent pas d'arête
Une relation d'un genre autre que `IMPORTS`, `EXTENDS`, `IMPLEMENTS` et `CALLS` SHALL NOT créer d'arête dans le voisinage de graphe.

#### Scenario: Référence simple
- **GIVEN** un projet où `Report.java` porte seulement une relation `REFERENCES` vers un symbole de `Clock.java`, sans import ni autre relation entre eux
- **WHEN** une recherche retient `Clock.java` comme candidat direct
- **THEN** `Report.java` ne reçoit aucun signal de graphe

### Requirement: La borne d'arêtes du voisinage est commune à tous les genres
Le nombre total d'arêtes d'un voisinage, tous genres confondus, SHALL NOT dépasser la borne globale existante. Les arêtes d'import SHALL être servies d'abord, puis les arêtes structurelles dans un ordre déterministe ; à index, chemins et borne identiques, le voisinage SHALL être identique.

#### Scenario: À la borne
- **GIVEN** une borne de `M` arêtes et des fichiers dont les relations résolues donnent exactement `M` arêtes
- **WHEN** le voisinage est projeté
- **THEN** il contient `M` arêtes

#### Scenario: Au-delà de la borne
- **GIVEN** la même borne et des relations résolues qui donneraient `M + 1` arêtes, dont une arête d'import
- **WHEN** le voisinage est projeté
- **THEN** il contient `M` arêtes, dont l'arête d'import

#### Scenario: Deux projections identiques
- **GIVEN** un index inchangé
- **WHEN** le même voisinage est projeté deux fois
- **THEN** les deux résultats sont identiques

### Requirement: Le voisinage structurel est lu par index, sans parcours complet
Les requêtes qui projettent les arêtes structurelles SHALL être servies par un index de la table des relations, sans parcours complet de cette table et sans décalage. Une projection SHALL lire au plus une fois chaque relation structurelle sortante des fichiers demandés. Le nombre de définitions homonymes d'une cible et le nombre de fichiers demandés SHALL NOT multiplier le travail fait par relation lue.

#### Scenario: Plan de requête
- **GIVEN** un index peuplé de relations de plusieurs projets
- **WHEN** le plan de chaque requête du voisinage structurel est demandé
- **THEN** chaque plan cherche par un index de la table des relations et ne contient aucun parcours complet de cette table

#### Scenario: Cible aux nombreuses définitions homonymes
- **GIVEN** un fichier qui porte `N` relations structurelles vers un nom que partagent `N` définitions du projet
- **WHEN** le voisinage est projeté avec `N`, puis avec `2N`, dans les deux sens
- **THEN** le travail de SQLite est multiplié par moins de trois, et non par quatre

#### Scenario: Appels qui doublonnent un import
- **GIVEN** un fichier dont tous les appels visent un type déjà relié par un import
- **WHEN** son voisinage est projeté avec `N` appels, puis avec `2N`
- **THEN** le travail de SQLite est multiplié par moins de trois, et non par quatre

#### Scenario: Contrat aux nombreuses implémentations
- **GIVEN** un contrat implémenté par `N` fichiers qui s'appellent entre eux, avec moins d'arêtes sortantes que la borne
- **WHEN** le voisinage du contrat et de ses `N` implémentations est projeté, puis celui de `2N` implémentations
- **THEN** le travail de SQLite est multiplié par moins de trois, et non par quatre

#### Scenario: Relation vers un nom défini aussi dans le fichier porteur
- **GIVEN** un fichier qui appelle un nom défini à la fois chez lui et dans un fichier demandé
- **WHEN** le voisinage entrant du fichier demandé est projeté
- **THEN** cette relation ne donne aucune arête
- **AND** une relation du même fichier vers un nom défini seulement dans le fichier demandé donne une arête

### Requirement: L'analyseur Java embarqué enregistre l'héritage résolu sans ambiguïté
L'analyseur Java embarqué SHALL enregistrer une relation `EXTENDS` ou `IMPLEMENTS` pour chaque supertype déclaré dont le nom se résout par un import explicite du fichier, par un nom qualifié écrit en toutes lettres, ou par le package du fichier quand celui-ci n'a aucun import à la demande. Dans les autres cas, il SHALL NOT enregistrer de relation.

#### Scenario: Import explicite
- **GIVEN** un fichier qui importe `com.acme.pay.PaymentGateway` et déclare `class StripeGateway implements PaymentGateway`
- **WHEN** il est analysé sans fournisseur externe
- **THEN** une relation `IMPLEMENTS` vers `com.acme.pay.PaymentGateway` est enregistrée, portée par ce fichier

#### Scenario: Même package
- **GIVEN** un fichier du package `com.acme.pay`, sans import à la demande, qui déclare `class CardGateway extends BaseGateway` sans importer `BaseGateway`
- **WHEN** il est analysé
- **THEN** une relation `EXTENDS` vers `com.acme.pay.BaseGateway` est enregistrée

#### Scenario: Import à la demande
- **GIVEN** un fichier qui contient `import com.acme.util.*;` et déclare `class Job extends BaseJob` sans import explicite de `BaseJob`
- **WHEN** il est analysé
- **THEN** aucune relation `EXTENDS` n'est enregistrée pour `BaseJob`

#### Scenario: Borne de relations par fichier
- **GIVEN** une borne de `R` relations par fichier et un fichier dont les imports et les supertypes résolus totalisent `R + 1` relations, les imports seuls tenant dans la borne
- **WHEN** il est analysé
- **THEN** tous ses imports et les premiers supertypes sont enregistrés, `R` relations au total
- **AND** un diagnostic indique que des supertypes sont omis

### Requirement: Un supertype hors borne est omis sans faire refuser le fichier
Un supertype dont la relation dépasse la longueur admise SHALL être omis. Quand la borne de relations par fichier ou celle du volume cumulé des supertypes par fichier est atteinte, les supertypes suivants SHALL être omis. Dans chaque cas, le fichier SHALL rester indexé et le rapport d'indexation SHALL porter un diagnostic avec le chemin relatif du fichier. Un nombre d'imports au-delà de la borne SHALL continuer de faire refuser l'analyse.

#### Scenario: Imports au-delà de la borne
- **GIVEN** une borne de `R` relations par fichier et un fichier qui déclare `R + 1` imports
- **WHEN** il est analysé
- **THEN** l'analyse est refusée avec le message de dépassement de la borne de relations

#### Scenario: Référence de supertype trop longue
- **GIVEN** un fichier qui déclare un supertype dont le nom résolu dépasse d'un octet la longueur admise
- **WHEN** il est analysé
- **THEN** cette relation est omise avec un diagnostic, et les autres supertypes sont enregistrés

#### Scenario: Volume cumulé des supertypes
- **GIVEN** un fichier dont les supertypes dépassent d'un caractère le volume admis par fichier
- **WHEN** il est analysé
- **THEN** le supertype qui dépasse et les suivants sont omis avec un diagnostic

#### Scenario: Projet avec un supertype omis
- **GIVEN** un projet dont un fichier a un supertype hors borne
- **WHEN** il est indexé
- **THEN** le projet devient `READY` et le rapport nomme ce fichier par son chemin relatif

### Requirement: Un voisin du graphe garde la nature de son fichier
Un fichier atteint par le graphe SHALL porter le type de candidat que la recherche lexicale donne à sa catégorie : TEST pour un test, DOCUMENTATION pour une documentation, FILE pour les autres fichiers cherchables. Une instruction, un profil d'agent ou un fichier de skill SHALL NOT devenir candidat par le graphe.

#### Scenario: Documentation atteinte par le graphe
- **GIVEN** un fichier de documentation qui définit un symbole importé, relié à un candidat direct
- **WHEN** la recherche enrichit ses candidats par le graphe
- **THEN** ce fichier est candidat avec le type DOCUMENTATION

#### Scenario: Documentation trouvée par le texte et par le graphe
- **GIVEN** le même fichier, trouvé aussi par la recherche lexicale
- **WHEN** les deux candidats sont fusionnés
- **THEN** le candidat garde le type DOCUMENTATION et les deux signaux

#### Scenario: Test et source
- **GIVEN** un fichier de test et un fichier source reliés au même candidat direct
- **WHEN** la recherche enrichit ses candidats par le graphe
- **THEN** ils portent les types TEST et FILE

#### Scenario: Instruction voisine
- **GIVEN** un fichier d'instruction relié à un candidat direct
- **WHEN** la recherche enrichit ses candidats par le graphe
- **THEN** il n'est pas candidat
