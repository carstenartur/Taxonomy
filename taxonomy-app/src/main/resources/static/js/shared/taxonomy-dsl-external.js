/* Explicit read/preview/accept flow for a single GitHub architecture document. */
(function () {
    'use strict';
    var pending = null, preview = null, generation = 0, nodes;
    function t(key) { return window.TaxonomyI18n.t.apply(null, arguments); }
    function node(id) { return document.getElementById(id); }
    function editor() { return window.TaxonomyDslEditor; }
    function clearProvenance() {
        var source = node('dslExternalProvenance');
        if (source) source.hidden = true;
        node('dslExternalProvenanceDetails')?.replaceChildren();
    }
    function invalidate() {
        generation++;
        if (pending) pending.abort();
        pending = null;
        preview = null;
        nodes.preview.hidden = true;
        nodes.text.value = '';
        nodes.details.replaceChildren();
        nodes.replace.checked = false;
        nodes.accept.disabled = true;
        nodes.previewButton.disabled = false;
        nodes.status.textContent = '';
        nodes.error.hidden = true;
        nodes.error.textContent = '';
    }
    function error(key) {
        nodes.status.textContent = '';
        nodes.error.textContent = t(key);
        nodes.error.hidden = false;
    }
    function repositoryUrl(value) {
        try {
            var url = new URL(value);
            if (url.protocol !== 'https:' || url.hostname !== 'github.com' || url.port
                || url.username || url.password || url.search || url.hash
                || !/^\/[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+\/?$/.test(url.pathname)) return null;
            return url.href.replace(/\/$/, '');
        } catch (ignored) { return null; }
    }
    function sourceKey(value) { return repositoryUrl(value)?.replace(/\.git$/i, '').toLowerCase(); }
    function selection(target) {
        var remoteUrl = repositoryUrl(nodes.url.value.trim());
        if (!remoteUrl) { error('dsl.external.invalidUrl'); return null; }
        var ref = nodes.ref.value.trim(), path = nodes.path.value.trim();
        if (!ref || /[\s\x00-\x1f\x7f]/.test(ref)) { error('dsl.external.invalidRef'); return null; }
        if (!path.endsWith('.taxdsl') || /[\\\x00-\x1f\x7f]/.test(path)
            || path.split('/').some(function (part) { return !part || part === '.' || part === '..'; })) {
            error('dsl.external.invalidPath'); return null;
        }
        return {repositoryId: target.repositoryId, remoteUrl: remoteUrl, ref: ref, path: path};
    }
    function validResponse(value, request) {
        return value && typeof value.dsl === 'string' && value.dsl.trim()
            && typeof value.resolvedCommit === 'string' && /^[a-f0-9]{40}$/i.test(value.resolvedCommit)
            && typeof value.sha256 === 'string' && /^[a-f0-9]{64}$/i.test(value.sha256)
            && typeof value.credentialConfigured === 'boolean'
            && typeof value.remoteUrl === 'string' && sourceKey(value.remoteUrl) === sourceKey(request.remoteUrl)
            && value.ref === request.ref && value.path === request.path;
    }
    function details(target, value) {
        target.replaceChildren();
        [['dsl.external.repository', value.remoteUrl], ['dsl.external.ref', value.ref],
            ['dsl.external.path', value.path], ['dsl.external.commit', value.resolvedCommit],
            ['dsl.external.hash', value.sha256], ['dsl.external.credentials',
                t(value.credentialConfigured ? 'dsl.external.credentials.configured' : 'dsl.external.credentials.anonymous')]]
            .forEach(function (pair) {
                var term = document.createElement('dt'), description = document.createElement('dd');
                term.textContent = t(pair[0]); description.textContent = pair[1];
                target.append(term, description);
            });
    }
    function targetLabel(target) {
        nodes.target.textContent = target ? t('dsl.external.target', target.repositoryId, target.branch || '') : '';
    }
    async function loadPreview(event) {
        event.preventDefault();
        if (!nodes.form.reportValidity()) return;
        invalidate();
        var target = editor()?.externalTarget();
        targetLabel(target);
        if (!target) { error('dsl.external.noTarget'); return; }
        var request = selection(target);
        if (!request) return;
        var version = generation, controller = new AbortController(); pending = controller;
        nodes.previewButton.disabled = true;
        nodes.status.textContent = t('dsl.external.loading');
        function current() { return version === generation && nodes.dialog.open && !controller.signal.aborted; }
        try {
            var response = await window.TaxonomyDslApi.previewExternal(request, {signal: controller.signal, timeoutMillis: 60000});
            if (!current()) return;
            if (!response.ok || !(response.headers.get('Content-Type') || '').toLowerCase().startsWith('application/json')) {
                throw new Error('Invalid external preview response');
            }
            var value = await response.json();
            if (!current()) return;
            if (!editor().externalTargetCurrent(target)) { error('dsl.external.stale'); return; }
            if (!validResponse(value, request)) { error('dsl.external.invalidResponse'); return; }
            preview = {target: target, value: value};
            details(nodes.details, value);
            nodes.text.value = value.dsl;
            nodes.replaceLabel.hidden = !target.document.toString().length;
            nodes.replace.checked = false;
            nodes.accept.disabled = !nodes.replaceLabel.hidden;
            nodes.preview.hidden = false;
            nodes.status.textContent = t('dsl.external.ready');
        } catch (failure) {
            if (!current()) return;
            if (!editor().externalTargetCurrent(target)) { error('dsl.external.stale'); return; }
            // Remote exceptions can contain transport details. Show only local,
            // translated guidance, never raw messages, URLs or response bodies.
            var known = {CREDENTIAL_BINDING_REQUIRED: 'dsl.external.credentialBinding',
                CREDENTIAL_SCOPE_MISMATCH: 'dsl.external.credentialBinding',
                REPOSITORY_NOT_FOUND: 'dsl.external.accessFailed',
                UNSUPPORTED_DOCUMENT: 'dsl.external.unsupported',
                REMOTE_RATE_LIMITED: 'dsl.external.rateLimited', REMOTE_TIMEOUT: 'dsl.external.timeout'};
            var code = failure.responseBody?.error;
            var key = (Object.prototype.hasOwnProperty.call(known, code) ? known[code] : null)
                || (failure.code === 'TIMEOUT' ? 'dsl.external.timeout'
                : failure.status === 401 || failure.status === 403 ? 'dsl.external.accessFailed'
                : failure.status === 404 ? 'dsl.external.notFound'
                : failure.status === 409 ? 'dsl.external.ambiguousRef'
                : failure.status === 413 ? 'dsl.external.tooLarge'
                : failure.status === 400 ? 'dsl.external.invalidSelection' : 'dsl.external.failed');
            error(key);
        } finally {
            if (version === generation) { pending = null; nodes.previewButton.disabled = false; }
        }
    }
    function accept() {
        if (!preview || nodes.accept.disabled || (!nodes.replaceLabel.hidden && !nodes.replace.checked)) return;
        var accepted = preview;
        if (!editor().acceptExternal(accepted.target, accepted.value.dsl)) {
            invalidate(); error('dsl.external.stale'); return;
        }
        details(node('dslExternalProvenanceDetails'), accepted.value);
        node('dslExternalProvenance').hidden = false;
        nodes.dialog.close();
        window.dslCmView?.focus?.();
    }
    function open() {
        if (nodes.dialog.open) return;
        invalidate();
        var target = editor()?.externalTarget(); targetLabel(target);
        nodes.dialog.showModal();
        if (!target) error('dsl.external.noTarget');
        nodes.url.focus();
    }
    function initialize() {
        if (!node('dslExternalDialog')) return;
        nodes = {};
        Object.entries({dialog: 'Dialog', form: 'Form', url: 'Url', ref: 'Ref', path: 'Path',
            target: 'Target', previewButton: 'PreviewBtn', status: 'Status', error: 'Error', preview: 'Preview',
            details: 'Details', text: 'Text', replace: 'Replace', replaceLabel: 'ReplaceLabel', accept: 'AcceptBtn'})
            .forEach(function (pair) { nodes[pair[0]] = node('dslExternal' + pair[1]); });
        node('dslOpenExternalBtn').addEventListener('click', open);
        nodes.form.addEventListener('submit', loadPreview);
        [nodes.url, nodes.ref, nodes.path].forEach(function (input) { input.addEventListener('input', invalidate); });
        nodes.replace.addEventListener('change', function () { nodes.accept.disabled = !preview || !nodes.replace.checked; });
        nodes.accept.addEventListener('click', accept);
        node('dslExternalCloseBtn').addEventListener('click', function () { nodes.dialog.close(); });
        nodes.dialog.addEventListener('close', function () {
            invalidate();
            nodes.url.value = ''; nodes.ref.value = ''; nodes.path.value = '';
        });
        ['taxonomy:architecture-source-changed', 'taxonomy:entity-context-changed'].forEach(function (name) {
            document.addEventListener(name, function () {
                clearProvenance();
                if (nodes.dialog.open && preview && !editor().externalTargetCurrent(preview.target)) {
                    invalidate(); error('dsl.external.stale');
                }
            });
        });
        window.addEventListener('pagehide', function () { invalidate(); nodes.dialog.close(); clearProvenance(); });
    }
    window.TaxonomyDslExternal = Object.freeze({clearProvenance: clearProvenance});
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', initialize, {once: true});
    else initialize();
}());
