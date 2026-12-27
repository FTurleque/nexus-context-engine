# Feuille de route — NEXUS

Mise à jour : 27 décembre 2026 · Version publiée : 0.3.1 (24 décembre 2026)

## En bref

- **But** : donner à un assistant IA le contexte utile d'un ou plusieurs projets, court, expliqué et préparé sur le poste.
- **Où on en est** : le moteur est publié, et sa recherche vient d'être nettement améliorée sur `main`. Cinq étapes sur sept sont livrées.
- **Prochaine étape** : reconnaître les fonctions et les classes d'autres langages que Java.
- **Ce qui bloque** : les critères de réussite de la mesure préalable, que le propriétaire doit fixer.

## Vue d'ensemble

| Étape | Ce qu'elle apporte | État | Avancement |
|---|---|---|---|
| 1. Indexer et chercher | Fichiers, symboles, graphe, Git et recherche par le sens | Livré | |
| 2. Construire le contexte | Instructions, skills et extraits choisis dans un budget | Livré | |
| 3. S'en servir partout | Ligne de commande, API REST, MCP, Windows et Docker | Livré | |
| 4. Sécurité et fiabilité | Secrets masqués, accès bornés, publications vérifiées | Livré | |
| 5. Une recherche plus juste | Accents, pertinence, relations et tous les fichiers texte | Livré | |
| 6. Symboles des autres langages | Trouver une fonction Python ou TypeScript par son nom | À décider | 0 / 29 |
| 7. Prochaine version | Mettre l'étape 5 entre les mains des utilisateurs | À faire | |

L'avancement compte les tâches du changement OpenSpec.

```mermaid
flowchart LR
    acquis["Étapes 1 à 5<br/>Livrées"] --> version["Étape 7 : prochaine version<br/>À faire"]
    acquis --> langages["Étape 6 : autres langages<br/>À décider"]
    criteres(["Décision n° 1"]) --> langages
    licences(["Contrôle des licences<br/>issue #55"]) --> langages
```

## Prochaines actions

| Ordre | Action | Qui | Étape |
|---|---|---|---|
| 1 | Fixer les critères de la mesure : vitesse, mémoire, taille ajoutée | Propriétaire | 6 |
| 2 | Décider de publier l'étape 5 dans une nouvelle version | Propriétaire | 7 |
| 3 | Mesurer l'analyse de Python et de TypeScript | Assistant | 6 |

## Étapes en détail

Les étapes livrées sont repliées : un clic sur leur titre les ouvre.

<details>
<summary><strong>1. Indexer et chercher — Livré</strong></summary>

**Pourquoi** : retrouver vite le bon passage.

- Recherche par fichier, symbole, relation et historique Git, jusqu'à cent projets.
- Recherche par le sens en option, et import d'analyses de MINOS.

**Détail** : [recherche](../../developer/search-ranking.md).

</details>

<details>
<summary><strong>2. Construire le contexte — Livré</strong></summary>

**Pourquoi** : un assistant travaille mieux avec peu de texte bien choisi.

- Instructions, skills et extraits choisis dans une limite de taille, avec la raison de chaque choix.

**Détail** : [construction du contexte](../../developer/context-building.md).

</details>

<details>
<summary><strong>3. S'en servir partout — Livré</strong></summary>

**Pourquoi** : les mêmes réponses pour une personne ou un assistant.

- Commande, API REST et MCP, par archive, installateur Windows ou image Docker.

**Détail** : [démarrage](../../user/quickstart.md).

</details>

<details>
<summary><strong>4. Sécurité et fiabilité — Livré</strong></summary>

**Pourquoi** : un index contient du code privé.

- Secrets masqués avant toute réponse, et API fermée hors du poste sans jeton.
- Temps, mémoire et taille bornés pour chaque opération.
- Les 42 constats actionnables de l'audit de novembre sont fermés.

**Limite connue** : les dossiers partagés sur le réseau ne sont pas pris en charge.

**Détail** : [secrets](../../developer/secret-redaction.md).

</details>

<details>
<summary><strong>5. Une recherche plus juste — Livré</strong></summary>

**Pourquoi** : trouver sans employer les mots exacts.

- Accents ignorés, extraits centrés sur le passage utile et tous les fichiers texte indexés.
- Relations du code plus complètes et qualité mesurée sur des questions de référence.

**Limite connue** : livré sur `main` les 25 et 26 décembre 2026, après la version 0.3.1.

**Détail** : [sprints](../sprints/README.md).

</details>

### 6. Symboles des autres langages — À décider

**Pourquoi** : hors de Java, NEXUS trouve un fichier mais ne sait pas où commence une fonction.

**Fait**

- Changement spécifié, moteur d'analyse à étudier retenu.

**Reste**

- [ ] Fixer les critères de réussite avant toute mesure
- [ ] Mesurer sur du Python et du TypeScript, puis décider de poursuivre ou non
- [ ] Contrôler les licences, faire accepter la décision, puis intégrer l'analyse

**Terminée quand** : une fonction d'un langage retenu se trouve par son nom, avec ses lignes exactes.

**Dépend de** : décision n° 1, puis issue #55.

**Détail** : [changement](../../../openspec/changes/structure-multi-langage/proposal.md).

### 7. Prochaine version — À faire

**Pourquoi** : l'étape 5 n'est disponible qu'en construisant le projet.

**Reste**

- [ ] Choisir le numéro, puis préparer les notes et la mise à niveau des index
- [ ] Publier l'archive, l'installateur et l'image

**Terminée quand** : une version publiée contient l'étape 5.

**Dépend de** : décision n° 2.

**Détail** : [publication et reprise](../../developer/release-and-recovery.md).

## Décisions attendues

| N° | Décision du propriétaire | Ce qu'elle débloque | Sans réponse |
|---|---|---|---|
| 1 | Fixer les critères de la mesure des autres langages | L'étape 6 | Les symboles restent réservés à Java et aux index importés |
| 2 | Publier une nouvelle version | L'étape 7 | L'étape 5 reste sur `main` |

## Risques

| Risque | Effet possible | Ce qui est prévu |
|---|---|---|
| Très gros index | Certaines recherches ralentissent | Mesures régulières, moteur de rechange si besoin |
| Consignes piégées dans un dépôt | Un assistant obéit à un texte malveillant | Contenu marqué comme non fiable |

## Hors périmètre

- Surveiller les fichiers en continu et réindexer seul.
- Dépendre d'un fournisseur d'IA, d'un éditeur ou d'un assistant précis.
- Prendre en charge les dossiers réseau sans qualification.
- Écrire dans les projets indexés.

## Livré

| Date | Résultat |
|---|---|
| 26 décembre 2026 | Recherche plus juste, sur `main` |
| 24 décembre 2026 | Version 0.3.1 |
| 23 décembre 2026 | Version 0.3.0 et constats de l'audit fermés |
| 11 novembre 2026 | Versions 0.2.0 et 0.2.1 |

## Améliorations envisagées

Ce qui marche déjà et pourrait marcher mieux, sans engagement.

| Amélioration | Ce qu'elle change | Condition de départ | Origine |
|---|---|---|---|
| Recherche rapide d'un morceau de mot | Moins d'attente sur un gros projet (issue #216) | Lenteur mesurée | [Projet](../../architecture/risks/register.md) |
| Découper le connecteur Java externe | Code plus simple à maintenir (issue #217) | Aucune | [Projet](https://github.com/FTurleque/nexus-context-engine/issues/217) |
| Mieux isoler les outils externes | Une panne reste sans effet | Un cas réel qui échoue | [Projet](../../architecture/risks/register.md) |

## Idées de fonctionnalités

Ce que l'application ne fait pas encore. Une idée retenue devient une étape.

| Idée | Intérêt | Condition de départ | Origine |
|---|---|---|---|
| Relations entre fichiers des autres langages | Suivre les appels hors de Java | Étape 6 livrée | [Projet](../../../openspec/changes/structure-multi-langage/proposal.md) |
| Comparer deux contextes | Comprendre pourquoi une réponse a changé | Accord du propriétaire | Proposition |

**Origine** : « Projet » vient d'un document du dépôt ; « Proposition » est une suggestion de l'assistant, que le propriétaire n'a pas encore examinée.
