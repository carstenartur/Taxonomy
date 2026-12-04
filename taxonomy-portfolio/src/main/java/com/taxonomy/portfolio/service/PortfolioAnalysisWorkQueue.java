package com.taxonomy.portfolio.service;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.RequirementAnalysisJobItem;
import com.taxonomy.portfolio.repository.RequirementAnalysisJobItemRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Claims pending analysis items in a dedicated short persistence transaction
 * and returns self-contained exact-tenant work payloads. External LLM execution
 * starts only after this method's independent transaction has committed.
 */
@Service
public class PortfolioAnalysisWorkQueue {

    public record WorkItem(
            Long itemId,
            String jobId,
            Long projectId,
            String scopeKey,
            Long requirementId,
            String requirementKey,
            Long requirementVersionId,
            int requirementVersionNumber,
            String requirementText,
            int attempt,
            String continuationSnapshotId,
            CandidateCohort candidateCohort) {

        public WorkItem(Long itemId, String jobId, Long projectId, String scopeKey,
                        Long requirementId, String requirementKey, Long requirementVersionId,
                        int requirementVersionNumber, String requirementText, int attempt, String continuationSnapshotId) {
            this(itemId, jobId, projectId, scopeKey, requirementId, requirementKey,
                    requirementVersionId, requirementVersionNumber, requirementText, attempt, continuationSnapshotId, null);
        }

        public WorkItem(Long itemId, String jobId, Long projectId, String scopeKey,
                        Long requirementId, String requirementKey, Long requirementVersionId,
                        int requirementVersionNumber, String requirementText, int attempt) {
            this(itemId, jobId, projectId, scopeKey, requirementId, requirementKey,
                    requirementVersionId, requirementVersionNumber, requirementText, attempt, null);
        }

        /** Compatibility constructor for callers that create first-attempt fixtures directly. */
        public WorkItem(Long itemId,
                        String jobId,
                        Long projectId,
                        String scopeKey,
                        Long requirementId,
                        String requirementKey,
                        Long requirementVersionId,
                        int requirementVersionNumber,
                        String requirementText) {
            this(itemId, jobId, projectId, scopeKey, requirementId,
                    requirementKey, requirementVersionId,
                    requirementVersionNumber, requirementText, 1);
        }
    }

    private final RequirementAnalysisJobRepository jobRepository;
    private final RequirementAnalysisJobItemRepository itemRepository;

    private final PortfolioJsonCodec json;

    public PortfolioAnalysisWorkQueue(RequirementAnalysisJobRepository jobRepository,
                                      RequirementAnalysisJobItemRepository itemRepository, PortfolioJsonCodec json) {
        this.json = json;
        this.jobRepository = jobRepository;
        this.itemRepository = itemRepository;
    }

    /**
     * Claims pending items with compare-and-set semantics and materializes their
     * work payloads before the dedicated transaction ends. Competing requests
     * can observe the same candidates, but only one can update a row from
     * PENDING to RUNNING inside the supplied exact tenant.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<WorkItem> pending(String jobId, Long projectId, String scopeKey) {
        String exactScope = requireScope(scopeKey);
        var job = jobRepository.findByIdAndProjectIdAndScopeKeyForUpdate(jobId, projectId, exactScope)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Analysis job not found: " + jobId));
        if (job.getStatus() == AnalysisStatus.CANCELLED) {
            return List.of();
        }

        List<RequirementAnalysisJobItem> candidates = itemRepository
                .findByJobIdAndProjectIdAndScopeKeyAndStatusOrderByRequirementRequirementKeyAsc(
                        jobId, projectId, exactScope, AnalysisStatus.PENDING);
        if (candidates.isEmpty()) {
            return List.of();
        }

        Instant claimedAt = Instant.now();
        List<WorkItem> claimed = new ArrayList<>(candidates.size());
        for (RequirementAnalysisJobItem item : candidates) {
            CandidateCohort cohort = null;
            String errorMessage = null;
            AnalysisStatus nextStatus = AnalysisStatus.RUNNING;
            try {
                cohort = json.readCandidateCohort(item.getCandidateCohortJson());
            } catch (PortfolioException invalid) {
                nextStatus = AnalysisStatus.FAILED;
                errorMessage = invalid.getMessage();
            }
            int updated = itemRepository.transitionPending(item.getId(), jobId, projectId, exactScope,
                    AnalysisStatus.PENDING, nextStatus, claimedAt,
                    nextStatus == AnalysisStatus.FAILED ? claimedAt : null, errorMessage);
            if (updated == 1) {
                if (job.getStatus() != AnalysisStatus.RUNNING) job.markRunning(claimedAt);
                if (nextStatus == AnalysisStatus.RUNNING) claimed.add(toWorkItem(item, cohort));
            }
        }
        return List.copyOf(claimed);
    }

    private WorkItem toWorkItem(RequirementAnalysisJobItem item, CandidateCohort cohort) {
        return new WorkItem(
                item.getId(),
                item.getJobId(),
                item.getProjectId(),
                item.getScopeKey(),
                item.getRequirementId(),
                item.getRequirement().getRequirementKey(),
                item.getRequirementVersionId(),
                item.getRequirementVersion().getVersionNumber(),
                item.getRequirementVersion().getText(),
                item.getAttempt(),
                item.getSnapshotId(), cohort);
    }

    private static String requireScope(String scopeKey) {
        if (scopeKey == null || scopeKey.isBlank()) {
            throw PortfolioException.validation("Exact analysis tenant scope is required");
        }
        return scopeKey.strip();
    }
}
