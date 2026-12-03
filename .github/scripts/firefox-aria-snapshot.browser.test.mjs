/** Native Firefox regression owned by Maven's JavascriptContractTest. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import os from 'node:os';
import { execFileSync } from 'node:child_process';
import { firefox } from 'playwright';
import AxeBuilder from '@axe-core/playwright';
import { browserLaunchOptions } from './playwright-browser-runtime.mjs';

const resources = path.resolve(process.env.TAXONOMY_TEST_RESOURCE_ROOT || 'taxonomy-app/src/main/resources');
const output = path.resolve(process.env.TAXONOMY_FIREFOX_ARIA_OUTPUT || 'target/firefox-aria-snapshot');
const bootstrap = process.env.BOOTSTRAP_CSS
  ? await readFile(process.env.BOOTSTRAP_CSS, 'utf8')
  : execFileSync('unzip', ['-p', path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(), '.m2/repository'),
    'org/webjars/npm/bootstrap/5.3.9/bootstrap-5.3.9.jar'),
    'META-INF/resources/webjars/bootstrap/5.3.9/dist/css/bootstrap.min.css'], { encoding: 'utf8' });

async function loadCapturedState(page, file) {
  const capturedHtml = await readFile(file, 'utf8');
  let html = '';
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== 'http://taxonomy-aria.fixture') return route.abort();
    if (url.pathname === '/') return route.fulfill({ contentType: 'text/html', body: html });
    if (url.pathname === '/webjars/bootstrap/5.3.9/dist/css/bootstrap.min.css') {
      return route.fulfill({ contentType: 'text/css', body: bootstrap });
    }
    const staticRoot = path.join(resources, 'static');
    const asset = path.resolve(staticRoot, '.' + decodeURIComponent(url.pathname));
    if (!asset.startsWith(staticRoot + path.sep)) return route.abort();
    try {
      return route.fulfill({ body: await readFile(asset),
        contentType: asset.endsWith('.css') ? 'text/css'
          : asset.endsWith('.svg') ? 'image/svg+xml'
            : asset.endsWith('.png') ? 'image/png' : 'application/octet-stream' });
    } catch { return route.fulfill({ status: 404, body: '' }); }
  });
  // Parse a detached, inert document before removing application startup.
  // Keep page JavaScript enabled: axe requires it for its full frame analysis.
  // This is a DOM operation, not an HTML-regex sanitizer; the artifact is intact.
  html = await page.evaluate(source => {
    const document = new DOMParser().parseFromString(source, 'text/html');
    document.querySelectorAll('script').forEach(script => script.remove());
    return '<!doctype html>\n' + document.documentElement.outerHTML;
  }, capturedHtml);
  await page.goto('http://taxonomy-aria.fixture/', { waitUntil: 'load' });
}

async function loadProductionTree(page, hierarchy) {
  await page.setContent('<!doctype html><html lang="en"><head><title>Taxonomy tree evidence</title></head>'
    + '<body><main><h1>Taxonomy tree evidence</h1><div id="taxonomyTree" aria-label="Catalogue"></div></main></body></html>');
  await page.addStyleTag({ content: bootstrap });
  await page.addStyleTag({ path: path.join(resources, 'static/css/taxonomy.css') });
  await page.evaluate(() => {
    window.TaxonomyI18n = { t: (key, ...args) => key + (args.length ? ': ' + args.join(', ') : ''),
      getLocale: () => 'en' };
  });
  for (const source of ['shared/match-scale.js', 'core/taxonomy-state.js',
    'shared/taxonomy-utils.js', 'core/taxonomy-browse.js']) {
    await page.addScriptTag({ path: path.join(resources, 'static/js', source) });
  }
  await page.evaluate(hierarchy => {
    const nodes = [{ code: 'BP-1000', name: 'Business Processes', level: 1,
      description: 'A parent definition separate from its visible label.', children: hierarchy ? [
        { code: 'BP-1001', name: 'Approval', level: 2,
          description: 'A child definition separate from its visible label.', children: [
            { code: 'BP-1002', name: 'Recorded approval', level: 3, children: [] }] }] : [] }];
    Object.assign(TaxonomyState, { currentView: 'list', taxonomyData: nodes, currentScores: null });
    TaxonomyBrowse.renderView(nodes, null);
    if (hierarchy) {
      for (const code of ['BP-1000', 'BP-1001']) {
        TaxonomyBrowse.setNodeExpanded(document.querySelector('.tax-node[data-code="' + code + '"]'), true);
      }
    }
  }, hierarchy);
}

const fixtures = [
  { name: 'named-leaf', hierarchy: false },
  { name: 'owned-hierarchy', hierarchy: true }
];
// Optional CI-artifact replay adds coverage; it never replaces either regression.
if (process.env.TAXONOMY_FIREFOX_ARIA_HTML) {
  const value = process.env.TAXONOMY_FIREFOX_ARIA_HTML;
  const files = value.startsWith('[') ? JSON.parse(value) : [value];
  for (const file of files) fixtures.push({ name: path.basename(path.dirname(file)), file });
}

for (const fixture of fixtures) {
  test(`Firefox preserves ${fixture.name} through native ARIA reflection, axe and a full snapshot`, async () => {
    await mkdir(output, { recursive: true });
    const options = browserLaunchOptions('firefox');
    const browser = await firefox.launch(options);
    const context = await browser.newContext({ javaScriptEnabled: true,
      viewport: fixture.name.includes('landscape')
      ? { width: 844, height: 390 } : { width: 1440, height: 1000 } });
    const page = await context.newPage();
    let crashed = false;
    page.on('crash', () => { crashed = true; });
    try {
      if (fixture.file) await loadCapturedState(page, fixture.file);
      else await loadProductionTree(page, fixture.hierarchy);
      const ownership = await page.locator('[aria-owns]').evaluateAll(owners => owners.map(owner => ({
        refs: owner.getAttribute('aria-owns').split(/\s+/).map(id => Boolean(document.getElementById(id)))
      })));
      assert.ok(ownership.every(owner => owner.refs.every(Boolean)), 'Every owned group must exist');
      if (!fixture.file) assert.equal(ownership.length, fixture.hierarchy ? 2 : 0);
      // Main-world reflection followed by Playwright's isolated-world snapshot
      // reproduces Mozilla 2090055 even if axe changes how it reads labels.
      const references = await page.locator('.tax-node-header').first().evaluate(element =>
        Array.from(element.ariaLabelledByElements || []).map(reference => reference.id));
      assert.deepEqual(references, ['tax-node-BP-1000-code', 'tax-node-BP-1000-name']);
      const result = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
      await writeFile(path.join(output, fixture.name + '.axe.json'), JSON.stringify(result, null, 2) + '\n');
      assert.deepEqual(result.violations, [], 'The same DOM must pass the full accessibility audit');
      await page.screenshot({ path: path.join(output, fixture.name + '.png'), animations: 'disabled' });
      const snapshot = await page.locator('body').ariaSnapshot({ timeout: 30000 });
      await writeFile(path.join(output, fixture.name + '.aria.txt'), snapshot + '\n');
      assert.match(snapshot, /treeitem/);
      assert.equal(crashed, false, 'The complete ARIA snapshot must leave Firefox alive');
      if (!fixture.file) {
        assert.match(snapshot, /treeitem "BP-1000 Business Processes"/);
        if (fixture.hierarchy) {
          assert.match(snapshot, /treeitem "BP-1001 Approval"/);
          assert.match(snapshot, /treeitem "BP-1002 Recorded approval"/);
        }
      }
      await writeFile(path.join(output, fixture.name + '.runtime.json'), JSON.stringify({
        browserVersion: browser.version(), executablePath: options.executablePath || firefox.executablePath(),
        pageJavaScriptEnabled: true, fixtureMode: fixture.file ? 'inert-dom-parser' : 'production-renderer',
        owners: ownership.length, snapshotBytes: Buffer.byteLength(snapshot)
      }, null, 2) + '\n');
    } finally {
      await context.close().catch(() => {});
      await browser.close();
    }
  });
}
