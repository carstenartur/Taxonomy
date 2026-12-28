import {previewTool, prepare} from './preview.mjs';

// The operator chooses a single authenticated scope outside the model's arguments.
const descriptions = {
    architectureContext: 'Read the selected architecture and its current revision.',
    searchRequirements: 'Find requirements by literal text or ID.',
    searchComponents: 'Find existing architecture elements by literal title or ID.',
    reviewImpact: 'Inspect recorded dependencies and, when available, separate candidate paths for a requirement ID.',
    reviewFindings: 'List recorded realization states that require attention, without running a model.',
    compareCheckpoints: 'Compare requirements, review states and recorded dependency evidence at two reachable Git commits.'
};
const sha = {type:'string', pattern:'^[0-9a-f]{40}$'};
const term = {type:'string', minLength:1, maxLength:200};
const fields = {searchRequirements:{query:term}, searchComponents:{query:term},
    reviewImpact:{requirementId:term}, compareCheckpoints:{before:sha, after:sha}};
const tools = Object.entries(descriptions).map(([name, description]) => {
    const properties = fields[name] ?? {};
    return {name, description, annotations:{readOnlyHint:true, destructiveHint:false},
        inputSchema:{type:'object', properties, required:Object.keys(properties), additionalProperties:false}};
});

function valid(tool, args) {
    if (!args || typeof args !== 'object' || Array.isArray(args)) return false;
    const required = tool.inputSchema.required;
    return Object.keys(args).length === required.length && required.every(key => {
        const value = args[key];
        if (!Object.hasOwn(args, key)) return false;
        const spec = tool.inputSchema.properties[key];
        if (spec.type === 'integer') return Number.isSafeInteger(value) && value >= spec.minimum && value <= spec.maximum;
        return typeof value === 'string' && value.trim().length > 0 &&
            (!spec.maxLength || value.length <= spec.maxLength) &&
            (!spec.pattern || new RegExp(spec.pattern).test(value)) &&
            (!spec.enum || spec.enum.includes(value));
    });
}

const summary = row => ({id:row.id, title:row.title, version:row.version,
    contentHash:row.contentHash, state:row.realization?.state ?? 'UNKNOWN'});
function excerpt(row, query) {
    const source = typeof row.text === 'string' ? row.text : '';
    const index = source.toLowerCase().indexOf(query);
    const start = Math.max(0, index - Math.floor((200 - query.length) / 2));
    return {...summary(row), excerpt:source.slice(start, start + 200)};
}
function limited(rows) {
    return {total:rows.length, truncated:rows.length > 50, rows:rows.slice(0, 50)};
}
function candidatePaths(view, requirementId) {
    const paths = view.impactPaths;
    if (paths == null) return {available:false};
    if (!Array.isArray(paths.candidates) || typeof paths.truncated !== 'boolean') throw Error('Invalid paths');
    const page = limited(paths.candidates.filter(p => p.requirementId === requirementId));
    const rows = page.rows.map(({elementId,dependencyIds,includesUnacceptedRelation}) => {
        if (typeof elementId !== 'string' || typeof includesUnacceptedRelation !== 'boolean' ||
                !Array.isArray(dependencyIds) || !dependencyIds.length || dependencyIds.length > 3 ||
                !dependencyIds.every(id => typeof id === 'string')) throw Error('Invalid path');
        return {elementId,dependencyIds,includesUnacceptedRelation};
    });
    return {available:true, total:page.total, truncated:page.truncated || paths.truncated, rows};
}

// Compare evidence by identity. Neither a changed reviewer nor result order is a model change.
function evidenceDelta(before, after) {
    const index = row => new Map((row?.realization?.reviewed?.dependencies ?? []).map(d => [d.id,d.hash]));
    const stale = row => [...(row?.realization?.changedDependencies ?? [])].sort();
    const left = index(before), right = index(after);
    const added = [...right.keys()].filter(id => !left.has(id)).sort();
    const removed = [...left.keys()].filter(id => !right.has(id)).sort();
    const updated = [...right.keys()].filter(id => left.has(id) && left.get(id) !== right.get(id)).sort();
    const staleBefore = stale(before), staleAfter = stale(after);
    if (!added.length && !removed.length && !updated.length &&
            JSON.stringify(staleBefore) === JSON.stringify(staleAfter)) return null;
    return {added,removed,updated,staleBefore,staleAfter};
}

function compare(before, after) {
    const index = view => new Map(view.requirements.map(row => [row.id, row]));
    const a = index(before), b = index(after);
    const changes = [];
    for (const id of [...new Set([...a.keys(), ...b.keys()])].sort()) {
        const x = a.get(id), y = b.get(id);
        const textChanged = x?.text !== y?.text;
        const evidence = evidenceDelta(x,y);
        if (!x || !y || textChanged || evidence || JSON.stringify(summary(x)) !== JSON.stringify(summary(y))) {
            changes.push({id, textChanged, before:x ? summary(x) : null, after:y ? summary(y) : null, evidence});
        }
    }
    return {before:before.context.commit, after:after.context.commit, ...limited(changes)};
}

export function session(scope, read, preview) {
    const available = typeof preview === 'function' ? [...tools, previewTool] : tools;
    const keys = ['repositoryId','workspaceScopeKey','branch','actor'];
    if (keys.some(k => typeof scope[k] !== 'string' || !scope[k].trim())) throw Error('Missing scope');
    const expected = Object.freeze({...scope});
    let stage = 'new';
    async function checked(commit) {
        const view = await read(commit);
        if (!view?.context || keys.some(k => view.context[k] !== expected[k]) ||
                (commit !== undefined && (view.context.commit !== commit || view.context.writeMode !== 'READ_ONLY' ||
                    view.source !== 'GIT_CHECKPOINT' || view.projectionState !== 'HISTORICAL' || view.mayEdit !== false)) ||
                !Array.isArray(view.requirements) || !Array.isArray(view.dependencies)) {
            throw Error('Scope mismatch');
        }
        return view;
    }
    async function run(name, args) {
        if (name === 'compareCheckpoints') return compare(await checked(args.before), await checked(args.after));
        const view = await checked();
        if (name === previewTool.name) return prepare(view, args, preview);
        const {commit, revision} = view.context;
        const stand = {commit, revision, projectionState:view.projectionState};
        const query = args.query?.trim().toLowerCase();
        const matches = text => String(text ?? '').toLowerCase().includes(query);
        switch (name) {
            case 'architectureContext':
                return {...stand, title:view.architectureTitle, requirements:view.requirements.length,
                    elements:view.dependencies.filter(d => d.kind === 'element').length};
            case 'searchRequirements':
                return {...stand, ...limited(view.requirements.filter(r =>
                    matches(r.id) || matches(r.title) || matches(r.text)).map(row => excerpt(row,query)))};
            case 'searchComponents':
                return {...stand, ...limited(view.dependencies.filter(d =>
                    d.kind === 'element' && (matches(d.title) || matches(d.id))).map(({id,title}) => ({id,title})))};
            case 'reviewImpact': {
                const r = view.requirements.find(row => row.id === args.requirementId);
                if (!r) throw Error('Unknown requirement');
                return {...stand, requirement:summary(r),
                    recorded:r.realization?.reviewed?.dependencies?.map(d => d.id) ?? [],
                    changed:r.realization?.changedDependencies ?? [], candidatePaths:candidatePaths(view,r.id)};
            }
            case 'reviewFindings':
                return {...stand, ...limited(view.requirements.map(summary).filter(r => r.state !== 'COMPLETE'))};
            default: throw Error('Unknown tool');
        }
    }
    return async function dispatch(msg) {
        const id = msg?.id ?? null;
        const fail = (code, message) => ({jsonrpc:'2.0', id, error:{code,message}});
        const ok = result => ({jsonrpc:'2.0', id, result});
        if (msg?.jsonrpc !== '2.0' || typeof msg.method !== 'string')
            return {jsonrpc:'2.0',id:null,error:{code:-32600,message:'Invalid request'}};
        if (!Object.hasOwn(msg, 'id')) {
            if (stage === 'waiting' && msg.method === 'notifications/initialized') stage = 'ready';
            return;
        }
        if (typeof id !== 'string' && !Number.isSafeInteger(id))
            return {jsonrpc:'2.0',id:null,error:{code:-32600,message:'Invalid id'}};
        if (msg.method === 'ping') return ok({});
        if (msg.method === 'initialize' && stage === 'new') {
            if (typeof msg.params?.protocolVersion !== 'string') return fail(-32602,'Missing protocol version');
            stage = 'waiting';
            return ok({protocolVersion:'2025-11-25', capabilities:{tools:{listChanged:false}},
                serverInfo:{name:'taxonomy-read-only', version:'0.1.0'}});
        }
        if (stage !== 'ready') return fail(-32002, 'Not initialized');
        if (msg.method === 'tools/list') return ok({tools:available});
        if (msg.method !== 'tools/call') return fail(-32601, 'Unknown method');
        const tool = available.find(t => t.name === msg.params?.name);
        const args = msg.params?.arguments === undefined ? {} : msg.params.arguments;
        if (!tool || !valid(tool, args)) return fail(-32602, 'Unknown tool or invalid arguments');
        try {
            const text = JSON.stringify(await run(tool.name, args));
            if (text.length > 100000) throw Error('Large response');
            return ok({content:[{type:'text', text}], isError:false});
        } catch {
            return ok({content:[{type:'text',text:'Taxonomy request failed. Verify access, scope and selection.'}], isError:true});
        }
    };
}
