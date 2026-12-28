import {inventory} from './inventory.mjs';

// Preserve the supplied search order. A catalogue hypothesis is never a review decision.
export function review(catalogue, selection) {
    const report = inventory(catalogue);
    if (report.problems.length) throw Error('Invalid catalogue evidence');
    const {catalogueId, definitionFingerprint, rankedUuids, modelUuids, language} = selection;
    if (!catalogue.id || catalogueId !== catalogue.id || !catalogue.definitionFingerprint ||
            definitionFingerprint !== catalogue.definitionFingerprint) throw Error('Catalogue mismatch');
    if (!['de','en'].includes(language)) throw Error('Expected de or en');
    for (const list of [rankedUuids, modelUuids]) {
        if (!Array.isArray(list) || list.some(id => typeof id !== 'string' ||
                !/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(id)) ||
                new Set(list).size !== list.length) throw Error('Invalid or duplicate UUID');
    }
    if (!rankedUuids.length || rankedUuids.length > 50) throw Error('Expected 1 to 50 search hits');

    const codes = new Map(), identities = new Map(), outgoing = new Map();
    function index(uuid, code) {
        if ((codes.has(uuid) && codes.get(uuid) !== code) ||
                (identities.has(code) && identities.get(code) !== uuid)) throw Error('Ambiguous catalogue identity');
        codes.set(uuid,code);
        identities.set(code,uuid);
    }
    for (const edge of catalogue.entries) {
        index(edge.sourceUuid,edge.sourceCode);
        index(edge.targetUuid,edge.targetCode);
        if (!['USES','DEPENDS_ON','REQUIRES'].includes(edge.relationType)) continue;
        if (!outgoing.has(edge.sourceUuid)) outgoing.set(edge.sourceUuid,[]);
        outgoing.get(edge.sourceUuid).push(edge);
    }
    const model = new Set(modelUuids);
    const endpoint = uuid => ({uuid,code:codes.get(uuid) ?? null,listedInModel:model.has(uuid)});
    function explain(edge) {
        const wording = language === 'en' ? edge.english : edge;
        return {source:endpoint(edge.sourceUuid), relation:edge.relationType, target:endpoint(edge.targetUuid),
            conditions:wording.conditions, rationale:wording.rationale, evidence:edge.evidence,
            publicationEvidence:edge.publicationEvidence ?? []};
    }
    const hits = rankedUuids.map((uuid,i) => {
        const paths = [];
        for (const first of outgoing.get(uuid) ?? []) {
            if (first.targetUuid === uuid) continue;
            paths.push({kind:'direct', steps:[explain(first)]});
            if (first.relationType !== 'USES') continue;
            for (const next of outgoing.get(first.targetUuid) ?? []) {
                if (next.relationType !== 'DEPENDS_ON' || next.targetUuid === uuid ||
                        next.targetUuid === first.targetUuid) continue;
                paths.push({kind:'indirect', steps:[explain(first),explain(next)]});
            }
        }
        return {rank:i+1, component:endpoint(uuid), paths};
    });
    return {catalogueId, definitionFingerprint, language, reviewRequired:true, hits};
}

// Count supported directed paths across the shipped hypotheses, independent of search.
export function coverage(catalogue) {
    const ids = [...new Set(catalogue.entries.flatMap(r => [r.sourceUuid,r.targetUuid]))];
    const totals = {endpoints:ids.length, withPaths:0, direct:0, indirect:0};
    for (let i=0; i<ids.length; i+=50) {
        const {hits} = review(catalogue,{catalogueId:catalogue.id,definitionFingerprint:catalogue.definitionFingerprint,
            rankedUuids:ids.slice(i,i+50),modelUuids:[],language:'en'});
        for (const {paths} of hits) {
            if (paths.length) totals.withPaths++;
            for (const path of paths) totals[path.kind]++;
        }
    }
    return totals;
}
