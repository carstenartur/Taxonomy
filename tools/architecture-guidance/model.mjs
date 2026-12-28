// Read-only structural observations. A match never certifies a model or approves a proposal.
const matches = (choices, value) => choices.split('/').includes(value);
const valid = value => typeof value === 'string' && value.trim().length > 0;
const distinct = list => [...new Set(list)];
const pending = item => Boolean(item.candidateReview || item.fragmentProposal) ||
    [item.origin,item.status,item.evidence].some(s =>
        /PROPOS|SUGGEST|CANDIDATE|PENDING|LLM_SUPPORTED|REJECT|DRAFT|CONDITIONAL/i.test(s ?? ''));

// The server projects required evidence separately from suggested or conditional alternatives.
// This establishes an observation in the analysis, never acceptance in the target model.
function evidenceKind(rel) {
    if (pending({...rel,origin:null})) return null;
    if (rel.origin === 'TAXONOMY_SEED') return 'catalogue';
    if (rel.origin !== 'LLM_SUPPORTED' || !Array.isArray(rel.requirementEvidence)) return null;
    const required = rel.requirementEvidence.some(edge => {
        if (!edge) return false;
        const {contribution,target,direction,type,evidence} = edge;
        if (!['INCOMING','OUTGOING'].includes(direction) || type !== rel.relationType ||
            evidence?.outcome !== 'VERIFIED' || evidence.necessity !== 'REQUIRED' ||
            evidence.targetId !== target?.id || evidence.alternativeGroup || evidence.condition ||
            contribution?.condition || contribution?.source?.container || target?.container) return false;
        const a = contribution?.source?.id, b = target?.id;
        return direction === 'INCOMING'
            ? b === rel.sourceCode && a === rel.targetCode
            : a === rel.sourceCode && b === rel.targetCode;
    });
    return required ? 'requirement' : null;
}

export function fromAnalysis(profile, view) {
    if (!Array.isArray(view.includedElements)) throw new Error('Analysis elements missing');
    const projection = 'catalogue';
    if (view.candidateReview || view.relationSearchReport?.policy?.startsWith('candidate-review-')) {
        return {projection,nodes:[],edges:[],omitted:['candidateReview']};
    }
    const types = profile.catalogue.types;
    const nodes = [], edges = [], omitted = [];
    const seen = new Map();
    for (const element of view.includedElements) {
        const id = element.nodeCode;
        if (!valid(id) || seen.has(id)) throw new Error('Invalid or duplicate node ' + id);
        const sheet = id.split('-')[0];
        seen.set(id, sheet);
        const names = profile.catalogue.sheets ?? {};
        const actual = Object.hasOwn(names,element.taxonomySheet) ? names[element.taxonomySheet] : element.taxonomySheet;
        if (!Object.hasOwn(types, sheet) || (actual && actual !== sheet) || pending(element)) {
            omitted.push(id);
            continue;
        }
        nodes.push({id, type:types[sheet]});
    }
    const included = new Set(nodes.map(n => n.id));
    for (const rel of view.includedRelationships ?? []) {
        const {sourceCode:source,targetCode:target,relationType:type} = rel;
        const key = [seen.get(source),type,seen.get(target)].join(' ');
        const basis = evidenceKind(rel);
        if (!included.has(source) || !included.has(target) || !basis
                || !Object.hasOwn(profile.catalogue.relations, key)) {
            omitted.push([source,type,target].join(' '));
            continue;
        }
        edges.push({source,type:profile.catalogue.relations[key],target,basis});
    }
    const partial = ['PARTIAL','CANCELLED','FAILED','INCOMPLETE'].includes(view.analysisStatus)
        || view.totalElements > seen.size || view.totalRelationships > (view.includedRelationships?.length ?? 0);
    return {projection,nodes,edges,omitted,partial};
}

export function checkedGraph(model) {
    const types = new Map();
    for (const node of model.nodes) {
        if (!valid(node.id) || !valid(node.type) || types.has(node.id)) throw new Error('Node ' + node.id);
        types.set(node.id,node.type);
    }
    const nodes = model.nodes.filter(node => !pending(node));
    const included = new Set(nodes.map(node => node.id));
    const edges = model.edges.filter(edge => {
        if (!types.has(edge.source) || !types.has(edge.target) || !valid(edge.type)) throw new Error('Invalid edge');
        return !pending(edge) && included.has(edge.source) && included.has(edge.target);
    });
    return {nodes,edges,types,excluded:model.edges.length - edges.length + model.nodes.length - nodes.length};
}

function paths(graph, pattern) {
    const parts = pattern.split(' ');
    let frontier = graph.nodes.filter(n => matches(parts[0],n.type)).map(n => [n.id]);
    // Single-step checks use an edge scan. Keep the start of a path for per-instance constraints.
    for (let i=1; i<parts.length; i+=2) {
        const starts = new Map();
        for (const path of frontier) {
            const id = path.at(-1);
            if (!starts.has(id)) starts.set(id,[]);
            starts.get(id).push(path);
        }
        frontier = [];
        for (const e of graph.edges) {
            if (e.source === e.target || !matches(parts[i],e.type) || !matches(parts[i+1],graph.types.get(e.target))) continue;
            for (const path of starts.get(e.source) ?? []) frontier.push([...path,e.target]);
        }
    }
    return frontier;
}

function cyclic(edges, relation) {
    const targets = new Map(), incoming = new Map();
    for (const edge of edges) {
        if (edge.type !== relation) continue;
        if (!targets.has(edge.source)) targets.set(edge.source,[]);
        targets.get(edge.source).push(edge.target);
        if (!incoming.has(edge.source)) incoming.set(edge.source,0);
        incoming.set(edge.target, (incoming.get(edge.target) ?? 0) + 1);
    }
    const open = [...incoming.keys()].filter(id => !incoming.get(id));
    while (open.length) {
        const id = open.pop();
        incoming.delete(id);
        for (const target of targets.get(id) ?? []) {
            incoming.set(target, incoming.get(target) - 1);
            if (!incoming.get(target)) open.push(target);
        }
    }
    return incoming.size > 0;
}

// Check the vocabulary of the adapter independently of the visible nodes.
// Do not turn an incomplete projection into a negative assessment.
function projectionLimits(catalogue, rule) {
    const types = Object.values(catalogue.types);
    const triples = Object.entries(catalogue.relations).map(([key,verb]) => {
        const [from,,to] = key.split(' ');
        return [catalogue.types[from],verb,catalogue.types[to]];
    });
    function representable(pattern) {
        const parts = pattern.split(' ');
        let active = new Set(types.filter(t => matches(parts[0],t)));
        for (let i=1; i<parts.length; i+=2) {
            active = new Set(triples.filter(([a,r,b]) => active.has(a) &&
                matches(parts[i],r) && matches(parts[i+1],b)).map(([, ,b]) => b));
        }
        return active.size > 0;
    }
    const limits = [...rule.required,...rule.relations].filter(pattern => !representable(pattern));
    for (const constraint of rule.every ?? []) {
        if (!constraint.paths.some(representable)) limits.push(constraint.paths.join(' | '));
    }
    return distinct(limits);
}

export function inspect(profile, model, selected) {
    if (!Array.isArray(selected) || !selected.length) throw new Error('Select at least one view');
    const graph = checkedGraph(model);
    const types = new Set(graph.nodes.map(n => n.type));
    const results = distinct(selected).map(id => {
        const rule = profile.views.find(v => v.id === id);
        if (!rule) throw new Error('Unknown view ' + id);
        const missing = rule.required.filter(t => ![...types].some(type => matches(t,type)));
        const witnesses = [];
        for (const pattern of rule.relations) {
            const found = paths(graph,pattern);
            if (found.length) witnesses.push({pattern,path:found[0]});
            else missing.push(pattern);
        }
        for (const constraint of rule.every ?? []) {
            const found = new Set();
            for (const pattern of constraint.paths) {
                for (const path of paths(graph,pattern)) {
                    if (constraint.position !== 'first') found.add(path.at(-1));
                    if (constraint.position) found.add(path[0]);
                }
            }
            for (const node of graph.nodes) {
                if (node.type === constraint.type && !found.has(node.id)) {
                    missing.push(node.id + ' · ' + constraint.paths.join(' | '));
                }
            }
        }
        for (const kind of rule.acyclic ?? []) {
            if (cyclic(graph.edges, kind)) missing.push('cycle · ' + kind);
        }
        const catalogue = model.projection === 'catalogue';
        const unmapped = catalogue ? projectionLimits(profile.catalogue,rule) : [];
        const incomplete = unmapped.length > 0 || (catalogue && missing.length > 0 &&
            (model.partial || model.omitted?.length > 0));
        const status = rule.manual ? 'manual' : incomplete ? 'inconclusive' : missing.length ? 'gaps' : 'observed';
        const unresolved = status === 'inconclusive' ? missing.filter(item => !unmapped.includes(item)) : [];
        return {id,status,page:rule.page,section:rule.section,missing:incomplete ? [] : missing,
            unmapped,unresolved,witnesses,optional:rule.optional,
            mappings:profile.mappings.filter(m => m.view === id)};
    });
    return {profile:profile.id,edition:profile.edition,excluded:graph.excluded,
        omitted:model.omitted ?? [],results};
}

// Slot bindings can be shared across fragments. Proposals stay outside the accepted graph.
export function compose(profile, requests) {
    const slots = new Map(), edges = new Map();
    for (const {id,bindings} of requests) {
        const f = profile.fragments.find(item => item.id === id);
        if (!f || !bindings || Object.keys(bindings).some(k => !Object.hasOwn(f.slots,k))) throw new Error('Fragment ' + id);
        const instance = new Set();
        for (const [slot,type] of Object.entries(f.slots)) {
            const key = bindings[slot];
            if (!Object.hasOwn(bindings,slot) || !valid(key) || instance.has(key)
                || (slots.has(key) && slots.get(key) !== type)) throw new Error('Slot ' + slot);
            instance.add(key);
            slots.set(key,type);
        }
        for (const link of f.links) {
            const [a,type,b] = link.split(' ');
            const source = bindings[a], target = bindings[b];
            const key = JSON.stringify([source,type,target]);
            if (!edges.has(key)) edges.set(key,{source,type,target,evidence:'proposed',views:[]});
            const entry = edges.get(key);
            entry.views = distinct([...entry.views,f.view]);
        }
    }
    return {nodes:[...slots].map(([id,type]) => ({id,type,evidence:'proposed'})),edges:[...edges.values()]};
}

export function lookup(profile, text) {
    const normalized = ' ' + text.normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]+/gu,' ') + ' ';
    return distinct(profile.search.filter(item => normalized.includes(' ' + item.term + ' ')).flatMap(item => item.codes));
}
