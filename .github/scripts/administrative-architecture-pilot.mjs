import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright';

// Read-only preview trial against a running local Taxonomy distribution.
const base = new URL(process.env.TAXONOMY_QA_BASE_URL || 'http://127.0.0.1:18080');
assert(['localhost', '127.0.0.1', '[::1]'].includes(base.hostname));
const output = process.env.TAXONOMY_QA_OUTPUT || 'target/administrative-architecture-pilot';
const cases = ['HANNOVER-1283', 'RAUM-002'];
const rounds = Number(process.env.TAXONOMY_QA_ROUNDS || 2);
assert(Number.isInteger(rounds) && rounds > 0);
const inputs = new Map(await Promise.all(cases.map(async id =>
    [id, (await readFile('docs/testing/municipal-acceptance/inputs/' + id + '.txt', 'utf8')).trim()])));
const sha = text => createHash('sha256').update(text).digest('hex');
const browser = await chromium.launch({ headless: true, ...(process.env.CHROMIUM_EXECUTABLE
    ? { executablePath: process.env.CHROMIUM_EXECUTABLE } : {}) });
const armOrder = [[false,false], [true,false], [true,true], [false,true]];
const rows = [];
try {
    await mkdir(output, {recursive:true});
    const page = await browser.newPage({locale:'de-DE', viewport:{width:1360, height:920}});
    await page.goto(new URL('/?lang=de#analyze', base).href);
    if (new URL(page.url()).pathname.includes('login')) {
        await page.locator('[name=username]').fill(process.env.TAXONOMY_QA_USER || 'admin');
        assert(process.env.TAXONOMY_QA_PASSWORD, 'Set TAXONOMY_QA_PASSWORD for this local application.');
        await page.locator('[name=password]').fill(process.env.TAXONOMY_QA_PASSWORD);
        await Promise.all([page.waitForURL(url => !url.pathname.includes('login')), page.locator('button[type=submit]').click()]);
    }
    await page.waitForFunction(() => window.TaxonomyAnalysisSession?.state?.().ready);
    const onboarding = page.locator('#onboardingDismiss');
    if (await onboarding.isVisible()) await onboarding.click();
    const businessText = page.locator('#businessText');
    await page.locator('#analysisPreviewLive').check();
    if (!await page.locator('#analysisPreview').evaluate(panel => panel.open))
        await page.locator('#analysisPreview > summary').click();
    let calls;
    page.on('request', request => {
        if (calls && request.method() === 'POST') {
            const key = new URL(request.url()).pathname;
            calls[key] = (calls[key] || 0) + 1;
        }
    });
    for (let round = 0; round < rounds; round++) {
        const arms = round % 2 ? [...armOrder].reverse() : armOrder;
        for (const [catalogue,fragments] of arms) {
            await businessText.fill('');
            if (!(await page.locator('#analysisAdvancedControls').evaluate(el => el.open)))
                await page.locator('#analysisAdvancedControls > summary').click();
            await page.locator('#analysisAdministrativeCatalogue').selectOption(catalogue ? 'bundled-1' : '');
            await page.locator('#analysisArchitectureFragments').setChecked(fragments);
            for (const id of round % 2 ? [...cases].reverse() : cases) {
                const text = inputs.get(id);
                const response = page.waitForResponse(res => {
                    if (!new URL(res.url()).pathname.endsWith('/api/analysis/preview')) return false;
                    const body = res.request().postDataJSON();
                    return body?.businessText === text && !!body.architectureFragments === fragments
                        && (body.publicAdministrationRevision || '') === (catalogue ? 'bundled-1' : '');
                });
                calls = {};
                await page.evaluate(() => {
                    document.querySelector('#businessText').addEventListener('input', () => {
                        performance.mark('administration-input');
                    }, {once:true});
                });
                await businessText.fill(text);
                const received = await response;
                assert.equal(received.status(), 200, await received.text());
                const result = await received.json();
                await page.waitForFunction(() => document.querySelector('#analysisPreviewResults').getAttribute('aria-busy') === 'false'
                    && document.querySelector('#analysisPreviewStatus').textContent.includes('·'));
                const inputToPaintMs = await page.evaluate(async () => {
                    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
                    return Math.round(performance.now() - performance.getEntriesByName('administration-input').at(-1).startTime);
                });
                const families = (result.architectureFragments || []).map(({id,status}) => ({id,status}));
                const sources = result.administrativeSources || [];
                const active = (result.architectureFragments || []).filter(f => f.status === 'SUGGESTED');
                for (const fragment of active) {
                    for (const role of fragment.roles.filter(role => role.evidence)) {
                        const {start,end,exactText} = role.evidence;
                        assert.equal(text.slice(start,end),exactText);
                    }
                }
                const display = await page.locator('#analysisPreviewQuestion').inputValue();
                if (active.length) assert.equal(display, 'fragments');
                const fragmentCandidateCount = new Set(active.flatMap(f => f.candidates.map(c => c.code))).size;
                const proposed = families.filter(f => f.status === 'SUGGESTED').map(f => f.id);
                const candidates = result.nodes.filter(n => n.architectureCandidate).map(n => n.code);
                const positiveWaitlist = proposed.some(f => f.toUpperCase().includes('WAITLIST'));
                const waitlistExpected = fragments && id === 'RAUM-002';
                const row = {round, id, catalogue, fragments, inputHash:sha(text), revision:result.catalogueRevision,
                    method:result.method, calls, inputToPaintMs, candidateCount:candidates.length,
                    candidateOrderHash:sha(JSON.stringify(candidates)), display, fragmentCandidateCount, families,
                    sources:sources.map(({source})=>[source.scheme,source.externalId]), sourceCount:sources.length,
                    expectedWaitlist:waitlistExpected, proposedWaitlist:positiveWaitlist};
                rows.push(row);
                await writeFile(path.join(output,'observations.json'), JSON.stringify(rows,null,2)+'\n');
                assert.equal(positiveWaitlist, waitlistExpected, JSON.stringify(row));
                if (!fragments) assert.equal(families.length,0);
                if (!catalogue) assert.equal(sources.length,0);
                if (catalogue && id === 'HANNOVER-1283') assert(sources.some(({source})=>source.scheme==='HANNOVER-SERVICE' && source.externalId==='1283'));
                if (round === 0 && fragments && catalogue) {
                    await page.locator('#analysisPreview').screenshot({path:path.join(output,id+'.png')});
                }
            }
        }
    }
    for (const row of rows) {
        const same = rows.filter(r => r.id === row.id && r.catalogue === row.catalogue && r.fragments === row.fragments);
        assert.equal(new Set(same.map(r=>r.candidateOrderHash)).size,1,'Unstable ranking for '+row.id);
        assert.equal(new Set(same.map(r=>JSON.stringify(r.families))).size,1,'Unstable fragment classifications');
        assert.equal(row.calls['/api/analysis/preview'],1);
    }
    console.log(rows.length + ' observations in ' + path.resolve(output));
} finally {
    await browser.close();
}
