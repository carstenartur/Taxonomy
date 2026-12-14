package com.taxonomy.export;

import com.taxonomy.archimate.ArchiMateExportMetadata;
import com.taxonomy.archimate.ArchiMateModel;
import com.taxonomy.archimate.ArchiMateView;
import com.taxonomy.archimate.exchange.ArchiMateExchangeReader;
import com.taxonomy.archimate.exchange.ArchiMateReturnProfile;
import com.taxonomy.archimate.exchange.ArchiMateSchema;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.exchange.ArchiMateExchangeCodec;
import com.taxonomy.exchange.ExchangeXml;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import javax.xml.XMLConstants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArchiMateFunctionalViewsTest {
    private static final String ORIGINAL = "A prepares a sample & archive.\nB receives the sample.\nC cannot release the sample.\nWho reviews?";
    private static final DiagramModel EMPTY = new DiagramModel("Lab", List.of(), List.of(), new DiagramLayout("LR", true));
    private final ArchiMateXmlExporter exporter = new ArchiMateXmlExporter();
    private final ArchiMateExchangeReader reader = new ArchiMateExchangeReader();

    private static ArchiMateModel model(boolean de) {
        var spans = SourceSpan.passages(ORIGINAL);
        var prepare = new FunctionalDesign.Step("S1", "A", "", "prepare", "sample", "", "prepared", "",
                RequirementDuty.Kind.FUNCTION, spans.get(0));
        var receive = new FunctionalDesign.Step("S2", "B", "", "receive", "sample", "prepared", "held", "",
                RequirementDuty.Kind.FUNCTION, spans.get(1));
        var denial = new FunctionalDesign.Step("S3", "C", "", "cannot release", "sample", "", "", "",
                RequirementDuty.Kind.PROHIBITION, spans.get(2));
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL,
                List.of(prepare, receive, denial), List.of(new FunctionalDesign.Transfer("S1", "S2", "sample",
                "prepared", new SourceSpan(0, spans.get(1).end(), ORIGINAL.substring(0, spans.get(1).end())))),
                List.of("Who records the handover?"), List.of(spans.get(3)));
        var views = ArchiMateFunctionalViews.from(design, ORIGINAL, null, de);
        return new ArchiMateExportMetadata("snapshot", Map.of(), Map.of(), Map.of(), List.of(), views)
                .apply(new ArchiMateDiagramService().convert(EMPTY));
    }

    @Test
    void sourceBoundNotesSurviveStrictAndGenericXmlRoundTripsWithoutInventingArchitecture() {
        var model = model(true);
        var xml = exporter.export(model);
        var imported = reader.read(xml);
        assertEquals(EMPTY, reader.toDiagram(imported));
        assertEquals(model, imported);
        assertArrayEquals(xml, exporter.export(imported));
        assertEquals(4, model.views().size());
        var notes = model.views().stream().flatMap(view -> view.notes().stream()).map(ArchiMateView.Note::label).toList();
        assertTrue(notes.stream().anyMatch(text -> text.startsWith("S3 · Verbot") && text.contains("Quelle Q3")));
        assertTrue(notes.stream().anyMatch(text -> text.startsWith("S1 → S2") && text.contains("Zustand: prepared")));
        assertTrue(notes.contains("Who records the handover?"));
        assertTrue(notes.contains("Fachlich noch offen · Quelle Q5"));
        assertTrue(notes.stream().anyMatch(text -> text.startsWith("Q1 [0, ") && text.endsWith("A prepares a sample & archive.")));
        assertTrue(notes.stream().anyMatch(text -> text.startsWith("Q5 [") && text.endsWith("Who reviews?")));
        var codec = new ArchiMateExchangeCodec();
        var returned = ArchiMateSchema.parse(codec.write(codec.read(xml, "notes", true)));
        assertEquals(0, ExchangeXml.all(returned, ArchiMateSchema.NAMESPACE, "element").size());
        assertEquals(0, ExchangeXml.all(returned, ArchiMateSchema.NAMESPACE, "relationship").size());
        assertEquals(notes, ExchangeXml.all(returned, ArchiMateSchema.NAMESPACE, "node").stream().map(node -> {
            assertEquals("Label", ArchiMateExchangeReader.type(node));
            assertFalse(node.hasAttribute("elementRef"));
            return ExchangeXml.text(node, "label");
        }).toList());
    }

    @Test
    void aNoteMayLoseItsLanguageMarkerOnReviewedReturnButNeverItsText() {
        for (boolean de : List.of(true, false)) {
            var original = model(de);
            byte[] xml = exporter.export(original);
            var document = ExchangeXml.parse(xml);
            var label = ExchangeXml.all(document, ArchiMateSchema.NAMESPACE, "label").getFirst();
            assertEquals(de ? "de" : "en", label.getAttributeNS(XMLConstants.XML_NS_URI, "lang"));
            label.removeAttributeNS(XMLConstants.XML_NS_URI, "lang");
            var profile = new ArchiMateReturnProfile();
            assertEquals(original.views(), profile.review(xml, ExchangeXml.write(document)).model().views());
            assertThrows(IllegalArgumentException.class, () -> reader.read(ExchangeXml.write(document)));
            label.setTextContent("Changed!");
            assertThrows(IllegalArgumentException.class, () -> profile.review(xml, ExchangeXml.write(document)));
            label.getParentNode().removeChild(label);
            assertThrows(IllegalArgumentException.class, () -> profile.review(xml, ExchangeXml.write(document)));
        }
    }

    @Test
    void aLongWorkflowExpandsWithinTheBoundedProfileWithoutClippingOrCollidingCards() {
        var source = new SourceSpan(0, ORIGINAL.length(), ORIGINAL);
        var steps = IntStream.rangeClosed(1, 150).mapToObj(index -> new FunctionalDesign.Step("S" + index, "A", "",
                "check ".repeat(45) + index, "sample", "", "prepared", "", RequirementDuty.Kind.FUNCTION, source)).toList();
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PROPOSED,
                steps, List.of(), List.of(), List.of());
        var views = ArchiMateFunctionalViews.from(design, ORIGINAL, null, false);
        assertTrue(views.size() <= 30);
        assertEquals(steps.stream().map(FunctionalDesign.Step::id).toList(), views.stream()
                .flatMap(view -> view.notes().stream()).map(ArchiMateView.Note::id).filter(id -> id.startsWith("S")).toList());
        for (var view : views) for (var note : view.notes()) {
            for (var other : view.notes()) if (other != note) {
                assertTrue(note.x() + note.w() < other.x() || other.x() + other.w() < note.x()
                        || note.y() + note.h() < other.y() || other.y() + other.h() < note.y());
            }
            if (note.id().startsWith("S")) {
                assertTrue(note.h() > 150);
                assertTrue(note.label().contains("check ".repeat(45) + note.id().substring(1)));
            }
        }
        assertTrue(ArchiMateFunctionalViews.from(design, ORIGINAL + " changed", null, false).isEmpty());
    }
}
