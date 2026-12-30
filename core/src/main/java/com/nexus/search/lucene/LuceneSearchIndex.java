package com.nexus.search.lucene;

import com.nexus.security.Closeables;
import com.nexus.security.PrivateStorageDeletion;
import com.nexus.security.PrivateStoragePolicy;

import com.nexus.config.NexusPaths;
import com.nexus.index.CodeSymbol;
import com.nexus.index.FileCategory;
import com.nexus.project.ProjectNotReadyException;
import com.nexus.search.LexicalSearchHit;
import com.nexus.index.SearchDocument;
import com.nexus.search.SearchIndex;
import com.nexus.search.SearchIndexSession;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.SortedDocValuesField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.queryparser.classic.QueryParserBase;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.FieldDoc;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.Sort;
import org.apache.lucene.search.SortField;
import org.apache.lucene.search.TopFieldDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class LuceneSearchIndex implements SearchIndex {
    private static final System.Logger LOGGER = System.getLogger(LuceneSearchIndex.class.getName());
    private static final String PROJECT_ID_ARGUMENT = "projectId";

    /**
     * MultiFieldQueryParser expands each analyzed term across the five search fields.
     * Keeping 128 terms caps the resulting query well below Lucene's default 1024
     * nested-clause budget, including the surrounding coordination BooleanQuery.
     */
    static final int MAX_ANALYZED_QUERY_TERMS = 128;

    /** Termes exigés dans un même document pour une requête de plusieurs termes, hors repli. */
    private static final int COORDINATED_TERMS = 2;

    private static final String FIELD_DOCUMENT_KEY = "document_key";
    private static final String FIELD_PATH = "path";
    private static final String FIELD_PATH_ORDER = "path_order";
    private static final String FIELD_PATH_TEXT = "path_text";
    private static final String FIELD_LANGUAGE = "language";
    private static final String FIELD_CATEGORY = "category";
    private static final String FIELD_CONTENT = "content";
    private static final String FIELD_SYMBOL_NAME = "symbol_name";
    private static final String FIELD_QUALIFIED_NAME = "qualified_name";
    private static final String FIELD_CODE_TERMS = "code_terms";
    private static final String COMMIT_REDACTION_POLICY = "nexus.redaction.policy";
    private static final String COMMIT_LEXICAL_ANALYSIS = "nexus.lexical.analysis";

    /** Score décroissant, puis chemin : la limite coupe elle-même une égalité dans cet ordre. */
    private static final Sort HIT_ORDER = new Sort(
            SortField.FIELD_SCORE, new SortField(FIELD_PATH_ORDER, SortField.Type.STRING));

    private static final Pattern LOWER_OR_DIGIT_TO_UPPER =
            Pattern.compile("(?<=[\\p{Ll}\\p{Nd}])(?=\\p{Lu})");
    private static final Pattern ACRONYM_TO_WORD =
            Pattern.compile("(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})");
    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^\\p{L}\\p{N}]+");

    private static final String[] SEARCH_FIELDS = {
            FIELD_SYMBOL_NAME,
            FIELD_QUALIFIED_NAME,
            FIELD_PATH_TEXT,
            FIELD_CODE_TERMS,
            FIELD_CONTENT
    };

    private static final Map<String, Float> FIELD_BOOSTS = Map.of(
            FIELD_SYMBOL_NAME, 5.0f,
            FIELD_QUALIFIED_NAME, 4.0f,
            FIELD_PATH_TEXT, 3.0f,
            FIELD_CODE_TERMS, 2.0f,
            FIELD_CONTENT, 1.0f);

    private final NexusPaths paths;

    public LuceneSearchIndex(NexusPaths paths) {
        this.paths = Objects.requireNonNull(paths, "paths");
    }

    /**
     * Un seul {@code IndexWriter} pour toute l'indexation (DATA-0074, design D4) : les lots sont
     * accumulés sans commit, le commit unique est la barrière de publication et un échec annule les
     * écritures, de sorte que l'index reste celui de la génération précédente.
     */
    @Override
    public SearchIndexSession openSession(UUID projectId, boolean rebuild) throws IOException {
        Objects.requireNonNull(projectId, PROJECT_ID_ARGUMENT);
        LuceneSession session = new LuceneSession(projectId);
        if (rebuild) {
            try {
                session.clear();
            } catch (IOException | RuntimeException exception) {
                Closeables.closeSuppressing(exception, session);
                throw exception;
            }
        }
        return session;
    }

    @Override
    public List<LexicalSearchHit> search(UUID projectId, String query, int limit) throws IOException {
        validateSearchRequest(projectId, query, limit);

        Path indexPath = paths.projectLuceneIndex(projectId);
        if (!Files.exists(indexPath, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        PrivateStoragePolicy.ensurePrivateDirectory(paths, indexPath);

        try (Directory directory = FSDirectory.open(indexPath)) {
            if (!DirectoryReader.indexExists(directory)) {
                return List.of();
            }
            try (DirectoryReader reader = DirectoryReader.open(directory)) {
                return search(projectId, new IndexSearcher(reader), query, limit);
            }
        }
    }

    @Override
    public void delete(UUID projectId) throws IOException {
        PrivateStorageDeletion.deleteDirectory(paths, paths.projectLuceneIndex(projectId));
    }

    @Override
    public boolean isPresent(UUID projectId) throws IOException {
        Objects.requireNonNull(projectId, PROJECT_ID_ARGUMENT);
        Path indexPath = paths.projectLuceneIndex(projectId);
        if (!Files.exists(indexPath, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        PrivateStoragePolicy.ensurePrivateDirectory(paths, indexPath);
        try (Directory directory = FSDirectory.open(indexPath)) {
            if (!DirectoryReader.indexExists(directory)) {
                return false;
            }
            try (DirectoryReader reader = DirectoryReader.open(directory)) {
                return hasCurrentVersions(reader.getIndexCommit().getUserData());
            }
        }
    }

    /** Vrai si le commit a été construit avec la politique de redaction courante. */
    static boolean hasCurrentRedactionPolicy(Map<String, String> commitUserData) {
        return SensitiveContentRedactor.POLICY_VERSION.equals(commitUserData.get(COMMIT_REDACTION_POLICY));
    }

    /** Vrai si le commit a été construit avec la politique de redaction et l'analyse courantes. */
    static boolean hasCurrentVersions(Map<String, String> commitUserData) {
        return hasCurrentRedactionPolicy(commitUserData)
                && NexusTextAnalyzer.LEXICAL_ANALYSIS_VERSION.equals(commitUserData.get(COMMIT_LEXICAL_ANALYSIS));
    }

    private static void commit(IndexWriter writer) throws IOException {
        writer.setLiveCommitData(List.of(
                Map.entry(COMMIT_LEXICAL_ANALYSIS, NexusTextAnalyzer.LEXICAL_ANALYSIS_VERSION),
                Map.entry(COMMIT_REDACTION_POLICY, SensitiveContentRedactor.POLICY_VERSION)));
        writer.commit();
    }

    static void validateSearchRequest(UUID projectId, String query, int limit) {
        Objects.requireNonNull(projectId, PROJECT_ID_ARGUMENT);
        Objects.requireNonNull(query, "query");
        if (query.isBlank()) {
            throw new IllegalArgumentException("La requête ne peut pas être vide");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit doit être strictement positif");
        }
    }

    /** Le statut {@code READY} ne prouve pas la version d'un index restauré ou écrit par un autre binaire. */
    private static void requireCurrentVersions(UUID projectId, IndexSearcher searcher) throws IOException {
        DirectoryReader reader = (DirectoryReader) searcher.getIndexReader();
        if (!hasCurrentVersions(reader.getIndexCommit().getUserData())) {
            throw ProjectNotReadyException.incompatibleLexicalIndex(projectId);
        }
    }

    /**
     * Une requête de plusieurs termes exige deux termes par document. Si aucun document ne les
     * porte, une seconde requête retombe sur un seul terme et marque ses résultats.
     */
    static List<LexicalSearchHit> search(UUID projectId, IndexSearcher searcher, String query, int limit)
            throws IOException {
        requireCurrentVersions(projectId, searcher);
        List<Query> termQueries = parseTermQueries(query);
        if (termQueries.isEmpty()) {
            return List.of();
        }
        if (termQueries.size() == 1) {
            return execute(searcher, termQueries.getFirst(), limit, false);
        }
        List<LexicalSearchHit> coordinated = execute(
                searcher, atLeast(COORDINATED_TERMS, termQueries), limit, false);
        return coordinated.isEmpty()
                ? execute(searcher, atLeast(1, termQueries), limit, true)
                : coordinated;
    }

    private static List<LexicalSearchHit> execute(
            IndexSearcher searcher,
            Query query,
            int limit,
            boolean singleTermFallback) throws IOException {
        TopFieldDocs topDocs = searcher.search(query, limit, HIT_ORDER);
        List<LexicalSearchHit> hits = new ArrayList<>(topDocs.scoreDocs.length);
        for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
            Document document = searcher.storedFields().document(scoreDoc.doc);
            hits.add(new LexicalSearchHit(
                    document.get(FIELD_PATH),
                    document.get(FIELD_LANGUAGE),
                    FileCategory.valueOf(document.get(FIELD_CATEGORY)),
                    ((Float) ((FieldDoc) scoreDoc).fields[0]).floatValue(),
                    singleTermFallback));
        }
        return List.copyOf(hits);
    }

    private static Query atLeast(int minimumTerms, List<Query> termQueries) {
        BooleanQuery.Builder builder = new BooleanQuery.Builder();
        for (Query termQuery : termQueries) {
            builder.add(termQuery, BooleanClause.Occur.SHOULD);
        }
        return builder.setMinimumNumberShouldMatch(minimumTerms).build();
    }

    /** Une requête sur les cinq champs par terme analysé unique, dans la borne de termes. */
    private static List<Query> parseTermQueries(String query) throws IOException {
        try (Analyzer analyzer = new NexusTextAnalyzer()) {
            MultiFieldQueryParser parser = new MultiFieldQueryParser(SEARCH_FIELDS, analyzer, FIELD_BOOSTS);
            parser.setDefaultOperator(QueryParser.Operator.OR);
            List<Query> termQueries = new ArrayList<>();
            for (String term : analyzeUniqueTerms(query, analyzer)) {
                termQueries.add(parser.parse(QueryParserBase.escape(term)));
            }
            return termQueries;
        } catch (ParseException exception) {
            throw new IOException("Requête Lucene invalide : " + query, exception);
        }
    }

    static List<String> analyzeUniqueTerms(String query, Analyzer analyzer) throws IOException {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        try (TokenStream tokenStream = analyzer.tokenStream(FIELD_CONTENT, query)) {
            CharTermAttribute termAttribute = tokenStream.addAttribute(CharTermAttribute.class);
            tokenStream.reset();
            while (tokenStream.incrementToken()) {
                terms.add(termAttribute.toString());
                if (terms.size() >= MAX_ANALYZED_QUERY_TERMS) {
                    break;
                }
            }
            tokenStream.end();
        }
        return List.copyOf(terms);
    }

    /** Un document que la redaction refuse est exclu seul ; le reste du lot est indexé. */
    private static Document toLuceneDocumentOrNull(UUID projectId, SearchDocument source) {
        try {
            return toLuceneDocument(projectId, source);
        } catch (OversizedSecretException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Document exclu de l'index lexical : "
                    + source.relativePath() + " (" + OversizedSecretException.PUBLIC_REASON + ")");
            return null;
        }
    }

    private static Document toLuceneDocument(UUID projectId, SearchDocument source) {
        String safeContent = source.safeContent();
        Document document = new Document();
        document.add(new StringField(
                FIELD_DOCUMENT_KEY,
                documentKey(projectId, source.relativePath()),
                Field.Store.NO));
        document.add(new StringField("project_id", projectId.toString(), Field.Store.NO));
        document.add(new StringField(FIELD_PATH, source.relativePath(), Field.Store.YES));
        document.add(new SortedDocValuesField(FIELD_PATH_ORDER, new BytesRef(source.relativePath())));
        document.add(new TextField(FIELD_PATH_TEXT, source.relativePath(), Field.Store.NO));
        document.add(new StringField(FIELD_LANGUAGE, source.language(), Field.Store.YES));
        document.add(new StringField(FIELD_CATEGORY, source.category().name(), Field.Store.YES));
        document.add(new TextField(FIELD_CONTENT, safeContent, Field.Store.NO));
        document.add(new TextField(
                FIELD_CODE_TERMS,
                identifierSearchText(source.relativePath()) + " " + identifierSearchText(safeContent),
                Field.Store.NO));

        for (CodeSymbol symbol : source.symbols()) {
            document.add(new StringField("symbol_exact", symbol.name(), Field.Store.NO));
            document.add(new TextField(FIELD_SYMBOL_NAME, symbol.name(), Field.Store.NO));
            document.add(new StringField("qualified_name_exact", symbol.qualifiedName(), Field.Store.NO));
            document.add(new TextField(FIELD_QUALIFIED_NAME, symbol.qualifiedName(), Field.Store.NO));
            document.add(new TextField(
                    FIELD_CODE_TERMS,
                    identifierSearchText(symbol.name()) + " " + identifierSearchText(symbol.qualifiedName()),
                    Field.Store.NO));
            document.add(new StringField("symbol_kind", symbol.kind().name(), Field.Store.NO));
        }
        return document;
    }

    /** Le découpage lit la forme composée : dans la forme décomposée, une marque séparerait deux lettres. */
    private static String identifierSearchText(String value) {
        String composed = Normalizer.normalize(value, Normalizer.Form.NFC);
        String normalized = LOWER_OR_DIGIT_TO_UPPER.matcher(composed).replaceAll(" ");
        normalized = ACRONYM_TO_WORD.matcher(normalized).replaceAll(" ");
        return NON_ALPHANUMERIC.matcher(normalized).replaceAll(" ").trim();
    }

    private static String documentKey(UUID projectId, String relativePath) {
        return projectId + ":" + relativePath;
    }

    /**
     * Écritures d'une indexation. Le writer est ouvert à la première écriture : une indexation sans
     * changement n'ouvre rien et ne committe rien.
     */
    private final class LuceneSession implements SearchIndexSession {
        private final UUID projectId;
        private IndexResources resources;
        private boolean dirty;
        private boolean closed;

        private LuceneSession(UUID projectId) {
            this.projectId = projectId;
        }

        private IndexWriter writer() throws IOException {
            if (closed) {
                throw new IllegalStateException("La session d'index lexical est fermée");
            }
            if (resources == null) {
                resources = open(projectId);
            }
            return resources.writer();
        }

        /** Vide l'index du projet dans la session ; visible seulement au commit. */
        private void clear() throws IOException {
            writer().deleteAll();
            dirty = true;
        }

        @Override
        public void applyChanges(List<SearchDocument> documents, Set<String> removedPaths) throws IOException {
            Objects.requireNonNull(documents, "documents");
            Objects.requireNonNull(removedPaths, "removedPaths");
            if (documents.isEmpty() && removedPaths.isEmpty()) {
                return;
            }
            IndexWriter writer = writer();
            dirty = true;
            for (String relativePath : removedPaths) {
                writer.deleteDocuments(new Term(FIELD_DOCUMENT_KEY, documentKey(projectId, relativePath)));
            }
            for (SearchDocument document : documents) {
                Term key = new Term(FIELD_DOCUMENT_KEY, documentKey(projectId, document.relativePath()));
                Document lucene = toLuceneDocumentOrNull(projectId, document);
                if (lucene == null) {
                    writer.deleteDocuments(key);
                } else {
                    writer.updateDocument(key, lucene);
                }
            }
        }

        @Override
        public void commit() throws IOException {
            if (dirty) {
                LuceneSearchIndex.commit(writer());
                dirty = false;
            }
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            if (resources != null) {
                // commitOnClose faux : les écritures non committées sont annulées.
                resources.close();
                resources = null;
            }
        }

        /** Fermer le writer sans commit annule les écritures en attente. */
        private IndexResources open(UUID projectId) throws IOException {
            Path indexPath = paths.projectLuceneIndex(projectId);
            PrivateStoragePolicy.ensurePrivateDirectory(paths, indexPath);
            Directory directory = FSDirectory.open(indexPath);
            Analyzer analyzer = new NexusTextAnalyzer();
            IndexWriterConfig configuration = new IndexWriterConfig(analyzer)
                    .setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND)
                    .setCommitOnClose(false);
            try {
                IndexWriter writer = new IndexWriter(directory, configuration);
                return new IndexResources(directory, analyzer, writer);
            } catch (IOException | RuntimeException exception) {
                analyzer.close();
                directory.close();
                throw exception;
            }
        }
    }

    private record IndexResources(Directory directory, Analyzer analyzer, IndexWriter writer)
            implements AutoCloseable {
        @Override
        public void close() throws IOException {
            IOException failure = null;
            try {
                writer.close();
            } catch (IOException exception) {
                failure = exception;
            }
            analyzer.close();
            try {
                directory.close();
            } catch (IOException exception) {
                if (failure == null) {
                    failure = exception;
                } else {
                    failure.addSuppressed(exception);
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }
}
