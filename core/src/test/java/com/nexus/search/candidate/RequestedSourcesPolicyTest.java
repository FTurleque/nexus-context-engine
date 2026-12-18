package com.nexus.search.candidate;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestedSourcesPolicyTest {

    @Test
    void nullAndEmptyListMeanNoFilter() {
        assertEquals(Set.of(), RequestedSourcesPolicy.parse(null));
        assertEquals(Set.of(), RequestedSourcesPolicy.parse(List.of()));
    }

    @Test
    void caseAndSurroundingBlanksAreIgnored() {
        assertEquals(
                Set.of(CandidateType.INSTRUCTION, CandidateType.SKILL),
                RequestedSourcesPolicy.parse(List.of(" instruction ", "Skill")));
    }

    @Test
    void anEmptyEntryIsIgnoredAmongValidValues() {
        assertEquals(Set.of(CandidateType.FILE), RequestedSourcesPolicy.parse(List.of("", "FILE")));
    }

    @Test
    void onlyEmptyEntriesMeanNoFilter() {
        assertEquals(Set.of(), RequestedSourcesPolicy.parse(List.of("", "  ")));
    }

    @Test
    void unknownValueIsRefusedWithTheTrimmedValue() {
        List<String> requested = List.of(" binary ");
        IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class, () -> RequestedSourcesPolicy.parse(requested));
        assertEquals("Source de contexte inconnue : binary", refused.getMessage());
    }

    @Test
    void nonTextElementIsRefused() {
        List<Object> values = new ArrayList<>();
        values.add("FILE");
        values.add(3);
        assertThrows(IllegalArgumentException.class, () -> RequestedSourcesPolicy.parse(values));
        List<Object> withNull = Arrays.asList("FILE", null);
        assertThrows(IllegalArgumentException.class, () -> RequestedSourcesPolicy.parse(withNull));
    }

    @Test
    void nonCollectionValueIsRefused() {
        IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class, () -> RequestedSourcesPolicy.parse("FILE"));
        assertEquals("requestedSources doit être un tableau", refused.getMessage());
    }

    @Test
    void cardinalityIsBoundedAtTheNumberOfSourceTypes() {
        int maximum = CandidateType.values().length;
        assertEquals(RequestedSourcesPolicy.MAX_REQUESTED_SOURCES, maximum);
        assertEquals(7, maximum);

        List<String> allTypes = Arrays.stream(CandidateType.values()).map(Enum::name).toList();
        assertEquals(Set.of(CandidateType.values()), RequestedSourcesPolicy.parse(allTypes));

        List<String> tooMany = new ArrayList<>(allTypes);
        tooMany.add("FILE");
        IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class, () -> RequestedSourcesPolicy.parse(tooMany));
        assertTrue(refused.getMessage().contains(String.valueOf(maximum)));
    }

    @Test
    void cardinalityIsCheckedBeforeConversion() {
        List<String> tooManyUnknown = new ArrayList<>();
        for (int index = 0; index <= CandidateType.values().length; index++) {
            tooManyUnknown.add("unknown" + index);
        }
        IllegalArgumentException refused = assertThrows(
                IllegalArgumentException.class, () -> RequestedSourcesPolicy.parse(tooManyUnknown));
        assertTrue(refused.getMessage().startsWith("requestedSources doit contenir au plus"));
    }

    @Test
    void resultIsUnmodifiable() {
        Set<CandidateType> result = RequestedSourcesPolicy.parse(List.of("FILE"));
        assertThrows(UnsupportedOperationException.class, () -> result.add(CandidateType.GIT));
    }
}
