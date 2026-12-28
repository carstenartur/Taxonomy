import {randomUUID} from 'node:crypto';
// One process per operator and workspace. Never take credentials or URLs from agent messages.
import {createInterface} from 'node:readline';
import {session} from './session.mjs';

const env = process.env;
let root;
try { root = new URL(env.TAXONOMY_URL); }
catch { throw Error('Invalid Taxonomy base URL'); }
const local = ['127.0.0.1','[::1]'].includes(root.hostname);
if ((root.protocol !== 'https:' && !(root.protocol === 'http:' && local)) ||
    root.username || root.password || root.search || root.hash) throw Error('Invalid Taxonomy base URL');
root.pathname = root.pathname.replace(/\/?$/, '/') + 'api/architecture/lifecycle';
const scope = {actor:env.TAXONOMY_ACTOR, repositoryId:env.TAXONOMY_REPOSITORY,
    workspaceScopeKey:env.TAXONOMY_WORKSPACE, branch:env.TAXONOMY_BRANCH};
if (!env.TAXONOMY_PASSWORD || !scope.actor || scope.actor.includes(':')) throw Error('Missing Basic credentials');
const authorization = 'Basic ' + Buffer.from(scope.actor + ':' + env.TAXONOMY_PASSWORD).toString('base64');
async function read(commit) {
    const url = new URL(root);
    for (const key of ['repositoryId','workspaceScopeKey','branch']) url.searchParams.set(key,scope[key]);
    if (commit) url.searchParams.set('commit',commit);
    return request(url, 'GET');
}

async function preview(proposal) {
    const body = JSON.stringify({...proposal, metadata:{...proposal.metadata,
        commandId:randomUUID(), correlationId:randomUUID(), causationId:randomUUID()}});
    return request(new URL('editor/change-sets/preview',root), 'POST', body,
        {'content-type':'application/json', 'if-match':'"workspace-revision-' + proposal.context.revision + '"'});
}

async function request(url, method, body, headers = {}) {
    const response = await fetch(url, {method, body, redirect:'error', cache:'no-store',
        signal:AbortSignal.timeout(15000), headers:{authorization,accept:'application/json',...headers}});
    if (!response.ok || !response.headers.get('content-type')?.includes('application/json')) {
        await response.body?.cancel();
        throw Error('Read failed');
    }
    return response.json();
}

const dispatch = session(scope, read, env.TAXONOMY_ENABLE_PREVIEW === '1' ? preview : undefined);

for await (const line of createInterface({input:process.stdin, crlfDelay:Infinity})) {
    let reply;
    try {
        reply = await dispatch(JSON.parse(line));
    } catch {
        reply = {jsonrpc:'2.0',id:null,error:{code:-32700,message:'Invalid message'}};
    }
    if (reply) process.stdout.write(JSON.stringify(reply) + '\n');
}
