package com.taxonomy.relations.repository;

import com.taxonomy.model.RelationType;
import com.taxonomy.relations.model.RelationDecisionProjection;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Exact repository/workspace/branch access to rebuildable relation projections. */
@Repository
public interface RelationDecisionProjectionRepository
        extends JpaRepository<RelationDecisionProjection, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT projection
            FROM RelationDecisionProjection projection
            WHERE projection.repositoryId = :repositoryId
              AND projection.workspaceScopeKey = :workspaceScopeKey
              AND projection.branch = :branch
              AND projection.sourceCode = :sourceCode
              AND projection.relationType = :relationType
              AND projection.targetCode = :targetCode
            """)
    Optional<RelationDecisionProjection> findExactForUpdate(
            @Param("repositoryId") String repositoryId,
            @Param("workspaceScopeKey") String workspaceScopeKey,
            @Param("branch") String branch,
            @Param("sourceCode") String sourceCode,
            @Param("relationType") RelationType relationType,
            @Param("targetCode") String targetCode);

    List<RelationDecisionProjection>
            findByRepositoryIdAndWorkspaceScopeKeyAndBranchOrderBySourceCodeAscRelationTypeAscTargetCodeAsc(
                    String repositoryId,
                    String workspaceScopeKey,
                    String branch);

    long countByRepositoryIdAndWorkspaceScopeKeyAndBranch(
            String repositoryId,
            String workspaceScopeKey,
            String branch);

    interface BranchCounts {
        long getTotalCount();
        long getValidCount();
        long getAdjacentCount();
    }

    /**
     * Validate the entire checkpoint in one scalar result, including rows outside
     * the requested neighborhood. A matching count alone cannot detect tombstones
     * or decisions from a different commit.
     */
    @Query("""
            SELECT COUNT(r) AS totalCount,
                   COALESCE(SUM(CASE WHEN r.relationPresent = TRUE
                         AND r.authoritativeCommitId = :commit
                         AND ((r.workspaceId IS NULL AND :central = TRUE) OR r.workspaceId = :workspaceId)
                         AND LENGTH(TRIM(r.causationId)) > 0
                       THEN 1L ELSE 0L END), 0L) AS validCount,
                   COALESCE(SUM(CASE WHEN r.sourceCode IN (:codes) OR r.targetCode IN (:codes)
                       THEN 1L ELSE 0L END), 0L) AS adjacentCount
            FROM RelationDecisionProjection r
            WHERE r.repositoryId = :repositoryId AND r.workspaceScopeKey = :workspaceScopeKey
              AND r.branch = :branch
            """)
    BranchCounts countNeighborhood(
            @Param("repositoryId") String repositoryId,
            @Param("workspaceScopeKey") String workspaceScopeKey,
            @Param("branch") String branch,
            @Param("central") boolean central,
            @Param("workspaceId") String workspaceId,
            @Param("commit") String commit,
            @Param("codes") Set<String> codes);

    @Query("""
            SELECT r FROM RelationDecisionProjection r
            WHERE r.repositoryId = :repositoryId AND r.workspaceScopeKey = :workspaceScopeKey
              AND r.branch = :branch AND (r.sourceCode IN (:codes) OR r.targetCode IN (:codes))
            ORDER BY r.sourceCode, r.relationType, r.targetCode
            """)
    List<RelationDecisionProjection> findAdjacent(
            @Param("repositoryId") String repositoryId,
            @Param("workspaceScopeKey") String workspaceScopeKey,
            @Param("branch") String branch,
            @Param("codes") Set<String> codes,
            Pageable page);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            DELETE FROM RelationDecisionProjection projection
            WHERE projection.repositoryId = :repositoryId
              AND projection.workspaceScopeKey = :workspaceScopeKey
              AND projection.branch = :branch
            """)
    int deleteExactBranch(
            @Param("repositoryId") String repositoryId,
            @Param("workspaceScopeKey") String workspaceScopeKey,
            @Param("branch") String branch);
}
