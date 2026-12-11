import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const sourceRoot = '../../taxonomy-app/src/main/resources/static/js/';
const utilsSource = readFileSync(new URL(sourceRoot + 'shared/taxonomy-utils.js', import.meta.url), 'utf8');
const onboardingSource = readFileSync(new URL(sourceRoot + 'shared/taxonomy-onboarding.js', import.meta.url), 'utf8');
const candidateEvidenceSource = readFileSync(new URL(sourceRoot + 'portfolio/candidate-review-evidence.js', import.meta.url), 'utf8');

function freeze(value) {
    if (value && typeof value === 'object') {
        Object.values(value).forEach(freeze);
        Object.freeze(value);
    }
    return value;
}

function catalogue() {
    return [{ code: 'BP', name: 'Business Processes', taxonomyContainer: true,
        taxonomyRoot: 'BP', level: 0, children: [
            { code: 'BP-1000', name: 'Business Processes', taxonomyRoot: 'BP', level: 1,
                parentCode: 'BP', children: [] }
        ] }];
}

// Use the real classifier and onboarding workflow. Browse/scoring are bounded
// navigation interfaces here; their rendering, lazy expansion and score updates
// are exercised with the real modules in subtaxonomy-container-browse.test.mjs.
function harness({ data = catalogue(), scores = {}, legacyRolePending = false } = {}) {
    const document = { readyState: 'loading', activeElement: null, addEventListener() {} };
    function element(tag = 'div') {
        const attributes = new Map();
        const node = { tagName: tag.toUpperCase(), dataset: {}, className: '', value: '', parentElement: null,
            textContent: '', disabled: false, scrolled: false,
            setAttribute(name, value) { attributes.set(name, String(value)); },
            getAttribute(name) { return attributes.get(name) ?? null; },
            removeAttribute(name) { attributes.delete(name); },
            focus() { document.activeElement = this; },
            scrollIntoView() { this.scrolled = true; },
            querySelector() { return null; },
            querySelectorAll() { return []; },
            closest(selector) {
                if (selector === '[role="tree"]' && this.getAttribute('role') === 'tree') return this;
                return this.parentElement?.closest(selector) || null;
            }
        };
        Object.defineProperty(node, 'tabIndex', {
            get() { return attributes.has('tabindex') ? Number(attributes.get('tabindex')) : (tag === 'button' ? 0 : -1); },
            set(value) { attributes.set('tabindex', String(value)); }
        });
        node.classList = {
            contains: name => node.className.split(/\s+/).includes(name),
            toggle(name, force) {
                const classes = new Set(node.className.split(/\s+/).filter(Boolean));
                if (force === undefined ? !classes.has(name) : force) classes.add(name);
                else classes.delete(name);
                node.className = [...classes].join(' ');
            }
        };
        return node;
    }
    const elements = {};
    for (const id of ['businessText', 'analyzeBtn', 'analyzeSpinner', 'statusArea', 'taskNextAction',
        'taskGuidance', 'taskStageDescribe', 'taskStageAnalyze', 'taskStageReview', 'taskStageContinue',
        'exportDecisionReportDocx', 'relationSearchReportPanel']) {
        elements[id] = element(id === 'taskNextAction' ? 'button' : 'div');
    }
    elements.businessText.value = 'A deterministic requirement';
    elements.analyzeSpinner.className = 'd-none';
    document.getElementById = id => elements[id] || null;

    const rows = new Map(), groups = new Map();
    document.querySelector = selector => {
        const code = selector.match(/^#taxonomyTree \.tax-node\[data-code="([^"]+)"\]$/)?.[1];
        return rows.get(code) || null;
    };
    document.querySelectorAll = selector => selector === '#taxonomyTree [role="treeitem"][tabindex="0"]'
        ? [...rows.values()].filter(node => node.tabIndex === 0) : [];
    const state = { taxonomyData: freeze(data), currentScores: freeze(scores),
        currentRawScores: freeze({ ...scores }) };
    const i18n = { t: (key, score) => key === 'browse.container.relevance'
        ? 'Area relevance: ' + score + '%' : key };
    const window = { TaxonomyState: state };
    const context = vm.createContext({ window, document, TaxonomyI18n: i18n,
        CSS: { escape: value => value } });
    vm.runInContext(utilsSource, context, { filename: 'taxonomy-utils.js' });
    vm.runInContext(candidateEvidenceSource, context, { filename: 'candidate-review-evidence.js' });

    function treeWidget() {
        const tree = element();
        tree.setAttribute('role', 'tree');
        tree.rows = [];
        tree.querySelectorAll = selector => selector === '[role="treeitem"][tabindex="0"]'
            ? tree.rows.filter(node => node.tabIndex === 0) : [];
        return tree;
    }
    elements.taxonomyTree = treeWidget();
    if (legacyRolePending) elements.taxonomyTree.removeAttribute('role');

    function render(nodes, owner = elements.taxonomyTree) {
        for (const node of nodes) {
            let descendantOwner = owner;
            if (window.TaxonomyUtils.isTaxonomyContainer(node)) {
                const group = element('section'), heading = element('h3');
                group.dataset.taxonomyContainer = node.code;
                heading.textContent = node.code + ' ' + node.name;
                const toggle = node.children?.length ? element('button') : null;
                if (toggle) toggle.setAttribute('aria-expanded', 'false');
                group.querySelector = selector => selector === '.tax-container-toggle' ? toggle
                    : selector === '.tax-container-heading' ? heading : null;
                groups.set(node.code, group);
                descendantOwner = treeWidget();
            } else {
                const row = element('div');
                row.className = 'tax-node-header'; row.dataset.code = node.code;
                row.setAttribute('role', 'treeitem'); row.parentElement = owner;
                row.tabIndex = owner.rows.length ? -1 : 0;
                owner.rows.push(row);
                rows.set(node.code, row);
            }
            render(node.children || [], descendantOwner);
        }
    }
    render(data);
    const viewChanges = [], expanded = [];
    window.TaxonomyBrowse = {
        switchView(view) { viewChanges.push(view); },
        findRenderedNode(code) {
            const header = rows.get(code);
            return header ? { querySelector: selector => selector === ':scope > .tax-node-header[role="treeitem"]' ? header : null }
                : groups.get(code) || null;
        }
    };
    window.TaxonomyScoring = {
        expandNodeByCode(code) {
            expanded.push(code);
            groups.get(code)?.querySelector('.tax-container-toggle')?.setAttribute('aria-expanded', 'true');
        }
    };
    // Expose the real private selection/action only in the test realm. No
    // production test hook or replacement selection logic is used.
    vm.runInContext(onboardingSource.replace('window.TaxonomyOnboarding = {',
        'window.TaxonomyOnboarding = { strongestForTest: strongestKnownMatch, actForTest: performNextAction,'),
    context, { filename: 'taxonomy-onboarding.js' });
    const api = window.TaxonomyOnboarding;
    return { window, document, state, elements, rows, groups, viewChanges, expanded,
        strongest: () => api.strongestForTest(state.currentScores),
        sync: () => api.syncTaskProgress(),
        review() { api.syncTaskProgress(); api.actForTest(); }
    };
}

test('Review results selects and focuses the strongest original entry below a higher-scored area', () => {
    const h = harness({ scores: { BP: 91, 'BP-1000': 64 } });
    const before = JSON.stringify(h.state);
    h.review();
    assert.deepEqual(h.expanded, ['BP-1000']);
    assert.equal(h.strongest()?.code, 'BP-1000');
    assert.ok(h.document.activeElement === h.rows.get('BP-1000'));
    assert.equal(h.rows.get('BP-1000').scrolled, true);
    assert.equal(h.elements.taskNextAction.dataset.action, 'open-architecture');
    assert.deepEqual(h.viewChanges, ['list']);
    assert.equal(JSON.stringify(h.state), before, 'navigation preserves source, scores and raw evidence');
});

test('explicit original top-level nodes remain eligible even when legacy metadata resembles a container', () => {
    const data = catalogue(); data[0].taxonomyContainer = false;
    const h = harness({ data, scores: { BP: 91, 'BP-1000': 64 } });
    h.review();
    assert.equal(h.strongest()?.code, 'BP');
    assert.deepEqual(h.expanded, ['BP']);
    assert.ok(h.document.activeElement === h.rows.get('BP'));
    assert.equal(h.rows.get('BP-1000').tabIndex, -1, 'the actual result remains the sole roving tree target');
    assert.equal(h.elements.taskNextAction.dataset.action, 'open-architecture');
});

test('review moves the tab stop within the selected area without clearing another catalogue tree', () => {
    const data = catalogue();
    data[0].children[0].children.push({ code: 'BP-1327', name: 'Enable', taxonomyRoot: 'BP',
        level: 2, parentCode: 'BP-1000', children: [] });
    data.push({ code: 'BR', name: 'Business Roles', taxonomyContainer: true, taxonomyRoot: 'BR',
        level: 0, children: [{ code: 'BR-1000', name: 'Business Roles', taxonomyRoot: 'BR',
            level: 1, parentCode: 'BR', children: [] }] });
    const h = harness({ data, scores: { 'BP-1327': 91, 'BR-1000': 64 } });
    assert.equal(h.rows.get('BP-1000').tabIndex, 0);
    assert.equal(h.rows.get('BP-1327').tabIndex, -1);
    assert.equal(h.rows.get('BR-1000').tabIndex, 0);
    h.review();
    assert.equal(h.rows.get('BP-1000').tabIndex, -1);
    assert.equal(h.rows.get('BP-1327').tabIndex, 0);
    assert.equal(h.rows.get('BR-1000').tabIndex, 0,
        'another area must retain its tab stop without a later focusin repair');
    assert.ok(h.document.activeElement === h.rows.get('BP-1327'));
});

test('review retains a single tab stop when legacy rows render before the tree role observer', () => {
    const data = catalogue(); data[0].taxonomyContainer = false;
    const h = harness({ data, scores: { 'BP-1000': 91 }, legacyRolePending: true });
    h.review();
    assert.equal(h.rows.get('BP').tabIndex, -1);
    assert.equal(h.rows.get('BP-1000').tabIndex, 0);
    assert.ok(h.document.activeElement === h.rows.get('BP-1000'));
});

test('a zero original assessment stays reviewable without inheriting positive area relevance', () => {
    const h = harness({ scores: { BP: 91, 'BP-1000': 0 } });
    h.sync();
    assert.equal(h.elements.taskNextAction.textContent, 'analysis.task.next.assessments');
    assert.equal(h.elements.taskGuidance.textContent, 'analysis.task.review.noMatch');
    h.review();
    assert.ok(h.document.activeElement === h.rows.get('BP-1000'));
    assert.deepEqual(h.expanded, ['BP-1000']);
    assert.equal(h.strongest()?.score, 0);
});

test('area-only assessments open the existing heading without claiming a catalogue match', () => {
    const h = harness({ scores: { BP: 91 } });
    const before = JSON.stringify(h.state);
    h.sync();
    assert.equal(h.strongest(), null);
    assert.equal(h.elements.taskNextAction.textContent, 'analysis.task.next.assessments');
    assert.notEqual(h.elements.taskGuidance.textContent, 'analysis.task.stage.review.description');
    h.review();
    const group = h.groups.get('BP'), toggle = group.querySelector('.tax-container-toggle');
    assert.ok(h.document.activeElement === toggle, 'review focuses the existing native area control');
    assert.equal(toggle.getAttribute('aria-expanded'), 'true');
    assert.equal(toggle.getAttribute('tabindex'), null, 'native button keeps its ordinary keyboard behavior');
    assert.equal(group.getAttribute('tabindex'), null);
    assert.equal(group.getAttribute('aria-expanded'), null);
    assert.equal(h.elements.taskNextAction.dataset.action, 'open-architecture');
    assert.equal(JSON.stringify(h.state), before);
});

test('a scored empty legacy container remains reviewable through its existing heading', () => {
    const data = catalogue(); delete data[0].taxonomyContainer; data[0].children = [];
    const h = harness({ data, scores: { BP: 0 } });
    h.review();
    const heading = h.groups.get('BP').querySelector('.tax-container-heading');
    assert.ok(h.document.activeElement === heading);
    assert.equal(heading.getAttribute('tabindex'), '-1', 'empty-area heading is a programmatic focus target');
    assert.equal(heading.scrolled, true);
    assert.equal(h.strongest(), null);
    assert.equal(h.elements.taskNextAction.dataset.action, 'open-architecture');
});

test('unknown score codes still show the existing unavailable state without a fabricated destination', () => {
    const h = harness({ scores: { UNKNOWN: 100 } });
    h.review();
    assert.equal(h.strongest(), null);
    assert.deepEqual(h.expanded, []);
    assert.equal(h.document.activeElement, null);
    assert.equal(h.elements.taskGuidance.textContent, 'analysis.task.review.unavailable');
    assert.equal(h.elements.taskGuidance.getAttribute('role'), 'status');
    assert.equal(h.elements.taskNextAction.dataset.action, 'review-results');
});

test('task offers a first run after unrelated workspace errors and a retry after an actual analysis failure', () => {
    const h = harness();
    h.elements.statusArea.textContent = 'Der Arbeitsbereich ist nicht verfügbar (503).';
    h.sync();
    assert.equal(h.elements.taskNextAction.textContent, 'analysis.task.next.run');
    h.state.lastAnalysisStatus = 'ERROR';
    h.elements.statusArea.textContent = '';
    h.sync();
    assert.equal(h.elements.taskStageAnalyze.dataset.state, 'error');
    assert.equal(h.elements.taskNextAction.textContent, 'analysis.task.next.retry');
});

test('a disabled analysis command during workspace startup is distinct from an active run', () => {
    const h = harness();
    h.elements.analyzeBtn.disabled = true;
    h.sync();
    assert.equal(h.elements.taskNextAction.disabled, true);
    assert.equal(h.elements.taskNextAction.textContent, 'analysis.task.next.unavailable');
    h.elements.analyzeSpinner.className = '';
    h.sync();
    assert.equal(h.elements.taskNextAction.textContent, 'analysis.task.next.running');
    h.elements.analyzeBtn.disabled = false;
    h.elements.analyzeSpinner.className = 'd-none';
    h.sync();
    assert.equal(h.elements.taskNextAction.disabled, false);
    assert.equal(h.elements.taskNextAction.textContent, 'analysis.task.next.run');
});

function candidateReview(h) {
    h.state.currentCandidateCohortSize = 2;
    h.state.lastAnalysisStatus = 'SUCCESS';
    h.state.currentRelationSearchReport = {policy:'candidate-review-v9/decision-polarity-v1',sources:[
        {node:{id:'BP-1000',name:'Business Processes'},contributions:[],question:'Which record must be archived?'}
    ]};
    h.elements.relationSearchReportPanel.hidden = false;
    h.elements.relationSearchReportPanel.textContent = 'BP-1000: Which record must be archived?';
    const details = { open: false };
    h.elements.relationSearchReportPanel.querySelector = selector => selector === 'details.relation-search-report' ? details : null;
    return details;
}

for (const status of ['SUCCESS', 'PARTIAL']) {
    test(`${status} qualitative candidate evidence advances to review without scores and opens its recorded assessment`, () => {
        const h = harness(); const details = candidateReview(h); h.state.lastAnalysisStatus = status;
        const before = JSON.stringify(h.state);
        h.sync();
        assert.equal(h.elements.taskStageReview.dataset.state,'current');
        assert.equal(h.elements.taskNextAction.dataset.action,'review-results');
        assert.equal(h.elements.taskNextAction.textContent,'analysis.task.next.assessments');
        assert.equal(h.elements.exportDecisionReportDocx.classList.contains('d-none'),false);
        assert.equal(details.open,false,'The evidence report starts collapsed');
        h.review();
        assert.equal(details.open,true,'Review reveals the recorded evidence before acknowledging it');
        assert.equal(h.document.activeElement,h.elements.relationSearchReportPanel);
        assert.equal(h.elements.relationSearchReportPanel.scrolled,true);
        assert.equal(h.elements.taskNextAction.dataset.action,'open-architecture');
        assert.deepEqual(h.expanded,[],'A qualitative assessment does not invent a scored catalogue destination');
        assert.equal(JSON.stringify(h.state),before,'Review navigation preserves the exact source evidence');
    });
}

test('candidate admission alone is not a reviewed result and a missing report cannot be acknowledged',()=>{
    const h=harness(); candidateReview(h);
    h.state.currentRelationSearchReport.sources=[];
    h.sync();
    assert.equal(h.elements.taskNextAction.dataset.action,'analyze');
    assert.equal(h.elements.exportDecisionReportDocx.classList.contains('d-none'),true);
    candidateReview(h);
    h.elements.relationSearchReportPanel.hidden=true;
    h.review();
    assert.equal(h.elements.taskNextAction.dataset.action,'review-results');
    assert.equal(h.elements.taskGuidance.textContent,'analysis.task.review.unavailable');
    assert.equal(h.document.activeElement,null);
});

test('a cleared canonical candidate report cannot revive assessments from an older architecture view',()=>{
    const h=harness(); candidateReview(h);
    h.state.currentArchView={candidateReview:true,relationSearchReport:h.state.currentRelationSearchReport};
    h.state.currentRelationSearchReport=null;
    h.sync();
    assert.equal(h.elements.taskNextAction.dataset.action,'analyze');
    assert.equal(h.elements.exportDecisionReportDocx.classList.contains('d-none'),true);
    delete h.state.currentRelationSearchReport;
    h.sync();
    assert.equal(h.elements.taskNextAction.dataset.action,'review-results','Only legacy records without the canonical field may fall back');
});

for(const retained of [false,true])test(`an unconfirmed targeted start offers status review without another start, retained=${retained}`,()=>{
    const h=harness();
    if(retained){candidateReview(h);h.state.lastAnalysisStatus='PARTIAL';}
    else h.state.lastAnalysisStatus='IN_PROGRESS';
    h.state.recoveryContext={id:'same-continuation',rejectionStatus:503,observationStatus:404,syncState:'UNAVAILABLE'};
    const before=JSON.stringify(h.state);
    let opened=0,started=0;
    h.elements.analyzeBtn.click=()=>started++;
    h.window.TaxonomyAnalysisRecovery={isManaged:()=>true,isStatusKnown:()=>false,
        isAdmissionRejected:()=>false,open:()=>opened++};
    h.sync();
    assert.equal(h.elements.taskNextAction.dataset.action,'check-analysis-status');
    assert.equal(h.elements.taskNextAction.disabled,false);
    assert.equal(h.elements.taskNextAction.textContent,'analysis.task.next.checkStatus');
    assert.equal(h.elements.taskGuidance.textContent,'analysis.task.status.unconfirmed');
    assert.equal(h.elements.taskGuidance.className.includes('visually-hidden'),false);
    h.review();
    assert.equal(opened,1,'Use the existing same-continuation recovery surface');
    assert.equal(started,0,'Checking an uncertain admission never resubmits analysis');
    assert.equal(JSON.stringify(h.state),before,'Already accepted partial evidence remains intact');
    if(retained)assert.equal(h.elements.relationSearchReportPanel.hidden,false);
});

test('a definitive admission rejection keeps the existing error task instead of an unknown outcome',()=>{
    const h=harness();h.state.lastAnalysisStatus='IN_PROGRESS';
    h.window.TaxonomyAnalysisRecovery={isManaged:()=>true,isStatusKnown:()=>false,isAdmissionRejected:()=>true};
    h.sync();
    assert.equal(h.elements.taskStageAnalyze.dataset.state,'error');
    assert.equal(h.elements.taskNextAction.dataset.action,'analyze');
    assert.equal(h.elements.taskNextAction.textContent,'analysis.task.next.retry');
});

test('an unconfirmed operation outside the current source cannot take over task guidance',()=>{
    const h=harness();
    h.window.TaxonomyAnalysisRecovery={isManaged:()=>false,isStatusKnown:()=>false,isAdmissionRejected:()=>false};
    h.sync();
    assert.equal(h.elements.taskNextAction.dataset.action,'analyze');
    assert.equal(h.elements.taskNextAction.textContent,'analysis.task.next.run');
});

for(const blocked of ['stale','running','failed'])test(`retained candidate evidence does not bypass a ${blocked} task state`,()=>{
    const h=harness(); candidateReview(h);
    if(blocked==='stale')h.elements.businessText.className='stale-results';
    if(blocked==='running')h.elements.analyzeSpinner.className='';
    if(blocked==='failed')h.state.lastAnalysisStatus='ERROR';
    h.sync();
    assert.equal(h.elements.taskStageAnalyze.dataset.state,blocked==='failed'?'error':'current');
    assert.notEqual(h.elements.taskNextAction.dataset.action,'review-results');
    assert.equal(h.elements.exportDecisionReportDocx.classList.contains('d-none'),true);
});
