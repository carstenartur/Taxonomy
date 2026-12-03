'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(process.argv[2], 'utf8');
const draftStart = source.indexOf('    let offer,');
const draftEnd = source.indexOf('    function requireCleanTransition()', draftStart);
const updateStart = source.indexOf('    async function update(');
const updateEnd = source.indexOf('    function changeView(', updateStart);
assert(draftStart >= 0 && draftEnd > draftStart && updateStart >= 0 && updateEnd > updateStart);

function workspace() {
    let message = '', release;
    const sandbox = {
        project: 7, requirement: 11,
        t: key => ({dirty: 'Unsaved edit has been preserved.', saved: 'Saved.'})[key] || key,
        announce: value => { message = value; }, render() {},
        api: {updateReformulation: () => new Promise(resolve => { release = resolve; })}
    };
    vm.createContext(sandbox);
    vm.runInContext(source.slice(draftStart, draftEnd) + '\n' + source.slice(updateStart, updateEnd)
        + '\nglobalThis.controls = {trackDraft, update, drafts, setOffer: value => {offer = value;}};', sandbox);
    const controls = sandbox.controls;
    controls.setOffer({id: 'offer-1', currentRevision: {number: 1, text: 'Saved source'}});
    const input = new EventTarget(); input.value = 'Saved source';
    controls.trackDraft('proposal', [input], () => ({text: input.value, rationale: 'Manual change'}),
        draft => { input.value = draft.text; });
    return {
        controls, input, message: () => message,
        announce: sandbox.announce,
        type(text) { input.value = text; input.dispatchEvent(new Event('input')); },
        blurChange() { input.dispatchEvent(new Event('change')); },
        save() { return controls.update('revisions', {text: input.value, rationale: 'Manual change'}, 'proposal'); },
        acknowledge(text) { release({id: 'offer-1', currentRevision: {number: 2, text}}); }
    };
}

// Keep the real tab registration, click wrapper, status polling and save logic.
// Only the DOM and native API boundary are replaced for this portable Node contract.
function localViewWorkspace(runStatus) {
    const announcements = [], calls = [], timers = [];
    let release;
    const document = {activeElement: null};
    class Element extends EventTarget {
        constructor(tag) { super(); this.tag = tag; this.children = []; this.dataset = {}; this.attributes = {}; }
        append(...children) { this.children.push(...children); }
        replaceChildren(...children) { this.children = children; }
        setAttribute(name, value) { this.attributes[name] = String(value); }
        focus() { document.activeElement = this; }
    }
    const status = new Element('status');
    Object.defineProperty(status, 'textContent', {
        get: () => announcements.at(-1), set: value => announcements.push(value)
    });
    const host = new Element('main'), runs = new Element('section'), generate = new Element('button');
    const panels = ['original', 'proposal', 'questions'].map(view => {
        const panel = new Element('section'); panel.dataset.panel = view; return panel;
    });
    const tabs = () => host.children.flatMap(group => group.children);
    host.querySelectorAll = selector => selector === '[data-panel]' ? panels : tabs();
    host.querySelector = selector => panels.find(panel => selector === '[data-panel="'+panel.dataset.panel+'"]');
    document.createElement = tag => new Element(tag);
    document.getElementById = id => ({reformulationStatus: status, reformulationRuns: runs, reformulationStartRun: generate})[id];
    const offer = {id: 'offer-1', baseline: {sourceVersionId: 3, snapshotId: 'snapshot-1', originalText: 'Original',
        scope: {projectId: 7, requirementId: 11, repositoryId: 'repo', workspaceId: 'workspace', branch: 'draft'}},
        currentRevision: {number: 2, text: 'Saved source', questions: [], answers: []}};
    const requirement = {id: 11, projectId: 7, currentVersionId: 3, currentVersion: {id: 3, versionNumber: 1}};
    const sandbox = {document, host, project: 7, requirement: 11,
        t: key => ({working: 'Working…', dirty: 'Unsaved edit has been preserved.', saved: 'Saved.',
            failed: 'Action failed: ', state: 'Independent reformulation offer'})[key] || key,
        render() {}, refreshProgress: async () => {},
        clearTimeout(timer) { if (timer) timer.cancelled = true; },
        setTimeout(action) { const timer = {action}; timers.push(timer); return timer; },
        api: {
            async getReformulationStatus() { calls.push('status'); return {
                proposal: {id: 'offer-1', sourceVersionId: 3, snapshotId: 'snapshot-1', currentRevision: 2},
                runs: [{id: 'run-1', proposalId: 'offer-1', sourceRevision: runStatus === 'COMPLETED' ? 1 : 2,
                    status: runStatus, resultRevision: runStatus === 'COMPLETED' ? 2 : null}]}; },
            async getRequirement() { calls.push('requirement'); return requirement; },
            updateReformulation() { calls.push('save'); return new Promise(resolve => { release = resolve; }); }
        }
    };
    const buttonsStart = source.indexOf('    const status = document.getElementById(');
    const buttonsEnd = source.indexOf('    function field(', buttonsStart);
    const viewEnd = source.indexOf('    function render()', updateEnd);
    const tabsStart = source.indexOf('        const tabs=');
    const tabsEnd = source.indexOf('        const grid=', tabsStart);
    const refreshStart = source.indexOf('    async function refreshRuns()');
    const refreshEnd = source.indexOf('    async function start()', refreshStart);
    assert(buttonsStart >= 0 && buttonsEnd > buttonsStart && viewEnd > updateEnd
        && tabsStart >= 0 && tabsEnd > tabsStart && refreshStart >= 0 && refreshEnd > refreshStart);
    vm.createContext(sandbox);
    vm.runInContext(source.slice(draftStart, draftEnd) + source.slice(buttonsStart, buttonsEnd)
        + source.slice(updateStart, viewEnd) + source.slice(refreshStart, refreshEnd)
        + '\nfunction renderTabs() {' + source.slice(tabsStart, tabsEnd) + '}'
        + '\nglobalThis.controls = {button, drafts, trackDraft, refreshRuns, update, initialize(next, current) {'
        + 'offer = next; currentRequirement = current; renderTabs(); changeView("proposal", false);}};', sandbox);
    const controls = sandbox.controls;
    controls.initialize(offer, requirement);
    const input = new Element('textarea'); input.value = 'Saved source';
    controls.trackDraft('proposal', [input], () => ({text: input.value, rationale: 'Manual change'}),
        draft => { input.value = draft.text; });
    const save = controls.button('Save', () => controls.update('revisions', {text: input.value, rationale: 'Manual change'}, 'proposal'));
    return {controls, input, status, document, panels, announcements, calls, timers, generate, save,
        tab: view => tabs().find(button => button.dataset.reformulationView === view),
        type(text) { input.value = text; input.dispatchEvent(new Event('input')); },
        acknowledge() { release({...offer, currentRevision: {...offer.currentRevision, number: 3, text: input.value}}); }
    };
}

function switchLocalViews(view, expectedMessage) {
    const calls = view.calls.length, announcements = view.announcements.length;
    for (const name of ['original', 'questions', 'proposal']) {
        view.tab(name).dispatchEvent(new Event('click'));
        assert.equal(view.status.textContent, expectedMessage, 'Local navigation must retain the true live status');
        assert.equal(view.announcements.length, announcements, 'Local navigation must not transiently announce processing');
        assert.equal(view.calls.length, calls, 'Local navigation must not make an API request');
        assert.equal(view.document.activeElement, view.panels.find(panel => panel.dataset.panel === name));
        for (const panel of view.panels) assert.equal(panel.dataset.active, String(panel.dataset.panel === name));
        for (const other of ['original', 'proposal', 'questions'])
            assert.equal(view.tab(other).attributes['aria-pressed'], String(other === name));
    }
}

(async () => {
    const view = workspace();
    view.type('Human draft');
    const generation = view.controls.drafts.get('proposal');
    const refreshed = 'Independent reformulation offer. Unsaved edit has been preserved.';
    view.announce(refreshed);
    view.blurChange();
    assert.equal(view.message(), refreshed, 'Unchanged blur must not rewrite the live status and move the click target');
    assert.equal(view.controls.drafts.get('proposal'), generation, 'Duplicate input/change must retain the edit generation');

    const saved = workspace(); saved.type('Submitted wording');
    const request = saved.save();
    saved.blurChange(); saved.acknowledge('Submitted wording'); await request;
    assert.equal(saved.controls.drafts.size, 0, 'An unchanged blur during saving must not manufacture an unsaved edit');
    assert.equal(saved.message(), 'Saved.');

    const changed = workspace(); changed.type('A');
    const pending = changed.save();
    changed.type('B'); changed.type('A'); changed.blurChange();
    changed.acknowledge('A'); await pending;
    assert.equal(changed.controls.drafts.get('proposal').text, 'A', 'Intervening edits must survive even when their final text equals the submitted text');
    assert.match(changed.message(), /Unsaved edit/);

    const completed = localViewWorkspace('COMPLETED');
    await completed.controls.refreshRuns();
    switchLocalViews(completed, 'Independent reformulation offer');
    assert.equal(completed.timers.length, 0);

    const active = localViewWorkspace('RUNNING');
    await active.controls.refreshRuns();
    switchLocalViews(active, 'Working…');
    assert.equal(active.timers.length, 1, 'Local navigation must preserve the actual active-run poll');
    assert.equal(active.generate.disabled, true);

    const edited = localViewWorkspace('COMPLETED');
    await edited.controls.refreshRuns(); edited.type('Human draft');
    const editGeneration = edited.controls.drafts.get('proposal');
    switchLocalViews(edited, 'Unsaved edit has been preserved.');
    assert.equal(edited.input.value, 'Human draft');
    assert.equal(edited.controls.drafts.get('proposal'), editGeneration);

    edited.save.dispatchEvent(new Event('click'));
    switchLocalViews(edited, 'Working…');
    edited.acknowledge(); await new Promise(resolve => setImmediate(resolve));
    assert.equal(edited.controls.drafts.size, 0);
    switchLocalViews(edited, 'Saved.');

    const failure = edited.controls.button('Fail', async () => { throw new Error('Save refused'); });
    failure.dispatchEvent(new Event('click')); await new Promise(resolve => setImmediate(resolve));
    assert.equal(edited.document.activeElement, edited.status, 'Actual asynchronous errors must still focus the status');
    switchLocalViews(edited, 'Action failed: Save refused');
    console.log('REFORMULATION_DRAFT_EVENTS_OK');
})().catch(error => { console.error(error); process.exitCode = 1; });
