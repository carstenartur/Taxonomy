import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import test, {afterEach} from 'node:test';
import vm from 'node:vm';
import canonical from './canonical-api-fixture.cjs';

afterEach(() => canonical.dispose());
const resources = new URL('../../taxonomy-app/src/main/resources/', import.meta.url);
const script = name => readFileSync(new URL('static/js/' + name, resources), 'utf8');
const template = readFileSync(new URL('templates/index.html', resources), 'utf8');
const original = 'meta { title: "Local draft"; }\n';
const source = {remoteUrl: 'https://github.com/example/architecture-reference',
    ref: 'refs/heads/feature/review', path: 'architecture/nested/architecture.taxdsl'};
const result = { ...source, dsl: 'meta { title: "Reviewed external architecture"; }\n',
    resolvedCommit: 'a'.repeat(40), sha256: 'b'.repeat(64), credentialConfigured: false, bytes: 52 };
const settle = async () => { for (let i = 0; i < 10; i++) await new Promise(resolve => setImmediate(resolve)); };
const response = (value = result, status = 200) => Response.json(value, {status});

function fixture(reply = () => response(), initial = original) {
    const calls = [], document = new EventTarget(), events = new EventTarget(), nodes = new Map();
    class Element extends EventTarget {
        value = ''; hidden = false; checked = false; disabled = false; open = false;
        textContent = ''; className = ''; children = [];
        constructor(id = '') { super(); this.id = id; this.classList = {add() {}, remove() {}, contains() { return false; }}; }
        append(...items) { this.children.push(...items); }
        replaceChildren(...items) { this.children = items; }
        focus() { document.activeElement = this; }
        showModal() { this.open = true; }
        close() { this.open = false; this.dispatchEvent(new Event('close')); }
        reportValidity() { return true; }
        click() { if (!this.disabled) this.dispatchEvent(new Event('click')); }
    }
    const dialog = template.match(/<dialog id="dslExternalDialog"[\s\S]*?<\/dialog>/)?.[0];
    assert.ok(dialog, 'The fixture uses the IDs from the production dialog');
    for (const match of dialog.matchAll(/\bid="([^"]+)"/g)) nodes.set(match[1], new Element(match[1]));
    for (const id of ['dslOpenExternalBtn', 'dslExternalProvenance', 'dslExternalProvenanceDetails',
        'dslEditorContainer', 'dslBranchSelect', 'dslStatusArea', 'dslLoadCurrentBtn']) nodes.set(id, new Element(id));
    nodes.get('dslBranchSelect').value = 'draft';
    nodes.get('dslExternalProvenance').hidden = true;
    Object.assign(document, {readyState: 'loading', getElementById: id => nodes.get(id) || null,
        createElement: () => new Element(), querySelector: selector => selector === 'meta[name="_csrf"]'
            ? {content: 'fixture-csrf'} : selector === 'meta[name="_csrf_header"]' ? {content: 'X-CSRF-TOKEN'} : null});
    const doc = text => ({length: text.length, toString: () => text});
    const view = {state: {doc: doc(initial)}, dispatch(change) { this.state.doc = doc(change.changes.insert); }, focus() {}};
    let scope = {repositoryId: 'local-architecture', workspaceId: 'local-copy', workspaceScopeKey: 'local-copy', branch: 'draft'};
    const context = {document, console, URL, URLSearchParams, AbortController, Event, CustomEvent,
        location: new URL('https://taxonomy.example.test/taxonomy/'),
        TaxonomyI18n: {t: (key, ...args) => [key, ...args].join(': '), resolveUrl: path => '/taxonomy' + path},
        TaxonomyUtils: {escapeHtml: String},
        TaxonomyArchitectureWorkflow: {getScope: () => ({...scope})},
        __TaxonomyAnalysisSessionContext: {runtime: {workspaceId: 'local-copy', analysisGeneration: 1}},
        addEventListener: events.addEventListener.bind(events),
        setTimeout() { return 1; }, clearTimeout() {},
        fetch(input, init) { calls.push({input, init}); return Promise.resolve(reply(input, init)); }
    };
    context.window = context;
    canonical.install(context, ['api/dsl-api.js']);
    vm.runInContext(script('shared/taxonomy-dsl-editor.js'), context);
    vm.runInContext(script('shared/taxonomy-dsl-external.js'), context);
    document.dispatchEvent(new Event('DOMContentLoaded'));
    // CodeMirror readiness is controlled by this fixture; avoid the unrelated
    // initial project read, then exercise the real editor acceptance fence.
    context.dslCmView = view;
    const input = (id, value) => { const node = nodes.get(id); node.value = value; node.dispatchEvent(new Event('input')); };
    return {context, nodes, calls, view, doc, events, document,
        setScope(value) { scope = value; },
        open(values = source) {
            nodes.get('dslOpenExternalBtn').click();
            input('dslExternalUrl', values.remoteUrl); input('dslExternalRef', values.ref); input('dslExternalPath', values.path);
        },
        input,
        preview() { nodes.get('dslExternalForm').dispatchEvent(new Event('submit', {cancelable: true})); },
        confirm() { nodes.get('dslExternalReplace').checked = true; nodes.get('dslExternalReplace').dispatchEvent(new Event('change')); },
        accept() { nodes.get('dslExternalAcceptBtn').click(); },
        error() { return nodes.get('dslExternalError').textContent; }
    };
}

test('nested GitHub file preview is read-only until explicit draft replacement and acceptance', async () => {
    const h = fixture(); h.open();
    assert.equal(h.calls.length, 0, 'Opening the dialog must not contact GitHub');
    h.preview(); await settle();
    assert.equal(h.calls.length, 1);
    const request = h.calls[0], url = new URL(request.input, h.context.location);
    assert.equal(url.pathname, '/taxonomy/api/workspace/external/document/preview');
    assert.equal(request.init.method, 'POST');
    assert.equal(request.init.credentials, 'same-origin');
    assert.equal(request.init.headers.get('X-CSRF-TOKEN'), 'fixture-csrf');
    assert.deepEqual(JSON.parse(request.init.body), {repositoryId: 'local-architecture', ...source});
    assert.equal(url.searchParams.has('remoteUrl'), false);
    assert.equal(h.view.state.doc.toString(), original);
    assert.equal(h.nodes.get('dslExternalAcceptBtn').disabled, true);
    h.accept(); assert.equal(h.view.state.doc.toString(), original);
    h.confirm(); h.accept();
    assert.equal(h.view.state.doc.toString(), result.dsl);
    assert.equal(h.calls.length, 1, 'Acceptance must not commit, materialize, configure a remote or push');
    assert.equal(h.nodes.get('dslExternalDialog').open, false);
    assert.equal(h.nodes.get('dslExternalText').value, '', 'Closing clears the private downloaded preview');
    assert.equal(h.nodes.get('dslExternalUrl').value, '');
    assert.equal(h.nodes.get('dslExternalProvenance').hidden, false);
    assert.ok(h.nodes.get('dslExternalProvenanceDetails').children.some(node => node.textContent === result.resolvedCommit));
    assert.ok(h.nodes.get('dslExternalProvenanceDetails').children.some(node => node.textContent === source.path));
});

test('an empty editor accepts a reviewed file without a replacement confirmation', async () => {
    const h = fixture(undefined, ''); h.open(); h.preview(); await settle();
    assert.equal(h.nodes.get('dslExternalReplaceLabel').hidden, true);
    assert.equal(h.nodes.get('dslExternalAcceptBtn').disabled, false);
    h.accept(); assert.equal(h.view.state.doc.toString(), result.dsl);
});

test('a normalized GitHub response matches a repository URL with an uppercase .GIT suffix', async () => {
    const h = fixture(); h.open({...source, remoteUrl: source.remoteUrl + '.GIT'}); h.preview(); await settle();
    assert.equal(h.error(), '');
    assert.equal(h.nodes.get('dslExternalPreview').hidden, false);
    h.confirm(); h.accept(); assert.equal(h.view.state.doc.toString(), result.dsl);
});

test('no source request is possible without an explicitly selected local architecture', async () => {
    const h = fixture(); h.setScope({}); h.open(); h.preview(); await settle();
    assert.equal(h.calls.length, 0); assert.equal(h.error(), 'dsl.external.noTarget');
});

for (const [label, invalid] of [
    ['userinfo', {remoteUrl: 'https://fixture-user:fixture-password@github.com/example/architecture-reference'}],
    ['query', {remoteUrl: source.remoteUrl + '?access_token=fixture-value'}],
    ['file URL', {remoteUrl: source.remoteUrl + '/blob/feature/review/architecture/architecture.taxdsl'}],
    ['another host', {remoteUrl: 'https://github.com.example.test/example/architecture-reference'}],
    ['absolute path', {path: '/architecture/model.taxdsl'}], ['traversal', {path: 'architecture/../model.taxdsl'}],
    ['backslash', {path: 'architecture\\model.taxdsl'}], ['empty path segment', {path: 'architecture//model.taxdsl'}],
    ['non-DSL file', {path: 'README.md'}], ['empty ref', {ref: ''}]
]) test(`${label} is rejected before making a request`, async () => {
    const h = fixture(); h.open({...source, ...invalid}); h.preview(); await settle();
    assert.equal(h.calls.length, 0); assert.ok(h.error()); assert.equal(h.view.state.doc.toString(), original);
});

for (const [label, change] of [
    ['document edited', h => { h.view.state.doc = h.doc('new human draft'); }],
    ['selected architecture', h => h.setScope({repositoryId: 'different-architecture', branch: 'draft'})],
    ['workspace generation', h => h.context.__TaxonomyAnalysisSessionContext.runtime.analysisGeneration++],
    ['editor replaced', h => { h.context.dslCmView = {state: {doc: h.doc('another editor')}}; }]
]) test(`a preview cannot overwrite the editor after ${label}`, async () => {
    const h = fixture(); h.open(); h.preview(); await settle(); change(h);
    const retained = h.view.state.doc;
    h.confirm(); h.accept();
    assert.equal(h.view.state.doc, retained); assert.equal(h.error(), 'dsl.external.stale');
    assert.equal(h.calls.length, 1);
});

test('changing source fields invalidates a preview and ignores an earlier response even if it ignores abort', async () => {
    const releases = [];
    const h = fixture(() => new Promise(resolve => releases.push(resolve))); h.open(); h.preview(); await settle();
    h.input('dslExternalPath', 'architecture/changed.taxdsl'); h.preview(); await settle();
    releases[1](response({...result, path: 'architecture/changed.taxdsl', dsl: 'newer file'})); await settle();
    releases[0](response()); await settle();
    assert.equal(h.nodes.get('dslExternalText').value, 'newer file');
    h.confirm(); h.accept(); assert.equal(h.view.state.doc.toString(), 'newer file');
});

test('closing a pending preview discards the response and retains the local draft', async () => {
    let release;
    const h = fixture(() => new Promise(resolve => { release = resolve; })); h.open(); h.preview(); await settle();
    h.nodes.get('dslExternalCloseBtn').click(); release(response()); await settle();
    assert.equal(h.view.state.doc.toString(), original);
    assert.equal(h.nodes.get('dslExternalPreview').hidden, true);
    assert.equal(h.nodes.get('dslExternalText').value, '');
});

test('a late response for a different selected architecture never becomes an actionable preview', async () => {
    let release;
    const h = fixture(() => new Promise(resolve => { release = resolve; })); h.open(); h.preview(); await settle();
    h.setScope({repositoryId: 'different-architecture', workspaceId: 'other-copy', branch: 'main'});
    release(response()); await settle();
    assert.equal(h.error(), 'dsl.external.stale');
    assert.equal(h.nodes.get('dslExternalPreview').hidden, true);
    assert.equal(h.nodes.get('dslExternalAcceptBtn').disabled, true);
    assert.equal(h.view.state.doc.toString(), original);
});

for (const event of ['taxonomy:architecture-source-changed', 'taxonomy:entity-context-changed'])
test(`the registered ${event} listener invalidates a preview after navigation`, async () => {
    const h = fixture(); h.open(); h.preview(); await settle(); h.confirm();
    h.setScope({repositoryId: 'different-architecture', workspaceId: 'other-copy', branch: 'main'});
    h.document.dispatchEvent(new CustomEvent(event));
    assert.equal(h.error(), 'dsl.external.stale');
    assert.equal(h.nodes.get('dslExternalPreview').hidden, true);
    assert.equal(h.nodes.get('dslExternalAcceptBtn').disabled, true);
    assert.equal(h.view.state.doc.toString(), original);
});

test('the registered pagehide listener closes the dialog and discards a pending private preview', async () => {
    let release;
    const h = fixture(() => new Promise(resolve => { release = resolve; })); h.open(); h.preview(); await settle();
    h.events.dispatchEvent(new Event('pagehide'));
    release(response()); await settle();
    assert.equal(h.nodes.get('dslExternalDialog').open, false);
    assert.equal(h.nodes.get('dslExternalText').value, '');
    assert.equal(h.nodes.get('dslExternalUrl').value, '');
    assert.equal(h.nodes.get('dslExternalPreview').hidden, true);
    assert.equal(h.view.state.doc.toString(), original);
});

for (const [status, code, messageKey] of [
    [400, 'CREDENTIAL_BINDING_REQUIRED', 'credentialBinding'], [403, 'CREDENTIAL_SCOPE_MISMATCH', 'credentialBinding'],
    [403, 'REMOTE_ACCESS_DENIED', 'accessFailed'], [404, 'REMOTE_NOT_FOUND', 'notFound'],
    [409, 'AMBIGUOUS_REF', 'ambiguousRef'], [413, 'DOCUMENT_TOO_LARGE', 'tooLarge'],
    [422, 'UNSUPPORTED_DOCUMENT', 'unsupported'], [429, 'REMOTE_RATE_LIMITED', 'rateLimited'],
    [502, 'REMOTE_UNAVAILABLE', 'failed'], [504, 'REMOTE_TIMEOUT', 'timeout']
]) test(`HTTP ${status} ${code} preserves the draft without rendering remote details or retrying`, async () => {
    const h = fixture(() => response({error: code, message: 'fixture-transport-detail'}, status));
    const authFailures = [];
    h.document.addEventListener('taxonomy-api-auth-failure', event => authFailures.push(event.detail));
    h.open(); h.preview(); await settle();
    assert.equal(h.error(), 'dsl.external.' + messageKey); assert.equal(h.calls.length, 1);
    assert.equal(h.view.state.doc.toString(), original); assert.equal(h.nodes.get('dslExternalAcceptBtn').disabled, true);
    assert.ok(!h.error().includes('fixture-transport-detail'));
    assert.equal(authFailures.length, status === 401 || status === 403 ? 1 : 0,
        'The canonical authentication event must be delivered before the safe domain message is rendered');
});

for (const invalid of [{dsl: ''}, {path: 'another-file.taxdsl'}, {ref: 'main'}, {resolvedCommit: 'main'},
    {sha256: 'missing'}, {credentialConfigured: undefined}, {remoteUrl: 'https://example.test/other'}])
test(`an incomplete or mismatched response (${Object.keys(invalid)[0]}) cannot be accepted`, async () => {
    const h = fixture(() => response({...result, ...invalid})); h.open(); h.preview(); await settle();
    assert.equal(h.error(), 'dsl.external.invalidResponse'); assert.equal(h.view.state.doc.toString(), original);
    assert.equal(h.nodes.get('dslExternalAcceptBtn').disabled, true);
});

test('accepting an external preview cancels an older project read that could replace it', async () => {
    let releaseProject;
    const h = fixture(input => String(input).includes('/api/dsl/project')
        ? new Promise(resolve => { releaseProject = resolve; }) : response());
    h.nodes.get('dslLoadCurrentBtn').click(); await settle();
    h.open(); h.preview(); await settle(); h.confirm(); h.accept();
    releaseProject(new Response('older project text', {headers: {'Content-Type': 'text/plain'}})); await settle();
    assert.equal(h.view.state.doc.toString(), result.dsl);
    assert.equal(h.nodes.get('dslExternalProvenance').hidden, false);
});

test('both locales translate every dialog label and message, with no credential input', () => {
    const keys = new Set([...script('shared/taxonomy-dsl-external.js').matchAll(/['"](dsl\.external\.[\w.]+)['"]/g),
        ...template.matchAll(/#\{(dsl\.external\.[\w.]+)\}/g)].map(match => match[1]));
    for (const filename of ['messages.properties', 'messages_de.properties']) {
        const bundle = readFileSync(new URL('i18n/' + filename, resources), 'utf8');
        for (const key of keys) assert.ok(bundle.includes('\n' + key + '='), filename + ': ' + key);
    }
    const dialog = template.match(/<dialog id="dslExternalDialog"[\s\S]*?<\/dialog>/)[0];
    assert.doesNotMatch(dialog, /<input[^>]*(?:type="password"|id="[^"]*(?:token|credential))/i);
});
