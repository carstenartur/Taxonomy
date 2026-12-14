package com.taxonomy.workspace.preset;

import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PresetArchitectureTest {
    private static final String COMMIT = "a".repeat(40);
    private static final String SHA256 = "b".repeat(64);
    private static final String TERM = "Records \"A\" \\ $1";

    @Test
    void rendersPinnedGuidanceAndPublishesAReusableGraphOfProposals() {
        var preset = preset("Stores {{records}}");
        String source = PresetArchitecture.render(preset, COMMIT, SHA256);
        assertThat(PresetArchitecture.render(preset, COMMIT, SHA256)).isEqualTo(source);
        var commands = new ArchitectureDslCommands();
        commands.validateReconciledSource(source);
        var fields = ArchitectureBrief.read(commands.model(source)).fields();
        assertThat(fields.get("referenceArchitecture")).contains("office@1.2", COMMIT, SHA256,
                "provider:CUSTOM_OPENAI", "model:example/architecture@rev1");
        assertThat(fields.get("decision")).contains("[records] " + TERM);
        assertThat(fields.get("objective")).isEqualTo("Protect " + TERM);
        assertThat(fields.get("decision")).contains("[reuse] Prefer " + TERM);
        assertThat(fields.get("deliverables")).contains("[owner] Check ownership");
        var publication = ArchitectureBuildingBlocks.publication(source, "archive", "1.2");
        assertThat(publication.description()).isEqualTo("Register of " + TERM);
        var graph = commands.model(publication.graphDsl());
        assertThat(graph.findElement("store").orElseThrow().getDescription()).isEqualTo("Stores " + TERM);
        assertThat(graph.getRelations()).singleElement().satisfies(edge -> {
            assertThat(edge.getStatus()).isEqualTo("proposed");
            assertThat(edge.getProvenance()).isEqualTo("Required for " + TERM);
        });
    }

    @Test
    void rejectsUnknownAndUnterminatedLexiconTokens() {
        for (String token : Set.of("{{missing}}", "{{records", "records}}")) {
            assertThatThrownBy(() -> PresetArchitecture.render(preset(token), COMMIT, SHA256))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lexicon token");
        }
    }

    private ArchitecturePreset preset(String description) {
        var block = new ArchitecturePreset.Block("Archive", "Register of {{records}}", Map.of(
                "service", new ArchitecturePreset.Element("System", "Archive service", "Internal application"),
                "store", new ArchitecturePreset.Element("Component", "Storage", description)),
                Map.of("contains", new ArchitecturePreset.Relation("service", "CONTAINS", "store",
                        "Required for {{records}}")));
        return new ArchitecturePreset("office", "1.2", "Protect {{records}}", Map.of("records", TERM),
                Map.of("reuse", "Prefer {{records}}"), Map.of("owner", "Check ownership"),
                Map.of("archive", block), new ArchitecturePreset.Analysis("CUSTOM_OPENAI", "example/architecture",
                "rev1", "en", Set.of("BP"), true));
    }
}
