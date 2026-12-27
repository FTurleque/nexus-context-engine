# Design

**Profil :** court (version, documentation et contrat ; aucun code de production).

## Contexte

- [Existant vérifié] Un tag `v*` posé sur `main` lance `release.yml`. `scripts/release/validate-release-tag.sh` exige que le tag soit égal à la version du `pom.xml` et au HEAD de `main`.
- [Existant vérifié] La version est écrite dans les `pom.xml` seuls ; les documents doivent la suivre (capacité `release-pipeline`).
- [Existant vérifié] Une release publiée est immuable : tag et fichiers sont figés. Son titre et ses notes restent modifiables.
- [Existant vérifié] `scripts/release/publish-github-release-assets.sh:78` écrit une note générique, sans apports ni consigne de réindexation.
- [Existant vérifié] La 0.3.0 a eu une pré-version, la 0.3.1 non.

## Objectifs / Hors objectifs

**Objectifs :** publier une 0.4.0 vérifiable, dont l'utilisateur connaît les effets avant de l'installer.

**Hors objectifs :** changer la chaîne de publication ou automatiser les notes GitHub.

## Composants et responsabilités

| Élément | Rôle |
|---|---|
| `pom.xml` et modules | version et date de build reproductible |
| `docs/user/notes-de-version.md` | ce que l'utilisateur doit savoir et faire |
| `scripts/release/operational_doc_contracts.py` | mention `main` et section de la version |
| Mainteneur | fusion, tag, approbation de l'environnement `release`, notes GitHub |
| `docs/project/history/` | preuve datée de chaque publication |

Contenu de la section 0.4.0 :

- **Apports** : recherche sans accents, extraits centrés sur le passage utile, héritage Java, tous les fichiers texte, `freshness`, `project remove`, `symbols`, `usages`, et les corrections S1 et S2.
- **Rupture** : le périmètre d'indexation s'élargit à tous les fichiers texte (`feat(index)!`).
- **À faire après la mise à niveau** : sauvegarder `NEXUS_HOME`, installer, puis `nexus project list` et `nexus index <projet>` pour chaque projet.
- **Java embarqué** : version livrée, et ce que la mise à niveau change.
- **Limites** connues.

## Modèle de domaine et invariants

Non applicable : aucune classe ne change.

## Traitements et interactions

Ordre imposé : changes S1 et S2 fusionnés → documentation → PR `0.4.0-rc.1` → tag → vérification → PR `0.4.0` → tag → vérification → relevé et feuille de route. Une étape rouge arrête la suite.

## États et transitions

Non applicable : les états d'un projet NEXUS ne changent pas.

## Contrats d'interface

Non applicable : aucune commande, route ni outil ne change dans ce change.

## Persistance et intégrité

Aucune migration n'est ajoutée ici. Migrations rencontrées par l'utilisateur :

| Version de départ | Invalidation des index |
|---|---|
| 0.3.0 ou 0.3.1 | V026 (accents), V027 (`secret-redaction-v14`), plus celles de S2 |
| 0.2.x | les mêmes, plus celles de la 0.3.0 dont V025 |

Le registre des projets est conservé ; chaque projet passe à `NOT_INDEXED`. La liste exacte est relue dans `core/src/main/resources/db/migration` au moment de la PR.

## Transactions, concurrence et idempotence

Une publication interrompue se reprend en relançant le workflow sur le même tag (`docs/developer/release-and-recovery.md`). Un tag n'est jamais déplacé ni supprimé.

## Sécurité et isolation

- L'environnement `release` garde l'approbation du mainteneur (SEC-0068).
- Aucun assistant ne pose de tag, ne fusionne ni ne modifie la release sans accord explicite pour cette action.

## Erreurs et reprise

- Échec avant publication : corriger par une PR. Si le tag `rc.1` est déjà consommé, passer à `0.4.0-rc.2`.
- Défaut trouvé après la version finale : publier une 0.4.1.

## Observabilité

Preuves : runs GitHub du HEAD de `main`, run `release.yml`, attestations et relevé daté.

## Performance et mesure

Non applicable : aucun seuil ne change. Le dernier run sémantique `full` de `main` doit être vert.

## Compatibilité, migration et retour arrière

Revenir à la 0.3.1 demande de restaurer la sauvegarde de `NEXUS_HOME` prise avant la mise à niveau. Les notes le disent avant la consigne d'installation.

## Décisions

- [Décision] Numéro mineur 0.4.0 : nouvelles commandes et périmètre d'indexation élargi.
- [Décision] Pré-version d'abord. Écarté : version finale directe, car un défaut du nouveau Java dans l'image ou l'installateur demanderait une 0.4.1.
- [Décision] Notes dans le dépôt, relues en PR, puis recopiées dans la release par le mainteneur. Écarté : générer les notes dans `publish-github-release-assets.sh`, qui toucherait la chaîne juste avant une publication.
- [Décision] Mention « décrit `main` » dans les pages. Écarté : une version `-SNAPSHOT` entre deux releases, contraire à l'égalité exigée entre version, documents et tag ; et marquer chaque commande non publiée, qui demande un entretien à chaque PR.
- [Décision] Aucun ADR nouveau : GEN-0089 et SEC-0068 couvrent la publication.

## Risques / Compromis

- [Risque] L'utilisateur trouve ses projets non indexés → consigne en tête des notes et dans le démarrage rapide.
- [Risque] Un numéro oublié dans un document → contrats de version et recherche de `0.3.1`.
- [Risque] Une version Temurin plus récente paraît avant le tag → relancer le contrôle hebdomadaire de S1 avant la PR de version.

## Stratégie de vérification

Contrats locaux pour les documents, double build pour la reproductibilité, puis vérification des fichiers publiés : immutabilité, attestations, installation et réindexation réelle depuis la 0.3.1.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `operational-documentation-contracts › Les pages d'entrée signalent qu'elles décrivent la branche main` | Pages du dépôt | Composants et responsabilités | 1.2 | test non écrit : `operational_doc_contracts.py` |
| `operational-documentation-contracts › Les pages d'entrée signalent qu'elles décrivent la branche main` | Mention retirée | Composants et responsabilités | 1.2 | test non écrit : `operational_doc_contracts.py` |
| `operational-documentation-contracts › Chaque version finale a sa section dans les notes de version` | Version finale sans notes | Composants et responsabilités | 1.1, 1.3 | test non écrit : `operational_doc_contracts.py` |
| `operational-documentation-contracts › Chaque version finale a sa section dans les notes de version` | Pré-version | Composants et responsabilités | 1.1, 1.3 | test non écrit : `operational_doc_contracts.py` |
