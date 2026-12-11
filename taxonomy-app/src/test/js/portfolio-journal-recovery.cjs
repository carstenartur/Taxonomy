const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const tick = () => new Promise(resolve => setImmediate(resolve));
const source = () => readFileSync(path.resolve(__dirname, '../../main/resources/static/js/portfolio/portfolio-journal-recovery.js'), 'utf8');
function fixture(overrides = {}) {
    const all = [], events = new Map(), calls = [];
    function element(tag) {
        const listeners = new Map();
        const n = {tagName:tag, children:[], dataset:{}, attributes:{}, disabled:false, checked:false, textContent:'',
            append(...values){this.children.push(...values);}, appendChild(v){this.children.push(v);return v;},
            replaceChildren(...values){this.children=values;},
            setAttribute(k,v){this.attributes[k]=String(v);},
            addEventListener(k,fn){listeners.set(k,fn);},
            click(){return this.disabled?Promise.resolve():listeners.get('click')?.({target:this});},
            change(){return listeners.get('change')?.({target:this});},
            querySelectorAll(selector){return this.children.flatMap(c=>[...(c.tagName===selector?[c]:[]),...c.querySelectorAll(selector)]);}
        };all.push(n);return n;
    }
    const root=element('div'), document={createElement:element,addEventListener(k,fn){events.set(k,fn);}};
    const decision={itemId:11,attempt:1,requirementVersionId:17,continuationId:'retained-journal',continuationVersion:9,
        state:'PAUSED',available:true,queued:false,actions:['RETRY','SKIP'],questions:[
            {key:'question-1',nodes:['UA1','CR2'],error:'Provider outcome uncertain',attempts:1,skipped:false,outcomeUncertain:true}],
        ...overrides.decision};
    let allowed=overrides.allowed!==false;
    const api={getAnalysisRecovery:async(...args)=>{calls.push({kind:'GET',args});return overrides.read?overrides.read():decision;},
        recoverAnalysis:async(...args)=>{calls.push({kind:'POST',args});if(overrides.post) return overrides.post();return {id:'pass-1',status:'PENDING'};}};
    const window={addEventListener(k,fn){events.set(k,fn);}};vm.runInNewContext(source(),{window,document,AbortController});
    const view=window.TaxonomyPortfolioRecovery.attach({element:root,projectId:41,requirementId:7,locale:overrides.locale||'de',
        api,allowed:()=>allowed,onRecovered:async()=>calls.push({kind:'accepted'}),onObserved:async()=>calls.push({kind:'observed'})});
    const operation={operationId:'operation-1',status:'RUNNING',jobs:[{id:'pass-1',items:[
        {id:11,requirementId:7,requirementVersionId:17,attempt:1,status:'RUNNING',snapshotId:null},
        {id:12,requirementId:8,requirementVersionId:18,attempt:1,status:'RUNNING',snapshotId:null}]}]};
    view.update(operation);
    const buttons=()=>root.querySelectorAll('button');
    return {root,view,operation,decision,calls,buttons,all,events,setAllowed:v=>{allowed=v;view.update(operation);}};
}

test('restoration and polling perform no recovery request until an explicit read; only this requirement is inspected',async()=>{
    const f=fixture();f.view.update(f.operation);assert.deepEqual(f.calls,[]);
    await f.buttons()[0].click();
    assert.equal(f.calls.length,1);assert.deepEqual(Array.from(f.calls[0].args).slice(0,3),[41,'pass-1',11]);
    assert.equal(f.calls.some(c=>c.kind==='POST'),false);
});

test('uncertain questions require explicit selection and exactly one version-pinned recovery command',async()=>{
    const f=fixture();await f.buttons()[0].click();
    const retry=f.buttons().find(b=>b.dataset.recoveryAction==='RETRY');assert.ok(retry);assert.equal(retry.disabled,true);
    await retry.click();assert.equal(f.calls.some(c=>c.kind==='POST'),false);
    const check=f.root.querySelectorAll('input')[0];assert.equal(check.checked,false);check.checked=true;check.change();
    assert.equal(retry.disabled,false);await retry.click();
    const post=f.calls.find(c=>c.kind==='POST');assert.deepEqual(Array.from(post.args).slice(0,3),[41,'pass-1',11]);
    assert.deepEqual(JSON.parse(JSON.stringify(post.args[3])),{attempt:1,requirementVersionId:17,continuationId:'retained-journal',continuationVersion:9,action:'RETRY',questions:['question-1']});
    assert.equal(f.calls.filter(c=>c.kind==='POST').length,1);assert.equal(f.calls.filter(c=>c.kind==='accepted').length,1);
});

test('a saved partial snapshot permits a read and pins an explicit decision to its current identity', async () => {
    const f=fixture();
    const item=f.operation.jobs[0].items[0];
    Object.assign(item, {status:'PARTIAL', snapshotId:'saved-memory-snapshot'});
    f.view.update(f.operation);
    assert.deepEqual(f.calls, []);
    await f.buttons()[0].click();
    const choose=f.root.querySelectorAll('input')[0];
    choose.checked=true; choose.change();
    const old=f.buttons().find(b=>b.dataset.recoveryAction==='RETRY');
    item.snapshotId='superseding-snapshot';
    f.view.update(f.operation);
    await old.click();
    assert.equal(f.calls.filter(c=>c.kind==='POST').length, 0);
    await f.buttons()[0].click();
    const current=f.root.querySelectorAll('input')[0]; current.checked=true; current.change();
    await f.buttons().find(b=>b.dataset.recoveryAction==='SKIP').click();
    const posts=f.calls.filter(c=>c.kind==='POST');
    assert.equal(posts.length, 1);
    assert.equal(posts[0].args[3].snapshotId, 'superseding-snapshot');
    assert.deepEqual(Array.from(posts[0].args[3].questions), ['question-1']);
});

for (const status of ['RUNNING', 'PENDING', 'FAILED']) test(status + ': a follow-up with a retained snapshot can be inspected without overriding the server', async () => {
    const f=fixture({decision:{attempt:5, available:false, state:'RUNNING', actions:['CONTINUE'],
        reason:'The execution claim is still active'}});
    Object.assign(f.operation.jobs[0].items[0], {status, attempt:5, snapshotId:'previous-cycle-snapshot'});
    f.view.update(f.operation);
    assert.deepEqual(f.calls, []);
    assert.equal(f.buttons()[0].disabled, false, 'A saved earlier cycle must not hide journal inspection');
    await f.buttons()[0].click();
    assert.equal(f.calls.length, 1);
    assert.deepEqual(Array.from(f.calls[0].args).slice(0,3), [41,'pass-1',11]);
    assert.equal(f.buttons().some(button=>button.dataset.recoveryAction), false);
    assert.ok(f.all.some(node=>node.textContent==='The execution claim is still active'));
    assert.equal(f.calls.some(call=>call.kind==='POST'), false);
});

test('a stopped follow-up is recovered only with its reviewed attempt, journal version and retained snapshot', async () => {
    const f=fixture({decision:{attempt:5, state:'STOPPED', actions:['CONTINUE'], questions:[]}});
    Object.assign(f.operation.jobs[0].items[0], {attempt:5, snapshotId:'previous-cycle-snapshot'});
    f.view.update(f.operation);
    await f.buttons()[0].click();
    assert.equal(f.calls.some(call=>call.kind==='POST'), false);
    const action=f.buttons().find(button=>button.dataset.recoveryAction==='CONTINUE');
    assert.ok(action);
    await action.click();
    const posts=f.calls.filter(call=>call.kind==='POST');
    assert.equal(posts.length, 1);
    assert.deepEqual(Array.from(posts[0].args).slice(0,3), [41,'pass-1',11]);
    assert.deepEqual(JSON.parse(JSON.stringify(posts[0].args[3])), {attempt:5, requirementVersionId:17,
        continuationId:'retained-journal', continuationVersion:9, action:'CONTINUE', questions:[],
        snapshotId:'previous-cycle-snapshot'});
});

for (const changed of [{attempt:6}, {snapshotId:'newer-cycle-snapshot'}, {requirementVersionId:18}]) {
    test('a changed follow-up identity discards a pending recovery read: ' + JSON.stringify(changed), async () => {
        let finish;
        const f=fixture({decision:{attempt:5, state:'STOPPED', actions:['CONTINUE'], questions:[]},
            read:()=>new Promise(resolve=>{finish=resolve;})});
        const item=f.operation.jobs[0].items[0];
        Object.assign(item, {attempt:5, snapshotId:'previous-cycle-snapshot'});
        f.view.update(f.operation);
        const read=f.buttons()[0].click(); await tick();
        assert.equal(typeof finish, 'function', 'The explicit inspection must reach the server');
        Object.assign(item, changed); f.view.update(f.operation);
        finish(f.decision); await read;
        assert.equal(f.buttons().some(button=>button.dataset.recoveryAction), false);
        assert.equal(f.calls.some(call=>call.kind==='POST'||call.kind==='accepted'), false);
    });
}

for (const status of ['SUCCESS', 'CANCELLED']) test(status + ': a saved terminal snapshot is not a journal recovery candidate', async () => {
    const f=fixture();
    Object.assign(f.operation.jobs[0].items[0], {status, snapshotId:'terminal-snapshot'});
    f.view.update(f.operation);
    assert.equal(f.buttons()[0].disabled, true);
    await f.buttons()[0].click();
    assert.deepEqual(f.calls, []);
});

test('a follow-up without a newer interrupted budget cycle explains the server refusal in German', async () => {
    const f=fixture({decision:{attempt:5, available:false, actions:['CONTINUE'],
        reason:'The retained journal has no newer interrupted budget cycle for this snapshot'}});
    Object.assign(f.operation.jobs[0].items[0], {attempt:5, snapshotId:'previous-cycle-snapshot'});
    f.view.update(f.operation);
    await f.buttons()[0].click();
    assert.ok(f.all.some(node=>node.textContent==='Das gespeicherte Fragenjournal enthält zu diesem Teilstand keinen neueren unterbrochenen Fortsetzungslauf.'));
    assert.equal(f.buttons().some(button=>button.dataset.recoveryAction), false);
    assert.equal(f.calls.some(call=>call.kind==='POST'), false);
});

test('an active server claim is shown without a recovery mutation or client-side age override',async()=>{
    const f=fixture({decision:{available:false,state:'RUNNING',actions:[],reason:'The execution claim is still active'}});
    await f.buttons()[0].click();
    assert.equal(f.buttons().some(b=>b.dataset.recoveryAction),false);
    assert.ok(f.all.some(n=>n.textContent==='The execution claim is still active'));
    assert.equal(f.calls.some(c=>c.kind==='POST'),false);
});

test('a lost recovery response observes the saved decision and never retries the POST automatically',async()=>{
    const f=fixture({decision:{state:'STOPPED',actions:['CONTINUE'],questions:[]},post:async()=>{throw Error('Connection lost');}});
    await f.buttons()[0].click();await f.buttons().find(b=>b.dataset.recoveryAction==='CONTINUE').click();await tick();
    assert.equal(f.calls.filter(c=>c.kind==='POST').length,1);
    assert.equal(f.calls.filter(c=>c.kind==='GET').length,2);
    assert.equal(f.calls.some(c=>c.kind==='accepted'),false);
});

test('German stale-revision feedback preserves the decision boundary after a conflict', async () => {
    const f = fixture({locale: 'de', decision: {state: 'STOPPED', actions: ['CONTINUE'], questions: []},
        post: async () => {throw Object.assign(Error('A newer journal revision exists; refresh before deciding'), {status: 409});}});
    await f.buttons()[0].click();
    await f.buttons().find(button => button.dataset.recoveryAction === 'CONTINUE').click();
    assert.equal(f.calls.filter(call => call.kind === 'POST').length, 1);
    assert.ok(f.all.some(node => node.textContent.includes('Prüfen Sie die aktuelle Revision')));
});

test('changing the selected operation fences an outstanding read and old buttons',async()=>{
    let finish;const f=fixture({read:()=>new Promise(resolve=>{finish=resolve;})});
    const read=f.buttons()[0].click();await tick();
    f.view.update({...f.operation,operationId:'different-operation',jobs:[]});finish(f.decision);await read;
    assert.equal(f.buttons().some(b=>b.dataset.recoveryAction),false);
    assert.equal(f.calls.some(c=>c.kind==='POST'),false);
});

test('losing execution permission disables an already displayed recovery decision',async()=>{
    const f=fixture({decision:{state:'STOPPED',actions:['CONTINUE'],questions:[]}});await f.buttons()[0].click();
    const action=f.buttons().find(b=>b.dataset.recoveryAction==='CONTINUE');f.setAllowed(false);await action.click();
    assert.equal(f.calls.some(c=>c.kind==='POST'),false);
});

for(const locale of ['de','en'])test(locale+': skipping uncertain work states that gaps remain and never silently selects questions',async()=>{
    const f=fixture({locale});await f.buttons()[0].click();
    assert.ok(f.all.some(n=>locale==='de'?/Lücken/.test(n.textContent):/gaps/.test(n.textContent)));
    assert.ok(f.all.some(n=>locale==='de'?/erneute.*Modell|Modell.*erneut/i.test(n.textContent):/model.*again|repeat.*model/i.test(n.textContent)));
    assert.equal(f.root.querySelectorAll('input').every(i=>i.checked===false),true);
});

for (const status of ['CANCELLING','CANCELLED'])test(status+': an external cancellation invalidates displayed decisions',async()=>{
    const f=fixture({decision:{state:'STOPPED',actions:['CONTINUE'],questions:[]}});await f.buttons()[0].click();
    const old=f.buttons().find(b=>b.dataset.recoveryAction==='CONTINUE');f.view.update({...f.operation,status});await old.click();
    assert.equal(f.calls.some(c=>c.kind==='POST'),false);
    assert.equal(f.buttons().some(b=>b.dataset.recoveryAction),false);
});

test('an authentication failure invalidates displayed mutation authority',async()=>{
    const f=fixture({decision:{state:'STOPPED',actions:['CONTINUE'],questions:[]}});await f.buttons()[0].click();
    const old=f.buttons().find(b=>b.dataset.recoveryAction==='CONTINUE');f.events.get('taxonomy-api-auth-failure')();await old.click();
    assert.equal(f.calls.some(c=>c.kind==='POST'),false);assert.equal(old.disabled,true);
});

test('restoring a cached page does not revive permissions invalidated by authentication failure',async()=>{
    const f=fixture({decision:{state:'STOPPED',actions:['CONTINUE'],questions:[]}});await f.buttons()[0].click();
    const old=f.buttons().find(b=>b.dataset.recoveryAction==='CONTINUE');
    f.events.get('taxonomy-api-auth-failure')();f.events.get('pageshow')({persisted:true});await old.click();
    assert.equal(f.calls.some(c=>c.kind==='POST'),false);assert.equal(old.disabled,true);assert.equal(f.buttons()[0].disabled,true);
});

test('foreign queued decisions never claim admission or start status observation',async()=>{
    const f=fixture({decision:{itemId:999,queued:true}});await f.buttons()[0].click();
    assert.equal(f.calls.some(c=>c.kind==='observed'),false);
    assert.equal(f.all.some(n=>/wurde angenommen/.test(n.textContent)),false);
});

test('a matching queued decision starts read-only observation without replaying admission',async()=>{
    const f=fixture({decision:{queued:true,available:false}});await f.buttons()[0].click();
    assert.equal(f.calls.filter(c=>c.kind==='observed').length,1);
    assert.equal(f.calls.some(c=>c.kind==='POST'||c.kind==='accepted'),false);
});

test('a lost admission response follows operation status even when the worker has already advanced its attempt',async()=>{
    let reads=0;const f=fixture({decision:{state:'STOPPED',actions:['CONTINUE'],questions:[]},
        read:()=>++reads===1?f.decision:{...f.decision,attempt:2,queued:false,available:false},
        post:async()=>{throw Error('Connection lost');}});
    await f.buttons()[0].click();await f.buttons().find(b=>b.dataset.recoveryAction==='CONTINUE').click();
    assert.equal(f.calls.filter(c=>c.kind==='POST').length,1);assert.equal(f.calls.filter(c=>c.kind==='observed').length,1);
});

test('an obsolete POST completion cannot release the busy state of a newer read',async()=>{
    let rejectPost,finishRead,reads=0;const f=fixture({decision:{state:'STOPPED',actions:['CONTINUE'],questions:[]},
        read:()=>++reads===1?f.decision:new Promise(resolve=>{finishRead=resolve;}),
        post:()=>new Promise((_resolve,reject)=>{rejectPost=reject;})});
    await f.buttons()[0].click();const command=f.buttons().find(b=>b.dataset.recoveryAction==='CONTINUE').click();await tick();
    f.view.update({...f.operation,operationId:'operation-2'});const read=f.buttons()[0].click();await tick();
    rejectPost(Error('Old transport failed'));await command;assert.equal(f.buttons()[0].disabled,true);
    finishRead(f.decision);await read;assert.equal(f.buttons()[0].disabled,false);
    assert.equal(f.calls.filter(c=>c.kind==='POST').length,1);
});

test('the recovery API carries only the reviewed version pins and action through canonical CSRF transport',async()=>{
    const canonical=require('../../../../.github/scripts/canonical-api-fixture.cjs');
    const requests=[],window={location:{pathname:'/projects'}};
    const document={querySelector(selector){return selector.includes('_csrf_header')?{content:'X-CSRF-TEST'}:{content:'token'};}};
    canonical.install({window,document,URL,URLSearchParams,fetch:async(url,options)=>{requests.push({url,options});return {ok:true,status:202,json:async()=>({id:'job'})};}},['api/portfolio-api.js']);
    await window.TaxonomyPortfolioApi.getAnalysisRecovery(41,'job/key',11);
    await window.TaxonomyPortfolioApi.recoverAnalysis(41,'job/key',11,{attempt:1,requirementVersionId:17,continuationId:'journal',continuationVersion:9,action:'RETRY',questions:['q'],provider:'foreign',text:'replacement',available:true});
    assert.equal(requests[0].url,'/api/projects/41/analysis-jobs/job%2Fkey/items/11/recovery');
    assert.equal(requests[1].url,'/api/projects/41/analysis-jobs/job%2Fkey/items/11/recover');
    assert.equal(new Headers(requests[1].options.headers).get('X-CSRF-TEST'),'token');
    assert.deepEqual(JSON.parse(requests[1].options.body),{attempt:1,requirementVersionId:17,continuationId:'journal',continuationVersion:9,action:'RETRY',questions:['q']});
});
