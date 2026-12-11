import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';

const window = {TaxonomyI18n:{t:(key, ...args) => [key, ...args].join(' ')}};
const context = {window, TaxonomyI18n:window.TaxonomyI18n};
const scripts = new URL('../../taxonomy-app/src/main/resources/static/js/', import.meta.url);
for (const path of ['portfolio/candidate-review-evidence.js','core/taxonomy-requirement-evidence.js','core/decision-review-tree.js','core/taxonomy-views.js'])
    vm.runInNewContext(readFileSync(new URL(path, scripts), 'utf8'), context);
const projection = window.TaxonomyDecisionReviewTree;
const current = (size, report) => projection.current({currentCandidateCohortSize:size, currentRelationSearchReport:report});
const policy = 'candidate-review-v9/decision-polarity-v1';
const nodes = [{code:'BP', children:[{code:'BP-1964'}, {code:'BP-1101'}]},
    {code:'IP', children:[{code:'IP-1158'}]}];
const quote = 'The panel records its recommendation in the report.';
const report = {policy, sources:[
    {node:{id:'BP-1964'}, rationale:'Publishes the report.', question:'Which panel signs?',
        contributions:[{text:'Record recommendation.',quote,condition:'When authorized.'}]},
    {node:{id:'BP-1101'}, rationale:'No additional duty found.', contributions:[]}
], result:{edges:[{contribution:{source:{id:'BP-1964'},text:'Record recommendation.',quote,condition:'When authorized.'}, target:{id:'IP-1158'}, type:'PRODUCES',
    direction:'OUTGOING', evidence:{targetId:'IP-1158', contribution:'Record recommendation.',outcome:'VERIFIED', necessity:'REQUIRED', quote, rationale:'The report records the outcome.'}}]}};
const review = {...current(32, report), requirement:quote, analysisScope:{taxonomyRoots:['BP','IP']}};
const flatten = nodes => Array.from(nodes).flatMap(node => [node, ...flatten(node.children || [])]);

test('qualitative mode is explicit and a recorded empty cohort remains a review', () => {
    assert.equal(current(null, null),null);
    assert.equal(current(null,{policy:'hierarchical',sources:[]}),null);
    assert.ok(current(0,null));
    assert.ok(current(null,report));
    assert.equal(projection.project(nodes,current(0,null)).summary,'views.review.summary 0 0 0 0');
});
test('complete prepared-route reports retain qualitative review in archived records without a cohort field', () => {
    const complete = {...report, policy:policy + '/complete-prepared-routes-v1'};
    assert.ok(current(null,complete));
    assert.equal(current(null,{...report,policy:policy + '/unrecognized-routing'}),null);
    assert.equal(current(null,{...report,policy:'foreign/complete-prepared-routes-v1'}),null);
    assert.equal(projection.project(nodes,current(null,complete)).summary,'views.review.summaryUnknown 2 1 1');
});
test('project reviewed sources, both relation endpoints and navigation ancestors, retaining quotes and questions', () => {
    const projected=projection.project(nodes,review,'findings');
    const byCode = new Map(flatten(projected.nodes).map(node => [node.code,node.decisionReview]));
    assert.equal(byCode.get('BP').finding,false);
    assert.equal(byCode.get('IP').finding,false);
    assert.match(byCode.get('BP-1964').reason,/When authorized/);
    assert.match(byCode.get('BP-1964').reason,/Which panel signs/);
    assert.ok(byCode.get('BP-1964').reason.includes(quote));
    assert.ok(byCode.get('IP-1158').reason.includes('BP-1964 → PRODUCES → IP-1158'));
    assert.match(byCode.get('BP-1101').label,/noContribution/);
    assert.equal(projected.summary,'views.review.summary 2 32 1 1');
    assert.equal(nodes[0].children[0].decisionReview,undefined);
});
test('only selected evidence is actionable under each qualitative filter', () => {
    for (const mode of ['contributions','questions']) {
        const projected = flatten(projection.project(nodes,review,mode).nodes);
        assert.deepEqual(projected.filter(node => node.decisionReview.finding).map(node => node.code),['BP-1964']);
    }
    assert.deepEqual(flatten(projection.project(nodes,review,'reviewed').nodes)
        .filter(node => node.decisionReview.finding).map(node =>node.code),['BP-1964','BP-1101']);
});
test('a partial catalogue selection omits the total cohort denominator and excluded cross-references', () => {
    const selected = projection.project([nodes[0]],review,'findings');
    assert.equal(selected.summary,'views.review.summaryUnknown 2 1 1');
    assert.ok(!JSON.stringify(selected.nodes).includes('IP-1158'));
});
test('the final missing-family fallback and an explicit family zero have different display states', () => {
    const tree=[{code:'IP-2072',children:[{code:'IP-1286'}]}];
    const details={'IP-1286':{kind:'PRODUCT_SUITABILITY',parentCode:'IP-2072',rawScore:80,parentScore:null,effectiveRelevance:0}};
    const show = window.TaxonomyViews.filterRelevance;
    assert.equal(show(tree,{'IP-1286':0},details,'hide-zero',true)[0].children.length,1);
    assert.equal(show(tree,{'IP-1286':0},details,'positive',true).length,0);
    assert.equal(show(tree,{'IP-1286':0,'IP-2072':0},details,'hide-zero',true).length,0);
});
test('positive parents with all zero children and with open children retain distinct outcomes after filtering', () => {
    const show = window.TaxonomyViews.filterRelevance;
    assert.equal(show(nodes,{BP:1.5,'BP-1964':0,'BP-1101':0},{},'positive',true)[0].decisionBranch,'stop');
    assert.equal(show(nodes,{BP:1.5,'BP-1101':0},{},'positive',true)[0].decisionBranch,'childrenOpen');
    assert.equal(show(nodes,{BP:1.5,'BP-1101':0.5},{},'positive',true)[0].decisionBranch,undefined);
});

test('numeric and qualitative views retain separate conflicting claims and their unchanged quotes', () => {
    const claims = [{evidenceStatus:'SUPPORTED', rationale:'A supported reading', requirementQuote:quote},
        {evidenceStatus:'CONFLICT', rationale:'The revision specifies a different authority.', question:'Which authority?'}];
    const output = window.TaxonomyRequirementEvidence.assessmentText(claims,{locale:'en'});
    for (const text of [quote, 'Which authority?', 'Supported', 'Conflicting evidence']) assert.ok(output.includes(text));
});

test('open questions and unsupported conditions cannot close a relationship in the decision tree', () => {
    const edge = report.result.edges[0];
    const projectEdge = modified => JSON.stringify(projection.project(nodes, {...review,
        relationSearchReport:{...report, result:{edges:[modified]}}}, 'findings').nodes);
    for (const change of [{question:'Who decides?'},{questionOwner:'ARCHITECTURE'},
        {quote:'From another requirement'},{preparedEvidence:[{applicability:[{disposition:'UNKNOWN',requirementQuote:quote}]}]},
        {necessity:'ALTERNATIVE',alternativeGroup:''}]) {
        assert.ok(!projectEdge({...edge, evidence:{...edge.evidence, ...change}}).includes('PRODUCES'));
    }
    assert.ok(!projectEdge({...edge,target:{...edge.target,container:true}}).includes('PRODUCES'));
    assert.ok(projectEdge({...edge,direction:'INCOMING'}).includes('IP-1158 → PRODUCES → BP-1964'));
});
test('both endpoints explain a verified relationship with the source guard and the grounded catalogue condition', () => {
    const edge = report.result.edges[0];
    const passage = 'The panel has authority to approve.';
    const guard = 'Approval is delegated to an authorized panel.';
    const rationale = 'The stated authority satisfies the catalogue condition.';
    const applicability = {conditionIndex:0, disposition:'SATISFIED', requirementQuote:passage, rationale};
    const checked = {...edge.evidence, condition:'', preparedEvidence:[{hypothesis:{conditions:[guard]}, applicability:[applicability]}]};
    const project = proof => flatten(projection.project(nodes, {...review, requirement:quote + ' ' + passage,
        relationSearchReport:{...report, result:{edges:[{...edge, evidence:proof}]}}}, 'findings').nodes);
    for (const code of ['BP-1964','IP-1158']) {
        const reason = project(checked).find(node => node.code === code).decisionReview.reason;
        const relation = reason.slice(reason.indexOf('BP-1964 → PRODUCES → IP-1158'));
        for (const line of [edge.evidence.rationale, quote, 'views.review.condition When authorized.',
                'views.review.catalogueCondition ' + guard, 'views.review.quote ' + passage, rationale])
            assert.ok(relation.includes(line), code + ' lacks ' + line);
    }
    const invalid = {...checked, preparedEvidence:[{hypothesis:{conditions:[guard]}, applicability:[{...applicability,conditionIndex:2}]}]};
    assert.ok(!JSON.stringify(project(invalid)).includes('PRODUCES'));
});

test('all findings retains additional numeric and assessed nodes without changing candidate totals', () => {
    const mixed = {...review, scores:{'IP-1158':0.5,'IP-2':0},nodeAssessments:{'IP-3':[{rationale:'Different reading'}]}};
    const mixedNodes = [nodes[0],{...nodes[1],children:[...nodes[1].children,{code:'IP-2'},{code:'IP-3'}]}];
    const result = projection.project(mixedNodes,mixed,'findings');
    const byCode = new Map(flatten(result.nodes).map(node=>[node.code,node.decisionReview]));
    assert.match(byCode.get('IP-2').label,/scoreRecorded/);
    assert.match(byCode.get('IP-3').label,/nodeAssessment/);
    assert.equal(result.summary,'views.review.summary 2 32 1 1');
    assert.equal(flatten(projection.project(mixedNodes,mixed,'reviewed').nodes).filter(n=>n.decisionReview.finding).length,2);
});

test('portable JSON uses original text and explicit candidate evidence, including an empty cohort', () => {
    const requests = [];
    const app = {TaxonomyI18n:{t:key => key}, TaxonomyApiClient:{captureContext:() => () => true},
        ExportApi:{scoreExport:body => { requests.push(body); return new Promise(() => {}); }}};
    for (const file of ['portfolio/candidate-review-evidence.js','core/decision-review-tree.js','shared/taxonomy-export.js'])
        vm.runInNewContext(readFileSync(new URL(file,scripts),'utf8'), {window:app, TaxonomyI18n:app.TaxonomyI18n,
            document:{addEventListener(){}}});
    const archived = {policy:'candidate-review-v1',sources:[]};
    app.TaxonomyState = {lastAnalyzedText:quote,currentRelationSearchReport:archived,currentCandidateCohortSize:0};
    app.TaxonomyExport.exportJson({}, {}, 'Edited draft', 'RECORDED');
    assert.equal(requests[0].requirement, quote);
    assert.equal(requests[0].candidateCohortSize, 0);
    assert.equal(requests[0].relationSearchReport, archived);
    assert.deepEqual(Object.keys(requests[0].scores), []);
    app.TaxonomyState = {lastAnalyzedText:quote, currentRelationSearchReport:{policy:'legacy-relationship-search'}};
    app.TaxonomyExport.exportJson({BP:0}, {}, quote, 'RECORDED');
    assert.deepEqual(Object.keys(requests[1].scores), ['BP']);
    assert.ok(!Object.hasOwn(requests[1],'relationSearchReport'));
    assert.ok(!Object.hasOwn(requests[1],'candidateCohortSize'));
});
