/* Search reads share authenticated cancellation and exact workspace routing. */
window.TaxonomySearchApi = (function () {
    'use strict';
    var client = window.TaxonomyApiClient;

    const unavailable = () => new Error('Selected relation snapshot is unavailable');
    function one(values) {
        const pins = new Set(values.filter(value => value != null));
        if (pins.size > 1) throw unavailable();
        return pins.values().next().value;
    }

    // Only the chosen source may expand global catalogue hits. A workspace revision can
    // have a Git parent, but the parent alone cannot identify its unpublished content.
    function selectedSource(previous) {
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.();
        const visible = window.TaxonomyAppChrome?.getContext?.()?.architecture;
        const model = window.TaxonomyArchitectureLifecycle?.selectedAnalysisModel?.();
        const params = new URLSearchParams(window.location.search);
        if (!scope?.repositoryId || typeof scope.workspaceId !== 'string' || !scope.branch) throw unavailable();
        for (const source of [previous, visible]) {
            if (!source) continue;
            const workspace = source.workspaceId ?? (source.workspaceScopeKey === '__shared__' ? '' : source.workspaceScopeKey);
            if (source.repositoryId !== scope.repositoryId || workspace !== scope.workspaceId
                    || source.branch !== scope.branch) throw unavailable();
        }
        const requested = params.getAll('revision');
        if (requested.some(value => !/^\d+$/.test(value))) throw unavailable();
        const revision = one([model?.expectedSemanticRevision, ...requested.map(Number)]);
        if (revision != null && (!Number.isSafeInteger(revision) || revision < 0
                || visible?.revision != null && Number(visible.revision) !== revision)
                || previous && previous.revision !== revision) throw unavailable();
        const commit = one([previous?.commit, visible?.commit, visible?.commitId, model?.expectedCommit,
            ...params.getAll('commit'), ...params.getAll('commitId')]);
        if (commit != null && !/^[0-9a-f]{40}$/.test(commit)) throw unavailable();
        return {repositoryId:scope.repositoryId, workspaceId:scope.workspaceId, branch:scope.branch, commit, revision};
    }

    function verifiedProjection(pin, response, data) {
        const header = key => response.headers.get('X-Taxonomy-' + key);
        const commit = header('Commit');
        if (header('Relation-Projection-State') !== 'READY' || header('Relation-Read-Model') !== 'PROJECTION'
                || header('Repository') !== pin.repositoryId || header('Workspace-Id') !== pin.workspaceId
                || header('Branch') !== pin.branch || !/^[0-9a-f]{40}$/.test(commit)
                || data.commitId !== commit || pin.commit && commit !== pin.commit) throw unavailable();
        return {...pin, commit};
    }

    function verifiedWorkspace(pin, previous, data) {
        const {repositoryId, workspaceId, branch, semanticRevision, commitId, modelSha256, catalogueRevision} = data;
        if (repositoryId !== pin.repositoryId || workspaceId !== pin.workspaceId || branch !== pin.branch
                || semanticRevision !== pin.revision || pin.commit && pin.commit !== commitId
                || commitId != null && !/^[0-9a-f]{40}$/.test(commitId) || !/^[0-9a-f]{64}$/.test(modelSha256)
                || typeof catalogueRevision !== 'string' || !catalogueRevision.trim()
                || previous && (previous.modelSha256 !== modelSha256 || previous.catalogueRevision !== catalogueRevision
                    || previous.commit !== commitId)) throw unavailable();
        return {...pin, commit:commitId, modelSha256, catalogueRevision};
    }

    async function hybridRelationships(codes, previous, signal) {
        if (!codes.length) throw unavailable();
        const current = client.captureContext({});
        const pin = selectedSource(previous);
        const valid = () => current() && !signal.aborted && JSON.stringify(pin) === JSON.stringify(selectedSource(previous));
        const ready = await window.TaxonomyArchitectureWorkspace?.ready?.();
        if (!ready || !valid()) throw unavailable();
        const query = new URLSearchParams({repositoryId:pin.repositoryId, workspaceId:pin.workspaceId, branch:pin.branch});
        for (const code of codes) query.append('code', code);
        if (pin.commit) query.set('commitId', pin.commit);
        if (pin.revision != null) query.set('revision', pin.revision);
        const endpoint = pin.revision == null ? '/api/relations/neighbors' : '/api/relations/workspace-neighbors';
        const response = await client.request(endpoint + '?' + query, {cache:'no-store'},
            {pinnedWorkspaceId:pin.workspaceId, signal, retries:0});
        if (!response.ok || !valid()) throw unavailable();
        const result = await response.json();
        if (!valid() || !Array.isArray(result.relations)) throw unavailable();
        const source = pin.revision == null ? verifiedProjection(pin, response, result) : verifiedWorkspace(pin, previous, result);
        const edges = result.relations.filter(edge => codes.includes(edge.sourceCode) || codes.includes(edge.targetCode));
        return {source, edges, truncated:result.truncated === true};
    }

    return {
        hybridRelationships,
        status: function () { return client.request('/api/embedding/status', {}, {contextSensitive:false, workspaceScoped:false}); },
        graphReadiness: function () { return client.request('/api/search/graph/readiness', {}, {selectedRepository:true}); },
        search: function (query, mode, limit, options) {
            var path = ['semantic', 'hybrid', 'graph'].includes(mode) ? '/' + mode : '';
            if (mode === 'graph') options = Object.assign({}, options, {selectedRepository:true});
            return client.request('/api/search' + path + '?q=' + encodeURIComponent(query) + '&maxResults=' + encodeURIComponent(limit), {}, options);
        },
        similar: function (code, topK, options) {
            return client.request('/api/search/similar/' + encodeURIComponent(code) + '?topK=' + encodeURIComponent(topK), {}, options);
        }
    };
}());
