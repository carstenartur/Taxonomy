import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {chromium} from 'playwright';

// Mutates only a disposable local installation. Supply a test account with the architect role.
const base = new URL(process.env.TAXONOMY_QA_BASE_URL || 'http://127.0.0.1:18080');
assert(['localhost','127.0.0.1','[::1]'].includes(base.hostname));
const dir = 'taxonomy-knowledge/src/main/resources/catalogue/administration/';
const cases = ['fim-99107023037000.json','fim-process.json'];
const browser = await chromium.launch({headless:true,...(process.env.CHROMIUM_EXECUTABLE ?
    {executablePath:process.env.CHROMIUM_EXECUTABLE} : {})});
try {
    const session = await browser.newContext({locale:'de-DE'});
    const page = await session.newPage();
    page.setDefaultTimeout(60000);
    await page.goto(new URL('/?lang=de#analyze',base).href,{waitUntil:'domcontentloaded'});
    if (new URL(page.url()).pathname.includes('login')) {
        await page.locator('[name=username]').fill(process.env.TAXONOMY_QA_USER || 'admin');
        await page.locator('[name=password]').fill(process.env.TAXONOMY_QA_PASSWORD);
        await Promise.all([page.waitForURL(url => !url.pathname.includes('login'),{waitUntil:'domcontentloaded'}),page.locator('button[type=submit]').click()]);
    }
    await page.waitForFunction(() => window.TaxonomyAnalysisSession?.state?.().ready);
    if (await page.locator('#onboardingDismiss').isVisible()) await page.locator('#onboardingDismiss').click();
    const control = page.locator('#analysisAdministrativeCatalogue');
    const openOptions = async () => {
        if (!(await page.locator('#analysisAdvancedControls').evaluate(el => el.open)))
            await page.locator('#analysisAdvancedControls > summary').click();
    };
    const workspaceReady = () => page.waitForFunction(() => window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId
        && window.TaxonomyAnalysisSession?.state?.().ready);
    await workspaceReady();
    const originalScope = await page.evaluate(() => window.TaxonomyArchitectureWorkflow.getScope());
    const search = async id => {
        const received = page.waitForResponse(response => response.url().includes('/api/analysis/preview?')
            && response.request().method() === 'POST' && response.request().postDataJSON()?.businessText === id);
        await page.locator('#businessText').fill(id);
        const response = await received;
        assert.equal(response.status(),200);
        return response.json();
    };
    await openOptions();
    await page.locator('#administrativeCatalogueBrowser > summary').click();
    await page.locator('#analysisPreviewLive').check();
    await openOptions();
    const heads = [];
    for (const file of cases) {
        await page.locator('#administrativeCatalogueFile').setInputFiles({
            name:file,mimeType:'application/json',buffer:await readFile(dir + file)});
        const received = page.waitForResponse(r => r.request().method() === 'POST'
            && r.url().includes('/api/integrations/fim/administrative-catalogues?'));
        await page.locator('#administrativeCatalogueImport').click();
        const response = await received;
        assert.equal(response.status(),200,'workspace FIM import: ' + await response.text());
        const head = (await response.json()).importedHead;
        assert.match(head,/^[a-f0-9]{40}$/);
        await page.waitForFunction(h => document.querySelector('#analysisAdministrativeCatalogue').value === h,head);
        heads.push(head);
    }
    assert.notEqual(heads[0],heads[1]);
    await page.reload();
    await workspaceReady();
    await openOptions();
    await page.locator('#administrativeCatalogueBrowser > summary').click();
    await page.waitForFunction(old => Array.from(document.querySelector('#analysisAdministrativeCatalogue').options)
        .some(option => option.value === old),heads[0]);
    await control.selectOption(heads[0]);
    await page.locator('#analysisPreviewLive').check();
    await openOptions();
    const first = await search('Wohngeld 99107023037000');
    assert.equal(first.publicAdministrationRevision,heads[0]);
    assert(first.administrativeSources.some(m => m.source.externalId === '99107023037000'));
    const sampledHashes = await page.evaluate(async pins => {
        const sets = await Promise.all(pins.map(pin => window.AnalysisApi.administrativeSources(pin)));
        return sets.map(rows => rows.find(row => row.scheme === 'FIM-PROZESS').sourceSha256);
    },heads);
    assert.notEqual(sampledHashes[0],sampledHashes[1]);
    const pinnedUrl = async (repositoryId,workspaceId,branch) => page.evaluate(p => {
        const url = new URL(window.TaxonomyArchitectureWorkspaceController.urlFor(new URL(location.href),
            {kind:'analysis',repositoryId:p.repositoryId,branch:p.branch,
             workspaceScopeKey:p.workspaceId || '__shared__',workspaceId:p.workspaceId},'/'));
        url.hash = 'analyze';
        return url.href;
    },{repositoryId,workspaceId,branch});
    const centralPin = new URL('/api/analysis/administrative-catalogues',base);
    for (const [key,value] of Object.entries({repositoryId:originalScope.repositoryId,workspaceId:'',
        workspaceScopeKey:'__shared__',branch:originalScope.branch})) centralPin.searchParams.set(key,value);
    const exact = await page.request.get(centralPin.href);
    assert.equal(exact.status(),200);
    assert.equal((await exact.json()).importedHead,'0'.repeat(40));
    const next = await page.evaluate(scope => window.TaxonomyApiClient.sendJson(
        '/api/repositories/' + encodeURIComponent(scope.repositoryId) + '/workspaces',
        {sourceBranch:scope.branch,displayName:'FIM import QA ' + Date.now()},'POST',{pinnedWorkspaceId:'',retries:0}),originalScope);
    assert(next.workspaceId && next.workspaceId !== originalScope.workspaceId && next.sourceRepositoryId);
    await Promise.all([page.waitForNavigation({waitUntil:'domcontentloaded'}),
        page.evaluate(id => window.TaxonomyWorkspaceApi.switchWorkspace(id),next.workspaceId)]);
    await page.goto(await pinnedUrl(next.sourceRepositoryId,next.workspaceId,next.currentBranch));
    await page.waitForFunction(id => window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId === id,next.workspaceId);
    // A source URL is parsed before the session has committed its new workspace. Wait for both lifecycles.
    await page.waitForFunction(async id => {
        await window.TaxonomyArchitectureWorkspace?.ready?.();
        if (window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId !== id) return false;
        try {
            const available = await window.AnalysisApi.administrativeRevisions();
            return available.importedHead === '0'.repeat(40);
        } catch (error) {
            if (error.code === 'ABORTED' || error.status === 409) return false;
            throw new Error('FIM availability after source switch: ' + error.status + '/' + error.code);
        }
    },next.workspaceId,{polling:300});
    const availability = await page.evaluate(() => window.AnalysisApi.administrativeRevisions());
    assert.equal(availability.importedHead,'0'.repeat(40));
    const foreign = await page.evaluate(async pin => {
        try { await window.AnalysisApi.administrativeSources(pin); return 200; }
        catch (error) { return error.status; }
    },heads[0]);
    assert.equal(foreign,404);
    console.log(JSON.stringify({cases,verifiedHistoricalRevision:heads[0],newerRevision:heads[1],foreignScopeStatus:foreign}));
} finally {
    await browser.close();
}
