/**
 * Offline inventory for #1722. Count available evidence, never infer approval.
 * No filesystem, provider or installation access in the evaluation itself.
 */
export function inventory({schemaVersion, id, entries, publications}) {
    if (schemaVersion !== 1 || !Array.isArray(entries) || !Array.isArray(publications)) {
        throw new Error('Expected the version 1 catalogue');
    }
    const present = value => typeof value === 'string' && value.trim().length > 0;
    const sources = new Set(publications.map(p => p.id));
    const edges = new Set();
    const nodes = new Set();
    const citedNodes = new Set();
    const problems = [];
    let bilingual = 0, cited = 0, paired = 0;
    for (const [i, row] of entries.entries()) {
        const {sourceUuid, targetUuid, relationType, sourceCode, targetCode} = row;
        if (![sourceUuid, targetUuid, relationType, sourceCode, targetCode].every(present)) {
            problems.push({i, reason: 'Missing identity'});
            continue;
        }
        const key = JSON.stringify([sourceUuid, relationType, targetUuid]);
        if (edges.has(key)) {
            problems.push({i, reason: 'Duplicate directed edge'});
            continue;
        }
        edges.add(key);
        nodes.add(sourceUuid);
        nodes.add(targetUuid);
        if ([sourceCode, targetCode].every(code => row.evidence?.some(e =>
            e.code === code && present(e.field) && present(e.quote)))) paired++;
        else problems.push({i, reason: 'Missing endpoint evidence'});
        if ([row, row.english].every(r => present(r?.rationale) && r.conditions?.some(present))) bilingual++;
        else problems.push({i, reason: 'Missing explanation or condition'});
        const citations = row.publicationEvidence ?? [];
        const valid = c => present(c?.publicationId) && sources.has(c.publicationId) && present(c.locator);
        if (!citations.every(valid)) problems.push({i, reason: 'Unresolved publication or locator'});
        if (citations.some(valid)) {
            cited++;
            citedNodes.add(sourceUuid);
            citedNodes.add(targetUuid);
        }
    }
    return {id, entries: entries.length, directedEdges: edges.size, endpoints: nodes.size,
        pairedEvidence: paired, bilingualFields: bilingual, citedEdges: cited, citedEndpoints: citedNodes.size,
        problems};
}
