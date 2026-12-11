import assert from 'node:assert/strict';
import {after, before, test} from 'node:test';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';

const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT || path.resolve('taxonomy-app/src/main/resources');
let browser;

before(async () => {
    browser = await chromium.launch({headless:true, args:['--no-sandbox', '--disable-dev-shm-usage'],
        ...(process.env.CHROMIUM_EXECUTABLE ? {executablePath:process.env.CHROMIUM_EXECUTABLE} : {})});
});
after(async () => { await browser?.close(); });

async function fixture(t) {
    const page = await browser.newPage();
    t.after(() => page.close());
    const html = await readFile(path.join(resources, 'templates/fragments/catalogue-responsibility-workbook.html'), 'utf8');
    await page.route('http://localhost/taxonomy/', route => route.fulfill({contentType:'text/html', body:html}));
    await page.goto('http://localhost/taxonomy/');
    for (const name of ['api/architecture-editor-api.js', 'catalogue-responsibility-workbook.js']) {
        await page.addScriptTag({path:path.join(resources, 'static/js', name)});
    }
    await page.evaluate(() => {
        const context = {repositoryId:'repo', workspaceScopeKey:'private', branch:'draft', revision:4};
        window.calls = [];
        window.view = {context, editable:true};
        window.review = {changed:1, unchanged:2, newOrganizations:['Operations / IT'], issues:[], skipped:[],
            changes:[{code:'BP-1000', organization:'Operations / IT'}],
            command:{kind:'IMPORT_CATALOGUE_RESPONSIBILITIES', context, metadata:{commandId:'once'}}};
        window.TaxonomyI18n = {resolveUrl:url => '/taxonomy' + url};
        window.TaxonomyApiClient = {
            async requestJson(url, init, policy) {
                const body = init.body;
                const call = {url, revision:init.headers['If-Match'], workspace:policy.pinnedWorkspaceId,
                    context:JSON.parse(await body.get('context').text()), name:body.get('file').name,
                    selection:[body.get('idColumn'), body.get('organizationColumn'), body.get('header')],
                    skipUnknownTaxonomyIds:body.get('skipUnknownTaxonomyIds'), aborted:policy.signal.aborted};
                window.calls.push(call);
                policy.signal.addEventListener('abort', () => { call.aborted = true; });
                if (url.includes('/inspect?')) {
                    return {sheetName:'Liste', columnCount:3, rows:[{rowNumber:3, cells:['Name', 'Ignore', 'Kennung']},
                        {rowNumber:4, cells:['Operations / IT', '', 'bp-1000 Business Processes']}]};
                }
                return window.delayed || window.review;
            },
            async request(url, init) {
                window.calls.push({url, command:JSON.parse(init.body)});
                return window.executionDelayed || {json:async () => ({context:{...context, revision:5}})};
            }
        };
        const root = document.getElementById('catalogueWorkbook');
        window.workbook = window.TaxonomyCatalogueWorkbook.create({root, api:window.ArchitectureEditorApi,
            t:(key, ...values) => [key, ...values].join('|'),
            onAccepted:result => { window.accepted = result.context.revision; window.workbook.reset(); },
            onStale:() => window.workbook.reset()});
        window.workbook.bind(window.view);
        root.open = true;
    });
    return page;
}
const field = (page, name) => page.locator('#catalogueWorkbook' + name);
async function upload(page) {
    await field(page, 'File').setInputFiles({name:'mapping.xlsx', mimeType:'application/octet-stream', buffer:Buffer.from('test')});
    await field(page, 'Mapping').waitFor();
}

test('Excel import previews selected columns and accepts only the reviewed revision and command', async t => {
    const page = await fixture(t);
    const url = new URL(await field(page, 'Download').getAttribute('href'), page.url());
    assert.equal(url.pathname, '/taxonomy/api/architecture/editor/catalogue-responsibilities.xlsx');
    assert.equal(url.searchParams.get('revision'), '4');
    await upload(page);
    assert.equal(await field(page, 'Header').isChecked(), false);
    assert.equal(await field(page, 'SkipUnknown').isChecked(), false);
    assert.ok((await field(page, 'Rows').innerText()).includes('bp-1000 Business Processes'));
    await field(page, 'Id').selectOption('1');
    assert.equal(await field(page, 'Review').isDisabled(), true);
    await field(page, 'Id').selectOption('2');
    await field(page, 'Unit').selectOption('0');
    await field(page, 'Header').check();
    await field(page, 'Review').click();
    await field(page, 'Result').waitFor();
    const calls = await page.evaluate(() => window.calls);
    assert.equal(calls.length, 2);
    assert.deepEqual(calls[1].selection, ['2', '0', 'true']);
    assert.equal(calls[1].skipUnknownTaxonomyIds, 'false');
    assert.equal(calls[1].name, 'mapping.xlsx');
    assert.equal(calls[1].workspace, 'private');
    assert.equal(calls[1].revision, '"workspace-revision-4"');
    assert.equal(calls[1].context.branch, 'draft');
    assert.ok((await field(page, 'Units').innerText()).includes('Operations / IT'));
    assert.equal(await field(page, 'SkippedSummary').isHidden(), true);
    await field(page, 'Apply').click();
    await page.waitForFunction(() => window.accepted === 5);
    assert.deepEqual(await page.evaluate(() => window.calls[2].command), await page.evaluate(() => window.review.command));
});

test('skipping unknown IDs is opt-in and applies the reviewed valid assignments while keeping skipped rows visible', async t => {
    const page = await fixture(t);
    await upload(page);
    await page.evaluate(() => {
        window.acceptableCommand = window.review.command;
        window.review.command = null;
        window.review.issues = [{rowNumber:4, code:'UNKNOWN_TAXONOMY_ID', value:'BP-1001 ACC Friendly'}];
    });
    await field(page, 'Review').click();
    await field(page, 'Result').waitFor();
    assert.equal(await field(page, 'Apply').isDisabled(), true);
    assert.match(await field(page, 'Fix').innerText(), /fixUnknown/);
    await field(page, 'SkipUnknown').check();
    assert.equal(await field(page, 'Result').isHidden(), true);
    assert.equal(await field(page, 'Apply').isDisabled(), true);
    assert.match(await field(page, 'Status').innerText(), /reviewAgain/);
    await page.evaluate(() => {
        window.review.skipped = window.review.issues;
        window.review.issues = [];
        window.review.command = window.acceptableCommand;
    });
    await field(page, 'Review').click();
    await field(page, 'Result').waitFor();
    assert.equal(await page.evaluate(() => window.calls.at(-1).skipUnknownTaxonomyIds), 'true');
    assert.match(await field(page, 'SkippedSummary').innerText(), /skippedSummary\|1$/);
    assert.equal(await field(page, 'SkippedDetails').evaluate(node => node.open), false);
    await field(page, 'SkippedSummary').click();
    assert.match(await field(page, 'Skipped').innerText(), /4.*UNKNOWN_TAXONOMY_ID.*BP-1001 ACC Friendly/);
    assert.equal(await field(page, 'Issues').isHidden(), true);
    assert.equal(await field(page, 'Fix').isHidden(), true);
    assert.equal(await field(page, 'NoChanges').isHidden(), true);
    assert.equal(await field(page, 'Apply').isDisabled(), false);
    await page.evaluate(() => { window.executionDelayed = new Promise(resolve => { window.finishExecution = resolve; }); });
    await field(page, 'Apply').click();
    await page.waitForFunction(() => window.calls.at(-1).command);
    for (const name of ['File', 'Id', 'Unit', 'Header', 'SkipUnknown', 'Review', 'Apply']) {
        assert.equal(await field(page, name).isDisabled(), true, name + ' must stay disabled while applying');
    }
    assert.deepEqual(await page.evaluate(() => window.calls.at(-1).command), await page.evaluate(() => window.acceptableCommand));
    await page.evaluate(() => window.finishExecution({json:async () => ({context:{...window.view.context, revision:5}})}));
    await page.waitForFunction(() => window.accepted === 5);
    assert.equal(await field(page, 'SkipUnknown').isChecked(), false);
});

test('only skipped rows leave no command and explain why there is nothing to apply', async t => {
    const page = await fixture(t);
    await upload(page);
    await field(page, 'SkipUnknown').check();
    await page.evaluate(() => {
        window.review = {changed:0, unchanged:0, newOrganizations:[], changes:[], issues:[], command:null,
            skipped:[{rowNumber:4, code:'UNKNOWN_TAXONOMY_ID', value:'BP-1001'}]};
    });
    await field(page, 'Review').click();
    await field(page, 'Result').waitFor();
    assert.match(await field(page, 'SkippedSummary').innerText(), /skippedSummary\|1$/);
    assert.equal(await field(page, 'Issues').isHidden(), true);
    assert.equal(await field(page, 'Fix').isHidden(), true);
    assert.equal(await field(page, 'NoChanges').isVisible(), true);
    assert.equal(await field(page, 'Apply').isDisabled(), true);
});

test('skipped unknown rows remain distinct from blocking ambiguous IDs and conflicting assignments', async t => {
    const page = await fixture(t);
    await upload(page);
    await field(page, 'SkipUnknown').check();
    await page.evaluate(() => {
        window.review.command = null;
        window.review.skipped = [{rowNumber:4, code:'UNKNOWN_TAXONOMY_ID', value:'BP-1001'}];
        window.review.issues = [{rowNumber:5, code:'AMBIGUOUS_TAXONOMY_ID', value:'BP-1000 BP-1016'},
            {rowNumber:7, code:'CONFLICTING_ASSIGNMENTS', value:'BP-1016'}];
    });
    await field(page, 'Review').click();
    await field(page, 'Result').waitFor();
    await field(page, 'SkippedSummary').click();
    assert.match(await field(page, 'Skipped').innerText(), /4.*UNKNOWN_TAXONOMY_ID.*BP-1001/);
    assert.doesNotMatch(await field(page, 'Issues').innerText(), /UNKNOWN_TAXONOMY_ID/);
    assert.match(await field(page, 'Issues').innerText(), /5.*AMBIGUOUS_TAXONOMY_ID/);
    assert.match(await field(page, 'Issues').innerText(), /7.*CONFLICTING_ASSIGNMENTS/);
    assert.equal(await field(page, 'Fix').isVisible(), true);
    assert.equal(await field(page, 'NoChanges').isHidden(), true);
    assert.equal(await field(page, 'Apply').isDisabled(), true);
});

test('hundreds of skipped rows stay collapsed and keep the apply action in view', async t => {
    const page = await fixture(t);
    await page.setViewportSize({width:1280, height:900});
    await upload(page);
    await field(page, 'SkipUnknown').check();
    await page.evaluate(() => {
        window.review.skipped = Array.from({length:400}, (_, index) => ({rowNumber:index + 5,
            code:'UNKNOWN_TAXONOMY_ID', value:'BP-1001 ACC Friendly and Enemy Situation Assessment'}));
    });
    await field(page, 'Review').click();
    await field(page, 'Result').waitFor();
    assert.match(await field(page, 'SkippedSummary').innerText(), /skippedSummary\|400$/);
    assert.equal(await field(page, 'SkippedDetails').evaluate(node => node.open), false);
    assert.equal(await field(page, 'Skipped').isVisible(), false);
    assert.equal(await field(page, 'Apply').isEnabled(), true);
    const applyBounds = await field(page, 'Apply').boundingBox();
    assert.ok(applyBounds.y + applyBounds.height <= 900, 'Collapsed skipped rows must not push Apply below the viewport');
    await field(page, 'SkippedSummary').click();
    assert.equal(await field(page, 'Skipped').locator('li').count(), 400);
    assert.equal(await field(page, 'Skipped').isVisible(), true);
});

test('changing the skip option aborts an in-flight preview and clears completed previews and file-level consent', async t => {
    const page = await fixture(t);
    await upload(page);
    await page.evaluate(() => { window.delayed = new Promise(resolve => { window.finish = resolve; }); });
    await field(page, 'Review').click();
    await page.waitForFunction(() => window.calls.length === 2);
    await field(page, 'SkipUnknown').check();
    assert.equal(await page.evaluate(() => window.calls[1].aborted), true);
    assert.equal(await field(page, 'Review').isDisabled(), false);
    await page.evaluate(async () => { window.finish(window.review); await window.delayed; });
    assert.equal(await field(page, 'Result').isHidden(), true);
    assert.equal(await field(page, 'Apply').isDisabled(), true);
    assert.match(await field(page, 'Status').innerText(), /reviewAgain/);
    await page.evaluate(() => { window.delayed = null; });
    await field(page, 'Review').click();
    await field(page, 'Result').waitFor();
    assert.equal(await field(page, 'Apply').isDisabled(), false);
    await field(page, 'SkipUnknown').uncheck();
    assert.equal(await field(page, 'Result').isHidden(), true);
    assert.equal(await field(page, 'Apply').isDisabled(), true);
    await field(page, 'SkipUnknown').check();
    await upload(page);
    assert.equal(await field(page, 'SkipUnknown').isChecked(), false);
    assert.equal(await field(page, 'Result').isHidden(), true);
    await field(page, 'SkipUnknown').check();
    await page.evaluate(() => window.workbook.reset());
    assert.equal(await field(page, 'SkipUnknown').isChecked(), false);
});

test('changing mappings discards previews and historical selections invalidate in-flight responses', async t => {
    const page = await fixture(t);
    await upload(page);
    await page.evaluate(() => {
        window.review.command = null;
        window.review.issues = [{rowNumber:4, code:'UNKNOWN_TAXONOMY_ID', value:'unknown'}];
    });
    await field(page, 'Review').click();
    await field(page, 'Issues').waitFor();
    assert.match(await field(page, 'Issues').innerText(), /4.*UNKNOWN_TAXONOMY_ID.*unknown/);
    assert.equal(await field(page, 'Apply').isDisabled(), true);
    await field(page, 'Header').check();
    assert.equal(await field(page, 'Result').isHidden(), true);
    await page.evaluate(() => { window.delayed = new Promise(resolve => { window.finish = resolve; }); });
    await field(page, 'Review').click();
    await page.waitForFunction(() => window.calls.length === 3);
    await page.evaluate(() => {
        window.workbook.reset();
        window.workbook.bind({...window.view, editable:false}, 'a'.repeat(40));
        window.finish(window.review);
    });
    assert.equal(await field(page, 'Import').isVisible(), false);
    assert.equal(await field(page, 'Result').isHidden(), true);
    const url = new URL(await field(page, 'Download').getAttribute('href'), page.url());
    assert.equal(url.searchParams.get('commit'), 'a'.repeat(40));
    assert.equal(url.searchParams.has('revision'), false);
});
