import {test} from 'node:test';
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createServer} from 'node:http';
import {once} from 'node:events';
import {createInterface} from 'node:readline';
import {fileURLToPath} from 'node:url';

test('stdio transport pins the read scope, rejects redirects and does not cache authorization',
    {timeout:15000}, async t => {
    const calls = [];
    const scope = {actor:'reader', repositoryId:'repo', workspaceScopeKey:'room', branch:'feature/a'};
    const server = createServer((req,res) => {
        calls.push({url:req.url, method:req.method, auth:req.headers.authorization});
        if (calls.length === 2) return res.writeHead(302,{location:'/other'}).end();
        if (calls.length >= 3) return res.writeHead(403).end('private-error');
        res.writeHead(200,{'content-type':'application/json'});
        res.end(JSON.stringify({context:{...scope,revision:3},requirements:[],dependencies:[]}));
    });
    const {send,receive,child,exit} = await connect(t,server,scope,false);
    for (const id of [2,3,4]) {
        send({id,method:'tools/call',params:{name:'architectureContext',arguments:{}}});
        const reply = await receive();
        assert.equal(reply.id,id);
        assert.equal(reply.result.isError,id !== 2);
        if (id === 2) assert.equal(JSON.parse(reply.result.content[0].text).revision,3);
        assert.doesNotMatch(JSON.stringify(reply),/private-error|fixture/);
    }
    child.stdin.end();
    assert.equal((await exit)[0],0);
    assert.equal(calls.length,3);
    for (const call of calls) {
        assert.equal(call.method,'GET');
        assert.equal(call.auth,'Basic ' + Buffer.from('reader:fixture').toString('base64'));
        const url = new URL(call.url,'http://127.0.0.1');
        assert.equal(url.pathname,'/demo/api/architecture/lifecycle');
        assert.deepEqual(Object.fromEntries(url.searchParams),{repositoryId:'repo',workspaceScopeKey:'room',branch:'feature/a'});
    }
});

async function connect(t,server,scope,enablePreview) {
    server.listen(0,'127.0.0.1');
    await once(server,'listening');
    t.after(() => server.close());
    const child = spawn(process.execPath,[fileURLToPath(new URL('./stdio.mjs',import.meta.url))], {
        env:{TAXONOMY_URL:'http://127.0.0.1:' + server.address().port + '/demo',
            TAXONOMY_ACTOR:scope.actor, TAXONOMY_PASSWORD:'fixture',
            TAXONOMY_REPOSITORY:scope.repositoryId, TAXONOMY_WORKSPACE:scope.workspaceScopeKey,
            TAXONOMY_BRANCH:scope.branch, TAXONOMY_ENABLE_PREVIEW:enablePreview ? '1' : '0'}
    });
    t.after(() => { if (child.exitCode === null) child.kill(); });
    const exit = once(child,'close');
    const lines = createInterface({input:child.stdout})[Symbol.asyncIterator]();
    const send = msg => child.stdin.write(JSON.stringify({jsonrpc:'2.0',...msg}) + '\n');
    const receive = async () => JSON.parse((await lines.next()).value);
    send({id:1,method:'initialize',params:{protocolVersion:'2025-11-25',capabilities:{},
        clientInfo:{name:'fixture',version:'1'}}});
    assert.equal((await receive()).result.protocolVersion,'2025-11-25');
    send({method:'notifications/initialized'});
    return {send,receive,child,exit};
}

test('stdio sends one conditional preview with fresh metadata and never applies it',
    {timeout:15000}, async t => {
    const calls = [];
    const scope = {actor:'editor', repositoryId:'repo', workspaceScopeKey:'room', branch:'feature/a'};
    const context = {...scope,commit:'b'.repeat(40),revision:7,writeMode:'PRIVATE_WORKSPACE'};
    const server = createServer(async (req,res) => {
        let body = '';
        for await (const chunk of req) body += chunk;
        calls.push({url:req.url, method:req.method, headers:req.headers, body});
        res.writeHead(200,{'content-type':'application/json'});
        if (req.method === 'GET') {
            res.end(JSON.stringify({context, mayEdit:true, projectionState:'READY', publicationState:'CHECKPOINTED',
                requirements:[{id:'REQ-1',version:2,contentHash:'a'.repeat(64),text:'Emergency chat'}],
                dependencies:[{id:'element:system',kind:'element'}]}));
        } else {
            res.end(JSON.stringify({context, fingerprint:'d'.repeat(64),
                changes:['element:chat','relation:system CONTAINS chat','mapping:REQ-1 -> chat']
                    .map(id => ({id, before:null, after:'added ' + id}))}));
        }
    });
    const {send,receive,child,exit} = await connect(t,server,scope,true);
    send({id:2,method:'tools/call',params:{name:'prepareArchitectureChange',arguments:{
        baseCommit:context.commit, revision:7, requirementId:'REQ-1', evidenceQuote:'Emergency chat',
        elementId:'chat',elementType:'Component',title:'Emergency channel',existingElement:'element:system',
        direction:'fromExisting',relationType:'CONTAINS',rationale:'Communication during outages'}}});
    const reply = await receive();
    assert.equal(reply.result.isError,false);
    assert.equal(JSON.parse(reply.result.content[0].text).approved,false);
    child.stdin.end();
    assert.equal((await exit)[0],0);
    assert.deepEqual(calls.map(c => c.method),['GET','POST']);
    const post = calls[1];
    assert.equal(post.url,'/demo/api/architecture/editor/change-sets/preview');
    assert.equal(post.headers['if-match'],'"workspace-revision-7"');
    assert.equal(post.headers['content-type'],'application/json');
    assert.equal(post.headers.authorization,'Basic ' + Buffer.from('editor:fixture').toString('base64'));
    const request = JSON.parse(post.body);
    assert.deepEqual(request.context,context);
    assert.deepEqual(request.relation,{sourceId:'system',relationType:'CONTAINS',targetId:'chat',properties:{}});
    assert.equal(request.previewFingerprint,null);
    for (const key of ['commandId','correlationId','causationId']) {
        assert.match(request.metadata[key],/^[0-9a-f-]{36}$/);
    }
});
