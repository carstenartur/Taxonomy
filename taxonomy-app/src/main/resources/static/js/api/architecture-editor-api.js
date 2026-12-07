/* Exact-context feature client. The canonical transport owns CSRF, base paths and errors. */
window.ArchitectureEditorApi = (function () {
    'use strict';
    var base = '/api/architecture/editor';
    function workspaceId(context) {
        return context?.workspaceId !== undefined ? (context.workspaceId ?? '')
            : context?.workspaceScopeKey === '__shared__' ? '' : context?.workspaceScopeKey;
    }
    function query(context, revision, layout, layoutRevision, viewId) {
        var params = new URLSearchParams();
        ['repositoryId', 'workspaceScopeKey', 'branch'].forEach(function (key) {
            if (context && context[key]) params.set(key, context[key]);
        });
        var workspace = workspaceId(context);
        if (workspace !== undefined) params.set('workspaceId', workspace);
        if (revision !== null && revision !== undefined) {
            params.set(/^[a-f0-9]{40}$/i.test(String(revision)) ? 'commit' : 'revision', revision);
        }
        if (viewId) params.set('viewId', viewId);
        if (layout) params.set('layout', layout);
        if (layoutRevision !== null && layoutRevision !== undefined) params.set('layoutRevision', layoutRevision);
        return params.toString();
    }
    function admbwPath(context, projectCode, viewId, rootPackageGuid, preflight, requireCompleteCoverage) {
        var params = new URLSearchParams(query(context, context.commit, null, null, viewId));
        params.set('projectCode', projectCode);
        if (rootPackageGuid != null) {
            params.set('rootPackageGuid', rootPackageGuid);
            if (requireCompleteCoverage) params.set('requireCompleteCoverage', 'true');
            return base + (preflight ? '.admbw.qea/preflight?' : '.admbw.qea?') + params;
        }
        return base + '.admbw.json?' + params;
    }
    function exactPolicy(context) {
        var workspace = workspaceId(context);
        return workspace === undefined ? {} : {pinnedWorkspaceId:workspace};
    }
    function write(path, body, context, policy) {
        var headers = { 'Content-Type': 'application/json' };
        headers['If-Match'] = '"workspace-revision-' + context.revision + '"';
        return window.TaxonomyApiClient.request(base + path + '?' + query(context), {
            method: 'POST', headers: headers, body: JSON.stringify(body)
        }, Object.assign({ retries: 0 }, exactPolicy(context), policy)).then(function (response) { return response.json(); });
    }
    function catalogueWorkbook(action, context, file, selection, signal) {
        var parts = new FormData();
        parts.append('context', new Blob([JSON.stringify(context)], {type: 'application/json'}));
        parts.append('file', file, file.name);
        for (var [key, value] of Object.entries(selection)) parts.append(key, String(value));
        return window.TaxonomyApiClient.requestJson(base + '/catalogue-responsibilities/workbook/' + action + '?' + query(context), {
            method: 'POST', headers: {'If-Match': '"workspace-revision-' + context.revision + '"'}, body: parts
        }, Object.assign({retries: 0, timeoutMillis: 120000, signal: signal}, exactPolicy(context)));
    }
    function prepareAdmbw(action, request, file, signal) {
        var context = request.context, parts = new FormData();
        parts.append('request', new Blob([JSON.stringify(request)], {type:'application/json'}));
        parts.append('basis', file, file.name);
        return window.TaxonomyApiClient.request(base + '/admbw/' + action + '?' + query(context), {
            method:'POST', headers:{'If-Match':'"workspace-revision-' + context.revision + '"'}, body:parts
        }, Object.assign({retries:0, timeoutMillis:120000, signal:signal, preservePreconditionFailure:action === 'accept'},
            exactPolicy(context))).then(response => response.json());
    }
    return {
        load: function (context, revision, signal, layout, layoutRevision, viewId) {
            return window.TaxonomyApiClient.getJson(base + '?' + query(context, revision, layout, layoutRevision, viewId), Object.assign({ signal: signal }, exactPolicy(context)));
        },
        catalogueDirectory: function (context, stand) {
            return window.TaxonomyApiClient.getJson(base + '/catalogue-responsibilities?' + query(context, stand), exactPolicy(context));
        },
        catalogueWorkbookUrl: function (context, stand) {
            return window.TaxonomyI18n.resolveUrl(base + '/catalogue-responsibilities.xlsx?' + query(context, stand ?? context.revision));
        },
        inspectCatalogueWorkbook: function (context, file, signal) {
            return catalogueWorkbook('inspect', context, file, {}, signal);
        },
        previewCatalogueWorkbook: function (context, file, selection, signal) {
            return catalogueWorkbook('preview', context, file, selection, signal);
        },
        analysisResponsibilities: function (context, pin) {
            var params = new URLSearchParams(query(context));
            for (var key of ['expectedCommit', 'expectedSemanticRevision', 'modelSha256', 'catalogueRevision', 'live']) {
                if (pin[key] != null) params.set(key, String(pin[key]));
            }
            return window.TaxonomyApiClient.getJson(base + '/analysis-responsibilities?' + params, exactPolicy(context));
        },
        analysisBrief: function (context, model) {
            var params = new URLSearchParams(query(context));
            if (model?.expectedCommit) params.set('expectedCommit', model.expectedCommit);
            if (model?.expectedSemanticRevision != null) params.set('expectedSemanticRevision', String(model.expectedSemanticRevision));
            return window.TaxonomyApiClient.getJson(base + '/analysis-brief?' + params, exactPolicy(context));
        },
        suggest: function (request, options) { return write('/focus/suggestions', request, request.context, {
            isCurrent: options?.isCurrent, onPending: options?.onPending, signal: options?.signal,
            timeoutMillis: 120000, operationError: function (error) { return window.AnalysisAdapterApi?.describe(error) || error; },
            observationSurface:'editor-focus', observeAdmission: window.AnalysisAdapterApi?.admission, observeResponse: function (response, url, init, options, current) {
                return response.status === 202 ? window.AnalysisAdapterApi.follow(response, url, init, options, current) : response;
            }
        }); },
        previewAdoption: function (request) { return write('/snapshot-adoptions/preview', request, request.context); },
        adoptSnapshot: function (request) {
            return write('/snapshot-adoptions', request, request.context, {preservePreconditionFailure:Boolean(request.checkpointFingerprint)});
        },
        previewChangeSet: function (request) { return write('/change-sets/preview', request, request.context); },
        acceptChangeSet: function (request) { return write('/change-sets/accept', request, request.context, {preservePreconditionFailure:true}); },
        buildingBlockSources: function (context) {
            return window.TaxonomyApiClient.getJson(base + '/building-blocks/sources?' + query(context), exactPolicy(context));
        },
        buildingBlockInstallations: function (context) {
            var selected = context.writeMode === 'READ_ONLY' ? context.commit : context.revision;
            return window.TaxonomyApiClient.getJson(base + '/building-blocks/installations?' + query(context, selected), exactPolicy(context));
        },
        buildingBlockCatalogue: function (context, source) {
            var params = new URLSearchParams(query(context));
            ['sourceRepositoryId', 'sourceBranch', 'sourceCommit'].forEach(function (key) {
                if (source[key]) params.set(key, source[key]);
            });
            return window.TaxonomyApiClient.getJson(base + '/building-blocks/catalogue?' + params, exactPolicy(context));
        },
        previewBuildingBlockPublication: function (request) { return write('/building-blocks/publications/preview', request, request.context); },
        publishBuildingBlock: function (request) { return write('/building-blocks/publications', request, request.context, {preservePreconditionFailure:true}); },
        previewBuildingBlockInstallation: function (request) { return write('/building-blocks/installations/preview', request, request.context); },
        installBuildingBlock: function (request) { return write('/building-blocks/installations', request, request.context, {preservePreconditionFailure:true}); },
        previewBuildingBlockPolicy: function (request) { return write('/building-blocks/policies/preview', request, request.context); },
        setBuildingBlockPolicy: function (request) { return write('/building-blocks/policies', request, request.context, {preservePreconditionFailure:true}); },
        preview: function (command) { return write('/preview', command, command.context); },
        setSharing: function (context, enabled) { return write('/collaboration', {context:context, enabled:enabled}, context); },
        // Only the command receipt needs a 412 from the preceding revision.
        // Previews and suggestions always belong to the current displayed stand.
        execute: function (command) { return write('/commands', command, command.context, {preservePreconditionFailure:true}); },
        checkpoint: function (command) { return write('/checkpoints', command, command.context); },
        resumeCheckpoint: function (context) { return write('/checkpoints/resume', {}, context); },
        recoverVersion: function (context) { return write('/versions/recover', {}, context); },
        rebuild: function (context) { return write('/rebuild', context, context); },
        exportUrl: function (context, format, source, layout, layoutRevision, viewId) {
            if (['svg', 'pdf', 'vsdx'].indexOf(format) < 0) throw new Error('Unknown export format');
            return window.TaxonomyI18n.resolveUrl(base + '.' + format + '?' + query(context, source === 'GIT_CHECKPOINT' ? context.commit : context.revision, layout, layoutRevision, viewId));
        },
        inspectAdmbwBasis: function (context, file, signal) {
            return window.TaxonomyApiClient.request(base + '/admbw/basis?' + query(context), {
                method: 'POST', headers: {'Content-Type':'application/vnd.sparx.qea'}, body: file
            }, Object.assign({retries:0, timeoutMillis:120000, signal:signal}, exactPolicy(context))).then(response => response.json());
        },
        previewAdmbwPreparation: function (request, file, signal) { return prepareAdmbw('preview', request, file, signal); },
        acceptAdmbwPreparation: function (request, file) { return prepareAdmbw('accept', request, file); },
        admbwUrl: function (context, projectCode, viewId) {
            return window.TaxonomyI18n.resolveUrl(admbwPath(context, projectCode, viewId));
        },
        admbwAssessment: function (context, projectCode, viewId) {
            return window.TaxonomyApiClient.getJson(admbwPath(context, projectCode, viewId), exactPolicy(context));
        },
        recoverAdmbw: function (context, id, resume) {
            var url = base + '/admbw/operations/' + encodeURIComponent(id) + (resume ? '/resume?' : '?') + query(context);
            return window.TaxonomyApiClient.request(url, {method:resume ? 'POST' : 'GET'},
                Object.assign({retries:0}, exactPolicy(context))).then(response => response.json());
        },
        preflightAdmbw: function (context, projectCode, viewId, rootPackageGuid, basis, signal, requireCompleteCoverage) {
            return window.TaxonomyApiClient.request(admbwPath(context, projectCode, viewId, rootPackageGuid, true, requireCompleteCoverage), {
                method:'POST', headers:{'Content-Type':'application/vnd.sparx.qea'}, body:basis
            }, Object.assign({retries:0, timeoutMillis:120000, signal}, exactPolicy(context))).then(response => response.json()).then(result => {
                if (result.commit !== context.commit || !result.coverage) throw new Error(window.TaxonomyI18n.t('editor.admbw.qeaUnexpected'));
                return result;
            });
        },
        admbwQea: function (context, projectCode, viewId, rootPackageGuid, basis, signal, requireCompleteCoverage) {
            var mediaType = 'application/vnd.sparx.qea';
            return window.TaxonomyApiClient.requestBlob(admbwPath(context, projectCode, viewId, rootPackageGuid, false, requireCompleteCoverage), {
                method: 'POST', headers: { 'Content-Type': mediaType }, body: basis
            }, Object.assign({ retries: 0, timeoutMillis: 120000, signal: signal }, exactPolicy(context))).then(function (result) {
                var headers = result.response.headers;
                if (headers.get('X-Taxonomy-Commit') !== context.commit || headers.get('Content-Type') !== mediaType) {
                    throw new Error(window.TaxonomyI18n.t('editor.admbw.qeaUnexpected'));
                }
                return result.blob;
            });
        },
        createWorkspace: function (context) {
            return window.TaxonomyApiClient.sendJson(base + '/workspaces?' + query(context), {
                repositoryId: context.repositoryId, branch: context.branch,
                displayName: window.TaxonomyI18n.t('workflow.editor')
            }, exactPolicy(context));
        }
    };
}());
