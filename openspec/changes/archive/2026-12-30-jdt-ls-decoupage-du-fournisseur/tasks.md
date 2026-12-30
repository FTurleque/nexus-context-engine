# Tasks

Aucune exigence OpenSpec ne change (`skip_specs: true`) : chaque tâche cite un critère de l'issue #217. `TEST(<classes>)` désigne `./mvnw -B -ntp -pl core test -Dtest=<classes> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`.

## 1. Figer le comportement

- [x] 1.1 Écrire `core/src/test/java/com/nexus/index/jdt/JdtAnalysisCharacterizationTest.java` : session factice, liste ordonnée des requêtes LSP, snapshot complet, dépassement du plafond de symboles ; couvre « comportement inchangé » ; vérifier : `TEST(JdtAnalysisCharacterizationTest)` vert sur le code actuel

## 2. Sortir la configuration et les contrats internes

- [x] 2.1 Créer `JdtConfiguration` dans `core/src/main/java/com/nexus/index/jdt/`, l'utiliser dans `NexusConfiguration` et `NexusApplicationFactory`, et faire lire ce fichier par la règle `jdt-cost-bounds-match-decision` d'ARCH-0080 ; couvre « plafonds et délais conservés » ; vérifier : `TEST(JdtConfigurationBoundsTest,NexusConfigurationTest,NexusApplicationDeepJavaTrustTest)`, puis `archgate check --base HEAD` vert, et rouge quand une constante est changée temporairement
- [x] 2.2 Déplacer la résolution du lanceur, du répertoire de plateforme et de l'espace de travail vers `JdtProcessLauncher` ; couvre « lancement et confiance dans la frontière du processus » ; vérifier : `TEST(JdtLanguageServerCodeIntelligenceProviderTest,JdtProjectTrustPolicyTest,JdtProcessEnvironmentTest,EquinoxLauncherSelectorTest)`
- [x] 2.3 Sortir `JdtSession`, `JdtSessionFactory` et `JdtSnapshotLimits` en types package-private ; couvre « fournisseur orchestrateur » ; vérifier : `TEST(Jdt*Test)` et aucune classe du package n'importe un type imbriqué ni une constante du fournisseur, `SOURCE_PROVIDER` compris

## 3. Réduire `analyze`

- [x] 3.1 Extraire `JdtSymbolCollector` et le tester seul : plafond atteint à N et refusé à N+1 ; couvre « collecte testable isolément » ; vérifier : `TEST(JdtSymbolCollectorTest,JdtSnapshotCardinalityTest,JdtSymbolRangeValidationTest)`
- [x] 3.2 Déplacer la répartition des relations par genre de symbole dans `JdtRelationCollector` ; couvre « fournisseur orchestrateur » ; vérifier : `TEST(JdtAnalysisCharacterizationTest,JdtRelationIdentityTest)`
- [x] 3.3 Retirer `JdtLanguageServerCodeIntelligenceProvider#analyze(Path)` de `core/src/test/resources/architecture/long-methods.txt` et ramener `MAX_BASELINE_SIZE` au nombre d'entrées restantes ; couvre « fournisseur orchestrateur » ; vérifier : `TEST(CoreMethodLengthTest,CoreArchitectureTest)`

## 4. Documentation durable et validation finale

- [x] 4.1 Mettre à jour `docs/developer/architecture-implementation.md` : configuration JDT (`:96`), table des responsabilités (`:273`), nombre de méthodes longues (`:473`) ; `docs/developer/openspec-traceability.md` ne change pas, faute d'exigence ; vérifier : `python scripts/release/openspec_doc_contracts.py`
- [x] 4.2 Retirer la ligne « Découper le connecteur Java externe » de `docs/project/governance/ROADMAP.md` ; vérifier : `git grep -n "issues/217" docs/project/governance` ne renvoie rien
- [x] 4.3 Comparer la sortie de `JdtAnalysisCharacterizationTest` avant et après le découpage ; vérifier : test vert, sans attente modifiée, sur le premier et le dernier commit du change
- [x] 4.4 `./mvnw -B -ntp clean install` : lancé par le pilote sur la branche de campagne ; ici, tests complets des modules touchés (`-pl core test`, et chaque adaptateur touché avec `-am`) ; vérifier : `BUILD SUCCESS`, décomptes consignés (`core` : 3 295 tests, 0 échec, 32 ignorés sous Windows)
- [x] 4.5 `scripts/self-smoke.ps1` si le change touche le code de production, `AGENTS.md`, une page qu'il importe ou un skill, après `./mvnw -B -ntp -pl core -am package -DskipTests` ; vérifier : sortie sans erreur, ou « sans objet » motivé
- [x] 4.6 `bash .claude/scripts/contracts.sh`
- [x] 4.7 `archgate check --base HEAD`

## Workflow follow-up

- Fermer l'issue #217 par la PR, avec la table « État de l'issue #217 » de la proposition.
