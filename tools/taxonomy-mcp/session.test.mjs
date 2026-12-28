import {test} from 'node:test';
import assert from 'node:assert/strict';
import {session} from './session.mjs';

const scope = {actor:'reader', repositoryId:'repo', workspaceScopeKey:'room', branch:'main'};
const commitA = 'a'.repeat(40), commitB = 'b'.repeat(40);
function view(commit = commitB) {
    return {context:{...scope, commit, revision:1}, projectionState:'READY', architectureTitle:'Test',
        requirements:[{id:'REQ-006', title:'Chat', text:'Emergency chat', version:commit === commitA ? 1 : 2,
            realization:{state:'REVIEW_REQUIRED', changedDependencies:['element:auth'],
                reviewed:{actor:'private-reviewer',dependencies:[{id:'element:auth'}]}}}],
        dependencies:[{kind:'element',id:'element:auth',title:'Emergency identity'}]};
}
const message = (method,params) => ({jsonrpc:'2.0',id:1,method,params});
const call = (name,args) => message('tools/call',{name,arguments:args});
async function start(read,preview) {
    const dispatch = session(scope,read,preview);
    assert.equal((await dispatch(message('tools/list'))).error.code,-32002);
    await dispatch(message('initialize',{protocolVersion:'2025-11-25'}));
    await dispatch({jsonrpc:'2.0',method:'notifications/initialized'});
    return dispatch;
}
test('tools are read-only and refuse scope changes or unrecognized commands before any read',async () => {
    let count = 0;
    const dispatch = await start(() => { count++; return view(); });
    const list = (await dispatch(message('tools/list'))).result.tools;
    assert.equal(list.length,6);
    assert.ok(list.every(t => t.annotations.readOnlyHint));
    for (const msg of [call('architectureContext',{branch:'other'}), call('applyArchitectureChange',{}),
        call('compareCheckpoints',{before:'main',after:commitB}),call('searchRequirements',{query:' '})]) {
        assert.equal((await dispatch(msg)).error.code,-32602);
    }
    assert.equal(count,0);
});
test('all calls are scoped and the result omits the private review record',async () => {
    const dispatch = await start(commit => commit ? checkpoint(commit) : view());
    for (const [name,args] of [['architectureContext',{}], ['searchComponents',{query:'AUTH'}],
        ['searchRequirements',{query:'chat'}], ['reviewImpact',{requirementId:'REQ-006'}],
        ['reviewFindings',{}], ['compareCheckpoints',{before:commitA,after:commitB}]]) {
        const {result} = await dispatch(call(name,args));
        assert.equal(result.isError,false);
        const text = result.content[0].text;
        assert.ok(!text.includes('private-reviewer'));
        const value = JSON.parse(text);
        if (name === 'reviewImpact') assert.deepEqual(value.changed,['element:auth']);
        else if (name === 'architectureContext') assert.equal(value.requirements,1);
        else assert.equal(value.total,1);
    }
});
test('revocation, changed identities and mismatched versions disclose no stale data',async () => {
    let allowed = true;
    const dispatch = await start(() => {
        if (!allowed) throw Error('private-error');
        return view();
    });
    const request = call('architectureContext',{});
    assert.equal((await dispatch(request)).result.isError,false);
    allowed = false;
    const denied = await dispatch(request);
    assert.equal(denied.result.isError,true);
    assert.ok(!JSON.stringify(denied).includes('private-error'));
    for (const key of Object.keys(scope)) {
        const wrong = await start(() => ({...view(), context:{...view().context,[key]:'other'}}));
        assert.equal((await wrong(request)).result.isError,true);
    }
    const moved = await start(() => view(commitB));
    assert.equal((await moved(call('compareCheckpoints',{before:commitA,after:commitB}))).result.isError,true);
});

const proposal = {baseCommit:commitB, revision:1, requirementId:'REQ-006',
    evidenceQuote:'Emergency chat', rationale:'Maintain service during outages',
    elementId:'chat', elementType:'Component', title:'Emergency channel',
    existingElement:'element:auth', direction:'toExisting', relationType:'USES'};
const prepareCall = changes => call('prepareArchitectureChange',{...proposal,...changes});
function editable() {
    const current = view();
    current.context.writeMode = 'PRIVATE_WORKSPACE';
    current.requirements[0].contentHash = 'c'.repeat(64);
    return {...current, publicationState:'CHECKPOINTED', mayEdit:true};
}
function previewResult() {
    return {context:editable().context, fingerprint:'d'.repeat(64),
        changes:['element:chat','relation:chat USES auth','mapping:REQ-006 -> chat']
            .map(id => ({id, before:null, after:'added ' + id}))};
}

test('preview is opt-in and accepts neither approvals nor client-supplied scope',async () => {
    let calls = 0;
    const read = () => { calls++; return editable(); };
    const off = await start(read);
    assert.equal((await off(prepareCall())).error.code,-32602);
    const on = await start(read,previewResult);
    assert.equal((await on(message('tools/list'))).result.tools.length,7);
    for (const invalid of [{approved:true},{context:{}},{revision:-1},{revision:'1'},{revision:1.5},
            {elementId:'bad id'},{direction:'reverse'},{existingElement:'auth'},{relationType:'ANY'},
            {evidenceQuote:' '},{baseCommit:'HEAD'},{previewFingerprint:'token'}]) {
        assert.equal((await on(prepareCall(invalid))).error.code,-32602);
    }
    assert.equal((await on(call('applyArchitectureChange',proposal))).error.code,-32602);
    assert.equal(calls,0);
});
test('preview returns only the pinned evidence and three typed additions in either direction',async () => {
    for (const direction of ['fromExisting','toExisting']) {
        const current = editable();
        const original = JSON.stringify(current);
        const sent = [];
        const on = await start(() => current, request => {
            sent.push(request);
            const result = previewResult();
            if (direction === 'fromExisting') result.changes[1].id = 'relation:auth USES chat';
            return result;
        });
        const search = await on(call('searchRequirements',{query:'REQ-006'}));
        const evidenceQuote = JSON.parse(search.result.content[0].text).rows[0].excerpt;
        const reply = await on(prepareCall({direction,evidenceQuote}));
        assert.equal(reply.result.isError,false);
        assert.equal(sent.length,1);
        assert.equal(sent[0].relation.sourceId,direction === 'fromExisting' ? 'auth' : 'chat');
        assert.equal(sent[0].relation.targetId,direction === 'fromExisting' ? 'chat' : 'auth');
        assert.deepEqual(sent[0].allocation,{requirementId:'REQ-006',elementId:'chat'});
        assert.equal(sent[0].previewFingerprint,null);
        assert.ok(sent[0].metadata.rationale.includes('Emergency chat'));
        const value = JSON.parse(reply.result.content[0].text);
        assert.equal(value.approved,false);
        assert.equal(value.baseCommit,commitB);
        assert.equal(value.revision,1);
        assert.equal(value.targetBranch,'main');
        assert.equal(value.validation.editorPreviewPassed,true);
        assert.equal(value.evidence.version,2);
        assert.equal(value.evidence.contentHash,'c'.repeat(64));
        assert.deepEqual(value.changes.map(c => c.kind),['element','relation','mapping']);
        assert.equal(JSON.stringify(current),original);
    }
});
test('stale, dirty, unauthorized and unsupported selections never reach the editor',async () => {
    let count = 0;
    const preview = () => { count++; return previewResult(); };
    for (const change of [{mayEdit:false},{mayEdit:'false'},{publicationState:'CHECKPOINT_REQUIRED'},
            {projectionState:'STALE'},{requirements:[]},{dependencies:[]},
            {context:{...editable().context,writeMode:'READ_ONLY'}}]) {
        const on = await start(() => ({...editable(),...change}),preview);
        assert.equal((await on(prepareCall())).result.isError,true);
    }
    const on = await start(editable,preview);
    for (const change of [{revision:2},{baseCommit:commitA},{evidenceQuote:'unrelated'},
            {existingElement:'element:unknown'},{elementId:'auth'}]) {
        assert.equal((await on(prepareCall(change))).result.isError,true);
    }
    assert.equal(count,0);
});
test('revocation and inconsistent preview responses fail without disclosing the response',async () => {
    const wrong = previewResult();
    wrong.changes[1].id = 'relation:auth USES chat';
    for (const change of [wrong,{fingerprint:'invalid'},{changes:[]},
            ...Object.keys(editable().context).map(key => ({context:{...editable().context,[key]:'other'}})),null]) {
        const on = await start(editable,() => {
            if (!change) throw Error('private-error');
            return {...previewResult(),...change};
        });
        const reply = await on(prepareCall());
        assert.equal(reply.result.isError,true);
        assert.ok(!JSON.stringify(reply).includes('private-error'));
        assert.ok(!JSON.stringify(reply).includes('Emergency chat'));
    }
});

function checkpoint(commit) {
    const snapshot = view(commit);
    snapshot.context.writeMode = 'READ_ONLY';
    snapshot.context.revision = 0;
    return {...snapshot, source:'GIT_CHECKPOINT', projectionState:'HISTORICAL', mayEdit:false};
}
function frozen(commit, dependencies, changed = []) {
    const snapshot = checkpoint(commit);
    const row = snapshot.requirements[0];
    row.version = 2;
    row.realization = {
        state:changed.length ? 'REVIEW_REQUIRED' : 'COMPLETE',
        reviewed:{actor:'private-reviewer', rationale:'private-reason', requirementVersion:2,
            status:'COMPLETE', dependencies}, changedDependencies:changed
    };
    return snapshot;
}
async function comparison(first, second) {
    const dispatch = await start(commit => commit === commitA ? first : second);
    const response = await dispatch(call('compareCheckpoints',{before:commitA,after:commitB}));
    assert.equal(response.result.isError,false);
    const text = response.result.content[0].text;
    assert.ok(!text.includes('private-reviewer') && !text.includes('private-reason'));
    return JSON.parse(text);
}
test('a replaced path and refreshed evidence remain visible with unchanged text and status',async () => {
    const old = {id:'relation:chat USES auth',hash:'a'.repeat(64)};
    const next = {id:'relation:backup USES auth',hash:'b'.repeat(64)};
    const auth = {id:'element:auth',hash:'c'.repeat(64)};
    const first = frozen(commitA,[old,auth]);
    const second = frozen(commitB,[{...auth,hash:'d'.repeat(64)},next]);
    const diff = await comparison(first,second);
    assert.equal(diff.total,1);
    const row = diff.rows[0];
    assert.equal(row.textChanged,false);
    assert.equal(row.before.state,'COMPLETE');
    assert.equal(row.after.state,'COMPLETE');
    assert.deepEqual(row.evidence.added,[next.id]);
    assert.deepEqual(row.evidence.removed,[old.id]);
    assert.deepEqual(row.evidence.updated,[auth.id]);
    assert.equal((await comparison(first,frozen(commitB,[auth,old]))).total,0);
});
test('a second broken dependency is visible even if review was already required',async () => {
    const ids = ['element:auth','relation:chat USES auth'];
    const deps = ids.map(id => ({id,hash:'a'.repeat(64)}));
    const first = frozen(commitA,deps,[ids[0]]);
    const second = frozen(commitB,deps,ids);
    const diff = await comparison(first,second);
    assert.equal(diff.total,1);
    assert.deepEqual(diff.rows[0].evidence.staleBefore,[ids[0]]);
    assert.deepEqual(diff.rows[0].evidence.staleAfter,ids);
    assert.equal(diff.rows[0].after.state,'REVIEW_REQUIRED');
});
test('path suggestions stay separate from recorded evidence and report partial discovery',async () => {
    const request = call('reviewImpact',{requirementId:'REQ-006'});
    const current = view();
    const dispatch = await start(() => current);
    const impact = async () => JSON.parse((await dispatch(request)).result.content[0].text);
    assert.equal((await impact()).candidatePaths.available,false);
    const path = {requirementId:'REQ-006', elementId:'auth', includesUnacceptedRelation:true,
        dependencyIds:['mapping:REQ-006 -> send','relation:chat SUPPORTS send','relation:chat USES auth']};
    current.impactPaths = {truncated:true, candidates:[path,{...path,requirementId:'OTHER',elementId:'private'}]};
    const result = await impact();
    assert.deepEqual(result.recorded,['element:auth']);
    assert.equal(result.candidatePaths.total,1);
    assert.equal(result.candidatePaths.truncated,true);
    assert.equal(result.candidatePaths.rows[0].includesUnacceptedRelation,true);
    assert.deepEqual(result.candidatePaths.rows[0].dependencyIds,path.dependencyIds);
    assert.ok(!JSON.stringify(result).includes('private'));
    current.impactPaths = {truncated:false,candidates:Array(51).fill(path)};
    const bounded = (await impact()).candidatePaths;
    assert.equal(bounded.total,51);
    assert.equal(bounded.rows.length,50);
    assert.equal(bounded.truncated,true);
});

test('a live overlay at the requested Git head is not a historical snapshot',async () => {
    const request = call('compareCheckpoints',{before:commitA,after:commitB});
    for (const patch of [{source:'WORKSPACE_REVISION'}, {projectionState:'READY'}, {mayEdit:true},
            {context:{...checkpoint(commitB).context,writeMode:'PRIVATE_WORKSPACE'}}]) {
        const dispatch = await start(commit => commit === commitA ? checkpoint(commit) :
            {...checkpoint(commit),...patch});
        const response = await dispatch(request);
        assert.equal(response.result.isError,true);
        assert.ok(!JSON.stringify(response).includes('REQ-006'));
    }
});
