import {progressModules, scoringModules} from './analysis-module-fixture.mjs';
import {loadViewScripts} from './architecture-view-fixture.mjs';
import test, {before, after} from 'node:test';
import assert from 'node:assert/strict';
import {readFile, mkdir} from 'node:fs/promises';
import {createRequire} from 'node:module';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const {chromium} = createRequire(import.meta.url)('playwright');
const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT
    || fileURLToPath(new URL('../../taxonomy-app/src/main/resources', import.meta.url));
const output = path.join(process.env.TAXONOMY_UI_OUTPUT_ROOT
    || fileURLToPath(new URL('../../target', import.meta.url)), 'analysis-result-feedback');
let browser;
before(async () => {
    browser = await chromium.launch({headless: true,
        ...(process.env.CHROMIUM_EXECUTABLE ? {executablePath: process.env.CHROMIUM_EXECUTABLE} : {}),
        args: ['--no-sandbox', '--disable-dev-shm-usage']});
});
after(async () => { await browser?.close(); });

const evidenceFailure = (code, cause = 'The extracted duty must occur in the assessment quotation') =>
    `Incomplete analysis for ${code}: Failed to parse LLM response: ${cause}`;
const result = {
    status: 'PARTIAL', analysisProviderId: 'DEEPSEEK', analysisModelName: 'recorded-review-model',
    provider: 'DeepSeek', scores: {CO: 40}, rawScores: {CO: 40}, reasons: {},
    tree: [{code: 'CO', nameDe: 'Kommunikation', nameEn: 'Communication', children: []}],
    errorMessage: 'Für BP liegt keine abgeschlossene Bewertung vor.', analysisDurationMillis: 1200,
    warnings: [evidenceFailure('BP'), evidenceFailure('BR'),
        evidenceFailure('CI', 'Assessment quotation does not enclose the selected duty occurrence'),
        evidenceFailure('CP', 'Assessment quotation has multiple source occurrences around the selected duty'),
        evidenceFailure('CR', 'Requirement quote must occur verbatim in the original analysed text'),
        'RELATION_SEARCH_PARTIAL: Für die Beziehungsprüfung fehlt ein konkreter Beitrag.']
};

async function fixture(t, locale = 'de', width = 1280, theme = 'light') {
    const page = await browser.newPage({viewport: {width, height: 900}});
    page.setDefaultTimeout(2500);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    t.after(async () => { await page.close(); assert.deepEqual(errors, [], 'No uncaught browser errors'); });
    await page.route('**/*', route => route.abort());
    await page.route('http://localhost/', route => route.fulfill({contentType: 'text/html', body: `<!doctype html>
        <html lang="${locale}" data-bs-theme="${theme}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"></head>
        <body><main class="container p-3"><h1>Analyse</h1><textarea id="businessText">Die Behörde muss Meldungen speichern.</textarea>
        <select id="providerSelect"><option value="GEMINI">GEMINI</option></select>
        <button id="analyzeBtn">Mit KI analysieren</button><input id="includeArchitectureView" type="checkbox">
        <div id="statusArea"></div><div id="llmCommLogContent"></div></main></body></html>`}));
    await page.goto('http://localhost/');
    if (process.env.BOOTSTRAP_CSS) await page.addStyleTag({path: process.env.BOOTSTRAP_CSS});
    for (const css of ['taxonomy.css', 'taxonomy-ergonomics.css'])
        await page.addStyleTag({path: path.join(resources, 'static/css', css)});
    const dictionary = {};
    for (const file of ['messages.properties', ...(locale === 'de' ? ['messages_de.properties'] : [])]) {
        for (const line of (await readFile(path.join(resources, 'i18n', file), 'utf8')).split('\n')) {
            const entry = line.match(/^([^#!\s][^=]*)=(.*)$/);
            if (entry) dictionary[entry[1]] = entry[2].replace(/\\u([\da-f]{4})/gi, (_, hex) => String.fromCharCode(parseInt(hex, 16)))
                .replace(/\\n/g, '\n');
        }
    }
    await page.evaluate(({dictionary, result}) => {
        window.TaxonomyI18n = {getLocale: () => document.documentElement.lang,
            t: (key, ...args) => (dictionary[key] || key).replace(/\{(\d+)\}/g, (_, n) => String(args[n] ?? ''))};
        window.TaxonomyState = {taxonomyData: [], currentView: 'list'};
        window.__TaxonomyAnalysisSessionContext = {runtime: {workspaceId: 'work', analysisGeneration: 1}};
        window.TaxonomyAnalysisSession = {state: () => ({ready: true, workspaceId: 'work'})};
        window.TaxonomyBrowse = {
            renderView() {}, clearStatus() { document.getElementById('statusArea').replaceChildren(); },
            showStatus(type, message) {
                const status = document.createElement('p'); status.className = 'alert alert-' + type;
                status.textContent = message; document.getElementById('statusArea').replaceChildren(status);
            }
        };
        window.analysisReply = result;
        // Only the remote API boundary and unrelated taxonomy tree renderer are substituted.
        window.analysisWrites = 0;
        window.AnalysisApi = {main: async () => { window.analysisWrites++; return Response.json(window.analysisReply); }};
        window.TaxonomyAnalysisSessionApi = {getRunStatus: async operationId => Response.json({
            operationId, sequence: 1, phase: 'FINISHED', status: window.analysisReply.status === 'SUCCESS'
                ? 'COMPLETED' : window.analysisReply.status,
            calls: [], memory: {}, evaluatedNodes: 1, startedAt: 1000, serverTime: 2200, lastActivityAt: 2200
        })};
    }, {dictionary, result});
    await loadViewScripts(page, resources, ['shared/taxonomy-utils.js', 'core/taxonomy-prompt-display.js',
        ...progressModules, ...scoringModules]);
    return page;
}

for (const [locale, width, theme] of [['de', 390, 'dark'], ['en', 1280, 'light']]) {
    test(`${locale}: a partial result exposes its recorded model and one readable evidence warning at ${width}px`, async t => {
        const page = await fixture(t, locale, width, theme);
        await page.evaluate(async () => { await TaxonomyScoring.runAnalysis(); });
        const identity = page.locator('#analysisResultIdentity');
        assert.equal(await identity.count(), 1, 'The accepted result exposes its own provider and model');
        assert.match(await identity.textContent(), /DEEPSEEK.*recorded-review-model/);
        assert.doesNotMatch(await identity.textContent(), /GEMINI/);
        const summary = page.locator('#analysisEvidenceWarning');
        assert.equal(await summary.count(), 1, 'Repeated quotation validation errors have one user-facing explanation');
        assert.match(await summary.textContent(), /BP, BR, CI, CP, CR/);
        assert.match(await summary.textContent(), locale === 'de' ? /Belegstelle.*eindeutig/ : /quotation.*unambiguously/);
        const raw = page.locator('#analysisEvidenceDetails');
        assert.equal(await raw.evaluate(element => element.open), false);
        assert.equal(await raw.locator('li').first().isVisible(), false);
        assert.deepEqual(await raw.locator('li').allTextContents(), result.warnings.slice(0, -1));
        assert.equal(await page.getByText(result.warnings.at(-1), {exact: true}).isVisible(), true,
            'Unrelated warnings remain visible');
        await mkdir(output, {recursive: true});
        await page.screenshot({path: path.join(output, `partial-${locale}-${theme}-${width}.png`), fullPage: true});
        await raw.locator('summary').click();
        assert.equal(await raw.locator('li').first().isVisible(), true);
        const panel = page.locator('#analysisLiveProgress');
        assert.match(await panel.locator(':scope > strong').textContent(), locale === 'de' ? /unvollständig/ : /incomplete/);
        assert.match(await panel.getAttribute('class'), /alert-warning/);
        assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth), true);
        await page.screenshot({path: path.join(output, `partial-details-${locale}-${theme}-${width}.png`), fullPage: true});
    });
}

test('a later historical result does not inherit the previous model or the currently selected provider', async t => {
    const page = await fixture(t);
    await page.evaluate(async () => { await TaxonomyScoring.runAnalysis(); });
    await page.evaluate(async () => {
        window.analysisReply = {...window.analysisReply, analysisProviderId: null, analysisModelName: null, provider: null};
        const scope = {workspaceId: 'work', repositoryId: 'repository', branch: 'main', sourceCommit: 'recorded-commit'};
        TaxonomyAnalysisSessionApi.getRunInput = async operationId => Response.json({operationId, scope,
            businessText: 'Die Behörde muss Meldungen speichern.', provider: 'GEMINI'});
        TaxonomyAnalysisSessionApi.getRunStatus = async operationId => Response.json({operationId,
            sequence: 1, transport: 'artemis', scope, phase: 'FINISHED', status: 'PARTIAL', calls: [], memory: {}});
        TaxonomyAnalysisSessionApi.getRunResult = async () => Response.json(window.analysisReply);
        await TaxonomyScoring.resumeAnalysis('previous-run');
    });
    await page.waitForFunction(() => document.getElementById('analysisResultIdentity')?.textContent.includes('Anbieter: Nicht aufgezeichnet'));
    const identity = page.locator('#analysisResultIdentity');
    assert.equal(await identity.count(), 1);
    assert.match(await identity.textContent(), /Anbieter: Nicht aufgezeichnet.*Modell: Nicht aufgezeichnet/);
    assert.doesNotMatch(await identity.textContent(), /recorded-review-model|DEEPSEEK|GEMINI/);
    assert.equal(await page.evaluate(() => analysisWrites), 1, 'Reopening saved evidence does not start another analysis');
});

test('model names and original failure details remain literal text', async t => {
    const page = await fixture(t);
    const marker = '<img src=x onerror="window.analysisMarkupExecuted=true">';
    await page.evaluate(async marker => {
        window.analysisReply = {...window.analysisReply, analysisModelName: marker,
            warnings: [window.analysisReply.warnings[0] + marker, marker]};
        await TaxonomyScoring.runAnalysis();
    }, marker);
    assert.match(await page.locator('#analysisResultIdentity').textContent(), /<img/);
    assert.equal(await page.locator('#analysisResultFeedback img, #analysisResultFeedback script').count(), 0);
    assert.equal(await page.evaluate(() => Boolean(window.analysisMarkupExecuted)), false);
    assert.equal(await page.getByText(marker, {exact: true}).isVisible(), true);
});
