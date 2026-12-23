# NEXUS Agent Instructions

Ces règles s'appliquent à l'ensemble du repository.

- Compiler le cœur avec Java 21 et conserver le cœur métier en Java sans framework applicatif obligatoire.
- Préserver les frontières ports/adaptateurs : SQLite est canonique, Lucene est un index dérivé reconstructible.
- Garder NEXUS indépendant des fournisseurs LLM, IDE, agents et protocoles clients.
- Pour toute décision architecturale durable, créer ou compléter la chaîne d'ADR (`docs/architecture/adr/`) sans réécrire rétroactivement une décision acceptée.
- La documentation du projet est rédigée en français ; les identifiants de code restent en anglais.
- Toute sélection de contexte, score, troncature ou exclusion doit rester déterministe et explicable.
- Avant de considérer une itération validée, exécuter `./mvnw clean install` (`.\mvnw.cmd clean install` sous Windows) puis `scripts/self-smoke.ps1`.

## Où travailler

| Zone | Contenu |
|---|---|
| `core/` | domaine, CLI, SQLite, Lucene ; composition dans `NexusApplication`, seul point d'entrée des adaptateurs |
| `adapters/rest-quarkus`, `adapters/mcp-java`, `adapters/assistant-clients` | adaptateurs minces : valider l'entrée, appeler `NexusApplication`, projeter la sortie |
| `core/src/main/resources/db/migration` | migrations SQLite `Vnnn__*.sql` |
| `scripts/release/`, `.github/workflows/` | contrats vérifiés par la CI, release |
| `docs/` | `user/` pour l'utilisateur, `developer/` pour le contributeur, `architecture/` avec les ADR, `project/` pour le pilotage |
| `openspec/specs/` | exigences de référence ; un changement se prépare dans `openspec/changes/` |

Les règles détaillées de chaque zone sont dans `.claude/rules/*.md` : lire celles dont l'en-tête `paths` couvre les fichiers à modifier.

## Règles de code

- `core` ne dépend jamais de `adapters/*`. Une nouvelle entrée-sortie passe par une interface du domaine.
- Trier explicitement toute sortie et départager les ex æquo par une clé stable ; ne jamais exposer l'ordre d'un `HashMap` ou d'un `HashSet`.
- Borner taille, cardinalité et durée avant d'allouer, avec les politiques existantes. Une exclusion ou une troncature produit un diagnostic.
- Lire les fichiers d'un projet par `ProjectPathGuard` et `SafeFileIO`. Rediger les secrets avant embedding, comptage de tokens et sélection.
- Une capacité exposée garde les mêmes limites et les mêmes erreurs en CLI, REST et MCP. En MCP, stdout est réservé au protocole.
- Messages destinés à l'utilisateur en français.
- Chaque comportement modifié a son test JUnit 5, valable sous Windows et Linux ; une borne se teste à N et à N+1.

## Interdits

- Modifier une migration existante : créer la suivante.
- Changer le sens d'un ADR accepté, ou réécrire un relevé daté de `docs/project/audits/` et `docs/project/history/`.
- Abaisser un seuil, désactiver un test ou neutraliser un contrôle pour obtenir un résultat vert.
- Pousser sur `main`, forcer un push, contourner les hooks Git.
- Remplacer `mvnw` ou `mvnw.cmd` par les scripts Apache standards : ils vérifient l'archive Maven contre `config/tool-integrity.properties`.
- Écrire un secret ou un chemin local dans un fichier suivi.

## Commandes

```bash
# Test ciblé
./mvnw -B -ntp -pl core test -Dtest=NomDuTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true
# Contrats documentaires et d'intégrité (Git Bash sous Windows)
bash .claude/scripts/contracts.sh
# Règles des ADR
archgate check --base HEAD
```

## Terminé quand

1. Le build complet, le self-smoke, les contrats et les règles des ADR passent sur le HEAD courant ; un ancien run vert ne prouve rien.
2. La documentation courante suit le code dans le même changement.
3. Le travail est sur une branche issue de `origin/main`, avec des commits conventionnels en anglais et une PR en français.
4. Le compte rendu cite les commandes lancées, leur résultat et ce qui n'a pas été vérifié.

## Contexte détaillé


- @docs/developer/README.md
- @docs/architecture/overview.md
- @docs/project/governance/ROADMAP.md
