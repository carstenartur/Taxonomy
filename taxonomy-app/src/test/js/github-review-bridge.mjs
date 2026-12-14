// Invoked by ArchitectureLifecycleServiceTest with serialized production data at two real commits.
import assert from 'node:assert/strict';
import {readFile, writeFile} from 'node:fs/promises';
import {createServer} from 'node:http';
import {dirname, join} from 'node:path';
import {run} from '../../../../tools/github-review.mjs';

const [before, checkpoint, after, moved] = JSON.parse(await readFile(process.argv[2], 'utf8'));
const {repositoryId, workspaceScopeKey, branch, revision, commit} = before.context;
let current = before;
let historical = checkpoint;
process.env.TAXONOMY_REVIEW_AUTHORIZATION = 'Bearer fixture-only';
const server = createServer((request, response) => {
    const url = new URL(request.url, 'http://127.0.0.1');
    assert.equal(request.method, 'GET');
    assert.equal(url.pathname, '/prefix/api/architecture/lifecycle');
    assert.equal(request.headers.authorization, 'Bearer fixture-only');
    assert.equal(request.headers['x-taxonomy-workspace-id'], workspaceScopeKey);
    for (const [k, v] of Object.entries({repositoryId, workspaceScopeKey, workspaceId: workspaceScopeKey, branch})) {
        assert.equal(url.searchParams.get(k), v);
    }
    if (url.searchParams.has('commit')) assert.equal(url.searchParams.get('commit'), current.context.commit);
    response.writeHead(200, {'Content-Type': 'application/json'});
    response.end(JSON.stringify(url.searchParams.has('commit') ? historical : current));
});
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
try {
    const out = join(dirname(process.argv[2]), 'review');
    const issue = 'https://github.com/example/test/issues/1';
    const pr = 'https://github.com/example/test/pull/2';
    const opts = ['--base', 'http://127.0.0.1:' + server.address().port + '/prefix',
        '--repository', repositoryId, '--workspace', workspaceScopeKey, '--branch', branch,
        '--project', 'HISTORY', '--requirement', 'REQ-1', '--issue', issue, '--pr', pr,
        '--propose', 'element:exporter'];
    const artifacts = [];
    let remoteCalls = 0;
    let interrupt = true;
    function fakeGitHub([action, target, ...args], body) {
        remoteCalls++;
        assert.equal(target, issue);
        if (action === 'list') {
            assert.deepEqual(args, ['--json', 'name,type,body']);
            return JSON.stringify(artifacts);
        }
        assert.equal(action, 'create');
        const [, name, , type] = args;
        assert.deepEqual(args, ['--name', name, '--type', type, '--body-file', '-']);
        if (type === 'embedded_html' && interrupt) throw new Error('simulated outage');
        artifacts.push({name, type, body});
    }
    const execute = (action, extra = [], dir = out) => run([action, ...opts, '--out', dir, ...extra], fakeGitHub);
    await assert.rejects(execute('prepare', ['--propose', 'element:missing']), /absent/);
    historical = {...checkpoint, dependencies: [...checkpoint.dependencies,
        {kind: 'mapping', id: 'mapping:OTHER -> exporter', mappingRequirementId: 'OTHER'}]};
    await assert.rejects(execute('prepare', ['--propose', 'mapping:OTHER -> exporter']), /belong to this requirement/);
    historical = checkpoint;
    current = {...before, context: {...before.context, branch: 'another'}};
    await assert.rejects(execute('prepare'), /different repository, workspace or branch/);
    current = {...before, publicationState: 'CHECKPOINT_PENDING'};
    await assert.rejects(execute('prepare'), /completed Git checkpoint/);
    current = before;
    await execute('prepare');
    await execute('check');
    current = {...before, context: {...before.context, revision: revision + 1}};
    await assert.rejects(execute('publish'), /STALE/);
    current = before;
    assert.equal(remoteCalls, 0);
    const html = await readFile(join(out, 'review.html'), 'utf8');
    const json = await readFile(join(out, 'review.json'), 'utf8');
    const review = JSON.parse(json);
    assert.equal(review.commit, commit);
    assert.equal(review.modelRevision, revision);
    assert.equal(review.requirement.version, 1);
    assert.equal(review.requirement.text, 'Export <script>alert(1)</script> [events] @team');
    assert.equal(review.decisionStatus, 'COMPLETE');
    assert.equal(review.proposed[0].id, 'element:exporter');
    assert.ok(review.reviewed.dependencies.some(d => d.id === 'relation:recorder DEPENDS_ON exporter'));
    assert.ok(html.includes(commit));
    assert.equal(review.links.issue, issue);
    assert.equal(review.links.pr, pr);
    const anchors = [...html.matchAll(/<a href="([^"]+)" rel="noreferrer">([^<]+)<\/a>/g)];
    assert.deepEqual(anchors.map(([, href, label]) => [label, href]),
        [['checkpoint', review.links.checkpoint.replaceAll('&', '&amp;')], ['issue', issue], ['pr', pr]]);
    assert.match(html, /&lt;script&gt;/);
    assert.doesNotMatch(html + json, /<script\b|fixture-only/i);
    const draft = await readFile(join(out, 'pr.md'), 'utf8');
    assert.equal(draft.match(/\[the issue\]\(([^)]+)\)/)?.[1], issue);

    await writeFile(join(out, 'review.html'), 'edited');
    await assert.rejects(execute('publish'), /modified/);
    assert.equal(remoteCalls, 0);
    await writeFile(join(out, 'review.html'), html);
    await assert.rejects(execute('publish'), /simulated outage/);
    assert.equal(artifacts.length, 1);
    interrupt = false;
    await execute('publish');
    await execute('publish');
    await execute('verify-remote');
    assert.deepEqual(artifacts.map(({type, body}) => [type, body]), [['generic', json], ['embedded_html', html]]);
    assert.ok(artifacts.every(item => draft.includes(item.name)));
    await assert.rejects(run(['verify-remote', ...opts, '--out', out], args => {
        current = after;
        return fakeGitHub(args);
    }), /workspace moved during GitHub access/);
    current = before;
    artifacts[0].body = 'edited';
    await assert.rejects(execute('publish'), /altered/);
    assert.equal(artifacts.length, 2);
    const calls = remoteCalls;
    current = after;
    historical = moved;
    await assert.rejects(execute('check'), /STALE/);
    await assert.rejects(execute('publish'), /STALE/);
    assert.equal(remoteCalls, calls);
    const next = out + '-next';
    await execute('prepare', [], next);
    const renewed = await readFile(join(next, 'review.json'), 'utf8');
    assert.equal(JSON.parse(renewed).commit, after.context.commit);
    assert.doesNotMatch(renewed, /DO NOT EXPORT/);
} finally {
    server.close();
}
