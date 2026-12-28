// No oracle import in this process. The adapter runs from an empty working directory.
// Only invoke a trusted local adapter in a dedicated test installation.
import {spawnSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {mkdtempSync,readFileSync,rmSync,writeFileSync,mkdirSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join,resolve} from 'node:path';
import {withinBudget} from './score.mjs';
import {performance} from 'node:perf_hooks';

const [adapter,configPath,destination] = process.argv.slice(2);
if (!destination) throw new Error('measure.mjs adapter settings.json NEW_OUTPUT_DIR');
const settings = readFileSync(configPath);
const config = JSON.parse(settings.toString('utf8'));
const input = readFileSync(new URL('../../docs/testing/search-and-rescue/requirement.txt',import.meta.url),'utf8');
const digest = value => createHash('sha256').update(value).digest('hex');
const {hardware,acceleratorLimitMs,baseRevision,catalogueSha256,cpuLimitMs,memoryLimitMiB,model,callLimit,tokenLimit,timeoutMs} = config;
if (!/^[a-f0-9]{40}$/.test(baseRevision) || !/^[a-f0-9]{64}$/.test(catalogueSha256) ||
    typeof hardware !== 'string' || !hardware.trim() || !Number.isSafeInteger(acceleratorLimitMs) || acceleratorLimitMs<0 ||
    (model !== null && (typeof model !== 'string' || !model.trim())) ||
    ![cpuLimitMs,memoryLimitMiB,timeoutMs].every(n=>Number.isSafeInteger(n) && n>0) ||
    (model && ![callLimit,tokenLimit].every(n=>Number.isSafeInteger(n) && n>0))) throw new Error('Invalid settings');
mkdirSync(destination);
for (const arm of (model ? ['A','B','C','D'] : ['A','B'])) {
    const llm = arm==='C'||arm==='D';
    const conditions = {hardware,acceleratorLimitMs,timeoutMs,enhanced:arm==='B'||arm==='D',baseRevision,catalogueSha256,
        cpuLimitMs,memoryLimitMiB,model:llm ? model : null,
        callLimit:llm ? callLimit : 0, tokenLimit:llm ? tokenLimit : 0};
    const temp = mkdtempSync(join(tmpdir(),'taxonomy-reference-'));
    try {
        const start = performance.now();
        const child = spawnSync(resolve(adapter),[],{cwd:temp,encoding:'utf8',timeout:timeoutMs,
            killSignal:'SIGKILL',maxBuffer:16*1024*1024,stdio:['pipe','pipe','inherit'],
            input:JSON.stringify({businessText:input, ...conditions})});
        const elapsedMs = performance.now()-start;
        if (child.error || child.status !== 0) throw new Error('Adapter failed in ' + arm + ' (' + (child.error?.code ?? child.status) + ')');
        const result = JSON.parse(child.stdout);
        for (const [k,v] of Object.entries(conditions)) {
            if (result[k] !== v) throw new Error(arm + ' did not attest ' + k);
        }
        const {graph,exportGraph,calls,tokens,cpuMs,peakMiB,acceleratorMs} = result;
        if (!graph || !Number.isInteger(calls) || !Number.isInteger(tokens) || calls<0 || tokens<0 ||
            calls>conditions.callLimit || tokens>conditions.tokenLimit || (llm && (!calls || !tokens)) ||
            !withinBudget({...result,elapsedMs})) {
            throw new Error('Missing evidence or exceeded budget ' + arm);
        }
        const envelope = {...conditions,requirementSha256:digest(input),settingsSha256:digest(settings),
            elapsedMs,graph,exportGraph,calls,tokens,cpuMs,peakMiB,acceleratorMs};
        writeFileSync(join(destination,arm+'.json'),JSON.stringify(envelope,null,2)+'\n',{flag:'wx'});
    } finally { rmSync(temp,{recursive:true,force:true}); }
}
