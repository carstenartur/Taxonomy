package com.taxonomy.portfolio.dto;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisScoreKind;
import com.taxonomy.dto.ArchitectureRecommendation;
import com.taxonomy.dto.GapAnalysisView;
import com.taxonomy.dto.PatternDetectionView;
import com.taxonomy.portfolio.model.PortfolioTypes.ActionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ConflictStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ConflictType;
import com.taxonomy.portfolio.model.PortfolioTypes.Criticality;
import com.taxonomy.portfolio.model.PortfolioTypes.LifecycleStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.model.PortfolioTypes.OperatingModel;
import com.taxonomy.portfolio.model.PortfolioTypes.ProductSelectionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ProductStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ProjectSolutionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.ProjectStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementSolutionRole;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementType;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.SolutionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Framework-neutral REST contracts for the project requirement portfolio. */
public final class PortfolioDtos {

    private PortfolioDtos() {
    }

    // ── Projects and requirements ───────────────────────────────────────────

    public record CreateProjectRequest(
            String projectKey,
            String title,
            String description,
            ProjectStatus status,
            String targetArchitecture,
            LocalDate targetDate,
            BigDecimal budgetAmount,
            String budgetCurrency) {
    }

    public record UpdateProjectRequest(
            String title,
            String description,
            ProjectStatus status,
            String targetArchitecture,
            LocalDate targetDate,
            BigDecimal budgetAmount,
            String budgetCurrency) {
    }

    public record ProjectView(
            Long id,
            String projectKey,
            String title,
            String description,
            ProjectStatus status,
            String ownerUsername,
            String workspaceId,
            String targetArchitecture,
            LocalDate targetDate,
            BigDecimal budgetAmount,
            String budgetCurrency,
            Instant createdAt,
            Instant updatedAt,
            int requirementCount,
            int solutionCount,
            int openConflictCount) {
    }

    public record SourceReference(
            Long sourceArtifactId,
            Long sourceVersionId,
            List<Long> sourceFragmentIds,
            String sectionReference,
            Integer pageNumber,
            String originalText) {
    }

    public record CreateRequirementRequest(
            String requirementKey,
            String title,
            String text,
            RequirementStatus status,
            Integer priority,
            Criticality criticality,
            RequirementType requirementType,
            ReviewStatus reviewStatus,
            String ownerUsername,
            String changeReason,
            SourceReference source) {
    }

    public record UpdateRequirementRequest(
            String title,
            RequirementStatus status,
            Integer priority,
            Criticality criticality,
            RequirementType requirementType,
            ReviewStatus reviewStatus,
            String ownerUsername) {
    }

    public record CreateRequirementVersionRequest(
            String text,
            String changeReason,
            SourceReference source) {
    }

    public record RequirementVersionView(
            Long id,
            int versionNumber,
            String text,
            String contentHash,
            String changeReason,
            String createdBy,
            Instant createdAt,
            SourceReference source) {
        @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
        public boolean isDecisionSectionPresent() {
            return !RequirementDecisionSection.questions(text).isEmpty();
        }
    }

    public record RequirementView(
            Long id,
            Long projectId,
            String requirementKey,
            String title,
            RequirementStatus status,
            int priority,
            Criticality criticality,
            RequirementType requirementType,
            ReviewStatus reviewStatus,
            String ownerUsername,
            Long currentVersionId,
            String currentAnalysisSnapshotId,
            Instant createdAt,
            Instant updatedAt,
            RequirementVersionView currentVersion) {
    }

    public record ImportRequirementCandidate(
            String requirementKey,
            String title,
            String text,
            RequirementType requirementType,
            Integer priority,
            Criticality criticality,
            SourceReference source) {
    }

    public record ImportRequirementsRequest(
            List<ImportRequirementCandidate> requirements,
            boolean analyzeAfterImport,
            String provider,
            Integer maxArchitectureNodes,
            String idempotencyKey,
            com.taxonomy.dto.AnalysisLanguage analysisLanguage) {
        public ImportRequirementsRequest(List<ImportRequirementCandidate> requirements, boolean analyzeAfterImport,
                                    String provider, Integer maxArchitectureNodes, String idempotencyKey) {
            this(requirements, analyzeAfterImport, provider, maxArchitectureNodes, idempotencyKey, null);
        }
    }

    public record ImportRequirementsResult(
            List<RequirementView> requirements,
            AnalysisJobView analysisJob) {
    }

    // ── Analysis jobs and immutable snapshots ──────────────────────────────

    /**
     * Analysis request. {@code all} is boxed so that clients may omit the field or send
     * {@code null} without triggering a Jackson primitive-coercion failure (HTTP 400).
     */
    public record AnalysisModelSelection(String expectedCommit, Long expectedSemanticRevision,
                                         com.taxonomy.dto.AnalysisScope scope) { }

    public record AnalyzeProjectRequest(
            List<Long> requirementIds,
            Boolean all,
            String provider,
            Integer maxArchitectureNodes,
            String idempotencyKey,
            com.taxonomy.dto.AnalysisLanguage analysisLanguage,
            Long requirementVersionId,
            AnalysisModelSelection model,
            @JsonSetter(nulls = Nulls.AS_EMPTY) boolean candidateReview) {

        public AnalyzeProjectRequest(List<Long> requirementIds, Boolean all, String provider,
                Integer maxArchitectureNodes, String idempotencyKey, com.taxonomy.dto.AnalysisLanguage analysisLanguage,
                Long requirementVersionId, AnalysisModelSelection model) {
            this(requirementIds, all, provider, maxArchitectureNodes, idempotencyKey, analysisLanguage,
                    requirementVersionId, model, false);
        }

        public AnalyzeProjectRequest(List<Long> requirementIds, Boolean all, String provider,
                                     Integer maxArchitectureNodes, String idempotencyKey,
                                     com.taxonomy.dto.AnalysisLanguage analysisLanguage, Long requirementVersionId) {
            this(requirementIds, all, provider, maxArchitectureNodes, idempotencyKey, analysisLanguage, requirementVersionId, null);
        }

        public AnalyzeProjectRequest(List<Long> requirementIds, Boolean all, String provider,
                                     Integer maxArchitectureNodes, String idempotencyKey,
                                     com.taxonomy.dto.AnalysisLanguage analysisLanguage) {
            this(requirementIds, all, provider, maxArchitectureNodes, idempotencyKey, analysisLanguage, null);
        }

        public AnalyzeProjectRequest(List<Long> requirementIds, Boolean all, String provider,
                                     Integer maxArchitectureNodes, String idempotencyKey) {
            this(requirementIds, all, provider, maxArchitectureNodes, idempotencyKey, null);
        }

        /** @return {@code true} only when the client explicitly requested a full-project analysis. */
        public boolean analyzeAll() {
            return Boolean.TRUE.equals(all);
        }
    }

    public record AnalysisJobItemView(
            Long id,
            Long requirementId,
            String requirementKey,
            Long requirementVersionId,
            int requirementVersionNumber,
            AnalysisStatus status,
            String snapshotId,
            int attempt,
            Instant startedAt,
            Instant completedAt,
            String errorMessage) {
    }

    /** One explicit budget cycle, bound to the immutable result that the user reviewed. */
    public record ContinueAnalysisRequest(String snapshotId, Long continuationVersion) {
    }

    /** Reading eligibility never claims a worker or authorizes another provider call. */
    public record AnalysisContinuationView(
            String snapshotId,
            Long requirementVersionId,
            String continuationId,
            Long continuationVersion,
            String state,
            boolean available,
            String reason) {
    }

    /** A reviewed decision for the original journal, never replacement source/model/provider input. */
    public record RecoverAnalysisRequest(int attempt, Long requirementVersionId, String continuationId,
            Long continuationVersion, String action, List<String> questions, String snapshotId) {
        public RecoverAnalysisRequest(int attempt, Long requirementVersionId, String continuationId,
                Long continuationVersion, String action, List<String> questions) {
            this(attempt, requirementVersionId, continuationId, continuationVersion, action, questions, null);
        }
        public RecoverAnalysisRequest { questions = questions == null ? List.of() : List.copyOf(questions); }
    }

    /** Checking recovery never admits provider work or takes over an unexpired journal claim. */
    public record AnalysisJournalRecoveryView(Long itemId, int attempt, Long requirementVersionId,
            String continuationId, Long continuationVersion, String state, boolean available,
            boolean queued, String reason, List<String> actions,
            List<com.taxonomy.dto.AnalysisRecoveryView.OpenQuestion> questions) {
        public AnalysisJournalRecoveryView {
            actions = List.copyOf(actions);
            questions = List.copyOf(questions);
        }
    }

    public record AnalysisJobView(
            String id,
            Long projectId,
            AnalysisStatus status,
            String idempotencyKey,
            String provider,
            int maxArchitectureNodes,
            String requestedBy,
            String workspaceId,
            Instant createdAt,
            Instant startedAt,
            Instant completedAt,
            int totalItems,
            int successfulItems,
            int partialItems,
            int failedItems,
            String errorSummary,
            List<AnalysisJobItemView> items,
            com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
            com.taxonomy.dto.AnalysisReasonLength analysisReasonLength,
            com.taxonomy.dto.AnalysisLanguage analysisLanguage,
            String repositoryId,
            String branch,
            @JsonSetter(nulls = Nulls.AS_EMPTY) boolean candidateReview) {
        public AnalysisJobView(String id, Long projectId, AnalysisStatus status, String idempotencyKey,
                String provider, int maxArchitectureNodes, String requestedBy, String workspaceId,
                Instant createdAt, Instant startedAt, Instant completedAt, int totalItems, int successfulItems,
                int partialItems, int failedItems, String errorSummary, List<AnalysisJobItemView> items,
                com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
                com.taxonomy.dto.AnalysisReasonLength analysisReasonLength, com.taxonomy.dto.AnalysisLanguage analysisLanguage,
                String repositoryId, String branch) {
            this(id, projectId, status, idempotencyKey, provider, maxArchitectureNodes, requestedBy, workspaceId,
                    createdAt, startedAt, completedAt, totalItems, successfulItems, partialItems, failedItems,
                    errorSummary, items, providerBinding, analysisReasonLength, analysisLanguage, repositoryId, branch, false);
        }

        /** Compatibility constructor for callers that do not persist a repository-scoped job. */
        public AnalysisJobView(String id, Long projectId, AnalysisStatus status, String idempotencyKey,
                String provider, int maxArchitectureNodes, String requestedBy, String workspaceId,
                Instant createdAt, Instant startedAt, Instant completedAt, int totalItems, int successfulItems,
                int partialItems, int failedItems, String errorSummary, List<AnalysisJobItemView> items,
                com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
                com.taxonomy.dto.AnalysisReasonLength analysisReasonLength, com.taxonomy.dto.AnalysisLanguage analysisLanguage) {
            this(id, projectId, status, idempotencyKey, provider, maxArchitectureNodes, requestedBy, workspaceId,
                    createdAt, startedAt, completedAt, totalItems, successfulItems, partialItems, failedItems,
                    errorSummary, items, providerBinding, analysisReasonLength, analysisLanguage, null, null);
        }

        public AnalysisJobView(String id, Long projectId, AnalysisStatus status, String idempotencyKey,
                String provider, int maxArchitectureNodes, String requestedBy, String workspaceId,
                Instant createdAt, Instant startedAt, Instant completedAt, int totalItems, int successfulItems,
                int partialItems, int failedItems, String errorSummary, List<AnalysisJobItemView> items,
                com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
                com.taxonomy.dto.AnalysisReasonLength analysisReasonLength) {
            this(id, projectId, status, idempotencyKey, provider, maxArchitectureNodes, requestedBy, workspaceId,
                    createdAt, startedAt, completedAt, totalItems, successfulItems, partialItems, failedItems,
                    errorSummary, items, providerBinding, analysisReasonLength, null);
        }
        public AnalysisJobView(String id, Long projectId, AnalysisStatus status, String idempotencyKey,
                String provider, int maxArchitectureNodes, String requestedBy, String workspaceId,
                Instant createdAt, Instant startedAt, Instant completedAt, int totalItems, int successfulItems,
                int partialItems, int failedItems, String errorSummary, List<AnalysisJobItemView> items,
                com.taxonomy.extension.api.plugin.PluginInvocation providerBinding) {
            this(id, projectId, status, idempotencyKey, provider, maxArchitectureNodes, requestedBy, workspaceId,
                    createdAt, startedAt, completedAt, totalItems, successfulItems, partialItems, failedItems,
                    errorSummary, items, providerBinding, null);
        }
        public AnalysisJobView(String id, Long projectId, AnalysisStatus status, String idempotencyKey,
                String provider, int maxArchitectureNodes, String requestedBy, String workspaceId,
                Instant createdAt, Instant startedAt, Instant completedAt, int totalItems, int successfulItems,
                int partialItems, int failedItems, String errorSummary, List<AnalysisJobItemView> items) {
            this(id,projectId,status,idempotencyKey,provider,maxArchitectureNodes,requestedBy,workspaceId,
                    createdAt,startedAt,completedAt,totalItems,successfulItems,partialItems,failedItems,errorSummary,items,null);
        }
    }

    public record SnapshotSummary(
            String id,
            Long projectId,
            Long requirementId,
            String requirementKey,
            Long requirementVersionId,
            int requirementVersionNumber,
            String jobId,
            AnalysisStatus status,
            String provider,
            String modelName,
            String taxonomyFingerprint,
            String promptFingerprint,
            String workspaceId,
            String branchName,
            String commitSha,
            Instant createdAt,
            long durationMs,
            int warningCount,
            String errorMessage,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            String createdBy) {
        public SnapshotSummary(String id, Long projectId, Long requirementId, String requirementKey,
                Long requirementVersionId, int requirementVersionNumber, String jobId, AnalysisStatus status,
                String provider, String modelName, String taxonomyFingerprint, String promptFingerprint,
                String workspaceId, String branchName, String commitSha, Instant createdAt, long durationMs,
                int warningCount, String errorMessage) {
            this(id, projectId, requirementId, requirementKey, requirementVersionId, requirementVersionNumber,
                    jobId, status, provider, modelName, taxonomyFingerprint, promptFingerprint, workspaceId,
                    branchName, commitSha, createdAt, durationMs, warningCount, errorMessage, null);
        }
    }

    public record ElementMappingView(
            Long id,
            String snapshotId,
            String nodeCode,
            String nodeTitle,
            String taxonomyRoot,
            double directScore,
            double relevance,
            double confidence,
            MappingOrigin mappingOrigin,
            String hierarchyPath,
            String presenceReason,
            boolean selectedForImpact,
            ReviewStatus reviewStatus,
            ActionStatus actionStatus,
            String actionEvidence,
            String decisionBy,
            Instant decisionAt,
            String decisionComment) {
    }

    public record RelationMappingView(
            Long id,
            String snapshotId,
            String sourceCode,
            String targetCode,
            String relationType,
            String relationOrigin,
            String relationCategory,
            double relevance,
            double confidence,
            String presenceReason,
            ReviewStatus reviewStatus,
            String decisionBy,
            Instant decisionAt,
            String decisionComment) {
    }

    public record ReviewElementMappingRequest(
            ReviewStatus reviewStatus,
            ActionStatus actionStatus,
            String actionEvidence,
            String comment) {
    }

    public record ReviewRelationMappingRequest(
            ReviewStatus reviewStatus,
            String comment) {
    }

    public record SnapshotDetail(
            SnapshotSummary summary,
            AnalysisResult analysis,
            GapAnalysisView gapAnalysis,
            PatternDetectionView patternDetection,
            ArchitectureRecommendation recommendation,
            List<ElementMappingView> elementMappings,
            List<RelationMappingView> relationMappings) {
    }

    public record SnapshotDiff(
            String olderSnapshotId,
            String newerSnapshotId,
            Map<String, ScoreChange> scoreChanges,
            List<String> addedElements,
            List<String> removedElements,
            List<String> addedRelations,
            List<String> removedRelations,
            boolean taxonomyFingerprintChanged,
            boolean promptFingerprintChanged,
            boolean providerChanged) {

        public SnapshotDiff {
            Map<String, ScoreChange> canonicalScoreChanges = new TreeMap<>();
            if (scoreChanges != null) {
                canonicalScoreChanges.putAll(scoreChanges);
            }
            scoreChanges = Collections.unmodifiableMap(
                    new LinkedHashMap<>(canonicalScoreChanges));
        }
    }

    /**
     * One node's effective-score change plus the complete meaning of that value.
     * The two original components remain first for source and JSON compatibility.
     */
    public record ScoreChange(
            Double oldScore,
            Double newScore,
            Double oldRawScore,
            Double newRawScore,
            AnalysisScoreKind oldKind,
            AnalysisScoreKind newKind,
            String oldParentCode,
            String newParentCode,
            Double oldParentScore,
            Double newParentScore) {

        public ScoreChange(Double oldScore, Double newScore) {
            this(oldScore, newScore, oldScore, newScore,
                    null, null, null, null, null, null);
        }
    }

    // ── Solutions ───────────────────────────────────────────────────────────

    public record CreateSolutionRequest(
            String solutionKey,
            String title,
            String description,
            SolutionType solutionType,
            OperatingModel operatingModel,
            LifecycleStatus lifecycleStatus,
            Integer maturityLevel,
            String responsibleOrganization,
            BigDecimal costAmount,
            String costCurrency,
            String riskNotes,
            Integer leadTimeDays,
            Map<String, String> extensionAttributes) {
    }

    public record UpdateSolutionRequest(
            String title,
            String description,
            SolutionType solutionType,
            OperatingModel operatingModel,
            LifecycleStatus lifecycleStatus,
            Integer maturityLevel,
            String ownerUsername,
            String responsibleOrganization,
            BigDecimal costAmount,
            String costCurrency,
            String riskNotes,
            Integer leadTimeDays,
            Map<String, String> extensionAttributes) {
    }

    public record UpsertTaxonomyCoverageRequest(
            String nodeCode,
            int coveragePercent,
            String evidence,
            ReviewStatus reviewStatus) {
    }

    public record TaxonomyCoverageView(
            Long id,
            String nodeCode,
            int coveragePercent,
            String evidence,
            ReviewStatus reviewStatus,
            String updatedBy,
            Instant updatedAt) {
    }

    public record SolutionView(
            Long id,
            String solutionKey,
            String title,
            String description,
            SolutionType solutionType,
            OperatingModel operatingModel,
            LifecycleStatus lifecycleStatus,
            int maturityLevel,
            String ownerUsername,
            String responsibleOrganization,
            BigDecimal costAmount,
            String costCurrency,
            String riskNotes,
            Integer leadTimeDays,
            Map<String, String> extensionAttributes,
            Instant createdAt,
            Instant updatedAt,
            List<TaxonomyCoverageView> taxonomyCoverage) {
    }

    public record AddProjectSolutionRequest(
            Long solutionId,
            ProjectSolutionStatus status,
            ActionStatus actionStatus,
            Integer priority,
            String rationale) {
    }

    public record UpdateProjectSolutionRequest(
            ProjectSolutionStatus status,
            ActionStatus actionStatus,
            Integer priority,
            String rationale) {
    }

    public record LinkRequirementSolutionRequest(
            Long requirementId,
            String snapshotId,
            double coveragePercent,
            RequirementSolutionRole role,
            ReviewStatus reviewStatus,
            String evidence) {
    }

    public record RequirementSolutionLinkView(
            Long id,
            Long requirementId,
            String requirementKey,
            String snapshotId,
            double coveragePercent,
            RequirementSolutionRole role,
            ReviewStatus reviewStatus,
            String evidence,
            String updatedBy,
            Instant updatedAt) {
    }

    public record ProjectSolutionView(
            Long id,
            Long projectId,
            SolutionView solution,
            ProjectSolutionStatus status,
            ActionStatus actionStatus,
            int priority,
            String rationale,
            String createdBy,
            Instant createdAt,
            Instant updatedAt,
            List<RequirementSolutionLinkView> requirements,
            List<SolutionProductCandidateView> productCandidates,
            String inventoryComparisonId,String inventoryFingerprint,String inventoryHardExclusions) {
        public ProjectSolutionView(Long id,Long projectId,SolutionView solution,ProjectSolutionStatus status,ActionStatus actionStatus,int priority,String rationale,String createdBy,Instant createdAt,Instant updatedAt,List<RequirementSolutionLinkView> requirements,List<SolutionProductCandidateView> productCandidates) {
            this(id,projectId,solution,status,actionStatus,priority,rationale,createdBy,createdAt,updatedAt,requirements,productCandidates,null,null,null);
        }
    }

    // ── Products ────────────────────────────────────────────────────────────

    public record CreateProductRequest(
            String productKey,
            String manufacturer,
            String productFamily,
            String productName,
            String editionVersion,
            ProductStatus productStatus,
            LocalDate endOfSupport,
            String licenseModel,
            OperatingModel operatingModel,
            String supportedPlatforms,
            String securityFeatures,
            String complianceFeatures,
            BigDecimal costAmount,
            String costCurrency,
            String costBasis,
            String sourceReference,
            Instant verifiedAt) {
    }

    public record UpdateProductRequest(
            String manufacturer,
            String productFamily,
            String productName,
            String editionVersion,
            ProductStatus productStatus,
            LocalDate endOfSupport,
            String licenseModel,
            OperatingModel operatingModel,
            String supportedPlatforms,
            String securityFeatures,
            String complianceFeatures,
            BigDecimal costAmount,
            String costCurrency,
            String costBasis,
            String sourceReference,
            Instant verifiedAt) {
    }

    public record ProductView(
            Long id,
            String productKey,
            String manufacturer,
            String productFamily,
            String productName,
            String editionVersion,
            ProductStatus productStatus,
            LocalDate endOfSupport,
            String licenseModel,
            OperatingModel operatingModel,
            String supportedPlatforms,
            String securityFeatures,
            String complianceFeatures,
            BigDecimal costAmount,
            String costCurrency,
            String costBasis,
            String sourceReference,
            Instant verifiedAt,
            String createdBy,
            Instant createdAt,
            Instant updatedAt,
            List<TaxonomyCoverageView> taxonomyCoverage) {
    }

    public record UpsertProductCandidateRequest(
            Long productId,
            Integer coveragePercent,
            String hardExclusions,
            String strengths,
            String weaknesses,
            String openEvidence,
            Double confidence,
            ReviewStatus reviewStatus,
            ProductSelectionStatus selectionStatus) {
    }

    /** Optional status names from {@link ReviewStatus} and {@link ProductSelectionStatus}. */
    public record UpdateProductCandidateRequest(String reviewStatus, String selectionStatus) {
    }

    public record SolutionProductCandidateView(
            Long id,
            Long projectSolutionId,
            ProductView product,
            int coveragePercent,
            String hardExclusions,
            String strengths,
            String weaknesses,
            String openEvidence,
            double confidence,
            ReviewStatus reviewStatus,
            ProductSelectionStatus selectionStatus,
            String updatedBy,
            Instant updatedAt) {
    }

    // ── Aggregation, matrices and conflicts ────────────────────────────────

    public record MatrixView(
            List<String> rows,
            List<String> columns,
            Map<String, Map<String, Double>> values) {
    }

    public record AggregatedTaxonomyNode(
            String nodeCode,
            String title,
            String taxonomyRoot,
            int requirementCount,
            double averageRelevance,
            double maximumDirectScore,
            List<String> requirementKeys,
            List<String> snapshotIds,
            Map<ActionStatus, Integer> actionStatusCounts) {
    }

    /** Interpretation of the retained legacy confidence value, independent of human review. */
    public enum ConflictConfidenceBasis {
        UNCALIBRATED_RULE_WEIGHT
    }

    public record ConflictView(
            Long id,
            Long projectId,
            Long requirementAId,
            String requirementAKey,
            Long requirementBId,
            String requirementBKey,
            ConflictType conflictType,
            ConflictStatus status,
            String title,
            String evidence,
            double confidence,
            String resolutionNote,
            Instant detectedAt,
            String reviewedBy,
            Instant reviewedAt,
            ConflictConfidenceBasis confidenceBasis) {
    }

    public record ReviewConflictRequest(
            ConflictStatus status,
            String resolutionNote) {
    }

    public record PortfolioMetrics(
            int totalRequirements,
            int analyzedRequirements,
            int confirmedRequirements,
            int requirementsWithoutConfirmedSolution,
            int totalSolutions,
            Map<ActionStatus, Integer> solutionsByAction,
            int totalProductCandidates,
            int selectedProducts,
            int openConflicts,
            int staleSnapshots) {
    }

    public record ProjectPortfolioView(
            ProjectView project,
            PortfolioMetrics metrics,
            List<RequirementView> requirements,
            List<AggregatedTaxonomyNode> taxonomyNodes,
            List<ProjectSolutionView> solutions,
            List<ConflictView> conflicts,
            MatrixView requirementTaxonomyMatrix,
            MatrixView requirementSolutionMatrix,
            MatrixView solutionProductMatrix,
            Map<Long, Long> selectedSnapshotVersionIds,
            Map<Long, AnalysisStatus> selectedSnapshotStatuses) {
        public ProjectPortfolioView {
            selectedSnapshotVersionIds = selectedSnapshotVersionIds == null ? Map.of() : Map.copyOf(selectedSnapshotVersionIds);
            selectedSnapshotStatuses = selectedSnapshotStatuses == null ? Map.of() : Map.copyOf(selectedSnapshotStatuses);
        }

        public ProjectPortfolioView(ProjectView project, PortfolioMetrics metrics, List<RequirementView> requirements,
                                    List<AggregatedTaxonomyNode> taxonomyNodes, List<ProjectSolutionView> solutions,
                                    List<ConflictView> conflicts, MatrixView requirementTaxonomyMatrix,
                                    MatrixView requirementSolutionMatrix, MatrixView solutionProductMatrix,
                                    Map<Long, Long> selectedSnapshotVersionIds) {
            this(project, metrics, requirements, taxonomyNodes, solutions, conflicts, requirementTaxonomyMatrix,
                    requirementSolutionMatrix, solutionProductMatrix, selectedSnapshotVersionIds, Map.of());
        }

        public ProjectPortfolioView(ProjectView project, PortfolioMetrics metrics, List<RequirementView> requirements,
                                    List<AggregatedTaxonomyNode> taxonomyNodes, List<ProjectSolutionView> solutions,
                                    List<ConflictView> conflicts, MatrixView requirementTaxonomyMatrix,
                                    MatrixView requirementSolutionMatrix, MatrixView solutionProductMatrix) {
            this(project, metrics, requirements, taxonomyNodes, solutions, conflicts, requirementTaxonomyMatrix,
                    requirementSolutionMatrix, solutionProductMatrix, Map.of());
        }
    }
}
