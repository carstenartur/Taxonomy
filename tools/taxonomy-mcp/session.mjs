// The operator chooses a single authenticated scope outside the model's arguments.
const descriptions = {
    architectureContext: 'Read the selected architecture and its current revision.',
    searchRequirements: 'Find requirements by literal text or ID.',
    searchComponents: 'Find existing architecture elements by literal title or ID.',
    reviewImpact: 'Inspect explicitly recorded dependencies and their changes for a requirement ID.',
    reviewFindings: 'List recorded realization states that require attention, without running a model.',
    compareCheckpoints: 'Compare requirement versions, text and review states at two reachable Git commits.'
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
        return Object.hasOwn(args, key) && typeof value === 'string' &&
            (tool.inputSchema.properties[key] === sha ? /^[0-9a-f]{40}$/.test(value) :
                value.trim().length > 0 && value.length <= 200);
    });
}

const summary = row => ({id:row.id, title:row.title, version:row.version,
    contentHash:row.contentHash, state:row.realization?.state ?? 'UNKNOWN'});
function limited(rows) {
    return {total:rows.length, truncated:rows.length > 50, rows:rows.slice(0, 50)};
}
function compare(before, after) {
    const index = view => new Map(view.requirements.map(row => [row.id, row]));
    const a = index(before), b = index(after);
    const changes = [];
    for (const id of [...new Set([...a.keys(), ...b.keys()])].sort()) {
        const x = a.get(id), y = b.get(id);
        const textChanged = x?.text !== y?.text;
        if (!x || !y || textChanged || JSON.stringify(summary(x)) !== JSON.stringify(summary(y))) {
            changes.push({id, textChanged, before:x ? summary(x) : null, after:y ? summary(y) : null});
        }
    }
    return {before:before.context.commit, after:after.context.commit, ...limited(changes)};
}

export function session(scope, read) {
    const keys = ['repositoryId','workspaceScopeKey','branch','actor'];
    if (keys.some(k => typeof scope[k] !== 'string' || !scope[k].trim())) throw Error('Missing scope');
    const expected = Object.freeze({...scope});
    let stage = 'new';
    async function checked(commit) {
        const view = await read(commit);
        if (!view?.context || keys.some(k => view.context[k] !== expected[k]) ||
                (commit !== undefined && view.context.commit !== commit) ||
                !Array.isArray(view.requirements) || !Array.isArray(view.dependencies)) {
            throw Error('Scope mismatch');
        }
        return view;
    }
    async function run(name, args) {
        if (name === 'compareCheckpoints') return compare(await checked(args.before), await checked(args.after));
        const view = await checked();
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
                    matches(r.id) || matches(r.title) || matches(r.text)).map(summary))};
            case 'searchComponents':
                return {...stand, ...limited(view.dependencies.filter(d =>
                    d.kind === 'element' && (matches(d.title) || matches(d.id))).map(({id,title}) => ({id,title})))};
            case 'reviewImpact': {
                const r = view.requirements.find(row => row.id === args.requirementId);
                if (!r) throw Error('Unknown requirement');
                return {...stand, requirement:summary(r),
                    recorded:r.realization?.reviewed?.dependencies?.map(d => d.id) ?? [],
                    changed:r.realization?.changedDependencies ?? []};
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
        if (msg.method === 'tools/list') return ok({tools});
        if (msg.method !== 'tools/call') return fail(-32601, 'Unknown method');
        const tool = tools.find(t => t.name === msg.params?.name);
        const args = msg.params?.arguments === undefined ? {} : msg.params.arguments;
        if (!tool || !valid(tool, args)) return fail(-32602, 'Unknown tool or invalid arguments');
        try {
            const text = JSON.stringify(await run(tool.name, args));
            if (text.length > 100000) throw Error('Large response');
            return ok({content:[{type:'text', text}], isError:false});
        } catch {
            return ok({content:[{type:'text',text:'Taxonomy read failed. Verify access, scope and selection.'}], isError:true});
        }
    };
}
