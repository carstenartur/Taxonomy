package com.taxonomy.portfolio.reformulation;

import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Aggregate-internal storage. The caller holds the scoped proposal/run locks and active-run check. */
@Component
class ReformulationCheckpointStore {
    static final int MAX_RESULT_BYTES = 8 * 1024 * 1024;
    private final ReformulationNodeCheckpointRepository checkpoints;
    private final PortfolioJsonCodec json;

    ReformulationCheckpointStore(ReformulationNodeCheckpointRepository checkpoints, PortfolioJsonCodec json) {
        this.checkpoints = checkpoints; this.json = json;
    }
    Optional<String> lookup(ReformulationProposal proposal, String kind, String fingerprint) {
        validate(kind, fingerprint);
        return lookup(proposal.getId(), proposal.getScopeKey(), kind, fingerprint);
    }
    Optional<String> lookup(String proposalId, String scopeKey, String kind, String fingerprint) {
        validate(kind, fingerprint);
        return checkpoints.findPayloadByIdAndProposalIdAndScopeKey(key(proposalId, scopeKey, kind, fingerprint), proposalId, scopeKey);
    }
    String complete(ReformulationProposal proposal, String runId, String kind, String fingerprint, String payload) {
        validate(kind, fingerprint);
        validateResult(payload);
        return complete(proposal.getId(), proposal.getScopeKey(), runId, kind, fingerprint, payload);
    }
    String complete(String proposalId, String scopeKey, String runId, String kind, String fingerprint, String payload) {
        validate(kind, fingerprint);
        validateResult(payload);
        var previous = lookup(proposalId, scopeKey, kind, fingerprint);
        if (previous.isPresent()) return previous.get();
        checkpoints.saveAndFlush(new ReformulationNodeCheckpoint(key(proposalId, scopeKey, kind, fingerprint), proposalId, scopeKey,
                runId, kind, fingerprint, payload, Instant.now()));
        return payload;
    }
    private String key(String proposalId, String scopeKey, String kind, String fingerprint) {
        return StableIdentityHash.sha256(json.write(List.of(scopeKey, proposalId, kind, fingerprint)));
    }
    private static void validateResult(String payload) {
        if (payload == null || payload.isBlank() || payload.getBytes(StandardCharsets.UTF_8).length > MAX_RESULT_BYTES)
            throw PortfolioException.validation("CHECKPOINT_RESULT_TOO_LARGE_OR_EMPTY");
    }
    private static void validate(String kind, String fingerprint) {
        if (kind == null || !Set.of("NODE", "RECONCILE", "REWORD", "NODE_GROUP", "NODE_AGGREGATE").contains(kind)
                || fingerprint == null || !fingerprint.matches("[0-9a-f]{64}"))
            throw PortfolioException.validation("Invalid reformulation checkpoint identity");
    }
}
