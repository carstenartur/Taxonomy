import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFile} from 'node:fs/promises';
import canonicalFixture from './canonical-api-fixture.cjs';
const root=new URL('../../taxonomy-app/src/main/resources/static/js/',import.meta.url);
test('building-block catalogue and mutations retain exact target pins and never retry writes automatically', async () => {
    const calls = [], window = {TaxonomyApiClient:{
        getJson:async(url,policy) => { calls.push({url,policy}); return {}; },
        request:async(url,options,policy) => { calls.push({url,options,policy}); return {json:async()=>({})}; }
    }};
    vm.runInNewContext(await readFile(new URL('api/architecture-editor-api.js',root),'utf8'),{window,URLSearchParams});
    const scope={repositoryId:'target',workspaceId:'private target',workspaceScopeKey:'private target',branch:'draft/a',revision:7};
    await window.ArchitectureEditorApi.buildingBlockSources(scope);
    await window.ArchitectureEditorApi.buildingBlockInstallations(scope);
    await window.ArchitectureEditorApi.buildingBlockCatalogue(scope,{sourceRepositoryId:'source repo',sourceBranch:'main/review',sourceCommit:'a'.repeat(40)});
    const sourceUrl=new URL(calls[2].url,'https://example.test');
    assert.equal(sourceUrl.searchParams.get('sourceRepositoryId'),'source repo');
    assert.equal(sourceUrl.searchParams.get('sourceBranch'),'main/review');
    assert.equal(sourceUrl.searchParams.get('sourceCommit'),'a'.repeat(40));
    for (const [method,path,accept] of [
        ['previewBuildingBlockPublication','publications/preview',false],['publishBuildingBlock','publications',true],
        ['previewBuildingBlockInstallation','installations/preview',false],['installBuildingBlock','installations',true],
        ['previewBuildingBlockPolicy','policies/preview',false],['setBuildingBlockPolicy','policies',true]
    ]) {
        await window.ArchitectureEditorApi[method]({context:scope,previewFingerprint:'review'});
        const call=calls.at(-1);
        assert.equal(new URL(call.url,'https://example.test').pathname,'/api/architecture/editor/building-blocks/'+path);
        assert.equal(call.options.headers['If-Match'],'"workspace-revision-7"');
        assert.equal(call.options.method,'POST'); assert.equal(call.policy.retries,0);
        assert.equal(Boolean(call.policy.preservePreconditionFailure),accept);
    }
    for (const call of calls) {
        const url=new URL(call.url,'https://example.test');
        assert.equal(url.searchParams.get('workspaceId'),'private target');
        assert.equal(url.searchParams.get('repositoryId'),'target');
        assert.equal(call.policy.pinnedWorkspaceId,'private target');
    }
});
test('building-block inventory retains a historical Git commit and the explicit empty central-workspace pin',async()=>{
    const calls=[],window={TaxonomyApiClient:{getJson:async(url,policy)=>{calls.push({url,policy});return {};}}};
    vm.runInNewContext(await readFile(new URL('api/architecture-editor-api.js',root),'utf8'),{window,URLSearchParams});
    const commit='a'.repeat(40),scope={repositoryId:'source',workspaceScopeKey:'__shared__',branch:'main',
        commit,revision:0,writeMode:'READ_ONLY'};
    await window.ArchitectureEditorApi.buildingBlockInstallations(scope);
    const url=new URL(calls[0].url,'https://example.test');
    assert.equal(url.searchParams.get('commit'),commit);
    assert.equal(url.searchParams.has('revision'),false);
    assert.equal(url.searchParams.get('workspaceId'),'');
    assert.equal(calls[0].policy.pinnedWorkspaceId,'');
});
for(const basePath of ['', '/taxonomy'])for(const namedRouting of [false,true])test(`event streams retain exact workspace pins under ${basePath || '/'} (named routing ${namedRouting})`,async()=>{
    const calls=[],context=vm.createContext({URL,URLSearchParams});context.window=context;
    context.location={href:'https://example.test'+basePath+'/',origin:'https://example.test'};
    context.TaxonomyState={};
    context.TaxonomyI18n={getBasePath:()=>basePath,resolveUrl:value=>typeof value==='string'&&value.startsWith('/')&&!value.startsWith('//')
        &&basePath&&!value.startsWith(basePath+'/')?basePath+value:value};
    function NativeEventSource(url,options){this.url=String(url);this.options=options;calls.push(this);}
    Object.assign(NativeEventSource,{CONNECTING:0,OPEN:1,CLOSED:2});context.EventSource=NativeEventSource;
    vm.runInContext(await readFile(new URL('core/taxonomy-analysis-session-core.js',root),'utf8'),context);
    const C=context.__TaxonomyAnalysisSessionContext,install=C.installWorkspaceEventSourceRouting;
    if(namedRouting)vm.runInContext(await readFile(new URL('core/taxonomy-analysis-session-api-routing.js',root),'utf8'),context);
    assert.equal(C.installWorkspaceEventSourceRouting,install,'One module owns event-stream routing');
    C.runtime.workspaceId='analysis-A';install();install();
    const options={withCredentials:true};
    new context.EventSource('/api/analysis/events?last=4',options);
    new context.EventSource('/api/analysis/events?workspaceId=working-B');
    new context.EventSource('/api/analysis/events?workspaceId=');
    new context.EventSource('https://other.example/api/events');
    new context.EventSource('/health');
    const urls=calls.map(call=>new URL(call.url,context.location.href));
    assert.equal(urls[0].pathname,basePath+'/api/analysis/events');
    assert.equal(urls[0].searchParams.get('last'),'4');assert.equal(urls[0].searchParams.get('workspaceId'),'analysis-A');
    assert.equal(urls[1].searchParams.get('workspaceId'),'working-B');
    assert.equal(urls[2].searchParams.get('workspaceId'),'');
    assert.equal(urls[3].searchParams.has('workspaceId'),false);assert.equal(urls[4].searchParams.has('workspaceId'),false);
    assert.equal(calls[0].options,options);assert.equal(context.EventSource.OPEN,1);assert.ok(calls[0] instanceof NativeEventSource);
});
for(const selected of ['working-B','__shared__'])test(`architecture requests retain ${selected} while analysis stays in private A`,async()=>{
    const calls=[],context=vm.createContext({URL,URLSearchParams});context.window=context;
    context.location={href:'https://example.test/taxonomy/',origin:'https://example.test'};
    context.TaxonomyI18n={getBasePath:()=>'/taxonomy',resolveUrl:p=>p.startsWith('/taxonomy/')?p:'/taxonomy'+p,t:key=>key};
    context.__TaxonomyAnalysisSessionContext={runtime:{workspaceId:'analysis-A'}};
    context.TaxonomyApiClient={
        request:(url,options,policy)=>{calls.push({url,options,policy});return Promise.resolve({json:()=>Promise.resolve({})});},
        getJson:(url,options)=>{calls.push({url,options});return Promise.resolve({});},
        sendJson:(url,body)=>{calls.push({url,body});return Promise.resolve({});}
    };
    for(const file of ['core/taxonomy-analysis-session-api-routing.js','api/architecture-editor-api.js','api/architecture-lifecycle-api.js'])vm.runInContext(await readFile(new URL(file,root),'utf8'),context);
    const scope={repositoryId:'repo',workspaceScopeKey:selected,branch:'draft/b',revision:7};
    await context.ArchitectureEditorApi.load(scope,7);
    await context.ArchitectureEditorApi.preview({context:scope,kind:'CREATE_ELEMENT'});
    await context.ArchitectureEditorApi.createWorkspace(scope);
    await context.TaxonomyArchitectureLifecycleApi.overview(scope);
    await context.TaxonomyArchitectureLifecycleApi.previewReview({context:scope});
    for(const call of calls){
        const url=new URL(call.url,context.location.href);
        assert.equal(url.searchParams.get('workspaceId'),selected==='__shared__'?'':selected,call.url);
        assert.equal(url.searchParams.get('workspaceScopeKey'),selected,call.url);
    }
    assert.equal(context.__TaxonomyAnalysisSessionContext.runtime.workspaceId,'analysis-A');
});
test('Visio downloads retain the chosen editor view, layout, and exact source', async () => {
    const window = {TaxonomyI18n: {resolveUrl: path => '/taxonomy' + path}};
    vm.runInNewContext(await readFile(new URL('api/architecture-editor-api.js', root), 'utf8'), {window, URLSearchParams});
    const commit = 'a'.repeat(40);
    const scope = {repositoryId: 'repo', workspaceScopeKey: 'private-a', branch: 'draft/a', commit, revision: 7};
    const viewId = 'accepted-view';
    for (const [source, stand, layoutRevision] of [['GIT_CHECKPOINT', {commit}, null], ['WORKSPACE_REVISION', {revision: '7'}, 3]]) {
        const url = new URL(window.ArchitectureEditorApi.exportUrl(scope, 'vsdx', source, 'reduce-crossings', layoutRevision, viewId),
            'https://example.test');
        assert.equal(url.pathname, '/taxonomy/api/architecture/editor.vsdx');
        assert.deepEqual(Object.fromEntries(url.searchParams), {
            repositoryId: 'repo', workspaceId: 'private-a', workspaceScopeKey: 'private-a', branch: 'draft/a', ...stand,
            viewId, layout: 'reduce-crossings', ...(layoutRevision == null ? {} : {layoutRevision: '3'})
        });
    }
});

for(const basePath of ['', '/taxonomy'])test(`snapshot fetch preserves explicit private/shared pins beneath ${basePath || '/'}`,async()=>{
    const calls=[],context=vm.createContext({URL,URLSearchParams,Headers,Request});context.window=context;
    context.location={href:'https://example.test'+basePath+'/',origin:'https://example.test'};
    context.TaxonomyState={};context.TaxonomyI18n={getBasePath:()=>basePath};
    context.fetch=async(url,options)=>{calls.push({url,headers:new Headers(options.headers)});return {ok:true};};
    vm.runInContext(await readFile(new URL('core/taxonomy-analysis-session-core.js',root),'utf8'),context);
    context.__TaxonomyAnalysisSessionContext.runtime.workspaceId='analysis-A';
    context.__TaxonomyAnalysisSessionContext.installWorkspaceFetchRouting();
    await context.fetch(basePath+'/api/projects/42/architecture-workbench/s-2?workspaceId=working-B');
    await context.fetch(basePath+'/api/projects/42/architecture-workbench/s-2?workspaceId=');
    await context.fetch(basePath+'/api/architecture/focus/suggestions',{headers:{'X-Taxonomy-Workspace-Id':'working-C'}});
    assert.deepEqual(calls.map(c=>c.headers.get('X-Taxonomy-Workspace-Id')),['working-B','','working-C']);
});


for (const [operation, change, announce, status, expected] of [
    ['execute', 'modelStand', false, 412, 'REVISION_MOVED'],
    ['execute', 'modelStand', true, 412, 'REVISION_MOVED'],
    ['execute', 'modelStand', true, 200, 'ABORTED'],
    ['execute', 'modelStand', true, 409, 'ABORTED'],
    ['execute', 'branch', false, 412, 'ABORTED'],
    ['execute', 'pagehide', true, 412, 'ABORTED'],
    ['execute', 'authentication', true, 412, 'ABORTED'],
    ['execute', 'workspaceScopeKey', true, 412, 'ABORTED'],
    ['execute', 'workspaceId', true, 412, 'ABORTED'],
    ['preview', 'modelStand', false, 412, 'ABORTED'],
    ['previewAdoption', 'branch', true, 200, 'ABORTED']
]) test(`${operation} after ${change} change (announced ${announce}, HTTP ${status}) yields ${expected}`, async t => {
    const scope = {repositoryId:'repo', workspaceScopeKey:'private-a', branch:'draft', revision:7};
    const architecture = {...scope, modelStand:'revision 7'};
    const listeners = new Map(), windowListeners = new Map();
    let complete, sent;
    const context = {
        location:new URL('https://example.test/architecture/editor'),
        document:{
            addEventListener(type, handler) { listeners.set(type, handler); },
            dispatchEvent(event) { listeners.get(event.type)?.(event); }
        },
        addEventListener(type, handler) { windowListeners.set(type, handler); },
        TaxonomyAppChrome:{getContext:() => ({architecture})},
        fetch(url, init) {
            if (new URL(url, context.location).pathname === '/api/account/me') {
                return Promise.resolve(Response.json({message:'Authentication required'}, {status:403}));
            }
            sent = {url:new URL(url, context.location), init};
            return new Promise(resolve => {complete=resolve;});
        }
    };
    canonicalFixture.install(context, ['api/architecture-editor-api.js']);
    t.after(() => canonicalFixture.dispose());
    const result = context.ArchitectureEditorApi[operation]({context:scope, kind:'UPDATE_ELEMENT'})
        .then(value => ({value}), error => ({error}));
    assert.equal(sent.url.searchParams.get('workspaceId'), scope.workspaceScopeKey);
    assert.equal(new Headers(sent.init.headers).get('If-Match'), '"workspace-revision-7"');
    if (change === 'pagehide') {
        windowListeners.get('pagehide')({type:'pagehide'});
    } else if (change === 'authentication') {
        await assert.rejects(context.TaxonomyApiClient.getJson('/api/account/me'), error => error.status === 403);
    } else {
        architecture[change] = change === 'modelStand' ? 'revision 8' : 'departed';
        if (announce) context.document.dispatchEvent({type:'taxonomy:entity-context-changed'});
    }
    complete(Response.json(status === 412 ? {code:'REVISION_MOVED'} : {accepted:true}, {status}));
    const {error} = await result;
    assert.ok(error);
    if (expected === 'REVISION_MOVED') {
        assert.equal(error.status, 412);
        assert.equal(error.responseBody.code, expected);
    } else {
        assert.equal(error.code, expected);
    }
});
