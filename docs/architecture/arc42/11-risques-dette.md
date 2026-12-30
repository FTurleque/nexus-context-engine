# Section 11 — Risques et dette technique

Probabilité : F faible, M moyenne, E élevée. Impact : F faible, M moyen, E élevé.

## Registre synthétique

| ID | Risque | Prob. | Impact | Statut / mitigation |
|---|---|---:|---:|---|
| R1 | Scale SQLite substring | M | M | surveillance ; benchmark avant nouveau moteur |
| R2 | Corruption SQLite | F | E | ACID + sauvegarde canonique/recovery |
| R3 | Race filesystem locale hostile | F | E | `SecureDirectoryStream` lorsque disponible ; fallback capture/revalidation identité filesystem ; limite résiduelle documentée |
| R4 | `FileLock` filesystem réseau | M | E | local qualifié + preuve SMB loopback ciblée ; autres sémantiques non supportées sans qualification |
| R5 | provider externe in-process non coopératif | F | M | runtime courant sans provider tiers arbitraire ; timeout + max 8 workers + circuit-breaker ; isolation processus conditionnée à un cas réel |
| R6 | migration forward-only | F | E | backup avant upgrade |
| R10 | compatibilité MCP | M | M | SDK MCP épinglé par `mcp.sdk.version` + tests STDIO/intégration |
| R13 | snapshots externes obsolètes | M | E | clôturé par invalidation/provenance |
| R14 | index sémantique incompatible | M | E | [profil sémantique](../../developer/semantic-search.md#protection-des-secrets) + rebuild/garde |
| R15 | supply-chain incomplète | M | E | clôturé/renforcé : CodeQL, OSV, Trivy, SBOM, hashes |
| R17 | snapshot publié après mutation | M | E | clôturé par revalidation canonique |
| R18 | REST distant/management insuffisamment sécurisé | M | E | TLS effectif + token CSPRNG conforme au gate structurel + roots + proxy borné + management loopback séparé |
| R19 | travail graphe/fédération non borné | M | E | clôturé : projections + budget de travail + fail-fast 100 projets |
| R20 | recovery/qualité sémantique | F | M | rebuild/quarantaine + fallback lecture + qualification réelle Ollama périodique/manuelle |
| R23 | découverte native pathologique | M | E | clôturé : `ContextDiscoveryLimits` + benchmark 1 000 skills |
| R24 | diff Git massif | M | M | clôturé : sink fixe + caps + test massif |
| R25 | dérive documentation opérationnelle | M | E | mitigé : contrats doc exécutés dans NEXUS CI |
| R26 | `main` non protégée côté GitHub | F | E | **clôturé** : ruleset actif `Protect main` |
| R27 | JDT LS hostile/défectueux ou lancé sur dépôt non approuvé | F | E | framing 16 MiB/64 KiB/8 KiB + queue 256 + confiance racine exacte + fail-closed |
| R28 | requête Lucene à forte cardinalité dépasse le budget de clauses | F | M | cap 128 termes analysés + test de non-régression |
| R29 | fuite accidentelle de secrets vers embeddings/contexte | M | E | exclusions sensibles + redaction forte confiance + profil sémantique |
| R30 | endpoint Ollama distant en HTTP / credentials URI | M | E | HTTPS distant par défaut, HTTP distant opt-in, userinfo refusé |
| R31 | stockage NEXUS trop largement accessible | F | E | POSIX 0700/0600 ; ACL inspectées ; `NEXUS_REQUIRE_PRIVATE_STORAGE=true` pour mode fail-closed |
| R32 | amplification métadonnées Code Intelligence | F | E | champs UTF-8 bornés + 100k symboles + 250k relations + 64 MiB cumulés |
| R33 | adoption prématurée du Vector API | F | M | non adopté après ABBA ; contrat CI empêche l'activation silencieuse dans les launchers |

## Frontières de support

Le [registre des risques](../risks/register.md) détaille chaque frontière et sa mitigation : filesystem local hostile ou réseau, stockage privé, providers externes, REST distant et management, secrets et Ollama distant, chaîne d'approvisionnement, gouvernance de `main` sous un seul mainteneur. S'y ajoutent :

- **Persistance** : les migrations SQLite n'ont pas de retour arrière automatique.
- **Sémantique** : la redaction vise les formats à forte confiance et ne remplace pas un scanner de secrets spécialisé.
- **Supply-chain** : les scanners automatisés ne remplacent pas la revue juridique d'une licence inhabituelle.

## Dette / choix conditionnés

Restent conditionnés à une preuve : moteur FTS/trigram supplémentaire, index distribué/vector DB, extension à un filesystem réseau précis, isolation processus plus forte d'un futur provider in-process réellement non coopératif et réévaluation du Vector API après nouvelle mesure same-runner.

La preuve de qualification n'est pas un numéro de PR historique : utiliser les checks attachés au SHA exact concerné et, pour le benchmark sémantique réel, le rapport correspondant au runtime/modèle qualifiés.
