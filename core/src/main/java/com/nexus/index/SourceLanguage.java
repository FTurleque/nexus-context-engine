package com.nexus.index;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Registre fermé des langages nommés par NEXUS (BE-0096).
 *
 * <p>Le langage décrit un fichier texte sans décider de son indexation ni garantir d'analyse structurelle.
 * Il vient du nom exact du fichier, de son extension, puis de l'interpréteur de sa première ligne ; à
 * défaut, {@link #TEXT}.</p>
 *
 * <p>Noms, extensions et interpréteurs sont écrits en minuscules et n'appartiennent qu'à un langage.</p>
 */
public enum SourceLanguage {
    JAVA("java", ".java"),
    MARKDOWN("markdown", FileCategory.DOCUMENTATION, ".md", ".mdx", ".markdown"),
    KOTLIN("kotlin", ".kt", ".kts"),
    TYPESCRIPT("typescript", Set.of(".ts", ".tsx", ".mts", ".cts"), Set.of(),
            Set.of("deno", "ts-node", "tsx")),
    JAVASCRIPT("javascript", Set.of(".js", ".jsx", ".mjs", ".cjs"), Set.of(),
            Set.of("node", "nodejs", "bun")),
    PYTHON("python", Set.of(".py", ".pyi", ".pyw"), Set.of(), Set.of("python", "pypy")),
    SQL("sql", ".sql"),

    ASTRO("astro", ".astro"),
    BATCH("batch", ".bat", ".cmd"),
    C("c", ".c", ".h"),
    CLOJURE("clojure", ".clj", ".cljs", ".cljc", ".edn"),
    CMAKE("cmake", Set.of(".cmake"), Set.of("cmakelists.txt"), Set.of()),
    CPP("cpp", ".cc", ".cpp", ".cxx", ".hh", ".hpp", ".hxx", ".ipp"),
    CSHARP("csharp", ".cs", ".csx"),
    CSS("css", ".css", ".scss", ".sass", ".less"),
    DART("dart", ".dart"),
    DOCKERFILE("dockerfile", Set.of(".dockerfile"),
            Set.of("dockerfile", "containerfile"), Set.of()),
    ELIXIR("elixir", Set.of(".ex", ".exs"), Set.of(), Set.of("elixir")),
    ERLANG("erlang", Set.of(".erl", ".hrl"), Set.of(), Set.of("escript")),
    FSHARP("fsharp", ".fs", ".fsi", ".fsx"),
    GO("go", ".go"),
    GRAPHQL("graphql", ".graphql", ".gql"),
    GROOVY("groovy", Set.of(".groovy", ".gradle", ".gvy"),
            Set.of("jenkinsfile"), Set.of("groovy")),
    HASKELL("haskell", Set.of(".hs", ".lhs"), Set.of(), Set.of("runhaskell", "runghc")),
    HCL("hcl", ".tf", ".hcl"),
    HTML("html", ".html", ".htm", ".xhtml"),
    JULIA("julia", Set.of(".jl"), Set.of(), Set.of("julia")),
    LUA("lua", Set.of(".lua"), Set.of(), Set.of("lua", "luajit")),
    MAKEFILE("makefile", Set.of(".mk", ".mak"),
            Set.of("makefile", "gnumakefile"), Set.of("make")),
    NIX("nix", ".nix"),
    OBJECTIVE_C("objective-c", ".m", ".mm"),
    PERL("perl", Set.of(".pl", ".pm"), Set.of(), Set.of("perl")),
    PHP("php", Set.of(".php", ".phtml"), Set.of(), Set.of("php")),
    POWERSHELL("powershell", Set.of(".ps1", ".psm1", ".psd1"), Set.of(),
            Set.of("pwsh", "powershell")),
    PROTOBUF("protobuf", ".proto"),
    R("r", Set.of(".r"), Set.of(), Set.of("rscript")),
    RUBY("ruby", Set.of(".rb", ".rake", ".gemspec"),
            Set.of("gemfile", "rakefile", "podfile", "vagrantfile"), Set.of("ruby", "jruby")),
    RUST("rust", ".rs"),
    SCALA("scala", Set.of(".scala", ".sc", ".sbt"), Set.of(), Set.of("scala")),
    SHELL("shell", Set.of(".sh", ".bash", ".zsh", ".ksh", ".fish"),
            Set.of(".bashrc", ".bash_profile", ".profile", ".zshrc"),
            Set.of("sh", "bash", "zsh", "ksh", "dash", "ash", "fish")),
    SVELTE("svelte", ".svelte"),
    SWIFT("swift", Set.of(".swift"), Set.of(), Set.of("swift")),
    VISUAL_BASIC("visual-basic", ".vb", ".vbs", ".bas"),
    VUE("vue", ".vue"),
    ZIG("zig", ".zig"),

    INI("ini", FileCategory.RESOURCE, Set.of(".ini", ".cfg"), Set.of(".editorconfig", ".gitconfig"), Set.of()),
    JSON("json", FileCategory.RESOURCE, ".json", ".jsonc", ".json5", ".jsonl", ".ipynb"),
    PROPERTIES("properties", FileCategory.RESOURCE, ".properties"),
    TOML("toml", FileCategory.RESOURCE, ".toml"),
    XML("xml", FileCategory.RESOURCE, ".xml", ".xsd", ".xsl", ".xslt", ".svg", ".csproj", ".fsproj",
            ".vbproj", ".vcxproj", ".props", ".targets", ".nuspec", ".resx", ".xaml", ".plist"),
    YAML("yaml", FileCategory.RESOURCE, ".yaml", ".yml"),

    ASCIIDOC("asciidoc", FileCategory.DOCUMENTATION, ".adoc", ".asciidoc"),
    RESTRUCTUREDTEXT("restructuredtext", FileCategory.DOCUMENTATION, ".rst"),
    TEXT("text", FileCategory.OTHER);

    private static final String INTERPRETER_MARK = "#!";
    private static final String ENV_COMMAND = "env";

    private static final Map<String, SourceLanguage> BY_NAME = new HashMap<>();
    private static final Map<String, SourceLanguage> BY_EXTENSION = new HashMap<>();
    private static final Map<String, SourceLanguage> BY_INTERPRETER = new HashMap<>();

    static {
        for (SourceLanguage language : values()) {
            register(BY_NAME, language.fileNames, language);
            register(BY_EXTENSION, language.extensions, language);
            register(BY_INTERPRETER, language.interpreters, language);
        }
    }

    private final String id;
    private final FileCategory category;
    private final Set<String> extensions;
    private final Set<String> fileNames;
    private final Set<String> interpreters;

    SourceLanguage(String id, String... extensions) {
        this(id, FileCategory.SOURCE, extensions);
    }

    SourceLanguage(String id, FileCategory category, String... extensions) {
        this(id, category, Set.of(extensions), Set.of(), Set.of());
    }

    SourceLanguage(String id, Set<String> extensions, Set<String> fileNames, Set<String> interpreters) {
        this(id, FileCategory.SOURCE, extensions, fileNames, interpreters);
    }

    SourceLanguage(
            String id,
            FileCategory category,
            Set<String> extensions,
            Set<String> fileNames,
            Set<String> interpreters) {
        this.id = id;
        this.category = category;
        this.extensions = extensions;
        this.fileNames = fileNames;
        this.interpreters = interpreters;
    }

    public String id() {
        return id;
    }

    /** Catégorie d'un fichier de ce langage quand son chemin n'en impose pas une autre. */
    public FileCategory category() {
        return category;
    }

    /**
     * Langage d'un fichier texte.
     *
     * @param firstLine première ligne du contenu, vide si elle est inconnue ; elle ne sert que si ni le
     *         nom ni l'extension ne donnent de langage
     */
    public static SourceLanguage detect(Path file, String firstLine) {
        String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
        SourceLanguage byName = BY_NAME.get(fileName);
        if (byName != null) {
            return byName;
        }
        int dot = fileName.lastIndexOf('.');
        SourceLanguage byExtension = dot < 0 ? null : BY_EXTENSION.get(fileName.substring(dot));
        if (byExtension != null) {
            return byExtension;
        }
        return BY_INTERPRETER.getOrDefault(interpreter(firstLine), TEXT);
    }

    /** Interpréteur sans chemin ni version : {@code python} pour {@code #!/usr/bin/env -S python3.12 -u}. */
    private static String interpreter(String firstLine) {
        if (!firstLine.startsWith(INTERPRETER_MARK)) {
            return "";
        }
        boolean afterEnv = false;
        for (String word : firstLine.substring(INTERPRETER_MARK.length()).strip().split("\\s+")) {
            boolean envArgument = afterEnv && (word.startsWith("-") || word.contains("="));
            if (!envArgument) {
                String command = word.substring(word.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
                if (!command.equals(ENV_COMMAND)) {
                    return withoutVersion(command);
                }
                afterEnv = true;
            }
        }
        return "";
    }

    private static String withoutVersion(String command) {
        int end = command.length();
        while (end > 0 && (Character.isDigit(command.charAt(end - 1)) || command.charAt(end - 1) == '.')) {
            end--;
        }
        return command.substring(0, end);
    }

    private static void register(Map<String, SourceLanguage> registry, Set<String> keys, SourceLanguage language) {
        for (String key : keys) {
            SourceLanguage previous = registry.put(key, language);
            if (previous != null) {
                throw new IllegalStateException(key + " appartient à " + previous.id + " et à " + language.id);
            }
        }
    }
}
