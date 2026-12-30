# Design

**Profil :** court (documentation et contrat ; aucun code de production).

## Contexte

- [Existant vérifié] Les documents suivent `main`, la version écrite dans `pom.xml` est celle de la dernière release.
- [Existant vérifié] V026 (accents) et V027 (`secret-redaction-v14`) sont postérieures à `v0.3.1` et invalident les index.

## Objectifs / Hors objectifs

**Objectifs :** l'utilisateur connaît les effets d'une mise à niveau avant de l'installer.

**Hors objectifs :** publier, changer un numéro de version ou automatiser les notes GitHub.

## Composants et responsabilités

| Élément | Rôle |
|---|---|
| `docs/user/notes-de-version.md` | ce que l'utilisateur doit savoir et faire |
| `scripts/release/operational_doc_contracts.py` | mention `main`, section de la version, marque « non publiée » |

Contenu de la section 0.4.0, marquée « non publiée » :

- **Apports** : recherche sans accents, extraits centrés sur le passage utile, héritage Java, tous les fichiers texte, `freshness`, `project remove`, `symbols`, `usages`, puis les effets visibles des changes de la campagne : fichiers refusés ou illisibles qui n'arrêtent plus l'indexation, indexation sémantique incrémentale, explications en français, usages d'un symbole court, comparaison de deux contextes.
- **Rupture** : périmètre d'indexation élargi à tous les fichiers texte, textes de diagnostic codés, URL Ollama distante en HTTP ou avec `^` refusée par l'assistant Windows.
- **À faire après la mise à niveau** : sauvegarder `NEXUS_HOME`, installer, puis `nexus project list` et `nexus index <projet>` pour chaque projet. Le retour à la 0.3.1 demande de restaurer la sauvegarde.
- **Java embarqué** et **limites** connues.

## Modèle de domaine et invariants

Non applicable : aucune classe ne change.

## Traitements et interactions

Non applicable : le contrat lit des fichiers et rend un verdict.

## Décisions

- [Décision] Notes dans le dépôt, relues avec le code. Écarté : générer les notes dans la chaîne de publication.
- [Décision] Mention « décrit `main` » dans les pages. Écarté : marquer chaque commande non publiée, qui demande un entretien à chaque changement.
- [Décision] La marque « non publiée » est dans le titre de la section, le seul texte que le contrat lit. Écarté : la chercher dans toute la section, où la phrase peut porter sur autre chose.
- [Décision] Aucun ADR nouveau : GEN-0089 et SEC-0068 couvrent la publication.

## Risques / Compromis

- [Risque] Les notes promettent un change écarté de la campagne → relire la liste des changes intégrés avant d'écrire.

## Stratégie de vérification

Contrats locaux, avec un cas négatif par règle.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `operational-documentation-contracts › Les pages d'entrée signalent qu'elles décrivent la branche main` | Pages du dépôt ; Mention retirée | Composants et responsabilités | 1.2 | `scripts/tests/test_contract_current_docs.py`, classe `EntryPagesTest` |
| `operational-documentation-contracts › Chaque version finale a sa section dans les notes de version` | Version finale sans notes ; Pré-version ; Version en préparation ; Marque oubliée sur la version finale | Composants et responsabilités | 1.1, 1.3 | `scripts/tests/test_contract_current_docs.py`, classe `ReleaseNotesTest` |
