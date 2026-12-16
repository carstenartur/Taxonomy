/* Validate, start and reattach analysis runs. Each selection owns its callbacks. */
'use strict';
window.TaxonomyAnalysisExecution = Object.freeze({
    create({state:S, browse:B, translate:t, isGermanLocale, scores, view, log, assessment, results}) {

        const {setAnalyzing} = view;
        const {clearAnalysisLog, updateAnalysisLog} = log;
        const {relationSearchReportFrom, clearDerivedAnalysisView} = assessment;
        const {applyAnalysisResult, projectProgress} = results;
        let generation = 0;
        let pendingChoice;

        function select() {
            pendingChoice = null;
            const owner = ++generation;
            return () => generation === owner;
        }

        function reset(input) {
            B().resetDiagramContext?.();
            clearDerivedAnalysisView();
            scores.begin(input);
            window.TaxonomyAnalysisScope?.acceptResult?.(S.lastAnalysisScope);
            window._currentProvisionalRelations = [];
            view.scoresChanged();
            window.__TaxonomyAnalysisSessionContext?.clearDerivedUi?.();
        }

        function preflight(options) {
            const text = view.requirement();
            if (!text) {
                B().showStatus('warning', t('scoring.enter.requirement'));
                return;
            }

            // Dynamic lifecycle modules install observation, routing and workspace guards together.
            // A premature click must not clear prior results or silently start an unobservable analysis.
            const session = window.TaxonomyAnalysisSession;
            const sessionState = session && typeof session.state === 'function' ? session.state() : null;
            if (!sessionState || sessionState.ready !== true || window.__taxonomyAnalysisSessionLoading
                    || !window.TaxonomyAnalysisProgress
                    || typeof window.TaxonomyAnalysisProgress.start !== 'function') {
                B().showStatus('warning', t('scoring.lifecycle.not.ready'));
                return;
            }

            // Analysis produces workspace-scoped evidence. Central read-only context may be
            // observed, but cannot enter the isolated-workspace analysis endpoints.
            if (typeof sessionState.workspaceId !== 'string' || !sessionState.workspaceId.trim()) {
                B().showStatus('warning', t('guard.blocked.readonly'));
                return;
            }

            var requestedScope;
            try {
                requestedScope = options.continuation ? options.continuation.analysisScope
                    : window.TaxonomyAnalysisScope?.read();
            } catch (invalidScope) {
                B().showStatus('warning', invalidScope.message);
                window.TaxonomyAnalysisScope?.revealInvalidSelection?.();
                return;
            }
            return {text, requestedScope, sessionState};
        }

        function secureOperationId() {
            var operationId;
            try {
                if (typeof crypto !== 'undefined' && crypto && typeof crypto.randomUUID === 'function') {
                    operationId = crypto.randomUUID();
                } else if (typeof crypto !== 'undefined' && crypto && typeof crypto.getRandomValues === 'function') {
                    operationId = '10000000-1000-4000-8000-100000000000'.replace(/[018]/g, function (c) {
                        return (Number(c) ^ crypto.getRandomValues(new Uint8Array(1))[0] & 15 >> Number(c) / 4).toString(16);
                    });
                } else {
                    B().showStatus('danger', t('scoring.secure.id.unavailable'));
                    return;
                }
            } catch (error) {
                // Disabled browser cryptography must not erase existing results or start untracked work.
                B().showStatus('danger', t('scoring.secure.id.unavailable'));
                return;
            }
            return operationId;
        }

        function buildRequest(options, operationId, text, provider, requestedScope) {
            if (options.continuation) return {...options.continuation};
            var requestBody = {
                businessText: text,
                analysisLanguage: window.TaxonomyContentLanguage?.analysis(),
                includeArchitectureView: requestedScope?.mode !== 'TAXONOMIES_ONLY'
                    && view.includeArchitecture(),
                analysisScope: requestedScope
            };
            if (provider && provider !== 'MANUAL') {
                requestBody.provider = provider;
            }

            Object.assign(requestBody, window.TaxonomyArchitectureLifecycle?.selectedAnalysisModel?.());
            return {...requestBody, resumable:true, continuationId:operationId, continuationAction:'START'};
        }

        async function readResult(r) {
            if (!r.ok) {
                const error = new Error('HTTP ' + r.status);
                error.httpStatus = r.status;
                try {
                    const body = await r.json();
                    const message = body && [body.detail, body.message, body.error]
                        .find(value => typeof value === 'string' && value.trim());
                    if (message) error.message = message.trim().slice(0, 1024);
                } catch (invalidBody) {
                    // Empty/non-JSON proxy responses retain the numeric HTTP diagnostic.
                }
                throw error;
            }
            return r.json();
        }

        function runAnalysis(options = {}) {
            const input = preflight(options);
            if (!input) return;
            const {text, requestedScope, sessionState} = input;
            if (!options.continuation && window.TaxonomyAnalysisRecovery?.startManagedAnalysis) {
                return window.TaxonomyAnalysisRecovery.startManagedAnalysis();
            }
            const operationId = secureOperationId();
            if (!operationId) return;
            const analysisStart = new Date();
            const provider = view.provider();
            const requestBody = buildRequest(options, operationId, text, provider, requestedScope);
            let progress, resultHandled = false, acceptedResult, clusterObserved = false, resolveRecovered;
            const recoveredResult = new Promise(resolve => { resolveRecovered = resolve; });
            const refinement = options.refinement;
            if (refinement && !refinement.bind(operationId, function () {
                // The closure retains the original local/Artemis monitor, including pre-registration cancellation.
                if (progress) {
                    progress.detachRefinement();
                    if (progress.acceptsResult()) setAnalyzing(false);
                }
                resolveRecovered?.();
            }, function (status) {
                resultHandled = true;
                if (progress?.acceptsResult()) { progress.finish(status, false); setAnalyzing(false); }
            })) return;
            const selected = select();
            const current = () => selected() && (!refinement || refinement.current());
            if (!options.continuation || options.newOperation === true) {
                reset({keepRecovery: Boolean(options.recoveryManaged)});
                B().renderView(S.taxonomyData, S.currentScores);
                options.rememberProgressEvidence?.();
            }

            function acceptResult(result) {
                if (resultHandled) return acceptedResult;
                if (!current()) return;
                // Polling may have stopped after observing completion, but only the latest
                // in-scope operation owns this full response and may update the application.
                if (progress && !progress.acceptsResult()) return;
                if (options.recoveryManaged && view.requirement() !== text) {
                    if (progress) progress.finish(result.status, false);
                    setAnalyzing(false); return result;
                }
                if (options.canProjectProgress?.() === false) {
                    // The run finished, but adopting its scores now requires an explicit recovery decision.
                    resultHandled = true;
                    acceptedResult = result;
                    options.onEvidenceConflict?.(result);
                    progress?.finish(result.status, false, result.analysisDurationMillis);
                    setAnalyzing(false);
                    return result;
                }
                if (progress) progress.finish(result.status, true, result.analysisDurationMillis, result);
                acceptedResult = applyAnalysisResult(result, { text: text, requestedScope: requestedScope, provider: provider,
                    options: options, analysisStart: analysisStart, operationId: operationId, durable: clusterObserved });
                if (!options.continuation && requestBody.resumable) {
                    // Bind the accepted result and Recovery's private generation together;
                    // ordinary analysis keeps its presentation and has no automatic follow-ups.
                    window.TaxonomyAnalysisRecovery?.bindAnalysisResult(result,requestBody,sessionState.workspaceId);
                }
                resultHandled = true;
                refinement?.present(operationId, {status:result.status, scores:S.currentEffectiveScores,
                    reasons:result.reasons || {}, architecture:Boolean(result.architectureView), relationSearchReport:relationSearchReportFrom(result)});
                return acceptedResult;
            }

            function receiveSnapshot(snapshot) {
                if (!current() || resultHandled || progress && !progress.acceptsResult()) return;
                clusterObserved = snapshot.transport === 'artemis' || clusterObserved;
                if (options.canProjectProgress?.() === false) return;
                projectProgress(snapshot, Boolean(options.continuation),
                    projection => refinement?.present(operationId, projection), options.rememberProgressEvidence);
            }

            function receiveResult(result) {
                clusterObserved = true; // Result delivery by the durable run monitor.
                var accepted = acceptResult(result);
                if (accepted) resolveRecovered(accepted);
            }

            progress = window.TaxonomyAnalysisProgress.start(operationId, receiveSnapshot, receiveResult, refinement?.expectedScope);
            setAnalyzing(true);
            B().clearStatus();
            clearAnalysisLog(Boolean(options.continuation));
            view.field().classList.remove('stale-results');

            S.activeAnalysisLanguage = requestBody.analysisLanguage || null;
            const workspacePin = sessionState.workspaceId;
            const posted = window.AnalysisApi.main(requestBody, {
                headers: {'X-Analysis-Operation-Id': operationId, 'X-Taxonomy-Workspace-Id': workspacePin,
                    'X-Analysis-Interactive': 'true'},
                pinnedWorkspaceId: workspacePin
            })
                .then(readResult)
                .then(acceptResult)
                .catch(onFailure);
            return Promise.race([posted, recoveredResult]);

            function onFailure(err) {
                if (resultHandled) return acceptedResult;
                if (!current()) return;
                if (err.code === 'ABORTED') return;
                var httpStatus = err.httpStatus || err.status;
                if (typeof err.detail === 'string' && err.detail.trim()) err.message = err.detail.trim().slice(0, 1024);
                if (clusterObserved && !httpStatus && progress.acceptsResult()) {
                    B().showStatus('warning', isGermanLocale()
                        ? 'Verbindung zur Startanfrage unterbrochen; der gespeicherte Lauf wird weiter beobachtet.'
                        : 'The start request disconnected; observation of the saved run continues.');
                    return recoveredResult;
                }
                if (progress && !progress.acceptsResult()) return;
                if (refinement && options.recoveryManaged) {
                    // A failed transport is not a canonical result. Recovery checks the same continuation
                    // without another START. Keep the original monitor cancellable until that check settles.
                    refinement.present(operationId, {status:'CHECKING'});
                    setAnalyzing(false);
                    B().showStatus('warning', t('scoring.analysis.error', err.message));
                    throw err;
                }
                if (progress) {
                    // A rejected HTTP request is not an active job. A lost connection may be.
                    if (!httpStatus && !options.recoveryManaged) progress.transportFailed();
                    else progress.finish('ERROR', false);
                }
                setAnalyzing(false);
                S.lastAnalysisStatus = 'ERROR';
                B().showStatus('danger', t('scoring.analysis.error', err.message));
                updateAnalysisLog({
                    timestamp: analysisStart,
                    totalNodes: 0,
                    matchedEntries: [],
                    warnings: [t('scoring.error', err.message)],
                    status: 'ERROR'
                });
                if (options.recoveryManaged) throw err;
            }
        }

        async function resumeAnalysis(operationId, expectedScope) {
            var session = window.TaxonomyAnalysisSession;
            var state = session && session.state();
            var lifecycle = window.__TaxonomyAnalysisSessionContext;
            var runtime = lifecycle && lifecycle.runtime || {};
            var field = view.field();
            if (!state || !state.ready || !field || !window.TaxonomyAnalysisProgress) return false;
            // Retrieval can fail or belong to a different source. Keep the current
            // observer attached until this choice has actually been validated.
            const choice = pendingChoice = {};
            const workspace = state.workspaceId, sourceGeneration = runtime.analysisGeneration, previousText = field.value;
            function sameWorkspace() {
                const current = session.state();
                return current.ready && current.workspaceId === workspace
                    && runtime.analysisGeneration === sourceGeneration && !runtime.invalidating;
            }
            var response = await window.TaxonomyAnalysisSessionApi.getRunInput(operationId, { workspaceId: workspace });
            var saved = await response.json();
            if (pendingChoice !== choice || !sameWorkspace() || field.value !== previousText || saved.operationId !== operationId
                    || typeof saved.businessText !== 'string' || !saved.scope
                    || (saved.scope.workspaceId || '') !== (workspace || '')
                    || expectedScope && !['workspaceId', 'repositoryId', 'branch', 'sourceCommit'].every(function (key) {
                        return saved.scope[key] === expectedScope[key];
                    })) return false;

            // This is an explicit recovery choice. Restore the original requirement;
            // never label an old result as an assessment of the current edited draft.
            const selected = select();
            const inScope = () => selected() && sameWorkspace();
            field.value = saved.businessText;
            field.classList.remove('stale-results');
            reset({...saved, operationId});
            clearAnalysisLog(true);
            setAnalyzing(true);
            B().renderView(S.taxonomyData, S.currentScores);
            var resultHandled = false;
            var monitor = window.TaxonomyAnalysisProgress.start(operationId, function (snapshot) {
                if (resultHandled || !inScope() || monitor && !monitor.acceptsResult()
                        || field.value !== saved.businessText) return;
                projectProgress(snapshot, false);
            }, function (result) {
                if (resultHandled || !inScope() || !monitor.acceptsResult()) return;
                if (field.value !== saved.businessText) {
                    monitor.finish(result.status, false); setAnalyzing(false); return;
                }
                resultHandled = true;
                monitor.finish(result.status, false, result.analysisDurationMillis, result);
                applyAnalysisResult(result, { text: saved.businessText, provider: saved.provider,
                    requestedScope: saved.analysisScope, options: { recoveryManaged: true }, operationId: operationId, durable: true });
            }, saved.scope);
            return monitor;
        }

        // ── Interactive analysis (stores text, renders tree without LLM calls) ─────
        function runInteractiveAnalysis() {
            const text = view.requirement();
            if (!text) {
                B().showStatus('warning', t('scoring.enter.requirement'));
                return;
            }
            select();
            reset({interactive:true, businessText:text, provider:view.provider() || null,
                analysisLanguage:window.TaxonomyContentLanguage?.analysis() || (isGermanLocale() ? 'de' : 'en')});
            view.showInteractiveTree();
        }

        return Object.freeze({
            runAnalysis, resumeAnalysis, runInteractiveAnalysis, select, reset
        });
    }
});
