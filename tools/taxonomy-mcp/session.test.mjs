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
async function start(read) {
    const dispatch = session(scope,read);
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
    const dispatch = await start(view);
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
