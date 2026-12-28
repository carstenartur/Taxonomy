// Optional, conservative extraction for controlled requirements. No catalogue assertions.
// One subject and obligation per line. A sequence requires an explicit connector.
// Line anchors are 1-based and refer to the unmodified input, including empty lines.
export function sequence(text, recipe) {
    const nodes = [], edges = [], skipped = [];
    const actors = new Map();
    function node(type,label,line) {
        const id = 'n' + nodes.length;
        nodes.push({id,type,label,line,evidence:'derived'});
        return id;
    }
    function actor(type,label,line,unit='') {
        const key = JSON.stringify([type,label.toLowerCase(),unit]);
        if (!actors.has(key)) actors.set(key,node(type,label,line));
        return actors.get(key);
    }
    function add(source,type,target,line) {
        if (!edges.some(e => e.source===source && e.type===type && e.target===target)) {
            edges.push({source,type,target,line,evidence:'derived'});
        }
    }
    let previous;
    for (const [index, raw] of text.split(/\r?\n/).entries()) {
        const line = index+1;
        if (!raw.trim()) continue;
        const statement = raw.trim().replace(/\s+/g,' ');
        const step = /^(?:(then|next|danach|anschließend|zuletzt)\s*:\s*)?([^:.;!?()]+?)(?:\s+\(([^()]+)\))?\s+(?:shall|must|muss|müssen)\s+([^.;!?]+)[.]?$/iu.exec(statement);
        const obligations = statement.match(/\b(?:shall|must|muss|müssen)\b/giu);
        if (!step || obligations?.length !== 1 || statement.includes(',')
                || /(?:^|\s)(?:no|not|never|unless|if|provided|until|without|nicht|nie|ohne|kein\w*|falls|wenn|sofern|solange|sobald|oder|or|and|und)(?=[\s,.]|$)/iu.test(statement)
                || !step[2].trim() || (step[3] && !step[3].trim())) {
            skipped.push(line);
            previous = undefined;
            continue;
        }
        const unit = actor(recipe.actor,step[2].trim(),line);
        const owner = step[3] ? actor(recipe.role,step[3].trim(),line,unit) : unit;
        if (unit !== owner) add(unit,recipe.holder,owner,line);
        const activity = node(recipe.activity,step[4].trim(),line);
        add(owner,recipe.responsibility,activity,line);
        if (previous && step[1]) add(previous,recipe.order,activity,line);
        previous = activity;
    }
    return {nodes,edges,skipped};
}
