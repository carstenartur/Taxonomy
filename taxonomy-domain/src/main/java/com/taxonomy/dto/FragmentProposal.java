package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.reformulation.Statement.SourceSpan;

/**
 * Frozen proposal lineage. A role proves the wording that selected a candidate.
 * A prepared hypothesis retains the separate, still unverified design assumptions.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FragmentProposal(String fragmentId, String version, String role, SourceSpan evidence,
                               String targetRole, SourceSpan targetEvidence,
                               PreparedRelationGraph.Hypothesis hypothesis) {
    public FragmentProposal {
        if (fragmentId == null || fragmentId.isBlank() || version == null || version.isBlank()
                || role == null || role.isBlank() || evidence == null)
            throw new IllegalArgumentException("A fragment proposal needs a versioned role and evidence");
        if ((hypothesis == null) != (targetRole == null) || (hypothesis == null) != (targetEvidence == null)
                || targetRole != null && targetRole.isBlank())
            throw new IllegalArgumentException("A proposed dependency must identify both roles and its hypothesis");
    }
}
