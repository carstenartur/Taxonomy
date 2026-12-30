// Join a standards profile to the existing inventory without changing the C3 release gates.
function check(ok, message) {
    if (!ok) throw new Error(message);
}

const filled = value => typeof value === 'string' && value.trim().length > 0;
const identifier = value => filled(value) && /^[a-z0-9][a-z0-9._-]*$/i.test(value);
const digest = value => typeof value === 'string' && /^[a-f0-9]{64}$/.test(value);
const edgeKey = (source, relation, target) => JSON.stringify([source, relation, target]);

export function prepare(profile, coverage, pack, locks = {}) {
    check(profile.version === 1 && identifier(profile.id) && filled(profile.edition), 'Profile identity');
    const publications = new Map((pack.publications ?? []).map(item => [item.id, item]));
    const pinned = [];
    for (const item of profile.publications) {
        check(identifier(item.id) && !publications.has(item.id), 'Duplicate or invalid publication ' + item.id);
        check([item.publisher, item.title, item.edition, item.url, item.purpose, item.checked,
            item.distribution].every(filled) && /^https:\/\/[a-z0-9.-]+\//i.test(item.url), 'Source metadata ' + item.id);
        const lock = Object.hasOwn(locks, item.id) ? locks[item.id] : undefined;
        if (lock !== undefined) {
            check(lock && lock.url === item.url && lock.edition === item.edition && digest(lock.sha256),
                'Lock mismatch ' + item.id);
            pinned.push({id:item.id, title:item.title, url:item.url, edition:item.edition, sha256:lock.sha256});
        }
        publications.set(item.id, item);
    }
    check(publications.has(profile.framework), 'Missing framework');
    const bound = profile.processes.length > 0;
    if (bound) check(digest(profile.workbookSha256) && coverage.workbookSha256 === profile.workbookSha256
        && pack.workbookSha256.includes(profile.workbookSha256), 'Workbook version');
    if (bound) check(digest(profile.definitionFingerprint)
        && profile.definitionFingerprint === pack.definitionFingerprint, 'Catalogue definition changed');
    const processes = new Map();
    const counts = {};
    const terms = new Map();
    for (const entry of profile.processes) {
        const {code, original, citations, status, uuid} = entry;
        check(identifier(code) && !processes.has(code) && /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/.test(uuid), 'Process identity ' + code);
        const row = coverage.processInventory[code];
        check(row && digest(original.descriptionSha256)
            && ['row', 'descriptionSha256', 'reference', 'source'].every(k => original[k] === row[k]),
            'Source changed ' + code);
        check(['supported','context','conflict','ambiguous','mismatch'].includes(status)
            && filled(entry.note), 'Review ' + code);
        check(citations.length && citations.every(c => publications.has(c.publication)
            && [c.section,c.chapter,c.pages].every(filled)), 'Locator ' + code);
        processes.set(code, entry);
        counts[status] = (counts[status] ?? 0) + 1;
        for (const lang of ['en','de']) {
            check(entry.terms[lang].length && entry.terms[lang].every(filled), 'Search terms ' + code);
            if (!['supported','context'].includes(status)) continue;
            for (const key of entry.terms[lang]) {
                const term = key.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]+/gu,' ').trim();
                check(term.length > 0, 'Empty normalized term');
                if (!terms.has(term)) terms.set(term, new Set());
                terms.get(term).add(code);
            }
        }
    }
    for (const [code,row] of Object.entries(coverage.processInventory)) {
        if (profile.inventoryReferences.includes(row.reference)
                || profile.inventoryPrefixes.some(prefix => row.source?.startsWith(prefix))) {
            check(processes.has(code), 'Missing process review ' + code);
        }
    }
    for (const task of profile.tasks) {
        check(['supported','context'].includes(processes.get(task.process)?.status)
            && [task.activity,task.input,task.output].every(filled) && task.evidence === 'derived',
            'Unreviewed task ' + task.process);
    }

    const remaining = new Map();
    for (const item of pack.entries) {
        const {sourceCode, targetCode, relationType} = item;
        if (!processes.has(targetCode) && !processes.has(sourceCode)) continue;
        for (const [code,uuid] of [[sourceCode,item.sourceUuid],[targetCode,item.targetUuid]]) {
            if (processes.has(code)) check(processes.get(code).uuid === uuid, 'UUID changed ' + code);
        }
        remaining.set(edgeKey(sourceCode, relationType, targetCode), item);
    }
    const levels = {};
    const reviews = profile.relationshipReviews.map(r => {
        const key = edgeKey(r.source, r.relation, r.target);
        const item = remaining.get(key);
        check(item && filled(r.basis), 'Unknown or duplicate relationship ' + key);
        remaining.delete(key);
        check(['proposed','derived','source','approved'].includes(r.level), 'Evidence level ' + key);
        if (r.level === 'source' || r.level === 'approved') {
            check(r.scope === 'direction' && pinned.some(p => p.id === r.publication)
                && filled(r.locator), 'Directional evidence required ' + key);
            if (r.level === 'approved') check(filled(r.reviewer) && filled(r.reviewedOn), 'Approval ' + key);
        } else {
            check(r.scope === 'process-only', 'Unexpected scope ' + key);
        }
        levels[r.level] = (levels[r.level] ?? 0) + 1;
        return {...r, catalogueEvidence:item.evidence};
    });
    check(!remaining.size, 'Missing relationship review ' + [...remaining.keys()].join(', '));
    const search = [...terms.keys()].sort().map(term => ({term, codes:[...terms.get(term)].sort()}));
    const summary = {profile:profile.id, edition:profile.edition, publications:profile.publications.length,
        locked:pinned.length, processes:processes.size, counts, terms:search.length, relationships:reviews.length, levels};
    return {summary, search, reviews, publications:pinned, unresolved:profile.publications
        .filter(p => !pinned.some(row => row.id === p.id)).map(p => p.id)};
}

// One classpath bundle for retrieval, graph evaluation and reproducible offline checks.
export function compile(profile, report) {
    check(report.summary.profile === profile.id && report.summary.edition === profile.edition, 'Profile mismatch');
    const ids = new Set(), groups = new Set(), references = new Set(profile.publications.map(p => p.id));
    const token = part => part.split('/').every(identifier);
    const path = (expr, length) => {
        const parts = expr.split(' ');
        return parts.length >= 3 && parts.length % 2 === 1 && (!length || parts.length === length)
            && parts.every(token);
    };
    const {types,relations:verbs,sheets = {}} = profile.catalogue;
    check(Object.entries(types).every(([root,type]) => identifier(root) && identifier(type))
        && Object.values(sheets).every(root => Object.hasOwn(types,root)), 'Catalogue types');
    for (const [pattern,verb] of Object.entries(verbs)) {
        const [from,relation,to] = pattern.split(' ');
        check(path(pattern,3) && identifier(relation) && identifier(verb)
            && Object.hasOwn(types,from) && Object.hasOwn(types,to), 'Catalogue relation ' + pattern);
    }
    for (const rule of profile.views) {
        check(identifier(rule.id) && !ids.has(rule.id) && filled(rule.title) && filled(rule.section)
            && Number.isInteger(rule.page) && rule.page > 0, 'View ' + rule.id);
        ids.add(rule.id);
        check((rule.manual || rule.required.length > 0) && rule.required.every(token)
            && (rule.acyclic ?? []).every(identifier)
            && rule.optional.every(token) && rule.relations.every(item => path(item,3)), 'Scope ' + rule.id);
        for (const item of rule.every ?? []) {
            check(identifier(item.type) && [undefined,'first','either'].includes(item.position)
                && item.paths.length && item.paths.every(expr => path(expr)), 'Constraint ' + rule.id);
        }
    }
    for (const map of profile.mappings) {
        check(ids.has(map.view) && references.has(map.publication) && references.has(map.basis)
            && [map.pages,map.section,map.hint].every(filled) && map.level === 'guidance', 'Mapping ' + map.view);
    }
    for (const fragment of profile.fragments) {
        check(identifier(fragment.id) && !groups.has(fragment.id) && fragment.evidence === 'proposed'
            && ids.has(fragment.view) && fragment.links.length && fragment.links.every(expr => {
                const [a,,b] = expr.split(' ');
                return path(expr,3) && a !== b && Object.hasOwn(fragment.slots,a) && Object.hasOwn(fragment.slots,b);
            }) && Object.values(fragment.slots).every(identifier), 'Fragment ' + fragment.id);
        groups.add(fragment.id);
    }
    if (profile.sequence) {
        check(ids.has(profile.sequence.view) && ['actor','role','activity','holder','responsibility','order']
            .every(k => identifier(profile.sequence[k])), 'Sequence mapping');
    }
    const {id,edition,name,framework,publications,views,mappings,catalogue,fragments,tasks} = profile;
    const processes = profile.processes.map(({code,uuid,original,status,citations,terms}) =>
        ({code,uuid,original,status,citations,terms}));
    const digests = new Map(report.publications.map(p => [p.id, p.sha256]));
    return {id,edition,name,framework,
        workbookSha256:profile.workbookSha256, definitionFingerprint:profile.definitionFingerprint,
        publications:publications.map(({sha256:ignored,...p}) => ({...p,sha256:digests.get(p.id)})),
        processes,search:report.search,
        catalogue,views,mappings,fragments,tasks,sequence:profile.sequence};
}
