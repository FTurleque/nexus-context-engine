# Utiliser NEXUS

Installer, configurer et lancer NEXUS. Le démarrage rapide et les commandes de base sont dans le [README du dépôt](../../README.md).

Tenir ses projets à jour :

```text
nexus freshness mon-projet        l'index est-il périmé ?
nexus index mon-projet            met l'index à jour
nexus project remove mon-projet   retire le projet et ses index, sans toucher à ses fichiers
```

| Sujet | Page |
|---|---|
| installation Windows et assistant de déploiement | [Installation Windows](windows-installation.md) |
| modèle de configuration de l'assistant Windows | [Template de l'assistant](deployment-wizard-template.md) |
| image Docker | [Distribution Docker](docker-installation.md) |
