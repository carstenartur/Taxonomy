import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { chromium } from 'playwright';
import { settleWelcomeAfterNavigation } from './ui-role-fixtures.mjs';

const requirement = 'Die Vergabestelle bewertet die Angebote. Das Gremium sendet den Bewertungsbericht an die Direktion. Die Direktion unterzeichnet die Zuschlagsentscheidung.';
const family = 'PROCUREMENT_AWARD';

function localServer(url) {
  const base = new URL(url);
  assert(['localhost', '127.0.0.1', '[::1]'].includes(base.hostname), 'Use a disposable loopback server');
  return base;
}

function architecture(revision) {
  return [
    'meta {', ' language: "taxdsl";', ' version: "2.1";', ' namespace: "qa";',
    ' catalogueRevision: "' + revision + '";', '}',
    'organization city {', ' title: "Stadt";', '}',
    'organization buying {', ' title: "Vergabestelle";', ' parentId: "city";', '}',
    'organization housing {', ' title: "Bauamt";', ' parentId: "city";', '}',
    'organization regional {', ' title: "Landesbetrieb";', '}',
    'element award-portal type UserApplication {', ' title: "Vergabeportal";', '}',
    'element housing-portal type UserApplication {', ' title: "Bauvergabeportal";', '}', ''
  ].join('\n');
}

async function acceptCommand(page, submit) {
  const listen = suffix => page.waitForResponse(response => response.request().method() === 'POST'
    && new URL(response.url()).pathname === '/api/architecture/editor/' + suffix);
  const [preview] = await Promise.all([listen('preview'), submit.click()]);
  assert.equal(preview.status(), 200, await preview.text());
  await page.locator('#editorPreviewDialog[open]').waitFor();
  const [accepted] = await Promise.all([listen('commands'), page.locator('#editorAccept').click()]);
  assert([200, 202].includes(accepted.status()), await accepted.text());
  const { context } = await accepted.json();
  await page.waitForFunction(revision => new URL(location.href).searchParams.get('revision') === String(revision)
    && document.getElementById('architectureEditor')?.getAttribute('aria-busy') === 'false', context.revision);
  return context;
}

async function target(page, organization) {
  await page.locator('#editorBriefFields-objective').fill('Vergabeentscheidung unterstützen');
  await page.locator('#editorBriefFields-targetOrganizationId').selectOption(organization);
  await page.locator('#editorBriefReason').fill('Zuständige Organisation des Vorhabens festlegen');
  return acceptCommand(page, page.locator('#editorBriefSave'));
}

async function prefer(page, unit, element) {
  const form = page.locator('#editorBriefPreferenceForm');
  const details = page.locator('details').filter({ has: form }).last();
  if (!(await details.evaluate(node => node.open))) await details.locator('summary').first().click();
  await page.locator('#editorBriefRuleUnit').selectOption(unit);
  await page.locator('#editorBriefFamily').selectOption(family);
  await page.locator('#editorBriefElement').selectOption(element);
  await page.locator('#editorBriefPreferenceReason').fill('Für das Vergabeverfahren der Einheit freigegeben');
  return acceptCommand(page, form.locator('button[type=submit]'));
}

function procurement(preview, revision) {
  assert.equal(preview.semanticRevision, revision);
  const match = preview.architectureFragments.find(fragment => fragment.id === family);
  assert.equal(match?.status, 'SUGGESTED');
  return match.localImplementation ?? null;
}

async function showInAnalysis(context, base, scope, selected, expected, output) {
  const page = await context.newPage();
  page.setDefaultTimeout(45000);
  try {
    const url = new URL('/', base);
    url.search = new URLSearchParams({ ...scope, lang: 'de', architectureSource: 'analysis', revision: selected.revision });
    url.hash = 'analyze';
    await page.goto(url.href, { waitUntil: 'domcontentloaded' });
    await settleWelcomeAfterNavigation(page);
    await page.waitForFunction(id => window.TaxonomyArchitectureWorkflow?.getScope?.()?.workspaceId === id
      && window.TaxonomyAnalysisSession?.state?.().ready, scope.workspaceId);
    const options = page.locator('#analysisAdvancedControls');
    if (!(await options.evaluate(node => node.open))) await options.locator('summary').first().click();
    await page.locator('#analysisArchitectureFragments').check();
    await page.locator('#analysisPreviewLive').check();
    const input = page.locator('#businessText');
    const [response] = await Promise.all([
      page.waitForResponse(result => result.request().method() === 'POST'
        && new URL(result.url()).pathname === '/api/analysis/preview'
        && result.request().postDataJSON()?.businessText === requirement),
      input.fill(requirement)
    ]);
    assert.equal(response.status(), 200, await response.text());
    assert.deepEqual(procurement(await response.json(), selected.revision), expected);
    const resultPanel = page.locator('#analysisPreview');
    if (!(await resultPanel.evaluate(node => node.open))) await resultPanel.locator('summary').first().click();
    const match = page.locator('#analysisPreviewFragments details').filter({ hasText: expected.elementId }).first();
    if (!(await match.evaluate(node => node.open))) await match.locator('summary').first().click();
    await match.getByText(expected.elementTitle, { exact: false }).first().waitFor({ state: 'visible' });
    await match.screenshot({ path: path.join(output, 'preview.png') });
  } finally {
    await page.close();
  }
}

// The caller supplies a signed-in browser. Every mutation belongs to the newly provisioned private workspace.
export async function verifyOrganizationFragmentReuse({ page, baseUrl, output }) {
  const base = localServer(baseUrl);
  page.setDefaultTimeout(45000);
  await mkdir(output, { recursive: true });
  const loginForm = await page.request.get(new URL('/login', base).href);
  assert(loginForm.ok());
  const csrf = await page.evaluate(html => new DOMParser().parseFromString(html, 'text/html')
    .querySelector('#loginForm input[name="_csrf"]')?.value, await loginForm.text());
  assert(csrf, 'Expected a fresh CSRF token for the authenticated local session');

  async function native(endpoint, options = {}, workspaceId = '') {
    const response = await page.request.fetch(new URL(endpoint, base).href, {
      ...options, headers: { 'X-CSRF-TOKEN': csrf, 'X-Taxonomy-Workspace-Id': workspaceId, ...options.headers }
    });
    assert(response.ok(), endpoint + ' returned ' + response.status() + ': ' + (await response.text()).slice(0, 450));
    return response;
  }

  const workspace = await (await native('/api/workspace/create', {
    method: 'POST', data: { displayName: 'Prüfung Organisationsbausteine ' + Date.now() }
  })).json();
  const id = workspace.workspaceId;
  assert(id);
  const provisioned = await (await native('/api/workspace/provision', { method: 'POST' }, id)).json();
  assert.equal(provisioned.status, 'READY');
  await native('/api/workspace/' + encodeURIComponent(id) + '/switch', { method: 'POST' }, id);
  const initialEditor = await (await native('/api/architecture/editor', {}, id)).json();
  const selected = initialEditor.document.context;
  assert.equal(selected.workspaceScopeKey, id);
  assert.equal(selected.writeMode, 'PRIVATE_WORKSPACE');
  const scope = { repositoryId: selected.repositoryId, workspaceId: id, workspaceScopeKey: id, branch: selected.branch };
  const query = new URLSearchParams(scope);
  async function readPreview(revision) {
    const data = { businessText: requirement, taxonomyRoots: [], architectureFragments: true, expectedSemanticRevision: revision };
    return (await native('/api/analysis/preview?' + query, { method: 'POST', data }, id)).json();
  }

  const initial = await readPreview();
  assert(initial.catalogueRevision);
  const commitParams = new URLSearchParams({ ...scope, message: 'Prepare synthetic procurement organizations' });
  const seeded = await (await native('/api/dsl/commit?' + commitParams, {
    method: 'POST', data: architecture(initial.catalogueRevision), headers: { 'Content-Type': 'text/plain;charset=UTF-8' }
  }, id)).json();
  assert.match(seeded.commitId, /^[a-f0-9]{40}$/);
  const editor = new URL('/architecture/editor', base);
  editor.search = new URLSearchParams({ ...scope, lang: 'de' });
  await page.goto(editor.href, { waitUntil: 'domcontentloaded' });
  await settleWelcomeAfterNavigation(page);
  await page.locator('#editorBriefFields-targetOrganizationId option[value="buying"]').waitFor({ state: 'attached' });

  const observations = [];
  async function observe(label, version, expected) {
    const use = procurement(await readPreview(version.revision), version.revision);
    if (expected) {
      assert.deepEqual([use?.targetOrgId, use?.ruleOrgId, use?.elementId], expected);
      assert.equal(use.repositoryId, scope.repositoryId);
      assert.match(use.modelSha256, /^[0-9a-f]{64}$/);
    } else {
      assert.equal(use, null);
    }
    observations.push({ case: label, semanticRevision: version.revision, status: 'SUGGESTED', localImplementation: use });
    await writeFile(path.join(output, 'observations.json'), JSON.stringify(observations, null, 2) + '\n');
    return use;
  }
  await target(page, 'buying');
  await prefer(page, 'city', 'award-portal');
  const inherited = await prefer(page, 'housing', 'housing-portal');
  const inheritance = ['buying', 'city', 'award-portal'];
  const use = await observe('child inherits parent rule', inherited, inheritance);
  await page.locator('#editorBriefPreferenceForm').screenshot({ path: path.join(output, 'editor.png') });
  await observe('peer overrides parent', await target(page, 'housing'), ['housing', 'housing', 'housing-portal']);
  await observe('unrelated root', await target(page, 'regional'), null);
  await observe('no target organization', await target(page, ''), null);
  assert.deepEqual(await observe('earlier child revision', inherited, inheritance), use);
  await showInAnalysis(page.context(), base, scope, inherited, use, output);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const base = localServer(process.env.TAXONOMY_QA_BASE_URL || 'http://127.0.0.1:18080');
  const password = process.env.TAXONOMY_QA_PASSWORD;
  assert(password, 'Set TAXONOMY_QA_PASSWORD for the local server');
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROMIUM_EXECUTABLE });
  try {
    const page = await browser.newPage({ locale: 'de-DE', viewport: { width: 1280, height: 900 } });
    await page.goto(new URL('/login', base).href);
    const login = await page.request.post(new URL('/login', base).href, {
      form: { username: process.env.TAXONOMY_QA_USER || 'admin', password,
        _csrf: await page.locator('#loginForm input[name="_csrf"]').inputValue() }, maxRedirects: 0
    });
    assert.equal(login.status(), 302);
    assert(!login.headers().location?.includes('/login'));
    await verifyOrganizationFragmentReuse({ page, baseUrl: base.href,
      output: process.env.TAXONOMY_QA_OUTPUT || 'target/organization-fragment-reuse' });
    console.log('Verified the selected organization, both fallback cases, and the historical preview.');
  } finally {
    await browser.close();
  }
}
