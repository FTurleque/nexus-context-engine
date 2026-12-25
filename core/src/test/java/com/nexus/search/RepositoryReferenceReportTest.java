package com.nexus.search;

import com.nexus.search.RepositoryReferenceCorpus.Entry;
import com.nexus.search.RepositoryReferenceCorpus.Family;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoryReferenceReportTest {

    private static final String RELEVANT = "src/Relevant.java";
    private static final String OTHER = "src/Other.java";
    private static final String FRENCH_MRR = "langage-naturel-francais\t3\tmrr\t";

    @Test
    void reportsOneLinePerFamilyAndOneOverallLine() {
        List<String> lines = report().toTsv().lines().toList();

        assertEquals(Family.values().length + 2, lines.size());
        assertEquals("famille\trequetes\tprecision@3\trappel@3\tmrr@3\tndcg@3"
                + "\tprecision@10\trappel@10\tmrr@10\tndcg@10", lines.get(0));
        for (Family family : Family.values()) {
            assertTrue(lines.get(family.ordinal() + 1).startsWith(family.id() + "\t1\t"), lines.toString());
        }
        assertTrue(lines.get(lines.size() - 1).startsWith("ensemble\t" + Family.values().length + "\t"));
    }

    @Test
    void ranksBeyondTheCutOffDoNotCount() {
        List<String> ranked = List.of("a", "b", "c", RELEVANT);
        RepositoryReferenceReport report = RepositoryReferenceReport.of(Arrays.stream(Family.values())
                .map(family -> new RepositoryReferenceReport.Result(entry(family), ranked))
                .toList());

        String baseline = report.toBaselineTsv();

        assertTrue(baseline.contains("ensemble\t3\tmrr\t0.000000\n"), baseline);
        assertTrue(baseline.contains("ensemble\t10\tmrr\t0.250000\n"), baseline);
        assertTrue(baseline.contains("ensemble\t10\trappel\t1.000000\n"), baseline);
    }

    @Test
    void acceptsEqualAndHigherValues() {
        RepositoryReferenceReport report = report();
        String equal = report.toBaselineTsv();
        String windowsLineEndings = equal.replace("\n", "\r\n");
        String lowerBaseline = equal.replace(FRENCH_MRR + "0.500000", FRENCH_MRR + "0.499999");

        assertDoesNotThrow(() -> report.requireAtLeast(equal));
        assertDoesNotThrow(() -> report.requireAtLeast(windowsLineEndings));
        assertDoesNotThrow(() -> report.requireAtLeast(lowerBaseline));
    }

    @Test
    void rejectsAValueOneStepBelowTheBaseline() {
        String baseline = report().toBaselineTsv().replace(FRENCH_MRR + "0.500000", FRENCH_MRR + "0.500001");

        String message = failure(baseline);

        for (String expected : List.of("langage-naturel-francais", "mrr@3", "0.500000", "0.500001")) {
            assertTrue(message.contains(expected), message);
        }
    }

    @Test
    void rejectsAFamilyWithoutBaseline() {
        String baseline = report().toBaselineTsv().lines()
                .filter(line -> !line.startsWith("langage-naturel-francais"))
                .collect(Collectors.joining("\n"));

        String message = failure(baseline);

        assertTrue(message.contains("langage-naturel-francais"), message);
        assertTrue(message.contains("sans valeur de référence"), message);
    }

    @Test
    void rejectsABaselineThatDoesNotDescribeTheReport() {
        String baseline = report().toBaselineTsv();

        assertTrue(failure(baseline + "famille-inconnue\t3\tmrr\t0.100000\n").contains("famille-inconnue"));
        assertTrue(failure(baseline + "ensemble\t3\tmrr\t0.100000\n").contains("ensemble"));
        assertTrue(failure(baseline + "ensemble\t3\tmrr\n").contains("ensemble"));
    }

    private static RepositoryReferenceReport report() {
        return RepositoryReferenceReport.of(Arrays.stream(Family.values())
                .map(family -> new RepositoryReferenceReport.Result(entry(family), List.of(OTHER, RELEVANT)))
                .toList());
    }

    private static Entry entry(Family family) {
        return new Entry("requête " + family.id(), family, List.of(RELEVANT));
    }

    private static String failure(String baseline) {
        RepositoryReferenceReport report = report();
        return assertThrows(AssertionError.class, () -> report.requireAtLeast(baseline)).getMessage();
    }
}
