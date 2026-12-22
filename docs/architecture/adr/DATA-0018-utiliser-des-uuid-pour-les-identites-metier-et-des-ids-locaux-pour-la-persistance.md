---
id: DATA-0018
title: "Utiliser des UUID pour les identités métier et des identifiants locaux pour la persistance"
domain: data
rules: false
---

# Utiliser des UUID pour les identités métier et des identifiants locaux pour la persistance

## Context

NEXUS identifie durablement des projets et stocke localement de nombreux fichiers, symboles et relations. L'identité d'un projet doit survivre à une reconstruction de l'index, alors que les lignes SQLite peuvent être recréées ou réordonnées.

Alternatives étudiées à l'époque (2026-07-19) : identifiants auto-incrémentés partout (compacts, mais instables après reconstruction et non portables) ; UUID partout (volume inutile pour des millions de symboles) ; clés fondées sur les chemins (lisibles, mais cassées par un renommage et insuffisantes pour les symboles).

## Decision

**Statut : acceptée (2026-07-19).** Responsable : propriétaire du dépôt.

Un projet a un UUID comme identité métier ; les lignes d'index ont des clés SQLite locales. Ce choix place la stabilité là où elle sert et garde des jointures compactes.

- `ProjectDescriptor.id` est un `UUID`, stocké sous sa forme texte canonique.
- `indexed_files`, `symbols` et `symbol_relations` ont une clé `INTEGER PRIMARY KEY`. Des contraintes naturelles protègent leur identité, par exemple `UNIQUE(project_id, relative_path)` ; un symbole est rattaché à un fichier indexé.
- Le chemin racine canonique d'un projet est unique dans le registre.
- Un identifiant interne SQLite n'est jamais exposé comme identifiant stable dans une API publique.

Périmètre : registre et schéma SQLite. Hors périmètre : identité globale des symboles, qui demanderait un nouvel ADR.

## Do's and Don'ts

### Do

- Identifier chaque projet par un `UUID`, persisté en texte canonique.
- Donner aux tables d'index des clés `INTEGER PRIMARY KEY`.
- Protéger l'identité des lignes par des contraintes naturelles.
- Rendre unique le chemin racine canonique.

### Don't

- Ne pas exposer un identifiant SQLite comme identifiant stable dans un contrat public.
- Ne pas faire dépendre un contrat métier d'un `rowid`.

## Consequences

### Positive

- L'identité d'un projet est stable et portable.
- L'index se reconstruit sans promettre la stabilité des clés techniques.

### Negative

- Deux stratégies d'identifiants coexistent et les mappings doivent les distinguer.
- Un symbole n'a pas d'identité stable hors de son fichier.

### Risks

- Un identifiant SQLite fuit dans une API : les clés techniques restent dans la persistance.
- Un projet est enregistré par deux chemins équivalents : le chemin est normalisé et canonique.
- Retour en arrière : changer d'identité de projet demande une migration du registre et de ses clients. Réexaminer la décision si des symboles doivent être synchronisés entre machines, suivis à travers des renommages ou exposés dans un graphe distribué.

## Compliance and Enforcement

### Automated Enforcement

- `ProjectRegistryTest` (`core/src/test/java/com/nexus/project/`) : enregistrement idempotent, y compris concurrent, et conservé après réouverture ; lancé par `mvnw clean install`.
- `V001__initial_schema.sql` porte les clés et contraintes ; le hook `guard-edit.ps1` refuse la modification d'une migration publiée.

### Manual Enforcement

- La revue vérifie qu'aucun identifiant SQLite n'apparaît dans un contrat public.

## References

- Changement OpenSpec : aucun.
- Vues arc42 : [section 8, concepts transverses](../arc42/08-concepts-transverses.md).
- Étude ou PR : décision liée [DATA-0073](DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md).
- Remplace : — · Remplacé par : —
