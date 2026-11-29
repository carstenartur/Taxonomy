package com.taxonomy.mail;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import com.taxonomy.analysis.service.AnalysisRuntimeSettings;
import com.taxonomy.composition.analysis.SelectedArchitectureAdmissionModel;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase;
import com.taxonomy.architecture.decision.DecisionRationaleReportService;
import com.taxonomy.architecture.decision.DecisionRationaleScoreSemanticsAdapter;
import com.taxonomy.architecture.service.ArchitectureReportService;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.AnalysisClarification;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.export.AnalysisDiagramSource;
import com.taxonomy.export.ArchitecturePdfRenderer;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.service.ExportFacade;
import com.taxonomy.export.spi.ExportContext;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.document.SiblingAssessmentReviewSummary;
import com.taxonomy.shared.features.ConditionalOnFeature;
import com.taxonomy.workspace.model.SystemRepository;
import com.taxonomy.workspace.service.RepositoryMembershipService;
import com.taxonomy.workspace.service.SystemRepositoryService;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.server.ResponseStatusException;

/** Adapts a validated email command to the same analysis and renderers as the application. */
@Service
@ConditionalOnProperty(name = "taxonomy.mail.enabled", havingValue = "true")
@ConditionalOnFeature({"analysis", "architecture", "reporting"})
final class MailAnalysisProcessor {
    private static final Logger log = LoggerFactory.getLogger(MailAnalysisProcessor.class);
    private static final String READINESS_ACTOR = "mail-readiness";

    static final class Rejected extends RuntimeException {
        Rejected(String message) { super(message); }
    }

    static final class SourceUnavailable extends RuntimeException { }

    private final MailAnalysisCommandClassifier classifier;
    private final TaxonomyService taxonomies;
    private final SystemRepositoryService repositories;
    private final RepositoryMembershipService membership;
    private final SelectedArchitectureAdmissionModel admission;
    private final AnalysisRuntimeSettings settings;
    private final AnalyzeRequirementUseCase analysis;
    private final ExportFacade diagrams;
    private final MailAnalysisRenderers renderers;
    private final LayeredDiagramLayoutService layout;
    private final ArchitecturePdfRenderer pdf;
    private final ArchitectureReportService architectureReport;
    private final DecisionRationaleReportService reports;
    private final DecisionRationaleScoreSemanticsAdapter scoreSemantics = new DecisionRationaleScoreSemanticsAdapter();
    private final Locale locale;
    private final AnalysisLanguage language;
    private final int maxResultBytes;

    MailAnalysisProcessor(MailAnalysisCommandClassifier classifier, TaxonomyService taxonomies,
            SystemRepositoryService repositories, RepositoryMembershipService membership,
            SelectedArchitectureAdmissionModel admission, AnalysisRuntimeSettings settings,
            AnalyzeRequirementUseCase analysis, ExportFacade diagrams, MailAnalysisRenderers renderers,
            LayeredDiagramLayoutService layout, ArchitecturePdfRenderer pdf,
            ArchitectureReportService architectureReport, DecisionRationaleReportService reports,
            @Value("${taxonomy.mail.queue.language:de}") String language,
            @Value("${taxonomy.mail.queue.max-result-bytes:15000000}") int maxResultBytes) {
        this.classifier = classifier;
        this.taxonomies = taxonomies;
        this.repositories = repositories;
        this.membership = membership;
        this.admission = admission;
        this.settings = settings;
        this.analysis = analysis;
        this.diagrams = diagrams;
        this.renderers = renderers;
        this.layout = layout;
        this.pdf = pdf;
        this.architectureReport = architectureReport;
        this.reports = reports;
        this.language = AnalysisLanguage.fromValue(language);
        this.locale = Locale.forLanguageTag(language);
        if (maxResultBytes < 1 || maxResultBytes > 50_000_000) throw new IllegalArgumentException("Invalid email export size limit");
        this.maxResultBytes = maxResultBytes;
    }

    boolean sourceReady() {
        if (!taxonomies.isLiveCatalogueReady()) return false;
        try {
            return admission.hasPrimarySource(primaryRepository(READINESS_ACTOR), READINESS_ACTOR);
        } catch (IOException | RuntimeException unavailable) {
            log.debug("Primary mail analysis source is unavailable ({})", unavailable.getClass().getSimpleName());
            return false;
        }
    }

    MailAnalysisCommand classify(String subject, String requirementText) {
        int maxText = Math.max(100, Math.min(100_000, settings.getInt("limits.max-business-text", 5_000)));
        if (requirementText == null || requirementText.isBlank() || requirementText.length() > maxText) {
            throw new Rejected("Der Anforderungstext ist leer oder überschreitet die Grenze von " + maxText + " Zeichen.");
        }
        try {
            return classifier.classify(subject);
        } catch (DataAccessException | CannotCreateTransactionException unavailable) {
            throw new SourceUnavailable();
        } catch (IllegalArgumentException invalid) {
            throw new Rejected("Der Betreff beschreibt keinen eindeutigen Auftrag mit verfügbaren Exportformaten."
                    + " Beispiel: Entscheidungsbaum BP und CR als Word.");
        }
    }

    MailAnalysisQueue.Outcome process(String privateJobId, MailAnalysisCommand command, String requirementText,
                                      BooleanSupplier sourceReady) {
        Objects.requireNonNull(privateJobId, "Private email analysis identity");
        // The queue generates this private key separately from its public status token.
        String actor = "mail-" + StableIdentityHash.sha256("mail-analysis-owner:v1:" + privateJobId);
        String operationId = "mail-" + StableIdentityHash.sha256("mail-analysis-operation:v1:" + privateJobId);
        var primary = primaryRepository(actor);
        var context = new WorkspaceContext(actor, null, primary.getDefaultBranch(), primary.getRepositoryId());

        boolean architecture = command.mode() == MailAnalysisCommand.Mode.ARCHITECTURE;
        Set<String> roots = Set.copyOf(command.taxonomyCodes());
        AnalysisScope scope = new AnalysisScope(roots, architecture ? AnalysisMode.FULL : AnalysisMode.TAXONOMIES_ONLY);
        AnalysisResult result;
        try {
            result = analysis.analyzeUnpublished(operationId, context, requirementText,
                    () -> captureRequest(primary, context, scope, architecture, requirementText, sourceReady)).analysisResult();
        } catch (DataAccessException | CannotCreateTransactionException unavailable) {
            throw new SourceUnavailable();
        }
        var questions = AnalysisClarification.from(result).stream().map(AnalysisClarification::wording).distinct().toList();
        var coverage = recordedCoverage(result);
        var assessmentProblem = coverage == null ? null : coverage.assessmentProblem(result.getRecovery(), AnalysisLanguage.GERMAN);
        var view = result.getArchitectureView();
        boolean missingArchitecture = architecture && (view == null || view.getIncludedElements() == null
                || view.getIncludedElements().isEmpty());
        var unavailable = missingArchitecture ? command.exports().stream()
                .filter(format -> format.architectureRoute() != MailAnalysisCommand.ArchitectureRoute.REPORT).toList()
                : List.<MailAnalysisCommand.Format>of();
        var selected = command.exports().stream().filter(format -> !unavailable.contains(format)).toList();
        var search = result.getRelationSearchReport();
        if (search == null && view != null) search = view.getRelationSearchReport();
        boolean openRelations = architecture && search != null && !search.isSearchExhausted();
        boolean hasScores = !result.getScores().isEmpty();
        var copilot = result.getCopilot();
        boolean reportEvidence = hasScores || !result.getNodeAssessments().isEmpty()
                || copilot != null && ("COMPLETED".equals(copilot.state()) || "PARTIAL".equals(copilot.state()));
        boolean hasOutput = missingArchitecture ? reportEvidence && !selected.isEmpty()
                : hasScores && !"ERROR".equals(result.getStatus());
        String drawingNotice = unavailable.isEmpty() ? "" : " Ohne Architekturdiagramm nicht lieferbar: "
                + unavailable.stream().map(MailAnalysisCommand.Format::displayName).collect(Collectors.joining(", ")) + ".";
        StringBuilder summary = new StringBuilder();
        if (!hasOutput) {
            summary.append(missingArchitecture ? "Die Analyse hat keine exportierbare Architektur geliefert."
                    : "Die Analyse hat keine exportierbaren Bewertungen geliefert.").append(drawingNotice);
            if (missingArchitecture && !reportEvidence)
                summary.append(" Es liegen keine auswertbaren Bewertungen oder Berichtsbefunde vor.");
            appendAssessmentSummary(summary, coverage, result);
            if (assessmentProblem != null) summary.append(" ").append(assessmentProblem);
            if (openRelations) summary.append(" Die Suche nach Beziehungen ist unvollständig.");
            if (questions.isEmpty()) {
                if (coverage != null && coverage.hasOpenEvaluations()) appendAssessmentRetry(summary);
                throw new Rejected(summary.toString());
            }
            summary.insert(0, "Die Analyse liefert einen Teilstand. ").append(" Diese Nachricht enthält keine Exportdateien.");
            return new MailAnalysisQueue.Outcome(withQuestions(summary, questions), List.of(), true, true);
        }
        boolean partial = missingArchitecture || !"SUCCESS".equals(result.getStatus()) || !questions.isEmpty() || openRelations
                || coverage != null && coverage.hasOpenEvaluations();
        if (partial && "SUCCESS".equals(result.getStatus())) {
            result.setStatus("PARTIAL");
            if (result.getArchitectureView() != null) result.getArchitectureView().setAnalysisStatus("PARTIAL");
        }
        var notes = missingArchitecture ? missingArchitectureNotes(result, questions, openRelations) : List.<String>of();
        var attachments = architecture ? architectureFiles(selected, result, requirementText, notes)
                : decisionFiles(command, result, requirementText, context);
        summary.append(partial ? "Die Analyse liefert einen Teilstand." : "Die Analyse ist abgeschlossen.");
        if (missingArchitecture) {
            summary.append(" Die angeforderten Berichte sind angehängt. Für diesen Analysestand ist kein Architekturdiagramm gespeichert.")
                    .append(drawingNotice);
        } else summary.append(" Die angeforderten Exporte sind angehängt.");
        if (architecture) {
            int elements = missingArchitecture ? 0 : view.getIncludedElements().size();
            int relationships = missingArchitecture || view.getIncludedRelationships() == null
                    ? 0 : view.getIncludedRelationships().size();
            summary.append("\nArchitekturstand mit ").append(elements).append(elements == 1 ? " Element" : " Elementen")
                    .append(" und ").append(relationships).append(relationships == 1 ? " Beziehung." : " Beziehungen.");
        }
        appendAssessmentSummary(summary, coverage, result);
        if (assessmentProblem != null) summary.append("\n").append(assessmentProblem);
        if (openRelations) summary.append("\nDie Suche nach Beziehungen ist unvollständig.");
        if (partial && questions.isEmpty()) {
            if (openRelations) summary.append(" Prüfen Sie die Beziehungen vor der fachlichen Freigabe.");
            if (coverage != null && coverage.hasOpenEvaluations()) {
                appendAssessmentRetry(summary);
            } else if (missingArchitecture) {
                summary.append("\nPrüfen Sie die Zuordnungen im beigefügten Bericht, bevor Sie sie als Architektur übernehmen.");
            }
        }
        return new MailAnalysisQueue.Outcome(withQuestions(summary, questions), List.copyOf(attachments), true, partial);
    }

    private List<String> missingArchitectureNotes(AnalysisResult result, List<String> questions, boolean openRelations) {
        boolean de = language == AnalysisLanguage.GERMAN;
        var notes = new ArrayList<String>();
        notes.add(de ? "Teilstand: Für diesen Analysestand ist kein Architekturdiagramm gespeichert."
                : "Partial result: no architecture diagram was recorded for this analysis.");
        var coverage = recordedCoverage(result);
        String detail = coverage == null ? null : coverage.assessmentProblem(result.getRecovery(), language);
        if (detail != null) notes.add(detail);
        if (coverage != null) notes.add(coverageSummary(coverage, de));
        if (openRelations) notes.add(de ? "Die Suche nach Beziehungen ist unvollständig." : "The relationship search is incomplete.");
        questions.forEach(q -> notes.add((de ? "Offene Frage: " : "Open question: ") + q));
        return notes;
    }

    private static void appendAssessmentRetry(StringBuilder summary) {
        summary.append("\nLassen Sie die offenen Bewertungen prüfen. Für einen neuen Durchlauf senden Sie"
                + " den vollständigen Anforderungstext erneut. Im Betreff können Sie die zu prüfenden Teiltaxonomien eingrenzen.");
    }

    private static void appendAssessmentSummary(StringBuilder summary, AnalysisCoverage coverage, AnalysisResult result) {
        if (coverage != null) summary.append("\n").append(coverageSummary(coverage, true));
        else if (!result.getScores().isEmpty()) summary.append("\n").append(
                new DecisionReportLabels("de").recordedScoresWithoutCatalogueScope(result.getScores().size()));
        SiblingAssessmentReviewSummary.lines(result.activeSiblingAssessmentReviews(), true)
                .forEach(line -> summary.append("\n").append(line));
    }

    private static AnalysisCoverage recordedCoverage(AnalysisResult result) {
        if (result.getAnalysisCoverage() != null) return result.getAnalysisCoverage();
        var view = result.getArchitectureView();
        return view == null ? null : view.getAnalysisCoverage();
    }

    private static String coverageSummary(AnalysisCoverage coverage, boolean german) {
        String pattern = german
                ? "Katalogumfang · %d von %d bewertet · %d ohne eigene Bewertung · davon %d offen oder blockiert."
                : "Catalogue scope · %d of %d assessed · %d without an individual assessment · of those, %d open or blocked.";
        return pattern.formatted(coverage.assessedNodes(), coverage.nodes().size(), coverage.unknownNodes(),
                coverage.failedOrBlockedNodes());
    }

    private static String withQuestions(StringBuilder summary, List<String> questions) {
        if (!questions.isEmpty()) {
            int shown = Math.min(8, questions.size());
            summary.append("\n\nFachliche Rückfragen (").append(shown).append(" von ").append(questions.size()).append("):");
            for (int i = 0; i < shown; i++) summary.append("\n").append(i + 1).append(". ").append(questions.get(i));
            summary.append("\n\nFür eine erneute Analyse senden Sie eine neue E-Mail mit dem ursprünglichen Auftrag im Betreff "
                    + "und dem vollständigen, um Ihre Antworten ergänzten Anforderungstext. Sie erhalten einen neuen Statuslink.");
        }
        return summary.toString();
    }

    private SystemRepository primaryRepository(String actor) {
        try {
            var primary = repositories.getPrimaryRepository();
            if (!membership.canRead(primary, actor)) throw new Rejected("Die gemeinsame Taxonomie ist derzeit nicht verfügbar.");
            return primary;
        } catch (IllegalStateException | DataAccessException | CannotCreateTransactionException unavailable) {
            throw new SourceUnavailable();
        }
    }

    private AnalyzeRequirementCommand captureRequest(SystemRepository primary, WorkspaceContext context, AnalysisScope scope,
            boolean architecture, String requirementText, BooleanSupplier sourceReady) {
        if (!sourceReady.getAsBoolean()) throw new SourceUnavailable();
        try {
            scope.validateRoots(taxonomies.getRootCodes());
        } catch (IllegalArgumentException changed) {
            throw new Rejected("Eine ausgewählte Teiltaxonomie ist derzeit nicht verfügbar.");
        }
        AnalysisModelBinding source;
        try {
            source = admission.capturePrimary(primary, context.username(), scope);
        } catch (ResponseStatusException failure) {
            if (HttpStatus.SERVICE_UNAVAILABLE.equals(failure.getStatusCode())) throw new SourceUnavailable();
            throw failure;
        }
        int maxNodes = Math.max(1, Math.min(1_000, settings.getInt("limits.max-architecture-nodes", 50)));
        return new AnalyzeRequirementCommand(requirementText, architecture, maxNodes, null, context.username(), context, null, scope)
                .withAnalysisLanguage(language).withModelBinding(source);
    }

    private List<MailAnalysisAttachment> architectureFiles(List<MailAnalysisCommand.Format> selected, AnalysisResult result,
            String requirementText, List<String> notes) {
        RequirementArchitectureView view = result.getArchitectureView();
        boolean exportDrawing = selected.stream()
                .anyMatch(format -> format.architectureRoute() != MailAnalysisCommand.ArchitectureRoute.REPORT);
        var diagram = exportDrawing ? diagrams.buildCurrentDiagram(view, language.value()) : null;
        var reasons = ExportFacade.elementReasons(view);
        var source = AnalysisDiagramSource.from(result);
        var options = new java.util.HashMap<String, Object>();
        options.put("elementReasons", reasons);
        options.put("locale", language.value());
        options.put("analysisSource", source);
        options.put("originalRequirementText", requirementText);

        var files = new ArrayList<MailAnalysisAttachment>();
        ReportRenderContext report = null;
        long total = 0;
        for (var format : selected) {
            MailAnalysisAttachment file;
            switch (format.architectureRoute()) {
                case ARCHITECTURE_PDF -> {
                    byte[] bytes = pdf.renderAnalysis(layout.layout(diagram), source, reasons, locale, requirementText);
                    file = new MailAnalysisAttachment("requirement-architecture.pdf", "application/pdf", bytes);
                }
                case REPORT -> {
                    if (report == null) report = prepareArchitectureReport(result, requirementText, notes);
                    var renderer = renderers.report(MailAnalysisCommand.Mode.ARCHITECTURE, format)
                            .orElseThrow(() -> new Rejected("Ein angefordertes Berichtsformat ist derzeit nicht verfügbar."));
                    var descriptor = renderer.descriptor();
                    file = new MailAnalysisAttachment("architecture-report." + descriptor.fileExtension(),
                            descriptor.contentType(), renderer.render(report).bytes());
                }
                case DIAGRAM -> {
                    var renderer = renderers.diagram(format)
                            .orElseThrow(() -> new Rejected("Ein angefordertes Diagrammformat ist derzeit nicht verfügbar."));
                    var descriptor = renderer.descriptor();
                    var output = renderer.export(new ExportContext(diagram, options));
                    file = new MailAnalysisAttachment("requirement-architecture." + descriptor.fileExtension(),
                            descriptor.contentType(), output.bytes());
                }
                default -> throw new IllegalStateException("Unknown architecture export route");
            }
            total = include(files, file, total);
        }
        return files;
    }

    private ReportRenderContext prepareArchitectureReport(AnalysisResult result, String requirementText, List<String> notes) {
        var report = architectureReport.generateRetainedReport(result, requirementText);
        Map<String, String> reasons = result.getReasons() == null ? Map.of() : result.getReasons();
        report.setNodeReasons(reasons);
        report.setAnalysisNotes(notes);
        report.setLanguageTag(language.value());
        return new ReportRenderContext(report, Map.of("language", language.value(), "nodeReasons", reasons, "retainedAnalysis", true));
    }

    private List<MailAnalysisAttachment> decisionFiles(MailAnalysisCommand command, AnalysisResult result,
            String requirementText, WorkspaceContext context) {
        var scope = new AnalysisScope(Set.copyOf(command.taxonomyCodes()), AnalysisMode.TAXONOMIES_ONLY);
        var details = result.getScoreDetails();
        var reasons = scoreSemantics.enrichReasons(result.getReasons(), details, locale);
        var input = new DecisionRationaleReportService.DecisionAnalysisInput(requirementText, result.getEffectiveScores(),
                reasons, result.getProvider(), result.getStatus(), result.getDiscrepancies(), result.getProductCoverageGaps(),
                scope.selectedTree(result.getTree()), null, details, result.getAnalysisDurationMillis())
                .withRecordedReasons(result.getReasons()).withScope(scope, recordedCoverage(result))
                .withAnalysisReasonLength(result.getAnalysisReasonLength())
                .withNodeAssessments(result.getNodeAssessments());
        var options = new DecisionReportOptions(DecisionReportOptions.Profile.COMPACT, scope.taxonomyRoots(),
                null, null, null, false);

        // Attribute exported reports to the mail adapter.
        var reportContext = new WorkspaceContext("mail", context.workspaceId(), context.currentBranch(), context.repositoryId());
        var report = scoreSemantics.adapt(reports.generate(input, reportContext, result.getViewContext(), locale, options), details, locale)
                .withSiblingAssessmentReviews(result.activeSiblingAssessmentReviews());
        if (result.getModelBinding() != null) report = report.withScope(report.scope().withModelBinding(result.getModelBinding()));
        var files = new ArrayList<MailAnalysisAttachment>();
        long total = 0;
        for (var format : command.exports()) {
            var renderer = renderers.report(command.mode(), format)
                    .orElseThrow(() -> new Rejected("Ein angefordertes Entscheidungsbaumformat ist derzeit nicht verfügbar."));
            var descriptor = renderer.descriptor();
            byte[] bytes = renderer.render(ReportRenderContext.ofPayload(report)).bytes();
            total = include(files, new MailAnalysisAttachment("decision-tree." + descriptor.fileExtension(),
                    descriptor.contentType(), bytes), total);
        }
        return files;
    }

    private long include(List<MailAnalysisAttachment> files, MailAnalysisAttachment file, long previous) {
        long total = previous + file.content().length;
        if (file.content().length == 0) throw new Rejected("Ein angeforderter Export ist leer.");
        if (total > maxResultBytes) throw new Rejected("Die angeforderten Exporte sind zu groß für den E-Mail-Versand.");
        files.add(file);
        return total;
    }
}
