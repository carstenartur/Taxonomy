import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {review, coverage, reviewHybrid} from './review.mjs';

const read = path => JSON.parse(readFileSync(new URL(path,import.meta.url),'utf8'));
const catalogue = read('../../taxonomy-knowledge/src/main/resources/data/prepared-catalogue-relations-v1.json');
const selection = read('./chat-selection.json');

test('existing chat and conditional DNS dependency remain distinct in both languages', () => {
    for (const language of ['de','en']) {
        const result = review(catalogue,{...selection,language});
        assert.equal(result.reviewRequired,true);
        const [hit] = result.hits;
        assert.equal(hit.component.code,'UA-1277');
        const direct = hit.paths.find(p => p.kind === 'direct' && p.steps[0].target.code === 'CR-1060');
        const indirect = hit.paths.find(p => p.kind === 'indirect' && p.steps[1].target.code === 'CR-1080');
        assert.equal(direct.steps[0].target.listedInModel,true);
        assert.deepEqual(indirect.steps[0],direct.steps[0]);
        assert.deepEqual(indirect.steps.map(s => s.relation),['USES','DEPENDS_ON']);
        const dns = indirect.steps[1];
        assert.equal(dns.target.listedInModel,false);
        assert.ok(dns.conditions.some(c => c.includes('DNS')));
        assert.ok(dns.rationale.includes(language === 'de' ? 'direkt konfigurierten' : 'Directly configured'));
        assert.ok(dns.evidence.some(e => e.code === 'CR-1080' && e.quote.length > 0));
    }
});

test('unknown UUIDs keep their rank and incoming edges are not reversed', () => {
    const dns = '92db9afd-4dab-4e76-9ba6-0287ded2d4e7';
    const unknown = '00000000-0000-0000-0000-000000000000';
    const rankedUuids = [unknown,dns,...selection.rankedUuids];
    const {hits} = review(catalogue,{...selection,rankedUuids});
    assert.deepEqual(hits.map(h => h.rank),[1,2,3]);
    assert.deepEqual(hits.map(h => h.component.uuid),rankedUuids);
    assert.equal(hits[0].component.code,null);
    assert.deepEqual(hits[0].paths,[]);
    assert.ok(!hits[1].paths.some(p => p.steps[0].target.code === 'CR-1060'));
});

test('cycles are not reported as indirect dependencies', () => {
    const first = catalogue.entries.find(e => e.sourceCode === 'UA-1277' && e.targetCode === 'CR-1060');
    const reverse = {...first,sourceUuid:first.targetUuid,sourceCode:first.targetCode,
        targetUuid:first.sourceUuid,targetCode:first.sourceCode,relationType:'DEPENDS_ON'};
    const result = review({...catalogue,entries:[first,reverse]},selection);
    assert.deepEqual(result.hits[0].paths.map(p => p.kind),['direct']);
});

test('coverage counts direct paths once even when they have indirect extensions', () => {
    const entries = catalogue.entries.filter(e => (e.sourceCode === 'UA-1277' && e.targetCode === 'CR-1060') ||
        (e.sourceCode === 'CR-1060' && e.targetCode === 'CR-1080'));
    assert.deepEqual(coverage({...catalogue,entries}),{endpoints:3,withPaths:2,direct:2,indirect:1});
});

test('mixed editions, duplicate hits and ambiguous identities fail closed', () => {
    for (const patch of [{catalogueId:'another'},{definitionFingerprint:'stale'},
            {language:'unknown'},{rankedUuids:['UA-1277']},{rankedUuids:[]},{rankedUuids:Array(2).fill(selection.rankedUuids[0])}]) {
        assert.throws(() => review(catalogue,{...selection,...patch}));
    }
    const original = catalogue.entries.find(e => e.sourceCode === 'UA-1277');
    const duplicate = {...original,sourceUuid:'different'};
    assert.throws(() => review({...catalogue, entries:[original,duplicate]},selection),/Ambiguous/);
});

const {rankedUuids, ...scope} = selection;
const chat = {code:'UA-1277', uuid:rankedUuids[0],
    descriptionEn:'Users can send discrete text-based messages in near real-time to other addressable users.'};
const other = {code:'UNLISTED', uuid:'00000000-0000-0000-0000-000000000000'};

test('hybrid export preserves every rank and checks the quoted passage against the actual hit', () => {
    const rows = [other,{...chat, children:[{descriptionEn:'private nested value'}]}];
    const result = reviewHybrid(catalogue,scope,rows);
    assert.deepEqual(result.hits.map(h => h.rank),[1,2]);
    assert.equal(result.hits[0].catalogueMatch,'UNLISTED');
    assert.equal(result.hits[0].paths.length,0);
    const hit = result.hits[1];
    assert.equal(hit.catalogueMatch,'IDENTITY_MATCH');
    assert.equal(hit.sourcePassages[0].check,'VERBATIM');
    assert.equal(hit.sourcePassages[0].field,'descriptionEn');
    assert.ok(chat.descriptionEn.includes(hit.sourcePassages[0].quote));
    assert.equal(hit.paths[0].steps[0].target.listedInModel,true);
    assert.equal(result.reviewRequired,true);
    assert.ok(!JSON.stringify(result).includes('private nested value'));
});

test('missing fields and changed passages are separate from successful source checks', () => {
    const check = descriptionEn => reviewHybrid(catalogue,scope,[{...chat,descriptionEn}])
        .hits[0].sourcePassages[0].check;
    assert.equal(check(undefined),'FIELD_UNAVAILABLE');
    assert.equal(check('A different description'),'QUOTE_NOT_FOUND');
    assert.deepEqual(reviewHybrid(catalogue,scope,[]).hits,[]);
});

test('hybrid replay rejects ambiguous identities and competing rankings', () => {
    for (const rows of [[chat,chat], [chat,{...other,code:chat.code}], [{...chat,code:'CR-1060'}],
            [{...other,code:chat.code}], [{code:chat.code}], {rows:[chat]}, [null]]) {
        assert.throws(() => reviewHybrid(catalogue,scope,rows),/Invalid|identity disagree|Expected only/);
    }
    assert.throws(() => reviewHybrid(catalogue,selection,[chat]),/Expected only/);
});
