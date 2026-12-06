/* Print the displayed workbench and its current evidence without changing the graph. */
(function () {
    'use strict';

    const svg = document.getElementById('architectureCanvas');
    const button = document.getElementById('printArchitectureView');
    const fit = document.getElementById('fitArchitecture');
    const target = document.getElementById('architecturePrintDiagram');
    const inventory = document.getElementById('architecturePrintInventory');
    const shell = document.getElementById('architectureCanvasShell');
    if (!svg || !button || !fit || !target) return;

    let sequence = 0;
    let savedSourceSize = null;
    const sourceWidth = '--architecture-print-source-width';
    const sourceHeight = '--architecture-print-source-height';

    function graphBounds() {
        const viewport = svg.querySelector('.architecture-viewport');
        if (!viewport) return null;
        try {
            // getBBox is local to this group; its own D3 pan/zoom does not alter it.
            const bounds = viewport.getBBox();
            return [bounds.x, bounds.y, bounds.width, bounds.height].every(Number.isFinite)
                && bounds.width > 0 && bounds.height > 0 ? bounds : null;
        } catch (error) {
            return null;
        }
    }

    function isReady() {
        return !fit.disabled && Boolean(graphBounds());
    }

    function updateReadiness() {
        button.disabled = !isReady();
        if (button.disabled) target.replaceChildren();
    }

    function preserveSourceSize() {
        if (!shell) return;
        const viewBox = (svg.getAttribute('viewBox') || '').trim().split(/\s+/).map(Number);
        if (viewBox.length !== 4 || !viewBox.every(Number.isFinite)
                || viewBox[2] <= 0 || viewBox[3] <= 0) return;
        if (!savedSourceSize) {
            savedSourceSize = [shell.style.getPropertyValue(sourceWidth), shell.style.getPropertyValue(sourceHeight)];
        }
        // Keep the existing ResizeObserver's source viewport stable during print layout.
        // These properties apply only in print CSS; no live SVG attributes change.
        shell.style.setProperty(sourceWidth, viewBox[2] + 'px');
        shell.style.setProperty(sourceHeight, viewBox[3] + 'px');
    }

    function cleanClone(clone) {
        const nodes = [clone, ...clone.querySelectorAll('*')];
        const ids = new Map();
        const prefix = 'architecture-print-' + (++sequence) + '-';
        nodes.forEach(node => {
            const id = node.getAttribute('id');
            if (id) {
                ids.set(id, prefix + id);
                node.setAttribute('id', prefix + id);
            }
        });
        function references(value) {
            return value.replace(/url\(\s*(['"]?)#([^\s'")]+)\1\s*\)/g,
                (original, quote, id) => ids.has(id) ? 'url(' + quote + '#' + ids.get(id) + quote + ')' : original);
        }
        nodes.forEach(node => {
            node.removeAttribute('tabindex');
            node.removeAttribute('role');
            node.removeAttribute('aria-pressed');
            node.removeAttribute('aria-selected');
            node.getAttributeNames().forEach(name => {
                if (/^on/i.test(name)) { node.removeAttribute(name); return; }
                const value = node.getAttribute(name);
                if ((name === 'href' || name === 'xlink:href') && ids.has(value.slice(1)) && value.startsWith('#')) {
                    node.setAttribute(name, '#' + ids.get(value.slice(1)));
                } else if (name === 'aria-labelledby' || name === 'aria-describedby') {
                    node.setAttribute(name, value.split(/\s+/).map(id => ids.get(id) || id).join(' '));
                } else {
                    node.setAttribute(name, references(value));
                }
            });
            if (String(node.tagName).toLowerCase() === 'style') node.textContent = references(node.textContent);
        });
        clone.setAttribute('role', 'img');
        clone.setAttribute('aria-labelledby', 'architectureTitle architecturePrintScope');
        clone.setAttribute('preserveAspectRatio', 'xMidYMid meet');
    }

    function appendTable(caption, headers, rows, rowIds) {
        if (!rows.length) return;
        const table = document.createElement('table');
        table.createCaption().textContent = caption;
        const heading = table.createTHead().insertRow();
        headers.forEach(label => {
            const th = document.createElement('th');
            th.scope = 'col';
            th.textContent = label;
            heading.append(th);
        });
        const body = table.createTBody();
        rows.forEach((values, index) => {
            const row = body.insertRow();
            if (rowIds) row.id = rowIds[index];
            values.forEach(value => {
                const cell = row.insertCell();
                if (value && typeof value === 'object' && value.href) {
                    const link = document.createElement('a');
                    link.setAttribute('href', '#' + value.href);
                    link.textContent = value.text;
                    cell.append(link);
                } else cell.textContent = value ?? '';
            });
        });
        inventory.append(table);
    }

    function prepareInventory() {
        const model = window.TaxonomySnapshotDiagram?.getModel();
        if (!inventory || !model) return;
        const t = window.TaxonomyI18n.t;
        const detail = key => t('workbench.ui.detail.' + key);
        const german = (document.documentElement?.lang || 'en').toLowerCase().startsWith('de');
        const suffix = german ? 'De' : 'En';
        const terms = model.nodes.filter(n => !n.container && n.catalogueTerm
            && (n.catalogueTerm['description' + suffix] || n.catalogueTerm['aliases' + suffix]?.length));
        const glossary = new Map(terms.map((node, i) => [node.id, 'print-glossary-' + i]));
        const elementIds = model.nodes.map((_, i) => 'print-element-' + i);
        const elements = new Map(model.nodes.map((n, i) => [n.id, elementIds[i]]));
        const termLink = id => glossary.has(id) ? {text: id, href: glossary.get(id)} : id;
        const fields = ['source', 'reference', 'edition'].filter(key => model.nodes.some(node => node.catalogueOrigin?.[key]));
        appendTable(t('workbench.ui.elements'), [detail('element'), detail('title'), detail('layer'),
            ...fields.map(key => t('catalogue.origin.' + key))],
            model.nodes.map(node => [termLink(node.id), node.label, node.type, ...fields.map(key => node.catalogueOrigin?.[key])]), elementIds);
        appendTable(t('workbench.ui.relationships'), [detail('source'), detail('relationship'), detail('target')],
            model.edges.map(edge => [termLink(edge.sourceId), edge.relationType, termLink(edge.targetId)]));
        if (terms.length) appendTable(t('workbench.ui.glossary'),
            [detail('element'), detail('title'), t('workbench.ui.catalogueDescription'), t('workbench.ui.catalogueAliases')],
            terms.map(n => [{text: n.id, href: elements.get(n.id)}, n.catalogueTerm['name' + suffix] || n.label,
                n.catalogueTerm['description' + suffix], (n.catalogueTerm['aliases' + suffix] || []).join(', ')]),
            terms.map(n => glossary.get(n.id)));
    }

    function preparePrint() {
        inventory?.replaceChildren();
        target.replaceChildren();
        if (fit.disabled) return false;
        preserveSourceSize();
        const bounds = graphBounds();
        if (!bounds) return false;
        const clone = svg.cloneNode(true);
        clone.querySelector('.architecture-viewport').removeAttribute('transform');
        cleanClone(clone);
        const margin = 28;
        clone.setAttribute('viewBox', [bounds.x - margin, bounds.y - margin,
            bounds.width + 2 * margin, bounds.height + 2 * margin].join(' '));
        target.replaceChildren(clone);
        prepareInventory();
        return true;
    }

    button.addEventListener('click', function () {
        updateReadiness();
        if (!button.disabled) window.print();
    });
    window.addEventListener('beforeprint', preparePrint);
    window.addEventListener('afterprint', function () {
        inventory?.replaceChildren();
        target.replaceChildren();
        if (shell && savedSourceSize) {
            [sourceWidth, sourceHeight].forEach((property, index) => {
                if (savedSourceSize[index]) shell.style.setProperty(property, savedSourceSize[index]);
                else shell.style.removeProperty(property);
            });
            savedSourceSize = null;
        }
    });
    new MutationObserver(updateReadiness).observe(fit, {attributes: true, attributeFilter: ['disabled']});
    // A retained snapshot can finish loading before its application pane is visible.
    // Recheck geometry when the SVG gains a viewport, without changing its zoom.
    if (typeof ResizeObserver !== 'undefined') new ResizeObserver(updateReadiness).observe(svg);
    updateReadiness();
}());
