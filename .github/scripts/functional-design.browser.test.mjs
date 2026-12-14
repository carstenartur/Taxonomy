import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {chromium} from 'playwright';

const resources = resolve(process.env.TAXONOMY_TEST_RESOURCE_ROOT || 'taxonomy-app/src/main/resources');

for (const [locale, width] of [['de', 390], ['en', 1366]]) {
    test('saved design reaches exact passages, counterpart, cited component and clarification · ' + locale, async () => {
        const browser = await chromium.launch({executablePath:process.env.CHROMIUM_EXECUTABLE, headless:true,
            args:['--no-sandbox', '--disable-dev-shm-usage']});
        try {
            const page = await browser.newPage({viewport:{width, height:800}});
            const errors = [];
            page.on('pageerror', err => errors.push(err.message));
            await page.route('https://example.test/**', route => route.fulfill({contentType:'text/html',
                body:'<!doctype html><meta charset="UTF-8"><main class="architecture-snapshot-surface"></main>'}));
            await page.goto('https://example.test/');
            const template = await readFile(resolve(resources, 'templates/architecture-workbench.html'), 'utf8');
            const dictionary = await readFile(resolve(resources, 'i18n/messages' + (locale === 'de' ? '_de' : '') + '.properties'), 'utf8');
            await page.evaluate(({template, locale, dictionary}) => {
                const labels = Object.fromEntries(dictionary.split('\n').filter(line => line.includes('='))
                    .map(line => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]));
                window.TaxonomyI18n = {getLocale:() => locale, resolveUrl:path => '/tenant' + path,
                    t:(key, ...args) => (labels[key] || key).replace(/\{(\d+)\}/g, (_, i) => args[i])};
                const dom = new DOMParser().parseFromString(template, 'text/html');
                const panel = dom.getElementById('functionalDesign');
                for (const child of panel.querySelectorAll('*')) {
                    const key = child.getAttribute('th:text')?.slice(2, -1);
                    if (key) child.textContent = window.TaxonomyI18n.t(key);
                }
                document.querySelector('main').append(panel);
            }, {template, locale, dictionary});
            await page.addStyleTag({path:resolve(resources,'static/css/architecture-workbench.css')});
            for (const file of ['shared/architecture-workflow.js', 'functional-design.js'])
                await page.addScriptTag({path:resolve(resources, 'static/js', file)});

            await page.evaluate(() => {
                const passages = ['A clerk signs the record.', 'The office receives the record.', 'Owner of the archive?'];
                const original = passages.join('\n');
                const source = passages.map(exactText => ({start:original.indexOf(exactText),
                    end:original.indexOf(exactText) + exactText.length, exactText}));
                window.designFixture = {projectId:3, requirementId:8, snapshotId:'saved-a', workspaceId:'blue',
                    branchName:'review/A', exportProvenance:{repositoryId:'catalogue'}, requirementText:original,
                    nodeEvidence:{'C-1':{contributions:[{quote:'A clerk signs the record.'}]},
                        'C-2':{contributions:[{quote:'the record'}]}},
                    scene:{nodes:[{id:'C-1', label:'Signing'}, {id:'C-2', label:'Generic'}]},
                    functionalDesign:{status:'PARTIAL', steps:[
                        {id:'S1', actor:'clerk', role:'Sender', action:'Sign', object:'record', outputState:'signed', kind:'FUNCTION', derivation:{origin:'MODEL'}, source:source[0]},
                        {id:'S2', actor:'office', role:'Recipient', action:'Receive', object:'record', inputState:'signed', kind:'FUNCTION', source:source[1]}],
                    transfers:[{fromStep:'S1', toStep:'S2', object:'record', state:'signed', derivation:{origin:'STATE_MATCH'}, source:source[1]}],
                    gaps:['Responsibility for archiving is open.'], unassessedSources:[source[2]]}};
                const panel = document.getElementById('functionalDesign');
                window.TaxonomyFunctionalDesign.render(panel, window.designFixture, id => panel.dataset.selected = id);
            });
            const panel = page.locator('#functionalDesign');
            assert.equal(await panel.evaluate(el => el.open), true);
            assert.equal(await page.locator('#functionalStep').inputValue(), 'S1');
            assert.match(await page.locator('#functionalStatus').textContent(), /Unvollständiger Entwurf|Partial design/);
            const buttons = page.locator('#functionalStepDetail');
            assert.match(await buttons.textContent(), /Sprachmodell|Language model/);
            assert.match(await buttons.textContent(), /Zustandsabgleich|unique state match/);
            let show = buttons.getByRole('button', {name:locale === 'de' ? 'Originalstelle anzeigen' : 'Show original passage'});
            await show.first().focus();
            await page.keyboard.press('Enter');
            assert.equal(await page.locator('mark:focus').textContent(), 'A clerk signs the record.');
            await show.last().click();
            assert.equal(await page.locator('mark:focus').textContent(), 'The office receives the record.');
            await buttons.getByRole('button', {name:/Recipient · Receive/}).click();
            assert.equal(await page.locator('#functionalStep').inputValue(), 'S2');
            assert.equal(await page.locator('h3:focus').textContent(), 'Receive');
            await buttons.getByRole('button', {name:/Sender · Sign/}).click();
            assert.equal(await buttons.getByRole('button', {name:/C-2/}).count(), 0, 'ambiguous repeated text must not assign a component');
            await buttons.getByRole('button', {name:/C-1/}).click();
            assert.equal(await panel.getAttribute('data-selected'), 'C-1');
            await panel.locator(':scope > summary').click();
            await page.locator('#functionalGaps summary').click();
            await page.locator('#functionalGapList button').click();
            assert.equal(await page.locator('mark:focus').textContent(), 'Owner of the archive?');
            assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
            const href = new URL(await page.locator('#functionalClarify').getAttribute('href'), page.url());
            assert.equal(href.pathname, '/tenant/projects/3/requirements/8');
            assert.equal(href.searchParams.get('snapshot'), 'saved-a');
            assert.equal(href.searchParams.get('clarify'), 'architecture');
            assert.equal(href.searchParams.get('branch'), 'review/A');
            assert.equal(href.hash, '#reformulationOffers');
            await page.evaluate(() => {
                const panel = document.getElementById('functionalDesign');
                const data = window.designFixture;
                window.TaxonomyFunctionalDesign.render(panel, {...data, scene:{nodes:[]}}, () => {});
            });
            assert.match(await page.locator('#functionalStatus').textContent(), /keine Katalogelemente|no catalogue elements/);
            await page.evaluate(() => window.TaxonomyFunctionalDesign.render(document.getElementById('functionalDesign'), {scene:{nodes:[]}}));
            assert.equal(await panel.isVisible(), false, 'a legacy snapshot must not inherit the previous design');
            await page.evaluate(() => {
                const data = window.designFixture;
                const withoutQuestions = {...data.functionalDesign, status:'PROPOSED', gaps:[], unassessedSources:[]};
                window.TaxonomyFunctionalDesign.render(document.getElementById('functionalDesign'), {...data, functionalDesign:withoutQuestions}, () => {});
            });
            assert.equal(await page.locator('#functionalGaps').isVisible(), false);
            const clarify = panel.getByRole('link', {name:locale === 'de' ? 'Ablauf in der Anforderung klären' : 'Clarify the workflow in the requirement'});
            assert.equal(await clarify.isVisible(), true);
            await clarify.focus();
            await Promise.all([page.waitForURL(href.href), page.keyboard.press('Enter')]);
            assert.equal(new URL(page.url()).searchParams.get('workspaceId'), 'blue');
            assert.deepEqual(errors, []);
        } finally { await browser.close(); }
    });
}
