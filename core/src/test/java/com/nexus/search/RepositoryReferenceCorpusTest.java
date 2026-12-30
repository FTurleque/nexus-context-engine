package com.nexus.search;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/**
 * Mesure la recherche mono-projet sur le dépôt NEXUS lui-même, famille par famille, et la compare à la
 * référence versionnée. Elle ne s'exécute qu'avec {@code -Dnexus.search.quality=true} : chaque commit
 * déplace le classement du dépôt vivant. {@link RepositoryReferenceCorpusLoaderTest} garde le corpus
 * dans le build par défaut.
 *
 * <p>Avec {@code -Dnexus.search.quality.start=<arbre>}, la mesure porte sur les fichiers et les requêtes de cet
 * arbre et se compare à ses valeurs : seul le code du moteur diffère. Les écarts à la référence versionnée
 * s'affichent alors sans échec.</p>
 */
@EnabledIfSystemProperty(named = "nexus.search.quality", matches = "true")
class RepositoryReferenceCorpusTest {

    private static final String BASELINE_RESOURCE = "/corpus/repository-reference-baseline.tsv";

    @TempDir
    Path temporaryDirectory;

    @Test
    void searchQualityStaysAtOrAboveTheVersionedBaseline() throws Exception {
        Path root = RepositoryReferenceCorpus.repositoryRoot();
        RepositoryReferenceMeasurement.run(
                root,
                RepositoryReferenceCorpus.startRoot(root),
                RepositoryReferenceCorpus.readResource(BASELINE_RESOURCE),
                temporaryDirectory.resolve("nexus-home"),
                System.out::println);
    }
}
