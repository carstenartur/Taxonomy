import test, {afterEach} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import canonicalFixture from './canonical-api-fixture.cjs';
import { architectureLensMarkup } from './architecture-lens-fixture.mjs';

afterEach(() => canonicalFixture.dispose());

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const source = fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js/architecture-planning.js'), 'utf8');
class Element {
    constructor(tag = 'div') { this.tagName = tag.toUpperCase(); this.children = []; this.dataset = {}; this.events = {}; this.disabled = false; this.hidden = false; this._value = ''; this.textContent = ''; this.attributes = {}; }
    set value(v) { this._value = v; }
    get value() { return this._value || (this.tagName === 'SELECT' && this.children.length ? this.children[0].value : ''); }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = [...nodes]; this._value = ''; }
    addEventListener(type, callback) { this.events[type] = callback.bind(this); }
    setAttribute(key, value) { this.attributes[key] = value; }
    removeAttribute(key) { delete this.attributes[key]; }
    querySelectorAll() { return this.children.filter(c => c.dataset.planningField); }
    contains(node) { return this === node || this.children.some(child => child.contains(node)); }
    reportValidity() { return true; }
    setCustomValidity(value) { this.validationMessage = value; }
    focus() { this.focused = true; }
}
function fixture() {
    const ids = {};
    for (const [id, tag] of Object.entries({ editorPlanningRequirement:'select', editorPlanningEntry:'select', editorPlanningProfile:'select',
        editorPlanningFields:'div', editorPlanningValues:'dl', editorPlanningForm:'form', editorPlanningActions:'fieldset', editorPlanningReason:'textarea',
        editorPlanningDelete:'button', editorPlanningSave:'button', editorPlanningStatus:'p', editorPlanningNew:'button' })) ids[id] = new Element(tag);
    const intents = [];
    const window = { confirm: () => true };
    vm.runInNewContext(source, { window, document: { getElementById: id => ids[id], createElement: tag => new Element(tag) },
        crypto: { randomUUID: () => '00000000-0000-4000-8000-000000000001' } });
    const panel = window.TaxonomyPlanningEditor.create({ t: key => key, stage: (intent) => intents.push(intent) });
    const profile = { id:'go-live', version:'1', fields:[{key:'precision',required:true,choices:['YEAR','DATE']}, {key:'value',required:true,choices:[]}] };
    const view = { mayEdit:true, schema:{planningProfiles:[profile]}, model:{views:[], requirements:[{id:'R',title:'Original'}]}, planningInformation:{R:[]} };
    panel.render(view); panel.setEnabled(true); ids.editorPlanningReason.value = 'Test reason';
    return { ids, panel, view, intents };
}
test('creates a precise profile intent through the existing review callback', () => {
    const f = fixture();
    for (const field of f.ids.editorPlanningFields.querySelectorAll()) field.value = field.dataset.planningField === 'precision' ? 'YEAR' : '2030';
    f.ids.editorPlanningForm.events.submit({preventDefault(){}});
    assert.equal(f.intents.length, 1);
    assert.equal(f.intents[0].kind, 'SET_PLANNING'); assert.equal(f.intents[0].id, 'R');
    assert.deepEqual(JSON.parse(JSON.stringify(f.intents[0].planning.values)), {precision:'YEAR',value:'2030'});
    assert.ok(!JSON.stringify(f.intents[0]).includes('2030-01-01'));
});
test('read-only state cannot submit or delete', () => {
    const f = fixture(); f.panel.setEnabled(false);
    f.ids.editorPlanningForm.events.submit({preventDefault(){}});
    f.ids.editorPlanningDelete.events.click();
    assert.equal(f.intents.length, 0); assert.equal(f.ids.editorPlanningActions.disabled, true);
    assert.equal(f.ids.editorPlanningRequirement.disabled, false);
});
test('unknown profile versions remain visible and non-editable', () => {
    const f = fixture();
    f.view.planningInformation.R = [{ entry:{id:'future',profile:'go-live',version:'99',origin:'remote',values:{value:'not interpreted'}},supported:false,problem:'UNSUPPORTED_PROFILE_VERSION' }];
    f.panel.render(f.view); f.ids.editorPlanningEntry.value = 'future'; f.ids.editorPlanningEntry.events.change();
    f.ids.editorPlanningForm.events.submit({preventDefault(){}});
    assert.equal(f.intents.length, 0); assert.equal(f.ids.editorPlanningSave.disabled, true);
    assert.ok(f.ids.editorPlanningValues.children.some(e => e.textContent === 'not interpreted'));
});
test('removal is an explicit separate command, not an empty update', () => {
    const f = fixture();
    f.view.planningInformation.R = [{entry:{id:'known',profile:'go-live',version:'1',origin:'MANUAL',values:{precision:'YEAR',value:'2030'}},supported:true}];
    f.panel.render(f.view); f.ids.editorPlanningEntry.value = 'known'; f.ids.editorPlanningEntry.events.change();
    f.ids.editorPlanningReason.value = 'Remove this target'; f.ids.editorPlanningDelete.events.click();
    assert.equal(f.intents[0].kind, 'DELETE_PLANNING'); assert.equal(f.intents[0].planning.entryId, 'known');
});
test('selects profile by identity AND version', () => {
    const f = fixture();
    f.view.schema.planningProfiles.push({...f.view.schema.planningProfiles[0],version:'2'});
    f.panel.render(f.view); f.ids.editorPlanningProfile.value = 'go-live@2'; f.ids.editorPlanningProfile.events.change();
    for (const field of f.ids.editorPlanningFields.querySelectorAll()) field.value = field.dataset.planningField === 'precision' ? 'YEAR' : '2030';
    f.ids.editorPlanningForm.events.submit({preventDefault(){}});
    assert.equal(f.intents[0]?.planning.version,'2');
});
test('malformed namespace is visible and cannot be overwritten through the profile form', () => {
    const f = fixture(); f.view.planningInformation.R = [{entry:null,supported:false,problem:'INVALID_PLANNING_NAMESPACE'}];
    f.panel.render(f.view); f.ids.editorPlanningForm.events.submit({preventDefault(){}});
    assert.equal(f.intents.length,0); assert.equal(f.ids.editorPlanningSave.disabled,true);
    assert.equal(f.ids.editorPlanningStatus.textContent,'invalid');
});

// Run the production planning, focus and editor modules together: do not replace the panel's stage callback.
// Only browser rendering and the remote API boundary are fixtures, not retry logic.
async function editorFixture(conflictAt, history = [], serverUndo = history[0] || null, lifecycleOptions = null, configure = () => {}) {
    const resources = path.join(root, 'taxonomy-app/src/main/resources');
    const { panel, controls } = await architectureLensMarkup(resources, 'editorLens', 'editorArchitectureLensAction');
    const html = fs.readFileSync(path.join(resources, 'templates/architecture-editor.html'), 'utf8') + panel + controls;
    const ids = Object.fromEntries([...html.matchAll(/<([a-z0-9]+)\b[^>]*\bid="([^"]+)"/gi)]
        .map(([, tag, id]) => [id, new Element(tag)]));
    if (lifecycleOptions) ids.architectureLifecycle = new Element('section');
    if (lifecycleOptions?.startup) {
        for (const id of ['architectureWorkspace', 'architectureWorkingSource', 'architectureSnapshotSource',
            'architectureAnalysisSource', 'architectureSource', 'architectureWorkflow', 'architectureWorkspaceError',
            'architectureSourceDescription', 'workflowIdentity', 'workflowState', 'workflowExplanation']) ids[id] = new Element();
    }
    for (const node of Object.values(ids)) {
        node.scrollIntoView = () => {};
        node.showModal = function () { this.open = true; };
        node.close = function () { this.open = false; };
    }
    const context = { repositoryId:'test-repository', workspaceScopeKey:'test-workspace', branch:'main',
        commit:null, revision:1, actor:'test-user', writeMode:'PRIVATE_WORKSPACE' };
    const view = { mayEdit:true, document:{context, dsl:'', projectionState:'READY', history,
        historyTargets:{undo:serverUndo,redo:null}, versions:[], source:'WORKSPACE_REVISION'},
        schema:{elementTypes:[], relationTypes:[], relationStatuses:[], planningProfiles:[{id:'go-live', version:'1',
            fields:[{key:'precision',required:true,choices:['YEAR','DATE']}, {key:'value',required:true,choices:[]}]}]},
        model:{views:[], requirements:[{id:'R',title:'Original'}], elements:[], relations:[], evidence:[], packages:[]},
        scene:{nodes:[],edges:[]}, searchIndex:[], planningInformation:{R:[{supported:true, entry:{id:'launch',
            profile:'go-live', version:'1', origin:'MANUAL', values:{precision:'YEAR',value:'2030'}}}]} };
    configure(view);
    const previews = [], executions = [], loads = [], lifecycleReads = [], contextReads = [];
    let finishLifecycle, finishAdoptionPreview;
    const lifecycleResponse = lifecycleOptions?.deferred ? new Promise(resolve => { finishLifecycle = resolve; }) : null;
    const overview = {context:structuredClone(context), architectureTitle:'Reviewed architecture', source:'WORKSPACE_REVISION',
        projectionState:'READY', publicationState:'CHECKPOINTED', mayEdit:true, projects:[], requirements:[], dependencies:[]};
    let conflicted = false, sequence = 0;
    function conflict() {
        conflicted = true;
        context.revision = 2;
        throw Object.assign(new Error('Workspace revision moved'), {status:412,
            responseBody:{code:'REVISION_MOVED',expectedRevision:1,currentRevision:2}});
    }
    const api = {
        exportUrl: () => "/fixture-export",
        async load(scope, revision) { loads.push({scope:structuredClone(scope),revision}); return structuredClone(view); },
        async preview(command) {
            previews.push(structuredClone(command));
            if (conflictAt === 'preview' && !conflicted) conflict();
            assert.equal(command.context.revision, context.revision);
            return {context:structuredClone(context), change:{changes:[{id:'requirement:R',before:'old planning',after:'new planning'}]}};
        },
        async execute(command) {
            executions.push(structuredClone(command));
            if (conflictAt === 'execute' && !conflicted) conflict();
            assert.equal(command.context.revision, context.revision);
            context.revision++;
            return {context:structuredClone(context),projectionState:'READY'};
        }
    };
    const documentEvents = new Map();
    const document = {
        addEventListener(type, callback) { if (!documentEvents.has(type)) documentEvents.set(type, new Set()); documentEvents.get(type).add(callback); },
        removeEventListener(type, callback) { documentEvents.get(type)?.delete(callback); },
        dispatchEvent(event) { for (const callback of documentEvents.get(event.type) || []) callback(event); return true; },
        getElementById:id => {
        if(id==='architectureWorkspace' && !lifecycleOptions?.startup)return null; // Standalone fixture deliberately has no application shell.
        if(lifecycleOptions && !ids[id])return null;
        assert.ok(ids[id], `Production template is missing ${id}`);
        return ids[id];
    }, createElement:tag => new Element(tag), createTextNode:text => ({textContent:text}),
    querySelectorAll:selector => selector === '[data-architecture-lens-hover="editorLens"]' ? [ids.editorLensEnabled] : [],
    documentElement:{lang:'en'}, activeElement:null};
    ids.editorTree.ownerDocument = document;
    document.body=Object.assign(new EventTarget(), {
        querySelector:selector=>document.getElementById(selector.slice(1)),
        querySelectorAll:selector=>selector.startsWith('#editorForm input') ? [ids.editorTitle,ids.editorRationale] : []});
    if (lifecycleOptions?.startup) {
        ids.architectureWorkingSource.querySelector = document.body.querySelector;
        ids.architectureWorkingSource.querySelectorAll = document.body.querySelectorAll;
    }
    const window = {confirm:() => true, addEventListener:() => {}, ArchitectureEditorApi:api,
        TaxonomyI18n:{t:key => key, ready:() => Promise.resolve(), resolveUrl:value=>value, getLocale:()=> 'en'},
        ArchitectureEditorRenderer:() => ({render(){},select(){},focus(){},fit(){},presentFocus(){},setActive(){}})};
    const sandbox = vm.createContext({window,document,URL,URLSearchParams,AbortController,setTimeout,clearTimeout,
        CustomEvent:class {constructor(type,options){this.type=type;this.detail=options?.detail;}},
        crypto:{randomUUID:() => `00000000-0000-4000-8000-${String(++sequence).padStart(12,'0')}`},
        location:{href:'https://example.invalid/architecture/editor',search:''},
        history:{replaceState(){},pushState(){}}});
    let finishSession, finishContext;
    const repositoryContext = {contextId:'repository-context', branch:'main', commitId:null, mode:'EDITABLE'};
    if (lifecycleOptions) {
        window.location = sandbox.location = new URL('https://example.invalid/'
            + (lifecycleOptions.startup ? '?architectureSource=working&' : 'architecture/editor?')
            + 'repositoryId=test-repository&workspaceScopeKey=test-workspace&workspaceId=test-workspace&branch=main'
            + (lifecycleOptions.startup ? '#architecture' : ''));
        if (lifecycleOptions.adoption) {
            for (const [key, value] of Object.entries({sourceRepositoryId:'test-repository',
                sourceWorkspaceScopeKey:'__shared__',sourceBranch:'historical-source',sourceProjectId:'7',
                sourceRequirementId:'11',sourceRequirementVersionId:'44',sourceSnapshotId:'retained-snapshot'})) {
                window.location.searchParams.set(key,value);
            }
        }
        if (lifecycleOptions.startup) {
            window.__TaxonomyAnalysisSessionContext = {runtime:{workspaceId:null}};
            window.TaxonomyAnalysisSessionReady = new Promise(resolve => {finishSession=resolve;});
            sandbox.history.replaceState = sandbox.history.pushState = (_state,_title,url) => {
                window.location = sandbox.location = new URL(url,window.location);
            };
        }
        window.fetch = async (url, init) => {
            const target = new URL(url, window.location);
            if (target.pathname === '/api/architecture/editor') {
                loads.push({url:target, init});
                return Response.json(structuredClone(view));
            }
            if (target.pathname === '/api/context/current') {
                contextReads.push({url:target, init});
                return contextReads.length === 1 ? new Promise(resolve => {finishContext=resolve;}) : Response.json(repositoryContext);
            }
            if (target.pathname === '/api/architecture/editor/snapshot-adoptions/preview') {
                previews.push({url:target,init});
                return new Promise(resolve=>{finishAdoptionPreview=resolve;});
            }
            assert.equal(target.pathname, '/api/architecture/lifecycle');
            lifecycleReads.push({url:target, init});
            return lifecycleResponse || Response.json(overview);
        };
        canonicalFixture.install(sandbox, ['api/architecture-editor-api.js', 'api/architecture-lifecycle-api.js']);
        for (const script of ['shared/architecture-workflow.js', 'shared/application-chrome.js', 'shared/architecture-lifecycle.js']) {
            vm.runInContext(fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js', script), 'utf8'), sandbox);
        }
        if (lifecycleOptions.startup) {
            sandbox.TaxonomyI18n = window.TaxonomyI18n;
            sandbox.TaxonomyUtils = {escapeHtml:String};
            sandbox.setInterval = () => 1; sandbox.clearInterval = () => {};
            for (const script of ['api/workspace-api.js', 'versioning/taxonomy-context-bar.js']) {
                vm.runInContext(fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js', script), 'utf8'), sandbox);
            }
        }
    }
    vm.runInContext(fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js/architecture-focus.js'), 'utf8'), sandbox);
    vm.runInContext(source, sandbox);
    vm.runInContext(fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js/analysis-snapshot-adoption.js'), 'utf8'), sandbox);
    vm.runInContext(fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js/architecture-responsibility-tree.js'), 'utf8'), sandbox);
    vm.runInContext(fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js/architecture-editor.js'), 'utf8'), sandbox);
    if (lifecycleOptions?.startup) {
        vm.runInContext(fs.readFileSync(path.join(root, 'taxonomy-app/src/main/resources/static/js/shared/architecture-workspace.js'), 'utf8'), sandbox);
        window.TaxonomyContextBar.init('contextBar');
        await settleUi();
        return {ids, loads, lifecycleReads, contextReads, window, document,
            finishSession() {
                window.__TaxonomyAnalysisSessionContext.runtime.workspaceId = 'test-workspace';
                window.TaxonomyAnalysisSession = {whenInitialized:() => Promise.resolve(true),state:() => ({workspaceId:'test-workspace'})};
                finishSession(true);
            },
            finishContext:() => finishContext(Response.json(repositoryContext)),
            finishLifecycle:() => finishLifecycle(Response.json(overview))};
    }
    await settleUi();
    assert.equal(loads.length, 1);
    assert.equal(ids.editorPlanningActions.disabled, false, ids.editorError.textContent);
    ids.editorPlanningEntry.value = 'launch';
    ids.editorPlanningEntry.events.change();
    return {ids, previews, executions, loads, window, lifecycleReads, instance:document.body.__architectureEditor,
        finishLifecycle:() => finishLifecycle?.(Response.json(overview)),
        finishAdoptionPreview:() => finishAdoptionPreview(Response.json({fingerprint:'retained-preview',
            summary:{addedElements:[],reusedElements:[],addedRelations:[],reusedRelations:[],conflicts:[],differences:[]}})), document};
}

// All fixture promises resolve immediately; drain the real handlers without timed sleeps.
async function settleUi() { await new Promise(resolve => setImmediate(resolve)); }

test('publishing the loaded editor stand preserves its matching canonical lifecycle read', async () => {
    const f = await editorFixture(null, [], null, {});
    assert.equal(f.lifecycleReads.length, 1, 'The selected editor starts one matching lifecycle overview');
    assert.equal(f.lifecycleReads[0].init.signal.aborted, false, 'Publishing the editor must not cancel its own overview');
    assert.equal(f.window.TaxonomyArchitectureLifecycle.state()?.context.revision, 1,
        'The real lifecycle must display the same loaded stand as the editor');
    assert.equal(f.window.TaxonomyAppChrome.getContext().architecture.title, 'Reviewed architecture');
    assert.equal(f.ids.architectureLifecycle.hidden, false);
    assert.equal(f.ids.architectureEditor.attributes['aria-busy'], 'false');
    assert.equal(f.ids.editorError.hidden, true);
    assert.equal(f.lifecycleReads[0].url.searchParams.get('repositoryId'), 'test-repository');
    assert.equal(f.lifecycleReads[0].url.searchParams.get('workspaceId'), 'test-workspace');
    assert.equal(f.lifecycleReads[0].url.searchParams.get('branch'), 'main');
    assert.equal(f.lifecycleReads[0].url.searchParams.get('revision'), '1');
});

test('confirming the same editor revision keeps its pending snapshot adoption preview current', async () => {
    const f=await editorFixture(null,[],null,{deferred:true,adoption:true});
    assert.equal(f.ids.adoptionPreview.disabled,false,'The editable target exposes its frozen-source preview');
    const preview=f.ids.adoptionPreview.events.click();
    await settleUi();
    assert.equal(f.previews.length,1);
    assert.equal(f.previews[0].init.signal.aborted,false);
    f.finishLifecycle();await settleUi();
    assert.equal(f.window.TaxonomyArchitectureLifecycle.state()?.context.revision,1);
    assert.equal(f.previews[0].init.signal.aborted,false,
        'Confirming the same exact revision must not invalidate the preview by relabeling its stand');
    f.finishAdoptionPreview();await preview;
    assert.equal(f.ids.adoptionAccept.disabled,false,'The retained preview can be accepted explicitly');
});

test('a real branch departure still cancels a pending snapshot adoption preview', async () => {
    const f=await editorFixture(null,[],null,{adoption:true});
    const preview=f.ids.adoptionPreview.events.click();
    await settleUi();
    assert.equal(f.previews.length,1);
    f.window.TaxonomyAppChrome.updateContext({architecture:{branch:'other',modelStand:null}},'working');
    assert.equal(f.previews[0].init.signal.aborted,true);
    f.finishAdoptionPreview();await preview;
    assert.equal(f.ids.adoptionAccept.disabled,true,'A preview from the departed stand cannot be accepted');
});

test('a later branch change still aborts the editors pending canonical lifecycle read', async () => {
    const f = await editorFixture(null, [], null, {deferred:true});
    assert.equal(f.lifecycleReads.length, 1);
    assert.equal(f.lifecycleReads[0].init.signal.aborted, false, 'The own publication must settle before the read is captured');
    f.window.TaxonomyArchitectureWorkflow.replaceScope({repositoryId:'test-repository', workspaceScopeKey:'test-workspace', branch:'other'});
    f.window.TaxonomyAppChrome.updateContext({architecture:{branch:'other',modelStand:null}}, 'working');
    assert.equal(f.lifecycleReads[0].init.signal.aborted, true, 'An actual later branch departure still cancels the request');
    f.finishLifecycle();
    await settleUi();
    assert.equal(f.window.TaxonomyArchitectureLifecycle.state(), null, 'Late evidence cannot restore the departed stand');
    assert.equal(f.window.TaxonomyAppChrome.getContext().architecture.branch, 'other');
});

test('the first repository context is confirmed before Working publishes its pending lifecycle overview', async () => {
    const f = await editorFixture(null, [], null, {startup:true, deferred:true});
    assert.equal(f.loads.length, 0);
    f.finishSession(); await settleUi();
    assert.equal(f.contextReads.length, 1, 'The first repository context must be requested after the retained session');
    f.finishContext(); await settleUi();
    assert.equal(f.loads.length, 1);
    assert.equal(f.lifecycleReads.length, 1);
    f.finishLifecycle(); await settleUi();
    assert.equal(f.window.TaxonomyArchitectureLifecycle.state()?.context.revision, 1,
        'The initial ContextRef must not revoke the lifecycle read started by the actual editor publication');
    assert.equal(f.window.TaxonomyAppChrome.getContext().architecture.modelStand, 'editor.revision · editor.lastCheckpoint');
    assert.equal(f.ids.editorNew.disabled, false);
    assert.equal(f.ids.architectureLifecycle.hidden, false);
});

test('quick undo uses the existing server preview and waits for explicit acceptance', async () => {
    const visible = {operationId:'visible-operation',actor:'test-user',kind:'UNDO',
        revision:2,occurredAt:'now',rationale:'Already undone'};
    const selectedByServer = {operationId:'operation-1',actor:'test-user',kind:'UpdateElement',
        revision:1,occurredAt:'now',rationale:'Update system'};
    const f = await editorFixture(null, [visible], selectedByServer);
    assert.equal(f.ids.editorQuickUndo.disabled, false);
    assert.equal(f.ids.editorQuickRedo.disabled, true);
    f.ids.editorQuickUndo.onclick();
    await settleUi();
    assert.equal(f.previews.length, 1);
    assert.equal(f.previews[0].kind, 'UNDO');
    assert.equal(f.previews[0].targetOperationId, 'operation-1');
    assert.equal(f.previews[0].metadata.rationale, 'editor.quickUndoReason');
    assert.equal(f.executions.length, 0);
    await f.ids.editorAccept.onclick();
    assert.deepEqual(f.executions[0], f.previews[0]);
});

test('quick undo protects an unaccepted draft before opening its preview', async () => {
    const f = await editorFixture(null, [{operationId:'operation-1',actor:'test-user',kind:'UpdateElement',
        revision:1,occurredAt:'now',rationale:'Update system'}]);
    f.ids.editorTitle.value = 'Unaccepted draft';
    f.window.confirm = () => false;
    f.ids.editorQuickUndo.onclick();
    await settleUi();
    assert.equal(f.previews.length, 0);
    assert.equal(f.ids.editorTitle.value, 'Unaccepted draft');
    f.window.confirm = () => true;
    f.ids.editorQuickUndo.onclick();
    await settleUi();
    assert.equal(f.previews.length, 1);
    f.ids.editorCancel.onclick();
    assert.equal(f.ids.editorTitle.value, 'Unaccepted draft');
    assert.equal(f.executions.length, 0);
});

test('refresh asks before discarding an unaccepted draft', async () => {
    const f = await editorFixture(null);
    f.ids.editorTitle.value = 'Unaccepted draft';
    f.window.confirm = () => false;
    f.ids.editorRefresh.onclick();
    await settleUi();
    assert.equal(f.loads.length, 1);
    assert.equal(f.ids.editorTitle.value, 'Unaccepted draft');
    f.window.confirm = () => true;
    f.ids.editorRefresh.onclick();
    await settleUi();
    assert.equal(f.loads.length, 2);
    assert.equal(f.ids.editorTitle.value, '');
});

for (const conflictAt of ['preview','execute']) {
    for (const generalReason of ['', 'Unrelated architecture edit']) {
        test(`planning ${conflictAt} conflict preserves its frozen reason with ${generalReason ? 'another' : 'an empty'} general reason`, async () => {
            await checkPlanningRetry(conflictAt, generalReason, false);
        });
    }
}
test('planning deletion preserves its frozen reason through an execute conflict', async () => {
    await checkPlanningRetry('execute', 'Unrelated architecture edit', true);
});

async function checkPlanningRetry(conflictAt, generalReason, deletion) {
    const f = await editorFixture(conflictAt);
    const reason = deletion ? 'Remove the superseded launch target' : 'Use the approved launch year';
    f.ids.editorRationale.value = generalReason;
    f.ids.editorPlanningReason.value = reason;
    if (deletion) f.ids.editorPlanningDelete.events.click();
    else {
        const value = f.ids.editorPlanningFields.querySelectorAll().find(field => field.dataset.planningField === 'value');
        value.value = '2031'; value.events.input();
        f.ids.editorPlanningForm.events.submit({preventDefault(){}});
    }
    await settleUi();
    assert.equal(f.previews.length, 1);
    const original = f.previews[0];
    assert.equal(original.kind, deletion ? 'DELETE_PLANNING' : 'SET_PLANNING');
    assert.equal(original.metadata.rationale, reason);
    if (conflictAt === 'execute') await f.ids.editorAccept.onclick();
    assert.equal(f.ids.editorReapply.hidden, false);
    assert.equal(f.ids.editorPreviewDialog.open, true);

    // Retry must use the accepted intent, not reread either mutable form field.
    f.ids.editorPlanningReason.value = 'An unsubmitted later draft';
    await f.ids.editorReapply.onclick();
    assert.equal(f.previews.length, 2);
    const retried = f.previews[1];
    assert.equal(retried.metadata.rationale, reason);
    assert.equal(retried.context.revision, 2);
    assert.equal(retried.context.workspaceScopeKey, original.context.workspaceScopeKey);
    assert.equal(retried.metadata.correlationId, original.metadata.correlationId);
    assert.equal(retried.metadata.causationId, original.metadata.commandId);
    assert.notEqual(retried.metadata.commandId, original.metadata.commandId);
    assert.deepEqual(retried.planning, original.planning);
    assert.equal(f.ids.editorAccept.disabled, false);
    assert.ok(f.ids.editorPreviewContext.textContent.includes(reason));
    assert.equal(f.executions.length, conflictAt === 'execute' ? 1 : 0, 'Reapply must not auto-accept');
    await f.ids.editorAccept.onclick();
    assert.deepEqual(f.executions.at(-1), retried, 'Acceptance must use exactly the re-reviewed command');
    assert.equal(f.ids.editorPreviewDialog.open, false);
    assert.equal(f.loads.length, 3, 'Initial load, conflict refresh and accepted-revision reload');
}


test('editor consumes explicit relation domains and prevents forbidden target previews', async () => {
    const f = await editorFixture(null, [], null, null, view => {
        view.schema.elementTypes=['CoreService','Capability','BusinessProcess'];
        view.schema.typeRoots={CoreService:'CR',Capability:'CP',BusinessProcess:'BP'};
        view.schema.relationTypes=['SUPPORTS','REALIZES','RELATED_TO'];
        view.schema.relationDomains={
            SUPPORTS:{defaultDomain:{state:'FORBIDDEN',roots:[]},sourceDomains:{CR:{state:'RESTRICTED',roots:['BP']}}},
            REALIZES:{defaultDomain:{state:'FORBIDDEN',roots:[]},sourceDomains:{CP:{state:'RESTRICTED',roots:['CR']}}},
            RELATED_TO:{defaultDomain:{state:'UNRESTRICTED',roots:[]},sourceDomains:{}}};
        view.model.elements=[{id:'S',type:'CoreService',title:'Service'},{id:'C',type:'Capability',title:'Capability'},{id:'P',type:'BusinessProcess',title:'Process'}];
        view.model.elements.forEach(e=>e.extensions={});
        view.scene.nodes=view.model.elements;view.searchIndex=view.model.elements.map(e=>({id:e.id,text:e.id}));
    });
    f.instance.select('S');
    assert.deepEqual(f.ids.editorRelationType.children.map(e=>e.value),['SUPPORTS','RELATED_TO']);
    f.ids.editorRelationType.value='SUPPORTS';f.ids.editorRelationType.events.change();
    const suggestions=f.ids.editorRelationForm.children.find(e=>e.tagName==='DATALIST');
    assert.deepEqual(suggestions.children.map(e=>e.value),['P']);
    f.ids.editorRelationTarget.value='C';f.ids.editorRelationForm.events.submit({preventDefault(){}});await settleUi();
    assert.equal(f.previews.length,0);assert.ok(f.ids.editorRelationTarget.validationMessage);
    f.ids.editorRelationTarget.value='P';f.ids.editorRelationForm.events.submit({preventDefault(){}});await settleUi();
    assert.equal(f.previews.length,1);assert.equal(f.previews[0].targetId,'P');
    f.ids.editorRelationType.value='RELATED_TO';f.ids.editorRelationType.events.change();
    assert.deepEqual(suggestions.children.map(e=>e.value),['S','C','P']);
});

for (const [sourceType,targetType] of [['CoreService','Process'],['CR','Process'],['CoreService','BP'],['CR','BP']]) {
    test(`relation domains resolve canonical named types and root aliases (${sourceType} -> ${targetType})`,async()=>{
        const f=await editorFixture(null,[],null,null,view=>{
            view.schema.typeRoots={CoreService:'CR',Process:'BP',Capability:'CP'};
            view.schema.relationTypes=['SUPPORTS','REALIZES','RELATED_TO'];
            view.schema.relationDomains={
                SUPPORTS:{defaultDomain:{state:'FORBIDDEN',roots:[]},sourceDomains:{CR:{state:'RESTRICTED',roots:['BP']}}},
                REALIZES:{defaultDomain:{state:'FORBIDDEN',roots:[]},sourceDomains:{}},
                RELATED_TO:{defaultDomain:{state:'UNRESTRICTED',roots:[]},sourceDomains:{}}};
            view.model.elements=[{id:'service',type:sourceType},{id:'process',type:targetType},{id:'unknown',type:'Unrecognized'}];
            view.model.elements.forEach(element=>element.extensions={});
            view.scene.nodes=view.model.elements;view.searchIndex=view.model.elements.map(element=>({id:element.id,text:element.id}));
        });
        f.instance.select('service');
        assert.deepEqual(f.ids.editorRelationType.children.map(item=>item.value),['SUPPORTS','RELATED_TO']);
        f.ids.editorRelationType.value='SUPPORTS';f.ids.editorRelationType.events.change();
        const targets=f.ids.editorRelationForm.children.find(item=>item.tagName==='DATALIST');
        assert.deepEqual(targets.children.map(item=>item.value),['process']);
        f.ids.editorRelationTarget.value='unknown';f.ids.editorRelationForm.events.submit({preventDefault(){}});await settleUi();
        assert.equal(f.previews.length,0);assert.ok(f.ids.editorRelationTarget.validationMessage);
        f.ids.editorRelationTarget.value='process';f.ids.editorRelationForm.events.submit({preventDefault(){}});await settleUi();
        assert.equal(f.previews.length,1);assert.equal(f.previews[0].targetId,'process');
        f.instance.select('unknown');
        assert.deepEqual(f.ids.editorRelationType.children.map(item=>item.value),['RELATED_TO']);
        assert.deepEqual(targets.children.map(item=>item.value),['service','process','unknown']);
    });
}
