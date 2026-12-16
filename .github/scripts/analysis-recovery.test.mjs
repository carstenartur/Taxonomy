import { recoverySource as source, recoveryFiles, recoveryScripts } from './analysis-recovery-modules.mjs';
import canonicalFixture from './canonical-api-fixture.cjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { webcrypto } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { createRejectedAnalysisFixture } from './ui-rejected-analysis-fixture.mjs';
const analysisSource = readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-analysis.js', import.meta.url), 'utf8');
const analysisApiSource = readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/api/analysis-api.js', import.meta.url), 'utf8');
const promptDisplaySource = readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-prompt-display.js', import.meta.url), 'utf8');
function node() {
  const listeners = new Map();
  return { textContent:'', hidden:false, disabled:false, style:{}, dataset:{}, value:'', children:[], classList:{ toggle(){}, add(){}, remove(){} },
    append(...items){ this.children.push(...items); }, prepend(...items){ this.children.unshift(...items); },
    replaceChildren(...items){ this.children=items; }, setAttribute(){},
    addEventListener(name,fn){listeners.set(name,fn);}, fire(name){return listeners.get(name)?.call(this);},
    querySelectorAll(){ return []; }, remove(){} };
}
function harness(language = 'en', discovery = false) {
  const listeners = new Map(), storage = new Map(), timers = new Map(); let timer=0, pending, rejectPending, followups=0;
  const fields = { businessText: Object.assign(node(),{value:'Hospital communications'}),
    copilotBtn:node(),analyzeBtn:node(),copilotSpinner:node(),providerSelect:Object.assign(node(),{value:'CUSTOM_OPENAI'}) };
  const S = {}, runtime = {workspaceId:'ws-a', analysisGeneration:0};
  const requests=[], analyses=[], scoreOptions=[], saved=[], panels=[], renderedReports=[], derivedRequests=[], derivedBodies=[], readResponses=[], copied=[];
  let openOptions=[], snapshot;
  const ui = { update(message){ this.message=message; }, close(){ this.opened=false; }, error(message){ this.errorText=message; },
    isOpen(){return Boolean(this.opened);}, isDismissed(){return false;},
    open(title,message,build,options){
      this.opened=true; this.errorText=null; this.message=message; openOptions=options; this.body=node();
      build(this.body,(tag,text)=>Object.assign(node(),{tagName:tag,textContent:text||''}));
      for(const option of options) fields[option.id]=Object.assign(node(),{disabled:Boolean(option.disabled)});
    } };
  const window = { TaxonomyState:S,__TaxonomyAnalysisSessionContext:{S,runtime,language:()=> language},
    TaxonomyUtils:{async copyText(value){copied.push(value);}},
    TaxonomyRecoveryViewport:{mount:()=>ui},
    TaxonomyAnalysisSession:{state:()=>({ready:true,workspaceId:runtime.workspaceId}),saveNow:async()=>{saved.push(JSON.parse(JSON.stringify(S)));return true;}},
    TaxonomyAnalysisSessionApi:{request:async(url,options,workspace)=>{
      requests.push({url,method:options.method,workspace});
      if(options.method==='GET' && readResponses.length){const next=readResponses.shift();if(next instanceof Error)throw next;return next;}
      if(options.method==='POST') snapshot={...snapshot,recovery:{...snapshot.recovery,state:'CANCELLED'}};
      return {ok:true,json:async()=>snapshot};
    }},
    TaxonomyScoring:{renderArchitectureView(){},renderSuggestedRelations(){},
      runAnalysis(options){scoreOptions.push(options);analyses.push(options.continuation);return new Promise((resolve,reject)=>{pending=resolve;rejectPending=reject;});}},
    TaxonomyAnalysis:{runCopilotFlow:async()=>{followups++;},renderCopilotResult:value=>renderedReports.push(value),renderPartialCopilot:message=>panels.push(message)} };
  const document={documentElement:{lang:language},createElement:tagName=>Object.assign(node(),{tagName}),
    getElementById:id=>fields[id]||null,addEventListener:(name,fn)=>{if(!listeners.has(name))listeners.set(name,[]);listeners.get(name).push(fn);}};
  const context={window,document,crypto:webcrypto,sessionStorage:{getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)},
    setTimeout:fn=>{timers.set(++timer,fn);return timer;},clearTimeout:id=>timers.delete(id), URLSearchParams, console};
  vm.runInNewContext(promptDisplaySource,context);
  if (discovery) vm.runInNewContext(readFileSync(new URL(
    '../../taxonomy-app/src/main/resources/static/js/core/taxonomy-continuation-discovery.js', import.meta.url), 'utf8'),context);
  vm.runInNewContext(source,context);
  function complete(state='PAUSED', additions={}) {
    const q={key:'question-a',nodes:['BP-1327','BP-1481'],error:'Invalid JSON',attempts:1,skipped:state==='COMPLETED_WITH_GAPS'||state==='STOPPED'};
    const result={recovery:{id:S.recoveryContext.id,version:7,state,completedCalls:2,openQuestions:state==='COMPLETED'?[]:[q]},
      rawScores:{BP:100,'BP-1000':80},scores:{BP:100,'BP-1000':80},analysisCoverage:{failedOrBlockedNodes:state==='COMPLETED'?0:4,nodes:{}},status:state==='COMPLETED'?'SUCCESS':'PARTIAL',reasons:{BP:'Original reason'},...additions};
    S.currentRawScores=result.rawScores;S.currentEffectiveScores=result.scores;S.currentScores=result.scores;S.currentReasons=result.reasons;
    snapshot={request:S.recoveryContext.request,recovery:result.recovery,result};pending(result);return result;
  }
  function loadAnalysis() {
    for (const id of ['copilotContent', 'copilotPanel', 'gapAnalysisContent', 'gapAnalysisPanel',
      'patternDetectionContent', 'patternDetectionPanel', 'recommendationContent', 'recommendationPanel']) fields[id] = node();
    context.TaxonomyI18n = { t:key=>key };
    context.TaxonomyUtils = { escapeHtml:value=>String(value ?? '') };
    const architecture = () => ({repositoryId:'model-a',workspaceScopeKey:runtime.workspaceId,branch:'draft',commit:'a'.repeat(40)});
    window.TaxonomyAppChrome={getContext:()=>({architecture:architecture()})};
    window.TaxonomyArchitectureLifecycle={ready:async()=>({context:architecture()}),state:()=>({context:architecture()}),selectedContext:architecture};
    context.fetch = async (url, init) => {
      const selected = new URL(url, 'https://fixture.test');
      const path = selected.pathname;
      if (path === '/api/gap/profiles') return Response.json([{id:'compatibility',version:'1.0.0'}]);
      const body = JSON.parse(init.body);
      derivedRequests.push(path); derivedBodies.push(body);
      assert.equal(selected.searchParams.get('repositoryId'), 'model-a');
      assert.equal(selected.searchParams.get('workspaceId'), runtime.workspaceId);
      assert.equal(selected.searchParams.get('branch'), 'draft');
      assert.equal(selected.searchParams.get('commitId'), 'a'.repeat(40));
      assert.equal(new Headers(init.headers).get('X-Taxonomy-Workspace-Id'), runtime.workspaceId);
      const proof={...architecture(),workspaceId:runtime.workspaceId,commitId:'a'.repeat(40),businessText:body.businessText,
        profileId:body.profileId,profileVersion:body.profileVersion,metamodelVersion:'1.0.0',
        evidenceAuthority:'CANONICAL_SNAPSHOT',evidenceCompleteness:body.evidenceCompleteness,totalGaps:0,totalAnchors:1,judgments:[]};
      if(path==='/api/patterns/detect') return Response.json({evidence:{...architecture(),workspaceId:runtime.workspaceId,commitId:'a'.repeat(40),
        evidenceAuthority:'CANONICAL_SNAPSHOT',readAuthority:'GIT_BRANCH_PROJECTION',readinessState:'READY',templateVersion:'1.0.0',
        minimumScore:body.minScore,eligibleAnchors:0,completeness:'NOT_EVALUATED_NO_ANCHORS'},patternCoverage:null,matchedPatterns:[],incompletePatterns:[]});
      return Response.json(path==='/api/recommend'?{gapAnalysis:proof,matchedElements:[],acceptedElements:[],meanRelevance:null}:proof);
    };
    canonicalFixture.install(context, ['api/analysis-api.js', 'api/import-api.js']);
    vm.runInNewContext(analysisSource,context);
  }
  function loadRelationsExtension() {
    for(const id of ['analysisRelationsExtension','extendAnalysisRelationsBtn','analysisRelationsExtensionHint'])fields[id]=node();
    vm.runInNewContext(readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-relations-extension.js',import.meta.url),'utf8'),context);
  }
  function loadGuidance() {
    for (const id of ['analysisNextSteps','analysisNextStepText','analysisReformulationHint','analysisClarifyAction','analysisReanalyzeAction']) fields[id] = node();
    window.location = {search:''};
    window.TaxonomyI18n = {t:key=>key};
    window.TaxonomyAnalysisSessionReady = Promise.resolve();
    vm.runInNewContext(readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-analysis-guidance.js',import.meta.url),'utf8'),context);
  }
  return {S,runtime,ui,analyses,requests,saved,panels,fields,timers,storage,window,document,complete,loadAnalysis,loadRelationsExtension,loadGuidance,derivedRequests,derivedBodies,readResponses,copied,
    scoreOptions,snapshot:()=>snapshot,
    followups:()=>followups,renderedReports,options:()=>openOptions,
    act:id=>openOptions.find(o=>o.id===id).handler(),emit:(name,detail={})=>(listeners.get(name)||[]).forEach(fn=>fn({detail})),
    deliver: result=>pending(result), reject: error=>rejectPending(error), recovery:window.TaxonomyAnalysisRecovery};
}
async function settle(){for(let i=0;i<8;i++)await new Promise(resolve=>setImmediate(resolve));}

test('a delayed successful START does not read the journal before server confirmation', async () => {
  const h = harness();
  const pending = h.recovery.startManagedAnalysis();
  const id = h.analyses[0].continuationId;
  h.readResponses.push({ ok: false, status: 404, json: async () => ({ detail: 'Unknown continuation' }) });
  try {
    for (const [timerId, callback] of h.timers) {
      h.timers.delete(timerId);
      callback();
    }
    await settle();
    assert.deepEqual(h.requests, [], 'A slow admission must not issue a speculative continuation GET');
    h.emit('taxonomy:analysis-progress', { status: 'RUNNING', node: 'CP' });
    assert.equal(h.S.analysisRecovery.currentNode, 'CP', 'The live progress monitor still updates Recovery');
  } finally {
    h.complete('COMPLETED');
    await pending;
  }
  assert.equal(h.S.analysisRecovery.id, id);
  assert.equal(h.S.analysisRecovery.state, 'COMPLETED');
  assert.equal(h.S.recoveryContext.confirmed, true);
  assert.equal(h.analyses.length, 1);
});

test('a running journal restored from a saved pointer keeps its scoped polling', async () => {
  const h = harness();
  const id = webcrypto.randomUUID();
  const pointer = { id, workspaceId: h.runtime.workspaceId };
  const status = { recovery: { id, version: 7, state: 'RUNNING' },
    request: { businessText: h.fields.businessText.value } };
  const response = () => ({ ok: true, json: async () => status });
  h.storage.set('taxonomy.recovery.active.v1', JSON.stringify(pointer));
  h.readResponses.push(response(), response());
  h.emit('taxonomy:analysis-source-ready');
  await settle();

  assert.equal(h.S.recoveryContext.confirmed, true);
  assert.equal(h.S.analysisRecovery.state, 'RUNNING');
  assert.equal(h.timers.size, 1, 'An authorized running journal schedules its next observation');
  const [timerId, callback] = h.timers.entries().next().value;
  h.timers.delete(timerId);
  callback();
  await settle();
  const read = { url: '/api/analysis-continuations/' + id, method: 'GET', workspace: pointer.workspaceId };
  assert.deepEqual(h.requests, [read, read]);
  assert.equal(h.timers.size, 1);
  assert.equal(h.analyses.length, 0, 'Observing a running journal never submits a START');
});

for (const schedule of ['immediate rejection', 'explicit read in flight', 'explicit read already finished']) {
 test(`rejected START fixture audits real recovery with ${schedule}`, async () => {
  const h = harness(), fixture = createRejectedAnalysisFixture(), failures = [];
  let releasePost, releaseRead;
  const postPending = new Promise(resolve => { releasePost = resolve; });
  const readPending = new Promise(resolve => { releaseRead = resolve; });
  const missing = () => ({ ok: false, status: 404, json: async () => ({ detail: 'Unknown continuation' }) });
  const request = h.window.TaxonomyAnalysisSessionApi.request;
  h.window.TaxonomyAnalysisSessionApi.request = async (url, options, workspace) => {
   const response = await request(url, options, workspace);
   failures.push({ path: url, method: options.method, status: response.status,
    requestId: 'receipt-' + failures.length });
   return response;
  };
  h.recovery.startManagedAnalysis();
  const body = h.analyses[0], id = body.continuationId;
  const rejection = fixture.rejectStart({ request: () => ({
   method: () => 'POST', url: () => 'http://127.0.0.1:8080/api/analyze', postDataJSON: () => body
  }), fulfill: async response => {
   await postPending;
   failures.push({ path: '/api/analyze', method: 'POST', status: response.status,
    requestId: response.headers['x-request-id'] });
   h.reject(Object.assign(new Error('QA provider is temporarily unavailable'), { httpStatus: response.status }));
  } });
  try {
   assert.equal(h.timers.size, 0, 'START does not poll an unconfirmed journal');
   if (schedule !== 'immediate rejection') {
    h.readResponses.push(readPending, missing());
    h.recovery.refresh();
    await settle();
    assert.equal(h.requests.length, 1);
    if (schedule === 'explicit read already finished') {
     releaseRead(missing());
     await settle();
     assert.equal(h.S.recoveryContext.syncState, 'UNAVAILABLE');
    }
   } else h.readResponses.push(missing());
   releasePost();
   await rejection;
   await settle();
   if (schedule === 'explicit read in flight') {
    assert.equal(h.requests.length, 1, 'afterDecision waits for the earlier in-flight read');
    releaseRead(missing());
    await settle();
   }
   assert.equal(h.requests.length, schedule === 'immediate rejection' ? 1 : 2);
   assert.ok(h.requests.every(read => read.url === '/api/analysis-continuations/' + id
    && read.method === 'GET' && read.workspace === 'ws-a'));
   assert.equal(h.analyses.length, 1, 'Status observations never resubmit START');
   assert.equal(body.continuationAction, 'START');
   assert.equal(body.resumable, true);
   assert.equal(h.S.recoveryContext.id, id);
   assert.equal(h.S.recoveryContext.syncState, 'UNAVAILABLE');
   assert.equal(h.S.recoveryContext.observationStatus, 404);
   assert.equal(h.timers.size, 0, 'UNAVAILABLE has no further background polling');
   for (const failure of failures) {
    assert.equal(fixture.matches(failure), true, 'The real recovery observation must satisfy its fixture: ' + JSON.stringify(failure));
   }
   fixture.assertComplete();
  } finally {
   releasePost(); releaseRead(missing());
   await rejection;
   await settle();
  }
 });
}

function missingContinuation() {
  return {ok:false, status:404, json:async () => ({detail:'Unknown continuation'})};
}

function runningContinuation(id, request) {
  return {ok:true, json:async () => ({request, recovery:{id, version:7, state:'RUNNING'}})};
}

for (const event of ['taxonomy:analysis-source-ready', 'taxonomy:analysis-draft-restored']) {
  test(`a rejected START with a missing receipt does not repeat its GET on ${event}`, async () => {
    const h = harness();
    h.readResponses.push(missingContinuation());
    const start = h.recovery.startManagedAnalysis();
    h.reject(Object.assign(new Error('Provider unavailable'), {httpStatus:503}));
    await start;
    const context = h.S.recoveryContext;
    assert.equal(context.observationStatus, 404);
    assert.equal(h.recovery.isAdmissionRejected(),false,'A 503 with a missing receipt still has an uncertain outcome');
    const observed = {url:'/api/analysis-continuations/' + context.id, method:'GET', workspace:'ws-a'};
    assert.deepEqual(h.requests, [observed]);

    h.readResponses.push(runningContinuation(context.id, context.request));
    if (event === 'taxonomy:analysis-draft-restored') h.S.recoveryContext = JSON.parse(JSON.stringify(context));
    h.emit(event);
    await settle();
    assert.deepEqual(h.requests, [observed], 'A passive event does not repeat the settled observation');
    assert.equal(h.S.recoveryContext.observationStatus, 404, 'The original diagnostics remain visible');

    assert.equal(await h.recovery.refresh(), true, 'An explicit refresh still lets the user recheck the receipt');
    assert.deepEqual(h.requests, [observed, observed]);
    assert.equal(h.S.recoveryContext.confirmed, true);
    assert.equal(h.analyses.length, 1);
  });
}

for (const startStatus of [null, 503]) {
  test(`source readiness still observes after a cancellation fails following a ${startStatus ? 'rejected' : 'disconnected'} START`, async () => {
    const h = harness();
    h.readResponses.push(missingContinuation());
    const start = h.recovery.startManagedAnalysis();
    h.reject(startStatus ? Object.assign(new Error('Provider unavailable'), {httpStatus:startStatus})
      : new TypeError('Failed to fetch'));
    await start;
    const context = h.S.recoveryContext;
    const read = h.window.TaxonomyAnalysisSessionApi.request;
    h.window.TaxonomyAnalysisSessionApi.request = async (url, options, workspace) => {
      if (options.method !== 'POST') return read(url, options, workspace);
      h.requests.push({url, method:options.method, workspace});
      return missingContinuation();
    };
    h.readResponses.push(missingContinuation());
    await h.recovery.cancel();
    assert.equal(h.S.recoveryContext.rejectionStatus, 404);
    assert.equal(h.S.recoveryContext.observationStatus, 404);
    h.readResponses.push(runningContinuation(context.id, context.request));

    h.emit('taxonomy:analysis-source-ready');
    await settle();
    assert.deepEqual(h.requests.map(request => request.method), ['GET', 'POST', 'GET', 'GET']);
    assert.equal(h.S.recoveryContext.confirmed, true);
  });
}

test('a newly loaded page rechecks a persisted START rejection with a missing receipt', async () => {
  const rejected = harness();
  rejected.readResponses.push(missingContinuation());
  const start = rejected.recovery.startManagedAnalysis();
  rejected.reject(Object.assign(new Error('Provider unavailable'), {httpStatus:503}));
  await start;

  const reloaded = harness();
  for (const key of ['recoveryContext', 'analysisRecovery']) {
    reloaded.S[key] = JSON.parse(JSON.stringify(rejected.S[key]));
  }
  const context = reloaded.S.recoveryContext;
  const storageKey = 'taxonomy.recovery.active.v1';
  reloaded.storage.set(storageKey, rejected.storage.get(storageKey));
  reloaded.readResponses.push(runningContinuation(context.id, context.request));
  reloaded.emit('taxonomy:analysis-draft-restored');
  await settle();
  assert.deepEqual(reloaded.requests, [{url:'/api/analysis-continuations/' + context.id, method:'GET', workspace:'ws-a'}]);
  assert.equal(reloaded.S.recoveryContext.confirmed, true);
});

test('a different retained continuation is observed after an earlier START was rejected without a receipt', async () => {
  const h = harness();
  h.readResponses.push(missingContinuation());
  const start = h.recovery.startManagedAnalysis();
  h.reject(Object.assign(new Error('Provider unavailable'), {httpStatus:503}));
  await start;
  const unavailable = h.S.recoveryContext;
  const id = webcrypto.randomUUID();
  h.storage.set('taxonomy.recovery.active.v1', JSON.stringify({
    id, workspaceId:'ws-a', pendingRequest:unavailable.request
  }));
  h.readResponses.push(runningContinuation(id, unavailable.request));

  h.emit('taxonomy:analysis-draft-restored');
  await settle();
  assert.deepEqual(h.requests.map(request => request.url), [
    '/api/analysis-continuations/' + unavailable.id, '/api/analysis-continuations/' + id
  ]);
  assert.equal(h.S.recoveryContext.id, id);
  assert.equal(h.S.recoveryContext.confirmed, true);
});

for (const [description, rejection, absent] of [
  ['a connection failure and a missing continuation', new TypeError('Failed to fetch'), true],
  ['a known rejection and an unavailable receipt endpoint', Object.assign(new Error('Provider unavailable'), {httpStatus:503}), false]
]) {
  test(`source recovery still checks an unresolved START after ${description}`, async () => {
    const h = harness();
    h.readResponses.push(absent ? missingContinuation()
      : {ok:false, status:503, json:async () => ({detail:'Journal temporarily unavailable'})});
    const start = h.recovery.startManagedAnalysis();
    h.reject(rejection);
    await start;
    const context = h.S.recoveryContext;
    assert.equal(context.observationStatus, absent ? 404 : 503);
    h.readResponses.push(runningContinuation(context.id, context.request));

    h.emit('taxonomy:analysis-source-ready');
    await settle();
    assert.equal(h.requests.length, 2);
    assert.equal(h.S.recoveryContext.confirmed, true);
    assert.equal(h.analyses.length, 1);
  });
}

for(const action of ['startCopilot','startManagedAnalysis']) for(const refresh of [false,true])
 for(const provider of ['', 'CUSTOM_OPENAI', 'GEMINI']) {
 test(`review provider ${provider||'Server Default'} remains concrete ${refresh?'after':'before'} GET through ${action}`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  h.fields.providerSelect.value='';h.S.taxonomyData=[{code:'BP'},{code:'CP'}];
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery[action]();h.complete('COMPLETED',{analysisProviderId:'CUSTOM_OPENAI'});await settle();
  const source=h.S.recoveryContext.id;
  if(refresh){h.snapshot().request={...h.snapshot().request,provider:'CUSTOM_OPENAI'};await h.recovery.refresh();}
  selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};h.fields.providerSelect.value=provider;
  h.recovery[action]();assert.equal(h.analyses.length,2);
  assert.equal(h.analyses[1].provider,provider||null,'the server must still see the default-selection intent');
  assert.equal(h.analyses[1].taxonomySourceContinuationId,provider==='GEMINI'?undefined:source);
 });
}

for(const [expectation,value,compatible] of [['expectedCommit','a'.repeat(40),true],['expectedSemanticRevision',9,true],
 ['expectedCommit','b'.repeat(40),false],['expectedSemanticRevision',10,false]]) {
 test(`review nullable saved model expectations ${compatible?'match':'reject'} ${expectation}`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'},model=null;
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.window.TaxonomyArchitectureLifecycle={selectedAnalysisModel:()=>model};
  h.recovery.startCopilot();h.complete('COMPLETED',{modelBinding:{commit:'a'.repeat(40),semanticRevision:9}});await settle();
  const source=h.S.recoveryContext.id;
  h.snapshot().request={...h.snapshot().request,expectedCommit:null,expectedSemanticRevision:null};await h.recovery.refresh();
  model={[expectation]:value};selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};
  h.recovery.startCopilot();assert.equal(h.analyses.length,2);
  assert.equal(h.analyses[1].taxonomySourceContinuationId,compatible?source:undefined);
 });
}

for(const action of ['startCopilot','startManagedAnalysis']) for(const skipped of [false,true]) {
 test(`review ${action} ${skipped?'accepts an explicit SKIP':'protects unresolved uncertainty'}`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery[action]();h.complete('COMPLETED_WITH_GAPS');await settle();const source=h.S.recoveryContext.id;
  Object.assign(h.S.analysisRecovery.openQuestions[0],{outcomeUncertain:true,skipped,error:'OUTCOME_UNCERTAIN: interrupted'});
  selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};h.recovery[action]();
  assert.equal(h.analyses.length,skipped?2:1);
  if(skipped)assert.equal(h.analyses[1].taxonomySourceContinuationId,source);
  else assert.equal(h.S.recoveryContext.id,source);
 });
}

for(const action of ['startCopilot','startManagedAnalysis']) for(const historicalUncertainty of [false,true]) {
 test(`review ${action} offers an explicit fresh run after cancellation${historicalUncertainty?' with historic uncertainty':''}`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery[action]();h.complete('CANCELLED');await settle();
  h.S.analysisRecovery.openQuestions=historicalUncertainty?[{key:'old',outcomeUncertain:true,skipped:false}]:[];
  const source=h.S.recoveryContext,visible=JSON.stringify([h.S.currentRawScores,h.S.currentReasons]);
  selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};h.recovery[action]();
  assert.equal(h.analyses.length,1);assert.equal(h.S.recoveryContext,source);
  assert.equal(JSON.stringify([h.S.currentRawScores,h.S.currentReasons]),visible);
  assert.ok(h.options().some(option=>option.id==='analysisRecoveryStartNew'));
  h.act('analysisRecoveryStartNew');assert.equal(h.analyses.length,2);
  assert.notEqual(h.analyses[1].continuationId,source.id);
  assert.equal(h.analyses[1].taxonomySourceContinuationId,undefined);
  assert.equal(h.analyses[1].relationSourceContinuationId,undefined);
  assert.deepEqual(Array.from(h.analyses[1].analysisScope.taxonomyRoots),['CP']);
 });
}

test('clearing wording keeps confirmed cancellation status available without authorizing a fresh run', async () => {
  const h = harness();
  const original = h.fields.businessText.value;
  const started = h.recovery.startManagedAnalysis();
  h.complete();
  await started;
  await h.recovery.cancel();
  assert.equal(h.S.analysisRecovery.state, 'CANCELLED');
  h.S.lastAnalyzedText = original;
  h.fields.businessText.value = 'Changed wording';
  h.loadGuidance();
  const button = h.fields.analysisReanalyzeAction;
  for (const wording of ['Changed wording', '']) {
    h.fields.businessText.value = wording;
    h.emit('taxonomy:analysis-recovery-updated');
    assert.equal(button.hidden, false);
    assert.equal(button.disabled, false);
    assert.equal(button.textContent, 'analysis.guide.status');
    assert.match(h.fields.analysisNextStepText.textContent, /the run was cancelled/i);
  }
  assert.equal(h.recovery.startPlan(true, true).kind, 'INVALID');
  const requests = h.requests.length;
  assert.equal(h.ui.isOpen(), false);
  button.fire('click');
  assert.equal(h.ui.isOpen(), true);
  assert.equal(h.fields.analysisRecoveryStartNew.disabled, true);
  await h.act('analysisRecoveryStartNew');
  assert.equal(h.analyses.length, 1);
  assert.equal(h.requests.length, requests);
  assert.equal(h.fields.businessText.value, '');
  assert.equal(h.S.lastAnalyzedText, original);

  h.ui.close();
  h.runtime.workspaceId = 'other-workspace';
  h.emit('taxonomy:analysis-recovery-updated');
  assert.equal(button.hidden, true);
  h.recovery.open();
  assert.equal(h.ui.isOpen(), false, 'A cancelled run in another workspace must not open');
});

for(const next of ['same','other root','completed root','new source revision']) {
 test(`review rejected CP intent permits ${next} without an automatic retry`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  h.S.taxonomyData=[{code:'BP'},{code:'CP'},{code:'DP'}];
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery.startCopilot();h.complete('COMPLETED');await settle();const source=h.S.recoveryContext.id;
  selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};h.recovery.startManagedAnalysis();
  h.reject(Object.assign(new Error('This selected target already exists'),{httpStatus:409}));await settle();
  assert.equal(h.analyses.length,2);assert.equal(h.S.recoveryContext.id,source);
  if(next==='other root')selected={taxonomyRoots:['DP'],mode:'TAXONOMIES_ONLY'};
  if(next==='completed root')selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  if(next==='new source revision'){
   const saved=h.snapshot();saved.recovery={...saved.recovery,version:8};saved.result={...saved.result,recovery:saved.recovery};
   await h.recovery.refresh();
  }
  const expected=next==='same'?'REVIEW':next==='completed root'?'REUSE':'EXTEND';
  assert.equal(h.recovery.startPlan().kind,expected);h.recovery.startManagedAnalysis();
  assert.equal(h.analyses.length,expected==='EXTEND'?3:2);
  if(expected==='EXTEND'){
   assert.equal(h.analyses[2].taxonomySourceContinuationId,source);
   assert.equal(h.analyses[2].taxonomySourceVersion,next==='new source revision'?8:7);
  }
 });
}
function ordinaryResult(h) {
 const request={businessText:h.fields.businessText.value.trim(),resumable:true,continuationAction:'START',
  continuationId:'ordinary-result',analysisScope:{mode:'FULL',taxonomyRoots:[]},includeArchitectureView:true};
 const result={status:'PARTIAL',recovery:{id:request.continuationId,version:3,state:'PAUSED',completedCalls:2,
  openQuestions:[{key:'ordinary-question',nodes:['BP-1327'],error:'Invalid JSON',attempts:1}]},
  rawScores:{BP:100},scores:{BP:100},reasons:{BP:'Confirmed ordinary result'}};
 h.S.analysisRecovery=result.recovery;h.S.lastAnalyzedText=request.businessText;
 h.S.currentRawScores=result.rawScores;h.S.currentEffectiveScores=result.scores;
 h.S.currentScores=result.scores;h.S.currentReasons=result.reasons;
 return {request,result};
}
test('ordinary confirmed results bind recovery to the current generation without reads, saves or a modal',()=>{
 const h=harness();h.runtime.analysisGeneration++;
 const {result,request}=ordinaryResult(h);
 assert.equal(h.recovery.bindAnalysisResult(result,request,'ws-a'),true);
 assert.equal(h.recovery.isManaged(),true);
 assert.equal(h.S.recoveryContext.confirmed,true);assert.equal(h.S.recoveryContext.noFollowups,true);
 assert.equal(h.S.recoveryContext.id,result.recovery.id);
 assert.deepEqual(JSON.parse(JSON.stringify(h.S.recoveryContext.request)),request);
 assert.equal(h.recovery.nodeEvidenceMatches(h.S.recoveryContext),true);
 assert.equal(h.ui.opened,undefined);assert.equal(h.requests.length,0);assert.equal(h.analyses.length,0);
 assert.equal(h.saved.length,0);assert.equal(h.followups(),0);assert.equal(h.timers.size,0);
 h.recovery.open();assert.equal(h.ui.opened,true);
 assert.ok(h.options().some(option=>option.id==='analysisRecoveryRetry'));
 h.runtime.analysisGeneration++;assert.equal(h.recovery.isManaged(),false);
});

for (const action of ['startCopilot','startManagedAnalysis']) for (const roots of [['CP'],[]]) {
 test(`${action} extends completed BP into ${roots.length?'CP':'all taxonomies'} without discarding accepted evidence`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  h.S.taxonomyData=[{code:'BP'},{code:'CP'}];
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery[action]();h.complete('COMPLETED');await settle();
  const source=h.S.recoveryContext, visible=JSON.stringify([h.S.currentRawScores,h.S.currentScores,h.S.currentReasons]);
  selected={taxonomyRoots:roots,mode:'TAXONOMIES_ONLY'};
  h.recovery[action]();
  assert.equal(h.analyses.length,2);
  const request=h.analyses[1];
  assert.notEqual(request.continuationId,source.id);
  assert.equal(request.taxonomySourceContinuationId,source.id);assert.equal(request.taxonomySourceVersion,7);
  assert.deepEqual(Array.from(request.analysisScope.taxonomyRoots),roots);
  assert.equal(request.scores,undefined);assert.equal(request.rawScores,undefined);
  assert.equal(JSON.stringify([h.S.currentRawScores,h.S.currentScores,h.S.currentReasons]),visible);
 });
}

for (const action of ['startCopilot','startManagedAnalysis']) {
 test(`${action} reuses completed selected work and preserves manual evidence edits`,async()=>{
  const h=harness();h.S.taxonomyData=[{code:'BP'},{code:'CP'}];
  let selected={taxonomyRoots:['BP','CP'],mode:'TAXONOMIES_ONLY'};
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery[action]();h.complete('COMPLETED');await settle();const source=h.S.recoveryContext;
  selected={taxonomyRoots:[],mode:'TAXONOMIES_ONLY'};
  h.recovery[action]();assert.equal(h.analyses.length,1);assert.equal(h.S.recoveryContext,source);
  h.S.currentReasons.BP='Locally revised explanation';
  h.recovery[action]();
  assert.equal(h.analyses.length,1);assert.equal(h.S.currentReasons.BP,'Locally revised explanation');
  assert.equal(source.evidenceConflict,true);
  assert.ok(h.options().some(option=>option.id==='analysisRecoveryLoadResult'));
 });
}

for (const setting of ['provider','language','commit','revision']) {
 test(`changed ${setting} starts a separate analysis instead of silently extending the old basis`,async()=>{
  const h=harness();let language='en',model={expectedCommit:'a'.repeat(40)};
  h.window.TaxonomyContentLanguage={analysis:()=>language};
  h.window.TaxonomyArchitectureLifecycle={selectedAnalysisModel:()=>model};
  h.window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'}),restrictsGlobalAnalysis:()=>true};
  h.recovery.startCopilot();h.complete('COMPLETED');await settle();const source=h.S.recoveryContext;
  if(setting==='provider')h.fields.providerSelect.value='GEMINI';
  if(setting==='language')language='de';
  if(setting==='commit')model={expectedCommit:'b'.repeat(40)};
  if(setting==='revision')model={expectedSemanticRevision:0};
  h.recovery.startCopilot();assert.equal(h.analyses.length,2);
  assert.notEqual(h.analyses[1].continuationId,source.id);
  assert.equal(h.analyses[1].taxonomySourceContinuationId,undefined);
  assert.equal(h.analyses[1].provider,h.fields.providerSelect.value);
  assert.equal(h.analyses[1].analysisLanguage,language);
  assert.equal(h.analyses[1].expectedCommit,model.expectedCommit);
  assert.equal(h.analyses[1].expectedSemanticRevision,model.expectedSemanticRevision);
 });
}

test('new catalogue roots cannot make an older all-taxonomy result appear complete',async()=>{
 const h=harness();h.S.taxonomyData=[{code:'BP'}];
 h.window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:[],mode:'TAXONOMIES_ONLY'}),restrictsGlobalAnalysis:()=>true};
 h.recovery.startCopilot();h.complete('COMPLETED');await settle();
 h.S.taxonomyData.push({code:'CP'});h.recovery.startCopilot();
 assert.equal(h.analyses.length,2);assert.equal(h.analyses[1].taxonomySourceContinuationId,undefined);
});

test('a mode-only extension after a taxonomy union uses the full accepted source scope',async()=>{
 const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
 h.S.taxonomyData=[{code:'BP'},{code:'CP'}];
 h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
 h.recovery.startCopilot();h.complete('COMPLETED');await settle();
 selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};h.recovery.startCopilot();
 h.complete('COMPLETED',{analysisScope:{taxonomyRoots:['BP','CP'],mode:'TAXONOMIES_ONLY'}});await settle();
 const source=h.S.recoveryContext.id;selected={taxonomyRoots:[],mode:'FULL'};h.recovery.startCopilot();
 const request=h.analyses[2];
 assert.equal(request.relationSourceContinuationId,source);assert.equal(request.taxonomySourceContinuationId,undefined);
 assert.deepEqual(Array.from(request.analysisScope.taxonomyRoots),['BP','CP']);
});

for (const state of ['RUNNING','PAUSED','STOPPED','unknown','uncertain question']) {
 test(`a wider selection preserves the ${state} source and makes no competing start`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery.startCopilot();h.complete(state==='unknown'?'COMPLETED':state==='uncertain question'?'COMPLETED_WITH_GAPS':state);await settle();
  const source=h.S.recoveryContext;
  if(state==='unknown')source.syncState='UNAVAILABLE';
  if(state==='uncertain question')Object.assign(h.S.analysisRecovery.openQuestions[0],{outcomeUncertain:true,skipped:false});
  selected={taxonomyRoots:[],mode:'TAXONOMIES_ONLY'};
  h.recovery.startManagedAnalysis();
  assert.equal(h.analyses.length,1);assert.equal(h.S.recoveryContext,source);assert.equal(h.ui.opened,true);
 });
}

for (const failure of ['rejected','lost response']) {
 test(`taxonomy extension ${failure} preserves evidence and the correct recovery identity`,async()=>{
  const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
  h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
  h.recovery.startCopilot();h.complete('COMPLETED');await settle();
  const source=h.S.recoveryContext,visible=JSON.stringify([h.S.currentRawScores,h.S.currentReasons]);
  selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};h.recovery.startManagedAnalysis();
  const target=h.S.recoveryContext;
  h.reject(Object.assign(new Error(failure==='rejected'?'Saved source changed':'Failed to fetch'),
   failure==='rejected'?{httpStatus:409}:{code:'NETWORK_ERROR'}));await settle();
  assert.equal(JSON.stringify([h.S.currentRawScores,h.S.currentReasons]),visible);
  assert.equal(h.S.recoveryContext,failure==='rejected'?source:target);
  if(failure==='lost response') {
   h.recovery.startCopilot();h.recovery.startManagedAnalysis();
   assert.equal(h.analyses.length,2);assert.equal(h.S.recoveryContext.id,target.id);
  } else {
   assert.equal(h.S.analysisRecovery.state,'COMPLETED');
   h.recovery.startManagedAnalysis();assert.equal(h.analyses.length,2);
   assert.ok(h.options().some(option=>option.id==='analysisRecoveryStartNew'));
   h.act('analysisRecoveryStartNew');assert.equal(h.analyses.length,3);
   assert.equal(h.analyses[2].taxonomySourceContinuationId,undefined);
   assert.deepEqual(Array.from(h.analyses[2].analysisScope.taxonomyRoots),['CP']);
  }
 });
}

test('accepted taxonomy extension hydration drops relation views belonging to the earlier scope',async()=>{
 const h=harness();let selected={taxonomyRoots:['BP'],mode:'FULL'};
 h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
 h.recovery.startCopilot();h.complete('COMPLETED');await settle();
 h.S.lastAnalyzedText=h.fields.businessText.value;
 h.S.currentArchView={title:'BP view'};h.S.currentRelationSearchReport={title:'BP relations'};
 h.window.TaxonomyScoring.acceptRelationSearchReport=result=>{h.S.currentRelationSearchReport=result?.relationSearchReport||null;};
 selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};h.recovery.startManagedAnalysis();
 assert.deepEqual(h.S.currentArchView,{title:'BP view'});assert.deepEqual(h.S.currentRelationSearchReport,{title:'BP relations'});
 h.complete('COMPLETED',{analysisScope:{taxonomyRoots:['BP','CP'],mode:'TAXONOMIES_ONLY'}});await settle();
 await h.recovery.refresh();
 assert.equal(h.S.currentArchView,null);assert.equal(h.S.currentRelationSearchReport,null);
});
for(const mismatch of ['workspace','input','last analyzed text','request id','result id','result version','invalid version','not ready','invalidating'])
 test(`ordinary recovery binding rejects ${mismatch} without replacing its prior context`,()=>{
 const h=harness();const {result,request}=ordinaryResult(h);
 const prior={id:'prior',workspaceId:'ws-a',request:{businessText:request.businessText}};
 h.S.recoveryContext=prior;
 let workspace='ws-a';
 if(mismatch==='workspace')workspace='ws-b';
 if(mismatch==='input')h.fields.businessText.value='Different input';
 if(mismatch==='last analyzed text')h.S.lastAnalyzedText='Earlier input';
 if(mismatch==='request id')request.continuationId='other';
 if(mismatch==='result id')h.S.analysisRecovery={...result.recovery,id:'other'};
 if(mismatch==='result version')h.S.analysisRecovery={...result.recovery,version:4};
 if(mismatch==='invalid version')result.recovery.version=-1;
 if(mismatch==='not ready')h.window.TaxonomyAnalysisSession.state=()=>({ready:false,workspaceId:'ws-a'});
 if(mismatch==='invalidating')h.runtime.invalidating=true;
 assert.equal(h.recovery.bindAnalysisResult(result,request,workspace),false);
 assert.equal(h.S.recoveryContext,prior);assert.equal(h.ui.opened,undefined);
 assert.equal(h.requests.length,0);assert.equal(h.saved.length,0);assert.equal(h.analyses.length,0);
});

test('a changed server result requires an explicit load choice when retained draft evidence cannot be replaced', async () => {
 const h=harness();h.recovery.startCopilot();h.complete();await settle();
 const C=h.window.__TaxonomyAnalysisSessionContext;
 C.canHydrateAnalysisResult=()=>false;
 h.S.evaluatedNodes=new Set(['legacy']);h.S.currentArchView={notes:['Legacy local view']};
 const saved=h.snapshot();
 saved.recovery={...saved.recovery,version:8,state:'COMPLETED',openQuestions:[]};
 saved.result={...saved.result,recovery:saved.recovery,status:'SUCCESS',reasons:{BP:'New server rationale'},
   copilot:{schemaVersion:2,state:'COMPLETED',notes:['Saved server report']}};
 await h.recovery.refresh();
 assert.equal(h.S.currentReasons.BP,'Original reason');
 assert.match(h.ui.message,/earlier evidence|local evidence/i);
 assert.ok(h.options().some(option=>option.id==='analysisRecoveryLoadResult'));
 await h.act('analysisRecoveryLoadResult');
 assert.equal(h.S.currentReasons.BP,'New server rationale');
 assert.equal(h.S.currentCopilot.state,'COMPLETED');
 assert.equal(h.S.currentArchView,null);assert.equal(h.S.evaluatedNodes.size,0);
 assert.equal(h.S.recoveryContext.evidenceConflict,false);
 assert.equal(h.analyses.length,1);
 assert(h.requests.every(request=>request.method==='GET'));
});

for(const change of ['manual edit','workspace']) test(`an explicit saved-result read cannot replace a later ${change}`,async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();
 h.window.__TaxonomyAnalysisSessionContext.canHydrateAnalysisResult=()=>false;
 const saved=h.snapshot();saved.recovery={...saved.recovery,version:8,state:'COMPLETED',openQuestions:[]};
 saved.result={...saved.result,recovery:saved.recovery,reasons:{BP:'New server rationale'}};
 await h.recovery.refresh();
 let resolve;const read=new Promise(yes=>{resolve=yes;});
 h.readResponses.push({ok:true,json:()=>read});
 const loading=h.act('analysisRecoveryLoadResult');await settle();
 if(change==='manual edit')h.S.currentReasons={BP:'New local edit'};
 else h.runtime.workspaceId='different-workspace';
 resolve(saved);await loading;
 assert.equal(h.S.currentReasons.BP,change==='manual edit'?'New local edit':'Original reason');
 assert.equal(h.S.recoveryContext.evidenceConflict,true);
 assert.equal(h.analyses.length,1);assert(h.requests.every(request=>request.method==='GET'));
});

test('fresh Copilot opts into durable questions and prevents duplicate starts',async()=>{
 const h=harness();h.recovery.startCopilot();h.recovery.startCopilot();assert.equal(h.analyses.length,1);
 assert(h.analyses[0].resumable);assert.equal(h.analyses[0].continuationAction,'START');
 h.complete();await settle();assert(h.ui.opened);assert.equal(h.S.analysisRecovery.state,'PAUSED');assert.equal(h.followups(),0);assert.equal(h.timers.size,0);
});
test('scoped Copilot freezes selection and does not infer global gaps after selected work completes',async()=>{
 const h=harness();
 const selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
 let nextScope=selected;
 h.window.TaxonomyAnalysisScope={read:()=>nextScope,
   acceptResult:scope=>{h.S.lastAnalysisScope=scope;},
   restrictsGlobalAnalysis:scope=>scope?.mode==='TAXONOMIES_ONLY'||Boolean(scope?.taxonomyRoots?.length)};
 h.recovery.startCopilot();
 assert.deepEqual(JSON.parse(JSON.stringify(h.analyses[0].analysisScope)),selected);
 assert.equal(h.analyses[0].includeArchitectureView,false);
 nextScope={taxonomyRoots:['CP'],mode:'FULL'};
 h.complete('COMPLETED');await settle();
 // This harness stubs scoring's normal response hydration. Exercise the actual
 // recovery restore path to hydrate evidence from the frozen server request.
 h.window.TaxonomyScoring.renderArchitectureView=()=>{};
 h.window.TaxonomyScoring.renderSuggestedRelations=()=>{};
 await h.recovery.refresh();
 assert.equal(h.S.recoveryContext.observationError,null);
 assert.deepEqual(JSON.parse(JSON.stringify(h.S.lastAnalysisScope)),selected);
 assert.deepEqual(JSON.parse(JSON.stringify(h.S.recoveryContext.request.analysisScope)),selected);
 assert.equal(h.S.recoveryContext.followupState,'COMPLETED_SCOPED');
 assert.equal(h.followups(),0);assert.equal(h.panels.length,1);
 assert.match(h.panels[0],/selected analysis scope is complete/i);
});
test('rendered Retry continues the same operation and exact failed question revision',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();const id=h.analyses[0].continuationId;
 h.act('analysisRecoveryRetry');assert.equal(h.analyses.length,2);assert.equal(h.analyses[1].continuationId,id);
 assert.equal(h.analyses[1].continuationVersion,7);assert.equal(h.analyses[1].continuationQuestion,'question-a');
 assert.equal(h.timers.size,1,'A running retry of a confirmed local journal keeps observing');
 assert.equal(h.analyses[1].continuationAction,'RETRY');h.complete('COMPLETED');await settle();
 assert.equal(h.followups(),0);assert.equal(h.renderedReports.length,1);
 assert.equal(h.S.recoveryContext.followupState,'HISTORICAL');
});
test('leave-open continues other work without authorizing global gap or recommendation claims',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();h.act('analysisRecoverySkip');
 assert.equal(h.analyses[1].continuationAction,'SKIP');h.complete('COMPLETED_WITH_GAPS');await settle();
 assert.equal(h.followups(),0);assert.equal(h.panels.length,1);assert(h.recovery.hasOpenEvaluations());
 assert.equal(h.S.recoveryContext.followupState,'COMPLETED_WITH_GAPS');assert.match(h.ui.message,/partial result/i);
});
test('cancel is an authenticated scoped command and retains stored valid scores',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();await h.recovery.cancel();
 assert.equal(h.requests.at(-1).method,'POST');assert.equal(h.requests.at(-1).workspace,'ws-a');
 assert(h.requests.at(-1).url.endsWith('/cancel'));assert.equal(h.S.currentScores.BP,100);
 assert.equal(h.S.analysisRecovery.state,'CANCELLED');assert.equal(h.analyses.length,1);
});
test('a late response after switching workspace never releases enrichment',async()=>{
 const h=harness();h.recovery.startCopilot();h.runtime.workspaceId='ws-b';h.complete('COMPLETED');await settle();
 assert.equal(h.followups(),0);assert.equal(h.S.analysisRecovery.state,'RUNNING');
});
test('an invalidated run cannot update the newly selected scope',async()=>{
 const h=harness();h.recovery.startCopilot();h.runtime.analysisGeneration++;h.emit('taxonomy:analysis-invalidated');
 h.complete('COMPLETED');await settle();assert.equal(h.followups(),0);assert.equal(h.fields.copilotBtn.disabled,false);
});
test('saved successful follow-up stages are not repeated after a later failed stage',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();let a=0,b=0;
 await h.recovery.stage('GAPS',async()=>{a++;return {totalGaps:1};});
 await assert.rejects(h.recovery.stage('PATTERNS',async()=>{b++;throw Error('HTTP 503');}));
 await h.recovery.stage('GAPS',async()=>{a++;return {};});
 await h.recovery.stage('PATTERNS',async()=>{b++;return {patterns:[]};});
 assert.equal(a,1);assert.equal(b,2);assert(h.saved.at(-1).recoveryContext.followups.GAPS);
});
test('scope changes while a follow-up is in flight discard its response',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();let resolve;
 const work=h.recovery.stage('GAPS',()=>new Promise(r=>{resolve=r;}));h.fields.businessText.value='Another requirement';resolve({totalGaps:0});
 await assert.rejects(work);assert.equal(h.S.recoveryContext.followups.GAPS,undefined);
});

test('import detaches the old journal pointer without discarding imported coverage',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();
 const coverage=h.S.analysisCoverage;h.emit('taxonomy:analysis-evidence-imported');
 assert.equal(h.S.recoveryContext,null);assert.equal(h.S.analysisRecovery,null);
 assert.equal(h.S.analysisCoverage,coverage);assert.equal(h.recovery.isManaged(),false);
 assert.equal(h.fields.copilotBtn.disabled,false);
});
test('translated progress labels do not change cached stage identities',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();let calls=0;
 await h.recovery.stage('gap',async()=>{calls++;return {};},'Lückenprüfung');
 await h.recovery.stage('gap',async()=>{calls++;return {};},'Gap analysis');
 assert.equal(calls,1);
});

test('a runtime stop can continue independent work while an earlier area remains skipped',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete('STOPPED');await settle();
 assert(h.options().some(o=>o.id==='analysisRecoveryContinue'));
 h.act('analysisRecoveryContinue');assert.equal(h.analyses[1].continuationAction,'CONTINUE');
 assert.equal(h.analyses[1].continuationQuestion,null);h.complete('COMPLETED_WITH_GAPS');await settle();
 assert.equal(h.followups(),0);
});


test('imported open evidence cannot authorize the public Copilot follow-up flow',async()=>{
 const h=harness();h.loadAnalysis();
 h.S.currentScores={BP:100};h.S.lastAnalysisStatus='PARTIAL';
 h.S.analysisCoverage={failedOrBlockedNodes:2,nodes:{}};
 h.emit('taxonomy:analysis-evidence-imported');
 assert.equal(h.recovery.isManaged(),false);
 await h.window.TaxonomyAnalysis.runCopilotFlow();
 assert.deepEqual(h.derivedRequests,[], 'Missing assessments must not become global absence claims after import');
 assert.match(h.fields.copilotContent.innerHTML,/partial|unassessed/i);
});
for(const [method,panel] of [['runPatternDetection','patternDetectionContent'],['runRecommendation','recommendationContent']]){
 test(`${method} explains why imported unknown evidence is insufficient, without a journal dialog`,async()=>{
  const h=harness();h.loadAnalysis();h.S.currentScores={BP:100};h.S.analysisCoverage={failedOrBlockedNodes:1};
  h.emit('taxonomy:analysis-evidence-imported');
  await h.window.TaxonomyAnalysis[method]();
  assert.deepEqual(h.derivedRequests,[]);
  assert.match(h.fields[panel].innerHTML || '',/partial|unassessed/i,
    'Clicking a blocked action must not silently do nothing');
 });
}
for (const [method, panel, urls] of [
 ['runPatternDetection', 'patternDetectionContent', ['/api/patterns/detect']],
 ['runRecommendation', 'recommendationContent', ['/api/recommend']],
 ['runCopilotFlow', 'copilotContent', ['/api/gap/analyze', '/api/patterns/detect', '/api/recommend']]
]) {
 for (const [label, coverage] of [
  ['missing', undefined], ['null', null], ['incomplete', {nodes:{}}],
  ['without known failures', {failedOrBlockedNodes:0, nodes:{}}]
 ]) {
  test(`${method} blocks legacy PARTIAL evidence with ${label} coverage`, async () => {
   const h = harness(); h.loadAnalysis();
   h.S.currentScores = {BP:100}; h.S.lastAnalysisStatus = 'PARTIAL';
   h.S.analysisCoverage = coverage;
   h.emit('taxonomy:analysis-evidence-imported');

   await h.window.TaxonomyAnalysis[method](); await settle();

   assert.deepEqual(h.derivedRequests, [], 'A partial status cannot authorize global conclusions');
   assert.match(h.fields[panel].innerHTML || '', /partial|unassessed/i);
   assert.deepEqual(h.S.currentScores, {BP:100}, 'Blocking enrichment retains valid local scores');
  });
 }
 test(`${method} retains completed legacy evidence without coverage`, async () => {
  const h = harness(); h.loadAnalysis();
  h.S.currentScores = {BP:100}; h.S.lastAnalysisStatus = 'SUCCESS';

  await h.window.TaxonomyAnalysis[method](); await settle();

  assert.deepEqual(h.derivedRequests, urls);
 });
}
for (const coverage of [undefined, null, {nodes:{}}, {failedOrBlockedNodes:0,nodes:{}}, {failedOrBlockedNodes:3}]) {
 test('selected model obligations remain separate from partial relevance evidence', async()=>{
  const h=harness();h.loadAnalysis();h.S.currentScores={BP:100};h.S.lastAnalysisStatus='PARTIAL';h.S.analysisCoverage=coverage;
  h.emit('taxonomy:analysis-evidence-imported');
  await h.window.TaxonomyAnalysis.runGapAnalysis();
  assert.deepEqual(h.derivedRequests,['/api/gap/analyze']);
  assert.equal(h.derivedBodies[0].evidenceCompleteness,'INCOMPLETE');
  assert.equal(h.derivedBodies[0].profileId,'compatibility');
  assert.equal(h.derivedBodies[0].scores,undefined,'Partial ranked evidence cannot be promoted to model obligations');
  assert.match(h.fields.gapAnalysisContent.innerHTML,/analysis.evidence.noObligations/);
  assert.doesNotMatch(h.fields.gapAnalysisContent.innerHTML,/alert-success/);
 });
}
test('a failed follow-up checkpoint pauses and retry persists the result without repeating the operation',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();let calls=0;
 h.window.TaxonomyAnalysisSession.saveNow=async()=>false;
 const operation=async()=>{calls++;return {totalGaps:0};};
 await assert.rejects(h.recovery.stage('gap',operation),/sav|persist/i);
 assert.equal(calls,1);
 h.window.TaxonomyAnalysisSession.saveNow=async()=>true;
 const result=await h.recovery.stage('gap',operation);
 assert.equal(result.totalGaps,0);assert.equal(calls,1);
});
test('changing the workspace during follow-up persistence never releases a result to the new workspace',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete();await settle();let release;
 h.window.TaxonomyAnalysisSession.saveNow=()=>new Promise(resolve=>{release=resolve;});
 const work=h.recovery.stage('gap',async()=>({totalGaps:0}));
 await settle();assert.equal(typeof release,'function');
 h.runtime.workspaceId='ws-b';release(true);
 await assert.rejects(work,/context|scope/i);
});

test('interrupted unvisited catalogue rows are explicitly labelled unassessed',()=>{
 const h=harness(),header=node(),attributes=new Map([['data-code','CP']]);
 const row={getAttribute:key=>attributes.get(key)||'',setAttribute:(key,value)=>attributes.set(key,value),
  querySelector:()=>header};
 header.querySelector=()=>header.children.find(child=>child.className==='analysis-coverage-node')||null;
 header.getAttribute=()=>'';header.removeAttribute=()=>{};
 h.document.createTextNode=text=>({textContent:text});
 h.document.createElement=node;
 h.fields.taxonomyTree={querySelectorAll:()=>[row]};h.fields.analysisCoverageWarning=node();
 for(const state of ['PAUSED','STOPPED','CANCELLED']){
  h.S.analysisCoverage={failedOrBlockedNodes:1,nodes:{CP:{state:'UNKNOWN',descendants:'UNASSESSED',reason:'INTERRUPTED:'+state}}};
  h.recovery.renderCoverage();
  assert.equal(header.querySelector()?.textContent,'Unassessed');
  assert.equal(attributes.get('aria-describedby'),undefined,'The row wrapper does not own the header description');
 }
 assert.equal(header.children.filter(child=>child.className==='analysis-coverage-node').length,1,'Status refresh must retain the same accessible node badge');
});

const renderedText = element => [element.textContent, ...element.children.map(renderedText)].join(' ');
const descendants = element => [element, ...element.children.flatMap(descendants)];
test('recovery renders structured prompt paragraphs and copies the retained prompt exactly', async () => {
 const h = harness(); h.recovery.startCopilot(); h.complete(); await settle(); h.recovery.open();
 const details = descendants(h.ui.body).find(el => el.tagName === 'details'
  && el.children.some(child => child.textContent === 'Show prompt and response'));
 const original = 'First requirement.\n\nSecond requirement with literal \\n.';
 const prompt = 'Review the affected nodes.\nINPUT\n' + JSON.stringify({ original });
 const rawResponse = 'The recorded provider answer.';
 h.readResponses.push({ ok: true, json: async () => ({ prompt, rawResponse }) });
 assert.ok(details);
 details.open = true; await details.fire('toggle');
 const elements = descendants(details);
 assert.ok(elements.some(el => el.tagName === 'pre' && el.textContent === original));
 assert.ok(elements.some(el => el.tagName === 'pre' && el.textContent === rawResponse));
 const copy = elements.find(el => el.tagName === 'button' && el.textContent === 'Copy raw prompt');
 assert.ok(copy);
 await copy.fire('click');
 assert.deepEqual(h.copied, [prompt]);
});

test('an unknown node-only source cannot allocate a relation extension identity', async()=>{
 const h=harness();h.window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'}),restrictsGlobalAnalysis:()=>true};
 h.recovery.startCopilot();h.complete('COMPLETED');await settle();h.loadRelationsExtension();
 assert.equal(h.fields.extendAnalysisRelationsBtn.disabled,false);
 const id=h.S.recoveryContext.id;h.readResponses.push(new TypeError('Failed to fetch'));await h.recovery.refresh();
 h.window.TaxonomyRelationsExtension.render();
 assert.equal(h.fields.extendAnalysisRelationsBtn.disabled,true);
 assert.match(h.fields.analysisRelationsExtensionHint.textContent,/status/i);
 h.recovery.extendRelations();assert.equal(h.S.recoveryContext.id,id);assert.equal(h.analyses.length,1);
});
test('unknown status also blocks direct follow-up work on a previously complete result',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete('COMPLETED');await settle();
 h.readResponses.push(new TypeError('Failed to fetch'));await h.recovery.refresh();let calls=0;
 assert.equal(h.recovery.hasOpenEvaluations(),true);
 await assert.rejects(h.recovery.stage('EXTRA',async()=>{calls++;return {};}));assert.equal(calls,0);
});
test('a processing failure in a newer status response is reported without claiming a network failure',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete('STOPPED');await settle();
 const snapshot=JSON.parse(JSON.stringify(h.snapshot()));snapshot.recovery.version=9;snapshot.result.recovery=snapshot.recovery;
 h.readResponses.push({ok:true,json:async()=>snapshot});
 h.window.TaxonomyScoring.renderArchitectureView=()=>{throw new Error('Cannot render retained model');};
 await h.recovery.refresh();
 assert.equal(h.S.recoveryContext.syncState,'UNAVAILABLE');
 assert.match(h.S.recoveryContext.observationError,/Cannot render retained model/);
 assert.match(renderedText(h.ui.body),/status response/i);
 assert.doesNotMatch(h.ui.message,/Connection interrupted/i);
 assert(!h.options().some(option=>option.id==='analysisRecoveryContinue'));
});
test('successful cancellation confirms the final status after a failed observation',async()=>{
 const h=harness();h.recovery.startCopilot();h.complete('STOPPED');await settle();
 h.readResponses.push(new TypeError('Failed to fetch'));await h.recovery.refresh();await h.recovery.cancel();
 h.recovery.open();assert.equal(h.S.analysisRecovery.state,'CANCELLED');
 assert.equal(h.S.recoveryContext.syncState,null);assert.equal(h.S.recoveryContext.observationError,null);
 assert.match(h.ui.message,/Cancelled/);assert.doesNotMatch(h.ui.message,/status unknown/i);
});
test('a read already in flight cannot replace synchronization after a rejected decision', async()=>{
 const h=harness();h.recovery.startCopilot();h.complete('STOPPED');await settle();
 const old=JSON.parse(JSON.stringify(h.snapshot())), latest=JSON.parse(JSON.stringify(old));
 latest.recovery.version=9;latest.result.recovery=latest.recovery;
 h.act('analysisRecoveryRetry');
 let release;h.readResponses.push(new Promise(resolve=>{release=resolve;}));
 const priorRead=h.recovery.refresh({background:true});await settle();
 h.readResponses.push({ok:true,json:async()=>latest});
 h.reject(Object.assign(new Error('A newer operation revision exists; refresh before deciding'),{status:409}));
 await settle();
 assert(!h.options().some(option=>option.id==='analysisRecoveryRetry'));
 release({ok:true,json:async()=>old});await priorRead;await settle();
 assert.equal(h.requests.filter(request=>request.method==='GET').length,2,'The outcome requires a read sent after the rejected write');
 assert.equal(h.S.analysisRecovery.version,9);assert.equal(h.analyses.length,2);
 assert.equal(h.ui.errorText,null);
});
for(const late of ['old response','old connection failure']) {
 test(`a ${late} cannot overwrite a newer confirmed analysis result`,async()=>{
  const h=harness();h.recovery.startCopilot();h.complete('STOPPED');await settle();
  const old=JSON.parse(JSON.stringify(h.snapshot()));h.act('analysisRecoveryRetry');
  let release,reject;h.readResponses.push(new Promise((a,b)=>{release=a;reject=b;}));
  const read=h.recovery.refresh({background:true});await settle();
  const result=h.complete('COMPLETED');result.recovery.version=11;result.rawScores.BP=75;result.scores.BP=75;await settle();
  if(late==='old response')release({ok:true,json:async()=>old});else reject(new TypeError('Failed to fetch'));
  await read;await settle();
  assert.equal(h.S.analysisRecovery.version,11);assert.equal(h.S.analysisRecovery.state,'COMPLETED');
  assert.equal(h.S.currentScores.BP,75);assert.equal(h.S.recoveryContext.syncState,null);
  assert.equal(h.analyses.length,2);
 });
}
for (const language of ['de', 'en']) {
 test(`${language} an explicitly cleared relation report cannot revive an old stop reason`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  const result=h.complete('STOPPED'); result.recovery.openQuestions=[];
  result.relationSearchReport=null;
  result.architectureView={relationSearchReport:{stopReason:'TIME_LIMIT: obsolete nested report'}};
  await settle();
  assert.doesNotMatch(renderedText(h.ui.body),/obsolete nested report/);
  assert.match(renderedText(h.ui.body),language==='de' ? /Kein konkreter Unterbrechungsgrund gespeichert/ : /No specific interruption reason was recorded/);
 });
 test(`${language} progress summaries are separate from the recorded interruption`, async () => {
  for(const stopReason of ['', 'TIME_LIMIT: completed evidence retained']) {
   const h=harness(language); h.recovery.startCopilot();
   const result=h.complete('STOPPED'); result.recovery.openQuestions=[];
   result.errorMessage='RELATION_SEARCH_PARTIAL: 24/24 evaluation attempts; 12 unfinished search batches. '+stopReason;
   result.relationSearchReport={stopReason,warnings:[],result:{unfinished:[]}};
   await settle();
   const body=renderedText(h.ui.body);
   if(stopReason) assert.equal(body.split(stopReason).length-1,1);
   else assert.match(body,language==='de' ? /Kein konkreter Unterbrechungsgrund gespeichert/ : /No specific interruption reason was recorded/);
  }
 });
 test(`${language} a rejected stale retry loads the new revision without repeating the decision`, async () => {
  const h=harness(language); h.recovery.startCopilot(); h.complete('STOPPED'); await settle();
  const before=h.analyses.length, oldRetry=h.options().find(option=>option.id==='analysisRecoveryRetry').handler;
  oldRetry();
  const snapshot=JSON.parse(JSON.stringify(h.snapshot()));
  snapshot.recovery.version=9; snapshot.recovery.completedCalls=97;
  snapshot.recovery.openQuestions=[{key:'new-question',nodes:['IP-2051'],attempts:1,error:'RELATION_UNRESOLVED: Which time data?'}];
  snapshot.result.recovery=snapshot.recovery;
  h.readResponses.push({ok:true,json:async()=>snapshot});
  h.reject(Object.assign(new Error('A newer operation revision exists; refresh before deciding'),{httpStatus:409}));
  await settle();
  assert.equal(h.S.analysisRecovery.version,9);
  assert.equal(h.analyses.length,before+1,'Only the rejected explicit action was sent');
  assert.match(renderedText(h.ui.body),language==='de' ? /aktuellen Stand geladen/ : /loaded the current state/);
  assert.equal(h.ui.errorText,null,'A resolved conflict must not remain as a raw error banner');
  oldRetry(); assert.equal(h.analyses.length,before+1,'A control from the old revision cannot authorize a new write');
  h.act('analysisRecoveryContinue');
  assert.equal(h.analyses.at(-1).continuationVersion,9);
  assert.equal(h.analyses.at(-1).continuationAction,'CONTINUE');
  h.complete('COMPLETED_WITH_GAPS'); await settle();
 });
 test(`${language} an unreachable status offers connection recovery and blocks stale model decisions`, async () => {
  const h=harness(language); h.recovery.startCopilot(); h.complete('STOPPED'); await settle();
  const retry=h.options().find(option=>option.id==='analysisRecoveryRetry').handler;
  retry(); h.readResponses.push(new TypeError('Failed to fetch')); h.reject(new TypeError('Failed to fetch'));
  await settle();
  assert.match(h.ui.message,language==='de' ? /Status unbekannt/ : /status unknown/i);
  assert.match(renderedText(h.ui.body),language==='de' ? /Verbindung zur Anwendung/ : /connection to the application/i);
  for(const id of ['analysisRecoveryRetry','analysisRecoverySkip','analysisRecoveryContinue'])
   assert(!h.options().some(option=>option.id===id),'Unsafe action must be unavailable: '+id);
  assert(h.options().some(option=>option.id==='analysisRecoveryRefresh'));
  retry(); h.recovery.startCopilot(); h.recovery.startManagedAnalysis(); assert.equal(h.analyses.length,2,'Unknown outcome cannot create another provider request or identity');
  const snapshot=JSON.parse(JSON.stringify(h.snapshot()));
  snapshot.recovery.version=10; snapshot.recovery.state='RUNNING';
  h.readResponses.push({ok:true,json:async()=>snapshot});
  await h.act('analysisRecoveryRefresh');
  assert.equal(h.S.analysisRecovery.version,10);
  assert.match(h.ui.message,language==='de' ? /läuft/ : /running/i);
  assert(!h.options().some(option=>option.id==='analysisRecoveryRetry'));
  assert.equal(h.analyses.length,2);
 });
 test(`${language} an unconfirmed cancellation is explained and never resubmitted automatically`, async () => {
  const h=harness(language);h.recovery.startCopilot();h.complete('STOPPED');await settle();
  const request=h.window.TaxonomyAnalysisSessionApi.request;let cancels=0;
  h.window.TaxonomyAnalysisSessionApi.request=async(url,options,workspace)=>{
   if(options.method==='POST'){cancels++;throw new TypeError('Failed to fetch');}
   return request(url,options,workspace);
  };
  h.readResponses.push(new TypeError('Failed to fetch'));await h.recovery.cancel();await settle();
  assert.match(h.ui.message,language==='de' ? /Status unbekannt/ : /status unknown/i);
  assert(h.options().some(option=>option.id==='analysisRecoveryRefresh'));
  assert(!h.options().some(option=>option.id==='analysisRecoveryRetry'));
  assert.equal(cancels,1);assert.equal(h.analyses.length,1);
 });
 test(`${language} status refresh remains available for a stopped run without a transport error`, async () => {
  const h=harness(language); h.recovery.startCopilot(); h.complete('STOPPED'); await settle();
  assert(h.options().some(option=>option.id==='analysisRecoveryRefresh'));
  h.readResponses.push(new Error('Network request failed'));
  await h.act('analysisRecoveryRefresh');
  assert(!h.options().some(option=>option.id==='analysisRecoveryContinue'));
 });
 test(`${language} a valid semantic question explains why another model request may not resolve it`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  const result=h.complete('STOPPED');
  result.recovery.openQuestions=[{key:'relation-a',nodes:['CP-1122'],attempts:2,error:'RELATION_UNRESOLVED: Does time tracking belong here?'}];
  await settle();
  assert.match(renderedText(h.ui.body),language==='de' ? /fachliche Zuordnung/ : /semantic assignment/i);
  assert.match(renderedText(h.ui.body),language==='de' ? /gleichen? Unsicherheit/ : /same uncertainty/);
  assert.equal(h.options()[0].id,'analysisRecoveryContinue','Independent saved work is the first action');
 });
 test(`${language} a source clarification does not hide the recorded runtime stop`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  const result=h.complete('STOPPED');
  result.errorMessage='TIME_LIMIT: completed evidence retained; no further model evaluations.';
  result.recovery.openQuestions=[{key:'relation-a',nodes:['CP-1000','CP-1023','CP-1122'],attempts:1,
   error:'RELATION_UNRESOLVED: CP-1122: Does IT Services include administrative time tracking?'}];
  await settle();
  const body=renderedText(h.ui.body);
  assert.match(body,/TIME_LIMIT/);
  assert.match(body,/Does IT Services include administrative time tracking/);
  assert.match(body,language==='de' ? /Grund der Unterbrechung/ : /Reason for interruption/);
  assert.doesNotMatch(body,/LLM-Bewertung fehlgeschlagen|LLM assessment failed/);
  h.act('analysisRecoveryContinue');
  assert.equal(h.analyses[1].continuationAction,'CONTINUE');
  assert.equal(h.analyses[1].continuationQuestion,null);
  assert.equal(h.analyses[1].continuationQuestions.length,0);
  h.complete('COMPLETED_WITH_GAPS'); await settle();
  assert.equal(h.followups(),0);
 });
 test(`${language} relation budget evidence survives result hydration and refresh`, async () => {
  for (const report of [
   {stopReason:'MEMORY_PRESSURE: completed evidence retained'},
   {warnings:['SOURCE_UNRESOLVED CP-1122: Catalogue scope?', 'SOURCE_LIMIT: 9 sources remain unassessed.']},
   {result:{unfinished:[{reason:'CALL_BUDGET',question:''}]}},
   {warnings:['WORK_LIMIT: remaining searches retained']},
   {warnings:['TOTAL_CALL_BUDGET: cumulative budget exhausted']}
  ]) {
   const h=harness(language); h.recovery.startCopilot();
   const result=h.complete('STOPPED'); result.relationSearchReport=report;
   await settle();
   const reason=report.stopReason || report.warnings?.at(-1) || 'CALL_BUDGET';
   assert(renderedText(h.ui.body).includes(reason),reason);
   h.S.recoveryContext.pauseReason=null;
   await h.recovery.refresh(); h.recovery.open();
   assert.equal(h.S.recoveryContext.observationError,null,renderedText(h.ui.body));
   assert(renderedText(h.ui.body).includes(reason),'refresh: '+reason);
   assert.equal(h.analyses.length,1,'reading diagnostics cannot authorize another provider call');
  }
 });
 test(`${language} a memory stop offers saved journal recovery after pressure clears, even with an earlier budget warning`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  h.window.TaxonomyRoleSurface={isAdministrator:()=>true};
  h.window.navigateToPage=()=>{};
  h.fields['pref-relations-section']=node();
  const result=h.complete('STOPPED');
  result.errorMessage='RELATION_SEARCH_PARTIAL: 1/12 evaluation attempts';
  result.relationSearchReport={stopReason:'MEMORY_PRESSURE: completed evidence retained', warnings:['SOURCE_LIMIT: more work remains']};
  await settle();
  const body=renderedText(h.ui.body);
  assert.match(body,language==='de' ? /genügend Serverspeicher/ : /sufficient server memory/);
  assert.doesNotMatch(body,language==='de' ? /Quellengrenze dieses Abschnitts/ : /source limit for this section/);
  assert(!h.options().some(option=>option.id==='analysisRecoveryBudgetSettings'));
  assert(h.options().some(option=>option.id==='analysisRecoveryContinue'));
  assert.equal(h.analyses.length,1,'reading the stop reason does not resume work');
 });
 test(`${language} budget-stop navigation closes the dialog, focuses server settings and never starts work`, async () => {
  for (const code of ['CALL_BUDGET', 'TOTAL_CALL_BUDGET', 'SOURCE_LIMIT', 'WORK_LIMIT']) {
   const h=harness(language), actions=[]; let administrator=true;
   h.window.TaxonomyRoleSurface={isAdministrator:()=>administrator};
   h.window.navigateToPage=page=>{assert.equal(h.ui.opened,false);actions.push(page);};
   h.fields['pref-relations-section']=Object.assign(node(),{
    scrollIntoView(){actions.push('scroll');},focus(){actions.push('focus');}
   });
   h.recovery.startCopilot();const result=h.complete('STOPPED');
   result.relationSearchReport={stopReason:code};await settle();
   assert(h.options().some(option=>option.id==='analysisRecoveryBudgetSettings'),code);
   h.act('analysisRecoveryBudgetSettings');
   assert.deepEqual(actions,['preferences','scroll','focus']);
   assert.equal(h.analyses.length,1);assert.equal(h.requests.length,0);
   h.recovery.open();administrator=false;
   h.act('analysisRecoveryBudgetSettings');assert.equal(actions.length,3,'role is checked again at activation');
   h.recovery.open();assert(!h.options().some(option=>option.id==='analysisRecoveryBudgetSettings'));
  }
 });
 test(`${language} recovery separates the saved cumulative budget from new assessments and incomplete work`, async () => {
  const h=harness(language);
  h.window.TaxonomyScoring.acceptRelationSearchReport=result=>{h.S.currentRelationSearchReport=result.relationSearchReport;};
  h.recovery.startCopilot();const result=h.complete('STOPPED');
  result.relationSearchReport={stopReason:'TOTAL_CALL_BUDGET',budget:{callsPerSlice:256,
   maxTotalCalls:4096,newCalls:512,spentCalls:4096,automatic:true},
   progress:{completedSearches:28,totalSearches:80,unresolvedSearches:4,pendingSearches:48,verifiedRelations:12}};
  await settle();
  // The fixture stubs scoring's normal response hydration. A real read exercises
  // the recovery module's hydration of the same saved relation report.
  await h.recovery.refresh();h.recovery.open();
  const body=renderedText(h.ui.body);
  assert.match(body,language==='de' ? /Gesamtbudget.*4096.*4096/ : /Total budget.*4096.*4096/);
  assert.match(body,language==='de' ? /Neue Prüfungen.*512/ : /New evaluations.*512/);
  assert.match(body,language==='de' ? /Startbudget.*256/ : /Initial budget.*256/);
  assert.match(body,language==='de' ? /Sucharbeit.*offen/ : /search work.*open/i);
  assert(!h.options().some(option=>option.id==='analysisRecoveryBudgetSettings'),'ordinary users do not receive an admin action');
  assert.equal(h.analyses.length,1);assert.equal(h.followups(),0);
 });
 test(`${language} missing stop evidence is explicit and never inferred from a semantic question`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  const result=h.complete('STOPPED');
  result.recovery.openQuestions=[{key:'relation-a',nodes:['CP-1122'],attempts:1,
   error:'RELATION_UNRESOLVED: Which catalogue scope?'}];
  await settle();
  assert.match(renderedText(h.ui.body),language==='de' ? /Kein konkreter Unterbrechungsgrund gespeichert/ : /No specific interruption reason was recorded/);
  assert.doesNotMatch(renderedText(h.ui.body),/TIME_LIMIT|MEMORY_PRESSURE|CALL_BUDGET/);
 });
 test(`${language} completed semantic gaps are not presented as an interrupted run`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  const result=h.complete('COMPLETED_WITH_GAPS');
  result.errorMessage='RELATION_SEARCH_PARTIAL: semantic scope remains open';
  result.recovery.openQuestions=[{key:'relation-a',nodes:['CP-1122'],attempts:1,
   error:'RELATION_UNRESOLVED: Which catalogue scope?'}];
  await settle(); h.recovery.open();
  assert.match(renderedText(h.ui.body),/Which catalogue scope/);
  assert.doesNotMatch(renderedText(h.ui.body),/Reason for interruption|Grund der Unterbrechung/);
 });
 test(`${language} a stop without an open question shows its recorded reason once`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  const result=h.complete('STOPPED'); result.recovery.openQuestions=[];
  result.architectureView={relationSearchReport:{stopReason:'TIME_LIMIT: retained answers'}};
  await settle();
  assert.equal(renderedText(h.ui.body).split('TIME_LIMIT: retained answers').length-1,1);
  assert(h.options().some(option=>option.id==='analysisRecoveryContinue'));
 });
 test(`${language} recovery identifies an LLM assessment failure and explains retry and skip`, async () => {
  const h=harness(language); h.recovery.startCopilot(); h.complete(); await settle();
  h.S.analysisRecovery.openQuestions=[
   {key:'product-a',nodes:['IP-1365','IP-1676','IP-1775'],error:'Invalid independent product JSON',attempts:1,skipped:false},
   {key:'product-b',nodes:['IP-1800'],error:'HTTP 503',attempts:2,skipped:true,outcomeUncertain:true}
  ];
  h.recovery.open();
  const body=renderedText(h.ui.body), label=descendants(h.ui.body).find(n=>n.tagName==='label');
  assert.match(h.ui.message, language==='de' ? /Pausiert – Prüfung erforderlich/ : /Paused – review required/);
  assert.match(body,language==='de' ? /LLM-Bewertung fehlgeschlagen/ : /LLM assessment failed/);
  assert.match(label.textContent, language==='de' ? /Offene LLM-Bewertung.*betroffene Knoten/ : /Open LLM assessment.*affected nodes/);
  assert.doesNotMatch(body,/Open question|Offene Abfrage/);
  assert.equal(body.split('IP-1365').length-1,1,'Affected IDs appear once, in the selector');
  assert.match(body,language==='de' ? /interne LLM-Anfrage/ : /internal LLM request/);
  assert.match(body,language==='de' ? /neue KI-Anfrage/ : /new AI request/);
  assert.match(body,language==='de' ? /nicht bewertet/ : /unassessed/);
  const select=descendants(h.ui.body).find(n=>n.tagName==='select');
  select.value='product-b'; await select.fire('change');
  const changed=renderedText(h.ui.body);
  assert.match(changed,/HTTP 503/); assert.doesNotMatch(changed,/Invalid independent product JSON/);
  assert.match(changed,language==='de' ? /Versuche: 2/ : /Attempts: 2/);
  assert.match(changed,language==='de' ? /offengelassen/ : /left unassessed/);
  assert.match(changed,language==='de' ? /berechnet/ : /billed/);
  assert.match(changed,language==='de' ? /explizite Entscheidung erforderlich/ : /explicit decision is required/);
  assert.match(changed,language==='de' ? /Gespeicherte gültige Antworten werden ohne erneute Anbieteranfrage wiederverwendet/ : /Saved validated answers are reused without another provider request/);
  assert.equal(h.fields.analysisRecoverySkip.disabled,true);
  select.value='product-a'; await select.fire('change');
  assert.equal(h.fields.analysisRecoverySkip.disabled,false);
  assert.doesNotMatch(renderedText(h.ui.body),/billed|berechnet/);
  h.act('analysisRecoveryRetry');
  assert.equal(h.analyses[1].continuationQuestion,'product-a');
  assert.equal(h.analyses[1].continuationAction,'RETRY');
  h.complete('COMPLETED'); await settle();
 });
 test(`${language} unresolved relation evidence requires clarification without claiming a failed request`, async () => {
  const h=harness(language); h.recovery.startCopilot(); h.complete(); await settle();
  h.S.analysisRecovery.openQuestions=[
   {key:'relation-a',nodes:['BP-1327','BP-1481'],error:'RELATION_UNRESOLVED: review the retained response',attempts:1,skipped:false}
  ];
  h.recovery.open();
  const body=renderedText(h.ui.body);
  assert.match(h.ui.message,language==='de' ? /Prüfung erforderlich/ : /review required/);
  assert.match(body,language==='de' ? /Beziehungsbewertung erfordert Klärung/ : /Relation assessment needs clarification/);
  assert.doesNotMatch(body,/LLM-Bewertung fehlgeschlagen|LLM assessment failed|keine Frage an Sie|no question for you to answer/);
  assert.match(body,language==='de' ? /interne LLM-Anfrage/ : /internal LLM request/);
  assert(h.options().some(o=>o.id==='analysisRecoveryRetry'));
  assert(h.options().some(o=>o.id==='analysisRecoverySkip'));
 });
 test(`${language} an unresolved root displays its actual question and keeps valid sibling evidence`, async () => {
  const h=harness(language); h.recovery.startCopilot();
  const result=h.complete('COMPLETED_WITH_GAPS');
  const reason=language==='de' ? 'Die Erfassungskanäle sind offen. Soll das System vernetzt arbeiten?'
   : 'The recording channels are unspecified. Should the system use a network?';
  result.recovery.openQuestions=[{key:'root-co',nodes:['CO'],error:'ROOT_UNRESOLVED: '+reason,attempts:1,skipped:false}];
  result.analysisCoverage={failedOrBlockedNodes:2,nodes:{CO:{state:'UNKNOWN',score:null,effectiveRelevance:null,
   descendants:'UNASSESSED',reason:'CLARIFICATION: '+reason}}};
  await settle(); h.recovery.open();
  const body=renderedText(h.ui.body);
  assert.match(body,language==='de' ? /Bereichsrelevanz erfordert Klärung/ : /Area relevance needs clarification/);
  assert.ok(body.includes(reason),'the actual reason and question must be readable');
  assert.doesNotMatch(body,/LLM-Bewertung fehlgeschlagen|LLM assessment failed/);
  assert.match(body,language==='de' ? /gleichen? Unsicherheit/ : /same uncertainty/);
  assert.equal(h.S.currentRawScores.CO,undefined);
  assert.equal(h.S.currentRawScores.BP,100);
  assert.equal(h.S.currentScores['BP-1000'],80);
  assert.equal(h.S.currentReasons.BP,'Original reason');
  assert.equal(h.analyses.length,1,'opening a valid clarification must not spend another model call');
  h.act('analysisRecoverySkip');
  assert.equal(h.analyses.length,2);
  assert.equal(h.analyses[1].continuationAction,'SKIP');
  assert.equal(h.analyses[1].continuationQuestion,'root-co');
  assert.equal(h.S.currentRawScores.BP,100,'leaving one root open retains other evidence');
  h.complete('COMPLETED_WITH_GAPS'); await settle();
 });
 test(`${language} a single failed assessment labels the affected nodes`, async () => {
  const h=harness(language); h.recovery.startCopilot(); h.complete(); await settle();
  const body=renderedText(h.ui.body);
  assert.match(body,language==='de' ? /Betroffene Knoten: BP-1327, BP-1481/ : /Affected nodes: BP-1327, BP-1481/);
  assert.equal(body.split('BP-1327').length-1,1);
 });
}
test('durable Artemis question recovery uses progress events and explicit decisions without a fixed observation timer',async()=>{
 const h=harness();h.recovery.startCopilot();assert.equal(h.analyses.length,1);assert.equal(h.timers.size,0);
 h.emit('taxonomy:analysis-progress',{transport:'artemis',operationId:'durable-operation',status:'RUNNING',node:'CP'});
 assert.equal(h.timers.size,0);assert.equal(h.S.recoveryContext.distributed,true);
 assert.equal(h.S.recoveryContext.operationId,'durable-operation');
 h.complete();await settle();assert.equal(h.analyses.length,1);assert.equal(h.requests.length,0);
 h.act('analysisRecoveryRetry');assert.equal(h.analyses.length,2);assert.equal(h.timers.size,0);
 assert.equal(h.analyses[1].continuationVersion,7);assert.equal(h.analyses[1].continuationQuestion,'question-a');
 h.complete('COMPLETED');await settle();assert.equal(h.timers.size,0);
});

test('normal managed analysis retains a durable node-only source without Copilot followups',async()=>{
 const h=harness();
 h.window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'}),restrictsGlobalAnalysis:()=>false};
 assert.equal(typeof h.recovery.startManagedAnalysis,'function','normal node-only analysis needs a durable managed start');
 h.recovery.startManagedAnalysis();
 assert.equal(h.analyses.length,1); assert.equal(h.analyses[0].resumable,true);
 const sourceId=h.analyses[0].continuationId;
 h.complete('COMPLETED'); await settle();
 assert.equal(h.S.recoveryContext.id,sourceId); assert.equal(h.followups(),0);
});

test('explicit relations extension freezes the original requirement, source revision and selected evidence',async()=>{
 const h=harness(); const selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};
 h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
 h.recovery.startCopilot(); const sourceId=h.S.recoveryContext.id;
 h.complete('COMPLETED');await settle();
 assert.equal(typeof h.recovery.extendRelations,'function','completed node-only evidence needs an explicit extension action');
 h.fields.providerSelect.value='GEMINI';
 h.recovery.extendRelations();h.recovery.extendRelations();
 assert.equal(h.analyses.length,2);
 const extension=h.analyses[1];
 assert.equal(extension.relationSourceContinuationId,sourceId);assert.equal(extension.relationSourceVersion,7);
 assert.notEqual(extension.continuationId,sourceId);assert.equal(extension.businessText,'Hospital communications');
 assert.equal(extension.provider,'CUSTOM_OPENAI');assert.equal(extension.analysisScope.mode,'FULL');
 assert.deepEqual(Array.from(extension.analysisScope.taxonomyRoots),['CP']);
 assert.equal(extension.rawScores,undefined);assert.equal(extension.scores,undefined);
 h.complete('COMPLETED');await settle();assert.equal(h.followups(),0);
});

test('edited requirement cannot extend a retained node-only source',async()=>{
 const h=harness();h.window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:[],mode:'TAXONOMIES_ONLY'}),restrictsGlobalAnalysis:()=>true};
 h.recovery.startCopilot();h.complete('COMPLETED');await settle();
 assert.equal(typeof h.recovery.extendRelations,'function');
 h.fields.businessText.value='Edited requirement';h.recovery.extendRelations();
 assert.equal(h.analyses.length,1);
});


test('an explicitly rejected extension preserves the source context and explains the rejection',async()=>{
 const h=harness();h.window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'}),restrictsGlobalAnalysis:()=>true};
 h.recovery.startCopilot();h.complete('COMPLETED');await settle();const sourceId=h.S.recoveryContext.id;
 h.recovery.extendRelations();h.reject(Object.assign(new Error('Saved catalogue changed'),{httpStatus:409}));await settle();
 assert.equal(h.S.recoveryContext.id,sourceId);assert.equal(h.S.analysisRecovery.state,'COMPLETED');
 assert.match(h.ui.errorText,/Saved catalogue changed/);assert.equal(h.analyses.length,2);
});

for (const change of ['raw score','effective score','reason','new assessment']) {
 test(`visible ${change} edits cannot be silently replaced by an older relations source`,async()=>{
  const h=harness();h.window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'}),restrictsGlobalAnalysis:()=>true};
  h.recovery.startCopilot();h.complete('COMPLETED');await settle();
  if(change==='raw score')h.S.currentRawScores.BP=99;
  else if(change==='effective score')h.S.currentScores.BP=99;
  else if(change==='reason')h.S.currentReasons.BP='Manually revised explanation';
  else h.S.currentRawScores['BP-new']=84;
  const visible=JSON.stringify([h.S.currentRawScores,h.S.currentScores,h.S.currentReasons]);
  h.recovery.extendRelations();await settle();
  assert.equal(h.analyses.length,1);assert.equal(JSON.stringify([h.S.currentRawScores,h.S.currentScores,h.S.currentReasons]),visible);
 });
}

// Reload the real versioned draft lifecycle, not a copy of the recovery module's
// private state. The provider request remains pending in the page being left.
function persistedRecovery(shared = {}, admissionReady = true) {
 const copy = value => JSON.parse(JSON.stringify(value));
 const selected = {taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};
 const id = '5da958bf-e34c-4320-a036-ae0f794789dc';
 const request = {businessText:'Hospital communications',provider:'CUSTOM_OPENAI',analysisScope:selected,includeArchitectureView:false};
 function result(version, state, score, reason) {
  return {recovery:{id,version,state,completedCalls:version,openQuestions:state==='PAUSED'?[{key:'question-a',nodes:['CP']}]:[]},
   rawScores:{CP:score},effectiveScores:{CP:score-5},scores:{CP:score-5},reasons:{CP:reason},analysisScope:selected,
   analysisCoverage:{failedOrBlockedNodes:state==='PAUSED'?1:0,nodes:{}},status:state==='PAUSED'?'PARTIAL':'SUCCESS'};
 }
 if (!shared.snapshot) {
  const paused=result(7,'PAUSED',80,'Accepted paused explanation');
  shared.snapshot={request,recovery:paused.recovery,result:paused};
  shared.storage=new Map([['taxonomy.recovery.active.v1',JSON.stringify({id,workspaceId:'ws-a'})]]);
 }
 const listeners=new Map(), timers=new Map(), fields={}, analyses=[], requests=[];let sequence=0, options=[];
 for(const name of ['businessText','copilotBtn','analyzeBtn','providerSelect','analysisRelationsExtension',
  'extendAnalysisRelationsBtn','analysisRelationsExtensionHint']) fields[name]=Object.assign(node(),{dataset:{}});
 fields.businessText.value=shared.draft?'':'Hospital communications';fields.providerSelect.value='CUSTOM_OPENAI';
 const S={taxonomyData:[{code:'CP',children:[]}],currentView:'list',evaluatedNodes:new Set()};
 const document={documentElement:{lang:'en'},getElementById:name=>fields[name]||null,querySelectorAll:()=>[],querySelector:()=>null,
  addEventListener(name,fn){if(!listeners.has(name))listeners.set(name,[]);listeners.get(name).push(fn);},
  dispatchEvent(event){for(const fn of listeners.get(event.type)||[])fn(event);}};
 const ui={update(){},close(){},error(){},isDismissed:()=>true,open(title,message,build,actions){options=actions;}};
 const window={TaxonomyState:S,TaxonomyRecoveryViewport:{mount:()=>ui},
  TaxonomyBrowse:{showStatus(){},renderView(){},updateExportGroupVisibility(){}},
  TaxonomyScoring:{renderArchitectureView(){},renderSuggestedRelations(){},runAnalysis(value){analyses.push(copy(value.continuation));return new Promise(()=>{});}},
  TaxonomyAnalysisScope:{read:()=>selected,acceptResult(){},restrictsGlobalAnalysis:()=>true},
  setTimeout(fn){timers.set(++sequence,fn);return sequence;},clearTimeout:key=>timers.delete(key),
  TaxonomyAnalysisSessionApi:{async request(url,configuration={}){
   requests.push({url,method:configuration.method || 'GET'});
   if(url.startsWith('/api/analysis-drafts/')) {
    if(configuration.method==='PUT') {
     const body=JSON.parse(configuration.body);
     assert.equal(body.expectedVersion,shared.draft?.version??null);
     shared.draft={version:(shared.draft?.version||0)+1,payload:copy(body.payload)};
    }
    return {ok:true,status:200,json:async()=>copy(shared.draft||null)};
   }
   const saved=shared.snapshots?.[url.split('/').at(-1)] || shared.snapshot;
   assert.equal(url,'/api/analysis-continuations/'+saved.recovery.id);
   if(shared.readGate)return shared.readGate;
   return {ok:true,json:async()=>copy(saved)};
  }}};
 const context=vm.createContext({window,document,crypto:webcrypto,console,Set,
  sessionStorage:{getItem:key=>shared.storage.get(key)||null,setItem:(key,value)=>shared.storage.set(key,value),removeItem:key=>shared.storage.delete(key)},
  setTimeout:window.setTimeout,clearTimeout:window.clearTimeout,
  CustomEvent:class {constructor(type,configuration={}){this.type=type;this.detail=configuration.detail;}}});
 const load=name=>vm.runInContext(readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/'+name,import.meta.url),'utf8'),context);
 load('taxonomy-analysis-session-core.js');const C=window.__TaxonomyAnalysisSessionContext;
 C.runtime.workspaceId='ws-a';C.runtime.analysisGeneration=0;C.runtime.sourceReady=admissionReady;C.showActionAlert=()=>{};
 load('taxonomy-analysis-session-draft.js');
 window.TaxonomyAnalysisSession={state:()=>({ready:C.runtime.sourceReady,workspaceId:C.runtime.workspaceId}),saveNow:()=>C.saveDraft()};
 if(!admissionReady)window.TaxonomyAnalysisSessionReady=Promise.resolve(true);
 recoveryFiles.forEach(file=>load(file));load('taxonomy-relations-extension.js');
 return {S,C,window,fields,analyses,shared,requests,
  sourceReady(){C.runtime.sourceReady=true;document.dispatchEvent({type:'taxonomy:analysis-source-ready',detail:{workspaceId:C.runtime.workspaceId}});},
  async restore(){if(shared.draft)await C.loadDraft();else document.dispatchEvent({type:'taxonomy:analysis-draft-restored'});await settle();},
  retry(){window.TaxonomyAnalysisRecovery.open();options.find(option=>option.id==='analysisRecoveryRetry').handler();},
  running(){shared.snapshot={...shared.snapshot,recovery:{...shared.snapshot.recovery,state:'RUNNING',version:8}};},
  completed(){const finished=result(9,'COMPLETED',95,'New completed explanation');shared.snapshot={request,recovery:finished.recovery,result:finished};},
  refresh:()=>window.TaxonomyAnalysisRecovery.refresh(),save:()=>C.saveDraft(),
  eligible(){window.TaxonomyRelationsExtension.render();return !fields.extendAnalysisRelationsBtn.disabled;}};
}

test('reload during a retried node assessment accepts newer server evidence and enables relations',async()=>{
 const before=persistedRecovery();await before.restore();
 assert.equal(before.S.currentRawScores.CP,80);before.retry();before.running();await before.save();
 assert.equal(before.analyses[0].continuationAction,'RETRY');assert.equal(before.analyses[0].continuationVersion,7);
 const after=persistedRecovery(before.shared);await after.restore();
 assert.equal(after.S.analysisRecovery.state,'RUNNING');assert.equal(after.S.currentRawScores.CP,80);
 after.completed();await after.refresh();await after.refresh();
 assert.equal(after.S.currentRawScores.CP,95,'A newer completed result is not a local edit');
 assert.equal(after.S.currentScores.CP,90);assert.equal(after.S.currentReasons.CP,'New completed explanation');
 assert.equal(after.S.analysisRecovery.version,9);assert.equal(after.eligible(),true);
 after.window.TaxonomyAnalysisRecovery.extendRelations();
 assert.equal(after.analyses[0].relationSourceVersion,9);
 assert.equal(after.analyses[0].relationSourceContinuationId,before.S.recoveryContext.id);
});

test('restored taxonomy extension retries its original requested work rather than its aggregate union',async()=>{
 const shared={},before=persistedRecovery(shared);
 const requested={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'},union={taxonomyRoots:['BP','CP'],mode:'TAXONOMIES_ONLY'};
 Object.assign(shared.snapshot.request,{analysisScope:union,taxonomyRequestedScope:requested,
  taxonomySourceContinuationId:'retained-bp-source',taxonomySourceVersion:7});
 shared.snapshot.result.analysisScope=union;
 await before.restore();await before.save();
 const restored=persistedRecovery(shared);await restored.restore();restored.retry();
 assert.equal(restored.analyses.length,1);
 const request=restored.analyses[0];
 assert.deepEqual(request.analysisScope,requested);
 assert.equal(request.taxonomySourceContinuationId,'retained-bp-source');assert.equal(request.taxonomySourceVersion,7);
 assert.equal(request.continuationId,shared.snapshot.recovery.id);assert.equal(request.continuationAction,'RETRY');
 assert.deepEqual(Array.from(restored.S.lastAnalysisScope.taxonomyRoots),['BP','CP']);
});

test('reload after lost extension admission observes the pending target instead of reopening its older draft source',async()=>{
 const shared={},before=persistedRecovery(shared);before.completed();await before.restore();await before.save();
 const copy=value=>JSON.parse(JSON.stringify(value));
 const source=copy(shared.snapshot),sourceId=source.recovery.id;
 before.window.TaxonomyAnalysisScope.read=()=>({taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'});
 before.window.TaxonomyAnalysisRecovery.startManagedAnalysis();const request=before.analyses[0];
 const targetId=request.continuationId;assert.notEqual(targetId,sourceId);
 const recovery={id:targetId,version:1,state:'RUNNING',openQuestions:[]};
 const union={taxonomyRoots:['BP','CP'],mode:'TAXONOMIES_ONLY'};
 const target={request:{...request,analysisScope:union,taxonomyRequestedScope:request.analysisScope},recovery,
  result:{...source.result,recovery,analysisScope:union}};
 shared.snapshots={[sourceId]:source,[targetId]:target};
 // No draft save after the target was sent: only the synchronous pending pointer survived.
 const restored=persistedRecovery(shared);await restored.restore();
 assert.equal(restored.S.recoveryContext.id,targetId);assert.equal(restored.S.analysisRecovery.state,'RUNNING');
 assert.equal(restored.S.currentRawScores.CP,95);
 restored.window.TaxonomyAnalysisRecovery.startManagedAnalysis();assert.equal(restored.analyses.length,0);
 target.recovery={...recovery,version:2,state:'COMPLETED'};
 target.result={...target.result,recovery:target.recovery,rawScores:{CP:95,BP:80},scores:{CP:90,BP:80},
  effectiveScores:{CP:90,BP:80},reasons:{CP:'New completed explanation',BP:'New BP explanation'}};
 await restored.refresh();
 assert.equal(restored.S.currentRawScores.BP,80);assert.equal(restored.S.recoveryContext.evidenceConflict,false);
 assert.equal(restored.S.recoveryContext.id,targetId);
});

for(const edit of ['raw score','effective score','reason','new assessment']) {
 test(`reload during retry preserves a saved ${edit} edit until it is explicitly reverted`,async()=>{
  const before=persistedRecovery();await before.restore();before.retry();before.running();
  const original=JSON.stringify([before.S.currentRawScores,before.S.currentScores,before.S.currentReasons]);
  if(edit==='raw score')before.S.currentRawScores.CP=99;
  else if(edit==='effective score')before.S.currentScores.CP=99;
  else if(edit==='reason')before.S.currentReasons.CP='User explanation';
  else before.S.currentRawScores['CP-new']=84;
  const edited=JSON.stringify([before.S.currentRawScores,before.S.currentScores,before.S.currentReasons]);await before.save();
  const after=persistedRecovery(before.shared);await after.restore();after.completed();await after.refresh();await after.refresh();
  assert.equal(JSON.stringify([after.S.currentRawScores,after.S.currentScores,after.S.currentReasons]),edited);
  assert.equal(after.eligible(),false);after.window.TaxonomyAnalysisRecovery.extendRelations();assert.equal(after.analyses.length,0);
  [after.S.currentRawScores,after.S.currentScores,after.S.currentReasons]=JSON.parse(original);
  after.S.currentEffectiveScores=after.S.currentScores;
  assert.equal(after.eligible(),false,'The old evidence does not belong to the completed server revision');
  await after.refresh();assert.equal(after.S.currentRawScores.CP,95);assert.equal(after.eligible(),true);
 });
}

for(const switchScope of ['workspace','generation']) {
 test(`a late completed read after a ${switchScope} switch cannot attach its evidence to a new analysis`,async()=>{
  const h=persistedRecovery();await h.restore();h.completed();let release;
  h.shared.readGate=new Promise(resolve=>{release=resolve;});const read=h.refresh();
  if(switchScope==='workspace')h.C.runtime.workspaceId='ws-b';else h.C.runtime.analysisGeneration++;
  h.window.TaxonomyAnalysisRecovery.startManagedAnalysis();const next=h.S.recoveryContext;
  release({ok:true,json:async()=>h.shared.snapshot});await read;
  assert.equal(h.S.recoveryContext,next);assert.equal(h.S.analysisRecovery.state,'RUNNING');assert.equal(h.S.currentRawScores.CP,80);
  assert.equal(h.eligible(),false);
 });
}

test('persisting accepted evidence does not duplicate a long provider explanation in the bounded draft',async()=>{
 const h=persistedRecovery();const explanation='Retained provider explanation. '.repeat(20000);
 h.shared.snapshot.result.reasons.CP=explanation;await h.restore();
 assert.equal(h.shared.draft.payload.reasons,undefined);
 assert.equal(h.shared.draft.payload.analysisReference.continuationId,h.shared.snapshot.recovery.id);
 assert.ok(JSON.stringify(h.shared.draft).length<5000,'Canonical evidence belongs in the durable result, not the working draft');
 const restored=persistedRecovery(h.shared);await restored.restore();
 assert.equal(restored.S.currentReasons.CP,explanation);assert.equal(restored.analyses.length,0);
});

for(const variant of ['matching same revision','edited same revision','newer revision']) {
 test(`legacy recovery drafts without an accepted baseline conservatively handle ${variant}`,async()=>{
  const before=persistedRecovery();await before.restore();await before.save();
  // Construct an actual legacy full draft; new autosaves intentionally store a reference.
  const payload=JSON.parse(JSON.stringify(before.C.currentPayload(true)));
  before.shared.draft.payload=payload;
  const {id,workspaceId,request,followups,noFollowups}=payload.recoveryContext;
  payload.recoveryContext={id,workspaceId,request,followups,noFollowups};
  if(variant==='edited same revision')payload.reasons.CP='Legacy user edit';
  if(variant==='newer revision')before.completed();
  else {
   before.shared.snapshot.recovery={...before.shared.snapshot.recovery,state:'COMPLETED',openQuestions:[]};
   before.shared.snapshot.result={...before.shared.snapshot.result,recovery:before.shared.snapshot.recovery,status:'SUCCESS'};
  }
  const after=persistedRecovery(before.shared);await after.restore();await after.refresh();
  assert.equal(after.S.currentRawScores.CP,80);
  assert.equal(after.S.currentReasons.CP,variant==='edited same revision'?'Legacy user edit':'Accepted paused explanation');
  assert.equal(after.eligible(),variant==='matching same revision');
 });
}


test('a persisted durable operation restores after source confirmation following the draft-only startup promise', async () => {
 const h=persistedRecovery({},false);
 await h.restore();
 assert.equal(h.S.recoveryContext,undefined);assert.equal(h.requests.length,0);
 h.sourceReady();await settle();
 assert.equal(h.S.analysisRecovery?.state,'PAUSED');
 assert.equal(h.S.currentScores.CP,75);
 assert.ok(h.requests.some(request=>request.url.startsWith('/api/analysis-continuations/')));
 assert.equal(h.analyses.length,0,'Source readiness only observes existing durable work');
});

test('retained node-only relation controls recompute eligibility when source readiness changes',()=>{
 const listeners=new Map(), fields={};
 for(const id of ['analysisRelationsExtension','extendAnalysisRelationsBtn','analysisRelationsExtensionHint','businessText'])fields[id]=node();
 fields.businessText.value='Retained text';
 let ready=false, starts=0;
 const S={lastAnalysisScope:{mode:'TAXONOMIES_ONLY'},recoveryContext:{workspaceId:'ws-a',request:{businessText:'Retained text',analysisScope:{mode:'TAXONOMIES_ONLY'}}},analysisRecovery:{state:'COMPLETED',version:3}};
 const window={__TaxonomyAnalysisSessionContext:{S,runtime:{workspaceId:'ws-a'},language:()=> 'en'},
  TaxonomyAnalysisSession:{state:()=>({ready})},TaxonomyAnalysisRecovery:{nodeEvidenceMatches:()=>true,isStatusKnown:()=>true,extendRelations:()=>starts++}};
 const document={getElementById:id=>fields[id]||null,addEventListener(name,action){if(!listeners.has(name))listeners.set(name,[]);listeners.get(name).push(action);}};
 vm.runInNewContext(readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-relations-extension.js',import.meta.url),'utf8'),{window,document,Promise});
 assert.equal(fields.extendAnalysisRelationsBtn.disabled,true);
 ready=true;
 for(const action of listeners.get('taxonomy:analysis-source-ready')||[])action({detail:{workspaceId:'ws-a'}});
 assert.equal(fields.extendAnalysisRelationsBtn.disabled,false);
 assert.equal(starts,0,'Readiness alone never starts relationship search');
 fields.extendAnalysisRelationsBtn.fire('click');assert.equal(starts,1);
});

test('revoking an explicitly refined revision releases its continuation without hydrating the late result',async()=>{
  const h=harness(), lifetime=new AbortController();
  const owner={signal:lifetime.signal,current:()=>!lifetime.signal.aborted,
    pins:{expectedCommit:'a'.repeat(40),expectedSemanticRevision:3,expectedCatalogueRevision:'preview-catalogue'}};
  const pending=h.recovery.startManagedAnalysis(owner);
  assert.equal(h.analyses.length,1);
  assert.equal(h.analyses[0].expectedCatalogueRevision,'preview-catalogue');
  lifetime.abort();
  h.S.currentScores={manuallyReviewed:37}; h.S.currentReasons={manuallyReviewed:'Reviewed'};
  h.deliver({status:'SUCCESS',recovery:{id:h.analyses[0].continuationId,state:'COMPLETED',version:3},
    scores:{late:80},reasons:{late:'obsolete'}}); await pending;
  assert.equal(h.S.recoveryContext,null);
  assert.equal(h.S.analysisRecovery,null);
  assert.deepEqual(h.S.currentScores,{manuallyReviewed:37});
  assert.deepEqual(h.S.currentReasons,{manuallyReviewed:'Reviewed'});
  assert.equal(h.analyses.length,1);
});

for (const state of ['COMPLETED','COMPLETED_WITH_GAPS']) {
 test(`candidate ${state} work cannot be reused or extended as a hierarchical assessment`, async () => {
  const h=harness(), controller=new AbortController();
  const owner={signal:controller.signal,current:()=>true,
   pins:{candidateReview:true,expectedCatalogueRevision:'catalogue'}};
  const pending=h.recovery.startManagedAnalysis(owner);
  assert.equal(h.analyses[0].candidateReview,true);
  h.complete(state,{rawScores:{},scores:{},reasons:{}}); await pending;
  assert.equal(h.recovery.startPlan(true,false,false).kind,'NEW');
  assert.equal(h.recovery.startPlan(true,false,true).kind,state==='COMPLETED'?'REUSE':'EXTEND');
  assert.equal(h.recovery.canReplaceGeneratedCandidate(),true);
  h.S.currentReasons['BP-1']='Manually reviewed explanation';
  h.fields.businessText.value='Edited requirement';
  assert.equal(h.recovery.canReplaceGeneratedCandidate(),false,'text edits cannot overwrite edited qualitative evidence');
  h.S.currentReasons={};
  h.S.currentNodeAssessments={'BP-1':{disposition:'required'}};
  assert.equal(h.recovery.canReplaceGeneratedCandidate(),false,'unscored manual node assessments stay protected');
 });
}

for (const field of ['currentReasons','currentNodeAssessments','currentRawScores','currentEffectiveScores']) {
 test(`a managed fresh candidate run preserves manual ${field} after an empty source report`, async () => {
  const h=harness(), controller=new AbortController();
  const owner={signal:controller.signal,current:()=>true,pins:{candidateReview:true,expectedCatalogueRevision:'catalogue'}};
  const pending=h.recovery.startManagedAnalysis(owner);
  h.complete('COMPLETED_WITH_GAPS',{rawScores:{},scores:{},reasons:{}}); await pending;
  h.S.currentRelationSearchReport={policy:'candidate-review-v1',sources:[]};
  h.S[field]={'BP-1':field==='currentReasons'?'Manual reason':field==='currentNodeAssessments'?[{disposition:'required'}]:45};
  h.fields.businessText.value='Changed requirement';
  assert.equal(h.recovery.startPlan(true,false,true).kind,'NEW');
  await h.recovery.startManagedAnalysis(owner);
  assert.equal(h.analyses.length,1,'the managed-start check also protects edits made after preview admission');
 });
}

test('a legacy hierarchical result offers a new candidate strategy rather than reusing its coverage', async () => {
 const h=harness();
 const pending=h.recovery.startManagedAnalysis();
 h.complete('COMPLETED'); await pending;
 assert.equal(h.recovery.startPlan(true,false,false).kind,'REUSE');
 assert.equal(h.recovery.startPlan(true,false,true).kind,'NEW');
 assert.equal(h.recovery.canReplaceGeneratedCandidate(),false);
});

for(const firstState of ['COMPLETED','RUNNING']){
 test(`a lost refinement START publishes the accepted journal result after ${firstState}`,async()=>{
  const h=harness(),controller=new AbortController(), published=[];
  const owner={signal:controller.signal,current:()=>!controller.signal.aborted,pins:{},
    reconcile:result=>published.push(result)};
  const pending=h.recovery.startManagedAnalysis(owner), request=h.analyses[0];
  const result={status:'SUCCESS',scores:{BP:80},effectiveScores:{BP:80},architectureView:{includedElements:[]},
    recovery:{id:request.continuationId,state:'COMPLETED',version:2,openQuestions:[]}};
  const saved=state=>({ok:true,json:async()=>({request,recovery:{...result.recovery,state},result})});
  h.readResponses.push(saved(firstState)); h.reject(new Error('response lost'));await pending;
  if(firstState==='RUNNING'){
   assert.equal(published.length,0);
   h.readResponses.push(saved('COMPLETED'));await h.recovery.refresh();
  }
  assert.equal(published.length,1);assert.equal(published[0].status,'SUCCESS');
  assert.equal(h.S.currentArchView,result.architectureView);assert.equal(h.analyses.length,1);
 });
}
for(const manual of [false,true])test(`revoking an extension preserves eligible source evidence, manual=${manual}`,async()=>{
 const h=harness();let selected={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
 h.window.TaxonomyAnalysisScope={read:()=>selected,restrictsGlobalAnalysis:()=>true};
 h.recovery.startManagedAnalysis();h.complete('COMPLETED');await settle();
 const source=h.S.recoveryContext, recovery=h.S.analysisRecovery;
 const controller=new AbortController(), owner={signal:controller.signal,current:()=>!controller.signal.aborted,pins:{}};
 selected={taxonomyRoots:['CP'],mode:'TAXONOMIES_ONLY'};const targetRun=h.recovery.startManagedAnalysis(owner);
 h.S.currentScores=h.S.currentEffectiveScores=h.S.currentRawScores={...h.S.currentRawScores,CP:66};
 h.S.currentReasons.CP='Interim score';
 h.scoreOptions.at(-1).rememberProgressEvidence();
 if(manual)h.S.currentReasons.BP='Manual edit added during run';
 controller.abort();
 if(manual) assert.equal(h.S.currentReasons.BP,'Manual edit added during run');
 else{
  assert.equal(h.S.recoveryContext,source);assert.equal(h.S.analysisRecovery,recovery);
  assert.equal(h.recovery.nodeEvidenceMatches(source),true);
  assert.equal(h.S.currentScores.CP,undefined);assert.equal(h.S.currentReasons.CP,undefined);
 }
 h.deliver({status:'SUCCESS',scores:{late:80}});await targetRun;
});

test('a rejected refinement with no saved execution ends checking without accepting live scores',async()=>{
 const h=harness(), controller=new AbortController();let rejected=0;
 const owner={signal:controller.signal,current:()=>true,pins:{},rejected:()=>rejected++};
 const pending=h.recovery.startManagedAnalysis(owner);
 h.readResponses.push({ok:false,status:404,json:async()=>({detail:'No such continuation'})});
 h.reject(Object.assign(new Error('Source revision changed'),{httpStatus:409}));await pending;
 assert.equal(rejected,1);
 assert.equal(h.recovery.isAdmissionRejected(),true);
 assert.equal(h.analyses.length,1);
});

for (const edited of [false, true]) {
 test(`a lost streaming extension START ${edited ? 'protects a later manual edit' : 'hydrates and publishes its final journal evidence'}`, async () => {
  const h = harness();
  let selected = {taxonomyRoots:['BP'], mode:'TAXONOMIES_ONLY'};
  h.window.TaxonomyAnalysisScope = {read:()=>selected, restrictsGlobalAnalysis:()=>true};
  const sourceRun = h.recovery.startManagedAnalysis();
  const source = h.complete('COMPLETED');
  await sourceRun;
  h.S.lastAnalyzedText = h.fields.businessText.value;

  const controller = new AbortController(), published = [];
  const owner = {signal:controller.signal, current:()=>!controller.signal.aborted, pins:{},
   reconcile:result=>published.push(result)};
  selected = {taxonomyRoots:['CP'], mode:'TAXONOMIES_ONLY'};
  const extension = h.recovery.startManagedAnalysis(owner);
  const request = h.analyses.at(-1);
  assert.equal(request.taxonomySourceContinuationId, source.recovery.id);
  h.S.currentScores = h.S.currentEffectiveScores = h.S.currentRawScores = {...source.rawScores, CP:66};
  h.S.currentReasons = {...source.reasons, CP:'Interim score'};
  h.scoreOptions.at(-1).rememberProgressEvidence();
  if (edited) h.S.currentReasons.CP = 'User assessment';

  const scores = {...source.rawScores, CP:90};
  const result = {status:'SUCCESS', rawScores:scores, scores, reasons:{...source.reasons, CP:'Final assessment'},
   recovery:{id:request.continuationId, state:'COMPLETED', version:3, openQuestions:[]}};
  h.readResponses.push({ok:true, json:async()=>({request, recovery:result.recovery, result})});
  h.reject(new Error('START response lost after live assessment'));
  await extension;

  assert.equal(h.S.recoveryContext.evidenceConflict, edited);
  assert.equal(h.S.currentScores.CP, edited ? 66 : 90);
  assert.equal(h.S.currentReasons.CP, edited ? 'User assessment' : 'Final assessment');
  assert.deepEqual(published, edited ? [] : [result]);
  assert.equal(h.analyses.length, 2, 'Reconciliation never repeats the extension START');
 });
}

for (const plan of ['NEW','EXTEND']) for (const delivery of ['successful response','recovered journal']) {
 test(`a ${delivery} for ${plan} keeps edited evidence until explicit journal adoption`,async()=>{
  const h=harness(), controller=new AbortController(), published=[];
  if (plan === 'EXTEND') {
   let selected = {mode:'TAXONOMIES_ONLY',taxonomyRoots:['BP']};
   h.window.TaxonomyAnalysisScope = {read:()=>selected,restrictsGlobalAnalysis:()=>true};
   const source = h.recovery.startManagedAnalysis(); h.complete('COMPLETED'); await source;
   h.S.lastAnalyzedText = h.fields.businessText.value;
   selected = {mode:'TAXONOMIES_ONLY',taxonomyRoots:['CP']};
  }
  let retained=0;
  const owner={signal:controller.signal,current:()=>true,pins:{},retainLocalEvidence:()=>retained++,
    reconcile:value=>published.push(value)};
  const pending=h.recovery.startManagedAnalysis(owner);
  const request=h.analyses.at(-1), options=h.scoreOptions.at(-1);
  assert.equal(Boolean(request.taxonomySourceContinuationId),plan === 'EXTEND');
  h.S.currentScores=h.S.currentEffectiveScores=h.S.currentRawScores={...h.S.currentScores,CP:66};
  h.S.currentReasons={CP:'Interim'};options.rememberProgressEvidence();
  h.S.currentReasons.CP='User assessment';
  assert.equal(options.canProjectProgress(),false);
  const result={status:'SUCCESS',scores:{CP:90},rawScores:{CP:90},reasons:{CP:'Final'},
    recovery:{id:request.continuationId,version:4,state:'COMPLETED',openQuestions:[]}};
  const saved={ok:true,json:async()=>({request,recovery:result.recovery,result})};
  if(delivery==='successful response'){options.onEvidenceConflict(result);h.deliver(result);}
  else{h.readResponses.push(saved);h.reject(new Error('response lost'));}
  await pending;
  assert.equal(h.S.recoveryContext.evidenceConflict,true);
  assert.equal(h.S.analysisRecovery.state,'COMPLETED');
  assert.equal(retained,1);
  assert.equal(h.S.currentScores.CP,66);assert.equal(h.S.currentReasons.CP,'User assessment');
  assert.deepEqual(published,[]);
  h.readResponses.push(saved);
  await h.act('analysisRecoveryLoadResult');
  assert.equal(h.S.recoveryContext.evidenceConflict,false);
  assert.equal(h.S.currentScores.CP,90);assert.equal(h.S.currentReasons.CP,'Final');
  assert.deepEqual(published,[result]);assert.equal(h.analyses.length,plan === 'EXTEND' ? 2 : 1);
 });
}

function returningBrowser() {
  const h = harness('de', true), id = webcrypto.randomUUID();
  const request = {businessText:'Hospital communications',provider:'CUSTOM_OPENAI',candidateReview:true};
  const recovery = {id,version:4,state:'RUNNING',completedCalls:3,openQuestions:[]};
  const running = {request,recovery,progressOperationId:'live-operation',clusterOperationId:'previous-attempt'};
  const done = {...recovery,version:8,state:'COMPLETED',completedCalls:6};
  const completed = {request,recovery:done,result:{status:'SUCCESS',recovery:done,
    scores:{CP:84},rawScores:{CP:84},reasons:{CP:'Retained justification'}}};
  const calls = [];
  let release;
  h.fields.businessText.value = '';
  h.window.TaxonomyAnalysisSessionApi.latestContinuation = (workspace,after) => {
    calls.push({workspace,after});
    return new Promise(resolve => { release = resolve; });
  };
  return {...h,id,running,completed,calls,resolve: value => release(value)};
}

test('fresh login follows the accepted operation and adopts final evidence without another provider request', async () => {
  const h = returningBrowser(), observed = [], projections = [];
  let observer, finished;
  h.window.TaxonomyAnalysisProgress = {observe(id,callbacks) {
    observed.push(id); observer = callbacks;
    return {stop(){},isCurrent:()=>true,finish:status=>{finished=status;}};
  }};
  h.window.TaxonomyScoring.projectProgress = (snapshot,accumulate,present,remember) => {
    assert.equal(accumulate,true); h.S.currentScores = snapshot.rawScores; present(snapshot); remember();
  };
  h.window.TaxonomyAnalysisPreview = {presentRecoveredProgress:(id,payload)=>projections.push([id,payload])};
  h.emit('taxonomy:analysis-source-ready'); h.emit('taxonomy:analysis-draft-restored');
  assert.equal(h.recovery.isRestoring(),true);
  assert.equal(h.recovery.startPlan(true).kind,'OBSERVE');
  assert.deepEqual(h.calls,[{workspace:'ws-a',after:undefined}]);
  h.resolve(h.running); await settle();
  assert.equal(h.recovery.isRestoring(),false);
  assert.equal(h.S.recoveryContext.previewMode,'graph');
  assert.equal(h.fields.businessText.value,h.running.request.businessText);
  assert.equal(h.S.analysisRecovery.id,h.id);
  assert.deepEqual(observed,['live-operation']);
  assert.match(h.ui.message,/3 Abfragen/);
  const progress = {rawScores:{CP:50},sequence:1};
  observer.scores(progress);
  assert.deepEqual(projections,[[h.id,progress]]);
  h.readResponses.push({ok:true,json:async()=>h.completed});
  observer.terminal(); await settle();
  assert.equal(finished,'SUCCESS');
  assert.equal(h.S.currentReasons.CP,'Retained justification');
  assert.equal(h.S.lastAnalysisStatus,'SUCCESS');
  assert.deepEqual(h.requests,[{url:'/api/analysis-continuations/'+h.id,method:'GET',workspace:'ws-a'}]);
  assert.equal(h.analyses.length,0);
  observer.scores({rawScores:{CP:1}});
  assert.equal(h.S.currentScores.CP,84);
});

for (const change of ['edit and revert','workspace','source','reset','draft revision','manual reason']) {
  test('late server discovery cannot replace ' + change, async () => {
    const h = returningBrowser();
    let source = true;
    h.window.TaxonomyApiClient = {captureWorkspaceSource:()=>()=>source};
    h.emit('taxonomy:analysis-source-ready');
    switch (change) {
      case 'edit and revert':
        h.fields.businessText.value='edit'; h.fields.businessText.fire('input');
        h.fields.businessText.value=''; h.fields.businessText.fire('input'); break;
      case 'workspace': h.runtime.workspaceId='ws-b'; break;
      case 'source': source=false; break;
      case 'reset': h.emit('taxonomy:analysis-draft-reset'); break;
      case 'draft revision': h.runtime.confirmedDraftRevision='newer'; break;
      case 'manual reason': h.S.currentReasons={CP:'manual'}; break;
    }
    h.resolve(h.completed); await settle();
    assert.equal(h.fields.businessText.value,'');
    assert.ok(!h.S.recoveryContext);
    assert.equal(h.saved.length,0); assert.equal(h.analyses.length,0);
  });
}

test('reset receipt outranks an old tab pointer even when session storage cannot be read',async()=>{
  const h=returningBrowser();
  h.runtime.confirmedDraftUpdatedAt='2026-12-16T08:30:00Z';
  h.storage.get=()=>{throw new Error('Storage disabled');};
  h.emit('taxonomy:analysis-draft-restored');
  assert.deepEqual(h.calls,[{workspace:'ws-a',after:h.runtime.confirmedDraftUpdatedAt}]);
  h.resolve(null);await settle();
  assert.equal(h.fields.businessText.value,'');assert.equal(h.analyses.length,0);
  assert.equal(h.recovery.isRestoring(),false);
});

test('distributed journal keeps polling after a fresh login without an original event stream',async()=>{
  const h=returningBrowser();
  h.emit('taxonomy:analysis-draft-restored');
  h.resolve(h.running);await settle();
  assert.equal(h.timers.size,1);
  h.readResponses.push({ok:true,json:async()=>h.completed});
  const [key,read]=h.timers.entries().next().value;
  h.timers.delete(key);read();await settle();
  assert.equal(h.S.analysisRecovery.state,'COMPLETED');
  assert.equal(h.timers.size,0);assert.equal(h.analyses.length,0);
});

test('a late cancellation cannot label a finished run as cancelled',async()=>{
  const h=returningBrowser();
  h.emit('taxonomy:analysis-source-ready');h.resolve(h.running);await settle();
  h.window.TaxonomyAnalysisSessionApi.request=async()=>({ok:true,json:async()=>h.completed});
  await h.recovery.cancel();
  assert.equal(h.S.analysisRecovery.state,'COMPLETED');
  assert.doesNotMatch(h.ui.message,/Abgebrochen/);
});

test('the first server progress receipt checkpoints the identity, not an unaccepted submission',async()=>{
  const h=harness();
  const pending=h.recovery.startManagedAnalysis();
  assert.equal(h.saved.length,0);
  h.emit('taxonomy:analysis-progress',{node:'CP'});h.emit('taxonomy:analysis-progress',{node:'BP'});
  assert.equal(h.saved.length,1);
  assert.equal(h.saved[0].recoveryContext.id,h.analyses[0].continuationId);
  assert.ok(h.saved[0].recoveryContext.pendingNodeEvidence);
  h.complete('COMPLETED');await pending;
});

for(const edit of [false,true]) test('a different saved draft requires a current explicit choice to show a newer analysis, edit='+edit,async()=>{
  const h=returningBrowser(), C=h.window.__TaxonomyAnalysisSessionContext;
  h.fields.businessText.value='Previous draft';
  h.runtime.confirmedDraftUpdatedAt='2026-12-16T08:30:00Z';
  let choose;
  C.showActionAlert=(_kind,_title,_body,actions)=>{choose=actions[0].handler;};
  C.invalidate=()=>{h.fields.businessText.value='';h.emit('taxonomy:analysis-invalidated');};
  h.emit('taxonomy:analysis-source-ready');h.resolve(h.completed);await settle();
  assert.equal(h.fields.businessText.value,'Previous draft');
  if(edit)h.fields.businessText.fire('input');
  await choose();
  assert.equal(h.fields.businessText.value,edit?'Previous draft':h.completed.request.businessText);
  assert.equal(h.S.analysisRecovery?.id,edit?undefined:h.id);
  assert.equal(h.analyses.length,0);
});

test('manual changes made after rediscovery cannot be overwritten by a terminal response',async()=>{
  const h=returningBrowser();
  h.emit('taxonomy:analysis-source-ready');h.resolve(h.running);await settle();
  h.S.currentReasons={CP:'Edited after login'};
  h.readResponses.push({ok:true,json:async()=>h.completed});
  await h.recovery.refresh();
  assert.equal(h.S.currentReasons.CP,'Edited after login');
  assert.equal(h.S.recoveryContext.evidenceConflict,true);
  assert.ok(h.options().some(o=>o.id==='analysisRecoveryLoadResult'));
});

// Exercise the reusable components without a DOM, session globals, transport or provider.
function recoveryComponents() {
  const window = {};
  for (const [filename, script] of recoveryScripts) {
    if (filename === 'core/taxonomy-analysis-recovery.js') continue;
    vm.runInNewContext(script, {window}, {filename});
  }
  return window;
}

test('planning is read-only and distinguishes reuse, relation extension and locally changed evidence', () => {
  const {TaxonomyRecoveryPlan} = recoveryComponents();
  const request = {businessText:'Records', provider:'LLM', includeArchitectureView:false,
    analysisScope:{mode:'TAXONOMIES_ONLY', taxonomyRoots:['A','B']}};
  const state = {recoveryContext:{id:'saved', request}, analysisRecovery:{state:'COMPLETED', version:2}};
  const before = structuredClone(state);
  const planner = TaxonomyRecoveryPlan.create({state, text:(_de, en) => en});
  const options = {businessText:request.businessText, ready:true, inScope:true, readRequest:() => request,
    nodeEvidenceMatches:() => true};
  assert.equal(planner.startPlan(options).kind, 'REUSE');
  const withRelations = {...request, includeArchitectureView:true, analysisScope:{mode:'FULL', taxonomyRoots:['B','A']}};
  assert.equal(planner.startPlan({...options, readRequest:() => withRelations}).kind, 'RELATIONS');
  assert.equal(planner.startPlan({...options, nodeEvidenceMatches:() => false}).kind, 'CONFLICT');
  assert.equal(planner.startPlan({...options, pending:true, readRequest:assert.fail}).kind, 'OBSERVE');
  assert.deepEqual(state, before);
});

test('journal evidence protects edited reasons and retains views only for the previous wording', () => {
  const {TaxonomyRecoveryEvidence, TaxonomyScoreState} = recoveryComponents();
  const context = {id:'saved', workspaceId:'a', request:{businessText:'Records', analysisScope:{mode:'TAXONOMIES_ONLY'}}};
  const oldView = {includedElements:['A']};
  const state = {lastAnalyzedText:'Older requirement', currentArchView:oldView};
  const evidence = TaxonomyRecoveryEvidence.create({state, runtime:{}, canHydrate:() => true,
    sameScope:() => true, acceptResult:TaxonomyScoreState.acceptResult});
  const result = {recovery:{id:context.id, version:1, state:'COMPLETED'}, rawScores:{A:87}, scores:{A:87}, reasons:{A:'Source'}};
  assert.equal(evidence.install(result, context, {}).replaceReport, true);
  assert.equal(state.currentArchView, null, 'the new requirement must not inherit the previous view');
  assert.ok(evidence.nodeEvidenceMatches(context));
  state.currentArchView = oldView;
  assert.equal(evidence.install(result, context, {}).replaceReport, false);
  assert.equal(state.currentArchView, oldView);
  state.currentReasons = {A:'Local edit'};
  const updated = {...result, recovery:{...result.recovery, version:2}, reasons:{A:'Server edit'}};
  assert.equal(evidence.install(updated, context, {}), false);
  assert.equal(state.currentReasons.A, 'Local edit');
  assert.equal(context.evidenceConflict, true);
  assert.equal(evidence.install(updated, context, {acceptSavedResult:true}).replaceReport, true);
  assert.equal(state.currentReasons.A, 'Server edit');
  assert.equal(state.currentArchView, null);
  assert.ok(evidence.nodeEvidenceMatches(context));
});

test('independent readers coalesce only their own reads and never save passive observations', async () => {
  const {TaxonomyRecoveryObserver} = recoveryComponents();
  let reads = 0, remembered = 0, saved = 0, accepted = 0;
  let finish;
  const response = new Promise(resolve => { finish = resolve; });
  const request = {businessText:'Records'};
  function reader() {
    const state = {recoveryContext:{id:'saved', request}, analysisRecovery:{version:1, state:'RUNNING'}};
    const observer = TaxonomyRecoveryObserver.create({
      state, inScope:c => c === state.recoveryContext, isBusy:() => false, statusKnown:() => true,
      read:() => { reads++; return response; }, accept:() => { accepted++; },
      draft:{isClean:() => true, observe:apply => apply(), remember:() => { remembered++; }, save:() => { saved++; }},
      progress:{owned:() => false}, feedback:{ui:{}, update(){}, open(){}}
    });
    return {state, observer};
  }
  const left = reader(), right = reader();
  const first = left.observer.refresh();
  assert.equal(left.observer.refresh(), first);
  const second = right.observer.refresh();
  assert.notEqual(first, second);
  await Promise.resolve();
  left.state.recoveryContext = null;
  finish({request, recovery:{id:'saved', version:2, state:'COMPLETED'}, result:{scores:{A:80}}});
  assert.deepEqual(await Promise.all([first, second]), [false, true]);
  assert.equal(left.state.analysisRecovery.version, 1);
  assert.equal(right.state.analysisRecovery.version, 2);
  assert.deepEqual({reads, remembered, saved, accepted}, {reads:2, remembered:1, saved:0, accepted:1});
  assert.equal(right.observer.isReading(), false);
});
