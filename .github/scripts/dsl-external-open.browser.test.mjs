/* Native dialog/CodeMirror smoke. Production template and JS, controlled HTTP only. */
import test, {before, after} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';
import {installBrowserApiFixture} from './canonical-browser-fixture.mjs';

const resources = path.resolve(process.env.TAXONOMY_TEST_RESOURCE_ROOT || 'taxonomy-app/src/main/resources');
const original = 'meta { title: "Local draft"; }\n';
const source = {remoteUrl: 'https://github.com/example/architecture-reference',
    ref: 'refs/heads/feature/review', path: 'architecture/nested/architecture.taxdsl'};
const preview = {...source, dsl: 'meta { title: "External architecture"; }\n',
    resolvedCommit: 'a'.repeat(40), sha256: 'b'.repeat(64), credentialConfigured: true, bytes: 42};
let browser;
before(async () => { browser = await chromium.launch({headless: true,
    ...(process.env.CHROMIUM_EXECUTABLE ? {executablePath: process.env.CHROMIUM_EXECUTABLE} : {}),
    args: ['--no-sandbox', '--disable-dev-shm-usage']}); });
after(async () => { await browser?.close(); });

async function fixture(locale = 'en') {
    const page = await browser.newPage({viewport: {width: 1280, height: 900}});
    const failures = [];
    page.on('pageerror', failure => failures.push(failure.message));
    const modulePaths = new Set(['shared/taxonomy-dsl-codemirror.mjs', 'shared/taxonomy-dsl-validation.mjs', 'vendor/codemirror-bundle.mjs']);
    await page.route('http://dsl-open.test/**', async route => {
        const pathname = new URL(route.request().url()).pathname;
        const module = pathname.replace('/taxonomy/js/', '');
        if (modulePaths.has(module)) return route.fulfill({contentType: 'text/javascript',
            body: await readFile(path.join(resources, 'static/js', module), 'utf8')});
        return route.fulfill({contentType: 'text/html', body: '<!doctype html><html><head></head><body></body></html>'});
    });
    await page.goto('http://dsl-open.test/taxonomy/');
    await page.evaluate(({template, locale}) => {
        document.documentElement.lang = locale;
        const source = new DOMParser().parseFromString(template, 'text/html');
        const editor = source.getElementById('tab-dsl-editor');
        editor.classList.remove('d-none');
        document.body.append(editor, source.getElementById('dslExternalDialog'));
        for (const [name, content] of [['_csrf', 'fixture-csrf'], ['_csrf_header', 'X-CSRF-TOKEN']]) {
            const meta = document.createElement('meta'); meta.name = name; meta.content = content; document.head.append(meta);
        }
    }, {template: await readFile(path.join(resources, 'templates/index.html'), 'utf8'), locale});
    const translations = {};
    for (const file of ['messages.properties', ...(locale === 'de' ? ['messages_de.properties'] : [])]) {
        for (const line of (await readFile(path.join(resources, 'i18n', file), 'utf8')).split(/\r?\n/)) {
            const match = line.match(/^([^#!\s][^=]*)=(.*)$/);
            if (match) translations[match[1]] = match[2].replace(/\\u([\da-f]{4})/gi, (_, code) => String.fromCharCode(parseInt(code, 16)));
        }
    }
    await page.evaluate(({translations, original, preview}) => {
        window.TaxonomyI18n = {t: (key, ...args) => (translations[key] || key).replace(/\{(\d+)\}/g, (_, i) => args[i] ?? ''),
            resolveUrl: value => value.startsWith('/taxonomy/') ? value : '/taxonomy' + value,
            getLocale: () => document.documentElement.lang, ready: () => Promise.resolve()};
        document.querySelectorAll('[th\\:text]').forEach(node => {
            const key = node.getAttribute('th:text').match(/^#\{(.+)\}$/)?.[1];
            if (key) node.textContent = TaxonomyI18n.t(key);
        });
        window.externalSmokeCalls = [];
        window.externalSmokeScope = {repositoryId: 'local-architecture', workspaceId: 'local-copy', workspaceScopeKey: 'local-copy', branch: 'draft'};
        window.TaxonomyArchitectureWorkflow = {getScope: () => ({...window.externalSmokeScope})};
        window.__TaxonomyAnalysisSessionContext = {runtime: {workspaceId: 'local-copy', analysisGeneration: 1}};
        window.__taxonomyFixtureFetch = async (input, init) => {
            const url = new URL(input, location.href), pathname = url.pathname.replace('/taxonomy', '');
            window.externalSmokeCalls.push({url: url.pathname, method: init?.method || 'GET', body: init?.body});
            if (pathname === '/api/workspace/external/document/preview') return Response.json(preview);
            if (pathname === '/api/dsl/project') return new Response(original, {headers: {'Content-Type': 'text/plain'}});
            if (pathname === '/api/dsl/branches') return Response.json([{name: 'draft'}]);
            if (pathname === '/api/dsl/history') return Response.json({commits: []});
            if (pathname === '/api/taxonomy') return Response.json([]);
            if (pathname === '/api/dsl/validate') return Response.json({valid: true, errors: [], warnings: []});
            throw new Error('Unexpected smoke HTTP request: ' + pathname);
        };
    }, {translations, original, preview});
    for (const file of ['application-chrome.css', 'architecture-lifecycle.css']) await page.addStyleTag({path: path.join(resources, 'static/css', file)});
    await installBrowserApiFixture(page, resources);
    for (const file of ['api/dsl-api.js', 'shared/taxonomy-utils.js', 'shared/taxonomy-dsl-editor.js', 'shared/taxonomy-dsl-external.js']) {
        await page.addScriptTag({path: path.join(resources, 'static/js', file)});
    }
    // The production editor owns its DOMContentLoaded registration; CodeMirror
    // is then loaded as a real module and starts the ordinary project read.
    await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
    await page.addScriptTag({url: 'http://dsl-open.test/taxonomy/js/shared/taxonomy-dsl-codemirror.mjs', type: 'module'});
    await page.waitForFunction(text => window.dslCmView?.state.doc.toString() === text, original);
    return {page, failures, translations,
        async open() {
            await page.locator('#dslOpenExternalBtn').click();
            await page.locator('#dslExternalUrl').fill(source.remoteUrl);
            await page.locator('#dslExternalRef').fill(source.ref);
            await page.locator('#dslExternalPath').fill(source.path);
            await page.locator('#dslExternalPreviewBtn').click();
            await page.locator('#dslExternalPreview').waitFor({state: 'visible'});
        }};
}

for (const locale of ['en', 'de']) test(`${locale}: native preview and replacement confirmation load the pinned file into real CodeMirror`, async () => {
    const h = await fixture(locale), page = h.page;
    try {
        await h.open();
        assert.equal(await page.locator('#dslExternalTitle').textContent(), h.translations['dsl.external.open']);
        assert.equal(await page.locator('#dslExternalText').inputValue(), preview.dsl);
        assert.equal(await page.locator('#dslExternalAcceptBtn').isDisabled(), true);
        assert.equal(await page.evaluate(() => window.dslCmView.state.doc.toString()), original);
        const sourceDetails = await page.locator('#dslExternalDetails').textContent();
        assert.ok(sourceDetails.includes(preview.resolvedCommit)); assert.ok(sourceDetails.includes(source.path));
        await page.locator('#dslExternalReplace').check();
        await page.locator('#dslExternalAcceptBtn').click();
        await page.locator('#dslExternalDialog').waitFor({state: 'hidden'});
        // close() removes open synchronously; its close event runs in a later
        // task. Wait for that listener's complete preview cleanup.
        await page.waitForFunction(() => !document.getElementById('dslExternalDialog').open
            && ['Text', 'Url', 'Ref', 'Path'].every(suffix => document.getElementById('dslExternal' + suffix).value === '')
            && document.getElementById('dslExternalDetails').childElementCount === 0
            && document.getElementById('dslExternalPreview').hidden
            && document.getElementById('dslExternalAcceptBtn').disabled);
        assert.equal(await page.evaluate(() => window.dslCmView.state.doc.toString()), preview.dsl);
        assert.equal(await page.locator('#dslExternalProvenance').isVisible(), true);
        assert.equal(await page.locator('#dslExternalText').inputValue(), '');
        assert.deepEqual(await page.locator('#dslExternalUrl, #dslExternalRef, #dslExternalPath')
            .evaluateAll(inputs => inputs.map(input => input.value)), ['', '', '']);
        const calls = await page.evaluate(() => window.externalSmokeCalls);
        const external = calls.filter(call => call.url.endsWith('/external/document/preview'));
        assert.equal(external.length, 1);
        assert.deepEqual(JSON.parse(external[0].body), {repositoryId: 'local-architecture', ...source});
        assert.ok(!calls.some(call => /\/(?:commit|materialize|configure|push)(?:\?|$)/.test(call.url)));
        assert.deepEqual(h.failures, []);
    } finally { await page.close(); }
});

for (const change of ['draft', 'context']) test(`native acceptance retains the current editor after a ${change} change`, async () => {
    const h = await fixture(), page = h.page;
    try {
        await h.open();
        await page.evaluate(change => {
            if (change === 'draft') window.dslCmView.dispatch({changes: {from: 0,
                to: window.dslCmView.state.doc.length, insert: 'new human draft'}});
            else window.externalSmokeScope.repositoryId = 'different-architecture';
        }, change);
        await page.locator('#dslExternalReplace').check();
        await page.locator('#dslExternalAcceptBtn').click();
        await page.locator('#dslExternalError').waitFor({state: 'visible'});
        assert.equal(await page.locator('#dslExternalError').textContent(), h.translations['dsl.external.stale']);
        assert.equal(await page.evaluate(() => window.dslCmView.state.doc.toString()), change === 'draft' ? 'new human draft' : original);
        assert.equal(await page.locator('#dslExternalAcceptBtn').isDisabled(), true);
        assert.deepEqual(h.failures, []);
    } finally { await page.close(); }
});
