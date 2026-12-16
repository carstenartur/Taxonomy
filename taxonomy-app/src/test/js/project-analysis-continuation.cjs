const canonicalFixture = require('../../../../.github/scripts/canonical-api-fixture.cjs');
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = name => readFileSync(path.resolve(__dirname, '../../main/resources/static/js', name), 'utf8');
const tick = () => new Promise(resolve => setImmediate(resolve));

function dom() {
    const nodes = new Map();
    function element(tag = 'div', id) {
        const classes = new Set(), listeners = new Map();
        const node = {tagName: tag, children: [], dataset: {}, attributes: {}, style: {}, disabled: false,
            textContent: '', innerHTML: '', value: '',
            classList: {add: c => classes.add(c), remove: c => classes.delete(c), contains: c => classes.has(c),
                toggle(c, on) { if (on === undefined ? !classes.has(c) : on) classes.add(c); else classes.delete(c); }},
            setAttribute(key, value) {this.attributes[key] = String(value);},
            removeAttribute(key) {delete this.attributes[key];},
            appendChild(child) {this.children.push(child); return child;},
            replaceChildren(...children) {this.children = children;},
            addEventListener(name, fn) {listeners.set(name, fn);},
            fire(name) {return listeners.get(name)?.({target: this});},
            click() {return this.disabled ? Promise.resolve() : listeners.get('click')?.({target: this});},
            focus() {},
            querySelectorAll(selector) {
                return this.children.flatMap(child => [ ...(child.tagName === selector ? [child] : []), ...child.querySelectorAll(selector) ]);
            }
        };
        if (id) {node.id = id; nodes.set(id, node);}
        return node;
    }
    const document = {readyState: 'complete', documentElement: {lang: 'de'},
        getElementById: id => nodes.get(id), createElement: element,
        addEventListener() {}, querySelectorAll: () => [], querySelector: () => null};
    return {nodes, element, document};
}

function operation(status = 'PARTIAL') {
    return {operationId: 'saved-operation', status, provider: 'CUSTOM_OPENAI', verificationPasses: 2, completedPasses: 2,
        selectedSnapshotId: 'snapshot-old-1', message: 'Partial result',
        jobs: [1, 2].map(n => ({id: 'pass-' + n, projectId: 41, status: 'PARTIAL', items: [
            {id: n + 10, status: 'PARTIAL', snapshotId: 'snapshot-old-' + n, requirementId: 7, attempt: 1}
        ]}))};
}

async function uiFixture(options = {}) {
    const d = dom(), requests = [], timers = [], redirects = [];
    const language = options.language || 'de';
    d.document.documentElement.lang = language;
    for (const id of ['requirementCopilotCard', 'copilotRun', 'copilotRunSpinner', 'copilotCancel', 'copilotResume', 'copilotProfile',
        'copilotForce', 'copilotError', 'copilotPolicy', 'copilotOperation', 'copilotOperationStatus',
        'copilotOperationPhase', 'copilotOperationMessage', 'copilotResultActions', 'copilotSelectedSnapshot',
        'copilotOpenResult', 'copilotContinuationActions', 'copilotRecovery', 'requirementLive']) d.element('div', id);
    d.nodes.get('copilotResume').disabled = true;
    d.nodes.get('copilotRecovery').open = false;
    let current = operation(options.restoredStatus || 'PARTIAL');
    if (options.noSelectedSnapshot) current.selectedSnapshotId = null;
    const window = {location: {pathname: '/projects/41/requirements/7', search: '?lang=' + language,
        href: 'http://localhost/projects/41/requirements/7?lang=' + language, replace: url => redirects.push(String(url))},
        TaxonomyUtils: {escapeHtml: value => String(value)},
        setTimeout: (fn, ms) => {timers.push({fn, ms}); return timers.length;},
        TaxonomyCopilotApi: {
            status: async () => ({manualCopilotReady: options.manualCopilotReady !== false}), latest: async () => current,
            get: async () => {requests.push({method: 'status'}); return current;},
            resume: async (project, id) => {
                requests.push({method: 'POST', action: 'resume', project, id});
                if (options.abortedResumeResponse) {const error = new Error('Superseded context'); error.code = 'ABORTED'; throw error;}
                if (options.lostResumeResponse) throw new Error('Connection lost after resume');
                return current;
            }
        },
        TaxonomyPortfolioApi: {
            getAccount: async () => options.account || {architectureMutationAllowed: true, analysisExecutionAllowed: true},
            getAnalysisContinuation: async (project, job, item) => {
                requests.push({method: 'GET', project, job, item});
                return {available: !options.fundingReason && !options.memoryPressure && options.unavailable !== job, reason: options.fundingReason || (options.memoryPressure
                    ? 'MEMORY_PRESSURE: start a new project analysis when sufficient memory is available'
                    : 'A failed provider attempt needs its own recovery decision'),
                    snapshotId: 'snapshot-old-' + (item - 10), continuationVersion: 100 + item, continuationId: job, state: 'STOPPED'};
            },
            continueAnalysis: async (project, job, item, decision) => {
                requests.push({method: 'POST', project, job, item, snapshotId: decision.snapshotId, revision: decision.continuationVersion});
                if (options.rejectedPost) {
                    current = operation(options.observedStatus);
                    current.selectedSnapshotId = 'snapshot-completed';
                    throw new Error('Continuation rejected');
                }
                if (options.terminalResponse) {
                    current = operation(options.terminalResponse);
                    current.selectedSnapshotId = 'snapshot-completed';
                    throw new Error('Connection lost after completion');
                }
                current = operation(options.lostResponse ? 'PENDING' : 'PARTIAL');
                current.jobs[0].status = current.jobs[0].items[0].status = options.lostResponse ? 'PENDING' : 'SUCCESS';
                if (!options.lostResponse) {
                    current.jobs[0].items[0].snapshotId = 'snapshot-new-1';
                    current.selectedSnapshotId = 'snapshot-new-1';
                }
                if (options.lostResponse) throw new Error('Connection lost after admission');
                return current.jobs[0];
            }
        }
    };
    vm.runInNewContext(source('portfolio/requirement-copilot.js'), {window, document: d.document, URL, URLSearchParams});
    await tick(); await tick();
    return {...d, requests, timers, redirects, window,
        openRecovery: () => {d.nodes.get('copilotRecovery').open = true; return d.nodes.get('copilotRecovery').fire('toggle');},
        buttons: () => d.nodes.get('copilotContinuationActions').querySelectorAll('button')};
}

test('reading a restored partial operation offers only server-authorized explicit pass actions', async () => {
    const f = await uiFixture({unavailable: 'pass-2'});
    assert.equal(f.buttons().length, 2);
    assert.equal(f.buttons()[0].disabled, false);
    assert.equal(f.buttons()[1].disabled, true);
    assert.match(f.buttons()[0].textContent, /Fortsetzen.*Prüfdurchlauf 1/);
    assert.ok(f.nodes.get('copilotContinuationActions').children.some(child =>
        /offene fachliche Fragen bleiben offen/i.test(child.textContent)
        && /verbleibende Gesamtbudget/.test(child.textContent)
        && /im selben Vorgang/.test(child.textContent)));
    assert.deepEqual(f.requests.map(r => r.method), ['GET', 'GET']);
    assert.equal(f.redirects.length, 0);
    assert.match(f.nodes.get('copilotOpenResult').href, /snapshot=snapshot-old-1/);
});

test('memory-stopped passes show the server decision without budget continuation guidance', async () => {
    const f = await uiFixture({memoryPressure: true});
    assert.ok(f.buttons().every(button => button.disabled));
    assert.ok(f.nodes.get('copilotContinuationActions').querySelectorAll('span')
        .every(reason => reason.textContent.startsWith('MEMORY_PRESSURE:')));
    assert.ok(!f.nodes.get('copilotContinuationActions').children.some(child => /Gesamtbudget/.test(child.textContent)));
    assert.deepEqual(f.requests.map(request => request.method), ['GET', 'GET']);
});

for (const [language, reason] of [
    ['de', 'TOTAL_CALL_BUDGET: 48/48 Relationsprüfungen verbraucht. Für die Fortsetzung muss das Gesamtbudget in den Servereinstellungen erhöht werden.'],
    ['en', 'TOTAL_CALL_BUDGET: 48/48 relation evaluations spent. Increase the total budget in Server settings to continue.'],
    ['de', 'CALL_BUDGET: Das Startbudget erlaubt 0 Relationsprüfungen. Erhöhen Sie das Startbudget in den Servereinstellungen, um fortzusetzen.'],
    ['en', 'CALL_BUDGET: The initial budget allows 0 relation evaluations. Increase the initial budget in Server settings to continue.']
]) {
    test(`${language} ${reason.split(':')[0]} project budget displays the server decision without offering a new cycle`, async () => {
        const f = await uiFixture({language, fundingReason: reason});
        assert.equal(f.buttons().length, 2);
        assert.ok(f.buttons().every(button => button.disabled));
        const explanations = f.nodes.get('copilotContinuationActions').querySelectorAll('span');
        assert.equal(explanations.length, 2);
        assert.ok(explanations.every(span => span.textContent === reason));
        await f.buttons()[0].click();
        assert.deepEqual(f.requests.map(request => request.method), ['GET', 'GET']);
    });
}

test('restoring and polling an unfinished operation never resumes it until an explicit authorized click', async () => {
    const f = await uiFixture({restoredStatus: 'PENDING'});
    assert.deepEqual(f.requests, []);
    const resume = f.nodes.get('copilotResume');
    assert.equal(resume.disabled, true, 'Recovery must be deliberately opened before a resume command');
    await f.openRecovery();
    assert.equal(resume.disabled, false);
    assert.equal(resume.classList.contains('d-none'), false);
    f.timers.shift().fn(); await tick();
    assert.deepEqual(f.requests.map(request => request.method), ['status']);

    await resume.click(); await tick();
    assert.deepEqual(f.requests.filter(request => request.method === 'POST'), [
        {method: 'POST', action: 'resume', project: 41, id: 'saved-operation'}
    ]);
});

for (const [name, account] of [
    ['a viewer', {architectureMutationAllowed: false, analysisExecutionAllowed: false}],
    ['an analyst without business write access', {architectureMutationAllowed: false, analysisExecutionAllowed: true}],
    ['an architect without analysis execution access', {architectureMutationAllowed: true, analysisExecutionAllowed: false}]
]) {
    test(`restored operations keep resume disabled for ${name}`, async () => {
        const f = await uiFixture({restoredStatus: 'PENDING', account});
        await f.openRecovery();
        assert.equal(f.nodes.get('copilotResume').disabled, true);
        assert.equal(f.nodes.get('copilotRun').disabled, true);
        assert.equal(f.nodes.get('copilotCancel').disabled, !account.analysisExecutionAllowed);
        await f.nodes.get('copilotResume').click();
        f.timers.shift().fn(); await tick();
        assert.equal(f.requests.filter(request => request.method === 'POST').length, 0);
    });
    test(`a completed operation keeps new runs disabled for ${name}`, async () => {
        const f = await uiFixture({restoredStatus: 'SUCCESS', account});
        await f.openRecovery();
        assert.equal(f.nodes.get('copilotRun').disabled, true);
        assert.equal(f.nodes.get('copilotResume').disabled, true);
        await f.nodes.get('copilotResume').click();
        assert.equal(f.requests.filter(request => request.method === 'POST').length, 0);
    });
}

test('explicit resume remains available for interrupted terminal processing after the current manual policy changes', async () => {
    const f = await uiFixture({restoredStatus: 'SUCCESS', manualCopilotReady: false, noSelectedSnapshot: true});
    await f.openRecovery();
    assert.equal(f.nodes.get('copilotRun').disabled, true);
    assert.equal(f.nodes.get('copilotResume').disabled, false);
    await f.nodes.get('copilotResume').click(); await tick();
    assert.equal(f.requests.filter(request => request.action === 'resume').length, 1);
});

test('cancelled operations cannot be explicitly resumed', async () => {
    const f = await uiFixture({restoredStatus: 'CANCELLED'});
    assert.equal(f.nodes.get('copilotResume').disabled, true);
    await f.nodes.get('copilotResume').click();
    assert.equal(f.requests.filter(request => request.method === 'POST').length, 0);
});

test('a viewer can inspect retained partial evidence without an enabled model continuation action', async () => {
    const f = await uiFixture({account: {architectureMutationAllowed: false, analysisExecutionAllowed: false}});
    assert.equal(f.buttons().length, 2);
    assert.equal(f.buttons().every(button => button.disabled), true);
    await f.buttons()[0].click();
    assert.equal(f.requests.filter(request => request.method === 'POST').length, 0);
    assert.match(f.nodes.get('copilotOpenResult').href, /snapshot=snapshot-old-1/);
});

test('an uncertain resume response only observes the operation and never repeats the POST', async () => {
    const f = await uiFixture({restoredStatus: 'PENDING', lostResumeResponse: true});
    await f.openRecovery();
    await f.nodes.get('copilotResume').click(); await tick();
    for (let attempt = 0; attempt < 3; attempt++) {
        f.timers.shift()?.fn(); await tick();
    }
    assert.equal(f.requests.filter(request => request.method === 'POST').length, 1);
    assert.equal(f.requests.some(request => request.method === 'status'), true);
});

test('the Copilot API resumes the persisted operation with CSRF protection and no replacement run settings', async () => {
    const requests = [], window = {};
    const document = {querySelector(selector) {return selector.includes('_csrf_header') ? {content: 'X-CSRF-TEST'} : {content: 'token'};}};
    const context = {window, document,
        fetch: async (url, options) => {requests.push({url, options}); return {ok: true, status: 202, json: async () => ({operationId: 'saved/operation'})};}};
    canonicalFixture.install(context, ['api/copilot-api.js']);
    await window.TaxonomyCopilotApi.resume(41, 'saved/operation');
    assert.equal(requests[0].url, '/api/projects/41/copilot-operations/saved%2Foperation/resume');
    assert.equal(requests[0].options.method, 'POST');
    assert.equal(new Headers(requests[0].options.headers).get('X-CSRF-TEST'), 'token');
    assert.deepEqual(JSON.parse(requests[0].options.body), {});
});

test('one click continues that pass and refreshes status and selected snapshot without creating a verification pass', async () => {
    const f = await uiFixture();
    await f.buttons()[0].click(); await tick();
    assert.deepEqual(f.requests.filter(r => r.method === 'POST'), [
        {method: 'POST', project: 41, job: 'pass-1', item: 11, snapshotId: 'snapshot-old-1', revision: 111},
        {method: 'POST', action: 'resume', project: 41, id: 'saved-operation'}
    ]);
    assert.equal(f.buttons().length, 1);
    assert.equal(f.buttons()[0].dataset.jobId, 'pass-2');
    assert.match(f.nodes.get('copilotOpenResult').href, /snapshot=snapshot-new-1/);
    assert.equal(f.nodes.get('copilotOperation').attributes['data-operation-status'], 'PARTIAL');
    assert.equal(f.timers.length, 0, 'partial result remains visible instead of forcing navigation');
    assert.equal(f.redirects.length, 0);
});

for (const language of ['en', 'de']) {
    test(`${language}: accepted pass continuation explicitly admits finalization of the same retained operation`, async () => {
        const f = await uiFixture({language});
        assert.equal(f.requests.filter(request => request.method === 'POST').length, 0);
        await f.buttons()[0].click(); await tick();
        assert.deepEqual(f.requests.filter(request => request.method === 'POST').map(request => request.action || 'continue'),
            ['continue', 'resume']);
        assert.deepEqual(f.requests.find(request => request.action === 'resume'),
            {method: 'POST', action: 'resume', project: 41, id: 'saved-operation'});
        assert.equal(f.requests.some(request => request.action === 'start'), false);
    });
}

test('analysis-only pass continuation keeps business finalization unavailable', async () => {
    const f = await uiFixture({account: {architectureMutationAllowed: false, analysisExecutionAllowed: true}});
    await f.buttons()[0].click(); await tick();
    assert.equal(f.requests.filter(request => request.method === 'POST').length, 1);
    assert.equal(f.requests.some(request => request.action === 'resume'), false);
    assert.equal(f.nodes.get('copilotResume').disabled, true);
    assert.match(f.nodes.get('copilotOpenResult').href, /snapshot=snapshot-new-1/);
});

test('uncertain finalization admission observes the accepted pass without replaying either command', async () => {
    const f = await uiFixture({lostResumeResponse: true});
    await f.buttons()[0].click(); await tick();
    assert.equal(f.requests.filter(request => request.method === 'POST').length, 2);
    assert.equal(f.requests.filter(request => request.action === 'resume').length, 1);
    assert.equal(f.requests.filter(request => request.method === 'status').length, 1);
    assert.equal(f.nodes.get('copilotError').textContent, 'Connection lost after resume');
    assert.equal(f.nodes.get('copilotOperation').attributes['data-operation-status'], 'PARTIAL');
});

test('an uncertain continuation HTTP response causes observation, never an automatic second POST', async () => {
    const f = await uiFixture({lostResponse: true});
    await f.buttons()[0].click(); await tick();
    assert.equal(f.requests.filter(r => r.method === 'POST').length, 1);
    assert.equal(f.nodes.get('copilotOperation').attributes['data-operation-status'], 'PENDING');
    assert.equal(f.buttons().length, 0);
    f.timers.shift().fn(); await tick();
    assert.equal(f.requests.filter(r => r.method === 'POST').length, 1);
    assert.equal(f.requests.filter(r => r.method === 'status').length, 2);
});

for (const failure of ['rejected POST', 'lost response']) {
    for (const status of ['PARTIAL', 'SUCCESS', 'FAILED', 'CANCELLED']) {
        test(`copilot observes ${status} after ${failure} and restores terminal controls without another POST`, async () => {
            // Either failure can observe a terminal operation changed by the server
            // before the status read; the observation remains authoritative.
            const f = await uiFixture(failure === 'rejected POST'
                ? {rejectedPost: true, observedStatus: status} : {terminalResponse: status});
            await f.buttons()[0].click(); await tick();
            assert.equal(f.requests.filter(r => r.method === 'POST').length, 1);
            assert.equal(f.requests.filter(r => r.method === 'status').length, 1);
            assert.equal(f.nodes.get('copilotOperation').attributes['data-operation-status'], status);
            for (const id of ['copilotRun', 'copilotProfile', 'copilotForce']) {
                assert.equal(f.nodes.get(id).disabled, false, id + ' must recover');
            }
            assert.equal(f.nodes.get('copilotRun').attributes['aria-busy'], 'false');
            assert.equal(f.nodes.get('copilotRunSpinner').classList.contains('d-none'), true);
            assert.equal(f.nodes.get('copilotCancel').disabled, true);
            assert.equal(f.timers.length, status === 'SUCCESS' ? 1 : 0);
            if (status === 'SUCCESS') {
                assert.equal(f.timers[0].ms, 600, 'The normal completion action must run, not polling');
                f.timers.shift().fn();
                assert.match(f.redirects[0], /snapshot=snapshot-completed/);
            }
            assert.equal(f.requests.filter(r => r.method === 'POST').length, 1);
        });
    }
}

test('the API client sends only the selected immutable snapshot and revision with CSRF protection', async () => {
    const requests = [], window = {location: {pathname: '/projects'}};
    const document = {querySelector(selector) {return selector.includes('_csrf_header') ? {content: 'X-CSRF-TEST'} : {content: 'token'};}};
    const context = {window, document, URL, URLSearchParams,
        fetch: async (url, options) => {requests.push({url, options}); return {ok: true, status: 202, json: async () => ({id: 'job'})};}};
    canonicalFixture.install(context, ['api/portfolio-api.js']);
    await window.TaxonomyPortfolioApi.getAnalysisContinuation(41, 'job', 7);
    await window.TaxonomyPortfolioApi.continueAnalysis(41, 'job', 7,
        {snapshotId: 'snapshot', continuationVersion: 123, available: true, maxCalls: 999, verificationPasses: 10});
    assert.equal(requests[0].url, '/api/projects/41/analysis-jobs/job/items/7/continuation');
    assert.equal(requests[1].url, '/api/projects/41/analysis-jobs/job/items/7/continue');
    assert.equal(requests[1].options.method, 'POST');
    assert.equal(new Headers(requests[1].options.headers).get('X-CSRF-TEST'), 'token');
    assert.deepEqual(JSON.parse(requests[1].options.body), {snapshotId: 'snapshot', continuationVersion: 123});
});

function productionSection(text, start, end) {
    const first = text.indexOf(start), last = text.indexOf(end, first + start.length);
    assert.ok(first >= 0 && last > first, 'The production browser section must still exist: ' + start);
    return text.slice(first, last);
}

for (const [name, selectedProject, disabled, expectedRefreshes] of [
    ['no selected project', null, false, 0],
    ['a different selected project', '42', false, 0],
    ['the matching selected project', '41', false, 1],
    ['a disabled refresh button', '41', true, 0]
]) {
    test(`terminal portfolio job refresh respects ${name}`, () => {
        const d = dom(), refresh = d.element('button', 'refreshPortfolioBtn');
        d.element('section', 'projectWorkspace').dataset.projectId = selectedProject || '';
        let refreshes = 0;
        refresh.disabled = disabled;
        refresh.addEventListener('click', () => {refreshes++;});
        const window = {localStorage: {getItem() {
            assert.fail('A background refresh must use the hydrated page selection, not a persisted preference');
        }}};
        const context = vm.createContext({window, document: d.document});
        vm.runInContext(productionSection(source('portfolio/taxonomy-portfolio-async.js'),
            '    function refreshCurrentProject(', '    function installGuidedReviewHandlers('), context);

        context.refreshCurrentProject(41);

        assert.equal(refreshes, expectedRefreshes);
    });
}

function portfolioContinuationFixture(postResponse, observedResponse) {
    const d = dom(), requests = [], scheduled = [], errors = [];
    const error = d.element('div', 'portfolioError');
    error.classList.add('d-none');
    Object.defineProperty(error, 'textContent', {
        get() {return errors.at(-1) || '';}, set(value) {errors.push(String(value));}
    });
    d.element('div', 'portfolioAlert');
    const jobUrl = 'http://localhost/api/projects/41/analysis-jobs/saved-job';
    const oldJob = {id: 'saved-job', projectId: 41, status: 'PARTIAL', items: [
        {id: 7, requirementId: 9, requirementVersionId: 13, status: 'PARTIAL', attempt: 1, snapshotId: 'old-snapshot'}
    ]};
    const jobs = new Map([[jobUrl, {url: jobUrl, projectId: 41, expanded: true, job: oldJob}]]);
    const decision = {available: true, snapshotId: 'old-snapshot', continuationVersion: 23};
    const button = {disabled: false, dataset: {decisionKey: 'saved-decision', itemId: '7'}};
    const article = {dataset: {jobUrl}};
    const event = {target: {closest(selector) {
        return selector === '.portfolio-job' ? article : selector === '.job-continue' ? button : null;
    }}};
    const continuedJob = { ...oldJob, status: 'PENDING', items: [{ ...oldJob.items[0], status: 'PENDING', attempt: 2 }] };
    const jsonResponse = (value, status = 200) => new Response(JSON.stringify(value), {
        status, headers: {'Content-Type': 'application/json'}
    });
    const failedBody = () => new Response(new ReadableStream({start(controller) {
        controller.error(new TypeError('The accepted response body was interrupted'));
    }}), {status: 202, headers: {'Content-Type': 'application/json'}});
    const fetch = async (url, options) => {
        requests.push({url, method: options.method || 'GET', body: options.body});
        if (options.method === 'POST') {
            assert.equal(url, '/api/projects/41/analysis-jobs/saved-job/items/7/continue?workspaceId=');
            return postResponse({continuedJob, jsonResponse, failedBody});
        }
        assert.equal(url, '/api/projects/41/analysis-jobs/saved-job?workspaceId=');
        return observedResponse ? observedResponse({continuedJob, jsonResponse, failedBody}) : jsonResponse(continuedJob);
    };
    const window = {location: {pathname: '/projects', href: 'http://localhost/projects', origin: 'http://localhost'}};
    const context = vm.createContext({window, document: d.document, fetch, URL, URLSearchParams,
        jobs, event, pageActive: true, locale: 'en', applicationBasePath: '',
        terminalStatuses: new Set(['SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED']),
        continuationDecisions: new Map([['saved-decision', {decision}]]),
        // Isolate card layout and storage, while retaining the actual registry, API,
        // click handler and visible error writer. No continuation API is mocked.
        trimHistory() {}, persistJobs() {}, renderJobs() {},
        schedulePoll(url) {scheduled.push(url);}
    });
    canonicalFixture.install(context);
    vm.runInContext(source('api/portfolio-api.js'), context);
    const portfolio = source('portfolio/taxonomy-portfolio-async.js');
    vm.runInContext([
        productionSection(portfolio, '    const messages = ', '    restoreJobs();'),
        productionSection(portfolio, '    function m(key)', '    function installFetchAdapter()'),
        productionSection(portfolio, '    function registerJob(', '    function restoreJobs()'),
        productionSection(portfolio, '    function durableJobOptions(', '    async function loadAccountCapabilities('),
        productionSection(portfolio, '    async function onJobAction(', '    function renderItemContinuation('),
        productionSection(portfolio, '    function showError(', '    function currentProjectId()')
    ].join('\n'), context);
    return {requests, scheduled, errors, button, oldJob, continuedJob,
        error, job: () => jobs.get(jobUrl).job,
        click: () => vm.runInContext('onJobAction(event)', context)};
}

function renderJobCard(job, {projectId = job.projectId, expanded = false} = {}) {
    const d = dom(), portfolio = source('portfolio/taxonomy-portfolio-async.js');
    const details = d.element();
    const document = {...d.document, createElement(tag) {
        const node = d.element(tag);
        if (tag === 'article') node.querySelector = selector => selector === '.job-details' ? details : null;
        return node;
    }};
    const context = vm.createContext({document, locale: 'de', Date,
        terminalStatuses: new Set(['SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED']), pendingRetries: new Set()});
    vm.runInContext([
        productionSection(portfolio, '    const maximumRenderedItems = ', '    const jobs = '),
        productionSection(portfolio, '    const messages = ', '    restoreJobs();'),
        productionSection(portfolio, '    function m(key)', '    function createPortfolioFetchAdapter('),
        productionSection(portfolio, '    function renderJob(', '    async function onJobAction('),
        productionSection(portfolio, '    function countItemStatuses(', '    function announceTerminal('),
        productionSection(portfolio, '    function formatDate(', '})();')
    ].join('\n'), context);
    const before = JSON.stringify(job);
    const card = context.renderJob({job, projectId, url: '/saved-job', expanded});
    assert.equal(JSON.stringify(job), before, 'Rendering must not change the authoritative job');
    return {html: card.innerHTML, details};
}

function renderedJob(job) {
    return renderJobCard(job).html;
}

test('a running job identifies its requirement and human version and does not imply measurable time progress', () => {
    const html = renderedJob({id: 'opaque-job', projectId: 41, status: 'RUNNING', totalItems: 1,
        successfulItems: 0, items: [{requirementKey: 'WQW-001', requirementVersionId: 83, requirementVersionNumber: 2, status: 'RUNNING'}]});
    const heading = html.match(/<h3[^>]*>(.*?)<\/h3>/s)[1];
    assert.match(heading, /WQW-001.*Version 2.*Laufend/);
    assert.doesNotMatch(heading, /opaque-job|83/);
    assert.match(html, /Projekt #41/, 'The job centre can contain entries from different projects');
    const progress = html.match(/<div class="progress mt-2"[^>]*>/)[0];
    assert.doesNotMatch(progress, /aria-valuenow/);
    assert.match(progress, /aria-valuetext="0 \/ 1 Anforderungen mit Analyseergebnis/);
    assert.match(html, /progress-bar-striped progress-bar-animated/);
});

test('a multi-requirement job keeps completion counts separate from an unknown remaining duration', () => {
    const html = renderedJob({id: 'batch-job', projectId: 41, status: 'RUNNING', totalItems: 3,
        successfulItems: 0, items: [{status: 'SUCCESS', snapshotId: 'snapshot-1'}, {status: 'RUNNING'}, {status: 'PENDING'}]});
    assert.match(html.match(/<h3[^>]*>(.*?)<\/h3>/s)[1], /3 Anforderungen/);
    assert.match(html, /1 \/ 3 Anforderungen mit Analyseergebnis/);
    assert.doesNotMatch(html.match(/<div class="progress mt-2"[^>]*>/)[0], /aria-valuenow/);
});

test('a terminal job reports completed work without ongoing animation', () => {
    const html = renderedJob({id: 'done-job', projectId: 41, status: 'SUCCESS', totalItems: 2,
        successfulItems: 2, items: [{status: 'SUCCESS', snapshotId: 'snapshot-1'}, {status: 'SUCCESS', snapshotId: 'snapshot-2'}]});
    assert.match(html, /2 \/ 2 Anforderungen mit Analyseergebnis/);
    assert.match(html.match(/<div class="progress mt-2"[^>]*>/)[0], /aria-valuenow="100"/);
    assert.doesNotMatch(html, /progress-bar-animated/);
});

test('a terminal empty job shows its status without a progress measure', () => {
    const html = renderedJob({id: 'empty-job', projectId: 41, status: 'CANCELLED', totalItems: 0, items: []});
    assert.doesNotMatch(html, /Analyse wird vorbereitet|progress-bar-animated/);
    assert.match(html, /Abgebrochen/);
    assert.doesNotMatch(html, /role="progressbar"/);
});

test('a terminal batch reserves 100 percent for a result on every requirement', () => {
    const items = Array.from({length: 199}, (_, index) => ({status: 'SUCCESS', snapshotId: 'snapshot-' + index}));
    items.push({status: 'FAILED'});
    const html = renderedJob({id: 'large-job', projectId: 41, status: 'PARTIAL', totalItems: 200, items});
    assert.match(html, /199 \/ 200 Anforderungen mit Analyseergebnis/);
    assert.match(html, /aria-valuenow="99"/);
    assert.doesNotMatch(html, />100%/);
});

test('expanded legacy job details use the validated project identity from the job entry', () => {
    const job = {id: 'legacy-job', provider: 'MANUAL', status: 'CANCELLED', totalItems: 0, items: []};
    const {html, details} = renderJobCard(job, {projectId: 41, expanded: true});
    assert.match(html, /Projekt #41/);
    assert.match(details.children[0].textContent, /legacy-job.*Projekt #41.*MANUAL/);
});

test('retrying failed items ignores stale job counters and never counts pending attempts as results', () => {
    const html = renderedJob({id: 'retry-job', projectId: 41, status: 'RUNNING', totalItems: 2,
        failedItems: 2, items: [{status: 'PENDING'}, {status: 'RUNNING'}]});
    assert.match(html, /0 \/ 2 Anforderungen mit Analyseergebnis/);
});

test('cancelled items do not count as analysis results and retained partial results remain visible', () => {
    for (const withResult of [false, true]) {
        const html = renderedJob({id: 'cancelled-job', projectId: 41, status: 'CANCELLED', totalItems: 2,
            successfulItems: 0, partialItems: 0, items: [withResult ? {status: 'PARTIAL', snapshotId: 'retained'} : {status: 'CANCELLED'}, {status: 'CANCELLED'}]});
        assert.ok(html.includes(`${withResult ? 1 : 0} / 2 Anforderungen mit Analyseergebnis`));
        assert.match(html, withResult ? /aria-valuenow="50"/ : /aria-valuenow="0"/);
        assert.doesNotMatch(html, /aria-valuenow="100"|progress-bar-animated/);
    }
});

test('a successful item without a retained snapshot is not presented as an available result', () => {
    const html = renderedJob({id: 'legacy-job', projectId: 41, status: 'SUCCESS', totalItems: 1,
        successfulItems: 1, items: [{status: 'SUCCESS', snapshotId: null}]});
    assert.match(html, /0 \/ 1 Anforderungen mit Analyseergebnis/);
});

test('an incomplete item list leaves the result count unknown instead of trusting stale aggregate counters', () => {
    const html = renderedJob({id: 'legacy-job', projectId: 41, status: 'RUNNING', totalItems: 2,
        successfulItems: 2, items: [{status: 'PENDING'}]});
    assert.match(html, /Ergebnisstand der Einträge nicht verfügbar/);
    assert.doesNotMatch(html, /2 \/ 2 Anforderungen mit Analyseergebnis/);
});

test('a missing human version never falls back to a database version ID in the job title', () => {
    const html = renderedJob({id: 'saved-job', projectId: 41, status: 'RUNNING', totalItems: 1,
        items: [{requirementKey: '<unsafe>', requirementVersionId: 83, status: 'RUNNING'}]});
    const heading = html.match(/<h3[^>]*>(.*?)<\/h3>/s)[1];
    assert.match(heading, /&lt;unsafe&gt;/);
    assert.doesNotMatch(heading, /Version|83|<unsafe>/);
});

const invalidContinuationResponses = [
    ['interrupted JSON body', ({failedBody}) => failedBody()],
    ['malformed JSON', () => new Response('{"id":', {status: 202})],
    ['missing job identity', ({jsonResponse}) => jsonResponse({}, 202)],
    ['foreign job', ({continuedJob, jsonResponse}) => jsonResponse({...continuedJob, id: 'foreign-job'}, 202)],
    ['foreign project', ({continuedJob, jsonResponse}) => jsonResponse({...continuedJob, projectId: 42}, 202)],
    ['invalid job status', ({continuedJob, jsonResponse}) => jsonResponse({...continuedJob, status: 'UNKNOWN'}, 202)],
    ['missing continued item', ({continuedJob, jsonResponse}) => jsonResponse({...continuedJob, items: []}, 202)]
];

for (const [name, response] of invalidContinuationResponses) {
    test(`portfolio continuation observes the known job after an accepted response with ${name}`, async () => {
        const f = portfolioContinuationFixture(response);
        await f.click();
        assert.deepEqual(f.requests.map(request => request.method), ['POST', 'GET']);
        assert.deepEqual(JSON.parse(f.requests[0].body), {snapshotId: 'old-snapshot', continuationVersion: 23});
        assert.equal(f.errors.length, 1, 'The invalid accepted response must remain visible');
        assert.ok(f.error.textContent.length > 0);
        assert.equal(f.error.classList.contains('d-none'), false);
        assert.equal(f.job().id, 'saved-job');
        assert.equal(f.job().projectId, 41);
        assert.equal(f.job().status, 'PENDING');
        assert.equal(f.job().items[0].attempt, 2);
        assert.deepEqual(f.scheduled, ['http://localhost/api/projects/41/analysis-jobs/saved-job']);
        assert.equal(f.button.disabled, true);
        await f.click();
        assert.equal(f.requests.filter(request => request.method === 'POST').length, 1);
    });
}

for (const [name, response] of [
    ['HTTP failure', ({jsonResponse}) => jsonResponse({detail: 'Status observation failed'}, 503)],
    ['body failure', ({failedBody}) => failedBody()],
    ['invalid job', ({jsonResponse}) => jsonResponse({}, 200)]
]) {
    test(`portfolio continuation exposes a subsequent status ${name} without repeating the accepted POST`, async () => {
        const f = portfolioContinuationFixture(({failedBody}) => failedBody(), response);
        await f.click();
        assert.deepEqual(f.requests.map(request => request.method), ['POST', 'GET']);
        assert.equal(f.errors.length, 2, 'Both the accepted-response problem and failed observation remain reported');
        assert.ok(f.error.textContent.length > 0);
        assert.equal(f.error.classList.contains('d-none'), false);
        assert.deepEqual(f.job(), f.oldJob, 'An unreadable status must not fabricate or replace the authoritative job');
        assert.equal(f.button.disabled, true);
        assert.deepEqual(f.scheduled, []);
        await f.click();
        assert.equal(f.requests.filter(request => request.method === 'POST').length, 1);
    });
}

test('portfolio continuation registers a valid accepted job without a redundant observation GET', async () => {
    const f = portfolioContinuationFixture(({continuedJob, jsonResponse}) => jsonResponse(continuedJob, 202));
    await f.click();
    assert.deepEqual(f.requests.map(request => request.method), ['POST']);
    assert.deepEqual(f.errors, []);
    assert.equal(f.job().status, 'PENDING');
    assert.deepEqual(f.scheduled, ['http://localhost/api/projects/41/analysis-jobs/saved-job']);
});

for (const failure of ['HTTP failure', 'connection failure']) {
    test(`portfolio retries eligibility on later rendering after ${failure} without posting continuation`, async () => {
        const d = dom(), requests = [];
        let resolveFirst;
        const first = new Promise(resolve => {resolveFirst = resolve;});
        const decision = {available: true, snapshotId: 'old-snapshot', continuationVersion: 23};
        const window = {location: {pathname: '/projects'}};
        const context = vm.createContext({window, document: d.document, URL, URLSearchParams,
            continuationDecisions: new Map(), m: key => key,
            fetch: async (url, options) => {
                requests.push({url, method: options.method || 'GET'});
                assert.equal(options.method || 'GET', 'GET', 'Rendering never submits continuation');
                if (requests.length === 1) {
                    await first;
                    if (failure === 'connection failure') throw new TypeError('Network unavailable');
                    return new Response(JSON.stringify({detail: 'Temporarily unavailable'}), {status: 503});
                }
                return new Response(JSON.stringify(decision), {status: 200});
            }});
        canonicalFixture.install(context);
    vm.runInContext(source('api/portfolio-api.js'), context);
        const portfolio = source('portfolio/taxonomy-portfolio-async.js');
        vm.runInContext(productionSection(portfolio, '    function durableJobOptions(', '    async function loadAccountCapabilities(') + productionSection(portfolio, '    function renderItemContinuation(', '    function countStatuses('), context);
        const job = {id: 'saved-job', projectId: 41};
        const item = {id: 7, snapshotId: 'old-snapshot', attempt: 1};
        const render = () => {
            const target = d.element();
            context.renderItemContinuation(target, job, item);
            return target;
        };
        const firstCard = render(), concurrentCard = render();
        assert.equal(requests.length, 1, 'Concurrent renders share an in-flight eligibility request');
        assert.equal(firstCard.children[0].disabled, true);
        resolveFirst(); await tick();
        assert.equal(firstCard.children[0].disabled, true);
        assert.ok(firstCard.children[1].textContent.length > 0, 'The transient failure remains visible');
        assert.equal(concurrentCard.children[0].disabled, true);
        const laterCard = render(); await tick();
        assert.equal(requests.length, 2, 'A later render retries the read for the same snapshot and attempt');
        assert.equal(laterCard.children[0].disabled, false);
        assert.equal(laterCard.children[1].textContent, '');
        const reopenedCard = render(); await tick();
        assert.equal(reopenedCard.children[0].disabled, false);
        assert.equal(requests.length, 2, 'A successful decision remains cached');
        assert.ok(requests.every(request => request.method === 'GET'));
    });
}

test('an obsolete Copilot resume response never triggers uncertain-status observation or repaints an error', async () => {
    const f = await uiFixture({restoredStatus: 'PENDING', abortedResumeResponse: true});
    await f.openRecovery();
    const before = f.nodes.get('copilotError').textContent;
    await f.nodes.get('copilotResume').click(); await tick();
    assert.equal(f.requests.filter(request => request.method === 'POST').length, 1);
    assert.equal(f.requests.filter(request => request.method === 'status').length, 0);
    assert.equal(f.nodes.get('copilotError').textContent, before);
});
