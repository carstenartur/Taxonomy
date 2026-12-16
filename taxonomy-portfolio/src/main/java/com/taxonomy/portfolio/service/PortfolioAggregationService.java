package com.taxonomy.portfolio.service;

import com.taxonomy.portfolio.dto.PortfolioDtos.AggregatedTaxonomyNode;
import com.taxonomy.portfolio.dto.PortfolioDtos.ConflictView;
import com.taxonomy.portfolio.dto.PortfolioDtos.MatrixView;
import com.taxonomy.portfolio.dto.PortfolioDtos.PortfolioMetrics;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectPortfolioView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectSolutionView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.model.PortfolioTypes.ActionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ConflictStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.model.PortfolioTypes.ProductSelectionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;
import com.taxonomy.portfolio.model.RequirementSolutionLink;
import com.taxonomy.portfolio.model.SolutionProductCandidate;
import com.taxonomy.portfolio.repository.CurrentPortfolioElementMappingRow;
import com.taxonomy.portfolio.repository.RequirementAnalysisSnapshotRepository;
import com.taxonomy.portfolio.repository.SelectedSnapshotVersion;
import com.taxonomy.portfolio.repository.RequirementElementMappingRepository;
import com.taxonomy.portfolio.repository.RequirementSolutionLinkRepository;
import com.taxonomy.portfolio.repository.SolutionProductCandidateRepository;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Builds deduplicated project views without losing requirement and snapshot provenance. */
@Service
public class PortfolioAggregationService {

    private final ProjectPortfolioService projectService;
    private final SolutionPortfolioService solutionService;
    private final ProjectConflictService conflictService;
    private final RequirementElementMappingRepository elementRepository;
    private final RequirementSolutionLinkRepository requirementSolutionRepository;
    private final SolutionProductCandidateRepository productCandidateRepository;
    private final RequirementAnalysisSnapshotRepository snapshotRepository;
    private final int staleAfterDays;

    public PortfolioAggregationService(ProjectPortfolioService projectService,
                                       SolutionPortfolioService solutionService,
                                       ProjectConflictService conflictService,
                                       RequirementElementMappingRepository elementRepository,
                                       RequirementSolutionLinkRepository requirementSolutionRepository,
                                       SolutionProductCandidateRepository productCandidateRepository,
                                       RequirementAnalysisSnapshotRepository snapshotRepository,
                                       @Value("${taxonomy.portfolio.snapshot-stale-after-days:30}")
                                       int staleAfterDays) {
        this.projectService = projectService;
        this.solutionService = solutionService;
        this.conflictService = conflictService;
        this.elementRepository = elementRepository;
        this.requirementSolutionRepository = requirementSolutionRepository;
        this.productCandidateRepository = productCandidateRepository;
        this.snapshotRepository = snapshotRepository;
        this.staleAfterDays = Math.max(1, staleAfterDays);
    }

    @Transactional(readOnly = true)
    public ProjectPortfolioView build(Long projectId,
                                      String username,
                                      WorkspaceContext context) {
        return build(projectId, null, username, context);
    }

    @Transactional(readOnly = true)
    public ProjectPortfolioView build(Long projectId,
                                      Long requirementId,
                                      String username,
                                      WorkspaceContext context) {
        ProjectView project = projectService.getProject(projectId, username, context);
        List<RequirementView> requirements = projectService.listRequirements(projectId, username, context);
        if (requirementId != null) {
            requirements = requirements.stream().filter(item -> requirementId.equals(item.id())).toList();
            if (requirements.isEmpty()) {
                throw PortfolioException.notFound("Requirement not found in project: " + requirementId);
            }
        }
        List<CurrentPortfolioElementMappingRow> mappings = elementRepository
                .findCurrentPortfolioMappingsForProject(projectId, PortfolioScope.key(username, context));
        List<ProjectSolutionView> solutions = solutionService.listProjectSolutions(
                projectId, username, context);
        List<ConflictView> conflicts = conflictService.list(projectId, username, context);
        List<RequirementSolutionLink> solutionLinks = requirementSolutionRepository.findByProjectId(projectId);
        List<SolutionProductCandidate> productCandidates = productCandidateRepository.findByProjectId(projectId);

        if (requirementId != null) {
            mappings = mappings.stream().filter(mapping -> requirementId.equals(mapping.requirementId())).toList();
            solutions = solutions.stream().filter(solution -> solution.requirements().stream()
                    .anyMatch(link -> requirementId.equals(link.requirementId())))
                    .map(solution -> scopeSolution(solution, requirementId)).toList();
            conflicts = conflicts.stream().filter(conflict -> requirementId.equals(conflict.requirementAId())
                    || requirementId.equals(conflict.requirementBId())).toList();
            solutionLinks = solutionLinks.stream().filter(link -> requirementId.equals(link.getRequirement().getId())).toList();
            var solutionIds = solutions.stream().map(ProjectSolutionView::id).collect(Collectors.toSet());
            productCandidates = productCandidates.stream().filter(candidate -> solutionIds.contains(candidate.getProjectSolution().getId())).toList();
        }

        // The review index has non-null numeric columns. Fragment placeholders are not observations.
        mappings = mappings.stream().filter(mapping -> mapping.mappingOrigin() != MappingOrigin.FRAGMENT_PROPOSAL).toList();
        List<AggregatedTaxonomyNode> taxonomyNodes = aggregateTaxonomy(mappings);
        MatrixView requirementTaxonomy = requirementTaxonomyMatrix(requirements, mappings);
        MatrixView requirementSolution = requirementSolutionMatrix(requirements, solutions, solutionLinks);
        MatrixView solutionProduct = solutionProductMatrix(solutions, productCandidates);
        var selection = snapshotSelection(projectId, PortfolioScope.key(username, context), requirements);
        PortfolioMetrics metrics = metrics(
                requirements, solutions, conflicts, solutionLinks, productCandidates, selection.staleCount());

        return new ProjectPortfolioView(
                project,
                metrics,
                requirements,
                taxonomyNodes,
                solutions,
                conflicts,
                requirementTaxonomy,
                requirementSolution,
                solutionProduct,
                selection.versions(),
                selection.statuses());
    }

    private static ProjectSolutionView scopeSolution(ProjectSolutionView solution, Long requirementId) {
        return new ProjectSolutionView(solution.id(), solution.projectId(), solution.solution(), solution.status(),
                solution.actionStatus(), solution.priority(), solution.rationale(), solution.createdBy(), solution.createdAt(),
                solution.updatedAt(), solution.requirements().stream().filter(link -> requirementId.equals(link.requirementId())).toList(),
                solution.productCandidates(), solution.inventoryComparisonId(), solution.inventoryFingerprint(), solution.inventoryHardExclusions());
    }

    private List<AggregatedTaxonomyNode> aggregateTaxonomy(
            List<CurrentPortfolioElementMappingRow> mappings) {
        Map<String, List<CurrentPortfolioElementMappingRow>> byNode = mappings.stream()
                .collect(Collectors.groupingBy(
                        CurrentPortfolioElementMappingRow::nodeCode,
                        LinkedHashMap::new,
                        Collectors.toList()));
        return byNode.entrySet().stream()
                .map(entry -> {
                    List<CurrentPortfolioElementMappingRow> nodeMappings = entry.getValue();
                    CurrentPortfolioElementMappingRow first = nodeMappings.get(0);
                    Set<String> requirementKeys = nodeMappings.stream()
                            .map(CurrentPortfolioElementMappingRow::requirementKey)
                            .collect(Collectors.toCollection(TreeSet::new));
                    Set<String> snapshotIds = nodeMappings.stream()
                            .map(CurrentPortfolioElementMappingRow::snapshotId)
                            .collect(Collectors.toCollection(TreeSet::new));
                    Map<ActionStatus, Integer> actions = new EnumMap<>(ActionStatus.class);
                    for (CurrentPortfolioElementMappingRow mapping : nodeMappings) {
                        actions.merge(mapping.actionStatus(), 1, Integer::sum);
                    }
                    double average = nodeMappings.stream()
                            .mapToDouble(CurrentPortfolioElementMappingRow::relevance)
                            .average().orElse(0.0);
                    double maximum = nodeMappings.stream()
                            .mapToDouble(CurrentPortfolioElementMappingRow::directScore)
                            .max().orElse(0);
                    return new AggregatedTaxonomyNode(
                            entry.getKey(),
                            first.nodeTitle(),
                            first.taxonomyRoot(),
                            requirementKeys.size(),
                            average,
                            maximum,
                            List.copyOf(requirementKeys),
                            List.copyOf(snapshotIds),
                            Map.copyOf(actions));
                })
                .sorted(Comparator.comparing(AggregatedTaxonomyNode::taxonomyRoot)
                        .thenComparing(AggregatedTaxonomyNode::nodeCode))
                .toList();
    }

    private PortfolioMetrics metrics(List<RequirementView> requirements,
                                     List<ProjectSolutionView> solutions,
                                     List<ConflictView> conflicts,
                                     List<RequirementSolutionLink> solutionLinks,
                                     List<SolutionProductCandidate> productCandidates,
                                     int staleSnapshots) {
        int analyzed = (int) requirements.stream()
                .filter(requirement -> requirement.currentAnalysisSnapshotId() != null)
                .count();
        int confirmedRequirements = (int) requirements.stream()
                .filter(requirement -> requirement.reviewStatus() == ReviewStatus.CONFIRMED)
                .count();
        Set<Long> requirementsWithConfirmedSolution = solutionLinks.stream()
                .filter(link -> link.getReviewStatus() == ReviewStatus.CONFIRMED)
                .map(link -> link.getRequirement().getId())
                .collect(Collectors.toSet());
        int withoutConfirmedSolution = (int) requirements.stream()
                .filter(requirement -> !requirementsWithConfirmedSolution.contains(requirement.id()))
                .count();
        Map<ActionStatus, Integer> solutionsByAction = new EnumMap<>(ActionStatus.class);
        for (ProjectSolutionView solution : solutions) {
            solutionsByAction.merge(solution.actionStatus(), 1, Integer::sum);
        }
        int selectedProducts = (int) productCandidates.stream()
                .filter(candidate -> candidate.getSelectionStatus() == ProductSelectionStatus.SELECTED)
                .count();
        int openConflicts = (int) conflicts.stream()
                .filter(conflict -> conflict.status() != ConflictStatus.REJECTED
                        && conflict.status() != ConflictStatus.RESOLVED)
                .count();

        return new PortfolioMetrics(
                requirements.size(),
                analyzed,
                confirmedRequirements,
                withoutConfirmedSolution,
                solutions.size(),
                Map.copyOf(solutionsByAction),
                productCandidates.size(),
                selectedProducts,
                openConflicts,
                staleSnapshots);
    }

    private record SnapshotSelection(Map<Long, Long> versions, Map<Long, AnalysisStatus> statuses, int staleCount) {}

    private SnapshotSelection snapshotSelection(Long projectId, String scope, List<RequirementView> requirements) {
        Set<String> ids = requirements.stream().map(RequirementView::currentAnalysisSnapshotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) return new SnapshotSelection(Map.of(), Map.of(), 0);
        var snapshots = snapshotRepository.findSelectedVersions(projectId, scope, ids).stream()
                .collect(Collectors.toMap(SelectedSnapshotVersion::snapshotId, row -> row));
        var versions = new LinkedHashMap<Long, Long>();
        var statuses = new LinkedHashMap<Long, AnalysisStatus>();
        Instant threshold = Instant.now().minus(Duration.ofDays(staleAfterDays));
        int stale = 0;
        for (var requirement : requirements) {
            if (requirement.currentAnalysisSnapshotId() == null) continue;
            var snapshot = snapshots.get(requirement.currentAnalysisSnapshotId());
            if (snapshot == null || !Objects.equals(requirement.id(), snapshot.requirementId()) || snapshot.versionId() == null) {
                stale++;
                continue;
            }
            versions.put(requirement.id(), snapshot.versionId());
            if (snapshot.status() != null) statuses.put(requirement.id(), snapshot.status());
            if (!Objects.equals(snapshot.versionId(), requirement.currentVersionId())
                    || snapshot.createdAt() == null || snapshot.createdAt().isBefore(threshold)) stale++;
        }
        return new SnapshotSelection(versions, statuses, stale);
    }

    private MatrixView requirementTaxonomyMatrix(List<RequirementView> requirements,
                                                 List<CurrentPortfolioElementMappingRow> mappings) {
        List<String> rows = requirements.stream().map(RequirementView::requirementKey).toList();
        List<String> columns = mappings.stream().map(CurrentPortfolioElementMappingRow::nodeCode)
                .distinct().sorted().toList();
        Map<String, Map<String, Double>> values = initializeRows(rows);
        for (CurrentPortfolioElementMappingRow mapping : mappings) {
            String requirementKey = mapping.requirementKey();
            double value = mapping.directScore() > 0
                    ? mapping.directScore() : mapping.relevance() * 100.0;
            values.computeIfAbsent(requirementKey, ignored -> new LinkedHashMap<>())
                    .merge(mapping.nodeCode(), value, Math::max);
        }
        return immutableMatrix(rows, columns, values);
    }

    private MatrixView requirementSolutionMatrix(List<RequirementView> requirements,
                                                 List<ProjectSolutionView> solutions,
                                                 List<RequirementSolutionLink> links) {
        List<String> rows = solutions.stream().map(solution -> solution.solution().solutionKey()).toList();
        List<String> columns = requirements.stream().map(RequirementView::requirementKey).toList();
        Map<String, Map<String, Double>> values = initializeRows(rows);
        for (RequirementSolutionLink link : links) {
            values.computeIfAbsent(
                            link.getProjectSolution().getSolution().getSolutionKey(),
                            ignored -> new LinkedHashMap<>())
                    .put(link.getRequirement().getRequirementKey(), (double) link.getCoveragePercent());
        }
        return immutableMatrix(rows, columns, values);
    }

    private MatrixView solutionProductMatrix(List<ProjectSolutionView> solutions,
                                             List<SolutionProductCandidate> candidates) {
        List<String> rows = solutions.stream().map(solution -> solution.solution().solutionKey()).toList();
        List<String> columns = candidates.stream()
                .map(candidate -> candidate.getProduct().getProductKey())
                .distinct().sorted().toList();
        Map<String, Map<String, Double>> values = initializeRows(rows);
        for (SolutionProductCandidate candidate : candidates) {
            values.computeIfAbsent(
                            candidate.getProjectSolution().getSolution().getSolutionKey(),
                            ignored -> new LinkedHashMap<>())
                    .put(candidate.getProduct().getProductKey(), (double) candidate.getCoveragePercent());
        }
        return immutableMatrix(rows, columns, values);
    }

    private static Map<String, Map<String, Double>> initializeRows(List<String> rows) {
        Map<String, Map<String, Double>> values = new LinkedHashMap<>();
        rows.forEach(row -> values.put(row, new LinkedHashMap<>()));
        return values;
    }

    private static MatrixView immutableMatrix(List<String> rows,
                                              List<String> columns,
                                              Map<String, Map<String, Double>> values) {
        Map<String, Map<String, Double>> immutableValues = new LinkedHashMap<>();
        values.forEach((row, rowValues) -> immutableValues.put(row, Map.copyOf(rowValues)));
        return new MatrixView(List.copyOf(rows), List.copyOf(columns), Map.copyOf(immutableValues));
    }
}
