package com.taxonomy.analysis.recovery;

import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.service.RootAssessmentEvidence;
import com.taxonomy.architecture.service.AnalysisCopilotService;
import com.taxonomy.dto.*;
import com.taxonomy.exchange.backup.PortableJsonPayloads;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.*;

/** Short transactions around checkpoints. Provider I/O is never executed under a database lock. */
@Service
public class AnalysisContinuationStore {
    private static final int MAX_CALLS = 4096;
    private static final int MAX_QUESTIONS = 16_384;
    private static final int MAX_QUESTION_CHARACTERS = 2_000_000;
    private static final long MAX_RUN_CHARACTERS = 24_000_000;
    // The existing stored result quota is unchanged. Expansion is independently bounded
    // to the existing continuation archive document quota, including duplicate view evidence.
    static final int MAX_RESULT_CHARACTERS = 24_000_000;
    private static final String RUNTIME_PROPERTY = "taxonomy.analysis.runtime.maximum-duration-seconds";
    private static final long DEFAULT_RUNTIME_SECONDS = 1800L;
    private static final long SETTLEMENT_GRACE_MILLIS = 5 * 60 * 1000L;
    private static final long LOCAL_LEASE_MILLIS = 120_000L;
    private final EntityManager em;
    private final ObjectMapper mapper;
    private final AnalysisCheckpointPayloadCodec payloads;
    private final long claimMillis;

    @Autowired
    public AnalysisContinuationStore(EntityManager em, ObjectMapper mapper, Environment environment) {
        this(em, mapper, environment.getProperty(RUNTIME_PROPERTY, Long.class, DEFAULT_RUNTIME_SECONDS));
    }

    public AnalysisContinuationStore(EntityManager em, ObjectMapper mapper) {
        this(em, mapper, DEFAULT_RUNTIME_SECONDS);
    }

    private AnalysisContinuationStore(EntityManager em, ObjectMapper mapper, long maximumDurationSeconds) {
        if (maximumDurationSeconds < 1
                || maximumDurationSeconds > (Long.MAX_VALUE - SETTLEMENT_GRACE_MILLIS) / 1000L) {
            throw new IllegalArgumentException(RUNTIME_PROPERTY + " must be a positive, representable duration");
        }
        this.em = em; this.mapper = mapper; this.payloads = new AnalysisCheckpointPayloadCodec(mapper);
        // The runtime guard owns the work deadline. Retain the existing five-minute
        // settlement window after that configured limit, rather than assuming 30 minutes.
        // This is the hard deadline. A local heartbeat can renew execution authority only within it.
        this.claimMillis = maximumDurationSeconds * 1000L + SETTLEMENT_GRACE_MILLIS;
    }
    public record Claim(String id, String token, AnalysisResult completedResult, RelationSearchReport previousRelations,
                        AnalysisResult retainedAnalysis, boolean renewable, boolean firstClaim, com.taxonomy.dto.FunctionalDesign previousFunctionalDesign) {
        public Claim(String id, String token, AnalysisResult completedResult, RelationSearchReport previousRelations,
                     AnalysisResult retainedAnalysis, boolean renewable, boolean firstClaim) {
            this(id, token, completedResult, previousRelations, retainedAnalysis, renewable, firstClaim, null);
        }
        public Claim(String id, String token, AnalysisResult completedResult, RelationSearchReport previousRelations,
                     AnalysisResult retainedAnalysis, boolean renewable) {
            this(id, token, completedResult, previousRelations, retainedAnalysis, renewable, false);
        }
        public Claim(String id, String token, AnalysisResult completedResult, RelationSearchReport previousRelations,
                     AnalysisResult retainedAnalysis) {
            this(id, token, completedResult, previousRelations, retainedAnalysis, false);
        }
        public Claim(String id, String token, AnalysisResult completedResult, RelationSearchReport previousRelations) {
            this(id, token, completedResult, previousRelations, null);
        }
        public Claim(String id, String token, AnalysisResult completedResult) { this(id, token, completedResult, null); }
    }
    /** An expired or superseded local worker cannot publish a result or fail its portfolio item. */
    public static final class LocalClaimLost extends ResponseStatusException {
        private LocalClaimLost() { super(HttpStatus.CONFLICT, "Operation no longer owns its local execution claim"); }
    }
    public record Snapshot(AnalysisRecoveryView recovery, AnalysisResult result, AnalysisRequest request,
                           String clusterOperationId, String progressOperationId) {
        public Snapshot(AnalysisRecoveryView recovery, AnalysisResult result, AnalysisRequest request, String clusterOperationId) {
            this(recovery, result, request, clusterOperationId, null);
        }
        public Snapshot(AnalysisRecoveryView recovery, AnalysisResult result, AnalysisRequest request) { this(recovery, result, request, null); }
    }

    /** Immutable admitted input; reading it neither resumes nor changes an existing run. */
    @Transactional(readOnly = true)
    public Optional<AnalysisRequest> originalRequest(String id, WorkspaceContext scope) {
        requireScope(scope);
        var rows = em.createQuery("select r.username, r.workspaceId, r.branchName, r.repositoryId, r.requestJson "
                        + "from AnalysisContinuationRun r where r.id=:id", Object[].class)
                .setParameter("id", requireId(id)).getResultList();
        if (rows.isEmpty()) return Optional.empty();
        Object[] row = rows.getFirst();
        authorize((String) row[0], (String) row[1], (String) row[2], (String) row[3], scope);
        return Optional.of(mapper.readValue((String) row[4], AnalysisRequest.class));
    }

    @Transactional
    public Claim begin(AnalysisRequest request, WorkspaceContext scope, String signature, List<TaxonomyNodeDto> tree) {
        return begin(request, scope, signature, tree, false, null);
    }

    /** Entry for local executions that are watched by the application heartbeat. */
    @Transactional
    public Claim beginLocal(AnalysisRequest request, WorkspaceContext scope, String signature, List<TaxonomyNodeDto> tree) {
        return begin(request, scope, signature, tree, true, null);
    }

    /** Journal selection and the worker claim commit together, before the first provider call. */
    @Transactional
    public Claim beginInteractive(AnalysisRequest request, WorkspaceContext scope, String signature,
                                  List<TaxonomyNodeDto> tree, boolean local, String operationId) {
        return begin(request, scope, signature, tree, local, requireId(operationId));
    }

    private Claim begin(AnalysisRequest request, WorkspaceContext scope, String signature,
                        List<TaxonomyNodeDto> tree, boolean local, String interactiveOperationId) {
        requireScope(scope);
        String id = requireId(request.getContinuationId());
        var run = em.find(AnalysisContinuationRun.class, id, LockModeType.PESSIMISTIC_WRITE);
        String action = Objects.toString(request.getContinuationAction(), "START");
        boolean firstClaim = run == null;
        if (firstClaim) {
            if (!"START".equals(action)) throw conflict("The continuation no longer exists");
            run = new AnalysisContinuationRun();
            run.id = id; run.username = scope.username(); run.workspaceId = scope.workspaceId();
            run.repositoryId = scope.repositoryId(); run.branchName = scope.currentBranch();
            run.inputHash = signature; run.requestJson = mapper.writeValueAsString(request);
            run.state = "NEW";
            if (interactiveOperationId != null) run.interactiveStartedAt = databaseMillis();
            run.relationCallsSpent = 0;
            AnalysisResult retained = null;
            if (request.getTaxonomySourceContinuationId() != null) {
                var source = taxonomySource(request, scope, LockModeType.PESSIMISTIC_WRITE);
                requireNewExtension(signature, scope);
                retained = readResult(source);
                var original = mapper.readValue(source.requestJson, AnalysisRequest.class);
                requireTaxonomyAuthority(original, request, retained, tree);
                run.requestJson = mapper.writeValueAsString(request);
                em.persist(run);
                var reopened = copyTaxonomyQuestions(source, run, request, scope, retained);
                if (TaxonomyExtensionEvidence.noWork(source.state, original, request, retained, tree)) {
                    // A complete equivalent result has no new node or relation work. Keep its
                    // evidence addressable under the new receipt, without creating worker tasks.
                    copyRelationQuestions(source, run);
                    run.relationCallsSpent = source.relationCallsSpent;
                    var result = TaxonomyExtensionEvidence.completedCopy(mapper, retained, request);
                    run.state = "COMPLETED"; run.updatedAt = System.currentTimeMillis();
                    writeResult(run, result); em.flush();
                    result.setRecovery(view(run));
                    return new Claim(id, null, result);
                }
                retained = TaxonomyExtensionEvidence.seed(mapper, retained, request);
                TaxonomyExtensionEvidence.discardReopenedClarifications(retained, reopened);
            }
            if (request.getRelationSourceContinuationId() != null) {
                var source = relationSource(request, scope, LockModeType.PESSIMISTIC_WRITE);
                var duplicate = em.createQuery("select r.id from AnalysisContinuationRun r where r.inputHash=:hash and r.username=:owner and r.workspaceId=:workspace and r.state<>'CANCELLED'", String.class)
                        .setParameter("hash", signature).setParameter("owner", scope.username()).setParameter("workspace", scope.workspaceId())
                        .setMaxResults(1).getResultList();
                if (!duplicate.isEmpty()) throw conflict("This source revision already has a relations continuation: " + duplicate.getFirst());
                var original = mapper.readValue(source.requestJson, AnalysisRequest.class);
                retained = readResult(source);
                request.setRelationSourcePartial(!"SUCCESS".equals(retained.getStatus()) || retained.getAnalysisCoverage().hasOpenEvaluations());
                if (!Objects.equals(original.getBusinessText(), request.getBusinessText())
                        || !(Objects.equals(original.getProvider(), request.getProvider())
                            || Objects.equals(retained.getAnalysisProviderId(), request.getProvider()))
                        || original.getContinuationAuthority() != null
                        && !Objects.equals(original.getContinuationAuthority(), request.getContinuationAuthority())
                        || !Objects.equals(original.getAnalysisLanguage(), request.getAnalysisLanguage())
                        || !Objects.equals(original.getModelBinding(), request.getModelBinding())
                        || !Objects.equals(relationCandidateCohort(original, retained), request.getCandidateCohort())
                        || !Objects.equals(original.getMaxArchitectureNodes(), request.getMaxArchitectureNodes())
                        || !original.getAnalysisScope().taxonomyRoots().equals(request.getAnalysisScope().taxonomyRoots())
                        || !request.getAnalysisScope().includesRelations()
                        || !mapper.writeValueAsString(retained.getTree()).equals(mapper.writeValueAsString(tree)))
                    throw conflict("Relations extension differs from its retained source authority");
            }
            // Seed the original catalogue before any provider call. Cancellation can then
            // reconstruct typed evidence without a worker or a potentially changed catalogue.
            var seed = retained == null ? new AnalysisResult(Map.of(), tree) : retained;
            seed.setAnalysisScope(request.getAnalysisScope());
            seed.setAnalysisReasonLength(request.getAnalysisReasonLength());
            seed.setAnalysisLanguage(request.getAnalysisLanguage());
            seed.setModelBinding(request.getModelBinding());
            if (retained == null) seed.setStatus("IN_PROGRESS");
            seed.setProvider(request.getProvider());
            run.requestJson = mapper.writeValueAsString(request);
            writeResult(run, seed);
            em.persist(run);
        } else {
            authorize(run, scope);
            var savedRequest = mapper.readValue(run.requestJson, AnalysisRequest.class);
            if (!Objects.equals(savedRequest.getTaxonomySourceContinuationId(), request.getTaxonomySourceContinuationId())
                    || !Objects.equals(savedRequest.getTaxonomySourceVersion(), request.getTaxonomySourceVersion())
                    || !Objects.equals(savedRequest.getTaxonomyRequestedScope(), request.getTaxonomyRequestedScope()))
                throw conflict("This continuation belongs to a different taxonomy source or requested selection");
            if (!Objects.equals(savedRequest.getRelationSourceContinuationId(), request.getRelationSourceContinuationId())
                    || !Objects.equals(savedRequest.getRelationSourceVersion(), request.getRelationSourceVersion()))
                throw conflict("This continuation belongs to a different retained source revision");
            if (!run.inputHash.equals(signature)) throw conflict(
                    "Requirement, catalogue, prompt, provider or policy changed; the saved answers cannot be reused in this context");
            expire(run);
            if ("START".equals(action)) {
                if (run.resultJson != null && !"RUNNING".equals(run.state))
                    return new Claim(id, null, withRecovery(readResult(run), run));
                throw conflict("This operation already exists. Observe it instead of starting duplicate work");
            }
            if (!Set.of("PAUSED", "COMPLETED_WITH_GAPS", "STOPPED").contains(run.state))
                throw conflict("The operation is not awaiting a continuation decision");
            if (request.getContinuationVersion() == null || request.getContinuationVersion() != run.version)
                throw conflict("A newer operation revision exists; refresh before deciding");
            if ("CONTINUE".equals(action) && "STOPPED".equals(run.state)
                    && !hasQuestionState(run.id, "FAILED")) {
                // No unresolved provider attempt is outstanding. Keep previously skipped areas open.
            } else {
                // Resolve and validate the complete selection before modifying any row.
                // One explicit decision authorizes only these questions at this exact revision.
                var keys = request.getContinuationQuestions();
                if (keys.isEmpty()) keys = request.getContinuationQuestion() == null
                        ? List.of() : List.of(request.getContinuationQuestion());
                if (keys.isEmpty() || keys.size() > MAX_CALLS || new HashSet<>(keys).size() != keys.size()
                        || keys.stream().anyMatch(key -> key == null || key.isBlank()))
                    throw conflict("Select unique open assessment identities");
                if (request.getContinuationQuestion() != null
                        && (keys.size() != 1 || !keys.getFirst().equals(request.getContinuationQuestion())))
                    throw conflict("Conflicting single and multiple assessment selections");
                if (!Set.of("RETRY", "SKIP").contains(action)) throw conflict("Unsupported continuation decision");
                var selected = new ArrayList<AnalysisQuestionCheckpoint>();
                for (var key : keys) {
                    var question = question(run, key);
                    if (question == null || !Set.of("FAILED", "SKIPPED", "UNASSESSED", "CLARIFICATION").contains(question.state)
                            || "SKIP".equals(action) && "SKIPPED".equals(question.state))
                        throw conflict("The selected assessment is not open for this decision");
                    selected.add(question);
                }
                var reopened = new LinkedHashSet<String>();
                for (var question : selected) {
                    if ("RETRY".equals(action) && "CLARIFICATION".equals(question.state)
                            && AnalysisCheckpointSession.isNodeQuestion(question.questionKey)) {
                        reopened.addAll(payloads.parseLayout(question.nodeCodes).nodes());
                        run.payloadCharacters -= storedCharacters(null, question.detailJson);
                        question.detailJson = null;
                        question.error = null;
                    }
                    question.state = "RETRY".equals(action) ? "READY" : "SKIPPED";
                }
                if (!reopened.isEmpty()) {
                    var seed = readResult(run);
                    TaxonomyExtensionEvidence.discardReopenedClarifications(seed, reopened);
                    writeResult(run, seed);
                }
            }
        }
        boolean renewable = local && run.clusterOperationId == null;
        long now = renewable ? databaseMillis() : System.currentTimeMillis();
        // Only a new, accepted UI decision on a UI journal moves it to the front.
        // Replays, delayed worker completions and portfolio journals never change the selection.
        if (interactiveOperationId != null && !firstClaim && run.interactiveStartedAt != null)
            run.interactiveStartedAt = renewable ? now : databaseMillis();
        // An accepted retry has a fresh progress stream. A replay returns before this point.
        run.interactiveOperationId = run.interactiveStartedAt == null ? null : interactiveOperationId;
        run.state = "RUNNING"; run.claimToken = UUID.randomUUID().toString();
        run.claimUntil = Math.addExact(now, claimMillis); run.updatedAt = now;
        run.localLeaseUntil = renewable ? Math.min(run.claimUntil, now + LOCAL_LEASE_MILLIS) : null;
        em.flush();
        var previous = readResult(run);
        var savedRequest = mapper.readValue(run.requestJson, AnalysisRequest.class);
        var previousRelations = previous == null ? null : previous.getRelationSearchReport();
        if (savedRequest.getRelationSourceContinuationId() != null && previous != null) resetRelationAttempt(previous, savedRequest);
        return new Claim(id, run.claimToken, null, previousRelations,
                savedRequest.getRelationSourceContinuationId() == null ? null : previous, renewable, firstClaim,
                !firstClaim && previous != null ? previous.getFunctionalDesign() : null);
    }

    /** Renews a live local token without changing the revision of evidence inspected by users. */
    @Transactional
    public boolean renewLocal(Claim claim) {
        if (!claim.renewable()) return false;
        var rows = em.createQuery("select r.claimUntil, r.localLeaseUntil from AnalysisContinuationRun r "
                        + "where r.id=:id and r.claimToken=:token and r.localLeaseUntil is not null "
                        + "and r.clusterOperationId is null and r.state in ('RUNNING','PAUSED')", Object[].class)
                .setParameter("id", claim.id()).setParameter("token", claim.token())
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        if (rows.isEmpty()) return false;
        Object[] row = rows.getFirst();
        long hardUntil = (Long) row[0], oldLease = (Long) row[1], now = databaseMillis();
        if (Math.min(hardUntil, oldLease) <= now) return false;
        long newLease = Math.min(hardUntil, now + LOCAL_LEASE_MILLIS);
        if (newLease <= oldLease) return true;
        return em.createQuery("update AnalysisContinuationRun r set r.localLeaseUntil=:lease "
                        + "where r.id=:id and r.claimToken=:token and r.localLeaseUntil=:oldLease")
                .setParameter("lease", newLease).setParameter("id", claim.id())
                .setParameter("token", claim.token()).setParameter("oldLease", oldLease).executeUpdate() == 1;
    }

    /** Reads the accepted target on replay, otherwise its exact authorized source revision. */
    @Transactional
    public Snapshot taxonomyInput(AnalysisRequest request, WorkspaceContext scope) {
        requireScope(scope);
        var target = em.find(AnalysisContinuationRun.class, requireId(request.getContinuationId()));
        if (target != null) {
            authorize(target, scope);
            var saved = mapper.readValue(target.requestJson, AnalysisRequest.class);
            var requested = request.getTaxonomyRequestedScope() == null ? request.getAnalysisScope() : request.getTaxonomyRequestedScope();
            if (!Objects.equals(saved.getTaxonomySourceContinuationId(), request.getTaxonomySourceContinuationId())
                    || !Objects.equals(saved.getTaxonomySourceVersion(), request.getTaxonomySourceVersion())
                    || !Objects.equals(saved.getTaxonomyRequestedScope(), requested))
                throw conflict("This continuation belongs to a different taxonomy source or requested selection");
            return new Snapshot(view(target), readResult(target), saved, target.clusterOperationId);
        }
        var source = taxonomySource(request, scope, LockModeType.PESSIMISTIC_READ);
        return new Snapshot(view(source), readResult(source), mapper.readValue(source.requestJson, AnalysisRequest.class), source.clusterOperationId);
    }

    private AnalysisContinuationRun taxonomySource(AnalysisRequest request, WorkspaceContext scope, LockModeType lock) {
        if (request.getRelationSourceContinuationId() != null)
            throw conflict("Taxonomy and relations sources are mutually exclusive");
        if (request.getRelationSourceVersion() != null)
            throw conflict("Taxonomy and relations sources are mutually exclusive");
        String id = requireId(request.getTaxonomySourceContinuationId());
        if (id.equals(request.getContinuationId())) throw conflict("A taxonomy extension requires a new continuation identity");
        var source = em.find(AnalysisContinuationRun.class, id, lock);
        if (source == null) throw notFound();
        authorize(source, scope);
        if (request.getTaxonomySourceVersion() == null || request.getTaxonomySourceVersion() != source.version)
            throw conflict("A newer taxonomy source revision exists; refresh before extending the analysis");
        requireTaxonomySource(source);
        return source;
    }

    private void requireTaxonomySource(AnalysisContinuationRun source) {
        var result = readResult(source);
        if (!Set.of("COMPLETED", "COMPLETED_WITH_GAPS").contains(source.state)
                || result == null || result.getTree() == null || result.getTree().isEmpty()
                || result.getAnalysisCoverage() == null || !Set.of("SUCCESS", "PARTIAL").contains(result.getStatus())
                || result.getWarnings().stream().anyMatch(w -> w.startsWith("RESTORED_HISTORICAL_SOURCE_EVIDENCE:"))
                || questionMetadata(source).stream().anyMatch(q -> "ATTEMPT".equals(q.state)
                    || "FAILED".equals(q.state)))
            throw conflict("Taxonomy extension requires completed retained node evidence; observe or recover running or uncertain work first");
    }

    private void requireNewExtension(String signature, WorkspaceContext scope) {
        var duplicate = em.createQuery("select r.id from AnalysisContinuationRun r where r.inputHash=:hash and r.username=:owner and r.workspaceId=:workspace and r.state<>'CANCELLED'", String.class)
                .setParameter("hash", signature).setParameter("owner", scope.username()).setParameter("workspace", scope.workspaceId())
                .setMaxResults(1).getResultList();
        if (!duplicate.isEmpty()) throw conflict("This source revision already has a taxonomy continuation: " + duplicate.getFirst());
    }

    private void requireTaxonomyAuthority(AnalysisRequest original, AnalysisRequest request, AnalysisResult retained, List<TaxonomyNodeDto> tree) {
        var requested = request.getTaxonomyRequestedScope();
        if (requested == null || !Objects.equals(original.getBusinessText(), request.getBusinessText())
                || !Objects.equals(original.getProvider(), request.getProvider())
                || !Objects.equals(original.getAnalysisLanguage(), request.getAnalysisLanguage())
                || !Objects.equals(original.getAnalysisReasonLength(), request.getAnalysisReasonLength())
                || !Objects.equals(original.getContinuationAuthority(), request.getContinuationAuthority())
                || !Objects.equals(original.getCandidateCohort(), request.getCandidateCohort())
                || !Objects.equals(original.getModelBinding() == null ? null : original.getModelBinding().withScope(request.getAnalysisScope()), request.getModelBinding())
                || !Objects.equals(TaxonomyExtensionEvidence.extensionScope(original, requested, tree), request.getAnalysisScope())
                || !mapper.writeValueAsString(retained.getTree()).equals(mapper.writeValueAsString(tree)))
            throw conflict("Taxonomy extension differs from its retained source authority");
    }

    private Set<String> copyTaxonomyQuestions(AnalysisContinuationRun source, AnalysisContinuationRun target, AnalysisRequest request,
            WorkspaceContext scope, AnalysisResult retained) {
        var accepted = new LinkedHashMap<String, Double>();
        var acceptedReasons = new LinkedHashMap<String, String>();
        var acceptedAssessments = new LinkedHashMap<String, List<RequirementNodeAssessment>>();
        var reopened = new LinkedHashSet<String>();
        var nodes = TaxonomyExtensionEvidence.membership(retained.getTree());
        var copied = new LinkedHashMap<String, AnalysisQuestionCheckpoint>();
        collectTaxonomyQuestions(source, scope, new HashSet<>(), copied);
        if (copied.size() > MAX_QUESTIONS) throw conflict("Retained taxonomy questions exceed the continuation bound");
        for (var old : copied.values()) {
            var detail = questionDetail(old.nodeCodes, old.prompt, old.detailJson);
            boolean clarification = "CLARIFICATION".equals(old.state);
            if ("SUCCESS".equals(old.state)) {
                if (detail == null) throw conflict("Accepted taxonomy question evidence is unavailable");
                detail.getScores().forEach((code, score) -> {
                    if (!Objects.equals(retained.getRawScores().get(code), score))
                        throw conflict("Accepted question differs from the retained taxonomy scores");
                    Double duplicate = accepted.putIfAbsent(code, score);
                    if (duplicate != null && !duplicate.equals(score)) throw conflict("Conflicting retained taxonomy answers");
                });
            }
            if (detail != null && ("SUCCESS".equals(old.state) || clarification)) {
                if (detail.getReasons() != null) detail.getReasons().forEach((code, reason) -> {
                    String recorded = retained.getReasons().get(code);
                    // Older distributed projections could omit the scoreless root explanation.
                    if (clarification && recorded == null) return;
                    if (!Objects.equals(recorded, reason))
                        throw conflict("Accepted question differs from the retained taxonomy explanations");
                    String duplicate = acceptedReasons.putIfAbsent(code, reason);
                    if (duplicate != null && !duplicate.equals(reason)) throw conflict("Conflicting retained taxonomy explanations");
                });
                detail.getNodeAssessments().forEach((code, assessments) -> {
                    if (!Objects.equals(retained.getNodeAssessments().get(code), assessments))
                        throw conflict("Accepted question differs from retained requirement evidence");
                    var duplicate = acceptedAssessments.putIfAbsent(code, assessments);
                    if (duplicate != null && !duplicate.equals(assessments))
                        throw conflict("Conflicting retained requirement evidence");
                });
            }
            var offered = payloads.parseLayout(old.nodeCodes).nodes();
            String state = !"SUCCESS".equals(old.state) && TaxonomyExtensionEvidence.requested(request.getTaxonomyRequestedScope(), nodes,
                    offered) ? "READY" : old.state;
            if (clarification && "READY".equals(state)) reopened.addAll(offered);
            copyQuestion(target, old, state);
        }
        if (!accepted.equals(retained.getRawScores()) || !acceptedReasons.equals(retained.getReasons())
                || !acceptedAssessments.equals(retained.getNodeAssessments()))
            throw conflict("The original accepted taxonomy question history is unavailable; start a new analysis");
        return reopened;
    }

    private void copyQuestion(AnalysisContinuationRun target, AnalysisQuestionCheckpoint old, String state) {
        var q = new AnalysisQuestionCheckpoint();
        q.id = target.id + ":" + old.questionKey; q.run = target; q.questionKey = old.questionKey;
        q.inputHash = old.inputHash; q.provider = old.provider; q.nodeCodes = old.nodeCodes;
        q.prompt = old.prompt; q.detailJson = old.detailJson; q.state = state;
        q.attempts = old.attempts; q.startedAt = old.startedAt; q.error = old.error;
        if ("CLARIFICATION".equals(old.state) && "READY".equals(state)) {
            q.detailJson = null;
            q.error = null;
        }
        target.payloadCharacters += storedCharacters(q.prompt, q.detailJson);
        if (target.payloadCharacters > MAX_RUN_CHARACTERS) throw conflict("Retained question evidence exceeds the continuation bound");
        em.persist(q);
    }

    private void copyRelationQuestions(AnalysisContinuationRun source, AnalysisContinuationRun target) {
        var relations = questions(source).stream().filter(q -> AnalysisCheckpointSession.isRelationQuestion(q.questionKey)).toList();
        long existing = em.createQuery("select count(q) from AnalysisQuestionCheckpoint q where q.run.id=:id", Long.class)
                .setParameter("id", target.id).getSingleResult();
        if (existing + relations.size() > MAX_QUESTIONS) throw conflict("Retained questions exceed the continuation bound");
        var report = readResult(source).getRelationSearchReport();
        if (report != null && report.totalCalls() > 0 && relations.isEmpty())
            throw conflict("The original relation question history is unavailable; start a new analysis");
        for (var q : relations) {
            if (!Set.of("SUCCESS", "DECOMPOSED", "SUPERSEDED").contains(q.state))
                throw conflict("Original relation questions still require a recovery decision");
            copyQuestion(target, q, q.state);
        }
    }

    private void collectTaxonomyQuestions(AnalysisContinuationRun source, WorkspaceContext scope, Set<String> visited,
            Map<String, AnalysisQuestionCheckpoint> result) {
        if (!visited.add(source.id) || visited.size() > 64) throw conflict("Invalid taxonomy source ancestry");
        authorize(source, scope);
        var saved = mapper.readValue(source.requestJson, AnalysisRequest.class);
        if (saved.getRelationSourceContinuationId() != null) {
            var parent = em.find(AnalysisContinuationRun.class, requireId(saved.getRelationSourceContinuationId()), LockModeType.PESSIMISTIC_READ);
            if (parent == null) throw conflict("Original taxonomy source history is unavailable");
            authorize(parent, scope);
            if (saved.getRelationSourceVersion() == null || saved.getRelationSourceVersion() != parent.version)
                throw conflict("Original taxonomy source history changed; refresh the source analysis");
            requireTaxonomySource(parent);
            collectTaxonomyQuestions(parent, scope, visited, result);
        }
        for (var q : questions(source)) {
            if (AnalysisCheckpointSession.isRelationQuestion(q.questionKey) || "SUPERSEDED".equals(q.state)) continue;
            if (!Set.of("SUCCESS", "CLARIFICATION", "UNASSESSED", "SKIPPED").contains(q.state))
                throw conflict("Original taxonomy questions require an explicit recovery decision");
            var previous = result.putIfAbsent(q.questionKey, q);
            if (previous != null && (!Objects.equals(previous.inputHash, q.inputHash)
                    || !Objects.equals(previous.provider, q.provider) || !Objects.equals(previous.state, q.state)
                    || !Objects.equals(previous.nodeCodes, q.nodeCodes) || !Objects.equals(previous.prompt, q.prompt)
                    || !Objects.equals(previous.detailJson, q.detailJson)))
                throw conflict("Conflicting taxonomy source question history");
        }
    }

    /** Resolves a new extension or its existing target without changing the source.
     * PostgreSQL requires a regular transaction for the shared source row lock. */
    @Transactional
    public Snapshot relationInput(AnalysisRequest request, WorkspaceContext scope) {
        requireScope(scope);
        String id = requireId(request.getContinuationId());
        var existing = em.find(AnalysisContinuationRun.class, id);
        if (existing != null) {
            authorize(existing, scope);
            var saved = mapper.readValue(existing.requestJson, AnalysisRequest.class);
            if (!Objects.equals(saved.getRelationSourceContinuationId(), request.getRelationSourceContinuationId())
                    || !Objects.equals(saved.getRelationSourceVersion(), request.getRelationSourceVersion()))
                throw conflict("This continuation belongs to a different retained source revision");
            return new Snapshot(view(existing), readResult(existing), saved, existing.clusterOperationId);
        }
        var source = relationSource(request, scope, LockModeType.PESSIMISTIC_READ);
        return new Snapshot(view(source), readResult(source), mapper.readValue(source.requestJson, AnalysisRequest.class), source.clusterOperationId);
    }

    @Transactional(readOnly = true)
    public void verifySourceSignature(String id, WorkspaceContext scope, String signature) {
        if (!matchesSourceSignature(id, scope, signature))
            throw conflict("Requirement, catalogue, provider or policy changed; saved node evidence cannot authorize relation calls");
    }

    @Transactional(readOnly = true)
    public boolean matchesSourceSignature(String id, WorkspaceContext scope, String signature) {
        var source = em.find(AnalysisContinuationRun.class, requireId(id));
        if (source == null) throw notFound();
        authorize(source, scope);
        return Objects.equals(signature, source.inputHash);
    }

    private AnalysisContinuationRun relationSource(AnalysisRequest request, WorkspaceContext scope, LockModeType lock) {
        String sourceId = requireId(request.getRelationSourceContinuationId());
        if (sourceId.equals(request.getContinuationId())) throw conflict("A relations extension requires a new continuation identity");
        var source = em.find(AnalysisContinuationRun.class, sourceId, lock);
        if (source == null) throw notFound();
        authorize(source, scope);
        if (request.getRelationSourceVersion() == null || request.getRelationSourceVersion() != source.version)
            throw conflict("A newer source revision exists; refresh before extending relations");
        var saved = mapper.readValue(source.requestJson, AnalysisRequest.class);
        var result = readResult(source);
        if (!Set.of("COMPLETED", "COMPLETED_WITH_GAPS").contains(source.state)
                || saved.getAnalysisScope().includesRelations() || result == null || result.getTree() == null
                || result.getTree().isEmpty() || result.getAnalysisCoverage() == null
                || !Set.of("SUCCESS", "PARTIAL").contains(result.getStatus())
                || result.getRelationSearchReport() != null && !isCandidateSourceReview(saved, result)
                || result.getWarnings().stream().anyMatch(w -> w.startsWith("RESTORED_HISTORICAL_SOURCE_EVIDENCE:")))
            throw conflict("Relations require a completed retained node-only analysis with original catalogue authority; imported or running evidence is unsupported");
        return source;
    }

    static CandidateCohort relationCandidateCohort(AnalysisRequest source, AnalysisResult result) {
        var cohort = source.getCandidateCohort();
        if (cohort == null || result.getRelationSearchReport() == null) return cohort;
        var settled = result.getRelationSearchReport().sources().stream().filter(answer -> answer.question().isBlank())
                .map(answer -> answer.node().id()).collect(java.util.stream.Collectors.toSet());
        return new CandidateCohort(cohort.catalogueRevision(), cohort.method(), cohort.codes(), settled, cohort.preparedFocus(), cohort.rejectedRelations(), cohort.retrievalPlan());
    }

    private static boolean isCandidateSourceReview(AnalysisRequest request, AnalysisResult result) {
        var report = result.getRelationSearchReport();
        return request.getCandidateCohort() != null
                && request.getCandidateCohort().reviewPolicy().equals(report.policy())
                && report.result().edges().isEmpty() && report.result().trace().isEmpty()
                && report.result().unfinished().isEmpty() && report.tasks().isEmpty();
    }

    @Transactional(readOnly = true)
    public String boundOperation(String id) {
        return em.createQuery("select r.clusterOperationId from AnalysisContinuationRun r where r.id=:id", String.class)
                .setParameter("id", id).getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
    }

    /** Joins cluster admission; a dispatch intent cannot exist without this frozen authority. */
    @Transactional
    public void attach(AnalysisContinuationBinding binding, com.taxonomy.analysis.usecase.AnalyzeRequirementCommand command,
            String operationId, String expectedPreviousOperation, String sourceJson, String catalogueHash,
            Collection<com.taxonomy.catalog.snapshot.RootCatalogueSnapshot> roots) {
        var run = em.find(AnalysisContinuationRun.class, binding.id(), LockModeType.PESSIMISTIC_WRITE);
        if (run == null) throw conflict("Continuation no longer exists");
        authorize(run, command.workspaceContext());
        if (!"RUNNING".equals(run.state) || !Objects.equals(run.claimToken, binding.token())
                || run.claimUntil < System.currentTimeMillis() || !Objects.equals(run.inputHash, binding.inputHash()))
            throw conflict("Continuation authority changed before distributed admission");
        requireLocalLease(run.claimUntil, run.localLeaseUntil);
        if (!Objects.equals(run.clusterOperationId, expectedPreviousOperation))
            throw conflict("Another distributed admission changed the current operation binding");
        var request = mapper.readValue(run.requestJson, AnalysisRequest.class);
        if (!Objects.equals(request.getBusinessText(), command.businessText())
                || !Objects.equals(request.getProvider(), command.provider())
                || request.isIncludeArchitectureView() != command.includeArchitectureView()
                || !Objects.equals(request.getMaxArchitectureNodes(), command.maxArchitectureNodes())
                || !Objects.equals(request.getAnalysisScope(), command.analysisScope())
                || com.taxonomy.analysis.service.AnalysisReasonContext.effective(request.getAnalysisReasonLength())
                    != com.taxonomy.analysis.service.AnalysisReasonContext.effective(command.analysisReasonLength())
                || request.getAnalysisLanguage() != command.analysisLanguage()
                || !Objects.equals(request.getModelBinding(), command.modelBinding())
                || !Objects.equals(request.getCandidateCohort(), command.candidateCohort()))
            throw conflict("Distributed command differs from the saved requirement");
        var retained = readResult(run);
        if (request.getRelationSourceContinuationId() != null
                && (command.retainedAnalysis() == null
                || !sameNodeEvidence(retained, command.retainedAnalysis())))
            throw conflict("Distributed relations command changed the retained node evidence");
        if (request.getRelationSourceContinuationId() == null && command.retainedAnalysis() != null)
            throw conflict("Retained evidence requires an explicit relations source");
        if (!AnalysisContinuationCatalogue.matches(retained.getTree(), roots))
            throw conflict("Catalogue changed between continuation capture and distributed admission");
        if (run.clusterSourceJson != null && (!run.clusterSourceJson.equals(sourceJson) || !Objects.equals(run.clusterCatalogueHash, catalogueHash)))
            throw conflict("Frozen source or catalogue changed; start a new continuation");
        run.clusterOperationId = operationId; run.clusterSourceJson = sourceJson; run.clusterCatalogueHash = catalogueHash;
        // Queued and staged cluster work can outlive the finite admission window.
        // Operation state and delivery fencing revoke authority on completion, cancellation or supersession.
        run.claimUntil = Long.MAX_VALUE;
        run.localLeaseUntil = null;
        em.flush();
    }

    @Transactional(readOnly = true)
    public boolean owns(Claim claim, String operationId) {
        return !em.createQuery("select r.id from AnalysisContinuationRun r where r.id=:id and r.claimToken=:token and r.clusterOperationId=:operation", String.class)
                .setParameter("id", claim.id()).setParameter("token", claim.token()).setParameter("operation", operationId).getResultList().isEmpty();
    }

    @Transactional
    public AnalysisCheckpointSession.Checkpoint prepare(Claim claim, AnalysisCheckpointSession.Question request) {
        return prepare(claim, request, true);
    }

    /** Loaded once per worker session; the claim lock requires a regular PostgreSQL transaction. */
    @Transactional
    public AnalysisScope taxonomyRequestedScope(Claim claim) {
        checkpointOwner(claim, false);
        String json = em.createQuery("select r.requestJson from AnalysisContinuationRun r where r.id=:id", String.class)
                .setParameter("id", claim.id()).getSingleResult();
        return mapper.readValue(json, AnalysisRequest.class).getTaxonomyRequestedScope();
    }

    /** Local traversal uses real catalogue membership, including codes unrelated to their root prefix. */
    @Transactional
    public java.util.function.Predicate<AnalysisCheckpointSession.Question> taxonomyWork(Claim claim) {
        AnalysisScope requested = taxonomyRequestedScope(claim);
        if (requested == null) return question -> true;
        String json = em.createQuery("select r.resultJson from AnalysisContinuationRun r where r.id=:id", String.class)
                .setParameter("id", claim.id()).getSingleResult();
        var membership = TaxonomyExtensionEvidence.membership(resultPayload(json).getTree());
        return question -> !AnalysisCheckpointSession.isNodeQuestion(question.key())
                || TaxonomyExtensionEvidence.requested(requested, membership, question.nodes());
    }

    @Transactional
    public AnalysisCheckpointSession.Checkpoint prepare(Claim claim, AnalysisCheckpointSession.Question request, boolean allowAttempt) {
        return prepareQuestion(claim, request, true, allowAttempt);
    }
    private AnalysisCheckpointSession.Checkpoint prepareQuestion(Claim claim, AnalysisCheckpointSession.Question request,
            boolean compatibleLocal, boolean allowAttempt) {
        var run = checkpointOwner(claim, true);
        var question = question(run.id(), request.key());
        if (question == null && compatibleLocal) {
            question = compatibleQuestion(run.id(), request);
            if (question != null) {
                request = new AnalysisCheckpointSession.Question(question.questionKey, request.inputHash(), request.provider(), request.nodes(), request.prompt());
            }
        }
        if (question != null) {
            if (!question.inputHash.equals(request.inputHash())) throw conflict("A saved question's input changed");
            if (!Set.of("READY", "SUPERSEDED").contains(question.state)) return checkpoint(question, request);
        } else {
            long count = em.createQuery("select count(q) from AnalysisQuestionCheckpoint q where q.run.id=:id", Long.class)
                    .setParameter("id", run.id()).getSingleResult();
            if (count >= MAX_QUESTIONS) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Continuation checkpoint limit reached; completed answers remain stored");
            question = new AnalysisQuestionCheckpoint();
            question.id = run.id() + ":" + request.key();
            question.run = em.getReference(AnalysisContinuationRun.class, run.id());
            question.questionKey = request.key(); question.inputHash = request.inputHash();
            question.provider = request.provider(); question.nodeCodes = payloads.encodeNodes(request.nodes());
            question.state = "READY";
            em.persist(question);
        }
        if (!allowAttempt && AnalysisCheckpointSession.isNodeQuestion(request.key())) {
            // Keep absent/unfinished evidence explicit without admitting a provider attempt.
            question.state = "SKIPPED";
            question.error = "UNSELECTED_WORK: retained scope is outside the requested taxonomy work";
            requireLocalLease(run.hardUntil(), run.localLeaseUntil());
            return checkpoint(question, request);
        }
        question.attempts++; question.startedAt = System.currentTimeMillis(); question.state = "ATTEMPT";
        String currentNode = String.join(", ", request.nodes());
        if (currentNode.length() > 320) currentNode = currentNode.substring(0, 317) + "...";
        long nextPayload = run.payloadCharacters();
        String nextPrompt = null, nextDetail = null, nextNodes = null;
        if (request.prompt().length() <= MAX_QUESTION_CHARACTERS) {
            var layout = payloads.parseLayout(question.nodeCodes);
            String previousPrompt = payloads.decodePrompt(layout, question.prompt);
            String previousDetail = payloads.decodeDetail(layout, question.detailJson, previousPrompt);
            nextPrompt = payloads.encodePrompt(request.prompt());
            nextDetail = payloads.encodeDetail(previousDetail, request.prompt());
            nextNodes = payloads.encodeNodes(layout.nodes());
            nextPayload = run.payloadCharacters() - storedCharacters(question.prompt, question.detailJson)
                    + storedCharacters(nextPrompt, nextDetail);
        }
        String state = "RUNNING";
        if (request.prompt().length() > MAX_QUESTION_CHARACTERS || nextPayload > MAX_RUN_CHARACTERS) {
            question.state = "FAILED";
            question.error = "CHECKPOINT_INPUT_LIMIT: full prompt or total retained text exceeds the bounded checkpoint budget; "
                    + "it was not sent or silently shortened";
            state = "PAUSED"; nextPayload = run.payloadCharacters();
        } else {
            // A retry can upgrade a legacy row only as one complete, budgeted representation.
            question.nodeCodes = nextNodes; question.prompt = nextPrompt; question.detailJson = nextDetail;
        }
        updateCheckpointOwner(claim, run, state, nextPayload, currentNode);
        return checkpoint(question, request);
    }

    private AnalysisQuestionCheckpoint compatibleQuestion(String runId, AnalysisCheckpointSession.Question request) {
        var candidates = em.createQuery("select q from AnalysisQuestionCheckpoint q where q.run.id=:id and q.inputHash=:hash and q.provider=:provider", AnalysisQuestionCheckpoint.class)
                .setParameter("id", runId).setParameter("hash", request.inputHash()).setParameter("provider", request.provider()).setMaxResults(2).getResultList();
        if (candidates.size() > 1) throw conflict("Ambiguous saved question scope; use the original distributed context");
        return candidates.size() == 1 && payloads.parseLayout(candidates.getFirst().nodeCodes).nodes().equals(request.nodes())
                && AnalysisCheckpointSession.isRelationQuestion(candidates.getFirst().questionKey) == AnalysisCheckpointSession.isRelationQuestion(request.key())
                && AnalysisCheckpointSession.isFunctionalQuestion(candidates.getFirst().questionKey) == AnalysisCheckpointSession.isFunctionalQuestion(request.key())
                ? candidates.getFirst() : null;
    }

    private String compatibleQuestionKey(String runId, AnalysisCheckpointSession.Question request) {
        // Supersession needs the same ambiguity and scope checks as replay, but not its response body.
        var candidates = em.createQuery("select q.questionKey, q.nodeCodes from AnalysisQuestionCheckpoint q "
                        + "where q.run.id=:id and q.inputHash=:hash and q.provider=:provider", Object[].class)
                .setParameter("id", runId).setParameter("hash", request.inputHash())
                .setParameter("provider", request.provider()).setMaxResults(2).getResultList();
        if (candidates.size() > 1) throw conflict("Ambiguous saved question scope; use the original distributed context");
        if (candidates.isEmpty()) return null;
        Object[] candidate = candidates.getFirst();
        String key = (String) candidate[0];
        return payloads.parseLayout((String) candidate[1]).nodes().equals(request.nodes())
                && AnalysisCheckpointSession.isRelationQuestion(key) == AnalysisCheckpointSession.isRelationQuestion(request.key())
                && AnalysisCheckpointSession.isFunctionalQuestion(key) == AnalysisCheckpointSession.isFunctionalQuestion(request.key())
                ? key : null;
    }

    /** Inline relation execution and its recorded target roots share exact question identities. */
    private static Set<String> inlineBridgeKeys(String namespace, AnalysisCheckpointSession.Question request) {
        if (!AnalysisCheckpointSession.isRelationQuestion(request.key())) return Set.of();
        var roots = com.taxonomy.catalog.snapshot.FrozenCatalogueContext.definition()
                .orElseGet(com.taxonomy.dsl.model.CatalogueDefinition::standard).rootCodes();
        List<String> alternatives;
        if ("RELATION_ANALYSIS:all".equals(namespace))
            alternatives = roots.stream().map(root -> "RELATION_ANALYSIS:" + root).toList();
        else if (roots.stream().anyMatch(root -> ("RELATION_ANALYSIS:" + root).equals(namespace)))
            alternatives = List.of("RELATION_ANALYSIS:all");
        else return Set.of();
        var keys = new LinkedHashSet<String>();
        for (String alternative : alternatives) keys.add("R" + AnalysisCheckpointSession.digest(
                "distributed-question-v1", alternative, request.key(), request.inputHash()).substring(1));
        return keys;
    }

    private String inlineBridgeQuestionKey(String runId, AnalysisCheckpointSession.Question request, Set<String> keys) {
        if (keys.isEmpty()) return null;
        var matching = em.createQuery("select q.questionKey, q.nodeCodes, q.inputHash, q.provider from AnalysisQuestionCheckpoint q "
                        + "where q.run.id=:id and q.questionKey in :keys and q.inputHash=:hash and q.provider=:provider", Object[].class)
                .setParameter("id", runId).setParameter("keys", keys).setParameter("hash", request.inputHash())
                .setParameter("provider", request.provider()).getResultList().stream()
                .filter(row -> keys.contains((String) row[0]) && request.inputHash().equals(row[2])
                        && request.provider().equals(row[3]) && payloads.parseLayout((String) row[1]).nodes().equals(request.nodes()))
                .map(row -> (String) row[0]).toList();
        if (matching.size() > 1) throw conflict("Ambiguous saved inline relation scope; use the original distributed context");
        return matching.isEmpty() ? null : matching.getFirst();
    }

    /** A physical question belongs to one captured delivery and one worker session. */
    public record QuestionOwner(String operationId, String taskId, int delivery, String owner, String namespace) {
        public QuestionOwner {
            Objects.requireNonNull(operationId); Objects.requireNonNull(taskId); Objects.requireNonNull(namespace);
            UUID.fromString(owner); if (delivery < 1) throw new IllegalArgumentException("Captured delivery required");
        }
    }

    @Transactional
    public AnalysisCheckpointSession.Checkpoint prepareDistributed(Claim claim, AnalysisCheckpointSession.Question input, QuestionOwner owner) {
        return prepareDistributed(claim, input, owner, true);
    }

    @Transactional
    public AnalysisCheckpointSession.Checkpoint prepareDistributed(Claim claim, AnalysisCheckpointSession.Question input,
            QuestionOwner owner, boolean allowAttempt) {
        var run = checkpointOwner(claim, true);
        if (!Objects.equals(run.operationId(), owner.operationId())) throw conflict("Question operation binding was superseded");
        var existing = distributedQuestion(run, input, owner);
        String key = existing == null ? distributedQuestionKey(input, owner) : existing.questionKey;
        var request = new AnalysisCheckpointSession.Question(key, input.inputHash(), input.provider(), input.nodes(), input.prompt());
        if (existing != null && "ATTEMPT".equals(existing.state)) {
            existing.state = "FAILED";
            existing.error = "OUTCOME_UNCERTAIN: another delivery found a committed question START without an accepted outcome; explicit retry or leave-open is required";
            updateCheckpointOwner(claim, run, "PAUSED", run.payloadCharacters(), run.currentNode());
            return checkpoint(existing, request);
        }
        var admitted = prepareQuestion(claim, request, false, allowAttempt);
        if ("ATTEMPT".equals(admitted.state())) {
            var question = question(run.id(), request.key());
            question.attemptOwner = owner.owner(); question.clusterOperationId = owner.operationId();
            question.clusterTaskId = owner.taskId(); question.clusterDelivery = owner.delivery();
            em.flush();
        } else if (existing != null && Set.of("SUCCESS", "CLARIFICATION", "DECOMPOSED", "UNASSESSED", "SKIPPED").contains(admitted.state())
                && (!Objects.equals(existing.clusterOperationId, owner.operationId())
                    || !Objects.equals(existing.clusterTaskId, owner.taskId()))) {
            // A new operation reuses accepted evidence without spending its newly issued grants.
            // Redelivery within the original operation must preserve its original admission debit.
            return new AnalysisCheckpointSession.Checkpoint(admitted.question(), admitted.state(), admitted.detail(), false);
        }
        return admitted;
    }

    private static String distributedQuestionKey(AnalysisCheckpointSession.Question input, QuestionOwner owner) {
        String key = AnalysisCheckpointSession.digest("distributed-question-v1", owner.namespace(), input.key(), input.inputHash());
        return AnalysisCheckpointSession.isRelationQuestion(input.key()) ? "R" + key.substring(1)
                : AnalysisCheckpointSession.isFunctionalQuestion(input.key()) ? "F" + key.substring(1) : key;
    }

    private AnalysisQuestionCheckpoint distributedQuestion(CheckpointOwner run, AnalysisCheckpointSession.Question input, QuestionOwner owner) {
        var scoped = question(run.id(), distributedQuestionKey(input, owner));
        if (scoped != null) return scoped;
        var legacy = question(run.id(), input.key());
        // Old in-process answers remain usable only for precisely the same question and input.
        if (legacy != null && matchesInput(legacy, input)) return legacy;
        return question(run.id(), inlineBridgeQuestionKey(run.id(), input, inlineBridgeKeys(owner.namespace(), input)));
    }

    private boolean matchesInput(AnalysisQuestionCheckpoint saved, AnalysisCheckpointSession.Question request) {
        return Objects.equals(saved.inputHash, request.inputHash()) && Objects.equals(saved.provider, request.provider())
                && payloads.parseLayout(saved.nodeCodes).nodes().equals(request.nodes());
    }

    @Transactional
    public boolean hasRelationEvidence(Claim claim, AnalysisCheckpointSession.Question input, QuestionOwner owner) {
        return retainedRelationQuestion(checkpointOwner(claim, true), input, owner) != null;
    }

    private AnalysisQuestionCheckpoint retainedRelationQuestion(CheckpointOwner run, AnalysisCheckpointSession.Question input,
                                                                QuestionOwner owner) {
        if (!AnalysisCheckpointSession.isRelationQuestion(input.key())) throw new IllegalArgumentException("Relation checkpoint required");
        if (owner != null && !Objects.equals(run.operationId(), owner.operationId())) throw conflict("Question operation binding was superseded");
        var saved = owner == null ? question(run.id(), input.key()) : distributedQuestion(run, input, owner);
        if (saved == null && owner == null) saved = compatibleQuestion(run.id(), input);
        if (saved != null && !matchesInput(saved, input)) throw conflict("A saved relation question's input changed");
        return saved;
    }

    /** A wrapper already answered by a retained exchange gains its own recovery identity at its ordinary visit. */
    @Transactional
    public boolean adoptRelationEvidence(Claim claim, AnalysisCheckpointSession.Question parent,
            AnalysisCheckpointSession.Question child, String parentDigest, LlmCallDetail detail, QuestionOwner owner) {
        var run = checkpointOwner(claim, true);
        if (!canonicalNavigationQuestion(parent) || !canonicalNavigationQuestion(child))
            throw conflict("Derived relation evidence requires canonical navigation question identities");
        var source = retainedRelationQuestion(run, parent, owner);
        if (source == null || source.attempts == 0 || !"SUCCESS".equals(source.state) || parent.key().equals(child.key())
                || !parent.provider().equals(child.provider()) || !child.provider().equals(detail.getProvider())
                || !child.prompt().equals(detail.getPrompt())) {
            throw conflict("The retained navigation exchange does not authorize this wrapper decision");
        }
        var sourceDetail = questionDetail(source.nodeCodes, source.prompt, source.detailJson);
        if (sourceDetail == null || !parent.prompt().equals(sourceDetail.getPrompt())
                || !parentDigest.equals(AnalysisCheckpointSession.digest(sourceDetail.getRawResponse()))
                || !com.taxonomy.analysis.relations.RelationSearchProtocol.matchesDerivedWrapper(
                        parent.prompt(), child.prompt(), sourceDetail.getRawResponse(), detail.getRawResponse(), detail.getError())) {
            throw conflict("The wrapper evidence differs from the original navigation exchange");
        }
        var provenance = new LlmCallDetail.DerivedRelationEvidence(source.questionKey, parentDigest);
        var existing = retainedRelationQuestion(run, child, owner);
        if (existing != null) {
            // An ordinary attempt or explicit retry/skip always owns this question.
            if (existing.attempts != 0 || !Set.of("SUCCESS", "CLARIFICATION").contains(existing.state)) return false;
            var retained = questionDetail(existing.nodeCodes, existing.prompt, existing.detailJson);
            return retained != null && provenance.equals(retained.getDerivedRelationEvidence())
                    && detail.getRawResponse().equals(retained.getRawResponse()) && Objects.equals(detail.getError(), retained.getError());
        }
        String error = detail.getError();
        var retained = AnalysisCheckpointSession.copy(detail);
        retained.setDerivedRelationEvidence(provenance);
        String json = mapper.writeValueAsString(retained);
        String encodedPrompt = payloads.encodePrompt(child.prompt());
        String encodedDetail = payloads.encodeDetail(json, child.prompt());
        long nextPayload = run.payloadCharacters() + storedCharacters(encodedPrompt, encodedDetail);
        long count = em.createQuery("select count(q) from AnalysisQuestionCheckpoint q where q.run.id=:id", Long.class)
                .setParameter("id", run.id()).getSingleResult();
        if (count >= MAX_QUESTIONS || child.prompt().length() > MAX_QUESTION_CHARACTERS
                || json.length() > MAX_QUESTION_CHARACTERS || nextPayload > MAX_RUN_CHARACTERS) {
            throw new AnalysisCheckpointSession.DeferredException("CHECKPOINT_STORAGE_LIMIT");
        }
        var question = new AnalysisQuestionCheckpoint();
        question.questionKey = owner == null ? child.key() : distributedQuestionKey(child, owner);
        question.id = run.id() + ":" + question.questionKey;
        question.run = em.getReference(AnalysisContinuationRun.class, run.id());
        question.inputHash = child.inputHash(); question.provider = child.provider();
        question.nodeCodes = payloads.encodeNodes(child.nodes()); question.prompt = encodedPrompt; question.detailJson = encodedDetail;
        question.state = error == null ? "SUCCESS" : "CLARIFICATION"; question.error = bounded(error, 2048);
        question.startedAt = System.currentTimeMillis();
        if (owner != null) {
            question.clusterOperationId = owner.operationId(); question.clusterTaskId = owner.taskId(); question.clusterDelivery = owner.delivery();
        }
        em.persist(question);
        updateCheckpointOwner(claim, run, "RUNNING", nextPayload, child.nodes().getFirst());
        return true;
    }

    private static boolean canonicalNavigationQuestion(AnalysisCheckpointSession.Question question) {
        return question.nodes().size() == 1 && question.equals(AnalysisCheckpointSession.evidenceQuestion(
                "NAVIGATE", question.provider(), question.nodes(), question.prompt()));
    }

    @Transactional
    public void finishDistributed(Claim claim, AnalysisCheckpointSession.Question request, String state, LlmCallDetail detail, QuestionOwner owner) {
        requireQuestionOwner(claim, request, owner);
        finish(claim, request, state, detail);
    }

    private void requireQuestionOwner(Claim claim, AnalysisCheckpointSession.Question request, QuestionOwner owner) {
        var run = checkpointOwner(claim, true);
        if (!Objects.equals(run.operationId(), owner.operationId())) throw conflict("Question operation binding was superseded");
        var question = question(claim.id(), request.key());
        if (question == null || !Objects.equals(question.attemptOwner, owner.owner())
                || !Objects.equals(question.clusterOperationId, owner.operationId())
                || !Objects.equals(question.clusterTaskId, owner.taskId())
                || !Objects.equals(question.clusterDelivery, owner.delivery())) throw conflict("Question belongs to another worker delivery");
    }

    /** Redundant corrective questions retain raw evidence but no longer block the current assessment. */
    @Transactional
    public void supersedeEvidence(Claim claim, String kind, String provider,
            java.util.function.Predicate<AnalysisCheckpointSession.Question> covered, QuestionOwner owner) {
        supersedeEvidence(claim, kind, provider, null, covered, owner);
    }

    /** Node metadata can exclude unrelated corrections; it never replaces the full input or ownership checks. */
    @Transactional
    public void supersedeEvidence(Claim claim, String kind, String provider, Set<String> singletonCodes,
            java.util.function.Predicate<AnalysisCheckpointSession.Question> covered, QuestionOwner owner) {
        var run = checkpointOwner(claim, true);
        if (owner != null && !Objects.equals(run.operationId(), owner.operationId()))
            throw conflict("Question operation binding was superseded");
        Set<String> candidates = singletonCodes == null ? null : Set.copyOf(singletonCodes);
        // These terminal states cannot match the positive list. Excluding them first
        // avoids HSQL's allocating, space-padded IN-table lookup for every retained
        // successful answer on every replay, without dropping any stored evidence.
        var pending = em.createQuery("select q.questionKey, q.inputHash, q.provider, q.nodeCodes, q.state "
                        + "from AnalysisQuestionCheckpoint q where q.run.id=:id and q.provider=:provider "
                        + "and q.prompt is not null and q.state<>'SUCCESS' and q.state<>'SUPERSEDED' "
                        + "and q.state in ('READY','UNASSESSED','CLARIFICATION','FAILED','SKIPPED')", Object[].class)
                .setParameter("id", run.id()).setParameter("provider", provider).getResultList().stream()
                .map(row -> new QuestionInput((String) row[0], (String) row[1], (String) row[2],
                        (String) row[3], (String) row[4])).toList();
        boolean changed = false;
        for (var saved : pending) {
            if (!AnalysisCheckpointSession.isRelationQuestion(saved.questionKey)) continue;
            // Parse even excluded layouts strictly: corrupt metadata is not evidence of a different node.
            var layout = payloads.parseLayout(saved.nodeCodes);
            if (candidates != null && (layout.nodes().size() != 1 || !candidates.contains(layout.nodes().getFirst()))) continue;
            var prompts = em.createQuery("select q.prompt from AnalysisQuestionCheckpoint q "
                            + "where q.run.id=:id and q.questionKey=:key and q.inputHash=:hash and q.provider=:provider and q.state=:state", String.class)
                    .setParameter("id", run.id()).setParameter("key", saved.questionKey).setParameter("hash", saved.inputHash)
                    .setParameter("provider", saved.provider).setParameter("state", saved.state).getResultList();
            if (prompts.size() != 1 || prompts.getFirst() == null) throw conflict("Question input was superseded");
            var question = AnalysisCheckpointSession.evidenceQuestion(kind, saved.provider,
                    layout.nodes(), payloads.decodePrompt(layout, prompts.getFirst()));
            if (!Objects.equals(saved.inputHash, question.inputHash()) || !covered.test(question)) continue;
            if (owner != null) {
                String scopedKey = "R" + AnalysisCheckpointSession.digest("distributed-question-v1", owner.namespace(),
                        question.key(), question.inputHash()).substring(1);
                if (!saved.questionKey.equals(scopedKey) && !saved.questionKey.equals(question.key())) {
                    var bridge = inlineBridgeKeys(owner.namespace(), question);
                    if (!bridge.contains(saved.questionKey)
                            || !saved.questionKey.equals(inlineBridgeQuestionKey(run.id(), question, bridge))) continue;
                }
            } else if (!saved.questionKey.equals(question.key())) {
                String compatible = compatibleQuestionKey(run.id(), question);
                if (!saved.questionKey.equals(compatible)) continue;
            }
            em.flush();
            int updated = em.createQuery("update AnalysisQuestionCheckpoint q set q.state='SUPERSEDED' "
                            + "where q.run.id=:id and q.questionKey=:key and q.state=:state")
                    .setParameter("id", run.id()).setParameter("key", saved.questionKey)
                    .setParameter("state", saved.state).executeUpdate();
            if (updated != 1) throw conflict("Question state was superseded");
            detachQuestion(run.id(), saved.questionKey);
            changed = true;
        }
        if (changed) updateCheckpointOwner(claim, run, "RUNNING", run.payloadCharacters(), run.currentNode());
    }

    /** The question fence, READY transition and single reserved-call release commit together. */
    @Transactional
    public void releaseUnsent(Claim claim, AnalysisCheckpointSession.Question request, LlmCallDetail detail,
            boolean debited, QuestionOwner owner) {
        if (owner != null) requireQuestionOwner(claim, request, owner);
        finish(claim, request, "READY", detail);
        var checkpoint = question(claim.id(), request.key());
        if (checkpoint.attempts < 1) throw conflict("Unsent question no longer owns its attempt");
        checkpoint.attempts--;
        if (debited) {
            int rows = em.createQuery("update AnalysisContinuationRun r set r.relationCallsSpent=r.relationCallsSpent-1, "
                            + "r.version=r.version+1 where r.id=:id and r.claimToken=:token "
                            + "and r.relationCallsSpent>0")
                    .setParameter("id", claim.id()).setParameter("token", claim.token()).executeUpdate();
            if (rows != 1) throw conflict("Unsent relation no longer owns its reserved call");
        }
    }

    /** Whether the checkpoint write retained the reply within its storage limits. */
    public enum CheckpointCompletion { ACCEPTED, STORAGE_LIMIT }

    @Transactional
    public CheckpointCompletion finish(Claim claim, AnalysisCheckpointSession.Question request, String state, LlmCallDetail detail) {
        var run = checkpointOwner(claim, "ATTEMPT".equals(state));
        var question = question(run.id(), request.key());
        if (question == null || !"ATTEMPT".equals(question.state)) throw conflict("Question no longer owns this attempt");
        String json = mapper.writeValueAsString(detail);
        String nextPrompt = null, nextDetail = null, nextNodes = null;
        long nextPayload = run.payloadCharacters();
        if (json.length() <= MAX_QUESTION_CHARACTERS) {
            var layout = payloads.parseLayout(question.nodeCodes);
            String fullPrompt = payloads.decodePrompt(layout, question.prompt);
            nextPrompt = layout.encoded() ? question.prompt : payloads.encodePrompt(fullPrompt);
            nextDetail = payloads.encodeDetail(json, fullPrompt);
            nextNodes = payloads.encodeNodes(layout.nodes());
            nextPayload = run.payloadCharacters() - storedCharacters(question.prompt, question.detailJson)
                    + storedCharacters(nextPrompt, nextDetail);
        }
        if (json.length() > MAX_QUESTION_CHARACTERS || nextPayload > MAX_RUN_CHARACTERS) {
            question.state = "FAILED"; question.error = "CHECKPOINT_STORAGE_LIMIT: response was not accepted; prior checkpoints remain intact";
            // Do not pretend a result was durably cached. Signal the pause outside this transaction.
            updateCheckpointOwner(claim, run, "PAUSED", run.payloadCharacters(), run.currentNode());
            return CheckpointCompletion.STORAGE_LIMIT;
        }
        question.nodeCodes = nextNodes; question.prompt = nextPrompt; question.detailJson = nextDetail; question.state = state;
        question.error = bounded(detail.getError(), 2048);
        if (AnalysisCheckpointSession.isFunctionalQuestion(request.key()) && Set.of("SUCCESS", "CLARIFICATION", "UNASSESSED", "FAILED").contains(state))
            supersedeReadyFunctionalPackets(run, request);
        updateCheckpointOwner(claim, run, "FAILED".equals(state) ? "PAUSED" : "RUNNING",
                nextPayload, run.currentNode());
        return CheckpointCompletion.ACCEPTED;
    }

    /** Only explicitly reopened or deferred READY work overrides retained human clarifications. */
    @Transactional
    public List<List<com.taxonomy.reformulation.Statement.SourceSpan>> pendingFunctionalPackets(Claim claim) {
        var owner = checkpointOwner(claim, false);
        if (owner.operationId() != null) return List.of();
        var pending = readyFunctionalQuestions(owner.id());
        if (pending.isEmpty()) return List.of();
        var request = frozenFunctionalRequest(owner.id());
        var packets = new LinkedHashSet<List<com.taxonomy.reformulation.Statement.SourceSpan>>();
        for (var question : pending) {
            var packet = FunctionalClarificationEvidence.packet(question, request.getBusinessText(), request.getAnalysisLanguage());
            if (packet.isEmpty()) throw conflict("Pending functional source evidence no longer matches its frozen request");
            packets.add(packet);
        }
        return List.copyOf(packets);
    }

    /** Reconstruct committed packet answers after a crash before the result commit, without provider work. */
    @Transactional
    public List<AnalysisCheckpointSession.FunctionalAnswer> functionalAnswers(Claim claim) {
        var owner = checkpointOwner(claim, false);
        if (owner.operationId() != null) return List.of();
        var rows = em.createQuery("select q.questionKey, q.inputHash, q.provider, q.nodeCodes, q.prompt, q.detailJson, q.state from AnalysisQuestionCheckpoint q "
                        + "where q.run.id=:id and q.questionKey like 'F%' and q.state in ('SUCCESS','CLARIFICATION','UNASSESSED') "
                        + "and q.detailJson is not null order by q.startedAt, q.questionKey", Object[].class)
                .setParameter("id", owner.id()).getResultList();
        if (rows.isEmpty()) return List.of();
        var request = frozenFunctionalRequest(owner.id());
        var answers = new ArrayList<AnalysisCheckpointSession.FunctionalAnswer>();
        for (var row : rows) {
            var layout = payloads.parseLayout((String) row[3]);
            var prompt = payloads.decodePrompt(layout, (String) row[4]);
            var question = new AnalysisCheckpointSession.Question((String) row[0], (String) row[1], (String) row[2], layout.nodes(), prompt);
            var packet = FunctionalClarificationEvidence.packet(question, request.getBusinessText(), request.getAnalysisLanguage());
            if (packet.isEmpty()) throw conflict("Retained functional source evidence no longer matches its frozen request");
            var detail = questionDetail((String) row[3], (String) row[4], (String) row[5]);
            if (detail.getRawResponse() != null && !detail.getRawResponse().isBlank())
                answers.add(new AnalysisCheckpointSession.FunctionalAnswer(packet, detail.getRawResponse(), "UNASSESSED".equals(row[6])));
        }
        return List.copyOf(answers);
    }

    private void supersedeReadyFunctionalPackets(CheckpointOwner owner, AnalysisCheckpointSession.Question current) {
        if (owner.operationId() != null) return;
        var pending = readyFunctionalQuestions(owner.id());
        if (pending.isEmpty()) return;
        var request = frozenFunctionalRequest(owner.id());
        var covered = FunctionalClarificationEvidence.packet(current, request.getBusinessText(), request.getAnalysisLanguage());
        if (covered.isEmpty()) return;
        for (var earlier : pending) {
            if (earlier.key().equals(current.key()) || !earlier.provider().equals(current.provider())) continue;
            var packet = FunctionalClarificationEvidence.packet(earlier, request.getBusinessText(), request.getAnalysisLanguage());
            if (packet.isEmpty() || !covered.containsAll(packet)) continue;
            int updated = em.createQuery("update AnalysisQuestionCheckpoint q set q.state='SUPERSEDED' where q.run.id=:id and q.questionKey=:key and q.state='READY'")
                    .setParameter("id", owner.id()).setParameter("key", earlier.key()).executeUpdate();
            if (updated != 1) throw conflict("Functional retry was superseded");
            detachQuestion(owner.id(), earlier.key());
        }
    }

    private AnalysisRequest frozenFunctionalRequest(String id) {
        String json = em.createQuery("select r.requestJson from AnalysisContinuationRun r where r.id=:id", String.class)
                .setParameter("id", id).getSingleResult();
        return mapper.readValue(json, AnalysisRequest.class);
    }

    private List<AnalysisCheckpointSession.Question> readyFunctionalQuestions(String id) {
        var rows = em.createQuery("select q.questionKey, q.inputHash, q.provider, q.nodeCodes, q.prompt from AnalysisQuestionCheckpoint q "
                        + "where q.run.id=:id and q.state='READY' and q.questionKey like 'F%' order by q.startedAt, q.questionKey", Object[].class)
                .setParameter("id", id).getResultList();
        return rows.stream().map(row -> {
            var layout = payloads.parseLayout((String) row[3]);
            return new AnalysisCheckpointSession.Question((String) row[0], (String) row[1], (String) row[2],
                    layout.nodes(), payloads.decodePrompt(layout, (String) row[4]));
        }).toList();
    }

    @Transactional(readOnly = true)
    public String state(Claim claim) {
        // Called at every cooperative checkpoint, often several times per question.
        // Read only the current authority, never hydrate the frozen result/catalogue
        // or reuse an entity cached before another transaction cancelled the run.
        var rows = em.createQuery("select r.state, r.claimUntil, r.localLeaseUntil from AnalysisContinuationRun r "
                        + "where r.id=:id and r.claimToken=:token", Object[].class)
                .setParameter("id", claim.id()).setParameter("token", claim.token()).getResultList();
        if (rows.isEmpty()) return "CANCELLED";
        Object[] row = rows.getFirst();
        return localLeaseExpired((Long) row[1], (Long) row[2]) ? "CANCELLED" : (String) row[0];
    }

    @Transactional(readOnly = true)
    public String distributedState(Claim claim, String operationId) {
        return em.createQuery("select r.state from AnalysisContinuationRun r where r.id=:id and r.claimToken=:token and r.clusterOperationId=:operation and r.claimUntil>=:now", String.class)
                .setParameter("id", claim.id()).setParameter("token", claim.token()).setParameter("operation", operationId)
                .setParameter("now", System.currentTimeMillis()).getResultList().stream().findFirst().orElse("CANCELLED");
    }

    @Transactional(readOnly = true)
    public RelationSearchReport previousRelations(Claim claim) {
        var rows = em.createQuery("select r.resultJson from AnalysisContinuationRun r where r.id=:id and r.claimToken=:token", String.class)
                .setParameter("id", claim.id()).setParameter("token", claim.token()).getResultList();
        if (rows.isEmpty() || rows.getFirst() == null) return null;
        return resultPayload(rows.getFirst()).getRelationSearchReport();
    }

    @Transactional(readOnly = true)
    public com.taxonomy.dto.FunctionalDesign previousFunctionalDesign(Claim claim) {
        var rows = em.createQuery("select r.resultJson from AnalysisContinuationRun r where r.id=:id and r.claimToken=:token", String.class)
                .setParameter("id", claim.id()).setParameter("token", claim.token()).getResultList();
        if (rows.isEmpty() || rows.getFirst() == null) return null;
        return resultPayload(rows.getFirst()).getFunctionalDesign();
    }

    /** Claimed, scalar accounting; only a legacy journal needs its saved report loaded once. */
    @Transactional
    public int relationCallsSpent(Claim claim) {
        return initializeRelationCalls(claim, checkpointOwner(claim, true));
    }

    /** The first admitted source grouping survives a crash even before any report is available. */
    @Transactional
    public int freezeRelationSourceCohort(Claim claim, int proposed) {
        if (proposed < 1 || proposed > 256) throw new IllegalArgumentException("Relation source cohort must be 1..256");
        var owner = checkpointOwner(claim, true);
        Integer saved = em.createQuery("select r.relationSourceCohortSize from AnalysisContinuationRun r where r.id=:id", Integer.class)
                .setParameter("id", claim.id()).getSingleResult();
        if (saved != null) return validSourceCohort(saved);
        em.flush();
        long now = checkpointTime(owner);
        int updated = em.createQuery("update AnalysisContinuationRun r set r.relationSourceCohortSize=:cohort, "
                        + "r.updatedAt=:now, r.version=r.version+1 where r.id=:id and r.claimToken=:token "
                        + "and r.state='RUNNING' and r.claimUntil>=:now and r.relationSourceCohortSize is null")
                .setParameter("cohort", proposed).setParameter("now", now).setParameter("id", claim.id())
                .setParameter("token", claim.token()).executeUpdate();
        if (updated == 1) return proposed;
        checkpointOwner(claim, true);
        Integer retained = em.createQuery("select r.relationSourceCohortSize from AnalysisContinuationRun r where r.id=:id", Integer.class)
                .setParameter("id", claim.id()).getSingleResult();
        if (retained == null) throw conflict("Source grouping no longer belongs to this claim");
        return validSourceCohort(retained);
    }

    private static int validSourceCohort(int cohort) {
        if (cohort < 1 || cohort > 256) throw new IllegalStateException("Invalid saved relation source cohort");
        return cohort;
    }

    /** Commits admission independently of a provider outcome, never from checkpoint attempt counts. */
    @Transactional
    public void beforeRelationCall(Claim claim, int maximum) {
        if (maximum < 0) throw new IllegalArgumentException("Relation call maximum must be nonnegative");
        var owner = checkpointOwner(claim, true);
        initializeRelationCalls(claim, owner);
        em.flush();
        long now = checkpointTime(owner);
        int updated = em.createQuery("update AnalysisContinuationRun r set r.relationCallsSpent=r.relationCallsSpent+1, "
                        + "r.updatedAt=:now, r.version=r.version+1 where r.id=:id and r.claimToken=:token "
                        + "and r.state='RUNNING' and r.claimUntil>=:now and r.relationCallsSpent<:maximum")
                .setParameter("now", now).setParameter("id", claim.id()).setParameter("token", claim.token())
                .setParameter("maximum", maximum).executeUpdate();
        if (updated == 0) {
            checkpointOwner(claim, true); // A lost claim is not a harmless exhausted allowance.
            throw new AnalysisCheckpointSession.DeferredException("TOTAL_CALL_BUDGET");
        }
    }

    /** Inspect the same counter as admission without initializing a historical ledger or advancing its revision. */
    @Transactional
    public int observedRelationCallsSpent(String id, WorkspaceContext scope) {
        String runId = scopedId(id, scope);
        Integer spent = em.createQuery("select r.relationCallsSpent from AnalysisContinuationRun r where r.id=:id", Integer.class)
                .setParameter("id", runId).getSingleResult();
        return recordedRelationCalls(runId, spent);
    }

    private int recordedRelationCalls(String id, Integer spent) {
        if (spent != null) {
            if (spent < 0) throw new IllegalStateException("Invalid saved relation call ledger");
            return spent;
        }
        String saved = em.createQuery("select r.resultJson from AnalysisContinuationRun r where r.id=:id", String.class)
                .setParameter("id", id).getSingleResult();
        var report = saved == null ? null : resultPayload(saved).getRelationSearchReport();
        if (report == null) return 0;
        var budget = report.budget() != null || report.progress() == null ? report.budget() : report.progress().budget();
        return budget == null ? Math.max(0, report.totalCalls()) : budget.spentCalls();
    }

    private int initializeRelationCalls(Claim claim, CheckpointOwner owner) {
        int baseline = recordedRelationCalls(claim.id(), owner.relationCallsSpent());
        if (owner.relationCallsSpent() != null) return baseline;
        em.flush();
        long now = checkpointTime(owner);
        int updated = em.createQuery("update AnalysisContinuationRun r set r.relationCallsSpent=:spent, "
                        + "r.updatedAt=:now, r.version=r.version+1 where r.id=:id and r.claimToken=:token "
                        + "and r.state='RUNNING' and r.claimUntil>=:now and r.relationCallsSpent is null")
                .setParameter("spent", baseline).setParameter("now", now).setParameter("id", claim.id())
                .setParameter("token", claim.token()).executeUpdate();
        if (updated == 1) return baseline;
        Integer initialized = checkpointOwner(claim, true).relationCallsSpent();
        if (initialized == null || initialized < 0) throw conflict("Relation call ledger no longer belongs to this claim");
        return initialized;
    }

    @Transactional
    public AnalysisResult complete(Claim claim, AnalysisResult result, List<TaxonomyNodeDto> tree) {
        return completeWithFallback(claim, result, () -> tree);
    }

    /** The admitted catalogue is authoritative; only legacy results can need a fresh fallback. */
    @Transactional
    public AnalysisResult completeWithFallback(Claim claim, AnalysisResult result,
            java.util.function.Supplier<List<TaxonomyNodeDto>> fallbackTree) {
        return completeWithFallback(claim, result, fallbackTree, false, null);
    }

    private AnalysisResult completeWithFallback(Claim claim, AnalysisResult result,
            java.util.function.Supplier<List<TaxonomyNodeDto>> fallbackTree, boolean relationBudgetRetained,
            Map<String, Map<String, RootAssessment>> cancellationClarifications) {
        var run = em.find(AnalysisContinuationRun.class, claim.id(), LockModeType.PESSIMISTIC_WRITE);
        if (run == null || !Objects.equals(run.claimToken, claim.token())) throw claimConflict(claim, "Operation claim was superseded");
        long hardUntil = run.claimUntil;
        Long localLeaseUntil = run.localLeaseUntil;
        if (cancellationClarifications == null) requireLocalLease(hardUntil, localLeaseUntil);
        var previous = readResult(run);
        AnalysisRequest frozenRequest = mapper.readValue(run.requestJson, AnalysisRequest.class);
        if ("CANCELLED".equals(run.state) && previous != null && previous.getAnalysisCoverage() != null
                && "CANCELLED".equals(previous.getStatus())) {
            // The local search returns its accepted partial report after observing cancellation.
            // Only that report may enrich the canonical cancelled result; node evidence is immutable.
            retainRelationReport(run, previous, result.getRelationSearchReport());
            var design = result.getFunctionalDesign();
            if (design != null && design.matches(frozenRequest.getBusinessText()) && design.retains(previous.getFunctionalDesign()))
                previous.setFunctionalDesign(design);
            completeCopilot(frozenRequest, previous);
            writeResult(run, previous); em.flush();
            previous.setRecovery(view(run));
            return previous;
        }
        List<TaxonomyNodeDto> tree = previous != null && previous.getTree() != null
                ? previous.getTree() : fallbackTree.get();
        boolean relationsOnly = frozenRequest.getRelationSourceContinuationId() != null;
        boolean taxonomyExtension = frozenRequest.getTaxonomySourceContinuationId() != null;
        if (taxonomyExtension && previous != null) TaxonomyExtensionEvidence.preserve(previous, result);
        if (relationsOnly && previous != null && !sameNodeEvidence(previous, result))
            throw conflict("Relations work cannot replace retained node assessments or explanations");
        AnalysisScope analysisScope = frozenRequest.getAnalysisScope();
        result.setAnalysisScope(analysisScope);
        result.setAnalysisReasonLength(frozenRequest.getAnalysisReasonLength());
        result.setAnalysisLanguage(frozenRequest.getAnalysisLanguage());
        result.setModelBinding(frozenRequest.getModelBinding());
        // Keep accepted steps, but do not replace a resumed design with its older partial snapshot.
        var design = result.getFunctionalDesign();
        if (design != null && !design.matches(frozenRequest.getBusinessText()))
            throw conflict("Functional design differs from the admitted requirement source");
        var previousDesign = claim.previousFunctionalDesign() != null ? claim.previousFunctionalDesign()
                : previous == null ? null : previous.getFunctionalDesign();
        if (previousDesign != null && previousDesign.matches(frozenRequest.getBusinessText())
                && (design == null || !design.retains(previousDesign))) result.setFunctionalDesign(previousDesign);
        if (previous != null && result.getRelationSearchReport() == null)
            result.setRelationSearchReport(previous.getRelationSearchReport());
        if (!relationBudgetRetained)
            retainRelationBudget(run, result, previous == null ? null : previous.getRelationSearchReport());
        var metadata = failUncertainAttempts(run, questionMetadata(run));
        var open = openQuestions(metadata);
        if ("CANCELLED".equals(run.state)) result.setStatus("CANCELLED");
        else if (metadata.stream().anyMatch(q -> "FAILED".equals(q.state))) run.state = "PAUSED";
        else if ("ERROR".equals(result.getStatus()) || cooperativeInterruption(result.getErrorMessage())
                || result.getRelationSearchReport() != null && cooperativeInterruption(result.getRelationSearchReport().stopReason())) {
            // Runtime guards use these typed-reason prefixes at the existing result boundary.
            // A prior skipped question must not disguise unfinished independent work as complete.
            run.state = "STOPPED";
        } else if (metadata.stream().anyMatch(q -> "READY".equals(q.state))
                || relationBudgetStopped(result.getRelationSearchReport())) {
            run.state = "STOPPED";
        } else if (!open.isEmpty()) {
            run.state = "COMPLETED_WITH_GAPS"; result.setStatus("PARTIAL");
        } else run.state = "SUCCESS".equals(result.getStatus()) ? "COMPLETED" : "COMPLETED_WITH_GAPS";
        var mode = run.clusterOperationId != null || taxonomyExtension
                ? CheckpointEvidenceMode.RECONSTRUCTION : CheckpointEvidenceMode.COVERAGE;
        var rootClarifications = cancellationClarifications != null ? cancellationClarifications
                : retainCompletedQuestionEvidence(run, metadata, result, mode);
        if (!open.isEmpty() && !"CANCELLED".equals(result.getStatus()) && !"ERROR".equals(result.getStatus()))
            result.setStatus("PARTIAL");
        Map<String, AnalysisCoverage.Diagnostic> missing = new LinkedHashMap<>();
        for (var question : open) if (AnalysisCheckpointSession.isNodeQuestion(question.key())) {
            var clarifications = rootClarifications.getOrDefault(question.key(), Map.of());
            for (String node : question.nodes()) {
                var clarification = clarifications.get(node);
                missing.put(node, clarification == null
                        ? new AnalysisCoverage.Diagnostic((question.skipped() ? "LEFT_OPEN:" : "FAILED:") + question.key())
                        : clarification.coverageDiagnostic());
            }
        }
        // This is evidence metadata, never a new official catalogue node or an invented score.
        result.setTree(tree);
        if (previous != null && result.getArchitectureView() == null && previous.getArchitectureView() != null) {
            // A cooperative pause skips projection. Keep the last accepted view until projection can run again.
            result.setArchitectureView(previous.getArchitectureView());
            result.getArchitectureView().setRelationSearchReport(result.getRelationSearchReport());
        }
        String interruption = Set.of("PAUSED", "STOPPED", "CANCELLED").contains(run.state)
                ? "INTERRUPTED:" + run.state : null;
        if (relationsOnly && previous != null && previous.getAnalysisCoverage() != null) {
            result.setAnalysisCoverage(previous.getAnalysisCoverage());
            if (!"CANCELLED".equals(result.getStatus()) && (frozenRequest.isRelationSourcePartial()
                    || previous.getAnalysisCoverage().hasOpenEvaluations())) {
                result.setStatus("PARTIAL");
                if ("COMPLETED".equals(run.state)) run.state = "COMPLETED_WITH_GAPS";
            }
        } else result.setAnalysisCoverage(AnalysisCoverage.deriveWithDiagnostics(analysisScope.selectedTree(tree),
                result.getRawScores(), result.getScores(), missing, interruption));
        if (frozenRequest.isIncludeArchitectureView()) {
            result.setArchitectureView(com.taxonomy.analysis.usecase.PartialArchitectureProjection.complete(
                    result, result.getArchitectureView(), frozenRequest.getMaxArchitectureNodes()));
        }
        if (result.getArchitectureView() != null) {
            var view = result.getArchitectureView(); view.setAnalysisCoverage(result.getAnalysisCoverage());
            if (frozenRequest.getBusinessText() != null) view.setOriginalRequirementText(frozenRequest.getBusinessText());
            view.setAnalysisStatus(result.getStatus());
            if (!open.isEmpty()) {
                var notes = new ArrayList<>(view.getNotes() == null ? List.<String>of() : view.getNotes());
                notes.add("PARTIAL ANALYSIS / TEILANALYSE: " + open.size()
                        + " unassessed question(s); missing assessments are not negative findings. "
                        + String.join("; ", missing.keySet()));
                view.setNotes(notes);
            }
        }
        run.claimUntil = 0;
        if (localLeaseUntil != null) run.localLeaseUntil = 0L;
        run.updatedAt = System.currentTimeMillis(); em.flush();
        result.setRecovery(view(run));
        // The journal can change scope, coverage and terminal status after the use case ran.
        // Derive reports from this canonical result, including explicit skipped states.
        completeCopilot(frozenRequest, result);
        // Tree is retained: restoring against a later catalogue must not relabel old evidence.
        writeResult(run, result); em.flush();
        // Projection and serialization happen under the run lock. Roll back if they used up the lease.
        if (cancellationClarifications == null) requireLocalLease(hardUntil, localLeaseUntil);
        result.setRecovery(view(run));
        return result;
    }

    private enum CheckpointEvidenceMode { COVERAGE, RECONSTRUCTION, CANCELLATION }

    private Map<String, Map<String, RootAssessment>> retainCompletedQuestionEvidence(AnalysisContinuationRun run,
            List<QuestionMetadata> metadata, AnalysisResult result, CheckpointEvidenceMode mode) {
        // A root clarification has a typed diagnostic. Other unanswered and relation payloads remain opaque.
        var rootKeys = new HashSet<String>();
        for (var question : metadata) {
            if ("CLARIFICATION".equals(question.state) && AnalysisCheckpointSession.isNodeQuestion(question.key)
                    && question.error != null && question.error.startsWith(RootAssessmentEvidence.DIAGNOSTIC_PREFIX)) {
                rootKeys.add(question.key);
            }
        }
        boolean includeCategory = mode != CheckpointEvidenceMode.COVERAGE;
        if (!includeCategory && rootKeys.isEmpty()) return Map.of();
        String states = includeCategory ? "q.state='SUCCESS'" : "";
        if (!rootKeys.isEmpty()) states += (includeCategory ? " or " : "")
                + "(q.state='CLARIFICATION' and q.error like :rootDiagnostic escape '!')";
        var query = em.createQuery("select q.nodeCodes, q.prompt, q.detailJson, q.state, q.questionKey from AnalysisQuestionCheckpoint q "
                        + "where q.run.id=:id and (" + states + ") and q.detailJson is not null "
                        + "and q.questionKey not like 'R%' and q.questionKey not like 'F%' order by q.startedAt, q.questionKey", Object[].class)
                .setParameter("id", run.id);
        if (!rootKeys.isEmpty()) query.setParameter("rootDiagnostic", RootAssessmentEvidence.DIAGNOSTIC_PREFIX.replace("_", "!_") + "%");
        var raw = new LinkedHashMap<>(includeCategory ? result.getRawScores() : Map.<String, Double>of());
        var reasons = new LinkedHashMap<>(includeCategory && result.getReasons() != null
                ? result.getReasons() : Map.<String, String>of());
        var assessments = new LinkedHashMap<>(includeCategory ? result.getNodeAssessments()
                : Map.<String, List<RequirementNodeAssessment>>of());
        var siblingReviews = new java.util.ArrayList<>(result.getSiblingAssessmentReviews());
        var clarifications = new HashMap<String, Map<String, RootAssessment>>();
        for (Object[] row : query.getResultList()) {
            boolean clarification = "CLARIFICATION".equals(row[3]);
            String key = (String) row[4];
            if (clarification && !rootKeys.contains(key)) continue;
            String nodes = (String) row[0];
            var detail = questionDetail(nodes, (String) row[1], (String) row[2]);
            if (clarification) {
                if (!RootAssessmentEvidence.isClarificationFor(detail, payloads.parseLayout(nodes).nodes())) continue;
                clarifications.put(key, detail.getRootAssessments());
            }
            if (includeCategory && !clarification) siblingReviews.addAll(detail.getSiblingAssessmentReviews());
            var acceptedReasons = clarification ? RootAssessmentEvidence.clarificationReasons(detail) : detail.getReasons();
            if (mode == CheckpointEvidenceMode.CANCELLATION) {
                if (!clarification) {
                    raw.putAll(detail.getScores());
                    if (detail.getProvider() != null) result.setProvider(detail.getProvider());
                }
                if (acceptedReasons != null) reasons.putAll(acceptedReasons);
                assessments.putAll(detail.getNodeAssessments());
            } else if (mode == CheckpointEvidenceMode.RECONSTRUCTION) {
                if (!clarification) detail.getScores().forEach(raw::putIfAbsent);
                if (acceptedReasons != null) acceptedReasons.forEach(reasons::putIfAbsent);
                detail.getNodeAssessments().forEach(assessments::putIfAbsent);
            }
        }
        if (includeCategory) {
            result.setRawScores(raw); result.setReasons(reasons); result.setNodeAssessments(assessments);
            result.setSiblingAssessmentReviews(siblingReviews);
        }
        return clarifications;
    }

    private static void completeCopilot(AnalysisRequest request, AnalysisResult result) {
        result.setCopilot(request.isIncludeArchitectureView()
                ? new AnalysisCopilotService().analyze(result, request.getBusinessText()) : null);
    }

    private static boolean relationBudgetStopped(RelationSearchReport report) {
        if (report == null) return false;
        var reasons = Set.of("CALL_BUDGET", "TOTAL_CALL_BUDGET", "SOURCE_LIMIT", "WORK_LIMIT");
        return report.result().unfinished().stream().anyMatch(item -> reasons.contains(item.reason()))
                || report.warnings().stream().anyMatch(warning -> reasons.stream().anyMatch(warning::startsWith));
    }

    /** Select one identity before loading its potentially large catalogue, result and question evidence. */
    @Transactional(readOnly = true)
    public Optional<Snapshot> latestInteractive(WorkspaceContext scope, Long startedAfter) {
        requireScope(scope);
        var ids = em.createQuery("""
                        select r.id from AnalysisContinuationRun r
                        where r.username = :owner and r.workspaceId = :workspace
                          and r.repositoryId = :repository and r.branchName = :branch
                          and r.interactiveStartedAt > :startedAfter
                        order by r.interactiveStartedAt desc, r.id desc
                        """, String.class)
                .setParameter("owner", scope.username()).setParameter("workspace", scope.workspaceId())
                .setParameter("repository", scope.repositoryId()).setParameter("branch", scope.currentBranch())
                .setParameter("startedAfter", startedAfter == null ? Long.MIN_VALUE : startedAfter)
                .setMaxResults(1).getResultList();
        if (ids.isEmpty()) return Optional.empty();
        String id = ids.getFirst();
        return runningSnapshot(id, scope, false).or(() -> findEvidence(id, scope, true));
    }

    /** Read retained evidence without expiring claims, mutation locks or recovery bookkeeping writes. */
    @Transactional(readOnly = true)
    public Snapshot readEvidence(String id, WorkspaceContext scope) {
        return findEvidence(id, scope).orElseThrow(AnalysisContinuationStore::notFound);
    }

    @Transactional(readOnly = true)
    public java.util.Optional<Snapshot> findEvidence(String id, WorkspaceContext scope) {
        return findEvidence(id, scope, false);
    }

    private Optional<Snapshot> findEvidence(String id, WorkspaceContext scope, boolean omitRunningResult) {
        requireScope(scope);
        var run = em.find(AnalysisContinuationRun.class, requireId(id));
        if (run == null || !matchesScope(run.username, run.workspaceId, run.branchName, run.repositoryId, scope))
            return java.util.Optional.empty();
        return Optional.of(snapshot(run, omitRunningResult));
    }

    /** Poll without reading the frozen catalogue. Expired claims still follow the normal recovery path. */
    @Transactional
    public Snapshot observe(String id, WorkspaceContext scope) {
        requireScope(scope);
        return runningSnapshot(requireId(id), scope, true).orElseGet(() -> read(id, scope, true));
    }

    private record RunningObservation(String owner, String workspace, String branch, String repository,
            long version, String node, String request, String clusterId, String operationId,
            long deadline, Long lease) { }

    private Optional<Snapshot> runningSnapshot(String id, WorkspaceContext scope, boolean checkExpiry) {
        var query = em.createQuery("""
                select r.username, r.workspaceId, r.branchName, r.repositoryId, r.version, r.currentNode,
                       r.requestJson, r.clusterOperationId, r.interactiveOperationId, r.claimUntil, r.localLeaseUntil
                  from AnalysisContinuationRun r where r.id = :id and r.state = 'RUNNING'
                """, RunningObservation.class).setParameter("id", id);
        if (checkExpiry) query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        var row = query.getSingleResultOrNull();
        if (row == null) return Optional.empty();
        authorize(row.owner(), row.workspace(), row.branch(), row.repository(), scope);
        if (checkExpiry && (row.lease() == null ? row.deadline() < System.currentTimeMillis()
                : localLeaseExpired(row.deadline(), row.lease()))) return Optional.empty();
        return Optional.of(new Snapshot(view(id, row.version(), "RUNNING", row.node()), null,
                mapper.readValue(row.request(), AnalysisRequest.class), row.clusterId(), row.operationId()));
    }

    @Transactional
    public Snapshot read(String id, WorkspaceContext scope) {
        return read(id, scope, false);
    }

    private Snapshot read(String id, WorkspaceContext scope, boolean omitRunningResult) {
        var run = scoped(id, scope); expire(run); em.flush();
        return snapshot(run, omitRunningResult);
    }

    private Snapshot snapshot(AnalysisContinuationRun run, boolean omitRunningResult) {
        var recovery = view(run);
        boolean running = "RUNNING".equals(recovery.state());
        return new Snapshot(recovery, running && omitRunningResult ? null : readResult(run, recovery),
                mapper.readValue(run.requestJson, AnalysisRequest.class), run.clusterOperationId,
                running ? run.interactiveOperationId : null);
    }

    /** Accepted clarifications replay unchanged; every other unresolved attempt needs its own decision. */
    @Transactional
    public boolean hasBlockingBudgetQuestions(String id, WorkspaceContext scope) {
        return hasBlockingBudgetQuestions(id, scope, null, List.of());
    }

    @Transactional
    public boolean hasBlockingBudgetQuestions(String id, WorkspaceContext scope, String functionalSource,
            List<com.taxonomy.dto.FunctionalDesign.Clarification> clarifications) {
        String runId = scopedId(id, scope);
        // Inspect persisted states, not error-message prefixes in a saved display DTO.
        if (em.createQuery("select count(q) from AnalysisQuestionCheckpoint q where q.run.id=:id "
                        + "and q.state not in ('SUCCESS','CLARIFICATION','DECOMPOSED','READY','SUPERSEDED')", Long.class)
                .setParameter("id", runId).getSingleResult() > 0) return true;
        var functional = em.createQuery("select q.questionKey, q.inputHash, q.provider, q.nodeCodes, q.prompt, q.detailJson from AnalysisQuestionCheckpoint q where q.run.id=:id "
                        + "and q.state='CLARIFICATION' and q.questionKey like 'F%'", Object[].class)
                .setParameter("id", runId).getResultList();
        if (functional.isEmpty()) return false;
        Object[] frozen = em.createQuery("select r.requestJson, r.resultJson from AnalysisContinuationRun r where r.id=:id", Object[].class)
                .setParameter("id", runId).getSingleResult();
        var request = mapper.readValue((String) frozen[0], AnalysisRequest.class);
        var result = frozen[1] == null ? null : resultPayload((String) frozen[1]);
        var design = result == null ? null : result.getFunctionalDesign();
        if (design == null || !Objects.equals(functionalSource, design.sourceSha256())
                || !design.clarifications().equals(clarifications) || !design.matches(request.getBusinessText())) return true;
        for (var question : functional) {
            var layout = payloads.parseLayout((String) question[3]);
            if (!layout.nodes().isEmpty()) return true;
            var prompt = payloads.decodePrompt(layout, (String) question[4]);
            var detail = questionDetail((String) question[3], (String) question[4], (String) question[5]);
            if (!FunctionalClarificationEvidence.matches((String) question[0], (String) question[1], (String) question[2],
                    prompt, detail, design, request.getBusinessText(), request.getAnalysisLanguage())) return true;
        }
        return false;
    }

    @Transactional
    public Snapshot cancel(String id, WorkspaceContext scope) {
        return cancelLocked(scoped(id, scope), null, null, false);
    }
    /** Cluster cancellation carries the bound identity and already committed aggregate relation evidence. */
    @Transactional
    public Snapshot cancel(String id, WorkspaceContext scope, AnalysisResult aggregate) {
        var run = scoped(id, scope);
        String operationId = aggregate.getAnalysisOperationId();
        if (operationId == null || !operationId.equals(run.clusterOperationId))
            throw conflict("Operation claim was superseded");
        var result = readResult(run);
        boolean relationBudgetRetained = result != null && aggregate.getRelationSearchReport() != null;
        if (result != null) {
            result.setAnalysisOperationId(operationId);
            if (aggregate.getViewContext() != null) result.setViewContext(aggregate.getViewContext());
            retainRelationReport(run, result, aggregate.getRelationSearchReport());
            writeResult(run, result);
        }
        return cancelLocked(run, null, null, relationBudgetRetained);
    }
    private void retainRelationReport(AnalysisContinuationRun run, AnalysisResult result, RelationSearchReport report) {
        if (report == null) return;
        var request = mapper.readValue(run.requestJson, AnalysisRequest.class);
        if (!Objects.equals(report.originalSha256(), com.taxonomy.analysis.dag.RequirementReference.sha256(request.getBusinessText())))
            throw conflict("Relation evidence belongs to a different requirement");
        var previous = result.getRelationSearchReport();
        result.setRelationSearchReport(report);
        retainRelationBudget(run, result, previous);
        if (result.getArchitectureView() != null) result.getArchitectureView().setRelationSearchReport(result.getRelationSearchReport());
    }
    /** Scheduler grants may include cached answers; only the claimed ledger measures new provider work. */
    private static void retainRelationBudget(AnalysisContinuationRun run, AnalysisResult result,
            RelationSearchReport previous) {
        var report = result.getRelationSearchReport();
        if (report == null || report.budget() == null || run.relationCallsSpent == null) return;
        var budget = report.budget();
        int beforeExecution = budget.spentCalls() - budget.newCalls();
        if (Objects.equals(previous, report) && previous.budget() != null
                && previous.budget().spentCalls() <= run.relationCallsSpent)
            beforeExecution = previous.budget().spentCalls();
        result.setRelationSearchReport(report.withBudget(budget.withSpentCalls(run.relationCallsSpent, beforeExecution)));
        if (result.getArchitectureView() != null)
            result.getArchitectureView().setRelationSearchReport(result.getRelationSearchReport());
    }
    /** Retry only resets extension-attempt diagnostics; original node notes and gaps remain authoritative. */
    private void resetRelationAttempt(AnalysisResult result, AnalysisRequest request) {
        var report = result.getRelationSearchReport();
        var relationWarnings = new HashSet<String>();
        if (report != null) {
            relationWarnings.addAll(report.warnings());
            report.result().unfinished().stream().filter(item -> !item.question().isBlank())
                    .map(item -> item.sourceId() + ": " + item.question()).forEach(relationWarnings::add);
        }
        result.setWarnings(result.getWarnings().stream().filter(warning -> !relationAttemptMessage(warning)
                && !relationWarnings.contains(warning)).collect(java.util.stream.Collectors.toCollection(ArrayList::new)));
        String error = result.getErrorMessage();
        if (relationAttemptMessage(error) || report != null && (Objects.equals(error, report.stopReason())
                || Objects.equals(error, AnalysisStoppedException.primaryRelationDiagnostic(report.stopReason(), null))))
            result.setErrorMessage(null);
        result.setStatus(request.isRelationSourcePartial() ? "PARTIAL" : "SUCCESS");
    }
    private boolean relationAttemptMessage(String message) {
        return message != null && (message.startsWith("RELATION_SEARCH_PARTIAL:") || message.startsWith("RELATION_EVALUATION_FAILED:"));
    }
    private boolean sameNodeEvidence(AnalysisResult expected, AnalysisResult offered) {
        return expected != null && offered != null && expected.getRawScores().equals(offered.getRawScores())
                && expected.getScores().equals(offered.getScores())
                && expected.getReasons().equals(offered.getReasons())
                && expected.getNodeAssessments().equals(offered.getNodeAssessments())
                && new HashSet<>(expected.getSiblingAssessmentReviews()).equals(new HashSet<>(offered.getSiblingAssessmentReviews()))
                && Objects.equals(expected.getScoreSemanticsFingerprintSha256(), offered.getScoreSemanticsFingerprintSha256())
                && mapper.writeValueAsString(expected.getTree()).equals(mapper.writeValueAsString(offered.getTree()));
    }

    /** Legacy in-flight rows can recover the tree only after its full semantic identity is verified. */
    @Transactional
    public Snapshot cancel(String id, WorkspaceContext scope, List<TaxonomyNodeDto> tree, String signature) {
        return cancelLocked(scoped(id, scope), tree, signature, false);
    }
    private Snapshot cancelLocked(AnalysisContinuationRun run, List<TaxonomyNodeDto> fallbackTree, String signature,
            boolean relationBudgetRetained) {
        var result = readResult(run);
        if (!"COMPLETED".equals(run.state) && (!"CANCELLED".equals(run.state)
                || result == null || result.getAnalysisCoverage() == null)) {
            if (result == null || result.getTree() == null) {
                if (fallbackTree == null || !Objects.equals(signature, run.inputHash))
                    throw conflict("The original catalogue snapshot is unavailable; restore its matching context before deciding");
                result = new AnalysisResult(Map.of(), fallbackTree);
                var frozenRequest = mapper.readValue(run.requestJson, AnalysisRequest.class);
                result.setAnalysisReasonLength(frozenRequest.getAnalysisReasonLength());
                result.setAnalysisLanguage(frozenRequest.getAnalysisLanguage());
                result.setModelBinding(frozenRequest.getModelBinding());
            }
            // The run lock serializes this snapshot with finish(). An accepted cancellation
            // includes every earlier committed success and admits no later provider answer.
            var rootClarifications = retainCompletedQuestionEvidence(run, questionMetadata(run), result,
                    CheckpointEvidenceMode.CANCELLATION);
            result.setErrorMessage("CANCELLED: completed question evidence preserved; remaining assessments are unknown");
            run.state = "CANCELLED";
            // complete() remains inside this short transaction and marks unfinished attempts
            // uncertain, derives coverage from the frozen tree and persists the entire result.
            result = completeWithFallback(new Claim(run.id, run.claimToken, null), result,
                    result::getTree, relationBudgetRetained, rootClarifications);
        }
        return new Snapshot(view(run), result, mapper.readValue(run.requestJson, AnalysisRequest.class), run.clusterOperationId);
    }
    @Transactional
    public LlmCallDetail detail(String id, String key, WorkspaceContext scope) {
        var run = scoped(id, scope);
        var question = question(run, key);
        if (question == null) throw notFound();
        var detail = questionDetail(question.nodeCodes, question.prompt, question.detailJson);
        if (detail == null) detail = new LlmCallDetail();
        detail.setPrompt(payloads.decodePrompt(payloads.parseLayout(question.nodeCodes), question.prompt));
        if (detail.getError() == null) detail.setError(question.error);
        return detail;
    }
    @Transactional
    public void interrupted(Claim claim) {
        if (claim.renewable()) {
            interruptLocal(claim);
            return;
        }
        var run = em.find(AnalysisContinuationRun.class, claim.id(), LockModeType.PESSIMISTIC_WRITE);
        if (run != null && Objects.equals(run.claimToken, claim.token()) && "RUNNING".equals(run.state)) {
            run.state = "STOPPED"; run.claimUntil = 0; run.updatedAt = System.currentTimeMillis();
            markUncertain(run);
        }
    }
    /** Revokes a local token and reports whether it still authorized worker failure settlement. */
    @Transactional
    public boolean interruptLocal(Claim claim) {
        var run = em.find(AnalysisContinuationRun.class, claim.id(), LockModeType.PESSIMISTIC_WRITE);
        if (run == null || !Objects.equals(run.claimToken, claim.token()) || run.localLeaseUntil == null
                || !localWorkState(run.state) || run.claimUntil == 0) return false;
        boolean live = !localLeaseExpired(run.claimUntil, run.localLeaseUntil);
        revokeLocal(run);
        return live;
    }

    private AnalysisContinuationRun scoped(String id, WorkspaceContext scope) {
        requireScope(scope);
        var run = em.find(AnalysisContinuationRun.class, requireId(id), LockModeType.PESSIMISTIC_WRITE);
        if (run == null) throw notFound(); authorize(run, scope); return run;
    }
    private String scopedId(String id, WorkspaceContext scope) {
        requireScope(scope);
        String runId = requireId(id);
        // Keep the same scope check and row lock as a full read, without hydrating
        // the frozen request, result and catalogue just to inspect question states.
        var rows = em.createQuery("select r.username, r.workspaceId, r.branchName, r.repositoryId "
                        + "from AnalysisContinuationRun r where r.id=:id", Object[].class)
                .setParameter("id", runId).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        if (rows.isEmpty()) throw notFound();
        Object[] row = rows.getFirst();
        authorize((String) row[0], (String) row[1], (String) row[2], (String) row[3], scope);
        return runId;
    }
    private record CheckpointOwner(String id, long version, long payloadCharacters, String currentNode, String operationId,
            Integer relationCallsSpent, long hardUntil, Long localLeaseUntil) { }
    private CheckpointOwner checkpointOwner(Claim claim, boolean requireUnexpired) {
        // The same row lock as cancellation/completion, but no result/request LOB hydration.
        var rows = em.createQuery("select r.version, r.payloadCharacters, r.currentNode, r.state, r.claimToken, r.claimUntil, "
                        + "r.clusterOperationId, r.relationCallsSpent, r.localLeaseUntil "
                        + "from AnalysisContinuationRun r where r.id=:id", Object[].class)
                .setParameter("id", claim.id()).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        if (rows.isEmpty()) throw claimConflict(claim, "Operation no longer owns its execution claim");
        Object[] row = rows.getFirst();
        if (!Objects.equals(row[4], claim.token())) throw claimConflict(claim, "Operation no longer owns its execution claim");
        long hardUntil = (Long) row[5];
        Long localLeaseUntil = (Long) row[8];
        requireLocalLease(hardUntil, localLeaseUntil);
        if (!"RUNNING".equals(row[3]) || (localLeaseUntil == null && requireUnexpired && System.currentTimeMillis() > hardUntil))
            throw conflict("Operation no longer owns its execution claim");
        return new CheckpointOwner(claim.id(), (Long) row[0], (Long) row[1], (String) row[2], (String) row[6],
                (Integer) row[7], hardUntil, localLeaseUntil);
    }
    private void updateCheckpointOwner(Claim claim, CheckpointOwner run, String state, long payload, String currentNode) {
        // Commit the question and its bookkeeping atomically. Bulk updates explicitly advance
        // the same optimistic version used by decisions; the locked row and token stay bound.
        em.flush();
        int updated = em.createQuery("update AnalysisContinuationRun r set r.state=:state, r.payloadCharacters=:payload, "
                        + "r.currentNode=:node, r.updatedAt=:now, r.version=r.version+1 "
                        + "where r.id=:id and r.claimToken=:token and r.version=:version and r.state='RUNNING'")
                .setParameter("state", state).setParameter("payload", payload).setParameter("node", currentNode)
                .setParameter("now", checkpointTime(run)).setParameter("id", run.id())
                .setParameter("token", claim.token()).setParameter("version", run.version()).executeUpdate();
        if (updated != 1) throw conflict("Question claim was superseded");
    }
    private AnalysisQuestionCheckpoint question(AnalysisContinuationRun run, String key) {
        return question(run.id, key);
    }
    private AnalysisQuestionCheckpoint question(String runId, String key) {
        return key == null ? null : em.find(AnalysisQuestionCheckpoint.class, runId + ":" + key);
    }
    private AnalysisCheckpointSession.Checkpoint checkpoint(AnalysisQuestionCheckpoint q, AnalysisCheckpointSession.Question input) {
        var detail = questionDetail(q.nodeCodes, q.prompt, q.detailJson);
        return new AnalysisCheckpointSession.Checkpoint(new AnalysisCheckpointSession.Question(q.questionKey, input.inputHash(), input.provider(), input.nodes(), input.prompt()), q.state,
                detail, q.attempts != 0 || detail == null || detail.getDerivedRelationEvidence() == null);
    }
    private LlmCallDetail questionDetail(String nodeCodes, String prompt, String detail) {
        var layout = payloads.parseLayout(nodeCodes);
        if (detail == null) return null;
        String fullPrompt = payloads.decodePrompt(layout, prompt);
        return mapper.readValue(payloads.decodeDetail(layout, detail, fullPrompt), LlmCallDetail.class);
    }
    private static long storedCharacters(String prompt, String detail) {
        return (prompt == null ? 0L : prompt.length()) + (detail == null ? 0L : detail.length());
    }
    private List<AnalysisQuestionCheckpoint> questions(AnalysisContinuationRun run) {
        return em.createQuery("select q from AnalysisQuestionCheckpoint q where q.run.id=:id order by q.startedAt, q.questionKey", AnalysisQuestionCheckpoint.class)
                .setParameter("id", run.id).getResultList();
    }
    private boolean hasQuestionState(String runId, String state) {
        return !em.createQuery("select q.questionKey from AnalysisQuestionCheckpoint q where q.run.id=:id and q.state=:state", String.class)
                .setParameter("id", runId).setParameter("state", state).setMaxResults(1).getResultList().isEmpty();
    }
    private record QuestionInput(String questionKey, String inputHash, String provider, String nodeCodes, String state) { }
    private record QuestionMetadata(String key, String nodeCodes, String state, String error, int attempts) { }

    private List<QuestionMetadata> failUncertainAttempts(AnalysisContinuationRun run, List<QuestionMetadata> metadata) {
        var pending = metadata.stream().filter(q -> "ATTEMPT".equals(q.state)).toList();
        if (pending.isEmpty()) return metadata;
        String error = "OUTCOME_UNCERTAIN: interrupted call; the provider may have processed it";
        // The run row is locked by completion. Only the state/error change; all raw evidence stays byte-for-byte.
        em.flush();
        int updated = em.createQuery("update AnalysisQuestionCheckpoint q set q.state='FAILED', q.error=:error "
                        + "where q.run.id=:id and q.state='ATTEMPT'")
                .setParameter("id", run.id).setParameter("error", error).executeUpdate();
        if (updated != pending.size()) throw conflict("Question state was superseded");
        pending.forEach(q -> detachQuestion(run.id, q.key));
        return metadata.stream().map(q -> "ATTEMPT".equals(q.state)
                ? new QuestionMetadata(q.key, q.nodeCodes, "FAILED", error, q.attempts) : q).toList();
    }

    private void detachQuestion(String runId, String key) {
        // A question may already be managed by cancellation or recovery in this transaction.
        // Evict its stale state after the narrow update without initializing any deferred payload.
        em.detach(em.getReference(AnalysisQuestionCheckpoint.class, runId + ":" + key));
    }
    private List<QuestionMetadata> questionMetadata(AnalysisContinuationRun run) {
        return questionMetadata(run.id);
    }
    private List<QuestionMetadata> questionMetadata(String id) {
        // Status views need identities, scopes and outcomes, not opaque prompts or replies.
        return em.createQuery("select q.questionKey, q.nodeCodes, q.state, q.error, q.attempts "
                        + "from AnalysisQuestionCheckpoint q where q.run.id=:id order by q.startedAt, q.questionKey", Object[].class)
                .setParameter("id", id).getResultList().stream()
                .map(row -> new QuestionMetadata((String) row[0], (String) row[1], (String) row[2],
                        (String) row[3], ((Number) row[4]).intValue())).toList();
    }
    private List<AnalysisRecoveryView.OpenQuestion> openQuestions(AnalysisContinuationRun run) {
        return openQuestions(questionMetadata(run));
    }
    private List<AnalysisRecoveryView.OpenQuestion> openQuestions(List<QuestionMetadata> questions) {
        return questions.stream().filter(q -> Set.of("FAILED", "SKIPPED", "UNASSESSED", "CLARIFICATION").contains(q.state))
                .map(q -> new AnalysisRecoveryView.OpenQuestion(q.key,
                        payloads.parseLayout(q.nodeCodes).nodes(), q.error, q.attempts,
                        "SKIPPED".equals(q.state), q.error != null && q.error.startsWith("OUTCOME_UNCERTAIN"))).toList();
    }
    private AnalysisRecoveryView view(AnalysisContinuationRun run) {
        return view(run.id, run.version, run.state, run.currentNode);
    }
    private AnalysisRecoveryView view(String id, long version, String state, String node) {
        var all = questionMetadata(id);
        int complete = (int) all.stream().filter(q -> q.attempts > 0 && "SUCCESS".equals(q.state)).count();
        return new AnalysisRecoveryView(id, version, state, complete,
                all.stream().mapToInt(q -> q.attempts).sum(), node, openQuestions(all));
    }
    private void writeResult(AnalysisContinuationRun run, AnalysisResult result) {
        var request = mapper.readValue(run.requestJson, AnalysisRequest.class);
        // Historical requests can omit their source; only an available original can bind new evidence.
        String original = request.getBusinessText();
        if (original != null) result.freezeRequirementEvidence(original, request.getCandidateCohort());
        String json;
        try { json = PortableJsonPayloads.packSerialized(writer -> mapper.writeValue(writer, result), MAX_RESULT_CHARACTERS); }
        catch (java.io.IOException failure) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Analysis result exceeds or cannot satisfy the bounded durable result format; individual answers remain stored", failure);
        }
        if (json.length() > 12_000_000) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Analysis result exceeds the durable result limit; individual answers remain stored");
        run.resultJson = json;
    }
    private AnalysisResult readResult(AnalysisContinuationRun run) {
        return run.resultJson == null ? null : readResult(run, view(run));
    }
    private AnalysisResult readResult(AnalysisContinuationRun run, AnalysisRecoveryView recovery) {
        if (run.resultJson == null) return null;
        var result = resultPayload(run.resultJson);
        result.setRecovery(recovery); return result;
    }
    private AnalysisResult resultPayload(String stored) {
        try { return PortableJsonPayloads.read(stored, MAX_RESULT_CHARACTERS,
                reader -> mapper.readValue(reader, AnalysisResult.class)); }
        catch (java.io.IOException failure) { throw new IllegalStateException("Invalid durable analysis result payload", failure); }
    }
    private AnalysisResult withRecovery(AnalysisResult result, AnalysisContinuationRun run) {
        result.setRecovery(view(run)); return result;
    }
    private static boolean cooperativeInterruption(String message) {
        return message != null && (message.startsWith("MEMORY_PRESSURE:")
                || message.startsWith("TIME_LIMIT:") || message.startsWith("CALL_BUDGET:") || message.startsWith("CANCELLED:"));
    }
    private long databaseMillis() {
        // PostgreSQL's CURRENT_TIMESTAMP is the transaction start, potentially before a row-lock wait.
        return em.unwrap(org.hibernate.Session.class).doReturningWork(connection -> {
            String sql = switch (connection.getMetaData().getDatabaseProductName()) {
                case "PostgreSQL" -> "select clock_timestamp()";
                case "Microsoft SQL Server" -> "select SYSDATETIMEOFFSET()";
                case "Oracle" -> "select SYSTIMESTAMP from dual";
                case "HSQL Database Engine" -> "values (CURRENT_TIMESTAMP)";
                default -> throw new java.sql.SQLException("Unsupported analysis lease clock database");
            };
            try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
                if (!result.next()) throw new java.sql.SQLException("Analysis lease database clock missing");
                return result.getObject(1, OffsetDateTime.class).toInstant().toEpochMilli();
            }
        });
    }

    private void requireLocalLease(long hardUntil, Long leaseUntil) {
        if (localLeaseExpired(hardUntil, leaseUntil)) throw new LocalClaimLost();
    }

    private boolean localLeaseExpired(long hardUntil, Long leaseUntil) {
        return leaseUntil != null && Math.min(hardUntil, leaseUntil) <= databaseMillis();
    }

    private long checkpointTime(CheckpointOwner owner) {
        if (owner.localLeaseUntil() == null) return System.currentTimeMillis();
        long now = databaseMillis();
        if (Math.min(owner.hardUntil(), owner.localLeaseUntil()) <= now) throw new LocalClaimLost();
        return now;
    }

    private static boolean localWorkState(String state) {
        return "RUNNING".equals(state) || "PAUSED".equals(state);
    }

    private static ResponseStatusException claimConflict(Claim claim, String message) {
        return claim.renewable() ? new LocalClaimLost() : conflict(message);
    }

    private void expire(AnalysisContinuationRun run) {
        if (run.localLeaseUntil != null) {
            if (run.claimToken != null && localWorkState(run.state) && run.claimUntil != 0
                    && localLeaseExpired(run.claimUntil, run.localLeaseUntil)) revokeLocal(run);
        } else if ("RUNNING".equals(run.state) && run.claimUntil < System.currentTimeMillis()) {
            run.claimToken = null; run.state = "STOPPED"; markUncertain(run);
        }
    }

    private void revokeLocal(AnalysisContinuationRun run) {
        var metadata = questionMetadata(run);
        boolean uncertain = metadata.stream().anyMatch(question -> "ATTEMPT".equals(question.state()));
        if (uncertain) failUncertainAttempts(run, metadata);
        if (uncertain) run.state = "PAUSED";
        else if ("RUNNING".equals(run.state)) run.state = "STOPPED";
        run.claimToken = null; run.claimUntil = 0; run.localLeaseUntil = 0L;
        run.updatedAt = System.currentTimeMillis();
    }
    private void markUncertain(AnalysisContinuationRun run) {
        for (var q : questions(run)) if ("ATTEMPT".equals(q.state)) {
            q.state = "FAILED"; q.error = "OUTCOME_UNCERTAIN: interrupted attempt; the provider may have processed it. Explicit retry or leave-open is required";
            run.state = "PAUSED";
        }
    }
    private static void requireScope(WorkspaceContext scope) {
        if (scope == null || scope.username() == null || scope.username().isBlank()
                || scope.workspaceId() == null || scope.workspaceId().isBlank()
                || scope.currentBranch() == null || scope.currentBranch().isBlank())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An owned isolated workspace is required");
    }
    private static void authorize(AnalysisContinuationRun run, WorkspaceContext scope) {
        authorize(run.username, run.workspaceId, run.branchName, run.repositoryId, scope);
    }
    private static void authorize(String username, String workspaceId, String branchName, String repositoryId, WorkspaceContext scope) {
        if (!matchesScope(username, workspaceId, branchName, repositoryId, scope)) throw notFound();
    }
    private static boolean matchesScope(String username, String workspaceId, String branchName, String repositoryId, WorkspaceContext scope) {
        return username.equals(scope.username()) && workspaceId.equals(scope.workspaceId())
                && branchName.equals(scope.currentBranch()) && repositoryId.equals(scope.repositoryId());
    }
    private static String requireId(String id) {
        try { if (!UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException(); return id; }
        catch (RuntimeException invalid) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A canonical continuation UUID is required"); }
    }
    private static String bounded(String text, int limit) { return text == null ? null : text.substring(0, Math.min(text.length(), limit)); }
    private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Analysis continuation not found"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT, message); }
}
