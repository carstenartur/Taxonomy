package com.taxonomy.portfolio.workbench;

import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.architecture.export.CanonicalDiagramExportService;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.OrganizationFragmentUse;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.export.AnalysisDiagramSource;
import com.taxonomy.export.ArchiMateDiagramService;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.SnapshotProvenance;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class SnapshotFragmentImplementationsTest {
    private static final String FAMILY = "RESOURCE_BOOKING";
    private static final String UUID = "731a82df-5f98-4044-b4dc-319624117d22";
    private static final String REQUIREMENT = "The room must be booked.";
    private static final OrganizationFragmentUse USE = new OrganizationFragmentUse("office", "Site office", "parent",
            "Parent department", "local-booking", "Room booking", "System", "repo", "a".repeat(64));

    @Test void serializedArchiMateAndVisioRetainThePinnedPreferenceAsShapeData() throws IOException {
        var graph = graph("CP-1", UUID, false);
        var projection = projection(graph, source(Map.of(FAMILY, USE)));
        assertThat(projection.getLocalImplementations().get("CP-1")).singleElement().satisfies(entry -> {
            assertThat(entry.fragmentId()).isEqualTo(FAMILY);
            assertThat(entry.implementation()).isEqualTo(USE);
        });
        var archi = ArchiMateSnapshotMetadata.from(projection, graph, "b".repeat(64));
        var visio = VisioSnapshotMetadata.from(projection, graph, "b".repeat(64));
        String key = "taxonomy.preferredFragmentImplementations";
        assertThat(archi.elements().get("CP-1").get(key).value())
                .isEqualTo(visio.elements().get("CP-1").get(key).value())
                .contains(FAMILY, ArchitectureFragmentMatch.VERSION, USE.elementId(), USE.targetOrgId(), USE.ruleOrgId(), USE.modelSha256());
        var nativeFiles = new CanonicalDiagramExportService(new VisioDiagramService(), new VisioPackageBuilder(),
                new ArchiMateDiagramService(), new ArchiMateXmlExporter());
        assertThat(new String(nativeFiles.exportAsArchiMate(graph, archi), StandardCharsets.UTF_8))
                .contains(key, USE.elementId(), USE.modelSha256());
        assertThat(visioPage(nativeFiles.exportAsVisio(graph, visio))).contains(USE.elementId(), USE.modelSha256());
        assertThat(graph.nodes()).hasSize(1);
        assertThat(graph.edges()).isEmpty();
    }

    @Test void filteredContainersForeignIdentitiesAndUnpinnedPreferencesAreAbsent() {
        var source = source(Map.of(FAMILY, USE));
        var graph = graph("CP-1", UUID, false);
        var projection = projection(graph, source);
        for (var excluded : List.of(graph("CP-2", UUID, false), graph("CP-1", UUID, true),
                graph("CP-1", "9b9f27d9-7ce9-43c9-ae7f-b86cc0ca50bc", false))) {
            assertThat(projection.localImplementations(excluded)).isEmpty();
            assertThat(ArchiMateSnapshotMetadata.from(projection, excluded, "b".repeat(64)).elements().values())
                    .allMatch(properties -> !properties.containsKey("taxonomy.preferredFragmentImplementations"));
            assertThat(VisioSnapshotMetadata.from(projection, excluded, "b".repeat(64)).elements().values())
                    .allMatch(properties -> !properties.containsKey("taxonomy.preferredFragmentImplementations"));
        }
        assertThat(projection(graph, source(Map.of())).getLocalImplementations()).isEmpty();
        assertThat(SnapshotFragmentImplementations.select(graph, source, REQUIREMENT, "other-repo")).isEmpty();
        assertThat(SnapshotFragmentImplementations.select(graph, source, "Different requirement", "repo")).isEmpty();
    }

    private static AnalysisDiagramSource source(Map<String, OrganizationFragmentUse> frozen) {
        var fragment = new ArchitectureFragmentMatch(FAMILY, ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED, List.of(new ArchitectureFragmentMatch.Role("booking", true,
                ArchitectureFragmentMatch.Finding.PRESENT, new SourceSpan(0, REQUIREMENT.length(), REQUIREMENT))),
                List.of(new ArchitectureFragmentMatch.Binding("CP-1", UUID, "booking")), List.of(), List.of(), List.of(), List.of(), USE);
        var base = RequirementEvidenceRegister.freeze(REQUIREMENT, Map.of(), null, "");
        var register = new RequirementEvidenceRegister(RequirementEvidenceRegister.CURRENT_VERSION, base.sourceSha256(),
                base.passages(), base.witnesses(), base.stopReason(), base.duties(), List.of(), List.of(fragment));
        return new AnalysisDiagramSource("LOCAL", "COMPLETE", "draft", null, null, Map.of(), null, register, frozen);
    }

    private static DiagramModel graph(String code, String uuid, boolean container) {
        return new DiagramModel("Booking", List.of(new DiagramNode(code, "Booking service", "Capabilities", .8, true,
                1, 2, true, null, container, null, null, uuid)), List.of(), new DiagramLayout("LR", false));
    }

    private static Projection projection(DiagramModel graph, AnalysisDiagramSource source) {
        return new Projection(1L, "project", "Project", 2L, "R2", "Booking", REQUIREMENT, "snapshot", null, null,
                "LOCAL", "model", "desk", "draft", "c".repeat(40), graph, null, Map.of(), Map.of(), List.of(),
                new SnapshotProvenance(3L, "catalogue", "repo", "author", null, false), null, null, Map.of(), source);
    }

    private static String visioPage(byte[] vsdx) throws IOException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(vsdx))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if ("visio/pages/page1.xml".equals(entry.getName()))
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("Missing Visio drawing page");
    }
}
