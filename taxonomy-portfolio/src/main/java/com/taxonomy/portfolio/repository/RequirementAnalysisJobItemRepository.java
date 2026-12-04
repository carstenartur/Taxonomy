package com.taxonomy.portfolio.repository;

import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobItemView;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.RequirementAnalysisJobItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RequirementAnalysisJobItemRepository extends JpaRepository<RequirementAnalysisJobItem, Long> {

    /** Keep status polling independent of retained snapshot payloads and the requirement's current version. */
    @Query("""
            select new com.taxonomy.portfolio.dto.PortfolioDtos$AnalysisJobItemView(
                item.id, item.requirementId, requirement.requirementKey,
                item.requirementVersionId, admittedVersion.versionNumber,
                item.status, item.snapshotId, item.attempt, item.startedAt, item.completedAt, item.errorMessage)
              from RequirementAnalysisJobItem item
              join item.requirement requirement
              join item.requirementVersion admittedVersion
             where item.jobId = :jobId and item.projectId = :projectId and item.scopeKey = :scopeKey
             order by requirement.requirementKey asc
            """)
    List<AnalysisJobItemView> findViewsByJobIdAndProjectIdAndScopeKey(
            @Param("jobId") String jobId, @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    List<RequirementAnalysisJobItem>
            findByJobIdAndProjectIdAndScopeKeyOrderByRequirementRequirementKeyAsc(
                    String jobId, Long projectId, String scopeKey);

    /** Loads the complete self-contained worker payload without per-item lazy selects. */
    @EntityGraph(attributePaths = {"requirement", "requirementVersion"})
    List<RequirementAnalysisJobItem>
            findByJobIdAndProjectIdAndScopeKeyAndStatusOrderByRequirementRequirementKeyAsc(
                    String jobId, Long projectId, String scopeKey, AnalysisStatus status);

    List<RequirementAnalysisJobItem>
            findByJobIdAndProjectIdAndScopeKeyAndStatusAndStartedAtBeforeOrderByRequirementRequirementKeyAsc(
                    String jobId,
                    Long projectId,
                    String scopeKey,
                    AnalysisStatus status,
                    Instant startedBefore);

    Optional<RequirementAnalysisJobItem> findByIdAndJobIdAndProjectIdAndScopeKey(
            Long id, String jobId, Long projectId, String scopeKey);

    /** Read eligibility from a coherent work identity without loading result or requirement-text LOBs. */
    @Query("""
            select new com.taxonomy.portfolio.repository.AnalysisContinuationReadRow(
                item.id, item.jobId, item.projectId, item.scopeKey,
                item.requirementId, item.requirementVersionId, item.status, item.snapshotId,
                job.status, job.provider, job.idempotencyKey, requirement.currentVersionId,
                snapshot.id, snapshot.jobId, snapshot.requirementId, snapshot.requirementVersionId)
              from RequirementAnalysisJobItem item
              join item.job job
              join item.requirement requirement
              left join RequirementAnalysisSnapshot snapshot
                on snapshot.id = item.snapshotId
               and snapshot.projectId = item.projectId and snapshot.scopeKey = item.scopeKey
             where item.id = :itemId and item.jobId = :jobId
               and item.projectId = :projectId and item.scopeKey = :scopeKey
            """)
    Optional<AnalysisContinuationReadRow> findContinuationReadRow(
            @Param("itemId") Long itemId, @Param("jobId") String jobId,
            @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    /**
     * Serializes claim finalization against exact-tenant recovery updates. The
     * row lock is held while deferred hypotheses and the immutable snapshot are
     * persisted, so an expired-worker reset cannot race between validation and
     * externally visible hypothesis persistence.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select item
              from RequirementAnalysisJobItem item
             where item.id = :itemId
               and item.jobId = :jobId
               and item.projectId = :projectId
               and item.scopeKey = :scopeKey
            """)
    Optional<RequirementAnalysisJobItem> findClaimForUpdate(
            @Param("itemId") Long itemId,
            @Param("jobId") String jobId,
            @Param("projectId") Long projectId,
            @Param("scopeKey") String scopeKey);

    /** An expired generation must not lock or hydrate the new worker's item and job. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select item from RequirementAnalysisJobItem item
             where item.id = :itemId and item.jobId = :jobId
               and item.projectId = :projectId and item.scopeKey = :scopeKey
               and item.attempt = :attempt
            """)
    Optional<RequirementAnalysisJobItem> findClaimGenerationForUpdate(
            @Param("itemId") Long itemId, @Param("jobId") String jobId,
            @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey,
            @Param("attempt") int attempt);

    boolean existsByIdAndJobIdAndProjectIdAndScopeKey(
            Long itemId, String jobId, Long projectId, String scopeKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select new com.taxonomy.portfolio.repository.AnalysisItemClaimRow(
                item.id, item.requirementId, item.requirementVersionId, item.status, item.snapshotId, item.attempt)
              from RequirementAnalysisJobItem item
             where item.id = :itemId and item.jobId = :jobId
               and item.projectId = :projectId and item.scopeKey = :scopeKey
            """)
    Optional<AnalysisItemClaimRow> findPromotionClaimForUpdate(
            @Param("itemId") Long itemId, @Param("jobId") String jobId,
            @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    @Query("""
            select job.status from RequirementAnalysisJobItem item join item.job job
             where item.id = :itemId and item.jobId = :jobId
               and item.projectId = :projectId and item.scopeKey = :scopeKey
            """)
    Optional<AnalysisStatus> findJobStatusForItem(
            @Param("itemId") Long itemId, @Param("jobId") String jobId,
            @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    Optional<RequirementAnalysisJobItem>
            findByJobIdAndProjectIdAndScopeKeyAndRequirementId(
                    String jobId, Long projectId, String scopeKey, Long requirementId);

    /**
     * Atomically claims a pending item or records that its frozen input could not be read. The full
     * identity predicate is the concurrency and authorization boundary.
     */
    @Modifying
    @Query("""
            update RequirementAnalysisJobItem item
               set item.status = :nextStatus,
                   item.startedAt = :startedAt,
                   item.completedAt = :completedAt,
                   item.errorMessage = :errorMessage,
                   item.rowVersion = item.rowVersion + 1
             where item.id = :itemId
               and item.jobId = :jobId
               and item.projectId = :projectId
               and item.scopeKey = :scopeKey
               and item.status = :pendingStatus
            """)
    int transitionPending(@Param("itemId") Long itemId,
                     @Param("jobId") String jobId,
                     @Param("projectId") Long projectId,
                     @Param("scopeKey") String scopeKey,
                     @Param("pendingStatus") AnalysisStatus pendingStatus,
                     @Param("nextStatus") AnalysisStatus nextStatus,
                     @Param("startedAt") Instant startedAt,
                     @Param("completedAt") Instant completedAt,
                     @Param("errorMessage") String errorMessage);

    /** Atomically prepares one exact-tenant failed item for another attempt. */
    @Modifying
    @Query("""
            update RequirementAnalysisJobItem item
               set item.status = :pendingStatus,
                   item.snapshotId = null,
                   item.errorMessage = null,
                   item.startedAt = null,
                   item.completedAt = null,
                   item.attempt = item.attempt + 1,
                   item.rowVersion = item.rowVersion + 1
             where item.id = :itemId
               and item.jobId = :jobId
               and item.projectId = :projectId
               and item.scopeKey = :scopeKey
               and item.requirementVersionId = :requirementVersionId
               and item.status = :failedStatus
            """)
    int resetFailed(@Param("itemId") Long itemId,
                    @Param("jobId") String jobId,
                    @Param("projectId") Long projectId,
                    @Param("scopeKey") String scopeKey,
                    @Param("failedStatus") AnalysisStatus failedStatus,
                    @Param("pendingStatus") AnalysisStatus pendingStatus,
                    @Param("requirementVersionId") Long requirementVersionId);

    /**
     * Atomically recovers a RUNNING item only when its exact-tenant claim is
     * still expired at update time. Competing retry requests cannot reset it twice.
     */
    @Modifying
    @Query("""
            update RequirementAnalysisJobItem item
               set item.status = :pendingStatus,
                   item.snapshotId = null,
                   item.errorMessage = null,
                   item.startedAt = null,
                   item.completedAt = null,
                   item.attempt = item.attempt + 1,
                   item.rowVersion = item.rowVersion + 1
             where item.id = :itemId
               and item.jobId = :jobId
               and item.projectId = :projectId
               and item.scopeKey = :scopeKey
               and item.requirementVersionId = :requirementVersionId
               and item.status = :runningStatus
               and item.startedAt < :staleBefore
            """)
    int resetExpiredRunning(@Param("itemId") Long itemId,
                            @Param("jobId") String jobId,
                            @Param("projectId") Long projectId,
                            @Param("scopeKey") String scopeKey,
                            @Param("runningStatus") AnalysisStatus runningStatus,
                            @Param("pendingStatus") AnalysisStatus pendingStatus,
                            @Param("staleBefore") Instant staleBefore,
                            @Param("requirementVersionId") Long requirementVersionId);

    /** Compatibility signatures retained while all callers migrate. */
    @Deprecated(forRemoval = false)
    List<RequirementAnalysisJobItem> findByJobIdOrderByRequirementRequirementKeyAsc(String jobId);

    @Deprecated(forRemoval = false)
    List<RequirementAnalysisJobItem> findByJobIdAndStatusOrderByRequirementRequirementKeyAsc(
            String jobId, AnalysisStatus status);

    @Deprecated(forRemoval = false)
    List<RequirementAnalysisJobItem>
            findByJobIdAndStatusAndStartedAtBeforeOrderByRequirementRequirementKeyAsc(
                    String jobId, AnalysisStatus status, Instant startedBefore);

    @Deprecated(forRemoval = false)
    Optional<RequirementAnalysisJobItem> findByJobIdAndRequirementId(
            String jobId, Long requirementId);
}
