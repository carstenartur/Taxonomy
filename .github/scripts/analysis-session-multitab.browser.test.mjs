/** Chromium component acceptance: real session controllers and two pages sharing
 * one optimistic draft fixture. This does not replace backend/auth acceptance. */
import { recoveryModules } from './analysis-module-fixture.mjs';
import test, { before, after } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright';

const resources = process.env.TAXONOMY_TEST_RESOURCE_ROOT || path.resolve('taxonomy-app/src/main/resources');
let browser;
before(async () => {
  browser = await chromium.launch({ headless: true, args: ['--no-sandbox', '--disable-dev-shm-usage'],
    ...(process.env.CHROMIUM_EXECUTABLE ? { executablePath: process.env.CHROMIUM_EXECUTABLE } : {}) });
});
after(async () => { await browser?.close(); });

test('same-architecture requirement review survives a late automatic key suggestion', async () => {
  const page = await browser.newPage({ viewport: { width: 390, height: 600 } });
  const failures = [];
  page.on('pageerror', error => failures.push(error.message));
  try {
    await page.setContent('<html lang="de"><body><textarea id="businessText">Die Meldungen müssen archiviert werden.</textarea></body></html>');
    await page.evaluate(() => {
      const source = {repositoryId:'repo', workspaceId:'work', branch:'draft'};
      const labels = {requirementDialogTitle:'Anforderung zur selben Architektur hinzufügen',
        project:'Projekt', requirementKey:'Anforderungskennung', requirementTitle:'Titel',
        requirementText:'Anforderungstext', cancel:'Abbrechen', create:'Erstellen', saving:'Speichern…'};
      window.__TaxonomyAnalysisSessionContext = {
        S:{}, runtime:{initialized:true}, language:() => 'de', text:key => labels[key] || key,
        businessTextElement:() => document.getElementById('businessText'),
        showActionAlert() {},
        jsonRequest(path) {
          if (path === '/api/projects') return Promise.resolve([{id:7, projectKey:'P7', title:'Meldewesen'}]);
          return new Promise(resolve => { window.finishKey = resolve; });
        }
      };
      window.TaxonomyApiClient = {captureContext:() => () => true};
      window.TaxonomyArchitectureWorkflow = {getScope:() => source};
      window.TaxonomyArchitectureWorkspace = {getSource:() => source};
      window.TaxonomyArchitectureLifecycle = {ready:async () => ({context:source})};
      window.reviewRequests = [];
      window.TaxonomyArchitectureLifecycleApi = {
        reviewRequirementIntake(request) {
          window.reviewRequests.push(request);
          return new Promise(resolve => { window.finishReview = resolve; });
        }
      };
    });
    for (const file of ['shared/requirement-intake.js','core/taxonomy-analysis-session-projects.js'])
      await page.addScriptTag({path:path.join(resources, 'static/js', file)});
    await page.evaluate(() => window.TaxonomyAnalysisSession.addAsRequirement({preserveDraft:true}));
    const dialog = page.locator('dialog[open]');
    const section = dialog.getByRole('region', {name:'Anforderungsprüfung'});
    await dialog.locator('button[type="submit"]').click();
    await page.waitForFunction(() => window.reviewRequests.length === 1);
    assert.equal(await dialog.getByRole('button', {name:'Text wird geprüft…', exact:true}).count(), 1);
    assert.equal(await section.getAttribute('aria-busy'), 'true');
    await dialog.getByRole('button', {name:'Text wird geprüft…', exact:true}).click();
    assert.equal(await page.evaluate(() => window.reviewRequests.length), 1,
      'Repeated review clicks share the pending lookup and never submit a save');
    await page.evaluate(() => window.finishKey([{requirementKey:'REQ-005'}]));
    assert.equal(await dialog.getByLabel('Anforderungskennung', {exact:true}).inputValue(), 'REQ-006');
    const response = {status:'COMPLETE', scope:{repositoryId:'repo', workspaceId:'work', branch:'draft'}, candidates:[],
      inputHash:createHash('sha256').update('Die Meldungen müssen archiviert werden.').digest('hex')};
    await page.evaluate(response => window.finishReview(response), response);
    // The automatic metadata update must either retain a matching review or
    // schedule a fresh one; it must never leave the completed lookup invisible.
    await page.waitForFunction(() => window.reviewRequests.length === 2, null, {timeout:3000});
    assert.equal(await dialog.getByRole('button', {name:'Text wird geprüft…', exact:true}).count(), 1);
    assert.equal(await section.getAttribute('aria-busy'), 'true');
    await dialog.getByRole('button', {name:'Text wird geprüft…', exact:true}).click();
    assert.equal(await page.evaluate(() => window.reviewRequests.length), 2);
    await page.evaluate(response => window.finishReview(response), response);
    await section.getByRole('button', {name:'Separate neue Anforderung erstellen', exact:true}).waitFor({timeout:3000});
    assert.equal(await dialog.getByRole('button', {name:'Text prüfen', exact:true}).count(), 1);
    assert.equal(await section.getAttribute('aria-busy'), 'false');
    assert.deepEqual(failures, []);
  } finally { await page.close(); }
});

test('two pages can open and observe the same running draft without writes or conflicts', async () => {
  const context = await browser.newContext();
  let draft = null;
  const writes = [], failures = [], errors = [];
  const template = await readFile(path.join(resources, 'templates/index.html'), 'utf8');
  const intakeChoices = template.match(/<section id="analysisIntakeChoices"[\s\S]*?<\/section>/)?.[0];
  assert.ok(intakeChoices, 'the real analysis entry controls are mounted');
  const continuation = { request: { businessText: 'Hospital communications', provider: 'LOCAL' },
    recovery: { id: 'continuation-1', version: 1, state: 'RUNNING', completedCalls: 0, openQuestions: [] },
    clusterOperationId: 'operation-1' };
  await context.route('http://taxonomy.test/**', async route => {
    const request = route.request(), url = new URL(request.url());
    const json = value => route.fulfill({ status: 200, json: value });
    if (url.pathname === '/') return route.fulfill({ contentType: 'text/html', body: `<!doctype html><html lang="de"><head>
      <script data-taxonomy-analysis-session></script>
      </head><body>
      <textarea id="businessText" aria-label="Anforderung"></textarea>
      ${intakeChoices}
      <select id="providerSelect"><option value="LOCAL">LOCAL</option></select>
      <input type="checkbox" id="interactiveMode"><input type="checkbox" id="includeArchitectureView">
      <button id="analyzeBtn">Analyse</button><button id="copilotBtn">Copilot</button>
      <div id="statusArea"></div></body></html>` });
    if (url.pathname === '/api/workspace/current') return json({ workspaceId: 'workspace-1' });
    if (url.pathname.startsWith('/api/analysis-continuations/')) return json(continuation);
    assert.match(url.pathname, /^\/api\/analysis-drafts\/workspace-1(?:\/status)?$/);
    if (request.method() === 'PUT') {
      const body = request.postDataJSON();
      writes.push({ page: request.frame().page(), body });
      if (body.expectedVersion !== (draft?.version ?? null)) {
        failures.push(409);
        return route.fulfill({ status: 409, json: { detail: 'Draft version conflict' } });
      }
      draft = { workspaceId: 'workspace-1', branch: 'draft', version: (draft?.version ?? -1) + 1, payload: body.payload };
    } else assert.equal(request.method(), 'GET');
    return draft ? json(draft) : route.fulfill({ status: 204 });
  });
  async function openPage(query = '') {
    const page = await context.newPage();
    page.on('pageerror', error => errors.push(error.message));
    await page.clock.install();
    await page.goto('http://taxonomy.test/' + query);
    await page.evaluate(() => {
      // This component fixture loads session modules explicitly below. Keep
      // the API client's unrelated companion surfaces from bootstrapping a
      // second script-loading lifecycle into the draft-only server fixture.
      window.TaxonomyRoleSurface = {};
      window.TaxonomyUiSemantics = {};
      window.TaxonomyBrowse = {
        renderView() { document.dispatchEvent(new CustomEvent('taxonomy:view-rendered')); },
        updateExportGroupVisibility() {}
      };
      window.TaxonomyScoring = { renderArchitectureView() {}, renderSuggestedRelations() {} };
      window.TaxonomyRecoveryViewport = { mount: () => ({ update() {}, close() {}, isOpen: () => false, isDismissed: () => true }) };
    });
    for (const file of ['api/taxonomy-api-client.js', 'api/analysis-session-api.js',
      'core/taxonomy-state.js', 'core/taxonomy-analysis-session-core.js',
      'core/taxonomy-analysis-session-api-routing.js', 'core/taxonomy-analysis-session-transport.js',
      'core/taxonomy-analysis-session-ui.js', 'core/taxonomy-analysis-session-draft.js',
      ...recoveryModules]) {
      await page.addScriptTag({ content: await readFile(path.join(resources, 'static/js', file), 'utf8') });
    }
    await page.evaluate(() => { window.TaxonomyState.taxonomyData = [{ code: 'BP', children: [] }]; });
    await page.addScriptTag({ content: await readFile(path.join(resources, 'static/js/core/taxonomy-analysis-session-projects.js'), 'utf8') });
    assert.equal(await page.evaluate(() => window.TaxonomyAnalysisSession.whenInitialized()), true);
    return page;
  }
  try {
    const first = await openPage();
    await first.locator('#businessText').fill('Hospital communications');
    assert.equal(await first.evaluate(continuation => {
      const S = window.TaxonomyState;
      S.currentView = 'tabs'; S.analysisOperationId = 'operation-1'; S.lastAnalysisStatus = 'IN_PROGRESS';
      S.analysisRecovery = continuation.recovery;
      S.recoveryContext = { id: 'continuation-1', workspaceId: 'workspace-1', request: continuation.request, followups: {} };
      return window.TaxonomyAnalysisSession.saveNow();
    }, continuation), true);
    const second = await openPage();
    await second.waitForFunction(() => window.TaxonomyState.recoveryContext?.distributed === true, null, { timeout: 5000 });
    await second.clock.runFor(2600); // Exercise the real change observer and autosave timer.
    assert.equal(await second.evaluate(() => window.TaxonomyAnalysisSession.saveNow()), true);
    assert.equal(writes.length, 1, 'opening and observing must not increment the shared draft version');
    assert.equal(await second.locator('#businessText').inputValue(), 'Hospital communications');
    assert.equal(await second.evaluate(() => window.TaxonomyState.currentView), 'tabs');

    assert.equal(await first.evaluate(() => {
      window.TaxonomyState.currentRawScores = { BP: 80 };
      window.TaxonomyState.currentEffectiveScores = { BP: 80 };
      window.TaxonomyState.currentScores = window.TaxonomyState.currentEffectiveScores;
      window.TaxonomyState.lastAnalysisStatus = 'SUCCESS';
      return window.TaxonomyAnalysisSession.saveNow();
    }), true);
    await second.evaluate(() => window.__TaxonomyAnalysisSessionContext.reconcileDraft());
    await second.clock.runFor(2600);
    assert.equal(await second.evaluate(() => window.TaxonomyState.currentScores.BP), 80);
    assert.equal(writes.length, 2);
    assert.deepEqual(failures, []);
    assert.deepEqual(errors, []);

    // A genuine competing edit must still preserve the newer server revision.
    await first.locator('#businessText').fill('First edit');
    assert.equal(await first.evaluate(() => window.TaxonomyAnalysisSession.saveNow()), true);
    await second.locator('#businessText').fill('Independent second edit');
    assert.equal(await second.evaluate(() => window.TaxonomyAnalysisSession.saveNow()), false);
    assert.equal(await second.evaluate(() => window.TaxonomyAnalysisSession.state().conflict), true);
    assert.equal(await second.locator('#businessText').inputValue(), 'Independent second edit');
    assert.equal(draft.payload.businessText, 'First edit');
    assert.equal(await first.locator('#analysisIntakeChoices').isVisible(), true);
    assert.equal(await first.locator('#analysisIntakeVersion').isVisible(), false);
    const selected = await openPage('?projectId=1&requirementId=2&requirementVersionId=7');
    assert.equal(await selected.locator('#businessText').inputValue(), 'First edit');
    assert.equal(await selected.locator('#analysisIntakeChoices').isVisible(), false);
    const before = writes.length;
    await selected.locator('#businessText').fill('A proposed new text version');
    assert.equal(await selected.locator('#analysisIntakeVersion').isVisible(), true);
    assert.equal(await selected.locator('#analysisIntakeProject').isVisible(), true);
    assert.equal(writes.length, before, 'displaying intake choices never creates a job or requirement');
    assert.deepEqual(errors, []);

  } finally { await context.close(); }
});

test('native event streams use the requested workspace and nested application path', async () => {
  const context=await browser.newContext(),requests=[];
  await context.route('http://taxonomy.test/**',async route=>{
    const url=new URL(route.request().url());
    if(url.pathname==='/taxonomy/')return route.fulfill({contentType:'text/html',body:'<!doctype html><html><body></body></html>'});
    if(url.pathname==='/taxonomy/api/events'){
      requests.push(url);
      return route.fulfill({status:200,headers:{'content-type':'text/event-stream','cache-control':'no-cache'},body:'data: ready\n\n'});
    }
    return route.fulfill({status:404,body:''});
  });
  try {
    const page=await context.newPage();await page.goto('http://taxonomy.test/taxonomy/');
    await page.evaluate(()=>{
      window.TaxonomyState={};
      window.TaxonomyI18n={getBasePath:()=>'/taxonomy',resolveUrl:value=>typeof value==='string'&&value.startsWith('/')&&!value.startsWith('/taxonomy/')?'/taxonomy'+value:value};
    });
    for(const file of ['taxonomy-analysis-session-core.js','taxonomy-analysis-session-api-routing.js'])
      await page.addScriptTag({path:path.join(resources,'static/js/core',file)});
    const messages=await page.evaluate(async()=>{
      const session=window.__TaxonomyAnalysisSessionContext;session.runtime.workspaceId='analysis-A';
      session.installWorkspaceEventSourceRouting();
      return Promise.all(['/api/events?case=implicit','/api/events?case=private&workspaceId=working-B',
        '/api/events?case=shared&workspaceId='].map(url=>new Promise((resolve,reject)=>{
        const source=new EventSource(url);const timeout=setTimeout(()=>{source.close();reject(new Error('Event stream timed out'));},5000);
        source.onmessage=event=>{clearTimeout(timeout);source.close();resolve(event.data);};
        source.onerror=()=>{clearTimeout(timeout);source.close();reject(new Error('Event stream failed'));};
      })));
    });
    assert.deepEqual(messages,['ready','ready','ready']);
    const pins=Object.fromEntries(requests.map(url=>[url.searchParams.get('case'),url.searchParams.get('workspaceId')]));
    assert.deepEqual(pins,{implicit:'analysis-A',private:'working-B',shared:''});
  } finally {await context.close();}
});

test('Text prüfen reviews the current text independently of required save fields and reveals the result', async () => {
  const page = await browser.newPage({ viewport: { width: 390, height: 600 } });
  try {
    const template = await readFile(path.join(resources, 'templates/requirement-detail.html'), 'utf8');
    const form = template.match(/<form id="newVersionForm"[\s\S]*?<\/form>/)?.[0];
    assert.ok(form);
    await page.setContent('<html lang="de"><body>' + form + '</body></html>');
    await page.addScriptTag({path: path.join(resources, 'static/js/shared/requirement-intake.js')});
    await page.evaluate(() => {
      const scope = {repositoryId:'repo', workspaceId:'work', branch:'draft'};
      window.TaxonomyArchitectureWorkflow = {getScope:() => scope};
      window.reviewed = [];
      window.commands = [];
      window.TaxonomyArchitectureLifecycleApi = {
        async reviewRequirementIntake({text}) {
          window.reviewed.push(text);
          const attempt = window.reviewed.filter(value => value === text).length;
          const retryStatus = ['UNAVAILABLE','FAILED','PARTIAL','COMPLETE'][attempt - 1];
          const status = text === 'Prüfung wiederholen' ? retryStatus : 'COMPLETE';
          if (status === 'UNAVAILABLE') throw Error('temporary failure');
          return {status, scope, candidates:[], inputHash:await window.TaxonomyRequirementIntake.inputHash(text)};
        }
      };
      const form = document.querySelector('form');
      window.TaxonomyRequirementIntake.attach(form, {textElement:form.querySelector('#versionText'), projectId:7});
      form.addEventListener('submit', async event => {
        event.preventDefault();
        const command = await window.TaxonomyRequirementIntake.prepare(form, {text:form.querySelector('#versionText').value}, 7);
        if (command) window.commands.push(command.choice);
      });
    });
    const text = page.locator('#versionText'), reason = page.locator('#changeReason');
    const review = page.getByRole('button', {name:'Text prüfen',exact:true});
    const section = page.getByRole('region', {name:'Anforderungsprüfung'});
    await text.fill('Prüfung wiederholen');
    for (let attempt = 1; attempt <= 3; attempt++) {
      await review.click();
      await section.getByText('Die Prüfung ist unvollständig', {exact:false}).waitFor({timeout:4000});
      assert.equal(await page.evaluate(() => window.reviewed.length), attempt);
      assert.equal(await section.getAttribute('aria-busy'), 'false');
      assert.equal(await section.evaluate(el => el.contains(document.activeElement)), true);
      assert.deepEqual(await page.evaluate(() => window.commands), []);
    }
    await review.click();
    await section.getByText('Wählen Sie', {exact:false}).waitFor({timeout:4000});
    assert.deepEqual(await page.evaluate(() => window.reviewed), Array(4).fill('Prüfung wiederholen'));
    await section.locator('[data-intake-choice="NEW"]').click();
    await page.getByRole('button',{name:'Auswahl speichern', exact:true}).click();
    assert.equal(await reason.evaluate(el => document.activeElement === el && el.validity.valueMissing), true);
    assert.deepEqual(await page.evaluate(() => window.commands), []);

    await reason.fill('Fachliche Änderung');
    await text.fill('Geänderter Text');
    await review.click();
    await section.locator('[data-intake-choice="NEW"]').click();
    assert.deepEqual(await page.evaluate(() => window.commands), []);
    await page.getByRole('button',{name:'Auswahl speichern',exact:true}).click();
    await page.waitForFunction(() => window.commands.length === 1, {timeout:4000});
    assert.deepEqual(await page.evaluate(() => window.reviewed), [...Array(4).fill('Prüfung wiederholen'),'Geänderter Text']);
  } finally { await page.close(); }
});
