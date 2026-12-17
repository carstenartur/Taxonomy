const canonicalFixture = require('../../../../.github/scripts/canonical-api-fixture.cjs');
const {scoringScripts} = require('../../../../.github/scripts/architecture-view-fixture.mjs');
const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync, existsSync} = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/shared/taxonomy-export.js'), 'utf8');
function fixture(view = {viewTitle: 'Existing result', includedElements: [{nodeCode: 'A'}], includedRelationships: []}) {
    const elements = new Map();
    function element(tag) {
        const e = {tagName: tag, children: [], attributes: {}, disabled: false, listeners: {}, style: {},
            addEventListener(name, handler) {this.listeners[name] = handler;},
            classList: {add() {}, remove() {}}, textContent: '',
            appendChild(child) { this.children.push(child); if (child.id) elements.set(child.id, child); return child; },
            setAttribute(k,v) { this.attributes[k]=String(v); }, removeAttribute(k) { delete this.attributes[k]; },
            getAttribute(k) { return this.attributes[k] || null; },
            remove() {}, click() {}, querySelector() {return null;}, querySelectorAll() {return [];} };
        return e;
    }
    for (const id of ['exportGroup','exportSvg','exportPng','exportVisio','exportArchiMate','exportMermaid','exportStructurizr','exportJson']) {
        const el=element('button');el.id=id;elements.set(id,el);
    }
    const businessText=element('textarea');businessText.id='businessText';businessText.value='original';elements.set('businessText',businessText);
    const requests=[]; const alerts=[]; const downloads=[]; let resolve; let reject;
    const pending=new Promise((yes,no)=>{resolve=yes;reject=no;});
    const documentListeners=new Map(),windowListeners=new Map(),events=[];
    function listen(listeners,type,handler) {
        if(!listeners.has(type))listeners.set(type,[]);
        listeners.get(type).push(handler);
    }
    const document={documentElement:{lang:'en'},body:element('body'),
        getElementById:id=>elements.get(id)||null,createElement:element,
        querySelector:()=>null,
        addEventListener(type,handler){listen(documentListeners,type,handler);},
        dispatchEvent(event){events.push(event);for(const handler of documentListeners.get(event.type)||[])handler(event);}};
    const state={currentArchView:view,lastAnalyzedText:'original',currentScores:{A:90}};
    const window={TaxonomyState:state,setTimeout() {},confirm:()=>true,
        addEventListener(type,handler){listen(windowListeners,type,handler);}};
    const context={window,document,MutationObserver:class {observe(){} disconnect(){}},TaxonomyI18n:{t:key=>key},Blob,URL:{createObjectURL:blob=> {downloads.push(blob);return 'blob:test';},revokeObjectURL(){}},
        fetch:(url,options)=>{requests.push({url,options});return pending;},alert(message){alerts.push(message);},Element:class {}};
    canonicalFixture.install(context, ['api/export-api.js','api/plugin-capabilities-api.js','shared/plugin-capabilities.js']);
    vm.runInNewContext(source,context);
    return {elements,requests,alerts,state,resolve,reject,downloads,window,document,element,events,context,
        emitWindow(type){for(const handler of windowListeners.get(type)||[])handler({type});},
        api:window.TaxonomyExport,run:()=>window.TaxonomyExport.exportVisio('original')};
}

test('portable JSON exports source-bound unresolved evidence without inventing a numeric score', async () => {
    const f = fixture(null);
    f.state.currentScores = {};
    f.state.currentNodeAssessments = {BP: [{requirementQuote: 'original', subjectKinds: ['PRODUCT'],
        requirementKinds: ['FUNCTIONAL'], contributionType: 'SUPPORTS', evidenceStatus: 'UNRESOLVED',
        evidenceBasis: 'INFERRED', necessity: 'UNDETERMINED', scope: 'UNSPECIFIED', condition: '',
        rationale: 'The process owner is not named.', question: 'Which process owns recovery?'}]};
    f.api.exportJson({}, {}, 'Edited input', 'LOCAL');
    assert.equal(f.requests.length, 1, 'recorded assessments qualify for portable exchange independently of scores');
    const body = JSON.parse(f.requests[0].options.body);
    assert.deepEqual(body.scores, {});
    assert.equal(body.requirement, 'original');
    assert.deepEqual(body.nodeAssessments, f.state.currentNodeAssessments);
    f.resolve({ok: true, json: async () => body});
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(f.downloads.length, 1);
    assert.deepEqual(JSON.parse(await f.downloads[0].text()).nodeAssessments, f.state.currentNodeAssessments);
});

test('portable JSON submits the recorded sibling review alongside its original evaluations', async () => {
    const f = fixture(null);
    const group = {parentCode: 'IP', nodeCodes: ['IP-1', 'IP-2']};
    const scores = {'IP-1': 25, 'IP-2': 25};
    const claim = {requirementQuote: 'original', evidenceStatus: 'SUPPORTED'};
    f.state.currentNodeAssessments = {'IP-1': [claim], 'IP-2': [claim]};
    f.state.currentSiblingAssessmentReviews = [group];
    f.api.exportJson(scores, {'IP-1': 'same reason', 'IP-2': 'same reason'}, 'original', 'LOCAL');
    const body = JSON.parse(f.requests[0].options.body);
    assert.deepEqual(body.nodeAssessments, f.state.currentNodeAssessments);
    assert.deepEqual(body.siblingAssessmentReviews, [group]);
    f.resolve({ok: true, json: async () => body});
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(JSON.parse(await f.downloads[0].text()).siblingAssessmentReviews, [group]);
});

for (const empty of [{}, {BP: []}]) test('portable JSON still rejects empty score and assessment evidence ' + JSON.stringify(empty), () => {
    const f = fixture(null);
    f.state.currentScores = {};
    f.state.currentNodeAssessments = empty;
    f.api.exportJson({}, {}, 'original', 'LOCAL');
    assert.equal(f.requests.length, 0);
    assert.equal(f.downloads.length, 0);
    assert.equal(f.alerts.length, 1);
});

test('evidence-only export visibility keeps CSV and legacy Markdown score-dependent and clears when evidence is removed', () => {
    const f = fixture(null);
    const csv = f.element('button'); f.elements.set('exportCsv', csv);
    const markdown = f.element('button'); f.elements.set('exportReportMd', markdown);
    f.state.currentScores = {};
    f.state.currentNodeAssessments = {BP: [{requirementQuote: 'original', evidenceStatus: 'UNRESOLVED',
        question: 'Which process owns recovery?'}]};
    const browse = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/core/taxonomy-browse.js'), 'utf8');
    vm.runInNewContext(browse, {window: f.window, document: f.document,
        TaxonomyI18n: {t: key => key}, TaxonomyUtils: {escapeHtml: value => value}});
    f.window.TaxonomyBrowse.updateExportGroupVisibility();
    assert.equal(f.elements.get('exportGroup').style.display, '');
    assert.equal(csv.disabled, true);
    assert.equal(markdown.disabled, true, 'legacy Markdown does not carry requirement-assessment evidence');
    f.state.currentScores = {BP: 0};
    f.window.TaxonomyBrowse.updateExportGroupVisibility();
    assert.equal(csv.disabled, false, 'a recorded zero remains a usable numeric score');
    assert.equal(markdown.disabled, false);
    f.state.currentScores = {};
    f.state.currentNodeAssessments = {BP: []};
    f.window.TaxonomyBrowse.updateExportGroupVisibility();
    assert.equal(f.elements.get('exportGroup').style.display, 'none');
});

function installBrowseExportButtons(f) {
    const browse = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/core/taxonomy-browse.js'), 'utf8');
    const registration = browse.slice(browse.indexOf('// Export buttons'), browse.indexOf('// Import JSON button'));
    const validity = browse.slice(browse.indexOf('function decisionEntity()'), browse.indexOf('function refreshDecisionValidity()'));
    const handler = browse.slice(browse.indexOf('function handleExport(btnId)'), browse.indexOf('// Retain one explicit evidence snapshot'));
    const statuses = [];
    vm.runInNewContext(validity + registration + handler, {window: f.window, document: f.document, S: f.state,
        showStatus(kind, message) { statuses.push({kind, message}); }, t: key => key});
    return statuses;
}

test('the score JSON button refuses reviewed evidence from another requirement version', () => {
    const f = fixture();
    let version = 11;
    const report = {sources: []};
    f.state.currentRelationSearchReport = report;
    f.window.TaxonomyAppChrome = {getContext: () => ({requirement: {id: 5, versionId: version}})};
    const statuses = installBrowseExportButtons(f);
    version = 12;
    f.elements.get('exportJson').listeners.click();
    assert.equal(f.requests.length, 0, 'stale evidence must not be sent to the server');
    assert.deepEqual(statuses, [{kind: 'warning', message: 'views.review.context.stale'}]);
    assert.equal(f.state.currentRelationSearchReport, report, 'blocked export must not discard evidence');
});

for (const recordedProvider of ['Recorded provider', null]) {
    test(`the score JSON button uses ${recordedProvider ? 'the recorded provider' : 'an absent provider'} independently of the next run`, async () => {
        const f = fixture();
        f.state.lastAnalysisProvider = recordedProvider ?? 'IMPORTED';
        f.state.analysisProviderId = recordedProvider ? 'RECORDED_PROVIDER_ID' : null;
        const nextProvider = f.element('select');
        nextProvider.value = 'NEXT_PROVIDER';
        f.elements.set('providerSelect', nextProvider);
        installBrowseExportButtons(f);

        f.elements.get('exportJson').listeners.click();
        await new Promise(resolve => setImmediate(resolve));

        assert.equal(f.requests.length, 1);
        assert.equal(f.requests[0].url, '/api/scores/export');
        const payload = JSON.parse(f.requests[0].options.body);
        f.resolve({ok: true, json: async () => payload});
        await new Promise(resolve => setImmediate(resolve));
        assert.equal(f.downloads.length, 1);
        assert.equal(payload.provider || null, recordedProvider);
        assert.equal(payload.analysisProviderId, f.state.analysisProviderId);
    });
}

test('current exchange exports recover only unambiguous UUIDs from the matching analysis tree', async () => {
    const codes = ['CI-1151', 'BR-1075', 'CI', 'CI-conflict', 'CI-duplicate', 'CI-alias', 'CI-live', 'CI-mismatch'];
    const view = {includedElements: codes.map(nodeCode => ({nodeCode})), includedRelationships: []};
    const f = fixture(view);
    const uuid = '78505b43-d4b8-4d10-8546-b9ecc42f9803';
    const other = '2da01869-1ab3-49fe-9e3d-5d8667ea5934';
    const duplicate = '024ea945-e3e8-4087-af6a-7aec8f093c9f';
    view.includedElements.at(-1).catalogueUuid = uuid;
    const row = (code, uuid) => ({level: 1, code, uuid});
    f.api.retainArchitectureCatalogue(view, [{level: 0, code: 'CI', uuid, children: [
        row('CI-1151', '{' + uuid.toUpperCase() + '}'), row('BR-1075', '57fee725b3fb42479054f2eff238b4b8'),
        row('CI-conflict', other), row('CI-conflict', 'a0fc02de-ca2a-4d39-aaec-645f79da506b'),
        row('CI-duplicate', duplicate), row('CI-alias', duplicate), row('CI-mismatch', '59af3b6c-6ae3-400d-ab8d-fb480db23ad8')
    ]}]);
    f.state.taxonomyData = [row('CI-live', uuid), row('CI-1151', other)];
    const pending = f.api.exportStructurizrDsl('original');
    await Promise.resolve();
    f.resolve({ok: true, headers: {get: () => 'text/plain'}, blob: async () => new Blob(['workspace {}'])});
    assert.equal(await pending, true);
    assert.deepEqual(JSON.parse(f.requests[0].options.body).includedElements,
        [{nodeCode: 'CI-1151', catalogueUuid: uuid},
            {nodeCode: 'BR-1075', catalogueUuid: '57fee725-b3fb-4247-9054-f2eff238b4b8'},
            ...codes.slice(2, -1).map(nodeCode => ({nodeCode})),
            {nodeCode: 'CI-mismatch', unresolvedCatalogueUuid: uuid}]);
    assert.equal(view.includedElements[0].catalogueUuid, undefined);
    assert.equal(view.includedElements.at(-1).catalogueUuid, uuid);
});

test('current model exports use original H/I only from the matching retained row, even without a historical UUID', async () => {
    const uuid = '78505b43-d4b8-4d10-8546-b9ecc42f9803';
    const stale = {source:'another revision'};
    const view = {includedElements: [
        {nodeCode:'A', taxonomySheet:'BP'}, {nodeCode:'B', unresolvedCatalogueUuid:uuid, catalogueOrigin:stale},
        {nodeCode:'C', taxonomySheet:'BP', catalogueOrigin:stale}, {nodeCode:'D', catalogueOrigin:stale}
    ], includedRelationships:[]};
    const f = fixture(view);
    const row = {level:2, code:'A', taxonomyRoot:'BP', source:'ITIL 4', reference:' 5.2.15.1 ',
        descriptionDe:'Gespeicherter Text', catalogueAliasesDe:['Gespeichertes Stichwort']};
    f.api.retainArchitectureCatalogue(view, [row, {...row, code:'B'}, {...row, code:'C', taxonomyRoot:'IP'},
        {...row, code:'D'}, {...row, code:'D'}], {analysisCatalogueRevision:'42'});
    row.source = 'changed after capture';
    row.descriptionDe = 'später geändert';
    row.catalogueAliasesDe[0] = 'später geändert';
    const pending = f.api.exportStructurizrDsl('original');
    await Promise.resolve();
    f.resolve({ok:true, headers:{get:() => 'text/plain'}, blob:async () => new Blob(['workspace {}'])});
    assert.ok(await pending);
    const [a,b,c,d] = JSON.parse(f.requests[0].options.body).includedElements;
    assert.deepEqual(a.catalogueOrigin, {source:'ITIL 4', reference:' 5.2.15.1 ', edition:'revision:42'});
    assert.deepEqual(a.catalogueTerm, {descriptionDe:'Gespeicherter Text', aliasesDe:['Gespeichertes Stichwort']});
    assert.equal(b.unresolvedCatalogueUuid, uuid);
    for (const suppressed of [b,c,d]) assert.equal(suppressed.catalogueOrigin, undefined);
    assert.equal(view.includedElements[1].catalogueOrigin, stale);
});

test('current Mermaid requests the recorded German content language even when the interface is English', async () => {
    const f = fixture();
    f.state.lastAnalysisLanguage = 'de';
    f.document.readyState = 'loading';
    const contentLanguage = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/shared/content-language.js'), 'utf8');
    vm.runInNewContext(contentLanguage, {window: f.window, document: f.document});

    const pending = f.api.exportMermaid('original');
    await Promise.resolve();
    f.resolve({ok: true, redirected: false, headers: {get: () => 'text/plain; charset=UTF-8'},
        text: async () => 'flowchart LR\n    node["A"]\n'});
    assert.equal(await pending, true);

    assert.equal(f.requests.length, 1);
    const url = new URL(f.requests[0].url, 'https://fixture.test');
    assert.equal(url.pathname, '/api/diagram/current/mermaid');
    assert.equal(url.searchParams.get('locale'), 'de');
});

function installImportSource(f) {
    const controller = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/shared/architecture-workspace.js'), 'utf8');
    vm.runInNewContext(controller, {window:f.window, document:f.document, URL, URLSearchParams});
    const workspace = f.window.TaxonomyArchitectureWorkspaceController.create({
        initial:{kind:'analysis'}, adapters:{analysis:{activate:async () => {}}},
        onActivationChange:() => f.document.dispatchEvent({type:'taxonomy:architecture-source-activation'})
    });
    f.window.TaxonomyArchitectureWorkspace = workspace;
    f.window.TaxonomyAnalysisSession = {state:() => ({ready:true, workspaceId:'draft-workspace'})};
    return workspace;
}

test('score upload follows the confirmed source from file selection to application', async () => {
    const f = fixture(), button = f.element('button'), file = f.element('input');
    f.elements.set('importJson', button); f.elements.set('importJsonFile', file);
    file.files = [{name:'scores.json'}];
    let finishRead, finishBody;
    const browse = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/core/taxonomy-browse.js'), 'utf8');
    const registration = browse.slice(browse.indexOf('// Import JSON button'), browse.indexOf('// Diagnostics panel'));
    const active = installImportSource(f);
    const runtime = {workspaceId:'draft-workspace', analysisGeneration:0};
    f.window.__TaxonomyAnalysisSessionContext = {runtime};
    let sessionReady = false;
    f.window.TaxonomyAnalysisSession = {state:() => ({ready:sessionReady, workspaceId:'draft-workspace'})};
    const statuses = [];
    const context = {window:f.window, document:f.document, S:f.state, SC:() => ({}),
        FileReader:class {readAsText() {finishRead = () => this.onload({target:{result:'{}'}});}},
        resetDiagramContext() {}, switchView() {}, renderView() {}, updateExportGroupVisibility() {},
        showStatus(kind) {statuses.push(kind);}, t:key=>key};
    f.window.fetch = (url) => { f.requests.push(url); return Promise.resolve({json:() => new Promise(resolve => {finishBody = resolve;})}); };
    canonicalFixture.install(context, ['api/analysis-api.js']);
    vm.runInNewContext(registration, context);
    assert.equal(button.disabled, true);
    file.listeners.change();
    assert.equal(finishRead, undefined);
    await active.open('analysis');
    assert.equal(button.disabled, true, 'restoring draft still owns the workspace');
    sessionReady = true;
    f.document.dispatchEvent({type:'taxonomy:analysis-source-ready'});
    assert.equal(button.disabled, false);
    button.listeners.click();
    active.suspend();
    await active.open('analysis');
    file.listeners.change();
    assert.equal(finishRead, undefined, 'a chooser opened on the previous activation cannot start a read');
    file.listeners.change();
    active.suspend();
    assert.equal(button.disabled, true);
    await active.open('analysis');
    finishRead();
    assert.equal(f.requests.length, 0, 'a departed file selection cannot send on the next activation');
    function reconcileDraft() {
        for (const ready of [false, true]) {
            sessionReady = ready;
            f.document.dispatchEvent({type:'taxonomy:analysis-draft-state-changed'});
            assert.equal(button.disabled, !ready);
        }
    }
    button.listeners.click();
    reconcileDraft();
    finishRead = undefined;
    file.listeners.change();
    assert.equal(finishRead, undefined, 'a restored draft cannot adopt a previously opened chooser');
    file.listeners.change();
    reconcileDraft();
    finishRead();
    assert.equal(f.requests.length, 0, 'a read started before reconciliation cannot resume');
    file.listeners.change();
    runtime.analysisGeneration++;
    finishRead();
    assert.equal(f.requests.length, 0, 'a replaced draft cannot send even if the architecture source remains active');
    file.listeners.change();
    finishRead();
    await new Promise(resolve => setImmediate(resolve));
    const endpoint = '/api/scores/import?workspaceId=draft-workspace';
    assert.deepEqual(f.requests, [endpoint]);
    active.suspend();
    await active.open('analysis');
    finishBody({scores:{BP:50}});
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(f.state.currentScores.A, 90);
    assert.ok(!statuses.includes('success'));
    button.listeners.click();
    file.listeners.change();
    finishRead();
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(f.requests, [endpoint, endpoint], 'one POST for the new selection');
    finishBody({scores:{BP:50}});
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(f.state.currentScores.BP, 50);
    assert.deepEqual(statuses, ['success']);
});

for (const scopeKind of ['missing', 'null', 'selected']) {
    test(`JSON file import and re-export preserves ${scopeKind} evidence scope`, async () => {
        const f = fixture();
        f.state.lastAnalysisScope = {taxonomyRoots: ['CP'], mode: 'FULL'};
        f.state.recoveryContext = {stale: true};
        f.state.analysisRecovery = {state: 'PAUSED'};
        const selected = {taxonomyRoots: ['BP'], mode: 'TAXONOMIES_ONLY'};
        const recordedModel = {state: 'CATALOGUE_UNRESOLVED', catalogueRevision: null,
            executionCatalogueRevision: 'used-generation', scope: selected};
        f.state.currentModelBinding = {catalogueRevision: 'previous-result'};
        f.window.__TaxonomyAnalysisSessionContext = {runtime: {analysisReference: {operationId: 'previous'}}};
        const incoming = {requirement: 'Imported requirement', scores: {BP: 70}, rawScores: {BP: 50},
            analysisCoverage: {nodes: {BP: {state: 'RELEVANT', score: 50, effectiveRelevance: 70,
                descendants: 'PARTIAL'}, 'BP-unknown': {state: 'UNKNOWN', score: null, effectiveRelevance: null,
                descendants: 'UNASSESSED', reason: 'LEFT_OPEN:q'}}, assessedNodes: 1, unknownNodes: 1, failedOrBlockedNodes: 1},
            analysisStatus: 'PARTIAL', warnings: []};
        if (scopeKind === 'selected') incoming.modelBinding = recordedModel;
        if (scopeKind !== 'missing') incoming.analysisScope = scopeKind === 'null' ? null : selected;
        const file = f.element('input'); file.files = [{text: JSON.stringify(incoming)}];
        f.elements.set('importJsonFile', file);
        f.elements.set('importJson', f.element('button'));
        f.window.TaxonomyScoring = {
            clearDerivedAnalysisView() {
                f.state.currentArchView = null;
                f.state.currentView = 'list';
            },
            acceptRelationSearchReport(data) {
                f.state.currentRelationSearchReport = data?.relationSearchReport
                    || data?.architectureView?.relationSearchReport || null;
            },
            renderArchitectureView(view) { f.state.currentArchView = view; },
            applyLocalRawScores(raw) {
                f.state.currentRawScores = raw; f.state.currentScores = incoming.scores;
            }
        };
        f.window.TaxonomyAnalysisScope = {acceptResult(scope) {f.state.lastAnalysisScope = scope;}};
        const browse = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/core/taxonomy-browse.js'), 'utf8');
        // Run the actual import event registration with UI rendering isolated from the evidence behavior.
        const registration = browse.slice(browse.indexOf('// Import JSON button'), browse.indexOf('// Diagnostics panel'));
        const statuses = [];
        let diagramContextResets = 0;
        const importScope = {window: f.window, document: f.document, S: f.state,
            SC: () => f.window.TaxonomyScoring,
            resetDiagramContext() { diagramContextResets++; },
            switchView(view) { f.state.currentView = view; },
            FileReader: class {readAsText(value) {this.onload({target: {result: value.text}});}},
            CustomEvent: class {constructor(type) {this.type = type;}},
            fetch(url, options) {f.requests.push({url, options}); return Promise.resolve({json: async () => incoming});},
            renderView() {}, updateExportGroupVisibility() {}, showStatus(...args) {statuses.push(args);},
            t: (key, ...args) => [key, ...args].join(': ')};
        f.window.fetch = importScope.fetch;
        canonicalFixture.install(importScope, ['api/analysis-api.js']);
        await installImportSource(f).open('analysis');
        vm.runInNewContext(registration, importScope);
        file.listeners.change();
        await new Promise(resolve => setImmediate(resolve));
        assert.equal(f.requests[0].url, '/api/scores/import');
        assert.equal(statuses[0]?.[0], 'success', statuses[0]?.[1]);
        assert.equal(diagramContextResets, 1, 'An imported result starts a fresh diagram context');
        assert.equal(f.state.recoveryContext, null);
        assert.equal(f.state.analysisRecovery, null);
        assert.deepEqual(f.state.lastAnalysisScope, scopeKind === 'selected' ? selected : null);
        f.api.exportJson(f.state.currentScores, f.state.currentReasons, f.state.lastAnalyzedText, 'IMPORTED');
        const payload = JSON.parse(f.requests[1].options.body);
        assert.equal(f.requests[1].url, '/api/scores/export');
        assert.deepEqual(payload.analysisScope, scopeKind === 'selected' ? selected : null);
        assert.deepEqual(payload.modelBinding, scopeKind === 'selected' ? recordedModel : null);
        assert.equal(f.window.__TaxonomyAnalysisSessionContext.runtime.analysisReference, null);
        assert.deepEqual(payload.rawScores, {BP: 50});
        assert.deepEqual(payload.scores, {BP: 70});
        assert.deepEqual(payload.analysisCoverage, incoming.analysisCoverage);
        assert.equal(payload.analysisStatus, 'PARTIAL');
        f.resolve({ok: true, json: async () => incoming});
        await new Promise(resolve => setImmediate(resolve));
        assert.equal(f.downloads.length, 1);
    });
}
test('exports a frozen copy of the current architecture with visible busy state',async()=>{
    const f=fixture();const original=JSON.stringify(f.state);const pending=f.run();await Promise.resolve();
    assert.equal(f.requests[0].url,'/api/diagram/current/visio');
    assert.deepEqual(JSON.parse(f.requests[0].options.body), {...f.state.currentArchView, originalRequirementText: f.state.lastAnalyzedText});
    assert.equal(f.elements.get('exportVisio').disabled,true);
    assert.equal(f.elements.get('diagramExportStatus').attributes['aria-busy'],'true');
    assert.match(f.elements.get('diagramExportStatusText').textContent,/Creating/);
    f.resolve(binaryResponse());await pending;
    assert.equal(f.elements.get('exportVisio').disabled,false);
    assert.equal(f.elements.get('diagramExportStatus').attributes['aria-busy'],'false');
    assert.match(f.elements.get('diagramExportStatusText').textContent,/ready/i);
    assert.equal(JSON.stringify(f.state),original);
});
for (const coverage of [null, {nodes:{}, assessedNodes:0, unknownNodes:0, failedOrBlockedNodes:0}]) {
    test(`current diagram retains top-level PARTIAL with ${coverage ? 'empty' : 'missing'} coverage`, async () => {
        const f = fixture();
        f.state.lastAnalysisStatus = 'PARTIAL'; f.state.analysisCoverage = coverage;
        const original = JSON.stringify(f.state);

        const pending = f.run(); await Promise.resolve();

        const body = JSON.parse(f.requests[0].options.body);
        assert.equal(body.analysisStatus, 'PARTIAL');
        if (coverage) assert.deepEqual(body.analysisCoverage, coverage);
        assert.deepEqual(body.includedElements, f.state.currentArchView.includedElements);
        assert.equal(JSON.stringify(f.state), original, 'Export must not mutate the working view');
        f.state.lastAnalysisStatus = 'SUCCESS';
        assert.equal(JSON.parse(f.requests[0].options.body).analysisStatus, 'PARTIAL', 'The request freezes its evidence');
        f.resolve(binaryResponse()); await pending;
    });
}
test('current diagram retains open coverage independently of a successful top-level status', async () => {
    const f = fixture();
    f.state.lastAnalysisStatus = 'SUCCESS';
    f.state.analysisCoverage = {nodes:{BP:{state:'UNKNOWN',descendants:'UNASSESSED',reason:'LEFT_OPEN:q'}},
        assessedNodes:0,unknownNodes:1,failedOrBlockedNodes:1};
    const original = JSON.stringify(f.state);

    const pending = f.run(); await Promise.resolve();

    assert.deepEqual(JSON.parse(f.requests[0].options.body).analysisCoverage, f.state.analysisCoverage);
    assert.equal(JSON.stringify(f.state), original);
    f.resolve(binaryResponse()); await pending;
});
for (const importedStatus of ['SUCCESS', 'IMPORTED']) {
    test(`current diagram preserves its PARTIAL status after ${importedStatus} scores replace top-level evidence`, async () => {
        const f = fixture();
        f.state.currentArchView.analysisStatus = 'PARTIAL';
        f.state.lastAnalysisStatus = importedStatus;
        f.state.analysisCoverage = {nodes:{}, assessedNodes:0, unknownNodes:0, failedOrBlockedNodes:0};
        const original = JSON.stringify(f.state);

        const pending = f.run(); await Promise.resolve();

        assert.equal(JSON.parse(f.requests[0].options.body).analysisStatus, 'PARTIAL');
        assert.equal(JSON.stringify(f.state), original, 'Export must preserve both source snapshots');
        f.resolve(binaryResponse()); await pending;
    });
}
for (const openSource of ['view', 'state']) {
    test(`current diagram retains open ${openSource} coverage when the other source reports no open assessments`, async () => {
        const f = fixture();
        const open = {nodes:{BP:{state:'UNKNOWN',descendants:'UNASSESSED',reason:'LEFT_OPEN:q'}},
            assessedNodes:0,unknownNodes:1,failedOrBlockedNodes:1};
        const closed = {nodes:{},assessedNodes:0,unknownNodes:0,failedOrBlockedNodes:0};
        f.state.currentArchView.analysisStatus = 'SUCCESS';
        f.state.lastAnalysisStatus = 'SUCCESS';
        f.state.currentArchView.analysisCoverage = openSource === 'view' ? open : closed;
        f.state.analysisCoverage = openSource === 'state' ? open : closed;
        const original = JSON.stringify(f.state);

        const pending = f.run(); await Promise.resolve();

        assert.deepEqual(JSON.parse(f.requests[0].options.body).analysisCoverage, open);
        assert.equal(JSON.stringify(f.state), original);
        f.resolve(binaryResponse()); await pending;
    });
}
test('main SVG export posts the frozen architecture model instead of serializing the live viewport',async()=>{
    const f=fixture();const work=f.api.exportSvg();await Promise.resolve();
    assert.equal(f.requests[0].url,'/api/diagram/current/svg');
    assert.deepEqual(JSON.parse(f.requests[0].options.body),{...f.state.currentArchView,originalRequirementText:'original'});
    assert.equal(f.state.currentArchView.originalRequirementText,undefined);
    f.resolve({ok:true,redirected:false,headers:{get:()=> 'image/svg+xml'},
        text:async()=>'<svg xmlns="http://www.w3.org/2000/svg"><text>A</text></svg>'});
    assert.equal(await work,true);
    assert.equal(f.downloads.length,1);
});

test('missing architecture never triggers a new analysis',async()=>{
    const f=fixture(null);f.resolve({ok:true,blob:async()=>new Blob(['unexpected'])});await f.run();assert.equal(f.requests.length,0);
    assert.match(f.elements.get('diagramExportStatusText').textContent,/architecture/i);
});
test('changed requirement never exports a mismatched architecture',async()=>{
    const f=fixture();f.state.lastAnalyzedText='previous';f.resolve({ok:true,blob:async()=>new Blob(['unexpected'])});await f.run();assert.equal(f.requests.length,0);
    assert.match(f.elements.get('diagramExportStatusText').textContent,/changed/i);
});
test('failed export keeps the architecture and restores previously disabled controls',async()=>{
    const f=fixture();f.elements.get('exportArchiMate').disabled=true;
    const view=f.state.currentArchView;const pending=f.run();f.reject(new Error('network down'));await pending;
    assert.equal(f.state.currentArchView,view);assert.equal(f.elements.get('exportVisio').disabled,false);
    assert.equal(f.elements.get('exportArchiMate').disabled,true);
    assert.match(f.elements.get('diagramExportStatusText').textContent,/Network request failed/);
});
test('duplicate clicks do not create duplicate export requests',async()=>{
    const f=fixture();const pending=f.run();f.run();await Promise.resolve();assert.equal(f.requests.length,1);
    f.resolve(binaryResponse());await pending;
});

test('backend errors also reach global feedback while the export group is hidden',async()=>{
    const f=fixture();f.elements.get('exportGroup').hidden=true;
    const before=JSON.stringify(f.state);const pending=f.run();
    f.resolve({ok:false,status:503,json:async()=>({error:'EXPORT_SERVICE_UNAVAILABLE'})});
    assert.equal(await pending,false);
    assert.equal(f.alerts.length,1);
    assert.match(f.alerts[0],/EXPORT_SERVICE_UNAVAILABLE/);
    assert.match(f.elements.get('diagramExportStatusText').textContent,/EXPORT_SERVICE_UNAVAILABLE/);
    assert.equal(f.elements.get('diagramExportStatus').attributes['aria-busy'],'false');
    assert.equal(f.elements.get('exportVisio').disabled,false);
    assert.equal(JSON.stringify(f.state),before);
});
test('a scoped current-view export retains its workspace pin and rejects an actual HTTP failure',async()=>{
    const f=fixture();
    f.window.__TaxonomyAnalysisSessionContext={runtime:{workspaceId:'private-workspace',analysisGeneration:2}};
    const before=JSON.stringify(f.state);const pending=f.run();
    f.resolve(new Response(JSON.stringify({error:'EXPORT_SERVICE_UNAVAILABLE'}),
        {status:503,headers:{'Content-Type':'application/json'}}));
    assert.equal(await pending,false);
    assert.equal(f.requests.length,1);
    assert.equal(f.requests[0].url,'/api/diagram/current/visio?workspaceId=private-workspace');
    assert.equal(new Headers(f.requests[0].options.headers).get('X-Taxonomy-Workspace-Id'),'private-workspace');
    assert.deepEqual(JSON.parse(f.requests[0].options.body),
        {...f.state.currentArchView,originalRequirementText:f.state.lastAnalyzedText});
    assert.equal(f.downloads.length,0);
    assert.equal(f.alerts.length,1);assert.match(f.alerts[0],/EXPORT_SERVICE_UNAVAILABLE/);
    assert.equal(JSON.stringify(f.state),before);
});

for(const outcome of ['pagehide',401,403,503,'network']) test(`format refresh handles ${outcome} through the real transport`,async()=>{
    const f=fixture();const control=f.elements.get('exportVisio');
    control.setAttribute('data-taxonomy-format','visio');
    f.document.querySelectorAll=selector=>selector==='[data-taxonomy-format]'?[control]:[];
    const pending=f.api.refreshCapabilities();
    assert.equal(f.requests.length,1);
    assert.equal(f.requests[0].url,'/api/capabilities');
    if(outcome==='pagehide')f.emitWindow('pagehide');
    else if(outcome==='network')f.reject(new TypeError('Connection unavailable'));
    else f.resolve(new Response(JSON.stringify({detail:'Catalog request failed'}),
        {status:outcome,headers:{'Content-Type':'application/json'}}));
    await pending;
    const visibleFailure=outcome===503||outcome==='network';
    assert.equal(f.alerts.length,visibleFailure?1:0);
    if(visibleFailure)assert.match(f.alerts[0],/Available formats could not be loaded/);
    assert.equal(control.hidden,true,'Failed or abandoned reads must not expose unsupported formats');
    const authEvents=f.events.filter(event=>event.type==='taxonomy-api-auth-failure');
    assert.equal(authEvents.length,outcome===401||outcome===403?1:0);
    if(authEvents.length)assert.equal(authEvents[0].detail.status,outcome);
    if(outcome==='pagehide')assert.equal(f.requests[0].options.signal.aborted,true);
});
test('missing or stale architectures produce global feedback without any request',async()=>{
    for (const missing of [true,false]) {
        const f=missing?fixture(null):fixture();
        if(!missing)f.state.lastAnalyzedText='older requirement';
        assert.equal(await f.run(),false);
        assert.equal(f.requests.length,0);
        assert.equal(f.alerts.length,1);
        assert.match(f.alerts[0],/architecture|changed/i);
    }
});
test('serialization failure produces global feedback without changing the view',async()=>{
    const f=fixture();f.state.currentArchView.self=f.state.currentArchView;
    assert.equal(await f.run(),false);
    assert.equal(f.requests.length,0);
    assert.equal(f.alerts.length,1);
    assert.match(f.alerts[0],/serialized/i);
    assert.equal(f.state.currentArchView.self,f.state.currentArchView);
});

test('an absent or blank analysed-text baseline must not permit an export',async()=>{
    for (const baseline of [null,undefined,'','   ']) {
        const f=fixture();f.state.lastAnalyzedText=baseline;
        f.resolve({ok:true,blob:async()=>new Blob(['unexpected'])});
        assert.equal(await f.run(),false);
        assert.equal(f.requests.length,0);
        assert.equal(f.alerts.length,1);
    }
});

// Structural ZIP fixtures contain real stored/deflated bytes and matching CRCs.
// Their payloads deliberately do not claim to be complete Visio documents.
function crc32(data) {
    let crc = 0xffffffff;
    for (const byte of data) {
        crc ^= byte;
        for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ (crc & 1 ? 0xedb88320 : 0);
    }
    return (crc ^ 0xffffffff) >>> 0;
}
function packageBytes(names=['[Content_Types].xml','visio/document.xml','visio/pages/pages.xml'], options={}) {
    const locals=[], directories=[];let offset=0;
    for(const name of names){
        const n=Buffer.from(name);
        const data=Buffer.from(options.empty === name ? '' : 'content of ' + name);
        const method=options.descriptor ? 8 : 0;
        const compressed=method===8 ? require('node:zlib').deflateRawSync(data) : data;
        const flags=options.descriptor ? 8 : 0;
        const crc=crc32(data);
        const local=Buffer.alloc(30+n.length);local.writeUInt32LE(0x04034b50);
        local.writeUInt16LE(20,4);local.writeUInt16LE(flags,6);local.writeUInt16LE(method,8);
        local.writeUInt16LE(n.length,26);n.copy(local,30);
        if(!flags) {local.writeUInt32LE(crc,14);local.writeUInt32LE(compressed.length,18);local.writeUInt32LE(data.length,22);}
        const descriptor=flags ? Buffer.alloc(options.descriptor==='unsigned' ? 12 : 16) : Buffer.alloc(0);
        if(flags) {const shift=descriptor.length===16 ? 4 : 0;
            if(shift)descriptor.writeUInt32LE(0x08074b50);
            descriptor.writeUInt32LE(crc,shift);descriptor.writeUInt32LE(compressed.length,shift+4);descriptor.writeUInt32LE(data.length,shift+8);}
        locals.push(local,compressed,descriptor);
        const central=Buffer.alloc(46+n.length);central.writeUInt32LE(0x02014b50);central.writeUInt16LE(20,4);central.writeUInt16LE(20,6);
        central.writeUInt16LE(flags,8);central.writeUInt16LE(method,10);central.writeUInt32LE(crc,16);
        central.writeUInt32LE(compressed.length,20);central.writeUInt32LE(data.length,24);
        central.writeUInt16LE(n.length,28);central.writeUInt32LE(offset,42);n.copy(central,46);directories.push(central);
        offset+=local.length+compressed.length+descriptor.length;
    }
    const directory=Buffer.concat(directories);const end=Buffer.alloc(22);end.writeUInt32LE(0x06054b50);
    end.writeUInt16LE(names.length,8);end.writeUInt16LE(names.length,10);end.writeUInt32LE(directory.length,12);end.writeUInt32LE(offset,16);
    return Buffer.concat([...locals,directory,end]);
}
function zipEntries(bytes) {
    let cursor=bytes.readUInt32LE(bytes.length-6);
    const result=[];
    for(let i=0;i<bytes.readUInt16LE(bytes.length-12);i++) {
        result.push({central:cursor,local:bytes.readUInt32LE(cursor+42)});
        cursor+=46+bytes.readUInt16LE(cursor+28)+bytes.readUInt16LE(cursor+30)+bytes.readUInt16LE(cursor+32);
    }
    return result;
}
function binaryResponse(overrides={}) {
    return {ok:true, redirected:false, headers:{get:()=> 'application/vnd.ms-visio.drawing'},
        blob:async()=>new Blob([packageBytes()],{type:'application/vnd.ms-visio.drawing'}), ...overrides};
}
for (const [name, response] of Object.entries({
    'HTML success': binaryResponse({headers:{get:()=> 'text/html'},blob:async()=>new Blob(['<html>login</html>'])}),
    'JSON success': binaryResponse({headers:{get:()=> 'application/json'},blob:async()=>new Blob(['{"error":"failed"}'])}),
    'missing content type': binaryResponse({headers:{get:()=> null}}),
    'redirected login': binaryResponse({redirected:true}),
    'empty binary': binaryResponse({blob:async()=>new Blob([])}),
    'non-ZIP binary': binaryResponse({blob:async()=>new Blob(['a forged VSDX response'])}),
    'ZIP without Visio parts': binaryResponse({blob:async()=>new Blob([packageBytes(['unrelated.txt'])])}),
    'truncated ZIP': binaryResponse({blob:async()=>new Blob([new Uint8Array([0x50,0x4b,3,4])])})
})) test(`reject ${name} before creating a download`,async()=>{
    const f=fixture(); const original=JSON.stringify(f.state); const work=f.run(); f.resolve(response);
    assert.equal(await work,false);
    assert.equal(f.downloads.length,0);
    assert.equal(f.alerts.length,1);
    assert.equal(f.elements.get('exportVisio').disabled,false);
    assert.equal(JSON.stringify(f.state),original);
});
test('valid Visio binary creates exactly one download, without further requests',async()=>{
    const f=fixture();const work=f.run();f.resolve(binaryResponse());assert.equal(await work,true);
    assert.equal(f.downloads.length,1);assert.equal(f.requests.length,1);
});
test('Sparx handoff freezes the same existing view and does not call analysis',async()=>{
    const f=fixture();assert.equal(typeof f.api.exportSparx,'function');
    const initial=JSON.stringify(f.state.currentArchView);
    const work=f.api.exportSparx('original');await Promise.resolve();
    assert.equal(f.requests[0].url,'/api/diagram/current/sparx');
    assert.equal(f.requests[0].options.body,initial);
    f.resolve(binaryResponse({headers:{get:()=> 'application/zip'},blob:async()=>new Blob([packageBytes(['architecture.xmi','manifest.json','README.txt'])])}));
    assert.equal(await work,true);assert.equal(f.downloads.length,1);
    assert.equal(JSON.stringify(f.state.currentArchView),initial);
});


for (const [name, mutate] of Object.entries({
    'local header outside data area': (b,e) => b.writeUInt32LE(b.length-22,e[1].central+42),
    'missing local header signature': (b,e) => b.writeUInt32LE(0,e[1].local),
    'local name differs from directory': (b,e) => b[e[1].local+30]^=1,
    'local flags disagree': (b,e) => b.writeUInt16LE(8,e[1].local+6),
    'local compression disagrees': (b,e) => b.writeUInt16LE(8,e[1].local+8),
    'local size disagrees': (b,e) => b.writeUInt32LE(1,e[1].local+18),
    'local CRC disagrees': (b,e) => b.writeUInt32LE(1,e[1].local+14),
    'data extends into central directory': (b,e) => {
        b.writeUInt32LE(b.length,e[2].central+20);b.writeUInt32LE(b.length,e[2].central+24);
        b.writeUInt32LE(b.length,e[2].local+18);b.writeUInt32LE(b.length,e[2].local+22);
    },
    'member overlaps next local header': (b,e) => {
        const size=b.readUInt32LE(e[0].central+20)+1;
        b.writeUInt32LE(size,e[0].central+20);b.writeUInt32LE(size,e[0].central+24);
        b.writeUInt32LE(size,e[0].local+18);b.writeUInt32LE(size,e[0].local+22);
    },
    'extra field points beyond data area': (b,e) => b.writeUInt16LE(65535,e[1].local+28),
    'central entry points to another disk': (b,e) => b.writeUInt16LE(1,e[1].central+34),
    'unsupported compression method': (b,e) => {b.writeUInt16LE(99,e[1].central+10);b.writeUInt16LE(99,e[1].local+8);}
})) test(`reject ${name} despite intact directory and EOCD`,async()=>{
    const bytes=packageBytes();mutate(bytes,zipEntries(bytes));
    const f=fixture();const work=f.run();f.resolve(binaryResponse({blob:async()=>new Blob([bytes])}));
    assert.equal(await work,false);assert.equal(f.downloads.length,0);assert.equal(f.alerts.length,1);
    assert.equal(f.elements.get('exportVisio').disabled,false);
});
for (const descriptor of ['signed','unsigned']) test(`accept nonempty streaming ZIP with ${descriptor} descriptor`,async()=>{
    const bytes=packageBytes(undefined,{descriptor});const f=fixture();const work=f.run();
    f.resolve(binaryResponse({blob:async()=>new Blob([bytes])}));assert.equal(await work,true);assert.equal(f.downloads.length,1);
});
test('reject inconsistent streaming descriptor without inflating data',async()=>{
    const bytes=packageBytes(undefined,{descriptor:'signed'});const e=zipEntries(bytes)[1];
    const dataEnd=e.local+30+bytes.readUInt16LE(e.local+26)+bytes.readUInt32LE(e.central+20);
    bytes.writeUInt32LE(0,dataEnd+8);
    const f=fixture();const work=f.run();f.resolve(binaryResponse({blob:async()=>new Blob([bytes])}));
    assert.equal(await work,false);assert.equal(f.downloads.length,0);
});
for (const format of ['visio','sparx']) test(`reject empty required ${format} member`,async()=>{
    const names=format==='visio'?undefined:['architecture.xmi','manifest.json','README.txt'];
    const bytes=packageBytes(names,{empty:format==='visio'?'visio/document.xml':'architecture.xmi'});
    const f=fixture();const work=format==='visio'?f.run():f.api.exportSparx('original');
    f.resolve(binaryResponse({headers:{get:()=>format==='visio'?'application/vnd.ms-visio.drawing':'application/zip'},blob:async()=>new Blob([bytes])}));
    assert.equal(await work,false);assert.equal(f.downloads.length,0);
});

test('Sparx export help is registered rather than orphaned repository documentation',()=>{
    const root=path.resolve(__dirname, '../../../..');
    const controller=readFileSync(path.join(root,'taxonomy-app/src/main/java/com/taxonomy/shared/controller/HelpController.java'),'utf8');
    assert.match(controller,/new String\[\]\{"SPARX_CURRENT_VIEW_EXPORT"/);
});
test('Sparx export help has paired documents and translated table-of-contents entries',()=>{
    const root=path.resolve(__dirname, '../../../..');
    const config=readFileSync(path.join(root,'taxonomy-app/src/main/java/com/taxonomy/shared/config/I18nConfig.java'),'utf8');
    assert.match(config,/"messages_sparx_export"/);
    for(const language of ['en','de']) {
        const document=path.join(root,'docs',language,'SPARX_CURRENT_VIEW_EXPORT.md');
        assert.ok(existsSync(document), 'Missing guide: ' + language);
        const text=readFileSync(document,'utf8');
        assert.match(text,/architecture\.xmi/);assert.match(text,/manifest\.json/);
        const bundle=readFileSync(path.join(root,'taxonomy-app/src/main/resources/i18n',language==='en'?'messages_sparx_export.properties':'messages_sparx_export_de.properties'),'utf8');
        assert.match(bundle,/^help\.toc\.SPARX_CURRENT_VIEW_EXPORT=.+$/m);
    }
});

test('main Export SVG and PNG handlers request full-model exports rather than viewport captures',()=>{
    const browse=readFileSync(path.resolve(__dirname,'../../main/resources/static/js/core/taxonomy-browse.js'),'utf8');
    assert.match(browse,/btnId === 'exportSvg'[\s\S]*?TaxonomyExport\.exportSvg\(\)/);
    assert.match(browse,/btnId === 'exportPng'[\s\S]*?TaxonomyExport\.exportPng\(\)/);
    assert.doesNotMatch(browse,/btnId === 'exportSvg'[\s\S]{0,180}?exportSvg\('taxonomyTree'\)/);
    assert.doesNotMatch(browse,/btnId === 'exportPng'[\s\S]{0,180}?exportPng\('taxonomyTree'\)/);
    assert.doesNotMatch(browse, /btn\.disabled = !svgViewActive/);
});


test('JSON export carries frozen evidence scope independently of next-run controls',async()=>{
    const f=fixture();
    const evidence={taxonomyRoots:['BP'],mode:'TAXONOMIES_ONLY'};
    f.state.lastAnalysisScope=evidence;
    f.window.TaxonomyAnalysisScope={read:()=>{throw new Error('Export must not read next-run controls');}};
    f.api.exportJson({BP:80},{},'original','MOCK');
    assert.equal(f.requests[0].url,'/api/scores/export');
    const body=JSON.parse(f.requests[0].options.body);
    assert.deepEqual(body.analysisScope,evidence);
    f.resolve({ok:true,json:async()=>body});
    await new Promise(resolve=>setImmediate(resolve));
    assert.equal(f.downloads.length,1);
    assert.deepEqual(f.state.lastAnalysisScope,evidence);
});

test('a contributed ZIP uses its own file structure and the existing source-bound download route',async()=>{
    const f=fixture();
    f.document.querySelectorAll=()=>[];
    f.elements.get('exportVisio').parentNode=f.element('div');
    f.window.TaxonomyCapabilities={load:async()=>({features:['analysis'],exports:[{id:'example-bundle',displayName:'Bundle',fileExtension:'zip',contentType:'application/zip',binary:true,plugin:{artifactSha256:'a'.repeat(64)}}]})};
    await f.api.refreshCapabilities();
    const group=f.elements.get('pluginFormatChoice');assert.ok(group);
    const selector=group.children[0].children[0];selector.value='example-bundle';
    const download=group.children[1];const work=download.listeners.click();await Promise.resolve();
    assert.equal(f.requests[0].url,'/api/diagram/current/example-bundle');
    f.resolve(binaryResponse({headers:{get:name=>name.toLowerCase()==='content-type'?'application/zip':'attachment; filename="requirement-architecture.zip"'},blob:async()=>new Blob([packageBytes(['result.json'])])}));
    await work;
    assert.equal(f.downloads.length,1,'A generic ZIP must not require Sparx-specific entries');
});

for (const attachment of [true, false]) test(`contributed HTML requires an explicit download attachment (${attachment})`,async()=>{
    const f=fixture();f.document.querySelectorAll=()=>[];
    f.elements.get('exportVisio').parentNode=f.element('div');
    f.window.TaxonomyCapabilities={load:async()=>({features:['analysis'],exports:[{id:'example-html',displayName:'HTML',fileExtension:'html',contentType:'text/html',binary:false,plugin:{artifactSha256:'a'.repeat(64)}}]})};
    await f.api.refreshCapabilities();
    const group=f.elements.get('pluginFormatChoice');group.children[0].children[0].value='example-html';
    const work=group.children[1].listeners.click();await Promise.resolve();
    f.resolve(binaryResponse({headers:{get:name=>name.toLowerCase()==='content-type'?'text/html':attachment?'attachment; filename="architecture.html"':null},blob:async()=>new Blob(['<!doctype html><html><body>Architecture</body></html>'])}));
    await work;assert.equal(f.downloads.length,attachment?1:0);
});

for (const source of [undefined, 'Original view source']) test(`Visio freezes captured original requirement source (${source || 'legacy view'})`, async () => {
    const f = fixture();
    if (source) f.state.currentArchView.originalRequirementText = source;
    // Export receives the analysis baseline, and must never read this edited textarea.
    f.elements.get('businessText').value = 'Later edited draft';
    const before = JSON.stringify(f.state.currentArchView);
    const work = f.run(); await Promise.resolve();
    const body = JSON.parse(f.requests[0].options.body);
    assert.equal(body.originalRequirementText, source || 'original');
    assert.equal(JSON.stringify(f.state.currentArchView), before);
    f.state.lastAnalyzedText = 'A later analysis';
    assert.equal(JSON.parse(f.requests[0].options.body).originalRequirementText, source || 'original');
    f.resolve(binaryResponse()); await work;
});

function loadScoring(context) {
    for (const script of scoringScripts) {
        const file = path.resolve(__dirname, '../../main/resources/static/js', script);
        vm.runInNewContext(readFileSync(file, 'utf8'), context, {filename:script});
    }
}

test('the summary lists only stored directed edges between displayed endpoints across and within layers', () => {
    const elements = [
        {nodeCode: 'CP-1023', taxonomySheet: 'CP'}, {nodeCode: 'CP-1122', taxonomySheet: 'CP'},
        {nodeCode: 'BP-1072', taxonomySheet: 'BP'}, {nodeCode: 'CR-1007', taxonomySheet: 'CR'}
    ];
    const relation = (sourceCode, relationType, targetCode) => ({sourceCode, relationType, targetCode});
    const view = {includedElements: elements,
        includedRelationships: [relation('CP-1023', 'REALIZES', 'CR-1007')]};
    const tree = {querySelector: () => ({appendChild() {}}), querySelectorAll: () => []};
    const document = {getElementById: id => id === 'taxonomyTree' ? tree : null,
        createElement: () => ({setAttribute() {}})};
    const i18n = {getLocale: () => 'en', t: key => key};
    let filtered = false;
    const window = {TaxonomyState: {currentArchView: view}, TaxonomyI18n: i18n,
        TaxonomyBrowse: {isRelevanceFilterActive: () => filtered}};
    loadScoring({window, document, TaxonomyI18n: i18n, TaxonomyUtils: {escapeHtml: String}});

    function rows(codes = []) {
        window.TaxonomyScoring.renderSummaryView(codes.map(code => ({code})), {});
        assert.doesNotMatch(tree.innerHTML, /summary-arrow|▼/);
        return [...tree.innerHTML.matchAll(/<tr><td>([^<]*)<\/td><td>([^<]*)<\/td><td>([^<]*)<\/td><\/tr>/g)]
            .map(match => match.slice(1));
    }
    assert.deepEqual(rows(), [['CP-1023', 'REALIZES', 'CR-1007']]);
    assert.match(tree.innerHTML, /<caption>scoring.ui.summary.relationships<\/caption>/);
    assert.equal((tree.innerHTML.match(/scope="col"/g) || []).length, 3);
    assert.match(tree.innerHTML, /data-code="BP-1072"/);

    view.includedRelationships.push(relation('CR-1007', 'SUPPORTS', 'CP-1023'),
        relation('CP-1023', 'DEPENDS_ON', 'CR-1007'), relation('CP-1122', 'USES', 'CP-1023'),
        relation('CR-1007', 'USES', 'ABSENT'));
    assert.deepEqual(rows(), [
        ['CP-1023', 'REALIZES', 'CR-1007'], ['CR-1007', 'SUPPORTS', 'CP-1023'],
        ['CP-1023', 'DEPENDS_ON', 'CR-1007'], ['CP-1122', 'USES', 'CP-1023']
    ]);
    filtered = true;
    assert.deepEqual(rows(['CP-1023', 'CP-1122']), [['CP-1122', 'USES', 'CP-1023']]);
    assert.deepEqual(rows(['BP-1072']), []);
    assert.doesNotMatch(tree.innerHTML, /summary-relations/);
});

test('architecture result cards use the frozen German title and preserve edits and source titles', () => {
    const first = Object.freeze({nodeCode: 'BP-1016', title: 'Accounting', taxonomySheet: 'BP', relevance: 0.8,
        catalogueTitles: {en: 'Accounting', de: 'Rechnungswesen'}});
    const edited = Object.freeze({nodeCode: 'BP-1017', title: 'My process', taxonomySheet: 'BP', relevance: 0.7,
        catalogueTitles: {en: 'Acquire Data', de: 'Daten beschaffen'}});
    const state = {currentArchView: {includedElements: [first, edited]}};
    const tree = {querySelector: () => ({appendChild() {}}), querySelectorAll: () => []};
    const document = {getElementById: id => id === 'taxonomyTree' ? tree : null,
        createElement: () => ({setAttribute() {}})};
    let language = 'de';
    const i18n = {getLocale: () => language, t: key => key};
    const window = {TaxonomyState: state, TaxonomyI18n: i18n};
    loadScoring({window, document, TaxonomyI18n: i18n, TaxonomyUtils: {escapeHtml: String}});
    window.TaxonomyScoring.renderSummaryView([], {});
    assert.match(tree.innerHTML, /Rechnungswesen/);
    assert.match(tree.innerHTML, /My process/);
    assert.match(tree.innerHTML, /title="[^"]*Rechnungswesen \(Accounting\)[^"]*"/);
    assert.doesNotMatch(tree.innerHTML, /Daten beschaffen|Acquire Data/);
    language = 'en';
    window.TaxonomyScoring.renderSummaryView([], {});
    assert.match(tree.innerHTML, /Accounting/);
    assert.doesNotMatch(tree.innerHTML, /Rechnungswesen/);
    assert.equal(first.title, 'Accounting');
    // Candidate DTOs use numeric zero as a wire placeholder. A recorded zero remains a real score.
    window.TaxonomyCandidateEvidence = {isCandidate: result => result.architectureView.candidateReview === true};
    state.currentArchView = {candidateReview: true, includedElements: [
        {...first, relevance: 0}, {...edited, relevance: 0, scoreDetail: {rawScore: 0}}
    ]};
    window.TaxonomyScoring.renderSummaryView([], {});
    assert.equal((tree.innerHTML.match(/\[graph\.evidence\.notRecorded\]/g) || []).length, 1);
    assert.equal((tree.innerHTML.match(/\[0%\]/g) || []).length, 1);
    state.currentArchView = {includedElements: [
        {...first, relevance: 0, origin: 'RELATION_EVIDENCE'}, {...edited, relevance: 0}
    ]};
    window.TaxonomyScoring.renderSummaryView([], {});
    assert.equal((tree.innerHTML.match(/\[graph\.evidence\.notRecorded\]/g) || []).length, 1);
    assert.equal((tree.innerHTML.match(/\[0%\]/g) || []).length, 1);
});

function analysisArchitectureFixture(locale = 'en', translate = key => key) {
    function element() {
        const classes = new Set();
        return {
            style: {}, classes, innerHTML: '', hidden: false,
            classList: {toggle(name, enabled) { if (enabled) classes.add(name); else classes.delete(name); }},
            appendChild(child) { child.parentElement = this; },
            querySelectorAll() { return []; }
        };
    }
    const ids = ['architectureViewPanel', 'architectureViewContent', 'architecturePlaceholder',
        'architectureViewHeader', 'architectureOverviewNavigation', 'architectureNextStepsAction'];
    const elements = Object.fromEntries(ids.map(id => [id, element()]));
    const document = {documentElement: {lang: locale}, getElementById: id => elements[id] || null};
    const window = {TaxonomyState: {}};
    const i18n = {t: translate, getLocale: () => locale};
    const captured = [];
    const context = {window, document, TaxonomyI18n: i18n, TaxonomyUtils: {escapeHtml: String},
        TaxonomyImpactMap: {render(target, nodes, edges, options) { captured.push({nodes, edges, options}); return true; }}};
    vm.runInNewContext(readFileSync(path.resolve(__dirname, '../../main/resources/static/js/portfolio/candidate-review-evidence.js'), 'utf8'), context);
    loadScoring(context);
    return {elements, element, captured, render: window.TaxonomyScoring.renderArchitectureView};
}

for (const locale of ['de', 'en']) {
    test('architecture tables and graph share localized layers, reasons and confirmed hotspots in ' + locale, () => {
        const de = locale === 'de';
        const filename = de ? 'messages_de.properties' : 'messages.properties';
        const bundle = readFileSync(path.resolve(__dirname, '../../main/resources/i18n', filename), 'utf8')
            .replace(/\\u([\da-f]{4})/gi, (_, code) => String.fromCharCode(parseInt(code, 16)));
        const labels = Object.fromEntries(Array.from(bundle.matchAll(/^([\w.]+)=(.*)$/gm), ([,key,value]) => [key,value]));
        const translate = (key, ...args) => (labels[key] || key).replace(/\{(\d+)\}/g, (_, i) => args[i]);
        const {elements, element, captured, render} = analysisArchitectureFixture(locale, translate);
        elements.impactGraphView = element();
        const includedElements = ['A','B','C','D'].map((nodeCode, i) => ({nodeCode, title:nodeCode,
            taxonomySheet:i < 2 ? 'BP' : 'IP', anchor:i < 2, selectedForImpact:i < 2, relevance:0.5}));
        const relation = (sourceCode, targetCode, relationCategory, extra = {}) => ({sourceCode, targetCode,
            relationCategory, relationType:'CONSUMES', propagatedRelevance:0.4, ...extra});
        render({includedElements, anchors:includedElements.slice(0, 2), includedRelationships:[
            relation('A','C','impact',{confidence:0.8}), relation('A','D','trace',{hopDistance:2}),
            relation('B','C','seed'), relation('B','D','trace',{origin:'FRAGMENT_PROPOSAL',
                presenceReason:'Document', derivationReason:'Use it'})
        ]});
        const {options, edges} = captured.at(-1);
        assert.equal(options.profile, 'analysis');
        assert.deepEqual(Array.from(options.hotspotCodes), ['A','C']);
        assert.equal(options.hotspotReasons.A, de ? 'Direkter Treffer mit 2 ausgehenden Beziehungen' : 'anchor with 2 outgoing relationships');
        assert.equal(options.hotspotReasons.C, de ? 'Von 2 direkten Treffern aus erreichbar' : 'reached from 2 anchors');
        assert.equal(options.layerConfig.BP.label, de ? 'Geschäftsprozesse' : 'Business Processes');
        const html = elements.architectureViewContent.innerHTML;
        assert.ok(html.includes(options.layerConfig.BP.label));
        assert.ok(html.includes(de ? '<th>Titel</th>' : '<th>Title</th>'));
        assert.ok(html.includes(de ? 'Besonders betroffene Elemente: A, C' : 'Hotspots: A, C'));
        assert.ok(html.includes(de ? 'Seed-Kontextbeziehungen' : 'Seed Context Relationships'));
        assert.ok(html.includes('<td>40%</td><td>80%</td>'));
        assert.ok(html.includes('<td>40%</td><td>2</td>'));
        assert.equal(edges.at(-1).includedBecause, 'Document · Use it');
        assert.ok(html.includes(edges.at(-1).includedBecause));
    });
}

test('graph, layers and table distinguish missing scores, measured zero and typed fallback without altering source data', () => {
    const {elements, element, captured, render} = analysisArchitectureFixture();
    elements.impactGraphView = element();
    const assessment = Object.freeze({rawScore:75, effectiveRelevance:43.5});
    const typed = Object.freeze({nodeCode:'A', taxonomySheet:'BP', origin:'REQUIREMENT_EVIDENCE', scoreDetail:assessment});
    const view = {includedElements:[
        typed, {...typed, nodeCode:'B', relevance:0}, {nodeCode:'C', relevance:null}, {nodeCode:'D', relevance:'0'},
        {...typed, nodeCode:'E', origin:'FRAGMENT_PROPOSAL', relevance:0.8}, null, {nodeCode:''}
    ], includedRelationships:[
        {sourceCode:'A', targetCode:'C', relationType:'USES', relationCategory:'trace', presenceReason:'Saved reason'},
        {sourceCode:'B', targetCode:'D', relationType:'READS', relationCategory:'impact', propagatedRelevance:0},
        null
    ]};
    render(view);
    const {nodes, edges} = captured.at(-1);
    assert.deepEqual(Array.from(nodes, node => node.relevance), [0.435, 0, null, null, null]);
    assert.deepEqual(Array.from(nodes, node => node.relevanceUnrecorded), [false, false, true, true, true]);
    assert.deepEqual(Array.from(edges, edge => edge.relevanceUnrecorded), [true, false]);
    assert.equal(edges[0].includedBecause, 'Saved reason');
    assert.equal(typed.relevance, undefined);
    const html = elements.architectureViewContent.innerHTML;
    assert.match(html, /class="impact-badge">43\.5%<\/span>/);
    assert.match(html, /class="impact-badge">0%<\/span>/);
    assert.equal((html.match(/<td>43\.5%<\/td><td>75<\/td>/g) || []).length, 2, 'the scoped table retains both typed assessments');
    assert.match(html, /<td>USES<\/td><td>graph\.evidence\.notRecorded<\/td>/);
    assert.match(html, /<td>READS<\/td><td>0%<\/td>/);
    assert.doesNotMatch(html, /NaN|—%|undefined/);
});

test('an empty analysis architecture keeps the review action and restores diagram controls for a populated result', () => {
    const {elements, render} = analysisArchitectureFixture();
    const {architectureViewContent: content, architectureNextStepsAction: review,
        architectureViewHeader: header, architectureOverviewNavigation: navigation} = elements;
    const emptyView = {includedElements: [], includedRelationships: [], notes: ['Original note'], activeRules: ['filter'],
        viewTitle: 'View'};
    for (const [status, reason] of Object.entries({PARTIAL: 'partial', CANCELLED: 'cancelled', ERROR: 'failed',
        IN_PROGRESS: 'running', COMPLETE: 'assessments'})) {
        render({...emptyView, analysisStatus: status});
        assert.ok(content.innerHTML.includes('impactmap.empty.' + reason));
        assert.ok(content.innerHTML.includes('impactmap.empty.counts'));
        assert.match(content.innerHTML, /<details[^>]*><summary>impactmap.empty.notes<\/summary><div>Original note<\/div><\/details>/);
        assert.doesNotMatch(content.innerHTML, /archview-legend|impact-graph-toggle/);
        assert.equal(review.parentElement, content);
        assert.equal(navigation.hidden, true);
        assert.equal(header.classes.has('d-none'), true);
    }

    render({...emptyView, includedElements: [{nodeCode: 'BP-1000', title: 'Portal', taxonomySheet: 'BP'}],
        notes: ['Requirement-scoped relation proposals; not accepted into the active architecture. Confidence has not been calibrated.', 'Original note']});
    assert.ok(content.innerHTML.includes('archview-legend'));
    assert.ok(content.innerHTML.includes('impactmap.note.proposals'));
    assert.ok(content.innerHTML.includes('Original note'));
    assert.equal(header.classes.has('d-none'), false);
    assert.equal(review.parentElement, navigation);
    assert.equal(navigation.hidden, false);
    render(null);
    assert.equal(elements.architectureViewPanel.style.display, 'none');
    assert.equal(elements.architecturePlaceholder.style.display, '');
});

test('live architecture relationship table and impact map use the saved candidate policy', () => {
    const {elements, element, captured, render} = analysisArchitectureFixture();
    elements.impactGraphView = element();
    for (const [policy, value, expected] of [['candidate-review-v1', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v2/source-passages-v1', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v3/source-duties-v2', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v4/source-duties-v3', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v5/source-ranked-targets-v1', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v6/bounded-single-target-v1', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v7/adjacent-source-targets-v1', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v7/adjacent-source-targets-v1/complete-prepared-routes-grounded-pairs-v5', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v7/adjacent-source-targets-v1/complete-prepared-routes-shared-passage-v6', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v8/operational-design-v1', 0, 'graph.evidence.notRecorded'],
        ['candidate-review-v9/decision-polarity-v1', 0, 'graph.evidence.notRecorded'],
        ['hierarchical', 0, '0%'], ['hierarchical', 0.48, '48%']]) {
        const view = {includedElements: [{nodeCode:'A', title:'Saved A', taxonomySheet:'CP',relevance:value},
                {nodeCode:'B', title:'Saved B', taxonomySheet:'CR'}], relationSearchReport:{policy},
            includedRelationships:[{sourceCode:'A', targetCode:'B', relationType:'CONSUMES',
                origin:'LLM_SUPPORTED', relationCategory:'impact', propagatedRelevance:value}]};
        render(view);
        assert.ok(elements.architectureViewContent.innerHTML.includes('<td>CONSUMES</td><td>' + expected + '</td>'));
        assert.equal(captured.at(-1).edges[0].relevanceUnrecorded, policy !== 'hierarchical');
        assert.equal(captured.at(-1).nodes[0].relevanceUnrecorded, policy !== 'hierarchical');
        assert.ok(elements.architectureViewContent.innerHTML.includes('class="impact-badge">' + expected + '</span>'));
    }
});


test('current export and restored rendering keep top-level candidate availability attached to its own working view', async () => {
    const window = {};
    vm.runInNewContext(readFileSync(path.resolve(__dirname, '../../main/resources/static/js/portfolio/candidate-review-evidence.js'), 'utf8'), {window});
    const {workingView} = window.TaxonomyCandidateEvidence;
    const original = {includedElements:[{nodeCode:'A', relevance:0}], includedRelationships:[]};
    for (const evidence of [{candidateCohortSize:0}, {relationSearchReport:{policy:'candidate-review-v2/source-passages-v1'}}]) {
        const view = workingView({...evidence, architectureView:original});
        assert.equal(view.candidateReview, true);
        assert.equal(original.candidateReview, undefined);
        const f = fixture(JSON.parse(JSON.stringify(view)));
        const work = f.run();
        await Promise.resolve();
        assert.equal(JSON.parse(f.requests[0].options.body).candidateReview, true);
        f.resolve(binaryResponse());
        assert.equal(await work,true);
    }
    assert.equal(workingView({architectureView:original}), original);
});

function pngFixture(width, height, canvas) {
    const f = fixture();
    const revoked = [];
    f.context.URL.revokeObjectURL = url => revoked.push(url);
    f.context.TextEncoder = TextEncoder;
    f.context.DOMParser = class {
        parseFromString() {
            return {documentElement: {localName: 'svg', getAttribute: name => String({width, height}[name])},
                querySelector: () => null};
        }
    };
    f.context.Image = class {set src(value) { queueMicrotask(() => this.onload()); }};
    f.document.createElement = tag => tag === 'canvas' ? canvas : f.element(tag);
    f.resolve({ok: true, redirected: false, headers: {get: () => 'image/svg+xml'},
        text: async () => '<svg xmlns="http://www.w3.org/2000/svg"/>'});
    return {...f, revoked};
}

test('oversized PNG requests fail before allocating an image or canvas, and re-enable the export buttons', async () => {
    for (const [width, height, scale] of [[4096, 4097, 1], [800, 20000, 1], [1500, 800, 4], [150, 100, -1], [0, 100, 1]]) {
        const f = pngFixture(width, height);
        f.document.documentElement.lang = 'de';
        assert.equal(await f.api.exportPng(null, scale), false);
        assert.equal(f.downloads.length, 0, 'must reject before allocating a temporary SVG object URL');
        assert.match(f.alerts[0], /geringere Auflösung.*SVG/);
        assert.equal(f.elements.get('exportPng').disabled, false);
    }
});

test('missing canvas context is recoverable and releases the temporary SVG URL', async () => {
    const f = pngFixture(400, 200, {getContext() {return null;}});
    assert.equal(await f.api.exportPng(), false);
    assert.deepEqual(f.revoked, ['blob:test']);
    assert.match(f.alerts[0], /PNG conversion failed.*SVG/);
    assert.equal(f.elements.get('exportSvg').disabled, false);
});

test('PNG keeps the requested resolution and UTF-8 companion note', async () => {
    const canvas = {
        getContext: () => ({fillRect() {}, scale() {}, drawImage() {}}),
        toBlob(done) {
            done(new Blob([Buffer.from('89504e470d0a1a0a0000000049454e44ae426082', 'hex')], {type: 'image/png'}));
        }
    };
    const f = pngFixture(400.25, 200.25, canvas);
    assert.equal(await f.api.exportPng(null, 2), true);
    assert.deepEqual([canvas.width, canvas.height], [801, 401]);
    assert.deepEqual(f.revoked, ['blob:test']);
    assert.equal(f.downloads[1].type, 'image/png');
    assert.match(await f.downloads[1].text(), /iTXtDescription.*Raster view.*XLSX/);
});
