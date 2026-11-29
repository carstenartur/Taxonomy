package com.taxonomy.export.service;

import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.analysis.service.SavedAnalysisService;
import com.taxonomy.archimate.ArchiMateModel;
import com.taxonomy.architecture.service.RequirementArchitectureViewService;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.DocumentLanguage;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.SavedAnalysis;
import com.taxonomy.export.ArchiMateDiagramService;
import com.taxonomy.archimate.exchange.ArchiMateXmlExporter;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.StructurizrExportService;
import com.taxonomy.export.VisioDiagramService;
import com.taxonomy.export.VisioPackageBuilder;
import com.taxonomy.export.spi.ExportFormatExtension;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioExportMetadata;
import org.springframework.stereotype.Service;

import java.io.IOException;
import org.springframework.context.i18n.LocaleContextHolder;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Locale;
import java.util.ResourceBundle;

/** High-level application facade for analysis-driven exports and score exchange. */
@com.taxonomy.shared.features.ConditionalOnFeature({"analysis"})
@Service
public class ExportFacade {

    private final LlmService llmService;
    private final RequirementArchitectureViewService architectureViewService;
    private final DiagramProjectionService diagramProjectionService;
    private final VisioDiagramService visioDiagramService;
    private final VisioPackageBuilder visioPackageBuilder;
    private final ArchiMateDiagramService archiMateDiagramService;
    private final ArchiMateXmlExporter archiMateXmlExporter;
    private final StructurizrExportService structurizrExportService;
    private final SavedAnalysisService savedAnalysisService;

    private final VisioWorkingViewMetadata workingViewMetadata;

    public ExportFacade(LlmService llmService,
                        RequirementArchitectureViewService architectureViewService,
                        DiagramProjectionService diagramProjectionService,
                        VisioDiagramService visioDiagramService,
                        VisioPackageBuilder visioPackageBuilder,
                        ArchiMateDiagramService archiMateDiagramService,
                        ArchiMateXmlExporter archiMateXmlExporter,
                        StructurizrExportService structurizrExportService,
                        SavedAnalysisService savedAnalysisService) {
        this(llmService, architectureViewService, diagramProjectionService, visioDiagramService,
                visioPackageBuilder, archiMateDiagramService, archiMateXmlExporter,
                structurizrExportService, savedAnalysisService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ExportFacade(LlmService llmService,
                        RequirementArchitectureViewService architectureViewService,
                        DiagramProjectionService diagramProjectionService,
                        VisioDiagramService visioDiagramService,
                        VisioPackageBuilder visioPackageBuilder,
                        ArchiMateDiagramService archiMateDiagramService,
                        ArchiMateXmlExporter archiMateXmlExporter,
                        StructurizrExportService structurizrExportService,
                        SavedAnalysisService savedAnalysisService,
                        VisioWorkingViewMetadata workingViewMetadata) {
        this.llmService = llmService;
        this.architectureViewService = architectureViewService;
        this.diagramProjectionService = diagramProjectionService;
        this.visioDiagramService = visioDiagramService;
        this.visioPackageBuilder = visioPackageBuilder;
        this.archiMateDiagramService = archiMateDiagramService;
        this.archiMateXmlExporter = archiMateXmlExporter;
        this.structurizrExportService = structurizrExportService;
        this.savedAnalysisService = savedAnalysisService;
        this.workingViewMetadata = workingViewMetadata;
    }

    public byte[] exportAsVisio(String businessText) throws IOException {
        DiagramModel diagram = analyzeAndProject(businessText);
        VisioDocument visioDocument = visioDiagramService.convert(diagram,
                new VisioExportMetadata(VisioWorkingViewMetadata.document(businessText, workingViewMetadata),
                        Map.of(), Map.of(), VisioExportMetadata.unbound().losses())
                        .withLanguage(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        return visioPackageBuilder.build(visioDocument);
    }

    public byte[] exportAsArchiMate(String businessText) {
        DiagramModel diagram = analyzeAndProject(businessText);
        ArchiMateModel model = archiMateDiagramService.convert(diagram);
        return archiMateXmlExporter.export(model);
    }

    public String exportAsStructurizrDsl(String businessText) {
        return structurizrExportService.export(analyzeAndProject(businessText));
    }

    public SavedAnalysis buildExport(String requirement,
                                     Map<String, Double> scores,
                                     Map<String, String> reasons,
                                     String provider) {
        return savedAnalysisService.buildExport(requirement, scores, reasons, provider);
    }

    public SavedAnalysis importFromJson(String jsonBody) throws IOException {
        return savedAnalysisService.importFromJson(jsonBody);
    }

    public void validateCoverageEvidence(SavedAnalysis saved) {
        savedAnalysisService.validateCoverageEvidence(saved);
    }

    public List<String> findUnknownCodes(SavedAnalysis saved) {
        return savedAnalysisService.findUnknownCodes(saved);
    }

    public String getActiveProviderName() {
        return llmService.getActiveProviderName();
    }

    /**
     * Builds the format-neutral diagram consumed by an {@link ExportFormatExtension}.
     */
    public DiagramModel buildDiagram(String businessText) {
        return analyzeAndProject(businessText);
    }

    /**
     * Exports the supplied working-view snapshot without scoring, fetching current
     * taxonomy data, applying a second selection policy, or persisting changes.
     * This is client-provided working data, not a certified historical snapshot.
     */
    public DiagramModel buildCurrentDiagram(RequirementArchitectureView view) {
        return buildCurrentDiagram(view, null);
    }

    public DiagramModel buildCurrentDiagram(RequirementArchitectureView view, String contentLanguage) {
        if (view == null || view.getIncludedElements() == null
                || view.getIncludedElements().isEmpty()) {
            throw new IllegalArgumentException("An existing architecture view is required; no analysis was started.");
        }
        if (view.getIncludedElements().size() > 10_000
                || view.getIncludedRelationships() == null
                || view.getIncludedRelationships().size() > 30_000) {
            throw new IllegalArgumentException("Architecture exceeds export capacity or has no relationship list.");
        }
        var codes = new java.util.HashSet<String>();
        for (var element : view.getIncludedElements()) {
            if (element == null || element.getNodeCode() == null || element.getNodeCode().isBlank()
                    || !codes.add(element.getNodeCode()) || !Double.isFinite(element.getRelevance())
                    || element.getRelevance() < 0 || element.getRelevance() > 1) {
                throw new IllegalArgumentException("Architecture contains invalid or duplicate nodes.");
            }
        }
        for (var relation : view.getIncludedRelationships()) {
            if (relation == null || !codes.contains(relation.getSourceCode())
                    || !codes.contains(relation.getTargetCode()) || relation.getRelationType() == null
                    || relation.getRelationType().isBlank() || !Double.isFinite(relation.getPropagatedRelevance())
                    || relation.getPropagatedRelevance() < 0 || relation.getPropagatedRelevance() > 1) {
                throw new IllegalArgumentException("Architecture contains invalid relationships or missing endpoints.");
            }
        }
        String title = view.getViewTitle();
        Locale locale = DocumentLanguage.resolve(DocumentLanguage.optionalOverride(contentLanguage), null,
                LocaleContextHolder.getLocale());
        boolean german = "de".equals(locale.getLanguage());
        if (title == null || title.isBlank()) {
            title = german ? "Anforderungsarchitektur" : "Requirement architecture";
        } else if (title.startsWith("archview.policy.title.")) {
            var messages = ResourceBundle.getBundle("i18n.messages", german ? Locale.GERMAN : Locale.ROOT);
            if (messages.containsKey(title)) title = messages.getString(title);
        }
        return diagramProjectionService.projectRaw(view, title, german);
    }

    /** Captured node explanations are presentation evidence independently of neutral diagram identity. */
    public static Map<String, String> elementReasons(RequirementArchitectureView view) {
        if (view == null || view.getIncludedElements() == null) return Map.of();
        var reasons = new LinkedHashMap<String, String>();
        for (var element : view.getIncludedElements()) {
            var recorded = new LinkedHashSet<String>();
            recorded.add(element.getPresenceReason());
            recorded.add(element.getIncludedBecause());
            recorded.removeIf(value -> value == null || value.isBlank());
            if (element.getNodeCode() != null && !recorded.isEmpty()) {
                reasons.put(element.getNodeCode(), String.join("\n\n", recorded));
            }
        }
        return reasons;
    }

    private DiagramModel analyzeAndProject(String businessText) {
        AnalysisResult result = llmService.analyzeWithBudget(businessText);
        RequirementArchitectureView view = architectureViewService.build(
                result.getScores(), businessText, 20);
        view.setAnalysisCoverage(result.getAnalysisCoverage());
        view.setAnalysisStatus(result.getStatus());
        String title = businessText.length() > 60
                ? businessText.substring(0, 57) + "..."
                : businessText;
        return diagramProjectionService.project(view, title, "de".equals(LocaleContextHolder.getLocale().getLanguage()));
    }
}
