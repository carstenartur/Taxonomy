import {scoringModules} from './analysis-module-fixture.mjs';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import test from 'node:test';
import vm from 'node:vm';

const root = new URL('../../taxonomy-app/src/main/resources/static/js/', import.meta.url);
const sources = new Map();
for (const path of ['api/taxonomy-api-client.js', 'core/taxonomy-administrative-catalogue.js', 'api/analysis-adapter-api.js', 'api/analysis-api.js', 'api/portfolio-api.js',
  'api/workspace-api.js', 'api/architecture-lifecycle-api.js', 'shared/architecture-lifecycle.js',
  'shared/requirement-intake.js', 'api/search-api.js', 'versioning/taxonomy-context-bar.js',
  'api/import-api.js', 'api/analysis-session-api.js', 'core/taxonomy-analysis-session-core.js',
  'core/taxonomy-analysis-session-transport.js', 'portfolio/taxonomy-portfolio-async.js',
  'core/taxonomy-analysis.js', 'shared/taxonomy-document-import.js', 'shared/taxonomy-import.js', 'api/export-api.js',
  'api/copilot-api.js', 'api/architecture-workbench-api.js', 'api/document-templates-api.js', 'shared/architecture-workflow.js', 'portfolio/taxonomy-portfolio.js', ...scoringModules, 'api/proposals-api.js', 'api/hypotheses-api.js', 'shared/taxonomy-database-setup.js']) {
  sources.set(path, await readFile(new URL(path, root), 'utf8'));
}

function deferred() {
  let resolve, reject;
  const promise = new Promise((yes, no) => {resolve = yes; reject = no;});
  return {promise, resolve, reject};
}
const flush = () => new Promise(resolve => setImmediate(resolve));

function boot(fetchImpl, {analysis = false, portfolio = false, beforeCanonical = false, workflow = false, search = '', nodes = new Map()} = {}) {
  const events = [], listeners = new Map(), windowListeners = new Map(), timers = new Map(), stored = new Map();
  let timerId = 0;
  const runtime = {workspaceId: 'workspace-a', analysisGeneration: 0, invalidating: false};
  const window = {
    fetch: fetchImpl,
    location: {href: 'https://taxonomy.example/taxonomy/projects' + search, search, origin: 'https://taxonomy.example', pathname: '/taxonomy/projects'},
    TaxonomyI18n: {t: (key, ...args) => key + args.join(' '), getBasePath: () => '/taxonomy', resolveUrl: path => String(path).startsWith('/api/') ? '/taxonomy' + path : path},
    localStorage: {getItem: key => stored.get(key) || null, setItem: (key, value) => stored.set(key, value), removeItem: key => stored.delete(key)},
    sessionStorage: {getItem: () => null, setItem() {}, removeItem() {}},
    addEventListener(type, listener) {if (!windowListeners.has(type)) windowListeners.set(type, []); windowListeners.get(type).push(listener);},
    removeEventListener(type, listener) {windowListeners.set(type, (windowListeners.get(type) || []).filter(value => value !== listener));},
    dispatchEvent(event) {for (const listener of windowListeners.get(event.type) || []) listener(event); return true;},
    setTimeout: (callback, delay) => {timers.set(++timerId, {callback, delay}); return timerId;},
    clearTimeout: id => timers.delete(id),
    setInterval: () => 1, clearInterval() {},
    TaxonomyContentLanguage: {analysis: () => 'en'}
  };
  const C = {
    runtime, S: {}, language: () => 'en', requestUrl: input => new URL(String(input), window.location.href),
    comparable: JSON.stringify, jsonRequest: async () => null, currentPayload: () => ({}),
    installWorkspaceFetchRouting() {}, installWorkspaceEventSourceRouting() {}
  };
  window.__TaxonomyAnalysisSessionContext = C;
  const document = {
    documentElement: {lang: 'en'},
    querySelector: selector => selector === 'meta[name="_csrf"]' ? {content: 'csrf-fixture'}
      : selector === 'meta[name="_csrf_header"]' ? {content: 'X-CSRF-TOKEN'} : null,
    querySelectorAll: () => [], getElementById: id => nodes.get(id) || null,
    createTextNode: text => ({textContent: String(text)}),
    createElement: () => ({innerHTML: '', appendChild(node) {this.innerHTML += node.textContent || '';}}),
    addEventListener(type, listener) {if (!listeners.has(type)) listeners.set(type, []); listeners.get(type).push(listener);},
    dispatchEvent(event) {events.push(event); for (const listener of listeners.get(event.type) || []) listener(event); return true;}
  };
  const context = vm.createContext({window, document, console, URL, URLSearchParams, Request, Response,
    Headers, FormData, Blob, AbortController, DOMException, Proxy, Reflect,
    CustomEvent: class {constructor(type, options = {}) {this.type = type; this.detail = options.detail;}},
    crypto: {randomUUID: () => 'feature-request-id'},
    setTimeout: window.setTimeout, clearTimeout: window.clearTimeout, queueMicrotask,
    Date, Math, Number, Object, Array, JSON, Promise, Set, Map, WeakMap});
  context.fetch = (...args) => window.fetch(...args);
  context.TaxonomyI18n = window.TaxonomyI18n;
  context.TaxonomyUtils = {escapeHtml: String};
  function load(path) {vm.runInContext(sources.get(path), context, {filename: path});}
  if (beforeCanonical && workflow) load('shared/architecture-workflow.js');
  if (beforeCanonical && analysis) load('core/taxonomy-analysis-session-transport.js');
  if (beforeCanonical && portfolio) load('portfolio/taxonomy-portfolio-async.js');
  const source = sources.get('api/taxonomy-api-client.js');
  const marker = source.indexOf('(function loadAuthenticatedUiSurfaces');
  assert.ok(marker > 0);
  vm.runInContext(source.slice(0, marker), context, {filename: 'taxonomy-api-client.js'});
  load('api/analysis-adapter-api.js'); load('api/analysis-api.js'); load('api/portfolio-api.js'); load('api/import-api.js');
  if (workflow && !beforeCanonical) load('shared/architecture-workflow.js');
  if (analysis && !beforeCanonical) load('core/taxonomy-analysis-session-transport.js');
  if (portfolio && !beforeCanonical) load('portfolio/taxonomy-portfolio-async.js');
  return {window, context, C, runtime, document, events, timers, stored, nodes, load};
}

function bootDraftSession(fetchImpl) {
  const app = boot(fetchImpl);
  delete app.window.__TaxonomyAnalysisSessionContext;
  app.window.TaxonomyState = {};
  app.load('core/taxonomy-analysis-session-core.js');
  const session = app.window.__TaxonomyAnalysisSessionContext;
  Object.assign(session.runtime, {workspaceId: 'workspace-a', version: 7});
  app.load('api/analysis-session-api.js');
  app.load('core/taxonomy-analysis-session-transport.js');
  return {...app, session};
}

test('snapshot comparison uses the retained project snapshot endpoint with ordered identities', async () => {
  const requests = [];
  const app = boot(async (url, init) => {
    requests.push({url: new URL(String(url), 'https://taxonomy.example'), init});
    return Response.json({olderSnapshotId: 'old/snapshot', newerSnapshotId: 'new snapshot',
      scoreChanges: {}, addedElements: [], removedElements: [], addedRelations: [], removedRelations: [],
      taxonomyFingerprintChanged: false, promptFingerprintChanged: false, providerChanged: false});
  });
  const result = await app.window.TaxonomyPortfolioApi.compareRequirementAnalyses(7, 11, 'new snapshot', 'old/snapshot');
  assert.equal(requests.length, 1);
  assert.equal(requests[0].url.pathname, '/taxonomy/api/projects/7/snapshots/diff');
  assert.equal(requests[0].url.searchParams.get('older'), 'old/snapshot');
  assert.equal(requests[0].url.searchParams.get('newer'), 'new snapshot');
  assert.equal(requests[0].init.method, 'GET');
  assert.equal(new Headers(requests[0].init.headers).get('X-Taxonomy-Workspace-Id'), 'workspace-a');
  assert.equal(result.newerSnapshotId, 'new snapshot');
});

for (const transition of ['reanalysis', 'architecture navigation']) {
test(`the canonical transport preserves an admitted draft acknowledgement across ${transition}`, async () => {
  const first = deferred(), requests = [];
  const app = bootDraftSession(async (url, init) => {
    requests.push({url, init, body: JSON.parse(init.body)});
    return requests.length === 1 ? first.promise
      : Response.json({workspaceId: 'workspace-a', branch: 'draft', version: 9,
        payload: {businessText: 'partial results'}});
  });
  const {session} = app;
  const saving = session.jsonRequest('/api/analysis-drafts/workspace-a', {
    method: 'PUT', body: JSON.stringify({payload: {businessText: 'before reanalysis'}})
  });
  const outcome = Promise.allSettled([saving]);
  await flush();
  assert.equal(requests.length, 1);
  assert.equal(requests[0].body.expectedVersion, 7);
  assert.equal(new Headers(requests[0].init.headers).get('X-Taxonomy-Workspace-Id'), 'workspace-a');
  if (transition === 'reanalysis') session.cancelDerivedRequests('reanalysis');
  else {
    app.window.TaxonomyAppChrome = {getContext: () => ({architecture: {
      repositoryId: 'displayed-repository', workspaceScopeKey: 'displayed-workspace', branch: 'review'
    }})};
    app.document.dispatchEvent({type: 'taxonomy:entity-context-changed'});
  }
  first.resolve(Response.json({workspaceId: 'workspace-a', branch: 'draft', version: 8,
    payload: {businessText: 'before reanalysis'}}));
  const result = (await outcome)[0];
  assert.equal(result.status, 'fulfilled',
    `A committed draft revision must reach its queue owner: ${result.reason?.message}`);
  assert.equal(session.runtime.version, 8);
  await session.jsonRequest('/api/analysis-drafts/workspace-a', {
    method: 'PUT', body: JSON.stringify({payload: {businessText: 'partial results'}})
  });
  assert.equal(requests[1].body.expectedVersion, 8);
  assert.deepEqual(requests.map(request => request.init.method), ['PUT', 'PUT']);
  assert.equal(session.runtime.version, 9);
  assert.equal(app.timers.size, 0);
});
}

for (const transition of ['workspace replacement', 'draft discard']) {
test(`an admitted draft acknowledgement stays fenced after ${transition}`, async () => {
  const response = deferred(), requests = [];
  const app = bootDraftSession(async (url, init) => {
    requests.push({url, init});
    return response.promise;
  });
  const {session} = app;
  const saving = session.jsonRequest('/api/analysis-drafts/workspace-a', {
    method: 'PUT', body: JSON.stringify({payload: {businessText: 'previous draft'}})
  });
  const outcome = Promise.allSettled([saving]);
  await flush();
  if (transition === 'workspace replacement') session.runtime.workspaceId = 'workspace-b';
  else {
    session.runtime.draftGeneration++;
    session.runtime.draftAcknowledgementGeneration++;
  }
  response.resolve(Response.json({workspaceId: 'workspace-a', branch: 'draft', version: 8,
    payload: {businessText: 'previous draft'}}));
  assert.equal((await outcome)[0].status, 'rejected');
  assert.equal(session.runtime.version, 7, 'An obsolete acknowledgement must not advance the current draft');
  assert.equal(requests.length, 1, 'A stale draft must not be resubmitted');
  assert.equal(app.timers.size, 0);
});
}

test('a draft status read remains fenced when the selected source changes', async () => {
  const response = deferred();
  const app = bootDraftSession(() => response.promise);
  const reading = app.session.jsonRequest('/api/analysis-drafts/workspace-a/status', {method: 'GET'});
  const outcome = Promise.allSettled([reading]);
  await flush();
  app.window.TaxonomyAppChrome = {getContext: () => ({architecture: {branch: 'different'}})};
  app.document.dispatchEvent({type: 'taxonomy:entity-context-changed'});
  response.resolve(Response.json({workspaceId: 'workspace-a', branch: 'draft', version: 8}));
  const result = (await outcome)[0];
  assert.equal(result.status, 'rejected');
  assert.equal(result.reason.code, 'ABORTED');
  assert.equal(app.session.runtime.version, 7);
  assert.equal(app.timers.size, 0);
});

test('an admitted draft receipt cannot cross an authentication failure', async () => {
  const response = deferred();
  const app = bootDraftSession((url, init) => init.method === 'PUT' ? response.promise
    : Promise.resolve(Response.json({detail: 'Session expired'}, {status: 401})));
  const saving = app.session.jsonRequest('/api/analysis-drafts/workspace-a', {
    method: 'PUT', body: JSON.stringify({payload: {businessText: 'previous session'}})
  });
  const outcome = Promise.allSettled([saving]);
  await flush();
  await assert.rejects(app.window.TaxonomyApiClient.getJson('/api/account/me'),
    error => error.status === 401);
  response.resolve(Response.json({workspaceId: 'workspace-a', branch: 'draft', version: 8,
    payload: {businessText: 'previous session'}}));
  const result = (await outcome)[0];
  assert.equal(result.status, 'rejected');
  assert.equal(result.reason.code, 'ABORTED');
  assert.equal(app.session.runtime.version, 7);
  assert.equal(app.timers.size, 0);
});

test('global database onboarding survives initial workspace hydration without acquiring a workspace pin',async()=>{
  const status=deferred(),requests=[];
  const app=boot(async(url,init)=>{
    const endpoint=new URL(url, 'https://taxonomy.example');
    if(endpoint.pathname.endsWith('/api/account/me'))return Response.json({administrator:true});
    requests.push({endpoint,init});return status.promise;
  });
  app.document.readyState='loading';
  app.load('shared/taxonomy-database-setup.js');
  const preparation=app.window.TaxonomyDatabaseSetup.prepareWelcome();
  await flush();
  assert.equal(requests.length,1);assert.equal(requests[0].endpoint.pathname,'/taxonomy/api/admin/database-setup');
  app.runtime.workspaceId='hydrated-workspace';app.runtime.analysisGeneration++;
  app.document.dispatchEvent({type:'taxonomy:entity-context-changed'});
  status.resolve(Response.json({database:'hsqldb',inMemory:true,promptRequired:true}));
  assert.equal(await preparation,true,'The application database offer must survive unrelated workspace initialization');
  assert.equal(requests[0].endpoint.searchParams.has('workspaceId'),false);
  assert.equal(new Headers(requests[0].init.headers).has('X-Taxonomy-Workspace-Id'),false);
  assert.equal(requests[0].init.signal.aborted,false);
  assert.equal(app.timers.size,0);
});

test('a report download link retains its repository, working copy and branch behind the application prefix', () => {
  const {window} = boot(() => { throw new Error('Building the download link must not send a request'); });
  const selected = {repositoryId:'repo-a', workspaceId:'copy-a', workspaceScopeKey:'copy-a', branch:'review/A'};
  window.TaxonomyArchitectureWorkflow = {getScope: () => selected};
  const link = new URL(window.TaxonomyPortfolioApi.reportUrl(41, 'json', {matrix:'taxonomy', requirementId:'7'}), window.location.href);
  assert.equal(link.pathname, '/taxonomy/api/projects/41/reports/json');
  assert.deepEqual(Object.fromEntries(link.searchParams), {matrix:'taxonomy', requirementId:'7', repositoryId:'repo-a',
    workspaceScopeKey:'copy-a', workspaceId:'copy-a', branch:'review/A'});
  selected.repositoryId = 'central-b';
  selected.workspaceId = '';
  selected.workspaceScopeKey = '__shared__';
  selected.branch = 'release';
  const central = new URL(window.TaxonomyPortfolioApi.reportUrl(41, 'html'), window.location.href);
  assert.equal(central.searchParams.get('workspaceId'), '');
  assert.equal(central.searchParams.get('repositoryId'), 'central-b');
  assert.equal(central.searchParams.get('branch'), 'release');
  assert.equal(link.searchParams.get('repositoryId'), 'repo-a');
});

test('portfolio startup reads the selected source only after lifecycle initialization settles',async()=>{
  const hydration=deferred(),requests=[],nodes=new Map();
  function element() {return {value:'',textContent:'',innerHTML:'',dataset:{},children:[],
    classList:{add(){},remove(){},toggle(){}},addEventListener(){},setAttribute(){},
    append(...values){this.children.push(...values);},appendChild(value){this.children.push(value);},
    replaceChildren(...values){this.children=values;},scrollIntoView(){}};}
  const template=await readFile(new URL('../../taxonomy-app/src/main/resources/templates/projects.html',import.meta.url),'utf8');
  for(const match of template.matchAll(/\bid="([^"]+)"/g))nodes.set(match[1],element());
  let scope={workspaceId:'initial-workspace',repositoryId:'initial-repository',branch:'draft'};
  const app=boot(async(url,init)=>{requests.push({url,init});return Response.json([]);},{nodes});
  app.window.TaxonomyI18n.ready=()=>Promise.resolve();
  app.window.TaxonomyArchitectureLifecycle={ready:()=>hydration.promise};
  app.window.TaxonomyArchitectureWorkflow={getScope:()=>scope,preferredProject:()=>null};
  const query=app.document.querySelector;
  app.document.querySelector=selector=>query(selector)||element();
  app.document.createElement=element;
  vm.runInContext(sources.get('portfolio/taxonomy-portfolio.js').replace(/\}\)\(\);\s*$/,
    'window.portfolioStartupFixture = {initialize,state};})();'),app.context);
  const started=app.window.portfolioStartupFixture.initialize();
  await flush();const earlyRequests=requests.length;
  scope={workspaceId:'resolved-workspace',repositoryId:'resolved-repository',branch:'draft'};
  app.runtime.workspaceId='resolved-workspace';hydration.resolve({context:scope});
  await started;
  assert.equal(earlyRequests,0,'The initial portfolio must not use the source before lifecycle hydration');
  assert.equal(requests.length,1);
  const request=new URL(requests[0].url,'https://taxonomy.example');
  assert.equal(request.searchParams.get('workspaceId'),'resolved-workspace');
  assert.equal(request.searchParams.get('repositoryId'),'resolved-repository');
  assert.equal(new Headers(requests[0].init.headers).get('X-Taxonomy-Workspace-Id'),'resolved-workspace');
});

async function bootPortfolioCompletion({selectedProjectId = null} = {}) {
  const hydration = deferred(), requests = [], pageErrors = [], clickResults = [], nodes = new Map();
  function element() {
    const listeners = new Map(), classes = new Set(), attributes = new Map();
    return {value: '', textContent: '', innerHTML: '', dataset: {}, children: [], disabled: false,
      classList: {add: value => classes.add(value), remove: value => classes.delete(value),
        contains: value => classes.has(value),
        toggle(value, force) {const enabled = force ?? !classes.has(value); if (enabled) classes.add(value); else classes.delete(value);}},
      addEventListener(type, listener) {listeners.set(type, [...listeners.get(type) || [], listener]);},
      fire(type) {return (listeners.get(type) || []).map(listener => listener({target: this, currentTarget: this, preventDefault() {}}));},
      click() {
        if (this.disabled) return;
        // Native click() ignores listener promises. Observe their rejection here
        // as the browser's pageerror, without creating a Node unhandled rejection.
        for (const result of this.fire('click')) {
          clickResults.push(Promise.resolve(result).catch(error => pageErrors.push(error.message)));
        }
      },
      setAttribute: (key, value) => attributes.set(key, value), getAttribute: key => attributes.get(key),
      removeAttribute: key => attributes.delete(key), scrollIntoView() {},
      append(...values) {this.children.push(...values);}, appendChild(value) {this.children.push(value);},
      replaceChildren(...values) {this.children = values;}};
  }
  const template = await readFile(new URL('../../taxonomy-app/src/main/resources/templates/projects.html', import.meta.url), 'utf8');
  for (const match of template.matchAll(/\bid="([^"]+)"/g)) nodes.set(match[1], element());
  nodes.get('projectWorkspace').classList.add('d-none');
  const project = selectedProjectId ? {id: selectedProjectId, projectKey: 'SELECTED', title: 'Selected project', status: 'ACTIVE'} : null;
  const job = {id: 'restored-job', projectId: 3, status: 'RUNNING', items: []};
  const jobUrl = 'https://taxonomy.example/taxonomy/api/projects/3/analysis-jobs/restored-job';
  const app = boot(async (url, init) => {
    const path = new URL(url, 'https://taxonomy.example').pathname.replace('/taxonomy', '');
    requests.push({path, method: init.method || 'GET'});
    if (path === '/api/projects/3/analysis-jobs/restored-job') return Response.json({...job, status: 'CANCELLED'});
    if (path === '/api/projects') return Response.json(project ? [project] : []);
    if (path === `/api/projects/${selectedProjectId}/portfolio`) return Response.json({project, metrics: {}});
    if (path === '/api/products') return Response.json([]);
    throw new Error('Unexpected fixture request: ' + path);
  }, {nodes, search: '?lang=de'});
  app.stored.set('taxonomy.portfolio.projectId', '3');
  app.stored.set('taxonomy.portfolio.analysisJobs.v2', JSON.stringify([{url: jobUrl, projectId: 3, job}]));
  app.window.TaxonomyI18n.ready = () => Promise.resolve();
  app.window.TaxonomyI18n.formatEnum = value => value;
  app.window.TaxonomyArchitectureLifecycle = {ready: () => hydration.promise};
  const query = app.document.querySelector, queried = new Map();
  app.document.querySelector = selector => {
    if (query(selector)) return query(selector);
    if (!queried.has(selector)) queried.set(selector, element());
    return queried.get(selector);
  };
  app.document.createElement = element;
  vm.runInContext(sources.get('portfolio/taxonomy-portfolio-async.js').replace(/\}\)\(\);\s*$/,
    'window.portfolioCompletionFixture = {pollActiveJobs};})();'), app.context);
  vm.runInContext(sources.get('portfolio/taxonomy-portfolio.js').replace(/\}\)\(\);\s*$/,
    'window.portfolioStartupFixture = {initialize,state};})();'), app.context);
  return {...app, hydration, requests, pageErrors, main: app.window.portfolioStartupFixture,
    async completeRestoredJob() {
      app.window.portfolioCompletionFixture.pollActiveJobs();
      const poll = [...app.timers.values()].find(timer => timer.delay === 50);
      assert.ok(poll, 'A restored RUNNING job must be observed during page startup');
      await poll.callback();
      await Promise.all(clickResults);
    }};
}

for (const phase of ['pending source initialization', 'an initialized empty project list']) {
test(`portfolio background completion is safe with ${phase}`, async () => {
  const app = await bootPortfolioCompletion();
  const started = app.main.initialize();
  if (phase === 'an initialized empty project list') {
    app.hydration.resolve({context: {workspaceId: 'workspace-a'}});
    assert.equal(await started, true);
  }
  await app.completeRestoredJob();
  app.hydration.resolve({context: {workspaceId: 'workspace-a'}});
  assert.equal(await started, true);
  assert.equal(app.main.state.selectedProjectId, null);
  assert.deepEqual(app.pageErrors, [], 'Automatic job completion must not reject through a synthetic Refresh click');
  assert.deepEqual(app.requests.map(({path}) => path).sort(), [
    '/api/projects', '/api/projects/3/analysis-jobs/restored-job'
  ], 'The durable job observation and source listing remain available without a selected project');
});
}

for (const [description, selectedProjectId, storedProjectId, refreshes] of [
  ['the selected project', 3, 3, 1],
  ['the selected project after another tab changes the preference', 3, 4, 1],
  ['a different project despite a matching stored preference', 4, 3, 0]
]) {
test(`portfolio background completion refreshes only ${description}`, async () => {
  const app = await bootPortfolioCompletion({selectedProjectId});
  app.hydration.resolve({context: {workspaceId: 'workspace-a'}});
  assert.equal(await app.main.initialize(), true, app.nodes.get('portfolioError').textContent);
  assert.equal(app.nodes.get('projectWorkspace').dataset.projectId, String(selectedProjectId));
  const portfolioReads = () => app.requests.filter(({path}) => path.endsWith('/portfolio')).length;
  assert.equal(portfolioReads(), 1);
  app.stored.set('taxonomy.portfolio.projectId', String(storedProjectId));
  await app.completeRestoredJob();
  assert.deepEqual(app.pageErrors, []);
  assert.equal(portfolioReads(), 1 + refreshes);
});
}

test('portfolio background completion guard preserves explicit command validation', async () => {
  const app = await bootPortfolioCompletion();
  app.hydration.resolve({context: {workspaceId: 'workspace-a'}});
  assert.equal(await app.main.initialize(), true);
  const [refresh] = app.nodes.get('refreshPortfolioBtn').fire('click');
  await assert.rejects(refresh, {message: 'Bitte zuerst ein Projekt auswählen.'});
  assert.deepEqual(app.requests.map(({path}) => path), ['/api/projects']);
});

for (const [description, search, usesDefault] of [
  ['no pins', '', true],
  ['only repository and branch pins', '?repositoryId=ready-repository&branch=draft', true],
  ['an exact private source', '?repositoryId=ready-repository&branch=draft&workspaceScopeKey=ready-workspace', false]
]) {
test(`an early portfolio with ${description} enables intake and creation for its confirmed source`, async () => {
  const requests = [], nodes = new Map();
  const projectSubmit = {disabled: false, dataset: {}, closest: () => null};
  const signOutSubmit = {disabled: false, dataset: {}, closest: () => null};
  const stand = {workspaceId: 'ready-workspace', workspaceScopeKey: 'ready-workspace',
    repositoryId: 'ready-repository', branch: 'draft', revision: 1, commit: 'a'.repeat(40)};
  function element() {
    const listeners = new Map();
    return {value: '', textContent: '', children: [], dataset: {}, classList: {add() {}, remove() {}, toggle() {}},
      addEventListener(type, listener) {listeners.set(type, listener);}, setAttribute() {}, removeAttribute() {}, scrollIntoView() {},
      fire(type) {return listeners.get(type)?.({currentTarget: this, target: this, preventDefault() {}});},
      append(...values) {this.children.push(...values);}, replaceChildren(...values) {this.children = values;},
      reset() {}};
  }
  const template = await readFile(new URL('../../taxonomy-app/src/main/resources/templates/projects.html', import.meta.url), 'utf8');
  for (const match of template.matchAll(/\bid="([^"]+)"/g)) nodes.set(match[1], element());
  nodes.set('architectureLifecycle', element());
  const requirement = element();
  let sourcePending = true, projectCreated = false;
  const app = boot(async (url, init) => {
    const {pathname, searchParams} = new URL(url, 'https://taxonomy.example');
    const method = init.method || 'GET';
    requests.push({path: pathname.replace('/taxonomy', ''), method, searchParams});
    if (pathname.endsWith('/api/workspace/current')) {
      return sourcePending ? Response.json({state: 'INITIAL_SOURCE_PENDING'}, {status: 202})
        : Response.json({workspaceId: stand.workspaceId, provisioningStatus: 'READY'});
    }
    if (pathname.endsWith('/api/architecture/lifecycle')) {
      if (sourcePending && searchParams.get('workspaceId') !== stand.workspaceId) {
        return Response.json({detail: 'The first checkpoint is pending'}, {status: 409});
      }
      return Response.json({context: stand, projectionState: 'READY', source: 'WORKSPACE_REVISION', mayEdit: true});
    }
    if (pathname.endsWith('/intake-review')) {
      const {text} = JSON.parse(init.body);
      return Response.json({status: 'COMPLETE', scope: stand, candidates: [],
        inputHash: createHash('sha256').update(text).digest('hex')});
    }
    if (method === 'POST' && pathname.endsWith('/api/projects')) {
      projectCreated = true;
      return Response.json({id: 7, projectKey: 'FIRST', title: 'First project'});
    }
    return Response.json([]);
  }, {nodes, search, workflow: true});
  app.runtime.workspaceId = null;
  app.context.location = app.window.location;
  app.context.TextEncoder = TextEncoder;
  app.context.FormData = class {
    forEach(callback) {callback('FIRST', 'projectKey'); callback('First project', 'title');}
  };
  app.load('api/workspace-api.js');
  app.window.TaxonomyI18n.ready = () => Promise.resolve();
  app.window.TaxonomyUtils = {hideModal() {}};
  const query = app.document.querySelector;
  app.document.querySelector = selector => selector === '#requirementForm [name="text"]' ? requirement
    : query(selector) || element();
  app.document.querySelectorAll = selector => {
    const selectors = selector.split(',').map(part => part.trim());
    if (selectors.includes('button[type="submit"]')) return [projectSubmit, signOutSubmit];
    return selectors.includes('#projectForm button[type="submit"]') ? [projectSubmit] : [];
  };
  app.document.createElement = element;
  app.load('api/architecture-lifecycle-api.js');
  app.load('shared/architecture-lifecycle.js');
  app.load('shared/requirement-intake.js');
  vm.runInContext(sources.get('portfolio/taxonomy-portfolio.js').replace(/\}\)\(\);\s*$/,
    'window.portfolioStartupFixture = {initialize};})();'), app.context);
  const started = app.window.portfolioStartupFixture.initialize();
  let earlySubmission;
  await flush();
  const calls = () => requests.map(({path, method}) => `${method} ${path}`);
  if (usesDefault) {
    assert.deepEqual(calls(), ['GET /api/workspace/current'], 'The first overview must wait for a confirmed source');
    assert.equal(projectSubmit.disabled, true);
    assert.equal(signOutSubmit.disabled, false, 'Account actions stay available while the project source is pending');
    earlySubmission = nodes.get('projectForm').fire('submit');
    await flush();
    assert.equal(projectCreated, false);

    sourcePending = false;
    const retry = [...app.timers.values()].find(timer => timer.delay === 1000);
    assert.ok(retry, 'The pending observation has a bounded read-only retry');
    retry.callback();
  }
  assert.equal(await started, true, nodes.get('portfolioError').textContent);
  if (earlySubmission) await earlySubmission;
  assert.deepEqual(calls(), [
    ...(usesDefault ? ['GET /api/workspace/current', 'GET /api/workspace/current'] : []),
    'GET /api/architecture/lifecycle',
    'GET /api/projects',
    ...(usesDefault ? ['POST /api/projects', 'GET /api/projects'] : [])
  ]);
  assert.equal(projectCreated, usesDefault, 'A queued submission completes exactly once after source confirmation');
  assert.equal(projectSubmit.disabled, false);
  assert.deepEqual(JSON.parse(JSON.stringify(app.window.TaxonomyArchitectureLifecycle.selectedContext())), stand);
  requirement.value = 'The earliest selectable requirement.';
  requirement.fire('input');
  const intake = [...app.timers.values()].find(timer => timer.delay === 650);
  assert.ok(intake);
  intake.callback();
  await flush();
  const form = nodes.get('requirementForm');
  const choice = form.children.at(-1).children.find(child => child.dataset.intakeChoice === 'NEW');
  assert.ok(choice, 'The confirmed stand must expose a usable intake choice');
  await choice.fire('click');
  const command = await app.window.TaxonomyRequirementIntake.prepare(form, {text: requirement.value});
  assert.equal(command.choice, 'NEW');
  assert.equal(command.requirement.text, requirement.value);
  if (!usesDefault) await nodes.get('projectForm').fire('submit');
  assert.equal(projectCreated, true);
  for (const path of ['/api/architecture/lifecycle/intake-review', '/api/projects']) {
    const writes = requests.filter(request => request.path === path && request.method === 'POST');
    assert.equal(writes.length, 1, `One ${path} submission uses the confirmed source`);
    assert.equal(writes[0].searchParams.get('workspaceId'), stand.workspaceId);
    assert.equal(writes[0].searchParams.get('repositoryId'), stand.repositoryId);
    assert.equal(writes[0].searchParams.get('branch'), stand.branch);
  }
});
}

function selectedAnalysisSource(app) {
  return {repositoryId: 'selected-model', workspaceScopeKey: app.runtime.workspaceId || '__shared__',
    branch: 'draft', commit: 'a'.repeat(40)};
}
function prepareSelectedAnalysis(app) {
  app.window.TaxonomyState ||= app.C.S;
  app.window.TaxonomyAppChrome = {getContext: () => ({architecture: selectedAnalysisSource(app)})};
  app.window.TaxonomyArchitectureLifecycle = {ready: async () => ({context: selectedAnalysisSource(app)}),
    selectedContext: () => selectedAnalysisSource(app)};
}
function profileMetadata(url) {
  return new URL(url, 'https://taxonomy.example').pathname.endsWith('/api/gap/profiles');
}
const assessmentProfiles = [{id: 'compatibility', version: '1.0.0'}];

for (const barrier of ['serverUnconfirmed', 'draftDecisionPending']) {
  test(`named analysis honors ${barrier} admission before any provider request`, async () => {
    const requests = [];
    const app = boot(async (url, init) => {requests.push({url, init}); return Response.json({accepted: true});}, {analysis: true});
    app.runtime[barrier] = true;
    await assert.rejects(app.window.AnalysisApi.analyzeGap({scores: {}}, selectedAnalysisSource(app)),
      error => error.code === 'ANALYSIS_SESSION_NOT_READY');
    assert.equal(requests.length, 0, 'unconfirmed analysis must not reach the network');
  });
}

test('named analysis owns one active request and releases it after a successful response', async () => {
  const pending = deferred();
  const app = boot(() => pending.promise, {analysis: true});
  const request = app.window.AnalysisApi.detectPatterns({scores: {}}, selectedAnalysisSource(app));
  await flush();
  assert.equal(app.runtime.activeAnalysisControllers.size, 1);
  pending.resolve(Response.json({patterns: []}));
  assert.deepEqual(await request, {patterns: []});
  assert.equal(app.runtime.activeAnalysisControllers.size, 0);
  const events = app.events.filter(event => event.type === 'taxonomy:analysis-running-changed');
  assert.equal(events.length, 2, 'one admission and one completion event');
});

test('named analysis cannot publish JSON completed after its generation is abandoned', async () => {
  const body = deferred(), entered = deferred(), rendered = [];
  const response = Response.json({recommendations: ['old']});
  response.json = () => {entered.resolve(); return body.promise;};
  const app = boot(async () => response, {analysis: true});
  const request = app.window.AnalysisApi.recommend({scores: {}}, selectedAnalysisSource(app));
  request.then(value => rendered.push(value), () => {});
  await entered.promise;
  app.runtime.analysisGeneration++;
  body.resolve({recommendations: ['old']});
  await flush(); await flush();
  assert.deepEqual(rendered, [], 'the prior generation must not update the new analysis');
});

for (const status of [401, 403]) {
  test(`the actual Portfolio client emits one shared authentication transition for HTTP ${status}`, async () => {
    const calls = [];
    const app = boot(async (url, init) => {calls.push({url, init}); return Response.json({detail: 'Access expired'}, {status});}, {portfolio: true});
    await assert.rejects(app.window.TaxonomyPortfolioApi.getProject(1), error => error.status === status);
    const auth = app.events.filter(event => event.type === 'taxonomy-api-auth-failure');
    assert.equal(auth.length, 1);
    assert.equal(auth[0].detail.status, status);
    assert.equal(new Headers(calls[0].init.headers).get('X-Request-ID'), 'feature-request-id');
  });
}

test('named Portfolio admission keeps background jobs, evidence sanitation and one poll', async () => {
  const calls = [];
  const job = {id: 'job-1', projectId: 1, status: 'QUEUED', items: []};
  const app = boot(async (url, init) => {
    calls.push({url, init});
    return Response.json(job, {status: 202, headers: {Location: '/taxonomy/api/projects/1/analysis-jobs/job-1'}});
  }, {portfolio: true});
  const response = await app.window.TaxonomyPortfolioApi.analyzeRequirement(1, 2,
    {actionEvidence: 'Confirmed in the project portfolio workspace', comment: 'Human review completed'});
  assert.equal(new Headers(calls[0].init.headers).get('X-Request-ID'), 'feature-request-id');
  assert.equal(new Headers(calls[0].init.headers).get('X-CSRF-TOKEN'), 'csrf-fixture');
  assert.equal(response.status, 200, 'legacy background normalization is retained');
  assert.deepEqual(await response.json(), job, 'consume the raw response before asserting its body deadline is released');
  assert.equal(JSON.parse(calls[0].init.body).actionEvidence, null);
  assert.equal(JSON.parse(calls[0].init.body).comment, null);
  const jobs = JSON.parse(app.stored.get('taxonomy.portfolio.analysisJobs.v2'));
  assert.equal(jobs.length, 1);
  assert.equal(jobs[0].job.id, 'job-1');
  assert.equal(app.timers.size, 1, 'one durable job poll; no second admission through the global wrapper');
});

test('the actual Portfolio read ignores a response body from the workspace left behind', async () => {
  const body = deferred(), entered = deferred(), rendered = [];
  const response = Response.json({id: 2, text: 'previous workspace'});
  response.json = () => {entered.resolve(); return body.promise;};
  const app = boot(async () => response);
  app.window.TaxonomyPortfolioApi.getRequirement(1, 2).then(value => rendered.push(value), () => {});
  await entered.promise; app.runtime.workspaceId = 'workspace-b';
  body.resolve({id: 2, text: 'previous workspace'});
  await flush(); await flush();
  assert.deepEqual(rendered, []);
});

test('the actual Import FormData client retains the upload body and fences a late workspace result', async () => {
  const body = deferred(), entered = deferred(), rendered = [], calls = [];
  const response = Response.json({preview: 'old'});
  response.json = () => {entered.resolve(); return body.promise;};
  const app = boot(async (url, init) => {calls.push({url, init}); return response;});
  const upload = new FormData(); upload.set('file', new Blob(['fixture']), 'fixture.xml');
  app.window.ImportApi.preview('archimate', upload).then(value => rendered.push(value), () => {});
  await entered.promise; app.runtime.workspaceId = 'workspace-b';
  body.resolve({preview: 'old'});
  await flush(); await flush();
  assert.equal(calls[0].init.body, upload, 'FormData must not be serialized as JSON');
  assert.equal(new Headers(calls[0].init.headers).has('Content-Type'), false);
  assert.deepEqual(rendered, []);
});

function startImportProfiles(fetchImpl) {
  const select = {options: [], addEventListener() {},
    set innerHTML(value) {this.options = [{value: '', textContent: value}];},
    appendChild(option) {this.options.push(option);}};
  select.innerHTML = '<option value="">Select an import profile</option>';
  const app = boot(fetchImpl, {nodes: new Map([['importProfileSelect', select]])});
  app.runtime.workspaceId = null;
  app.context.ImportApi = app.window.ImportApi;
  app.context.console = {warn() {}};
  app.load('shared/taxonomy-import.js');
  app.document.dispatchEvent({type: 'DOMContentLoaded'});
  return {...app, select};
}

const profileFixture = [{profileId: 'archimate', displayName: 'ArchiMate', acceptedFileFormat: 'xml',
  supportedElementTypes: ['ApplicationComponent'], supportedRelationTypes: ['Serving']}];

for (const boundary of ['source hydration', 'page exit', 'other request loses authorization', 'HTTP 503', 'deadline']) {
  test(`initial obligation-profile selector handles ${boundary} before any assessment`, async () => {
    const held = deferred(), calls = [];
    const profiles = [{id:'compatibility', version:'1.0.0', description:'Compatibility'},
      {id:'service-support', version:'1.0.0', description:'Service support'}];
    const select = {dataset:{}, value:'compatibility', options:[{value:'compatibility', textContent:'Loading profiles…'}],
      replaceChildren() {this.options = [];}, append(option) {this.options.push(option);}};
    const panel = node(); panel.innerHTML = 'Previous panel content';
    const app = boot((url, init) => {
      const path = new URL(url, 'https://taxonomy.example').pathname;
      calls.push({path, init});
      if (path === '/taxonomy/api/gap/profiles') return held.promise;
      assert.equal(path, '/taxonomy/api/context/current');
      return boundary === 'other request loses authorization' ? Response.json({}, {status:403})
        : Response.json({contextId:'selected', branch:'draft', commitId:'a'.repeat(40)});
    }, {nodes:new Map([['gapProfile', select], ['gapAnalysisContent', panel]])});
    app.context.clearInterval = app.window.clearInterval;
    app.load('api/workspace-api.js');
    app.load('versioning/taxonomy-context-bar.js');
    app.load('core/taxonomy-analysis.js');
    app.document.dispatchEvent({type:'DOMContentLoaded'});
    await flush();
    assert.deepEqual(calls.map(c=>[c.init.method,c.path]), [['GET','/taxonomy/api/gap/profiles']]);
    if (boundary === 'source hydration') {
      const result = await app.window.TaxonomyContextBar.fetchAndRender('contextBar', {joinCurrent:true});
      assert.equal(result?.contextId, 'selected');
    } else if (boundary === 'page exit') {
      app.window.dispatchEvent({type:'pagehide'});
    } else if (boundary === 'other request loses authorization') {
      await assert.rejects(app.window.TaxonomyContextApi.current(), error => error.status === 403);
    } else if (boundary === 'deadline') {
      const timer = [...app.timers.values()].find(t=>t.delay === 30_000);
      assert.ok(timer, 'The canonical profile read keeps its existing 30-second deadline');
      timer.callback();
    }
    held.resolve(boundary === 'HTTP 503' ? Response.json({}, {status:503}) : Response.json(profiles));
    await flush(); await flush();
    if (boundary === 'source hydration') {
      assert.deepEqual(select.options.map(o=>[o.value,o.textContent]),
        profiles.map(p=>[p.id,p.description+' ('+p.version+')']));
      assert.equal(select.dataset.loaded, 'true');
    } else {
      assert.equal(select.dataset.loaded, undefined);
      assert.deepEqual(select.options.map(o=>o.textContent), ['Loading profiles…']);
    }
    if (boundary === 'HTTP 503') assert.match(panel.innerHTML, /HTTP 503/);
    else if (boundary === 'deadline') assert.match(panel.innerHTML, /timed out after 30000 ms/);
    else assert.equal(panel.innerHTML, 'Previous panel content');
    assert.deepEqual(calls.map(c=>[c.init.method,c.path]), [
      ['GET','/taxonomy/api/gap/profiles'],
      ...(['source hydration','other request loses authorization'].includes(boundary) ? [['GET','/taxonomy/api/context/current']] : [])
    ], 'No assessment, fallback or automatic metadata retry was sent');
  });
}

test('the import selector publishes global capabilities after initial workspace and source hydration', async () => {
  const response = deferred(), requests = [];
  const app = startImportProfiles((url, init) => {requests.push({url, init}); return response.promise;});
  await flush();
  assert.equal(requests.length, 1);
  app.runtime.workspaceId = 'hydrated-workspace';
  app.runtime.analysisGeneration++;
  app.window.TaxonomyContextBar = {getCurrentContext: () => ({contextId: 'hydrated', branch: 'draft', commitId: 'a'.repeat(40)})};
  app.document.dispatchEvent({type: 'taxonomy:entity-context-changed'});
  app.document.dispatchEvent({type: 'taxonomy:analysis-invalidated'});
  response.resolve(Response.json(profileFixture));
  await flush(); await flush();
  assert.deepEqual(app.select.options.map(option => option.value), ['', 'archimate'],
    'The real import UI must retain its available formats during initial source selection');
  assert.equal(app.select.options[1].textContent, 'ArchiMate (xml)');
  assert.equal(requests[0].url, '/taxonomy/api/import/profiles');
  assert.equal(new Headers(requests[0].init.headers).has('X-Taxonomy-Workspace-Id'), false);
  assert.equal(requests[0].init.signal.aborted, false);
  assert.equal(app.timers.size, 0);
});

for (const boundary of ['authentication failure', 'page exit']) {
  test(`the import selector does not publish capabilities after ${boundary}`, async () => {
    const response = deferred(), requests = [];
    const app = startImportProfiles((url, init) => {
      if (url.endsWith('/api/account/me')) return Promise.resolve(Response.json({}, {status: 401}));
      requests.push({url, init});
      return response.promise;
    });
    await flush();
    if (boundary === 'page exit') app.window.dispatchEvent({type: 'pagehide'});
    else await assert.rejects(app.window.TaxonomyApiClient.getJson('/api/account/me'), error => error.status === 401);
    response.resolve(Response.json(profileFixture));
    await flush(); await flush();
    assert.deepEqual(app.select.options.map(option => option.value), ['']);
    assert.equal(requests[0].init.signal.aborted, true);
    assert.equal(app.timers.size, 0);
  });
}

for (const operation of ['preview', 'execute']) {
  test(`import ${operation} still rejects a response from the workspace left behind`, async () => {
    const response = deferred();
    const app = boot(() => response.promise);
    const data = new FormData();
    data.set('file', new Blob(['fixture']), 'fixture.xml');
    const pending = operation === 'preview' ? app.window.ImportApi.preview('archimate', data)
      : app.window.ImportApi.execute('archimate', 'draft', data);
    const outcome = Promise.allSettled([pending]);
    await flush();
    app.runtime.workspaceId = 'workspace-b';
    app.document.dispatchEvent({type: 'taxonomy:entity-context-changed'});
    response.resolve(Response.json({success: true}));
    const result = (await outcome)[0];
    assert.equal(result.status, 'rejected');
    assert.equal(result.reason.code, 'ABORTED');
    assert.equal(app.timers.size, 0);
  });
}

function node() {
  const classes = new Set(['d-none']), handlers = new Map();
  return {innerHTML: '', textContent: '', value: '', disabled: false, style: {}, scrollIntoView() {},
    classList: {add: value => classes.add(value), remove: value => classes.delete(value), contains: value => classes.has(value), toggle: (value, present) => present ? classes.add(value) : classes.delete(value)},
    addEventListener: (name, callback) => handlers.set(name, callback), handlers};
}

test('the actual analysis error handler cannot replace the next context panel with an obsolete failure', async () => {
  const requests = [], nodes = new Map([['gapAnalysisContent', node()], ['gapAnalysisPanel', node()]]);
  const app = boot(url => {
    if (profileMetadata(url)) return Response.json(assessmentProfiles);
    const pending = deferred(); requests.push(pending); return pending.promise;
  }, {nodes});
  prepareSelectedAnalysis(app);
  app.window._taxonomyCurrentScores = {BP: 80};
  app.load('core/taxonomy-analysis.js');
  app.window.TaxonomyAnalysis.runGapAnalysis();
  await flush();
  assert.equal(requests.length, 1, 'The first scoped assessment must be admitted before changing workspace');
  app.runtime.workspaceId = 'workspace-b';
  app.window.TaxonomyAnalysis.runGapAnalysis();
  await flush();
  assert.equal(requests.length, 2);
  const loading = nodes.get('gapAnalysisContent').innerHTML;
  requests[0].reject(new Error('obsolete analysis failure'));
  await flush(); await flush();
  assert.equal(nodes.get('gapAnalysisContent').innerHTML, loading);
  requests[1].reject(new Error('current analysis failure'));
  await flush(); await flush();
  assert.notEqual(nodes.get('gapAnalysisContent').innerHTML, loading);
});

test('the actual import catch and finally handlers leave a newer upload status and spinner owned by that upload', async () => {
  const requests = [], nodes = new Map();
  for (const id of ['docImportUploadBtn', 'docImportFile', 'docImportTitle', 'docImportType', 'docImportSpinner', 'docImportStatus']) nodes.set(id, node());
  nodes.get('docImportFile').files = [new Blob(['fixture'])];
  const app = boot(() => {const pending = deferred(); requests.push(pending); return pending.promise;}, {nodes});
  app.load('shared/taxonomy-document-import.js');
  const click = nodes.get('docImportUploadBtn').handlers.get('click');
  const first = click();
  app.runtime.workspaceId = 'workspace-b';
  const second = click();
  const loading = nodes.get('docImportStatus').innerHTML;
  requests[0].reject(new Error('obsolete import failure'));
  await first;
  assert.equal(nodes.get('docImportStatus').innerHTML, loading);
  assert.equal(nodes.get('docImportUploadBtn').disabled, true);
  assert.equal(nodes.get('docImportSpinner').classList.contains('d-none'), false);
  requests[1].reject(new Error('current import failure'));
  await second;
  assert.notEqual(nodes.get('docImportStatus').innerHTML, loading);
  assert.equal(nodes.get('docImportUploadBtn').disabled, false);
  assert.equal(nodes.get('docImportSpinner').classList.contains('d-none'), true);
});


test('switching import method while an upload is pending discards the old review and releases the controls', async () => {
  const pending = deferred();
  const nodes = new Map();
  for (const id of ['docImportUploadBtn', 'docImportFile', 'docImportTitle', 'docImportType',
    'docImportSpinner', 'docImportStatus', 'docCandidateReviewPanel']) nodes.set(id, node());
  nodes.get('docImportFile').files = [new Blob(['fixture'])];
  const app = boot(() => pending.promise, {nodes});
  const mode = node();
  app.document.querySelectorAll = selector => selector === 'input[name="importMode"]' ? [mode] : [];
  app.load('shared/taxonomy-document-import.js');
  const button = nodes.get('docImportUploadBtn');
  const uploading = button.handlers.get('click')();
  assert.equal(button.disabled, true);
  mode.handlers.get('change')();
  assert.equal(button.disabled, false);
  assert.equal(nodes.get('docImportSpinner').classList.contains('d-none'), true);
  pending.resolve(Response.json({candidates: [], totalCandidates: 0, totalPages: 1}));
  await uploading;
  assert.equal(nodes.get('docCandidateReviewPanel').hidden, true);
  assert.equal(nodes.get('docImportStatus').textContent, '');
});

const actualClients = {
  Import: app => app.window.ImportApi.uploadDocument(new FormData()),
  Analysis: app => app.window.AnalysisApi.analyzeGap({scores: {}}, selectedAnalysisSource(app)),
  Export: app => app.window.ExportApi.scoreExport({scores: {}}),
  Copilot: app => app.window.TaxonomyCopilotApi.start(1, 2, {}),
  Workbench: app => app.window.ArchitectureWorkbenchApi.load(1, 'snapshot-1'),
  Templates: app => app.window.TaxonomyDocumentTemplatesApi.list('/api/document-templates')
};
function loadAdditionalClients(app) {
  for (const source of ['api/export-api.js', 'api/copilot-api.js', 'api/architecture-workbench-api.js', 'api/document-templates-api.js', 'shared/architecture-workflow.js']) app.load(source);
}
for (const [name, execute] of Object.entries(actualClients)) {
  for (const status of [401, 403]) test(`${name} actual client shares authentication ${status} without retrying writes`, async () => {
    const calls = [];
    const app = boot(async (url, init) => {calls.push({url, init}); return Response.json({detail: 'denied'}, {status});});
    loadAdditionalClients(app);
    await assert.rejects(execute(app), error => error.status === status && error.requestId === 'feature-request-id');
    assert.equal(calls.length, 1);
    assert.equal(app.events.filter(event => event.type === 'taxonomy-api-auth-failure').length, 1);
  });
  test(`${name} actual client rejects JSON delivered after same-workspace navigation`, async () => {
    const body = deferred(), entered = deferred();
    const response = Response.json({old: true});
    response.json = () => {entered.resolve(); return body.promise;};
    const app = boot(async () => response); loadAdditionalClients(app);
    const request = execute(app);
    const rejected = assert.rejects(request, error => error.code === 'ABORTED');
    await entered.promise;
    app.runtime.analysisGeneration++;
    body.resolve({old: true});
    await rejected;
  });
}
test('the named binary export retains bytes and blocks a download body after navigation', async () => {
  const body = deferred(), entered = deferred();
  const response = new Response('binary', {headers: {'Content-Type': 'application/pdf'}});
  response.blob = () => {entered.resolve(); return body.promise;};
  const calls = [];
  const app = boot(async (url, init) => {calls.push({url, init}); return response;}); loadAdditionalClients(app);
  const result = await app.window.ExportApi.diagramResponse('/api/diagram/pdf', '{"elements":[]}');
  assert.equal(result.headers.get('Content-Type'), 'application/pdf');
  const download = result.blob(); const rejected = assert.rejects(download, error => error.code === 'ABORTED');
  await entered.promise; app.runtime.workspaceId = 'workspace-b'; body.resolve(new Blob(['bytes'])); await rejected;
  assert.match(calls[0].url, /\/taxonomy\/api\/diagram\/current\/pdf/);
  assert.equal(calls[0].init.body, '{"elements":[]}');
});
test('an admitted central job still polls its repository after switching between equally named branches', async () => {
  const calls = [];
  const job = {id:'job-central-a', projectId:41, status:'RUNNING', workspaceId:null, repositoryId:'central-a', branch:'review'};
  const app = boot(async (url, init) => {
    calls.push({url, init});
    return Response.json({...job, status:'COMPLETED'});
  }, {portfolio:true});
  app.window.TaxonomyArchitectureWorkflow = {getScope:()=>({repositoryId:'central-b',workspaceId:'',branch:'review'})};
  app.window.taxonomyPortfolioRegisterJob('/taxonomy/api/projects/41/analysis-jobs/job-central-a', job);
  const timer = [...app.timers.values()].find(t => t.delay === 1500);
  assert.ok(timer);
  await timer.callback();
  assert.equal(calls.length, 1);
  const selected = new URL(calls[0].url, app.window.location.href);
  assert.equal(selected.searchParams.get('repositoryId'), 'central-a');
  assert.equal(selected.searchParams.get('branch'), 'review');
  assert.equal(selected.searchParams.get('workspaceId'), '');
  assert.equal(new Headers(calls[0].init.headers).get('X-Taxonomy-Workspace-Id'), '');
});

test('named durable job reads retain their original workspace pin after tab switching', async () => {
  const calls = [];
  const app = boot(async (url, init) => {calls.push({url, init}); return Response.json({id: 'job-1'});});
  app.runtime.workspaceId = 'workspace-b';
  await app.window.TaxonomyPortfolioApi.getAnalysisJob(1, 'job-1', {contextSensitive: false, pinnedWorkspaceId: 'workspace-a'});
  assert.equal(new Headers(calls[0].init.headers).get('X-Taxonomy-Workspace-Id'), 'workspace-a');
  assert.equal(new URL(calls[0].url, app.window.location.href).searchParams.get('workspaceId'), 'workspace-a');
});

for (const beforeCanonical of [false, true]) test(`real admission factories preserve one request and one job poll when canonical loads ${beforeCanonical ? 'after' : 'before'} legacy adapters`, async () => {
  const calls = [];
  const app = boot(async (url, init) => {
    calls.push({url, init});
    if (String(url).includes('/analysis-jobs') || String(url).includes('/analyses')) return Response.json(
      {id: 'job-order', projectId: 1, workspaceId: 'workspace-a', status: 'PENDING', items: []},
      {status: 202, headers: {Location: '/taxonomy/api/projects/1/analysis-jobs/job-order'}});
    return Response.json({totalGaps: 0});
  }, {analysis: true, portfolio: true, beforeCanonical});
  await app.window.AnalysisApi.analyzeGap({scores: {}}, selectedAnalysisSource(app));
  assert.equal(calls.length, 1);
  assert.equal(app.events.filter(event => event.type === 'taxonomy:analysis-running-changed').length, 2);
  await app.window.TaxonomyPortfolioApi.analyzeRequirementJob(1, 2, {});
  assert.equal(calls.length, 2);
  assert.equal(JSON.parse(app.stored.get('taxonomy.portfolio.analysisJobs.v2')).length, 1);
  assert.equal(app.timers.size, 1);
});
for (const workspace of ['retained-workspace', '']) test(`ordinary named Portfolio and Copilot calls retain workflow source ${workspace || 'central'} over the active tab`, async () => {
  const calls = [];
  const app = boot(async (url, init) => {calls.push({url, init}); return Response.json({id: 1});});
  app.window.location.search = '?repositoryId=repository-source&branch=source%2Freview&workspaceId=' + workspace;
  app.load('shared/architecture-workflow.js'); app.load('api/copilot-api.js');
  await app.window.TaxonomyPortfolioApi.getProject(1);
  await app.window.TaxonomyCopilotApi.latest(1, 2);
  for (const call of calls) {
    const target = new URL(call.url, app.window.location.href);
    assert.equal(target.searchParams.get('repositoryId'), 'repository-source');
    assert.equal(target.searchParams.get('branch'), 'source/review');
    assert.equal(target.searchParams.get('workspaceId'), workspace);
    assert.equal(new Headers(call.init.headers).get('X-Taxonomy-Workspace-Id'), workspace);
  }
});
test('named durable job pin outranks a different live workflow source', async () => {
  let call;
  const app = boot(async (url, init) => {call = {url, init}; return Response.json({id: 'job'});});
  app.window.location.search = '?workspaceId=live-source'; app.load('shared/architecture-workflow.js');
  await app.window.TaxonomyPortfolioApi.getAnalysisJob(1, 'job', {contextSensitive: false, pinnedWorkspaceId: 'retained-source'});
  assert.equal(new URL(call.url, app.window.location.href).searchParams.get('workspaceId'), 'retained-source');
  assert.equal(new Headers(call.init.headers).get('X-Taxonomy-Workspace-Id'), 'retained-source');
});
test('pattern analysis UI retains the scores-required path without starting transport', () => {
  const nodes = new Map([['patternDetectionContent', node()]]);
  const app = boot(() => {throw new Error('No request expected');}, {nodes}); app.load('core/taxonomy-analysis.js');
  app.window.TaxonomyAnalysis.runPatternDetection();
  assert.match(nodes.get('patternDetectionContent').innerHTML, /analyze.scores.required/);
});

test('actual Portfolio success, error and finally handlers retain the newer project ownership', async () => {
  const requests = [], nodes = new Map();
  for (const id of ['portfolioBusy', 'portfolioInfo', 'portfolioError', 'portfolioStatus', 'portfolioAlert']) nodes.set(id, node());
  const app = boot(() => {const pending = deferred(); requests.push(pending); return pending.promise;}, {nodes});
  const source = sources.get('portfolio/taxonomy-portfolio.js');
  vm.runInContext(source.replace(/\}\)\(\);\s*$/, 'window.featureFixture = {state, onRequirementAction};})();'), app.context);
  const {state, onRequirementAction} = app.window.featureFixture;
  const target = {closest: selector => selector === '.requirement-confirm' ? {dataset: {requirementId: '2'}} : null};
  state.selectedProjectId = 1; const first = onRequirementAction({target});
  state.selectedProjectId = 2; const second = onRequirementAction({target});
  requests[0].resolve(Response.json({id: 2})); await flush(); await flush();
  assert.equal(requests.length, 2, 'obsolete success cannot refresh the newly selected project');
  assert.equal(nodes.get('portfolioInfo').textContent, '');
  assert.equal(nodes.get('portfolioBusy').classList.contains('d-none'), false);
  await first;
  requests[1].reject(new Error('current project error')); await second;
  assert.match(nodes.get('portfolioError').textContent, /Network request failed/);
  assert.equal(nodes.get('portfolioBusy').classList.contains('d-none'), true);
});
test('actual analysis success from an earlier same-context operation cannot replace the newer loading panel', async () => {
  const requests = [], nodes = new Map([['gapAnalysisContent', node()], ['gapAnalysisPanel', node()]]);
  const app = boot(url => {
    if (profileMetadata(url)) return Response.json(assessmentProfiles);
    const pending = deferred(); requests.push(pending); return pending.promise;
  }, {nodes});
  prepareSelectedAnalysis(app);
  app.window._taxonomyCurrentScores = {BP: 80}; app.load('core/taxonomy-analysis.js');
  app.window.TaxonomyAnalysis.runGapAnalysis();
  await flush();
  assert.equal(requests.length, 1);
  app.window.TaxonomyAnalysis.runGapAnalysis();
  await flush();
  assert.equal(requests.length, 2, 'Both scoped operations must reach transport before the obsolete success');
  const loading = nodes.get('gapAnalysisContent').innerHTML;
  requests[0].resolve(Response.json({totalGaps: 0, totalAnchors: 1, gaps: []})); await flush(); await flush();
  assert.equal(nodes.get('gapAnalysisContent').innerHTML, loading);
  requests[1].reject(new Error('current failure')); await flush(); await flush();
  assert.notEqual(nodes.get('gapAnalysisContent').innerHTML, loading);
});
test('actual import success from an earlier upload cannot release the newer same-context upload controls', async () => {
  const requests = [], nodes = new Map();
  for (const id of ['docImportUploadBtn', 'docImportFile', 'docImportTitle', 'docImportType', 'docImportSpinner', 'docImportStatus']) nodes.set(id, node());
  nodes.get('docImportFile').files = [new Blob(['fixture'])];
  const app = boot(() => {const pending = deferred(); requests.push(pending); return pending.promise;}, {nodes});
  app.load('shared/taxonomy-document-import.js'); const click = nodes.get('docImportUploadBtn').handlers.get('click');
  const first = click(), second = click(), loading = nodes.get('docImportStatus').innerHTML;
  requests[0].resolve(Response.json({totalCandidates: 1, totalPages: 1})); await first;
  assert.equal(nodes.get('docImportStatus').innerHTML, loading);
  assert.equal(nodes.get('docImportUploadBtn').disabled, true);
  assert.equal(nodes.get('docImportSpinner').classList.contains('d-none'), false);
  requests[1].reject(new Error('current upload failed')); await second;
  assert.equal(nodes.get('docImportUploadBtn').disabled, false);
});

for (const beforeCanonical of [false, true]) test(`workflow source and initial status factory keeps one request when canonical loads ${beforeCanonical ? 'after' : 'before'} it`, async () => {
  const calls = [];
  const app = boot(async (url, init) => {calls.push({url, init}); return Response.json({id: 1});}, {
    beforeCanonical, workflow: true, search: '?workspaceId=retained-page&repositoryId=repo-page&branch=retained-branch'});
  app.runtime.workspaceId = null;
  await app.window.TaxonomyPortfolioApi.getProject(1);
  await app.window.TaxonomyApiClient.getJson('/api/context/current', {workspaceScoped: false, contextSensitive: false});
  assert.equal(calls.length, 2);
  const source = new URL(calls[0].url, app.window.location.href);
  assert.equal(source.searchParams.get('repositoryId'), 'repo-page');
  assert.equal(source.searchParams.get('branch'), 'retained-branch');
  assert.equal(new Headers(calls[0].init.headers).get('X-Taxonomy-Workspace-Id'), 'retained-page');
  assert.equal(new Headers(calls[1].init.headers).get('X-Taxonomy-Workspace-Id'), 'retained-page');
});

test('actual scoring leaf catch cannot release a newer request button or show its obsolete error', async () => {
  const calls = [], statuses = [];
  const app = boot(() => {const pending = deferred(); calls.push(pending); return pending.promise;});
  app.window.TaxonomyState = {storedBusinessText: 'fixture', currentScores: {BP: 80}};
  app.window.TaxonomyBrowse = {showStatus: (...args) => statuses.push(args)};
  scoringModules.forEach(app.load);
  const button = node(); button.textContent = 'Explain';
  button.setAttribute = function (key, value) { this[key] = value; };
  button.removeAttribute = function (key) { delete this[key]; };
  app.window.TaxonomyScoring.requestLeafJustification('BP', button);
  app.runtime.workspaceId = 'workspace-b';
  app.window.TaxonomyScoring.requestLeafJustification('BP', button);
  calls[0].reject(new Error('obsolete leaf error')); await flush(); await flush();
  assert.equal(button.disabled, true);
  assert.equal(button.textContent, 'scoring.generating');
  assert.equal(statuses.length, 0);
  calls[1].reject(new Error('current leaf error')); await flush(); await flush();
  assert.equal(button.disabled, false);
  assert.equal(statuses.length, 1);
});

test('actual hypothesis acceptance retains a conflict as already existing and never paints accepted success', async () => {
  const calls = [], statuses = [], row = node(), actions = {innerHTML: ''};
  row.querySelector = () => actions;
  const app = boot(async (url, init) => {calls.push({url, init}); return Response.json({detail: 'already exists'}, {status: 409});}, {nodes: new Map([['suggested-row-0', row]])});
  app.window.TaxonomyState = {}; app.window.TaxonomyBrowse = {showStatus: (...args) => statuses.push(args)};
  app.window._currentProvisionalRelations = [{sourceCode: 'BP', targetCode: 'CP', relationType: 'SUPPORTS'}];
  app.load('api/proposals-api.js');
  scoringModules.forEach(app.load);
  app.window._acceptHypothesis(0); await flush(); await flush();
  assert.equal(calls.length, 1);
  assert.match(actions.innerHTML, /already.exists/);
  assert.equal(row.classList.contains('table-success'), false);
  assert.deepEqual(statuses.map(value => value[0]), ['info']);
});

for (const status of [200, 202, 412]) test(`actual legacy hypothesis acceptance handles review HTTP ${status} truthfully without retry`, async () => {
  const calls = [], statuses = [], row = node(), actions = {innerHTML: '', textContent: ''}; row.querySelector = () => actions;
  const app = boot(async (url, init) => {
    calls.push({url, init});
    return String(url).includes('/from-hypothesis') ? Response.json({id: 'proposal-1'}, {status: 201})
      : Response.json({publication: status === 202 ? 'PENDING' : 'COMPLETE'}, {status});
  }, {nodes: new Map([['suggested-row-0', row]])});
  app.window.TaxonomyState = {}; app.window.TaxonomyBrowse = {showStatus: (...args) => statuses.push(args)};
  app.window._currentProvisionalRelations = [{sourceCode: 'BP', targetCode: 'CP', relationType: 'SUPPORTS'}];
  app.load('api/proposals-api.js');
  scoringModules.forEach(app.load);
  await app.window._acceptHypothesis(0);
  assert.equal(calls.length, 2);
  assert.equal(row.classList.contains('table-success'), status === 200);
  assert.deepEqual(statuses.map(value => value[0]), [status === 200 ? 'success' : status === 202 ? 'warning' : 'danger']);
  if (status === 202) assert.match(actions.textContent, /requires recovery/);
});

test('actual mutable Copilot reads preserve no-store and JSON response negotiation', async () => {
  const calls = [];
  const app = boot(async (url, init) => {calls.push({url, init}); return Response.json({status:'RUNNING'});});
  app.load('api/copilot-api.js');
  await app.window.TaxonomyCopilotApi.latest(1, 2);
  await app.window.TaxonomyCopilotApi.get(1, 'operation-1');
  assert.equal(calls.length, 2);
  for (const call of calls) {
    assert.equal(call.init.cache, 'no-store');
    assert.equal(new Headers(call.init.headers).get('Accept'), 'application/json');
    assert.equal(new Headers(call.init.headers).get('X-Request-ID'), 'feature-request-id');
  }
});


test('main analysis preserves its server-owned operation deadline beyond the generic 30-second request budget',async()=>{
  const response=deferred();let request;
  const app=boot(async(url,init)=>{request={url,init};return response.promise;});
  let failure;
  const operation=app.window.AnalysisApi.main({businessText:'controlled-long-operation'})
    .then(result=>result.json()).catch(error=>{failure=error;});
  await flush();
  for(const timer of [...app.timers.values()].filter(timer=>timer.delay===30_000))timer.callback();
  await flush();
  assert.equal(request.init.signal.aborted,false,'The generic read timeout must not cancel an admitted long analysis');
  response.resolve(Response.json({status:'SUCCESS'}));await operation;
  assert.equal(failure,undefined);assert.equal(app.timers.size,0);
});

test('a caller-owned deadline still cancels main analysis explicitly',async()=>{
  let request;
  const app=boot(async(url,init)=>{request={url,init};return new Promise(()=>{});});
  const operation=app.window.AnalysisApi.main({businessText:'controlled-long-operation'},{timeoutMillis:15});
  const rejected=assert.rejects(operation,error=>error.code==='TIMEOUT');await flush();
  const deadline=[...app.timers.values()].find(timer=>timer.delay===15);
  assert.ok(deadline,'The explicit caller deadline must remain active');deadline.callback();await rejected;
  assert.equal(request.init.signal.aborted,true);assert.equal(app.timers.size,0);
});

test('long main analysis still rejects a body from a departed workspace',async()=>{
  const response=deferred();const app=boot(async()=>response.promise);
  const operation=app.window.AnalysisApi.main({businessText:'controlled-long-operation'}).then(result=>result.json());
  const rejected=assert.rejects(operation,error=>error.code==='ABORTED');await flush();
  app.runtime.workspaceId='workspace-b';response.resolve(Response.json({status:'SUCCESS'}));await rejected;
  assert.equal(app.timers.size,0);
});


for(const status of [401,403])test(`long main analysis retains shared authentication rejection ${status}`,async()=>{
  const app=boot(async()=>Response.json({detail:'Access expired'},{status}));
  await assert.rejects(app.window.AnalysisApi.main({businessText:'controlled-long-operation'}),error=>error.status===status);
  assert.equal(app.events.filter(event=>event.type==='taxonomy-api-auth-failure').length,1);
  assert.equal(app.timers.size,0);
});

test('child observation consumes only a matching terminal native response and never repeats the command', async () => {
  const id = '10000000-0000-0000-0000-000000000001', commit = 'a'.repeat(40), calls = [];
  const headers = {'X-Analysis-Operation-Id':id, 'X-Analysis-Source-Commit':commit, 'Retry-After':'1'};
  const app = boot(async (url, init) => {
    calls.push({url, init});
    return calls.length === 1
      ? Response.json({operationId:id, sourceCommit:commit, state:'RUNNING', sequence:1}, {status:202,headers})
      : Response.json({nodeCode:'CP', justification:'Retained reason'}, {headers});
  });
  let cancel, cleanup = 0;
  const result = app.window.AnalysisApi.justifyLeaf({nodeCode:'CP',businessText:'controlled'}, {
    onPending:fn => {cancel = fn; return () => cleanup++;},
  }).then(response => response.json());
  await flush(); await flush();
  assert.equal(typeof cancel, 'function');
  const delay = [...app.timers].find(([,timer]) => timer.delay === 1000);
  assert.ok(delay); app.timers.delete(delay[0]); delay[1].callback();
  assert.deepEqual(await result, {nodeCode:'CP', justification:'Retained reason'});
  assert.deepEqual(calls.map(call => call.init.method), ['POST','GET']);
  assert.match(calls[1].url, new RegExp('/api/analysis-adapters/'+id));
  assert.equal(cleanup,1);
});

test('child operation refuses regressed observations and never follows an untrusted location', async () => {
  const id = '10000000-0000-0000-0000-000000000002', commit = 'c'.repeat(40), calls = [];
  const app = boot(async (url, init) => {
    calls.push({url,init});
    return Response.json({operationId:id,sourceCommit:commit,state:'RUNNING',sequence:calls.length === 1 ? 3 : 2},
      {status:202,headers:{'X-Analysis-Operation-Id':id,'X-Analysis-Source-Commit':commit,
        'Retry-After':'1','Content-Location':'https://other.invalid/private'}});
  });
  const result = app.window.AnalysisApi.analyzeNode({parentCode:'CP',businessText:'controlled'});
  const rejected = assert.rejects(result,/Invalid analysis observation/);
  await flush(); await flush();
  const delay = [...app.timers].find(([,timer]) => timer.delay === 1000);
  assert.ok(delay); app.timers.delete(delay[0]); delay[1].callback();
  await rejected;
  assert.equal(calls.length,2);
  assert.match(calls[1].url, new RegExp('/api/analysis-adapters/'+id));
});

test('navigation abandons pending child observation without cancelling shared work', async () => {
  const id = '10000000-0000-0000-0000-000000000003', commit = 'b'.repeat(40), calls = [];
  const app = boot(async (url, init) => {
    calls.push({url,init});
    return Response.json({operationId:id,sourceCommit:commit,state:'RUNNING',sequence:1}, {status:202,
      headers:{'X-Analysis-Operation-Id':id,'X-Analysis-Source-Commit':commit,'Retry-After':'1'}});
  });
  let cleanup = 0;
  const result = app.window.AnalysisApi.justifyLeaf({nodeCode:'CP',businessText:'controlled'},
    {onPending:() => () => cleanup++});
  const rejected = assert.rejects(result,error => error.code === 'ABORTED');
  await flush(); await flush();
  app.runtime.workspaceId='other';
  const delay = [...app.timers].find(([,timer]) => timer.delay === 1000);
  assert.ok(delay); app.timers.delete(delay[0]); delay[1].callback();
  await rejected;
  assert.equal(calls.length,1);
  assert.equal(cleanup,1);
});

test('an expired child keeps its HTTP status and exposes its localized explanation', async () => {
  const app = boot(async () => Response.json({code:'ANALYSIS_EXPIRED'}, {status:410}));
  await assert.rejects(app.window.AnalysisApi.analyzeNode({parentCode:'CP',businessText:'controlled'}),
    error => error.status === 410 && error.responseBody.code === 'ANALYSIS_EXPIRED'
      && error.message === 'analysis.adapter.expired');
});

test('the proposal inbox waits for the selected repository and pins the initial central read', async () => {
  const admitted = deferred();
  const calls = [];
  const app = boot(async (url, init) => { calls.push([String(url), init]); return Response.json([]); });
  app.runtime.workspaceId = undefined;
  let source = {};
  app.window.TaxonomyArchitectureWorkspace = {ready: () => admitted.promise};
  app.window.TaxonomyArchitectureWorkflow = {getScope: () => source};
  app.load('api/proposals-api.js');
  const first = app.window.TaxonomyProposalsApi.list('PENDING');
  await flush();
  assert.equal(calls.length, 0);
  source = {repositoryId:'central B', workspaceId:'', branch:'review/B'};
  admitted.resolve(true);
  assert.equal((await first).status, 200);
  const url = new URL(calls[0][0], app.window.location.href);
  assert.equal(url.pathname, '/taxonomy/api/proposals/pending');
  assert.deepEqual(Object.fromEntries(url.searchParams), {repositoryId:'central B',workspaceId:'',branch:'review/B'});
  assert.equal(new Headers(calls[0][1].headers).get('X-Taxonomy-Workspace-Id'), '');
  source = {repositoryId:'central A',workspaceId:'workspace-a',branch:'review/A'};
  await app.window.TaxonomyProposalsApi.readHead();
  const head = new URL(calls[1][0], app.window.location.href);
  assert.equal(head.searchParams.get('repositoryId'), 'central A');
  assert.equal(head.searchParams.get('branch'), 'review/A');
  assert.equal(head.searchParams.get('workspaceId'), 'workspace-a');
});

test('exporting the current architecture report pins its live proposal inbox and preserves retained reports', async () => {
  const calls = [];
  const app = boot(async (url,init) => { calls.push([new URL(url,app.window.location.href),new Headers(init.headers)]); return new Response('report'); });
  app.load('api/export-api.js');
  app.window.TaxonomyArchitectureWorkspace = {ready: async () => true};
  app.window.TaxonomyArchitectureWorkflow = {getScope: () => ({repositoryId:'selected',workspaceId:'',branch:'review'})};
  await app.window.ExportApi.report('markdown',{scores:{A:80}});
  await app.window.ExportApi.report('docx',{analysisReference:{workspaceId:'retained'}},{pinnedWorkspaceId:'retained'});
  assert.deepEqual(Object.fromEntries(calls[0][0].searchParams),{repositoryId:'selected',workspaceId:'',branch:'review'});
  assert.equal(calls[0][1].get('X-Taxonomy-Workspace-Id'),'');
  assert.equal(calls[1][0].searchParams.has('repositoryId'),false);
  assert.equal(calls[1][1].get('X-Taxonomy-Workspace-Id'),'retained');
});

test('graph search waits for the selected repository and branch without blocking global catalogue reads', async () => {
  const admitted = deferred(), calls = [];
  const app = boot(async (url, init) => {
    calls.push([new URL(url, app.window.location.href), new Headers(init.headers)]);
    return Response.json([]);
  });
  app.load('api/search-api.js');
  app.runtime.workspaceId = undefined;
  app.window.TaxonomyArchitectureWorkspace = {ready: () => admitted.promise};
  app.window.TaxonomyArchitectureWorkflow = {getScope: () => ({repositoryId:'central B',workspaceId:'',branch:'review/B'})};
  const graph = app.window.TaxonomySearchApi.search('care & treatment', 'graph', 3);
  await app.window.TaxonomySearchApi.search('care', 'semantic', 2);
  assert.deepEqual(calls.map(([url]) => url.pathname), ['/taxonomy/api/search/semantic']);
  admitted.resolve(true);
  await graph;
  const [url, headers] = calls[1];
  assert.equal(url.pathname, '/taxonomy/api/search/graph');
  assert.deepEqual(Object.fromEntries(url.searchParams), {
    q:'care & treatment', maxResults:'3', repositoryId:'central B', workspaceId:'', branch:'review/B'
  });
  assert.equal(headers.get('X-Taxonomy-Workspace-Id'), '');
});

test('proposal adoption pins the exact preview target in the URL, workspace header and compare-and-set command', async () => {
  const calls = [];
  const app = boot(async (url, init) => { calls.push([new URL(url,app.window.location.href),init]); return Response.json({}); });
  app.load('api/proposals-api.js');
  const api = app.window.TaxonomyProposalsApi;
  const selection = {repositoryId:'repo A',workspaceId:'',branch:'draft/A'};
  const preview = {proposalId:17, sourceBranch:'main', sourceCommit:'a'.repeat(40), targetRepositoryId:'repo A',
    targetWorkspaceId:null,targetBranch:'draft/A',targetCommit:'b'.repeat(40),state:'AVAILABLE',writable:true};
  await api.previewAdoption(17, selection);
  app.window.TaxonomyArchitectureWorkflow = {getScope: () => ({repositoryId:'other',workspaceId:'other',branch:'draft/A'})};
  await api.adopt(preview, 'action-key');
  assert.deepEqual(calls.map(([,init])=>init.method), ['GET','POST']);
  for (const [url, init] of calls) {
    assert.equal(url.pathname,'/taxonomy/api/proposals/17/adoption');
    assert.deepEqual(Object.fromEntries(url.searchParams), selection);
    assert.equal(new Headers(init.headers).get('X-Taxonomy-Workspace-Id'),'');
  }
  const headers = new Headers(calls[1][1].headers);
  assert.equal(headers.get('If-Match'), '"' + preview.targetCommit + '"');
  assert.equal(headers.get('Idempotency-Key'),'action-key');
  assert.equal(headers.get('X-CSRF-TOKEN'),'csrf-fixture');
  assert.deepEqual(JSON.parse(calls[1][1].body), {sourceBranch:'main',sourceCommit:preview.sourceCommit,
    targetRepositoryId:'repo A',targetWorkspaceId:null,targetBranch:'draft/A'});
});

const emptyFimHead = '0'.repeat(40);
const importedFimHead = 'a'.repeat(40);
const fimScope = {repositoryId:'registry', workspaceId:'workspace-a', branch:'draft'};

function fimForm(transport) {
  const nodes = new Map();
  for (const id of ['analysisAdministrativeCatalogue','analysisAdministrativeSources','administrativeCatalogueBrowser',
    'administrativeCatalogueTree','administrativeCatalogueStatus','administrativeCatalogueReload',
    'administrativeCatalogueImport','administrativeCatalogueFile']) {
    const listeners = new Map();
    nodes.set(id, {open:false, disabled:false, files:[], options:[],
      addEventListener(type, listener) { listeners.set(type,listener); },
      dispatchEvent(event) { return listeners.get(event.type)?.(event); },
      replaceChildren() {},
      set value(value) { this.storedValue=value; if (value==='') this.files=[]; },
      get value() { return this.storedValue || ''; },
      add(option) { this.options.push(option); option.remove=()=>this.options.splice(this.options.indexOf(option),1); }
    });
  }
  const calls=[];
  const app=boot((path, init)=>{
    const request={url:new URL(path,'https://taxonomy.example'),init};
    calls.push(request);
    return transport?.(request) ?? Response.json(
      init.method==='POST' ? {importedHead:importedFimHead} :
        request.url.pathname.endsWith('/administrative-catalogues') ? {importedHead:emptyFimHead,recentImports:[]} : []);
  },{nodes,workflow:true,search:'?repositoryId=registry&workspaceId=workspace-a&branch=draft'});
  app.context.Event=Event;
  app.context.Option=class { constructor(text,value) { this.text=text; this.value=value; } };
  const file=nodes.get('administrativeCatalogueFile');
  const select=nodes.get('analysisAdministrativeCatalogue');
  for (const value of ['', 'bundled-1']) select.add(new app.context.Option(value,value));
  const submit=nodes.get('administrativeCatalogueImport');
  const browser=nodes.get('administrativeCatalogueBrowser');
  app.load('core/taxonomy-administrative-catalogue.js');
  return {app,calls,file,select,browser,
    selectFile() { const input=new Blob(['{"items":[]}'],{type:'application/json'}); file.files=[input];file.dispatchEvent({type:'change'}); return input; },
    submit:()=>submit.dispatchEvent({type:'click'}),
    change:scope=>app.window.TaxonomyArchitectureWorkflow.replaceScope(scope)};
}

test('an unchanged administrative selection retains its file and submits the exact displayed source and head',async()=>{
  const form=fimForm(), input=form.selectFile();
  form.change({...fimScope});
  form.app.document.dispatchEvent({type:'taxonomy:repository-context-changed',detail:{selectionChanged:false}});
  await form.submit();
  assert.deepEqual(form.calls.map(c=>c.init.method||'GET'),['GET','POST']);
  for(const {url,init} of form.calls) {
    for (const [key,value] of Object.entries(fimScope)) assert.equal(url.searchParams.get(key),value);
    assert.equal(url.searchParams.get('workspaceScopeKey'),fimScope.workspaceId);
    assert.equal(init.headers.get('X-Taxonomy-Workspace-Id'),fimScope.workspaceId);
  }
  assert.equal(form.calls[1].url.searchParams.get('expectedHead'),emptyFimHead);
  assert.equal(form.calls[1].init.body,input);
  assert.equal(form.select.value,importedFimHead);
  assert.deepEqual(form.file.files,[]);
});

test('EIRA XML uses its private workspace import transport and rejects mismatched sizes locally', async () => {
  const form = fimForm();
  const chooseXml = size => {
    const xml = new Blob([new Uint8Array(size)], {type:'application/xml'});
    form.file.files = [xml];
    form.file.dispatchEvent({type:'change'});
    return xml;
  };
  chooseXml(16);
  await form.submit();
  assert.equal(form.calls.length, 0);
  const xml = chooseXml(4983651);
  await form.submit();
  const request = form.calls.at(-1);
  assert.ok(request.url.pathname.endsWith('/eira/administrative-catalogues'));
  assert.equal(request.init.headers.get('Content-Type'), 'application/xml');
  assert.equal(request.init.body, xml);
  assert.equal(request.url.searchParams.get('expectedHead'), emptyFimHead);
  assert.equal(request.init.headers.get('X-Taxonomy-Workspace-Id'), fimScope.workspaceId);
});

for (const [dimension,newValue] of Object.entries({repositoryId:'other-registry',workspaceId:'workspace-b',branch:'other-draft'}))
  test('FIM file must be reselected after changing '+dimension+' even when both heads are empty',async()=>{
    const form=fimForm();
    form.selectFile();
    form.change({...fimScope,[dimension]:newValue});
    assert.deepEqual(form.file.files,[]);
    await form.submit();
    assert.equal(form.calls.length,0);
    const current=form.selectFile();
    await form.submit();
    const command=form.calls.find(c=>c.init.method==='POST');
    assert.equal(command.url.searchParams.get(dimension),newValue);
    assert.equal(command.url.searchParams.get('expectedHead'),emptyFimHead);
    assert.equal(command.init.body,current);
  });

test('switching scope cancels the FIM action while waiting for workspace readiness',async()=>{
  const form=fimForm(), readiness=deferred();
  form.app.window.TaxonomyArchitectureWorkspace={ready:()=>readiness.promise};
  form.selectFile();
  let settled=false;
  const action=form.submit().then(()=>{settled=true;});
  form.change({...fimScope,workspaceId:'workspace-b'});
  await flush();
  assert.equal(settled,true);
  form.change(fimScope);
  readiness.resolve(true);
  await action;
  assert.equal(form.calls.length,0);
  assert.deepEqual(form.file.files,[]);
});

for (const phase of ['head','file','history'])
  test('effective source change aborts the pending FIM '+phase+' request and discards late results',async()=>{
    const response=deferred();
    let pending;
    const form=fimForm(request=>{
      if (!pending && (phase==='head' || (phase==='file' && request.init.method==='POST')
          || (phase==='history' && request.url.pathname.endsWith('/bundled-1')))) {
        pending=request; return response.promise;
      }
    });
    form.selectFile();
    let operation;
    if(phase==='history') {
      form.browser.open=true; form.browser.dispatchEvent({type:'toggle'}); await flush(); form.browser.open=false;
    } else operation=form.submit();
    await flush();
    assert.ok(pending);
    assert.equal(pending.init.signal.aborted,false);
    form.change({...fimScope,branch:'selected-later'});
    assert.equal(pending.init.signal.aborted,true);
    assert.deepEqual(form.file.files,[]);
    response.resolve(Response.json(phase==='history'?[]:{importedHead:importedFimHead}));
    await operation;
    await flush();
    assert.equal(form.select.value,'');
    assert.equal(form.calls.some(c=>c.url.searchParams.get('branch')!=='draft'),false);
    if(phase==='head') assert.equal(form.calls.some(c=>c.init.method==='POST'),false);
  });

test('historical administrative sources keep their selected edition on same-scope refresh',async()=>{
  const older='b'.repeat(40);
  const form=fimForm(({url})=>url.pathname.endsWith('/administrative-catalogues') ?
    Response.json({importedHead:importedFimHead,recentImports:[importedFimHead,older]}) : Response.json([]));
  form.browser.open=true;
  form.browser.dispatchEvent({type:'toggle'});
  await flush();
  assert.deepEqual(form.select.options.map(o=>o.value),['','bundled-1',importedFimHead,older]);
  form.select.value=older;
  form.select.dispatchEvent({type:'change'});
  await flush();
  form.app.document.dispatchEvent({type:'taxonomy:repository-context-changed',detail:{selectionChanged:false}});
  assert.equal(form.select.value,older);
  const historyRead=form.calls.at(-1);
  assert.ok(historyRead.url.pathname.endsWith('/'+older));
  assert.equal(historyRead.url.searchParams.get('branch'),fimScope.branch);
  assert.equal(historyRead.init.headers.get('X-Taxonomy-Workspace-Id'),fimScope.workspaceId);
});

test('the analysis API rejects a stale file pin before sending and never reconstructs it from the current source',async()=>{
  const form=fimForm(), api=form.app.window.AnalysisApi;
  const original=api.captureAdministrativeScope();
  const gate=deferred();
  form.app.window.TaxonomyArchitectureWorkspace={ready:()=>gate.promise};
  const command=api.importAdministrativeFim(emptyFimHead,new Blob(['{}']),original);
  form.change({...fimScope,repositoryId:'other'});
  gate.resolve(true);
  await assert.rejects(command, error=>error.code==='ABORTED');
  assert.deepEqual(form.calls,[]);
});
