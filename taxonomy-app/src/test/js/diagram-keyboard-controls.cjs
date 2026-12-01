const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = readFileSync(path.resolve(__dirname, '../../main/resources/static/js/core/taxonomy-views.js'), 'utf8');

function fixture(canvas = false) {
    const document = {activeElement: null, createElement: tag => element(tag)};
    function element(tag = 'g') {
        return {tagName: tag, attributes: {}, children: [], listeners: {}, textContent: '',
            setAttribute(k, v) {this.attributes[k] = String(v);},
            getAttribute(k) {return this.attributes[k] ?? null;},
            removeAttribute(k) {delete this.attributes[k];},
            appendChild(child) {child.parentNode = this; this.children.push(child); return child;},
            insertBefore(child, sibling) {child.parentNode = this; this.children.splice(this.children.indexOf(sibling), 0, child);},
            addEventListener(k, v) {this.listeners[k] = v;},
            contains(child) {return child === this || this.children.some(e => e.contains(child));},
            focus() {document.activeElement = this;},
            classList: {add() {}}};
    }
    function transform(x = 0, y = 0, k = 1) {
        return {x, y, k, translate: (dx, dy) => transform(x + dx * k, y + dy * k, k), scale: factor => transform(x, y, k * factor)};
    }
    const graphSelections = [];
    const context = {window: {TaxonomyGraph:{selectNode:code=>graphSelections.push(code)}}, document, TaxonomyI18n: {t: key => key}, d3: {zoomIdentity: transform()}};
    // Access internal production helpers in this VM only; no test API ships to the browser.
    vm.runInNewContext(source.replace('window.TaxonomyViews = {',
        'window.testHelpers = {navigation: typeof createDiagramNavigation === "function" ? createDiagramNavigation : null, controls: typeof createDiagramControls === "function" ? createDiagramControls : null, zoom: typeof installDiagramZoomControls === "function" ? installDiagramZoomControls : null}; window.TaxonomyViews = {'), context);
    const container = element('div'); const surface = element(canvas ? 'canvas' : 'svg'); container.appendChild(surface);
    const root = {data: {code: 'BP', name: 'Business Processes'}, children: []};
    const child = {data: {code: 'BP-1000', name: 'Processes', description: 'Recorded description'}, parent: root}; root.children.push(child);
    const other = {data: {code: 'BR', name: 'Business Roles'}};
    const entries = [root, child, other].map(node => ({node, element: canvas ? surface : element()}));
    if (!canvas) entries.forEach(e => surface.appendChild(e.element));
    const activations = []; const changes = [];
    assert.equal(typeof context.window.testHelpers.navigation, 'function', 'Diagram navigation must exist');
    const nav = context.window.testHelpers.navigation(container, surface, {scores: {'BP-1000': 70},
        activate: n => activations.push(n.data.code), canvas, change: n => changes.push(n.data.code)});
    nav.update(entries);
    function key(key, target = document.activeElement || surface) {
        let prevented = false; let stopped = false;
        surface.listeners.keydown({key, target, preventDefault() {prevented = true;}, stopPropagation() {stopped = true;}});
        return {prevented, stopped};
    }
    return {document, window: context.window, container, surface, entries, nav, key, activations, changes, graphSelections, helpers: context.window.testHelpers};
}

test('SVG nodes form one tab stop and keyboard navigation reaches every visible node', () => {
    const f = fixture();
    assert.deepEqual(f.entries.map(e => e.element.getAttribute('tabindex')), ['0', '-1', '-1']);
    f.entries[0].element.focus();
    assert.equal(f.key('ArrowDown').prevented, true);
    assert.equal(f.document.activeElement, f.entries[1].element);
    assert.match(f.entries[1].element.getAttribute('aria-label'), /BP-1000.*Processes.*70%.*Recorded description/);
    f.key('End'); assert.equal(f.document.activeElement, f.entries[2].element);
    f.key('Home'); assert.equal(f.document.activeElement, f.entries[0].element);
    f.key('Enter'); f.key(' ');
    assert.deepEqual(f.activations, ['BP', 'BP']);
    assert.equal(f.key('Tab').prevented, false);
    assert.equal(f.surface.getAttribute('role'), 'group');
});

test('collapsing a branch restores focus to its visible parent and removes stale tab stops', () => {
    const f = fixture(); f.entries[1].element.focus(); f.key('ArrowUp'); f.key('ArrowDown');
    f.entries[0].node._children = f.entries[0].node.children; f.entries[0].node.children = null;
    f.nav.update([f.entries[0], f.entries[2]]);
    assert.equal(f.document.activeElement, f.entries[0].element);
    assert.equal(f.entries[1].element.getAttribute('tabindex'), '-1');
    assert.equal(f.entries[1].element.getAttribute('aria-hidden'), 'true');
    assert.equal(f.entries[0].element.getAttribute('aria-expanded'), 'false');
    assert.equal(f.entries[2].element.getAttribute('aria-expanded'), null);
});

test('a renderer refresh preserves the active code without stealing focus from controls', () => {
    const f = fixture(); f.entries[0].element.focus(); f.key('End');
    f.document.activeElement = {tagName: 'button'};
    f.nav.update(f.entries);
    assert.equal(f.document.activeElement.tagName, 'button');
    assert.deepEqual(f.entries.map(e => e.element.getAttribute('tabindex')), ['-1', '-1', '0']);
});

test('a complete renderer replacement restores focus to the previously active taxonomy code', () => {
    const f = fixture(); f.entries[0].element.focus(); f.key('End');
    f.container._taxRestoreNodeFocus = true;
    f.document.activeElement = null;
    const replacement = f.helpers.navigation(f.container, f.surface, {scores: {}, activate() {}});
    replacement.update(f.entries);
    assert.equal(f.document.activeElement, f.entries[2].element);
    assert.equal(f.container._taxRestoreNodeFocus, false);
});

test('a removed active node restores focus to its surviving ancestor after hierarchy replacement', () => {
    const f = fixture();
    f.nav.update([f.entries[2], f.entries[0], f.entries[1]]);
    f.entries[0].element.focus(); f.key('End');
    f.container._taxRestoreNodeFocus = true;
    f.document.activeElement = null;
    const replacement = f.helpers.navigation(f.container, f.surface, {scores: {}, activate() {}});
    replacement.update([f.entries[2], f.entries[0]]);
    assert.equal(f.document.activeElement, f.entries[0].element,
        'Filtering away the selected descendant must keep its surviving branch, even when another root comes first');
});

test('Canvas has one keyboard target with a readable current node and branch activation', () => {
    const f = fixture(true); f.surface.focus();
    assert.equal(f.surface.getAttribute('tabindex'), '0');
    f.key('ArrowDown'); assert.match(f.surface.getAttribute('aria-label'), /BP-1000.*70%/);
    f.key('Home'); f.key(' '); assert.deepEqual(f.activations, ['BP']);
    f.key('End'); assert.match(f.surface.getAttribute('aria-label'), /BR.*Business Roles/);
    assert.equal(f.surface.getAttribute('aria-expanded'), null);
});

test('returning focus to Canvas keeps the selected node', () => {
    const f = fixture(true); f.surface.focus(); f.key('End');
    f.surface.listeners.focusin({target: f.surface});
    assert.match(f.surface.getAttribute('aria-label'), /BR.*Business Roles/);
});

test('local controls expose labeled native buttons and invoke only their supplied diagram actions', () => {
    const f = fixture(); const calls = [];
    const controls = f.helpers.controls(f.container, f.surface, [
        {key: 'views.diagram.zoomIn', run: () => calls.push('in')},
        {key: 'views.diagram.fit', run: () => calls.push('fit')},
        {key: 'views.diagram.reset', run: () => calls.push('reset')}
    ], 'views.diagram.keyboard');
    const buttons = controls.children.filter(e => e.tagName === 'button');
    assert.equal(buttons.length, 3);
    for (const button of buttons) {assert.equal(button.getAttribute('type'), 'button'); button.listeners.click();}
    assert.deepEqual(calls, ['in', 'fit', 'reset']);
    assert.equal(controls.getAttribute('aria-label'), 'views.diagram.controls');
    assert.ok(f.surface.getAttribute('aria-describedby'));
});

test('zoom controls fit content to the local viewport and reset the D3 transform', () => {
    const f = fixture(); f.container.clientWidth = 432;
    assert.equal(typeof f.helpers.zoom, 'function', 'Local zoom controls must exist');
    const calls = []; const zoom = {scaleBy() {}, transform() {}};
    const selection = {call(...args) {calls.push(args);}};
    f.helpers.zoom(f.container, f.surface, selection, zoom, () => ({x: -50, y: -20, width: 800, height: 400}));
    const buttons = f.container.children[0].children.filter(e => e.tagName === 'button');
    buttons[0].listeners.click(); buttons[1].listeners.click(); buttons[2].listeners.click(); buttons[3].listeners.click();
    assert.equal(calls[0][0], zoom.scaleBy); assert.equal(calls[0][1], 1.25);
    assert.equal(calls[1][1], 0.8);
    assert.equal(calls[2][0], zoom.transform);
    assert.deepEqual({x: calls[2][1].x, y: calls[2][1].y, k: calls[2][1].k}, {x: 41, y: 26, k: 0.5});
    assert.deepEqual({x: calls[3][1].x, y: calls[3][1].y, k: calls[3][1].k}, {x: 0, y: 0, k: 1});
});

test('fit includes a tall visible taxonomy instead of clipping it at the old ten-percent zoom floor', () => {
    const f = fixture(); f.container.clientWidth = 432;
    const calls = []; const selection = {call(...args) {calls.push(args);}};
    f.helpers.zoom(f.container, f.surface, selection, {scaleBy() {}, transform() {}},
        () => ({x: 0, y: 0, width: 1200, height: 8000}));
    f.container.children[0].children[2].listeners.click();
    assert.equal(calls[0][1].k, 0.046);
    assert.equal(calls[0][1].y + 8000 * calls[0][1].k, 384);
});

function measuredDiagramViewport(f, {scrolled = false, windowHeight = 1000} = {}) {
    const rectangle = (left, top, width, height) => ({left, top, right: left + width, bottom: top + height, width, height});
    const viewport = {parentElement: null, clientWidth: 500, clientHeight: 800, clientLeft: 0, clientTop: 0,
        getBoundingClientRect: () => rectangle(20, 100, 500, 800)};
    const toolbar = {getBoundingClientRect: () => rectangle(20, 100, 500, 120)};
    Object.assign(f.window, {innerWidth: 1200, innerHeight: windowHeight,
        getComputedStyle: node => node === viewport
            ? {overflowX: 'auto', overflowY: 'auto'} : {overflowX: 'visible', overflowY: 'visible'}});
    Object.assign(f.container, {parentElement: viewport, clientWidth: 500,
        getBoundingClientRect: () => rectangle(20, 100, 500, 3120),
        querySelector: selector => selector === '.tax-diagram-controls' ? toolbar : null});
    Object.assign(f.surface, {parentElement: f.container,
        getBoundingClientRect: () => rectangle(scrolled ? -180 : 20, scrolled ? -280 : 220, 2000, 3000)});
}

for (const canvas of [false, true]) test(`${canvas ? 'Canvas' : 'SVG'} fit uses the measured visible area below its toolbar`, () => {
    const f = fixture(canvas); measuredDiagramViewport(f);
    const calls = [];
    f.helpers.zoom(f.container, f.surface, {call(...args) {calls.push(args);}}, {scaleBy() {}, transform() {}},
        () => ({x: 0, y: 0, width: 200, height: 1000}), canvas);
    f.container.children[0].children[2].listeners.click();
    const fitted = calls[0][1];
    assert.deepEqual({x: fitted.x, y: fitted.y, k: fitted.k}, {x: 16, y: 16, k: 0.648});
    assert.equal(220 + fitted.y + 1000 * fitted.k, 884,
        'The fitted content uses the 680px visible surface with a 16px gutter at each edge');
});

test('fit keeps wide content inside the diagram when the scrollport includes card padding', () => {
    const f = fixture(); measuredDiagramViewport(f);
    // The 500px scrollport has 16px of card padding on each side.
    f.container.clientWidth = 468;
    f.container.getBoundingClientRect = () => ({left: 36, right: 504, top: 100, bottom: 3220});
    f.surface.getBoundingClientRect = () => ({left: 36, right: 2036, top: 220, bottom: 3220});
    const calls = [];
    f.helpers.zoom(f.container, f.surface, {call(...args) {calls.push(args);}}, {transform() {}},
        () => ({x: 0, y: 0, width: 1000, height: 100}));
    f.container.children[0].children[2].listeners.click();
    const fitted = calls[0][1];
    assert.equal(fitted.x, 16);
    assert.equal(fitted.x + 1000 * fitted.k, f.container.clientWidth - 16);
});

test('fit and zoom target the visible scrolled diagram rather than its off-screen origin', () => {
    const f = fixture(); measuredDiagramViewport(f, {scrolled: true});
    const calls = [];
    f.helpers.zoom(f.container, f.surface, {call(...args) {calls.push(args);}}, {scaleBy() {}, transform() {}},
        () => ({x: 0, y: 0, width: 200, height: 1000}));
    const buttons = f.container.children[0].children;
    buttons[2].listeners.click();
    const fitted = calls[0][1];
    assert.deepEqual({x: fitted.x, y: fitted.y, k: fitted.k}, {x: 216, y: 516, k: 0.648});
    buttons[0].listeners.click();
    assert.deepEqual(Array.from(calls[1][2]), [450, 840],
        'Zoom is centered in the visible surface, accounting for both scroll axes and the sticky toolbar');
});

test('fit respects the browser viewport when the local scroll area extends below the window', () => {
    const f = fixture(); measuredDiagramViewport(f, {windowHeight: 600});
    const calls = [];
    f.helpers.zoom(f.container, f.surface, {call(...args) {calls.push(args);}}, {scaleBy() {}, transform() {}},
        () => ({x: 0, y: 0, width: 200, height: 1000}));
    f.container.children[0].children[2].listeners.click();
    assert.equal(calls[0][1].k, 0.348);
    assert.equal(220 + calls[0][1].y + 1000 * calls[0][1].k, 584);
});

for (const canvas of [false, true]) test(`intentional ${canvas ? 'Canvas' : 'SVG'} selection reaches the graph without replay on render`, () => {
    const f = fixture(canvas);
    assert.deepEqual(f.graphSelections, [], 'Initial layout is not a user selection');
    f.nav.selectNode(f.entries[1].node);
    assert.equal(f.graphSelections.at(-1), 'BP-1000');
    const count = f.graphSelections.length;
    f.nav.update(f.entries);
    assert.equal(f.graphSelections.length, count, 'Restoring layout must not issue graph work');
    if (!canvas) f.entries[1].element.focus();
    f.key('End');
    assert.equal(f.graphSelections.at(-1), 'BR');
});

function tooltipFixture() {
    const elements = new Map(), windowEvents = new EventTarget(), documentEvents = new EventTarget();
    const document = {activeElement: null,
        getElementById: id => elements.get(id) || null,
        createElement: () => ({style: {}}),
        body: {appendChild(element) {elements.set(element.id, element);}},
        addEventListener: documentEvents.addEventListener.bind(documentEvents)};
    const window = {innerWidth: 1366, addEventListener: windowEvents.addEventListener.bind(windowEvents)};
    const context = {window, document, TaxonomyI18n: {t: key => key}};
    // Exercise the real hover renderer and public view lifecycle; expose only
    // the private mouse handler in this test realm, never in the shipped API.
    vm.runInNewContext(source.replace('window.TaxonomyViews = {',
        'window.showTooltipForTest = showTooltip; window.TaxonomyViews = {'), context);
    const container = {contains() {return false;}};
    const node = {code: 'BP-1327', name: 'Enable', description: 'Recorded <catalogue> description\nSecond line'};
    function hover() {
        window.showTooltipForTest({pageX: 785, pageY: 976}, node, {'BP-1327': 70});
        return elements.get('tax-d3-tooltip');
    }
    return {window, container, hover,
        prepare: view => window.TaxonomyViews.prepareDiagramContext(container, {analysisKey: 1, view}),
        resize() {window.innerWidth = 390; windowEvents.dispatchEvent(new Event('resize'));},
        navigate() {documentEvents.dispatchEvent(new Event('taxonomy:page-activated'));}};
}

test('a visible diagram hover retains its complete escaped description and score', () => {
    const f = tooltipFixture(), tooltip = f.hover();
    assert.equal(tooltip.style.display, 'block');
    assert.equal(tooltip.style.left, '799px');
    assert.match(tooltip.innerHTML, /BP-1327.*Enable/);
    assert.match(tooltip.innerHTML, /Recorded &lt;catalogue&gt; description<br>Second line/);
    assert.match(tooltip.innerHTML, /70%/);
});

for (const view of ['list', 'tabs', 'summary', 'sunburst', 'tree', 'decision']) {
    test(`preparing the ${view} view dismisses the previous diagram hover`, () => {
        const f = tooltipFixture(), tooltip = f.hover(), content = tooltip.innerHTML;
        f.prepare(view);
        assert.equal(tooltip.style.display, 'none', 'A replaced diagram must not leave a body-level tooltip');
        assert.equal(tooltip.innerHTML, content, 'Dismissal must not alter the catalogue description');
        assert.equal(f.hover(), tooltip, 'The next real hover reuses the same tooltip');
        assert.equal(tooltip.style.display, 'block');
        assert.equal(tooltip.innerHTML, content);
    });
}

for (const change of ['resize', 'navigate']) {
    test(`${change} dismisses stale diagram coordinates without disabling subsequent hover`, () => {
        const f = tooltipFixture(), tooltip = f.hover();
        f[change]();
        assert.equal(tooltip.style.display, 'none', 'A tooltip cannot outlive its viewport or page context');
        assert.equal(f.hover().style.display, 'block');
    });
}
