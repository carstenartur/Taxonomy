package com.taxonomy.portfolio.reformulation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
public interface ReformulationRevisionRepository extends JpaRepository<ReformulationRevision,String> {
    Optional<ReformulationRevision> findByProposalIdAndNumberAndScopeKey(String proposalId,long number,String scopeKey);
    @Query("select r.payload from ReformulationRevision r where r.proposalId=:proposalId and r.number=:number and r.scopeKey=:scopeKey")
    Optional<String> findPayloadByProposalIdAndNumberAndScopeKey(String proposalId, long number, String scopeKey);
}
