'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

class Element {
    constructor(tag = 'div') { this.tagName = tag.toUpperCase(); this.children = []; this.handlers = {}; this.dataset = {}; this.value = ''; this.hidden = false; }
    append(...children) { this.children.push(...children); }
    replaceChildren(...children) { this.children = children; }
    addEventListener(type, listener) { this.handlers[type] = listener; }
    focus() { this.focused = true; }
    async fire(type) { if (this.handlers[type]) await this.handlers[type](); }
}
const nodes = new Map();
const document = {getElementById(id) { if (!nodes.has(id)) nodes.set(id, new Element()); return nodes.get(id); }, createElement(tag) { return new Element(tag); }};
const el = id => document.getElementById(id);
const all = root => [root, ...root.children.flatMap(all)];
const source = {repositoryId:'repo',workspaceScopeKey:'__shared__',branch:'source',projectId:1,requirementId:2,requirementVersionId:3,snapshotId:'frozen'};
const context = {repositoryId:'repo',workspaceScopeKey:'copy',branch:'draft',revision:0,commit:'a'.repeat(40),actor:'alice',writeMode:'PRIVATE_WORKSPACE'};
const digest = 'b'.repeat(64);
const option = {block:{digest,blockId:'block',version:'1',title:'Continuity',instancePlan:{commit:'c'.repeat(40),semanticRevision:4,
    members:[{id:'portal',title:'Portal',code:'UA-1',interfaceElement:true},{id:'one',title:'One',code:'CR-2'},{id:'two',title:'Two',code:'CR-2'}],
    relations:[{sourceId:'portal',type:'USES',targetId:'one',status:'proposed'},{sourceId:'portal',type:'USES',targetId:'two',status:'rejected'}]}},
    interfaceTargets:{portal:[{id:'existing-a',title:'Existing A'},{id:'existing-b',title:'Existing B'}]}};
const requests = [], attempts = [], errors = [];
let accepted = 0, selectedView = null, deferredPreview = null;
const window = {TaxonomyArchitectureWorkflow:{adoptionSource:() => source},location:{href:'https://example.test/architecture/editor'}};
vm.runInNewContext(fs.readFileSync(process.argv[2], 'utf8'), {window,document,URL,Set,Map,Object,Boolean,JSON});
const api = {
    async previewAdoption(request) {
        requests.push(JSON.parse(JSON.stringify(request)));
        const result = {viewId:request.compositions ? request.compositions[0].instanceId === 'second-instance' ? 'analysis-second' : 'analysis-composed' : 'analysis-generic',
            fingerprint:'review-' + requests.length,summary:{addedElements:['one','two'],reusedElements:['existing-a'],addedRelations:['allowed','denied'],reusedRelations:[],conflicts:[],differences:[]},
            compositionOptions:[option],unresolvedDependencies:request.compositions ? [{sourceCode:'UA-1',relationType:'USES',targetCode:'CR-2',sourceCandidates:['existing-a'],targetCandidates:['one','two']}] : []};
        if (deferredPreview) return new Promise(resolve => { deferredPreview.complete = () => resolve(result); });
        return result;
    },
    async adoptSnapshot(request) {
        attempts.push(JSON.stringify(request));
        if (attempts.length === 1) throw Object.assign(new Error('Lost response'), {status:0});
        return {viewId:'analysis-composed',accepted:{replayed:true}};
    }
};
const createController = () => window.AnalysisSnapshotAdoption({api,t:(key,...args)=>key + (args.length ? ':' + args.join('|') : ''),metadata:()=>({commandId:'intent-' + requests.length}),
    selectedView:()=>selectedView,report:error=>errors.push(error),onAccepted:()=>{ accepted++; }});
let controller = createController();
function savedView(id, plans) {
    const extensions = {'x-analysis-repository-id':source.repositoryId,'x-analysis-workspace-scope':source.workspaceScopeKey,
        'x-analysis-branch':source.branch,'x-analysis-project-id':'1','x-analysis-requirement-id':'2',
        'x-analysis-requirement-version-id':'3','x-analysis-snapshot-id':source.snapshotId};
    if (plans !== undefined) extensions['x-analysis-instance-plans'] = typeof plans === 'string' ? plans : JSON.stringify(plans);
    return {id,extensions};
}
function update(revision, views) { controller.update({mayEdit:true,document:{context:{...context,revision}},model:{views}}); }

(async () => {
    controller.update({mayEdit:true,document:{context},model:{views:[]}});
    await el('adoptionPreview').fire('click');
    assert.equal(requests.length, 1);
    assert.equal(requests[0].compositions, undefined);
    assert.equal(el('adoptionAccept').disabled, false);
    let controls = all(el('adoptionCompositionOptions'));
    const checkbox = controls.find(item => item.type === 'checkbox');
    const binding = controls.find(item => item.tagName === 'SELECT');
    const name = controls.find(item => item.type === 'text');
    assert.equal(binding.value, '', 'Same-capability interface candidates must never be picked automatically');
    checkbox.checked = true; await checkbox.fire('change');
    assert.equal(el('adoptionAccept').hidden, true, 'Changing composition invalidates the old generic preview');
    assert.equal(el('adoptionPreview').disabled, true);
    binding.value = 'existing-a'; await binding.fire('change');
    name.value = 'reviewed-instance'; await name.fire('input');
    assert.equal(el('adoptionPreview').disabled, false);
    await el('adoptionPreview').fire('click');
    assert.deepEqual(requests[1].compositions, [{digest,instanceId:'reviewed-instance',interfaceBindings:{portal:'existing-a'}}]);
    assert.match(el('adoptionSummary').textContent, /adoption\.unresolvedInstances:1/);
    assert.match(el('adoptionSummary').textContent, /one, two/);
    assert.equal(el('adoptionAccept').disabled, false);
    await el('adoptionAccept').fire('click');
    assert.equal(errors.length, 1);
    assert.equal(el('adoptionCompositions').disabled, true, 'An uncertain acceptance retains the exact reviewed choice');
    await el('adoptionAccept').fire('click');
    assert.equal(attempts[0], attempts[1]);
    assert.equal(accepted, 1);
    update(1, []);
    assert.equal(el('adoptionCompositions').hidden, true, 'A new target revision clears old selection candidates');
    assert.equal(el('adoptionAccept').hidden, true);

    const original = requests[1].compositions;
    const first = savedView('analysis-composed', original);
    const secondSelection = [{digest,instanceId:'second-instance',interfaceBindings:{portal:'existing-b'}}];
    const second = savedView('analysis-second', secondSelection);
    selectedView = first.id;
    update(1, [first,second]);
    assert.equal(el('adoptionPreview').disabled, false, 'A saved selection can be reviewed before loading new candidate options');
    await el('adoptionPreview').fire('click');
    assert.deepEqual(requests.at(-1).compositions, original, 'Reopening the accepted view must retain the complete reviewed selection');
    assert.equal(el('adoptionCompositions').disabled, true, 'The original selection belongs to this immutable saved view');

    const changedInstallation = {id:'building-block-instance-reviewed-instance',extensions:{'x-block-bindings':JSON.stringify({portal:'existing-b'})}};
    update(2, [first,second,changedInstallation]);
    assert.equal(el('adoptionAccept').hidden, true, 'A new revision invalidates the previous preview');
    await el('adoptionPreview').fire('click');
    assert.deepEqual(requests.at(-1).compositions, original, 'Mutable installation bindings must never replace the saved original bindings');

    const attemptCount = attempts.length;
    selectedView = second.id;
    update(2, [first,second,changedInstallation]);
    assert.equal(el('adoptionAccept').hidden, true, 'Changing variants of the same source and context invalidates the prior preview');
    await el('adoptionAccept').fire('click');
    assert.equal(attempts.length, attemptCount, 'The preview for another variant cannot be accepted');
    await el('adoptionPreview').fire('click');
    assert.deepEqual(requests.at(-1).compositions, secondSelection);

    deferredPreview = {};
    const inFlight = controller.showPreview();
    selectedView = first.id;
    update(2, [first,second]);
    deferredPreview.complete(); deferredPreview = null;
    await inFlight;
    assert.equal(el('adoptionAccept').hidden, true, 'An old in-flight variant preview cannot restore its pending acceptance');
    await el('adoptionPreview').fire('click');
    assert.deepEqual(requests.at(-1).compositions, original);

    controller = createController();
    update(2, [first,second,changedInstallation]);
    await el('adoptionPreview').fire('click');
    assert.deepEqual(requests.at(-1).compositions, original, 'Opening the saved view in a fresh controller restores only its frozen selection');

    const multiple = savedView(first.id, original.concat([{digest,instanceId:'another-instance',interfaceBindings:{portal:'existing-b'}}]));
    update(2, [multiple]);
    await el('adoptionPreview').fire('click');
    assert.equal(requests.at(-1).compositions.length, 2, 'Two retained instances of the same block digest must not collapse');
    const inconsistent = savedView(first.id, secondSelection), errorCount = errors.length;
    update(2, [inconsistent]);
    await el('adoptionPreview').fire('click');
    assert.equal(errors.length, errorCount + 1);
    assert.match(errors.at(-1).message, /adoption\.compositionViewChanged/);
    assert.equal(el('adoptionAccept').hidden, true, 'A reconstructed selection producing a different view cannot be accepted as reopening');

    const generic = savedView('analysis-generic');
    selectedView = generic.id; update(2, [generic]);
    await el('adoptionPreview').fire('click');
    assert.equal(requests.at(-1).compositions, undefined, 'Historical generic views retain their original behavior');
    for (const incomplete of [[{digest,instanceId:'reviewed-instance'}], '{', [], [{digest,instanceId:'reviewed-instance',interfaceBindings:null}]]) {
        const legacy = savedView('analysis-legacy-composed', incomplete);
        selectedView = legacy.id; update(2, [legacy]);
        const count = requests.length;
        assert.equal(el('adoptionPreview').disabled, true, 'Incomplete saved composition metadata must not become a generic request');
        await el('adoptionPreview').fire('click');
        assert.equal(requests.length, count);
        assert.match(all(el('adoptionCompositionOptions')).map(node => node.textContent || '').join(' '), /adoption\.compositionUnavailable/);
    }
    console.log('Explicit selection, exact retry, saved-view reopening, revision and variant invalidation, and legacy refusal verified.');
})().catch(error => { console.error(error); process.exitCode = 1; });
