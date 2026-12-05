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
    let generation = 0;
    const source = () => JSON.stringify(window.TaxonomyArchitectureWorkflow?.getScope?.() || {});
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
            selector.add(new Option('FIM · ' + revision,revision));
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
        const id = ++generation, scope = source();
        message.textContent = '';
        tree.replaceChildren();
        try {
            const available = await window.AnalysisApi.administrativeRevisions();
            if (id !== generation || scope !== source()) return;
            const revisions = available.recentImports || [available.importedHead];
            for (const pin of revisions) {
                if (pin && !/^0+$/.test(pin) && !Array.from(selector.options).some(o => o.value === pin))
                    selector.add(new Option('FIM · ' + pin,pin));
            }
            const revision = selector.value || 'bundled-1';
            const rows = await window.AnalysisApi.administrativeSources(revision);
            if (id !== generation || scope !== source()) return;
            showTree(rows);
        } catch (error) {
            if (id === generation && scope === source()) message.textContent = t('loadFailure') + ' ' + (error.status || '');
        }
    }
    upload?.addEventListener('click', async () => {
        if (!file.files?.length) { message.textContent = t('chooseFile'); return; }
        const selected = file.files[0], scope = source(), id = ++generation;
        if (selected.size > 2097152) { message.textContent = t('tooLarge'); return; }
        upload.disabled = true;
        try {
            const current = await window.AnalysisApi.administrativeRevisions();
            if (scope !== source() || id !== generation) return;
            const result = await window.AnalysisApi.importAdministrativeFim(current.importedHead,selected);
            if (scope !== source() || id !== generation) return;
            restore(result.importedHead);
            selector.dispatchEvent(new Event('change',{bubbles:true}));
        } catch (error) {
            if (scope === source() && id === generation) message.textContent = t('importFailure') + ' ' + (error.status || '');
        } finally { upload.disabled = false; }
    });
    browser?.addEventListener('toggle', () => { if (browser.open) load(); });
    reload?.addEventListener('click',load);
    selector.addEventListener('change',() => {
        render(null,[]);
        if (browser.open) load();
    });
    document.addEventListener('taxonomy:repository-context-changed',() => {
        generation++;
        for (const option of Array.from(selector.options).slice(2)) option.remove();
        render(null,[]);
        tree.replaceChildren();
        if (browser.open) load();
    });
    window.TaxonomyAdministrativeCatalogue = {render,restore};
})();
