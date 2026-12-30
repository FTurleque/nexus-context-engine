# Tasks

Prérequis : `audit-1227-s1-marge-corpus-et-java-livre` est intégré à la branche de campagne.

`TEST(<classes>)` : `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Règle Ollama commune (AUD-DEP-08)

- [x] 1.1 Créer `core/src/test/resources/ollama/endpoint-policy-cases.tsv` avec les cas du tableau de `design.md`, sans et avec exception. Couvre `installer-client-configuration › La règle Ollama de l'assistant est comparée à celle du runtime`. Vérifier : chaque ligne du tableau a ses deux cas.
- [x] 1.2 Faire lire la table par `OllamaEndpointResolverTest`. Un échec nomme l'URL. `OllamaEndpointResolver` ne change pas. Couvre la même exigence. Vérifier : `TEST(OllamaEndpointResolverTest)` vert ; un verdict inversé dans la table le fait échouer.

## 2. Assistant Windows (AUD-DEP-08)

- [x] 2.1 Dans `packaging/windows/nexus-installer.iss.template`, corriger `IsLoopbackOllamaHost` (IPv4 valide exigée) et ajouter `OllamaUrlRefusal`. Le message nomme HTTPS et la variable, sans recopier l'URL. Couvre `› L'assistant refuse une URL Ollama que NEXUS refuserait au démarrage` et l'exigence modifiée sur `^`. Vérifier : tâche 2.4 verte.
- [x] 2.2 Appeler `OllamaUrlRefusal` dans `NextButtonClick` pour la page Ollama et pour `wpReady`, quand Ollama est activé ; désactivé, remplacer une URL refusée par l'URL locale par défaut sur `wpReady`. Couvre la même exigence. Vérifier : installateur de qualification seulement (`build-windows-installer.ps1 -Smoke`, clé `Software\FTurleque\NEXUS-Smoke`, dossier dédié sous `target/`), URL HTTP distante dans cette clé ; refus avant écriture, essai silencieux avec journal et code non nul ; l'installation réelle du poste n'est jamais touchée.
- [x] 2.3 Écrire `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA=true` dans `docker\.env`, `config\nexus-native.env.cmd` et `NativeMcpEnvironment`, seulement pour une URL HTTP distante acceptée. Les lignes suivent les blocs que remplacent `scripts/release/harden-windows-installer-source.ps1` et `scripts/release/harden-windows-rest-auth-source.ps1`. Du premier, retirer le contrôle de l'URL Ollama sur la page Docker : la page « Prêt » la contrôle, ou la remplace si Ollama est désactivé. Couvre `› L'exception HTTP de l'assistant est transmise aux programmes installés`. Vérifier : `scripts/release/test-windows-config-escaping.ps1` contrôle les deux scénarios.
- [x] 2.4 Écrire `scripts/release/test-ollama-endpoint-policy.ps1` : extraire les fonctions Pascal du modèle, compiler un installateur de test avec Inno Setup, comparer à la table. Cas négatif : une copie qui accepte tout hôte en `127.`. L'ajouter à `.github/workflows/windows-installer.yml` et aux chemins qui déclenchent ce workflow. Couvre `› La règle Ollama de l'assistant est comparée à celle du runtime`. Vérifier : script vert en local ; la copie fautive échoue sur `http://127.evil.example`.
- [x] 2.5 Mettre à jour les contrôles de `^` : toujours accepté dans les trois autres valeurs, refusé dans l'URL Ollama. Couvre `› L'assistant accepte un accent circonflexe dans les valeurs de la configuration générée`. Vérifier : `scripts/release/test-windows-config-escaping.ps1`, puis `scripts/release/test-windows-installer.ps1` sur le seul installateur de qualification.

## 3. Variables du Compose (AUD-DEP-08, AUD-DEP-09)

- [x] 3.1 Écrire `scripts/release/environment_variables.py`, qui rend les variables `NEXUS_*` lues par `core/src/main` et `adapters/*/src/main`. Relever la liste au HEAD : elle a pu changer depuis les 39 de ce change. Couvre `container-image-hardening › Le compose officiel transmet les variables lues par NEXUS`. Vérifier : test unitaire dans `scripts/tests/`, sources de test exclues.
- [x] 3.2 Ajouter les variables manquantes à `packaging/docker/docker-compose.yml.template` sous la forme `"${NEXUS_X:-}"`. Avant l'ajout, relire pour chacune que le code traite le vide comme l'absence. Couvre la même exigence. Vérifier : `docker compose config` rend une valeur réglée et une valeur vide.
- [x] 3.3 Ajouter à `scripts/release/docker_contracts.py` la comparaison et la table d'exclusions avec raisons. Cas négatifs dans `scripts/tests/` : variable oubliée, exclusion non lue, exclusion transmise. Couvre la même exigence. Vérifier : `python3 -m unittest discover -s scripts/tests -p 'test_contract*.py'`.
- [x] 3.4 Démarrer le conteneur avec le Compose modifié, sans rien régler, puis avec `NEXUS_MAX_INDEX_FILES` réglé, avec un nom de conteneur, un port, un volume et un projet Compose au préfixe Docker du change (`NEXUS_DOCKER_CONTAINER`, `NEXUS_DOCKER_HOST_PORT`, `NEXUS_DOCKER_DATA_VOLUME`). Couvre la même exigence. Vérifier : conteneur sain dans les deux cas ; la seconde valeur est visible par `docker compose exec` ; ressources retirées.

## 4. Marketplaces de plugins (AUD-DEP-10)

- [x] 4.1 Lire le contenu courant des deux marketplaces, hooks compris, puis relever le SHA complet du commit lu. Couvre `repository-security-settings › Les marketplaces de plugins du dépôt sont épinglés par commit`. Vérifier : `design.md` cite les deux SHA, leur date, le relevé `git ls-remote` et ce que font les hooks ; un contenu suspect arrête le change.
- [x] 4.2 Écrire ces SHA dans `.claude/settings.json` et retirer `openspec@ai-toolkit-registry` de `enabledPlugins`, après avoir revérifié son absence au SHA retenu. Couvre la même exigence. Vérifier : contrat de la tâche 4.3 vert.
- [x] 4.3 Ajouter le contrat des marketplaces dans `scripts/release/`, lancé par `scripts/release/test-tool-integrity-anchors.sh`. Cas négatifs : sans `ref`, branche, SHA abrégé, plugin sans marketplace. Couvre la même exigence. Vérifier : `bash scripts/release/test-tool-integrity-anchors.sh`.
- [x] 4.4 Décrire la montée d'un marketplace dans `.claude/skills/nexus-dependency-bump/SKILL.md` : lire le diff entre les deux SHA, hooks d'abord, puis changer le `ref`. Couvre la même exigence. Vérifier : relecture.

## 5. Documentation durable

- [x] 5.1 `docs/user/windows-installation.md` et `docs/user/docker-installation.md` : règle de l'URL Ollama, variable d'exception et ses effets, bornes réglables dans `.env`, réécriture du `.env` à la réinstallation. Vérifier : aucune phrase ne dit plus qu'une URL distante est gardée telle quelle sans condition.
- [x] 5.2 `docs/developer/release-and-recovery.md#openspec-installer-client-configuration` : composants, séquence, activité et existant vérifié. Vérifier : `node scripts/openspec/check-mermaid.mjs docs/developer/release-and-recovery.md`. Les quatre vues ajoutées sont valides ; le contrôle signale dans cette page une vue antérieure (`Element is not defined`, limite du script avec `jsdom`), déjà présente avant ce change.
- [x] 5.3 `docs/developer/ci-and-supply-chain.md#openspec-container-image-hardening` (déploiement, exclusions) et `docs/developer/branch-governance.md#openspec-repository-security-settings` (épinglage). Vérifier : `node scripts/openspec/check-mermaid.mjs docs/developer/ci-and-supply-chain.md`. Les quatre vues ajoutées sont valides ; le contrôle signale dans cette page une vue antérieure (`Element is not defined`, limite du script avec `jsdom`), déjà présente avant ce change.
- [x] 5.4 `docs/developer/claude-code.md` : version minimale 2.1.324. `docs/developer/openspec.md` et `CLAUDE.md` : retirer la mention du plugin `openspec`. Vérifier : `git grep -n "openspec@ai-toolkit-registry"` ne rend que des documents datés.
- [x] 5.5 Préparer les lignes de `docs/developer/openspec-traceability.md` pour les exigences ajoutées et modifiée, avec les tests réels. Vérifier : chaque scénario du delta a sa ligne.
- [x] 5.6 Mesurer le corpus sémantique `full` après les ajouts à `docs/`. Vérifier : `TEST(RealSemanticBenchmarkCorpusTest)` vert, sans changer le plafond.

## 6. Validation complète et clôture

- [x] 6.1 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés. Fait le 28/12/2026 : `-pl core test`, 3135 tests, 0 échec, 28 ignorés ; aucun adaptateur touché. Le `clean install` revient au pilote.
- [x] 6.2 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé. Fait le 28/12/2026 : `package` sans tests code 0, puis `SELF-SMOKE SUCCESS`.
- [x] 6.3 `bash .claude/scripts/contracts.sh`. Vérifier : quatre contrats `PASS`.
- [x] 6.4 `archgate check --base HEAD`. Vérifier : aucune violation.

## Workflow follow-up

- Archiver le changement après la revue du projet, sur demande explicite.
