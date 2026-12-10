import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import vm from 'node:vm';

const source = await readFile(new URL('../../taxonomy-app/src/main/resources/static/js/shared/requirement-intake.js', import.meta.url), 'utf8');
class Element {
  constructor(tag='div') { this.tagName=tag; this.children=[]; this.listeners=new Map(); this.value=''; this.dataset={}; this.classList={add(){},remove(){}}; }
  append(...children) { this.children.push(...children); children.forEach(child=>{child.parent=this;}); }
  replaceChildren(...children) { this.children=[...children]; }
  setAttribute(key,value) { this[key]=String(value); } getAttribute(key) { return this[key] ?? null; } closest() { return null; }
  querySelectorAll(selector) {
    const nodes=this.children.flatMap(child=>[child,...child.querySelectorAll('*')]);
    if(selector==='*')return nodes;
    return nodes.filter(child=>selector.split(',').some(part=>{
      part=part.trim();if(part==='.modal-body')return child.className==='modal-body';
      if(part==='button[type="submit"]')return child.tagName==='button'&&child.type==='submit';
      return child.tagName===part;
    }));
  }
  querySelector(selector) { return this.querySelectorAll(selector)[0]||null; }
  focus() { this.focused=true; }
  get validity() { return {customError:Boolean(this.validationMessage)}; }
  setCustomValidity(message) { this.validationMessage=message; }
  reportValidity() { this.reportedValidationMessage=this.validationMessage; return !this.validationMessage; }
  addEventListener(name,fn) { this.listeners.set(name, [...(this.listeners.get(name)||[]),fn]); }
  dispatch(name) { for (const listener of this.listeners.get(name)||[]) listener({target:this,preventDefault(){}}); }
}
function harness(review, lifecycle, locale='en') {
  let scope={repositoryId:'repo',workspaceId:'work',branch:'draft'};
  const timers=new Map(); let nextTimer=0;
  const window={setTimeout:fn=>{timers.set(++nextTimer,fn);return nextTimer;},clearTimeout:id=>timers.delete(id),
    TaxonomyArchitectureWorkflow:{getScope:()=>scope},
    TaxonomyArchitectureLifecycleApi:{reviewRequirementIntake:review},TaxonomyArchitectureLifecycle:lifecycle,
    location:{href:'https://example.test/'}};
  const document=Object.assign(new Element('document'),{documentElement:{lang:locale},createElement:tag=>new Element(tag)});
  vm.runInNewContext(source,{window,document,TextEncoder,Uint8Array,Uint32Array,DataView,URL,URLSearchParams,Promise,Set,Map,WeakMap,console});
  const form=new Element('form'),dialog=new Element('div');form.closest=()=>dialog;
  document.forms=[form];
  return {api:window.TaxonomyRequirementIntake,scope(value){scope=value;},
    notifyScope(){document.dispatch('taxonomy:entity-context-changed');},
    flushTimers(){const jobs=[...timers.values()];timers.clear();jobs.forEach(fn=>fn());},
    form,dialog,input:new Element('textarea')};
}
for (const locale of ['en','de']) test(locale+' intake review belongs inside the modal body and retains draft focus and submit intent',async()=>{
  const h=harness(async()=>completedReview({repositoryId:'repo',workspaceId:'work',branch:'draft'}),null,locale);
  const body=new Element('div');body.className='modal-body';const footer=new Element('div');
  const submit=new Element('button');submit.type='submit';submit.textContent='Create';
  footer.append(submit);body.append(h.input);h.form.append(body,footer);h.input.value='candidate';
  const state=h.api.attach(h.form,{textElement:h.input,projectId:7});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(state.section.parent,body);
  assert.equal(state.section.tabIndex,-1);
  assert.equal(submit.textContent,locale==='de'?'Text prüfen':'Review text');
  assert.equal(submit['aria-label'],submit.textContent);
  const pending=h.api.prepare(h.form,{text:'candidate'},7);
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(state.section.focused,true);
  const stop=state.section.children.find(n=>n.dataset.intakeAction==='edit');
  assert.ok(stop);stop.dispatch('click');
  assert.equal(await pending,null);assert.equal(h.input.value,'candidate');assert.equal(h.input.focused,true);
  state.section.children.find(n=>n.dataset.intakeChoice==='NEW').dispatch('click');
  assert.equal(submit.textContent,locale==='de'?'Auswahl speichern':'Save selection');
  const exact=await h.api.prepare(h.form,{text:'candidate'},7);assert.equal(exact.choice,'NEW');
});
test('pending retry retains visible and accessible priority over newer intake labels',async()=>{
  const h=harness(async()=>completedReview({repositoryId:'repo',workspaceId:'work',branch:'draft'}));
  const submit=new Element('button');submit.type='submit';submit.textContent='Create';h.form.append(submit);
  h.input.value='candidate';h.api.attach(h.form,{textElement:h.input,projectId:7});
  await new Promise(resolve=>setImmediate(resolve));
  h.api.setPendingLabel(h.form,'Retry saved operation');
  h.input.value='Newer unsaved draft';h.input.dispatch('input');
  assert.equal(submit.textContent,'Retry saved operation');assert.equal(submit['aria-label'],'Retry saved operation');
  h.api.setPendingLabel(h.form,null);
  assert.equal(submit.textContent,'Review text');assert.equal(submit['aria-label'],'Review text');
});
test('active replacement reviews own the busy state until failure or dialog cancellation',async()=>{
  const requests=[];
  const h=harness(()=>new Promise((resolve,reject)=>requests.push({resolve,reject})));
  const submit=new Element('button');submit.type='submit';h.form.append(h.input,submit);
  h.input.value='candidate';
  const state=h.api.attach(h.form,{textElement:h.input,projectId:7});
  assert.equal(submit.textContent,'Reviewing text…');
  assert.equal(state.section.getAttribute('aria-busy'),'true');

  h.input.value='Changed text';h.input.dispatch('input');h.flushTimers();
  assert.equal(requests.length,2);
  requests[0].resolve(completedReview({repositoryId:'repo',workspaceId:'work',branch:'draft'}));
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(submit.textContent,'Reviewing text…','A superseded response must not clear the active request state');
  assert.equal(state.section.getAttribute('aria-busy'),'true');
  requests[1].reject(new Error('Unavailable service'));
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(state.response.value.status,'UNAVAILABLE');
  assert.equal(submit.textContent,'Review text');
  assert.equal(state.section.getAttribute('aria-busy'),'false');

  h.input.value='Another edit';h.input.dispatch('input');h.flushTimers();
  assert.equal(requests.length,3);
  assert.equal(state.section.getAttribute('aria-busy'),'true');
  h.dialog.dispatch('cancel');
  assert.equal(submit.textContent,'Review text');
  assert.equal(state.section.getAttribute('aria-busy'),'false');
  requests[2].resolve(completedReview({repositoryId:'repo',workspaceId:'work',branch:'draft'}));
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(state.response,null);
  assert.equal(state.pending,null);
  assert.equal(state.section.getAttribute('aria-busy'),'false');
});
test('native change on blur keeps an exact review while a real form change refreshes it',async()=>{
  const active={repositoryId:'repo',workspaceId:'work',branch:'draft'};
  let requests=0;
  const h=harness(async()=>{requests++;return completedReview(active);});
  const title=new Element('input');title.value='Original title';h.form.append(title);
  h.input.value='candidate';
  const state=h.api.attach(h.form,{textElement:h.input,projectId:7});
  await new Promise(resolve=>setImmediate(resolve));
  const reviewHeading=state.section.children[0];
  h.form.dispatch('change');
  h.flushTimers();
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(requests,1);
  assert.equal(state.section.children[0],reviewHeading);

  title.value='Updated title';
  h.form.dispatch('change');
  h.flushTimers();
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(requests,2);
  assert.notEqual(state.section.children[0],reviewHeading);
});
test('portable digest preserves raw whitespace and Unicode when WebCrypto is absent',async()=>{
  const h=harness(()=>{throw new Error('No transport expected');});
  for(const text of ['abc',' a ','🧭\r\nÄ']) assert.equal(await h.api.inputHash(text),createHash('sha256').update(text,'utf8').digest('hex'));
});
test('whitespace-only submission reports a text field error before review and can be corrected',async()=>{
  let contextReads=0;
  const reviews=[];
  const h=harness(async request=>{
    reviews.push(request.text);
    return completedReview({repositoryId:'repo',workspaceId:'work',branch:'draft'});
  },{ready:async()=>{contextReads++;return {};}});
  h.input.value=' \t\n ';
  h.api.attach(h.form,{textElement:h.input,projectId:7});
  assert.equal(await h.api.prepare(h.form,{text:h.input.value},7),null);
  assert.match(h.input.reportedValidationMessage || '',/requirement text/i);
  assert.equal(h.input.focused,true);
  assert.equal(contextReads,0);
  assert.deepEqual(reviews,[]);

  h.input.value='candidate';h.input.dispatch('input');
  assert.equal(h.input.validationMessage,'');
  const pending=h.api.prepare(h.form,{text:'candidate'},7);
  await new Promise(resolve=>setImmediate(resolve));
  h.form.children[0].children.find(element=>element.dataset.intakeChoice==='NEW').dispatch('click');
  assert.equal((await pending).requirement.text,'candidate');
  assert.deepEqual(reviews,['candidate']);
});
test('review alone never chooses a mutation; prepare awaits an explicit choice',async()=>{
  let calls=0;
  const h=harness(async()=>{calls++;return {status:'COMPLETE',inputHash:createHash('sha256').update('candidate').digest('hex'),scope:{repositoryId:'repo',workspaceId:'work',branch:'draft'},candidates:[]};});
  h.input.value='candidate'; h.api.attach(h.form,{textElement:h.input,projectId:7});
  const prepared=h.api.prepare(h.form,{text:'candidate'},7); let settled=false;prepared.then(()=>{settled=true;});
  await new Promise(resolve=>setImmediate(resolve)); assert.equal(calls,1); assert.equal(settled,false);
  const section=h.form.children[0]; const buttons=section.children.filter(child=>child.tagName==='button');
  buttons.find(button=>button.dataset.intakeChoice==='NEW').dispatch('click');
  const result=await prepared; assert.equal(result.choice,'NEW');assert.equal(result.projectId,7);
});
test('initial architecture scope resolves before intake review or the explicit save choice',async()=>{
  let resolveContext, calls=0;
  const ready=new Promise(resolve=>{resolveContext=resolve;});
  const h=harness(async()=>{
    calls++;
    return {status:'COMPLETE',inputHash:createHash('sha256').update('candidate').digest('hex'),
      scope:{repositoryId:'repo',workspaceId:'work',branch:'draft'},candidates:[]};
  },{ready:()=>ready});
  h.scope({});h.input.value='candidate';h.api.attach(h.form,{textElement:h.input,projectId:7});
  const pending=h.api.prepare(h.form,{text:'candidate'},7);let settled=false;pending.then(()=>{settled=true;});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(calls,0,'A project can render before its architecture context; no review may use that unresolved scope');
  assert.equal(settled,false);
  assert.equal(h.form.children[0].children.some(element=>element.dataset.intakeChoice),false);
  h.scope({repositoryId:'repo',workspaceId:'work',branch:'draft'});resolveContext({context:{repositoryId:'repo'}});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(calls,1,'Automatic review and submit share the same resolved-scope read');
  assert.equal(settled,false,'The original submit must still await its explicit choice');
  h.form.children[0].children.find(element=>element.dataset.intakeChoice==='NEW').dispatch('click');
  const command=await pending;assert.equal(command.choice,'NEW');assert.equal(command.projectId,7);
  assert.equal(h.api.isCurrent(h.form),true);
});
test('editing while the initial architecture scope resolves cancels only the old submission',async()=>{
  let resolveContext;
  const ready=new Promise(resolve=>{resolveContext=resolve;});
  const h=harness(async()=>{throw new Error('Old form data must not be reviewed');},{ready:()=>ready});
  h.scope({});h.input.value='old';h.api.attach(h.form,{textElement:h.input,projectId:7});
  const pending=h.api.prepare(h.form,{text:'old'},7);
  h.input.value='new';h.input.dispatch('input');
  h.scope({repositoryId:'repo',workspaceId:'work',branch:'draft'});resolveContext({context:{repositoryId:'repo'}});
  assert.equal(await pending,null);
  assert.equal(h.input.value,'new');
  assert.equal(h.form.children[0].children.some(element=>element.dataset.intakeChoice),false);
});
test('an explicit branch change during initial loading cannot rebind the pending requirement',async()=>{
  let resolveContext,calls=0;
  const ready=new Promise(resolve=>{resolveContext=resolve;});
  const h=harness(async()=>{calls++;throw new Error('Wrong branch must not be reviewed');},{ready:()=>ready});
  h.input.value='candidate';h.api.attach(h.form,{textElement:h.input,projectId:7});
  const pending=h.api.prepare(h.form,{text:'candidate'},7);
  h.scope({repositoryId:'repo',workspaceId:'work',branch:'another'});resolveContext({context:{repositoryId:'repo'}});
  assert.equal(await pending,null);assert.equal(calls,0);
  assert.equal(h.form.children[0].children.some(element=>element.dataset.intakeChoice),false);
});
test('closing the form during initial loading cancels its waiting submission and keeps the draft',async()=>{
  let resolveContext,calls=0;
  const ready=new Promise(resolve=>{resolveContext=resolve;});
  const h=harness(async()=>{calls++;return {status:'COMPLETE',inputHash:createHash('sha256').update('candidate').digest('hex'),
    scope:{repositoryId:'repo',workspaceId:'work',branch:'draft'},candidates:[]};},{ready:()=>ready});
  h.scope({});h.input.value='candidate';h.api.attach(h.form,{textElement:h.input,projectId:7});
  const pending=h.api.prepare(h.form,{text:'candidate'},7);let settled=false;pending.then(()=>{settled=true;});
  h.dialog.dispatch('hidden.bs.modal');
  h.scope({repositoryId:'repo',workspaceId:'work',branch:'draft'});resolveContext({context:{repositoryId:'repo'}});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(settled,true,'Closing the dialog must not leave an old submit waiting for a later opening');
  assert.equal(await pending,null);assert.equal(calls,0);assert.equal(h.input.value,'candidate');
});
test('editing while review is in flight cancels preparation and cannot reuse old evidence',async()=>{
  let resolve; const h=harness(()=>new Promise(done=>{resolve=done;}));
  h.input.value='old'; h.api.attach(h.form,{textElement:h.input,projectId:7});
  const pending=h.api.prepare(h.form,{text:'old'},7);
  h.input.value='new';h.input.dispatch('input');
  resolve({status:'COMPLETE',inputHash:'old',candidates:[]});
  assert.equal(await pending,null);
});
test('manual new version remains available when AI finds no relationship and retains the opened base',async()=>{
  const hash=createHash('sha256').update('edited').digest('hex');
  const baseHash=createHash('sha256').update('Stored text').digest('hex');
  const h=harness(async()=>({status:'COMPLETE',inputHash:hash,scope:{repositoryId:'repo',workspaceId:'work',branch:'draft'},candidates:[]}));
  h.input.value='edited';
  h.api.attach(h.form,{textElement:h.input,projectId:7,versionTarget:{projectId:7,requirementId:2,requirementVersionId:12,contentHash:baseHash}});
  const pending=h.api.prepareVersion(h.form,{text:'edited'},7,2,12,baseHash);
  await new Promise(resolve=>setImmediate(resolve));
  h.form.children[0].children.find(element=>element.dataset.intakeChoice==='CHANGE').dispatch('click');
  const command=await pending;assert.equal(command.choice,'CHANGE');assert.equal(command.expectedVersionId,12);assert.equal(command.expectedContentHash,baseHash);
});
test('version preparation without a captured base never substitutes a newly fetched version',async()=>{
  const h=harness(()=>{throw new Error('No read expected');});h.input.value='edited';
  await assert.rejects(h.api.prepareVersion(h.form,{text:'edited'},7,2,null,null),/original requirement version/);
});
test('canonical candidate view opens the exact assessed commit and displays its source version',async()=>{
  const sourceCommit='a'.repeat(40);
  const h=harness(async()=>({status:'COMPLETE',inputHash:createHash('sha256').update('incoming').digest('hex'),
    scope:{repositoryId:'repo',workspaceId:'work',branch:'draft'},candidates:[{
      kind:'ARCHITECTURE_REQUIREMENT',repositoryId:'central-repo',workspaceId:null,branch:'main',
      requirementKey:'PUMP',title:'Pump stop',classification:'CHANGE',sourceCommit,sourceVersion:'3',
      contentHash:createHash('sha256').update('Stored central text').digest('hex'),quotes:[],actions:['VIEW','NEW']
    }]}));
  h.input.value='incoming';h.api.attach(h.form,{textElement:h.input,projectId:null});
  await new Promise(resolve=>setImmediate(resolve));
  const article=h.form.children[0].children.find(element=>element.tagName==='article');
  const link=article.children.find(element=>element.tagName==='a');
  const target=new URL(link.href);
  assert.equal(target.pathname,'/architecture/editor');
  assert.equal(target.searchParams.get('repositoryId'),'central-repo');
  assert.equal(target.searchParams.get('workspaceId'),'');
  assert.equal(target.searchParams.get('branch'),'main');
  assert.equal(target.searchParams.get('commit'),sourceCommit);
  assert.equal(link.target,'_blank');
  assert.ok(article.children.some(element=>element.textContent?.includes('Source version 3')&&element.textContent.includes(sourceCommit.slice(0,12))));
  assert.equal(article.children.some(element=>['CHANGE','LINK'].includes(element.dataset.intakeChoice)),false);
});
test('reuse candidates retain model identities and open read-only source checkpoints', async () => {
  const sourceCommit = 'b'.repeat(40), input = 'Retain readings from the station';
  const source = {repositoryId:'central-repo', workspaceId:null, branch:'main', sourceCommit,
    classification:'ADDITION', quotes:['Retain readings', 'Retains sensor readings'], actions:['VIEW']};
  const h = harness(async () => ({status:'COMPLETE', inputHash:createHash('sha256').update(input).digest('hex'),
    scope:{repositoryId:'repo',workspaceId:'work',branch:'draft'}, candidates:[
      {...source, kind:'ARCHITECTURE_ELEMENT', sourceObjectId:'readings', title:'Reading archive'},
      {...source, kind:'ARCHITECTURE_RELATION', sourceObjectId:'readings SUPPORTS station', title:'readings SUPPORTS station'}
    ]}));
  h.input.value = input;
  h.api.attach(h.form, {textElement:h.input, projectId:null});
  await new Promise(resolve => setImmediate(resolve));
  const articles = h.form.children[0].children.filter(element => element.tagName === 'article');
  assert.deepEqual(articles.map(article => article.children[0].textContent),
    ['readings · Reading archive', 'readings SUPPORTS station']);
  for (const article of articles) {
    const anchor = article.children.find(element => element.tagName === 'a');
    const target = new URL(anchor.href);
    assert.equal(anchor.target, '_blank');
    assert.equal(target.pathname, '/architecture/editor');
    assert.equal(target.searchParams.get('commit'), sourceCommit);
    assert.equal(target.searchParams.get('element'), 'readings');
    assert.equal(article.children.some(element => element.dataset.intakeChoice), false);
  }
});
test('intake discloses scoped admission, distinct organizations and both directions, including no relationship', async () => {
  const input='Share dispatch schedules';
  const commit='c'.repeat(40);
  const source={repositoryId:'operations',workspaceId:null,branch:'main',sourceCommit:commit,actions:['VIEW']};
  const harbor={id:'harbor-dispatch',title:'Dispatch service',organization:{id:'harbor',title:'Harbor operations'}};
  const inland={id:'inland-dispatch',title:'Dispatch service',organization:{id:'inland',title:'Inland operations'}};
  const h=harness(async()=>({status:'PARTIAL',inputHash:createHash('sha256').update(input).digest('hex'),
    scope:{repositoryId:'repo',workspaceId:'work',branch:'draft'},
    searchScope:{repositories:[
      {repositoryId:'operations',branch:'main',title:'Operations architecture',sourceCommit:commit,modelInspected:true},
      {repositoryId:'archive',branch:'baseline',title:'Archive',sourceCommit:'d'.repeat(40),modelInspected:false}
    ]},coverage:{scanned:8,admitted:4,truncated:true},candidates:[
      {...source,kind:'ARCHITECTURE_ELEMENT',sourceObjectId:harbor.id,title:harbor.title,organization:harbor.organization,classification:'ADDITION'},
      {...source,kind:'ARCHITECTURE_ELEMENT',sourceObjectId:inland.id,title:inland.title,organization:inland.organization},
      {...source,kind:'ARCHITECTURE_RELATION',sourceObjectId:'harbor-dispatch DEPENDS_ON inland-dispatch',
        relation:{source:harbor,type:'DEPENDS_ON',target:inland,provenance:'Harbor receives schedules.'},
        classification:'ADDITION',rationale:'Uses the same schedules',quotes:[input,'Harbor receives schedules.']},
      {...source,kind:'ARCHITECTURE_RELATION',sourceObjectId:'inland-dispatch DEPENDS_ON harbor-dispatch',
        relation:{source:inland,type:'DEPENDS_ON',target:harbor,provenance:'Inland receives status.'},classification:'NONE'}
    ]}));
  h.input.value=input;
  const {section}=h.api.attach(h.form,{textElement:h.input,projectId:null});
  await new Promise(resolve=>setImmediate(resolve));
  assert.ok(section.children.some(row=>row.textContent==='Search scope'));
  assert.ok(section.children.some(row=>row.textContent==='Repository repo · Workspace work · Branch draft'));
  assert.ok(section.children.some(row=>row.textContent==='Scanned for admission 8 · Admitted 4 · Coverage limited'));
  const repositories=section.querySelectorAll('li').map(row=>row.textContent);
  assert.ok(repositories[0].includes('Operations architecture · operations · Central stand · Branch main'));
  assert.ok(repositories[0].includes('Model inspected'));
  assert.ok(repositories[1].includes('Model not inspected'));
  const [first,second,forward]=section.children.filter(row=>row.tagName==='article');
  const reverse=section.children.find(row=>row.children[0]?.textContent==='Candidates with no supported relationship (1)').querySelector('article');
  function paragraphs(row) { return row.querySelectorAll('p').map(child=>child.textContent); }
  assert.equal(first.children[0].textContent,'harbor-dispatch · Dispatch service');
  assert.equal(second.children[0].textContent,'inland-dispatch · Dispatch service');
  assert.ok(paragraphs(first).includes('Recorded responsible organization · Harbor operations · harbor'));
  assert.ok(paragraphs(second).includes('Recorded responsible organization · Inland operations · inland'));
  assert.ok(paragraphs(second).includes('Not assessed'));
  assert.ok(paragraphs(reverse).includes('No relationship'));
  assert.ok(paragraphs(forward).includes('Admission reason · Accepted directed relation with both endpoints in the source model.'));
  assert.ok(paragraphs(forward).includes('Source Dispatch service · harbor-dispatch (Harbor operations · harbor) → DEPENDS_ON → Target Dispatch service · inland-dispatch (Inland operations · inland)'));
  assert.ok(paragraphs(reverse).includes('Source Dispatch service · inland-dispatch (Inland operations · inland) → DEPENDS_ON → Target Dispatch service · harbor-dispatch (Harbor operations · harbor)'));
  assert.ok(paragraphs(forward).includes('Recorded relation provenance · Harbor receives schedules.'));
  assert.ok(paragraphs(forward).includes('Addition — Uses the same schedules'));
  assert.ok(paragraphs(forward).includes('Incoming text'));
  assert.ok(paragraphs(forward).includes('Source evidence'));
  assert.deepEqual(forward.querySelectorAll('blockquote').map(row=>row.textContent),[input,'Harbor receives schedules.']);
  for (const [article,id] of [[forward,harbor.id],[reverse,inland.id]]) {
    const anchor=article.querySelector('a');
    assert.equal(anchor.textContent,'View source element');
    const target=new URL(anchor.href);
    assert.equal(target.searchParams.get('repositoryId'),'operations');
    assert.equal(target.searchParams.get('branch'),'main');
    assert.equal(target.searchParams.get('commit'),commit);
    assert.equal(target.searchParams.get('element'),id);
    assert.equal(article.querySelector('button'),null);
  }
});
test('global receipt lists inspected projects without candidate rows in German', async () => {
  const selected={repositoryId:'repo',workspaceId:'work',branch:'draft'};
  const h=harness(async()=>({...completedReview(selected),status:'PARTIAL',coverage:{scanned:34,admitted:32,truncated:true},
    searchScope:{projectId:null,projects:[{id:2,projectKey:'PUMP',title:'Pumpwerk'}],repositories:[]}}),null,'de');
  h.input.value='candidate';
  const {section}=h.api.attach(h.form,{textElement:h.input,projectId:null});
  await new Promise(resolve=>setImmediate(resolve));
  const projects=section.querySelectorAll('details').find(detail=>detail.querySelector('summary')?.textContent==='Berücksichtigte Projekte (1)');
  assert.ok(projects);
  assert.deepEqual(projects.querySelectorAll('li').map(row=>row.textContent),['Pumpwerk · PUMP · #2']);
  assert.ok(section.children.some(row=>row.textContent==='Berücksichtigte zentrale Repositories (0)'));
});
test('selected project makes its limited search scope explicit in German', async () => {
  const selected={repositoryId:'repo',workspaceId:'work',branch:'draft'};
  const h=harness(async()=>({...completedReview(selected),searchScope:{projectId:7,repositories:[]},
    coverage:{scanned:0,admitted:0,truncated:false}}),null,'de');
  h.input.value='candidate';
  const {section}=h.api.attach(h.form,{textElement:h.input,projectId:7});
  await new Promise(resolve=>setImmediate(resolve));
  assert.ok(section.children.some(row=>row.textContent==='Suchbereich'));
  assert.ok(section.children.some(row=>row.textContent==='Aktuelle Anforderungen im gewählten Projekt #7'));
  assert.equal(section.querySelector('details'),null);
});
test('admission details for another project are withheld even when the branch and text match', async () => {
  const selected={repositoryId:'repo',workspaceId:'work',branch:'draft'};
  const h=harness(async()=>({...completedReview(selected),searchScope:{projectId:8,repositories:[]},
    candidates:[{kind:'REQUIREMENT',title:'Other project evidence'}]}));
  h.input.value='candidate';
  const {section}=h.api.attach(h.form,{textElement:h.input,projectId:7});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(section.querySelector('article'),null);
  assert.ok(section.children.some(row=>row.textContent?.includes('incomplete or unavailable')));
});
test('a response for another branch cannot display evidence or offer a change despite matching input text',async()=>{
  const h=harness(async()=>({status:'COMPLETE',inputHash:createHash('sha256').update('incoming').digest('hex'),
    scope:{repositoryId:'repo',workspaceId:'work',workspaceScopeKey:'work',branch:'other-branch'},
    searchScope:{projectId:null,repositories:[{repositoryId:'foreign',branch:'draft',title:'Foreign sources'}]},candidates:[{
      kind:'REQUIREMENT',repositoryId:'repo',workspaceId:'work',branch:'other-branch',projectId:7,requirementId:2,
      requirementVersionId:12,contentHash:'a'.repeat(64),title:'Foreign draft',classification:'CHANGE',quotes:[]
    }]}));
  h.input.value='incoming';h.api.attach(h.form,{textElement:h.input,projectId:7});
  await new Promise(resolve=>setImmediate(resolve));
  const section=h.form.children[0];
  assert.equal(section.children.some(element=>element.tagName==='article'),false);
  assert.equal(section.querySelector('details'),null);
  assert.ok(section.children.some(element=>element.textContent?.includes('incomplete or unavailable')));
  assert.ok(section.children.some(element=>element.dataset.intakeChoice==='NEW'));
});
test('central null workspace and canonical shared scope key describe the same reviewed scope',async()=>{
  const h=harness(async()=>({status:'COMPLETE',inputHash:createHash('sha256').update('incoming').digest('hex'),
    scope:{repositoryId:'repo',workspaceId:null,workspaceScopeKey:'__shared__',branch:'main'},candidates:[]}));
  h.scope({repositoryId:'repo',workspaceId:'',branch:'main'});
  h.input.value='incoming';h.api.attach(h.form,{textElement:h.input,projectId:null});
  await new Promise(resolve=>setImmediate(resolve));
  assert.ok(h.form.children[0].children.some(element=>element.textContent?.startsWith('Choose how to use this text.')));
});

const central = {repositoryId:'repo',workspaceId:'',workspaceScopeKey:'__shared__',branch:'draft'};
const sharedNamedCopy = {...central,workspaceId:'__shared__'};
function completedReview(scope) {
  return {status:'COMPLETE',inputHash:createHash('sha256').update('candidate').digest('hex'),scope,candidates:[]};
}
test('initial review waits for the same exact workspace even when the display key is unchanged',async()=>{
  let resolveContext, calls=0;
  const ready=new Promise(resolve=>{resolveContext=resolve;});
  const h=harness(async()=>{calls++;return completedReview(central);},{ready:()=>ready});
  h.scope(sharedNamedCopy);h.input.value='candidate';
  h.api.attach(h.form,{textElement:h.input,projectId:7});
  const pending=h.api.prepare(h.form,{text:'candidate'},7);
  h.scope(central);resolveContext({context:central});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(calls,0);
  assert.equal(await pending,null);
});
test('a choice from the central review is discarded when reviewing the same form in a personal copy',async()=>{
  let selectedScope=central;
  const h=harness(async()=>completedReview(selectedScope));
  h.scope(central);h.input.value='candidate';h.api.attach(h.form,{textElement:h.input,projectId:7});
  await new Promise(resolve=>setImmediate(resolve));
  const section=h.form.children[0];
  const chooseNew=()=>section.children.find(element=>element.dataset.intakeChoice==='NEW').dispatch('click');
  chooseNew();
  selectedScope=sharedNamedCopy;h.scope(selectedScope);
  let completed=false;
  const pending=h.api.prepare(h.form,{text:'candidate'},7).then(value=>{completed=true;return value;});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(completed,false,'The new review needs its own explicit choice');
  chooseNew();
  assert.equal((await pending).choice,'NEW');
  assert.equal(h.api.isCurrent(h.form),true);
  h.scope(central);
  assert.equal(h.api.isCurrent(h.form),false);
});

test('leaving a reviewed workspace clears the displayed choices and cancels a waiting submit even after returning',async()=>{
  const h=harness(async()=>completedReview(sharedNamedCopy));
  h.scope(sharedNamedCopy);h.input.value='candidate';h.api.attach(h.form,{textElement:h.input,projectId:7});
  const pending=h.api.prepare(h.form,{text:'candidate'},7);
  await new Promise(resolve=>setImmediate(resolve));
  const section=h.form.children[0];
  assert.ok(section.children.some(element=>element.dataset.intakeChoice));
  h.scope(central);h.notifyScope();
  assert.equal(section.children.some(element=>element.dataset.intakeChoice),false);
  h.scope(sharedNamedCopy);h.notifyScope();
  assert.equal(await pending,null);
});

for (const publishEvent of [true,false]) test('queued intake text stays in its original repository, context event '+publishEvent,async()=>{
  const other={...central,repositoryId:'other-repository'}, calls=[];
  let selected=central;
  const h=harness(async request=>{
    calls.push([selected.repositoryId, request.text]);
    return {...completedReview(selected),inputHash:createHash('sha256').update(request.text).digest('hex')};
  });
  h.scope(selected);h.api.attach(h.form,{textElement:h.input,projectId:7});
  h.input.value='Original draft';h.input.dispatch('input');
  selected=other;h.scope(selected);
  if(publishEvent) h.notifyScope();
  h.flushTimers();await new Promise(resolve=>setImmediate(resolve));
  assert.deepEqual(calls,[],'An old edit must never trigger a review against the newly selected repository');
  h.input.value='New edit';h.input.dispatch('input');h.flushTimers();
  await new Promise(resolve=>setImmediate(resolve));
  assert.deepEqual(calls,[['other-repository','New edit']]);
});
