package com.taxonomy.reporting.render.decision;

import com.taxonomy.dto.RequirementOutcomeTrace;
import com.taxonomy.extension.api.report.*;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionRationaleReportPlugin;
import com.taxonomy.reporting.render.document.TabularReportWriter;
import com.taxonomy.reporting.render.document.ArchitectureInventoryTable;
import com.taxonomy.reporting.render.document.FunctionalDesignTable;
import com.taxonomy.reporting.render.document.GuidanceTable;

import java.io.*;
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
        var columns = new ArrayList<>(HEADER);
        if (report.administrativeReferences() != null) {
            columns.addAll(List.of("evidence_scope","administrative_catalogue_revision","source_scheme","external_id",
                    "source_title","source_version","source_uri","source_publisher","jurisdiction","source_release_status",
                    "matched_terms","external_source_sha256"));
            if (report.administrativeReferences().sources().stream().anyMatch(source -> source.model() != null)) {
                columns.addAll(List.of("external_model_id", "external_model_type", "external_model_name",
                        "external_model_source", "external_model_target", "external_model_qualifiers"));
            }
        }
        if (includesArchitecture(report)) {
            if (includesDesign(report)) FunctionalDesignTable.COLUMNS.stream()
                    .filter(column -> !columns.contains(column)).forEach(columns::add);
            ArchitectureInventoryTable.COLUMNS.stream().filter(column -> !columns.contains(column)).forEach(columns::add);
            if (report.architecture().evidence().guidance() != null)
                GuidanceTable.COLUMNS.stream().filter(column -> !columns.contains(column)).forEach(columns::add);
        }
        if (report.requirementEvidence() != null && !report.requirementEvidence().architectureFragments().isEmpty()) {
            if (report.requirementEvidence().architectureFragments().stream().anyMatch(f -> f.localImplementation() != null)) {
                columns.addAll(List.of("target_org_id", "target_org_title", "rule_org_id", "rule_org_title",
                        "local_element_id", "local_element_title", "local_element_type", "local_repository", "local_model_sha256"));
            }
            columns.addAll(List.of("fragment_id", "fragment_edition", "fragment_role", "publication_title",
                    "publication_edition", "publication_locator", "publication_url", "publication_statement"));
        }
        if (report.requirementEvidence() != null && !report.requirementEvidence().organizationBlocks().isEmpty())
            columns.addAll(List.of("block_id", "block_version", "block_title", "block_policy", "block_target_org_id",
                    "block_rule_org_id", "block_interface"));
        if (report.requirementEvidence() != null && report.requirementEvidence().operationalDesign() != null)
            columns.addAll(List.of("operational_review_id", "prerequisite_witness_indices_zero_based"));
        if (report.requirementEvidence() != null && !report.requirementEvidence().duties().isEmpty())
            columns.add("duty_origin");
        return columns;
    }

    @Override public ReportRenderResult render(ReportRenderContext context) {
        var report = context.payloadAs(DecisionRationaleReport.class);
        var table = new TabularReportWriter.Table("Requirement trace", columns(report), write -> rows(report, write, !excel));
        try {
            if (excel && includesArchitecture(report)) return new ReportRenderResult(ArchitectureInventoryTable.decisionWorkbook(
                    table, report, DecisionReportLabels.forReport(report).german(), glossaryEvidence(report),
                    includesDesign(report) ? report.architecture().functionalDesign() : null));
            return new ReportRenderResult(excel ? TabularReportWriter.workbook(List.of(table)) : TabularReportWriter.csv(table));
        }
        catch (IOException ex) { throw new UncheckedIOException("Cannot export the requirement evidence table", ex); }
    }

    private static void rows(DecisionRationaleReport report, Consumer<List<String>> write, boolean includeGlossaryUses) {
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
                if (source.model() != null) {
                    for (var node : source.model().nodes()) {
                        var modelRow = new LinkedHashMap<>(values);
                        modelRow.put("row_kind", "external_model_element");
                        modelRow.put("external_model_id", node.id());
                        modelRow.put("external_model_type", node.type());
                        modelRow.put("external_model_name", node.name());
                        row.accept(modelRow);
                    }
                    for (var edge : source.model().edges()) {
                        var modelRow = new LinkedHashMap<>(values);
                        modelRow.put("row_kind", "external_model_relationship");
                        modelRow.put("external_model_id", edge.id());
                        modelRow.put("external_model_type", edge.type());
                        modelRow.put("external_model_source", edge.source());
                        modelRow.put("external_model_target", edge.target());
                        modelRow.put("external_model_qualifiers", edge.qualifiers().entrySet().stream()
                                .sorted(Map.Entry.comparingByKey()).map(e -> e.getKey() + "=" + e.getValue())
                                .collect(Collectors.joining(" · ")));
                        row.accept(modelRow);
                    }
                }
            }
        }
        writeArchitecture(report, row);
        if (includeGlossaryUses && includesArchitecture(report))
            ArchitectureInventoryTable.writeUses(report.architecture().diagram(), glossaryEvidence(report), report.requirement(),
                    DecisionReportLabels.forReport(report).german(), row);
        if (r == null) return;
        boolean german = DecisionReportLabels.forReport(report).german();
        for (var block : r.organizationBlocks()) {
            var common = Map.of("block_id", block.blockId(), "block_version", block.version(), "block_title", block.title(),
                    "block_policy", block.policy(), "block_target_org_id", block.targetOrgId(), "block_rule_org_id", block.ruleOrgId(),
                    "status", "SUGGESTED", "source_quote", block.evidence().exactText(),
                    "start_utf16", Integer.toString(block.evidence().start()), "end_utf16_exclusive", Integer.toString(block.evidence().end()));
            for (var element : block.elements()) {
                var values = new LinkedHashMap<>(common);
                values.put("row_kind", "organization_block_element");
                values.put("catalogue_from", element.code());
                values.put("kind", element.type());
                values.put("object", element.title());
                values.put("block_interface", Boolean.toString(element.interfaceElement()));
                row.accept(values);
            }
            for (var edge : block.relations()) {
                var values = new LinkedHashMap<>(common);
                values.put("row_kind", "organization_block_relationship");
                values.put("catalogue_from", edge.sourceCode());
                values.put("relation", edge.type());
                values.put("catalogue_to", edge.targetCode());
                row.accept(values);
            }
        }
        for (var match : r.architectureFragments()) {
            var use = match.localImplementation();
            if (use != null) {
                var values = new LinkedHashMap<String, String>();
                values.put("row_kind", "preferred_local_implementation");
                values.put("fragment_id", match.id());
                values.put("fragment_edition", match.version());
                values.put("target_org_id", use.targetOrgId());
                values.put("target_org_title", use.targetOrgTitle());
                values.put("rule_org_id", use.ruleOrgId());
                values.put("rule_org_title", use.ruleOrgTitle());
                values.put("local_element_id", use.elementId());
                values.put("local_element_title", use.elementTitle());
                values.put("local_element_type", use.elementType());
                values.put("local_repository", use.repositoryId());
                values.put("local_model_sha256", use.modelSha256());
                row.accept(values);
            }
            for (var reference : match.references()) {
                var values = new LinkedHashMap<String, String>();
                values.put("row_kind", "fragment_reference");
                values.put("fragment_id", match.id());
                values.put("fragment_edition", match.version());
                values.put("fragment_role", reference.role());
                values.put("status", match.status().name());
                values.put("publication_title", reference.title());
                values.put("publication_edition", reference.edition());
                values.put("publication_locator", reference.locator());
                values.put("publication_url", reference.url());
                values.put("publication_statement", german ? reference.statementDe() : reference.statementEn());
                row.accept(values);
            }
        }
        for (var step : r.getWorkflowSteps()) {
            var workflow = new LinkedHashMap<>(Map.of("row_kind", "source_workflow_step", "fragment_id", step.fragment(),
                    "fragment_edition", step.edition(), "fragment_role", step.role(), "status", step.modelState().name(),
                    "source_quote", step.source().exactText(), "start_utf16", String.valueOf(step.source().start()),
                    "end_utf16_exclusive", String.valueOf(step.source().end()), "witness_indices_zero_based", step.witnesses().toString()));
            if (step.operationalReviewId() != null) {
                workflow.put("operational_review_id", step.operationalReviewId());
                workflow.put("prerequisite_witness_indices_zero_based", step.prerequisiteWitnesses().toString());
            }
            row.accept(workflow);
            var design = r.operationalDesign();
            if (design != null && "PROCUREMENT_AWARD".equals(step.fragment())
                    && ("documentedAward".equals(step.role()) || "returnForRevision".equals(step.role()))) {
                boolean decision = "documentedAward".equals(step.role());
                var path = decision ? design.proposal().decision() : design.proposal().revision();
                var finding = decision ? design.review().decision() : design.review().revision();
                for (var transition : path.steps()) {
                    var values = new LinkedHashMap<String,String>();
                    values.put("row_kind", "proposed_operational_transition"); values.put("id", design.review().proposalId());
                    values.put("fragment_id", step.fragment()); values.put("fragment_role", step.role());
                    values.put("status", step.modelState().name()); values.put("reason", finding.rationale());
                    values.put("source_quote", step.source().exactText()); values.put("actor", path.actorQuote());
                    values.put("object", path.objectQuote()); values.put("condition", path.conditionQuote());
                    values.put("holds", Objects.toString(path.conditionHolds(), "")); values.put("operational_from", transition.fromCode());
                    values.put("operational_to", transition.toCode()); values.put("input_state", transition.input().name());
                    values.put("output_state", transition.output().name()); row.accept(values);
                }
            }
        }
        for (var duty : r.duties()) {
            var v = new LinkedHashMap<String,String>();
            v.put("row_kind", "duty"); v.put("id", duty.id()); v.put("kind", duty.kind().name()); v.put("status", duty.state().name());
            v.put("duty_origin", duty.origin().name());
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

    private static com.taxonomy.dto.RequirementEvidenceRegister glossaryEvidence(DecisionRationaleReport report) {
        return report.scope().options().includes(com.taxonomy.reporting.api.decision.DecisionReportOptions.Section.EVIDENCE)
                ? report.requirementEvidence() : null;
    }

    private static boolean includesArchitecture(DecisionRationaleReport report) {
        return report.architecture() != null && report.scope().options()
                .includes(com.taxonomy.reporting.api.decision.DecisionReportOptions.Section.ARCHITECTURE);
    }

    private static boolean includesDesign(DecisionRationaleReport report) {
        var design = report.architecture().functionalDesign();
        // The authorized architecture already projects the selected catalogue roots. The workflow belongs
        // to the requirement revision, including when the caller explicitly selected all recorded roots.
        return design != null && design.matches(report.requirement());
    }

    private static void writeArchitecture(DecisionRationaleReport report, Consumer<Map<String,String>> row) {
        var architecture = report.architecture();
        if (!includesArchitecture(report)) return;
        if (includesDesign(report)) {
            FunctionalDesignTable.write(architecture.functionalDesign(), row);
            row.accept(FunctionalDesignTable.source(architecture.functionalDesign(), report.requirement()));
        }
        GuidanceTable.write(architecture.evidence().guidance(), row);
        ArchitectureInventoryTable.writeElements(architecture.diagram(), architecture.nodeReasons(), report.scope().options().showResponsibilities(), row);
        ArchitectureInventoryTable.writeRelations(architecture.diagram(), architecture.relationReasons(),
                DecisionReportLabels.forReport(report).german(), row);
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

}
