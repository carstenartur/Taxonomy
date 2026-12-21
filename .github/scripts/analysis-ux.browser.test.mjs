/** Native-browser regressions for the approved analysis UX fixes.
 * Run: CHROMIUM_EXECUTABLE=/usr/bin/chromium node --test .github/scripts/analysis-ux.browser.test.mjs
 * Uses the project's Playwright dependency; no provider/network calls are made.
 */
import {previewModules, progressModules, recoveryModules} from './analysis-module-fixture.mjs';
import test, { before, after } from 'node:test';
import assert from 'node:assert/strict';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright';
import { expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { execFileSync } from 'node:child_process';
import { createServer } from 'node:http';
import os from 'node:os';
import { readButtonContrast, verifyImportModeContrast } from './ui-outline-button-contrast.mjs';
import { graphScripts, scoringScripts, loadViewScripts } from './architecture-view-fixture.mjs';
import { installBrowserApiFixture } from './canonical-browser-fixture.mjs';
const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT || path.resolve('taxonomy-app/src/main/resources');
let browser;
before(async () => {
    browser = await chromium.launch({headless: true,
    ...(process.env.CHROMIUM_EXECUTABLE ? {executablePath: process.env.CHROMIUM_EXECUTABLE} : {}),
    args: ['--no-sandbox', '--disable-dev-shm-usage']}); });
after(async () => { await browser?.close(); });
async function fixture(locale = 'de', width = 1100, context) {
    const page = context ? await context.newPage() : await browser.newPage({viewport: {width, height: 768}});
    page.uiErrors=[]; page.on('pageerror',error=>page.uiErrors.push(error.message));
    await page.route('http://taxonomy.fixture/',route=>route.fulfill({contentType:'text/html',body:'<!doctype html><html></html>'}));
    await page.route('http://taxonomy.fixture/api/**',route=>route.fulfill({contentType:'application/json',body:'[]'}));
    await page.goto('http://taxonomy.fixture/');
    await page.setContent(`<html lang="${locale}"><body><nav><span id="analysisStatusActions"></span></nav>
        <main id="tab-analyze"><textarea id="businessText">Zeiterfassung</textarea>
        <button id="analyzeBtn">Analyse</button><div id="analysisRecoveryHost"></div>
        <div id="statusArea"></div><div id="taxonomyTree"></div></main></body></html>`);
    await page.evaluate(() => {
        window.TaxonomyI18n = {t: (key, ...args) => key + (args.length ? ': ' + args.join(', ') : ''),
            getLocale: () => document.documentElement.lang};
        window.TaxonomyUtils = {escapeHtml: text => String(text ?? '').replace(/[&<>"']/g,
            c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c])),
            isTaxonomyContainer: node => node.taxonomyRoot === true};
    });
    for (const css of ['taxonomy.css', 'taxonomy-analysis-recovery.css'])
        await page.addStyleTag({content:await readFile(path.join(resources, 'static/css', css), 'utf8')});
    // Load real transport and named API boundaries for migrated browse consumers.
    await installBrowserApiFixture(page, resources);
    await page.addScriptTag({path:path.join(resources,'static/js/shared/match-scale.js')});
    await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-score-state.js')});
    await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-state.js')});
    return page;
}

async function loadD3(page) {
    const source = process.env.TAXONOMY_TEST_D3_SCRIPT
        ? await readFile(process.env.TAXONOMY_TEST_D3_SCRIPT, 'utf8')
        : execFileSync('unzip', ['-p', path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(), '.m2/repository'),
                'org/webjars/npm/d3/7.9.2/d3-7.9.2.jar'), 'META-INF/resources/webjars/d3/7.9.2/dist/d3.min.js'], {encoding:'utf8'});
    await page.addScriptTag({content:source});
}

async function loadPreview(page) {
    if (!await page.evaluate(() => Boolean(window.TaxonomyRelationshipEvidence)))
        await loadViewScripts(page, resources, ['shared/relationship-evidence.js']);
    for (const script of previewModules) {
        await page.addScriptTag({path: path.join(resources, 'static/js', script)});
    }
}

async function architectureFixture(withGraph = true, withoutD3 = false) {
    const page = await fixture();
    await page.evaluate(() => {
        document.body.insertAdjacentHTML('beforeend', '<div id="architectureViewPanel"><div id="architectureViewContent"></div></div><div id="architecturePlaceholder"></div>');
    });
    if (withGraph) {
        if (!withoutD3) await loadD3(page);
        for (const css of ['taxonomy-impact-map.css', 'shared/architecture-diagram.css'])
            await page.addStyleTag({path:path.join(resources,'static/css',css)});
        await loadViewScripts(page, resources, graphScripts);
    }
    await loadViewScripts(page, resources, scoringScripts);
    return page;
}

for (const count of [1, 2]) {
    test(`small architecture with ${count} element(s) starts in the common interactive graph`, async () => {
        const page = await architectureFixture();
        try {
            await page.evaluate(count => {
                const includedElements = Array.from({length:count}, (_,i) => ({nodeCode:'BP-'+i,
                    title:'Element '+i,taxonomySheet:'BP',relevance:0.8,anchor:true,selectedForImpact:true}));
                const includedRelationships = count === 2 ? [{sourceCode:'BP-0',targetCode:'BP-1',
                    relationType:'SUPPORTS',propagatedRelevance:0.8,relationCategory:'impact'}] : [];
                TaxonomyScoring.renderArchitectureView({includedElements,includedRelationships,anchors:includedElements});
            }, count);
            await page.waitForFunction(() => document.querySelector('.impact-map-workbench')?.dataset.fitState === 'complete', null, {timeout:3000});
            assert.equal(await page.locator('#impactGraphView').isVisible(), true);
            assert.equal(await page.locator('#impactSwimView').isVisible(), false);
            assert.equal(await page.locator('#impactGraphView .impact-map-node').count(), count);
            await page.locator('#impactGraphView [data-node-id="BP-0"]').click();
            assert.match(await page.locator('.impact-map-details').textContent(), /Element 0/);
            await page.locator('.impact-view-btn[data-mode="swimlane"]').click();
            assert.equal(await page.locator('#impactSwimView').isVisible(), true);
            await page.locator('.impact-view-btn[data-mode="graph"]').click();
            assert.equal(await page.locator('#impactGraphView').isVisible(), true);
        } finally { await finish(page); }
    });
}

for (const unavailable of ['adapter', 'd3']) test(`fallback when the graph ${unavailable} is unavailable keeps the layer view usable`, async () => {
    const page = await architectureFixture(unavailable !== 'adapter', unavailable === 'd3');
    try {
        await page.evaluate(() => TaxonomyScoring.renderArchitectureView({includedElements:[
            {nodeCode:'BP-0',title:'Element',taxonomySheet:'BP',relevance:0.8,anchor:true}
        ],includedRelationships:[],anchors:[]}));
        assert.equal(await page.locator('#impactSwimView').isVisible(), true);
        assert.equal(await page.locator('#impactGraphView').isVisible(), false);
        assert.equal(await page.locator('.impact-view-btn[data-mode="graph"]').isDisabled(), true);
    } finally { await finish(page); }
});

test('replacing or clearing an architecture disposes the old graph lifecycle', async () => {
    const page = await architectureFixture();
    try {
        await page.evaluate(() => {
            const add = document.addEventListener.bind(document), remove = document.removeEventListener.bind(document);
            window.graphListenerCount = 0;
            document.addEventListener = (type, ...args) => {
                if (type === 'fullscreenchange') graphListenerCount++;
                return add(type, ...args);
            };
            document.removeEventListener = (type, ...args) => {
                if (type === 'fullscreenchange') graphListenerCount--;
                return remove(type, ...args);
            };
            window.testArchitecture = {includedElements:[{nodeCode:'BP-0',title:'Element',
                taxonomySheet:'BP',relevance:0.8,anchor:true}],includedRelationships:[],anchors:[]};
            TaxonomyScoring.renderArchitectureView(testArchitecture);
        });
        assert.equal(await page.evaluate(() => graphListenerCount), 1);
        await page.evaluate(() => TaxonomyScoring.renderArchitectureView(testArchitecture));
        assert.equal(await page.evaluate(() => graphListenerCount), 1);
        await page.evaluate(() => TaxonomyScoring.renderArchitectureView(null));
        assert.equal(await page.evaluate(() => graphListenerCount), 0);
    } finally { await finish(page); }
});
async function mountRecovery(page) {
    await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-recovery-viewport.js')});
    await page.evaluate(() => {
        window.cancels = 0; window.scopeKey = 'workspace-a/run-a';
        window.recoveryUi = TaxonomyRecoveryViewport.mount({
            text: (de,en) => document.documentElement.lang === 'de' ? de : en,
            scopeKey: () => window.scopeKey,
            cancel: () => { window.cancels++; },
            open: () => recoveryUi.open('Details','Status', (body, make) => body.append(make('p','Evidence')), [])
        });
    });
}
for (const locale of ['de','en']) {
    test(`${locale}: analysis feedback does not cover the work area`, async () => {
        const page=await fixture(locale);
        try {
            await mountRecovery(page);
            await page.evaluate(() => recoveryUi.update('Running', true, true));
            assert.notEqual(await page.locator('#analysisRecoveryBar').evaluate(e => getComputedStyle(e).position), 'fixed');
            assert.equal(await page.locator('#analysisRecoveryHost #analysisRecoveryBar').count(), 1);
        } finally { await finish(page); }
    });
    test(`${locale}: dismiss survives progress and dialog close, never cancels`, async () => {
        const page=await fixture(locale);
        try {
            await mountRecovery(page);
            await page.evaluate(() => recoveryUi.update('Running', true, true));
            assert.equal(await page.locator('#analysisRecoveryDismiss').count(), 1, 'Explicit dismiss control is missing');
            await page.locator('#analysisRecoveryDismiss').click();
            await page.evaluate(() => recoveryUi.update('More work complete', true, true));
            assert.equal(await page.locator('#analysisRecoveryBar').isVisible(), false);
            await page.locator('#analysisRecoveryReopen').click();
            assert.equal(await page.locator('#analysisRecoveryDialog').isVisible(), true);
            await page.locator('#analysisRecoveryClose').click();
            assert.equal(await page.locator('#analysisRecoveryBar').isVisible(), false);
            assert.equal(await page.evaluate(() => window.cancels), 0);
            await page.evaluate(() => { window.scopeKey='workspace-a/run-b'; recoveryUi.update('New run',true,true); });
            assert.equal(await page.locator('#analysisRecoveryBar').isVisible(), true);
        } finally { await finish(page); }
    });
    test(`${locale}: terminal feedback is on demand and empty state removes its launcher`, async () => {
        const page=await fixture(locale);
        try {
            await mountRecovery(page);
            await page.evaluate(() => recoveryUi.update('Completed', false, false));
            assert.equal(await page.locator('#analysisRecoveryBar').isVisible(), false);
            assert.equal(await page.locator('#analysisRecoveryReopen').isVisible(), true);
            await page.evaluate(() => recoveryUi.update('', false, false));
            assert.equal(await page.locator('#analysisRecoveryReopen').isVisible(), false);
        } finally { await finish(page); }
    });
    test(`${locale}: imported evidence clears stale recovery UI`, async () => {
        const page=await fixture(locale);
        try {
            await page.evaluate(() => {
                window.__TaxonomyAnalysisSessionContext={S:TaxonomyState, runtime:{workspaceId:'a',analysisGeneration:0},
                    language:()=>document.documentElement.lang};
                TaxonomyState.analysisRecovery={state:'COMPLETED'};
            });
            await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-recovery-viewport.js')});
            for (const script of recoveryModules) {
                await page.addScriptTag({path:path.join(resources, 'static/js', script)});
            }
            // Exercise the same public import event the JSON import flow uses.
            await page.evaluate(() => {
                document.getElementById('analysisRecoveryStatus').textContent='Old run';
                document.getElementById('analysisRecoveryBar').hidden=false;
                document.dispatchEvent(new CustomEvent('taxonomy:analysis-evidence-imported'));
            });
            assert.equal(await page.locator('#analysisRecoveryStatus').textContent(), '');
            assert.equal(await page.locator('#analysisRecoveryBar').isVisible(), false);
        } finally { await finish(page); }
    });
}
async function renderNode(page) {
    await loadViewScripts(page, resources, scoringScripts);
    await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-browse.js')});
    await page.evaluate(() => {
        const nodes=[{code:'BP-1000',name:'Unternehmensweite Zeiterfassung mit einem langen Knotennamen',children:[]}];
        Object.assign(TaxonomyState, {currentView:'list', taxonomyData:nodes,
            currentScores:{'BP-1000':70}, currentReasons:{'BP-1000':'Reason <script>not HTML</script>\nSecond line'},
            currentScoreDetails:{},storedBusinessText:'Zeiterfassung'});
        TaxonomyBrowse.renderView(nodes, TaxonomyState.currentScores);
    });
}

for (const locale of ['de', 'en']) test(`document report verifies the rendered product's accessible values (${locale})`, async () => {
    const context = await browser.newContext({viewport:{width:1100,height:768}});
    const page = await fixture(locale,1100,context);
    try {
        const catalogue = JSON.parse(await readFile(path.resolve('taxonomy-knowledge/src/main/resources/data/nato-taxonomy.json'),'utf8'));
        const product = catalogue.nodePatches.find(node => node.analysisRole === 'PRODUCT'
            && catalogue.nodePatches.some(parent => parent.code === node.parentCode && parent.analysisRole === 'PRODUCT_FAMILY'));
        const family = catalogue.nodePatches.find(node => node.code === product.parentCode);
        const verifier = await readFile(new URL('./document-template-report-download.mjs',import.meta.url),'utf8');
        // Execute the screenshot gate's own assertions against the real browser
        // renderer, so changing a separate test copy cannot hide a stale gate.
        const start = verifier.indexOf("        const node = document.querySelector('.tax-node[data-code=");
        const end = verifier.indexOf('\n      }',start);
        assert.ok(start >= 0 && end > start);
        const assertions = verifier.slice(start,end);
        const verify = () => page.evaluate(({assertions,code}) => {
            const product = {code};
            const view = TaxonomyState.currentView;
            const rendered = [];
            const require = (condition,message) => { if (!condition) throw new Error(message); };
            eval(assertions);
            return rendered;
        },{assertions,code:product.code});
        await page.addScriptTag({path:path.join(resources,'static/js/shared/taxonomy-utils.js')});
        await renderNode(page);
        await page.evaluate(({product,family}) => {
            const child = {...product,name:product.expectedTitle,level:2,children:[]};
            const parent = {...family,name:family.expectedTitle,level:1,children:[child]};
            TaxonomyState.taxonomyData = [{code:'IP',name:'Information Products',level:0,taxonomyRoot:true,children:[parent]}];
            TaxonomyState.currentReasons = {};
            TaxonomyState.storedBusinessText = '';
            TaxonomyScoring.applyLocalRawScores({[family.code]:40,[product.code]:80},true);
        },{product,family});
        for (const view of ['list','tabs','list']) {
            await page.evaluate(view => TaxonomyBrowse.switchView(view),view);
            const header = page.locator(`.tax-node[data-code="${product.code}"] > .tax-node-header`);
            const accessibility = await context.newCDPSession(page);
            const tree = await accessibility.send('Accessibility.getFullAXTree');
            await accessibility.detach();
            const item = tree.nodes.find(node => node.role?.value === 'treeitem' && node.name?.value.startsWith(product.code));
            assert.match(item.name.value,/80%.*32\/100/);
            assert.match(item.description.value,locale === 'de'
                ? /Produkteignung: 80 Prozent, effektive Relevanz: 32 von 100/
                : /Product suitability: 80 percent, effective relevance: 32 of 100/);
            assert.equal((await verify()).length,1);
            const names = await header.getAttribute('aria-labelledby');
            await header.evaluate(element => element.setAttribute('aria-labelledby',
                element.querySelector('.tax-code').id + ' ' + element.querySelector('.tax-name').id));
            await assert.rejects(verify,/accessible values/);
            await header.evaluate((element,value) => element.setAttribute('aria-labelledby',value),names);
            const descriptions = await header.getAttribute('aria-describedby');
            await header.evaluate(element => element.removeAttribute('aria-describedby'));
            await assert.rejects(verify,/accessible score meaning/);
            await header.evaluate((element,value) => element.setAttribute('aria-describedby',value),descriptions);
            assert.equal((await verify()).length,1);
        }
    } finally { await finish(page); await context.close(); }
});

for (const locale of ['de', 'en']) test(`UI acceptance verifies the visible percentage and its exact spoken score (${locale})`, async () => {
    const page = await fixture(locale);
    try {
        await page.addScriptTag({ path: path.join(resources, 'static/js/shared/taxonomy-utils.js') });
        await renderNode(page);
        const workflow = await readFile(new URL('./ui-acceptance.mjs', import.meta.url), 'utf8');
        const start = workflow.indexOf('    assert(await page.locator(\'[role="treeitem"]');
        const end = workflow.indexOf('\n\n    const retainedText', start);
        assert.ok(start >= 0 && end > start);
        const AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
        const check = new AsyncFunction('page', 'assert', workflow.slice(start, end));
        const verify = () => check(page, assert);
        const header = page.locator('.tax-node[data-code="BP-1000"] > .tax-node-header');
        await expect(header).toHaveAccessibleName(/70%/);
        await expect(header).toHaveAccessibleDescription(locale === 'de' ? /Bewertung: 70 Prozent/ : /Score: 70 percent/);
        await verify();
        const names = await header.getAttribute('aria-labelledby');
        await header.evaluate(element => element.setAttribute('aria-labelledby',
            element.querySelector('.tax-code').id + ' ' + element.querySelector('.tax-name').id));
        await assert.rejects(verify, /Dynamic scores/);
        await header.evaluate((element, value) => element.setAttribute('aria-labelledby', value), names);
        const descriptions = await header.getAttribute('aria-describedby');
        await header.evaluate(element => element.removeAttribute('aria-describedby'));
        await assert.rejects(verify, /Dynamic scores/);
        await header.evaluate((element, value) => element.setAttribute('aria-describedby', value), descriptions);
        const details = page.locator('#tax-node-BP-1000-details');
        const explanation = await details.textContent();
        await details.evaluate(element => element.textContent = element.textContent.replace('70', '17'));
        await assert.rejects(verify, /Dynamic scores/);
        await details.evaluate((element, value) => element.textContent = value, explanation);
        await verify();
    } finally { await finish(page); }
});

for (const locale of ['de', 'en']) test(`review gate retains zero reasons and distinguishes unassessed tree items (${locale})`, async () => {
    const page = await fixture(locale);
    try {
        await page.addScriptTag({path:path.join(resources,'static/js/shared/taxonomy-utils.js')});
        await renderNode(page);
        await page.evaluate(() => {
            const nodes = [{code:'BP-1000',name:'Recorded zero',children:[]},
                {code:'BP-1001',name:'Unassessed',children:[]}];
            Object.assign(TaxonomyState,{taxonomyData:nodes,currentScores:{'BP-1000':0},
                currentRawScores:{'BP-1000':0},currentScoreDetails:{},
                currentReasons:{'BP-1000':'QA rationale explaining zero relevance'}});
            TaxonomyBrowse.renderView(nodes,TaxonomyState.currentScores);
        });
        const workflow = await readFile(new URL('./ui-context-layout-workflow.mjs',import.meta.url),'utf8');
        const start = workflow.indexOf('    const zeroNode = page.locator(');
        const end = workflow.indexOf("    await expect(page.locator('#taskNextAction')",start);
        assert.ok(start >= 0 && end > start);
        const AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
        const check = new AsyncFunction('page','expect','selected',workflow.slice(start,end));
        const verify = () => check(page,expect.configure({timeout:500}),{firstEntry:'BP-1000'});
        const missing = page.locator('.tax-node[data-code="BP-1001"] > .tax-node-header[role="treeitem"]');
        await expect(missing).toHaveAccessibleName('BP-1001 Unassessed');
        await expect(missing).toHaveAccessibleDescription('');
        assert.equal(await missing.locator('.tax-pct').count(),0);
        await verify();
        const zero = page.locator('.tax-node[data-code="BP-1000"] > .tax-node-header[role="treeitem"]');
        await expect(zero).toHaveAccessibleName(/0%/);
        const description = await zero.getAttribute('aria-describedby');
        await zero.evaluate(element => element.removeAttribute('aria-describedby'));
        await assert.rejects(verify,/QA rationale explaining zero relevance/);
        await zero.evaluate((element,value) => element.setAttribute('aria-describedby',value),description);
        await verify();
    } finally { await finish(page); }
});

for (const locale of ['de', 'en']) test(`catalogue names match visible headers with descriptions and expanded descendants (${locale})`, async () => {
    const context = await browser.newContext({viewport:{width:1100,height:768}});
    const page = await fixture(locale,1100,context);
    try {
        const messages = await readFile(path.join(resources,`i18n/messages${locale === 'de' ? '_de' : ''}.properties`),'utf8');
        const responsibilityTemplate = messages.match(/^views\.diagram\.responsibleUnit=(.*)$/m)[1];
        await page.evaluate(template => {
            const translate = TaxonomyI18n.t;
            TaxonomyI18n.t = (key,...args) => key === 'views.diagram.responsibleUnit'
                ? template.replace('{0}',args[0]) : translate(key,...args);
            window.TaxonomyResponsibilityDisplay = {
                bindAnalysis() {},
                entry: code => code === 'BP-1000' ? {name:'Service Operations',sourceId:'qa-unit',color:'#126478'} : null
            };
        }, responsibilityTemplate);
        await page.addScriptTag({path:path.join(resources,'static/js/shared/taxonomy-utils.js')});
        await renderNode(page);
        await page.evaluate(locale => {
            document.getElementById('taxonomyTree').setAttribute('aria-label', locale === 'de' ? 'Katalog' : 'Catalogue');
            const nodes = [{code:'BP-1000', name:locale === 'de' ? 'Zeiterfassung' : 'Time capture',
                description:locale === 'de' ? 'Arbeitszeiten mit überprüfbarer Herkunft erfassen.' : 'Record working time with traceable evidence.',
                children:[{code:'BP-1001', name:locale === 'de' ? 'Freigabe' : 'Approval',
                    description:locale === 'de' ? 'Erfasste Arbeitszeiten prüfen.' : 'Review recorded working time.', children:[]}]}];
            Object.assign(TaxonomyState, {taxonomyData:nodes, currentScores:{'BP-1000':70,'BP-1001':40},
                currentReasons:{}, currentScoreDetails:{}, storedBusinessText:''});
            TaxonomyBrowse.renderView(nodes, TaxonomyState.currentScores);
            TaxonomyBrowse.setNodeExpanded(document.querySelector('.tax-node[data-code="BP-1000"]'), false);
        }, locale);
        const node = page.locator('.tax-node[data-code="BP-1000"]');
        const header = node.locator(':scope > .tax-node-header');
        const description = node.locator(':scope > .tax-description');
        const saveTreeEvidence = async state => {
            if (!process.env.TAXONOMY_TREE_EVIDENCE_DIR) return;
            const directory = path.resolve(process.env.TAXONOMY_TREE_EVIDENCE_DIR);
            await mkdir(directory,{recursive:true});
            const tree = page.locator('#taxonomyTree');
            await tree.screenshot({path:path.join(directory,`tree-${locale}-${state}.png`)});
            await writeFile(path.join(directory,`tree-${locale}-${state}.html`),await tree.evaluate(element=>element.outerHTML));
            await writeFile(path.join(directory,`tree-${locale}-${state}.aria.txt`),await tree.ariaSnapshot());
        };
        const audit = async () => {
            const result = await new AxeBuilder({page}).include('#taxonomyTree')
                .withTags(['wcag2a','wcag2aa','wcag21a','wcag21aa'])
                .options({rules:{'label-content-name-mismatch':{enabled:true}}}).analyze();
            assert.deepEqual(result.violations.map(item => ({id:item.id,nodes:item.nodes.map(n=>n.target)})), []);
        };
        await saveTreeEvidence('collapsed');
        await audit();
        assert.equal(await header.getAttribute('role'), 'treeitem');
        assert.ok((await header.getAttribute('aria-describedby')).split(' ').includes(await description.getAttribute('id')));
        assert.equal(await description.isVisible(), true);
        const accessibility = await context.newCDPSession(page);
        const axTree = await accessibility.send('Accessibility.getFullAXTree');
        const parentAx = axTree.nodes.find(item => item.role?.value === 'treeitem' && item.name?.value.startsWith('BP-1000'));
        assert.ok(parentAx.description.value.includes(await description.textContent()),
            'The actual browser accessibility tree retains the visible definition as the item description');
        assert.ok(parentAx.name.value.includes('Service Operations'));
        assert.ok(parentAx.description.value.includes(responsibilityTemplate.replace('{0}','Service Operations')),
            'The description retains the meaning of the visible responsible-unit name');
        await accessibility.detach();
        await header.focus();
        await page.keyboard.press('ArrowRight');
        const child = page.locator('.tax-node[data-code="BP-1001"] > .tax-node-header');
        await child.waitFor({state:'visible'});
        assert.equal(await header.getAttribute('aria-expanded'), 'true');
        assert.equal(await header.getAttribute('aria-owns'), await node.locator(':scope > .tax-children').getAttribute('id'));
        await saveTreeEvidence('expanded');
        await audit();
        await page.keyboard.press('ArrowRight');
        assert.equal(await child.evaluate(element => element === document.activeElement), true);
        await page.keyboard.press('ArrowLeft');
        assert.equal(await header.evaluate(element => element === document.activeElement), true);
        await page.evaluate(() => TaxonomyScoring.applyScoreToNode('BP-1000',73));
        await audit();
        assert.match(await header.evaluate(element => element.getAttribute('aria-labelledby').split(' ')
            .map(id=>document.getElementById(id).textContent).join(' ')), /73%/);
        await page.evaluate(() => document.getElementById('taxonomyTree').classList.add('hide-descriptions'));
        await audit();
        assert.equal(await description.isVisible(), false);
        await page.keyboard.press('ArrowLeft');
        assert.equal(await header.getAttribute('aria-expanded'), 'false');
        assert.equal(await header.evaluate(element => element === document.activeElement), true);
        // Exercise the production interactive result path, including the action
        // inserted after the initial render and its capturing accessible dialog.
        await page.evaluate(() => {
            TaxonomyState.interactiveMode = true;
            TaxonomyState.storedBusinessText = 'A reviewed requirement';
            TaxonomyState.evaluatedNodes.delete('BP-1000');
            delete TaxonomyState.currentScores['BP-1001'];
            TaxonomyScoring.applyScoreToNode('BP-1001',null);
            window.__taxonomyFixtureFetch = async input => new URL(input,location.href).pathname === '/api/analyze-node'
                ? Response.json({scores:{'BP-1001':40},reasons:{'BP-1001':'Reviewed child evidence'}})
                : Response.json([]);
        });
        await page.keyboard.press('ArrowRight');
        const manual = child.locator('.tax-manual-btn');
        await manual.waitFor({state:'visible'});
        await saveTreeEvidence('interactive');
        await audit();
        await manual.click();
        await page.getByRole('spinbutton').fill('61');
        await page.locator('#taxonomyAccessibleDialogConfirm').click();
        await page.waitForFunction(() => TaxonomyState.currentScores['BP-1001'] === 61);
        assert.equal(await page.locator('#taxonomyAccessibleDialog').isVisible(), false);
        await page.evaluate(() => { TaxonomyState.interactiveMode = false; TaxonomyScoring.syncVisibleScoreNodes(); });
        await audit();
        // Add coverage before a streamed score so the accessible label must
        // follow the real DOM order, including both partial and unassessed states.
        await page.evaluate(() => {
            window.__TaxonomyAnalysisSessionContext = {S:TaxonomyState, runtime:{workspaceId:'qa',analysisGeneration:0},
                language:()=>document.documentElement.lang};
            TaxonomyScoring.applyScoreToNode('BP-1000',null);
            delete TaxonomyState.currentScores['BP-1001'];
            TaxonomyScoring.applyScoreToNode('BP-1001',null);
            TaxonomyState.analysisCoverage = {failedOrBlockedNodes:1,nodes:{
                'BP-1000':{state:'ASSESSED',descendants:'PARTIAL'},
                'BP-1001':{state:'UNKNOWN',descendants:'UNASSESSED',reason:'LEFT_OPEN:question'}}};
        });
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-recovery-viewport.js')});
        for (const script of recoveryModules) {
            await page.addScriptTag({path:path.join(resources, 'static/js', script)});
        }
        await page.evaluate(() => {
            document.getElementById('taxonomyTree').classList.remove('hide-descriptions');
            TaxonomyAnalysisRecovery.renderCoverage();
            TaxonomyScoring.applyScoreToNode('BP-1000',73);
        });
        assert.equal(await header.locator('.analysis-coverage-node').textContent(),
            locale === 'de' ? 'Unterbaum teilweise bewertet' : 'Subtree partly assessed');
        assert.equal(await child.locator('.analysis-coverage-node').textContent(),locale === 'de' ? 'Nicht bewertet' : 'Unassessed');
        assert.equal(await page.locator('#analysisCoverageWarning').isVisible(), true);
        await audit();
        await saveTreeEvidence('partial');
        await page.evaluate(() => { TaxonomyState.analysisCoverage = {failedOrBlockedNodes:0}; TaxonomyAnalysisRecovery.renderCoverage(); });
        assert.equal(await page.locator('.analysis-coverage-node').count(),0);
        await audit();
        // Follow the actual summary action back to a nested tree item and
        // verify that focus and the roving tab stop land on its visible header.
        await page.evaluate(() => {
            TaxonomyState.currentArchView = {includedElements:[{nodeCode:'BP-1001',title:'Approval',
                taxonomySheet:'Business Processes',relevance:0.61}],includedRelationships:[],anchors:[]};
            TaxonomyBrowse.switchView('summary');
        });
        await page.locator('.summary-layer-element[data-code="BP-1001"]').click();
        await page.getByRole('button',{name:locale === 'de' ? 'Im Taxonomiebaum anzeigen' : 'Show in taxonomy tree'}).click();
        assert.equal(await child.evaluate(element => element === document.activeElement),true);
        assert.equal(await child.getAttribute('tabindex'),'0');
        assert.equal(await page.locator('#taxonomyTree [role="treeitem"][tabindex="0"]').count(),1);
        await audit();
    } finally { await finish(page); await context.close(); }
});

test('match colours stay distinct, match the samples and retain text contrast after a score update', async () => {
    const page = await fixture();
    try {
        for (const css of ['git-status.css','taxonomy-ergonomics.css']) {
            await page.addStyleTag({path:path.join(resources,'static/css',css)});
        }
        await renderNode(page);
        const samples = await page.evaluate(() => {
            const header = document.querySelector('[data-code="BP-1000"] > .tax-node-header');
            const swatch = document.createElement('span');
            swatch.className = 'legend-box';
            document.body.appendChild(swatch);
            // Disable the short row transition so measurements reflect the final colour.
            header.style.transition = 'none';
            return ['light', 'dark'].map(theme => {
                document.documentElement.dataset.bsTheme = theme;
                return [25, 50, 75, 100, 0].map(score => {
                    TaxonomyScoring.applyScoreToNode('BP-1000', score);
                    TaxonomyMatchScale.apply(swatch, score);
                    const row = getComputedStyle(header);
                    return { fill: row.backgroundColor, sample: getComputedStyle(swatch).backgroundColor,
                        label: getComputedStyle(header.querySelector('.tax-code')).color, text: row.color };
                });
            });
        });
        for (const theme of samples) {
            const positive = theme.slice(0, 4);
            assert.equal(new Set(positive.map(s => s.fill)).size, 4);
            for (const sample of positive) {
                assert.equal(sample.fill, sample.sample);
                assert.equal(sample.label, sample.text);
                const luminance = color => color.match(/\d+/g).map(Number).map(channel => channel / 255)
                    .map(channel => channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4)
                    .reduce((sum, channel, i) => sum + channel * [0.2126, 0.7152, 0.0722][i], 0);
                const fg = luminance(sample.text), bg = luminance(sample.fill);
                assert.ok((Math.max(fg, bg) + 0.05) / (Math.min(fg, bg) + 0.05) >= 4.5);
            }
            assert.ok(!positive.some(s => s.fill === theme[4].fill));
        }
    } finally { await finish(page); }
});

async function loadOutlineButtonStyles(page) {
    const bootstrap = process.env.BOOTSTRAP_CSS ? await readFile(process.env.BOOTSTRAP_CSS, 'utf8')
        : execFileSync('unzip', ['-p', path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(), '.m2/repository'),
            'org/webjars/npm/bootstrap/5.3.9/bootstrap-5.3.9.jar'),
            'META-INF/resources/webjars/bootstrap/5.3.9/dist/css/bootstrap.min.css'], {encoding:'utf8'});
    await page.addStyleTag({content: bootstrap});
    for (const css of ['taxonomy.css', 'taxonomy-ergonomics.css', 'git-status.css']) {
        await page.addStyleTag({path: path.join(resources, 'static/css', css)});
    }
}

for (const theme of ['light', 'dark']) test(`${theme}: outline button labels remain readable through interaction`, async () => {
    const page = await fixture();
    try {
        await loadOutlineButtonStyles(page);
        const template = await readFile(path.join(resources, 'templates/index.html'), 'utf8');
        const variants = ['secondary', 'primary', 'info', 'success', 'warning', 'danger', 'dark'];
        await page.evaluate(({theme, template, variants}) => {
            document.documentElement.dataset.bsTheme = theme;
            document.body.classList.toggle('dark-mode', theme === 'dark');
            const markup = new DOMParser().parseFromString(template, 'text/html');
            const importGroup = markup.getElementById('modeExtract').closest('.btn-group');
            const surface = document.createElement('section');
            surface.className = 'bg-light p-3';
            surface.innerHTML = variants.map(variant =>
                `<button class="btn btn-sm btn-outline-${variant}">${variant}</button>`).join(' ');
            surface.append(document.createElement('hr'), importGroup);
            document.body.append(surface);
        }, {theme, template, variants});

        async function expectReadable(button, state) {
            const reading = await readButtonContrast(button);
            assert.ok(reading.contrast >= 4.5, `${theme}/${state}: ${JSON.stringify(reading)}`);
        }
        async function verifyStates(button) {
            await expectReadable(button, 'resting');
            await button.hover();
            await expectReadable(button, 'hover');
            await page.mouse.down();
            await expectReadable(button, 'active');
            await page.mouse.up();
            await page.mouse.move(0, 0);
            await page.keyboard.press('Tab');
            await button.focus();
            assert.equal(await button.evaluate(node => node.matches(':focus-visible')
                && getComputedStyle(node).outlineStyle !== 'none'), true);
            await expectReadable(button, 'focus-visible');
            const outline = await readButtonContrast(button, {outline: true});
            assert.ok(outline.contrast >= 3, `${theme}/focus outline: ${JSON.stringify(outline)}`);
            await button.blur();
        }
        for (const variant of variants) {
            await verifyStates(page.getByRole('button', {name: variant, exact: true}));
        }
        await verifyImportModeContrast(page);

        const workbench = await readFile(path.join(resources, 'templates/architecture-workbench.html'), 'utf8');
        await page.addStyleTag({path: path.join(resources, 'static/css/architecture-workbench.css')});
        await page.evaluate(workbench => {
            const markup = new DOMParser().parseFromString(workbench, 'text/html');
            const surface = document.createElement('div');
            surface.className = 'architecture-snapshot-surface';
            surface.append(markup.getElementById('architectureExportOptions'));
            document.body.append(surface);
            document.getElementById('downloadArchitectureArchiMate').disabled = false;
        }, workbench);
        await page.locator('#architectureExportOptions > summary').click();
        await verifyStates(page.locator('#downloadArchitectureArchiMate'));
    } finally { await finish(page); }
});

test('action launcher remains readable on a fully matched node', async () => {
    const page = await fixture();
    try {
        await loadOutlineButtonStyles(page);
        await renderNode(page);
        await page.evaluate(() => TaxonomyScoring.applyScoreToNode('BP-1000', 100));
        await page.locator('.tax-scored').evaluate(row => Promise.all(row.getAnimations().map(a => a.finished)));
        const launcher = page.locator('.tax-scored > .tax-node-actions-toggle');
        for (const theme of ['light', 'dark']) {
            await page.evaluate(theme => {
                document.documentElement.dataset.bsTheme = theme;
                document.body.classList.toggle('dark-mode', theme === 'dark');
            }, theme);
            const reading = await readButtonContrast(launcher);
            assert.ok(reading.contrast >= 4.5, theme + ': ' + JSON.stringify(reading));
        }
        await launcher.hover();
        assert.ok((await readButtonContrast(launcher)).contrast >= 4.5);
        await page.mouse.move(0, 0);
        await page.emulateMedia({forcedColors:'active'});
        assert.ok((await readButtonContrast(launcher)).contrast >= 4.5);
    } finally { await finish(page); }
});

test('German catalogue tree displays the translated definition and exposes the original title', async () => {
    const page = await fixture('de');
    try {
        await renderNode(page);
        await page.evaluate(() => {
            TaxonomyState.taxonomyData = [{
                code: 'BP-1016', nameEn: 'Accounting', nameDe: 'Rechnungswesen',
                descriptionEn: 'Military organizations follow accounting requirements.',
                descriptionDe: 'Militärische Organisationen halten Rechnungslegungsvorgaben ein.',
                children: []
            }];
            TaxonomyBrowse.renderView(TaxonomyState.taxonomyData, {});
        });
        const node = page.locator('.tax-node[data-code="BP-1016"]');
        const title = node.locator('.tax-name');
        assert.equal(await title.textContent(), 'Rechnungswesen');
        assert.match(await title.getAttribute('title'), /^Accounting\n\nMilitärische/);
        assert.equal(await node.locator('.tax-node-details').textContent(), 'Accounting');
        assert.match(await node.locator('.tax-description').textContent(), /^Militärische/);

        await page.evaluate(() => {
            document.documentElement.lang = 'en';
            TaxonomyState.taxonomyData = TaxonomyState.taxonomyData;
            TaxonomyBrowse.renderView(TaxonomyState.taxonomyData, {});
        });
        assert.equal(await title.textContent(), 'Accounting');
        assert.match(await title.getAttribute('title'), /^Military organizations/);
        assert.equal(await node.locator('.tax-node-details').textContent(), '');
        assert.match(await node.locator('.tax-description').textContent(), /^Military organizations/);
    } finally { await finish(page); }
});

test('node Graph action reveals the Graph page and an initial result through the real action dialog', async () => {
    const page = await fixture();
    try {
        await renderNode(page);
        const template = await readFile(path.join(resources, 'templates/index.html'), 'utf8');
        const graph = template.slice(template.indexOf('<div id="tab-graph"'),
            template.indexOf('</div><!-- /tab-graph -->') + '</div>'.length);
        await page.evaluate(graph => {
            const right = document.createElement('div'); right.id = 'rightPanel'; right.innerHTML = graph;
            const left = document.createElement('div'); left.id = 'leftPanel';
            left.append(document.getElementById('taxonomyTree'));
            document.body.append(left, right);
            window.graphQueries = [];
            window.graphContext = {repositoryId:'fixture-repo',workspaceScopeKey:'__shared__',branch:'fixture',commit:'a'.repeat(40)};
            window.AnalysisApi = { captureContext: async () => graphContext, graphUpstream: async (code, hops) => {
                window.graphQueries.push({code, hops});
                return {originNodeCode: code, direction: 'UPSTREAM', maxHops: hops,
                    neighbors: [], traversedRelationships: [], notes: [], evidence: {...graphContext,commitId:graphContext.commit}};
            }};
        }, graph);
        await page.addStyleTag({content: '.d-none { display:none !important; }'});
        await page.addScriptTag({content: template.match(/<!-- Page Navigation Script -->\s*<script>([\s\S]*?)<\/script>/)[1]});
        await page.addScriptTag({path: path.join(resources, 'static/js/shared/taxonomy-graph.js')});
        await page.locator('.tax-node-actions-toggle').click();
        await page.locator('dialog button').filter({hasText: 'browse.btn.graph'}).click();
        assert.equal(await page.locator('#tab-graph').isVisible(), true);
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1000');
        assert.deepEqual(await page.evaluate(() => window.graphQueries), [{code: 'BP-1000', hops: 2}]);
        assert.equal(await page.locator('#graphNodeInput').evaluate(el => el === document.activeElement), true);
        assert.equal(await page.locator('#graphResultsContent [role=status]').isVisible(), true);
        assert.equal(await page.locator('dialog[open]').count(), 0);
        await page.evaluate(() => {
            const nodes = [...TaxonomyState.taxonomyData, {code:'BP-1001', name:'Safety reporting', children:[]}];
            TaxonomyState.taxonomyData = nodes;
            TaxonomyBrowse.renderView(nodes, TaxonomyState.currentScores);
        });
        assert.equal(await page.evaluate(() => graphQueries.length), 1, 'Rendering does not query the graph');
        assert.equal(await page.locator('#leftPanel').isVisible(), false, 'Graph uses the full working width');
        await page.locator('#graphSourceReturn button').click();
        assert.equal(await page.locator('#leftPanel').isVisible(), true, 'Explicit return restores the originating taxonomy view');
        const next = page.locator('.tax-node[data-code="BP-1001"]');
        await next.locator(':scope > .tax-node-header').click();
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1001');
        assert.equal(await page.evaluate(() => graphQueries.length), 1, 'A linked selection queues its query while Graph is hidden');
        assert.equal(await page.locator('#graphNodeInput').evaluate(el => el === document.activeElement), false,
            'Linked selection keeps keyboard focus on the taxonomy');
        await next.locator('.tax-node-actions-toggle').click();
        await page.locator('dialog button').filter({hasText: 'browse.btn.graph'}).click();
        await page.waitForFunction(() => graphQueries.length === 2);
        assert.deepEqual(await page.evaluate(() => graphQueries), [
            {code:'BP-1000',hops:2}, {code:'BP-1001',hops:2}]);
        await page.locator('#graphSourceReturn button').click();
        assert.equal(await next.locator('.tax-node-actions-toggle').evaluate(el => el === document.activeElement), true,
            'Return restores the control that opened Graph');
        await next.locator(':scope > .tax-node-header').focus();
        await page.keyboard.press('Home');
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1000');
        assert.equal(await page.evaluate(() => graphQueries.length), 2, 'Keyboard browsing on the source page must not run background graph queries');
    } finally { await finish(page); }
});

async function searchFixture(locale = 'de', withArchitecture = false, delayedTranslations = false) {
    const page = withArchitecture ? await architectureFixture() : await fixture(locale);
    const template = await readFile(path.join(resources, 'templates/index.html'), 'utf8');
    const messages = {};
    for (const name of ['messages.properties', 'messages_search.properties',
        ...(locale === 'de' ? ['messages_de.properties', 'messages_search_de.properties'] : [])]) {
        for (const line of (await readFile(path.join(resources, 'i18n', name), 'utf8')).split('\n')) {
            const entry = line.match(/^([^#!\s][^=]*)=(.*)$/);
            if (entry) messages[entry[1]] = entry[2].replace(/\\u([\da-f]{4})/gi,
                (_, code) => String.fromCharCode(parseInt(code, 16)));
        }
    }
    await page.evaluate(({template, messages, locale, delayedTranslations}) => {
        document.documentElement.lang = locale;
        window.searchMessagesReady = !delayedTranslations;
        window.TaxonomyI18n.t = (key, ...args) => (searchMessagesReady && messages[key] || key)
            .replace(/\{(\d+)\}/g, (_, index) => String(args[index] ?? ''));
        const source = new DOMParser().parseFromString(template, 'text/html');
        const left = document.createElement('div'); left.id = 'leftPanel';
        left.append(source.getElementById('searchPanel'), document.getElementById('taxonomyTree'));
        document.body.append(left, source.getElementById('tab-graph'));
        document.getElementById('tab-graph').classList.remove('d-none');
        document.getElementById('searchPanel').open = true;
        window.TaxonomyArchitectureWorkspace = {ready: async () => true};
        window.TaxonomyArchitectureWorkflow = Object.assign({}, window.TaxonomyArchitectureWorkflow, {
            getScope: () => ({repositoryId:'fixture-repo', workspaceId:'', branch:'fixture'})
        });
        window.searchRequests = [];
        window.graphQueries = [];
        window.embeddingStatus = {available: true, graphReady: true};
        window.searchNodes = [{code: 'BP-1000', nameEn: 'Time capture'},
            {code: 'BP-1001', nameEn: 'Safety reporting'}, {code: 'BP-1002', nameEn: 'Outside architecture'}];
        window.__taxonomyFixtureFetch = async url => {
            if (String(url).startsWith('/api/search/graph/readiness')) return {ok:true, json: async () => ({ready:embeddingStatus.graphReady})};
            if (url === '/api/embedding/status') return {ok: true, json: async () => embeddingStatus};
            searchRequests.push(url);
            return {ok: true, json: async () => searchNodes};
        };
        function query(kind, code, hops) {
            graphQueries.push({kind, code, hops});
            return Promise.resolve({originNodeCode: code, direction: kind.toUpperCase(), maxHops: hops,
                neighbors: [], traversedRelationships: [], notes: [], evidence: {...graphContext,commitId:graphContext.commit}});
        }
        window.graphContext = {repositoryId:'fixture-repo',workspaceScopeKey:'__shared__',branch:'fixture',commit:'a'.repeat(40)};
        window.AnalysisApi = {captureContext: async () => graphContext, graphUpstream: (code, hops) => query('upstream', code, hops),
            graphDownstream: (code, hops) => query('downstream', code, hops)};
    }, {template, messages, locale, delayedTranslations});
    if (!withArchitecture) await loadViewScripts(page, resources, scoringScripts);
    for (const script of ['shared/taxonomy-graph.js',
        'shared/taxonomy-search.js', 'shared/architecture-workspace.js']) {
        await page.addScriptTag({path: path.join(resources, 'static/js', script)});
    }
    await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
    await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-browse.js')});
    await page.evaluate(() => {
        TaxonomyState.currentView = 'list';
        TaxonomyState.taxonomyData = searchNodes.map(node => ({...node, name: node.nameEn, children: []}));
        TaxonomyBrowse.renderView(TaxonomyState.taxonomyData, {});
    });
    return page;
}

async function hybridArchitectureFixture() {
    const page = await searchFixture('de', true);
    for (const script of ['core/taxonomy-preview-model.js', 'shared/architecture-preview.js'])
        await page.addScriptTag({path:path.join(resources, 'static/js', script)});
    await page.evaluate(() => {
        window.relationRequests = [];
        window.searchNodes = Array.from({length:6}, (_, i) => ({
            code:'BP-' + i, taxonomyRoot:'BP', nameEn:'Result ' + i, nameDe:'Treffer ' + i
        }));
        TaxonomyState.taxonomyData = [{code:'IP-1', taxonomyRoot:'IP', nameDe:'Protokollierung'}];
        const original = window.__taxonomyFixtureFetch;
        window.__taxonomyFixtureFetch = async (input, init) => {
            const url = new URL(input, location.href);
            if (url.pathname !== '/api/relations/neighbors') return original(input, init);
            const codes = url.searchParams.getAll('code');
            url.searchParams.delete('code');
            relationRequests.push({codes, ...Object.fromEntries(url.searchParams)});
            if (window.holdRelations) await window.holdRelations;
            const edges = [
                {sourceCode:'BP-0', targetCode:'BP-1', relationType:'USES', provenance:'manual'},
                {sourceCode:'IP-1', targetCode:'BP-1', sourceName:'Logging', relationType:'SUPPORTS',
                    provenance:'manual', status:'accepted', causationId:'decision-17'},
                {sourceCode:'BP-5', targetCode:'IP-2', targetName:'Monitoring', relationType:'USES'},
                {sourceCode:'IP-1', targetCode:'IP-3', relationType:'USES'}
            ];
            const commitId = window.moved && codes.includes('BP-5') ? 'b'.repeat(40) : graphContext.commit;
            return Response.json({relations:[edges[0], ...edges], commitId, truncated:window.truncated === true}, {headers:{
                'X-Taxonomy-Repository':'fixture-repo', 'X-Taxonomy-Workspace-Id':'', 'X-Taxonomy-Branch':'fixture',
                'X-Taxonomy-Commit':commitId,
                'X-Taxonomy-Relation-Read-Model':window.legacy ? 'LEGACY_FALLBACK' : 'PROJECTION',
                'X-Taxonomy-Relation-Projection-State':window.legacy ? 'NOT_BUILT' : 'READY'
            }});
        };
        TaxonomySearch.performSearch('Eingang <img src=x>', 'hybrid', 10);
    });
    await page.locator('#searchArchitectureBtn').waitFor();
    return page;
}

test('hybrid search architecture keeps direct ranks, deduplicates recorded links and only expands hits on demand', async () => {
    const page = await hybridArchitectureFixture();
    try {
        assert.deepEqual(await page.evaluate(() => relationRequests), []);
        const graph = page.locator('#searchArchitectureGraph');
        await page.locator('#searchArchitectureBtn').click();
        await expect(page.locator('#searchArchitectureMore')).toBeVisible();
        await expect(graph.locator('.impact-map-node')).toHaveCount(7);
        await expect(graph.locator('.impact-map-edge-group')).toHaveCount(2);
        await expect(graph.locator('[data-node-id="BP-1"] .impact-map-node-meta')).toContainText('Direkt');
        await expect(graph.locator('[data-node-id="BP-1"] .impact-map-node-score')).toContainText('#2');
        await expect(graph.locator('[data-node-id="IP-1"] .impact-map-node-meta')).toContainText('Indirekt');
        await expect(graph.locator('[data-node-id="IP-1"]')).toContainText('Protokollierung');
        assert.equal(await page.locator('#searchArchitectureDialog img').count(), 0);
        const scope = {repositoryId:'fixture-repo',workspaceId:'',branch:'fixture'};
        const first = {...scope, codes:['BP-0','BP-1','BP-2','BP-3','BP-4']};
        assert.deepEqual(await page.evaluate(() => relationRequests), [first]);
        await graph.locator('.impact-map-edge-hit[data-edge-id*="BP-0"]').press('Enter');
        await expect(graph.locator('.impact-map-details')).toContainText('keine fachliche Begründung');
        await graph.locator('.impact-map-edge-hit[data-edge-id*="IP-1"]').press('Enter');
        await graph.locator('.impact-map-reason-strip button').click();
        await expect(graph.locator('.impact-map-details')).toBeFocused();
        await expect(graph.locator('.impact-map-details')).toContainText('decision-17');
        await expect(graph.locator('.impact-map-details')).toContainText('akzeptiert');
        await graph.locator('.impact-map-toggle input').uncheck();
        await expect(graph.locator('.impact-map-node')).toHaveCount(6);
        await graph.locator('.impact-map-toggle input').check();
        await page.evaluate(() => {window.truncated = true;});
        await page.locator('#searchArchitectureMore').click();
        await expect(graph.locator('[data-node-id="IP-2"]')).toHaveCount(1);
        await expect(graph.locator('[data-node-id="IP-3"]')).toHaveCount(0);
        assert.deepEqual(await page.evaluate(() => relationRequests), [first,
            {...scope, codes:['BP-5'], commitId:'a'.repeat(40)}]);
        await expect(page.locator('#searchArchitectureStatus')).toContainText('höchstens 256');
        await expect(page.locator('#searchArchitectureMore')).toBeHidden();
        await page.locator('#searchArchitectureDialog form button').click();
        await expect(page.locator('#searchArchitectureBtn')).toBeFocused();
        await expect(page.locator('.search-result-item')).toHaveCount(6);
        await expect(graph.locator('.impact-map-workbench')).toHaveCount(0);
    } finally { await finish(page); }
});

test('hybrid search reads the chosen working revision, discarding pages when its catalogue or digest changes', async () => {
    const page = await hybridArchitectureFixture();
    try {
        await page.evaluate(() => {
            window.TaxonomyArchitectureLifecycle = {selectedAnalysisModel:() => ({expectedSemanticRevision:7})};
            const original = window.__taxonomyFixtureFetch;
            window.__taxonomyFixtureFetch = async (input, init) => {
                const url = new URL(input, location.href);
                if (url.pathname !== '/api/relations/workspace-neighbors') return original(input, init);
                const codes = url.searchParams.getAll('code');
                relationRequests.push([url.pathname, url.searchParams.get('revision'), codes]);
                const changed = codes.includes('BP-5');
                return Response.json({repositoryId:'fixture-repo', workspaceId:'', branch:'fixture',
                    semanticRevision:7, commitId:graphContext.commit, catalogueRevision:changed && window.changeCatalogue ? 'cat-2' : 'cat-1',
                    modelSha256:changed && !window.changeCatalogue ? 'd'.repeat(64) : 'c'.repeat(64),
                    relations:[{sourceCode:'IP-1',targetCode:codes[0],relationType:'SUPPORTS',provenance:'TaxDSL'}]});
            };
        });
        const graph = page.locator('#searchArchitectureGraph');
        for (const changeCatalogue of [false,true]) {
            await page.evaluate(value => {window.changeCatalogue = value;}, changeCatalogue);
            await page.locator('#searchArchitectureBtn').click();
            await expect(graph.locator('.impact-map-node')).toHaveCount(7);
            await expect(page.locator('#searchArchitectureStatus')).toContainText('Arbeitsstand 7');
            assert.deepEqual(await page.evaluate(() => relationRequests.at(-1)), [
                '/api/relations/workspace-neighbors','7',['BP-0','BP-1','BP-2','BP-3','BP-4']]);
            await page.locator('#searchArchitectureMore').click();
            await expect(page.locator('#searchArchitectureStatus')).toContainText('Nur direkte Treffer');
            await expect(graph.locator('.impact-map-node')).toHaveCount(6);
            await expect(graph.locator('.impact-map-edge-group')).toHaveCount(0);
            await page.locator('#searchArchitectureDialog form button').click();
        }
        await page.evaluate(() => history.replaceState(null, '', '?revision=8'));
        await page.locator('#searchArchitectureBtn').click();
        await expect(page.locator('#searchArchitectureStatus')).toContainText('Nur direkte Treffer');
        assert.equal(await page.evaluate(() => relationRequests.length), 4, 'Conflicting pins must never query Git');
    } finally { await finish(page); }
});

test('hybrid search architecture discards mixed or unverified snapshots and out-of-order results', async () => {
    const page = await hybridArchitectureFixture();
    try {
        const graph = page.locator('#searchArchitectureGraph');
        await page.evaluate(() => {window.moved = true;});
        await page.locator('#searchArchitectureBtn').click();
        await expect(graph.locator('.impact-map-node')).toHaveCount(7);
        await page.locator('#searchArchitectureMore').click();
        await expect(page.locator('#searchArchitectureStatus')).toContainText('Nur direkte Treffer');
        await expect(graph.locator('.impact-map-node')).toHaveCount(6);
        await expect(graph.locator('.impact-map-edge-group')).toHaveCount(0);
        await page.locator('#searchArchitectureDialog form button').press('Escape');
        await page.evaluate(() => {window.legacy = true;});
        await page.locator('#searchArchitectureBtn').click();
        await expect(page.locator('#searchArchitectureStatus')).toContainText('Nur direkte Treffer');
        await expect(graph.locator('.impact-map-edge-group')).toHaveCount(0);
        await page.locator('#searchArchitectureDialog form button').click();
        await page.evaluate(() => {
            window.legacy = false;
            window.TaxonomyAppChrome = {getContext:() => ({architecture:graphContext})};
        });
        await page.locator('#searchArchitectureBtn').click();
        await expect(graph.locator('.impact-map-node')).toHaveCount(7);
        await page.evaluate(() => {
            graphContext.commit = 'b'.repeat(40);
            document.dispatchEvent(new CustomEvent('taxonomy:entity-context-changed', {detail:TaxonomyAppChrome.getContext()}));
        });
        await expect(page.locator('#searchArchitectureDialog')).not.toBeVisible();
        await page.evaluate(() => {
            window.holdRelations = new Promise(resolve => {window.release = resolve;});
        });
        await page.locator('#searchArchitectureBtn').click();
        await expect(graph.locator('.impact-map-node')).toHaveCount(6);
        await page.evaluate(() => {
            TaxonomySearch.performSearch('new', 'fulltext', 10);
            window.release();
        });
        await expect(page.locator('.search-result-item')).toHaveCount(6);
        await expect(page.locator('#searchArchitectureDialog')).not.toBeVisible();
        await expect(page.locator('#searchArchitectureBtn')).toHaveCount(0);
        await expect(graph.locator('.impact-map-workbench')).toHaveCount(0);
    } finally { await finish(page); }
});

for (const locale of ['de', 'en']) test(`${locale}: search explains accepted input for each mode and submits natural language unchanged`, async () => {
    const page = await searchFixture(locale);
    try {
        const help = page.locator('#searchInputHelp');
        assert.equal(await help.count(), 1, 'Mode guidance is visible beside the search controls');
        assert.equal(await help.isVisible(), true);
        assert.match(await page.locator('#searchInput').getAttribute('aria-describedby'), /\bsearchInputHelp\b/);
        const prompts = locale === 'de'
            ? {fulltext: /Stichwörter.*Knoten.?Code/i, semantic: /natürlicher Sprache.*keine.*Syntax/i,
                hybrid: /natürlicher Sprache.*Volltext/i, graph: /natürlicher Sprache.*Relation/i}
            : {fulltext: /keywords.*node code/i, semantic: /natural language.*no.*syntax/i,
                hybrid: /natural language.*full.text/i, graph: /natural language.*relation/i};
        for (const mode of ['fulltext', 'semantic', 'hybrid', 'graph']) {
            await page.locator('#searchModeSelect').selectOption(mode);
            assert.match(await help.textContent(), prompts[mode]);
            assert.doesNotMatch(await page.locator('#searchInput').getAttribute('placeholder'), /^search\./,
                'The example must be translated rather than exposing an i18n key');
        }
        await page.locator('#searchModeSelect').selectOption('semantic');
        const query = locale === 'de' ? 'Wie erfassen wir Arbeitszeiten sicher?' : 'How can we record working time securely?';
        await page.locator('#searchInput').fill(query);
        await page.locator('#searchInput').press('Enter');
        await page.locator('.search-result-item').first().waitFor();
        assert.match(await page.locator('.search-result-orientation').innerText(),
            locale === 'de' ? /Modus: Semantisch/ : /Mode: Semantic/,
            'Active-search information uses the same localized mode name as the selector');
        assert.equal(await page.evaluate(() => new URL(searchRequests[0], 'https://taxonomy.test').searchParams.get('q')), query);
        assert.match(await page.evaluate(() => searchRequests[0]), /^\/api\/search\/semantic\?/);
        await page.evaluate(async () => {
            embeddingStatus = {available: false, graphReady: false};
            TaxonomySearch.checkEmbeddingStatus();
        });
        await page.waitForFunction(() => document.getElementById('searchModeSelect').value === 'fulltext');
        assert.match(await help.textContent(), prompts.fulltext, 'Readiness fallback explains the mode actually selected');
        assert.equal(await page.locator('#searchInput').inputValue(), query);
    } finally { await finish(page); }
});

test('selected branch vectors enable graph search independently of the global model index', async () => {
    const page = await searchFixture('en');
    try {
        await page.evaluate(() => {
            const original = window.__taxonomyFixtureFetch;
            window.graphScope = {repositoryId:'central-b',workspaceId:'',branch:'review'};
            window.checkedGraphPaths = [];
            window.TaxonomyArchitectureWorkflow.getScope = () => graphScope;
            window.__taxonomyFixtureFetch = async (input, init) => {
                const url = new URL(input, location.href);
                if (url.pathname === '/api/embedding/status') return Response.json({available:false,modelAvailable:true,graphReady:false});
                if (url.pathname.startsWith('/api/search/graph')) {
                    checkedGraphPaths.push([url.pathname,url.searchParams.get('repositoryId'),url.searchParams.get('branch')]);
                    if (url.pathname.endsWith('/readiness')) return Response.json({ready:graphScope.branch === 'review'});
                    return Response.json({matchedNodes:[],summary:'Selected review result'});
                }
                return original(input, init);
            };
            return TaxonomySearch.checkEmbeddingStatus();
        });
        assert.equal(await page.locator('#searchModeSelect option[value="graph"]').isEnabled(), true);
        assert.equal(await page.locator('#searchModeSelect option[value="semantic"]').isDisabled(), true);
        await page.locator('#searchModeSelect').selectOption('graph');
        await page.locator('#searchInput').fill('local query');
        await page.locator('#searchInput').press('Enter');
        await page.getByText('Selected review result').waitFor();
        await page.evaluate(() => document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed', {
            detail:{selectionChanged:false}
        })));
        assert.equal(await page.getByText('Selected review result').isVisible(), true);
        await page.evaluate(() => {
            window.graphScope = {repositoryId:'central-b',workspaceId:'',branch:'main'};
            document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed'));
        });
        await page.waitForFunction(() => document.querySelector('#searchModeSelect option[value="graph"]').disabled);
        assert.equal(await page.getByText('Selected review result').count(), 0);
        assert.equal(await page.locator('#searchInput').inputValue(), 'local query');
        await page.waitForFunction(() => checkedGraphPaths.some(call => call[2] === 'main'));
        assert.deepEqual(await page.evaluate(() => checkedGraphPaths), [
            ['/api/search/graph/readiness','central-b','review'], ['/api/search/graph','central-b','review'],
            ['/api/search/graph/readiness','central-b','main']
        ]);
    } finally { await finish(page); }
});

test('search guidance uses translations that arrive after the search controls initialize', async () => {
    const page = await searchFixture('de', false, true);
    try {
        await page.locator('#searchModeSelect').selectOption('semantic');
        await page.evaluate(() => {
            searchMessagesReady = true;
            document.dispatchEvent(new CustomEvent('taxonomy-i18n-loaded', {detail: {locale: 'de'}}));
        });
        assert.match(await page.locator('#searchInputHelp').textContent(), /natürlicher Sprache.*keine.*Syntax/i);
        assert.match(await page.locator('#searchInput').getAttribute('placeholder'), /Wie erfassen wir/);
    } finally { await finish(page); }
});

test('search result activation and next-result navigation select the graph without a focus or context detour', async () => {
    const page = await searchFixture();
    try {
        await page.locator('#graphMaxHops').selectOption('3');
        await page.locator('#graphNodeInput').fill('BP-1002');
        await page.locator('#graphDownstreamBtn').click();
        await page.locator('#searchInput').fill('safety');
        await page.locator('#searchBtn').click();
        const result = page.locator('.search-result-item').first();
        await result.focus();
        await result.press('Enter');
        await page.waitForFunction(() => TaxonomySearch.resultDiagnostics().navigationFocusConfirmed);
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1000');
        assert.equal(await page.locator('.tax-node[data-code="BP-1000"] > .tax-node-header').evaluate(node => node === document.activeElement), true);
        const context = await page.evaluate(() => ({href: location.href, view: TaxonomyState.currentView,
            query: document.getElementById('searchInput').value}));
        await page.locator('[data-search-result-nav="next"]').click();
        await page.waitForFunction(() => {
            const state = TaxonomySearch.resultDiagnostics();
            return state.currentIndex === 1 && state.navigationAction === 'next'
                && state.navigationFocusConfirmed
                && document.activeElement === document.querySelector('.search-result-item[data-result-index="1"]');
        });
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1001',
            'Graph selection must follow the hit even when focus stays in the result list');
        assert.equal(await page.locator('.search-result-item[data-result-index="1"]').evaluate(node => node === document.activeElement), true);
        assert.deepEqual(await page.evaluate(() => graphQueries), [
            {kind: 'downstream', code: 'BP-1002', hops: 3},
            {kind: 'downstream', code: 'BP-1000', hops: 3},
            {kind: 'downstream', code: 'BP-1001', hops: 3}
        ]);
        assert.deepEqual(await page.evaluate(() => ({href: location.href, view: TaxonomyState.currentView,
            query: document.getElementById('searchInput').value})), context);
    } finally { await finish(page); }
});

for (const mode of ['overview', 'focus', 'hidden-context']) test(`search retains the ${mode} analysis diagram while selecting an included hit in Graph Explorer`, async () => {
    const page = await searchFixture('de', true);
    try {
        await page.evaluate(async mode => {
            TaxonomyState.currentArchView = {includedElements: searchNodes.slice(0, 2).map((node, index) => ({
                nodeCode: node.code, title: node.nameEn, taxonomySheet: 'BP', relevance: 0.8,
                anchor: index === 0 || mode !== 'hidden-context', hopDistance: index
            })), includedRelationships: [], anchors: []};
            TaxonomyScoring.renderArchitectureView(TaxonomyState.currentArchView);
            const diagram = document.getElementById('impactGraphView').__taxonomyImpactMapDiagram;
            window.searchWorkspace = TaxonomyArchitectureWorkspaceController.create({initial: {
                kind: 'analysis', branch: 'review/a', element: 'BP-1000', revision: 17},
                adapters: {analysis: {activate: async () => {}, getData: () => TaxonomyState.currentArchView,
                    getDiagram: () => diagram, select: id => diagram.select(id)}}});
            await searchWorkspace.open('analysis');
            window.TaxonomyArchitectureWorkspace = searchWorkspace;
            diagram.select('BP-1000');
            diagram.setSearch('Time');
        }, mode);
        await page.waitForFunction(() => document.querySelector('.impact-map-workbench')?.dataset.fitState === 'complete');
        await page.evaluate(mode => {
            const diagram = TaxonomyArchitectureWorkspace.getDiagram();
            if (mode === 'focus') diagram.focus('BP-1000');
            if (mode === 'hidden-context') diagram.setContext(false);
        }, mode);
        await page.waitForFunction(() => document.querySelector('.impact-map-workbench')?.dataset.fitState === 'complete');
        if (mode !== 'overview') {
            assert.equal(await page.evaluate(() => TaxonomyArchitectureWorkspace.getDiagram().getModel().nodeIds.has('BP-1001')), false,
                'The included search hit is absent from the focused or filtered diagram');
        }
        async function architectureState() {
            return page.evaluate(() => ({
                session: TaxonomyArchitectureWorkspace.getDiagram().captureSession(),
                source: TaxonomyArchitectureWorkspace.getSource(),
                data: JSON.stringify(TaxonomyState.currentArchView),
                href: location.href
            }));
        }
        const before = await architectureState();
        await page.locator('#searchInput').fill('safety');
        await page.locator('#searchBtn').click();
        await page.locator('.search-result-item[data-result-index="1"]').click();
        await page.waitForFunction(() => TaxonomySearch.resultDiagnostics().currentIndex === 1
            && TaxonomySearch.resultDiagnostics().navigationFocusConfirmed);
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1001');
        assert.deepEqual(await architectureState(), before,
            'Search must preserve architecture selection, focus, filters, viewport and source for an included hit');
        await page.locator('.search-result-item[data-result-index="2"]').click();
        await page.waitForFunction(() => TaxonomySearch.resultDiagnostics().currentIndex === 2
            && TaxonomySearch.resultDiagnostics().navigationFocusConfirmed);
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1002');
        assert.deepEqual(await architectureState(), before,
            'An absent catalogue hit must also preserve the architecture');
    } finally { await finish(page); }
});

for (const kind of ['working', 'snapshot']) test(`search retains the ${kind} source selection while preparing Graph Explorer`, async () => {
    const page = await searchFixture();
    try {
        await page.evaluate(async kind => {
            window.retainedArchitecture = {includedElements: [{nodeCode: 'BP-1000'}], draft: 'unsaved form'};
            window.TaxonomyArchitectureWorkspace = TaxonomyArchitectureWorkspaceController.create({
                initial: {kind, element: 'BP-1002', branch: 'review/a', revision: 17, snapshotId: 'snapshot-a'},
                adapters: {[kind]: {activate: async () => {}, getData: () => retainedArchitecture}}
            });
            await TaxonomyArchitectureWorkspace.open(kind);
        }, kind);
        const before = await page.evaluate(() => ({source: TaxonomyArchitectureWorkspace.getSource(),
            data: JSON.stringify(retainedArchitecture), href: location.href}));
        await page.locator('#searchInput').fill('time');
        await page.locator('#searchBtn').click();
        await page.locator('.search-result-item').first().click();
        assert.equal(await page.locator('#graphNodeInput').inputValue(), 'BP-1000');
        assert.deepEqual(await page.evaluate(() => ({source: TaxonomyArchitectureWorkspace.getSource(),
            data: JSON.stringify(retainedArchitecture), href: location.href})), before);
    } finally { await finish(page); }
});
for (const width of [1100, 680, 390]) {
    test(`reason mouse target is stationary at ${width}px`, async () => {
        const page=await fixture('de',width);
        try {
            await renderNode(page);
            const reason=page.locator('.tax-reason-icon');
            const before=await reason.boundingBox();
            assert.ok(before);
            await page.mouse.move(before.x+before.width/2,before.y+before.height/2);
            await page.evaluate(() => new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r))));
            const after=await reason.boundingBox();
            assert.ok(Math.abs(after.x-before.x) <= 1 && Math.abs(after.y-before.y) <= 1,
                `reason moved: ${JSON.stringify({before,after})}`);
        } finally { await finish(page); }
    });
}
test('reason is keyboard-accessible, readable as text and restores focus', async () => {
    const page=await fixture();
    try {
        await renderNode(page);
        const reason=page.locator('.tax-reason-icon');
        assert.equal(await reason.evaluate(e=>e.tagName), 'BUTTON');
        await reason.focus(); await page.keyboard.press('Enter');
        const dialog=page.locator('#taxonomyReasonDialog');
        assert.equal(await dialog.isVisible(), true);
        assert.match(await dialog.textContent(), /Reason <script>not HTML<\/script>/);
        assert.equal(await dialog.locator('script').count(), 0);
        await page.keyboard.press('Escape');
        assert.equal(await dialog.isVisible(), false);
        assert.equal(await reason.evaluate(e=>document.activeElement===e), true);
    } finally { await finish(page); }
});

const relationReport = {totalCalls:2, maxCalls:20, searchExhausted:true, sources:[], tasks:[],
    result:{edges:[{contribution:{source:{id:'BP-1000'},text:'Time capture',quote:'requirement'},
        target:{id:'UA-1000'},type:'SUPPORTED_BY',direction:'OUTGOING',
        evidence:{rationale:'Traceable <evidence>',contribution:'Service',quote:'need'}}],unfinished:[]}};
async function reportFixture() {
    const page=await fixture();
    await page.evaluate(()=>{
        const panel=document.createElement('section'); panel.id='relationSearchReportPanel'; panel.hidden=true;
        document.getElementById('tab-analyze').append(panel);
        const architecture=document.createElement('section'); architecture.id='architectureViewPanel';
        architecture.style.display='none';
        const content=document.createElement('div'); content.id='architectureViewContent';
        architecture.append(content); document.body.append(architecture);
        const placeholder=document.createElement('div'); placeholder.id='architecturePlaceholder';
        document.body.append(placeholder);
        const summary=document.createElement('button'); summary.id='viewSummary';
        summary.style.display='none'; document.body.append(summary);
        const list=document.createElement('button'); list.id='viewList';
        list.className='btn btn-outline-secondary'; list.dataset.view='list'; document.body.append(list);
        const expandCollapse=document.createElement('div'); expandCollapse.id='expandCollapseGroup';
        expandCollapse.style.display='none';
        expandCollapse.innerHTML='<button id="expandAll"></button><button id="collapseAll"></button>';
        document.body.append(expandCollapse);
    });
    await loadViewScripts(page, resources, scoringScripts);
    return page;
}
test('relation evidence is visible without an architecture view and absent next results clear it', async()=>{
    const page=await reportFixture();
    try {
        assert.equal(await page.evaluate(()=>typeof TaxonomyScoring.acceptRelationSearchReport), 'function');
        await page.evaluate(report=>TaxonomyScoring.acceptRelationSearchReport({relationSearchReport:report,architectureView:null}),relationReport);
        const panel=page.locator('#relationSearchReportPanel');
        assert.equal(await panel.isVisible(),true);
        await panel.locator('summary').click();
        assert.match(await panel.textContent(),/BP-1000 → UA-1000/);
        assert.match(await panel.textContent(),/Traceable <evidence>/);
        assert.equal(await panel.locator('evidence').count(),0);
        // Changing the selected diagram must not delete independent evidence.
        await page.evaluate(()=>TaxonomyScoring.renderArchitectureView(null));
        assert.equal(await panel.isVisible(),true);
        await page.evaluate(()=>TaxonomyScoring.acceptRelationSearchReport({scores:{}}));
        assert.equal(await panel.isVisible(),false);
        assert.equal(await page.evaluate(()=>TaxonomyState.currentRelationSearchReport),null);
    } finally { await finish(page); }
});
test('legacy nested reports remain readable; explicit null never revives old evidence',async()=>{
    const page=await reportFixture();
    try {
        assert.equal(await page.evaluate(()=>typeof TaxonomyScoring.acceptRelationSearchReport), 'function');
        await page.evaluate(report=>TaxonomyScoring.acceptRelationSearchReport({architectureView:{relationSearchReport:report}}),relationReport);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),true);
        await page.evaluate(report=>{
            const architectureView={relationSearchReport:report,includedElements:[],
                includedRelationships:[],anchors:[]};
            TaxonomyScoring.acceptRelationSearchReport({
                relationSearchReport:null,architectureView
            });
            TaxonomyScoring.renderArchitectureView(architectureView);
        },relationReport);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),false);
        assert.equal(await page.locator('.relation-search-report').count(),0,
            'An explicit independent null must not revive the nested report');
        await page.evaluate(report => {
            document.getElementById('relationSearchReportPanel').remove();
            const view = {relationSearchReport: report, includedElements: [], includedRelationships: [],
                notes: ['Stored <review>']};
            TaxonomyState.lastAnalysisStatus = 'FAILED';
            TaxonomyScoring.acceptRelationSearchReport({relationSearchReport: null, architectureView: view});
            TaxonomyScoring.renderArchitectureView(view);
        }, relationReport);
        assert.equal(await page.locator('.relation-search-report').count(), 0);
        assert.equal(await page.locator('#architectureViewContent details').textContent()
            .then(text => text.includes('Stored <review>')), true);
        assert.equal(await page.locator('#architectureViewContent review').count(), 0);
        assert.doesNotMatch(await page.locator('#architectureViewContent').textContent(), /impactmap.empty.failed/);

    } finally { await finish(page); }
});
test('architecture-enabled result renders its relation report exactly once', async()=>{
    const page=await reportFixture();
    try {
        await page.evaluate(report=>{
            const result={relationSearchReport:report,architectureView:{
                relationSearchReport:report,includedElements:[],includedRelationships:[],anchors:[]}};
            window.architectureEnabledResult=result;
            TaxonomyScoring.acceptRelationSearchReport(result);
            TaxonomyScoring.renderArchitectureView(result.architectureView);
        },relationReport);
        assert.equal(await page.locator('.relation-search-report').count(),1);
        assert.equal(await page.locator('#relationSearchReportPanel .relation-search-report').count(),1);
        assert.equal(await page.locator('#architectureViewContent .relation-search-report').count(),0);
        await page.evaluate(()=>{
            document.getElementById('relationSearchReportPanel').remove();
            TaxonomyState.currentRelationSearchReport=null;
            TaxonomyScoring.renderArchitectureView(architectureEnabledResult.architectureView);
        });
        assert.equal(await page.locator('#architectureViewContent .relation-search-report').count(),1,
            'Legacy architecture-only presentation must retain its nested report');
    } finally { await finish(page); }
});
test('workspace draft carries the independent report even without a diagram',async()=>{
    const page=await reportFixture();
    try {
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-core.js')});
        const saved=await page.evaluate(report=>{
            TaxonomyState.currentRelationSearchReport=report; TaxonomyState.currentArchView=null;
            return __TaxonomyAnalysisSessionContext.currentPayload();
        },relationReport);
        assert.deepEqual(saved.relationSearchReport,relationReport);
    } finally { await finish(page); }
});
test('draft restore and EMPTY tombstone restore/clear independent evidence',async()=>{
    const page=await reportFixture();
    try {
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-core.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-ui.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-draft.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-browse.js')});
        const restored=await page.evaluate(report=>{
            TaxonomyState.taxonomyData=[{code:'BP-1000',name:'Time capture',children:[]}];
            __TaxonomyAnalysisSessionContext.applyDraft({version:1,payload:{businessText:'Zeiterfassung',lastAnalyzedText:'Zeiterfassung',
                scores:{'BP-1000':70},relationSearchReport:report,architectureView:null,draftState:'ACTIVE'}});
            return TaxonomyState.currentRelationSearchReport;
        },relationReport);
        assert.deepEqual(restored,relationReport);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),true);
        await page.evaluate(report=>__TaxonomyAnalysisSessionContext.applyDraft({version:2,payload:{draftState:'EMPTY',relationSearchReport:report}}),relationReport);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),false);
        assert.equal(await page.evaluate(()=>TaxonomyState.currentRelationSearchReport),null);
    } finally { await finish(page); }
});
test('legacy nested-only draft restores report context; explicit null takes precedence', async()=>{
    const page=await reportFixture();
    try {
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-core.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-ui.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-draft.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-browse.js')});
        await page.evaluate(report=>{
            TaxonomyState.taxonomyData=[{code:'BP-1000',name:'Time capture',children:[]}];
            __TaxonomyAnalysisSessionContext.applyDraft({version:3,payload:{businessText:'Zeiterfassung',
                scores:{'BP-1000':70},architectureView:{relationSearchReport:report,
                    includedElements:[],includedRelationships:[],anchors:[]}}});
        },relationReport);
        assert.deepEqual(await page.evaluate(()=>TaxonomyState.currentRelationSearchReport),relationReport);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),true);
        await page.evaluate(report=>__TaxonomyAnalysisSessionContext.applyDraft({version:4,payload:{
            businessText:'Zeiterfassung',scores:{'BP-1000':70},relationSearchReport:null,
            architectureView:{relationSearchReport:report,includedElements:[],includedRelationships:[],anchors:[]}
        }}),relationReport);
        assert.equal(await page.evaluate(()=>TaxonomyState.currentRelationSearchReport),null);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),false);
    } finally { await finish(page); }
});
test('draft data restores before the scoring renderer has loaded', async()=>{
    const page=await fixture();
    try {
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-core.js')});
        await page.evaluate(()=>{ __TaxonomyAnalysisSessionContext.MAX_RESTORE_ATTEMPTS=0; });
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-session-draft.js')});
        const saved=await page.evaluate(report=>{
            if (window.TaxonomyScoring) throw new Error('Fixture loaded the renderer too soon');
            __TaxonomyAnalysisSessionContext.applyDraft({version:1,payload:{draftState:'ACTIVE',scores:{'BP-1000':70},relationSearchReport:report}});
            return TaxonomyState.currentRelationSearchReport;
        },relationReport);
        assert.deepEqual(saved,relationReport);
    } finally { await finish(page); }
});
for (const width of [390, 320]) {
    test(`node actions remain reachable without horizontal overflow at ${width}px`,async()=>{
        const page=await fixture('de',width);
        try {
            await renderNode(page);
            const sizes=await page.locator('.tax-node-header').evaluate(e=>({width:e.clientWidth,scroll:e.scrollWidth}));
            assert.ok(sizes.scroll<=sizes.width+1,JSON.stringify(sizes));
            const action=page.locator('.tax-node-actions-toggle');
            assert.equal(await action.count(),1,'A stable compact action launcher is required');
            await action.click();
            const dialog=page.locator('#taxonomyActionsDialog');
            assert.equal(await dialog.isVisible(),true);
            await page.evaluate(()=>{ window.graphRequests=[]; window.TaxonomyGraph={openGraphExplorer:code=>graphRequests.push(code)}; });
            await dialog.locator('.graph-explore-btn').click();
            assert.deepEqual(await page.evaluate(()=>graphRequests),['BP-1000']);
            assert.equal(await dialog.isVisible(),false);
            await action.click(); await page.keyboard.press('Escape');
            assert.equal(await action.evaluate(e=>document.activeElement===e),true);
        } finally { await finish(page); }
    });
}

const relationProgress={completedSearches:2,totalSearches:8,unresolvedSearches:1,pendingSearches:5,assessedSources:1,totalSources:3,
    verifiedRelations:2,calls:4,maxCalls:20,step:'NAVIGATE',taxonomies:[],current:{sourceId:'BP-1000',targetRoot:'UA',type:'SUPPORTED_BY',direction:'OUTGOING',depth:1}};
async function progressFixture(locale='de'){
    const page=await fixture(locale);
    await page.evaluate(()=>{
        window.progressSnapshot={operationId:'ux-progress',sequence:1,status:'RUNNING',phase:'WAITING_RATE_LIMIT',
            startedAt:1000,lastActivityAt:2000,serverTime:3000,evaluatedNodes:1,databaseStorage:'FILE',indexStorage:'FILE',calls:[],memory:{percent:10},
            nodeProgress:{assessed:1,excluded:0,total:4,open:3,taxonomies:[{root:'BP',nameDe:'Geschäftsprozesse',nameEn:'Business processes',assessed:1,excluded:0,total:4,open:3}]}};
        window.TaxonomyAnalysisSessionApi={getRunStatus:async()=>({status:200,json:async()=>structuredClone(progressSnapshot)})};
        document.addEventListener('taxonomy:analysis-progress',event=>{window.observedSequence=event.detail.sequence;});
        TaxonomyState.taxonomyData=[{code:'BP-1000',name:'Zeiterfassung',children:[]},{code:'UA',name:'Anwendungen',children:[]}];
    });
    for (const script of progressModules) {
        await page.addScriptTag({path:path.join(resources, 'static/js', script)});
    }
    return page;
}
for(const locale of ['de','en']){
    test(`${locale}: eight shared taxonomy bars retain catalogue order and fit desktop and mobile widths`,async()=>{
        const page=await progressFixture(locale);try{
            if(process.env.BOOTSTRAP_CSS) await page.addStyleTag({path:process.env.BOOTSTRAP_CSS});
            const roots=['BP','BR','CP','CI','CO','CR','IP','UA'];
            await page.evaluate(roots=>{
                TaxonomyState.taxonomyData=roots.map(code=>({code,name:code,children:code==='BP'
                    ? [{code:'source-time-capture',taxonomyRoot:'BP',nameDe:'Zeiterfassung',nameEn:'Time tracking'}] : []}));
                const taxonomies=roots.map(root=>({root,nameDe:'Teiltaxonomie '+root,nameEn:'Taxonomy '+root,
                    total:100,assessed:35,excluded:25,open:40,positive:20,allocatedPercent:37.5,rootPercent:80}));
                progressSnapshot.phase='RELATIONS';
                progressSnapshot.nodeProgress={total:800,assessed:280,excluded:200,open:320,taxonomies:taxonomies.reverse()};
                progressSnapshot.relationProgress={totalSources:40,assessedSources:32,totalSearches:80,
                    completedSearches:32,unresolvedSearches:8,pendingSearches:40,calls:12,maxCalls:24,
                    verifiedRelations:7,step:'NAVIGATE',
                    current:{sourceId:'source-time-capture',targetRoot:'IP',type:'CONSUMES',direction:'OUTGOING',depth:1,candidates:['IP-1']},
                    taxonomies:roots.slice().reverse().map(root=>({root,total:10,completed:4,unresolved:1,pending:5})),
                    sourceTaxonomies:roots.slice().reverse().map(root=>({root,total:5,completed:2,unresolved:1}))};
                window.progressMonitor=TaxonomyAnalysisProgress.start('ux-progress');
            },roots);
            await page.waitForFunction(()=>window.observedSequence===1);
            const bars=page.locator('#analysisWorkProgress progress[data-taxonomy-root]');
            assert.equal(await bars.count(),8);
            assert.deepEqual(await bars.evaluateAll(elements=>elements.map(e=>e.dataset.taxonomyRoot)),roots);
            assert.equal(await page.locator('progress[data-progress-kind="relations"][data-taxonomy-root]').count(),0);
            assert.equal(await page.locator('#analysisProgressDiagnostics').evaluate(e=>e.open),false);
            const first=bars.first();
            assert.equal(await first.getAttribute('value'),'60');
            assert.equal(await first.getAttribute('max'),'100');
            assert.equal(await first.evaluate(e=>e.position),0.6);
            assert.equal(await first.getAttribute('data-relations-completed'),'2');
            assert.equal(await first.getAttribute('data-relations-unresolved'),'1');
            assert.equal(await page.locator('.analysis-work-meter[data-active="true"] progress').getAttribute('data-taxonomy-root'),'BP');
            assert.match(await first.getAttribute('aria-valuetext'),locale==='de'?/37,5%.*80%/:/37\.5%.*80%/);
            assert.equal(await page.locator('#analysis-taxonomy-counts-BP dt').count(),4);
            for(const width of [1280,390]){
                await page.setViewportSize({width,height:900});
                assert.equal(await bars.evaluateAll(elements=>elements.every(e=>{
                    const b=e.getBoundingClientRect();return b.width>0&&b.left>=0&&b.right<=innerWidth;
                })),true);
                assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
                if(process.env.TAXONOMY_UI_OUTPUT_ROOT){
                    const directory=path.join(process.env.TAXONOMY_UI_OUTPUT_ROOT,'analysis-progress');
                    await mkdir(directory,{recursive:true});
                    await page.screenshot({path:path.join(directory,`shared-taxonomy-bars-${locale}-${width}.png`),fullPage:true});
                }
            }
            await page.evaluate(()=>progressMonitor.stop());
        }finally{await finish(page);}
    });
    test(`${locale}: distributed relation work never appears complete just because root scoring finished`,async()=>{
        const page=await progressFixture(locale);try{
            const summary=await page.evaluate(()=>TaxonomyAnalysisProgress.workSummary({phase:'RELATIONS',cluster:{completedRoots:8,totalRoots:8,tasks:[{taskType:'RELATION_ANALYSIS',queued:4,running:2,completed:3,failed:1}]}}));
            assert.match(summary,locale==='de'?/Relations/:/Relationship/);
            assert.match(summary,/3/);assert.match(summary,/2/);assert.doesNotMatch(summary,/8 (von|of) 8/);
        }finally{await finish(page);}
    });
    test(`${locale}: actual waiting reason is not overwritten by the relations phase`,async()=>{
        const page=await progressFixture(locale);try{
            await page.evaluate(report=>{progressSnapshot.relationProgress=report;window.progressMonitor=TaxonomyAnalysisProgress.start('ux-progress');},relationProgress);
            await page.waitForFunction(()=>window.observedSequence===1);
            const title=await page.locator('#analysisLiveProgress > strong').textContent();
            assert.match(title,locale==='de'?/Ratenlimit/:/rate limit/);
            assert.match(await page.locator('#analysisWorkProgress').textContent(),/Zeiterfassung \(BP-1000\)/);
            assert.match(await page.locator('#analysisWorkProgress').textContent(),/Anwendungen \(UA\)/);
            await page.evaluate(()=>progressMonitor.stop());
        }finally{await finish(page);}
    });
    test(`${locale}: taxonomy progress details keep keyboard focus across genuine counter updates`,async()=>{
        const page=await progressFixture(locale);try{
            await page.evaluate(()=>{window.progressMonitor=TaxonomyAnalysisProgress.start('ux-progress');});
            await page.waitForFunction(()=>window.observedSequence===1);
            const details=page.locator('#analysisWorkProgress details');
            const summary=page.locator('#analysisWorkProgress details > summary');
            const taxonomyBar=details.locator('progress[data-taxonomy-root="BP"]');
            assert.equal(await details.evaluate(e=>e.open),true,'Taxonomy progress starts expanded');
            assert.equal(await taxonomyBar.isVisible(),true);
            assert.equal(await taxonomyBar.getAttribute('value'),'1');
            await summary.focus();await page.keyboard.press('Space');
            assert.equal(await details.evaluate(e=>e.open),false,'Keyboard closes the initially expanded details');
            await page.evaluate(()=>{
                progressSnapshot.sequence=2;
                Object.assign(progressSnapshot.nodeProgress,{assessed:2,open:2});
                Object.assign(progressSnapshot.nodeProgress.taxonomies[0],{assessed:2,open:2});
            });
            await page.waitForFunction(()=>window.observedSequence===2);
            assert.equal(await summary.evaluate(e=>document.activeElement===e),true);
            assert.equal(await details.evaluate(e=>e.open),false,'Counter updates preserve the user’s closed disclosure');
            assert.equal(await taxonomyBar.isVisible(),false);
            assert.equal(await taxonomyBar.getAttribute('value'),'2');
            await page.keyboard.press('Space');
            assert.equal(await details.evaluate(e=>e.open),true,'Keyboard reopens the focused details');
            await page.evaluate(()=>{
                progressSnapshot.sequence=3;
                Object.assign(progressSnapshot.nodeProgress,{assessed:3,open:1});
                Object.assign(progressSnapshot.nodeProgress.taxonomies[0],{assessed:3,open:1});
            });
            await page.waitForFunction(()=>window.observedSequence===3);
            assert.equal(await summary.evaluate(e=>document.activeElement===e),true);
            assert.equal(await details.evaluate(e=>e.open),true,'Counter updates preserve the user’s reopened disclosure');
            assert.equal(await taxonomyBar.isVisible(),true);
            assert.equal(await taxonomyBar.getAttribute('value'),'3');
            await page.evaluate(()=>progressMonitor.stop());
        }finally{await finish(page);}
    });
}

for(const currentView of ['list','tree']) test(`a completed architecture analysis preserves the selected ${currentView} view`,async()=>{
    const page=await reportFixture();try{
        const result=await page.evaluate(async selected=>{
            const checkbox=document.createElement('input');checkbox.id='includeArchitectureView';checkbox.type='checkbox';checkbox.checked=true;document.body.append(checkbox);
            Object.assign(TaxonomyState,{currentView:selected,taxonomyData:[{code:'BP-1',name:'Time capture',children:[]}]});
            window.switchedViews=[];
            window.TaxonomyBrowse={clearStatus(){},showStatus(){},renderView(){},switchView(view){switchedViews.push(view);TaxonomyState.currentView=view;}};
            window.TaxonomyAnalysisSession={state:()=>({ready:true,workspaceId:'test-workspace'})};
            window.TaxonomyAnalysisProgress={start:()=>({acceptsResult:()=>true,finish(){}})};
            window.__taxonomyFixtureFetch=async()=>({ok:true,json:async()=>({status:'SUCCESS',scores:{'BP-1':70},rawScores:{'BP-1':70},
                reasons:{},warnings:[],architectureView:{includedElements:[],includedRelationships:[],anchors:[]}})});
            await TaxonomyScoring.runAnalysis();
            return {current:TaxonomyState.currentView,switched:switchedViews,hasArchitecture:!!TaxonomyState.currentArchView};
        },currentView);
        assert.equal(result.current,currentView);
        assert.deepEqual(result.switched,[]);
        assert.equal(result.hasArchitecture,true);
        assert.equal(await page.locator('#viewSummary').isVisible(),true);
        assert.equal(await page.locator('#architectureViewPanel').isVisible(),true);
    }finally{await finish(page);}
});
test('an explicitly selected summary renders the newly accepted architecture on recovery',async()=>{
    const page=await reportFixture();try{
        const rendered=await page.evaluate(async()=>{
            const checkbox=document.createElement('input');checkbox.id='includeArchitectureView';checkbox.type='checkbox';checkbox.checked=true;document.body.append(checkbox);
            Object.assign(TaxonomyState,{currentView:'summary',taxonomyData:[{code:'BP-1',name:'Time capture',children:[]}],
                currentArchView:{includedElements:[{nodeCode:'OLD'}],includedRelationships:[],anchors:[]}});
            window.renderedViews=[];
            window.TaxonomyBrowse={clearStatus(){},showStatus(){},renderView(){renderedViews.push(TaxonomyState.currentArchView);},switchView(view){TaxonomyState.currentView=view;}};
            window.TaxonomyAnalysisSession={state:()=>({ready:true,workspaceId:'test-workspace'})};
            window.TaxonomyAnalysisProgress={start:()=>({acceptsResult:()=>true,finish(){}})};
            window.__taxonomyFixtureFetch=async()=>({ok:true,json:async()=>({status:'SUCCESS',scores:{'BP-1':70},rawScores:{'BP-1':70},
                reasons:{},warnings:[],architectureView:{includedElements:[],includedRelationships:[],anchors:[],viewTitle:'new-result'}})});
            await TaxonomyScoring.runAnalysis({continuation:{continuationAction:'CONTINUE'},recoveryManaged:true});
            return {current:TaxonomyState.currentView,last:renderedViews.at(-1)?.viewTitle};
        });
        assert.deepEqual(rendered,{current:'summary',last:'new-result'});
    }finally{await finish(page);}
});
test('full analysis result pipeline retains relations with the architecture option off',async()=>{
    const page=await reportFixture();try{
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-browse.js')});
        for (const script of progressModules) {
            await page.addScriptTag({path:path.join(resources, 'static/js', script)});
        }
        await page.evaluate(report=>{
            const checkbox=document.createElement('input');checkbox.id='includeArchitectureView';checkbox.type='checkbox';checkbox.checked=false;document.body.append(checkbox);
            TaxonomyState.taxonomyData=[{code:'BP-1000',name:'Zeiterfassung',children:[]}];
            window.TaxonomyAnalysisSession={state:()=>({ready:true,workspaceId:'test-workspace'})};
            window.TaxonomyAnalysisSessionApi={getRunStatus:async id=>({status:200,json:async()=>({operationId:id,status:'COMPLETED',phase:'FINISHED',sequence:1,serverTime:3000,lastActivityAt:3000,elapsedMillis:1000,calls:[],evaluatedNodes:1})})};
            window.__taxonomyFixtureFetch=async(url,options)=>{
                if(new URL(url,location.href).pathname!=='/api/analyze')throw new Error('Unexpected request '+url);
                window.analysisRequest={url:String(url),method:options.method,
                    headers:Object.fromEntries(new Headers(options.headers)),body:JSON.parse(options.body)};
                return {ok:true,json:async()=>({status:'SUCCESS',scores:{'BP-1000':70},rawScores:{'BP-1000':70},reasons:{},warnings:[],architectureView:null,relationSearchReport:report})};
            };
        },relationReport);
        await page.evaluate(()=>TaxonomyScoring.runAnalysis());
        const request=await page.evaluate(()=>window.analysisRequest);
        assert.ok(request,'The actual named analysis request must reach the captured transport');
        const url=new URL(request.url,'http://taxonomy.fixture');
        assert.equal(url.pathname,'/api/analyze');
        assert.deepEqual([...url.searchParams],[['workspaceId','test-workspace']]);
        assert.equal(request.headers['x-taxonomy-workspace-id'],'test-workspace');
        assert.equal(request.method,'POST');
        assert.equal(request.body.includeArchitectureView,false);
        assert.deepEqual(await page.evaluate(()=>TaxonomyState.currentRelationSearchReport),relationReport);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),true);
    }finally{await finish(page);}
});
test('same-operation START recovery retains its existing architecture and relation evidence', async()=>{
    const page=await reportFixture();
    try {
        await page.evaluate(report=>{
            const checkbox=document.createElement('input');checkbox.id='includeArchitectureView';
            checkbox.type='checkbox';document.body.append(checkbox);
            TaxonomyState.currentView='summary';
            TaxonomyState.currentArchView={
                relationSearchReport:report,includedElements:[],includedRelationships:[],anchors:[]};
            TaxonomyScoring.acceptRelationSearchReport({relationSearchReport:report});
            TaxonomyScoring.renderArchitectureView(TaxonomyState.currentArchView);
            document.getElementById('viewSummary').style.display='';
            window.TaxonomyAnalysisSession={state:()=>({ready:true,workspaceId:'recovery-workspace'})};
            window.TaxonomyBrowse={clearStatus(){},renderView(){},showStatus(){},switchView(){}};
            window.TaxonomyAnalysisProgress={start:()=>({
                acceptsResult:()=>true,finish(){},transportFailed(){}
            })};
            window.__taxonomyFixtureFetch=async()=>({ok:true,json:async()=>({
                status:'SUCCESS',scores:{},reasons:{},warnings:[]
            })});
        },relationReport);
        const retained=await page.evaluate(()=>{
            const architecture=TaxonomyState.currentArchView;
            return TaxonomyScoring.runAnalysis({
                continuation:{continuationAction:'START'},recoveryManaged:true
            }).then(()=>({
                sameArchitecture:TaxonomyState.currentArchView===architecture,
                currentView:TaxonomyState.currentView,
                report:TaxonomyState.currentRelationSearchReport
            }));
        });
        assert.equal(retained.sameArchitecture,true);
        assert.equal(retained.currentView,'summary');
        assert.deepEqual(retained.report,relationReport);
        assert.equal(await page.locator('#architectureViewPanel').isVisible(),true,
            JSON.stringify(await page.locator('#architectureViewPanel').evaluate(element=>({
                display:getComputedStyle(element).display,text:element.textContent,rect:element.getBoundingClientRect().toJSON()
            }))));
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(),true);
    } finally { await finish(page); }
});

for (const entryPoint of ['runInteractiveAnalysis', 'runStreamingAnalysis']) {
    test(`${entryPoint}: starting a separate scoring run clears previous relation evidence`, async () => {
        const page = await reportFixture();
        try {
            await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-browse.js')});
            await page.evaluate(report => {
                TaxonomyState.taxonomyData = [{code: 'BP-1000', name: 'Zeiterfassung', children: []}];
                TaxonomyState.currentView = 'summary';
                TaxonomyState.currentArchView = {
                    relationSearchReport: report, includedElements: [], includedRelationships: [], anchors: []};
                TaxonomyScoring.acceptRelationSearchReport({relationSearchReport: report});
                TaxonomyScoring.renderArchitectureView(TaxonomyState.currentArchView);
                document.getElementById('viewSummary').style.display = '';
                // The transport is deliberately inert; this case tests the real start/reset path.
                window.EventSource = class { addEventListener() {} close() {} };
            }, relationReport);
            assert.equal(await page.locator('#relationSearchReportPanel').isVisible(), true);
            assert.equal(await page.locator('#architectureViewPanel').isVisible(), true);
            await page.evaluate(entryPoint => TaxonomyScoring[entryPoint](), entryPoint);
            assert.equal(await page.evaluate(() => TaxonomyState.currentRelationSearchReport), null);
            assert.equal(await page.evaluate(() => TaxonomyState.currentArchView), null);
            assert.equal(await page.evaluate(() => TaxonomyState.currentView), 'list');
            assert.equal(await page.locator('#viewList').evaluate(element =>
                element.classList.contains('btn-primary')), true);
            assert.equal(await page.locator('#expandCollapseGroup').isVisible(), true);
            assert.equal(await page.locator('#architectureViewPanel').isVisible(), false);
            assert.equal(await page.locator('#viewSummary').evaluate(element =>
                getComputedStyle(element).display === 'none'), true);
            assert.equal(await page.locator('#relationSearchReportPanel').isVisible(), false);
        } finally { await finish(page); }
    });
}

async function bootBrowseWithReport(page) {
    await page.evaluate(() => {
        for (const id of ['expandAll', 'collapseAll']) {
            if (document.getElementById(id)) continue;
            const button = document.createElement('button'); button.id = id; document.body.append(button);
        }
        const info = document.createElement('div'); info.id = 'aiProviderInfo'; document.body.append(info);
        const provider = document.createElement('select'); provider.id = 'providerSelect';
        provider.innerHTML = '<option value="">Default</option>'; document.body.append(provider);
        window.__taxonomyFixtureFetch = async url => ({ok: true, json: async () => String(url).includes('ai-status')
            ? {available: false, availableProviders: []}
            : String(url).includes('/account/me') ? {administrator: false, roles: ['USER']} : []});
    });
    await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-browse.js')});
    await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
    await page.waitForFunction(() => document.querySelector('#providerSelect option[value="MANUAL"]'));
    await page.evaluate(report => {
        TaxonomyState.taxonomyData = [{code: 'BP-1000', name: 'Zeiterfassung', children: []}];
        TaxonomyState.currentScores = {'BP-1000': 70};
        TaxonomyState.lastAnalyzedText = 'Zeiterfassung';
        TaxonomyState.currentView = 'summary';
        TaxonomyState.currentArchView = {
            relationSearchReport: report, includedElements: [], includedRelationships: [], anchors: []};
        TaxonomyScoring.acceptRelationSearchReport({relationSearchReport: report});
        TaxonomyScoring.renderArchitectureView(TaxonomyState.currentArchView);
        document.getElementById('viewSummary').style.display = '';
        TaxonomyBrowse.switchView('summary');
    }, relationReport);
}

async function bootScoreImport(page, importedResult) {
    await page.addScriptTag({path:path.join(resources, 'static/js/shared/architecture-workspace.js')});
    await page.evaluate(async ({result, oldReport}) => {
        window.TaxonomyArchitectureWorkspace = TaxonomyArchitectureWorkspaceController.create({
            initial:{kind:'analysis', workspaceId:'draft-workspace'}, adapters:{analysis:{activate:async () => {}}}
        });
        await TaxonomyArchitectureWorkspace.open('analysis');
        document.body.insertAdjacentHTML('beforeend', `
            <button id="expandAll"></button><button id="collapseAll"></button>
            <button id="importJson"></button><input id="importJsonFile" type="file">
            <select id="providerSelect"><option value="">Default</option></select>
            <div id="aiProviderInfo"></div>
        `);
        window.importResult = result;
        window.importRequestBody = null;
        window.__taxonomyFixtureFetch = async (url, options = {}) => {
            const pathname = new URL(url, location.href).pathname;
            if (pathname === '/api/scores/import') {
                window.importRequestBody = options.body;
                const imported = options.body === 'not-json'
                    ? {error: 'Malformed score import'} : window.importResult;
                return {ok: true, json: async () => imported};
            }
            if (pathname === '/api/taxonomy') {
                return {ok: true, status: 200, json: async () => [
                    {code: 'BP-1000', name: 'Zeiterfassung', children: []}
                ]};
            }
            if (pathname === '/api/ai-status') {
                return {ok: true, json: async () => ({available: false, availableProviders: []})};
            }
            if (pathname === '/api/account/me') {
                return {ok: true, json: async () => ({administrator: false, roles: ['USER']})};
            }
            throw new Error(`Unexpected test request: ${url}`);
        };
        window.setInterval = () => 0;
        TaxonomyState.taxonomyData = [{code: 'BP-1000', name: 'Zeiterfassung', children: []}];
        TaxonomyState.currentScores = {'BP-1000': 91};
        TaxonomyState.currentView = 'summary';
        TaxonomyState.currentArchView = {
            notes: ['OLD ARCHITECTURE EVIDENCE'],
            relationSearchReport: oldReport,
            includedElements: [], includedRelationships: [], anchors: []
        };
        TaxonomyScoring.acceptRelationSearchReport({relationSearchReport: oldReport});
        TaxonomyScoring.renderArchitectureView(TaxonomyState.currentArchView);
        document.getElementById('viewSummary').style.display = '';
    }, {result: importedResult, oldReport: relationReport});
    await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-analysis-session-core.js')});
    await page.evaluate(() => {
        const runtime = window.__TaxonomyAnalysisSessionContext.runtime;
        runtime.workspaceId = 'draft-workspace';
        window.TaxonomyAnalysisSession = {state:() => ({ready:true, workspaceId:runtime.workspaceId})};
    });
    await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-browse.js')});
    await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
    await page.waitForFunction(() => document.querySelector('#providerSelect option[value="MANUAL"]'));
}

const importedRelationReport = {...relationReport, totalCalls: 1};
const importedArchitecture = {
    notes: ['IMPORTED ARCHITECTURE EVIDENCE'],
    includedElements: [], includedRelationships: [], anchors: []
};

const unresolvedRequirementEvidence = {'BP-1000': [{requirementQuote: 'Zeiterfassung',
    subjectKinds: ['PRODUCT'], requirementKinds: ['FUNCTIONAL'], contributionType: 'SUPPORTS',
    evidenceStatus: 'UNRESOLVED', evidenceBasis: 'INFERRED', necessity: 'UNDETERMINED',
    scope: 'UNSPECIFIED', condition: '', rationale: 'Der verantwortliche Prozess ist offen.',
    question: 'Welcher Prozess ist verantwortlich?'}]};

test('scoreless assessment import exposes report and JSON controls while CSV remains score-dependent', async () => {
    const page = await reportFixture();
    try {
        await page.evaluate(() => document.body.insertAdjacentHTML('beforeend',
            '<div id="exportHint">Analyse erforderlich</div><div id="exportGroup" style="display:none">' +
            '<button id="exportJson">JSON</button><button id="exportCsv">CSV</button>' +
            '<button id="exportReportMd">Markdown</button><button id="exportReportHtml">HTML</button>' +
            '<button id="exportDecisionReportDocx">Decision report</button></div>'));
        await page.addScriptTag({path: path.join(resources, 'static/js/shared/taxonomy-export.js')});
        await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-requirement-evidence.js')});
        await bootScoreImport(page, {scores: {}, requirement: 'Zeiterfassung', nodeAssessments: unresolvedRequirementEvidence});
        await page.locator('#importJsonFile').setInputFiles({name: 'assessment-only.json', mimeType: 'application/json',
            buffer: Buffer.from(JSON.stringify({scores: {}, nodeAssessments: unresolvedRequirementEvidence}))});
        await page.waitForFunction(() => TaxonomyState.lastAnalysisProvider === 'IMPORTED');
        assert.equal(await page.locator('#exportGroup').isVisible(), true);
        assert.equal(await page.locator('#exportJson').isDisabled(), false);
        assert.equal(await page.locator('#exportReportHtml').isDisabled(), false);
        assert.equal(await page.locator('#exportReportMd').isDisabled(), true);
        assert.equal(await page.locator('#exportDecisionReportDocx').isDisabled(), false);
        assert.equal(await page.locator('#exportCsv').isDisabled(), true);
        assert.equal(await page.locator('[data-evidence-status="UNRESOLVED"]').count() > 0, true);
        await page.evaluate(() => {
            window.__taxonomyFixtureFetch = async (url, options) => {
                window.portableEvidenceExport = {url, body: JSON.parse(options.body)};
                return {ok: true, json: async () => window.portableEvidenceExport.body};
            };
        });
        await page.locator('#exportJson').click();
        await page.waitForFunction(() => window.portableEvidenceExport);
        const exported = await page.evaluate(() => window.portableEvidenceExport);
        assert.equal(new URL(exported.url, 'http://taxonomy.fixture').pathname, '/api/scores/export');
        assert.deepEqual(exported.body.scores, {});
        assert.deepEqual(exported.body.nodeAssessments, unresolvedRequirementEvidence);
        await page.evaluate(() => {
            TaxonomyState.currentNodeAssessments = {};
            TaxonomyBrowse.updateExportGroupVisibility();
        });
        assert.equal(await page.locator('#exportGroup').isVisible(), false, 'neither scores nor assessments still hides exports');
    } finally { await finish(page); }
});

for (const withSession of [false, true]) test(`source edits warn for assessment-only evidence (session=${withSession})`, async () => {
    const page = await reportFixture();
    try {
        if (withSession) await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-analysis-session-core.js')});
        await bootBrowseWithReport(page);
        await page.evaluate(assessments => {
            TaxonomyState.currentScores = {};
            TaxonomyState.currentArchView = null;
            TaxonomyState.currentRelationSearchReport = null;
            TaxonomyState.currentNodeAssessments = assessments;
        }, unresolvedRequirementEvidence);
        await page.clock.install();
        await page.locator('#businessText').fill('Geänderte Zeiterfassung');
        await page.clock.runFor(400);
        assert.equal(await page.locator('#businessText').evaluate(input => input.classList.contains('stale-results')), true);
        assert.equal(await page.locator('#statusArea').getAttribute('data-analysis-session-message'), 'stale');
        assert.equal(await page.locator('#statusArea .btn-warning').isVisible(), true);
    } finally { await finish(page); }
});

test('portable Copilot import renders and re-exports retained evidence without granting a server reference', async () => {
    const page = await reportFixture();
    const copilot = {schemaVersion:2,state:'PARTIAL',gaps:{profileId:'compatibility',profileVersion:'1.0.0',totalAnchors:0,totalGaps:0,notes:[],judgments:[],evidenceCompleteness:'INCOMPLETE'},
        patterns:{matchedPatterns:[],incompletePatterns:[],patternCoverage:0,notes:[]},
        recommendation:{matchedElements:[],acceptedElements:[],proposedElements:[],suggestedRelations:[],reasoning:[],notes:[],meanRelevance:null},
        notes:['PORTABLE COPILOT EVIDENCE']};
    try {
        await page.evaluate(() => {
            for (const id of ['copilotPanel','copilotContent','gapAnalysisPanel','gapAnalysisContent',
                'patternDetectionPanel','patternDetectionContent','recommendationPanel','recommendationContent']) {
                const element=document.createElement('div');element.id=id;document.body.append(element);
            }
        });
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/shared/taxonomy-export.js')});
        const siblingReviews = [{parentCode:'BP',nodeCodes:['BP-1000','BP-1001']}];
        await bootScoreImport(page, {scores:{'BP-1000':42,'BP-1001':42},requirement:'Imported requirement',copilot,
            siblingAssessmentReviews:siblingReviews, analysisOperationId:'untrusted-operation'});
        await page.evaluate(() => {
            __TaxonomyAnalysisSessionContext.runtime.analysisReference={workspaceId:'previous',operationId:'previous'};
            __TaxonomyAnalysisSessionContext.runtime.analysisEvidence='previous';
        });
        await page.locator('#importJsonFile').setInputFiles({name:'retained.json',mimeType:'application/json',buffer:Buffer.from('{}')});
        await page.waitForFunction(() => TaxonomyState.lastAnalysisProvider === 'IMPORTED');
        assert.match(await page.locator('#copilotContent').textContent(),/PORTABLE COPILOT EVIDENCE/);
        assert.deepEqual(await page.evaluate(() => TaxonomyState.currentCopilot),copilot);
        assert.equal(await page.evaluate(() => __TaxonomyAnalysisSessionContext.runtime.analysisReference),null);
        await page.evaluate(() => {
            window.__taxonomyFixtureFetch=async (url,options)=>{window.portableExport={url,body:JSON.parse(options.body)};
                return {ok:true,json:async()=>window.portableExport.body};};
            TaxonomyExport.exportJson(TaxonomyState.currentScores,TaxonomyState.currentReasons,'Imported requirement','IMPORTED');
        });
        await page.waitForFunction(() => window.portableExport);
        const exported=await page.evaluate(() => window.portableExport);
        assert.equal(exported.url,'/api/scores/export?workspaceId=draft-workspace');
        assert.deepEqual(exported.body.copilot,copilot);assert.equal(exported.body.analysisReference,undefined);
        assert.deepEqual(exported.body.siblingAssessmentReviews,siblingReviews);
    } finally { await finish(page); }
});

for (const edited of [false,true]) test(`report export ${edited ? 'retains manually edited evidence' : 'uses only the owned saved reference'}`,async()=>{
    const page=await reportFixture();
    try {
        await page.evaluate(()=>{const button=document.createElement('button');button.id='exportReportMd';button.textContent='Report';document.body.append(button);});
        await bootScoreImport(page,{});
        await page.evaluate(edited=>{
            const C=__TaxonomyAnalysisSessionContext,S=TaxonomyState;
            C.runtime.workspaceId='ws-owned';S.currentReasons={'BP-1000':'Retained rationale'};
            S.currentSiblingAssessmentReviews=[{parentCode:'BP',nodeCodes:['BP-1000','BP-1001']}];
            window.TaxonomyArchitectureWorkspace={ready:async()=>true};
            window.TaxonomyArchitectureWorkflow={getScope:()=>({repositoryId:'current-repository',workspaceId:'',branch:'review'})};
            S.currentCopilot={schemaVersion:2,state:'COMPLETED',notes:[]};
            S.analysisOperationId='owned-operation';S.analysisRecovery=null;
            C.runtime.analysisReference={workspaceId:'ws-owned',operationId:'owned-operation'};
            C.runtime.analysisEvidence=C.currentAnalysisEvidence();
            if(edited)S.currentReasons['BP-1000']='Manual rationale';
            window.__taxonomyFixtureFetch=async(url,options)=>{window.reportRequest={url:String(url),method:options.method,
                headers:Object.fromEntries(new Headers(options.headers)),body:JSON.parse(options.body)};
                return {ok:true,blob:async()=>new Blob(['report'],{type:'text/markdown'})};};
        },edited);
        await page.locator('#exportReportMd').click();await page.waitForFunction(()=>window.reportRequest);
        const request=await page.evaluate(()=>window.reportRequest);
        const url=new URL(request.url,'http://taxonomy.fixture');
        assert.equal(url.pathname,'/api/report/markdown');
        assert.deepEqual(Object.fromEntries(url.searchParams), edited
            ? {repositoryId:'current-repository',workspaceId:'',branch:'review'} : {workspaceId:'ws-owned'});
        assert.equal(request.headers['x-taxonomy-workspace-id'],edited ? '' : 'ws-owned');
        assert.equal(request.method,'POST');
        if(edited){
            assert.equal(request.body.analysisReference,undefined);
            assert.equal(request.body.reasons['BP-1000'],'Manual rationale');
            assert.deepEqual(request.body.siblingAssessmentReviews,[{parentCode:'BP',nodeCodes:['BP-1000','BP-1001']}]);
        }
        else {assert.deepEqual(request.body.analysisReference,{workspaceId:'ws-owned',operationId:'owned-operation'});
            assert.equal(request.body.scores,undefined);}
    } finally {await finish(page);}
});
for (const [label, architectureFields] of [
    ['absent architecture', {}],
    ['explicit-null architecture', {architectureView: null}],
    ['replacement architecture', {architectureView: importedArchitecture}]
]) {
    test(`score import replaces stale architecture for ${label} and retains imported scores/evidence`, async () => {
        const page = await reportFixture();
        try {
            await bootScoreImport(page, {
                scores: {'BP-1000': 42},
                relationSearchReport: importedRelationReport,
                ...architectureFields
            });
            const file = {name: 'scores.json', mimeType: 'application/json',
                buffer: Buffer.from(JSON.stringify({scores: {'BP-1000': 42}}))};
            await page.locator('#importJsonFile').setInputFiles(file);
            await page.waitForFunction(() => TaxonomyState.lastAnalysisProvider === 'IMPORTED');

            const payload = await page.evaluate(() => __TaxonomyAnalysisSessionContext.currentPayload());
            assert.equal(await page.evaluate(() => TaxonomyState.currentScores['BP-1000']), 42);
            assert.deepEqual(payload.architectureView, architectureFields.architectureView || null);
            assert.deepEqual(payload.relationSearchReport, importedRelationReport);
            assert.equal(await page.locator('#architectureViewContent').textContent()
                .then(text => text.includes('OLD ARCHITECTURE EVIDENCE')), false);
            assert.equal(await page.locator('#architectureViewPanel').isVisible(),
                Boolean(architectureFields.architectureView));
            assert.equal(await page.locator('#viewSummary').evaluate(element =>
                getComputedStyle(element).display !== 'none'), Boolean(architectureFields.architectureView));
            if (architectureFields.architectureView) {
                assert.match(await page.locator('#architectureViewContent').textContent(),
                    /IMPORTED ARCHITECTURE EVIDENCE/);
            } else {
                assert.equal(await page.evaluate(() => TaxonomyState.currentView), 'list');
            }
            assert.equal(await page.evaluate(() => JSON.parse(window.importRequestBody).scores['BP-1000']), 42);
        } finally { await finish(page); }
    });
}

test('portable score import retains unresolved provider evidence reported by the server', async () => {
    const page = await reportFixture();
    try {
        await bootScoreImport(page, {
            scores: {'BP-1000': 42, 'RETIRED-7': 17},
            rawScores: {'BP-1000': 42, 'RETIRED-7': 17},
            warnings: ['Unknown node code: RETIRED-7']
        });
        await page.locator('#importJsonFile').setInputFiles({name: 'retained.json', mimeType: 'application/json',
            buffer: Buffer.from(JSON.stringify({scores: {'BP-1000': 42, 'RETIRED-7': 17}}))});
        await page.waitForFunction(() => TaxonomyState.lastAnalysisProvider === 'IMPORTED');
        assert.equal(await page.evaluate(() => TaxonomyState.currentRawScores['RETIRED-7']), 17);
        assert.equal(await page.evaluate(() => TaxonomyState.currentScores['RETIRED-7']), 17);
    } finally { await finish(page); }
});

test('score import preserves legacy nested-only relationship evidence', async () => {
    const page = await reportFixture();
    const legacyArchitecture = {...importedArchitecture, relationSearchReport: importedRelationReport};
    try {
        await bootScoreImport(page, {scores: {'BP-1000': 42}, architectureView: legacyArchitecture});
        await page.locator('#importJsonFile').setInputFiles({name: 'legacy.json', mimeType: 'application/json',
            buffer: Buffer.from(JSON.stringify({scores: {'BP-1000': 42}}))});
        await page.waitForFunction(() => TaxonomyState.lastAnalysisProvider === 'IMPORTED');
        const payload = await page.evaluate(() => __TaxonomyAnalysisSessionContext.currentPayload());
        assert.deepEqual(payload.architectureView, legacyArchitecture);
        assert.deepEqual(payload.relationSearchReport, importedRelationReport);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(), true);
    } finally { await finish(page); }
});

test('malformed score import leaves existing architecture and scores untouched', async () => {
    const page = await reportFixture();
    try {
        await bootScoreImport(page, {error: 'Malformed score import'});
        await page.locator('#importJsonFile').setInputFiles({name: 'invalid.json',
            mimeType: 'application/json', buffer: Buffer.from('not-json')});
        await page.waitForFunction(() => window.importRequestBody === 'not-json');
        assert.equal(await page.evaluate(() => TaxonomyState.currentScores['BP-1000']), 91);
        assert.match(await page.locator('#architectureViewContent').textContent(),
            /OLD ARCHITECTURE EVIDENCE/);
        assert.equal(await page.evaluate(() => TaxonomyState.currentArchView.notes[0]),
            'OLD ARCHITECTURE EVIDENCE');
    } finally { await finish(page); }
});

test('manual scoring never retains relations from the previous automatic assessment', async () => {
    const page = await reportFixture();
    try {
        await bootBrowseWithReport(page);
        await page.locator('#providerSelect').selectOption('MANUAL');
        await page.locator('#analyzeBtn').click();
        assert.equal(await page.locator('.manual-score-input').count(), 1);
        assert.equal(await page.evaluate(() => TaxonomyState.currentRelationSearchReport), null);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(), false);
        await page.locator('.manual-score-input').fill('49');
        await page.locator('#manualApplyBtn').click();
        assert.equal(await page.evaluate(() => TaxonomyState.currentScores['BP-1000']), 49);
        assert.equal(await page.evaluate(() => TaxonomyState.currentArchView), null);
        assert.equal(await page.evaluate(() => TaxonomyState.currentView), 'list');
        assert.equal(await page.locator('#viewList').evaluate(element =>
            element.classList.contains('btn-primary')), true);
        assert.equal(await page.locator('#expandCollapseGroup').isVisible(), true);
        assert.equal(await page.locator('#architectureViewPanel').isVisible(), false);
        assert.equal(await page.locator('#viewSummary').evaluate(element =>
            getComputedStyle(element).display === 'none'), true);
    } finally { await finish(page); }
});
test('the explicit stale-result reset removes its independent relations too', async () => {
    const page = await reportFixture();
    try {
        await bootBrowseWithReport(page);
        await page.locator('#businessText').fill('Changed requirement');
        await page.locator('#statusArea .btn-warning').click();
        assert.equal(await page.evaluate(() => TaxonomyState.currentScores), null);
        assert.equal(await page.evaluate(() => TaxonomyState.currentRelationSearchReport), null);
        assert.equal(await page.evaluate(() => TaxonomyState.currentArchView), null);
        assert.equal(await page.evaluate(() => TaxonomyState.currentView), 'list');
        assert.equal(await page.locator('#viewList').evaluate(element =>
            element.classList.contains('btn-primary')), true);
        assert.equal(await page.locator('#expandCollapseGroup').isVisible(), true);
        assert.equal(await page.locator('#architectureViewPanel').isVisible(), false);
        assert.equal(await page.locator('#viewSummary').evaluate(element =>
            getComputedStyle(element).display === 'none'), true);
        assert.equal(await page.locator('#relationSearchReportPanel').isVisible(), false);
    } finally { await finish(page); }
});

async function finish(page) {
    await page.close();
    assert.deepEqual(page.uiErrors, [], 'Unexpected browser script errors');
}

async function mountComponentTemplate(page, markup) {
    await page.evaluate(html => {
        // Parse the trusted repository template without bootstrapping the app.
        // The component fixtures load their controllers explicitly afterward.
        const parsed = new DOMParser().parseFromString(html, 'text/html');
        parsed.querySelectorAll('script, link').forEach(element => element.remove());
        document.documentElement.replaceWith(document.adoptNode(parsed.documentElement));
    }, markup);
}

test('component template parsing removes mixed-case scripts and links before mounting', async () => {
    const page = await browser.newPage();
    page.uiErrors = [];
    page.on('pageerror', error => page.uiErrors.push(error.message));
    try {
        await mountComponentTemplate(page, '<!doctype html><html><head>'
            + '<ScRiPt>window.unexpectedBootstrap = true;</ScRiPt>'
            + '<LiNk rel="stylesheet" href="https://unexpected.invalid/style.css">'
            + '</head><body><button id="fixtureAction">Continue</button>'
            + '<script>window.secondBootstrap = true;</script></body></html>');
        assert.equal(await page.locator('script, link').count(), 0);
        assert.equal(await page.locator('#fixtureAction').textContent(), 'Continue');
        assert.deepEqual(await page.evaluate(() => [Boolean(window.unexpectedBootstrap), Boolean(window.secondBootstrap)]), [false, false]);
    } finally { await finish(page); }
});

async function applicationMessages(locale, extraBundles = []) {
    const messages = {};
    const bundles = ['messages', 'messages_impact_map', ...extraBundles];
    const files = [...bundles.map(name => name + '.properties'), ...(locale === 'de' ? bundles.map(name => name + '_de.properties') : [])];
    for (const file of files) {
        const source = await readFile(path.join(resources,'i18n',file),'utf8');
        for (const line of source.split('\n')) {
            const entry = line.match(/^([^#!\s][^=]*)=(.*)$/);
            if (entry) messages[entry[1]] = entry[2].replace(/\\u([0-9a-f]{4})/gi,(_,hex)=>String.fromCharCode(parseInt(hex,16)));
        }
    }
    return messages;
}

async function guidanceFixture(locale='de', search='') {
    const page=await fixture(locale);
    page.setDefaultTimeout(5000);
    const template=await readFile(path.join(resources,'templates/index.html'),'utf8');
    await page.route('http://taxonomy.test/**',route=>route.fulfill({
        contentType:'text/html',body:'<!doctype html><html><head></head><body></body></html>'}));
    await page.goto('http://taxonomy.test/taxonomy/'+search);
    await mountComponentTemplate(page, template);
    const dict=await applicationMessages(locale);
    await page.evaluate(({locale,dict})=>{
        document.documentElement.lang=locale;
        window.TaxonomyI18n={getLocale:()=>locale,ready:()=>Promise.resolve(),resolveUrl:p=>'/taxonomy'+p,
            t:(key,...args)=>(dict[key]||key).replace(/\{(\d+)\}/g,(_,n)=>String(args[n]??''))};
        document.querySelectorAll('[th\\:text]').forEach(el=>{const m=el.getAttribute('th:text').match(/^#\{(.+)\}$/);if(m)el.textContent=TaxonomyI18n.t(m[1]);});
        const bootstrap=document.createElement('script');bootstrap.dataset.taxonomyAnalysisSession='fixture';document.head.appendChild(bootstrap);
        window.guideCalls=[];
        window.TaxonomyAnalysisSession={state:()=>({ready:true}),saveNow:async()=>true,
            addAsRequirement:()=>guideCalls.push('save-requirement')};
        window.TaxonomyArchitectureWorkspace={open:async kind=>{guideCalls.push('architecture-'+kind);return true;},
            openLens:()=>guideCalls.push('open-lens')};
        window.TaxonomyAnalysisRecovery={open:()=>guideCalls.push('clarify'),startPlan:()=>({
            kind:TaxonomyState.lastAnalyzedText === document.getElementById('businessText').value ? 'REUSE' : 'NEW'
        })};
        document.getElementById('analyzeBtn').addEventListener('click',()=>guideCalls.push('analyze'));
        document.getElementById('businessText').value='Arbeitsschutz';
    },{locale,dict});
    await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-score-state.js')});
    await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-state.js')});
    assert.equal(await page.locator('#analysisNextSteps').count(),1,'Analysis needs visible actionable next steps');
    await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-guidance.js')});
    return page;
}
for(const locale of ['de','en']) test(`${locale}: partial results expose clarification, reformulation and a scoped architecture lens`,async()=>{
    const page=await guidanceFixture(locale,'?workspaceScopeKey=private-alice&branch=feature');
    try{
        await page.evaluate(()=>{
            Object.assign(TaxonomyState,{lastAnalyzedText:'Arbeitsschutz',lastAnalysisStatus:'PARTIAL',
                analysisRecovery:{state:'COMPLETED_WITH_GAPS',openQuestions:[{key:'CI',error:'ROOT_UNRESOLVED: scope?'}]}});
            document.dispatchEvent(new CustomEvent('taxonomy:view-rendered'));
        });
        assert.equal(await page.locator('#analysisClarifyAction').isVisible(),true);
        assert.equal(await page.locator('#analysisReformulationAction').isVisible(),true);
        assert.equal(await page.locator('#analysisLensAction').isVisible(),true);
        assert.match(await page.locator('#analysisNextStepText').textContent(),locale==='de'?/offen|klären/i:/open|clarif/i);
        assert.equal(await page.locator('#analysisLensAction').getAttribute('href'),'#architecture');
        await page.locator('#analysisClarifyAction').click();
        assert.deepEqual(await page.evaluate(()=>guideCalls),['clarify']);
        await page.locator('#analysisReformulationAction').click();
        assert.deepEqual(await page.evaluate(()=>guideCalls),['clarify','save-requirement']);
        await page.locator('#analysisLensAction').click();
        assert.deepEqual(await page.evaluate(()=>guideCalls),['clarify','save-requirement','architecture-analysis','open-lens']);
        assert.match(page.url(),/workspaceScopeKey=private-alice&branch=feature/);
        assert.match(await page.locator('#analysisReformulationHint').textContent(),locale==='de'?/Snapshot|Projekt/:/snapshot|project/);
        assert.equal(await page.locator('#businessText').inputValue(),'Arbeitsschutz');
    }finally{await finish(page);}
});
test('next steps distinguish technical gaps, cancellation and imported evidence from a completed scope', async () => {
    const page = await guidanceFixture('en');
    try {
        for (const [status, expected] of [['PARTIAL', 'work remains open'], ['ERROR', 'analysis failed'],
                ['CANCELLED', 'was cancelled'], ['IMPORTED', 'no confirmed successful run'], ['SUCCESS', 'scope is complete']]) {
            await page.evaluate(status => {
                Object.assign(TaxonomyState, {lastAnalysisStatus:status, currentArchView:{
                    includedElements:[{id:'IP-1'}, {id:'UA-1'}], includedRelationships:[]}});
                document.dispatchEvent(new CustomEvent('taxonomy:view-rendered'));
            }, status);
            const summary = await page.locator('#analysisNextStepText').textContent();
            assert.ok(summary.includes(expected), summary);
            assert.match(summary, /2 elements and 0 relationships/);
        }
    } finally { await finish(page); }
});
test('saved requirement link preserves exact context; a changed requirement is directed to reanalysis',async()=>{
    const page=await guidanceFixture('en','?projectId=7&requirementId=9&snapshot=snapshot-4');
    try{
        await page.evaluate(()=>{Object.assign(TaxonomyState,{lastAnalyzedText:'Arbeitsschutz',lastAnalysisStatus:'SUCCESS'});document.dispatchEvent(new CustomEvent('taxonomy:view-rendered'));});
        assert.equal(await page.locator('#analysisReformulationAction').getAttribute('href'),'/taxonomy/projects/7/requirements/9?snapshot=snapshot-4#reformulationOffers');
        await page.locator('#businessText').fill('Changed requirement');
        assert.equal(await page.locator('#analysisReformulationAction').getAttribute('aria-disabled'),'true');
        assert.match(await page.locator('#analysisNextStepText').textContent(),/changed|current wording/i);
        await page.locator('#analysisReanalyzeAction').click();
        assert.deepEqual(await page.evaluate(()=>guideCalls),['analyze']);
    }finally{await finish(page);}
});
test('running analysis leaves tools visible with an explanation and does not start another workflow',async()=>{
    const page=await guidanceFixture();
    try{
        await page.evaluate(()=>{TaxonomyState.lastAnalysisStatus='IN_PROGRESS';document.dispatchEvent(new CustomEvent('taxonomy:analysis-running-changed'));});
        assert.equal(await page.locator('#analysisReformulationAction').isVisible(),true);
        assert.equal(await page.locator('#analysisReformulationAction').getAttribute('aria-disabled'),'true');
        assert.match(await page.locator('#analysisNextStepText').textContent(),/läuft/i);
        await page.locator('#analysisReformulationAction').dispatchEvent('click');
        assert.deepEqual(await page.evaluate(()=>guideCalls),[]);
    }finally{await finish(page);}
});

for (const locale of ['de', 'en']) for (const method of ['renderTreeDiagram', 'renderDecisionMap']) {
    test(`${locale}: ${method} keeps visible label fragments in its accessible name`, async () => {
        const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
        let page;
        try {
            page = await fixture(locale, 1440, context);
            const messages = await applicationMessages(locale);
            await page.evaluate(messages => {
                TaxonomyI18n.t = (key, ...args) => (messages[key] || key)
                    .replace(/\{(\d+)\}/g, (_, index) => String(args[index] ?? ''));
            }, messages);
            await loadD3(page);
            await page.addScriptTag({ path: path.join(resources, 'static/js/core/taxonomy-views.js') });
            await page.evaluate(({ locale, method }) => {
                const nodes = [{ code: 'QA-D', name: locale === 'de'
                    ? 'Standortübergreifende Kommunikation für das Ausbildungsportal'
                    : 'Resilient communication across the training portal', children: [
                    { code: 'QA-D-A', name: 'Original first branch', children: [
                        { code: 'QA-D-A1', name: 'Original first leaf', children: [] },
                        { code: 'QA-D-A2', name: 'Original second leaf', children: [] }
                    ] },
                    { code: 'QA-D-B', name: 'Original second branch', children: [
                        { code: 'QA-D-B1', name: 'Original third leaf', children: [] }
                    ] }
                ] }];
                TaxonomyState.currentReasons = { 'QA-D': 'Saved explanation for this decision.' };
                window.TaxonomyViews[method](document.getElementById('taxonomyTree'), nodes,
                    { 'QA-D': 95, 'QA-D-A': 90, 'QA-D-A1': 80, 'QA-D-A2': 75, 'QA-D-B': 85, 'QA-D-B1': 70 });
            }, { locale, method });
            const container = page.locator('#taxonomyTree');
            await expect(container).toHaveAttribute('data-transitions-complete', 'true');
            const root = container.locator('[data-diagram-node="QA-D"]');
            await expect(root).toHaveAccessibleName(/95%/);
            const rootReason = container.locator('[data-diagram-node="QA-D"] + .dm-reason-action');
            if (method === 'renderDecisionMap') {
                const reasons = container.locator('.dm-reason-action');
                await expect(reasons).toHaveCount(6);
                for (const reason of await reasons.all()) {
                    await expect(reason).toBeVisible();
                    await expect(reason).toHaveAttribute('role', 'button');
                    await expect(reason).toHaveAttribute('tabindex', '0');
                    await expect(reason.locator('text')).toHaveText(messages['views.diagram.rationale']);
                    await reason.focus();
                    await expect(reason).toBeFocused();
                }
                await root.focus();
                await page.keyboard.press('Tab');
                await expect(rootReason).toBeFocused();
            }
            const audit = () => new AxeBuilder({ page }).include('#taxonomyTree')
                .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
            assert.deepEqual((await audit()).violations, [], 'The complete diagram, including every visible reason button, must pass the accessibility audit');
            if (method === 'renderDecisionMap') {
                await expect(rootReason).toHaveAccessibleName(new RegExp('^' + messages['views.diagram.rationale'] + ' '));
                await page.keyboard.press('Enter');
                await expect(page.locator('#decisionReasonDialog')).toBeVisible();
                await expect(page.locator('#decisionReasonDialog')).toContainText('Saved explanation for this decision.');
                await page.keyboard.press('Escape');
                await expect(rootReason).toBeFocused();
                await expect(root).toHaveAttribute('aria-expanded', 'true');
                await rootReason.press('Enter');
                await expect(page.locator('#decisionReasonDialog')).toBeVisible();
                const focusAfterClose = await page.evaluate(() => new Promise(resolve => {
                    const dialog = document.getElementById('decisionReasonDialog');
                    dialog.addEventListener('close', event => resolve({
                        trusted: event.isTrusted,
                        node: document.activeElement?.getAttribute('data-diagram-node')
                    }), { once: true });
                    dialog.close();
                    // A newer user focus choice must survive the queued native close event.
                    document.querySelector('[data-diagram-node="QA-D"]').focus();
                }));
                assert.equal(focusAfterClose.trusted, true, 'The browser must dispatch the real close event');
                assert.equal(focusAfterClose.node, 'QA-D', 'Dialog cleanup must preserve the newer focus target');
                await expect(root).toBeFocused();
            }
            await root.focus();
            await page.keyboard.press('Enter');
            await expect(root).toHaveAttribute('aria-expanded', 'false');
            await expect(root).toBeFocused();
            await expect(container).toHaveAttribute('data-transitions-complete', 'true');
            assert.deepEqual((await audit()).violations, [], 'Collapsing the branch must retain its visible label and score');
            if (method === 'renderDecisionMap') {
                const label = await rootReason.getAttribute('aria-label');
                await rootReason.evaluate(node => node.setAttribute('aria-label', 'Unrelated action'));
                const missingReasonName = (await audit()).violations;
                assert.deepEqual(missingReasonName.map(finding => finding.id), ['label-content-name-mismatch']);
                assert.equal(missingReasonName[0].nodes.length, 1, 'An unrelated reason-button name must still fail');
                await rootReason.evaluate((node, label) => node.setAttribute('aria-label', label), label);
            }
            await root.evaluate(node => node.setAttribute('aria-label', 'Unrelated node'));
            assert.deepEqual((await audit()).violations.map(finding => finding.id), ['label-content-name-mismatch']);
        } finally {
            try { if (page) await finish(page); } finally { await context.close(); }
        }
    });
}

test('responsibility feedback leaves diagram controls and the checkbox name in place', async () => {
    const page = await fixture('de', 640);
    try {
        await page.addStyleTag({path: path.join(resources, 'static/css/architecture-responsibility-tree.css')});
        await page.addScriptTag({path: path.join(resources, 'static/js/shared/responsibility-display.js')});
        const messages = await readFile(path.join(resources, 'i18n/messages_de.properties'), 'utf8');
        const words = Object.fromEntries(messages.split('\n').filter(line => line.startsWith('responsibility.'))
            .map(line => line.split('=')));
        await page.evaluate(words => {
            window.TaxonomyI18n.t = key => words[key] || key;
            const toolbar = document.createElement('div');
            toolbar.className = 'tax-diagram-controls';
            const print = document.createElement('button');
            print.textContent = 'Drucken';
            toolbar.append(TaxonomyResponsibilityDisplay.control(), print);
            document.getElementById('taxonomyTree').append(toolbar);
            document.addEventListener('taxonomy:responsibility-display-changed', () => TaxonomyResponsibilityDisplay.bindAnalysis());
        }, words);
        const checkbox = page.getByRole('checkbox', {name: words['responsibility.show'], exact: true});
        const print = page.getByRole('button', {name: 'Drucken'});
        const before = await print.boundingBox();
        await checkbox.check();
        await expect(page.getByRole('status')).toContainText(words['responsibility.unbound']);
        assert.deepEqual(await print.boundingBox(), before);
        await expect(checkbox).toBeFocused();
        await checkbox.press('Space');
        await expect(checkbox).not.toBeChecked();
        assert.deepEqual(await print.boundingBox(), before);
    } finally { await page.close(); }
});

test('tree and decision map keep score styling when toggling a responsibility branch and its override', async () => {
    const page = await fixture();
    try {
        await loadD3(page);
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-views.js')});
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-browse.js')});
        await page.evaluate(() => {
            const hq = {unitId:'org-hq', name:'Headquarters', color:'#805ba6', sourceId:'role-a'};
            const medical = {unitId:'org-med', name:'Medical service', color:'#168273', sourceId:'role-c'};
            let enabled = false;
            window.TaxonomyResponsibilityDisplay = {
                enabled: () => enabled, entry:code => ({'role-a':hq, 'role-b':hq, 'role-c':medical})[code],
                bindAnalysis: async () => {},
                control() {
                    const label=document.createElement('label'), input=document.createElement('input');
                    input.type='checkbox'; input.checked=enabled; label.append(input,'Responsibilities');
                    input.addEventListener('change', () => {
                        enabled = input.checked;
                        document.dispatchEvent(new CustomEvent('taxonomy:responsibility-display-changed'));
                    });
                    return label;
                }
            };
            TaxonomyState.taxonomyData = [{code:'BR', name:'Roles', taxonomyRoot:true, children:[
                {code:'role-a', name:'Parent', children:[{code:'role-b', name:'Inherited'}, {code:'role-c', name:'Exception'}]},
                {code:'role-d', name:'Unassigned'}]}];
            TaxonomyState.currentView = 'decision'; TaxonomyState.currentTreeRoot = 'BR';
            TaxonomyState.currentScores = {'role-b':92, 'role-c':61};
            TaxonomyBrowse.renderView(TaxonomyState.taxonomyData, TaxonomyState.currentScores);
        });
        const tree = page.locator('#taxonomyTree');
        await tree.locator('.dm-node-control[data-diagram-node="role-b"]').waitFor();
        const before = await tree.locator('.dm-rank').allTextContents();
        assert.equal(await tree.locator('.diagram-unit-stripe').count(), 0);
        await tree.getByRole('checkbox', {name:'Responsibilities'}).check();
        await page.waitForFunction(() => document.querySelectorAll('#taxonomyTree rect.diagram-unit-stripe').length === 3);
        assert.deepEqual(await tree.locator('.dm-rank').allTextContents(), before);
        const inherited = tree.locator('.dm-node-control[data-diagram-node="role-b"]');
        assert.match(await inherited.getAttribute('aria-label'), /Headquarters/);
        assert.equal(await inherited.locator('.diagram-unit-name').count(), 0);
        assert.match(await tree.locator('[data-diagram-node="role-c"]').textContent(), /Medical service/);
        assert.doesNotMatch(await tree.locator('[data-diagram-node="role-d"]').textContent(), /Headquarters|Medical service/);
        await tree.getByRole('checkbox', {name:'Responsibilities'}).uncheck();
        await page.waitForFunction(() => !document.querySelector('#taxonomyTree .diagram-unit-stripe'));
        assert.deepEqual(await tree.locator('.dm-rank').allTextContents(), before);
        assert.doesNotMatch(await inherited.getAttribute('aria-label'), /Headquarters/);
        await page.evaluate(() => {
            TaxonomyState.currentView='tree';
            TaxonomyBrowse.renderView(TaxonomyState.taxonomyData, TaxonomyState.currentScores);
        });
        await tree.getByRole('checkbox', {name:'Responsibilities'}).check();
        await tree.locator('.tv-node[data-diagram-node="role-a"] .diagram-unit-stripe').waitFor();
        assert.match(await tree.locator('.tv-node[data-diagram-node="role-a"] .tv-label').textContent(), /Headquarters/);
    } finally { await finish(page); }
});

async function mountDocumentImport(page, locale, deferWorkspace = false) {
    const template = await readFile(path.join(resources,'templates/index.html'),'utf8');
    const messages = await applicationMessages(locale);
    await page.evaluate(({template,locale,messages,deferWorkspace}) => {
        const source = new DOMParser().parseFromString(template,'text/html');
        for (const name of ['documentImportPanel','docCandidateReviewPanel','docAiResultPanel','docRegMapResultPanel']) {
            const element = source.getElementById(name);
            if (element) document.body.append(element);
        }
        document.documentElement.lang = locale;
        document.getElementById('documentImportPanel').open = true;
        window.TaxonomyI18n = {t:key=>messages[key] || key,resolveUrl:path=>path};
        window.__TaxonomyAnalysisSessionContext = {runtime:{workspaceId:deferWorkspace ? null : 'document-workspace'}};
        if (deferWorkspace) window.TaxonomyAnalysisSessionReady = new Promise(resolve => setTimeout(() => {
            window.__TaxonomyAnalysisSessionContext.runtime.workspaceId = 'document-workspace';
            resolve(true);
        },200));
    }, {template,locale,messages,deferWorkspace});
    await installBrowserApiFixture(page, resources);
    for (const script of ['api/analysis-adapter-api.js','api/import-api.js','shared/taxonomy-document-import.js'])
        await page.addScriptTag({path:path.join(resources,'static/js',script)});
}

test('document review lets readers select either extracted candidate by its requirement text', async () => {
    const page = await browser.newPage({viewport:{width:390,height:844}});
    const paragraphs = ['Das System archiviert die Akte.', 'Das System protokolliert die Freigabe.'];
    const candidates = paragraphs.map(text => ({text, sectionHeading:'A', sectionRef:'A', type:'FUNCTIONAL', confidence:0.9}));
    try {
        await page.route('https://taxonomy.fixture/**', route => {
            if (new URL(route.request().url()).pathname === '/') return route.fulfill({contentType:'text/html', body:'<html></html>'});
            const ai = new URL(route.request().url()).pathname.endsWith('/extract-ai');
            return route.fulfill({json:ai ? {fileName:'second.pdf', totalPages:2, aiCandidates:candidates}
                : {fileName:'first.pdf', totalPages:1, totalCandidates:2, candidates}});
        });
        await page.goto('https://taxonomy.fixture');
        await page.evaluate(() => {
            document.body.innerHTML = '<textarea id="businessText"></textarea><div id="provenanceContent"></div>';
            document.addEventListener('input', event => {
                if (event.target.id === 'businessText') window.transferredChanges = (window.transferredChanges || 0) + 1;
            });
        });
        await mountDocumentImport(page, 'de');
        await page.addStyleTag({path:path.join(resources, 'static/css/taxonomy-ergonomics.css')});
        await page.addScriptTag({path:path.join(resources,'static/js/security/taxonomy-ui-semantics.js')});
        await page.locator('#docImportFile').setInputFiles({name:'akte.pdf',mimeType:'application/pdf',buffer:Buffer.from('fixture')});
        for (const [mode, panelId, previousId] of [['extract','docCandidateReviewPanel','docAiResultPanel'],
            ['ai-extract','docAiResultPanel','docCandidateReviewPanel']]) {
            await page.locator('input[name="importMode"][value="' + mode + '"]').check();
            assert.equal(await page.locator('#' + previousId).isVisible(), false, 'switching method immediately closes the previous review');
            await page.locator('#docImportUploadBtn').click();
            const panel = page.locator('#' + panelId);
            await panel.locator('input[type="checkbox"]').first().waitFor();
            assert.equal(await page.locator('#' + previousId).isVisible(), false, 'old selection is hidden after upload');
            const control = panel.getByRole('checkbox', {name:new RegExp(paragraphs[0], 'u')});
            assert.equal(await control.count(), 1, 'candidate has its own accessible name');
            await panel.getByText(paragraphs[0], {exact:true}).click();
            assert.equal(await control.isChecked(), false);
            assert.equal(await control.evaluate(node => node === document.activeElement), true);
            await page.keyboard.press('Space');
            assert.equal(await control.isChecked(), true);
            assert.equal(await panel.getByRole('checkbox', {name:new RegExp(paragraphs[1], 'u')}).isChecked(), true);
            await control.uncheck();
            await panel.locator(mode === 'extract' ? '#docAnalyzeSelectedBtn' : '#docAiAnalyzeBtn').click();
            assert.match(await page.locator('#businessText').inputValue(), /protokolliert/);
            assert.doesNotMatch(await page.locator('#businessText').inputValue(), /archiviert/);
            assert.equal(await page.evaluate(() => document.activeElement.id), 'businessText');
            assert.equal(await page.evaluate(() => window.transferredChanges), mode === 'extract' ? 1 : 2);
            assert.match(await page.locator('#provenanceContent').innerText(), mode === 'extract' ? /first\.pdf/ : /second\.pdf/);
        }
    } finally { await page.close(); }
});

for (const locale of ['en', 'de']) {
    test('native document receipt can be recovered and cancelled in ' + locale, async () => {
        const page = await browser.newPage({locale});
        const origin = 'http://taxonomy.fixture';
        const id = '9a93df57-2938-4c75-8056-940ac7cdaaaa', commit = 'a'.repeat(40);
        const cancelLabel = locale === 'de' ? 'Analyse abbrechen' : 'Cancel analysis';
        const cancelledLabel = locale === 'de' ? 'Die Analyse wurde abgebrochen.' : 'Analysis was cancelled.';
        const calls = [];
        let state = 'RUNNING';
        try {
            await page.route(origin + '/**', async route => {
                const request = route.request(), url = new URL(request.url());
                if (url.pathname === '/') return route.fulfill({contentType:'text/html', body:'<html><body></body></html>'});
                calls.push(request.method() + ' ' + url.pathname);
                const headers = {'Content-Type':'application/json','X-Analysis-Operation-Id':id,'X-Analysis-Source-Commit':commit,'Retry-After':'1'};
                if (url.pathname === '/api/analysis-adapters/' + id + '/cancel' && request.method() === 'POST') state='CANCELLED';
                if (url.pathname === '/api/documents/map-regulation' && request.method() === 'POST') state='RUNNING';
                const status = state === 'RUNNING' ? 202 : state === 'CANCELLED' ? 409 : 200;
                const body = state === 'COMPLETED' ? {fileName:'notice.pdf',totalPages:1,matches:[{nodeCode:'CP',confidence:0.9}]}
                    : {operationId:id,sourceCommit:commit,sequence:0,state,code:state};
                await route.fulfill({status,headers,body:JSON.stringify(body)});
            });
            await page.goto(origin);
            await mountDocumentImport(page,locale);
            await page.locator('#docImportFile').setInputFiles({name:'notice.pdf',mimeType:'application/pdf',buffer:Buffer.from('controlled input')});
            await page.locator('input[name="importMode"][value="reg-map"]').check();
            const button = page.locator('#docImportUploadBtn');
            const cancel = page.getByRole('button',{name:cancelLabel,exact:true});
            await button.click();
            await cancel.waitFor();
            assert.equal(await page.locator('#docImportStatus').getAttribute('role'),'status');
            assert.equal(await page.locator('#docImportStatus').getAttribute('aria-live'),'polite');
            state='COMPLETED';
            await page.waitForFunction(() => document.querySelector('#docRegMapTableBody')?.textContent.includes('CP'));
            assert.equal(await cancel.count(),0);
            await button.click();
            await cancel.click();
            await page.waitForFunction(text => document.getElementById('docImportStatus').textContent.includes(text),cancelledLabel);
            assert.equal(await button.isDisabled(),false);
            assert.equal(calls.filter(call => call === 'POST /api/documents/map-regulation').length,2);
            assert.equal(calls.filter(call => call.endsWith('/cancel')).length,1);
            assert.ok(calls.includes('GET /api/analysis-adapters/' + id));
        } finally { await page.close(); }
    });
}

for (const locale of ['de','en']) {
    test(locale + ': native document failures and expiry are announced in forced colors', async () => {
        const page = await browser.newPage({locale, viewport:{width:320,height:680}, forcedColors:'active', reducedMotion:'reduce'});
        const messages = await applicationMessages(locale);
        const origin = 'https://taxonomy.fixture';
        const cases = [
            {mode:'ai-extract', path:'extract-ai', status:422, body:{error:'AI_EXTRACTION_FAILED',message:'AI-assisted extraction could not be completed'}, key:'failed'},
            {mode:'reg-map', path:'map-regulation', status:422, body:{error:'REGULATION_MAPPING_FAILED',message:'Regulation mapping could not be completed'}, key:'failed'},
            {mode:'reg-map', path:'map-regulation', status:410, body:{code:'ANALYSIS_EXPIRED'}, key:'expired'}
        ];
        const requests = [];
        try {
            await page.route(origin + '/**', async route => {
                const path = new URL(route.request().url()).pathname;
                if (path === '/') return route.fulfill({contentType:'text/html',body:'<!doctype html><html><body></body></html>'});
                const current = cases[requests.length];
                requests.push([route.request().method(),path]);
                await route.fulfill({status:current.status,contentType:'application/json',body:JSON.stringify(current.body)});
            });
            await page.goto(origin);
            await mountDocumentImport(page,locale);
            assert.equal(await page.evaluate(() => matchMedia('(forced-colors: active)').matches),true);
            await page.locator('#docImportFile').setInputFiles({name:'notice.pdf',mimeType:'application/pdf',buffer:Buffer.from('controlled archive')});
            const button = page.locator('#docImportUploadBtn');
            const status = page.locator('#docImportStatus');
            assert.equal(await status.getAttribute('aria-live'),'polite');
            for (const current of cases) {
                await page.locator('input[name="importMode"][value="' + current.mode + '"]').check();
                await button.focus();
                await page.keyboard.press('Enter');
                await page.waitForFunction(() => !document.getElementById('docImportUploadBtn').disabled);
                assert.equal((await status.textContent()).trim(),'❌ ' + messages['analysis.adapter.' + current.key]);
                assert.deepEqual(requests.at(-1),['POST','/api/documents/' + current.path]);
                assert.equal(await page.locator('#docAiResultPanel').isVisible(),false);
                assert.equal(await page.locator('#docRegMapResultPanel').isVisible(),false);
            }
            assert.equal(requests.length,cases.length);
        } finally { await page.close(); }
    });
}

test('reload during the first physical document request discovers the admitted operation using GET only', async () => {
    const page = await browser.newPage(), origin = 'https://taxonomy.fixture';
    const id = '8e370454-53d6-4312-b531-05a4bfab1704', source = 'a'.repeat(40);
    const calls = [];
    let token, completed = false, release, submitted;
    const admission = new Promise(resolve => { submitted = resolve; });
    const original = new Promise(resolve => { release = resolve; });
    try {
        await page.route(origin + '/**', async route => {
            const req = route.request(), path = new URL(req.url()).pathname;
            if (path === '/') return route.fulfill({contentType:'text/html',body:'<html><body></body></html>'});
            calls.push(req.method() + ' ' + path);
            if (req.method() === 'POST') {
                assert.equal(path,'/api/documents/map-regulation');
                token = req.headers()['x-analysis-observer'];
                assert.match(token,/^[0-9a-f-]{36}$/);
                submitted();
                await original;
                return route.abort().catch(() => {});
            }
            assert.ok(path === '/api/analysis-adapters/observations/' + token || path === '/api/analysis-adapters/' + id);
            const status = completed ? 200 : 202;
            const body = completed ? {fileName:'notice.pdf',totalPages:1,matches:[{nodeCode:'CP',confidence:.91}]}
                : {operationId:id,sourceCommit:source,sequence:0,state:'RUNNING'};
            await route.fulfill({status,headers:{'Content-Type':'application/json','Retry-After':'1',
                'X-Analysis-Operation-Id':id,'X-Analysis-Source-Commit':source},body:JSON.stringify(body)});
        });
        await page.goto(origin);
        await mountDocumentImport(page,'en');
        await page.locator('#docImportFile').setInputFiles({name:'notice.pdf',mimeType:'application/pdf',buffer:Buffer.from('private source text')});
        await page.locator('input[name="importMode"][value="reg-map"]').check();
        await page.locator('#docImportUploadBtn').click();
        const cancel = page.getByRole('button',{name:'Cancel analysis'});
        await admission;
        const saved = await page.evaluate(() => window.AnalysisAdapterApi.savedDocument());
        assert.deepEqual(Object.keys(saved).sort(),['action','created','token']);
        assert.equal(saved.token,token);
        const beforeReload = calls.length;
        await page.reload();
        await mountDocumentImport(page,'en',true);
        await cancel.waitFor();
        assert.equal(await page.locator('#modeRegMap').isChecked(), true);
        assert.equal(await page.evaluate(() => window.AnalysisAdapterApi.savedDocument().id),id);
        completed = true;
        await page.waitForFunction(() => document.querySelector('#docRegMapTableBody')?.textContent.includes('CP'));
        assert.equal(calls.filter(call => call.startsWith('POST')).length,1);
        assert.ok(calls.slice(beforeReload).every(call => call.startsWith('GET')));
        assert.equal(await page.evaluate(() => window.AnalysisAdapterApi.savedDocument()),null);
    } finally {
        release();
        await page.close();
    }
});

test('an early observation waits for admission without a failed browser request or a duplicate submission', async () => {
    const page = await browser.newPage();
    const origin = 'https://taxonomy.fixture';
    const errors = [], polls = [];
    let release, token, posts = 0;
    const original = new Promise(resolve => { release = resolve; });
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    try {
        await page.route(origin + '/**', async route => {
            const req = route.request(), url = new URL(req.url());
            if (url.pathname === '/') return route.fulfill({contentType:'text/html',body:'<html></html>'});
            if (req.method() === 'POST') {
                posts++;
                token = req.headers()['x-analysis-observer'];
                await original;
                return route.abort().catch(() => {});
            }
            polls.push(url);
            if (polls.length === 1) return route.fulfill({status:204});
            return route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({result:'ready'}),
                headers:{'X-Analysis-Operation-Id':'04474a8c-3188-4191-871e-c409ee4f0ff7','X-Analysis-Source-Commit':'b'.repeat(40)}});
        });
        await page.goto(origin);
        await installBrowserApiFixture(page,resources);
        await page.addScriptTag({path:path.join(resources,'static/js/api/analysis-adapter-api.js')});
        const result = await page.evaluate(async () => {
            const response = await window.AnalysisAdapterApi.request('/api/analyze-node?workspaceId=workspace',
                {method:'POST'}, {onPending:() => {}});
            return {status:response.status, text:await response.text()};
        });
        assert.deepEqual(result,{status:200,text:'{"result":"ready"}'});
        assert.equal(posts,1);
        assert.equal(polls.length,2);
        for (const url of polls) {
            assert.equal(url.pathname,'/api/analysis-adapters/observations/' + token);
            assert.equal(url.searchParams.get('awaitAdmission'),'true');
            assert.equal(url.searchParams.get('workspaceId'),'workspace');
        }
        assert.deepEqual(errors,[]);
    } finally {
        release();
        await page.close();
    }
});

for (const surface of ['node','leaf','editor-focus','source-focus']) {
    test('reopening the same ' + surface + ' action after reload uses only its original scoped observation', async () => {
        const page = await browser.newPage(), origin = 'https://taxonomy.fixture';
        const id = '04474a8c-3188-4191-871e-c409ee4f0ff7', source = 'b'.repeat(40);
        const messages = await applicationMessages('de');
        let token, release, submitted, wrongSource = false;
        const original = new Promise(resolve => { release = resolve; });
        const admission = new Promise(resolve => { submitted = resolve; });
        const calls = [];
        try {
            await page.route(origin + '/**', async route => {
                const request = route.request(), path = new URL(request.url()).pathname;
                if (path === '/') return route.fulfill({contentType:'text/html',body:'<html><body></body></html>'});
                calls.push([request.method(),path]);
                if (!path.startsWith('/api/analysis-adapters/')) {
                    token = request.headers()['x-analysis-observer']; submitted();
                    await original;
                    return route.abort().catch(() => {});
                }
                assert.equal(request.method(),'GET');
                assert.equal(path,wrongSource ? '/api/analysis-adapters/' + id : '/api/analysis-adapters/observations/' + token);
                await route.fulfill({status:200,headers:{'Content-Type':'application/json',
                    'X-Analysis-Operation-Id':id,'X-Analysis-Source-Commit':wrongSource ? 'c'.repeat(40) : source},body:JSON.stringify({native:'original result'})});
            });
            async function reopen() {
                await page.evaluate(messages => {
                    document.documentElement.lang = 'de';
                    window.TaxonomyI18n = {t:key=>messages[key] || key,resolveUrl:path=>path};
                },messages);
                await installBrowserApiFixture(page,resources);
                for (const file of ['analysis-adapter-api.js','architecture-editor-api.js','architecture-source-focus-api.js'])
                    await page.addScriptTag({path:path.join(resources,'static/js/api',file)});
                await page.evaluate(surface => {
                    const policy = {onPending:() => {}, isCurrent:() => true};
                    const scope = {repositoryId:'repo',workspaceScopeKey:'test',branch:'main',revision:1};
                    const payload = {sourceId:'CP',businessText:'private request must not enter sessionStorage'};
                    const call = surface === 'node' ? window.AnalysisApi.analyzeNode(payload,policy).then(r => r.json())
                        : surface === 'leaf' ? window.AnalysisApi.justifyLeaf(payload,policy).then(r => r.json())
                        : surface === 'editor-focus' ? window.ArchitectureEditorApi.suggest({...payload,context:scope},policy)
                        : window.ArchitectureSourceFocusApi.suggest({...payload,source:scope,useAi:true},policy);
                    call.then(result => { window.retainedNativeResult = result; }).catch(error => { window.nativeError = error.message; });
                },surface);
            }
            await page.goto(origin);
            await reopen();
            await admission;
            assert.ok(token);
            assert.doesNotMatch(await page.evaluate(() => JSON.stringify(sessionStorage)),/private request|businessText/);
            const beforeReload = calls.length;
            await page.reload();
            await reopen();
            await page.waitForFunction(() => window.retainedNativeResult?.native === 'original result',null,{timeout:5000});
            assert.deepEqual(calls.slice(beforeReload),[['GET','/api/analysis-adapters/observations/' + token]]);
            if (surface === 'leaf') {
                wrongSource = true;
                await page.reload();
                await reopen();
                await page.waitForFunction(() => typeof window.nativeError === 'string',null,{timeout:5000});
                assert.equal(await page.evaluate(() => window.nativeError),messages['analysis.adapter.stale']);
                assert.equal(await page.evaluate(() => window.retainedNativeResult),undefined);
                assert.deepEqual(calls.at(-1),['GET','/api/analysis-adapters/' + id]);
            }
        } finally {
            release();
            await page.close();
        }
    });
}

test('coverage dashboard pins the source and clears departed working-copy data', async () => {
    const page = await browser.newPage();
    try {
        await page.setContent('<base href="https://taxonomy.test/"><div id="coverageDashboardContent"></div><button id="coverageRecordBtn"></button>');
        await page.evaluate(() => {
            window.TaxonomyI18n = {t: key => key};
            window.TaxonomyUtils = {escapeHtml: value => String(value)};
            window.selection = {repositoryId:'repo-a', workspaceId:'A1', branch:'draft', commit:null};
            window.TaxonomyAppChrome = {getContext: () => ({architecture:window.selection})};
            window.TaxonomyArchitectureWorkspace = {ready:async()=>true};
            window.TaxonomyArchitectureWorkflow = {getScope:()=>window.selection};
            window._getCurrentScores = () => ({BP:98});
            window.prompt = () => 'REQ-001';
            window.alert = message => { window.lastAlert = message; };
            window.captured = [];
            window.__taxonomyFixtureFetch = async (input, options) => {
                const url = new URL(input, document.baseURI);
                window.captured.push([url.searchParams.get('repositoryId'), url.searchParams.get('workspaceId'),
                    url.searchParams.get('branch'), url.searchParams.get('commitId'), new Headers(options.headers).get('X-Taxonomy-Workspace-Id')]);
                if (window.captured.length === 3) {
                    await new Promise(resolve => { window.releaseCoverageRefresh = resolve; });
                }
                const stats = {totalNodes:2,coveredNodes:1,uncoveredNodes:1,coveragePercentage:50,totalRequirements:1,
                    avgRequirementsPerNode:1,topCovered:[{nodeCode:'only-' + window.selection.workspaceId,requirementCount:1}],gapCandidates:[]};
                return Response.json(stats, {headers:{'X-Taxonomy-Repository':window.selection.repositoryId,
                    'X-Taxonomy-Workspace-Id':window.selection.workspaceId, 'X-Taxonomy-Branch':window.selection.branch,
                    'X-Taxonomy-Commit':window.selection.commit || 'a'.repeat(40), 'X-Taxonomy-Source-State':'READY'}});
            };
        });
        await installBrowserApiFixture(page, resources);
        await page.addScriptTag({path:path.join(resources, 'static/js/relations/taxonomy-coverage.js')});
        await page.evaluate(() => document.dispatchEvent(new Event('DOMContentLoaded')));
        await page.evaluate(() => window.TaxonomyCoverage.loadCoverageDashboard());
        assert.match(await page.locator('#coverageDashboardContent').innerText(), /only-A1/);
        await page.locator('#coverageRecordBtn').click();
        await page.waitForFunction(() => typeof window.releaseCoverageRefresh === 'function');
        assert.equal(await page.locator('#coverageDashboardContent').innerText(), 'coverage.loading');
        await page.evaluate(() => window.releaseCoverageRefresh());
        await page.waitForFunction(() => document.getElementById('coverageDashboardContent').textContent.includes('only-A1'));
        await page.evaluate(() => document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed', {detail:{selectionChanged:false}})));
        assert.match(await page.locator('#coverageDashboardContent').innerText(), /only-A1/);
        await page.evaluate(() => {
            window.selection = {repositoryId:'repo-b', workspaceId:'B1', branch:'main', commit:'b'.repeat(40)};
            document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed', {detail:{selectionChanged:true}}));
        });
        assert.equal(await page.locator('#coverageDashboardContent').innerText(), '');
        assert.equal(await page.locator('#coverageRecordBtn').isDisabled(), true);
        await page.evaluate(() => window.TaxonomyCoverage.loadCoverageDashboard());
        assert.match(await page.locator('#coverageDashboardContent').innerText(), /only-B1/);
        assert.deepEqual(await page.evaluate(() => window.captured), [
            ['repo-a','A1','draft',null,'A1'], ['repo-a','A1','draft','a'.repeat(40),'A1'],
            ['repo-a','A1','draft',null,'A1'], ['repo-b','B1','main','b'.repeat(40),'B1']]);
    } finally {
        await page.close();
    }
});

test('relation browser pins the selected source and clears departed relations and actions', async () => {
    const page = await browser.newPage();
    try {
        await page.route('http://taxonomy.fixture/', route => route.fulfill({contentType:'text/html', body:
            '<details id="relationsBrowser" open><div id="relationsTableContainer"></div></details>'}));
        await page.goto('http://taxonomy.fixture/');
        await page.evaluate(() => {
            window.TaxonomyI18n = {t:key=>key};
            window.TaxonomyUtils = {escapeHtml:String};
            window.selection = {repositoryId:'repo-a', workspaceId:'A1', branch:'draft'};
            window.TaxonomyArchitectureWorkspace = {ready:async()=>true};
            window.TaxonomyArchitectureWorkflow = {getScope:()=>window.selection};
            window.requests = [];
            window.__taxonomyFixtureFetch = async (input, options) => {
                const url = new URL(input, document.baseURI);
                const source = ['repositoryId','workspaceId','branch'].map(k=>url.searchParams.get(k));
                window.requests.push([...source, new Headers(options.headers).get('X-Taxonomy-Workspace-Id')]);
                return Response.json([{id:1, sourceCode:'only-' + window.selection.workspaceId,
                    targetCode:'shared-endpoint', relationType:'SUPPORTS'}]);
            };
        });
        await installBrowserApiFixture(page, resources);
        await page.addScriptTag({path:path.join(resources, 'static/js/relations/taxonomy-relations.js')});
        await page.evaluate(() => window.TaxonomyRelations.loadRelations());
        assert.match(await page.locator('#relationsTableContainer').innerText(), /only-A1/);
        await page.evaluate(() => document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed', {detail:{selectionChanged:false}})));
        assert.equal(await page.locator('.relation-delete-btn').count(), 1);
        await page.evaluate(() => {
            window.selection = {repositoryId:'repo-b', workspaceId:'B1', branch:'main'};
            document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed', {detail:{selectionChanged:true}}));
        });
        assert.equal(await page.locator('#relationsTableContainer').innerText(), '');
        assert.equal(await page.locator('.relation-delete-btn').count(), 0);
        await page.evaluate(() => window.TaxonomyRelations.loadRelations());
        assert.match(await page.locator('#relationsTableContainer').innerText(), /only-B1/);
        assert.deepEqual(await page.evaluate(()=>window.requests), [['repo-a','A1','draft','A1'],['repo-b','B1','main','B1']]);
    } finally {
        await page.close();
    }
});

test('a relation command binds its preflight workspace and ETag and aborts a superseded selection', async () => {
    const page = await browser.newPage();
    try {
        await page.route('http://taxonomy.fixture/', route=>route.fulfill({contentType:'text/html', body:
            '<meta name="_csrf" content="fixture"><meta name="_csrf_header" content="X-CSRF-TOKEN">' +
            '<input id="newRelSource" value="A"><input id="newRelTarget" value="B"><input id="newRelType" value="SUPPORTS">' +
            '<button id="createRelationSubmit">Save</button><div id="createRelationError"></div>'}));
        await page.goto('http://taxonomy.fixture/');
        await page.evaluate(() => {
            window.selection = {repositoryId:'repo-a',workspaceId:'A1',branch:'draft'};
            window.TaxonomyArchitectureWorkspace = {ready:async()=>true};
            window.TaxonomyArchitectureWorkflow = {getScope:()=>window.selection};
            window.TaxonomyI18n = {t:key=>key};
            window.commandRequests = [];
            window.__taxonomyFixtureFetch = async (input, options) => {
                const url = new URL(input, document.baseURI), headers = new Headers(options.headers);
                if (options.method === 'PUT') {
                    window.commandRequests.push([url.searchParams.get('repositoryId'),url.searchParams.get('workspaceId'),
                        url.searchParams.get('branch'),headers.get('X-Taxonomy-Workspace-Id'),headers.get('If-Match')]);
                    return Response.json({},{headers:{ETag:'"' + 'b'.repeat(40) + '"'}});
                }
                if (window.switchDuringPreflight) window.selection = {repositoryId:'repo-b',workspaceId:'B1',branch:'main'};
                return Response.json([],{headers:{'X-Taxonomy-Repository':'repo-a','X-Taxonomy-Workspace-Id':'A1',
                    'X-Taxonomy-Branch':'draft',ETag:'"' + 'a'.repeat(40) + '"'}});
            };
        });
        await installBrowserApiFixture(page, resources);
        await page.addScriptTag({path:path.join(resources, 'static/js/relations/taxonomy-relations-git-commands.js')});
        await page.locator('#createRelationSubmit').click();
        await page.waitForFunction(()=>window.commandRequests.length || document.getElementById('createRelationError').textContent);
        assert.deepEqual(await page.evaluate(()=>window.commandRequests), [['repo-a','A1','draft','A1','"'+ 'a'.repeat(40)+'"']], await page.locator('#createRelationError').innerText());
        await page.evaluate(()=>{ window.switchDuringPreflight = true; });
        await page.locator('#createRelationSubmit').click();
        await page.waitForFunction(()=>document.getElementById('createRelationError').textContent.includes('superseded'));
        assert.equal(await page.evaluate(()=>window.commandRequests.length), 1);
    } finally {
        await page.close();
    }
});

test('projection rebuild keeps an admitted central repository and refreshes the newly selected central repository', async () => {
    const page = await browser.newPage();
    try {
        await page.route('http://taxonomy.fixture/', route=>route.fulfill({contentType:'text/html', body:
            '<meta name="_csrf" content="fixture"><meta name="_csrf_header" content="X-CSRF-TOKEN">' +
            '<details id="relationsBrowser" open><div id="relationsTableContainer"></div></details>'}));
        await page.goto('http://taxonomy.fixture/');
        await page.evaluate(() => {
            window.TaxonomyI18n = {t:key=>key};
            window.TaxonomyUtils = {escapeHtml:String};
            window.selection = {repositoryId:'central-a', workspaceId:'', branch:'release/a'};
            window.TaxonomyArchitectureWorkspace = {ready:async()=>true};
            window.TaxonomyArchitectureWorkflow = {getScope:()=>window.selection};
            window.events = [];
            const head = 'c'.repeat(40);
            window.__taxonomyFixtureFetch = async (input, options) => {
                const url = new URL(input, document.baseURI), headers = new Headers(options.headers);
                const repository = url.searchParams.get('repositoryId'), branch = url.searchParams.get('branch');
                const action = url.pathname.split('/').pop();
                window.events.push([action, repository, branch, url.searchParams.get('workspaceId'),
                    headers.get('X-Taxonomy-Workspace-Id'), headers.get('If-Match')]);
                if (action === 'relations') {
                    if (repository === 'central-b') return Response.json([{id:2, sourceCode:'only-central-b',
                        targetCode:'endpoint', relationType:'SUPPORTS'}]);
                    return new Response(null, {status:409, headers:{'X-Taxonomy-Relation-Projection-State':'NOT_BUILT'}});
                }
                const status = {operationStatus:action === 'rebuild' ? 'REBUILT' : 'INSPECTED',
                    readinessState:action === 'rebuild' ? 'READY' : 'NOT_BUILT', currentHeadCommit:head,
                    repositoryId:repository, workspaceId:null, branch:branch};
                if (action === 'readiness' && window.events.filter(row=>row[0] === 'readiness').length === 2) {
                    await new Promise(resolve=>{window.releaseReadiness=resolve;});
                }
                return Response.json(status, {headers:{ETag:'"' + head + '"'}});
            };
        });
        await installBrowserApiFixture(page, resources);
        await page.addScriptTag({path:path.join(resources, 'static/js/relations/taxonomy-relations.js')});
        await page.evaluate(()=>window.TaxonomyRelations.loadRelations());
        await page.getByRole('button', {name:'relations.projection.rebuild', exact:true}).click();
        await page.waitForFunction(()=>typeof window.releaseReadiness === 'function');
        await page.evaluate(()=>{
            window.selection = {repositoryId:'central-b', workspaceId:'', branch:'release/b'};
            document.dispatchEvent(new CustomEvent('taxonomy:repository-context-changed',{detail:{selectionChanged:true}}));
            window.releaseReadiness();
        });
        await page.waitForFunction(()=>document.getElementById('relationsTableContainer').textContent.includes('only-central-b'));
        const rows = await page.evaluate(()=>window.events);
        assert.deepEqual(rows.map(row=>row.slice(0,5)), [
            ['relations','central-a','release/a','',''], ['readiness','central-a','release/a','',''],
            ['readiness','central-a','release/a','',''], ['rebuild','central-a','release/a','',''],
            ['relations','central-b','release/b','','']]);
        assert.equal(rows[3][5], '"' + 'c'.repeat(40) + '"');
    } finally {
        await page.close();
    }
});

// Component transport fixture. Names and hierarchy are taken from the bilingual 25AUG2025
// workbook; these scores exercise presentation and are not measurements of a provider.
const recordsCandidates = [
    ['CR','CR',null,'Core Services','Kerndienste',null],
    ['CR','CR-1000','CR','Core Services','Kerndienste',null],
    ['CR','CR-1011','CR-1000','Business Support Services','Dienste zur Geschäftsunterstützung',null],
    ['CR','CR-1038','CR-1011','Information Management Services','Dienste zum Informationsmanagement',null],
    ['CR','CR-1198','CR-1038','Records Management Services','Dienste zur Schriftgutverwaltung',76],
    ['UA','UA',null,'User Applications','Benutzeranwendungen',null],
    ['UA','UA-1000','UA','User Applications','Benutzeranwendungen',null],
    ['UA','UA-1273','UA-1000','Information Management Applications','Anwendungen für Informationsmanagement',null],
    ['UA','UA-1237','UA-1273','Formal Records Management Applications','Anwendungen für formelle Schriftgutverwaltung',72]
].map(([taxonomyRoot,code,parentCode,nameEn,nameDe,score]) => ({taxonomyRoot,code,parentCode,nameEn,nameDe,score,
    analysisRole:'CATEGORY',architectureCandidate:score != null}));

for (const locale of ['en','de']) for (const [width, wide] of [[390,false],[1180,false],[390,true]]) {
    test(`progressive architecture keeps its component positions and focus in ${locale} at ${width}px${wide ? ' with wide text' : ''}`, async () => {
        const page = await browser.newPage({viewport:{width,height:850}});
        const errors = []; page.on('pageerror', error => errors.push(error.message));
        try {
            await page.route('http://progressive.fixture/taxonomy/', route => route.fulfill({
                contentType:'text/html', body:'<!doctype html><html></html>'}));
            await page.goto('http://progressive.fixture/taxonomy/');
            const template = await readFile(path.join(resources,'templates/index.html'),'utf8');
            const preview = template.slice(template.indexOf('<details id="analysisPreview"'), template.indexOf('</details><!-- /analysisPreview -->') + '</details>'.length);
            await page.setContent(`<html lang="${locale}"><body><main class="container-fluid p-3">
                <div class="card"><div class="card-body"><textarea id="businessText" class="form-control mb-3"></textarea>
                ${preview}<select id="providerSelect" hidden><option value="CUSTOM_OPENAI">Custom provider</option></select>
                <button id="analyzeBtn" hidden></button></div></div></main></body></html>`);
            const bootstrap = process.env.BOOTSTRAP_CSS ? await readFile(process.env.BOOTSTRAP_CSS,'utf8')
                : execFileSync('unzip',['-p',path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(),'.m2/repository'),
                    'org/webjars/npm/bootstrap/5.3.9/bootstrap-5.3.9.jar'),
                    'META-INF/resources/webjars/bootstrap/5.3.9/dist/css/bootstrap.min.css'],{encoding:'utf8'});
            await page.addStyleTag({content:bootstrap});
            await page.addStyleTag({path:path.join(resources,'static/css/taxonomy.css')});
            // Exercise a wrapped provisional score on any CI font stack, retaining the normal cases.
            if (wide) await page.addStyleTag({content:'.analysis-preview-assessed { letter-spacing: .12em; }'});
            await page.evaluate(({messages, nodes}) => {
                const scope = {repositoryId:'catalogue',workspaceId:'private',branch:'draft'};
                window.TaxonomyI18n = {t:(key,...args) => (messages[key] || key).replace(/\{(\d+)\}/g,(_,i) => args[i])};
                for (const el of document.querySelectorAll('[th\\:text]')) {
                    const key = el.getAttribute('th:text').slice(2,-1); el.textContent = TaxonomyI18n.t(key);
                }
                window.TaxonomyAnalysisScope = {read:() => ({taxonomyRoots:['CR','UA'],mode:'FULL'})};
                window.TaxonomyArchitectureWorkflow = {getScope:() => scope};
                window.TaxonomyArchitectureWorkspace = {ready:async () => true,open:async (kind) => { window.opened = kind; return true; }};
                window.TaxonomyArchitectureLifecycle = {ready:async () => ({}),selectedAnalysisModel:() => ({expectedSemanticRevision:3})};
                window.TaxonomyAnalysisSession = {state:() => ({workspaceId:'private',ready:true})};
                window.TaxonomyRoleSurface = {ready:Promise.resolve(),getContext:() => ({analysisExecutionAllowed:true})};
                window.AnalysisApi = {preparePreview:async () => {},preview:async () => ({method:'CATALOGUE_HYBRID',
                    catalogueRevision:'fixture-catalogue', semanticRevision:3, nodes, associations:[],
                    relationships:[{sourceCode:'UA-1237',targetCode:'CR-1198',relationType:'USES',
                        provenance:'Fixture checkpoint',status:'proposed',bidirectional:false}]})};
                window.TaxonomyReferenceApi = {aiStatus:async () => ({ok:true,json:async () => ({
                    available:true,availableProviders:['CUSTOM_OPENAI'],connectionStatus:'REACHABLE'})})};
                window.TaxonomyAnalysisRecovery = {startPlan:() => ({kind:'NEW'}), startManagedAnalysis(job) {
                    window.TaxonomyState = {currentArchView:{includedElements:[]}};
                    window.refinement = job; job.bind('fixture-run',() => {}); return new Promise(() => {});
                }};
                document.getElementById('analysisPreview').hidden = false;
            },{messages:await applicationMessages(locale),nodes:recordsCandidates});
            await loadPreview(page);
            const input = page.locator('#businessText');
            await input.fill(locale === 'de' ? 'Wir brauchen eine Anwendung zur Schriftgutverwaltung.' : 'We need an application for formal records management.');
            await page.locator('#analysisPreview > summary').click();
            const cards = page.locator('#analysisPreviewComponents li');
            await cards.first().waitFor();
            assert.equal(await cards.count(),2);
            assert.doesNotMatch(await cards.first().ariaSnapshot(), /99[.,]9|Vorläufig|Provisional/);
            assert.equal(await page.evaluate(() => Boolean(window.refinement)),false);
            await page.locator('#analysisPreviewEvidence > summary').click();
            const relationship = page.locator('#analysisPreviewRelationships li').first();
            assert.match(await relationship.innerText(), locale === 'de' ? /nutzt →/ : /uses →/);
            assert.match(await relationship.innerText(), /Fixture checkpoint/);
            assert.match(await relationship.innerText(), locale === 'de' ? /vorgeschlagen/ : /proposed/);
            const offsets = () => cards.evaluateAll(items => items.map(el => {
                const bounds = el.getBoundingClientRect(); return [bounds.left, bounds.top + window.scrollY];
            }));
            const initial = await offsets();
            const auto = page.locator('#analysisPreviewAutoRefine');
            assert.equal(await auto.isChecked(),false);
            if (locale === 'en' && width === 390) {
                await auto.check();
                assert.equal(await page.evaluate(() => Boolean(window.refinement)),false);
                await page.waitForFunction(() => Boolean(window.refinement));
            } else {
                await page.locator('#analysisPreviewRefine').click();
            }
            assert.deepEqual(await offsets(),initial);
            await page.locator('#analysisPreviewComponents').focus();
            await page.evaluate(() => {
                refinement.present('fixture-run',{scores:{'CR-1198':65},status:'IN_PROGRESS',
                    details:{'CR-1198':{kind:'HIERARCHICAL_RELEVANCE',parentCode:'CR-1038',effectiveRelevance:65}}});
            });
            assert.match(await cards.first().innerText(),/65\/100/);
            assert.equal(await page.evaluate(() => document.activeElement.id),'analysisPreviewComponents');
            if (wide) {
                const lines = await cards.first().locator('.analysis-preview-assessed').evaluate(box => {
                    const range = document.createRange();
                    range.selectNodeContents(box.firstElementChild || box);
                    return new Set([...range.getClientRects()].map(rect => rect.top)).size;
                });
                assert.ok(lines > 1, 'The fixture must exercise actual text wrapping');
            }
            assert.deepEqual(await offsets(),initial);
            assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth),true);
            // No D3 in this fixture. A keyboard reader can inspect the same evidence in both text views.
            const reasons = relationship.locator('summary');
            assert.equal(await reasons.count(), 1);
            await reasons.focus();
            await page.keyboard.press('Enter');
            await expect(relationship).toContainText(locale === 'de' ? 'keine fachliche Begründung' : 'No rationale');
            const publish = status => page.evaluate(status => {
                const interim = status === 'IN_PROGRESS';
                const finding = {type:'USES',direction:'OUTGOING',target:{id:'CR-1198'},
                    contribution:{source:{id:'UA-1237'},text:'records documents'},
                    evidence:{targetId:'CR-1198',outcome:'VERIFIED',quote:'Quote <em>literal</em>',
                        rationale:interim ? 'Pending review' : 'Retain the original',condition:'When archived'}};
                refinement.present('fixture-run',{status,architecture:true,relationSearchReport:{
                    policy:'candidate-review-v1',sources:[{node:{id:'CR-1198'},contributions:[{text:'retains documents'}]},
                        {node:{id:'UA-1237'},question:'Which document formats are required?',contributions:[]}],
                    result:{edges:interim ? [finding,{...finding,direction:'INCOMING'}] : [finding]}}});
            },status);
            const links = page.locator('#analysisPreviewRelationships > ul > li');
            await publish('IN_PROGRESS');
            assert.equal(await links.count(), 2);
            assert.match(await links.last().innerText(),/CR-1198.*→.*UA-1237/);
            assert.match(await relationship.innerText(),/Pending review/);
            assert.match(await relationship.innerText(),locale === 'de' ? /Vorläufiges Analyseergebnis/ : /Preliminary analysis result/);
            assert.ok(await reasons.evaluate(el => document.activeElement === el));
            await publish('PARTIAL');
            assert.equal(await links.count(), 1);
            assert.ok(await reasons.evaluate(el => document.activeElement === el && el.parentElement.open));
            assert.match(await relationship.innerText(),/Retain the original/);
            assert.doesNotMatch(await relationship.innerText(),/Pending review/);
            assert.match(await relationship.innerText(),/Quote <em>literal<\/em>/);
            assert.equal(await relationship.locator('em').count(),0);
            assert.match(await relationship.innerText(),/When archived/);
            assert.match(await relationship.innerText(),/Fixture checkpoint/);
            assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
            assert.equal(await page.locator('#analysisPreviewArchitectureLink').isVisible(),true);
            assert.match(await cards.first().innerText(), locale === 'de' ? /Beitrag gestützt/ : /Contribution supported/);
            assert.match(await cards.last().innerText(), locale === 'de' ? /Prüffrage offen/ : /Review question open/);
            assert.doesNotMatch(await cards.first().innerText(),/65\/100/);
            const summary = await page.locator('#analysisPreviewRefinement').innerText();
            assert.match(summary, locale === 'de' ? /2 angezeigte Treffer geprüft/ : /2 displayed matches reviewed/);
            assert.match(summary, locale === 'de' ? /Bestätigte Beziehungen \(1\)/ : /Verified relationships \(1\)/);
            assert.deepEqual(await offsets(),initial);
            if (process.env.TAXONOMY_UI_OUTPUT_ROOT) {
                const directory = path.join(process.env.TAXONOMY_UI_OUTPUT_ROOT,'progressive-analysis');
                await mkdir(directory,{recursive:true});
                await page.screenshot({path:path.join(directory,`components-${locale}-${width}${wide ? '-wide' : ''}.png`),fullPage:true});
            }
            await page.locator('#analysisPreviewTreeButton').click();
            assert.ok(await page.locator('#analysisPreviewTree').isVisible());
            assert.match(await relationship.innerText(), /Retain the original/);
            await page.locator('#analysisPreviewLayersButton').click();
            assert.ok(await reasons.evaluate(el => el.parentElement.open));
            await page.locator('#analysisPreviewArchitectureLink').click();
            assert.equal(await page.evaluate(() => window.opened),'analysis');
            await input.fill('Changed requirement');
            assert.doesNotMatch(await page.locator('#analysisPreviewRelationships').textContent(), /Retain the original|When archived/);
            assert.doesNotMatch(await reasons.getAttribute('title') || '', /Retain the original/);
            assert.deepEqual(errors,[]);
        } finally { await page.close(); }
    });
}

test('relationship disclosures retain keyboard focus across reordered reviews and changed citations', async () => {
    const page = await fixture();
    try {
        await loadViewScripts(page, resources, ['shared/catalogue-publications.js', 'shared/relationship-evidence.js']);
        await page.evaluate(() => {
            const region = document.createElement('div');
            region.id = 'connections';
            document.body.append(region);
            const view = TaxonomyRelationshipEvidence.disclosures(region, {
                translate:TaxonomyI18n.t, label:node => node.code, include:() => true
            });
            const nodes = ['A','B','C'].map(code => ({code}));
            window.showLinks = (order, rationale, publication = true) => view.present({nodes, sourceKey:'snapshot',
                includedRelationships:order.map(targetCode => ({id:targetCode, sourceCode:'A',targetCode,relationType:'USES',
                    previewEvidence:[{kind:'REVIEWED',rationale}, {kind:'PREPARED', publications:publication
                        ? [{title:'Reference ' + targetCode, locator:'§1', url:'https://example.org/' + targetCode}] : []}]}))});
            showLinks(['B','C'], 'First');
        });
        const summary = page.locator('#connections summary').last();
        await summary.focus();
        await page.keyboard.press('Enter');
        const link = page.getByRole('link', {name:/Reference C/});
        await expect(link).toBeVisible();
        await page.evaluate(() => showLinks(['C','B'], 'Second'));
        await expect(summary).toBeFocused();
        await link.focus();
        await page.evaluate(() => showLinks(['B','C'], 'Second'));
        await expect(link).toBeFocused();
        await page.evaluate(() => showLinks(['C','B'], 'Revised'));
        await expect(link).toBeFocused();
        await page.evaluate(() => showLinks(['C','B'], 'Final', false));
        await expect(summary).toBeFocused();
        await expect(page.locator('#connections')).toContainText('Final');
    } finally { await finish(page); }
});

test('the capturing manual score dialog invalidates a running refinement before committing the confirmed value', async () => {
    const page = await browser.newPage();
    try {
        await page.setContent('<html lang="en"><body><div role="treeitem" data-code="CP">'
            + '<button class="tax-manual-btn">Edit score</button></div><p id="a11yStatus"></p></body></html>');
        await page.evaluate(() => {
            window.TaxonomyState = {currentScores:{CP:66}, currentReasons:{CP:'Streamed'}};
            window.signals = [];
            document.addEventListener('taxonomy:analysis-manual-edit', () => {
                signals.push({score:TaxonomyState.currentScores.CP,reason:TaxonomyState.currentReasons.CP});
            });
            document.querySelector('.tax-manual-btn').onclick = () => signals.push('target handler reached');
        });
        await page.addScriptTag({path:path.join(resources,'static/js/shared/taxonomy-utils.js')});
        const edit = page.getByRole('button',{name:'Edit score'});
        await edit.click();
        await page.getByRole('button',{name:'Cancel'}).click();
        assert.deepEqual(await page.evaluate(() => signals),[]);
        await edit.click();
        await page.getByRole('spinbutton').fill('110');
        await page.getByRole('button',{name:'Apply'}).click();
        assert.equal(await page.getByRole('alert').isVisible(),true);
        assert.deepEqual(await page.evaluate(() => signals),[]);
        await page.getByRole('spinbutton').fill('92');
        await page.getByRole('button',{name:'Apply'}).click();
        await page.waitForFunction(() => TaxonomyState.currentScores.CP === 92);
        assert.deepEqual(await page.evaluate(() => signals),[{score:66,reason:'Streamed'}]);
        assert.equal(await page.evaluate(() => TaxonomyState.currentReasons.CP),'Set manually by the user');
        assert.equal(await page.locator('#a11yStatus').innerText(),'CP: 92%');
    } finally { await page.close(); }
});

for (const locale of ['en','de']) for (const width of [390,1180]) {
    test(`prepared catalogue evidence and bounded preparation remain usable in ${locale} at ${width}px`, async () => {
        const page = await browser.newPage({viewport:{width,height:900}});
        const errors=[]; page.on('pageerror',error=>errors.push(error.message));
        const downloadPath = '/api/admin/catalogue-relations/preparations/release/decisions';
        const table = 'sourceCode\ttargetCode\n';
        const server = createServer((request, response) => {
            if (request.url === downloadPath) {
                response.writeHead(200, {'Content-Type':'text/tab-separated-values', 'Content-Disposition':'attachment; filename=editorial-review.tsv'});
                response.end(table);
            } else {
                response.writeHead(200, {'Content-Type':'text/html'});
                response.end('<!doctype html><html></html>');
            }
        });
        try {
            await new Promise((resolve, reject) => server.once('error', reject).listen(0, '127.0.0.1', resolve));
            await page.goto(`http://127.0.0.1:${server.address().port}/`);
            const template=await readFile(path.join(resources,'templates/index.html'),'utf8');
            const preview=template.slice(template.indexOf('<details id="analysisPreview"'), template.indexOf('</details><!-- /analysisPreview -->') + '</details>'.length);
            const begin=template.indexOf('<details id="cataloguePreparationPanel"');
            const admin=template.slice(begin,template.indexOf('<!-- Health Overview Dashboard -->',begin));
            await page.setContent(`<html lang="${locale}"><body><main class="container-fluid p-3">
                <div class="card mb-3"><div class="card-body"><textarea id="businessText" class="form-control mb-3"></textarea>${preview}</div></div>
                ${admin}<select id="providerSelect" hidden><option value="CUSTOM_OPENAI">Local vLLM</option></select></main></body></html>`);
            const bootstrap=execFileSync('unzip',['-p',path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(),'.m2/repository'),
                'org/webjars/npm/bootstrap/5.3.9/bootstrap-5.3.9.jar'),'META-INF/resources/webjars/bootstrap/5.3.9/dist/css/bootstrap.min.css'],{encoding:'utf8'});
            await page.addStyleTag({content:bootstrap});
            await page.addStyleTag({path:path.join(resources,'static/css/taxonomy.css')});
            await page.evaluate(({messages,locale,bundled})=>{
                window.TaxonomyI18n={t:(key,...args)=>(messages[key]||key).replace(/\{(\d+)\}/g,(_,i)=>args[i])};
                for(const el of document.querySelectorAll('[th\\:text]')) el.textContent=TaxonomyI18n.t(el.getAttribute('th:text').slice(2,-1));
                const account={administrator:true,architectureMutationAllowed:true,analysisExecutionAllowed:true};
                window.TaxonomyRoleSurface={ready:Promise.resolve(),getContext:()=>account};
                window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:['UA','CR'],mode:'FULL'})};
                window.TaxonomyArchitectureWorkflow={getScope:()=>({repositoryId:'catalogue',workspaceId:'private',branch:'draft'})};
                window.TaxonomyArchitectureWorkspace={ready:async()=>true};
                window.TaxonomyArchitectureLifecycle={ready:async()=>({}),selectedAnalysisModel:()=>({expectedSemanticRevision:3})};
                document.body.dataset.bundledEditorialSource='fixture-editorial-model';
                const hypothesis={id:'prepared-identity',modelFingerprint:bundled?'fixture-editorial-model':'local-model',preparationId:'preparation-1',catalogueRevision:'catalogue-1',
                    sourceCode:'UA-1219',targetCode:'CR-1006',relationType:'USES',
                    publications:[{title:'Reference handbook',edition:'2025',locator:'§ 3, p. 6',url:'https://example.org/handbook'}],
                    rationale:locale==='de'?'Die Anwendung nennt die Authentisierung beim Austausch von Behandlungsakten.':'The application describes authentication when exchanging treatment records.',
                    conditions:[locale==='de'?'Bei einem Austausch über Organisationsgrenzen hinweg':'When exchanging records across organizational boundaries'],
                    evidence:[{code:'UA-1219',field:'descriptionEn',quote:'addresses authentication, authorization, integrity and confidentiality.'},
                        {code:'CR-1006',field:'descriptionEn',quote:'verify that a claimed identity is genuine and based on valid credentials'}]};
                if(bundled) {
                    hypothesis.rationale='Die Anwendung verlangt Authentisierung.';
                    hypothesis.conditions=['Austausch zwischen Organisationen'];
                    hypothesis.english={rationale:'The application requires authentication.',conditions:['Exchange between organizations']};
                }
                window.AnalysisApi={preparePreview:async()=>{},preview:async()=>({method:'CATALOGUE_HYBRID',catalogueRevision:'catalogue-1',semanticRevision:3,
                    nodes:[{code:'UA',taxonomyRoot:'UA',parentCode:null,nameEn:'Applications',nameDe:'Anwendungen',score:null,architectureCandidate:false},
                        {code:'UA-1219',taxonomyRoot:'UA',parentCode:'UA',nameEn:'Electronic Treatment Records Applications',nameDe:'Anwendungen für elektronische Behandlungsakten',
                            score:89,architectureCandidate:true,retrievalProvenance:'DIRECT'},
                        {code:'CR',taxonomyRoot:'CR',parentCode:null,nameEn:'Services',nameDe:'Dienste',score:null,architectureCandidate:false},
                        {code:'CR-1006',taxonomyRoot:'CR',parentCode:'CR',nameEn:'Authentication Services',nameDe:'Authentisierungsdienste',
                            score:null,architectureCandidate:true,retrievalProvenance:'PREPARED_RELATION'}],associations:[],relationships:[],
                    preparedFocus:{preparationId:'preparation-1',catalogueRevision:'catalogue-1',complete:false,hypotheses:[hypothesis]}})};
                window.preparedImports=0;window.releasePreparedImport=null;
                window.TaxonomyProposalsApi={fromPrepared:async()=>{window.preparedImports++;return new Promise(resolve=>{window.releasePreparedImport=()=>resolve({ok:true,json:async()=>({id:12})});});}};
                const releaseReady = new Promise(resolve => { window.showReleaseCoverage = resolve; });
                window.preparationRequests=0;
                const state=()=>({id:'preparation-1',catalogueRevision:'catalogue-1',providerId:'CUSTOM_OPENAI',status:'READY',totalPairs:20,
                    completedPairs:2+window.preparationRequests*2,reusedPairs:0,logicalRequests:1+window.preparationRequests,
                    outcomeCounts:{SUPPORTED:1+window.preparationRequests,SOURCE_CONFLICT:1+window.preparationRequests}});
                const response=()=>({ok:true,status:200,json:async()=>state()});
                window.TaxonomyCatalogueRelationsApi={release:async()=>{ await releaseReady; return {ok:true,status:200,json:async()=>({
                    catalogueNodes:2564,nodesWithSourceReference:801,businessProcesses:408,processesWithSourceReference:383,
                    processesWithPublicationEvidence:7,publishedRelations:370,relationsWithPublicationEvidence:12,nispMatches:128,fitSm:{processes:14,statements:86,mappedStatements:40,openStatements:46,partiallyMappedStatements:12}})}; },latest:async()=>response(),read:async()=>response(),create:async()=>response(),
                    advance:async()=>{window.preparationRequests++;return response();},
                    outcomes:async()=>({ok:true,json:async()=>[{sourceCode:'IP-1527',targetCode:'BP-1709',outcome:'SOURCE_CONFLICT',
                        rationale:locale==='de'?'Der Titel beschreibt medizinische Evakuierungsmittel, die Beschreibung eine ISR-Bodenstation.':'The title describes medical evacuation assets, but the description refers to an ISR ground station.',
                        conditions:[],evidence:[{code:'IP-1527',field:'descriptionEn',quote:'the current operational status of a sensor ground station'}]}]})};
                document.getElementById('analysisPreview').hidden=false;
                document.getElementById('cataloguePreparationPanel').hidden=false;
            },{messages:await applicationMessages(locale),locale,bundled:width===1180});
            await page.addScriptTag({path:path.join(resources,'static/js/shared/catalogue-publications.js')});
            await page.addScriptTag({path:path.join(resources,'static/js/shared/content-language.js')});
            await loadPreview(page);
            await page.addScriptTag({path:path.join(resources,'static/js/core/catalogue-relation-preparation.js')});
            await page.locator('#businessText').fill(locale==='de'?'Elektronische Behandlungsakten organisationsübergreifend austauschen.':'Exchange electronic treatment records across organizations.');
            await page.locator('#analysisPreview > summary').click();
            await page.locator('#analysisPreviewComponents li').first().waitFor();
            assert.equal(await page.locator('#analysisPreviewComponents li').count(),2);
            const graphCard=page.locator('#analysisPreviewComponents li[data-code="CR-1006"]');
            assert.match(await graphCard.innerText(),locale==='de'?/ohne lokalen Trefferwert/:/no local match score/);
            await page.locator('#analysisPreviewEvidence > summary').click();
            await page.locator('#analysisPreviewPreparedRelationships details summary').click();
            const messages=await applicationMessages(locale);
            const evidencePanel=page.locator('#analysisPreviewPreparedRelationships');
            const sourceKey=width===1180?'analysis.preview.bundledSource':'analysis.preview.localSource';
            if(width===1180) {
                assert.equal(await evidencePanel.getByText(locale==='de'?'Die Anwendung verlangt Authentisierung.':'The application requires authentication.',{exact:true}).isVisible(),true);
                assert.equal(await evidencePanel.getByText(locale==='de'?'Austausch zwischen Organisationen':'Exchange between organizations',{exact:true}).isVisible(),true);
            }
            assert.equal(await page.locator('#analysisPreviewPreparedRelationships').getByText(messages[sourceKey],{exact:true}).isVisible(),true);
            assert.equal(await page.locator('#analysisPreviewPreparedRelationships blockquote').count(),2);
            await page.locator('#analysisPreviewPreparedRelationships button').click();
            await page.waitForFunction(()=>window.preparedImports===1);
            assert.equal(await page.locator('#analysisPreviewPreparedRelationships a[href="https://example.org/handbook"]').count(), 1);
            await page.locator('#analysisPreviewQuestion').selectOption('conditions');
            await page.locator('#analysisPreviewPreparedRelationships details summary').click();
            assert.equal(await page.locator('#analysisPreviewPreparedRelationships button').isDisabled(),true,
                'Changing perspective must retain an in-flight import and prevent a second POST');
            await page.evaluate(()=>window.releasePreparedImport());
            await page.locator('#analysisPreviewPreparedRelationships [role=status]').filter({hasText:locale==='de'?/noch nicht.*angenommen/:/not been accepted/}).waitFor();
            assert.match(await page.locator('#analysisPreviewPreparedRelationships').innerText(),locale==='de'?/noch nicht.*angenommen/:/not been accepted/);
            await page.locator('#analysisPreviewQuestion').selectOption('overview');
            await page.locator('#analysisPreviewPreparedRelationships details summary').click();
            assert.equal(await page.locator('#analysisPreviewPreparedRelationships button').isDisabled(),true,
                'A completed import remains completed when the perspective changes');
            assert.match(await page.locator('#analysisPreviewPreparedRelationships').innerText(),locale==='de'?/noch nicht.*angenommen/:/not been accepted/);
            assert.equal(await page.evaluate(()=>window.preparedImports),1);
            assert.equal(await page.evaluate(()=>preparationRequests),0,'Preview and import do not start catalogue generation');
            await page.locator('#cataloguePreparationPanel > summary').click();
            const reviewLink = page.locator('#cataloguePreparationReviewIndex');
            await expect(reviewLink).toBeHidden();
            await page.evaluate(() => window.showReleaseCoverage());
            await expect(page.locator('#cataloguePreparationReleaseProcesses')).toContainText('408');
            await expect(page.locator('#cataloguePreparationReleaseRelations')).toContainText('128');
            await expect(page.locator('#cataloguePreparationReleaseIndex')).toBeVisible();
            await expect(reviewLink).toBeVisible();
            await expect(page.locator('#cataloguePreparationFitSmSummary')).toContainText(locale === 'de' ? '12 teilweise' : '12 partial');
            // In the running app Thymeleaf resolves this same context-relative download URL.
            const route = await reviewLink.getAttribute('th:href');
            assert.equal(route, `@{${downloadPath}}`);
            await reviewLink.evaluate((el, url) => { el.href = url; }, route.slice(2, -1));
            await expect(reviewLink).toHaveAccessibleName(messages['catalogue.preparation.reviewIndex']);
            const download = page.waitForEvent('download');
            await reviewLink.click();
            const downloaded = await download;
            assert.equal(downloaded.suggestedFilename(), 'editorial-review.tsv');
            assert.equal(await readFile(await downloaded.path(), 'utf8'), table);
            assert.equal(await reviewLink.evaluate(el => {
                const rect=el.getBoundingClientRect();return rect.left>=0 && rect.right<=innerWidth;
            }),true);
            await expect(page.locator('#cataloguePreparationReassess')).not.toBeChecked();
            await page.locator('#cataloguePreparationBudget').fill('1');
            await page.locator('#cataloguePreparationStart').click();
            await page.waitForFunction(()=>window.preparationRequests===1 && !document.getElementById('cataloguePreparationResume').disabled);
            assert.match(await page.locator('#cataloguePreparationStatus').innerText(),locale==='de'?/Aufrufbudget erreicht/:/Request budget reached/);
            await page.locator('#cataloguePreparationFindings > summary').click();
            await page.locator('#cataloguePreparationFindingsResults details summary').click();
            assert.match(await page.locator('#cataloguePreparationFindingsResults').innerText(),/IP-1527/);
            assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
            assert.deepEqual(errors,[]);
            if(process.env.TAXONOMY_UI_OUTPUT_ROOT) {
                const directory=path.join(process.env.TAXONOMY_UI_OUTPUT_ROOT,'prepared-catalogue');await mkdir(directory,{recursive:true});
                await page.screenshot({path:path.join(directory,`prepared-${locale}-${width}.png`),fullPage:true});
            }
        } finally {await page.close(); await new Promise(resolve => server.close(resolve));}
    });
}

for (const locale of ['en','de']) for (const width of [390,781,1180]) {
    test(`live decision preview follows committed typing in ${locale} at ${width}px`, async () => {
        const page=await browser.newPage({viewport:{width,height:900}}),errors=[];
        page.on('pageerror',error=>errors.push(error.message));
        try {
            await page.route('http://live-preview.fixture/**',route=>route.fulfill({contentType:'text/html',body:'<!doctype html><html></html>'}));
            await page.goto('http://live-preview.fixture/taxonomy/?lang='+locale);
            const template=await readFile(path.join(resources,'templates/index.html'),'utf8');
            const begin=template.indexOf('<div id="analysisLiveWorkspace">');
            const markup=template.slice(begin,template.indexOf('</div><!-- /analysisLiveWorkspace -->',begin)+'</div>'.length);
            await page.setContent(`<html lang="${locale}"><body><main class="container-fluid p-3"><div class="row g-3">
                <div id="leftPanel" class="col-lg-7"><div id="analysisPreviewHost" hidden></div><p>Taxonomy browser</p></div>
                <div id="rightPanel" class="col-lg-5"><section id="tab-analyze">${markup}</section></div>
                </div></main></body></html>`);
            const bootstrap=execFileSync('unzip',['-p',path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(),'.m2/repository'),
                'org/webjars/npm/bootstrap/5.3.9/bootstrap-5.3.9.jar'),'META-INF/resources/webjars/bootstrap/5.3.9/dist/css/bootstrap.min.css'],{encoding:'utf8'});
            await page.addStyleTag({content:bootstrap});await page.addStyleTag({path:path.join(resources,'static/css/taxonomy.css')});
            for(const css of ['shared/architecture-diagram.css','taxonomy-impact-map.css'])
                await page.addStyleTag({path:path.join(resources,'static/css',css)});
            await loadD3(page);
            await loadViewScripts(page, resources, graphScripts);
            await page.evaluate(({messages})=>{
                window.TaxonomyI18n={t:(key,...args)=>(messages[key]||key).replace(/\{(\d+)\}/g,(_,i)=>args[i]),
                    resolveUrl:value=>'/taxonomy'+value,getLocale:()=>document.documentElement.lang};
                window.previewEntity={project:{id:42},requirement:{id:7}};
                window.TaxonomyAppChrome={getContext:()=>window.previewEntity};
                for(const el of document.querySelectorAll('[th\\:text]'))el.textContent=TaxonomyI18n.t(el.getAttribute('th:text').slice(2,-1));
                window.TaxonomyRoleSurface={ready:Promise.resolve(),getContext:()=>({username:'writer',analysisExecutionAllowed:true,architectureMutationAllowed:false})};
                window.TaxonomyAnalysisScope={read:()=>({taxonomyRoots:['UA','CR'],mode:'FULL'})};
                window.TaxonomyArchitectureWorkflow={getScope:()=>({repositoryId:'catalogue',workspaceId:'private',branch:'draft'}),
                    scopeUrl:value=>{const url=new URL(value,location.href);url.searchParams.set('repositoryId','catalogue');url.searchParams.set('workspaceId','private');url.searchParams.set('branch','draft');return url.href;}};
                window.TaxonomyArchitectureWorkspace={ready:async()=>true};
                window.TaxonomyArchitectureLifecycle={ready:async()=>({}),selectedAnalysisModel:()=>({expectedSemanticRevision:3})};
                window.previewCalls=[];window.generativeCalls=0;window.holdPreview=false;window.releasePreview=null;
                window.previewSelections=[];
                window.TaxonomyState=Object.freeze({currentScores:Object.freeze({saved:75}),currentArchView:Object.freeze({saved:true})});
                window.TaxonomyGraph={selectNode:id=>window.previewSelections.push(id),openGraphExplorer:id=>window.previewSelections.push(id)};
                document.addEventListener('taxonomy:architecture-selection',event=>window.previewSelections.push(event.detail));
                window.startAnalysis=()=>{window.generativeCalls++;};
                window.AnalysisApi={preparePreview:async()=>{},preview:async(payload)=>{
                    window.previewCalls.push(payload.businessText);
                    const nodes=[{code:'UA',taxonomyRoot:'UA',nameEn:'Applications',nameDe:'Anwendungen',score:null},
                        {code:'CR',taxonomyRoot:'CR',nameEn:'Services',nameDe:'Dienste',score:null}];
                    for(const root of ['UA','CR'])for(let i=1;i<=8;i++)nodes.push({code:root+'-'+i,taxonomyRoot:root,parentCode:root,
                        nameEn:(root==='UA'?'Records application ':'Records service ')+i,nameDe:(root==='UA'?'Aktenanwendung ':'Aktendienst ')+i,
                        score:i===8?(root==='UA'?0.04:0):96-i,sourceOrder:i,architectureCandidate:true,retrievalProvenance:'DIRECT'});
                    if(/archiv/i.test(payload.businessText))nodes.push({code:'CR-9',taxonomyRoot:'CR',parentCode:'CR',nameEn:'Archiving',nameDe:'Archivierung',
                        score:74,sourceOrder:9,architectureCandidate:true,retrievalProvenance:'DIRECT'});
                    nodes.push({code:'CR-10',taxonomyRoot:'CR',parentCode:'CR',nameEn:'Identity check',nameDe:'Identitätsprüfung',
                        score:null,sourceOrder:10,architectureCandidate:true,retrievalProvenance:'PREPARED_RELATION'});
                    const data={method:'CATALOGUE_HYBRID',catalogueRevision:'catalogue-1',semanticRevision:3,nodes,associations:[],
                        relationships:[{sourceCode:'UA-1',targetCode:'CR-1',relationType:'USES',bidirectional:true,status:'accepted',provenance:'catalogue-fixture'}],
                        preparedFocus:{complete:true,hypotheses:[{id:'hyp-1',preparationId:'prep-1',sourceCode:'UA-1',targetCode:'CR-10',
                            relationType:'USES',rationale:'Identity evidence',conditions:['Only with consent'],
                            evidence:[{code:'UA-1',field:'descriptionEn',quote:'Retain <records> exactly.'}]},
                            {id:'hyp-2',preparationId:'prep-1',sourceCode:'CR-1',targetCode:'UA-1',relationType:'SUPPORTS',
                                rationale:'Service supports the application',conditions:[],evidence:[]}]}};
                    if(payload.businessText.trim()==='no-match') {
                        data.nodes=[];data.relationships=[];data.preparedFocus.hypotheses=[];
                    }
                    if(window.holdPreview)return new Promise(resolve=>{window.releasePreview=()=>{window.holdPreview=false;window.releasePreview=null;resolve(data);};});
                    return data;
                }};
                document.getElementById('analysisPreview').hidden=false;
                document.getElementById('analysisPreviewLiveControl').hidden=false;
            },{messages:await applicationMessages(locale)});
            await loadPreview(page);
            const toggle=page.locator('#analysisPreviewLive'),input=page.locator('#businessText'),tree=page.locator('#analysisPreviewTree');
            assert.equal(await toggle.isChecked(),false);assert.equal(await page.locator('#analysisPreview').evaluate(el=>el.open),false);
            await toggle.check();assert.equal(await page.locator('#analysisPreview').evaluate(el=>el.open),true);
            await input.focus();await page.keyboard.type(locale==='de'?'Akten':'Records');await page.keyboard.press('Space');
            await page.waitForFunction(()=>window.previewCalls.length===1 && !document.getElementById('analysisPreviewResults').hidden);
            assert.equal(await input.evaluate(el=>document.activeElement===el && el.selectionStart===el.value.length),true);
            await page.keyboard.press('Space');await page.keyboard.press('Enter');await page.waitForTimeout(350);
            const boundaryCalls=await page.evaluate(()=>window.previewCalls);
            assert.equal(boundaryCalls.length,1,`Repeated trailing whitespace must not repeat the query: ${JSON.stringify(boundaryCalls)}`);
            const graph=page.locator('#analysisPreviewGraph');
            await graph.locator('.impact-map-node[data-node-id="UA-1"]').waitFor();
            await page.waitForFunction(()=>document.querySelector('#analysisPreviewGraph .impact-map-workbench')?.dataset.fitState==='complete');
            assert.equal(await graph.isVisible(),true);assert.equal(await tree.isVisible(),false);
            const host = width >= 992 ? '#analysisPreviewHost' : '#analysisInlinePreviewHost';
            assert.equal(await page.locator(host+' > #analysisPreview').count(),1);
            assert.equal(await page.locator('#businessText').count(),1,'The editing workspace must retain one actual input');
            assert.equal(await page.locator('#analysisAdvancedControls').evaluate(el=>el.open),true);
            const editorBox=await input.boundingBox(),previewBox=await page.locator('#analysisPreview').boundingBox();
            if(width>=992) {
                assert.ok(previewBox.x+previewBox.width<=editorBox.x,'Preview uses the existing reference column beside the requirement');
            } else assert.ok(previewBox.y>editorBox.y && previewBox.y-editorBox.y<700,'Mobile preview stays close to its input');
            const options = page.locator('#analysisAdvancedControls');
            const optionsSummary = options.locator(':scope > summary');
            await expect(options.locator('#analysisAdministrativeCatalogue')).toBeVisible();
            await expect(options.locator('#analysisArchitectureFragments')).toBeVisible();
            assert.equal(await options.locator('#analysisAdministrativeCatalogue').inputValue(), '');
            assert.equal(await options.locator('#analysisArchitectureFragments').isChecked(), false);
            await optionsSummary.click();
            const readableTitles = await graph.evaluate(el => {
                const canvas=el.querySelector('svg').getBoundingClientRect();
                return [...el.querySelectorAll('.impact-map-node-title')].map(title=>{
                    const box=title.getBoundingClientRect(),matrix=title.getScreenCTM();
                    return {pixels:parseFloat(getComputedStyle(title).fontSize)*Math.hypot(matrix.a,matrix.b),
                        visible:box.right>canvas.left && box.left<canvas.right && box.bottom>canvas.top && box.top<canvas.bottom};
                }).filter(title=>title.visible);
            });
            assert.ok(readableTitles.some(title=>title.pixels>=11.9),'The initial camera must show a readable title at 12 CSS px');
            if(process.env.TAXONOMY_UI_OUTPUT_ROOT){
                const directory=path.join(process.env.TAXONOMY_UI_OUTPUT_ROOT,'live-decision-preview');await mkdir(directory,{recursive:true});
                await page.screenshot({path:path.join(directory,`initial-${locale}-${width}.png`),fullPage:true});
            }
            const initialCamera=await graph.evaluate(el=>el.__taxonomyImpactMapDiagram.captureViewport());
            const callsBeforeQuestion=await page.evaluate(()=>previewCalls.length);
            const savedLink=page.locator('#analysisPreviewSavedChanges');
            const initialSavedUrl=new URL(await savedLink.getAttribute('href'));
            assert.equal(initialSavedUrl.pathname,'/taxonomy/projects/42/requirements/7');
            assert.equal(initialSavedUrl.searchParams.get('lang'),locale);
            assert.equal(initialSavedUrl.searchParams.get('repositoryId'),'catalogue');
            await page.evaluate(()=>{window.previewEntity={project:{id:42},requirement:{id:8}};
                document.dispatchEvent(new CustomEvent('taxonomy:entity-context-changed'));});
            assert.equal(new URL(await savedLink.getAttribute('href')).pathname,'/taxonomy/projects/42/requirements/8');
            await page.evaluate(()=>{window.previewEntity={};document.dispatchEvent(new CustomEvent('taxonomy:entity-context-changed'));});
            assert.equal(new URL(await savedLink.getAttribute('href')).pathname,'/taxonomy/projects');
            assert.equal(new URL(await savedLink.getAttribute('href')).searchParams.get('lang'),locale);
            await page.locator('#analysisPreviewQuestion').selectOption('conditions');
            assert.equal(await graph.locator('.impact-map-node').count(),2);
            assert.equal(await graph.locator('.impact-map-edge-group').count(),1);
            assert.match(await page.locator('#analysisPreviewQuestionStatus').textContent(),/2.*17/);
            await page.locator('#analysisPreviewLayersButton').click();
            assert.equal(await page.locator('#analysisPreviewComponents li').count(),2);
            await page.locator('#analysisPreviewTreeButton').click();
            assert.match(await tree.textContent(),/UA-1/);
            assert.doesNotMatch(await tree.textContent(),/UA-8/);
            await page.locator('#analysisPreviewQuestion').selectOption('overview');
            await page.locator('#analysisPreviewGraphButton').click();
            assert.equal(await graph.locator('.impact-map-node').count(),17);
            assert.deepEqual(await graph.evaluate(el=>el.__taxonomyImpactMapDiagram.captureViewport()),initialCamera);
            assert.equal(await page.evaluate(()=>previewCalls.length),callsBeforeQuestion,'Perspectives must not request a new preview');
            await graph.locator('.impact-map-layer-select').selectOption('UA');
            // Layer navigation animates the camera before revealing the title at a readable scale.
            await page.waitForFunction(() => {
                const title = document.querySelector('#analysisPreviewGraph [data-node-id="UA-1"] .impact-map-node-title');
                const matrix = title?.getScreenCTM();
                if (!matrix) return false;
                const box = title.getBoundingClientRect();
                const canvas = title.closest('svg').getBoundingClientRect();
                return box.right > canvas.left && box.left < canvas.right && box.bottom > canvas.top && box.top < canvas.bottom
                    && parseFloat(getComputedStyle(title).fontSize) * Math.hypot(matrix.a, matrix.b) >= 11.9;
            }, null, {timeout: 3000});
            assert.equal(await graph.evaluate(el=>el.__taxonomyImpactMapDiagram.getState().selectedNodeId),null,
                'Changing the camera must not invent a selected architecture element');
            const tiny=locale==='de'?/<0,1\/100/:/<0\.1\/100/,unreviewed=locale==='de'?/Ungeprüft/:/Unreviewed/;
            const tinyNode=graph.locator('.impact-map-node[data-node-id="UA-8"]');
            assert.match(await tinyNode.textContent(),tiny);
            await expect(tinyNode).toHaveAccessibleName(tiny);
            assert.match(await graph.locator('.impact-map-node[data-node-id="CR-8"]').textContent(),/0\/100/);
            const edgeLabels=graph.locator('.impact-map-edge-group[data-source="UA-1"][data-target="CR-1"] .impact-map-edge-label, .impact-map-edge-group[data-source="CR-1"][data-target="UA-1"] .impact-map-edge-label');
            assert.equal(await edgeLabels.count(),2);
            const firstLabel=await edgeLabels.nth(0).boundingBox(),secondLabel=await edgeLabels.nth(1).boundingBox();
            assert.ok(firstLabel&&secondLabel);
            assert.ok(firstLabel.x+firstLabel.width<=secondLabel.x || secondLabel.x+secondLabel.width<=firstLabel.x
                || firstLabel.y+firstLabel.height<=secondLabel.y || secondLabel.y+secondLabel.height<=firstLabel.y,
                'Parallel relationship captions must not overlap');
            await graph.locator('.impact-map-inspect-select').selectOption('CR-10');
            assert.doesNotMatch(await graph.locator('.impact-map-details').textContent(),/\b0%/);
            assert.match(await graph.locator('.impact-map-details').textContent(),locale==='de'?/ohne lokalen Trefferwert/i:/no local match score/i);
            assert.match(await graph.locator('.impact-map-details').textContent(),unreviewed);
            await graph.locator('.impact-map-related-item').click();
            assert.match(await graph.locator('.impact-map-preview-evidence').textContent(),/Only with consent/);
            assert.equal(await graph.locator('blockquote').textContent(),'Retain <records> exactly.');
            assert.equal(await graph.locator('.is-preview-prepared .impact-map-edge').evaluateAll(paths=>paths.every(el=>getComputedStyle(el).strokeDasharray!=='none')),true);
            const both=graph.locator('.impact-map-edge-group[data-bidirectional="true"] .impact-map-edge');
            assert.ok(await both.getAttribute('marker-start'));assert.ok(await both.getAttribute('marker-end'));
            await graph.locator('.impact-map-inspect-select').selectOption('UA-1');
            await graph.getByRole('button',{name:locale==='de'?'Vergrößern':'Zoom in',exact:true}).click();
            const position=await graph.locator('[data-node-id="UA-1"]').getAttribute('transform');
            const viewport=await graph.evaluate(el=>el.__taxonomyImpactMapDiagram.captureViewport());
            await page.locator('#analysisPreviewLayersButton').click();
            assert.equal(await page.locator('#analysisPreviewComponents').isVisible(),true);
            assert.equal(await page.locator('#analysisPreviewComponents li').count(),17);
            assert.match(await page.locator('#analysisPreviewComponents li[data-code="UA-8"]').textContent(),tiny);
            assert.match(await page.locator('#analysisPreviewComponents li[data-code="CR-10"]').textContent(),unreviewed);
            await page.locator('#analysisPreviewTreeButton').click();await input.focus();
            assert.equal(await tree.isVisible(),true);
            assert.match(await tree.getByText(locale==='de'?'Identitätsprüfung (CR-10)':'Identity check (CR-10)',{exact:true}).locator('..').textContent(),unreviewed);
            assert.equal(await page.evaluate(()=>window.previewCalls.length),1,'Changing views shares the current model without another request');
            const previousScroll=await tree.evaluate(el=>{el.scrollTop=40;return el.scrollTop;});
            await page.evaluate(()=>{window.holdPreview=true;});await page.keyboard.type('archive');
            assert.equal(await page.locator('#analysisPreviewResults').isVisible(),true,'Keep the last provisional tree visible while updating');
            await page.keyboard.press('Space');await page.waitForFunction(()=>typeof window.releasePreview==='function');
            assert.equal(await page.locator('#analysisPreviewResults').getAttribute('aria-busy'),'true');
            assert.equal(await page.locator('#analysisPreviewRefine').isDisabled(),true);
            assert.equal(await tree.evaluate(el=>el.scrollTop),previousScroll);
            await page.evaluate(()=>window.releasePreview());await page.waitForFunction(()=>document.getElementById('analysisPreviewTree').textContent.includes('CR-9'));
            assert.equal(await tree.evaluate(el=>el.scrollTop),previousScroll);
            assert.equal(await input.evaluate(el=>document.activeElement===el && el.selectionStart===el.value.length),true);
            await page.locator('#analysisPreviewGraphButton').click();
            await graph.locator('[data-node-id="CR-9"]').waitFor();
            assert.equal(await graph.locator('[data-node-id="UA-1"]').getAttribute('transform'),position);
            assert.deepEqual(await graph.evaluate(el=>el.__taxonomyImpactMapDiagram.captureViewport()),viewport);
            assert.equal(await graph.locator('[data-node-id="UA-1"]').getAttribute('aria-pressed'),'true');
            await graph.evaluate(el=>{window.retainedPreviewDiagram=el.__taxonomyImpactMapDiagram;});
            await input.fill('no-match ');
            await page.waitForFunction(()=>window.previewCalls.at(-1)==='no-match' && document.getElementById('analysisPreviewResults').hidden);
            await input.fill('archive ');
            await graph.locator('[data-node-id="CR-9"]').waitFor();
            assert.equal(await graph.evaluate(el=>el.__taxonomyImpactMapDiagram===window.retainedPreviewDiagram),true);
            assert.deepEqual(await graph.evaluate(el=>el.__taxonomyImpactMapDiagram.captureViewport()),viewport);
            assert.equal(await graph.locator('[data-node-id="UA-1"]').getAttribute('aria-pressed'),'false','A zero-match snapshot clears the old selection');
            await input.focus();
            for(const [word,key] of [['audit','.'],['service','Enter']]){
                const before=await page.evaluate(()=>window.previewCalls.length);
                await page.keyboard.type(word);await page.keyboard.press(key);
                await page.waitForFunction(n=>window.previewCalls.length===n+1 && document.getElementById('analysisPreviewResults').getAttribute('aria-busy')!=='true',before);
            }
            await toggle.uncheck();assert.equal(await page.locator('#analysisPreview').evaluate(el=>el.open),false);
            const paused=await page.evaluate(()=>window.previewCalls.length);
            await input.focus();await page.keyboard.type(' paused.');await page.waitForTimeout(350);
            assert.equal(await page.evaluate(()=>window.previewCalls.length),paused);
            await page.locator('#analysisPreview > summary').click();
            await page.waitForFunction(()=>document.getElementById('analysisPreviewLive').checked);
            await page.waitForFunction(()=>!document.getElementById('analysisPreviewResults').hidden);
            await input.focus();
            assert.equal(await page.evaluate(()=>window.generativeCalls),0);
            assert.deepEqual(await page.evaluate(()=>window.previewSelections),[]);
            assert.deepEqual(await page.evaluate(()=>window.TaxonomyState),{currentScores:{saved:75},currentArchView:{saved:true}});
            assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);assert.deepEqual(errors,[]);
            if(process.env.TAXONOMY_UI_OUTPUT_ROOT){
                const directory=path.join(process.env.TAXONOMY_UI_OUTPUT_ROOT,'live-decision-preview');await mkdir(directory,{recursive:true});
                await page.screenshot({path:path.join(directory,`live-${locale}-${width}.png`),fullPage:true});
            }
        } finally {await page.close();}
    });
}

// Exercise the same top-level layout and onboarding controller the signed-in writer gets.
// The local catalogue response is deterministic. Its two nodes and relationship are
// rendered by the production preview controller and D3 diagram.
async function liveWritingPage(viewport) {
    const page = await browser.newPage({viewport});
    page.setDefaultTimeout(5000);
    page.uiErrors = [];
    page.on('pageerror', error => page.uiErrors.push(error.message));
    await page.route('http://writing.fixture/**', route => route.fulfill({contentType: 'text/html', body: '<html></html>'}));
    await page.route('**/css/taxonomy-analysis-workflow.css', route => route.fulfill({
        contentType: 'text/css', path: path.join(resources, 'static/css/taxonomy-analysis-workflow.css')}));
    await page.goto('http://writing.fixture/?lang=de#analyze');
    const index = await readFile(path.join(resources, 'templates/index.html'), 'utf8');
    const chrome = await readFile(path.join(resources, 'templates/fragments/application-chrome.html'), 'utf8');
    const header = chrome.match(/<header\b[\s\S]*?<\/header>/)[0];
    await mountComponentTemplate(page, index.replace(/<header\b[\s\S]*?<\/header>/, header));
    const bootstrap = process.env.BOOTSTRAP_CSS ? await readFile(process.env.BOOTSTRAP_CSS, 'utf8')
        : execFileSync('unzip', ['-p', path.join(process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(), '.m2/repository'),
        'org/webjars/npm/bootstrap/5.3.9/bootstrap-5.3.9.jar'), 'META-INF/resources/webjars/bootstrap/5.3.9/dist/css/bootstrap.min.css'], {encoding: 'utf8'});
    await page.addStyleTag({content: bootstrap});
    const styleMarkup = index.split('</head>')[0] + chrome.split('</head>')[0];
    for (const [, file] of styleMarkup.matchAll(/th:href="@\{\/css\/([^}]+)\}"/g)) {
        await page.addStyleTag({path: path.join(resources, 'static/css', file)});
    }
    await page.evaluate(messages => {
        document.documentElement.lang = 'de';
        localStorage.setItem('taxonomy_onboarded', '1');
        window.TaxonomyI18n = {getLocale: () => 'de', ready: () => Promise.resolve(), resolveUrl: value => value,
            t: (key, ...args) => (messages[key] || key).replace(/\{(\d+)\}/g, (_, i) => args[i])};
        for (const el of document.querySelectorAll('[th\\:text]')) {
            const key = el.getAttribute('th:text').match(/^#\{([^}]+)\}$/)?.[1];
            if (key && messages[key]) el.textContent = messages[key];
        }
        window.__TaxonomyAnalysisSessionContext = {S: {}, language: () => 'de'};
        window.TaxonomyRoleSurface = {ready: Promise.resolve(), getContext: () => ({username: 'writer', analysisExecutionAllowed: true})};
        window.TaxonomyAnalysisScope = {read: () => ({taxonomyRoots: ['BP', 'IP'], mode: 'FULL'})};
        window.TaxonomyArchitectureWorkflow = {getScope: () => ({repositoryId: 'catalogue', workspaceId: 'draft', branch: 'main'})};
        window.TaxonomyArchitectureWorkspace = {ready: async () => true};
        window.TaxonomyArchitectureLifecycle = {ready: async () => ({}), selectedAnalysisModel: () => ({expectedSemanticRevision: 1})};
        window.AnalysisApi = {preparePreview: async () => {}, preview: async () => ({
            method: 'CATALOGUE_HYBRID', catalogueRevision: 'catalogue-1', semanticRevision: 1,
            nodes: [{code: 'BP-1', taxonomyRoot: 'BP', nameDe: 'Bericht erstellen', score: 92, architectureCandidate: true},
                {code: 'IP-2', taxonomyRoot: 'IP', nameDe: 'Bewertungsbericht', score: 87, architectureCandidate: true}],
            relationships: [{sourceCode: 'BP-1', targetCode: 'IP-2', relationType: 'PRODUCES', status: 'accepted'}], associations: []
        })};
        document.getElementById('analysisPreview').hidden = false;
        document.getElementById('analysisPreviewLiveControl').hidden = false;
    }, await applicationMessages('de', ['messages_task_focus', 'messages_security', 'messages_onboarding']));
    await loadD3(page);
    for (const script of ['shared/application-chrome.js', ...graphScripts,
        'shared/taxonomy-onboarding.js', 'core/taxonomy-copilot-session-ui.js']) {
        await page.addScriptTag({path: path.join(resources, 'static/js', script)});
    }
    await loadPreview(page);
    await page.locator('#analysisTaskProgress').waitFor({state: 'attached'});
    return page;
}

test('changing the selected taxonomies keeps the focused root and adjacent actions in place', async () => {
    const page = await liveWritingPage({width:320,height:568});
    try {
        await page.evaluate(() => {
            window.TaxonomyState = {taxonomyData:[
                {code:'BP',nameDe:'Geschäftsprozesse'}, {code:'CR',nameDe:'Gemeinsame Dienste'},
                {code:'UA',nameDe:'Benutzeranwendungen'}, {code:'IP',nameDe:'Informationsprodukte'}
            ]};
        });
        await page.addScriptTag({path:path.join(resources,'static/js/core/taxonomy-analysis-scope.js')});
        await page.evaluate(() => {
            window.TaxonomyAnalysisScope.render(window.TaxonomyState.taxonomyData);
            document.getElementById('analysisScopeControls').open = true;
        });
        const all = page.locator('#analysisSelectAll');
        for (const root of await page.locator('#analysisTaxonomyRoots input').all()) {
            await root.evaluate(el => {el.scrollIntoView({block:'center', behavior:'instant'}); el.focus({preventScroll:true});});
            const start = await root.boundingBox(), action = await all.boundingBox();
            await root.press('Space');
            await expect(root).not.toBeChecked();
            await expect(root).toBeFocused();
            const after = await root.boundingBox(), afterAction = await all.boundingBox();
            assert.ok(Math.abs(start.y - after.y) < 1 && Math.abs(action.y - afterAction.y) < 1,
                JSON.stringify({start,after,action,afterAction}));
        }
        await expect(page.locator('#analysisScopeProblem')).toBeVisible();
        await all.click();
        await expect(page.locator('#analysisScopeProblem')).toBeHidden();
        await expect(page.locator('#analysisTaxonomyRoots input:checked')).toHaveCount(4);
    } finally { await finish(page); }
});

for (const viewport of [{width:1366,height:768}, {width:781,height:900}, {width:640,height:360},
    {width:390,height:844}, {width:320,height:568}]) {
    test(`live switch stays under the pointer and retains keyboard focus at ${viewport.width}x${viewport.height}`, async () => {
        const page = await liveWritingPage(viewport);
        try {
            const live = page.locator('#analysisPreviewLive');
            const input = page.locator('#businessText');
            const options = page.locator('#analysisAdvancedControls');
            const optionsOpen = viewport.width >= 640;
            await options.evaluate((element, open) => {element.open = open;}, optionsOpen);
            await input.fill('Das Gremium erstellt den Bewertungsbericht.');
            await live.evaluate(control => {
                control.scrollIntoView({block:'center', behavior:'instant'});
                control.focus({preventScroll:true});
            });
            const anchor = await live.boundingBox(), editor = await input.boundingBox();
            const catalogueControls = page.locator('#viewList, #showDescriptions, #searchPanel > summary');
            const controlBoxes = () => catalogueControls.evaluateAll(controls => controls.map(control => {
                const {x,y,width,height} = control.getBoundingClientRect();
                return {id:control.id,x,y,width,height};
            }));
            const catalogue = viewport.width >= 992 ? await controlBoxes() : null;
            const x = anchor.x + anchor.width / 2, y = anchor.y + anchor.height / 2;
            const scroll = await page.evaluate(() => scrollY);
            for (const [action, enabled] of [['click',true],['Space',false],['Space',true],['click',false]]) {
                if (action === 'click') await page.mouse.click(x, y);
                else await page.keyboard.press(action);
                await expect(live).toBeChecked({checked:enabled});
                await expect(live).toBeFocused();
                if (enabled) await expect(page.locator('#analysisPreviewGraph svg')).toBeVisible();
                const box = await live.boundingBox();
                const scrollAfter = await page.evaluate(() => scrollY);
                assert.ok(Math.abs(box.x - anchor.x) < 1 && Math.abs(box.y - anchor.y) < 1
                    && Math.abs(scrollAfter - scroll) < 1,
                    JSON.stringify({viewport, action, enabled, anchor, box, scroll, scrollAfter}));
                assert.deepEqual(await input.boundingBox(), editor, 'The writing field keeps its position and size');
                if (catalogue) assert.deepEqual(await controlBoxes(), catalogue, 'The adjacent catalogue controls stay in place');
                assert.equal(await options.evaluate(element => element.open), optionsOpen, 'An unrelated option group keeps its state');
            }
            await expect(input).toHaveValue('Das Gremium erstellt den Bewertungsbericht.');
        } finally { await finish(page); }
    });
}

test('the desktop catalogue toolbar exposes the selected surface without moving the editor', async () => {
    const page = await liveWritingPage({width:1366,height:768});
    try {
        const tree = page.locator('#taxonomyTree'), live = page.locator('#analysisPreviewLive');
        await tree.evaluate(element => {
            element.style.minHeight = '180rem';
            element.closest('.taxonomy-browser-body').scrollTop = 500;
        });
        await page.locator('#businessText').fill('Das Gremium erstellt den Bewertungsbericht.');
        await live.check();
        await expect(page.locator('#analysisPreviewGraph svg')).toBeVisible();
        await live.uncheck();
        assert.equal(await tree.evaluate(el => el.closest('.taxonomy-browser-body').scrollTop), 500,
            'Closing the preview restores the previously scrolled catalogue');
        await live.check();
        await expect(page.locator('#analysisPreviewGraph svg')).toBeVisible();
        const topInPane = el => el.getBoundingClientRect().top - el.closest('.taxonomy-browser-body').getBoundingClientRect().top;
        const previewY = await page.locator('#analysisPreviewHost').evaluate(topInPane);
        assert.ok(previewY >= -1 && previewY < 150, 'The preview opens in the previously scrolled catalogue pane');
        const list = page.locator('#viewList');
        await list.evaluate(el => {el.scrollIntoView({block:'nearest',behavior:'instant'}); el.focus({preventScroll:true});});
        const editor = await page.locator('#businessText').boundingBox();
        await list.press('Enter');
        assert.ok(Math.abs(await tree.evaluate(topInPane)) < 2, 'The selected catalogue view is at the top of its own reading pane');
        await expect(live).toBeChecked();
        assert.deepEqual(await page.locator('#businessText').boundingBox(), editor);
        await tree.evaluate(el => {el.closest('.taxonomy-browser-body').scrollTop += 200;});
        const readingTree = await tree.evaluate(topInPane);
        await live.uncheck();
        assert.ok(Math.abs((await tree.evaluate(topInPane)) - readingTree) < 1,
            'Closing the preview also preserves a newly chosen reading position in the catalogue view');
    } finally { await finish(page); }
});

test('a first diagram brings the active editor into a short viewport after a layout change', async () => {
    const page = await liveWritingPage({width:640,height:360});
    try {
        await page.evaluate(() => {
            const preview = window.AnalysisApi.preview;
            window.AnalysisApi.preview = async payload => {
                await new Promise(resolve => {window.releaseFirstDiagram = resolve;});
                return preview(payload);
            };
        });
        await page.locator('#analysisPreviewLive').check();
        const input = page.locator('#businessText');
        await input.fill('Das Gremium erstellt den Bewertungsbericht.');
        await page.waitForFunction(() => window.releaseFirstDiagram);
        // A layout update can push the focused editor below the fold before the first result arrives.
        await input.evaluate(el => {
            document.documentElement.style.overflowAnchor = 'none';
            el.parentElement.style.paddingTop = innerHeight + 'px';
        });
        assert.ok((await input.boundingBox()).y >= 360);
        await page.evaluate(() => window.releaseFirstDiagram());
        await expect(page.locator('#analysisPreviewGraph .impact-map-node').first()).toBeVisible();
        await expect(input).toBeFocused();
        const result = await page.evaluate(measureWritingViewport);
        assert.equal(result.input.visibleH, result.input.h, JSON.stringify(result));
        assert.equal(result.canvas.visibleH, result.canvas.h, JSON.stringify(result));
    } finally { await finish(page); }
});

test('a deliberate wheel scroll keeps its position when the first live diagram arrives', async () => {
    const page = await liveWritingPage({width:390,height:450});
    try {
        await page.evaluate(() => {
            const preview = window.AnalysisApi.preview;
            window.AnalysisApi.preview = async payload => {
                await new Promise(resolve => {window.releaseFirstDiagram = resolve;});
                return preview(payload);
            };
        });
        await page.locator('#analysisPreviewLive').check();
        const input = page.locator('#businessText');
        await input.fill('Das Gremium erstellt den Bewertungsbericht.');
        await page.waitForFunction(() => window.releaseFirstDiagram);
        await input.evaluate(el => window.scrollBy({top:el.getBoundingClientRect().top - 260, behavior:'instant'}));
        const start = await page.evaluate(() => scrollY);
        await page.mouse.move(10,100);
        await page.mouse.wheel(0,-40);
        await page.waitForFunction(previous => scrollY <= previous - 35, start);
        const chosen = await page.evaluate(() => scrollY);
        await page.evaluate(() => window.releaseFirstDiagram());
        await expect(page.locator('#analysisPreviewGraph svg')).toBeVisible();
        await expect(input).toBeFocused();
        assert.equal(await page.evaluate(() => scrollY), chosen);
    } finally { await finish(page); }
});

test('changing options beneath a live result stays in place while the new preview is pending', async () => {
    const page = await liveWritingPage({width:390,height:844});
    try {
        await page.locator('#analysisPreviewLive').check();
        await page.locator('#businessText').fill('Das Gremium erstellt den Bewertungsbericht.');
        await expect(page.locator('#analysisPreviewGraph svg')).toBeVisible();
        await page.evaluate(() => {
            const preview = window.AnalysisApi.preview;
            window.AnalysisApi.preview = async payload => {
                const outcome = await new Promise(resolve => {window.releaseOptionPreview = resolve;});
                window.releaseOptionPreview = null;
                if (outcome === 'error') throw new Error('test server unavailable');
                const result = await preview(payload);
                return outcome === 'empty' ? {...result,nodes:[],relationships:[]} : result;
            };
        });
        for (const [id, outcome] of [['includeArchitectureView','success'], ['interactiveMode','empty'], ['includeArchitectureView','error']]) {
            const option = page.locator('#' + id);
            await option.evaluate(el => {el.scrollIntoView({block:'center',behavior:'instant'}); el.focus({preventScroll:true});});
            const start = await option.boundingBox();
            await option.press('Space');
            await page.waitForFunction(() => window.releaseOptionPreview);
            await expect(option).toBeFocused();
            const pending = await option.boundingBox();
            assert.ok(Math.abs(start.y - pending.y) < 1, JSON.stringify({id,outcome,start,pending}));
            // Scrolling while the request is in flight must remain effective when its response arrives.
            await page.evaluate(() => window.scrollBy({top:32,behavior:'instant'}));
            const chosen = await option.boundingBox();
            await page.evaluate(result => window.releaseOptionPreview(result), outcome);
            await expect(page.locator('#analysisPreviewResults')).toHaveAttribute('aria-busy','false');
            const done = await option.boundingBox();
            assert.ok(Math.abs(chosen.y - done.y) < 1, JSON.stringify({id,outcome,chosen,done}));
            if (outcome === 'empty') await expect(page.locator('#analysisPreviewEmptyActions')).toBeVisible();
            if (outcome === 'error') await expect(page.locator('#analysisPreviewRetry')).toBeVisible();
        }
    } finally { await finish(page); }
});

test('live status distinguishes the three captured Hannover fragment nodes from direct search hits', async () => {
    const capture = JSON.parse(await readFile(new URL('../../docs/testing/evidence/live-requirement-workspace/catalogue-preview-after.json', import.meta.url), 'utf8'))
        .find(entry => entry.case === 'fragment');
    assert.equal(capture.directCount, 0);
    assert.equal(capture.candidates.length, 3);
    const page = await liveWritingPage({width: 390, height: 844});
    try {
        await page.evaluate(capture => {
            window.TaxonomyAnalysisScope.read = () => ({taxonomyRoots:[], mode:'FULL'});
            window.AnalysisApi.preview = async () => ({
                method:capture.method, catalogueRevision:capture.catalogueRevision, semanticRevision:1,
                nodes:capture.candidates.map(row => ({code:row.code, nameDe:row.name, score:row.score,
                    taxonomyRoot:row.code.split('-')[0], architectureCandidate:true, retrievalProvenance:row.provenance})),
                associations:[], relationships:[]
            });
        }, capture);
        await page.locator('#analysisPreviewLive').check();
        await page.locator('#businessText').fill(await readFile(new URL('../../docs/testing/municipal-acceptance/inputs/HANNOVER-1283.txt', import.meta.url), 'utf8'));
        await expect(page.locator('#analysisPreviewStatus')).toHaveText(
            'Lokale Textsuche · Direkte Treffer: 0 · Aus Bausteinen: 3 · Erfasste Beziehungen: 0');
        await expect(page.locator('#analysisPreviewGraph .impact-map-node')).toHaveCount(3);
        await expect(page.locator('#analysisPreviewEmptyActions')).toBeHidden();
    } finally { await finish(page); }
});

async function liveReviewPage() {
    const page = await liveWritingPage({width:1366,height:768});
    await page.evaluate(() => {
        document.getElementById('providerSelect').add(new Option('Review model','CUSTOM_OPENAI',true,true));
        document.getElementById('analyzeBtn').disabled = false;
        window.TaxonomyState = {};
        window.TaxonomyAnalysisSession = {state:() => ({ready:true,workspaceId:'draft'})};
        window.starts = [];
        window.cancellations = 0;
        window.TaxonomyAnalysisRecovery = {
            startPlan:() => ({kind:'NEW'}), isRestoring:() => window.restoring,
            startManagedAnalysis(job) {
                window.starts.push(job.previewMode);
                window.activeJob = job;
                job.bind('review',() => { window.cancellations++; });
            }
        };
        window.recoveryUpdate = () => document.dispatchEvent(new Event('taxonomy:analysis-recovery-updated'));
    });
    return page;
}

test('live review keeps the requirement, graph and advancing work visible together', async () => {
    const page = await liveReviewPage();
    try {
        await page.locator('#analysisPreviewLive').check();
        await page.locator('#businessText').fill('Den Bericht prüfen.');
        await page.locator('#analysisPreviewRefine').click();
        await page.locator('#analysisFocusOpen').click();
        await page.evaluate(() => {
            window.TaxonomySearchApi = {
                search:async (q,mode) => ({ok:q==='Notbetrieb' && mode==='hybrid',
                    json:async()=>[{code:'BP-1'},{code:'UA-9'}]}),
                hybridRelationships:async()=>({edges:[{sourceCode:'BP-1',targetCode:'IP-2',relationType:'PRODUCES'}]})
            };
        });
        await page.locator('#analysisFocusQuery').fill('Notbetrieb');
        await page.locator('#analysisFocusQuery').press('Enter');
        await expect(page.locator('#analysisFocusHits')).toContainText('UA-9');
        await expect(page.locator('#analysisFocusHits')).toContainText('IP-2');
        await expect(page.locator('#analysisPreviewGraph [data-node-id="BP-1"]').first()).toHaveClass(/focus-direct/);
        await expect(page.locator('#analysisPreviewGraph [data-node-id="IP-2"]').first()).toHaveClass(/focus-indirect/);
        await expect(page.locator('#analysisFocusFollow')).not.toBeChecked();
        await page.locator('#analysisFocusFollow').check();
        for (const sequence of [1, 2]) {
            await page.evaluate(sequence => {
                const part = {source:{id:'BP-1'},text:'Prüfen',quote:'Bericht'};
                const targetId = 'UA-' + sequence;
                activeJob.present('review',{status:'IN_PROGRESS',sequence,relationSearchReport:{
                    policy:'candidate-review-v9/decision-polarity-v1',
                    sources:[{node:{id:'BP-1'},rationale:'Prüfung',contributions:[part]}],
                    result:{edges:[{type:'SUPPORTED_BY',direction:'OUTGOING',contribution:part,
                        target:{id:targetId},evidence:{targetId,outcome:'VERIFIED',rationale:'Unterstützung'}}]}
                }});
                document.dispatchEvent(new CustomEvent('taxonomy:analysis-progress', {detail:{
                    operationId:'review', sequence, status:'RUNNING', phase:'RELATIONS',
                    relationProgress:{completedSearches:sequence,totalSearches:8,verifiedRelations:sequence,
                        current:{sourceId:'BP-1',targetRoot:'UA'}}
                }}));
            }, sequence);
            await expect(page.locator('#analysisFocusStatus')).toContainText(sequence + '/8');
            await expect(page.locator('#analysisPreviewGraph [data-node-id="UA-' + sequence + '"]').first()).toBeVisible();
            await expect(page.locator('#analysisPreviewGraph [data-node-id="UA-9"]')).toHaveCount(0);
            await expect(page.locator('#businessText')).toHaveValue('Den Bericht prüfen.');
            assert.deepEqual(await page.evaluate(()=>[starts.length,cancellations,activeJob.current()]),[1,0,true]);
            await expect(page.locator('#analysisFocusSource')).toHaveText('Den Bericht prüfen.');
            assert.ok(await page.evaluate(() => ['#analysisFocusSource','#analysisFocusStatus',
                '#analysisPreviewGraph svg'].every(selector => {
                const el = document.querySelector(selector);
                const r = el.getBoundingClientRect();
                return r.width > 80 && r.height > 10 && el.contains(document.elementFromPoint(
                    r.left + r.width / 2, r.top + r.height / 2));
            })));
        }
        await page.keyboard.press('Escape');
        await expect(page.locator('#analysisPreview #analysisPreviewGraph')).toBeVisible();
        assert.equal(await page.evaluate(() => cancellations), 0);
    } finally { await finish(page); }
});

test('pagehide leaves the ongoing live review attached, including across a back-forward cache return', async () => {
    const page = await liveReviewPage();
    try {
        await page.locator('#analysisPreviewLive').check();
        await page.locator('#businessText').fill('Den Bericht prüfen.');
        await page.locator('#analysisPreviewTreeButton').click();
        await page.locator('#analysisPreviewRefine').click();
        for (const persisted of [true,false]) {
            const state = await page.evaluate(persisted => {
                window.dispatchEvent(new PageTransitionEvent('pagehide',{persisted}));
                if (persisted) window.dispatchEvent(new PageTransitionEvent('pageshow',{persisted}));
                return {starts,cancellations,aborted:activeJob.signal.aborted,current:activeJob.current()};
            },persisted);
            assert.deepEqual(state,{starts:['tree'],cancellations:0,aborted:false,current:true});
        }
    } finally { await finish(page); }
});

test('restoring a live review opens only its own preview once and keeps the selected presentation', async () => {
    const page = await liveReviewPage();
    try {
        await page.locator('#businessText').fill('Den Bericht prüfen.');
        const live = page.locator('#analysisPreviewLive');
        await page.evaluate(() => {
            window.savedModes = [];
            window.__TaxonomyAnalysisSessionContext.queueSave = () => savedModes.push(TaxonomyState.recoveryContext.previewMode);
            window.TaxonomyAnalysisRecovery.matchesReviewSelection = () => true;
            TaxonomyState.recoveryContext = {id:'run',workspaceId:'other',confirmed:true,previewMode:'tree',
                request:{candidateReview:true,businessText:'Den Bericht prüfen.',
                    expectedCatalogueRevision:'catalogue-1',expectedSemanticRevision:1}};
            TaxonomyState.analysisRecovery = {id:'run',state:'RUNNING'};
            recoveryUpdate();
        });
        await expect(live).not.toBeChecked();
        await page.evaluate(() => {
            TaxonomyState.recoveryContext.workspaceId = 'draft';
            recoveryUpdate();
        });
        await expect(live).toBeChecked();
        await expect(page.locator('#analysisPreviewTree')).toBeVisible();
        await page.evaluate(() => TaxonomyAnalysisPreview.presentRecoveredProgress('run',{
            status:'IN_PROGRESS',sequence:1,relationSearchReport:{policy:'candidate-review-v9/decision-polarity-v1',
                sources:[{node:{id:'BP-1'},rationale:'Der Bericht wird geprüft.',contributions:[]}]}
        }));
        assert.deepEqual(await page.evaluate(() => savedModes),[],'Observation alone does not write a draft');
        await page.locator('#analysisPreviewGraphButton').click();
        await expect(page.locator('#analysisPreviewGraph [data-node-id="BP-1"] title')).toContainText('Der Bericht wird geprüft.');
        await page.locator('#analysisPreviewLayersButton').click();
        await page.evaluate(() => recoveryUpdate());
        await expect(page.locator('#analysisPreviewLayersButton')).toHaveAttribute('aria-pressed','true');
        await live.uncheck();
        await page.evaluate(() => recoveryUpdate());
        await expect(live).not.toBeChecked();
        assert.deepEqual(await page.evaluate(() => savedModes),['graph','layers','closed']);
        assert.deepEqual(await page.evaluate(() => starts),[]);
    } finally { await finish(page); }
});

test('a live preview waits for server recovery before scheduling automatic refinement', async () => {
    const page = await liveReviewPage();
    try {
        await page.evaluate(() => {
            window.restoring = true;
            window.TaxonomyReferenceApi = {aiStatus:async () => ({ok:true,json:async () => ({
                availableProviders:['CUSTOM_OPENAI'],available:true,connectionStatus:'REACHABLE'
            })})};
        });
        await page.locator('#analysisPreviewLive').check();
        await page.locator('#businessText').fill('Den Bericht prüfen.');
        await expect(page.locator('#analysisPreviewGraph .impact-map-node')).toHaveCount(2);
        await page.locator('#analysisPreviewAutoRefine').check();
        await expect(page.locator('#analysisPreviewRefine')).toBeDisabled();
        await page.evaluate(() => { window.restoring = false; recoveryUpdate(); });
        await page.waitForFunction(() => starts.length > 0);
        assert.deepEqual(await page.evaluate(() => starts),['graph']);
    } finally { await finish(page); }
});

test('live graph and tree show source-bound reasons and hand off only the reviewed wording', async () => {
    const page = await liveWritingPage({width:1366,height:768});
    try {
        await page.evaluate(() => {
            const provider = document.getElementById('providerSelect');
            provider.add(new Option('Review model','CUSTOM_OPENAI',true,true));
            document.getElementById('analyzeBtn').disabled = false;
            window.TaxonomyState = {};
            window.TaxonomyAnalysisSession = {state:() => ({ready:true,workspaceId:'fixture'})};
            window.TaxonomyAnalysisRecovery = {startPlan:() => ({kind:'NEW'}), startManagedAnalysis(job) {
                job.bind('review',() => {});
                const report = {policy:'candidate-review-v9/decision-polarity-v1',sources:[
                    {node:{id:'BP-1'},rationale:'Der Prozess liefert den Bericht.',question:'Wer prüft?',
                        contributions:[{text:'Erzeugt den Bericht',quote:'Der Bericht <A> wird erstellt.',condition:'Nach Freigabe'}]}]};
                window.TaxonomyState.currentRelationSearchReport = report;
                job.present('review',{status:'PARTIAL',relationSearchReport:report});
            }};
            document.getElementById('viewDecision').addEventListener('click',() => {window.openedDecision = true;});
        });
        const live = page.locator('#analysisPreviewLive'), input = page.locator('#businessText');
        await live.check(); await input.fill('Der Bericht <A> wird erstellt.');
        const graph = page.locator('#analysisPreviewGraph');
        await graph.locator('[data-node-id="BP-1"]').click();
        const graphDetails = graph.locator('.impact-map-details');
        await expect(graphDetails).toContainText('kombinierte Katalogsuche');
        await page.locator('#analysisPreviewRefine').click();
        await expect(graphDetails).toContainText('Der Bericht <A> wird erstellt.');
        await expect(graphDetails).toContainText('Wer prüft?');
        await page.locator('#analysisPreviewTreeButton').click();
        const reason = page.locator('#analysisPreviewTree summary[aria-label="Begründung für BP-1"]');
        await reason.press('Enter');
        const details = reason.locator('..');
        await expect(details).toContainText('Nach Freigabe');
        await expect(details.locator('dd').filter({hasText:'Der Bericht <A> wird erstellt.'})).toBeVisible();
        await page.locator('#analysisPreviewDecision').click();
        await expect(live).not.toBeChecked();
        assert.equal(await page.evaluate(() => window.openedDecision),true);
        await live.check();
        await reason.press('Enter');
        await expect(reason.locator('..')).toContainText('Der Prozess liefert den Bericht.');
        await input.fill('Ein anderer Prozess');
        await expect(page.locator('#analysisPreviewDecision')).toBeHidden();
        await expect(page.locator('#analysisPreviewTree')).not.toContainText('Der Prozess liefert den Bericht.');
    } finally {await finish(page);}
});

test('live architecture keeps its camera and exposes evolving node and edge reasons before completion', async () => {
    const page = await liveWritingPage({width:1366, height:768});
    try {
        await page.evaluate(() => {
            const provider = document.getElementById('providerSelect');
            provider.add(new Option('Review model','CUSTOM_OPENAI',true,true));
            document.getElementById('analyzeBtn').disabled = false;
            window.TaxonomyState = {};
            window.TaxonomyAnalysisSession = {state:() => ({ready:true,workspaceId:'fixture'})};
            window.TaxonomyAnalysisRecovery = {startPlan:() => ({kind:'NEW'}), startManagedAnalysis(job) {
                job.bind('review',() => {});
                const part = {source:{id:'IP-2'}, text:'Enthält die Bewertung',quote:'Bericht <A>',condition:'Nach Freigabe'};
                const edge = {direction:'INCOMING', type:'PRODUCES',contribution:part,target:{id:'BP-1'},
                    evidence:{targetId:'BP-1',outcome:'VERIFIED',contribution:'Erstellt den Bericht',
                        quote:'erstellt',necessity:'REQUIRED',condition:'Im Auftrag',rationale:'Der Bericht ist das Arbeitsergebnis.',
                        preparedEvidence:[{hypothesis:{id:'hyp-17',preparationId:'prep-23',conditions:['Nur nach Auftrag']},
                            applicability:[{conditionIndex:0,disposition:'SATISFIED',requirementQuote:'im Auftrag',
                                rationale:'Der Auftrag ist dokumentiert.'}]}]}};
                const draft = {policy:'candidate-review-v9/decision-polarity-v1', sources:[
                    {node:{id:'IP-2'},rationale:'Das Gremium braucht den Bericht.',contributions:[part]}],
                    result:{edges:[edge]}};
                job.present('review',{status:'IN_PROGRESS',sequence:1,relationSearchReport:draft});
                window.finalizeReview = () => {
                    edge.evidence.rationale = 'Der freigegebene Bericht dokumentiert die Bewertung.';
                    window.TaxonomyState.currentRelationSearchReport = draft;
                    job.present('review',{status:'SUCCESS',relationSearchReport:draft});
                };
            }};
        });
        await page.locator('#analysisPreviewLive').check();
        await page.locator('#businessText').fill('Das Gremium erstellt den Bericht <A>.');
        const graph = page.locator('#analysisPreviewGraph');
        const card = graph.locator('[data-node-id="IP-2"]');
        const link = graph.locator('.impact-map-reason-strip button');
        const inspector = graph.locator('.impact-map-details');
        await expect(graph.locator('.impact-map-workbench')).toHaveAttribute('data-fit-state','complete');
        const camera = await graph.evaluate(el => el.__taxonomyImpactMapDiagram.captureViewport());
        await card.press('Enter');
        await expect(link).toHaveText('Begründung für IP-2');
        await page.locator('#analysisPreviewRefine').click();
        await expect(card).toHaveAttribute('aria-pressed','true');
        await expect(card.locator('.impact-map-node-meta')).toContainText('ⓘ');
        assert.ok(await card.locator('.impact-map-node-meta').evaluate(el =>
            el.getBBox().x + el.getBBox().width < el.parentElement.querySelector('rect').getBBox().width));
        await expect(card.locator('title')).toContainText('Das Gremium braucht den Bericht.');
        await expect(inspector).toContainText('Vorläufig');
        await expect(graph.locator('.impact-map-edge-group')).toHaveCount(1);
        const edge = graph.locator('.is-preview-reviewed .impact-map-edge-hit');
        await expect(edge.locator('title')).toContainText('Der Bericht ist das Arbeitsergebnis.');
        await edge.press('Enter');
        await expect(link).toHaveText('Begründung für BP-1 → IP-2');
        await link.press('Enter');
        await expect(inspector).toBeFocused();
        await expect(inspector).toContainText('Vorläufiges Analyseergebnis');
        await expect(inspector).toContainText('Bericht <A>');
        await expect(inspector).toContainText('IP-2 · BedingungNach Freigabe');
        await expect(inspector).toContainText('BP-1 · BedingungIm Auftrag');
        for (const field of ['hyp-17', 'prep-23', 'Nur nach Auftrag', 'Erfüllt', 'im Auftrag', 'Der Auftrag ist dokumentiert.'])
            await expect(inspector).toContainText(field);
        await page.evaluate(() => window.finalizeReview());
        await expect(inspector).toContainText('Der freigegebene Bericht dokumentiert die Bewertung.');
        await expect(inspector).not.toContainText('Vorläufiges Analyseergebnis');
        await expect(edge).toHaveAttribute('aria-pressed','true');
        assert.deepEqual(await graph.evaluate(el => el.__taxonomyImpactMapDiagram.captureViewport()),camera);
        await page.locator('#businessText').fill('Neuer Text.');
        await expect(graph.locator('.impact-map-edge-group.is-preview-reviewed')).toHaveCount(0);
        await expect(inspector).not.toContainText('freigegebene Bericht');
    } finally { await finish(page); }
});

test('empty live preview leads from the editor to the source options and the available full analysis', async () => {
    const page = await liveWritingPage({width: 390, height: 844});
    try {
        await page.evaluate(() => {
            const preview = window.AnalysisApi.preview;
            window.AnalysisApi.preview = payload => payload.businessText === 'Archive photos'
                ? preview(payload) : Promise.resolve({method:'CATALOGUE_LEXICAL', catalogueRevision:'catalogue-1',
                    semanticRevision:1, nodes:[], associations:[], relationships:[]});
        });
        await page.locator('#analysisPreviewLive').check();
        const input = page.locator('#businessText');
        const empty = page.locator('#analysisPreviewEmptyActions');
        await input.fill('Uncatalogued activity');
        await expect(empty).toBeVisible();
        await input.press('Tab');
        await expect(page.locator('#analysisWorkspacePreviewJump')).toBeFocused();
        await page.keyboard.press('Enter');
        await expect(page.locator('#analysisPreviewStatus')).toBeFocused();
        await page.keyboard.press('Tab');
        await expect(page.locator('#analysisPreviewChooseSources')).toBeFocused();
        await page.keyboard.press('Enter');
        await expect(page.locator('#analysisAdministrativeCatalogue')).toBeFocused();
        const full = page.locator('#analysisPreviewGoToAnalysis');
        const standard = page.locator('#analyzeBtn');
        await standard.evaluate(button => { button.disabled = true; });
        await expect(full).toBeDisabled();
        await standard.evaluate(button => { button.disabled = false; });
        await expect(full).toBeEnabled();
        await full.press('Enter');
        await expect(standard).toBeFocused();
        await input.fill('Archive photos');
        await expect(page.locator('#analysisPreviewGraph svg')).toBeVisible();
        await expect(empty).toBeHidden();
        await input.fill('');
        await expect(empty).toBeHidden();
    } finally { await finish(page); }
});

function measureWritingViewport() {
    function bounds(element) {
        const box = element.getBoundingClientRect();
        let left = Math.max(0, box.left), top = Math.max(0, box.top);
        let right = Math.min(innerWidth, box.right), bottom = Math.min(innerHeight, box.bottom);
        for (let parent = element.parentElement; parent; parent = parent.parentElement) {
            const style = getComputedStyle(parent), rect = parent.getBoundingClientRect();
            if (['hidden', 'auto', 'scroll', 'clip'].includes(style.overflowX)) {
                left = Math.max(left, rect.left); right = Math.min(right, rect.right);
            }
            if (['hidden', 'auto', 'scroll', 'clip'].includes(style.overflowY)) {
                top = Math.max(top, rect.top); bottom = Math.min(bottom, rect.bottom);
            }
        }
        return {x: Math.round(box.x), y: Math.round(box.y), w: Math.round(box.width), h: Math.round(box.height),
            visibleW: Math.max(0, Math.round(right - left)), visibleH: Math.max(0, Math.round(bottom - top))};
    }
    const canvas = document.querySelector('#analysisPreviewGraph .impact-map-node').closest('svg');
    return {viewport: [innerWidth, innerHeight], scrollY, overflow: document.documentElement.scrollWidth - innerWidth,
        input: bounds(document.getElementById('businessText')), canvas: bounds(canvas),
        nodes: [...canvas.querySelectorAll('.impact-map-node')].map(node => ({
            title: [...node.querySelectorAll('.impact-map-node-title')].map(line => line.textContent).join(' '),
            ...bounds(node)
        }))};
}

for (const viewport of [{width: 1366, height: 768}, {width: 1280, height: 720}, {width: 768, height: 1024},
    {width: 390, height: 844}, {width: 640, height: 360}, {width: 390, height: 450}, {width: 320, height: 568}]) {
    test(`editing and live diagram share a viewport at ${viewport.width}x${viewport.height}`, async () => {
        const page = await liveWritingPage(viewport);
        try {
            const input = page.locator('#businessText');
            const live = page.locator('#analysisPreviewLive');
            await live.focus();
            await page.keyboard.press('Space');
            await expect(live).toBeChecked();
            await expect(page.locator('#analysisPreviewStatus')).toHaveText(/Anforderung/);
            await expect(page.locator('#analysisPreviewResults')).toBeHidden();
            await input.fill('Das Gremium erstellt den Bewertungsbericht.');
            await page.keyboard.press('Space');
            const graph = page.locator('#analysisPreviewGraph');
            await graph.locator('.impact-map-node').first().waitFor();
            await page.waitForFunction(() => document.querySelector('#analysisPreviewGraph .impact-map-workbench')?.dataset.fitState === 'complete');
            assert.equal(await input.evaluate(el => document.activeElement === el && el.selectionStart === el.value.length), true);
            // Native focus and graph fitting can both initiate smooth scrolling. Measure
            // only once the editor and rendered SVG have settled in the viewport.
            await page.waitForFunction(() => {
                const positions = [scrollY, document.getElementById('businessText').getBoundingClientRect().top,
                    document.querySelector('#analysisPreviewGraph svg').getBoundingClientRect().top].join(',');
                const previous = window.lastWritingLayout;
                window.lastWritingLayout = {positions, stableFrames: previous?.positions === positions ? previous.stableFrames + 1 : 0};
                return window.lastWritingLayout.stableFrames >= 6;
            });
            const result = await page.evaluate(measureWritingViewport);
            if (process.env.TAXONOMY_UI_OUTPUT_ROOT) {
                const directory = path.join(process.env.TAXONOMY_UI_OUTPUT_ROOT, 'live-writing');
                await mkdir(directory, {recursive: true});
                const name = `${viewport.width}x${viewport.height}`;
                await writeFile(path.join(directory, `${name}.json`), JSON.stringify(result, null, 2) + '\n');
                await page.screenshot({path: path.join(directory, `${name}.png`)});
            }
            assert.equal(result.overflow, 0, 'Writing should not require horizontal page scrolling');
            assert.ok(result.input.visibleH >= 44, 'At least two lines of the actual input remain visible');
            assert.ok(result.canvas.visibleW >= 260 && result.canvas.visibleH >= 100,
                `Editing must leave usable diagram space in this viewport: ${JSON.stringify(result)}`);
            assert.ok(result.nodes.some(node => node.title && node.visibleW >= node.w - 1 && node.visibleH >= node.h - 1 && node.h > 0),
                'At least one complete labeled graph node is visible alongside the focused input');
            await page.keyboard.press('Tab');
            const jump = page.locator('#analysisWorkspacePreviewJump');
            await expect(jump).toBeFocused();
            await page.keyboard.press('Enter');
            await expect(graph.locator('svg')).toBeFocused();
            const question = page.locator('#analysisPreviewQuestion');
            await question.focus();
            await page.keyboard.press('End');
            await expect(question).toHaveValue('conditions');
            await page.keyboard.press('Home');
            await expect(question).toHaveValue('overview');
            const back = page.locator('#analysisPreview .analysis-preview-input-link');
            await back.focus();
            await page.keyboard.press('Enter');
            await expect(input).toBeFocused();
            await page.waitForFunction(() => {
                const editor = document.getElementById('businessText').getBoundingClientRect();
                const diagram = document.querySelector('#analysisPreviewGraph svg').getBoundingClientRect();
                return editor.top >= -0.5 && diagram.top >= -0.5 && editor.bottom <= innerHeight + 0.5
                    && diagram.bottom <= innerHeight + 0.5;
            }).catch(async error => {
                throw new Error(JSON.stringify(await page.evaluate(measureWritingViewport)), {cause:error});
            });
            const returned = await page.evaluate(measureWritingViewport);
            assert.equal(returned.input.visibleH, returned.input.h, 'The return link brings the whole editor back into view');
            assert.equal(returned.canvas.visibleH, returned.canvas.h, 'Returning to the requirement also restores its live diagram');

            // Return to the visible field from a slightly different reading position.
            await input.evaluate(el => {
                el.blur();
                window.scrollBy({top:4, behavior:'instant'});
            });
            await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))));
            const readingPosition = await page.evaluate(() => scrollY);
            const field = await input.boundingBox();
            await page.mouse.click(field.x + 12, field.y + 12);
            assert.equal(await page.evaluate(() => scrollY), readingPosition, 'Clicking inside a visible editor preserves the reading position');

            if (viewport.width === 390 && viewport.height === 844) {
                await page.setViewportSize({width: 390, height: 450});
                await expect(input).toBeFocused();
                await page.waitForFunction(() => {
                    const editor = document.getElementById('businessText').getBoundingClientRect();
                    const canvas = document.querySelector('#analysisPreviewGraph svg').getBoundingClientRect();
                    return editor.top >= 0 && editor.bottom <= innerHeight && canvas.top + 100 <= innerHeight;
                });
            }
            if (viewport.width === 1366) {
                const layers = page.locator('#analysisPreviewLayersButton');
                await layers.focus();
                await page.keyboard.press('Enter');
                for (const [width, host] of [[390, '#analysisInlinePreviewHost'], [1366, '#analysisPreviewHost']]) {
                    await page.setViewportSize({width, height: viewport.height});
                    await expect(page.locator(host + ' > #analysisPreview')).toHaveCount(1);
                    await expect(page.locator('#analysisPreview')).toHaveCount(1);
                    await expect(layers).toBeFocused();
                    await expect(layers).toHaveAttribute('aria-pressed', 'true');
                }
            }
            await input.fill('');
            await expect(page.locator('#analysisPreviewResults')).toBeHidden();
            await expect(page.locator('#analysisPreviewStatus')).toHaveText(/Anforderung/);
            await expect(live).toBeChecked();
        } finally { await finish(page); }
    });
}

test('wide button labels keep the refine action and live diagram in view with the editor on a short screen', async () => {
    const page = await liveWritingPage({width: 390, height: 450});
    try {
        // A wider system font can push the action onto an extra row. Recreate
        // that pressure even on runners without the same fonts installed.
        await page.addStyleTag({content: '.analysis-preview-controls .btn { letter-spacing: .1em; }'});
        await page.locator('#analysisPreviewLive').check();
        await page.locator('#businessText').fill('Das Gremium erstellt den Bewertungsbericht.');
        await page.locator('#analysisPreviewGraph .impact-map-node').first().waitFor();
        await page.locator('#analysisPreview .analysis-preview-input-link').press('Enter');
        await expect(page.locator('#businessText')).toBeFocused();
        const layout = await page.evaluate(measureWritingViewport);
        assert.equal(layout.overflow, 0);
        assert.equal(layout.input.visibleH, layout.input.h);
        assert.equal(layout.canvas.visibleH, layout.canvas.h);
        const action = page.locator('#analysisPreviewRefine');
        await expect(action).toBeInViewport({ratio: 1});
        assert.equal((await action.boundingBox()).y, (await page.locator('#analysisPreviewGraphButton').boundingBox()).y);
        assert.ok(await action.evaluate(el => el.scrollWidth <= el.clientWidth && el.scrollHeight <= el.clientHeight));
    } finally { await finish(page); }
});

test('a visual-viewport-only keyboard leaves the focused requirement and a readable diagram visible', async () => {
    const page = await liveWritingPage({width: 390, height: 844});
    try {
        const input = page.locator('#businessText');
        await page.locator('#analysisPreviewLive').check();
        await input.fill('Das Gremium erstellt den Bewertungsbericht.');
        await page.locator('#analysisPreviewGraph .impact-map-node').first().waitFor();
        // Mobile engines can keep the layout viewport unchanged when showing a keyboard.
        await page.evaluate(() => {
            Object.defineProperties(visualViewport, {
                height: {configurable:true, get:() => 450}, offsetTop: {configurable:true, get:() => 18}
            });
            visualViewport.dispatchEvent(new Event('resize'));
        });
        await input.press('End');
        await page.keyboard.insertText(' ');
        await expect(input).toBeFocused();
        assert.equal(await page.evaluate(() => innerHeight), 844);
        await page.waitForFunction(() => {
            const top = visualViewport.offsetTop, bottom = top + visualViewport.height;
            const visible = element => {
                const box = element.getBoundingClientRect();
                return box.height > 0 && box.top >= top - 1 && box.bottom <= bottom + 1;
            };
            return visible(document.getElementById('businessText')) && visible(document.querySelector('#analysisPreviewGraph svg'))
                && [...document.querySelectorAll('#analysisPreviewGraph .impact-map-node')].some(visible);
        }, null, {timeout:3000});
        await page.evaluate(() => {
            delete visualViewport.height;
            delete visualViewport.offsetTop;
            visualViewport.dispatchEvent(new Event('resize'));
        });
        await expect(input).toBeFocused();
    } finally { await finish(page); }
});

test('opening the live summary beside a filled requirement keeps the text and graph visible', async () => {
    const page = await liveWritingPage({width: 390, height: 844});
    try {
        const requirement = 'Das Gremium erstellt den begründeten Bewertungsbericht.';
        const input = page.locator('#businessText');
        await input.fill(requirement);
        await page.locator('#analysisPreview > summary').click();
        await expect(page.locator('#analysisPreviewLive')).toBeChecked();
        await page.locator('#analysisPreviewGraph .impact-map-node').first().waitFor();
        await page.waitForFunction(() => document.querySelector('#analysisPreviewGraph .impact-map-workbench')?.dataset.fitState === 'complete');
        const view = await page.evaluate(measureWritingViewport);
        assert.equal(view.input.visibleH, view.input.h, 'The full requirement remains above the diagram');
        assert.equal(view.canvas.visibleH, view.canvas.h, 'The live SVG is visible after opening either preview control');
        await expect(input).toHaveValue(requirement);
    } finally {
        await page.close();
    }
});

test('a suggested fragment keeps the live diagram and the editor visible while typing', async () => {
    const page = await liveWritingPage({width: 390, height: 844});
    try {
        await page.evaluate(() => {
            const readScope = window.TaxonomyAnalysisScope.read;
            window.TaxonomyAnalysisScope.read = () => ({...readScope(),
                architectureFragments: document.getElementById('analysisArchitectureFragments').checked});
            const preview = window.AnalysisApi.preview;
            window.AnalysisApi.preview = async payload => {
                const result = await preview(payload);
                if (payload.architectureFragments && payload.businessText.includes('Bericht')) {
                    result.architectureFragments = [{id: 'APPLICATION_DECISION', status: 'SUGGESTED',
                        candidates: result.nodes.map(node => ({code: node.code})),
                        recordedRelationships: result.relationships}];
                }
                return result;
            };
        });
        const input = page.locator('#businessText');
        await page.locator('#analysisArchitectureFragments').check();
        await page.locator('#analysisPreviewLive').check();
        await input.fill('Das Gremium prüft die Anfrage.');
        await expect(page.locator('#analysisPreviewGraph .impact-map-node')).toHaveCount(2);
        await input.fill('Das Gremium erstellt den Bericht.');
        await expect(page.locator('#analysisPreviewQuestion')).toHaveValue('fragments');
        await expect(page.locator('#analysisPreviewGraphButton')).toHaveAttribute('aria-pressed', 'true');
        await expect(page.locator('#analysisPreviewGraph .impact-map-edge-group')).toHaveCount(1);
        await expect(input).toBeFocused();
        const visible = await page.evaluate(measureWritingViewport);
        assert.equal(visible.input.visibleH, visible.input.h);
        assert.equal(visible.canvas.visibleH, visible.canvas.h);
        await page.locator('#analysisPreviewLayersButton').click();
        await input.fill('Das Gremium ergänzt den Bericht.');
        await expect(page.locator('#analysisPreviewLayersButton')).toHaveAttribute('aria-pressed', 'true');
        await expect(page.locator('#analysisPreviewComponents')).toBeVisible();
    } finally { await page.close(); }
});

for (const width of [390, 1280]) test(`decision result filtering keeps its control under the pointer and keyboard focus (${width}px)`, async () => {
    const page = await fixture('de', width);
    try {
        await loadD3(page);
        await page.addScriptTag({path: path.join(resources, 'static/js/core/taxonomy-views.js')});
        await page.evaluate(() => {
            const panel = document.createElement('div');
            panel.className = 'taxonomy-browser-body';
            panel.style.cssText = 'overflow:auto;max-height:60vh';
            const tree = document.getElementById('taxonomyTree');
            tree.replaceWith(panel);
            panel.appendChild(tree);
            let root = {code: 'leaf', name: 'Leaf', children: []};
            const scores = {leaf: 80};
            for (let i = 0; i < 18; i++) {
                root = {code: 'parent-' + i, name: 'Parent', children: [root]};
                scores[root.code] = 90;
            }
            window.drawDecision = analysisKey => {
                TaxonomyViews.prepareDiagramContext(tree, {analysisKey, view: 'decision'});
                TaxonomyViews.renderDecisionMap(tree, [root], scores);
            };
            window.drawDecision('one');
        });
        const leaves = page.locator('#dmFilterLeaves');
        const minimum = page.locator('#dmMinScore');
        const rows = page.locator('#decision-table-body tr');
        await expect(rows).toHaveCount(19);
        await expect(page.locator('#taxonomyTree')).toHaveAttribute('data-transitions-complete', 'true');
        await leaves.focus();
        const position = () => leaves.evaluate(box => [box.getBoundingClientRect().x, box.getBoundingClientRect().y]);
        await leaves.evaluate(box => {
            const panel = box.closest('.taxonomy-browser-body');
            panel.scrollTop += box.getBoundingClientRect().top - panel.getBoundingClientRect().top - panel.clientHeight / 2;
        });
        const before = await position();
        if (width === 390) await page.locator('label[for="dmFilterLeaves"]').click();
        else await page.keyboard.press('Space');
        await expect(rows).toHaveCount(1);
        await expect(rows).toContainText('leaf');
        assert.deepEqual(await position(), before);
        await minimum.fill('65');
        for (const field of [minimum, leaves]) {
            await field.focus();
            const previous = await position();
            await page.evaluate(() => window.drawDecision('one'));
            await expect(field).toBeFocused();
            await expect(leaves).toBeChecked();
            await expect(minimum).toHaveValue('65');
            await expect(rows).toHaveCount(1);
            assert.deepEqual(await position(), previous);
        }
        await page.locator('#businessText').focus();
        await page.evaluate(() => window.drawDecision('two'));
        await expect(leaves).not.toBeChecked();
        await expect(minimum).toHaveValue('0');
        await expect(rows).toHaveCount(19);
        await expect(page.locator('#businessText')).toBeFocused();
        assert.deepEqual(page.uiErrors, []);
    } finally { await page.close(); }
});
