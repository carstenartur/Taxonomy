import {publishedLocks} from '../../tools/architecture-guidance/locks.mjs';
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
    const result = prepare(profile,coverage,pack,publishedLocks(profile));
    const unavailable = JSON.parse(read('tools/architecture-guidance/locks/naf41-unavailable.json'));
    assert.deepEqual(result.unresolved,Object.keys(unavailable));
    assert.deepEqual(result.publications.map(p=>p.id),['naf41','uaf4']);
    for (const id of result.unresolved) {
        const publication = profile.publications.find(p=>p.id===id);
        assert.equal(unavailable[id].url,publication.url);
        assert.equal(unavailable[id].edition,publication.edition);
        assert.equal(unavailable[id].httpStatus,404);
    }
    assert.deepEqual(result.summary,JSON.parse(read('tools/architecture-guidance/coverage/naf41.json')));
    assert.equal(JSON.stringify(compile(profile,result)) + '\n',read(data + 'architecture-guidance/naf41.json'));
});

test('Architecture guidance rules, example graphs and budget controls', async () => {
    await import('../../tools/architecture-guidance/test.mjs');
});
