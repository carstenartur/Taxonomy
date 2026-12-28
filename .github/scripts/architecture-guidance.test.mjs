import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {compile,prepare} from '../../tools/architecture-guidance/prepare.mjs';

test('The prepared architecture profile matches the catalogue and its coverage report', () => {
    const read = path => readFileSync(new URL('../../' + path,import.meta.url),'utf8');
    const data = 'taxonomy-knowledge/src/main/resources/data/';
    const profile = JSON.parse(read('tools/architecture-guidance/profiles/naf41.json'));
    const coverage = JSON.parse(read(data + 'catalogue-release-coverage-v1.json'));
    const pack = JSON.parse(read(data + 'prepared-catalogue-relations-v1.json'));
    const result = prepare(profile,coverage,pack);
    assert.deepEqual(result.summary,JSON.parse(read('tools/architecture-guidance/coverage/naf41.json')));
    assert.equal(JSON.stringify(compile(profile,result)) + '\n',read(data + 'architecture-guidance/naf41.json'));
});

test('Architecture guidance rules, example graphs and budget controls', async () => {
    await import('../../tools/architecture-guidance/test.mjs');
});
