/* Durable question recovery and viewport-visible Copilot feedback; no provider retry loop. */
(function () {
    'use strict';
    var C = window.__TaxonomyAnalysisSessionContext;
    if (!C || !window.TaxonomyRecoveryViewport) throw new Error('Recovery requires session and viewport modules');
    var S = C.S, busy = false, decisionBusy = false, liveWork = '';
    var generation = C.runtime.analysisGeneration || 0;
    var rejectedStartObservation = null;
    // Browser-only ownership. Never serialize callbacks or display generations with the draft.
    const refinements = new WeakMap();
    const restored = new WeakSet();
    const awaitingReceipt = new WeakSet();
    const sourceOwners = new WeakMap();
    function own(context, refinement, previous) {
        if (!refinement) return;
        if (refinement.previewMode) context.previewMode = refinement.previewMode;
        // Only this browser-owned run can advance its accepted projection.
        const entry = {owner:refinement, projectedEvidence:context.pendingNodeEvidence ?? currentNodeEvidence()};
        entry.canProjectProgress = () => entry.projectedEvidence === currentNodeEvidence();
        entry.rememberProgress = () => { entry.projectedEvidence = currentNodeEvidence(); };
        if (previous) {
            const sourceGeneration = generation;
            const restoreEvidence = evidence.captureProgress();
            entry.restoreSource = () => {
                if (context.workspaceId !== C.runtime.workspaceId || sourceGeneration !== (C.runtime.analysisGeneration || 0)
                        || C.runtime.invalidating || !entry.canProjectProgress()) return false;
                restoreEvidence();
                S.recoveryContext = previous.context;
                S.analysisRecovery = previous.recovery;
                window.TaxonomyBrowse?.renderView?.(S.taxonomyData,S.currentScores);
                return true;
            };
        }
        refinements.set(context, entry);
        refinement.signal.addEventListener('abort', function () {
            if (current() !== context || !refinements.has(context)) return;
            // Stop observing this continuation in the draft. Its server record remains recoverable.
            // Keeping the old pointer would let an edit-and-revert rehydrate a revoked result.
            if (!refinement.hasAcceptedResult?.() && !entry.restoreSource?.()) {
                S.recoveryContext = null; S.analysisRecovery = null;
            }
            refinements.delete(context);
            observer.clearTimer(); setBusy(false); remember(); ui.close(); update();
        }, {once:true});
    }
    var STORAGE = 'taxonomy.recovery.active.v1';
    function text(de, en) { return C.language() === 'de' ? de : en; }
    var ui = window.TaxonomyRecoveryViewport.mount({ text: text, open: open, cancel: cancel,
        scopeKey: function () { var c = current(); return c ? c.workspaceId + '/' + c.id : ''; } });
    function input() { return (document.getElementById('businessText')?.value || '').trim(); }
    function current() { return S.recoveryContext; }
    function observeDraftChanges(update) {
        return C.observeDraftChanges ? C.observeDraftChanges(update) : update();
    }
    function ownsContext(context) {
        return Boolean(context && (!refinements.has(context) || refinements.get(context).owner.current())
            && current() === context && context.workspaceId === C.runtime.workspaceId
            && generation === (C.runtime.analysisGeneration || 0) && !C.runtime.invalidating);
    }
    function inScope(context) { return ownsContext(context) && context.request.businessText === input(); }
    function canReviewCancellation(context) {
        var recovery = S.analysisRecovery;
        return ownsContext(context) && context.confirmed && recovery?.id === context.id
            && recovery.state === 'CANCELLED' && statusKnown()
            && sourceOwners.has(context) && sourceOwners.get(context)?.() !== false;
    }
    function stopped() { return S.analysisRecovery?.state === 'CANCELLED' || current()?.followupState === 'CANCELLED'; }
    function statusKnown() { return !current()?.syncState && !current()?.observationError; }
    function admissionRejected(context) {
        return Boolean(context && !context.confirmed && context.observationStatus === 404
            && [400,401,403,404,409,413,422,429].includes(context.rejectionStatus));
    }
    function decisionsAvailable() {
        return !busy && !decisionBusy && !current()?.evidenceConflict && statusKnown() && !observer.isReading(current())
            && ['PAUSED', 'STOPPED', 'COMPLETED_WITH_GAPS'].includes(S.analysisRecovery?.state);
    }
    function errorStatus(error) { return Number(error.httpStatus || error.status) || 0; }

    // Compose per-session services. Scoring and progress are loaded independently
    // of the session, so resolve those adapters only when a result arrives.
    const planning = window.TaxonomyRecoveryPlan.create({
        state:S, text, resolveRoots:scope => window.TaxonomyAnalysisScope?.roots?.(scope)
    });
    const {sameScope, sameBasis, extensionIntent, changesCandidateCohort} = planning;
    const evidence = window.TaxonomyRecoveryEvidence.create({
        state:S, runtime:C.runtime, sameScope,
        canHydrate:result => !C.canHydrateAnalysisResult || C.canHydrateAnalysisResult(result),
        acceptResult:(...args) => window.TaxonomyScoreState.acceptResult(...args)
    });
    const {currentNodeEvidence, rememberNodeEvidence, nodeEvidenceMatches, hasDisplayedEvidence,
        requestedScope, recordedPauseReason} = evidence;

    const observer = window.TaxonomyRecoveryObserver.create({
        state:S, text, inScope, statusKnown, errorStatus, isBusy:() => busy,
        read:c => request(c, ''), accept:acceptObservation,
        feedback:{ui, update, open},
        draft:{
            observe:observeDraftChanges, remember, save,
            evidence:() => C.currentAnalysisEvidence ? C.currentAnalysisEvidence() : currentNodeEvidence(),
            isClean:() => {
                const payload = C.currentPayload && C.comparable ? C.comparable(C.currentPayload()) : null;
                return payload !== null && (payload === C.runtime.lastSavedComparable
                    || payload === C.runtime.observedDraftComparable);
            }
        },
        progress:{
            owned:c => refinements.has(c), cancel,
            observe:(id, handlers) => window.TaxonomyAnalysisProgress?.observe?.(id, handlers),
            project:(context, snapshot) => {
                if (context.pendingNodeEvidence !== currentNodeEvidence()) return;
                observeDraftChanges(() => window.TaxonomyScoring?.projectProgress?.(snapshot, true,
                    projection => window.TaxonomyAnalysisPreview?.presentRecoveredProgress?.(context.id, projection),
                    () => { context.pendingNodeEvidence = currentNodeEvidence(); }));
            }
        }
    });
    const {refresh, stopObservation, observeProgress, scheduleRead} = observer;
    const presentation = window.TaxonomyRecoveryPresentation.create({
        state:S, document, ui, text, input,
        services:{
            analysisReady:() => window.TaxonomyStartupProgress?.analysisReady(),
            canConfigure:() => window.TaxonomyRoleSurface?.isAdministrator?.() && typeof window.navigateToPage === 'function',
            openSettings:() => window.navigateToPage('preferences'),
            diagnose:error => window.TaxonomyScoring?.explainDiagnostic?.(error),
            renderPrompt:(prompt, options) => window.TaxonomyPromptDisplay.render(prompt, options),
            refreshSummaries:scores => window.TaxonomyBrowse?.refreshContainerSummaries?.(scores),
            syncTreeItem:row => window.TaxonomyUtils?.syncTreeItemAccessibility?.(row)
        },
        activity:() => ({busy, liveWork, reading:observer.isReading(), activeRead:observer.isReading(current())}),
        policy:{inScope, ownsContext, canReviewCancellation, statusKnown, stopped, decisionsAvailable},
        actions:{refresh, run, startAnalysis, cancel, followups,
            readQuestion:(c, key) => request(c, '/questions/' + encodeURIComponent(key))}
    });
    const {renderCoverage, partialResultMessage, retainArchitecture} = presentation;
    function open() { return presentation.open(); }
    function setBusy(value) {
        busy = value;
        if (!value) liveWork = '';
        presentation.setBusy(value);
    }
    function remember() {
        try {
            var c = current();
            if (c) sessionStorage.setItem(STORAGE, JSON.stringify({ id: c.id, workspaceId: c.workspaceId,
                pendingRequest: c.confirmed ? undefined : c.request,
                pendingNodeEvidence: c.confirmed ? undefined : c.pendingNodeEvidence, previewMode: c.previewMode,
                noFollowups: c.noFollowups }));
            else sessionStorage.removeItem(STORAGE);
        } catch (ignored) { /* The durable server journal remains the authority. */ }
    }
    async function save(required) {
        remember();
        var session = window.TaxonomyAnalysisSession;
        if (session?.state?.().ready && session.saveNow) {
            try { if (await session.saveNow() === true) return true; }
            catch (ignored) { /* The draft UI retains the underlying persistence error. */ }
        }
        if (required) throw new Error(text(
            'Der abgeschlossene Folgeschritt konnte nicht gespeichert werden. Wiederholen versucht zuerst das Speichern, nicht die bereits erfolgreiche Abfrage.',
            'The completed follow-up could not be saved. Retry first persists its result, without repeating the successful request.'));
        return false;
    }
    async function request(context, suffix, method) {
        const api = window.TaxonomyAnalysisSessionApi;
        if (!suffix && api.observeContinuation) return api.observeContinuation(context.id, context.workspaceId);
        var response = await api.request(
            '/api/analysis-continuations/' + encodeURIComponent(context.id) + suffix,
            { method: method || 'GET', cache: 'no-store' }, context.workspaceId);
        if (!response.ok) {
            var problem = await response.json().catch(function () { return {}; });
            var error = new Error(String(problem.detail || problem.message || problem.error || 'HTTP ' + response.status));
            error.status = response.status; throw error;
        }
        return response.json();
    }
    function update() {
        var c = current();
        if (inScope(c) && !sourceOwners.has(c)) sourceOwners.set(c, window.TaxonomyApiClient?.captureWorkspaceSource?.());
        presentation.update(restored.has(c));
    }
    function hydrate(result, context, acceptSavedResult) {
        if (!result || !inScope(context)) return;
        const workingView = window.TaxonomyCandidateEvidence?.workingView?.(result) || result.architectureView;
        const adopted = evidence.install(result, context, {
            acceptSavedResult, projectedEvidence:refinements.get(context)?.projectedEvidence, workingView
        });
        if (!adopted) return false;
        window.TaxonomyAnalysisScope?.acceptResult?.(S.lastAnalysisScope);
        window.TaxonomyExport?.retainArchitectureCatalogue?.(workingView, result.tree, result.modelBinding);
        if (adopted.replaceReport) {
            window.TaxonomyScoring?.acceptRelationSearchReport?.(result, workingView);
        }
        window._taxonomyCurrentScores = S.currentScores;
        window._currentProvisionalRelations = result.provisionalRelations || [];
        window.TaxonomyBrowse?.renderView(S.taxonomyData, S.currentScores);
        window.TaxonomyScoring?.renderArchitectureView(S.currentArchView);
        window.TaxonomyAnalysis?.renderCopilotResult?.(S.currentCopilot);
        C.retainAnalysisReference?.(result, context.request);
        window.TaxonomyScoring?.renderSuggestedRelations(result.provisionalRelations || []);
        window.TaxonomyScoring?.renderAnalysisFeedback?.(result);
        return true;
    }
    function acceptObservation(c, result, acceptSavedResult) {
        const owner = refinements.get(c)?.owner;
        if (owner && result && (result.recovery?.id !== c.id
                || owner.acceptsRecovered?.(result) === false)) {
            c.evidenceConflict = true;
        } else if (hydrate(result, c, acceptSavedResult) && owner) {
            owner.reconcile(result);
            refinements.delete(c);
        } else if (owner && result && c.evidenceConflict) {
            owner.retainLocalEvidence?.(result.status);
        }
    }
    async function recoverDecision(context, error, ordinaryStart) {
        context.rejectionStatus = errorStatus(error) || null; context.rejectionMessage = error.message;
        context.decisionDiagnostic = error.message;
        context.recoveryEvent = context.rejectionStatus === 409 ? 'CONFLICT' : context.rejectionStatus ? 'REJECTED' : 'UNCONFIRMED';
        // Ordinary analysis already displays its HTTP error inline. Check whether
        // that fresh start has a saved run before interrupting navigation with a
        // recovery dialog. The identity and unknown-outcome guards stay intact.
        var deferDialog = Boolean(ordinaryStart && context.rejectionStatus && !context.confirmed);
        var startObservation = deferDialog ? {id: context.id, workspaceId: context.workspaceId, generation: generation} : null;
        rejectedStartObservation = startObservation;
        context.syncState = 'CHECKING'; update();
        if (!deferDialog) open();
        // Confirm the same identity without resubmitting the decision.
        await refresh({ afterDecision: true, deferDialog: deferDialog });
        var noSavedStart = deferDialog && !context.confirmed && context.observationStatus === 404;
        if (startObservation) startObservation.missing = noSavedStart;
        if (inScope(context) && !noSavedStart) open();
    }
    async function run(action, question, newOperation) {
        var c = current();
        if (!inScope(c) || busy || decisionBusy || stopped()) return;
        if (action !== 'START' && (!decisionsAvailable() || action === 'CONTINUE' && S.analysisRecovery?.state !== 'STOPPED')) {
            open(); return;
        }
        if (!window.TaxonomyAnalysisSession?.state?.().ready) {
            ui.error(text('Arbeitsbereich ist noch nicht bereit.', 'Workspace is not ready.')); return;
        }
        rejectedStartObservation = null;
        var body = Object.assign({}, c.request, { resumable: true, continuationId: c.id,
            analysisScope: requestedScope(c.request),
            continuationAction: action || 'START', continuationVersion: S.analysisRecovery?.version,
            continuationQuestion: Array.isArray(question) ? (question.length === 1 ? question[0] : null) : question || null,
            continuationQuestions: Array.isArray(question) && question.length > 1 ? question.slice() : [] });
        // Stored intent is server metadata. The public request always carries that
        // original work selection, never the accumulated result union.
        delete body.taxonomyRequestedScope;
        var restoreArchitecture = retainArchitecture(c, body.continuationAction);
        stopObservation(); restored.delete(c);
        ui.close(); setBusy(true); c.followupState = null; c.followups = {};
        c.recoveryEvent = null; c.decisionDiagnostic = null;
        S.analysisRecovery = Object.assign({}, S.analysisRecovery, { state: 'RUNNING' });
        update(); remember(); scheduleRead();
        try {
            let retainedLocalEvidence = false;
            const projection = refinements.get(c);
            const rememberProgress = () => {
                if (!inScope(c)) return;
                projection?.rememberProgress();
                c.pendingNodeEvidence = projection?.projectedEvidence ?? currentNodeEvidence();
            };
            rememberProgress();
            var promise = window.TaxonomyScoring.runAnalysis({ continuation: body, recoveryManaged: true,
                newOperation: newOperation === true, refinement: refinements.get(c)?.owner,
                onEvidenceConflict: () => { retainedLocalEvidence = true; },
                canProjectProgress: projection?.canProjectProgress || (() => c.pendingNodeEvidence === currentNodeEvidence()),
                rememberProgressEvidence: rememberProgress });
            restoreArchitecture();
            if (!promise || typeof promise.then !== 'function') throw new Error(text(
                'Die Analyse wurde von der Vorprüfung abgewiesen.', 'Analysis preflight rejected the start.'));
            // An unaccepted POST must not replace the durable draft. The first
            // progress receipt checkpoints it. Earlier exits use server discovery.
            awaitingReceipt.add(c);
            remember();
            var result = await promise;
            if (!inScope(c)) return;
            restoreArchitecture();
            if (!result?.recovery) throw new Error(text('Keine bestätigte Fortsetzungsantwort.', 'No confirmed continuation response.'));
            S.analysisRecovery = result.recovery;
            c.confirmed = true; c.syncState = null; c.recoveryEvent = null; c.decisionDiagnostic = null;
            c.observationError = null; c.observationStatus = null;
            if (retainedLocalEvidence) {
                c.evidenceConflict = true;
                refinements.get(c)?.owner.retainLocalEvidence?.(result.status);
                setBusy(false); update(); open(); await save();
                return;
            }
            refinements.delete(c);
            S.analysisCoverage = result.analysisCoverage;
            S.currentCopilot = result.copilot || null;
            S.currentModelBinding = result.modelBinding || null;
            rememberNodeEvidence(result, c);
            delete c.pendingNodeEvidence;
            S.lastAnalysisStatus = result.status || 'UNKNOWN';
            c.pauseReason = recordedPauseReason(result);
            setBusy(false); update(); await save();
            if (['PAUSED', 'STOPPED'].includes(result.recovery.state)) open();
            else if (result.recovery.state === 'COMPLETED' || result.recovery.state === 'COMPLETED_WITH_GAPS') {
                if (!c.noFollowups) await followups();
            }
            return result;
        } catch (error) {
            if (!inScope(c)) return;
            setBusy(false); await recoverDecision(c, error,
                newOperation === true && c.noFollowups && body.continuationAction === 'START');
            if (inScope(c) && admissionRejected(c)) {
                refinements.get(c)?.owner.rejected();
                refinements.delete(c);
            }
        } finally {
            awaitingReceipt.delete(c);
            if (inScope(c)) {
                observer.clearTimer();
                restoreArchitecture(); setBusy(false); update();
                if (S.analysisRecovery?.state === 'RUNNING') scheduleRead();
            }
        }
    }
    async function followups() {
        var c = current();
        if (!inScope(c) || busy || stopped() || c.evidenceConflict || !statusKnown()) return;
        // The durable server result already owns this work. Historical results
        // are displayed honestly; observing them never starts calculation POSTs.
        if ((S.analysisCoverage?.failedOrBlockedNodes || 0) > 0 || S.lastAnalysisStatus === 'PARTIAL'
                || S.analysisRecovery?.state === 'COMPLETED_WITH_GAPS' || S.analysisRecovery?.openQuestions?.length) {
            c.followupState = 'COMPLETED_WITH_GAPS';
            if (S.currentCopilot) window.TaxonomyAnalysis?.renderCopilotResult?.(S.currentCopilot);
            else window.TaxonomyAnalysis?.renderPartialCopilot?.(partialResultMessage());
        } else if (window.TaxonomyAnalysisScope?.restrictsGlobalAnalysis(S.lastAnalysisScope || c.request.analysisScope)) {
            c.followupState = 'COMPLETED_SCOPED';
            if (S.currentCopilot) window.TaxonomyAnalysis?.renderCopilotResult?.(S.currentCopilot);
            else window.TaxonomyAnalysis?.renderPartialCopilot?.(text(
                'Der gewählte Analyseumfang ist abgeschlossen. Globale Lücken, Muster und Empfehlungen benötigen eine vollständige Analyse mit Relationssuche.',
                'The selected analysis scope is complete. Global gaps, patterns and recommendations require a complete analysis with relation search.'));
        } else {
            c.followupState = S.currentCopilot?.state === 'COMPLETED' ? 'COMPLETED' : 'HISTORICAL';
            window.TaxonomyAnalysis?.renderCopilotResult?.(S.currentCopilot || null);
        }
        update();
    }
    async function stage(key, operation, label) {
        var c = current();
        if (!c) return operation(); // Compatibility path for explicitly entered manual scores.
        if (!inScope(c)) throw new Error(text('Laufkontext geändert.', 'Operation context changed.'));
        if (!statusKnown()) throw new Error(text('Lade zuerst den aktuellen Laufstatus.', 'Load the current run status first.'));
        if (stopped()) throw new Error(text('Lauf abgebrochen.', 'Run cancelled.'));
        c.followups = c.followups || {};
        var saved = c.followups[key];
        c.followupLabel = label || key; update();
        if (saved?.state !== 'SUCCESS') {
            var result = await operation();
            if (!inScope(c) || stopped()) throw new Error(text('Laufkontext geändert.', 'Operation context changed.'));
            // Retain successful work even if saving fails. Explicit retry saves it again;
            // dependent stages are not admitted until the checkpoint is confirmed durable.
            saved = c.followups[key] = { state: 'SUCCESS', result: result };
        }
        await save(true);
        if (!inScope(c) || stopped()) throw new Error(text('Laufkontext geändert.', 'Operation context changed.'));
        return saved.result;
    }
    async function cancel() {
        var c = current();
        if (!inScope(c) || decisionBusy) return;
        rejectedStartObservation = null;
        decisionBusy = true;
        try {
            var snapshot = await request(c, '/cancel', 'POST');
            if (!inScope(c)) return;
            S.analysisRecovery = snapshot.recovery;
            c.confirmed = true; c.syncState = null; c.recoveryEvent = null; c.decisionDiagnostic = null;
            c.observationError = null; c.observationStatus = null; c.observationKind = null;
            observeProgress(c, snapshot);
            c.followupState = snapshot.recovery.state === 'CANCELLED' ? 'CANCELLED' : null;
            if (!busy && snapshot.result) hydrate(Object.assign({}, snapshot.result, { recovery: snapshot.recovery,
                status: snapshot.recovery.state === 'CANCELLED' ? 'CANCELLED' : snapshot.result.status }), c);
            observer.clearTimer();
            ui.close(); update(); await save();
        } catch (error) { if (inScope(c)) await recoverDecision(c, error); }
        finally {
            decisionBusy = false;
            if (inScope(c) && !busy && ui.isOpen?.()) open();
        }
    }
    // Bind an already-applied ordinary response without re-reading, hydrating or
    // releasing Copilot follow-ups. The closure generation belongs to this result.
    function bindAnalysisResult(result, request, workspaceId) {
        var ready = window.TaxonomyAnalysisSession?.state?.();
        var recovery = result?.recovery, accepted = S.analysisRecovery;
        if (!ready?.ready || C.runtime.invalidating || !workspaceId
                || workspaceId !== C.runtime.workspaceId || ready.workspaceId !== workspaceId
                || !request || request.businessText !== input() || S.lastAnalyzedText !== request.businessText
                || request.resumable !== true || request.continuationAction !== 'START'
                || !recovery?.id || request.continuationId !== recovery.id
                || !Number.isSafeInteger(recovery.version) || recovery.version < 0
                || accepted?.id !== recovery.id || accepted.version !== recovery.version) return false;
        var context = { id: recovery.id, workspaceId: workspaceId,
            request: Object.assign({}, request), confirmed: true, noFollowups: true, followups: {} };
        context.pauseReason = recordedPauseReason(result);
        rememberNodeEvidence(result, context);
        observer.clearTimer();
        generation = C.runtime.analysisGeneration || 0;
        S.recoveryContext = context;
        setBusy(false); remember(); update();
        return true;
    }
    function currentRequest(manual, candidateReview) {
        var scope = window.TaxonomyAnalysisScope?.read() || { taxonomyRoots: [], mode: 'FULL' };
        return { businessText: input(), analysisLanguage: window.TaxonomyContentLanguage?.analysis(),
            includeArchitectureView: scope.mode !== 'TAXONOMIES_ONLY'
                && (!manual || Boolean(document.getElementById('includeArchitectureView')?.checked)),
            analysisScope: { ...scope, taxonomyRoots: (scope.taxonomyRoots || []).slice(), mode: scope.mode || 'FULL' },
            provider: document.getElementById('providerSelect')?.value || null,
            ...(candidateReview ? {candidateReview:true} : {}),
            ...window.TaxonomyArchitectureLifecycle?.selectedAnalysisModel?.() };
    }
    function matchesReviewSelection() {
        const source = current(), state = S.analysisRecovery?.state;
        if (!inScope(source) || !statusKnown() || !source.confirmed || source.evidenceConflict
                || !['RUNNING','PAUSED','STOPPED'].includes(state)) return false;
        const running = state === 'RUNNING';
        const scope = running ? source.request.analysisScope
            : S.lastAnalysisScope || source.acceptedAnalysisScope || source.request.analysisScope;
        try {
            const desired = currentRequest(true, true);
            return (running || nodeEvidenceMatches(source)) && sameBasis(source, desired)
                && sameScope(scope, desired.analysisScope);
        } catch (invalidSelection) { return false; }
    }
    function startPlan(manual, forceNew, candidateReview) {
        const source = current();
        return planning.startPlan({
            pending:discovery?.pending() || busy || decisionBusy,
            inScope:inScope(source), ready:statusKnown() && !observer.isReading(source),
            reviewCancellation:!forceNew && canReviewCancellation(source), forceNew, businessText:input(),
            nodeEvidenceMatches, readRequest:() => currentRequest(manual !== false, candidateReview === true)
        });
    }
    function newContinuationId() {
        if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID();
        if (typeof crypto !== 'undefined' && typeof crypto.getRandomValues === 'function')
            return '10000000-1000-4000-8000-100000000000'.replace(/[018]/g, function (value) {
                return (Number(value) ^ crypto.getRandomValues(new Uint8Array(1))[0] & 15 >> Number(value) / 4).toString(16);
            });
        throw new Error(text('Eine sichere Analysekennung ist nicht verfügbar.', 'A secure analysis identity is unavailable.'));
    }
    function admitExtension(requestBody, manual, id, refinement) {
        var source = current(), recovery = S.analysisRecovery, sourceStatus = S.lastAnalysisStatus;
        var intent = extensionIntent(requestBody, source, recovery);
        var target = {id:id || newContinuationId(), workspaceId:source.workspaceId, request:requestBody,
            pendingNodeEvidence:currentNodeEvidence(), noFollowups:Boolean(manual), followups:{}};
        own(target, refinement, {context:source,recovery:recovery});
        S.recoveryContext = target;
        S.analysisRecovery = {id:target.id, version:0, state:'NEW', completedCalls:0, openQuestions:[]};
        return Promise.resolve(run('START', null, false)).then(async function (result) {
            if (!result && inScope(target) && !target.confirmed
                    && [400, 403, 404, 409, 413, 422].includes(target.rejectionStatus)) {
                observer.clearTimer();
                source.extensionRejection = {intent:intent, message:target.rejectionMessage};
                S.recoveryContext = source; S.analysisRecovery = recovery; S.lastAnalysisStatus = sourceStatus;
                setBusy(false); remember(); update(); open(); ui.error(target.rejectionMessage); await save();
            }
            return result;
        });
    }
    function canReplaceGeneratedCandidate() {
        var source = current();
        return Boolean(source?.confirmed && source.request.candidateReview === true
            && source.workspaceId === C.runtime.workspaceId
            && generation === (C.runtime.analysisGeneration || 0) && !C.runtime.invalidating
            && nodeEvidenceMatches(source));
    }
    function confirmNewAnalysis(manual, plan, message) {
        var evidence = currentNodeEvidence(), source = current(), version = S.analysisRecovery?.version;
        var workspace = C.runtime.workspaceId, sourceGeneration = C.runtime.analysisGeneration;
        var requested = JSON.stringify(plan.request), execution = document.getElementById('analysisExecutionMode')?.value;
        ui.open(text('Neue Analyse', 'New analysis'), message, function () {}, [{id:'analysisRecoveryStartNew',
            label:text('Neue Analyse starten (ersetzt sichtbare Ergebnisse)', 'Start a new analysis (replaces visible results)'),
            handler:function () {
                if (current() !== source || S.analysisRecovery?.version !== version || currentNodeEvidence() !== evidence
                        || C.runtime.workspaceId !== workspace || C.runtime.analysisGeneration !== sourceGeneration
                        || document.getElementById('analysisExecutionMode')?.value !== execution) return;
                try {
                    if (JSON.stringify(currentRequest(manual !== false, plan.request.candidateReview === true)) !== requested) return;
                } catch (_) { return; }
                return startAnalysis(manual, true);
            }}]);
    }
    function startAnalysis(manual, forceNew, refinement) {
        var execution = document.getElementById('analysisExecutionMode');
        var targeted = !refinement
            && execution?.value === 'TARGETED' && !execution.closest?.('[hidden]');
        var plan = startPlan(manual, forceNew, targeted || refinement?.pins?.candidateReview === true);
        if (refinement) {
            if (!refinement.current() || !['NEW', 'EXTEND', 'RELATIONS'].includes(plan.kind)
                    || plan.kind === 'NEW' && !forceNew && hasDisplayedEvidence() && !canReplaceGeneratedCandidate()) return;
            Object.assign(plan.request, refinement.pins);
        }
        if (['OBSERVE','REUSE','REVIEW','CONFLICT'].includes(plan.kind)) {
            if (plan.kind === 'CONFLICT') current().evidenceConflict = true;
            window.TaxonomyBrowse?.showStatus(plan.kind === 'REUSE' ? 'info' : 'warning', plan.message);
            // The current button owns presentation, independently of the
            // restored source's follow-up policy. Ordinary reuse stays inline.
            if (plan.kind !== 'REUSE' || manual !== true) open();
            return;
        }
        var replaceTargeted = targeted && !forceNew && (changesCandidateCohort(plan)
            || plan.kind === 'NEW' && hasDisplayedEvidence() && !canReplaceGeneratedCandidate());
        if (plan.kind === 'UNBOUND' || replaceTargeted) {
            confirmNewAnalysis(manual, plan, replaceTargeted
                ? text('Die gezielte Kandidatenprüfung benötigt für diese Auswahl einen neuen Lauf. Er ersetzt die sichtbaren Ergebnisse; gespeicherte Analysen bleiben erhalten.',
                    'Targeted candidate review needs a new run for this selection. It replaces the displayed results; saved analyses are retained.')
                : plan.message);
            return;
        }
        if (plan.kind === 'INVALID') {
            window.TaxonomyBrowse?.showStatus('warning', plan.message);
            if (input()) window.TaxonomyAnalysisScope?.revealInvalidSelection?.();
            return;
        }
        var ready = window.TaxonomyAnalysisSession?.state?.();
        if (!ready?.ready || !ready.workspaceId) {
            window.TaxonomyBrowse?.showStatus('warning', text('Analyse ist noch nicht bereit.', 'Analysis is not ready.')); return;
        }
        if (targeted) {
            var preview = window.TaxonomyAnalysisPreview;
            var unavailable = TaxonomyI18n.t('analysis.execution.unavailable');
            var failed = function (error) {
                window.TaxonomyBrowse?.showStatus('warning', error?.message || unavailable);
            };
            if (!preview?.prepareAndRefine) { failed(); return; }
            window.TaxonomyBrowse?.showStatus('info', TaxonomyI18n.t('analysis.execution.preparing'));
            try {
                return Promise.resolve(preview.prepareAndRefine({forceNew:forceNew === true,manual:manual !== false})).catch(failed);
            } catch (error) { failed(error); return; }
        }
        var id;
        try { id = newContinuationId(); }
        catch (unavailable) { window.TaxonomyBrowse?.showStatus('warning', unavailable.message); return; }
        generation = C.runtime.analysisGeneration || 0;
        if (plan.kind === 'EXTEND' || plan.kind === 'RELATIONS') {
            var prefix = plan.kind === 'RELATIONS' ? 'relationSource' : 'taxonomySource';
            if (plan.kind === 'RELATIONS') plan.request.analysisScope = {...plan.request.analysisScope, mode:'FULL',
                taxonomyRoots:(S.lastAnalysisScope || current().acceptedAnalysisScope || current().request.analysisScope).taxonomyRoots.slice()};
            plan.request[prefix + 'ContinuationId'] = current().id;
            plan.request[prefix + 'Version'] = S.analysisRecovery.version;
            return admitExtension(plan.request, manual, id, refinement);
        }
        window.TaxonomyBrowse?.showStatus('info', plan.message);
        S.recoveryContext = {id:id, workspaceId:ready.workspaceId,
            noFollowups:Boolean(manual), request:plan.request, followups:{}};
        own(current(), refinement);
        S.currentCandidateCohortSize = null; S.currentRelationSearchReport = null;
        S.analysisRecovery = {id:current().id, version:0, state:'NEW', completedCalls:0, openQuestions:[]};
        return run('START', null, true);
    }
    function startCopilot() { return startAnalysis(false); }
    function startManagedAnalysis(refinement) { return startAnalysis(refinement?.manual !== false, refinement?.forceNew === true, refinement); }
    function extendRelations() {
        var source = current(), recovery = S.analysisRecovery;
        if (inScope(source) && (!statusKnown() || observer.isReading(source))) { open(); return; }
        if (busy || decisionBusy || !inScope(source) || !crypto?.randomUUID
                || source.request.analysisScope?.mode !== 'TAXONOMIES_ONLY'
                || !['COMPLETED', 'COMPLETED_WITH_GAPS'].includes(recovery?.state)
                || !Number.isSafeInteger(recovery.version) || !nodeEvidenceMatches(source)) return;
        var accepted = S.lastAnalysisScope || source.acceptedAnalysisScope || source.request.analysisScope;
        var request = Object.assign({}, source.request, {
            analysisScope: { ...accepted, taxonomyRoots: (accepted.taxonomyRoots || []).slice(), mode: 'FULL' },
            includeArchitectureView: true, relationSourceContinuationId: source.id, relationSourceVersion: recovery.version
        });
        delete request.taxonomySourceContinuationId; delete request.taxonomySourceVersion; delete request.taxonomyRequestedScope;
        return admitExtension(request, true);
    }
    function canDiscover() {
        return !busy && !decisionBusy && !observer.isReading() && !C.runtime.invalidating && !C.runtime.resetting
            && !C.runtime.restoring && !C.runtime.serverUnconfirmed && !C.runtime.conflict
            && window.TaxonomyAnalysisSession?.state?.().ready;
    }
    function discoveryEvidence() {
        return JSON.stringify([input(), current()?.id, S.analysisRecovery?.version,
            C.currentAnalysisEvidence?.() ?? currentNodeEvidence()]);
    }
    function canAdopt({request:saved, recovery}) {
        if (input() && input() !== saved.businessText) return false;
        if (current()) {
            const parent = saved.taxonomySourceContinuationId || saved.relationSourceContinuationId;
            return parent === current().id && recovery.id !== parent && nodeEvidenceMatches(current());
        }
        return !hasDisplayedEvidence() && !S.currentArchView && !S.currentCopilot;
    }
    function offerNewerRun(snapshot, accept) {
        if (!C.showActionAlert || !C.invalidate || current()?.id === snapshot.recovery.id) return;
        const running = snapshot.recovery.state === 'RUNNING';
        C.showActionAlert('info', running
            ? text('Eine neuere Analyse läuft auf dem Server.', 'A newer analysis is running on the server.')
            : text('Eine neuere Serveranalyse ist verfügbar.', 'A newer server analysis is available.'),
            text('Der gespeicherte Entwurf bleibt sichtbar. Öffnen ersetzt die Anzeige durch die neuere Analyse.',
                'The saved draft is still visible. Opening the newer analysis replaces the current view.'),
            [{id:'show-newer-analysis',label:text('Neuere Analyse öffnen','Open newer analysis'),handler:async () => {
                if (!accept()) return;
                C.invalidate({keepText:false, skipSave:true, silent:true, reason:'server-draft-changed'});
                generation = C.runtime.analysisGeneration || 0;
                window.TaxonomyBrowse?.clearStatus?.();
                await adopt(snapshot, C.runtime.workspaceId);
            }}], 'newer-analysis');
    }
    async function adopt(snapshot, workspaceId, pointer) {
        const {request: saved, recovery} = snapshot;
        const field = document.getElementById('businessText');
        const context = {id:recovery.id, workspaceId, request:saved, followups:{}, confirmed:true,
            pendingNodeEvidence:currentNodeEvidence(),
            noFollowups:Boolean(saved.relationSourceContinuationId || saved.taxonomySourceContinuationId
                || saved.analysisScope?.mode === 'TAXONOMIES_ONLY' || pointer?.noFollowups)};
        if (saved.candidateReview) context.previewMode = pointer?.previewMode || 'graph';
        observeDraftChanges(() => {
            if (field && !input()) field.value = saved.businessText;
            const scope = requestedScope(saved) || {};
            const payload = {analysisOptions:{provider:saved.provider, includeArchitectureView:saved.includeArchitectureView,
                executionMode:saved.candidateReview ? 'TARGETED' : 'EXHAUSTIVE', analysisMode:scope.mode,
                taxonomySelection:scope.taxonomyRoots?.length ? scope.taxonomyRoots : null,
                architectureFragments:scope.architectureFragments, publicAdministrationRevision:scope.publicAdministrationRevision}};
            if (C.restoreOptions) {
                C.runtime.restoredPayload = payload;
                C.restoreOptions(payload);
            }
            S.recoveryContext = context;
            S.analysisRecovery = recovery;
            if (recovery.state === 'RUNNING') S.lastAnalysisStatus = 'IN_PROGRESS';
        });
        restored.add(context);
        await refresh({snapshot});
        if (inScope(context)) remember();
    }
    const discovery = window.TaxonomyContinuationDiscovery?.create({
        runtime:C.runtime, available:canDiscover, captureEvidence:discoveryEvidence,
        read:(workspace, after) => window.TaxonomyAnalysisSessionApi.latestContinuation?.(workspace, after),
        canApply:canAdopt, apply:adopt, offer:offerNewerRun, onSettled:update,
        onFailure:() => window.TaxonomyBrowse?.showStatus?.('warning', text(
            'Der letzte Analysestand konnte nicht geladen werden. Prüfe die Verbindung und lade die Seite erneut.',
            'Could not load the last analysis. Check the connection and reload the page.'))
    });
    let restoreEpoch = 0;
    function invalidateDiscovery() { restoreEpoch++; discovery?.invalidate(); stopObservation(); }
    async function restore() {
        if (!canDiscover()) return;
        generation = C.runtime.analysisGeneration || 0;
        const epoch = ++restoreEpoch;
        let pointer;
        try { pointer = JSON.parse(sessionStorage.getItem(STORAGE)); } catch (ignored) { /* storage is optional */ }
        if (!pointer?.id || pointer.workspaceId !== C.runtime.workspaceId) pointer = null;
        const retained = current();
        if (inScope(retained) && (!pointer?.pendingRequest || pointer.id === retained.id || C.runtime.confirmedDraftUpdatedAt)) {
            update();
            // Only a rejected START checked on this page can skip a repeated observation.
            const missingRejectedStart = rejectedStartObservation?.missing
                && rejectedStartObservation.id === retained.id
                && rejectedStartObservation.workspaceId === retained.workspaceId
                && rejectedStartObservation.generation === generation && !retained.confirmed
                && retained.syncState === 'UNAVAILABLE' && retained.observationStatus === 404;
            restored.add(retained);
            if (!missingRejectedStart && await refresh() && inScope(retained) && C.runtime.confirmedDraftUpdatedAt
                    && S.analysisRecovery?.state !== 'RUNNING' && nodeEvidenceMatches(retained)) {
                // A just-admitted extension can be newer than the last saved parent draft.
                await discovery?.discover();
            }
            return;
        }
        // A versioned server draft (including an intentional reset) outranks an old tab.
        if (discovery && (C.runtime.confirmedDraftUpdatedAt || !pointer)) {
            if (!retained || C.runtime.confirmedDraftUpdatedAt) await discovery.discover();
            return;
        }
        if (!pointer) return;
        if (pointer.pendingRequest?.businessText === input()) {
            S.recoveryContext = {id:pointer.id, workspaceId:pointer.workspaceId, request:pointer.pendingRequest,
                pendingNodeEvidence:pointer.pendingNodeEvidence, previewMode:pointer.previewMode,
                noFollowups:Boolean(pointer.noFollowups), followups:{}, syncState:'CHECKING'};
            S.analysisRecovery = {id:pointer.id, version:0, state:'RUNNING', completedCalls:0, openQuestions:[]};
            update(); await refresh(); return;
        }
        const source = window.TaxonomyApiClient?.captureWorkspaceSource?.();
        const evidence = discoveryEvidence(), revision = C.runtime.confirmedDraftRevision;
        try {
            const snapshot = await request(pointer, '');
            if (epoch !== restoreEpoch || !canDiscover() || source?.() === false || retained !== current()
                    || generation !== (C.runtime.analysisGeneration || 0) || revision !== C.runtime.confirmedDraftRevision
                    || pointer.workspaceId !== C.runtime.workspaceId || evidence !== discoveryEvidence()
                    || snapshot.recovery?.id !== pointer.id || !Number.isSafeInteger(snapshot.recovery.version)
                    || !snapshot.request?.businessText?.trim()) return;
            if (input() && input() !== snapshot.request.businessText) return;
            if ((current() || C.runtime.preserveRestoredEvidence || C.runtime.analysisReference) && !canAdopt(snapshot)) return;
            await adopt(snapshot, pointer.workspaceId, pointer);
        } catch (ignored) { /* An inaccessible foreign/deleted operation never replaces the current draft. */ }
    }
    for (const event of ['taxonomy:analysis-invalidated', 'taxonomy:analysis-evidence-imported', 'taxonomy:analysis-draft-reset'])
        document.addEventListener(event, invalidateDiscovery);
    window.addEventListener?.('online', restore);
    window.addEventListener?.('pageshow', event => { if (event.persisted) restore(); });
    document.addEventListener('taxonomy:analysis-evidence-imported', function () {
        observer.clearTimer(); S.recoveryContext = null; S.analysisRecovery = null;
        generation = C.runtime.analysisGeneration || 0; setBusy(false); remember(); ui.close();
        // The imported coverage remains valid metadata; only the execution binding is discarded.
        update();
    });
    document.addEventListener('taxonomy:analysis-draft-restored', restore);
    document.addEventListener('taxonomy:analysis-source-ready', restore);
    document.addEventListener('taxonomy:view-rendered', renderCoverage);
    document.addEventListener('taxonomy:analysis-draft-reset', function () {
        observer.clearTimer(); S.recoveryContext = null; S.analysisRecovery = null; S.analysisCoverage = null; S.currentCandidateCohortSize = null; S.currentRelationSearchReport = null;
        generation = C.runtime.analysisGeneration || 0; setBusy(false); remember(); ui.close(); update();
    });
    document.getElementById('businessText')?.addEventListener('input', function () {
        invalidateDiscovery();
        if (current() && !inScope(current())) { observer.clearTimer(); setBusy(false); ui.close(); ui.update('', false, false); }
    });
    document.addEventListener('taxonomy:analysis-invalidated', function () {
        observer.clearTimer(); setBusy(false); ui.close(); ui.update('', false, false);
        remember();
    });
    // Observe live activity, without a timer which changes focus, scroll position or score values.
    document.addEventListener('taxonomy:analysis-progress', function (event) {
        if (!inScope(current()) || stopped()) return;
        var snapshot = event.detail;
        if (!busy) return;
        if (snapshot?.transport === 'artemis') {
            current().distributed = true; current().operationId = snapshot.operationId;
            observer.clearTimer();
        }
        if (awaitingReceipt.delete(current())) void save();
        liveWork = window.TaxonomyAnalysisProgress?.workSummary?.(snapshot) || '';
        if (snapshot?.node) S.analysisRecovery.currentNode = snapshot.node;
        update();
    });
    window.TaxonomyAnalysisSessionReady?.then(restore);
    window.TaxonomyAnalysisRecovery = { startCopilot: startCopilot, startManagedAnalysis: startManagedAnalysis,
        canReplaceGeneratedCandidate: canReplaceGeneratedCandidate,
        startPlan: startPlan, matchesReviewSelection: matchesReviewSelection,
        bindAnalysisResult: bindAnalysisResult,
        extendRelations: extendRelations, nodeEvidenceMatches: nodeEvidenceMatches, stage: stage, open: open,
        refresh: refresh, cancel: cancel, renderCoverage: renderCoverage, partialResultMessage: partialResultMessage,
        isRestoring: () => Boolean(discovery?.pending()),
        isManaged: function () { return inScope(current()); },
        isAdmissionRejected: function () { return inScope(current()) && admissionRejected(current()); },
        // Read-only presentation may retain the last confirmed observation during
        // a passive GET. Decision/write callers must keep using isStatusKnown.
        hasConfirmedObservation: function () {
            var context = current();
            return inScope(context) && context.confirmed === true
                && S.analysisRecovery?.id === context.id && statusKnown();
        },
        isStatusKnown: function () { return statusKnown() && !observer.isReading(current()); },
        hasOpenEvaluations: function () { return !statusKnown() || Boolean(S.analysisCoverage?.failedOrBlockedNodes)
            || Boolean(S.analysisRecovery?.openQuestions?.length)
            || ['PAUSED', 'STOPPED', 'CANCELLED', 'COMPLETED_WITH_GAPS'].includes(S.analysisRecovery?.state); } };
}());
