import test, {before, after} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {chromium} from 'playwright';

const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT || path.resolve('taxonomy-app/src/main/resources');
let browser, index, workbench;
before(async () => {
    index = await readFile(path.join(resources, 'templates/index.html'), 'utf8');
    workbench = await readFile(path.join(resources, 'templates/architecture-workbench.html'), 'utf8');
    browser = await chromium.launch({headless: true,
        ...(process.env.CHROMIUM_EXECUTABLE ? {executablePath: process.env.CHROMIUM_EXECUTABLE} : {}),
        args: ['--no-sandbox', '--disable-dev-shm-usage']});
});
after(async () => { await browser?.close(); });

async function fixture() {
    const page = await browser.newPage();
    page.errors = [];
    page.on('pageerror', error => page.errors.push(error.message));
    await page.route('http://subviews.test/**', route => route.fulfill({contentType: 'text/html', body: ''}));
    await page.goto('http://subviews.test/');
    const groups = [
        {id: 'architectureSubTabs', page: 'architecture', panes: ['subtab-arch-overview', 'subtab-arch-relations', 'subtab-arch-export']},
        {id: 'versionsSubTabs', page: 'versions', panes: ['versions-history', 'versions-variants', 'versions-save', 'versions-sync']}
    ];
    const content = groups.map(group => {
        const navigation = index.match(new RegExp('<ul[^>]*id="' + group.id + '"[^>]*>[\\s\\S]*?</ul>'))?.[0];
        assert.ok(navigation, 'Use the production subview navigation');
        const panes = group.panes.map(id => {
            const opening = index.match(new RegExp('<div id="' + id + '"[^>]*>'))?.[0];
            assert.ok(opening, 'Use the production pane attributes for ' + id);
            return opening + '<p>View content</p><button type="button">Read details</button></div>';
        }).join('');
        return '<section id="tab-' + group.page + '" class="d-none">' + navigation + panes + '</section>';
    }).join('');
    await page.setContent('<html><head><link data-taxonomy-ergonomics><style>.d-none{display:none!important}</style></head><body>'
        + '<main><div id="leftPanel"></div><div id="rightPanel"><section id="tab-analyze"></section>'
        + content + '</div></main></body></html>');
    await page.evaluate(() => {
        window.TaxonomyI18n = {t: key => key};
        window.variantReads = 0;
        window.TaxonomyVariants = {refresh: () => { window.variantReads++; }};
    });
    await page.addScriptTag({path: path.join(resources, 'static/js/shared/taxonomy-utils.js')});
    await page.addScriptTag({path: path.join(resources, 'static/js/versioning/taxonomy-versions.js')});
    await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
    const navigation = index.match(/<!-- Page Navigation Script -->\s*<script>([\s\S]*?)<\/script>/)?.[1];
    assert.ok(navigation, 'Use the production navigation lifecycle');
    await page.addScriptTag({content: navigation});
    return page;
}

for (const group of [
    {id: 'architectureSubTabs', page: 'architecture'},
    {id: 'versionsSubTabs', page: 'versions'}
]) {
    test(group.page + ' subviews expose selection and support manual keyboard activation', async () => {
        const page = await fixture();
        try {
            await page.evaluate(name => window.navigateToPage(name), group.page);
            const list = page.locator('#' + group.id);
            const tabs = list.locator('.nav-link');
            assert.equal(await list.getAttribute('role'), 'tablist');
            assert.equal(await tabs.first().getAttribute('aria-selected'), 'true');
            assert.equal(await list.locator('[tabindex="0"]').count(), 1);
            await tabs.first().focus();
            await page.keyboard.press('ArrowRight');
            assert.equal(await tabs.nth(1).evaluate(node => node === document.activeElement), true);
            assert.equal(await tabs.first().getAttribute('aria-selected'), 'true', 'Arrows focus without loading another view');
            assert.equal(await page.evaluate(() => window.variantReads), 0);
            await page.keyboard.press('Enter');
            assert.equal(await tabs.nth(1).getAttribute('aria-selected'), 'true');
            assert.equal(await list.locator('[aria-selected="true"]').count(), 1);
            const pane = page.locator('#' + await tabs.nth(1).getAttribute('aria-controls'));
            assert.equal(await pane.getAttribute('role'), 'tabpanel');
            assert.equal(await pane.getAttribute('aria-labelledby'), await tabs.nth(1).getAttribute('id'));
            assert.equal(await pane.isVisible(), true);
            await page.keyboard.press('End');
            assert.equal(await tabs.last().evaluate(node => node === document.activeElement), true);
            await page.keyboard.press('Space');
            assert.equal(await tabs.last().getAttribute('aria-selected'), 'true');
            await page.keyboard.press('Home');
            await page.keyboard.press('Enter');
            assert.equal(await tabs.first().getAttribute('aria-selected'), 'true');
            await page.keyboard.press('Tab');
            assert.equal(await page.locator('#' + await tabs.first().getAttribute('aria-controls')).evaluate(node => node === document.activeElement), true);
            assert.deepEqual(page.errors, []);
        } finally { await page.close(); }
    });
}

test('the workbench fragment exposes one main landmark when embedded and when standalone', async () => {
    const page = await browser.newPage({javaScriptEnabled: false});
    try {
        // Landmark assertions need the original markup, without executing scripts or loading resources.
        await page.route('**/*', route => route.abort());
        await page.setContent(workbench);
        assert.equal(await page.getByRole('main').count(), 1, 'Standalone architecture has one main landmark');
        const fragment = await page.locator('.architecture-snapshot-content').evaluate(node => node.outerHTML);
        const main = index.match(/<div\b[^>]*id="mainContent"[^>]*>/)?.[0];
        assert.ok(main, 'Use the application main landmark');
        await page.setContent(main + fragment + '</div>');
        assert.equal(await page.getByRole('main').count(), 1, 'Embedding the shared fragment must not nest main landmarks');
    } finally { await page.close(); }
});
