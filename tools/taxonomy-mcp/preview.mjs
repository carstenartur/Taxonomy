// Preview exactly one new element, a directed relationship and its requirement mapping.
const id = {type:'string', pattern:'^[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$'};
const text = {type:'string', minLength:1, maxLength:200};
const properties = {
    baseCommit:{type:'string', pattern:'^[0-9a-f]{40}$'},
    revision:{type:'integer', minimum:0, maximum:Number.MAX_SAFE_INTEGER},
    requirementId:id, evidenceQuote:text, rationale:text,
    elementId:id, elementType:id, title:text,
    existingElement:{type:'string', pattern:'^element:[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$'},
    direction:{type:'string', enum:['fromExisting','toExisting']},
    relationType:{type:'string', enum:['CONTAINS','USES','SUPPORTS']}
};

export const previewTool = {
    name:'prepareArchitectureChange',
    description:'Preview one new element, its directed link to an existing element (element:ID), and a requirement mapping. Supply a verbatim excerpt. No approval or checkpoint.',
    annotations:{readOnlyHint:true, destructiveHint:false},
    inputSchema:{type:'object', properties, required:Object.keys(properties), additionalProperties:false}
};

export async function prepare(view, args, preview) {
    const {context} = view;
    if (view.mayEdit !== true || view.projectionState !== 'READY' || view.publicationState !== 'CHECKPOINTED' ||
            !['PRIVATE_WORKSPACE','SHARED_WORKSPACE'].includes(context.writeMode) ||
            context.commit !== args.baseCommit || context.revision !== args.revision) {
        throw Error('A clean editable checkpoint is required');
    }
    const {elementId, existingElement, relationType, requirementId, evidenceQuote} = args;
    const existing = existingElement.slice('element:'.length);
    if (!view.dependencies.some(d => d.kind === 'element' && d.id === existingElement) ||
            view.dependencies.some(d => d.id === 'element:' + elementId)) throw Error('Invalid element pair');

    const requirement = view.requirements.find(r => r.id === requirementId);
    if (!Number.isSafeInteger(requirement?.version) || requirement.version < 1 ||
            typeof requirement.contentHash !== 'string' || !requirement.contentHash.trim() ||
            typeof requirement.text !== 'string' || !requirement.text.includes(evidenceQuote)) {
        throw Error('Missing versioned evidence');
    }
    const evidence = {requirementId, version:requirement.version, contentHash:requirement.contentHash, evidenceQuote};
    const [sourceId,targetId] = args.direction === 'fromExisting' ? [existing,elementId] : [elementId,existing];
    const request = {
        context, element:{id:elementId, type:args.elementType, properties:{title:args.title}},
        relation:{sourceId, relationType, targetId, properties:{}},
        allocation:{requirementId, elementId},
        metadata:{rationale:args.rationale + ' [' + requirementId + ' v' + requirement.version + '] ' + evidenceQuote},
        previewFingerprint:null
    };
    const result = await preview(request);
    const ids = ['element:' + elementId, 'relation:' + [sourceId,relationType,targetId].join(' '),
        'mapping:' + requirementId + ' -> ' + elementId];
    if (!result?.context || ['actor','repositoryId','workspaceScopeKey','branch','commit','revision','writeMode']
            .some(k => result.context[k] !== context[k]) ||
            typeof result.fingerprint !== 'string' || !/^[0-9a-f]{64}$/.test(result.fingerprint) ||
            !Array.isArray(result.changes) || result.changes.length !== ids.length) {
        throw Error('Unexpected preview response');
    }
    const changes = ids.map(id => {
        const change = result.changes.find(c => c.id === id);
        if (!change || change.before != null || typeof change.after !== 'string' || !change.after.trim()) {
            throw Error('Expected three additions');
        }
        return {kind:id.split(':')[0], id, before:null, after:change.after};
    });
    return {baseCommit:context.commit, targetBranch:context.branch, revision:context.revision,
        fingerprint:result.fingerprint, evidence, changes, approved:false,
        validation:{checkpointMatched:true, evidenceMatched:true, editorPreviewPassed:true}};
}
