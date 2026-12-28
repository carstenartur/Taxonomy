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
    server.listen(0,'127.0.0.1');
    await once(server,'listening');
    t.after(() => server.close());
    const child = spawn(process.execPath,[fileURLToPath(new URL('./stdio.mjs',import.meta.url))], {
        env:{TAXONOMY_URL:'http://127.0.0.1:' + server.address().port + '/demo',
            TAXONOMY_ACTOR:scope.actor, TAXONOMY_PASSWORD:'fixture',
            TAXONOMY_REPOSITORY:scope.repositoryId, TAXONOMY_WORKSPACE:scope.workspaceScopeKey,
            TAXONOMY_BRANCH:scope.branch}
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
