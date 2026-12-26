package com.nexus.index;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Registre fermé des langages nommés par NEXUS (BE-0096).
 *
 * <p>Le langage décrit un fichier texte ; il ne décide pas de son indexation. Il vient du nom exact du
 * fichier, de son extension, puis de l'interpréteur de sa première ligne ; à défaut, {@link #TEXT}. Il ne
 * garantit pas d'analyse structurelle : celle-ci vient d'un {@link LanguageAnalyzer} ou d'un
 * enrichissement externe tel que SCIP.</p>
 *
 * <p>Noms, extensions et interpréteurs sont écrits en minuscules et n'appartiennent qu'à un langage.</p>
 */
public enum SourceLanguage {
    JAVA("java", FileCategory.SOURCE, Set.of(".java")),
    MARKDOWN("markdown", FileCategory.DOCUMENTATION, Set.of(".md", ".mdx", ".markdown")),
    KOTLIN("kotlin", FileCategory.SOURCE, Set.of(".kt", ".kts")),
    TYPESCRIPT("typescript", FileCategory.SOURCE, Set.of(".ts", ".tsx", ".mts", ".cts"), Set.of(),
            Set.of("deno", "ts-node", "tsx")),
    JAVASCRIPT("javascript", FileCategory.SOURCE, Set.of(".js", ".jsx", ".mjs", ".cjs"), Set.of(),
            Set.of("node", "nodejs", "bun")),
    PYTHON("python", FileCategory.SOURCE, Set.of(".py", ".pyi", ".pyw"), Set.of(), Set.of("python", "pypy")),
    SQL("sql", FileCategory.SOURCE, Set.of(".sql")),

    ASTRO("astro", FileCategory.SOURCE, Set.of(".astro")),
    BATCH("batch", FileCategory.SOURCE, Set.of(".bat", ".cmd")),
    C("c", FileCategory.SOURCE, Set.of(".c", ".h")),
    CLOJURE("clojure", FileCategory.SOURCE, Set.of(".clj", ".cljs", ".cljc", ".edn")),
    CMAKE("cmake", FileCategory.SOURCE, Set.of(".cmake"), Set.of("cmakelists.txt"), Set.of()),
    CPP("cpp", FileCategory.SOURCE, Set.of(".cc", ".cpp", ".cxx", ".hh", ".hpp", ".hxx", ".ipp")),
    CSHARP("csharp", FileCategory.SOURCE, Set.of(".cs", ".csx")),
    CSS("css", FileCategory.SOURCE, Set.of(".css", ".scss", ".sass", ".less")),
    DART("dart", FileCategory.SOURCE, Set.of(".dart")),
    DOCKERFILE("dockerfile", FileCategory.SOURCE, Set.of(".dockerfile"),
            Set.of("dockerfile", "containerfile"), Set.of()),
    ELIXIR("elixir", FileCategory.SOURCE, Set.of(".ex", ".exs"), Set.of(), Set.of("elixir")),
    ERLANG("erlang", FileCategory.SOURCE, Set.of(".erl", ".hrl"), Set.of(), Set.of("escript")),
    FSHARP("fsharp", FileCategory.SOURCE, Set.of(".fs", ".fsi", ".fsx")),
    GO("go", FileCategory.SOURCE, Set.of(".go")),
    GRAPHQL("graphql", FileCategory.SOURCE, Set.of(".graphql", ".gql")),
    GROOVY("groovy", FileCategory.SOURCE, Set.of(".groovy", ".gradle", ".gvy"),
            Set.of("jenkinsfile"), Set.of("groovy")),
    HASKELL("haskell", FileCategory.SOURCE, Set.of(".hs", ".lhs"), Set.of(), Set.of("runhaskell", "runghc")),
    HCL("hcl", FileCategory.SOURCE, Set.of(".tf", ".hcl")),
    HTML("html", FileCategory.SOURCE, Set.of(".html", ".htm", ".xhtml")),
    JULIA("julia", FileCategory.SOURCE, Set.of(".jl"), Set.of(), Set.of("julia")),
    LUA("lua", FileCategory.SOURCE, Set.of(".lua"), Set.of(), Set.of("lua", "luajit")),
    MAKEFILE("makefile", FileCategory.SOURCE, Set.of(".mk", ".mak"),
            Set.of("makefile", "gnumakefile"), Set.of("make")),
    NIX("nix", FileCategory.SOURCE, Set.of(".nix")),
    OBJECTIVE_C("objective-c", FileCategory.SOURCE, Set.of(".m", ".mm")),
    PERL("perl", FileCategory.SOURCE, Set.of(".pl", ".pm"), Set.of(), Set.of("perl")),
    PHP("php", FileCategory.SOURCE, Set.of(".php", ".phtml"), Set.of(), Set.of("php")),
    POWERSHELL("powershell", FileCategory.SOURCE, Set.of(".ps1", ".psm1", ".psd1"), Set.of(),
            Set.of("pwsh", "powershell")),
    PROTOBUF("protobuf", FileCategory.SOURCE, Set.of(".proto")),
    R("r", FileCategory.SOURCE, Set.of(".r"), Set.of(), Set.of("rscript")),
    RUBY("ruby", FileCategory.SOURCE, Set.of(".rb", ".rake", ".gemspec"),
            Set.of("gemfile", "rakefile", "podfile", "vagrantfile"), Set.of("ruby", "jruby")),
    RUST("rust", FileCategory.SOURCE, Set.of(".rs")),
    SCALA("scala", FileCategory.SOURCE, Set.of(".scala", ".sc", ".sbt"), Set.of(), Set.of("scala")),
    SHELL("shell", FileCategory.SOURCE, Set.of(".sh", ".bash", ".zsh", ".ksh", ".fish"),
            Set.of(".bashrc", ".bash_profile", ".profile", ".zshrc"),
            Set.of("sh", "bash", "zsh", "ksh", "dash", "ash", "fish")),
    SVELTE("svelte", FileCategory.SOURCE, Set.of(".svelte")),
    SWIFT("swift", FileCategory.SOURCE, Set.of(".swift"), Set.of(), Set.of("swift")),
    VISUAL_BASIC("visual-basic", FileCategory.SOURCE, Set.of(".vb", ".vbs", ".bas")),
    VUE("vue", FileCategory.SOURCE, Set.of(".vue")),
    ZIG("zig", FileCategory.SOURCE, Set.of(".zig")),

    INI("ini", FileCategory.RESOURCE, Set.of(".ini", ".cfg"), Set.of(".editorconfig", ".gitconfig"), Set.of()),
    JSON("json", FileCategory.RESOURCE, Set.of(".json", ".jsonc", ".json5", ".jsonl", ".ipynb")),
    PROPERTIES("properties", FileCategory.RESOURCE, Set.of(".properties")),
    TOML("toml", FileCategory.RESOURCE, Set.of(".toml")),
    XML("xml", FileCategory.RESOURCE, Set.of(".xml", ".xsd", ".xsl", ".xslt", ".svg", ".csproj", ".fsproj",
            ".vbproj", ".vcxproj", ".props", ".targets", ".nuspec", ".resx", ".xaml", ".plist")),
    YAML("yaml", FileCategory.RESOURCE, Set.of(".yaml", ".yml")),

    ASCIIDOC("asciidoc", FileCategory.DOCUMENTATION, Set.of(".adoc", ".asciidoc")),
    RESTRUCTUREDTEXT("restructuredtext", FileCategory.DOCUMENTATION, Set.of(".rst")),
    TEXT("text", FileCategory.OTHER, Set.of());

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

    SourceLanguage(String id, FileCategory category, Set<String> extensions) {
        this(id, category, extensions, Set.of(), Set.of());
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
