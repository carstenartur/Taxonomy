package com.taxonomy.reporting.render.document;

import com.taxonomy.reporting.api.document.ArchitectureReportDocument;

import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import com.taxonomy.dto.*;
import com.taxonomy.export.*;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.*;

/** Native Word rendering of frozen documents and architecture analysis reports. */
@Component
public final class ArchitectureReportDocxRenderer {
    public byte[] render(ArchitectureReportDocument report) {
        return render(report, FunctionalDesignSections.Profile.FULL);
    }

    public byte[] render(ArchitectureReportDocument report, FunctionalDesignSections.Profile profile) {
        try (var document = new XWPFDocument();
                var output = new ByteArrayOutputStream()) {
            page(document);
            var labels = new DecisionReportLabels(report.languageTag());
            var writer = new WordDocumentWriter(document, labels,
                    profile == FunctionalDesignSections.Profile.FULL ? 20 : 100);
            String snapshot = report.evidence().snapshotId();
            String shortSnapshot = snapshot == null ? labels.unknown()
                    : snapshot.substring(0, Math.min(12, snapshot.length()));
            runningIdentity(document, labels, labels.architectureTitle() + " · " + shortSnapshot
                    + " · " + labels.requirementVersion() + " " + Objects.toString(report.evidence().requirementVersionNumber(), labels.unknown()));
            document.getProperties().getCoreProperties().setTitle(report.title());
            document.getProperties().getCoreProperties().setSubjectProperty(report.requirement());
            writer.heading(report.title(), 0, null);
            if (profile == FunctionalDesignSections.Profile.BRIEF) {
                writeBrief(writer, report, labels);
            } else {
                if (report.functionalDesign() != null) writeFunctionalSections(writer, report, labels, FunctionalDesignSections.Profile.FULL);
                writer.beginContentsScope();
                var evidenceTexts = new WordEvidenceTexts();
                var glossary = ReportGlossary.from(report, labels);
                glossary.selectPassages(report.requirementEvidence(), report.requirement());
                var sections = new ArchitectureWordSectionRenderer(report.requirementEvidence() == null ? null : evidenceTexts);
                sections.writeIntroduction(document, report);
                RequirementEvidenceSection.overviewWord(writer, report.requirementEvidence(), labels.german(), true);
                var navigation = new LinkedHashMap<String, String>();
                navigation.put("architecture_requirement", labels.requirement());
                navigation.put("architecture_figures", labels.architectureOverview());
                navigation.put("architecture_elements", labels.elements());
                navigation.put("architecture_relations", labels.relations());
                navigation.put("architecture_evidence", labels.provenance());
                writer.contents(navigation, 1);
                sections.writeDetails(document, report, glossary);
                RequirementEvidenceSection.writeWord(writer, report.nodeAssessments(),
                        report.elements().stream().map(ArchitectureReportDocument.ElementRow::id).toList(),
                        report.siblingAssessmentReviews(), labels);
                RequirementEvidenceSection.inventoryWord(writer, report.requirementEvidence(), labels.german(), evidenceTexts, glossary);
                writeGuidance(writer, report.evidence().guidance(), labels.german(), false);
                glossary.writeWord(writer);
                writer.completeContents();
            }
            document.write(output);
            return output.toByteArray();
        } catch (com.taxonomy.reporting.render.document.WordReportLayoutException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Could not render architecture Word report", exception);
        }
    }

    private static void writeFunctionalSections(WordDocumentWriter writer, ArchitectureReportDocument report, DecisionReportLabels labels,
                                                FunctionalDesignSections.Profile profile) {
        for (var section : FunctionalDesignSections.from(report.functionalDesign(), report.requirement(), report.requirementEvidence(), labels.german(), profile)) {
            writer.heading(section.title(), 2, null);
            section.lines().forEach(writer::paragraph);
        }
    }

    private static void writeGuidance(WordDocumentWriter writer, ArchitectureGuidance guidance, boolean de, boolean brief) {
        for (var section : GuidanceSections.forWord(guidance, de, brief)) {
            writer.heading(section.title(), 2, null);
            for (String line : section.lines()) {
                // Use the report's inventory type size and a small gap between successive entries.
                int marker = line.indexOf(" · ");
                boolean lead = marker > 0 && marker <= 32;
                var row = writer.paragraph(lead ? line.substring(0, marker) : line);
                row.setSpacingBefore(0);
                row.setSpacingAfter(30);
                row.setSpacingBetween(1.0, org.apache.poi.xwpf.usermodel.LineSpacingRule.AUTO);
                var first = row.getRuns().getFirst();
                first.setFontSize(brief ? 10 : 9);
                if (lead) {
                    first.setBold(true);
                    var rest = row.createRun();
                    rest.setFontSize(brief ? 10 : 9);
                    WordDocumentWriter.writeLines(rest, line.substring(marker));
                }
            }
        }
    }

    private static void writeBrief(WordDocumentWriter writer, ArchitectureReportDocument report, DecisionReportLabels labels) throws Exception {
        boolean de = labels.german();
        writer.properties(report);
        writeFunctionalSections(writer, report, labels, FunctionalDesignSections.Profile.BRIEF);
        writeGuidance(writer, report.evidence().guidance(), de, true);
        writer.heading(labels.architectureOverview(), 1, "architecture_figures");
        var graph = FunctionalDesignSections.catalogue(report.scene(), report.requirement(), report.requirementEvidence(), de);
        graph.lines().forEach(writer::paragraph);
        if (!report.scene().isEmpty()) {
            var panel = ArchitectureFigurePlanner.overview(report.diagram(), report.scene());
            var figure = new ArchitectureFigureRenderer().render(panel, report.languageTag(), true);
            writer.architecturePicture(figure, true);
            writer.caption(figure.caption(), true);
        }
        var notes = FunctionalDesignSections.reviewNotes(report.unresolvedGaps(), de);
        if (!notes.lines().isEmpty()) {
            writer.heading(notes.title(), 2, null);
            notes.lines().forEach(writer::paragraph);
        }
        writer.heading(de ? "Ausgangsanforderung" : "Source requirement", 2, null);
        writer.requirementParagraphs(report.requirement());
        var evidence = report.evidence();
        writer.heading(labels.provenance(), 2, null);
        writer.paragraph(report.scope());
        writer.paragraph(labels.analysisSnapshot() + " · " + evidence.snapshotId());
        writer.paragraph(labels.requirementVersion() + " · " + evidence.requirementVersionNumber());
        writer.paragraph("SHA-256 · " + evidence.graphSha256());
        writer.paragraph(de ? "Der vollständige Bericht enthält das Kataloginventar, die Detaildiagramme und die Einzelbelege."
                : "The full report contains the catalogue inventory, detail diagrams and individual evidence records.");
    }

    public byte[] render(ArchitectureReport report) {
        return render(report, report.getLanguageTag());
    }

    public byte[] render(ArchitectureReport report, String language) {
        return render(report, language, report.getNodeReasons());
    }

    public byte[] render(ArchitectureReport report, String language, Map<String, String> nodeReasons) {
        return render(report, language, nodeReasons, null);
    }

    byte[] render(ArchitectureReport report, String language, Map<String, String> nodeReasons, Boolean retainedAnalysis) {
        try (var document = new XWPFDocument();
                var output = new ByteArrayOutputStream()) {
            page(document);
            var labels = new DecisionReportLabels(language);
            var w = new WordDocumentWriter(document, labels);
            var glossary = ReportGlossary.from(report, labels);
            glossary.selectPassages(report.getRequirementEvidence(), report.getBusinessText());
            runningIdentity(document, labels, labels.architectureTitle());
            w.heading(labels.architectureTitle(), 0, null);
            if (report.getFunctionalDesign() != null) {
                for (var section : FunctionalDesignSections.from(report.getFunctionalDesign(), report.getBusinessText(),
                        report.getRequirementEvidence(), labels.german())) {
                    w.heading(section.title(), 2, null);
                    section.lines().forEach(w::paragraph);
                }
            }
            RequirementEvidenceSection.overviewWord(w, report.getRequirementEvidence(), labels.german(), true);
            w.heading(labels.requirement(), 1, null);
            w.requirementParagraphs(report.getBusinessText());
            report.getAnalysisNotes().forEach(w::paragraph);
            var view = report.getArchitectureView();
            var coverage = report.getAnalysisCoverage();
            if (coverage != null) {
                w.paragraph(labels.catalogueAssessmentCoverage(coverage));
                if (coverage.hasOpenEvaluations()) w.paragraph(labels.reviewOpenCatalogueAssessments());
            } else if (report.getScores() != null && !report.getScores().isEmpty()) {
                w.paragraph(labels.recordedScoresWithoutCatalogueScope(report.getScores().size()));
            }
            boolean skipped = ArchitectureReportTextRenderer.copilotSkipped(report);
            if (report.getCopilot() != null) {
                w.paragraph("Copilot: " + labels.retainedCopilotStatus(report.getCopilot().state()));
                ArchitectureReportTextRenderer.copilotNotes(report, labels).forEach(w::paragraph);
            } else if (Boolean.TRUE.equals(retainedAnalysis)) {
                w.paragraph(labels.retainedReportNotice());
            } else if (Boolean.FALSE.equals(retainedAnalysis)) {
                w.paragraph(labels.liveReportNotice());
            } else {
                w.paragraph(labels.reportSourceUnspecified());
            }
            if (ArchitectureReportTextRenderer.showArchitectureCounts(view, skipped)) {
                w.heading(labels.architectureSummary(), 1, null);
                w.table(List.of(labels.metric(), labels.value()), ArchitectureReportTextRenderer.architectureCounts(view, labels));
                if (!view.getAnchors().isEmpty()) {
                    w.heading(labels.anchorNodes(), 2, null);
                    var anchors = w.table(List.of(labels.node(), labels.directScore(), labels.rationale()), view.getAnchors().stream()
                            .map(anchor -> List.of(value(anchor.getNodeCode(), labels), anchor.getDirectScore() + "%", value(anchor.getReason(), labels)))
                            .toList());
                    w.columnWidths(anchors, 20, 17, 63);
                }
            }
            if (report.getScores() != null && !report.getScores().isEmpty()) {
                w.heading(labels.score(), 1, null);
                w.table(List.of(labels.node(), labels.score()), report.getScores().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .map(e -> List.of(e.getKey(), e.getValue() == null ? labels.notEvaluated() : e.getValue() + "%"))
                        .toList());
            }
            if (view != null
                    && view.getIncludedElements() != null
                    && !view.getIncludedElements().isEmpty()) {
                var graph =
                        PersistedDiagramProjection.project(
                                new DiagramProjectionService(), view, labels.architectureTitle(), labels.german());
                var scene = new LayeredDiagramLayoutService().layout(graph);
                var plan = new ArchitectureFigurePlanner().plan(graph, scene);
                w.heading(labels.architectureOverview(), 1, null);
                if (!graph.edges().isEmpty()) w.paragraph(labels.relationKeyNotice());
                var renderer = new ArchitectureFigureRenderer();
                for (var panel : plan.figures()) {
                    var figure = renderer.render(panel, language);
                    w.architecturePicture(figure, panel.overview());
                    w.caption(figure.caption(), true);
                }
                w.heading(labels.elements(), 1, null);
                var elements = w.table(
                        List.of(
                                labels.node(),
                                labels.titleLabel(),
                                labels.score(),
                                labels.rationale()),
                        view.getIncludedElements().stream()
                                .map(
                                        e ->
                                                List.of(
                                                        value(e.getNodeCode(), labels),
                                                        value(com.taxonomy.export.DiagramPresentation.elementTitle(e, labels.german()), labels),
                                                        e.recordedRelevance() == null ? labels.notEvaluated() : percent(e.recordedRelevance()),
                                                        value(e.getIncludedBecause(), labels)))
                                .toList());
                for (int row = 0; row < view.getIncludedElements().size(); row++)
                    glossary.wordCell(w, elements, row + 1, 0, view.getIncludedElements().get(row).getNodeCode(), glossary.elementCaption());
                ElementCatalogueSources.writeWord(w, labels, graph.nodes().stream()
                        .filter(node -> node.catalogueOrigin() != null)
                        .map(node -> ElementCatalogueSources.row(node.id(), node.catalogueOrigin())).toList());
                ArchitectureWordSectionRenderer.writeResponsibilities(w, labels, graph);
            }
            RequirementEvidenceSection.writeWord(w, report.getNodeAssessments(),
                    report.getScores() == null ? Set.of() : report.getScores().keySet(), report.getSiblingAssessmentReviews(), labels);
            RequirementEvidenceSection.inventoryWord(w, report.getRequirementEvidence(), labels.german(), new WordEvidenceTexts(), glossary);
            if (nodeReasons != null && !nodeReasons.isEmpty()) {
                w.heading(labels.recordedNodeReasons(), 1, null);
                nodeReasons.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                    w.heading(entry.getKey(), 2, null);
                    w.paragraph(entry.getValue());
                });
            }
            if (view != null && !view.getIncludedRelationships().isEmpty()) {
                w.heading(labels.relations(), 1, null);
                var relations = w.table(
                        List.of(labels.identifier(), labels.source(), labels.target(), labels.type(),
                                labels.category(), labels.rationale()),
                        view.getIncludedRelationships().stream()
                                .map(e -> List.of(
                                        e.getRelationId() == null ? labels.unknown() : e.getRelationId().toString(),
                                        value(e.getSourceCode(), labels), value(e.getTargetCode(), labels),
                                        value(e.getRelationType(), labels), value(e.getRelationCategory(), labels),
                                        ArchitectureReportTextRenderer.relationshipReasons(e, labels)))
                                .toList());
                for (int row = 0; row < view.getIncludedRelationships().size(); row++) {
                    var relation = view.getIncludedRelationships().get(row);
                    String caption = glossary.relationCaption(relation.getSourceCode(), relation.getTargetCode(), relation.getRelationType());
                    glossary.wordCell(w, relations, row + 1, 1, relation.getSourceCode(), caption);
                    glossary.wordCell(w, relations, row + 1, 2, relation.getTargetCode(), caption);
                }
            }
            var gaps = report.getGapAnalysis();
            if (!skipped && gaps != null) {
                w.heading(labels.gaps(), 1, null);
                w.paragraph(labels.totalGaps() + ": " + gaps.getTotalGaps());
                w.paragraph("Profile: " + gaps.getProfileId() + " @ " + gaps.getProfileVersion());
                w.paragraph("Evidence: " + gaps.getEvidenceAuthority() + " / " + gaps.getEvidenceCompleteness() + "; revision " + gaps.getCommitId());
                if (!gaps.getJudgments().isEmpty()) {
                    var judgments = w.table(List.of(labels.gapRule(), labels.source(), "Status", labels.gapCardinality(), labels.rationale()),
                            gaps.getJudgments().stream().map(e -> List.of(value(e.ruleId(), labels), value(e.sourceNodeCode(), labels),
                                    e.status().name(), ArchitectureReportTextRenderer.cardinality(e), value(e.description(), labels))).toList());
                    w.columnWidths(judgments, 14, 14, 16, 18, 38);
                }
                gaps.getNotes().forEach(w::paragraph);
            }
            var patterns = report.getPatternDetection();
            if (!skipped && patterns != null) {
                w.heading(labels.detectedPatterns(), 1, null);
                patterns.getNotes().forEach(w::paragraph);
                w.paragraph(labels.patternCoverage() + ": " + (patterns.getPatternCoverage() == null ? labels.notAssessed() : String.format(Locale.ROOT, "%.1f%%",
                        boundedPatternPercentage(patterns.getPatternCoverage()))));
                var all = new ArrayList<DetectedPattern>(patterns.getMatchedPatterns());
                all.addAll(patterns.getIncompletePatterns());
                w.table(
                        List.of(labels.titleLabel(), labels.completeness(), labels.gaps()),
                        all.stream()
                                .map(
                                        e ->
                                                List.of(
                                                        value(e.getPatternName(), labels),
                                                        String.format(
                                                                Locale.ROOT,
                                                                "%.0f%%",
                                                                boundedPatternPercentage(e.getCompleteness())),
                                                        String.join(", ", e.getMissingSteps())))
                                .toList());
                for (var pattern : all) {
                    if (pattern.getExpectedSteps().isEmpty() && pattern.getPresentSteps().isEmpty()) continue;
                    w.heading(pattern.getPatternName(), 2, null);
                    if (!pattern.getExpectedSteps().isEmpty()) w.paragraph(labels.expectedSteps() + ": "
                            + String.join(", ", pattern.getExpectedSteps()));
                    if (!pattern.getPresentSteps().isEmpty()) w.paragraph(labels.retainedSteps() + ": "
                            + String.join(", ", pattern.getPresentSteps()));
                }
            }
            var recommendation = report.getRecommendation();
            if (!skipped && recommendation != null) {
                w.heading(labels.recommendation(), 1, null);
                recommendation.getReasoning().forEach(w::paragraph);
                w.paragraph(labels.meanRelevance() + ": " + (recommendation.getMeanRelevance() == null ? labels.unknown() : String.format(Locale.ROOT, "%.1f%%", recommendation.getMeanRelevance())));
                if (!recommendation.getAcceptedElements().isEmpty()) {
                    w.heading(labels.acceptedModelElements(), 2, null);
                    w.table(List.of(labels.node(), labels.titleLabel(), labels.taxonomyRoot(), labels.rationale()),
                            recommendation.getAcceptedElements().stream().map(e -> List.of(value(e.getNodeCode(), labels),
                                    value(e.getTitle(), labels), value(e.getTaxonomyRoot(), labels), value(e.getReasoning(), labels))).toList());
                }
                if (!recommendation.getMatchedElements().isEmpty()) {
                    w.heading(labels.matchedElements(), 2, null);
                    w.paragraph(labels.matchedElementNotice());
                    recommendationElements(w, labels, recommendation.getMatchedElements());
                }
                if (!recommendation.getProposedElements().isEmpty()) {
                    w.heading(labels.proposedElements(), 2, null);
                    recommendationElements(w, labels, recommendation.getProposedElements());
                }
                if (!recommendation.getSuggestedRelations().isEmpty()) {
                    w.heading(labels.suggestedRelations(), 2, null);
                    w.table(
                            List.of(labels.source(), labels.target(), labels.type(), labels.rationale()),
                            recommendation.getSuggestedRelations().stream()
                                    .map(e -> List.of(value(e.getSourceCode(), labels), value(e.getTargetCode(), labels),
                                            value(e.getRelationType(), labels), value(e.getReasoning(), labels)))
                                    .toList());
                }
                recommendation.getNotes().forEach(w::paragraph);
            }
            if (report.getPendingProposals() != null && !report.getPendingProposals().isEmpty()) {
                w.heading(labels.pendingRelationProposals(), 1, null);
                w.table(
                        List.of(
                                labels.identifier(),
                                labels.source(),
                                labels.target(),
                                labels.type(),
                                labels.confidence(),
                                labels.status(),
                                labels.rationale()),
                        report.getPendingProposals().stream()
                                .map(
                                        e ->
                                                List.of(
                                                        e.getId() == null ? labels.unknown() : e.getId().toString(),
                                                        value(e.getSourceCode(), labels),
                                                        value(e.getTargetCode(), labels),
                                                        value(e.getRelationType(), labels),
                                                        percent(e.getConfidence()),
                                                        value(e.getStatus(), labels),
                                                        ArchitectureReportTextRenderer.proposalReasons(e, labels)))
                                .toList());
            }
            writeGuidance(w, GuidanceSections.retained(report), labels.german(), false);
            w.heading(labels.provenance(), 1, null);
            w.paragraph(labels.generatedAt() + ": " + report.getGeneratedAt());
            var provenance = new ArrayList<>(AnalysisModelEvidence.rows(report, labels));
            provenance.addAll(ArchitectureReportTextRenderer.graphProvenance(report.getViewContext(), labels));
            if (!provenance.isEmpty()) w.table(List.of(labels.titleLabel(), labels.value()), provenance);
            glossary.writeWord(w);
            document.write(output);
            return output.toByteArray();
        } catch (com.taxonomy.reporting.render.document.WordReportLayoutException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not render legacy architecture Word report", exception);
        }
    }

    private static void recommendationElements(WordDocumentWriter writer, DecisionReportLabels labels,
            List<RecommendedElement> elements) {
        writer.table(
                List.of(labels.node(), labels.titleLabel(), labels.taxonomyRoot(), labels.score(), labels.rationale()),
                elements.stream().map(e -> List.of(value(e.getNodeCode(), labels), value(e.getTitle(), labels),
                        value(e.getTaxonomyRoot(), labels), e.getScore() + "%", value(e.getReasoning(), labels))).toList());
    }

    /** Pattern DTO percentages already use the 0–100 scale, unlike element relevance. */
    private static double boundedPatternPercentage(double value) {
        return Double.isFinite(value) ? Math.max(0.0, Math.min(100.0, value)) : 0.0;
    }

    private static String value(String text, DecisionReportLabels labels) {
        return text == null ? labels.unknown() : text;
    }

    private static String percent(double value) {
        return com.taxonomy.dto.AnalysisPercentages.display(value * 100);
    }

    private static void runningIdentity(XWPFDocument document, DecisionReportLabels labels, String identity) {
        var header = document.createHeader(org.apache.poi.wp.usermodel.HeaderFooterType.DEFAULT);
        var headerParagraph = header.createParagraph();
        var run = headerParagraph.createRun();
        run.setFontSize(9);
        run.setText(identity);
        var footer = document.createFooter(org.apache.poi.wp.usermodel.HeaderFooterType.DEFAULT);
        var paragraph = footer.createParagraph();
        paragraph.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.RIGHT);
        paragraph.createRun().setText(labels.page() + " ");
        paragraph.getCTP().addNewFldSimple().setInstr("PAGE");
        paragraph.createRun().setText(" " + labels.of() + " ");
        paragraph.getCTP().addNewFldSimple().setInstr("NUMPAGES");
        paragraph.getRuns().forEach(r -> r.setFontSize(9));
    }

    private static void page(XWPFDocument document) {
        // Only fresh standalone documents reach this setup; custom DOTX styles stay authoritative.
        var styles = document.createStyles();
        var fonts = org.openxmlformats.schemas.wordprocessingml.x2006.main.CTFonts.Factory.newInstance();
        fonts.setAscii(WordDocumentWriter.DEFAULT_REPORT_FONT);
        fonts.setHAnsi(WordDocumentWriter.DEFAULT_REPORT_FONT);
        fonts.setCs(WordDocumentWriter.DEFAULT_REPORT_FONT);
        fonts.setEastAsia(WordDocumentWriter.DEFAULT_REPORT_FONT);
        styles.setDefaultFonts(fonts);
        styles.getDefaultRunStyle().getRPr().addNewSz().setVal(BigInteger.valueOf(20));
        var section = document.getDocument().getBody().addNewSectPr();
        var size = section.addNewPgSz();
        size.setW(BigInteger.valueOf(11906));
        size.setH(BigInteger.valueOf(16838));
        var margin = section.addNewPgMar();
        margin.setLeft(BigInteger.valueOf(1050));
        margin.setRight(BigInteger.valueOf(1050));
        margin.setTop(BigInteger.valueOf(1020));
        margin.setBottom(BigInteger.valueOf(1160));
        margin.setHeader(BigInteger.valueOf(420));
        margin.setFooter(BigInteger.valueOf(560));
    }
}
