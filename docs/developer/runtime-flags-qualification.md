# Qualification des flags JVM runtime

Cette page décrit les options JVM adoptées par NEXUS et leur contrôle. Les mesures qui ont fondé la décision sont dans le [relevé du 2026-09-02](../project/history/runtime-flags-qualification-measures-2026-09-02.md).

## Warnings visés

Sur Java 21, les chemins SQLite/Lucene qualifiés par NEXUS peuvent émettre :

- `Use --enable-native-access=ALL-UNNAMED` lors d'un appel FFM/JNI depuis le classpath non modulaire ;
- `Java vector incubator module is not readable` avec la recommandation Lucene `--add-modules jdk.incubator.vector`.

Le scope `ALL-UNNAMED` est retenu parce que les distributions NEXUS actuelles sont des classpath/uber-JARs non modulaires. Il ne doit pas être élargi au-delà de ce que le runtime exige.

## Décision d'adoption

### Retenu

`--enable-native-access=ALL-UNNAMED` est versionné dans les surfaces NEXUS supportées :

- Maven/Surefire via `argLine` à expansion tardive afin de préserver JaCoCo ;
- launcher CLI Linux et Windows ;
- JVM enfant MCP qualifiée avec l'agent JaCoCo ;
- commandes MCP générées pour les assistants ;
- image Docker, y compris les commandes `docker exec ... java` qui contournent l'entrypoint ;
- runtime Windows self-contained : `jpackage`, MCP, assistant et REST ;
- intégrations natives produites par le wizard Windows, y compris les formes JSON, TOML et commande directe.

Cette option correspond au classpath non modulaire actuel et supprime le warning native-access qualifié sans élargir la surface au-delà de `ALL-UNNAMED`.

### Non retenu

`--add-modules=jdk.incubator.vector` **n'est pas activé par défaut**. Le warning Lucene associé reste un diagnostic d'optimisation advisory, pas une erreur de correction ou de sécurité.

Une future adoption Vector devra être réévaluée si :

- le workload évolue vers une charge vectorielle significativement plus importante ;
- Lucene/JDK fournit une API non incubateur ou un bénéfice plus net ;
- une nouvelle qualification same-runner montre un gain stable sans régression des chemins critiques.

## Contrat de régression

`.github/workflows/runtime-flags-qualification.yml` vérifie ces options sur Java 21/Linux et Java 24/Windows :

- profil `control` : `-Dnexus.runtime.nativeAccessArg=` retire la seule option NEXUS ; le warning native-access doit réapparaître, ce qui prouve que le test reste sensible au défaut ;
- profil `adopted` : configuration Maven par défaut ; ce warning doit être absent ;
- dans les deux, le warning Vector reste attendu si `jdk.incubator.vector` existe.

Le benchmark compare ensuite `adopted` à `vector` (`--add-modules=jdk.incubator.vector` en plus), sur le même runner, dans l'ordre `adopted-a`, `vector-a`, `vector-b`, `adopted-b`. Il signale une dérive ; il ne change pas la décision sans analyse.
