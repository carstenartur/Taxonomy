package com.taxonomy.portfolio.reformulation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;

public interface ReformulationNodeCheckpointRepository extends JpaRepository<ReformulationNodeCheckpoint, String> {
    Optional<ReformulationNodeCheckpoint> findByIdAndProposalIdAndScopeKey(String id, String proposalId, String scopeKey);
    @Query("select c.resultPayload from ReformulationNodeCheckpoint c where c.id=:id and c.proposalId=:proposalId and c.scopeKey=:scopeKey")
    Optional<String> findPayloadByIdAndProposalIdAndScopeKey(String id, String proposalId, String scopeKey);
}
