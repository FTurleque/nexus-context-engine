# Proposition

## Why

L'installation Windows et Docker accepte des réglages que NEXUS refuse ou ignore ensuite. L'assistant laisse passer une URL Ollama distante en HTTP, puis le programme refuse de démarrer avec elle. Le Compose officiel ne transmet pas 21 des 39 variables lues par le code : un utilisateur Docker qui les règle n'obtient aucun effet et aucun message. Enfin, le dépôt active des plugins Claude Code qui suivent une branche mobile.

| Constat | Vérification au HEAD (`f9262740`) | Traitement |
|---|---|---|
| AUD-DEP-08 | Confirmé. `NextButtonClick` ne refuse qu'une URL vide (`packaging/windows/nexus-installer.iss.template:1180`) ; `OllamaEndpointResolver.validateEndpoint` refuse HTTP distant. `NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA` est absente du Compose | L'assistant applique la règle du runtime, vérifiée par une table de cas commune. Le Compose transmet la variable, vide par défaut |
| AUD-DEP-09 | Confirmé et plus large : 21 variables manquent, pas seulement les bornes citées par l'audit | Transmission de 14 variables, exclusion justifiée de 7, contrat avec cas négatif |
| AUD-DEP-10 | Confirmé : aucun `ref` dans `.claude/settings.json` | Épinglage par SHA complet relu, contrat avec cas négatif, procédure de montée |

## What Changes

- [Exigence] L'assistant Windows refuse une URL Ollama que NEXUS refuserait au démarrage, avec un message qui dit quoi faire.
- [Exigence] Le verdict de l'assistant et celui de `OllamaEndpointResolver` sont comparés sur la même table de cas.
- [Écart] `IsLoopbackOllamaHost` se dit miroir du runtime, mais tient `127.evil.example` pour un hôte local. Le runtime exige une adresse IPv4 valide. La fonction est corrigée.
- [Écart] La spec `installer-client-configuration` demande d'accepter `^` dans l'URL Ollama. `java.net.URI` refuse ce caractère : NEXUS ne démarre pas avec une telle URL. L'exigence est modifiée pour cette seule valeur.
- [Exigence] Chaque variable `NEXUS_*` lue par le code est transmise par le Compose officiel ou exclue avec sa raison.
- [Exigence] Les marketplaces de plugins déclarés par le dépôt sont épinglés par SHA complet.
- [Écart] Hors audit : `.claude/settings.json` active `openspec@ai-toolkit-registry`, plugin retiré de ce registre le 13/12/2026 (commit `f576d3b983` du registre). L'activation est supprimée, et `docs/developer/openspec.md` et `CLAUDE.md` sont corrigés.

## Type de changement

fonctionnel

## Périmètre et exclusions

**Dans le périmètre :**
- assistant Windows : page Ollama, page « Prêt », `.env` Docker, configuration native, entrées MCP natives ;
- `packaging/docker/docker-compose.yml.template` et son contrat ;
- `.claude/settings.json` et la procédure de montée des plugins.

**Hors périmètre :**
- `OllamaEndpointResolver` : la règle du runtime ne change pas ;
- les variables `NEXUS_JDTLS_*` dans Docker : l'image n'embarque pas JDT LS ;
- la page de référence de toutes les variables (AUD-DOC-12), livrée par `audit-1227-s7-documentation`, qui réutilise l'extracteur écrit ici.

**Ordre :** après `audit-1227-s1-marge-corpus-et-java-livre` (marge du corpus sémantique, AUD-TST-04). Avant `audit-1227-s7-documentation`.

## Capabilities

### New Capabilities

Aucune.

### Modified Capabilities

- `installer-client-configuration` : contrôle de l'URL Ollama ajouté ; `^` n'est plus accepté dans cette URL.
- `container-image-hardening` : transmission des variables par le Compose officiel.
- `repository-security-settings` : épinglage des marketplaces de plugins.

## Impact

- Windows : `packaging/windows/nexus-installer.iss.template`, `scripts/release/harden-windows-installer-source.ps1`, `scripts/release/harden-windows-rest-auth-source.ps1`, `scripts/release/test-windows-installer.ps1`, `.github/workflows/windows-installer.yml`, nouveau `scripts/release/test-ollama-endpoint-policy.ps1`.
- Tests du cœur : `OllamaEndpointResolverTest` et la table `core/src/test/resources/ollama/endpoint-policy-cases.tsv`.
- Docker : `packaging/docker/docker-compose.yml.template`, `scripts/release/docker_contracts.py`, nouveau `scripts/release/environment_variables.py`, `scripts/tests/`.
- Outillage : `.claude/settings.json`, `.claude/skills/nexus-dependency-bump/SKILL.md`, `CLAUDE.md`.
- Documentation : `docs/user/docker-installation.md`, `docs/user/windows-installation.md`, `docs/developer/release-and-recovery.md`, `docs/developer/ci-and-supply-chain.md`, `docs/developer/branch-governance.md`, `docs/developer/claude-code.md`, `docs/developer/openspec.md`, `docs/developer/openspec-traceability.md`.
- Effet visible : une réinstallation qui reprend une URL HTTP distante enregistrée s'arrête désormais avec un message, au lieu d'installer un NEXUS qui ne démarre pas.
- Aucune migration SQLite. Aucun nouvel ADR : la règle reste celle du runtime, et le reste est réversible.
