package com.taxonomy.portfolio.workbench;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.ast.DocumentAst;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.ExternalVerification;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.RecordExternalVerification;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.RequirementVersion;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.VerificationFreshness;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.VerificationOutcome;
import com.taxonomy.portfolio.workbench.SourceCoverageManifest.VerificationStaleness;
import com.taxonomy.workspace.service.WorkspaceVerificationLedger.Entry;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Versioned payload and applicability rules for a result declared from outside Taxonomy. */
record ExternalVerificationEvidence(int schemaVersion, String snapshotId, Long requirementVersionId,
                                    int requirementVersionNumber, String requirementSha256, String semanticRequirementId,
                                    String modelId, String allocationSha256, VerificationOutcome outcome,
                                    String tool, String evidenceReference) {
    private static final TaxDslSerializer SERIALIZER = new TaxDslSerializer();

    ExternalVerificationEvidence {
        if (schemaVersion != 1 || snapshotId == null || requirementVersionId == null || requirementVersionId <= 0
                || requirementVersionNumber <= 0 || !digest(requirementSha256) || semanticRequirementId == null
                || !digest(allocationSha256) || outcome == null) {
            throw new IllegalArgumentException("Invalid external verification evidence");
        }
        modelId = modelId(modelId);
        tool = required(tool, "tool", 160);
        evidenceReference = required(evidenceReference, "evidenceReference", 1000);
    }

    static ExternalVerificationEvidence capture(RecordExternalVerification request, String snapshot,
                                                 RequirementVersion requirement, Map<String, BlockAst> blocks) {
        if (request.outcome() == null) throw PortfolioException.validation("outcome is required");
        String model = modelId(request.modelId());
        String hash = fingerprint(blocks, requirement.semanticRequirementId(), model);
        if (hash == null) throw PortfolioException.conflict("The model ID must be allocated to the exact requirement at this checkpoint");
        return new ExternalVerificationEvidence(1, snapshot, requirement.versionId(), requirement.versionNumber(),
                requirement.contentSha256(), requirement.semanticRequirementId(), model, hash, request.outcome(),
                request.tool(), request.evidenceReference());
    }

    ExternalVerification at(Entry entry, RequirementVersion requirement, Map<String, BlockAst> blocks) {
        var stale = staleness(requirement, blocks);
        return new ExternalVerification(entry.id(), entry.checkpoint(), snapshotId, requirementVersionId,
                requirementVersionNumber, requirementSha256, semanticRequirementId, modelId, allocationSha256, outcome,
                tool, evidenceReference, entry.actor(), entry.recordedAt(),
                stale == null ? VerificationFreshness.CURRENT : VerificationFreshness.STALE, stale);
    }

    private VerificationStaleness staleness(RequirementVersion requirement, Map<String, BlockAst> blocks) {
        // The business version and its content survive database ID remapping on a full history restore.
        if (requirementVersionNumber != requirement.versionNumber()
                || !requirementSha256.equals(requirement.contentSha256())
                || !Objects.equals(semanticRequirementId, requirement.semanticRequirementId())) {
            return VerificationStaleness.REQUIREMENT_VERSION_CHANGED;
        }
        String hash = fingerprint(blocks, semanticRequirementId, modelId);
        if (hash == null) return VerificationStaleness.MODEL_ALLOCATION_MISSING;
        return allocationSha256.equals(hash) ? null : VerificationStaleness.MODEL_ALLOCATION_CHANGED;
    }

    private static String fingerprint(Map<String, BlockAst> blocks, String requirement, String model) {
        BlockAst element = blocks.get("element:" + model);
        BlockAst mapping = blocks.get("mapping:" + requirement + " -> " + model);
        if (element == null || mapping == null) return null;
        // Canonical blocks omit comments, spacing and every unrelated model or view.
        return StableIdentityHash.sha256(SERIALIZER.serialize(new DocumentAst(null, List.of(element, mapping))));
    }

    private static boolean digest(String value) { return value != null && value.matches("[0-9a-f]{64}"); }

    private static String modelId(String value) {
        String normalized = required(value, "modelId", 200);
        if (!normalized.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,199}")) {
            throw PortfolioException.validation("modelId must be an exact semantic element ID");
        }
        return normalized;
    }

    private static String required(String value, String field, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum || value.chars().anyMatch(Character::isISOControl)) {
            throw PortfolioException.validation(field + " must contain 1 to " + maximum + " characters without control characters");
        }
        return value.strip();
    }
}
