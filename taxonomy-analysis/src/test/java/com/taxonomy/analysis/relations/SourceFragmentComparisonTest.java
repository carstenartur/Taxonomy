package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.analysis.usecase.PreviewRequirementUseCase;
import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.catalog.snapshot.SemanticCataloguePreview;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Runs the ordinary preview with the shipped workbook. Only the workspace and source stores are fixtures. */
class SourceFragmentComparisonTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String COMMIT = "a".repeat(40), REVISION = "00000000-0000-0000-0000-000000000001";
    private static final Set<String> ROOTS = Set.of("BP", "IP", "BR", "CR");

    private record Example(String id, String fragment, String expect, List<String> targets, String text) {}
    private record Finding(String id, String status, List<String> suggested, List<String> visibleTargets,
                           List<String> boundTargets, int candidates) {}

    @Test void compareOnPublishedBilingualCatalogue() throws Exception {
        var source = new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, "a".repeat(64));
        var captured = AdministrativeFragmentFactorialTest.archive().captureRevision(source, REVISION, Set.of());
        var archives = mock(CatalogueSnapshotService.class);
        when(archives.captureRevision(source, REVISION, Set.of())).thenReturn(captured);
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveUnambiguousContextForRead()).thenReturn(new WorkspaceContext("reader", "desk", "design", "civic"));
        String arm = System.getProperty("fragmentComparisonArm", "source");
        assertThat(arm).isIn("baseline", "vocabulary", "source");
        boolean fragments = !"vocabulary".equals(arm);
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "civic", "desk", "design", COMMIT,
                null, "GIT_CHECKPOINT", "a".repeat(64), REVISION, "standard-v1", CatalogueDefinition.standard().rootCodes(),
                new AnalysisScope(ROOTS, AnalysisMode.FULL, fragments), "1", Map.of(), List.of(), Set.of(), null);
        AnalysisAdmissionModelPort access = (workspace, commit, semanticRevision, scope) -> model;
        var preview = new PreviewRequirementUseCase(access, resolver, (k, v) -> 4000,
                new RetainedCataloguePreview(archives, mock(SemanticCataloguePreview.class)), new CataloguePreviewRelationIndex(archives));
        Example[] cases;
        try (var input = Objects.requireNonNull(getClass().getResourceAsStream("/fragment-review/cases.json"))) {
            cases = JSON.readValue(input, Example[].class);
        }
        String output = System.getProperty("fragmentComparisonFile");
        int warmup = output == null ? 0 : 5;
        int rounds = output == null ? 1 : 20;
        var samples = new long[rounds * cases.length];
        var findings = new ArrayList<Finding>();
        var assertions = new ArrayList<org.junit.jupiter.api.function.Executable>();
        var payloads = new ArrayList<CatalogueAnalysisPreview>();
        for (int round = -warmup; round < rounds; round++) {
            for (int i = 0; i < cases.length; i++) {
                Example example = cases[i];
                var request = new CatalogueAnalysisPreview.Request(example.text(), ROOTS, COMMIT, null, fragments);
                long start = System.nanoTime();
                var response = preview.preview(request);
                long elapsed = System.nanoTime() - start;
                if (round >= 0) samples[round * cases.length + i] = elapsed;
                if (round != rounds - 1) continue;
                var match = response.architectureFragments().stream().filter(m -> m.id().equals(example.fragment())).findFirst();
                var suggested = response.architectureFragments().stream()
                        .filter(m -> m.status() == ArchitectureFragmentMatch.Status.SUGGESTED).map(ArchitectureFragmentMatch::id).toList();
                var nodes = response.nodes().stream().filter(CatalogueAnalysisPreview.Node::architectureCandidate)
                        .map(CatalogueAnalysisPreview.Node::code).toList();
                var bindings = match.stream().flatMap(m -> m.candidates().stream()).map(ArchitectureFragmentMatch.Binding::code).toList();
                String status = match.map(m -> m.status().name()).orElse("ABSENT");
                findings.add(new Finding(example.id(), status, suggested, example.targets().stream().filter(nodes::contains).toList(),
                        bindings, nodes.size()));
                payloads.add(response);
                if ("source".equals(arm)) assertions.add(() -> {
                    if ("NO_SUGGESTION".equals(example.expect())) assertThat(suggested).as(example.id()).isEmpty();
                    else assertThat(status).as(example.id()).isEqualTo(example.expect());
                    if ("SUGGESTED".equals(example.expect())) {
                        assertThat(bindings).as(example.id()).containsAll(example.targets());
                        assertThat(nodes).as(example.id()).containsAll(example.targets());
                    }
                    if (example.id().startsWith("PROC-")) {
                        assertThat(bindings).doesNotContain("IP-1938");
                        assertThat(nodes).doesNotContain("IP-1938");
                    }
                    if ("EXERCISE".equals(example.id())) assertThat(nodes).contains("IP-1938");
                    match.stream().flatMap(m -> m.roles().stream()).filter(r -> r.evidence() != null).forEach(role ->
                            assertThat(example.text().substring(role.evidence().start(), role.evidence().end()))
                                    .isEqualTo(role.evidence().exactText()));
                });
            }
        }
        if (output != null) {
            Path file = Path.of(output).toAbsolutePath();
            Files.createDirectories(file.getParent());
            Arrays.sort(samples);
            var metrics = Map.of("arm", arm, "unit", "nanoseconds", "warmupRounds", warmup, "samples", samples.length,
                    "p50", samples[(samples.length - 1) / 2], "p95", samples[(samples.length * 95 + 99) / 100 - 1],
                    "findings", findings, "workbookSha256", captured.getFirst().catalogueProvenance().workbook().sha256());
            Files.writeString(file, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(metrics));
            Files.writeString(file.resolveSibling(file.getFileName() + ".previews.json"), JSON.writeValueAsString(payloads));
        }
        org.junit.jupiter.api.Assertions.assertAll("Source fragment controls", assertions);
        if ("source".equals(arm)) {
            String recommendation = "The panel evaluates bids. The director approves the contract award recommendation.";
            var proposal = preview.preview(new CatalogueAnalysisPreview.Request(recommendation, ROOTS, COMMIT, null, true));
            assertThat(proposal.architectureFragments()).filteredOn(m -> m.id().equals("PROCUREMENT_AWARD"))
                    .singleElement().extracting(ArchitectureFragmentMatch::status).isEqualTo(ArchitectureFragmentMatch.Status.INCOMPLETE);
            String invitation = "Die Stelle fordert Angebote an. Sie bewertet die Angebote und entscheidet über den Zuschlag.";
            var tender = preview.preview(new CatalogueAnalysisPreview.Request(invitation, ROOTS, COMMIT, null, true));
            assertThat(tender.architectureFragments()).filteredOn(m -> m.id().equals("PROCUREMENT_AWARD"))
                    .singleElement().satisfies(m -> assertThat(m.candidates()).extracting(ArchitectureFragmentMatch.Binding::code)
                            .contains("BP-1551"));
        }
    }
}
