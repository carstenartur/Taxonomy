package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.RequirementOutcomeTrace;
import com.taxonomy.extension.api.report.*;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionRationaleReportPlugin;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** One rectangular trace schema for the CSV and Excel download entry points. */
public final class DecisionEvidenceTable implements ReportRendererExtension {
    private final boolean excel;
    public DecisionEvidenceTable(boolean excel) { this.excel = excel; }
    @Override public String reportTypeId() { return DecisionRationaleReportPlugin.REPORT_TYPE_ID; }
    @Override public Class<?> reportModelType() { return DecisionRationaleReport.class; }
    @Override public ReportFormatDescriptor descriptor() {
        return excel ? new ReportFormatDescriptor("xlsx", "Excel · Evidence trace", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", true)
                : new ReportFormatDescriptor("csv", "CSV · Evidence trace", "csv", "text/csv", false);
    }

    private static final List<String> HEADER = List.of("row_kind", "requirement_id", "requirement_version_id", "snapshot_id",
            "source_sha256", "report_roots", "id", "outcome_id", "sequence", "status", "kind", "source_quote", "actor", "object",
            "condition", "proposition", "holds", "operational_from", "operational_to", "catalogue_from", "relation", "catalogue_to",
            "input_state", "output_state", "required_evidence", "witness_indices_zero_based", "passage_index_zero_based",
            "start_utf16", "end_utf16_exclusive", "responsible", "reason");
    private static List<String> columns(DecisionRationaleReport report) {
        if (report.administrativeReferences() == null) return HEADER;
        var columns = new ArrayList<>(HEADER);
        columns.addAll(List.of("evidence_scope","administrative_catalogue_revision","source_scheme","external_id",
                "source_title","source_version","source_uri","source_publisher","jurisdiction","source_release_status",
                "matched_terms","external_source_sha256"));
        return columns;
    }

    @Override public ReportRenderResult render(ReportRenderContext context) {
        var report = context.payloadAs(DecisionRationaleReport.class);
        try { return new ReportRenderResult(excel ? workbook(report) : csv(report)); }
        catch (IOException ex) { throw new UncheckedIOException("Cannot export the requirement evidence table", ex); }
    }

    private static void rows(DecisionRationaleReport report, Consumer<List<String>> write) {
        var r = report.requirementEvidence();
        var base = new LinkedHashMap<String,String>();
        var m = report.metadata();
        if (m != null) {
            base.put("requirement_id", Objects.toString(m.requirementId(), ""));
            base.put("requirement_version_id", Objects.toString(m.requirementVersionId(), ""));
            base.put("snapshot_id", m.analysisSnapshotId());
        }
        if (report.scope() != null) base.put("report_roots", String.join(" ", new TreeSet<>(report.scope().reportRoots())));
        if (r != null) base.put("source_sha256", r.sourceSha256());
        var columns = columns(report);
        Consumer<Map<String,String>> row = values -> write.accept(columns.stream()
                .map(key -> Objects.toString(values.getOrDefault(key, base.get(key)), "")).toList());
        row.accept(Map.of("row_kind", "register", "status", r == null ? "NOT_RECORDED" : r.getExtractionStatus()));
        var references = report.administrativeReferences();
        if (references != null) {
            var context = Map.of("row_kind", "administrative_context",
                    "evidence_scope", references.getEvidenceScope(),
                    "administrative_catalogue_revision", references.catalogueRevision());
            row.accept(context);
            for (var source : references.sources()) {
                var values = new LinkedHashMap<>(context);
                values.put("row_kind", "administrative_source");
                values.put("source_scheme", source.scheme());
                values.put("external_id", source.externalId());
                values.put("source_title", source.title());
                values.put("source_version", source.version());
                values.put("source_uri", source.sourceUri());
                values.put("source_publisher", source.publisher());
                values.put("jurisdiction", source.jurisdiction());
                values.put("source_release_status", source.releaseStatus());
                values.put("matched_terms", String.join(" · ", source.matchedTerms()));
                values.put("external_source_sha256", source.sourceSha256());
                row.accept(values);
            }
        }
        if (r == null) return;
        for (var duty : r.duties()) {
            var v = new LinkedHashMap<String,String>();
            v.put("row_kind", "duty"); v.put("id", duty.id()); v.put("kind", duty.kind().name()); v.put("status", duty.state().name());
            v.put("source_quote", duty.span().exactText()); v.put("actor", duty.actor()); v.put("object", duty.object());
            v.put("condition", duty.condition()); v.put("required_evidence", duty.requiredEvidence());
            v.put("start_utf16", Integer.toString(duty.span().start())); v.put("end_utf16_exclusive", Integer.toString(duty.span().end()));
            v.put("witness_indices_zero_based", duty.witnessIndices().stream().map(String::valueOf).collect(Collectors.joining(" ")));
            row.accept(v);
        }
        var trace = r.getOutcomeTrace();
        for (var o : trace.outcomes()) {
            row.accept(Map.of("row_kind", "outcome", "id", o.id(), "source_quote", o.goal(), "actor", o.actor(), "object", o.object(), "status", o.state().name()));
            for (int i = 0; i < o.selectedPath().size(); i++) step(row, o, o.selectedPath().get(i), i + 1, r);
            o.additionalSteps().forEach(s -> step(row, o, s, 0, r));
        }
        for (var d : trace.sourceDecisions()) row.accept(Map.of("row_kind", "source_decision", "status", "OPEN", "source_quote", d.quote(),
                "start_utf16", String.valueOf(d.start()), "end_utf16_exclusive", String.valueOf(d.end())));
        for (var e : r.externalHandoffs()) {
            var v = new LinkedHashMap<String,String>(); v.put("row_kind", "external_handoff"); v.put("status", e.state().name());
            v.put("source_quote", e.requirementQuote()); v.put("actor", e.actorQuote()); v.put("object", e.objectQuote()); v.put("condition", e.condition());
            v.put("operational_from", e.sourceId()); v.put("responsible", e.recipientQuote()); v.put("input_state", e.inputState());
            v.put("output_state", e.outputState()); v.put("reason", e.rationale()); row.accept(v);
        }
        for (int i = 0; i < r.witnesses().size(); i++) {
            var w = r.witnesses().get(i);
            if (w.question().isBlank()) continue;
            var v = new LinkedHashMap<String,String>(); v.put("row_kind", "review_question"); v.put("status", w.state().name());
            v.put("source_quote", w.quote()); v.put("reason", w.question()); v.put("responsible", Objects.toString(w.questionOwner(), ""));
            v.put("witness_indices_zero_based", Integer.toString(i)); row.accept(v);
        }
    }

    private static void step(Consumer<Map<String,String>> row, RequirementOutcomeTrace.Outcome o, RequirementOutcomeTrace.Step s,
                             int sequence, com.taxonomy.dto.RequirementEvidenceRegister register) {
        var t = s.transfer();
        var w = register.witnesses().get(s.witnessIndex());
        var v = new LinkedHashMap<String,String>();
        v.put("row_kind", sequence > 0 ? "selected_step" : "additional_step"); v.put("id", s.id()); v.put("outcome_id", o.id());
        if (sequence > 0) v.put("sequence", Integer.toString(sequence));
        v.put("status", t.state().name()); v.put("kind", t.position().name()); v.put("condition", t.condition()); v.put("source_quote", w.quote());
        if (s.guard() != null) { v.put("proposition", s.guard().propositionQuote()); v.put("holds", s.guard().holds().toString()); }
        v.put("operational_from", t.sourceId()); v.put("operational_to", t.targetId()); v.put("catalogue_from", t.catalogueSourceId());
        v.put("relation", t.catalogueRelation()); v.put("catalogue_to", t.catalogueTargetId()); v.put("input_state", t.inputState());
        v.put("output_state", t.outputState()); v.put("witness_indices_zero_based", Integer.toString(s.witnessIndex()));
        v.put("passage_index_zero_based", Objects.toString(s.passageIndex(), "")); v.put("reason", w.interpretation());
        v.put("start_utf16", Objects.toString(w.location().start(), "")); v.put("end_utf16_exclusive", Objects.toString(w.location().end(), "")); row.accept(v);
    }

    private static byte[] csv(DecisionRationaleReport report) {
        var columns = columns(report);
        var contents = new StringBuilder();
        contents.append(String.join(",", columns)).append(",csv_escaped_columns\r\n");
        rows(report, cells -> {
            var escaped = new ArrayList<String>();
            for (int i = 0; i < cells.size(); i++) {
                String value = cells.get(i);
                // Preserve exact recoverability: this column lists cells with one protective quote prefixed.
                if (!value.isEmpty() && ("=+-@\t\r\n".indexOf(value.charAt(0)) >= 0
                        || !value.isBlank() && "=+-@".indexOf(value.stripLeading().charAt(0)) >= 0)) {
                    value = "'" + value;
                    escaped.add(columns.get(i));
                }
                contents.append('"').append(value.replace("\"", "\"\"")).append("\",");
            }
            contents.append(String.join(" ", escaped)).append("\r\n");
        });
        return contents.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] workbook(DecisionRationaleReport report) throws IOException {
        var columns = columns(report);
        try (var wb = new SXSSFWorkbook(100); var out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Requirement trace");
            var header = sheet.createRow(0);
            var style = wb.createCellStyle(); style.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            var font = wb.createFont(); font.setBold(true); font.setColor(IndexedColors.WHITE.getIndex()); style.setFont(font);
            for (int i = 0; i < columns.size() + 2; i++) {
                String name = i < columns.size() ? columns.get(i) : i == columns.size() ? "logical_row" : "part";
                var cell = header.createCell(i); cell.setCellValue(name); cell.setCellStyle(style);
                sheet.setColumnWidth(i, 256 * (List.of("reason", "source_quote", "required_evidence", "condition", "input_state", "output_state").contains(name) ? 54 : 22));
            }
            sheet.createFreezePane(1, 1);
            var body = wb.createCellStyle();
            body.setWrapText(true);
            body.setVerticalAlignment(VerticalAlignment.TOP);
            int[] logical = {0}, physical = {0};
            rows(report, cells -> {
                logical[0]++;
                // Long fields continue on subsequent physical rows with the same logical_row; every cell stays literal text.
                int[] offsets = new int[cells.size()];
                boolean more;
                int part = 0;
                do {
                    more = false;
                    var row = sheet.createRow(++physical[0]);
                    for (int c = 0; c < cells.size(); c++) {
                        String value = cells.get(c); int start = offsets[c], end = Math.min(value.length(), start + 32767);
                        if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) end--;
                        var cell = row.createCell(c);
                        cell.setCellValue(value.substring(start, end));
                        cell.setCellStyle(body);
                        offsets[c] = end;
                        more |= end < value.length();
                    }
                    row.createCell(cells.size()).setCellValue(logical[0]); row.createCell(cells.size() + 1).setCellValue(++part);
                } while (more);
            });
            sheet.setAutoFilter(new CellRangeAddress(0, physical[0], 0, columns.size() + 1));
            wb.write(out); return out.toByteArray();
        }
    }
}
