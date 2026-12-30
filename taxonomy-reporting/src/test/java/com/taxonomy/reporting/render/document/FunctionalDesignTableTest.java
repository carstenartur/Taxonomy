package com.taxonomy.reporting.render.document;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.reporting.api.document.ArchitectureInventory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FunctionalDesignTableTest {
    @Test void patternQuestionsKeepTheirOwnSourceAndReviewLinkWithoutBecomingModelClarifications() throws Exception {
        String original = "Case 📦.\nA shared document must be available.";
        var source = FunctionalDesign.passages(original, java.util.Locale.ENGLISH).getLast();
        var step = new FunctionalDesign.Step("S1", "", "Reader", "Read the document", "document", "", "", "",
                RequirementDuty.Kind.FUNCTION, source, new FunctionalDesign.Derivation(FunctionalDesign.Origin.PATTERN));
        String question = "Who may read the shared document?";
        var design = new FunctionalDesign(StableIdentityHash.sha256(original), FunctionalDesign.Status.PARTIAL,
                List.of(step), List.of(), List.of(), List.of(source), List.of(),
                List.of(new FunctionalDesign.Clarification(source, question)));
        var rows = new java.util.ArrayList<Map<String, String>>();
        FunctionalDesignTable.write(design, rows::add);
        assertThat(rows).extracting(row -> row.get("row_kind")).containsExactly(
                "functional_design", "functional_step", "functional_review_question", "functional_unassessed_source");
        assertThat(rows.get(1)).containsEntry("actor", "").containsEntry("proposal_origin", step.derivation().key());
        assertThat(rows.get(2)).containsEntry("reason", question).containsEntry("source_quote", source.exactText())
                .containsEntry("start_utf16", Integer.toString(source.start()))
                .containsEntry("end_utf16_exclusive", Integer.toString(source.end()))
                .containsEntry("source_sha256", design.sourceSha256());
        var graph = new DiagramModel("Review", List.of(), List.of(), null);
        var report = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(), Map.of(),
                false, null, original, design));
        var csv = new String(new ArchitectureInventoryTable(false).render(report).bytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("functional_review_question", question, source.exactText())
                .doesNotContain("functional_clarification", "functional_gap");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new ArchitectureInventoryTable(true).render(report).bytes()))) {
            var review = wb.getSheet("Review").getRow(2);
            assertThat(review.getCell(1).getStringCellValue()).isEqualTo(question);
            assertThat(review.getCell(3).getStringCellValue()).contains("Q1 [" + source.start() + ", " + source.end() + ")");
            var target = new CellReference(review.getCell(3).getHyperlink().getAddress());
            var row = wb.getSheet(target.getSheetName()).getRow(target.getRow());
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("functional_review_question");
            assertThat(row.getCell(target.getCol()).getStringCellValue()).isEqualTo(source.exactText());
        }
    }

    @Test void recipientCanDistinguishControlFromAnObjectHandoff() throws Exception {
        String original = "A must issue a receipt.\nThen: B (Auditor) must check the receipt.";
        var passages = FunctionalDesign.passages(original, java.util.Locale.ENGLISH);
        var first = FunctionalDesign.Step.explicit("S1", original, passages.getFirst(), null);
        var last = FunctionalDesign.Step.explicit("S2", original, passages.getLast(), first);
        var design = new FunctionalDesign(StableIdentityHash.sha256(original), FunctionalDesign.Status.PARTIAL,
                List.of(first, last), List.of(), List.of(), passages);
        var rows = new java.util.ArrayList<Map<String, String>>();
        FunctionalDesignTable.write(design, rows::add);
        assertThat(rows).extracting(row -> row.get("row_kind"))
                .containsExactly("functional_design", "functional_step", "functional_step",
                        "functional_unassessed_source", "functional_unassessed_source");
        assertThat(rows.get(1)).doesNotContainKey("from_step");
        assertThat(rows.get(2)).containsEntry("id", "S2").containsEntry("from_step", "S1")
                .containsEntry("proposal_origin", "EXPLICIT").containsEntry("role", "Auditor")
                .containsEntry("source_quote", passages.getLast().exactText());
        var graph = new DiagramModel("X", List.of(), List.of(), null);
        var report = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(), Map.of(),
                false, null, original, design));
        var csv = new String(new ArchitectureInventoryTable(false).render(report).bytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("EXPLICIT", "Auditor").doesNotContain("functional_transfer");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new ArchitectureInventoryTable(true).render(report).bytes()))) {
            var sheet = wb.getSheet("Functional design");
            var header = sheet.getRow(0);
            var positions = new java.util.HashMap<String,Integer>();
            header.forEach(c -> positions.put(c.getStringCellValue(), c.getColumnIndex()));
            var second = sheet.getRow(3);
            assertThat(second.getCell(positions.get("id")).getStringCellValue()).isEqualTo("S2");
            assertThat(second.getCell(positions.get("from_step")).getStringCellValue()).isEqualTo("S1");
        }
    }

    @Test void savedDesignRemainsTraceableWithoutCatalogueNodesInBothFormats() throws Exception {
        String original = "A opens a parcel. B checks the parcel.";
        var passages = SourceSpan.passages(original);
        var design = new FunctionalDesign(StableIdentityHash.sha256(original), FunctionalDesign.Status.PARTIAL, List.of(
                new FunctionalDesign.Step("S1", "A", "", "open", "parcel", "", "opened", "", RequirementDuty.Kind.FUNCTION, passages.getFirst()),
                new FunctionalDesign.Step("S2", "B", "", "check", "parcel", "opened", "", "", RequirementDuty.Kind.FUNCTION, passages.getLast())),
                List.of(new FunctionalDesign.Transfer("S1", "S2", "parcel", "opened", new SourceSpan(0, original.length(), original))),
                List.of("Who documents damage?"), List.of());
        var graph = new DiagramModel("X", List.of(), List.of(), null);
        var report = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(), Map.of("snapshot_id", "snap-7"),
                true, null, original, design));
        var csv = new String(new ArchitectureInventoryTable(false).render(report).bytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("functional_transfer", "Who documents damage?", design.sourceSha256(), "snap-7").doesNotContain("architecture_relation");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new ArchitectureInventoryTable(true).render(report).bytes()))) {
            var review = wb.getSheetAt(wb.getActiveSheetIndex());
            assertThat(review.getSheetName()).isEqualTo("Prüfübersicht");
            assertThat(review.getPrintSetup().getPaperSize()).isEqualTo(PrintSetup.A4_PAPERSIZE);
            assertThat(review.getPrintSetup().getLandscape()).isTrue();
            assertThat(review.getPrintSetup().getFitWidth()).isEqualTo((short) 1);
            assertThat(review.getPrintSetup().getFitHeight()).isZero();
            assertThat(review.getRepeatingRows().formatAsString()).isEqualTo("1:1");
            assertThat(review.getPaneInformation().isFreezePane()).isTrue();
            assertThat(review.getRow(2).getCell(1).toString()).isEqualTo("Who documents damage?");
            assertThat(review.getRow(3).getCell(0).toString()).contains("Übergabe", "S1 → S2");
            assertThat(review.getRow(3).getCell(3).toString()).contains("Q3", "[0, " + original.length() + ")");
            for (int i = 1; i <= 5; i++) {
                var target = new CellReference(review.getRow(i).getCell(3).getHyperlink().getAddress());
                assertThat(wb.getSheet(target.getSheetName()).getRow(target.getRow()).getCell(target.getCol()).toString())
                        .isEqualTo(List.of(original, "Who documents damage?", original, passages.getFirst().exactText(),
                                passages.getLast().exactText()).get(i - 1));
            }
            var sheet = wb.getSheet("Fachentwurf");
            assertThat(sheet.getLastRowNum()).isEqualTo(5);
            var head = sheet.getRow(0);
            var fields = new java.util.HashMap<String,Integer>();
            for (var cell : head) fields.put(cell.getStringCellValue(), cell.getColumnIndex());
            var transfer = sheet.getRow(4);
            assertThat(transfer.getCell(fields.get("from_step")).getStringCellValue()).isEqualTo("S1");
            assertThat(transfer.getCell(fields.get("to_step")).getStringCellValue()).isEqualTo("S2");
            assertThat(transfer.getCell(fields.get("source_quote")).getStringCellValue()).isEqualTo(original);
            assertThat(transfer.getCell(fields.get("snapshot_id")).getStringCellValue()).isEqualTo("snap-7");
        }
        var stale = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(), Map.of(), true, null, "changed", design));
        assertThat(new String(new ArchitectureInventoryTable(false).render(stale).bytes(), StandardCharsets.UTF_8))
                .doesNotContain("functional_transfer", design.sourceSha256());
    }

    @Test void sourceRevisionAndDutiesAreLiteralAndLinksFollowPhysicalRows() throws Exception {
        String original = "=open " + "x".repeat(32760) + "📦\nA opens a parcel.";
        var span = new SourceSpan(0, original.length(), original);
        var parcel = new SourceSpan(original.indexOf("A opens"), original.length(), "A opens a parcel.");
        var design = new FunctionalDesign(StableIdentityHash.sha256(original), FunctionalDesign.Status.PROPOSED, List.of(
                new FunctionalDesign.Step("S1", "A", "", "=open", "parcel", "", "", "", RequirementDuty.Kind.FUNCTION, span)),
                List.of(), List.of(), List.of(parcel));
        var duty = new RequirementDuty("d", parcel, RequirementDuty.Kind.FUNCTION, RequirementDuty.Origin.MODEL,
                "A", "parcel", "", "Check the receipt", RequirementDuty.State.OPEN, List.of());
        var register = new RequirementEvidenceRegister(10, design.sourceSha256(), List.of(), List.of(), "", List.of(duty));
        var graph = new DiagramModel("X", List.of(), List.of(), null);
        var report = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(), Map.of(), false,
                register, original, design));
        var csv = new String(new ArchitectureInventoryTable(false).render(report).bytes(), StandardCharsets.UTF_8);
        assertThat(csv).contains("source_requirement", "duty_origin", "required_evidence", "Check the receipt", "'" + original,
                "source_quote action");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new ArchitectureInventoryTable(true).render(report).bytes()))) {
            var source = wb.getSheet("Sources");
            var first = source.getRow(1).getCell(9);
            assertThat(first.getCellType()).isEqualTo(CellType.STRING);
            assertThat(first.toString() + source.getRow(2).getCell(9)).isEqualTo(original);
            var review = wb.getSheet("Review");
            var criterion = review.getRow(4);
            assertThat(criterion.getCell(0).toString()).contains("Criterion", "Open");
            var target = new CellReference(criterion.getCell(3).getHyperlink().getAddress());
            assertThat(target.getSheetName()).isEqualTo("Sources");
            assertThat(target.getRow()).isEqualTo(3);
            assertThat(source.getRow(target.getRow()).getCell(target.getCol()).toString()).isEqualTo(parcel.exactText());
        }
        var stale = new RequirementEvidenceRegister(10, StableIdentityHash.sha256("another"), List.of(), List.of(), "", List.of(duty));
        assertThat(FunctionalDesignTable.duties(design, original, stale)).isEmpty();
    }

    @Test void csvIdentifiesEachProtectivePrefixWithoutChangingLiteralApostrophes() {
        var table = new TabularReportWriter.Table("Example", List.of("condition", "state", "role", "actor"),
                write -> write.accept(List.of("\ufeff=1", "\u00a0＠foo", "'-literal", "a,\"b\"")));
        var csv = new String(TabularReportWriter.csv(table), StandardCharsets.UTF_8);
        assertThat(csv).endsWith("\"'\ufeff=1\",\"'\u00a0＠foo\",\"'-literal\",\"a,\"\"b\"\"\",condition state\r\n");
    }

    @Test void typedQuestionsKeepTheirOwnSourceEvenWhenTheQuestionTextIsIdenticalInBothFormats() throws Exception {
        String original = "A opens a parcel 📦.\nB checks the parcel.";
        var passages = FunctionalDesign.passages(original, java.util.Locale.ENGLISH);
        String question = "=Who checks the \"parcel\", then records 📦 damage?";
        var gaps = List.of("Passage 1: " + question, "Passage 2: " + question, "The source still needs review.");
        var design = new FunctionalDesign(StableIdentityHash.sha256(original), FunctionalDesign.Status.PARTIAL,
                List.of(), List.of(), gaps, passages,
                passages.stream().map(span -> new FunctionalDesign.Clarification(span, question)).toList());
        var rows = new java.util.ArrayList<Map<String,String>>();
        FunctionalDesignTable.write(design, rows::add);
        var questions = rows.stream().filter(row -> "functional_clarification".equals(row.get("row_kind"))).toList();
        assertThat(questions).hasSize(2);
        assertThat(rows.stream().filter(row -> "functional_gap".equals(row.get("row_kind"))).map(row -> row.get("reason")))
                .containsExactlyElementsOf(gaps);
        assertThat(rows.stream().filter(row -> "functional_unassessed_source".equals(row.get("row_kind")))
                .map(row -> row.get("source_quote"))).containsExactlyElementsOf(passages.stream().map(SourceSpan::exactText).toList());
        for (int i = 0; i < passages.size(); i++) {
            var source = passages.get(i);
            assertThat(questions.get(i)).containsEntry("reason", question).containsEntry("status", "PARTIAL")
                    .containsEntry("source_quote", source.exactText()).containsEntry("source_sha256", design.sourceSha256())
                    .containsEntry("start_utf16", Integer.toString(source.start()))
                    .containsEntry("end_utf16_exclusive", Integer.toString(source.end()));
        }
        var graph = new DiagramModel("Questions", List.of(), List.of(), null);
        var report = ReportRenderContext.ofPayload(new ArchitectureInventory(graph, Map.of(), Map.of(),
                Map.of("snapshot_id", "snap-questions"), false, null, original, design));
        var csv = new String(new ArchitectureInventoryTable(false).render(report).bytes(), StandardCharsets.UTF_8);
        var csvQuestions = csv.lines().filter(line -> line.startsWith("\"functional_clarification\",")).toList();
        assertThat(csvQuestions).hasSize(2);
        for (int i = 0; i < passages.size(); i++) {
            var source = passages.get(i);
            assertThat(csvQuestions.get(i)).contains("\"" + source.exactText() + "\"", "\"PARTIAL\"",
                            "\"" + source.start() + "\",\"" + source.end() + "\"", "\"snap-questions\"",
                            "\"'" + question.replace("\"", "\"\"") + "\"")
                    .endsWith(",reason");
        }
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new ArchitectureInventoryTable(true).render(report).bytes()))) {
            var sheet = wb.getSheet("Functional design");
            var fields = new java.util.HashMap<String,Integer>();
            for (var cell : sheet.getRow(0)) fields.put(cell.getStringCellValue(), cell.getColumnIndex());
            int index = 0;
            for (var row : sheet) {
                if (!"functional_clarification".equals(row.getCell(fields.get("row_kind")).getStringCellValue())) continue;
                var source = passages.get(index++);
                var cell = row.getCell(fields.get("reason"));
                assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
                assertThat(cell.getStringCellValue()).isEqualTo(question);
                assertThat(row.getCell(fields.get("source_quote")).getStringCellValue()).isEqualTo(source.exactText());
                assertThat(row.getCell(fields.get("start_utf16")).getStringCellValue()).isEqualTo(Integer.toString(source.start()));
                assertThat(row.getCell(fields.get("end_utf16_exclusive")).getStringCellValue()).isEqualTo(Integer.toString(source.end()));
                assertThat(row.getCell(fields.get("source_sha256")).getStringCellValue()).isEqualTo(design.sourceSha256());
                assertThat(row.getCell(fields.get("snapshot_id")).getStringCellValue()).isEqualTo("snap-questions");
                assertThat(row.getCell(fields.get("status")).getStringCellValue()).isEqualTo("PARTIAL");
            }
            assertThat(index).isEqualTo(2);
        }
    }
}
