/* Named analysis requests. Graph and obligation reads require an explicit frozen source. */
window.AnalysisApi = (function () {
    'use strict';
    var client = window.TaxonomyApiClient;

    function snapshot(context) {
        var scope = context || {};
        var workspace = scope.workspaceScopeKey;
        if (workspace === undefined && typeof scope.workspaceId === 'string') workspace = scope.workspaceId || '__shared__';
        var commit = scope.commit || scope.commitId;
        if (typeof scope.repositoryId !== 'string' || !scope.repositoryId.trim()
                || typeof scope.branch !== 'string' || !scope.branch.trim()
                || typeof workspace !== 'string' || !workspace
                || scope.workspaceId !== undefined && (scope.workspaceId !== null && typeof scope.workspaceId !== 'string'
                    || (scope.workspaceId || '__shared__') !== workspace)
                || typeof commit !== 'string' || !/^[0-9a-f]{40}$/.test(commit)) {
            throw new Error(window.TaxonomyI18n?.t('analysis.evidence.selectVersion')
                || 'Select a retained architecture version before evaluating its graph.');
        }
        var snapshot = {repositoryId:scope.repositoryId, workspaceScopeKey:workspace,
            branch:scope.branch, commit:commit};
        if (scope.workspaceId === '__shared__' && workspace === '__shared__') snapshot.workspaceId = scope.workspaceId;
        return Object.freeze(snapshot);
    }

    // Capture the visible source before asynchronous readiness or an upload can change the working copy.
    function administrativeTarget(path, query) {
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.();
        if (!scope?.repositoryId || !scope.branch || typeof scope.workspaceId !== 'string')
            throw new Error('Select a repository and workspace scope for administrative references');
        const params = new URLSearchParams(query || {});
        params.set('repositoryId',scope.repositoryId);
        params.set('workspaceId',scope.workspaceId);
        params.set('workspaceScopeKey',scope.workspaceId || '__shared__');
        params.set('branch',scope.branch);
        return {url:path + '?' + params,policy:{pinnedWorkspaceId:scope.workspaceId,retries:0}};
    }
    async function captureContext() {
        var lifecycle = window.TaxonomyArchitectureLifecycle;
        await lifecycle?.ready();
        // Chrome is the explicitly visible selection. A retained suspended overview
        // cannot supply missing identity or silently replace that selection.
        var visible = snapshot(window.TaxonomyAppChrome?.getContext()?.architecture);
        var active = lifecycle?.selectedContext?.();
        if (active && JSON.stringify(snapshot(active)) !== JSON.stringify(visible)) snapshot(null);
        var workspace = window.TaxonomyArchitectureWorkspace;
        if (workspace?.isActive() && workspace.getSource().kind === 'working'
                && JSON.stringify(snapshot(workspace.getSource())) !== JSON.stringify(visible)) snapshot(null);
        return visible;
    }

    function scoped(path, context, values) {
        var source = snapshot(context), query = new URLSearchParams(values || {});
        var workspace = source.workspaceId ?? (source.workspaceScopeKey === '__shared__' ? '' : source.workspaceScopeKey);
        query.set('repositoryId', source.repositoryId); query.set('branch', source.branch);
        query.set('commitId', source.commit); query.set('workspaceId', workspace);
        return {url:path + '?' + query, policy:{pinnedWorkspaceId:workspace, retries:0}};
    }
    function read(path, context, values) {
        var request = scoped(path, context, values);
        return client.getJson(request.url, request.policy);
    }
    function assess(path, payload, context) {
        var request = scoped(path, context);
        return client.sendJson(request.url, payload, 'POST', request.policy);
    }
    function neighborhood(direction, nodeCode, maxHops, context) {
        return read('/api/graph/node/' + encodeURIComponent(nodeCode) + '/' + direction, context, {maxHops:maxHops});
    }

    function rawJson(path, payload, options) {
        return client.request(path, {method: 'POST', headers: Object.assign({'Content-Type': 'application/json'}, options?.headers),
            body: JSON.stringify(payload)}, options);
    }
    function analyzeNode(params, options) {
        var query = new URLSearchParams();
        Object.keys(params || {}).forEach(function (key) {
            if (params[key] !== undefined && params[key] !== null) query.set(key, params[key]);
        });
        return client.request('/api/analyze-node?' + query, {}, Object.assign({}, options, {observationSurface:'node', observeAdmission: window.AnalysisAdapterApi?.admission, observeResponse: observeChild, operationError: describeChild}));
    }
    function observeChild(response, url, init, options, current) {
        return response.status === 202 ? window.AnalysisAdapterApi.follow(response, url, init, options, current) : response;
    }
    function describeChild(error) {
        return window.AnalysisAdapterApi?.describe(error) || error;
    }
    return Object.freeze({
        // The reserved main operation owns its server deadline; keep explicit caller deadlines.
        main: function (payload, options) {
            return rawJson('/api/analyze', payload, Object.assign({}, options, {
                timeoutMillis: options?.timeoutMillis === undefined ? 0 : options.timeoutMillis
            }));
        },
        administrativeRevisions: function () {
            const request = administrativeTarget('/api/analysis/administrative-catalogues');
            return client.getJson(request.url,request.policy);
        },
        administrativeSources: function (revision) {
            const request = administrativeTarget('/api/analysis/administrative-catalogues/' + encodeURIComponent(revision));
            return client.getJson(request.url,request.policy);
        },
        importAdministrativeFim: function (expected, file) {
            const request = administrativeTarget('/api/integrations/fim/administrative-catalogues',{expectedHead:expected});
            return client.requestJson(request.url,{method:'POST',headers:{'Content-Type':'application/json'},body:file},request.policy);
        },
        preparePreview: function (model, signal) {
            return client.sendJson('/api/analysis/preview/prepare', model, 'POST', {signal:signal, selectedRepository:true, retries:0});
        },
        preview: function (payload, signal) {
            return client.sendJson('/api/analysis/preview', payload, 'POST', {signal:signal, selectedRepository:true, retries:0});
        },
        analyzeNode: analyzeNode,
        justifyLeaf: function (payload, options) { return rawJson('/api/justify-leaf', payload, Object.assign({}, options, {observationSurface:'leaf', observeAdmission: window.AnalysisAdapterApi?.admission, observeResponse: observeChild, operationError: describeChild})); },
        importScores: function (jsonText, options) {
            return client.request('/api/scores/import', {method: 'POST',
                headers: {'Content-Type': 'application/json'}, body: jsonText}, options);
        },
        captureContext:captureContext,
        gapProfiles:function () { return client.getJson('/api/gap/profiles', {contextSensitive: false}); },
        analyzeGap:function (payload, context) { return assess('/api/gap/analyze', payload, context); },
        recommend:function (payload, context) { return assess('/api/recommend', payload, context); },
        detectPatterns:function (payload, context) { return assess('/api/patterns/detect', payload, context); },
        requirementImpact:function (payload, context) { return assess('/api/graph/impact', payload, context); },
        enrichedFailureImpact:function (code, hops, context) { return neighborhood('enriched-failure-impact', code, hops, context); },
        graphUpstream:function (code, hops, context) { return neighborhood('upstream', code, hops, context); },
        graphDownstream:function (code, hops, context) { return neighborhood('downstream', code, hops, context); },
        graphFailureImpact:function (code, hops, context) { return neighborhood('failure-impact', code, hops, context); },
        apqcHierarchy:function (context) { return read('/api/graph/apqc-hierarchy', context); },
        apqcCoverage:function (context) { return read('/api/gap/apqc-coverage', context); }
    });
}());
