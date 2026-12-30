package com.nexus.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.context.ContextBundle;
import com.nexus.context.ContextFragmentFactory;
import com.nexus.context.ContextMaterializationBudget;
import com.nexus.context.ContextMaterializationLimits;
import com.nexus.context.FragmentMerger;
import com.nexus.context.model.ContextFragment;
import com.nexus.context.model.ContextItem;
import com.nexus.project.ProjectDescriptor;
import com.nexus.ranking.RankedCandidate;
import com.nexus.security.SafeFileIO;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;
import com.nexus.token.HeuristicTokenEstimator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mesure la part de la redaction dans un contexte réel ({@code AUD-PRF-04}), sans point de mesure en production.
 *
 * <p>Chaque tour ouvre l'application d'un processus durable, demande deux fois le même contexte, puis rejoue la
 * redaction des textes que la matérialisation a redigés : fichiers candidats entiers, puis fragments fusionnés
 * présentés à la sélection. Ce rejeu unique sert aux deux passages : leur part ne diffère que par la
 * matérialisation. Le nombre de fichiers et d'octets rejoués doit égaler celui du budget de
 * matérialisation. Les instructions et les skills, hors du rejeu, restent dans la durée de matérialisation.</p>
 *
 * <p>Le rapport ne contient que des durées, des compteurs et le rang des requêtes : ni contenu, ni chemin, ni
 * requête du dépôt mesuré. Il est écrit dans {@code target/context-redaction-cost-benchmark.json}
 * ({@code nexus.context.redaction.output}).</p>
 */
class ContextRedactionCostBenchmarkTest {

    private static final String CORPUS_PROPERTY = "nexus.context.redaction.corpus";
    private static final String QUERIES = "/corpus/repository-reference-queries.tsv";
    /** Plus petit budget qui demande les 100 candidats que la matérialisation admet. */
    private static final int TOKEN_BUDGET = 4_000;
    private static final int CANDIDATES = 100;
    private static final int WARMUP_ROUNDS = 1;
    private static final int MEASURED_ROUNDS = 5;

    @TempDir
    Path temporaryDirectory;

    @Test
    @EnabledIfSystemProperty(named = CORPUS_PROPERTY, matches = ".+")
    void reportsTheShareOfRedactionInContextsOfAFixedCorpus() throws Exception {
        List<String> queries = firstQueryOfEachFamily();
        Map<String, Object> report = measure(
                Path.of(System.getProperty(CORPUS_PROPERTY)), queries, WARMUP_ROUNDS, MEASURED_ROUNDS);
        Path output = Path.of(System.getProperty("nexus.context.redaction.output",
                "target/context-redaction-cost-benchmark.json")).toAbsolutePath().normalize();
        Files.createDirectories(output.getParent());
        ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        json.writeValue(output.toFile(), report);
        System.out.printf(Locale.ROOT, "NEXUS context redaction cost benchmark: %s%n", report.get("summary"));
    }

    /** Le montage de mesure tourne à chaque build sur un petit projet : contextes égaux, rapport sans donnée. */
    @Test
    void theMeasureServesTheSameContextsAndReportsOnlyDurationsAndCounters() throws Exception {
        Path project = Files.createDirectories(temporaryDirectory.resolve("measured-project"));
        String first = "class InvoiceLedger { String password = \"FAKEFAKEFAKEFAKE\"; }\n";
        String second = "class InvoicePrinter { InvoiceLedger ledger; }\n";
        Files.writeString(project.resolve("InvoiceLedger.java"), first);
        Files.writeString(project.resolve("InvoicePrinter.java"), second);

        Map<String, Object> report = measure(project, List.of("InvoiceLedger"), 0, 2);

        Map<?, ?> query = (Map<?, ?>) ((List<?>) report.get("queries")).getFirst();
        assertEquals(1, query.get("query"));
        for (String pass : List.of("firstPass", "secondPass")) {
            Map<?, ?> measured = (Map<?, ?>) query.get(pass);
            assertEquals(Set.of("totalMs", "materializationMs", "redactionMs", "redactionShare"), measured.keySet());
            assertEquals(Set.of("median", "min", "max"), ((Map<?, ?>) measured.get("redactionMs")).keySet());
        }
        assertEquals(2, query.get("redactedFiles"));
        assertEquals((long) first.length() + second.length(), query.get("redactedBytes"));
        String serialized = new ObjectMapper().writeValueAsString(report);
        for (String leaked : List.of("Invoice", "FAKE", "password", "measured-project", ".java\"")) {
            assertFalse(serialized.contains(leaked), "le rapport cite une donnée du projet mesuré");
        }
    }

    private Map<String, Object> measure(Path corpus, List<String> queries, int warmupRounds, int measuredRounds)
            throws IOException {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("redaction-home"));
        UUID projectId;
        List<List<ContextItem>> expected = new ArrayList<>();
        try (NexusApplication application = NexusApplication.createLongLived(paths)) {
            projectId = application.registerProject(corpus.toRealPath(), "corpus").id();
            application.index(projectId, false, false);
            for (String query : queries) {
                expected.add(context(application, projectId, query).items());
            }
        }
        List<List<Round>> rounds = new ArrayList<>();
        queries.forEach(ignored -> rounds.add(new ArrayList<>()));
        for (int round = 0; round < warmupRounds + measuredRounds; round++) {
            try (NexusApplication application = NexusApplication.createLongLived(paths)) {
                for (int index = 0; index < queries.size(); index++) {
                    Round measured = round(application, projectId, queries.get(index), expected.get(index));
                    if (round >= warmupRounds) {
                        rounds.get(index).add(measured);
                    }
                }
            }
        }
        return report(rounds, warmupRounds, measuredRounds);
    }

    /** Les deux contextes précèdent le rejeu, qui sinon chaufferait la redaction du second. */
    private static Round round(NexusApplication application, UUID projectId, String query, List<ContextItem> expected)
            throws IOException {
        Built first = build(application, projectId, query, expected);
        Built second = build(application, projectId, query, expected);
        Replay replay = replay(application, projectId, query);
        for (Built pass : List.of(first, second)) {
            assertEquals(pass.openedFiles(), replay.files(), "le rejeu ne redige pas les fichiers lus par le contexte");
            assertEquals(pass.readBytes(), replay.bytes(), "le rejeu ne redige pas les octets lus par le contexte");
        }
        return new Round(first, second, replay);
    }

    private static Built build(NexusApplication application, UUID projectId, String query, List<ContextItem> expected) {
        long started = System.nanoTime();
        ContextBundle bundle = context(application, projectId, query);
        double totalMs = millis(System.nanoTime() - started);
        // Booléen : un échec ne doit pas imprimer le contenu du corpus.
        assertTrue(expected.equals(bundle.items()), "la mesure change le contexte servi");
        ContextMaterializationBudget.Snapshot work = bundle.metadata().work().materializationWork();
        return new Built(totalMs, (double) work.elapsedMillis(), work.openedFiles(), work.cumulativeBytes());
    }

    private static ContextBundle context(NexusApplication application, UUID projectId, String query) {
        return application.context(projectId, query, TOKEN_BUDGET, Set.of(), Map.of(), false).bundle();
    }

    private static Replay replay(NexusApplication application, UUID projectId, String query) throws IOException {
        ProjectDescriptor project = application.getProject(projectId);
        List<RankedCandidate> candidates = application.search(projectId, query, CANDIDATES, false).results();
        List<Path> files = candidates.stream().map(candidate -> candidate.candidate().path()).distinct().toList();
        List<String> texts = new ArrayList<>();
        long bytes = 0L;
        for (Path file : files) {
            Path source = project.rootPath().resolve(file);
            // La taille du fichier, comme le budget : le décodage retire une marque d'ordre d'octets.
            bytes += Files.size(source);
            texts.add(SafeFileIO.readStringNoFollow(source));
        }
        List<ContextFragment> fragments = new FragmentMerger().merge(
                new ContextFragmentFactory(new HeuristicTokenEstimator()).create(
                        project, query, candidates, TOKEN_BUDGET, ContextMaterializationLimits.defaults().newBudget()));
        fragments.forEach(fragment -> texts.add(fragment.content()));
        long started = System.nanoTime();
        texts.forEach(ContextRedactionCostBenchmarkTest::redact);
        return new Replay(millis(System.nanoTime() - started), files.size(), bytes);
    }

    private static void redact(String text) {
        try {
            SensitiveContentRedactor.redact(text);
        } catch (OversizedSecretException refused) {
            // Un texte refusé a été parcouru : son coût compte aussi.
            assertFalse(refused.getMessage().isEmpty());
        }
    }

    private static Map<String, Object> report(List<List<Round>> rounds, int warmupRounds, int measuredRounds) {
        List<Map<String, Object>> queries = new ArrayList<>();
        for (List<Round> measured : rounds) {
            Map<String, Object> query = new LinkedHashMap<>();
            query.put("query", queries.size() + 1);
            query.put("redactedFiles", measured.getFirst().replay().files());
            query.put("redactedBytes", measured.getFirst().replay().bytes());
            query.put("firstPass", pass(measured, measured.stream().map(Round::first).toList()));
            query.put("secondPass", pass(measured, measured.stream().map(Round::second).toList()));
            queries.add(query);
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generatedAt", Instant.now().toString());
        report.put("policyVersion", SensitiveContentRedactor.POLICY_VERSION);
        report.put("tokenBudget", TOKEN_BUDGET);
        report.put("warmupRounds", warmupRounds);
        report.put("measuredRounds", measuredRounds);
        report.put("javaVersion", System.getProperty("java.version"));
        report.put("osName", System.getProperty("os.name"));
        report.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        List<Round> all = rounds.stream().flatMap(List::stream).toList();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("firstPass", pass(all, all.stream().map(Round::first).toList()));
        summary.put("secondPass", pass(all, all.stream().map(Round::second).toList()));
        report.put("summary", summary);
        report.put("queries", queries);
        return report;
    }

    private static Map<String, Object> pass(List<Round> rounds, List<Built> built) {
        List<Double> redaction = rounds.stream().map(round -> round.replay().redactionMs()).toList();
        List<Double> shares = new ArrayList<>();
        for (int index = 0; index < built.size(); index++) {
            shares.add(redaction.get(index) / Math.max(1.0d, built.get(index).materializationMs()));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalMs", spread(built.stream().map(Built::totalMs).toList()));
        result.put("materializationMs", spread(built.stream().map(Built::materializationMs).toList()));
        result.put("redactionMs", spread(redaction));
        result.put("redactionShare", spread(shares));
        return result;
    }

    private static Map<String, Double> spread(List<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        Map<String, Double> result = new LinkedHashMap<>();
        result.put("median", sorted.get(sorted.size() / 2));
        result.put("min", sorted.getFirst());
        result.put("max", sorted.getLast());
        return result;
    }

    private static List<String> firstQueryOfEachFamily() throws IOException {
        Map<String, String> byFamily = new LinkedHashMap<>();
        try (var stream = ContextRedactionCostBenchmarkTest.class.getResourceAsStream(QUERIES)) {
            new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .map(line -> line.split("\t"))
                    .forEach(columns -> byFamily.putIfAbsent(columns[1], columns[0]));
        }
        assertTrue(byFamily.size() > 1, "corpus de requêtes incomplet");
        return List.copyOf(byFamily.values());
    }

    private static double millis(long nanos) {
        return nanos / 1_000_000.0d;
    }

    private record Built(double totalMs, double materializationMs, int openedFiles, long readBytes) {
    }

    private record Replay(double redactionMs, int files, long bytes) {
    }

    private record Round(Built first, Built second, Replay replay) {
    }
}
