import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {chromium} from 'playwright';

const resources = resolve(process.env.TAXONOMY_TEST_RESOURCE_ROOT || 'taxonomy-app/src/main/resources');

async function checkReviewQuestions(page, locale) {
    const de = locale === 'de';
    const quote = de ? 'Das Amt verwaltet Anträge.' : 'The office manages requests.';
    const question = de ? 'Wer prüft die Anträge vor der Weitergabe an die zuständige Fachabteilung?'
        : 'Who checks the requests before they are forwarded to the responsible department?';
    const text = '📄 ' + quote + '\n' + quote;
    const source = {start:text.lastIndexOf(quote), end:text.length, exactText:quote};
    const design = {status:'PARTIAL', steps:[], transfers:[], gaps:['Open scope'], unassessedSources:[],
        reviewQuestions:[{source, question}, {source:{...source, exactText:'Stale text'}, question:'Stale question'}]};
    const title = de ? 'Prüffragen (1)' : 'Review questions (1)';
    const pattern = de ? 'Vorschlag aus einem Ablaufmuster' : 'Suggested by a workflow pattern';
    await page.evaluate(({design, text}) => {
        const editor = document.createElement('textarea');
        editor.value = text;
        const region = document.createElement('section');
        region.id = 'question-preview';
        document.querySelector('main').prepend(editor, region);
        window.showPreview = (functionalPreview, enabled = true) => window.TaxonomyArchitecturePreview.fragments(
            region, {architectureFragments:[], nodes:[], functionalPreview}, {
                enabled, submittedText:text, t:(key, ...args) => window.TaxonomyI18n.t('analysis.preview.' + key, ...args),
                element:(tag, text, className) => Object.assign(document.createElement(tag),
                    {textContent:text || '', className:className || ''}),
                onSource:span => { editor.focus(); editor.setSelectionRange(span.start, span.end); }
            });
        editor.focus();
        editor.setSelectionRange(1, 1);
        window.showPreview(design);
    }, {design, text});
    const preview = page.locator('#question-preview');
    const editor = page.locator('textarea');
    assert.equal(await editor.evaluate(el => document.activeElement === el && el.selectionStart === 1), true);
    assert.deepEqual(await preview.locator('summary').allTextContents(), [title]);
    assert.doesNotMatch(await preview.textContent(), /Stale|C3|fragments\.|No fragment|Kein Baustein/);
    await preview.getByText(title, {exact:true}).click();
    assert.ok((await preview.textContent()).includes(question));
    const jump = preview.getByRole('button', {name:question});
    await jump.focus();
    await jump.scrollIntoViewIfNeeded();
    assert.equal(await jump.evaluate(button => {
        const rect = button.getBoundingClientRect();
        return rect.left >= 0 && rect.right <= innerWidth && button.contains(
            document.elementFromPoint(rect.left + rect.width / 2, rect.top + rect.height / 2));
    }), true);
    await page.keyboard.press('Enter');
    assert.deepEqual(await editor.evaluate(el => [el.selectionStart, el.selectionEnd]), [source.start, source.end]);

    design.steps = [{id:'S1', actor:'Team A', role:'', kind:'FUNCTION', action:de ? 'Antrag prüfen' : 'Check request',
        source, derivation:{origin:'PATTERN'}}];
    await page.evaluate(({design, text}) => {
        window.showPreview(design);
        window.TaxonomyFunctionalDesign.render(document.getElementById('functionalDesign'),
            {requirementText:text, functionalDesign:design, scene:{nodes:[]}});
    }, {design, text});
    await preview.locator('summary').filter({hasNotText:title}).click();
    assert.ok((await preview.locator('ol').textContent()).includes(pattern));
    assert.doesNotMatch(await preview.textContent(), /C3|building blocks|Bausteinen|fragments\./);
    await page.evaluate(design => window.showPreview({...design, reviewQuestions:[]}), design);
    assert.equal(await preview.locator('h2').textContent(), de ? 'Anforderung prüfen' : 'Requirement review');
    assert.equal(await preview.locator('summary').count(), 1);
    const stepText = await page.locator('#functionalStepDetail').textContent();
    assert.ok(stepText.includes(pattern));
    assert.ok(stepText.includes(de ? 'Vorgeschlagener Akteur' : 'Proposed actor'));
    assert.equal(await page.locator('#functionalGapList').textContent(), 'Open scope');
    const panel = page.locator('#functionalDesign');
    const questions = panel.locator('details').filter({hasText:title});
    await questions.locator('summary').click();
    assert.ok((await questions.textContent()).includes(question));
    assert.doesNotMatch(await panel.textContent(), /Stale/);
    await questions.getByRole('button', {name:question}).click();
    assert.equal(await page.locator('mark:focus').textContent(), quote);
    assert.equal(await page.locator('mark:focus').evaluate(mark => mark.previousSibling.textContent.length), source.start);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
    const objects = de ? ['Prüfsumme', 'Werkzeuge'] : ['Checksum', 'Tools'];
    const requirements = objects.map((object, i) => ({
        id:'S' + (i + 1), kind:i ? 'QUALITY' : 'CONSTRAINT', action:de ? 'Stand prüfen' : 'Check version',
        role:de ? 'Prüfstelle' : 'Verifier', object, derivation:{origin:'PATTERN'}
    }));
    const inventory = objects.join(de ? ' und ' : ' and ');
    await page.evaluate(({requirements, inventory}) => {
        const source = {start:0, end:inventory.length, exactText:inventory};
        const functionalDesign = {status:'PARTIAL', steps:requirements.map(step => ({...step, source}))};
        window.TaxonomyFunctionalDesign.render(document.getElementById('functionalDesign'),
            {requirementText:inventory, functionalDesign, scene:{nodes:[]}});
        window.TaxonomyArchitecturePreview.fragments(document.getElementById('question-preview'),
            {functionalPreview:functionalDesign, architectureFragments:[]}, {
                enabled:true, submittedText:inventory, t:(key, ...args) => window.TaxonomyI18n.t('analysis.preview.' + key, ...args),
                element:(tag, text) => Object.assign(document.createElement(tag), {textContent:text || ''})
            });
    }, {requirements, inventory});
    const options = await page.locator('#functionalStep option').allTextContents();
    for (const [i, object] of objects.entries()) assert.ok(options[i].includes(object), options[i]);
    await page.locator('#functionalStep').selectOption('S2');
    assert.ok((await page.locator('#functionalStepDetail').textContent()).includes(objects[1]));
    const heading = de ? 'Prüfpunkte (2)' : 'Review items (2)';
    assert.equal(await preview.locator('summary').textContent(), heading);
    assert.equal(await page.locator('#functionalSummary').textContent(), heading);
    assert.equal(await page.locator('#functionalStepLabel').textContent(), de ? 'Prüfpunkt auswählen' : 'Inspect a review item');
    await preview.locator('summary').click();
    assert.equal(await preview.locator('ol').count(), 0);
    const labels = await preview.locator('li strong').allTextContents();
    assert.ok(labels[0].includes(de ? 'Randbedingung' : 'Constraint'));
    assert.ok(labels[1].includes(de ? 'Qualitätsanforderung' : 'Quality requirement'));
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
    const common = requirements.map(step => ({...step, kind:'CONSTRAINT', source}));
    await page.evaluate(steps => window.showPreview({steps}), common);
    await preview.locator('summary').click();
    assert.equal(await preview.locator('li').count(), 2);
    assert.equal(await preview.getByRole('button').count(), 1);
    assert.deepEqual(await preview.locator('li').allTextContents(), objects);
    await preview.getByRole('button').click();
    assert.deepEqual(await editor.evaluate(el => [el.selectionStart, el.selectionEnd]), [source.start, source.end]);
    await page.evaluate(steps => window.showPreview({steps}), [
        common[0], {...common[1], source:{...source, start:3, end:3 + quote.length}}]);
    await preview.locator('summary').click();
    assert.equal(await preview.getByRole('button').count(), 2);
    await page.evaluate(() => {
        window.showPreview(null, false);
        window.TaxonomyFunctionalDesign.render(document.getElementById('functionalDesign'), window.designFixture);
    });
    assert.equal(await preview.textContent(), '');
    assert.equal(await questions.count(), 0);
}

async function checkFieldLayout(detail, stacked) {
    const fields = await detail.locator('.functional-fields dt').evaluateAll(labels => labels.map(label => {
        const value = label.nextElementSibling;
        const term = label.getBoundingClientRect();
        const description = value.getBoundingClientRect();
        // A label can wrap at spaces. A single word must stay on one line.
        const broken = [];
        for (const word of label.textContent.matchAll(/\S+/g)) {
            const range = document.createRange();
            range.setStart(label.firstChild, word.index);
            range.setEnd(label.firstChild, word.index + word[0].length);
            if (range.getClientRects().length !== 1) broken.push(word[0]);
        }
        return {label:label.textContent, broken,
            fits:label.scrollWidth <= label.clientWidth && value.scrollWidth <= value.clientWidth,
            below:description.top >= term.bottom && Math.abs(description.left - term.left) < 1,
            beside:description.left >= term.right && Math.abs(description.top - term.top) < 1};
    }));
    assert.ok(fields.length >= 6, 'step detail must contain the translated fields');
    for (const field of fields) {
        assert.deepEqual(field.broken, [], field.label + ' must not split within a word');
        assert.ok(field.fits, field.label + ' and its value must fit their cells');
        assert.ok(stacked ? field.below : field.beside, 'unexpected field layout for ' + field.label);
    }
}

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
            const suffix = (locale === 'de' ? '_de' : '') + '.properties';
            const dictionary = (await Promise.all([
                readFile(resolve(resources, 'i18n/messages' + suffix), 'utf8'),
                readFile(new URL('../../taxonomy-reporting/src/main/resources/i18n/messages_architecture_fragments' + suffix,
                    import.meta.url), 'utf8')
            ])).join('\n');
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
            for (const file of ['shared/architecture-workflow.js', 'shared/architecture-preview.js', 'functional-design.js'])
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
                        {id:'S2', actor:'office', role:'Recipient', action:'Receive', object:'record', inputState:'signed',
                            condition:'Signature reference ' + 'a'.repeat(64), kind:'FUNCTION', source:source[1]}],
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
            await checkFieldLayout(buttons, width === 390);
            let show = buttons.getByRole('button', {name:locale === 'de' ? 'Originalstelle anzeigen' : 'Show original passage'});
            await show.first().focus();
            await page.keyboard.press('Enter');
            assert.equal(await page.locator('mark:focus').textContent(), 'A clerk signs the record.');
            await show.last().click();
            assert.equal(await page.locator('mark:focus').textContent(), 'The office receives the record.');
            await buttons.getByRole('button', {name:/Recipient · Receive/}).click();
            assert.equal(await page.locator('#functionalStep').inputValue(), 'S2');
            assert.equal(await page.locator('h3:focus').textContent(), 'Receive');
            await checkFieldLayout(buttons, width === 390);
            if (width === 1366) {
                await buttons.evaluate(el => el.style.maxWidth = '330px');
                await checkFieldLayout(buttons, true);
                await buttons.evaluate(el => el.style.removeProperty('max-width'));
                await checkFieldLayout(buttons, false);
            }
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
            await page.evaluate(() => {
                const first = 'Team A must check the case.';
                const second = 'Then: Team B (Clerk) must log the case.';
                const requirementText = first + '\n' + second;
                const steps = [first, second].map((quote, index) => {
                    const start = requirementText.indexOf(quote);
                    return {id:'S' + (index + 1), kind:'FUNCTION', actor:index ? 'Team B' : 'Team A',
                        action:index ? 'log the case' : 'check the case', role:index ? 'Clerk' : '',
                        follows:index ? 'S1' : null, derivation:{origin:'EXPLICIT'},
                        source:{exactText:quote, start, end:start + quote.length}};
                });
                const region = document.createElement('section');
                region.id = 'text-preview';
                document.querySelector('main').append(region);
                window.TaxonomyArchitecturePreview.fragments(region, {
                    architectureFragments:[], nodes:[], functionalPreview:{steps, transfers:[]}
                }, {enabled:true, submittedText:requirementText,
                    element:(tag, text, className) => Object.assign(document.createElement(tag),
                        {textContent:text || '', className:className || ''}),
                    t:(key, ...args) => [key, ...args].join(' '),
                    onSource:span => { region.dataset.source = span.exactText; }});
                const panel = document.getElementById('functionalDesign');
                window.TaxonomyFunctionalDesign.render(panel, {...window.designFixture, requirementText,
                    functionalDesign:{status:'PARTIAL', steps, transfers:[], unassessedSources:steps.map(s => s.source)}}, () => {});
                panel.open = true;
            });
            const preview = page.locator('#text-preview');
            assert.equal(await preview.locator('h2').textContent(), 'fragments.sequenceTitle');
            await preview.locator('summary').click();
            assert.match(await preview.textContent(), /Team B · Clerk · log the case/);
            assert.match(await preview.textContent(), /fragments.follows S1 · Team A · check the case/);
            await preview.getByRole('button').last().click();
            assert.equal(await preview.getAttribute('data-source'), 'Then: Team B (Clerk) must log the case.');
            await preview.evaluate(node => node.remove());
            assert.match(await buttons.textContent(), /Reihenfolge laut Anforderung|Order in the requirement/);
            assert.equal(await buttons.locator('.functional-links').count(), 1);
            await buttons.locator('.functional-links button').last().click();
            assert.equal(await page.locator('mark:focus').textContent(), 'Then: Team B (Clerk) must log the case.');
            await buttons.getByRole('button', {name:/S2 · Team B · Clerk · log the case/}).focus();
            await page.keyboard.press('Enter');
            assert.equal(await page.locator('h3:focus').textContent(), 'log the case');
            assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
            await buttons.getByRole('button', {name:/Team A · check the case/}).click();
            assert.equal(await page.locator('#functionalStep').inputValue(), 'S1');
            await checkReviewQuestions(page, locale);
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
