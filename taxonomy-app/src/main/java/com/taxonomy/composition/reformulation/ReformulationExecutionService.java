package com.taxonomy.composition.reformulation;

import com.taxonomy.extension.api.llm.ProviderId;

import com.taxonomy.analysis.reformulation.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.portfolio.reformulation.*;
import com.taxonomy.portfolio.reformulation.ReformulationDtos.*;
import com.taxonomy.portfolio.reformulation.ReformulationRecoveryService.Claim;
import com.taxonomy.portfolio.reformulation.ReformulationRecoveryService.Dispatch;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Service;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.ReformulationStepExecutor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Captured execution scope; recoverable dispatch never reads ambient authentication. */
@com.taxonomy.shared.features.ConditionalOnFeature({"portfolio"})
@Service
public class ReformulationExecutionService {
    private final ReformulationService proposals;
    private final FrozenReformulationEngine engine;
    private final CrossTaxonomyReconciler reconciler;
    private final LlmProviderConfig providers;
    private final AsyncTaskExecutor executor;
    private final ObjectMapper checkpointJson;
    private final ReformulationRecoveryService recovery;
    private final ReformulationUsageService usage;
    private final com.taxonomy.portfolio.service.ProjectProviderBinding providerBinding;
    private final String owner = UUID.randomUUID().toString();
    private final Map<String,LocalExecution> scheduled = new ConcurrentHashMap<>();
    private volatile boolean stopping;
    private String scanCursor = "";

    public ReformulationExecutionService(ReformulationService proposals,FrozenReformulationEngine engine,
            CrossTaxonomyReconciler reconciler,LlmProviderConfig providers,
            @Qualifier("portfolioAnalysisExecutor") AsyncTaskExecutor executor,ObjectMapper json,
            ReformulationRecoveryService recovery, ReformulationUsageService usage) {
        this(proposals,engine,reconciler,providers,executor,json,recovery,usage,com.taxonomy.portfolio.service.ProjectProviderBinding.NONE);
    }
    @org.springframework.beans.factory.annotation.Autowired
    public ReformulationExecutionService(ReformulationService proposals,FrozenReformulationEngine engine,
            CrossTaxonomyReconciler reconciler,LlmProviderConfig providers,
            @Qualifier("portfolioAnalysisExecutor") AsyncTaskExecutor executor,ObjectMapper json,
            ReformulationRecoveryService recovery, ReformulationUsageService usage,
            org.springframework.beans.factory.ObjectProvider<com.taxonomy.portfolio.service.ProjectProviderBinding> providerBindings) {
        this(proposals,engine,reconciler,providers,executor,json,recovery,usage,
                providerBindings.getIfAvailable(()->com.taxonomy.portfolio.service.ProjectProviderBinding.NONE));
    }
    private ReformulationExecutionService(ReformulationService proposals,FrozenReformulationEngine engine,
            CrossTaxonomyReconciler reconciler,LlmProviderConfig providers,AsyncTaskExecutor executor,ObjectMapper json,
            ReformulationRecoveryService recovery, ReformulationUsageService usage,
            com.taxonomy.portfolio.service.ProjectProviderBinding providerBinding) {
        this.proposals=proposals;this.engine=engine;this.reconciler=reconciler;this.providers=providers;this.executor=executor;
        this.recovery=recovery; this.usage=usage; this.providerBinding=java.util.Objects.requireNonNull(providerBinding);
        this.checkpointJson=json.rebuild().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
    }
    /**
     * Admission, run recording and the recoverable lease commit together: a bound project's
     * binding lock is held until the run is queued, so a concurrent binding change (e.g. closing
     * a product demo) cannot interleave. Local dispatch starts only after that commit.
     */
    @org.springframework.transaction.annotation.Transactional
    public Run start(Long projectId,Long requirementId,String proposalId,long expectedRevision,String actor,WorkspaceContext context) {
        if (stopping) throw new IllegalStateException("REFORMULATION_EXECUTOR_STOPPED");
        var proposal=proposals.get(projectId,requirementId,proposalId,actor,context);
        if(proposal.currentRevision().number()!=expectedRevision) throw new ReformulationPreconditionException();
        // A bound project (e.g. a product demo) uses exactly its admitted provider for the proposal's source version.
        var provider=providerBinding.admittedProvider(projectId,
                java.util.List.of(new com.taxonomy.portfolio.service.ProjectProviderBinding.Target(requirementId,proposal.baseline().sourceVersionId())),
                null,actor,context).map(ProviderId::new).orElseGet(providers::getActiveProviderId);
        String model=provider.equals(LlmProvider.LOCAL_ONNX.id())?"LOCAL_ONNX":model(provider);
        var frozen=proposal.baseline().frozenContext();
        String prompt=frozen.getOrDefault("reformulationPrompt",ReformulationPromptBuilder.template());
        var dispatch=recovery.enqueue(projectId,requirementId,proposalId,expectedRevision,provider.value(),model,
                frozen.getOrDefault("reformulationPromptVersion",ReformulationPromptBuilder.PROMPT_VERSION),
                frozen.getOrDefault("reformulationSchemaVersion",ReformulationPromptBuilder.SCHEMA_VERSION),prompt,
                ReconcilePromptBuilder.freeze(frozen),endpointHash(provider),actor,context,providers.captureProviderBinding(provider.value()));
        submitAfterCommit(dispatch);
        return proposals.runs(projectId,requirementId,proposalId,actor,context).stream()
                .filter(r->r.id().equals(dispatch.run().id())).findFirst().orElseThrow();
    }
    /** Bounded timer tick; the persistent row remains queued if the shared executor is full. */
    public synchronized void recoverAvailable(int maximumInFlight) {
        if (stopping) return;
        int remaining=maximumInFlight-scheduled.size();
        if(remaining<=0)return;
        var page=recovery.dueAfter(Math.min(remaining,100),scanCursor);
        scanCursor=page.isEmpty()?"":page.getLast().run().id();
        for(var dispatch:page) submit(dispatch);
    }
    public void heartbeat() {
        for (var entry : scheduled.entrySet()) {
            var local = entry.getValue();
            Claim token = local.claim();
            if (token == null) continue;
            try {
                if (!recovery.heartbeat(token)) retire(entry.getKey(), local);
            } catch (RuntimeException failure) {
                // The next successful DB-clock check decides ownership. Do not
                // replace authoritative lease time with a process-local clock.
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Reformulation lease renewal failed for run {}", entry.getKey());
            }
        }
    }
    /** Stop local dispatch promptly; valid database leases expire for restart recovery. */
    public void shutdown() {
        stopping = true;
        scheduled.forEach(this::retire);
    }
    private void retire(String id, LocalExecution local) {
        local.retire();
        scheduled.remove(id, local);
    }
    private void submitAfterCommit(Dispatch dispatch) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) { submit(dispatch); return; }
        // A rolled-back start leaves nothing to dispatch; the persisted lease stays recoverable otherwise.
        TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
            @Override public void afterCommit() { submit(dispatch); }
        });
    }
    private void submit(Dispatch dispatch) {
        if (stopping) return;
        String id = dispatch.run().id();
        var local = new LocalExecution();
        if (scheduled.putIfAbsent(id, local) != null) return;
        if (stopping) { retire(id, local); return; }
        try {
            executor.execute(() -> local.runOnce(() -> execute(dispatch, local),
                    () -> scheduled.remove(id, local)));
        }
        catch (org.springframework.core.task.TaskRejectedException rejected) { retire(id, local); }
    }
    /** A unique reservation per delivery, not just a run ID shared with its successor. */
    private static final class LocalExecution {
        private Thread runner;
        private Claim claim;
        private boolean entered;
        private boolean retired;
        private boolean finalizing;
        /** Own admission and cleanup in one command; never hold the monitor over I/O. */
        void runOnce(Runnable work, Runnable cleanup) {
            synchronized (this) {
                if (entered || retired) return;
                entered = true;
                runner = Thread.currentThread();
            }
            try {
                work.run();
            } finally {
                // Detach before releasing the reservation. A late retire must not
                // interrupt a thread already returned to its shared executor.
                synchronized (this) { runner = null; }
                cleanup.run();
            }
        }
        synchronized boolean attach(Claim token) {
            if (retired || runner == null || claim != null) return false;
            claim = Objects.requireNonNull(token);
            return true;
        }
        synchronized Claim claim() { return claim; }
        synchronized boolean retired() { return retired; }
        /** Called only after database authorization/lease locks, immediately before publication. */
        synchronized boolean beginFinalization() {
            if (retired || finalizing) return false;
            finalizing = true;
            return true;
        }
        synchronized void retire() {
            retired = true;
            // Interrupt while holding the local monitor: finish cannot detach and
            // return this thread to a shared executor between lookup and interrupt.
            // Finalization that already won under the DB locks is allowed to commit.
            // Shutdown never waits on network/DB I/O and must not interrupt that commit.
            if (runner != null && !finalizing) runner.interrupt();
        }
    }
    private void execute(Dispatch dispatch, LocalExecution local) {
        Claim token=null;
        try {
            if (stopping) return;
            token=recovery.claim(dispatch,owner).orElseThrow(()->com.taxonomy.portfolio.service.PortfolioException.conflict("REFORMULATION_CLAIM_REJECTED"));
            if (!local.attach(token)) {
                // The claim committed, but local retirement won before any work.
                // Release only this owner/epoch without finalizing the queued run.
                recovery.releaseUnadmitted(token);
                return;
            }
            var run=dispatch.run();
            try (var providerScope=providers.withRequestProvider(run.provider(),run.providerBinding())) {
                var provider=providers.requireRegisteredProvider(run.provider());
                if(provider.equals(LlmProvider.LOCAL_ONNX.id()) || !providers.isProviderConfigured(provider)
                        || providers.getProviderConfigurationError(provider)!=null || providers.isMockMode())
                    throw new IllegalStateException("PROVIDER_NOT_CONFIGURED");
                if(!run.model().equals(model(provider)) || !dispatch.endpointHash().equals(endpointHash(provider)))
                    throw new IllegalStateException("MODEL_CONFIGURATION_CHANGED");
                var proposal=recovery.source(dispatch);
                var baseline=proposal.baseline();var captured=new java.util.TreeMap<>(baseline.frozenContext());
                captured.put("reformulationPrompt",run.promptContent());captured.putAll(run.reconcileContext());
                captured.put("reformulationPromptVersion",run.promptVersion());captured.put("reformulationSchemaVersion",run.schemaVersion());
                var runBaseline=new com.taxonomy.reformulation.ReformulationBaseline(baseline.scope(),baseline.sourceVersionId(),baseline.originalText(),
                        baseline.originalTextHash(),baseline.snapshotId(),baseline.snapshotPayload(),captured,baseline.language(),baseline.algorithmVersion());
                var revision=proposal.currentRevision();
                var steps=checkpointExecutor(dispatch.projectId(),dispatch.requirementId(),proposal.id(),run,dispatch.actor(),dispatch.context(),token,local::retired);
                usage.activate(token);
                try (var journal = LlmTransportMeter.openJournal(usageJournal(token, local))) {
                    com.taxonomy.reformulation.ReformulationDocument reconciled;
                    if(!revision.impact().sectionIds().isEmpty()) {
                        var trace=proposals.runs(dispatch.projectId(),dispatch.requirementId(),proposal.id(),dispatch.actor(),dispatch.context()).stream()
                                .filter(r->r.resultRevision()!=null && r.candidate()!=null && r.resultRevision()<=revision.number())
                                .max(java.util.Comparator.comparingLong(Run::resultRevision)).map(r->r.candidate().reconciliation()).orElse(null);
                        var before=new com.taxonomy.reformulation.ReformulationDocument(revision.text(),revision.sections(),revision.statements(),revision.questions(),revision.validation(),java.util.List.of(),trace);
                        reconciled=engine.synthesizeAffected(runBaseline,before,revision.answers(),revision.impact(),steps);
                    } else {
                        var result=engine.synthesize(runBaseline,revision.statements(),revision.answers(),revision.questions(),steps);
                        reconciled=reconciler.reconcile(runBaseline,result,revision.answers(),revision.questions(),steps);
                    }
                    recovery.finish(token,reconciled,null,local::beginFinalization);
                }
            }
        } catch(RuntimeException failure) {
            // An unclaimed delivery cannot fail another worker. Expired owners also
            // cannot publish failures because finish verifies the exact epoch again.
            if(token==null)throw failure;
            recovery.finish(token,null,failureCode(failure),local::beginFinalization);
        }
    }
    private LlmTransportMeter.Journal usageJournal(Claim token, LocalExecution local) {
        return new LlmTransportMeter.Journal() {
            @Override public void started(LlmTransportMeter.Attempt attempt) {
                if (local.retired()) throw new IllegalStateException("REFORMULATION_EXECUTOR_STOPPED");
                usage.start(token, new ReformulationUsageService.Start(attempt.id(), attempt.invocationId(),
                        attempt.provider(), attempt.source().name(), attempt.retryIndex()));
                if (local.retired()) throw new IllegalStateException("REFORMULATION_EXECUTOR_STOPPED");
            }
            @Override public void completed(LlmTransportMeter.Attempt attempt, LlmTransportMeter.Observation result) {
                var values = result.usage();
                usage.complete(token, attempt.id(), new ReformulationUsageService.Completion(result.statusCode(), result.outcome().name(),
                        result.durationMillis(), values.inputTokens(), values.outputTokens(), values.totalTokens(),
                        values.cachedInputTokens(), values.reasoningTokens(), values.invalid()));
            }
        };
    }
    /** Legacy direct runs retain explicit cancel/retry; new dispatched runs use the lease-bound overload. */
    public ReformulationStepExecutor checkpoints(Long projectId,Long requirementId,String proposalId,Run run,String actor,WorkspaceContext context) {
        return checkpointExecutor(projectId,requirementId,proposalId,run,actor,context,null);
    }
    private ReformulationStepExecutor checkpointExecutor(Long projectId,Long requirementId,String proposalId,Run run,String actor,WorkspaceContext context,Claim token) {
        return checkpointExecutor(projectId,requirementId,proposalId,run,actor,context,token,() -> false);
    }
    private ReformulationStepExecutor checkpointExecutor(Long projectId,Long requirementId,String proposalId,Run run,String actor,WorkspaceContext context,Claim token,
            java.util.function.BooleanSupplier stopped) {
        var provider=providers.requireRegisteredProvider(run.provider());String endpoint=endpoint(provider);
        return ReformulationStepExecutor.of((kind,input,type,work)->{
            if (stopped.getAsBoolean()) throw new IllegalStateException("REFORMULATION_EXECUTOR_STOPPED");
            try (var providerScope=providers.withRequestProvider(run.provider(),run.providerBinding())) {
                if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("CHECKPOINT_EXECUTION_INSIDE_TRANSACTION");
                if(!run.model().equals(model(provider)) || !endpoint.equals(endpoint(provider)))throw new IllegalStateException("MODEL_CONFIGURATION_CHANGED");
                String fingerprint=StableIdentityHash.sha256Utf8(writer -> checkpointJson.writeValue(writer, Map.ofEntries(
                        Map.entry("format","reformulation-step-v1"),Map.entry("inputEncoding",ReformulationPromptBuilder.INPUT_ENCODING_VERSION),Map.entry("provider",provider.value()),Map.entry("model",run.model()),
                        Map.entry("endpointHash",StableIdentityHash.sha256(endpoint)),Map.entry("prompt",run.promptContent()),
                        Map.entry("promptVersion",run.promptVersion()),Map.entry("schemaVersion",run.schemaVersion()),
                        Map.entry("reconciliation",run.reconcileContext()),Map.entry("resultType",type.getName()),Map.entry("input",input))));
                if (run.providerBinding()!=null)
                    fingerprint=StableIdentityHash.sha256(fingerprint+"\n"+checkpointJson.writeValueAsString(run.providerBinding()));
                var cached=token==null?proposals.checkpoint(projectId,requirementId,proposalId,run.id(),kind,fingerprint,actor,context)
                        :recovery.checkpoint(token,kind,fingerprint);
                if(cached.isPresent())return checkpointJson.readValue(cached.get(),type);
                Object result=Objects.requireNonNull(work.get(),"Validated synthesis result is required");
                if (stopped.getAsBoolean()) throw new IllegalStateException("REFORMULATION_EXECUTOR_STOPPED");
                String payload=checkpointJson.writeValueAsString(result);
                String accepted=token==null?proposals.completeCheckpoint(projectId,requirementId,proposalId,run.id(),kind,fingerprint,payload,actor,context)
                        :recovery.completeCheckpoint(token,kind,fingerprint,payload);
                return checkpointJson.readValue(accepted,type);
            }
        });
    }
    private String endpointHash(ProviderId provider) {return StableIdentityHash.sha256(provider.equals(LlmProvider.LOCAL_ONNX.id())?"LOCAL_ONNX":endpoint(provider));}
    private String endpoint(ProviderId provider) {return provider.equals(LlmProvider.GEMINI.id())?providers.getGeminiUrl():providers.getOpenAiCompatibleUrl(provider);}
    private String model(ProviderId provider) {
        if (!provider.equals(LlmProvider.GEMINI.id())) return providers.getOpenAiCompatibleModel(provider);
        String path = java.net.URI.create(providers.getGeminiUrl()).getPath();
        int marker = path.lastIndexOf("/models/");
        String name = marker < 0 ? path : path.substring(marker + "/models/".length());
        int operation = name.indexOf(':');
        return operation < 0 ? name : name.substring(0, operation);
    }
    private static String failureCode(RuntimeException failure) {
        if(failure instanceof ProviderPluginUnavailableException unavailable)return unavailable.reason();
        if(failure instanceof LlmRateLimitException)return "PROVIDER_RATE_LIMIT";
        if(failure instanceof LlmTimeoutException)return "PROVIDER_TIMEOUT";
        if(failure instanceof LlmProviderException provider)return "PROVIDER_"+provider.getReason().name();
        if(failure instanceof IllegalArgumentException)return "INVALID_FROZEN_INPUT";
        String message=failure.getMessage();
        for(String code:new String[]{"INPUT_TOO_LARGE_FOR_PROVIDER","INVALID_MODEL_RESPONSE","PROVIDER_NOT_CONFIGURED","PROVIDER_TRANSPORT_FAILED","MODEL_CONFIGURATION_CHANGED","CHECKPOINT_EXECUTION_INSIDE_TRANSACTION","CHECKPOINT_RESULT_TOO_LARGE_OR_EMPTY","USAGE_RECORDING_UNAVAILABLE"})
            if(message!=null && message.startsWith(code))return code;
        return "SYNTHESIS_FAILED";
    }
}
