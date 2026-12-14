package com.taxonomy.workspace.preset;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ArchitecturePresetBoundaryTest {
    private static ArchitecturePreset.Analysis analysis(String model, Set<String> roots) {
        return new ArchitecturePreset.Analysis("CUSTOM_OPENAI", model, "revision-1", "de", roots, true);
    }

    private static <T> Map<String, T> indexed(int size, IntFunction<T> value) {
        return IntStream.range(0, size).boxed().collect(Collectors.toMap(i -> "id-" + i, value::apply));
    }

    private static ArchitecturePreset preset(int blocks, int elements, int relations) {
        var entries = indexed(blocks, i -> new ArchitecturePreset.Block("Title", "Description",
                indexed(elements, j -> new ArchitecturePreset.Element("SERVICE", "Title", "Description")),
                indexed(relations, j -> new ArchitecturePreset.Relation("id-0", "USES", "id-1", "Reason"))));
        return new ArchitecturePreset("org", "1.0", "Objective", Map.of(), Map.of(), Map.of(),
                entries, analysis("provider/model", Set.of("UA")));
    }

    @Test
    void appliesGraphBudgetsAcrossBlocksAndAcceptsTheExactLimits() {
        assertThat(preset(16, 8, 16).blocks()).hasSize(16);
        assertThatIllegalArgumentException().isThrownBy(() -> preset(0, 0, 0)).withMessageContaining("building blocks");
        assertThatIllegalArgumentException().isThrownBy(() -> preset(17, 2, 1)).withMessageContaining("building blocks");
        assertThatIllegalArgumentException().isThrownBy(() -> preset(3, 43, 1)).withMessageContaining("128 elements");
        assertThatIllegalArgumentException().isThrownBy(() -> preset(2, 2, 129)).withMessageContaining("256 relations");
    }

    @Test
    void validatesModelAndRootBeforeGeneratingAnalysisRequests() {
        assertThatIllegalArgumentException().isThrownBy(() -> analysis(null, Set.of("UA"))).withMessageContaining("model ID");
        assertThatIllegalArgumentException().isThrownBy(() -> analysis("bad model", Set.of("UA"))).withMessageContaining("model ID");
        assertThatIllegalArgumentException().isThrownBy(() -> analysis("valid", Set.of())).withMessageContaining("taxonomy root");
    }

    @Test
    void validatesIdentifiersAndTextAtTheBoundary() {
        String longest = "a".repeat(64);
        String description = "b".repeat(2048);
        var element = new ArchitecturePreset.Element(longest, "Title", description);
        assertThat(element.description()).isEqualTo(description);
        assertThatIllegalArgumentException().isThrownBy(() -> ArchitecturePreset.identifier(null));
        assertThatIllegalArgumentException().isThrownBy(() -> ArchitecturePreset.identifier(longest + "x"));
        assertThatIllegalArgumentException().isThrownBy(() -> new ArchitecturePreset.Element("A", null, "x"));
        assertThatIllegalArgumentException().isThrownBy(() -> new ArchitecturePreset.Element("A", " ", "x"));
        assertThatIllegalArgumentException().isThrownBy(() -> new ArchitecturePreset.Element("A", "Title", description + "x"));
    }
}
