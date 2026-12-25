package com.nexus.search;

import com.nexus.index.SourceLanguage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Corpus de requêtes de référence sur le dépôt NEXUS : requête, famille et chemins pertinents.
 *
 * <p>Le format et les règles de jugement sont décrits en tête du fichier de corpus et dans
 * {@code docs/developer/search-ranking.md}.</p>
 */
final class RepositoryReferenceCorpus {

    /** Racine du dépôt, transmise au test par Surefire ({@code core/pom.xml}). */
    static final String REPOSITORY_ROOT_PROPERTY = "maven.multiModuleProjectDirectory";

    private static final String RESOURCE = "/corpus/repository-reference-queries.tsv";
    private static final int COLUMNS = 3;

    private RepositoryReferenceCorpus() {
    }

    /** Liste fermée des familles de requêtes ; son ordre est celui du rapport. */
    enum Family {
        IDENTIFIANT_EXACT("identifiant-exact"),
        LANGAGE_NATUREL_ANGLAIS("langage-naturel-anglais"),
        LANGAGE_NATUREL_FRANCAIS("langage-naturel-francais"),
        FICHIER_HORS_JAVA_ET_MARKDOWN("fichier-hors-java-et-markdown"),
        CONTENU_AU_DELA_DE_LA_FENETRE("contenu-au-dela-de-la-fenetre");

        private final String id;

        Family(String id) {
            this.id = id;
        }

        String id() {
            return id;
        }

        static Optional<Family> find(String id) {
            return Arrays.stream(values()).filter(family -> family.id.equals(id)).findFirst();
        }
    }

    record Entry(String query, Family family, List<String> relevantPaths) {
        Entry {
            relevantPaths = List.copyOf(relevantPaths);
        }
    }

    static Path repositoryRoot() {
        String configured = System.getProperty(REPOSITORY_ROOT_PROPERTY);
        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException(
                    "Racine du dépôt inconnue : propriété système " + REPOSITORY_ROOT_PROPERTY + " absente");
        }
        return Path.of(configured).toAbsolutePath().normalize();
    }

    static List<Entry> loadRepositoryCorpus(Path repositoryRoot) throws IOException {
        return parse(readResource(RESOURCE), repositoryRoot);
    }

    static String readResource(String resource) throws IOException {
        try (InputStream stream = RepositoryReferenceCorpus.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Ressource de corpus introuvable : " + resource);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Lignes utiles d'un fichier TSV, quelles que soient ses fins de ligne. */
    static List<String> dataLines(String content) {
        return content.lines().filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
    }

    static List<Entry> parse(String corpus, Path repositoryRoot) throws IOException {
        Path root = repositoryRoot.toRealPath();
        List<Entry> entries = new ArrayList<>();
        Set<String> queries = new HashSet<>();
        for (String line : dataLines(corpus)) {
            Entry entry = parseLine(line);
            if (!queries.add(entry.query())) {
                throw new IllegalStateException("Requête en double dans le corpus : « " + entry.query() + " »");
            }
            for (String path : entry.relevantPaths()) {
                requireRepositoryFile(root, entry.query(), path);
            }
            entries.add(entry);
        }
        for (Family family : Family.values()) {
            if (entries.stream().noneMatch(entry -> entry.family() == family)) {
                throw new IllegalStateException("Famille sans requête dans le corpus : " + family.id());
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Exige l'indexation de chaque chemin pertinent d'un type que le scanner prend en charge. Un fichier
     * d'un autre type reste dans la mesure, où il compte zéro.
     */
    static void requireIndexed(List<Entry> corpus, Set<String> indexedPaths) {
        for (Entry entry : corpus) {
            for (String path : entry.relevantPaths()) {
                if (SourceLanguage.detect(Path.of(path)).isPresent() && !indexedPaths.contains(path)) {
                    throw new IllegalStateException(
                            "Chemin pertinent non indexé pour la requête « " + entry.query() + " » : " + path);
                }
            }
        }
    }

    private static Entry parseLine(String line) {
        String[] columns = line.split("\t", -1);
        if (columns.length != COLUMNS || Arrays.stream(columns).anyMatch(String::isBlank)) {
            throw new IllegalStateException(
                    "Ligne de corpus invalide, attendu « requête, famille, chemins » : " + line);
        }
        Family family = Family.find(columns[1]).orElseThrow(() -> new IllegalStateException(
                "Famille inconnue pour la requête « " + columns[0] + " » : " + columns[1]));
        return new Entry(columns[0], family, List.of(columns[2].split(";", -1)));
    }

    /** Le chemin réel est comparé au chemin déclaré : Windows accepterait une casse que Linux refuse. */
    private static void requireRepositoryFile(Path root, String query, String path) throws IOException {
        boolean repositoryRelative = !path.contains("\\")
                && Arrays.stream(path.split("/", -1))
                        .noneMatch(name -> name.isBlank() || name.equals(".") || name.equals(".."));
        if (!repositoryRelative) {
            throw new IllegalStateException("Chemin pertinent invalide pour la requête « " + query
                    + " », attendu relatif à la racine avec le séparateur « / » : " + path);
        }
        Path file = root.resolve(path);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || !root.relativize(file.toRealPath()).toString().replace('\\', '/').equals(path)) {
            throw new IllegalStateException(
                    "Chemin pertinent absent du dépôt pour la requête « " + query + " » : " + path);
        }
    }
}
