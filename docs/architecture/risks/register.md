# Registre des risques — NEXUS Context Engine

Ce registre décrit les risques **courants**. Les documents d'itération conservent les preuves historiques ; ici, la qualification applicable est toujours celle du SHA exact concerné.

## Risques actifs

### Scale SQLite lexical

Les recherches substring peuvent se dégrader sur des corpus plus grands. Mitigation : Scale Benchmark et optimisations locales avant tout FTS/trigram/autre moteur.

### Filesystem local hostile

`ProjectPathGuard` et `SafeFileIO` réduisent fortement la surface : `SecureDirectoryStream` est utilisé lorsqu'il existe ; sinon le fallback capture puis revalide chemin réel et identité filesystem autour de l'ouverture finale. Cette défense ne constitue pas un sandbox absolu contre un acteur local capable d'effectuer un échange/rétablissement extrêmement rapide, de manipuler des hard-links ou d'exploiter une sémantique de montage particulière.

### `FileLock` réseau

La garantie inter-processus vise `NEXUS_HOME` sur filesystem local. Une fixture SMB 3.1.1 loopback Windows qualifie un cas ciblé ; SMB/NFS/distribué général exige une qualification dédiée du protocole et de la panne visés.

### Provider externe non coopératif — conditionnel

Aucun provider Java tiers arbitraire ne s'exécute en production : ce n'est pas un défaut actif du runtime. `ExternalTaskRunner` borne toute intégration in-process, garde le slot jusqu'à terminaison et ouvre un circuit-breaker après timeout ; une isolation processus demanderait un cas reproductible : [Code Intelligence externe](../overview.md#code-intelligence-externe).

### Recovery sémantique

SQLite reste l'autorité et un index Lucene sémantique corrompu dispose d'une procédure de rebuild/quarantaine. L'indisponibilité transitoire d'Ollama dégrade la lecture de façon sûre. La qualité sémantique est [qualifiée avec le modèle réel](../overview.md#secrets-et-sémantique).

## Risques fortement mitigés par NXA3

### Gouvernance `main`

Le ruleset actif `Protect main` cible `main` (branche par défaut), impose le passage par pull request et le merge commit, interdit suppression et non-fast-forward/force-push, limite le bypass administrateur au flux pull request et exige les checks permanents approuvés. `main` est la seule branche d'intégration (GEN-0089). L'état effectif doit être revalidé par API après toute modification repository-admin.

Maintenance par une seule personne : voir la [gouvernance](../overview.md#gouvernance).

### REST distant

Mitigation : authentification, racines, mode explicite et TLS effectif exigés hors loopback, détaillés dans [Sécurité REST](../overview.md#sécurité-rest).

### SCIP / skills / customisations hors racine

Mitigation : `ProjectPathGuard`, refus traversal/symlink final/symlink d'ancêtre et tests ciblés.

### Découverte native pathologique

Mitigation : budget partagé visites/candidats/octets/deadline avant sélection + benchmark filesystem de 1 000 skills.

### Portée fédérée surdimensionnée

Mitigation : maximum 100 projets uniques appliqué avant résolution/readiness dans les surfaces concernées.

### Diff Git massif

Mitigation : chemins/historique capés et sink de patch à capacité fixe, qualifié par test massif.

### Supply-chain outils

Mitigation : Maven 3.10.3 contrôlé par SHA-512 versionné, JDT LS fixe contrôlé par SHA-256 et runtime Ollama du benchmark réel contrôlé par SHA-256 ; contrats vérifiés dans NEXUS CI avant les usages concernés.

### Publication Docker divergente

Mitigation : build unique, gates sur cette image, handoff hash/ID, publication sans rebuild.

### GHCR ambigu/partiel

Mitigation : preflight fail-closed ; reprise idempotente uniquement pour contenu identique ; tags version/SHA immuables.

### Données SQLite incompatibles

Mitigation : V004 invalide les anciens index aux plages impossibles ; V005 impose les `CHECK` de `CodeSymbol`.

## Risques fortement mitigés par NXA4 et remédiations post-audit

### Management REST exposé avec l'API métier

Mitigation : health/metrics sont retirés du listener applicatif et servis sur le listener management loopback `127.0.0.1:9000`. Le smoke Docker valide le management depuis l'intérieur du conteneur sans publier ce port.

### JDT LS défectueux, hostile ou lancé sur dépôt non approuvé ; amplification des métadonnées

Mitigation : trames, backlog, symboles, relations et métadonnées bornés avant allocation, échec fermé, et racine canonique approuvée avant `Process.start()` : [Code Intelligence externe](../overview.md#code-intelligence-externe).

### Requête Lucene à très forte cardinalité

Mitigation : maximum 128 termes analysés uniques avant expansion sur les cinq champs de recherche, avec test de non-régression.

### Fuite accidentelle de secrets vers embeddings ou contexte

Mitigation : exclusions scanner sensibles + `SensitiveContentRedactor` avant embeddings et fragments retournés. La redaction cible les formats à forte confiance et conserve les séparateurs de lignes des blocs multilignes.

### Transport Ollama distant non sécurisé

Mitigation : HTTPS distant par défaut, credentials d'URI refusés : [Secrets et sémantique](../overview.md#secrets-et-sémantique).

### Permissions de stockage local trop larges

Mitigation : stockage privé sur POSIX, ACL Windows conservées, mode fail-closed optionnel : [Persistance locale](../overview.md#persistance-locale).

### Dérive des flags Vector API

Mitigation : `jdk.incubator.vector` non activé après la [qualification ABBA](../../developer/runtime-flags-qualification.md) ; le contrat CI empêche son ajout silencieux aux launchers sans nouvelle décision mesurée.

### Dérive documentaire

Mitigation : documentation courante réconciliée et `test-operational-doc-contracts.sh` / `test-final-audit-contracts.sh` exécutés par NEXUS CI. Les contrats machine-vérifiables couvrent les invariants de sécurité, la politique solo et les décisions de performance mesurées.

## Mise à jour

Mettre à jour ce registre après changement de frontière de support, nouveau risque majeur ou clôture matérialisée par code + preuve + documentation + qualification exact-head.
