package com.taxonomy.portfolio.reformulation;

import com.taxonomy.portfolio.reformulation.ReformulationDtos.Proposal;
import com.taxonomy.portfolio.reformulation.ReformulationDtos.Run;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.reformulation.ReformulationDocument;
import com.taxonomy.reformulation.ReconciliationBudgetFailure;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Short transactions fence every result by database-clock lease and monotonically increasing epoch. */
@Service
public class ReformulationRecoveryService {
    public record Dispatch(Long projectId, Long requirementId, String proposalId, String actor,
                           WorkspaceContext context, Run run, String endpointHash) {}
    public record Claim(Dispatch dispatch, String owner, long epoch) {}
    private final ReformulationService proposals;
    private final ReformulationControlReader controls;
    private final ReformulationCheckpointStore checkpoints;
    private final PortfolioJsonCodec json;
    private final Duration leaseDuration;
    private final int maxAttempts;
    @PersistenceContext private EntityManager em;

    public ReformulationRecoveryService(ReformulationService proposals, ReformulationControlReader controls,
            ReformulationCheckpointStore checkpoints, PortfolioJsonCodec json,
            @Value("${reformulation.recovery.lease-ms:120000}") long leaseMillis,
            @Value("${reformulation.recovery.max-attempts:3}") int maxAttempts) {
        if (leaseMillis < 1000 || maxAttempts < 1 || maxAttempts > 100)
            throw new IllegalArgumentException("Invalid reformulation recovery limits");
        this.proposals = proposals; this.controls = controls;
        this.checkpoints = checkpoints; this.json = json;
        this.leaseDuration = Duration.ofMillis(leaseMillis); this.maxAttempts = maxAttempts;
    }

    /** No crash window between recording the user run and making it recoverable. */
    @Transactional
    public Dispatch enqueue(Long projectId, Long requirementId, String proposalId, long revision,
            String provider, String model, String promptVersion, String schemaVersion, String prompt,
            Map<String,String> reconciliation, String endpointHash, String actor, WorkspaceContext context) {
        return enqueue(projectId, requirementId, proposalId, revision, provider, model, promptVersion, schemaVersion,
                prompt, reconciliation, endpointHash, actor, context, null);
    }

    @Transactional
    public Dispatch enqueue(Long projectId, Long requirementId, String proposalId, long revision,
            String provider, String model, String promptVersion, String schemaVersion, String prompt,
            Map<String,String> reconciliation, String endpointHash, String actor, WorkspaceContext context,
            com.taxonomy.extension.api.plugin.PluginInvocation providerBinding) {
        var run = proposals.beginRun(projectId, requirementId, proposalId, revision, provider, model,
                promptVersion, schemaVersion, prompt, reconciliation, actor, context, providerBinding);
        var dispatch = new Dispatch(projectId, requirementId, proposalId, run.actor(), context, run, endpointHash);
        em.persist(new ReformulationRecoveryLease(run.id(), json.write(dispatch)));
        return dispatch;
    }

    /** Internal scheduler only; no global job list is exposed to the HTTP layer. */
    @Transactional(readOnly = true)
    public List<Dispatch> due(int limit) { return dueAfter(limit, ""); }

    @Transactional(readOnly = true)
    public List<Dispatch> dueAfter(int limit, String afterId) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid recovery page size");
        return em.createQuery("""
                select l.dispatchPayload from ReformulationRecoveryLease l
                where l.active = true and l.runId > :afterId and (l.leaseUntil is null or l.leaseUntil <= current_timestamp)
                order by l.runId
                """, String.class).setParameter("afterId", afterId).setMaxResults(limit).getResultList().stream()
                .map(value -> json.read(value, Dispatch.class)).toList();
    }

    @Transactional
    public Optional<Claim> claim(Dispatch d, String owner) {
        if (owner == null || owner.isBlank() || owner.length() > 36) throw new IllegalArgumentException("Invalid lease owner");
        var locked = lock(d); var row = locked.lease(); var run = locked.run();
        if (!row.active()) return Optional.empty();
        if (!active(run)) { row.retire(); return Optional.empty(); }
        Instant now = databaseTime(d.run().id());
        if (!row.available(now)) return Optional.empty();
        if (row.epoch() >= maxAttempts) {
            proposals.finishRun(d.projectId(), d.requirementId(), d.proposalId(), run.id(), null,
                    "RECOVERY_ATTEMPTS_EXHAUSTED", d.actor(), d.context());
            row.retire(); return Optional.empty();
        }
        if (run.status().equals("QUEUED"))
            proposals.running(d.projectId(), d.requirementId(), d.proposalId(), run.id(), d.actor(), d.context());
        row.claim(owner, now.plus(leaseDuration));
        return Optional.of(new Claim(d, owner, row.epoch()));
    }

    /**
     * Release a committed claim whose local delivery was retired before admission.
     * Scope, owner and epoch are checked under the usual DB locks: a stale delivery
     * cannot release its successor. The run remains recoverable, not failed, and
     * the fencing epoch and bounded-attempt policy are never reset.
     */
    @Transactional
    public boolean releaseUnadmitted(Claim token) {
        var locked = lock(token.dispatch());
        if (!valid(locked, token)) return false;
        locked.lease().releaseUnadmitted();
        return true;
    }

    /** Reads the exact requested revision, not a newer manual edit encountered after restart. */
    @Transactional(readOnly = true)
    public Proposal source(Dispatch d) {
        var p = proposals.get(d.projectId(), d.requirementId(), d.proposalId(), d.actor(), d.context());
        return new Proposal(p.id(), p.baseline(), p.creator(), p.createdAt(), p.status(),
                proposals.revision(d.projectId(), d.requirementId(), d.proposalId(), d.run().sourceRevision(), d.actor(), d.context()));
    }

    @Transactional
    public boolean heartbeat(Claim token) {
        var locked = lock(token.dispatch());
        if (!valid(locked, token)) return false;
        locked.lease().renew(databaseTime(token.dispatch().run().id()).plus(leaseDuration));
        return true;
    }
    @Transactional
    public Optional<String> checkpoint(Claim token, String kind, String fingerprint) {
        var locked = require(token);
        requireRunning(locked);
        return checkpoints.lookup(locked.proposal().id(), locked.proposal().scopeKey(), kind, fingerprint);
    }
    @Transactional
    public String completeCheckpoint(Claim token, String kind, String fingerprint, String payload) {
        var locked = require(token);
        requireRunning(locked);
        return checkpoints.complete(locked.proposal().id(), locked.proposal().scopeKey(), token.dispatch().run().id(),
                kind, fingerprint, payload);
    }
    @Transactional
    public boolean finish(Claim token, ReformulationDocument document, String failure) {
        return finish(token, document, failure, () -> true);
    }

    /**
     * Admit finalization only after acquiring authoritative DB locks. The caller's
     * nonblocking, one-shot permit serializes this decision with local retirement;
     * it is never evaluated while still waiting for those locks.
     */
    @Transactional
    public boolean finish(Claim token, ReformulationDocument document, String failure,
            java.util.function.BooleanSupplier admitFinalization) {
        return finish(token, document, failure, null, admitFinalization);
    }

    @Transactional
    public boolean finish(Claim token, ReformulationDocument document, String failure,
            ReconciliationBudgetFailure detail, java.util.function.BooleanSupplier admitFinalization) {
        java.util.Objects.requireNonNull(admitFinalization, "Finalization permit is required");
        var locked = lock(token.dispatch());
        if (!valid(locked, token) || !admitFinalization.getAsBoolean()) return false;
        var d = token.dispatch();
        proposals.finishRun(d.projectId(), d.requirementId(), d.proposalId(), d.run().id(), document, failure, d.actor(), d.context(), detail);
        locked.lease().retire(); return true;
    }

    /** Admission guard for run-owned side effects; joins the caller's short transaction. */
    @Transactional
    public void checkActive(Claim token) { require(token); }

    private Locked require(Claim token) {
        var locked = lock(token.dispatch());
        if (!valid(locked, token)) throw PortfolioException.conflict("REFORMULATION_LEASE_LOST");
        return locked;
    }
    private static void requireRunning(Locked locked) {
        if (!"RUNNING".equals(locked.run().status())) throw PortfolioException.conflict("REFORMULATION_RUN_NOT_ACTIVE");
    }
    private boolean valid(Locked locked, Claim token) {
        return active(locked.run()) && locked.lease().owns(token.owner(), token.epoch(), databaseTime(token.dispatch().run().id()));
    }
    private static boolean active(Run run) { return run.status().equals("RUNNING") || run.status().equals("QUEUED"); }
    private record Locked(ReformulationRecoveryLease lease, Run run, ReformulationControlReader.Identity proposal) {}
    private Locked lock(Dispatch d) {
        // Existing authorization and lock order: proposal, then run, then execution ownership.
        var proposal = controls.lock(d.projectId(), d.requirementId(), d.proposalId(), d.actor(), d.context());
        var run = controls.lockRun(proposal, d.run().id());
        var lease = em.find(ReformulationRecoveryLease.class, d.run().id(), LockModeType.PESSIMISTIC_WRITE);
        if (lease == null || !json.read(lease.payload(), Dispatch.class).equals(d))
            throw PortfolioException.conflict("REFORMULATION_DISPATCH_CHANGED");
        return new Locked(lease, run, proposal);
    }
    Instant databaseTime(String runId) {
        return em.unwrap(org.hibernate.Session.class).doReturningWork(connection -> {
            String product = connection.getMetaData().getDatabaseProductName();
            String sql = switch (product) {
                case "PostgreSQL" -> "select clock_timestamp()";
                case "Microsoft SQL Server" -> "select SYSDATETIMEOFFSET()";
                case "Oracle" -> "select SYSTIMESTAMP from dual";
                case "HSQL Database Engine" -> "values (CURRENT_TIMESTAMP)";
                default -> throw new java.sql.SQLException("Unsupported recovery clock database: " + product);
            };
            try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
                if (!result.next()) throw new java.sql.SQLException("Recovery database clock missing");
                // All four expressions return an offset-aware timestamp. Preserve that offset
                // when comparing leases or recording usage from instances in different JVM zones.
                return result.getObject(1, OffsetDateTime.class).toInstant();
            }
        });
    }
}
