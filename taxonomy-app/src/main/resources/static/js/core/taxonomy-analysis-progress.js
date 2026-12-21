/* Live analysis wiring. The active view owns accepted results, independently of polling. */
(function () {
    'use strict';
    var active = null, diagnosticGeneration = 0;
    function clearDetachedDiagnostics() {
        diagnosticGeneration++;
        document.getElementById('analysisCancellationDiagnostics')?.remove();
    }
    function context() {
        var shared = window.__TaxonomyAnalysisSessionContext;
        var runtime = shared && shared.runtime || {};
        return { workspaceId: runtime.workspaceId || '', generation: runtime.analysisGeneration || 0,
            invalidating: Boolean(runtime.invalidating) };
    }
    function german() {
        var i18n = window.TaxonomyI18n;
        return String(i18n && i18n.getLocale ? i18n.getLocale() : document.documentElement.lang || '').startsWith('de');
    }
    function text(de, en) { return german() ? de : en; }

    const {isTerminal} = window.TaxonomyProgressMonitor;
    function createMonitor(options) {
        return window.TaxonomyProgressMonitor.create({lifecycle: window, ...options});
    }
    const model = window.TaxonomyProgressWork.create({
        text, german, isTerminal, catalogue: () => window.TaxonomyState?.taxonomyData
    });
    const {presentation, showRecent, reportUnconfirmed} = window.TaxonomyProgressView.create({
        document: typeof document === 'undefined' ? null : document, text, isTerminal, model,
        compactViewport: () => window.matchMedia?.('(max-width: 480px) and (max-height: 320px)').matches,
        copyText: raw => window.TaxonomyUtils.copyText(raw),
        renderPrompt: (prompt, options) => window.TaxonomyPromptDisplay.render(prompt, options)
    });

    function start(id, onScores, onResult, expectedScope, observer) {
        function focusState(message, start = false, finished = false) {
            if (document.getElementById('analysisFocusStrip'))
                document.dispatchEvent(new CustomEvent('taxonomy:analysis-focus-state', {detail:{id,message,start,finished}}));
        }
        if (active) observer ? active.stop() : active.cancelAndStop();
        clearRecent();
        // A terminal status stops polling. The current panel can still receive the final
        // result, until a replacement is mounted or the workspace changes.
        function acceptsResult() { return active === monitor && monitor.isInScope(); }
        const view = presentation({
            valid: acceptsResult,
            readDetail: callId => monitor.detail(callId),
            cancel: () => observer ? observer.cancel() : monitor.cancel(),
            retry: () => monitor.recoverResult()
        });
        const monitor = createMonitor({
            id: id, observer: observer, context: function () { return Object.assign({}, expectedScope || {}, context()); },
            api: window.TaxonomyAnalysisSessionApi,
            setTimeout: window.setTimeout.bind(window), clearTimeout: window.clearTimeout.bind(window),
            onSnapshot: function (snapshot, changed) {
                if (observer && !observer.current()) { monitor.stop(); return; }
                view.render(snapshot);
                document.dispatchEvent(new CustomEvent('taxonomy:analysis-progress', { detail: snapshot }));
                if (!acceptsResult()) return;
                if (observer && isTerminal(snapshot.status)) {
                    observer.terminal();
                } else if (changed && onScores) onScores(snapshot);
            },
            onUnavailable: (...args) => {
                if (!acceptsResult()) return;
                focusState(text('Status nicht verfügbar','Status unavailable'));
                view.unavailable(...args);
            },
            onCancelling: view.cancelling,
            onResult: onResult ? function (result) {
                if (acceptsResult()) onResult(result);
            } : null
        });
        const diagnosticScope = diagnosticGeneration;
        let warned = false;
        function detachRefinement() {
            monitor.cancelAndStop(function (outcome) {
                // Only this operation's presentation can show the outcome. A late cancellation
                // response must never update the replacement run or another workspace's panel.
                if (diagnosticScope !== diagnosticGeneration || !monitor.isInScope()) return;
                if (active === monitor) view.detached(id, outcome);
                if (outcome === 'UNCONFIRMED' && !warned) { warned = true; reportUnconfirmed(id); }
            });
        }
        function transportFailed() {
            if (acceptsResult()) focusState(text('Verbindung verloren','Connection lost'));
            monitor.cancelAndStop();
            view.unavailable('CONNECTION_LOST', true);
        }
        let finished = false;
        function finish(status, refreshDiagnostics, measuredDuration, finalResult) {
            if (finished || !acceptsResult()) return;
            finished = true;
            monitor.stop();
            // A diagnostic snapshot may still be bounded after the full result arrives.
            // Only an accepted, untruncated final map can close its preview notice.
            var finalAssessmentsComplete = Boolean(finalResult && finalResult.nodeAssessments
                && typeof finalResult.nodeAssessments === 'object' && !Array.isArray(finalResult.nodeAssessments)
                && finalResult.nodeAssessmentsTruncated !== true);
            view.finished(status, measuredDuration, finalAssessmentsComplete);
            focusState(status === 'COMPLETED' ? text('Abgeschlossen','Completed')
                : status === 'CANCELLED' ? text('Abgebrochen','Cancelled')
                : status === 'FAILED' ? text('Fehlgeschlagen','Failed') : String(status),false,true);
            if (refreshDiagnostics === false) return;
            monitor.finalSnapshot().then(function (snapshot) {
                if (!snapshot || !acceptsResult()) return;
                view.render(snapshot, true);
                view.finished(status, measuredDuration, finalAssessmentsComplete);
            }).catch(function () {
                if (acceptsResult()) view.finalDiagnosticsUnavailable();
            });
        }
        active = monitor;
        focusState(text('Analyse gestartet','Analysis started'),true);
        return {...monitor, acceptsResult, detachRefinement, transportFailed, finish};
    }
    var recentLoaded = null, recentRead = null, recentEpoch = 0;
    function clearRecent() {
        recentEpoch++; recentLoaded = null; recentRead = null;
        var panel = document.getElementById('analysisRecentRuns');
        if (panel) panel.remove();
    }
    function refreshRecent(force) {
        var session = window.TaxonomyAnalysisSession;
        if (!session || !session.state().ready || active && active.isCurrent()) return Promise.resolve(false);
        var initial = context(), epoch = recentEpoch;
        var key = JSON.stringify([initial.workspaceId, initial.generation]);
        if (recentRead) return recentRead;
        if (!force && recentLoaded === key) return Promise.resolve(false);
        var controller = new AbortController();
        var deadline = window.setTimeout(function () { controller.abort(); }, 5000);
        function valid() {
            var now = context();
            return recentEpoch === epoch && now.workspaceId === initial.workspaceId
                && now.generation === initial.generation && !now.invalidating && session.state().ready;
        }
        recentRead = window.TaxonomyAnalysisSessionApi.getRecentRuns({
            workspaceId: initial.workspaceId, signal: controller.signal
        }).then(function (response) { return response.json(); }).then(function (runs) {
            if (!valid() || active && active.isCurrent()) return false;
            recentLoaded = key;
            runs = (Array.isArray(runs) ? runs : []).filter(function (run) {
                return run.transport === 'artemis' && run.scope
                    && (run.scope.workspaceId || '') === (initial.workspaceId || '');
            }).sort(function (left, right) {
                function running(run) { return ['QUEUED', 'RUNNING', 'CANCELLING'].indexOf(run.status) >= 0 ? 1 : 0; }
                return running(right) - running(left) || right.startedAt - left.startedAt;
            }).slice(0, 10);
            return showRecent(runs, valid, (id, scope) => window.TaxonomyScoring?.resumeAnalysis(id, scope));
        }).catch(function () { return false; }).finally(function () {
            window.clearTimeout(deadline);
            if (epoch === recentEpoch) recentRead = null;
        });
        return recentRead;
    }
    window.TaxonomyAnalysisProgress = { createMonitor: createMonitor, start: start,
        observe: (id, callbacks) => start(id, callbacks.scores, null, null, callbacks),
        workSummary: model.workSummary, refreshRecent: refreshRecent };
    if (window.TaxonomyAnalysisSessionReady && typeof window.TaxonomyAnalysisSessionReady.then === 'function') {
        window.TaxonomyAnalysisSessionReady.then(function (ready) { if (ready) refreshRecent(); });
    }
    if (typeof document !== 'undefined' && document.addEventListener) {
        document.addEventListener('taxonomy:repository-context-changed', function (event) {
            if (!event.detail?.selectionChanged) return;
            clearDetachedDiagnostics();
            var streaming = window.TaxonomyScoring?.cancelStreamingAnalysis?.();
            var observing = active !== null;
            if (active) {
                // Only detach the local observer. Other tabs can still use the admitted job.
                active.stop();
                active = null;
            }
            if (observing || streaming) window.TaxonomyScoring?.setAnalyzing?.(false);
            document.getElementById('analysisLiveProgress')?.remove();
            var refresh = recentRead || document.getElementById('analysisRecentRuns');
            clearRecent();
            if (refresh) refreshRecent();
        });
        ['taxonomy:analysis-invalidated', 'taxonomy:analysis-cancelled'].forEach(function (name) {
            document.addEventListener(name, function (event) {
                if (name === 'taxonomy:analysis-invalidated') clearDetachedDiagnostics();
                if (active) {
                    // A remote draft revision only replaces this tab's view. It
                    // must not cancel durable work still used by another tab.
                    var observedChange = name === 'taxonomy:analysis-invalidated'
                        && ['server-draft-changed', 'server-draft-missing', 'server-workspace-unavailable']
                            .includes(event.detail?.reason);
                    if (observedChange) active.stop();
                    else active.cancelAndStop();
                    active = null;
                }
                clearRecent();
                if (name === 'taxonomy:analysis-invalidated') {
                    document.getElementById('analysisLiveProgress')?.remove();
                }
            });
        });
        document.addEventListener('taxonomy:analysis-draft-restored', function () {
            window.setTimeout(function () { refreshRecent(); }, 0);
        });
        document.addEventListener('taxonomy:analysis-source-ready', function () { refreshRecent(); });
    }
}());
