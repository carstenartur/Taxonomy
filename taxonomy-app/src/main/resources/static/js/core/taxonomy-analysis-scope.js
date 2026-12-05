/* Explicit next-run controls; completed evidence retains its own frozen scope. */
(function () {
    'use strict';
    var S = window.TaxonomyState;
    var selection = null; // null = all; [] = explicitly none (invalid to run, valid to save)
    var mode = 'FULL';
    function t(key) { return TaxonomyI18n.t(key); }
    function inputs() {
        var container = document.getElementById('analysisTaxonomyRoots');
        return container ? Array.from(container.querySelectorAll('input[data-taxonomy-root]')) : [];
    }
    function syncMode() {
        var control = document.getElementById('analysisMode');
        if (control) mode = control.value || 'FULL';
        var architecture = document.getElementById('includeArchitectureView');
        if (architecture) architecture.disabled = mode === 'TAXONOMIES_ONLY';
    }
    function render(tree) {
        var container = document.getElementById('analysisTaxonomyRoots');
        if (!container) return;
        container.replaceChildren();
        var german = (document.documentElement.lang || '').startsWith('de');
        (tree || []).forEach(function (root) {
            var label = document.createElement('label');
            label.className = 'form-check form-check-inline me-3';
            var input = document.createElement('input');
            input.type = 'checkbox'; input.className = 'form-check-input';
            input.id = 'analysisRoot-' + root.code;
            input.dataset.taxonomyRoot = root.code;
            input.checked = selection === null || selection.includes(root.code);
            var caption = document.createElement('span');
            caption.className = 'form-check-label';
            caption.textContent = root.code + ' – ' + ((german ? root.nameDe || root.nameEn : root.nameEn || root.nameDe) || root.name || root.code);
            label.append(input, caption); container.append(label);
        });
        syncMode(); renderSelection(); renderEvidence();
    }
    function captureSelection() {
        var choices = inputs();
        if (!choices.length) return; // unloaded controls are not an explicit user selection of none
        var chosen = choices.filter(function (input) { return input.checked; })
            .map(function (input) { return input.dataset.taxonomyRoot; }).sort();
        selection = choices.length && chosen.length === choices.length ? null : chosen;
    }
    function missingRoots() {
        if (selection === null) return [];
        var available = inputs().map(function (input) { return input.dataset.taxonomyRoot; });
        return available.length ? selection.filter(function (code) { return !available.includes(code); }) : [];
    }
    function problem(missing = missingRoots()) {
        if (selection !== null && !selection.length) return t('analysis.scope.select.one');
        return missing.length ? t('analysis.scope.unavailable') + ' ' + missing.join(', ') : '';
    }
    function renderSelection() {
        var summary = document.getElementById('analysisScopeSummary');
        if (!summary) return;
        var warning = problem();
        var rootsLabel = warning ? t('analysis.scope.check') : selection === null ? t('analysis.scope.all')
            : selection.length <= 3 ? selection.join(', ') : TaxonomyI18n.t('analysis.scope.selected.count', selection.length);
        summary.textContent = rootsLabel + ' · ' + t(mode === 'TAXONOMIES_ONLY' ? 'analysis.scope.nodes.only' : 'analysis.scope.full');
        var feedback = document.getElementById('analysisScopeProblem');
        feedback.textContent = warning;
        feedback.hidden = !warning;
        document.getElementById('analysisScopeRootsGroup').setAttribute('aria-invalid', String(Boolean(warning)));
    }
    function revealInvalidSelection() {
        var controls = document.getElementById('analysisScopeControls');
        if (!controls || !problem()) return;
        renderSelection();
        controls.open = true;
        (inputs()[0] || document.getElementById('analysisSelectAll'))?.focus();
    }
    function referenceOptions() {
        const revision = document.getElementById('analysisAdministrativeCatalogue')?.value;
        return {...(document.getElementById('analysisArchitectureFragments')?.checked ? {architectureFragments:true} : {}),
            ...(revision ? {publicAdministrationRevision:revision} : {})};
    }
    function read() {
        syncMode();
        if (!document.getElementById('analysisTaxonomyRoots')) return {taxonomyRoots: [], mode: mode, ...referenceOptions()};
        // Preserve restored codes that the current catalogue cannot represent until the user edits the scope.
        var missing = missingRoots();
        if (!missing.length) captureSelection();
        var warning = problem(missing);
        if (warning) throw new Error(warning);
        return {taxonomyRoots: selection === null ? [] : selection.slice(), mode: mode, ...referenceOptions()};
    }
    function options() {
        syncMode();
        // Preserve an explicit empty selection through draft saves, independently of API defaults.
        return {taxonomySelection: selection === null ? null : selection.slice(), analysisMode: mode, ...referenceOptions()};
    }
    function restoreOptions(saved) {
        saved = saved || {};
        window.TaxonomyAdministrativeCatalogue?.restore(saved.publicAdministrationRevision);
        var fragments = document.getElementById('analysisArchitectureFragments');
        if (fragments) fragments.checked = saved.architectureFragments === true;
        selection = Array.isArray(saved.taxonomySelection) ? saved.taxonomySelection.slice() : null;
        mode = saved.analysisMode === 'TAXONOMIES_ONLY' ? 'TAXONOMIES_ONLY' : 'FULL';
        var control = document.getElementById('analysisMode');
        if (control) control.value = mode;
        render(S.taxonomyData);
    }
    function restrictsGlobalAnalysis(scope) {
        if (!scope) return false; // legacy evidence retains its existing coverage contract
        if (scope.mode === 'TAXONOMIES_ONLY') return true;
        var selected = scope.taxonomyRoots || [];
        if (!selected.length) return false;
        var roots = S.taxonomyData || [];
        return !roots.length || roots.some(function (root) { return !selected.includes(root.code); });
    }
    function roots(scope) {
        var codes = scope?.taxonomyRoots || [];
        if (!codes.length) codes = (S.taxonomyData || []).map(function (root) { return root.code; });
        return Array.from(new Set(codes)).sort();
    }
    function renderStartHint() {
        var hint = document.getElementById('analysisScopeActionHint');
        if (!hint) return;
        var plan = window.TaxonomyAnalysisRecovery?.startPlan?.();
        hint.textContent = plan?.message || t('analysis.scope.incremental');
    }
    function selectionChanged() {
        renderStartHint();
        if (document.dispatchEvent && typeof CustomEvent === 'function')
            document.dispatchEvent(new CustomEvent('taxonomy:analysis-selection-changed'));
    }
    function renderEvidence() {
        var label = document.getElementById('analysisScopeEvidence');
        if (!label) return;
        var scope = S.lastAnalysisScope;
        label.hidden = !scope;
        if (scope) label.textContent = t('analysis.scope.result') + ': '
            + (scope.taxonomyRoots?.length ? scope.taxonomyRoots.join(', ') : t('analysis.scope.all'))
            + ' · ' + t(scope.mode === 'TAXONOMIES_ONLY' ? 'analysis.scope.nodes.only' : 'analysis.scope.full');
        renderStartHint();
    }
    function acceptResult(scope) {
        S.lastAnalysisScope = scope ? {...scope, taxonomyRoots: (scope.taxonomyRoots || []).slice(), mode: scope.mode || 'FULL'} : null;
        renderEvidence();
    }
    document.addEventListener('change', function (event) {
        if (event.target?.dataset?.taxonomyRoot) captureSelection();
        if (event.target?.id === 'analysisMode') syncMode();
        if (event.target?.dataset?.taxonomyRoot || event.target?.id === 'analysisMode') renderSelection();
        selectionChanged();
    });
    document.addEventListener('click', function (event) {
        if (event.target?.id !== 'analysisSelectAll') return;
        selection = null; render(S.taxonomyData);
        window.__TaxonomyAnalysisSessionContext?.queueSave?.();
        selectionChanged();
    });
    document.addEventListener('DOMContentLoaded', function () { render(S.taxonomyData); });
    document.addEventListener('taxonomy-i18n-loaded', function () { render(S.taxonomyData); });
    document.addEventListener('taxonomy:analysis-draft-restored', renderEvidence);
    ['taxonomy:analysis-recovery-updated', 'taxonomy:analysis-source-ready', 'taxonomy:content-language-changed',
        'taxonomy:analysis-invalidated'].forEach(function (name) { document.addEventListener(name, renderStartHint); });
    document.getElementById('businessText')?.addEventListener('input', renderStartHint);
    window.TaxonomyAnalysisScope = {read: read, render: render, options: options,
        restoreOptions: restoreOptions, acceptResult: acceptResult, restrictsGlobalAnalysis: restrictsGlobalAnalysis,
        roots: roots, renderStartHint: renderStartHint, revealInvalidSelection: revealInvalidSelection};
}());
