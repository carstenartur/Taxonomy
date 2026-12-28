import {test} from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import '../../tools/catalogue-evidence/inventory.test.mjs';
import '../../tools/catalogue-evidence/review.test.mjs';

test('catalogue CLI checks all supported paths without a live provider', () => {
    const script = fileURLToPath(new URL('../../tools/catalogue-evidence/check.mjs', import.meta.url));
    const output = execFileSync(process.execPath, [script, '--coverage'], {encoding:'utf8', timeout:15000});
    const report = JSON.parse(output);
    assert.deepEqual(report.problems, []);
    assert.ok(report.directedEdges > 0);
    assert.equal(report.paths.endpoints, report.endpoints);
    assert.ok(report.paths.withPaths > 0 && report.paths.withPaths <= report.endpoints);
    assert.ok(report.paths.direct > 0 && report.paths.direct <= report.directedEdges);
    assert.ok(report.paths.indirect > 0);
});
