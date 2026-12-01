import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import test from 'node:test';
import vm from 'node:vm';

const root = new URL('../../taxonomy-app/src/main/resources/static/js/', import.meta.url);
const clientSource = await readFile(new URL('api/taxonomy-api-client.js', root), 'utf8');
const workflowSource = await readFile(new URL('shared/architecture-workflow.js', root), 'utf8');
const progressSource = await readFile(new URL('portfolio/requirement-copilot-progress.js', root), 'utf8')
  .catch(error => {if (error.code === 'ENOENT') return ''; throw error;});
const flush = () => new Promise(resolve => setImmediate(resolve));

function operation(overrides = {}) {
  return {operationId: 'copilot-a', projectId: 41, requirementId: 7, status: 'RUNNING',
    verificationPasses: 1, completedPasses: 0,
    jobs: [{id: 'job-a', projectId: 41, status: 'RUNNING', repositoryId: 'repo-a', workspaceId: 'ws-a', branch: 'draft',
      items: [{id: 71, requirementId: 7, requirementVersionId: 3, attempt: 1, status: 'RUNNING', snapshotId: null}]}],
    ...overrides};
}

function observation(overrides = {}) {
  return {operationId: 'run-a', status: 'RUNNING', phase: 'LLM_REQUEST', node: 'CR-1038', sequence: 141,
    startedAt: 1000, lastActivityAt: 12000, serverTime: 13000, elapsedMillis: 12000,
    provenance: {projectId: 41, requirementId: 7, requirementVersionId: 3, snapshotId: 'reserved-snapshot',
      analysisSessionId: 'portfolio:reserved-snapshot', portfolioJobId: 'job-a', portfolioItemId: 71, portfolioAttempt: 1},
    nodeProgress: {total: 2572, assessed: 103, excluded: 782, open: 1687,
      taxonomies: [{root: 'CR', nameEn: 'Core Services', nameDe: 'Kerndienste', total: 151,
        assessed: 13, excluded: 30, open: 108, positive: 7, allocatedPercent: 0, rootPercent: 95}]},
    calls: [{id: 41, node: 'CR', status: 'COMPLETED'}, {id: 42, node: 'CR-1038', status: 'STARTED'}],
    omittedCalls: 40, relationProgress: null, ...overrides};
}

function fixture({scope} = {}) {
  const requests = [], timers = new Map(), events = new Map(), windowEvents = new Map();
  let nextTimer = 0;
  function element() {
    return {textContent: '', children: [], className: '', attributes: {}, isConnected: true,
      appendChild(child) {this.children.push(child); return child;},
      replaceChildren(...children) {this.children = children; this.textContent = '';},
      setAttribute(name, value) {this.attributes[name] = String(value);},
      removeAttribute(name) {delete this.attributes[name];}};
  }
  const surface = element();
  const document = {
    currentScript: {dataset: {authenticatedSurfaces: 'false'}},
    createElement: element, querySelector: () => null, querySelectorAll: () => [],
    addEventListener(name, fn) {if (!events.has(name)) events.set(name, []); events.get(name).push(fn);},
    dispatchEvent(event) {for (const fn of events.get(event.type) || []) fn(event);}
  };
  const runtime = {workspaceId: 'ws-a', analysisGeneration: 0};
  const window = {
    location: {href: 'https://taxonomy.example/taxonomy/projects/41/requirements/7', origin: 'https://taxonomy.example', search: ''},
    __TaxonomyAnalysisSessionContext: {runtime},
    TaxonomyI18n: {resolveUrl: url => url.startsWith('/api/') ? '/taxonomy' + url : url,
      getBasePath: () => '/taxonomy'},
    fetch(url, init) {return new Promise((resolve, reject) => requests.push({url, init, resolve, reject}));},
    addEventListener(name, fn) {if (!windowEvents.has(name)) windowEvents.set(name, []); windowEvents.get(name).push(fn);},
    setTimeout(fn, delay) {timers.set(++nextTimer, {fn, delay}); return nextTimer;},
    clearTimeout(id) {timers.delete(id);}
  };
  const sandbox = vm.createContext({window, document, URL, URLSearchParams, Request, Response, Headers,
    AbortController, DOMException, Date, console, queueMicrotask,
    CustomEvent: class {constructor(type, options = {}) {this.type = type; this.detail = options.detail;}},
    setTimeout: window.setTimeout, clearTimeout: window.clearTimeout});
  vm.runInContext(clientSource, sandbox, {filename: 'taxonomy-api-client.js'});
  vm.runInContext(workflowSource, sandbox, {filename: 'architecture-workflow.js'});
  if (scope) window.TaxonomyArchitectureWorkflow.setScope(scope);
  vm.runInContext(progressSource, sandbox, {filename: 'requirement-copilot-progress.js'});
  assert.ok(window.TaxonomyCopilotProgress, 'The requirement view needs its actual detailed progress module');
  const text = node => [node.textContent, ...node.children.map(text)].filter(Boolean).join('\n');
  return {window, document, runtime, surface, requests, timers,
    update(value = operation(), locale = 'en') {window.TaxonomyCopilotProgress.update({operation: value, element: surface, locale});},
    text() {return text(surface);},
    async respond(body, index = requests.length - 1, status = 200) {
      requests[index].resolve(Response.json(body, {status})); await flush(); await flush();
    },
    async tick() {
      const [id, timer] = [...timers.entries()].sort((a, b) => a[1].delay - b[1].delay)[0] || [];
      assert.ok(timer, 'An active passive observation must schedule its next bounded read');
      timers.delete(id); timer.fn(); await flush(); return timer.delay;
    },
    leave() {for (const fn of windowEvents.get('pagehide') || []) fn({type: 'pagehide'});}
  };
}

test('reads the authorized scope and shows observed node and call counts without interpreting scores', async () => {
  const app = fixture(); app.update(); await flush();
  assert.equal(app.requests.length, 1);
  const request = app.requests[0];
  const url = new URL(request.url, app.window.location.href);
  assert.equal(url.pathname, '/taxonomy/api/analysis-runs');
  assert.equal(url.searchParams.get('projectId'), '41');
  assert.equal(url.searchParams.get('requirementId'), '7');
  assert.equal(new Headers(request.init.headers).get('X-Taxonomy-Workspace-Id'), 'ws-a');
  assert.equal(request.init.method, 'GET');
  assert.equal(request.init.cache, 'no-store');
  await app.respond([observation()]);
  assert.match(app.text(), /CR-1038/);
  assert.match(app.text(), /103.*assessed.*782.*excluded.*1687.*open/i);
  assert.match(app.text(), /42.*assessment calls.*1.*active/i);
  assert.doesNotMatch(app.text(), /95|%|fulfilled|satisfied|Erfüllung/i);
  assert.equal(app.timers.size, 1);
  for (let n = 0; n < 10; n++) app.update();
  assert.equal(app.requests.length, 1, 'Repeated Copilot status renders must not increase observation frequency');
  assert.ok(await app.tick() >= 3000);
  assert.equal(app.requests.length, 2);
  app.leave();
});

for (const workspaceId of ['ws-selected', '']) {
  test(`pins the selected repository source with workspace '${workspaceId}' instead of the runtime default`, async () => {
    const app = fixture({scope: {repositoryId: 'repo-selected', workspaceId, branch: 'draft'}});
    app.update(); await flush();
    const request = app.requests[0];
    const url = new URL(request.url, app.window.location.href);
    assert.equal(url.searchParams.get('repositoryId'), 'repo-selected');
    assert.equal(url.searchParams.get('branch'), 'draft');
    assert.equal(url.searchParams.get('workspaceId'), workspaceId);
    assert.equal(new Headers(request.init.headers).get('X-Taxonomy-Workspace-Id'), workspaceId);
    app.leave();
  });
}

for (const [field, value] of [
  ['portfolioJobId', 'other-job'], ['portfolioItemId', 72], ['portfolioAttempt', 2],
  ['requirementVersionId', 4], ['projectId', 42], ['requirementId', 8],
  ['portfolioJobId', null], ['portfolioItemId', null], ['portfolioAttempt', null]
]) {
  test(`does not associate another or unbound run through ${field}=${value}`, async () => {
    const app = fixture(); app.update(); await flush();
    const other = observation(); other.provenance[field] = value;
    await app.respond([other]);
    assert.match(app.text(), /detailed progress.*not available/i);
    assert.doesNotMatch(app.text(), /CR-1038|103.*assessed/);
    app.leave();
  });
}

test('does not guess between two matching observations or leak another forced run', async () => {
  const app = fixture(); app.update(); await flush();
  await app.respond([observation(), observation({operationId: 'duplicate-run', node: 'OTHER-NODE'})]);
  assert.match(app.text(), /detailed progress.*not available/i);
  assert.doesNotMatch(app.text(), /CR-1038|OTHER-NODE/);
  await app.tick();
  const other = observation({node: 'FOREIGN-NODE'}); other.provenance.portfolioJobId = 'forced-job';
  await app.respond([other, observation()]);
  assert.match(app.text(), /CR-1038/); assert.doesNotMatch(app.text(), /FOREIGN-NODE/);
  app.leave();
});

test('renders source, target and open relation counts in German without claiming completeness', async () => {
  const app = fixture(); app.update(operation(), 'de'); await flush();
  await app.respond([observation({phase: 'LLM_REQUEST', node: 'RELATION_SEARCH',
    relationProgress: {step: 'VERIFY', totalSources: 20, assessedSources: 8, totalSearches: 60,
      completedSearches: 13, unresolvedSearches: 4, pendingSearches: 43, verifiedRelations: 6,
      calls: 18, maxCalls: 4096, current: {sourceId: 'CR-1038', targetRoot: 'IP', depth: 3},
      taxonomies: [], sourceTaxonomies: []}})]);
  assert.match(app.text(), /Beziehung.*prüfen/i);
  assert.match(app.text(), /8.*20.*Quellen/);
  assert.match(app.text(), /13.*abgeschlossen.*4.*ungeklärt.*43.*offen/);
  assert.match(app.text(), /CR-1038.*IP/);
  assert.doesNotMatch(app.text(), /100%|4096.*%|erfüllt|abgenommen/);
  app.leave();
});

test('finished relationship work does not announce that the whole analysis ended', async () => {
  const app = fixture(); app.update(); await flush();
  await app.respond([observation({phase: 'SCORING', node: '', relationProgress: {
    step: 'FINISHED', totalSources: 2, assessedSources: 2, totalSearches: 4,
    completedSearches: 4, unresolvedSearches: 0, pendingSearches: 0, verifiedRelations: 2}})]);
  assert.match(app.text(), /Relationship search ended/);
  assert.doesNotMatch(app.text(), /Analysis ended/);
  app.leave();
});

for (const [phase, expected] of [
  ['STOPPING', /Stopping the analysis/], ['LLM_FAILED', /last model request failed/i],
  ['WAITING_PROVIDER_CAPACITY', /Waiting for provider capacity/], ['WAITING_RATE_LIMIT', /Waiting for the provider rate limit/]
]) {
  test(`reports the actual ${phase} state even with a retained relationship substep`, async () => {
    const app = fixture(); app.update(); await flush();
    await app.respond([observation({phase, relationProgress: {step: 'VERIFY'}})]);
    assert.match(app.text(), expected);
    app.leave();
  });
}

test('a delayed response cannot overwrite a new operation or another attempt', async () => {
  const app = fixture(); app.update(); await flush();
  const next = operation({operationId: 'copilot-b'}); next.jobs[0].id = 'job-b'; next.jobs[0].items[0].attempt = 2;
  app.update(next); await flush();
  const current = observation({operationId: 'run-b', node: 'CURRENT-NODE'});
  current.provenance.portfolioJobId = 'job-b'; current.provenance.portfolioAttempt = 2;
  await app.respond([current], 1);
  await app.respond([observation({node: 'STALE-NODE'})], 0);
  assert.match(app.text(), /CURRENT-NODE/); assert.doesNotMatch(app.text(), /STALE-NODE/);
  app.leave();
});

test('a response or subsequent poll cannot cross a workspace change', async () => {
  const app = fixture(); app.update(); await flush();
  app.runtime.workspaceId = 'ws-b';
  app.document.dispatchEvent({type: 'taxonomy:repository-context-changed'});
  await app.respond([observation({node: 'OLD-WORKSPACE'})]);
  assert.doesNotMatch(app.text(), /OLD-WORKSPACE/);
  assert.equal(app.timers.size, 0);
  app.leave();
});

test('terminal updates preserve only exact last evidence and stop polling', async () => {
  const app = fixture(); app.update(); await flush(); await app.respond([observation()]);
  const done = operation({status: 'PARTIAL'}); done.jobs[0].status = 'PARTIAL'; done.jobs[0].items[0].status = 'PARTIAL';
  app.update(done); await flush();
  assert.equal(app.timers.size, 0); assert.equal(app.requests.length, 1);
  assert.match(app.text(), /CR-1038/); assert.match(app.text(), /last observed/i);
  app.update(operation({operationId: 'unobserved-terminal', status: 'SUCCESS'}));
  assert.doesNotMatch(app.text(), /CR-1038/);
  assert.equal(app.requests.length, 1);
});

test('repeated renders cannot overlap pending reads or publish a response after a terminal state', async () => {
  const app = fixture(); app.update(); await flush();
  for (let n = 0; n < 10; n++) app.update();
  assert.equal(app.requests.length, 1);
  const done = operation({status: 'CANCELLED'}); done.jobs[0].status = 'CANCELLED'; done.jobs[0].items[0].status = 'CANCELLED';
  app.update(done);
  await app.respond([observation({node: 'LATE-NODE'})]);
  assert.doesNotMatch(app.text(), /LATE-NODE/);
  assert.equal(app.timers.size, 0);
});

test('transient failures back off without retrying mutations and older sequences cannot regress counts', async () => {
  const app = fixture(); app.update(); await flush(); await app.respond({message: 'Unavailable'}, 0, 503);
  assert.ok(await app.tick() >= 6000);
  await app.respond([observation()]);
  await app.tick();
  await app.respond([observation({sequence: 140, node: 'OLD-SEQUENCE'})]);
  assert.match(app.text(), /CR-1038/); assert.doesNotMatch(app.text(), /OLD-SEQUENCE/);
  assert.ok(app.requests.every(request => request.init.method === 'GET'));
  app.leave();
});

for (const interruption of ['failure', 'missing', 'ambiguous']) {
  test(`a ${interruption} observation cannot erase the last accepted sequence boundary`, async () => {
    const app = fixture(); app.update(); await flush(); await app.respond([observation()]);
    await app.tick();
    if (interruption === 'failure') await app.respond({message: 'Unavailable'}, 1, 503);
    else await app.respond(interruption === 'missing' ? []
      : [observation(), observation({operationId: 'duplicate-run'})]);
    await app.tick();
    await app.respond([observation({sequence: 140, node: 'REGRESSED-NODE'})]);
    assert.doesNotMatch(app.text(), /REGRESSED-NODE/);
    await app.tick();
    await app.respond([observation({sequence: 142, node: 'RECOVERED-NODE'})]);
    assert.match(app.text(), /RECOVERED-NODE/);
    app.leave();
  });
}

test('an aborted later read cannot erase the exact last observation retained at a terminal update', async () => {
  const app = fixture(); app.update(); await flush(); await app.respond([observation()]);
  await app.tick();
  const done = operation({status: 'PARTIAL'}); done.jobs[0].status = 'PARTIAL'; done.jobs[0].items[0].status = 'PARTIAL';
  app.update(done);
  assert.equal(app.requests[1].init.signal.aborted, true);
  app.requests[1].reject(new DOMException('The read was aborted', 'AbortError'));
  await flush(); await flush();
  assert.match(app.text(), /CR-1038/);
  assert.match(app.text(), /last observed/i);
  assert.equal(app.timers.size, 0);
});

test('page departure aborts the pending observation and releases its timers', async () => {
  const app = fixture(); app.update(); await flush();
  app.leave(); await app.respond([observation({node: 'DEPARTED-PAGE'})]);
  assert.equal(app.timers.size, 0);
  assert.doesNotMatch(app.text(), /DEPARTED-PAGE/);
  assert.equal(app.requests[0].init.signal.aborted, true);
});

test('stops at authorization failures and on pagehide without scheduling new work', async () => {
  const app = fixture(); app.update(); await flush(); await app.respond({message: 'Denied'}, 0, 403);
  assert.equal(app.timers.size, 0);
  assert.match(app.text(), /detailed progress.*not available/i);
  app.update(); await flush();
  assert.equal(app.requests.length, 1, 'Ordinary Copilot re-renders do not defeat an authorization stop');
  app.leave();
});

test('another authenticated request cannot restart the same progress owner after an authorization failure', async () => {
  const app = fixture(); app.update(); await flush(); await app.respond([observation()]);
  const otherRequest = app.window.TaxonomyApiClient.requestJson('/api/projects');
  const rejected = assert.rejects(otherRequest, error => error.status === 403);
  await app.respond({message: 'Denied'}, 1, 403); await rejected;
  assert.equal(app.timers.size, 0);
  app.update(); await flush();
  assert.equal(app.requests.length, 2, 'Ordinary rendering must preserve the external authorization stop');
  assert.doesNotMatch(app.text(), /CR-1038|Reading detailed progress/);
  app.leave();
});

test('node labels and unknown phases remain plain text and are never treated as markup', async () => {
  const app = fixture(); app.update(); await flush();
  await app.respond([observation({phase: '<img src=x onerror=alert(1)>', node: '<script>bad()</script>'})]);
  assert.match(app.text(), /<script>bad\(\)<\/script>/);
  assert.equal(app.surface.children.some(node => 'innerHTML' in node), false);
  app.leave();
});
