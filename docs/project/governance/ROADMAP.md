# Feuille de route — NEXUS

Mise à jour : 27 décembre 2026 · Version publiée : 0.3.1 (24 décembre 2026)

## En bref

- **But** : donner à un assistant IA le contexte utile d'un ou plusieurs projets, court, expliqué et préparé sur le poste.
- **Où on en est** : le moteur est publié, et sa recherche vient d'être nettement améliorée sur `main`. Six étapes sur huit sont livrées.
- **Prochaine étape** : reconnaître les fonctions et les classes d'autres langages que Java.
- **Ce qui bloque** : les critères de réussite de la mesure préalable, que le propriétaire doit fixer.

## Vue d'ensemble

| Étape | Ce qu'elle apporte | État | Avancement |
|---|---|---|---|
| 1. Indexer et chercher | Fichiers, symboles, graphe, Git et recherche par le sens | Livré | |
| 2. Construire le contexte | Instructions, skills et extraits choisis dans un budget | Livré | |
| 3. S'en servir partout | Ligne de commande, API REST, MCP, Windows et Docker | Livré | |
| 4. Sécurité et fiabilité | Secrets masqués, accès bornés, publications vérifiées | Livré | |
| 5. Audit de novembre | Constats actionnables fermés | Livré | 42 / 42 |
| 6. Une recherche plus juste | Accents, pertinence, relations et tous les fichiers texte | Livré | |
| 7. Symboles des autres langages | Trouver une fonction Python ou TypeScript par son nom | À décider | 0 / 29 |
| 8. Prochaine version | Mettre l'étape 6 entre les mains des utilisateurs | À faire | |

L'avancement compte les constats fermés (étape 5) et les tâches cochées du changement OpenSpec (étape 7).

```mermaid
flowchart LR
    acquis["Étapes 1 à 6<br/>Livrées"] --> version["Étape 8 : prochaine version<br/>À faire"]
    acquis --> langages["Étape 7 : autres langages<br/>À décider"]
    criteres(["Décision n° 1"]) --> langages
    licences(["Contrôle des licences<br/>issue #55"]) --> langages
```

## Prochaines actions

| Ordre | Action | Qui | Étape |
|---|---|---|---|
| 1 | Fixer les critères de la mesure : vitesse, mémoire, taille ajoutée | Propriétaire | 7 |
| 2 | Décider de publier l'étape 6 dans une nouvelle version | Propriétaire | 8 |
| 3 | Mesurer l'analyse de Python et de TypeScript sur une branche à part | Assistant | 7 |
| 4 | Contrôler les licences des composants retenus (issue #55) | Propriétaire, avec l'assistant | 7 |

## Étapes en détail

Les étapes livrées sont repliées : un clic sur leur titre les ouvre.

<details>
<summary><strong>1. Indexer et chercher — Livré</strong></summary>

**Pourquoi** : retrouver vite le bon passage dans un ou plusieurs projets.

- Index local, mis à jour par différence et reconstructible.
- Recherche par fichier, symbole, relation et historique Git, jusqu'à cent projets à la fois.
- Recherche par le sens en option, avec un modèle local.
- Import d'analyses venues de MINOS ou d'autres outils.

**Détail** : [recherche](../../developer/search-ranking.md), [recherche sémantique](../../developer/semantic-search.md).

</details>

<details>
<summary><strong>2. Construire le contexte — Livré</strong></summary>

**Pourquoi** : un assistant travaille mieux avec peu de texte bien choisi.

- Instructions et skills du projet découverts automatiquement.
- Extraits choisis dans une limite de taille, avec la raison de chaque choix.
- Contexte commun à plusieurs projets, réparti équitablement.

**Détail** : [construction du contexte](../../developer/context-building.md), [skills](../../developer/agent-skills.md).

</details>

<details>
<summary><strong>3. S'en servir partout — Livré</strong></summary>

**Pourquoi** : offrir les mêmes réponses à une personne, un outil ou un assistant.

- Ligne de commande, API REST et serveur MCP, avec les mêmes limites.
- Archive, installateur Windows et image Docker.

**Détail** : [démarrage](../../user/quickstart.md), [Windows](../../user/windows-installation.md), [Docker](../../user/docker-installation.md).

</details>

<details>
<summary><strong>4. Sécurité et fiabilité — Livré</strong></summary>

**Pourquoi** : un index contient du code privé et lit des dépôts qui ne sont pas toujours sûrs.

- Secrets masqués avant l'indexation par le sens et avant toute réponse.
- API fermée hors du poste sans jeton, dossiers autorisés et chiffrement.
- Temps, mémoire et taille bornés pour chaque opération.
- Image publiée identique à celle qui a été vérifiée.

**Limite connue** : les dossiers partagés sur le réseau ne sont pas pris en charge.

**Détail** : [secrets](../../developer/secret-redaction.md), [exposition REST](../../developer/rest-exposure-security.md).

</details>

<details>
<summary><strong>5. Audit de novembre — Livré</strong></summary>

**Pourquoi** : fermer chaque défaut relevé, avec sa preuve.

- Les 42 constats actionnables ont été fermés le 23 décembre 2026.
- Les corrections sont dans les versions 0.3.0 et 0.3.1.

**Détail** : [audit](../audits/README.md).

</details>

<details>
<summary><strong>6. Une recherche plus juste — Livré</strong></summary>

**Pourquoi** : trouver la bonne réponse même quand la question n'emploie pas les mots exacts.

- Qualité mesurée sur un jeu de questions de référence.
- Accents ignorés et extraits centrés sur le passage utile.
- Relations du code plus complètes et tous les fichiers texte indexés.
- État de l'index visible, projets supprimables et première prise en main guidée.
- Secrets masqués aussi dans les fichiers de configuration.

**Limite connue** : livré sur `main` les 25 et 26 décembre 2026, après la version 0.3.1.

**Détail** : [sprints](../sprints/README.md).

</details>

### 7. Symboles des autres langages — À décider

**Pourquoi** : hors de Java, NEXUS trouve un fichier mais ne sait pas où commence une fonction.

**Fait**

- Changement spécifié ; le moteur d'analyse à étudier est retenu, sans code natif.

**Reste**

- [ ] Fixer les critères de réussite avant toute mesure
- [ ] Mesurer sur du Python et du TypeScript, puis décider de poursuivre ou non
- [ ] Contrôler les licences et faire accepter la décision d'architecture
- [ ] Intégrer l'analyse, vérifier le module et documenter les langages couverts

**Terminée quand** : une fonction d'un langage retenu se trouve par son nom, avec ses lignes exactes.

**Dépend de** : décision n° 1, puis issue #55.

**Détail** : [changement](../../../openspec/changes/structure-multi-langage/proposal.md).

### 8. Prochaine version — À faire

**Pourquoi** : la recherche améliorée n'est disponible qu'en construisant le projet soi-même.

**Reste**

- [ ] Choisir le numéro et la date
- [ ] Préparer les notes et la mise à niveau des index
- [ ] Publier l'archive, l'installateur et l'image

**Terminée quand** : une version publiée contient l'étape 6.

**Dépend de** : décision n° 2.

**Détail** : [publication et reprise](../../developer/release-and-recovery.md).

## Décisions attendues

| N° | Décision du propriétaire | Ce qu'elle débloque | Sans réponse |
|---|---|---|---|
| 1 | Fixer les critères de la mesure des autres langages | L'étape 7 | Les symboles restent réservés à Java et aux index importés |
| 2 | Publier une nouvelle version | L'étape 8 | L'étape 6 reste sur `main` |

## Risques

| Risque | Effet possible | Ce qui est prévu |
|---|---|---|
| Très gros index | Certaines recherches ralentissent | Mesures régulières, moteur de rechange si besoin |
| Dossier local hostile | Un fichier est remplacé pendant sa lecture | Contrôles avant et après, mode strict disponible |
| Consignes piégées dans un dépôt | Un assistant obéit à un texte malveillant | Contenu marqué comme non fiable |
| Outil externe qui ne répond plus | Indexation incomplète | Durée limitée, isolation renforcée si un cas réel se présente |

## Hors périmètre

- Surveiller les fichiers en continu et réindexer seul.
- Dépendre d'un fournisseur d'IA, d'un éditeur ou d'un assistant précis.
- Prendre en charge les dossiers réseau sans qualification dédiée.
- Écrire dans les projets indexés.

## Livré

| Date | Résultat |
|---|---|
| 26 décembre 2026 | Recherche plus juste, sur `main` |
| 24 décembre 2026 | Version 0.3.1 |
| 23 décembre 2026 | Version 0.3.0 et constats de l'audit fermés |
| 11 novembre 2026 | Versions 0.2.0 et 0.2.1 |

## Améliorations envisagées

Ce qui marche déjà et pourrait marcher mieux. Rien n'est engagé ni daté.

| Amélioration | Ce qu'elle change | Condition de départ | Origine |
|---|---|---|---|
| Recherche rapide d'un morceau de mot | Moins d'attente sur un gros projet (issue #216) | Lenteur mesurée | [Projet](../../architecture/risks/register.md) |
| Découper le connecteur Java externe | Code plus simple à maintenir (issue #217) | Aucune | [Projet](https://github.com/FTurleque/nexus-context-engine/issues/217) |
| Mieux isoler les outils externes | Une panne reste sans effet sur NEXUS | Un cas réel qui échoue | [Projet](../../architecture/risks/register.md) |
| Calcul vectoriel accéléré | Recherche par le sens plus rapide | Gain net mesuré | [Projet](../../developer/runtime-flags-qualification.md) |

## Idées de fonctionnalités

Ce que l'application ne fait pas encore. Une idée retenue devient une étape.

| Idée | Intérêt | Condition de départ | Origine |
|---|---|---|---|
| Relations entre fichiers des autres langages | Suivre les appels hors de Java | Étape 7 livrée | [Projet](../../../openspec/changes/structure-multi-langage/proposal.md) |
| Prise en charge d'un dossier réseau précis | Travailler sur un projet partagé | Qualification sur ce système | [Projet](../../developer/filesystem-support.md) |
| Comparer deux contextes | Comprendre pourquoi une réponse a changé | Accord du propriétaire | Proposition |

**Origine** : « Projet » vient d'un document du dépôt ; « Proposition » est une suggestion de l'assistant, que le propriétaire n'a pas encore examinée.
