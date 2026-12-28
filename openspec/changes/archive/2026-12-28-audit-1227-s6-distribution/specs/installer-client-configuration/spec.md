## ADDED Requirements

### Requirement: L'assistant refuse une URL Ollama que NEXUS refuserait au démarrage
Quand Ollama est activé, l'assistant Windows SHALL refuser, avant toute écriture, une URL saisie ou reprise d'une installation précédente que `OllamaEndpointResolver` refuse, dont une URL HTTP distante sans `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true` dans l'environnement de l'installateur. Dans ce dernier cas, le message SHALL nommer HTTPS et cette variable. Quand Ollama est désactivé, il SHALL remplacer une URL refusée sans exception par l'URL locale par défaut, sans arrêter l'installation.

#### Scenario: URL HTTP distante
- **GIVEN** la variable `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA` absente de l'environnement
- **WHEN** l'utilisateur saisit `http://192.168.1.20:11434` et valide la page Ollama
- **THEN** l'assistant affiche un refus qui nomme HTTPS et `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA`
- **AND** il reste sur la page

#### Scenario: URL locale ou HTTPS
- **WHEN** l'utilisateur saisit `HTTP://LocalHost:11434`, `http://[::1]:11434`, `http://127.255.255.255` ou `https://ollama.example.com`
- **THEN** l'assistant passe à la page suivante

#### Scenario: Hôte qui ressemble à une adresse locale
- **WHEN** l'utilisateur saisit `http://127.evil.example`
- **THEN** l'assistant refuse l'URL comme distante

#### Scenario: Page Ollama sautée
- **GIVEN** une URL HTTP distante enregistrée par une installation précédente et le profil d'installation standard
- **WHEN** l'utilisateur valide la page « Prêt »
- **THEN** l'assistant refuse et n'écrit aucune configuration

#### Scenario: Installation silencieuse
- **GIVEN** la même URL enregistrée et une installation `/VERYSILENT /SUPPRESSMSGBOXES /LOG`
- **WHEN** l'installation s'exécute
- **THEN** le refus est journalisé et le code de sortie est non nul

#### Scenario: Ollama désactivé, URL refusée
- **GIVEN** Ollama désactivé et une URL refusée enregistrée par une installation précédente, par exemple avec un guillemet double
- **WHEN** l'installation s'exécute
- **THEN** les configurations générées et le registre reçoivent `http://127.0.0.1:11434`
- **AND** l'installation n'est pas arrêtée et le journal ne contient pas l'URL refusée

### Requirement: L'exception HTTP de l'assistant est transmise aux programmes installés
Quand l'assistant accepte une URL Ollama HTTP distante grâce à `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true`, il SHALL écrire cette variable dans chaque configuration qu'il génère : `docker\.env`, `config\nexus-native.env.cmd` et l'environnement des connecteurs MCP natifs. Dans tout autre cas, il SHALL NOT l'écrire à `true`.

#### Scenario: Exception demandée
- **GIVEN** `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true` dans l'environnement et l'URL `http://192.168.1.20:11434`
- **WHEN** l'installation se termine
- **THEN** chaque configuration générée contient l'URL et la variable à `true`

#### Scenario: Exception inutile
- **GIVEN** la même variable et l'URL `http://127.0.0.1:11434`
- **WHEN** l'installation se termine
- **THEN** aucune configuration générée ne porte la variable à `true`

### Requirement: La règle Ollama de l'assistant est comparée à celle du runtime
Le dépôt SHALL porter une seule table de cas (URL, exception, verdict attendu), lue par le test de `OllamaEndpointResolver` et par un test Windows qui exécute les fonctions réelles de l'assistant. Un verdict différent de la table SHALL faire échouer le test concerné en nommant l'URL.

#### Scenario: Règles identiques
- **WHEN** les deux tests s'exécutent sur le même commit
- **THEN** ils passent sur tous les cas, dont casse, IPv6, IPv4 invalide, identifiants dans l'URL et caractère interdit

#### Scenario: Divergence de l'assistant
- **GIVEN** une copie de l'assistant dont la fonction accepte tout hôte qui commence par `127.`
- **WHEN** le test Windows s'exécute sur cette copie
- **THEN** il échoue en nommant `http://127.evil.example`

## MODIFIED Requirements

### Requirement: L'assistant accepte un accent circonflexe dans les valeurs de la configuration générée
L'assistant d'installation SHALL accepter le caractère `^` dans `NEXUS_HOME`, le token REST et le dossier de dépôt Docker, et SHALL l'écrire tel quel dans `config\nexus-native.env.cmd` et `docker\.env`. Il SHALL le refuser dans l'URL Ollama quand Ollama est activé : ce n'est pas un caractère d'URI valide. Il SHALL refuser retour chariot, saut de ligne et guillemet double dans ces trois valeurs, et dans l'URL Ollama quand Ollama est activé.

#### Scenario: Profil contenant un accent circonflexe en mode Docker
- **GIVEN** un profil Windows `C:\Users\a^b` (variable `USERPROFILE`), un déploiement Docker, le profil d'installation standard (page Runtime sautée) et les valeurs par défaut
- **WHEN** l'utilisateur valide la page de configuration Docker
- **THEN** l'assistant passe à la page suivante sans message de refus
- **AND** `docker\.env` contient la ligne `NEXUS_REPOSITORY_BIND='C:/Users/a^b'`

#### Scenario: NEXUS_HOME contenant un accent circonflexe lu par un lanceur natif
- **GIVEN** un `NEXUS_HOME` existant `…\a^b\.nexus` écrit par l'assistant dans `config\nexus-native.env.cmd`
- **WHEN** un lanceur natif charge `config\nexus-native.env.cmd`
- **THEN** `NEXUS_HOME` vu par le programme lancé désigne ce dossier caractère pour caractère

#### Scenario: Guillemet double toujours refusé
- **GIVEN** le profil d'installation personnalisé et un `NEXUS_HOME` saisi qui contient `"`
- **WHEN** l'utilisateur valide la page Runtime
- **THEN** l'assistant affiche un refus explicite et reste sur cette page
- **AND** aucun fichier de configuration n'est écrit

#### Scenario: Accent circonflexe dans l'URL Ollama
- **GIVEN** Ollama activé
- **WHEN** l'utilisateur saisit `http://localhost:11434/a^b` et valide la page Ollama
- **THEN** l'assistant affiche un refus et reste sur cette page
