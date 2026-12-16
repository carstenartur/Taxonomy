/** Native component benchmark over retained FLOOD-001 identities and structured evidence. */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import { gunzipSync } from 'node:zlib';
import { graphScripts } from './architecture-view-fixture.mjs';
import { chromium } from 'playwright';

const repo = fileURLToPath(new URL('../../', import.meta.url));
const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT || path.join(repo, 'taxonomy-app/src/main/resources');
const scenario = 'taxonomy-tooling/src/test/resources/scenario-documents/complete-flood-v1';
const cataloguePath = '.github/fixtures/flood-workspace-catalogue.json';
const workbookPath = 'taxonomy-knowledge/src/main/resources/data/C3_Taxonomy_Catalogue_25AUG2025.xlsx';
const bindingsPath = 'taxonomy-app/src/test/resources/scenarios/flood-information.json';
const warmMounts = 5;
const sizes = [20, 80, 300];
const viewports = [{width: 1280, height: 900}, {width: 390, height: 844}];
const taskNodes = ['BP-1535', 'CO-1048', 'CO-1066', 'IP-2130'];
const smsTitle = 'Short Messaging Access Services';
const readableTitlePx = 12 - 0.01;
const f3 = 'F3: Support area subscriptions and user-selected text, phone or email notification channels.';
const smsCondition = 'Only for deliveries whose subscriber-selected channel is text; availability of the text channel remains required.';
const voiceCondition = 'Only for deliveries whose subscriber-selected channel is phone; availability of the phone channel remains required.';
const digest = value => createHash('sha256').update(value).digest('hex');
const distinct = values => [...new Set(values)];
const git = (...args) => execFileSync('git', args, {cwd: repo, encoding: 'utf8'}).trimEnd();
const readRepo = file => readFile(path.join(repo, file));

async function workingTree() {
    const changed = distinct([git('diff', 'HEAD', '--name-only', '-z'), git('ls-files', '--others', '--exclude-standard', '-z')]
        .flatMap(output => output.split('\0')).filter(Boolean)).sort();
    const manifest = await Promise.all(changed.map(async file => [file, await readRepo(file).then(digest, error => {
        if (error.code === 'ENOENT') return null;
        throw error;
    })]));
    return {revision: git('rev-parse', 'HEAD'), changedFiles: manifest.length, changedFilesSha256: digest(JSON.stringify(manifest))};
}

async function loadScenario() {
    const files = ['architecture', 'decision', 'run'].map(name => `${scenario}/${name}.json.gz`);
    const [architectureBytes, decisionBytes, runBytes, catalogueBytes, workbookBytes, bindingsBytes] = await Promise.all(
        [...files, cataloguePath, workbookPath, bindingsPath].map(readRepo));
    const [architecture, decision, run] = [architectureBytes, decisionBytes, runBytes].map(bytes => JSON.parse(gunzipSync(bytes)));
    const catalogue = JSON.parse(catalogueBytes);
    assert.equal(catalogue.workbookSha256, digest(workbookBytes), 'Retained catalogue extract must match the workbook');
    assert.equal(catalogue.bindingsSha256, digest(bindingsBytes), 'Referenced catalogue titles must match the retained source');
    const bindings = JSON.parse(bindingsBytes).bindings;
    assert.equal(run.snapshotId, architecture.snapshotId);
    assert.equal(run.scenario, 'flood-information-v1');
    assert.equal(architecture.requirementKey, 'FLOOD-001');
    const sceneCodes = architecture.scene.nodes.map(node => node.id);
    const assessedCodes = Object.keys(decision.scoreDetails).sort();
    const extras = ['BP-1016', 'CO-1001'];
    assert.ok(extras.every(code => !assessedCodes.includes(code) && !Object.hasOwn(architecture.elements, code)));
    const codes = distinct([...taskNodes, ...sceneCodes, ...assessedCodes, ...extras]);
    assert.equal(codes.length, 300);
    assert.equal(sceneCodes.length, 50);
    assert.equal(assessedCodes.length, 298);
    assert.ok(codes.every(code => Object.hasOwn(catalogue.rows, code)));
    for (const code of codes) {
        const name = catalogue.rows[code][0] ?? bindings[code];
        assert.ok(typeof name === 'string' && name.trim(), `Missing retained catalogue title for ${code}`);
    }

    const relationships = architecture.scene.edges.map(edge => {
        const {sourceId: sourceCode, targetId: targetCode, relationType, metadata} = edge;
        const mapping = architecture.relations[[sourceCode, targetCode, relationType].join('|')];
        assert.equal(mapping.reviewStatus, 'PROPOSED', 'The retained snapshot alone has no accepted relationship');
        const rows = metadata.requirementEvidence || [];
        const conditions = distinct(rows.flatMap(row => [row.contribution?.condition, row.evidence?.condition])
            .filter(value => typeof value === 'string' && value.trim()));
        const quotes = distinct(rows.map(row => row.evidence?.quote).filter(Boolean));
        return {sourceCode, targetCode, relationType, status: mapping.reviewStatus,
            provenance: mapping.relationOrigin, rationale: distinct(rows.map(row => row.evidence?.rationale).filter(Boolean)).join(' '),
            ...(rows.length ? {conditions} : {}), evidence: quotes.map(quote => ({code: 'FLOOD-001', field: 'Requirement text', quote}))};
    });
    assert.equal(relationships.length, 36);
    const fixtureBytes = [architectureBytes, decisionBytes, runBytes, catalogueBytes, workbookBytes, bindingsBytes];
    return {
        provenance: {run, retainedSceneElements: sceneCodes.length, retainedSceneRelationships: relationships.length,
            retainedScoreDetails: assessedCodes.length, fixtureOnlyUnassessed: extras,
            sha256: Object.fromEntries([...files, cataloguePath, workbookPath, bindingsPath].map((file, i) => [file, digest(fixtureBytes[i])]))},
        workloads: sizes.map(size => {
            const inputCodes = codes.slice(0, size), included = new Set(inputCodes);
            const nodes = inputCodes.map((code, sourceOrder) => {
                const [title, parentCode] = catalogue.rows[code];
                const nameEn = title ?? bindings[code];
                return {code, nameEn, parentCode, taxonomyRoot: code.split('-')[0], sourceOrder, architectureCandidate: true};
            });
            const assessments = Object.fromEntries(inputCodes.filter(code => Object.hasOwn(decision.scoreDetails, code))
                .map(code => [code, {state: 'ASSESSED', relevance: decision.scoreDetails[code].effectiveRelevance / 100}]));
            const includedRelationships = relationships.filter(edge => included.has(edge.sourceCode) && included.has(edge.targetCode));
            return {nodes, assessments, relationships: includedRelationships};
        })
    };
}

function webjar(jar, version, asset) {
    const mavenRepo = process.env.MAVEN_REPO_LOCAL || path.join(os.homedir(), '.m2/repository');
    return execFileSync('unzip', ['-p', path.join(mavenRepo, `org/webjars/npm/${jar}/${version}/${jar}-${version}.jar`),
        `META-INF/resources/webjars/${jar}/${version}/dist/${asset}`], {encoding: 'utf8'});
}

async function makePage(context, assets) {
    const page = await context.newPage();
    page.setDefaultTimeout(8000);
    await page.setContent('<!doctype html><html lang="en"><body><main id="map" class="mx-auto p-2" style="max-width:1000px"></main></body></html>');
    for (const css of assets.css) await page.addStyleTag({content: css});
    for (const script of assets.scripts) await page.addScriptTag({content: script});
    await page.evaluate(minimumReadablePx => {
        const selectors = {root: '.impact-map-workbench', viewport: '.impact-map-viewport', title: '.impact-map-node-title'};
        const query = selector => document.querySelector(selector);
        const nextFrame = () => new Promise(requestAnimationFrame);
        const inside = (box, bounds) => box.left >= bounds.left - 0.1 && box.right <= bounds.right + 0.1
            && box.top >= bounds.top - 0.1 && box.bottom <= bounds.bottom + 0.1;
        window.benchmarkView = {
            select: query,
            camera: () => query(selectors.viewport).getAttribute('transform'),
            layout(code) {
                const canvas = query('.impact-map-canvas svg').getBoundingClientRect();
                const visible = {left: Math.max(0, canvas.left), right: Math.min(innerWidth, canvas.right),
                    top: Math.max(0, canvas.top), bottom: Math.min(innerHeight, canvas.bottom)};
                const titles = [...document.querySelectorAll(code ? `[data-node-id="${code}"] ${selectors.title}` : selectors.title)];
                const visibleTitles = titles.filter(title => inside(title.getBoundingClientRect(), visible));
                const fontPixels = title => {
                    const matrix = title.getScreenCTM();
                    return parseFloat(getComputedStyle(title).fontSize) * Math.hypot(matrix.a, matrix.b);
                };
                return {visibleTitleLines: visibleTitles.length, maxVisibleTitlePx: Math.max(0, ...visibleTitles.map(fontPixels)),
                    allCardsInsideCanvas: [...document.querySelectorAll('.impact-map-node')]
                        .every(card => inside(card.querySelector('.impact-map-node-card').getBoundingClientRect(), canvas)),
                    width: canvas.width, height: canvas.height};
            },
            async atPaint(start, ready) {
                while (!ready()) {
                    if (performance.now() - start > 3000) throw new Error('Expected diagram layout was not reached');
                    await nextFrame();
                }
                // A layout read and a pair of animation frames give the browser an intervening paint opportunity.
                query(selectors.root).getBoundingClientRect();
                await nextFrame();
                await nextFrame();
                return performance.now() - start;
            },
            readiness: {
                mount: () => query(selectors.root)?.dataset.fitState === 'complete',
                searchSms: () => query('.impact-map-status').textContent.includes('1 matching elements'),
                selectSms: () => query('.impact-map-detail-code')?.textContent === 'CO-1048'
                    && query('[data-node-id="CO-1048"]').getAttribute('aria-pressed') === 'true',
                inspectSms: () => query('.impact-map-detail-code')?.textContent === 'CO-1048 → BP-1535',
                focus: () => query('.impact-map-button[aria-label="Unfocus"]')?.getAttribute('aria-pressed') === 'true'
                    && query(selectors.root)?.dataset.fitState === 'complete',
                layer: () => benchmarkView.layout('IP-2130').maxVisibleTitlePx >= minimumReadablePx,
                fit: () => query(selectors.root)?.dataset.fitState === 'complete' && benchmarkView.layout().allCardsInsideCanvas
            }
        };
    }, readableTitlePx);
    return page;
}

async function measureAction(page, key, selector, eventType, action) {
    await page.evaluate(({key, selector, eventType}) => {
        window.actionPaint = new Promise((resolve, reject) => {
            const listener = event => {
                if (!event.target.closest(selector) || (eventType === 'keydown' && event.key !== 'Enter')) return;
                document.removeEventListener(eventType, listener, true);
                const start = performance.now();
                // Let the production event handlers run before reading their resulting DOM.
                requestAnimationFrame(() => benchmarkView.atPaint(start, benchmarkView.readiness[key]).then(resolve, reject));
            };
            document.addEventListener(eventType, listener, true);
        });
    }, {key, selector, eventType});
    await action();
    return page.evaluate(() => actionPaint);
}

async function mount(page, workload) {
    return page.evaluate(async input => {
        document.getElementById('map').__taxonomyImpactMapCleanup?.();
        window.scrollTo(0, 0);
        // V2 is a labelled task-only review overlay over the unchanged frozen directed relationship.
        const relationships = input.relationships.map(edge => edge.sourceCode === 'CO-1048' && edge.targetCode === 'BP-1535'
            && edge.relationType === 'SUPPORTS' ? {...edge, status: 'ACCEPTED'} : edge);
        const model = TaxonomyPreviewModel.create({nodes: input.nodes, relationships}, {language: 'en'});
        const overview = TaxonomyPreviewModel.withAssessments(model, input.assessments);
        const start = performance.now();
        TaxonomyImpactMap.render(document.getElementById('map'), overview.includedElements, overview.includedRelationships,
            {preview: true, policyTitle: 'FLOOD-001 · Benchmark review fixture V2'});
        const renderMs = await benchmarkView.atPaint(start, benchmarkView.readiness.mount);
        const count = selector => document.querySelectorAll(selector).length;
        return {renderMs, layout: benchmarkView.layout(), counts: {
            suppliedElements: input.nodes.length, assessedElements: Object.keys(input.assessments).length,
            suppliedRelationships: input.relationships.length, admittedElements: overview.includedElements.length,
            admittedRelationships: overview.includedRelationships.length, svgElements: count('.impact-map-node'),
            svgRelationships: count('.impact-map-edge-group')}, status: benchmarkView.select('.impact-map-status').textContent};
    }, workload);
}

async function runTasks(page) {
    const search = page.getByRole('searchbox', {name: 'Search impact-map elements'});
    const details = page.locator('.impact-map-details');
    const detailCode = details.locator('.impact-map-detail-code');
    const relation = (code, type, target) => details.getByRole('button', {name: `${type} from ${code} to ${target}, Recorded relationships`, exact: true});
    const searchMs = await measureAction(page, 'searchSms', '.impact-map-search', 'input', () => search.fill(smsTitle));
    const selectMs = await measureAction(page, 'selectSms', '.impact-map-search', 'keydown', () => search.press('Enter'));
    assert.equal(await details.locator('.impact-map-detail-title').textContent(), smsTitle);
    const inspectMs = await measureAction(page, 'inspectSms', '.impact-map-related-item', 'click',
        () => relation('CO-1048', 'SUPPORTS', 'BP-1535').click());
    assert.equal(await details.locator('blockquote').textContent(), f3);
    assert.equal(await details.locator('.impact-map-preview-evidence li').textContent(), smsCondition);
    assert.equal(await details.getByText('accepted', {exact: true}).count(), 1);
    assert.equal(await details.getByText('LLM_SUPPORTED', {exact: true}).count(), 1);

    await details.getByRole('button', {name: 'Select target'}).click();
    assert.equal(await detailCode.textContent(), 'BP-1535');
    assert.match(await relation('CO-1048', 'SUPPORTS', 'BP-1535').textContent(), /^← CO-1048/);
    const focusMs = await measureAction(page, 'focus', '[data-impact-map-action="focus-toggle"]', 'click',
        () => details.getByRole('button', {name: 'Focus this element'}).click());
    assert.equal(await detailCode.textContent(), 'BP-1535');
    assert.match(await relation('BP-1535', 'CONSUMES', 'IP-2130').textContent(), /^→ IP-2130/);
    const arrow = page.locator('.impact-map-edge-group[data-source="BP-1535"][data-target="IP-2130"] .impact-map-edge');
    assert.match(await arrow.getAttribute('marker-end'), /^url\(#/);
    assert.equal(await arrow.getAttribute('marker-start'), null);
    await relation('BP-1535', 'CONSUMES', 'IP-2130').click();
    assert.equal(await detailCode.textContent(), 'BP-1535 → IP-2130');
    assert.equal(await details.getByText('Select source', {exact: true}).count(), 1);
    await details.getByRole('button', {name: 'Select source'}).click();
    await relation('CO-1066', 'SUPPORTS', 'BP-1535').click();
    assert.equal(await detailCode.textContent(), 'CO-1066 → BP-1535');
    assert.equal(await details.locator('.impact-map-preview-evidence li').textContent(), voiceCondition);
    assert.equal(await details.getByText('proposed', {exact: true}).count(), 1);
    assert.equal(await details.getByText('accepted', {exact: true}).count(), 0);

    await page.getByRole('button', {name: 'Overview', exact: true}).click();
    // Full Fit and layer framing must keep the selected edge and the same scene membership.
    await page.evaluate(() => window.scrollTo(0, 0));
    const fullFitMs = await measureAction(page, 'fit', 'button[aria-label="Fit whole scene"]', 'click',
        () => page.getByRole('button', {name: 'Fit whole scene'}).click());
    const fullFit = await page.evaluate(() => ({layout: benchmarkView.layout(), camera: benchmarkView.camera()}));
    assert.equal(fullFit.layout.allCardsInsideCanvas, true);
    const layerMs = await measureAction(page, 'layer', '.impact-map-layer-select', 'change',
        () => page.getByRole('combobox', {name: 'Jump to layer'}).selectOption('IP'));
    const frame = await page.evaluate(() => ({layout: benchmarkView.layout('IP-2130'), camera: benchmarkView.camera()}));
    assert.notEqual(frame.camera, fullFit.camera);
    assert.equal(await detailCode.textContent(), 'CO-1066 → BP-1535');
    assert.ok(frame.layout.maxVisibleTitlePx >= readableTitlePx, JSON.stringify(frame));
    return {searchMs, selectMs, inspectMs, focusMs, layerMs, fullFitMs,
        fitTitlePx: fullFit.layout.maxVisibleTitlePx, layerTitlePx: frame.layout.maxVisibleTitlePx};
}

function summarize(samples) {
    return Object.fromEntries(Object.keys(samples[0].timings).map(key => {
        const values = samples.map(sample => sample.timings[key]).sort((a, b) => a - b);
        return [key, {median: values[Math.floor(values.length / 2)], max: values.at(-1)}];
    }));
}

test('FLOOD-001 renders readable cards and preserves directed evidence across the 20/80/300-input benchmark',
    {timeout: 120_000}, async () => {
        const treeBefore = await workingTree();
        const {provenance, workloads} = await loadScenario();
        const cssFiles = ['taxonomy.css', 'shared/architecture-diagram.css', 'taxonomy-impact-map.css'];
        const jsFiles = ['core/taxonomy-preview-model.js', ...graphScripts];
        const files = [...cssFiles.map(file => `static/css/${file}`), ...jsFiles.map(file => `static/js/${file}`)];
        const contents = await Promise.all(files.map(file => readFile(path.join(resources, file), 'utf8')));
        const d3 = process.env.TAXONOMY_TEST_D3_SCRIPT ? await readFile(process.env.TAXONOMY_TEST_D3_SCRIPT, 'utf8') : webjar('d3', '7.9.2', 'd3.min.js');
        const bootstrap = webjar('bootstrap', '5.3.9', 'css/bootstrap.min.css');
        const assets = {css: [bootstrap, ...contents.slice(0, cssFiles.length)], scripts: [d3, ...contents.slice(cssFiles.length)]};
        const assetSha256 = Object.fromEntries([...files.map((file, i) => [file, digest(contents[i])]),
            ['D3', digest(d3)], ['Bootstrap', digest(bootstrap)]]);
        const browser = await chromium.launch({headless: true,
            ...(process.env.CHROMIUM_EXECUTABLE ? {executablePath: process.env.CHROMIUM_EXECUTABLE} : {}),
            args: ['--no-sandbox', '--disable-dev-shm-usage']});
        const cases = [];
        try {
            for (const viewport of viewports) {
                for (const workload of workloads) {
                    const context = await browser.newContext({viewport, reducedMotion: 'reduce', hasTouch: viewport.width < 600});
                    try {
                        const page = await makePage(context, assets);
                        const errors = [], requests = [];
                        page.on('pageerror', error => errors.push(error.message));
                        page.on('request', request => requests.push(request.url()));
                        const samples = [];
                        for (let iteration = 0; iteration <= warmMounts; iteration++) {
                            const {renderMs, layout, counts, status} = await mount(page, workload);
                            assert.ok(layout.maxVisibleTitlePx >= readableTitlePx, JSON.stringify({viewport, counts, layout}));
                            assert.equal(counts.admittedElements, workload.nodes.length);
                            assert.equal(counts.svgElements, Math.min(80, workload.nodes.length));
                            assert.equal(counts.admittedRelationships, workload.nodes.length === 20 ? 7 : 36);
                            assert.equal(counts.svgRelationships, counts.admittedRelationships);
                            assert.match(status, new RegExp(`Showing ${counts.svgElements} of ${counts.admittedElements} elements`));
                            if (workload.nodes.length > 80) assert.match(status, /displays up to 80 elements/);
                            const {fitTitlePx, layerTitlePx, ...tasks} = await runTasks(page);
                            assert.equal(await page.locator('.impact-map-node').count(), counts.svgElements);
                            samples.push({iteration, timings: {renderMs, ...tasks}, counts, layout, fitTitlePx, layerTitlePx});
                        }
                        assert.deepEqual(errors, []);
                        assert.deepEqual(requests, []);
                        cases.push({viewport, sourceInputs: workload.nodes.length, freshContext: samples[0],
                            warmSamples: samples.slice(1), warmSummaryMs: summarize(samples.slice(1))});
                    } finally { await context.close(); }
                }
            }
        } finally { await browser.close(); }
        const output = path.resolve(process.env.TAXONOMY_UI_OUTPUT_ROOT || path.join(repo, 'target/ui-verification'));
        await mkdir(output, {recursive: true});
        await writeFile(path.join(output, 'architecture-workspace-benchmark.json'), JSON.stringify({
            measuredAt: new Date().toISOString(), scope: 'Shared renderer and native DOM interactions with retained fixtures',
            browser: {chromium: browser.version(), playwright: createRequire(import.meta.url)('playwright/package.json').version,
                executable: path.basename(process.env.CHROMIUM_EXECUTABLE || chromium.executablePath()), reducedMotion: 'reduce'},
            runtime: {node: process.version, platform: `${os.platform()} ${os.arch()}`, cpu: os.cpus()[0]?.model},
            workingTreeBefore: treeBefore, workingTreeAfter: await workingTree(), assetSha256, provenance, cases
        }, null, 2) + '\n');
    });
