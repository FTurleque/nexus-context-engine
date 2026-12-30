# Utiliser NEXUS

> Cette page décrit `main`, qui peut contenir des fonctions non encore publiées. Pour une version installée, lire le dépôt à son tag : `https://github.com/FTurleque/nexus-context-engine/tree/vX.Y.Z`.

Installer, configurer et lancer NEXUS. Pour un premier usage, commencer par le [démarrage rapide](quickstart.md).

Tenir ses projets à jour :

```text
nexus freshness mon-projet        l'index est-il périmé ?
nexus index mon-projet            met l'index à jour
nexus project remove mon-projet   retire le projet et ses index, sans toucher à ses fichiers
```

| Sujet | Page |
|---|---|
| premier projet indexé, première recherche, premier contexte, assistant branché | [Démarrage rapide](quickstart.md) |
| installation Windows et assistant de déploiement | [Installation Windows](windows-installation.md) |
| modèle de configuration de l'assistant Windows | [Template de l'assistant](deployment-wizard-template.md) |
| image Docker | [Distribution Docker](docker-installation.md) |
| apports, ruptures et mise à niveau de chaque version | [Notes de version](notes-de-version.md) |
| réglages, valeurs par défaut et bornes | [Variables d'environnement](environment-variables.md) |
