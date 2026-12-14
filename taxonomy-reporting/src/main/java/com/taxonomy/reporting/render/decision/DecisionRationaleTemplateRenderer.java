package com.taxonomy.reporting.render.decision;

import com.taxonomy.reporting.render.document.RequirementReportText;
import com.taxonomy.reporting.render.document.WordReportLayoutException;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;

import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.reporting.templates.DecisionRationaleTemplateContract;
import com.taxonomy.templates.api.TemplateNotFoundException;
import com.taxonomy.templates.api.DocumentTemplates;
import com.taxonomy.templates.api.TemplateFile;

import org.apache.poi.ooxml.POIXMLProperties;
import org.apache.poi.xwpf.usermodel.BodyElementType;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import com.taxonomy.reporting.templates.RepeatableWordLayout;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTText;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Materializes the hierarchical decision report into the currently versioned DOTX template.
 *
 * <p>The existing renderer remains the single implementation of dynamic chapters, tables,
 * diagrams, and appendix semantics. This adapter opens the editable cover/header/footer
 * template, replaces stable tokens, removes the body marker, and invokes those proven
 * rendering stages through its package-level typed body writer.</p>
 */
@Component
public final class DecisionRationaleTemplateRenderer {

    private static final String DOCX_MAIN_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml";
    private static final String WORD_NAMESPACE =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String TEMPLATE_ID_PROPERTY = "Taxonomy.Template.Id";
    private static final String TEMPLATE_COMMIT_PROPERTY = "Taxonomy.Template.Commit";
    private static final String TEMPLATE_SHA256_PROPERTY =
            "Taxonomy.Template.PackageSha256";
    private static final String TEMPLATE_SCHEMA_VERSION_PROPERTY =
            "Taxonomy.Template.SchemaVersion";

    private final DocumentTemplates templates;
    private final DecisionRationaleTemplateContract contract;

    public DecisionRationaleTemplateRenderer(
            DocumentTemplates templates,
            DecisionRationaleTemplateContract contract) {
        this.templates = Objects.requireNonNull(templates, "templates");
        this.contract = Objects.requireNonNull(contract, "contract");
    }

    public byte[] render(
            DecisionRationaleDocxRenderer delegate,
            DecisionRationaleReport report) {
        return renderArtifact(delegate, report).bytes();
    }

    ReportRenderResult renderArtifact(
            DecisionRationaleDocxRenderer delegate,
            DecisionRationaleReport report) {
        Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(report, "report");

        TemplateFile template;
        try {
            template = templates.downloadCurrentValidated(
                    DecisionRationaleTemplateContract.TEMPLATE_ID);
        } catch (TemplateNotFoundException exception) {
            throw unavailable(
                    "Required template is missing. Restart Taxonomy to seed the bundled "
                            + "default or upload a valid template with ID '"
                            + DecisionRationaleTemplateContract.TEMPLATE_ID + "'.",
                    exception);
        } catch (Exception exception) {
            throw unavailable("Required template could not be validated: "
                    + safeMessage(exception), exception);
        }
        return renderArtifact(delegate, report, template);
    }

    ReportRenderResult renderArtifact(DecisionRationaleDocxRenderer delegate,
            DecisionRationaleReport report, TemplateFile template) {
        if (!DecisionRationaleTemplateContract.TEMPLATE_ID.equals(template.manifest().templateId())) {
            throw new IllegalArgumentException("The template does not belong to the decision report family");
        }
        DecisionReportTemplateProvenance provenance =
                DecisionReportTemplateProvenance.from(template);
        DecisionReportLabels labels = DecisionReportLabels.forReport(report);
        var layout = new RepeatableWordLayout();
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(
                    rewriteWordPackage(template.content(), layout::extract, true)));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            contract.validateDocument(document);
            boolean bundled = "taxonomy-bootstrap".equals(template.manifest().updatedBy());
            if (bundled) {
                localizeDefaultTemplate(document, labels);
                com.taxonomy.reporting.render.document.WordDocumentWriter.configureBundledTemplateTypography(document);
            }
            var options = report.scope().options();
            // An administrator's layout owns the entire cover before the body marker.
            var requirement = bundled && options.usesBriefLayout() && options.includes(DecisionReportOptions.Section.TITLE_PAGE)
                    ? requirementCoverStart(document, labels) : null;
            replaceTokens(document, tokenValues(report, labels, template));
            removeBodyMarker(document, report.scope().options().includes(DecisionReportOptions.Section.TITLE_PAGE));

            delegate.writeReportBody(document, report, labels);
            if (requirement != null) DecisionRationaleDocxRenderer.leadWithBriefSummary(document, requirement);
            writeTemplateProvenanceProperties(document, provenance);

            document.write(output);
            byte[] generated = output.toByteArray();
            if (!layout.isEmpty()) generated = rewriteWordPackage(generated, xml -> layout.materialize(xml, report), false);
            return new ReportRenderResult(generated, provenance.artifactMetadata());
        } catch (com.taxonomy.reporting.render.document.WordReportLayoutException exception) {
            throw exception;
        } catch (Exception exception) {
            throw unavailable(
                    "Could not materialize template commit " + template.commitId()
                            + ": " + safeMessage(exception),
                    exception);
        }
    }

    private static org.w3c.dom.Node requirementCoverStart(XWPFDocument document, DecisionReportLabels labels) {
        XWPFParagraph previous = null;
        for (var block : document.getBodyElements()) {
            var paragraph = block instanceof XWPFParagraph p ? p : null;
            var table = block instanceof XWPFTable t ? t : null;
            String text = paragraph != null ? paragraph.getText() : table != null ? table.getText() : "";
            if (text.contains(DecisionRationaleTemplateContract.REQUIREMENT_TOKEN)) {
                if (previous != null && previous.getText().strip().equalsIgnoreCase(labels.requirement()))
                    return previous.getCTP().getDomNode();
                return paragraph != null ? paragraph.getCTP().getDomNode() : table.getCTTbl().getDomNode();
            }
            previous = paragraph;
        }
        return null;
    }

    private static Map<String, String> tokenValues(
            DecisionRationaleReport report,
            DecisionReportLabels labels,
            TemplateFile template) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(DecisionRationaleTemplateContract.TITLE_TOKEN, value(report.title()));
        values.put("{{taxonomy.report.subtitle}}", labels.subtitle());
        values.put("{{taxonomy.report.status}}", statusLabel(report, labels));
        values.put(DecisionRationaleTemplateContract.REQUIREMENT_TOKEN,
                RequirementReportText.plain(report.requirement()));
        values.put("{{taxonomy.report.generatedAt}}",
                formatInstant(report.metadata().generatedAt(),
                        report.metadata().reportTimeZone(),
                        labels.german()));
        values.put("{{taxonomy.report.generatedBy}}",
                value(report.metadata().generatedBy()));
        values.put("{{taxonomy.report.taxonomyVersion}}",
                value(report.metadata().taxonomyDataVersion()));
        values.put("{{taxonomy.report.applicationVersion}}",
                value(report.metadata().taxonomyApplicationVersion()));
        values.put("{{taxonomy.report.commit}}",
                value(report.metadata().taxonomyBuildCommit()));
        values.put("{{taxonomy.report.repository}}",
                value(report.metadata().repositoryId()));
        values.put("{{taxonomy.report.workspace}}",
                value(report.metadata().workspaceId()));
        values.put("{{taxonomy.report.branch}}",
                value(report.metadata().branch()));
        values.put("{{taxonomy.report.basedOnCommit}}",
                value(report.metadata().basedOnCommit()));
        values.put("{{taxonomy.report.analysisProvider}}",
                value(report.metadata().analysisProvider()));
        values.put("{{taxonomy.template.id}}",
                DecisionRationaleTemplateContract.TEMPLATE_ID);
        values.put("{{taxonomy.template.commit}}",
                abbreviate(template.commitId()));
        values.put("{{taxonomy.template.sha256}}",
                value(template.manifest().packageSha256()));
        return Map.copyOf(values);
    }

    private static void writeTemplateProvenanceProperties(
            XWPFDocument document,
            DecisionReportTemplateProvenance provenance) {
        POIXMLProperties.CustomProperties properties =
                document.getProperties().getCustomProperties();
        replaceCustomProperty(
                properties,
                TEMPLATE_ID_PROPERTY,
                provenance.templateId());
        replaceCustomProperty(
                properties,
                TEMPLATE_COMMIT_PROPERTY,
                provenance.commitId());
        replaceCustomProperty(
                properties,
                TEMPLATE_SHA256_PROPERTY,
                provenance.packageSha256());
        replaceCustomProperty(
                properties,
                TEMPLATE_SCHEMA_VERSION_PROPERTY,
                Integer.toString(provenance.schemaVersion()));
    }

    private static void replaceCustomProperty(
            POIXMLProperties.CustomProperties properties,
            String name,
            String value) {
        var underlying = properties.getUnderlyingProperties();
        for (int index = underlying.sizeOfPropertyArray() - 1;
                index >= 0;
                index--) {
            if (name.equals(underlying.getPropertyArray(index).getName())) {
                underlying.removeProperty(index);
            }
        }
        properties.addProperty(name, value);
    }

    private static void replaceTokens(
            XWPFDocument document,
            Map<String, String> values) {
        replaceContainer(document.getParagraphs(), document.getTables(), values);
        for (XWPFHeader header : document.getHeaderList()) {
            replaceContainer(header.getParagraphs(), header.getTables(), values);
        }
        for (XWPFFooter footer : document.getFooterList()) {
            replaceContainer(footer.getParagraphs(), footer.getTables(), values);
        }
    }

    /** Localize the seeded cover and footer without rewriting administrator-authored template wording. */
    private static void localizeDefaultTemplate(XWPFDocument document, DecisionReportLabels labels) {
        for (int index = document.getBodyElements().size() - 1; index >= 0; index--) {
            if (document.getBodyElements().get(index) instanceof XWPFParagraph paragraph
                    && "Organisation · Organisationseinheit".equals(paragraph.getText()))
                document.removeBodyElement(index);
        }
        var coverLabels = Map.of(
                "TAXONOMY · DECISION EVIDENCE", labels.evidenceEyebrow(),
                "Zugrunde liegende Anforderung / Underlying requirement", labels.requirement(),
                "Erzeugung und Versionsnachweis / Generation and version evidence", labels.provenance(),
                "Erzeugt am / Generated at", labels.generatedAt(),
                "Erzeugt durch / Generated by", labels.generatedBy(),
                "Taxonomieversion / Taxonomy version", labels.german() ? "Taxonomieversion" : "Taxonomy version",
                "Diese Titelseite, Kopf- und Fußzeilen sowie Organisationsangaben können in Microsoft Word angepasst werden.",
                labels.german() ? "Diese Titelseite, Kopf- und Fußzeilen sowie Organisationsangaben können in Microsoft Word angepasst werden."
                        : "This title page, headers, footers and organization details can be edited in Microsoft Word.");
        for (var part : document.getDocument().getBody().selectPath(
                "declare namespace w='" + WORD_NAMESPACE + "'; .//w:t")) {
            if (part instanceof CTText text) {
                String localized = coverLabels.get(text.getStringValue());
                if (localized != null) text.setStringValue(localized);
            }
        }
        for (var footer : document.getFooterList()) {
            for (var table : footer.getTables()) widenDefaultPageCounter(table);
            for (var part : footer._getHdrFtr().selectPath(
                    "declare namespace w='" + WORD_NAMESPACE + "'; .//w:t")) {
                if (part instanceof CTText text) {
                    String contents = text.getStringValue();
                    if ("Page ".equals(contents)) setWordText(text, labels.page() + " ");
                    else if (labels.german() && contents.contains(" · template {{taxonomy.template.id}}"))
                        text.setStringValue(contents.replace(" · template ", " · Vorlage "));
                }
            }
        }
    }

    /** Match the seeded footer before token replacement; custom layout and stored bytes are untouched. */
    private static void widenDefaultPageCounter(XWPFTable table) {
        var grid = table.getCTTbl().getTblGrid();
        if (table.getNumberOfRows() != 1 || table.getRow(0).getTableCells().size() != 2
                || grid == null || grid.sizeOfGridColArray() != 2
                || !"7600".equals(String.valueOf(grid.getGridColArray(0).getW()))
                || !"1400".equals(String.valueOf(grid.getGridColArray(1).getW()))
                || !table.getRow(0).getCell(0).getText().equals(
                        "{{taxonomy.report.generatedBy}} · {{taxonomy.report.applicationVersion}} · template {{taxonomy.template.id}}@{{taxonomy.template.commit}}")) return;
        var fields = table.getRow(0).getCell(1).getParagraphs().stream()
                .flatMap(paragraph -> paragraph.getCTP().getFldSimpleList().stream())
                .map(field -> field.getInstr().strip()).toList();
        if (!fields.equals(List.of("PAGE", "NUMPAGES"))) return;
        grid.getGridColArray(0).setW(java.math.BigInteger.valueOf(7200));
        grid.getGridColArray(1).setW(java.math.BigInteger.valueOf(1800));
        table.getRow(0).getCell(0).setWidth("7200");
        table.getRow(0).getCell(1).setWidth("1800");
    }

    private static void replaceContainer(
            List<XWPFParagraph> paragraphs,
            List<XWPFTable> tables,
            Map<String, String> values) {
        for (XWPFParagraph paragraph : paragraphs) {
            replaceParagraph(paragraph, values);
        }
        for (XWPFTable table : tables) {
            replaceTable(table, values);
        }
    }

    private static void replaceTable(
            XWPFTable table,
            Map<String, String> values) {
        for (XWPFTableRow row : table.getRows()) {
            for (XWPFTableCell cell : row.getTableCells()) {
                replaceContainer(cell.getParagraphs(), cell.getTables(), values);
            }
        }
    }

    /**
     * Replace tokens across run boundaries while retaining the first run's formatting.
     *
     * <p>Word may split a visually contiguous placeholder into several runs after an
     * administrator edits its formatting. Preserve text and formatting on either side
     * and place each replacement in the first text run participating in its token.</p>
     */
    private static void replaceParagraph(
            XWPFParagraph paragraph,
            Map<String, String> values) {
        var texts = paragraph.getRuns().stream().flatMap(run -> run.getCTR().getTList().stream()).toList();
        var pieces = texts.stream().map(org.apache.xmlbeans.XmlString::getStringValue).toList();
        var replaced = RepeatableWordLayout.replaceRuns(pieces, values);
        for (int i = 0; i < texts.size(); i++) {
            if (!pieces.get(i).equals(replaced.get(i))) {
                setWordText(texts.get(i), replaced.get(i));
            }
        }
    }

    private static void setWordText(CTText text, String value) {
        String[] lines = value.split("\\R", -1);
        text.setStringValue(lines[0]);
        text.setSpace(org.apache.xmlbeans.impl.xb.xmlschema.SpaceAttribute.Space.PRESERVE);
        if (lines.length == 1) return;
        // Place real line breaks inside the existing styled run, ahead of any following inline content.
        var element = text.getDomNode();
        var run = element.getParentNode();
        var next = element.getNextSibling();
        var document = element.getOwnerDocument();
        for (int i = 1; i < lines.length; i++) {
            run.insertBefore(document.createElementNS(WORD_NAMESPACE, "w:br"), next);
            var line = document.createElementNS(WORD_NAMESPACE, "w:t");
            line.setAttributeNS(javax.xml.XMLConstants.XML_NS_URI, "xml:space", "preserve");
            line.appendChild(document.createTextNode(lines[i]));
            run.insertBefore(line, next);
        }
    }

    private static void removeBodyMarker(XWPFDocument document, boolean keepCover) {
        List<IBodyElement> elements = new ArrayList<>(document.getBodyElements());
        for (int index = 0; index < elements.size(); index++) {
            IBodyElement element = elements.get(index);
            if (element.getElementType() != BodyElementType.PARAGRAPH) {
                continue;
            }
            XWPFParagraph paragraph = (XWPFParagraph) element;
            if (DecisionRationaleTemplateContract.BODY_MARKER
                    .equals(paragraph.getText().strip())) {
                if (!keepCover) {
                    // The validated prefix is the cover. Keep the package (styles, headers,
                    // footers and template provenance), removing only those body elements.
                    var body = document.getDocument().getBody();
                    org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr inherited = null;
                    for (int prefix = 0; prefix < index; prefix++) {
                        if (elements.get(prefix) instanceof XWPFParagraph p && p.getCTP().isSetPPr()
                                && p.getCTP().getPPr().isSetSectPr()) {
                            var current = p.getCTP().getPPr().getSectPr();
                            if (inherited == null) inherited = (org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr) current.copy();
                            else {
                                if (current.isSetPgSz()) inherited.setPgSz(current.getPgSz());
                                if (current.isSetPgMar()) inherited.setPgMar(current.getPgMar());
                                if (current.sizeOfHeaderReferenceArray() > 0) inherited.setHeaderReferenceArray(current.getHeaderReferenceArray());
                                if (current.sizeOfFooterReferenceArray() > 0) inherited.setFooterReferenceArray(current.getFooterReferenceArray());
                            }
                        }
                    }
                    if (inherited != null) {
                        var finalSection = body.isSetSectPr() ? body.getSectPr() : body.addNewSectPr();
                        if (!finalSection.isSetPgSz() && inherited.isSetPgSz()) finalSection.setPgSz(inherited.getPgSz());
                        if (!finalSection.isSetPgMar() && inherited.isSetPgMar()) finalSection.setPgMar(inherited.getPgMar());
                        if (finalSection.sizeOfHeaderReferenceArray() == 0) finalSection.setHeaderReferenceArray(inherited.getHeaderReferenceArray());
                        if (finalSection.sizeOfFooterReferenceArray() == 0) finalSection.setFooterReferenceArray(inherited.getFooterReferenceArray());
                    }
                    for (int prefix = index; prefix >= 0; prefix--) document.removeBodyElement(prefix);
                    return;
                }
                document.removeBodyElement(index);
                // The generated section heading owns the body page break. A trailing
                // empty hard-break paragraph can overflow the cover and skip a page.
                // Preserve all template content, drawings and section definitions.
                if (index > 0 && elements.get(index - 1) instanceof XWPFParagraph previous
                        && previous.getText().isBlank()
                        && !(previous.getCTP().isSetPPr() && previous.getCTP().getPPr().isSetSectPr())
                        && previous.getRuns().stream().allMatch(run ->
                                run.getCTR().sizeOfDrawingArray() == 0 && run.getCTR().sizeOfPictArray() == 0)
                        && previous.getRuns().stream().anyMatch(run -> run.getCTR().getBrList().stream()
                        .anyMatch(br -> org.openxmlformats.schemas.wordprocessingml.x2006.main.STBrType.PAGE.equals(br.getType())))) {
                    document.removeBodyElement(index - 1);
                }
                return;
            }
        }
        throw new IllegalArgumentException(
                "Required body marker "
                        + DecisionRationaleTemplateContract.BODY_MARKER
                        + " was not found");
    }

    /**
     * A DOTX and a DOCX use the same package structure but different main-part content
     * types. Convert before Apache POI opens the package so the emitted artifact is a
     * genuine DOCX rather than a template with a misleading file extension.
     */
    private static byte[] rewriteWordPackage(byte[] archive, java.util.function.UnaryOperator<byte[]> mainDocument,
                                             boolean convertTemplate) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(archive.length);
        boolean contentTypeChanged = false;
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(archive));
             ZipOutputStream zip = new ZipOutputStream(output)) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                byte[] content = input.readAllBytes();
                if ("word/document.xml".equals(entry.getName())) content = mainDocument.apply(content);
                if (convertTemplate && "[Content_Types].xml".equals(entry.getName())) {
                    String xml = new String(content, StandardCharsets.UTF_8);
                    if (!xml.contains(com.taxonomy.templates.api.OoxmlTemplateMediaTypes.DOTX_MAIN_CONTENT_TYPE)) {
                        throw new IOException(
                                "Template package does not declare the DOTX main content type");
                    }
                    xml = xml.replace(
                            com.taxonomy.templates.api.OoxmlTemplateMediaTypes.DOTX_MAIN_CONTENT_TYPE,
                            DOCX_MAIN_CONTENT_TYPE);
                    content = xml.getBytes(StandardCharsets.UTF_8);
                    contentTypeChanged = true;
                }
                ZipEntry copy = new ZipEntry(entry.getName());
                if (entry.getComment() != null) {
                    copy.setComment(entry.getComment());
                }
                zip.putNextEntry(copy);
                if (!entry.isDirectory()) {
                    zip.write(content);
                }
                zip.closeEntry();
                input.closeEntry();
            }
        }
        if (convertTemplate && !contentTypeChanged) {
            throw new IOException("Template package is missing [Content_Types].xml");
        }
        return output.toByteArray();
    }

    private static String statusLabel(
            DecisionRationaleReport report,
            DecisionReportLabels labels) {
        return switch (report.status()) {
            case FINAL -> labels.finalStatus();
            case FINAL_WITH_WARNINGS -> labels.finalWarnings();
            case DRAFT_INCOMPLETE -> labels.draft();
            case NO_RESULT -> labels.noResult();
        };
    }

    private static String formatInstant(
            Instant instant,
            String zoneId,
            boolean german) {
        if (instant == null) {
            return "unknown";
        }
        ZoneId zone;
        try {
            zone = ZoneId.of(value(zoneId));
        } catch (RuntimeException exception) {
            zone = ZoneOffset.UTC;
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(
                german ? "dd.MM.yyyy HH:mm z" : "yyyy-MM-dd HH:mm z",
                german ? Locale.GERMAN : Locale.ENGLISH);
        return formatter.withZone(zone).format(instant);
    }

    private static String value(String value) {
        return value == null || value.isBlank() ? "unknown" : value.strip();
    }

    private static String abbreviate(String value) {
        String normalized = value(value);
        return normalized.length() <= 12 ? normalized : normalized.substring(0, 12);
    }

    private static IllegalStateException unavailable(
            String detail,
            Exception cause) {
        return new IllegalStateException(
                "Decision report template '"
                        + DecisionRationaleTemplateContract.TEMPLATE_ID
                        + "' is unavailable: " + detail,
                cause);
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
                ? exception.getClass().getSimpleName()
                : message;
    }
}
