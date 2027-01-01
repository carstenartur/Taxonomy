const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const decode = s => Buffer.from(s,'base64').toString('utf8');
const rows = fs.readFileSync('target/parity.tsv','utf8').split(/\r?\n/).filter(Boolean).map(line => {
    const [op,...fields] = line.split('\t');
    return op === 'parse' ? [op,decode(fields[0]),Number(fields[1]),decode(fields[2]),decode(fields[3])]
                          : [op,...fields.map(decode)];
});

function compare(api, rows) {
    const stats = {documents:0,blocks:0,merged:0,conflicts:0};
    for (const [i,row] of rows.entries()) {
        const [op,a,b,c,expected] = row;
        if (op === 'parse') {
            const projection = api.parseDsl(a);
            if (projection !== expected || JSON.parse(projection).blocks.length !== b)
                throw Error("Editor projection differs at row "+i);
            if (api.blockCount(a) !== b || api.canonicalize(a) !== c || api.canonicalize(c) !== c)
                throw Error('Parser or canonical form differs at row '+i);
            stats.documents++;
            stats.blocks += b;
        } else {
            const value = api.mergeDsl(a,b,c);
            if (value !== expected) throw Error('Merge differs at row '+i+' '+value.slice(0,200));
            const parsed = JSON.parse(value);
            if (parsed.conflicts.length) {
                if (parsed.mergedText !== null) throw Error('Partial conflict result');
                stats.conflicts++;
            } else {
                if (api.canonicalize(parsed.mergedText) !== parsed.mergedText) throw Error('Unstable merge '+i);
                stats.merged++;
            }
        }
    }
    return stats;
}
const stats = compare(require('../../../target/js/taxdsl.js'),rows);
assert.ok(stats.documents >= 8 && stats.merged > 0 && stats.conflicts > 0);
console.log('Node vs JVM',stats);

async function browserTest() {
    const {chromium} = require('playwright');
    const browser = await chromium.launch({executablePath:process.env.CHROME,headless:true});
    try {
        const page = await browser.newPage();
        const jgit = process.env.JGIT_TEAVM_TARGET;
        await page.route('https://localhost/**',route => {
            const file = new URL(route.request().url()).pathname;
            if (jgit && ['/dfs.mjs','/dfs-worker.js','/GitText.js'].includes(file))
                return route.fulfill({path:path.join(jgit,file==='/GitText.js'?'js':'classes',file.slice(1)),
                                      contentType:'text/javascript'});
            return route.fulfill({contentType:'text/html',body:'<!doctype html><title>TaxDSL tests</title>'});
        });
        await page.goto('https://localhost/');
        await page.addScriptTag({path:'target/js/taxdsl.js'});
        const actual = await page.evaluate('('+compare+')(self,'+JSON.stringify(rows)+')');
        assert.deepEqual(actual,stats);
        console.log('Chromium',browser.version(),'vs JVM',actual);
        if (jgit) await integration(page);
    } finally { await browser.close(); }
}

async function integration(page) {
    await page.evaluate(async () => {
        const {openRepository} = await import('./dfs.mjs');
        const repo = openRepository('taxdsl');
        const path = 'architecture.taxdsl';
        const base = self.canonicalize('project P-1 {\n title: "Alt";\n description: "Basis";\n}\n');
        const first = await repo.commit('main','',path,base,'Base');
        await repo.tag('base','refs/heads/main');
        await repo.branch('draft','refs/heads/main');
        await repo.commit('draft',first.value,path,base.replace('Alt','Lokal'),'Offline');
        await repo.commit('main',first.value,path,base.replace('Basis','Server'),'Remote');
    });
    await page.reload();
    await page.addScriptTag({path:'target/js/taxdsl.js'});
    const result = await page.evaluate(async () => {
        const {openRepository} = await import('./dfs.mjs');
        const repo = openRepository('taxdsl');
        const file = 'architecture.taxdsl';
        const read = async ref => (await repo.read('refs/'+ref,file)).value;
        const base = await read('tags/base'), ours = await read('heads/draft'), theirs = await read('heads/main');
        const conflict = JSON.parse(self.mergeDsl(base,ours,base.replace('Alt','Dritte')));
        const merged = JSON.parse(self.mergeDsl(base,ours,theirs));
        if (merged.conflicts.length) throw Error('Independent edits conflicted');
        const refs = (await repo.list()).value.trim().split('\n').map(line=>line.split(' '));
        await repo.commit('draft',new Map(refs).get('refs/heads/draft'),file,merged.mergedText,'Resolution');
        return [conflict.conflicts[0],await read('heads/draft'),await read('heads/main')];
    });
    assert.equal(result[0].id,'project:P-1:title');
    assert.deepEqual([result[0].base,result[0].ours,result[0].theirs],['Alt','Lokal','Dritte']);
    assert.match(result[1],/Lokal/);
    assert.match(result[1],/Server/);
    assert.doesNotMatch(result[2],/Lokal/);
    console.log('OPFS branch, base tag, reload, merge, conflict and draft commit passed');
}

if (process.argv[2] === 'browser') browserTest().catch(e=>{console.error(e);process.exitCode=1;});
