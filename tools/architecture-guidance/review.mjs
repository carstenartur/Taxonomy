import {readFileSync} from 'node:fs';
import {sequence} from '../../taxonomy-app/src/main/resources/static/architecture-guidance/sequence.js';
import {compile,prepare} from './prepare.mjs';
import {inspect,fromAnalysis,compose,lookup} from '../../taxonomy-app/src/main/resources/static/architecture-guidance/model.js';

const [profilePath,action,file,...views] = process.argv.slice(2);
const read = path => JSON.parse(readFileSync(path,'utf8'));
const data = new URL('../../taxonomy-knowledge/src/main/resources/data/',import.meta.url);
const profile = read(profilePath);
const report = prepare(profile,read(new URL('catalogue-release-coverage-v1.json',data)),
    read(new URL('prepared-catalogue-relations-v1.json',data)));
const runtime = compile(profile,report);
let result;
switch(action) {
case 'inspect': {
    const model = read(file);
    const graph = model.includedElements ? fromAnalysis(runtime,model) : model;
    result = inspect(runtime,graph,views);
    if (result.results.some(r=>r.status !== 'observed')) process.exitCode = 2;
    break;
}
case 'sequence':
    if (!profile.sequence) throw new Error('No sequence mapping for this profile');
    result = sequence(readFileSync(file,'utf8'), profile.sequence);
    break;
case 'compose':
    result = compose(runtime,read(file));
    break;
case 'search': {
    const hits = lookup(runtime,readFileSync(file,'utf8'));
    result = {codes:hits, tasks:runtime.tasks.filter(t => hits.includes(t.process)),
        references:runtime.processes.filter(p => hits.includes(p.code)),
        hypotheses:report.reviews.filter(r => hits.includes(r.source) || hits.includes(r.target))};
    break;
}
default: throw new Error('review.mjs PROFILE inspect|sequence|compose|search INPUT [VIEW ...]');
}
process.stdout.write(JSON.stringify(result,null,2) + '\n');
