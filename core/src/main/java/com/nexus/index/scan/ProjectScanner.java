package com.nexus.index.scan;

import com.nexus.paths.RepositoryPath;

import com.nexus.index.FileCategory;
import com.nexus.index.FileHasher;
import com.nexus.index.ScannedFile;
import com.nexus.index.SourceLanguage;
import com.nexus.security.ProjectFileLimits;
import com.nexus.security.ProjectPathGuard;
import com.nexus.security.ProjectTextDecoder.TextKind;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Parcourt un projet et retient chaque fichier texte non exclu (BE-0096).
 *
 * <p>Exclusions, liens symboliques, taille et budgets sont évalués avant toute ouverture du fichier. La
 * lecture du SHA-256 classe ensuite le contenu par {@link com.nexus.security.ProjectTextDecoder} :
 * l'extension donne un langage, jamais une exclusion.</p>
 */
public final class ProjectScanner {

    /** Compatibilité API : la politique par fichier reste centralisée dans ProjectFileLimits. */
    public static final String MAX_FILE_SIZE_ENVIRONMENT_VARIABLE =
            ProjectFileLimits.MAX_FILE_SIZE_ENVIRONMENT_VARIABLE;
    public static final long DEFAULT_MAX_FILE_SIZE_BYTES =
            ProjectFileLimits.DEFAULT_MAX_FILE_SIZE_BYTES;

    public static final String MAX_FILES_ENVIRONMENT_VARIABLE =
            ProjectScanLimits.MAX_FILES_ENVIRONMENT_VARIABLE;
    public static final String MAX_TOTAL_BYTES_ENVIRONMENT_VARIABLE =
            ProjectScanLimits.MAX_TOTAL_BYTES_ENVIRONMENT_VARIABLE;
    public static final int DEFAULT_MAX_FILES = ProjectScanLimits.DEFAULT_MAX_FILES;
    public static final long DEFAULT_MAX_TOTAL_BYTES = ProjectScanLimits.DEFAULT_MAX_TOTAL_BYTES;

    private final long maxFileSizeBytes;
    private final ProjectScanLimits scanLimits;
    private final ContentReader contentReader;

    /** Scanner aux bornes par défaut ; la composition root passe les bornes résolues. */
    public ProjectScanner() {
        this(ProjectFileLimits.DEFAULT_MAX_FILE_SIZE_BYTES, ProjectScanLimits.defaults());
    }

    public ProjectScanner(long maxFileSizeBytes) {
        this(maxFileSizeBytes, ProjectScanLimits.defaults());
    }

    public ProjectScanner(long maxFileSizeBytes, int maxFiles, long maxTotalBytes) {
        this(maxFileSizeBytes, new ProjectScanLimits(maxFiles, maxTotalBytes));
    }

    public ProjectScanner(long maxFileSizeBytes, ProjectScanLimits scanLimits) {
        this(maxFileSizeBytes, scanLimits, ProjectScanner::readContent);
    }

    ProjectScanner(long maxFileSizeBytes, ProjectScanLimits scanLimits, ContentReader contentReader) {
        if (maxFileSizeBytes <= 0) {
            throw new IllegalArgumentException("maxFileSizeBytes must be greater than zero");
        }
        this.maxFileSizeBytes = maxFileSizeBytes;
        this.scanLimits = Objects.requireNonNull(scanLimits, "scanLimits");
        this.contentReader = Objects.requireNonNull(contentReader, "contentReader");
    }

    /** Seul point d'ouverture du contenu d'un fichier de projet par le scan. */
    @FunctionalInterface
    interface ContentReader {
        ScannedContent read(Path file, long maxBytes, ReadDebit debit) throws IOException;
    }

    /** Débite chaque bloc lu du budget d'octets du scan, et échoue au bloc qui le dépasse. */
    @FunctionalInterface
    interface ReadDebit {
        void consume(int bytes) throws IOException;
    }

    /** Lit un fichier une seule fois : son hash, sa nature et sa première ligne viennent des mêmes blocs. */
    static ScannedContent readContent(Path file, long maxBytes, ReadDebit debit) throws IOException {
        ScannedContent.Observer observer = new ScannedContent.Observer(debit);
        String sha256 = FileHasher.sha256(file, maxBytes, observer).orElse("");
        return observer.finish(sha256);
    }

    public long maxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public int maxFiles() {
        return scanLimits.maxFiles();
    }

    public long maxTotalBytes() {
        return scanLimits.maxTotalBytes();
    }

    public List<ScannedFile> scan(Path projectRoot) throws IOException {
        return scanWithDiagnostics(projectRoot).files();
    }

    public ProjectScanResult scanWithDiagnostics(Path projectRoot) throws IOException {
        ProjectPathGuard pathGuard = new ProjectPathGuard(projectRoot);
        ProjectScanVisitor visitor = new ProjectScanVisitor(pathGuard, maxFileSizeBytes, scanLimits, contentReader);
        Files.walkFileTree(pathGuard.root(), visitor);
        return visitor.result();
    }

    /**
     * Fichier retenu d'après son seul contenu (BE-0096) : vide pour un binaire, jamais faute de langage.
     *
     * @param relativePath chemin parcouru depuis la racine : identité, langage et catégorie
     * @param readableFile chemin réel contrôlé, qui sert aux seules lectures
     */
    static Optional<ScannedFile> toScannedFile(
            Path relativePath, Path readableFile, BasicFileAttributes attributes, ScannedContent content) {
        if (content.kind() == TextKind.BINARY) {
            return Optional.empty();
        }
        SourceLanguage language = SourceLanguage.detect(relativePath, content.firstLine());
        return Optional.of(new ScannedFile(
                readableFile,
                toRepositoryPath(relativePath),
                language.id(),
                attributes.size(),
                content.sha256(),
                attributes.lastModifiedTime().toInstant(),
                estimateTokens(attributes.size()),
                classify(relativePath, language)));
    }

    private static FileCategory classify(Path relativePath, SourceLanguage language) {
        String repositoryPath = toRepositoryPath(relativePath);
        String lowerPath = repositoryPath.toLowerCase(Locale.ROOT);
        String fileName = relativePath.getFileName().toString();
        String lowerFileName = fileName.toLowerCase(Locale.ROOT);

        if (isAgentProfile(lowerPath, lowerFileName)) {
            return FileCategory.AGENT_PROFILE;
        }
        if (isSkillPath(lowerPath)) {
            return FileCategory.SKILL;
        }
        if (isInstructionFile(lowerPath, lowerFileName)) {
            return FileCategory.INSTRUCTION;
        }
        if (language == SourceLanguage.TEXT && lowerFileName.endsWith(".txt")) {
            return FileCategory.DOCUMENTATION;
        }
        if (language.category() == FileCategory.SOURCE && isTestFile(lowerPath, fileName, lowerFileName)) {
            return FileCategory.TEST;
        }
        return language.category();
    }

    private static boolean isTestFile(String lowerPath, String fileName, String lowerFileName) {
        String paddedPath = "/" + lowerPath + "/";
        if (paddedPath.contains("/src/test/")
                || paddedPath.contains("/src/it/")
                || paddedPath.contains("/test/")
                || paddedPath.contains("/tests/")
                || paddedPath.contains("/__tests__/")) {
            return true;
        }
        if (fileName.endsWith("Test.java") || fileName.endsWith("Tests.java") || fileName.endsWith("IT.java")) {
            return true;
        }
        if (fileName.endsWith("Test.kt") || fileName.endsWith("Tests.kt")) {
            return true;
        }
        if (lowerFileName.startsWith("test_") && lowerFileName.endsWith(".py")) {
            return true;
        }
        if (lowerFileName.endsWith("_test.py")) {
            return true;
        }
        return lowerFileName.endsWith(".test.ts")
                || lowerFileName.endsWith(".test.tsx")
                || lowerFileName.endsWith(".spec.ts")
                || lowerFileName.endsWith(".spec.tsx")
                || lowerFileName.endsWith(".test.js")
                || lowerFileName.endsWith(".test.jsx")
                || lowerFileName.endsWith(".spec.js")
                || lowerFileName.endsWith(".spec.jsx");
    }

    private static boolean isAgentProfile(String lowerPath, String lowerFileName) {
        return lowerFileName.endsWith(".md")
                && (lowerPath.startsWith(".github/agents/")
                    || lowerPath.startsWith(".claude/agents/"));
    }

    private static boolean isSkillPath(String lowerPath) {
        return lowerPath.startsWith(".github/skills/")
                || lowerPath.startsWith(".claude/skills/")
                || lowerPath.startsWith(".agents/skills/");
    }

    private static boolean isInstructionFile(String lowerPath, String lowerFileName) {
        return lowerFileName.equals("agents.md")
                || lowerFileName.equals("agent.md")
                || lowerFileName.equals("claude.md")
                || lowerFileName.equals("gemini.md")
                || lowerPath.equals(".github/copilot-instructions.md")
                || (lowerPath.startsWith(".github/instructions/")
                    && lowerFileName.endsWith(".instructions.md"));
    }

    private static int estimateTokens(long sizeBytes) {
        long estimate = Math.max(1L, (sizeBytes + 3L) / 4L);
        return estimate > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) estimate;
    }

    private static String toRepositoryPath(Path path) {
        return RepositoryPath.encode(path);
    }
}
