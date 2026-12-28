import {test} from 'node:test';
import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import '../../tools/taxonomy-mcp/session.test.mjs';
import '../../tools/taxonomy-mcp/stdio.test.mjs';

test('MCP refuses an insecure remote origin before opening the session', () => {
    const script = fileURLToPath(new URL('../../tools/taxonomy-mcp/stdio.mjs', import.meta.url));
    const result = spawnSync(process.execPath, [script], {
        input:'', encoding:'utf8', timeout:10000,
        env:{TAXONOMY_URL:'http://example.invalid/', TAXONOMY_ACTOR:'reader',
            TAXONOMY_PASSWORD:'fixture-secret', TAXONOMY_REPOSITORY:'repo',
            TAXONOMY_WORKSPACE:'room', TAXONOMY_BRANCH:'main'}
    });
    assert.ifError(result.error);
    assert.equal(result.status,1);
    assert.equal(result.stdout,'');
    assert.match(result.stderr,/Invalid Taxonomy base URL/);
    assert.doesNotMatch(result.stderr,/fixture-secret/);
});
