# Design

**Profil :** court (réorganisation interne).

## Contexte

- [Existant vérifié] `JdtLanguageServerCodeIntelligenceProvider` porte la lecture de l'environnement (`:107-128`, `:224-252`), `SnapshotLimits` (`:254`), `Configuration` et trois méthodes qui lisent le disque (`:276-360`), `SessionFactory` et `Session` (`:362-376`), et `analyze` (`:140-222`).
- [Existant vérifié] Les trois méthodes de `Configuration` qui lisent le disque (`launcherJar`, `platformConfigurationDirectory`, `workspaceFor`) n'ont qu'un appelant de production, `JdtProcessLauncher.start`.
- [Existant vérifié] La règle `jdt-cost-bounds-match-decision` (`docs/architecture/adr/ARCH-0080-enrichir-l-intelligence-de-code-par-des-providers-et-importers-optionnels.rules.ts`) lit `DEFAULT_MAX_SYMBOLS`, `MAX_SYMBOLS`, `DEFAULT_TIMEOUT_SECONDS` et `MAX_TIMEOUT_SECONDS` dans le fichier du fournisseur.
- [Existant vérifié] `scripts/compare-jdt.ps1:22` cherche le fournisseur par son nom et son chemin : la classe garde les deux.

## Objectifs / Hors objectifs

**Objectifs :** un fournisseur qui enchaîne des étapes, une collecte de symboles testable seule, des dépendances internes dans un seul sens.

**Hors objectifs :** changer un comportement, une borne ou un message ; ajouter une abstraction pour un second serveur de langage.

## Composants et responsabilités

| Classe | Responsabilité | Origine |
|---|---|---|
| `JdtConfiguration` (record public) | variables `NEXUS_JDTLS_*`, valeurs par défaut, plafonds | `Configuration` et la lecture d'environnement |
| `JdtProcessLauncher` (existante) | gagne la résolution du lanceur, du répertoire de plateforme et de l'espace de travail | trois méthodes de `Configuration` |
| `JdtSession`, `JdtSessionFactory` | contrat interne de session | interfaces imbriquées |
| `JdtSnapshotLimits` | plafonds du snapshot | record imbriqué |
| `JdtSymbolCollector` | ouvre chaque document, demande ses symboles, applique le plafond | boucle d'`analyze` |
| `JdtRelationCollector` (existante) | gagne la répartition par genre de symbole | seconde boucle d'`analyze` |
| `JdtLanguageServerCodeIntelligenceProvider` | sélectionne les fichiers Java, ouvre la session, enchaîne, assemble le snapshot | ce qui reste |

Tout est package-private, sauf `JdtConfiguration`, que la composition lit déjà. Aucune vue n'est dessinée : aucune dépendance entre packages ne change.

## Modèle de domaine et invariants

Le snapshot reste identique : mêmes symboles, mêmes relations, même ordre (chemin, ligne, nom qualifié).

## Traitements et interactions

Ordre conservé : `initialize`, puis `didOpen` et `documentSymbol` par fichier trié, puis relations des symboles retenus, puis `didClose` par document, puis fermeture.

## États et transitions

Non applicable : aucun cycle de vie persistant ne change.

## Contrats d'interface

Aucun contrat public ne change. `JdtConfiguration` remplace le type imbriqué dans `NexusConfiguration` ; ce type n'est pas exposé en JSON.

## Persistance et intégrité

Non applicable : aucune table, migration ni donnée persistée.

## Transactions, concurrence et idempotence

Non applicable : délais, file bornée et fermeture restent dans `JdtStdioSession`.

## Sécurité et isolation

La comparaison exacte des racines approuvées et la liste des variables transmises restent dans `BoundedJdtProcessBuilder`, non modifiée. `PrivateStoragePolicy` protège toujours l'espace de travail, depuis `JdtProcessLauncher`.

## Erreurs et reprise

Mêmes types et mêmes messages. Les messages d'absence du lanceur, du dossier `plugins` et de la configuration de plateforme sont déplacés tels quels, sans test dédié.

## Observabilité

Non applicable : aucun journal n'est ajouté ni retiré.

## Performance et mesure

Non applicable : mêmes requêtes LSP, dans le même ordre.

## Compatibilité, migration et retour arrière

Retour arrière par simple annulation des commits.

## Décisions

- [Décision] Les quatre constantes de coût suivent la configuration, et la règle d'ARCH-0080 lit le nouveau fichier. Valeurs et texte de la décision sont inchangés : pas de nouvel ADR. Écarté : garder les constantes dans le fournisseur, ce qui maintiendrait la dépendance inverse.
- [Décision] `JdtStdioSession` (329 lignes) reste entière. Son cadrage et ses messages sont déjà sortis ; il reste une seule responsabilité, la conversation avec le processus. La séparer obligerait à partager la file, l'échéance et le journal d'erreurs entre deux classes. À reprendre si un second serveur LSP apparaît.
- [Décision] Aucun nom de l'issue n'est imposé : son découpage est « indicatif ».

## Risques / Compromis

- [Risque] Un déplacement change l'ordre des requêtes ou un message. → Test de caractérisation écrit avant tout déplacement.
- [Risque] La règle d'ARCH-0080 ne lit plus rien et passe à tort. → Elle signale une constante absente ; la tâche 2.1 le vérifie avec une valeur fausse.

## Stratégie de vérification

- Test de caractérisation : session factice, projet de deux fichiers, liste ordonnée des requêtes et snapshot complet, vert avant et après.
- Les dix classes de test du package restent vertes ; seuls les noms de types y changent.
- Qualification réelle : `scripts/compare-jdt.ps1`, sur un poste où JDT LS est installé.

## Traçabilité

Aucune exigence OpenSpec : la référence est l'issue #217.

| Critère de l'issue #217 | Conception | Tâche | Test ou preuve |
|---|---|---|---|
| Comportement inchangé | Traitements et interactions | 1.1, 4.3 | `JdtAnalysisCharacterizationTest` ; `scripts/compare-jdt.ps1` |
| Fournisseur principalement orchestrateur | Composants et responsabilités | 2.1 à 3.3 | `CoreMethodLengthTest` et sortie de la liste |
| Collecte testable isolément | `JdtSymbolCollector` | 3.1 | `JdtSymbolCollectorTest` |
| Protocole et conversion testables isolément | déjà rempli | aucune | `JdtJsonRpcFrameReaderTest` ; conversion : `JdtSymbolRangeValidationTest`, à travers le fournisseur |
| Confiance, environnement, plafonds et délais conservés | Sécurité et isolation | 2.1, 2.2 | `JdtProjectTrustPolicyTest`, `JdtProcessEnvironmentTest`, `JdtConfigurationBoundsTest` |

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- La règle `jdt-cost-bounds-match-decision` d'ARCH-0080 change de fichier lu, pas de valeurs ; le texte de l'ADR ne change pas.
- Vérification d'après fusion, par le mainteneur : `scripts/compare-jdt.ps1` avec un JDT LS réel, absent du poste.
