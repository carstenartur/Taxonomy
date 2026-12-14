package com.taxonomy.portfolio.workbench;

import com.taxonomy.archimate.ArchiMateProperty;
import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.archimate.exchange.ArchiMateReturnProfile;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.CatalogueTerm;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.export.ArchiMateDiagramService;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArchiMateSnapshotMetadataTest {
    private static final String ORIGINAL = "Die Geschäftsstelle prüft die Unterlagen.";
    private static final String DE = "Zentrale Prüfung der eingegangenen Unterlagen und Geschäftsvorgänge";
    private static final DiagramModel GRAPH = new DiagramModel("Review", List.of(
            new DiagramNode("A", "Review", "Capabilities", .9, true, 1, 0, false, null, false,
                    null, null, null, null, CatalogueTerm.described("Review", DE, "Examine documents.", "Unterlagen prüfen.")),
            new DiagramNode("B", "Case management", "Core Services", .6, false, 2)),
            List.of(new DiagramEdge("relation", "B", "A", "FULFILLS", .7)), new DiagramLayout("LR", true));

    private static Projection projection(String text) {
        var step = new FunctionalDesign.Step("S1", "Geschäftsstelle", "", "prüfen", "Unterlagen", "", "geprüft", "",
                RequirementDuty.Kind.FUNCTION, new SourceSpan(0, ORIGINAL.length(), ORIGINAL));
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PROPOSED,
                List.of(step), List.of(), List.of(), List.of());
        return new Projection(1L, "PROJECT", "Project", 2L, "REQ", "Eingang", text, "snap",
                AnalysisStatus.SUCCESS, Instant.EPOCH, "PRIVATE_PROVIDER", "PRIVATE_MODEL",
                "ws", "branch", "commit", GRAPH, null, Map.of(), Map.of(), List.of(),
                null, null, null, Map.of(), null, Map.of(), design);
    }

    @Test
    void theVisibleLanguageChangesGeometryWithoutChangingCanonicalNamesIdentitiesOrDirection() {
        var service = new ArchiMateDiagramService();
        var reader = new ArchiMateExchangeReader();
        var exporter = new ArchiMateXmlExporter();
        var de = service.convert(GRAPH, ArchiMateSnapshotMetadata.from(projection(ORIGINAL), GRAPH, "hash", Locale.GERMAN));
        var en = service.convert(GRAPH, ArchiMateSnapshotMetadata.from(projection(ORIGINAL), GRAPH, "hash", Locale.ENGLISH));
        assertEquals(DE, de.elements().getFirst().label());
        assertTrue(de.elements().getFirst().documentation().contains("Katalogbeschreibung: Unterlagen prüfen."));
        assertEquals(DE, de.view().nodes().getFirst().label());
        assertTrue(de.view().nodes().getFirst().h() > en.view().nodes().getFirst().h());
        assertEquals("Review", en.elements().getFirst().label());
        assertEquals(ArchiMateProperty.text(StableIdentityHash.sha256(ORIGINAL)), de.properties().get("taxonomy.functionalDesignSourceSha256"));
        assertTrue(de.views().stream().anyMatch(view -> view.name().equals("Fachlicher Ablauf")));
        assertTrue(en.views().stream().anyMatch(view -> view.name().equals("Functional workflow")));
        for (var model : List.of(de, en)) {
            byte[] xml = exporter.export(model);
            assertEquals(model, reader.read(xml));
            assertEquals(GRAPH, reader.toDiagram(reader.read(xml)));
            assertEquals(model.views(), new ArchiMateReturnProfile().review(xml, xml).model().views());
            assertArrayEquals(xml, exporter.export(reader.read(xml)));
        }
    }

    @Test
    void noNotesOrSourceClaimsAreBorrowedFromAnotherRevision() {
        var metadata = ArchiMateSnapshotMetadata.from(projection(ORIGINAL + " Zusatz."), GRAPH, "hash", Locale.GERMAN);
        assertTrue(metadata.reviewViews().isEmpty());
        assertFalse(metadata.properties().containsKey("taxonomy.functionalDesignSourceSha256"));
        assertTrue(metadata.losses().stream().anyMatch(loss -> "functionalDesign".equals(loss.field())));
    }
}
