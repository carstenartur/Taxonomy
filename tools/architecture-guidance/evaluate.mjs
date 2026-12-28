import {createHash} from 'node:crypto';
import {existsSync, readFileSync} from 'node:fs';
import {join} from 'node:path';
import {checkedGraph} from '../../taxonomy-app/src/main/resources/static/architecture-guidance/model.js';
import {score,compare} from './score.mjs';

const directory = process.argv[2];
if (!directory) throw new Error('evaluate.mjs RUN_DIRECTORY');
const data = new URL('../../docs/testing/search-and-rescue/',import.meta.url);
const input = readFileSync(new URL('requirement.txt',data),'utf8');
const sha = createHash('sha256').update(input).digest('hex');
const oracle = JSON.parse(readFileSync(new URL('oracle.json',data),'utf8'));
const runs = {};
for (const name of ['A','B','C','D']) {
    const file = join(directory,name+'.json');
    if (!existsSync(file)) continue;
    runs[name] = JSON.parse(readFileSync(file,'utf8'));
    if (runs[name].requirementSha256 !== sha) throw new Error('Wrong requirement ' + name);
}
const results = compare(runs, graph => score(input,oracle,graph,checkedGraph));
process.stdout.write(JSON.stringify(results,null,2)+'\n');
if (Object.values(results).some(r=>r.state!=='measured' || r.exported===null)) process.exitCode = 2;
