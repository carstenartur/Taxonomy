import test, {afterEach} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import canonicalFixture from './canonical-api-fixture.cjs';
afterEach(() => canonicalFixture.dispose());
const base = new URL('../../taxonomy-app/src/main/resources/static/js/', import.meta.url);
const source = path => fs.readFileSync(new URL(path, base), 'utf8');
const commit = 'a'.repeat(40);
const selected = {repositoryId:'fixture-repo', workspaceScopeKey:'fixture-workspace', branch:'feature/evidence', commit};
const evidence = {repositoryId:selected.repositoryId, workspaceId:selected.workspaceScopeKey, workspaceScopeKey:selected.workspaceScopeKey,
    branch:selected.branch, commitId:commit, queryPolicy:'git-present-weighted-bfs-v1',readAuthority:'GIT_BRANCH_PROJECTION',
    requestedMaxHops:99,effectiveMaxHops:5,minimumRelevance:.2,hopDecay:.7,completeness:'COMPLETE_WITHIN_QUERY_POLICY',
    absenceScope:'Only within the selected snapshot and query policy.'};
const escapeHtml = value => String(value ?? '').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const settle = () => new Promise(resolve => setImmediate(resolve));
function graphFixture(escaping = escapeHtml) {
    const ids = new Map(), events = new Map(), calls = [];
    function element(id) { if(!ids.has(id)) ids.set(id,{id,value:'',checked:false,style:{},events:{},innerHTML:'',
        addEventListener(kind,cb){this.events[kind]=cb;},querySelectorAll(){return[];},setAttribute(){}}); return ids.get(id); }
    for (const id of ['graphResultsArea','graphResultsContent','graphResultContext','requirementImpactResults','graphApqcFilter','requirementImpactBtn','businessText','graphMaxHops','graphNodeInput','graphUpstreamBtn']) element(id);
    element('graphMaxHops').value='2'; element('businessText').value='Authored requirement';
    let current = {...selected};
    const document = {addEventListener(kind,cb){if(!events.has(kind))events.set(kind,[]);events.get(kind).push(cb);},
        getElementById:id=>ids.get(id)||null,querySelectorAll:()=>[]};
    const sandbox=vm.createContext({document,console,URL,URLSearchParams,TaxonomyI18n:{t:(key,...args)=>key+' '+args.join(' ')},
        TaxonomyUtils:{escapeHtml:escaping},TaxonomyState:{currentScores:{A:90}},
        __TaxonomyAnalysisSessionContext:{runtime:{workspaceId:selected.workspaceScopeKey,analysisGeneration:0}},
        TaxonomyAppChrome:{getContext:()=>({architecture:current})},
        TaxonomyArchitectureLifecycle:{ready:async()=>({context:current}),selectedContext:()=>current},
        fetch:async input=>{
            const url=new URL(String(input),'https://fixture.test/');
            const upstream=url.pathname.match(/^\/api\/graph\/node\/(.+)\/upstream$/);
            if(upstream)return Response.json({originNodeCode:decodeURIComponent(upstream[1]),direction:'UPSTREAM',
                neighbors:[],traversedRelationships:[],evidence});
            if(url.pathname==='/api/graph/apqc-hierarchy')return Response.json({nodes:[],evidence});
            if(url.pathname==='/api/graph/impact')return Response.json({impactedElements:[],traversedRelationships:[],evidence});
            throw new Error('Unexpected request: '+url);
        }});
    sandbox.window=sandbox;
    canonicalFixture.install(sandbox,['api/analysis-api.js']);
    const actualApi=sandbox.AnalysisApi;
    // Observe the real named boundaries while allowing tests to inject a deliberately late domain response.
    const api={...actualApi,
        graphUpstream:(code,hops,ctx)=>{calls.push({code,hops,ctx});return actualApi.graphUpstream(code,hops,ctx);},
        apqcHierarchy:ctx=>{calls.push({kind:'apqc',ctx});return actualApi.apqcHierarchy(ctx);},
        requirementImpact:(payload,ctx)=>{calls.push({kind:'impact',payload,ctx});return actualApi.requirementImpact(payload,ctx);}};
    sandbox.AnalysisApi=api;
    // Canonical owns its captured transport; a consumer bypass remains observable as a raw call.
    const directFetch=sandbox.fetch;
    sandbox.fetch=(...args)=>{calls.push({kind:'raw'});return directFetch(...args);};
    vm.runInContext(source('shared/taxonomy-graph.js'),sandbox);
    return {sandbox,ids,events,calls,api,graph:sandbox.TaxonomyGraph,setCurrent:value=>{current=value;},boot:()=>events.get('DOMContentLoaded')?.forEach(cb=>cb())};
}
test('graph calls carry the captured selected tuple and discard a response after context movement',async()=>{
    const f=graphFixture(); let resolve; f.api.graphUpstream=(code,hops,ctx)=>{f.calls.push({code,hops,ctx});return new Promise(r=>resolve=r);};
    let rendered=false; f.graph.fetchUpstream('A',2,()=>{rendered=true;}); await settle();
    assert.deepEqual(f.calls[0].ctx && JSON.parse(JSON.stringify(f.calls[0].ctx)),selected);
    f.setCurrent({...selected,commit:'b'.repeat(40)});resolve({evidence});await settle();assert.equal(rendered,false);
});
test('graph evidence and edge provenance remain visible and escaped even for an empty bounded answer',()=>{
    const f=graphFixture();
    const html=f.graph.renderNeighborhoodResult({direction:'UPSTREAM',originNodeCode:'A',neighbors:[],traversedRelationships:[],evidence});
    assert.ok(html.includes(commit)); assert.ok(html.includes('feature/evidence'));assert.ok(html.includes('99'));assert.ok(html.includes('5'));
    const edges=f.graph.renderRelationshipsTable([{sourceCode:'A',targetCode:'B',relationType:'SUPPORTS',propagatedRelevance:.8,hopDistance:1,
        evidence:{commitId:commit,causationId:'decision-1',provenance:'<untrusted>',status:'proposed',confidence:.9}}]);
    assert.ok(edges.includes('&lt;untrusted&gt;'));assert.ok(edges.includes('proposed'));assert.ok(edges.includes('decision-1'));
});
test('APQC consumes nodes and evidence through the scoped named API',async()=>{
    const f=graphFixture();f.boot();f.ids.get('graphApqcFilter').checked=true;f.ids.get('graphApqcFilter').events.change();await settle();
    assert.deepEqual(f.calls[0].ctx && JSON.parse(JSON.stringify(f.calls[0].ctx)),selected);
    assert.ok(f.ids.get('graphResultsContent').innerHTML.includes(commit));
});
test('requirement impact uses the named scoped boundary and retains evidence on empty results',async()=>{
    const f=graphFixture();vm.runInContext(source('relations/taxonomy-relations.js'),f.sandbox);f.boot();
    f.ids.get('requirementImpactBtn').events.click();await settle();
    assert.equal(f.calls.filter(call=>call.kind==='impact').length,1);assert.equal(f.calls.filter(call=>call.kind==='raw').length,0);
    assert.deepEqual(f.calls[0].ctx && JSON.parse(JSON.stringify(f.calls[0].ctx)),selected);
    assert.ok(f.ids.get('requirementImpactResults').innerHTML.includes(commit));
});
function detailFixture(language = 'en') {
    const taskList={children:[],appendChild(node){this.children.push(node);},
        set textContent(value){this.children=[];}};
    const sandbox=vm.createContext({URL,URLSearchParams,queueMicrotask,document:{documentElement:{lang:language},addEventListener(){},
        getElementById:id=>id==='taskList'?taskList:null,createElement:()=>({innerHTML:'',className:''})},
        location:{origin:'https://taxonomy.test',pathname:'/projects/1/requirements/2',search:''},TaxonomyUtils:{escapeHtml},
        TaxonomyI18n:{getBasePath:()=>'',resolveUrl:v=>v,formatEnum:v=>v}});sandbox.window=sandbox;
    vm.runInContext(source('portfolio/saved-evidence-perspectives.js'),sandbox);
    vm.runInContext(source('core/taxonomy-requirement-evidence.js'),sandbox);
    // Inspect the production renderer without changing its body or adding a production test hook.
    vm.runInContext(source('portfolio/requirement-detail.js').replace(/\}\)\(\);\s*$/,
        'window.detailReview = {state,renderResult:renderAnalysisSummary,renderTasks,renderClarificationAction}; })();'),sandbox);
    return {review:sandbox.detailReview,taskList};
}
function detailHtml(detail, language = 'en') {
    return detailFixture(language).review.renderResult(detail);
}

for (const language of ['en','de']) for (const [questions,allowed] of [
    ['architecture',true],['architecture',false],['author',true],['both',true]
]) test(`${language} portfolio open ${questions} questions remain visible after a successful run (${allowed?'editor':'reader'})`,()=>{
    const {review,taskList}=detailFixture(language);
    const summary={id:'completed-snapshot',projectId:1,requirementId:2,requirementVersionId:3,requirementVersionNumber:1,status:'SUCCESS'};
    const architectural=questions!=='author';
    const author=questions!=='architecture';
    const question='Who reviews the evidence?';
    const span={start:0,end:6,exactText:'Title.'};
    const design={sourceSha256:'a'.repeat(64),status:architectural?'PARTIAL':'PROPOSED',steps:[{id:'S1',action:'Read evidence'}],transfers:[],
        gaps:architectural?['Passage 1: '+question]:[],unassessedSources:architectural?[span]:[],
        clarifications:architectural?[{source:span,question}]:[]};
    const detail={summary,analysis:{status:'SUCCESS',functionalDesign:design},elementMappings:[]};
    Object.assign(review.state,{requirement:{id:2,requirementKey:'REQ-2',currentVersionId:3,currentAnalysisSnapshotId:summary.id,
        currentVersion:{id:3,versionNumber:1,source:{sourceArtifactId:7}}},snapshots:[summary],snapshotDetail:detail,
        snapshotContext:()=>true,versions:[{id:3,decisionSectionPresent:author}],account:{architectureMutationAllowed:allowed},
        portfolio:{selectedSnapshotVersionIds:{2:3},selectedSnapshotStatuses:{2:'SUCCESS'},
            solutions:[{requirements:[{requirementId:2,reviewStatus:'CONFIRMED'}]}]}});
    review.renderTasks();
    const tasks=taskList.children.map(node=>node.innerHTML).join('');
    const destination=!allowed?'snapshotOpenQuestions':author?'snapshotClarification':'snapshotArchitectureClarification';
    assert.match(tasks,new RegExp('href="#'+destination+'"'));
    assert.doesNotMatch(tasks,/No open decisions|keine offenen Entscheidungen/);
    assert.match(review.renderResult(detail),/id="snapshotOpenQuestions"/);
    const actions=review.renderClarificationAction(detail);
    if (allowed) {
        if (author) assert.match(actions,/id="snapshotClarification"/);
        if (architectural) assert.match(actions,/id="snapshotArchitectureClarification"/);
    } else assert.equal(actions,'');
    assert.equal(detail.analysis.status,'SUCCESS');
    assert.equal(design.status,architectural?'PARTIAL':'PROPOSED');

    review.state.versions[0].decisionSectionPresent=false;
    detail.analysis.functionalDesign={...design,status:'PROPOSED',gaps:[],unassessedSources:[],clarifications:[]};
    review.renderTasks();
    assert.match(taskList.children.map(node=>node.innerHTML).join(''),/No open decisions|keine offenen Entscheidungen/);
    assert.doesNotMatch(review.renderResult(detail),/id="snapshotOpenQuestions"/);
});

for (const [language, coverageLabel, notEvaluated] of [
    ['en', 'Pattern coverage', 'Not evaluated for this result'],
    ['de', 'Musterabdeckung', 'Für dieses Ergebnis nicht bewertet']
]) {
    test(language + ' portfolio partial result shows frozen source coverage before architecture metrics', () => {
        const heading = language === 'de' ? 'Belege nach Quellpassage' : 'Evidence by source passage';
        const expected = language === 'de' ? '0 von 2 Passagen mit Belegen' : '0 of 2 passages with evidence';
        const register = {sourceSha256:'a'.repeat(64), passages:[{span:{start:0,end:2,exactText:'A.'}},
            {span:{start:2,end:5,exactText:' B.'}}], witnesses:[], stopReason:'TIME_LIMIT',
            overview:{passages:2,withEvidence:0,unvisited:2,unattributable:0,modelVerifiedWitnesses:0,priorities:[],omittedIssues:0}};
        const html = detailHtml({analysis:{status:'PARTIAL',requirementEvidence:register,
            copilot:{schemaVersion:2,state:'SKIPPED_PARTIAL'}}}, language);
        assert.ok(html.includes(expected));
        assert.ok(html.indexOf(heading) < html.indexOf('id="snapshotResultOverview"'));
        assert.match(html,/data-source-passages="portfolio"/);
        assert.match(html,/TIME_LIMIT/);
    });
    function patternResult(patterns, copilot = {}) {
        const html = detailHtml({analysis:{copilot:{schemaVersion:2,state:'COMPLETED',
            gaps:{judgments:[]},patterns,recommendation:{},...copilot}}}, language);
        return {
            metric: html.match(/<article[^>]*>[\s\S]*?<\/article>/g)
                .find(article => article.includes(coverageLabel)),
            panel: html.includes('id="patternResultSection"')
                ? html.slice(html.indexOf('id="patternResultSection"'), html.indexOf('id="recommendationResultSection"')) : ''
        };
    }
    for (const coverage of [0, 1, 37.5]) test(`${language} preserves recorded pattern coverage ${coverage}% independently of full matches`, () => {
        const result = patternResult({patternCoverage:coverage,matchedPatterns:[],incompletePatterns:[{
            patternName:'Authored partial chain',completeness:50,presentSteps:['A USES S'],missingSteps:['S SUPPORTS P']
        }]});
        assert.ok(result.metric.includes(`>${coverage}%</div>`), result.metric);
        assert.ok(!result.metric.includes(notEvaluated), result.metric);
        assert.ok(result.panel.includes(`${coverageLabel}: ${coverage}%`), result.panel);
        assert.match(result.panel,/>50%<\/span>/, 'Individual chain completeness remains separate');
    });
    for (const coverage of [null, undefined]) test(`${language} does not infer missing pattern coverage from matched cards (${coverage})`, () => {
        const result = patternResult({patternCoverage:coverage,matchedPatterns:[{
            patternName:'Authored retained card',completeness:100,presentSteps:['A USES S'],missingSteps:[]
        }],incompletePatterns:[]});
        assert.ok(result.metric.includes(notEvaluated), result.metric);
        assert.ok(result.panel.includes(`${coverageLabel}: ${notEvaluated}`), result.panel);
        assert.match(result.panel,/>100%<\/span>/, 'A retained card does not invent its missing aggregate');
    });
    for (const state of ['SKIPPED_PARTIAL', 'SKIPPED_SCOPE']) test(`${language} leaves skipped pattern coverage unevaluated (${state})`, () => {
        const result = patternResult({patternCoverage:0,matchedPatterns:[],incompletePatterns:[]}, {state});
        assert.ok(result.metric.includes(notEvaluated), result.metric);
        assert.equal(result.panel, '');
    });
    test(`${language} ignores an unsupported retained pattern schema`, () => {
        const result = patternResult({patternCoverage:100,matchedPatterns:[{}],incompletePatterns:[]}, {schemaVersion:1});
        assert.ok(result.metric.includes(notEvaluated), result.metric);
        assert.equal(result.panel, '');
    });
}

test('portfolio shows rule judgments, source and matched versus canonical members without fabricated confidence',()=>{
    const html=detailHtml({analysis:{copilot:{schemaVersion:2,state:'COMPLETE',gaps:{profileId:'authored-profile',profileVersion:'1',
        repositoryId:'fixture-repo',workspaceScopeKey:'fixture-workspace',branch:'feature/evidence',commitId:commit,evidenceCompleteness:'INCOMPLETE',
        evidenceAuthority:'GIT_BRANCH_PROJECTION',judgments:[{ruleId:'needs-support',sourceNodeCode:'S',relationType:'SUPPORTS',targetRoots:['BP'],
        status:'INCONCLUSIVE',observedCount:0,minCount:1,maxCount:null,severity:'WARNING',description:'Evidence missing'}]},
        recommendation:{matchedElements:[{nodeCode:'MATCH'}],acceptedElements:[{nodeCode:'MEMBER'}],proposedElements:[],meanRelevance:null}}}});
    assert.ok(html.includes('needs-support'));assert.ok(html.includes('authored-profile'));assert.ok(html.includes(commit));
    assert.ok(html.includes('INCONCLUSIVE'));assert.ok(html.includes('MATCH'));assert.ok(html.includes('MEMBER'));
    const recommendation=html.slice(html.indexOf('id="recommendationResultSection"'),html.indexOf('id="technicalSnapshotData"'));
    assert.ok(!recommendation.includes('0%'));assert.ok(!recommendation.includes('text-bg-success'));
});

test('portfolio snapshot identifies the retained catalogue, model, scope and profile versions',()=>{
    const html=detailHtml({analysis:{modelBinding:{commit:'b'.repeat(40),semanticRevision:8,modelSha256:'a'.repeat(64),
        catalogueRevision:null,executionCatalogueRevision:'used-3',briefVersion:'brief-7',
        scope:{mode:'TAXONOMIES_ONLY',taxonomyRoots:['BP']},references:[{id:'standard',sourceVersionId:'<edition-4>'}]}}});
    for(const evidence of ['Catalogue assigned to the project','Catalogue used for analysis','used-3','brief-7',
        '&lt;edition-4&gt;','b'.repeat(40),'BP']) assert.ok(html.includes(evidence),evidence);
    assert.ok(!html.includes('<edition-4>'));
});

for (const field of ['repositoryId','workspaceScopeKey','branch','commit']) test(`evidence fence rejects different ${field} and absent proof`,async()=>{
    const f=graphFixture();
    assert.equal(await f.graph.isCurrentEvidence(selected,evidence),true);
    const changed={...selected,[field]:'different'};f.setCurrent(changed);
    assert.equal(await f.graph.isCurrentEvidence(selected,evidence),false);
    f.setCurrent(selected);
    assert.equal(await f.graph.isCurrentEvidence(selected,{...evidence,[field==='commit'?'commitId':field]:'different'}),false);
    assert.equal(await f.graph.isCurrentEvidence(selected,null),false);
});
test('recorded low mean relevance retains percent units and canonical members are separately visible',()=>{
    const html=detailHtml({analysis:{copilot:{schemaVersion:2,state:'COMPLETED',gaps:{judgments:[]},
        recommendation:{matchedElements:[{nodeCode:'MATCH'}],acceptedElements:[{nodeCode:'MEMBER'}],meanRelevance:1}}}})
        .split('<details id="technicalSnapshotData"')[0];
    assert.match(html,/1%/);assert.doesNotMatch(html,/100%/);
    assert.match(html,/Elements in the selected model/);assert.match(html,/MATCH/);assert.match(html,/MEMBER/);
    assert.match(html,/No obligations were evaluated/);assert.doesNotMatch(html,/text-bg-success/);
});

function graphWithProductionEscaping() {
    const utilities=vm.createContext({document:{readyState:'loading',addEventListener(){}}});
    utilities.window=utilities;
    vm.runInContext(source('shared/taxonomy-utils.js'),utilities);
    return graphFixture(utilities.TaxonomyUtils.escapeHtml);
}
test('graph input echoed by the scoped response remains text at the real result HTML sink',async()=>{
    const f=graphWithProductionEscaping();
    const code='<img src=x onerror="window.graphInjected=true"> & "node"';
    f.ids.get('graphNodeInput').value=code;
    f.api.graphUpstream=async(actual,hops,ctx)=>{
        f.calls.push({code:actual,hops,ctx});
        return {originNodeCode:actual,direction:'UPSTREAM',maxHops:hops,totalNeighbors:0,totalRelationships:0,
            neighbors:[],traversedRelationships:[],evidence};
    };
    f.boot();f.ids.get('graphUpstreamBtn').events.click();await settle();
    assert.equal(f.calls[0].code,code,'The request retains the exact user-selected identifier');
    const html=f.ids.get('graphResultsContent').innerHTML;
    assert.ok(html.includes('&lt;img src=x onerror=&quot;window.graphInjected=true&quot;&gt; &amp; &quot;node&quot;'));
    assert.doesNotMatch(html,/<img|<svg|<script/i);
    assert.ok(html.includes(commit));assert.ok(html.includes('graphViewTable'));
    assert.ok(html.includes('&#11014;&#65039;'),'Trusted direction icon remains markup');
    assert.match(html,/graph-stat-value text-secondary">0<\/div>/,'A numeric zero remains visible with the production escaping helper');
});
for(const renderer of ['renderNeighborhoodResult','renderFailureResult']) test(`${renderer} escapes every dynamic summary value`,()=>{
    const f=graphWithProductionEscaping();
    const payload='<svg onload="window.graphInjected=true">';
    const html=f.graph[renderer]({originNodeCode:payload,direction:payload,failedNodeCode:payload,
        totalNeighbors:payload,totalRelationships:payload,totalAffected:payload,maxHops:payload,
        neighbors:[],directlyAffected:[],indirectlyAffected:[],traversedRelationships:[],evidence});
    assert.doesNotMatch(html,/<svg|<script|<img/i);
    assert.ok(html.includes('&lt;svg onload=&quot;window.graphInjected=true&quot;&gt;'));
    assert.ok(html.includes(commit));
});
