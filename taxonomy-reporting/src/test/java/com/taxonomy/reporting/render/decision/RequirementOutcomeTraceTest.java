package com.taxonomy.reporting.render.decision;

import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.diagram.*;
import com.taxonomy.dto.*;
import com.taxonomy.export.*;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RequirementOutcomeTraceTest {
    static final String GOAL = "Ohne Freigabe erhält das Amt einen Hinweis.";
    static final String SOURCE = GOAL + " Eine Reservierung darf sich dadurch nicht ändern. Der Zustellweg bleibt offen.";
    private static final Handoff.Branch GUARD = new Handoff.Branch("Freigabe", false, "Ohne Freigabe");

    private static RequirementEvidenceRegister.Witness witness(String node, String peer, String relation, Direction transfer,
                                                              String input, String output, Handoff.Position position) {
        var h = new Handoff(GOAL, "Amt", "Hinweis", input, output, peer, relation, Direction.OUTGOING, transfer, position, GUARD);
        return new RequirementEvidenceRegister.Witness(RequirementEvidenceRegister.Kind.VERIFIED_RELATION, node, List.of(peer),
                relation, Direction.OUTGOING, GOAL, new RequirementEvidenceRegister.Location(RequirementEvidenceRegister.Attribution.EXACT, 0, 0, GOAL.length()),
                RequirementEvidenceRegister.State.CONDITIONAL, "REQUIRED", null, GUARD.conditionQuote(), "Testentscheidung zum Entwurf.", "", null, List.of(), null, h);
    }

    static DecisionRationaleReport report() {
        var base = RequirementEvidenceRegister.freeze(SOURCE, Map.of(), null, null);
        var w = List.of(witness("A","B","PRODUCES",Direction.OUTGOING,"Anfrage","Hinweis bereit",Handoff.Position.START),
                witness("C","B","CONSUMES",Direction.INCOMING,"anderer Eingang","Hinweis archiviert",Handoff.Position.END),
                witness("D","B","CONSUMES",Direction.INCOMING,"Hinweis bereit","Hinweis erhalten",Handoff.Position.END));
        var r = new RequirementEvidenceRegister(6,base.sourceSha256(),base.passages(),w,"",base.duties(),List.of());
        r.requireSource(SOURCE);
        var f = DecisionRationaleTemplateRendererTest.report();
        return new DecisionRationaleReport("Formatprüfung – fiktiver Verwaltungsvorgang", "de", SOURCE, f.status(), f.metadata(),
                f.executiveSummary(),List.of(),List.of(),List.of(),List.of(),List.of(),f.viewContext()).withRequirementEvidence(r);
    }

    @Test
    @EnabledIfSystemProperty(named = "taxonomy.qa.outcome.directory", matches = ".+")
    void writeFormatExamples() throws Exception {
        var dir = Path.of(System.getProperty("taxonomy.qa.outcome.directory"));
        Files.createDirectories(dir);
        var report = report();
        var chapter = new DecisionChapterDiagramRenderer();
        var context = ReportRenderContext.ofPayload(report);
        Files.write(dir.resolve("entscheidungsbericht.docx"), new DecisionRationaleDocxRenderer(chapter).render(report));
        Files.writeString(dir.resolve("entscheidungsbericht.html"), new DecisionRationaleHtmlRenderer(chapter).render(report));
        Files.write(dir.resolve("entscheidungsbericht.json"), new DecisionRationaleJsonRenderer(JsonMapper.builder().build()).render(context).bytes());
        Files.write(dir.resolve("nachweise.csv"), new DecisionEvidenceTable(false).render(context).bytes());
        Files.write(dir.resolve("nachweise.xlsx"), new DecisionEvidenceTable(true).render(context).bytes());

        var nodes = new LinkedHashMap<String,DiagramNode>();
        var edges = new ArrayList<DiagramEdge>();
        for (var w : report.requirementEvidence().witnesses()) {
            var h = w.confirmedHandoff();
            if (h == null) continue;
            var process = new Node(w.nodeCode(),"BP","Vorgang " + w.nodeCode(),"",false);
            var object = new Node(h.peerId(),"IP","Gegenstand " + h.peerId(),"",false);
            nodes.putIfAbsent(process.id(), new DiagramNode(process.id(),process.name(),"Business Processes",.9,false,1));
            nodes.putIfAbsent(object.id(), new DiagramNode(object.id(),object.name(),"Information Products",.9,false,2));
            var c = new Contribution(process,"Testbeitrag",w.quote(),w.condition(),h);
            var d = new Decision(object.id(),RelationSearchModel.Outcome.VERIFIED,"Testbeitrag",w.quote(),Necessity.REQUIRED,w.condition(),"",w.interpretation(),"")
                    .withHandoffConfirmation(true);
            var e = new Edge(c,object,h.type(),h.direction(),d);
            var metadata = new DiagramRelationMetadata(null,RelationOrigin.LLM_SUPPORTED,null,"Testbeleg","","",null,List.of(e));
            edges.add(new DiagramEdge("E" + (edges.size()+1), e.sourceId(),e.targetId(),e.type(),.9,"impact",metadata));
        }
        var graph = new DiagramModel("Fiktiver Verwaltungsvorgang – Formatprüfung",List.copyOf(nodes.values()),edges,new DiagramLayout("LR",true));
        var scene = new LayeredDiagramLayoutService().layout(graph);
        Files.writeString(dir.resolve("modell.svg"),new SvgDiagramRenderer().render(scene,Map.of(),Map.of(),Locale.GERMAN));
        Files.write(dir.resolve("modell.pdf"),new ArchitecturePdfRenderer().renderWorkingView(scene,Map.of(),Map.of(),Locale.GERMAN));
        Files.write(dir.resolve("modell.vsdx"),new VisioPackageBuilder().build(new VisioDiagramService().convert(graph)));
        Files.write(dir.resolve("modell.archimate.xml"),new ArchiMateXmlExporter().export(new ArchiMateDiagramService().convert(graph)));
        Files.write(dir.resolve("modell.sparx.zip"),SparxDiagramHandoff.build(graph,UUID.nameUUIDFromBytes("outcome-trace-fixture".getBytes(StandardCharsets.UTF_8))));
    }

    @Test void frozenScopeSourceAndPathRolesAgreeAcrossHtmlWordJsonCsvAndExcel() throws Exception {
        var report = report(); var r = report.requirementEvidence();
        var trace = r.getOutcomeTrace();
        var outcome = trace.outcomes().getFirst();
        assertEquals(RequirementOutcomeTrace.State.BRANCH_CONSISTENT, outcome.state());
        assertEquals(List.of(0,2), outcome.selectedPath().stream().map(RequirementOutcomeTrace.Step::witnessIndex).toList());
        assertEquals(List.of(1), outcome.additionalSteps().stream().map(RequirementOutcomeTrace.Step::witnessIndex).toList());
        assertEquals("Der Zustellweg bleibt offen.", trace.sourceDecisions().getFirst().quote());
        var scope = r.select(Set.of("A","B","C")).getOutcomeTrace().outcomes().getFirst();
        assertTrue(scope.selectedPath().isEmpty()); assertEquals(RequirementOutcomeTrace.State.PARTIAL, scope.state());
        assertEquals(outcome.id(),scope.id());
        assertEquals(outcome.selectedPath().getFirst().id(),scope.additionalSteps().getFirst().id());
        var ctx = ReportRenderContext.ofPayload(report); var mapper = JsonMapper.builder().build();
        var json = mapper.readTree(new DecisionRationaleJsonRenderer(mapper).render(ctx).bytes());
        assertEquals(2, json.at("/requirementEvidence/outcomeTrace/outcomes/0/selectedPath").size());
        var d = new DecisionChapterDiagramRenderer(); String html = new DecisionRationaleHtmlRenderer(d).render(report);
        try (var doc = new XWPFDocument(new ByteArrayInputStream(new DecisionRationaleDocxRenderer(d).render(report)));
             var text = new XWPFWordExtractor(doc)) {
            for (String value : List.of(org.springframework.web.util.HtmlUtils.htmlUnescape(html),text.getText())) {
                assertTrue(value.contains("Ausgewählter bedingter Nachweispfad"));
                assertTrue(value.contains("Operativ · B → D")); assertTrue(value.contains("Katalog · D CONSUMES → B"));
                assertTrue(value.indexOf("Hinweis erhalten") < value.indexOf("Weitere geprüfte Einzelübergaben"));
                assertTrue(value.contains("Trifft nicht zu")); assertTrue(value.contains("Der Zustellweg bleibt offen."));
            }
        }
        assertTrue(html.contains("href=\"#source_passage_0\""));
        String csv = new String(new DecisionEvidenceTable(false).render(ctx).bytes(), StandardCharsets.UTF_8);
        assertEquals(2, csv.lines().filter(line -> line.startsWith("\"selected_step\"")).count());
        assertEquals(1, csv.lines().filter(line -> line.startsWith("\"additional_step\"")).count());
        try (var xlsx = new XSSFWorkbook(new ByteArrayInputStream(new DecisionEvidenceTable(true).render(ctx).bytes()))) {
            var sheet = xlsx.getSheetAt(0); assertTrue(sheet.getPaneInformation().isFreezePane());
            assertEquals(csv.lines().count(), sheet.getPhysicalNumberOfRows());
            assertNotNull(sheet.getCTWorksheet().getAutoFilter());
        }
    }
}
