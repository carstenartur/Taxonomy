import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';

const resources = '../../taxonomy-app/src/main/resources/static/js/';
const [sharedSource, snapshotSource, workflowSource, i18nSource] = await Promise.all([
    readFile(new URL(resources + 'shared/architecture-diagram.js', import.meta.url), 'utf8'),
    readFile(new URL(resources + 'architecture-workbench.js', import.meta.url), 'utf8'),
    readFile(new URL(resources + 'shared/architecture-workflow.js', import.meta.url), 'utf8'),
    readFile(new URL(resources + 'taxonomy-i18n.js', import.meta.url), 'utf8')
]);
const context = vm.createContext({
    window: { TaxonomyI18n: { t: (key, ...values) => [key, ...values].join(':') } },
    document: { getElementById: () => null }
});
vm.runInContext(sharedSource, context);
vm.runInContext(snapshotSource, context);
const shared = context.window.TaxonomyArchitectureDiagram;
const snapshot = context.window.TaxonomyArchitectureSnapshot;

function node(id, overrides = {}) {
    return { id, label: id, type: 'Capabilities', layer: 0,
        x: 100, y: 100, width: 230, height: 86, relevance: 0.85, anchor: false,
        ...overrides };
}

function projection(nodes, edges = []) {
    return { scene: { title: 'Evidence', width: 1000, height: 420, nodes, edges },
        elements: {}, relations: {} };
}

function visible(data, state) {
    const scene = snapshot.prepareScene(data);
    return { scene, model: shared.visibleModel(scene, { mode: 'overview', selectedNodeId: null,
        showContext: true, ...state }) };
}

test('fragment proposals in a frozen scene retain their conditions without claiming a score or confirmation', () => {
    const data = projection([node('A', {relevance: 0}), node('B', {relevance: 0})], [
        {sourceId: 'A', targetId: 'B', relationType: 'USES', relevance: 0,
            metadata: {origin: 'FRAGMENT_PROPOSAL', presenceReason: 'Check the tenant boundary.', derivationReason: 'Shared service.'}}
    ]);
    data.nodeEvidence = {A: {origin: 'FRAGMENT_PROPOSAL', rationale: 'Check the service role.'}};
    const before = JSON.stringify(data);
    const scene = snapshot.prepareScene(data);
    const [proposal, recorded] = scene.nodes;
    assert.equal(proposal.meta, 'node.origin.fragment.proposal');
    assert.match(proposal.ariaLabel, /node\.origin\.fragment\.proposal/);
    assert.match(proposal.tooltip, /Check the service role/);
    assert.equal(proposal.score, 'workbench.ui.unrecorded');
    assert.equal(recorded.score, '0%');
    const [edge] = scene.edges;
    assert.equal(edge.label, 'USES ?');
    assert.match(edge.ariaLabel, /relation\.origin\.fragment\.proposal/);
    assert.match(edge.tooltip, /Check the tenant boundary\.\nShared service\./);
    assert.equal(edge.score, 'workbench.ui.unrecorded');
    assert.equal(JSON.stringify(data), before);
});

for (const [locale, title] of [['de-DE', 'Authentisierungsdienste'], ['en', 'Authentication Services']]) {
    test(locale + ' fragment cards, inspector titles and search use one localized catalogue name', () => {
        const catalogueTerm = {nameDe: 'Authentisierungsdienste', nameEn: 'Authentication Services'};
        const label = 'Fragment proposal · Authentication Services';
        const data = projection([node('CR-1006', {label, catalogueTerm}), node('legacy', {label}), node('manual', {label, catalogueTerm})]);
        data.nodeEvidence = {'CR-1006': {origin: 'FRAGMENT_PROPOSAL'}, legacy: {origin: 'FRAGMENT_PROPOSAL'}};
        const sandbox = vm.createContext({window: {TaxonomyArchitectureDiagram: shared,
            TaxonomyI18n: {t: context.window.TaxonomyI18n.t, getLocale: () => locale}}, document: context.document});
        vm.runInContext(snapshotSource, sandbox);
        const [card, legacy, manual] = sandbox.window.TaxonomyArchitectureSnapshot.prepareScene(data).nodes;
        assert.equal(card.label, title);
        assert.equal(card.titleLines.join(' '), title);
        assert.equal(card.meta, 'node.origin.fragment.proposal');
        for (const value of [card.searchText, card.ariaLabel, card.tooltip]) {
            assert.ok(value.includes(title), value);
            assert.doesNotMatch(value, /Fragment proposal ·|Bausteinvorschlag ·/);
        }
        assert.equal(legacy.label, catalogueTerm.nameEn);
        assert.equal(manual.label, label);
        assert.equal(data.scene.nodes[0].label, label);
    });
}

test('fragment inspector binds both exact UTF-16 passages and the prepared hypothesis to their directed edge', () => {
    const original = '📨 <Desk> → Mail';
    const hypothesis = {id: 'H-1', preparationId: 'P-2', catalogueRevision: 'R-3',
        sourceCode: 'A', targetCode: 'B', relationType: 'USES', rationale: 'Dienst', conditions: ['Mandant prüfen', 'Vertrag prüfen'],
        english: {rationale: 'Shared service', conditions: ['Check tenant', 'Check contract']}};
    const fragmentProposal = {fragmentId: 'workplace', version: 'v6', role: 'reader', targetRole: 'sender',
        evidence: {start: 2, end: 9, exactText: ' <Desk>'}, targetEvidence: {start: 12, end: 16, exactText: 'Mail'}, hypothesis};
    const edge = {sourceId: 'A', targetId: 'B', relationType: 'USES', metadata: {origin: 'FRAGMENT_PROPOSAL', fragmentProposal}};
    const sandbox = vm.createContext({window: {TaxonomyContentLanguage: {preparedText: h => h.english}},
        document: {getElementById: () => null}});
    vm.runInContext(snapshotSource.replace('window.TaxonomyArchitectureSnapshot=', 'window.rows = fragmentEvidenceRows; window.TaxonomyArchitectureSnapshot='), sandbox);
    const rows = (value, text = original) => Array.from(sandbox.window.rows(value, text, context.window.TaxonomyI18n.t), pair => Array.from(pair));
    assert.deepEqual(rows(edge), [
        ['analysis.preview.reason.fragmentRole', 'workplace · v6'],
        ['workbench.ui.detail.sourceQuote · reader [2, 9)', ' <Desk>'],
        ['workbench.ui.detail.targetQuote · sender [12, 16)', 'Mail'],
        ['workbench.ui.detail.catalogueHypothesis', 'H-1'],
        ['workbench.ui.detail.preparation', 'P-2 · analysis.preview.revision:R-3'],
        ['workbench.ui.detail.reason', 'Shared service'],
        ['workbench.ui.detail.catalogueCondition', 'Check tenant'],
        ['workbench.ui.detail.catalogueCondition', 'Check contract']
    ]);
    assert.deepEqual(rows(edge, original.replace('Mail', 'News')), []);
    assert.deepEqual(rows({...edge, sourceId: 'B', targetId: 'A'}), []);
    assert.deepEqual(rows({...edge, metadata: {...edge.metadata, origin: 'LLM_SUPPORTED'}}), []);
    assert.deepEqual(rows({...edge, metadata: {origin: 'FRAGMENT_PROPOSAL'}}), []);
});

test('conditional node details preserve their quoted role and condition independently of an action', () => {
    const data = projection([node('reader'), node('isolated')]);
    data.elements.reader = { mappingOrigin: 'PROPAGATED', presenceReason: 'Historical flattened summary.',
        actionEvidence: 'Recorded acceptance log.' };
    data.nodeEvidence = {reader: { origin: 'CONDITIONAL_CONTRIBUTION', rationale: 'Authored reason.',
        contributions: [{ text: 'Read the record', quote: 'An editor can read the original.',
            condition: 'After approval', actor: 'An editor' }]}};
    const scene = snapshot.prepareScene(data);
    assert.match(scene.nodes[0].meta, /workbench.ui.conditionalProposal/);
    assert.doesNotMatch(scene.nodes[0].meta + scene.nodes[1].meta, /workbench.ui.hop/);
    assert.match(scene.nodes[0].tooltip, /node.origin.conditional.contribution.*\nAuthored reason/);
    assert.doesNotMatch(scene.nodes[0].tooltip, /PROPAGATED|Historical flattened/);
    assert.match(scene.nodes[0].ariaLabel, /node.origin.conditional.contribution/);
    const sandbox = vm.createContext({window: {}, document: {getElementById: () => null}});
    vm.runInContext(snapshotSource.replace('window.TaxonomyArchitectureSnapshot=', 'window.rows = nodeEvidenceRows; window.TaxonomyArchitectureSnapshot='), sandbox);
    const rows = sandbox.window.rows(data.nodeEvidence.reader, data.elements.reader, key => key);
    assert.deepEqual(Array.from(rows, pair => Array.from(pair)), [
        ['workbench.ui.detail.reason', 'Authored reason.'], ['workbench.ui.detail.witness', '1'],
        ['workbench.ui.detail.sourceContribution', 'Read the record'], ['workbench.ui.detail.actor', 'An editor'],
        ['workbench.ui.detail.sourceCondition', 'After approval'],
        ['workbench.ui.detail.sourceQuote', 'An editor can read the original.'],
        ['workbench.ui.detail.actionEvidence', 'Recorded acceptance log.']
    ]);
    const legacy = sandbox.window.rows(undefined, data.elements.reader, key => key);
    assert.deepEqual(Array.from(legacy, pair => Array.from(pair)), [
        ['workbench.ui.detail.reason', 'Historical flattened summary.'],
        ['workbench.ui.detail.actionEvidence', 'Recorded acceptance log.']
    ]);
});

for (const [name, bounds, viewport] of [
    ['scenario overview on a phone', { x: -14, y: 4, width: 2516, height: 1220 }, { width: 320, height: 540 }],
    ['tall graph', { x: 20, y: -70, width: 900, height: 6000 }, { width: 1100, height: 600 }],
    ['compact focused graph', { x: 100, y: 40, width: 400, height: 260 }, { width: 1200, height: 900 }]
]) {
    test('shared Fit keeps every snapshot bound inside the viewport: ' + name, () => {
        const { x, y, scale } = shared.calculateFitTransform(bounds, viewport,
            { padding: 34, minimumScale: 0.001, maximumScale: 1.35, requireVisible: true });
        assert.ok(Number.isFinite(scale) && scale > 0 && scale <= 1.35);
        assert.ok(x + bounds.x * scale >= 33.99, 'left margin');
        assert.ok(y + bounds.y * scale >= 33.99, 'top margin');
        assert.ok(x + (bounds.x + bounds.width) * scale <= viewport.width - 33.99, 'right margin');
        assert.ok(y + (bounds.y + bounds.height) * scale <= viewport.height - 33.99, 'bottom margin');
        if (name !== 'compact focused graph') assert.ok(scale < 0.2, 'large scenes fit below the old 20% zoom floor');
    });
}

for (const viewport of [{ width: 0, height: 0 }, { width: 900, height: 0 }, { width: 0, height: 540 }]) {
    test('shared Fit waits for a measured snapshot viewport ' + viewport.width + 'x' + viewport.height, () => {
        const fit = shared.calculateFitTransform({ x: 105, y: 207, width: 2000, height: 700 }, viewport,
            { padding: 34, maximumScale: 1.35, requireVisible: true });
        assert.equal(fit, null, 'a hidden source must not commit a fallback viewport');
    });
}

test('evidence-only snapshots expose no anchor filter and keep every node in overview', () => {
    const { scene, model } = visible(projection([node('source'), node('target')],
        [{ sourceId: 'source', targetId: 'target', relationType: 'USES' }]));
    assert.equal(scene.hasAnchors, false, 'the adapter disables the empty anchor control');
    assert.deepEqual(Array.from(model.nodeIds), ['source', 'target']);
    assert.equal(model.edges.length, 1);
});

test('anchor-only snapshots hide context nodes and their incident edges', () => {
    const data = projection([node('anchor', { anchor: true }), node('context')],
        [{ sourceId: 'anchor', targetId: 'context', relationType: 'USES' }]);
    const hidden = visible(data, { showContext: false });
    assert.equal(hidden.scene.hasAnchors, true);
    assert.deepEqual(Array.from(hidden.model.nodeIds), ['anchor']);
    assert.equal(hidden.model.edges.length, 0);
    const restored = visible(data, { showContext: true });
    assert.deepEqual(Array.from(restored.model.nodeIds), ['anchor', 'context']);
    assert.equal(restored.model.edges.length, 1);
});

test('focused snapshots retain only the selected node and its immediate neighbors', () => {
    const data = projection([node('selected'), node('neighbor'), node('remote')], [
        { sourceId: 'selected', targetId: 'neighbor', relationType: 'USES' },
        { sourceId: 'neighbor', targetId: 'remote', relationType: 'USES' }
    ]);
    const { model } = visible(data, { mode: 'focus', selectedNodeId: 'selected' });
    assert.deepEqual(Array.from(model.nodeIds), ['selected', 'neighbor']);
    assert.equal(model.edges.length, 1);
});

for (const [relevance, expected] of [[0.00125, '0.125%'], [1e-12, '<0.000001%'], [0.85, '85%']]) {
    test('snapshot node presentation preserves relevance ' + relevance, () => {
        const scene = snapshot.prepareScene(projection([node('score', { relevance })]));
        assert.equal(scene.nodes[0].score, expected);
        assert.equal(scene.nodes[0].relevance, relevance, 'display formatting never rounds authoritative relevance');
    });
}

test('snapshot preparation preserves immutable source geometry and domain metadata', () => {
    const originalNode = Object.freeze(node('source', { anchor: true, presenceReason: 'direct evidence' }));
    const target = Object.freeze(node('target', { x: 500, layer: 1 }));
    const originalEdge = Object.freeze({ sourceId: 'source', targetId: 'target', relationType: 'USES',
        sourceX: 330, sourceY: 143, targetX: 500, targetY: 143, derivationReason: 'persisted' });
    const data = projection(Object.freeze([originalNode, target]), Object.freeze([originalEdge]));
    Object.freeze(data.scene);
    const scene = snapshot.prepareScene(data);
    const layout = snapshot.layoutScene(shared.visibleModel(scene, { showContext: true }));
    assert.notEqual(scene.nodes[0], originalNode);
    assert.equal(scene.nodes[0].presenceReason, 'direct evidence');
    assert.equal(scene.edges[0].derivationReason, 'persisted');
    assert.equal(originalEdge.id, undefined, 'generated edge IDs belong to the adapter copy');
    assert.equal(scene.edges[0].id, 'edge-0-source-target');
    assert.deepEqual(Array.from(layout.nodes, ({ id, x, y, width, height }) => ({ id, x, y, width, height })), [
        { id: 'source', x: 100, y: 100, width: 230, height: 86 },
        { id: 'target', x: 500, y: 100, width: 230, height: 86 }
    ]);
    assert.equal(layout.layers.length, 2);
    assert.equal(layout.layers[0].headerHeight, 34);
    assert.equal(layout.layers[0].count, 1);
    assert.match(layout.edges[0].path, /^M330,143 C/);
    assert.match(layout.edges[0].path, /500,143$/);
    assert.equal(layout.edges[0].sourceX, 330);
    assert.equal(layout.edges[0].targetX, 500);
});

function emptySnapshotWorkbench(prefix) {
    function element() {
        const classes = new Set();
        return {dataset: {}, addEventListener() {}, replaceChildren() {}, value: '', setAttribute() {},
            classList: {add: key => classes.add(key), remove: key => classes.delete(key), contains: key => classes.has(key)}};
    }
    const controls = new Map([['#architectureLayer', Object.assign(element(), {
        options: [{value: ''}],
        replaceChildren(...options) { this.options = options; }
    })]]);
    const root = element();
    root.querySelector = selector => {
        if (selector === '#architectureExportOptions') return null;
        if (!controls.has(selector)) controls.set(selector, element());
        return controls.get(selector);
    };
    const document = {addEventListener() {}, getElementById() {return null;}, querySelectorAll() {return [];},
        currentScript: {src: `https://example.test${prefix}/js/taxonomy-i18n.js`},
        documentElement: {lang: 'en'}, cookie: '', dispatchEvent() {}};
    const window = {location: new URL(`https://example.test${prefix}/architecture/workbench`),
        fetch: async () => ({ok: true, json: async () => ({})})};
    let response;
    const api = {load: async () => {throw response;}};
    const sandbox = vm.createContext({window, document, ArchitectureWorkbenchApi: api, AbortController, Error, URL, URLSearchParams,
        fetch: (...args) => window.fetch(...args), CustomEvent: class {}, console});
    vm.runInContext(i18nSource, sandbox);
    vm.runInContext(workflowSource, sandbox);
    vm.runInContext(snapshotSource, sandbox);
    const controller = window.TaxonomyArchitectureSnapshot.mount(root);
    return {root, async activate(source, status, body) {
        await window.TaxonomyI18n.ready();
        response = Object.assign(new Error('original diagnostic'), {status, responseBody: body});
        return controller.activate(source);
    }};
}

const emptySource = {kind: 'snapshot', projectId: '4', requirementId: '7', snapshotId: 'selected'};
const emptyDetail = {code: 'SNAPSHOT_ARCHITECTURE_EMPTY', projectId: 4, requirementId: 7, snapshotId: 'selected', snapshotStatus: 'PARTIAL'};

for (const [prefix, workspaceId, scopeKey] of [['', '', '__shared__'], ['/teams/blue/taxonomy', 'private-A', 'private-A'],
    ['/projects', '', '__shared__']]) {
    test(`a matching empty snapshot links to its saved assessment at ${prefix || '/'} in the ${scopeKey} scope`, async () => {
        const {root, activate} = emptySnapshotWorkbench(prefix);
        const source = {...emptySource, repositoryId: 'repo / blue', branch: 'review/qa', workspaceId};
        assert.equal(await activate(source, 409, emptyDetail), true);
        assert.equal(root.dataset.emptySnapshot, 'true');
        assert.equal(root.querySelector('#snapshotEmptyOutcome').textContent, 'workbench.empty.partial');
        const link = new URL(root.querySelector('#snapshotEmptyRequirement').href, 'https://example.test');
        assert.equal(link.origin, 'https://example.test');
        assert.equal(link.pathname, `${prefix}/projects/4/requirements/7`);
        assert.deepEqual(Object.fromEntries(link.searchParams), {snapshot: 'selected', workspaceId,
            repositoryId: 'repo / blue', branch: 'review/qa', workspaceScopeKey: scopeKey});
    });
}

test('only a matching authorized empty snapshot replaces the diagram with a link to its saved assessment', async () => {
    const {root, activate} = emptySnapshotWorkbench('/taxonomy');
    assert.equal(await activate(emptySource, 409, emptyDetail), true);
    assert.equal(root.dataset.emptySnapshot, 'true');
    for (const [status, body] of [[403, emptyDetail], [409, {...emptyDetail, code: 'STALE_SNAPSHOT'}],
        [409, {...emptyDetail, snapshotId: 'different'}], [409, {...emptyDetail, projectId: 5}],
        [409, {...emptyDetail, requirementId: 8}]]) {
        assert.equal(await activate(emptySource, status, body), false);
        assert.equal(root.dataset.emptySnapshot, undefined);
        assert.equal(root.querySelector('#architectureAlert').textContent, 'original diagnostic');
    }
});

test('an empty snapshot conflict requires a valid numeric project identity even when both sources agree', async () => {
    const {root, activate} = emptySnapshotWorkbench('/taxonomy');
    assert.equal(await activate({...emptySource, projectId: 'unassigned'}, 409,
        {...emptyDetail, projectId: 'unassigned'}), false);
    assert.equal(root.dataset.emptySnapshot, undefined);
    assert.equal(root.querySelector('#snapshotEmptyRequirement').href, undefined);
    assert.equal(root.querySelector('#architectureAlert').textContent, 'original diagnostic');
});
