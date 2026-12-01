package com.taxonomy.portfolio.repository;

import com.taxonomy.portfolio.model.PortfolioAnalysisRecoveryReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PortfolioAnalysisRecoveryReceiptRepository extends JpaRepository<PortfolioAnalysisRecoveryReceipt, String> {
    Optional<PortfolioAnalysisRecoveryReceipt> findByIdAndJobIdAndProjectIdAndScopeKey(
            String id, String jobId, Long projectId, String scopeKey);
    List<PortfolioAnalysisRecoveryReceipt> findByJobIdAndProjectIdAndScopeKeyAndStateOrderByCreatedAtAsc(
            String jobId, Long projectId, String scopeKey, String state);
}
