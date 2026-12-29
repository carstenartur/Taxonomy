// Dependency-free contract checks for the profile compiler and offline reference algorithms.
export function checkProfile({profile,coverage,pack,prepare,compile,inspect,compose,fromAnalysis,lookup}) {
    let count = 0;
    const clone = obj => JSON.parse(JSON.stringify(obj));
    function ok(value, label) {
        if (!value) throw new Error(label);
        count++;
    }
    function rejects(fn, message) {
        let reason;
        try { fn(); } catch (e) { reason=e.message; }
        ok(reason && reason.includes(message), 'Expected ' + message + ', got ' + reason);
    }
    const report = prepare(profile,coverage,pack);
    ok(report.summary.processes === 13 && report.summary.relationships === 11,'inventory');
    ok(report.summary.counts.conflict === 2 && report.summary.counts.mismatch === 2,'review');
    ok(!report.publications.length && report.unresolved.length === profile.publications.length,'no unpinned PDF');
    rejects(() => prepare(profile,coverage,pack,{naf41:{url:'wrong'}}),'Lock mismatch');
    for (const [mutate,msg] of [
        [p => p.definitionFingerprint = '0'.repeat(64),'Catalogue definition changed'],
        [p => p.processes[0].uuid = 'invalid','Process identity'],
        [p => p.catalogue.relations['BR ASSIGNED_TO UNKNOWN'] = 'performs','Catalogue relation'],
        [p => p.processes.pop(),'Missing process'],
        [p => p.processes[0].original.row++,'Source changed'],
        [p => p.relationshipReviews.pop(),'Missing relationship'],
        [p => p.relationshipReviews[0].level='approved','Directional evidence'],
        [p => p.publications.push(p.publications[0]),'Duplicate'],
        [p => p.views.push(p.views[0]),'View'],
        [p => p.fragments[0].links.push('unit performs absent'),'Fragment']
    ]) {
        const p = clone(profile);
        mutate(p);
        rejects(() => compile(p,prepare(p,coverage,pack)),msg);
    }
    const p = compile(profile,report);
    const pinned = clone(profile);
    pinned.publications[0].sha256 = 'f'.repeat(64);
    ok(!compile(pinned,prepare(pinned,coverage,pack)).publications[0].sha256,'unverified PDF hash');
    const lock = {naf41:{url:p.publications[0].url,edition:p.publications[0].edition,sha256:'1'.repeat(64)}};
    const verified = compile(profile,prepare(profile,coverage,pack,lock));
    ok(verified.publications[0].sha256 === lock.naf41.sha256 &&
        verified.publications.slice(1).every(row=>!row.sha256), 'lock binding');
    ok(lookup(p,'Architektur bewerten.').includes('BP-1072'),'German term');
    ok(lookup(p,'Requirements TRACEABILITY').includes('BP-1070'),'English term');
    ok(!lookup(p,'business model maintenance').length,'conflict leaked');
    const empty = {nodes:[],edges:[]};
    const all = inspect(p,empty,p.views.map(v=>v.id)).results;
    ok(all.length === 47 && all.filter(v=>v.status === 'gaps').length === 46,'grid');
    ok(all.find(v=>v.id==='L2-L3').status==='manual','picture');
    rejects(()=>inspect(p,empty,['C6']),'Unknown view');
    rejects(()=>inspect(p,{nodes:[],edges:[{source:'a',target:'b',type:'control'}]},['L4']),'Invalid edge');
    const requests = [
        {id:'handoff',bindings:{unit:'A',owner:'R',first:'x',next:'y'}},
        {id:'realization',bindings:{function:'f',first:'x'}}
    ];
    const proposed = compose(p,requests);
    const review = graph => inspect(p,graph,['L4']).results[0];
    ok(proposed.nodes.length === 5 && proposed.edges.length === 5,'shared fragment slot');
    ok(review(proposed).status === 'gaps','proposal cannot prove a view');
    const graph = clone(proposed);
    for (const item of [...graph.nodes,...graph.edges]) delete item.evidence;
    const original = JSON.stringify(graph);
    ok(review(graph).status==='observed' && JSON.stringify(graph)===original,'read-only');
    ok(inspect(p,graph,['L4-P4']).results[0].status==='gaps','unmapped second activity');
    graph.edges.push({source:'f',type:'realizes',target:'y'});
    ok(inspect(p,graph,['L4-P4']).results[0].status==='observed','two realizations');
    graph.edges[0].status='REJECTED';
    ok(review(graph).missing.some(text=>text.startsWith('x ·')),'owner missing');
    graph.edges[0] = {source:'R',type:'holds',target:'A'};
    ok(review(graph).status==='gaps','reversed holder');
    const native = {includedElements:[{nodeCode:'BR-1000'},{nodeCode:'BP-1070'}],
        includedRelationships:[{sourceCode:'BR-1000',targetCode:'BP-1070',relationType:'ASSIGNED_TO',origin:'TAXONOMY_SEED'}]};
    ok(fromAnalysis(p,native).edges[0].type==='performs','C3');
    native.includedElements[1].taxonomySheet='Business Processes';
    ok(fromAnalysis(p,native).edges.length===1,'full sheet name');
    native.includedRelationships[0].origin='SUGGESTED_CANDIDATE';
    ok(!fromAnalysis(p,native).edges.length,'candidate edge');
    native.candidateReview=true;
    ok(!fromAnalysis(p,native).nodes.length,'candidate view');
    const candidate = {includedElements:[{nodeCode:'BP-1070'}],
        relationSearchReport:{policy:'candidate-review-v9/decision-polarity-v1'}};
    ok(!fromAnalysis(p,candidate).nodes.length,'historical candidate must not count');
    const projected = items => {
        const ids = new Set(items.flatMap(e => [e.sourceCode,e.targetCode]));
        return fromAnalysis(p,{
            includedElements:[...ids].map(nodeCode=>({nodeCode})),
            includedRelationships:items.map(e=>({origin:'TAXONOMY_SEED',...e}))
        });
    };
    const services = pack.entries.filter(e=>e.relationType==='FULFILLS');
    ok(services.length > 0,'service examples available');
    for (const edge of services) {
        const service = projected([edge]);
        ok(service.edges[0]?.type==='contributesTo'
            && inspect(p,service,['C1-S1']).results[0].status==='observed','service contribution ' + edge.sourceCode);
    }
    const example = services[0];
    const unverified = projected([{...example, origin:'LLM_SUPPORTED'}]);
    ok(!unverified.edges.length,'unsupported inference');
    ok(!projected([{...example, origin:'IMPACT_DERIVED'}]).edges.length,'impact is not a trace');
    ok(!projected([{...example, origin:'NEW_KIND'}]).edges.length,'unknown provenance');
    ok(!projected([{...example, fragmentProposal:{}}]).edges.length,'fragment metadata');
    ok(!projected([{...example,sourceCode:example.targetCode,targetCode:example.sourceCode}]).edges.length,'wrong direction');
    const projectedEvidence = {type:'FULFILLS',direction:'OUTGOING',
        contribution:{source:{id:example.sourceCode},condition:''},target:{id:example.targetCode},
        evidence:{targetId:example.targetCode,outcome:'VERIFIED',necessity:'REQUIRED',condition:'',alternativeGroup:''}};
    const required = () => projected([{...example,origin:'LLM_SUPPORTED',requirementEvidence:[projectedEvidence]}]);
    ok(required().edges[0]?.basis==='requirement','required evidence');
    projectedEvidence.direction='INCOMING';
    ok(!required().edges.length,'wrong evidence direction');
    projectedEvidence.direction='OUTGOING';
    projectedEvidence.evidence.condition='only on approval';
    ok(!required().edges.length,'conditional evidence');
    projectedEvidence.evidence.condition='';
    projectedEvidence.evidence.necessity='ALTERNATIVE';
    ok(!required().edges.length,'alternative is not required');
    const illegal = projected([{sourceCode:'BP-1000',relationType:'SUPPORTS',targetCode:'CP-1122'},
        {sourceCode:'CP-1111',relationType:'DEPENDS_ON',targetCode:'CP-1122'}]);
    ok(!illegal.edges.length,'forbidden metamodel edges');
    // All catalogue hypotheses are test inputs, not an accepted architecture.
    const allHypotheses = projected(pack.entries);
    const reach = inspect(p,allHypotheses,p.views.map(v=>v.id)).results;
    ok(reach.filter(row=>row.status==='observed').map(row=>row.id).join()==='C1-S1'
        && reach.filter(row=>row.status==='inconclusive').length===45,'reassess projection coverage');
    for (const [type,n] of [['performs',75],['dependsOn',37],['contributesTo',4]]) {
        ok(allHypotheses.edges.filter(edge=>edge.type===type).length===n,'reassess coverage ' + type);
    }
    const partial = review(allHypotheses);
    ok(partial.status==='inconclusive' && partial.unmapped.includes('activity control activity')
        && !partial.missing.includes('activity control activity'),'not mapped is not missing');
    const emptyProjection = inspect(p,projected([]),['L4','C1-S1','L2-L3']).results;
    ok(emptyProjection.map(row=>row.status).join() === 'inconclusive,gaps,manual','three distinct outcomes');
    ok(inspect(p,unverified,['C1-S1']).results[0].status==='inconclusive','omitted evidence');
    const tree = {nodes:['x','y','z'].map(id=>({id,type:'capability'})),edges:[
        {source:'x',target:'y',type:'specializes'},{source:'x',target:'z',type:'aggregates'}]};
    ok(inspect(p,tree,['C1']).results[0].status==='observed','capability structure');
    tree.edges.push({source:'y',target:'x',type:'specializes'});
    ok(inspect(p,tree,['C1']).results[0].status==='gaps','cyclic capability structure');
    const transfer = compose(p,[{id:'exchange',bindings:{sender:'u',receiver:'v',message:'m',content:'data'}}]);
    for (const item of [...transfer.nodes,...transfer.edges]) delete item.evidence;
    ok(inspect(p,transfer,['L3']).results[0].status==='observed','exchange');
    transfer.nodes.push({id:'m2',type:'interaction'});
    ok(inspect(p,transfer,['L3']).results[0].missing.length===3,'per-interaction constraints');
    const custom = {version:1,id:'district',name:'District',edition:'1',framework:'local',
        publications:[{...profile.publications[0],id:'local',publisher:'District',url:'https://example.org/rules'}],
        inventoryPrefixes:[],inventoryReferences:[],processes:[],relationshipReviews:[],tasks:[],
        fragments:[],mappings:[],catalogue:{types:{},relations:{}},
        views:[{id:'D1',title:'Approvals',section:'1',page:2,required:['office','permit'],
            relations:['office issues permit'],optional:['comment']}]};
    const local=compile(custom,prepare(custom,coverage,pack));
    ok(inspect(local,{nodes:[{id:'a',type:'office'},{id:'b',type:'permit'}],
        edges:[{source:'a',type:'issues',target:'b'}]},['D1']).results[0].status==='observed','second framework');
    return count;
}
