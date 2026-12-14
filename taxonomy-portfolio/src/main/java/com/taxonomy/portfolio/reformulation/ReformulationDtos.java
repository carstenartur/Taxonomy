package com.taxonomy.portfolio.reformulation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.reformulation.*;
import java.time.Instant;
import com.taxonomy.extension.api.plugin.PluginInvocation;
import java.util.List;
public final class ReformulationDtos {
    private ReformulationDtos(){}
    public record CreateRequest(Long sourceVersionId, String snapshotId, String language, Boolean includeAnalysisQuestions,
                                Boolean includeArchitectureQuestions) {
        public CreateRequest(Long sourceVersionId, String snapshotId, String language, Boolean includeAnalysisQuestions) {
            this(sourceVersionId, snapshotId, language, includeAnalysisQuestions, false);
        }
        public boolean questionnaire() {
            return Boolean.TRUE.equals(includeAnalysisQuestions) || Boolean.TRUE.equals(includeArchitectureQuestions);
        }
        public CreateRequest(Long sourceVersionId, String snapshotId, String language) {
            this(sourceVersionId, snapshotId, language, false);
        }
    }
    public record SaveDraftRequest(String text,String rationale,AnswerRequest answer,String statementId,StatementRequest statement) {
        public SaveDraftRequest(String text,String rationale) {this(text,rationale,null,null,null);}
    }
    public record AnswerRequest(String questionId,String action,List<String> values,String otherText,String rationale) {}
    public record StatementRequest(String action,String text,String rationale) {}
    public record VariantRequest(String rationale) {}
    public record VariantOrigin(String proposalId,long revision) {}
    public record Revision(long number,Long predecessor,String text,List<Section> sections,List<Statement> statements,
            List<DecisionQuestion> questions,List<DecisionAnswer> answers,ValidationReport validation,
            String actor,Instant createdAt,String rationale,ReformulationImpact impact,VariantOrigin variantOrigin) {
        public Revision(long number,Long predecessor,String text,List<Section> sections,List<Statement> statements,
                List<DecisionQuestion> questions,List<DecisionAnswer> answers,ValidationReport validation,
                String actor,Instant createdAt,String rationale) {
            this(number,predecessor,text,sections,statements,questions,answers,validation,actor,createdAt,rationale,ReformulationImpact.empty(),null);
        }
        public Revision { impact=impact==null?ReformulationImpact.empty():impact; sections=List.copyOf(sections);statements=List.copyOf(statements);questions=List.copyOf(questions);answers=List.copyOf(answers); }
    }
    public record Run(String id,String proposalId,long sourceRevision,String status,String provider,String model,
            String promptVersion,String schemaVersion,String promptContent,String failureCode,Long resultRevision,ReformulationDocument candidate,
            String actor,Instant createdAt,java.util.Map<String,String> reconcileContext,PluginInvocation providerBinding,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            ReconciliationBudgetFailure budgetFailure) {
        public Run(String id,String proposalId,long sourceRevision,String status,String provider,String model,
                String promptVersion,String schemaVersion,String promptContent,String failureCode,Long resultRevision,ReformulationDocument candidate,
                String actor,Instant createdAt,java.util.Map<String,String> reconcileContext,PluginInvocation providerBinding) {
            this(id,proposalId,sourceRevision,status,provider,model,promptVersion,schemaVersion,promptContent,
                    failureCode,resultRevision,candidate,actor,createdAt,reconcileContext,providerBinding,null);
        }
        /** Legacy persisted built-in runs have no artifact binding. */
        public Run(String id,String proposalId,long sourceRevision,String status,String provider,String model,
                String promptVersion,String schemaVersion,String promptContent,String failureCode,Long resultRevision,ReformulationDocument candidate,
                String actor,Instant createdAt,java.util.Map<String,String> reconcileContext) {
            this(id,proposalId,sourceRevision,status,provider,model,promptVersion,schemaVersion,promptContent,
                    failureCode,resultRevision,candidate,actor,createdAt,reconcileContext,null);
        }
        public Run {reconcileContext=reconcileContext==null?java.util.Map.of():java.util.Map.copyOf(reconcileContext);}
    }
    public record Proposal(String id,ReformulationBaseline baseline,String creator,Instant createdAt,String status,Revision currentRevision) {}
    /** Observation envelope; immutable source archives are available through the existing detail endpoint. */
    public record ProposalStatus(ProposalSummary proposal, List<Run> runs) {
        public ProposalStatus { runs = List.copyOf(runs); }
    }
}
