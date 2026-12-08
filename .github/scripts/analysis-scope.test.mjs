import canonicalFixture from './canonical-api-fixture.cjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import {existsSync, readFileSync} from 'node:fs';
import vm from 'node:vm';

const path = new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-analysis-scope.js', import.meta.url);
function harness() {
    const nodes = new Map(), listeners = new Map();
    function node(tag = 'div') {
        return {tagName: tag, children: [], checked: false, value: '', dataset: {},
            append(...children) {this.children.push(...children);},
            replaceChildren(...children) {this.children = children;},
            querySelectorAll() {return this.children.flatMap(child => child.tagName === 'input' ? [child] : child.querySelectorAll());},
            setAttribute() {}, addEventListener() {}, classList: {toggle() {}}};
    }
    nodes.set('analysisTaxonomyRoots', node());
    nodes.set('analysisMode', Object.assign(node('select'), {value: 'FULL'}));
    nodes.set('includeArchitectureView', Object.assign(node('input'), {checked: true}));
    nodes.set('analysisScopeEvidence', node());
    const document = {getElementById: id => nodes.get(id), createElement: node,
        documentElement: {lang: 'en'}, addEventListener: (name, fn) => listeners.set(name, fn)};
    const S = {taxonomyData: [{code: 'BP', nameEn: 'Processes'}, {code: 'CP', nameEn: 'Capabilities'}]};
    const lifecycle = new EventTarget();
    const window = {TaxonomyState: S, addEventListener: lifecycle.addEventListener.bind(lifecycle)};
    if (existsSync(path)) vm.runInNewContext(readFileSync(path, 'utf8'), {window, document, TaxonomyI18n: {t: key => key}});
    const scope = window.TaxonomyAnalysisScope;
    assert.ok(scope, 'scope control module must be available');
    scope.render(S.taxonomyData);
    return {scope, S, nodes, window, document, dispatch(name) {listeners.get(name)?.();}, change(target) {listeners.get('change')?.({target});},
        inputs: () => nodes.get('analysisTaxonomyRoots').querySelectorAll()};
}
const copy = value => JSON.parse(JSON.stringify(value));

for(const selection of [null,[]])test(`review loading catalogue preserves ${selection===null?'all':'explicit none'} while hint reads scope`,()=>{
 const h=harness(),tree=h.S.taxonomyData;h.S.taxonomyData=[];
 h.nodes.set('analysisScopeActionHint',{textContent:''});
 h.window.TaxonomyAnalysisRecovery={startPlan(){try{h.scope.read();return {message:'Ready'};}catch(error){return {message:error.message};}}};
 h.scope.restoreOptions({taxonomySelection:selection,analysisMode:'FULL'});h.scope.renderStartHint();
 assert.deepEqual(copy(h.scope.options().taxonomySelection),selection);
 h.S.taxonomyData=tree;h.scope.render(tree);
 assert.deepEqual(h.inputs().map(input=>input.checked),selection===null?[true,true]:[false,false]);
 if(selection===null)assert.deepEqual(copy(h.scope.read()),{taxonomyRoots:[],mode:'FULL'});
 else assert.throws(()=>h.scope.read(),/analysis.scope.select.one/);
});

test('all roots default to legacy full analysis and selection produces a canonical scope', () => {
    const h = harness();
    assert.deepEqual(copy(h.scope.read()), {taxonomyRoots: [], mode: 'FULL'});
    h.inputs()[1].checked = false;
    h.change(h.inputs()[1]);
    h.nodes.get('analysisMode').value = 'TAXONOMIES_ONLY';
    h.change(h.nodes.get('analysisMode'));
    assert.deepEqual(copy(h.scope.read()), {taxonomyRoots: ['BP'], mode: 'TAXONOMIES_ONLY'});
    assert.equal(h.nodes.get('includeArchitectureView').disabled, true);
});

test('empty selection survives draft option restore without becoming all roots', () => {
    const h = harness();
    h.inputs().forEach(input => {input.checked = false; h.change(input);});
    const saved = copy(h.scope.options());
    const restored = harness();
    restored.scope.restoreOptions(saved);
    assert.throws(() => restored.scope.read(), /analysis.scope.select.one/);
});

test('restored selection survives catalogue rendering and stays separate from evidence scope', () => {
    const h = harness();
    h.scope.restoreOptions({taxonomySelection: ['CP'], analysisMode: 'TAXONOMIES_ONLY'});
    h.scope.render(h.S.taxonomyData);
    h.scope.acceptResult({taxonomyRoots: ['BP'], mode: 'FULL'});
    assert.deepEqual(copy(h.scope.read()), {taxonomyRoots: ['CP'], mode: 'TAXONOMIES_ONLY'});
    assert.deepEqual(copy(h.S.lastAnalysisScope), {taxonomyRoots: ['BP'], mode: 'FULL'});
    assert.equal(h.scope.restrictsGlobalAnalysis(h.S.lastAnalysisScope), true);
    assert.equal(h.scope.restrictsGlobalAnalysis({taxonomyRoots: ['CP', 'BP'], mode: 'FULL'}), false);
});

test('a missing previously selected root is not silently replaced with all taxonomies', () => {
    const h = harness();
    h.scope.restoreOptions({taxonomySelection: ['REMOVED'], analysisMode: 'FULL'});
    assert.throws(() => h.scope.read(), /analysis.scope.unavailable/);
});

test('a mixed valid and missing selection never silently becomes all taxonomies', () => {
    const h=harness();
    h.scope.restoreOptions({taxonomySelection:['BP','REMOVED'],analysisMode:'FULL'});
    assert.throws(()=>h.scope.read(),/analysis.scope.unavailable/);
    assert.deepEqual(copy(h.scope.options().taxonomySelection),['BP','REMOVED']);
    h.change(h.inputs()[0]);
    assert.deepEqual(copy(h.scope.read()),{taxonomyRoots:['BP'],mode:'FULL'});
});

test('scope comparisons expand all against the catalogue and leave frozen result scope unchanged', () => {
    const h=harness();h.scope.acceptResult({taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'});
    assert.deepEqual(copy(h.scope.roots({taxonomyRoots:[]})),['BP','CP']);
    assert.deepEqual(copy(h.scope.roots({taxonomyRoots:['CP','BP','BP']})),['BP','CP']);
    assert.deepEqual(copy(h.S.lastAnalysisScope),{taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'});
});

for (const action of ['enterManualScoringMode', 'applyManualScores']) {
    test(`${action} replaces frozen scope while retaining next-run selection`, () => {
        const h = harness();
        h.scope.restoreOptions({taxonomySelection: ['CP'], analysisMode: 'TAXONOMIES_ONLY'});
        h.scope.acceptResult({taxonomyRoots: ['BP'], mode: 'TAXONOMIES_ONLY'});
        const nextOptions = copy(h.scope.options());
        h.S.taxonomyData = [];
        h.nodes.set('businessText', {value: 'New manual requirement'});
        h.nodes.set('statusArea', {dataset: {}, parentNode: {insertBefore() {}}});
        h.document.querySelectorAll = selector => selector === '.manual-score-input'
            ? [{value:'0.5', dataset:{code:'CP'}, remove() {}}, {value:'0', dataset:{code:'BP'}, remove() {}},
                {value:'', dataset:{code:'IP'}, remove() {}}] : [];
        h.window.TaxonomyScoring = {applyLocalRawScores: scores => {h.S.currentScores = scores;}};
        const browse = readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-browse.js', import.meta.url), 'utf8');
        // Expose the existing event handlers inside this VM; production code receives no test hooks.
        vm.runInNewContext(browse.replace('renderView: renderView,',
            'renderView: renderView, enterManualScoringMode, applyManualScores,'),
        canonicalFixture.install({window: h.window, document: h.document, TaxonomyI18n: {t: key => key},
            TaxonomyUtils: {escapeHtml: value => String(value)}}, ['api/reference-api.js', 'api/analysis-api.js', 'api/export-api.js', 'api/proposals-api.js', 'api/search-api.js', 'api/relations-api.js']));
        h.window.TaxonomyBrowse[action]();
        if (action === 'applyManualScores') assert.deepEqual(copy(h.S.currentScores), {CP:0.5, BP:0});
        assert.equal(h.S.lastAnalysisScope, null);
        assert.equal(h.nodes.get('analysisScopeEvidence').hidden, true);
        assert.deepEqual(copy(h.scope.options()), nextOptions);
        assert.equal(h.scope.restrictsGlobalAnalysis(h.S.lastAnalysisScope), false);
    });
}

test('decision tree validity follows text editing, restoration and view changes', () => {
    const h = harness();
    const input = {value:'Original'};
    const warning = {}, tree = {};
    h.nodes.set('businessText',input);
    h.nodes.set('decisionTreeStale',warning);
    h.nodes.set('taxonomyTree',tree);
    let closeCount = 0;
    h.nodes.set('decisionReasonDialog',{close() { closeCount++; }});
    h.S.currentView = 'decision';
    h.window.__TaxonomyAnalysisSessionContext = {isStale:() => input.value !== 'Original'};
    const source = readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-browse.js', import.meta.url),'utf8');
    vm.runInNewContext(source,canonicalFixture.install({window:h.window,document:h.document,TaxonomyI18n:{t:key=>key},
        TaxonomyUtils:{escapeHtml:String}},['api/reference-api.js','api/analysis-api.js','api/export-api.js',
        'api/proposals-api.js','api/search-api.js','api/relations-api.js']));
    const refresh = h.window.TaxonomyBrowse.refreshDecisionValidity;
    refresh();
    assert.equal(tree.inert,false);
    input.value = 'Changed';
    refresh();
    assert.equal(warning.hidden,false);
    assert.equal(tree.inert,true);
    assert.equal(closeCount,1);
    input.value = 'Original';
    refresh();
    assert.equal(warning.hidden,true);
    assert.equal(tree.inert,false);
    input.value = 'Changed';
    h.S.currentView = 'list';
    refresh();
    assert.equal(tree.inert,false);
});

test('decision review is not actionable for another version with identical wording', () => {
    const h = harness();
    const warning = {}, tree = {};
    h.nodes.set('decisionTreeStale',warning);
    h.nodes.set('taxonomyTree',tree);
    let version = 11, closeCount = 0;
    h.nodes.set('decisionReasonDialog',{close() { closeCount++; }});
    h.S.currentView = 'decision';
    const report = {sources:[]};
    h.S.currentRelationSearchReport = report;
    h.window.TaxonomyAppChrome = {getContext:() => ({requirement:{id:5,versionId:version}})};
    h.window.__TaxonomyAnalysisSessionContext = {isStale:() => false};
    const source = readFileSync(new URL('../../taxonomy-app/src/main/resources/static/js/core/taxonomy-browse.js', import.meta.url),'utf8');
    vm.runInNewContext(source,canonicalFixture.install({window:h.window,document:h.document,TaxonomyI18n:{t:key=>key},
        TaxonomyUtils:{escapeHtml:String}},['api/reference-api.js','api/analysis-api.js','api/export-api.js',
        'api/proposals-api.js','api/search-api.js','api/relations-api.js']));
    const refresh = h.window.TaxonomyBrowse.refreshDecisionValidity;
    refresh();
    assert.equal(tree.inert,false);
    version = 12;
    h.dispatch('taxonomy:entity-context-changed');
    assert.equal(tree.inert,true);
    assert.equal(warning.hidden,false);
    assert.equal(warning.textContent,'views.review.context.stale');
    assert.equal(closeCount,1);
    assert.equal(h.S.currentRelationSearchReport,report,'Do not discard the recorded evidence');
    refresh();
    assert.equal(tree.inert,true);
    h.S.currentRelationSearchReport = {sources:[]};
    refresh();
    assert.equal(tree.inert,false);
    assert.equal(warning.hidden,true);
});
