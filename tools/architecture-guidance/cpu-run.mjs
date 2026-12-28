import {execFileSync,spawnSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {existsSync,mkdirSync,readFileSync,readdirSync,writeFileSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';

const {SAR_ROOT,SAR_BASE,SAR_IMAGE,SAR_WEIGHTS,SAR_EVIDENCE} = process.env;
const slice = process.argv[2];
if (!/^sar[0-9]+\.slice$/.test(slice)) throw new Error('Expected a dedicated benchmark slice');
const group = '/sys/fs/cgroup/' + slice;
const read = file => readFileSync(file,'utf8').trim();
const json = file => JSON.parse(read(file));
const {businessText,...budget} = json('request.json');
const live = Boolean(budget.model);
const arm = live ? (budget.enhanced ? 'D' : 'C') : (budget.enhanced ? 'B' : 'A');
const cwd = budget.enhanced ? SAR_ROOT : SAR_BASE;
const out = join(SAR_EVIDENCE,arm);
const hash = data => createHash('sha256').update(data).digest('hex');
const workbook = 'taxonomy-knowledge/src/main/resources/data/bilingual/C3_Taxonomy_Catalogue_25AUG2025.xlsx';
if (hash(readFileSync(join(cwd,workbook))) !== budget.catalogueSha256 ||
    execFileSync('git',['rev-parse','HEAD'],{cwd:SAR_BASE,encoding:'utf8'}).trim() !== budget.baseRevision)
    throw new Error('Mismatched checkout or workbook');
if (budget.acceleratorLimitMs !== 0 || budget.timeoutMs !== 600000 || budget.cpuLimitMs !== 2400000
        || budget.memoryLimitMiB !== 12288) throw new Error('Unexpected resource settings');
execFileSync('sudo',['-n','systemctl','set-property','--runtime',slice,'CPUQuota=400%',
    'MemoryMax=12288M','MemorySwapMax=0']);
if (Number(read(join(group,'memory.max'))) !== budget.memoryLimitMiB*1024*1024)
    throw new Error('Memory budget was not applied');
const currentCpu = () => Number(read(join(group,'cpu.stat')).match(/^usage_usec (\d+)/m)[1]) / 1000;
const service = 'vllm-' + slice.split('.')[0];
mkdirSync(out);
const input = resolve('requirement.txt');
writeFileSync(input,businessText);
const docker = (...args) => execFileSync('docker',args,{encoding:'utf8'}).trim();
try {
    if (live) {
        docker('run','--detach','--name',service,'--cgroup-parent='+slice,'--shm-size=2g',
            '--publish','127.0.0.1:8000:8000','--env','HF_HUB_OFFLINE=1','--env','VLLM_NO_USAGE_STATS=1',
            '--env','VLLM_CPU_KVCACHE_SPACE=1','--env','VLLM_CPU_OMP_THREADS_BIND=nobind','--env','OMP_NUM_THREADS=4',
            '--volume',SAR_WEIGHTS+':/model:ro',SAR_IMAGE,'/model','--host','0.0.0.0','--port','8000',
            '--generation-config','vllm','--served-model-name',budget.model,'--dtype','bfloat16','--max-model-len','8192','--max-num-seqs','1',
            '--max-num-batched-tokens','1024','--enforce-eager','--seed','12345');
        const pid = docker('inspect','--format','{{.State.Pid}}',service);
        if (!read('/proc/'+pid+'/cgroup').includes('/'+slice+'/')) throw new Error('Unmetered model process');
        const deadline = Date.now()+240000;
        for (;;) {
            if (docker('inspect','--format','{{.State.Running}}',service)!=='true'|| Date.now()>deadline)
                throw new Error('vLLM startup failed');
            const models = await fetch('http://127.0.0.1:8000/v1/models',{signal:AbortSignal.timeout(2000)})
                .then(r=>r.json()).catch(()=>null);
            if (models?.data?.some(m=>m.id===budget.model)) break;
            await delay(2000);
        }
    }
    const env = {...process.env,SAR_MODEL_MODE:live?'live':'off',SAR_INPUT:input,SAR_OUTPUT:out,
        SAR_CALL_LIMIT:String(budget.callLimit),SAR_TOKEN_LIMIT:String(budget.tokenLimit),
        CUSTOM_LLM_URL:'http://127.0.0.1:8000/v1/chat/completions',CUSTOM_LLM_MODEL:budget.model||'off',
        CUSTOM_LLM_CONTEXT_WINDOW_TOKENS:'8192',CUSTOM_LLM_MAX_OUTPUT_TOKENS:'2048'};
    const build = spawnSync('./mvnw',['-o','-B','-ntp','-pl','taxonomy-app','-am','test','-Psar-reference'],
        {cwd,env,stdio:'inherit'});
    if (build.status!==0) throw new Error('Maven failed in arm ' + arm);
    const result = json(join(out,'result.json'));
    if (result.catalogueSha256 !== budget.catalogueSha256 || result.sourceSha256 !== hash(businessText))
        throw new Error('Product input mismatch in ' + arm);
    // Read only protocol metadata from local recordings. Do not retain response or prompt text.
    if (live && existsSync('responses')) {
        for (const name of readdirSync('responses').filter(n => /^sha256-[a-f0-9]{64}\.json$/.test(n))) {
            const response = JSON.parse(json(join('responses',name)).responseBody);
            const first = response.choices[0];
            const finish = first.finish_reason;
            const diagnostics = result.diagnostics;
            diagnostics.finishReason = ['stop','length','content_filter','tool_calls'].includes(finish) ? finish : 'other';
            let answer;
            try { answer = JSON.parse(first.message.content); } catch { /* malformed or truncated */ }
            diagnostics.replySteps = Array.isArray(answer?.steps) ? answer.steps.length : null;
            diagnostics.replyTransfers = Array.isArray(answer?.transfers) ? answer.transfers.length : null;
            diagnostics.replyGaps = Array.isArray(answer?.gaps) ? answer.gaps.length : null;
        }
        writeFileSync(join(out,'result.json'),JSON.stringify(result,null,2)+'\n');
    }
    const {calls,tokens,graph,exportGraph} = result;
    const metrics = {...budget,calls,tokens,graph,exportGraph,acceleratorMs:0,
        cpuMs:currentCpu(),peakMiB:Number(read(join(group,'memory.peak')))/1048576};
    writeFileSync('response.json',JSON.stringify(metrics));
    console.error('Measured',arm,JSON.stringify({...metrics,graph:undefined,exportGraph:undefined}));
} finally {
    if (live) {
        spawnSync('docker',['logs','--tail','50',service],{stdio:'inherit'});
        spawnSync('docker',['rm','--force',service],{stdio:'inherit'});
    }
}
