import assert from 'node:assert/strict';
import {mkdir, readFile, writeFile} from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';

const base = new URL(process.env.TAXONOMY_QA_BASE_URL || 'http://127.0.0.1:18080');
assert(['localhost', '127.0.0.1', '[::1]'].includes(base.hostname));
const output = process.env.TAXONOMY_QA_OUTPUT || 'target/public-model-reader';
await mkdir(output, {recursive:true});
const browser = await chromium.launch({headless:true, executablePath:process.env.CHROMIUM_EXECUTABLE});
const evidence = [];
try {
    const page = await browser.newPage({locale:'de-DE', viewport:{width:1280,height:900}});
    page.setDefaultTimeout(45000);
    await page.goto(new URL('/?lang=de#analyze', base).href, {waitUntil:'domcontentloaded'});
    if (new URL(page.url()).pathname.includes('login')) {
        await page.locator('[name=username]').fill(process.env.TAXONOMY_QA_USER || 'admin');
        await page.locator('[name=password]').fill(process.env.TAXONOMY_QA_PASSWORD);
        await Promise.all([page.waitForURL(url => !url.pathname.includes('login'), {waitUntil:'domcontentloaded'}),
            page.locator('button[type=submit]').click()]);
    }
    await page.waitForFunction(() => window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId
        && window.TaxonomyAnalysisSession?.state?.().ready);
    if (await page.locator('#onboardingDismiss').isVisible()) await page.locator('#onboardingDismiss').click();
    async function openDetails(selector) {
        const summary = page.locator(selector + ' > summary').first();
        if (!(await summary.evaluate(el => el.parentElement.open))) await summary.click();
    }
    await openDetails('#analysisAdvancedControls');
    await page.locator('#analysisAdministrativeCatalogue').selectOption('bundled-2');
    await page.locator('#analysisPreviewLive').check();
    async function preview(text, scheme) {
        const received = page.waitForResponse(r => r.request().method() === 'POST'
            && new URL(r.url()).pathname === '/api/analysis/preview' && r.request().postDataJSON()?.businessText === text);
        await page.locator('#businessText').fill(text);
        const response = await received;
        assert.equal(response.status(), 200);
        const model = (await response.json()).administrativeSources.find(m => m.source.scheme === scheme)?.source;
        assert.ok(model?.model.edges.length, scheme);
        const nodeIds = new Set(model.model.nodes.map(n => n.id));
        for (const edge of model.model.edges) assert.ok(nodeIds.has(edge.source) && nodeIds.has(edge.target));
        evidence.push({scheme, version:model.version, sha256:model.sourceSha256,
            nodes:nodeIds.size, relationships:model.model.edges.length});
        return model;
    }
    for (const [text, scheme] of [['Die Behörde muss den Bescheid zustellen.', 'FITKO'], ['Vorgangsregistrierung über die Zaken API.', 'GEMMA']]) {
        const source = await preview(text, scheme);
        await openDetails('#analysisPreview');
        const host = page.locator('#analysisAdministrativeSources');
        await host.getByText(source.title + ' · ' + source.externalId, {exact:true}).click();
        await host.getByText('Veröffentlichtes Referenzmodell', {exact:true}).click();
        await host.getByText('Beziehungen des Referenzmodells (' + source.model.edges.length + ')', {exact:true}).click();
        const first = source.model.edges[0];
        const findName = id => source.model.nodes.find(n => n.id === id).name;
        await host.getByText([findName(first.source),first.type,findName(first.target)].join(' · '),{exact:true}).first().click();
        await host.getByText(first.id,{exact:true}).first().waitFor({state:'visible'});
        await host.screenshot({path:path.join(output, scheme + '.png')});
    }
    if (process.env.TAXONOMY_EIRA_XML) {
        await openDetails('#analysisAdvancedControls');
        await openDetails('#administrativeCatalogueBrowser');
        await page.locator('#administrativeCatalogueFile').setInputFiles({name:'EIRA.xml',mimeType:'application/xml',
            buffer:await readFile(process.env.TAXONOMY_EIRA_XML)});
        const received = page.waitForResponse(r => r.request().method() === 'POST'
            && new URL(r.url()).pathname === '/api/integrations/eira/administrative-catalogues');
        await page.locator('#administrativeCatalogueImport').click();
        const response = await received;
        assert.equal(response.status(),200);
        const head = (await response.json()).importedHead;
        assert.match(head,/^[a-f0-9]{40}$/);
        await page.waitForFunction(value => document.getElementById('analysisAdministrativeCatalogue').value === value, head);
        await preview('Für die interoperable Verwaltungsleistung ist ein behördenübergreifender Dienst vorgesehen.', 'EIRA');
        const publicSet = await page.evaluate(() => window.AnalysisApi.administrativeSources('bundled-2'));
        assert.equal(publicSet.some(s => s.scheme === 'EIRA' && s.model), false);
    }
    await writeFile(path.join(output,'reader-checks.json'), JSON.stringify(evidence,null,2)+'\n');
    console.log(JSON.stringify(evidence));
} finally {
    await browser.close();
}
