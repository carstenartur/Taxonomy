import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import { graphScripts, scoringScripts } from './architecture-view-fixture.mjs';

const scriptRoot = new URL('../../taxonomy-app/src/main/resources/static/js/', import.meta.url);
const indexPath = new URL(
  '../../taxonomy-app/src/main/resources/templates/index.html',
  import.meta.url
);
const englishMessagesPath = new URL(
  '../../taxonomy-app/src/main/resources/i18n/messages_impact_map.properties',
  import.meta.url
);
const germanMessagesPath = new URL(
  '../../taxonomy-app/src/main/resources/i18n/messages_impact_map_de.properties',
  import.meta.url
);

const sources = new Map(graphScripts.map(name => [name, readFileSync(new URL(name, scriptRoot), 'utf8')]));
const graphSource = sources.get('shared/taxonomy-impact-map.js');
const modelSource = sources.get('shared/impact-map-model.js');
const previewModelSource = readFileSync(new URL('core/taxonomy-preview-model.js', scriptRoot), 'utf8');

function loadApi({ graphAvailable = true, document: providedDocument, configure, withPreviewModel } = {}) {
  const originalGraphSelect = function selectGraphNode() {};
  const document = providedDocument || { documentElement: {} };
  const window = {
    TaxonomyGraph: {
      selectNode: originalGraphSelect,
    },
    TaxonomyI18n: {
      t(key) {
        return key;
      },
    },
  };
  if (!graphAvailable) delete window.TaxonomyGraph;
  const context = vm.createContext({
    window,
    document,
    console,
    Map,
    Set,
    Array,
    Number,
    String,
    Math,
    Object,
    RegExp,
    Boolean,
    parseInt,
    CustomEvent: class { constructor(type, options = {}) { this.type = type; this.detail = options.detail; } },
    getComputedStyle() {
      return {
        getPropertyValue() {
          return '';
        },
      };
    },
  });
  for (const [filename, source] of sources) {
    if (filename === 'shared/taxonomy-impact-map.js') configure?.(window);
    vm.runInContext(source, context, { filename });
  }
  if (withPreviewModel) vm.runInContext(previewModelSource, context, { filename: 'taxonomy-preview-model.js' });
  return { api: window.TaxonomyImpactMap, graph: window.TaxonomyGraph, originalGraphSelect, common: window.TaxonomyArchitectureDiagram, window, document };
}

function propertyKeys(content) {
  return new Set(
    content
      .split(/\r?\n/)
      .map((line) => line.trim())
      .filter((line) => line && !line.startsWith('#'))
      .map((line) => line.slice(0, line.indexOf('=')))
  );
}

test('one projection adapter handles live and ranked candidates without a DOM, diagram or application state', () => {
  const window = {};
  vm.runInNewContext(modelSource, { window });
  const models = window.TaxonomyImpactMapModel.create({
    translate: key => 'translated-' + key,
    hitKind: node => node.kind,
    responsibleUnit: unit => ({name: unit.owner})
  });
  const direct = Object.freeze({nodeCode: 'UA-1', kind: 'direct', searchRank: 1, responsibility: {owner: 'Finance'}});
  const context = Object.freeze({nodeCode: 'IP-2', kind: 'indirect', localMatchScore: 15});
  const edge = Object.freeze({id: 'AB', sourceCode: 'UA-1', targetCode: 'IP-2'});
  const {nodes, edges, nodeById} = models.candidate.project(Object.freeze([context, direct]),
    Object.freeze([edge, edge, {...edge, id: 'AX', targetCode: 'X'}]));
  assert.equal(nodes[0].context, true);
  assert.equal(nodes[1].anchor, true);
  assert.equal(nodes[1].localMatchScore, null);
  assert.equal(nodeById.get('UA-1').matchLabel, 'translated-analysis.preview.hit.direct');
  assert.match(nodes[1].searchText, /Finance/);
  assert.equal([...nodes].sort(models.candidate.rank)[0].id, 'UA-1');
  assert.equal(edges.length, 1);
  assert.equal(edges[0].target, 'IP-2');
  assert.equal(models.analysis.project([direct], []).nodes[0].anchor, false);
  assert.equal(models.explorer.project([direct], [], {originCode:'X'}).nodeById.get('X').displayOnlyOrigin, true);
});

test('a visible candidate keeps a valid slot after its layer changes against the reserved layout', () => {
  const window = {};
  vm.runInNewContext(modelSource, { window });
  const {candidate} = window.TaxonomyImpactMapModel.create({translate: String, hitKind: () => 'direct'});
  const previous = Object.freeze([{nodeCode: 'A', taxonomySheet: 'UA'}, {nodeCode: 'B', taxonomySheet: 'IP'}]);
  const current = [{...previous[0], taxonomySheet: 'CR'}];
  const snapshot = candidate.project(current, [], {layoutNodes: previous});
  const slots = candidate.reserveSlots(snapshot.layoutNodes);
  const layout = candidate.buildLayout(snapshot, {layer: String}, slots);
  assert.equal(slots.columns.has('UA'), false);
  assert.equal(slots.columns.has('IP'), true);
  assert.equal(layout.positions.get('A').node.sheet, 'CR');
  assert.ok(Number.isFinite(layout.positions.get('A').y));
  assert.equal(layout.positions.has('B'), false);
});

test('exports the analysis adapter directly without requiring or replacing Graph Explorer', () => {
  const { api } = loadApi({ graphAvailable: false });

  assert.equal(typeof api.render, 'function');
  assert.equal(typeof api.normalizeNodes, 'function');
  assert.equal(typeof api.buildLayout, 'function');
  assert.equal(typeof api.calculateFitTransform, 'function');
  const { graph, originalGraphSelect } = loadApi();
  assert.deepEqual(Object.keys(graph), ['selectNode']);
  assert.equal(graph.selectNode, originalGraphSelect);
});

test('normalizes anchors, context nodes, hotspots and layer metadata', () => {
  const { api } = loadApi();
  const nodes = api.normalizeNodes(
    [
      { nodeCode: 'CP-1', title: 'Direct capability', taxonomySheet: 'CP', relevance: 0.9, hopDistance: 0 },
      { nodeCode: 'CR-2', title: 'Supporting service', taxonomySheet: 'CR', relevance: 0.55, hopDistance: 1 },
    ],
    {
      anchorCodes: new Set(['CP-1']),
      hotspotCodes: new Set(['CR-2']),
      hotspotReasons: { 'CR-2': 'shared dependency' },
      layerConfig: {
        CP: { order: 1, label: 'Capabilities' },
        CR: { order: 3, label: 'Core Services' },
      },
    }
  );

  assert.equal(nodes.length, 2);
  assert.equal(nodes[0].anchor, true);
  assert.equal(nodes[0].context, false);
  assert.equal(nodes[0].layerOrder, 1);
  assert.equal(nodes[1].anchor, false);
  assert.equal(nodes[1].context, true);
  assert.equal(nodes[1].hotspot, true);
  assert.equal(nodes[1].hotspotReason, 'shared dependency');
  assert.equal(nodes[1].sheetLabel, 'Core Services');
});

test('analysis cards and connections distinguish absent and invalid measurements from a recorded zero', () => {
  const { api } = loadApi();
  for (const [value, expected] of [[undefined,null], [null,null], [NaN,null], [2,null], [0,0], [0.45,0.45]]) {
    const [node] = api.normalizeNodes([{ nodeCode:'A', relevance:value }]);
    const [edge] = api.normalizeEdges([{ sourceCode:'A', targetCode:'B', propagatedRelevance:value }], new Set(['A','B']));
    assert.equal(node.relevance, expected);
    assert.equal(edge.relevance, expected);
  }
});

test('deduplicates relationships and ignores missing endpoints', () => {
  const { api } = loadApi();
  const nodeById = new Map([
    ['A', { id: 'A' }],
    ['B', { id: 'B' }],
  ]);
  const edges = api.normalizeEdges(
    [
      { sourceCode: 'A', targetCode: 'B', relationType: 'SUPPORTS' },
      { sourceCode: 'A', targetCode: 'B', relationType: 'SUPPORTS' },
      { sourceCode: 'A', targetCode: 'C', relationType: 'SUPPORTS' },
    ],
    nodeById
  );

  assert.equal(edges.length, 1);
  assert.equal(edges[0].source, 'A');
  assert.equal(edges[0].target, 'B');
});

test('builds a deterministic layer layout instead of a force simulation', () => {
  const { api } = loadApi();
  const model = {
    nodes: [
      { id: 'CR-2', title: 'Service', sheet: 'CR', sheetLabel: 'Core Services', layerOrder: 3, relevance: 0.5, anchor: false, hotspot: false },
      { id: 'CP-1', title: 'Capability', sheet: 'CP', sheetLabel: 'Capabilities', layerOrder: 1, relevance: 0.9, anchor: true, hotspot: false },
      { id: 'CP-3', title: 'Second capability', sheet: 'CP', sheetLabel: 'Capabilities', layerOrder: 1, relevance: 0.4, anchor: false, hotspot: false },
    ],
    edges: [],
  };

  const first = api.buildLayout(model);
  const second = api.buildLayout(model);

  assert.deepEqual(
    [...first.positions].map(([id, position]) => [id, position.x, position.y]),
    [...second.positions].map(([id, position]) => [id, position.x, position.y])
  );
  assert.deepEqual(first.layers.map((layer) => layer.sheet), ['CP', 'CR']);
  assert.ok(first.positions.get('CR-2').x > first.positions.get('CP-1').x);
  assert.ok(first.positions.get('CP-3').y > first.positions.get('CP-1').y);
  assert.doesNotMatch(graphSource + modelSource, /forceSimulation\s*\(/);
});

test('fits a wide seven-layer graph completely inside the viewport', () => {
  const { api } = loadApi();
  const model = {
    nodes: Array.from({ length: 7 }, (_, index) => ({
      id: `L${index}`,
      title: `Layer ${index}`,
      sheet: `L${index}`,
      sheetLabel: `Layer ${index}`,
      layerOrder: index,
      relevance: 0.9 - index / 20,
      anchor: index === 0,
      hotspot: false,
    })),
    edges: [],
  };
  const layout = api.buildLayout(model);
  const viewport = { width: 781, height: 620 };
  const fit = api.calculateFitTransform(layout, viewport, {
    padding: 34,
    minimumScale: 0.01,
    maximumScale: 1.25,
  });

  assert.ok(fit.scale < 0.62, 'fixture must exercise the former clipping branch');
  assert.ok(fit.left >= 34 - 0.001);
  assert.ok(fit.right <= viewport.width - 34 + 0.001);
  assert.ok(fit.top >= 34 - 0.001);
  assert.ok(fit.bottom <= viewport.height - 34 + 0.001);
});

test('context and focus modes reduce the visible graph predictably', () => {
  const { api } = loadApi();
  const allNodes = [
    { id: 'A', anchor: true, context: false, relevance: 0.9 },
    { id: 'B', anchor: false, context: true, relevance: 0.7 },
    { id: 'C', anchor: false, context: true, relevance: 0.6 },
    { id: 'D', anchor: true, context: false, relevance: 0.5 },
  ];
  const allEdges = [
    { id: 'AB', source: 'A', target: 'B' },
    { id: 'BC', source: 'B', target: 'C' },
    { id: 'CD', source: 'C', target: 'D' },
  ];

  const withoutContext = api.visibleModel({
    allNodes,
    allEdges,
    showContext: false,
    mode: 'overview',
    selectedNodeId: 'A',
  });
  assert.deepEqual(withoutContext.nodes.map((node) => node.id), ['A', 'D']);
  assert.equal(withoutContext.edges.length, 0);

  const focused = api.visibleModel({
    allNodes,
    allEdges,
    showContext: true,
    mode: 'focus',
    selectedNodeId: 'B',
  });
  assert.deepEqual(new Set(focused.nodes.map((node) => node.id)), new Set(['A', 'B', 'C']));
  assert.deepEqual(new Set(focused.edges.map((edge) => edge.id)), new Set(['AB', 'BC']));
});

test('keeps the selected result visible when a large graph is capped', () => {
  const { api } = loadApi();
  const allNodes = Array.from({ length: 81 }, (_, index) => ({
    id: `N${index}`,
    anchor: index < 2,
    hotspot: false,
    context: false,
    relevance: index === 80 ? 0 : 1 - index / 100,
  }));

  const visible = api.visibleModel({
    allNodes,
    allEdges: [],
    showContext: true,
    mode: 'overview',
    selectedNodeId: 'N80',
  });

  assert.equal(visible.nodes.length, 80);
  assert.ok(visible.nodes.some((node) => node.id === 'N80'));
  assert.equal(visible.omitted, 1);
});

test('combines selection and search edge muting without overriding either state', () => {
  const { api } = loadApi();

  assert.equal(api.shouldMuteEdge({
    edgeId: 'AB', selectedEdgeId: null, selectedNodeId: 'A',
    connected: false, hasSearch: false, searchRelevant: true,
  }), true);
  assert.equal(api.shouldMuteEdge({
    edgeId: 'AB', selectedEdgeId: null, selectedNodeId: 'A',
    connected: true, hasSearch: true, searchRelevant: false,
  }), true);
  assert.equal(api.shouldMuteEdge({
    edgeId: 'AB', selectedEdgeId: null, selectedNodeId: 'A',
    connected: true, hasSearch: true, searchRelevant: true,
  }), false);
  assert.equal(api.shouldMuteEdge({
    edgeId: 'AB', selectedEdgeId: 'AB', selectedNodeId: 'A',
    connected: false, hasSearch: true, searchRelevant: false,
  }), false);
});

test('keeps a selected node visible while applying selection and search filters', () => {
  const { api } = loadApi();

  assert.equal(api.shouldMuteNode({
    nodeId: 'A', selectedNodeId: 'A', connected: true,
    hasSearch: true, searchMatch: false,
  }), false);
  assert.equal(api.shouldMuteNode({
    nodeId: 'B', selectedNodeId: 'A', connected: false,
    hasSearch: false, searchMatch: true,
  }), true);
  assert.equal(api.shouldMuteNode({
    nodeId: 'B', selectedNodeId: 'A', connected: true,
    hasSearch: true, searchMatch: false,
  }), true);
  assert.equal(api.shouldMuteNode({
    nodeId: 'B', selectedNodeId: 'A', connected: true,
    hasSearch: true, searchMatch: true,
  }), false);
});

test('clears selection from non-interactive diagram background clicks', () => {
  const { api } = loadApi();
  const background = { closest() { return null; } };
  const node = { closest() { return {}; } };

  assert.equal(api.shouldClearSelectionFromClick({ defaultPrevented: false, target: background }), true);
  assert.equal(api.shouldClearSelectionFromClick({ defaultPrevented: false, target: node }), false);
  assert.equal(api.shouldClearSelectionFromClick({ defaultPrevented: true, target: background }), false);
});

test('delegates interaction policies to the shared engine without a second SVG controller', () => {
  const {api, common} = loadApi();
  assert.equal(api.shouldMuteEdge, common.shouldMuteEdge);
  assert.equal(api.shouldMuteNode, common.shouldMuteNode);
  assert.equal(api.shouldClearSelectionFromClick, common.shouldClearSelectionFromClick);
  assert.equal(api.calculateFitTransform, common.calculateFitTransform);
  assert.doesNotMatch(graphSource, /(?:window\.)?d3\.(?:select|zoom)\s*\(/);
  assert.doesNotMatch(graphSource, /ResizeObserver|requestAnimationFrame|cancelAnimationFrame/);
  assert.doesNotMatch(graphSource, /function (?:renderNodes|renderEdges|renderLayers|renderMarkers|updateInteractionStyles|matchingNodeIds|fitView|applyTransform|centerOnNode|updateViewBox)\s*\(/);
  assert.doesNotMatch(graphSource, /TaxonomyArchitectureDiagram\.connect|diagramApi\.connect/);
  assert.doesNotMatch(graphSource, /currentView\.state\.\w+\s*=(?!=)/);
  assert.doesNotMatch(graphSource, /renderImpactForceGraph|renderImpactForceGraphLegacy/);
});

test('passes relationship derivation reasons into the impact-map detail model', () => {
  const { api, window } = loadApi();
  vm.runInNewContext(readFileSync(new URL('shared/architecture-projection.js', scriptRoot), 'utf8'), {window});
  function reason(relationship) {
    const projection = window.TaxonomyArchitectureProjection.projectArchitecture({
      includedRelationships: [{sourceCode:'A', targetCode:'B', ...relationship}]
    });
    return api.normalizeEdges(projection.relationships, new Set(['A', 'B']))[0].includedBecause;
  }
  const edge = {derivationReason: 'Shared service.', presenceReason: 'Check the tenant.', includedBecause: 'Short note.'};
  assert.equal(reason(edge), 'Shared service.');
  assert.equal(reason({includedBecause: 'Short note.'}), 'Short note.');
  assert.equal(reason({...edge, origin: 'FRAGMENT_PROPOSAL'}), 'Check the tenant. · Shared service.');
});

test('registers the stylesheet and every graph dependency before rendering results', () => {
  const chrome = readFileSync(new URL('fragments/application-chrome.html', indexPath), 'utf8');
  const index = readFileSync(indexPath, 'utf8').replace('fragments/application-chrome :: scripts',
    chrome.split('th:fragment="scripts"')[1]);
  assert.match(index, /taxonomy-impact-map\.css/);
  const renderer = index.indexOf('shared/taxonomy-impact-map.js');
  for (const dependency of graphScripts) {
    const position = index.indexOf(dependency);
    assert.ok(position >= 0 && position <= renderer, `${dependency} must be available to the renderer`);
  }
  // The DOM-independent score state is shared with the session bootstrap, which
  // can restore an analysis before the first graph has been drawn.
  const stateModule = 'core/taxonomy-score-state.js';
  const state = index.indexOf(stateModule);
  assert.ok(state >= 0 && state < index.indexOf('core/taxonomy-state.js') && state < renderer);
  let previous = renderer;
  for (const script of scoringScripts.filter(script => script !== stateModule)) {
    const position = index.indexOf(script);
    assert.ok(position > previous, `${script} must load after its dependencies`);
    previous = position;
  }
  assert.ok(
    index.indexOf('taxonomy-impact-map.js') < index.indexOf('taxonomy-scoring.js'),
    'analysis adapter must load before scoring renders results'
  );
});

test('keeps English and German impact-map message keys aligned', () => {
  const english = propertyKeys(readFileSync(englishMessagesPath, 'utf8'));
  const german = propertyKeys(readFileSync(germanMessagesPath, 'utf8'));
  assert.deepEqual(english, german);
  assert.ok(english.has('impactmap.title'));
  assert.ok(english.has('impactmap.details.hint'));
  assert.ok(english.has('impactmap.aria.relationship'));
});

test('maps immutable evidence and geometry into the common presentation contract', () => {
  const {api} = loadApi();
  const nodes = api.normalizeNodes([
    {nodeCode: 'A', title: 'Capability evidence', taxonomySheet: 'CP', relevance: 0.9, hopDistance: 0, includedBecause: 'Direct source evidence'},
    {nodeCode: 'B', title: 'Context service', taxonomySheet: 'CR', relevance: 0.52, hopDistance: 1},
  ], {
    anchorCodes: ['A'], hotspotCodes: ['B'], hotspotReasons: {B: 'Shared dependency'},
    layerConfig: {CP: {order: 1, label: 'Capabilities'}, CR: {order: 3, label: 'Core Services'}},
  });
  const edges = api.normalizeEdges([
    {sourceCode: 'A', targetCode: 'B', relationType: 'SUPPORTS', propagatedRelevance: 0.52, derivationReason: 'Required by evidence'},
  ], new Map(nodes.map(node => [node.id, node])));
  const original = JSON.stringify({nodes, edges});
  const scene = api.layoutScene({nodes, edges});
  assert.equal(scene.nodes[0].searchText, 'A Capability evidence Capabilities');
  assert.equal(scene.nodes[0].score, '★ 90%');
  assert.equal(scene.nodes[0].tooltip, 'A — Capability evidence\nCapabilities\n90%\nDirect source evidence');
  assert.equal(scene.nodes[1].score, '52%');
  assert.match(scene.nodes[1].tooltip, /Hotspot: Shared dependency/);
  assert.equal(scene.nodes[1].hotspot, true);
  assert.equal(scene.nodes[0].width, 230);
  assert.equal(scene.nodes[0].height, 86);
  assert.equal(scene.nodes[0].x, 38);
  assert.equal(scene.nodes[1].x, 336);
  assert.equal(scene.edges[0].path, 'M268,105 C310,105 294,105 336,105');
  assert.equal(scene.edges[0].sourceId, 'A');
  assert.equal(scene.edges[0].targetId, 'B');
  assert.equal(scene.edges[0].tooltip, 'A → B\nSUPPORTS\nRequired by evidence');
  assert.equal(scene.edges[0].className, 'impact-map-edge-group');
  assert.equal(scene.edges[0].pathClass, 'impact-map-edge');
  assert.equal(scene.layers[0].headerHeight, 36);
  assert.equal(scene.layers[0].labelOffsetY, 30);
  assert.equal(scene.layers[0].count, 1);
  assert.equal(scene.bounds.width, 604);
  assert.equal(JSON.stringify({nodes, edges}), original);
});

// The controller is an explicit command boundary here. Its actual selection,
// filtering, viewport and DOM behavior is covered by architecture-diagram tests
// and native browser acceptance; this fixture verifies the source UI uses it.
class UiElement {
  constructor(tagName, ownerDocument) {
    this.tagName = tagName;
    this.ownerDocument = ownerDocument;
    this.children = [];
    this.attributes = {};
    this.dataset = {};
    this.listeners = new Map();
    this.className = '';
    this.value = '';
    this._text = '';
  }
  get textContent() { return this._text + this.children.map(child => child.textContent).join(''); }
  set textContent(value) { this.replaceChildren(); this._text = String(value); }
  get classList() {
    const element = this;
    return {
      contains(name) { return element.className.split(/\s+/).includes(name); },
      remove(name) { element.className = element.className.split(/\s+/).filter(value => value !== name).join(' '); },
    };
  }
  setAttribute(name, value) {
    this.attributes[name] = String(value);
    if (name === 'class') this.className = String(value);
  }
  getAttribute(name) { return name === 'class' ? this.className : this.attributes[name] ?? null; }
  appendChild(child) { child.parent = this; this.children.push(child); return child; }
  replaceChildren() {
    if (this.ownerDocument && this.descendants().includes(this.ownerDocument.activeElement)) this.ownerDocument.activeElement = null;
    for (const child of this.children) child.parent = null;
    this.children = [];
    this._text = '';
  }
  remove() { if (this.parent) this.parent.children = this.parent.children.filter(child => child !== this); }
  descendants() { return this.children.flatMap(child => [child, ...child.descendants()]); }
  contains(element) { return this === element || this.descendants().includes(element); }
  querySelectorAll(selector) {
    return this.descendants().filter(child => selector.startsWith('.')
      ? child.classList.contains(selector.slice(1)) : child.tagName === selector);
  }
  querySelector(selector) { return this.querySelectorAll(selector)[0] || null; }
  addEventListener(type, handler) {
    if (!this.listeners.has(type)) this.listeners.set(type, new Set());
    this.listeners.get(type).add(handler);
  }
  removeEventListener(type, handler) { this.listeners.get(type)?.delete(handler); }
  fire(type, fields = {}) {
    for (const handler of this.listeners.get(type) || []) handler({type, target: this, ...fields});
  }
  focus() { this.focused = true; if (this.ownerDocument) this.ownerDocument.activeElement = this; }
}

function mountUi(input) {
  const document = new UiElement('document');
  document.documentElement = new UiElement('html');
  document.documentElement.lang = input?.locale || 'en';
  document.events = [];
  document.createElement = tag => {
    const element = new UiElement(tag, document);
    element.requestFullscreen = () => { document.fullscreenElement = element; document.fire('fullscreenchange'); };
    return element;
  };
  document.createElementNS = (_, tag) => new UiElement(tag, document);
  document.exitFullscreen = () => { document.fullscreenElement = null; document.fire('fullscreenchange'); };
  document.dispatchEvent = event => { document.events.push(event); document.fire(event.type, event); };
  const container = new UiElement('div'), controllers = [], graphSelections = [], graphOpens = [];
  const withPreviewModel = input?.candidatePolicy || input?.options?.preview || ['live', 'hybrid'].includes(input?.options?.profile);
  const loaded = loadApi({document, withPreviewModel, configure(window) {
    if (input?.messages) window.TaxonomyI18n.t = (key, ...values) => values.reduce(
      (text, value, index) => text.replaceAll('{' + index + '}', String(value)), input.messages.get(key) || key);
    window.d3 = {}; // Any adapter-owned D3 call would fail this boundary test.
    window.TaxonomyGraph.selectNode = id => graphSelections.push(id);
    window.TaxonomyGraph.openGraphExplorer = id => graphOpens.push(id);
    window.TaxonomyArchitectureDiagram.create = (svg, options) => {
      const calls = [];
      let view, scene;
      const controller = {
        svg, options, calls,
        render(value, initial) {
          scene = value;
          const state = {...(view?.state || {selectedNodeId: null, selectedEdgeId: null, mode: 'overview', showContext: true, searchQuery: ''}), ...initial};
          if (!value.nodes.some(node => node.id === state.selectedNodeId)) state.selectedNodeId = null;
          if (!value.edges.some(edge => edge.id === state.selectedEdgeId)) state.selectedEdgeId = null;
          this.emit(state, loaded.common.visibleModel(value, state, {...options.limits, rankNodes: options.rankNodes}));
        },
        emit(state, model = scene, matches = []) {
          const layout = options.layout(model, state);
          view = {state: Object.freeze({...state}), model: {...layout,
            nodeIds: new Set(layout.nodes.map(node => node.id)), omitted: model.omitted || 0}, matches};
          options.onChange(view);
          return view;
        },
        getState: () => view.state,
        getModel: () => view.model,
        getScene: () => scene,
        matchingNodeIds: () => view.matches,
      };
      for (const command of ['select', 'focus', 'unfocus', 'fit', 'zoom', 'frameLayer', 'setSearch', 'setContext', 'setActive', 'destroy']) {
        controller[command] = (...args) => calls.push([command, ...args]);
      }
      controllers.push(controller);
      return controller;
    };
  }});
  const nodes = input?.nodes || ['A', 'B', 'C'].map(id => ({nodeCode: id, title: `Evidence ${id}`, taxonomySheet: 'CP', relevance: 0.9,
    includedBecause: `Evidence for ${id}`}));
  const edges = input?.edges || [{sourceCode: 'A', targetCode: 'B', relationType: 'SUPPORTS', derivationReason: 'Retained reason'}];
  const options = input?.candidatePolicy ? {profile:loaded.api.candidateProfile(input.candidatePolicy)} : input?.options;
  const result = loaded.api.render(container, nodes, edges, options || {anchorCodes: ['A', 'B', 'C']});
  function button(label) {
    return container.descendants().find(element => element.tagName === 'button'
      && (element.getAttribute('aria-label') === label || element.textContent === label));
  }
  return {...loaded, container, controllers, controller: result?.diagram, result, graphSelections, graphOpens, nodes, edges, button};
}

test('mounts one engine and delegates UI navigation, fitting, search and context commands', () => {
  const h = mountUi(), diagram = h.controller;
  assert.equal(h.controllers.length, 1);
  assert.equal(h.container.__taxonomyImpactMapDiagram, diagram);
  assert.equal(diagram.svg.children.length, 0, 'the adapter must not render another SVG scene');
  assert.equal(diagram.svg.listeners.size, 0, 'diagram activation belongs to the engine');
  assert.equal(diagram.options.limits.modelNodes, 80);
  assert.equal(diagram.options.presentation.edgeLabelLimit, 14);
  assert.equal(diagram.options.behavior.focus, 'neighbors');
  assert.equal(h.button('Fullscreen').hidden, false);
  assert.equal(h.button('Focus').disabled, true);
  assert.equal(h.container.querySelector('.impact-map-details').getAttribute('aria-live'), 'polite');
  assert.equal(h.container.querySelector('.impact-map-status').getAttribute('role'), 'status');
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls)), [['fit', {initial: true}]]);
  diagram.calls.length = 0;

  const search = h.container.querySelector('.impact-map-search');
  search.value = 'unshown';
  search.fire('input');
  assert.deepEqual(diagram.calls.pop(), ['setSearch', 'unshown']);
  const original = diagram.getScene();
  const state = {...diagram.getState(), searchQuery: 'unshown'};
  diagram.emit(state, {nodes: original.nodes.slice(0, 2), edges: original.edges}, ['C']);
  search.fire('keydown', {key: 'Enter'});
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls.pop())), ['select', 'C', null, {center: true, reveal: true}]);
  assert.match(h.container.querySelector('.impact-map-status').textContent, /was hidden/);
  search.fire('keydown', {key: 'Escape'});
  assert.deepEqual(diagram.calls.pop(), ['setSearch', '']);
  h.button('Clear search').fire('click');
  assert.deepEqual(diagram.calls.pop(), ['setSearch', '']);
  assert.equal(search.focused, true);

  const context = h.container.querySelector('.impact-map-toggle').querySelector('input');
  context.checked = false;
  context.fire('change');
  assert.deepEqual(diagram.calls.pop(), ['setContext', false]);
  assert.equal(state.showContext, true, 'UI commands do not mutate a second controller state');
  h.button('Zoom in').fire('click');
  h.button('Zoom out').fire('click');
  h.button('Fit whole scene').fire('click');
  h.button('Overview').fire('click');
  assert.deepEqual(diagram.calls.splice(0), [['zoom', 1.25], ['zoom', 0.8], ['fit'], ['unfocus']]);
  h.button('Fullscreen').fire('click');
  assert.equal(h.document.fullscreenElement, h.container.querySelector('.impact-map-workbench'));
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls.pop())), ['fit', {initial: true}]);
  h.button('Exit fullscreen').fire('click');
  assert.equal(h.document.fullscreenElement, null);

  diagram.options.onFitState('pending');
  assert.equal(h.container.querySelector('.impact-map-workbench').dataset.fitState, 'pending');
  diagram.options.onFitState('complete', 0.375);
  assert.equal(h.container.querySelector('.impact-map-workbench').dataset.fitScale, '0.375000');
  diagram.options.onFitState('user-controlled');
  assert.equal(h.container.querySelector('.impact-map-workbench').dataset.fitState, 'user-controlled');
});

test('focused element offers Unfocus through the engine and retains evidence and selection', () => {
  const h = mountUi(), diagram = h.controller, source = diagram.getScene();
  const original = JSON.stringify(source);
  const selected = {...diagram.getState(), selectedNodeId: 'A'};
  diagram.emit(selected);
  assert.match(h.container.querySelector('.impact-map-details').textContent, /Evidence for A/);
  assert.deepEqual(h.graphSelections, ['A']);
  assert.deepEqual(JSON.parse(JSON.stringify(h.document.events.at(-1).detail)), {kind: 'analysis', elementId: 'A'});
  h.button('Open in Graph Explorer').fire('click');
  assert.deepEqual(h.graphOpens, ['A']);
  h.button('Focus this element').fire('click');
  assert.deepEqual(diagram.calls.pop(), ['focus', 'A']);
  assert.equal(diagram.getState().mode, 'overview', 'only the engine changes focus state');

  diagram.emit({...selected, mode: 'focus'}, {nodes: source.nodes.slice(0, 2), edges: source.edges});
  h.container.querySelector('.impact-map-detail-actions').descendants()
    .find(element => element.tagName === 'button' && element.textContent === 'Unfocus').fire('click');
  assert.deepEqual(diagram.calls.pop(), ['unfocus']);
  diagram.emit(selected);
  assert.equal(diagram.getState().selectedNodeId, 'A');
  assert.deepEqual(Array.from(diagram.getModel().nodes, node => node.id), ['A', 'B', 'C']);
  assert.ok(h.button('Focus this element'));
  assert.equal(h.graphSelections.length, 1, 'focus and view changes must not republish unchanged selection');
  assert.equal(JSON.stringify(source), original);

  h.container.querySelector('.impact-map-related-item').fire('click');
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls.pop())), ['select', 'B', null, {center: true, reveal: true}]);
  diagram.emit({...selected, selectedNodeId: null, selectedEdgeId: source.edges[0].id});
  assert.match(h.container.querySelector('.impact-map-details').textContent, /Retained reason/);
  h.button('Select source').fire('click');
  h.button('Select target').fire('click');
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls.slice(-2))), [
    ['select', 'A', null, {center: true, reveal: true}], ['select', 'B', null, {center: true, reveal: true}],
  ]);
});

test('remount disposes the prior engine and fullscreen listener exactly once', () => {
  const h = mountUi(), first = h.controller;
  assert.equal(h.document.listeners.get('fullscreenchange').size, 1);
  const next = h.api.render(h.container, h.nodes, h.edges, {anchorCodes: ['A']}).diagram;
  assert.equal(h.controllers.length, 2);
  assert.equal(first.calls.filter(([command]) => command === 'destroy').length, 1);
  assert.equal(h.document.listeners.get('fullscreenchange').size, 1);
  assert.equal(h.container.children.length, 1);
  assert.equal(h.container.__taxonomyImpactMapDiagram, next);
  h.container.__taxonomyImpactMapCleanup();
  assert.equal(next.calls.filter(([command]) => command === 'destroy').length, 1);
  assert.equal(h.document.listeners.get('fullscreenchange').size, 0);
  assert.equal(h.container.__taxonomyImpactMapDiagram, undefined);
  assert.equal(h.container.__taxonomyImpactMapCleanup, undefined);
});

test('reading an impact element and following its relation keep the full overview', () => {
  const h = mountUi(), diagram = h.controller;
  const inspect = h.container.querySelector('.impact-map-inspect-select');
  assert.ok(inspect, 'A readable native control identifies elements independently of SVG zoom');
  const choices = inspect.descendants().filter(option => option.value);
  assert.deepEqual(choices.map(choice => choice.value), ['A', 'B', 'C']);
  assert.match(choices[0].textContent, /90%.*A.*Evidence A/);
  inspect.value = 'A';
  inspect.fire('change');
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls.pop())), ['select', 'A', null, {center: false, reveal: true}]);
  diagram.emit({...diagram.getState(), selectedNodeId: 'A'});
  h.container.querySelector('.impact-map-related-item').fire('click');
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls.pop())), ['select', 'B', null, {center: false, reveal: true}]);
  diagram.emit({...diagram.getState(), selectedNodeId: 'B'});
  assert.equal(inspect.value, 'B');
  assert.match(h.container.querySelector('.impact-map-details').textContent, /Evidence for B/);
});

const previewFixture = {
  options: {preview: true},
  nodes: [
    {nodeCode: 'A', title: 'Local capability', taxonomySheet: 'CP', sourceOrder: 1, localMatchScore: 35.5, assessedRelevance: 0.74},
    {nodeCode: 'B', title: 'Prepared service', taxonomySheet: 'CR', sourceOrder: 1, localMatchScore: null, assessedRelevance: null, retrievalProvenance: 'PREPARED_RELATION'},
    {nodeCode: 'C', title: 'Local service', taxonomySheet: 'CR', sourceOrder: 2, localMatchScore: 0, assessedRelevance: 0},
  ],
  edges: [{id: 'stable-ab', sourceCode: 'A', targetCode: 'B', relationType: 'SUPPORTS', bidirectional: true,
    previewEvidence: [
      {kind: 'RECORDED', provenance: 'Catalogue', status: 'PROPOSED'},
      {kind: 'PREPARED', provenance: 'Preparation 5', rationale: 'Shared process', conditions: ['When the model is active'],
        evidence: [{code: 'B', field: 'nameEn', quote: '<literal> & text'}]},
    ]}],
};

test('analysis relationship inspector distinguishes unavailable relevance from recorded zero and positive scores', () => {
  for (const [extra, expected] of [[{relevanceUnrecorded: true}, 'Not recorded'], [{}, '0%'], [{propagatedRelevance: 0.48}, '48%']]) {
    const h = mountUi({edges: [{sourceCode: 'A', targetCode: 'B', relationType: 'USES', propagatedRelevance: 0, ...extra}]});
    const diagram = h.controller, id = diagram.getModel().edges[0].id;
    diagram.emit({...diagram.getState(), selectedNodeId: null, selectedEdgeId: id});
    assert.ok(h.container.querySelector('.impact-map-details').querySelectorAll('dd').some(row => row.textContent === expected), expected);
  }
});

test('analysis cards, inspector and selector retain unknown, zero and positive node relevance', () => {
  const h = mountUi({nodes: [{nodeCode: 'A', relevanceUnrecorded: true, relevance: 0},
      {nodeCode: 'B', relevance: 0}, {nodeCode: 'C', relevance: 0.48}]});
  const diagram = h.controller, choices = h.container.querySelector('.impact-map-inspect-select');
  for (const [id, score] of [['A', 'Not recorded'], ['B', '0%'], ['C', '48%']]) {
    const node = diagram.getModel().nodes.find(item => item.id === id);
    assert.ok(node.score.includes(score), node.score);
    assert.ok(node.tooltip.includes(score), node.tooltip);
    assert.ok(choices.children.find(option => option.value === id).textContent.includes(score));
    diagram.emit({...diagram.getState(), selectedNodeId: id});
    assert.ok(h.container.querySelector('.impact-map-details').querySelectorAll('dd').some(row => row.textContent === score));
  }
});

test('preview cards, tooltips, accessibility labels and inspector keep unknown scores unknown', () => {
  const h = mountUi(previewFixture), diagram = h.controller;
  const [a, b, c] = diagram.getModel().nodes;
  assert.match(a.score, /35[.,]5\/100/);
  assert.equal(c.score, '0/100');
  assert.match(c.tooltip, /Assessed relevance 0\/100/);
  assert.equal(b.score, '—');
  assert.equal(b.meta, 'Indirect · Unreviewed');
  assert.equal(a.meta, 'Direct · Assessed relevance 74/100');
  assert.match(b.className, /is-indirect/);
  assert.match(b.ariaLabel, /Indirect/);
  for (const text of [b.tooltip, b.ariaLabel]) {
    assert.match(text, /prepared relationship.*no local match score/i);
    assert.match(text, /Unreviewed/);
    assert.doesNotMatch(text, /0%|0\/100/);
  }
  const inspect = h.container.querySelector('.impact-map-inspect-select');
  const preparedChoice = inspect.children.find(option => option.value === 'B').textContent;
  assert.match(preparedChoice, /prepared relationship.*Unreviewed/i);
  assert.doesNotMatch(preparedChoice, /0%|0\/100/);
  diagram.emit({...diagram.getState(), selectedNodeId: 'B'});
  const details = h.container.querySelector('.impact-map-details');
  assert.match(details.textContent, /no local match score.*Unreviewed/i);
  assert.doesNotMatch(details.textContent, /0%|0\/100/);
  assert.equal(h.button('Open in Graph Explorer'), undefined);
  assert.deepEqual(h.graphSelections, []);
  assert.deepEqual(h.document.events, []);
});

for (const [locale, belowThreshold] of [['en', '<0.1'], ['de', '<0,1']]) {
  test(`${locale} graph displays a small positive local match separately from zero`, () => {
    const nodes = previewFixture.nodes.map(node => node.nodeCode === 'A' ? {...node, localMatchScore: 0.04} : node);
    const h = mountUi({...previewFixture, locale, nodes}), diagram = h.controller;
    const inspect = h.container.querySelector('.impact-map-inspect-select');
    assert.equal(diagram.getModel().nodes.find(node => node.id === 'B').score, '—');
    assert.match(inspect.children.find(option => option.value === 'B').textContent, /no local match score/);
    for (const [id, score] of [['A', `${belowThreshold}/100`], ['C', '0/100']]) {
      const card = diagram.getModel().nodes.find(node => node.id === id);
      assert.equal(card.score, score);
      for (const text of [card.ariaLabel, card.tooltip, inspect.children.find(option => option.value === id).textContent]) {
        assert.ok(text.includes(`Local match ${score}`), text);
      }
      diagram.emit({...diagram.getState(), selectedNodeId: id});
      const details = h.container.querySelector('.impact-map-details');
      assert.ok(details.querySelectorAll('dd').some(value => value.textContent === score));
    }
  });
}

test('parallel and reciprocal preview edges have room for both visible captions', () => {
  const first = previewFixture.edges[0];
  for (const [source, target] of [['A', 'B'], ['B', 'A']]) {
    const h = mountUi({...previewFixture, edges: [first, {...first, id: 'other-edge', relationType: 'USES',
      sourceCode: source, targetCode: target, bidirectional: false}]});
    const [a, b] = h.controller.getModel().edges;
    assert.notEqual(a.path, b.path);
    assert.notEqual(a.showLabel, false);
    assert.notEqual(b.showLabel, false);
    assert.ok(Math.abs(a.labelX - b.labelX) >= 48 || Math.abs(a.labelY - b.labelY) >= 12,
      `Captions overlap for ${source} → ${target}`);
  }
});

for (const [locale, suffix, caption] of [['en', '', 'is realized by'], ['de', '_de', 'wird realisiert durch']]) {
  const text = readFileSync(new URL(`../../taxonomy-app/src/main/resources/i18n/messages${suffix}.properties`, import.meta.url), 'utf8');
  const messages = new Map(text.split(/\r?\n/).filter(line => line.includes('=') && !line.startsWith('#'))
    .map(line => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]));

  test(`${locale}: fragment nodes and relationships retain review status and conditions in the result graph`, () => {
    const origin = 'FRAGMENT_PROPOSAL';
    const label = locale === 'de' ? 'Bausteinvorschlag · zu prüfen' : 'Fragment proposal · review pending';
    assert.equal(messages.get('ui.enum.FRAGMENT_PROPOSAL'), label);
    const h = mountUi({locale, messages,
      nodes: [{nodeCode: 'A', origin, relevance: 0, presenceReason: 'Check the tenant.'}, {nodeCode: 'B', relevance: 0.6}],
      edges: [{sourceCode: 'A', targetCode: 'B', relationType: 'USES', origin, propagatedRelevance: 0,
        presenceReason: 'Check the contract.'}]});
    const diagram = h.controller, node = diagram.getModel().nodes.find(item => item.id === 'A');
    const [edge] = diagram.getModel().edges;
    assert.equal(node.meta, label);
    assert.equal(edge.label, 'USES ?');
    for (const item of [node, edge]) {
      assert.ok(item.ariaLabel.includes(label));
      assert.ok(item.tooltip.includes(label));
      assert.equal(item.relevance, null);
    }
    for (const [selectedNodeId, selectedEdgeId, condition] of [['A', null, 'Check the tenant.'], [null, edge.id, 'Check the contract.']]) {
      diagram.emit({...diagram.getState(), selectedNodeId, selectedEdgeId});
      const details = h.container.querySelector('.impact-map-details').textContent;
      assert.ok(details.includes(label), details);
      assert.ok(details.includes(condition), details);
      assert.doesNotMatch(details, /\b0%/);
    }
  });

  test(`${locale}: the actual message bundle describes canonical REALIZES in its passive direction`, () => {
    const first = previewFixture.edges[0];
    const h = mountUi({...previewFixture, locale, messages, edges: [{...first, relationType: 'REALIZES', bidirectional: false}]});
    const edge = h.controller.getModel().edges[0];
    assert.equal(edge.source, first.sourceCode);
    assert.equal(edge.target, first.targetCode);
    assert.ok(edge.label.includes(caption), edge.label);
    assert.ok(edge.ariaLabel.includes(caption), edge.ariaLabel);
  });
}

test('the accessible name of a recorded edge stays stable when its explanation arrives', () => {
  const link = { ...previewFixture.edges[0], bidirectional: false, previewEvidence: [{kind:'RECORDED'}] };
  const h = mountUi({...previewFixture, options: {profile:'live'}, edges:[link]});
  const name = 'SUPPORTS from A to B, Recorded relationships';
  h.controller.emit({...h.controller.getState(), selectedNodeId: 'A'});
  const item = () => h.container.querySelector('.impact-map-related-item');
  assert.equal(item().getAttribute('aria-label'), name);
  h.result.update(h.nodes, [{...link, previewEvidence:[{kind:'RECORDED', rationale:'Needed for acceptance.'}]}]);
  const edge = h.controller.getModel().edges[0];
  assert.equal(edge.ariaLabel, name);
  assert.equal(item().getAttribute('aria-label'), name);
  assert.equal(item().getAttribute('aria-description'), 'Needed for acceptance.');
  assert.equal(edge.ariaDescription, 'Needed for acceptance.');
  assert.match(edge.tooltip, /Needed for acceptance/);
});

test('the hybrid profile displays search ranks without inventing review status or scores', () => {
  const h = mountUi({...previewFixture, options: {profile:'hybrid'}, nodes: [
    {nodeCode:'A', title:'First', searchRank:1, retrievalProvenance:'DIRECT'},
    {nodeCode:'B', title:'Second', retrievalProvenance:'RECORDED_RELATION'}
  ]});
  const [a,b] = h.controller.getModel().nodes;
  assert.equal(a.score, '#1');
  assert.equal(a.meta, 'Direct');
  assert.equal(b.meta, 'Indirect');
  assert.match(a.ariaLabel, /Search rank 1/);
  assert.doesNotMatch(a.ariaLabel, /Unreviewed|\/100/);
  h.controller.emit({...h.controller.getState(), selectedNodeId:'A'});
  assert.doesNotMatch(h.container.querySelector('.impact-map-details').textContent, /Assessment|Unreviewed/);
  assert.deepEqual(h.graphSelections, []);
});

test('a caller can supply its own candidate assessment and reasons without a renderer mode', () => {
  const policy = {
    assessment: node => 'Source ' + node.id,
    reasons: node => [['Imported from', node.previewNode.reference]]
  };
  const h = mountUi({candidatePolicy: policy, edges:[], nodes:[
    {nodeCode:'A', title:'External service', retrievalProvenance:'DIRECT', reference:'Catalogue 3'}
  ]});
  policy.reasons = () => [];
  const card = h.controller.getModel().nodes[0];
  assert.equal(card.meta, 'Direct · Source A');
  assert.match(card.tooltip, /Catalogue 3/);
  h.controller.emit({...h.controller.getState(), selectedNodeId:'A'});
  const details = h.container.querySelector('.impact-map-details').textContent;
  assert.match(details, /Source A/);
  assert.match(details, /Imported fromCatalogue 3/);
  assert.throws(() => h.api.candidateProfile({}), /candidate reasons/);
  assert.throws(() => h.api.normalizeNodes([], {profile:'not-a-profile'}), /Unknown impact-map profile/);
});

test('automatic fitting on expansion respects user control, selection and focus', () => {
  const h = mountUi({...previewFixture, options:{profile:'hybrid'}});
  const diagram = h.controller;
  const auto = () => h.result.update(h.nodes, h.edges, {fitIfUnchanged:true});
  const fits = () => diagram.calls.filter(([cmd]) => cmd === 'fit').length;
  auto();
  assert.equal(fits(), 2);
  for (const state of [{selectedNodeId:'A'}, {selectedEdgeId:'stable-ab'}, {mode:'focus'}, {searchQuery:'A'}]) {
    diagram.emit({...diagram.getState(), selectedNodeId:null, selectedEdgeId:null, mode:'overview', ...state});
    auto();
    assert.equal(fits(), 2);
  }
  diagram.emit({...diagram.getState(), searchQuery:''});
  diagram.options.onFitState('user-controlled', 1.5);
  auto();
  assert.equal(fits(), 2);
  diagram.options.onFitState('complete', 1);
  auto();
  assert.equal(fits(), 3);
});

test('preview edge inspector exposes both kinds of literal evidence and explicit direction', () => {
  const h = mountUi(previewFixture), diagram = h.controller;
  const [edge] = diagram.getModel().edges;
  assert.equal(edge.id, 'stable-ab');
  assert.equal(edge.bidirectional, true);
  assert.match(edge.ariaLabel, /both directions.*Recorded relationships.*Prepared catalogue hypotheses/i);
  assert.match(edge.tooltip, /A ↔ B/);
  diagram.emit({...diagram.getState(), selectedNodeId: 'A'});
  h.container.querySelector('.impact-map-related-item').fire('click');
  assert.deepEqual(diagram.calls.at(-1), ['select', null, 'stable-ab']);
  diagram.emit({...diagram.getState(), selectedNodeId: null, selectedEdgeId: 'stable-ab'});
  const label = h.container.querySelector('.impact-map-details').textContent;
  for (const text of ['A ↔ B', 'Catalogue', 'proposed', 'Preparation 5', 'Shared process', 'When the model is active', 'B', 'English name', '<literal> & text']) {
    assert.ok(label.includes(text), label);
  }
  assert.doesNotMatch(label, /0%|0\/100/);
});

test('same-source updates retain occupied coordinates and refresh the selected inspector caption', () => {
  const h = mountUi(previewFixture), diagram = h.controller;
  const [a, b, c] = previewFixture.nodes;
  const position = id => {
    const {x, y} = diagram.getModel().nodes.find(node => node.id === id);
    return [x, y];
  };
  const previous = [position('A'), position('B'), position('C')];
  const inspect = h.container.querySelector('.impact-map-inspect-select');
  diagram.emit({...diagram.getState(), selectedNodeId: 'B'});
  const filtered = {...diagram.getState(), mode: 'focus', focusedNodeId: 'B'};
  diagram.emit(filtered, h.common.visibleModel(diagram.getScene(), filtered));
  assert.deepEqual([position('A'), position('B')], previous.slice(0, 2));
  diagram.emit({...diagram.getState(), mode: 'overview', focusedNodeId: null});
  assert.equal(typeof h.result.update, 'function');
  h.result.update([c, {...b, assessmentLabel: 'Contribution supported', assessedRelevance: 0.62}, a], previewFixture.edges);
  assert.equal(inspect.value, 'B');
  assert.match(inspect.children.find(option => option.value === 'B').textContent, /Assessed relevance 62\/100.*Contribution supported/i);
  assert.match(h.container.querySelector('.impact-map-details').textContent, /Assessed relevance 62\/100/);
  h.result.update([{...c, nodeCode: 'D', sourceOrder: 0}, b, a], previewFixture.edges);
  assert.deepEqual([position('A'), position('B'), position('D')], previous);
  assert.equal(h.controllers.length, 1);
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls)), [['fit', {initial: true}]]);
  assert.match(inspect.children.find(option => option.value === 'B').textContent, /Unreviewed/);
});

test('a preview refresh retains a selected relation when its endpoints fall below the cap ranking', () => {
  const h = mountUi(previewFixture), diagram = h.controller;
  diagram.emit({...diagram.getState(), selectedEdgeId: 'stable-ab'});
  const expanded = Array.from({length: 80}, (_, i) => ({...previewFixture.nodes[0], nodeCode: `N${i}`, localMatchScore: 98}));
  h.result.update([...expanded, ...previewFixture.nodes], previewFixture.edges);
  assert.equal(diagram.getModel().nodes.length, 80);
  assert.equal(diagram.getModel().edges[0]?.id, 'stable-ab');
  assert.match(h.container.querySelector('.impact-map-details').textContent, /A ↔ B/);
});

test('empty preview snapshots keep the workbench and clear selection even while inactive', () => {
  const h = mountUi({...previewFixture, nodes: [], edges: []});
  assert.ok(h.result, 'an empty preview needs an updateable handle');
  const diagram = h.result.diagram;
  assert.equal(diagram.getModel().nodes.length, 0);
  assert.deepEqual(diagram.calls, [], 'first fit waits for visible candidates');
  h.result.update(previewFixture.nodes, previewFixture.edges);
  assert.equal(diagram.getModel().nodes.length, 3);
  diagram.emit({...diagram.getState(), selectedNodeId: 'A'});
  h.result.setActive(false);
  h.result.update([], []);
  assert.equal(diagram.getModel().nodes.length, 0);
  assert.equal(diagram.getState().selectedNodeId, null);
  h.result.update(previewFixture.nodes, previewFixture.edges);
  h.result.setActive(true);
  assert.equal(diagram.getModel().nodes.length, 3);
  assert.equal(diagram.getState().selectedNodeId, null);
  assert.equal(h.controllers.length, 1);
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls)), [['fit', {initial: true}], ['setActive', false], ['setActive', true]]);
  h.result.destroy();
  assert.equal(h.container.children.length, 0);

  const assessed = mountUi({nodes: [], edges: [], options: {}});
  assert.equal(assessed.result, null);
  assert.match(assessed.container.textContent, /No architecture elements/);
});

test('refreshing the selected relationship restores focus to its surviving inspector action', () => {
  const h = mountUi(previewFixture), diagram = h.controller;
  diagram.emit({...diagram.getState(), selectedEdgeId: 'stable-ab'});
  h.button('Select target').focus();
  h.result.update(previewFixture.nodes, [{...previewFixture.edges[0], previewEvidence: []}]);
  assert.ok(h.document.activeElement === h.button('Select target'), 'the target action retains keyboard focus');
  assert.doesNotMatch(h.container.querySelector('.impact-map-details').textContent, /Shared process/);
  h.result.update(previewFixture.nodes, []);
  assert.equal(h.document.activeElement, null, 'a removed action has no surviving control to focus');
});

test('preview queues hidden updates, retains omission counts and disposes its mounted workbench', () => {
  const h = mountUi(previewFixture), diagram = h.controller;
  const expanded = Array.from({length: 83}, (_, i) => ({...previewFixture.nodes[0], nodeCode: `N${i}`, sourceOrder: i}));
  assert.equal(typeof h.result.setActive, 'function');
  h.result.setActive(false);
  h.result.update(expanded, []);
  assert.equal(diagram.getModel().nodes.length, 3);
  h.result.setActive(true);
  assert.equal(diagram.getModel().nodes.length, 80);
  assert.match(h.container.querySelector('.impact-map-status').textContent, /3 lower-priority elements are omitted/);
  h.result.destroy();
  h.result.update(previewFixture.nodes, previewFixture.edges);
  h.result.destroy();
  assert.deepEqual(h.container.children, []);
  assert.equal(h.document.listeners.get('fullscreenchange').size, 0);
  assert.deepEqual(JSON.parse(JSON.stringify(diagram.calls)), [['fit', {initial: true}], ['setActive', false], ['setActive', true], ['destroy']]);
});

test('Explorer keeps the display origin, hop distance and exact directed relation evidence distinct', () => {
  const origins = [];
  const h = mountUi({options: {explorer: true, originCode: 'A', onUseAsOrigin: code => origins.push(code)}, nodes: [
    {nodeCode: 'Z', title: 'The returned element', taxonomySheet: 'CR', relevance: 0, hopDistance: null, includedBecause: 'Exact reason',
      nodeEvidence: {source: 'SELECTED_RELATION_ENDPOINT', commitId: 'node-revision', presentInSelectedModel: false}},
    {nodeCode: 'B', title: 'Another element', taxonomySheet: 'UA', relevance: null, hopDistance: 2},
  ], edges: [
    {relationId: 21, sourceCode: 'Z', targetCode: 'A', relationType: 'USES', propagatedRelevance: 0, hopDistance: 1,
      evidence: {commitId: 'edge-revision', causationId: 'decision-21', provenance: 'MANUAL', status: 'ACCEPTED', confidence: 0}},
    {relationId: 22, sourceCode: 'Z', targetCode: 'A', relationType: 'USES', propagatedRelevance: null, hopDistance: 1},
    {sourceCode: 'Z', targetCode: 'A', relationType: 'USES', propagatedRelevance: null, hopDistance: 1,
      evidence: {commitId: 'other-revision'}},
    {sourceCode: 'Z', targetCode: 'A', relationType: 'USES', propagatedRelevance: null, hopDistance: 1,
      evidence: {commitId: 'third-revision'}},
  ]});
  const diagram = h.controller;
  const scene = diagram.getScene();
  const origin = scene.nodes.find(node => node.id === 'A');
  const returned = scene.nodes.find(node => node.id === 'Z');
  assert.equal(origin.relevance, null);
  assert.equal(origin.hopDistance, 0);
  assert.equal(origin.nodeEvidence, null);
  assert.equal(returned.relevance, 0);
  assert.equal(returned.hopDistance, null);
  assert.equal(returned.nodeEvidence.presentInSelectedModel, false);
  assert.equal(diagram.getModel().edges.length, 4);
  const [first, second, third, fourth] = diagram.getModel().edges;
  assert.equal(first.id, 'relation:21');
  assert.equal(first.source, 'Z');
  assert.equal(first.target, 'A');
  assert.equal(first.propagatedRelevance, 0);
  assert.equal(second.propagatedRelevance, null);
  assert.equal(first.hopDistance, 1);
  assert.notEqual(third.id, fourth.id);
  assert.notEqual(first.path, second.path);

  const layerSelect = h.container.querySelector('.impact-map-layer-select');
  assert.equal(layerSelect.getAttribute('aria-label'), 'Jump to layer');
  assert.ok(layerSelect.children.some(option => option.value === 'UA'));
  layerSelect.value = 'UA';
  layerSelect.fire('change');
  assert.deepEqual(diagram.calls.at(-1), ['frameLayer', 'UA']);

  const details = h.container.querySelector('.impact-map-details');
  diagram.emit({...diagram.getState(), selectedNodeId: 'A'});
  assert.match(details.textContent, /Display-only query origin/);
  assert.doesNotMatch(details.textContent, /0%|Local match/);
  diagram.emit({...diagram.getState(), selectedNodeId: 'Z'});
  for (const value of ['0%', 'Exact reason', 'node-revision', 'No', 'Not recorded']) {
    assert.ok(details.querySelectorAll('dd').some(field => field.textContent === value), value);
  }
  h.container.querySelector('.impact-map-related-item').fire('click');
  assert.deepEqual(diagram.calls.at(-1), ['select', null, 'relation:21']);
  diagram.emit({...diagram.getState(), selectedNodeId: null, selectedEdgeId: first.id});
  for (const value of ['Z → A', 'edge-revision', 'decision-21', 'MANUAL', 'ACCEPTED', '0%', 'Hop 1']) {
    assert.ok(details.textContent.includes(value), value);
  }
  diagram.emit({...diagram.getState(), selectedNodeId: null, selectedEdgeId: second.id});
  assert.doesNotMatch(details.textContent, /0%|edge-revision|decision-21/);
  assert.match(details.textContent, /Not recorded/);
  assert.deepEqual(h.graphSelections, []);
  assert.deepEqual(h.graphOpens, []);
  assert.deepEqual(h.document.events, []);
  assert.deepEqual(origins, []);
  diagram.emit({...diagram.getState(), selectedNodeId: 'Z', selectedEdgeId: null});
  h.button('Use as query origin').fire('click');
  assert.deepEqual(origins, ['Z']);
});

test('live perspective filters retain compact card positions from the admitted universe', () => {
  const full = previewFixture.nodes;
  const relevant = full.slice(1);
  const h = mountUi({...previewFixture, nodes: relevant, edges: [], options: {preview: true, layoutNodes: full}});
  const initial = h.controller.getModel().nodes.map(({id, x, y, height}) => [id, x, y, height]);
  assert.ok(initial.every(([, , , height]) => height < 86));
  h.result.update(full, previewFixture.edges, {layoutNodes: full});
  const overview = h.controller.getModel().nodes.filter(node => node.id !== 'A').map(({id, x, y, height}) => [id, x, y, height]);
  assert.deepEqual(overview, initial);
  h.result.update(relevant, [], {layoutNodes: full});
  assert.deepEqual(h.controller.getModel().nodes.map(({id, x, y, height}) => [id, x, y, height]), initial);
});

test('the historical 20/16/7 workload still fits its whole scene at 781 pixels', () => {
  const {api} = loadApi();
  const fixture = JSON.parse(readFileSync(new URL(
    '../../taxonomy-app/src/test/resources/ui/seven-layer-impact-map.json', import.meta.url), 'utf8'));
  const nodes = api.normalizeNodes(fixture.nodes);
  const edges = api.normalizeEdges(fixture.edges, new Map(nodes.map(node => [node.id, node])));
  const scene = api.layoutScene({nodes, edges});
  assert.deepEqual([scene.nodes.length, scene.edges.length, scene.layers.length], [20, 16, 7]);
  const fit = api.calculateFitTransform(scene.bounds, {width: 781, height: 620}, {
    padding: 34, minimumScale: 0.01, maximumScale: 1.25
  });
  assert.ok(fit.scale < 0.5, 'the fixture requires a zoomed-out full-scene view');
  assert.ok(fit.left >= 33 && fit.right <= 748 && fit.top >= 33 && fit.bottom <= 587);
});
