import {inventory} from './inventory.mjs';

// Preserve the supplied search order. A catalogue hypothesis is never a review decision.
export function review(catalogue, selection) {
    return evaluate(catalogue, selection, null);
}

// A saved GET /api/search/hybrid response supplies the sole ranking, including misses.
// The response alone does not distinguish rank fusion from a lexical fallback.
export function reviewHybrid(catalogue, scope, rows) {
    if (!Array.isArray(rows) || Object.hasOwn(scope,'rankedUuids')) throw Error('Expected only the API ranking');
    const codes = new Set();
    for (const row of rows) {
        if (typeof row?.code !== 'string' || !row.code.trim() || codes.has(row.code)) {
            throw Error('Invalid or duplicate search code');
        }
        codes.add(row.code);
    }
    return evaluate(catalogue,{...scope,rankedUuids:rows.map(row => row.uuid)},rows);
}

function sourcePassages(row, paths) {
    const passages = new Map();
    for (const {steps} of paths) {
        for (const {code,field,quote} of steps[0].evidence) {
            if (code !== row.code) continue;
            const source = Object.hasOwn(row,field) ? row[field] : null;
            const check = typeof source !== 'string' ? 'FIELD_UNAVAILABLE'
                : source.includes(quote) ? 'VERBATIM' : 'QUOTE_NOT_FOUND';
            passages.set(JSON.stringify([field,quote]), {field,quote,check});
        }
    }
    return [...passages.values()];
}

function evaluate(catalogue, selection, rows) {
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
    if ((!rows && !rankedUuids.length) || rankedUuids.length > 50) throw Error('Invalid search hit count');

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
        const hit = {rank:i+1, component:endpoint(uuid), paths};
        if (!rows) return hit;
        const row = rows[i];
        if ((codes.has(uuid) && codes.get(uuid) !== row.code) ||
                (identities.has(row.code) && identities.get(row.code) !== uuid)) {
            throw Error('Search result and catalogue identity disagree');
        }
        return {...hit, searchCode:row.code, catalogueMatch:codes.has(uuid) ? 'IDENTITY_MATCH' : 'UNLISTED',
            sourcePassages:sourcePassages(row, paths)};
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
