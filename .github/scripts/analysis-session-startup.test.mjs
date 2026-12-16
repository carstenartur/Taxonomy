import {
  previewModules, progressModules, readAnalysisModules, recoveryModules, runAnalysisModules, scoringModules
} from './analysis-module-fixture.mjs';
import test, {afterEach} from 'node:test';
import canonicalFixture from './canonical-api-fixture.cjs';
afterEach(() => canonicalFixture.dispose());
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';

const sourceRoot = '../../taxonomy-app/src/main/resources/static/js/core/';
const draftSource = await readFile(
  new URL(`${sourceRoot}taxonomy-analysis-session-draft.js`, import.meta.url),
  'utf8'
);
const projectsSource = await readFile(
  new URL(`${sourceRoot}taxonomy-analysis-session-projects.js`, import.meta.url),
  'utf8'
);

function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((resolvePromise, rejectPromise) => {
    resolve = resolvePromise;
    reject = rejectPromise;
  });
  return { promise, resolve, reject };
}

function createProbeHarness(request) {
  const notices = [];
  const runtime = {
    workspaceId: 'ws-1',
    version: null,
    restoring: false,
    invalidating: false,
    conflict: false,
    saveTimer: null
  };
  const context = {
    S: { taxonomyData: [] },
    runtime,
    AUTOSAVE_DELAY_MS: 900,
    MAX_RESTORE_ATTEMPTS: 1,
    text: key => key,
    businessTextElement: () => ({ value: '', classList: { add() {} } }),
    currentPayload: () => ({ businessText: '' }),
    comparable: value => JSON.stringify(value),
    meaningful: () => false,
    draftEndpoint: () => '/api/analysis-drafts/ws-1',
    jsonRequest: request,
    hasDerivedAnalysis: () => false,
    isStale: () => false,
    showActionAlert(...args) { notices.push(args); },
    showStaleActions() {},
    openRequirementDialog() {}
  };
  const window = {
    __TaxonomyAnalysisSessionContext: context,
    TaxonomyBrowse: null,
    TaxonomyScoring: null,
    _taxonomyCurrentScores: null,
    _currentProvisionalRelations: [],
    console,
    clearTimeout() {},
    setTimeout() {
      return 1;
    }
  };
  const document = {
    addEventListener() {},
    dispatchEvent() {},
    getElementById() {
      return null;
    },
    querySelector() {
      return null;
    },
    querySelectorAll() {
      return [];
    }
  };

  vm.runInNewContext(draftSource, {
    window,
    document,
    console,
    AbortController,
    Array,
    Boolean,
    CustomEvent: class CustomEvent {},
    JSON,
    Object,
    Promise,
    Set,
    String,
    encodeURIComponent
  }, { filename: 'taxonomy-analysis-session-draft.js' });

  return { context, runtime, notices };
}

function createStartupHarness(workspaceResponse, loadDraft = async () => null, metadata = {}) {
  const pendingStates = [], documentListeners = new Map(), windowListeners = new Map();
  const observations = [];
  const runtime = {
    initialized: false,
    workspaceId: null,
    version: null,
    restoring: false,
    invalidating: false,
    conflict: false,
    draftDecisionPending: false,
    lastObservedComparable: null
  };
  const context = {
    S: {},
    runtime,
    CHANGE_POLL_MS: 1500,
    language: () => 'en',
    text: key => key,
    businessTextElement: () => null,
    jsonRequest(url, options) {
      assert.equal(url, '/api/workspace/current');
      assert.equal(options.method, 'GET');
      return typeof workspaceResponse === 'function' ? workspaceResponse() : workspaceResponse;
    },
    rememberedWorkspaceId: () => null,
    rememberWorkspaceId() {},
    installWorkspaceFetchRouting() {},
    installWorkspaceEventSourceRouting() {},
    currentPayload: () => ({ businessText: '' }),
    comparable: value => JSON.stringify(value),
    isStale: () => false,
    statusArea: () => null,
    showActionAlert() {},
    invalidate() {},
    queueStaleActions() {},
    queueSave() {},
    deleteDraft: async () => undefined,
    saveDraft: async () => undefined,
    loadDraft(options) {
      return Promise.resolve(loadDraft(options)).then(view => {
        runtime.restoring = false;
        context.setDraftDecisionPending(false);
        return view;
      });
    },
    reconcileDraft() { observations.push("check"); return Promise.resolve(true); },
    serverUnavailable() { observations.push("unavailable"); },
    setDraftDecisionPending(pending) {
      runtime.draftDecisionPending = pending;
      pendingStates.push(pending);
    }
  };
  const document = {
    readyState: 'complete',
    visibilityState: 'visible',
    addEventListener(name, listener) {
      if (!documentListeners.has(name)) documentListeners.set(name, []);
      documentListeners.get(name).push(listener);
    },
    getElementById() {
      return null;
    },
    dispatchEvent(event) {
      for (const listener of documentListeners.get(event.type) || []) listener(event);
      return true;
    }
  };
  const window = {
    __TaxonomyAnalysisSessionContext: context,
    TaxonomyI18n: null,
    ...metadata,
    console,
    location: metadata.location || { assign() {} },
    setInterval() {
      return 1;
    },
    addEventListener(name, listener) {
      if (!windowListeners.has(name)) windowListeners.set(name, []);
      windowListeners.get(name).push(listener);
    }
  };
  class MutationObserver {
    observe() {}
  }

  metadata.beforeMount?.(window, document);
  vm.runInNewContext(projectsSource, {
    CustomEvent: class {constructor(type, options) {this.type = type; this.detail = options?.detail;}},
    URL,
    window,
    document,
    console,
    Array,
    Boolean,
    Date,
    JSON,
    Math,
    MutationObserver,
    Object,
    Promise,
    Set,
    String,
    encodeURIComponent
  }, { filename: 'taxonomy-analysis-session-projects.js' });

  return { context, runtime, pendingStates, observations, document, window, session: window.TaxonomyAnalysisSession,
    async emit(name, detail, target = 'document') {
      const listeners = (target === 'document' ? documentListeners : windowListeners).get(name) || [];
      for (const listener of listeners) await listener({ type: name, detail, persisted: true });
    } };
}

test('remembered-workspace probe failure keeps the restoration barrier active', async () => {
  const failure = Object.assign(new Error('Remembered workspace unavailable'), {
    status: 403
  });
  const harness = createProbeHarness(async () => {
    throw failure;
  });

  await assert.rejects(
    harness.context.loadDraft({ probe: true }),
    /Remembered workspace unavailable/
  );

  assert.equal(harness.runtime.restoring, true);
  assert.equal(harness.runtime.draftDecisionPending, true);
});

test('workspace discovery is guarded before analysis or initial autosave can start', async () => {
  const workspace = deferred();
  const harness = createStartupHarness(workspace.promise);

  assert.equal(harness.runtime.initialized, true);
  assert.equal(harness.runtime.restoring, true);
  assert.equal(harness.runtime.draftDecisionPending, true);

  workspace.resolve(null);
  await workspace.promise;
  await Promise.resolve();
  await Promise.resolve();

  assert.equal(harness.runtime.restoring, false);
  assert.equal(harness.runtime.draftDecisionPending, false);
  assert.equal(harness.pendingStates.at(0), true);
  assert.equal(harness.pendingStates.at(-1), false);
});


test('analysis readiness waits for workspace discovery, including an explicitly central result', async () => {
  const pending = deferred();
  const h = createStartupHarness(pending.promise);
  assert.equal(h.session.state().ready, false);
  pending.resolve(null);
  await pending.promise;
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.session.state().ready, true);
  assert.equal(h.session.state().workspaceId, null);
});

test('failed workspace discovery is not confused with a ready central context', async () => {
  const pending = deferred();
  const h = createStartupHarness(pending.promise);
  pending.reject(new Error('workspace service unavailable'));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.session.state().ready, false);
});


test('workspace readiness closes again for every unresolved mutation or conflict barrier', async () => {
  const workspace = deferred();
  const harness = createStartupHarness(workspace.promise);
  workspace.resolve(null);
  await workspace.promise;
  await Promise.resolve();
  assert.equal(harness.session.state().ready, true);
  for (const barrier of ['restoring', 'invalidating', 'resetting', 'conflict', 'serverUnconfirmed']) {
    harness.runtime[barrier] = true;
    assert.equal(harness.session.state().ready, false, barrier);
    harness.runtime[barrier] = false;
    assert.equal(harness.session.state().ready, true, barrier);
  }
});


test('initialization promise waits for workspace discovery and accepts explicit central context', async () => {
  const pending = deferred(), h = createStartupHarness(pending.promise);
  assert.equal(typeof h.session.whenInitialized, 'function');
  let settled = false;
  const ready = h.session.whenInitialized().then(value => { settled = true; return value; });
  await Promise.resolve(); assert.equal(settled, false);
  pending.resolve(null);
  assert.equal(await ready, true);
  assert.equal(h.session.state().ready, true);
});

test('initialization promise also waits for the saved draft and reports workspace failures', async () => {
  const workspace = deferred(), draft = deferred();
  const h = createStartupHarness(workspace.promise, () => draft.promise);
  assert.equal(typeof h.session.whenInitialized, 'function');
  let settled = false;
  const ready = h.session.whenInitialized().then(value => { settled = true; return value; });
  workspace.resolve({ workspaceId: 'ws-ready' });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(settled, false);
  draft.resolve(null); assert.equal(await ready, true);
  const failed = deferred(), unavailable = createStartupHarness(failed.promise);
  failed.reject(new Error('workspace unavailable'));
  assert.equal(await unavailable.session.whenInitialized(), false);
});

const loaderSource = await readFile(new URL(`${sourceRoot}taxonomy-analysis-session.js`, import.meta.url), 'utf8');
function loaderHarness() {
  const scripts = [], window = { console: { error() {} } };
  const document = { head: { appendChild(script) { scripts.push(script); } },
    createElement() { const script = new EventTarget(); script.dataset = {}; return script; } };
  vm.runInNewContext(loaderSource, { window, document });
  return { window, scripts };
}
test('page and session loader provide each analysis dependency once and in fixture order', async () => {
  const template = await readFile(new URL('../../taxonomy-app/src/main/resources/templates/index.html', import.meta.url), 'utf8');
  const page = Array.from(template.matchAll(/<script\b[^>]*th:src="@\{\/js\/([^}]+)\}"/g), match => match[1]);
  const {scripts} = loaderHarness();
  for (const script of scripts) script.dispatchEvent(new Event('load'));

  // With a warm cache, the session started by taxonomy-state can finish before the next page script.
  const start = page.indexOf('core/taxonomy-state.js');
  assert.ok(start >= 0);
  page.splice(start + 1, 0, ...scripts.map(script => script.src.replace(/^\/js\//, '')));
  for (const modules of [scoringModules, progressModules, recoveryModules, previewModules]) {
    assert.deepEqual(page.filter(path => modules.includes(path)), modules);
  }
});
test('preload hints share script URLs under a base path and never execute a module early', () => {
  const hints = [], scripts = [];
  const window = {HTMLLinkElement:class {}, TaxonomyI18n:{resolveUrl:path => '/base' + path}};
  const document = {
    createElement(tag) {
      return tag === 'link' ? {relList:{supports:rel => rel === 'preload'}} : Object.assign(new EventTarget(), {dataset:{}});
    },
    head:{appendChild(node) { (node.rel === 'preload' ? hints : scripts).push(node); }}
  };
  vm.runInNewContext(loaderSource, {window, document});
  assert.equal(scripts.length, 1, 'only the first dependency may execute');
  for (const node of scripts) node.dispatchEvent(new Event('load'));
  const urls = scripts.map(script => script.src);
  for (const path of [...progressModules, ...recoveryModules].filter(path => /taxonomy-(progress|recovery)-/.test(path))) {
    assert.equal(hints.filter(link => link.as === 'script' && link.href === '/base/js/' + path).length, 1);
  }
  assert.ok(hints.every(link => urls.includes(link.href)));
});

test('ordered loader readiness includes the last module asynchronous initialization', async () => {
  const h = loaderHarness(), initialization = deferred();
  assert.equal(typeof h.window.TaxonomyAnalysisSessionReady?.then, 'function');
  let settled = false;
  const ready = h.window.TaxonomyAnalysisSessionReady.then(value => { settled = true; return value; });
  for (let index = 0; index < h.scripts.length; index++) {
    if (h.scripts[index].src.endsWith('/taxonomy-analysis-session-projects.js')) {
      h.window.TaxonomyAnalysisSession = { whenInitialized: () => initialization.promise };
    }
    h.scripts[index].dispatchEvent(new Event('load'));
  }
  await Promise.resolve(); assert.equal(settled, false);
  initialization.resolve(true); assert.equal(await ready, true);
});
test('mandatory session module failure settles loader readiness as false', async () => {
  const h = loaderHarness();
  assert.equal(typeof h.window.TaxonomyAnalysisSessionReady?.then, 'function');
  h.scripts[0].dispatchEvent(new Event('error'));
  assert.equal(await h.window.TaxonomyAnalysisSessionReady, false);
});


test('server observation, visible-tab return and reconnection trigger read-only draft checks', async () => {
  const h = createStartupHarness(Promise.resolve({ workspaceId: 'ws-ready' }));
  await h.session.whenInitialized();
  await h.emit('taxonomy:server-contact', { available: true });
  await h.emit('visibilitychange');
  await h.emit('online', null, 'window');
  await h.emit('pageshow', null, 'window');
  assert.deepEqual(h.observations, ['check', 'check', 'check', 'check']);
  h.document.visibilityState = 'hidden';
  await h.emit('visibilitychange');
  assert.equal(h.observations.length, 4);
  h.document.visibilityState = 'visible';
  await h.emit('taxonomy:server-contact', { available: false });
  assert.equal(h.observations.at(-1), 'unavailable');
});


test('an initial workspace outage is retried when server observation reconnects', async () => {
  const initial = deferred();
  let connected = false;
  const h = createStartupHarness(() => connected
    ? Promise.resolve({ workspaceId: 'reconnected-workspace' }) : initial.promise);
  initial.reject(new Error('server offline during page load'));
  await h.session.whenInitialized();
  assert.equal(h.session.state().ready, false);
  connected = true;
  await h.emit('taxonomy:server-contact', { available: true });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.session.state().ready, true);
  assert.equal(h.runtime.workspaceId, 'reconnected-workspace');
});

test('early login automatically waits for its initial checkpoint and confirms the selected source', async () => {
  const h = earlyWorkspaceStartup();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.session.state().ready, false);
  assert.equal(h.runtime.workspaceId, null, 'A pending observation never installs a workspace pin');
  assert.equal(h.attempts(), 1);

  await h.retryTick();
  assert.equal(h.attempts(), 2, 'Initial checkpoint readiness is checked again without a reload or Git-status event');
  assert.equal(await h.session.whenInitialized(), true);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.session.state().ready, true);
  assert.equal(h.session.state().workspaceId, 'bootstrapped-workspace');
  assert.deepEqual(h.observations, []);
});

for (const pin of ['workspaceId=copy&workspaceScopeKey=copy', 'workspaceId=copy', 'workspaceScopeKey=copy']) {
test(`an independently selected editor with ${pin} does not wait for the default checkpoint`, async () => {
  const h = earlyWorkspaceStartup(undefined, {
    location: new URL(`https://example.test/?architectureSource=working&repositoryId=other&${pin}&branch=design#architecture`)
  });
  let sessionSettled;
  h.session.whenInitialized().then(ready => { sessionSettled = ready; });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(sessionSettled, false, 'The separately selected editor may continue its own source check');
  assert.equal(h.session.state().ready, false, 'A pending default still cannot start an analysis');
  assert.equal(h.attempts(), 1);
  assert.equal(h.hasRetry(), false);
});
}
for (const pin of ['workspaceId=copy&workspaceId=copy', 'workspaceId=copy&workspaceScopeKey=other']) {
test(`an ambiguous editor route with ${pin} waits for the default checkpoint`, async () => {
  const h = earlyWorkspaceStartup(undefined, {
    location: new URL(`https://example.test/?architectureSource=working&repositoryId=other&${pin}&branch=design#architecture`)
  });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.attempts(), 1);
  assert.equal(h.hasRetry(), true);
});
}

test('a retry for the original workspace is abandoned after source selection changes', async () => {
  const h = earlyWorkspaceStartup();
  await new Promise(resolve => setImmediate(resolve));
  h.scope.branch = 'selected-by-user';
  await h.retryTick();
  assert.equal(h.attempts(), 1);
  assert.equal(h.session.state().ready, false);
  assert.equal(h.runtime.workspaceId, null);
  assert.deepEqual(h.observations, [], 'An abandoned read cannot publish a failure for the replacement source');
});

test('a late workspace confirmation cannot publish a pin after the selected source changed', async () => {
  const reply = deferred();
  const h = earlyWorkspaceStartup(reply.promise);
  await new Promise(resolve => setImmediate(resolve));
  await h.retryTick();
  assert.equal(h.attempts(), 2);
  h.scope.branch = 'different-source';
  reply.resolve(Response.json({workspaceId: 'obsolete-workspace', provisioningStatus: 'READY'}));
  assert.equal(await h.session.whenInitialized(), false);
  assert.equal(h.runtime.workspaceId, null);
  assert.deepEqual(h.observations, []);
});

test('a real workspace conflict ends startup observation and offers the existing server check', async () => {
  const h = earlyWorkspaceStartup(Response.json({message: 'The selected source is obsolete'}, {status: 409}));
  await new Promise(resolve => setImmediate(resolve));
  await h.retryTick();
  assert.equal(h.attempts(), 2);
  assert.equal(await h.session.whenInitialized(), false);
  assert.equal(h.session.state().ready, false);
  assert.deepEqual(h.observations, ['unavailable']);
  assert.equal(h.hasRetry(), false);
  await h.emit('taxonomy:server-contact', {available: true});
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.attempts(), 2, 'The periodic Git status must not retry a real conflict');
});

function earlyWorkspaceStartup(next = Response.json({workspaceId: 'bootstrapped-workspace', provisioningStatus: 'READY'}), metadata = {}) {
  const timers = [], scope = {branch: 'draft'};
  let attempts = 0;
  let api;
  const h = createStartupHarness(async () => {
    const response = await api.request('/api/workspace/current', {method: 'GET'});
    return response.json();
  }, async () => null, {
    ...metadata,
    TaxonomyArchitectureWorkspace: {ready: async () => true},
    TaxonomyContextBar: {fetchAndRender: async () => ({contextId: 'confirmed', branch: 'draft', commitId: 'a'.repeat(40)})},
    setTimeout(callback) { timers.push(callback); return timers.length; },
    beforeMount(window, document) {
      document.querySelectorAll = () => [];
      canonicalFixture.install({window, document, fetch: async (url, options) => {
        assert.equal(url, '/api/workspace/current');
        assert.equal(options.method, 'GET');
        return ++attempts === 1 ? Response.json({state: 'INITIAL_SOURCE_PENDING'}, {status: 202}) : next;
      }}, ['api/analysis-session-api.js', 'api/workspace-api.js', 'shared/architecture-workflow.js']);
      window.TaxonomyArchitectureWorkflow.getScope = () => scope;
      api = window.TaxonomyAnalysisSessionApi;
    }
  });
  return Object.assign(h, {
    scope, attempts: () => attempts, hasRetry: () => timers.length > 0,
    async retryTick() {
      timers.shift()?.();
      await new Promise(resolve => setImmediate(resolve));
    }
  });
}

const gitStatusSource = await readFile(new URL(
  '../../taxonomy-app/src/main/resources/static/js/workspace/taxonomy-git-status.js', import.meta.url), 'utf8');
const settleStartup = () => new Promise(resolve => setImmediate(resolve));

function installLiveStatus(h, contextBar = false) {
  const requests = [], timers = new Map();
  let sequence = 0;
  const bar = {innerHTML:'', classList:{remove() {}}, querySelector() {return null;}};
  h.document.getElementById = id => id === 'gitStatusBar' ? bar : null;
  const sandbox = {window:h.window, document:h.document, console,
    TaxonomyI18n:{t:key => key}, TaxonomyUtils:{escapeHtml:String},
    setTimeout(callback, delay) { timers.set(++sequence, {callback, delay}); return sequence; },
    clearTimeout(id) { timers.delete(id); },
    fetch: (url, options) => new Promise(resolve => requests.push({
      path: new URL(url, 'https://example.test/').pathname, signal: options.signal,
      answer(body, status = 200) { resolve(Response.json(body, {status})); }
    }))
  };
  canonicalFixture.install(sandbox, ['api/workspace-api.js', ...(contextBar ? ['versioning/taxonomy-context-bar.js'] : [])]);
  vm.runInContext(gitStatusSource, sandbox);
  return {
    requests: endpoint => requests.filter(request => request.path === endpoint),
    tick(delay) {
      for (const [id, timer] of [...timers]) if (timer.delay === delay && timers.delete(id)) timer.callback();
    }
  };
}

for (const status of [403, 409]) test(`a healthy Git observation respects context HTTP ${status} retry limits during session admission`, async () => {
  const h = createStartupHarness(Promise.resolve({workspaceId:'ws-ready'}), async () => null, {
    TaxonomyContextBar:{fetchAndRender() {throw new Error('Install the real ContextBar before startup settles');}}
  });
  const errors = [];
  h.context.serverUnavailable = error => errors.push(error);
  const statusPolls = installLiveStatus(h, true);
  const contextReads = () => statusPolls.requests('/api/context/current');
  await h.session.whenInitialized();
  h.window.TaxonomyContextBar.init('contextBar');
  await settleStartup();
  assert.equal(contextReads().length, 1);
  const reason = 'The selected working copy is being initialized';
  contextReads()[0].answer({code:'WORKSPACE_NOT_READY', workspaceStatus:'PROVISIONING', detail:reason}, status);
  await settleStartup();
  await h.emit('DOMContentLoaded');
  statusPolls.requests('/api/git/state')[0].answer({currentBranch:'draft'});
  await settleStartup();
  assert.equal(contextReads().length, 1, 'Git success must never trigger an extra read during context stop or backoff');
  assert.equal(h.session.state().ready, false);
  if (status === 409) {
    assert.equal(errors[0]?.detail, reason);
    statusPolls.tick(20000);
    await settleStartup();
    assert.equal(contextReads().length, 2);
    contextReads()[1].answer({contextId:'ready', branch:'draft', mode:'EDITABLE'});
    await settleStartup();
    assert.equal(h.session.state().ready, true, 'Recovery reaches session admission through the actual ContextBar publication');
  }
});

test('a Git readiness conflict keeps the draft fail-closed without triggering a status probe', async () => {
  const h = createStartupHarness(Promise.resolve({workspaceId:'ws-ready'}));
  const notices = [];
  h.context.serverUnavailable = error => { h.runtime.serverUnconfirmed = true; notices.push(error); };
  const polls = installLiveStatus(h);
  await h.session.whenInitialized();
  await h.emit('DOMContentLoaded');
  const reason = 'Waiting for the working copy checkpoint';
  polls.requests('/api/git/state')[0].answer({
    code:'WORKSPACE_NOT_READY', workspaceStatus:'PROVISIONING', detail:reason
  }, 409);
  await settleStartup();
  assert.deepEqual(h.observations, [], 'A Git conflict does not initiate draft reconciliation');
  assert.equal(notices[0]?.detail, reason);
  assert.equal(h.session.state().ready, false);
});

test('an older draft revision response cannot reopen saving after a Git readiness conflict', async () => {
  const h = createStartupHarness(Promise.resolve({workspaceId:'ws-ready'}));
  const polls = installLiveStatus(h);
  await h.session.whenInitialized();
  const revision = {workspaceId:'ws-ready', branch:'draft', version:7, updatedAt:'2026-11-24T12:00:00Z'};
  Object.assign(h.runtime, {version:7, confirmedDraftRevision:JSON.stringify([
    revision.workspaceId, revision.branch, revision.version, revision.updatedAt
  ])});
  h.context.draftEndpoint = () => '/api/analysis-drafts/ws-ready';
  h.context.jsonRequest = (url, options) => h.window.TaxonomyApiClient.requestJson(url, options);
  h.document.querySelectorAll = () => [];
  h.window.clearTimeout = () => {};
  h.window.setTimeout = () => 1;
  vm.runInNewContext(draftSource, {window:h.window, document:h.document, AbortController,
    CustomEvent: class {constructor(type, options) {this.type = type; this.detail = options?.detail;}}});

  await h.emit('DOMContentLoaded');
  const gitReads = () => polls.requests('/api/git/state');
  const draftReads = () => polls.requests('/api/analysis-drafts/ws-ready/status');
  gitReads()[0].answer({currentBranch:'draft'});
  await settleStartup();
  assert.equal(draftReads().length, 1);
  polls.tick(10000);
  gitReads()[1].answer({code:'WORKSPACE_NOT_READY', detail:'Working copy is being initialized'}, 409);
  await settleStartup();
  assert.equal(h.runtime.serverUnconfirmed, true);
  assert.equal(draftReads()[0].signal.aborted, true);
  const current = h.context.retryServerState();
  await settleStartup();
  assert.equal(draftReads().length, 2, 'The explicit check does not wait for obsolete network data');
  draftReads()[0].answer(revision);
  await settleStartup();
  assert.equal(h.runtime.serverUnconfirmed, true);
  assert.equal(h.runtime.draftDecisionPending, true);
  assert.equal(h.runtime.saveTimer, null);

  draftReads()[1].answer(revision);
  await current;
  assert.equal(h.runtime.serverUnconfirmed, false);
  assert.equal(h.runtime.draftDecisionPending, false);
});

test('a rejected draft status observation shows the server explanation', async () => {
  const reason = 'Waiting for the working copy checkpoint';
  const h = createProbeHarness(async () => {
    throw Object.assign(new Error('HTTP 409'), {status:409, detail:reason,
      responseBody:{code:'WORKSPACE_NOT_READY', workspaceStatus:'PROVISIONING'}});
  });
  h.runtime.workspaceResolved = true;
  assert.equal(await h.context.reconcileDraft(), false);
  assert.equal(h.runtime.serverUnconfirmed, true);
  assert.equal(h.notices[0]?.[2], reason);
});

function gitStatusHarness(fetcher, i18n = { t: key => key }) {
  const events = [], authEvents = [], documentListeners = new Map();
  const bar = { innerHTML: '', classList: { remove() {} }, querySelector() { return null; } };
  const document = {
    addEventListener(name, listener) { documentListeners.set(name, listener); },
    getElementById: () => bar,
    dispatchEvent(event) {
      if (event.type === 'taxonomy:server-contact') events.push(event);
      else if (event.type === 'taxonomy-api-auth-failure') authEvents.push(event);
    }
  };
  const window = { addEventListener() {}, TaxonomyUtils: { escapeHtml: String },
    TaxonomyI18n: i18n };
  const sandbox = { window, document, fetch: fetcher, TaxonomyUtils: window.TaxonomyUtils,
    TaxonomyI18n: window.TaxonomyI18n, AbortController, CustomEvent,
    setInterval() { return 1; }, clearInterval() {} };
  canonicalFixture.install(sandbox, ['api/workspace-api.js']);
  vm.runInContext(gitStatusSource, sandbox);
  return { events, authEvents, bar, refresh: () => { documentListeners.get('DOMContentLoaded')(); }, window };
}

test('an early Git response renders localized labels after the catalogue arrives', async () => {
  const language = deferred();
  let translated = false;
  const i18n = { ready: () => language.promise, t: key => translated ? `localized ${key}` : key };
  const h = gitStatusHarness(async () => ({ ok: true, json: async () => ({currentBranch: 'draft',
    branches: ['draft'], totalCommits: 1}) }), i18n);
  h.refresh();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.bar.innerHTML, '', 'Pending translations must not be shown as message keys');
  translated = true;
  language.resolve();
  await new Promise(resolve => setImmediate(resolve));
  assert.match(h.bar.innerHTML, /localized git\.variants\.count/);
  assert.match(h.bar.innerHTML, /localized git\.versions\.count/);
});

test('an earlier Git response cannot render when the workspace changed while translations loaded', async () => {
  const language = deferred();
  const h = gitStatusHarness(async () => ({ ok: true, json: async () => ({currentBranch: 'draft'}) }),
    { ready: () => language.promise, t: key => key });
  h.window.__TaxonomyAnalysisSessionContext = {runtime: {workspaceId: 'old', analysisGeneration: 1}};
  h.refresh();
  await new Promise(resolve => setImmediate(resolve));
  h.window.__TaxonomyAnalysisSessionContext.runtime.workspaceId = 'new';
  language.resolve();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.bar.innerHTML, '');
  assert.deepEqual(h.events, []);
});

for (const status of [200, 409]) {
  test(`a Git HTTP ${status} waiting for translations cannot publish after another request's 401`, async () => {
    const language = deferred(), awaitingLocale = deferred();
    const h = gitStatusHarness(async url => {
      if (new URL(url, 'https://example.test/').pathname !== '/api/git/state')
        return Response.json({detail:'Session expired'}, {status:401});
      const body = status === 200 ? {currentBranch:'draft'}
        : {code:'WORKSPACE_NOT_READY', detail:'Waiting for the working copy'};
      return Response.json(body, {status});
    }, {t:key => key, ready: () => { awaitingLocale.resolve(); return language.promise; }});
    h.refresh();
    await awaitingLocale.promise;
    await assert.rejects(h.window.TaxonomyApiClient.getJson('/api/unrelated'), {status:401});
    assert.equal(h.authEvents.length, 1);
    language.resolve();
    await settleStartup();
    assert.equal(h.bar.innerHTML, '');
    assert.deepEqual(h.events, []);
  });
}

test('existing git observation publishes successful and failed server contact without caching', async () => {
  let connected = false;
  const h = gitStatusHarness(async (url, options) => {
    assert.equal(options.cache, 'no-store');
    if (!connected) return { ok: false, status: 403 };
    return { ok: true, json: async () => ({}) };
  });
  h.refresh();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.events.length, 1);
  assert.equal(h.events[0].type, 'taxonomy:server-contact');
  assert.equal(h.events[0].detail.available, false);
  assert.equal(h.events[0].detail.status, 403);
  assert.equal(h.authEvents.length, 1, 'Central authentication handling still observes the forbidden response');
  assert.equal(h.authEvents[0].detail.status, 403);
  assert.equal(h.bar.innerHTML, '', 'Canonical authentication does not paint a Git error view');
  connected = true;
  h.window.TaxonomyGitStatus.refresh();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.events[1].detail.available, true);
});

test('an obsolete git observation cannot report loss of the current connection', async () => {
  const first = deferred();
  let calls = 0;
  const h = gitStatusHarness(async () => ++calls === 1 ? first.promise
    : { ok: true, json: async () => ({}) });
  h.refresh();
  h.window.TaxonomyGitStatus.refresh();
  await new Promise(resolve => setImmediate(resolve));
  first.reject(new Error('late failure from old connection'));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.events.length, 1);
  assert.equal(h.events[0].detail.available, true);
});

for (const [name, change] of [
  ['workspace', h => { h.window.__TaxonomyAnalysisSessionContext.runtime.workspaceId = 'other'; }],
  ['analysis generation', h => { h.window.__TaxonomyAnalysisSessionContext.runtime.analysisGeneration++; }],
  ['runtime replacement', h => { h.window.__TaxonomyAnalysisSessionContext.runtime = {workspaceId:'original',analysisGeneration:1}; }],
  ['same-branch context navigation', h => { h.selection = {contextId:'new-context',branch:'draft',commitId:'new-commit'}; }],
  ['context navigation', h => { h.selection = {contextId:'new-context',branch:'other',commitId:'new-commit'}; }]
]) test(`an obsolete forbidden git observation cannot report connectivity for a new ${name}`, async () => {
  const pending = deferred();
  const h = gitStatusHarness(() => pending.promise);
  h.window.__TaxonomyAnalysisSessionContext = {runtime:{workspaceId:'original',analysisGeneration:1}};
  h.selection = {contextId:'old-context',branch:'draft',commitId:'old-commit'};
  h.window.TaxonomyContextBar = {getCurrentContext:()=>h.selection};
  h.refresh(); await new Promise(resolve=>setImmediate(resolve)); change(h);
  pending.resolve({ok:false,status:403,json:async()=>({})});
  await new Promise(resolve=>setImmediate(resolve));
  assert.equal(h.events.length,0,'A forbidden response from an old source does not change current connectivity');
  assert.equal(h.authEvents.length,1,'Source fencing does not bypass central authentication handling');
});

test('an unauthorized current git poll preserves both connectivity and central authentication signals', async () => {
  const h = gitStatusHarness(async () => ({ok:false,status:401,json:async()=>({})}));
  h.refresh(); await new Promise(resolve=>setImmediate(resolve));
  assert.equal(h.events.length,1); assert.equal(h.events[0].detail.available,false);
  assert.equal(h.events[0].detail.status,401); assert.equal(h.authEvents.length,1);
  assert.equal(h.authEvents[0].detail.status,401); assert.equal(h.bar.innerHTML,'');
});


test('draft initialization settles independently while initial source publications keep analysis admission closed', async () => {
  const lifecycle = deferred(), workspace = deferred(), bar = deferred(), publications = [];
  const scope = {}, chrome = {}; let repositoryContext = null;
  const h = createStartupHarness(Promise.resolve({workspaceId: 'ws-ready'}), async () => null, {
    TaxonomyArchitectureWorkflow: {getScope: () => scope}, TaxonomyAppChrome: {getContext: () => chrome},
    TaxonomyArchitectureLifecycle: {ready: () => lifecycle.promise.then(() => {scope.repositoryId = 'repo-a'; scope.branch = 'draft'; publications.push('working stand');})},
    TaxonomyArchitectureWorkspace: {ready: () => workspace.promise.then(() => {chrome.architecture = {repositoryId: 'repo-a', workspaceScopeKey: 'ws-ready', branch: 'draft', modelStand: null}; publications.push('analysis source'); return true;})},
    TaxonomyContextBar: {getCurrentContext: () => repositoryContext, fetchAndRender: () => bar.promise.then(value => {repositoryContext = value; publications.push('repository context'); return value;})}
  });
  const notifications = [];
  h.document.addEventListener('taxonomy:analysis-source-ready', event => notifications.push({workspaceId: event.detail.workspaceId, ready: h.session.state().ready}));
  canonicalFixture.install({window: h.window, document: h.document, fetch: async () => Response.json({})});
  assert.equal(await h.session.whenInitialized(), true, 'The draft-only promise must not wait for a source that awaits it');
  let current = h.window.TaxonomyApiClient.captureContext();
  assert.equal(h.session.state().ready, false); assert.deepEqual(notifications, []);
  lifecycle.resolve(); await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(publications, ['working stand']); assert.equal(current(), false, 'Initial working stand changes the frozen request source');
  current = h.window.TaxonomyApiClient.captureContext(); assert.equal(h.session.state().ready, false);
  workspace.resolve(); await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(publications, ['working stand', 'analysis source']); assert.equal(current(), false, 'Initial analysis source changes the frozen request source');
  current = h.window.TaxonomyApiClient.captureContext(); assert.equal(h.session.state().ready, false);
  bar.resolve({contextId: 'initial', branch: 'draft', commitId: null}); await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(publications, ['working stand', 'analysis source', 'repository context']);
  assert.equal(current(), false, 'Initial ContextBar publication changes the frozen request source');
  assert.equal(h.session.state().ready, true);
  assert.deepEqual(notifications, [{workspaceId: 'ws-ready', ready: true}]);
});

for (const boundary of ['workspace metadata', 'repository context']) {
  test(`unavailable initial ${boundary} fails closed and the existing server check retries it`, async () => {
    let available = false, attempts = 0;
    const h = createStartupHarness(Promise.resolve({workspaceId: 'ws-ready'}), async () => null, {
      TaxonomyArchitectureWorkspace: {ready: async () => { attempts++; return boundary === 'workspace metadata' && !available ? false : true; }},
      TaxonomyContextBar: {fetchAndRender: async () => boundary === 'repository context' && !available ? null : {contextId: 'initial', branch: 'draft'}}
    });
    await h.session.whenInitialized(); await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.session.state().ready, false); assert.ok(h.observations.includes('unavailable'));
    available = true; await h.context.retryServerState();
    assert.equal(h.session.state().ready, true); assert.equal(attempts, 2);
  });
}


for (const unavailable of [false, true]) test(`real session admission waits for ${unavailable ? 'the explicit retry of unavailable' : 'the first'} ContextBar metadata before main analysis retains its measured result`, async () => {
  const messages = await readFile(new URL('../../taxonomy-app/src/main/resources/i18n/messages.properties', import.meta.url), 'utf8');
  const warning = messages.match(/^scoring\.lifecycle\.not\.ready=(.*)$/m)[1];
  let actualBar;
  const workingInitialization = Promise.resolve(null);
  const h = createStartupHarness(Promise.resolve({workspaceId: 'ws-ready'}), async () => null, {
    TaxonomyArchitectureLifecycle: {ready: () => workingInitialization},
    TaxonomyContextBar: {fetchAndRender: () => actualBar.fetchAndRender('absent-context-container')}
  });
  const requests = [], announcements = [];
  const element = () => ({children: [], append(...children) {this.children.push(...children);}});
  const feedback = Object.assign(element(), {dataset: {}, innerHTML: ''});
  const text = {value: 'communications', classList: {remove() {}}};
  h.document.documentElement = {lang: 'en'};
  h.document.createElement = element;
  h.document.getElementById = id => id === 'businessText' ? text : id === 'includeArchitectureView' ? {checked: false} : id === 'statusArea' ? feedback : null;
  h.document.querySelectorAll = () => [];
  h.window.TaxonomyState = h.context.S;
  h.window.TaxonomyState.taxonomyData = [];
  h.window.TaxonomyBrowse = {clearStatus() {}, renderView() {}};
  h.window.TaxonomyArchitectureWorkflow = {getScope: () => ({workspaceId: 'ws-ready', repositoryId: 'repo-a', branch: 'draft'})};
  h.window.TaxonomyAnalysisProgress = {start: () => ({acceptsResult: () => true, finish() {}, stop() {}})};
  const sandbox = {window: h.window, document: h.document, setInterval: () => 1, clearInterval() {},
    setTimeout: () => 1, clearTimeout() {}, console: {log() {}, error() {}}, CSS: {escape: String},
    TaxonomyI18n: {t: key => key === 'scoring.lifecycle.not.ready' ? warning : key}, TaxonomyUtils: {escapeHtml: String},
    escapeHtml: String, rememberStatusFeedback() {}, announceStatus: message => announcements.push(message), announceAlert() {},
    fetch: (url, options) => new Promise(resolve => requests.push({url, options, resolve}))};
  canonicalFixture.install(sandbox, ['api/analysis-api.js', 'api/workspace-api.js', 'versioning/taxonomy-context-bar.js']);
  actualBar = h.window.TaxonomyContextBar;
  const browse = await readFile(new URL(`${sourceRoot}taxonomy-browse.js`, import.meta.url), 'utf8');
  vm.runInContext(browse.slice(browse.indexOf('    function showStatus('), browse.indexOf('    function clearStatus('))
    + '\nwindow.TaxonomyBrowse.showStatus = showStatus;', sandbox);
  runAnalysisModules(readAnalysisModules(scoringModules), sandbox);
  assert.equal(await h.session.whenInitialized(), true);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.session.state().ready, false);
  h.window.TaxonomyScoring.runAnalysis();
  assert.ok(feedback.innerHTML.includes('alert-warning'));
  assert.ok(feedback.innerHTML.includes(warning), 'An early Analyze action renders the existing visible retry guidance');
  assert.deepEqual(announcements, [warning], 'The same warning is announced to assistive technology');
  assert.equal(requests.length, 1, 'Only initial source metadata may be requested before admission');
  assert.match(requests[0].url, /context\/current/);
  let metadataRequest = 0;
  if (unavailable) {
    requests[0].resolve(Response.json({detail: 'Metadata unavailable'}, {status: 503}));
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(h.session.state().ready, false);
    assert.equal(requests.length, 1, 'A failed initial read has no automatic retry');
    const retried = h.context.retryServerState();
    await new Promise(resolve => setImmediate(resolve));
    metadataRequest = 1;
    requests[1].resolve(Response.json({contextId: 'initial-context', branch: 'draft', commitId: null, mode: 'EDITABLE'}));
    await retried;
  } else {
    requests[0].resolve(Response.json({contextId: 'initial-context', branch: 'draft', commitId: null, mode: 'EDITABLE'}));
    await new Promise(resolve => setImmediate(resolve));
  }
  assert.equal(h.session.state().ready, true, 'A retained null working-lifecycle result cannot permanently block the confirmed private source');
  const pending = h.window.TaxonomyScoring.runAnalysis();
  assert.equal(requests.length, metadataRequest + 2); assert.match(requests[metadataRequest + 1].url, /api\/analyze/);
  requests[metadataRequest + 1].resolve(Response.json({status: 'SUCCESS', scores: {CP: 80}, reasons: {}, warnings: [], analysisDurationMillis: 1200}));
  await pending;
  assert.equal(h.context.S.lastAnalysisStatus, 'SUCCESS');
  assert.equal(h.context.S.lastAnalysisDurationMillis, 1200);
  assert.equal(h.context.S.currentScores.CP, 80);
  assert.ok(feedback.children.some(node => node.id === 'analysisResultFeedback'
    && node.children.some(child => child.id === 'analysisResultIdentity')),
    'The admitted result renders its recorded-model feedback through the real scoring renderer');
});

test('confirmed source readiness is handed off once the existing draft-confirmation barrier also opens', async () => {
  let reads = 0;
  const h = createStartupHarness(Promise.resolve({workspaceId: 'ws-ready'}), async () => null, {
    TaxonomyContextBar: {fetchAndRender: async () => {reads++; return {contextId: 'initial', branch: 'draft'};}}
  });
  const notifications = [];
  h.document.addEventListener('taxonomy:analysis-source-ready', event => notifications.push({workspaceId: event.detail.workspaceId, ready: h.session.state().ready}));
  h.runtime.serverUnconfirmed = true;
  await h.session.whenInitialized(); await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.runtime.sourceReady, true); assert.equal(h.session.state().ready, false);
  assert.deepEqual(notifications, [], 'Admission consumers must not lose their one notification while the draft is unconfirmed');
  h.runtime.serverUnconfirmed = false;
  await h.context.retryServerState();
  assert.deepEqual(notifications, [{workspaceId: 'ws-ready', ready: true}]);
  await h.context.retryServerState();
  assert.equal(notifications.length, 1); assert.equal(reads, 1, 'Confirming the draft does not repeat successful source reads');
  h.runtime.serverUnconfirmed = true;
  h.context.reconcileDraft = async () => {h.runtime.serverUnconfirmed = false; return true;};
  await h.context.retryServerState();
  assert.deepEqual(notifications.map(n => n.workspaceId), ['ws-ready', 'ws-ready']);
  await h.context.retryServerState();
  assert.equal(notifications.length, 2, 'Repeated observations after reconnection share one readiness handoff');
});

test('the first ContextBar publication does not discard the authoritative initial workspace', async () => {
  const initialContext = deferred(), initialWorkspace = deferred(), requests = [];
  let h, actualBar, contextReads = 0;
  h = createStartupHarness(() => Promise.resolve().then(async () => {
    const response = await h.window.TaxonomyAnalysisSessionApi.request('/api/workspace/current', {method: 'GET'});
    return response.status === 204 ? null : response.json();
  }), async () => null, {
    TaxonomyContextBar: {fetchAndRender: () => actualBar.fetchAndRender('absent-context-container')},
    TaxonomyArchitectureWorkspace: {ready: () => h.session.whenInitialized()}
  });
  const sandbox = {
    window: h.window, document: h.document, console,
    TaxonomyI18n: {t: key => key}, TaxonomyUtils: {escapeHtml: String},
    setInterval: () => 1, clearInterval() {},
    fetch: async (url, options) => {
      const route = new URL(url, 'https://example.test').pathname;
      requests.push({route, options});
      if (route === '/api/workspace/current') return initialWorkspace.promise;
      assert.equal(route, '/api/context/current');
      if (++contextReads === 1) return initialContext.promise;
      return Response.json({contextId: 'initial-context', branch: 'draft', commitId: null, mode: 'EDITABLE'});
    }
  };
  canonicalFixture.install(sandbox, ['api/analysis-session-api.js', 'api/workspace-api.js', 'versioning/taxonomy-context-bar.js']);
  actualBar = h.window.TaxonomyContextBar;
  actualBar.init('absent-context-container');
  await new Promise(resolve => setImmediate(resolve));
  initialContext.resolve(Response.json({contextId: 'initial-context', branch: 'draft', commitId: null, mode: 'EDITABLE'}));
  await new Promise(resolve => setImmediate(resolve));
  initialWorkspace.resolve(Response.json({workspaceId: 'workspace-initial'}));
  assert.equal(await h.session.whenInitialized(), true,
    'Publishing the initial repository context must not lose the authoritative private workspace');
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.session.state().workspaceId, 'workspace-initial');
  assert.equal(h.session.state().ready, true);
  assert.equal(h.observations.includes('unavailable'), false);
});

test('current ContextBar readiness observers share a read while a departed source still aborts it', async () => {
  const responses = [], requests = [], source = {branch: 'draft'}, listeners = new Map();
  const window = {location: new URL('https://example.test/'),
    TaxonomyArchitectureWorkflow: {getScope: () => source}, addEventListener() {}};
  const document = {getElementById: () => null,
    addEventListener(type, listener) {if (!listeners.has(type)) listeners.set(type, []); listeners.get(type).push(listener);},
    dispatchEvent(event) {for (const listener of listeners.get(event.type) || []) listener(event);}};
  const sandbox = {window, document, console, TaxonomyI18n: {t: key => key}, TaxonomyUtils: {escapeHtml: String},
    setInterval: () => 1, clearInterval() {}, fetch: (url, options) => {
      const response = deferred(); responses.push(response); requests.push({url, options}); return response.promise;
    }};
  canonicalFixture.install(sandbox, ['api/workspace-api.js', 'versioning/taxonomy-context-bar.js']);
  const bar = window.TaxonomyContextBar;
  const first = bar.fetchAndRender('absent-context-container', {joinCurrent: true});
  const sameSource = bar.fetchAndRender('absent-context-container', {joinCurrent: true});
  const firstRequestCount = requests.length;
  const initial = {contextId: 'initial-context', branch: 'draft', commitId: null, mode: 'EDITABLE'};
  for (const response of responses) response.resolve(Response.json(initial));
  assert.deepEqual(await Promise.all([first, sameSource]), [initial, initial],
    'Initial source confirmation must receive the same authoritative result as the polling caller');
  assert.equal(firstRequestCount, 1, 'Concurrent current-source observers must not cancel one another');

  const old = bar.fetchAndRender('absent-context-container', {joinCurrent: true});
  source.branch = 'other';
  document.dispatchEvent({type: 'taxonomy:repository-context-changed'});
  const next = bar.fetchAndRender('absent-context-container', {joinCurrent: true});
  responses.at(-2).resolve(Response.json(initial));
  const changed = {...initial, contextId: 'other-context', branch: 'other'};
  responses.at(-1).resolve(Response.json(changed));
  assert.equal(await old, null, 'A genuinely departed source still cannot publish its response');
  assert.equal(requests.at(-2).options.signal.aborted, true);
  assert.deepEqual(await next, changed);
  assert.deepEqual(bar.getCurrentContext(), changed);
});

const historyAddress = 'https://qa.example/taxonomy/?architectureSource=analysis&repositoryId=repo-a&workspaceId=ws-a&workspaceScopeKey=ws-a&branch=draft#versions';
function historyMetadata(current, href = historyAddress) {
  return {location:{href}, performance:{getEntriesByType: () => [{type:'back_forward'}]},
    TaxonomyWorkspaceApi:{current}};
}
test('browser history confirms the exact private analysis workspace before loading its draft', async () => {
  const check = deferred(), reads = [], draftCalls = [];
  const h = createStartupHarness(Promise.resolve({workspaceId:'ws-b'}), () => { draftCalls.push(true); },
    historyMetadata(options => { reads.push(options.pinnedWorkspaceId); return check.promise; }));
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(reads, ['ws-a']); assert.deepEqual(draftCalls, []);
  check.resolve({workspaceId:'ws-a',sourceRepositoryId:'repo-a',currentBranch:'draft',provisioningStatus:'READY',archived:false,shared:false});
  await h.session.whenInitialized();
  assert.equal(h.runtime.workspaceId,'ws-a'); assert.deepEqual(draftCalls,[true]);
});
test('browser history asks the server to confirm the private workspace named __shared__', async () => {
  const calls = [];
  const h = createStartupHarness(Promise.resolve({workspaceId:'ws-b'}), async () => null,
    historyMetadata(async options => {
      calls.push(options.pinnedWorkspaceId);
      return {workspaceId:'__shared__',sourceRepositoryId:'repo-a',currentBranch:'draft',
        provisioningStatus:'READY',archived:false,shared:false};
    }, historyAddress.replaceAll('ws-a', '__shared__')));
  await h.session.whenInitialized();
  assert.deepEqual(calls, ['__shared__']);
  assert.equal(h.runtime.workspaceId, '__shared__');
});
for (const mismatch of ['foreign repository','revoked access','branch moved','archived','shared workspace']) {
  test('browser history leaves the analysis draft unresolved on ' + mismatch, async () => {
    const result = {workspaceId:'ws-a',sourceRepositoryId:'repo-a',currentBranch:'draft',provisioningStatus:'READY',archived:false,shared:false};
    if (mismatch==='foreign repository') result.sourceRepositoryId='repo-b';
    if (mismatch==='branch moved') result.currentBranch='other';
    if (mismatch==='archived') result.archived=true;
    if (mismatch==='shared workspace') result.shared=true;
    const loads=[];
    const h=createStartupHarness(Promise.resolve({workspaceId:'ws-b'}), () => { loads.push(true); },
      historyMetadata(async () => { if(mismatch==='revoked access') throw new Error('HTTP 404'); return result; }));
    await h.session.whenInitialized();
    assert.deepEqual(loads,[]); assert.equal(h.runtime.workspaceResolved,false);
    assert.equal(h.session.state().ready,false); assert.ok(h.observations.includes('unavailable'));
  });
}
test('a snapshot history entry retains its independent analysis workspace', async () => {
  const h=createStartupHarness(Promise.resolve({workspaceId:'ws-b'}),async () => null,
    historyMetadata(() => { throw new Error('unexpected private history lookup'); },historyAddress.replace('architectureSource=analysis','architectureSource=snapshot')));
  await h.session.whenInitialized();
  assert.equal(h.runtime.workspaceId,'ws-b');
});

for (const allowed of [true, false]) {
  test('a retained private page rechecks authority before reconciling its existing draft, access ' + allowed, async () => {
    const pending = deferred(), calls = [], loaded = [];
    const meta = historyMetadata(options => {
      calls.push(options.pinnedWorkspaceId);
      return pending.promise;
    });
    meta.performance = {getEntriesByType: () => [{type:'navigate'}]};
    const h = createStartupHarness(Promise.resolve({workspaceId:'ws-a'}), () => loaded.push('load'), meta);
    await h.session.whenInitialized();
    const restored = h.emit('pageshow', null, 'window');
    assert.deepEqual(calls, ['ws-a']);
    assert.equal(h.session.state().ready, false);
    assert.deepEqual(h.observations, []);
    if (allowed) pending.resolve({workspaceId:'ws-a',sourceRepositoryId:'repo-a',currentBranch:'draft',provisioningStatus:'READY',archived:false,shared:false});
    else pending.reject(new Error('HTTP 403'));
    await restored;
    assert.deepEqual(loaded, ['load'], 'a retained draft must never be replaced by startup');
    assert.deepEqual(h.observations, [allowed ? 'check' : 'unavailable']);
    assert.equal(h.session.state().ready, allowed);
    if (allowed) assert.equal(h.runtime.draftDecisionPending, false);
  });
}

test('a retained local draft choice stays pending after the private source is confirmed', async () => {
  const meta = historyMetadata(async () => ({
    workspaceId:'ws-a', sourceRepositoryId:'repo-a', currentBranch:'draft',
    provisioningStatus:'READY', archived:false, shared:false
  }));
  meta.performance = {getEntriesByType: () => [{type:'navigate'}]};
  const h = createStartupHarness(Promise.resolve({workspaceId:'ws-a'}), async () => null, meta);
  await h.session.whenInitialized();
  h.runtime.restoring = true;
  h.context.setDraftDecisionPending(true);
  await h.emit('pageshow', null, 'window');
  assert.equal(h.runtime.restoring, true);
  assert.equal(h.runtime.draftDecisionPending, true);
  assert.equal(h.session.state().ready, false);
});
