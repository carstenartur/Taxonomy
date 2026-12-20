/* Server boundary for the architecture workbench. */
window.ArchitectureWorkbenchApi = (function () {
    'use strict';

    function workspaceId(source) {
        return source.workspaceId ?? (source.workspaceScopeKey === '__shared__' ? '' : source.workspaceScopeKey);
    }

    function sourceOptions(signal, source) {
        const options = {signal: signal};
        if (source && (source.workspaceScopeKey !== undefined || source.workspaceId !== undefined)) {
            options.pinnedWorkspaceId = String(workspaceId(source) ?? '');
        }
        return options;
    }

    function positiveInteger(value, field) {
        const parsed = Number(value);
        if (!Number.isSafeInteger(parsed) || parsed <= 0) {
            throw new TypeError(field + ' must be a positive integer');
        }
        return parsed;
    }

    function snapshot(value) {
        const normalized = String(value || '').trim();
        if (!normalized || !/^[A-Za-z0-9._-]{1,128}$/.test(normalized)) {
            throw new TypeError('snapshotId is invalid');
        }
        return encodeURIComponent(normalized);
    }

    function scoped(path, source) {
        if (source) {
            const target = new URL(path, window.location.href);
            ['repositoryId','workspaceScopeKey','workspaceId','branch'].forEach(function(key){if(source[key]!==undefined && source[key]!==null)target.searchParams.set(key,source[key]);});
            if (source.workspaceScopeKey || source.workspaceId !== undefined) {
                target.searchParams.set('workspaceId', workspaceId(source) ?? '');
            }
            return target.pathname+target.search;
        }
        return window.TaxonomyArchitectureWorkflow?.scopeUrl(path) || path;
    }

    function base(projectId, snapshotId, suffix, source, withLanguage) {
        const path = '/api/projects/' + positiveInteger(projectId, 'projectId')
            + '/architecture-workbench/' + snapshot(snapshotId) + (suffix || '');
        const url = window.TaxonomyI18n?.resolveUrl?.(path) || path;
        return scoped(withLanguage ? withDocumentLanguage(url) : url, source);
    }

    function withDocumentLanguage(url) {
        const language = window.TaxonomyContentLanguage?.documentLanguage(null);
        return language ? url + '?language=' + encodeURIComponent(language) : url;
    }

    function reportProfile(url, profile) {
        if (profile !== 'FULL') return url;
        const target = new URL(url, window.location.href);
        target.searchParams.set('profile', profile);
        return target.pathname + target.search;
    }

    function wordUrl(projectId, snapshotId, report, source) {
        const path = '/api/projects/' + positiveInteger(projectId, 'projectId')
            + '/snapshots/' + snapshot(snapshotId) + '/' + report + '/docx';
        const url = window.TaxonomyI18n?.resolveUrl?.(path) || path;
        return scoped(withDocumentLanguage(url), source);
    }

    return {
        architectureWordUrl: function (projectId, snapshotId, source, profile) {
            return reportProfile(wordUrl(projectId, snapshotId, 'architecture-report', source), profile);
        },
        decisionWordUrl: function (projectId, snapshotId, source) {
            return wordUrl(projectId, snapshotId, 'decision-report', source);
        },
        load: function (projectId, snapshotId, source, signal) {
            return window.TaxonomyApiClient.getJson(base(projectId, snapshotId, null, source), sourceOptions(signal, source));
        },
        compareCapabilities: function (variants) {
            const path = '/api/architecture/capability-comparison';
            const url = window.TaxonomyI18n?.resolveUrl?.(path) || path;
            return window.TaxonomyApiClient.sendJson(url, variants, 'POST', {retries: 0});
        },
        recordExternalVerification: function (projectId, snapshotId, source, signal, evidence) {
            const options = Object.assign(sourceOptions(signal, source), {retries: 0});
            return window.TaxonomyApiClient.sendJson(base(projectId, snapshotId, '/external-verifications', source), evidence, 'POST', options);
        },
        download: function (url, source, signal) {
            const options = sourceOptions(signal, source);
            // Large attachments may take longer than an interactive JSON read.
            options.timeoutMillis = 0;
            return window.TaxonomyApiClient.requestBlob(url, {method:'GET'}, options);
        },
        svgUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '.svg', source, true);
        },
        pdfUrl: function (projectId, snapshotId, source, profile) {
            return reportProfile(base(projectId, snapshotId, '.pdf', source, true), profile);
        },
        functionalDesignUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '/functional-design.taxdsl', source);
        },
        csvUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '.csv', source, true);
        },
        excelUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '.xlsx', source, true);
        },
        sourceCoverageUrl: function (projectId, snapshotId, source, checkpoint) {
            const path = base(projectId, snapshotId, '.source-coverage.json', source);
            if (!checkpoint) return path;
            const url = new URL(path, window.location.href);
            url.searchParams.set('checkpoint', checkpoint);
            return url.pathname + url.search;
        },
        archiMateUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '.archimate.xml', source, true);
        },
        visioBundleUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '.visio.zip', source, true);
        },
        archiMateBundleUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '.archimate.zip', source, true);
        },
        visioUrl: function (projectId, snapshotId, source) {
            return base(projectId, snapshotId, '.vsdx', source, true);
        }
    };
}());
