import {recoveryModules, scoringModules} from './analysis-module-fixture.mjs';
import {installBrowserApiFixture} from './canonical-browser-fixture.mjs';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';
import { readFile, mkdir, writeFile } from 'node:fs/promises';
const root = new URL('../../taxonomy-app/src/main/resources/', import.meta.url);
const output = process.env.TAXONOMY_QA_OUTPUT || fileURLToPath(new URL('../../target/analysis-recovery-component/', import.meta.url));
await mkdir(output,{recursive:true});
const browser=await chromium.launch({headless:true,...(process.env.CHROMIUM_EXECUTABLE?{executablePath:process.env.CHROMIUM_EXECUTABLE}:{})});
const page=await browser.newPage({viewport:{width:1280,height:800}});
const errors=[],report=[];
page.on('pageerror',e=>errors.push(e.message));
async function inside(selector) {
 const box=await page.locator(selector).evaluate(e=>{const r=e.getBoundingClientRect(),v=visualViewport;return {x:r.x,y:r.y,right:r.right,bottom:r.bottom,width:r.width,height:r.height,
  view:{x:v.offsetLeft,y:v.offsetTop,width:v.width,height:v.height},active:document.activeElement?.id,scroll:scrollY};});
 assert(box.width>0&&box.height>0,`${selector} has no visible area`);
 assert(box.x>=box.view.x-1&&box.y>=box.view.y-1&&box.right<=box.view.x+box.view.width+1&&box.bottom<=box.view.y+box.view.height+1,JSON.stringify(box));
 return box;
}
async function verifyRootClarifications() {
 // Use the real browse renderer for root containers: virtual roots are sections,
 // not .tax-node rows. These remain bounded component fixtures, not app captures.
 for(const language of ['de','en']) {
  const roots=await browser.newPage({viewport:{width:960,height:720}});
  roots.on('pageerror',error=>errors.push(error.message));
  await roots.setContent(`<html lang="${language}"><head><style>body{margin:16px;font:16px system-ui}.d-none{display:none}</style></head><body><textarea id="businessText" hidden></textarea><div id="statusArea"></div><div id="taxonomyTree"></div></body></html>`);
  for(const file of ['taxonomy.css','taxonomy-ergonomics.css'])
   await roots.addStyleTag({content:await readFile(new URL('static/css/'+file,root),'utf8')});
  const messages=Object.fromEntries((await readFile(new URL('i18n/messages'+(language==='de'?'_de':'')+'.properties',root),'utf8'))
   .split(/\r?\n/).filter(line=>line.startsWith('browse.container.')).map(line=>{
    const separator=line.indexOf('=');return[line.slice(0,separator),line.slice(separator+1)];
   }));
  const reason=language==='de'?'Die Erfassungskanäle sind offen. Soll das System vernetzt arbeiten?'
   :'The recording channels are unspecified. Should the system use a network?';
  await roots.evaluate(({language,messages,reason})=>{
   window.TaxonomyI18n={getLocale:()=>language,t:(key,...args)=>(messages[key]||key).replace(/\{(\d+)\}/g,(_,index)=>String(args[index]??''))};
   const taxonomyData=[
    {code:'BP',name:'Business Processes',level:0,taxonomyRoot:'BP',taxonomyContainer:true,
     children:[{code:'BP-1000',name:'Business Processes',level:1,parentCode:'BP',taxonomyRoot:'BP',children:[]}]},
    {code:'CO',name:'Communications Services',level:0,taxonomyRoot:'CO',taxonomyContainer:true,
     children:[{code:'CO-1000',name:'Communications Services',level:1,parentCode:'CO',taxonomyRoot:'CO',children:[]}]}
   ];
   window.TaxonomyState={taxonomyData,currentView:'list',currentScores:{BP:72,'BP-1000':43},currentRawScores:{BP:72,'BP-1000':43},
    currentReasons:{BP:'Retained evidence',CO:reason},currentScoreDetails:{},evaluatedNodes:new Set(),analysisCoverage:{failedOrBlockedNodes:2,nodes:{
     CO:{state:'UNKNOWN',score:null,effectiveRelevance:null,descendants:'UNASSESSED',reason:'CLARIFICATION: '+reason},
     'CO-1000':{state:'UNKNOWN',score:null,effectiveRelevance:null,descendants:'UNASSESSED',reason:'BLOCKED_BY:CO'}}}};
   window.__providerRequests=0;window.fetch=async()=>{window.__providerRequests++;throw Error('Reading root clarification must not send a request');};
  },{language,messages,reason});
  for(const file of ['shared/taxonomy-utils.js','shared/match-scale.js','core/taxonomy-browse.js',...scoringModules])
   await roots.addScriptTag({content:await readFile(new URL('static/js/'+file,root),'utf8')});
  await roots.evaluate(()=>window.TaxonomyBrowse.renderView(window.TaxonomyState.taxonomyData,window.TaxonomyState.currentScores));
  const container=roots.locator('[data-taxonomy-container="CO"]'),question=container.locator('.tax-container-clarification');
  assert.equal(await container.locator('.tax-container-area-clarification').innerText(),language==='de'?'Klärung erforderlich':'Clarification needed');
  assert.equal(await question.innerText(),reason);
  assert.doesNotMatch(await container.innerText(),/0%|null|undefined|CLARIFICATION:/);
  assert.equal(await roots.locator('[data-taxonomy-container="BP"] .tax-container-score').innerText(),language==='de'?'Bereichsrelevanz: 72%':'Area relevance: 72%');
  const toggle=container.locator('.tax-container-toggle');await toggle.focus();await roots.keyboard.press('Space');
  assert.equal(await toggle.getAttribute('aria-expanded'),'false');
  assert.equal(await toggle.getAttribute('aria-describedby'),await question.getAttribute('id'));
  assert(await question.isVisible(),'the question remains visible after keyboard collapse');
  for(const width of [960,320]) {
   await roots.setViewportSize({width,height:720});
   const bounds=await question.evaluate(element=>{const box=element.getBoundingClientRect();return{x:box.x,right:box.right,
    width:innerWidth,overflow:element.scrollWidth>element.clientWidth+1};});
   assert(bounds.x>=0&&bounds.right<=bounds.width&&!bounds.overflow,JSON.stringify(bounds));
   await container.screenshot({path:output+'/root-clarification-'+language+'-'+width+'.png'});
   report.push({name:'root-clarification-'+language+'-'+width,keyboard:true,questionVisible:true,noSyntheticScore:true});
  }
  assert.deepEqual(await roots.evaluate(()=>window.TaxonomyState.currentRawScores),{BP:72,'BP-1000':43});
  assert.equal(await roots.evaluate(()=>window.__providerRequests),0);
  await roots.close();
 }
}
try {
 await verifyRootClarifications();
 await page.setContent(`<html lang="de"><head><style>body{margin:0;font:16px system-ui}.d-none{display:none}button,input,textarea{font:inherit}.btn{padding:.3em;border:1px solid}h3{font-size:1em}#taxonomyTree{height:4200px}</style></head><body>
 <label>Anforderung<textarea id="businessText">Hospital communications</textarea></label><input id="includeArchitectureView" type="checkbox" checked>
 <select id="providerSelect"><option>CUSTOM_OPENAI</option></select><button id="copilotBtn">Copilot</button><span id="copilotSpinner" class="d-none"></span><button id="analyzeBtn">Analyse</button>
 <div id="statusArea"></div><section><div id="taxonomyTree"><div class="tax-node" data-code="BP"><div class="tax-node-header">Business processes<button data-code="BP">Action</button></div><div class="tax-node" data-code="BP-1327"><div class="tax-node-header">Child<button data-code="BP-1327">Action</button></div></div></div></div></section><button id="lastControl">Letztes Bedienelement</button></body></html>`);
 await page.addStyleTag({content:await readFile(new URL('static/css/taxonomy-analysis-recovery.css',root),'utf8')});
 await page.evaluate(()=>{
  window.TaxonomyI18n={t:(key,...args)=>key+' '+args.join(' ')};
  window.TaxonomyUtils={escapeHtml:s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]))};
  const storage=new Map();Object.defineProperty(window,'sessionStorage',{value:{getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)}});
  if(!crypto.randomUUID)crypto.randomUUID=()=> 'cb2a3d71-e849-4a50-9855-1f9cb8f81402';
  const S=window.TaxonomyState={taxonomyData:[],currentScores:null,currentRawScores:{},currentView:'list'};
  const runtime={workspaceId:'ws-a',analysisGeneration:0};window.__TaxonomyAnalysisSessionContext={S,runtime,language:()=>document.documentElement.lang};
  window.TaxonomyAnalysisSession={state:()=>({ready:true,workspaceId:runtime.workspaceId}),saveNow:async()=>true};
  window.TaxonomyBrowse={showStatus:(kind,msg)=>{document.getElementById('statusArea').textContent=msg;},clearStatus(){},ensureNodeRendered(){},
   renderView(){document.dispatchEvent(new CustomEvent('taxonomy:view-rendered'));}};
  window.TaxonomyAnalysisProgress={start:()=>({acceptsResult:()=>true,finish(){},transportFailed(){}})};
  window.__requests=[];
  window.TaxonomyAnalysis={runCopilotFlow:async()=>{window.__followups=(window.__followups||0)+1;},renderPartialCopilot:()=>{window.__partial=true;}};
  window.TaxonomyAnalysisSessionApi={request:async(url,options)=>{
   const result=window.__snapshot;if(options.method==='POST'){result.recovery={...result.recovery,state:'CANCELLED'};result.result={...result.result,recovery:result.recovery,status:'CANCELLED'};}
   return {ok:true,json:async()=>result};}};
  window.fetch=async(url,opts)=>{window.__requests.push(JSON.parse(opts.body));return new Promise(resolve=>{window.__resolve=resolve;});};
  window.__finish=function(state){
   const q={key:'a'.repeat(64),nodes:['BP-1327','BP-1481'],error:'Ungültiges JSON – Antwort unvollständig',attempts:1,skipped:state==='COMPLETED_WITH_GAPS'};
   const request=window.__requests.at(-1);
   const recovery={id:request.continuationId,version:7,state,completedCalls:2,openQuestions:state==='COMPLETED'?[]:[q]};
   const result={status:state==='COMPLETED'?'SUCCESS':'PARTIAL',recovery,rawScores:{BP:100,'BP-1000':100},scores:{BP:100,'BP-1000':100},reasons:{},warnings:[],
    tree:[],analysisCoverage:{failedOrBlockedNodes:state==='COMPLETED'?0:4,nodes:{BP:{state:'RELEVANT',descendants:'PARTIAL'},'BP-1327':{state:'UNKNOWN',descendants:'UNASSESSED',reason:'LEFT_OPEN:q'}}}};
   window.__snapshot={request,recovery,result};window.__resolve(new Response(JSON.stringify(result),{headers:{'content-type':'application/json'}}));
  };
 });
 await installBrowserApiFixture(page,fileURLToPath(root));
 for(const file of new Set([...scoringModules,'core/taxonomy-recovery-viewport.js',...recoveryModules,'core/taxonomy-operation-coordinator.js']))
  await page.addScriptTag({content:await readFile(new URL('static/js/'+file,root),'utf8')});
 await page.locator('#copilotBtn').click();
 await page.waitForFunction(()=>window.__requests.length===1);
 await page.waitForTimeout(40);
 report.push({name:'running-initial',...await inside('#analysisRecoveryBar')});
 await page.evaluate(()=>{const input=document.createElement('input');input.id='focusedQaControl';input.style='position:fixed;bottom:12px;left:8px;width:220px;height:44px';document.body.append(input);input.focus({preventScroll:true});});
 await page.waitForTimeout(40);
 const barBox=await inside('#analysisRecoveryBar');const focusBox=await page.locator('#focusedQaControl').boundingBox();
 assert(barBox.bottom<=focusBox.y || barBox.y>=focusBox.y+focusBox.height,'status bar covers focused control');
 report.push({name:'focused-control-not-covered',...barBox});await page.locator('#focusedQaControl').evaluate(e=>e.remove());
 await page.evaluate(()=>scrollTo(0,3000));await page.waitForTimeout(40);
 const scroll=await page.evaluate(()=>scrollY);
 assert(scroll>0,'fixture must scroll beyond the inline progress controls');
 assert(await page.locator('#analysisRecoveryBar').evaluate(e=>e.getBoundingClientRect().bottom<=0),
  'inline progress must scroll with the page');
 await page.evaluate(()=>document.dispatchEvent(new CustomEvent('taxonomy:analysis-progress',{detail:{node:'BP-1000'}})));
 await page.waitForTimeout(40);assert.equal(await page.evaluate(()=>scrollY),scroll,'heartbeat moved the page');
 await page.keyboard.press('Control+Home');
 await page.waitForFunction(()=>scrollY===0);
 report.push({name:'running-after-scroll',...await inside('#analysisRecoveryBar')});
 await inside('#analysisRecoveryReopen');
 await page.getByRole('button',{name:'Analyse-Status'}).press('Enter');
 await inside('#analysisRecoveryDialog');
 await page.locator('#analysisRecoveryClose').click();
 await page.evaluate(()=>window.__finish('PAUSED'));
 await page.locator('#analysisRecoveryDialog[open]').waitFor();
 report.push({name:'paused-desktop',...await inside('#analysisRecoveryDialog')});
 assert.equal(await page.evaluate(()=>window.TaxonomyState.currentRawScores.BP),100);
 await page.screenshot({path:output+'/paused-desktop.png'});
 assert.equal(await page.locator('.tax-node > .tax-node-header > .analysis-coverage-node').count(),2);
 assert.equal(await page.locator('button .analysis-coverage-node').count(),0);
 await page.evaluate(()=>{window.__badge=document.getElementById('analysisCoverage-BP-1327');window.TaxonomyAnalysisRecovery.renderCoverage();});
 assert(await page.evaluate(()=>window.__badge===document.getElementById('analysisCoverage-BP-1327')),'heartbeat recreated the same badge');
 report.push({name:'coverage-badges-stable-and-outside-actions'});
 for(const state of ['PAUSED','STOPPED','CANCELLED']) {
  await page.evaluate(state=>{
   window.TaxonomyState.analysisCoverage.nodes['BP-1327'].reason='INTERRUPTED:'+state;
   window.TaxonomyAnalysisRecovery.renderCoverage();
  },state);
  assert.equal(await page.evaluate(()=>document.getElementById('analysisCoverage-BP-1327')?.textContent),'Nicht bewertet',
   'An interrupted unvisited node must not silently lose its unknown-assessment badge');
 }
 await page.evaluate(()=>{
  window.TaxonomyState.analysisCoverage.nodes['BP-1327'].reason='LEFT_OPEN:q';
  window.TaxonomyAnalysisRecovery.renderCoverage();
 });
 report.push({name:'interrupted-node-remains-explicitly-unassessed'});
 for(const viewport of [{width:320,height:480},{width:640,height:240},{width:768,height:220}]) {
  await page.setViewportSize(viewport);await page.waitForTimeout(60);
  report.push({name:'paused-'+viewport.width+'x'+viewport.height,...await inside('#analysisRecoveryDialog')});
  if(viewport.height>300) assert(await page.locator('#analysisRecoverySummary').evaluate(e=>e.scrollHeight<=e.clientHeight+1),'paused summary was clipped');
  for(const id of ['#analysisRecoveryRetry','#analysisRecoverySkip','#analysisRecoveryCancelDialog']) await inside(id);
  await page.screenshot({path:output+'/paused-'+viewport.width+'x'+viewport.height+'.png'});
 }
 await page.setViewportSize({width:1280,height:800});
 const cdp=await page.context().newCDPSession(page);await cdp.send('Emulation.setPageScaleFactor',{pageScaleFactor:4});
 await page.waitForTimeout(70);report.push({name:'paused-pinch-400',...await inside('#analysisRecoveryDialog')});
 for(const id of ['#analysisRecoveryRetry','#analysisRecoverySkip','#analysisRecoveryCancelDialog']) await inside(id);
 await page.screenshot({path:output+'/paused-400-percent.png'});
 await cdp.send('Emulation.setPageScaleFactor',{pageScaleFactor:1});await page.waitForTimeout(50);
 await page.locator('#analysisRecoveryClose').click();await page.waitForTimeout(40);
 report.push({name:'closed-dialog-still-paused',...await inside('#analysisRecoveryBar')});
 assert.equal(await page.evaluate(()=>window.TaxonomyState.analysisRecovery.state),'PAUSED');
 await page.locator('#analysisRecoveryDetails').click();await page.locator('#analysisRecoveryRetry').click();
 await page.waitForFunction(()=>window.__requests.length===2);
 assert.equal(await page.evaluate(()=>window.__requests[1].continuationId===window.__requests[0].continuationId),true);
 assert.equal(await page.evaluate(()=>window.__requests[1].continuationAction),'RETRY');
 await page.evaluate(()=>window.__finish('PAUSED'));await page.locator('#analysisRecoveryDialog[open]').waitFor();
 await page.locator('#analysisRecoverySkip').click();await page.waitForFunction(()=>window.__requests.length===3);
 await page.evaluate(()=>window.__finish('COMPLETED_WITH_GAPS'));
 await page.waitForFunction(()=>window.__partial===true);
 assert.equal(await page.evaluate(()=>window.__followups||0),0);
 assert.equal(await page.locator('#analysisRecoveryBar').isVisible(),false);
 await inside('#analysisRecoveryReopen');
 await page.getByRole('button',{name:'Analyse-Status'}).press('Enter');
 await page.locator('#analysisRecoverySummary').filter({hasText:'Teilergebnis'}).waitFor();
 report.push({name:'left-open-partial',...await inside('#analysisRecoveryDialog')});
 assert.deepEqual(errors,[],'uncaught browser errors');
 console.log('Recovery DOM/scoring/component scenarios passed:',report.length);
} catch(error){ console.error(error);process.exitCode=1;report.push({failure:error.stack}); }
finally{
 await writeFile(output+'/result.json',JSON.stringify({report,errors,browser:browser.version(),transport:'offline component fixtures; production browse, scoring, recovery, coordinator and viewport scripts'},null,2));
 await browser.close();
}
