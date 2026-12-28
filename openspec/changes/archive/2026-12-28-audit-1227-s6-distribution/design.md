# Design

**Profil :** complet (changement fonctionnel).

## Contexte

- [Existant vérifié] `OllamaEndpointResolver.validateEndpoint` exige un schéma et un hôte, n'accepte que HTTP et HTTPS, refuse les identifiants dans l'URL, puis refuse HTTP hors bouclage sauf exception. `isLoopbackHost` ignore la casse et les crochets, et accepte `localhost`, `::1` et une adresse IPv4 valide en `127.`.
- [Existant vérifié] `NexusApplicationFactory` lit l'exception par `environment(..., "false")` : vide vaut `false`, une valeur autre que `true` ou `false` est une erreur.
- [Existant vérifié] Dans l'assistant, `IsLoopbackOllamaHost` ne sert qu'au récapitulatif et accepte tout hôte en `127.`. La page Ollama est sautée hors du profil personnalisé ; l'URL vient alors du registre.
- [Existant vérifié] Le `.env` Docker est réécrit à chaque installation.
- [Existant vérifié] `scripts/release/harden-windows-installer-source.ps1` et `scripts/release/harden-windows-rest-auth-source.ps1` remplacent des blocs exacts du modèle Inno Setup. Toucher ces blocs impose de les adapter ensemble.
- [Existant vérifié] Avant ce change, le Compose ne transmet pas 21 des 39 variables lues par `core/src/main` et `adapters/*/src/main`. Pour chacune des 14 à transmettre, une valeur vide équivaut à l'absence.
- [Existant vérifié] Claude Code accepte pour `ref` une branche, un tag ou le SHA complet en minuscules d'un commit atteignable. Le SHA exige Claude Code 2.1.324 ou plus ; une version plus ancienne ne charge pas le marketplace (documentation « Marketplace reference » de Claude Code, lue le 27/12/2026).
- [Existant vérifié] Dans les deux marketplaces, les plugins sont en chemin relatif : le `ref` du marketplace fixe aussi leur contenu.

Verdicts du runtime relevés en exécutant `OllamaEndpointResolver` au HEAD :

| URL | Sans exception | Avec exception |
|---|---|---|
| `HTTP://LocalHost:11434`, `http://[::1]:11434`, `http://127.255.255.255` | acceptée | acceptée |
| `https://ollama.example.com` | acceptée | acceptée |
| `http://192.168.1.20:11434`, `http://0.0.0.0:11434`, `http://host.docker.internal:11434` | refusée | acceptée |
| `http://127.evil.example`, `http://LOCALHOST.:1` | refusée | acceptée |
| `http://[0:0:0:0:0:0:0:1]:11434`, `http://[::ffff:127.0.0.1]` | refusée | acceptée |
| `http://127.0.0.256`, `http://127.1`, `http://my_host:11434`, `localhost:11434` | refusée | refusée |
| `http://user:FAKE1@localhost`, `ftp://localhost` | refusée | refusée |
| `http://localhost:11434/a^b`, `http://localhost:11434/a b`, `http://[::1` | refusée | refusée |

## Objectifs / Hors objectifs

**Objectifs :**
- Signaler le refus à l'installation, pas au premier lancement.
- Empêcher les deux règles de diverger de nouveau.
- Rendre visible toute variable oubliée par le Compose.
- Fixer le contenu des plugins activés par le dépôt.

**Hors objectifs :**
- Changer la règle du runtime.
- Ajouter une case « accepter HTTP » dans l'assistant.

## Composants et responsabilités

### Vues du changement

| Vue | Type réel | Question traitée | Parties montrées | Exigences (`capacité › titre`) | Destination durable |
|---|---|---|---|---|---|
| Composants | organigramme à sous-graphes | Qui porte la règle et qui la compare ? | Assistant, cœur, contrats | `installer-client-configuration › La règle Ollama de l'assistant est comparée à celle du runtime`, `container-image-hardening › Le compose officiel transmet les variables lues par NEXUS` | `docs/developer/release-and-recovery.md#openspec-installer-client-configuration` |
| Séquence nominale et erreurs | UML | Quand l'URL est-elle contrôlée, page affichée ou sautée ? | Utilisateur, assistant, fichiers générés | `installer-client-configuration › L'assistant refuse une URL Ollama que NEXUS refuserait au démarrage`, `› L'exception HTTP de l'assistant est transmise aux programmes installés` | `docs/developer/release-and-recovery.md#openspec-installer-client-configuration` |
| Domaine | UML | Non applicable : aucun type du cœur ne change. | | | |
| États | UML | Non applicable : aucune entité ne change d'état. | | | |
| Persistance | entité-relation | Non applicable : aucune table ni migration. | | | |
| Packages | organigramme | Non applicable : aucune dépendance entre packages ne change. | | | |
| Activité | organigramme | Quelle URL est acceptée ? | Assistant et runtime | `installer-client-configuration › L'assistant refuse une URL Ollama que NEXUS refuserait au démarrage` | `docs/developer/release-and-recovery.md#openspec-installer-client-configuration` |
| Cas d'utilisation | organigramme | Non applicable : aucun acteur ni commande ajouté. | | | |
| Déploiement | C4 | Par où passe une variable jusqu'au conteneur ? | Poste Windows, Docker, Ollama | `container-image-hardening › Le compose officiel transmet les variables lues par NEXUS` | `docs/developer/ci-and-supply-chain.md#openspec-container-image-hardening` |
| Contexte externe | C4 | Non applicable : Ollama est déjà un système externe connu ; la vue de déploiement le montre. | | | |

### Vue de composants (organigramme à sous-graphes)

```mermaid
flowchart LR
    subgraph assistant["Assistant Windows"]
        page["NextButtonClick : pages Ollama et Prêt"]
        regle["OllamaUrlRefusal (cible)"]
        loopback["IsLoopbackOllamaHost (corrigé)"]
    end
    subgraph coeur["Cœur NEXUS"]
        resolver["OllamaEndpointResolver"]
        lecture["Lectures NEXUS_* de src/main"]
    end
    subgraph controles["Contrôles"]
        table["endpoint-policy-cases.tsv (cible)"]
        testjava["OllamaEndpointResolverTest"]
        testwin["test-ollama-endpoint-policy.ps1 (cible)"]
        extracteur["environment_variables.py (cible)"]
        contrat["docker_contracts.py"]
    end
    compose["docker-compose.yml.template"]
    page --> regle
    regle --> loopback
    table --> testjava
    table --> testwin
    testjava --> resolver
    testwin --> regle
    lecture --> extracteur
    extracteur --> contrat
    compose --> contrat
```

### Déploiement (C4)

```mermaid
C4Deployment
    title Transmission des variables au conteneur NEXUS
    Deployment_Node(poste, "Poste Windows", "Docker Desktop") {
        Deployment_Node(dossier, "Dossier d'installation", "docker") {
            Container(env, ".env", "Fichier", "Écrit par l'assistant, complété par l'utilisateur")
            Container(compose, "docker-compose.yml", "Compose", "Transmet ou exclut chaque variable")
        }
        Deployment_Node(conteneur, "Conteneur nexus", "Java 21") {
            Container(nexus, "NEXUS REST", "Quarkus", "Vide : valeur par défaut du code")
        }
    }
    System_Ext(ollama, "Ollama", "Local, ou distant en HTTPS")
    Rel(env, compose, "valeurs")
    Rel(compose, nexus, "environment")
    Rel(nexus, ollama, "embeddings, si activé")
```

## Modèle de domaine et invariants

- Une URL refusée par le runtime n'est jamais écrite par l'assistant. Ollama activé, l'installation s'arrête ; Ollama désactivé, l'URL locale par défaut la remplace sur la page « Prêt », avant toute écriture.
- L'exception HTTP n'est écrite que si elle est nécessaire et demandée.
- Variables lues = variables transmises ∪ variables exclues, sans recouvrement.

## Traitements et interactions

### Séquence (UML)

```mermaid
sequenceDiagram
    actor U as Utilisateur
    participant A as Assistant Windows
    participant R as OllamaUrlRefusal
    participant F as Configurations générées
    U->>A: valide la page Ollama
    A->>R: URL, exception lue dans l'environnement
    alt URL refusée
        R-->>A: raison
        A-->>U: message, reste sur la page
    else URL acceptée
        R-->>A: vide
        A-->>U: page suivante
    end
    Note over A: page sautée hors du profil personnalisé
    U->>A: valide la page Prêt
    A->>R: URL finale, saisie ou reprise du registre
    alt URL refusée
        R-->>A: raison
        A-->>U: message ou journal, aucune écriture
    else URL acceptée
        R-->>A: vide
        A->>F: URL, et exception si HTTP distant
    else Ollama désactivé et URL refusée
        A->>F: URL locale par défaut
    end
```

### Activité (organigramme, adaptation UML)

```mermaid
flowchart TD
    debut([URL et exception]) --> forme{"Schéma http ou https, hôte valide, caractères d'URI ?"}
    forme -- non --> refus([Refus])
    forme -- oui --> identifiants{"Identifiants dans l'URL ?"}
    identifiants -- oui --> refus
    identifiants -- non --> https{"HTTPS ?"}
    https -- oui --> accepte([Acceptée])
    https -- non --> local{"localhost, ::1 ou IPv4 valide en 127. ?"}
    local -- oui --> accepte
    local -- non --> exception{"NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true ?"}
    exception -- oui --> accepteHttp([Acceptée, exception écrite])
    exception -- non --> refus
```

## Contrats d'interface

- `OllamaUrlRefusal(Url: String; AllowInsecure: Boolean): String` rend une chaîne vide quand l'URL est acceptée, sinon le message en français.
- L'analyse Pascal suit une grammaire fermée, au moins aussi stricte que `java.net.URI` : schéma sans casse, hôte entre crochets, IPv4 ou nom sans `_`, port facultatif en chiffres, puis caractères d'URI ASCII.
- `endpoint-policy-cases.tsv` a trois colonnes : URL, exception (`true` ou `false`), verdict (`accept` ou `refuse`). Les messages ne sont pas comparés.
- `environment_variables.py` rend l'ensemble trié des littéraux `"NEXUS_*"` de `core/src/main` et `adapters/*/src/main`.
- Le Compose écrit chaque variable facultative ajoutée sous la forme `"${NEXUS_X:-}"`. `COMPOSE_ASSIGNED` nomme, avec leur raison, les valeurs fixées, dérivées ou chiffrées ; le contrat refuse toute autre écriture.

Variables transmises, vides par défaut : `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA`, les quatre `NEXUS_CONTEXT_DISCOVERY_MAX_*`, `NEXUS_FEDERATION_DEADLINE_SECONDS`, `NEXUS_LOG_LEVEL`, `NEXUS_MAX_CONTEXT_MATERIALIZATION_FILES`, `NEXUS_MAX_CONTEXT_MATERIALIZATION_MILLIS`, `NEXUS_MAX_INDEX_FILES`, `NEXUS_MAX_INDEX_TOTAL_BYTES`, `NEXUS_REQUIRE_PRIVATE_STORAGE`, `NEXUS_REQUIRE_STRICT_PATH_IO`, `NEXUS_SEMANTIC_RRF_WEIGHT`.

| Exclusion | Raison |
|---|---|
| les cinq `NEXUS_JDTLS_*` | l'image n'embarque pas JDT LS |
| `NEXUS_REST_HARDEN_LOCAL`, `NEXUS_REST_TRUST_LOCAL` | lues seulement pour une écoute loopback ; le conteneur écoute sur `0.0.0.0` |

## Sécurité et isolation

- L'exception HTTP reste un choix explicite, fait hors de l'assistant. Le Compose ne la donne jamais par défaut.
- Un message de refus ne recopie pas l'URL : elle peut contenir un mot de passe.
- Un SHA épinglé n'est relevé qu'après lecture du contenu du marketplace, hooks compris. Les deux SHA retenus et la lecture faite sont dans « Marketplaces relus ».

## Erreurs et reprise

- En installation silencieuse, le refus passe par `SuppressibleMsgBox` dans `NextButtonClick`, seul endroit admis par la spec. L'installation s'arrête avec un code non nul.
- Une réinstallation bloquée par une ancienne URL se débloque en passant l'URL en HTTPS dans le profil personnalisé, ou en posant la variable avant de lancer l'installateur.
- Avec un Claude Code antérieur à 2.1.324, les marketplaces épinglés ne se chargent pas. `docs/developer/claude-code.md` donne la version minimale.

## Compatibilité, migration et retour arrière

- **Incompatible :** une URL HTTP distante ou contenant `^` est refusée à l'installation. NEXUS ne démarrait déjà pas avec elle.
- Une réinstallation réécrit `docker\.env` : les bornes ajoutées à la main sont à remettre. La page Docker le dit.
- Retour arrière : annuler le commit. Aucun format persistant ne change.

## Décisions

1. **[Décision] Table de cas commune et exécution réelle des deux règles.** Le test Windows extrait les fonctions Pascal du modèle, compile un petit installateur avec Inno Setup et compare les verdicts. Écarté : appeler Java depuis l'assistant, car le runtime n'est pas encore extrait et manque en mode Docker seul. Écarté : recopier la règle sans test, ce qui a produit l'écart actuel.
2. **[Décision] Contrôle sur la page Ollama et sur la page « Prêt ».** Écarté : la page Ollama seule, sautée hors du profil personnalisé.
3. **[Décision] Exception lue dans l'environnement de l'installateur.** Écarté : une case à cocher, qui rendrait banal l'envoi de code en clair.
4. **[Décision] Transmettre toutes les variables utiles au conteneur.** Écarté : les seules bornes citées par l'audit, qui laisserait le même défaut sur les autres.
5. **[Décision] Valeur vide par défaut.** Écarté : recopier les valeurs par défaut du code dans le Compose, qui dériveraient.
6. **[Décision] SHA complet pour les deux marketplaces, celui du mainteneur compris.** Écarté : un tag, qui peut être déplacé.

Aucun ADR nouveau n'est nécessaire.

## Risques / Compromis

- [Risque] La grammaire Pascal refuse une URL rare que Java accepte → la table couvre les formes courantes ; le message indique la règle.
- [Risque] Inno Setup absent d'un poste → le test Windows utilise `scripts/release/ensure-inno-setup.ps1` et tourne dans `windows-installer.yml`.
- [Risque] Un plugin épinglé vieillit → la montée est décrite dans `nexus-dependency-bump`.

## Stratégie de vérification

- `OllamaEndpointResolverTest` lit la table sous Linux et Windows.
- `test-ollama-endpoint-policy.ps1` s'exécute dans `windows-installer.yml`, avec une copie fautive comme cas négatif.
- `docker_contracts.py` et ses tests unitaires dans `scripts/tests/` : variable oubliée, exclusion inutile, autre nom, littéral, défaut non prévu.
- `test-docker-dotenv-roundtrip.sh` : `docker compose config` avec et sans valeur dans le fichier d'environnement.
- Contrat des marketplaces : sans `ref`, branche, SHA abrégé, plugin orphelin.

## Traçabilité

| Exigence (`capacité › titre`) | Scénario | Conception ou diagramme | Tâche | Test ou preuve |
|---|---|---|---|---|
| `installer-client-configuration › L'assistant refuse une URL Ollama que NEXUS refuserait au démarrage` | URL HTTP distante | Activité | 2.1, 2.2 | scripts/release/test-ollama-endpoint-policy.ps1 (verdict, message qui nomme HTTPS et la variable sans recopier l'URL) ; scripts/release/test-windows-config-escaping.ps1 (`Get-OllamaPolicyViolations` : appel sur la page Ollama) |
| idem | URL locale ou HTTPS | Activité | 2.1 | scripts/release/test-ollama-endpoint-policy.ps1 (les quatre URL de la table) |
| idem | Hôte qui ressemble à une adresse locale | Activité | 2.1 | scripts/release/test-ollama-endpoint-policy.ps1 (`http://127.evil.example`) |
| idem | Page Ollama sautée | Séquence | 2.2 | scripts/release/test-windows-installer.ps1 (`Install-WithOllamaUrl` : profil recommandé, aucun fichier écrit) ; scripts/release/test-windows-config-escaping.ps1 (contrôle négatif : page « Prêt » retirée) |
| idem | Installation silencieuse | Séquence | 2.2, 2.5 | scripts/release/test-windows-installer.ps1 (`Install-WithOllamaUrl` : journal et code non nul) |
| idem | Ollama désactivé, URL refusée | Séquence | 2.2, 2.3 | scripts/release/test-windows-installer.ps1 (`Assert-OllamaSettings`, fournisseur vide : guillemet double, puis URL HTTP distante ; trois fichiers natifs, registre, journal) ; scripts/release/test-windows-config-escaping.ps1 (`Get-OllamaPolicyViolations` : page « Prêt » seule, sans condition de mode) |
| `installer-client-configuration › L'exception HTTP de l'assistant est transmise aux programmes installés` | Exception demandée | Séquence | 2.3 | scripts/release/test-windows-installer.ps1 (`Assert-OllamaSettings` : URL et valeur `true` dans les lanceurs natifs, le TOML et le JSON MCP) ; scripts/release/test-windows-config-escaping.ps1 (`Get-OllamaPolicyViolations` : `docker\.env` compris) |
| idem | Exception inutile | Séquence | 2.3 | scripts/release/test-windows-installer.ps1 (réinstallation avec l'URL de bouclage) ; scripts/release/test-windows-config-escaping.ps1 (contrôles négatifs : écriture sans condition) |
| `installer-client-configuration › La règle Ollama de l'assistant est comparée à celle du runtime` | Règles identiques | Composants | 1.1, 1.2, 2.4 | `OllamaEndpointResolverTest#verdictsMatchThePolicyTableSharedWithTheWindowsWizard` ; scripts/release/test-ollama-endpoint-policy.ps1 |
| idem | Divergence de l'assistant | Composants | 2.4 | scripts/release/test-ollama-endpoint-policy.ps1 (copie fautive, `http://127.evil.example`) |
| `installer-client-configuration › L'assistant accepte un accent circonflexe dans les valeurs de la configuration générée` | Profil contenant un accent circonflexe en mode Docker | Contrats d'interface | 2.5 | `scripts/release/test-windows-config-escaping.ps1` |
| idem | NEXUS_HOME contenant un accent circonflexe lu par un lanceur natif | Contrats d'interface | 2.5 | `scripts/release/test-windows-config-escaping.ps1` |
| idem | Guillemet double toujours refusé | Contrats d'interface | 2.5 | `scripts/release/test-windows-config-escaping.ps1` |
| idem | Accent circonflexe dans l'URL Ollama | Activité | 2.1 | scripts/release/test-ollama-endpoint-policy.ps1 (`http://localhost:11434/a^b`) |
| `container-image-hardening › Le compose officiel transmet les variables lues par NEXUS` | Borne réglée dans le fichier .env | Déploiement | 3.2, 3.4 | scripts/release/test-docker-dotenv-roundtrip.sh (`docker compose config` avec `NEXUS_MAX_INDEX_FILES=200000` dans le fichier d'environnement, puis sans) ; relevé manuel du 2026-12-28 : `docker compose exec` sur un conteneur `healthy` rend `200000` |
| idem | Exception Ollama non réglée | Déploiement | 3.2, 3.4 | scripts/tests/test_contract_environment_variables.py (`ComposeEnvironmentTest.test_http_exception_given_by_default_is_refused`) ; scripts/release/test-docker-dotenv-roundtrip.sh (variable vide sans réglage) ; `OllamaEndpointResolverTest#verdictsMatchThePolicyTableSharedWithTheWindowsWizard` ; relevé manuel du 2026-12-28 : variable vide, `http://192.0.2.10:11434` refusée par le conteneur |
| idem | Variable oubliée | Composants | 3.3 | scripts/tests/test_contract_environment_variables.py (`ComposeEnvironmentTest.test_forgotten_variable_is_named`) ; scripts/tests/test_contract_modules.py (`DockerBaseImageContractTest.test_variable_missing_from_the_compose_is_refused`) |
| idem | Exclusion devenue inutile | Composants | 3.3 | scripts/tests/test_contract_environment_variables.py (`ComposeEnvironmentTest.test_exclusion_no_longer_read_is_named`, `ComposeEnvironmentTest.test_exclusion_that_is_transmitted_is_named`) |
| `repository-security-settings › Les marketplaces de plugins du dépôt sont épinglés par commit` | Marketplaces épinglés | Sécurité et isolation | 4.2, 4.3 | scripts/release/test-tool-integrity-anchors.sh (contrat sur `.claude/settings.json`) ; scripts/tests/test_contract_plugin_marketplaces.py (`PluginMarketplaceTest.test_full_sha_and_declared_marketplace_pass`) |
| idem | Référence mobile | Sécurité et isolation | 4.3 | scripts/tests/test_contract_plugin_marketplaces.py (`PluginMarketplaceTest.test_missing_ref_names_the_marketplace`, `PluginMarketplaceTest.test_moving_or_abbreviated_ref_is_refused`) ; scripts/release/test-tool-integrity-anchors.sh (cas négatifs) |
| idem | Plugin sans marketplace déclaré | Sécurité et isolation | 4.3 | scripts/tests/test_contract_plugin_marketplaces.py (`PluginMarketplaceTest.test_plugin_without_declared_marketplace_is_named`) |

## Marketplaces relus

Relevé du 28/12/2026 par `git ls-remote <url> HEAD`, puis lecture d'un clone sans extraction des fichiers :

| Marketplace | SHA épinglé | Commit | Hooks et contenu exécuté |
|---|---|---|---|
| `archgate` (`https://plugins.archgate.dev/archgate.git`) | `187eddbef8116e82baf27c3df45a8765b8d068e6` | « archgate plugin distribution », daté du 01/01/1970, unique commit du dépôt | aucun hook, script, commande ni serveur MCP : deux agents et cinq skills en texte, plugin 0.18.0 |
| `ai-toolkit-registry` (`FTurleque/ai-toolkit-registry`) | `0ad28c8780fa7cc96f71ecd0caeeceac0c3fc2b3` | fusion de la PR 88, 27/12/2026 | `code-supervisor` 1.5.10 : les hooks `Stop` et `SubagentStop` lancent `python …/resources/supervisor.py` (300 s au plus) |

- `code-supervisor` lit le diff du dépôt, l'analyse et le fait relire par `claude -p`, hooks coupés et outils limités à la lecture. Il écrit ses rapports sous `log_subdir`. Il ignore dans la configuration d'un projet les clés qui désignent un programme à lancer ou un dossier hors du projet. Aucun appel réseau direct.
- Le registre ne contient plus de plugin `openspec` (retiré par `f576d3b98372b9a740ca807ad505e439720467f6`).
- Rien de malveillant dans les deux contenus. À savoir pour `archgate` : l'agent `developer`, agent par défaut du plugin, accepte les modifications de fichiers sans demande (`acceptEdits`) ; un skill lit la référence de la CLI sur `cli.archgate.dev`, et propose d'installer la CLI par un script distant si elle manque. Ces contenus distants ne sont pas épinglés ; le dépôt fournit la CLI Archgate par son ancre d'intégrité.
- [Risque] `archgate` publie un commit sans historique : une nouvelle publication peut rendre le SHA épinglé inaccessible. Le plugin ne se charge alors plus, sans charger autre chose ; la montée suit `nexus-dependency-bump`.

## Livraison dans la campagne AUDIT-1227

Cette section prime sur le reste du dossier quand les deux diffèrent.

- Livré en un commit de la campagne, dans une pull request unique. « Fusionné », « PR » et « run de PR » s'entendent « intégré à la branche de campagne », « commit du change » et « commande locale équivalente ».
- Le statut des constats se tient hors de ce dépôt public, par le mainteneur : aucune tâche ne modifie `docs/project/audits/2026-12-27/`.
- Un conteneur `nexus-context-engine` et une installation Windows réels existent sur le poste de développement : aucun essai n'emploie leur nom, leur port, leur volume ni leur clé de registre.
- Réseau admis : Inno Setup épinglé, par `ensure-inno-setup.ps1`, et les deux marketplaces.
- `NEXUS_LOG_LEVEL` n'agit que sur la CLI et MCP (ARCH-0093) : la documentation utilisateur le dit.
- Chargement réel des marketplaces épinglés : relevé du 28/12/2026 par le pilote, avec Claude Code 2.1.337 et une configuration isolée ; les deux se chargent au SHA épinglé.
