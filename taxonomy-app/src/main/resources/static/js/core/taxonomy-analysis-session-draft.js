/* taxonomy-analysis-session-draft.js – optimistic autosave, restore and conflict handling */
(function () {
    'use strict';
    var C = window.__TaxonomyAnalysisSessionContext;
    if (!C) throw new Error('Analysis session core must load before draft lifecycle');
    var S = C.S;
    var runtime = C.runtime;
    var AUTOSAVE_DELAY_MS = C.AUTOSAVE_DELAY_MS;
    var MAX_RESTORE_ATTEMPTS = C.MAX_RESTORE_ATTEMPTS;
    var text = C.text;
    var businessTextElement = C.businessTextElement;
    var currentPayload = C.currentPayload;
    var comparable = C.comparable;
    var meaningful = C.meaningful;
    var draftEndpoint = C.draftEndpoint;
    var jsonRequest = C.jsonRequest;
    var hasDerivedAnalysis = C.hasDerivedAnalysis;
    var isStale = C.isStale;
    var showActionAlert = C.showActionAlert;
    var showStaleActions = C.showStaleActions;
    var inputEditRevision = 0;
    var statusRead = null;
    var serverStateGeneration = 0;
    var loadEpoch = 0;
    var referenceEpoch = 0;
    var DECISION_CONTROL_SELECTOR = [
        '#analyzeBtn',
        '#copilotBtn',
        '#taskNextAction',
        '#fileSaveDraftAction',
        '#exportGroup button',
        '#suggestedRelationsPanel button',
        '#gapAnalyzeBtn',
        '#patternDetectBtn',
        '#recommendBtn',
        '#requirementImpactBtn'
    ].join(', ');
    function openRequirementDialog() { return C.openRequirementDialog.apply(null, arguments); }

    runtime.saveInFlight = runtime.saveInFlight || null;
    runtime.saveQueued = Boolean(runtime.saveQueued);

    // Server hydration is observation, not a local edit. Rebase only a clean
    // draft, synchronously, so typing or manual evidence changes remain dirty.
    function referenceIdentity(payload) {
        var ref = payload && payload.analysisReference;
        return ref ? JSON.stringify([ref.workspaceId, ref.operationId, ref.continuationId, ref.recoveryVersion]) : null;
    }
    function observeDraftChanges(update) {
        var before = currentPayload();
        var serializedBefore = comparable(before);
        var clean = serializedBefore === runtime.lastSavedComparable;
        var observationOnly = clean || serializedBefore === runtime.observedDraftComparable;
        var priorReference = referenceIdentity(before);
        var result;
        runtime.draftObservationDepth = (runtime.draftObservationDepth || 0) + 1;
        try { result = update(); }
        finally { runtime.draftObservationDepth--; }
        var after = currentPayload();
        if (observationOnly) {
            var serializedAfter = comparable(after);
            if (clean && priorReference === referenceIdentity(after)) runtime.lastSavedComparable = serializedAfter;
            runtime.observedDraftComparable = serializedAfter === runtime.lastSavedComparable ? null : serializedAfter;
            runtime.lastObservedComparable = serializedAfter;
            window.clearTimeout(runtime.saveTimer); runtime.saveTimer = null;
        }
        return result;
    }

    function queueSave(delay) {
        if (runtime.restoring || runtime.invalidating || runtime.resetting
                || runtime.conflict || runtime.serverUnconfirmed || runtime.draftObservationDepth) return;
        if (runtime.observedDraftComparable) {
            if (comparable(currentPayload()) === runtime.observedDraftComparable) return;
            runtime.observedDraftComparable = null; // A real local delta supersedes observation-only state.
        }
        window.clearTimeout(runtime.saveTimer);
        runtime.saveTimer = window.setTimeout(saveDraft, delay === undefined
            ? AUTOSAVE_DELAY_MS : delay);
    }

    function notifyDraftState() {
        document.dispatchEvent(new CustomEvent('taxonomy:analysis-draft-state-changed', {detail:{workspaceId:runtime.workspaceId}}));
    }

    function setDraftDecisionPending(pending) {
        runtime.draftDecisionPending = pending;
        notifyDraftState();
        document.querySelectorAll(DECISION_CONTROL_SELECTOR).forEach(function (control) {
            if (pending) {
                if (control.dataset.analysisDraftDecisionPending !== 'true') {
                    control.dataset.analysisDraftPreviousAriaDisabled =
                        control.getAttribute('aria-disabled') || '';
                }
                control.dataset.analysisDraftDecisionPending = 'true';
                control.setAttribute('aria-disabled', 'true');
            } else if (control.dataset.analysisDraftDecisionPending === 'true') {
                var previous = control.dataset.analysisDraftPreviousAriaDisabled;
                if (previous) control.setAttribute('aria-disabled', previous);
                else control.removeAttribute('aria-disabled');
                delete control.dataset.analysisDraftPreviousAriaDisabled;
                delete control.dataset.analysisDraftDecisionPending;
            }
        });
    }

    function installDraftDecisionGuard() {
        document.addEventListener('click', function (event) {
            if (!runtime.draftDecisionPending) return;
            var control = event.target && event.target.closest
                ? event.target.closest(DECISION_CONTROL_SELECTOR) : null;
            if (!control) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            var decision = document.querySelector(
                '#statusArea [data-analysis-session-action]');
            if (decision && typeof decision.focus === 'function') decision.focus();
        }, true);
    }

    function finishMutation(operation) {
        runtime.saveInFlight = operation.then(function (result) {
            runtime.saveInFlight = null;
            if (runtime.saveQueued) {
                runtime.saveQueued = false;
                return saveDraft();
            }
            return result;
        }, function (error) {
            runtime.saveInFlight = null;
            runtime.saveQueued = false;
            throw error;
        });
        return runtime.saveInFlight;
    }

    function deleteDraft() {
        window.clearTimeout(runtime.saveTimer);
        runtime.saveTimer = null;
        var endpoint = draftEndpoint();
        if (!endpoint || runtime.version === null) return Promise.resolve();
        if (runtime.saveInFlight) {
            runtime.saveQueued = true;
            return runtime.saveInFlight;
        }
        var operation = jsonRequest(
            endpoint + '?expectedVersion=' + encodeURIComponent(runtime.version),
            { method: 'DELETE' }
        ).then(function () {
            runtime.version = null;
            runtime.lastSavedComparable = comparable(currentPayload());
            runtime.lastObservedComparable = runtime.lastSavedComparable;
        }).catch(function (error) {
            if (error.status === 409) showDraftConflict();
            else if (window.console) window.console.warn('[Taxonomy] Draft delete failed', error);
        });
        return finishMutation(operation);
    }

    function performResetDraft(observation) {
        var endpoint = draftEndpoint();
        if (!endpoint || observation !== serverStateGeneration) {
            runtime.resetting = false;
            notifyDraftState();
            return Promise.resolve(null);
        }
        var options = typeof C.analysisOptions === 'function'
            ? C.analysisOptions() : null;
        var operation = jsonRequest(endpoint + '/reset', {
            method: 'POST',
            body: JSON.stringify({ analysisOptions: options })
        }).then(function (view) {
            var current = confirmDraft(view, observation);
            runtime.version = view.version;
            runtime.restoredPayload = view.payload;
            runtime.lastSavedComparable = comparable(view.payload);
            runtime.lastObservedComparable = runtime.lastSavedComparable;
            if (!current) return null;
            runtime.conflict = false;
            document.dispatchEvent(new CustomEvent('taxonomy:analysis-draft-reset', {
                detail: { workspaceId: runtime.workspaceId, version: runtime.version }
            }));
            return view;
        }).finally(function () {
            runtime.resetting = false;
            notifyDraftState();
        });
        return finishMutation(operation);
    }

    /**
     * Starts a new versioned draft lifecycle without deleting the persisted row.
     * The server-side empty revision prevents another stale tab from silently
     * resurrecting the discarded requirement text.
     */
    function resetDraft() {
        var observation = serverStateGeneration;
        referenceEpoch += 1;
        runtime.analysisReference = null; runtime.analysisEvidence = null;
        window.clearTimeout(runtime.saveTimer);
        runtime.saveTimer = null;
        runtime.saveQueued = false;
        runtime.resetting = true;
        notifyDraftState();
        if (runtime.saveInFlight) {
            return runtime.saveInFlight.catch(function () { return null; })
                .then(function () { return performResetDraft(observation); });
        }
        return performResetDraft(observation);
    }

    function saveDraft() {
        window.clearTimeout(runtime.saveTimer);
        runtime.saveTimer = null;
        var endpoint = draftEndpoint();
        if (!endpoint || runtime.restoring || runtime.invalidating || runtime.resetting
                || runtime.conflict || runtime.serverUnconfirmed) {
            return Promise.resolve(false);
        }
        if (runtime.saveInFlight) {
            runtime.saveQueued = true;
            return runtime.saveInFlight;
        }

        var payload = currentPayload();
        var serialized = comparable(payload);
        var observedAtSave = runtime.observedDraftComparable;
        var observation = serverStateGeneration;
        runtime.lastObservedComparable = serialized;
        if (serialized === runtime.lastSavedComparable) return Promise.resolve(true);

        if (!meaningful(payload) && runtime.version === null) {
            runtime.lastSavedComparable = serialized;
            runtime.lastObservedComparable = serialized;
            return Promise.resolve(true);
        }

        var operation = jsonRequest(endpoint, {
            method: 'PUT',
            body: JSON.stringify({
                payload: payload,
                expectedVersion: runtime.version
            })
        }).then(function (view) {
            var current = confirmDraft(view, observation);
            runtime.version = view.version;
            runtime.lastSavedComparable = serialized;
            // Retire only the observation this write captured or actually saved.
            // A newer independent observation may have arrived while the PUT ran.
            if (runtime.observedDraftComparable === observedAtSave || runtime.observedDraftComparable === serialized)
                runtime.observedDraftComparable = null;
            if (current) runtime.conflict = false;
            document.dispatchEvent(new CustomEvent('taxonomy:analysis-draft-saved', {
                detail: { workspaceId: runtime.workspaceId, version: runtime.version }
            }));
            return current;
        }).catch(function (error) {
            if (error.status === 409) {
                showDraftConflict();
                return false;
            }
            if (window.console) window.console.warn('[Taxonomy] Draft save failed', error);
            document.dispatchEvent(new CustomEvent('taxonomy:analysis-draft-save-failed', {
                detail: { message: error.message }
            }));
            return false;
        });
        return finishMutation(operation);
    }

    async function saveCurrentDraft() {
        do {
            if (await saveDraft() !== true) return false;
            if (runtime.restoring || runtime.invalidating || runtime.resetting
                    || runtime.conflict || runtime.serverUnconfirmed) return false;
        } while (comparable(currentPayload()) !== runtime.lastSavedComparable);
        return true;
    }

    function revision(view) {
        return JSON.stringify(view ? [view.workspaceId || runtime.workspaceId,
            view.branch || null, view.version, view.updatedAt || null] : null);
    }

    function confirmDraft(view, observation = serverStateGeneration) {
        if (!view) runtime.acknowledgedDraftWrites = [];
        runtime.confirmedDraftRevision = revision(view);
        runtime.confirmedDraftUpdatedAt = view?.updatedAt || null;
        runtime.confirmedBusinessText = view?.payload?.businessText || '';
        // A committed write still advances its revision, but its older receipt
        // cannot clear a newer observation that paused saving.
        if (observation !== serverStateGeneration) return false;
        runtime.serverUnconfirmed = false;
        return true;
    }

    function unsavedInput() {
        return (businessTextElement()?.value || '') !== (runtime.confirmedBusinessText || '');
    }

    function missingDraft(options, inputRevisionAtStart) {
        var keepInput = inputEditRevision !== inputRevisionAtStart
            || (!options.discardLocalInput && unsavedInput());
        C.invalidate({ keepText: keepInput, skipSave: true, silent: true,
            reason: 'server-draft-missing' });
        confirmDraft(null);
        runtime.version = null;
        runtime.lastSavedComparable = keepInput ? null : comparable(currentPayload());
        runtime.lastObservedComparable = comparable(currentPayload());
        runtime.restoring = keepInput;
        setDraftDecisionPending(keepInput);
        showActionAlert('warning', text('serverDraftMissingTitle'),
            text(keepInput ? 'serverDraftMissingLocalBody' : 'serverDraftMissingBody'), keepInput ? [
                { id: 'load-saved', label: text('useServerState'), className: 'btn btn-sm btn-outline-dark',
                    handler: function () { return loadDraft({ force: true, reconcile: true, discardLocalInput: true }); } },
                { id: 'keep-local', label: text('saveLocalInput'), className: 'btn btn-sm btn-primary',
                    handler: function () {
                        runtime.restoring = false;
                        if (runtime.serverUnconfirmed) return retryServerState();
                        setDraftDecisionPending(false);
                        queueSave(0);
                    } }
            ] : [], 'server-draft-missing');
    }

    function serverUnavailable(error) {
        serverStateGeneration++;
        var supersededRead = statusRead;
        statusRead = null;
        supersededRead?.controller.abort();
        runtime.serverUnconfirmed = true;
        window.clearTimeout(runtime.saveTimer);
        runtime.saveTimer = null;
        setDraftDecisionPending(true);
        if (runtime.restoring || runtime.conflict) return;
        var conflictDetail = error?.status === 409 && (error.detail || error.title || error.message);
        showActionAlert('warning', text('serverUnavailableTitle'), conflictDetail || text('serverUnavailableBody'), [
            { id: 'check-server', label: text('checkServer'), className: 'btn btn-sm btn-primary',
                handler: function () { return retryServerState(); } }
        ], 'server-unconfirmed');
    }

    function retryServerState() {
        return C.retryServerState ? C.retryServerState() : reconcileDraft();
    }

    function recoverWorkspace() {
        C.invalidate({ keepText: unsavedInput(), skipSave: true, silent: true,
            reason: 'server-workspace-unavailable' });
        confirmDraft(null);
        runtime.serverUnconfirmed = true;
        runtime.version = null;
        runtime.workspaceId = null;
        C.rememberWorkspaceId?.(null);
        showActionAlert('warning', text('serverWorkspaceMissingTitle'), text('serverWorkspaceMissingBody'), [], 'server-workspace-missing');
        return C.resolveActiveWorkspaceAndLoad({ reconcile: true, probe: true }).catch(function (error) {
            runtime.restoring = false;
            serverUnavailable(error);
            return false;
        });
    }

    // Triggered by the existing server observation and browser lifecycle events.
    // Only revision metadata is read while the saved draft is unchanged.
    function reconcileDraft() {
        if (statusRead) return statusRead.result;
        var endpoint = draftEndpoint();
        if (!endpoint || !runtime.workspaceResolved || runtime.restoring || runtime.invalidating
                || runtime.resetting || runtime.conflict || runtime.saveInFlight) return Promise.resolve(false);
        var workspace = runtime.workspaceId;
        var version = runtime.version;
        var generation = runtime.analysisGeneration;
        var confirmed = runtime.confirmedDraftRevision;
        var read = {controller: new AbortController()};
        statusRead = read;
        function current() {
            return statusRead === read && runtime.workspaceId === workspace && runtime.version === version
                && runtime.analysisGeneration === generation && runtime.confirmedDraftRevision === confirmed
                && !runtime.resetting && !runtime.invalidating;
        }
        function failedObservation(error) {
            runtime.restoring = false;
            if (error.status === 403) return recoverWorkspace();
            serverUnavailable(error);
            return false;
        }
        read.result = jsonRequest(endpoint + '/status', {method:'GET', cache:'no-store', signal:read.controller.signal})
            .then(function (status) {
                if (!current() || runtime.saveInFlight) return false;
                if (revision(status) === confirmed && !runtime.restorationPending) {
                    var reconnected = runtime.serverUnconfirmed || runtime.draftDecisionPending;
                    runtime.serverUnconfirmed = false;
                    setDraftDecisionPending(false);
                    if (reconnected) {
                        showActionAlert('info', text('serverReconnectedTitle'), text('serverReconnectedBody'), [], 'server-reconnected');
                        queueSave();
                    }
                    return true;
                }
                if (!status) { missingDraft({}, inputEditRevision); return true; }
                return loadDraft({ reconcile: true, onCurrentFailure: failedObservation });
            }, function (error) {
                // A navigation change may supersede this passive status read while the
                // workspace draft remains unchanged. It says nothing about server availability.
                if (error?.code === 'ABORTED' && error.status === 0) return false;
                throw error;
            }).catch(function (error) {
                if (current()) return failedObservation(error);
                return false;
            }).finally(function () { if (statusRead === read) statusRead = null; });
        return read.result;
    }

    function localStateIsPristine() {
        var input = businessTextElement();
        return (!input || !input.value.trim()) && !hasDerivedAnalysis();
    }

    function clearRestoredAnalysisState() {
        window.TaxonomyBrowse?.resetDiagramContext?.();
        var input = businessTextElement();
        if (input) {
            input.value = '';
            input.classList.remove('stale-results');
        }
        S.currentScores = null;
        S.currentCopilot = null;
        S.currentModelBinding = null;
        runtime.analysisReference = null; runtime.analysisEvidence = null;
        S.analysisCoverage = null;
        S.lastAnalysisScope = null;
        S.lastAnalysisReasonLength = null;
        S.lastAnalysisLanguage = null;
        S.activeAnalysisLanguage = null;
        window.TaxonomyAnalysisScope?.acceptResult?.(null);
        S.analysisRecovery = null;
        S.recoveryContext = null;
        S.lastAnalysisProvider = null;
        S.analysisOperationId = null;
        S.analysisProviderId = null;
        S.lastAnalysisStatus = null;
        S.lastAnalysisDurationMillis = null;
        S.currentRawScores = {};
        S.currentEffectiveScores = {};
        S.currentScoreDetails = {};
        S.currentProductSuitabilityScores = {};
        S.scoreSemanticsVersion = 0;
        S.currentScoreSemanticsWarnings = [];
        S.currentReasons = {};
        S.currentRequirementEvidence = null;
        S.currentFunctionalDesign = null;
        S.currentNodeAssessments = {};
        S.currentSiblingAssessmentReviews = [];
        S.currentDiscrepancies = [];
        S.currentProductCoverageGaps = [];
        S.currentArchView = null;
        S.currentCandidateCohortSize = null; S.currentRelationSearchReport = null;
        S.storedBusinessText = null;
        S.lastAnalyzedText = null;
        S.evaluatedNodes = new Set();
        S.pendingProposalNodeCode = null;
        S.currentView = 'list';
        window._taxonomyCurrentScores = null;
        window._currentProvisionalRelations = [];
    }

    function applyDraft(view) {
        var epoch = ++referenceEpoch;
        if (!view?.payload?.analysisReference || view.payload.draftState === 'EMPTY') return applyResolvedDraft(view);
        var workspace = runtime.workspaceId, generation = runtime.analysisGeneration, editRevision = inputEditRevision;
        var observation = serverStateGeneration;
        var originalInput = businessTextElement()?.value;
        var originalPayload = comparable(currentPayload(true));
        runtime.restoring = true; setDraftDecisionPending(true);
        function current() {
            if (epoch !== referenceEpoch || workspace !== runtime.workspaceId
                    || generation !== runtime.analysisGeneration || runtime.resetting || runtime.invalidating) return false;
            if (observation === serverStateGeneration) return true;
            runtime.restoring = false;
            return false;
        }
        return Promise.resolve().then(function () {
            return C.resolveAnalysisReference(view.payload);
        }).then(function (payload) {
            if (!current()) return;
            if (editRevision !== inputEditRevision || originalInput !== businessTextElement()?.value
                    || originalPayload !== comparable(currentPayload(true))) {
                runtime.restoring = false; setDraftDecisionPending(false);
                // Preserve input, manual evidence and view edits made while the reference was read.
                showResumeChoice(view); return;
            }
            applyResolvedDraft(Object.assign({}, view, { payload: payload }));
            C.retainAnalysisReference?.(payload.canonicalAnalysisResult,
                Object.assign({}, payload.canonicalAnalysisRequest, { durable: true }));
            var hydrated = currentPayload();
            var referenceChanged = referenceIdentity(view.payload) !== referenceIdentity(hydrated);
            // Rehydrating live recovery may advance its canonical evidence pin.
            // That new reference is not acknowledged by the old persisted row.
            runtime.lastSavedComparable = comparable(referenceChanged ? view.payload : hydrated);
            runtime.lastObservedComparable = comparable(hydrated);
            runtime.observedDraftComparable = referenceChanged ? runtime.lastObservedComparable : null;
        }).catch(function (error) {
            if (!current()) return;
            runtime.restoring = false; setDraftDecisionPending(false);
            serverUnavailable(error);
        });
    }
    function applyResolvedDraft(view) {
        if (!view || !view.payload) {
            runtime.restoring = false;
            setDraftDecisionPending(false);
            return;
        }
        var payload = view.payload;
        runtime.preserveRestoredEvidence = !payload.analysisReference && payload.draftState !== 'EMPTY';
        runtime.analysisReference = null; runtime.analysisEvidence = null;
        confirmDraft(view);
        runtime.restorationPending = true;
        runtime.restoring = true;
        setDraftDecisionPending(true);
        runtime.version = view.version;
        runtime.restoredPayload = payload;

        if (payload.draftState === 'EMPTY') {
            // EMPTY is an authoritative tombstone. Never hydrate stale score-envelope fields that
            // may survive in an older or malformed payload; the visible and in-memory state must
            // satisfy the same invariant as a freshly started analysis session.
            clearRestoredAnalysisState();
        } else {
            if (Array.isArray(payload.taxonomyTree) && payload.taxonomyTree.length) S.taxonomyData = payload.taxonomyTree;
            var input = businessTextElement();
            if (input) input.value = payload.businessText || '';
            window.TaxonomyBrowse?.resetDiagramContext?.();
            S.currentRawScores = payload.rawScores || payload.scores || {};
            S.currentEffectiveScores = payload.effectiveScores || payload.scores || {};
            S.currentScoreDetails = payload.scoreDetails || {};
            S.currentProductSuitabilityScores = payload.productSuitabilityScores || {};
            S.scoreSemanticsVersion = payload.scoreSemanticsVersion || 0;
            S.currentScoreSemanticsWarnings = payload.scoreSemanticsWarnings || [];
            S.currentScores = S.currentEffectiveScores;
            S.analysisCoverage = payload.analysisCoverage || null;
            S.lastAnalysisScope = payload.analysisScope || null;
            S.lastAnalysisReasonLength = payload.analysisReasonLength || null;
            S.lastAnalysisLanguage = payload.analysisLanguage || null;
            S.activeAnalysisLanguage = ['de', 'en'].includes(payload.activeAnalysisLanguage)
                ? payload.activeAnalysisLanguage : S.lastAnalysisLanguage;
            S.analysisRecovery = payload.analysisRecovery || null;
            S.recoveryContext = payload.recoveryContext || null;
            S.currentCopilot = payload.copilot || null;
            S.currentModelBinding = payload.modelBinding || null;
            S.lastAnalysisProvider = payload.lastAnalysisProvider || null;
            S.analysisOperationId = payload.analysisOperationId || null;
            S.analysisProviderId = payload.analysisProviderId || null;
            S.lastAnalysisStatus = payload.lastAnalysisStatus || null;
            S.lastAnalysisDurationMillis = Number.isSafeInteger(payload.analysisDurationMillis)
                && payload.analysisDurationMillis >= 0 ? payload.analysisDurationMillis : null;
            S.currentReasons = payload.reasons || {};
            S.currentRequirementEvidence = payload.requirementEvidence || null;
            S.currentFunctionalDesign = payload.functionalDesign || null;
            S.currentNodeAssessments = payload.nodeAssessments || {};
            S.currentSiblingAssessmentReviews = payload.siblingAssessmentReviews || [];
            S.currentDiscrepancies = payload.discrepancies || [];
            S.currentProductCoverageGaps = payload.productCoverageGaps || [];
            const workingView = window.TaxonomyCandidateEvidence?.workingView?.(payload) || payload?.architectureView;
            S.currentArchView = workingView || null;
            window.TaxonomyExport?.retainArchitectureCatalogue?.(workingView, payload.taxonomyTree, payload.modelBinding);
            // Hydration precedes renderer readiness; never depend on the scoring module here.
            S.currentCandidateCohortSize = payload.candidateCohortSize ?? null;
            var report = Object.prototype.hasOwnProperty.call(payload, 'relationSearchReport')
                ? payload.relationSearchReport : payload.architectureView?.relationSearchReport;
            S.currentRelationSearchReport = report && typeof report === 'object' && !Array.isArray(report)
                ? report : null;
            S.storedBusinessText = payload.storedBusinessText || null;
            S.lastAnalyzedText = payload.lastAnalyzedText === undefined
                ? null : payload.lastAnalyzedText;
            S.evaluatedNodes = new Set(payload.evaluatedNodes || []);
            window._taxonomyCurrentScores = S.currentScores;
            window._currentProvisionalRelations = payload.provisionalRelations || [];
        }

        // Compare against the hydrated representation, including defaults and
        // normalized score maps. Saving the wire payload as the baseline makes
        // a newly opened tab immediately write its normalization back to the server.
        // Capture before deferred rendering so later user edits are never acknowledged.
        runtime.lastSavedComparable = comparable(currentPayload());
        runtime.lastObservedComparable = runtime.lastSavedComparable;
        restoreRenderedState(payload, 0);
    }

    function restoreRenderedState(payload, attempt) {
        if (runtime.restoredPayload !== payload) return;
        if (runtime.serverUnconfirmed) {
            runtime.restoring = false;
            return;
        }
        try {
            observeDraftChanges(function () { renderRestoredState(payload, attempt); });
        } catch (error) {
            if (runtime.restoredPayload !== payload) return;
            runtime.restoring = false;
            serverUnavailable(error);
        }
    }

    function renderRestoredState(payload, attempt) {
        var ready = window.TaxonomyBrowse && window.TaxonomyScoring
            && Array.isArray(S.taxonomyData) && S.taxonomyData.length > 0;
        if (!ready) {
            if (attempt < MAX_RESTORE_ATTEMPTS) {
                window.setTimeout(function () {
                    restoreRenderedState(payload, attempt + 1);
                }, 100);
            } else {
                runtime.restoring = false;
                serverUnavailable(new Error('Analysis draft renderers did not become ready'));
            }
            return;
        }

        if (payload.draftState === 'EMPTY') {
            if (typeof C.clearDerivedUi === 'function') C.clearDerivedUi();
            runtime.restoring = false;
            setDraftDecisionPending(false);
            runtime.conflict = false;
            var emptyArea = document.getElementById('statusArea');
            if (emptyArea) {
                emptyArea.replaceChildren();
                delete emptyArea.dataset.analysisSessionMessage;
            }
            document.dispatchEvent(new CustomEvent('taxonomy:analysis-draft-restored', {
                detail: { workspaceId: runtime.workspaceId, version: runtime.version }
            }));
            runtime.restorationPending = false;
            return;
        }

        var view = payload.currentView;
        var allowedViews = ['list', 'tabs', 'sunburst', 'tree', 'decision', 'summary'];
        if (allowedViews.indexOf(view) >= 0 && (view !== 'summary' || S.currentArchView)) {
            S.currentView = view;
        }
        window.TaxonomyBrowse.renderView(S.taxonomyData, S.currentScores);
        window.TaxonomyBrowse.updateExportGroupVisibility();
        window.TaxonomyScoring.renderArchitectureView(S.currentArchView);
        window.TaxonomyScoring.renderIndependentRelationSearchReport?.(S.currentRelationSearchReport);
        window.TaxonomyScoring.renderSuggestedRelations(payload.provisionalRelations || []);
        window.TaxonomyAnalysis?.renderCopilotResult?.(S.currentCopilot);

        var summaryButton = document.getElementById('viewSummary');
        if (summaryButton) summaryButton.style.display = S.currentArchView ? '' : 'none';

        var input = businessTextElement();
        if (input) {
            if (isStale()) input.classList.add('stale-results');
            else input.classList.remove('stale-results');
        }

        runtime.restoring = false;
        setDraftDecisionPending(false);
        if (isStale()) {
            showStaleActions();
        } else {
            showActionAlert('info', text('resumedTitle'), text('resumedBody'), [], 'resumed');
        }
        document.dispatchEvent(new CustomEvent('taxonomy:analysis-draft-restored', {
            detail: { workspaceId: runtime.workspaceId, version: runtime.version }
        }));
        runtime.restorationPending = false;
    }

    function loadDraft(options) {
        referenceEpoch += 1;
        options = options || {};
        var endpoint = draftEndpoint();
        if (!endpoint) return Promise.resolve(null);
        var epoch = ++loadEpoch;
        var workspaceAtStart = runtime.workspaceId;
        var versionAtStart = runtime.version;
        var generationAtStart = runtime.analysisGeneration;
        var observation = serverStateGeneration;
        function stillCurrent() {
            return observation === serverStateGeneration && epoch === loadEpoch && workspaceAtStart === runtime.workspaceId
                && generationAtStart === runtime.analysisGeneration;
        }
        function abandon() {
            if (epoch === loadEpoch) {
                runtime.restoring = false;
                if (!runtime.conflict && !runtime.serverUnconfirmed) setDraftDecisionPending(false);
            }
            return null;
        }
        var inputAtStart = businessTextElement();
        var inputValueAtStart = inputAtStart ? inputAtStart.value : '';
        var inputRevisionAtStart = inputEditRevision;
        var forcedStateAtStart = options.force ? comparable(currentPayload()) : null;

        // Loading, rendering and any explicit local-vs-remote choice form one
        // restoration transaction. Autosave and conflicting task actions must not
        // run until that transaction has established which state owns the next
        // optimistic revision.
        runtime.restoring = true;
        setDraftDecisionPending(true);
        return jsonRequest(endpoint, { method: 'GET', cache: 'no-store' }).then(function (view) {
            if (!stillCurrent()) return abandon();
            if (!view) {
                if (versionAtStart !== null || options.reconcile) {
                    missingDraft(options, inputRevisionAtStart);
                    return null;
                }
                confirmDraft(null);
                runtime.version = null;
                var payload = currentPayload();
                var serialized = comparable(payload);
                runtime.restoring = false;
                setDraftDecisionPending(false);
                if (meaningful(payload)) {
                    // Local input may have changed while the GET was in flight.
                    // The server has no draft, so never label that input as saved.
                    runtime.lastSavedComparable = null;
                    runtime.lastObservedComparable = null;
                    queueSave(0);
                } else {
                    runtime.lastSavedComparable = serialized;
                    runtime.lastObservedComparable = serialized;
                }
                return null;
            }
            var inputNow = businessTextElement();
            var inputUnchanged = inputRevisionAtStart === inputEditRevision
                && inputValueAtStart === (inputNow ? inputNow.value : '');
            // A reload decision authorizes replacing the state visible when it
            // was made, not edits made while its request is pending. Track input
            // history as well as values so editing away and back remains an edit.
            var reloadStillAuthorized = !options.force
                || forcedStateAtStart === comparable(currentPayload());
            if (options.reconcile) {
                var preserveInput = !options.discardLocalInput && unsavedInput();
                C.invalidate({ keepText: true, skipSave: true, silent: true,
                    reason: 'server-draft-changed' });
                // This transaction owns that invalidation. Its rendering failures
                // must not be mistaken for a response superseded by another task.
                generationAtStart = runtime.analysisGeneration;
                if (inputUnchanged && reloadStillAuthorized && !preserveInput)
                    return Promise.resolve(applyDraft(view)).then(function () { return stillCurrent() ? view : abandon(); });
                else showResumeChoice(view);
            } else if (inputUnchanged && reloadStillAuthorized
                    && (options.force || localStateIsPristine())) {
                return Promise.resolve(applyDraft(view)).then(function () { return stillCurrent() ? view : abandon(); });
            } else {
                // Keep restoring=true until the user chooses the authoritative
                // state; background polling and task actions remain blocked.
                showResumeChoice(view);
            }
            return view;
        }).catch(function (error) {
            if (!stillCurrent()) return abandon();
            if (options.onCurrentFailure) return options.onCurrentFailure(error);
            if (options.probe) throw error;
            runtime.restoring = false;
            setDraftDecisionPending(false);
            serverUnavailable(error);
            if (window.console) window.console.warn('[Taxonomy] Draft load failed', error);
            return null;
        });
    }

    function showResumeChoice(view) {
        setDraftDecisionPending(true);
        showActionAlert('info', text('resumeChoiceTitle'), text('resumeChoiceBody'), [
            {
                id: 'load-saved',
                label: text('loadSaved'),
                className: 'btn btn-sm btn-primary',
                handler: function () {
                    if (runtime.serverUnconfirmed) return loadDraft({ force: true, reconcile: true, discardLocalInput: true });
                    return applyDraft(view);
                }
            },
            {
                id: 'keep-local',
                label: text('keepLocal'),
                className: 'btn btn-sm btn-outline-secondary',
                handler: function () {
                    var needsCheck = runtime.serverUnconfirmed;
                    confirmDraft(view);
                    runtime.serverUnconfirmed = needsCheck;
                    runtime.version = view.version;
                    runtime.lastSavedComparable = comparable(view.payload);
                    runtime.conflict = false;
                    runtime.restoring = false;
                    setDraftDecisionPending(false);
                    var area = document.getElementById('statusArea');
                    if (area && area.dataset.analysisSessionMessage === 'resume-choice') {
                        area.replaceChildren();
                        delete area.dataset.analysisSessionMessage;
                    }
                    if (isStale()) showStaleActions();
                    if (needsCheck) return retryServerState();
                    queueSave(0);
                }
            }
        ], 'resume-choice');
    }

    function showDraftConflict() {
        runtime.conflict = true;
        setDraftDecisionPending(true);
        showActionAlert('danger', text('conflictTitle'), text('conflictBody'), [
            {
                id: 'reload-remote',
                label: text('reloadRemote'),
                className: 'btn btn-sm btn-light',
                handler: function () {
                    runtime.conflict = false;
                    loadDraft({ force: true });
                }
            },
            {
                id: 'preserve-requirement',
                label: text('preserveAsRequirement'),
                className: 'btn btn-sm btn-outline-dark',
                handler: function () {
                    openRequirementDialog(businessTextElement().value);
                }
            }
        ], 'conflict');
    }

    installDraftDecisionGuard();
    function recordInputEdit(event) {
        if (event.target === businessTextElement()) {
            inputEditRevision += 1;
            runtime.observedDraftComparable = null;
        }
    }
    document.addEventListener('input', recordInputEdit);
    document.addEventListener('change', recordInputEdit);

    Object.assign(C, {
        observeDraftChanges: observeDraftChanges,
        reconcileDraft: reconcileDraft,
        serverUnavailable: serverUnavailable,
        queueSave: queueSave,
        setDraftDecisionPending: setDraftDecisionPending,
        deleteDraft: deleteDraft,
        resetDraft: resetDraft,
        saveDraft: saveDraft,
        saveCurrentDraft: saveCurrentDraft,
        localStateIsPristine: localStateIsPristine,
        applyDraft: applyDraft,
        restoreRenderedState: restoreRenderedState,
        loadDraft: loadDraft,
        showResumeChoice: showResumeChoice,
        showDraftConflict: showDraftConflict
    });
}());
