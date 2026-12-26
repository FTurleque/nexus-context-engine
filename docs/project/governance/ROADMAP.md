# Feuille de route NEXUS

Cette feuille de route décrit l'état architectural **courant** et les travaux encore réellement ouverts. Les détails historiques restent dans GitHub.

## Stratégie de branches

```text
main = intégration, qualification et release (tags v*)
```

Toute PR entre sur `main` qualifiée sur son HEAD exact, et une release est un tag posé sur un SHA de `main` (GEN-0089). Le contrat de protection de `main` est décrit dans [`developer/branch-governance.md`](../../developer/branch-governance.md) et doit être appliqué dans les règles GitHub du repository.

## Baseline fonctionnelle NEXUS 0.3.1

- Java 21 cible/runtime minimum ;
- SQLite canonique, Lucene dérivé ;
- indexation incrémentale et recovery fail-closed ;
- JavaParser, Markdown, SCIP borné, JDT LS opt-in, import MINOS ;
- recherche fichier/symbole/graphe/Git et fédération multi-projet ;
- recherche sémantique locale opt-in avec provenance ;
- contexte projet/fédéré sous budget ;
- instructions natives, Agent Skills, AI Skills Registry ;
- CLI, REST Quarkus et MCP Java STDIO ;
- distribution ZIP, Windows self-contained et Docker ;
- CodeQL, OSV, Trivy, SBOM, attestations et benchmarks de régression.

## Hardening intégré

Les contrats issus de NXA3, de NXA4 et de la revue du 7 septembre 2026 sont listés avec leurs valeurs dans les [invariants d'architecture](../../architecture/overview.md#invariants), complétés par le [guide développeur](../../developer/README.md#contrats-à-préserver).

## Qualification de scale

Le Scale Benchmark couvre SQLite et la recherche, le graphe, la fédération jusqu'à 100 projets et la découverte native au seuil de son budget : [banc de régression](../../developer/scale-regression-benchmark.md).

## Gouvernance effective

`Protect main` exige une PR à jour avec `main`, des checks verts sur son HEAD exact et un merge commit. La maintenance est **solo** : l'absence de revue humaine distincte n'est pas un hardening à poursuivre. Contrat complet et revalidation par API : [gouvernance des branches](../../developer/branch-governance.md).

## Travail restant

### Watch items

Les améliorations suivantes restent conditionnées à une preuve reproductible :

- isolation processus plus forte uniquement si un provider réellement non coopératif est introduit et démontre ce mode d'échec ;
- extension du support à un filesystem réseau/distribué précis au-delà de la qualification SMB loopback actuelle ;
- moteur de recherche substring alternatif si les besoins réels dépassent les stratégies actuelles ;
- réévaluation du Vector API uniquement si le workload devient significativement plus vectoriel ou si une API non incubateur apporte un gain net.

## Références

[Architecture](../../architecture/overview.md) et [guide développeur](../../developer/README.md), qui renvoie à chaque sujet.
