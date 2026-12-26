# Code Intelligence dans NEXUS

Ce document décrit la Code Intelligence **courante** de NEXUS 0.3.1. NEXUS conserve son propre modèle (`CodeSymbol`, `SymbolRelation`) et traite JavaParser, SCIP, JDT Language Server et MINOS comme des sources de faits.

## Contrats

```text
LanguageAnalyzer
→ analyse syntaxique/structurelle locale embarquée

CodeIndexImporter
→ import opportuniste d'un index déjà produit

CodeIntelligenceProvider
→ analyse profonde explicitement activée

MINOS
→ import JSON local explicite fourni par l'appelant
```

Les résultats convergent vers `CodeIntelligenceSnapshot` et conservent leur provenance.

## Limites communes de métadonnées décodées

Les limites de transport ne suffisent pas à borner l'amplification heap après décodage JSON/Protobuf. La frontière domaine applique donc `CodeIntelligenceMetadataPolicy` à **tous** les providers/importers :

```text
relativePath                         <= 8 KiB UTF-8
symbol.name                          <= 4 KiB UTF-8
symbol.qualifiedName                 <= 16 KiB UTF-8
symbol.signature                     <= 32 KiB UTF-8
relation.source / relation.target    <= 16 KiB UTF-8
sourceProvider                       <= 256 octets UTF-8
snapshot symboles                    <= 100000
snapshot relations                   <= 250000
métadonnées UTF-8 cumulées/snapshot  <= 64 MiB
```

La cardinalité et le budget décodé sont vérifiés **avant** que `CodeIntelligenceSnapshot` construise ses maps de canonicalisation/déduplication. Une entrée externe pathologique échoue ainsi avant l'allocation des collections secondaires.

## JavaParser — baseline embarquée

`JavaParserLanguageAnalyzer` fournit sans installation externe : classes, interfaces, records, enums, annotations, méthodes/constructeurs, signatures, positions, imports et supertypes déclarés.

Le parcours AST cible directement les catégories nécessaires (`TypeDeclaration`, méthodes, constructeurs, imports, supertypes) au lieu d'énumérer tous les `Node` du fichier.

```text
sourceProvider = javaparser
```

### Supertypes Java

Chaque supertype écrit après `extends` ou `implements` donne une relation `EXTENDS` ou `IMPLEMENTS` du type déclarant vers le supertype, quand son nom se résout avec le seul fichier ([BE-0098](../architecture/adr/BE-0098-etendre-le-graphe-de-classement-aux-relations-structurelles-resolues.md)). Une interface qui en étend une autre donne `EXTENDS`. Aucune relation `CALLS` n'est produite : les appels viennent d'un fournisseur externe.

Vue d'activité (organigramme) — quand l'analyseur enregistre-t-il un supertype ?

```mermaid
flowchart TD
    A["supertype déclaré, nom sans arguments de type"] --> S{"son premier segment nomme un type déclaré autour, dans le fichier ?"}
    S -- oui --> N["aucune relation"]
    S -- non --> C{"un import explicite finit par ce segment ?"}
    C -- oui --> R2["relation vers le nom importé"]
    C -- non --> B{"nom qualifié écrit en toutes lettres ?"}
    B -- oui --> R["relation vers ce nom"]
    B -- non --> D{"le fichier a un import à la demande ?"}
    D -- oui --> N
    D -- non --> E["relation vers package du fichier + nom"]
    R --> F{"référence et bornes par fichier respectées ?"}
    R2 --> F
    E --> F
    F -- oui --> G["relation enregistrée, portée par le fichier"]
    F -- non --> H["supertype omis, diagnostic INDEX_SUPERTYPE_LIMIT"]
```

- Un nom est écrit en toutes lettres quand il a plusieurs segments et que le premier ne commence pas par une majuscule. `Map.Entry` se résout donc par l'import de `Map`, et `Report.Section` par le package.
- Un type déclaré autour est un type membre d'un corps englobant (classe, corps anonyme, constante d'énumération), ou un type local du bloc ou du `switch` englobant.
- Un import à la demande, statique ou non, rend un nom simple ambigu : aucun supertype n'est enregistré pour lui.
- Limite : un type de `java.lang` n'est pas importé. `extends Exception` donne donc une relation vers `<package>.Exception`, visible dans les usages ; ce type n'existant pas dans le projet, elle ne crée aucune arête de graphe.
- Limite : un type membre hérité d'une superclasse, employé comme supertype par son nom simple, est attribué au package.
- Le même fait fourni par JDT LS reste une ligne distincte, avec son propre `sourceProvider` ; le graphe n'en tire qu'une arête.
- Un supertype ne fait jamais refuser un fichier. Une référence trop longue est omise ; à la borne de relations ou de volume par fichier ([limites actuelles](current-limitations.md)), la collecte des supertypes s'arrête et les imports restent enregistrés. Le rapport d'indexation porte alors `INDEX_SUPERTYPE_LIMIT`, avec le chemin relatif et la raison. Trop d'imports restent un refus, qui fait échouer l'indexation du projet.

## SCIP — import opportuniste borné et confiné

`ScipCodeIndexImporter` cherche un `index.scip` sûr sous la racine canonique. NEXUS ne lance pas `scip-java`.

Les sources référencées par SCIP sont relues via `ProjectPathGuard`. Traversal, symlink final/ancêtre, source absente et plages incohérentes sont traités fail-closed. Le parseur protobuf utilise des vérifications de bornes résistantes aux overflows avant toute lecture.

Les plafonds de transport sont désormais des **ceilings de sécurité non extensibles** :

```text
index.scip       <= 256 MiB
message protobuf <= 16 MiB
```

`NEXUS_MAX_SCIP_INDEX_BYTES` et `NEXUS_MAX_SCIP_MESSAGE_BYTES` peuvent uniquement **réduire** ces plafonds pour un runtime plus contraint. Une configuration supérieure est rejetée au lieu d'agrandir la surface d'allocation qualifiée.

Le parseur conserve en plus ses garde-fous internes de cardinalité pendant le décodage, puis la frontière domaine commune impose les plafonds de snapshot et de métadonnées ci-dessus avant canonicalisation.

Le mapping reste conservateur : un kind sans équivalent fiable n'est pas inventé.

## JDT Language Server — analyse profonde opt-in et projet explicitement approuvé

`JdtLanguageServerCodeIntelligenceProvider` n'est exécuté qu'avec une indexation profonde explicite **et** une racine de projet approuvée :

```powershell
$env:NEXUS_JDTLS_HOME = 'C:\tools\jdtls'
$env:NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS = 'C:\src\mon-projet'
nexus index mon-projet --deep-java
```

Sur Windows, plusieurs racines sont séparées par `;` ; sur Unix par `:` (`File.pathSeparator`). Les entrées sont résolues en chemins réels et la comparaison est exacte : approuver un parent n'approuve pas implicitement tous ses descendants.

Cette frontière est obligatoire parce que JDT LS peut importer les métadonnées Maven/Gradle du workspace. Sans `NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS`, ou si la racine canonique du projet n'y figure pas, le subprocess échoue fermé **avant son démarrage**. La variable de confiance n'est pas transmise au processus enfant car elle ne fait pas partie de l'allowlist d'environnement JDT.

JDT LS fournit références, implémentations, hiérarchies de types et d'appels. Le transport JSON-RPC/LSP est borné : messages 16 MiB, headers 64 KiB, lignes de header 8 KiB et file entrante 256 messages maximum.

Les tâches externes sont en plus bornées en temps et en concurrence globale (8 workers actifs maximum). La configuration JDT conserve elle-même un plafond de **3600 secondes** et **10000 symboles** et rejette les valeurs numériques invalides ou hors borne au lieu de revenir silencieusement au défaut. Voir [`jdt-language-server.md`](jdt-language-server.md).

```text
sourceProvider = jdtls
```

## MINOS — contrat JSON local explicite

MINOS n'est ni un importer automatique ni un processus enfant NEXUS.

```text
MINOS Java 24
  nexus-export --root <project>
        │ JSON
        ▼
NEXUS Java 21
  minos-import <project> < stdin
```

Invariants :

- `contractVersion=1` ;
- `producer=MINOS` ;
- racine canonique identique ;
- payload <= 128 MiB ;
- chemins relatifs validés ;
- limites communes de champs/cardinalité/métadonnées appliquées au snapshot ;
- mapping conservateur ;
- `sourceProvider=minos` ;
- aucun type `com.minos` dans NEXUS ;
- aucun `ProcessBuilder` MINOS.

## Multi-langage

Le scanner reconnaît nativement Java, Markdown, Kotlin, TypeScript, JavaScript, Python et SQL. Java possède l'analyseur structurel embarqué dédié ; les autres langages restent indexés lexicalement et peuvent être enrichis par un provider/importer explicite.

## Persistance et fusion

SQLite conserve la provenance sur `symbols` et `symbol_relations`. Le remplacement d'un snapshot externe ne supprime que les données du provider concerné et ne crée pas de fichier canonique absent de `indexed_files`.

Depuis V005, les plages de symboles sont aussi contraintes au niveau SQLite :

```text
start_line >= 1
end_line >= start_line
```

## Recherche et scale

Les recherches symboliques/usages utilisent les requêtes repository ciblées et les projections de graphe sont bornées. La documentation historique qui annonçait encore un chargement projet-wide et un futur correctif « Itération 19 » est obsolète.

La recherche lexicale Lucene borne également une requête analysée à **128 termes uniques** avant expansion sur les cinq champs de recherche, afin de rester sous le budget de clauses Lucene par défaut.

Les providers externes lourds restent optionnels et doivent rester bornés avant toute généralisation.

## Confiance et provenance

`SymbolRelation` porte une confiance normalisée entre `0` et `1`. Les faits directs de providers sans probabilité utilisent généralement `1.0`. Une donnée dérivée sans confiance acceptable est rejetée plutôt que promue arbitrairement.

CLI, REST et MCP ne doivent pas perdre cette provenance.

## Qualification

Les protections couvrent notamment :

- JavaParser et ranges ;
- SCIP absent/présent, confinement, bounds protobuf, plafonds de transport non extensibles et cardinalité ;
- limites communes des champs et du budget de métadonnées décodées ;
- JDT LS opt-in, racines projet explicitement approuvées, framing borné, queue bornée, timeout et configuration fail-closed ;
- contrat/replay MINOS ;
- provenance/déduplication ;
- recherche symbolique ciblée et graphe borné ;
- requêtes Lucene à forte cardinalité.

Voir [`current-limitations.md`](current-limitations.md), [`large-scale-search.md`](large-scale-search.md) et [`jdt-language-server.md`](jdt-language-server.md).