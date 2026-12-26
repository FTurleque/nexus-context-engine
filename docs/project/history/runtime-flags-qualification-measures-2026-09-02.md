# Qualification des flags JVM runtime — relevé du 2026-09-02

Relevé figé de la qualification suivie par #152 et mesurée par #156. Le contrat courant est dans [runtime-flags-qualification.md](../../developer/runtime-flags-qualification.md).

## Qualification historique avant adoption

La phase de mesure de #156 séparait deux questions :

1. **contrat fonctionnel des warnings** :
   - `baseline` : aucun flag additionnel ;
   - `tuned` : `--enable-native-access=ALL-UNNAMED` et, si le runtime expose le module, `--add-modules=jdk.incubator.vector` ;
   - Java 21 / Linux et Java 24 / Windows devaient reproduire les warnings en baseline et les éliminer en tuned sans régression SQLite/Lucene ;
2. **effet performance du Vector API** :
   - profil A `native-only` : `--enable-native-access=ALL-UNNAMED` ;
   - profil B `native+vector` : même flag native-access + `--add-modules=jdk.incubator.vector` ;
   - le workload hermétique `ScaleRegressionBenchmarkTest`, `GraphScaleRegressionBenchmarkTest`, `FederatedContextBudgetScaleBenchmarkTest` et `NativeContextDiscoveryBudgetBenchmarkTest` a été exécuté quatre fois sur **le même runner Java 21/Linux** dans l'ordre ABBA : `native-a`, `vector-a`, `vector-b`, `native-b`.

Cette phase a produit l'évidence nécessaire avant toute modification des launchers.

## Qualification fonctionnelle

Les runs qualifiés ont confirmé que :

- Java 21 / Linux expose `jdk.incubator.vector` et le profil tuned supprime les deux warnings ciblés ;
- Java 24 / Windows (Temurin 24.0.2) expose également `jdk.incubator.vector` et le profil tuned supprime les deux warnings ciblés ;
- les tests SQLite/Lucene restent verts avec et sans flags ;
- le wrapper Windows Maven conserve sa vérification SHA-512 repository-pinned avant extraction via `System.Security.Cryptography.SHA512` / `ComputeHash` ;
- le packaging Windows self-contained complet reste fonctionnel avec ce bootstrap.

La première tentative de comparaison performance exécutait baseline et tuned sur deux runners distincts. Ses nombres ont été explicitement écartés de la décision, car ils mélangeaient effet JVM et variabilité machine.

## Résultat Vector API exact-head

La comparaison same-runner ABBA finale a été exécutée sur le HEAD `55511bf545fc4434ddf688c64f458a79666bad42`, ensuite mergé par #156.

Résultats médians :

- `native-only` total : **14 760,5 ms** ;
- `native+vector` total : **14 534,5 ms** ;
- ratio Vector/native total : **0,98469** (~1,5 % plus rapide) ;
- `native-only` graphe p95 : **3 027,92 ms** ;
- `native+vector` graphe p95 : **3 049,13 ms** ;
- ratio Vector/native graphe p95 : **1,00700** (~0,7 % plus lent).

Le Vector API n'apporte donc pas de bénéfice robuste et univoque sur le workload NEXUS qualifié. Un gain global faible coexiste avec une légère régression du p95 graphe ; cela ne justifie pas d'imposer un module incubateur à toutes les surfaces runtime.

## Gate de clôture #152

L'adoption native-access n'est considérée terminée qu'après qualification exact-head des surfaces suivantes :

- reactor Maven/Surefire + JaCoCo ;
- CLI shaded JAR ;
- MCP STDIO et JVM enfant ;
- REST/Quarkus ;
- Docker distribution ;
- Windows self-contained installer et intégrations générées.

Les workflows NEXUS CI, Runtime Flags Qualification, Docker Distribution et Windows Installer constituent les preuves de clôture.
