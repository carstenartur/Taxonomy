import test, {after, before} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';
import {installBrowserApiFixture} from './canonical-browser-fixture.mjs';

const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT || path.resolve('taxonomy-app/src/main/resources');
const basePath = '/app';
const origin = 'http://taxonomy.fixture';
const checkpoint = 'a'.repeat(40);
const scope = {repositoryId:'reviewed-model',workspaceId:'team-7',workspaceScopeKey:'team-7',branch:'reviewed'};
const returnPath = basePath + '/projects/4/requirements/12?snapshot=earlier&repositoryId=reviewed-model'
    + '&workspaceId=team-7&branch=reviewed&workspaceScopeKey=team-7#savedEvidenceQuestions';
const query = new URLSearchParams({...scope, architectureSource:'working', commit:checkpoint,
    graphNode:'BP-1040', graphMode:'enriched', graphReturn:returnPath, lang:'en'});
const graphPath = '/api/graph/node/BP-1040/enriched-failure-impact';
let browser, templates;

before(async () => {
    templates = await Promise.all(['index.html', 'architecture-editor.html', 'fragments/application-chrome.html',
        'fragments/architecture-workflow.html'].map(name => readFile(path.join(resources, 'templates', name), 'utf8')));
    browser = await chromium.launch({headless:true, executablePath:process.env.CHROMIUM_EXECUTABLE || undefined,
        args:['--no-sandbox','--disable-dev-shm-usage']});
});

after(async () => { await browser?.close(); });

async function coldGraph(returnedCommit) {
    const page = await browser.newPage();
    page.setDefaultTimeout(4000);
    const calls = [], errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route(origin + '/**', async route => {
        const request = route.request(), url = new URL(request.url());
        if (url.pathname === basePath + '/') return route.fulfill({contentType:'text/html',body:'<!doctype html><html></html>'});
        const endpoint = url.pathname.slice(basePath.length);
        calls.push({endpoint, query:Object.fromEntries(url.searchParams), workspace:request.headers()['x-taxonomy-workspace-id']});
        if (endpoint === '/api/architecture/lifecycle') {
            return route.fulfill({json:{source:'GIT_CHECKPOINT',projectionState:'HISTORICAL',mayEdit:false,
                architectureTitle:'Reviewed architecture',context:{...scope,commit:returnedCommit,revision:3},
                projects:[],requirements:[],dependencies:[]}});
        }
        if (endpoint === graphPath) {
            return route.fulfill({json:{failedNodeCode:'BP-1040',riskScore:null,totalAffected:1,
                affectedRequirements:['REQ-CORRELATED'],uncorrelatedElementIds:['BP-1041'],
                evidence:{...scope,commitId:checkpoint,readAuthority:'GIT_BRANCH_PROJECTION',
                    completeness:'COMPLETE_WITHIN_QUERY_POLICY'}}});
        }
        if (endpoint === '/api/gap/profiles') return route.fulfill({json:[]});
        return route.fulfill({status:404});
    });
    await page.goto(origin + basePath + '/?' + query + '#graph');
    await page.evaluate(({source,base}) => {
        const [index, editor, chrome, workflow] = source.map(fragment => new DOMParser().parseFromString(fragment, 'text/html'));
        const working = index.getElementById('architectureWorkingSource');
        working.querySelector('section[th\\:replace]').replaceWith(editor.getElementById('architectureEditor'));
        index.querySelector('#architectureWorkspace > section[th\\:replace]').replaceWith(workflow.getElementById('architectureWorkflow'));
        document.body.append(chrome.querySelector('header'), index.getElementById('leftPanel'), index.getElementById('rightPanel'));
        window.TaxonomyI18n = {ready:async () => {}, getBasePath:() => base, getLocale:() => 'en',
            resolveUrl:value => value.startsWith('/') && !value.startsWith(base + '/') ? base + value : value,
            t:(key,...args) => [key,...args].join(' '), formatEnum:value => value};
        window.TaxonomyUtils = {escapeHtml:value => String(value ?? '').replaceAll('&','&amp;').replaceAll('<','&lt;')};
        window.TaxonomyArchitectureEditor = {mount() { throw new Error('Cold Graph must not mount the editor'); }};
    }, {source:templates,base:basePath});
    await page.addStyleTag({content:'.d-none{display:none!important}'});
    await installBrowserApiFixture(page, resources);
    async function load(name) { await page.addScriptTag({path:path.join(resources,'static/js',name)}); }
    for (const script of ['shared/architecture-workflow.js','shared/application-chrome.js',
        'api/architecture-lifecycle-api.js','shared/architecture-lifecycle.js',
        'shared/taxonomy-graph.js','core/taxonomy-analysis.js']) await load(script);
    const navigation = templates[0].match(/<!-- Page Navigation Script -->\s*<script>([\s\S]*?)<\/script>/)[1];
    await page.addScriptTag({content:navigation});
    await load('shared/architecture-workspace.js');
    await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
    return {page,calls,errors};
}

function checkpointRead(calls) {
    assert.deepEqual(calls.filter(call=>call.endpoint === '/api/architecture/lifecycle'), [
        {endpoint:'/api/architecture/lifecycle',query:{...scope,commit:checkpoint},workspace:scope.workspaceId}
    ]);
}

test('a cold saved requirement handoff reads its pinned checkpoint and renders affected requirements', async () => {
    const {page,calls,errors} = await coldGraph(checkpoint);
    try {
        const outcome = page.locator('#graphResultsContent .alert-danger, #graphResultsContent [role=alert]').first();
        await outcome.waitFor();
        assert.match(await outcome.textContent(), /REQ-CORRELATED/);
        assert.match(await page.locator('#graphResultsContent').textContent(), /BP-1041/);
        assert.equal(await page.locator('#architectureEditor').count(), 1);
        assert.equal(await page.locator('#architectureEditor').isVisible(), false);
        assert.equal(await page.evaluate(() => TaxonomyArchitectureWorkspace.isActive()), false);
        assert.equal(await page.locator('#graphSourceReturn a').getAttribute('href'), returnPath);
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1040');
        checkpointRead(calls);
        assert.deepEqual(calls.filter(call=>call.endpoint === graphPath), [{endpoint:graphPath,
            query:{repositoryId:scope.repositoryId,workspaceId:scope.workspaceId,branch:scope.branch,commitId:checkpoint,maxHops:'2'},
            workspace:scope.workspaceId}]);
        assert.deepEqual(errors, []);
    } finally { await page.close(); }
});

test('a cold saved requirement handoff rejects a different returned checkpoint before Graph transport', async () => {
    const {page,calls,errors} = await coldGraph('b'.repeat(40));
    try {
        const warning = page.locator('#graphResultsContent [role=alert]');
        await warning.waitFor();
        assert.match(await warning.textContent(), /graph\.evidence\.changed/);
        checkpointRead(calls);
        assert.equal(calls.some(call=>call.endpoint === graphPath), false);
        assert.equal(new URL(page.url()).searchParams.get('commit'), checkpoint);
        assert.equal(await page.evaluate(() => TaxonomyArchitectureLifecycle.selectedContext()), null);
        assert.equal(await page.locator('#graphSourceReturn a').getAttribute('href'), returnPath);
        assert.equal(await page.evaluate(() => TaxonomyArchitectureWorkspace.isActive()), false);
        assert.deepEqual(errors, []);
    } finally { await page.close(); }
});
