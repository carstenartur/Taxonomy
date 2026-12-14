package com.taxonomy.portfolio.workbench;

import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramScene;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.RelationSearchModel.SourceAssessment;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.export.AnalysisDiagramSource;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.NodeContribution;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.NodeEvidence;
import com.taxonomy.dto.CatalogueSourceUuids;
import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.export.DiagramProjectionService;
import com.taxonomy.export.LayeredDiagramLayoutService;
import com.taxonomy.export.SvgDiagramRenderer;
import com.taxonomy.portfolio.dto.PortfolioDtos.ElementMappingView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RelationMappingView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementVersionView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDetail;
import com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService;
import com.taxonomy.portfolio.service.FragmentProposalScope;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.ProjectProviderBinding;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.ElementMetadata;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.RelationMetadata;
import com.taxonomy.portfolio.service.SnapshotExportLabel;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.dto.DocumentLanguage;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Replays an immutable portfolio analysis snapshot for browser, SVG and PDF adapters. */
@Service
public class ArchitectureWorkbenchService {

    private final PortfolioAnalysisPersistenceService persistenceService;
    private final ProjectPortfolioService projectService;
    private final DiagramProjectionService diagramProjectionService;
    private final LayeredDiagramLayoutService layoutService;
    private final SvgDiagramRenderer svgRenderer;
    private final ArchitecturePdfRenderer pdfRenderer;
    private ProjectProviderBinding providerBinding = ProjectProviderBinding.NONE;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setProviderBinding(ProjectProviderBinding binding) {
        providerBinding = binding;
    }

    public ArchitectureWorkbenchService(
            PortfolioAnalysisPersistenceService persistenceService,
            ProjectPortfolioService projectService,
            DiagramProjectionService diagramProjectionService,
            LayeredDiagramLayoutService layoutService,
            SvgDiagramRenderer svgRenderer,
            ArchitecturePdfRenderer pdfRenderer) {
        this.persistenceService = persistenceService;
        this.projectService = projectService;
        this.diagramProjectionService = diagramProjectionService;
        this.layoutService = layoutService;
        this.svgRenderer = svgRenderer;
        this.pdfRenderer = pdfRenderer;
    }

    @Transactional(readOnly = true)
    public Projection load(Long projectId,
                           String snapshotId,
                           String username,
                           WorkspaceContext context) {
        return loadSource(projectId, snapshotId, username, context, false);
    }

    /** Optional report evidence; access and malformed-source failures remain errors. */
    @Transactional(readOnly = true)
    public java.util.Optional<Projection> loadIfPresent(Long projectId, String snapshotId,
                           String username, WorkspaceContext context) {
        return java.util.Optional.ofNullable(loadSource(projectId, snapshotId, username, context, true));
    }

    private Projection loadSource(Long projectId, String snapshotId, String username,
                           WorkspaceContext context, boolean optional) {
        if (snapshotId == null || snapshotId.isBlank()) {
            throw PortfolioException.validation("snapshotId is required");
        }

        SnapshotDetail snapshot = persistenceService.getSnapshot(
                projectId, snapshotId.strip(), username, context);
        AnalysisResult analysis = snapshot.analysis();
        RequirementArchitectureView architectureView =
                analysis != null ? analysis.getArchitectureView() : null;
        var design = analysis == null ? null : analysis.getFunctionalDesign();
        boolean designOnly = false;
        if (architectureView == null
                || architectureView.getIncludedElements() == null
                || architectureView.getIncludedElements().isEmpty()) {
            boolean noRelationships = architectureView == null || architectureView.getIncludedRelationships() == null
                    || architectureView.getIncludedRelationships().isEmpty();
            boolean empty = architectureView == null || architectureView.getTotalElements() == 0
                    && architectureView.getTotalRelationships() == 0;
            if (empty && noRelationships && design != null) {
                designOnly = true;
                architectureView = new RequirementArchitectureView();
            } else {
                if (analysis != null && noRelationships) {
                    if (optional) return null;
                    if (empty) throw new MissingSnapshotArchitecture(snapshot.summary(), context);
                }
                throw PortfolioException.conflict(
                        "Snapshot " + snapshotId + " contains no persisted architecture view. "
                                + "Re-run the requirement analysis with Architecture View enabled.");
            }
        }

        ProjectView project = projectService.getProject(projectId, username, context);
        Long requirementId = snapshot.summary().requirementId();
        RequirementView requirement = projectService.getRequirement(
                projectId, requirementId, username, context);
        RequirementVersionView version = projectService
                .listRequirementVersions(projectId, requirementId, username, context)
                .stream()
                .filter(candidate -> candidate.id().equals(snapshot.summary().requirementVersionId()))
                .findFirst()
                .orElseThrow(() -> PortfolioException.notFound(
                        "Requirement version for snapshot was not found: "
                                + snapshot.summary().requirementVersionId()));

        FragmentProposalScope.validate(analysis, version::text);
        if (design != null && !design.matches(version.text())) {
            design = null;
            if (designOnly) {
                if (optional) return null;
                throw new MissingSnapshotArchitecture(snapshot.summary(), context);
            }
        }
        String fallbackTitle = project.projectKey() + " / " + requirement.requirementKey()
                + " — " + requirement.title();
        String persistedTitle = architectureView.getViewTitle();
        String policyTitleKey = persistedTitle != null && persistedTitle.strip().startsWith("archview.policy.title.")
                ? persistedTitle.strip() : null;
        // Policy keys are UI metadata, not human-readable document titles.
        // Standalone SVG/PDF/exchange files have no browser translation service.
        String title = persistedTitle == null || persistedTitle.isBlank()
                || policyTitleKey != null
                ? fallbackTitle
                : persistedTitle.strip();
        // Older snapshots retain outcome/coverage only on the enclosing analysis result.
        if (architectureView.getAnalysisStatus() == null || "PARTIAL".equals(analysis.getStatus())) {
            architectureView.setAnalysisStatus(analysis.getStatus());
        }
        if (architectureView.getAnalysisCoverage() == null) {
            architectureView.setAnalysisCoverage(analysis.getAnalysisCoverage());
        }
        boolean recordedReplay = providerBinding.isRecordedReplay(snapshot.summary().provider());
        var retainedTree = analysis.getTree();
        var retained = retainedTree == null || retainedTree.isEmpty() ? null : CatalogueSourceUuids.retainedRows(retainedTree);
        DiagramModel diagram = diagramProjectionService.projectRetained(architectureView,
                SnapshotExportLabel.forReplay(recordedReplay).title(title), false, retained,
                CatalogueElementOrigin.revision(analysis.getModelBinding()), analysis.hasCandidateReview());
        if (!designOnly && (diagram.nodes() == null || diagram.nodes().isEmpty())) {
            throw PortfolioException.conflict(
                    "The persisted architecture view contains no exportable architecture elements");
        }
        DiagramScene scene = layoutService.layout(diagram);

        Map<String, ElementMetadata> elements = new LinkedHashMap<>();
        for (ElementMappingView mapping : safe(snapshot.elementMappings())) {
            elements.put(mapping.nodeCode(), new ElementMetadata(
                    mapping.nodeCode(), mapping.nodeTitle(), mapping.taxonomyRoot(),
                    mapping.directScore(), mapping.relevance(), mapping.confidence(),
                    mapping.mappingOrigin() != null ? mapping.mappingOrigin().name() : null,
                    mapping.hierarchyPath(), mapping.presenceReason(), mapping.selectedForImpact(),
                    mapping.reviewStatus(), mapping.actionStatus(), mapping.actionEvidence(),
                    mapping.decisionBy(), mapping.decisionAt(), mapping.decisionComment()));
        }

        Map<String, RelationMetadata> relations = new LinkedHashMap<>();
        for (RelationMappingView mapping : safe(snapshot.relationMappings())) {
            RelationMetadata metadata = new RelationMetadata(
                    mapping.sourceCode(), mapping.targetCode(), mapping.relationType(),
                    mapping.relationOrigin(), mapping.relationCategory(), mapping.relevance(),
                    mapping.confidence(), mapping.presenceReason(), mapping.reviewStatus(),
                    mapping.decisionBy(), mapping.decisionAt(), mapping.decisionComment());
            relations.put(metadata.signature(), metadata);
        }

        // Keep the frozen scoring rationale alongside inclusion evidence without changing either source.
        var assessmentSource = AnalysisDiagramSource.from(analysis, retained);
        var report = assessmentSource.relationSearch();
        Map<String, SourceAssessment> sources = new LinkedHashMap<>();
        if (report != null && version.text() != null && StableIdentityHash.sha256(version.text()).equals(report.originalSha256())) {
            for (var assessment : report.sources()) sources.put(assessment.node().id(), assessment);
        }
        Map<String, NodeEvidence> nodeEvidence = new LinkedHashMap<>();
        Map<String, String> nodeReasons = new LinkedHashMap<>();
        for (var element : architectureView.getIncludedElements()) {
            var reasons = new LinkedHashSet<String>();
            // A matching catalogue code does not turn a fragment role into an LLM assessment.
            if (element.getOrigin() != NodeOrigin.FRAGMENT_PROPOSAL && analysis.getReasons() != null) {
                reasons.add(analysis.getReasons().get(element.getNodeCode()));
            }
            reasons.add(element.getPresenceReason());
            reasons.add(element.getIncludedBecause());
            var mapping = elements.get(element.getNodeCode());
            if (mapping != null) reasons.add(mapping.presenceReason());
            reasons.removeIf(value -> value == null || value.isBlank());
            if (element.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL && element.getIncludedBecause() != null
                    && element.getIncludedBecause().startsWith(element.getPresenceReason() + " · ")) {
                reasons.remove(element.getPresenceReason());
            }
            if (!reasons.isEmpty()) nodeReasons.put(element.getNodeCode(), String.join("\n\n", reasons));
            if (element.getOrigin() != null) {
                nodeEvidence.put(element.getNodeCode(), nodeEvidence(element, sources.get(element.getNodeCode()), version.text(), reasons));
            }
        }

        Set<String> warnings = new LinkedHashSet<>();
        if (analysis.getWarnings() != null) warnings.addAll(analysis.getWarnings());
        if (architectureView.getNotes() != null) warnings.addAll(architectureView.getNotes());
        warnings.removeIf(value -> value == null || value.isBlank());
        if (warnings.stream().anyMatch(value -> value.startsWith("RELATION_SEARCH_PARTIAL:")
                && value.contains(" evaluation attempts;"))) {
            warnings.remove("RELATION_SEARCH_PARTIAL: see the analysis report for unassessed work, questions and budget limits.");
        }

        return new Projection(
                projectId, project.projectKey(), project.title(), requirementId,
                requirement.requirementKey(), requirement.title(), version.text(),
                snapshot.summary().id(), snapshot.summary().status(), snapshot.summary().createdAt(),
                snapshot.summary().provider(), snapshot.summary().modelName(),
                snapshot.summary().workspaceId(), snapshot.summary().branchName(),
                snapshot.summary().commitSha(), diagram, scene, elements, relations,
                new ArrayList<>(warnings), new ArchitectureWorkbenchDtos.SnapshotProvenance(
                        snapshot.summary().requirementVersionId(), snapshot.summary().taxonomyFingerprint(),
                        context.repositoryId(), version.createdBy(), version.createdAt(), recordedReplay,
                        analysis.getAnalysisLanguage(), snapshot.summary().requirementVersionNumber(), snapshot.summary().createdBy()),
                policyTitleKey, persistedTitle, nodeReasons,
                assessmentSource, nodeEvidence, design);
    }

    private static NodeEvidence nodeEvidence(RequirementElementView element, SourceAssessment assessment,
                                              String original, Set<String> reasons) {
        var origin = element.getOrigin();
        if (origin == NodeOrigin.FRAGMENT_PROPOSAL || !NodeOrigin.isRequirementEvidence(origin)
                || assessment == null || assessment.contributions().isEmpty()) {
            return new NodeEvidence(origin, String.join("\n\n", reasons), List.of());
        }
        var contributions = assessment.contributions().stream()
                .filter(c -> c.source().equals(assessment.node()) && original.contains(c.quote()))
                .toList();
        if (contributions.isEmpty()) return new NodeEvidence(origin, String.join("\n\n", reasons), List.of());
        var projected = origin == NodeOrigin.REQUIREMENT_EVIDENCE
                ? contributions.stream().filter(c -> c.condition().isBlank()).toList() : contributions;
        String generated = RequirementElementView.projectedContributionSummary(projected, origin != NodeOrigin.RELATION_EVIDENCE);
        // Keep authored rationales verbatim. The exact generated summary is represented by typed fields below.
        var rationale = new LinkedHashSet<>(reasons);
        rationale.remove(generated);
        if (assessment.rationale() != null && !assessment.rationale().isBlank()) rationale.add(assessment.rationale());
        var details = contributions.stream().map(c -> new NodeContribution(c.text(), c.quote(), c.condition(),
                c.handoff() == null ? null : c.handoff().actorQuote())).toList();
        return new NodeEvidence(origin, String.join("\n\n", rationale), details);
    }

    @Transactional(readOnly = true)
    public String renderSvg(Long projectId,
                            String snapshotId,
                            String username,
                            WorkspaceContext context) {
        return renderSvg(load(projectId, snapshotId, username, context), null);
    }

    String renderSvg(Projection projection, Locale override) {
        var locale = diagramLocale(projection, override);
        var context = com.taxonomy.export.DiagramExportContext.snapshot(ArchitecturePdfRenderer.metadata(projection), locale);
        return svgRenderer.render(projection.displayScene(locale), context, projection.nodeReasons(), projection.relationReasons(), locale);
    }

    @Transactional(readOnly = true)
    public byte[] renderPdf(Long projectId,
                            String snapshotId,
                            String username,
                            WorkspaceContext context) {
        return renderPdf(load(projectId, snapshotId, username, context), null, username);
    }

    byte[] renderPdf(Projection projection, Locale override) {
        return renderPdf(projection, override, null);
    }

    byte[] renderPdf(Projection projection, Locale override, String exportedBy) {
        return pdfRenderer.render(projection, diagramLocale(projection, override), exportedBy);
    }

    byte[] renderPdf(Projection projection, Locale override, String exportedBy, com.taxonomy.export.FunctionalDesignSections.Profile profile) {
        return pdfRenderer.render(projection, diagramLocale(projection, override), exportedBy, profile);
    }

    static Locale diagramLocale(Projection projection, Locale override) {
        var source = projection.exportProvenance();
        return DocumentLanguage.resolve(override, source == null ? null : source.analysisLanguage(), LocaleContextHolder.getLocale());
    }

    private static <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }
}
