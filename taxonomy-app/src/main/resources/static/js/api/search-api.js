/* Search reads share authenticated cancellation and exact workspace routing. */
window.TaxonomySearchApi = (function () {
    'use strict';
    var client = window.TaxonomyApiClient;

    // The hybrid list is global. Only expand it from a single verified Git projection,
    // never from the migration fallback or a different commit on the next page.
    async function hybridRelationships(codes, previous, signal) {
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.();
        const visible = window.TaxonomyAppChrome?.getContext?.()?.architecture;
        const model = window.TaxonomyArchitectureLifecycle?.selectedAnalysisModel?.();
        const params = new URLSearchParams(window.location.search);
        const current = client.captureContext({});
        const unavailable = () => new Error('Selected relation snapshot is unavailable');
        if (!codes.length || !scope?.repositoryId || typeof scope.workspaceId !== 'string' || !scope.branch
                || params.has('revision') || model?.expectedSemanticRevision != null) throw unavailable();
        for (const source of [previous, visible]) {
            if (!source) continue;
            const workspace = source.workspaceId ?? (source.workspaceScopeKey === '__shared__' ? '' : source.workspaceScopeKey);
            if (source.repositoryId !== scope.repositoryId || workspace !== scope.workspaceId
                    || source.branch !== scope.branch) throw unavailable();
        }
        const commits = new Set([previous?.commit, visible?.commit, visible?.commitId, model?.expectedCommit,
            ...params.getAll('commit'), ...params.getAll('commitId')].filter(value => value != null));
        const pin = commits.values().next().value;
        if (commits.size > 1 || commits.size && !/^[0-9a-f]{40}$/.test(pin)) throw unavailable();
        const ready = await window.TaxonomyArchitectureWorkspace?.ready?.();
        if (!ready || !current() || signal.aborted) throw unavailable();
        const query = new URLSearchParams({repositoryId:scope.repositoryId, workspaceId:scope.workspaceId, branch:scope.branch});
        for (const code of codes) query.append('code', code);
        if (pin) query.set('commitId', pin);
        const response = await client.request('/api/relations/neighbors?' + query,
            {cache:'no-store'}, {pinnedWorkspaceId:scope.workspaceId, signal, retries:0});
        const header = key => response.headers.get('X-Taxonomy-' + key);
        const commit = header('Commit');
        if (!response.ok || header('Relation-Projection-State') !== 'READY' || header('Relation-Read-Model') !== 'PROJECTION'
                || header('Repository') !== scope.repositoryId || header('Workspace-Id') !== scope.workspaceId
                || header('Branch') !== scope.branch || !/^[0-9a-f]{40}$/.test(commit) || pin && commit !== pin)
            throw unavailable();
        const result = await response.json();
        if (!current() || signal.aborted || result.commitId !== commit || !Array.isArray(result.relations)) throw unavailable();
        const edges = result.relations.filter(edge => codes.includes(edge.sourceCode) || codes.includes(edge.targetCode));
        return {source:{...scope, commit}, edges, truncated:result.truncated === true};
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
