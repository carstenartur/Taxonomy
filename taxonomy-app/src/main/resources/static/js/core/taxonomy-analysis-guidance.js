/* Navigation and next steps over retained evidence; never starts synthesis or adopts changes. */
(function () {
    'use strict';
    var root = document.getElementById('analysisNextSteps');
    if (!root) return;
    var S = window.TaxonomyState;
    var parameters = new URLSearchParams(window.location.search);
    var busy = false;
    function el(id) { return document.getElementById(id); }
    function t(key, ...args) { return window.TaxonomyI18n.t('analysis.guide.' + key, ...args); }
    function url(path) { return window.TaxonomyI18n.resolveUrl?.(path) || path; }
    function scoped(path) {
        var query = new URLSearchParams();
        ['repositoryId', 'workspaceScopeKey', 'branch'].forEach(function (key) {
            if (parameters.has(key)) query.set(key, parameters.get(key));
        });
        var session = window.TaxonomyAnalysisSession?.state?.();
        if (session?.ready && Object.prototype.hasOwnProperty.call(session, 'workspaceId')) {
            query.set('workspaceScopeKey', session.workspaceId || '__shared__');
        }
        return url(path) + (query.size ? '?' + query : '');
    }
    function requirementUrl() {
        var project = parameters.get('projectId'), requirement = parameters.get('requirementId');
        if (!/^\d+$/.test(project || '') || !/^\d+$/.test(requirement || '')) return null;
        var target = scoped('/projects/' + project + '/requirements/' + requirement);
        if (parameters.has('snapshot')) target += (target.includes('?') ? '&' : '?')
            + 'snapshot=' + encodeURIComponent(parameters.get('snapshot'));
        return target + '#reformulationOffers';
    }
    function condition() {
        var text = el('businessText')?.value || '';
        var recovery = S.analysisRecovery;
        var session = window.TaxonomyAnalysisSession?.state?.();
        var context = window.__TaxonomyAnalysisSessionContext;
        var meaningful = context?.meaningful && context?.currentPayload
            ? context.meaningful(context.currentPayload())
            : Boolean(text.trim() || S.currentScores || S.currentArchView || S.currentRelationSearchReport);
        var running = ['IN_PROGRESS', 'RUNNING', 'QUEUED'].includes(S.lastAnalysisStatus)
            || Boolean(window.__TaxonomyAnalysisSessionContext?.analysisRunning?.());
        var startPlan = window.TaxonomyAnalysisRecovery?.startPlan?.();
        return {running: running, text: text, ready: Boolean(session?.ready),
            startPlan:startPlan,
            shared: session?.workspaceId === null,
            unpersisted: session?.workspaceId === null && meaningful,
            stale: S.lastAnalyzedText != null && text !== S.lastAnalyzedText,
            partial: ['PARTIAL', 'ERROR', 'FAILED', 'CANCELLED'].includes(S.lastAnalysisStatus)
                || Boolean(S.analysisCoverage?.failedOrBlockedNodes)
                || recovery?.state === 'COMPLETED_WITH_GAPS' || (recovery?.openQuestions?.length || 0) > 0,
            recovery: Boolean(recovery && window.TaxonomyAnalysisRecovery?.open)};
    }
    function setText(node, value) { if (node.textContent !== value) node.textContent = value; }
    function outcome(c) {
        if (S.lastAnalysisStatus === 'CANCELLED' && S.analysisRecovery?.state === 'RUNNING') return 'cancelPending';
        if (S.lastAnalysisStatus === 'CANCELLED' || S.analysisRecovery?.state === 'CANCELLED') return 'cancelled';
        if (['FAILED', 'ERROR'].includes(S.lastAnalysisStatus)) return 'failed';
        if (c.partial) {
            var needsAnswer = S.analysisRecovery?.openQuestions?.some(q =>
                !q.skipped && /^(ROOT|RELATION)_UNRESOLVED:/.test(q.error || ''));
            return needsAnswer ? 'partial' : 'unfinished';
        }
        if (S.lastAnalysisStatus === 'SUCCESS') {
            if (S.lastAnalysisScope?.mode === 'TAXONOMIES_ONLY') return 'taxonomyComplete';
            return S.currentArchView?.includedElements?.length ? 'complete' : 'completeWithoutArchitecture';
        }
        return S.lastAnalysisStatus ? 'unverified' : 'empty';
    }
    function timeoutGuidance() {
        var pending = (S.analysisRecovery?.openQuestions || []).filter(q => !q.skipped);
        if (!pending.length) return '';
        var timeout = /\btimed out after (\d+)s\b/i;
        var seconds = timeout.exec(pending[0].error || '')?.[1];
        if (!seconds || !pending.every(q => timeout.exec(q.error || '')?.[1] === seconds)) return '';
        return t('modelTimeout', seconds);
    }
    function retainedArchitecture() {
        var view = S.currentArchView;
        if (!Array.isArray(view?.includedElements) || !Array.isArray(view?.includedRelationships)) return t('noView');
        return t('inventory', view.includedElements.length, view.includedRelationships.length);
    }
    function render() {
        var c = condition();
        var key = c.running ? 'running' : c.unpersisted ? 'workspace' : c.stale ? 'stale' : !c.text.trim() ? 'empty'
            : !c.ready ? 'unavailable' : outcome(c);
        var next = c.startPlan;
        var changedPlan = next && ['EXTEND','RELATIONS','CONFLICT','REVIEW','UNBOUND'].includes(next.kind)
            || next?.kind === 'NEW' && S.lastAnalyzedText != null && !c.stale;
        var report = el('relationSearchReportPanel');
        var opensReport = !c.recovery && report && !report.hidden;
        var timedOut = key === 'unfinished' && timeoutGuidance();
        var guidance = timedOut || t(key === 'unfinished' && opensReport ? 'report' : key);
        if (!c.running && !c.unpersisted && !c.stale && c.ready && c.text.trim()) {
            if (S.lastAnalysisStatus || c.partial) guidance += ' ' + retainedArchitecture();
            if (changedPlan && next.message) guidance += ' ' + next.message;
        }
        setText(el('analysisNextStepText'), guidance);
        var saved = requirementUrl();
        setText(el('analysisReformulationHint'), t(saved ? 'saved' : 'unsaved'));
        ['analysisReformulationAction'].forEach(function (id) {
            var control = el(id); if (!control) return;
            control.href = saved || '#analysisNextSteps';
            control.setAttribute('aria-disabled', String(busy || c.running || c.stale || c.unpersisted || !c.ready || !c.text.trim()));
            control.title = t(c.running ? 'running' : c.unpersisted ? 'workspace' : c.stale ? 'stale' : !c.ready ? 'unavailable' : saved ? 'saved' : 'unsaved');
        });
        var lens = el('analysisLensAction');
        if (lens) {
            lens.href = '#architecture';
            lens.setAttribute('aria-disabled', String(busy || c.running || c.unpersisted || !c.ready));
            lens.title = t(c.unpersisted ? 'workspace' : 'lens.hint');
        }
        el('analysisClarifyAction').hidden = !c.partial || c.running || c.stale;
        el('analysisClarifyAction').disabled = busy || !c.ready;
        el('analysisClarifyAction').classList.toggle('btn-primary', Boolean(timedOut));
        el('analysisClarifyAction').classList.toggle('btn-outline-primary', !timedOut);
        el('analysisReanalyzeAction').classList.toggle('btn-primary', !timedOut);
        el('analysisReanalyzeAction').classList.toggle('btn-outline-primary', Boolean(timedOut));
        setText(el('analysisClarifyAction'), t(opensReport ? 'openReport' : key === 'partial' ? 'clarify' : 'status'));
        el('analysisReanalyzeAction').hidden = (!c.stale && !changedPlan) || c.running;
        el('analysisReanalyzeAction').disabled = busy || !c.ready || !c.text.trim();
        setText(el('analysisReanalyzeAction'), t(next && ['EXTEND','RELATIONS'].includes(next.kind) ? 'extend'
            : next && ['CONFLICT','REVIEW'].includes(next.kind) ? 'status' : 'analyze'));
    }
    async function navigate(event, target) {
        // Modified link clicks retain normal browser behavior; they do not discard this page.
        if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
        event.preventDefault();
        if (busy) return;
        busy = true; render();
        el('analysisGuideError').hidden = true;
        try {
            var c = condition();
            if (c.unpersisted || (!c.shared && await window.TaxonomyAnalysisSession.saveNow() !== true)) {
                throw new Error(t(c.unpersisted ? 'workspace' : 'save.failed'));
            }
            window.location.assign(target);
        } catch (failure) {
            el('analysisGuideError').textContent = failure.message || t('save.failed');
            el('analysisGuideError').hidden = false;
        } finally { busy = false; render(); }
    }
    ['analysisReformulationAction'].forEach(function (id) {
        el(id)?.addEventListener('click', function (event) {
            render();
            if (this.getAttribute('aria-disabled') === 'true') { event.preventDefault(); return; }
            var target = requirementUrl();
            if (target) { navigate(event, target); return; }
            event.preventDefault();
            window.TaxonomyAnalysisSession.addAsRequirement({preserveDraft: true});
        });
    });
    el('analysisLensAction')?.addEventListener('click', async function (event) {
        render();
        event.preventDefault();
        if (this.getAttribute('aria-disabled') === 'true' || busy) return;
        busy = true; render(); el('analysisGuideError').hidden = true;
        try {
            var workspace = window.TaxonomyArchitectureWorkspace;
            if (!workspace || !workspace.openLens) throw new Error(t('unavailable'));
            if (await workspace.open('analysis') !== false) await workspace.openLens();
        } catch (failure) {
            el('analysisGuideError').textContent = failure.message || t('unavailable');
            el('analysisGuideError').hidden = false;
        } finally { busy = false; render(); }
    });
    el('analysisClarifyAction').addEventListener('click', function () {
        var c = condition(); if (busy || !c.ready || c.running || c.stale) return;
        if (c.recovery) { window.TaxonomyAnalysisRecovery.open(); return; }
        var report = el('relationSearchReportPanel');
        var target = report && !report.hidden ? report : el('statusArea');
        var key = outcome(c);
        var guidance = t(key === 'unfinished' && target && target === report ? 'report' : key);
        setText(el('analysisNextStepText'), guidance + ' ' + retainedArchitecture());
        target?.scrollIntoView({block: 'nearest'});
        if (target) { target.tabIndex = -1; target.focus({preventScroll: true}); }
    });
    el('analysisReanalyzeAction').addEventListener('click', function () {
        var c = condition(); if (busy || !c.ready || c.running || !c.text.trim()) return;
        el('analyzeBtn')?.click();
    });
    el('architectureNextStepsAction')?.addEventListener('click', async function (event) {
        if (typeof window.navigateToPage !== 'function') return;
        event.preventDefault();
        if (await window.navigateToPage('analyze') === false) return;
        root.scrollIntoView({block: 'nearest'});
        el('analysisNextStepsHeading').tabIndex = -1; el('analysisNextStepsHeading').focus({preventScroll: true});
    });
    ['taxonomy:view-rendered', 'taxonomy:analysis-progress', 'taxonomy:analysis-running-changed',
        'taxonomy:analysis-invalidated', 'taxonomy:analysis-cancelled', 'taxonomy:analysis-draft-restored',
        'taxonomy:analysis-source-ready', 'taxonomy:page-activated', 'taxonomy:analysis-recovery-updated',
        'taxonomy:content-language-changed', 'taxonomy:analysis-selection-changed'].forEach(function (name) {
        document.addEventListener(name, render);
    });
    el('businessText')?.addEventListener('input', render);
    document.addEventListener('change', render);
    var status = el('statusArea');
    if (status) new MutationObserver(render).observe(status, {childList:true, subtree:true});
    function watchSessionReady() {
        if (window.TaxonomyAnalysisSessionReady) window.TaxonomyAnalysisSessionReady.then(render);
        else document.querySelector('script[data-taxonomy-analysis-session]')?.addEventListener('load', watchSessionReady, {once:true});
    }
    function ready() { render(); watchSessionReady(); }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', ready, {once:true});
    else ready();
    window.TaxonomyI18n.ready?.().then(render);
}());
