export function exercise({profile,sequence,inspect,checkedGraph,score,compare,input,oracle}) {
    const clone = obj => JSON.parse(JSON.stringify(obj));
    const evaluate = g => score(input,oracle,g,checkedGraph);
    const sample = sequence(input,profile.sequence);
    const baseline = evaluate(sample);
    const runs = {};
    function assert(value,what) { if (!value) throw new Error(what); }
    assert(baseline.nodes===9 && baseline.edges===10 && !baseline.extra.length &&
        baseline.nodeAnchors===9 && baseline.edgeAnchors===10,'SAR chain');
    assert(inspect(profile,sample,['L4']).results[0].status==='observed','L4');
    const changed = clone(sample);
    const flow = changed.edges.find(e=>e.type==='control');
    [flow.source,flow.target] = [flow.target,flow.source];
    const reverse = evaluate(changed);
    assert(reverse.edges===9 && reverse.reversed.length===1 && reverse.extra.length===1,'reversed control');
    const duplicate = clone(sample);
    duplicate.edges.push(duplicate.edges[0]);
    assert(evaluate(duplicate).duplicates.length===1,'duplicate');
    const lost = clone(sample);
    lost.edges = lost.edges.filter(e=>e.type!=='holds');
    assert(evaluate(lost).edges===9 && inspect(profile,lost,['L4']).results[0].status==='gaps','role owner');
    const negated = sequence(input.replace('muss die Lage','muss nicht die Lage'),profile.sequence);
    assert(negated.skipped.includes(3) && evaluate(negated).edges===7,'negative or bridged omission');
    const transfer = sequence('Clerk must file the request.\nNext: The office (Reviewer) shall verify it.',profile.sequence);
    assert(transfer.edges.length===4 && !transfer.skipped.length,'independent English case');
    const unordered = sequence('A must check.\nB must sign.',profile.sequence);
    assert(!unordered.edges.some(e=>e.type==='control'),'invented order');
    const ambiguous = sequence('A muss melden, B muss bestätigen.\nDanach: A muss prüfen, sofern der Antrag vorliegt.\nC muss warten bis D muss gehen.',profile.sequence);
    assert(ambiguous.skipped.length===3 && !ambiguous.edges.length,'compound and conditional obligations');
    const missing = compare({},evaluate);
    assert(Object.values(missing).every(x=>x.state==='missing'),'missing runs');
    // Synthetic metric envelopes exercise comparison only, never appear in measured output.
    for (const arm of ['A','B','C','D']) {
        const llm = arm==='C' || arm==='D';
        runs[arm]={enhanced:arm==='B'||arm==='D',requirementSha256:'1'.repeat(64),baseRevision:'a'.repeat(40),
            hardware:'test-fixture',acceleratorLimitMs:2,acceleratorMs:llm ? 1 : 0,timeoutMs:100,
            settingsSha256:'2'.repeat(64),catalogueSha256:'3'.repeat(64),cpuLimitMs:2,memoryLimitMiB:2,
            cpuMs:1,elapsedMs:1,peakMiB:1,calls:llm?1:0,callLimit:llm?1:0,tokens:llm?1:0,tokenLimit:llm?2:0,
            model:llm?'test':null,graph:sample,exportGraph:lost};
    }
    assert(compare(runs,evaluate).B.exported.edges===9,'export loss');
    for (const [field,value] of [['acceleratorLimitMs',3],['acceleratorMs',3],['hardware','different'],
        ['timeoutMs',10],['elapsedMs',101],['acceleratorMs',undefined]]) {
        const previous = runs.D[field];
        runs.D[field] = value;
        let rejected = false;
        try { compare(runs,evaluate); } catch (error) { rejected = error.message.includes('Budget'); }
        assert(rejected,'different or incomplete budget ' + field);
        runs.D[field] = previous;
    }
    runs.D.tokenLimit++;
    let unequal=false;
    try { compare(runs,evaluate); } catch (e) { unequal=e.message.includes('Unequal'); }
    assert(unequal,'budget control');
    return {scope:'Controlled-language component check only',baseline,reverse,
        missingHolder:evaluate(lost),negation:evaluate(negated),comparison:missing};
}
