const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const canonicalFixture = require('../../../../.github/scripts/canonical-api-fixture.cjs');

const source = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/portfolio/requirement-reformulation.js'), 'utf8');
const start = source.indexOf('    async function refreshRuns()');
const end = source.indexOf('    async function start()', start);
assert(start >= 0 && end > start);
const tick = () => new Promise(resolve => setImmediate(resolve));
const deferred = () => {let resolve, reject; const promise = new Promise((yes, no) => {resolve = yes; reject = no;}); return {promise, resolve, reject};};
const clone = value => JSON.parse(JSON.stringify(value));

function fixture(options = {}) {
    const calls = [], timers = [], renders = [];
    function element(tag, text) {
        return {tag, text, children: [], dataset: {}, disabled: false,
            append(...items) {this.children.push(...items);},
            replaceChildren(...items) {this.children = items;}};
    }
    const target = element('section'), generate = element('button');
    const initial = {id: 'proposal-a', baseline: {sourceVersionId: 3, snapshotId: 'snapshot-a', originalText: 'Immutable original',
        scope: {projectId: 7, requirementId: 11, repositoryId: 'repository-a', workspaceId: 'workspace-a', branch: 'draft'}},
        currentRevision: {number: 1, text: 'Saved wording'}};
    const current = {id: 11, projectId: 7, currentVersionId: 3};
    const run = {id: 'run-a', proposalId: initial.id, sourceRevision: 1, status: 'RUNNING'};
    const summary = {proposal: {id: initial.id, sourceVersionId: 3, snapshotId: 'snapshot-a', currentRevision: 1}, runs: [run]};
    const state = {
        project: 7, requirement: 11, offer: clone(initial), currentRequirement: clone(current),
        timer: null, readGeneration: 0, mutationInFlight: false,
        document: {getElementById: id => id === 'reformulationRuns' ? target : generate},
        clearTimeout(handle) {if (handle) handle.cancelled = true;},
        setTimeout(fn, ms) {const handle = {fn, ms, cancelled: false}; timers.push(handle); return handle;},
        hasDrafts: () => true, t: key => key, el: element,
        button: (label, action) => Object.assign(element('button', label), {action}),
        announce() {}, perform: fn => fn(), render() {renders.push(state.offer.currentRevision.number);},
        refreshProgress: async () => {},
        api: {
            async listReformulationRuns() {calls.push('legacy-runs'); return clone(summary.runs);},
            async getReformulationStatus(...args) {calls.push(['status', ...args]); return options.status ? options.status() : clone(summary);},
            async getReformulation(...args) {calls.push(['full', ...args]); return options.full ? options.full() : clone(initial);},
            async getRequirement(...args) {calls.push(['requirement', ...args]); return options.requirement ? options.requirement() : clone(current);},
            async updateReformulation(...args) {calls.push(['POST', ...args]); throw new Error('Polling must not mutate');}
        }
    };
    vm.createContext(state);
    vm.runInContext(source.slice(start, end) + '\nthis.refresh = refreshRuns;', state);
    return {state, calls, timers, renders, target, generate, initial, summary,
        reads: kind => calls.filter(call => Array.isArray(call) && call[0] === kind),
        activeTimers: () => timers.filter(timer => !timer.cancelled)};
}

test('unchanged synthesis polls only metadata and preserves the full immutable offer and unsaved form', async () => {
    const f = fixture();
    const offer = f.state.offer;
    for (let n = 0; n < 3; n++) await f.state.refresh();
    assert.equal(f.reads('status').length, 3);
    assert.equal(f.reads('full').length, 0, 'Do not transfer the 26 MiB baseline on every status tick');
    assert.equal(f.calls.includes('legacy-runs'), false, 'The status envelope avoids the eager legacy run-list path');
    assert.equal(f.state.offer, offer);
    assert.equal(f.renders.length, 0);
    assert.equal(f.generate.disabled, true);
    assert.equal(f.activeTimers().length, 1);
    assert.equal(f.reads('POST').length, 0);
});

test('an advanced proposal revision fetches its full detail once, retaining the immutable source', async () => {
    const f = fixture();
    f.summary.proposal.currentRevision = 2;
    const latest = clone(f.initial); latest.currentRevision = {number: 2, text: 'Finished wording'};
    f.state.api.getReformulation = async (...args) => {f.calls.push(['full', ...args]); return latest;};
    await f.state.refresh();
    await f.state.refresh();
    assert.equal(f.reads('full').length, 1);
    assert.equal(f.state.offer, latest);
    assert.deepEqual(f.state.offer.baseline, f.initial.baseline);
    assert.deepEqual(f.renders, [2]);
});

test('a completed run committed after the summary read still fetches and shows its published revision exactly once', async () => {
    const f = fixture();
    f.summary.runs[0] = {...f.summary.runs[0], status: 'COMPLETED', resultRevision: 2};
    const latest = {...clone(f.initial), currentRevision: {number: 2, text: 'Completed between the two status queries'}};
    f.state.api.getReformulation = async (...args) => {f.calls.push(['full', ...args]); return latest;};
    await f.state.refresh();
    await f.state.refresh();
    assert.equal(f.summary.proposal.currentRevision, 1, 'Retain the actual mixed READ_COMMITTED observation');
    assert.equal(f.reads('full').length, 1);
    assert.equal(f.state.offer.currentRevision.number, 2);
    assert.deepEqual(f.renders, [2]);
    assert.equal(f.activeTimers().length, 0, 'The terminal result is visible before polling stops');
});

for (const resultRevision of [0, -1, 1.5, '2', Number.MAX_SAFE_INTEGER + 1]) {
    test('a run result revision must be a positive safe integer: ' + resultRevision, async () => {
        const f = fixture();
        f.summary.runs[0] = {...f.summary.runs[0], status: 'COMPLETED', resultRevision};
        await assert.rejects(f.state.refresh());
        assert.equal(f.reads('full').length, 0);
        assert.equal(f.renders.length, 0);
        assert.equal(f.activeTimers().length, 0);
    });
}

test('a full read below the published run result cannot silently finish observation', async () => {
    const f = fixture();
    f.summary.runs[0] = {...f.summary.runs[0], status: 'COMPLETED', resultRevision: 2};
    await assert.rejects(f.state.refresh());
    assert.equal(f.reads('full').length, 1);
    assert.equal(f.state.offer.currentRevision.number, 1);
    assert.equal(f.activeTimers().length, 0);
});

test('a missing detail body after an observed publication cannot acknowledge that revision', async () => {
    const f = fixture({full: async () => null});
    f.summary.proposal.currentRevision = 2;
    await assert.rejects(f.state.refresh());
    assert.equal(f.state.offer.currentRevision.number, 1);
    assert.equal(f.renders.length, 0);
});

test('a newer active requirement only updates the stale-source notice without replacing the historical offer', async () => {
    const f = fixture({requirement: async () => ({id: 11, projectId: 7, currentVersionId: 4})});
    const offer = f.state.offer;
    await f.state.refresh();
    assert.equal(f.reads('full').length, 0);
    assert.equal(f.state.offer, offer);
    assert.equal(f.state.offer.baseline.sourceVersionId, 3);
    assert.equal(f.state.currentRequirement.currentVersionId, 4);
    assert.deepEqual(f.renders, [1]);
});

test('a late status response from an outgoing proposal cannot initiate another detail read or publish UI state', async () => {
    const pending = deferred();
    const f = fixture({status: () => pending.promise});
    const read = f.state.refresh(); await tick();
    f.state.offer = {...clone(f.initial), id: 'proposal-b'};
    ++f.state.readGeneration;
    pending.resolve({...clone(f.summary), proposal: {...f.summary.proposal, currentRevision: 2}});
    await read;
    assert.equal(f.reads('full').length, 0);
    assert.equal(f.state.offer.id, 'proposal-b');
    assert.equal(f.renders.length, 0);
    assert.equal(f.activeTimers().length, 0);
});

test('a late full detail response cannot replace a newer selection or mutation generation', async () => {
    const pending = deferred();
    const f = fixture({full: () => pending.promise});
    f.summary.proposal.currentRevision = 2;
    const read = f.state.refresh(); await tick();
    f.state.offer = {...clone(f.initial), id: 'proposal-b'};
    ++f.state.readGeneration;
    pending.resolve({...clone(f.initial), currentRevision: {number: 2, text: 'Old completion'}});
    await read;
    assert.equal(f.state.offer.id, 'proposal-b');
    assert.equal(f.renders.length, 0);
    assert.equal(f.activeTimers().length, 0);
});

for (const changed of ['id', 'sourceVersionId', 'snapshotId', 'currentRevision']) {
    test('status refuses a different or malformed ' + changed + ' before requesting full evidence', async () => {
        const f = fixture();
        f.summary.proposal[changed] = changed === 'sourceVersionId' ? 99 : changed === 'currentRevision' ? '2' : 'foreign';
        await assert.rejects(f.state.refresh());
        assert.equal(f.reads('full').length, 0);
        assert.equal(f.state.offer.id, 'proposal-a');
        assert.equal(f.renders.length, 0);
        assert.equal(f.activeTimers().length, 0);
    });
}

for (const changed of ['id', 'sourceVersionId', 'snapshotId', 'projectId', 'requirementId', 'revision']) {
    test('advanced detail refuses a substituted ' + changed + ' before it becomes the current offer', async () => {
        const latest = {id: 'proposal-a', baseline: {sourceVersionId: 3, snapshotId: 'snapshot-a', originalText: 'Immutable original',
            scope: {projectId: 7, requirementId: 11, repositoryId: 'repository-a', workspaceId: 'workspace-a', branch: 'draft'}},
            currentRevision: {number: 2, text: 'Finished wording'}};
        if (changed === 'id') latest.id = 'foreign';
        else if (changed === 'revision') latest.currentRevision.number = 1;
        else if (changed === 'projectId' || changed === 'requirementId') latest.baseline.scope[changed] = 99;
        else latest.baseline[changed] = changed === 'sourceVersionId' ? 99 : 'foreign';
        const f = fixture({full: async () => latest}); f.summary.proposal.currentRevision = 2;
        await assert.rejects(f.state.refresh());
        assert.equal(f.state.offer.currentRevision.number, 1);
        assert.equal(f.renders.length, 0);
        assert.equal(f.activeTimers().length, 0);
    });
}

test('authorization failure while observing status performs no detail fetch, reschedule, or mutation', async () => {
    const denied = Object.assign(new Error('Access revoked'), {status: 403});
    const f = fixture({status: async () => {throw denied;}});
    await assert.rejects(f.state.refresh(), error => error === denied);
    assert.equal(f.reads('full').length, 0);
    assert.equal(f.reads('POST').length, 0);
    assert.equal(f.activeTimers().length, 0);
    assert.equal(f.renders.length, 0);
});

test('the additive status adapter uses the scoped authenticated no-cache GET with encoded proposal identity', async () => {
    const calls = [];
    const context = {window: {}, document: {querySelector: () => null}, fetch: async (url, init) => {
        calls.push({url, init}); return {ok: true, status: 200, json: async () => ({proposal: {}, runs: []})};
    }};
    canonicalFixture.install(context, ['api/portfolio-api.js']);
    try {
        await context.window.TaxonomyPortfolioApi.getReformulationStatus(7, 11, 'proposal/a?x');
        assert.equal(calls[0].url, '/api/projects/7/requirements/11/reformulations/proposal%2Fa%3Fx/status');
        assert.equal(calls[0].init.credentials, 'same-origin');
        assert.equal(calls[0].init.cache, 'no-store');
        assert(!calls[0].init.method || calls[0].init.method === 'GET');
    } finally {canonicalFixture.dispose();}
});
