package com.taxonomy.reporting.render.decision;

import com.taxonomy.reporting.render.document.WordDocumentWriter;
import com.taxonomy.reporting.render.document.DecisionTreeWordSectionRenderer;
import com.taxonomy.reporting.render.document.ArchitectureWordSectionRenderer;
import com.taxonomy.reporting.render.document.DecisionTreeLandscapeSection;
import com.taxonomy.reporting.render.document.WordReportLayoutException;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.decision.DecisionRationaleReportPlugin;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;

import com.taxonomy.reporting.render.decision.DecisionChapterDiagramRenderer.DiagramPanel;
import com.taxonomy.reporting.render.document.*;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ChildDecision;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.DecisionChapter;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.LeafCandidate;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.PathStep;
import com.taxonomy.extension.api.report.ReportFormatDescriptor;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.TableRowAlign;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPBdr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTShd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblBorders;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Map;
import java.util.Locale;

/**
 * Professional DOCX renderer for the hierarchical decision rationale report.
 *
 * <p>The generated document uses A4 pages, a title page, an executive summary,
 * deterministic decision diagrams, repeating table headings where possible, and a footer
 * containing generation/account/version evidence plus PAGE/NUMPAGES fields.</p>
 */
@Component
@SuppressWarnings("serial")
public class DecisionRationaleDocxRenderer implements ReportRendererExtension {

    private static final ReportFormatDescriptor DESCRIPTOR = new ReportFormatDescriptor(
            "docx",
            "DOCX",
            "docx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            true);

    private static final String FONT = "Aptos";
    private static final String MONO_FONT = "Aptos Mono";
    private static final String NAVY = "0B1F33";
    private static final String TEAL = "007A78";
    private static final String LIGHT_TEAL = "E1F4F3";
    private static final String PALE_BLUE = "E9F0F7";
    private static final String LIGHT_GRAY = "F4F6F8";
    private static final String LINE = "CDD5DC";
    private static final String MUTED = "64707C";
    private static final String WARNING = "FFF4D6";
    private static final String WARNING_BORDER = "B98200";
    private static final int PAGE_WIDTH_TWIPS = 11_906;
    private static final int PAGE_HEIGHT_TWIPS = 16_838;

    private final DecisionChapterDiagramRenderer diagramRenderer;

    public DecisionRationaleDocxRenderer(DecisionChapterDiagramRenderer diagramRenderer) {
        this.diagramRenderer = diagramRenderer;
    }

    @Override
    public String reportTypeId() {
        return DecisionRationaleReportPlugin.REPORT_TYPE_ID;
    }

    @Override
    public Class<?> reportModelType() {
        return DecisionRationaleReport.class;
    }

    @Override
    public ReportFormatDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public ReportRenderResult render(ReportRenderContext context) {
        return new ReportRenderResult(render(
                context.payloadAs(DecisionRationaleReport.class)));
    }

    public byte[] render(DecisionRationaleReport report) {
        DecisionReportLabels labels = DecisionReportLabels.forReport(report);
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            configurePage(document);
            WordDocumentWriter.ensureStyles(document);
            addHeaderAndFooter(document, report, labels);
            var options = report.scope().options();
            var requirement = options.includes(DecisionReportOptions.Section.TITLE_PAGE)
                    ? renderTitlePage(document, report, labels) : null;
            writeReportBody(document, report, labels);
            if (options.usesBriefLayout() && requirement != null)
                leadWithBriefSummary(document, requirement.getCTP().getDomNode());
            document.write(output);
            return output.toByteArray();
        } catch (com.taxonomy.reporting.render.document.WordReportLayoutException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Could not generate decision rationale DOCX", exception);
        }
    }

    /** Place the already rendered, bookmarked reader summary before the cover's complete source text. */
    static void leadWithBriefSummary(XWPFDocument document, org.w3c.dom.Node source) {
        boolean inSummary = false;
        for (var paragraph : document.getParagraphs()) {
            if (!inSummary) {
                inSummary = paragraph.getCTP().getBookmarkStartList().stream()
                        .anyMatch(bookmark -> DecisionReaderBrief.anchor(0).equals(bookmark.getName()));
                if (!inSummary) continue;
            } else if ("Heading2".equals(paragraph.getStyle())) {
                break;
            }
            source.getParentNode().insertBefore(paragraph.getCTP().getDomNode(), source);
        }
    }

    /**
     * Writes the report content shared by standalone and template-backed DOCX output.
     *
     * <p>The already opened document owns its cover, headers, footers and template
     * styling. This typed boundary owns the single implementation of metadata,
     * executive-summary, chapter/table/diagram and appendix semantics.</p>
     */
    void writeReportBody(
            XWPFDocument document,
            DecisionRationaleReport report,
            DecisionReportLabels labels) throws Exception {
        WordDocumentWriter writer = new WordDocumentWriter(document, labels);
        configureCoreProperties(document, report);
        var options = report.scope().options();
        if (options.usesBriefLayout()) {
            if (options.includes(DecisionReportOptions.Section.ARCHITECTURE) && report.architecture() != null)
                writer.properties(report.architecture());
            boolean includeSourceInBody = !options.includes(DecisionReportOptions.Section.TITLE_PAGE);
            if (includeSourceInBody) writer.heading(report.title(), 0, null);
            var groups = DecisionReaderBrief.sections(report, labels);
            var contents = DecisionReaderBrief.navigation(groups);
            writer.beginContentsScope();
            if (options.contents() != DecisionReportOptions.Contents.NONE) writer.contents(contents, 2);
            int index = 0;
            for (var section : groups) {
                writer.heading(section.title(), 2, DecisionReaderBrief.anchor(index++));
                if (section.title().equals(labels.reportProvenance())) {
                    // Keep the short source record and its reference to the full report on one page.
                    for (int line = 0; line < section.lines().size(); line++) {
                        var paragraph = writer.paragraph(section.lines().get(line));
                        paragraph.setSpacingAfter(35);
                        paragraph.setKeepNext(line + 1 < section.lines().size());
                    }
                } else section.lines().forEach(writer::paragraph);
                for (var subsection : section.subsections()) {
                    var heading = writer.heading(subsection.title(), 3, null);
                    heading.setSpacingBefore(100);
                    heading.setSpacingAfter(60);
                    subsection.lines().forEach(writer::paragraph);
                }
                if (index == 1 && includeSourceInBody) {
                    writer.heading(labels.requirement(), 2, null);
                    writer.requirementParagraphs(report.requirement());
                }
            }
            writer.completeContents();
            return;
        }
        var navigation = new LinkedHashMap<String,String>();
        if (options.includes(DecisionReportOptions.Section.SUMMARY)) navigation.put("decision_summary", labels.executiveSummary());
        if (options.includes(DecisionReportOptions.Section.TREE)) navigation.put("decision_tree", labels.treeOverview());
        if (options.includes(DecisionReportOptions.Section.CHAPTERS) && !report.chapters().isEmpty()) navigation.put("decision_chapters", labels.decisionChapters());
        if (options.includes(DecisionReportOptions.Section.ARCHITECTURE) && report.architecture() != null) navigation.put("architecture_figures", labels.architectureOverview());
        if (options.includes(DecisionReportOptions.Section.EVIDENCE)) navigation.put("decision_evidence", labels.appendix());
        if (!options.includes(DecisionReportOptions.Section.TITLE_PAGE)) {
            writer.heading(report.title(), 0, null);
            writer.requirementParagraphs(report.requirement());
        }
        var evidence = DecisionNodeEvidence.withSeparateClaimSection(report);
        boolean shortCompact = options.profile() == DecisionReportOptions.Profile.COMPACT
                && !options.includes(DecisionReportOptions.Section.CHAPTERS) && !options.includes(DecisionReportOptions.Section.EVIDENCE);
        var sourceDetails = DecisionReportPresentation.sourceDetails(report);
        DecisionReportPresentation.scopeNotice(report).forEach(writer::paragraph);
        if (!report.scope().analysisComplete() || !report.scope().selectionComplete())
            writer.paragraph(labels.german() ? "Unvollständiger Analyse- oder Auswahlstand; siehe Quellnachweise."
                    : "Analysis or selection is incomplete; see source evidence.");
        writer.beginContentsScope();
        if (options.includes(DecisionReportOptions.Section.SUMMARY)) {
            writer.heading(labels.executiveSummary(), 1, "decision_summary");
            writer.paragraph(report.executiveSummary().conciseConclusion());
            writer.paragraph(labels.analysisDuration() + ": " + labels.durationMillis(report.metadata().analysisDurationMillis()));
            if (options.profile() != DecisionReportOptions.Profile.COMPACT)
                renderExecutiveSummary(document, report, labels);
        }
        com.taxonomy.reporting.render.document.RequirementEvidenceSection.overviewWord(writer, report.requirementEvidence(), labels.german(), options.includes(DecisionReportOptions.Section.EVIDENCE));
        if (options.contents() != DecisionReportOptions.Contents.NONE && !navigation.isEmpty())
            writer.contents(navigation, options.contents() == DecisionReportOptions.Contents.SHORT ? 1 : 2);
        if (options.includes(DecisionReportOptions.Section.SUMMARY)) evidence.writeOverview(document, labels);
        boolean architecture = options.includes(DecisionReportOptions.Section.ARCHITECTURE) && report.architecture() != null;
        com.taxonomy.reporting.render.document.RequirementEvidenceSection.writeWord(writer, report.nodeAssessments(),
                report.scope().selectedNodeCodes(), report.siblingAssessmentReviews(), labels);
        if (options.includes(DecisionReportOptions.Section.TREE)) {
            if (options.showResponsibilities() && report.scope().decisionTree().responsibilitiesByCode().isEmpty())
                writer.paragraph(labels.noResponsibilities());
            if (options.treeLayout() == DecisionReportOptions.TreeLayout.TABLE)
                new DecisionTreeWordSectionRenderer().write(document, report.scope().decisionTree(), labels, options.includes(DecisionReportOptions.Section.CHAPTERS), evidence.linkedReasonCodes());
            else new DecisionTreeLandscapeSection().write(document, report,
                    !shortCompact || architecture || !evidence.linkedReasonCodes().isEmpty(), evidence.includesFullReasons());
        }
        if (options.includes(DecisionReportOptions.Section.CHAPTERS) && !report.chapters().isEmpty()) renderChapters(document, report, labels, evidence);
        evidence.writeReasons(document, labels);
        if (shortCompact) {
            sourceDetails.forEach(writer::paragraph);
            writer.paragraph(report.executiveSummary().methodologyNote());
            if (options.includes(DecisionReportOptions.Section.TITLE_PAGE)) renderTitleEvidence(document, report, labels);
        }
        var evidenceTexts = new WordEvidenceTexts();
        var glossary = ReportGlossary.from(architecture ? report.architecture() : null, labels);
        if (architecture) {
            for (var section : DecisionReportPresentation.functionalDetails(report, labels.german())) {
                writer.heading(section.title(), 2, null);
                section.lines().forEach(writer::paragraph);
            }
            glossary.selectPassages(report.requirementEvidence(), report.requirement());
            boolean shareTexts = options.includes(DecisionReportOptions.Section.EVIDENCE) && report.requirementEvidence() != null;
            new ArchitectureWordSectionRenderer(shareTexts ? evidenceTexts : null, options.showResponsibilities()).write(document, report.architecture(), glossary);
        } else if (options.includes(DecisionReportOptions.Section.ARCHITECTURE)
                && report.metadata().hierarchyFromImmutableSnapshot()
                && report.metadata().analysisSnapshotId() != null && !report.metadata().analysisSnapshotId().isBlank()) {
            writer.paragraph(labels.noSnapshotArchitecture());
        }
        if (!shortCompact) {
            writer.heading(labels.reportProvenance(), 1, "decision_source");
            sourceDetails.forEach(writer::paragraph);
            writer.paragraph(report.executiveSummary().methodologyNote());
            if (options.includes(DecisionReportOptions.Section.TITLE_PAGE)) renderTitleEvidence(document, report, labels);
        }
        AdministrativeReferenceSection.word(writer, report.administrativeReferences(), labels.german());
        if (options.includes(DecisionReportOptions.Section.EVIDENCE)) {
            renderAppendix(document, report, labels);
            com.taxonomy.reporting.render.document.RequirementEvidenceSection.inventoryWord(writer, report.requirementEvidence(), labels.german(), evidenceTexts, glossary);
        }
        glossary.writeWord(writer);
        writer.completeContents();
    }

    private void configurePage(XWPFDocument document) {
        CTSectPr section = document.getDocument().getBody().isSetSectPr()
                ? document.getDocument().getBody().getSectPr()
                : document.getDocument().getBody().addNewSectPr();
        CTPageSz pageSize = section.isSetPgSz() ? section.getPgSz() : section.addNewPgSz();
        pageSize.setW(BigInteger.valueOf(PAGE_WIDTH_TWIPS));
        pageSize.setH(BigInteger.valueOf(PAGE_HEIGHT_TWIPS));
        pageSize.setOrient(STPageOrientation.PORTRAIT);
        CTPageMar margins = section.isSetPgMar() ? section.getPgMar() : section.addNewPgMar();
        margins.setTop(BigInteger.valueOf(1_020));
        margins.setBottom(BigInteger.valueOf(1_160));
        margins.setLeft(BigInteger.valueOf(1_050));
        margins.setRight(BigInteger.valueOf(1_050));
        margins.setHeader(BigInteger.valueOf(480));
        margins.setFooter(BigInteger.valueOf(500));
        margins.setGutter(BigInteger.ZERO);
    }

    private void configureCoreProperties(XWPFDocument document, DecisionRationaleReport report) {
        var properties = document.getProperties().getCoreProperties();
        properties.setTitle(report.title());
        properties.setSubjectProperty(report.requirement());
        properties.setCreator(report.metadata().generatedBy());
        properties.setDescription("Traceable hierarchical decision rationale generated by Taxonomy");
        properties.setKeywords("Taxonomy, decision rationale, requirements analysis, AI, traceability");
    }

    private void addHeaderAndFooter(
            XWPFDocument document,
            DecisionRationaleReport report,
            DecisionReportLabels labels) {
        XWPFHeaderFooterPolicy policy = new XWPFHeaderFooterPolicy(document);
        XWPFHeader header = policy.createHeader(XWPFHeaderFooterPolicy.DEFAULT);
        XWPFParagraph headerParagraph = header.createParagraph();
        headerParagraph.setAlignment(ParagraphAlignment.RIGHT);
        headerParagraph.setSpacingAfter(0);
        XWPFRun headerRun = headerParagraph.createRun();
        headerRun.setFontFamily(FONT);
        headerRun.setFontSize(8);
        headerRun.setColor(MUTED);
        headerRun.setText(report.title() + " · " + report.metadata().taxonomyDataVersion());
        setBottomBorder(headerParagraph, LINE, 4);

        XWPFFooter footer = policy.createFooter(XWPFHeaderFooterPolicy.DEFAULT);
        XWPFTable table = footer.createTable(1, 2);
        table.setWidth("100%");
        table.setTableAlignment(TableRowAlign.CENTER);
        removeTableBorders(table);
        XWPFTableRow row = table.getRow(0);
        XWPFTableCell left = row.getCell(0);
        XWPFTableCell right = row.getCell(1);
        left.setWidth("82%");
        right.setWidth("18%");
        clearCell(left);
        clearCell(right);

        XWPFParagraph leftParagraph = left.addParagraph();
        leftParagraph.setSpacingBefore(0);
        leftParagraph.setSpacingAfter(0);
        XWPFRun leftRun = leftParagraph.createRun();
        leftRun.setFontFamily(FONT);
        leftRun.setFontSize(7);
        leftRun.setColor(MUTED);
        leftRun.setText(footerText(report, labels));

        XWPFParagraph rightParagraph = right.addParagraph();
        rightParagraph.setAlignment(ParagraphAlignment.RIGHT);
        rightParagraph.setSpacingBefore(0);
        rightParagraph.setSpacingAfter(0);
        XWPFRun pageLabel = rightParagraph.createRun();
        pageLabel.setFontFamily(FONT);
        pageLabel.setFontSize(8);
        pageLabel.setColor(MUTED);
        pageLabel.setText(labels.page() + " ");
        addSimpleField(rightParagraph, "PAGE", "1", 8, MUTED);
        XWPFRun of = rightParagraph.createRun();
        of.setFontFamily(FONT);
        of.setFontSize(8);
        of.setColor(MUTED);
        of.setText(" " + labels.of() + " ");
        addSimpleField(rightParagraph, "NUMPAGES", "1", 8, MUTED);
        setTopBorder(leftParagraph, LINE, 4);
        setTopBorder(rightParagraph, LINE, 4);
    }

    private XWPFParagraph renderTitlePage(
            XWPFDocument document,
            DecisionRationaleReport report,
            DecisionReportLabels labels) {
        addAccentBar(document);
        spacer(document, 20);
        XWPFParagraph eyebrow = document.createParagraph();
        eyebrow.setSpacingAfter(120);
        XWPFRun eyebrowRun = eyebrow.createRun();
        eyebrowRun.setText(labels.evidenceEyebrow());
        eyebrowRun.setFontFamily(FONT);
        eyebrowRun.setFontSize(10);
        eyebrowRun.setBold(true);
        eyebrowRun.setColor(TEAL);
        eyebrowRun.setCharacterSpacing(25);

        XWPFParagraph title = document.createParagraph();
        title.setStyle("Title");
        title.setSpacingBefore(0);
        title.setSpacingAfter(120);
        XWPFRun titleRun = title.createRun();
        titleRun.setText(report.title());
        titleRun.setFontFamily(FONT);
        titleRun.setFontSize(31);
        titleRun.setBold(true);
        titleRun.setColor(NAVY);

        XWPFParagraph subtitle = document.createParagraph();
        subtitle.setSpacingAfter(240);
        XWPFRun subtitleRun = subtitle.createRun();
        subtitleRun.setText(labels.subtitle());
        subtitleRun.setFontFamily(FONT);
        subtitleRun.setFontSize(14);
        subtitleRun.setColor(MUTED);

        XWPFTable statusTable = document.createTable(1, 1);
        statusTable.setWidth("42%");
        removeTableBorders(statusTable);
        XWPFTableCell statusCell = statusTable.getRow(0).getCell(0);
        shade(statusCell, report.status() == DecisionRationaleReport.ReportStatus.DRAFT_INCOMPLETE
                || report.status() == DecisionRationaleReport.ReportStatus.NO_RESULT
                ? WARNING : LIGHT_TEAL);
        setCellMargins(statusCell, 100, 130, 100, 130);
        setCellText(statusCell, statusLabel(report, labels), 10, true,
                report.status() == DecisionRationaleReport.ReportStatus.DRAFT_INCOMPLETE
                        || report.status() == DecisionRationaleReport.ReportStatus.NO_RESULT
                        ? "745400" : TEAL, ParagraphAlignment.CENTER);

        spacer(document, 18);
        var requirementLabel = addLabel(document, labels.requirement());
        XWPFTable requirement = document.createTable(1, 1);
        requirement.setWidth("100%");
        XWPFTableCell requirementCell = requirement.getRow(0).getCell(0);
        shade(requirementCell, LIGHT_GRAY);
        setCellMargins(requirementCell, 180, 220, 180, 220);
        setLeftCellBorder(requirementCell, TEAL, 22);
        clearCell(requirementCell);
        RequirementReportText.write(report.requirement(), () -> {
            var paragraph = requirementCell.addParagraph();
            paragraph.setSpacingAfter(80);
            return paragraph;
        }, 11);
        if (requirementCell.getParagraphs().isEmpty()) requirementCell.addParagraph();

        addBodyParagraph(document, labels.analysisSnapshot() + ": " + report.metadata().analysisSnapshotId(), true);
        return requirementLabel;
    }

    private void renderTitleEvidence(XWPFDocument document, DecisionRationaleReport report, DecisionReportLabels labels) {
        spacer(document, 18);
        addLabel(document, labels.taxonomyBasis());
        XWPFTable metadata = document.createTable(1, 2);
        metadata.setWidth("100%");
        metadata.setTableAlignment(TableRowAlign.CENTER);
        setMetadataRow(metadata.getRow(0), labels.dataVersion(),
                report.metadata().taxonomyDataVersion());
        addMetadataRow(metadata, labels.sourceFile(), report.metadata().taxonomyCatalogueFile());
        addMetadataRow(metadata, labels.sourceDigest(), report.metadata().taxonomyCatalogueResourceSha256());
        addMetadataRow(metadata, labels.dataDigest(), report.metadata().taxonomyDataFingerprintSha256());
        addMetadataRow(metadata, labels.hierarchyEvidence(),
                report.metadata().hierarchyFromImmutableSnapshot()
                        ? labels.frozenHierarchy() : labels.liveHierarchy());
        addMetadataRow(metadata, labels.nodes(), report.metadata().taxonomyNodeCount()
                + " / " + report.metadata().taxonomyRootCount());

        spacer(document, 12);
        addLabel(document, labels.provenance());
        XWPFTable provenance = document.createTable(1, 2);
        provenance.setWidth("100%");
        provenance.setTableAlignment(TableRowAlign.CENTER);
        setMetadataRow(provenance.getRow(0), labels.generatedAt(),
                formatInstant(report.metadata().generatedAt(), report.metadata().reportTimeZone()));
        addMetadataRow(provenance, labels.generatedBy(), report.metadata().generatedBy());
        addMetadataRow(provenance, labels.applicationVersion(),
                report.metadata().taxonomyApplicationVersion());
        addMetadataRow(provenance, labels.buildCommit(), report.metadata().taxonomyBuildCommit());
        addMetadataRow(provenance, labels.repository(), report.metadata().repositoryId());
        addMetadataRow(provenance, labels.workspace(), report.metadata().workspaceId());
        addMetadataRow(provenance, labels.branch(), report.metadata().branch());
        addMetadataRow(provenance, labels.basedOnCommit(), report.metadata().basedOnCommit());
        addMetadataRow(provenance, labels.analysisProvider(), report.metadata().analysisProvider());
        addMetadataRow(provenance, labels.analysisModel(), labels.modelName(report.metadata().analysisModel()));
        addMetadataRow(provenance, labels.analysisSnapshot(), report.metadata().analysisSnapshotId());
        addMetadataRow(provenance, labels.requirementVersion(), requirementVersion(report, labels));
        addMetadataRow(provenance, labels.analysisCreatedAt(),
                formatInstant(report.metadata().analysisCreatedAt(), report.metadata().reportTimeZone()));
        addMetadataRow(provenance, labels.analysisCreatedBy(), report.metadata().analysisCreatedBy());
        addMetadataRow(provenance, labels.analysisDigest(),
                report.metadata().analysisSnapshotFingerprintSha256());
        addMetadataRow(provenance, labels.analysisStatus(), labels.analysisState(report.metadata().analysisStatus()));
        addMetadataRow(provenance, labels.analysisDuration(), labels.durationMillis(report.metadata().analysisDurationMillis()));


    }

    private void renderExecutiveSummary(
            XWPFDocument document,
            DecisionRationaleReport report,
            DecisionReportLabels labels) {
        if (report.executiveSummary().leadingLeaf() == null && report.executiveSummary().path().isEmpty()) return;
        new WordDocumentWriter(document, labels).heading(labels.german()
                ? "Gespeicherte übergreifende Zusammenfassung" : "Recorded overall summary", 2, null);

        LeafCandidate leading = report.executiveSummary().leadingLeaf();
        if (leading != null) {
            XWPFTable banner = document.createTable(1, 2);
            banner.setWidth("100%");
            banner.getRow(0).setCantSplitRow(true);
            removeTableBorders(banner);
            XWPFTableCell textCell = banner.getRow(0).getCell(0);
            XWPFTableCell scoreCell = banner.getRow(0).getCell(1);
            shade(textCell, NAVY);
            shade(scoreCell, TEAL);
            setCellMargins(textCell, 180, 220, 180, 220);
            setCellMargins(scoreCell, 180, 150, 180, 150);
            clearCell(textCell);
            XWPFParagraph p = textCell.addParagraph();
            p.setSpacingAfter(40);
            XWPFRun label = p.createRun();
            label.setText(labels.leadingLeaf().toUpperCase(Locale.ROOT));
            label.setFontFamily(FONT);
            label.setFontSize(8);
            label.setBold(true);
            label.setColor("8DE0DD");
            XWPFRun name = p.createRun();
            name.addBreak();
            name.setText(leading.code() + " · " + leading.title());
            name.setFontFamily(FONT);
            name.setFontSize(14);
            name.setBold(true);
            name.setColor("FFFFFF");
            XWPFRun root = p.createRun();
            root.addBreak();
            root.setText(leading.taxonomyRoot());
            root.setFontFamily(FONT);
            root.setFontSize(9);
            root.setColor("DCE7EF");
            setCellText(scoreCell, labels.score() + ": " + score(leading.score()), 14, true, "FFFFFF",
                    ParagraphAlignment.CENTER);
            scoreCell.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.CENTER);
        }

        if (!report.executiveSummary().path().isEmpty()) {
        addHeading(document, labels.highestPath(), 2, false);
        XWPFTable pathTable = document.createTable(1, 5);
        RationaleIndex reasons = new RationaleIndex();
        setHeaderRow(pathTable.getRow(0), new String[]{
                labels.step(), labels.node(), labels.score(), labels.localShare(), labels.rationale()});
        for (PathStep step : report.executiveSummary().path()) {
            XWPFTableRow row = pathTable.createRow();
            setCellText(row.getCell(0), String.valueOf(step.position()), 8, false, NAVY, ParagraphAlignment.CENTER);
            setCodeAndName(row.getCell(1), step.code(), step.title());
            setCellText(row.getCell(2), score(step.absoluteScore()), 8, true, NAVY, ParagraphAlignment.CENTER);
            setCellText(row.getCell(3), percent(step.localSharePercent()), 8, false, NAVY, ParagraphAlignment.CENTER);
            setCellText(row.getCell(4), reasons.reference(step.code(), step.reason(), step.reasonSource()),
                    8, false, NAVY, ParagraphAlignment.LEFT);
            styleDataRow(row, step.position() % 2 == 0 ? LIGHT_GRAY : "FFFFFF");
        }
        tableWidths(pathTable, 8, 45, 13, 18, 16);
        reasons.render(document, labels);
        }

    }

    private void renderChapters(
            XWPFDocument document,
            DecisionRationaleReport report,
            DecisionReportLabels labels,
            DecisionNodeEvidence evidence) throws Exception {
        addSectionHeading(document, "02", labels.decisionChapters());
        new WordDocumentWriter(document,labels).bookmark(document.getParagraphs().getLast(),"decision_chapters");
        addBodyParagraph(document, labels.german()
                ? "Jedes Kapitel zeigt die Auswahl auf einer Katalogebene und die Bewertungen ihrer direkten Kinder. Sämtliche direkten Kinder bleiben als geprüfte oder noch ungeprüfte Alternativen sichtbar."
                : "Each chapter shows the selection at one catalogue level and the assessments of its direct children. All direct children remain visible as evaluated or unevaluated alternatives.", false);

        var owners = report.scope().decisionTree().responsibilitiesByCode();
        for (int chapterIndex = 0; chapterIndex < report.chapters().size(); chapterIndex++) {
            DecisionChapter chapter = report.chapters().get(chapterIndex);
            addChapterHeading(document, chapter, labels);
            if (chapter.parentDescription() != null && !chapter.parentDescription().isBlank()) {
                addCatalogueDescription(document, chapter.parentDescription());
            }

            var writer = new WordDocumentWriter(document, labels);
            var chapterTree = DecisionTreeOverview.from(List.of(chapter)).withResponsibilities(owners);
            var panels = new DecisionTreeFigureRenderer().renderChapter(chapterTree, report.languageTag(), writer.decisionFigureWidth());
            for (int panelIndex = 0; panelIndex < panels.size(); panelIndex++) {
                var panel = panels.get(panelIndex);
                String caption = labels.parentNode() + " " + chapter.parentCode() + " · " + (panelIndex + 1) + "/" + panels.size();
                writer.decisionPicture(panel.png(), "decision-" + chapter.number() + "-" + panelIndex,
                        caption, panel.description(), panel.width(), panel.height());
                writer.caption(caption, true);
            }
            var node = evidence.node(chapter.parentCode());
            if (report.scope().options().includes(DecisionReportOptions.Section.TREE) && node != null
                    && report.scope().decisionTree().rows().stream().anyMatch(row -> row.depth() == 0 && row.code().equals(node.root())))
                writer.link(writer.paragraph(""), DecisionNodeEvidence.rootBookmark(node.root()),
                        labels.german() ? "Zurück zum Wurzelbaum" : "Back to root tree");

            addRationaleBox(document, labels.decisionResult(), chapter.decisionSummary(), PALE_BLUE);
            addRationaleBox(document, labels.comparison(), chapter.comparativeRationale(), LIGHT_TEAL);
            addHeading(document, labels.alternatives() + " · " + chapter.parentCode(), 3, false);
            addChildTable(document, chapter, labels, evidence);
            if (!chapter.complete()) {
                addWarningBox(document,
                        labels.german() ? "Unvollständige Entscheidung" : "Incomplete decision",
                        List.of((labels.german()
                                ? "Nicht bewertete direkte Kinder: "
                                : "Unevaluated direct children: ")
                                + String.join(", ", chapter.missingChildCodes())));
            }
        }
    }

    private void renderAppendix(
            XWPFDocument document,
            DecisionRationaleReport report,
            DecisionReportLabels labels) {
        new WordDocumentWriter(document, labels).heading(labels.appendix(), 1, "decision_evidence");
        if (report.scope().decisionTree().candidateReview() == null || !report.leadingLeaves().isEmpty()) addHeading(document, labels.leadingLeaves(), 2, false);
        if (report.leadingLeaves().isEmpty()) {
            if (report.scope().decisionTree().candidateReview() == null)
            addBodyParagraph(document, labels.emptyLeafRanking(), false);
        } else {
            XWPFTable leafTable = document.createTable(1, 5);
            RationaleIndex reasons = new RationaleIndex();
            setHeaderRow(leafTable.getRow(0), new String[]{
                    labels.rank(), labels.node(), labels.score(), labels.hierarchyPath(), labels.rationale()});
            int rank = 1;
            for (LeafCandidate leaf : report.leadingLeaves()) {
                XWPFTableRow row = leafTable.createRow();
                setCellText(row.getCell(0), String.valueOf(rank), 8, false, NAVY, ParagraphAlignment.CENTER);
                setCodeAndName(row.getCell(1), leaf.code(), leaf.title());
                setCellText(row.getCell(2), leaf.score() + " %", 8, true, NAVY, ParagraphAlignment.CENTER);
                setCellText(row.getCell(3), leaf.taxonomyRoot() + " · " + leaf.hierarchyPath(), 8, false, NAVY, ParagraphAlignment.LEFT);
                setCellText(row.getCell(4), reasons.reference(leaf.code(), leaf.reason(), leaf.reasonSource()),
                        8, false, NAVY, ParagraphAlignment.LEFT);
                styleDataRow(row, rank % 2 == 0 ? LIGHT_GRAY : "FFFFFF");
                rank++;
            }
            tableWidths(leafTable, 7, 31, 12, 34, 16);
            reasons.render(document, labels);
        }

        addHeading(document, labels.taxonomyBasis(), 2, false);
        XWPFTable evidence = document.createTable(1, 2);
        evidence.setWidth("100%");
        setMetadataRow(evidence.getRow(0), labels.catalogue(),
                report.metadata().taxonomyDataSource());
        addMetadataRow(evidence, labels.dataVersion(), report.metadata().taxonomyDataVersion());
        addMetadataRow(evidence, labels.sourceFile(), report.metadata().taxonomyCatalogueFile());
        addMetadataRow(evidence, labels.sourceDigest(), report.metadata().taxonomyCatalogueResourceSha256());
        addMetadataRow(evidence, labels.dataDigest(), report.metadata().taxonomyDataFingerprintSha256());
        addMetadataRow(evidence, labels.recordedTaxonomyDigest(),
                report.metadata().recordedTaxonomyFingerprintSha256());
        addMetadataRow(evidence, labels.promptDigest(), report.metadata().promptFingerprintSha256());
        addMetadataRow(evidence, labels.analysisDigest(),
                report.metadata().analysisSnapshotFingerprintSha256());
        addMetadataRow(evidence, labels.analysisSnapshot(), report.metadata().analysisSnapshotId());
        addMetadataRow(evidence, labels.requirementVersion(), requirementVersion(report, labels));
        addMetadataRow(evidence, labels.analysisCreatedAt(),
                formatInstant(report.metadata().analysisCreatedAt(), report.metadata().reportTimeZone()));
        addMetadataRow(evidence, labels.analysisCreatedBy(), report.metadata().analysisCreatedBy());
        addMetadataRow(evidence, labels.repository(), report.metadata().repositoryId());
        addMetadataRow(evidence, labels.workspace(), report.metadata().workspaceId());
        addMetadataRow(evidence, labels.branch(), report.metadata().branch());
        addMetadataRow(evidence, labels.basedOnCommit(), report.metadata().basedOnCommit());
        addMetadataRow(evidence, labels.analysisProvider(), report.metadata().analysisProvider());
        addMetadataRow(evidence, labels.analysisModel(), labels.modelName(report.metadata().analysisModel()));
        addMetadataRow(evidence, labels.analysisStatus(), labels.analysisState(report.metadata().analysisStatus()));
        addMetadataRow(evidence, labels.analysisDuration(), labels.durationMillis(report.metadata().analysisDurationMillis()));
        var review = report.scope().decisionTree().candidateReview();
        if (review == null) addMetadataRow(evidence, labels.decisionTreeCompleteness(), percent(report.metadata().completenessPercent()));
        else addMetadataRow(evidence, labels.candidateReview(), review.summary(labels.german()));
        tableWidths(evidence, 44, 56);
        evidence.getRows().forEach(row -> row.getTableCells().forEach(cell ->
                setCellMargins(cell, 28, 110, 28, 110)));

        if (!report.discrepancies().isEmpty()) {
            addHeading(document,
                    labels.german() ? "Dokumentierte Bewertungsabweichungen"
                            : "Documented scoring discrepancies",
                    2,
                    false);
            for (Object discrepancy : report.discrepancies()) {
                addBullet(document, String.valueOf(discrepancy));
            }
        }
    }

    private void addChapterHeading(
            XWPFDocument document,
            DecisionChapter chapter,
            DecisionReportLabels labels) {
        var writer=new WordDocumentWriter(document,labels);
        writer.heading(labels.chapter()+" "+chapter.number()+" · "+chapter.parentCode()+" · "+chapter.parentTitle(),2,DecisionTreeOverview.bookmark(chapter));
        writer.paragraph(labels.parentScore()+": "+(chapter.parentScore()==null?labels.notEvaluated():score(chapter.parentScore())));
    }

    private void addChildTable(
            XWPFDocument document,
            DecisionChapter chapter,
            DecisionReportLabels labels,
            DecisionNodeEvidence evidence) {
        XWPFTable table = document.createTable(1, 6);
        RationaleIndex reasons = new RationaleIndex();
        table.setWidth("100%");
        setHeaderRow(table.getRow(0), new String[]{
                labels.rank(), labels.node(), labels.score(), labels.localShare(),
                labels.disposition(), labels.rationale()
        });
        int rowNumber = 0;
        for (ChildDecision child : chapter.children()) {
            XWPFTableRow row = table.createRow();
            setCellText(row.getCell(0), child.rank() == null ? "—" : child.rank().toString(),
                    7, false, NAVY, ParagraphAlignment.CENTER);
            setCodeAndName(row.getCell(1), child.code(), child.title());
            setCellText(row.getCell(2), score(child.absoluteScore()), 7, true, NAVY,
                    ParagraphAlignment.CENTER);
            setCellText(row.getCell(3), percent(child.localSharePercent()), 7, false, NAVY,
                    ParagraphAlignment.CENTER);
            setCellText(row.getCell(4), disposition(child, labels), 7, false, NAVY,
                    ParagraphAlignment.LEFT);
            if (child.reason() == null || child.reason().isBlank()) {
                setCellText(row.getCell(5), labels.missingReason(), 8, false, NAVY, ParagraphAlignment.LEFT);
            } else if (evidence.matches(child.code(), child.reason(), child.reasonSource())) {
                var writer = new WordDocumentWriter(document, labels);
                writer.link(row.getCell(5).getParagraphs().getFirst(), DecisionNodeEvidence.reasonBookmark(child.code()), child.code());
            } else setCellText(row.getCell(5), reasons.reference(child.code(), child.reason(), child.reasonSource()),
                    8, false, NAVY, ParagraphAlignment.LEFT);
            String fill;
            if (child.leadingSibling()) {
                fill = LIGHT_TEAL;
            } else if (child.disposition() == DecisionRationaleReport.Disposition.REJECTED
                    || child.disposition() == DecisionRationaleReport.Disposition.NOT_EVALUATED) {
                fill = LIGHT_GRAY;
            } else {
                fill = rowNumber % 2 == 0 ? "FFFFFF" : "F8FAFB";
            }
            styleDataRow(row, fill);
            rowNumber++;
        }
        tableWidths(table, 6, 30, 10, 16, 22, 16);
        reasons.render(document, labels);
    }

    private void addAccentBar(XWPFDocument document) {
        XWPFTable bar = document.createTable(1, 2);
        bar.setWidth("100%");
        removeTableBorders(bar);
        shade(bar.getRow(0).getCell(0), NAVY);
        shade(bar.getRow(0).getCell(1), TEAL);
        bar.getRow(0).getCell(0).setWidth("72%");
        bar.getRow(0).getCell(1).setWidth("28%");
        setCellMargins(bar.getRow(0).getCell(0), 40, 0, 40, 0);
        setCellMargins(bar.getRow(0).getCell(1), 40, 0, 40, 0);
        clearCell(bar.getRow(0).getCell(0));
        clearCell(bar.getRow(0).getCell(1));
        // Word table cells must contain at least one paragraph.
        bar.getRow(0).getCell(0).addParagraph().setSpacingAfter(0);
        bar.getRow(0).getCell(1).addParagraph().setSpacingAfter(0);
    }

    private void addSectionHeading(XWPFDocument document, String number, String title) {
        XWPFParagraph kicker = document.createParagraph();
        kicker.setSpacingAfter(20);
        kicker.setPageBreak(true);
        kicker.setKeepNext(true);
        XWPFRun kickerRun = kicker.createRun();
        kickerRun.setText(number);
        kickerRun.setFontFamily(FONT);
        kickerRun.setFontSize(10);
        kickerRun.setBold(true);
        kickerRun.setColor(TEAL);
        XWPFParagraph heading = document.createParagraph();
        heading.setStyle("Heading1");
        heading.setSpacingBefore(0);
        heading.setKeepNext(true);
        heading.setSpacingAfter(220);
        XWPFRun run = heading.createRun();
        run.setText(title);
        run.setFontFamily(FONT);
        run.setFontSize(23);
        run.setBold(true);
        run.setColor(NAVY);
        setBottomBorder(heading, NAVY, 12);
    }

    private void addHeading(
            XWPFDocument document,
            String text,
            int level,
            boolean pageBreakBefore) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setStyle("Heading"+level);
        paragraph.setPageBreak(pageBreakBefore);
        if (paragraph.getCTP().getPPr() == null) {
            paragraph.getCTP().addNewPPr();
        }
        paragraph.setKeepNext(true);
        paragraph.setSpacingBefore(level == 2 ? 240 : 160);
        paragraph.setSpacingAfter(100);
        XWPFRun run = paragraph.createRun();
        run.setText(text);
        run.setFontFamily(FONT);
        run.setBold(true);
        run.setColor(NAVY);
        run.setFontSize(level == 2 ? 15 : 12);
    }

    private XWPFParagraph addLabel(XWPFDocument document, String label) {
        XWPFParagraph paragraph = document.createParagraph();
        if (paragraph.getCTP().getPPr() == null) {
            paragraph.getCTP().addNewPPr();
        }
        paragraph.setKeepNext(true);
        paragraph.setSpacingBefore(80);
        paragraph.setSpacingAfter(40);
        XWPFRun run = paragraph.createRun();
        run.setText(label.toUpperCase(Locale.ROOT));
        run.setFontFamily(FONT);
        run.setFontSize(8);
        run.setBold(true);
        run.setColor(TEAL);
        run.setCharacterSpacing(15);
        return paragraph;
    }

    private void addLeadParagraph(XWPFDocument document, String text) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingAfter(180);
        setLineSpacing(paragraph, 1.15);
        XWPFRun run = paragraph.createRun();
        run.setText(text);
        run.setFontFamily(FONT);
        run.setFontSize(13);
        run.setColor(NAVY);
    }

    private void addCatalogueDescription(XWPFDocument document, String text) {
        int firstParagraph = document.getParagraphs().size();
        CatalogueReportText.write(text, () -> {
            XWPFParagraph paragraph = document.createParagraph();
            paragraph.setSpacingAfter(110);
            setLineSpacing(paragraph, 1.08);
            return paragraph;
        }, 9);
        for (var paragraph : document.getParagraphs().subList(firstParagraph, document.getParagraphs().size())) {
            for (var run : paragraph.getRuns()) {
                if (run.getFontFamily() == null) run.setFontFamily(FONT);
                run.setColor(MUTED);
            }
        }
    }

    private void addBodyParagraph(XWPFDocument document, String text, boolean muted) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingAfter(110);
        setLineSpacing(paragraph, 1.08);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(FONT);
        run.setFontSize(9);
        run.setColor(muted ? MUTED : "26303A");
    }

    private void addRationaleBox(
            XWPFDocument document,
            String heading,
            String body,
            String fill) {
        XWPFTable table = document.createTable(1, 1);
        table.setWidth("100%");
        table.getRow(0).setCantSplitRow(true);
        removeTableBorders(table);
        XWPFTableCell cell = table.getRow(0).getCell(0);
        shade(cell, fill);
        setTopCellBorder(cell, TEAL, 18);
        setCellMargins(cell, 150, 180, 150, 180);
        clearCell(cell);
        XWPFParagraph headingParagraph = cell.addParagraph();
        headingParagraph.setSpacingAfter(50);
        headingParagraph.setKeepNext(true);
        XWPFRun headingRun = headingParagraph.createRun();
        headingRun.setText(heading);
        headingRun.setFontFamily(FONT);
        headingRun.setFontSize(10);
        headingRun.setBold(true);
        headingRun.setColor(NAVY);
        XWPFParagraph bodyParagraph = cell.addParagraph();
        bodyParagraph.setSpacingAfter(0);
        XWPFRun bodyRun = bodyParagraph.createRun();
        bodyRun.setText(body);
        bodyRun.setFontFamily(FONT);
        bodyRun.setFontSize(9);
        bodyRun.setColor("26303A");
        spacer(document, 6);
    }

    private void addWarningBox(XWPFDocument document, String heading, List<String> warnings) {
        XWPFTable table = document.createTable(1, 1);
        table.setWidth("100%");
        XWPFTableCell cell = table.getRow(0).getCell(0);
        shade(cell, WARNING);
        setLeftCellBorder(cell, WARNING_BORDER, 18);
        setCellMargins(cell, 140, 180, 140, 180);
        clearCell(cell);
        XWPFParagraph title = cell.addParagraph();
        title.setSpacingAfter(50);
        XWPFRun titleRun = title.createRun();
        titleRun.setText(heading);
        titleRun.setFontFamily(FONT);
        titleRun.setFontSize(10);
        titleRun.setBold(true);
        titleRun.setColor("745400");
        for (String warning : warnings) {
            XWPFParagraph bullet = cell.addParagraph();
            bullet.setIndentationLeft(220);
            bullet.setFirstLineIndent(-160);
            bullet.setSpacingAfter(40);
            XWPFRun run = bullet.createRun();
            run.setText("• " + warning);
            run.setFontFamily(FONT);
            run.setFontSize(8);
            run.setColor("4F3C00");
        }
    }

    private void addMetadataRow(XWPFTable table, String label, String value) {
        setMetadataRow(table.createRow(), label, value);
    }

    private void setMetadataRow(XWPFTableRow row, String label, String value) {
        row.setCantSplitRow(true);
        setCellText(row.getCell(0), label, 8, true, NAVY, ParagraphAlignment.LEFT);
        setCellText(row.getCell(1), value, 8, false, "26303A", ParagraphAlignment.LEFT);
        shade(row.getCell(0), LIGHT_GRAY);
        shade(row.getCell(1), "FFFFFF");
        setCellMargins(row.getCell(0), 80, 110, 80, 110);
        setCellMargins(row.getCell(1), 80, 110, 80, 110);
        setCellBorders(row.getCell(0), LINE, 3);
        setCellBorders(row.getCell(1), LINE, 3);
    }

    private void setHeaderRow(XWPFTableRow row, String[] headers) {
        for (int index = 0; index < headers.length; index++) {
            XWPFTableCell cell = row.getCell(index);
            shade(cell, NAVY);
            setCellMargins(cell, 80, 80, 80, 80);
            setCellText(cell, headers[index], 7, true, "FFFFFF", ParagraphAlignment.LEFT);
        }
        row.setRepeatHeader(true);
    }

    private void setCodeAndName(XWPFTableCell cell, String code, String name) {
        clearCell(cell);
        XWPFParagraph paragraph = cell.addParagraph();
        paragraph.setSpacingAfter(0);
        XWPFRun codeRun = paragraph.createRun();
        codeRun.setText(code);
        codeRun.setFontFamily(MONO_FONT);
        codeRun.setFontSize(8);
        codeRun.setBold(true);
        codeRun.setColor(NAVY);
        XWPFRun nameRun = paragraph.createRun();
        nameRun.addBreak();
        nameRun.setText(name);
        nameRun.setFontFamily(FONT);
        nameRun.setFontSize(7);
        nameRun.setColor(MUTED);
    }

    private void setCellText(
            XWPFTableCell cell,
            String value,
            int fontSize,
            boolean bold,
            String color,
            ParagraphAlignment alignment) {
        clearCell(cell);
        XWPFParagraph paragraph = cell.addParagraph();
        paragraph.setAlignment(alignment);
        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(0);
        XWPFRun run = paragraph.createRun();
        run.setText(value == null || value.isBlank() ? "—" : value);
        run.setFontFamily(FONT);
        run.setFontSize(fontSize);
        run.setBold(bold);
        run.setColor(color);
    }

    private void styleDataRow(XWPFTableRow row, String fill) {
        row.setCantSplitRow(true);
        for (XWPFTableCell cell : row.getTableCells()) {
            shade(cell, fill);
            setCellMargins(cell, 70, 70, 70, 70);
            setCellBorders(cell, LINE, 2);
            cell.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.TOP);
        }
        try {
            row.setCantSplitRow(true);
        } catch (Exception ignored) {
            // Older POI builds may not expose the convenience method.
        }
    }

    private void clearCell(XWPFTableCell cell) {
        while (!cell.getParagraphs().isEmpty()) {
            cell.removeParagraph(0);
        }
    }

    private void shade(XWPFTableCell cell, String color) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        CTShd shading = properties.isSetShd() ? properties.getShd() : properties.addNewShd();
        shading.setFill(color);
    }

    private void setCellMargins(
            XWPFTableCell cell,
            int top,
            int left,
            int bottom,
            int right) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        var margins = properties.isSetTcMar() ? properties.getTcMar() : properties.addNewTcMar();
        if (!margins.isSetTop()) margins.addNewTop();
        if (!margins.isSetLeft()) margins.addNewLeft();
        if (!margins.isSetBottom()) margins.addNewBottom();
        if (!margins.isSetRight()) margins.addNewRight();
        margins.getTop().setW(BigInteger.valueOf(top));
        margins.getLeft().setW(BigInteger.valueOf(left));
        margins.getBottom().setW(BigInteger.valueOf(bottom));
        margins.getRight().setW(BigInteger.valueOf(right));
    }

    private void setCellBorders(XWPFTableCell cell, String color, int size) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        var borders = properties.isSetTcBorders()
                ? properties.getTcBorders() : properties.addNewTcBorders();
        configureBorder(borders.isSetTop() ? borders.getTop() : borders.addNewTop(), color, size);
        configureBorder(borders.isSetBottom() ? borders.getBottom() : borders.addNewBottom(), color, size);
        configureBorder(borders.isSetLeft() ? borders.getLeft() : borders.addNewLeft(), color, size);
        configureBorder(borders.isSetRight() ? borders.getRight() : borders.addNewRight(), color, size);
    }

    private void setLeftCellBorder(XWPFTableCell cell, String color, int size) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        var borders = properties.isSetTcBorders()
                ? properties.getTcBorders() : properties.addNewTcBorders();
        configureBorder(borders.isSetLeft() ? borders.getLeft() : borders.addNewLeft(), color, size);
    }

    private void setTopCellBorder(XWPFTableCell cell, String color, int size) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        var borders = properties.isSetTcBorders()
                ? properties.getTcBorders() : properties.addNewTcBorders();
        configureBorder(borders.isSetTop() ? borders.getTop() : borders.addNewTop(), color, size);
    }

    private void removeTableBorders(XWPFTable table) {
        CTTbl tableXml = table.getCTTbl();
        CTTblPr properties = tableXml.getTblPr();
        if (properties == null) {
            properties = tableXml.addNewTblPr();
        }
        CTTblBorders borders = properties.isSetTblBorders()
                ? properties.getTblBorders() : properties.addNewTblBorders();
        noBorder(borders.isSetTop() ? borders.getTop() : borders.addNewTop());
        noBorder(borders.isSetBottom() ? borders.getBottom() : borders.addNewBottom());
        noBorder(borders.isSetLeft() ? borders.getLeft() : borders.addNewLeft());
        noBorder(borders.isSetRight() ? borders.getRight() : borders.addNewRight());
        noBorder(borders.isSetInsideH() ? borders.getInsideH() : borders.addNewInsideH());
        noBorder(borders.isSetInsideV() ? borders.getInsideV() : borders.addNewInsideV());
    }

    private void noBorder(CTBorder border) {
        border.setVal(STBorder.NIL);
    }

    private void configureBorder(CTBorder border, String color, int size) {
        border.setVal(STBorder.SINGLE);
        border.setColor(color);
        border.setSz(BigInteger.valueOf(size));
    }

    private void setBottomBorder(XWPFParagraph paragraph, String color, int size) {
        CTPPr properties = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr() : paragraph.getCTP().addNewPPr();
        CTPBdr borders = properties.isSetPBdr() ? properties.getPBdr() : properties.addNewPBdr();
        configureBorder(borders.isSetBottom() ? borders.getBottom() : borders.addNewBottom(), color, size);
    }

    private void setTopBorder(XWPFParagraph paragraph, String color, int size) {
        CTPPr properties = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr() : paragraph.getCTP().addNewPPr();
        CTPBdr borders = properties.isSetPBdr() ? properties.getPBdr() : properties.addNewPBdr();
        configureBorder(borders.isSetTop() ? borders.getTop() : borders.addNewTop(), color, size);
    }

    private void addSimpleField(
            XWPFParagraph paragraph,
            String instruction,
            String fallback,
            int fontSize,
            String color) {
        CTSimpleField field = paragraph.getCTP().addNewFldSimple();
        field.setInstr(instruction);
        var runXml = field.addNewR();
        var properties = runXml.addNewRPr();
        properties.addNewColor().setVal(color);
        properties.addNewSz().setVal(BigInteger.valueOf(fontSize * 2L));
        CTText text = runXml.addNewT();
        text.setStringValue(fallback);
    }

    private void addBullet(XWPFDocument document, String text) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setIndentationLeft(260);
        paragraph.setFirstLineIndent(-170);
        paragraph.setSpacingAfter(50);
        XWPFRun run = paragraph.createRun();
        run.setText("• " + text);
        run.setFontFamily(FONT);
        run.setFontSize(8);
        run.setColor("26303A");
    }

    /** Keep prose out of narrow numeric tables; source is part of the deduplication key. */
    private final class RationaleIndex {
        private record Evidence(String text, DecisionRationaleReport.ReasonSource source) {}
        private final Map<Evidence, List<String>> entries = new LinkedHashMap<>();

        String reference(String code, String text, DecisionRationaleReport.ReasonSource source) {
            Evidence evidence = new Evidence(text, source);
            entries.computeIfAbsent(evidence, ignored -> new ArrayList<>()).add(code);
            return "R" + (new ArrayList<>(entries.keySet()).indexOf(evidence) + 1);
        }

        void render(XWPFDocument document, DecisionReportLabels labels) {
            int index = 1;
            for (var entry : entries.entrySet()) {
                addLabel(document, "R" + index++ + " · " + String.join(", ", entry.getValue())
                        + " · " + reasonSource(entry.getKey().source(), labels));
                addBodyParagraph(document, DecisionReportPresentation.reason(entry.getKey().text(), entry.getKey().source(), labels), false);
            }
        }
    }

    private void tableWidths(XWPFTable table, int... percentages) {
        table.setWidth("100%");
        var properties = table.getCTTbl().getTblPr();
        var layout = properties.isSetTblLayout() ? properties.getTblLayout() : properties.addNewTblLayout();
        layout.setType(org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblLayoutType.FIXED);
        var grid = table.getCTTbl().getTblGrid();
        if (grid == null) grid = table.getCTTbl().addNewTblGrid();
        while (grid.sizeOfGridColArray() > 0) grid.removeGridCol(0);
        for (int percent : percentages) grid.addNewGridCol().setW(BigInteger.valueOf(9806L * percent / 100));
        for (var row : table.getRows()) for (int i = 0; i < percentages.length; i++)
            row.getCell(i).setWidth(percentages[i] + "%");
    }

    private void spacer(XWPFDocument document, int points) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBetween(points, org.apache.poi.xwpf.usermodel.LineSpacingRule.EXACT);
        paragraph.createRun().setText("");
    }

    private void setLineSpacing(XWPFParagraph paragraph, double multiplier) {
        CTPPr properties = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr() : paragraph.getCTP().addNewPPr();
        var spacing = properties.isSetSpacing() ? properties.getSpacing() : properties.addNewSpacing();
        spacing.setLine(BigInteger.valueOf(Math.round(240 * multiplier)));
        spacing.setLineRule(STLineSpacingRule.AUTO);
    }

    private String statusLabel(DecisionRationaleReport report, DecisionReportLabels labels) {
        return switch (report.status()) {
            case FINAL -> labels.finalStatus();
            case FINAL_WITH_WARNINGS -> labels.finalWarnings();
            case DRAFT_INCOMPLETE -> labels.draft();
            case NO_RESULT -> labels.noResult();
        };
    }

    private String disposition(ChildDecision child, DecisionReportLabels labels) {
        return labels.disposition(child.disposition(), false);
    }

    private String reasonSource(
            DecisionRationaleReport.ReasonSource source,
            DecisionReportLabels labels) {
        if (source == null) {
            return labels.missingReason();
        }
        return switch (source) {
            case AI_SCORING -> labels.aiReason();
            case DETERMINISTIC_TRACE -> labels.deterministicReason();
            case REQUIREMENT_ASSESSMENT -> labels.german() ? "Anforderungsbeurteilung" : "Requirement assessment";
            case CANDIDATE_REVIEW -> labels.candidateReview();
            case MISSING -> labels.missingReason();
        };
    }

    private String requirementVersion(DecisionRationaleReport report, DecisionReportLabels labels) {
        if (report.metadata().requirementVersionNumber() == null) {
            return "—";
        }
        StringBuilder value = new StringBuilder("v")
                .append(report.metadata().requirementVersionNumber());
        if (report.metadata().requirementId() != null) {
            value.append(" · ").append(labels.requirementId()).append(' ').append(report.metadata().requirementId());
        }
        if (report.metadata().projectId() != null) {
            value.append(" · ").append(labels.project()).append(' ').append(report.metadata().projectId());
        }
        return value.toString();
    }

    private String footerText(DecisionRationaleReport report, DecisionReportLabels labels) {
        return labels.generatedNotice() + " · "
                + formatInstant(report.metadata().generatedAt(), report.metadata().reportTimeZone())
                + " · " + report.metadata().generatedBy()
                + " · Taxonomy " + report.metadata().taxonomyApplicationVersion()
                + " · " + report.metadata().taxonomyDataVersion();
    }

    private String formatInstant(Instant instant, String zone) {
        if (instant == null) {
            return "—";
        }
        ZoneId zoneId;
        try {
            zoneId = ZoneId.of(zone);
        } catch (Exception ignored) {
            zoneId = ZoneOffset.UTC;
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss z", Locale.GERMANY)
                .withZone(zoneId)
                .format(instant);
    }

    private String score(Double value) {
        return value == null ? "—" : com.taxonomy.dto.AnalysisPercentages.display(value).replace("%", " %");
    }

    private String percent(Double value) {
        if (value == null) {
            return "—";
        }
        return com.taxonomy.dto.AnalysisPercentages.display(value).replace("%", " %");
    }
}
