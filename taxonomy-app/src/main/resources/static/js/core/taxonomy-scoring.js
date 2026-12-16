/* Wire the scoring surface and adapt legacy event streams and leaf follow-ups. */

(function () {
    'use strict';

    var t = TaxonomyI18n.t;
    var S = window.TaxonomyState;
    var leafRequests = new WeakMap();
    // B (browse functions) resolved lazily — script may load before taxonomy-browse.js
    function B() { return window.TaxonomyBrowse || {}; }

    // ── Utility ───────────────────────────────────────────────────────────────
    var escapeHtml = TaxonomyUtils.escapeHtml;
    function isGermanLocale() {
        var locale = window.TaxonomyI18n && typeof window.TaxonomyI18n.getLocale === 'function'
            ? window.TaxonomyI18n.getLocale()
            : document.documentElement.lang;
        return String(locale || '').toLowerCase().startsWith('de');
    }
    function architectureTitleWithOriginal(element) {
        return (element.title || '') + (element.originalTitle ? ' (' + element.originalTitle + ')' : '');
    }

    const {scoreText} = window.TaxonomyScoreState;
    const scores = window.TaxonomyScoreState.create(S);
    const {acceptAnalysisReasonLength, mergeSiblingAssessmentReviews} = scores;
    const shared = {state:S, browse:B, translate:t, escapeHtml, isGermanLocale, scores};
    const view = window.TaxonomyScoreView.create(shared);
    const {applyScoreToNode, describeScore, syncVisibleScoreNodes, markNodeAsEvaluating, expandMatched,
        highlightScoringPaths, expandNodeByCode, setAnalyzing, showLeafJustificationModal} = view;
    const log = window.TaxonomyAnalysisLog.create({...shared, scoreLabel:view.scoreLabel,
        effectiveProductScore:scores.effectiveProductScore});
    const {clearAnalysisLog, updateAnalysisLog, appendLlmLogEntry, renderAnalysisFeedback, explainDiagnostic} = log;
    const assessment = window.TaxonomyAssessmentView.create({...shared, scoreText, architectureTitleWithOriginal, expandNodeByCode});
    const {renderRelationSearchReport, projectArchitecture, renderArchitectureView, relationSearchReportFrom,
        acceptRelationSearchReport, clearDerivedAnalysisView, renderIndependentRelationSearchReport,
        renderSuggestedRelations, refreshSuggestedRelationsBulkActions, renderSummaryView} = assessment;
    assessment.installHypothesisCommands();
    const results = window.TaxonomyAnalysisResult.create({...shared, view, assessment, log});
    const {applyAnalysisResult, projectProgress, applyLocalRawScores} = results;
    const execution = window.TaxonomyAnalysisExecution.create({...shared, view, log, assessment, results});
    const {runAnalysis, resumeAnalysis, runInteractiveAnalysis} = execution;

    // ── Streaming analysis (list / tabs views) ────────────────────────────────
    function runStreamingAnalysis() {
        const text = view.requirement();
        if (!text) {
            B().showStatus('warning', t('scoring.enter.requirement'));
            return;
        }

        var requestedScope;
        try { requestedScope = window.TaxonomyAnalysisScope?.read(); }
        catch (invalidScope) {
            B().showStatus('warning', invalidScope.message);
            window.TaxonomyAnalysisScope?.revealInvalidSelection?.();
            return;
        }
        const current = execution.select();
        const provider = view.provider();
        execution.reset({businessText:text, provider:provider || null, analysisScope:requestedScope || null,
            analysisLanguage:window.TaxonomyContentLanguage?.analysis() || (isGermanLocale() ? 'de' : 'en')});
        setAnalyzing(true);
        B().clearStatus();
        clearAnalysisLog();
        log.clearPrompts();
        view.field().classList.remove('stale-results');

        // Render a clean tree without scores first
        B().renderView(S.taxonomyData, null);

        var url = '/api/analyze-stream?businessText=' + encodeURIComponent(text)
            + '&analysisLanguage=' + encodeURIComponent(S.activeAnalysisLanguage);
        var selectedModel = window.TaxonomyArchitectureLifecycle?.selectedAnalysisModel?.();
        if (selectedModel) {
            var modelQuery = new URLSearchParams(selectedModel).toString();
            if (modelQuery) url += '&' + modelQuery;
        }
        if (requestedScope) {
            url += '&analysisMode=' + encodeURIComponent(requestedScope.mode);
            requestedScope.taxonomyRoots.forEach(function (root) { url += '&taxonomyRoots=' + encodeURIComponent(root); });
        }
        if (provider && provider !== 'MANUAL') {
            url += '&provider=' + encodeURIComponent(provider);
        }
        const eventSource = new EventSource(url);
        var finalized = false;

        function listen(name, receive) {
            eventSource.addEventListener(name, function (event) {
                if (finalized || !current()) { eventSource.close(); return; }
                let data;
                try {
                    data = JSON.parse(event.data);
                } catch (error) {
                    transportError();
                    return;
                }
                scores.acceptIdentity(data);
                receive(data);
            });
        }

        listen('phase', function (data) {
            B().showStatus('info', data.message);
        });

        listen('scores', function (data) {
            let changed;
            try {
                changed = scores.applyBatch(data);
            } catch (invalid) {
                // Validate before mutating the current evidence. Never inject error zeros.
                S.lastAnalysisStatus = 'PARTIAL';
                B().showStatus('warning', invalid.message);
                return;
            }
            view.renderChanges(changed);
            window.TaxonomyRequirementEvidence?.refresh();
            log.recordPrompt(data);
        });

        listen('expanding', function (data) {
            expandNodeByCode(data.parentCode);
            data.childCodes.forEach(function (code) {
                markNodeAsEvaluating(code);
            });
        });

        function finish(data, failed) {
            finalized = true;
            eventSource.close();
            setAnalyzing(false);
            results.finishStream(data, text, failed);
        }

        listen('complete', data => finish(data, false));
        listen('error', data => finish(data, true));
        eventSource.onerror = transportError;

        function transportError() {
            if (finalized || !current()) { eventSource.close(); return; }
            finalized = true;
            eventSource.close();
            setAnalyzing(false);
            S.lastAnalysisStatus = 'ERROR';
            B().showStatus('danger', t('analyze.connection.lost'));
        }
    }


    // ── Leaf Justification ────────────────────────────────────────────────────
    function canRequestFollowUp() {
        if (window.TaxonomyAnalysisSession && !window.TaxonomyAnalysisSession.state().ready) return false;
        if (S.lastAnalysisProvider && !S.analysisProviderId && !S.analysisOperationId) {
            B().showStatus('warning', t('scoring.followup.unavailable'));
            return false;
        }
        return true;
    }

    function requestLeafJustification(nodeCode, btnEl) {
        if (!S.storedBusinessText) {
            B().showStatus('warning', t('analyze.no.text'));
            return;
        }
        if (!canRequestFollowUp()) return;
        const previous = leafRequests.get(btnEl);
        const originalText = previous?.originalText || btnEl.textContent;
        const token = {originalText};
        leafRequests.set(btnEl, token);
        const currentContext = window.TaxonomyApiClient.captureContext();
        const isCurrent = () => leafRequests.get(btnEl) === token && currentContext();
        btnEl.disabled = true;
        btnEl.textContent = t('scoring.generating');
        btnEl.setAttribute('aria-busy','true');

        return window.AnalysisApi.justifyLeaf({
            nodeCode: nodeCode,
            analysisLanguage: S.activeAnalysisLanguage || S.lastAnalysisLanguage || window.TaxonomyContentLanguage?.analysis(),
            businessText: S.storedBusinessText,
            scores: S.currentScores || {},
            reasons: S.currentReasons || {},
            provider: S.analysisProviderId || null,
            operationId: S.analysisOperationId || null
        }, {isCurrent, onPending: window.AnalysisAdapterApi?.pendingButton(btnEl)}).then(r => r.json()).then(data => {
            if (isCurrent()) showLeafJustificationModal(nodeCode, data.justification || t('scoring.no.justification'));
        }).catch(err => {
            if (isCurrent() && err.code !== 'ABORTED') {
                B().showStatus('danger', t('scoring.justify.failed', nodeCode, err.message));
            }
        }).finally(() => {
            if (leafRequests.get(btnEl) === token) {
                leafRequests.delete(btnEl);
                btnEl.removeAttribute('aria-busy');
                btnEl.disabled = false;
                btnEl.textContent = originalText;
            }
        });
    }

    // ── Public API ────────────────────────────────────────────────────────────
    window.TaxonomyScoring = {
        runAnalysis: runAnalysis,
        applyAnalysisResult: applyAnalysisResult,
        projectProgress: projectProgress,
        resumeAnalysis: resumeAnalysis,
        runInteractiveAnalysis: runInteractiveAnalysis,
        runStreamingAnalysis: runStreamingAnalysis,
        applyScoreToNode: applyScoreToNode,
        describeScore: describeScore,
        formatPercentage: function (value) { return scoreText(value) + '%'; },
        applyLocalRawScores: applyLocalRawScores,
        syncVisibleScoreNodes: syncVisibleScoreNodes,
        markNodeAsEvaluating: markNodeAsEvaluating,
        expandMatched: expandMatched,
        highlightScoringPaths: highlightScoringPaths,
        expandNodeByCode: expandNodeByCode,
        setAnalyzing: setAnalyzing,
        clearAnalysisLog: clearAnalysisLog,
        updateAnalysisLog: updateAnalysisLog,
        appendLlmLogEntry: appendLlmLogEntry,
        requestLeafJustification: requestLeafJustification,
        canRequestFollowUp: canRequestFollowUp,
        showLeafJustificationModal: showLeafJustificationModal,
        renderRelationSearchReport: renderRelationSearchReport,
        projectArchitecture: projectArchitecture,
        renderArchitectureView: renderArchitectureView,
        renderAnalysisFeedback: renderAnalysisFeedback,
        explainDiagnostic: explainDiagnostic,
        relationSearchReportFrom: relationSearchReportFrom,
        acceptRelationSearchReport: acceptRelationSearchReport,
        acceptAnalysisReasonLength: acceptAnalysisReasonLength,
        mergeSiblingAssessmentReviews: mergeSiblingAssessmentReviews,
        clearDerivedAnalysisView: clearDerivedAnalysisView,
        renderIndependentRelationSearchReport: renderIndependentRelationSearchReport,
        renderSuggestedRelations: renderSuggestedRelations,
        refreshSuggestedRelationsBulkActions: refreshSuggestedRelationsBulkActions,
        renderSummaryView: renderSummaryView,
        escapeHtml: escapeHtml
    };

})();
