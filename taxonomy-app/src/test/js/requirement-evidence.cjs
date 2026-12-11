const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = path.resolve(__dirname, '../../main/resources/static/js/core/taxonomy-requirement-evidence.js');

function renderer() {
    const window = {};
    const candidateSource = path.resolve(path.dirname(source), '../portfolio/candidate-review-evidence.js');
    vm.runInNewContext(readFileSync(candidateSource, 'utf8'), {window});
    vm.runInNewContext(readFileSync(source, 'utf8'), {window});
    return window.TaxonomyRequirementEvidence;
}
function claim(overrides = {}) {
    return Object.assign({requirementQuote: 'The storage supports recovery.', subjectKinds: ['PRODUCT'],
        requirementKinds: ['FUNCTIONAL'], contributionType: 'SUPPORTS', evidenceStatus: 'SUPPORTED',
        evidenceBasis: 'EXPLICIT', necessity: 'REQUIRED', scope: 'DELIVERY', condition: '',
        rationale: 'Recovery needs the retained data.', question: ''}, overrides);
}
test('traffic status depends on recorded evidence, independently of scores and relation directness', () => {
    const api = renderer();
    assert.equal(api.status([claim()]), 'SUPPORTED');
    assert.equal(api.status([claim({contributionType:'DIRECT_SUBJECT',evidenceStatus:'UNRESOLVED',question:'Who recovers?'})]), 'UNRESOLVED');
    assert.equal(api.status([claim(), claim({evidenceStatus:'CONFLICT'})]), 'CONFLICT');
    assert.equal(api.status([]), 'NOT_ASSESSED');
    assert.equal(api.status([claim({evidenceStatus:'NOT_APPLICABLE'})]), 'NOT_APPLICABLE');
    assert.equal(api.status([claim({evidenceStatus:'OUT_OF_SCOPE'})]), 'OUT_OF_SCOPE');
});
test('all source evidence and open questions are visible and hostile values remain escaped', () => {
    const api = renderer();
    const question = 'Which <owner> is responsible?';
    const data = {scores:{'BP-1':99}, nodeAssessments:{'BP-1':[claim({evidenceStatus:'UNRESOLVED', question,
        necessity:'OPTIONAL', scope:'EXISTING_ENVIRONMENT', condition:'Only when <approved>',
        requirementQuote:'<ScRiPt>backup note</ScRiPt>', rationale:'Interpretation & explanation'})]}};
    const html = api.html(data, {locale:'de'});
    assert.match(html, /data-requirement-evidence/);
    assert.match(html, /data-evidence-status="UNRESOLVED"/);
    assert.match(html, /Which &lt;owner&gt; is responsible\?/);
    assert.ok(html.includes('&lt;ScRiPt&gt;backup note&lt;/ScRiPt&gt;'));
    assert.match(html, /Only when &lt;approved&gt;/);
    assert.match(html, /Bestehende Umgebung/);
    assert.match(html, /Optional/);
    assert.match(html, /KI-Vorschläge/);
    assert.doesNotMatch(html, /<script\b/i);
    assert.doesNotMatch(html, /99%/);
    assert.equal(api.questions(data).length, 1);
});
test('legacy absence is distinct from an assessed neutral result and does not fabricate aspects', () => {
    const api = renderer();
    const old = api.html({scores:{'CR-1':100}}, {locale:'en'});
    assert.match(old, /Not assessed/);
    assert.doesNotMatch(old, /data-evidence-status="SUPPORTED"/);
    const neutral = api.html({nodeAssessments:{'CR-1':[claim({evidenceStatus:'OUT_OF_SCOPE'})]}}, {locale:'en'});
    assert.match(neutral, /Outside the considered scope/);
    assert.equal(api.questions({}).length, 0);
});
test('multiple source passages retain their own statuses and optional node focus is exact', () => {
    const api = renderer();
    const data = {nodeAssessments:{'BP-1':[claim(),claim({evidenceStatus:'UNRESOLVED',question:'Which process?'})],
        'CR-2':[claim({evidenceStatus:'CONFLICT',rationale:'Contradictory source.'})]}};
    const html = api.html(data, {locale:'en',nodeCode:'BP-1'});
    assert.match(html,/data-evidence-status="SUPPORTED"/);
    assert.match(html,/data-evidence-status="UNRESOLVED"/);
    assert.doesNotMatch(html,/Contradictory source/);
    assert.equal(api.status(data.nodeAssessments['BP-1']), 'UNRESOLVED');
});

test('an assessment without a source passage does not invent a requirement aspect', () => {
    const api = renderer();
    const html = api.html({nodeAssessments:{BP:[claim({requirementQuote:'',evidenceStatus:'NOT_APPLICABLE',subjectKinds:['PROCESS']})]}}, {locale:'en'});
    assert.doesNotMatch(html, /<p class="small">Recorded aspects:/);
});

test('architecture questions remain visible with their recorded owner without enabling the author questionnaire', () => {
    const api = renderer();
    const data = {nodeAssessments:{CR:[claim({evidenceStatus:'UNRESOLVED',
        question:'Which <component> implements recovery?', questionOwner:'ARCHITECTURE'})]}};
    const html = api.html(data, {locale:'de'});
    assert.match(html, /Which &lt;component&gt; implements recovery\?/);
    assert.match(html, /Zuständig für die Klärung/);
    assert.match(html, />Architektur</);
    assert.equal(api.questions(data).length, 1);
    assert.equal(api.hasAuthorQuestions(data), false);
    data.nodeAssessments.CR[0].questionOwner = 'REQUIREMENT_AUTHOR';
    assert.equal(api.hasAuthorQuestions(data), true);
    delete data.nodeAssessments.CR[0].questionOwner;
    assert.equal(api.hasAuthorQuestions(data), true);
});

test('author eligibility follows typed root, source and relationship questions and preserves legacy unknowns', () => {
    const api = renderer();
    const root = {reason:'CLARIFICATION: Which boundary is binding?', questionOwner:'ARCHITECTURE'};
    const source = {question:'Which existing interface is mandatory?', questionOwner:'ARCHITECTURE'};
    const work = {reason:'UNRESOLVED', question:'Which role approves access?', questionOwner:'ARCHITECTURE'};
    const data = {analysisCoverage:{nodes:{CR:root}}, relationSearchReport:{sources:[source], result:{unfinished:[work]}}};
    assert.equal(api.hasAuthorQuestions(data), false);
    delete root.questionOwner;
    assert.equal(api.hasAuthorQuestions(data), true);
    root.questionOwner = 'ARCHITECTURE'; source.questionOwner = 'REQUIREMENT_AUTHOR';
    assert.equal(api.hasAuthorQuestions(data), true);
    source.questionOwner = 'ARCHITECTURE'; work.questionOwner = 'REQUIREMENT_AUTHOR';
    assert.equal(api.hasAuthorQuestions(data), true);
    work.reason = 'ENDPOINT_REFINEMENT';
    assert.equal(api.hasAuthorQuestions(data), false);
    assert.equal(api.hasAuthorQuestions({}), false);
});

test('live refresh shows the same bounded source issues as the portfolio view and opens full details on demand', () => {
    const listeners = {};
    const host = {querySelectorAll:() => [],querySelector:() => null};
    const document = {documentElement:{lang:'de'}, addEventListener:(name, fn) => {listeners[name] = fn;},
        getElementById:id => id === 'statusArea' ? {} : host};
    const witness = {location:{passage:0}, kind:'NODE_ASSESSMENT', nodeCode:'BP', state:'UNRESOLVED',
        question:'Wer prüft <das>?', questionOwner:'REQUIREMENT_AUTHOR', quote:'<Text>'};
    const register = {sourceSha256:'a'.repeat(64), passages:[{span:{start:0,end:6,exactText:'<Text>'}}],
        witnesses:[witness, {...witness, question:'Omitted issue'}], stopReason:'TIME_LIMIT',
        overview:{withEvidence:1,passages:1,unvisited:0,unattributable:0,modelVerifiedWitnesses:0,
            passagesByState:{UNRESOLVED:1},priorities:[0],omittedIssues:1}};
    const window = {TaxonomyState:{currentScores:{}, currentRequirementEvidence:register}};
    vm.runInNewContext(readFileSync(source, 'utf8'), {window,document,queueMicrotask:fn => fn()});
    const portfolio = window.TaxonomyRequirementEvidence.html({requirementEvidence:register},{locale:'de',surface:'portfolio'});
    for (const html of [host.innerHTML,portfolio]) {
        assert.match(html,/1 von 1 Passagen mit Belegen/);
        assert.match(html,/Wer prüft &lt;das&gt;\?/);
        assert.match(html,/Anforderungsautor/);
        assert.match(html,/Weitere offene Punkte: 1/);
        assert.match(html,/data-show-passage="0"/);
        assert.match(html,/TIME_LIMIT/);
        assert.doesNotMatch(html,/Omitted issue|<Text>/);
    }
    const list = {};
    listeners.toggle({target:{open:true,matches:() => true,dataset:{sourcePassages:'portfolio',sourceRevision:register.sourceSha256},querySelector:() => list}});
    assert.match(list.innerHTML,/Omitted issue/);
    assert.match(list.innerHTML,/&lt;Text&gt;/);
    assert.match(window.TaxonomyRequirementEvidence.html({requirementEvidence:register},{locale:'en'}),/1 of 1 passages with evidence in scope/);
});

test('source coverage ignores whitespace while preserving original indices in archived and current registers', () => {
    const api = renderer();
    const passages = ['Erste Passage.', '\t', 'Zweite Passage.', '\r\n'].map(exactText => ({span:{exactText}}));
    const witness = {location:{passage:2}, kind:'NODE_ASSESSMENT', nodeCode:'BP', state:'UNRESOLVED', question:'Wer prüft?'};
    const register = {sourceSha256:'a'.repeat(64), passages, witnesses:[witness, witness],
        overview:{withEvidence:1, passages:4, unvisited:3, unattributable:0, priorities:[0], omittedIssues:0}};
    for (const source of [register, {...register, textPassageCoverage:{passages:2, withEvidence:1}}]) {
        const html = api.html({requirementEvidence:source}, {locale:'de'});
        assert.match(html, /1 von 2 Passagen mit Belegen im betrachteten Umfang · 1 ohne zugeordneten Beleg/);
        assert.match(html, /data-show-passage="2"/);
    }
});

test('compact evidence keeps honest source coverage visible and preserves all details in both languages', () => {
    const api = renderer();
    const register = {sourceSha256:'revision', passages:[{span:{exactText:'A'}}, {span:{exactText:'\t'}}, {span:{exactText:'B'}}],
        witnesses:[{location:{passage:0}, kind:'NODE_ASSESSMENT', nodeCode:'BP', state:'UNRESOLVED', question:'Who reviews <A>?'}],
        overview:{withEvidence:1,passages:3,unvisited:2,unattributable:0,modelVerifiedWitnesses:0,priorities:[0],omittedIssues:0}};
    const data = {requirementEvidence:register, nodeAssessments:{BP:[claim({evidenceStatus:'UNRESOLVED'})]}};
    for (const locale of ['en', 'de']) {
        const compact = api.html(data, {locale,compact:true});
        assert.match(compact, /^<details data-evidence-overview/);
        assert.doesNotMatch(compact.split('<summary')[0], /\bopen\b/);
        const summary = compact.match(/<summary[^>]*>(.*?)<\/summary>/s)[1];
        assert.match(summary, locale === 'de' ? /1 von 2 Passagen mit Belegen/ : /1 of 2 passages with evidence in scope/);
        assert.match(compact, /Who reviews &lt;A&gt;\?/);
        assert.match(compact, /data-source-passages="live"/);
        assert.match(compact, /data-evidence-node="BP"/);
        assert.match(compact, locale === 'de' ? /fachliche Abnahme wurden hier nicht bewertet/ : /acceptance were not assessed here/);
        assert.match(api.html(data, {locale,surface:'portfolio'}), /^<section/,
            'The default saved/export view remains expanded');
    }
    assert.match(api.html({}, {locale:'en',compact:true}), /Passage overview was not recorded/);
    assert.doesNotMatch(api.html({}, {locale:'en',compact:true}), /0 of 0/);
});

test('live compact evidence preserves an explicit open choice through data and viewport changes', () => {
    let markup = '', overview, summary, viewportChange;
    const viewport = {matches:true,addEventListener:(event,listener) => {if (event === 'change') viewportChange = listener;}};
    const host = {querySelectorAll:() => [],querySelector:selector => selector === '[data-evidence-overview]' ? overview
            : selector === '[data-evidence-overview-summary]' ? summary : null,
        get innerHTML() {return markup;},
        set innerHTML(value) {
            markup = value; overview = value.includes('data-evidence-overview') ? {open:false} : null;
            summary = overview ? {matches:selector => selector === '[data-evidence-overview-summary]',
                focus(options) {document.activeElement = this; this.lastFocusOptions = options;}} : null;
        }};
    const document = {documentElement:{lang:'en'},addEventListener:() => {},getElementById:id => id === 'statusArea' ? {} : host};
    const register = {sourceSha256:'first',passages:[{span:{exactText:'A'}}],witnesses:[],
        overview:{withEvidence:0,passages:1,unvisited:1,unattributable:0,modelVerifiedWitnesses:0,priorities:[],omittedIssues:0}};
    const window = {matchMedia:() => viewport,TaxonomyState:{currentScores:{},currentRequirementEvidence:register}};
    vm.runInNewContext(readFileSync(source, 'utf8'), {window,document,queueMicrotask:fn => fn()});
    assert.equal(overview.open, false);
    overview.open = true;
    summary.focus();
    register.sourceSha256 = 'second';
    window.TaxonomyRequirementEvidence.refresh();
    assert.equal(overview.open, true);
    assert.equal(document.activeElement, summary, 'Updated evidence keeps focus on its native disclosure');
    assert.equal(summary.lastFocusOptions.preventScroll, true);
    assert.match(markup, /second/);
    viewport.matches = false; viewportChange();
    assert.match(markup, /^<section/);
    viewport.matches = true; viewportChange();
    assert.equal(overview.open, true, 'Returning to reflow retains the reader’s explicit choice');
});

test('an open evidence page refreshes its witnesses when counts and original stay the same', () => {
    const listeners = {}, list = {};
    const details = {open:true, matches:() => true, dataset:{sourcePassages:'live',sourceRevision:'revision',page:'0'},
        querySelector:() => list};
    const host = {querySelectorAll:s => s.includes('data-source-passages') ? [details] : [],
        querySelector:s => s.includes('data-source-passages') ? details : null};
    const document = {documentElement:{lang:'en'},addEventListener:(name, fn) => {listeners[name] = fn;},
        getElementById:id => id === 'statusArea' ? {} : host};
    const register = {sourceSha256:'revision',passages:[{span:{start:0,end:1,exactText:'A'}}],
        witnesses:[{location:{passage:0},kind:'VERIFIED_RELATION',counterparts:['first-target']}],
        overview:{withEvidence:1,passages:1,unvisited:0,unattributable:0,modelVerifiedWitnesses:1,priorities:[],omittedIssues:0}};
    const window = {TaxonomyState:{currentScores:{},currentRequirementEvidence:register}};
    vm.runInNewContext(readFileSync(source, 'utf8'), {window,document,queueMicrotask:fn => fn()});
    listeners.toggle({target:details});
    assert.match(list.innerHTML,/first-target/);
    window.TaxonomyState.currentRequirementEvidence = {...register,witnesses:[{...register.witnesses[0],counterparts:['updated-target'],
        catalogueConditions:[{hypothesisId:'origin',condition:'Catalogue <condition>',disposition:'SATISFIED',requirementQuote:'A',
            location:{start:0,end:1},rationale:'Separate condition check'}]}]};
    window.TaxonomyRequirementEvidence.refresh();
    assert.match(list.innerHTML,/updated-target/);
    assert.match(list.innerHTML,/Catalogue &lt;condition&gt;.*Satisfied.*Separate condition check/);
    assert.doesNotMatch(list.innerHTML,/first-target/);
});

function workflowResult() {
    const steps = [
        {sourceId:'QUEUE',targetId:'WORKER',inputState:'pending <job>',outputState:'running',position:'START',state:'CHECKED'},
        {sourceId:'WORKER',targetId:'RESULT',inputState:'running',outputState:'saved',position:'END',state:'CHECKED'}
    ];
    const flow = {goalQuote:'Store <result>',actorQuote:'<worker>',objectQuote:'job & result',steps,connectedPath:[0,1]};
    return {relationSearchReport:{originalSha256:'revision',functionalFlows:[flow],sources:[
        {node:{id:'QUEUE',root:'CR'}},{node:{id:'WORKER',root:'CR'}},{node:{id:'RESULT',root:'IP'}}]},
        requirementEvidence:{sourceSha256:'revision',passages:[{span:{exactText:'Store <result> now.'}}],
            overview:{passages:1,withEvidence:0,unvisited:1,unattributable:0,priorities:[],omittedIssues:0,modelVerifiedWitnesses:0}}};
}

test('workflow gaps have readable German and English labels on live and saved results', () => {
    const api = renderer();
    const labels = {
        MISSING_START:['No initial transfer has been proposed.', 'Der Anfang des Ablaufs ist noch nicht beschrieben.'],
        MISSING_END:['The final transfer is missing.', 'Der abschließende Übergabeschritt fehlt.'],
        UNCONFIRMED_STEPS:['Transfers still need independent confirmation.', 'Übergaben sind noch nicht unabhängig bestätigt.'],
        UNMAPPED_STEPS:['Concrete counterparts or allowed catalogue relationships are missing.', 'Konkrete Gegenstellen oder zulässige Katalogbeziehungen fehlen.'],
        DISCONNECTED_BOUNDARY:['Transfers do not join at the same element and object state.', 'Übergaben schließen bei Element oder Objektzustand nicht aneinander an.'],
        CONDITION_COMPATIBILITY_OPEN:['The conditions have not been shown to hold together.', 'Die gemeinsame Gültigkeit der Bedingungen ist noch nicht belegt.'],
        CONDITION_CONFLICT:['The path requires opposite outcomes of the same decision.', 'Der Pfad setzt gegensätzliche Ausgänge derselben Entscheidung voraus.'],
        NO_FUNCTIONAL_TRANSFER:['No functional transfer has been described.', 'Es ist keine funktionale Übergabe beschrieben.']
    };
    for (const [kind, translations] of Object.entries(labels)) {
        const data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
        flow.connectedPath = [];
        flow.steps[0].state = 'OPEN';
        flow.pathDiagnostics = [{kind,stepIndices:[0,1]}];
        for (const surface of ['live','portfolio']) for (const [i, locale] of ['en','de'].entries()) {
            const html = api.html(data,{surface,locale});
            assert.match(html,/data-workflow-diagnostics/);
            assert.ok(html.includes(translations[i]), kind + ' in ' + locale);
            assert.match(html,/#1, #2/);
            assert.doesNotMatch(html,/Connected, model-checked path|Zusammenhängender, modellgeprüfter Pfad/);
        }
    }
});

test('diagnostic data cannot inject text, reference nonexistent steps or override path validation', () => {
    const api = renderer();
    for (const indices of [[-1],[2],[0.5],['0'],[0,0],[0,,1],[],null,'0,1']) {
        const data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
        flow.connectedPath = [];
        flow.pathDiagnostics = [{kind:'MISSING_START',stepIndices:indices}];
        assert.doesNotMatch(api.html(data),/data-workflow-diagnostics/);
    }
    const data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
    flow.connectedPath = [];
    flow.pathDiagnostics = [{kind:'<ImG src=x onerror=alert(1)>',stepIndices:[0]},
        {kind:'__proto__',stepIndices:[0]}, {kind:'UNCONFIRMED_STEPS',stepIndices:[0],text:'<ScRiPt>unsafe</ScRiPt>'}];
    const html = api.html(data);
    assert.match(html,/Transfers still need independent confirmation/);
    assert.match(html,/Store &lt;result&gt;/);
    assert.doesNotMatch(html,/<(?:img|script)\b|__proto__|unsafe|Connected, model-checked path/i);
    flow.connectedPath = [0,1];
    assert.match(api.html(data),/Connected, model-checked path: 1 → 2/);
    assert.doesNotMatch(api.html(data),/data-workflow-diagnostics/);
});

test('saved workflow diagnostics obey source revocation and catalogue scope', () => {
    const api = renderer(), data = workflowResult(), report = data.relationSearchReport;
    const flow = report.functionalFlows[0];
    flow.connectedPath = [];
    flow.pathDiagnostics = [{kind:'DISCONNECTED_BOUNDARY',stepIndices:[0,1]}];
    const saved = {...data,architectureView:{relationSearchReport:report}};
    delete saved.relationSearchReport;
    assert.match(api.html(saved,{surface:'portfolio'}),/data-workflow-diagnostics/);
    for (const revoked of [{...saved,relationSearchReport:null}, {...saved,analysisScope:{taxonomyRoots:['CR']}},
        {...saved,analysisScope:{mode:'TAXONOMIES_ONLY'}},
        {...saved,requirementEvidence:{...data.requirementEvidence,sourceSha256:'another-source'}}])
        assert.doesNotMatch(api.html(revoked,{surface:'portfolio'}),/data-workflow-diagnostics|Store &lt;result&gt;/);
});

test('live and saved workflows show source anchors and model checks including open handoffs', () => {
    const data = workflowResult(), report = data.relationSearchReport;
    const flow = report.functionalFlows[0];
    flow.steps.push({sourceId:'WORKER',targetId:'',inputState:'failure',outputState:'retry',position:'INTERMEDIATE',state:'OPEN',
        condition:'only when <requested>'});
    const host = {querySelectorAll:() => [],querySelector:() => null};
    const window = {TaxonomyState:{currentScores:null,currentRelationSearchReport:report,currentRequirementEvidence:data.requirementEvidence}};
    const document = {documentElement:{lang:'de'},addEventListener:() => {},getElementById:id => id === 'statusArea' ? {} : host};
    vm.runInNewContext(readFileSync(source, 'utf8'), {window,document,queueMicrotask:fn => fn()});
    const saved = window.TaxonomyRequirementEvidence.html(data,{locale:'de',surface:'portfolio'});
    for (const rendered of [host.innerHTML,saved]) {
        assert.match(rendered,/Geforderte Abläufe/);
        assert.match(rendered,/Zusammenhängender, modellgeprüfter Pfad: 1 → 2/);
        assert.match(rendered,/Store &lt;result&gt; <button[^>]+data-show-passage="0"/);
        assert.match(rendered,/&lt;worker&gt;.*job &amp; result/);
        assert.match(rendered,/Offene Übergabe: failure → retry/);
        assert.match(rendered,/Endpunkt offen.*only when &lt;requested&gt;/);
        assert.doesNotMatch(rendered,/<worker>|<requested>|<result>/);
    }
    window.TaxonomyState.currentRelationSearchReport = null;
    window.TaxonomyRequirementEvidence.refresh();
    assert.doesNotMatch(host.innerHTML,/data-functional-flows/);
});

test('restricted scopes, node focus, superseded evidence and explicit revocation cannot reveal a workflow', () => {
    const api = renderer(), data = workflowResult(), report = data.relationSearchReport;
    for (const restricted of [
        {...data,analysisScope:{taxonomyRoots:['CR']}},
        {...data,analysisScope:{mode:'TAXONOMIES_ONLY'}},
        {...data,relationSearchReport:null,architectureView:{relationSearchReport:report}},
        {...data,requirementEvidence:{...data.requirementEvidence,sourceSha256:'other'}}
    ]) assert.doesNotMatch(api.html(restricted,{locale:'en'}),/data-functional-flows|Store &lt;result&gt;/);
    assert.doesNotMatch(api.html(data,{locale:'en',nodeCode:'QUEUE'}),/data-functional-flows/);
    assert.match(api.html({...data,analysisScope:{taxonomyRoots:['CR','IP']}},{locale:'en'}),/Connected, model-checked path: 1 → 2/);
    delete data.relationSearchReport;
    data.architectureView = {relationSearchReport:report};
    assert.match(api.html(data),/data-functional-flows/);
});

test('conditional steps, disconnected states and invalid path indices cannot be shown as a checked path', () => {
    const api = renderer();
    for (const change of [
        f => {f.steps[1].state = 'CONDITIONAL'; f.steps[1].condition = 'Only with a receipt';},
        f => {f.steps[1].inputState = 'unrelated';},
        f => {f.steps[1].sourceId = 'other';},
        f => {f.connectedPath = [0,17];},
        f => {f.connectedPath = [1,0];},
        f => {f.connectedPath = [0,0];}
    ]) {
        const data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
        change(flow);
        const html = api.html(data);
        assert.match(html,/No end-to-end path has been confirmed without conditions/);
        if (flow.steps[1].state === 'CONDITIONAL') assert.match(html,/Conditional.*Only with a receipt/);
    }
    const data = workflowResult();
    data.requirementEvidence.passages.push({span:{exactText:'Store <result>'}});
    assert.doesNotMatch(api.html(data),/data-show-passage=/);
});

test('a conditionally linked path retains the conditions and catalogue direction on the saved and live panels', () => {
    const api = renderer(), data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
    flow.connectedPath = [];
    flow.conditionalPath = [0,1];
    Object.assign(flow.steps[0], {catalogueSourceId:'WORKER',catalogueRelation:'CONSUMES',catalogueTargetId:'QUEUE'});
    Object.assign(flow.steps[1], {state:'CONDITIONAL',condition:'Only for <owner>'});
    for (const surface of ['live','portfolio']) {
        const english = api.html(data,{surface,locale:'en'});
        assert.match(english,/Handoffs linked under conditions · 1 → 2\. Whether all conditions can hold together remains open/);
        assert.match(english,/Catalogue relationship · WORKER CONSUMES → QUEUE/);
        assert.match(english,/Only for &lt;owner&gt;/);
        assert.doesNotMatch(english,/Connected, model-checked path|No end-to-end path/);
        const german = api.html(data,{surface,locale:'de'});
        assert.match(german,/Unter Bedingungen verknüpfte Übergaben · 1 → 2\. Die gemeinsame Erfüllung der Bedingungen ist offen/);
        assert.match(german,/Katalogbeziehung · WORKER CONSUMES → QUEUE/);
    }
    assert.doesNotMatch(api.html({...data,analysisScope:{taxonomyRoots:['CR']}}),/Handoffs linked|Store &lt;result&gt;/);
    flow.steps[0].catalogueTargetId = 'OUT-OF-SCOPE';
    assert.doesNotMatch(api.html(data),/Catalogue relationship|OUT-OF-SCOPE/);
});

test('guarded paths require a conditional step, exact connected endpoints and states, and valid distinct indices', () => {
    const api = renderer();
    for (const change of [
        f => {f.steps[0].state = 'OPEN';},
        f => {f.steps[1].state = 'CHECKED';},
        f => {f.steps[1].inputState = 'unrelated';},
        f => {f.steps[1].sourceId = 'other';},
        f => {f.steps[1].position = 'INTERMEDIATE';},
        f => {f.conditionalPath = [0,17];},
        f => {f.conditionalPath = [0,'1'];},
        f => {f.conditionalPath = [0,,1];},
        f => {f.conditionalPath = [0,0];},
        f => {f.conditionalPath = '0,1';}
    ]) {
        const data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
        flow.connectedPath = [];
        flow.conditionalPath = [0,1];
        flow.steps[1].state = 'CONDITIONAL';
        change(flow);
        const html = api.html(data);
        assert.doesNotMatch(html,/Handoffs linked under conditions|Connected, model-checked path/);
        assert.match(html,/No end-to-end path has been confirmed without conditions/);
    }
});

test('recorded offers without proposed handoffs are distinguished from legacy absence in both scopes', () => {
    const api=renderer(), data=workflowResult(), report=data.relationSearchReport;
    delete report.functionalFlows;
    assert.doesNotMatch(api.html(data),/data-functional-flows/);
    report.functionalFlowSourcesOffered=3;
    report.sources.forEach(s => {s.flowPeersOffered=true;});
    assert.match(api.html(data,{locale:'de',surface:'portfolio'}),/Katalogelemente mit angefragten Übergaben: 3.*Bisher ist kein Ablaufvorschlag gespeichert/);
    assert.match(api.html({...data,analysisScope:{taxonomyRoots:['IP']}}),/Catalogue elements queried for handoffs: 1/);
    assert.doesNotMatch(api.html({...data,analysisScope:{taxonomyRoots:['UA']}}),/data-functional-flows/);
    assert.doesNotMatch(api.html(data,{nodeCode:'QUEUE'}),/data-functional-flows/);
    report.functionalFlowSourcesOffered=0;
    assert.doesNotMatch(api.html(data),/data-functional-flows/);
});

test('a partial duty inventory shows the concrete next review and the source even when no node scored', () => {
    const api = renderer();
    const duty = {span:{start:0, end:22, exactText:'Do not double <stock>.'}, origin:'MODEL',
        kind:'PROHIBITION', state:'OPEN', requiredEvidence:'Inspect balance after retry.', witnessIndices:[]};
    const register = {version:2, extractionStatus:'PARTIAL', duties:[duty], sourceSha256:'a'.repeat(64),
        overview:{passages:1,withEvidence:0,unvisited:1,unattributable:0,priorities:[],omittedIssues:0}};
    for (const surface of ['live','portfolio']) {
        const html = api.html({requirementEvidence:register}, {surface, locale:'de'});
        assert.ok(html.includes('Als Nächstes prüfen'));
        assert.ok(html.includes('Do not double &lt;stock&gt;.'));
        assert.ok(html.includes('Inspect balance after retry.'));
        assert.ok(html.includes('Die Liste kann unvollständig sein.'));
        assert.ok(!html.includes('<stock>'));
        assert.ok(!html.includes('Im Entwurf belegt 1'));
    }
    const candidate = {...duty, origin:'SOURCE_CANDIDATE', requiredEvidence:''};
    for (const surface of ['live','portfolio']) {
        for (const [locale, candidateLabel, nextLabel] of [
            ['de', 'Zur Pflichtenerfassung vorgemerkte Textstellen: 1', 'Als Nächstes prüfen'],
            ['en', 'Passages flagged for duty identification: 1', 'Next duty to review']
        ]) {
            const evaluate = duties => api.html({requirementEvidence:{...register, duties}}, {surface, locale});
            const onlyCandidate = evaluate([candidate]);
            assert.ok(onlyCandidate.includes(candidateLabel));
            assert.ok(!onlyCandidate.includes(nextLabel));
            const mixed = evaluate([candidate, duty]);
            assert.ok(mixed.includes(candidateLabel) && mixed.includes(nextLabel));
            assert.ok(mixed.includes(duty.requiredEvidence));
        }
    }
    const stopReason = 'RELATION_SEARCH_PARTIAL: 16/16 evaluation attempts; 140 unfinished search batches. 20 unassessed sources; 22 pending and 2 unresolved source/target searches.';
    const stopped = {requirementEvidence:{...register, stopReason}};
    assert.match(api.html(stopped, {locale:'de'}), /Bewertungsversuche: 16 von 16/);
    assert.doesNotMatch(api.html(stopped, {locale:'de'}), /evaluation attempts/);
    assert.ok(api.html(stopped, {locale:'en'}).includes(stopReason));
    const variants = {...register, duties:[duty, {...duty, object:'stock'}]};
    const alternatives = api.html({requirementEvidence:variants}, {surface:'portfolio',locale:'de'});
    assert.match(alternatives,/Verschiedene Originalstellen 1 · Einträge zu diesen Stellen 2/);
    assert.match(alternatives,/Vorgeschlagener Nachweis · Inspect balance after retry/);
    assert.ok(!api.html({requirementEvidence:{...register,version:1,extractionStatus:'NOT_ASSESSED',duties:[]}}, {})
        .includes('data-duty-review'));
});

test('guard compatibility is scoped to the candidate route and keeps opposed choices visible', () => {
    const api = renderer(), data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
    flow.connectedPath = [];
    flow.conditionalPath = [0,1];
    Object.assign(flow.steps[0], {state:'CONDITIONAL', condition:'Check complete'});
    flow.conditionReview = {state:'BRANCH_CONSISTENT',path:[0,1],
        guards:[{propositionQuote:'Inspection <passed>',holds:true,conditionQuote:'Check complete'}]};
    const sameBranch = api.html(data,{locale:'de'});
    assert.match(sameBranch, /Entscheidungen sind auf diesem Zweig miteinander vereinbar/);
    assert.match(sameBranch, /Trifft zu · Inspection &lt;passed&gt;/);
    flow.conditionalPath = [];
    flow.conditionReview = {...flow.conditionReview, state:'CONFLICT', guards:[...flow.conditionReview.guards,
        {propositionQuote:'Inspection <passed>',holds:false,conditionQuote:'Check failed'}]};
    const opposite = api.html(data,{locale:'de'});
    assert.match(opposite,/entgegengesetzte Ausgänge derselben Entscheidung/);
    assert.match(opposite,/Trifft nicht zu · Inspection &lt;passed&gt;/);
    assert.doesNotMatch(opposite,/Unter Bedingungen verknüpfte Übergaben ·/);
});

test('incomplete branches show their checked steps and exact neighbouring states without claiming a workflow', () => {
    const api = renderer(), data = workflowResult(), flow = data.relationSearchReport.functionalFlows[0];
    flow.connectedPath = [];
    Object.assign(flow.steps[0], {catalogueRelation:'PRODUCES'});
    Object.assign(flow.steps[1], {position:'INTERMEDIATE',state:'CONDITIONAL',condition:'on <failure>',catalogueRelation:'CONSUMES'});
    const guard = {propositionQuote:'check <passed>',holds:false,conditionQuote:'on <failure>'};
    flow.branchEvidence = [{guard,stepIndices:[1],joins:[{before:0,after:1},{before:1,after:0}]}];
    const english = api.html(data,{locale:'en'});
    assert.match(english,/data-branch-evidence/);
    assert.match(english,/Does not apply · check &lt;passed&gt;/);
    assert.match(english,/Verified handoffs for this decision outcome: 2/);
    assert.match(english,/Examples with matching endpoint and state: 1 → 2/);
    assert.doesNotMatch(english,/2 → 1|Handoffs linked under conditions|Connected, model-checked path/);
    assert.match(api.html(data,{locale:'de'}),/Geprüfte Übergaben für diesen Entscheidungsausgang/);
    flow.steps[1].inputState = 'a different record';
    assert.doesNotMatch(api.html(data),/Examples with matching endpoint/);
    flow.branchEvidence[0].stepIndices.push(7);
    assert.doesNotMatch(api.html(data),/data-branch-evidence/);
});

test('German snapshot warnings keep the exact original diagnostic and leave quoted or unknown wording intact', () => {
    const window = {};
    const source = require('node:fs').readFileSync(require('node:path').join(__dirname,
        '../../main/resources/static/js/portfolio/candidate-review-evidence.js'), 'utf8');
    require('node:vm').runInNewContext(source, {window});
    const render = (value, locale = 'de') => window.TaxonomyCandidateEvidence.warningHtml(value, locale,
        text => text.replace(/</g, '&lt;'));
    const partial = 'RELATION_SEARCH_PARTIAL: 6/12 evaluation attempts; 0 unfinished search batches. 36 unassessed sources; 72 pending and 2 unresolved source/target searches.';
    const output = render(partial);
    assert.match(output, /Unbewertete Quellen: 36.*Quell-\/Zielpaaren: 72.*Ungeklärte Suchen: 2/);
    assert.ok(output.includes('<summary>Technische Originalmeldung</summary>' + partial));
    assert.match(render('SOURCE_LIMIT: 36 sources remain unassessed.'), /Noch unbewertete Quellen: 36/);
    assert.match(render('Candidate review produces provisional source and relationship evidence without numeric scores. Score-dependent Copilot reports were skipped.'), /vorläufige Belege/);
    assert.equal(render(partial,'en'),partial);
    assert.equal(render('Quelltext: ' + partial),'Quelltext: ' + partial);
    assert.equal(render('SOURCE_UNRESOLVED UA-1102: <Welche Stelle?>'),'SOURCE_UNRESOLVED UA-1102: &lt;Welche Stelle?>');
});

test('external delivery evidence is escaped, localized, revision-bound and scoped to the predecessor', () => {
    const api = renderer();
    const entry = {state:'VERIFIED_DESIGN', sourceId:'UA', predecessorSourceId:'UA', predecessorTargetId:'IP',
        goalQuote:'Offer to <first>', recipientQuote:'<first>', condition:'after cancellation', inputState:'ready',
        outputState:'offered', rationale:'A delivery design.'};
    const data = {requirementEvidence:{sourceSha256:'rev', externalHandoffs:[entry]},
        architectureView:{relationSearchReport:{originalSha256:'rev',
            sources:[{node:{id:'UA',root:'UA'}}, {node:{id:'IP',root:'IP'}}]}},
        analysisScope:{mode:'FULL',taxonomyRoots:['IP','UA']}};
    const html = locale => api.html(data, {locale});
    assert.match(html('de'), /Übergaben an externe Empfänger/);
    assert.match(html('de'), /Im Entwurf bestätigt/);
    assert.match(html('en'), /Verified in the design/);
    assert.match(html('en'), /Recipient in the requirement · &lt;first&gt;/);
    assert.doesNotMatch(html('en'), /<first>/);
    data.analysisScope.taxonomyRoots = ['UA'];
    assert.doesNotMatch(html('en'), /data-external-handoffs|A delivery design/);
    data.analysisScope.taxonomyRoots = [];
    data.architectureView.relationSearchReport.originalSha256 = 'other';
    assert.doesNotMatch(html('en'), /data-external-handoffs/);
});

test('frozen outcomes separate the chosen sequence, protect source anchors and exclude invisible or tampered transfers', () => {
    const api=renderer(), source='Issue the record. The delivery channel remains open.', goal='Issue the record.';
    const guard={propositionQuote:'approval',conditionQuote:'without approval',holds:false};
    const witnesses=[], steps=[];
    function step(node,peer,input,output,position,reverse) {
        const direction='OUTGOING', transfer=reverse?'INCOMING':'OUTGOING', type=reverse?'CONSUMES':'PRODUCES';
        const h={goalQuote:goal,actorQuote:'office',objectQuote:'record',inputState:input,outputState:output,peerId:peer,type,direction,transfer,position,branch:guard};
        witnesses.push({kind:'VERIFIED_RELATION',nodeCode:node,counterparts:[peer],relationType:type,direction,state:'CONDITIONAL',condition:guard.conditionQuote,confirmedHandoff:h,location:{passage:0}});
        steps.push({id:'step'+steps.length,witnessIndex:steps.length,passageIndex:0,guard,transfer:{
            sourceId:reverse?peer:node,targetId:reverse?node:peer,inputState:input,outputState:output,position,state:'CONDITIONAL',
            condition:guard.conditionQuote,catalogueSourceId:node,catalogueTargetId:peer,catalogueRelation:type}});
    }
    step('A','B','request','ready','START',false);step('C','B','other input','archived','END',true);step('D','B','ready','delivered','END',true);
    const outcome={id:'verified-outcome',goal,actor:'office',object:'record',state:'BRANCH_CONSISTENT',selectedPath:[steps[0],steps[2]],additionalSteps:[steps[1]]};
    const trace={version:1,sourceSha256:'revision',outcomes:[outcome],sourceDecisions:[{quote:source.slice(18),start:18,end:source.length}]};
    const data={requirementEvidence:{sourceSha256:'revision',witnesses,passages:[{span:{exactText:source}}],outcomeTrace:trace}};
    const html=api.html(data,{locale:'en'});
    assert.match(html,/data-selected-handoffs>[\s\S]*?ready → delivered[\s\S]*?<\/ol>/);
    assert.match(html,/data-additional-handoffs>[\s\S]*?other input → archived/);
    assert.match(html,/Catalogue relationship · D CONSUMES → B/);
    assert.match(html,/Does not apply · approval/);
    assert.match(html,/The delivery channel remains open/);
    assert.doesNotMatch(api.html({...data,analysisScope:{taxonomyRoots:['OTHER']}}),/data-outcome-id/);
    steps[2].transfer.catalogueTargetId='<forged>';
    assert.doesNotMatch(api.html(data),/data-outcome-id|forged/);
    trace.sourceDecisions[0].quote='<modified>';
    assert.doesNotMatch(api.html(data),/modified|data-outcome-id/);
});

test('a source-only process keeps its revision and renders typed endpoints without an architecture witness', () => {
    const text = 'The clerk sends the notice to the tenant.';
    const range = term => ({start:text.indexOf(term), end:text.indexOf(term) + term.length});
    const row = {kind:'TRANSFER', span:range(text), action:range(text), transfer:{
        sender:range('The clerk'), recipient:range('the tenant'), object:range('the notice'), verb:range('sends')}};
    const register = {sourceSha256:'revision', passages:[{span:{exactText:text}}], sourceProcessReview:{
        sourceSha256:'revision', clauses:[row], unexaminedSentences:2}};
    const api = renderer();
    const html = api.html({requirementEvidence:register}, {locale:'de'});
    assert.match(html, /Fachablauf aus dem Originaltext/);
    assert.match(html, /Von · The clerk \| An · the tenant \| Gegenstand · the notice/);
    assert.match(html, /Weitere Sätze im Original zu prüfen · 2/);
    assert.doesNotMatch(html, /data-outcome-id=/);
    register.sourceProcessReview.sourceSha256 = 'stale';
    assert.doesNotMatch(api.html({requirementEvidence:register}, {locale:'de'}), /data-source-process/);
});

test('the portfolio identifies an operational design separately from its prerequisite report delivery', () => {
    const quote = 'Erst die dokumentierte Entscheidung der Leitung erteilt den Zuschlag.';
    const clause = {start:0, end:quote.length, exactText:quote};
    const register = {sourceSha256:'revision', passages:[{span:clause}], witnesses:[
        {kind:'VERIFIED_RELATION', nodeCode:'P', counterparts:['R'], relationType:'PRODUCES', interpretation:'Bericht erstellt'},
        {kind:'VERIFIED_RELATION', nodeCode:'A', counterparts:['R'], relationType:'CONSUMES', interpretation:'Bericht empfangen'}],
    workflowSteps:[{fragment:'PROCUREMENT_AWARD',role:'documentedAward',source:clause,modelState:'DESIGN_SUPPORTED',
        operationalReviewId:'review',witnesses:[],prerequisiteWitnesses:[0,1]}],
    operationalDesign:{context:{sourceSha256:'revision',authority:'A',panel:'P',report:'R',decision:clause},
        participants:[{id:'A',root:'BP'},{id:'P',root:'BP'},{id:'R',root:'IP'}],
        proposal:{decision:{conditionQuote:'Lehnt die Leitung die Empfehlung ab',conditionHolds:false,steps:[{fromCode:'A',toCode:'A',input:'SUBMITTED_REPORT_AT_AUTHORITY',output:'DECISION_TO_AWARD_RECORDED'},
            {fromCode:'A',toCode:'A',input:'DECISION_TO_AWARD_RECORDED',output:'AWARD_GRANTED'}]}},
        review:{proposalId:'review',decision:{rationale:'Prüfung von <Autor> und Wirkung'}}}};
    const api = renderer();
    const data = {requirementEvidence:register};
    const html = api.html(data, {locale:'de',surface:'portfolio'});
    assert.match(html,/Fachlicher Ablaufentwurf zur Vergabe/);
    assert.match(html,/Zuschlagsentscheidung · Im Entwurf belegt/);
    assert.match(html,/Positive Zuschlagsentscheidung dokumentiert → Zuschlag erteilt/);
    assert.match(html,/Lehnt die Leitung die Empfehlung ab · Trifft nicht zu/);
    assert.match(html,/Geprüfte Berichtsvorlage[\s\S]*Bericht empfangen/);
    assert.match(html,/Prüfung von &lt;Autor&gt; und Wirkung/);
    assert.doesNotMatch(api.html({...data,analysisScope:{taxonomyRoots:['BP']}}),/data-operational-design/);
    assert.doesNotMatch(api.html({...data,relationSearchReport:{originalSha256:'foreign'}}),/data-operational-design/);
    register.workflowSteps[0].operationalReviewId = 'another-proposal';
    assert.doesNotMatch(api.html(data),/data-operational-design/);
});
