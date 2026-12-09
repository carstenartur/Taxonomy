/* One display preference; ownership data always belongs to the source being viewed. */
window.TaxonomyResponsibilityDisplay = (function () {
    'use strict';
    const preference = 'taxonomy.showResponsibilities';
    const palette = ['#0072B2', '#D55E00', '#00875A', '#8E579A', '#896A00', '#007E87', '#94534B', '#5264A2'];
    let enabled = false;
    try { enabled = window.sessionStorage.getItem(preference) === 'true'; } catch (_) { /* optional preference */ }
    let analysis = null;
    let controlSequence = 0;
    const t = (...args) => window.TaxonomyI18n.t(...args);

    function unit(id, name, sourceId) {
        // Same UTF-16 hash and palette as the report renderer.
        let hash = 0;
        for (let i = 0; i < id.length; i++) hash = (Math.imul(31, hash) + id.charCodeAt(i)) | 0;
        return {unitId:id, name, sourceId, color:palette[(hash % palette.length + palette.length) % palette.length]};
    }

    function fromEditor(view) {
        const names = new Map((view.model.organizations || []).map(org => [org.id, org.title]));
        const result = new Map();
        for (const [code, row] of Object.entries(view.hierarchy || {})) {
            const name = row.capturedName || names.get(row.organizationId) || row.legacyOrganization;
            if (name && row.sourceElementId) {
                result.set(code, unit(row.organizationId || 'legacy:' + name, name, row.sourceElementId));
            }
        }
        return result;
    }

    function selection() {
        const state = window.TaxonomyState, session = window.TaxonomyAnalysisSession?.state();
        if (!state || !session?.ready) return null;
        const workspace = session.workspaceId || '__shared__', b = state.currentModelBinding;
        const chrome = window.TaxonomyAppChrome?.getContext()?.architecture || {};
        const navigation = window.TaxonomyContextBar;
        const generation = navigation?.getSelectionGeneration?.() || 0;
        if (b) {
            if (b.workspaceScopeKey !== workspace || !b.repositoryId || !b.branch || !b.modelSha256) return null;
            if ((chrome.repositoryId && chrome.repositoryId !== b.repositoryId)
                    || (chrome.branch && chrome.branch !== b.branch)
                    || (chrome.workspaceScopeKey && chrome.workspaceScopeKey !== workspace)) return null;
            const pin = {expectedCommit:b.commit, expectedSemanticRevision:b.semanticRevision, modelSha256:b.modelSha256,
                catalogueRevision:b.executionCatalogueRevision || b.catalogueRevision};
            return {key:JSON.stringify([b.repositoryId, workspace, b.branch, generation, pin, b.scope?.taxonomyRoots]), scope:b, pin};
        }
        // Imported and historical results without evidence cannot use the current workspace's units.
        if (state.lastAnalyzedText != null || state.lastAnalysisStatus || state.analysisOperationId
                || Object.keys(state.currentScores || {}).length) return null;
        return {key:JSON.stringify(['live', workspace, generation, chrome.repositoryId, chrome.branch, chrome.revision, chrome.commit]),
            workspace, pin:{live:true}};
    }

    function updateControls() {
        for (const control of document.querySelectorAll('[data-responsibility-control]')) {
            control.querySelector('input').checked = enabled;
            const status = control.querySelector('small');
            if (status) status.textContent = enabled && analysis?.message ? t(analysis.message) : '';
        }
    }

    function announce() {
        updateControls();
        document.dispatchEvent(new CustomEvent('taxonomy:responsibility-display-changed'));
    }

    document.addEventListener?.('taxonomy:repository-context-changed', function (event) {
        if (event.detail?.selectionChanged) invalidate();
    });

    function setEnabled(value) {
        if (enabled === Boolean(value)) return;
        enabled = Boolean(value);
        analysis = null;
        try { window.sessionStorage.setItem(preference, String(enabled)); } catch (_) { /* optional preference */ }
        announce();
    }

    function control(forEditor) {
        const group = document.createElement('span');
        group.dataset.responsibilityControl = forEditor === true ? 'editor' : 'analysis';
        const label = document.createElement('label'), box = document.createElement('input');
        label.className = 'responsibility-display-control';
        box.type = 'checkbox'; box.checked = enabled;
        box.className = 'responsibility-display-toggle';
        box.addEventListener('change', () => setEnabled(box.checked));
        const title = document.createElement('span'); title.textContent = t('responsibility.show');
        label.append(box, title);
        group.append(label);
        if (!forEditor) {
            const status = document.createElement('small');
            status.id = 'responsibility-display-status-' + (++controlSequence);
            status.setAttribute('role', 'status');
            box.setAttribute('aria-describedby', status.id);
            if (enabled && analysis?.message) status.textContent = t(analysis.message);
            group.append(status);
        }
        return group;
    }

    function bindAnalysis(showAffected = false) {
        if (!enabled && !showAffected) return;
        const selected = selection();
        if (analysis && analysis.key === (selected?.key || '')) return analysis.request;
        const current = {key:selected?.key || '', entries:new Map(), message:selected ? 'responsibility.loading' : 'responsibility.unbound'};
        analysis = current;
        updateControls();
        if (!selected) return;
        const captured = selected.scope?.responsibilities;
        if (captured && Object.keys(captured).length) {
            loadEntries(current, captured);
            announce();
            return;
        }
        current.request = (async () => {
            try {
                const scope = selected.scope || await window.TaxonomyArchitectureWorkspace.analysisScope();
                if (analysis !== current) return;
                if (!selected.scope && scope.workspaceScopeKey !== selected.workspace) {
                    throw new Error('Workspace changed');
                }
                const values = await window.ArchitectureEditorApi.analysisResponsibilities(scope, selected.pin);
                if (analysis !== current) return;
                loadEntries(current, values);
            } catch (_) {
                if (analysis !== current) return;
                current.message = 'responsibility.unavailable';
            }
            if (selection()?.key !== current.key) {
                bindAnalysis(showAffected);
            }
            announce();
        })();
        return current.request;
    }

    function loadEntries(current, values) {
        for (const [code, value] of Object.entries(values)) {
            if (value?.unitId && value.name && value.sourceId) {
                current.entries.set(code, unit(value.unitId, value.name, value.sourceId));
            }
        }
        current.message = current.entries.size ? null : 'responsibility.none';
    }

    function matched(taxonomies, scores) {
        const binding = window.TaxonomyState?.currentModelBinding;
        if (!binding || !scores || !analysis?.entries.size || analysis.key !== selection()?.key) return new Map();
        const roots = binding.scope?.taxonomyRoots || [];
        const nodes = taxonomies.filter(root => !roots.length || roots.includes(root.code));
        const units = new Map();
        while (nodes.length) {
            const node = nodes.pop();
            for (const child of node.children || []) nodes.push(child);
            const assignment = analysis.entries.get(node.code);
            const assessment = window.TaxonomyState.analysisCoverage?.nodes?.[node.code];
            if (!assignment || !(scores[node.code] > 0) || (assessment && assessment.state !== 'RELEVANT')
                    || window.TaxonomyUtils.isTaxonomyContainer(node)) continue;
            const {unitId, name, color} = assignment;
            if (!units.has(unitId)) units.set(unitId, {name, color, count: 0});
            units.get(unitId).count++;
        }
        return units;
    }

    function invalidate() {
        analysis = null;
        announce();
    }

    return {enabled:() => enabled, setEnabled, control, bindAnalysis, fromEditor, invalidate, matched,
        unit:assignment => assignment?.unitId && assignment.name && assignment.sourceId
            ? unit(assignment.unitId, assignment.name, assignment.sourceId) : null,
        entry:code => enabled && analysis?.entries.get(code) || null};
}());
