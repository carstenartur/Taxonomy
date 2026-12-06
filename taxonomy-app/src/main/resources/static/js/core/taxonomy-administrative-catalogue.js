/* Optional reference catalogue. Repository selection and architecture generation have separate lifetimes. */
(() => {
    'use strict';
    const byId = id => document.getElementById(id);
    const selector = byId('analysisAdministrativeCatalogue');
    if (!selector) return;
    const t = key => window.TaxonomyI18n.t('analysis.administration.' + key);
    const host = byId('analysisAdministrativeSources');
    const browser = byId('administrativeCatalogueBrowser');
    const tree = byId('administrativeCatalogueTree');
    const message = byId('administrativeCatalogueStatus');
    const reload = byId('administrativeCatalogueReload');
    const upload = byId('administrativeCatalogueImport');
    const file = byId('administrativeCatalogueFile');
    let ownsScope = window.TaxonomyApiClient.captureWorkspaceSource();
    let selectedFile = null;
    let reading = null;
    let importing = null;
    const element = (tag, text) => {
        const node = document.createElement(tag);
        if (text) node.textContent = text;
        return node;
    };
    const details = label => {
        const node = element('details');
        node.className = 'ms-2 my-1';
        node.append(element('summary', label));
        return node;
    };
    function restore(revision) {
        if (revision && !Array.from(selector.options).some(option => option.value === revision)
                && /^[0-9a-f]{40}$/.test(revision))
            selector.add(new Option(t('importRevision') + ' · ' + revision,revision));
        selector.value = revision || '';
    }
    function card(s, terms = []) {
        const node = details(s.title + ' · ' + s.externalId);
        const roles = s.responsibilities.map(r => t(r.level) + ' · ' + t(r.role)).join(', ');
        const sourceLink = element('a', s.publisher);
        sourceLink.href = s.sourceUri;
        sourceLink.target = '_blank';
        sourceLink.rel = 'noopener noreferrer';
        node.append(sourceLink, element('p', [s.scheme,s.jurisdiction,s.version,
            t('release') + ' ' + s.releaseStatus,roles].filter(Boolean).join(' · ')));
        if (terms.length) node.append(element('p',t('terms') + ' · ' + terms.join(', ')));
        if (s.replacements?.length) node.append(element('p',t('successors') + ' · ' + s.replacements.join(', ')));
        if (s.attributes) for (const [key,value] of Object.entries(s.attributes))
            node.append(element('div',key + ' · ' + value));
        if (s.model) {
            const nodes = new Map(s.model.nodes.map(n => [n.id, n]));
            const model = details(t('modelExcerpt'));
            const elements = details(t('modelNodes') + ' (' + nodes.size + ')');
            for (const n of nodes.values()) {
                elements.append(element('div', [n.name, n.type, n.id].join(' · ')));
            }
            const relations = details(t('modelEdges') + ' (' + s.model.edges.length + ')');
            for (const edge of s.model.edges) {
                const from = nodes.get(edge.source), to = nodes.get(edge.target);
                const relation = details([from.name, edge.type, to.name].join(' · '));
                relation.append(element('div', edge.id), element('div', t('modelFrom') + ' · ' + from.id),
                    element('div', t('modelTo') + ' · ' + to.id));
                for (const [key, value] of Object.entries(edge.qualifiers || {}))
                    relation.append(element('div', key + ' · ' + value));
                relations.append(relation);
            }
            model.append(elements, relations);
            node.append(model);
        }
        if (s.sourceSha256) node.append(element('code','SHA-256 · ' + s.sourceSha256));
        for (const x of s.crosswalks || []) {
            const mapping = details(t('mapping') + ' · ' + x.code + ' ' + x.targetTitle);
            mapping.append(element('p',x.relation + ' · ' + x.mappingRevision + ' · ' + x.status),
                element('p',x.rationale),element('div','UUID · ' + x.uuid),
                element('code','C3 SHA-256 · ' + x.workbookSha256));
            node.append(mapping);
        }
        return node;
    }
    function render(revision, matches) {
        if (!host) return;
        host.replaceChildren();
        host.hidden = !revision;
        if (!revision) return;
        host.append(element('h3',t('matches')),element('p',t('contextHint') + ' · ' + revision));
        if (!matches?.length) host.append(element('p',t('noMatches')));
        for (const m of matches || []) host.append(card(m.source,m.matchedTerms));
    }
    function branch(nodes, parent, key, label) {
        if (!nodes.has(key)) {
            const node = details(label);
            parent.append(node);
            nodes.set(key,[node,new Map()]);
        }
        return nodes.get(key);
    }
    function showTree(sources) {
        tree.replaceChildren();
        const groups = new Map();
        for (const row of sources) {
            const levels = new Set(row.responsibilities.map(r => r.level));
            if (!levels.size) levels.add('UNSPECIFIED');
            for (const level of levels) {
                const [l,schemes] = branch(groups,tree,level,t(level));
                const [s,kinds] = branch(schemes,l,row.scheme,row.scheme);
                const [k] = branch(kinds,s,row.kind,t(row.kind));
                k.append(card(row));
            }
        }
    }
    async function load() {
        reading?.abort();
        const request = new AbortController();
        reading = request;
        message.textContent = '';
        tree.replaceChildren();
        try {
            const pin = window.AnalysisApi.captureAdministrativeScope();
            const available = await window.AnalysisApi.administrativeRevisions(pin, request.signal);
            if (request.signal.aborted || !pin.isCurrent()) return;
            const revisions = available.recentImports || [available.importedHead];
            for (const pin of revisions) {
                if (pin && !/^0+$/.test(pin) && !Array.from(selector.options).some(o => o.value === pin))
                    selector.add(new Option(t('importRevision') + ' · ' + pin,pin));
            }
            const revision = selector.value || available.bundledRevision || 'bundled-1';
            const rows = await window.AnalysisApi.administrativeSources(revision, pin, request.signal);
            if (!request.signal.aborted && pin.isCurrent()) showTree(rows);
        } catch (error) {
            if (!request.signal.aborted && error.code !== 'ABORTED')
                message.textContent = t('loadFailure') + ' ' + (error.status || '');
        } finally {
            if (reading === request) reading = null;
        }
    }
    function clearFile() {
        selectedFile = null;
        if (file) file.value = '';
        importing?.abort();
        importing = null;
        if (upload) upload.disabled = false;
    }
    file?.addEventListener('change', () => {
        importing?.abort();
        importing = null;
        upload.disabled = false;
        selectedFile = null;
        const input = file.files?.[0];
        if (!input) return;
        try {
            selectedFile = {input, pin:window.AnalysisApi.captureAdministrativeScope()};
            message.textContent = '';
        } catch (error) {
            clearFile();
            message.textContent = t('importFailure');
        }
    });
    upload?.addEventListener('click', async () => {
        const selected = selectedFile;
        if (!selected || selected.input !== file.files?.[0] || !selected.pin.isCurrent()) {
            clearFile();
            message.textContent = t('chooseFile');
            return;
        }
        const eira = /\.xml$/i.test(selected.input.name || '') || ['application/xml','text/xml'].includes(selected.input.type);
        if (eira && selected.input.size !== 4983651) { message.textContent = t('eiraEdition'); return; }
        if (!eira && selected.input.size > 2097152) { message.textContent = t('tooLarge'); return; }
        if (importing) return;
        const request = new AbortController();
        importing = request;
        upload.disabled = true;
        try {
            const current = await window.AnalysisApi.administrativeRevisions(selected.pin, request.signal);
            if (request.signal.aborted || !selected.pin.isCurrent()) return;
            const send = eira ? window.AnalysisApi.importAdministrativeEira : window.AnalysisApi.importAdministrativeFim;
            const result = await send(current.importedHead, selected.input,
                selected.pin, request.signal);
            if (request.signal.aborted || !selected.pin.isCurrent()) return;
            selectedFile = null;
            file.value = '';
            restore(result.importedHead);
            selector.dispatchEvent(new Event('change',{bubbles:true}));
        } catch (error) {
            if (!request.signal.aborted && selected.pin.isCurrent() && error.code !== 'ABORTED')
                message.textContent = t('importFailure') + ' ' + (error.status || '');
        } finally {
            if (importing === request) {
                importing = null;
                upload.disabled = false;
            }
        }
    });
    browser?.addEventListener('toggle', () => { if (browser.open) load(); });
    reload?.addEventListener('click',load);
    selector.addEventListener('change',() => {
        render(null,[]);
        if (browser.open) load();
    });
    function sourceChanged() {
        if (ownsScope()) return;
        ownsScope = window.TaxonomyApiClient.captureWorkspaceSource();
        clearFile();
        reading?.abort();
        reading = null;
        message.textContent = '';
        for (const option of Array.from(selector.options)) if (/^[0-9a-f]{40}$/.test(option.value)) option.remove();
        render(null,[]);
        tree.replaceChildren();
        if (browser.open) load();
    }
    for (const event of ['taxonomy:architecture-scope-changed', 'taxonomy:repository-context-changed', 'taxonomy:analysis-source-ready'])
        document.addEventListener(event, sourceChanged);
    window.TaxonomyAdministrativeCatalogue = {render,restore};
})();
