/* Durable question recovery and viewport-visible Copilot feedback; no provider retry loop. */
(function () {
    'use strict';
    var C = window.__TaxonomyAnalysisSessionContext;
    if (!C || !window.TaxonomyRecoveryViewport) throw new Error('Recovery requires session and viewport modules');
    var S = C.S, busy = false, decisionBusy = false, poll = null, reading = false, liveWork = '';
    var generation = C.runtime.analysisGeneration || 0;
    var rejectedStartObservation = null;
    // Browser-only ownership. Never serialize callbacks or display generations with the draft.
    const refinements = new WeakMap();
    const restored = new WeakSet();
    const awaitingReceipt = new WeakSet();
    let subscription;
    const sourceOwners = new WeakMap();
    function own(context, refinement, previous) {
        if (!refinement) return;
        if (refinement.previewMode) context.previewMode = refinement.previewMode;
        // Only this browser-owned run can advance its accepted projection.
        const entry = {owner:refinement, projectedEvidence:context.pendingNodeEvidence ?? currentNodeEvidence()};
        entry.canProjectProgress = () => entry.projectedEvidence === currentNodeEvidence();
        entry.rememberProgress = () => { entry.projectedEvidence = currentNodeEvidence(); };
        if (previous) {
            const sourceGeneration = generation, saved = {};
            for (const key of ['currentRawScores','currentEffectiveScores','currentScores','currentScoreDetails',
                'currentProductSuitabilityScores','scoreSemanticsVersion','currentScoreSemanticsWarnings','lastAnalysisDurationMillis',
                'lastAnalysisStatus','activeAnalysisLanguage','currentRequirementEvidence','currentFunctionalDesign','currentSiblingAssessmentReviews']) saved[key] = S[key];
            saved.currentReasons = Object.assign({}, S.currentReasons);
            saved.currentNodeAssessments = Object.assign({}, S.currentNodeAssessments);
            entry.restoreSource = () => {
                if (context.workspaceId !== C.runtime.workspaceId || sourceGeneration !== (C.runtime.analysisGeneration || 0)
                        || C.runtime.invalidating || !entry.canProjectProgress()) return false;
                Object.assign(S,saved);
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
            clearTimeout(poll); poll = null; setBusy(false); remember(); ui.close(); update();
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
    // Presentation compatibility only. The server independently loads and authorizes the durable evidence.
    function evidenceChecksum(value) {
        // Keep persisted baselines bounded even for long explanations. These independent
        // integer checksums are presentation metadata, never server evidence or authorization.
        var hashes = [0x811c9dc5, 0x9e3779b9, 0x85ebca6b, 0xc2b2ae35];
        var primes = [0x01000193, 0x27d4eb2f, 0x165667b1, 0x5bd1e995];
        for (var at = 0; at < value.length; at++) {
            var code = value.charCodeAt(at);
            for (var lane = 0; lane < hashes.length; lane++) hashes[lane] = Math.imul(hashes[lane] ^ code, primes[lane]);
        }
        return 'v1:' + value.length + ':' + hashes.map(function (hash) {
            return (hash >>> 0).toString(16).padStart(8, '0');
        }).join('');
    }
    function nodeEvidence(raw, effective, displayed, reasons, assessments, siblingReviews) {
        var fields = [raw || {}, effective || {}, displayed || {}, reasons || {}];
        if (Object.keys(assessments || {}).length) fields.push(assessments);
        if (siblingReviews?.length) fields.push(siblingReviews);
        return evidenceChecksum(JSON.stringify(fields.map(function (values) {
            return Object.keys(values).sort().map(function (key) { return [key, values[key]]; });
        })));
    }
    function resultNodeEvidence(result) {
        var effective = result.effectiveScores || result.scores || {};
        return nodeEvidence(result.rawScores || result.scores, effective, result.scores || effective, result.reasons, result.nodeAssessments, result.siblingAssessmentReviews);
    }
    function currentNodeEvidence() {
        var effective = S.currentEffectiveScores || S.currentScores || {};
        return nodeEvidence(S.currentRawScores, effective, S.currentScores || effective, S.currentReasons, S.currentNodeAssessments, S.currentSiblingAssessmentReviews);
    }
    function requestedScope(request) { return request.taxonomyRequestedScope || request.analysisScope; }
    function evidenceScope(context) {
        var request = context.request, scope = requestedScope(request);
        return evidenceChecksum(JSON.stringify([context.id, context.workspaceId, request.businessText,
            scope?.mode || null, (scope?.taxonomyRoots || []).slice().sort(), ...(scope?.architectureFragments ? [true] : []), ...(scope?.publicAdministrationRevision ? [scope.publicAdministrationRevision] : [])]));
    }
    function acceptedNodeEvidence(context) {
        var baseline = context?.nodeEvidenceBaseline;
        return baseline && baseline.scope === evidenceScope(context) && Number.isSafeInteger(baseline.version)
            && typeof baseline.evidence === 'string' ? baseline : null;
    }
    function rememberNodeEvidence(result, context) {
        if (result.recovery?.id !== context.id || !Number.isSafeInteger(result.recovery?.version)) return;
        // recoveryContext is already saved/restored by the versioned draft lifecycle.
        // Retain the last accepted server evidence separately from editable score/reason maps.
        context.nodeEvidenceBaseline = { scope: evidenceScope(context), version: result.recovery.version,
            evidence: resultNodeEvidence(result) };
        context.acceptedAnalysisScope = result.analysisScope || context.request.analysisScope || null;
        context.acceptedProviderId = result.analysisProviderId || S.analysisProviderId || context.request.provider || null;
        var catalogue = Array.isArray(result.tree) && result.tree.length ? result.tree : S.taxonomyData || [];
        context.catalogueRootCodes = catalogue.map(function (root) { return root.code; }).sort();
    }
    function nodeEvidenceMatches(context) {
        var baseline = acceptedNodeEvidence(context);
        return Boolean(baseline && S.analysisRecovery?.id === context.id && baseline.version === S.analysisRecovery.version
            && baseline.evidence === currentNodeEvidence());
    }
    function stopped() { return S.analysisRecovery?.state === 'CANCELLED' || current()?.followupState === 'CANCELLED'; }
    function statusKnown() { return !current()?.syncState && !current()?.observationError; }
    function admissionRejected(context) {
        return Boolean(context && !context.confirmed && context.observationStatus === 404
            && [400,401,403,404,409,413,422,429].includes(context.rejectionStatus));
    }
    function decisionsAvailable() {
        return !busy && !decisionBusy && !current()?.evidenceConflict && statusKnown() && reading?.context !== current()
            && ['PAUSED', 'STOPPED', 'COMPLETED_WITH_GAPS'].includes(S.analysisRecovery?.state);
    }
    function errorStatus(error) { return Number(error.httpStatus || error.status) || 0; }
    function connectionFailure(error) {
        return ['NETWORK_ERROR', 'TIMEOUT'].includes(error.code)
            || !errorStatus(error) && /failed to fetch|network request failed|networkerror|load failed/i.test(error.message || '');
    }
    function recoveryGuidance(context) {
        if (context.evidenceConflict) return text(
            'Der Server hat einen anderen Ergebnisstand gespeichert. Die bisherige lokale Evidenz bleibt sichtbar. „Serverergebnis laden“ ersetzt sie durch den gespeicherten Stand, ohne neue KI-Anfrage.',
            'The server has saved a different result. The earlier local evidence remains visible. “Load saved server result” replaces it with the saved result without a new model request.');
        if (context.syncState === 'CHECKING') return text(
            'Der aktuelle Laufstatus wird geladen. Es wird keine weitere KI-Anfrage gesendet.',
            'Loading the current run status. No additional model request is being sent.');
        if (context.syncState === 'UNAVAILABLE') {
            if (context.observationStatus === 410) return text(
                'Die Aufbewahrungsfrist für diesen Analyselauf ist abgelaufen. Gespeicherte Portfolio-Snapshots sind weiterhin abrufbar.',
                'The retention period for this analysis run has ended. Saved portfolio snapshots remain available.');
            if ([401, 403].includes(context.observationStatus)) return text(
                'Der Laufstatus kann mit den aktuellen Zugriffsrechten nicht geladen werden. Prüfe den Zugang zu diesem Arbeitsbereich. Weitere Bewertungen bleiben bis zur Statusklärung gesperrt.',
                'The run status cannot be loaded with the current access rights. Check access to this workspace. Further assessments remain unavailable until the status is confirmed.');
            if (context.observationKind !== 'CONNECTION') return text(
                'Die Statusantwort konnte nicht verarbeitet werden. Der zuletzt geladene Ergebnisstand bleibt sichtbar. Lade den Status erneut; weitere Bewertungen bleiben bis zur Statusklärung gesperrt. Die technischen Angaben enthalten den Fehler.',
                'The status response could not be processed. The last loaded result remains visible. Load the status again; further assessments remain unavailable until it is confirmed. Technical details contain the error.');
            return text(
                'Die Verbindung zur Anwendung ist gestört; der aktuelle Laufstatus ist unbekannt. Der Server könnte noch weiterarbeiten. Der zuletzt geladene Ergebnisstand bleibt sichtbar. Prüfe zuerst die Verbindung und lade den Status, bevor du weitere Bewertungen anforderst.',
                'The connection to the application is interrupted; the current run status is unknown. The server may still be working. The last loaded result remains visible. Check the connection and load the status before requesting further assessments.');
        }
        if (context.recoveryEvent === 'CONFLICT') return text(
            'Die letzte Aktion wurde wegen eines Konflikts mit dem gespeicherten Lauf abgewiesen. Wir haben den aktuellen Stand geladen. Prüfe die aktualisierten Ergebnisse und offenen Bewertungen und wähle dann die passende Aktion. Die Aktion wurde nicht automatisch wiederholt.',
            'The last action was rejected because it conflicted with the saved run. We have loaded the current state. Review the updated results and open assessments before choosing the next action. The action was not repeated automatically.');
        if (context.recoveryEvent === 'UNCONFIRMED' || context.recoveryEvent === 'RECONNECTED') return text(
            'Der aktuelle Stand wurde vom Server geladen. Nach der Verbindungsunterbrechung wurde keine KI-Anfrage automatisch wiederholt. Richte die nächste Aktion nach dem angezeigten Laufstatus aus.',
            'The current state has been loaded from the server. No model request was repeated automatically after the connection interruption. Choose the next action according to the displayed run status.');
        if (context.recoveryEvent === 'REJECTED') return text(
            'Die letzte Aktion wurde vom Server abgewiesen. Der gespeicherte Laufstatus wurde neu geladen. Die technischen Angaben enthalten den Ablehnungsgrund.',
            'The server rejected the last action. The saved run status has been reloaded. Technical details contain the rejection reason.');
        if (S.analysisRecovery?.state === 'RUNNING') return text(
            'Die Analyse wird auf dem Server bearbeitet. Du kannst den Status aktualisieren oder den Lauf abbrechen.',
            'The analysis is being processed on the server. You can refresh its status or cancel the run.');
        return '';
    }
    function setBusy(value) {
        busy = value;
        if (!value) liveWork = '';
        ['copilotBtn', 'analyzeBtn'].forEach(function (id) {
            var b = document.getElementById(id);
            if (b) {
                b.disabled = value || (id === 'analyzeBtn' && window.TaxonomyStartupProgress?.analysisReady() === false);
                b.setAttribute('aria-busy', String(value));
            }
        });
        var spinner = document.getElementById('copilotSpinner');
        if (spinner) spinner.classList.toggle('d-none', !value);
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
    function partialResultMessage() {
        if (!S.currentArchView) return text(
            'Teilergebnis verfügbar. Für diesen Ergebnisstand liegt noch keine Architekturansicht vor. Offene Bewertungen bleiben erhalten.',
            'Partial result available. No architecture view is retained for this result yet. Unassessed areas remain open.');
        if (S.currentArchView && Array.isArray(S.currentArchView.includedElements) && !S.currentArchView.includedElements.length) {
            return text('Noch keine bewertete Architektur verfügbar. Auftrag und offene Prüfungen bleiben erhalten.',
                'No assessed architecture is available yet. The requirement and open assessments are retained.');
        }
        return text(
            'Architektur-Teilergebnis verfügbar. Offene Bereiche sind nicht negativ bewertet. Globale Lücken-, Muster- und Empfehlungsaussagen bleiben bis zur Nachbewertung offen.',
            'Partial architecture available. Open areas are not negative assessments. Global gap, pattern and recommendation conclusions remain open until assessment completes.');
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
    function relationBudget() {
        var b = S.currentRelationSearchReport?.budget;
        return b && [b.callsPerSlice, b.maxTotalCalls, b.newCalls, b.spentCalls]
            .every(function (value) { return Number.isSafeInteger(value) && value >= 0; }) ? b : null;
    }
    function relationBudgetTotal(b) {
        return text('Gesamtbudget der Relationssuche: ', 'Total budget for relationship search: ')
            + b.spentCalls + ' / ' + b.maxTotalCalls;
    }
    function memoryStop(context) {
        return /^MEMORY_PRESSURE(:|$)/m.test(context?.pauseReason || '');
    }
    function budgetStop(context) {
        if (memoryStop(context)) return null;
        return /^(CALL_BUDGET|TOTAL_CALL_BUDGET|SOURCE_LIMIT|WORK_LIMIT)(:|$)/m.exec(context?.pauseReason || '')?.[1];
    }
    function budgetStopGuidance(context) {
        var code = budgetStop(context);
        if (!code) return '';
        var reason = code === 'TOTAL_CALL_BUDGET' ? text('Das Gesamtbudget der Relationssuche ist erreicht. ',
            'The total relationship search budget has been reached. ')
            : code === 'CALL_BUDGET' ? text('Das Startbudget für neue Relationsprüfungen ist erreicht. ',
                'The initial budget for new relationship evaluations has been reached. ')
                : code === 'SOURCE_LIMIT' ? text('Die Quellengrenze dieses Abschnitts ist erreicht. ',
                    'The source limit for this section has been reached. ')
                    : text('Die Suchschrittgrenze dieses Abschnitts ist erreicht. ',
                        'The search-step limit for this section has been reached. ');
        return reason + text('Weitere Sucharbeit ist offen; gespeicherte Antworten bleiben erhalten. ',
            'Further search work remains open; saved answers are retained. ')
            + (code === 'TOTAL_CALL_BUDGET' ? text('Für neue Prüfungen muss das Gesamtbudget erhöht werden.',
                'The total budget must be increased before new evaluations can proceed.')
                : text('Fortsetzen nutzt das verbleibende Gesamtbudget. Die Grenzen stehen in den Servereinstellungen.',
                    'Continue uses the remaining total budget. Limits are available in Server settings.'));
    }
    function canOpenBudgetSettings(context) {
        return Boolean(budgetStop(context) && window.TaxonomyRoleSurface?.isAdministrator?.()
            && typeof window.navigateToPage === 'function' && document.getElementById('pref-relations-section'));
    }
    function message() {
        var r = S.analysisRecovery;
        if (!r) return '';
        var label = {
            RUNNING: text('Bewertung läuft', 'Assessment running'),
            PAUSED: text('Pausiert – Prüfung erforderlich', 'Paused – review required'),
            COMPLETED: text('Bewertung abgeschlossen', 'Assessment complete'),
            COMPLETED_WITH_GAPS: text('Teilergebnis – offene Bewertungsbereiche', 'Partial result – unassessed areas'),
            CANCELLED: text('Abgebrochen – gültige Ergebnisse erhalten', 'Cancelled – valid results retained'),
            STOPPED: text('Unterbrochen – gespeicherte Antworten erhalten', 'Interrupted – saved answers retained')
        }[r.state] || r.state;
        var c = current();
        if (c?.followupState === 'RUNNING') label = c.followupLabel;
        if (c?.followupState === 'PAUSED') label = text('Copilot-Folgeschritt fehlgeschlagen', 'Copilot follow-up failed');
        if (c?.followupState === 'CANCELLED') label = text('Abgebrochen – gültige Ergebnisse erhalten', 'Cancelled – valid results retained');
        if (c?.followupState === 'COMPLETED') label = text('Copilot abgeschlossen', 'Copilot complete');
        if (c?.followupState === 'COMPLETED_SCOPED') label = text('Gewählte Analyse abgeschlossen', 'Selected analysis complete');
        if (c?.followupState === 'COMPLETED_WITH_GAPS') label = text('Copilot beendet – Teilergebnis', 'Copilot finished – partial result');
        if (c?.evidenceConflict) label = text('Frühere lokale Evidenz – Serverergebnis verfügbar', 'Earlier local evidence – server result available');
        if (c?.syncState === 'CHECKING') label = text('Aktuellen Laufstatus laden', 'Loading current run status');
        if (c?.syncState === 'UNAVAILABLE') label = c.observationStatus === 410 ? text('Analyse abgelaufen', 'Analysis expired')
            : c.observationKind === 'CONNECTION'
            ? text('Verbindung gestört – Status unbekannt', 'Connection interrupted – status unknown')
            : text('Status unbekannt – erneute Prüfung erforderlich', 'Run status unknown – check again');
        var openCount = (r.openQuestions || []).length;
        var relations = S.currentRelationSearchReport?.progress?.verifiedRelations;
        var detail = (openCount ? ' · ' + openCount + text(' Prüfungen offen', ' assessments open') : '')
            + (Number.isFinite(relations) ? ' · ' + relations + text(' Beziehungen bestätigt', ' relations verified') : '');
        if (busy && liveWork && statusKnown()) return liveWork + detail;
        var budget = relationBudget();
        if (budget && r.state !== 'RUNNING') detail += ' · ' + relationBudgetTotal(budget);
        return label + ' · ' + (r.completedCalls || 0) + (c?.syncState
            ? text(' Abfragen zuletzt bestätigt', ' requests last confirmed') : text(' Abfragen abgeschlossen', ' requests complete')) + detail
            + (r.currentNode && r.state === 'RUNNING' && statusKnown() ? ' · ' + r.currentNode : '');
    }
    function update() {
        var r = S.analysisRecovery;
        var c = current();
        if (inScope(c) && !sourceOwners.has(c)) sourceOwners.set(c, window.TaxonomyApiClient?.captureWorkspaceSource?.());
        ui.update(message(), busy, Boolean(r && (['RUNNING', 'PAUSED', 'STOPPED'].includes(r.state)
            || c?.followupState === 'RUNNING' || c?.followupState === 'PAUSED')), restored.has(c));
        renderCoverage();
        if (typeof document.dispatchEvent === 'function') document.dispatchEvent(new CustomEvent('taxonomy:analysis-recovery-updated'));
    }
    function recordedPauseReason(result) {
        if (!['PAUSED', 'STOPPED'].includes(result.recovery?.state)) return null;
        var report = Object.prototype.hasOwnProperty.call(result, 'relationSearchReport')
            ? result.relationSearchReport : result.architectureView?.relationSearchReport;
        // Budget exhaustion can be recorded only in the relation report, while
        // errorMessage contains a partial-result summary or is absent entirely.
        var budget = /^(CALL_BUDGET|TOTAL_CALL_BUDGET|SOURCE_LIMIT|WORK_LIMIT)(:|$)/;
        var summary = result.errorMessage?.startsWith('RELATION_SEARCH_PARTIAL:');
        var reasons = [report?.stopReason, summary ? null : result.errorMessage]
            .concat((report?.warnings || []).filter(function (warning) { return budget.test(warning); }))
            .concat((report?.result?.unfinished || []).map(function (work) { return work.reason; })
                .filter(function (reason) { return budget.test(reason); }));
        return Array.from(new Set(reasons.filter(function (reason) {
            return typeof reason === 'string' && reason.trim();
        }))).join('\n') || null;
    }
    function hydrate(result, context, acceptSavedResult) {
        const workingView = window.TaxonomyCandidateEvidence?.workingView?.(result) || result?.architectureView;
        if (!result || !inScope(context)) return;
        const localEvidence = currentNodeEvidence();
        const projectedEvidence = refinements.get(context)?.projectedEvidence;
        const projected = projectedEvidence ?? context.pendingNodeEvidence;
        const pendingEvidenceMatches = projected === localEvidence;
        if (!acceptSavedResult && projected != null && !pendingEvidenceMatches) {
            context.evidenceConflict = true; return false;
        }
        if (!acceptSavedResult && context.request.analysisScope?.mode !== 'TAXONOMIES_ONLY'
                && !pendingEvidenceMatches && C.canHydrateAnalysisResult && !C.canHydrateAnalysisResult(result)) {
            context.evidenceConflict = true; return false;
        }
        var baseline = acceptedNodeEvidence(context);
        var completedSource = context.request.analysisScope?.mode === 'TAXONOMIES_ONLY'
            && ['COMPLETED', 'COMPLETED_WITH_GAPS'].includes(result.recovery?.state);
        if (!acceptSavedResult && completedSource && S.lastAnalyzedText === context.request.businessText
                && !pendingEvidenceMatches
                && (baseline ? baseline.evidence !== localEvidence : localEvidence !== resultNodeEvidence(result))) {
            // Refreshing a journal must not erase manual edits or independent assessment additions.
            // Legacy drafts without a baseline can only establish one from an exact evidence match.
            context.evidenceConflict = true; return false;
        }
        context.evidenceConflict = false;
        if (acceptSavedResult) {
            C.runtime.preserveRestoredEvidence = false;
            C.runtime.analysisReference = null; C.runtime.analysisEvidence = null;
            context.followups = {}; context.followupState = null;
            S.evaluatedNodes = new Set();
        }
        var previousScope = S.lastAnalysisScope;
        rememberNodeEvidence(result, context);
        delete context.pendingNodeEvidence;
        S.analysisRecovery = result.recovery || S.analysisRecovery;
        context.pauseReason = recordedPauseReason(result);
        S.analysisCoverage = result.analysisCoverage || null;
        S.currentCopilot = result.copilot || null;
        S.currentModelBinding = result.modelBinding || null;
        S.lastAnalysisScope = result.analysisScope || context.request.analysisScope || null;
        S.lastAnalysisReasonLength = result.analysisReasonLength || null;
        S.lastAnalysisLanguage = result.analysisLanguage || null;
        S.activeAnalysisLanguage = S.lastAnalysisLanguage;
        window.TaxonomyAnalysisScope?.acceptResult?.(S.lastAnalysisScope);
        if (Array.isArray(result.tree) && result.tree.length) S.taxonomyData = result.tree;
        S.currentRawScores = result.rawScores || {};
        S.currentEffectiveScores = result.effectiveScores || result.scores || {};
        S.currentScores = S.currentEffectiveScores;
        S.currentScoreDetails = result.scoreDetails || {};
        S.currentProductSuitabilityScores = result.productSuitabilityScores || {};
        S.scoreSemanticsVersion = result.scoreSemanticsVersion || 0;
        S.currentScoreSemanticsWarnings = result.scoreSemanticsWarnings || [];
        S.currentReasons = result.reasons || {};
        S.currentRequirementEvidence = result.requirementEvidence || null;
        S.currentFunctionalDesign = result.functionalDesign || null;
        S.currentNodeAssessments = result.nodeAssessments || {};
        S.currentSiblingAssessmentReviews = result.siblingAssessmentReviews || [];
        S.currentDiscrepancies = result.discrepancies || [];
        S.currentProductCoverageGaps = result.productCoverageGaps || [];
        // A temporary response without a view does not erase the accepted same-scope
        // architecture. An explicit replacement accepts only the saved server evidence.
        var sameEvidenceScope = !acceptSavedResult && !context.request.taxonomySourceContinuationId
            && context.request.includeArchitectureView !== false
            && S.lastAnalyzedText === context.request.businessText && sameScope(previousScope, S.lastAnalysisScope);
        S.currentArchView = workingView || (sameEvidenceScope ? S.currentArchView : null);
        window.TaxonomyExport?.retainArchitectureCatalogue?.(workingView, result.tree, result.modelBinding);
        var hasRelationEvidence = Object.prototype.hasOwnProperty.call(result, 'relationSearchReport')
            || (result.architectureView && Object.prototype.hasOwnProperty.call(
                result.architectureView, 'relationSearchReport'));
        if (hasRelationEvidence || result.candidateCohortSize != null || !sameEvidenceScope) {
            window.TaxonomyScoring?.acceptRelationSearchReport?.(result, workingView);
        }
        S.lastAnalyzedText = context.request.businessText;
        S.storedBusinessText = context.request.businessText;
        S.lastAnalysisProvider = result.provider || context.request.provider;
        S.analysisProviderId = result.analysisProviderId || context.request.provider || null;
        S.analysisOperationId = result.analysisOperationId || context.operationId || null;
        S.lastAnalysisStatus = result.status || 'UNKNOWN';
        S.lastAnalysisDurationMillis = result.analysisDurationMillis ?? null;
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
    function refresh(options) {
        options = options || {};
        var c = current();
        if (!inScope(c)) return Promise.resolve(false);
        if (reading?.context === c) {
            // A read sent before a rejected/lost write cannot confirm its outcome.
            return options.afterDecision ? reading.promise.then(function () {
                return inScope(c) ? refresh(Object.assign({}, options, { afterDecision: false })) : false;
            }) : reading.promise;
        }
        var observation = { context: c, version: S.analysisRecovery?.version, installedVersion: null };
        function localEvidence() { return C.currentAnalysisEvidence ? C.currentAnalysisEvidence() : currentNodeEvidence(); }
        var acceptedEvidence = options.acceptSavedResult ? localEvidence() : null;
        var wasOpen = Boolean(ui.isOpen?.()), recovering = Boolean(c.syncState || c.observationError);
        var reopen = wasOpen || Boolean(options.afterDecision && !options.deferDialog);
        reading = observation;
        if (recovering || options.afterDecision || wasOpen && !options.background) {
            observeDraftChanges(function () { c.syncState = 'CHECKING'; }); update();
            if (wasOpen) open();
        }
        observation.promise = Promise.resolve().then(async function () {
            try {
                var snapshot = options.snapshot || await request(c, '');
                if (!inScope(c)) return false;
                if (snapshot.recovery?.id !== c.id || !Number.isSafeInteger(snapshot.recovery?.version)
                        || snapshot.request?.businessText !== c.request.businessText) throw new Error(text(
                    'Keine bestätigte Statusantwort für diese Analyse.', 'No confirmed status response for this analysis.'));
                if (snapshot.recovery.version < (S.analysisRecovery?.version || 0)) {
                    // A completed write may have overtaken this older observation.
                    if ((S.analysisRecovery?.version || 0) > observation.version) return false;
                    throw new Error(text('Die Statusantwort ist veraltet. Lade den aktuellen Stand erneut.',
                        'The status response is outdated. Load the current state again.'));
                }
                var previousState = S.analysisRecovery?.state, previousVersion = S.analysisRecovery?.version;
                observation.installedVersion = snapshot.recovery.version;
                var applySnapshot = function () {
                    c.confirmed = true; c.syncState = null;
                    if (recovering && !c.recoveryEvent) c.recoveryEvent = 'RECONNECTED';
                    S.analysisRecovery = snapshot.recovery;
                    if (snapshot.clusterOperationId) { c.distributed = true; c.operationId = snapshot.clusterOperationId; }
                    c.observationError = null; c.observationStatus = null; c.observationKind = null;
                    // A running new attempt can still carry an older paused result.
                    if (!busy && snapshot.recovery.state !== 'RUNNING') {
                        const owner = refinements.get(c)?.owner;
                        if (owner && snapshot.result && (snapshot.result.recovery?.id !== c.id
                                || owner.acceptsRecovered?.(snapshot.result) === false)) {
                            c.evidenceConflict = true;
                        } else if (hydrate(snapshot.result, c, options.acceptSavedResult && acceptedEvidence === localEvidence()) && owner) {
                            owner.reconcile(snapshot.result);
                            refinements.delete(c);
                        } else if (owner && snapshot.result && c.evidenceConflict) {
                            owner.retainLocalEvidence?.(snapshot.result.status);
                        }
                        if (c.evidenceConflict) reopen = true;
                    }
                    c.request = snapshot.request;
                    if (snapshot.request.relationSourceContinuationId) c.noFollowups = true;
                };
                // Reading a durable operation in a second tab must not turn that
                // observer into a competing draft writer. Explicit result adoption
                // and existing local edits still require normal optimistic saving.
                var observedPayload = C.currentPayload && C.comparable ? C.comparable(C.currentPayload()) : null;
                var readOnlyObservation = !options.acceptSavedResult && !options.afterDecision && C.runtime
                    && observedPayload !== null && (observedPayload === C.runtime.lastSavedComparable
                        || observedPayload === C.runtime.observedDraftComparable);
                if (options.acceptSavedResult) applySnapshot();
                else observeDraftChanges(applySnapshot);
                if (!busy && !refinements.has(c)) observeProgress(c, snapshot);
                if (options.background && !c.evidenceConflict && previousState === snapshot.recovery.state && previousVersion === snapshot.recovery.version && !recovering)
                    reopen = false; // Progress heartbeats do not rebuild an open dialog.
                if (!busy && snapshot.recovery.state !== 'RUNNING') {
                    // A newly hydrated reference stays dirty until an explicit
                    // save (including source focus); ordinary observation stays read-only.
                    if (readOnlyObservation) remember();
                    else await save();
                    if (snapshot.recovery.state === 'PAUSED' && !ui.isDismissed?.()) reopen = true;
                }
                return true;
            } catch (error) {
                if (!inScope(c) || (S.analysisRecovery?.version || 0) > (observation.installedVersion ?? observation.version)) return false;
                observeDraftChanges(function () {
                    c.syncState = 'UNAVAILABLE'; c.observationError = error.message;
                    c.observationStatus = errorStatus(error); c.observationKind = connectionFailure(error) ? 'CONNECTION' : 'STATUS';
                });
                return false;
            } finally {
                if (reading === observation) reading = false;
                if (inScope(c)) {
                    update();
                    if (reopen && !busy) open();
                    if (S.analysisRecovery?.state === 'RUNNING' && statusKnown()) scheduleRead();
                }
            }
        });
        return observation.promise;
    }
    function stopObservation() {
        subscription?.monitor.stop();
        subscription = null;
    }
    function observeProgress(context, snapshot) {
        const id = snapshot.progressOperationId || snapshot.clusterOperationId;
        if (snapshot.recovery.state !== 'RUNNING') {
            if (subscription?.context === context) {
                subscription.monitor.finish(snapshot.result?.status || snapshot.recovery.state, false,
                    snapshot.result?.analysisDurationMillis, snapshot.result);
                subscription = null;
            }
            return;
        }
        if (!id || !window.TaxonomyAnalysisProgress?.observe
                || subscription?.id === id && subscription.context === context) return;
        stopObservation();
        const active = () => inScope(context) && !busy && S.analysisRecovery?.state === 'RUNNING';
        const monitor = window.TaxonomyAnalysisProgress.observe(id, {
            current:active, cancel:() => { if (active()) cancel(); },
            terminal:() => { if (active()) refresh({background:true}); },
            scores: snapshot => {
                if (!active() || context.pendingNodeEvidence !== currentNodeEvidence()) return;
                observeDraftChanges(() => window.TaxonomyScoring?.projectProgress?.(snapshot, true,
                    projection => window.TaxonomyAnalysisPreview?.presentRecoveredProgress?.(context.id, projection),
                    () => { context.pendingNodeEvidence = currentNodeEvidence(); }));
            }
        });
        subscription = {id, context, monitor};
    }
    function scheduleRead() {
        var context = current();
        // A distributed stream belongs to the originating page. A new browser has
        // no such stream and follows the same confirmed journal as a local run.
        if (context?.confirmed !== true || busy && context.distributed || !statusKnown()) return;
        clearTimeout(poll);
        const observing = subscription?.context === context && subscription.monitor.isCurrent();
        poll = setTimeout(function () { poll = null; refresh({ background: true }); }, observing ? 8000 : 1200);
    }
    // Capture presentation before scoring touches lastAnalyzedText or hides its panels.
    // Only the same continuation may retain this view; do not attach it to new evidence.
    function retainArchitecture(context, action) {
        var view = action !== 'START' && context.request.includeArchitectureView !== false
            && S.lastAnalyzedText === context.request.businessText ? S.currentArchView : null;
        var fields = view ? ['architectureViewPanel', 'architecturePlaceholder'].map(function (id) {
            var element = document.getElementById(id);
            return element ? { id: id, element: element, display: element.style.display } : null;
        }).filter(Boolean) : [];
        return function () {
            if (!view || !inScope(context) || S.currentArchView !== view) return;
            fields.forEach(function (field) {
                if (document.getElementById(field.id) === field.element) field.element.style.display = field.display;
            });
        };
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
                clearTimeout(poll); poll = null;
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
            clearTimeout(poll); poll = null;
            ui.close(); update(); await save();
        } catch (error) { if (inScope(c)) await recoverDecision(c, error); }
        finally {
            decisionBusy = false;
            if (inScope(c) && !busy && ui.isOpen?.()) open();
        }
    }
    function open() {
        var c = current(), r = S.analysisRecovery;
        var matchesWording = inScope(c);
        if (!r || !matchesWording && !canReviewCancellation(c)) return;
        var options = [];
        var questions = r.openQuestions || [];
        var selected = questions.find(function (q) { return !q.skipped; }) || questions[0];
        var selectedKeys = new Set(selected ? [selected.key] : []);
        // Resolve presentation names only from the retained snapshot, never from a newer catalogue.
        var names = new Map(), queue = Array.isArray(S.taxonomyData) ? S.taxonomyData.slice() : [], seen = new Set();
        for (var at = 0; at < queue.length && at < 100000; at++) {
            var node = queue[at]; if (!node || seen.has(node)) continue; seen.add(node);
            names.set(node.code, C.language() === 'de' ? node.nameDe || node.nameEn : node.nameEn || node.nameDe);
            if (Array.isArray(node.children) && queue.length + node.children.length <= 100000) queue.push.apply(queue, node.children);
        }
        function nodeLabel(q) { return (q.nodes || []).map(function (code) {
            var name = names.get(code); return name && name !== code ? name + ' (' + code + ')' : code;
        }).join(', '); }
        function semanticClarification(q) {
            return typeof q?.error === 'string' && /^(ROOT|RELATION)_UNRESOLVED:/.test(q.error);
        }
        function explanation(q) {
            if (!q) return '';
            if (semanticClarification(q)) return q.error.replace(/^(ROOT|RELATION)_UNRESOLVED:/, '').trim();
            if (q.outcomeUncertain) return text('Der Ausgang dieser Anfrage ist unklar. Eine Wiederholung benötigt Ihre Entscheidung.',
                'The outcome of this request is uncertain. Repeating it requires your decision.');
            var diagnostic = window.TaxonomyScoring?.explainDiagnostic?.(q.error);
            if (diagnostic) return diagnostic;
            return text('Diese Bewertung konnte nicht abgeschlossen werden. Andere verwertbare Ergebnisse bleiben erhalten.',
                'This assessment could not be completed. Other usable results are retained.');
        }
        var version = r.version;
        function decide(action, keys) {
            if (!inScope(c)) return;
            if (S.analysisRecovery?.version !== version || !decisionsAvailable()) { open(); return; }
            return run(action, keys);
        }
        var ready = decisionsAvailable();
        var refreshOption = { id: 'analysisRecoveryRefresh', shortLabel: text('Status laden', 'Load status'),
            label: c.syncState === 'UNAVAILABLE' ? text('Verbindung prüfen und Status laden', 'Check connection and load status')
                : text('Status aktualisieren', 'Refresh status'),
            disabled: reading?.context === c, handler: function () { return refresh(); } };
        if (!statusKnown()) options.push(refreshOption);
        if (matchesWording && c.evidenceConflict && statusKnown()) options.push({ id: 'analysisRecoveryLoadResult',
            label: text('Serverergebnis laden', 'Load saved server result'), disabled: Boolean(reading || busy),
            handler: function () { return refresh({ acceptSavedResult: true }); } });
        if ((c.extensionRejection || c.evidenceConflict || r.state === 'CANCELLED') && statusKnown()) options.push({ id: 'analysisRecoveryStartNew',
            label: text('Neue Analyse mit aktueller Auswahl starten (ersetzt sichtbare Ergebnisse)',
                'Start a new analysis with the current selection (replaces visible results)'),
            disabled: Boolean(reading || busy || !input()), handler: function () {
                if (!ownsContext(c) || !statusKnown() || S.analysisRecovery?.version !== version
                        || !matchesWording && !canReviewCancellation(c)) { open(); return; }
                return startAnalysis(c.noFollowups, true);
            } });
        if (ready && r.state === 'STOPPED') {
            options.push({ id: 'analysisRecoveryContinue', shortLabel: text('Fortsetzen', 'Continue'),
                label: text('Gespeicherten Stand fortsetzen', 'Continue saved progress'), handler: function () { return decide('CONTINUE'); } });
        } else if (!busy && !c.evidenceConflict && statusKnown() && r.state === 'COMPLETED' && !stopped()) {
            options.push({ id: 'analysisRecoveryRetryStage', label: text('Copilot fortsetzen', 'Continue Copilot'), handler: followups });
        }
        if (ready && canOpenBudgetSettings(c)) {
            options.push({ id: 'analysisRecoveryBudgetSettings', label: text('Budgeteinstellungen', 'Budget settings'),
                handler: function () {
                    if (!inScope(c) || !decisionsAvailable() || !canOpenBudgetSettings(c)) return;
                    ui.close();
                    window.navigateToPage('preferences');
                    var section = document.getElementById('pref-relations-section');
                    section.scrollIntoView({ block: 'start' });
                    section.focus({ preventScroll: true });
                } });
        }
        if (ready && !stopped() && selected) {
            options.push({ id: 'analysisRecoveryRetry', shortLabel: text('Neu bewerten', 'Reassess'), label: text('Neue KI-Bewertung anfordern', 'Request a new AI assessment'),
                handler: function () { if (selectedKeys.size) return decide('RETRY', Array.from(selectedKeys)); } });
            if (!selected.skipped) options.push({ id: 'analysisRecoverySkip', shortLabel: text('Offenlassen', 'Leave open'), label: text('Bereich offenlassen und fortfahren', 'Leave area unassessed and continue'),
                handler: function () { if (selectedKeys.size) return decide('SKIP', Array.from(selectedKeys)); } });
        }
        if (!stopped() && (['RUNNING', 'PAUSED', 'STOPPED'].includes(r.state) || ['RUNNING', 'PAUSED'].includes(c.followupState)))
            options.push({ id: 'analysisRecoveryCancelDialog', shortLabel: text('Abbrechen', 'Cancel'), label: text('Lauf abbrechen', 'Cancel run'), handler: cancel });
        if (matchesWording && statusKnown()) options.push(refreshOption);
        ui.open('Copilot', message(), function (body, el) {
            var guidance = recoveryGuidance(c);
            if (guidance) { var statusNote = el('p', guidance); statusNote.id = 'analysisRecoveryGuidance'; statusNote.setAttribute('role', 'status'); body.append(statusNote); }
            if (statusKnown() && ['PAUSED', 'STOPPED'].includes(r.state)) {
                var stopGuidance = memoryStop(c) ? text(
                    'Speicherschutz aktiv. Setzen Sie die Analyse fort, sobald wieder genügend Serverspeicher verfügbar ist. Gespeicherte Antworten bleiben erhalten.',
                    'The memory guard stopped this analysis. Continue when sufficient server memory is available. Saved answers are retained.')
                    : budgetStopGuidance(c);
                if (stopGuidance) body.append(el('p', stopGuidance));
                // A semantic question is independent of why execution stopped.
                // Always retain the actual stop diagnostics above the selection.
                var reason = el('p', text('Grund der Unterbrechung: ', 'Reason for interruption: ')
                    + (c.pauseReason || text('Kein konkreter Unterbrechungsgrund gespeichert.',
                        'No specific interruption reason was recorded.')));
                reason.id = 'analysisRecoveryStopReason';
                reason.style.whiteSpace = 'pre-wrap';
                body.append(reason);
            }
            var budget = relationBudget();
            if (budget && r.state !== 'RUNNING') {
                var budgetNote = el('p', relationBudgetTotal(budget) + ' · '
                    + text('Neue Prüfungen dieses Durchlaufs: ', 'New evaluations in this execution: ') + budget.newCalls
                    + ' · ' + text('Startbudget: ', 'Initial budget: ') + budget.callsPerSlice);
                budgetNote.id = 'analysisRecoveryRelationBudget';
                body.append(budgetNote);
            }
            var note = el('p', explanation(selected));
            body.append(note);
            body.append(el('p', text('Gültige Bewertungen bleiben erhalten. Unbekannt bedeutet nicht „nicht relevant“.',
                'Valid assessments are retained. Unknown does not mean irrelevant.')));
            if (c.observationError || c.decisionDiagnostic) {
                var diagnostics = el('details'); diagnostics.id = 'analysisRecoveryTechnical';
                diagnostics.append(el('summary', text('Technische Angaben', 'Technical details')),
                    el('pre', Array.from(new Set([c.decisionDiagnostic, c.observationError].filter(Boolean))).join('\n')));
                body.append(diagnostics);
            }
            if (c.followupError) body.append(el('p', c.followupError));
            if (!selected) return;
            if (!stopped() && ready) body.append(el('p', text(
                'Neu bewerten sendet eine neue KI-Anfrage für die gewählte Bewertung und setzt die Analyse fort. Offenlassen setzt die weitere Analyse fort; der betroffene Bereich bleibt nicht bewertet.',
                'Reassess sends a new AI request for the selected assessment and continues the analysis. Leave open continues the remaining analysis; the affected area stays unassessed.')));
            var assessmentState = el('p'), attempts = el('p'), uncertain = el('p'), clarification = el('p');
            function updateSelected() {
                note.textContent = explanation(selected);
                if (technical) technical.textContent = selected.error || '';
                assessmentState.textContent = selected.skipped
                    ? text('Bewertung offengelassen – betroffener Bereich nicht bewertet.', 'Assessment left unassessed – affected area remains open.')
                    : selected.error?.startsWith('ROOT_UNRESOLVED:')
                        ? text('Bereichsrelevanz erfordert Klärung.', 'Area relevance needs clarification.')
                    : selected.error?.startsWith('RELATION_UNRESOLVED:')
                        ? text('Beziehungsbewertung erfordert Klärung.', 'Relation assessment needs clarification.')
                        : text('LLM-Bewertung fehlgeschlagen.', 'LLM assessment failed.');
                attempts.textContent = text('Versuche: ', 'Attempts: ') + selected.attempts;
                uncertain.textContent = selected.outcomeUncertain ? text(
                    'Der Anbieter könnte die letzte Anfrage bereits verarbeitet oder berechnet haben. Nach einer Worker-Unterbrechung ist eine explizite Entscheidung erforderlich: wiederholen oder offenlassen. Gespeicherte gültige Antworten werden ohne erneute Anbieteranfrage wiederverwendet.',
                    'The provider may already have processed or billed the last request. After a worker interruption, an explicit decision is required: retry or leave open. Saved validated answers are reused without another provider request.') : '';
                uncertain.hidden = !selected.outcomeUncertain;
                var semantic = semanticClarification(selected);
                clarification.textContent = semantic ? text(
                    'Die fachliche Zuordnung ist offen. Du kannst den Bereich offenlassen und die übrige Analyse fortsetzen oder die Anforderung ergänzen und neu analysieren. Eine erneute KI-Bewertung kann ohne zusätzliche Informationen zur gleichen Unsicherheit führen.',
                    'The semantic assignment remains open. You can leave this area unassessed and continue the remaining analysis, or refine the requirement and start a new analysis. Another model assessment without additional information may lead to the same uncertainty.') : '';
                clarification.hidden = !semantic;
            }
            if (questions.length > 1) {
                var label = el('label', text('Offene LLM-Bewertung – betroffene Knoten: ', 'Open LLM assessment – affected nodes: '));
                var select = el('select'); select.id = 'analysisRecoveryQuestion'; select.className = 'form-select';
                questions.forEach(function (q) { var o = el('option', nodeLabel(q)); o.value = q.key; select.append(o); });
                select.value = selected.key;
                select.addEventListener('change', function () {
                    selected = questions.find(function (q) { return q.key === select.value; });
                    if (selectedKeys.size <= 1) { selectedKeys.clear(); selectedKeys.add(selected.key); }
                    updateSelected(); updateSelection();
                    if (multiple?.open) renderSelectionPage();
                    details.open = false; detailBody.replaceChildren(); loadedKey = null;
                });
                label.append(select); body.append(label);
            }
            else body.append(el('p', text('Betroffene Knoten: ', 'Affected nodes: ') + nodeLabel(selected)));
            var selectionSummary = el('p'); selectionSummary.id = 'analysisRecoverySelectionCount';
            function updateSelection() {
                selectionSummary.textContent = selectedKeys.size + text(' Prüfungen für diese Aktion ausgewählt.', ' assessments selected for this action.');
                var retry = options.find(function (o) { return o.id === 'analysisRecoveryRetry'; });
                if (retry) {
                    retry.disabled = !selectedKeys.size;
                    retry.label = selectedKeys.size > 1 ? text('Ausgewählte Prüfungen wiederholen', 'Retry selected assessments')
                        : text('LLM-Anfrage wiederholen und fortsetzen', 'Retry LLM request and continue');
                    var button = document.getElementById(retry.id);
                    if (button) { button.disabled = retry.disabled; button.textContent = retry.label; button.setAttribute('aria-label', retry.label);
                        if (button.dataset) button.dataset.fullLabel = retry.label; }
                }
                var skip = options.find(function (o) { return o.id === 'analysisRecoverySkip'; });
                if (skip) {
                    skip.disabled = !selectedKeys.size || questions.some(function (q) { return selectedKeys.has(q.key) && q.skipped; });
                    var skipButton = document.getElementById(skip.id); if (skipButton) skipButton.disabled = skip.disabled;
                }
            }
            var multiple, selectionPage, pageNumber = 0;
            function renderSelectionPage() {
                selectionPage.replaceChildren();
                questions.slice(pageNumber * 50, (pageNumber + 1) * 50).forEach(function (q) {
                    var label = el('label'); label.className = 'd-block';
                    var check = el('input'); check.type = 'checkbox'; check.checked = selectedKeys.has(q.key);
                    check.addEventListener('change', function () {
                        if (check.checked) selectedKeys.add(q.key); else selectedKeys.delete(q.key); updateSelection();
                    });
                    label.append(check, el('span', ' ' + nodeLabel(q))); selectionPage.append(label);
                });
                if (questions.length > 50) {
                    selectionPage.append(el('p', (pageNumber * 50 + 1) + '–' + Math.min((pageNumber + 1) * 50, questions.length) + ' / ' + questions.length));
                    [['analysisRecoveryPreviousPage', -1, text('Vorherige Seite', 'Previous page')],
                     ['analysisRecoveryNextPage', 1, text('Nächste Seite', 'Next page')]].forEach(function (entry) {
                        var button = el('button', entry[2]); button.type = 'button'; button.id = entry[0]; button.className = 'btn btn-sm btn-outline-secondary';
                        button.disabled = entry[1] < 0 ? pageNumber === 0 : (pageNumber + 1) * 50 >= questions.length;
                        button.addEventListener('click', function () { if (!button.disabled) { pageNumber += entry[1]; renderSelectionPage(); } }); selectionPage.append(button);
                    });
                }
            }
            if (questions.length > 1 && !busy && !stopped()) {
                multiple = el('details'); multiple.id = 'analysisRecoveryMultiple';
                multiple.append(el('summary', text('Mehrere Prüfungen auswählen', 'Select multiple assessments')));
                selectionPage = el('div'); multiple.append(selectionSummary, selectionPage); body.append(multiple);
                multiple.addEventListener('toggle', function () { if (multiple.open) renderSelectionPage(); });
            }
            updateSelection(); updateSelected(); body.append(assessmentState, clarification, attempts, uncertain);
            var details = el('details'); details.append(el('summary', text('Prompt und Antwort anzeigen', 'Show prompt and response')),
                el('p', text('Die Auswahl bezeichnet eine interne LLM-Anfrage und ihre betroffenen Knoten. Prompt und Antwort enthalten die Bewertungsdetails.',
                    'The selection identifies an internal LLM request and its affected nodes. The prompt and response contain the assessment details.')),
                el('p', text('Technische Originaldaten bleiben unverändert und können in einer anderen Sprache vorliegen. Neue Begründungen verwenden die ausgewählte KI-Antwortsprache.',
                    'Original technical evidence is preserved and may use a different language. New explanations use the selected AI answer language.')));
            var technical = el('p', selected.error || '');
            var detailBody = el('div'); details.append(technical, detailBody); body.append(details); var loadedKey = null;
            details.addEventListener('toggle', async function () {
                if (!details.open || loadedKey === selected.key) return;
                var key = selected.key; loadedKey = key;
                try {
                    var evidence = await request(c, '/questions/' + encodeURIComponent(key));
                    if (!inScope(c) || key !== selected.key) return;
                    detailBody.replaceChildren(window.TaxonomyPromptDisplay.render(evidence.prompt, {
                        headingTag: 'h3', originalLength: evidence.promptLength,
                        emptyMessage: text('Nicht gespeichert.', 'Not retained.')
                    }),
                        el('h3', text('Antwort', 'Response')), el('pre', evidence.rawResponse || text('Keine Antwort erhalten.', 'No response received.')));
                } catch (error) { if (!inScope(c) || key !== selected.key) return; loadedKey = null; detailBody.textContent = error.message; }
            });
        }, options);
    }
    function renderCoverage() {
        var tree = document.getElementById('taxonomyTree');
        if (!tree) return;
        window.TaxonomyBrowse?.refreshContainerSummaries?.(S.currentScores);
        var coverage = S.analysisCoverage;
        var warning = document.getElementById('analysisCoverageWarning');
        var isOpen = Boolean(coverage?.failedOrBlockedNodes);
        if (!isOpen) {
            warning?.remove();
        } else {
            if (!warning) {
                warning = document.createElement('div'); warning.id = 'analysisCoverageWarning';
                warning.className = 'analysis-coverage-warning'; tree.parentNode.insertBefore(warning, tree);
            }
            var message = text('Teilergebnis: ', 'Partial result: ') + coverage.failedOrBlockedNodes
                + text(' Knoten wegen offener Bewertung ungeklärt. Die übrigen Bewertungen bleiben gültig.',
                    ' nodes unresolved because assessment is open. Other assessments remain valid.');
            if (warning.textContent !== message) warning.textContent = message;
        }
        // Action buttons also carry data-code. Only actual catalogue rows get a badge.
        // Unchanged observations must not tear down/reinsert reading content on every heartbeat.
        tree.querySelectorAll('.tax-node[data-code]').forEach(function (node) {
            var code = node.getAttribute('data-code'), assessment = isOpen ? coverage.nodes?.[code] : null;
            var label = !assessment ? '' : assessment.reason && /^(FAILED|LEFT_OPEN|BLOCKED_BY|INTERRUPTED):/.test(assessment.reason)
                ? text('Nicht bewertet', 'Unassessed') : assessment.descendants !== 'COMPLETE'
                    && assessment.state !== 'UNKNOWN' ? text('Unterbaum teilweise bewertet', 'Subtree partly assessed') : '';
            var row = node.querySelector(':scope > .tax-node-header') || node;
            var badge = row.querySelector(':scope > .analysis-coverage-node');
            var id = 'analysisCoverage-' + code;
            var described = (row.getAttribute('aria-describedby') || '').split(/\s+/).filter(function (value) { return value && value !== id; });
            if (!label) { badge?.remove(); }
            else {
                if (!badge) {
                    badge = document.createElement('span'); badge.id = id;
                    badge.className = 'analysis-coverage-node';
                    row.append(document.createTextNode(' '), badge);
                }
                if (badge.textContent !== label) badge.textContent = label;
            }
            var next = described.join(' ');
            if ((row.getAttribute('aria-describedby') || '') !== next) {
                if (next) row.setAttribute('aria-describedby', next); else row.removeAttribute('aria-describedby');
            }
            // The visible state belongs to this header's name; keep the full
            // definition and score explanation in its existing descriptions.
            window.TaxonomyUtils?.syncTreeItemAccessibility?.(row);
        });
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
        clearTimeout(poll); poll = null;
        generation = C.runtime.analysisGeneration || 0;
        S.recoveryContext = context;
        setBusy(false); remember(); update();
        return true;
    }
    function scopeRoots(scope) {
        if (window.TaxonomyAnalysisScope?.roots) return window.TaxonomyAnalysisScope.roots(scope);
        var roots = scope?.taxonomyRoots || [];
        if (!roots.length) roots = (S.taxonomyData || []).map(function (root) { return root.code; });
        return Array.from(new Set(roots)).sort();
    }
    function sameScope(left, right) {
        return (left?.mode || 'FULL') === (right?.mode || 'FULL')
            && (left?.publicAdministrationRevision || null) === (right?.publicAdministrationRevision || null)
            && Boolean(left?.architectureFragments) === Boolean(right?.architectureFragments)
            && JSON.stringify(scopeRoots(left)) === JSON.stringify(scopeRoots(right));
    }
    function coversRoots(accepted, desired) {
        if (!(accepted?.taxonomyRoots || []).length) return true;
        var selected = scopeRoots(desired), retained = scopeRoots(accepted);
        return selected.length > 0 && selected.every(function (code) { return retained.includes(code); });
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
    function providerId(value) { return typeof value === 'string' && value.trim() ? value.trim().toUpperCase() : null; }
    function sameBasis(source, desired) {
        var saved = source.request, binding = S.currentModelBinding;
        if (source.catalogueRootCodes?.length && (S.taxonomyData || []).length
                && JSON.stringify(source.catalogueRootCodes) !== JSON.stringify(scopeRoots({taxonomyRoots:[]}))) return false;
        var selectedProvider = providerId(desired.provider);
        var acceptedProvider = providerId(source.acceptedProviderId || S.analysisProviderId || saved.provider);
        // A blank picker still means Server Default after GET freezes a concrete
        // provider. New admission checks its current identity on the server.
        if (Boolean(saved.analysisScope?.architectureFragments) !== Boolean(desired.analysisScope?.architectureFragments)
                || (saved.analysisScope?.publicAdministrationRevision || null) !== (desired.analysisScope?.publicAdministrationRevision || null)
                || Boolean(saved.candidateReview) !== Boolean(desired.candidateReview)
                || saved.businessText !== desired.businessText || (selectedProvider && selectedProvider !== acceptedProvider)
                || (saved.analysisLanguage || S.lastAnalysisLanguage || null) !== (desired.analysisLanguage || null)) return false;
        return ['expectedCommit', 'expectedSemanticRevision'].every(function (key) {
            var expected = desired[key];
            if (expected == null) return true; // omitted and explicit null make no model assertion
            var recorded = (key === 'expectedCommit' ? binding?.commit : binding?.semanticRevision) ?? saved[key];
            return expected === recorded;
        });
    }
    function extensionIntent(request, source, recovery) {
        return JSON.stringify([source.id, recovery.version, request.businessText, providerId(request.provider),
            request.analysisLanguage || null, request.analysisScope?.mode || 'FULL', scopeRoots(request.analysisScope),
            Boolean(request.includeArchitectureView), Boolean(request.candidateReview), request.maxArchitectureNodes ?? null,
            request.expectedCommit ?? null, request.expectedSemanticRevision ?? null, ...(request.analysisScope?.architectureFragments ? [true] : []),
            ...(request.analysisScope?.publicAdministrationRevision ? [request.analysisScope.publicAdministrationRevision] : [])]);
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
        var source = current(), recovery = S.analysisRecovery;
        if (discovery?.pending() || busy || decisionBusy || inScope(source) && (!statusKnown() || reading?.context === source
                || ['RUNNING', 'PAUSED', 'STOPPED'].includes(recovery?.state)
                || recovery?.state !== 'CANCELLED' && recovery?.openQuestions?.some(function (question) {
                    return question.outcomeUncertain && !question.skipped;
                })))
            return {kind:'OBSERVE', message:text('Der bisherige Lauf ist noch aktiv oder offen. Die neue Auswahl bleibt für den nächsten Start erhalten.',
                'The current run is still active or unresolved. Your selection is kept for the next start.')};
        if (!forceNew && canReviewCancellation(source)) return {kind:'OBSERVE', message:text(
            'Der Lauf wurde abgebrochen. Im Analyse-Status kannst du ausdrücklich eine neue Analyse starten; bis dahin bleibt das Teilergebnis erhalten.',
            'The run was cancelled. Analysis status lets you explicitly start a new analysis; the partial result is retained until then.')};
        if (!input()) return {kind:'INVALID', message:text('Bitte eine Anforderung eingeben.', 'Enter a requirement.')};
        var desired;
        try { desired = currentRequest(manual !== false, candidateReview === true); }
        catch (invalidScope) { return {kind:'INVALID', message:invalidScope.message}; }
        var fresh = {kind:'NEW', request:desired, message:text('Der nächste Start erzeugt eine neue Analyse für die aktuelle Bewertungsgrundlage.',
            'The next start creates a new analysis for the current assessment basis.')};
        if (forceNew) return fresh;
        if (!inScope(source)) {
            if (!source && S.lastAnalyzedText === desired.businessText && Object.keys(S.currentRawScores || S.currentScores || {}).length)
                return {kind:'UNBOUND', request:desired, message:text('Für diese Bewertungen fehlt eine gespeicherte Ausführungsquelle. Eine neue Analyse ersetzt die sichtbaren Ergebnisse.',
                    'These assessments have no retained execution source. A new analysis replaces the visible results.')};
            return fresh;
        }
        if (!['COMPLETED', 'COMPLETED_WITH_GAPS'].includes(recovery?.state))
            return {kind:'OBSERVE', message:text('Öffne zuerst den gespeicherten Analyse-Status.', 'Open the saved analysis status first.')};
        if (!nodeEvidenceMatches(source)) return {kind:'CONFLICT', message:text(
            'Bewertungen oder Begründungen wurden bearbeitet. Lade den gespeicherten Stand, um diese Analyse zu ergänzen.',
            'Assessments or explanations have been edited. Load the saved result to extend this analysis.')};
        if (!sameBasis(source, desired)) return fresh;
        if (source.extensionRejection?.intent === extensionIntent(desired, source, recovery)) return {kind:'REVIEW', message:text(
            'Die Ergänzung wurde abgewiesen. Im Analyse-Status kannst du eine neue Analyse mit der aktuellen Auswahl starten.',
            'The extension was rejected. Analysis status offers a new analysis with the current selection.')};
        var accepted = S.lastAnalysisScope || source.acceptedAnalysisScope || source.request.analysisScope;
        var covered = coversRoots(accepted, desired.analysisScope);
        if (covered && JSON.stringify(scopeRoots(accepted)) === JSON.stringify(scopeRoots(desired.analysisScope))
                && accepted?.mode === 'TAXONOMIES_ONLY' && desired.analysisScope.mode === 'FULL'
                && desired.includeArchitectureView && providerId(desired.provider))
            return {kind:'RELATIONS', request:desired, message:text('Die vorhandenen Bewertungen bleiben erhalten. Die Relationssuche wird ergänzt.',
                'Existing assessments are retained. Relationship search will be added.')};
        if (covered && (accepted?.mode || 'FULL') === desired.analysisScope.mode
                && desired.includeArchitectureView === Boolean(source.request.includeArchitectureView)
                && recovery.state === 'COMPLETED' && !recovery.openQuestions?.length && !S.analysisCoverage?.failedOrBlockedNodes)
            return {kind:'REUSE', request:desired, message:text('Analyse abgeschlossen: Die gewählten Teiltaxonomien sind bereits vollständig bewertet.',
                'Analysis complete: the selected taxonomies are already fully assessed.')};
        return {kind:'EXTEND', request:desired, message:text(
            'Vorhandene Bewertungen bleiben erhalten. Die gewählten neuen und offenen Bereiche werden ergänzt.',
            'Existing assessments are retained. New and unfinished selected areas will be added.')};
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
                clearTimeout(poll); poll = null;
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
    function hasDisplayedEvidence() {
        return ['currentScores','currentRawScores','currentEffectiveScores','currentReasons','currentNodeAssessments']
            .some(key => Object.keys(S[key] || {}).length > 0)
            || S.currentRelationSearchReport?.sources?.length > 0;
    }
    function changesCandidateCohort(plan) {
        if (!current()?.request.candidateReview || !['EXTEND','RELATIONS'].includes(plan.kind)) return false;
        var accepted = S.lastAnalysisScope || current().acceptedAnalysisScope || current().request.analysisScope;
        return JSON.stringify((accepted?.taxonomyRoots || []).slice().sort())
            !== JSON.stringify((plan.request?.analysisScope?.taxonomyRoots || []).slice().sort());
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
        if (inScope(source) && (!statusKnown() || reading?.context === source)) { open(); return; }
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
        return !busy && !decisionBusy && !reading && !C.runtime.invalidating && !C.runtime.resetting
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
        clearTimeout(poll); poll = null; S.recoveryContext = null; S.analysisRecovery = null;
        generation = C.runtime.analysisGeneration || 0; setBusy(false); remember(); ui.close();
        // The imported coverage remains valid metadata; only the execution binding is discarded.
        update();
    });
    document.addEventListener('taxonomy:analysis-draft-restored', restore);
    document.addEventListener('taxonomy:analysis-source-ready', restore);
    document.addEventListener('taxonomy:view-rendered', renderCoverage);
    document.addEventListener('taxonomy:analysis-draft-reset', function () {
        clearTimeout(poll); poll = null; S.recoveryContext = null; S.analysisRecovery = null; S.analysisCoverage = null; S.currentCandidateCohortSize = null; S.currentRelationSearchReport = null;
        generation = C.runtime.analysisGeneration || 0; setBusy(false); remember(); ui.close(); update();
    });
    document.getElementById('businessText')?.addEventListener('input', function () {
        invalidateDiscovery();
        if (current() && !inScope(current())) { clearTimeout(poll); poll = null; setBusy(false); ui.close(); ui.update('', false, false); }
    });
    document.addEventListener('taxonomy:analysis-invalidated', function () {
        clearTimeout(poll); poll = null; setBusy(false); ui.close(); ui.update('', false, false);
        remember();
    });
    // Observe live activity, without a timer which changes focus, scroll position or score values.
    document.addEventListener('taxonomy:analysis-progress', function (event) {
        if (!inScope(current()) || stopped()) return;
        var snapshot = event.detail;
        if (!busy) return;
        if (snapshot?.transport === 'artemis') {
            current().distributed = true; current().operationId = snapshot.operationId;
            clearTimeout(poll); poll = null;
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
        isStatusKnown: function () { return statusKnown() && reading?.context !== current(); },
        hasOpenEvaluations: function () { return !statusKnown() || Boolean(S.analysisCoverage?.failedOrBlockedNodes)
            || Boolean(S.analysisRecovery?.openQuestions?.length)
            || ['PAUSED', 'STOPPED', 'CANCELLED', 'COMPLETED_WITH_GAPS'].includes(S.analysisRecovery?.state); } };
}());
