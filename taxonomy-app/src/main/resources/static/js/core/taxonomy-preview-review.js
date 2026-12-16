/* Per-editor review state. Both local owners and reattached readers publish through the same projection. */
(function () {
    'use strict';

    function projectScores(nodes, update, provisional) {
        const assessments = Object.create(null);
        for (const node of nodes) {
            const score = update.scores?.[node.code];
            if (!Number.isFinite(score) || score < 0 || score > 100) continue;
            if (provisional) {
                // Only project a provisional score with the same role and direct parent in this catalogue.
                const detail = update.details?.[node.code];
                const kind = node.analysisRole === 'PRODUCT' ? 'PRODUCT_SUITABILITY'
                    : node.parentCode ? 'HIERARCHICAL_RELEVANCE' : 'ROOT_RELEVANCE';
                if (detail?.kind !== kind || (detail.parentCode ?? null) !== (node.parentCode ?? null)
                    || detail.effectiveRelevance !== score) continue;
            }
            assessments[node.code] = {relevance:score / 100, state:'ASSESSED', reason:update.reasons?.[node.code]};
        }
        return assessments;
    }

    function matchesReviewModel(request, model) {
        return request?.candidateReview === true && request.expectedCatalogueRevision
            && request.expectedCatalogueRevision === model.catalogueRevision
            && (request.expectedCommit != null || request.expectedSemanticRevision != null)
            && (request.expectedCommit == null || request.expectedCommit === model.commit)
            && (request.expectedSemanticRevision == null || request.expectedSemanticRevision === model.semanticRevision);
    }

    function importedCatalogue(model) {
        return JSON.stringify([model.catalogueRevision, model.commit, model.semanticRevision]);
    }

    function widensScope(plan, state) {
        if (!['EXTEND','REUSE'].includes(plan?.kind)) return false;
        const requested = plan.request?.analysisScope?.taxonomyRoots;
        if (requested?.length === 0) return false;
        const retained = state?.lastAnalysisScope || state?.recoveryContext?.acceptedAnalysisScope
            || state?.recoveryContext?.request?.analysisScope;
        const priorRoots = retained?.taxonomyRoots;
        return !requested || !priorRoots?.length || priorRoots.some(root => !requested.includes(root));
    }

    function changesCandidateScope(plan, state) {
        if (!['REUSE','EXTEND','RELATIONS'].includes(plan?.kind)) return false;
        const prior = state?.lastAnalysisScope || state?.recoveryContext?.acceptedAnalysisScope
            || state?.recoveryContext?.request?.analysisScope;
        return JSON.stringify((prior?.taxonomyRoots || []).slice().sort())
            !== JSON.stringify((plan.request?.analysisScope?.taxonomyRoots || []).slice().sort());
    }

    function admission({plan, state, forceNew, priorCandidate, hasCandidates, needsProvider, available}) {
        // A new run clears the previous display. Keep that choice in the ordinary review workflow.
        const visibleEvidence = ['currentScores','currentRawScores','currentEffectiveScores','currentReasons',
            'currentNodeAssessments'].some(key => Object.keys(state?.[key] || {}).length > 0)
            || state?.currentRelationSearchReport?.sources?.length > 0;
        const replaces = plan?.kind === 'NEW' && visibleEvidence && !priorCandidate && forceNew !== true;
        const widened = widensScope(plan, state) || changesCandidateScope(plan, state);
        const legacyExtension = ['EXTEND','RELATIONS'].includes(plan?.kind) && !priorCandidate;
        const admitted = available && !needsProvider && hasCandidates && plan && ['NEW','EXTEND','RELATIONS'].includes(plan.kind)
            && !replaces && !widened && !legacyExtension;
        const key = !hasCandidates ? 'noComponents' : needsProvider ? 'manual' : !available ? 'unavailableRun'
            : replaces ? 'retained' : widened ? 'exactScope' : admitted ? 'ready' : 'review';
        return {admitted:Boolean(admitted), key};
    }

    // Only the managed scorer that binds this operation may publish updates.
    function createJob({source, scope, previewMode, manual, forceNew, current, canonical, reportFrom,
                        onProgress, onTerminal, onWithdraw, onChecking}) {
        const lifetime = new AbortController();
        let operation, cancelRun, finishRecovered, canonicalView, accepted = false, terminal = false, awaitingReview = false;
        const job = {
            signal:lifetime.signal,
            previewMode,
            forceNew,
            manual,
            expectedScope:{repositoryId:scope?.repositoryId, branch:scope?.branch, sourceCommit:source.commit},
            pins:{expectedCommit:source.commit, expectedSemanticRevision:source.semanticRevision,
                expectedCatalogueRevision:source.catalogueRevision, candidateReview:true},
            current() {
                return !lifetime.signal.aborted && current(job);
            },
            canOpenArchitecture() { return job.current() && terminal && canonicalView
                    && canonicalView === canonical(); },
            bind(id, cancel, finish) {
                if (!job.current() || terminal || operation || !id) return false;
                operation = id; cancelRun = cancel; finishRecovered = finish;
                return true;
            },
            hasAcceptedResult() { return accepted; },
            rejected() {
                if (!job.current() || terminal) return;
                terminal = true;
                onWithdraw('failed');
                finishRecovered?.('REJECTED');
            },
            retainLocalEvidence(status) {
                if (!job.current() || terminal || awaitingReview) return;
                awaitingReview = true;
                onWithdraw('review');
                finishRecovered?.(status);
            },
            acceptsRecovered(result) {
                return job.current() && Boolean(operation) && (!result?.analysisOperationId || result.analysisOperationId === operation);
            },
            reconcile(result) {
                if (!job.acceptsRecovered(result) || terminal) return;
                // The authenticated continuation journal has already admitted and hydrated this result.
                job.present(operation, {status:result.status, scores:result.effectiveScores || result.scores, reasons:result.reasons,
                    architecture:Boolean(result.architectureView),
                    relationSearchReport:reportFrom(result)});
                finishRecovered?.(result.status);
            },
            present(id, update) {
                if (!job.current() || !operation || id !== operation || terminal) return;
                if (awaitingReview && ['IN_PROGRESS','CHECKING'].includes(update.status)) return;
                if (update.status === 'CHECKING') return onChecking();
                if (update.status === 'IN_PROGRESS') return onProgress(update);
                terminal = true;
                accepted = true;
                canonicalView = update.architecture ? canonical() : null;
                onTerminal(update, Boolean(canonicalView));
            },
            abort() {
                if (lifetime.signal.aborted) return;
                lifetime.abort();
                if (!terminal && !awaitingReview) cancelRun?.();
            },
            // A bound operation may still be running after a lost START response.
            unbound() { return !terminal && !operation; }
        };
        return job;
    }

    function create({source, session, projectCandidates, candidatePolicy, applyReview,
                     onDecision, onStatus, onOpen, onProgressStart, onUnbound}) {
        let owner, attemptedBasis, presentedRun;
        let completedReview, importedReview, recoveredProgress, restoreCanonicalReview = true;

        function currentReview() {
            return completedReview && completedReview.basis === source.basis && source.matches(source.basis) && completedReview.entity === source.entity
                && completedReview.report === session.state?.currentRelationSearchReport
                && session.context?.isStale?.() !== true;
        }

        function restoredReview(model) {
            if (!restoreCanonicalReview) return null;
            const state = session.state, context = state?.recoveryContext, request = context?.request;
            const report = state?.currentRelationSearchReport, recovery = session.recovery;
            if (context?.confirmed !== true || !matchesReviewModel(request, model)
                || context.workspaceId !== session.workspace?.workspaceId
                || state.lastAnalyzedText !== source.text.trim() || request.businessText !== state.lastAnalyzedText
                || session.context?.matchesAnalysisReference?.() !== true) return null;
            if (['PAUSED','STOPPED'].includes(state.analysisRecovery?.state)) {
                if (recovery?.matchesReviewSelection?.() !== true) return null;
            } else {
                const plan = recovery?.startPlan?.(true,false,true);
                if (!plan?.request || !['REUSE','EXTEND','RELATIONS'].includes(plan.kind) || changesCandidateScope(plan,state)
                    || (plan.request.analysisScope?.mode || 'FULL') !== (request.analysisScope?.mode || 'FULL')) return null;
            }
            const projection = projectCandidates(model.nodes, report);
            if (!projection) return null;
            restoreCanonicalReview = false;
            attemptedBasis = source.basis;
            return {basis:source.basis,entity:source.entity,sourceKey:model.sourceKey,report,reviewedCount:projection.reviewedCount,assessments:projection.assessments};
        }

        function currentImport() {
            if (!importedReview) return false;
            const state = session.state;
            if (importedReview.report !== state?.currentRelationSearchReport || importedReview.binding !== state.currentModelBinding
                || importedReview.text !== state.lastAnalyzedText || importedReview.text !== source.text
                || importedReview.context !== source.importContext) {
                importedReview = null;
                return false;
            }
            return true;
        }

        function liveReviewContext() {
            const state = session.state, context = state?.recoveryContext, run = state?.analysisRecovery;
            const workspace = session.workspace;
            const account = session.account;
            if (!source.active || !workspace?.ready || !workspace.workspaceId || workspace.conflict
                || account?.analysisExecutionAllowed !== true || session.recovery?.isRestoring?.()
                || !context || context.evidenceConflict || (!owner?.current() && (!context.confirmed || context.syncState))
                || context.workspaceId !== workspace.workspaceId || !run?.id || run.id !== context.id
                || context.request?.candidateReview !== true || context.request.businessText !== source.text.trim()) return;
            return {context,run,key:JSON.stringify([account.username,context.workspaceId,run.id])};
        }

        function rememberPreviewMode(mode) {
            const review = liveReviewContext();
            if (!review || review.context.previewMode === mode) return;
            review.context.previewMode = mode;
            session.context?.queueSave?.();
        }

        function restoreLiveReview() {
            const review = liveReviewContext();
            if (!review || review.context.previewMode === 'closed') return;
            const {context,run,key} = review;
            if (presentedRun === key) return;
            const mode = ['graph','layers','tree'].includes(context.previewMode) ? context.previewMode : null;
            if (!mode && !['RUNNING','PAUSED','STOPPED'].includes(run.state)) return;
            // A later heartbeat must never undo a deliberate choice to close or change the view.
            presentedRun = key;
            if (!owner && !source.open) onOpen(mode || 'graph');
            attemptedBasis = source.basis;
        }

        function actionState({forceNew = false, manual = true, available, needsProvider}) {
            if (!source.confirmed || owner || recoveredProgress?.displayed) return;
            const {state, recovery} = session;
            const plan = available && !needsProvider ? recovery.startPlan(manual, forceNew === true, true) : null;
            const priorCandidate = candidatePolicy(state?.currentRelationSearchReport?.policy)
                && recovery?.canReplaceGeneratedCandidate?.() === true;
            const hasCandidates = source.confirmed.nodes.some(node => node.architectureCandidate === true);
            const decision = admission({plan, state, forceNew, priorCandidate, hasCandidates, needsProvider, available});
            if (!decision.admitted && !needsProvider && currentReview() && Number.isInteger(completedReview.reviewedCount)) {
                const status = state.analysisRecovery?.state;
                if (['COMPLETED', 'COMPLETED_WITH_GAPS', 'PAUSED', 'STOPPED'].includes(status)) {
                    const complete = status === 'COMPLETED' && state.lastAnalysisStatus !== 'PARTIAL';
                    decision.key = complete ? 'reviewedSuccess' : 'reviewedPartial';
                    decision.reviewedCount = completedReview.reviewedCount;
                }
            }
            return decision;
        }

        function canContinue(manual, forceNew) {
            const {state, recovery} = session;
            const plan = recovery?.startPlan(manual, forceNew, true);
            return ['EXTEND','RELATIONS'].includes(plan?.kind) && recovery?.canReplaceGeneratedCandidate?.() === true
                && !widensScope(plan, state) && !changesCandidateScope(plan, state);
        }

        function canOpenReview() {
            if (owner) return owner.canOpenArchitecture();
            return Boolean(currentReview() && session.state?.currentArchView
                && session.context?.matchesAnalysisReference?.());
        }

        function withdrawPending() {
            const retained = currentReview() && source.confirmed?.sourceKey === completedReview.sourceKey ? completedReview : null;
            applyReview(retained?.assessments || {}, retained?.report, false);
        }

        // Both an initiating tab and a reconnected reader project the same provisional
        // evidence. Only a separately confirmed result can become a completed review.
        function presentProgress(observer, update) {
            const latest = observer.pending?.sequence ?? observer.sequence;
            if (Number.isSafeInteger(update.sequence) && update.sequence <= latest) return false;
            if (!source.confirmed) {
                observer.pending = update;
                return false;
            }
            if (Number.isSafeInteger(update.sequence)) observer.sequence = update.sequence;
            const report = update.relationSearchReport;
            const key = report && JSON.stringify(report);
            if (key && key === observer.lastReview) return true;
            observer.lastReview = key;
            const reviewed = projectCandidates(source.confirmed.nodes, report);
            applyReview(reviewed?.assessments ?? projectScores(source.confirmed.nodes,update,true), reviewed ? report : null, true);
            onStatus({key:reviewed ? 'runningReview' : 'running', reviewedCount:reviewed?.reviewedCount});
            observer.displayed = true;
            return true;
        }

        function matchingRun(id) {
            const review = liveReviewContext();
            if (!review || !source.canReview || !source.open || owner || !source.matches(source.basis) || review.run.id !== id || review.run.state !== 'RUNNING'
                || session.recovery?.matchesReviewSelection?.() !== true
                || (source.confirmed ? !matchesReviewModel(review.context.request,source.confirmed) : !source.loading)) return null;
            return review.context;
        }

        function presentRecoveredProgress(continuationId, update) {
            if (update?.status !== 'IN_PROGRESS') return false;
            const context = matchingRun(continuationId);
            if (!context) return false;
            if (context !== recoveredProgress?.context) recoveredProgress = {context, sequence:-1};
            onProgressStart();
            return presentProgress(recoveredProgress,update);
        }

        function reconcileProgress() {
            const observer = recoveredProgress;
            if (!observer) return;
            if (matchingRun(observer.context.id) !== observer.context) {
                recoveredProgress = null;
                if (observer.displayed && !owner) withdrawPending();
            } else if (source.confirmed && observer.pending) {
                const update = observer.pending;
                observer.pending = null;
                presentProgress(observer,update);
            }
        }

        function begin({manual, forceNew}) {
            const model = source.confirmed, selected = source.basis, entity = source.entity;
            if (owner || !model || !source.matches(selected)) return false;
            attemptedBasis = selected;
            const observer = {sequence:-1};
            const job = createJob({
                source:model, scope:source.scope, previewMode:source.mode, manual, forceNew,
                current:job => owner === job && model === source.confirmed && selected === source.basis
                    && source.matches(selected) && entity === source.entity,
                canonical:() => session.state?.currentArchView,
                reportFrom:result => session.reportFrom(result),
                onProgress:update => presentProgress(observer, update),
                onChecking:() => onStatus({key:'checking'}),
                onWithdraw(key) {
                    withdrawPending();
                    onStatus({key, architecture:false});
                },
                onTerminal(update, architecture) {
                    const candidates = model.nodes;
                    const usable = ['SUCCESS','PARTIAL'].includes(update.status);
                    const report = usable ? update.relationSearchReport : null;
                    const reviewed = projectCandidates(candidates, report);
                    const assessments = reviewed?.assessments ?? (usable ? projectScores(candidates, update, false) : {});
                    applyReview(assessments, reviewed ? report : null, false);
                    if (reviewed && usable && report === session.state?.currentRelationSearchReport) {
                        completedReview = {basis:selected, entity, sourceKey:model.sourceKey, report, reviewedCount:reviewed.reviewedCount, assessments};
                        onDecision();
                    }
                    const statusKey = {SUCCESS:reviewed ? 'reviewedSuccess' : 'success',
                        PARTIAL:reviewed ? 'reviewedPartial' : 'partial', CANCELLED:'cancelled'}[update.status] || 'failed';
                    onStatus({key:statusKey, reviewedCount:reviewed?.reviewedCount, architecture, relationships:update.architecture});
                }
            });
            owner = job;
            onProgressStart();
            onStatus({key:'running'});
            function settled() {
                if (!job.current() || !job.unbound()) return;
                owner = null;
                onUnbound();
                onStatus({key:'review'});
            }
            try {
                Promise.resolve(session.recovery.startManagedAnalysis(job)).then(settled, settled);
            } catch (_) {
                // Synchronous dispatch failures obey the same ownership rule as rejected promises.
                settled();
                return job.current();
            }
            return true;
        }

        function reviewFor(model) {
            // A portable report opens its own decision tree. Never project its findings onto a local hit.
            if (currentImport()) {
                const catalogue = importedCatalogue(model);
                if (importedReview.catalogue && importedReview.catalogue !== catalogue) importedReview = null;
                else importedReview.catalogue = catalogue;
            }
            if (!completedReview) completedReview = restoredReview(model);
            if (currentReview() && completedReview.sourceKey === model.sourceKey) return completedReview;
            completedReview = null;
        }

        function recover() {
            restoreLiveReview();
            reconcileProgress();
            if (restoreCanonicalReview && !owner && !completedReview && source.confirmed && source.matches(source.basis)) {
                completedReview = restoredReview(source.confirmed);
                if (completedReview && currentReview()) return completedReview;
            }
        }

        function reset(event, text) {
            restoreCanonicalReview = event === 'taxonomy:analysis-draft-restored';
            completedReview = importedReview = null;
            const {state} = session;
            if (event === 'taxonomy:analysis-evidence-imported' && typeof text === 'string' && text.trim()
                && text === state?.lastAnalyzedText && text === source.text
                && candidatePolicy(state.currentRelationSearchReport?.policy)
                && Array.isArray(state.currentRelationSearchReport.sources)) {
                importedReview = {report:state.currentRelationSearchReport, binding:state.currentModelBinding,
                    text, context:source.importContext, catalogue:source.confirmed && importedCatalogue(source.confirmed)};
            }
        }

        function detach() {
            recoveredProgress = null;
            const prior = owner;
            owner = null;
            prior?.abort();
        }

        return Object.freeze({
            begin, actionState, canContinue, canOpenReview, currentReview, currentImport, rememberPreviewMode,
            restoreLiveReview, presentRecoveredProgress, reconcileProgress, reviewFor, recover, reset, detach,
            invalidate(clearImport = false) {
                completedReview = null;
                if (clearImport) importedReview = null;
            },
            allowRestore:value => { restoreCanonicalReview = value; },
            attempted:() => attemptedBasis === source.basis,
            markAttempt:() => { attemptedBasis = source.basis; },
            get hasOwner() { return Boolean(owner); },
            isCurrentOwner:() => owner?.current(),
            accepted:() => owner?.hasAcceptedResult(),
            get hasEvidence() { return Boolean(owner || completedReview || recoveredProgress); }
        });
    }

    window.TaxonomyPreviewReview = Object.freeze({create, createJob, admission});
}());
