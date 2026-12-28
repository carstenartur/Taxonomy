import {test} from 'node:test';
import assert from 'node:assert/strict';
import {inventory} from './inventory.mjs';

const row = {sourceUuid:'A', sourceCode:'a', targetUuid:'B', targetCode:'b', relationType:'USES',
    evidence:['a','b'].map(code => ({code, field:'title', quote:code})),
    conditions:['Bedingung'], rationale:'Grund', english:{conditions:['Condition'], rationale:'Reason'},
    publicationEvidence:[{publicationId:'doc', locator:'p. 7'}]};
const check = (...entries) => inventory({schemaVersion:1, id:'case', entries, publications:[{id:'doc'}]});

test('direction is significant, duplicates do not inflate coverage', () => {
    const reverse = {...row, sourceCode:'b', targetCode:'a', sourceUuid:'B', targetUuid:'A'};
    const report = check(row, reverse, row);
    assert.equal(report.directedEdges, 2);
    assert.equal(report.endpoints, 2);
    assert.equal(report.citedEdges, 2);
    assert.equal(report.problems.length, 1);
});

test('missing evidence, language and unresolved references are distinct findings', () => {
    const report = check({...row, evidence:row.evidence.slice(1), english:null,
        publicationEvidence:[{publicationId:'missing', locator:'p. 7'}]});
    assert.equal(report.pairedEvidence, 0);
    assert.equal(report.bilingualFields, 0);
    assert.equal(report.citedEdges, 0);
    assert.equal(report.problems.length, 3);
});

test('local evidence does not require or imply external citations', () => {
    const report = check({...row, publicationEvidence:[]});
    assert.deepEqual(report.problems, []);
    assert.equal(report.pairedEvidence, 1);
    assert.equal(report.citedEdges, 0);
});
