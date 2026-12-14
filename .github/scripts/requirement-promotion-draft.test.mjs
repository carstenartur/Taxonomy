import canonicalFixture from './canonical-api-fixture.cjs';
import test, {afterEach} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';
const source=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-analysis-session-projects.js',import.meta.url),'utf8');
const detailSource=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/portfolio/requirement-detail.js',import.meta.url),'utf8');
const portfolioSource=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/portfolio/taxonomy-portfolio.js',import.meta.url),'utf8');
const chromeSource=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/shared/application-chrome.js',import.meta.url),'utf8');
const reformulationSource=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/portfolio/requirement-reformulation.js',import.meta.url),'utf8');
const copilotSource=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/portfolio/requirement-copilot.js',import.meta.url),'utf8');
const lifecycleApiSource=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/api/architecture-lifecycle-api.js',import.meta.url),'utf8');
const lifecycleSource=await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/shared/architecture-lifecycle.js',import.meta.url),'utf8');
afterEach(()=>canonicalFixture.dispose());

function detailStartup({holdOffers=false,forbidden=false,copilot=false,probe=false,lifecycleFetch=null,route='/projects/7/requirements/11',locale='en',reformulationOnly=false,intersectionObserver=false,search='?lang='+locale+'&proposal=offer'}={}) {
  const nodes=new Map(),listeners=new Map(),windowListeners=new Map(),requests=[],auth=[],all=[];
  const observers=[];
  let finishLifecycle,finishOffers,activeElement;
  const lifecycle=new Promise(resolve=>{finishLifecycle=resolve;});
  const offersGate=new Promise(resolve=>{finishOffers=resolve;});
  function node(id='',tag='div') {
    const values=new Set(),events=new Map();
    const value={id,tagName:tag.toUpperCase(),children:[],dataset:{},style:{},value:'',textContent:'',classList:{
      add(...names){names.forEach(name=>values.add(name));},remove(...names){names.forEach(name=>values.delete(name));},
      contains:name=>values.has(name),toggle(name,force){if(force)values.add(name);else values.delete(name);},[Symbol.iterator]:()=>values.values()},
      append(...children){this.children.push(...children);},prepend(...children){this.children.unshift(...children);},appendChild(child){this.append(child);return child;},
      contains(candidate){return candidate != null && (candidate === this
        || this.children.some(child=>child === candidate || child.contains?.(candidate)));},
      replaceChildren(...children){this.children=children;},focus(){activeElement=this;},remove(){this.removed=true;},
      reportValidity(){return this.disabled || (!this.validationMessage && (!this.required || !!this.value));},
      setCustomValidity(message){this.validationMessage=message;},
      addEventListener(type,listener){if(!events.has(type))events.set(type,[]);events.get(type).push(listener);},
      fire(type,target=this){return Promise.all((events.get(type)||[]).map(listener=>listener({preventDefault(){},target})));},
      closest(){return this;},
      showModal(){this.open=true;},close(){this.open=false;this.closed=(this.closed||0)+1;return this.fire('close');},
      setAttribute(name,text){this[name]=text;},removeAttribute(name){delete this[name];},
      querySelectorAll(selector){
        const descendants=this.children.flatMap(child=>[child,...(child.querySelectorAll?.('*')||[])]);
        if(selector==='*')return descendants;
        const data=selector.match(/^\[data-([a-z-]+)(?:="([^"]*)")?\]$/);
        const key=data?.[1]?.replace(/-([a-z])/g,(_,letter)=>letter.toUpperCase());
        return key?descendants.filter(child=>child.dataset?.[key]!==undefined && (data[2]===undefined || child.dataset[key]===data[2])):descendants.filter(child=>child.tagName===selector.toUpperCase());
      },querySelector(selector){return this.querySelectorAll(selector)[0]||null;}};
    if(id)nodes.set(id,value);all.push(value);
    return value;
  }
  const get=id=>{
    if(id.startsWith('application') || id==='architectureWorkspace' || id==='projectFilter' || id==='importMain' || id==='matrixMain' || id==='reportsMain')return null;
    return nodes.get(id)||node(id);
  };
  const document={readyState:'loading',documentElement:{lang:locale},head:{appendChild(){}},
    get activeElement(){return activeElement || this.body;},
    getElementById:id=>id==='reformulationProgress'
      ? get('reformulationList').querySelectorAll('*').find(n=>n.id===id) || null : get(id),
    body:node('body','body'),querySelector:selector=>selector.startsWith('meta')?null:node(),querySelectorAll:selector=>selector==='#textPane h2'?[node(),node()]:[],createElement:tag=>node('',tag),
    createTextNode:text=>({textContent:text}),
    addEventListener(type,listener){if(!listeners.has(type))listeners.set(type,[]);listeners.get(type).push(listener);},
    dispatchEvent(event){if(event.type==='taxonomy-api-auth-failure')auth.push(event);for(const listener of listeners.get(event.type)||[])listener(event);}};
  const window={location:{pathname:route,search,href:'https://example.test'+route+search,origin:'https://example.test'},
    addEventListener(type,listener){if(!windowListeners.has(type))windowListeners.set(type,[]);windowListeners.get(type).push(listener);},
    TaxonomyI18n:{t:key=>key,ready:async()=>{},resolveUrl:path=>path,getBasePath:()=>'',getLocale:()=>locale,formatEnum:String},
    TaxonomyUtils:{escapeHtml:String},TaxonomyRequirementCopilot:{},TaxonomyArchitectureLifecycle:{ready:()=>lifecycle}};
  if(intersectionObserver)window.IntersectionObserver=class {
    constructor(callback,options){this.callback=callback;this.options=options;this.targets=[];this.disconnected=false;observers.push(this);}
    observe(target){this.targets.push(target);}
    disconnect(){this.disconnected=true;}
    deliver(isIntersecting){this.callback(this.targets.map(target=>({target,isIntersecting})));}
  };
  const requirement={id:11,projectId:7,requirementKey:'REQ',title:'Requirement',currentVersionId:44,currentVersion:{id:44,versionNumber:1,text:'Original'},status:'APPROVED',reviewStatus:'CONFIRMED'};
  const offer={id:'offer',baseline:{originalText:'Original',sourceVersionId:44},currentRevision:{number:1,text:'Retained draft',questions:[],statements:[],validation:{findings:[]}}};
  const context=canonicalFixture.install({window,document,location:window.location,fetch:async(input,init)=>{
    const pathname=new URL(String(input),window.location.href).pathname;
    requests.push({pathname,init});
    if(lifecycleFetch) {
      const result=await lifecycleFetch(new URL(String(input),window.location.href),init);
      if(result)return result;
    }
    if(forbidden && pathname==='/api/projects/7')return Response.json({detail:'Access revoked'},{status:403});
    if(pathname.endsWith('/reformulations') && holdOffers)await offersGate;
    const value=pathname==='/api/ai-automation'?{enabled:false}
      :pathname.endsWith('/copilot/latest')?null
      :pathname==='/api/account/me'?{architectureMutationAllowed:false}
      :pathname==='/api/projects/7'?{id:7,projectKey:'P',title:'Project'}
      :pathname.endsWith('/requirements/11')?requirement
      :pathname.endsWith('/portfolio')?{solutions:[]}
      :pathname.endsWith('/reformulations/offer/status')?{proposal:{id:'offer',sourceVersionId:44,currentRevision:1},runs:[]}
      :pathname.endsWith('/reformulations/offer')?offer
      :pathname.endsWith('/reformulations')?[{id:'offer',currentRevision:1}]:[];
    return Response.json(value);
  }},['api/portfolio-api.js','api/copilot-api.js','portfolio/saved-evidence-perspectives.js',
    'portfolio/candidate-review-evidence.js']);
  const detail=probe?detailSource.replace(/\}\)\(\);\s*$/,'window.publicationProbe={state,createVersion,captureVersionDraftBase,setObservers:function(reload,saved){loadAll=reload;const renderSaved=showSavedRequirement;showSavedRequirement=function(value,message){saved(value,message);renderSaved(value,message);};}};})();'):detailSource;
  const components=reformulationOnly?[[reformulationSource,'requirement-reformulation.js']]
    :[[chromeSource,'application-chrome.js'],[detail,'requirement-detail.js'],[reformulationSource,'requirement-reformulation.js']];
  if(reformulationOnly)window.TaxonomyRequirementDetail={whenReady:async()=>{}};
  for(const [source,name] of components)vm.runInContext(source,context,{filename:name});
  if(copilot)vm.runInContext(copilotSource,context,{filename:'requirement-copilot.js'});
  return {window,context,document,requests,auth,get,all,observers,
    start:()=>Promise.all((listeners.get('DOMContentLoaded')||[]).map(listener=>listener({}))),
    releaseLifecycle(){window.TaxonomyAppChrome.updateContext({architecture:{repositoryId:'repository-a',branch:'draft',modelStand:'initial'}});finishLifecycle(null);},
    releaseOffers:()=>finishOffers(),pagehide(){for(const listener of windowListeners.get('pagehide')||[])listener({});}};
}
const settleStartup=async()=>{for(let i=0;i<6;i++)await new Promise(resolve=>setImmediate(resolve));};

for(const locale of ['de','en'])test(`${locale}: lazy reformulation waits below the fold and starts only once near its real section`,async()=>{
  const h=detailStartup({locale,intersectionObserver:true,search:'?lang='+locale,holdOffers:true});
  const pending=h.start();h.releaseLifecycle();await pending;await settleStartup();
  assert.equal(h.requests.some(value=>value.pathname.includes('/reformulations')),false,'The below-fold editor must not start the full frozen proposal read');
  assert.equal(h.observers.length,1);
  const observer=h.observers[0];assert.equal(observer.targets[0],h.get('reformulationOffers'));
  assert.equal(observer.options.rootMargin,'300px 0px');
  const load=h.get('reformulationStart').querySelector('button');assert.ok(load);assert.equal(load.disabled,false);
  assert.match(load.textContent,locale==='de'?/Angebote laden/:/Load offers/);
  observer.deliver(false);await settleStartup();assert.equal(h.requests.some(value=>value.pathname.includes('/reformulations')),false);
  observer.deliver(true);observer.deliver(true);const click=load.fire('click');await settleStartup();
  assert.equal(observer.disconnected,true);
  assert.equal(h.requests.filter(value=>value.pathname.endsWith('/reformulations')).length,1);
  assert.equal(h.requests.filter(value=>value.pathname.endsWith('/reformulations/offer')).length,0);
  h.releaseOffers();await click;await settleStartup();
  assert.equal(h.requests.filter(value=>value.pathname.endsWith('/reformulations/offer')).length,1);
  assert.equal(h.get('reformulationList').querySelector('[data-reformulation-editor]').value,'Retained draft');
});

test('lazy reformulation preserves immediate explicit proposal deep links and the no-observer fallback',async()=>{
  for(const options of [{intersectionObserver:true},{search:'?lang=en'}]){
    const h=detailStartup({...options,reformulationOnly:true});await settleStartup();
    assert.equal(h.requests.filter(value=>value.pathname.endsWith('/reformulations/offer')).length,1);
    assert.equal(h.observers.length,0);
  }
});

test('lazy reformulation observes the populated layout rather than a visible empty template before readiness',async()=>{
  const h=detailStartup({intersectionObserver:true,search:'?lang=en'});
  const pending=h.start();await settleStartup();
  // Before detail readiness, empty text/snapshot placeholders put the section near the viewport.
  h.observers.forEach(observer=>observer.deliver(true));await settleStartup();
  assert.equal(h.requests.length,0,'The initial route hydration is still pending');
  h.releaseLifecycle();await pending;await settleStartup();
  // The real long requirement is now populated and moves the section well below the viewport.
  h.observers.at(-1).deliver(false);await settleStartup();
  assert.equal(h.requests.some(value=>value.pathname.includes('/reformulations')),false,
    'Transient visibility of the empty template must not reserve a later full proposal read');
  h.observers.at(-1).deliver(true);await settleStartup();
  assert.equal(h.requests.filter(value=>value.pathname.endsWith('/reformulations/offer')).length,1);
});

test('lazy reformulation can be opened explicitly without scrolling or creating an offer',async()=>{
  const h=detailStartup({intersectionObserver:true,search:'?lang=en',reformulationOnly:true});await settleStartup();
  assert.equal(h.requests.length,0);
  await h.get('reformulationStart').querySelector('button').fire('click');await settleStartup();
  assert.equal(h.requests.filter(value=>value.pathname.endsWith('/reformulations/offer')).length,1);
  assert.equal(h.requests.some(value=>value.init.method==='POST'),false);
});

test('lazy reformulation shows a failed initialization and permits an explicit read-only retry',async()=>{
  let reads=0;
  const h=detailStartup({intersectionObserver:true,search:'?lang=en',reformulationOnly:true,lifecycleFetch:async url=>{
    if(url.pathname.endsWith('/reformulations'))return ++reads===1?Response.json({detail:'Offer read unavailable'},{status:503}):Response.json([]);
  }});await settleStartup();
  assert.equal(reads,0);h.observers[0].deliver(true);await settleStartup();
  assert.match(h.get('reformulationStatus').textContent,/Offer read unavailable/);
  const retry=h.get('reformulationStart').querySelector('button');assert.ok(retry);assert.equal(retry.disabled,false);
  await retry.fire('click');await settleStartup();
  assert.equal(reads,2);assert.equal(h.get('reformulationStatus').textContent,'');
  assert.equal(h.get('reformulationOffers')['aria-busy'],'false');
});

test('lazy reformulation retry preserves edits entered before an initial status failure',async()=>{
  let finishStatus;
  const h=detailStartup({intersectionObserver:true,search:'?lang=en',reformulationOnly:true,lifecycleFetch:async url=>{
    if(url.pathname.endsWith('/reformulations/offer/status'))return new Promise(resolve=>{finishStatus=resolve;});
  }});
  await settleStartup();
  h.observers[0].deliver(true);await settleStartup();
  const editor=h.get('reformulationList').querySelector('[data-reformulation-editor]');
  editor.value='Authored while the first status read is pending';await editor.fire('input');
  finishStatus(Response.json({detail:'Status unavailable'},{status:503}));await settleStartup();
  assert.match(h.get('reformulationStatus').textContent,/Status unavailable/);
  await h.get('reformulationStart').querySelector('button').fire('click');await settleStartup();
  assert.equal(h.requests.filter(value=>value.pathname.endsWith('/reformulations/offer')).length,1);
  assert.equal(h.get('reformulationList').querySelector('[data-reformulation-editor]'),editor);
  assert.equal(editor.value,'Authored while the first status read is pending');
  assert.match(h.get('reformulationStatus').textContent,/Unsaved edit has been preserved/);
});

test('lazy reformulation ignores visibility after detail readiness was invalidated',async()=>{
  const h=detailStartup({intersectionObserver:true,search:'?lang=en'});
  const pending=h.start();h.releaseLifecycle();await pending;await settleStartup();h.pagehide();
  h.observers[0].deliver(true);await settleStartup();
  assert.equal(h.requests.some(value=>value.pathname.includes('/reformulations')),false);
  assert.doesNotMatch(h.get('reformulationStatus').textContent,/failed|superseded/i);
});

test('lazy reformulation snapshot clarification starts the deferred editor before its explicit creation',async()=>{
  const makeOffer=id=>({id,baseline:{originalText:'Original',sourceVersionId:44,snapshotId:id==='offer'?'old-snapshot':'selected-snapshot',frozenContext:{questionSource:'ANALYSIS_SNAPSHOT'}},currentRevision:{number:1,text:'Retained draft',questions:[],statements:[],validation:{findings:[]}}});
  const h=detailStartup({intersectionObserver:true,search:'?lang=en',reformulationOnly:true,lifecycleFetch:async(url,init)=>{
    if(url.pathname.endsWith('/requirements/11'))return Response.json({id:11,projectId:7,currentVersionId:44});
    if(url.pathname.endsWith('/reformulations') && init.method==='POST')return Response.json(makeOffer('offer-new'));
    if(url.pathname.endsWith('/reformulations/offer'))return Response.json(makeOffer('offer'));
    if(url.pathname.endsWith('/status')){const id=url.pathname.split('/').at(-2),p=makeOffer(id);return Response.json({proposal:{id,sourceVersionId:44,snapshotId:p.baseline.snapshotId,currentRevision:1},runs:[]});}
  }});
  h.context.history={replaceState(){}};await settleStartup();assert.equal(h.requests.length,0);
  const clarify=h.get('explicitClarify');clarify.dataset={clarifySnapshot:'selected-snapshot',sourceVersion:'44'};clarify.isConnected=true;
  h.document.dispatchEvent({type:'click',target:clarify});await settleStartup();
  const full=h.requests.findIndex(value=>value.pathname.endsWith('/reformulations/offer'));
  const create=h.requests.findIndex(value=>value.pathname.endsWith('/reformulations') && value.init.method==='POST');
  assert.ok(full>=0 && create>full);
  assert.deepEqual(JSON.parse(h.requests[create].init.body),{snapshotId:'selected-snapshot',sourceVersionId:44,includeAnalysisQuestions:true});
  assert.equal(h.get('reformulationList').querySelector('[data-panel="questions"]').dataset.active,'true');
  assert.equal(h.get('reformulationStatus').textContent,'Questions');
  assert.equal(h.observers[0].disconnected,true);
});

test('architecture deep link opens the saved design questionnaire only on explicit action for the pinned snapshot', async () => {
  const snapshot = {id:'selected', requirementVersionId:44, requirementVersionNumber:1, status:'PARTIAL'};
  const proposal = {id:'design-form', baseline:{sourceVersionId:44, snapshotId:'selected', originalText:'Original',
    frozenContext:{questionSource:'ARCHITECTURE_REVIEW'}}, currentRevision:{number:1, text:'Original', questions:[], statements:[], validation:{findings:[]}}};
  const h = detailStartup({reformulationOnly:true, search:'?snapshot=selected&clarify=architecture', lifecycleFetch:async(url, init) => {
    if(url.pathname.endsWith('/snapshots')) return Response.json([snapshot]);
    if(url.pathname.endsWith('/reformulations')) return Response.json(init.method === 'POST' ? proposal : []);
    if(url.pathname.endsWith('/design-form/status')) return Response.json({proposal:{id:'design-form',sourceVersionId:44,snapshotId:'selected',currentRevision:1}, runs:[]});
  }});
  h.window.TaxonomyRequirementDetail.architectureQuestionsFor = id => id === 'selected';
  h.context.history = {replaceState(){}};
  await settleStartup();
  const action = h.get('reformulationStart').querySelectorAll('button').find(control => control.id === 'architectureClarification');
  assert.ok(action);
  assert.equal(h.requests.some(request => request.init.method === 'POST'), false);
  action.isConnected = true;
  h.document.dispatchEvent({type:'click',target:action});
  await settleStartup();
  const writes = h.requests.filter(request => request.init.method === 'POST');
  assert.equal(writes.length, 1);
  assert.deepEqual(JSON.parse(writes[0].init.body), {snapshotId:'selected',sourceVersionId:44,includeArchitectureQuestions:true});
  assert.equal(h.get('reformulationList').querySelector('[data-panel="questions"]').dataset.active,'true');
});

function detailTabViewport(h, left, right) {
  const tabs = h.get('detailTabs');
  const tab = h.get('solutions-tab');
  const scrolls = [];
  const initialScroll = 200;
  Object.assign(tabs, {
    clientLeft: 0, clientWidth: 364, scrollWidth: 1000, scrollLeft: initialScroll, scrollTop: 1,
    getBoundingClientRect: () => ({left: 13, right: 377}),
    scrollBy({left, top = 0}) {
      scrolls.push({left, top});
      this.scrollLeft += left;
      this.scrollTop += top;
    }
  });
  Object.assign(tab, {
    getAttribute: name => ({role: 'tab', 'aria-selected': 'true'})[name],
    closest: selector => selector === '[role="tablist"]' ? tabs : null,
    getBoundingClientRect: () => {
      const shift = initialScroll - tabs.scrollLeft;
      return {left: left + shift, right: right + shift};
    }
  });
  h.window.getComputedStyle = node => {
    assert.equal(node, tabs);
    return {paddingLeft: '8px', paddingRight: '8px'};
  };
  return {tabs, tab, scrolls};
}

for (const [position, start, end, offset] of [
  ['off-screen right', 428, 588, 219],
  ['off-screen left', -135, 15, -156],
  ['at the fractional right boundary', 186.765625, 377.078125, 9],
  ['at the fractional left boundary', 12.921875, 203.234375, -9],
  ['already fully in view', 40, 240, 0]
]) {
  test(`showing an owned selected requirement tab ${position} preserves the horizontal gutter`, async () => {
    const h = detailStartup();
    const {tabs, tab, scrolls} = detailTabViewport(h, start, end);
    const started = h.start(); h.releaseLifecycle(); await started; await settleStartup();
    const requests = h.requests.length;
    await tabs.fire('shown.bs.tab', tab);
    assert.deepEqual(scrolls, offset ? [{left: offset, top: 0}] : []);
    const bounds = tab.getBoundingClientRect();
    assert.ok(bounds.left >= 21 && bounds.right <= 369, 'The tab fits within the measured viewing gutter');
    assert.equal(tabs.scrollTop, 1);
    assert.equal(h.requests.length, requests);
  });
}

test('the requirement tab strip ignores stale, nested and unrelated shown events', async () => {
  const h = detailStartup();
  const {tabs, tab, scrolls} = detailTabViewport(h, 428, 588);
  const started = h.start(); h.releaseLifecycle(); await started;
  await tabs.fire('shown.bs.modal', tab);
  await tabs.fire('shown.bs.tab', {...tab, getAttribute: name => ({role: 'tab', 'aria-selected': 'false'})[name]});
  await tabs.fire('shown.bs.tab', {...tab, getAttribute: name => ({role: 'button', 'aria-selected': 'true'})[name]});
  await tabs.fire('shown.bs.tab', {...tab, closest: () => h.get('nestedTablist')});
  assert.deepEqual(scrolls, []);
});

test('the reformulation editor separates saved draft wording from collapsed taxonomy evidence',async()=>{
  const h=detailStartup({lifecycleFetch:async url=>{
    if(!url.pathname.endsWith('/reformulations/offer'))return;
    return Response.json({id:'offer',baseline:{originalText:'Original',sourceVersionId:44},currentRevision:{number:2,
      text:'Compact reviewed wording',questions:[],statements:[],validation:{findings:[]},sections:[{
        id:'BP',title:'Process taxonomy',summary:'Detailed <b>roll-up</b> for review',statementIds:[],questionIds:[],children:[]}]}});
  }});
  const started=h.start();h.releaseLifecycle();await started;await settleStartup();
  const view=h.get('reformulationList');
  assert.equal(view.querySelector('[data-reformulation-editor]').value,'Compact reviewed wording');
  const evidence=view.querySelector('[data-reformulation-section-evidence]');
  assert.ok(evidence);
  assert.equal(evidence.tagName,'DETAILS');
  assert.equal(Boolean(evidence.open),false);
  assert.equal(evidence.querySelector('summary').textContent,'Taxonomy evidence and unreviewed summaries');
  assert.equal(evidence.querySelector('h4').textContent,'Process taxonomy');
  assert.equal(evidence.querySelector('pre').textContent,'Detailed <b>roll-up</b> for review');
});

test('a version draft opened during the first detail read retains its text and binds the first authoritative base',async()=>{
  let releaseRequirement, prepared;
  const contentHash='a'.repeat(64);
  const h=detailStartup({probe:true,lifecycleFetch:async url=>{
    if(url.pathname==='/api/projects/7/requirements/11')return new Promise(resolve=>{releaseRequirement=resolve;});
  }});
  const started=h.start();h.releaseLifecycle();await settleStartup();
  assert.equal(typeof releaseRequirement,'function');
  h.get('newVersionModal').classList.add('show');
  h.get('versionText').value='An authored clarification entered while the current version loads';
  h.get('changeReason').value='Clarify the retained evidence';
  await h.get('newVersionForm').fire('input');
  releaseRequirement(Response.json({id:11,requirementKey:'REQ',title:'Requirement',currentVersionId:44,
    currentVersion:{id:44,versionNumber:1,text:'Original',contentHash},status:'APPROVED',reviewStatus:'CONFIRMED'}));
  await started;await settleStartup();
  h.window.TaxonomyRequirementIntake={attach(){},prepareVersion:async(...args)=>{prepared=args;return null;}};
  await h.window.publicationProbe.createVersion({preventDefault(){}});
  assert.equal(h.get('versionText').value,'An authored clarification entered while the current version loads');
  assert.equal(h.get('changeReason').value,'Clarify the retained evidence');
  assert.ok(prepared,'The loaded detail must allow an explicit new-version review');
  assert.deepEqual(prepared.slice(2),[7,11,44,contentHash],
    'Review must use the first loaded version rather than leaving the early draft without a base');
  assert.equal(h.requests.some(request=>request.init.method==='POST'),false,'No choice or mutation is inferred from loading');
});

for(const transition of ['own-publication','changed-draft','history','branch','pagehide','authentication','foreign-publication',
  'CHECKPOINT_PENDING','RECONCILIATION_REQUIRED','failed-confirmation']) {
  test(`actual version save applies only its own current publication across ${transition}`,async()=>{
    const base={repositoryId:'repository-a',workspaceScopeKey:'workspace-a',branch:'draft',revision:1,
      commit:'1'.repeat(40),actor:'owner',writeMode:'PRIVATE_WORKSPACE'};
    let current={...base},projection='READY',scope={...base},release,admitted,deny=false,confirmationUnavailable=false;
    let writeCount=0,preparations=0;
    const incomplete=['CHECKPOINT_PENDING','RECONCILIATION_REQUIRED'].includes(transition);
    const admission=new Promise(resolve=>{admitted=resolve;});
    const value=()=>({context:{...current},source:'WORKSPACE_REVISION',projectionState:projection,mayEdit:projection==='READY',
      projects:[{id:7,projectKey:'P',title:'Project'}],requirements:[{projectId:7,requirementId:11,requirementKey:'REQ',title:'Requirement',
        version:current.revision,versionId:current.revision===1?44:45,realization:{state:'OPEN'}}],dependencies:[]});
    const h=detailStartup({probe:true,lifecycleFetch:async(url,init)=>{
      if(deny&&url.pathname==='/api/account/me')return Response.json({error:'Authentication required'},{status:403});
      if(url.pathname==='/api/architecture/lifecycle')return confirmationUnavailable
        ?Response.json({detail:'Publication confirmation unavailable'},{status:503}):Response.json(value());
      if(url.pathname==='/api/architecture/editor/requirements') {
        writeCount++;
        const receipt=()=>{
          current={...base,revision:2,commit:'2'.repeat(40)};
          projection=incomplete&&writeCount===1?transition:'READY';
          return Response.json({projectId:7,requirementId:11,requirement:{id:11,currentVersion:{id:45,contentHash:'b'.repeat(64)}},
            publication:{state:incomplete&&writeCount===1?transition:'CHECKPOINTED',context:{...base,revision:2,commit:'2'.repeat(40)}}});
        };
        if(writeCount>1)return receipt();
        admitted({url,init});
        return new Promise(resolve=>{release=()=>{
          if(transition==='history'||transition==='foreign-publication') {
            resolve(Response.json({projectId:7,requirementId:11,requirement:{id:11,currentVersion:{id:45,contentHash:'b'.repeat(64)}},
              publication:{state:'CHECKPOINTED',context:{...base,revision:2,commit:'2'.repeat(40)}}}));
          } else resolve(receipt());
        };});
      }
    }});
    const started=h.start();h.releaseLifecycle();await started;await settleStartup();
    const get=h.document.getElementById;
    h.document.getElementById=id=>id==='architectureEditor'?null:get(id);
    h.window.TaxonomyArchitectureWorkflow={getScope:()=>({...scope}),setScope:value=>{scope={...value};},scopeUrl:url=>url};
    h.window.history={replaceState(_state,_title,url){
      const next=new URL(url,h.window.location.href);
      Object.assign(h.window.location,{href:next.href,pathname:next.pathname,search:next.search});
    }};
    vm.runInContext(lifecycleApiSource,h.context);vm.runInContext(lifecycleSource,h.context);
    await h.window.TaxonomyArchitectureLifecycle.ready();
    assert.ok(h.window.TaxonomyArchitectureLifecycle.state(),h.all.find(node=>node.dataset.lifecycleStatus!==undefined)?.textContent);
    const command={choice:'CHANGE',projectId:7,requirementId:11,expectedVersionId:44,
      expectedContentHash:'a'.repeat(64),requirement:{text:'Retained draft',changeReason:'Reviewed'}};
    h.window.TaxonomyRequirementIntake={attach(){},prepareVersion:async()=>{preparations++;return command;}};
    const probe=h.window.publicationProbe;probe.captureVersionDraftBase({id:44,contentHash:'a'.repeat(64)});
    h.get('versionText').value='Retained draft';h.get('changeReason').value='Reviewed';
    let hidden=0,receipts=0;const reloads=[];
    h.window.TaxonomyUtils.hideModal=()=>{hidden++;};
    probe.setObservers(async preserve=>{reloads.push(preserve);},()=>{receipts++;});
    const pending=probe.createVersion({preventDefault(){}});
    await settleStartup();
    assert.equal(writeCount,1,h.get('newVersionError').textContent||'Detail submission must reach its admitted write');
    const request=await admission,attempt=probe.state.versionAttempt;
    h.get('newVersionError').textContent='The current view owns this message';
    if(transition==='history') {
      projection='HISTORICAL';h.window.location.search='?revision=1';
      await h.window.TaxonomyArchitectureLifecycle.refresh(current,1);
    } else if(transition==='branch') {
      scope={...base,branch:'other'};h.window.TaxonomyArchitectureLifecycle.beginSelection(scope,null);
    } else if(transition==='pagehide')h.pagehide();
    else if(transition==='changed-draft') {
      h.get('versionText').value='Newer unsaved draft';probe.state.versionFormDirty=true;
    } else if(transition==='failed-confirmation')confirmationUnavailable=true;
    else if(transition==='authentication') {
      deny=true;await assert.rejects(h.window.TaxonomyApiClient.getJson('/api/account/me'),error=>error.status===403);
    } else if(transition==='foreign-publication') {
      current={...base,revision:9,commit:'9'.repeat(40)};
      await h.window.TaxonomyArchitectureLifecycle.refresh(current,null);
    }
    release();await pending;
    assert.equal(JSON.parse(request.init.body).context.revision,1);
    assert.equal(request.init.headers.get('If-Match'),'"workspace-revision-1"');
    assert.equal(writeCount,1,'One admitted attempt performs one write');
    if(transition==='own-publication'||transition==='changed-draft') {
      assert.equal(hidden,transition==='changed-draft'?0:1);
      assert.deepEqual(reloads,[transition==='changed-draft']);assert.equal(receipts,1);
      assert.equal(probe.state.versionAttempt,null);
      assert.equal(probe.state.versionDraftBase.requirementVersionId,45);
      if(transition==='changed-draft')assert.equal(probe.state.versionFormDirty,true);
    } else {
      assert.equal(hidden,0);assert.deepEqual(reloads,[]);assert.equal(receipts,0);
      assert.equal(probe.state.versionAttempt,attempt,'A departed receipt must not discard its original attempt');
      assert.equal(probe.state.versionDraftBase.requirementVersionId,44);
      if(incomplete) {
        assert.equal(h.window.TaxonomyArchitectureLifecycle.state().mayEdit,false);
        assert.equal(h.window.TaxonomyArchitectureLifecycle.state().projectionState,transition);
        assert.ok(h.get('newVersionError').querySelector('[data-lifecycle-publication-recovery]'),
          'The actual pending publication must retain its visible recovery action');
      } else assert.equal(h.get('newVersionError').textContent,'The current view owns this message');
    }
    assert.equal(h.get('versionText').value,transition==='changed-draft'?'Newer unsaved draft':'Retained draft');
    if(incomplete||transition==='failed-confirmation') {
      confirmationUnavailable=false;
      await probe.createVersion({preventDefault(){}});
      assert.equal(preparations,1,'Retry must retain the original explicit intake decision');
      assert.equal(writeCount,incomplete?2:1,'A known completed write retries confirmation only');
      const writes=h.requests.filter(value=>value.pathname==='/api/architecture/editor/requirements');
      for(const write of writes) {
        assert.equal(write.init.body,request.init.body,'Retry must preserve the exact command body and UUID');
        assert.equal(write.init.headers.get('If-Match'),'"workspace-revision-1"');
      }
      assert.equal(hidden,1);assert.deepEqual(reloads,[false]);assert.equal(receipts,1);
      assert.equal(probe.state.versionAttempt,null);
      assert.equal(probe.state.versionDraftBase.requirementVersionId,45);
    }
    if(receipts) {
      const link=h.get('detailInfo').children.at(-1),url=new URL(link.href);
      assert.equal(url.pathname,'/projects/7/requirements/11');
      assert.equal(url.searchParams.get('repositoryId'),base.repositoryId);
      assert.equal(url.searchParams.get('workspaceId'),base.workspaceScopeKey);
      assert.equal(url.searchParams.get('branch'),base.branch);
      assert.equal(link.target,'_blank');assert.equal(link.rel,'noopener');
    }
  });
}

for(const [dialogKind,transition] of [['existing','current'],['new','current'],['existing','history'],['new','source'],
  ['existing','authentication'],['new','pagehide'],['existing','source-during-reset'],
  ['existing','source-during-reset-rejection'],['existing','reconciliation'],['new','reconciliation']]) {
  test(`analysis ${dialogKind}-project dialog retains its source ownership across ${transition}`,async()=>{
    const base={repositoryId:'repository-a',workspaceScopeKey:'workspace-a',branch:'draft',revision:1,
      commit:'1'.repeat(40),actor:'owner',writeMode:'PRIVATE_WORKSPACE'};
    let projection='READY',scope={...base},selectedSource={kind:'analysis',workspaceId:'workspace-a'},release,admit,deny=false;
    let writes=0,preparations=0,saves=0,resets=0,invalidations=0,resetStarted,finishReset,failReset;
    const sourceDuringReset=transition.startsWith('source-during-reset');
    const admission=new Promise(resolve=>{admit=resolve;}),resetting=new Promise(resolve=>{resetStarted=resolve;});
    const resetGate=new Promise((resolve,reject)=>{finishReset=resolve;failReset=reject;});
    const navigations=[];
    const h=detailStartup({route:'/',lifecycleFetch:async(url,init)=>{
      if(deny&&url.pathname==='/api/account/me')return Response.json({detail:'Authentication revoked'},{status:403});
      if(url.pathname==='/api/architecture/lifecycle')return Response.json({context:base,source:'WORKSPACE_REVISION',
        projectionState:projection,mayEdit:projection==='READY',projects:[],requirements:[],dependencies:[]});
      if(url.pathname==='/api/projects')return Response.json([{id:7,projectKey:'P',title:'Project'}]);
      if(url.pathname==='/api/architecture/editor/requirements') {
        writes++;admit({url,init});
        const receipt=()=>Response.json({projectId:7,requirementId:11,requirement:{id:11},publication:{
          state:transition==='reconciliation'&&writes===1?'RECONCILIATION_REQUIRED':'CHECKPOINTED',context:{...base,revision:2}}});
        if(writes>1)return receipt();
        return new Promise(resolve=>{release=()=>resolve(receipt());});
      }
    }});
    h.window.location.assign=url=>navigations.push(url);
    h.window.TaxonomyArchitectureWorkflow={getScope:()=>({...scope}),setScope:value=>{scope={...value};},scopeUrl:url=>url};
    h.window.TaxonomyArchitectureWorkspace={isActive:()=>selectedSource.kind!=='analysis',getSource:()=>({...selectedSource})};
    const C={S:{},runtime:{workspaceId:'workspace-a',analysisGeneration:1},text:key=>key,language:()=> 'en',
      currentPayload:()=>({businessText:'Original draft'}),comparable:JSON.stringify,meaningful:()=>true,
      jsonRequest:url=>h.window.TaxonomyApiClient.getJson(url),showActionAlert(){},queueSave(){},
      saveDraft:async()=>{saves++;return true;},resetDraft:()=>{resets++;resetStarted();return sourceDuringReset?resetGate:Promise.resolve({version:2});},
      invalidate(){invalidations++;}};
    h.window.__TaxonomyAnalysisSessionContext=C;
    h.window.TaxonomyRequirementIntake={attach(){},isCurrent:()=>true,async prepare(_form,payload,projectId){
      preparations++;return {choice:'NEW',projectId,requirement:payload};
    }};
    vm.runInContext(lifecycleApiSource,h.context);vm.runInContext(lifecycleSource,h.context);
    await h.window.TaxonomyArchitectureLifecycle.ready();
    await h.window.TaxonomyArchitectureLifecycle.refresh(base,null);
    assert.ok(h.document.getElementById('architectureEditor'),'The unified Analysis page also contains the inactive working editor');
    vm.runInContext(source.replace(/\}\(\)\);\s*$/,'window.analysisProbe={promotionAttempts};}());'),h.context);
    if(dialogKind==='new')C.openNewProjectDialog({seedRequirementText:'Original draft'});
    else {C.openRequirementDialog('Original draft');await settleStartup();}
    const dialog=h.all.filter(node=>node.tagName==='DIALOG').at(-1),form=dialog.querySelector('form');
    const select=form.querySelector('select');if(select)select.value='7';
    await form.fire('submit');
    await settleStartup();
    assert.equal(writes,1,form.children[2].textContent||'The explicit dialog submission must reach its admitted write');
    const request=await admission,attempt=h.window.analysisProbe.promotionAttempts.get(form);
    const message=form.querySelector('[role="alert"]')||form.children[2];
    message.textContent='The current selection owns this dialog';
    if(transition==='history') {
      projection='HISTORICAL';h.window.location.search='?revision=1';
      h.window.location.href='https://example.test/?revision=1';
      await h.window.TaxonomyArchitectureLifecycle.refresh(base,1);
    } else if(transition==='source')selectedSource={kind:'snapshot',snapshotId:99,projectId:7};
    else if(transition==='pagehide')h.pagehide();
    else if(transition==='authentication') {
      deny=true;await assert.rejects(h.window.TaxonomyApiClient.getJson('/api/account/me'),error=>error.status===403);
    }
    release();
    if(sourceDuringReset) {
      await settleStartup();assert.equal(resets,1,'The current receipt must reach the held draft reset');
      await resetting;selectedSource={kind:'snapshot',snapshotId:99,projectId:7};
      if(transition==='source-during-reset-rejection')failReset(new Error('Reset failed after source departure'));
      else finishReset({version:2});
    }
    await settleStartup();
    assert.equal(writes,1);assert.equal(preparations,1);assert.equal(saves,1);
    assert.equal(JSON.parse(request.init.body).context.revision,1);
    assert.equal(request.init.headers.get('If-Match'),'"workspace-revision-1"');
    if(transition==='current') {
      assert.equal(dialog.closed,1);assert.equal(resets,1);assert.equal(invalidations,1);
      assert.deepEqual(navigations,['/projects/7/requirements/11']);
      assert.equal(h.window.analysisProbe.promotionAttempts.has(form),false);
    } else if(sourceDuringReset) {
      assert.equal(resets,1);assert.equal(invalidations,0);assert.deepEqual(navigations,[]);
      assert.equal(message.textContent,'The current selection owns this dialog');
    } else {
      assert.equal(dialog.closed||0,0);assert.equal(resets,0);assert.equal(invalidations,0);assert.deepEqual(navigations,[]);
      assert.equal(h.window.analysisProbe.promotionAttempts.get(form),attempt,'Departure must retain the original admitted command');
      if(transition==='reconciliation') {
        assert.ok(message.querySelector('[data-lifecycle-publication-recovery]'));
        if(dialogKind==='new') {
          const include=form.querySelectorAll('input').find(control=>control.id==='analysis-session-create-first-requirement');
          include.checked=false;await include.fire('change');
        }
        await form.fire('submit');await settleStartup();
        assert.equal(preparations,1);assert.equal(saves,1);assert.equal(writes,2);
        const replay=h.requests.filter(value=>value.pathname==='/api/architecture/editor/requirements')[1];
        assert.equal(replay.init.body,request.init.body);assert.equal(replay.init.headers.get('If-Match'),request.init.headers.get('If-Match'));
        assert.equal(dialog.closed,1);assert.equal(resets,1);assert.deepEqual(navigations,['/projects/7/requirements/11']);
      } else assert.equal(message.textContent,'The current selection owns this dialog');
    }
  });
}

test('detail and reformulation startup wait for actual lifecycle and route identity before rendering an offer',async()=>{
  const h=detailStartup();
  assert.equal(h.requests.length,0,'The add-on must not race DOMContentLoaded detail initialization');
  const pending=h.start();await settleStartup();
  assert.equal(h.requests.length,0,'Initial architecture hydration owns scope before detail reads');
  h.releaseLifecycle();await pending;await settleStartup();
  assert.deepEqual(JSON.parse(JSON.stringify(await h.window.TaxonomyRequirementDetail.whenReady())),{projectId:7,requirementId:11});
  const editor=h.get('reformulationList').querySelector('[data-reformulation-editor]');
  assert.equal(editor?.value,'Retained draft','The actual offer editor survives expected startup identity hydration');
  assert.doesNotMatch(h.get('reformulationStatus').textContent,/superseded|failed/i);
  assert.equal(h.window.TaxonomyAppChrome.getContext().requirement.id,11);
});

test('later requirement navigation still aborts actual offer reads without repainting obsolete errors',async()=>{
  const h=detailStartup({holdOffers:true});
  const pending=h.start();h.releaseLifecycle();await pending;await settleStartup();
  const request=h.requests.find(value=>value.pathname.endsWith('/reformulations'));
  assert.ok(request,'The offer read starts after detail readiness');
  h.get('reformulationStatus').textContent='New selection owns this view';
  h.window.TaxonomyAppChrome.updateContext({requirement:{id:99,version:2}});
  h.releaseOffers();await settleStartup();
  assert.equal(request.init.signal.aborted,true);
  assert.equal(h.get('reformulationStatus').textContent,'New selection owns this view');
  assert.equal(h.get('reformulationList').querySelector('[data-reformulation-editor]'),null);
  await assert.rejects(h.window.TaxonomyRequirementDetail.whenReady(),error=>error.code==='ABORTED');
});

test('failed detail authentication cannot resolve readiness or start dependent offer reads',async()=>{
  const h=detailStartup({forbidden:true});
  const pending=h.start();h.releaseLifecycle();await pending;await settleStartup();
  // Header-time auth invalidation can reject a parallel sibling before the 403 body finishes.
  await assert.rejects(h.window.TaxonomyRequirementDetail.whenReady(),error=>error.status===403 || error.code==='ABORTED');
  assert.equal(h.auth.length,1);
  assert.equal(h.auth[0].detail.status,403);
  assert.equal(h.requests.some(value=>value.pathname.includes('/reformulations')),false);
});

test('pagehide invalidates completed detail readiness',async()=>{
  const h=detailStartup();const pending=h.start();h.releaseLifecycle();await pending;await settleStartup();
  await h.window.TaxonomyRequirementDetail.whenReady();h.pagehide();
  await assert.rejects(h.window.TaxonomyRequirementDetail.whenReady(),error=>error.code==='ABORTED');
});

test('saved Copilot startup also waits for hydrated detail before its actual latest request',async()=>{
  const h=detailStartup({copilot:true});const pending=h.start();await settleStartup();
  assert.equal(h.requests.length,0,'Neither saved add-on may race initial architecture hydration');
  h.releaseLifecycle();await pending;await settleStartup();
  const latest=h.requests.find(value=>value.pathname.endsWith('/copilot/latest'));
  assert.ok(latest,'The real named Copilot latest request must run after readiness');
  assert.equal(latest.init.signal.aborted,false,'Expected route hydration must not cancel Copilot startup');
});
function harness(reset){
  const events=[];let payload={businessText:'original'};
  const C={S:{},runtime:{},text:key=>key,language:()=> 'en',currentPayload:()=>payload,
    comparable:value=>JSON.stringify(value),resetDraft:reset,showActionAlert(){},queueSave(){events.push('save');},invalidate(){events.push('invalidate');}};
  const window={__TaxonomyAnalysisSessionContext:C,location:{assign(){events.push('navigate');}}};
  vm.runInNewContext(source,{window,document:{readyState:'loading',addEventListener(){}},Promise,Date,String,Object,JSON,Math,encodeURIComponent});
  return{C,events,edit(){payload={businessText:'new edit'};}};
}

test('failed reset after a successful promotion leaves the draft and page intact',async()=>{
  const h=harness(async()=>{throw new Error('reset failed');});
  await assert.rejects(h.C.discardDraftAndNavigate('/saved'),/reset failed/);
  assert.deepEqual(h.events,[]);
});
test('typing while the reset is in flight keeps the new draft and schedules its save',async()=>{
  let finish;const h=harness(()=>new Promise(resolve=>{finish=resolve;}));
  const result=h.C.discardDraftAndNavigate('/saved');h.edit();finish({version:2});
  assert.equal(await result,false);assert.deepEqual(h.events,['save']);
});

test('a draft already open on the first detail load retains its edits and original version identity', () => {
  const fields = new Map();
  const get = id => {
    if (!fields.has(id)) fields.set(id, {textContent:'', value:''});
    return fields.get(id);
  };
  const window = {location:{pathname:'/projects/7/requirements/9', search:''}};
  const document = {documentElement:{lang:'en'}, addEventListener(){}, getElementById:get};
  const exposed = detailSource.replace(/\}\)\(\);\s*$/, 'window.detailProbe={state,renderCurrentText};})();');
  vm.runInNewContext(exposed, {window, document, URLSearchParams});
  const {state,renderCurrentText} = window.detailProbe;
  const original = {id:44, text:'Original', contentHash:'a'.repeat(64)};
  get('versionText').value = 'Clarification entered while loading';
  get('changeReason').value = 'Clarify evidence';
  state.requirement = {currentVersion:original};

  renderCurrentText(true);
  assert.equal(state.versionDraftBase?.requirementVersionId, original.id);
  assert.equal(state.versionDraftBase?.contentHash, original.contentHash);
  state.requirement.currentVersion = {id:45, text:'Newer server version', contentHash:'b'.repeat(64)};
  renderCurrentText(true);
  assert.equal(get('versionText').value, 'Clarification entered while loading');
  assert.equal(get('changeReason').value, 'Clarify evidence');
  assert.equal(state.versionDraftBase.requirementVersionId, original.id);
  assert.equal(state.versionDraftBase.contentHash, original.contentHash);
  assert.equal(get('currentText').textContent, 'Newer server version');
});

test('version review remains interactive until an explicit choice starts the save',async()=>{
  const elements=new Map();
  function element(id){
    if(!elements.has(id)) {
      const classes=new Set(['d-none']);
      elements.set(id,{value:'',textContent:'Create version',dataset:{},focus(){},
        classList:{add:className=>classes.add(className),remove:className=>classes.delete(className),
          contains:className=>classes.has(className),toggle(className,force){if(force)classes.add(className);else classes.delete(className);}}});
    }
    return elements.get(id);
  }
  let choose,rejectSave,saveCalls=0;
  const choice=new Promise(resolve=>{choose=resolve;});
  const saving=new Promise((resolve,reject)=>{rejectSave=reject;});
  const window={location:{pathname:'/projects/1/requirements/2',search:''},
    TaxonomyRequirementIntake:{attach(){},prepareVersion:()=>choice},
    TaxonomyArchitectureLifecycle:{saveRequirement(){saveCalls++;return saving;}}};
  const document={documentElement:{lang:'en'},addEventListener(){},getElementById:element,
    querySelector:()=>element('submit')};
  const instrumented=detailSource.replace(/\}\)\(\);\s*$/,'window.detailProbe={state,createVersion,captureVersionDraftBase};})();');
  vm.runInContext(instrumented,canonicalFixture.install({window,document,URLSearchParams,Date,JSON,Number}));
  const {state,createVersion,captureVersionDraftBase}=window.detailProbe;
  state.requirement={requirementKey:'PUMP',title:'Pump control'};
  captureVersionDraftBase({id:12,contentHash:'a'.repeat(64)});
  element('versionText').value='Draft text';element('changeReason').value='Reviewed change';
  const pending=createVersion({preventDefault(){}});
  assert.equal(saveCalls,0);
  assert.equal(element('detailBusy').classList.contains('d-none'),true,'The busy overlay must not cover the choice controls');
  choose({choice:'CHANGE',requirementId:2,expectedVersionId:12});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(saveCalls,1);
  assert.equal(element('detailBusy').classList.contains('d-none'),false,'The busy overlay starts for the mutation');
  rejectSave(new Error('The saved response was lost'));
  await pending;
  assert.equal(element('detailBusy').classList.contains('d-none'),true);
  assert.equal(element('versionText').value,'Draft text');
  assert.equal(element('newVersionError').textContent,'The saved response was lost');
  assert.equal(state.versionAttempt.command.expectedVersionId,12);
});

test('portfolio intake keeps one interactive choice, releases cancellation and preserves newer text after save',async()=>{
  const elements=new Map();
  function element(id){
    if(!elements.has(id)) {
      const classes=new Set(['d-none']);
      elements.set(id,{value:'',textContent:'',dataset:{},disabled:false,scrollIntoView(){},closest:()=>null,
        classList:{add:className=>classes.add(className),remove:className=>classes.delete(className),
          contains:className=>classes.has(className),toggle(className,force){if(force)classes.add(className);else classes.delete(className);}}});
    }
    return elements.get(id);
  }
  const reviews=[],saves=[];let finishSave,resetCount=0;
  const textField=element('text');textField.value=' Raw draft\n';
  const form={querySelector:selector=>selector==='[name="text"]'?textField:null,reset(){resetCount++;}};
  const window={location:{search:''},setTimeout(){},
    TaxonomyRequirementIntake:{prepare(form,payload,projectId){
      return new Promise(resolve=>reviews.push({payload,projectId,resolve}));
    },isCurrent:()=>textField.value===reviews.at(-1).payload.text},
    TaxonomyArchitectureLifecycle:{isCurrentRequirementPublication:()=>true,
      saveRequirement(command){saves.push(command);return new Promise(resolve=>{finishSave=resolve;});}}};
  const document={documentElement:{lang:'en'},addEventListener(){},getElementById:element,querySelectorAll:()=>[element('submit')]};
  class FormData {forEach(callback){callback('PUMP','requirementKey');callback('Pump control','title');callback(textField.value,'text');}}
  const context=canonicalFixture.install({window,document,URLSearchParams});
  context.FormData=FormData; // This DOM fixture supplies its form-field iterator.
  vm.runInContext(portfolioSource.replace(/\}\)\(\);\s*$/,'window.portfolioProbe={state,createRequirement};})();'),context);
  const {state,createRequirement}=window.portfolioProbe;state.selectedProjectId=7;
  const event={currentTarget:form,preventDefault(){}};
  const cancelled=createRequirement(event);
  void createRequirement(event);
  assert.equal(reviews.length,1,'Repeated submit must retain the original explicit-choice waiter');
  assert.equal(element('portfolioBusy').classList.contains('d-none'),true,'The overlay cannot cover the pending choice');
  assert.equal(saves.length,0);
  reviews[0].resolve(null);await cancelled;
  const pending=createRequirement(event);
  assert.equal(reviews.length,2,'Cancellation releases the submit guard');
  assert.equal(reviews[1].payload.text,' Raw draft\n');
  reviews[1].resolve({choice:'NEW',projectId:7,requirement:reviews[1].payload});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(saves.length,1);
  assert.equal(element('portfolioBusy').classList.contains('d-none'),false);
  textField.value='Newer unsaved text';
  finishSave({projectId:7,requirementId:2,requirement:{id:2},publication:{state:'CHECKPOINTED'}});
  await pending;
  assert.equal(element('portfolioBusy').classList.contains('d-none'),true);
  assert.equal(textField.value,'Newer unsaved text');assert.equal(resetCount,0);
});

for (const surface of ['detail','portfolio']) {
  test(`${surface} keeps its draft and original attempt when accepted text still requires reconciliation`,async()=>{
    const elements=new Map(),recoveries=[],savedMessages=[];let hidden=0,resets=0,reloads=0;
    function element(id){
      if(!elements.has(id)) {
        const classes=new Set(['d-none']);
        elements.set(id,{value:'',textContent:'',dataset:{},disabled:false,focus(){},scrollIntoView(){},closest:()=>null,
          classList:{add(...values){values.forEach(value=>classes.add(value));},remove(...values){values.forEach(value=>classes.delete(value));},
            contains:value=>classes.has(value),toggle(value,force){if(force)classes.add(value);else classes.delete(value);}}});
      }
      return elements.get(id);
    }
    const draft=element(surface==='detail'?'versionText':'text');draft.value='Unpublished draft\nKeep the exact text';
    const form=element(surface==='detail'?'newVersionForm':'requirementForm');
    form.querySelector=selector=>selector==='[name="text"]'?draft:null;form.reset=()=>{resets++;draft.value='';};
    const command={choice:'CHANGE',projectId:1,requirementId:2,expectedVersionId:12,expectedContentHash:'original-hash',requirement:{text:draft.value}};
    const window={location:{pathname:'/projects/1/requirements/2',search:''},setTimeout(){},
      TaxonomyI18n:{t:key=>key},TaxonomyRequirementIntake:{attach(){},prepareVersion:async()=>command,prepare:async()=>command,isCurrent:()=>true},
      TaxonomyArchitectureLifecycle:{isCurrentRequirementPublication:()=>true,async saveRequirement(value){
        value.context={revision:2};value.metadata={commandId:'original-command'};
        return {projectId:1,requirementId:2,requirement:{id:2,currentVersion:{id:13,contentHash:'new-hash'}},publication:{state:'RECONCILIATION_REQUIRED'}};
      },showPublicationRecovery(target,value){recoveries.push(value.publication.state);}}};
    const document={documentElement:{lang:'en'},addEventListener(){},getElementById:element,querySelector:()=>element('submit'),querySelectorAll:()=>[element('submit')]};
    const bootstrap={Modal:{getOrCreateInstance:()=>({hide(){hidden++;}})}};
    class FormData {forEach(callback){callback('REQ-2','requirementKey');callback('Requirement','title');callback(draft.value,'text');}}
    if(surface==='detail') {
      const instrumented=detailSource.replace(/\}\)\(\);\s*$/,'window.detailProbe={state,createVersion,captureVersionDraftBase,setObservers:function(reload,saved){loadAll=reload;showSavedRequirement=saved;}};})();');
      vm.runInContext(instrumented,canonicalFixture.install({window,document,bootstrap,URLSearchParams,Date,JSON,Number}));
      const probe=window.detailProbe;probe.state.requirement={requirementKey:'REQ-2',title:'Requirement'};
      probe.captureVersionDraftBase({id:12,contentHash:'original-hash'});
      probe.setObservers(async()=>{reloads++;},(_saved,message)=>savedMessages.push(message));
      await probe.createVersion({preventDefault(){}});
      assert.equal(probe.state.versionAttempt?.command,command,'The exact accepted but unpublished attempt must remain available');
      assert.equal(probe.state.versionDraftBase.requirementVersionId,12);
    } else {
      const instrumented=portfolioSource.replace(/\}\)\(\);\s*$/,'window.portfolioProbe={state,createRequirement,setRefresh:function(reload){refreshSelectedProject=reload;}};})();');
      const context=canonicalFixture.install({window,document,bootstrap,URLSearchParams});
      context.FormData=FormData;
      vm.runInContext(instrumented,context);
      const probe=window.portfolioProbe;probe.state.selectedProjectId=1;probe.setRefresh(async()=>{reloads++;});
      await probe.createRequirement({preventDefault(){},currentTarget:form});
    }
    assert.equal(hidden,0);assert.equal(resets,0);assert.equal(reloads,0);assert.deepEqual(savedMessages,[]);
    assert.equal(draft.value,'Unpublished draft\nKeep the exact text');
    assert.deepEqual(recoveries,['RECONCILIATION_REQUIRED'],'The existing reconciliation workflow must be offered explicitly');
  });
}

test('analysis promotion retains the same accepted attempt while reconciliation is still required',async()=>{
  let preparations=0;const commands=[];
  const C={S:{},runtime:{},text:key=>key,language:()=> 'en',currentPayload:()=>({businessText:'Draft'}),
    comparable:JSON.stringify,meaningful:()=>true,saveDraft:async()=>true};
  const window={__TaxonomyAnalysisSessionContext:C,
    TaxonomyRequirementIntake:{async prepare(){preparations++;return {choice:'NEW',projectId:1,requirement:{text:'Draft'}};}},
    TaxonomyArchitectureLifecycle:{async saveRequirement(command){commands.push(command);return {publication:{state:commands.length===1?'RECONCILIATION_REQUIRED':'CHECKPOINTED'}};}}};
  vm.runInContext(source.replace(/\}\(\)\);\s*$/,'window.analysisProbe={createRequirement};}());'),
    canonicalFixture.install({window,document:{readyState:'loading',addEventListener(){}},Promise,Date,String,Object,JSON,Math,encodeURIComponent}));
  const form={},values={requirementKey:'REQ-1',title:'Requirement',text:'Draft'};
  const first=await window.analysisProbe.createRequirement(1,values,form,{});
  assert.equal(first.saved.publication.state,'RECONCILIATION_REQUIRED');
  await window.analysisProbe.createRequirement(1,values,form,{});
  assert.equal(preparations,1,'Unpublished acceptance must not become a new intake decision');
  assert.equal(commands[1],commands[0]);
});

for (const transition of ['stay', 'pagehide', 'other requirement']) {
  test('detail preserves lifecycle hydration before publishing its project on ' + transition, async () => {
    const page = new EventTarget(), publications = [], reads = [];
    const location = new URL('https://example.test/projects/7/requirements/3');
    let initialize, confirm;
    const overview = new Promise(resolve => {confirm = resolve;});
    const pending = new Promise(() => {});
    const node = {addEventListener(){}, classList:{toggle(){}}};
    const document = {documentElement:{lang:'en'}, getElementById:() => node, querySelector:() => node,
      querySelectorAll:() => [node,node],
      addEventListener(type, fn) {if (type === 'DOMContentLoaded') initialize = fn;}};
    const window = {location, addEventListener:page.addEventListener.bind(page),
      TaxonomyI18n:{ready:() => Promise.resolve()}, TaxonomyArchitectureLifecycle:{ready:() => overview},
      TaxonomyAppChrome:{updateContext(value) {publications.push(value.project.id);}},
      TaxonomyPortfolioApi:{getProject(id) {reads.push(id);return pending;}, getRequirement:() => pending,
        listRequirementVersions:() => pending, listRequirementSnapshots:() => pending,
        getProjectPortfolio:() => pending, getAccount:() => pending}};
    vm.runInNewContext(detailSource,{window,document,URLSearchParams});
    const startup = initialize();
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(publications, []);
    assert.deepEqual(reads, []);
    if (transition === 'pagehide') page.dispatchEvent(new Event('pagehide'));
    if (transition === 'other requirement') location.pathname = '/projects/7/requirements/4';
    confirm({context:{repositoryId:'selected-repository'}});
    if (transition === 'stay') await new Promise(resolve => setImmediate(resolve));
    else await startup;
    assert.deepEqual(publications, transition === 'stay' ? [7] : []);
    assert.deepEqual(reads, transition === 'stay' ? [7] : []);
  });
}

for (const locale of ['de','en']) {
  test(`${locale} analysis action names the actual selected version and explains historical selection`,async()=>{
    const versions=[{id:45,versionNumber:2,text:'Current text'},{id:44,versionNumber:1,text:'Frozen source text'}];
    const h=detailStartup({locale,lifecycleFetch:async(url,init)=>{
      if(url.pathname.endsWith('/requirements/11'))return Response.json({id:11,requirementKey:'REQ',title:'Requirement',currentVersionId:45,currentVersion:versions[0]});
      if(url.pathname.endsWith('/versions'))return Response.json(versions);
      if(url.pathname.endsWith('/account/me'))return Response.json({architectureMutationAllowed:true,analysisExecutionAllowed:true});
    }});
    const started=h.start();h.releaseLifecycle();await started;await settleStartup();
    const button=h.get('reanalyzeRequirement'),hint=h.get('analysisVersionHint');
    assert.equal(button.textContent,locale==='de'?'Version 2 analysieren':'Analyze version 2');
    assert.equal(button['aria-label'],button.textContent);
    assert.equal(hint.hidden,true);
    const historical=h.get('versionList').children.find(n=>n.dataset.versionId===44);
    await h.get('versionList').fire('click',historical);
    assert.equal(button.textContent,locale==='de'?'Version 1 analysieren':'Analyze version 1');
    assert.equal(button['aria-label'],button.textContent);
    assert.equal(button['aria-describedby'],'analysisVersionHint');
    assert.equal(hint.hidden,false);
    assert.match(hint.textContent,/2/);
    const current=h.get('versionList').children.find(n=>n.dataset.versionId===45);
    await h.get('versionList').fire('click',current);
    assert.equal(hint.hidden,true);
  });
  test(`${locale} empty reformulation has one empty message and explained disabled snapshot controls`,async()=>{
    const h=detailStartup({locale,lifecycleFetch:async url=>url.pathname.endsWith('/reformulations')?Response.json([]):null});
    const started=h.start();h.releaseLifecycle();await started;await settleStartup();
    const start=h.get('reformulationStart'),select=start.querySelector('select'),create=start.querySelector('button');
    assert.equal(select.disabled,true);
    assert.equal(create.disabled,true);
    const hint=start.querySelector('[data-reformulation-no-snapshot]');assert.ok(hint);
    assert.equal(select['aria-describedby'],hint.id);
    assert.equal(create['aria-describedby'],hint.id);
    assert.equal(h.get('reformulationStatus').textContent,'');
    assert.equal(h.get('reformulationList').querySelectorAll('p').filter(n=>n.textContent===(locale==='de'?'Noch kein Angebot vorhanden.':'No offer yet.')).length,1);
  });
  test(`${locale} reformulation snapshot and run statuses are labels and preserve unknown evidence`,async()=>{
    const labels={PENDING:['Ausstehend','Pending'],QUEUED:['In Warteschlange','Queued'],RUNNING:['Wird ausgeführt','Running'],
      SUCCESS:['Erfolgreich','Successful'],PARTIAL:['Teilergebnis','Partial result'],FAILED:['Fehlgeschlagen','Failed'],
      CANCELLED:['Abgebrochen','Cancelled'],CANCELLING:['Wird abgebrochen','Cancelling'],COMPLETED:['Abgeschlossen','Completed'],
      NOT_STARTED:['Noch nicht gestartet','Not started'],ORIGINAL_SNAPSHOT_STATUS:['ORIGINAL_SNAPSHOT_STATUS','ORIGINAL_SNAPSHOT_STATUS']};
    const h=detailStartup({locale,reformulationOnly:true,lifecycleFetch:async url=>{
      if(url.pathname.endsWith('/snapshots'))return Response.json(Object.keys(labels).map(status=>({id:'saved-'+status,requirementVersionNumber:2,requirementVersionId:45,status})));
      if(url.pathname.endsWith('/reformulations/offer/status'))return Response.json({proposal:{id:'offer',sourceVersionId:44,currentRevision:1},runs:[{id:'run-unknown',proposalId:'offer',status:'ORIGINAL_RUN_STATUS'},
        {id:'run-completed',proposalId:'offer',status:'COMPLETED'},{id:'run-1',proposalId:'offer',status:'PARTIAL',failureCode:'ORIGINAL_UNKNOWN_EVIDENCE'}]});
    }});
    await settleStartup();
    for(const [code,names]of Object.entries(labels))assert.equal(h.get('reformulationStart').querySelectorAll('option')
      .find(option=>option.value==='saved-'+code).textContent,'v2 · saved-'+code+' · '+names[locale==='de'?0:1]);
    assert.ok(h.all.some(n=>n.textContent===(locale==='de'?'Teilergebnis':'Partial result')+' · ORIGINAL_UNKNOWN_EVIDENCE'));
    assert.ok(h.all.some(n=>n.textContent==='ORIGINAL_RUN_STATUS'));
    assert.ok(h.all.some(n=>n.textContent===(locale==='de'?'Abgeschlossen':'Completed')));
  });
  test(`${locale} opening adoption leaves the offer in a settled independent state`,async()=>{
    let opened;
    const h=detailStartup({locale,reformulationOnly:true});
    h.window.TaxonomyReformulationAdoption={open:options=>{opened=options;}};
    await settleStartup();
    const button=h.all.find(n=>n.tagName==='BUTTON'&&n.textContent===(locale==='de'?'Übernahme prüfen…':'Review adoption…'));
    assert.ok(button);await button.fire('click');
    assert.equal(opened.proposalId,'offer');assert.equal(opened.revision,1);assert.equal(opened.isCurrent(),true);
    assert.equal(h.get('reformulationStatus').textContent,locale==='de'?'Eigenständiges Neuformulierungsangebot':'Independent reformulation offer');
    assert.equal(h.requests.some(request=>request.init.method==='POST'),false);
  });
}

for (const [locale, source, unknown, target] of [
  ['de','Quellversion','unbekannt','Übernahme dokumentiert. Zielversion: '],
  ['en','Source version','unknown','Adoption recorded. Target version: ']
]) test(`${locale} reformulation resolves source versions and keeps the adopted version after a concurrent edit`,async()=>{
  let currentVersion={id:12,versionNumber:2,text:'Current'};
  let adoption;
  const h=detailStartup({locale,reformulationOnly:true,lifecycleFetch:async url=>{
    const {pathname}=url;
    const offerId=pathname.includes('/pending')?'pending':pathname.includes('/adopted')?'adopted':'offer';
    const sourceVersionId={offer:8,pending:9,adopted:10}[offerId];
    const snapshotId=offerId+'-snapshot';
    if(pathname.endsWith('/requirements/11'))return Response.json({id:11,projectId:7,currentVersionId:currentVersion.id,currentVersion});
    if(pathname.endsWith('/snapshots'))return Response.json([{id:'offer-snapshot',requirementVersionId:8,requirementVersionNumber:1,status:'SUCCESS'}]);
    if(pathname.endsWith('/reformulations'))return Response.json(['offer','pending','adopted'].map(id=>({id,currentRevision:1})));
    if(pathname.endsWith('/status'))return Response.json({proposal:{id:offerId,sourceVersionId,snapshotId,currentRevision:1},
      runs:[{id:'run',proposalId:offerId,status:'PARTIAL'}]});
    if(pathname.endsWith('/progress'))return Response.json({runId:'run',sourceVersionId,sourceRevision:1,
      status:'PARTIAL',runCheckpointCount:0,proposalCheckpointCount:0,createdAt:'2026-11-30T12:00:00Z',items:[]});
    if(pathname.endsWith('/usage'))return Response.json({runId:'run',recorded:false});
    return Response.json({id:offerId,baseline:{originalText:'Original',sourceVersionId,snapshotId},
      currentRevision:{number:1,text:'Draft',questions:[],statements:[],answers:[],validation:{findings:[]}}});
  }});
  h.window.TaxonomyReformulationAdoption={open:options=>{adoption=options;}};
  await settleStartup();
  const host=h.get('reformulationList');
  const showProgress=()=>h.get('reformulationRuns').querySelector('[data-reformulation-progress-open="run"]').fire('click');
  const expectSource=reference=>{
    assert.equal(host.children.find(n=>n.textContent.startsWith(source+' '))?.textContent.split(' · ')[0],source+' '+reference);
    assert.equal(h.document.getElementById('reformulationProgress').children.find(n=>n.textContent.startsWith(source+': '))?.textContent.split(' · ')[0],source+': '+reference);
  };
  await showProgress();
  expectSource('1');

  const selectOffer=id=>{
    const select=host.querySelector('select');
    select.value=id;
    return select.fire('change');
  };
  await selectOffer('pending');
  await showProgress();
  expectSource(unknown+' (ID 9)');

  const refresh=()=>host.children.find(n=>n.className==='reformulation-controls').querySelectorAll('button').at(-1).fire('click');
  currentVersion={id:9,text:'Version metadata incomplete'};
  await refresh();
  expectSource(unknown+' (ID 9)');
  currentVersion={...currentVersion,versionNumber:3};
  await refresh();
  expectSource('3');

  const adopt=host.querySelector('[data-panel="proposal"]').querySelectorAll('button').find(n=>n.textContent===(locale==='de'?'Übernahme prüfen…':'Review adoption…'));
  await adopt.fire('click');
  assert.equal(adoption.resolveVersionNumber?.(9),3);
  assert.equal(adoption.resolveVersionNumber?.(10),undefined);
  currentVersion={id:11,versionNumber:5,text:'Concurrent edit after adoption'};
  await adoption.onAdopted({proposalId:'pending',proposalRevision:1,targetVersionId:10,targetVersionNumber:4});
  assert.equal(h.get('reformulationStatus').textContent,target+'4');
  expectSource('3');
  await selectOffer('adopted');
  await showProgress();
  expectSource('4');
  assert.equal(h.requests.filter(request=>request.pathname.endsWith('/snapshots')).length,1);
  assert.equal(h.requests.filter(request=>request.pathname.endsWith('/versions')).length,0);
  assert.equal(h.requests.filter(request=>request.pathname.endsWith('/requirements/11')).length,7);
});

function reformulationQuestionStartup(kind, {options=[],optionMeanings={},answers=[],locale='en',sourceResolutions=[]}={}) {
  let currentVersion={id:44,versionNumber:1,text:'Original'};
  const question={id:'decision',wording:'Example decision?',state:answers.length?'ANSWERED':'OPEN',
    discoveries:[],affectedStatementIds:[],consequences:'',sourceResolutions,
    answerSchema:{kind,options,optionMeanings,unit:null,minimum:null,maximum:null,applicability:[]}};
  const offer={id:'offer',baseline:{originalText:'Original',sourceVersionId:44},currentRevision:{
    number:1,text:'Draft',questions:[question],statements:[],answers,validation:{findings:[]}}};
  const h=detailStartup({locale,reformulationOnly:true,lifecycleFetch:async url=>{
    if(url.pathname.endsWith('/requirements/11'))return Response.json({id:11,projectId:7,currentVersionId:currentVersion.id,currentVersion});
    if(url.pathname.endsWith('/reformulations/offer/answers')){
      offer.currentRevision.number++;
      return Response.json(offer);
    }
    if(url.pathname.endsWith('/reformulations/offer/status'))return Response.json({
      proposal:{id:'offer',sourceVersionId:44,currentRevision:offer.currentRevision.number},runs:[]});
    if(url.pathname.endsWith('/reformulations/offer'))return Response.json(offer);
  }});
  const host=h.get('reformulationList');
  return {...h,
    question:()=>host.querySelector('[data-panel="questions"]').children.find(n=>n.id==='question-decision'),
    refresh:()=>{
      currentVersion={id:45,versionNumber:2,text:'New current version'};
      return host.children.find(n=>n.className==='reformulation-controls').querySelectorAll('button').at(-1).fire('click');
    },
    savedAnswers:()=>h.requests.filter(request=>request.pathname.endsWith('/answers')).map(request=>JSON.parse(request.init.body))
  };
}

test('deferral saves the rationale without discarding unsent answer wording', async () => {
  for (const wording of ['', 'Pending confirmation']) {
    const h = reformulationQuestionStartup('TEXT');
    await settleStartup();
    const card = h.question();
    const rationale = card.querySelector('input');
    rationale.value = 'Ask the record owner';
    await rationale.fire('input');
    if (wording) {
      card.querySelector('textarea').value = wording;
      await card.querySelector('textarea').fire('input');
    }
    await card.querySelectorAll('button').find(n => n.textContent === 'Still open / defer').fire('click');
    assert.deepEqual(h.savedAnswers(), [{questionId:'decision', action:'DEFER', values:[], rationale:'Ask the record owner'}]);
    assert.equal(h.question().querySelector('textarea').value, wording);
    assert.equal(h.get('reformulationStatus').textContent.includes('Unsaved edit'), Boolean(wording));
  }
});

for(const [kind,inputTag,value] of [['TEXT','textarea','Other'],['NUMBER','input','2.5'],['BOOLEAN','select','false']])
  test(`${kind} reformulation answers have no Other explanation or API field`,async()=>{
    const h=reformulationQuestionStartup(kind);
    await settleStartup();
    const question=h.question();
    assert.equal(question.querySelector('[data-other-answer]'),null);
    const answer=question.querySelectorAll(inputTag).find(node=>node['aria-label']==='Example decision?');
    answer.value=value;
    await answer.fire('input');
    await question.querySelectorAll('button').find(n=>n.textContent==='Save answer').fire('click');
    assert.deepEqual(h.savedAnswers(),[{questionId:'decision',action:'ANSWER',values:[value],rationale:'Deliberate proposal edit'}]);
  });

for(const [option,optionMeanings] of [['Other method',{}],['Other',{Other:'VALUE'}]])
  test(`ordinary reformulation choice "${option}" needs no Other explanation`,async()=>{
    const h=reformulationQuestionStartup('SINGLE_CHOICE',{options:[option,'Standard'],optionMeanings});
    await settleStartup();
    const question=h.question();
    assert.equal(question.querySelector('[data-other-answer]'),null);
    const choice=question.querySelectorAll('input').find(n=>n.value===option);
    choice.checked=true;
    await choice.fire('change');
    await question.querySelectorAll('button').find(n=>n.textContent==='Save answer').fire('click');
    assert.deepEqual(h.savedAnswers(),[{questionId:'decision',action:'ANSWER',values:[option],rationale:'Deliberate proposal edit'}]);
  });

test('explicit Other in a multiple choice requires nonblank text before saving selections',async()=>{
  const h=reformulationQuestionStartup('MULTIPLE_CHOICE',{options:['Standard','Custom'],optionMeanings:{Custom:'OTHER'}});
  await settleStartup();
  const question=h.question();
  const other=question.querySelector('[data-other-answer]');
  const field=question.querySelectorAll('label').find(n=>n.querySelector('[data-other-answer]'));
  assert.ok(other);
  assert.equal(field.hidden,true);
  assert.equal(other.disabled,true);
  assert.equal(other.required,false);
  const standard=question.querySelectorAll('input').find(n=>n.value==='Standard');
  const custom=question.querySelectorAll('input').find(n=>n.value==='Custom');
  const save=question.querySelectorAll('button').find(n=>n.textContent==='Save answer');
  standard.checked=true;
  custom.checked=true;
  await custom.fire('input');
  assert.equal(field.hidden,false);
  assert.equal(other.disabled,false);
  assert.equal(other.required,true);
  other.value='  ';
  await other.fire('input');
  await save.fire('click');
  assert.deepEqual(h.savedAnswers(),[]);
  other.value='Custom implementation';
  await other.fire('input');
  await save.fire('click');
  assert.deepEqual(h.savedAnswers(),[{questionId:'decision',action:'ANSWER',values:['Standard','Custom'],
    otherText:'Custom implementation',rationale:'Deliberate proposal edit'}]);
});

test('German legacy Other restores prior evidence and dormant draft text across selection and refresh',async()=>{
  const h=reformulationQuestionStartup('SINGLE_CHOICE',{locale:'de',options:['Standard','SoNsTiGeS'],
    sourceResolutions:[{values:['Standard'],rationale:'Aus Original'}],
    answers:[{id:'previous-answer',questionId:'decision',state:'ANSWERED',values:['SoNsTiGeS'],
      otherText:'Frühere Erläuterung',author:'Reviewer',occurredAt:'2026-11-30',rationale:'Frühere Entscheidung'}]});
  await settleStartup();
  let question=h.question();
  let other=question.querySelector('[data-other-answer]');
  assert.equal(other.value,'Frühere Erläuterung');
  assert.equal(other.required,true);
  const choose=(q,value)=>{
    const choices=q.querySelectorAll('input').filter(n=>n.type==='radio');
    choices.forEach(n=>{n.checked=n.value===value;});
    return choices.find(n=>n.checked).fire('change');
  };
  other.value='Neue Erläuterung';
  await other.fire('input');
  await choose(question,'Standard');
  assert.equal(other.disabled,true);
  assert.equal(other.required,false);
  await h.refresh();
  question=h.question();
  other=question.querySelector('[data-other-answer]');
  assert.equal(other.disabled,true);
  assert.equal(other.value,'Neue Erläuterung');
  assert.ok(question.querySelectorAll('p').some(n=>n.textContent.includes('Frühere Erläuterung')));
  assert.ok(question.querySelectorAll('p').some(n=>n.textContent.includes('Aus Original')));
  await choose(question,'SoNsTiGeS');
  assert.equal(other.required,true);
  assert.equal(other.value,'Neue Erläuterung');
  await choose(question,'Standard');
  await question.querySelectorAll('button').find(n=>n.textContent==='Antwort speichern').fire('click');
  question=h.question();
  await question.querySelectorAll('button').find(n=>n.textContent==='Noch offen / zurückstellen').fire('click');
  question=h.question();
  await question.querySelectorAll('button').find(n=>n.textContent==='Nicht anwendbar').fire('click');
  assert.deepEqual(h.savedAnswers(),[
    {questionId:'decision',action:'ANSWER',values:['Standard'],rationale:'Frühere Entscheidung'},
    {questionId:'decision',action:'DEFER',values:[],rationale:'Frühere Entscheidung'},
    {questionId:'decision',action:'NOT_APPLICABLE',values:[],rationale:'Frühere Entscheidung'}
  ]);
});

for (const locale of ['de','en']) test(`${locale} Copilot distinguishes manual readiness from autopilot configuration and permission`,async()=>{
  const reason='Autopilot is disabled. Set TAXONOMY_AI_AUTOPILOT_ENABLED=true to opt in.';
  const h=detailStartup({locale,copilot:true,lifecycleFetch:async url=>{
    if(url.pathname==='/api/ai-automation')return Response.json({manualCopilotReady:false,autopilotReady:false,reason});
    if(url.pathname==='/api/account/me')return Response.json({architectureMutationAllowed:true,analysisExecutionAllowed:true});
  }});
  const started=h.start();h.releaseLifecycle();await started;await settleStartup();
  assert.match(h.get('copilotRun').title,locale==='de'?/manuelle Vollanalyse.*nicht bereit/i:/manual full analysis.*not ready/i);
  assert.doesNotMatch(h.get('copilotRun').title,/AUTOPILOT_ENABLED|permissions|Berechtigungen/);
  assert.equal(h.get('copilotRun').disabled,true);
  assert.match(h.get('copilotPolicy').innerHTML,/COPILOT_AUTOPILOT/);
  if(locale==='de')assert.doesNotMatch(h.get('copilotPolicy').innerHTML,/Autopilot is disabled/);
});
test('Copilot preserves an unknown server policy explanation as text',async()=>{
  const h=detailStartup({copilot:true,lifecycleFetch:async url=>url.pathname==='/api/ai-automation'
    ?Response.json({manualCopilotReady:true,autopilotReady:false,reason:'Original provider explanation'}):null});
  const started=h.start();h.releaseLifecycle();await started;await settleStartup();
  assert.match(h.get('copilotPolicy').innerHTML,/Original provider explanation/);
  assert.match(h.get('copilotRun').title,/permissions/);
});

test('a running requirement Copilot disables separate version analysis until its authoritative terminal state', async () => {
  let operation = { operationId: 'active-copilot', projectId: 7, requirementId: 11,
    status: 'RUNNING', verificationPasses: 2, completedPasses: 0, provider: 'CUSTOM_OPENAI',
    selectedSnapshotId: null, message: 'Copilot is analyzing the requirement (0/2 passes complete).',
    jobs: [{id: 'pass-1', status: 'RUNNING', items: []}] };
  const timers = [];
  const h = detailStartup({ copilot: true, lifecycleFetch: async url => {
    if (url.pathname === '/api/ai-automation') return Response.json({manualCopilotReady: true, autopilotReady: false});
    if (url.pathname === '/api/account/me') return Response.json({architectureMutationAllowed: true, analysisExecutionAllowed: true});
    if (url.pathname.endsWith('/copilot/latest') || url.pathname.endsWith('/copilot-operations/active-copilot')) {
      return Response.json(operation);
    }
    if (url.pathname.endsWith('/analyses')) return new Response(null, {status: 202});
  }});
  h.window.setTimeout = callback => {timers.push(callback); return timers.length;};
  const started = h.start(); h.releaseLifecycle(); await started; await settleStartup();
  const action = h.get('reanalyzeRequirement');
  assert.equal(action.disabled, true);
  await action.fire('click');
  assert.equal(h.requests.filter(request => request.pathname.endsWith('/analyses')).length, 0);
  await h.window.TaxonomyRequirementDetail.refreshAfterAdoption();
  assert.equal(action.disabled, true, 'Refreshing saved requirement data must preserve the active-operation gate');
  operation = {...operation, status: 'PARTIAL', completedPasses: 1, jobs: []};
  assert.equal(timers.length, 1);
  timers.shift()(); await settleStartup();
  assert.equal(action.disabled, false);
  await action.fire('click');
  const starts = h.requests.filter(request => request.pathname.endsWith('/analyses'));
  assert.equal(starts.length, 1);
  assert.equal(JSON.parse(starts[0].init.body).requirementVersionId, 44,
    'Once the Copilot is terminal, the selected requirement version remains independently analyzable');
});

test('uncertain recovery of a partial Copilot keeps the real separate version-analysis action blocked', async () => {
  const operation = {operationId: 'uncertain-copilot', projectId: 7, requirementId: 11, status: 'PARTIAL',
    verificationPasses: 2, completedPasses: 1, provider: 'CUSTOM_OPENAI', selectedSnapshotId: null,
    message: 'Analysis completed with partial results; review warnings and failed passes.', jobs: []};
  let canObserve = false;
  const timers = [];
  const h = detailStartup({copilot: true, lifecycleFetch: async url => {
    if (url.pathname === '/api/ai-automation') return Response.json({manualCopilotReady: true, autopilotReady: false});
    if (url.pathname === '/api/account/me') return Response.json({architectureMutationAllowed: true, analysisExecutionAllowed: true});
    if (url.pathname.endsWith('/copilot/latest')) return Response.json(operation);
    if (url.pathname.endsWith('/copilot-operations/uncertain-copilot/resume')) {
      return Response.json({detail: 'Recovery response lost'}, {status: 502});
    }
    if (url.pathname.endsWith('/copilot-operations/uncertain-copilot')) {
      return canObserve ? Response.json(operation) : Response.json({detail: 'Status unavailable'}, {status: 503});
    }
    if (url.pathname.endsWith('/analyses')) return new Response(null, {status: 202});
  }});
  h.window.setTimeout = callback => {timers.push(callback); return timers.length;};
  const started = h.start(); h.releaseLifecycle(); await started; await settleStartup();
  h.get('copilotRecovery').open = true; await h.get('copilotRecovery').fire('toggle');
  await h.get('copilotResume').fire('click');
  assert.equal(h.get('copilotOperation')['data-operation-status'], 'RECONNECTING');
  assert.equal(h.get('reanalyzeRequirement').disabled, true);
  await h.get('reanalyzeRequirement').fire('click');
  assert.equal(h.requests.filter(request => request.pathname.endsWith('/analyses')).length, 0);
  canObserve = true;
  timers.shift()(); await settleStartup();
  assert.equal(h.get('reanalyzeRequirement').disabled, false);
  await h.get('reanalyzeRequirement').fire('click');
  assert.equal(h.requests.filter(request => request.pathname.endsWith('/analyses')).length, 1);
});
