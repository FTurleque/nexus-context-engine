# Tasks

- [x] 1.1 Répondre à une trame refusée et garder la session ; couvre `mcp-stdio-framing` ; vérifier : `./mvnw -B -ntp -pl adapters/mcp-java -am test -Dtest=McpStdioInputStreamTest,NexusMcpServerLifecycleTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true`
- [x] 1.2 Refuser une entrée non régulière avant l'ouverture ; couvre `safe-file-reads › Une entrée non régulière est refusée sans attente` ; vérifier sous Linux : `SafeFileIOTest`
- [x] 1.3 Écarter une jonction sans cible à l'indexation ; couvre `project-indexing-exclusions › Une jonction dont la cible n'existe plus est écartée seule` ; vérifier sous Windows : `JunctionIndexingTest`
- [x] 1.4 Signaler une instruction ou un skill écarté ; couvre `project-path-confinement › Une instruction ou un skill écarté par une jonction est signalé` ; vérifier sous Windows : `JunctionDiscoveryTest`
- [x] 2.1 Reporter la vue et les règles dans les pages durables et la matrice ; vérifier : `bash .claude/scripts/contracts.sh`
