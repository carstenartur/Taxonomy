// Evaluation only. Neither display names nor Taxonomy identifiers are expected to equal the fixture IDs.
export function score(input, oracle, graph, checkedGraph) {
    const {nodes,edges,excluded} = checkedGraph(graph);
    const lines = input.split(/\r?\n/);
    const norm = s => String(s ?? '').normalize('NFKC').toLowerCase().replace(/\s+/g,' ').trim();
    const keys = new Map(), missingNodes = [], found = [], ambiguous = [];
    for (const criterion of oracle.nodes) {
        const {key,type,phrase,line} = criterion;
        if (!norm(lines[line-1]).includes(norm(phrase))) throw new Error('Oracle anchor drift ' + key);
        const matches = nodes.filter(node => node.type === type &&
            [phrase,...(criterion.aliases ?? [])].some(label => norm(label) === norm(node.label)));
        if (matches.length !== 1) {
            (matches.length ? ambiguous : missingNodes).push(key);
            continue;
        }
        const node = matches[0];
        if (keys.has(node.id)) throw new Error('Non-unique oracle binding');
        keys.set(node.id,key);
        if (node.line === line) found.push(key);
    }
    const matched = new Set(), extra = [], reversed = [], duplicates = [], traced = [];
    const expected = new Set(oracle.edges);
    const anchors = new Map(oracle.nodes.map(item => [item.key,item.line]));
    for (const edge of edges) {
        const a = keys.get(edge.source), b = keys.get(edge.target);
        const key = [a,edge.type,b].join(' ');
        if (!a || !b || !expected.has(key)) {
            extra.push([edge.source,edge.type,edge.target]);
            if (a && b && expected.has([b,edge.type,a].join(' '))) reversed.push(key);
            continue;
        }
        if (matched.has(key)) { duplicates.push(key); continue; }
        matched.add(key);
        if (edge.line === anchors.get(b)) traced.push(key);
    }
    return {nodes:keys.size,expectedNodes:oracle.nodes.length,missingNodes,ambiguous,
        unmatchedNodes:nodes.length - keys.size,edges:matched.size,expectedEdges:expected.size,
        missing:oracle.edges.filter(key=>!matched.has(key)),extra,reversed,duplicates,excluded,
        nodeAnchors:found.length,edgeAnchors:traced.length};
}

// CPU time and accumulated device time are different resources. Never convert one into the other.
export function withinBudget(run) {
    return typeof run.hardware === 'string' && run.hardware.trim().length > 0
        && [run.cpuLimitMs,run.memoryLimitMiB,run.timeoutMs].every(n=>Number.isSafeInteger(n) && n>0)
        && Number.isSafeInteger(run.acceleratorLimitMs) && run.acceleratorLimitMs >= 0
        && [run.cpuMs,run.elapsedMs,run.peakMiB].every(n=>Number.isFinite(n) && n>0)
        && Number.isFinite(run.acceleratorMs) && run.acceleratorMs>=0
        && run.acceleratorMs<=run.acceleratorLimitMs && run.elapsedMs<=run.timeoutMs
        && run.cpuMs<=run.cpuLimitMs && run.peakMiB<=run.memoryLimitMiB;
}

export function compare(runs, evaluate) {
    const result = {};
    let baseline;
    const common = ['requirementSha256','baseRevision','catalogueSha256','settingsSha256','cpuLimitMs','memoryLimitMiB',
        'hardware','acceleratorLimitMs','timeoutMs'];
    for (const [arm,enhanced,model] of [['A',false,false],['B',true,false],['C',false,true],['D',true,true]]) {
        const run = runs[arm];
        if (!run) { result[arm] = {state:'missing'}; continue; }
        baseline ??= run;
        if (common.some(k => run[k] !== baseline[k]) || run.enhanced !== enhanced ||
            !['requirementSha256','catalogueSha256','settingsSha256'].every(k => /^[a-f0-9]{64}$/.test(run[k])) ||
            !/^[a-f0-9]{40}$/.test(run.baseRevision) || !withinBudget(run)) throw new Error('Budget or source mismatch ' + arm);
        if (!Number.isInteger(run.calls) || !Number.isInteger(run.callLimit) ||
            !Number.isInteger(run.tokenLimit) || !Number.isInteger(run.tokens) ||
            run.calls > run.callLimit || run.tokens > run.tokenLimit ||
            (model ? typeof run.model !== 'string' || !run.model.trim() || run.calls<1 || run.tokens<1
                : run.model !== null || [run.calls,run.callLimit,run.tokens,run.tokenLimit].some(n=>n!==0))) {
            throw new Error('Inference mismatch ' + arm);
        }
        if (arm === 'D' && runs.C && ['model','callLimit','tokenLimit'].some(k=>run[k]!==runs.C[k])) {
            throw new Error('Unequal inference budget');
        }
        const {graph,exportGraph,...metrics} = run;
        result[arm] = {state:'measured',metrics,analysis:evaluate(graph),
            exported:exportGraph ? evaluate(exportGraph) : null};
    }
    return result;
}
