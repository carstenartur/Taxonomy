package com.taxonomy.portfolio.repository;

import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotSummary;
import com.taxonomy.portfolio.model.RequirementAnalysisSnapshot;
import com.taxonomy.portfolio.model.SnapshotReference;
import com.taxonomy.portfolio.payload.PortfolioAnalysisPayloads;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.QueryHints;

public interface RequirementAnalysisSnapshotRepository
        extends JpaRepository<RequirementAnalysisSnapshot, String> {

    @Query("""
            select new com.taxonomy.portfolio.repository.SelectedSnapshotVersion(
                snapshot.id, snapshot.requirementId, snapshot.requirementVersionId, snapshot.createdAt, snapshot.status)
            from RequirementAnalysisSnapshot snapshot
            where snapshot.projectId = :projectId and snapshot.scopeKey = :scopeKey and snapshot.id in :ids
            """)
    List<SelectedSnapshotVersion> findSelectedVersions(@Param("projectId") Long projectId,
            @Param("scopeKey") String scopeKey, @Param("ids") Set<String> ids);

    @Query("""
            select new com.taxonomy.portfolio.repository.AnalysisSnapshotReadRow(
                snapshot.id, snapshot.projectId, snapshot.requirementId, requirement.requirementKey,
                snapshot.requirementVersionId, analyzedVersion.versionNumber, snapshot.jobId,
                snapshot.status, snapshot.provider, snapshot.modelName, snapshot.taxonomyFingerprint,
                snapshot.promptFingerprint, snapshot.workspaceId, snapshot.branchName, snapshot.commitSha,
                snapshot.createdAt, snapshot.durationMs, snapshot.warningCount, snapshot.errorMessage, snapshot.createdBy,
                snapshot.analysisPayload, snapshot.gapAnalysisPayload, snapshot.patternDetectionPayload,
                snapshot.recommendationPayload)
              from RequirementAnalysisSnapshot snapshot
              join snapshot.requirement requirement
              join snapshot.requirementVersion analyzedVersion
             where snapshot.id = :id and snapshot.projectId = :projectId and snapshot.scopeKey = :scopeKey
            """)
    Optional<AnalysisSnapshotReadRow> findReadRowByIdAndProjectIdAndScopeKey(
            @Param("id") String id, @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    @Query("""
            select new com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary(
                snapshot.id, snapshot.projectId, snapshot.requirementId, requirement.requirementKey,
                snapshot.requirementVersionId, analyzedVersion.versionNumber, snapshot.jobId,
                snapshot.status, snapshot.provider, snapshot.modelName, snapshot.taxonomyFingerprint,
                snapshot.promptFingerprint, snapshot.workspaceId, snapshot.branchName, snapshot.commitSha,
                snapshot.createdAt, snapshot.durationMs, snapshot.warningCount, snapshot.errorMessage, snapshot.createdBy)
              from RequirementAnalysisSnapshot snapshot
              join snapshot.requirement requirement
              join snapshot.requirementVersion analyzedVersion
             where snapshot.id = :id and snapshot.projectId = :projectId and snapshot.scopeKey = :scopeKey
            """)
    Optional<SnapshotSummary> findSummaryByIdAndProjectIdAndScopeKey(
            @Param("id") String id, @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    @Query("""
            select reference from SnapshotReference reference
             where reference.id = :id and reference.projectId = :projectId and reference.scopeKey = :scopeKey
            """)
    Optional<SnapshotReference> findReferenceByIdAndProjectIdAndScopeKey(
            @Param("id") String id, @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    @Query("""
            select new com.taxonomy.portfolio.repository.AnalysisSnapshotIdentityRow(
                snapshot.id, snapshot.requirementId, snapshot.requirementVersionId)
              from RequirementAnalysisSnapshot snapshot
             where snapshot.id = :id and snapshot.projectId = :projectId and snapshot.scopeKey = :scopeKey
            """)
    Optional<AnalysisSnapshotIdentityRow> findIdentityByIdAndProjectIdAndScopeKey(
            @Param("id") String id, @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    /** The immutable analysis JSON, bound to the complete work identity checked by continuation eligibility. */
    default List<String> findAnalysisPayloadForContinuation(String snapshotId, String jobId, Long requirementId,
            Long requirementVersionId, Long projectId, String scopeKey) {
        List<String> stored = findStoredAnalysisPayloadForContinuation(
                snapshotId, jobId, requirementId, requirementVersionId, projectId, scopeKey);
        List<String> plain = new ArrayList<>(stored.size());
        for (String payload : stored) plain.add(PortfolioAnalysisPayloads.plain(payload));
        return plain;
    }

    /** Storage-only projection. Its values may contain encoded frames. */
    @Query("""
            select snapshot.analysisPayload
              from RequirementAnalysisSnapshot snapshot
             where snapshot.id = :snapshotId and snapshot.jobId = :jobId
               and snapshot.requirementId = :requirementId and snapshot.requirementVersionId = :requirementVersionId
               and snapshot.projectId = :projectId and snapshot.scopeKey = :scopeKey
            """)
    List<String> findStoredAnalysisPayloadForContinuation(
            @Param("snapshotId") String snapshotId, @Param("jobId") String jobId,
            @Param("requirementId") Long requirementId, @Param("requirementVersionId") Long requirementVersionId,
            @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    /** A history entry needs provenance and status, without loading any of the four result payloads. */
    @Query("""
            select new com.taxonomy.portfolio.dto.PortfolioDtos$SnapshotSummary(
                snapshot.id, snapshot.projectId, snapshot.requirementId, requirement.requirementKey,
                snapshot.requirementVersionId, analyzedVersion.versionNumber, snapshot.jobId,
                snapshot.status, snapshot.provider, snapshot.modelName, snapshot.taxonomyFingerprint,
                snapshot.promptFingerprint, snapshot.workspaceId, snapshot.branchName, snapshot.commitSha,
                snapshot.createdAt, snapshot.durationMs, snapshot.warningCount, snapshot.errorMessage, snapshot.createdBy)
              from RequirementAnalysisSnapshot snapshot
              join snapshot.requirement requirement
              join snapshot.requirementVersion analyzedVersion
             where snapshot.requirementId = :requirementId
               and snapshot.projectId = :projectId and snapshot.scopeKey = :scopeKey
             order by snapshot.createdAt desc
            """)
    List<SnapshotSummary> findSummariesByRequirementIdAndProjectIdAndScopeKey(
            @Param("requirementId") Long requirementId, @Param("projectId") Long projectId,
            @Param("scopeKey") String scopeKey);

    /** Serializes the first opening of the shared clarification form for this exact snapshot. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RequirementAnalysisSnapshot s where s.id = :id and s.projectId = :projectId and s.scopeKey = :scopeKey")
    Optional<RequirementAnalysisSnapshot> lockForClarifications(
            @Param("id") String id, @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey);

    Optional<RequirementAnalysisSnapshot> findByIdAndProjectIdAndScopeKey(
            String id, Long projectId, String scopeKey);

    List<RequirementAnalysisSnapshot>
            findByRequirementIdAndProjectIdAndScopeKeyOrderByCreatedAtDesc(
                    Long requirementId, Long projectId, String scopeKey);

    List<RequirementAnalysisSnapshot> findByProjectIdAndScopeKeyOrderByCreatedAtDesc(
            Long projectId, String scopeKey);

    @Query("""
            select new com.taxonomy.portfolio.repository.ProductGapSnapshotRow(s.id, s.requirementId,
                   r.requirementKey, s.requirementVersionId, v.versionNumber, s.taxonomyFingerprint, s.analysisPayload)
              from RequirementAnalysisSnapshot s join s.requirement r join s.requirementVersion v
             where s.projectId=:projectId and s.scopeKey=:scopeKey
               and s.requirementId=coalesce(:requirementId,s.requirementId) and s.status in :statuses
             order by r.requirementKey, v.versionNumber, s.createdAt, s.id
            """)
    @QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "16"))
    Stream<ProductGapSnapshotRow> streamProductGapEvidence(
            @Param("projectId") Long projectId, @Param("scopeKey") String scopeKey,
            @Param("requirementId") Long requirementId,
            @Param("statuses") Set<AnalysisStatus> statuses);

    /** Compatibility signatures retained while all callers migrate. */
    @Deprecated(forRemoval = false)
    Optional<RequirementAnalysisSnapshot> findByIdAndProjectId(String id, Long projectId);

    @Deprecated(forRemoval = false)
    List<RequirementAnalysisSnapshot> findByRequirementIdOrderByCreatedAtDesc(Long requirementId);

    @Deprecated(forRemoval = false)
    List<RequirementAnalysisSnapshot> findByProjectIdOrderByCreatedAtDesc(Long projectId);
}
