package com.nexus.search;

import com.nexus.search.RepositoryReferenceCorpus.Entry;
import com.nexus.search.RepositoryReferenceCorpus.Family;
import com.nexus.search.evaluation.SearchQualityMetrics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Moyennes par famille de la mesure de référence, comparées à la référence versionnée ou à un point de départ.
 *
 * <p>Les valeurs sont arrondies à {@link #SCALE} décimales avant écriture et comparaison : au-delà, le
 * logarithme du nDCG peut différer d'une plateforme à l'autre. La comparaison n'a aucune tolérance.</p>
 */
final class RepositoryReferenceReport {

    static final List<Integer> CUT_OFFS = List.of(3, 10);
    static final String OVERALL = "ensemble";

    private static final int SCALE = 6;
    private static final int BASELINE_COLUMNS = 4;

    private final Map<Key, BigDecimal> values;
    private final Map<String, Integer> queryCounts;

    private RepositoryReferenceReport(Map<Key, BigDecimal> values, Map<String, Integer> queryCounts) {
        this.values = values;
        this.queryCounts = queryCounts;
    }

    record Result(Entry entry, List<String> rankedPaths) {
        Result {
            rankedPaths = List.copyOf(rankedPaths);
        }
    }

    private enum Metric {
        PRECISION {
            @Override
            double compute(List<String> ranked, Set<String> relevant, int cutOff) {
                return SearchQualityMetrics.precisionAtK(ranked, relevant, cutOff);
            }
        },
        RAPPEL {
            @Override
            double compute(List<String> ranked, Set<String> relevant, int cutOff) {
                return SearchQualityMetrics.recallAtK(ranked, relevant, cutOff);
            }
        },
        MRR {
            @Override
            double compute(List<String> ranked, Set<String> relevant, int cutOff) {
                return SearchQualityMetrics.reciprocalRank(ranked.stream().limit(cutOff).toList(), relevant);
            }
        },
        NDCG {
            @Override
            double compute(List<String> ranked, Set<String> relevant, int cutOff) {
                return SearchQualityMetrics.ndcgAtK(ranked, relevant, cutOff);
            }
        };

        abstract double compute(List<String> ranked, Set<String> relevant, int cutOff);

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private record Key(String family, int cutOff, String metric) {
        String label() {
            return metric + "@" + cutOff;
        }
    }

    static RepositoryReferenceReport of(List<Result> results) {
        Map<Key, BigDecimal> values = new LinkedHashMap<>();
        Map<String, Integer> queryCounts = new LinkedHashMap<>();
        for (Family family : Family.values()) {
            List<Result> familyResults = results.stream()
                    .filter(result -> result.entry().family() == family)
                    .toList();
            aggregate(family.id(), familyResults, values, queryCounts);
        }
        aggregate(OVERALL, results, values, queryCounts);
        return new RepositoryReferenceReport(values, queryCounts);
    }

    private static void aggregate(
            String family, List<Result> results, Map<Key, BigDecimal> values, Map<String, Integer> queryCounts) {
        queryCounts.put(family, results.size());
        for (int cutOff : CUT_OFFS) {
            for (Metric metric : Metric.values()) {
                double mean = results.stream()
                        .mapToDouble(result -> metric.compute(
                                result.rankedPaths(), Set.copyOf(result.entry().relevantPaths()), cutOff))
                        .average()
                        .orElseThrow(() -> new IllegalStateException("Famille sans résultat : " + family));
                values.put(new Key(family, cutOff, metric.id()),
                        BigDecimal.valueOf(mean).setScale(SCALE, RoundingMode.HALF_UP));
            }
        }
    }

    /** Rapport lisible : une ligne par famille, puis l'ensemble. */
    String toTsv() {
        StringBuilder output = new StringBuilder("famille\trequetes");
        values.keySet().stream()
                .filter(key -> key.family().equals(OVERALL))
                .forEach(key -> output.append('\t').append(key.label()));
        output.append('\n');
        queryCounts.forEach((family, count) -> {
            output.append(family).append('\t').append(count);
            values.forEach((key, value) -> {
                if (key.family().equals(family)) {
                    output.append('\t').append(value.toPlainString());
                }
            });
            output.append('\n');
        });
        return output.toString();
    }

    /** Mêmes valeurs au format de la référence versionnée : famille, K, métrique, valeur. */
    String toBaselineTsv() {
        return values.entrySet().stream()
                .map(entry -> entry.getKey().family() + "\t" + entry.getKey().cutOff() + "\t"
                        + entry.getKey().metric() + "\t" + entry.getValue().toPlainString() + "\n")
                .collect(Collectors.joining());
    }

    /** Échoue si une valeur est sous la référence ou si la référence ne décrit pas exactement ce rapport. */
    void requireAtLeast(String baselineTsv) {
        requireNone("Qualité de recherche sous la référence versionnée :", gaps(baselineTsv, "référence"));
    }

    /** Même exigence envers les valeurs du point de départ, mesurées sur les mêmes fichiers et requêtes. */
    void requireAtLeastStart(String startTsv) {
        requireNone("Qualité de recherche sous le point de départ :", gaps(startTsv, "départ"));
    }

    /** Écarts à la référence versionnée, pour les afficher sans échouer. */
    List<String> gapsToBaseline(String baselineTsv) {
        return gaps(baselineTsv, "référence");
    }

    /** Une ligne par valeur : départ, tête, référence ; « - » quand un côté ne porte pas la valeur. */
    String toComparisonTsv(String startTsv, String baselineTsv) {
        Map<Key, BigDecimal> start = parseBaseline(startTsv, new ArrayList<>());
        Map<Key, BigDecimal> baseline = parseBaseline(baselineTsv, new ArrayList<>());
        StringBuilder output = new StringBuilder("famille\tmetrique\tdepart\ttete\treference\n");
        values.forEach((key, measured) -> output.append(key.family()).append('\t').append(key.label())
                .append('\t').append(printable(start.get(key)))
                .append('\t').append(printable(measured))
                .append('\t').append(printable(baseline.get(key))).append('\n'));
        return output.toString();
    }

    private static String printable(BigDecimal value) {
        return value == null ? "-" : value.toPlainString();
    }

    private static void requireNone(String title, List<String> failures) {
        if (!failures.isEmpty()) {
            throw new AssertionError(title + "\n" + String.join("\n", failures));
        }
    }

    private List<String> gaps(String baselineTsv, String side) {
        List<String> failures = new ArrayList<>();
        Map<Key, BigDecimal> baseline = parseBaseline(baselineTsv, failures);
        values.forEach((key, measured) -> {
            BigDecimal reference = baseline.remove(key);
            if (reference == null) {
                failures.add(key.family() + " " + key.label() + " : sans valeur de " + side + ", mesuré " + measured);
            } else if (measured.compareTo(reference) < 0) {
                failures.add(key.family() + " " + key.label() + " : mesuré " + measured.toPlainString()
                        + " < " + side + " " + reference.toPlainString());
            }
        });
        baseline.keySet().forEach(key -> failures.add(
                key.family() + " " + key.label() + " : valeur de " + side + " sans mesure correspondante"));
        return List.copyOf(failures);
    }

    private static Map<Key, BigDecimal> parseBaseline(String baselineTsv, List<String> failures) {
        Map<Key, BigDecimal> baseline = new LinkedHashMap<>();
        for (String line : RepositoryReferenceCorpus.dataLines(baselineTsv)) {
            String[] columns = line.split("\t", -1);
            if (columns.length != BASELINE_COLUMNS) {
                failures.add("ligne de référence invalide : " + line);
                continue;
            }
            Key key = new Key(columns[0], Integer.parseInt(columns[1]), columns[2]);
            if (baseline.putIfAbsent(key, new BigDecimal(columns[3])) != null) {
                failures.add(key.family() + " " + key.label() + " : valeur de référence en double");
            }
        }
        return baseline;
    }
}
