package com.nexus.cli;

import com.nexus.application.NexusApplication;
import com.nexus.application.NexusConfiguration;
import com.nexus.context.ContextBudgetPolicy;
import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.index.ExternalIndexTooLargeException;
import com.nexus.project.FederatedScopePolicy;
import com.nexus.project.ProjectDescriptor;
import com.nexus.config.ResultLimitPolicy;
import com.nexus.security.ProjectReadException;
import com.nexus.security.PublicDiagnosticPolicy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class NexusCli {

    private static final String CONTEXT_COMMAND = "context";
    private static final String CONTEXT_COMPARE_COMMAND = "context-compare";
    private static final String EXPLAIN_OPTION = "--explain";
    private static final String FEDERATED_CONTEXT_COMMAND = "context-federated";
    private static final String FRESHNESS_COMMAND = "freshness";
    private static final String SYMBOLS_COMMAND = "symbols";
    private static final String USAGES_COMMAND = "usages";

    static final int EXIT_SUCCESS = 0;
    static final int EXIT_RUNTIME_ERROR = 1;
    static final int EXIT_USAGE_ERROR = 2;

    private static final Set<String> COMMANDS = Set.of(
            "project", "index", "minos-import", "search", "search-federated",
            CONTEXT_COMMAND, FEDERATED_CONTEXT_COMMAND, CONTEXT_COMPARE_COMMAND, "inspect", FRESHNESS_COMMAND,
            SYMBOLS_COMMAND, USAGES_COMMAND);

    private static final System.Logger LOGGER = System.getLogger(NexusCli.class.getName());

    private NexusCli() {
    }

    public static void main(String[] args) {
        // Première instruction : NEXUS_LOG_LEVEL règle les journaux, qui restent sur stderr (stdout = données).
        // Un niveau inconnu est signalé par le journal lui-même, au niveau par défaut (WARNING), donc sur stderr.
        NexusConfiguration.applyLogLevelFromEnvironment()
                .ifPresent(warning -> LOGGER.log(System.Logger.Level.WARNING, warning));
        int exitCode = execute(args, System.in, System.out, System.err);
        if (exitCode != EXIT_SUCCESS) {
            System.exit(exitCode);
        }
    }

    static int execute(String[] rawArgs, PrintStream out, PrintStream err) {
        return execute(rawArgs, new ByteArrayInputStream(new byte[0]), out, err);
    }

    static int execute(String[] rawArgs, InputStream input, PrintStream out, PrintStream err) {
        boolean json = Arrays.asList(rawArgs).contains("--json");
        CliRenderer renderer = new CliRenderer(out, err, json);
        try {
            run(withoutJsonFlag(rawArgs), input, renderer);
            return EXIT_SUCCESS;
        } catch (IllegalArgumentException | ExternalIndexTooLargeException exception) {
            renderer.renderError(exception.getMessage(), EXIT_USAGE_ERROR);
            return EXIT_USAGE_ERROR;
        } catch (ProjectReadException unreadable) {
            renderer.renderPublicError(unreadable.publicMessage(), EXIT_RUNTIME_ERROR);
            return EXIT_RUNTIME_ERROR;
        } catch (Exception exception) {
            renderer.renderError(PublicDiagnosticPolicy.causeMessage(exception), EXIT_RUNTIME_ERROR);
            return EXIT_RUNTIME_ERROR;
        }
    }

    private static void run(String[] args, InputStream input, CliRenderer renderer) throws IOException {
        if (args.length == 0 || "--help".equals(args[0]) || "help".equals(args[0])) {
            renderer.renderUsage();
            return;
        }
        if ("--version".equals(args[0]) || "version".equals(args[0])) {
            renderer.renderVersion(version());
            return;
        }
        if (!COMMANDS.contains(args[0])) {
            throw new IllegalArgumentException("Commande inconnue : " + args[0]);
        }
        if (CONTEXT_COMPARE_COMMAND.equals(args[0])) {
            // Opération sans état : NEXUS_HOME n'est ni ouvert ni créé.
            handleContextCompare(args, renderer);
            return;
        }

        try (NexusApplication application = NexusApplication.create(NexusConfiguration.pathsFromEnvironment())) {
            switch (args[0]) {
                case "project" -> handleProject(args, application, renderer);
                case "index" -> handleIndex(args, application, renderer);
                case "minos-import" -> handleMinosImport(args, input, application, renderer);
                case "search" -> handleSearch(args, application, renderer);
                case "search-federated" -> handleFederatedSearch(args, application, renderer);
                case CONTEXT_COMMAND -> handleContext(args, application, renderer);
                case FEDERATED_CONTEXT_COMMAND -> handleFederatedContext(args, application, renderer);
                case "inspect" -> handleInspect(args, application, renderer);
                case FRESHNESS_COMMAND -> handleFreshness(args, application, renderer);
                case SYMBOLS_COMMAND -> handleSymbols(args, application, renderer);
                case USAGES_COMMAND -> handleUsages(args, application, renderer);
                default -> throw new IllegalStateException("Commande validée mais non routée : " + args[0]);
            }
        }
    }

    private static void handleProject(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length < 2) {
            throw new IllegalArgumentException("Commande attendue : project add|list|remove");
        }
        switch (args[1]) {
            case "add" -> {
                if (args.length < 3 || args.length > 4) {
                    throw new IllegalArgumentException("Usage : nexus project add <chemin> [nom] [--json]");
                }
                String name = args.length == 4 ? args[3] : null;
                renderer.renderProject(application.registerProject(Path.of(args[2]), name));
            }
            case "list" -> {
                if (args.length != 2) {
                    throw new IllegalArgumentException("Usage : nexus project list [--json]");
                }
                renderer.renderProjects(application.listProjects());
            }
            case "remove" -> {
                if (args.length != 3) {
                    throw new IllegalArgumentException("Usage : nexus project remove <id-ou-nom> [--json]");
                }
                ProjectDescriptor project = application.resolveProject(args[2]);
                renderer.renderRemovedProject(application.removeProject(project.id()));
            }
            default -> throw new IllegalArgumentException("Commande project inconnue : " + args[1]);
        }
    }

    private static void handleIndex(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length < 2 || args.length > 4) {
            throw new IllegalArgumentException(
                    "Usage : nexus index <id-ou-nom> [--rebuild] [--deep-java] [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        boolean rebuild = false;
        boolean deepJava = false;
        for (int index = 2; index < args.length; index++) {
            switch (args[index]) {
                case "--rebuild" -> rebuild = true;
                case "--deep-java" -> deepJava = true;
                default -> throw new IllegalArgumentException("Option inconnue pour index : " + args[index]);
            }
        }
        NexusApplication.IndexOperation operation = application.index(project.id(), rebuild, deepJava);
        renderer.renderIndex(operation.project(), operation.report());
    }

    private static void handleMinosImport(
            String[] args,
            InputStream input,
            NexusApplication application,
            CliRenderer renderer) throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage : nexus minos-import <id-ou-nom> < export-minos.json [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        String payload = application.readMinosPayload(input);
        if (payload.isBlank()) {
            throw new IllegalArgumentException("Le payload MINOS doit être fourni sur stdin");
        }
        CodeIntelligenceSnapshot snapshot = application.importMinos(project.id(), payload);
        renderer.renderMinosImport(application.getProject(project.id()), snapshot);
    }

    private static void handleSearch(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException(
                    "Usage : nexus search <id-ou-nom> <requête> [--limit N] [--explain] [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        ParsedSearch parsed = parseSearch(args, 2, "search");
        NexusApplication.SearchOperation operation = application.search(
                project.id(), parsed.query(), parsed.limit(), parsed.explain());
        renderer.renderSearch(
                operation.project(), operation.query(), operation.limit(), operation.explain(),
                operation.durationMs(), operation.results());
    }

    private static void handleFederatedSearch(
            String[] args,
            NexusApplication application,
            CliRenderer renderer) throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException(
                    "Usage : nexus search-federated <projet1,projet2,...> <requête> [--limit N] [--explain] [--json]");
        }
        List<UUID> projectIds = resolveProjectScope(application, args[1]);
        ParsedSearch parsed = parseSearch(args, 2, "search-federated");
        NexusApplication.FederatedSearchOperation operation = application.searchAcrossProjects(
                projectIds, parsed.query(), parsed.limit(), parsed.explain());
        renderer.renderFederatedSearch(
                operation.projects(), operation.query(), operation.limit(), operation.explain(),
                operation.durationMs(), operation.results(), operation.unservedProjects());
    }

    private static void handleContext(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException(
                    "Usage : nexus context <id-ou-nom> <requête> [--budget N] [--explain] [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        ParsedContext parsed = parseContext(args, 2, CONTEXT_COMMAND);
        NexusApplication.ContextOperation operation = application.context(
                project.id(), parsed.query(), parsed.budget(), Set.of(), Map.of(), parsed.explain());
        renderer.renderContext(
                operation.project(), operation.query(), operation.explain(), operation.durationMs(), operation.bundle());
    }

    private static void handleFederatedContext(
            String[] args,
            NexusApplication application,
            CliRenderer renderer) throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException(
                    "Usage : nexus context-federated <projet1,projet2,...> <requête> [--budget N] [--explain] [--json]");
        }
        List<UUID> projectIds = resolveProjectScope(application, args[1]);
        ParsedContext parsed = parseContext(args, 2, FEDERATED_CONTEXT_COMMAND);
        NexusApplication.FederatedContextOperation operation = application.contextAcrossProjects(
                projectIds, parsed.query(), parsed.budget(), Set.of(), Map.of(), parsed.explain());
        renderer.renderFederatedContext(
                operation.projects(), operation.query(), operation.explain(), operation.durationMs(), operation.bundle());
    }

    private static void handleContextCompare(String[] args, CliRenderer renderer) throws IOException {
        if (args.length != 3 || args[1].startsWith("--") || args[2].startsWith("--")) {
            throw new IllegalArgumentException("Usage : nexus context-compare <avant.json> <après.json> [--json]");
        }
        renderer.renderContextComparison(ContextCompareCommand.run(args[1], args[2]));
    }

    private static void handleInspect(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage : nexus inspect <id-ou-nom> [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        renderer.renderInspect(project, application.inspect(project.id()));
    }

    private static void handleFreshness(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage : nexus freshness <id-ou-nom> [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        NexusApplication.FreshnessOperation operation = application.freshness(project.id());
        renderer.renderFreshness(operation.project(), operation.freshness(), operation.durationMs());
    }

    private static void handleSymbols(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException("Usage : nexus symbols <id-ou-nom> <requête> [--limit N] [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        ParsedLookup parsed = parseLookup(args, 2, SYMBOLS_COMMAND, "La requête de symboles ne peut pas être vide");
        renderer.renderSymbols(project, parsed.text(),
                application.findSymbols(project.id(), parsed.text(), parsed.limit()));
    }

    private static void handleUsages(String[] args, NexusApplication application, CliRenderer renderer)
            throws IOException {
        if (args.length < 3) {
            throw new IllegalArgumentException("Usage : nexus usages <id-ou-nom> <symbole> [--limit N] [--json]");
        }
        ProjectDescriptor project = application.resolveProject(args[1]);
        ParsedLookup parsed = parseLookup(args, 2, USAGES_COMMAND, "Le symbole recherché ne peut pas être vide");
        renderer.renderUsages(project, parsed.text(),
                application.findUsages(project.id(), parsed.text(), parsed.limit()));
    }

    /** Texte et {@code --limit} : {@code --explain} n'a pas de sens pour une recherche de symboles ou d'usages. */
    private static ParsedLookup parseLookup(String[] args, int start, String command, String emptyMessage) {
        if (Arrays.asList(args).subList(start, args.length).contains(EXPLAIN_OPTION)) {
            throw new IllegalArgumentException("Option inconnue pour " + command + " : --explain");
        }
        ParsedSearch parsed = parseSearch(args, start, command, emptyMessage);
        return new ParsedLookup(parsed.query(), parsed.limit());
    }

    private static ParsedSearch parseSearch(String[] args, int start, String command) {
        return parseSearch(args, start, command, "La requête de recherche ne peut pas être vide");
    }

    private static ParsedSearch parseSearch(String[] args, int start, String command, String emptyMessage) {
        int limit = ResultLimitPolicy.DEFAULT_RESULT_LIMIT;
        boolean explain = false;
        List<String> queryParts = new ArrayList<>();
        for (int index = start; index < args.length; index++) {
            if (EXPLAIN_OPTION.equals(args[index])) {
                explain = true;
            } else if ("--limit".equals(args[index])) {
                if (index + 1 >= args.length) {
                    throw new IllegalArgumentException("--limit attend une valeur entière");
                }
                limit = boundedInteger("--limit", args[++index], ResultLimitPolicy.MAX_RESULT_LIMIT);
            } else if (args[index].startsWith("--")) {
                throw new IllegalArgumentException("Option inconnue pour " + command + " : " + args[index]);
            } else {
                queryParts.add(args[index]);
            }
        }
        return new ParsedSearch(query(queryParts, emptyMessage), limit, explain);
    }

    private static ParsedContext parseContext(String[] args, int start, String command) {
        int budget = ContextBudgetPolicy.DEFAULT_CONTEXT_TOKEN_BUDGET;
        boolean explain = false;
        List<String> queryParts = new ArrayList<>();
        for (int index = start; index < args.length; index++) {
            if (EXPLAIN_OPTION.equals(args[index])) {
                explain = true;
            } else if ("--budget".equals(args[index])) {
                if (index + 1 >= args.length) {
                    throw new IllegalArgumentException("--budget attend une valeur entière");
                }
                budget = boundedInteger(
                        "--budget", args[++index], ContextBudgetPolicy.MAX_CONTEXT_TOKEN_BUDGET);
            } else if (args[index].startsWith("--")) {
                throw new IllegalArgumentException("Option inconnue pour " + command + " : " + args[index]);
            } else {
                queryParts.add(args[index]);
            }
        }
        return new ParsedContext(query(queryParts, "La requête de contexte ne peut pas être vide"), budget, explain);
    }

    private static List<UUID> resolveProjectScope(NexusApplication application, String selectors) {
        List<String> scopeSelectors = Arrays.stream(selectors.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
        if (scopeSelectors.isEmpty()) {
            throw new IllegalArgumentException("La portée fédérée doit contenir au moins un projet");
        }

        FederatedScopePolicy.validateExplicitUuidSelectors(scopeSelectors);
        Set<UUID> ids = new LinkedHashSet<>();
        for (String selector : scopeSelectors) {
            ProjectDescriptor project = application.resolveProject(selector);
            if (ids.add(project.id())) {
                FederatedScopePolicy.validateUniqueCount(ids.size());
            }
        }
        return List.copyOf(ids);
    }

    private static int boundedInteger(String option, String value, int maximum) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0) {
                throw new IllegalArgumentException(option + " doit être strictement positif");
            }
            if (parsed > maximum) {
                throw new IllegalArgumentException(option + " doit être inférieur ou égal à " + maximum);
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(option + " attend une valeur entière : " + value, exception);
        }
    }

    private static String query(List<String> parts, String emptyMessage) {
        String query = String.join(" ", parts).trim();
        if (query.isBlank()) {
            throw new IllegalArgumentException(emptyMessage);
        }
        return query;
    }

    private static String[] withoutJsonFlag(String[] rawArgs) {
        return Arrays.stream(rawArgs)
                .filter(argument -> !"--json".equals(argument))
                .toArray(String[]::new);
    }

    private static String version() {
        String implementationVersion = NexusCli.class.getPackage().getImplementationVersion();
        return implementationVersion == null || implementationVersion.isBlank()
                ? "0.0.0-dev"
                : implementationVersion;
    }

    private record ParsedSearch(String query, int limit, boolean explain) {
    }

    private record ParsedLookup(String text, int limit) {
    }

    private record ParsedContext(String query, int budget, boolean explain) {
    }
}
