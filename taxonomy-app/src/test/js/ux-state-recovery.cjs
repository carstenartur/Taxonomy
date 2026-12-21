const canonicalFixture = require('../../../../.github/scripts/canonical-api-fixture.cjs');
const {test, afterEach} = require('node:test');
afterEach(() => canonicalFixture.dispose());
const assert = require('node:assert/strict');
const {readFileSync, readdirSync} = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const resources = path.resolve(__dirname, '../../main/resources');
const {previewModules, readAnalysisModules, runAnalysisModules} = require('../../../../.github/scripts/analysis-module-fixture.mjs');
const previewScripts = readAnalysisModules(['shared/relationship-evidence.js', ...previewModules]);
const source = name => readFileSync(path.join(resources, 'static/js', name), 'utf8');
const tick = () => new Promise(resolve => setImmediate(resolve));
function deferred() { let resolve, reject; const promise = new Promise((yes, no) => {resolve = yes; reject = no;}); return {promise, resolve, reject}; }

test('prepared relation neighbors remain visible without invented scores and retain inspectable conditions', async () => {
    const f = dom(), timers = new Map(); let sequence = 0;
    const input = f.element('textarea','businessText'); input.value = 'Transfer treatment records';
    const panel = f.element('details','analysisPreview'); panel.open = true;
    for (const id of ['Status','Results','Tree','Associations','Relationships','PreparedRelationships','Source','Retry','Components'])
        f.element('div','analysisPreview' + id);
    const prepared = {id:'hypothesis-1',preparationId:'preparation-1',catalogueRevision:'catalogue',
        sourceCode:'UA-1',targetCode:'CR-1',relationType:'USES',rationale:'Identity verification is described.',
        conditions:['When transferring records between organizations'],
        evidence:[{code:'UA-1',field:'descriptionEn',quote:'Transfer records with authentication <check>'}]};
    const data = {method:'CATALOGUE_LEXICAL',catalogueRevision:'catalogue',semanticRevision:4,nodes:[
        {code:'UA',taxonomyRoot:'UA',parentCode:null,score:null,nameEn:'Applications',architectureCandidate:false},
        {code:'UA-1',taxonomyRoot:'UA',parentCode:'UA',score:80,nameEn:'Treatment records',architectureCandidate:true,retrievalProvenance:'DIRECT'},
        {code:'CR',taxonomyRoot:'CR',parentCode:null,score:null,nameEn:'Services',architectureCandidate:false},
        {code:'CR-1',taxonomyRoot:'CR',parentCode:'CR',score:null,nameEn:'Authentication',architectureCandidate:true,retrievalProvenance:'PREPARED_RELATION'}
    ],associations:[],relationships:[],preparedFocus:{preparationId:'newer-aggregate-preparation',catalogueRevision:'catalogue',complete:false,hypotheses:[prepared]}};
    const imports = [];
    const window = {location:{hash:'#analyze'},TaxonomyI18n:{t:(key,...values)=>[key,...values].join(' ')},
        TaxonomyRoleSurface:{ready:Promise.resolve(),getContext:()=>({analysisExecutionAllowed:true,architectureMutationAllowed:true})},
        TaxonomyAnalysisScope:{read:()=>({taxonomyRoots:['UA','CR']})},
        TaxonomyArchitectureWorkflow:{getScope:()=>({repositoryId:'repo',workspaceId:'desk',branch:'draft'})},
        TaxonomyArchitectureWorkspace:{ready:async()=>true},
        TaxonomyArchitectureLifecycle:{ready:async()=>({}),selectedAnalysisModel:()=>({expectedSemanticRevision:4})},
        AnalysisApi:{preparePreview:async()=>null,preview:async()=>data},
        TaxonomyProposalsApi:{fromPrepared:async body=>{imports.push(body);return {ok:true,json:async()=>({id:5})};}}};
    runAnalysisModules(previewScripts, {window,document:f.document,AbortController,URLSearchParams,
        setTimeout:fn=>(timers.set(++sequence,fn),sequence),clearTimeout:key=>timers.delete(key)});
    await panel.fire('toggle');
    for(const fn of timers.values()) fn(); timers.clear(); await tick(); await tick();
    const graphCard = f.all.find(n=>n.tagName==='li' && n.dataset.code==='CR-1');
    assert.ok(graphCard,'The prepared relationship adds a usable component even without a local match score');
    assert.match(graphCard.children[1].textContent,/preparedOrigin/);
    assert.doesNotMatch(graphCard.children[1].textContent,/localScore/);
    assert.ok(f.all.some(n=>n.textContent==='When transferring records between organizations'));
    assert.ok(f.all.some(n=>n.textContent===prepared.evidence[0].quote && n.innerHTML===''));
    const importButton = f.all.find(n=>n.tagName==='button' && n.dataset.preparedHypothesis==='hypothesis-1');
    assert.ok(importButton); await importButton.click();
    assert.equal(imports.length,1);
    assert.deepEqual(JSON.parse(JSON.stringify(imports[0])),{preparationId:'preparation-1',hypothesisId:'hypothesis-1',catalogueRevision:'catalogue'});
    assert.equal(f.document.getElementById('analysisPreviewStatus').textContent,
        'analysis.preview.method.lexical · analysis.preview.directMatches 1 · analysis.preview.preparedNeighbors 1 · analysis.preview.recordedCount 0');
});

test('fragment opt-in sends the selection and renders verbatim duty evidence alongside separately marked C3 candidates', async () => {
    const f = dom(), timers = new Map(), sent = [];
    let sequence = 0, now = 0;
    const input = f.element('textarea','businessText');
    const quotation = 'Prüfung und <Entscheidung>';
    const submitted = '📄 ' + quotation + '. ' + quotation;
    const offset = submitted.lastIndexOf(quotation);
    input.value = '  ' + submitted + '  ';
    let selection;
    input.setSelectionRange = (start, end) => { selection = [start, end]; };
    const panel = f.element('details','analysisPreview'); panel.open = true;
    const checkbox = f.element('input','analysisArchitectureFragments'); checkbox.checked = true;
    for (const id of ['Status','Results','Tree','Associations','Relationships','Fragments','Source','Retry','Components'])
        f.element('div','analysisPreview' + id);
    const data = {method:'CATALOGUE_LEXICAL',catalogueRevision:'catalogue',semanticRevision:4,associations:[],nodes:[
        {code:'CR-1065',taxonomyRoot:'CR',nameEn:'Workflow',architectureCandidate:true,retrievalProvenance:'ARCHITECTURE_FRAGMENT'}
    ], architectureFragments:[{id:'ARCHIVE_TRANSFER',version:'c3-fragments-v3',status:'INCOMPLETE',roles:[],candidates:[]},
        {id:'APPLICATION_DECISION',version:'c3-fragments-v2',status:'SUGGESTED',roles:[{id:'review',required:true,finding:'PRESENT',
        evidence:{start:offset,end:offset + quotation.length,exactText:quotation}}],candidates:[{code:'CR-1065',role:'review'}]},
        {id:'DATA_CATALOGUE',version:'c3-fragments-v3',status:'SUGGESTED',roles:[],candidates:[{code:'IP-1158',role:'metadata',catalogueState:'draft'}],
            references:[{role:'metadata',title:'DCAT',edition:'3',locator:'§ 6',url:'https://www.w3.org/TR/vocab-dcat-3/',
                statementDe:'Ein Datensatz kann mehrere Distributionen haben.',statementEn:'A dataset can have multiple distributions.'}],
            checks:[{de:'Katalog nach Titel durchsuchen.',en:'Search the catalogue by title.'}],
            questions:[{de:'Welche Metadaten sind verpflichtend?',en:'Which metadata are mandatory?'}]},
        {id:'PROCUREMENT_AWARD',version:'c3-fragments-v3',status:'PROFILE_SUPPRESSED',roles:[],candidates:[]},
        {id:'RESOURCE_BOOKING',version:'c3-fragments-v2',status:'EXCLUDED',roles:[],candidates:[]},
        {id:'SERVICE_RECOVERY',version:'c3-fragments-v5',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'BACKGROUND_JOB',version:'c3-fragments-v5',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'ARCHIVE_TRANSFER',version:'c3-fragments-v5',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'CONTINUITY_ACCESS',version:'c3-fragments-v6',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'BACKGROUND_JOB',version:'c3-fragments-v6',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'ARCHIVE_TRANSFER',version:'c3-fragments-v6',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'PROTECTED_COLLABORATION',version:'c3-fragments-v7',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'CONTINUITY_ACCESS',version:'c3-fragments-v4',status:'SUGGESTED',roles:[],candidates:[]},
        {id:'WAITLIST_OFFER',version:'c3-administrative-fragments-v1',status:'SUGGESTED',roles:[],candidates:[]}]};
    const evidence = {start:offset,end:offset+quotation.length,exactText:quotation};
    data.organizationBlocks=[{title:'<local>',version:'3',targetOrgId:'city',ruleOrgId:'region',policy:'REQUIRE',
        evidence,elements:[{code:'CR-1065',title:'Workflow'}],relations:[{sourceCode:'UA-1',type:'USES',targetCode:'CR-1065'}]}];
    data.functionalPreview={steps:[{id:'S1',action:'Produce',source:evidence},{id:'S2',action:'Receive',source:evidence}],
        transfers:[{fromStep:'S1',toStep:'S2',state:'sent'}]};
    const window = {location:{hash:'#analyze'}, TaxonomyI18n:{t:key=>key,resolveUrl:path=>'/tenant' + path},
        TaxonomyRoleSurface:{ready:Promise.resolve(),getContext:()=>({analysisExecutionAllowed:true})},
        TaxonomyAnalysisScope:{read:()=>({taxonomyRoots:['CR'],architectureFragments:checkbox.checked})},
        TaxonomyArchitectureWorkflow:{getScope:()=>({repositoryId:'repo',workspaceId:'desk',branch:'draft'})},
        TaxonomyArchitectureWorkspace:{ready:async()=>true},
        TaxonomyArchitectureLifecycle:{ready:async()=>({}),selectedAnalysisModel:()=>({expectedSemanticRevision:4})},
        AnalysisApi:{preview:async payload=>{sent.push(payload);return data;}}};
    runAnalysisModules(previewScripts, {window,document:f.document,AbortController,URLSearchParams, Date:{now:()=>now+=500},
        setTimeout:fn=>(timers.set(++sequence,fn),sequence),clearTimeout:key=>timers.delete(key)});
    await panel.fire('toggle');
    for (const fn of timers.values()) fn();
    timers.clear(); await tick(); await tick();
    assert.equal(sent[0].architectureFragments,true);
    const region = f.document.getElementById('analysisPreviewFragments');
    assert.equal(region.hidden,false);
    const headings = region.querySelectorAll('summary').map(n => n.textContent);
    assert.match(headings[0], /APPLICATION_DECISION.*SUGGESTED/);
    assert.match(headings[1], /DATA_CATALOGUE.*SUGGESTED/);
    assert.ok(headings.includes('<local> · 3'));
    assert.ok(headings.includes('analysis.preview.fragments.workflow'));
    assert.ok(region.querySelectorAll('li').some(n => n.textContent === 'UA-1 → USES → CR-1065'));
    assert.ok(region.querySelectorAll('div').some(n => n.textContent === 'sent → Receive'));
    const downloads = f.all.filter(n => n.tagName === 'a' && n.download);
    assert.equal(downloads.length, 9, 'Downloads require a suggested match and a shipped model for that edition');
    assert.equal(downloads[1].href, '/tenant/architecture-fragments/c3-fragments-v3/DATA_CATALOGUE.xml');
    assert.equal(downloads[2].href, '/tenant/architecture-fragments/c3-fragments-v5/SERVICE_RECOVERY.xml');
    assert.equal(downloads[3].href, '/tenant/architecture-fragments/c3-fragments-v4/BACKGROUND_JOB.xml');
    assert.equal(downloads[4].href, '/tenant/architecture-fragments/c3-fragments-v3/ARCHIVE_TRANSFER.xml');
    assert.equal(downloads[5].href, '/tenant/architecture-fragments/c3-fragments-v5/CONTINUITY_ACCESS.xml');
    assert.equal(downloads[6].href, '/tenant/architecture-fragments/c3-fragments-v4/BACKGROUND_JOB.xml');
    assert.equal(downloads[7].href, '/tenant/architecture-fragments/c3-fragments-v3/ARCHIVE_TRANSFER.xml');
    assert.equal(downloads[8].href, '/tenant/architecture-fragments/c3-fragments-v5/PROTECTED_COLLABORATION.xml');
    const sources = region.querySelectorAll('a').filter(a => a.href === 'https://www.w3.org/TR/vocab-dcat-3/');
    assert.equal(sources.length,1);
    assert.match(sources[0].textContent,/DCAT · 3 · § 6/);
    assert.ok(region.querySelectorAll('li').some(item => item.textContent.includes('Ein Datensatz kann mehrere Distributionen haben.')));
    assert.ok(region.querySelectorAll('li').some(item => item.textContent.includes('IP-1158 · analysis.preview.fragments.catalogueState.draft')));
    assert.ok(region.querySelectorAll('li').some(item => item.textContent === 'Katalog nach Titel durchsuchen.'));
    assert.ok(region.querySelectorAll('li').some(item => item.textContent === 'Welche Metadaten sind verpflichtend?'));
    const reference = downloads[0];
    assert.equal(reference.download, 'APPLICATION_DECISION.xml');
    assert.equal(reference.href, '/tenant/architecture-fragments/c3-fragments-v2/APPLICATION_DECISION.xml');
    assert.ok(f.all.some(n=>n.tagName==='q' && n.textContent===quotation && n.innerHTML===''));
    assert.ok(f.all.some(n => n.tagName === 'li' && n.textContent.endsWith('Workflow (CR-1065)')));
    const jump = f.all.find(n => n.tagName === 'button' && n.textContent.endsWith('fragments.showSource'));
    await jump.fire('click');
    assert.equal(f.document.activeElement, input);
    assert.deepEqual(selection, [offset + 2, offset + quotation.length + 2]);
    assert.equal(input.value.slice(...selection), quotation);
    input.value = '📎 ' + submitted;
    selection = null;
    await jump.fire('click');
    assert.equal(selection, null);
    assert.match(f.document.getElementById('analysisPreviewStatus').textContent, /fragments.sourceChanged/);
    const card = f.all.find(n=>n.tagName==='li' && n.dataset.code==='CR-1065');
    assert.match(card.children[1].textContent,/fragments.origin/);
    checkbox.checked=false;
    await f.document.fire('taxonomy:analysis-selection-changed');
    for (const fn of timers.values()) fn();
    timers.clear(); await tick(); await tick();
    assert.equal(sent.at(-1).architectureFragments,undefined);
    assert.equal(region.hidden,true);
});

test('prepared hypothesis import cannot follow a project switch while workspace readiness is pending', async()=>{
    const f=dom(), timers=new Map(), posted=[], ready=deferred();let timerId=0, waitForReady=false;
    let scope={repositoryId:'original-project',workspaceId:'original-workspace',branch:'draft'};
    const input=f.element('textarea','businessText');input.value='Transfer records';
    const panel=f.element('details','analysisPreview');panel.open=true;
    for(const id of ['Status','Results','Tree','Associations','Relationships','PreparedRelationships','Source','Retry','Components'])
        f.element('div','analysisPreview'+id);
    const hypothesis={id:'hypothesis-1',preparationId:'original-preparation',catalogueRevision:'catalogue',
        sourceCode:'UA-1',targetCode:'CR-1',relationType:'USES',rationale:'Authentication',conditions:[],evidence:[]};
    const data={method:'CATALOGUE_LEXICAL',catalogueRevision:'catalogue',semanticRevision:4,nodes:[
        {code:'UA-1',taxonomyRoot:'UA',score:80,nameEn:'Records',architectureCandidate:true},
        {code:'CR-1',taxonomyRoot:'CR',score:null,nameEn:'Authentication',architectureCandidate:true,retrievalProvenance:'PREPARED_RELATION'}
    ],associations:[],relationships:[],preparedFocus:{preparationId:'newer-preparation',catalogueRevision:'catalogue',complete:false,hypotheses:[hypothesis]}};
    const window={location:{hash:'#analyze',href:'https://example.test/#analyze',search:''},
        TaxonomyI18n:{t:(key,...args)=>[key,...args].join(' ')},
        TaxonomyRoleSurface:{ready:Promise.resolve(),getContext:()=>({analysisExecutionAllowed:true,architectureMutationAllowed:true})},
        TaxonomyAnalysisScope:{read:()=>({taxonomyRoots:['UA','CR']})},
        TaxonomyArchitectureWorkflow:{getScope:()=>scope},
        TaxonomyArchitectureWorkspace:{ready:()=>waitForReady?ready.promise:Promise.resolve(true)},
        TaxonomyArchitectureLifecycle:{ready:async()=>({}),selectedAnalysisModel:()=>({expectedSemanticRevision:4})},
        AnalysisApi:{preparePreview:async()=>null,preview:async()=>data},
        fetch:async(url,init)=>{
            if(init.method==='POST')posted.push(url);
            return new Response(JSON.stringify({id:5}),{status:200,headers:{'Content-Type':'application/json'}});
        }};
    const context=canonicalFixture.install({window,document:f.document,
        setTimeout:fn=>(timers.set(++timerId,fn),timerId),clearTimeout:id=>timers.delete(id)},['api/proposals-api.js']);
    runAnalysisModules(previewScripts, context);
    await panel.fire('toggle');for(const fn of [...timers.values()])fn();timers.clear();await tick();await tick();
    waitForReady=true;
    const button=f.all.find(n=>n.tagName==='button' && n.dataset.preparedHypothesis==='hypothesis-1');
    const importing=button.click();await tick();
    scope={repositoryId:'different-project',workspaceId:'different-workspace',branch:'draft'};
    await f.document.fire('taxonomy:repository-context-changed');ready.resolve(true);await importing;
    assert.deepEqual(posted,[],'Changing the destination must cancel import before the canonical transport admits a POST');
});

function cataloguePreparationFixture(api) {
    const f=dom();
    for(const id of ['Panel','Status','Summary','Counts','Provider','SourceRoots','PerSource','Budget','Start','Resume','Stop','Refresh',
        'Findings','Outcome','FindingsStatus','FindingsResults','FindingsMore'])
        f.element(['Start','Resume','Stop','Refresh'].includes(id)?'button':id==='Panel'?'details':'div','cataloguePreparation'+id);
    f.element('input','cataloguePreparationUntilComplete');
    const el=id=>f.document.getElementById('cataloguePreparation'+id);
    el('Budget').value='2'; el('PerSource').value='4'; el('SourceRoots').value=''; el('Provider').value='CUSTOM_OPENAI';
    el('Outcome').value='SOURCE_CONFLICT';
    const account={administrator:true};
    const window={TaxonomyI18n:{t:(key,...values)=>[key,...values].join(' ')},
        TaxonomyRoleSurface:{ready:Promise.resolve(),getContext:()=>account},TaxonomyCatalogueRelationsApi:api};
    vm.runInNewContext(source('core/catalogue-relation-preparation.js'),{window,document:f.document,AbortController});
    return {...f,el,window,account};
}

test('catalogue release and saved progress survive workspace initialization during the first admin read', async () => {
    const calls = [];
    const window = {TaxonomyApiClient:{request:(path, init, options) => calls.push({path,init,options})}};
    vm.runInNewContext(source('api/catalogue-relations-api.js'), {window,URLSearchParams});
    const api = window.TaxonomyCatalogueRelationsApi;
    await Promise.all([api.release(), api.latest(), api.read('sample'), api.outcomes('sample','SUPPORTED',0)]);
    assert.equal(calls.length, 4);
    for (const {options} of calls) {
        assert.equal(options.workspaceScoped, false);
        assert.equal(options.contextSensitive, false);
    }
});

test('catalogue release refresh shows the five standard plan counts and removes a stale plan download', async () => {
    const coverage = {catalogueNodes:100, nodesWithSourceReference:68, businessProcesses:25,
        processesWithSourceReference:22, processesWithPublicationEvidence:7, publishedRelations:88,
        relationsWithPublicationEvidence:18, nispMatches:4};
    let release = {...coverage, standardPlan:{perSource:6, total:90, supported:23, insufficient:18, open:49}};
    const f = cataloguePreparationFixture({
        latest:async () => new Response(null, {status:204}),
        release:async () => Response.json(release)
    });
    for (const id of ['ReleaseStatus','ReleaseProcesses','ReleaseRelations','StandardPlan','FitSmSummary'])
        f.element('p','cataloguePreparation' + id);
    for (const id of ['PlanIndex','ReleaseIndex','ReviewIndex','FitSmIndex'])
        f.element('a','cataloguePreparation' + id).hidden = true;
    const page = readFileSync(path.join(resources, 'templates/index.html'), 'utf8');
    const planAnchor = page.match(/<a\b[^>]*\bid="cataloguePreparationPlanIndex"[^>]*>/)?.[0];
    assert.ok(planAnchor, 'The template contains the plan download anchor');
    assert.match(planAnchor, /th:href="@\{\/api\/admin\/catalogue-relations\/preparations\/release\/plan\}"/);
    assert.match(planAnchor, /\sdownload\b/);

    await f.el('Refresh').click();
    assert.equal(f.el('StandardPlan').textContent, 'catalogue.preparation.standardPlan 6 90 23 18 49');
    assert.equal(f.el('PlanIndex').hidden, false);

    release = coverage;
    await f.el('Refresh').click();
    assert.equal(f.el('StandardPlan').textContent, '');
    assert.equal(f.el('PlanIndex').hidden, true);
    assert.equal(f.el('ReleaseIndex').hidden, false, 'The rest of the release remains available');
});

test('catalogue preparation honors the explicit request budget and resumes the same preparation', async()=>{
    let advances=0, starts=0;
    const state=()=>({id:'preparation-1',catalogueRevision:'catalogue',providerId:'CUSTOM_OPENAI',status:'READY',
        totalPairs:20,completedPairs:advances*2,reusedPairs:0,logicalRequests:advances,outcomeCounts:{SUPPORTED:advances}});
    const response=()=>({ok:true,status:200,json:async()=>state()});
    const f=cataloguePreparationFixture({latest:async()=>response(),read:async()=>response(),
        create:async()=>{starts++;return response();},advance:async()=>{advances++;return response();}});
    await f.el('Start').click();
    assert.equal(starts,1);assert.equal(advances,2);
    assert.equal(f.el('Resume').disabled,false);
    assert.match(f.el('Status').textContent,/budgetReached/);
    assert.match(f.el('Summary').textContent,/4.*20/);
    f.el('Budget').value='1';await f.el('Resume').click();
    assert.equal(starts,1);assert.equal(advances,3,'Resume must advance the retained preparation');
});

test('catalogue preparation runs through completion past ten requests when explicitly selected', async () => {
    let advances = 0;
    const total = 13;
    const response = () => Response.json({id:'complete-plan', totalPairs:total, completedPairs:advances,
        logicalRequests:advances, status:advances === total ? 'COMPLETE' : 'READY'});
    const f = cataloguePreparationFixture({create:async () => response(), advance:async () => {
        advances++;
        if (advances > total) throw new Error('Already complete');
        return response();
    }});
    f.el('Budget').value = '10';
    f.el('UntilComplete').checked = true;
    await f.el('UntilComplete').fire('change');
    assert.equal(f.el('Budget').disabled, true);
    await f.el('Start').click();
    assert.equal(advances, total);
    assert.equal(f.el('Status').textContent, 'catalogue.preparation.complete');
    assert.equal(f.el('Resume').disabled, true);
});

test('unbounded catalogue preparation stops on a READY response without new completed pairs', async () => {
    let advances = 0;
    const response = () => Response.json({id:'stalled-plan', status:'READY', totalPairs:50,
        completedPairs:3, logicalRequests:5 + advances});
    const f = cataloguePreparationFixture({create:async () => response(), advance:async () => {
        advances++;
        if (advances > 1) throw new Error('Unexpected retry of a stalled batch');
        return response();
    }});
    f.el('Budget').value = '10';
    f.el('UntilComplete').checked = true;
    await f.el('Start').click();
    assert.equal(advances, 1, 'A higher request count alone is not progress');
    assert.equal(f.el('Status').textContent, 'catalogue.preparation.noProgress');
    assert.equal(f.el('Resume').disabled, false);
});

test('catalogue preparation stops after an admitted batch and preserves failed work for retry', async()=>{
    const pending=deferred(); let advances=0;
    const state={id:'preparation-1',catalogueRevision:'catalogue',status:'READY',totalPairs:20,completedPairs:0,logicalRequests:0,outcomeCounts:{}};
    const response=value=>({ok:true,status:200,json:async()=>value});
    const api={latest:async()=>response(state),read:async()=>response(state),create:async()=>response(state),
        advance:()=>{advances++;return pending.promise;}};
    const f=cataloguePreparationFixture(api);
    const running=f.el('Start').click();await tick();
    assert.equal(advances,1);await f.el('Stop').click();
    pending.resolve(response({...state,completedPairs:2,logicalRequests:1}));await running;
    assert.equal(advances,1);assert.match(f.el('Status').textContent,/paused/);
    api.advance=async()=>response({...state,status:'FAILED',completedPairs:2,logicalRequests:2,lastError:'Provider unavailable'});
    await f.el('Resume').click();
    assert.match(f.el('Status').textContent,/failed.*Provider unavailable/);
    assert.equal(f.el('Resume').disabled,false);
    f.account.administrator=false;await f.document.fire('taxonomy:roles-ready');
    assert.equal(f.el('Start').disabled,true);assert.equal(f.el('Resume').disabled,true);
});

test('catalogue source conflict inspection reads saved evidence without submitting model work', async()=>{
    let reads=0, advances=0;
    const state={id:'preparation-1',catalogueRevision:'catalogue',status:'COMPLETE',totalPairs:1,completedPairs:1,logicalRequests:1,
        outcomeCounts:{SOURCE_CONFLICT:1}};
    const f=cataloguePreparationFixture({latest:async()=>({ok:true,status:200,json:async()=>state}),
        advance:async()=>{advances++;throw Error('Inspection must be read-only');},
        outcomes:async(id,outcome,offset)=>{
            assert.equal(id,'preparation-1');assert.equal(outcome,'SOURCE_CONFLICT');assert.equal(offset,0);reads++;
            return {ok:true,json:async()=>[{sourceCode:'IP-1527',targetCode:'BP-1709',outcome:'SOURCE_CONFLICT',
                rationale:'Title and description disagree',conditions:[],evidence:[{code:'IP-1527',field:'descriptionEn',quote:'Sensor station <source>'}]}]};
        }});
    await f.el('Refresh').click();f.el('Findings').open=true;await f.el('Findings').fire('toggle');
    assert.equal(reads,1);assert.equal(advances,0);
    assert.ok(f.all.some(node=>node.textContent==='Title and description disagree'));
    assert.ok(f.all.some(node=>node.textContent==='Sensor station <source>' && node.innerHTML===''));
    assert.equal(f.el('FindingsMore').hidden,true);
});

test('catalogue outcome changes supersede an unfinished read and reset its pagination', async()=>{
    const oldRead=deferred(), newRead=deferred(), reads=[];
    const state={id:'preparation-1',catalogueRevision:'catalogue',status:'COMPLETE',totalPairs:50,completedPairs:50};
    const entry=(outcome,index)=>({sourceCode:'UA-'+index,targetCode:'CR-1',outcome,rationale:outcome,conditions:[],evidence:[]});
    const response=entries=>({ok:true,json:async()=>entries});
    const f=cataloguePreparationFixture({latest:async()=>response(state),outcomes:(id,outcome,offset)=>{
        reads.push([outcome,offset]);
        return reads.length===1?oldRead.promise:reads.length===2?newRead.promise:Promise.resolve(response([]));
    }});
    await f.el('Refresh').click();f.el('Findings').open=true;
    const earlier=f.el('Findings').fire('toggle');await tick();
    f.el('Outcome').value='SUPPORTED';const later=f.el('Outcome').fire('change');await tick();
    assert.deepEqual(reads,[['SOURCE_CONFLICT',0],['SUPPORTED',0]]);
    newRead.resolve(response(Array.from({length:25},(_,i)=>entry('SUPPORTED',i))));await later;
    oldRead.resolve(response([entry('SOURCE_CONFLICT',99)]));await earlier;
    assert.equal(f.el('FindingsResults').children.length,25);
    assert.ok(f.el('FindingsResults').children.every(n=>n.children[0].textContent.includes('SUPPORTED')));
    await f.el('FindingsMore').click();assert.deepEqual(reads[2],['SUPPORTED',25]);
});

test('catalogue preparation does not spend its loop on a batch owned by another worker', async()=>{
    let advances=0;
    const state={id:'preparation-1',status:'RUNNING',totalPairs:20,completedPairs:0,logicalRequests:1};
    const response=()=>({ok:true,status:200,json:async()=>state});
    const f=cataloguePreparationFixture({latest:async()=>response(),advance:async()=>{advances++;return response();}});
    await f.el('Refresh').click();await f.el('Resume').click();
    assert.equal(advances,1,'A retained lease must pause the loop until the user refreshes or retries');
    assert.match(f.el('Status').textContent,/state.RUNNING/);
    assert.doesNotMatch(f.el('Status').textContent,/budgetReached/);
});

test('reopening failed catalogue preparation explains the retained failure', async()=>{
    const state={id:'preparation-1',status:'FAILED',totalPairs:20,completedPairs:0,logicalRequests:1,
        lastError:'PROVIDER_CONFIGURATION_CHANGED'};
    const f=cataloguePreparationFixture({latest:async()=>({ok:true,status:200,json:async()=>state})});
    await f.el('Refresh').click();
    assert.match(f.el('Status').textContent,/failed.*PROVIDER_CONFIGURATION_CHANGED/);
});

test('German catalogue presentation survives nested and restored trees without altering their source evidence', () => {
    let language = 'de-DE';
    const window = {TaxonomyI18n: {getLocale: () => language}};
    vm.runInNewContext(source('core/taxonomy-score-state.js'), {window});
    vm.runInNewContext(source('core/taxonomy-state.js'), {window});
    const original = [{code: 'BP', nameEn: 'Processes', nameDe: 'Prozesse', children: [
        {code: 'BP-1', uuid: 'original-uuid', nameEn: 'Accounting', name: 'Accounting', nameDe: 'Rechnungswesen',
            descriptionEn: 'Accounting rules', descriptionDe: 'Buchungsregeln'},
        {code: 'BP-2', nameEn: 'Legacy item', description: 'Legacy description'}
    ]}];
    window.TaxonomyState.taxonomyData = original;
    let tree = window.TaxonomyState.taxonomyData;
    assert.equal(tree[0].name, 'Prozesse');
    assert.equal(tree[0].children[0].name, 'Rechnungswesen');
    assert.equal(tree[0].children[0].description, 'Buchungsregeln');
    assert.equal(tree[0].children[1].name, 'Legacy item');
    assert.equal(tree[0].children[1].description, 'Legacy description');
    assert.equal(original[0].children[0].name, 'Accounting');
    language = 'en';
    window.TaxonomyState.taxonomyData = tree;
    tree = window.TaxonomyState.taxonomyData;
    assert.equal(tree[0].children[0].name, 'Accounting');
    assert.equal(tree[0].children[0].uuid, 'original-uuid');
});

test('a verified central checkpoint link keeps its source when viewed from a draft under a context path', () => {
    const window = {
        location: new URL('https://taxonomy.example/taxonomy/?repositoryId=repo&workspaceId=private&branch=draft'),
        TaxonomyI18n: {resolveUrl: path => '/taxonomy' + path, getBasePath: () => '/taxonomy', getLocale: () => 'de'}
    };
    vm.runInNewContext(source('shared/architecture-workflow.js'), {window, document: dom().document, URL, URLSearchParams});
    const workflow = window.TaxonomyArchitectureWorkflow;
    const commit = 'a'.repeat(40);
    const url = workflow.checkpointUrl({repositoryId: 'repo', workspaceScopeKey: '__shared__', branch: 'main', commit}, 'CP-1023');
    assert.equal(workflow.scopeUrl(url),
        '/taxonomy/architecture/editor?repositoryId=repo&workspaceId=&workspaceScopeKey=__shared__&branch=main&commit='
        + commit + '&element=CP-1023&lang=de');
    assert.equal(workflow.checkpointUrl({repositoryId: 'repo', workspaceScopeKey: '__shared__', branch: 'main', commit: 'HEAD'}), null);
    const revision = workflow.modelRevisionUrl({repositoryId: 'repo', workspaceScopeKey: 'private',
        branch: 'draft', commit, semanticRevision: 7});
    assert.equal(new URL(revision, window.location).searchParams.get('revision'), '7');
    assert.equal(new URL(revision, window.location).searchParams.has('commit'), false);
});

function dom() {
    const all = [], downloads = [], revoked = [], events = [];
    function element(tag = 'div', id) {
        const classes = new Set(), listeners = new Map();
        const node = {tagName: tag, children: [], attributes: {}, style: {}, dataset: {}, value: '',
            textContent: '', innerHTML: '', disabled: false, checked: false, hidden: false, open: false,
            classList: {add: c => classes.add(c), remove: c => classes.delete(c), contains: c => classes.has(c),
                toggle(c, force) {if (force === undefined ? !classes.has(c) : force) classes.add(c); else classes.delete(c);}},
            setAttribute(k, v) {this.attributes[k] = String(v); if (k === 'id') this.id = v; if (k === 'value') this.value = v;},
            removeAttribute(k) {delete this.attributes[k]; if (k === 'src') this.src = '';},
            getAttribute(k) {return this.attributes[k] || null;},
            append(...children) {children.forEach(child => this.appendChild(child));},
            replaceChildren(...children) {this.children = []; this.innerHTML = ''; this.textContent = ''; this.append(...children);},
            appendChild(child) {this.children.push(child); child.parentElement = this; return child;},
            insertBefore(child, before) {
                if (child.parentElement) child.parentElement.children =
                    child.parentElement.children.filter(item => item !== child);
                const index = this.children.indexOf(before);
                this.children.splice(index < 0 ? this.children.length : index, 0, child);
                child.parentElement = this;
                return child;
            },
            addEventListener(name, fn) {if (!listeners.has(name)) listeners.set(name, []); listeners.get(name).push(fn);},
            fire(name, event = {}) {event.preventDefault ||= () => {event.defaultPrevented = true;}; event.target ||= this; event.currentTarget = this; return Promise.all((listeners.get(name) || []).map(fn => fn.call(this, event)));},
            click() {if (this.tagName === 'a') downloads.push(this); return this.fire('click');},
            focus() {document.activeElement = this;}, scrollIntoView() {},
            showModal() {this.open = true;}, close() {this.open = false; this.fire('close');},
            remove() {this.removed = true; if (this.parentElement) {
                this.parentElement.children = this.parentElement.children.filter(child => child !== this);
                this.parentElement = null;
            }},
            querySelectorAll(selector) {const result = []; const visit = n => {for (const c of n.children) {if (!c.removed && c.tagName === selector) result.push(c); visit(c);}}; visit(this); return result;},
            querySelector(selector) {return this.querySelectorAll(selector)[0] || null;}
        };
        if (tag === 'select') Object.defineProperty(node, 'options', {get() {return this.children;}});
        if (id) node.id = id;
        all.push(node); return node;
    }
    const listeners = new Map();
    const document = {documentElement: {lang: 'de'}, title: '', activeElement: null,
        createElement: element, createTextNode: text => element('text'),
        getElementById: id => all.find(n => n.id === id && !n.removed) || null,
        addEventListener(name, fn) {if (!listeners.has(name)) listeners.set(name, []); listeners.get(name).push(fn);},
        querySelectorAll: () => [], querySelector: () => null,
        dispatchEvent(event) {events.push(event);},
        fire(name, event) {return Promise.all((listeners.get(name) || []).map(fn => fn(event)));}};
    document.body = element('body'); document.head = element('head');
    let sequence = 0;
    const urls = {createObjectURL: () => 'blob:preview-' + (++sequence), revokeObjectURL: url => revoked.push(url)};
    return {document, element, all, downloads, revoked, events, urls};
}

test('a reviewed change set rejects a moved head and saves only after a new preview', async () => {
    const f = dom(), calls = [];
    const root = f.element();
    const ids = Object.fromEntries(['Panel', 'Form', 'Fields', 'Type', 'Id', 'Title', 'Direction', 'Endpoint',
        'Relation', 'Requirement', 'Rationale', 'Availability', 'Preview', 'Review', 'Target', 'Changes',
        'Accept', 'Error', 'Receipt'].map(name => [name, f.element()]));
    root.querySelector = selector => ids[selector.replace('#editorChangeSet', '')];
    ids.Form.reset = () => {};
    const commit = 'a'.repeat(40), movedHead = 'b'.repeat(40), contribution = 'c'.repeat(40);
    const context = {repositoryId: 'registry', workspaceScopeKey: 'office', branch: 'draft', revision: 5, commit};
    const view = {mayEdit: true, document: {context, source: 'WORKSPACE_REVISION', projectionState: 'READY', checkpointRevision: 5},
        model: {elements: [{id: 'existing', title: 'Existing element'}], requirements: [{id: 'req-1', title: 'Requirement'}]},
        schema: {elementTypes: ['Service'], relationTypes: ['SUPPORTS']}};
    const window = {TaxonomyI18n: {resolveUrl: path => path, t: key => key}, async fetch(url, init) {
        const endpoint = new URL(url, 'https://example.test'), request = JSON.parse(init.body);
        const action = endpoint.pathname.split('/').at(-1);
        assert.equal(init.method, 'POST');
        assert.equal(endpoint.pathname, '/api/architecture/editor/change-sets/' + action);
        assert.equal(endpoint.searchParams.get('workspaceId'), 'office');
        assert.equal(init.headers.get('X-Taxonomy-Workspace-Id'), 'office');
        assert.equal(init.headers.get('If-Match'), '"workspace-revision-' + request.context.revision + '"');
        calls.push([action, request]);
        if (action === 'preview') return Response.json({context: request.context,
            fingerprint: 'reviewed-' + request.context.revision, changes: [
                {id: 'element:new-service', after: 'element new-service type Service'},
                {id: 'relation:new-service SUPPORTS existing', after: 'relation new-service SUPPORTS existing'},
                {id: 'mapping:req-1 -> new-service', after: 'mapping req-1 -> new-service'}
            ]});
        if (request.context.commit === commit) {
            return Response.json({code:'CHECKPOINT_CONFLICT', detail:'The branch head moved'}, {status:409});
        }
        return Response.json({context: {...context, revision: 7, commit: contribution}, commitId: contribution});
    }};
    canonicalFixture.install({window,document:f.document},
        ['api/architecture-editor-api.js','architecture-change-set.js']);
    const panel = window.TaxonomyArchitectureChangeSet.create({root, api:window.ArchitectureEditorApi,
        t: (key, ...args) => [key, ...args].join(' '),
        newMetadata: () => ({commandId: 'preview-operation'}),
        lock: () => {},
        report: (error, node) => {node.textContent = error.responseBody.detail;},
        onAccepted: receipt => calls.push(['accepted', receipt.commitId])
    });
    panel.update(view, true);
    ids.Type.value = 'Service';
    ids.Id.value = 'new-service';
    ids.Title.value = 'New service';
    ids.Direction.value = 'out';
    ids.Endpoint.value = 'existing';
    ids.Relation.value = 'SUPPORTS';
    ids.Requirement.value = 'req-1';
    ids.Rationale.value = 'Link the new service to the requirement';
    await ids.Form.fire('submit');
    assert.equal(calls.length, 1);
    assert.equal(calls[0][1].context.commit, commit);
    assert.deepEqual(calls[0][1].relation, {sourceId:'new-service',relationType:'SUPPORTS',targetId:'existing',properties:{}});
    assert.deepEqual(calls[0][1].allocation, {requirementId:'req-1',elementId:'new-service'});
    assert.match(ids.Target.textContent, /draft a{40}/);
    assert.equal(ids.Changes.children.filter(node => node.tagName === 'h3').length, 3);
    await ids.Accept.click();
    assert.deepEqual(calls[1][1], {...calls[0][1], previewFingerprint:'reviewed-5'});
    assert.equal(ids.Review.hidden, true);
    assert.match(ids.Error.textContent, /branch head moved/);
    await ids.Accept.click();
    assert.equal(calls.length, 2);
    panel.update({...view, document: {...view.document, context:{...context, commit:movedHead, revision:6}, checkpointRevision:6}}, true);
    await ids.Form.fire('submit');
    assert.equal(calls[2][1].context.commit, movedHead);
    await ids.Accept.click();
    assert.deepEqual(calls[3][1], {...calls[2][1], previewFingerprint:'reviewed-6'});
    assert.deepEqual(calls[4], ['accepted', contribution]);
    assert.match(ids.Receipt.textContent, /c{40}/);
    assert.equal(ids.Review.hidden, true);
});

function admbwCoverageFixture() {
    const f = dom(), selected = [], window = {};
    vm.runInNewContext(source('architecture-admbw-coverage.js'), {window, document: f.document});
    const t = (key, ...args) => key + (args.length ? ': ' + args.join(' / ') : '');
    const text = node => node.textContent + node.children.map(text).join(' ');
    return {...f, selected, text, render: coverage => window.TaxonomyAdmbwCoverage.render(coverage, t, id => selected.push(id))};
}

test('ADMBw findings route only supported codes and exact objects at the live editable revision', () => {
    const window = {};
    vm.runInNewContext(source('architecture-admbw-coverage.js'), {window});
    const target = window.TaxonomyAdmbwCoverage.findingTarget;
    const view = {mayEdit:true, document:{source:'WORKSPACE_REVISION', projectionState:'READY'},
        model:{elements:[{id:'records'}], requirements:[{id:'records'}]}};
    const issue = {code:'STALE_R7_PLANNING', object:'requirement:records'};
    assert.equal(target(view, issue).panel, 'planning');
    assert.equal(target(view, issue).id, 'records');
    assert.equal(target(view, {code:'CAPABILITY_CATALOGUE_GUID_REQUIRED', object:'element:records'}).field, 'editorAdmbwCatalogueGuid');
    for (const wrong of [{...issue, object:'element:records'}, {...issue, object:'requirement:absent'}, {...issue, code:'NEW_CODE'}])
        assert.equal(target(view, wrong), null);
    assert.equal(target({...view, document:{source:'GIT_CHECKPOINT', projectionState:'HISTORICAL'}}, issue), null);
    assert.equal(target({...view, mayEdit:false}, issue), null);
});

test('the canonical guided transport rejects a late 200 for the previous model stand and recovers the admitted operation by GET', async () => {
    const f = dom(), admitted = deferred(), reply = deferred(), calls = [];
    const operationId = '000c6141-fb93-409c-9d54-781503b49200';
    const scope = {repositoryId:'registry',workspaceScopeKey:'office',branch:'draft',revision:5,commit:'a'.repeat(40)};
    const checkpoint = {state:'CHECKPOINTED',checkpoint:{commitId:'b'.repeat(40)}};
    const window = {location:{pathname:'/architecture/editor'}, TaxonomyI18n:{t:key=>key,resolveUrl:p=>p},
        fetch:async (url,init) => {
            const path = new URL(url,'http://localhost').pathname;
            calls.push([init.method,path]);
            if (path.endsWith('/accept')) { admitted.resolve(); await reply.promise; return Response.json(checkpoint); }
            assert.ok(path.endsWith('/operations/' + operationId));
            return Response.json({publication:checkpoint});
        }};
    const document = f.document;
    document.dispatchEvent = event => { document.fire(event.type,event); return true; };
    const context = canonicalFixture.install({window,document,URL,URLSearchParams,FormData,Blob,CustomEvent},
        ['api/architecture-editor-api.js','shared/application-chrome.js']);
    const publish = revision => window.TaxonomyAppChrome.updateContext({architecture:{...scope,revision,
        modelStand:'Revision ' + revision},editable:revision === 5,source:null},'working');
    publish(5);
    const outcome = window.ArchitectureEditorApi.acceptAdmbwPreparation({context:scope,metadata:{commandId:operationId}},
        new File(['fixture basis'],'example.qea')).then(() => null, error => error);
    await admitted.promise;
    publish(2);
    reply.resolve();
    const error = await outcome;
    assert.equal(error?.code,'ABORTED');
    assert.equal(error.status,0);
    assert.equal(context.window.TaxonomyAppChrome.getContext().architecture.revision,2);
    publish(5);
    const recovered = await window.ArchitectureEditorApi.recoverAdmbw(scope,operationId,false);
    assert.deepEqual(recovered.publication,checkpoint);
    assert.deepEqual(calls,[['POST','/api/architecture/editor/admbw/accept'],['GET','/api/architecture/editor/admbw/operations/'+operationId]]);
});

test('reloaded guided delivery consults the original scoped receipt and requires its file to pass preflight', async () => {
    const f = dom(), widgets = new Map(), window = {};
    const context = {repositoryId:'portfolio',workspaceScopeKey:'office',branch:'draft',actor:'owner',revision:4,commit:'a'.repeat(40)};
    const operationId = 'b1b52cb3-fde4-4087-9ae4-888a2da793c2', commit = 'b'.repeat(40);
    const prefix = 'taxonomy.admbw.delivery.' + JSON.stringify(['portfolio','office','office','draft','owner']);
    const storage = new Map([[prefix,operationId]]);
    const root = {querySelector(selector) {
        const id = selector.slice(1);
        if (!widgets.has(id)) {
            const item = f.element('div', id);
            item.reset = () => {}; item.setCustomValidity = () => {};
            item.add = child => item.append(child);
            widgets.set(id,item);
        }
        return widgets.get(id);
    }};
    const lookup = deferred(), calls = [], messages = [];
    const api = {recoverAdmbw(c,id,resume) { calls.push([c.workspaceScopeKey,id,resume]); return lookup.promise; },
        admbwUrl(c) {return '/assessment/' + c.commit;},
        async preflightAdmbw(c, project, viewId, rootGuid, file) {
            assert.deepEqual([c.commit,project,viewId,rootGuid],[commit,'REG','delivery','root']);
            if (file.name === 'different') throw new Error('Basis hash differs');
            return {commit,coverage:'PARTIAL'};
        }};
    vm.runInNewContext(source('architecture-admbw-coverage.js'), {window, document:f.document});
    vm.runInNewContext(source('architecture-admbw-preparation.js'), {window, document:f.document,
        sessionStorage:{getItem:key=>storage.get(key)}, Option:class {}, AbortController});
    const panel = window.TaxonomyAdmbwPreparation.create({root, api, t:k=>k, report:error=>messages.push(error.message)});
    const view = {mayEdit:true, document:{context,source:'WORKSPACE_REVISION',projectionState:'READY'},
        model:{elements:[],requirements:[]}};
    panel.update(view,true);
    assert.deepEqual(calls,[['office',operationId,false]]);
    const other = {...view,document:{...view.document,context:{...context,workspaceScopeKey:'other'}}};
    panel.update(other,true);
    const clean = {status:'REVIEW_REQUIRED',issues:[],requiredReviews:[]};
    lookup.resolve({delivery:{viewId:'delivery',rootPackageGuid:'root',projectCode:'REG',basisSha256:'7'.repeat(64)},
        publication:{state:'CHECKPOINTED',context:{...context,revision:5,commit},checkpoint:{commitId:commit}},
        assessment:{coverage:{status:'PARTIAL'},capabilityToService:clean,requirementDerivation:clean},qeaIssues:[]});
    await tick();
    assert.equal(widgets.get('prepAssessment').hidden,true);
    panel.update(view,true);
    assert.equal(widgets.get('prepAssessment').href,'/assessment/' + commit);
    assert.equal(widgets.get('prepDownload').disabled,true);
    const input = widgets.get('prepDeliveryBasis');
    input.files = [{name:'different'}]; await input.fire('change'); await widgets.get('prepPreflight').fire('click');
    assert.deepEqual(messages,['Basis hash differs']);
    assert.equal(widgets.get('prepDownload').disabled,true);
    input.files = [{name:'reviewed'}]; await input.fire('change'); await widgets.get('prepPreflight').fire('click');
    assert.equal(widgets.get('prepDownload').disabled,false);
    panel.update({...view,mayEdit:false,document:{...view.document,projectionState:'HISTORICAL'}},true);
    assert.equal(widgets.get('editorAdmbwPreparation').hidden,true);
    assert.equal(calls.length,1);
});

test('R7 excerpt guidance resolves through the English and German editor messages', () => {
    const window = {};
    vm.runInNewContext(source('architecture-admbw-coverage.js'), {window});
    const key = 'editor.admbw.guidance.constraintExcerpt';
    const message = suffix => readFileSync(path.join(resources, `i18n/messages_architecture_editor${suffix}.properties`), 'utf8')
        .split(/\r?\n/).find(line => line.startsWith(key + '=')).slice(key.length + 1);
    const english = message(''), german = message('_de');

    assert.match(english, /supports the entire requirement/);
    assert.match(german, /gesamte Anforderung/);
    assert.equal(window.TaxonomyAdmbwCoverage.message(english, lookup => lookup === key ? german : lookup), german);
});

test('ADMBw service type evidence only applies to the inspected revision, root and selected service', () => {
    const window = {};
    vm.runInNewContext(source('architecture-admbw-coverage.js'), {window});
    const message = window.TaxonomyAdmbwCoverage.serviceTypeEvidence;
    const basis = {revision:7, serviceTypeEvidence:[{serviceId:'CR-1', specification:{
        rootGuid:'model-root', name:'Records service', packagePath:['Model', 'Services'], guid:'{EA-identity}'
    }}]};
    const translate = (key, ...values) => [key, ...values].join(' | ');

    assert.equal(message(basis, 7, 'model-root', 'CR-1', translate),
        'editor.admbw.guidance.serviceTypeEvidence | Records service | Model / Services | {EA-identity}');
    assert.equal(message(basis, 8, 'model-root', 'CR-1', translate), '');
    assert.equal(message(basis, 7, 'other-root', 'CR-1', translate), '');
    assert.equal(message(basis, 7, 'model-root', 'CR-2', translate), '');
});

test('snapshot workbench distinguishes unrecorded relevance from a recorded zero', () => {
    const f = dom();
    const t = (key, ...args) => key === 'workbench.ui.unrecorded' ? 'Not recorded' : [key, ...args].join(' ');
    const window = {TaxonomyArchitectureDiagram: {
        taxonomyPalette: () => ({layer: () => '#eee'}), readableTextColor: () => '#111',
        rgba: () => '#eee', wrapLabel: label => [label]
    }};
    vm.runInNewContext(source('architecture-workbench.js'), {window, document: f.document});
    const base = {label: 'Saved element', type: 'Capabilities', relevance: 0, depth: 0};
    const scene = window.TaxonomyArchitectureSnapshot.prepareScene({scene: {nodes: [
        {...base, id: 'missing', missingMeasurements: {relevance: true, depth: true}},
        {...base, id: 'recorded'}
    ], edges: []}}, t);
    const [missing, recorded] = scene.nodes;
    assert.equal(missing.score, 'Not recorded');
    assert.match(missing.ariaLabel, /Not recorded/);
    assert.match(missing.tooltip, /Not recorded/);
    assert.equal(recorded.score, '0%');
    assert.match(recorded.ariaLabel, /0%/);
    assert.match(recorded.tooltip, /0%/);
});

test('snapshot workbench shows unrecorded relationship relevance and retains genuine scores', () => {
    const {document} = dom();
    const window = {TaxonomyArchitectureDiagram: {taxonomyPalette: () => ({relation: () => '#999'})}};
    vm.runInNewContext(source('architecture-workbench.js'), {window, document});
    const edge = {sourceId: 'CP-1', targetId: 'CR-1', relationType: 'REALIZED_BY', relevance: 0};
    const edges = [{...edge, id: 'candidate', metadata: {relevanceUnrecorded: true}},
        {...edge, id: 'recorded'}, {...edge, id: 'positive', relevance: 0.48}];
    const t = key => key === 'workbench.ui.unrecorded' ? 'Not recorded' : key;
    const scene = window.TaxonomyArchitectureSnapshot.prepareScene({scene: {nodes: [], edges}}, t);
    assert.deepEqual(Array.from(scene.edges, item => [item.id, item.score]), [
        ['candidate', 'Not recorded'], ['recorded', '0%'], ['positive', '48%']]);
});

function verificationWorkbench(historicalResponse = null) {
    const f = dom(), posts = [], manifestDownloads = [];
    f.element('section', 'architectureWorkspace');
    const root = f.element('section', 'architectureSnapshotSource');
    root.querySelector = selector => f.document.getElementById(selector.slice(1));
    for (const id of ['architectureWorkbench', 'architectureCanvasShell', 'architectureCanvas', 'architectureStatus',
        'architectureAlert', 'architectureDetails', 'detailHint', 'architectureSearch', 'clearArchitectureSearch',
        'showArchitectureContext', 'architectureOverview', 'architectureFocus', 'fitArchitecture', 'zoomArchitectureIn',
        'zoomArchitectureOut', 'fullscreenArchitecture', 'architectureTitle', 'architectureProvenance', 'requirementText',
        'architectureWarnings', 'architectureWarningsSection', 'externalVerificationPanel', 'externalVerificationFields',
        'externalVerificationStatus', 'sourceCoverageCheckpoint', 'sourceCoverageControls', 'snapshotCoverageHome',
        'snapshotVerificationHome', 'snapshotEmptyState', 'snapshotEmptyEvidence', 'snapshotEmptyRequirement',
        'snapshotEmptyOutcome', 'downloadSourceCoverage', 'downloadArchitectureSvg']) f.element('div', id);
    f.element('select', 'architectureLayer').append(f.element('option'));
    const form = f.element('form', 'externalVerificationForm');
    form.reset = () => { form.values = {}; };
    form.reportValidity = () => true;
    const panel = f.document.getElementById('externalVerificationPanel');
    const fields = f.document.getElementById('externalVerificationFields');
    const status = f.document.getElementById('externalVerificationStatus');
    const exportCheckpoint = f.document.getElementById('sourceCoverageCheckpoint');
    const coverageHome = f.document.getElementById('snapshotCoverageHome');
    coverageHome.append(f.document.getElementById('sourceCoverageControls'));
    f.document.getElementById('snapshotVerificationHome').append(panel);
    exportCheckpoint.reportValidity = () => true;
    f.document.querySelector = selector => selector === 'meta[name="_csrf"]' ? {content: 'csrf-fixture'}
        : selector === 'meta[name="_csrf_header"]' ? {content: 'X-CSRF-TOKEN'} : null;

    let mayRecord = false;
    const window = {
        TaxonomyI18n: {t: key => key, ready: async () => {}, getBasePath: () => '/tenant',
            resolveUrl: target => target.startsWith('/tenant/') ? target : '/tenant' + target},
        TaxonomyRoleSurface: {canMutateArchitecture: () => mayRecord},
        setTimeout: fn => fn(),
        TaxonomyArchitectureDiagram: {taxonomyPalette: () => ({}), create: () => ({render() {}, fit() {},
            getState: () => ({}), destroy() {}, captureSession: () => ({state: {}})})},
        fetch(url, init) {
            const target = new URL(url, 'https://example.test');
            if (init.method === 'POST') {
                const gate = deferred();
                posts.push({target, init, ...gate});
                return gate.promise;
            }
            if (target.pathname.endsWith('.source-coverage.json')) {
                manifestDownloads.push({target, init});
                return Response.json({}, {headers: {'Content-Disposition': 'attachment; filename="source-coverage.json"'}});
            }
            if (historicalResponse) return historicalResponse(target);
            return Response.json({projectId: 42, snapshotId: target.pathname.split('/').at(-1),
                workspaceId: target.searchParams.get('workspaceId'), branchName: target.searchParams.get('branch'),
                exportProvenance: {repositoryId: target.searchParams.get('repositoryId')},
                scene: {title: 'Retained test snapshot', nodes: [], edges: []}});
        }
    };
    const context = canonicalFixture.install({window, document: f.document, URL: f.urls}, ['api/architecture-workbench-api.js']);
    context.ArchitectureWorkbenchApi = window.ArchitectureWorkbenchApi;
    context.FormData = class { constructor(form) { this.values = form.values; } get(name) { return this.values[name]; } };
    vm.runInContext(source('architecture-workbench.js'), context);
    const snapshot = window.TaxonomyArchitectureSnapshot.mount(root);
    vm.runInContext(source('architecture-workbench-export.js'), context);
    return {...f, snapshot, panel, form, fields, status, exportCheckpoint, posts, manifestDownloads,
        authorize() { mayRecord = true; return f.document.fire('taxonomy:roles-ready'); }};
}

test('snapshot workbench records verification once against the pinned source and ignores a late reply after switching', async () => {
    const {snapshot, panel, form, fields, status, exportCheckpoint, posts, authorize} = verificationWorkbench();
    const first = {projectId: 42, snapshotId: 'snapshot-A', repositoryId: 'repo-A', workspaceId: 'desk-A',
        workspaceScopeKey: 'desk-A', branch: 'review/warnings'};
    const second = {...first, snapshotId: 'snapshot-B', repositoryId: 'repo-B', workspaceId: 'desk-B',
        workspaceScopeKey: 'desk-B', branch: 'review/next'};
    assert.equal(await snapshot.activate(first), true);
    assert.equal(panel.hidden, true);
    await authorize();
    assert.equal(panel.hidden, false);

    const evidence = {checkpoint: 'A'.repeat(40), modelId: 'CP-1', outcome: 'PASSED',
        tool: 'Warning simulator', evidenceReference: 'run-42'};
    form.values = {...evidence, evidenceReference: ' run-42 '};
    const firstSubmission = form.fire('submit');
    await form.fire('submit');
    assert.equal(posts.length, 1);
    assert.equal(fields.disabled, true);
    const assertPinnedPost = (post, selected, body) => {
        assert.equal(post.target.pathname, '/tenant/api/projects/42/architecture-workbench/' + selected.snapshotId + '/external-verifications');
        for (const key of ['repositoryId', 'workspaceId', 'workspaceScopeKey', 'branch']) {
            assert.equal(post.target.searchParams.get(key), selected[key]);
        }
        assert.equal(post.init.headers.get('X-Taxonomy-Workspace-Id'), selected.workspaceId);
        assert.equal(post.init.headers.get('X-CSRF-TOKEN'), 'csrf-fixture');
        assert.deepEqual(JSON.parse(post.init.body), body);
    };
    assertPinnedPost(posts[0], first, evidence);

    assert.equal(await snapshot.activate(second), true);
    assert.equal(posts[0].init.signal.aborted, true);
    posts[0].resolve(Response.json({id: 'verification-A'}));
    await firstSubmission;
    assert.equal(exportCheckpoint.value, '');
    assert.equal(status.textContent, '');
    assert.deepEqual(form.values, {});

    form.values = {...evidence, checkpoint: 'B'.repeat(40)};
    const secondSubmission = form.fire('submit');
    assert.equal(posts.length, 2);
    assertPinnedPost(posts[1], second, form.values);
    posts[1].resolve(Response.json({id: 'verification-B'}));
    await secondSubmission;
    assert.equal(exportCheckpoint.value, 'b'.repeat(40));
    assert.equal(status.textContent, 'workbench.verification.saved');
    assert.equal(fields.disabled, false);
});

test('a ready authorized snapshot without a diagram exposes only the pinned evidence actions', async () => {
    const workspace = {repositoryId: 'repo-A', workspaceId: 'desk-A', branch: 'review/warnings'};
    const f = verificationWorkbench(target => {
        const snapshotId = target.pathname.split('/').at(-1);
        if (snapshotId === 'forbidden') return Response.json({detail: 'Forbidden'}, {status: 403});
        return Response.json({code: 'SNAPSHOT_ARCHITECTURE_EMPTY', projectId: 42, requirementId: 7,
            requirementVersionId: 9, snapshotId, snapshotStatus: snapshotId === 'failed' ? 'FAILED' : 'PARTIAL',
            ...workspace, branch: snapshotId === 'wrong-source' ? 'other' : workspace.branch}, {status: 409});
    });
    const find = id => f.document.getElementById(id);
    const source = {projectId: 42, snapshotId: 'empty', workspaceScopeKey: workspace.workspaceId, ...workspace};
    const coverage = find('downloadSourceCoverage');
    const visual = find('downloadArchitectureSvg');
    const emptyHome = find('snapshotEmptyEvidence');
    assert.equal(await f.snapshot.activate(source), true);
    assert.equal(f.panel.hidden, true);
    await f.authorize();
    assert.equal(f.panel.hidden, false);
    assert.equal(f.panel.parentElement, emptyHome);
    assert.equal(find('sourceCoverageControls').parentElement, emptyHome);
    assert.equal(coverage.disabled, false);
    assert.equal(visual.disabled, true);
    assert.equal(f.snapshot.getExportSignal(), null);
    assert.equal(f.snapshot.getSource().requirementVersionId, 9);

    const checkpoint = 'c'.repeat(40);
    f.form.values = {checkpoint, modelId: 'CP-1', outcome: 'PASSED', tool: 'Simulator', evidenceReference: 'run-43'};
    const submission = f.form.fire('submit');
    assert.equal(f.posts.length, 1);
    assert.equal(f.posts[0].target.pathname, '/tenant/api/projects/42/architecture-workbench/empty/external-verifications');
    assert.equal(f.posts[0].init.headers.get('X-Taxonomy-Workspace-Id'), workspace.workspaceId);
    f.posts[0].resolve(Response.json({id: 'verification-empty'}));
    await submission;
    await visual.click();
    await coverage.click();
    assert.equal(f.manifestDownloads.length, 1);
    const download = f.manifestDownloads[0];
    assert.equal(download.target.pathname, '/tenant/api/projects/42/architecture-workbench/empty.source-coverage.json');
    assert.equal(download.target.searchParams.get('checkpoint'), checkpoint);
    for (const [key, value] of Object.entries(workspace)) assert.equal(download.target.searchParams.get(key), value);
    assert.equal(download.init.headers.get('X-Taxonomy-Workspace-Id'), workspace.workspaceId);
    assert.equal(f.downloads[0].download, 'source-coverage.json');

    for (const snapshotId of ['forbidden', 'failed', 'wrong-source']) {
        await f.snapshot.activate({...source, snapshotId});
        assert.equal(f.panel.hidden, true);
        assert.equal(coverage.disabled, true);
        assert.equal(visual.disabled, true);
        assert.equal(f.snapshot.getCoverageSignal(), null);
        await coverage.click();
        await f.form.fire('submit');
    }
    assert.equal(f.posts.length, 1);
    assert.equal(f.manifestDownloads.length, 1);
    assert.equal(find('sourceCoverageControls').parentElement, find('snapshotCoverageHome'));
});

function snapshotLayout() {
    const window = {}, {document} = dom();
    vm.runInNewContext(source('shared/architecture-diagram.js'), {window, document});
    vm.runInNewContext(source('architecture-workbench.js'), {window, document});
    return window.TaxonomyArchitectureSnapshot.layoutScene;
}

function card(id, x, y, layer = 1) {
    return {id, x, y, layer, width: 238, height: 82, type: layer === 1 ? 'BP' : 'CI'};
}

function link(id, source, target) {
    const forward = source.x <= target.x;
    return {id, sourceId: source.id, targetId: target.id, label: 'SUPPORTS',
        sourceX: source.x + (forward ? source.width : 0), sourceY: source.y + source.height / 2,
        targetX: target.x + (forward ? 0 : target.width), targetY: target.y + target.height / 2};
}

function pathSamples(path) {
    const controls = path.match(/-?\d+(?:\.\d+)?/g).map(Number);
    const points = controls.reduce((pairs, value, index) => {
        if (index % 2 === 0) pairs.push([value, controls[index + 1]]);
        return pairs;
    }, []);
    const sample = (position, steps) => Array.from({length: steps + 1}, (_, i) => position(i / steps));
    if (path.includes(' C')) {
        return sample(t => [0, 1].map(axis => (1 - t) ** 3 * points[0][axis]
            + 3 * (1 - t) ** 2 * t * points[1][axis] + 3 * (1 - t) * t ** 2 * points[2][axis]
            + t ** 3 * points[3][axis]), 500);
    }
    return points.slice(1).flatMap((end, i) => {
        const start = points[i], steps = Math.max(1, Math.ceil(Math.hypot(end[0] - start[0], end[1] - start[1])));
        return sample(t => start.map((value, axis) => value + t * (end[axis] - value)), steps);
    });
}

function assertDirectedClearRoute(layout, original) {
    const edge = layout.edges.find(item => item.id === original.id);
    const points = pathSamples(edge.path);
    assert.deepEqual(points[0], [original.sourceX, original.sourceY]);
    assert.deepEqual(points.at(-1), [original.targetX, original.targetY]);
    for (const node of layout.nodes) {
        const inside = ([x, y]) => x > node.x + 0.25 && x < node.x + node.width - 0.25
            && y > node.y + 0.25 && y < node.y + node.height - 0.25;
        assert.ok(!points.some(inside), 'edge crosses ' + node.id);
        assert.ok(!inside([edge.labelX, edge.labelY]), 'label is hidden by ' + node.id);
    }
    const {x, y, width, height} = layout.bounds;
    assert.ok(points.every(point => point[0] >= x && point[0] <= x + width && point[1] >= y && point[1] <= y + height),
        'fit bounds include the route');
    assert.ok(edge.labelX >= x && edge.labelX <= x + width && edge.labelY >= y && edge.labelY <= y + height,
        'fit bounds include the label');
    return edge;
}

test('the retained A1 relation goes around CI-1047 without moving any cards', () => {
    const education = card('BP-2125', 576, 400);
    const intermediate = card('CI-1047', 906, 400, 2);
    const service = card('CI-1151', 1168, 400, 2);
    const nodes = [education, intermediate, service].map(Object.freeze);
    const edge = Object.freeze(link('a1-supports', service, education));
    const layout = snapshotLayout()({nodes, edges: [edge]});
    assert.equal(layout.nodes, nodes);
    assertDirectedClearRoute(layout, edge);
});

test('vertical snapshot links preserve their original ports and pass between cards', () => {
    const source = card('top', 52, 52), intermediate = card('middle', 52, 168), target = card('bottom', 52, 284);
    const edge = link('vertical', source, target);
    assertDirectedClearRoute(snapshotLayout()({nodes: [source, intermediate, target], edges: [edge]}), edge);
});

test('reciprocal and parallel snapshot links remain individually traceable', () => {
    const left = card('left', 52, 168), center = card('center', 314, 168), right = card('right', 576, 168);
    const links = [link('forward', left, right), link('parallel', left, right), link('backward', right, left)];
    const layout = snapshotLayout()({nodes: [left, center, right], edges: links});
    const edges = links.map(edge => assertDirectedClearRoute(layout, edge));
    assert.equal(new Set(edges.map(edge => `${edge.labelX}/${edge.labelY}`)).size, links.length);
    assert.equal(new Set(edges.map(edge => edge.path)).size, links.length);
});

test('crowded parallel snapshot captions stay readable and every directed relation keeps its details', () => {
    const source = card('CI-1151', 1168, 400, 2), target = card('BP-2125', 576, 400);
    const nodes = [source, target, card('CI-1047', 906, 400, 2), card('above', 906, 284, 2)];
    const links = ['SUPPORTS', 'USES', 'DEPENDS_ON'].map((label, index) => {
        const detail = source.id + ' → ' + target.id + ' · ' + label;
        return {...link('parallel-' + index, source, target), label, ariaLabel: detail, tooltip: detail};
    });
    const layout = snapshotLayout()({nodes, edges: links});
    const occupied = [];
    for (const edge of links) {
        const rendered = assertDirectedClearRoute(layout, edge);
        assert.equal(rendered.label, edge.label);
        assert.equal(rendered.ariaLabel, edge.ariaLabel);
        assert.equal(rendered.tooltip, edge.tooltip);
        if (rendered.showLabel === false) continue;
        const halfWidth = edge.label.length * 3 + 3;
        const box = {left: rendered.labelX - halfWidth, right: rendered.labelX + halfWidth,
            top: rendered.labelY - 12, bottom: rendered.labelY + 5};
        assert.ok(occupied.every(other => box.right <= other.left || box.left >= other.right
            || box.bottom <= other.top || box.top >= other.bottom), 'visible relation captions overlap');
        occupied.push(box);
    }
    assert.ok(occupied.length > 0, 'keep a visible caption when space is available');
});

test('an unobstructed snapshot link preserves the existing smooth path', () => {
    const source = card('source', 52, 52), target = card('target', 382, 168, 2);
    const edge = link('clear', source, target);
    const layout = snapshotLayout()({nodes: [source, target], edges: [edge]});
    const routed = assertDirectedClearRoute(layout, edge);
    assert.equal(routed.path, 'M290,93 C332,93 340,209 382,209');
});

test('a self-link leaves and returns to its card with a fitted exterior loop', () => {
    const single = card('single', 52, 52);
    const edge = link('loop', single, single);
    const layout = snapshotLayout()({nodes: [single], edges: [edge]});
    assertDirectedClearRoute(layout, edge);
});

test('ADMBw delivery coverage shows complete source counts and every omitted identity without HTML interpretation', async () => {
    const f = admbwCoverageFixture();
    const report = f.render({status:'PARTIAL', sourceViewId:'capability-view',
        elements:{total:31,represented:5,omitted:26}, relations:{total:2,represented:1,omitted:1},
        requirements:{total:1,represented:1,omitted:0}, mappings:{total:26,represented:0,omitted:26},
        sourceAnalyses:[{viewId:'analysis',snapshotId:'saved-training',status:'PARTIAL'}],
        omissions:[{kind:'ELEMENT',ref:'element:process',name:'<img onerror=alert(1)>',reason:'UNSUPPORTED_ELEMENT_TYPE'},
            {kind:'RELATION',ref:'relation:service SUPPORTS process',name:'',reason:'UNSUPPORTED_RELATION'}]});
    assert.equal(report.dataset.coverageStatus,'PARTIAL');
    const cells=report.querySelectorAll('td').map(cell=>cell.textContent);
    assert.deepEqual(cells,['31','5','26','2','1','1','1','1','0','26','0','26']);
    assert.equal(report.querySelectorAll('li').length,2);
    assert.match(f.text(report),/saved-training/);
    assert.match(f.text(report),/sourceAnalysis: analysis \/ saved-training \/ PARTIAL/);
    assert.match(f.text(report),/element:process/);
    assert.equal(report.querySelectorAll('img').length,0);
    const button=report.querySelector('button');
    await button.click();
    assert.deepEqual(f.selected,['process']);
    assert.ok(report.querySelectorAll('th').some(th=>th.attributes.scope==='col'));
    assert.ok(report.querySelectorAll('th').some(th=>th.attributes.scope==='row'));
});

test('ADMBw delivery coverage does not turn missing coverage into a successful empty export', () => {
    const f=admbwCoverageFixture(), report=f.render(null);
    assert.equal(report.dataset.coverageStatus,'UNRECORDED');
    assert.match(f.text(report),/coverage.unavailable/);
    assert.equal(report.querySelectorAll('table').length,0);
});

test('ADMBw delivery coverage keeps method review separate from full object representation', () => {
    const f=admbwCoverageFixture(), report=f.render({status:'ALL_SOURCE_OBJECTS_REPRESENTED', sourceViewId:null,
        elements:{total:2,represented:2,omitted:0}, relations:{total:1,represented:1,omitted:0},
        requirements:{total:0,represented:0,omitted:0}, mappings:{total:0,represented:0,omitted:0},
        omissions:[],sourceAnalyses:[]});
    assert.match(f.text(report),/coverage.limit/);
    assert.match(f.text(report),/coverage.scopeAll/);
    assert.equal(report.querySelectorAll('details').length,0);
});

function searchFixture() {
    const d = dom(), pending = deferred(); let options;
    for (const id of ['searchInput', 'searchBtn', 'searchClearBtn', 'searchModeSelect', 'searchMaxResults',
        'searchResultsArea', 'analysisSecondaryTools', 'searchPanel']) {
        d.element(id === 'searchModeSelect' ? 'select' : 'div', id);
    }
    const highlights = [{classList: {remove(c) {this.removed = c;}}}];
    d.document.querySelectorAll = () => highlights;
    const window = {};
    vm.runInNewContext(source('shared/taxonomy-search.js'), canonicalFixture.install({window, document: d.document, AbortController,
        TaxonomyI18n: {t: k => k}, TaxonomyUtils: {escapeHtml: String},
        requestAnimationFrame: callback => callback(),
        CustomEvent: class {constructor(type, init) {this.type = type; this.detail = init.detail;}},
        fetch(url, init) {
            if (url === '/api/embedding/status') {
                return Promise.resolve({ok: true, json: async () => ({available: false})});
            }
            options = init;
            return pending.promise;
        }}, ['api/search-api.js']));
    return {...d, window, pending, highlights, signal: () => options?.signal};
}

test('empty search cancels pending work, clears results and cannot revive old results', async () => {
    const f = searchFixture(), area = f.document.getElementById('searchResultsArea');
    f.window.TaxonomySearch.performSearch('old request', 'fulltext', 20);
    f.window.TaxonomySearch.performSearch('', 'fulltext', 20);
    assert.equal(f.signal().aborted, true);
    assert.equal(area.style.display, 'none');
    assert.equal(area.innerHTML, '');
    assert.equal(f.highlights[0].classList.removed, 'search-highlight');
    f.pending.resolve({ok: true, json: async () => []}); await tick();
    assert.equal(area.innerHTML, '');
});

test('initial source hydration preserves in-flight reference catalogue searches', async () => {
    for (const mode of ['fulltext', 'semantic', 'hybrid', 'similar']) {
        const f = searchFixture();
        const area = f.document.getElementById('searchResultsArea');
        if (mode === 'similar') f.window.TaxonomySearch.findSimilar('CP');
        else f.window.TaxonomySearch.performSearch('capability', mode, 10);
        f.window.__TaxonomyAnalysisSessionContext = {runtime: {workspaceId: 'initial-workspace'}};
        f.window.TaxonomyContextBar = {getCurrentContext: () => ({branch: 'draft', commitId: 'initial'})};
        f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: false}});
        f.pending.resolve({ok: true, json: async () => [{code: 'CP', nameEn: 'Capability'}]});
        await tick();
        assert.equal(area.dataset.totalResults, '1', mode);
    }
});

test('a repository selection change still discards a pending catalogue search', async () => {
    const f = searchFixture();
    const area = f.document.getElementById('searchResultsArea');
    f.window.TaxonomySearch.performSearch('capability', 'semantic', 10);
    f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: true}});
    f.pending.resolve({ok: true, json: async () => [{code: 'CP'}]});
    await tick();
    assert.equal(area.style.display, 'none');
    assert.equal(area.innerHTML, '');
});

test('search errors and empty results are announced with translated messages', async () => {
    for (const failed of [true, false]) {
        const f = searchFixture(); f.window.TaxonomySearch.performSearch('query', 'fulltext', 20);
        f.pending.resolve({ok: !failed, status: 500, json: async () => []}); await tick();
        const html = f.document.getElementById('searchResultsArea').innerHTML;
        assert.match(html, failed ? /role="alert"/ : /role="status"/);
        assert.match(html, failed ? /search.failed/ : /search.no.results/);
        assert.doesNotMatch(html, /Search failed \(/);
    }
});

test('the 100-result budget workload fills two complete windows and stops at the final result', async () => {
    const policyPath = path.resolve(__dirname, '../../../../.github/large-result-budget.json');
    const policy = JSON.parse(readFileSync(policyPath, 'utf8'));
    const scenario = policy.scenarios.find(entry => entry.id === 'boundary-100');
    assert.equal(scenario?.resultCount, 100, 'Maven browser budget must run the 100-result boundary');

    const f = searchFixture();
    const area = f.document.getElementById('searchResultsArea');
    const status = f.element('div', 'a11yStatus');
    const next = f.element('button');
    next.dataset.searchResultNav = 'next';
    area.querySelector = selector => selector === '[data-search-result-nav="next"]'
        && area.innerHTML.includes('data-search-result-nav="next"') ? next : null;
    f.document.documentElement.lang = 'en';
    f.document.fire('DOMContentLoaded');

    const positions = () => Array.from(area.innerHTML.matchAll(/aria-posinset="(\d+)" aria-setsize="100"/g),
        match => Number(match[1]));
    const click = (selector, dataset) => area.fire('click', {
        target: {closest: candidate => candidate === selector ? {dataset} : null}
    });
    const select = index => {
        assert.ok(area.innerHTML.includes(`data-result-index="${index}"`));
        return click('.search-result-item[data-result-index]', {resultIndex: String(index)});
    };

    f.window.TaxonomySearch.performSearch('budget-100', 'fulltext', scenario.resultCount);
    const results = Array.from({length: scenario.resultCount}, (_, index) => ({code: `N-${index + 1}`}));
    f.pending.resolve({ok: true, json: async () => results});
    await tick();
    assert.deepEqual(positions(), Array.from({length: 50}, (_, index) => index + 1));
    assert.match(area.innerHTML, /100 results\. Showing 1–50\./);

    await select(49);
    assert.equal(next.disabled, false);
    await click('[data-search-result-nav]', next.dataset);
    assert.deepEqual(positions(), Array.from({length: 50}, (_, index) => index + 51));
    assert.match(area.innerHTML, /100 results\. Showing 51–100\./);
    assert.equal(status.textContent, 'Result 51 of 100.');

    await select(99);
    assert.equal(status.textContent, 'Result 100 of 100.');
    assert.equal(next.disabled, true);
});

test('Find Similar exposes the same local clear control while pending', () => {
    const f = searchFixture(), clear = f.document.getElementById('searchClearBtn');
    clear.hidden = true;
    f.window.TaxonomySearch.findSimilar('CP');
    assert.equal(clear.hidden, false);
    f.window.TaxonomySearch.clearSearch();
    assert.equal(clear.hidden, true); assert.equal(f.signal().aborted, true);
});

async function reportsFixture(basePath = '') {
    const d = dom(), requests = [], sourceReads = [], prints = [], contexts = [], blobs = [];
    for (const id of ['reportsHeading', 'versioningLink',
        'reportOptionsHeading', 'reportScope', 'reportRequirement', 'matrixType', 'previewReport',
        'printReport', 'reportPreviewFrame', 'emptyPreview', 'reportsBusy', 'reportsProject',
        'previewBaseline', 'reportsLive', 'reportsError']) d.element(id.startsWith('reportS') || ['reportRequirement', 'matrixType'].includes(id) ? 'select' : 'div', id);
    const scope = d.document.getElementById('reportScope'); scope.value = 'project';
    scope.append(d.element('option'), d.element('option'));
    d.document.getElementById('matrixType').append(d.element('option'), d.element('option'), d.element('option'));
    const frame = d.document.getElementById('reportPreviewFrame'); frame.contentWindow = {focus() {}, print() {prints.push(frame.src);}};
    frame.contentWindow.location = {get href() {return frame.src;}};
    const header = d.element(); header.append(d.element('h2'));
    frame.parentElement = {previousElementSibling: header};
    const selectors = new Map();
    for (const selector of ['.skip-link', 'label[for="reportScope"]', 'label[for="reportRequirement"]', 'label[for="matrixType"]', '#reportsBusy span']) selectors.set(selector, d.element());
    selectors.set('#reportPreviewFrame', frame);
    d.document.querySelector = selector => selectors.get(selector) || null;
    const buttons = Object.fromEntries(['html', 'docx', 'markdown', 'json', 'csv'].map(format => {
        const button = d.element('button');
        button.dataset.format = format;
        return [format, button];
    }));
    d.document.querySelectorAll = selector => selector === '.report-download' ? Object.values(buttons) : [];
    const recordEvent = d.document.dispatchEvent;
    d.document.dispatchEvent = event => {
        recordEvent(event);
        d.document.fire(event.type, event);
        return true;
    };
    let sourceGeneration = 0;
    const lifecycle = new EventTarget();
    const location = new URL('https://taxonomy.example' + basePath + '/projects/1/reports?lang=de');
    const window = {
        location,
        addEventListener: lifecycle.addEventListener.bind(lifecycle),
        setTimeout: callback => callback(),
        TaxonomyI18n: {getBasePath: () => basePath,
            resolveUrl: path => path.startsWith(basePath + '/') ? path : basePath + path},
        TaxonomyContextBar: {getSelectionGeneration: () => sourceGeneration},
        TaxonomyAppChrome: {updateContext: context => contexts.push(context)},
        TaxonomyArchitectureWorkflow: {getScope: () => sourceGeneration % 2
            ? {repositoryId: 'repo-b', workspaceId: '', workspaceScopeKey: '__shared__', branch: 'main'}
            : {repositoryId: 'repo-a', workspaceId: '__shared__', workspaceScopeKey: '__shared__', branch: 'draft'}}
    };
    const context = canonicalFixture.install({window, document: d.document, location,
        URL: {...d.urls, createObjectURL(blob) {blobs.push(blob); return d.urls.createObjectURL(blob);}},
        fetch(input, options) {
            const url = new URL(input, location);
            const projectPath = basePath + '/api/projects/1';
            if (url.pathname === projectPath) {
                sourceReads.push(url);
                return Response.json({projectKey: sourceGeneration % 2 ? 'P2' : 'P', title: 'Project'});
            }
            if (url.pathname === projectPath + '/requirements') {
                sourceReads.push(url);
                return Response.json([{id: 1, requirementKey: 'A', title: 'Alpha'}, {id: 2, requirementKey: 'B', title: 'Beta'}]);
            }
            assert.ok(url.pathname.startsWith(projectPath + '/reports/'), url.pathname);
            const gate = deferred();
            requests.push({url, options, ...gate});
            return gate.promise;
        }
    }, ['api/portfolio-api.js']);
    vm.runInContext(source('portfolio/portfolio-reports.js'), context);
    await d.document.fire('DOMContentLoaded');
    return {...d, requests, sourceReads, prints, frame, contexts, buttons, blobs,
        switchSource() { sourceGeneration++; },
        pageEvent(type, persisted) {
            lifecycle.dispatchEvent(Object.assign(new Event(type), {persisted}));
            return tick();
        }};
}
const reportResponse = () => new Response('HTML report');

test('a product gap review stays with the source where its evidence was displayed', async () => {
    const f = dom(), loads = [], submissions = [], reviews = [];
    const saved = new Map(), retainedRead = deferred();
    const panel = f.element('details', 'projectProductGaps');
    const list = f.element('div', 'productGapFamilies');
    f.element('input', 'productGapFilter');
    f.element('select', 'productGapClassification').append(f.element('option'));
    f.element('div', 'productGapStatus'); f.element('button', 'loadProductGaps');
    let repository = 'A';
    const family = title => ({familyCode:'F', familyName:title, reviewKey:'same-key', classification:'UNDECIDED',
        evidenceFingerprint:'controlled', revision:0, history:[], observations:[]});
    const window = {location:{pathname:'/projects/1/reports'}, addEventListener() {},
        TaxonomyI18n:{ready:async () => {}, t:key => key},
        TaxonomyApiClient:{captureContext() {const source=repository; return () => source===repository;}},
        TaxonomyPortfolioApi:{productGaps() {
                loads.push(repository);
                if (loads.length === 2) return retainedRead.promise;
                return Promise.resolve([saved.get(repository) || family(repository)]);
            },
            getAccount:async () => ({architectureMutationAllowed:true}),
            reviewProductGap() {submissions.push(repository); const done=deferred(); reviews.push(done); return done.promise;}}};
    vm.runInNewContext(source('portfolio/project-product-gaps.js'), {window,document:f.document,AbortController});
    panel.open = true; await panel.fire('toggle'); await tick();
    const old = list.querySelector('form');
    old.querySelector('textarea').value = 'Reviewed on A';
    const oldSave = old.fire('submit');
    await f.document.fire('taxonomy:repository-context-changed', {detail:{selectionChanged:false}}); await tick();
    assert.deepEqual(loads, ['A']);
    panel.open = false; await panel.fire('toggle');
    panel.open = true; await panel.fire('toggle'); await tick();
    saved.set('A', {...family('Saved on A'), revision:1});
    reviews[0].resolve(saved.get('A')); await oldSave; await tick();
    retainedRead.resolve([family('Older read on A')]); await tick();
    assert.match(list.querySelector('summary').textContent, /Saved on A/);
    const revised = list.querySelector('form');
    revised.querySelector('textarea').value = 'Second review on A';
    const revisedSave = revised.fire('submit');
    assert.equal(revised.querySelector('button').disabled, true);
    repository = 'B';
    await f.document.fire('taxonomy:entity-context-changed'); await tick();
    const current = list.querySelector('form');
    assert.notEqual(current, old);
    assert.equal(current.querySelector('button').disabled, false);
    await old.fire('submit');
    assert.deepEqual(submissions, ['A','A']);
    current.querySelector('textarea').value = 'Reviewed on B';
    const newSave = current.fire('submit');
    reviews[1].resolve(family('A')); await revisedSave;
    assert.equal(current.querySelector('button').disabled, true);
    reviews[2].resolve(family('B')); await newSave;
    assert.deepEqual(submissions, ['A','A','B']);
    assert.deepEqual(loads, ['A','A','A','B']);
});

test('report navigation publishes its project for the shared navigation and retains versioning', async () => {
    const f = await reportsFixture();
    assert.equal(f.contexts.at(-1).project.id, 1);
    assert.equal(f.contexts.at(-1).project.key, 'P');
    assert.equal(f.document.getElementById('versioningLink').href, '/projects/1/versioning?lang=de');
});

test('German report scope uses German matrix option labels', async () => {
    const f = await reportsFixture();
    assert.deepEqual(f.document.getElementById('matrixType').options.map(option => option.textContent),
        ['Anforderungen × Taxonomie', 'Anforderungen × Lösungen', 'Lösungen × Produkte']);
});

test('same-source notifications retain the loaded preview; changing repository clears it before print', async () => {
    const f = await reportsFixture(), print = f.document.getElementById('printReport');
    const pending = f.document.getElementById('previewReport').click();
    f.requests[0].resolve(reportResponse()); await pending; await f.frame.fire('load');
    await f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: false}});
    assert.equal(print.disabled, false);
    f.switchSource();
    await f.document.fire('taxonomy:entity-context-changed');
    assert.deepEqual(f.revoked, ['blob:preview-1']);
    assert.equal(f.frame.src, 'about:blank'); assert.equal(print.disabled, true);
    await print.click(); assert.deepEqual(f.prints, []);
    assert.equal(f.contexts.at(-2).project.key, null);
    assert.equal(f.contexts.at(-2).project.title, null);
    assert.match(f.document.getElementById('reportsProject').textContent, /P2/);
});

test('a source switch during response.body cannot install an obsolete report', async () => {
    const f = await reportsFixture(), body = deferred(), reading = deferred();
    const pending = f.document.getElementById('previewReport').click();
    f.requests[0].resolve({blob() {reading.resolve(); return body.promise;}});
    await reading.promise;
    f.switchSource();
    await f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: true}});
    body.resolve({size: 10}); await pending;
    assert.equal(f.frame.src, 'about:blank');
    assert.equal(f.document.getElementById('printReport').disabled, true);
    assert.equal(f.document.getElementById('reportsError').textContent, '');
});

test('portfolio attachments abort during the body read when the selected source changes', async () => {
    const f = await reportsFixture();
    const pending = Object.values(f.buttons).map(button => button.click());
    assert.equal(f.downloads.length, 0, 'no native download can start before the attachment is guarded');
    assert.equal(f.requests.length, 5);
    const transfers = f.requests.map(request => {
        const reading = deferred(), body = deferred();
        const response = new Response('pending attachment', {headers: {'Content-Disposition': 'attachment; filename="old-report"'}});
        response.blob = () => {reading.resolve(); return body.promise;};
        request.resolve(response);
        return {reading, body, signal: request.options.signal};
    });
    await Promise.all(transfers.map(transfer => transfer.reading.promise));
    await f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: false}});
    assert.ok(transfers.every(transfer => !transfer.signal.aborted));

    f.switchSource();
    await f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: true}});
    assert.ok(transfers.every(transfer => transfer.signal.aborted));
    await Promise.all(pending);
    for (const transfer of transfers) transfer.body.resolve(new Blob(['old bytes']));
    await tick();
    assert.deepEqual(f.blobs, []);
    assert.deepEqual(f.downloads, []);
    assert.equal(f.document.getElementById('reportsError').textContent, '');
    assert.match(f.document.getElementById('reportsProject').textContent, /P2/);

    const retry = f.buttons.csv.click();
    const current = f.requests.at(-1);
    assert.equal(current.url.searchParams.get('repositoryId'), 'repo-b');
    assert.equal(current.options.headers.get('X-Taxonomy-Workspace-Id'), '');
    current.resolve(new Response('current report', {headers: {'Content-Disposition': 'attachment; filename=P2-portfolio.csv'}}));
    await retry;
    assert.deepEqual(f.downloads.map(link => link.download), ['P2-portfolio.csv']);
});

test('a portfolio attachment keeps its requested source, requirement, matrix and server filename', async () => {
    const f = await reportsFixture('/teams/blue/taxonomy');
    f.document.getElementById('reportScope').value = 'requirement';
    f.document.getElementById('reportRequirement').value = '2';
    f.document.getElementById('matrixType').value = 'solutions';
    const pending = f.buttons.csv.click();
    assert.equal(f.requests.length, 1);
    const {url, options, resolve} = f.requests[0];
    assert.equal(url.pathname, '/teams/blue/taxonomy/api/projects/1/reports/csv');
    assert.deepEqual(Object.fromEntries(url.searchParams), {requirementId: '2', matrix: 'solutions',
        repositoryId: 'repo-a', workspaceScopeKey: '__shared__', workspaceId: '__shared__', branch: 'draft'});
    assert.equal(options.headers.get('X-Taxonomy-Workspace-Id'), '__shared__');
    resolve(new Response('requirement,coverage\nB,80', {headers: {'Content-Type': 'text/csv',
        'Content-Disposition': 'attachment; filename="P-B-solutions.csv"'}}));
    await pending;
    assert.deepEqual(f.downloads.map(link => link.download), ['P-B-solutions.csv']);
    assert.equal(await f.blobs[0].text(), 'requirement,coverage\nB,80');
    assert.deepEqual(f.revoked, [f.downloads[0].href]);
});

test('a current portfolio download denial immediately clears reports and can recover on a source switch', async () => {
    const f = await reportsFixture();
    const preview = f.document.getElementById('previewReport');
    const previewing = preview.click();
    f.requests[0].resolve(reportResponse());
    await previewing;
    await f.frame.fire('load');
    const print = f.document.getElementById('printReport');
    assert.equal(print.disabled, false);

    const denied = f.buttons.csv.click();
    const reading = deferred(), problem = deferred();
    const response = Response.json({detail: 'The server denied access.'}, {status: 403});
    response.clone = () => ({text() {reading.resolve(); return problem.promise;}});
    f.requests[1].resolve(response);
    await reading.promise;
    try {
        assert.ok(Object.values(f.buttons).every(button => button.disabled));
        assert.equal(preview.disabled, true);
        assert.equal(print.disabled, true);
        assert.equal(f.frame.src, 'about:blank');
        assert.deepEqual(f.revoked, ['blob:preview-1']);
        assert.equal(f.document.getElementById('reportsProject').textContent, '');
        assert.match(f.document.getElementById('reportsLive').textContent, /Zugriff.*Berichte/);
        assert.equal(f.document.activeElement, f.document.getElementById('reportsError'));
    } finally {
        problem.resolve('{"detail":"The server denied access."}');
        await denied;
    }
    f.switchSource();
    await f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: true}});
    assert.equal(f.buttons.csv.disabled, false);
    assert.match(f.document.getElementById('reportsProject').textContent, /P2/);
    assert.equal(f.document.getElementById('reportsError').textContent, '');
    const recovered = f.buttons.csv.click();
    f.requests[2].resolve(new Response('authorized project report', {headers: {'Content-Disposition': 'attachment; filename=current.csv'}}));
    await recovered;
    assert.deepEqual(f.downloads.map(link => link.download), ['current.csv']);
});

test('a delayed portfolio denial from a departed source leaves the current download available', async () => {
    const f = await reportsFixture();
    const old = f.buttons.csv.click();
    f.switchSource();
    await f.document.fire('taxonomy:repository-context-changed', {detail: {selectionChanged: true}});
    await old;
    const current = f.buttons.csv.click();
    const pending = f.requests[1];
    f.requests[0].resolve(Response.json({detail: 'Obsolete denial'}, {status: 403}));
    await tick();
    const currentAborted = pending.options.signal.aborted;
    pending.resolve(new Response('authorized project report', {headers: {'Content-Disposition': 'attachment; filename=current.csv'}}));
    await current;
    assert.equal(currentAborted, false);
    assert.equal(f.document.getElementById('reportsError').textContent, '');
    assert.equal(f.buttons.csv.disabled, false);
    assert.deepEqual(f.downloads.map(link => link.download), ['current.csv']);
});

test('a persisted portfolio reports page validates its source again and can download after restoration', async () => {
    const f = await reportsFixture();
    const previewing = f.document.getElementById('previewReport').click();
    f.requests[0].resolve(reportResponse());
    await previewing;
    await f.frame.fire('load');
    const old = f.buttons.csv.click();
    await f.pageEvent('pagehide', true);
    await old;
    const printDisabled = f.document.getElementById('printReport').disabled;
    const hiddenFrame = f.frame.src;
    assert.equal(f.requests[1].options.signal.aborted, true);

    await f.pageEvent('pageshow', true);
    assert.equal(f.sourceReads.length, 4, 'restoration must revalidate the project and requirements');
    assert.ok(f.sourceReads.every(url => url.searchParams.get('workspaceId') === '__shared__'));
    assert.equal(printDisabled, true);
    assert.equal(hiddenFrame, 'about:blank');
    f.requests[1].resolve(new Response('old report', {headers: {'Content-Disposition': 'attachment; filename=old.csv'}}));
    const restored = f.buttons.csv.click();
    f.requests[2].resolve(new Response('restored source report', {headers: {'Content-Disposition': 'attachment; filename=restored.csv'}}));
    await restored;
    assert.deepEqual(f.downloads.map(link => link.download), ['restored.csv']);
});

test('scope changes invalidate the report preview and discard stale success and failure', async () => {
    for (const failed of [true, false]) {
        const f = await reportsFixture(), button = f.document.getElementById('printReport');
        const request = f.document.getElementById('previewReport').click();
        f.document.getElementById('reportScope').value = 'requirement';
        await f.document.getElementById('reportScope').fire('change');
        assert.equal(button.disabled, true);
        assert.match(f.document.getElementById('emptyPreview').textContent, /geändert|veraltet/i);
        if (failed) f.requests[0].reject(new Error('stale failure')); else f.requests[0].resolve(reportResponse());
        await request;
        assert.ok(!f.frame.src || f.frame.src === 'about:blank');
        assert.equal(f.document.getElementById('reportsError').textContent, '');
        assert.equal(button.disabled, true);
    }
});

test('only the loaded current report can be printed, and requirement changes invalidate it', async () => {
    const f = await reportsFixture(), button = f.document.getElementById('printReport');
    const pending = f.document.getElementById('previewReport').click();
    f.requests[0].resolve(reportResponse()); await pending;
    assert.equal(button.disabled, true, 'blob assignment is not frame load completion');
    await f.frame.fire('load'); assert.equal(button.disabled, false);
    await button.click(); assert.deepEqual(f.prints, [f.frame.src]);
    f.document.getElementById('reportRequirement').value = '2';
    await f.document.getElementById('reportRequirement').fire('change');
    assert.equal(button.disabled, true); assert.deepEqual(f.revoked, ['blob:preview-1']);
    await f.frame.fire('load'); await button.click(); assert.equal(f.prints.length, 1);
});

test('newest preview owns loaded state even if an older response finishes last', async () => {
    const f = await reportsFixture();
    const first = f.document.getElementById('previewReport').click();
    const second = f.document.getElementById('previewReport').click();
    f.requests[1].resolve(reportResponse()); await second;
    const current = f.frame.src;
    f.requests[0].resolve(reportResponse()); await first;
    assert.equal(f.frame.src, current); await f.frame.fire('load');
    assert.equal(f.document.getElementById('printReport').disabled, false);
});

test('load event from an older frame document cannot enable current report printing', async () => {
    const f = await reportsFixture();
    const pending = f.document.getElementById('previewReport').click();
    f.requests[0].resolve(reportResponse()); await pending;
    f.frame.contentWindow.location = {href: 'about:blank'};
    await f.frame.fire('load'); assert.equal(f.document.getElementById('printReport').disabled, true);
    f.frame.contentWindow.location.href = f.frame.src;
    await f.frame.fire('load'); assert.equal(f.document.getElementById('printReport').disabled, false);
});

// These transport/cancellation fixtures use the three installed built-in formats.
// Capability parsing and real HTTP discovery have their own contract/browser tests.
function installReportCapabilities(window) {
    const reports = [
        {id:'docx', displayName:'Word', fileExtension:'docx', contentType:'application/vnd.openxmlformats-officedocument.wordprocessingml.document'},
        {id:'html', displayName:'HTML', fileExtension:'html', contentType:'text/html'},
        {id:'json', displayName:'JSON', fileExtension:'json', contentType:'application/json'}
    ];
    window.TaxonomyCapabilities = {load:async () => ({reports}), formats:items => items};
}

function decisionFixture(formats, client) {
    const d = dom(), window = {TaxonomyApiClient:client};
    installReportCapabilities(window);
    if (formats) window.TaxonomyCapabilities = {load:async () => ({reports:formats}), formats:items => items};
    const context = vm.createContext({window, document: d.document,
        URLSearchParams, URL: d.urls, setTimeout() {}, AbortController, DOMException,
        CustomEvent: class {constructor(type, init) {this.type = type; this.detail = init.detail;}}});
    vm.runInContext(source('shared/content-language.js'), context);
    vm.runInContext(source('shared/decision-export-dialog.js'), context);
    return {...d, api: window.TaxonomyDecisionExport};
}

const drawingFormats = [
    {id:'visio', displayName:'Visio', fileExtension:'vsdx', contentType:'application/vnd.ms-visio.drawing'},
    {id:'visio-pdf', displayName:'Visio PDF', fileExtension:'pdf', contentType:'application/pdf'}
];

test('wall preview reads the selected snapshot, validates provenance and drops superseded requests', async () => {
    const f = decisionFixture(drawingFormats), pending = [], source = new AbortController();
    const dialog = f.api.openSaved({projectId:42, snapshotId:'snap', sourceSignal:source.signal, api:{
        decisionReportOptions:async () => ({roots:[{code:'CP'}]}),
        downloadDecisionReport(...args) {const gate = deferred(); pending.push({args, gate}); return gate.promise;}
    }});
    await tick();
    const inputs = dialog.querySelectorAll('input');
    const wall = inputs.find(input => input.value === 'WALL');
    assert.ok(wall, 'wall mode is selectable');
    wall.checked = true;
    await wall.fire('change');
    const paper = dialog.querySelectorAll('select').find(input => input.attributes.name === 'visioPaper');
    const preview = dialog.querySelectorAll('button').find(button => button.textContent === 'Druckvorschau erstellen');
    const link = dialog.querySelector('a');
    assert.equal(paper.value,'A1');
    const first = preview.click();
    assert.deepEqual(JSON.parse(JSON.stringify(pending[0].args.slice(0,3))),['42', 'snap', 'visio-pdf']);
    assert.deepEqual(JSON.parse(JSON.stringify(pending[0].args[4].visio)),{mode:'WALL',paper:'A1',appendix:false,shortReasons:false});
    const changePaper = async value => {paper.value=value; await dialog.querySelector('form').fire('change',{target:paper});};
    await changePaper('A0');
    await changePaper('A1');
    assert.equal(pending[0].args[5].signal.aborted,true);
    const response = id => ({ok:true, headers:{get:key=>({'X-Taxonomy-Snapshot-Id':id,'X-Taxonomy-Analysis-SHA256':'hash','Content-Type':'application/pdf'})[key]},
        blob:async()=>({size:23})});
    assert.equal(link.hidden,true);
    const second = preview.click();
    pending[1].gate.resolve(response('different')); await second;
    assert.equal(link.hidden,true);
    assert.match(dialog.querySelectorAll('p').find(p=>p.attributes.role==='alert').textContent,/Snapshot/);
    const third = preview.click();
    assert.equal(pending[2].args[4].visio.paper,'A1');
    pending[2].gate.resolve(response('snap')); await third;
    assert.equal(link.hidden,false);
    pending[0].gate.resolve(response('snap')); await first;
    assert.equal(link.href,'blob:preview-1', 'an older A response cannot replace the current A preview');
    source.abort();
    assert.equal(dialog.open,false);
    assert.deepEqual(f.revoked,['blob:preview-1']);
    assert.deepEqual(f.downloads,[]);
});

test('changing drawing source removes a finished preview and permits reopening for the new source', async () => {
    let source = 'A';
    const f = decisionFixture(drawingFormats, {captureContext() {
        const original = source;
        return () => source === original;
    }});
    const config = {projectId:1, snapshotId:'snap-A', api:{
        decisionReportOptions:async()=>({roots:[{code:'CP'}]}),
        downloadDecisionReport:async()=>({ok:true,headers:{get:key=>({'Content-Type':'application/pdf',
            'X-Taxonomy-Snapshot-Id':'snap-A','X-Taxonomy-Analysis-SHA256':'hash'})[key]},blob:async()=>({size:23})})
    }};
    const dialog = f.api.openSaved(config); await tick();
    const wall = dialog.querySelectorAll('input').find(input=>input.value==='WALL');
    wall.checked = true;
    await dialog.querySelector('form').fire('change', {target:wall});
    await dialog.querySelectorAll('button').find(button=>button.textContent==='Druckvorschau erstellen').click();
    assert.equal(dialog.querySelector('a').hidden,false);
    await f.document.fire('taxonomy:repository-context-changed',{});
    assert.equal(dialog.open,true,'the same source remains open');
    source='B';
    await f.document.fire('taxonomy:repository-context-changed',{});
    assert.equal(dialog.open,false);
    assert.deepEqual(f.revoked,['blob:preview-1']);
    source='A';
    const next = f.api.openSaved(config); await tick();
    assert.equal(next.open,true);
    assert.equal(next.querySelector('a').hidden,true);
});

test('decision document language follows recorded analysis or an independent explicit selection', async () => {
    for (const [recorded, choice, expected] of [
        ['en', 'analysis', 'en'], ['en', 'de', 'de'], ['en', 'ui', 'de'],
        ['de', 'en', 'en'], [null, 'analysis', null]
    ]) {
        const f = decisionFixture(); let submitted;
        const dialog = f.api.openSaved({projectId: 1, snapshotId: 'snapshot', language: 'de', api: {
            decisionReportOptions: async (project, snapshot, language) => {
                assert.equal(language, null, 'UI locale must not override recorded document language');
                return {roots: [{code: 'CP'}], analysisLanguage: recorded};
            }
        }, submit: async selection => {submitted = selection;}});
        await tick();
        const language = dialog.querySelectorAll('select').find(n => n.attributes.name === 'language');
        assert.ok(language, 'report dialog exposes the independent document language');
        language.value = choice;
        await dialog.querySelector('form').fire('submit');
        assert.equal(submitted.language, expected);
        assert.equal(submitted.options.language, undefined, 'language is a transport option, not report sections');
    }
});

test('decision export stays cancellable and cancelled work cannot download after response arrives', async () => {
    const f = decisionFixture(), gate = deferred(); let signal;
    const dialog = f.api.openSaved({projectId: 1, snapshotId: 'snapshot', language: 'de', api: {
        decisionReportOptions: async () => ({roots: [{code: 'CP'}]}),
        downloadDecisionReport(...args) {signal = args[5]?.signal; return gate.promise;}
    }});
    await tick();
    const form = dialog.querySelector('form');
    const pending = form.fire('submit'); await tick();
    const cancel = dialog.querySelectorAll('button').find(n => n.textContent === 'Abbrechen');
    assert.equal(cancel.disabled, false);
    await cancel.click(); assert.equal(dialog.open, false); assert.equal(signal.aborted, true);
    gate.resolve({ok: true, redirected: false, headers: {get(k) {return {'Content-Type': 'text/html', 'X-Taxonomy-Analysis-SHA256': 'hash', 'X-Taxonomy-Snapshot-Id': 'snapshot'}[k];}}, blob: async () => ({size: 10})});
    await pending; assert.equal(f.downloads.length, 0);
});

test('leaving the saved snapshot closes the decision dialog and cancels its unfinished body', async () => {
    const f = decisionFixture(), source = new AbortController(), body = deferred(), reading = deferred();
    let optionSignal, downloadSignal;
    const dialog = f.api.openSaved({projectId: 1, snapshotId: 'snapshot', language: 'de', format: 'html', sourceSignal: source.signal, api: {
        decisionReportOptions(project, snapshot, language, options) {
            optionSignal = options.signal;
            return Promise.resolve({roots: [{code: 'CP'}]});
        },
        downloadDecisionReport(project, snapshot, format, language, options, request) {
            downloadSignal = request.signal;
            const headers = {get(name) { return {
                'Content-Type': 'text/html', 'X-Taxonomy-Analysis-SHA256': 'hash', 'X-Taxonomy-Snapshot-Id': 'snapshot'
            }[name]; }};
            return Promise.resolve({ok:true, headers, blob() { reading.resolve(); return body.promise; }});
        }
    }});
    await tick();
    const pending = dialog.querySelector('form').fire('submit');
    await reading.promise;
    source.abort();
    body.resolve({size: 42});
    await pending;
    assert.equal(optionSignal, source.signal);
    assert.equal(downloadSignal.aborted, true);
    assert.equal(dialog.open, false);
    assert.deepEqual(f.downloads, []);
    assert.equal(f.api.openSaved({sourceSignal:source.signal}), undefined);
});

test('Escape also aborts an in-progress decision export', async () => {
    const f = decisionFixture(), gate = deferred(); let signal;
    const dialog = f.api.open({roots: [{code: 'CP'}], submit({signal: value}) {signal = value; return gate.promise;}});
    await tick(); const pending = dialog.querySelector('form').fire('submit'); await tick();
    const event = {}; await dialog.fire('cancel', event);
    assert.equal(Boolean(event.defaultPrevented), false); assert.equal(signal.aborted, true);
    dialog.close(); gate.resolve(); await pending;
});

test('cancellation during report blob reading suppresses the actual download', async () => {
    const f = decisionFixture(), blob = deferred(), controller = new AbortController();
    const response = {ok: true, headers: {get(k) {return k === 'Content-Type' ? 'text/html' : 'hash';}}, blob: () => blob.promise};
    const pending = f.api.download(response, 'html', null, controller.signal);
    controller.abort(); blob.resolve({size: 10});
    await assert.rejects(pending, {name: 'AbortError'});
    assert.equal(f.downloads.length, 0);
});

test('German decision download validation explains invalid response, snapshot and empty report', async () => {
    for (const [type, snapshot, size, expected] of [
        ['text/plain', 'snap', 1, /kein Entscheidungsbericht/],
        ['text/html', 'other', 1, /ausgewählten Snapshot/],
        ['text/html', 'snap', 0, /Bericht ist leer/]
    ]) {
        const f = decisionFixture();
        const response = {ok: true, headers: {get(k) {return {'Content-Type': type, 'X-Taxonomy-Analysis-SHA256': 'hash', 'X-Taxonomy-Snapshot-Id': snapshot}[k];}}, blob: async () => ({size})};
        await assert.rejects(f.api.download(response, 'html', 'snap'), expected);
        assert.equal(f.downloads.length, 0);
    }
});

test('portfolio report adapter forwards cancellation to fetch', async () => {
    let seen;
    const window = {location: {pathname: '/'}}, controller = new AbortController();
    vm.runInNewContext(source('api/portfolio-api.js'), canonicalFixture.install({window, URLSearchParams,
        document: {querySelector: () => null}, fetch: async (url, init) => {seen = init; return {ok: true};}}, ['api/reference-api.js', 'api/analysis-api.js', 'api/export-api.js', 'api/proposals-api.js', 'api/search-api.js', 'api/relations-api.js']));
    await window.TaxonomyPortfolioApi.downloadDecisionReport(1, 'snap', 'html', 'de', {}, {signal: controller.signal});
    controller.abort();
    assert.equal(seen.signal.aborted, true, 'caller cancellation reaches the composed transport signal');
});

for (const workspace of ['workspace-A', '']) {
    test('portfolio Git state and export read the same pinned repository and branch for ' + (workspace || 'central'), async () => {
        const requests = [];
        const window = {location: {pathname: '/projects/8/versioning'}, TaxonomyArchitectureWorkflow: {
            getScope: () => ({repositoryId: 'repository-A', workspaceId: workspace, branch: 'review'})
        }};
        const context = {window, document: {querySelector: () => null}, URL, URLSearchParams,
            fetch: async (url, init) => {requests.push({url, init}); return new Response('{}');}};
        canonicalFixture.install(context, ['api/portfolio-api.js']);
        await window.TaxonomyPortfolioApi.getGitState();
        await window.TaxonomyPortfolioApi.exportPortfolio();
        assert.equal(requests.length, 2);
        for (const {url, init} of requests) {
            const query = new URL(url, window.location.href).searchParams;
            assert.equal(query.get('repositoryId'), 'repository-A');
            assert.equal(query.get('workspaceId'), workspace);
            assert.equal(query.get('branch'), 'review');
            assert.equal(new Headers(init.headers).get('X-Taxonomy-Workspace-Id'), workspace);
        }
    });
}

test('new requirement writes capture AI language for automatic analysis without leaking it across origins', async () => {
    const f = dom(), requests = [];
    const window = {location: {href: 'http://localhost/app/', origin: 'http://localhost', pathname: '/app/'},
        TaxonomyRoleSurface: {}, TaxonomyUiSemantics: {},
        TaxonomyContentLanguage: {analysis: () => 'de'},
        fetch: async (url, init) => {requests.push({url, headers: new Headers(init?.headers)}); return new Response('{}');}};
    vm.runInNewContext(source('api/taxonomy-api-client.js'), {window, document: f.document, URL, Request, Response,
        Headers, AbortController, setTimeout, clearTimeout});
    await window.TaxonomyApiClient.sendJson('/api/projects/1/requirements', {text: 'Source'});
    await window.fetch('/app/api/projects/1/requirements/2/versions', {method: 'POST'});
    await window.fetch('/api/projects/1/requirements', {method: 'GET'});
    await window.fetch('https://external.example/api/projects/1/requirements', {method: 'POST'});
    await window.fetch('/api/projects/1/requirements', {method: 'POST', headers: {'X-Taxonomy-Analysis-Language': 'en'}});
    assert.deepEqual(requests.map(request => request.headers.get('X-Taxonomy-Analysis-Language')), ['de', 'de', null, null, 'en']);
});

const liveDecisionSource = {repositoryId: 'repo-reports', workspaceId: 'ws-reports', branch: 'review'};
const liveDecisionPath = '/api/decision-report/docx?repositoryId=repo-reports&workspaceId=ws-reports&branch=review';

function openLiveDecisionReport(context) {
    const browse = source('core/taxonomy-browse.js');
    const start = browse.indexOf("        if (btnId === 'exportDecisionReportDocx') {");
    const closingBrace = "\n        }\n";
    const end = browse.indexOf(closingBrace, start);
    assert.ok(start >= 0 && end > start, 'actual live-analysis export handler is available');
    const handler = browse.slice(start, end + closingBrace.length);
    vm.runInContext(`(function () {const btnId='exportDecisionReportDocx';${handler}})();`, context);
}

test('live-analysis export cancellation reaches the real API client transport', async () => {
    const f = dom();
    f.element('textarea', 'businessText').value = 'Current requirement';
    let transportSignal, rejectTransport;
    const timers = new Set();
    const window = {location: {href: 'http://localhost/', pathname: '/'},
        TaxonomyRoleSurface: {}, TaxonomyUiSemantics: {},
        TaxonomyArchitectureWorkspace: {analysisScope: async () => liveDecisionSource},
        TaxonomyI18n: {getLocale: () => 'de'},
        fetch(url, init) {
            assert.equal(url, liveDecisionPath);
            assert.equal(new Headers(init.headers).get('X-Taxonomy-Workspace-Id'), liveDecisionSource.workspaceId);
            assert.equal(init.method, 'POST');
            transportSignal = init.signal;
            return new Promise((resolve, reject) => {
                rejectTransport = reject;
                init.signal.addEventListener('abort', () => reject(new DOMException('Cancelled', 'AbortError')), {once: true});
            });
        }};
    const context = vm.createContext({window, document: f.document, URL, URLSearchParams,
        Request, Headers, AbortController, DOMException,
        setTimeout(fn) {timers.add(fn); return fn;}, clearTimeout: timer => timers.delete(timer),
        S: {currentScores: {CP: 80}, taxonomyData: [{code: 'CP', name: 'Capabilities'}],
            lastAnalysisProvider: 'MOCK', lastAnalysisStatus: 'SUCCESS'}});
    canonicalFixture.install(context, ['api/reference-api.js', 'api/analysis-api.js', 'api/export-api.js', 'api/proposals-api.js', 'api/search-api.js', 'api/relations-api.js']);
    installReportCapabilities(window);
    vm.runInContext(source('shared/decision-export-dialog.js'), context);
    openLiveDecisionReport(context);
    await tick();
    const dialog = f.document.body.querySelector('dialog');
    const pending = dialog.querySelector('form').fire('submit');
    await tick();
    assert.equal(transportSignal.aborted, false);
    await dialog.querySelectorAll('button').find(button => button.textContent === 'Abbrechen').click();
    const aborted = transportSignal.aborted;
    // Settle even the broken bridge so a red regression never leaves pending work.
    if (!aborted) rejectTransport(new DOMException('Test cleanup', 'AbortError'));
    await pending;
    assert.equal(aborted, true, 'caller abort must abort the signal passed to the real transport');
    assert.equal(f.downloads.length, 0);
    assert.equal(timers.size, 0, 'request timeout is cleaned up after cancellation');
});

function pendingReportBody({ignoreAbort = false, snapshotId = null, format} = {}) {
    const body = deferred();
    let signal, request, reading = false, transportAborted = false;
    const headers = new Headers({
        'Content-Type': format?.contentType || 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'X-Taxonomy-Analysis-SHA256': 'analysis-hash',
        'Content-Disposition': 'attachment; filename="decision-report.' + (format?.fileExtension || 'docx') + '"',
        ...(snapshotId ? {'X-Taxonomy-Snapshot-Id': snapshotId} : {})
    });
    return {body, reading: () => reading, aborted: () => transportAborted,
        signal: () => signal, request: () => request,
        fetch(url, init) {
            request = {url, init};
            signal = init.signal;
            signal?.addEventListener('abort', () => {
                transportAborted = true;
                if (!ignoreAbort) body.reject(new DOMException('Body transfer cancelled', 'AbortError'));
            }, {once: true});
            return Promise.resolve({ok: true, status: 200, redirected: false, url, headers,
                blob() {reading = true; return body.promise;}});
        }
    };
}

async function liveReportBodyFixture(formats, bodyOptions) {
    const f = dom(), transfer = pendingReportBody(bodyOptions), timers = new Set();
    f.element('textarea', 'businessText').value = 'Current requirement';
    const window = {location: {href: 'http://localhost/', origin: 'http://localhost', pathname: '/'},
        TaxonomyRoleSurface: {}, TaxonomyUiSemantics: {},
        TaxonomyArchitectureWorkspace: {analysisScope: async () => liveDecisionSource},
        TaxonomyI18n: {getLocale: () => 'de'}, fetch: transfer.fetch};
    class FixtureURL extends URL {}
    Object.assign(FixtureURL, f.urls);
    const context = vm.createContext({window, document: f.document, URL: FixtureURL, URLSearchParams,
        Request, Headers, AbortController, DOMException,
        setTimeout(fn) {timers.add(fn); return fn;}, clearTimeout: timer => timers.delete(timer),
        S: {currentScores: {CP: 80}, taxonomyData: [{code: 'CP', name: 'Capabilities'}],
            currentModelBinding:{modelSource:'GIT_CHECKPOINT', branch:'review'},
            lastAnalysisProvider: 'MOCK', lastAnalysisStatus: 'SUCCESS'}});
    canonicalFixture.install(context, ['api/reference-api.js', 'api/analysis-api.js', 'api/export-api.js', 'api/proposals-api.js', 'api/search-api.js', 'api/relations-api.js']);
    installReportCapabilities(window);
    if (formats) window.TaxonomyCapabilities = {load:async () => ({reports:formats}), formats:items => items};
    vm.runInContext(source('shared/decision-export-dialog.js'), context);
    openLiveDecisionReport(context);
    await tick();
    return {...f, window, transfer, timers, dialog: f.document.body.querySelector('dialog')};
}

test('live wall preview sends the frozen analysis and nested options to the PDF renderer', async () => {
    const f = await liveReportBodyFixture(drawingFormats, {format:drawingFormats[1]});
    const wall = f.dialog.querySelectorAll('input').find(input => input.value === 'WALL');
    wall.checked = true;
    await f.dialog.querySelector('form').fire('change', {target:wall});
    const button = f.dialog.querySelectorAll('button').find(n => n.textContent === 'Druckvorschau erstellen');
    assert.equal(button.hidden, false);
    const pending = button.click();
    await tick();
    const {url, init} = f.transfer.request();
    assert.equal(url,liveDecisionPath.replace('docx','visio-pdf'));
    const body = JSON.parse(init.body);
    assert.equal(body.businessText,'Current requirement');
    assert.equal(body.exportOptions.showResponsibilities,true);
    assert.deepEqual(body.modelBinding,{modelSource:'GIT_CHECKPOINT',branch:'review'});
    assert.deepEqual(body.exportOptions.visio,{mode:'WALL',paper:'A1',appendix:false,shortReasons:false});
    f.transfer.body.resolve({size:21}); await pending;
    assert.equal(f.dialog.querySelector('a').hidden,false);
    assert.equal(f.downloads.length,0);
});

test('live export cancellation after headers aborts the pending body transport', async () => {
    const f = await liveReportBodyFixture();
    const pending = f.dialog.querySelector('form').fire('submit');
    await tick();
    assert.equal(f.transfer.reading(), true, 'headers arrived and body consumption started');
    assert.equal(f.transfer.signal().aborted, false);
    await f.dialog.querySelectorAll('button').find(button => button.textContent === 'Abbrechen').click();
    const aborted = f.transfer.aborted();
    if (!aborted) f.transfer.body.resolve({size: 10});
    await pending;
    assert.equal(aborted, true, 'Cancel must abort the underlying body transfer after headers');
    assert.equal(f.downloads.length, 0);
    assert.equal(f.timers.size, 0, 'body completion/cancellation cleans up transport timeout');
});

async function savedRequirementExportFixture(options = {}) {
    const f = dom(), transfer = pendingReportBody({...options, snapshotId: 'snapshot-1'});
    const lifecycle = new EventTarget(), transfers = [transfer], submitSignals = [];
    let reportIndex = 0, savedSubmit;
    f.document.readyState = 'loading';
    f.element('section', 'requirementCopilotCard');
    const button = f.element('button');
    button.dataset.decisionReportFormat = 'docx';
    const container = f.element('div');
    button.closest = selector => selector === '[data-decision-report-format]' ? button : container;
    f.document.querySelectorAll = selector => selector === '[data-decision-report-format]' ? [button] : [];
    const fetch = (url, init) => url.includes('/api/account/me')
        ? Promise.resolve({ok:true,status:200,json:async()=>({})})
        : url.includes('/decision-report/options')
        ? Promise.resolve({ok: true, status: 200, json: async () => ({roots: [{code: 'CP', title: 'Capabilities'}]})})
        : (transfers[reportIndex++] || transfer).fetch(url, init);
    const window = {addEventListener: lifecycle.addEventListener.bind(lifecycle), location: {pathname: '/projects/1/requirements/2', search: '?lang=de&snapshot=snapshot-1'},
        TaxonomyCopilotApi: {status: async () => ({}), latest: async () => null},
        setTimeout: fn => fn()};
    f.document.currentScript = {src: 'http://localhost/js/api/portfolio-api.js'};
    class FixtureURL extends URL {}
    Object.assign(FixtureURL, f.urls);
    const context = vm.createContext({window, document: f.document, URL: FixtureURL, URLSearchParams,
        fetch, AbortController, DOMException, Headers, setTimeout: (fn, delay) => delay > 0 ? 1 : fn(), clearTimeout() {},
        CustomEvent: class {constructor(type, init) {this.type = type; this.detail = init.detail;}}});
    canonicalFixture.install(context);
    vm.runInContext(source('api/portfolio-api.js'), context);
    installReportCapabilities(window);
    vm.runInContext(source('shared/decision-export-dialog.js'), context);
    const decisionExport = window.TaxonomyDecisionExport;
    window.TaxonomyDecisionExport = {...decisionExport, openSaved(config) {
        savedSubmit = config.submit;
        return decisionExport.openSaved({...config, submit(selection) {
            submitSignals.push(selection.signal);
            return savedSubmit(selection);
        }});
    }};
    vm.runInContext(source('portfolio/requirement-copilot.js'), context);
    await f.document.fire('DOMContentLoaded');
    await f.document.fire('click', {target: button, preventDefault() {}, stopImmediatePropagation() {}});
    await tick();
    const dialog = f.document.body.querySelector('dialog');
    assert.ok(dialog, 'real delegated requirement export handler opens the dialog');
    return {...f, transfer, button, dialog, submitSignals,
        pagehide() {lifecycle.dispatchEvent(new Event('pagehide'));},
        pageshow() {lifecycle.dispatchEvent(Object.assign(new Event('pageshow'), {persisted:true}));},
        queueTransfer() {const next=pendingReportBody({...options,snapshotId:'snapshot-1'});transfers.push(next);return next;},
        submitExport(selection) {return savedSubmit(selection);}};
}

test('Copilot downloads Visio and its PDF with their advertised file extensions', async () => {
    for (const format of drawingFormats) {
        const f = await savedRequirementExportFixture({format});
        const pending = f.submitExport({format:format.id,descriptor:format,
            options:{visio:{mode:'WALL',paper:'A1',appendix:false,shortReasons:false}},
            signal:new AbortController().signal, timeoutMillis:120000,language:'de'});
        await tick();
        f.transfer.body.resolve({size:32}); await pending;
        assert.equal(f.downloads[0]?.download,'decision-report.' + format.fileExtension);
        assert.equal(f.events.at(-1).detail.status,'SUCCESS');
    }
});

test('saved requirement custom submit cancels the adapter body transfer', async () => {
    const f = await savedRequirementExportFixture();
    const pending = f.dialog.querySelector('form').fire('submit');
    await tick();
    assert.equal(f.transfer.reading(), true, JSON.stringify(f.events));
    assert.equal(f.button.disabled, true);
    await f.dialog.querySelectorAll('button').find(button => button.textContent === 'Abbrechen').click();
    const aborted = f.transfer.aborted();
    if (!aborted) f.transfer.body.resolve({size: 10});
    await pending;
    assert.equal(aborted, true, 'custom submit must forward cancellation to the real portfolio adapter');
    assert.equal(f.downloads.length, 0);
    assert.equal(f.button.disabled, false);
    assert.equal(f.events.at(-1).detail.status, 'CANCELLED');
});

test('saved requirement custom submit suppresses a body arriving after cancellation', async () => {
    const f = await savedRequirementExportFixture({ignoreAbort: true});
    const pending = f.dialog.querySelector('form').fire('submit');
    await tick();
    assert.equal(f.transfer.reading(), true, JSON.stringify(f.events));
    await f.dialog.querySelectorAll('button').find(button => button.textContent === 'Abbrechen').click();
    f.transfer.body.resolve({size: 10});
    await pending;
    assert.equal(f.downloads.length, 0, 'an already cancelled dialog must never trigger a late download');
    assert.equal(f.button.disabled, false);
    assert.equal(f.events.at(-1).detail.status, 'CANCELLED');
});

test('saved requirement pagehide restores its own export controls without stale result feedback', async () => {
    const f = await savedRequirementExportFixture({ignoreAbort:true});
    const pending = f.dialog.querySelector('form').fire('submit');
    await tick();
    assert.equal(f.transfer.reading(),true,JSON.stringify(f.events));assert.equal(f.button.disabled,true);
    const caller = f.submitSignals[0];assert.equal(caller.aborted,false);
    f.pagehide();assert.equal(caller.aborted,false,'Page cancellation is independent of the dialog caller');
    await pending;f.pageshow();
    assert.equal(f.transfer.aborted(),true);assert.equal(f.button.disabled,false);
    assert.equal(f.button.getAttribute('aria-busy'),'false');assert.equal(f.downloads.length,0);
    assert.deepEqual(f.events.filter(event=>event.type==='taxonomy:export-operation-state').map(event=>event.detail.status),['RUNNING']);
    f.transfer.body.resolve({size:10});await tick();assert.equal(f.downloads.length,0);
});

test('an older saved export completion never downloads or unlocks a newer owner', async () => {
    const f = await savedRequirementExportFixture({ignoreAbort:true});
    const next = f.queueTransfer();
    const older = f.submitExport({format:'docx',options:{},signal:new AbortController().signal});
    await tick();assert.equal(f.transfer.reading(),true,JSON.stringify(f.events));
    const newer = f.submitExport({format:'docx',options:{},signal:new AbortController().signal});
    await tick();assert.equal(next.reading(),true);assert.equal(f.button.disabled,true);
    f.transfer.body.resolve({size:10});await older;
    assert.equal(f.downloads.length,0,'Superseded local export must not publish its result');
    assert.equal(f.button.disabled,true,'Only the new operation owns the busy controls');
    assert.equal(f.button.getAttribute('aria-busy'),'true');
    assert.equal(f.events.filter(event=>event.detail?.status==='SUCCESS').length,0);
    next.body.resolve({size:12});await newer;
    assert.equal(f.downloads.length,1);assert.equal(f.button.disabled,false);
    assert.equal(f.button.getAttribute('aria-busy'),'false');
    assert.equal(f.events.filter(event=>event.detail?.status==='SUCCESS').length,1);
});

test('blob transport timeout remains active after headers and cancels the body', async () => {
    const f = await liveReportBodyFixture();
    const pending = f.window.TaxonomyApiClient.requestBlob('/api/decision-report/docx', {method: 'POST'}, {timeoutMillis: 25});
    await tick();
    assert.equal(f.transfer.reading(), true, JSON.stringify(f.events));
    assert.equal(f.timers.size, 1, 'receiving headers must not clear the body timeout');
    const rejection = assert.rejects(pending, error => error.code === 'TIMEOUT' && error.retryable === true);
    [...f.timers][0]();
    await rejection;
    assert.equal(f.transfer.aborted(), true);
    assert.equal(f.timers.size, 0);
    assert.equal(f.downloads.length, 0);
});

test('successful live export downloads the body consumed inside the transport scope', async () => {
    const f = await liveReportBodyFixture();
    const pending = f.dialog.querySelector('form').fire('submit');
    await tick();
    assert.equal(f.transfer.reading(), true, JSON.stringify(f.events));
    f.transfer.body.resolve({size: 10});
    await pending;
    assert.equal(f.downloads.length, 1);
    assert.equal(f.downloads[0].download, 'taxonomy-decision-report.docx');
    assert.equal(f.transfer.aborted(), false, 'transport listener is removed after completed body');
    assert.equal(f.dialog.open, false);
    assert.equal(f.timers.size, 1, 'only the blob URL revocation timer remains');
});

test('successful saved requirement custom submit still downloads and reports success', async () => {
    const f = await savedRequirementExportFixture();
    const pending = f.dialog.querySelector('form').fire('submit');
    await tick();
    f.transfer.body.resolve({size: 10});
    await pending;
    assert.equal(f.downloads.length, 1);
    assert.equal(f.downloads[0].download, 'decision-report.docx');
    assert.equal(f.events.at(-1).detail.status, 'SUCCESS');
    assert.equal(f.events.at(-1).detail.bytes, 10);
    assert.equal(f.button.disabled, false);
    assert.equal(f.dialog.open, false);
});

const selectedGraphContext = {repositoryId:'authored-fixture',workspaceScopeKey:'__shared__',branch:'reviewed',commit:'a'.repeat(40)};
const graphEvidence = {...selectedGraphContext,commitId:selectedGraphContext.commit,readAuthority:'GIT_BRANCH_PROJECTION',
    readinessState:'READY',snapshotRelationCount:1,queryPolicy:'git-present-weighted-bfs-v1',requestedMaxHops:2,effectiveMaxHops:2,
    minimumRelevance:.1,hopDecay:.8,anchorHighThreshold:70,anchorLowThreshold:50,minimumAnchors:1,
    relationTypeWeights:{SUPPORTS:.8},completeness:'COMPLETE_WITHIN_QUERY_POLICY'};
function impactFixture({location, deferReady = false} = {}) {
    const f = dom(), requests = [], ready = [];
    let selected = selectedGraphContext;
    const addListener = f.document.addEventListener;
    f.document.addEventListener = (name, listener) => name === 'DOMContentLoaded'
        ? ready.push(listener) : addListener(name, listener);
    for (const id of ['graphResultContext', 'graphResultsArea', 'graphResultsContent', 'requirementImpactResults',
        'businessText', 'graphNodeInput', 'graphMaxHops', 'graphUpstreamBtn', 'graphDownstreamBtn',
        'graphFailureBtn', 'graphEnrichedFailureBtn', 'requirementImpactBtn', 'graphSourceReturn']) f.element('div', id);
    f.document.getElementById('graphNodeInput').value = 'CP.1';
    f.document.getElementById('graphMaxHops').value = '2';
    function request(kind, options) {const gate = deferred(); requests.push({kind, options, ...gate}); return gate.promise;}
    const window = {location,TaxonomyState: {currentScores: {'CP.1': 82}}, _getCurrentScores: () => ({'CP.1': 82})};
    window.TaxonomyAppChrome = {getContext:()=>({architecture:{...selected}})};
    window.TaxonomyArchitectureLifecycle = {ready:async()=>({context:{...selected}}),
        selectedContext:()=>({...selected})};
    const context = vm.createContext({window, document: f.document,
        TaxonomyI18n: {t: (key, ...args) => [key, ...args].join(' ')},
        TaxonomyUtils: {escapeHtml: value => String(value ?? '').replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('"', '&quot;')},
        fetch: (url, init) => {
            const selected = new URL(url, 'https://fixture.test');
            if (selected.pathname === '/api/gap/profiles') return Promise.resolve(Response.json([]));
            assert.equal(selected.searchParams.get('repositoryId'), selectedGraphContext.repositoryId);
            assert.equal(selected.searchParams.get('workspaceId'), '');
            assert.equal(selected.searchParams.get('branch'), selectedGraphContext.branch);
            assert.equal(selected.searchParams.get('commitId'), selectedGraphContext.commit);
            assert.equal(new Headers(init.headers).get('X-Taxonomy-Workspace-Id'), '');
            const source = {...selectedGraphContext};
            const suffix = selected.pathname.split('/').at(-1);
            const kind = {'failure-impact':'failure','enriched-failure-impact':'enriched',impact:'requirement'}[suffix] || suffix;
            const options = kind === 'requirement' ? {payload:JSON.parse(init.body),context:source}
                : {code:decodeURIComponent(selected.pathname.split('/').at(-2)),hops:Number(selected.searchParams.get('maxHops')),context:source};
            return request(kind, options).then(value => value instanceof Response ? value : Response.json(value));
        }});
    canonicalFixture.install(context, ['api/analysis-api.js', 'api/relations-api.js']);
    context.AnalysisApi = window.AnalysisApi;
    for (const name of ['shared/taxonomy-graph.js', 'relations/taxonomy-relations.js', 'core/taxonomy-analysis.js']) {
        vm.runInContext(source(name), context);
    }
    const boot = () => ready.forEach(listener => listener());
    if (!deferReady) boot();
    return {...f, window, context, requests, boot, selectContext: value => {selected = value;},
        area: f.document.getElementById('requirementImpactResults'), graph: f.document.getElementById('graphResultsContent')};
}

function graphEntryFixture(location = new URL('https://example.test/#analyze')) {
    const f = impactFixture({location,deferReady:true});
    for (const id of ['leftPanel', 'rightPanel', 'tab-analyze', 'tab-architecture', 'tab-graph', 'graphExplorerPanel']) f.element('div', id);
    f.document.getElementById('tab-graph').classList.add('d-none');
    f.window.addEventListener = () => {};
    f.context.history = {replaceState: (state, title, hash) => {f.window.location.hash = hash;}};
    f.context.CustomEvent = class {constructor(type, init) {this.type = type; this.detail = init.detail;}};
    const template = readFileSync(path.join(resources, 'templates/index.html'), 'utf8');
    vm.runInContext(template.match(/<!-- Page Navigation Script -->\s*<script>([\s\S]*?)<\/script>/)[1], f.context);
    f.boot();
    return f;
}

test('opening a graph reveals its page, focuses the selected code and starts an upstream query', async () => {
    const f = graphEntryFixture();
    assert.equal(await f.window.TaxonomyGraph.openGraphExplorer(' BP-1040 '), true);
    assert.equal(f.window.location.hash, '#graph');
    assert.equal(f.document.getElementById('tab-graph').classList.contains('d-none'), false);
    assert.equal(f.document.getElementById('tab-analyze').classList.contains('d-none'), true);
    assert.equal(f.document.activeElement, f.document.getElementById('graphNodeInput'));
    assert.equal(f.document.getElementById('graphNodeInput').value, 'BP-1040');
    await tick();
    assert.equal(f.requests.length, 1);
    assert.equal(f.requests[0].kind, 'upstream');
    assert.deepEqual({...f.requests[0].options.context},selectedGraphContext);
    assert.notEqual(f.document.getElementById('graphResultsArea').style.display, 'none');
});

test('graph entry exposes invalid input and backend failures instead of an empty hidden result', async () => {
    const f = graphEntryFixture();
    const actualApi = f.window.AnalysisApi;
    let observedError;
    f.context.AnalysisApi = f.window.AnalysisApi = {...actualApi,
        graphUpstream: (...args) => actualApi.graphUpstream(...args).catch(error => {
            observedError = error;
            throw error;
        })};
    assert.equal(await f.window.TaxonomyGraph.openGraphExplorer('  '), false);
    assert.equal(f.requests.length, 0);
    assert.match(f.graph.innerHTML, /role="alert".*graph.enter.code/);
    f.window.TaxonomyGraph.openGraphExplorer('CP.1'); await tick();
    const networkFailure = new Error('Graph service unavailable');
    f.requests[0].reject(networkFailure); await tick();
    assert.equal(observedError?.code, 'NETWORK_ERROR');
    assert.equal(observedError.message, 'Network request failed');
    assert.equal(observedError.cause, networkFailure);
    assert.equal(observedError.cause.name, 'Error');
    assert.equal(observedError.cause.message, 'Graph service unavailable');
    assert.match(f.graph.innerHTML, /role="alert"/);
    assert.match(f.graph.innerHTML, /Network request failed/);
    assert.doesNotMatch(f.graph.innerHTML, /graph\.empty/);
    assert.notEqual(f.document.getElementById('graphResultsArea').style.display, 'none');
});

test('graph results show their table directly when the diagram renderer is unavailable', async () => {
    const f = graphEntryFixture();
    f.window.TaxonomyGraph.openGraphExplorer('BP-1040');
    await tick();
    f.requests[0].resolve({originNodeCode: 'BP-1040', direction: 'UPSTREAM', maxHops: 2,
        totalNeighbors: 1, totalRelationships: 1, neighbors: [{nodeCode: 'CP.1', relevance: 1, hopDistance: 1}],
        traversedRelationships: [{sourceCode: 'CP.1', targetCode: 'BP-1040', relationType: 'SUPPORTS'}], evidence: graphEvidence});
    await tick();
    assert.match(f.graph.innerHTML, /<div id="graphViewTable">.*CP\.1/s);
    assert.doesNotMatch(f.graph.innerHTML, /graph-toggle-btn|graphViewGraph|graph\.empty/);
});

test('guarded Graph entry waits for permission and restores the source trigger on explicit return', async () => {
    const f = graphEntryFixture();
    const activation = deferred();
    const navigate = f.window.navigateToPage;
    const trigger = f.element('button', 'previewAffectedRequirements');
    trigger.focus();
    f.window.TaxonomyArchitectureWorkspace = {isActive:()=>true,getSource:()=>({kind:'analysis'}),canLeave:()=>activation.promise,restoreUrl:()=>{}};
    const denied = f.window.TaxonomyGraph.openForNode('BP-1040', {mode:'enriched'});
    await tick();
    assert.equal(f.window.location.hash, '#analyze');
    assert.equal(f.requests.length, 0);
    activation.resolve(false);
    assert.equal(await denied, false);
    assert.equal(f.document.activeElement, trigger);
    assert.equal(f.document.getElementById('graphNodeInput').value, 'CP.1');

    f.window.TaxonomyArchitectureWorkspace.isActive = () => false;
    assert.equal(await f.window.TaxonomyGraph.openForNode('BP-1040', {mode:'enriched'}), true);
    await tick();
    assert.equal(f.window.location.hash, '#graph');
    assert.deepEqual(f.requests.map(request=>request.kind), ['enriched']);
    assert.deepEqual(f.requests[0].options.context, selectedGraphContext);
    const back = f.document.getElementById('graphSourceReturn');
    assert.equal(back.hidden, false);
    f.window.navigateToPage = () => Promise.resolve(false);
    await back.children[0].click();
    assert.equal(f.window.location.hash, '#graph');
    assert.equal(back.hidden, false);
    f.window.navigateToPage = navigate;
    await back.children[0].click();
    assert.equal(f.window.location.hash, '#analyze');
    assert.equal(f.document.activeElement, trigger);
    assert.equal(back.hidden, true);
});

test('a scope change while the Graph navigation guard is pending blocks the query', async () => {
    const f = graphEntryFixture();
    const approval = deferred();
    f.window.TaxonomyArchitectureWorkspace = {isActive:()=>true,getSource:()=>({kind:'analysis'}),canLeave:()=>approval.promise,restoreUrl:()=>{}};
    const opening = f.window.TaxonomyGraph.openForNode('BP-1040', {mode:'enriched'});
    await tick();
    f.selectContext({...selectedGraphContext,commit:'b'.repeat(40)});
    approval.resolve(true);
    assert.equal(await opening, false);
    await tick();
    assert.equal(f.requests.length, 0);
    assert.match(f.graph.innerHTML, /graph\.evidence\.changed/);
});

test('completed enriched Graph correlations are cleared when the visible source changes', async () => {
    const f = graphEntryFixture();
    assert.equal(await f.window.TaxonomyGraph.openForNode('BP-1040', {mode:'enriched'}), true);
    await tick();
    f.requests[0].resolve({failedNodeCode:'BP-1040', riskScore:null, totalAffected:1,
        affectedRequirements:['REQ-AFFECTED'], uncorrelatedElementIds:['BP-1016'], evidence:graphEvidence});
    await tick();
    assert.match(f.graph.innerHTML, /REQ-AFFECTED/);
    assert.match(f.graph.innerHTML, /BP-1016/);
    const heading = f.document.getElementById('graphResultContext');
    assert.match(heading.innerHTML, /BP-1040/);

    await f.document.fire('taxonomy:entity-context-changed', {detail:{architecture:{...selectedGraphContext,title:'Renamed'}}});
    assert.match(f.graph.innerHTML, /REQ-AFFECTED/);
    assert.match(heading.innerHTML, /BP-1040/);

    const next = {...selectedGraphContext,commit:'b'.repeat(40)};
    f.selectContext(next);
    await f.document.fire('taxonomy:entity-context-changed', {detail:{architecture:next}});
    assert.equal(f.graph.innerHTML, '');
    assert.equal(heading.innerHTML, '');
    assert.equal(f.document.getElementById('graphResultsArea').style.display, 'none');
});

test('enriched Graph transport rejects a source change after entry validation', async () => {
    const f = graphEntryFixture();
    const actualApi = f.window.AnalysisApi;
    let captures = 0;
    f.context.AnalysisApi = f.window.AnalysisApi = {...actualApi, captureContext:async () => {
        if (++captures === 3) f.selectContext({...selectedGraphContext,commit:'b'.repeat(40)});
        return actualApi.captureContext();
    }};
    assert.equal(await f.window.TaxonomyGraph.openForNode('BP-1040', {mode:'enriched'}), true);
    await tick();
    assert.equal(f.requests.length, 0);
    assert.match(f.graph.innerHTML, /graph\.evidence\.changed/);
});

test('saved Graph handoff reads the exact visible checkpoint and keeps the scoped return route', async () => {
    const source = '/projects/4/requirements/7?snapshot=older&repositoryId=authored-fixture&workspaceId=&branch=reviewed#savedEvidenceQuestions';
    const query = new URLSearchParams({architectureSource:'working',repositoryId:'authored-fixture',workspaceId:'',
        branch:'reviewed',commit:selectedGraphContext.commit,graphNode:'BP-1040',graphMode:'enriched',graphReturn:source});
    const f = graphEntryFixture(new URL('https://example.test/?' + query + '#graph'));
    await tick();
    assert.equal(f.requests.length, 1);
    assert.equal(f.requests[0].kind, 'enriched');
    assert.equal(f.requests[0].options.code, 'BP-1040');
    assert.deepEqual(f.requests[0].options.context, selectedGraphContext);
    assert.equal(f.document.getElementById('graphSourceReturn').children[0].href, source);
});

test('a mismatched saved Graph commit cannot query the currently active source', async () => {
    const query = new URLSearchParams({architectureSource:'working',repositoryId:'authored-fixture',workspaceId:'',
        branch:'reviewed',commit:'b'.repeat(40),graphNode:'BP-1040',graphMode:'enriched',graphReturn:'https://example.com/'});
    const f = graphEntryFixture(new URL('https://example.test/?' + query + '#graph'));
    await tick();
    assert.equal(f.requests.length, 0);
    assert.match(f.graph.innerHTML, /graph\.evidence\.changed/);
    assert.equal(f.document.getElementById('graphSourceReturn').children.length, 0);
});

test('Explorer forwards direction and evidence while diagram and table switches suspend one viewer', async () => {
    const f = graphEntryFixture();
    const graph = f.element('div', 'graphViewGraph'), table = f.element('div', 'graphViewTable');
    const graphButton = f.element('button'), tableButton = f.element('button');
    graphButton.dataset.mode = 'graph'; tableButton.dataset.mode = 'table';
    f.graph.querySelectorAll = selector => selector === '.graph-toggle-btn' ? [graphButton,tableButton] : [];
    const renders = [], lifecycle = [];
    f.window.TaxonomyImpactMap = {render(container, nodes, edges, options) {
        renders.push({container,nodes,edges,options});
        return {setActive(active){lifecycle.push(active);},destroy(){lifecycle.push('destroyed');}};
    }};
    const node = {nodeCode:'CP.1',title:'Snapshot title',taxonomySheet:'Capabilities',relevance:0,hopDistance:1,
        includedBecause:'Observed traversal',nodeEvidence:{source:'SELECTED_MODEL',commitId:selectedGraphContext.commit,presentInSelectedModel:true}};
    const edge = {sourceCode:'CP.1',targetCode:'BP-1040',relationType:'SUPPORTS',propagatedRelevance:null,hopDistance:1,
        evidence:{commitId:selectedGraphContext.commit,causationId:'event-1',provenance:'PROJECTED',status:'ACCEPTED',confidence:0}};
    await f.window.TaxonomyGraph.openGraphExplorer('BP-1040');
    await tick();
    f.requests[0].resolve({originNodeCode:'BP-1040',direction:'UPSTREAM',maxHops:2,totalNeighbors:1,totalRelationships:1,
        neighbors:[node],traversedRelationships:[edge],evidence:graphEvidence});
    await tick();
    assert.equal(renders.length, 1);
    assert.equal(renders[0].container, graph);
    assert.equal(renders[0].options.profile, 'explorer');
    assert.equal(renders[0].options.active, true);
    assert.equal(renders[0].options.originCode, 'BP-1040');
    assert.deepEqual(JSON.parse(JSON.stringify(renders[0].nodes)), [node,
        {nodeCode:'BP-1040',hopDistance:0,relevance:null,displayOnlyOrigin:true}]);
    assert.deepEqual(JSON.parse(JSON.stringify(renders[0].edges)), [edge]);
    assert.match(f.graph.innerHTML, /graph-relevance-badge">0%/);
    assert.match(f.graph.innerHTML, /graph.evidence.notRecorded/);
    assert.equal(f.document.getElementById('graphNodeInput').value, 'BP-1040');
    renders[0].options.onUseAsOrigin('CP.1');
    assert.equal(f.document.getElementById('graphNodeInput').value, 'CP.1');
    assert.equal(f.requests.length, 1);
    await tableButton.click();
    assert.equal(graph.style.display, 'none');
    assert.equal(table.style.display, '');
    await graphButton.click();
    await f.document.fire('taxonomy:page-activated', {detail:{page:'analyze'}});
    await f.document.fire('taxonomy:page-activated', {detail:{page:'graph'}});
    assert.equal(renders.length, 1);
    assert.deepEqual(lifecycle, [false,true,false,true]);
    await f.document.fire('taxonomy:analysis-invalidated');
    assert.deepEqual(lifecycle, [false,true,false,true,'destroyed']);
});

test('graph entry keeps a later empty result visible when an older query finishes', async () => {
    const f = graphEntryFixture();
    f.window.TaxonomyGraph.openGraphExplorer('CP.1'); await tick();
    f.window.TaxonomyGraph.openGraphExplorer('BP-1040'); await tick();
    assert.equal(f.requests.length, 2);
    f.requests[1].resolve({originNodeCode: 'BP-1040', direction: 'UPSTREAM', maxHops: 2,
        neighbors: [], traversedRelationships: [], notes: [], evidence:graphEvidence}); await tick();
    assert.match(f.graph.innerHTML, /role="status".*graph.empty/);
    assert.match(f.document.getElementById('graphResultContext').innerHTML, /BP-1040/);
    const result = f.graph.innerHTML;
    f.requests[0].resolve({originNodeCode: 'CP.1', direction: 'UPSTREAM', maxHops: 2,
        neighbors: [], traversedRelationships: [], notes: [], evidence:graphEvidence}); await tick();
    assert.equal(f.graph.innerHTML, result);
});

const impactDto = () => ({evidence:graphEvidence,businessText: 'Current requirement', maxHops: 2,
    impactedElements: Array.from({length: 16}, (_, index) => ({nodeCode: 'CP.' + index,
        title: 'Capability ' + index, taxonomySheet: 'Capabilities', relevance: 0.82,
        hopDistance: index ? 1 : 0, includedBecause: index ? 'SUPPORTS via <origin>' : 'Selected anchor'})),
    traversedRelationships: [{sourceCode: 'CP.0', targetCode: 'CP.1', relationType: 'SUPPORTS',
        propagatedRelevance: 0.656, hopDistance: 1}], notes: ['Selected snapshot traversal'], totalElements: 16,
    totalRelationships: 1});
const jsonResponse = (body, status = 200, headers = {}) => new Response(JSON.stringify(body), {
    status, headers: {'Content-Type': 'application/json', ...headers}});

test('requirement impact renders the real ImpactElement DTO with codes, titles and traversal evidence', async () => {
    const f = impactFixture();
    f.window.TaxonomyRelations.runRequirementImpact(); await tick();
    f.requests[0].resolve(impactDto()); await tick();
    assert.equal((f.area.innerHTML.match(/class="graph-element-row"/g) || []).length, 16);
    for (let index = 0; index < 16; index++) {
        assert.match(f.area.innerHTML, new RegExp('data-code="CP\\.' + index + '"'));
        assert.ok(f.area.innerHTML.includes('Capability ' + index));
    }
    assert.match(f.area.innerHTML, /82%/);
    assert.match(f.area.innerHTML, /graph\.badge\.hop 1/);
    assert.match(f.area.innerHTML, /SUPPORTS via &lt;origin>/);
    assert.match(f.area.innerHTML, /Selected snapshot traversal/);
    assert.doesNotMatch(f.area.innerHTML, /NaN|<td[^>]*><\/td>/);
    assert.match(f.document.getElementById('graphResultContext').innerHTML, /graph\.result\.requirement/);
    assert.match(f.area.innerHTML, /aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/);
    assert.deepEqual({...f.requests[0].options.context},selectedGraphContext);
});

test('switching requirement and node or enriched impact clears prior results and ignores late success and failure', async () => {
    for (const buttonId of ['graphUpstreamBtn', 'graphDownstreamBtn', 'graphFailureBtn', 'graphEnrichedFailureBtn']) {
        for (const lateFailure of [false, true]) {
            const f = impactFixture();
            f.window.TaxonomyRelations.runRequirementImpact(); await tick();
            await f.document.getElementById(buttonId).click(); await tick();
            assert.equal(f.area.style.display, 'none');
            assert.equal(f.area.innerHTML, '');
            assert.match(f.document.getElementById('graphResultContext').innerHTML, /graph\.result\.node CP\.1/);
            if (lateFailure) f.requests[0].reject(new Error('stale requirement failure'));
            else f.requests[0].resolve(impactDto());
            await tick();
            assert.equal(f.area.innerHTML, '');
            f.window.TaxonomyRelations.runRequirementImpact(); await tick();
            assert.equal(f.document.getElementById('graphResultsArea').style.display, 'none');
            assert.equal(f.graph.innerHTML, '');
            if (lateFailure) f.requests[1].reject(new Error('stale node failure'));
            else f.requests[1].resolve(buttonId === 'graphEnrichedFailureBtn'
                ? {failedNodeCode: 'CP.1', riskScore: null, totalAffected: 0,evidence:graphEvidence}
                : {originNodeCode: 'CP.1', failedNodeCode: 'CP.1', neighbors: [], totalAffected: 0,evidence:graphEvidence});
            f.requests[2].resolve(impactDto()); await tick();
            assert.equal(f.graph.innerHTML, '');
            assert.match(f.area.innerHTML, /Capability 15/);
        }
    }
});

test('requirement impact reads current browser scores and clears node output even when no scores exist', () => {
    const f = impactFixture();
    f.window.TaxonomyState.currentScores = {};
    f.graph.innerHTML = 'previous node result';
    f.window.TaxonomyRelations.runRequirementImpact();
    assert.equal(f.graph.innerHTML, '');
    assert.equal(f.requests.length, 0);
    assert.match(f.area.innerHTML, /relations\.impact\.no\.scores/);
});

function projectionFixture() {
    const f = dom(), requests = [], timers = new Set();
    const table = f.element('div', 'relationsTableContainer');
    f.element('select', 'relationsTypeFilter');
    f.document.querySelector = selector => selector === 'meta[name="_csrf"]' ? {content: 'csrf-fixture'}
        : selector === 'meta[name="_csrf_header"]' ? {content: 'X-CSRF-TOKEN'} : null;
    const window = {location: {href: 'https://taxonomy.test/', origin: 'https://taxonomy.test', pathname: '/'},
        TaxonomyRoleSurface: {}, TaxonomyUiSemantics: {},
        __TaxonomyAnalysisSessionContext: {runtime: {workspaceId: 'workspace-A'}},
        fetch(url, options = {}) {const gate = deferred(); requests.push({url, options, ...gate}); return gate.promise;}};
    const context = vm.createContext({window, document: f.document, URL, URLSearchParams, Request, Response,
        Headers, AbortController, DOMException, CustomEvent: class {constructor(type, options) {this.type = type; this.detail = options?.detail;}},
        TaxonomyI18n: {t: (key, ...args) => [key, ...args].join(' ')}, TaxonomyUtils: {escapeHtml: String},
        fetch: (...args) => window.fetch(...args), setTimeout(fn) {timers.add(fn); return fn;}, clearTimeout: timer => timers.delete(timer)});
    canonicalFixture.install(context);
    for (const name of ['core/taxonomy-analysis-session-api-routing.js',
        'api/relations-api.js', 'relations/taxonomy-relations.js']) vm.runInContext(source(name), context);
    return {...f, window, requests, table, timers, text: () => {
        function collect(node) {return node.textContent + node.innerHTML + node.children.map(collect).join(' ');}
        return collect(table);
    }, button: () => table.querySelectorAll('button').find(button => button.textContent === 'relations.projection.rebuild')};
}
const projectionStatus = overrides => ({repositoryId: 'repository-A', workspaceId: 'workspace-A', branch: 'draft',
    operationStatus: 'INSPECTED', readinessState: 'NOT_BUILT', currentHeadCommit: 'a'.repeat(40),
    projectedCommit: null, relationCount: 0, pendingRecoveries: [], ...overrides});
const readinessResponse = status => jsonResponse(status, 200, {ETag: '"' + status.currentHeadCommit + '"'});
async function unavailableProjection(f, status = projectionStatus()) {
    f.window.TaxonomyRelations.loadRelations(); await tick();
    f.requests[0].resolve(new Response(null, {status: 409, headers: {'X-Taxonomy-Relation-Projection-State': status.readinessState}}));
    await tick();
    assert.equal(f.requests.length, 2, 'an unavailable projection must inspect readiness');
    f.requests[1].resolve(readinessResponse(status)); await tick();
    assert.ok(f.button(), 'a verified missing/stale projection offers recovery');
}

test('projection recovery uses current head, pinned context and canonical CSRF transport with one POST', async () => {
    const f = projectionFixture(); await unavailableProjection(f);
    assert.match(f.text(), /relations\.projection\.not\.built/);
    assert.match(f.text(), /repository-A.*workspace-A.*draft/);
    const button = f.button(); const first = button.click(), second = button.click(); await tick();
    assert.equal(f.requests.length, 3, 'duplicate clicks share the readiness/rebuild flight');
    const fresh = projectionStatus({readinessState: 'STALE', currentHeadCommit: 'b'.repeat(40)});
    f.window.__TaxonomyAnalysisSessionContext.runtime.workspaceId = 'workspace-B';
    f.requests[2].resolve(readinessResponse(fresh)); await tick();
    const rebuild = f.requests[3];
    for (const request of [f.requests[2], rebuild]) {
        const target = new URL(request.url, 'https://example.test');
        assert.equal(target.searchParams.get('repositoryId'), 'repository-A');
        assert.equal(target.searchParams.get('workspaceId'), 'workspace-A');
        assert.equal(target.searchParams.get('branch'), 'draft');
    }
    assert.equal(rebuild.options.headers.get('If-Match'), '"' + fresh.currentHeadCommit + '"');
    assert.equal(rebuild.options.headers.get('X-Taxonomy-Workspace-Id'), 'workspace-A');
    assert.equal(rebuild.options.headers.get('X-CSRF-TOKEN'), 'csrf-fixture');
    assert.equal(rebuild.options.credentials, 'same-origin');
    assert.equal(rebuild.options.method, 'POST');
    assert.equal(rebuild.options.body, undefined);
    rebuild.resolve(readinessResponse({...fresh, operationStatus: 'REBUILT', readinessState: 'READY'})); await tick();
    f.requests[4].resolve(jsonResponse([{sourceCode: 'CP.1', targetCode: 'BP.1', relationType: 'SUPPORTS', id: 1}]));
    await Promise.all([first, second]); await tick();
    assert.equal(f.requests.filter(request => request.options.method === 'POST').length, 1);
    assert.match(f.table.innerHTML, /CP\.1/);
    assert.doesNotMatch(f.table.innerHTML, /relations\.none/);
    assert.equal(f.timers.size, 0);
});

test('changed projection context prevents recovery and a moved Git head remains an error, never an empty table', async () => {
    for (const changedContext of [true, false]) {
        const f = projectionFixture(); await unavailableProjection(f);
        const click = f.button().click(); await tick();
        f.requests[2].resolve(readinessResponse(projectionStatus(changedContext ? {branch: 'other-branch'} : {})));
        await tick();
        if (!changedContext) f.requests[3].resolve(new Response(null, {status: 412}));
        await click; await tick();
        assert.equal(f.requests.filter(request => request.options.method === 'POST').length, changedContext ? 0 : 1);
        assert.match(f.text(), /relations\.projection\.changed/);
        assert.doesNotMatch(f.text(), /relations\.none/);
        assert.equal(f.table.getAttribute('aria-busy'), 'false');
    }
});

test('unavailable readiness, forbidden rebuild and pending verification stay distinct from empty relations', async () => {
    for (const state of ['readiness-forbidden', 'rebuild-forbidden', 'rebuild-pending']) {
        const f = projectionFixture();
        if (state === 'readiness-forbidden') {
            f.window.TaxonomyRelations.loadRelations(); await tick();
            f.requests[0].resolve(new Response(null, {status: 409, headers: {'X-Taxonomy-Relation-Projection-State': 'NOT_BUILT'}})); await tick();
            assert.equal(f.requests.length, 2);
            f.requests[1].resolve(new Response(null, {status: 403})); await tick();
            assert.match(f.text(), /relations\.projection\.check\.failed/);
            assert.equal(f.button(), undefined);
        } else {
            await unavailableProjection(f);
            const click = f.button().click(); await tick();
            f.requests[2].resolve(readinessResponse(projectionStatus())); await tick();
            f.requests[3].resolve(state === 'rebuild-forbidden' ? new Response(null, {status: 403})
                : jsonResponse(projectionStatus({operationStatus: 'RECOVERY_RECONCILIATION_PENDING'}), 202));
            await click; await tick();
            assert.match(f.text(), state === 'rebuild-forbidden' ? /relations\.projection\.rebuild\.failed/ : /relations\.projection\.pending/);
            assert.equal(f.requests.length, 4, 'failed or pending recovery must not render an unchecked relation count');
        }
        assert.doesNotMatch(f.text(), /relations\.none/);
        assert.equal(f.table.getAttribute('aria-busy'), 'false');
    }
});

test('relation refresh keeps the newest valid empty list and rejects malformed success without showing emptiness', async () => {
    for (const oldFails of [false, true]) {
        const f = projectionFixture();
        const older = f.window.TaxonomyRelations.loadRelations();
        const newer = f.window.TaxonomyRelations.loadRelations(); await tick();
        f.requests[1].resolve(jsonResponse([])); await newer;
        f.requests[0].resolve(oldFails
            ? new Response(null, {status: 409, headers: {'X-Taxonomy-Relation-Projection-State': 'NOT_BUILT'}})
            : jsonResponse([{sourceCode: 'STALE', targetCode: 'BP.1', relationType: 'SUPPORTS', id: 1}]));
        await older;
        assert.match(f.text(), /relations\.none/);
        assert.doesNotMatch(f.text(), /STALE|relations\.load\.failed/);
        assert.equal(f.requests.length, 2);
    }
    const f = projectionFixture(), invalid = f.window.TaxonomyRelations.loadRelations(); await tick();
    f.requests[0].resolve(jsonResponse(null)); await invalid;
    assert.match(f.text(), /relations\.load\.failed/);
    assert.doesNotMatch(f.text(), /relations\.none/);
});

test('READY disagreement allows one automatic relation refresh per user load and then requires manual Retry', async () => {
    const f = projectionFixture();
    let loading = f.window.TaxonomyRelations.loadRelations();
    for (let attempt = 0; attempt < 2; attempt++) {
        const offset = attempt * 4;
        await tick();
        for (let step = 0; step < 4; step++) {
            assert.equal(f.requests.length, offset + step + 1);
            f.requests[offset + step].resolve(step % 2
                ? readinessResponse(projectionStatus({readinessState: 'READY'}))
                : new Response(null, {status: 409, headers: {'X-Taxonomy-Relation-Projection-State': 'STALE'}}));
            await tick();
        }
        assert.equal(f.requests.length, offset + 4, 'persistent disagreement must not start a third list request');
        await loading;
        assert.equal(f.table.getAttribute('aria-busy'), 'false');
        assert.match(f.text(), /relations\.projection\.unavailable/);
        assert.doesNotMatch(f.text(), /relations\.none/);
        assert.equal(f.button(), undefined, 'READY does not offer a rebuild');
        const retry = f.table.querySelector('button');
        assert.ok(retry && !retry.disabled, 'manual status refresh remains available');
        if (attempt === 0) loading = retry.click();
    }
});


test('taxonomy selection updates the visible graph without navigating or stealing keyboard focus', async () => {
    const f = graphEntryFixture();
    await f.window.TaxonomyGraph.openGraphExplorer('CP.1');
    f.document.getElementById('graphMaxHops').value = '3';
    await f.document.getElementById('graphDownstreamBtn').fire('click');
    const diagram = f.element('svg'); diagram.focus();
    assert.equal(typeof f.window.TaxonomyGraph.selectNode, 'function');
    f.window.TaxonomyGraph.selectNode(' BP-1040 '); await tick();
    assert.equal(f.document.getElementById('graphNodeInput').value, 'BP-1040');
    assert.equal(f.document.activeElement, diagram);
    assert.equal(f.requests.at(-1).kind, 'downstream');
    assert.deepEqual({...f.requests.at(-1).options}, {code:'BP-1040',hops:3,context:selectedGraphContext});
    assert.match(f.document.getElementById('graphResultContext').innerHTML, /BP-1040/);
    const count = f.requests.length;
    f.window.TaxonomyGraph.selectNode('BP-1040'); await tick();
    assert.equal(f.requests.length, count, 'Repeated selection must not duplicate a query');
    f.requests.at(-1).resolve({originNodeCode:'BP-1040',neighbors:[],traversedRelationships:[],notes:[],evidence:graphEvidence}); await tick();
    const rendered = f.graph.innerHTML;
    f.requests[0].resolve({originNodeCode:'CP.1',neighbors:[],traversedRelationships:[],notes:[],evidence:graphEvidence}); await tick();
    assert.equal(f.graph.innerHTML, rendered, 'An old result must not replace the selected node');
});

test('selection while graph is hidden defers its query until graph activation', async () => {
    const f = graphEntryFixture();
    assert.equal(typeof f.window.TaxonomyGraph.selectNode, 'function');
    f.window.TaxonomyGraph.selectNode('UA-1000');
    assert.equal(f.requests.length, 0);
    assert.equal(f.window.location.hash, '#analyze');
    assert.equal(f.document.getElementById('graphNodeInput').value, 'UA-1000');
    f.document.getElementById('tab-graph').classList.remove('d-none');
    f.document.fire('taxonomy:page-activated', {detail:{page:'graph'}}); await tick();
    assert.equal(f.requests.length, 1);
    assert.deepEqual({...f.requests[0].options}, {code:'UA-1000',hops:2,context:selectedGraphContext});
    f.document.fire('taxonomy:page-activated', {detail:{page:'graph'}}); await tick();
    assert.equal(f.requests.length, 1);
});

test('graph selection follows the active result rather than unsent input and retries after invalidation', async()=>{
    const f=graphEntryFixture();
    await f.window.TaxonomyGraph.openGraphExplorer('CP.1');
    f.document.getElementById('graphNodeInput').value='BP-1040';
    f.window.TaxonomyGraph.selectNode('BP-1040'); await tick();
    assert.equal(f.requests.at(-1).options.code,'BP-1040');
    f.document.fire('taxonomy:analysis-invalidated');
    const count=f.requests.length;
    f.window.TaxonomyGraph.selectNode('BP-1040'); await tick();
    assert.equal(f.requests.length,count+1);
    assert.notEqual(f.document.getElementById('graphResultsArea').style.display,'none');
});

test('linked graph selection retains enriched failure mode and its hop depth', async()=>{
    const f=graphEntryFixture();
    f.document.getElementById('tab-graph').classList.remove('d-none');
    f.document.getElementById('graphMaxHops').value='3';
    await f.document.getElementById('graphEnrichedFailureBtn').fire('click'); await tick();
    assert.equal(f.requests.at(-1).kind,'enriched');
    assert.deepEqual({...f.requests.at(-1).options},{code:'CP.1',hops:3,context:selectedGraphContext});
    f.window.TaxonomyGraph.selectNode('BP-1040'); await tick();
    assert.equal(f.requests.at(-1).kind,'enriched');
    assert.deepEqual({...f.requests.at(-1).options},{code:'BP-1040',hops:3,context:selectedGraphContext});
});

function guidanceFixture(search = '') {
    const f=dom(), calls=[];
    for(const id of ['analysisNextSteps','analysisNextStepText','businessText','analysisReformulationHint',
        'analysisReformulationAction','analysisLensAction','architectureLensAction',
        'analysisClarifyAction','analysisReanalyzeAction','analysisGuideError','statusArea','relationSearchReportPanel',
        'architectureNextStepsAction','analysisNextStepsHeading','analyzeBtn']) f.element('div',id);
    f.document.getElementById('businessText').value='Arbeitsschutz';
    const state={lastAnalyzedText:'Arbeitsschutz',lastAnalysisStatus:'PARTIAL',
        analysisRecovery:{state:'COMPLETED_WITH_GAPS',openQuestions:[{key:'CI',error:'ROOT_UNRESOLVED: Which unit approves?'}]}};
    const window={TaxonomyState:state, location:{search,assign:url=>calls.push(['navigate',url])},
        TaxonomyI18n:{t:key=>key,resolveUrl:path=>'/taxonomy'+path},
        TaxonomyArchitectureWorkspace:{open:async(kind,options)=>{calls.push(['architecture',kind,options||null]);return true;},
            openLens:()=>calls.push(['lens'])},
        TaxonomyAnalysisSession:{state:()=>({ready:true}),saveNow:async()=>true,addAsRequirement:options=>calls.push(['save-requirement',options])},
        TaxonomyAnalysisRecovery:{open:()=>calls.push(['clarify']),startManagedAnalysis:()=>calls.push(['managed']),
            startPlan:()=>({kind:state.lastAnalyzedText !== f.document.getElementById('businessText').value ? 'NEW' : 'REUSE'})}};
    f.document.getElementById('analyzeBtn').addEventListener('click',()=>calls.push(['analyze']));
    vm.runInNewContext(source('core/taxonomy-requirement-evidence.js'),{window});
    vm.runInNewContext(source('core/taxonomy-analysis-guidance.js'),{window,document:f.document,URLSearchParams,
        MutationObserver:class{observe(){}}});
    return {...f,window,state,calls};
}

test('local cancellation distinguishes an outstanding server stop from a confirmed cancellation', () => {
    const f = guidanceFixture();
    f.state.lastAnalysisStatus = 'CANCELLED';
    f.state.analysisRecovery.state = 'RUNNING';
    f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'OBSERVE',message:'Open saved status.'});
    f.document.fire('taxonomy:view-rendered');
    assert.match(f.document.getElementById('analysisNextStepText').textContent, /guide\.cancelPending /);
    f.state.analysisRecovery.state = 'CANCELLED';
    f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'OBSERVE',message:'The run was cancelled.'});
    f.document.fire('taxonomy:view-rendered');
    assert.match(f.document.getElementById('analysisNextStepText').textContent, /run was cancelled/);
});

test('a recorded model timeout gives the user a concrete cause and prioritizes the status action', () => {
    const f = guidanceFixture();
    f.window.TaxonomyI18n.t = (key, ...values) => [key, ...values].join(' ');
    f.state.analysisRecovery.openQuestions = ['BP', 'IP', 'UA'].map(code => ({
        nodes: [code], error: 'CUSTOM_OPENAI API call timed out after 30s. See preferences.'
    }));
    f.document.fire('taxonomy:view-rendered');
    assert.match(f.document.getElementById('analysisNextStepText').textContent, /guide\.modelTimeout 30/);
    assert.equal(f.document.getElementById('analysisClarifyAction').classList.contains('btn-primary'), true);
    f.state.analysisRecovery.openQuestions.push({nodes: ['CI'], error: 'Model connection lost'});
    f.document.fire('taxonomy:view-rendered');
    assert.doesNotMatch(f.document.getElementById('analysisNextStepText').textContent, /modelTimeout/);
    assert.equal(f.document.getElementById('analysisReanalyzeAction').classList.contains('btn-primary'), true);
});

test('completed scope guidance identifies what is actually available to review', () => {
    const f = guidanceFixture();
    f.state.analysisRecovery = null;
    f.state.lastAnalysisStatus = 'SUCCESS';
    f.window.TaxonomyI18n.t = (key, ...values) => [key, ...values].join(' ');
    const message = () => {
        f.document.fire('taxonomy:view-rendered');
        return f.document.getElementById('analysisNextStepText').textContent;
    };
    assert.equal(message(), 'analysis.guide.completeWithoutArchitecture analysis.guide.noView');
    f.state.currentArchView = {title: 'Saved view without recorded counts'};
    assert.equal(message(), 'analysis.guide.completeWithoutArchitecture analysis.guide.noView');
    f.state.currentArchView = {includedElements: [], includedRelationships: []};
    assert.equal(message(), 'analysis.guide.completeWithoutArchitecture analysis.guide.inventory 0 0');
    f.state.lastAnalysisScope = {mode: 'TAXONOMIES_ONLY'};
    assert.match(message(), /guide\.taxonomyComplete /);
    f.state.lastAnalysisScope.mode = 'FULL';
    f.state.currentArchView.includedElements.push({nodeCode: 'IP-1000'});
    assert.match(message(), /guide\.complete /);
});

test('partial analysis guides clarification and explicit project promotion with an in-page lens', async()=>{
    const f=guidanceFixture('?workspaceScopeKey=private-alice&branch=feature');
    f.state.currentNodeAssessments={CI:[{evidenceStatus:'UNRESOLVED',question:'Which unit approves?',questionOwner:'REQUIREMENT_AUTHOR'}]};
    f.document.fire('taxonomy:view-rendered');
    assert.equal(f.document.getElementById('analysisNextStepText').textContent,'analysis.guide.partial analysis.guide.noView');
    assert.equal(f.document.getElementById('analysisClarifyAction').textContent,'analysis.guide.clarify');
    assert.equal(f.document.getElementById('analysisLensAction').href,'#architecture');
    await f.document.getElementById('analysisClarifyAction').fire('click');
    await f.document.getElementById('analysisReformulationAction').fire('click');
    assert.equal(JSON.stringify(f.calls),JSON.stringify([['clarify'],['save-requirement',{preserveDraft:true}]]));
    assert.equal(f.document.getElementById('businessText').value,'Arbeitsschutz');
    assert.equal(f.document.getElementById('analysisReformulationHint').textContent,'analysis.guide.unsaved');
});

test('technical recovery diagnostics and architecture-owned questions guide review without asking for rewording', () => {
    const f = guidanceFixture();
    const message = f.document.getElementById('analysisNextStepText');
    const action = f.document.getElementById('analysisClarifyAction');
    assert.match(message.textContent, /guide\.unfinished/,
        'An error prefix alone does not establish that the requirement needs clarification');
    f.state.analysisRecovery.openQuestions = [{key:'relation',nodes:['CI-1'],error:'RELATION_UNRESOLVED: Which service implements authentication?'}];
    f.state.currentRelationSearchReport = {result:{unfinished:[{reason:'UNRESOLVED',targets:['CI-1'],
        question:'Which service implements authentication?',questionOwner:'ARCHITECTURE'}]}};
    f.document.fire('taxonomy:view-rendered');
    assert.match(message.textContent, /guide\.unfinished/);
    assert.equal(action.textContent, 'analysis.guide.status');
    f.state.currentRelationSearchReport.result.unfinished[0].questionOwner = 'REQUIREMENT_AUTHOR';
    f.document.fire('taxonomy:view-rendered');
    assert.match(message.textContent, /guide\.partial/);
    assert.equal(action.textContent, 'analysis.guide.clarify');
});

test('editing the wording while recovery owns the next action opens status without starting another run', async () => {
    for (const [state, outcomeUncertain, message] of [
        ['PAUSED', false, 'The saved analysis is paused. Your selection is kept.'],
        ['COMPLETED_WITH_GAPS', true, 'The current run is unresolved. Your selection is kept.']
    ]) {
        const f = guidanceFixture();
        const input = f.document.getElementById('businessText');
        const action = f.document.getElementById('analysisReanalyzeAction');
        Object.assign(f.state.analysisRecovery, {state,openQuestions:[{key:'CI',outcomeUncertain}]});
        f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'OBSERVE',message});
        for (const wording of ['New wording', '']) {
            input.value = wording;
            f.document.fire('taxonomy:analysis-recovery-updated');
            assert.equal(action.hidden, false);
            assert.equal(action.disabled, false);
            assert.equal(action.textContent, 'analysis.guide.status');
            assert.equal(f.document.getElementById('analysisNextStepText').textContent, message);
            assert.equal(f.document.getElementById('analysisReformulationAction').title, message);
            await action.fire('click');
            assert.deepEqual(f.calls.splice(0), [['clarify']]);
            assert.equal(input.value, wording);
            assert.equal(f.state.lastAnalyzedText, 'Arbeitsschutz');
        }
    }
});

test('an invalid start plan explains the issue and never offers analysis of edited wording', async () => {
    const f = guidanceFixture();
    const action = f.document.getElementById('analysisReanalyzeAction');
    f.document.getElementById('businessText').value = 'New wording';
    f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'INVALID',message:'Select a taxonomy.'});
    f.document.fire('taxonomy:analysis-selection-changed');
    assert.equal(action.hidden, true);
    assert.equal(f.document.getElementById('analysisNextStepText').textContent, 'Select a taxonomy.');
    await action.fire('click');
    assert.deepEqual(f.calls, []);
});

test('a conflicting or rejected continuation delegates the status action to retained recovery', async () => {
    const f = guidanceFixture();
    const action = f.document.getElementById('analysisReanalyzeAction');
    for (const kind of ['CONFLICT', 'REVIEW']) {
        f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind,message:'Check the retained analysis.'});
        f.document.fire('taxonomy:analysis-recovery-updated');
        assert.equal(action.textContent, 'analysis.guide.status');
        await action.fire('click');
        assert.deepEqual(f.calls.splice(0), [['managed']],
            'The main analysis button can open manual scoring instead of the saved analysis status');
    }
});

test('saved requirement navigation waits for successful draft saving and preserves exact source selection', async()=>{
    const f=guidanceFixture('?projectId=7&requirementId=9&snapshot=snapshot-4&branch=review');
    const button=f.document.getElementById('analysisReformulationAction');
    assert.equal(button.href,'/taxonomy/projects/7/requirements/9?branch=review&snapshot=snapshot-4#reformulationOffers');
    f.window.TaxonomyAnalysisSession.saveNow=async()=>false;
    await button.fire('click');await tick();
    assert.deepEqual(f.calls,[]);
    assert.equal(f.document.getElementById('analysisGuideError').hidden,false);
    f.window.TaxonomyAnalysisSession.saveNow=async()=>true;
    await button.fire('click');await tick();
    assert.deepEqual(f.calls,[['navigate','/taxonomy/projects/7/requirements/9?branch=review&snapshot=snapshot-4#reformulationOffers']]);
});

test('reviewing the architecture result waits for accepted navigation before moving keyboard focus', async () => {
    for (const allowed of [true, false]) {
        const f = guidanceFixture();
        const link = f.document.getElementById('architectureNextStepsAction');
        const heading = f.document.getElementById('analysisNextStepsHeading');
        let resolveNavigation;
        f.window.navigateToPage = page => {
            assert.equal(page, 'analyze');
            return new Promise(resolve => { resolveNavigation = resolve; });
        };
        link.focus();
        const click = link.fire('click');
        assert.equal(f.document.activeElement, link);
        resolveNavigation(allowed);
        await click;
        await tick();
        assert.equal(f.document.activeElement, allowed ? heading : link);
    }
});

test('lens delegates the current analysis to its workspace without copying obsolete URL pins', async()=>{
    for (const search of ['', '?workspaceScopeKey=obsolete&branch=review']) {
        const f=guidanceFixture(search);
        f.window.TaxonomyAnalysisSession.state=()=>({ready:true,workspaceId:'workspace-a'});
        f.document.fire('taxonomy:view-rendered');
        assert.equal(f.document.getElementById('analysisLensAction').href,'#architecture');
        await f.document.getElementById('analysisLensAction').fire('click');await tick();
        assert.deepEqual(f.calls,[['architecture','analysis',null],['lens']]);
        assert.equal(f.window.location.search,search,'No external navigation or URL pin rewrite');
        f.window.TaxonomyAnalysisSession.state=()=>({ready:true,workspaceId:null});
        f.document.fire('taxonomy:view-rendered');
        assert.equal(f.document.getElementById('analysisLensAction').getAttribute('aria-disabled'),'true','Shared unsaved evidence stays guarded');
    }
});

test('stale, running and unresolved workspace states disable unsafe reformulation without hiding its entry', async()=>{
    for(const condition of ['stale','running','unavailable']){
        const f=guidanceFixture('?projectId=7&requirementId=9');
        if(condition==='stale') f.document.getElementById('businessText').value='New wording';
        if(condition==='running') f.state.lastAnalysisStatus='IN_PROGRESS';
        if(condition==='unavailable') f.window.TaxonomyAnalysisSession.state=()=>({ready:false});
        f.document.fire('taxonomy:view-rendered');
        const button=f.document.getElementById('analysisReformulationAction');
        assert.equal(button.getAttribute('aria-disabled'),'true');
        assert.equal(button.hidden,false);
        await button.fire('click');
        assert.deepEqual(f.calls,[]);
        assert.equal(f.document.getElementById('analysisNextStepText').textContent,'analysis.guide.'+condition);
        if(condition==='stale'){
            await f.document.getElementById('analysisReanalyzeAction').fire('click');
            assert.deepEqual(f.calls,[['analyze']]);
        }
    }
});

test('partial imported evidence without recovery opens its retained report', async()=>{
    const f=guidanceFixture();f.state.analysisRecovery=null;
    f.document.fire('taxonomy:view-rendered');
    assert.equal(f.document.getElementById('analysisNextStepText').textContent,'analysis.guide.report analysis.guide.noView');
    assert.equal(f.document.getElementById('analysisClarifyAction').textContent,'analysis.guide.openReport');
    await f.document.getElementById('analysisClarifyAction').fire('click');
    assert.equal(f.document.activeElement,f.document.getElementById('relationSearchReportPanel'));
    assert.deepEqual(f.calls,[]);
    assert.equal(f.document.getElementById('analysisNextStepText').textContent,'analysis.guide.report analysis.guide.noView');
});

test('shared lens navigation requires an empty evidence-free draft and needs no nonexistent draft endpoint',async()=>{
    const f=guidanceFixture();
    f.window.TaxonomyAnalysisSession.state=()=>({ready:true,workspaceId:null});
    let meaningful=true;
    f.window.__TaxonomyAnalysisSessionContext={currentPayload:()=>({}),meaningful:()=>meaningful};
    f.window.TaxonomyAnalysisSession.saveNow=async()=>{throw Error('No shared draft endpoint');};
    f.document.fire('taxonomy:view-rendered');
    const button=f.document.getElementById('analysisLensAction');
    assert.equal(button.getAttribute('aria-disabled'),'true');
    assert.equal(f.document.getElementById('analysisNextStepText').textContent,'analysis.guide.workspace');
    await button.fire('click');assert.deepEqual(f.calls,[]);
    meaningful=false;f.document.getElementById('businessText').value='';f.state.lastAnalyzedText=null;
    f.document.fire('taxonomy:view-rendered');
    await button.fire('click');await tick();
    assert.deepEqual(f.calls,[['architecture','analysis',null],['lens']]);
});

test('editor transport pins shared and private contexts independently of another tab',async()=>{
    const calls=[];
    const window={TaxonomyApiClient:{getJson:async url=>calls.push(url)}};
    vm.runInNewContext(source('api/architecture-editor-api.js'),{window,URLSearchParams});
    for(const scope of ['__shared__','workspace-a']){
        await window.ArchitectureEditorApi.load({workspaceScopeKey:scope});
        const url=new URL(calls.at(-1),'https://example.test');
        assert.equal(url.searchParams.has('workspaceId'),true);
        assert.equal(url.searchParams.get('workspaceId'),scope==='__shared__'?'':scope);
    }
});

test('ADMBw assessment pins the exact checkpoint, workspace and C1–S1 view', async()=>{
    const calls=[];
    const window={
        TaxonomyApiClient:{getJson:async (url, policy)=>calls.push({url, policy})},
        TaxonomyI18n:{resolveUrl:path=>'/Taxonomy'+path}
    };
    vm.runInNewContext(source('api/architecture-editor-api.js'),{window,URLSearchParams});
    const api=window.ArchitectureEditorApi, commit='a1'.repeat(20);
    const context={repositoryId:'repo-a',workspaceScopeKey:'workspace-a',branch:'main',commit,revision:4};
    await api.admbwAssessment(context,'WARN','warning');
    const request=new URL(calls[0].url,'https://example.test');
    const download=new URL(api.admbwUrl(context,'WARN','warning'),'https://example.test');
    assert.equal(request.pathname,'/api/architecture/editor.admbw.json');
    assert.equal(download.pathname,'/Taxonomy/api/architecture/editor.admbw.json');
    assert.equal(request.search,download.search);
    assert.equal(request.searchParams.get('commit'),commit);
    assert.equal(request.searchParams.get('workspaceId'),'workspace-a');
    assert.equal(request.searchParams.get('projectCode'),'WARN');
    assert.equal(request.searchParams.get('viewId'),'warning');
    assert.equal(request.searchParams.has('revision'),false);
    assert.equal(calls[0].policy.pinnedWorkspaceId,'workspace-a');
});

test('native ADMBw export uploads the basis for the same exact checkpoint and checks download provenance', async()=>{
    const calls=[];
    const commit='a1'.repeat(20), basis=new Uint8Array([1,2,3]), output=new Uint8Array([4,5,6]);
    const mediaType='application/vnd.sparx.qea';
    const headers=new Map([['X-Taxonomy-Commit',commit],['Content-Type',mediaType]]);
    const window={
        TaxonomyApiClient:{requestBlob:async (url, init, policy)=>{
            calls.push({url,init,policy});
            return {response:{headers},blob:output};
        }},
        TaxonomyI18n:{t:key=>key}
    };
    vm.runInNewContext(source('api/architecture-editor-api.js'),{window,URLSearchParams});
    const api=window.ArchitectureEditorApi, root='{20000000-0000-0000-0000-000000000001}';
    const context={repositoryId:'repo-a',workspaceScopeKey:'workspace-a',branch:'draft',commit,revision:4};
    assert.equal(await api.admbwQea(context,'WARN','warning',root,basis),output);
    const request=new URL(calls[0].url,'https://example.test');
    assert.equal(request.pathname,'/api/architecture/editor.admbw.qea');
    assert.equal(request.searchParams.get('repositoryId'),'repo-a');
    assert.equal(request.searchParams.get('commit'),commit);
    assert.equal(request.searchParams.get('workspaceId'),'workspace-a');
    assert.equal(request.searchParams.get('branch'),'draft');
    assert.equal(request.searchParams.get('projectCode'),'WARN');
    assert.equal(request.searchParams.get('viewId'),'warning');
    assert.equal(request.searchParams.get('rootPackageGuid'),root);
    assert.equal(request.searchParams.has('revision'),false);
    assert.equal(calls[0].init.method,'POST');
    assert.equal(calls[0].init.headers['Content-Type'],mediaType);
    assert.equal(calls[0].init.body,basis);
    assert.equal(calls[0].policy.pinnedWorkspaceId,'workspace-a');
    assert.equal(calls[0].policy.retries,0);
    headers.set('X-Taxonomy-Commit','b2'.repeat(20));
    await assert.rejects(api.admbwQea(context,'WARN','warning',root,basis),/editor.admbw.qeaUnexpected/);
});

test('explicit cancellation releases guidance actions and records a partial result', ()=>{
    const f=guidanceFixture();
    f.state.lastAnalysisStatus='IN_PROGRESS';
    f.element('span','analyzeSpinner');
    const runtime={activeAnalysisControllers:new Set([{}])};
    const context={S:f.state,runtime,language:()=> 'en',text:key=>key,
        showActionAlert(){},queueSave(){},cancelDerivedRequests(){
            runtime.activeAnalysisControllers.clear();
            f.document.getElementById('analyzeSpinner').classList.add('d-none');
        }};
    f.window.__TaxonomyAnalysisSessionContext=context;
    vm.runInNewContext(source('core/taxonomy-analysis-session-ui.js'),{window:f.window,document:f.document,
        CustomEvent:class{constructor(type){this.type=type;}}});
    const originalDispatch=f.document.dispatchEvent;
    f.document.dispatchEvent=event=>{originalDispatch(event);f.document.fire(event.type,event);};
    context.cancelCurrentAnalysis();
    assert.equal(f.state.lastAnalysisStatus,'CANCELLED');
    assert.equal(f.document.getElementById('analysisLensAction').getAttribute('aria-disabled'),'false');
    assert.equal(f.document.getElementById('analysisNextStepText').textContent,'analysis.guide.cancelled analysis.guide.noView');
    assert.equal(f.document.getElementById('analysisClarifyAction').textContent,'analysis.guide.status');
});

test('reformulation promotion preserves draft evidence and stops before creation when saving fails', async()=>{
    for(const projects of [[{id:7,title:'Safety'}],[]]) for(const saved of [true,false]){
        const f=dom(),calls=[],reviews=[],mutations=[];
        f.document.readyState='loading';
        const input=f.element('textarea','businessText');input.value='Arbeitsschutz';
        const evidence={scores:{CI:80},businessText:input.value,sourceDocument:{id:14,originalText:'Source evidence'}};
        const context={S:{},runtime:{},text:key=>key,language:()=> 'en',businessTextElement:()=>input,
            currentPayload:()=>evidence,comparable:value=>JSON.stringify(value),meaningful:()=>true,
            saveDraft:async()=>{calls.push('save');return saved;},
            resetDraft:async()=>{calls.push('reset');},invalidate:()=>calls.push('invalidate'),showActionAlert(){},
            jsonRequest:async(path,options)=>{
                if(options.method==='GET')return path==='/api/projects'?projects:[];
                calls.push(path);throw Error('Promotion must use the atomic lifecycle command');
            }};
        const attached=new WeakMap();
        const window={__TaxonomyAnalysisSessionContext:context,location:{assign:url=>calls.push(url)},
            TaxonomyI18n:{resolveUrl:path=>'/taxonomy'+path},
            TaxonomyRequirementIntake:{
                attach(form,options){attached.set(form,options);},
                async prepare(form,payload,projectId){
                    assert.equal(attached.get(form).textElement.value,'Arbeitsschutz');
                    assert.equal(payload.text,'Arbeitsschutz');
                    reviews.push({projectId,payload:JSON.parse(JSON.stringify(payload))});
                    return {choice:'NEW',projectId:projectId===null?null:Number(projectId),requirementId:null,
                        expectedVersionId:null,expectedContentHash:null,
                        inputHash:require('node:crypto').createHash('sha256').update(payload.text).digest('hex'),requirement:payload};
                },
                isCurrent(){return true;}
            },
            TaxonomyArchitectureLifecycle:{async saveRequirement(command){
                calls.push('/api/architecture/editor/requirements');mutations.push(JSON.parse(JSON.stringify(command)));
                return {projectId:7,requirementId:9,requirement:{id:9,projectId:7,currentVersion:{id:1,text:command.requirement.text}},
                    publication:{state:'CURRENT',context:{repositoryId:'fixture-architecture',workspaceScopeKey:'fixture-copy',branch:'draft',revision:2}}};
            }}};
        vm.runInContext(source('core/taxonomy-analysis-session-projects.js'),canonicalFixture.install({window,document:f.document,URLSearchParams}));
        window.TaxonomyAnalysisSession.addAsRequirement({preserveDraft:true});await tick();
        const form=f.all.find(node=>node.tagName==='form');form.reportValidity=()=>true;
        const select=f.all.find(node=>node.tagName==='select');if(select)select.value='7';
        await form.fire('submit');await tick();await tick();
        assert.equal(reviews.length,1);
        if(saved){
            assert.deepEqual(calls,['save','/api/architecture/editor/requirements','/taxonomy/projects/7/requirements/9']);
            assert.equal(mutations.length,1);
            assert.equal(mutations[0].choice,'NEW');
            assert.equal(mutations[0].requirement.text,'Arbeitsschutz');
            assert.equal(mutations[0].projectId,projects.length?7:null);
            assert.equal(Boolean(mutations[0].newProject),projects.length===0);
            if(!projects.length){assert.equal(mutations[0].newProject.title,'Arbeitsschutz');assert.equal(mutations[0].requirement.requirementKey,'REQ-001');}
        }else{assert.deepEqual(calls,['save']);assert.deepEqual(mutations,[]);}
        assert.equal(calls.includes('reset'),false,'preserveDraft retains the acknowledged source draft');
        assert.equal(calls.includes('invalidate'),false);
        assert.equal(input.value,'Arbeitsschutz');
        assert.deepEqual(evidence,{scores:{CI:80},businessText:'Arbeitsschutz',sourceDocument:{id:14,originalText:'Source evidence'}});
    }
});

function previewClock() {
    let now = 0, sequence = 0;
    const timers = new Map();
    return {
        Date: class extends Date { static now() { return now; } },
        now: () => now,
        setTimeout(fn, delay = 0) { const id = ++sequence; timers.set(id, {fn, at:now + delay}); return id; },
        clearTimeout(id) { timers.delete(id); },
        async advance(duration = 0) {
            const until = now + duration;
            await tick();
            for (;;) {
                const next = [...timers].filter(([, timer]) => timer.at <= until).sort((a,b) => a[1].at - b[1].at)[0];
                if (!next) break;
                const [id, timer] = next;
                timers.delete(id); now = timer.at; timer.fn(); await tick();
            }
            now = until;
            await tick();
        }
    };
}

function previewComponent(name, clock = previewClock()) {
    // Deliberately omit the document and all Taxonomy application services.
    const window = {};
    vm.runInNewContext(source('core/taxonomy-preview-' + name + '.js'), {window, AbortController, URLSearchParams, ...clock});
    return window['TaxonomyPreview' + name[0].toUpperCase() + name.slice(1)];
}

test('a withdrawn preview keeps ordinary hits for reflow but cannot reattach to another request or context', () => {
    let text = 'consultations', context = 'catalogue 1';
    const selection = previewComponent('query').createSelection({readText:() => text,readContext:() => context});
    const model = {nodes:[{code:'BP',score:0}, {code:'A',architectureCandidate:true}, {code:'root'}]};
    selection.select();
    const displayed = selection.accept(model, ['BP'], context);
    assert.deepEqual(displayed.map(item => item.code), ['BP','A']);
    selection.withdraw();
    assert.equal(selection.reattach(), true);
    assert.equal(selection.confirmed, model);
    selection.withdraw();
    text += ' abroad';
    const editing = selection.select();
    assert.equal(editing.canRetain(false), true);
    assert.equal(editing.canRetain(true), false, 'fragment offsets belong to the exact submitted text');
    assert.equal(selection.reattach(), false);
    assert.equal(selection.confirmed, null);
    context = 'catalogue 2';
    assert.equal(selection.select().canRetain(false), false);
});

test('a reconnected preview applies only the latest buffered update and removes it when the run stops matching', () => {
    const review = previewComponent('review'), shown = [];
    const source = {text:'test', active:true, canReview:true, open:true, loading:true, basis:'b', matches:() => true};
    const request = {businessText:'test', candidateReview:true, expectedCommit:'c',expectedCatalogueRevision:'r'};
    const state = {analysisRecovery:{id:'local',state:'RUNNING'}, recoveryContext:{id:'local', request, workspaceId:'a',confirmed:true}};
    const session = {state, account:{username:'ana',analysisExecutionAllowed:true}, workspace:{workspaceId:'a',ready:true},
        recovery:{matchesReviewSelection:() => true}};
    const flow = review.create({source, session, projectCandidates:() => null, onProgressStart() {}, onStatus() {},
        applyReview:(scores, report, provisional) => shown.push([scores.BP?.relevance,provisional])});
    const update = sequence => ({sequence,status:'IN_PROGRESS',scores:{BP:sequence},details:{BP:{
        kind:'ROOT_RELEVANCE', effectiveRelevance:sequence}}});
    flow.presentRecoveredProgress('local',update(35));
    flow.presentRecoveredProgress('local',update(60));
    flow.presentRecoveredProgress('local',update(45));
    flow.presentRecoveredProgress('other',update(99));
    assert.deepEqual(shown, []);
    source.confirmed = {commit:'c',catalogueRevision:'r',nodes:[{code:'BP'}]};
    flow.reconcileProgress();
    flow.presentRecoveredProgress('local',update(60));
    assert.deepEqual(shown, [[0.6,true]]);
    session.workspace.workspaceId = 'other';
    flow.reconcileProgress();
    assert.deepEqual(shown, [[0.6,true],[undefined,false]]);
});

test('independent catalogue queries debounce and discard superseded responses even if the transport ignores abort', async () => {
    const clock = previewClock(), queries = previewComponent('query', clock), requests = [], results = [];
    const source = {scope:() => ({}), hasScope:() => true, search:() => '', model:() => ({expectedCommit:'latest'}),
        lifecycle:() => ({ready:async () => true}), workspace:() => ({ready:async () => true})};
    const options = {source, authorize:async () => true, isCurrent:() => true, onPermission() {}, onChange:assert.fail,
        debounce:20, interval:10, api:() => ({preview(payload, signal) {
            const response = deferred();
            requests.push({payload, signal, response});
            return response.promise;
        }}), onResult:data => results.push(data.label), onFailure:assert.fail};
    const left = queries.create(options), right = queries.create(options);
    const input = text => ({basis:text, scope:{taxonomyRoots:['BP']}, text, onStart() {}});
    left.schedule(input('first'));
    right.schedule(input('second'));
    await clock.advance(19);
    assert.equal(requests.length, 0);
    await clock.advance(1);
    left.schedule({...input('new'), immediate:true});
    assert.equal(requests[0].signal.aborted, true);
    assert.equal(requests[1].signal.aborted, false);
    await clock.advance(10);
    for (const index of [1,2,0]) {
        const {response, payload} = requests[index];
        response.resolve({commit:'latest', label:payload.businessText});
        await tick();
    }
    assert.deepEqual(results, ['second','new']);
    assert.equal(left.loading() || right.loading(), false);
});

test('preview explanation requests stay with the admitted model when the same node is requested again', async () => {
    const queries = previewComponent('query'), calls = [], labels = [], steps = [];
    const model = {nodes:[{code:'BP',architectureCandidate:true}],commit:'c1',catalogueRevision:'r1'};
    const explanations = queries.createExplanations({
        options:() => ({text:'source', roots:['BP'], provider:'LOCAL_LLM'}), isCurrent:selected => selected === model,
        api:() => ({justifyPreview(payload, signal) {
            const task = deferred();
            calls.push({payload, signal, task});
            return task.promise;
        }}), onResult:(code, label) => labels.push([code,label])
    });
    const request = () => explanations.request(model, 'BP', key => steps.push(key));
    const first = request();
    await request();
    assert.equal(calls.length, 1);
    explanations.cancel();
    assert.equal(calls[0].signal.aborted, true);
    const second = request();
    assert.equal(calls[1].payload.preview.expectedCommit, 'c1');
    calls[0].task.resolve({nodeCode:'BP',justification:'superseded'});
    calls[1].task.resolve({nodeCode:'BP',justification:'current'});
    await Promise.all([first,second]);
    assert.deepEqual(labels, [['BP','current']]);
    assert.deepEqual(steps, ['reason.generating','reason.generating',null]);
});

test('a live review job rejects foreign operations, reconciles once and never cancels a finished operation', () => {
    const review = previewComponent('review'), updates = [], finished = [], cancelled = [];
    let canonical = {};
    const options = {source:{commit:'c1',semanticRevision:7,catalogueRevision:'r1'}, scope:{repositoryId:'repo',branch:'draft'},
        current:() => true, canonical:() => canonical, reportFrom:result => result.report,
        onProgress:update => updates.push(update.sequence), onTerminal:update => updates.push(update.relationSearchReport),
        onChecking:assert.fail, onWithdraw:assert.fail};
    const job = review.createJob(options);
    assert.equal(job.bind('mine', () => cancelled.push('mine'), status => finished.push(status)), true);
    assert.equal(job.bind('another', assert.fail), false);
    job.present('another', {status:'IN_PROGRESS',sequence:1});
    job.present('mine', {status:'IN_PROGRESS',sequence:2});
    const result = {status:'SUCCESS', analysisOperationId:'mine', architectureView:canonical, report:'confirmed'};
    job.reconcile({...result, analysisOperationId:'another'});
    job.reconcile(result);
    job.reconcile(result);
    assert.deepEqual(updates, [2,'confirmed']);
    assert.deepEqual(finished, ['SUCCESS']);
    assert.equal(job.canOpenArchitecture(), true);
    canonical = {};
    assert.equal(job.canOpenArchitecture(), false);
    job.abort();
    const active = review.createJob(options);
    active.bind('next', () => cancelled.push('next'));
    active.abort();
    active.abort();
    assert.deepEqual(cancelled, ['next']);
});

test('an unbound synchronous start failure releases the live review while a bound lost response keeps its owner', async () => {
    const review = previewComponent('review'), released = [];
    let bound = false;
    const flow = review.create({
        source:{basis:'b',confirmed:{nodes:[]},matches:() => true},
        session:{recovery:{startManagedAnalysis(job) {
            if (bound) job.bind('accepted', assert.fail);
            throw new Error('lost response');
        }}},
        onStatus() {}, onProgressStart() {}, onUnbound:() => released.push(true)
    });
    assert.equal(flow.begin({manual:true}), false);
    assert.equal(flow.hasOwner, false);
    bound = true;
    assert.equal(flow.begin({manual:true}), true);
    await tick();
    assert.equal(flow.hasOwner, true);
    assert.deepEqual(released, [true]);
});

test('a queued live refinement coalesces callers and rejects stale or expired drafts before submission', async () => {
    const clock = previewClock(), refinement = previewComponent('refinement', clock), starts = [];
    const source = {readBasis:() => 'b', matches:value => value === 'b'};
    const workflow = refinement.create({source, review:{isCurrentOwner:() => false}, validate() {}, open() {},
        message:key => key, timeout:25, begin:options => { starts.push(options.manual); return true; }});
    const first = workflow.prepareAndRefine();
    assert.equal(first, workflow.prepareAndRefine());
    workflow.selectionChanged('c', true);
    await assert.rejects(first, /reason.changed/);
    const expired = assert.rejects(workflow.prepareAndRefine(), /unavailableRun/);
    await clock.advance(25);
    await expired;
    workflow.settle();
    assert.deepEqual(starts, []);
    const accepted = workflow.prepareAndRefine({manual:false});
    workflow.settle();
    assert.equal((await accepted).started, true);
    assert.deepEqual(starts, [false]);
});

function livePreviewFixture(withGraph = false, locale = 'de') {
    const f = dom(), clock = previewClock(), requests = [], preparations = [], jobs = [], imports = [], events = new Map();
    f.document.documentElement.lang = locale;
    const input = f.element('textarea','businessText'), panel = f.element('details','analysisPreview');
    const live = f.element('input','analysisPreviewLive');
    for (const id of ['Status','Results','Tree','Associations','Relationships','PreparedRelationships','Source','Retry',
        'Impact','ImpactNode','ImpactStatus','Components','Refine','Refinement','ArchitectureLink','Decision','AutoRefine','Graph','GraphButton','LayersButton','TreeButton','GraphFallback'])
        f.element(['Refine','Retry'].includes(id) ? 'button' : id === 'AutoRefine' ? 'input' : 'div','analysisPreview' + id);
    const el = suffix => f.document.getElementById('analysisPreview' + suffix);
    el('Results').hidden = true;
    f.element('button','analyzeBtn');
    f.element('select','providerSelect').value = 'CUSTOM_OPENAI';
    const account = {username:'carsten',analysisExecutionAllowed:true,architectureMutationAllowed:true};
    const selected = {scope:{taxonomyRoots:['BP'],mode:'FULL'}, workspaceId:'desk',
        source:{repositoryId:'repo',workspaceId:'desk',branch:'draft'}, model:{expectedSemanticRevision:4}};
    const hypothesis = {id:'prepared-1',preparationId:'preparation',catalogueRevision:'catalogue',
        sourceCode:'BP-1',targetCode:'BP-2',relationType:'USES',rationale:'Recorded relation',conditions:[],evidence:[]};
    const data = {method:'CATALOGUE_ONNX',catalogueRevision:'catalogue',semanticRevision:4,
        nodes:[{code:'BP',taxonomyRoot:'BP',parentCode:null,architectureCandidate:false},
            {code:'BP-1',taxonomyRoot:'BP',parentCode:'BP',score:80,nameEn:'Records',architectureCandidate:true},
            {code:'BP-2',taxonomyRoot:'BP',parentCode:'BP',score:null,nameEn:'Authentication',architectureCandidate:true,
                retrievalProvenance:'PREPARED_RELATION'}],associations:[],relationships:[],
        preparedFocus:{complete:true,hypotheses:[hypothesis]}};
    const window = {location:{hash:'#analyze',search:''},TaxonomyI18n:{t:(key,...args) => [key,...args].join(' ')},
        TaxonomyState:{currentScores:Object.freeze({saved:75})},
        TaxonomyRoleSurface:{ready:Promise.resolve(),getContext:() => account},
        TaxonomyAnalysisScope:{read() { if (!selected.scope) throw new Error('Select a taxonomy'); return selected.scope; }},
        TaxonomyAnalysisSession:{state:() => ({ready:true,workspaceId:selected.workspaceId})},
        TaxonomyArchitectureWorkflow:{getScope:() => selected.source},
        TaxonomyArchitectureLifecycle:{ready:async () => ({}),selectedAnalysisModel:() => selected.model},
        TaxonomyArchitectureWorkspace:{ready:async () => true},
        TaxonomyAnalysisRecovery:{startPlan:() => ({kind:'NEW'}),startManagedAnalysis(owner) {
            const job = {owner,cancelled:0}; jobs.push(job);
            owner.bind('run-' + jobs.length, () => job.cancelled++);
            return new Promise(() => {});
        }},
        TaxonomyProposalsApi:{fromPrepared(body, options) {
            const request = {body,...options,...deferred()}; imports.push(request); return request.promise;
        }},
        AnalysisApi:{preparePreview(payload, signal) { preparations.push({payload,signal});return Promise.resolve(); },
            preview(payload, signal) {
                const request = {payload,signal,at:clock.now(),...deferred()}; requests.push(request);return request.promise;
            }},
        addEventListener(name, fn) { if (!events.has(name)) events.set(name,[]); events.get(name).push(fn); }};
    const graphs=[];
    if(withGraph) {
        window.d3={};
        window.TaxonomyImpactMap={render(container,nodes,edges,options) {
            const graph={nodes,edges,options,updates:0,destroyed:false,active:true,
                update(nodes,edges){this.nodes=nodes;this.edges=edges;this.updates++;},
                setActive(value){
                    this.active=value;
                    if(value) this.activatedWith=Array.from(this.nodes,node=>node.nodeCode);
                },destroy(){this.destroyed=true;}};
            container.appendChild(f.document.createElement('svg'));graphs.push(graph);return graph;
        }};
    }
    runAnalysisModules(previewScripts, {window,document:f.document,AbortController,URLSearchParams,
        Date:clock.Date,setTimeout:clock.setTimeout,clearTimeout:clock.clearTimeout});
    return {...f,clock,input,panel,live,el,window,account,selected,data,requests,preparations,jobs,imports,graphs,
        textOf: function textOf(node) { return node.textContent + node.children.map(textOf).join(' '); },
        type: async (value, event = {}) => { input.value = value;await input.fire('input',event); },
        enable: async value => { input.value = value;live.checked = true;await live.fire('change');await clock.advance(); },
        resolve: async (request, value = data) => { request.resolve(value);await tick(); },
        fireWindow: async name => { for (const fn of events.get(name) || []) await fn(); }};
}

test('each fragment edition links only to files published up to that edition', async () => {
    const f = livePreviewFixture();
    f.element('input','analysisArchitectureFragments').checked = true;
    const panel = f.element('div','analysisPreviewFragments');
    const root = path.join(resources,'static/architecture-fragments');
    const links = new Map(), expected = [], matches = [];
    for (const version of readdirSync(root).sort((a,b) => a.localeCompare(b,'en',{numeric:true}))) {
        for (const file of readdirSync(path.join(root,version)).filter(name => name.endsWith('.xml'))) {
            links.set(file.slice(0,-4), '/architecture-fragments/' + version + '/' + file);
        }
        for (const [id, href] of links) {
            matches.push({version, id, status:'SUGGESTED'});
            expected.push(href);
        }
    }
    assert.ok(expected.length > 0);
    matches.push({version:'c3-fragments-v7', id:'../outside', status:'SUGGESTED'},
        {version:'c3-fragments-v999', id:'APPLICATION_DECISION', status:'SUGGESTED'});
    await f.enable('Published architecture');
    await f.resolve(f.requests[0], {...f.data, architectureFragments:matches});
    assert.deepEqual(panel.querySelectorAll('a').map(link => link.href), expected);
});

test('live affected requirements only opens a published checkpoint, even when drafts have the same parent', async () => {
    for (const publishedCheckpoint of [false, undefined, true]) {
        const f = livePreviewFixture();
        f.data.commit = 'a'.repeat(40);
        f.data.publishedCheckpoint = publishedCheckpoint;
        const queries = [];
        f.window.TaxonomyGraph = {openForNode: (...args) => queries.push(args)};
        await f.enable('Initial'); await f.resolve(f.requests[0]);
        f.el('ImpactNode').value = 'BP-1';
        await f.el('ImpactNode').fire('change');
        assert.equal(f.el('Impact').disabled, publishedCheckpoint !== true);
        await f.el('Impact').click();
        assert.equal(queries.length, publishedCheckpoint === true ? 1 : 0);
        if (queries.length) assert.equal(queries[0][1].expectedContext.commit, f.data.commit);
        assert.equal(f.requests.length, 1);
    }
});

for (const [locale, belowThreshold] of [['en', '<0.1'], ['de', '<0,1']]) {
    test(`${locale} Tree and Layers keep small positive local matches distinct from zero and missing scores`, async () => {
        const f = livePreviewFixture(false, locale);
        f.data.nodes[1].score = 0.04;
        f.data.nodes.push({...f.data.nodes[1], code:'BP-3', nameEn:'Zero match', score:0});
        await f.enable('Initial'); await f.resolve(f.requests[0]);
        for (const region of [f.el('Tree'), f.el('Components')]) {
            const entry = code => region.querySelectorAll('li').find(item => item.children[0].textContent.includes(`(${code})`));
            const local = entry('BP-1').children[1].textContent;
            assert.ok(local.endsWith(`localScore ${belowThreshold}`), local);
            assert.match(entry('BP-3').children[1].textContent, /localScore 0$/);
            assert.match(entry('BP-2').children[1].textContent, /preparedOrigin$/);
        }
    });
}

test('prepared neighbors remain explicitly unreviewed before review and after it is revoked', async () => {
    const f = livePreviewFixture();
    f.window.TaxonomyState = {};
    await f.enable('Initial'); await f.resolve(f.requests[0]);
    const tree = f.el('Tree'), wrapper = tree.querySelector('li');
    const entries = [tree, f.el('Components')].map(region => region.querySelectorAll('li')
        .find(item => item.children[0].textContent.includes('(BP-2)')));
    const captions = () => entries.map(entry => f.textOf(entry.children[2]).trim());
    assert.ok(captions().every(value => value.endsWith('reviewUnassessed')));
    assert.ok(wrapper.children.filter(child => child.tagName !== 'ul').every(child => !child.textContent.includes('reviewUnassessed')));
    await f.el('Refine').click();
    f.jobs[0].owner.present('run-1',{status:'SUCCESS',relationSearchReport:{policy:'candidate-review-v1',
        sources:[{node:{id:'BP-2'},contributions:[{}]}]}});
    assert.ok(captions().every(value => value.endsWith('reviewSupported')));
    await f.type('Changed text');
    assert.ok(captions().every(value => value.endsWith('reviewUnassessed')));
});

test('live architecture views share admitted candidates and preserve their own graph lifetime without new requests',async()=>{
    const f=livePreviewFixture(true);
    await f.enable('Initial');await f.resolve(f.requests[0]);
    assert.equal(f.graphs.length,1);const graph=f.graphs[0];
    assert.equal(graph.options.profile,'live');
    assert.deepEqual(Array.from(graph.nodes,n=>n.nodeCode),['BP-1','BP-2']);
    assert.equal(graph.nodes[1].localMatchScore,null);
    assert.equal(graph.edges[0].previewEvidence[0].kind,'PREPARED');
    assert.equal(f.el('Components').hidden,true);assert.equal(f.el('Graph').hidden,false);
    assert.equal(f.el('Tree').hidden,true);
    await f.el('TreeButton').click();
    assert.equal(f.el('Tree').hidden,false);assert.equal(graph.active,false);
    assert.equal(f.requests.length,1);
    await f.el('LayersButton').click();
    assert.equal(graph.active,false);assert.equal(f.el('Components').hidden,false);
    await f.type('Changed.');await f.clock.advance(300);await f.resolve(f.requests[1]);
    assert.equal(f.graphs.length,1);assert.ok(graph.updates>0);assert.equal(graph.active,false);
    const calls=f.requests.length;await f.el('GraphButton').click();
    assert.equal(graph.active,true);assert.equal(f.requests.length,calls);
    assert.deepEqual(f.window.TaxonomyState.currentScores,{saved:75});
    assert.equal(f.window.TaxonomyState.currentArchView,undefined);
    f.selected.source={...f.selected.source,branch:'other'};
    await f.document.fire('taxonomy:repository-context-changed');
    assert.equal(graph.destroyed,true);assert.equal(f.el('Graph').children.length,0);
});

test('an explicitly direct hit without a local score is direct in both the summary and the graph', async () => {
    const f = livePreviewFixture(true);
    Object.assign(f.data.nodes[1], {score:null, retrievalProvenance:'DIRECT', searchRank:2});
    await f.enable('Ranked match'); await f.resolve(f.requests[0]);
    assert.match(f.el('Status').textContent, /directMatches 1/);
    assert.doesNotMatch(f.el('Status').textContent, /otherSuggestions/);
    const node = f.graphs[0].nodes[0];
    assert.equal(node.localMatchScore,null);
    assert.equal(f.window.TaxonomyPreviewModel.hitKind(node),'direct');
});

test('legacy scores count as direct hits while missing origins and relationship data remain unspecified', async () => {
    const f = livePreviewFixture();
    await f.enable('Review archived records');
    const {relationships, preparedFocus, ...legacy} = f.data;
    const [ancestor, direct, neighbor] = legacy.nodes;
    const suggestion = {...neighbor};
    delete suggestion.retrievalProvenance;
    await f.resolve(f.requests[0], {...legacy, nodes:[ancestor, direct, suggestion]});
    assert.equal(f.el('Status').textContent,
        'analysis.preview.method.semantic · analysis.preview.directMatches 1 · analysis.preview.otherSuggestions 1');
});

test('live architecture pauses an empty same-source result and resumes its graph with the latest candidates',async()=>{
    const f=livePreviewFixture(true);
    f.window.TaxonomyState={};
    await f.enable('Initial');await f.resolve(f.requests[0]);
    const graph=f.graphs[0], surface=f.el('Graph').children[0];
    assert.equal(f.el('Refine').disabled,false);

    f.input.focus();
    await f.type('No match');await f.clock.advance(300);
    await f.resolve(f.requests[1],{...f.data,nodes:[],preparedFocus:null});
    assert.match(f.el('Status').textContent,/noMatches/);
    assert.equal(f.el('Results').hidden,true);
    assert.equal(graph.destroyed,false,'A successful empty response keeps the graph owner and its viewport');
    assert.equal(f.el('Graph').hidden,true);
    assert.equal(graph.active,false);
    assert.equal(graph.nodes.length,0);
    assert.equal(graph.edges.length,0);
    assert.equal(f.el('Components').children.length,0);
    assert.equal(f.el('PreparedRelationships').children.length,0);
    assert.equal(f.el('Refine').hidden,true);
    assert.equal(f.el('Refine').disabled,true);

    await f.type('Different match');await f.clock.advance(300);
    assert.equal(graph.destroyed,false,'Typing from an admitted empty response keeps the paused graph');
    assert.equal(graph.active,false);
    assert.match(f.el('Status').textContent,/loading/);
    await f.resolve(f.requests[2],{...f.data,nodes:[f.data.nodes[0],{
        code:'BP-3',taxonomyRoot:'BP',parentCode:'BP',score:90,nameEn:'Licensing',architectureCandidate:true
    }],preparedFocus:null});
    assert.equal(f.graphs.length,1);
    assert.equal(f.el('Graph').children[0],surface);
    assert.equal(f.el('Results').hidden,false);
    assert.equal(f.el('Graph').hidden,false);
    assert.equal(f.el('GraphButton').getAttribute('aria-pressed'),'true');
    assert.equal(graph.active,true);
    assert.deepEqual(graph.activatedWith,['BP-3'],'Reactivation sees the new model immediately');
    assert.equal(f.document.activeElement,f.input);
});

test('live architecture graph loses old assessments immediately while retained text is being updated',async()=>{
    const f=livePreviewFixture(true);f.window.TaxonomyState={};
    await f.enable('Initial');await f.resolve(f.requests[0]);await f.el('Refine').click();
    f.jobs[0].owner.present('run-1',{status:'IN_PROGRESS',scores:{'BP-1':72},
        details:{'BP-1':{kind:'HIERARCHICAL_RELEVANCE',parentCode:'BP',effectiveRelevance:72}}});
    assert.equal(f.graphs[0].nodes[0].assessedRelevance,0.72);
    assert.equal(f.graphs[0].nodes[0].assessmentLabel,null,'A numeric assessment does not repeat its formatted score as a qualitative label');
    await f.type('New requirement');
    assert.equal(f.el('Graph').hidden,false);assert.equal(f.graphs[0].destroyed,false);
    assert.equal(f.graphs[0].nodes[0].assessmentLabel,null);
    assert.equal(f.graphs[0].nodes[0].assessedRelevance,null);
    f.jobs[0].owner.present('run-1',{status:'SUCCESS',scores:{'BP-1':99}});
    assert.equal(f.graphs[0].nodes[0].assessmentLabel,null);
    f.live.checked=false;await f.live.fire('change');assert.equal(f.graphs[0].destroyed,true);
});

test('live architecture retains usable layers when the diagram runtime is unavailable',async()=>{
    const f=livePreviewFixture();await f.enable('Initial');await f.resolve(f.requests[0]);
    assert.equal(f.el('Components').hidden,false);assert.equal(f.el('Graph').hidden,true);
    assert.equal(f.el('GraphButton').disabled,true);assert.equal(f.el('GraphFallback').hidden,false);
});

test('live preview is opt-in and the checkbox and disclosure share cancellation and reopening', async () => {
    const f = livePreviewFixture();
    await f.type('Transfer records.');await f.document.fire('DOMContentLoaded');await f.clock.advance(500);
    assert.equal(f.requests.length,0);assert.equal(f.preparations.length,0);
    assert.equal(f.live.checked,false);assert.equal(f.panel.open,false);
    await f.enable('Transfer records');
    assert.equal(f.panel.open,true);assert.equal(f.requests.length,1,'enabling the visible control starts the current text immediately');
    await f.resolve(f.requests[0]);
    f.panel.open = false;await f.panel.fire('toggle');
    assert.equal(f.live.checked,false);assert.equal(f.el('Results').hidden,true);assert.equal(f.el('Tree').children.length,0);
    await f.clock.advance(150);
    f.panel.open = true;await f.panel.fire('toggle');await f.clock.advance();
    assert.equal(f.live.checked,true);assert.equal(f.requests.length,2);
    f.live.checked = false;await f.live.fire('change');
    assert.equal(f.panel.open,false);assert.equal(f.requests[1].signal.aborted,true);
    await f.resolve(f.requests[1]);
    assert.equal(f.el('Results').hidden,true);
    await f.type('Another requirement ');await f.clock.advance(1000);
    assert.equal(f.requests.length,2);
});

for (const policy of ['candidate-review-v9/decision-polarity-v1',
    'candidate-review-v9/decision-polarity-v1/complete-prepared-routes-v1',
    'candidate-review-v7/adjacent-source-targets-v1/complete-prepared-routes-grounded-pairs-v5',
    'candidate-review-v7/adjacent-source-targets-v1/complete-prepared-routes-shared-passage-v6'])
test(`scoreless live review exposes literal reasons, hands off once and revokes them after editing or restoring a draft: ${policy}`, async () => {
    const f = livePreviewFixture(true);
    f.data.nodes[1] = {...f.data.nodes[1], score:null, retrievalProvenance:'ARCHITECTURE_FRAGMENT'};
    const original = 'Transfer the <signed> records.';
    const report = {policy,sources:[
        {node:{id:'BP-1'}, rationale:'Use the transfer function.', question:'Who signs?',
            contributions:[{text:'Transfer signed records',quote:original,condition:'After approval'}]},
        {node:{id:'BP-2'}, rationale:'Outside the requested process', contributions:[]}]};
    f.window.TaxonomyState = {currentRelationSearchReport:null};
    const decision = f.element('button','viewDecision');
    let handedOff = 0;
    decision.addEventListener('click', () => handedOff++);
    await f.enable(original); await f.resolve(f.requests[0]);
    const details = () => f.el('Components').querySelector('details');
    async function readReason() {
        const disclosure = details();
        disclosure.open = true; await disclosure.fire('toggle');
        return f.textOf(disclosure);
    }
    assert.match(await readReason(),/reason.fragment/);
    assert.equal(f.el('Refine').disabled,false);
    await f.el('Refine').click();
    f.window.TaxonomyState.currentRelationSearchReport = report;
    f.jobs[0].owner.present('run-1',{status:'PARTIAL', relationSearchReport:report});
    assert.match(f.textOf(details()),/Use the transfer function.*Transfer the <signed> records.*After approval.*Who signs/);
    assert.equal(f.el('Decision').hidden,false);
    await f.el('Decision').click();
    assert.equal(handedOff,1); assert.equal(f.live.checked,false); assert.equal(f.panel.open,false);
    assert.equal(f.jobs[0].cancelled,0); assert.equal(f.el('Decision').hidden,false);
    await f.enable(original); await f.clock.advance(150); await f.resolve(f.requests.at(-1));
    assert.match(await readReason(),/Transfer the <signed> records/);
    assert.equal(f.jobs.length,1,'restoring the same bound result does not submit inference');
    await f.type('Changed requirement');
    assert.doesNotMatch(f.textOf(details()),/signed|Who signs/);
    assert.equal(f.el('Decision').hidden,true);
    await f.type(original); await f.clock.advance(300); await f.resolve(f.requests.at(-1));
    assert.doesNotMatch(await readReason(),/signed|Who signs/);
    await f.el('Decision').click(); assert.equal(handedOff,1);
    f.window.TaxonomyState.currentRelationSearchReport = null;
    await f.el('Refine').click();
    f.window.TaxonomyState.currentRelationSearchReport = report;
    f.jobs[1].owner.present('run-2',{status:'SUCCESS',relationSearchReport:report});
    assert.match(await readReason(),/Use the transfer function/);
    await f.document.fire('taxonomy:analysis-draft-restored');
    await f.clock.advance(300); await f.resolve(f.requests.at(-1));
    assert.equal(f.el('Decision').hidden,true);
    assert.doesNotMatch(await readReason(),/Use the transfer function/);
});

test('a recovered review is only reattached to its confirmed source and exact catalogue revision', async () => {
    for (const sameCatalogue of [true,false]) {
        const f = livePreviewFixture(), text = 'Original demand';
        const request = {businessText:text,candidateReview:true,expectedCatalogueRevision:sameCatalogue ? 'catalogue' : 'old',
            expectedSemanticRevision:4,analysisScope:f.selected.scope};
        const report = {policy:'candidate-review-v9/decision-polarity-v1',
            sources:[{node:{id:'BP-1'},rationale:'Rationale recovered from the server',contributions:[]}]};
        f.window.TaxonomyState = {lastAnalyzedText:text,currentRelationSearchReport:report,
            recoveryContext:{workspaceId:'desk',confirmed:true,request},lastAnalysisScope:f.selected.scope};
        let confirmed = false;
        f.window.__TaxonomyAnalysisSessionContext = {matchesAnalysisReference:() => confirmed};
        f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'REUSE',request});
        await f.enable(text); await f.resolve(f.requests[0]);
        assert.equal(f.el('Decision').hidden,true);
        confirmed = true;
        await f.document.fire('taxonomy:analysis-recovery-updated');
        const disclosure = f.el('Components').querySelector('details');
        disclosure.open = true; await disclosure.fire('toggle');
        assert.equal(f.textOf(disclosure).includes('Rationale recovered from the server'),sameCatalogue);
        assert.equal(f.el('Decision').hidden,!sameCatalogue);
        assert.equal(f.jobs.length,0);
    }
});

test('a qualitative file opens its own exact decision tree without authorising live inference', async () => {
    const f = livePreviewFixture(), text = ' Filed requirement ', report = {policy:'candidate-review-v9/decision-polarity-v1',
        sources:[{node:{id:'BP-1'},rationale:'Imported evidence',contributions:[]}]};
    f.window.TaxonomyState = {lastAnalyzedText:text,currentRelationSearchReport:report,currentScores:{}};
    const decision = f.element('button','viewDecision');
    let opened = 0;
    decision.addEventListener('click', () => opened++);
    await f.enable(text); await f.resolve(f.requests[0]);
    const imported = () => f.document.fire('taxonomy:analysis-evidence-imported',{detail:{requirement:text}});
    await imported();
    assert.equal(f.el('Decision').hidden,false);
    assert.match(f.el('Decision').textContent,/openImportedDecision/);
    assert.equal(f.window.TaxonomyState.recoveryContext,undefined);
    await f.el('Decision').click();
    assert.equal(opened,1);
    assert.equal(f.live.checked,false);
    assert.equal(f.jobs.length,0);
    await f.enable(text); await f.clock.advance(300); await f.resolve(f.requests.at(-1));
    assert.doesNotMatch(f.textOf(f.el('Components')),/Imported evidence/);
    await f.type(text.trim());
    assert.equal(f.el('Decision').hidden,true,'outer spaces in imported text are significant');
    await f.type(text);
    assert.equal(f.el('Decision').hidden,true,'retyping the file does not reinstate its discarded link');
    await f.document.fire('taxonomy:analysis-evidence-imported',{detail:{}});
    assert.equal(f.el('Decision').hidden,true,'legacy files without wording cannot inherit the old editor text');
    await imported();
    await f.clock.advance(300); await f.resolve(f.requests.at(-1));
    await f.el('Retry').click(); await f.clock.advance(300);
    await f.resolve(f.requests.at(-1),{...f.data,catalogueRevision:'other'});
    assert.equal(f.el('Decision').hidden,true,'a changed catalogue withdraws the live link');
    await imported(); f.window.TaxonomyState.currentRelationSearchReport = {...report};
    await f.el('Decision').click(); assert.equal(opened,1,'replaced report identities cannot be opened');
});

test('changing the displayed version of the same requirement cancels its live review while preserving local retrieval', async () => {
    const f = livePreviewFixture();
    const entity = {project:{id:2},requirement:{id:7,versionId:11}};
    f.window.TaxonomyState = {};
    f.window.TaxonomyAppChrome = {getContext:() => entity};
    await f.document.fire('taxonomy:entity-context-changed');
    await f.enable('Transfer records'); await f.resolve(f.requests[0]); await f.el('Refine').click();
    const operation = f.jobs[0];
    entity.requirement.versionId = 12;
    await f.document.fire('taxonomy:entity-context-changed');
    assert.equal(operation.cancelled,1);
    operation.owner.present('run-1',{status:'SUCCESS',scores:{'BP-1':80},reasons:{'BP-1':'Old note'}});
    assert.equal(f.el('Decision').hidden,true);
    const disclosure = f.el('Components').querySelector('details');
    disclosure.open = true; await disclosure.fire('toggle');
    assert.doesNotMatch(f.textOf(disclosure),/Old note/);
    assert.equal(f.requests.length,1);
});

test('live preview flushes a trimmed-equal pending word once and still debounces ordinary edits and deletion', async () => {
    const f = livePreviewFixture();
    await f.enable('');
    await f.type('Record',{inputType:'insertText',data:'d'});await f.clock.advance(299);
    assert.equal(f.requests.length,0);
    await f.type('Record ',{inputType:'insertText',data:' '});await f.clock.advance();
    assert.equal(f.requests.length,1,'the space flushes the pending word even though trimming leaves its key unchanged');
    assert.equal(f.requests[0].payload.businessText,'Record');assert.equal(f.requests[0].at,299);
    await f.type('Record  ',{inputType:'insertText',data:' '});await f.clock.advance(500);
    assert.equal(f.requests.length,1,'identical in-flight text is not sent again');
    await f.resolve(f.requests[0]);
    await f.type('Record   ',{inputType:'insertText',data:' '});await f.clock.advance(500);
    assert.equal(f.requests.length,1,'identical displayed text is not sent again');
    await f.type('Record collection',{inputType:'insertText',data:'n'});await f.clock.advance(299);
    assert.equal(f.requests.length,1);
    await f.clock.advance(1);assert.equal(f.requests.length,2);
    await f.type('Record collectio',{inputType:'deleteContentBackward',data:null});await f.clock.advance(299);
    assert.equal(f.requests.length,2);
    await f.clock.advance(1);assert.equal(f.requests.length,3);
    assert.equal(f.requests[2].payload.businessText,'Record collectio');
});

test('live preview ignores the delayed disclosure notification for an already handled checkbox change', async () => {
    const f = livePreviewFixture();
    await f.enable('');
    await f.type('Reco',{inputType:'insertText',data:'o'});await f.clock.advance(20);
    // A native details toggle is queued when the checkbox changes panel.open; it can arrive after typing begins.
    await f.panel.fire('toggle');await f.clock.advance();
    assert.deepEqual(f.requests.map(request => request.payload.businessText),[],
        'the mirrored toggle must not flush an unrelated partial word');
    await f.type('Records ',{inputType:'insertText',data:' '});await f.clock.advance();
    assert.deepEqual(f.requests.map(request => request.payload.businessText),['Records']);
    await f.type('Records  \n',{inputType:'insertLineBreak',data:null});await f.clock.advance(350);
    assert.equal(f.requests.length,1);
    f.panel.open = false;await f.panel.fire('toggle');
    assert.equal(f.live.checked,false);
    f.panel.open = true;await f.panel.fire('toggle');await f.clock.advance();
    assert.equal(f.live.checked,true);assert.equal(f.requests.length,2,'a new manual opening still starts immediately');
});

test('live preview uses committed input boundaries including mobile line breaks, sentence punctuation and paste', async () => {
    const f = livePreviewFixture();
    await f.enable('');
    const cases = [
        ['Records ',{inputType:'insertText',data:' '}],
        ['Records\nTransfer',{inputType:'insertLineBreak',data:null}],
        ['Records. Transfer',{inputType:'insertText',data:'.'}],
        ['Records! Transfer',{inputType:'insertText',data:'!'}],
        ['Records? Transfer',{inputType:'insertText',data:'?'}],
        ['Records。Transfer',{inputType:'insertText',data:'。'}],
        ['Records！Transfer',{inputType:'insertText',data:'！'}],
        ['Records？Transfer',{inputType:'insertText',data:'？'}],
        ['Records…Transfer',{inputType:'insertText',data:'…'}],
        ['Pasted unfinished word',{inputType:'insertFromPaste',data:null}]
    ];
    for (const [value,event] of cases) {
        await f.clock.advance(150);
        const before = f.requests.length, at = f.clock.now();
        await f.type(value,event);await f.clock.advance();
        assert.equal(f.requests.length,before + 1,JSON.stringify(event));
        assert.equal(f.requests.at(-1).at,at);
        assert.equal(f.requests.at(-1).payload.businessText,value.trim());
    }
    await f.clock.advance(150);
    await f.type('Records ',{inputType:'deleteContentBackward',data:null});await f.clock.advance(299);
    assert.equal(f.requests.length,cases.length,'deletion does not inherit a boundary from the remaining last character');
    await f.clock.advance(1);assert.equal(f.requests.length,cases.length + 1);
});

test('live preview coalesces boundary bursts to the newest text with at least 150 ms between starts', async () => {
    const f = livePreviewFixture();
    await f.enable('First ');
    await f.clock.advance(20);await f.type('First second ',{inputType:'insertText',data:' '});
    assert.equal(f.requests[0].signal.aborted,true);
    await f.clock.advance(30);await f.type('First second third.',{inputType:'insertText',data:'.'});
    await f.clock.advance(99);assert.equal(f.requests.length,1);
    await f.clock.advance(1);
    assert.deepEqual(f.requests.map(request => [request.at,request.payload.businessText]),[
        [0,'First'],[150,'First second third.']]);
    await f.resolve(f.requests[1]);
    await f.resolve(f.requests[0],{...f.data,nodes:[]});
    assert.equal(f.el('Results').hidden,false,'the superseded reply cannot replace the newest tree');
});

test('live preview rate limiting measures actual starts after asynchronous source readiness', async () => {
    const f = livePreviewFixture(), ready = deferred();
    f.window.TaxonomyArchitectureLifecycle.ready = () => ready.promise;
    await f.enable('First ');await f.clock.advance(140);
    assert.equal(f.requests.length,0);
    ready.resolve({});await tick();
    assert.equal(f.requests[0].at,140);
    await f.clock.advance(10);await f.type('Second ',{inputType:'insertText',data:' '});await f.clock.advance(139);
    assert.equal(f.requests.length,1);
    await f.clock.advance(1);
    assert.equal(f.requests.length,2);
    assert.equal(f.requests[1].at,290);
});

test('live preview cancels pending authority throughout IME composition and submits only the committed value', async () => {
    const f = livePreviewFixture();
    await f.enable('Initial');await f.resolve(f.requests[0]);await f.clock.advance(150);
    await f.type('Waiting');await f.input.fire('compositionstart');
    await f.clock.advance(500);assert.equal(f.requests.length,1,'composition start cancels an existing debounce before the first composing input');
    await f.type('未確定 ',{inputType:'insertCompositionText',data:' ',isComposing:true});
    await f.el('Retry').click();await f.document.fire('taxonomy:analysis-source-ready');
    await f.document.fire('taxonomy:roles-ready');await f.clock.advance(500);
    assert.equal(f.requests.length,1,'internal refreshes cannot submit composing text');
    f.input.value = '確定';await f.input.fire('compositionend',{data:'確定'});await f.clock.advance();
    assert.equal(f.requests.length,2);assert.equal(f.requests[1].payload.businessText,'確定');
    await f.input.fire('input',{inputType:'insertText',data:'確定',isComposing:false});await f.clock.advance(500);
    assert.equal(f.requests.length,2);
    await f.input.fire('compositionstart');
    assert.equal(f.requests[1].signal.aborted,true);
    await f.resolve(f.requests[1]);assert.match(f.el('Status').textContent,/updating/);
    await f.type('中間',{inputType:'insertCompositionText',isComposing:true});await f.clock.advance(500);
    assert.equal(f.requests.length,2);
    f.input.value = '完成';await f.input.fire('compositionend',{data:'完成'});await f.clock.advance();
    assert.equal(f.requests[2].payload.businessText,'完成');
});

test('live preview retains the same-context tree while clearing assessments and cancelling stale mutation authority', async () => {
    const f = livePreviewFixture();
    f.window.TaxonomyState = {};
    f.data.preparedFocus.hypotheses.push({...f.data.preparedFocus.hypotheses[0],id:'prepared-2'});
    await f.enable('Initial');await f.resolve(f.requests[0]);
    assert.equal(f.el('Results').getAttribute('aria-busy'),'false');
    const tree = f.el('Tree'), card = f.el('Components').querySelector('li'), treeItem = tree.querySelector('li');
    tree.scrollTop = 94;tree.scrollLeft = 12;f.input.focus();
    await f.el('Refine').click();
    const job = f.jobs[0];
    job.owner.present('run-1',{status:'IN_PROGRESS',scores:{'BP-1':72},
        details:{'BP-1':{kind:'HIERARCHICAL_RELEVANCE',parentCode:'BP',effectiveRelevance:72}}});
    assert.match(f.textOf(tree),/assessed 72/);assert.match(f.textOf(card),/assessed 72/);
    const [button,idleButton] = f.el('PreparedRelationships').querySelectorAll('button'), importing = button.click();
    assert.equal(idleButton.disabled,false);
    await f.type('Changed text');
    assert.equal(f.el('Results').hidden,false);assert.equal(tree.querySelector('li'),treeItem);
    assert.equal(f.el('Components').querySelector('li'),card);assert.match(f.el('Status').textContent,/updating/);
    assert.equal(f.el('Results').getAttribute('aria-busy'),'true');
    assert.doesNotMatch(f.textOf(tree),/assessed 72/);assert.doesNotMatch(f.textOf(card),/assessed 72/);
    assert.equal(button.disabled,true);assert.equal(f.imports[0].signal.aborted,true);
    assert.equal(idleButton.disabled,true,'unused prepared-import buttons also lose their old request authority');
    assert.equal(job.owner.current(),false);assert.equal(job.cancelled,1);
    assert.equal(f.el('Refine').disabled,true);assert.equal(f.el('ArchitectureLink').hidden,true);
    await button.click();await idleButton.click();await f.el('Refine').click();
    assert.equal(f.imports.length,1);assert.equal(f.jobs.length,1);
    f.imports[0].reject(new Error('aborted'));await importing;
    assert.equal(button.disabled,true,'late import failures cannot re-enable an obsolete retained action');
    job.owner.present('run-1',{status:'SUCCESS',scores:{'BP-1':99}});
    assert.doesNotMatch(f.textOf(tree),/assessed 99/);
    await f.clock.advance(300);await f.resolve(f.requests[1]);
    assert.equal(f.el('Results').hidden,false);assert.equal(f.document.activeElement,f.input);
    assert.equal(tree.scrollTop,94);assert.equal(tree.scrollLeft,12);
    assert.equal(f.el('Components').querySelector('li'),card);
    assert.equal(f.el('Refine').disabled,false);
    assert.equal(f.el('Results').getAttribute('aria-busy'),'false');
});

test('live preview composition and closure cancel automatic refinement without enabling an extra provider opt-in', async () => {
    const f = livePreviewFixture(), checks = [];
    f.window.TaxonomyState = {};
    f.window.TaxonomyReferenceApi = {aiStatus(provider) {
        checks.push(provider);
        return Promise.resolve({ok:true,json:async () => ({availableProviders:['CUSTOM_OPENAI'],available:true,
            connectionStatus:'REACHABLE'})});
    }};
    await f.enable('Initial');await f.resolve(f.requests[0]);await f.clock.advance(2000);
    assert.deepEqual(checks,[],'enabling the local live preview never enables generative refinement');
    f.el('AutoRefine').checked = true;await f.el('AutoRefine').fire('change');
    await f.clock.advance(1499);assert.deepEqual(checks,[]);
    await f.input.fire('compositionstart');await f.clock.advance(1500);
    assert.deepEqual(checks,[],'composition start cancels the prior 1.5-second automatic timer');
    f.input.value = 'Committed';await f.input.fire('compositionend');await f.clock.advance();
    await f.resolve(f.requests[1]);await f.clock.advance(1499);
    assert.deepEqual(checks,[]);
    await f.clock.advance(1);assert.deepEqual(checks,['CUSTOM_OPENAI']);assert.equal(f.jobs.length,1);
    f.live.checked = false;await f.live.fire('change');
    assert.equal(f.jobs[0].cancelled,1);assert.equal(f.jobs[0].owner.current(),false);
    assert.equal(f.el('Results').getAttribute('aria-busy'),'false');
    await f.clock.advance(2000);assert.equal(f.jobs.length,1);
});

test('live preview hard-clears retained evidence at source, roots, account, permission and navigation boundaries', async () => {
    const changes = [
        async f => { f.selected.source = {...f.selected.source,repositoryId:'other'};await f.document.fire('taxonomy:repository-context-changed'); },
        async f => { f.selected.workspaceId = 'other-desk';await f.document.fire('taxonomy:analysis-draft-restored'); },
        async f => { f.selected.model = {expectedSemanticRevision:5};await f.document.fire('taxonomy:analysis-source-ready'); },
        async f => { f.selected.scope = {taxonomyRoots:['IP'],mode:'FULL'};await f.document.fire('taxonomy:analysis-selection-changed'); },
        async f => { f.account.username = 'someone-else';await f.document.fire('taxonomy:roles-ready'); },
        async f => { f.account.architectureMutationAllowed = false;await f.document.fire('taxonomy:roles-ready'); },
        async f => { f.account.analysisExecutionAllowed = false;await f.document.fire('taxonomy:roles-ready'); },
        async f => { f.selected.scope = null;await f.document.fire('taxonomy:analysis-selection-changed'); },
        async f => { await f.type(''); },
        async f => { f.panel.open = false;await f.panel.fire('toggle'); },
        async f => { await f.document.fire('taxonomy:page-activated',{detail:{page:'architecture'}}); },
        async f => { await f.fireWindow('pagehide'); }
    ];
    for (const change of changes) {
        const f = livePreviewFixture(true);
        await f.enable('Initial');await f.resolve(f.requests[0]);
        await f.type('Changed text');await f.clock.advance(300);
        await change(f);
        assert.equal(f.el('Results').hidden,true,String(change));
        assert.equal(f.graphs[0].destroyed,true,String(change));
        assert.equal(f.el('Graph').children.length,0,String(change));
        assert.equal(f.el('Tree').children.length,0,String(change));
        assert.equal(f.el('Components').children.length,0,String(change));
        assert.equal(f.el('PreparedRelationships').children.length,0,String(change));
        assert.equal(f.requests[1].signal.aborted,true);
        await f.resolve(f.requests[1]);
        assert.equal(f.el('Results').hidden,true,'a late reply cannot resurrect the previous selection');
    }
});

test('live preview rejects silent context drift before rendering and clears unavailable source evidence', async () => {
    const f = livePreviewFixture();
    await f.enable('Initial');await f.resolve(f.requests[0]);
    await f.type('Changed text');await f.clock.advance(300);
    f.selected.scope = {taxonomyRoots:['IP'],mode:'FULL'};
    await f.resolve(f.requests[1]);
    assert.equal(f.el('Results').hidden,true,'root changes invalidate a reply even before their UI notification arrives');
    assert.equal(f.el('Tree').children.length,0);
    await f.clock.advance(300);
    assert.deepEqual(f.requests[2].payload.taxonomyRoots,['IP']);
    f.requests[2].reject(Object.assign(new Error('Unavailable source'),{status:409}));await tick();
    assert.equal(f.el('Tree').children.length,0);assert.match(f.el('Status').textContent,/unavailable/);
});

test('editing a requirement debounces a scoped preview, rejects a late response and preserves saved scores', async () => {
    const f = dom();
    const input = f.element('textarea', 'businessText'), panel = f.element('details', 'analysisPreview');
    for (const id of ['Status','Results','Tree','Associations','Relationships','Source','Retry']) f.element('div', 'analysisPreview' + id);
    const node = suffix => f.document.getElementById('analysisPreview' + suffix);
    const requests = [], preparations = [], clock = previewClock();
    let selected = ['BP','IP'];
    const score = Object.freeze({'BP-03':74});
    const account = {analysisExecutionAllowed:true};
    const window = {location:{hash:'#analyze'}, TaxonomyState:Object.freeze({currentScores:score}),
        TaxonomyApiClient:{getAccountContext:async () => account},
        TaxonomyI18n:{t:(key,...values) => [key,...values].join(' ')},
        TaxonomyAnalysisScope:{read() { if (!selected) throw new Error('Select a taxonomy'); return {taxonomyRoots:selected}; }},
        TaxonomyArchitectureLifecycle:{ready:async () => ({}), selectedAnalysisModel:() => ({expectedSemanticRevision:3})},
        TaxonomyArchitectureWorkspace:{ready:async () => true},
        TaxonomyArchitectureWorkflow:{getScope:() => ({repositoryId:'library',workspaceId:'private',branch:'draft'})},
        AnalysisApi:{preparePreview(model) {preparations.push(model);return Promise.resolve(null);},
            preview(payload,signal) {const request = {payload,signal,...deferred()};requests.push(request);return request.promise;}}
    };
    runAnalysisModules(previewScripts, {window,document:f.document,AbortController,URLSearchParams,
        Date:clock.Date,setTimeout:clock.setTimeout,clearTimeout:clock.clearTimeout});
    const flush = () => clock.advance(300);
    const type = async text => {input.value = text;await input.fire('input');};
    await type('Archiv'); await flush();
    assert.equal(requests.length,0);
    panel.open = true;
    await panel.fire('toggle');
    await type('Archiv für Rechnungen');
    await flush();
    const old = requests[0];
    assert.equal(old.payload.businessText, 'Archiv für Rechnungen');
    assert.equal(old.payload.expectedSemanticRevision,3);
    assert.deepEqual(old.payload.taxonomyRoots, ['BP','IP']);
    await type('Digitale Bibliothek');await flush();
    assert.ok(old.signal.aborted);
    const preview = {method:'CATALOGUE_HYBRID',catalogueRevision:'R1',semanticRevision:3,nodes:[
        {code:'IP-3',taxonomyRoot:'IP',parentCode:null,score:85,nameEn:'Book record',architectureCandidate:true},
        {code:'BP',taxonomyRoot:'BP',parentCode:null,score:null,nameDe:'Abläufe',architectureCandidate:false},
        {code:'BP-1',taxonomyRoot:'BP',parentCode:'BP',score:90,nameDe:'Bücher ausleihen',architectureCandidate:true},
        {code:'EV-1',taxonomyRoot:'EV',parentCode:null,score:99,nameEn:'Outside scope',architectureCandidate:true}],associations:[
        {sourceCode:'BP-1',targetCode:'IP-3',sharedTerms:['Buch']},
        {sourceCode:'BP-1',targetCode:'EV-1',sharedTerms:['Buch']}],relationships:[
        {sourceCode:'BP-1',targetCode:'IP-3',relationType:'PRODUCES',provenance:'Catalogue workbook',status:'accepted',bidirectional:false},
        {sourceCode:'IP-3',targetCode:'EV-1',relationType:'SUPPORTS',provenance:'Other taxonomy',status:'proposed',bidirectional:false}]};
    requests[1].resolve(preview); await tick();
    old.resolve({method:'CATALOGUE_LEXICAL',nodes:[],associations:[]}); await tick();
    assert.equal(node('Status').textContent, 'analysis.preview.method.hybrid · analysis.preview.directMatches 2 · analysis.preview.recordedCount 1');
    const entries = node('Tree').querySelectorAll('li');
    assert.equal(entries.length,3);
    assert.equal(entries[0].children[0].textContent,'Abläufe (BP)');
    assert.ok(entries[0].children.some(child => child.tagName === 'ul'));
    assert.match(entries[1].children[1].textContent,/localScore 90/);
    assert.match(node('Associations').querySelector('li').textContent,/Bücher ausleihen.*Book record/);
    assert.equal(node('Associations').querySelectorAll('li').length,1);
    const [relationship] = node('Relationships').querySelectorAll('li');
    assert.equal(node('Relationships').querySelectorAll('li').length,1);
    assert.match(relationship.textContent,/Bücher ausleihen.*PRODUCES.*→.*Book record/);
    assert.match(relationship.children[0].textContent,/Catalogue workbook/);
    assert.match(node('Source').textContent,/R1.*3/);
    assert.equal(window.TaxonomyState.currentScores,score);
    selected = null;
    await f.document.fire('taxonomy:analysis-selection-changed');await flush();
    assert.equal(requests.length,2);
    assert.ok(node('Results').hidden);
    assert.equal(node('Status').textContent,'Select a taxonomy');
    selected = [];
    await f.document.fire('taxonomy:analysis-selection-changed');await flush();
    await f.document.fire('taxonomy:page-activated',{detail:{page:'architecture'}});
    assert.ok(requests[2].signal.aborted);
    requests[2].reject(new Error('late'));await tick();
    assert.ok(node('Retry').hidden);
    await type('');await flush();
    assert.equal(requests.length,3);
    await f.document.fire('taxonomy:page-activated',{detail:{page:'analyze'}});await flush();
    await f.document.fire('taxonomy:analysis-selection-changed');await flush();
    assert.equal(preparations.length,1);
    assert.equal(preparations[0].expectedSemanticRevision,3);
    assert.ok(!('businessText' in preparations[0]));
    assert.match(node('Status').textContent,/empty/);
    await type('Lesesaal');await flush();
    requests[3].reject(Object.assign(new Error('catalogue unavailable'),{status:503}));await tick();
    assert.match(node('Status').textContent,/unavailable/);
    assert.equal(node('Retry').hidden,false);
    await node('Retry').click();await flush();
    requests[4].resolve({method:'CATALOGUE_LEXICAL',semanticRevision:3,nodes:[],associations:[]});await tick();
    assert.match(node('Status').textContent,/lexical.*noMatches/);
    assert.ok(node('Results').hidden);
    assert.equal(node('Retry').hidden,false);

    // A previous lifecycle initialization must never submit or render after a historical change.
    const ready = deferred();
    window.TaxonomyArchitectureLifecycle.ready = () => ready.promise;
    window.location.search = '?commit=' + 'b'.repeat(40);
    await node('Retry').click();await flush();
    await type('Bibliotheksausweis');await flush();
    assert.equal(requests.length,5);
    window.location.search = ''; // A delayed navigation restored the current URL before resolving.
    ready.resolve();await tick();
    assert.equal(requests.length,5, 'A request for a historical model cannot fall back to the working head');
    assert.match(node('Status').textContent,/unavailable/);
    window.location.search = '?commit=' + 'b'.repeat(40);
    window.TaxonomyArchitectureLifecycle.selectedAnalysisModel = () => ({expectedCommit:'b'.repeat(40)});
    await node('Retry').click();await flush();await tick();
    assert.equal(requests[5].payload.expectedCommit,'b'.repeat(40));
    requests[5].resolve({...preview,commit:'c'.repeat(40)});await tick();
    assert.match(node('Status').textContent,/unavailable/);
    assert.ok(node('Results').hidden);

    window.location.search = '';
    window.TaxonomyArchitectureLifecycle.selectedAnalysisModel = () => null;
    const visible = {repositoryId:'library',workspaceId:'private',branch:'draft'};
    window.TaxonomyArchitectureWorkflow = {getScope:() => visible};
    window.TaxonomyArchitectureWorkspace = {ready:async () => true,analysisScope:async () => ({...visible,branch:'other'})};
    await node('Retry').click();await flush();await tick();
    assert.equal(requests.length,6, 'An unconfirmed branch cannot supply the implicit model');
    window.TaxonomyArchitectureWorkspace.analysisScope = async () => visible;
    await node('Retry').click();await flush();await tick();
    assert.equal(requests.length,7, 'The Analyze tab uses its confirmed source while the editor is suspended');
    input.value = 'A newly restored draft';
    requests[6].resolve(preview);await tick();await flush();await tick();
    assert.equal(requests[7].payload.businessText,input.value);
    assert.ok(node('Results').hidden);

    account.analysisExecutionAllowed = false;
    window.TaxonomyRoleSurface = {ready:Promise.resolve(),getContext:() => account};
    await f.document.fire('taxonomy:roles-ready');await flush();
    assert.ok(requests[7].signal.aborted);
    assert.match(node('Status').textContent,/permission/);
    assert.equal(requests.length,8);
    await type('');await flush();
    assert.equal(preparations.length,1,'Read-only accounts must not warm the protected index');
    assert.match(node('Status').textContent,/permission/);
    assert.ok(node('Retry').hidden);
});

test('a detailed preview refines stable component and tree elements only for its admitted input generation', async () => {
    const f = dom(), el = id => f.document.getElementById(id);
    const input = f.element('textarea','businessText'), panel = f.element('details','analysisPreview');
    panel.open = true;
    for (const id of ['Status','Results','Tree','Associations','Source','Retry','Components','Refine','Refinement','ArchitectureLink'])
        f.element(id === 'Refine' ? 'button' : 'div','analysisPreview' + id);
    const standard = f.element('button','analyzeBtn');
    const provider = f.element('select','providerSelect'); provider.value = 'CUSTOM_OPENAI';
    const interactive = f.element('input','interactiveMode');
    const clock = previewClock(), jobs = [], scope = {repositoryId:'repo',workspaceId:'desk',branch:'draft'};
    let cancelled = 0;
    const node = {code:'fixture.a', taxonomyRoot:'fixture', parentCode:'fixture', nameEn:'Recorded component',
        score:71, analysisRole:'PRODUCT', architectureCandidate:true, sourceOrder:1};
    const data = {method:'CATALOGUE_LEXICAL',catalogueRevision:'catalogue',semanticRevision:4,
        nodes:[{code:'fixture',taxonomyRoot:'fixture',score:80,architectureCandidate:false},node],associations:[]};
    const window = {location:{hash:'#analyze'}, TaxonomyI18n:{t:(key,...values) => [key,...values].join(' ')},
        TaxonomyRoleSurface:{ready:Promise.resolve(),getContext:() => ({analysisExecutionAllowed:true})},
        TaxonomyAnalysisSession:{state:() => ({ready:true,workspaceId:'desk'})},
        TaxonomyAnalysisRecovery:{startPlan:() => ({kind:'NEW'}), startManagedAnalysis(owner) {
            jobs.push(owner); owner.bind('run-' + jobs.length, () => cancelled++); return new Promise(() => {});
        }},
        TaxonomyArchitectureLifecycle:{ready:async () => ({}), selectedAnalysisModel:() => ({expectedSemanticRevision:4})},
        TaxonomyArchitectureWorkspace:{ready:async () => true}, TaxonomyArchitectureWorkflow:{getScope:() => scope},
        TaxonomyAnalysisScope:{read:() => ({taxonomyRoots:[],mode:'FULL'})},
        AnalysisApi:{preview:async () => data}};
    runAnalysisModules(previewScripts, {window,document:f.document,AbortController,URLSearchParams,
        Date:clock.Date,setTimeout:clock.setTimeout,clearTimeout:clock.clearTimeout});
    async function type(value) { input.value=value;await input.fire('input'); }
    const flush = () => clock.advance(300);
    await type('First version'); await flush();
    const components = el('analysisPreviewComponents'), action = el('analysisPreviewRefine');
    const textOf = item => item.textContent + item.children.map(textOf).join(' ');
    assert.match(textOf(components),/Recorded component/);
    assert.equal(components.querySelectorAll('li').length,1,'a directly matching root remains navigation only');
    assert.equal(jobs.length,0,'typing must never submit provider work');
    provider.value = 'MANUAL'; await provider.fire('change'); await flush();
    assert.equal(action.disabled,true);
    provider.value = 'LOCAL_ONNX'; await provider.fire('change'); await flush();
    assert.equal(action.disabled,true);
    provider.value = 'CUSTOM_OPENAI'; await provider.fire('change'); await flush();
    interactive.checked=true; await interactive.fire('change'); await flush();assert.equal(action.disabled,true);
    interactive.checked=false; await interactive.fire('change'); await flush();
    assert.equal(standard.disabled,false); assert.equal(action.disabled,false);
    const start = window.TaxonomyAnalysisRecovery.startManagedAnalysis;
    window.TaxonomyAnalysisRecovery.startManagedAnalysis = () => undefined;
    action.click(); await tick();
    assert.equal(action.disabled,false,'an unbound preflight refusal leaves the same version retryable');
    window.TaxonomyAnalysisRecovery.startManagedAnalysis = start;
    action.click(); await tick();
    assert.equal(jobs.length,1);
    const card = components.querySelector('li'), tree = el('analysisPreviewTree').querySelector('li');
    const job=jobs[0]; assert.equal(job.current(),true);
    assert.equal(job.pins.candidateReview,true,'preview explicitly selects candidate review instead of changing revision-pin semantics');
    const detail = {kind:'PRODUCT_SUITABILITY', parentCode:'fixture', effectiveRelevance:null};
    job.present('run-1',{scores:{'fixture.a':0},details:{'fixture.a':detail},status:'IN_PROGRESS'});
    assert.doesNotMatch(textOf(card),/assessed 0/,'an unresolved family is not zero assessed relevance');
    job.present('run-1',{status:'CHECKING'});
    assert.doesNotMatch(textOf(card),/assessed 0/,'transport uncertainty is not an assessed score');
    job.present('run-1',{scores:{'fixture.a':0},details:{'fixture.a':{...detail,effectiveRelevance:0}},status:'IN_PROGRESS'});
    assert.equal(components.querySelector('li'),card); assert.equal(el('analysisPreviewTree').querySelector('li'),tree);
    assert.match(textOf(card),/assessed 0/); assert.match(textOf(tree),/assessed 0/);
    await type('Second version'); await type('First version'); await flush();
    assert.equal(job.current(),false);assert.equal(cancelled,1);
    job.present('run-1',{scores:{'fixture.a':99},status:'SUCCESS',architecture:true});
    assert.doesNotMatch(textOf(components),/assessed 99/);
    assert.equal(el('analysisPreviewArchitectureLink').hidden,true);
    const retry = el('analysisPreviewRetry');
    // The old lexical candidates cannot authorize provider work during or after a failed refresh.
    const replacement = deferred();
    window.AnalysisApi.preview = () => replacement.promise;
    await retry.click();
    assert.equal(action.disabled,true);
    await flush(); await action.click();
    assert.equal(jobs.length,1);
    replacement.reject(new Error('No semantic preview available')); await tick(); await action.click();
    assert.equal(action.disabled,true); assert.equal(jobs.length,1);
    assert.match(el('analysisPreviewStatus').textContent,/error/);

    const semantic = {...data, method:'CATALOGUE_ONNX', nodes:[data.nodes[0],
        {...node,code:'fixture.b',nameEn:'Semantic component'},{...node,code:'fixture.c',nameEn:'Rejected component'},
        {...node,code:'fixture.d',nameEn:'Unreviewed component'}]};
    window.AnalysisApi.preview = async () => semantic;
    await retry.click(); await flush(); await action.click();
    assert.equal(jobs.length,2);
    jobs[1].present('run-2',{status:'IN_PROGRESS',scores:{'fixture.a':0,'fixture.b':42},
        details:{'fixture.a':{...detail,effectiveRelevance:0},'fixture.b':{...detail,effectiveRelevance:42}}});
    assert.match(textOf(components.querySelector('li')),/Semantic component.*assessed 42/);
    assert.doesNotMatch(textOf(components.querySelector('li')),/assessed 0/);
    jobs[1].present('run-2',{status:'SUCCESS',scores:{'fixture.b':0},relationSearchReport:{
        policy:'candidate-review-v1',sources:[{node:{id:'fixture.b'},contributions:[],question:'Which records apply?'},
            {node:{id:'fixture.c'},contributions:[],rationale:'No applicable role'},
            {node:{id:'another.root'},contributions:[],question:'Out of scope'}]}});
    const cards = components.querySelectorAll('li');
    assert.match(textOf(cards[0]),/reviewQuestioned/);
    assert.match(textOf(cards[1]),/reviewRejected/);
    assert.match(textOf(cards[2]),/reviewUnassessed/);
    assert.doesNotMatch(textOf(components),/assessed 0|Out of scope/);
    assert.match(el('analysisPreviewRefinement').textContent,/reviewedSuccess 2/);
});

test('automatic refinement waits for stable opt-in input and a configured provider in the exact scope', async () => {
    const f = dom(), jobs = [], clock = previewClock(), providerChecks = [];
    const input = f.element('textarea', 'businessText'), panel = f.element('details', 'analysisPreview');
    for (const id of ['Status','Results','Tree','Associations','Relationships','Source','Retry','Refine','Refinement','ArchitectureLink'])
        f.element('div','analysisPreview' + id);
    const action = f.document.getElementById('analysisPreviewRefine');
    const auto = f.element('input','analysisPreviewAutoRefine');
    const picker = f.element('select','providerSelect');
    picker.value = 'CUSTOM_OPENAI';
    f.element('button', 'analyzeBtn');
    panel.open = true;
    let cancelled = 0, plan = 'NEW', canReplaceCandidate = false;
    const scope = {taxonomyRoots:['BP'],mode:'FULL'};
    const data = {method:'CATALOGUE_ONNX',catalogueRevision:'catalogue',semanticRevision:4,relationships:[],associations:[],
        nodes:[{code:'BP-1',taxonomyRoot:'BP',score:80,architectureCandidate:true}]};
    const window = {location:{hash:'#analyze'},TaxonomyI18n:{t:(key,...args) => [key,...args].join(' ')},
        TaxonomyState:{lastAnalysisScope:{taxonomyRoots:['BP','IP'],mode:'FULL'}},
        TaxonomyRoleSurface:{ready:Promise.resolve(),getContext:() => ({analysisExecutionAllowed:true})},
        TaxonomyAnalysisSession:{state:() => ({ready:true,workspaceId:'desk'})},
        TaxonomyAnalysisRecovery:{startPlan:() => ({kind:plan,request:{analysisScope:scope}}),
            canReplaceGeneratedCandidate:() => canReplaceCandidate,startManagedAnalysis(owner) {
            jobs.push({owner,text:input.value}); owner.bind('run-' + jobs.length, () => cancelled++); return new Promise(() => {});
        }},
        TaxonomyArchitectureLifecycle:{ready:async () => ({}), selectedAnalysisModel:() => ({expectedSemanticRevision:4})},
        TaxonomyArchitectureWorkspace:{ready:async () => true},TaxonomyArchitectureWorkflow:{getScope:() => ({branch:'draft'})},
        TaxonomyAnalysisScope:{read:() => scope},
        TaxonomyReferenceApi:{aiStatus(provider) {
            assert.equal(provider,'CUSTOM_OPENAI');
            const response = deferred(); providerChecks.push(response); return response.promise;
        }},
        AnalysisApi:{preview:async () => data}};
    runAnalysisModules(previewScripts, {window,document:f.document,AbortController,URLSearchParams,
        Date:clock.Date,setTimeout:clock.setTimeout,clearTimeout:clock.clearTimeout});
    const type = async value => {input.value = value;await input.fire('input');};
    const flush = clock.advance;
    const available = {ok:true,json:async () => ({availableProviders:['CUSTOM_OPENAI'],available:true,connectionStatus:'REACHABLE'})};
    await type('First version'); await flush(300); await flush(1500);
    assert.equal(providerChecks.length,0);
    auto.checked = true; await auto.fire('change'); await flush(1499);
    assert.equal(providerChecks.length,0);
    await flush(1500);
    assert.equal(providerChecks.length,1);
    await type('Second version');
    providerChecks[0].resolve(available); await tick();
    assert.equal(jobs.length,0);
    await flush(300); await flush(1500);
    providerChecks[1].resolve(available); await tick();
    assert.deepEqual(jobs.map(job => job.text),['Second version']);
    await f.document.fire('taxonomy:analysis-recovery-updated'); await flush(1500);
    assert.equal(jobs.length,1);
    plan = 'EXTEND';
    await type('Third version'); await flush(300); await flush(1500);
    assert.equal(cancelled,1);
    assert.equal(action.disabled,true);
    assert.equal(providerChecks.length,2);
    plan = 'NEW';
    await type('Fourth version'); await flush(300); await flush(1500);
    providerChecks[2].resolve({ok:true,json:async () => ({availableProviders:['CUSTOM_OPENAI'],available:false,
        connectionStatus:'UNREACHABLE'})});
    await tick();
    assert.equal(jobs.length,1);
    assert.equal(action.disabled,false,'explicit refinement remains available after a failed automatic preflight');

    // Subsequent edits can start another local-candidate review; a legacy result or manually edited scores stay protected.
    window.TaxonomyState.currentRelationSearchReport = {policy:'candidate-review-v2/source-passages-v1',sources:[{node:{id:'BP-1'}}]};
    window.TaxonomyState.recoveryContext = {request:{candidateReview:true,analysisScope:scope}};
    canReplaceCandidate = true;
    await type('Fifth version'); await flush(300); await flush(1500);
    providerChecks[3].resolve(available); await tick();
    assert.equal(jobs.length,2);
    assert.equal(jobs[1].owner.pins.candidateReview,true);
    window.TaxonomyState.currentScores = {'BP-1':75};
    canReplaceCandidate = false;
    await type('Sixth version'); await flush(300); await flush(1500);
    assert.equal(action.disabled,true,'a candidate report does not authorize replacing manual numeric edits');
    window.TaxonomyState.currentScores = {};
    window.TaxonomyState.recoveryContext = null;
    canReplaceCandidate = false;
    await type('Seventh version'); await flush(300); await flush(1500);
    assert.equal(action.disabled,true,'unbound imported candidate evidence cannot authorize replacement');
    window.TaxonomyState.currentRelationSearchReport = {policy:'legacy',sources:[{node:{id:'BP-1'}}]};
    window.TaxonomyState.lastAnalysisScope = scope;
    plan = 'EXTEND';
    await type('Eighth version'); await flush(300); await flush(1500);
    assert.equal(action.disabled,true,'a legacy result cannot be silently converted into candidate review');
    plan = 'NEW';
    window.TaxonomyState.currentRelationSearchReport = {policy:'candidate-review-v1',sources:[]};
    window.TaxonomyState.currentReasons = {'BP-1':'Manual reason after provider failure'};
    await type('Ninth version'); await flush(300); await flush(1500);
    assert.equal(action.disabled,true,'an empty source report cannot authorize discarding a scoreless manual reason');
    window.TaxonomyState.currentReasons = {};
    window.TaxonomyState.currentNodeAssessments = {'BP-1':[{disposition:'required'}]};
    await type('Tenth version'); await flush(300); await flush(1500);
    assert.equal(action.disabled,true,'an empty source report cannot authorize discarding a manual node assessment');
});

test('live preview carries the admitted organizational unit through tree, layers and graph without a full analysis', async () => {
    const f = livePreviewFixture(true);
    const assignment = {unitId:'finance',name:'Finanzverwaltung',sourceId:'BP'};
    f.data.nodes[1].responsibility = assignment;
    await f.enable('Initial'); await f.resolve(f.requests[0]);
    for (const region of [f.el('Tree'),f.el('Components')]) {
        assert.match(f.textOf(region), /views.diagram.responsibleUnit Finanzverwaltung/);
    }
    assert.deepEqual(JSON.parse(JSON.stringify(f.graphs[0].nodes[0].responsibility)),assignment);
    assert.equal(f.jobs.length,0);
    assert.deepEqual(f.window.TaxonomyState.currentScores,{saved:75});
});

test('one live element requests a pinned LLM explanation in the selected language and rejects a late response after editing', async () => {
    const f = livePreviewFixture(true), explanations = [];
    f.window.TaxonomyContentLanguage = {analysis:() => 'de',uiLanguage:() => 'de'};
    f.window.AnalysisApi.justifyPreview = (payload,signal) => {
        const request = {payload,signal,...deferred()}; explanations.push(request); return request.promise;
    };
    await f.enable('Initial'); await f.resolve(f.requests[0]);
    const row = () => f.el('Components').querySelectorAll('li').find(n => n.dataset.code === 'BP-1');
    const disclosure = row().querySelector('details');
    disclosure.open = true; await disclosure.fire('toggle');
    const button = disclosure.querySelector('button');
    const firstExplanation = button.click();
    await tick();
    assert.equal(explanations.length,1);
    assert.deepEqual(JSON.parse(JSON.stringify(explanations[0].payload)),{
        preview:{businessText:'Initial',taxonomyRoots:['BP'],expectedSemanticRevision:4,architectureFragments:false},
        nodeCode:'BP-1',expectedCatalogueRevision:'catalogue',provider:'CUSTOM_OPENAI',analysisLanguage:'de'
    });
    assert.equal(f.jobs.length,0,'A single explanation does not start a full catalogue run');
    explanations[0].resolve({nodeCode:'BP-1',justification:'Der Katalogpfad unterstützt die beschriebene Archivierung.'});
    await firstExplanation;
    assert.match(f.textOf(disclosure), /Der Katalogpfad unterstützt/);
    assert.match(f.textOf(disclosure), /reason.generated/);
    assert.equal(f.graphs[0].nodes[0].llmExplanation,'Der Katalogpfad unterstützt die beschriebene Archivierung.');
    assert.deepEqual(f.window.TaxonomyState.currentScores,{saved:75});
    const lateExplanation = button.click();
    await tick();
    assert.equal(explanations.length,2);
    await f.type('Edited');
    assert.ok(explanations[1].signal.aborted);
    explanations[1].resolve({nodeCode:'BP-1',justification:'Obsolete explanation'}); await lateExplanation;
    assert.doesNotMatch(f.textOf(f.el('Components')), /Obsolete explanation|Der Katalogpfad unterstützt/);
    assert.equal(f.graphs[0].nodes[0].llmExplanation,null);
});

function liveCandidateReport() {
    const part = {source:{id:'BP-1'},text:'Archive the record',quote:'record',condition:'When accepted'};
    const edge = {contribution:part,target:{id:'BP-2'},direction:'OUTGOING',type:'USES',evidence:{
        targetId:'BP-2',outcome:'VERIFIED',quote:'authenticate',contribution:'User identity',condition:'If signed',
        necessity:'OPTIONAL',rationale:'Verify the signer <verbatim>'}};
    return {policy:'candidate-review-v9/decision-polarity-v1',sources:[
        {node:{id:'BP-1'},contributions:[part],rationale:'Draft finding'},
        {node:{id:'BP-2'},contributions:[],question:'Who is the signer?'}],result:{edges:[edge,
            {...edge,direction:'INCOMING'}, {...edge,type:'OTHER',evidence:{...edge.evidence,outcome:'MATCH'}},
            {...edge,type:'MISMATCH',evidence:{...edge.evidence,targetId:'BP-3'}},
            {...edge,target:{id:'BP-3'},evidence:{...edge.evidence,targetId:'BP-3'}},
            {...edge,direction:'UNKNOWN'}]}};
}

function recoveringLivePreview() {
    const f = livePreviewFixture(true);
    const request = {businessText:'Please authenticate the record',candidateReview:true,
        expectedCatalogueRevision:'catalogue',expectedSemanticRevision:4,analysisScope:f.selected.scope};
    f.window.TaxonomyState = {analysisRecovery:{id:'saved',state:'RUNNING'},
        recoveryContext:{id:'saved',confirmed:true,workspaceId:'desk',request}};
    f.window.TaxonomyAnalysisRecovery.matchesReviewSelection = () => true;
    f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'OBSERVE'});
    f.input.value = request.businessText;
    return f;
}

test('reconnected live review retains only the newest provisional projection until the graph is ready',async()=>{
    const f = recoveringLivePreview();
    const present = f.window.TaxonomyAnalysisPreview.presentRecoveredProgress;
    const update = {status:'IN_PROGRESS',relationSearchReport:liveCandidateReport(),sequence:3};
    await f.document.fire('taxonomy:analysis-recovery-updated');
    await f.clock.advance();
    assert.equal(f.live.checked,true);
    present('saved',update);
    present('saved',{...update,sequence:2,relationSearchReport:null});
    await f.resolve(f.requests[0]);
    const graph = f.graphs[0], state = f.window.TaxonomyState;
    assert.equal(graph.nodes[0].reviewProvisional,true);
    assert.equal(graph.edges[0].previewEvidence[1].provisional,true);
    assert.equal(graph.edges[0].previewEvidence[1].rationale,'Verify the signer <verbatim>');
    assert.equal(state.currentRelationSearchReport,undefined);
    assert.equal(f.el('Decision').hidden,true);
    const updates = graph.updates;
    present('saved',{...update,sequence:4});
    present('other',{...update,sequence:5,relationSearchReport:null});
    await f.document.fire('taxonomy:analysis-recovery-updated');
    assert.equal(graph.updates,updates);
    assert.match(f.el('Refinement').textContent,/runningReview/);
    state.analysisRecovery.state = 'CANCELLED';
    await f.document.fire('taxonomy:analysis-recovery-updated');
    present('saved',{...update,sequence:6});
    assert.equal(graph.edges.length,1);
    assert.deepEqual(Array.from(graph.edges[0].previewEvidence,item=>item.kind),['PREPARED']);
    assert.equal(f.jobs.length,0);
});

for (const state of ['PAUSED','STOPPED','COMPLETED']) test('a '+state+' review shows only confirmed saved reasons after reconnecting', async () => {
    const f = recoveringLivePreview(), saved = f.window.TaxonomyState;
    await f.document.fire('taxonomy:analysis-recovery-updated');
    await f.clock.advance(); await f.resolve(f.requests[0]);
    const graph = f.graphs[0];
    f.window.TaxonomyAnalysisPreview.presentRecoveredProgress('saved',
        {status:'IN_PROGRESS',relationSearchReport:liveCandidateReport(),sequence:1});
    assert.equal(graph.nodes[0].reviewProvisional,true);
    saved.analysisRecovery.state = state;
    if (state === 'COMPLETED') f.window.TaxonomyAnalysisRecovery.startPlan = () =>
        ({kind:'REUSE',request:saved.recoveryContext.request});
    saved.currentRelationSearchReport = liveCandidateReport();
    saved.currentRelationSearchReport.result.edges[0].evidence.rationale = 'Saved reason';
    saved.lastAnalyzedText = f.input.value;
    f.window.__TaxonomyAnalysisSessionContext = {matchesAnalysisReference:() => false};
    await f.document.fire('taxonomy:analysis-recovery-updated');
    assert.equal(graph.edges[0].previewEvidence.length,1);
    f.window.__TaxonomyAnalysisSessionContext.matchesAnalysisReference = () => true;
    await f.document.fire('taxonomy:analysis-recovery-updated');
    assert.equal(graph.nodes[0].reviewProvisional,false);
    assert.equal(graph.edges[0].previewEvidence[1].rationale,'Saved reason');
    assert.match(f.el('Refinement').textContent,state === 'COMPLETED' ? /reviewedSuccess/ : /reviewedPartial/);
    assert.match(f.el('Refinement').textContent,/verifiedCount/);
    assert.equal(f.el('Refine').disabled,true);
    assert.equal(f.jobs.length,0);
});

test('reconnected progress cannot cross a catalogue, selection, operation or permission boundary',async()=>{
    const f = recoveringLivePreview(), saved = f.window.TaxonomyState;
    await f.document.fire('taxonomy:analysis-recovery-updated');
    await f.clock.advance(); await f.resolve(f.requests[0]);
    const publish = () => f.window.TaxonomyAnalysisPreview.presentRecoveredProgress('saved',
        {status:'IN_PROGRESS',relationSearchReport:liveCandidateReport(),sequence:1});
    saved.recoveryContext.request.expectedCatalogueRevision = 'other';
    publish();
    saved.recoveryContext.request.expectedCatalogueRevision = 'catalogue';
    saved.recoveryContext.confirmed = false;
    publish();
    saved.recoveryContext.confirmed = true;
    f.window.TaxonomyAnalysisRecovery.matchesReviewSelection = () => false;
    publish();
    f.window.TaxonomyAnalysisRecovery.matchesReviewSelection = () => true;
    f.account.analysisExecutionAllowed = false;
    publish();
    assert.equal(f.graphs[0].updates,0);
});

test('the visible draft receives scoped candidate reviews and directed findings before the final report replaces them',async()=>{
    const f=livePreviewFixture(true);
    f.window.TaxonomyState={};
    await f.enable('Please authenticate the record'); await f.resolve(f.requests[0]);
    const graph=f.graphs[0], original=graph.edges[0].id;
    const disclosure=f.el('Components').querySelector('details');
    disclosure.open=true; await disclosure.fire('toggle');
    await f.window.TaxonomyAnalysisPreview.prepareAndRefine();
    assert.equal(f.requests.length,1,'an admitted visible draft needs no new retrieval');
    const job=f.jobs[0].owner;
    assert.equal(job.expectedScope.repositoryId,'repo');
    assert.equal(job.expectedScope.branch,'draft');
    const draft=liveCandidateReport();
    const update={status:'IN_PROGRESS',relationSearchReport:draft,sequence:5};
    job.present('wrong-run',update);
    assert.equal(graph.updates,0);
    job.present('run-1',update);
    assert.equal(f.graphs.length,1);
    assert.equal(graph.nodes[0].reviewProvisional,true);
    assert.equal(graph.nodes[1].assessmentState,'QUESTIONED');
    assert.match(f.textOf(disclosure),/Draft finding/);
    assert.match(f.textOf(f.el('Tree')),/reviewProvisional.*reviewSupported/);
    assert.equal(graph.edges.length,3,'verified directed discoveries extend the provisional graph');
    assert.equal(graph.nodes.find(node => node.nodeCode === 'BP-3')?.title,'BP-3');
    const [existing,incoming]=graph.edges;
    assert.equal(existing.id,original);
    assert.deepEqual(Array.from(existing.previewEvidence,item=>item.kind),['PREPARED','REVIEWED']);
    const proof=existing.previewEvidence[1];
    assert.equal(proof.provisional,true);
    assert.equal(proof.rationale,'Verify the signer <verbatim>');
    assert.equal(proof.necessity,'OPTIONAL');
    assert.deepEqual(Array.from(proof.conditions),['When accepted','If signed']);
    assert.equal(incoming.sourceCode,'BP-2');
    assert.equal(incoming.targetCode,'BP-1');
    assert.equal(f.window.TaxonomyState.currentRelationSearchReport,undefined);
    assert.equal(f.el('Decision').hidden,true);
    const changes=graph.updates;
    const counts=f.el('Refinement').textContent;
    assert.match(counts,/runningReview/);
    job.present('run-1',{...update,sequence:6});
    job.present('run-1',{...update,sequence:4,relationSearchReport:null});
    assert.equal(f.el('Refinement').textContent,counts);
    assert.equal(graph.updates,changes,'unchanged and out-of-order observations preserve the visible evidence');
    const report=liveCandidateReport();
    report.sources[0].rationale='Final finding';
    report.result.edges=[report.result.edges[0]];
    f.window.TaxonomyState.currentRelationSearchReport=report;
    job.present('run-1',{status:'PARTIAL',relationSearchReport:report});
    job.present('run-1',{...update,sequence:7});
    assert.equal(graph.nodes[0].reviewProvisional,false);
    assert.doesNotMatch(f.textOf(f.el('Tree')),/reviewProvisional/);
    assert.match(f.textOf(disclosure),/Final finding/);
    assert.equal(graph.edges.length,1);
    assert.equal(graph.nodes.some(node => node.nodeCode === 'BP-3'),false);
    assert.equal(graph.edges[0].previewEvidence[1].provisional,false);
    assert.equal(graph.edges[0].id,original);
    assert.equal(f.el('Decision').hidden,false);
});

for (const end of ['edit','branch','rejected','retainLocalEvidence','cancelled']) {
    test('a provisional verified edge without source rows is withdrawn on '+end,async()=>{
        const f=livePreviewFixture(true);
        f.window.TaxonomyState={};
        await f.enable('Please authenticate the record'); await f.resolve(f.requests[0]);
        await f.el('Refine').click();
        const job=f.jobs[0].owner, graph=f.graphs[0];
        const report={...liveCandidateReport(),sources:[],truncated:true};
        const update={status:'IN_PROGRESS',relationSearchReport:report};
        job.present('run-1',update);
        assert.equal(graph.edges.length,3);
        if (end==='edit') await f.type('New request');
        else if (end==='branch') {
            f.selected.source.branch='main';
            await f.document.fire('taxonomy:architecture-scope-changed');
            assert.ok(graph.destroyed);
            assert.equal(job.current(),false);
            return;
        }
        else if (end==='cancelled') job.present('run-1',{status:'CANCELLED',relationSearchReport:report});
        else job[end]();
        job.present('run-1',update);
        assert.equal(graph.edges.length,1);
        assert.deepEqual(Array.from(graph.edges[0].previewEvidence,item=>item.kind),['PREPARED']);
    });
}

test('a refused live refinement reports the permission failure without waiting for the preview timeout', async () => {
    const f = livePreviewFixture();
    f.account.analysisExecutionAllowed = false;
    f.input.value = 'Initial';
    let failure;
    f.window.TaxonomyAnalysisPreview.prepareAndRefine().catch(error => { failure = error; });
    await f.clock.advance();
    assert.match(failure?.message || '', /permission/);
    assert.equal(f.requests.length, 0);
    assert.equal(f.jobs.length, 0);
});

test('the main candidate action waits for a current preview and retains the existing replacement guard', async () => {
    const f = livePreviewFixture();
    f.window.TaxonomyState = {};
    f.input.value = 'Initial';
    const started = f.window.TaxonomyAnalysisPreview.prepareAndRefine();
    assert.equal(f.window.TaxonomyAnalysisPreview.prepareAndRefine(),started);
    await f.clock.advance();
    assert.equal(f.jobs.length,0);
    await f.resolve(f.requests[0]);
    assert.deepEqual(JSON.parse(JSON.stringify(await started)),{started:true});
    assert.equal(f.jobs.length,1);
    assert.equal(f.jobs[0].owner.pins.expectedCatalogueRevision,'catalogue');
    assert.equal(f.jobs[0].owner.pins.expectedSemanticRevision,4);
    assert.equal(f.jobs[0].owner.pins.candidateReview,true);
    assert.equal(f.jobs[0].owner.manual,true);

    const retained = livePreviewFixture();
    retained.input.value = 'Initial';
    retained.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'NEW',request:{analysisScope:{taxonomyRoots:['BP']}}});
    const refused = retained.window.TaxonomyAnalysisPreview.prepareAndRefine();
    const rejected = assert.rejects(refused,/retained/);
    await retained.clock.advance(); await retained.resolve(retained.requests[0]); await rejected;
    assert.equal(retained.jobs.length,0);
    const confirmedReplacement = retained.window.TaxonomyAnalysisPreview.prepareAndRefine({forceNew:true});
    await retained.clock.advance(150); await retained.resolve(retained.requests[1]);
    await confirmedReplacement;
    assert.equal(retained.jobs.length,1);
    assert.equal(retained.jobs[0].owner.forceNew,true);
    assert.equal(retained.jobs[0].owner.pins.candidateReview,true);
    assert.equal(retained.jobs[0].owner.pins.expectedCatalogueRevision,'catalogue');
    assert.equal(retained.jobs[0].owner.pins.expectedSemanticRevision,4);
});

for (const interactive of [false,true]) test(`the targeted Copilot action remains automatic with interactive=${interactive}`, async () => {
    const f = livePreviewFixture();
    f.window.TaxonomyState = {};
    f.element('input','interactiveMode').checked = interactive;
    f.input.value = 'Initial';
    const started = f.window.TaxonomyAnalysisPreview.prepareAndRefine({manual:false});
    await f.clock.advance();
    await f.resolve(f.requests[0]);
    await started;
    assert.equal(f.jobs.length,1);
    assert.equal(f.jobs[0].owner.manual,false);
    assert.equal(f.jobs[0].owner.pins.candidateReview,true);
});

test('the main action can continue the same accepted candidate cohort after a partial live result', async () => {
    const f = livePreviewFixture();
    f.window.TaxonomyState = {};
    f.input.value = 'Initial';
    const first = f.window.TaxonomyAnalysisPreview.prepareAndRefine();
    await f.clock.advance(); await f.resolve(f.requests[0]); await first;
    const report = {policy:'candidate-review-v1',sources:[{node:{id:'BP-1'},contributions:[]}]};
    f.window.TaxonomyState.currentRelationSearchReport = report;
    f.window.TaxonomyState.lastAnalysisScope = f.selected.scope;
    f.jobs[0].owner.present('run-1',{status:'PARTIAL',relationSearchReport:report});
    f.window.TaxonomyAnalysisRecovery.startPlan = () => ({kind:'EXTEND',request:{analysisScope:f.selected.scope}});
    f.window.TaxonomyAnalysisRecovery.canReplaceGeneratedCandidate = () => true;
    const next = f.window.TaxonomyAnalysisPreview.prepareAndRefine();
    next.catch(() => {});
    await f.clock.advance(150);
    assert.equal(f.requests.length,2,'a terminal preview owner must release a permitted same-cohort continuation');
    await f.resolve(f.requests[1]); await next;
    assert.equal(f.jobs.length,2);
    assert.equal(f.jobs[1].owner.forceNew,false);
    assert.equal(f.jobs[1].owner.pins.candidateReview,true);
    assert.equal(f.jobs[0].cancelled,0,'accepted prior results remain retained rather than cancelled');
});

test('interactive analysis makes the automatic approach inactive while preserving its next-run choice', async () => {
    const f = dom(), interactive = f.element('input','interactiveMode');
    const execution = f.element('select','analysisExecutionMode'); execution.value = 'TARGETED';
    const hint = f.element('p','analysisExecutionHint');
    const browse = source('core/taxonomy-browse.js');
    const start = browse.indexOf('// Sync interactive mode checkbox state');
    const end = browse.indexOf("document.getElementById('expandAll')",start);
    assert.ok(start >= 0 && end > start);
    vm.runInNewContext(`(function () {${browse.slice(start,end)}})();`,{document:f.document,S:{},t:key => key});
    assert.equal(execution.disabled,false);
    assert.match(hint.textContent,/targetedHint/);
    interactive.checked = true; await interactive.fire('change');
    assert.equal(execution.disabled,true);
    assert.match(hint.textContent,/interactiveHint/);
    execution.value = 'EXHAUSTIVE'; await f.document.fire('taxonomy:analysis-draft-restored');
    assert.equal(execution.disabled,true);
    assert.match(hint.textContent,/interactiveHint/);
    interactive.checked = false; await interactive.fire('change');
    assert.equal(execution.disabled,false);
    assert.equal(execution.value,'EXHAUSTIVE');
    assert.match(hint.textContent,/exhaustiveHint/);
});

for (const options of [
    {interactiveMode:false,executionMode:'TARGETED'},
    {interactiveMode:false,executionMode:'EXHAUSTIVE'},
    {interactiveMode:true,executionMode:'EXHAUSTIVE'}
]) test(`restored analysis options refresh method availability after later transport listeners: ${JSON.stringify(options)}`, async () => {
    const f=dom(), interactive=f.element('input','interactiveMode');
    const execution=f.element('select','analysisExecutionMode'), hint=f.element('p','analysisExecutionHint');
    interactive.checked=!options.interactiveMode;
    execution.value='TARGETED';
    const C={S:{},observeDraftChanges:update=>update()};
    const runtime={restoredPayload:{analysisOptions:options}};
    const context=vm.createContext({document:f.document,C,S:C.S,runtime,t:key=>key,window:{}});
    const browse=source('core/taxonomy-browse.js');
    const start=browse.indexOf('// Sync interactive mode checkbox state');
    const end=browse.indexOf("document.getElementById('expandAll')",start);
    assert.ok(start>=0&&end>start);
    vm.runInContext(`(function(){${browse.slice(start,end)}})();`,context);
    assert.equal(execution.disabled,!options.interactiveMode);

    // The dynamic session transport is registered after browse initialization.
    // Run its real restore functions and listener in that order, without a change event.
    const transport=source('core/taxonomy-analysis-session-transport.js');
    const restoreStart=transport.indexOf('function restoreOptions(');
    const restoreEnd=transport.indexOf('function resetBusyControls(',restoreStart);
    const listenerStart=transport.indexOf("document.addEventListener('taxonomy:analysis-draft-restored'");
    const listenerEnd=transport.indexOf("document.addEventListener('change'",listenerStart);
    assert.ok(restoreStart>=0&&restoreEnd>restoreStart&&listenerStart>=0&&listenerEnd>listenerStart);
    vm.runInContext(transport.slice(restoreStart,restoreEnd)+transport.slice(listenerStart,listenerEnd),context);
    await f.document.fire('taxonomy:analysis-draft-restored');
    assert.equal(interactive.checked,options.interactiveMode);
    assert.equal(C.S.interactiveMode,options.interactiveMode);
    assert.equal(execution.value,options.executionMode,'The saved next-run choice remains intact');
    assert.equal(execution.disabled,options.interactiveMode,'Availability must reflect the restored checkbox');
    assert.equal(hint.textContent,'analysis.execution.'+(options.interactiveMode?'interactiveHint'
        :options.executionMode==='EXHAUSTIVE'?'exhaustiveHint':'targetedHint'));
});

test('contribution percentages follow the complete parent path and remain stable across review filters', () => {
    const window = {TaxonomyI18n:{t:(key,...args) => [key,...args].join(' '),getLocale:() => 'en'}};
    vm.runInNewContext(source('core/decision-review-tree.js'),{window});
    const tree = [{code:'BP',children:[{code:'BP-1',children:[]},{code:'BP-2',children:[{code:'BP-3',children:[]}]},
        {code:'BP-4',children:[]}]}];
    const analysis = {candidateCohortSize:3,relationSearchReport:{sources:[
        {node:{id:'BP-1'},contributions:[{text:'One',quote:'Requirement'}]},
        {node:{id:'BP-3'},contributions:[{text:'Two'},{text:'Three'},{text:'Four'}]}
    ]},scores:{}};
    const full = window.TaxonomyDecisionReviewTree.project(tree,analysis,'all');
    const filtered = window.TaxonomyDecisionReviewTree.project(tree,analysis,'contributions');
    const shares = result => [result.nodes[0].decisionReview.contributionShare,
        result.nodes[0].children[0].decisionReview.contributionShare,
        result.nodes[0].children[1].decisionReview.contributionShare,
        result.nodes[0].children[1].children[0].decisionReview.contributionShare];
    assert.deepEqual(shares(full),[100,25,75,100]);
    assert.deepEqual(shares(filtered),shares(full));
    assert.match(full.shareExplanation,/shareExplanation/);
    assert.deepEqual(analysis.scores,{});
    assert.equal(tree[0].decisionReview,undefined,'The retained catalogue is not mutated');
});
