package com.nexus.exposure;

import com.nexus.exposure.PublicOutputSchema.Channel;
import com.nexus.exposure.PublicOutputSchema.Operation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Déclaration des opérations publiques par canal ; chaque adaptateur compare sa liste réelle à celle-ci. */
class PublicOutputSchemaTest {

    @Test
    void everyMcpToolHasACliAndARestEquivalent() {
        assertEquals(List.of(), PublicOutputSchema.MCP_ONLY_OPERATIONS);
        for (Operation operation : PublicOutputSchema.OPERATIONS) {
            if (!operation.mcp().isEmpty()) {
                assertTrue(!operation.cli().isEmpty() && !operation.rest().isEmpty(), operation.name());
            }
        }
    }

    @Test
    void registrationAndRemovalAreTheDeclaredOperationsAbsentFromMcp() {
        List<String> absent = PublicOutputSchema.OPERATIONS.stream()
                .filter(operation -> operation.mcp().isEmpty() && !operation.rest().isEmpty())
                .map(Operation::name).toList();

        assertEquals(List.of("project add", "project remove"), absent);
        assertEquals(absent, PublicOutputSchema.OPERATIONS_ABSENT_FROM_MCP);
        assertEquals(List.of(), PublicOutputSchema.undeclaredDivergences(PublicOutputSchema.OPERATIONS));
    }

    @Test
    void anUndeclaredDivergenceNamesTheOperation() {
        List<Operation> operations = new ArrayList<>(PublicOutputSchema.OPERATIONS);
        operations.add(new Operation("only-mcp", List.of(), List.of(), List.of("only_mcp")));
        operations.add(new Operation("no-rest", List.of("no-rest"), List.of(), List.of("no_rest")));

        List<String> undeclared = PublicOutputSchema.undeclaredDivergences(operations);

        assertEquals(2, undeclared.size(), undeclared.toString());
        assertTrue(undeclared.getFirst().startsWith("only-mcp :"), undeclared.toString());
        assertTrue(undeclared.getLast().startsWith("no-rest :"), undeclared.toString());
    }

    @Test
    void anOperationAddedToOrMissingFromAChannelIsNamed() {
        List<String> exposed = new ArrayList<>(PublicOutputSchema.OPERATIONS.stream()
                .flatMap(operation -> operation.mcp().stream()).toList());
        assertEquals(List.of(), PublicOutputSchema.undeclaredOperations(Channel.MCP, exposed));

        exposed.remove("find_usages");
        exposed.add("remove_project");

        assertEquals(
                List.of("remove_project : exposée par MCP sans être déclarée",
                        "find_usages : déclarée pour MCP mais absente"),
                PublicOutputSchema.undeclaredOperations(Channel.MCP, exposed));
    }
}
