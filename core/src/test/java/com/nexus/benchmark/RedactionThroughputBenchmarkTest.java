package com.nexus.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Mesure le coût des passes de jetons à préfixe de {@link SensitiveContentRedactor} ({@code AUD-PRF-30}).
 *
 * <p>Le banc est opt-in ({@code -Dnexus.scale.benchmark.enabled=true}), comme les autres bancs de ce
 * paquet. Sur deux corpus, il mesure {@code redact}, les treize passes de {@code STRUCTURED_TOKENS}
 * sans filtre, puis les mêmes passes précédées, comme dans {@code redact}, d'un {@code contains} de
 * leurs préfixes {@code STRUCTURED_TOKEN_PREFIXES}, et vérifie que les deux variantes rendent le même
 * texte. {@code prefilterGainRatio} est le temps que le pré-filtre retire des passes, rapporté au
 * temps de {@code redact}.</p>
 *
 * <p>Deux autres volets : {@code redact} sur un corpus par format de {@link NonJavaCorpus}, avec les valeurs
 * factices semées et masquées, puis chaque motif hostile de {@link #HOSTILE_PATTERNS} à une taille et au double.
 * {@code scripts/verify-benchmark-thresholds.py} porte les planchers, l'égalité et le rapport admis des deux
 * durées.</p>
 *
 * <p>Le rapport est écrit dans {@code target/redaction-throughput-benchmark.json}
 * ({@code nexus.redaction.benchmark.output}).</p>
 */
@EnabledIfSystemProperty(named = "nexus.scale.benchmark.enabled", matches = "true")
class RedactionThroughputBenchmarkTest {

    private static final String REDACTED = "[REDACTED]";
    private static final int ONE_MEGABYTE = 1 << 20;
    private static final int SYNTHETIC_FILES = 2_000;
    private static final int WARMUP_ROUNDS = 3;
    private static final int MEASURED_ROUNDS = 7;
    private static final int FORMAT_DOCUMENT_CHARS = 8 * 1024;
    private static final int HOSTILE_CHARS = 1 << 19;
    private static final int HOSTILE_ROUNDS = 3;
    private static final Duration HOSTILE_LIMIT = Duration.ofSeconds(20);

    /** Répétitions dont une lecture quadratique quadruplerait le coût à la taille double. */
    private static final List<String> HOSTILE_PATTERNS = List.of(
            "name=", "value=", "name=a&value=b&", "value=y \\\" ", "name=x \\\" value=y ", "value:y \\' ",
            "{\\\"name\\\": \\\"a\\\", ", "\"${a\" ", "curl '\n", "{\"name\":1,", "curl a' \\\nb' \\\n",
            "curl a\" \\\nb\" \\\n", "`\"\" | ConvertTo-SecureString ", " \\\n# curl ", " \\\n\\\n# curl ",
            "{{value: |\n{{}},name: token}}\n", "{{value: |\n\n{{}},name: token}}\n",
            "{{value: |\n# a\n{{}},name: token}}\n");

    @Test
    void measuresStructuredTokenPassesAgainstAPrefixFilter() throws Exception {
        List<Pattern> tokens = redactorList("STRUCTURED_TOKENS").stream().map(Pattern.class::cast).toList();
        List<List<String>> prefixes = redactorList("STRUCTURED_TOKEN_PREFIXES").stream()
                .map(family -> ((List<?>) family).stream().map(String.class::cast).toList())
                .toList();
        assertEquals(prefixes.size(), tokens.size());
        Map<String, List<String>> corpora = new LinkedHashMap<>();
        corpora.put("ordinaryCode1MiB", List.of(ordinaryCode()));
        List<String> synthetic = new ArrayList<>(SYNTHETIC_FILES);
        for (int index = 0; index < SYNTHETIC_FILES; index++) {
            synthetic.add(IndexingHeapPeakBenchmarkTest.javaSource(index, SYNTHETIC_FILES));
        }
        corpora.put("indexingHeapSyntheticCorpus", synthetic);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generatedAt", Instant.now().toString());
        report.put("policyVersion", SensitiveContentRedactor.POLICY_VERSION);
        report.put("measuredRounds", MEASURED_ROUNDS);
        Map<String, Object> results = new LinkedHashMap<>();
        for (var corpus : corpora.entrySet()) {
            results.put(corpus.getKey(), measureCorpus(tokens, prefixes, corpus.getValue()));
        }
        for (NonJavaCorpus format : NonJavaCorpus.values()) {
            results.put(format.id(), measureFormat(format));
        }
        report.put("corpora", results);
        report.put("hostilePatterns", HOSTILE_PATTERNS.stream()
                .map(RedactionThroughputBenchmarkTest::measureHostilePattern)
                .toList());
        report.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        report.put("javaVersion", System.getProperty("java.version"));
        report.put("osName", System.getProperty("os.name"));

        Path output = Path.of(System.getProperty("nexus.redaction.benchmark.output",
                        "target/redaction-throughput-benchmark.json"))
                .toAbsolutePath()
                .normalize();
        Files.createDirectories(output.getParent());
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(output.toFile(), report);
        System.out.printf(Locale.ROOT, "NEXUS redaction throughput benchmark: %s, output=%s%n", results, output);
    }

    private static Map<String, Object> measureCorpus(List<Pattern> tokens, List<List<String>> prefixes,
                                                     List<String> documents) {
        for (String document : documents) {
            assertEquals(tokenPasses(tokens, prefixes, document, false), tokenPasses(tokens, prefixes, document, true));
        }
        long redactNanos = median(() -> {
            for (String document : documents) {
                SensitiveContentRedactor.redact(document);
            }
        });
        long passesNanos = median(() -> {
            for (String document : documents) {
                tokenPasses(tokens, prefixes, document, false);
            }
        });
        long filteredNanos = median(() -> {
            for (String document : documents) {
                tokenPasses(tokens, prefixes, document, true);
            }
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documents", documents.size());
        result.put("chars", documents.stream().mapToLong(String::length).sum());
        result.put("redactMs", millis(redactNanos));
        result.put("structuredTokenPassesMs", millis(passesNanos));
        result.put("prefilteredTokenPassesMs", millis(filteredNanos));
        result.put("tokenPassesShareOfRedact", (double) passesNanos / Math.max(1L, redactNanos));
        result.put("prefilterGainRatio", (double) (passesNanos - filteredNanos) / Math.max(1L, redactNanos));
        return result;
    }

    private static Map<String, Object> measureFormat(NonJavaCorpus format) {
        NonJavaCorpus.Documents documents = format.documents(ONE_MEGABYTE, FORMAT_DOCUMENT_CHARS);
        long masked = 0L;
        for (String document : documents.contents()) {
            String redacted = SensitiveContentRedactor.redact(document);
            assertFalse(redacted.contains(NonJavaCorpus.FAKE_VALUE),
                    "valeur factice restée dans un document " + format.id());
            masked += redacted.split(Pattern.quote(REDACTED), -1).length - 1L;
        }
        long redactNanos = median(() -> documents.contents().forEach(SensitiveContentRedactor::redact));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("documents", documents.contents().size());
        result.put("chars", documents.contents().stream().mapToLong(String::length).sum());
        result.put("redactMs", millis(redactNanos));
        result.put("seededValues", documents.seededValues());
        result.put("maskedValues", masked);
        return result;
    }

    private static Map<String, Object> measureHostilePattern(String pattern) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pattern", pattern);
        result.put("singleMs", millis(bestHostileDuration(pattern, HOSTILE_CHARS)));
        result.put("doubleMs", millis(bestHostileDuration(pattern, 2 * HOSTILE_CHARS)));
        return result;
    }

    /** Meilleure de {@value #HOSTILE_ROUNDS} exécutions sur le motif répété, terminé par une quote ouverte. */
    private static long bestHostileDuration(String pattern, int chars) {
        String content = pattern.repeat(chars / pattern.length()) + "\"";
        long best = Long.MAX_VALUE;
        for (int round = 0; round < HOSTILE_ROUNDS; round++) {
            long started = System.nanoTime();
            assertTimeoutPreemptively(HOSTILE_LIMIT, () -> {
                try {
                    SensitiveContentRedactor.redact(content);
                } catch (OversizedSecretException refused) {
                    // Le refus d'un contenu hostile est aussi un résultat borné.
                    assertFalse(refused.getMessage().isEmpty());
                }
            }, pattern);
            best = Math.min(best, System.nanoTime() - started);
        }
        return best;
    }

    private static List<?> redactorList(String name) throws ReflectiveOperationException {
        Field field = SensitiveContentRedactor.class.getDeclaredField(name);
        field.setAccessible(true);
        return (List<?>) field.get(null);
    }

    private static String tokenPasses(List<Pattern> tokens, List<List<String>> prefixes, String content,
                                      boolean prefilter) {
        String redacted = content;
        for (int index = 0; index < tokens.size(); index++) {
            if (prefilter && !containsAny(redacted, prefixes.get(index))) {
                continue;
            }
            redacted = tokens.get(index).matcher(redacted).replaceAll(REDACTED);
        }
        return redacted;
    }

    private static boolean containsAny(String content, List<String> prefixes) {
        for (String prefix : prefixes) {
            if (content.contains(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** Médiane de {@link #MEASURED_ROUNDS} exécutions après {@link #WARMUP_ROUNDS} tours de chauffe. */
    private static long median(Runnable work) {
        for (int round = 0; round < WARMUP_ROUNDS; round++) {
            work.run();
        }
        long[] durations = new long[MEASURED_ROUNDS];
        for (int round = 0; round < MEASURED_ROUNDS; round++) {
            long started = System.nanoTime();
            work.run();
            durations[round] = System.nanoTime() - started;
        }
        Arrays.sort(durations);
        return durations[MEASURED_ROUNDS / 2];
    }

    private static double millis(long nanos) {
        return nanos / 1_000_000.0d;
    }

    /** 1 Mo de code et de configuration ordinaires, sans secret, assemblé à partir d'un motif fixe. */
    private static String ordinaryCode() {
        String block = """
                package com.example.service;

                import java.util.List;
                import java.util.Map;

                /** Service ordinaire : lit une configuration et calcule un total. */
                public final class OrderService {
                    private final Map<String, Integer> quantities;

                    public OrderService(Map<String, Integer> quantities) {
                        this.quantities = Map.copyOf(quantities);
                    }

                    public int total(List<String> skus) {
                        int total = 0;
                        for (String sku : skus) {
                            total += quantities.getOrDefault(sku, 0);
                        }
                        return total; // ghost-free, no shortcut
                    }
                }

                # Configuration
                server.port=8080
                logging.level.root=INFO
                feature.flags=checkout,search,history
                - name: build
                  run: ./mvnw -B verify
                """;
        StringBuilder content = new StringBuilder(ONE_MEGABYTE + block.length());
        while (content.length() < ONE_MEGABYTE) {
            content.append(block);
        }
        return content.toString();
    }
}
