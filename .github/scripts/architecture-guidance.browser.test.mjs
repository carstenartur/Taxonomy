import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile,mkdir} from 'node:fs/promises';
import {fileURLToPath,pathToFileURL} from 'node:url';
import {chromium} from '@playwright/test';

const root = new URL('../../taxonomy-app/src/main/resources/static/',import.meta.url);
const output = process.env.TAXONOMY_UI_OUTPUT_ROOT
    ? pathToFileURL(process.env.TAXONOMY_UI_OUTPUT_ROOT + '/architecture-guidance/')
    : new URL('../../target/architecture-guidance/',import.meta.url);
const scripts = ['js/shared/architecture-projection.js','js/portfolio/candidate-review-evidence.js',
    'js/core/taxonomy-assessment-reports.js','js/core/taxonomy-assessment-relations.js',
    'js/core/taxonomy-assessment-view.js'];
const files = new Set([...scripts,'architecture-guidance/panel.js']);
const profile = JSON.parse(await readFile(new URL(
    '../../taxonomy-knowledge/src/main/resources/data/architecture-guidance/naf41.json',import.meta.url),'utf8'));
const base = 'http://localhost/tenant/';
const fixture = {includedElements:[
    {nodeCode:'CR-1037',taxonomySheet:'Core Services',title:'Messaging'},
    {nodeCode:'CP-1122',taxonomySheet:'Capabilities',title:'Communications'}
],includedRelationships:[{sourceCode:'CR-1037',targetCode:'CP-1122',relationType:'FULFILLS',
    origin:'TAXONOMY_SEED',relationCategory:'seed'}],guidance:{
        profileId:'naf41',edition:'archived',evaluatorVersion:'v1',profileSha256:'a'.repeat(64),inputSha256:'b'.repeat(64),
        publications:profile.publications,
        references:profile.mappings.map(m => ({...m,owner:m.view,status:m.level})),
        findings:profile.views.map(v=>({...v,viewId:v.id,scope:'ANALYSIS',
            status:v.manual?'MANUAL':v.id==='C1-S1'?'OBSERVED':'INCONCLUSIVE',
            witnesses:v.id==='C1-S1'?['CR-1037 → CP-1122']:[]}))
    }};

for (const [lang,width] of [['de',390],['en',1280]]) {
    test('Guidance on saved analysis · ' + lang, async t => {
        const browser = await chromium.launch({headless:true,
            ...(process.env.CHROMIUM_EXECUTABLE ? {executablePath:process.env.CHROMIUM_EXECUTABLE} : {})});
        t.after(()=>browser.close());
        const page = await browser.newPage({viewport:{width,height:900}});
        page.setDefaultTimeout(5000);
        const errors = [];
        page.on('pageerror', e=>errors.push(e.message));
        let loads = 0;
        await page.route('**/*',async route=>{
            const url = route.request().url();
            if (url === base) return route.fulfill({contentType:'text/html',body:
                '<!doctype html><html lang="' + lang + '"><meta charset="utf-8"><body>' +
                '<div id="architectureViewPanel"><div id="architectureViewContent"></div></div>' +
                '<div id="relationSearchReportPanel"></div></body></html>'});
            const name = url.startsWith(base) && url.slice(base.length);
            if (name && name.endsWith('.json')) loads++;
            if (!files.has(name)) return route.abort();
            return route.fulfill({contentType:'text/javascript',
                body:await readFile(new URL(name,root))});
        });
        await page.goto(base);
        if (process.env.BOOTSTRAP_CSS) await page.addStyleTag({path:process.env.BOOTSTRAP_CSS});
        for (const script of scripts) await page.addScriptTag({url:base+script});
        await page.evaluate(view=>{
            window.review = window.TaxonomyAssessmentView.create({
                state:{},translate:key=>key,escapeHtml:v=>String(v??''),scoreText:()=>'-',
                architectureTitleWithOriginal:e=>e.title,isGermanLocale:()=>document.documentElement.lang==='de'
            });
            window.review.renderArchitectureView(view);
        },fixture);
        const summary = page.locator('#architectureViewContent > details > summary').filter({hasText:'NAF 4.1'});
        const block = summary.locator('..');
        assert.equal(loads,0);
        await summary.focus();
        await page.keyboard.press('Enter');
        const select = block.locator('select');
        await select.waitFor();
        assert.equal(loads,0);
        assert.ok(await select.evaluate(el=>el.getBoundingClientRect().right <= innerWidth));
        assert.equal(await select.inputValue(),'C1-S1');
        assert.equal(await select.locator('option').count(),47);
        assert.match(await block.innerText(),/CR-1037 → CP-1122/);
        await select.selectOption('L4');
        const guide = profile.publications.find(p => p.id === 'archimate41');
        assert.equal(await block.locator('a[href="' + guide.url + '#page=79"]').count(),1);
        assert.equal(await block.locator('a[href*="cover-en.pdf#page="]').count(),0);
        assert.match(await block.innerText(),/nicht entscheidbar|Inconclusive/);
        await mkdir(output,{recursive:true});
        await block.screenshot({path:fileURLToPath(new URL(lang+'-guidance.png',output))});
        await select.selectOption('L2-L3');
        assert.match(await block.innerText(),/Manuell prüfen|Manual review/);
        await block.locator('details > summary').last().click();
        assert.match(await block.innerText(),/archived/);
        await page.evaluate(view=>window.review.renderArchitectureView({...view,guidance:null}),fixture);
        assert.equal(await summary.count(),0);
        await page.evaluate(view=>window.review.renderArchitectureView({...view,
            relationSearchReport:{policy:'candidate-review-v9/decision-polarity-v1'}}),fixture);
        assert.equal(await summary.count(),0);
        assert.deepEqual(errors,[]);
    });
}
