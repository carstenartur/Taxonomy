import test, {after, before} from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {readFile} from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import {chromium} from 'playwright';
import {installBrowserApiFixture} from './canonical-browser-fixture.mjs';

const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT || path.resolve('taxonomy-app/src/main/resources');
const origin = 'http://taxonomy.fixture';
const base = '/app';
const detailPath = base + '/projects/4/requirements/12';
const sourceQuery = '?repositoryId=repo&workspaceId=team&branch=draft&lang=en';
const projectApi = '/api/projects/4';
const requirementApi = projectApi + '/requirements/12';
const selectedCommit = 'a'.repeat(40);
let browser, template, bootstrapCss, bootstrapScript;

before(async () => {
    template = await readFile(path.join(resources, 'templates/requirement-detail.html'), 'utf8');
    const jar = path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(), '.m2/repository'),
        'org/webjars/npm/bootstrap/5.3.9/bootstrap-5.3.9.jar');
    const bootstrapAsset = name => execFileSync('unzip', ['-p', jar,
        'META-INF/resources/webjars/bootstrap/5.3.9/dist/' + name], {encoding: 'utf8'});
    bootstrapCss = process.env.BOOTSTRAP_CSS ? await readFile(process.env.BOOTSTRAP_CSS, 'utf8') : bootstrapAsset('css/bootstrap.min.css');
    bootstrapScript = bootstrapAsset('js/bootstrap.bundle.min.js');
    browser = await chromium.launch({headless: true, executablePath: process.env.CHROMIUM_EXECUTABLE || undefined,
        args: ['--no-sandbox', '--disable-dev-shm-usage']});
});

after(async () => { await browser?.close(); });

function summary(id, day, overrides = {}) {
    return {id, projectId: 4, requirementId: 12, requirementVersionId: 22, requirementVersionNumber: 2, status: 'SUCCESS',
        workspaceId: 'team', branchName: 'draft', commitSha: selectedCommit, taxonomyFingerprint: 'tax',
        promptFingerprint: 'prompt', provider: 'MOCK', modelName: 'model', createdAt: `2026-11-${day}T12:00:00Z`, ...overrides};
}

const selected = summary('selected', 29, {status: 'PARTIAL', taxonomyFingerprint: 'new-tax'});
const first = summary('first', 27, {requirementVersionId: 21, requirementVersionNumber: 1});
const second = summary('second', 28);
const options = [selected, second, summary('foreign-workspace', 28, {workspaceId: 'other'}), first];
const proposal = {nodeCode: 'AP-1', nodeTitle: 'Process', reviewStatus: 'PROPOSED'};
const unknown = {nodeCode: 'CP-7', nodeTitle: 'Unknown review'};
const complete = {nodeCode: 'TP-1', nodeTitle: 'Confirmed review', reviewStatus: 'CONFIRMED'};
const mappings = [proposal, unknown, complete];
const report = {searchExhausted: false, stopReason: 'pause reason', result: {edges: [
    {direction: 'INCOMING', type: 'USES', contribution: {source: {id: 'AP-1'}, condition: ' when offline ',
        quote: 'Exact requirement quote'}, target: {id: 'CP-7'}, evidence: {condition: '<requires budget>',
        preparedEvidence: [{hypothesis: {id: 'frozen-hyp', preparationId: 'frozen-plan', catalogueRevision: 'frozen-revision',
            conditions: ['offsite'], evidence: [{code: 'CP-7', field: 'description', quote: 'Exact frozen catalogue quote'}]},
        applicability: [{conditionIndex: 0, disposition: 'OPEN'}]}]}},
    {direction: 'OUTGOING', type: 'READS', contribution: {source: {id: 'AP-1'}, text: 'If guessed'}, target: {id: 'TP-5'}}
]}};

function deferred() {
    let resolve;
    const promise = new Promise(accept => { resolve = accept; });
    return {promise, resolve};
}

function comparison(olderSnapshotId, node) {
    return {olderSnapshotId, newerSnapshotId: 'selected', addedElements: [node], removedElements: ['TP-2'],
        addedRelations: ['CP-3|USES|AP-1|PROPOSED'], removedRelations: [],
        scoreChanges: {'AP-1': {oldScore: null, newScore: 0, oldKind: null, newKind: 'ROOT_RELEVANCE'}},
        taxonomyFingerprintChanged: true, promptFingerprintChanged: false, providerChanged: false};
}

async function fixture(width, {currentSnapshot, mayChange = false, ownerUsername = 'Alice'} = {}) {
    const page = await browser.newPage({viewport: {width, height: 850}});
    page.setDefaultTimeout(5000);
    const errors = [], reads = [], writes = [];
    page.on('pageerror', error => errors.push(error.message));
    const comparisons = new Map();
    function holdComparison(id) {
        const exchange = {request: deferred(), response: deferred()};
        comparisons.set(id, exchange);
        return exchange;
    }
    await page.route(origin + '/**', async route => {
        const url = new URL(route.request().url());
        if (url.pathname === detailPath) return route.fulfill({contentType: 'text/html', body: '<!doctype html><html></html>'});
        const requestPath = url.pathname.slice(base.length);
        if (!requestPath.startsWith('/api/')) return route.fulfill({status: 404});
        if (route.request().method() !== 'GET') {
            writes.push(requestPath);
            return route.fulfill({status: 405});
        }
        const currentVersion = {id: 22, versionNumber: 2, contentHash: 'version-two', text: 'Current requirement'};
        const bodies = new Map([
            [projectApi, {id: 4, projectKey: 'PROJECT', title: 'Portfolio'}],
            [requirementApi, {id: 12, projectId: 4, requirementKey: 'REQ', title: 'Architecture request', currentVersion, ownerUsername,
                currentVersionId: currentVersion.id, currentAnalysisSnapshotId: currentSnapshot}],
            [requirementApi + '/versions', [currentVersion, {id: 21, versionNumber: 1, text: 'Older requirement',
                decisionSectionPresent: true}]],
            [requirementApi + '/snapshots', options],
            [projectApi + '/portfolio', {selectedSnapshotVersionIds: currentSnapshot
                ? {12: options.find(snapshot => snapshot.id === currentSnapshot).requirementVersionId} : {}}],
            ['/api/account/me', {architectureMutationAllowed: mayChange}]
        ]);
        if (bodies.has(requestPath)) return route.fulfill({json: bodies.get(requestPath)});
        if (requestPath === projectApi + '/snapshots/diff') {
            const older = url.searchParams.get('older'), request = comparisons.get(older);
            if (!request) return route.fulfill({status: 400});
            request.request.resolve({newer: url.searchParams.get('newer'), workspace: url.searchParams.get('workspaceId')});
            return route.fulfill({json: await request.response.promise});
        }
        if (requestPath.startsWith(projectApi + '/snapshots/')) {
            const id = requestPath.split('/').at(-1);
            reads.push(id);
            const item = options.find(candidate => candidate.id === id);
            if (!item) return route.fulfill({status: 404});
            const analysis = {modelBinding: {repositoryId: 'repo', workspaceScopeKey: 'team', branch: 'draft',
                commit: selectedCommit, semanticRevision: 8, modelSource: 'WORKSPACE_REVISION',
                state: item === first ? 'MODEL_UNCOMMITTED' : 'BRIEF_UNASSIGNED'}, architectureView: {includedElements: mappings, includedRelationships: []}};
            if (item === selected) analysis.relationSearchReport = report;
            return route.fulfill({json: {summary: item, elementMappings: mappings, relationMappings: [], analysis}});
        }
        return route.fulfill({status: 404});
    });

    async function open(address = detailPath + sourceQuery) {
        await page.goto(new URL(address, origin).href);
        const markup = await page.evaluate(html => {
            const parsed = new DOMParser().parseFromString(html, 'text/html');
            parsed.querySelectorAll('script').forEach(node => node.remove());
            return '<!DOCTYPE html>' + parsed.documentElement.outerHTML;
        }, template);
        await page.setContent(markup);
        await page.addStyleTag({content: bootstrapCss});
        await page.addStyleTag({path: path.join(resources, 'static/css/taxonomy-portfolio.css')});
        await page.addScriptTag({content: bootstrapScript});
        await page.evaluate(base => {
            window.TaxonomyI18n = {ready: async () => {}, getBasePath: () => base,
                resolveUrl: url => url.startsWith(base + '/') ? url : base + url,
                getLocale: () => 'en', formatEnum: value => value || '—'};
            const context = {};
            window.TaxonomyAppChrome = {getContext: () => context, updateContext(value) {
                Object.assign(context, value);
                document.dispatchEvent(new CustomEvent('taxonomy:entity-context-changed', {detail: context}));
            }, setStatus() {}};
        }, base);
        await installBrowserApiFixture(page, resources);
        for (const script of ['shared/taxonomy-utils.js', 'shared/architecture-workflow.js', 'api/portfolio-api.js',
            'portfolio/saved-evidence-perspectives.js', 'portfolio/requirement-detail.js']) {
            await page.addScriptTag({path: path.join(resources, 'static/js', script)});
        }
        await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
    }

    async function cleanup() {
        for (const [id, request] of comparisons) request.response.resolve(comparison(id, 'CLEANUP'));
        await page.close();
        assert.deepEqual(errors, []);
    }
    return {page, open, reads, writes, holdComparison, cleanup};
}

for (const width of [1240, 390]) {
    test(`saved evidence keeps typed reviews, exact conditions and the scoped element at ${width}px`, async () => {
        const {page, open, reads, cleanup} = await fixture(width);
        try {
            await open();
            await page.locator('#architecture-tab').click();
            const questions = page.locator('#savedEvidenceQuestions');
            const result = questions.locator('#savedEvidenceResult');
            await questions.getByRole('button', {name: 'Which assessments are open?'}).click();
            assert.match(await result.innerText(), /AP-1 Process · PROPOSED/);
            assert.match(await result.innerText(), /Review status unknown[\s\S]*CP-7/);
            assert.doesNotMatch(await result.innerText(), /Confirmed review/);
            await questions.getByRole('button', {name: 'Which relationships have conditions?'}).click();
            assert.match(await result.innerText(), /CP-7 → AP-1 · USES[\s\S]*<requires budget>[\s\S]*Exact frozen catalogue quote/);
            assert.match(await result.innerText(), /remain open[\s\S]*frozen-revision[\s\S]*Relationships with no recorded condition \(1\)/);
            assert.doesNotMatch(await result.innerText(), /If guessed/);
            const affected = questions.getByRole('link', {name: 'Find affected requirements'});
            assert.equal(await affected.isVisible(), false);
            await questions.getByLabel('Saved element').selectOption('CP-7');
            const graph = new URL(await affected.getAttribute('href'), origin);
            assert.equal(graph.hash, '#graph');
            assert.equal(graph.searchParams.get('commit'), selectedCommit);
            assert.equal(graph.searchParams.get('graphMode'), 'enriched');
            assert.equal(graph.searchParams.get('workspaceId'), 'team');
            assert.equal(graph.searchParams.get('graphNode'), 'CP-7');
            assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
            await open(graph.searchParams.get('graphReturn'));
            await questions.getByLabel('Saved element').waitFor();
            assert.equal(await questions.getByLabel('Saved element').inputValue(), 'CP-7');
            await open(detailPath + sourceQuery + '&snapshot=unlisted');
            await page.locator('#detailError').waitFor();
            assert.deepEqual(reads, ['selected', 'selected']);
        } finally { await cleanup(); }
    });
}

test('keyboard snapshot selection keeps focus on its button after the read', async () => {
    const {page, open, cleanup} = await fixture(1200);
    try {
        await open();
        await page.locator('#analyses-tab').click();
        const older = page.locator('[data-snapshot-id=first]');
        await older.focus();
        await page.keyboard.press('Enter');
        await page.locator('[data-snapshot-id=first][aria-current=true]').waitFor();
        assert.equal(await older.evaluate(button => button === document.activeElement), true);
    } finally { await cleanup(); }
});

test('a delayed snapshot read leaves focus where the user moved it', async () => {
    const {page, open, cleanup} = await fixture(1200);
    const response = deferred();
    try {
        await open();
        await page.locator('#analyses-tab').click();
        const requested = deferred();
        await page.route('**/snapshots/first*', async route => {
            requested.resolve();
            await response.promise;
            await route.fallback();
        });
        await page.locator('[data-snapshot-id=first]').focus();
        await page.keyboard.press('Enter');
        await requested.promise;
        const versions = page.locator('#versions-tab');
        await versions.focus();
        response.resolve();
        await page.locator('[data-snapshot-id=first][aria-current=true]').waitFor();
        assert.equal(await versions.evaluate(tab => tab === document.activeElement), true);
    } finally {
        response.resolve();
        await cleanup();
    }
});

for (const locale of ['en', 'de']) {
    test(`${locale} a current partial-analysis task opens its exact snapshot without starting work`, async () => {
        const {page, open, reads, writes, cleanup} = await fixture(1200, {currentSnapshot:'selected'});
        try {
            await open(detailPath + sourceQuery.replace('lang=en', 'lang=' + locale) + '&snapshot=first');
            await page.evaluate(() => TaxonomyRequirementDetail.whenReady());
            const task = page.locator('#taskList .list-group-item').filter({hasText: locale === 'de'
                ? /Analyse dieser Version ist unvollständig/ : /analysis for this version is incomplete/i});
            assert.match(await task.innerText(), locale === 'de' ? /Aktuelle Version v2/ : /Current version v2/);
            assert.match(await task.innerText(), locale === 'de' ? /Anforderungsverantwortung: Alice/ : /Requirement owner: Alice/);
            await task.getByRole('link').press('Enter');
            const current = page.locator('[data-snapshot-id=selected]');
            await page.locator('[data-snapshot-id=selected][aria-current=true]').waitFor();
            assert.equal(await page.locator('#analyses-tab').getAttribute('aria-selected'), 'true');
            assert.equal(await current.evaluate(button => button === document.activeElement), true);
            assert.match(await page.locator('#snapshotDetail h2').innerText(), /v2/);
            assert.deepEqual(reads, ['first', 'selected']);
            assert.deepEqual(writes, []);
        } finally { await cleanup(); }
    });
}

test('a delayed current-analysis task does not take focus back after the user leaves its snapshot list', async () => {
    const {page, open, reads, writes, cleanup} = await fixture(1200, {currentSnapshot:'selected'});
    const response = deferred();
    try {
        await open(detailPath + sourceQuery + '&snapshot=first');
        await page.evaluate(() => TaxonomyRequirementDetail.whenReady());
        const requested = deferred();
        await page.route('**/snapshots/selected*', async route => {
            requested.resolve();
            await response.promise;
            await route.fallback();
        });
        const task = page.locator('#taskList .list-group-item').filter({hasText:/analysis for this version is incomplete/i});
        await task.getByRole('link').click();
        await requested.promise;
        const versions = page.locator('#versions-tab');
        await versions.focus();
        response.resolve();
        await page.locator('[data-snapshot-id=selected][aria-current=true]').waitFor();
        assert.equal(await versions.evaluate(tab => tab === document.activeElement), true);
        assert.deepEqual(reads, ['first', 'selected']);
        assert.deepEqual(writes, []);
    } finally {
        response.resolve();
        await cleanup();
    }
});

for (const [locale, mayChange, currentSnapshot, labels] of [
    ['en', false, 'first', {
        current: /Current version v2/, selection: /Snapshot v1/, requirement: /Requirement REQ/,
        stale: /has not been analysed/, questions: /open domain questions/, reviews: /human review/,
        solution: /No confirmed solution/, source: /no source provenance/
    }],
    ['de', true, 'selected', {
        current: /Aktuelle Version v2/, selection: /Snapshot v1/, requirement: /Anforderung REQ/,
        stale: /noch nicht analysiert/, questions: /offene Fachfragen/, reviews: /menschliche Prüfung/,
        solution: /Keine bestätigte Lösung/, source: /Quellenprovenienz/
    }]
]) {
    test(`open decisions keep the current requirement and historical snapshot distinct in ${locale}`, async () => {
        const {page, open, reads, writes, cleanup} = await fixture(1200, {currentSnapshot, mayChange});
        try {
            await open(detailPath + sourceQuery.replace('lang=en', 'lang=' + locale) + '&snapshot=first');
            await page.evaluate(() => TaxonomyRequirementDetail.whenReady());
            const tasks = page.locator('#taskList .list-group-item');
            const stale = tasks.filter({hasText: labels.stale});
            assert.equal(await stale.count(), currentSnapshot === 'first' ? 1 : 0);
            if (currentSnapshot === 'first') {
                assert.match(await stale.innerText(), labels.current);
                await page.locator('#versions-tab').click();
                await page.locator('[data-version-id="21"]').click();
                await stale.getByRole('link').click();
                assert.equal(await page.locator('#versions-tab').getAttribute('aria-selected'), 'true');
                assert.equal(await page.locator('[data-version-id="22"]').getAttribute('aria-current'), 'true');
            }
            const questions = tasks.filter({hasText: labels.questions});
            assert.match(await questions.innerText(), labels.selection);
            const questionsLink = questions.getByRole('link');
            assert.equal(await questionsLink.getAttribute('href'), mayChange ? '#snapshotClarification' : '#snapshotOpenQuestions');
            await questionsLink.press('Enter');
            assert.equal(await page.locator('#analyses-tab').getAttribute('aria-selected'), 'true');
            assert.equal(await page.locator('[data-snapshot-id=first]').getAttribute('aria-current'), 'true');
            const clarify = page.locator('#snapshotDetail [data-clarify-snapshot=first]');
            assert.equal(await clarify.count(), mayChange ? 1 : 0);
            if (mayChange) assert.equal(await clarify.evaluate(button => button === document.activeElement), true);

            for (const [message, context, pane, tab] of [
                [labels.reviews, labels.selection, 'decisionsPane', 'decisions-tab'],
                [labels.solution, labels.requirement, 'solutionsPane', 'solutions-tab'],
                [labels.source, labels.current, 'textPane', 'text-tab']
            ]) {
                const row = tasks.filter({hasText: message});
                assert.match(await row.innerText(), context);
                const link = row.getByRole('link');
                assert.equal(await link.getAttribute('href'), '#' + pane);
                await link.click();
                assert.equal(await page.locator('#' + tab).getAttribute('aria-selected'), 'true');
                assert.equal(await page.locator('#' + pane).evaluate(panel => panel === document.activeElement), true);
            }
            assert.deepEqual(reads, ['first']);
            assert.deepEqual(writes, []);
        } finally { await cleanup(); }
    });
}

test('comparison filters unauthorized choices and ignores late baseline and context responses', async () => {
    const {page, open, holdComparison, cleanup} = await fixture(1200);
    try {
        await open();
        await page.locator('#architecture-tab').click();
        await page.getByRole('button', {name: 'What changed?'}).click();
        const baseline = page.getByLabel('Baseline');
        const result = page.locator('#snapshotComparisonResult');
        const compare = page.getByRole('button', {name: 'Compare snapshots'});
        assert.deepEqual(await baseline.locator('option').evaluateAll(elements => elements.map(option => option.value)), ['', 'second', 'first']);
        const olderExchange = holdComparison('first');
        const laterExchange = holdComparison('second');
        await baseline.selectOption('first');
        await compare.click();
        assert.deepEqual(await olderExchange.request.promise, {newer: 'selected', workspace: 'team'});
        await baseline.selectOption('second');
        await compare.click();
        assert.deepEqual(await laterExchange.request.promise, {newer: 'selected', workspace: 'team'});
        const firstResponse = page.waitForResponse(response => new URL(response.url()).searchParams.get('older') === 'first');
        olderExchange.response.resolve(comparison('first', 'STALE-ELEMENT'));
        await firstResponse;
        laterExchange.response.resolve(comparison('second', 'CHANGED-ELEMENT'));
        await result.getByText('CHANGED-ELEMENT', {exact: true}).waitFor();
        assert.doesNotMatch(await result.innerText(), /STALE-ELEMENT/);
        assert.match(await result.innerText(), /CP-3 → AP-1 · USES/);
        assert.match(await result.innerText(), /Unknown → 0%/);
        assert.match(await result.innerText(), /Taxonomy\s+Changed/);
        assert.match(await result.innerText(), /incomplete evidence/);
        const contextExchange = holdComparison('second');
        await compare.click();
        await contextExchange.request.promise;
        const canceled = page.waitForEvent('requestfailed', {
            predicate: request => new URL(request.url()).searchParams.get('older') === 'second'
        });
        await page.evaluate(() => TaxonomyAppChrome.updateContext({requirement: {id: 100}}));
        contextExchange.response.resolve(comparison('second', 'WRONG-CONTEXT-ELEMENT'));
        await canceled;
        assert.equal(await page.locator('#savedEvidenceQuestions').isVisible(), false);
        assert.equal(await result.count(), 0);
    } finally { await cleanup(); }
});

test('persisted return reacquires the selected snapshot, preserves the version draft and fences prior comparisons', async () => {
    const {page, open, reads, holdComparison, cleanup} = await fixture(1200);
    try {
        await open(detailPath + sourceQuery + '&snapshot=second');
        await page.locator('#architecture-tab').click();
        await page.getByRole('button', {name: 'What changed?'}).click();
        await page.getByLabel('Saved element').selectOption('CP-7');
        await page.locator('#versionText').evaluate(field => {
            field.value = 'Unsubmitted version';
            field.dispatchEvent(new Event('input', {bubbles: true}));
        });
        const exchange = holdComparison('first');
        await page.getByLabel('Baseline').selectOption('first');
        await page.getByRole('button', {name: 'Compare snapshots'}).click();
        await exchange.request.promise;
        const gate = deferred();
        const refreshing = page.waitForRequest(request => new URL(request.url()).pathname === base + requirementApi + '/snapshots');
        await page.route('**/requirements/12/snapshots*', async route => {
            await gate.promise; await route.fallback();
        });
        await page.evaluate(() => {
            window.dispatchEvent(new PageTransitionEvent('pagehide', {persisted:true}));
            window.dispatchEvent(new PageTransitionEvent('pageshow', {persisted:true}));
        });
        try {
            assert.equal(await page.locator('#savedEvidenceQuestions').isVisible(), false);
        } finally { gate.resolve(); }
        await refreshing;
        const questions = page.locator('#savedEvidenceQuestions');
        await questions.waitFor();
        assert.equal(await questions.getByLabel('Saved element').inputValue(), 'CP-7');
        await questions.getByRole('button', {name: 'Which assessments are open?'}).click();
        assert.equal(await questions.getByRole('button', {name: 'Which assessments are open?'}).getAttribute('aria-pressed'), 'true');
        exchange.response.resolve({...comparison('first', 'PRE-DEPARTURE'), newerSnapshotId:'second'});
        assert.equal(await page.locator('#versionText').inputValue(), 'Unsubmitted version');
        assert.deepEqual(reads, ['second', 'second']);
        assert.equal(await page.getByText('PRE-DEPARTURE').count(), 0);
        await page.evaluate(() => TaxonomyRequirementDetail.whenReady());
    } finally { await cleanup(); }
});

test('a persisted return rejects a snapshot removed from the freshly authorized list', async () => {
    const {page, open, reads, cleanup} = await fixture(1200);
    try {
        await open(detailPath + sourceQuery + '&snapshot=second');
        await page.locator('#architecture-tab').click();
        await page.getByLabel('Saved element').selectOption('CP-7');
        await page.route('**/requirements/12/snapshots*', route => route.fulfill({json: [first]}));
        await page.evaluate(() => {
            window.dispatchEvent(new PageTransitionEvent('pagehide', {persisted:true}));
            window.dispatchEvent(new PageTransitionEvent('pageshow', {persisted:true}));
        });
        await page.locator('#detailError').waitFor();
        assert.equal(await page.locator('#savedEvidenceQuestions').isVisible(), false);
        assert.deepEqual(reads, ['second']);
        await page.locator('#analyses-tab').click();
        await page.locator('[data-snapshot-id=first]').click();
        await page.locator('#architecture-tab').click();
        await page.getByLabel('Saved element').selectOption('CP-7');
        assert.equal(await page.locator('#affectedRequirements').getAttribute('href'), null);
        assert.deepEqual(reads, ['second', 'first']);
    } finally { await cleanup(); }
});

test('a repository change removes completed diff evidence and revokes the scoped Graph href', async () => {
    const {page, open, holdComparison, cleanup} = await fixture(1200);
    try {
        await open();
        await page.locator('#architecture-tab').click();
        await page.getByLabel('Saved element').selectOption('CP-7');
        const questions = page.locator('#savedEvidenceQuestions');
        const graph = questions.getByRole('link', {name: 'Find affected requirements'});
        assert.match(await graph.getAttribute('href'), /graphNode=CP-7/);
        await page.getByRole('button', {name: 'What changed?'}).click();
        const exchange = holdComparison('first');
        await page.getByLabel('Baseline').selectOption('first');
        await page.getByRole('button', {name: 'Compare snapshots'}).click();
        exchange.response.resolve(comparison('first', 'OLD-CONTEXT-ELEMENT'));
        await questions.getByText('OLD-CONTEXT-ELEMENT', {exact: true}).waitFor();
        const retainedHref = await graph.evaluate(link => {
            TaxonomyArchitectureWorkflow.replaceScope({...TaxonomyArchitectureWorkflow.getScope(), repositoryId: 'other'});
            document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed'));
            return link.getAttribute('href');
        });
        assert.equal(retainedHref, null);
        assert.equal(await questions.isVisible(), false);
        assert.equal(await questions.getByText('OLD-CONTEXT-ELEMENT', {exact: true}).count(), 0);
    } finally { await cleanup(); }
});

for (const [locale, question, compareLabel, unchanged, basisHeading, changedBasis] of [
    ['en', 'What changed?', 'Compare snapshots', /No recorded element, relationship or assessment changes/,
        'Changes to the analysis basis', /Taxonomy\s+Changed/],
    ['de', 'Was hat sich geändert?', 'Snapshots vergleichen', /Keine gespeicherten Änderungen an Elementen, Beziehungen oder Bewertungen/,
        'Änderungen der Analysegrundlage', /Taxonomie\s+Geändert/]
]) {
    test(`a basis-only comparison retains its change in ${locale}`, async () => {
        const {page, open, holdComparison, cleanup} = await fixture(1200);
        try {
            await open(detailPath + sourceQuery.replace('lang=en', 'lang=' + locale));
            await page.locator('#architecture-tab').click();
            await page.getByRole('button', {name: question}).click();
            const exchange = holdComparison('first');
            await page.getByLabel('Baseline').selectOption('first');
            await page.getByRole('button', {name: compareLabel}).click();
            exchange.response.resolve({olderSnapshotId: 'first', newerSnapshotId: 'selected',
                addedElements: [], removedElements: [], addedRelations: [], removedRelations: [], scoreChanges: {},
                taxonomyFingerprintChanged: true, promptFingerprintChanged: false, providerChanged: false});
            const result = page.locator('#snapshotComparisonResult');
            await result.getByRole('heading', {name: basisHeading}).waitFor();
            const text = await result.innerText();
            assert.match(text, changedBasis);
            assert.match(text, unchanged);
        } finally { await cleanup(); }
    });
}

for (const [locale, width] of [['de', 390], ['en', 1366]]) {
    test(locale + ' saved architecture questions retain their source, answers and next action', async () => {
        const {page, open, writes, cleanup} = await fixture(width, {mayChange:true});
        try {
            const gaps = Array.from({length:5}, (_, i) => 'Passage ' + (i + 1) + ': Who owns record ' + (i + 1) + '?');
            const proposal = {id:'design', baseline:{sourceVersionId:22, snapshotId:selected.id, originalText:'Original',
                frozenContext:{questionSource:'ARCHITECTURE_REVIEW'}}, currentRevision:{
                    number:1, text:'Original', statements:[], answers:[], validation:{findings:[]},
                    questions:gaps.map((wording, i) => ({id:'q'+i, wording, state:'OPEN', discoveries:[{
                        nodeIds:[], edgeIds:[], sourceSpans:[{exactText:'Record '+(i+1)}]}],
                        affectedStatementIds:[], answerSchema:{kind:'TEXT'}}))}};
            const rev = proposal.currentRevision, submissions = [];
            await page.route('**/snapshots/selected*', route => route.fulfill({json:{summary:selected,
                elementMappings:[], relationMappings:[], analysis:{functionalDesign:{gaps}}}}));
            await page.route('**/reformulations**', route => {
                const req = route.request(), path = new URL(req.url()).pathname;
                if (req.method() === 'GET') return route.fulfill({json:path.endsWith('/status')
                    ? {proposal:{id:'design', sourceVersionId:22, snapshotId:selected.id, currentRevision:rev.number}, runs:[]}
                    : []});
                const body = req.postDataJSON();
                submissions.push({path, body, revision:req.headers()['if-match']});
                if (path.endsWith('/answers')) {
                    rev.number++;
                    rev.answers.push({...body, id:'decision', state:'ANSWERED'});
                    rev.questions[0].state='ANSWERED';
                    rev.impact = {sectionIds:['section'], statementIds:[], boundaryEdgeIds:[]};
                }
                return route.fulfill({json:proposal});
            });
            await open(detailPath + sourceQuery.replace('lang=en', 'lang='+locale) + '&snapshot=selected&clarify=architecture#reformulationOffers');
            await page.evaluate(() => TaxonomyRequirementDetail.whenReady());
            const fragment = await readFile(path.join(resources, 'templates/fragments/requirement-reformulation.html'), 'utf8');
            await page.evaluate(html => document.body.append(new DOMParser().parseFromString(html, 'text/html')
                .getElementById('reformulationOffers')), fragment);
            await page.addStyleTag({path:path.join(resources, 'static/css/requirement-reformulation.css')});
            for (const script of ['core/taxonomy-requirement-evidence.js', 'portfolio/requirement-reformulation.js'])
                await page.addScriptTag({path:path.join(resources, 'static/js', script)});
            await page.locator('#reformulationOffers[aria-busy=false]').waitFor();
            const action = page.locator('#architectureClarification');
            assert.equal(await action.isVisible(), true);
            assert.deepEqual(submissions, [], 'following the saved link must never create a proposal');
            await page.locator('#reformulationSnapshot').selectOption(first.id);
            assert.equal(await action.isVisible(), false);
            await page.locator('#reformulationSnapshot').selectOption(selected.id);
            assert.equal(await action.isVisible(), true);
            await page.locator('[data-snapshot-id=first]').click();
            await page.locator('[data-snapshot-id=first][aria-current=true]').waitFor();
            assert.equal(await action.isVisible(), false);
            assert.equal(await page.locator('#snapshotClarification').isVisible(), true);
            await page.locator('[data-snapshot-id=selected]').click();
            await page.locator('#snapshotArchitectureClarification').waitFor();
            assert.equal(await page.locator('#snapshotClarification').count(), 0);
            assert.equal(await action.isVisible(), true);
            await action.press('Enter');
            const questions = page.locator('.reformulation-question');
            await page.locator('[data-panel=questions]:focus').waitFor();
            assert.match(await page.locator('[data-panel=questions] > p').innerText(), /Übernahme prüfen|review adoption/);
            assert.deepEqual(submissions.map(row => row.body), [{snapshotId:'selected',sourceVersionId:22,includeArchitectureQuestions:true}]);
            assert.deepEqual(await questions.locator('h4').allInnerTexts(), gaps);
            await questions.first().locator('details summary').first().click();
            assert.equal(await questions.first().locator('pre').innerText(), 'Record 1');
            await questions.first().locator('textarea').fill('Case worker');
            await questions.first().getByRole('button', {name:locale==='de'?'Antwort speichern':'Save answer'}).click();
            const run = page.locator('#reformulationStartRun');
            await page.locator('#question-q0:focus').waitFor();
            await page.locator('#reformulationStartRun:enabled').waitFor();
            assert.match(await run.innerText(), /Betroffene Abschnitte|Reword affected sections/);
            assert.equal(await questions.first().locator('textarea').inputValue(), 'Case worker');
            assert.match(await page.locator('#reformulationStatus').innerText(), /Gespeichert|Saved/);
            assert.equal(await page.locator('#reformulationOffers').evaluate(e => e.scrollWidth <= e.clientWidth), true);
            await Promise.all([page.waitForResponse(r => r.url().includes('/status')), run.click()]);
            assert.equal(submissions.length, 3);
            assert.equal(submissions[1].revision, '"1"');
            assert.equal(submissions[1].body.questionId, 'q0');
            assert.match(submissions[2].path, /\/design\/synthesis-runs$/);
            assert.equal(submissions[2].revision, '"2"');
            assert.deepEqual(writes, []);
        } finally { await cleanup(); }
    });
}
