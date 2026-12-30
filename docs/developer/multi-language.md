# Support multi-langage

NEXUS sépare deux niveaux :

- **lexical** : scan, SQLite, Lucene, contexte. Il couvre tout fichier texte non exclu, quel que soit son langage ([BE-0096](../architecture/adr/BE-0096-indexer-tout-fichier-texte-reconnu-par-son-contenu.md)) ;
- **structurel** : symboles et relations, donnés par un analyseur embarqué (JavaParser pour Java, analyse documentaire pour Markdown) ou par une source externe.

Un langage est donc utile au moteur sans parser embarqué. Un fichier sans symbole ne contribue simplement pas à la recherche symbolique ni au graphe, et NEXUS ne fabrique pas de symboles approximatifs par regex.

## OpenSpec universal-text-indexing

### Texte ou binaire

`ProjectTextDecoder` décide sur les octets, dans cet ordre. L'indexation et le contexte appliquent la même règle.

| Contenu | Décision |
|---|---|
| marque UTF-16 en tête | texte UTF-16, binaire s'il contient U+0000 (cas d'UTF-32) |
| un octet nul | binaire, écarté |
| UTF-8 valide, avec ou sans marque | texte UTF-8 |
| autre | texte ISO-8859-1 |

La marque est retirée du texte. Un binaire n'est jamais servi en contexte : source, instruction ou skill est écarté avec un diagnostic (`CONTEXT_READ_REFUSED`).

### Langage

`SourceLanguage` est un registre fermé. Le langage vient du nom exact du fichier, puis de son extension, puis de l'interpréteur de sa première ligne `#!` (chemin, `env`, options et version ignorés) ; à défaut, `text`. Il décrit un fichier sans jamais décider de son indexation.

| Catégorie | Langages nommés |
|---|---|
| `SOURCE` | `astro`, `batch`, `c`, `clojure`, `cmake`, `cpp`, `csharp`, `css`, `dart`, `dockerfile`, `elixir`, `erlang`, `fsharp`, `go`, `graphql`, `groovy`, `haskell`, `hcl`, `html`, `java`, `javascript`, `julia`, `kotlin`, `lua`, `makefile`, `nix`, `objective-c`, `perl`, `php`, `powershell`, `protobuf`, `python`, `r`, `ruby`, `rust`, `scala`, `shell`, `sql`, `svelte`, `swift`, `typescript`, `visual-basic`, `vue`, `zig` |
| `RESOURCE` | `ini`, `json`, `properties`, `toml`, `xml`, `yaml` |
| `DOCUMENTATION` | `asciidoc`, `markdown`, `restructuredtext`, et `text` en `.txt` |
| `OTHER` | `text` |

Le chemin l'emporte sur cette catégorie pour les instructions, skills et profils d'agents. Une source devient `TEST` sous `src/test`, `src/it`, `test`, `tests` ou `__tests__`, ou par son nom, selon une règle propre à son langage (`TestFileNaming`) : `*Test`, `*Tests` et `*IT` en Java et Kotlin, casse comprise ; `test_*.py` et `*_test.py` ; `*.test.*` et `*.spec.*` en JavaScript et TypeScript. Un autre langage n'a pas de règle de nom. L'indexation suivante applique une règle nouvelle aux seuls fichiers concernés.

`nexus inspect`, REST et MCP rendent `filesByLanguage`, le nombre de fichiers par langage, trié par identifiant ; la somme est `files`.

### Exclusions

Voir [règles d'exclusion](indexing-pipeline.md#6-règles-dexclusion-et-sécurité-filesystem) : fichiers sensibles et générés.

### Vues

Vue de séquence (UML) — comment un fichier traverse-t-il l'indexation ?

```mermaid
sequenceDiagram
    participant Service as ProjectIndexingService
    participant Scanner as ProjectScanner
    participant Decoder as ProjectTextDecoder
    participant Publisher as IndexDocumentPublisher
    participant Store as SQLite et Lucene
    Service->>Scanner: scanWithDiagnostics(racine)
    loop chaque fichier non exclu, sous les bornes
        Scanner->>Decoder: blocs lus pour le SHA-256
        alt octet nul
            Decoder-->>Scanner: BINARY, lecture arrêtée
        else texte
            Decoder-->>Scanner: UTF_8, UTF_16_BOM ou ISO_8859_1
            Scanner->>Scanner: langage et catégorie
        end
    end
    Scanner-->>Service: fichiers et diagnostics agrégés
    Service->>Publisher: publish(fichiers modifiés)
    Publisher->>Decoder: decode(instantané vérifié par SHA-256)
    Publisher->>Store: faits canoniques et documents
```

Vue de domaine (UML) — quelle forme ont le registre et les statistiques ?

```mermaid
classDiagram
    class SourceLanguage {
        <<registre>>
        +id() String
        +category() FileCategory
        +detect(Path file, String firstLine) SourceLanguage
    }
    class ProjectTextDecoder {
        <<utilitaire>>
        +classify(byte[] content) TextKind
        +decode(byte[] content) String
    }
    class TextKind {
        <<enumeration>>
        UTF_8
        UTF_16_BOM
        ISO_8859_1
        BINARY
    }
    class IndexStatistics {
        <<record>>
        +long files
        +long symbols
        +long relations
        +SortedMap filesByLanguage
    }
    ProjectTextDecoder --> TextKind
    IndexStatistics ..> SourceLanguage : clés
```

### Limites

- Un format binaire sans octet nul est pris pour du texte ISO-8859-1 ; `.nexusignore` l'écarte.
- Un texte UTF-16 sans marque est tenu pour binaire.
- Les extraits de diff Git et l'en-tête d'un `SKILL.md` sont lus en UTF-8, avec remplacement des octets invalides.

## Structure externe

- **SCIP** : un `index.scip` à la racine est importé pendant l'indexation.
- **MINOS** : `nexus minos-import` lit un export explicite, avec `sourceProvider=minos`.
- **`CodeIntelligenceProvider`** : analyse profonde activée explicitement ; JDT Language Server pour Java.

Ces faits rejoignent le même modèle. SCIP et MINOS n'ajoutent rien sur un fichier absent du scan.

## Ajouter un langage

- **Le nommer** : une constante dans `SourceLanguage`, un test de détection ; une convention de test seulement si elle est déterministe. Ni le classement ni `DefaultContextBuilder` ne branchent sur le langage.
- **Extraire sa structure** : préférer un index ou un provider existant, mesurer le besoin, normaliser vers `CodeSymbol` et `SymbolRelation`, garder la provenance, rendre la dépendance optionnelle, et écrire un ADR si la décision est structurante.

Voir [`code-intelligence.md`](code-intelligence.md), [`minos-code-intelligence.md`](minos-code-intelligence.md) et [`current-limitations.md`](current-limitations.md).
